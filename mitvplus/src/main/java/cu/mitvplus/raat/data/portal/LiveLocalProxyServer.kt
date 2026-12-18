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
    private const val MAX_FORWARD_ATTEMPTS = 8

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
        @Volatile var manifestCount: Int = 0,
        @Volatile var maskSni: Boolean = false,
        @Volatile var retriedProtocol: Boolean = false,
        @Volatile var dnsRetry: Boolean = false,
        @Volatile var ipRotations: Int = 0,
        @Volatile var hasServedSuccess: Boolean = false,
        val parentRef: ProxyRecord? = null
    )

    class HlsSequenceState(val isLive: Boolean) {
        val lock = Any()
        var map: MutableMap<String, Long>? = null
        var nextSeq: Long = 0L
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

    fun rewriteHlsManifest(
        rawManifest: String,
        token: String,
        manifestUrl: String,
        is247: Boolean,
        state: HlsSequenceState?
    ): String {
        val lines = rawManifest
            .removePrefix("\uFEFF")
            .split(Regex("""\r?\n"""))
            .toMutableList()

        for (i in lines.indices) {
            val s = lines[i].trim()
            if (s.isNotEmpty()) {
                if (!s.startsWith("#")) {
                    lines[i] = hlsChildUrl(token, manifestUrl, s)
                } else if ("URI=" in s) {
                    lines[i] = URI_ATTR_REGEX.replace(s) { m ->
                        val q = m.groupValues[1]
                        val orig = m.groupValues[2]
                        "URI=$q${hlsChildUrl(token, manifestUrl, orig)}$q"
                    }
                }
            }
        }

        var finite = false
        var target = 0.0
        val segStarts = ArrayList<Int>()
        var isMaster = false
        for (i in lines.indices) {
            val s2 = lines[i]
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

        var working: MutableList<String> = lines
        if (is247 && !finite) {
            if (segStarts.size >= 5) {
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
                }
            }
            if (!finite) {
                var startAt = -1
                var headerAt = 0
                for (i2 in working.indices) {
                    val s2 = working[i2]
                    if (s2.startsWith("#EXT-X-START:")) startAt = i2
                    if (s2.startsWith("#EXT-X-VERSION:") ||
                        s2.startsWith("#EXT-X-TARGETDURATION:") ||
                        s2.startsWith("#EXT-X-MEDIA-SEQUENCE:") ||
                        s2.startsWith("#EXT-X-PLAYLIST-TYPE:")
                    ) {
                        headerAt = i2
                    }
                }
                if (startAt >= 0) {
                    working.removeAt(startAt)
                    if (startAt < headerAt) headerAt--
                }
                val totalSegs = working.count { it.startsWith("#EXTINF") }
                val effectiveDur = if (target > 0.0) target else 4.0
                val safeOffset = (totalSegs * effectiveDur * 0.65).coerceIn(4.0, 15.0).toInt()
                val insertPos = (headerAt + 1).coerceIn(0, working.size)
                working.add(insertPos, "#EXT-X-START:TIME-OFFSET=-$safeOffset")
            }
        }

        if (!finite && !isMaster && state != null && state.isLive) {
            val segKeys = ArrayList<String>()
            var msLineAt = -1
            val occ = HashMap<String, Int>()
            for (i2 in working.indices) {
                val s2 = working[i2]
                if (s2.isNotEmpty() && !s2.startsWith("#")) {
                    val count = (occ[s2] ?: 0) + 1
                    occ[s2] = count
                    segKeys.add(if (count > 1) "$s2#$count" else s2)
                }
                if (s2.startsWith("#EXT-X-MEDIA-SEQUENCE:")) {
                    msLineAt = i2
                }
            }
            if (segKeys.isNotEmpty()) {
                synchronized(state.lock) {
                    val map = state.map ?: LinkedHashMap<String, Long>().also {
                        state.map = it
                        state.nextSeq = if (msLineAt >= 0) {
                            working[msLineAt].substring(22).trim().toLongOrNull() ?: 0L
                        } else {
                            0L
                        }
                    }
                    for (key in segKeys) {
                        if (!map.containsKey(key)) {
                            map[key] = state.nextSeq++
                        }
                    }
                    val firstKey = segKeys[0]
                    val newMs = map[firstKey] ?: 0L
                    if (msLineAt >= 0) {
                        working[msLineAt] = "#EXT-X-MEDIA-SEQUENCE:$newMs"
                    } else {
                        val insertPos = 1.coerceAtMost(working.size)
                        working.add(insertPos, "#EXT-X-MEDIA-SEQUENCE:$newMs")
                    }
                    val iter = map.entries.iterator()
                    while (iter.hasNext()) {
                        val entry = iter.next()
                        if (entry.value < newMs - 60L) {
                            iter.remove()
                        }
                    }
                }
            }
        }

        return working.joinToString("\n")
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
                val childHost = parseHost(targetUrl)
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
                // Only inherit backupUrls for child playlists? No: backupUrls are root stream URLs,
                // never valid replacements for a specific .ts segment or child variant path.
                val childRec = ProxyRecord(
                    url = targetUrl,
                    backupUrls = emptyList(),
                    backupIndex = s.backupIndex,
                    headers = s.headers,
                    resolvedIp = pinnedIp,
                    isLive = s.isLive,
                    is247 = s.is247,
                    maskSni = s.maskSni,
                    parentRef = s
                )
                forward(method, reqHeaders, socket, out, childRec, tok)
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

    private fun forward(
        method: String,
        reqHeaders: Map<String, String>,
        clientSocket: Socket,
        out: OutputStream,
        rec: ProxyRecord,
        token: String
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

        try {
            var attempts = 0
            while (!clientSocket.isClosed && activeToken == token && attempts < MAX_FORWARD_ATTEMPTS) {
                attempts += 1
                val resolvedIp = resolveHostIp(rec)
                val sanitizedRecUrl = sanitizeUrlForHttp(rec.url)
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
                    if (attempts < MAX_FORWARD_ATTEMPTS && retryUpstreamStep(rec, "", resolvedIp)) {
                        continue
                    }
                    send502(out)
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
                    reqBuilder.header("Accept-Encoding", "identity")
                    reqBuilder.build()
                }.getOrNull()
                if (builtReq == null) {
                    if (attempts < MAX_FORWARD_ATTEMPTS && retryUpstreamStep(rec, origHost, targetIp)) {
                        continue
                    }
                    send502(out)
                    return
                }

                val sslFactory = if (shouldMaskSni) {
                    DnsXResolver.cacheFlyMaskedSniSslSocketFactory
                } else {
                    DnsXResolver.trustAllSslSocketFactory
                }
                val pinnedDns = PinnedIpDns(origHost, targetIp)
                val client = baseUpstreamClient.newBuilder()
                    .dns(pinnedDns)
                    .sslSocketFactory(sslFactory, DnsXResolver.trustAllManagers[0] as X509TrustManager)
                    .build()

                val call = client.newCall(builtReq)
                conn.call = call

                val reqStartMs = System.currentTimeMillis()
                val response: Response = try {
                    call.execute()
                } catch (_: Exception) {
                    if (activeToken != token || clientSocket.isClosed) return
                    if (DnsXResolver.isIpv4(targetIp)) {
                        DnsXResolver.markLiveEndpointFailure(targetIp)
                    }
                    if (attempts < MAX_FORWARD_ATTEMPTS && retryUpstreamStep(rec, origHost, targetIp)) {
                        continue
                    }
                    if (origHost.isNotEmpty()) {
                        rec.parentRef?.childIps?.remove(origHost)
                    }
                    send502(out)
                    return
                }

                var shouldRetry = false
                response.use { upstreamRes ->
                    val statusCode = upstreamRes.code
                    val finalUrl = upstreamRes.request.url.toString()
                    if (!rec.maskSni &&
                        DnsXResolver.isCacheFlyHost(origHost, listOf(targetIp)) &&
                        (statusCode == 403 || statusCode == 451)
                    ) {
                        rec.maskSni = true
                        rec.parentRef?.maskSni = true
                        rec.resolvedIp = ""
                        if (attempts < MAX_FORWARD_ATTEMPTS) {
                            shouldRetry = true
                            return@use
                        }
                    }

                    val isChildSegment404 = rec.parentRef != null &&
                        (statusCode == 404 || statusCode == 410) &&
                        !isLikelyPlaylistUrl(finalUrl) &&
                        !isLikelyPlaylistUrl(rec.url)

                    if (!isChildSegment404 &&
                        (statusCode == 403 || statusCode == 404 || statusCode == 410 ||
                            statusCode == 429 || statusCode == 451 || statusCode >= 500)
                    ) {
                        if (DnsXResolver.isIpv4(targetIp)) {
                            DnsXResolver.markLiveEndpointFailure(targetIp)
                        }
                        if (attempts < MAX_FORWARD_ATTEMPTS && retryUpstreamStep(rec, origHost, targetIp)) {
                            shouldRetry = true
                            return@use
                        }
                        if (origHost.isNotEmpty()) {
                            rec.parentRef?.childIps?.remove(origHost)
                        }
                    } else if (statusCode in 200..299) {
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
                    val urlLooksPlaylist = isLikelyPlaylistUrl(finalUrl) || isLikelyPlaylistUrl(rec.url)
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
                            if (attempts < MAX_FORWARD_ATTEMPTS && retryUpstreamStep(rec, origHost, targetIp)) {
                                shouldRetry = true
                                return@use
                            }
                            send502(out)
                            return
                        }
                        val rawText = String(rawBytes, StandardCharsets.UTF_8)
                        val looksValidM3u = rawText.trimStart('\uFEFF', ' ', '\t', '\r', '\n').startsWith("#EXTM3U", ignoreCase = true) ||
                            rawText.contains("#EXTM3U", ignoreCase = true)
                        if (statusCode in 200..299 && !looksValidM3u) {
                            if (attempts < MAX_FORWARD_ATTEMPTS && retryUpstreamStep(rec, origHost, targetIp)) {
                                shouldRetry = true
                                return@use
                            }
                            send502(out)
                            return
                        }
                        rec.manifestCount += 1
                        rec.hasServedSuccess = true
                        rec.parentRef?.hasServedSuccess = true
                        DnsXResolver.markLiveServerProven(origHost, responseRttMs)
                        if (finalHost.isNotEmpty() && !finalHost.equals(origHost, ignoreCase = true)) {
                            DnsXResolver.markLiveServerProven(finalHost, responseRttMs)
                        }
                        val statesMap = rec.parentRef?.hlsStates ?: rec.hlsStates
                        val stateKey = finalUrl.substringBefore('#')
                        val seqState = statesMap.computeIfAbsent(stateKey) {
                            HlsSequenceState(isLive = rec.isLive)
                        }
                        val rewritten = rewriteHlsManifest(
                            rawManifest = rawText,
                            token = token,
                            manifestUrl = finalUrl,
                            is247 = rec.isLive && rec.is247,
                            state = seqState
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
                send502(out)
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
     * 5) Advance to next URL in `backupUrls`
     */
    private fun retryUpstreamStep(rec: ProxyRecord, host: String, lastIp: String): Boolean {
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

        if (!serverConfirmed && host.isNotEmpty()) {
            DnsXResolver.markLiveServerPenalized(host)
        }

        if (!serverConfirmed && rec.backupIndex < rec.backupUrls.size) {
            val remainingStart = rec.backupIndex
            val hasHealthyRemaining = (remainingStart until rec.backupUrls.size).any { idx ->
                val candidateUrl = rec.backupUrls[idx].url
                candidateUrl.isNotEmpty() && !DnsXResolver.isLiveServerPenalized(candidateUrl)
            }
            while (rec.backupIndex < rec.backupUrls.size) {
                val next = rec.backupUrls[rec.backupIndex++]
                if (next.url.isEmpty()) continue
                if (hasHealthyRemaining && DnsXResolver.isLiveServerPenalized(next.url)) {
                    continue
                }
                rec.url = next.url
                if (next.headers.isNotEmpty()) {
                    rec.headers = next.headers
                }
                rec.resolvedIp = ""
                rec.retriedProtocol = false
                rec.maskSni = false
                rec.dnsRetry = false
                rec.ipRotations = 0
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
