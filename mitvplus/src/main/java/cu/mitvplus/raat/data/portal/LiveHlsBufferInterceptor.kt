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

        if (isFinite || isMaster || rawSegIndices.isEmpty()) {
            return ProcessedManifest(rawManifest, emptyList())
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
            val normalizedText = if (rawText.contains("-STREAM-INF", ignoreCase = true) ||
                rawText.contains("#EXT-X-MEDIA:", ignoreCase = true)
            ) {
                markMultivariantSession()
                rawText
            } else if (rawText.contains("#EXT-X-PLAYLIST-TYPE:VOD", ignoreCase = true) ||
                rawText.contains("#EXT-X-ENDLIST", ignoreCase = true)
            ) {
                rawText
            } else {
                val variantKey = if (isMultivariantSession()) {
                    "$streamKey|${uri.path.orEmpty()}"
                } else {
                    streamKey
                }
                val processed = LiveHlsBufferInterceptor.normalizeLiveManifest(
                    rawManifest = rawText,
                    streamKey = variantKey,
                    baseUrl = uri.toString().toHttpUrlOrNull()
                )
                processed.manifestText
            }
            return delegateParser.parse(uri, ByteArrayInputStream(normalizedText.toByteArray(Charsets.UTF_8)))
        }
    }
}
