package cu.mitvplus.raat.data.portal

import android.os.Build
import cu.mitvplus.raat.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Authenticator
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Connection
import okhttp3.ConnectionPool
import okhttp3.Credentials
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.Socket
import java.net.URI
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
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
        DohProvider("1.1.1.2", "security.cloudflare-dns.com", "/dns-query"),
        DohProvider("1.0.0.2", "security.cloudflare-dns.com", "/dns-query"),
        DohProvider("8.8.8.8", "dns.google", "/resolve"),
        DohProvider("8.8.4.4", "dns.google", "/resolve"),
        DohProvider("94.140.14.14", "dns.adguard-dns.com", "/resolve"),
        DohProvider("94.140.15.15", "dns.adguard-dns.com", "/resolve"),
        DohProvider("94.140.14.140", "unfiltered.adguard-dns.com", "/resolve"),
        DohProvider("94.140.14.141", "unfiltered.adguard-dns.com", "/resolve"),
        DohProvider("223.5.5.5", "dns.alidns.com", "/resolve"),
        DohProvider("223.6.6.6", "dns.alidns.com", "/resolve"),
        DohProvider("185.222.222.222", "doh.dns.sb", "/dns-query"),
        DohProvider("45.11.45.11", "doh.dns.sb", "/dns-query"),
        DohProvider("45.90.28.0", "dns.nextdns.io", "/dns-query"),
        DohProvider("45.90.30.0", "dns.nextdns.io", "/dns-query"),
        DohProvider("193.110.81.0", "dns0.eu", "/dns-query"),
        DohProvider("185.253.5.0", "dns0.eu", "/dns-query"),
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

    data class ParsedProxy(
        val raw: String,
        val host: String,
        val port: Int,
        val username: String = "",
        val password: String = ""
    )

    data class SystemVsDohReport(
        val host: String,
        val systemOk: Boolean,
        val systemIps: List<String>,
        val systemMs: Long,
        val systemError: String,
        val dohOk: Boolean,
        val dohIps: List<String>,
        val dohMs: Long,
        val dohError: String,
        val mismatch: Boolean,
        val verdict: String
    )

    data class DohReachabilitySummary(
        val reachableCount: Int,
        val totalChecked: Int,
        val fastestProviderIp: String,
        val fastestLatencyMs: Long
    )

    private val cache = ConcurrentHashMap<String, CacheEntry>()
    private val staleCache = ConcurrentHashMap<String, List<InetAddress>>()
    private val lookupLocks = ConcurrentHashMap<String, Any>()
    private val dialIndices = ConcurrentHashMap<String, AtomicInteger>()
    private val providerDownUntil = ConcurrentHashMap<String, Long>()
    private val providerLatencyMs = ConcurrentHashMap<String, Long>()
    private val ipv4Regex = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")
    private val cacheFlyHostRegex = Regex("cachefly|swzablvpm|kyalbhxgw|m3x8o50te|qnrgmzpcw|faolmbghu", RegexOption.IGNORE_CASE)
    private val activeProxyRef = AtomicReference<ParsedProxy?>(null)
    private val sharedClientInit = AtomicBoolean(false)
    private val portalClientInit = AtomicBoolean(false)
    private val imageClientInit = AtomicBoolean(false)
    private val vodPlayerClientInit = AtomicBoolean(false)
    private val maskedVodPlayerClientInit = AtomicBoolean(false)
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
    private val dohRaceExecutor by lazy { Executors.newFixedThreadPool(8) }
    private val prewarmExecutor by lazy { Executors.newFixedThreadPool(3) }

    private fun buildBoundedDispatcher(maxTotal: Int, maxPerHost: Int): Dispatcher =
        Dispatcher().apply {
            maxRequests = maxTotal
            maxRequestsPerHost = maxPerHost
        }

    private val dohClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    return if (isIpv4(hostname)) {
                        listOf(InetAddress.getByName(hostname))
                    } else {
                        throw UnknownHostException("Direct DNS disabled for DoH transport: $hostname")
                    }
                }
            })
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

    private val dynamicProxySelector = object : ProxySelector() {
        override fun select(uri: URI?): List<Proxy> {
            val host = uri?.host?.lowercase(Locale.US).orEmpty()
            if (host == "127.0.0.1" || host == "localhost" || host == "::1") {
                return listOf(Proxy.NO_PROXY)
            }
            val cfg = activeProxyRef.get() ?: return listOf(Proxy.NO_PROXY)
            return listOf(Proxy(Proxy.Type.HTTP, InetSocketAddress(cfg.host, cfg.port)))
        }

        override fun connectFailed(uri: URI?, sa: java.net.SocketAddress?, ioe: IOException?) = Unit
    }

    private val dynamicProxyAuthenticator = Authenticator { _, response ->
        val cfg = activeProxyRef.get() ?: return@Authenticator null
        if (cfg.username.isBlank() && cfg.password.isBlank()) return@Authenticator null
        if (response.request.header("Proxy-Authorization") != null) return@Authenticator null
        val credential = Credentials.basic(cfg.username, cfg.password)
        response.request.newBuilder().header("Proxy-Authorization", credential).build()
    }

    fun parseProxySpec(rawSpec: String): ParsedProxy? {
        val trimmed = rawSpec.trim()
        if (trimmed.isEmpty()) return null
        val normalized = if (trimmed.contains("://")) trimmed else "http://$trimmed"
        val parsed = runCatching { URI(normalized) }.getOrNull() ?: return null
        val host = parsed.host?.trim().orEmpty()
        val port = parsed.port
        if (host.isBlank() || port !in 1..65535) return null
        val userInfo = parsed.userInfo.orEmpty()
        val (user, pass) = if (userInfo.contains(':')) {
            userInfo.substringBefore(':') to userInfo.substringAfter(':')
        } else {
            userInfo to ""
        }
        return ParsedProxy(
            raw = normalized,
            host = host,
            port = port,
            username = user,
            password = pass
        )
    }

    /**
     * Dynamically configures or clears an HTTP upstream proxy for portal, DoH-bypassed CDN,
     * image, and playback traffic. Evicts pooled connections so changes apply immediately.
     */
    fun setUpstreamProxy(rawSpec: String): Boolean {
        val clean = rawSpec.trim()
        val prev = activeProxyRef.get()?.raw.orEmpty()
        if (clean.isEmpty()) {
            activeProxyRef.set(null)
            if (prev.isNotEmpty()) {
                evictIdleConnections()
                cancelAndCloseLiveStreamConnections()
            }
            return true
        }
        val parsed = parseProxySpec(clean) ?: return false
        activeProxyRef.set(parsed)
        if (prev != parsed.raw) {
            evictIdleConnections()
            cancelAndCloseLiveStreamConnections()
        }
        return true
    }

    fun currentUpstreamProxySpec(): String = activeProxyRef.get()?.raw.orEmpty()

    fun isUpstreamProxyActive(): Boolean = activeProxyRef.get() != null

    fun isCacheFlyIp(ip: String?): Boolean {
        val clean = ip?.trim().orEmpty()
        if (clean.isEmpty()) return false
        return clean.startsWith("66.225.") ||
            clean.startsWith("205.234.") ||
            clean.startsWith("167.99.") ||
            clean.startsWith("198.18.") ||
            clean.startsWith("140.99.") ||
            clean.startsWith("199.180.") ||
            clean.startsWith("209.197.") ||
            clean.startsWith("151.139.")
    }

    fun isCacheFlyHost(host: String?, resolvedIp: String? = null): Boolean {
        if (isCacheFlyIp(resolvedIp)) return true
        val h = host?.trim().orEmpty()
        if (h.isEmpty()) return false
        if (cacheFlyHostRegex.containsMatchIn(h)) return true
        val cachedEntry = cache[h.lowercase(Locale.US)]
        return cachedEntry?.addresses?.any { isCacheFlyIp(it.hostAddress) } == true
    }

    fun isIpv4(host: String): Boolean = ipv4Regex.matches(host.trim())

    fun clearCache(host: String? = null) {
        if (host.isNullOrBlank()) {
            cache.clear()
            dialIndices.clear()
        } else {
            val clean = host.trim().lowercase(Locale.US)
            cache.remove(clean)
            dialIndices.remove(clean)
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

    private fun rotateDialOrder(hostKey: String, addresses: List<InetAddress>): List<InetAddress> {
        if (addresses.size <= 1) return addresses
        val counter = dialIndices.computeIfAbsent(hostKey) { AtomicInteger(0) }
        val startIdx = Math.floorMod(counter.getAndIncrement(), addresses.size)
        if (startIdx == 0) return addresses
        return addresses.subList(startIdx, addresses.size) + addresses.subList(0, startIdx)
    }

    override fun lookup(hostname: String): List<InetAddress> {
        val clean = hostname.trim().lowercase()
        if (clean.isEmpty()) throw UnknownHostException("Empty hostname")
        if (isIpv4(clean)) return listOf(InetAddress.getByName(clean))

        val now = System.currentTimeMillis()
        val cached = cache[clean]
        if (cached != null && now < cached.expiresAtMs && cached.addresses.isNotEmpty()) {
            return rotateDialOrder(clean, cached.addresses)
        }

        // Deduplicate concurrent DNS/DoH lookups for the same host (prevents NAT/DoH floods on Starlink Mini)
        val lock = lookupLocks.computeIfAbsent(clean) { Any() }
        synchronized(lock) {
            val freshNow = System.currentTimeMillis()
            val freshCached = cache[clean]
            if (freshCached != null && freshNow < freshCached.expiresAtMs && freshCached.addresses.isNotEmpty()) {
                return rotateDialOrder(clean, freshCached.addresses)
            }

            // Always resolve domains via encrypted DoH first to bypass ISP DNS blocking/poisoning.
            val dohAddresses = queryDohSynchronously(clean)
            if (dohAddresses.isNotEmpty()) {
                cache[clean] = CacheEntry(dohAddresses, freshNow + CACHE_TTL_MS, "doh")
                staleCache[clean] = dohAddresses
                return rotateDialOrder(clean, dohAddresses)
            }

            val bootstrapIps = staticBootstrap[clean]
            if (!bootstrapIps.isNullOrEmpty()) {
                val addrs = bootstrapIps.mapNotNull { runCatching { InetAddress.getByName(it) }.getOrNull() }
                if (addrs.isNotEmpty()) {
                    cache[clean] = CacheEntry(addrs, freshNow + STATIC_TTL_MS, "static")
                    return rotateDialOrder(clean, addrs)
                }
            }

            staleCache[clean]?.takeIf { it.isNotEmpty() }?.let { stale ->
                cache[clean] = CacheEntry(stale, freshNow + 30_000L, "stale")
                return rotateDialOrder(clean, stale)
            }

            val systemAddrs = runCatching { Dns.SYSTEM.lookup(clean) }
                .getOrNull()
                ?.takeIf { it.isNotEmpty() }
                ?.let { list ->
                    val ipv4 = list.filter { it is java.net.Inet4Address }
                    ipv4.ifEmpty { list }
                }
                .orEmpty()
            if (systemAddrs.isNotEmpty()) {
                cache[clean] = CacheEntry(systemAddrs, freshNow + 30_000L, "system")
                return rotateDialOrder(clean, systemAddrs)
            }

            throw UnknownHostException("DNS resolution failed for $hostname")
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
        val pool = ready.ifEmpty { providers }
        if (pool.isEmpty()) return emptyList()

        // Race top 6 ready DoH resolvers immediately; if unresolved after 600ms, fire remaining ready resolvers
        val firstBatch = pool.take(6)
        val secondBatch = if (pool.size > 6) pool.drop(6) else emptyList()
        val completionService = java.util.concurrent.ExecutorCompletionService<Pair<List<InetAddress>, Boolean>>(dohRaceExecutor)
        val futures = mutableListOf<java.util.concurrent.Future<Pair<List<InetAddress>, Boolean>>>()
        firstBatch.forEach { provider ->
            futures += completionService.submit { queryDohProvider(host, provider) }
        }

        var nxDomainCount = 0
        var secondBatchLaunched = secondBatch.isEmpty()
        try {
            val totalDeadlineNs = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(2_400L)
            val staggerDeadlineNs = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(600L)
            var remaining = futures.size
            while (remaining > 0 || !secondBatchLaunched) {
                val nowNs = System.nanoTime()
                if (nowNs >= totalDeadlineNs) break
                val nextWakeNs = if (!secondBatchLaunched) {
                    minOf(totalDeadlineNs, staggerDeadlineNs)
                } else {
                    totalDeadlineNs
                }
                val waitNs = (nextWakeNs - nowNs).coerceAtLeast(1L)
                val done = if (remaining > 0) completionService.poll(waitNs, TimeUnit.NANOSECONDS) else null
                if (done != null) {
                    remaining--
                    val (ips, isNxDomain) = runCatching { done.get() }.getOrDefault(emptyList<InetAddress>() to false)
                    if (ips.isNotEmpty()) {
                        return ips
                    }
                    if (isNxDomain) {
                        nxDomainCount++
                        if (nxDomainCount >= 3) return emptyList()
                    }
                }
                if (!secondBatchLaunched && (remaining == 0 || System.nanoTime() >= staggerDeadlineNs)) {
                    secondBatchLaunched = true
                    secondBatch.forEach { provider ->
                        futures += completionService.submit { queryDohProvider(host, provider) }
                        remaining++
                    }
                }
            }
        } finally {
            futures.forEach { it.cancel(true) }
        }
        return emptyList()
    }

    /**
     * Compares ISP/system DNS against encrypted DoH (bypassing caches) to detect ISP DNS poisoning/hijacking.
     */
    fun lookupSystemVsDoh(host: String): SystemVsDohReport {
        val clean = host.trim().lowercase(Locale.US)
        if (clean.isEmpty() || isIpv4(clean)) {
            return SystemVsDohReport(
                host = clean,
                systemOk = true,
                systemIps = listOf(clean),
                systemMs = 0L,
                systemError = "",
                dohOk = true,
                dohIps = listOf(clean),
                dohMs = 0L,
                dohError = "",
                mismatch = false,
                verdict = "ok"
            )
        }
        var sysOk = false
        var sysIps = emptyList<String>()
        var sysErr = ""
        val sysStart = System.currentTimeMillis()
        try {
            val resolved = Dns.SYSTEM.lookup(clean)
            sysIps = resolved.mapNotNull { it.hostAddress }.filter { isIpv4(it) }.distinct()
            sysOk = sysIps.isNotEmpty()
            if (!sysOk) sysErr = "sin registros IPv4"
        } catch (e: Exception) {
            sysErr = e.message ?: "error DNS local"
        }
        val sysMs = (System.currentTimeMillis() - sysStart).coerceAtLeast(1L)

        val dohStart = System.currentTimeMillis()
        var dohErr = ""
        val dohIps = try {
            queryDohSynchronously(clean).mapNotNull { it.hostAddress }.filter { isIpv4(it) }.distinct()
        } catch (e: Exception) {
            dohErr = e.message ?: "sin respuesta DoH"
            emptyList()
        }
        val dohOk = dohIps.isNotEmpty()
        if (!dohOk && dohErr.isEmpty()) dohErr = "sin respuesta DoH"
        val dohMs = (System.currentTimeMillis() - dohStart).coerceAtLeast(1L)

        val mismatch = sysOk && dohOk && sysIps.none { it in dohIps }
        val verdict = when {
            mismatch -> "dns-distinto"
            !sysOk && dohOk -> "dns-local-falla"
            dohOk -> "ok"
            else -> "doh-sin-respuesta"
        }
        return SystemVsDohReport(
            host = clean,
            systemOk = sysOk,
            systemIps = sysIps,
            systemMs = sysMs,
            systemError = sysErr,
            dohOk = dohOk,
            dohIps = dohIps,
            dohMs = dohMs,
            dohError = dohErr,
            mismatch = mismatch,
            verdict = verdict
        )
    }

    /**
     * Tests TCP/DoH reachability across the full configured DoH resolver pool for diagnostics Layer 2.
     */
    fun probeDohReachability(testHost: String = "one.one.one.one"): DohReachabilitySummary {
        val sample = providers.take(10)
        val completionService = java.util.concurrent.ExecutorCompletionService<Pair<String, Long>>(dohRaceExecutor)
        val futures = sample.map { provider ->
            completionService.submit {
                val t0 = System.currentTimeMillis()
                val (ips, _) = queryDohProvider(testHost, provider)
                val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                if (ips.isNotEmpty()) provider.ip to elapsed else "" to Long.MAX_VALUE
            }
        }
        var okCount = 0
        var bestIp = ""
        var bestMs = Long.MAX_VALUE
        try {
            val deadlineNs = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(3_000L)
            repeat(futures.size) {
                val waitNs = (deadlineNs - System.nanoTime()).coerceAtLeast(1L)
                val f = completionService.poll(waitNs, TimeUnit.NANOSECONDS) ?: return@repeat
                val (ip, ms) = runCatching { f.get() }.getOrDefault("" to Long.MAX_VALUE)
                if (ip.isNotEmpty()) {
                    okCount++
                    if (ms < bestMs) {
                        bestMs = ms
                        bestIp = ip
                    }
                }
            }
        } finally {
            futures.forEach { it.cancel(true) }
        }
        return DohReachabilitySummary(
            reachableCount = okCount,
            totalChecked = sample.size,
            fastestProviderIp = bestIp,
            fastestLatencyMs = if (bestMs == Long.MAX_VALUE) 0L else bestMs
        )
    }

    fun sharedOkHttpClient(): OkHttpClient = sharedClient

    fun portalOkHttpClient(): OkHttpClient = portalClient

    fun playerStreamOkHttpClient(): OkHttpClient = playerStreamOkHttpClient(maskCacheFlySni = false)

    fun playerStreamOkHttpClient(maskCacheFlySni: Boolean): OkHttpClient {
        val bundle = getOrCreateLiveClientBundle()
        return if (maskCacheFlySni) bundle.maskedSniClient else bundle.client
    }

    fun rawPlayerStreamOkHttpClient(): OkHttpClient = getOrCreateLiveClientBundle().client

    fun playerVodStreamOkHttpClient(): OkHttpClient = playerVodStreamOkHttpClient(maskCacheFlySni = false)

    fun playerVodStreamOkHttpClient(maskCacheFlySni: Boolean): OkHttpClient =
        if (maskCacheFlySni) maskedVodPlayerStreamClient else vodPlayerStreamClient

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
                if (maskedVodPlayerClientInit.get()) runCatching { maskedVodPlayerStreamClient.connectionPool.evictAll() }
                if (youtubeVodClientInit.get()) runCatching { youtubeVodPlayerStreamClient.connectionPool.evictAll() }
            }
        }
    }

    private val sharedClient: OkHttpClient by lazy {
        sharedClientInit.set(true)
        OkHttpClient.Builder()
            .dns(this)
            .proxySelector(dynamicProxySelector)
            .proxyAuthenticator(dynamicProxyAuthenticator)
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

    private val trustAllSslSocketFactory: SSLSocketFactory by lazy {
        javax.net.ssl.SSLContext.getInstance("TLS").apply {
            init(null, trustAllManagers, java.security.SecureRandom())
        }.socketFactory
    }

    /**
     * SSLSocketFactory wrapper that overrides TLS SNI to "cachefly.net" while leaving HTTP Host
     * headers untouched. Bypasses ISP/CDN SNI blocking on CacheFly edge nodes (returns 403/timeout otherwise).
     */
    private val cacheFlyMaskedSslSocketFactory: SSLSocketFactory by lazy {
        object : SSLSocketFactory() {
            private fun applySni(socket: Socket): Socket {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && socket is SSLSocket) {
                    runCatching {
                        val params = socket.sslParameters
                        params.serverNames = listOf(SNIHostName("cachefly.net"))
                        socket.sslParameters = params
                    }
                }
                return socket
            }

            override fun getDefaultCipherSuites(): Array<String> = trustAllSslSocketFactory.defaultCipherSuites
            override fun getSupportedCipherSuites(): Array<String> = trustAllSslSocketFactory.supportedCipherSuites
            override fun createSocket(): Socket = applySni(trustAllSslSocketFactory.createSocket())
            override fun createSocket(s: Socket?, host: String?, port: Int, autoClose: Boolean): Socket =
                applySni(trustAllSslSocketFactory.createSocket(s, host, port, autoClose))
            override fun createSocket(host: String?, port: Int): Socket =
                applySni(trustAllSslSocketFactory.createSocket(host, port))
            override fun createSocket(host: String?, port: Int, localHost: InetAddress?, localPort: Int): Socket =
                applySni(trustAllSslSocketFactory.createSocket(host, port, localHost, localPort))
            override fun createSocket(host: InetAddress?, port: Int): Socket =
                applySni(trustAllSslSocketFactory.createSocket(host, port))
            override fun createSocket(address: InetAddress?, port: Int, localAddress: InetAddress?, localPort: Int): Socket =
                applySni(trustAllSslSocketFactory.createSocket(address, port, localAddress, localPort))
        }
    }

    /**
     * OkHttpClient matching the repo's rejectUnauthorized: false + DNS resolution
     * for Magis portal hosts, edge CDNs, TvPlus, and MovieZone APIs.
     */
    private val portalClient: OkHttpClient by lazy {
        portalClientInit.set(true)
        OkHttpClient.Builder()
            .dns(this)
            .proxySelector(dynamicProxySelector)
            .proxyAuthenticator(dynamicProxyAuthenticator)
            .dispatcher(buildBoundedDispatcher(maxTotal = 32, maxPerHost = 12))
            .connectionPool(ConnectionPool(16, 180, TimeUnit.SECONDS))
            .sslSocketFactory(
                trustAllSslSocketFactory,
                trustAllManagers[0] as javax.net.ssl.X509TrustManager
            )
            .hostnameVerifier { _, _ -> true }
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    /**
     * Dedicated long-lived VOD OkHttpClient with HTTP/1.1 keep-alive pooling (180s)
     * and generous readTimeout so long VBR VOD streams reuse warm TCP/TLS sockets without stalling.
     */
    private val vodPlayerStreamClient: OkHttpClient by lazy {
        vodPlayerClientInit.set(true)
        OkHttpClient.Builder()
            .dns(this)
            .proxySelector(dynamicProxySelector)
            .proxyAuthenticator(dynamicProxyAuthenticator)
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

    private val maskedVodPlayerStreamClient: OkHttpClient by lazy {
        maskedVodPlayerClientInit.set(true)
        vodPlayerStreamClient.newBuilder()
            .sslSocketFactory(
                cacheFlyMaskedSslSocketFactory,
                trustAllManagers[0] as javax.net.ssl.X509TrustManager
            )
            .build()
    }

    /**
     * Dedicated OkHttpClient for YouTube googlevideo.com chunked Range requests & HLS segments.
     */
    private val youtubeVodPlayerStreamClient: OkHttpClient by lazy {
        youtubeVodClientInit.set(true)
        OkHttpClient.Builder()
            .dns(this)
            .proxySelector(dynamicProxySelector)
            .proxyAuthenticator(dynamicProxyAuthenticator)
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
                .proxySelector(dynamicProxySelector)
                .proxyAuthenticator(dynamicProxyAuthenticator)
                .dispatcher(buildBoundedDispatcher(maxTotal = 24, maxPerHost = 12))
                .connectionPool(ConnectionPool(8, 60, TimeUnit.SECONDS))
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
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .followRedirects(true)
                .followSslRedirects(true)
                .build()
            val maskedClient = client.newBuilder()
                .sslSocketFactory(
                    cacheFlyMaskedSslSocketFactory,
                    trustAllManagers[0] as javax.net.ssl.X509TrustManager
                )
                .build()
            val created = LiveClientBundle(freshGen, client, maskedClient, openSockets)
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
            .proxySelector(dynamicProxySelector)
            .proxyAuthenticator(dynamicProxyAuthenticator)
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
     * Dedicated high-throughput client for poster/logo thumbnails so grids and carousels stay instant.
     */
    private val imageClient: OkHttpClient by lazy {
        imageClientInit.set(true)
        OkHttpClient.Builder()
            .dns(this)
            .proxySelector(dynamicProxySelector)
            .proxyAuthenticator(dynamicProxyAuthenticator)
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
