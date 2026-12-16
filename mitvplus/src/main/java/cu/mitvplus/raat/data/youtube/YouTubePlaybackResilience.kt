package cu.mitvplus.raat.data.youtube

import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import java.io.IOException
import java.io.InterruptedIOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Tracks per-video and global extraction strategy health, URL expiration, and
 * adaptive/codec safety cooldowns so retries & block recovery rotate cleanly
 * across NewPipe and InnerTube client profiles instead of repeating a failing path.
 */
internal object YouTubeStrategyHealth {

    const val STRATEGY_NEWPIPE = "NEWPIPE"
    const val STRATEGY_ANDROID_VR = "ANDROID_VR"
    const val STRATEGY_IOS = "IOS"
    const val STRATEGY_ANDROID = "ANDROID"
    const val STRATEGY_TVHTML5 = "TVHTML5_SIMPLY_EMBEDDED_PLAYER"
    const val STRATEGY_WEB_EMBEDDED = "WEB_EMBEDDED_PLAYER"
    const val STRATEGY_MWEB = "MWEB"

    val defaultStrategyOrder: List<String> = listOf(
        STRATEGY_NEWPIPE,
        STRATEGY_ANDROID_VR,
        STRATEGY_IOS,
        STRATEGY_ANDROID,
        STRATEGY_TVHTML5,
        STRATEGY_WEB_EMBEDDED,
        STRATEGY_MWEB
    )

    private const val STRATEGY_COOLDOWN_MS = 10L * 60_000L
    private const val GLOBAL_BLOCK_COOLDOWN_MS = 90_000L
    private const val EXPIRY_SAFETY_BUFFER_SEC = 480L

    private val perVideoFailedUntil = ConcurrentHashMap<String, ConcurrentHashMap<String, Long>>()
    private val lastUsedStrategyByVideo = ConcurrentHashMap<String, String>()
    private val globalDegradedUntil = ConcurrentHashMap<String, Long>()
    private val safeCodecPreferredUntil = ConcurrentHashMap<String, Long>()
    private val hlsPreferredUntil = ConcurrentHashMap<String, Long>()

    fun markLastStrategyUsed(videoId: String, strategy: String) {
        val cleanId = videoId.trim().removePrefix("yt_")
        if (cleanId.isBlank() || strategy.isBlank()) return
        lastUsedStrategyByVideo[cleanId] = strategy
    }

    fun getLastStrategyUsed(videoId: String): String? {
        val cleanId = videoId.trim().removePrefix("yt_")
        return lastUsedStrategyByVideo[cleanId]
    }

    fun markStrategyFailed(
        videoId: String,
        strategy: String,
        isHardBlock: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val cleanId = videoId.trim().removePrefix("yt_")
        if (cleanId.isNotBlank() && strategy.isNotBlank()) {
            val map = perVideoFailedUntil.getOrPut(cleanId) { ConcurrentHashMap() }
            map[strategy] = nowMs + STRATEGY_COOLDOWN_MS
            if (perVideoFailedUntil.size > 256) {
                perVideoFailedUntil.entries.removeIf { (_, entries) ->
                    entries.values.all { it <= nowMs }
                }
            }
        }
        if (isHardBlock && strategy.isNotBlank()) {
            globalDegradedUntil[strategy] = nowMs + GLOBAL_BLOCK_COOLDOWN_MS
        }
    }

    fun markProgressiveStalled(
        videoId: String,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val cleanId = videoId.trim().removePrefix("yt_")
        if (cleanId.isBlank()) return
        hlsPreferredUntil[cleanId] = nowMs + STRATEGY_COOLDOWN_MS
    }

    fun shouldPreferHls(videoId: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val cleanId = videoId.trim().removePrefix("yt_")
        val until = hlsPreferredUntil[cleanId] ?: return false
        if (nowMs >= until) {
            hlsPreferredUntil.remove(cleanId)
            return false
        }
        return true
    }

    fun demoteLastStrategyForVideo(
        videoId: String,
        isHardBlock: Boolean = true,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val cleanId = videoId.trim().removePrefix("yt_")
        if (cleanId.isBlank()) return
        if (isHardBlock) {
            safeCodecPreferredUntil[cleanId] = nowMs + STRATEGY_COOLDOWN_MS
        }
        val last = lastUsedStrategyByVideo[cleanId] ?: return
        markStrategyFailed(cleanId, last, isHardBlock = isHardBlock, nowMs = nowMs)
    }

    fun shouldPreferSafeCodec(videoId: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val cleanId = videoId.trim().removePrefix("yt_")
        val until = safeCodecPreferredUntil[cleanId] ?: return false
        if (nowMs >= until) {
            safeCodecPreferredUntil.remove(cleanId)
            return false
        }
        return true
    }

    fun clearVideoHealth(videoId: String) {
        val cleanId = videoId.trim().removePrefix("yt_")
        if (cleanId.isBlank()) return
        perVideoFailedUntil.remove(cleanId)
        lastUsedStrategyByVideo.remove(cleanId)
        safeCodecPreferredUntil.remove(cleanId)
        hlsPreferredUntil.remove(cleanId)
    }

    fun orderedStrategiesFor(
        videoId: String,
        rotateOnFailure: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
        isLongVod: Boolean = false
    ): List<String> {
        val cleanId = videoId.trim().removePrefix("yt_")
        val lastUsed = if (rotateOnFailure) lastUsedStrategyByVideo[cleanId] else null
        val preferHls = !isLongVod && shouldPreferHls(cleanId, nowMs)
        val videoCooldowns = perVideoFailedUntil[cleanId]
        val baseOrder = if (preferHls) {
            listOf(STRATEGY_IOS) + defaultStrategyOrder.filterNot { it == STRATEGY_IOS }
        } else {
            defaultStrategyOrder
        }
        val healthy = mutableListOf<String>()
        val cooldownFallback = mutableListOf<String>()
        for (strategy in baseOrder) {
            if (strategy == lastUsed) {
                cooldownFallback += strategy
                continue
            }
            val perVidUntil = videoCooldowns?.get(strategy) ?: 0L
            val globalUntil = globalDegradedUntil[strategy] ?: 0L
            if (nowMs < perVidUntil || nowMs < globalUntil) {
                cooldownFallback += strategy
            } else {
                healthy += strategy
            }
        }
        return healthy + cooldownFallback
    }

    fun isStreamUrlExpiredOrExpiringSoon(
        url: String?,
        bufferSeconds: Long = EXPIRY_SAFETY_BUFFER_SEC,
        nowEpochSec: Long = System.currentTimeMillis() / 1000L
    ): Boolean {
        val clean = url?.trim().orEmpty()
        if (clean.isEmpty()) return true
        val expireSec = runCatching {
            Uri.parse(clean).getQueryParameter("expire")?.toLongOrNull()
        }.getOrNull() ?: return false
        return expireSec <= (nowEpochSec + bufferSeconds)
    }

    fun isYouTubeProgressiveCdnUrl(url: String?): Boolean {
        val clean = url?.trim().orEmpty()
        if (clean.isEmpty()) return false
        val lower = clean.lowercase(Locale.US)
        if (".m3u8" in lower || "/playlist/index.m3u8" in lower || "manifest/hls" in lower) {
            return false
        }
        val host = runCatching { Uri.parse(clean).host.orEmpty().lowercase(Locale.US) }.getOrDefault("")
        return host.endsWith("googlevideo.com") || host.endsWith(".youtube.com") && "/videoplayback" in lower
    }
}

/**
 * Wraps an HTTP [DataSource.Factory] so progressive YouTube `googlevideo.com` URLs are read in
 * bounded ranged chunks (~2.5 MB per HTTP Range GET) instead of long-lived unbounded sockets
 * that YouTube's CDN frequently throttles or resets mid-playback.
 */
@OptIn(UnstableApi::class)
internal class YouTubeChunkedRangeDataSourceFactory(
    private val upstreamFactory: DataSource.Factory,
    private val chunkSizeBytes: Long = DEFAULT_CHUNK_SIZE_BYTES
) : DataSource.Factory {

    override fun createDataSource(): DataSource {
        return YouTubeChunkedRangeDataSource(
            upstream = upstreamFactory.createDataSource(),
            chunkSizeBytes = chunkSizeBytes
        )
    }

    companion object {
        const val DEFAULT_CHUNK_SIZE_BYTES = 2_621_440L // 2.5 MB per Range burst (fewer roundtrips on >1h seeks)
    }
}

@OptIn(UnstableApi::class)
internal class YouTubeChunkedRangeDataSource(
    private val upstream: DataSource,
    private val chunkSizeBytes: Long = YouTubeChunkedRangeDataSourceFactory.DEFAULT_CHUNK_SIZE_BYTES
) : BaseDataSource(/* isNetwork = */ true) {

    private var rootSpec: DataSpec? = null
    private var activeUri: Uri? = null
    private var currentPosition: Long = 0L
    private var knownTotalLength: Long = C.LENGTH_UNSET.toLong()
    private var requestEndOffset: Long = C.LENGTH_UNSET.toLong()
    private var chunkBytesRemaining: Long = 0L
    private var chunkOpenedNanoTime: Long = 0L
    private var chunkBytesRead: Long = 0L
    private var reopenedForCurrentChunk: Boolean = false
    private var upstreamOpened: Boolean = false
    private var chunkingEnabled: Boolean = false
    private var sourceOpened: Boolean = false

    override fun open(dataSpec: DataSpec): Long {
        rootSpec = dataSpec
        activeUri = dataSpec.uri
        currentPosition = dataSpec.position.coerceAtLeast(0L)
        knownTotalLength = C.LENGTH_UNSET.toLong()
        requestEndOffset = if (dataSpec.length != C.LENGTH_UNSET.toLong() && dataSpec.length > 0L) {
            currentPosition + dataSpec.length
        } else {
            C.LENGTH_UNSET.toLong()
        }

        val urlStr = dataSpec.uri.toString()
        val isGet = dataSpec.httpMethod == DataSpec.HTTP_METHOD_GET
        val shouldChunk = isGet &&
            YouTubeStrategyHealth.isYouTubeProgressiveCdnUrl(urlStr) &&
            (dataSpec.length == C.LENGTH_UNSET.toLong() || dataSpec.length > chunkSizeBytes)

        chunkingEnabled = shouldChunk
        if (!shouldChunk) {
            transferInitializing(dataSpec)
            val len = upstream.open(dataSpec)
            upstreamOpened = true
            sourceOpened = true
            activeUri = upstream.uri ?: dataSpec.uri
            transferStarted(dataSpec)
            return len
        }

        val clenFromQuery = runCatching {
            dataSpec.uri.getQueryParameter("clen")?.toLongOrNull()?.takeIf { it > 0L }
        }.getOrNull()
        if (clenFromQuery != null) {
            knownTotalLength = clenFromQuery
        }

        transferInitializing(dataSpec)
        openNextChunk(initial = true)
        sourceOpened = true
        transferStarted(dataSpec)

        return when {
            requestEndOffset != C.LENGTH_UNSET.toLong() -> {
                val effectiveEnd = if (knownTotalLength > 0L) minOf(requestEndOffset, knownTotalLength) else requestEndOffset
                (effectiveEnd - dataSpec.position).coerceAtLeast(0L)
            }
            knownTotalLength > 0L -> (knownTotalLength - dataSpec.position).coerceAtLeast(0L)
            else -> C.LENGTH_UNSET.toLong()
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (!chunkingEnabled) {
            return upstream.read(buffer, offset, length)
        }

        while (true) {
            if (requestEndOffset != C.LENGTH_UNSET.toLong() && currentPosition >= requestEndOffset) {
                return C.RESULT_END_OF_INPUT
            }
            if (knownTotalLength > 0L && currentPosition >= knownTotalLength) {
                return C.RESULT_END_OF_INPUT
            }

            if (!upstreamOpened || (chunkBytesRemaining == 0L)) {
                closeUpstreamQuietly()
                val openedAny = try {
                    openNextChunk(initial = false)
                } catch (_: EndOfStreamRangeException) {
                    return C.RESULT_END_OF_INPUT
                }
                if (!openedAny) {
                    return C.RESULT_END_OF_INPUT
                }
            }

            val maxToRead = if (chunkBytesRemaining > 0L) {
                minOf(length.toLong(), chunkBytesRemaining).toInt()
            } else {
                length
            }

            val readCount = try {
                upstream.read(buffer, offset, maxToRead)
            } catch (io: IOException) {
                if (io is InterruptedIOException || isFatalHttpStatus(io)) {
                    throw io
                }
                // Reopen current byte offset once cleanly on transient CDN TCP reset
                if (reopenAtCurrentOffset()) {
                    continue
                }
                throw io
            }

            if (readCount == C.RESULT_END_OF_INPUT) {
                val expectedMore = (knownTotalLength > 0L && currentPosition < knownTotalLength) ||
                    (requestEndOffset != C.LENGTH_UNSET.toLong() && currentPosition < requestEndOffset)
                closeUpstreamQuietly()
                if (!expectedMore && chunkBytesRemaining <= 0L) {
                    return C.RESULT_END_OF_INPUT
                }
                if (expectedMore || chunkBytesRemaining > 0L) {
                    val openedMore = try {
                        openNextChunk(initial = false)
                    } catch (_: EndOfStreamRangeException) {
                        return C.RESULT_END_OF_INPUT
                    }
                    if (openedMore) continue
                }
                return C.RESULT_END_OF_INPUT
            }

            if (readCount > 0) {
                currentPosition += readCount
                chunkBytesRead += readCount
                if (chunkBytesRemaining > 0L) {
                    chunkBytesRemaining = (chunkBytesRemaining - readCount).coerceAtLeast(0L)
                }
                bytesTransferred(readCount)
                // If YouTube CDN throttles an open chunk (< 30 KB/s after > 7s), cleanly close & reopen
                // the next Range request once without aborting slow initial high-offset seeks.
                val elapsedMs = (System.nanoTime() - chunkOpenedNanoTime) / 1_000_000L
                if (!reopenedForCurrentChunk &&
                    chunkBytesRemaining > 64 * 1024L &&
                    elapsedMs >= 7_000L &&
                    chunkBytesRead >= 64 * 1024L
                ) {
                    val bytesPerSec = (chunkBytesRead * 1000L) / elapsedMs.coerceAtLeast(1L)
                    if (bytesPerSec < 30_000L) {
                        reopenedForCurrentChunk = true
                        closeUpstreamQuietly()
                    }
                }
                return readCount
            }
        }
    }

    private fun openNextChunk(initial: Boolean): Boolean {
        val base = rootSpec ?: return false
        val limitEnd = when {
            requestEndOffset != C.LENGTH_UNSET.toLong() && knownTotalLength > 0L ->
                minOf(requestEndOffset, knownTotalLength)
            requestEndOffset != C.LENGTH_UNSET.toLong() -> requestEndOffset
            knownTotalLength > 0L -> knownTotalLength
            else -> C.LENGTH_UNSET.toLong()
        }
        if (limitEnd != C.LENGTH_UNSET.toLong() && currentPosition >= limitEnd) {
            return false
        }

        val reqLen = if (limitEnd != C.LENGTH_UNSET.toLong()) {
            minOf(chunkSizeBytes, limitEnd - currentPosition)
        } else {
            chunkSizeBytes
        }
        if (reqLen <= 0L) return false

        val chunkSpec = base.buildUpon()
            .setPosition(currentPosition)
            .setLength(reqLen)
            .build()

        var attempt = 0
        var lastErr: IOException? = null
        val maxAttempts = if (initial) 3 else 4
        while (attempt < maxAttempts) {
            try {
                val openedLen = upstream.open(chunkSpec)
                upstreamOpened = true
                chunkOpenedNanoTime = System.nanoTime()
                chunkBytesRead = 0L
                reopenedForCurrentChunk = false
                activeUri = upstream.uri ?: base.uri

                parseTotalLengthFromResponseHeaders()?.let { total ->
                    if (total > 0L) knownTotalLength = total
                }

                val hasContentRange = upstream.responseHeaders.keys.any {
                    it.equals("Content-Range", ignoreCase = true)
                }
                chunkBytesRemaining = when {
                    openedLen != C.LENGTH_UNSET.toLong() -> openedLen
                    hasContentRange || knownTotalLength > 0L -> reqLen
                    else -> C.LENGTH_UNSET.toLong()
                }
                return true
            } catch (e: HttpDataSource.InvalidResponseCodeException) {
                closeUpstreamQuietly()
                if (e.responseCode == 416) {
                    throw EndOfStreamRangeException()
                }
                if (isFatalHttpCode(e.responseCode)) {
                    throw e
                }
                lastErr = e
            } catch (io: IOException) {
                closeUpstreamQuietly()
                if (io is InterruptedIOException) throw io
                lastErr = io
            }
            attempt++
            if (attempt < maxAttempts) {
                try {
                    Thread.sleep(
                        when (attempt) {
                            1 -> 140L
                            2 -> 320L
                            else -> 650L
                        }
                    )
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw InterruptedIOException("Interrupted while retrying YouTube chunk")
                }
            }
        }
        throw lastErr ?: IOException("Failed to open YouTube chunk at $currentPosition")
    }

    private fun reopenAtCurrentOffset(): Boolean {
        closeUpstreamQuietly()
        return try {
            Thread.sleep(120L)
            openNextChunk(initial = false)
        } catch (e: EndOfStreamRangeException) {
            false
        } catch (e: IOException) {
            Log.w(TAG, "Chunk reopen failed at $currentPosition: ${e.message}")
            false
        }
    }

    private fun parseTotalLengthFromResponseHeaders(): Long? {
        val headers = upstream.responseHeaders
        val contentRangeVal = headers.entries.firstOrNull {
            it.key.equals("Content-Range", ignoreCase = true)
        }?.value?.firstOrNull()?.trim().orEmpty()
        if (contentRangeVal.isNotBlank()) {
            val slashTotal = contentRangeVal.substringAfter('/', "").trim().toLongOrNull()
            if (slashTotal != null && slashTotal > 0L) return slashTotal
        }
        return null
    }

    private fun isFatalHttpStatus(io: IOException): Boolean {
        val httpErr = io as? HttpDataSource.InvalidResponseCodeException ?: return false
        return isFatalHttpCode(httpErr.responseCode)
    }

    private fun isFatalHttpCode(code: Int): Boolean {
        return code == 400 || code == 401 || code == 403 || code == 404 || code == 410 || code == 451
    }

    private fun closeUpstreamQuietly() {
        if (upstreamOpened) {
            upstreamOpened = false
            runCatching { upstream.close() }
        }
    }

    override fun getUri(): Uri? = activeUri ?: upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() {
        closeUpstreamQuietly()
        rootSpec = null
        activeUri = null
        chunkBytesRemaining = 0L
        if (sourceOpened) {
            sourceOpened = false
            transferEnded()
        }
    }

    private class EndOfStreamRangeException : IOException()

    companion object {
        private const val TAG = "YouTubeChunkedRangeDS"
    }
}
