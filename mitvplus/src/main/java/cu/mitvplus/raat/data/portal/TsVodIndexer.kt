package cu.mitvplus.raat.data.portal

import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import cu.mitvplus.raat.BuildConfig
import cu.mitvplus.raat.data.model.BackupStreamUrl
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Progressive `.ts` VOD ByteRange HLS indexer + loopback HTTP server ported from
 * `ts-indexer.js` and `proxy.js` (`sendVirtualHls`).
 *
 * Scans remote MPEG-TS VOD files in aligned 2 MB chunks for PAT -> PMT -> video PID
 * (H.264 `0x1B` or HEVC `0x24`), decodes 90 kHz PTS + IDR keyframes (>= 5s segments),
 * and serves a seekable virtual HLS VOD playlist (`#EXT-X-VERSION:4` + `#EXT-X-BYTERANGE`)
 * backed by [VodResilientDataSourceFactory] (including CacheFly SNI bypass, http/https flip,
 * DoH resolution, and upstream HTTP proxy).
 */
@OptIn(UnstableApi::class)
object TsVodIndexerServer {

    private const val TAG = "TsVodIndexer"
    private const val PACKET_BYTES = 188
    private const val CHUNK_ALIGNED_BYTES = (2 * 1024 * 1024 / PACKET_BYTES) * PACKET_BYTES
    private const val HLS_TARGET_DURATION_SEC = 12
    private const val MAX_SESSIONS = 4

    data class TsSegment(
        val start: Long,
        val end: Long,
        val duration: Double
    )

    private class TsSession(
        val token: String,
        val totalLength: Long,
        val dataSourceFactory: VodResilientDataSourceFactory
    ) {
        val segments = CopyOnWriteArrayList<TsSegment>()
        val lock = Object()
        @Volatile var complete: Boolean = false
        @Volatile var cancelled: Boolean = false
        val started = AtomicBoolean(false)

        var offset: Long = 0L
        var pmtPid: Int = -1
        var videoPid: Int = -1
        var videoStreamType: Int = -1
        var lastPatOffset: Long = 0L
        var latestPts: Double = 0.0
        var openSegStart: Long = -1L
        var openSegPts: Double = 0.0
    }

    private val serverLock = Any()
    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var serverPort: Int = 0
    private val sessions = ConcurrentHashMap<String, TsSession>()
    private val sessionOrder = ArrayList<String>()

    private val acceptExecutor by lazy { Executors.newSingleThreadExecutor() }
    private val httpWorkerExecutor by lazy { Executors.newCachedThreadPool() }
    private val indexerExecutor by lazy { Executors.newFixedThreadPool(2) }

    fun ensureStarted(): Int {
        if (serverPort > 0 && serverSocket?.isClosed == false) return serverPort
        synchronized(serverLock) {
            if (serverPort > 0 && serverSocket?.isClosed == false) return serverPort
            val sock = ServerSocket(0, 24, InetAddress.getByName("127.0.0.1"))
            sock.reuseAddress = true
            serverSocket = sock
            serverPort = sock.localPort
            acceptExecutor.execute {
                while (!sock.isClosed) {
                    val client = runCatching { sock.accept() }.getOrNull() ?: break
                    httpWorkerExecutor.execute { handleHttpClient(client) }
                }
            }
            return serverPort
        }
    }

    /**
     * Probes the remote `.ts` URL with a single `bytes=0-0` Range read through [VodResilientDataSourceFactory].
     * If the CDN returns a valid total length > 2 MB and supports HTTP Byte Ranges, registers a
     * background TS indexing session and returns a loopback HLS VOD playlist URL (`http://127.0.0.1:<port>/...`).
     */
    fun prepareSeekableHlsUrl(
        primaryUrl: String,
        headers: Map<String, String>,
        backupUrls: List<BackupStreamUrl>
    ): String? {
        if (!primaryUrl.startsWith("http://", ignoreCase = true) &&
            !primaryUrl.startsWith("https://", ignoreCase = true)
        ) {
            return null
        }

        val orderedMirrors = VodResilientDataSourceFactory.buildOrderedMirrors(
            primaryUrl = primaryUrl,
            primaryHeaders = headers,
            backupUrls = backupUrls
        )
        val ua = headers.entries.firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
            ?: if (BuildConfig.IS_MOBILE) "MiTVPlus-Movil/${BuildConfig.VERSION_NAME}" else "MiTVPlus-TV/${BuildConfig.VERSION_NAME}"
        val client = DnsXResolver.playerVodStreamOkHttpClient()

        val dsFactory = VodResilientDataSourceFactory(
            mirrors = orderedMirrors,
            endpointFactoryProvider = { mirror ->
                val mUa = mirror.headers.entries
                    .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value ?: ua
                OkHttpDataSource.Factory(client).apply {
                    setUserAgent(mUa)
                    if (mirror.headers.isNotEmpty()) {
                        setDefaultRequestProperties(mirror.headers)
                    }
                }
            }
        )

        val totalLen = probeContentLength(dsFactory, primaryUrl) ?: return null
        if (totalLen < 2L * 1024L * 1024L) return null

        val port = runCatching { ensureStarted() }.getOrNull() ?: return null
        val token = UUID.randomUUID().toString().replace("-", "").take(20)
        val session = TsSession(
            token = token,
            totalLength = totalLen,
            dataSourceFactory = dsFactory
        )

        synchronized(sessionOrder) {
            sessions[token] = session
            sessionOrder += token
            while (sessionOrder.size > MAX_SESSIONS) {
                val oldest = sessionOrder.removeAt(0)
                sessions.remove(oldest)?.let { old ->
                    old.cancelled = true
                    synchronized(old.lock) { old.lock.notifyAll() }
                }
            }
        }
        startIndexer(session)
        return "http://127.0.0.1:$port/tsvod/$token/playlist.m3u8"
    }

    private fun probeContentLength(factory: VodResilientDataSourceFactory, url: String): Long? {
        val ds = factory.createDataSource()
        return try {
            val probeSpec = DataSpec.Builder()
                .setUri(Uri.parse(url))
                .setPosition(0L)
                .setLength(1L)
                .build()
            ds.open(probeSpec)
            val respHeaders = (ds as? VodResilientDataSource)?.responseHeaders
                ?: (ds as? HttpDataSource)?.responseHeaders
                ?: emptyMap()
            val contentRange = respHeaders.entries
                .firstOrNull { it.key.equals("Content-Range", ignoreCase = true) }
                ?.value?.firstOrNull().orEmpty()
            val total = contentRange.substringAfter('/', "").trim().toLongOrNull()
            if (total != null && total > 0L) total else null
        } catch (t: Throwable) {
            Log.w(TAG, "TS byte-range probe skipped: ${t.message}")
            null
        } finally {
            runCatching { ds.close() }
        }
    }

    private fun startIndexer(session: TsSession) {
        if (!session.started.compareAndSet(false, true)) return
        indexerExecutor.execute {
            try {
                while (!session.cancelled && session.offset < session.totalLength) {
                    val start = session.offset
                    val len = minOf(CHUNK_ALIGNED_BYTES.toLong(), session.totalLength - start)
                    val chunk = readBytesFromFactory(session.dataSourceFactory, start, len)
                    if (chunk == null || chunk.isEmpty()) {
                        session.complete = true
                        break
                    }
                    scanTsChunk(session, chunk, start)
                    session.offset = start + chunk.size.toLong()
                }
                if (!session.cancelled && session.openSegStart >= 0L && session.openSegStart < session.totalLength) {
                    val approxDur = ((session.latestPts - session.openSegPts) / 90_000.0)
                        .takeIf { it in 0.5..30.0 } ?: 10.0
                    session.segments += TsSegment(
                        start = session.openSegStart,
                        end = session.totalLength - 1L,
                        duration = approxDur
                    )
                    session.openSegStart = -1L
                }
            } catch (t: Throwable) {
                Log.w(TAG, "TS indexer stopped early: ${t.message}")
            } finally {
                session.complete = true
                synchronized(session.lock) { session.lock.notifyAll() }
            }
        }
    }

    private fun readBytesFromFactory(
        factory: VodResilientDataSourceFactory,
        position: Long,
        length: Long
    ): ByteArray? {
        val ds = factory.createDataSource()
        return try {
            val spec = DataSpec.Builder()
                .setUri(Uri.parse("http://127.0.0.1/range-proxy"))
                .setPosition(position)
                .setLength(length)
                .build()
            ds.open(spec)
            val out = ByteArrayOutputStream(length.toInt().coerceIn(4096, CHUNK_ALIGNED_BYTES))
            val buf = ByteArray(64 * 1024)
            while (out.size() < length) {
                val toRead = minOf(buf.size.toLong(), length - out.size()).toInt()
                val n = ds.read(buf, 0, toRead)
                if (n == C.RESULT_END_OF_INPUT || n <= 0) break
                out.write(buf, 0, n)
            }
            out.toByteArray()
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { ds.close() }
        }
    }

    private fun scanTsChunk(session: TsSession, buf: ByteArray, baseOffset: Long) {
        var e = 0
        while (e + PACKET_BYTES <= buf.size) {
            if ((buf[e].toInt() and 0xFF) == 0x47) {
                val b1 = buf[e + 1].toInt() and 0xFF
                val b2 = buf[e + 2].toInt() and 0xFF
                val pusi = (b1 and 0x40) != 0
                val pid = ((b1 and 0x1F) shl 8) or b2
                val payloadOffset = payloadStart(buf, e)
                if (payloadOffset >= 0) {
                    when {
                        pid == 0 -> {
                            session.lastPatOffset = baseOffset + e.toLong()
                            parsePat(session, buf, payloadOffset, pusi)
                        }
                        pid == session.pmtPid && session.pmtPid > 0 -> {
                            parsePmt(session, buf, payloadOffset, pusi)
                        }
                        pid == session.videoPid && session.videoPid > 0 -> {
                            if (pusi && payloadOffset + 13 < e + PACKET_BYTES &&
                                buf[payloadOffset].toInt() == 0 &&
                                buf[payloadOffset + 1].toInt() == 0 &&
                                buf[payloadOffset + 2].toInt() == 1 &&
                                (buf[payloadOffset + 7].toInt() and 0x80) != 0
                            ) {
                                session.latestPts = decodePts(buf, payloadOffset + 9)
                            }
                            if (isVideoKeyframe(buf, payloadOffset, e + PACKET_BYTES, session.videoStreamType)) {
                                maybeCutSegment(session, baseOffset + e.toLong())
                            }
                        }
                    }
                }
            }
            e += PACKET_BYTES
        }
    }

    private fun payloadStart(buf: ByteArray, pktOffset: Int): Int {
        val afc = (buf[pktOffset + 3].toInt() ushr 4) and 0x03
        if (afc == 0 || afc == 2) return -1
        var p = pktOffset + 4
        if (afc == 3) {
            p += 1 + (buf[p].toInt() and 0xFF)
        }
        return if (p < pktOffset + PACKET_BYTES) p else -1
    }

    private fun parsePat(session: TsSession, buf: ByteArray, offset: Int, pusi: Boolean) {
        var pos = if (pusi) offset + 1 + (buf[offset].toInt() and 0xFF) else offset
        if (pos < 0 || pos + 8 >= buf.size || (buf[pos].toInt() and 0xFF) != 0x00) return
        val secLen = ((buf[pos + 1].toInt() and 0x0F) shl 8) or (buf[pos + 2].toInt() and 0xFF)
        val end = minOf(buf.size, pos + 3 + secLen - 4)
        var s = pos + 8
        while (s + 3 < end) {
            val progNum = ((buf[s].toInt() and 0xFF) shl 8) or (buf[s + 1].toInt() and 0xFF)
            if (progNum != 0) {
                session.pmtPid = ((buf[s + 2].toInt() and 0x1F) shl 8) or (buf[s + 3].toInt() and 0xFF)
                return
            }
            s += 4
        }
    }

    private fun parsePmt(session: TsSession, buf: ByteArray, offset: Int, pusi: Boolean) {
        val pos = if (pusi) offset + 1 + (buf[offset].toInt() and 0xFF) else offset
        if (pos < 0 || pos + 12 >= buf.size || (buf[pos].toInt() and 0xFF) != 0x02) return
        val secLen = ((buf[pos + 1].toInt() and 0x0F) shl 8) or (buf[pos + 2].toInt() and 0xFF)
        val progInfoLen = ((buf[pos + 10].toInt() and 0x0F) shl 8) or (buf[pos + 11].toInt() and 0xFF)
        val end = minOf(buf.size, pos + 3 + secLen - 4)
        var s = pos + 12 + progInfoLen
        while (s + 4 < end) {
            val streamType = buf[s].toInt() and 0xFF
            val elemPid = ((buf[s + 1].toInt() and 0x1F) shl 8) or (buf[s + 2].toInt() and 0xFF)
            val esInfoLen = ((buf[s + 3].toInt() and 0x0F) shl 8) or (buf[s + 4].toInt() and 0xFF)
            if (streamType == 0x24 || streamType == 0x1B) { // HEVC (36) or H.264/AVC (27)
                session.videoPid = elemPid
                session.videoStreamType = streamType
                return
            }
            s += 5 + esInfoLen
        }
    }

    private fun decodePts(buf: ByteArray, r: Int): Double {
        if (r + 4 >= buf.size) return 0.0
        val b0 = buf[r].toInt() and 0x0E
        val b1 = buf[r + 1].toInt() and 0xFF
        val b2 = buf[r + 2].toInt() and 0xFE
        val b3 = buf[r + 3].toInt() and 0xFF
        val b4 = (buf[r + 4].toInt() and 0xFE) ushr 1
        return 536870912.0 * b0 + 4194304.0 * b1 + 16384.0 * b2 + 128.0 * b3 + b4
    }

    private fun isVideoKeyframe(buf: ByteArray, start: Int, end: Int, streamType: Int): Boolean {
        var i = start
        while (i + 5 < end) {
            if (buf[i].toInt() == 0 && buf[i + 1].toInt() == 0) {
                val hdrOffset = when {
                    buf[i + 2].toInt() == 1 -> i + 3
                    buf[i + 2].toInt() == 0 && buf[i + 3].toInt() == 1 -> i + 4
                    else -> -1
                }
                if (hdrOffset >= 0 && hdrOffset < end) {
                    val b = buf[hdrOffset].toInt() and 0xFF
                    if (streamType == 0x24) {
                        val nal = (b ushr 1) and 0x3F
                        if (nal == 19 || nal == 20 || nal == 21) return true
                    } else if (streamType == 0x1B) {
                        val nal = b and 0x1F
                        if (nal == 5) return true
                    }
                }
            }
            i++
        }
        return false
    }

    private fun maybeCutSegment(session: TsSession, packetOffset: Long) {
        val pts = session.latestPts
        if (pts <= 0.0) return
        val cutPos = if (session.lastPatOffset > 0L) session.lastPatOffset else packetOffset
        if (session.openSegStart < 0L) {
            session.openSegStart = cutPos
            session.openSegPts = pts
            return
        }
        val dur = (pts - session.openSegPts) / 90_000.0
        if (dur >= 5.0 && cutPos > session.openSegStart) {
            session.segments += TsSegment(
                start = session.openSegStart,
                end = cutPos - 1L,
                duration = dur
            )
            session.openSegStart = cutPos
            session.openSegPts = pts
            synchronized(session.lock) { session.lock.notifyAll() }
        }
    }

    private fun handleHttpClient(socket: Socket) {
        try {
            socket.soTimeout = 30_000
            val input = socket.getInputStream()
            val out = BufferedOutputStream(socket.getOutputStream())
            val req = readHttpRequest(input) ?: return
            val path = req.path.substringBefore('?')

            val match = Regex("""^/tsvod/([A-Za-z0-9]+)/([A-Za-z0-9._-]+)$""").matchEntire(path)
            if (match == null) {
                writePlain(out, 404, "Not Found", "not found")
                return
            }
            val token = match.groupValues[1]
            val target = match.groupValues[2]
            val session = sessions[token]
            if (session == null) {
                writePlain(out, 410, "Gone", "expired")
                return
            }

            if (req.method.equals("OPTIONS", ignoreCase = true)) {
                out.write(
                    ("HTTP/1.1 204 No Content\r\n" +
                        "Access-Control-Allow-Origin: *\r\n" +
                        "Access-Control-Allow-Methods: GET, HEAD, OPTIONS\r\n" +
                        "Access-Control-Allow-Headers: Range\r\n" +
                        "Connection: close\r\n\r\n").toByteArray()
                )
                out.flush()
                return
            }

            if (target == "playlist.m3u8") {
                servePlaylist(out, session)
            } else if (target == "stream.ts") {
                serveStreamRange(out, session, req.method, req.headers["range"])
            } else {
                writePlain(out, 404, "Not Found", "not found")
            }
        } catch (_: Throwable) {
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun servePlaylist(out: OutputStream, session: TsSession) {
        val waitDeadline = System.currentTimeMillis() + 8_000L
        synchronized(session.lock) {
            while (session.segments.isEmpty() && !session.complete && !session.cancelled) {
                val left = waitDeadline - System.currentTimeMillis()
                if (left <= 0L) break
                session.lock.wait(left)
            }
        }
        val segs = session.segments.toList()
        if (segs.isEmpty()) {
            writePlain(out, 502, "Bad Gateway", "no ts segments")
            return
        }
        val sb = StringBuilder()
        sb.append("#EXTM3U\n")
        sb.append("#EXT-X-VERSION:4\n")
        sb.append("#EXT-X-PLAYLIST-TYPE:VOD\n")
        sb.append("#EXT-X-TARGETDURATION:$HLS_TARGET_DURATION_SEC\n")
        sb.append("#EXT-X-MEDIA-SEQUENCE:0\n")
        for (seg in segs) {
            val len = (seg.end - seg.start + 1L).coerceAtLeast(1L)
            sb.append(String.format(Locale.US, "#EXTINF:%.3f,\n", seg.duration.coerceAtLeast(0.1)))
            sb.append("#EXT-X-BYTERANGE:$len@${seg.start}\n")
            sb.append("stream.ts\n")
        }
        if (session.complete) {
            sb.append("#EXT-X-ENDLIST\n")
        }
        val bytes = sb.toString().toByteArray(Charsets.UTF_8)
        val headers = "HTTP/1.1 200 OK\r\n" +
            "Content-Type: application/vnd.apple.mpegurl\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Access-Control-Allow-Origin: *\r\n" +
            "Cache-Control: no-store\r\n" +
            "Connection: close\r\n\r\n"
        out.write(headers.toByteArray())
        out.write(bytes)
        out.flush()
    }

    private fun serveStreamRange(
        out: OutputStream,
        session: TsSession,
        method: String,
        rangeHeader: String?
    ) {
        val total = session.totalLength
        var start = 0L
        var end = total - 1L
        var isPartial = false
        if (!rangeHeader.isNullOrBlank()) {
            val m = Regex("""bytes=(\d+)-(\d*)""", RegexOption.IGNORE_CASE).find(rangeHeader)
            if (m != null) {
                start = m.groupValues[1].toLongOrNull() ?: 0L
                end = m.groupValues[2].toLongOrNull()?.coerceAtMost(total - 1L) ?: (total - 1L)
                if (start < 0L || start >= total || end < start) {
                    writePlain(out, 416, "Range Not Satisfiable", "invalid range")
                    return
                }
                isPartial = true
            }
        }
        val len = (end - start + 1L).coerceAtLeast(0L)
        val statusLine = if (isPartial) "HTTP/1.1 206 Partial Content" else "HTTP/1.1 200 OK"
        val hdr = buildString {
            append(statusLine).append("\r\n")
            append("Content-Type: video/mp2t\r\n")
            append("Accept-Ranges: bytes\r\n")
            append("Content-Length: ").append(len).append("\r\n")
            if (isPartial) {
                append("Content-Range: bytes ").append(start).append('-').append(end).append('/').append(total).append("\r\n")
            }
            append("Access-Control-Allow-Origin: *\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(hdr.toByteArray())
        if (method.equals("HEAD", ignoreCase = true) || len == 0L) {
            out.flush()
            return
        }

        val ds = session.dataSourceFactory.createDataSource()
        try {
            val spec = DataSpec.Builder()
                .setUri(Uri.parse("http://127.0.0.1/tsvod-stream"))
                .setPosition(start)
                .setLength(len)
                .build()
            ds.open(spec)
            val buf = ByteArray(64 * 1024)
            var remaining = len
            while (remaining > 0L) {
                val n = ds.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                if (n == C.RESULT_END_OF_INPUT || n <= 0) break
                out.write(buf, 0, n)
                remaining -= n.toLong()
            }
            out.flush()
        } finally {
            runCatching { ds.close() }
        }
    }

    private data class SimpleHttpRequest(
        val method: String,
        val path: String,
        val headers: Map<String, String>
    )

    private fun readHttpRequest(input: InputStream): SimpleHttpRequest? {
        val sb = StringBuilder()
        var b: Int
        while (true) {
            b = input.read()
            if (b == -1) return null
            sb.append(b.toChar())
            if (sb.endsWith("\r\n\r\n")) break
            if (sb.length > 16_384) return null
        }
        val lines = sb.toString().split("\r\n").filter { it.isNotBlank() }
        val first = lines.firstOrNull()?.split(' ') ?: return null
        if (first.size < 2) return null
        val headers = HashMap<String, String>()
        for (i in 1 until lines.size) {
            val idx = lines[i].indexOf(':')
            if (idx > 0) {
                headers[lines[i].substring(0, idx).trim().lowercase(Locale.US)] =
                    lines[i].substring(idx + 1).trim()
            }
        }
        return SimpleHttpRequest(first[0].uppercase(Locale.US), first[1], headers)
    }

    private fun writePlain(out: OutputStream, code: Int, reason: String, body: String) {
        val data = body.toByteArray(Charsets.UTF_8)
        val hdr = "HTTP/1.1 $code $reason\r\nContent-Type: text/plain\r\nContent-Length: ${data.size}\r\nConnection: close\r\n\r\n"
        out.write(hdr.toByteArray())
        out.write(data)
        out.flush()
    }
}
