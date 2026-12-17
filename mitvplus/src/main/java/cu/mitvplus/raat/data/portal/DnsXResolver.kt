package cu.mitvplus.raat.data.portal

import cu.mitvplus.raat.BuildConfig
import cu.mitvplus.raat.data.model.DnsSystemMode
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
import org.json.JSONObject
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
import javax.net.ssl.HttpsURLConnection
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * DNS-over-HTTPS multi-resolver ported from dnsx.js.
 * Bypasses ISP DNS poisoning/blocking on Fire TV networks by querying Cloudflare,
 * Google, AdGuard, AliDNS, DNS.SB, NextDNS, and DNS0 via IPv4 literals first,
 * falling back to static portal bootstrap IPs or system DNS.
 */
object DnsXResolver : Dns {

    data class DohProvider(val ip: String, val sni: String, val path: String)

    private data class CacheEntry(
        val addresses: List<InetAddress>,
        val expiresAtMs: Long,
        val source: String
    )

    private const val CACHE_TTL_MS = 600_000L
    private const val STATIC_TTL_MS = 90_000L
    private const val SYSTEM_TTL_MS = 300_000L
    private const val PROVIDER_COOLDOWN_MS = 45_000L
    const val PLAYBACK_RESOLVE_TAG = "playback_resolve"
    const val CATALOG_SYNC_TAG = "catalog_sync"

    class PlaybackResolveTag : AbstractCoroutineContextElement(Key) {
        companion object Key : CoroutineContext.Key<PlaybackResolveTag>
    }

    class CatalogSyncTag : AbstractCoroutineContextElement(Key) {
        companion object Key : CoroutineContext.Key<CatalogSyncTag>
    }

    val providers: List<DohProvider> = listOf(
        DohProvider("1.1.1.1", "cloudflare-dns.com", "/dns-query"),
        DohProvider("1.0.0.1", "cloudflare-dns.com", "/dns-query"),
        DohProvider("8.8.8.8", "dns.google", "/resolve"),
        DohProvider("8.8.4.4", "dns.google", "/resolve"),
        DohProvider("94.140.14.14", "dns.adguard-dns.com", "/resolve"),
        DohProvider("94.140.15.15", "dns.adguard-dns.com", "/resolve"),
        DohProvider("223.5.5.5", "dns.alidns.com", "/resolve"),
        DohProvider("185.222.222.222", "doh.dns.sb", "/dns-query"),
        DohProvider("45.90.28.0", "dns.nextdns.io", "/dns-query"),
        DohProvider("193.110.81.0", "dns0.eu", "/dns-query"),
        DohProvider("76.76.2.0", "freedns.controld.com", "/p0/dns-query"),
        DohProvider("116.202.176.26", "doh.libredns.gr", "/dns-query")
    )

    val staticBootstrap: Map<String, List<String>> = mapOf(
        "mptec.dhkrxuzcy.com" to listOf("104.21.83.57", "172.67.214.241"),
        "ftmrmy.jdfey0cd.com" to listOf("104.21.77.97", "172.67.206.119"),
        "fuxok.nguvmqhpk.com" to listOf("104.21.1.145", "172.67.129.108"),
        "eajmnp.hcgv1dt8.com" to listOf("172.67.215.237", "104.21.16.208"),
        "hinumz.a878kkoyc.com" to listOf("172.67.140.134", "104.21.94.218"),
        "krdwvd.swcaw7qx.com" to listOf("172.67.139.240", "104.21.65.29"),
        "osuhk.m3x8o50te.com" to listOf("172.67.164.28", "104.21.65.148"),
        "oogoy.f30c96w8.com" to listOf("104.21.36.120", "172.67.193.253")
    )

    private val cache = ConcurrentHashMap<String, CacheEntry>()
    private val staleCache = ConcurrentHashMap<String, List<InetAddress>>()
    private val lookupLocks = ConcurrentHashMap<String, Any>()
    private val providerDownUntil = ConcurrentHashMap<String, Long>()
    private val providerLatencyMs = ConcurrentHashMap<String, Long>()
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
        val openSockets: MutableSet<Socket>
    )

    private val activeLiveBundleRef = AtomicReference<LiveClientBundle?>(null)
    private val socketTeardownExecutor by lazy { Executors.newSingleThreadExecutor() }
    private val dohRaceExecutor by lazy { Executors.newFixedThreadPool(4) }
    private val systemDnsExecutor by lazy { Executors.newCachedThreadPool() }
    private val prewarmExecutor by lazy { Executors.newFixedThreadPool(3) }

    private fun buildBoundedDispatcher(maxTotal: Int, maxPerHost: Int): Dispatcher =
        Dispatcher().apply {
            maxRequests = maxTotal
            maxRequestsPerHost = maxPerHost
        }

    private val dohClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(Dns.SYSTEM)
            .dispatcher(buildBoundedDispatcher(maxTotal = 12, maxPerHost = 4))
            .connectionPool(ConnectionPool(6, 120, TimeUnit.SECONDS))
            .connectTimeout(1300, TimeUnit.MILLISECONDS)
            .readTimeout(1600, TimeUnit.MILLISECONDS)
            .build()
    }

    private val dohClientsByIp: Map<String, OkHttpClient> by lazy {
        providers.associate { provider ->
            provider.ip to dohClient.newBuilder()
                .hostnameVerifier { _, session ->
                    HttpsURLConnection.getDefaultHostnameVerifier().verify(provider.sni, session) ||
                        HttpsURLConnection.getDefaultHostnameVerifier().verify(provider.ip, session)
                }
                .build()
        }
    }

    @Volatile
    private var currentDnsMode: DnsSystemMode = DnsSystemMode.DIRECT

    private val _networkChangeVersion = MutableStateFlow(0L)
    val networkChangeVersion: StateFlow<Long> = _networkChangeVersion.asStateFlow()

    fun getDnsMode(): DnsSystemMode = currentDnsMode

    fun setDnsMode(mode: DnsSystemMode) {
        val changed = currentDnsMode != mode
        currentDnsMode = mode
        if (changed) {
            cache.clear()
            evictIdleConnections()
        }
    }

    fun isIpv4(host: String): Boolean = ipv4Regex.matches(host.trim())

    fun clearCache(host: String? = null) {
        if (host.isNullOrBlank()) {
            cache.clear()
        } else {
            cache.remove(host.trim().lowercase())
        }
    }

    /**
     * Flushes dead half-open sockets and resets provider health/DNS entries on network handover
     * (Wi-Fi <-> 4G/5G <-> Ethernet) so playback and catalog never hang on stale connections.
     */
    fun onNetworkChanged(prewarmHosts: Collection<String> = emptyList()) {
        cache.clear()
        providerDownUntil.clear()
        providerLatencyMs.clear()
        cancelPlayerStreamCalls()
        evictIdleConnections()
        _networkChangeVersion.value = _networkChangeVersion.value + 1L
        if (prewarmHosts.isNotEmpty()) {
            prewarmHostsAsync(prewarmHosts)
        }
    }

    private fun isUsablePublicAddress(addr: InetAddress): Boolean {
        return !addr.isLoopbackAddress &&
            !addr.isAnyLocalAddress &&
            !addr.isLinkLocalAddress &&
            !addr.isSiteLocalAddress &&
            !addr.isMulticastAddress
    }

    fun prewarmHostsAsync(hosts: Collection<String>) {
        val unique = hosts.asSequence()
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() && !isIpv4(it) }
            .distinct()
            .toList()
        for (host in unique) {
            val cached = cache[host]
            if (cached != null && System.currentTimeMillis() < cached.expiresAtMs) continue
            runCatching {
                prewarmExecutor.execute {
                    runCatching { lookup(host) }
                }
            }
        }
    }

    private fun lookupSystemDnsWithTimeout(hostname: String, timeoutMs: Long = 1_400L): List<InetAddress> {
        val future = runCatching {
            systemDnsExecutor.submit<List<InetAddress>> {
                Dns.SYSTEM.lookup(hostname)
                    .filter(::isUsablePublicAddress)
                    .sortedBy { if (it is Inet4Address) 0 else 1 }
            }
        }.getOrNull() ?: return emptyList()
        return try {
            future.get(timeoutMs, TimeUnit.MILLISECONDS).orEmpty()
        } catch (_: Exception) {
            future.cancel(true)
            emptyList()
        }
    }

    override fun lookup(hostname: String): List<InetAddress> {
        val clean = hostname.trim().lowercase()
        if (clean.isEmpty()) throw UnknownHostException("Empty hostname")
        if (isIpv4(clean)) return listOf(InetAddress.getByName(clean))

        val now = System.currentTimeMillis()
        val cached = cache[clean]
        if (cached != null && now < cached.expiresAtMs && cached.addresses.isNotEmpty()) {
            return cached.addresses
        }

        // Deduplicate concurrent DNS/DoH lookups for the same host (prevents NAT/DoH floods on Starlink Mini)
        val lock = lookupLocks.computeIfAbsent(clean) { Any() }
        synchronized(lock) {
            val freshNow = System.currentTimeMillis()
            val freshCached = cache[clean]
            if (freshCached != null && freshNow < freshCached.expiresAtMs && freshCached.addresses.isNotEmpty()) {
                return freshCached.addresses
            }

            val mode = currentDnsMode
            if (mode == DnsSystemMode.API_DOH) {
                // Parallel DoH race first to bypass ISP DNS blocking/poisoning at minimum latency
                val dohAddresses = queryDohSynchronously(clean)
                if (dohAddresses.isNotEmpty()) {
                    cache[clean] = CacheEntry(dohAddresses, freshNow + CACHE_TTL_MS, "doh")
                    staleCache[clean] = dohAddresses
                    return dohAddresses
                }

                val bootstrapIps = staticBootstrap[clean]
                if (!bootstrapIps.isNullOrEmpty()) {
                    val addrs = bootstrapIps.mapNotNull { runCatching { InetAddress.getByName(it) }.getOrNull() }
                    if (addrs.isNotEmpty()) {
                        cache[clean] = CacheEntry(addrs, freshNow + STATIC_TTL_MS, "static")
                        return addrs
                    }
                }

                val systemAddrs = lookupSystemDnsWithTimeout(hostname)
                if (systemAddrs.isNotEmpty()) {
                    cache[clean] = CacheEntry(systemAddrs, freshNow + SYSTEM_TTL_MS, "system")
                    staleCache[clean] = systemAddrs
                    return systemAddrs
                }

                staleCache[clean]?.takeIf { it.isNotEmpty() }?.let { stale ->
                    cache[clean] = CacheEntry(stale, freshNow + 30_000L, "stale")
                    return stale
                }

                throw UnknownHostException("DoH and System DNS failed for $hostname")
            } else {
                // Fast bounded System DNS first; if slow/poisoned, race DoH in parallel immediately
                val systemAddrs = lookupSystemDnsWithTimeout(hostname)
                if (systemAddrs.isNotEmpty()) {
                    cache[clean] = CacheEntry(systemAddrs, freshNow + SYSTEM_TTL_MS, "system")
                    staleCache[clean] = systemAddrs
                    return systemAddrs
                }

                val dohAddresses = queryDohSynchronously(clean)
                if (dohAddresses.isNotEmpty()) {
                    cache[clean] = CacheEntry(dohAddresses, freshNow + CACHE_TTL_MS, "doh")
                    staleCache[clean] = dohAddresses
                    return dohAddresses
                }

                val bootstrapIps = staticBootstrap[clean]
                if (!bootstrapIps.isNullOrEmpty()) {
                    val addrs = bootstrapIps.mapNotNull { runCatching { InetAddress.getByName(it) }.getOrNull() }
                    if (addrs.isNotEmpty()) {
                        cache[clean] = CacheEntry(addrs, freshNow + STATIC_TTL_MS, "static")
                        return addrs
                    }
                }

                staleCache[clean]?.takeIf { it.isNotEmpty() }?.let { stale ->
                    cache[clean] = CacheEntry(stale, freshNow + 30_000L, "stale")
                    return stale
                }

                throw UnknownHostException("System DNS and DoH failed for $hostname")
            }
        }
    }

    fun parseDohJsonAddresses(jsonText: String): List<InetAddress> {
        val out = mutableListOf<InetAddress>()
        val root = JSONObject(jsonText)
        val answers = root.optJSONArray("Answer") ?: return out
        for (i in 0 until answers.length()) {
            val ans = answers.optJSONObject(i) ?: continue
            if (ans.optInt("type", -1) == 1) {
                val ip = ans.optString("data", "").trim()
                if (isIpv4(ip)) {
                    runCatching { InetAddress.getByName(ip) }.getOrNull()?.let { out.add(it) }
                }
            }
        }
        return out.distinctBy { it.hostAddress }
    }

    private fun queryDohProvider(host: String, provider: DohProvider): Pair<List<InetAddress>, Boolean> {
        val startedMs = System.currentTimeMillis()
        return try {
            val url = "https://${provider.ip}${provider.path}?name=$host&type=A"
            val client = dohClientsByIp[provider.ip] ?: dohClient
            val req = Request.Builder()
                .url(url)
                .header("Host", provider.sni)
                .header("Accept", "application/dns-json")
                .header("User-Agent", "MiTVPlus-TV/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    val ips = parseDohJsonAddresses(body)
                    if (ips.isNotEmpty()) {
                        providerDownUntil.remove(provider.ip)
                        providerLatencyMs[provider.ip] = (System.currentTimeMillis() - startedMs).coerceAtLeast(1L)
                        return ips to false
                    }
                    if (runCatching { JSONObject(body).optInt("Status", 0) }.getOrDefault(0) == 3) {
                        providerDownUntil.remove(provider.ip)
                        return emptyList<InetAddress>() to true
                    }
                } else if (resp.code == 429 || resp.code >= 500) {
                    providerDownUntil[provider.ip] = System.currentTimeMillis() + PROVIDER_COOLDOWN_MS
                } else if (resp.code in 400..499) {
                    providerDownUntil.remove(provider.ip)
                }
            }
            emptyList<InetAddress>() to false
        } catch (_: Exception) {
            providerDownUntil[provider.ip] = System.currentTimeMillis() + PROVIDER_COOLDOWN_MS
            emptyList<InetAddress>() to false
        }
    }

    private fun queryDohSynchronously(host: String): List<InetAddress> {
        val now = System.currentTimeMillis()
        val ready = providers
            .filter { now >= (providerDownUntil[it.ip] ?: 0L) }
            .sortedBy { providerLatencyMs[it.ip] ?: 500L }
        val pool = ready.ifEmpty { providers }.take(4)
        if (pool.isEmpty()) return emptyList()

        // Race top healthy DoH resolvers simultaneously — first valid IPv4 list wins in ~50-150ms
        val completionService = java.util.concurrent.ExecutorCompletionService<Pair<List<InetAddress>, Boolean>>(dohRaceExecutor)
        val futures = pool.map { provider ->
            completionService.submit { queryDohProvider(host, provider) }
        }
        var nxDomainCount = 0
        try {
            val deadlineNs = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(1_900L)
            var remaining = futures.size
            while (remaining > 0) {
                val waitNs = deadlineNs - System.nanoTime()
                if (waitNs <= 0L) break
                val done = completionService.poll(waitNs, TimeUnit.NANOSECONDS) ?: break
                remaining--
                val (ips, isNxDomain) = runCatching { done.get() }.getOrDefault(emptyList<InetAddress>() to false)
                if (ips.isNotEmpty()) {
                    return ips
                }
                if (isNxDomain) {
                    nxDomainCount++
                    if (nxDomainCount >= 2) return emptyList()
                }
            }
        } finally {
            futures.forEach { it.cancel(true) }
        }
        return emptyList()
    }

    fun sharedOkHttpClient(): OkHttpClient = sharedClient

    fun portalOkHttpClient(): OkHttpClient = portalClient

    fun playerStreamOkHttpClient(): OkHttpClient = getOrCreateLiveClientBundle().client

    fun rawPlayerStreamOkHttpClient(): OkHttpClient = getOrCreateLiveClientBundle().client

    fun playerVodStreamOkHttpClient(): OkHttpClient = vodPlayerStreamClient

    fun youtubeVodStreamOkHttpClient(): OkHttpClient = youtubeVodPlayerStreamClient

    fun downloadOkHttpClient(): OkHttpClient = downloadClient

    fun imageOkHttpClient(): OkHttpClient = imageClient

    fun cancelLiveStreamCalls() {
        activeLiveBundleRef.get()?.client?.dispatcher?.cancelAll()
    }

    /**
     * Immediately rotates the Live TV session generation, cancels all in-flight Live HTTP calls,
     * forcibly closes every active Live socket so blocked reads abort immediately, evicts idle
     * connections, and shuts down the retired Live dispatcher. A subsequent channel starts on a
     * brand-new isolated client/pool with zero background contention.
     * VOD sockets in vodPlayerStreamClient / youtubeVodPlayerStreamClient remain untouched.
     */
    fun cancelAndCloseLiveStreamConnections() {
        liveSessionGeneration.incrementAndGet()
        val retired = activeLiveBundleRef.getAndSet(null) ?: return
        runCatching { retired.client.dispatcher.cancelAll() }
        runCatching {
            socketTeardownExecutor.execute {
                val sockets = synchronized(retired.openSockets) {
                    retired.openSockets.toList().also { retired.openSockets.clear() }
                }
                for (sock in sockets) {
                    runCatching { sock.close() }
                }
                runCatching { retired.client.connectionPool.evictAll() }
                runCatching { retired.client.dispatcher.executorService.shutdownNow() }
            }
        }
    }

    /**
     * Immediately cancels in-flight playback/prefetch HTTP calls while preserving warm
     * keep-alive sockets in ConnectionPool so VOD seeks don't redo TLS handshakes.
     */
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

    /**
     * Immediately cancels in-flight playback stream-resolution API calls (portal/tvplus/moviezone)
     * and active live/VOD HTTP calls while keeping warm VOD CDN sockets pooled for quick re-entry/seeks.
     */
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

    /**
     * Immediately cancels in-flight background VOD/M3U catalog sync calls so first-time
     * Live TV or VOD playback can acquire the portal session and stream without waiting.
     */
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
            .dispatcher(buildBoundedDispatcher(maxTotal = if (BuildConfig.IS_MOBILE) 8 else 6, maxPerHost = 3))
            .connectionPool(ConnectionPool(if (BuildConfig.IS_MOBILE) 6 else 4, 60, TimeUnit.SECONDS))
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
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

    /**
     * OkHttpClient matching the repo's rejectUnauthorized: false + DNS resolution
     * for Magis portal hosts, edge CDNs, TvPlus, and MovieZone APIs.
     */
    private val portalClient: OkHttpClient by lazy {
        portalClientInit.set(true)
        OkHttpClient.Builder()
            .dns(this)
            .dispatcher(buildBoundedDispatcher(maxTotal = if (BuildConfig.IS_MOBILE) 14 else 10, maxPerHost = 6))
            .connectionPool(ConnectionPool(if (BuildConfig.IS_MOBILE) 8 else 6, 120, TimeUnit.SECONDS))
            .sslSocketFactory(
                trustAllSslSocketFactory,
                trustAllManagers[0] as javax.net.ssl.X509TrustManager
            )
            .hostnameVerifier { _, _ -> true }
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    /**
     * Dedicated long-lived VOD OkHttpClient with HTTP/1.1 keep-alive pooling (180s)
     * so range seeks reuse warm TCP/TLS sockets without HTTP/2 RST_STREAM edge issues.
     */
    private val vodPlayerStreamClient: OkHttpClient by lazy {
        vodPlayerClientInit.set(true)
        OkHttpClient.Builder()
            .dns(this)
            .dispatcher(
                buildBoundedDispatcher(
                    maxTotal = if (BuildConfig.IS_MOBILE) 32 else 22,
                    maxPerHost = if (BuildConfig.IS_MOBILE) 12 else 10
                )
            )
            .connectionPool(
                ConnectionPool(
                    if (BuildConfig.IS_MOBILE) 20 else 14,
                    90,
                    TimeUnit.SECONDS
                )
            )
            .protocols(listOf(okhttp3.Protocol.HTTP_1_1))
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
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .build()
    }

    /**
     * Fast-failover OkHttpClient for YouTube googlevideo.com chunked Range requests & HLS segments.
     * Short 7s readTimeout prevents silent CDN socket stalls from holding the player loader for 25-30s.
     */
    private val youtubeVodPlayerStreamClient: OkHttpClient by lazy {
        youtubeVodClientInit.set(true)
        OkHttpClient.Builder()
            .dns(this)
            .dispatcher(
                buildBoundedDispatcher(
                    maxTotal = if (BuildConfig.IS_MOBILE) 28 else 20,
                    maxPerHost = if (BuildConfig.IS_MOBILE) 12 else 10
                )
            )
            .connectionPool(
                ConnectionPool(
                    if (BuildConfig.IS_MOBILE) 18 else 12,
                    120,
                    TimeUnit.SECONDS
                )
            )
            .protocols(listOf(okhttp3.Protocol.HTTP_1_1))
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
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .build()
    }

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
            val client = OkHttpClient.Builder()
                .dns(this)
                .dispatcher(
                    buildBoundedDispatcher(
                        maxTotal = if (BuildConfig.IS_MOBILE) 12 else 10,
                        maxPerHost = if (BuildConfig.IS_MOBILE) 6 else 5
                    )
                )
                .connectionPool(ConnectionPool(2, 15, TimeUnit.SECONDS))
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
                    val req = chain.request()
                    val response = chain.proceed(req)
                    if (liveSessionGeneration.get() != freshGen) {
                        runCatching { response.close() }
                        throw IOException("Live session closed")
                    }
                    response
                }
                .sslSocketFactory(
                    trustAllSslSocketFactory,
                    trustAllManagers[0] as javax.net.ssl.X509TrustManager
                )
                .hostnameVerifier { _, _ -> true }
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(12, TimeUnit.SECONDS)
                .writeTimeout(10, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .followRedirects(true)
                .build()
            val created = LiveClientBundle(freshGen, client, openSockets)
            activeLiveBundleRef.set(created)
            return created
        }
    }

    /**
     * Dedicated high-concurrency OkHttpClient for mobile multi-file + multi-fragment VOD downloads.
     */
    private val downloadClient: OkHttpClient by lazy {
        downloadClientInit.set(true)
        OkHttpClient.Builder()
            .dns(this)
            .dispatcher(buildBoundedDispatcher(maxTotal = 72, maxPerHost = 60))
            .connectionPool(ConnectionPool(52, 25, TimeUnit.SECONDS))
            .protocols(listOf(okhttp3.Protocol.HTTP_1_1))
            .sslSocketFactory(
                trustAllSslSocketFactory,
                trustAllManagers[0] as javax.net.ssl.X509TrustManager
            )
            .hostnameVerifier { _, _ -> true }
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .build()
    }

    /**
     * Dedicated high-throughput client for poster/logo thumbnails so grids and carousels stay instant.
     */
    private val imageClient: OkHttpClient by lazy {
        imageClientInit.set(true)
        OkHttpClient.Builder()
            .dns(this)
            .dispatcher(buildBoundedDispatcher(maxTotal = if (BuildConfig.IS_MOBILE) 12 else 6, maxPerHost = if (BuildConfig.IS_MOBILE) 5 else 4))
            .connectionPool(ConnectionPool(if (BuildConfig.IS_MOBILE) 6 else 4, 30, TimeUnit.SECONDS))
            .sslSocketFactory(
                trustAllSslSocketFactory,
                trustAllManagers[0] as javax.net.ssl.X509TrustManager
            )
            .hostnameVerifier { _, _ -> true }
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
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
