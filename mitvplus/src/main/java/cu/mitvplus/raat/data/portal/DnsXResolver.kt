package cu.mitvplus.raat.data.portal

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Connection
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.Socket
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Simple system DNS resolver and shared OkHttp client provider.
 * Uses Android's system DNS directly (no DNS-over-HTTPS, no background host pre-warming)
 * with IPv4 preference and a lightweight short-lived cache for fast, stable playback
 * on Fire TV and mobile Wi-Fi networks such as Starlink Mini.
 */
object DnsXResolver : Dns {

    private data class CacheEntry(
        val addresses: List<InetAddress>,
        val expiresAtMs: Long
    )

    private const val SYSTEM_CACHE_TTL_MS = 60_000L
    const val PLAYBACK_RESOLVE_TAG = "playback_resolve"
    const val CATALOG_SYNC_TAG = "catalog_sync"

    class PlaybackResolveTag : AbstractCoroutineContextElement(Key) {
        companion object Key : CoroutineContext.Key<PlaybackResolveTag>
    }

    class CatalogSyncTag : AbstractCoroutineContextElement(Key) {
        companion object Key : CoroutineContext.Key<CatalogSyncTag>
    }

    private val cache = ConcurrentHashMap<String, CacheEntry>()
    private val lookupLocks = ConcurrentHashMap<String, Any>()
    private val ipv4Regex = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")
    private val sharedClientInit = AtomicBoolean(false)
    private val portalClientInit = AtomicBoolean(false)
    private val imageClientInit = AtomicBoolean(false)
    private val vodPlayerClientInit = AtomicBoolean(false)
    private val youtubeVodClientInit = AtomicBoolean(false)
    private val downloadClientInit = AtomicBoolean(false)
    private val liveSessionGeneration = AtomicLong(0L)
    private val liveBundleCreateLock = Any()

    private data class LiveClientBundle(
        val generation: Long,
        val client: OkHttpClient,
        val maskedSniClient: OkHttpClient,
        val openSockets: MutableSet<Socket>
    )

    private val activeLiveBundleRef = AtomicReference<LiveClientBundle?>(null)
    private val _networkChangeVersion = MutableStateFlow(0L)
    val networkChangeVersion: StateFlow<Long> = _networkChangeVersion.asStateFlow()
    private val socketTeardownExecutor by lazy { Executors.newSingleThreadExecutor() }
    private val cacheFlyHostRegex = Regex(
        """swzablvpm|kyalbhxgw|m3x8o50te|qnrgmzpcw|faolmbghu""",
        RegexOption.IGNORE_CASE
    )

    private fun buildBoundedDispatcher(maxTotal: Int, maxPerHost: Int): Dispatcher =
        Dispatcher().apply {
            maxRequests = maxTotal
            maxRequestsPerHost = maxPerHost
        }

    fun isIpv4(host: String): Boolean = ipv4Regex.matches(host.trim())

    fun clearCache(host: String? = null) {
        if (host.isNullOrBlank()) {
            cache.clear()
        } else {
            cache.remove(host.trim().lowercase())
        }
    }

    fun cachedIpsFor(host: String?): List<String> {
        val clean = host?.trim()?.lowercase().orEmpty()
        if (clean.isEmpty()) return emptyList()
        if (isIpv4(clean)) return listOf(clean)
        return cache[clean]?.addresses?.mapNotNull { it.hostAddress }.orEmpty()
    }

    fun isCacheFlyIp(ip: String?): Boolean {
        val clean = ip?.trim().orEmpty()
        return clean.startsWith("66.225.") ||
            clean.startsWith("205.234.") ||
            clean.startsWith("167.99.")
    }

    fun isCacheFlyHost(host: String?, resolvedIps: List<String> = cachedIpsFor(host)): Boolean {
        val clean = host?.trim().orEmpty()
        if (isCacheFlyIp(clean)) return true
        if (resolvedIps.any { isCacheFlyIp(it) }) return true
        return clean.isNotEmpty() && cacheFlyHostRegex.containsMatchIn(clean)
    }

    /**
     * Rotates the cached IP order for [host] so the next OkHttp call dials a different CDN edge IP
     * (mirrors WebOS `dnsx.dial`), or clears single-IP cache entries to force a fresh lookup.
     */
    fun rotateHostIp(host: String?) {
        val clean = host?.trim()?.lowercase().orEmpty()
        if (clean.isEmpty() || isIpv4(clean)) return
        val existing = cache[clean]
        if (existing != null && existing.addresses.size > 1) {
            val rotated = existing.addresses.drop(1) + existing.addresses.first()
            cache[clean] = existing.copy(addresses = rotated)
        } else {
            cache.remove(clean)
        }
    }

    fun evictLiveConnections() {
        val bundle = activeLiveBundleRef.get() ?: return
        runCatching { bundle.client.connectionPool.evictAll() }
        runCatching { bundle.maskedSniClient.connectionPool.evictAll() }
    }

    /**
     * Flushes dead half-open sockets and clears cached system DNS entries on network handover
     * (Wi-Fi <-> 4G/5G <-> Ethernet) so playback never hangs on stale connections.
     */
    fun onNetworkChanged(@Suppress("UNUSED_PARAMETER") prewarmHosts: Collection<String> = emptyList()) {
        cache.clear()
        cancelPlayerStreamCalls()
        evictIdleConnections()
        _networkChangeVersion.value = _networkChangeVersion.value + 1L
    }

    /**
     * No-op: background DNS host pre-warming is disabled so connections are opened only on demand.
     */
    fun prewarmHostsAsync(@Suppress("UNUSED_PARAMETER") hosts: Collection<String>) = Unit

    override fun lookup(hostname: String): List<InetAddress> {
        val clean = hostname.trim().lowercase()
        if (clean.isEmpty()) throw UnknownHostException("Empty hostname")
        if (isIpv4(clean)) return listOf(InetAddress.getByName(clean))

        val now = System.currentTimeMillis()
        val cached = cache[clean]
        if (cached != null && now < cached.expiresAtMs && cached.addresses.isNotEmpty()) {
            return cached.addresses
        }

        val lock = lookupLocks.computeIfAbsent(clean) { Any() }
        synchronized(lock) {
            val freshNow = System.currentTimeMillis()
            val freshCached = cache[clean]
            if (freshCached != null && freshNow < freshCached.expiresAtMs && freshCached.addresses.isNotEmpty()) {
                return freshCached.addresses
            }

            val systemAddresses = Dns.SYSTEM.lookup(clean)
                .sortedBy { if (it is Inet4Address) 0 else 1 }
            if (systemAddresses.isNotEmpty()) {
                cache[clean] = CacheEntry(systemAddresses, freshNow + SYSTEM_CACHE_TTL_MS)
                return systemAddresses
            }

            throw UnknownHostException("System DNS resolution failed for $hostname")
        }
    }

    fun sharedOkHttpClient(): OkHttpClient = sharedClient

    fun portalOkHttpClient(): OkHttpClient = portalClient

    fun playerStreamOkHttpClient(): OkHttpClient = getOrCreateLiveClientBundle().client

    fun liveMaskedSniOkHttpClient(): OkHttpClient = getOrCreateLiveClientBundle().maskedSniClient

    fun rawPlayerStreamOkHttpClient(): OkHttpClient = getOrCreateLiveClientBundle().client

    fun playerVodStreamOkHttpClient(): OkHttpClient = vodPlayerStreamClient

    fun youtubeVodStreamOkHttpClient(): OkHttpClient = youtubeVodPlayerStreamClient

    fun downloadOkHttpClient(): OkHttpClient = downloadClient

    fun imageOkHttpClient(): OkHttpClient = imageClient

    fun cancelLiveStreamCalls() {
        val bundle = activeLiveBundleRef.get() ?: return
        runCatching { bundle.client.dispatcher.cancelAll() }
        runCatching { bundle.maskedSniClient.dispatcher.cancelAll() }
    }

    /**
     * Immediately rotates the Live TV session generation, cancels all in-flight Live HTTP calls,
     * forcibly closes every active Live socket so blocked reads abort immediately, and retires
     * the previous Live pool. VOD sockets remain untouched.
     */
    fun cancelAndCloseLiveStreamConnections() {
        liveSessionGeneration.incrementAndGet()
        val retired = activeLiveBundleRef.getAndSet(null) ?: return
        runCatching { retired.client.dispatcher.cancelAll() }
        runCatching { retired.maskedSniClient.dispatcher.cancelAll() }
        runCatching {
            socketTeardownExecutor.execute {
                val sockets = synchronized(retired.openSockets) {
                    retired.openSockets.toList().also { retired.openSockets.clear() }
                }
                for (sock in sockets) {
                    runCatching { sock.close() }
                }
                runCatching { retired.client.connectionPool.evictAll() }
                runCatching { retired.maskedSniClient.connectionPool.evictAll() }
                runCatching { retired.client.dispatcher.executorService.shutdownNow() }
                runCatching { retired.maskedSniClient.dispatcher.executorService.shutdownNow() }
            }
        }
    }

    fun cancelPlayerStreamCalls() {
        activeLiveBundleRef.get()?.client?.dispatcher?.cancelAll()
        val vod = if (vodPlayerClientInit.get()) vodPlayerStreamClient else null
        val ytVod = if (youtubeVodClientInit.get()) youtubeVodPlayerStreamClient else null
        vod?.dispatcher?.cancelAll()
        ytVod?.dispatcher?.cancelAll()
    }

    fun evictVodConnections() {
        runCatching {
            socketTeardownExecutor.execute {
                if (vodPlayerClientInit.get()) {
                    runCatching { vodPlayerStreamClient.connectionPool.evictAll() }
                }
            }
        }
    }

    fun cancelPlaybackResolutionCalls() {
        if (portalClientInit.get()) {
            val d = portalClient.dispatcher
            d.queuedCalls().filter { it.request().tag() == PLAYBACK_RESOLVE_TAG }.forEach { it.cancel() }
            d.runningCalls().filter { it.request().tag() == PLAYBACK_RESOLVE_TAG }.forEach { it.cancel() }
        }
        if (sharedClientInit.get()) {
            val d = sharedClient.dispatcher
            d.queuedCalls().filter { it.request().tag() == PLAYBACK_RESOLVE_TAG }.forEach { it.cancel() }
            d.runningCalls().filter { it.request().tag() == PLAYBACK_RESOLVE_TAG }.forEach { it.cancel() }
        }
        cancelPlayerStreamCalls()
    }

    fun cancelCatalogSyncCalls() {
        if (portalClientInit.get()) {
            val d = portalClient.dispatcher
            d.queuedCalls().filter { it.request().tag() == CATALOG_SYNC_TAG }.forEach { it.cancel() }
            d.runningCalls().filter { it.request().tag() == CATALOG_SYNC_TAG }.forEach { it.cancel() }
        }
        if (sharedClientInit.get()) {
            val d = sharedClient.dispatcher
            d.queuedCalls().filter { it.request().tag() == CATALOG_SYNC_TAG }.forEach { it.cancel() }
            d.runningCalls().filter { it.request().tag() == CATALOG_SYNC_TAG }.forEach { it.cancel() }
        }
    }

    fun cancelDownloadTaskCalls(taskId: String) {
        if (!downloadClientInit.get()) return
        val dispatcher = downloadClient.dispatcher
        for (call in dispatcher.queuedCalls()) {
            if (call.request().tag() == taskId) {
                call.cancel()
            }
        }
        for (call in dispatcher.runningCalls()) {
            if (call.request().tag() == taskId) {
                call.cancel()
            }
        }
    }

    fun evictIdleConnections() {
        runCatching {
            socketTeardownExecutor.execute {
                if (sharedClientInit.get()) runCatching { sharedClient.connectionPool.evictAll() }
                if (portalClientInit.get()) runCatching { portalClient.connectionPool.evictAll() }
                if (imageClientInit.get()) runCatching { imageClient.connectionPool.evictAll() }
                activeLiveBundleRef.get()?.let { bundle ->
                    runCatching { bundle.client.connectionPool.evictAll() }
                }
                if (vodPlayerClientInit.get()) runCatching { vodPlayerStreamClient.connectionPool.evictAll() }
                if (youtubeVodClientInit.get()) runCatching { youtubeVodPlayerStreamClient.connectionPool.evictAll() }
            }
        }
    }

    private val sharedClient: OkHttpClient by lazy {
        sharedClientInit.set(true)
        OkHttpClient.Builder()
            .dns(this)
            .dispatcher(buildBoundedDispatcher(maxTotal = 16, maxPerHost = 6))
            .connectionPool(ConnectionPool(12, 120, TimeUnit.SECONDS))
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val trustAllManagers: Array<javax.net.ssl.TrustManager> by lazy {
        arrayOf(
            object : javax.net.ssl.X509TrustManager {
                override fun checkClientTrusted(
                    chain: Array<java.security.cert.X509Certificate>,
                    authType: String
                ) = Unit

                override fun checkServerTrusted(
                    chain: Array<java.security.cert.X509Certificate>,
                    authType: String
                ) = Unit

                override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> =
                    emptyArray()
            }
        )
    }

    private val trustAllSslSocketFactory: javax.net.ssl.SSLSocketFactory by lazy {
        javax.net.ssl.SSLContext.getInstance("TLS").apply {
            init(null, trustAllManagers, java.security.SecureRandom())
        }.socketFactory
    }

    private val cacheFlyMaskedSniSslSocketFactory: javax.net.ssl.SSLSocketFactory by lazy {
        val delegate = trustAllSslSocketFactory
        object : javax.net.ssl.SSLSocketFactory() {
            private fun applyMaskedSni(socket: Socket): Socket {
                if (socket is javax.net.ssl.SSLSocket && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                    runCatching {
                        val params = socket.sslParameters
                        params.serverNames = listOf(javax.net.ssl.SNIHostName("cachefly.net"))
                        socket.sslParameters = params
                    }
                }
                return socket
            }

            override fun getDefaultCipherSuites(): Array<String> = delegate.defaultCipherSuites
            override fun getSupportedCipherSuites(): Array<String> = delegate.supportedCipherSuites
            override fun createSocket(): Socket = applyMaskedSni(delegate.createSocket())
            override fun createSocket(s: Socket?, host: String?, port: Int, autoClose: Boolean): Socket =
                applyMaskedSni(delegate.createSocket(s, "cachefly.net", port, autoClose))
            override fun createSocket(host: String?, port: Int): Socket =
                applyMaskedSni(delegate.createSocket(host, port))
            override fun createSocket(host: String?, port: Int, localHost: InetAddress?, localPort: Int): Socket =
                applyMaskedSni(delegate.createSocket(host, port, localHost, localPort))
            override fun createSocket(host: InetAddress?, port: Int): Socket =
                applyMaskedSni(delegate.createSocket(host, port))
            override fun createSocket(address: InetAddress?, port: Int, localAddress: InetAddress?, localPort: Int): Socket =
                applyMaskedSni(delegate.createSocket(address, port, localAddress, localPort))
        }
    }

    /**
     * OkHttpClient for Magis portal hosts, edge CDNs, TvPlus, and MovieZone APIs.
     */
    private val portalClient: OkHttpClient by lazy {
        portalClientInit.set(true)
        OkHttpClient.Builder()
            .dns(this)
            .dispatcher(buildBoundedDispatcher(maxTotal = 24, maxPerHost = 10))
            .connectionPool(ConnectionPool(16, 180, TimeUnit.SECONDS))
            .sslSocketFactory(
                trustAllSslSocketFactory,
                trustAllManagers[0] as javax.net.ssl.X509TrustManager
            )
            .hostnameVerifier { _, _ -> true }
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    /**
     * Dedicated long-lived VOD OkHttpClient with HTTP/1.1 keep-alive pooling (180s).
     */
    private val vodPlayerStreamClient: OkHttpClient by lazy {
        vodPlayerClientInit.set(true)
        OkHttpClient.Builder()
            .dns(this)
            .dispatcher(buildBoundedDispatcher(maxTotal = 64, maxPerHost = 24))
            .connectionPool(ConnectionPool(32, 180, TimeUnit.SECONDS))
            .protocols(listOf(Protocol.HTTP_1_1))
            .addInterceptor { chain ->
                val req = chain.request()
                val updated = if (req.header("Accept-Encoding") == null) {
                    req.newBuilder().header("Accept-Encoding", "identity").build()
                } else {
                    req
                }
                chain.proceed(updated)
            }
            .sslSocketFactory(
                trustAllSslSocketFactory,
                trustAllManagers[0] as javax.net.ssl.X509TrustManager
            )
            .hostnameVerifier { _, _ -> true }
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .build()
    }

    /**
     * Dedicated OkHttpClient for YouTube googlevideo.com chunked Range requests & HLS segments.
     */
    private val youtubeVodPlayerStreamClient: OkHttpClient by lazy {
        youtubeVodClientInit.set(true)
        OkHttpClient.Builder()
            .dns(this)
            .dispatcher(buildBoundedDispatcher(maxTotal = 48, maxPerHost = 20))
            .connectionPool(ConnectionPool(24, 180, TimeUnit.SECONDS))
            .protocols(listOf(Protocol.HTTP_1_1))
            .addInterceptor { chain ->
                val req = chain.request()
                val updated = if (req.header("Accept-Encoding") == null) {
                    req.newBuilder().header("Accept-Encoding", "identity").build()
                } else {
                    req
                }
                chain.proceed(updated)
            }
            .sslSocketFactory(
                trustAllSslSocketFactory,
                trustAllManagers[0] as javax.net.ssl.X509TrustManager
            )
            .hostnameVerifier { _, _ -> true }
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .build()
    }

    /**
     * Clean, simple Live TV OkHttpClient using system DNS, HTTP/1.1 keep-alive pooling,
     * and generous timeouts so transient Wi-Fi/satellite latency never aborts active streams.
     */
    private fun getOrCreateLiveClientBundle(): LiveClientBundle {
        val currentGen = liveSessionGeneration.get()
        val existing = activeLiveBundleRef.get()
        if (existing != null && existing.generation == currentGen) {
            return existing
        }
        synchronized(liveBundleCreateLock) {
            val freshGen = liveSessionGeneration.get()
            val inside = activeLiveBundleRef.get()
            if (inside != null && inside.generation == freshGen) {
                return inside
            }
            val openSockets = java.util.Collections.synchronizedSet(HashSet<Socket>())
            fun buildLiveClient(sslFactory: javax.net.ssl.SSLSocketFactory): OkHttpClient =
                OkHttpClient.Builder()
                    .dns(this)
                    .dispatcher(buildBoundedDispatcher(maxTotal = 24, maxPerHost = 12))
                    .connectionPool(ConnectionPool(10, 120, TimeUnit.SECONDS))
                    .protocols(listOf(Protocol.HTTP_1_1))
                    .eventListener(object : EventListener() {
                        override fun connectionAcquired(call: Call, connection: Connection) {
                            runCatching { openSockets.add(connection.socket()) }
                        }

                        override fun connectionReleased(call: Call, connection: Connection) {
                            runCatching { openSockets.remove(connection.socket()) }
                        }
                    })
                    .addInterceptor { chain ->
                        if (liveSessionGeneration.get() != freshGen) {
                            throw IOException("Live session closed")
                        }
                        val origReq = chain.request()
                        val req = if (origReq.header("Accept-Encoding") == null) {
                            origReq.newBuilder().header("Accept-Encoding", "identity").build()
                        } else {
                            origReq
                        }
                        val response = chain.proceed(req)
                        if (liveSessionGeneration.get() != freshGen) {
                            runCatching { response.close() }
                            throw IOException("Live session closed")
                        }
                        response
                    }
                    .sslSocketFactory(
                        sslFactory,
                        trustAllManagers[0] as javax.net.ssl.X509TrustManager
                    )
                    .hostnameVerifier { _, _ -> true }
                    .connectTimeout(10, TimeUnit.SECONDS)
                    .readTimeout(25, TimeUnit.SECONDS)
                    .writeTimeout(15, TimeUnit.SECONDS)
                    .retryOnConnectionFailure(true)
                    .followRedirects(true)
                    .build()

            val created = LiveClientBundle(
                generation = freshGen,
                client = buildLiveClient(trustAllSslSocketFactory),
                maskedSniClient = buildLiveClient(cacheFlyMaskedSniSslSocketFactory),
                openSockets = openSockets
            )
            activeLiveBundleRef.set(created)
            return created
        }
    }

    /**
     * Dedicated OkHttpClient for mobile VOD downloads.
     */
    private val downloadClient: OkHttpClient by lazy {
        downloadClientInit.set(true)
        OkHttpClient.Builder()
            .dns(this)
            .dispatcher(buildBoundedDispatcher(maxTotal = 72, maxPerHost = 60))
            .connectionPool(ConnectionPool(52, 60, TimeUnit.SECONDS))
            .protocols(listOf(Protocol.HTTP_1_1))
            .sslSocketFactory(
                trustAllSslSocketFactory,
                trustAllManagers[0] as javax.net.ssl.X509TrustManager
            )
            .hostnameVerifier { _, _ -> true }
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .build()
    }

    /**
     * Dedicated client for poster/logo thumbnails.
     */
    private val imageClient: OkHttpClient by lazy {
        imageClientInit.set(true)
        OkHttpClient.Builder()
            .dns(this)
            .dispatcher(buildBoundedDispatcher(maxTotal = 24, maxPerHost = 10))
            .connectionPool(ConnectionPool(16, 60, TimeUnit.SECONDS))
            .sslSocketFactory(
                trustAllSslSocketFactory,
                trustAllManagers[0] as javax.net.ssl.X509TrustManager
            )
            .hostnameVerifier { _, _ -> true }
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .build()
    }

    suspend fun executeCancellable(httpClient: OkHttpClient, request: Request): Response {
        val ctx = currentCoroutineContext()
        val taggedRequest = when {
            request.tag() != null -> request
            ctx[PlaybackResolveTag] != null -> request.newBuilder().tag(PLAYBACK_RESOLVE_TAG).build()
            ctx[CatalogSyncTag] != null -> request.newBuilder().tag(CATALOG_SYNC_TAG).build()
            else -> request
        }
        return suspendCancellableCoroutine { cont ->
            val call = httpClient.newCall(taggedRequest)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) {
                        if (call.isCanceled()) {
                            cont.resumeWithException(CancellationException("HTTP call canceled", e))
                        } else {
                            cont.resumeWithException(e)
                        }
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    if (cont.isActive) {
                        cont.resume(response)
                    } else {
                        response.close()
                    }
                }
            })
        }
    }
}
