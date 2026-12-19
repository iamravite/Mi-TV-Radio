package cu.mitvplus.raat.data.portal

import android.os.Build
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Resolutor DNS-over-HTTPS (DoH) portado punto por punto de `dnsx.js` (MiTVPlus),
 * con soporte para marcación a IP literal + SNI real y proveedor OkHttp [Dns].
 */
object DnsXResolver : Dns {

    private const val CACHE_MS = 600_000L // 6e5
    private const val SYSTEM_CACHE_MS = 60_000L // 6e4
    private const val DOH_TIMEOUT_MS = 5_000L // 5e3
    private const val PROBE_TIMEOUT_MS = 4_000 // 4e3
    private const val DOH_DOWN_MS = 20_000L // 2e4
    private const val PROVIDER_COOLDOWN_MS = 45_000L // 45e3
    private const val SYSTEM_LOOKUP_TIMEOUT_MS = 2_500L
    private const val STATIC_TTL_MS = 90_000L // 9e4
    private const val DOH_INITIAL_BATCH = 6
    private const val DOH_SPILLOVER_DELAY_MS = 600L
    private const val LIVE_HEALTH_QUARANTINE_MS = 45_000L
    private const val LIVE_HEALTH_TTL_MS = 10 * 60_000L
    private const val LIVE_SERVER_PENALTY_MS = 5 * 60_000L
    private const val LIVE_SERVER_PROVEN_TTL_MS = 20 * 60_000L
    private const val LIVE_PROBE_TIMEOUT_MS = 1_500

    private data class LiveEndpointHealth(
        val quarantinedUntilMs: Long = 0L,
        val lastSuccessMs: Long = 0L,
        val lastRttMs: Long = Long.MAX_VALUE,
        val consecutiveFailures: Int = 0
    )

    private val liveEndpointHealth = ConcurrentHashMap<String, LiveEndpointHealth>()
    private val liveServerHealth = ConcurrentHashMap<String, LiveEndpointHealth>()

    const val PLAYBACK_RESOLVE_TAG = "playback_resolve"
    const val CATALOG_SYNC_TAG = "catalog_sync"

    class PlaybackResolveTag : AbstractCoroutineContextElement(Key) {
        companion object Key : CoroutineContext.Key<PlaybackResolveTag>
    }

    class CatalogSyncTag : AbstractCoroutineContextElement(Key) {
        companion object Key : CoroutineContext.Key<CatalogSyncTag>
    }

    data class DohProvider(
        val ip: String,
        val sni: String,
        val path: String
    )

    data class CacheEntry(
        val ips: List<String>,
        val at: Long,
        val ttl: Long,
        val source: String
    )

    data class ResolveResult(
        val host: String,
        val ips: List<String>,
        val source: String,
        val at: Long
    )

    data class CacheSummaryEntry(
        val host: String,
        val ips: List<String>,
        val source: String,
        val ageMs: Long
    )

    val PROVIDERS: List<DohProvider> = listOf(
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

    private val STATIC_BOOTSTRAP: Map<String, List<String>> = mapOf(
        "mptec.dhkrxuzcy.com" to listOf("104.21.83.57", "172.67.214.241"),
        "ftmrmy.jdfey0cd.com" to listOf("104.21.77.97", "172.67.206.119"),
        "fuxok.nguvmqhpk.com" to listOf("104.21.1.145", "172.67.129.108"),
        "eajmnp.hcgv1dt8.com" to listOf("172.67.215.237", "104.21.16.208"),
        "hinumz.a878kkoyc.com" to listOf("172.67.140.134", "104.21.94.218"),
        "krdwvd.swcaw7qx.com" to listOf("172.67.139.240", "104.21.65.29"),
        "osuhk.m3x8o50te.com" to listOf("172.67.164.28", "104.21.65.148"),
        "oogoy.f30c96w8.com" to listOf("104.21.36.120", "172.67.193.253")
    )

    private val ipv4Regex = Regex("""^\d{1,3}(\.\d{1,3}){3}$""")
    private val cacheFlyHostRegex = Regex(
        """swzablvpm|kyalbhxgw|m3x8o50te|qnrgmzpcw|faolmbghu""",
        RegexOption.IGNORE_CASE
    )

    private val cache = ConcurrentHashMap<String, CacheEntry>()
    private val dialIndex = ConcurrentHashMap<String, Int>()
    private val providerDown = ConcurrentHashMap<String, Long>()
    private val hostLocks = ConcurrentHashMap<String, Any>()

    @Volatile
    private var mode: String = "auto"

    @Volatile
    private var unstableNetworkMode: Boolean = false

    @Volatile
    private var dohDownUntil: Long = 0L

    private val sharedClientInit = AtomicBoolean(false)
    private val portalClientInit = AtomicBoolean(false)
    private val imageClientInit = AtomicBoolean(false)
    private val vodPlayerClientInit = AtomicBoolean(false)
    private val youtubeVodClientInit = AtomicBoolean(false)
    private val downloadClientInit = AtomicBoolean(false)
    private val livePlayerClientInit = AtomicBoolean(false)
    private val directLiveHlsClientInit = AtomicBoolean(false)

    private val _networkChangeVersion = MutableStateFlow(0L)
    val networkChangeVersion: StateFlow<Long> = _networkChangeVersion.asStateFlow()

    private val dohExecutor by lazy {
        Executors.newCachedThreadPool { r ->
            Thread(r, "dnsx-doh").apply { isDaemon = true }
        }
    }

    private val dohScheduler: ScheduledExecutorService by lazy {
        Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "dnsx-timer").apply { isDaemon = true }
        }
    }

    private val socketTeardownExecutor by lazy {
        Executors.newSingleThreadExecutor { r ->
            Thread(r, "dnsx-teardown").apply { isDaemon = true }
        }
    }

    private fun now(): Long = System.currentTimeMillis()

    fun mode(): String = mode

    fun isUnstableNetworkMode(): Boolean = unstableNetworkMode

    fun setUnstableNetworkMode(enabled: Boolean) {
        unstableNetworkMode = enabled
    }

    fun setMode(newMode: String) {
        val normalized = when (newMode.trim().lowercase()) {
            "system", "direct", "directo" -> "system"
            "doh", "secure", "seguro" -> "doh"
            else -> "auto"
        }
        if (mode == normalized) return
        mode = normalized
        dohDownUntil = 0L
        providerDown.clear()
        clearCache()
    }

    fun isIpv4(host: String?): Boolean = ipv4Regex.matches(host.orEmpty().trim())

    private fun uniq(items: List<String>): List<String> {
        val out = ArrayList<String>(items.size)
        for (item in items) {
            if (item.isNotEmpty() && item !in out) {
                out.add(item)
            }
        }
        return out
    }

    private fun keep(host: String, ips: List<String>, source: String, ttlMs: Long = CACHE_MS): CacheEntry {
        val entry = CacheEntry(
            ips = uniq(ips),
            at = now(),
            ttl = if (ttlMs > 0L) ttlMs else CACHE_MS,
            source = source
        )
        cache[host] = entry
        return entry
    }

    fun cached(host: String?): CacheEntry? {
        val key = host?.trim()?.lowercase().orEmpty()
        if (key.isEmpty()) return null
        val n = cache[key] ?: return null
        return if (now() - n.at > n.ttl) null else n
    }

    fun cachedIpsFor(host: String?): List<String> {
        val clean = host?.trim()?.lowercase().orEmpty()
        if (clean.isEmpty()) return emptyList()
        if (isIpv4(clean)) return listOf(clean)
        return cached(clean)?.ips.orEmpty()
    }

    fun clearCache(host: String? = null) {
        val clean = host?.trim()?.lowercase().orEmpty()
        if (clean.isNotEmpty()) {
            cache.remove(clean)
        } else {
            cache.clear()
            dialIndex.clear()
        }
    }

    fun summary(): List<CacheSummaryEntry> {
        val t = now()
        return cache.entries.map { (host, entry) ->
            CacheSummaryEntry(
                host = host,
                ips = entry.ips,
                source = entry.source,
                ageMs = (t - entry.at).coerceAtLeast(0L)
            )
        }
    }

    fun dial(host: String?, ips: List<String>): String {
        if (ips.isEmpty()) return ""
        if (ips.size == 1) return ips[0]
        val key = host?.trim()?.lowercase().orEmpty()
        val nextIdx = synchronized(dialIndex) {
            val prev = dialIndex[key] ?: 0
            val next = (prev + 1) % ips.size
            dialIndex[key] = next
            next
        }
        return ips[nextIdx]
    }

    fun rotateHostIp(host: String?) {
        val clean = host?.trim()?.lowercase().orEmpty()
        if (clean.isEmpty() || isIpv4(clean)) return
        val existing = cached(clean)
        if (existing != null && existing.ips.size > 1) {
            dial(clean, existing.ips)
        } else {
            cache.remove(clean)
        }
    }

    fun markLiveEndpointSuccess(hostOrIp: String?, rttMs: Long = 0L) {
        val key = hostOrIp?.trim()?.lowercase().orEmpty()
        if (key.isEmpty()) return
        val t = now()
        liveEndpointHealth[key] = LiveEndpointHealth(
            quarantinedUntilMs = 0L,
            lastSuccessMs = t,
            lastRttMs = if (rttMs > 0L) rttMs else (liveEndpointHealth[key]?.lastRttMs ?: 100L),
            consecutiveFailures = 0
        )
    }

    fun markLiveEndpointFailure(hostOrIp: String?) {
        val key = hostOrIp?.trim()?.lowercase().orEmpty()
        if (key.isEmpty()) return
        val t = now()
        val prev = liveEndpointHealth[key]
        val fails = (prev?.consecutiveFailures ?: 0) + 1
        val cooldown = if (fails >= 2) LIVE_HEALTH_QUARANTINE_MS else LIVE_HEALTH_QUARANTINE_MS / 2
        liveEndpointHealth[key] = LiveEndpointHealth(
            quarantinedUntilMs = t + cooldown,
            lastSuccessMs = prev?.lastSuccessMs ?: 0L,
            lastRttMs = Long.MAX_VALUE,
            consecutiveFailures = fails
        )
    }

    fun isLiveEndpointQuarantined(hostOrIp: String?): Boolean {
        val key = hostOrIp?.trim()?.lowercase().orEmpty()
        if (key.isEmpty()) return false
        val h = liveEndpointHealth[key] ?: return false
        return now() < h.quarantinedUntilMs
    }

    private fun normalizeServerHost(hostOrUrl: String?): String {
        val raw = hostOrUrl?.trim().orEmpty()
        if (raw.isEmpty()) return ""
        val noScheme = if ("://" in raw) {
            raw.substringAfter("://").substringBefore('/')
        } else {
            raw.substringBefore('/')
        }
        val clean = noScheme.substringBefore(':').trim().lowercase()
        if (clean.isEmpty() || clean == "127.0.0.1" || clean == "localhost" || isIpv4(clean)) return ""
        return clean
    }

    fun markLiveServerProven(hostOrUrl: String?, rttMs: Long = 0L) {
        val key = normalizeServerHost(hostOrUrl)
        if (key.isEmpty()) return
        val t = now()
        val prev = liveServerHealth[key]
        liveServerHealth[key] = LiveEndpointHealth(
            quarantinedUntilMs = 0L,
            lastSuccessMs = t,
            lastRttMs = if (rttMs > 0L) rttMs else (prev?.lastRttMs?.takeIf { it < Long.MAX_VALUE } ?: 120L),
            consecutiveFailures = 0
        )
    }

    fun markLiveServerPenalized(hostOrUrl: String?, cooldownMs: Long = LIVE_SERVER_PENALTY_MS) {
        val key = normalizeServerHost(hostOrUrl)
        if (key.isEmpty()) return
        val t = now()
        val prev = liveServerHealth[key]
        val fails = (prev?.consecutiveFailures ?: 0) + 1
        liveServerHealth[key] = LiveEndpointHealth(
            quarantinedUntilMs = t + cooldownMs.coerceAtLeast(30_000L),
            lastSuccessMs = 0L,
            lastRttMs = Long.MAX_VALUE,
            consecutiveFailures = fails
        )
    }

    fun isLiveServerPenalized(hostOrUrl: String?): Boolean {
        val key = normalizeServerHost(hostOrUrl)
        if (key.isEmpty()) return false
        val h = liveServerHealth[key] ?: return false
        val t = now()
        if (t >= h.quarantinedUntilMs) {
            if (h.quarantinedUntilMs > 0L && h.lastSuccessMs == 0L) {
                liveServerHealth.remove(key, h)
            }
            return false
        }
        return true
    }

    fun isLiveServerProven(hostOrUrl: String?): Boolean {
        val key = normalizeServerHost(hostOrUrl)
        if (key.isEmpty()) return false
        val h = liveServerHealth[key] ?: return false
        val t = now()
        if (t < h.quarantinedUntilMs) return false
        return h.lastSuccessMs > 0L && (t - h.lastSuccessMs) < LIVE_SERVER_PROVEN_TTL_MS
    }

    fun liveServerRttMs(hostOrUrl: String?): Long {
        val key = normalizeServerHost(hostOrUrl)
        if (key.isEmpty()) return Long.MAX_VALUE
        val h = liveServerHealth[key] ?: return Long.MAX_VALUE
        return h.lastRttMs
    }

    fun hasAnyProvenLiveServer(): Boolean {
        val t = now()
        return liveServerHealth.values.any { h ->
            t >= h.quarantinedUntilMs && h.lastSuccessMs > 0L && (t - h.lastSuccessMs) < LIVE_SERVER_PROVEN_TTL_MS
        }
    }

    fun provenLiveServerHosts(): List<String> {
        val t = now()
        return liveServerHealth.entries
            .filter { (_, h) ->
                t >= h.quarantinedUntilMs && h.lastSuccessMs > 0L && (t - h.lastSuccessMs) < LIVE_SERVER_PROVEN_TTL_MS
            }
            .sortedBy { it.value.lastRttMs }
            .map { it.key }
    }

    fun penalizedLiveServerHostsWithRemainingSec(): List<Pair<String, Long>> {
        val t = now()
        return liveServerHealth.entries
            .mapNotNull { (host, h) ->
                val remMs = h.quarantinedUntilMs - t
                if (remMs > 0L) host to ((remMs + 999L) / 1000L) else null
            }
            .sortedByDescending { it.second }
    }

    fun clearLiveServerPenalties() {
        liveServerHealth.clear()
        liveEndpointHealth.clear()
    }

    fun pickPreferredLiveIp(host: String?, ips: List<String>, excludeIp: String = ""): String {
        if (ips.isEmpty()) return ""
        val candidates = if (excludeIp.isNotEmpty() && ips.size > 1) {
            ips.filter { it != excludeIp }.ifEmpty { ips }
        } else {
            ips
        }
        val t = now()
        val healthy = candidates.filter { ip ->
            val h = liveEndpointHealth[ip]
            h == null || t >= h.quarantinedUntilMs
        }
        val pool = healthy.ifEmpty { candidates }
        return pool.minByOrNull { ip ->
            val h = liveEndpointHealth[ip]
            when {
                h != null && t < h.quarantinedUntilMs -> 2_000_000_000L + h.quarantinedUntilMs
                h != null && h.lastSuccessMs > 0L && t - h.lastSuccessMs < LIVE_HEALTH_TTL_MS -> h.lastRttMs
                else -> 1_000_000_000L
            }
        } ?: dial(host, pool)
    }

    fun orderLiveHosts(hosts: List<String>): List<String> {
        if (hosts.size <= 1) return hosts
        val t = now()
        return hosts.withIndex()
            .sortedBy { (idx, rawHost) ->
                val key = rawHost.trim().lowercase()
                val h = liveEndpointHealth[key]
                val tier = when {
                    h != null && t < h.quarantinedUntilMs -> 2
                    h != null && h.lastSuccessMs > 0L && t - h.lastSuccessMs < LIVE_HEALTH_TTL_MS -> 0
                    else -> 1
                }
                val rtt = if (tier == 0 && h != null) h.lastRttMs.coerceIn(0L, 999_999L) else 500_000L
                tier * 10_000_000L + rtt * 10L + idx
            }
            .map { it.value }
    }

    /**
     * Probes live CDN hosts in parallel (short TCP check, no media download) only when a host lacks
     * recent health information or its quarantine window expired, updating health rankings.
     */
    fun probeLiveHostsIfNeeded(
        hosts: List<String>,
        portForHost: (String) -> Int,
        maxWaitMs: Long = 1_800L
    ) {
        val t = now()
        val toProbe = hosts
            .map { it.trim().lowercase() }
            .distinct()
            .filter { host ->
                host.isNotEmpty() && run {
                    val h = liveEndpointHealth[host]
                    h == null ||
                        (t >= h.quarantinedUntilMs && (h.lastSuccessMs == 0L || t - h.lastSuccessMs >= LIVE_HEALTH_TTL_MS))
                }
            }
        if (toProbe.isEmpty()) return
        val latch = java.util.concurrent.CountDownLatch(toProbe.size)
        for (host in toProbe) {
            dohExecutor.execute {
                try {
                    val resolvedIp = cachedIpsFor(host).firstOrNull()
                        ?: resolveMediaHost(host).getOrNull()?.ips?.firstOrNull()
                    val target = resolvedIp ?: host
                    val port = portForHost(host)
                    val start = now()
                    val ok = try {
                        Socket().use { sock ->
                            sock.connect(InetSocketAddress(target, port), LIVE_PROBE_TIMEOUT_MS)
                        }
                        true
                    } catch (_: Exception) {
                        false
                    }
                    val rtt = (now() - start).coerceAtLeast(1L)
                    if (ok) {
                        markLiveEndpointSuccess(host, rtt)
                        if (!resolvedIp.isNullOrEmpty()) markLiveEndpointSuccess(resolvedIp, rtt)
                    } else {
                        markLiveEndpointFailure(host)
                        if (!resolvedIp.isNullOrEmpty()) markLiveEndpointFailure(resolvedIp)
                    }
                } finally {
                    latch.countDown()
                }
            }
        }
        try {
            latch.await(maxWaitMs.coerceAtLeast(500L), TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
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

    private fun providerReady(provider: DohProvider): Boolean {
        return now() >= (providerDown[provider.ip] ?: 0L)
    }

    private fun providerFailed(provider: DohProvider) {
        providerDown[provider.ip] = now() + PROVIDER_COOLDOWN_MS
    }

    private fun providerOk(provider: DohProvider) {
        providerDown[provider.ip] = 0L
        dohDownUntil = 0L
    }

    private data class DohOutcome(
        val ips: List<String> = emptyList(),
        val errorMessage: String? = null,
        val soft: Boolean = false
    )

    private data class PinnedDohDns(val sni: String, val ip: String) : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val ipAddr = InetAddress.getByName(ip)
            return listOf(InetAddress.getByAddress(sni, ipAddr.address))
        }
    }

    private val dohConnectionPool by lazy { ConnectionPool(24, 60, TimeUnit.SECONDS) }
    private val dohDispatcher by lazy {
        Dispatcher(dohExecutor).apply {
            maxRequests = 40
            maxRequestsPerHost = 8
        }
    }
    private val dohBaseClient by lazy {
        OkHttpClient.Builder()
            .dispatcher(dohDispatcher)
            .connectionPool(dohConnectionPool)
            .protocols(listOf(Protocol.HTTP_1_1))
            .sslSocketFactory(
                trustAllSslSocketFactory,
                trustAllManagers[0] as X509TrustManager
            )
            .hostnameVerifier { _, _ -> true }
            .connectTimeout(DOH_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(DOH_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .callTimeout(DOH_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .build()
    }
    private val dohClientsByProvider = ConcurrentHashMap<String, OkHttpClient>()

    private fun clientForProvider(provider: DohProvider): OkHttpClient {
        return dohClientsByProvider.computeIfAbsent(provider.ip) {
            dohBaseClient.newBuilder()
                .dns(PinnedDohDns(provider.sni, provider.ip))
                .build()
        }
    }

    private fun dohQuery(
        host: String,
        provider: DohProvider,
        onCallCreated: (Call) -> Unit
    ): DohOutcome {
        val encoded = URLEncoder.encode(host, "UTF-8")
        val url = "https://${provider.sni}${provider.path}?name=$encoded&type=A"
        val req = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/dns-json")
            .header("Host", provider.sni)
            .header("User-Agent", "MiTVPlus/1.0")
            .build()
        val call = clientForProvider(provider).newCall(req)
        onCallCreated(call)
        return try {
            call.execute().use { resp ->
                if (resp.code != 200) {
                    val soft = resp.code in 400..499 && resp.code != 429
                    return DohOutcome(
                        errorMessage = "DoH ${provider.ip}: HTTP ${resp.code}",
                        soft = soft
                    )
                }
                val raw = resp.body?.string().orEmpty()
                val json = try {
                    JSONObject(raw)
                } catch (_: Exception) {
                    return DohOutcome(
                        errorMessage = "DoH ${provider.ip}: respuesta no JSON",
                        soft = false
                    )
                }
                val answers = json.optJSONArray("Answer")
                val ips = ArrayList<String>(4)
                if (answers != null) {
                    for (i in 0 until answers.length()) {
                        val rec = answers.optJSONObject(i) ?: continue
                        if (rec.optInt("type", -1) == 1) {
                            val data = rec.optString("data", "").trim()
                            if (isIpv4(data)) {
                                ips.add(data)
                            }
                        }
                    }
                }
                if (ips.isEmpty()) {
                    return DohOutcome(
                        errorMessage = "DoH ${provider.ip}: sin registros A",
                        soft = true
                    )
                }
                DohOutcome(ips = ips)
            }
        } catch (t: Throwable) {
            val msg = t.message ?: t.javaClass.simpleName
            DohOutcome(errorMessage = "DoH ${provider.ip}: $msg", soft = false)
        }
    }

    fun queryDoh(host: String, maxWaitMs: Long = DOH_TIMEOUT_MS + DOH_SPILLOVER_DELAY_MS + 500L): Result<List<String>> {
        val list = PROVIDERS.filter { providerReady(it) }
        if (list.isEmpty()) {
            return Result.failure(UnknownHostException("DoH en cuarentena en esta red"))
        }

        val done = AtomicBoolean(false)
        val pending = AtomicInteger(list.size)
        val lock = Any()
        val winnerRef = arrayOfNulls<List<String>>(1)
        val errs = ArrayList<String>(list.size)
        val activeCalls = java.util.Collections.synchronizedList(ArrayList<Call>(list.size))
        val latch = java.util.concurrent.CountDownLatch(1)

        fun finishSuccess(ips: List<String>) {
            if (done.compareAndSet(false, true)) {
                dohDownUntil = 0L
                winnerRef[0] = ips
                latch.countDown()
                synchronized(activeCalls) {
                    for (c in activeCalls) {
                        runCatching { c.cancel() }
                    }
                }
            }
        }

        fun finishFailure() {
            if (done.compareAndSet(false, true)) {
                dohDownUntil = now() + DOH_DOWN_MS
                latch.countDown()
            }
        }

        fun attempt(provider: DohProvider) {
            if (done.get()) return
            dohExecutor.execute {
                if (done.get()) {
                    if (pending.decrementAndGet() == 0) finishFailure()
                    return@execute
                }
                val outcome = dohQuery(host, provider) { call ->
                    activeCalls.add(call)
                    if (done.get()) {
                        runCatching { call.cancel() }
                    }
                }
                if (done.get()) return@execute
                if (outcome.errorMessage != null) {
                    if (!outcome.soft) {
                        providerFailed(provider)
                    }
                    synchronized(errs) {
                        errs.add(outcome.errorMessage)
                    }
                    if (pending.decrementAndGet() == 0) {
                        finishFailure()
                    }
                } else if (outcome.ips.isNotEmpty()) {
                    providerOk(provider)
                    finishSuccess(outcome.ips)
                } else {
                    if (pending.decrementAndGet() == 0) {
                        finishFailure()
                    }
                }
            }
        }

        val initialCount = minOf(DOH_INITIAL_BATCH, list.size)
        for (i in 0 until initialCount) {
            attempt(list[i])
        }
        val spilloverFuture = if (list.size > DOH_INITIAL_BATCH) {
            dohScheduler.schedule({
                if (!done.get()) {
                    for (k in DOH_INITIAL_BATCH until list.size) {
                        attempt(list[k])
                    }
                }
            }, DOH_SPILLOVER_DELAY_MS, TimeUnit.MILLISECONDS)
        } else {
            null
        }

        try {
            latch.await(maxWaitMs.coerceAtLeast(500L), TimeUnit.MILLISECONDS)
        } catch (ie: InterruptedException) {
            Thread.currentThread().interrupt()
        } finally {
            spilloverFuture?.cancel(false)
            synchronized(activeCalls) {
                for (c in activeCalls) {
                    runCatching { c.cancel() }
                }
            }
        }

        val win = winnerRef[0]
        if (win != null && win.isNotEmpty()) {
            return Result.success(win)
        }
        synchronized(lock) {
            dohDownUntil = now() + DOH_DOWN_MS
        }
        val errMsg = synchronized(errs) { errs.joinToString(" | ").ifBlank { "DoH sin respuesta" } }
        return Result.failure(UnknownHostException(errMsg))
    }

    fun systemLookup(host: String): Result<List<String>> {
        val future = dohExecutor.submit<List<String>> {
            val all = Dns.SYSTEM.lookup(host)
            val v4 = all.filterIsInstance<Inet4Address>().mapNotNull { it.hostAddress }.filter { isIpv4(it) }
            if (v4.isNotEmpty()) {
                uniq(v4)
            } else {
                val any = all.mapNotNull { it.hostAddress }.filter { isIpv4(it) }
                if (any.isNotEmpty()) uniq(any) else throw UnknownHostException("DNS del sistema: sin respuesta")
            }
        }
        return try {
            val ips = future.get(SYSTEM_LOOKUP_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            if (ips.isEmpty()) Result.failure(UnknownHostException("DNS del sistema: sin respuesta"))
            else Result.success(ips)
        } catch (t: Throwable) {
            future.cancel(true)
            Result.failure(UnknownHostException(t.message ?: "DNS del sistema: tiempo agotado"))
        }
    }

    fun resolve(
        host: String?,
        preferDoh: Boolean = false,
        dohOnly: Boolean = false
    ): Result<ResolveResult> {
        val clean = host?.trim()?.lowercase().orEmpty()
        if (clean.isEmpty()) {
            return Result.failure(UnknownHostException("host vacio"))
        }
        if (isIpv4(clean)) {
            return Result.success(ResolveResult(clean, listOf(clean), "ip", now()))
        }

        val fastHit = cached(clean)
        if (fastHit != null && !(preferDoh && fastHit.source == "system")) {
            return Result.success(ResolveResult(clean, fastHit.ips, fastHit.source, fastHit.at))
        }

        val lock = hostLocks.computeIfAbsent(clean) { Any() }
        synchronized(lock) {
            val insideHit = cached(clean)
            if (insideHit != null && !(preferDoh && insideHit.source == "system")) {
                return Result.success(ResolveResult(clean, insideHit.ips, insideHit.source, insideHit.at))
            }

            fun fallback(dohError: Throwable?): Result<ResolveResult> {
                if (mode != "system") {
                    val bootstrapIps = STATIC_BOOTSTRAP[clean]
                    if (!bootstrapIps.isNullOrEmpty()) {
                        val sb = keep(clean, bootstrapIps, "static", STATIC_TTL_MS)
                        return Result.success(ResolveResult(clean, sb.ips, sb.source, sb.at))
                    }
                }
                if (mode == "doh" || dohOnly) {
                    return Result.failure(dohError ?: UnknownHostException("DoH sin respuesta"))
                }
                val sysRes = systemLookup(clean)
                val sysIps = sysRes.getOrNull()
                if (sysIps == null || sysIps.isEmpty()) {
                    val bootstrapIps = STATIC_BOOTSTRAP[clean]
                    if (!bootstrapIps.isNullOrEmpty()) {
                        val sb = keep(clean, bootstrapIps, "static", STATIC_TTL_MS)
                        return Result.success(ResolveResult(clean, sb.ips, sb.source, sb.at))
                    }
                    return Result.failure(dohError ?: sysRes.exceptionOrNull() ?: UnknownHostException("DNS sin respuesta"))
                }
                val s = keep(clean, sysIps, "system", SYSTEM_CACHE_MS)
                return Result.success(ResolveResult(clean, s.ips, s.source, s.at))
            }

            if (mode == "system" && !dohOnly) {
                return fallback(null)
            }

            val dohRes = queryDoh(clean)
            val dohIps = dohRes.getOrNull()
            if (dohRes.isFailure || dohIps.isNullOrEmpty()) {
                return fallback(dohRes.exceptionOrNull())
            }
            val kept = keep(clean, dohIps, "doh", CACHE_MS)
            return Result.success(ResolveResult(clean, kept.ips, kept.source, kept.at))
        }
    }

    private fun isPublicIpv4(ip: String): Boolean {
        if (!isIpv4(ip)) return false
        val parts = ip.split('.')
        if (parts.size != 4) return false
        val a = parts[0].toIntOrNull() ?: return false
        val b = parts[1].toIntOrNull() ?: return false
        return when {
            a == 0 || a == 10 || a == 127 || a >= 224 -> false
            a == 100 && b in 64..127 -> false
            a == 169 && b == 254 -> false
            a == 172 && b in 16..31 -> false
            a == 192 && b == 168 -> false
            else -> true
        }
    }

    /**
     * Fast DNS lookup for Live TV / media CDN hosts:
     * returns cached hits immediately, waits at most 1.8s on cold DoH before falling back to
     * public IPv4 system DNS so slow/blocked DoH never stalls channel zapping for 6s+.
     */
    fun resolveMediaHost(host: String?): Result<ResolveResult> {
        val clean = host?.trim()?.lowercase().orEmpty()
        if (clean.isEmpty()) return Result.failure(UnknownHostException("host vacio"))
        if (isIpv4(clean)) return Result.success(ResolveResult(clean, listOf(clean), "ip", now()))
        cached(clean)?.let {
            return Result.success(ResolveResult(clean, it.ips, it.source, it.at))
        }
        if (mode == "doh" || mode == "system") {
            return resolve(clean, preferDoh = false, dohOnly = mode == "doh")
        }
        val lock = hostLocks.computeIfAbsent(clean) { Any() }
        synchronized(lock) {
            cached(clean)?.let {
                return Result.success(ResolveResult(clean, it.ips, it.source, it.at))
            }
            STATIC_BOOTSTRAP[clean]?.takeIf { it.isNotEmpty() }?.let { bootstrapIps ->
                val sb = keep(clean, bootstrapIps, "static", STATIC_TTL_MS)
                return Result.success(ResolveResult(clean, sb.ips, sb.source, sb.at))
            }
            val fastDoh = queryDoh(clean, maxWaitMs = 1_800L)
            val dohIps = fastDoh.getOrNull()
            if (!dohIps.isNullOrEmpty()) {
                val kept = keep(clean, dohIps, "doh", CACHE_MS)
                return Result.success(ResolveResult(clean, kept.ips, kept.source, kept.at))
            }
            val sysIps = systemLookup(clean).getOrNull()?.filter(::isPublicIpv4).orEmpty()
            if (sysIps.isNotEmpty()) {
                val kept = keep(clean, sysIps, "system", SYSTEM_CACHE_MS)
                return Result.success(ResolveResult(clean, kept.ips, kept.source, kept.at))
            }
            return Result.failure(fastDoh.exceptionOrNull() ?: UnknownHostException("DNS sin respuesta"))
        }
    }

    fun prewarmMediaHostAsync(host: String?) {
        val clean = host?.trim()?.lowercase().orEmpty()
        if (clean.isEmpty() || isIpv4(clean) || clean == "127.0.0.1" || clean == "localhost") return
        if (cached(clean) != null) return
        dohExecutor.execute {
            runCatching { resolveMediaHost(clean) }
        }
    }

    fun probe(ip: String, port: Int): Pair<Boolean, Long> {
        val t0 = now()
        return try {
            Socket().use { sock ->
                sock.connect(InetSocketAddress(ip, port), PROBE_TIMEOUT_MS)
            }
            true to (now() - t0)
        } catch (_: Exception) {
            false to (now() - t0)
        }
    }

    private fun toInetAddressesOrdered(hostname: String, ips: List<String>): List<InetAddress> {
        if (ips.isEmpty()) throw UnknownHostException("Empty IP list for $hostname")
        val primaryIp = dial(hostname, ips).ifEmpty { ips[0] }
        val orderedIps = ArrayList<String>(ips.size)
        orderedIps.add(primaryIp)
        for (ip in ips) {
            if (ip != primaryIp) orderedIps.add(ip)
        }
        return orderedIps.map { ip ->
            val rawBytes = InetAddress.getByName(ip).address
            InetAddress.getByAddress(hostname, rawBytes)
        }
    }

    override fun lookup(hostname: String): List<InetAddress> {
        val clean = hostname.trim().lowercase()
        if (clean.isEmpty()) throw UnknownHostException("Empty hostname")
        if (isIpv4(clean)) return listOf(InetAddress.getByName(clean))
        val res = resolve(clean, preferDoh = false, dohOnly = false)
        val ips = res.getOrNull()?.ips
        if (!ips.isNullOrEmpty()) {
            return toInetAddressesOrdered(clean, ips)
        }
        throw (res.exceptionOrNull() as? UnknownHostException)
            ?: UnknownHostException(res.exceptionOrNull()?.message ?: "DNS resolution failed for $hostname")
    }

    private val portalDns: Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val clean = hostname.trim().lowercase()
            if (clean.isEmpty()) throw UnknownHostException("Empty hostname")
            if (isIpv4(clean)) return listOf(InetAddress.getByName(clean))
            val res = resolve(clean, preferDoh = true, dohOnly = false)
            val ips = res.getOrNull()?.ips
            return if (!ips.isNullOrEmpty()) {
                toInetAddressesOrdered(clean, ips)
            } else {
                throw (res.exceptionOrNull() as? UnknownHostException)
                    ?: UnknownHostException(res.exceptionOrNull()?.message ?: "Portal DoH resolution failed for $hostname")
            }
        }
    }

    fun onNetworkChanged(@Suppress("UNUSED_PARAMETER") prewarmHosts: Collection<String> = emptyList()) {
        clearCache()
        providerDown.clear()
        liveEndpointHealth.clear()
        dohDownUntil = 0L
        cancelPlayerStreamCalls()
        LiveLocalProxyServer.abortMedia()
        LiveLocalProxyServer.evictUpstreamConnections()
        evictIdleConnections()
        _networkChangeVersion.value = _networkChangeVersion.value + 1L
    }

    fun prewarmHostsAsync(@Suppress("UNUSED_PARAMETER") hosts: Collection<String>) = Unit

    fun sharedOkHttpClient(): OkHttpClient = sharedClient

    fun portalOkHttpClient(): OkHttpClient = portalClient

    fun playerStreamOkHttpClient(): OkHttpClient = livePlayerStreamClient

    fun directLiveHlsOkHttpClient(): OkHttpClient = directLiveHlsClient

    fun playerVodStreamOkHttpClient(): OkHttpClient = vodPlayerStreamClient

    fun youtubeVodStreamOkHttpClient(): OkHttpClient = youtubeVodPlayerStreamClient

    fun downloadOkHttpClient(): OkHttpClient = downloadClient

    fun imageOkHttpClient(): OkHttpClient = imageClient

    fun cancelLiveStreamCalls() {
        LiveLocalProxyServer.abortMedia()
        if (livePlayerClientInit.get()) {
            runCatching { livePlayerStreamClient.dispatcher.cancelAll() }
        }
        if (directLiveHlsClientInit.get()) {
            runCatching { directLiveHlsClient.dispatcher.cancelAll() }
        }
    }

    fun cancelAndCloseLiveStreamConnections() {
        cancelLiveStreamCalls()
        socketTeardownExecutor.execute {
            if (livePlayerClientInit.get()) {
                runCatching { livePlayerStreamClient.connectionPool.evictAll() }
            }
            if (directLiveHlsClientInit.get()) {
                runCatching { directLiveHlsClient.connectionPool.evictAll() }
            }
        }
    }

    fun cancelPlayerStreamCalls() {
        LiveLocalProxyServer.abortMedia()
        if (livePlayerClientInit.get()) runCatching { livePlayerStreamClient.dispatcher.cancelAll() }
        if (directLiveHlsClientInit.get()) runCatching { directLiveHlsClient.dispatcher.cancelAll() }
        if (vodPlayerClientInit.get()) runCatching { vodPlayerStreamClient.dispatcher.cancelAll() }
        if (youtubeVodClientInit.get()) runCatching { youtubeVodPlayerStreamClient.dispatcher.cancelAll() }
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
            if (call.request().tag() == taskId) call.cancel()
        }
        for (call in dispatcher.runningCalls()) {
            if (call.request().tag() == taskId) call.cancel()
        }
    }

    fun evictIdleConnections() {
        runCatching {
            socketTeardownExecutor.execute {
                if (sharedClientInit.get()) runCatching { sharedClient.connectionPool.evictAll() }
                if (portalClientInit.get()) runCatching { portalClient.connectionPool.evictAll() }
                if (imageClientInit.get()) runCatching { imageClient.connectionPool.evictAll() }
                if (livePlayerClientInit.get()) runCatching { livePlayerStreamClient.connectionPool.evictAll() }
                if (directLiveHlsClientInit.get()) runCatching { directLiveHlsClient.connectionPool.evictAll() }
                if (vodPlayerClientInit.get()) runCatching { vodPlayerStreamClient.connectionPool.evictAll() }
                if (youtubeVodClientInit.get()) runCatching { youtubeVodPlayerStreamClient.connectionPool.evictAll() }
                LiveLocalProxyServer.evictUpstreamConnections()
            }
        }
    }

    private fun buildBoundedDispatcher(maxTotal: Int, maxPerHost: Int): Dispatcher =
        Dispatcher().apply {
            maxRequests = maxTotal
            maxRequestsPerHost = maxPerHost
        }

    val trustAllManagers: Array<TrustManager> by lazy {
        arrayOf(
            object : X509TrustManager {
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

    val trustAllSslSocketFactory: SSLSocketFactory by lazy {
        SSLContext.getInstance("TLS").apply {
            init(null, trustAllManagers, java.security.SecureRandom())
        }.socketFactory
    }

    val cacheFlyMaskedSniSslSocketFactory: SSLSocketFactory by lazy {
        val delegate = trustAllSslSocketFactory
        object : SSLSocketFactory() {
            private fun applyMaskedSni(socket: Socket): Socket {
                if (socket is SSLSocket && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    runCatching {
                        val params = socket.sslParameters
                        params.serverNames = listOf(SNIHostName("cachefly.net"))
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

    private val portalClient: OkHttpClient by lazy {
        portalClientInit.set(true)
        OkHttpClient.Builder()
            .dns(portalDns)
            .dispatcher(buildBoundedDispatcher(maxTotal = 32, maxPerHost = 12))
            .connectionPool(ConnectionPool(16, 180, TimeUnit.SECONDS))
            .protocols(listOf(Protocol.HTTP_1_1))
            .sslSocketFactory(
                trustAllSslSocketFactory,
                trustAllManagers[0] as X509TrustManager
            )
            .hostnameVerifier { _, _ -> true }
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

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
                trustAllManagers[0] as X509TrustManager
            )
            .hostnameVerifier { _, _ -> true }
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .build()
    }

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
                trustAllManagers[0] as X509TrustManager
            )
            .hostnameVerifier { _, _ -> true }
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .build()
    }

    private val livePlayerStreamClient: OkHttpClient by lazy {
        livePlayerClientInit.set(true)
        OkHttpClient.Builder()
            .dns(this)
            .dispatcher(buildBoundedDispatcher(maxTotal = 24, maxPerHost = 12))
            .connectionPool(ConnectionPool(10, 120, TimeUnit.SECONDS))
            .protocols(listOf(Protocol.HTTP_1_1))
            .sslSocketFactory(
                trustAllSslSocketFactory,
                trustAllManagers[0] as X509TrustManager
            )
            .hostnameVerifier { _, _ -> true }
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val directLiveHlsClient: OkHttpClient by lazy {
        directLiveHlsClientInit.set(true)
        OkHttpClient.Builder()
            .dns(this)
            .dispatcher(buildBoundedDispatcher(maxTotal = 24, maxPerHost = 12))
            .connectionPool(ConnectionPool(16, 180, TimeUnit.SECONDS))
            .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val downloadClient: OkHttpClient by lazy {
        downloadClientInit.set(true)
        OkHttpClient.Builder()
            .dns(this)
            .dispatcher(buildBoundedDispatcher(maxTotal = 72, maxPerHost = 60))
            .connectionPool(ConnectionPool(52, 60, TimeUnit.SECONDS))
            .protocols(listOf(Protocol.HTTP_1_1))
            .sslSocketFactory(
                trustAllSslSocketFactory,
                trustAllManagers[0] as X509TrustManager
            )
            .hostnameVerifier { _, _ -> true }
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .build()
    }

    private val imageClient: OkHttpClient by lazy {
        imageClientInit.set(true)
        OkHttpClient.Builder()
            .dns(this)
            .dispatcher(buildBoundedDispatcher(maxTotal = 24, maxPerHost = 10))
            .connectionPool(ConnectionPool(16, 60, TimeUnit.SECONDS))
            .sslSocketFactory(
                trustAllSslSocketFactory,
                trustAllManagers[0] as X509TrustManager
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
