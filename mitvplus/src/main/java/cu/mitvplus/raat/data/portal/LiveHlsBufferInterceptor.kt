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
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.ceil

/**
 * Stabilizes Live HLS playback across multi-origin IPTV/CDN edges without background prefetching
 * or segment RAM caching:
 * 1. Normalizes #EXT-X-MEDIA-SEQUENCE monotonically per canonical segment URI so CDN replica
 *    sequence jumps (-43 / +47) never reset ExoPlayer's playlist tracker every 10-15s.
 * 2. Trims leading edge segments on sliding 24/7 channels while preserving #EXT-X-KEY, #EXT-X-MAP,
 *    and #EXT-X-DISCONTINUITY-SEQUENCE alignment to prevent short-window stalls/jumps.
 * 3. Injects or widens #EXT-X-START on sliding live windows so high-bitrate 720p/1080p playback
 *    starts with a healthy multi-segment cushion instead of starving against the live edge.
 */
object LiveHlsBufferInterceptor : Interceptor {

    private class PlaylistSeqState {
        val lock = Any()
        val seqBySegmentKey = LinkedHashMap<String, Long>()
        var nextSeq: Long = 0L
        var lastFirstSeq: Long = -1L
        var initialized: Boolean = false
    }

    data class LiveTelemetrySnapshot(
        val manifestCount: Long = 0L,
        val lastTargetDurationSec: Double = 0.0,
        val lastMediaSequence: Long = 0L,
        val activeCdnHost: String = "",
        val sniMaskActive: Boolean = false,
        val protocolFlipCount: Int = 0,
        val errorCount: Int = 0,
        val lastHttpStatus: Int = 0,
        val lastErrorMessage: String = "",
        val avgLatencyMs: Long = 0L,
        val updatedAtMs: Long = 0L
    )

    private val seqStates = ConcurrentHashMap<String, PlaylistSeqState>()
    private val sessionGeneration = AtomicLong(0L)

    // Telemetry metrics for network diagnostics
    private val telemetryManifestCount = AtomicLong(0L)
    private val telemetryLastTargetDurBits = AtomicLong(0L)
    private val telemetryLastMediaSeq = AtomicLong(0L)
    private val telemetryActiveCdnHost = AtomicReference("")
    private val telemetrySniMaskActive = java.util.concurrent.atomic.AtomicBoolean(false)
    private val telemetryProtocolFlips = AtomicInteger(0)
    private val telemetryErrorCount = AtomicInteger(0)
    private val telemetryLastHttpStatus = AtomicInteger(0)
    private val telemetryLastErrorMsg = AtomicReference("")
    private val telemetryLatencySumMs = AtomicLong(0L)
    private val telemetryLatencyCount = AtomicLong(0L)
    private val telemetryUpdatedAtMs = AtomicLong(0L)

    fun recordNetworkSuccess(host: String, latencyMs: Long, sniMasked: Boolean) {
        if (host.isNotBlank()) telemetryActiveCdnHost.set(host)
        if (sniMasked) telemetrySniMaskActive.set(true)
        if (latencyMs > 0L) {
            telemetryLatencySumMs.addAndGet(latencyMs)
            telemetryLatencyCount.incrementAndGet()
        }
        telemetryLastHttpStatus.set(200)
        telemetryUpdatedAtMs.set(System.currentTimeMillis())
    }

    fun recordNetworkError(host: String, httpStatus: Int, message: String) {
        if (host.isNotBlank()) telemetryActiveCdnHost.set(host)
        telemetryErrorCount.incrementAndGet()
        if (httpStatus > 0) telemetryLastHttpStatus.set(httpStatus)
        if (message.isNotBlank()) telemetryLastErrorMsg.set(message.take(64))
        telemetryUpdatedAtMs.set(System.currentTimeMillis())
    }

    fun recordProtocolFlip() {
        telemetryProtocolFlips.incrementAndGet()
        telemetryUpdatedAtMs.set(System.currentTimeMillis())
    }

    fun telemetrySnapshot(): LiveTelemetrySnapshot {
        val count = telemetryLatencyCount.get()
        val avg = if (count > 0L) telemetryLatencySumMs.get() / count else 0L
        return LiveTelemetrySnapshot(
            manifestCount = telemetryManifestCount.get(),
            lastTargetDurationSec = java.lang.Double.longBitsToDouble(telemetryLastTargetDurBits.get()),
            lastMediaSequence = telemetryLastMediaSeq.get(),
            activeCdnHost = telemetryActiveCdnHost.get(),
            sniMaskActive = telemetrySniMaskActive.get(),
            protocolFlipCount = telemetryProtocolFlips.get(),
            errorCount = telemetryErrorCount.get(),
            lastHttpStatus = telemetryLastHttpStatus.get(),
            lastErrorMessage = telemetryLastErrorMsg.get(),
            avgLatencyMs = avg,
            updatedAtMs = telemetryUpdatedAtMs.get()
        )
    }

    fun resetTelemetry() {
        telemetryManifestCount.set(0L)
        telemetryLastTargetDurBits.set(0L)
        telemetryLastMediaSeq.set(0L)
        telemetryActiveCdnHost.set("")
        telemetrySniMaskActive.set(false)
        telemetryProtocolFlips.set(0)
        telemetryErrorCount.set(0)
        telemetryLastHttpStatus.set(0)
        telemetryLastErrorMsg.set("")
        telemetryLatencySumMs.set(0L)
        telemetryLatencyCount.set(0L)
        telemetryUpdatedAtMs.set(0L)
    }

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
        @Suppress("UNUSED_PARAMETER") baseUrl: HttpUrl?,
        is247: Boolean = false
    ): ProcessedManifest {
        val cleaned = rawManifest.removePrefix("\uFEFF")
        var lines = cleaned.split(Regex("""\r?\n""")).toMutableList()

        // Pre-pass for finite / master detection & 24/7 edge trimming
        var preFinite = false
        var preMaster = false
        var preTargetDur = 5.0
        val segStarts = mutableListOf<Int>()
        for (i in lines.indices) {
            val l = lines[i].trim()
            if (l.isEmpty()) continue
            when {
                l.startsWith("#EXT-X-PLAYLIST-TYPE:VOD", ignoreCase = true) ||
                    l.startsWith("#EXT-X-ENDLIST", ignoreCase = true) -> preFinite = true
                l.contains("-STREAM-INF", ignoreCase = true) ||
                    l.startsWith("#EXT-X-MEDIA:", ignoreCase = true) -> preMaster = true
                l.startsWith("#EXT-X-TARGETDURATION:", ignoreCase = true) -> {
                    preTargetDur = (l.substringAfter(':').trim().toDoubleOrNull() ?: 5.0).coerceAtLeast(1.0)
                }
                l.startsWith("#EXTINF:", ignoreCase = true) -> segStarts += i
            }
        }

        if (preFinite || preMaster || segStarts.isEmpty()) {
            return ProcessedManifest(rawManifest, emptyList())
        }

        // 0. Trim leading oldest segments on sliding 24/7 channels (port of proxy.js lines 46758-46815)
        if (is247 && segStarts.size >= 5) {
            val drop = ceil(10.0 / preTargetDur).toInt()
                .coerceIn(1, 3)
                .coerceAtMost(segStarts.size - 3)
            if (drop > 0) {
                val cutAt = segStarts[drop]
                val head = lines.subList(0, segStarts[0]).toMutableList()
                var lastKeyTag = ""
                var lastMapTag = ""
                var discDropped = 0
                for (j in segStarts[0] until cutAt) {
                    val s = lines[j].trim()
                    when {
                        s.startsWith("#EXT-X-KEY:", ignoreCase = true) -> lastKeyTag = lines[j]
                        s.startsWith("#EXT-X-MAP:", ignoreCase = true) -> lastMapTag = lines[j]
                        s.startsWith("#EXT-X-DISCONTINUITY", ignoreCase = true) &&
                            !s.startsWith("#EXT-X-DISCONTINUITY-SEQUENCE:", ignoreCase = true) -> discDropped++
                    }
                }
                for (h in head.indices) {
                    val s = head[h].trim()
                    if (s.startsWith("#EXT-X-MEDIA-SEQUENCE:", ignoreCase = true)) {
                        val origSeq = s.substringAfter(':').trim().toLongOrNull() ?: 0L
                        head[h] = "#EXT-X-MEDIA-SEQUENCE:${origSeq + drop}"
                    } else if (s.startsWith("#EXT-X-DISCONTINUITY-SEQUENCE:", ignoreCase = true)) {
                        val origDisc = s.substringAfter(':').trim().toLongOrNull() ?: 0L
                        head[h] = "#EXT-X-DISCONTINUITY-SEQUENCE:${origDisc + discDropped}"
                    }
                }
                if (lastKeyTag.isNotBlank()) head += lastKeyTag
                if (lastMapTag.isNotBlank()) head += lastMapTag
                lines = (head + lines.subList(cutAt, lines.size)).toMutableList()
            }
        }

        var isFinite = false
        var isMaster = false
        var targetDuration = 5.0
        var hasStartTag = false
        var startTagIdx = -1
        var existingStartOffsetSec: Double? = null
        var headerInsertIdx = 0
        var mediaSequenceIdx = -1
        var originalMediaSequence = 0L

        val rawSegIndices = mutableListOf<Int>()
        val rawSegDurations = mutableListOf<Double>()
        var lastExtinfDuration = 0.0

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
                        headerInsertIdx = i
                    }
                    line.startsWith("#EXT-X-MEDIA-SEQUENCE:", ignoreCase = true) -> {
                        mediaSequenceIdx = i
                        originalMediaSequence = line.substringAfter(':').trim().toLongOrNull() ?: 0L
                        headerInsertIdx = i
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
                    line.startsWith("#EXTINF:", ignoreCase = true) -> {
                        lastExtinfDuration = line.substringAfter(':')
                            .substringBefore(',')
                            .trim()
                            .toDoubleOrNull() ?: targetDuration
                    }
                }
            } else {
                rawSegIndices += i
                rawSegDurations += if (lastExtinfDuration > 0.0) lastExtinfDuration else targetDuration
                lastExtinfDuration = 0.0
            }
        }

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
        val newMediaSequence = synchronized(seqState.lock) {
            if (!seqState.initialized) {
                seqState.initialized = true
                seqState.nextSeq = originalMediaSequence
            }
            var hasUnseenSegment = false
            for (k in segKeys) {
                if (!seqState.seqBySegmentKey.containsKey(k)) {
                    seqState.seqBySegmentKey[k] = seqState.nextSeq++
                    hasUnseenSegment = true
                }
            }
            var firstSeq = seqState.seqBySegmentKey[segKeys.first()] ?: originalMediaSequence
            if (seqState.lastFirstSeq >= 0L && firstSeq < seqState.lastFirstSeq) {
                if (hasUnseenSegment) {
                    for (k in segKeys) {
                        seqState.seqBySegmentKey[k] = seqState.nextSeq++
                    }
                    firstSeq = seqState.seqBySegmentKey[segKeys.first()] ?: seqState.lastFirstSeq
                } else {
                    // Transient stale CDN replica returned already-seen older segments;
                    // preserve existing sequence mappings and hold lastFirstSeq without resetting.
                    firstSeq = seqState.lastFirstSeq
                }
            }
            seqState.lastFirstSeq = maxOf(seqState.lastFirstSeq, firstSeq)
            while (seqState.seqBySegmentKey.size > 256) {
                val oldestKey = seqState.seqBySegmentKey.keys.firstOrNull() ?: break
                seqState.seqBySegmentKey.remove(oldestKey)
            }
            firstSeq
        }

        if (mediaSequenceIdx >= 0) {
            lines[mediaSequenceIdx] = "#EXT-X-MEDIA-SEQUENCE:$newMediaSequence"
        } else {
            val insertPos = (headerInsertIdx + 1).coerceIn(0, lines.size)
            lines.add(insertPos, "#EXT-X-MEDIA-SEQUENCE:$newMediaSequence")
            if (startTagIdx >= insertPos) startTagIdx++
            if (headerInsertIdx >= insertPos - 1) headerInsertIdx = insertPos
        }

        // 2. Ensure a safe #EXT-X-START cushion on sliding live windows without pushing too close
        // to the trailing eviction edge (which causes repeated BEHIND_LIVE_WINDOW rebuffering).
        val totalWindowSec = rawSegDurations.sum().coerceAtLeast(targetDuration * rawSegIndices.size)
        val marginFromTail = targetDuration * 1.5
        if (is247) {
            val startLine = "#EXT-X-START:TIME-OFFSET=-15.0,PRECISE=NO"
            if (!hasStartTag) {
                val insertAt = (headerInsertIdx + 1).coerceIn(0, lines.size)
                lines.add(insertAt, startLine)
            } else if (startTagIdx in lines.indices) {
                lines[startTagIdx] = startLine
            }
        } else if (rawSegIndices.size >= 4 && totalWindowSec >= 16.0) {
            val maxSafe = (totalWindowSec - marginFromTail).coerceAtLeast(4.5)
            val safeOffset = (totalWindowSec * 0.45)
                .coerceIn(4.5, maxSafe)
                .coerceAtMost(14.0)
            val startLine = String.format(Locale.US, "#EXT-X-START:TIME-OFFSET=-%.1f,PRECISE=NO", safeOffset)
            if (!hasStartTag) {
                val insertAt = (headerInsertIdx + 1).coerceIn(0, lines.size)
                lines.add(insertAt, startLine)
            } else if (
                startTagIdx in lines.indices &&
                existingStartOffsetSec != null &&
                existingStartOffsetSec in -5.5..-0.01 &&
                totalWindowSec >= 18.0
            ) {
                lines[startTagIdx] = startLine
            }
        } else if (rawSegIndices.size == 3 && totalWindowSec >= 15.0) {
            val maxSafe = (totalWindowSec - marginFromTail).coerceAtLeast(3.0)
            val safeOffset = (totalWindowSec * 0.30).coerceIn(3.0, minOf(5.0, maxSafe))
            val startLine = String.format(Locale.US, "#EXT-X-START:TIME-OFFSET=-%.1f,PRECISE=NO", safeOffset)
            if (!hasStartTag) {
                val insertAt = (headerInsertIdx + 1).coerceIn(0, lines.size)
                lines.add(insertAt, startLine)
            }
        }

        telemetryManifestCount.incrementAndGet()
        telemetryLastTargetDurBits.set(java.lang.Double.doubleToRawLongBits(targetDuration))
        telemetryLastMediaSeq.set(newMediaSequence)
        telemetryUpdatedAtMs.set(System.currentTimeMillis())

        return ProcessedManifest(
            manifestText = lines.joinToString("\n"),
            prefetchTargets = emptyList()
        )
    }

    internal fun canonicalSegmentKey(uri: String): String {
        val qIdx = uri.indexOf('?')
        if (qIdx < 0) return uri
        val base = uri.substring(0, qIdx)
        val query = uri.substring(qIdx + 1)
        if (query.isBlank()) return base
        val volatileAuthParams = setOf(
            "token", "auth", "sign", "sig", "sign2", "expires", "exp", "hdnts",
            "start_moment", "content-auth", "content-license", "hmac"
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
 * Media3 HlsPlaylistParserFactory that normalizes Live media playlists in-memory without
 * touching .ts/.m4s segments or performing any background prefetching.
 */
@OptIn(UnstableApi::class)
class LiveHlsPlaylistParserFactory(
    private val streamKey: String,
    private val is247: Boolean = false
) : HlsPlaylistParserFactory {

    private val delegate = DefaultHlsPlaylistParserFactory()

    override fun createPlaylistParser(): ParsingLoadable.Parser<HlsPlaylist> {
        return LiveNormalizingHlsParser(delegate.createPlaylistParser(), streamKey, is247)
    }

    override fun createPlaylistParser(
        multivariantPlaylist: HlsMultivariantPlaylist,
        previousMediaPlaylist: HlsMediaPlaylist?
    ): ParsingLoadable.Parser<HlsPlaylist> {
        return LiveNormalizingHlsParser(
            delegate.createPlaylistParser(multivariantPlaylist, previousMediaPlaylist),
            streamKey,
            is247
        )
    }

    private class LiveNormalizingHlsParser(
        private val delegateParser: ParsingLoadable.Parser<HlsPlaylist>,
        private val streamKey: String,
        private val is247: Boolean
    ) : ParsingLoadable.Parser<HlsPlaylist> {

        override fun parse(uri: Uri, inputStream: InputStream): HlsPlaylist {
            val rawText = inputStream.bufferedReader(Charsets.UTF_8).readText()
            val normalizedText = if (rawText.contains("-STREAM-INF", ignoreCase = true) ||
                rawText.contains("#EXT-X-MEDIA:", ignoreCase = true) ||
                rawText.contains("#EXT-X-PLAYLIST-TYPE:VOD", ignoreCase = true) ||
                rawText.contains("#EXT-X-ENDLIST", ignoreCase = true)
            ) {
                rawText
            } else {
                val variantKey = "$streamKey|${uri.path.orEmpty()}"
                LiveHlsBufferInterceptor.normalizeLiveManifest(
                    rawManifest = rawText,
                    streamKey = variantKey,
                    baseUrl = uri.toString().toHttpUrlOrNull(),
                    is247 = is247
                ).manifestText
            }
            return delegateParser.parse(uri, ByteArrayInputStream(normalizedText.toByteArray(Charsets.UTF_8)))
        }
    }
}
