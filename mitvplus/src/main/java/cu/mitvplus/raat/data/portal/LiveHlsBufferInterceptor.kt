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
 * 2. Injects or widens #EXT-X-START on sliding live windows so high-bitrate 720p/1080p playback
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
        val rawSegUrls = ArrayList<String>(rawSegIndices.size)
        for (idx in rawSegIndices) {
            val uri = lines[idx].trim()
            rawSegUrls += uri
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
            var firstOverlapIdx = -1
            var lastOverlapIdx = -1
            for (i in segKeys.indices) {
                if (seqState.seqBySegmentKey.containsKey(segKeys[i])) {
                    if (firstOverlapIdx < 0) firstOverlapIdx = i
                    lastOverlapIdx = i
                }
            }
            var firstSeq: Long
            if (firstOverlapIdx >= 0) {
                val overlapSeq = seqState.seqBySegmentKey[segKeys[firstOverlapIdx]]!!
                // Backfill any lagging-replica older prefix segments relative to overlapSeq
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
                firstSeq = seqState.seqBySegmentKey[segKeys.first()] ?: overlapSeq
                if (seqState.lastFirstSeq >= 0L && firstSeq < seqState.lastFirstSeq) {
                    // Transient lagging CDN replica returned older prefix alongside known segments;
                    // keep existing mappings intact and hold lastFirstSeq so ExoPlayer never resets.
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

        if (mediaSequenceIdx >= 0) {
            lines[mediaSequenceIdx] = "#EXT-X-MEDIA-SEQUENCE:$newMediaSequence"
        } else {
            val insertPos = (headerInsertIdx + 1).coerceIn(0, lines.size)
            lines.add(insertPos, "#EXT-X-MEDIA-SEQUENCE:$newMediaSequence")
            if (headerInsertIdx >= insertPos - 1) headerInsertIdx = insertPos
        }

        // 2. Ensure a safe #EXT-X-START cushion on sliding live windows without pushing too close
        // to the trailing eviction edge (which causes repeated BEHIND_LIVE_WINDOW rebuffering).
        val totalWindowSec = rawSegDurations.sum().coerceAtLeast(targetDuration * rawSegIndices.size)
        if (rawSegIndices.size >= 2 && totalWindowSec >= 8.0) {
            val cushionRatio = when {
                totalWindowSec < 20.0 -> 0.45
                totalWindowSec < 32.0 -> 0.55
                else -> 0.50
            }
            val maxSafe = if (totalWindowSec < 20.0) {
                (totalWindowSec - targetDuration * 1.25).coerceAtLeast(3.0)
            } else {
                (totalWindowSec - targetDuration * 1.08).coerceAtLeast(3.5)
            }
            val maxCushion = if (totalWindowSec >= 56.0) 20.0 else 14.0
            val safeOffset = (totalWindowSec * cushionRatio)
                .coerceIn(minOf(4.5, maxSafe), maxSafe)
                .coerceAtMost(maxCushion)
            val startLine = String.format(Locale.US, "#EXT-X-START:TIME-OFFSET=-%.1f,PRECISE=NO", safeOffset)
            if (!hasStartTag) {
                val insertAt = (headerInsertIdx + 1).coerceIn(0, lines.size)
                lines.add(insertAt, startLine)
            } else if (
                startTagIdx in lines.indices &&
                existingStartOffsetSec != null &&
                existingStartOffsetSec in -5.5..-0.01 &&
                totalWindowSec >= 15.0
            ) {
                lines[startTagIdx] = startLine
            }
        }

        val prefetchTargets = if (baseUrl != null) {
            rawSegUrls.takeLast(3).mapNotNull { rawSeg ->
                val resolved = baseUrl.resolve(rawSeg)?.toString()?.trim().orEmpty()
                val lower = resolved.lowercase(Locale.US)
                if (resolved.isNotEmpty() &&
                    ".m3u8" !in lower &&
                    (".ts" in lower || ".m4s" in lower || ".aac" in lower || ".mp4" in lower)
                ) {
                    resolved
                } else {
                    null
                }
            }.distinct()
        } else {
            emptyList()
        }

        return ProcessedManifest(
            manifestText = lines.joinToString("\n"),
            prefetchTargets = prefetchTargets
        )
    }

    internal fun canonicalSegmentKey(uri: String): String {
        val qIdx = uri.indexOf('?')
        if (qIdx < 0) return uri
        val base = uri.substring(0, qIdx)
        val query = uri.substring(qIdx + 1)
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
 * Media3 HlsPlaylistParserFactory that normalizes Live media playlists in-memory and triggers
 * background segment prefetching for the latest upcoming segments on Starlink Mini.
 */
@OptIn(UnstableApi::class)
class LiveHlsPlaylistParserFactory(
    private val streamKey: String,
    private val onPrefetchSegments: ((List<String>) -> Unit)? = null
) : HlsPlaylistParserFactory {

    private val delegate = DefaultHlsPlaylistParserFactory()

    override fun createPlaylistParser(): ParsingLoadable.Parser<HlsPlaylist> {
        return LiveNormalizingHlsParser(delegate.createPlaylistParser(), streamKey, onPrefetchSegments)
    }

    override fun createPlaylistParser(
        multivariantPlaylist: HlsMultivariantPlaylist,
        previousMediaPlaylist: HlsMediaPlaylist?
    ): ParsingLoadable.Parser<HlsPlaylist> {
        return LiveNormalizingHlsParser(
            delegate.createPlaylistParser(multivariantPlaylist, previousMediaPlaylist),
            streamKey,
            onPrefetchSegments
        )
    }

    private class LiveNormalizingHlsParser(
        private val delegateParser: ParsingLoadable.Parser<HlsPlaylist>,
        private val streamKey: String,
        private val onPrefetchSegments: ((List<String>) -> Unit)?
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
                val processed = LiveHlsBufferInterceptor.normalizeLiveManifest(
                    rawManifest = rawText,
                    streamKey = variantKey,
                    baseUrl = uri.toString().toHttpUrlOrNull()
                )
                if (processed.prefetchTargets.isNotEmpty()) {
                    onPrefetchSegments?.invoke(processed.prefetchTargets)
                }
                processed.manifestText
            }
            return delegateParser.parse(uri, ByteArrayInputStream(normalizedText.toByteArray(Charsets.UTF_8)))
        }
    }
}
