package cu.mitvplus.raat.data.portal

import android.os.SystemClock
import java.util.ArrayDeque
import java.util.Locale

/**
 * Lightweight, thread-safe in-memory telemetry for diagnosing Live TV rebuffers, stalls,
 * mirror failovers, HLS sequence jumps, and HTTP/decode errors directly on top of the video.
 */
object LiveDebugTelemetry {

    private const val MAX_EVENTS = 5

    private data class EventEntry(
        val atMs: Long,
        val text: String
    )

    private val lock = Any()
    private val events = ArrayDeque<EventEntry>(MAX_EVENTS)

    @Volatile
    var lastPlaylistSummary: String = "-"
        private set

    @Volatile
    var lastSegmentSummary: String = "-"
        private set

    @Volatile
    var lastHost: String = "-"
        private set

    @Volatile
    var lastMirrorInfo: String = "-"
        private set

    @Volatile
    var lastErrorSummary: String = "-"
        private set

    @Volatile
    var lastRebufferReason: String = "-"
        private set

    @Volatile
    var lastDecoderName: String = "-"
        private set

    @Volatile
    var rebufferCount: Int = 0
        private set

    @Volatile
    var totalDroppedFrames: Int = 0
        private set

    @Volatile
    var lastStallDurationMs: Long = 0L
        private set

    @Volatile
    private var rebufferStartedMs: Long = 0L

    @Volatile
    var playlistSeqJumps: Int = 0
        private set

    @Volatile
    var playlistFetchCount: Int = 0
        private set

    @Volatile
    var segmentFetchCount: Int = 0
        private set

    @Volatile
    var httpErrorCount: Int = 0
        private set

    @Volatile
    var mirrorSwitchCount: Int = 0
        private set

    @Volatile
    var lastEventAtMs: Long = 0L
        private set

    @Volatile
    var lastSeqJumpSummary: String = ""
        private set

    fun reset(channelLabel: String = "") {
        synchronized(lock) {
            events.clear()
        }
        lastPlaylistSummary = "-"
        lastSegmentSummary = "-"
        lastHost = "-"
        lastMirrorInfo = "-"
        lastErrorSummary = "-"
        lastRebufferReason = "-"
        lastDecoderName = "-"
        lastSeqJumpSummary = ""
        rebufferCount = 0
        totalDroppedFrames = 0
        lastStallDurationMs = 0L
        rebufferStartedMs = 0L
        playlistSeqJumps = 0
        playlistFetchCount = 0
        segmentFetchCount = 0
        httpErrorCount = 0
        mirrorSwitchCount = 0
        lastEventAtMs = SystemClock.elapsedRealtime()
        if (channelLabel.isNotBlank()) {
            logEvent("OPEN $channelLabel")
        }
    }

    fun logEvent(message: String) {
        val now = SystemClock.elapsedRealtime()
        lastEventAtMs = now
        val clean = message.replace('\n', ' ').trim().take(120)
        synchronized(lock) {
            if (events.size >= MAX_EVENTS) events.removeFirst()
            events.addLast(EventEntry(now, clean))
        }
    }

    fun recordHostAndMirror(host: String, mirrorIdx: Int, mirrorCount: Int, redirected: Boolean = false) {
        if (host.isNotBlank()) lastHost = host.take(40)
        lastMirrorInfo = "m${mirrorIdx + 1}/$mirrorCount" + if (redirected) " (302)" else ""
    }

    fun recordMirrorRetry(mirrorIdx: Int, mirrorCount: Int, host: String, reason: String) {
        lastErrorSummary = "RETRY m${mirrorIdx + 1}/$mirrorCount $host: ${reason.take(48)}"
        logEvent("RETRY m${mirrorIdx + 1}/$mirrorCount ${reason.take(40)}")
    }

    fun recordMirrorSwitch(fromIdx: Int, toIdx: Int, mirrorCount: Int, reason: String) {
        mirrorSwitchCount += 1
        lastMirrorInfo = "m${toIdx + 1}/$mirrorCount"
        lastErrorSummary = "SW m${fromIdx + 1}->m${toIdx + 1}: ${reason.take(48)}"
        logEvent("SW m${fromIdx + 1}->m${toIdx + 1} ${reason.take(40)}")
    }

    fun recordPlaylistFetch(host: String, statusCode: Int, bytes: Long, elapsedMs: Long) {
        playlistFetchCount += 1
        if (host.isNotBlank()) lastHost = host.take(40)
        lastPlaylistSummary = "M3U HTTP $statusCode ${bytes}B ${elapsedMs}ms (#$playlistFetchCount)"
    }

    fun recordSegmentFetch(host: String, statusCode: Int, bytes: Long, elapsedMs: Long) {
        segmentFetchCount += 1
        if (host.isNotBlank()) lastHost = host.take(40)
        val mbps = if (elapsedMs > 0L && bytes > 0L) (bytes * 8.0) / (elapsedMs * 1000.0) else 0.0
        lastSegmentSummary = String.format(
            Locale.US,
            "SEG HTTP %d %.0fKB %dms %.2fMbps",
            statusCode,
            bytes / 1024.0,
            elapsedMs,
            mbps
        )
        if (elapsedMs >= 3_500L) {
            logEvent(String.format(Locale.US, "SLOW_SEG %dms %.2fMbps %.0fKB", elapsedMs, mbps, bytes / 1024.0))
        }
    }

    fun recordManifestNormalized(
        origSeq: Long,
        normSeq: Long,
        prevFirstSeq: Long,
        overlap: Boolean,
        dropLeading: Int,
        segCount: Int,
        targetDurSec: Double
    ) {
        val jump = if (prevFirstSeq >= 0L) normSeq - prevFirstSeq else 0L
        val unusual = (!overlap && prevFirstSeq >= 0L) || dropLeading > 0 || jump < 0L || jump > segCount
        if (unusual) {
            playlistSeqJumps += 1
            val msg = String.format(
                Locale.US,
                "SEQ orig=%d norm=%d Δ=%+d ov=%b drop=%d n=%d td=%.0f",
                origSeq,
                normSeq,
                jump,
                overlap,
                dropLeading,
                segCount,
                targetDurSec
            )
            lastSeqJumpSummary = msg
            logEvent(msg)
        } else {
            lastPlaylistSummary = String.format(
                Locale.US,
                "%s | seq=%d(orig %d) n=%d td=%.0fs",
                lastPlaylistSummary.substringBefore(" |"),
                normSeq,
                origSeq,
                segCount,
                targetDurSec
            )
        }
    }

    fun recordLoadError(kind: String, host: String, detail: String, willRetry: Boolean = true) {
        httpErrorCount += 1
        val summary = "ERR[$kind] $host ${detail.take(56)}" + if (willRetry) "" else " FATAL"
        lastErrorSummary = summary
        logEvent(summary)
    }

    fun recordDecoder(name: String) {
        if (name.isNotBlank()) lastDecoderName = name.take(36)
    }

    fun recordDroppedFrames(count: Int) {
        if (count > 0) {
            totalDroppedFrames += count
            if (count >= 10) {
                logEvent("DROP_FRAMES +$count (tot=$totalDroppedFrames)")
            }
        }
    }

    fun recordBufferingStarted(reasonHint: String) {
        if (rebufferStartedMs == 0L) {
            rebufferStartedMs = SystemClock.elapsedRealtime()
            rebufferCount += 1
            lastRebufferReason = reasonHint.take(90)
            logEvent("BUF#$rebufferCount $reasonHint")
        }
    }

    fun recordBufferingEnded() {
        val started = rebufferStartedMs
        if (started > 0L) {
            val dur = (SystemClock.elapsedRealtime() - started).coerceAtLeast(0L)
            lastStallDurationMs = dur
            rebufferStartedMs = 0L
            logEvent("READY tras ${String.format(Locale.US, "%.1fs", dur / 1000.0)}")
        }
    }

    fun currentStallMs(): Long {
        val started = rebufferStartedMs
        return if (started > 0L) (SystemClock.elapsedRealtime() - started).coerceAtLeast(0L) else 0L
    }

    fun recentEventsFormatted(maxCount: Int = 4): List<String> {
        val now = SystemClock.elapsedRealtime()
        synchronized(lock) {
            return events.toList()
                .takeLast(maxCount)
                .asReversed()
                .map { entry ->
                    val agoSec = ((now - entry.atMs) / 1000L).coerceAtLeast(0L)
                    "[-${agoSec}s] ${entry.text}"
                }
        }
    }
}
