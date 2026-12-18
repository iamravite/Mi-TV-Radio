package cu.mitvplus.raat.data.portal

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.hls.playlist.DefaultHlsPlaylistParserFactory
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParserFactory
import androidx.media3.exoplayer.upstream.ParsingLoadable
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Stabilizes Live HLS playback across multi-origin IPTV/CDN edges without background prefetching
 * or segment RAM caching:
 * 1. Normalizes #EXT-X-MEDIA-SEQUENCE monotonically per canonical segment URI so CDN replica
 *    sequence jumps (-43 / +47) never reset ExoPlayer's playlist tracker every 10-15s.
 * 2. Drops lagging-replica leading segments whose sequence drops below lastFirstSeq while
 *    preserving #EXT-X-KEY / #EXT-X-MAP and adjusting #EXT-X-DISCONTINUITY-SEQUENCE.
 *    Normal live playlists are delivered without #EXT-X-START injection or window trimming.
 */
object LiveHlsBufferInterceptor : Interceptor {

    private class PlaylistSeqState {
        val lock = Any()
        val seqBySegmentKey = LinkedHashMap<String, Long>()
        var nextSeq: Long = 0L
        var lastFirstSeq: Long = -1L
        var initialized: Boolean = false
    }

    private val seqStates = ConcurrentHashMap<String, PlaylistSeqState>()
    private val sessionGeneration = AtomicLong(0L)

    fun resetSession(cancelConnections: Boolean = true) {
        if (cancelConnections) {
            sessionGeneration.incrementAndGet()
            seqStates.clear()
            DnsXResolver.cancelLiveStreamCalls()
        }
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val gen = sessionGeneration.get()
        val response = chain.proceed(request)
        if (sessionGeneration.get() != gen) {
            response.close()
            throw IOException("Playback session cancelled")
        }
        return response
    }

    data class ProcessedManifest(
        val manifestText: String,
        val prefetchTargets: List<String> = emptyList()
    )

    fun normalizeLiveManifest(
        rawManifest: String,
        streamKey: String,
        @Suppress("UNUSED_PARAMETER") baseUrl: HttpUrl?
    ): ProcessedManifest {
        val cleaned = rawManifest.removePrefix("\uFEFF")
        val lines = cleaned.split(Regex("""\r?\n""")).toMutableList()

        var isFinite = false
        var isMaster = false
        var targetDuration = 5.0
        var hasStartTag = false
        var startTagIdx = -1
        var existingStartOffsetSec: Double? = null
        var headerInsertIdx = 0
        var mediaSequenceIdx = -1
        var originalMediaSequence = 0L
        var discontinuitySeqIdx = -1
        var discontinuitySeqVal = 0L

        val rawSegIndices = mutableListOf<Int>()
        val rawSegBlockStarts = mutableListOf<Int>()
        var pendingBlockStart = -1

        for (i in lines.indices) {
            val line = lines[i].trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#")) {
                when {
                    line.startsWith("#EXT-X-PLAYLIST-TYPE:VOD", ignoreCase = true) ||
                        line.startsWith("#EXT-X-ENDLIST", ignoreCase = true) -> {
                        isFinite = true
                    }
                    line.contains("-STREAM-INF", ignoreCase = true) ||
                        line.startsWith("#EXT-X-MEDIA:", ignoreCase = true) -> {
                        isMaster = true
                    }
                    line.startsWith("#EXT-X-TARGETDURATION:", ignoreCase = true) -> {
                        targetDuration = (line.substringAfter(':').trim().toDoubleOrNull() ?: 5.0)
                            .coerceAtLeast(1.0)
                        headerInsertIdx = maxOf(headerInsertIdx, i)
                    }
                    line.startsWith("#EXT-X-MEDIA-SEQUENCE:", ignoreCase = true) -> {
                        mediaSequenceIdx = i
                        originalMediaSequence = line.substringAfter(':').trim().toLongOrNull() ?: 0L
                        headerInsertIdx = maxOf(headerInsertIdx, i)
                    }
                    line.startsWith("#EXT-X-DISCONTINUITY-SEQUENCE:", ignoreCase = true) -> {
                        discontinuitySeqIdx = i
                        discontinuitySeqVal = line.substringAfter(':').trim().toLongOrNull() ?: 0L
                        headerInsertIdx = maxOf(headerInsertIdx, i)
                    }
                    line.startsWith("#EXT-X-VERSION:", ignoreCase = true) ||
                        line.startsWith("#EXTM3U", ignoreCase = true) -> {
                        headerInsertIdx = maxOf(headerInsertIdx, i)
                    }
                    line.startsWith("#EXT-X-START:", ignoreCase = true) -> {
                        hasStartTag = true
                        startTagIdx = i
                        val offsetMatch = Regex(
                            """TIME-OFFSET=(-?\d+(?:\.\d+)?)""",
                            RegexOption.IGNORE_CASE
                        ).find(line)
                        existingStartOffsetSec = offsetMatch?.groupValues?.getOrNull(1)?.toDoubleOrNull()
                    }
                    line.startsWith("#EXTINF:", ignoreCase = true) ||
                        line.startsWith("#EXT-X-PROGRAM-DATE-TIME:", ignoreCase = true) ||
                        line.startsWith("#EXT-X-BYTERANGE:", ignoreCase = true) ||
                        line.startsWith("#EXT-X-DISCONTINUITY", ignoreCase = true) -> {
                        if (pendingBlockStart < 0) pendingBlockStart = i
                    }
                }
            } else {
                rawSegIndices += i
                rawSegBlockStarts += if (pendingBlockStart >= 0) pendingBlockStart else i
                pendingBlockStart = -1
            }
        }
        // Suppress unused-variable warnings for parsed header info kept for compatibility
        @Suppress("UNUSED_VARIABLE")
        val ignoredStartInfo = Triple(hasStartTag, startTagIdx, existingStartOffsetSec)
        @Suppress("UNUSED_VARIABLE")
        val ignoredTargetDur = targetDuration

        // 0. Sanitize URI lines and URI="..." attributes so OkHttp HttpUrl.parse never rejects
        // empty ports (http://host:/...), control chars, or stray unsafe chars in edge playlists.
        var rawChanged = false
        for (i in lines.indices) {
            val raw = lines[i]
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) continue
            val updated = if (trimmed.startsWith("#")) {
                sanitizeTagUriAttributes(trimmed, baseUrl)
            } else {
                sanitizeManifestUriLine(trimmed, baseUrl)
            }
            if (updated != raw) {
                lines[i] = updated
                rawChanged = true
            }
        }

        if (isFinite || isMaster || rawSegIndices.isEmpty()) {
            val outText = if (rawChanged) lines.joinToString("\n") else rawManifest
            return ProcessedManifest(outText, emptyList())
        }

        // 1. Monotonic #EXT-X-MEDIA-SEQUENCE normalization per canonical segment URI
        val occ = HashMap<String, Int>()
        val segKeys = ArrayList<String>(rawSegIndices.size)
        for (idx in rawSegIndices) {
            val uri = lines[idx].trim()
            val canonical = canonicalSegmentKey(uri)
            val count = (occ[canonical] ?: 0) + 1
            occ[canonical] = count
            segKeys += if (count > 1) "$canonical#$count" else canonical
        }

        val seqState = seqStates.getOrPut(streamKey) { PlaylistSeqState() }
        var dropLeadingCount = 0
        var prevFirstSeqSnapshot = -1L
        var hadOverlapSnapshot = false
        val newMediaSequence = synchronized(seqState.lock) {
            prevFirstSeqSnapshot = seqState.lastFirstSeq
            if (!seqState.initialized) {
                seqState.initialized = true
                seqState.nextSeq = originalMediaSequence
            }
            var firstOverlapIdx = -1
            var lastOverlapIdx = -1
            for (i in segKeys.indices) {
                if (seqState.seqBySegmentKey.containsKey(segKeys[i])) {
                    if (firstOverlapIdx < 0) firstOverlapIdx = i
                    lastOverlapIdx = i
                }
            }
            hadOverlapSnapshot = firstOverlapIdx >= 0
            var firstSeq: Long
            if (firstOverlapIdx >= 0) {
                val overlapSeq = seqState.seqBySegmentKey[segKeys[firstOverlapIdx]]!!
                // Backfill lagging-replica older prefix segments relative to overlapSeq
                // without jumping future segment sequence numbers forward.
                for (i in 0 until firstOverlapIdx) {
                    val backSeq = (overlapSeq - (firstOverlapIdx - i).toLong()).coerceAtLeast(0L)
                    seqState.seqBySegmentKey[segKeys[i]] = backSeq
                }
                val maxKnownSeq = seqState.seqBySegmentKey.values.maxOrNull() ?: overlapSeq
                if (seqState.nextSeq <= maxKnownSeq) {
                    seqState.nextSeq = maxKnownSeq + 1L
                }
                var prevSeq = overlapSeq
                for (i in firstOverlapIdx until segKeys.size) {
                    val k = segKeys[i]
                    val existing = seqState.seqBySegmentKey[k]
                    if (existing != null) {
                        prevSeq = existing
                    } else if (i > lastOverlapIdx) {
                        val assigned = seqState.nextSeq++
                        seqState.seqBySegmentKey[k] = assigned
                        prevSeq = assigned
                    } else {
                        val slotSeq = prevSeq + 1L
                        seqState.seqBySegmentKey[k] = slotSeq
                        prevSeq = slotSeq
                    }
                }
                // If a lagging CDN replica returned older prefix segments with seq < lastFirstSeq,
                // drop those leading segments so #EXT-X-MEDIA-SEQUENCE always matches the exact
                // first segment delivered to ExoPlayer (never shifting URIs by +1).
                if (seqState.lastFirstSeq >= 0L) {
                    var idx = 0
                    while (idx < segKeys.size - 1) {
                        val s = seqState.seqBySegmentKey[segKeys[idx]] ?: break
                        if (s >= seqState.lastFirstSeq) break
                        idx++
                    }
                    dropLeadingCount = idx
                }
                firstSeq = seqState.seqBySegmentKey[segKeys[dropLeadingCount]] ?: overlapSeq
                if (seqState.lastFirstSeq >= 0L && firstSeq < seqState.lastFirstSeq) {
                    firstSeq = seqState.lastFirstSeq
                }
            } else {
                for (k in segKeys) {
                    seqState.seqBySegmentKey[k] = seqState.nextSeq++
                }
                firstSeq = seqState.seqBySegmentKey[segKeys.first()] ?: originalMediaSequence
                if (seqState.lastFirstSeq >= 0L && firstSeq < seqState.lastFirstSeq) {
                    val floorSeq = maxOf(seqState.lastFirstSeq, seqState.nextSeq)
                    var cur = floorSeq
                    for (k in segKeys) {
                        seqState.seqBySegmentKey[k] = cur++
                    }
                    seqState.nextSeq = cur
                    firstSeq = floorSeq
                }
            }
            seqState.lastFirstSeq = maxOf(seqState.lastFirstSeq, firstSeq)
            while (seqState.seqBySegmentKey.size > 256) {
                val oldestKey = seqState.seqBySegmentKey.keys.firstOrNull() ?: break
                seqState.seqBySegmentKey.remove(oldestKey)
            }
            firstSeq
        }
        LiveDebugTelemetry.recordManifestNormalized(
            origSeq = originalMediaSequence,
            normSeq = newMediaSequence,
            prevFirstSeq = prevFirstSeqSnapshot,
            overlap = hadOverlapSnapshot,
            dropLeading = dropLeadingCount,
            segCount = rawSegIndices.size,
            targetDurSec = targetDuration
        )

        if (mediaSequenceIdx >= 0) {
            lines[mediaSequenceIdx] = "#EXT-X-MEDIA-SEQUENCE:$newMediaSequence"
        } else {
            val insertPos = (headerInsertIdx + 1).coerceIn(0, lines.size)
            lines.add(insertPos, "#EXT-X-MEDIA-SEQUENCE:$newMediaSequence")
            if (discontinuitySeqIdx >= insertPos) discontinuitySeqIdx++
            if (rawSegBlockStarts.isNotEmpty() && rawSegBlockStarts[0] >= insertPos) {
                for (j in rawSegBlockStarts.indices) rawSegBlockStarts[j]++
                for (j in rawSegIndices.indices) rawSegIndices[j]++
            }
            if (headerInsertIdx >= insertPos - 1) headerInsertIdx = insertPos
        }

        if (dropLeadingCount > 0 && dropLeadingCount < rawSegBlockStarts.size) {
            val cutStart = rawSegBlockStarts[0].coerceIn(0, lines.size)
            val cutEnd = rawSegBlockStarts[dropLeadingCount].coerceIn(cutStart, lines.size)
            var droppedDiscontinuities = 0L
            var latestKeyLine: String? = null
            var latestMapLine: String? = null
            for (i in cutStart until cutEnd) {
                val trimmed = lines[i].trim()
                when {
                    trimmed.equals("#EXT-X-DISCONTINUITY", ignoreCase = true) -> droppedDiscontinuities++
                    trimmed.startsWith("#EXT-X-KEY:", ignoreCase = true) -> latestKeyLine = lines[i]
                    trimmed.startsWith("#EXT-X-MAP:", ignoreCase = true) -> latestMapLine = lines[i]
                }
            }
            lines.subList(cutStart, cutEnd).clear()
            val preserved = mutableListOf<String>()
            latestKeyLine?.let { preserved += it }
            latestMapLine?.let { preserved += it }
            if (preserved.isNotEmpty()) {
                lines.addAll(cutStart, preserved)
            }
            if (droppedDiscontinuities > 0L) {
                val updatedDisc = discontinuitySeqVal + droppedDiscontinuities
                if (discontinuitySeqIdx in lines.indices && discontinuitySeqIdx < cutStart) {
                    lines[discontinuitySeqIdx] = "#EXT-X-DISCONTINUITY-SEQUENCE:$updatedDisc"
                } else {
                    val discInsertPos = (headerInsertIdx + 1).coerceIn(0, lines.size)
                    lines.add(discInsertPos, "#EXT-X-DISCONTINUITY-SEQUENCE:$updatedDisc")
                }
            }
        }

        // Normal live channels are delivered complete with only monotonic #EXT-X-MEDIA-SEQUENCE
        // renumbering (no #EXT-X-START injection that can push playback toward the eviction edge).
        return ProcessedManifest(
            manifestText = lines.joinToString("\n"),
            prefetchTargets = emptyList()
        )
    }

    internal fun canonicalSegmentKey(uri: String): String {
        val raw = uri.trim()
        val withoutHost = if (raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true)) {
            val schemeEnd = raw.indexOf("://")
            val pathStart = raw.indexOf('/', schemeEnd + 3)
            if (pathStart >= 0) raw.substring(pathStart) else raw
        } else {
            raw
        }
        val qIdx = withoutHost.indexOf('?')
        if (qIdx < 0) return withoutHost
        val base = withoutHost.substring(0, qIdx)
        val query = withoutHost.substring(qIdx + 1)
        if (query.isBlank()) return base
        // Strip ONLY CDN signature/auth query parameters; keep t/ts/e/st/key/seq/hash so
        // dynamic timestamp/sequence-parameterized segments never collide in playlist or cache.
        val volatileAuthParams = setOf(
            "token", "auth", "sign", "sig", "sign2", "sign2_method", "expires", "exp", "hdnts",
            "start_moment", "content-auth", "content-license", "hmac",
            "md5", "hdnea", "wmsauthsign", "instance", "wssecret", "wstime", "txsecret", "txtime"
        )
        val keptParams = query.split('&')
            .filter { param ->
                val name = param.substringBefore('=').lowercase(Locale.US)
                name.isNotBlank() && name !in volatileAuthParams
            }
        return if (keptParams.isEmpty()) base else "$base?${keptParams.joinToString("&")}"
    }

    private val stripInvisibleCharsRegex = Regex("""[\u0000-\u001F\u007F\u00A0\u200B-\u200D\uFEFF]""")
    private val httpAuthorityRegex = Regex("""^(https?://)([^/?#]+)(.*)$""", RegexOption.IGNORE_CASE)
    private val uriAttrRegex = Regex("""URI=(["'])([^"']+)\1""", RegexOption.IGNORE_CASE)

    fun sanitizeHttpUrl(raw: String, baseUrl: HttpUrl? = null): String {
        var s = stripInvisibleCharsRegex.replace(raw, "").trim()
        if ((s.startsWith("\"") && s.endsWith("\"")) || (s.startsWith("'") && s.endsWith("'"))) {
            if (s.length >= 2) s = s.substring(1, s.length - 1).trim()
        }
        if (s.isEmpty()) return s
        if (s.startsWith("//") && baseUrl != null) {
            s = "${baseUrl.scheme}:$s"
        }
        val m = httpAuthorityRegex.matchEntire(s)
        if (m != null) {
            val schemePrefix = m.groupValues[1].lowercase(Locale.US)
            val rawAuthority = m.groupValues[2].replace(" ", "")
            val suffix = m.groupValues[3]
            val cleanAuthority = sanitizeAuthority(rawAuthority)
            val normalizedSuffix = if (suffix.isNotEmpty() && !suffix.startsWith("/") && !suffix.startsWith("?") && !suffix.startsWith("#")) {
                "/$suffix"
            } else {
                suffix
            }
            s = "$schemePrefix$cleanAuthority$normalizedSuffix"
        }
        if (s.toHttpUrlOrNull() != null) return s

        // Percent-encode common unsafe ASCII characters in path/query if present
        val m2 = httpAuthorityRegex.matchEntire(s)
        if (m2 != null) {
            val prefix = m2.groupValues[1] + m2.groupValues[2]
            val encodedSuffix = encodeUnsafeUrlSuffix(m2.groupValues[3])
            val candidate = prefix + encodedSuffix
            if (candidate.toHttpUrlOrNull() != null) return candidate
            return candidate
        }
        if (baseUrl != null) {
            baseUrl.resolve(s)?.let { return it.toString() }
        }
        return s
    }

    private fun sanitizeAuthority(authority: String): String {
        // Handle optional userinfo@host:port cleanly
        val atIdx = authority.lastIndexOf('@')
        val userInfo = if (atIdx >= 0) authority.substring(0, atIdx + 1) else ""
        val hostPort = if (atIdx >= 0) authority.substring(atIdx + 1) else authority
        val cleanedHostPort = if (hostPort.startsWith("[")) {
            val closeIdx = hostPort.indexOf(']')
            if (closeIdx < 0) {
                hostPort
            } else {
                val ipv6Host = hostPort.substring(0, closeIdx + 1)
                val rest = hostPort.substring(closeIdx + 1)
                if (rest.startsWith(":")) {
                    val portStr = rest.substring(1)
                    val port = portStr.toIntOrNull()
                    if (port != null && port in 1..65535) "$ipv6Host:$port" else ipv6Host
                } else {
                    ipv6Host
                }
            }
        } else {
            val colonIdx = hostPort.lastIndexOf(':')
            if (colonIdx < 0) {
                hostPort.trimEnd('.')
            } else {
                val host = hostPort.substring(0, colonIdx).trimEnd('.')
                val portStr = hostPort.substring(colonIdx + 1)
                val port = portStr.toIntOrNull()
                if (port != null && port in 1..65535) "$host:$port" else host
            }
        }
        return userInfo + cleanedHostPort
    }

    private fun encodeUnsafeUrlSuffix(suffix: String): String {
        if (suffix.isEmpty()) return suffix
        val sb = StringBuilder(suffix.length + 8)
        for (ch in suffix) {
            when (ch) {
                ' ' -> sb.append("%20")
                '"' -> sb.append("%22")
                '<' -> sb.append("%3C")
                '>' -> sb.append("%3E")
                '\\' -> sb.append("%5C")
                '^' -> sb.append("%5E")
                '`' -> sb.append("%60")
                '{' -> sb.append("%7B")
                '|' -> sb.append("%7C")
                '}' -> sb.append("%7D")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    internal fun sanitizeManifestUriLine(line: String, baseUrl: HttpUrl?): String {
        val cleaned = stripInvisibleCharsRegex.replace(line, "").trim()
        if (cleaned.isEmpty()) return cleaned
        return if (
            cleaned.startsWith("http://", ignoreCase = true) ||
            cleaned.startsWith("https://", ignoreCase = true) ||
            cleaned.startsWith("//")
        ) {
            sanitizeHttpUrl(cleaned, baseUrl)
        } else {
            encodeUnsafeUrlSuffix(cleaned)
        }
    }

    internal fun sanitizeTagUriAttributes(line: String, baseUrl: HttpUrl?): String {
        if (!line.contains("URI=", ignoreCase = true)) return line
        return uriAttrRegex.replace(line) { mr ->
            val quote = mr.groupValues[1]
            val rawUri = mr.groupValues[2]
            val safe = sanitizeManifestUriLine(rawUri, baseUrl)
            "URI=$quote$safe$quote"
        }
    }

    internal fun sanitizeManifestText(rawManifest: String, baseUrl: HttpUrl?): String {
        val cleaned = rawManifest.removePrefix("\uFEFF")
        val lines = cleaned.split(Regex("""\r?\n"""))
        var changed = false
        val out = ArrayList<String>(lines.size)
        for (line in lines) {
            val trimmed = line.trim()
            val updated = when {
                trimmed.isEmpty() -> line
                trimmed.startsWith("#") -> sanitizeTagUriAttributes(trimmed, baseUrl)
                else -> sanitizeManifestUriLine(trimmed, baseUrl)
            }
            if (updated != line) changed = true
            out += updated
        }
        return if (changed) out.joinToString("\n") else rawManifest
    }
}

/**
 * Media3 HlsPlaylistParserFactory that normalizes Live media playlists in-memory.
 */
@OptIn(UnstableApi::class)
class LiveHlsPlaylistParserFactory(
    private val streamKey: String,
    private val onPrefetchSegments: ((List<String>) -> Unit)? = null
) : HlsPlaylistParserFactory {

    private val delegate = DefaultHlsPlaylistParserFactory()
    @Volatile
    private var sawMultivariantPlaylist: Boolean = false

    override fun createPlaylistParser(): ParsingLoadable.Parser<HlsPlaylist> {
        return LiveNormalizingHlsParser(
            delegate.createPlaylistParser(),
            streamKey,
            { sawMultivariantPlaylist },
            { sawMultivariantPlaylist = true },
            onPrefetchSegments
        )
    }

    override fun createPlaylistParser(
        multivariantPlaylist: HlsMultivariantPlaylist,
        previousMediaPlaylist: HlsMediaPlaylist?
    ): ParsingLoadable.Parser<HlsPlaylist> {
        sawMultivariantPlaylist = true
        return LiveNormalizingHlsParser(
            delegate.createPlaylistParser(multivariantPlaylist, previousMediaPlaylist),
            streamKey,
            { true },
            { sawMultivariantPlaylist = true },
            onPrefetchSegments
        )
    }

    private class LiveNormalizingHlsParser(
        private val delegateParser: ParsingLoadable.Parser<HlsPlaylist>,
        private val streamKey: String,
        private val isMultivariantSession: () -> Boolean,
        private val markMultivariantSession: () -> Unit,
        private val onPrefetchSegments: ((List<String>) -> Unit)?
    ) : ParsingLoadable.Parser<HlsPlaylist> {

        override fun parse(uri: Uri, inputStream: InputStream): HlsPlaylist {
            val rawText = inputStream.bufferedReader(Charsets.UTF_8).readText()
            val baseHttpUrl = LiveHlsBufferInterceptor.sanitizeHttpUrl(uri.toString()).toHttpUrlOrNull()
            val normalizedText = if (rawText.contains("-STREAM-INF", ignoreCase = true) ||
                rawText.contains("#EXT-X-MEDIA:", ignoreCase = true)
            ) {
                markMultivariantSession()
                LiveHlsBufferInterceptor.sanitizeManifestText(rawText, baseHttpUrl)
            } else if (rawText.contains("#EXT-X-PLAYLIST-TYPE:VOD", ignoreCase = true) ||
                rawText.contains("#EXT-X-ENDLIST", ignoreCase = true)
            ) {
                LiveHlsBufferInterceptor.sanitizeManifestText(rawText, baseHttpUrl)
            } else {
                val variantKey = if (isMultivariantSession()) {
                    "$streamKey|${uri.path.orEmpty()}"
                } else {
                    streamKey
                }
                val processed = LiveHlsBufferInterceptor.normalizeLiveManifest(
                    rawManifest = rawText,
                    streamKey = variantKey,
                    baseUrl = baseHttpUrl
                )
                processed.manifestText
            }
            return delegateParser.parse(uri, ByteArrayInputStream(normalizedText.toByteArray(Charsets.UTF_8)))
        }
    }
}
