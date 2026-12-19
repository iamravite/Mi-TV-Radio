package cu.mitvplus.raat.data.portal

import android.util.Base64
import cu.mitvplus.raat.data.model.BackupStreamUrl
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.X509TrustManager
import kotlin.math.ceil

/**
 * Proxy HTTP local en 127.0.0.1:0 portado 1:1 de `proxy.js` (xupertv).
 * - Resuelve host por [DnsXResolver], marca IP literal + SNI real (o `cachefly.net` si `_maskSni`)
 * - Fija `childIps[childHost] = ips[0]` por token para no saltar de CDN entre segmentos
 * - Reescribe manifiestos HLS (`/hls/<token>/<b64url>`), recorta bordes 24/7 (`#EXT-X-START:TIME-OFFSET=-15`)
 *   y mantiene `#EXT-X-MEDIA-SEQUENCE` monotónico por URI
 * - Cadena de rescate `retryUpstream`: rotación IP -> CacheFly SNI mask -> HTTP<->HTTPS -> DoH clearCache -> backupUrls
 * - `abortMedia()` / cambio de `activeToken` cierra todos los upstreams activos de inmediato
 */
object LiveLocalProxyServer {

    private const val MAX_TOKENS = 6
    private const val UPSTREAM_CONNECT_TIMEOUT_MS = 5_000L
    private const val UPSTREAM_READ_TIMEOUT_MS = 16_000L
    private const val MANIFEST_CONNECT_TIMEOUT_MS = 4_000L
    private const val MANIFEST_READ_TIMEOUT_MS = 8_000L
    private const val MANIFEST_CALL_TIMEOUT_MS = 8_500L
    private const val MAX_FORWARD_ATTEMPTS = 8
    private const val MAX_MANIFEST_FORWARD_ATTEMPTS = 12
    private const val LIVE_SLIDING_MAX_KEEP = 24
    private const val LIVE_SLIDING_MIN_WINDOW = 6
    private const val LIVE_SLIDING_MAX_WINDOW = 12
    private const val LIVE_SLIDING_MAX_STALE_SERVES = 2
    private const val LIVE_SEEN_KEYS_MAX = 120

    private val RNG = SecureRandom()
    private val HEX_CHARS = "0123456789abcdef".toCharArray()

    data class BackupEntry(
        val url: String,
        val headers: Map<String, String> = emptyMap()
    )

    class ProxyRecord(
        @Volatile var url: String,
        val backupUrls: List<BackupEntry>,
        @Volatile var backupIndex: Int = 0,
        @Volatile var headers: Map<String, String>,
        @Volatile var resolvedIp: String = "",
        val isLive: Boolean,
        val is247: Boolean,
        val childIps: ConcurrentHashMap<String, String> = ConcurrentHashMap(),
        val hlsStates: ConcurrentHashMap<String, HlsSequenceState> = ConcurrentHashMap(),
        val knownPlaylistUrls: ConcurrentHashMap<String, Boolean> = ConcurrentHashMap(),
        val childPlaylistRedirects: ConcurrentHashMap<String, BackupEntry> = ConcurrentHashMap(),
        @Volatile var manifestCount: Int = 0,
        @Volatile var maskSni: Boolean = false,
        @Volatile var retriedProtocol: Boolean = false,
        @Volatile var dnsRetry: Boolean = false,
        @Volatile var ipRotations: Int = 0,
        @Volatile var freshSocketRetry: Boolean = false,
        @Volatile var hasServedSuccess: Boolean = false,
        val parentRef: ProxyRecord? = null
    )

    data class CachedHlsSegment(
        val dedupKey: String,
        val cdnKey: String,
        val seq: Long,
        val preTags: List<String>,
        val segUriLine: String,
        val hasDiscontinuity: Boolean
    )

    class HlsSequenceState(val isLive: Boolean) {
        val lock = Any()
        var nextSeq: Long = 0L
        var headerTpl: List<String> = emptyList()
        val cachedSegments: ArrayDeque<CachedHlsSegment> = ArrayDeque()
        val seenKeys: HashSet<String> = HashSet()
        val seenKeyOrder: ArrayDeque<String> = ArrayDeque()
        var activeCdnKey: String = ""
        var discSeqBase: Long = 0L
        var lastWindowCount: Int = LIVE_SLIDING_MIN_WINDOW
        var staleServeCount: Int = 0
    }

    private data class ActiveUpstream(
        @Volatile var call: Call? = null,
        @Volatile var clientSocket: Socket? = null
    )

    private val tokens = ConcurrentHashMap<String, ProxyRecord>()
    private val tokenOrder = ArrayList<String>()
    private val tokenLock = Any()

    private val activeTokenLock = Any()
    @Volatile
    private var activeToken: String? = null
    private val activeUpstreams = Collections.synchronizedList(ArrayList<ActiveUpstream>())

    private val startLock = Any()
    @Volatile
    private var serverSocket: ServerSocket? = null
    @Volatile
    private var boundPort: Int = 0

    private val serverExecutor by lazy {
        Executors.newCachedThreadPool { r ->
            Thread(r, "xuper-live-proxy").apply { isDaemon = true }
        }
    }

    private val upstreamPool by lazy { ConnectionPool(8, 15, TimeUnit.SECONDS) }
    private val upstreamDispatcher by lazy {
        Dispatcher().apply {
            maxRequests = 32
            maxRequestsPerHost = 6
        }
    }

    private val baseUpstreamClient by lazy {
        OkHttpClient.Builder()
            .dispatcher(upstreamDispatcher)
            .connectionPool(upstreamPool)
            .protocols(listOf(Protocol.HTTP_1_1))
            .hostnameVerifier { _, _ -> true }
            .connectTimeout(UPSTREAM_CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(UPSTREAM_READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .followRedirects(true)
            .build()
    }

    private data class CachedRedirect(val targetUrl: String, val expiresAtMs: Long)

    private val redirectCache = ConcurrentHashMap<String, CachedRedirect>()

    private val manifestUpstreamClient by lazy {
        baseUpstreamClient.newBuilder()
            .connectTimeout(MANIFEST_CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(MANIFEST_READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .callTimeout(MANIFEST_CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .build()
    }

    private val freshSocketPool by lazy { ConnectionPool(0, 1, TimeUnit.MILLISECONDS) }

    private fun pruneRedirectCacheIfNeeded() {
        if (redirectCache.size <= 64) return
        val now = System.currentTimeMillis()
        redirectCache.entries.removeIf { it.value.expiresAtMs <= now }
        while (redirectCache.size > 64) {
            val firstKey = redirectCache.keys.firstOrNull() ?: break
            redirectCache.remove(firstKey)
        }
    }

    private data class PinnedIpDns(val host: String, val ip: String) : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val clean = hostname.trim().lowercase()
            if (DnsXResolver.isIpv4(clean)) return listOf(InetAddress.getByName(clean))
            if (clean == host.lowercase() && DnsXResolver.isIpv4(ip)) {
                val raw = InetAddress.getByName(ip).address
                return listOf(InetAddress.getByAddress(clean, raw))
            }
            val ips = DnsXResolver.resolveMediaHost(clean).getOrNull()?.ips
            if (!ips.isNullOrEmpty()) {
                return ips.map { InetAddress.getByAddress(clean, InetAddress.getByName(it).address) }
            }
            return DnsXResolver.lookup(clean)
        }
    }

    fun port(): Int = boundPort

    fun baseUrl(): String = if (boundPort > 0) "http://127.0.0.1:$boundPort" else ""

    fun ensureStarted(): Int {
        if (serverSocket != null && boundPort > 0) return boundPort
        synchronized(startLock) {
            if (serverSocket != null && boundPort > 0) return boundPort
            val ss = ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"))
            ss.soTimeout = 0
            serverSocket = ss
            boundPort = ss.localPort
            serverExecutor.execute { acceptLoop(ss) }
            return boundPort
        }
    }

    private fun acceptLoop(ss: ServerSocket) {
        while (!ss.isClosed) {
            val client = try {
                ss.accept()
            } catch (_: Exception) {
                if (ss.isClosed) break else continue
            }
            serverExecutor.execute {
                handleClient(client)
            }
        }
    }

    fun registerLiveStream(
        url: String,
        headers: Map<String, String>,
        backupUrls: List<BackupStreamUrl>,
        channelName: String,
        isHlsHint: Boolean
    ): String {
        val p = ensureStarted()
        val is247 = Regex("""24[\s/\-]?7""", RegexOption.IGNORE_CASE).containsMatchIn(channelName)
        val backups = backupUrls.mapNotNull { b ->
            val u = b.url.trim()
            if (u.isEmpty()) null else BackupEntry(u, b.headers)
        }
        val host = parseHost(url)
        var initialIp = ""
        if (host.isNotEmpty() && !DnsXResolver.isIpv4(host)) {
            val cd = DnsXResolver.cached(host)
            if (cd != null && cd.ips.isNotEmpty()) {
                initialIp = DnsXResolver.pickPreferredLiveIp(host, cd.ips)
            }
        }
        val token = add(
            url = url,
            headers = headers,
            resolvedIp = initialIp,
            backups = backups,
            isLive = true,
            is247 = is247
        )
        val looksHls = isHlsHint ||
            url.contains(".m3u8", ignoreCase = true) ||
            Regex("""(?:format=m3u8|type=m3u8|/m3u8(?:/|$|\?))""", RegexOption.IGNORE_CASE).containsMatchIn(url)
        val suffix = if (looksHls) "stream.m3u8" else "stream.ts"
        return "http://127.0.0.1:$p/media/$token/$suffix"
    }

    fun add(
        url: String,
        headers: Map<String, String>,
        resolvedIp: String = "",
        backups: List<BackupEntry> = emptyList(),
        isLive: Boolean = true,
        is247: Boolean = false
    ): String {
        val tok = randomHex12Bytes()
        val rec = ProxyRecord(
            url = url,
            backupUrls = backups,
            backupIndex = 0,
            headers = headers,
            resolvedIp = resolvedIp,
            isLive = isLive,
            is247 = is247
        )
        synchronized(tokenLock) {
            tokens[tok] = rec
            tokenOrder.add(tok)
            while (tokenOrder.size > MAX_TOKENS) {
                val oldest = tokenOrder.removeAt(0)
                tokens.remove(oldest)
            }
        }
        val host = parseHost(url)
        if (host.isNotEmpty() && !DnsXResolver.isIpv4(host) && rec.resolvedIp.isEmpty()) {
            val cd = DnsXResolver.cached(host)
            if (cd != null && cd.ips.isNotEmpty()) {
                rec.resolvedIp = DnsXResolver.pickPreferredLiveIp(host, cd.ips)
            }
            serverExecutor.execute {
                val res = DnsXResolver.resolveMediaHost(host).getOrNull()
                if (res != null && res.ips.isNotEmpty() && rec.resolvedIp.isEmpty()) {
                    rec.resolvedIp = DnsXResolver.pickPreferredLiveIp(host, res.ips)
                }
            }
        }
        return tok
    }

    fun abortMedia() {
        synchronized(activeTokenLock) {
            activeToken = null
        }
        killActiveStreams()
    }

    fun killActiveStreams() {
        val snapshot = synchronized(activeUpstreams) {
            activeUpstreams.toList().also { activeUpstreams.clear() }
        }
        for (conn in snapshot) {
            destroyConnection(conn)
        }
    }

    private fun destroyConnection(conn: ActiveUpstream) {
        runCatching { conn.call?.cancel() }
        runCatching { conn.clientSocket?.close() }
        conn.call = null
        conn.clientSocket = null
    }

    private fun randomHex12Bytes(): String {
        val bytes = ByteArray(12)
        RNG.nextBytes(bytes)
        val chars = CharArray(24)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            chars[i * 2] = HEX_CHARS[v ushr 4]
            chars[i * 2 + 1] = HEX_CHARS[v and 0x0F]
        }
        return String(chars)
    }

    fun base64Url(str: String): String {
        val encoded = Base64.encodeToString(
            str.toByteArray(StandardCharsets.UTF_8),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
        return encoded
    }

    fun fromBase64Url(encoded: String): String {
        return try {
            val bytes = Base64.decode(encoded, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            String(bytes, StandardCharsets.UTF_8)
        } catch (_: Exception) {
            ""
        }
    }

    private fun sanitizeUrlForHttp(raw: String): String {
        val cleaned = buildString(raw.length) {
            for (ch in raw.trim()) {
                when {
                    ch <= ' ' && ch != ' ' -> continue
                    ch.code == 0x7F -> continue
                    ch == '\\' -> append('/')
                    ch == ' ' -> append("%20")
                    ch == '"' -> append("%22")
                    ch == '<' -> append("%3C")
                    ch == '>' -> append("%3E")
                    ch == '[' -> append("%5B")
                    ch == ']' -> append("%5D")
                    ch == '^' -> append("%5E")
                    ch == '`' -> append("%60")
                    ch == '{' -> append("%7B")
                    ch == '|' -> append("%7C")
                    ch == '}' -> append("%7D")
                    else -> append(ch)
                }
            }
        }
        return cleaned
    }

    private fun resolveUrl(baseUrl: String, relativeOrAbs: String): String {
        val rel = sanitizeUrlForHttp(relativeOrAbs)
        if (rel.isEmpty()) return baseUrl
        if (rel.startsWith("http://", ignoreCase = true) ||
            rel.startsWith("https://", ignoreCase = true)
        ) {
            return rel
        }
        if (rel.startsWith("//")) {
            val baseScheme = baseUrl.substringBefore("://", "http").lowercase()
            return if (baseScheme == "https") "https:$rel" else "http:$rel"
        }
        baseUrl.toHttpUrlOrNull()?.resolve(rel)?.toString()?.let { return it }
        return try {
            URI(baseUrl).resolve(rel).toString()
        } catch (_: Exception) {
            rel
        }
    }

    private fun hlsChildUrl(token: String, baseManifestUrl: String, childRef: String): String {
        val trimmed = childRef.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("data:", ignoreCase = true)) {
            return childRef
        }
        val resolved = resolveUrl(baseManifestUrl, trimmed)
        return "${baseUrl()}/hls/$token/${base64Url(resolved)}"
    }

    private val URI_ATTR_REGEX = Regex("""URI=("|')([^"']+)\1""")
    private val TARGET_DUR_REGEX = Regex("""^#EXT-X-TARGETDURATION:\s*([\d.]+)""")
    private val MEDIA_SEQ_REGEX = Regex("""^#EXT-X-MEDIA-SEQUENCE:\s*(\d+)""")
    private val DISC_SEQ_REGEX = Regex("""^#EXT-X-DISCONTINUITY-SEQUENCE:\s*(\d+)""")
    private val RESOLUTION_ATTR_REGEX = Regex("""RESOLUTION=\s*\d+\s*[xX]\s*(\d+)""")

    private data class ParsedHlsSegment(
        val preTags: List<String>,
        val rewrittenLine: String,
        val rawSegUrl: String
    )

    private fun canonicalSegKey(cdnKey: String, rawSegUrl: String): String {
        val noQuery = rawSegUrl.substringBefore('?').substringBefore('#').trim()
        val fileName = noQuery.substringAfterLast('/', "")
        val hasDigits = fileName.any { it.isDigit() }
        return if (fileName.isNotEmpty() && hasDigits) {
            "$cdnKey|$fileName"
        } else {
            "$cdnKey|${rawSegUrl.substringBefore('#').trim()}"
        }
    }

    private fun chooseMasterVariantUrl(rawManifest: String, baseUrl: String, maxPreferredHeight: Int = 760): String? {
        val lines = rawManifest.removePrefix("\uFEFF").split(Regex("""\r?\n"""))
        data class VariantCand(val url: String, val height: Int, val index: Int)
        val cands = ArrayList<VariantCand>()
        var pendingHeight = 0
        var expectVariantUri = false
        for (raw in lines) {
            val s = raw.trim()
            if (s.isEmpty()) continue
            if (s.startsWith("#EXT-X-STREAM-INF", ignoreCase = true)) {
                pendingHeight = RESOLUTION_ATTR_REGEX.find(s)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                expectVariantUri = true
            } else if (!s.startsWith("#") && expectVariantUri) {
                expectVariantUri = false
                cands += VariantCand(resolveUrl(baseUrl, s), pendingHeight, cands.size)
                pendingHeight = 0
            } else if (s.startsWith("#") && !s.startsWith("#EXT-X-STREAM-INF", ignoreCase = true)) {
                // Keep expectVariantUri if another tag appears, though standard HLS puts URI right after STREAM-INF
            }
        }
        if (cands.isEmpty()) return null
        val capped = cands.filter { it.height in 1..maxPreferredHeight }.maxWithOrNull(
            compareBy<VariantCand> { it.height }.thenByDescending { -it.index }
        )
        if (capped != null) return capped.url
        val smallestKnown = cands.filter { it.height > 0 }.minByOrNull { it.height }
        return smallestKnown?.url ?: cands.first().url
    }

    private fun renderSlidingWindowManifest(state: HlsSequenceState): String {
        val n = state.cachedSegments.size
        if (n == 0) return ""
        val windowN = state.lastWindowCount.coerceIn(LIVE_SLIDING_MIN_WINDOW, LIVE_SLIDING_MAX_WINDOW)
        val startI = (n - windowN).coerceAtLeast(0)
        val firstSeg = state.cachedSegments[startI]
        var discInPrefix = 0
        for (idx in 0 until startI) {
            if (state.cachedSegments[idx].hasDiscontinuity) discInPrefix++
        }
        val effectiveDiscSeq = state.discSeqBase + discInPrefix

        val out = ArrayList<String>(state.headerTpl.size + (n - startI) * 3 + 4)
        var emittedMediaSeq = false
        var emittedDiscSeq = false
        for (hl in state.headerTpl) {
            when {
                hl.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> {
                    out += "#EXT-X-MEDIA-SEQUENCE:${firstSeg.seq}"
                    emittedMediaSeq = true
                }
                hl.startsWith("#EXT-X-DISCONTINUITY-SEQUENCE:") -> {
                    if (effectiveDiscSeq > 0L) {
                        out += "#EXT-X-DISCONTINUITY-SEQUENCE:$effectiveDiscSeq"
                        emittedDiscSeq = true
                    }
                }
                else -> out += hl
            }
        }
        if (out.isEmpty()) {
            out += "#EXTM3U"
        }
        if (!emittedMediaSeq) {
            val insertAt = 1.coerceAtMost(out.size)
            out.add(insertAt, "#EXT-X-MEDIA-SEQUENCE:${firstSeg.seq}")
        }
        if (!emittedDiscSeq && effectiveDiscSeq > 0L) {
            val seqIdx = out.indexOfFirst { it.startsWith("#EXT-X-MEDIA-SEQUENCE:") }
            val insertAt = if (seqIdx >= 0) seqIdx + 1 else 1.coerceAtMost(out.size)
            out.add(insertAt, "#EXT-X-DISCONTINUITY-SEQUENCE:$effectiveDiscSeq")
        }
        for (idx in startI until n) {
            val seg = state.cachedSegments[idx]
            for (tag in seg.preTags) {
                out += tag
            }
            out += seg.segUriLine
        }
        return out.joinToString("\n")
    }

    private fun tryRenderStaleLiveManifest(state: HlsSequenceState?): String? {
        if (state == null || !state.isLive) return null
        synchronized(state.lock) {
            if (state.cachedSegments.isEmpty() || state.staleServeCount >= LIVE_SLIDING_MAX_STALE_SERVES) {
                return null
            }
            state.staleServeCount += 1
            return renderSlidingWindowManifest(state).takeIf { it.isNotBlank() }
        }
    }

    fun rewriteHlsManifest(
        rawManifest: String,
        token: String,
        manifestUrl: String,
        is247: Boolean,
        state: HlsSequenceState?,
        cdnKey: String = parseHost(manifestUrl).lowercase(),
        parentRecord: ProxyRecord? = null
    ): String {
        val lines = rawManifest
            .removePrefix("\uFEFF")
            .split(Regex("""\r?\n"""))
            .toMutableList()

        var finite = false
        var target = 0.0
        val segStarts = ArrayList<Int>()
        var isMaster = false
        for (i in lines.indices) {
            val s2 = lines[i].trim()
            if (s2.startsWith("#EXT-X-PLAYLIST-TYPE:VOD") || s2.startsWith("#EXT-X-ENDLIST")) {
                finite = true
            }
            if ("-STREAM-INF" in s2 || s2.startsWith("#EXT-X-MEDIA:")) {
                isMaster = true
            }
            TARGET_DUR_REGEX.find(s2)?.let { m ->
                target = m.groupValues[1].toDoubleOrNull() ?: 0.0
            }
            if (s2.startsWith("#EXTINF")) {
                segStarts.add(i)
            }
        }

        val rawSegByLineIdx = HashMap<Int, String>()
        for (i in lines.indices) {
            val s = lines[i].trim()
            if (s.isNotEmpty()) {
                if (!s.startsWith("#")) {
                    val resolvedChild = resolveUrl(manifestUrl, s)
                    rawSegByLineIdx[i] = resolvedChild
                    if (isMaster && parentRecord != null) {
                        parentRecord.knownPlaylistUrls[resolvedChild] = true
                    }
                    lines[i] = hlsChildUrl(token, manifestUrl, s)
                } else if ("URI=" in s) {
                    lines[i] = URI_ATTR_REGEX.replace(s) { m ->
                        val q = m.groupValues[1]
                        val orig = m.groupValues[2]
                        if (isMaster && parentRecord != null && !orig.startsWith("data:", ignoreCase = true)) {
                            parentRecord.knownPlaylistUrls[resolveUrl(manifestUrl, orig)] = true
                        }
                        "URI=$q${hlsChildUrl(token, manifestUrl, orig)}$q"
                    }
                }
            }
        }

        if (finite || isMaster || state == null || !state.isLive) {
            return lines.joinToString("\n")
        }

        // Live media playlist: apply 24/7 edge trim only on initial cold buffer fill
        val coldStart = synchronized(state.lock) { state.cachedSegments.isEmpty() }
        var working: MutableList<String> = lines
        if (is247 && coldStart && segStarts.size >= 5) {
            var drop = ceil(10.0 / (if (target > 0.0) target else 5.0)).toInt()
            if (drop < 1) drop = 1
            if (drop > 3) drop = 3
            if (drop > segStarts.size - 3) drop = segStarts.size - 3
            if (drop > 0) {
                val cutAt = segStarts[drop]
                val head = working.subList(0, segStarts[0]).toMutableList()
                var keyTag = ""
                var mapTag = ""
                var discDropped = 0
                for (idx in segStarts[0] until cutAt) {
                    val line = working[idx]
                    if (line.startsWith("#EXT-X-KEY:")) keyTag = line
                    if (line.startsWith("#EXT-X-MAP:")) mapTag = line
                    if (line.startsWith("#EXT-X-DISCONTINUITY")) discDropped++
                }
                for (hi in head.indices) {
                    val hl = head[hi]
                    if (hl.startsWith("#EXT-X-MEDIA-SEQUENCE:")) {
                        val baseSeq = hl.substring(22).trim().toLongOrNull() ?: 0L
                        head[hi] = "#EXT-X-MEDIA-SEQUENCE:${baseSeq + drop}"
                    }
                    if (hl.startsWith("#EXT-X-DISCONTINUITY-SEQUENCE:")) {
                        val baseDisc = hl.substring(30).trim().toLongOrNull() ?: 0L
                        head[hi] = "#EXT-X-DISCONTINUITY-SEQUENCE:${baseDisc + discDropped}"
                    }
                }
                if (keyTag.isNotEmpty()) head.add(keyTag)
                if (mapTag.isNotEmpty()) head.add(mapTag)
                head.addAll(working.subList(cutAt, working.size))
                working = head
                // Adjust rawSegByLineIdx keys to match `working` indices
                val adjusted = HashMap<Int, String>()
                val headLen = head.size - (lines.size - cutAt)
                for ((origIdx, u) in rawSegByLineIdx) {
                    if (origIdx >= cutAt) {
                        adjusted[headLen + (origIdx - cutAt)] = u
                    }
                }
                rawSegByLineIdx.clear()
                rawSegByLineIdx.putAll(adjusted)
            }
        }

        val parsedHeaders = ArrayList<String>()
        val parsedSegs = ArrayList<ParsedHlsSegment>()
        val pendingTags = ArrayList<String>()
        var sawFirstSeg = false
        var upstreamMediaSeq: Long? = null
        var upstreamDiscSeq: Long = 0L

        for (i2 in working.indices) {
            val s2 = working[i2].trim()
            if (s2.isEmpty()) continue
            if (!s2.startsWith("#")) {
                sawFirstSeg = true
                val rawSeg = rawSegByLineIdx[i2] ?: s2
                parsedSegs += ParsedHlsSegment(
                    preTags = pendingTags.toList(),
                    rewrittenLine = s2,
                    rawSegUrl = rawSeg
                )
                pendingTags.clear()
            } else if (!sawFirstSeg && (
                    s2.startsWith("#EXTM3U") ||
                        s2.startsWith("#EXT-X-VERSION:") ||
                        s2.startsWith("#EXT-X-TARGETDURATION:") ||
                        s2.startsWith("#EXT-X-INDEPENDENT-SEGMENTS") ||
                        s2.startsWith("#EXT-X-ALLOW-CACHE:") ||
                        s2.startsWith("#EXT-X-PLAYLIST-TYPE:")
                    )
            ) {
                parsedHeaders += s2
            } else if (!sawFirstSeg && MEDIA_SEQ_REGEX.matches(s2)) {
                upstreamMediaSeq = MEDIA_SEQ_REGEX.find(s2)?.groupValues?.getOrNull(1)?.toLongOrNull()
                parsedHeaders += s2
            } else if (!sawFirstSeg && DISC_SEQ_REGEX.matches(s2)) {
                upstreamDiscSeq = DISC_SEQ_REGEX.find(s2)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
                parsedHeaders += s2
            } else if (s2.startsWith("#EXT-X-START:")) {
                // Re-inserted cleanly below for 24/7 streams
            } else {
                pendingTags += s2
            }
        }

        if (is247) {
            val totalSegs = parsedSegs.size.coerceAtLeast(LIVE_SLIDING_MIN_WINDOW)
            val effectiveDur = if (target > 0.0) target else 4.0
            val safeOffset = (totalSegs * effectiveDur * 0.65).coerceIn(4.0, 15.0).toInt()
            parsedHeaders += "#EXT-X-START:TIME-OFFSET=-$safeOffset"
        }

        if (parsedSegs.isEmpty()) {
            return working.joinToString("\n")
        }

        val effectiveCdnKey = cdnKey.ifBlank { "default" }
        synchronized(state.lock) {
            if (parsedHeaders.isNotEmpty()) {
                state.headerTpl = parsedHeaders
            }
            if (state.cachedSegments.isEmpty()) {
                state.nextSeq = upstreamMediaSeq ?: 0L
                state.discSeqBase = upstreamDiscSeq
            }
            val switchedCdn = state.activeCdnKey.isNotEmpty() &&
                state.activeCdnKey != effectiveCdnKey &&
                state.cachedSegments.isNotEmpty()
            var needsSwitchDiscontinuity = switchedCdn
            state.activeCdnKey = effectiveCdnKey
            state.lastWindowCount = parsedSegs.size.coerceIn(LIVE_SLIDING_MIN_WINDOW, LIVE_SLIDING_MAX_WINDOW)

            for (seg in parsedSegs) {
                val key = canonicalSegKey(effectiveCdnKey, seg.rawSegUrl)
                if (!state.seenKeys.add(key)) {
                    continue
                }
                state.seenKeyOrder.addLast(key)
                while (state.seenKeyOrder.size > LIVE_SEEN_KEYS_MAX) {
                    val evicted = state.seenKeyOrder.removeFirst()
                    state.seenKeys.remove(evicted)
                }

                val pre = if (needsSwitchDiscontinuity && seg.preTags.none { it.startsWith("#EXT-X-DISCONTINUITY") }) {
                    listOf("#EXT-X-DISCONTINUITY") + seg.preTags
                } else {
                    seg.preTags
                }
                needsSwitchDiscontinuity = false
                val hasDisc = pre.any { it.startsWith("#EXT-X-DISCONTINUITY") }
                state.cachedSegments.addLast(
                    CachedHlsSegment(
                        dedupKey = key,
                        cdnKey = effectiveCdnKey,
                        seq = state.nextSeq++,
                        preTags = pre,
                        segUriLine = seg.rewrittenLine,
                        hasDiscontinuity = hasDisc
                    )
                )
                while (state.cachedSegments.size > LIVE_SLIDING_MAX_KEEP) {
                    val dropped = state.cachedSegments.removeFirst()
                    if (dropped.hasDiscontinuity) {
                        state.discSeqBase += 1L
                    }
                }
            }

            state.staleServeCount = 0
            return renderSlidingWindowManifest(state)
        }
    }

    private fun parseHost(rawUrl: String): String {
        val clean = sanitizeUrlForHttp(rawUrl)
        clean.toHttpUrlOrNull()?.host?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        return try {
            val uri = URI(clean)
            uri.host?.trim()?.takeIf { it.isNotEmpty() }
                ?: uri.rawAuthority?.substringAfter('@')?.substringBefore(':')?.trim().orEmpty()
        } catch (_: Exception) {
            ""
        }
    }

    private fun resolveHostIp(rec: ProxyRecord): String {
        if (rec.resolvedIp.isNotEmpty() && DnsXResolver.isIpv4(rec.resolvedIp)) {
            return rec.resolvedIp
        }
        val host = parseHost(rec.url)
        if (host.isEmpty() || DnsXResolver.isIpv4(host)) {
            rec.resolvedIp = host
            return rec.resolvedIp
        }
        val cached = DnsXResolver.cached(host)
        if (cached != null && cached.ips.isNotEmpty()) {
            rec.resolvedIp = DnsXResolver.pickPreferredLiveIp(host, cached.ips)
            return rec.resolvedIp
        }
        val res = DnsXResolver.resolveMediaHost(host).getOrNull()
        rec.resolvedIp = if (res != null && res.ips.isNotEmpty()) {
            DnsXResolver.pickPreferredLiveIp(host, res.ips)
        } else {
            host
        }
        return rec.resolvedIp
    }

    private fun handleClient(socket: Socket) {
        try {
            socket.tcpNoDelay = true
            val input = BufferedInputStream(socket.getInputStream(), 8192)
            val requestLine = readLineCrlf(input) ?: return
            val parts = requestLine.split(' ')
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val reqPath = parts[1]

            val reqHeaders = HashMap<String, String>()
            while (true) {
                val hLine = readLineCrlf(input) ?: break
                if (hLine.isEmpty()) break
                val colon = hLine.indexOf(':')
                if (colon > 0) {
                    val k = hLine.substring(0, colon).trim().lowercase()
                    val v = hLine.substring(colon + 1).trim()
                    reqHeaders[k] = v
                }
            }

            val out = socket.getOutputStream()

            if (method == "OPTIONS") {
                sendSimpleResponse(
                    out, 204, "No Content",
                    mapOf(
                        "Access-Control-Allow-Origin" to "*",
                        "Access-Control-Allow-Methods" to "GET, HEAD, OPTIONS",
                        "Access-Control-Allow-Headers" to "Range"
                    ),
                    ByteArray(0)
                )
                return
            }

            if (reqPath == "/media/abort") {
                abortMedia()
                sendSimpleResponse(
                    out, 200, "OK",
                    mapOf(
                        "Content-Type" to "text/plain",
                        "Access-Control-Allow-Origin" to "*"
                    ),
                    "aborted".toByteArray(StandardCharsets.UTF_8)
                )
                return
            }

            val pathNoQuery = reqPath.substringBefore('?')
            val hlsMatch = Regex("""^/hls/([a-f0-9]{24})/([A-Za-z0-9_-]+)$""").find(pathNoQuery)
            if (hlsMatch != null) {
                val tok = hlsMatch.groupValues[1]
                val s = tokens[tok]
                if (s == null) {
                    sendSimpleResponse(
                        out, 410, "Gone",
                        mapOf("Content-Type" to "text/plain", "Access-Control-Allow-Origin" to "*"),
                        "expired".toByteArray(StandardCharsets.UTF_8)
                    )
                    return
                }
                val targetUrl = fromBase64Url(hlsMatch.groupValues[2])
                if (!targetUrl.startsWith("http://", ignoreCase = true) &&
                    !targetUrl.startsWith("https://", ignoreCase = true)
                ) {
                    sendSimpleResponse(
                        out, 400, "Bad Request",
                        mapOf("Content-Type" to "text/plain", "Access-Control-Allow-Origin" to "*"),
                        "invalid hls child".toByteArray(StandardCharsets.UTF_8)
                    )
                    return
                }
                val redirectEntry = s.childPlaylistRedirects[targetUrl]
                val effectiveTargetUrl = redirectEntry?.url ?: targetUrl
                val effectiveHeaders = redirectEntry?.headers ?: s.headers
                val childHost = parseHost(effectiveTargetUrl)
                var pinnedIp = ""
                if (childHost.isNotEmpty()) {
                    pinnedIp = s.childIps[childHost].orEmpty()
                    if (pinnedIp.isEmpty()) {
                        val cd = DnsXResolver.cached(childHost)
                        if (cd != null && cd.ips.isNotEmpty()) {
                            pinnedIp = DnsXResolver.pickPreferredLiveIp(childHost, cd.ips)
                            s.childIps[childHost] = pinnedIp
                        }
                    }
                }
                val childRec = ProxyRecord(
                    url = effectiveTargetUrl,
                    backupUrls = emptyList(),
                    backupIndex = s.backupIndex,
                    headers = effectiveHeaders,
                    resolvedIp = pinnedIp,
                    isLive = s.isLive,
                    is247 = s.is247,
                    maskSni = s.maskSni,
                    parentRef = s
                )
                forward(method, reqHeaders, socket, out, childRec, tok, logicalStreamKeyUrl = targetUrl)
                return
            }

            val mediaMatch = Regex("""^/media/([a-f0-9]{24})(?:/([^?#]*))?(?:[?#].*)?$""").find(reqPath)
            if (mediaMatch != null) {
                val tok = mediaMatch.groupValues[1]
                val rec = tokens[tok]
                if (rec == null) {
                    sendSimpleResponse(
                        out, 410, "Gone",
                        mapOf("Content-Type" to "text/plain", "Access-Control-Allow-Origin" to "*"),
                        "expired".toByteArray(StandardCharsets.UTF_8)
                    )
                    return
                }
                forward(method, reqHeaders, socket, out, rec, tok)
                return
            }

            sendSimpleResponse(
                out, 404, "Not Found",
                mapOf("Content-Type" to "text/plain", "Access-Control-Allow-Origin" to "*"),
                "not found".toByteArray(StandardCharsets.UTF_8)
            )
        } catch (_: Exception) {
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun isManifestLikeRequest(rec: ProxyRecord, logicalUrl: String): Boolean {
        if (isLikelyPlaylistUrl(rec.url) || isLikelyPlaylistUrl(logicalUrl)) return true
        val root = rec.parentRef
        if (root != null) {
            if (root.knownPlaylistUrls.containsKey(logicalUrl) || root.knownPlaylistUrls.containsKey(rec.url)) {
                return true
            }
            return false
        }
        return rec.isLive && !isLikelyBinarySegmentUrl(rec.url)
    }

    private data class BackupResolution(
        val targetUrl: String,
        val maskSni: Boolean = false
    )

    private fun resolveBackupTargetUrl(
        backup: BackupEntry,
        isChildPlaylist: Boolean,
        conn: ActiveUpstream,
        token: String
    ): BackupResolution? {
        val rawUrl = sanitizeUrlForHttp(backup.url)
        val initialHttpUrl = rawUrl.toHttpUrlOrNull() ?: return BackupResolution(backup.url)
        val origHost = initialHttpUrl.host
        val resolvedIps = DnsXResolver.cached(origHost)?.ips
            ?: DnsXResolver.resolveMediaHost(origHost).getOrNull()?.ips
            ?: emptyList()
        val targetIp = if (resolvedIps.isNotEmpty()) {
            DnsXResolver.pickPreferredLiveIp(origHost, resolvedIps)
        } else {
            origHost
        }
        val isCf = DnsXResolver.isCacheFlyHost(origHost, listOf(targetIp))
        val sniModes = if (isCf) listOf(false, true) else listOf(false)
        for (useMaskSni in sniModes) {
            if (activeToken != token || conn.clientSocket?.isClosed == true) return null
            val effectiveUrl = if (useMaskSni && rawUrl.startsWith("http://", ignoreCase = true)) {
                "https://" + rawUrl.removePrefix("http://")
            } else {
                rawUrl
            }
            val sslFactory = if (useMaskSni) {
                DnsXResolver.cacheFlyMaskedSniSslSocketFactory
            } else {
                DnsXResolver.trustAllSslSocketFactory
            }
            val client = manifestUpstreamClient.newBuilder()
                .dns(PinnedIpDns(origHost, targetIp))
                .sslSocketFactory(sslFactory, DnsXResolver.trustAllManagers[0] as X509TrustManager)
                .build()
            val reqBuilder = Request.Builder().url(effectiveUrl).get()
            for ((k, v) in backup.headers) {
                if (v.isNotEmpty() && !k.equals("Accept-Encoding", ignoreCase = true) && !k.equals("Host", ignoreCase = true)) {
                    reqBuilder.header(k, v)
                }
            }
            reqBuilder.header("Accept-Encoding", "identity")
            val call = client.newCall(reqBuilder.build())
            conn.call = call
            var retryWithSniMask = false
            val resolved = runCatching {
                call.execute().use { res ->
                    if (isCf && !useMaskSni && (res.code == 403 || res.code == 451)) {
                        retryWithSniMask = true
                        return@use null
                    }
                    if (res.code !in 200..299) return@use null
                    val finalU = res.request.url.toString()
                    val text = res.body?.string().orEmpty()
                    if (!text.contains("#EXTM3U", ignoreCase = true)) return@use null
                    val chosenU = if (isChildPlaylist && ("-STREAM-INF" in text || "#EXT-X-MEDIA:" in text)) {
                        chooseMasterVariantUrl(text, finalU) ?: finalU
                    } else {
                        finalU
                    }
                    BackupResolution(chosenU, maskSni = useMaskSni)
                }
            }.getOrNull()
            if (resolved != null) return resolved
            if (!retryWithSniMask) break
        }
        return null
    }

    private fun forward(
        method: String,
        reqHeaders: Map<String, String>,
        clientSocket: Socket,
        out: OutputStream,
        rec: ProxyRecord,
        token: String,
        logicalStreamKeyUrl: String = rec.url
    ) {
        val shouldKillOldToken = synchronized(activeTokenLock) {
            if (activeToken != token) {
                activeToken = token
                true
            } else {
                false
            }
        }
        if (shouldKillOldToken) {
            killActiveStreams()
        }

        val conn = ActiveUpstream(clientSocket = clientSocket)
        activeUpstreams.add(conn)

        val isManifestRequest = method == "GET" && isManifestLikeRequest(rec, logicalStreamKeyUrl)
        val maxAttempts = if (isManifestRequest) MAX_MANIFEST_FORWARD_ATTEMPTS else MAX_FORWARD_ATTEMPTS
        val rootRecord = rec.parentRef ?: rec
        val stateKey = logicalStreamKeyUrl.substringBefore('#')
        val currentSeqState = if (isManifestRequest && rec.isLive) {
            rootRecord.hlsStates.computeIfAbsent(stateKey) { HlsSequenceState(isLive = rec.isLive) }
        } else {
            null
        }

        fun sendStaleOr502() {
            val staleBody = if (isManifestRequest) tryRenderStaleLiveManifest(currentSeqState) else null
            if (staleBody != null) {
                val outBytes = staleBody.toByteArray(StandardCharsets.UTF_8)
                val hdrs = linkedMapOf(
                    "Content-Type" to "application/vnd.apple.mpegurl",
                    "Accept-Ranges" to "bytes",
                    "Access-Control-Allow-Origin" to "*",
                    "Cache-Control" to "no-cache, no-store"
                )
                sendSimpleResponse(out, 200, "OK", hdrs, outBytes)
            } else {
                send502(out)
            }
        }

        try {
            var attempts = 0
            while (!clientSocket.isClosed && activeToken == token && attempts < maxAttempts) {
                attempts += 1
                val rawEffectiveRecUrl = redirectCache[rec.url]
                    ?.takeIf { System.currentTimeMillis() < it.expiresAtMs }
                    ?.targetUrl
                    ?: rec.url
                val resolvedIp = resolveHostIp(rec)
                val sanitizedRecUrl = sanitizeUrlForHttp(rawEffectiveRecUrl)
                val httpUrl = sanitizedRecUrl.toHttpUrlOrNull()
                val parsedUri = if (httpUrl == null) {
                    runCatching { URI(sanitizedRecUrl) }.getOrNull()
                } else {
                    null
                }
                val origHost = (httpUrl?.host ?: parsedUri?.host ?: parsedUri?.rawAuthority?.substringAfter('@')?.substringBefore(':'))
                    ?.trim()
                    .orEmpty()
                if (origHost.isEmpty()) {
                    redirectCache.remove(rec.url)
                    if (attempts < maxAttempts && retryUpstreamStep(rec, "", resolvedIp, isManifestRequest, logicalStreamKeyUrl, conn, token)) {
                        continue
                    }
                    sendStaleOr502()
                    return
                }
                val rawPort = httpUrl?.port ?: (parsedUri?.port ?: -1)
                var isHttps = (httpUrl?.isHttps ?: parsedUri?.scheme.equals("https", ignoreCase = true))
                val targetIp = resolvedIp.ifEmpty { origHost }
                val shouldMaskSni = rec.maskSni && DnsXResolver.isCacheFlyHost(origHost, listOf(targetIp))
                if (shouldMaskSni) {
                    isHttps = true
                }
                val defaultPort = if (isHttps) 443 else 80
                val effectivePort = if (shouldMaskSni && rawPort == 80) 443 else if (rawPort > 0) rawPort else defaultPort

                val requestUrl = buildString {
                    append(if (isHttps) "https" else "http")
                    append("://")
                    append(origHost)
                    if (effectivePort != defaultPort) {
                        append(':').append(effectivePort)
                    }
                    val pathPart = httpUrl?.encodedPath ?: parsedUri?.rawPath?.ifEmpty { "/" } ?: "/"
                    append(pathPart.ifEmpty { "/" })
                    val queryPart = httpUrl?.encodedQuery ?: parsedUri?.rawQuery
                    if (!queryPart.isNullOrEmpty()) {
                        append('?').append(queryPart)
                    }
                }

                val useFreshSocket = rec.freshSocketRetry
                val builtReq = runCatching {
                    val reqBuilder = Request.Builder().url(requestUrl)
                    if (method == "HEAD") reqBuilder.head() else reqBuilder.get()

                    for ((k, v) in rec.headers) {
                        if (v.isNotEmpty() &&
                            !k.equals("Accept-Encoding", ignoreCase = true) &&
                            !k.equals("Host", ignoreCase = true)
                        ) {
                            reqBuilder.header(k, v)
                        }
                    }
                    reqHeaders["range"]?.let { reqBuilder.header("Range", it) }
                    reqHeaders["if-range"]?.let { reqBuilder.header("If-Range", it) }
                    if (useFreshSocket) {
                        reqBuilder.header("Connection", "close")
                    }
                    reqBuilder.header("Accept-Encoding", "identity")
                    reqBuilder.build()
                }.getOrNull()
                if (builtReq == null) {
                    redirectCache.remove(rec.url)
                    if (attempts < maxAttempts && retryUpstreamStep(rec, origHost, targetIp, isManifestRequest, logicalStreamKeyUrl, conn, token)) {
                        continue
                    }
                    sendStaleOr502()
                    return
                }

                val sslFactory = if (shouldMaskSni) {
                    DnsXResolver.cacheFlyMaskedSniSslSocketFactory
                } else {
                    DnsXResolver.trustAllSslSocketFactory
                }
                val pinnedDns = PinnedIpDns(origHost, targetIp)
                val baseClient = if (isManifestRequest) manifestUpstreamClient else baseUpstreamClient
                val clientBuilder = baseClient.newBuilder()
                    .dns(pinnedDns)
                    .sslSocketFactory(sslFactory, DnsXResolver.trustAllManagers[0] as X509TrustManager)
                if (useFreshSocket) {
                    clientBuilder.connectionPool(freshSocketPool)
                }
                val client = clientBuilder.build()

                val call = client.newCall(builtReq)
                conn.call = call

                val reqStartMs = System.currentTimeMillis()
                val response: Response = try {
                    call.execute()
                } catch (_: Exception) {
                    if (activeToken != token || clientSocket.isClosed) return
                    redirectCache.remove(rec.url)
                    if (DnsXResolver.isIpv4(targetIp)) {
                        DnsXResolver.markLiveEndpointFailure(targetIp)
                    }
                    if (attempts < maxAttempts && retryUpstreamStep(rec, origHost, targetIp, isManifestRequest, logicalStreamKeyUrl, conn, token)) {
                        continue
                    }
                    if (origHost.isNotEmpty()) {
                        rec.parentRef?.childIps?.remove(origHost)
                    }
                    sendStaleOr502()
                    return
                }

                var shouldRetry = false
                response.use { upstreamRes ->
                    val statusCode = upstreamRes.code
                    val finalUrl = upstreamRes.request.url.toString()
                    if (statusCode in 502..504 && !rec.freshSocketRetry && attempts < maxAttempts) {
                        rec.freshSocketRetry = true
                        upstreamPool.evictAll()
                        shouldRetry = true
                        return@use
                    }
                    if (!rec.maskSni &&
                        DnsXResolver.isCacheFlyHost(origHost, listOf(targetIp)) &&
                        (statusCode == 403 || statusCode == 451)
                    ) {
                        rec.maskSni = true
                        rec.parentRef?.maskSni = true
                        rec.resolvedIp = ""
                        if (attempts < maxAttempts) {
                            shouldRetry = true
                            return@use
                        }
                    }

                    val isChildSegment404 = rec.parentRef != null &&
                        !isManifestRequest &&
                        (statusCode == 404 || statusCode == 410) &&
                        !isLikelyPlaylistUrl(finalUrl) &&
                        !isLikelyPlaylistUrl(rec.url)

                    if (!isChildSegment404 &&
                        (statusCode == 403 || statusCode == 404 || statusCode == 410 ||
                            statusCode == 429 || statusCode == 451 || statusCode >= 500)
                    ) {
                        redirectCache.remove(rec.url)
                        if (DnsXResolver.isIpv4(targetIp)) {
                            DnsXResolver.markLiveEndpointFailure(targetIp)
                        }
                        if (attempts < maxAttempts && retryUpstreamStep(rec, origHost, targetIp, isManifestRequest, logicalStreamKeyUrl, conn, token)) {
                            shouldRetry = true
                            return@use
                        }
                        if (origHost.isNotEmpty()) {
                            rec.parentRef?.childIps?.remove(origHost)
                        }
                    } else if (statusCode in 200..299) {
                        rec.freshSocketRetry = false
                        if (upstreamRes.priorResponse != null &&
                            !isManifestRequest &&
                            finalUrl != rec.url &&
                            finalUrl.startsWith("http", ignoreCase = true)
                        ) {
                            redirectCache[rec.url] = CachedRedirect(finalUrl, System.currentTimeMillis() + 60_000L)
                            pruneRedirectCacheIfNeeded()
                        }
                        val rttMs = (System.currentTimeMillis() - reqStartMs).coerceAtLeast(1L)
                        if (DnsXResolver.isIpv4(targetIp)) {
                            DnsXResolver.markLiveEndpointSuccess(targetIp, rttMs)
                            rec.resolvedIp = targetIp
                            rec.parentRef?.childIps?.put(origHost, targetIp)
                        }
                    }

                    val responseRttMs = (System.currentTimeMillis() - reqStartMs).coerceAtLeast(1L)
                    val finalHost = runCatching { upstreamRes.request.url.host }.getOrNull().orEmpty()

                    val ctLower = upstreamRes.header("Content-Type").orEmpty().lowercase()
                    val urlLooksPlaylist = isLikelyPlaylistUrl(finalUrl) || isLikelyPlaylistUrl(rec.url) || isManifestRequest
                    val ctAmbiguous = ctLower.isEmpty() || "text/plain" in ctLower || "octet-stream" in ctLower
                    val outMime = when {
                        "mp4" in ctLower -> "video/mp4"
                        "mpegurl" in ctLower || urlLooksPlaylist -> "application/vnd.apple.mpegurl"
                        else -> "video/mp2t"
                    }
                    val isPlaylist = outMime == "application/vnd.apple.mpegurl"

                    if (method == "HEAD") {
                        val hdrs = LinkedHashMap<String, String>()
                        hdrs["Content-Type"] = outMime
                        hdrs["Accept-Ranges"] = upstreamRes.header("Accept-Ranges") ?: "bytes"
                        hdrs["Access-Control-Allow-Origin"] = "*"
                        hdrs["Cache-Control"] = if (isPlaylist) "no-cache, no-store" else "private, max-age=120"
                        upstreamRes.header("Content-Length")?.let { hdrs["Content-Length"] = it }
                        upstreamRes.header("Content-Range")?.let { hdrs["Content-Range"] = it }
                        sendSimpleResponse(out, statusCode, upstreamRes.message.ifEmpty { "OK" }, hdrs, ByteArray(0))
                        return
                    }

                    val canSniffPlaylist = !isPlaylist &&
                        ctAmbiguous &&
                        statusCode in 200..299 &&
                        !isLikelyBinarySegmentUrl(finalUrl) &&
                        !isLikelyBinarySegmentUrl(rec.url)
                    val bodyLooksPlaylist = canSniffPlaylist &&
                        runCatching {
                            val peekBytes = upstreamRes.peekBody(1024L).bytes()
                            if (peekBytes.isEmpty() || peekBytes[0] == 0x47.toByte()) {
                                false
                            } else {
                                val peek = String(peekBytes, StandardCharsets.UTF_8)
                                peek.trimStart('\uFEFF', ' ', '\t', '\r', '\n').startsWith("#EXTM3U", ignoreCase = true) ||
                                    peek.contains("#EXTM3U", ignoreCase = true)
                            }
                        }.getOrDefault(false)

                    if ((isPlaylist || bodyLooksPlaylist) && statusCode in 200..299) {
                        val rawBytes = try {
                            upstreamRes.body?.bytes() ?: ByteArray(0)
                        } catch (_: Exception) {
                            if (attempts < maxAttempts && retryUpstreamStep(rec, origHost, targetIp, isManifestRequest = true, logicalStreamKeyUrl = logicalStreamKeyUrl, conn = conn, token = token)) {
                                shouldRetry = true
                                return@use
                            }
                            sendStaleOr502()
                            return
                        }
                        val rawText = String(rawBytes, StandardCharsets.UTF_8)
                        val looksValidM3u = rawText.trimStart('\uFEFF', ' ', '\t', '\r', '\n').startsWith("#EXTM3U", ignoreCase = true) ||
                            rawText.contains("#EXTM3U", ignoreCase = true)
                        if (statusCode in 200..299 && !looksValidM3u) {
                            if (attempts < maxAttempts && retryUpstreamStep(rec, origHost, targetIp, isManifestRequest = true, logicalStreamKeyUrl = logicalStreamKeyUrl, conn = conn, token = token)) {
                                shouldRetry = true
                                return@use
                            }
                            sendStaleOr502()
                            return
                        }
                        rec.manifestCount += 1
                        rec.hasServedSuccess = true
                        rec.parentRef?.hasServedSuccess = true
                        DnsXResolver.markLiveServerProven(origHost, responseRttMs)
                        if (finalHost.isNotEmpty() && !finalHost.equals(origHost, ignoreCase = true)) {
                            DnsXResolver.markLiveServerProven(finalHost, responseRttMs)
                        }
                        val seqState = currentSeqState ?: rootRecord.hlsStates.computeIfAbsent(stateKey) {
                            HlsSequenceState(isLive = rec.isLive)
                        }
                        val rewritten = rewriteHlsManifest(
                            rawManifest = rawText,
                            token = token,
                            manifestUrl = finalUrl,
                            is247 = rec.isLive && rec.is247,
                            state = seqState,
                            cdnKey = finalHost.ifBlank { origHost }.lowercase(),
                            parentRecord = rootRecord
                        )
                        val outBytes = rewritten.toByteArray(StandardCharsets.UTF_8)
                        val hdrs = linkedMapOf(
                            "Content-Type" to "application/vnd.apple.mpegurl",
                            "Accept-Ranges" to (upstreamRes.header("Accept-Ranges") ?: "bytes"),
                            "Access-Control-Allow-Origin" to "*",
                            "Cache-Control" to "no-cache, no-store"
                        )
                        sendSimpleResponse(out, statusCode, upstreamRes.message.ifEmpty { "OK" }, hdrs, outBytes)
                        return
                    }

                    val hdrs = LinkedHashMap<String, String>()
                    hdrs["Content-Type"] = outMime
                    hdrs["Accept-Ranges"] = upstreamRes.header("Accept-Ranges") ?: "bytes"
                    hdrs["Access-Control-Allow-Origin"] = "*"
                    hdrs["Cache-Control"] = "private, max-age=120"
                    upstreamRes.header("Content-Length")?.let { hdrs["Content-Length"] = it }
                    upstreamRes.header("Content-Range")?.let { hdrs["Content-Range"] = it }
                    hdrs["Connection"] = "close"

                    if (statusCode in 200..299) {
                        rec.hasServedSuccess = true
                        rec.parentRef?.hasServedSuccess = true
                        DnsXResolver.markLiveServerProven(origHost, responseRttMs)
                        if (finalHost.isNotEmpty() && !finalHost.equals(origHost, ignoreCase = true)) {
                            DnsXResolver.markLiveServerProven(finalHost, responseRttMs)
                        }
                    }
                    writeResponseHeaders(out, statusCode, upstreamRes.message.ifEmpty { "OK" }, hdrs)
                    val bodyStream = upstreamRes.body?.byteStream() ?: return
                    val buf = ByteArray(16 * 1024)
                    while (!clientSocket.isClosed && activeToken == token) {
                        val read = bodyStream.read(buf)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                    }
                    out.flush()
                    return
                }
                if (shouldRetry) continue
            }
            if (!clientSocket.isClosed && activeToken == token) {
                sendStaleOr502()
            }
        } catch (_: Exception) {
        } finally {
            synchronized(activeUpstreams) {
                activeUpstreams.remove(conn)
            }
            conn.call = null
            conn.clientSocket = null
        }
    }

    private val PLAYLIST_URL_REGEX = Regex("""(?:format=m3u8|type=m3u8|/m3u8(?:/|$|\?))""", RegexOption.IGNORE_CASE)
    private val BINARY_SEG_EXT_REGEX = Regex("""\.(?:ts|m4s|aac|mp4|mp3|cmfv|cmfa|key)(?:$|\?|#)""", RegexOption.IGNORE_CASE)

    private fun isLikelyPlaylistUrl(url: String): Boolean =
        url.contains(".m3u8", ignoreCase = true) || PLAYLIST_URL_REGEX.containsMatchIn(url)

    private fun isLikelyBinarySegmentUrl(url: String): Boolean =
        BINARY_SEG_EXT_REGEX.containsMatchIn(url)

    private fun flipSchemePreservingPort(rawUrl: String): String? {
        val parsed = runCatching { URI(rawUrl) }.getOrNull() ?: return null
        val scheme = parsed.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        val rawPort = parsed.port
        // Avoid flipping explicit custom non-standard ports (e.g. :8080) where TLS won't listen
        if (rawPort > 0 && rawPort != 80 && rawPort != 443) return null
        val newScheme = if (scheme == "https") "http" else "https"
        return buildString {
            append(newScheme).append("://").append(parsed.host.orEmpty())
            append(parsed.rawPath?.ifEmpty { "/" } ?: "/")
            if (!parsed.rawQuery.isNullOrEmpty()) append('?').append(parsed.rawQuery)
        }
    }

    /**
     * Retry ladder:
     * 1) Rotate cached IP via `dnsx.dial` (actually try alternate IPs first!)
     * 2) Enable `_maskSni` (`cachefly.net`) if CacheFly host (never poison parentRef on non-403)
     * 3) Protocol flip `https <-> http` (skipped when `maskSni` forces HTTPS on CacheFly)
     * 4) Clear DNS cache and re-resolve via DoH
     * 5) Advance to next URL in `backupUrls` (initial connect OR silent mid-stream live manifest failover)
     */
    private fun retryUpstreamStep(
        rec: ProxyRecord,
        host: String,
        lastIp: String,
        isManifestRequest: Boolean = false,
        logicalStreamKeyUrl: String = rec.url,
        conn: ActiveUpstream? = null,
        token: String = ""
    ): Boolean {
        if (host.isNotEmpty()) {
            val cached = DnsXResolver.cached(host)
            if (cached != null && cached.ips.size > 1 && rec.ipRotations < cached.ips.size - 1) {
                rec.ipRotations += 1
                rec.resolvedIp = DnsXResolver.pickPreferredLiveIp(host, cached.ips, excludeIp = lastIp)
                return true
            }
        }

        val serverConfirmed = rec.hasServedSuccess || rec.parentRef?.hasServedSuccess == true

        val isCf = DnsXResolver.isCacheFlyHost(host, listOf(rec.resolvedIp.ifEmpty { lastIp }))
        if (!rec.maskSni && isCf) {
            rec.maskSni = true
            if (rec.parentRef == null) {
                rec.resolvedIp = ""
            }
            rec.ipRotations = 0
            return true
        }

        if (!serverConfirmed && !rec.retriedProtocol && !(rec.maskSni && isCf)) {
            val flipped = flipSchemePreservingPort(rec.url)
            if (flipped != null) {
                rec.retriedProtocol = true
                rec.dnsRetry = false
                rec.url = flipped
                rec.resolvedIp = ""
                rec.ipRotations = 0
                return true
            }
            rec.retriedProtocol = true
        }

        if (!rec.dnsRetry && host.isNotEmpty() && !DnsXResolver.isIpv4(host) &&
            (rec.url.startsWith("http://", ignoreCase = true) || rec.url.startsWith("https://", ignoreCase = true))
        ) {
            rec.dnsRetry = true
            DnsXResolver.clearCache(host)
            rec.resolvedIp = ""
            rec.ipRotations = 0
            return true
        }

        val allowSilentLiveManifestFailover = isManifestRequest && rec.isLive
        if ((!serverConfirmed || allowSilentLiveManifestFailover) && host.isNotEmpty()) {
            DnsXResolver.markLiveServerPenalized(host)
        }

        val root = rec.parentRef ?: rec
        if ((!serverConfirmed || allowSilentLiveManifestFailover) && root.backupIndex < root.backupUrls.size) {
            fun backupCompatibleWithMode(candidateUrl: String): Boolean {
                if (!isManifestRequest) {
                    // Progressive stream (.ts/.mp4) should not silently switch to .m3u8 inside the same MediaSource
                    return !isLikelyPlaylistUrl(candidateUrl) || isLikelyPlaylistUrl(rec.url)
                }
                // Manifest/HLS stream must skip explicit non-HLS (.ts/.mp4) backups so Media3PlayerScreen switches MediaSource
                return !(isLikelyBinarySegmentUrl(candidateUrl) && !isLikelyPlaylistUrl(candidateUrl))
            }
            val remainingStart = root.backupIndex
            val hasHealthyRemaining = (remainingStart until root.backupUrls.size).any { idx ->
                val candidateUrl = root.backupUrls[idx].url
                candidateUrl.isNotEmpty() &&
                    backupCompatibleWithMode(candidateUrl) &&
                    !DnsXResolver.isLiveServerPenalized(candidateUrl)
            }
            while (root.backupIndex < root.backupUrls.size) {
                val idx = root.backupIndex
                val next = root.backupUrls[idx]
                if (next.url.isEmpty()) {
                    root.backupIndex += 1
                    continue
                }
                if (!backupCompatibleWithMode(next.url)) {
                    // Leave incompatible container backup unconsumed for Media3PlayerScreen's container-aware failover
                    break
                }
                root.backupIndex += 1
                if (hasHealthyRemaining && DnsXResolver.isLiveServerPenalized(next.url)) {
                    continue
                }
                val resolution = if (rec.parentRef != null && isManifestRequest && conn != null) {
                    resolveBackupTargetUrl(next, isChildPlaylist = true, conn = conn, token = token) ?: continue
                } else {
                    BackupResolution(next.url, maskSni = false)
                }
                rec.url = resolution.targetUrl
                if (next.headers.isNotEmpty()) {
                    rec.headers = next.headers
                    root.headers = next.headers
                }
                rec.resolvedIp = ""
                rec.retriedProtocol = false
                rec.maskSni = resolution.maskSni
                rec.dnsRetry = false
                rec.ipRotations = 0
                rec.freshSocketRetry = false
                if (rec.parentRef != null) {
                    root.url = next.url
                    root.resolvedIp = ""
                    root.maskSni = resolution.maskSni
                    root.retriedProtocol = false
                    root.dnsRetry = false
                    root.ipRotations = 0
                    root.freshSocketRetry = false
                    root.childPlaylistRedirects[logicalStreamKeyUrl] = BackupEntry(
                        url = resolution.targetUrl,
                        headers = next.headers.ifEmpty { root.headers }
                    )
                }
                return true
            }
        }

        return false
    }

    private fun readLineCrlf(input: BufferedInputStream): String? {
        val baos = ByteArrayOutputStream(128)
        var b: Int
        while (true) {
            b = input.read()
            if (b == -1) {
                return if (baos.size() == 0) null else baos.toString("ISO-8859-1").trimEnd('\r')
            }
            if (b == '\n'.code) break
            baos.write(b)
        }
        return baos.toString("ISO-8859-1").trimEnd('\r')
    }

    private fun writeResponseHeaders(
        out: OutputStream,
        status: Int,
        reason: String,
        headers: Map<String, String>
    ) {
        val sb = StringBuilder(256)
        sb.append("HTTP/1.1 ").append(status).append(' ').append(reason).append("\r\n")
        for ((k, v) in headers) {
            sb.append(k).append(": ").append(v).append("\r\n")
        }
        sb.append("\r\n")
        out.write(sb.toString().toByteArray(StandardCharsets.ISO_8859_1))
    }

    private fun sendSimpleResponse(
        out: OutputStream,
        status: Int,
        reason: String,
        headers: Map<String, String>,
        body: ByteArray
    ) {
        val full = LinkedHashMap<String, String>(headers.size + 2)
        full.putAll(headers)
        full["Content-Length"] = body.size.toString()
        full["Connection"] = "close"
        writeResponseHeaders(out, status, reason, full)
        if (body.isNotEmpty()) {
            out.write(body)
        }
        out.flush()
    }

    private fun send502(out: OutputStream) {
        runCatching {
            sendSimpleResponse(
                out, 502, "Bad Gateway",
                mapOf("Content-Type" to "text/plain", "Access-Control-Allow-Origin" to "*"),
                "upstream error".toByteArray(StandardCharsets.UTF_8)
            )
        }
    }
}
