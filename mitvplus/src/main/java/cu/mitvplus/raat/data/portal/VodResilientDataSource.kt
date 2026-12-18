package cu.mitvplus.raat.data.portal

import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import cu.mitvplus.raat.BuildConfig
import cu.mitvplus.raat.data.model.BackupStreamUrl
import java.io.IOException
import java.io.InterruptedIOException
import java.util.Locale

/**
 * Endpoint definition pairing a concrete VOD stream URL with its CDN-specific HTTP headers
 * (such as `Content-Auth`, `Content-License`, `User-Agent`).
 */
data class VodMirrorEndpoint(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val factory: DataSource.Factory? = null
)

/**
 * Resilient HTTP Range chunked [DataSource.Factory] modeled after `XUPER-HYDRA-PORT-WEBOS`'s
 * Range-forwarding proxy and hardened for Starlink Mini handovers + FireTV playback:
 *
 * - Reads progressive VOD files (`.mp4`, `.mkv`, `.ts`) in bounded 3 MB Range bursts on
 *   HTTP/1.1 keep-alive connections so CDN edge nodes never throttle or drop 1–3h long sockets.
 * - Retries transient Starlink packet loss / timeouts / socket resets at the exact byte offset
 *   without throwing errors up to ExoPlayer's `ProgressiveMediaPeriod` (which would otherwise
 *   trigger extractor re-seeks or timeline jumps).
 * - Seamlessly fails over across healthy Magis/CDN mirror endpoints mid-playback using each
 *   mirror's own signed `Content-Auth` headers while keeping the logical stream URI stable
 *   for `SimpleCache`.
 */
@OptIn(UnstableApi::class)
class VodResilientDataSourceFactory(
    private val mirrors: List<VodMirrorEndpoint>,
    private val chunkSizeBytes: Long = DEFAULT_CHUNK_SIZE_BYTES,
    private val endpointFactoryProvider: (VodMirrorEndpoint) -> HttpDataSource.Factory
) : DataSource.Factory {

    override fun createDataSource(): DataSource {
        return VodResilientDataSource(
            mirrors = mirrors,
            chunkSizeBytes = chunkSizeBytes,
            endpointFactoryProvider = endpointFactoryProvider
        )
    }

    companion object {
        const val DEFAULT_CHUNK_SIZE_BYTES = 3L * 1024L * 1024L // 3 MB bursts tuned for Starlink Mini + FireTV
        const val MIN_THROTTLE_WINDOW_MS = 6_000L
        const val MIN_SUSTAINED_BYTES_PER_SEC = 40_000L

        fun buildOrderedMirrors(
            primaryUrl: String,
            primaryHeaders: Map<String, String>,
            backupUrls: List<BackupStreamUrl>,
            isHostDegraded: (String) -> Boolean = { VodMediaCache.isVodCdnHostDegraded(it) }
        ): List<VodMirrorEndpoint> {
            val all = buildList {
                if (primaryUrl.isNotBlank()) {
                    add(VodMirrorEndpoint(url = primaryUrl.trim(), headers = primaryHeaders))
                }
                backupUrls.forEach { b ->
                    val clean = b.url.trim()
                    if (clean.isNotEmpty() && none { it.url == clean }) {
                        add(
                            VodMirrorEndpoint(
                                url = clean,
                                headers = b.headers.ifEmpty { primaryHeaders }
                            )
                        )
                    }
                }
            }
            if (all.size <= 1) return all
            val healthy = all.filterNot { isHostDegraded(it.url) }
            val degraded = all.filter { isHostDegraded(it.url) }
            return healthy + degraded
        }
    }
}

@OptIn(UnstableApi::class)
internal class VodResilientDataSource(
    private val mirrors: List<VodMirrorEndpoint>,
    private val chunkSizeBytes: Long = VodResilientDataSourceFactory.DEFAULT_CHUNK_SIZE_BYTES,
    private val endpointFactoryProvider: (VodMirrorEndpoint) -> HttpDataSource.Factory
) : BaseDataSource(/* isNetwork = */ true) {

    private var rootSpec: DataSpec? = null
    private var rootUri: Uri? = null
    private var currentMirrorIdx: Int = 0
    private var activeUpstream: HttpDataSource? = null
    private var upstreamOpened: Boolean = false
    private var sourceOpened: Boolean = false
    private var chunkingEnabled: Boolean = false
    private var unrangeableFullStream: Boolean = false

    private var currentPosition: Long = 0L
    private var knownTotalLength: Long = C.LENGTH_UNSET.toLong()
    private var requestEndOffset: Long = C.LENGTH_UNSET.toLong()
    private var chunkBytesRemaining: Long = 0L
    private var chunkOpenedNanoTime: Long = 0L
    private var chunkBytesRead: Long = 0L
    private var slowChunkRotatedOnce: Boolean = false

    private val cachedSourcesByUrl = HashMap<String, HttpDataSource>()
    private val maskedSniHosts = HashSet<String>()
    private val flippedProtocolHosts = HashSet<String>()
    private val clearedDnsHosts = HashSet<String>()
    private val hostSchemeOverrides = HashMap<String, String>()

    private fun buildEffectiveMirrorUri(rawUrl: String): Uri {
        val orig = Uri.parse(rawUrl)
        val host = orig.host?.trim()?.lowercase(Locale.US).orEmpty()
        val targetScheme = hostSchemeOverrides[host]?.lowercase(Locale.US)
            ?.takeIf { it == "http" || it == "https" }
            ?: return orig
        val curScheme = orig.scheme?.lowercase(Locale.US).orEmpty()
        if (curScheme == targetScheme) return orig
        val port = orig.port
        val builder = orig.buildUpon().scheme(targetScheme)
        if ((targetScheme == "https" && port == 80) || (targetScheme == "http" && port == 443)) {
            if (host.isNotBlank()) builder.encodedAuthority(orig.host)
        }
        return builder.build()
    }

    private fun getOrCreateUpstreamForMirror(mirrorIdx: Int, maskSni: Boolean = false): HttpDataSource {
        val mirror = mirrors[mirrorIdx]
        val cacheKey = if (maskSni) "${mirror.url}#sni" else mirror.url
        return cachedSourcesByUrl.getOrPut(cacheKey) {
            if (maskSni) {
                val ua = mirror.headers.entries
                    .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
                    ?: if (BuildConfig.IS_MOBILE) "MiTVPlus-Movil/${BuildConfig.VERSION_NAME}" else "MiTVPlus-TV/${BuildConfig.VERSION_NAME}"
                OkHttpDataSource.Factory(DnsXResolver.playerVodStreamOkHttpClient(maskCacheFlySni = true))
                    .setUserAgent(ua)
                    .apply {
                        if (mirror.headers.isNotEmpty()) {
                            setDefaultRequestProperties(mirror.headers)
                        }
                    }
                    .createDataSource()
            } else {
                (mirror.factory as? HttpDataSource.Factory ?: endpointFactoryProvider(mirror)).createDataSource()
            }
        }
    }

    override fun open(dataSpec: DataSpec): Long {
        rootSpec = dataSpec
        rootUri = dataSpec.uri
        currentPosition = dataSpec.position.coerceAtLeast(0L)
        knownTotalLength = C.LENGTH_UNSET.toLong()
        unrangeableFullStream = false
        slowChunkRotatedOnce = false
        currentMirrorIdx = pickInitialHealthyMirrorIndex()
        requestEndOffset = if (dataSpec.length != C.LENGTH_UNSET.toLong() && dataSpec.length > 0L) {
            currentPosition + dataSpec.length
        } else {
            C.LENGTH_UNSET.toLong()
        }

        val scheme = dataSpec.uri.scheme?.lowercase(Locale.US).orEmpty()
        val isHttp = scheme == "http" || scheme == "https"
        val isGet = dataSpec.httpMethod == DataSpec.HTTP_METHOD_GET
        val shouldChunk = isHttp &&
            isGet &&
            mirrors.isNotEmpty() &&
            (dataSpec.length == C.LENGTH_UNSET.toLong() || dataSpec.length > chunkSizeBytes)

        chunkingEnabled = shouldChunk
        if (!shouldChunk) {
            return openNonChunkedWithFailover(dataSpec)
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

    private fun openNonChunkedWithFailover(dataSpec: DataSpec, notifyTransfer: Boolean = true): Long {
        if (notifyTransfer) transferInitializing(dataSpec)
        val mirrorCount = mirrors.size.coerceAtLeast(1)
        val totalAttempts = maxOf(4, mirrorCount * 3)
        var lastErr: IOException? = null
        var idx = currentMirrorIdx.coerceIn(0, (mirrors.size - 1).coerceAtLeast(0))

        for (step in 0 until totalAttempts) {
            checkInterrupted()
            currentMirrorIdx = idx
            val mirror = mirrors.getOrNull(idx)
            val targetUri = if (mirror != null && mirror.url.isNotBlank()) {
                buildEffectiveMirrorUri(mirror.url)
            } else {
                buildEffectiveMirrorUri(dataSpec.uri.toString())
            }
            val host = targetUri.host?.trim()?.lowercase(Locale.US).orEmpty()
            val scheme = targetUri.scheme?.lowercase(Locale.US).orEmpty()
            val useMaskedSni = host.isNotEmpty() && maskedSniHosts.contains(host)
            val upstream = if (mirrors.isNotEmpty()) {
                getOrCreateUpstreamForMirror(idx, maskSni = useMaskedSni)
            } else {
                if (useMaskedSni) {
                    OkHttpDataSource.Factory(DnsXResolver.playerVodStreamOkHttpClient(maskCacheFlySni = true))
                        .createDataSource()
                } else {
                    endpointFactoryProvider(VodMirrorEndpoint(targetUri.toString())).createDataSource()
                }
            }
            activeUpstream = upstream
            val mirrorSpec = dataSpec.buildUpon()
                .setUri(targetUri)
                .let { b ->
                    if (mirror != null && mirror.headers.isNotEmpty()) b.setHttpRequestHeaders(mirror.headers) else b
                }
                .build()
            try {
                val len = upstream.open(mirrorSpec)
                upstreamOpened = true
                if (notifyTransfer) {
                    sourceOpened = true
                    transferStarted(dataSpec)
                }
                return len
            } catch (io: IOException) {
                closeUpstreamQuietly()
                if (Thread.currentThread().isInterrupted) throw io
                lastErr = io
                val httpCode = (io as? HttpDataSource.InvalidResponseCodeException)?.responseCode
                if (httpCode == 416) throw io

                val rescuedOnSameHost = when {
                    host.isNotEmpty() &&
                        !maskedSniHosts.contains(host) &&
                        DnsXResolver.isCacheFlyHost(host) &&
                        (httpCode == null || httpCode == 403 || httpCode == 451) -> {
                        maskedSniHosts.add(host)
                        hostSchemeOverrides[host] = "https"
                        true
                    }
                    host.isNotEmpty() &&
                        !flippedProtocolHosts.contains(host) &&
                        (scheme == "http" || scheme == "https") &&
                        (httpCode == null || httpCode == 403 || httpCode == 451) -> {
                        flippedProtocolHosts.add(host)
                        hostSchemeOverrides[host] = if (scheme == "https") "http" else "https"
                        true
                    }
                    host.isNotEmpty() && httpCode == null && !clearedDnsHosts.contains(host) -> {
                        clearedDnsHosts.add(host)
                        clearDnsForUrl(targetUri.toString())
                        true
                    }
                    else -> false
                }
                if (!rescuedOnSameHost) {
                    mirror?.url?.let { failingUrl ->
                        if (shouldDemoteHostOnError(io)) {
                            VodMediaCache.markVodCdnHostDegraded(failingUrl)
                        }
                        clearDnsForUrl(failingUrl)
                    }
                    if (mirrors.size > 1) {
                        idx = (idx + 1) % mirrors.size
                    }
                }
            }
        }
        throw lastErr ?: IOException("Failed to open VOD resource: ${dataSpec.uri}")
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (!chunkingEnabled || unrangeableFullStream) {
            return readNonChunkedOrFullStream(buffer, offset, length)
        }

        while (true) {
            checkInterrupted()
            if (requestEndOffset != C.LENGTH_UNSET.toLong() && currentPosition >= requestEndOffset) {
                return C.RESULT_END_OF_INPUT
            }
            if (knownTotalLength > 0L && currentPosition >= knownTotalLength) {
                return C.RESULT_END_OF_INPUT
            }

            if (!upstreamOpened || chunkBytesRemaining == 0L) {
                closeUpstreamQuietly()
                val openedAny = try {
                    openNextChunk(initial = false)
                } catch (_: EndOfStreamRangeException) {
                    return C.RESULT_END_OF_INPUT
                }
                if (!openedAny) {
                    return C.RESULT_END_OF_INPUT
                }
                if (unrangeableFullStream) {
                    return readNonChunkedOrFullStream(buffer, offset, length)
                }
            }

            val upstream = activeUpstream ?: return C.RESULT_END_OF_INPUT
            val maxToRead = if (chunkBytesRemaining > 0L) {
                minOf(length.toLong(), chunkBytesRemaining).toInt()
            } else {
                length
            }

            val readCount = try {
                upstream.read(buffer, offset, maxToRead)
            } catch (io: IOException) {
                if (Thread.currentThread().isInterrupted) throw io
                closeUpstreamQuietly()
                mirrors.getOrNull(currentMirrorIdx)?.url?.let { failingUrl ->
                    if (shouldDemoteHostOnError(io)) {
                        VodMediaCache.markVodCdnHostDegraded(failingUrl)
                    }
                    clearDnsForUrl(failingUrl)
                }
                if (reopenAtCurrentOffset(preferNextMirror = mirrors.size > 1)) {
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

                val elapsedMs = (System.nanoTime() - chunkOpenedNanoTime) / 1_000_000L
                if (!slowChunkRotatedOnce &&
                    chunkBytesRemaining > 128 * 1024L &&
                    elapsedMs >= VodResilientDataSourceFactory.MIN_THROTTLE_WINDOW_MS &&
                    chunkBytesRead >= 64 * 1024L
                ) {
                    val bytesPerSec = (chunkBytesRead * 1000L) / elapsedMs.coerceAtLeast(1L)
                    if (bytesPerSec < VodResilientDataSourceFactory.MIN_SUSTAINED_BYTES_PER_SEC) {
                        slowChunkRotatedOnce = true
                        mirrors.getOrNull(currentMirrorIdx)?.url?.let { slowUrl ->
                            VodMediaCache.markVodCdnHostDegraded(slowUrl)
                            clearDnsForUrl(slowUrl)
                        }
                        if (mirrors.size > 1) {
                            currentMirrorIdx = (currentMirrorIdx + 1) % mirrors.size
                        }
                        closeUpstreamQuietly()
                    }
                }
                return readCount
            }
        }
    }

    private fun readNonChunkedOrFullStream(buffer: ByteArray, offset: Int, length: Int): Int {
        var attemptsLeft = if (!unrangeableFullStream && mirrors.isNotEmpty()) maxOf(2, mirrors.size) else 0
        while (true) {
            checkInterrupted()
            val upstream = activeUpstream ?: return C.RESULT_END_OF_INPUT
            try {
                val r = upstream.read(buffer, offset, length)
                if (r > 0) {
                    currentPosition += r
                    bytesTransferred(r)
                }
                return r
            } catch (io: IOException) {
                if (Thread.currentThread().isInterrupted || attemptsLeft <= 0) throw io
                attemptsLeft -= 1
                closeUpstreamQuietly()
                mirrors.getOrNull(currentMirrorIdx)?.url?.let { failingUrl ->
                    if (shouldDemoteHostOnError(io)) {
                        VodMediaCache.markVodCdnHostDegraded(failingUrl)
                    }
                    clearDnsForUrl(failingUrl)
                }
                if (mirrors.size > 1) {
                    currentMirrorIdx = (currentMirrorIdx + 1) % mirrors.size
                }
                val base = rootSpec ?: throw io
                val remaining = if (requestEndOffset != C.LENGTH_UNSET.toLong()) {
                    (requestEndOffset - currentPosition).coerceAtLeast(1L)
                } else {
                    C.LENGTH_UNSET.toLong()
                }
                val resumeSpec = base.buildUpon()
                    .setPosition(currentPosition)
                    .setLength(remaining)
                    .build()
                openNonChunkedWithFailover(resumeSpec, notifyTransfer = false)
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

        val mirrorCount = mirrors.size.coerceAtLeast(1)
        val maxAttempts = if (initial) maxOf(4, mirrorCount * 2) else maxOf(6, mirrorCount * 3)
        var lastErr: IOException? = null
        var attempt = 0
        var retriedSameHost = false

        while (attempt < maxAttempts) {
            checkInterrupted()
            val mirrorIdx = currentMirrorIdx.coerceIn(0, mirrorCount - 1)
            val mirror = mirrors[mirrorIdx]
            val effectiveUri = buildEffectiveMirrorUri(mirror.url)
            val host = effectiveUri.host?.trim()?.lowercase(Locale.US).orEmpty()
            val scheme = effectiveUri.scheme?.lowercase(Locale.US).orEmpty()
            val useMaskedSni = host.isNotEmpty() && maskedSniHosts.contains(host)
            val upstream = getOrCreateUpstreamForMirror(mirrorIdx, maskSni = useMaskedSni)
            activeUpstream = upstream
            val chunkSpec = base.buildUpon()
                .setUri(effectiveUri)
                .setPosition(currentPosition)
                .setLength(reqLen)
                .let { b ->
                    if (mirror.headers.isNotEmpty()) b.setHttpRequestHeaders(mirror.headers) else b
                }
                .build()

            try {
                val openedLen = upstream.open(chunkSpec)
                upstreamOpened = true
                chunkOpenedNanoTime = System.nanoTime()
                chunkBytesRead = 0L
                slowChunkRotatedOnce = false

                val headers = upstream.responseHeaders
                val rangeTotal = parseTotalLengthFromHeaders(headers)
                if (rangeTotal != null && rangeTotal > 0L) {
                    knownTotalLength = rangeTotal
                }
                val hasContentRange = headers.keys.any { it.equals("Content-Range", ignoreCase = true) }

                if (!hasContentRange && currentPosition == 0L) {
                    unrangeableFullStream = true
                    chunkingEnabled = false
                    if (openedLen > 0L) {
                        knownTotalLength = openedLen
                    }
                    chunkBytesRemaining = openedLen
                    return true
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
                    if (knownTotalLength > 0L && currentPosition >= knownTotalLength) {
                        throw EndOfStreamRangeException()
                    }
                    if (mirrorCount > 1 && attempt + 1 < mirrorCount) {
                        VodMediaCache.markVodCdnHostDegraded(mirror.url)
                        currentMirrorIdx = (currentMirrorIdx + 1) % mirrorCount
                        retriedSameHost = false
                        attempt++
                        continue
                    }
                    throw EndOfStreamRangeException()
                }
                lastErr = e
                if ((e.responseCode == 403 || e.responseCode == 451) &&
                    host.isNotEmpty() &&
                    !maskedSniHosts.contains(host) &&
                    DnsXResolver.isCacheFlyHost(host)
                ) {
                    Log.w(TAG, "VOD CacheFly host $host returned ${e.responseCode}, retrying with masked SNI")
                    maskedSniHosts.add(host)
                    hostSchemeOverrides[host] = "https"
                    attempt++
                    continue
                }
                if ((e.responseCode == 403 || e.responseCode == 451) &&
                    host.isNotEmpty() &&
                    !flippedProtocolHosts.contains(host) &&
                    (scheme == "http" || scheme == "https")
                ) {
                    flippedProtocolHosts.add(host)
                    hostSchemeOverrides[host] = if (scheme == "https") "http" else "https"
                    attempt++
                    continue
                }
                VodMediaCache.markVodCdnHostDegraded(mirror.url)
                clearDnsForUrl(mirror.url)
                if (mirrorCount > 1) {
                    currentMirrorIdx = (currentMirrorIdx + 1) % mirrorCount
                    retriedSameHost = false
                } else if (isFatalHttpCode(e.responseCode)) {
                    throw e
                }
            } catch (io: IOException) {
                closeUpstreamQuietly()
                if (Thread.currentThread().isInterrupted) throw io
                lastErr = io
                if (host.isNotEmpty() && !maskedSniHosts.contains(host) && DnsXResolver.isCacheFlyHost(host)) {
                    Log.w(TAG, "VOD CacheFly host $host failed (${io.message}), retrying with masked SNI")
                    maskedSniHosts.add(host)
                    hostSchemeOverrides[host] = "https"
                } else if (host.isNotEmpty() && !flippedProtocolHosts.contains(host) && (scheme == "http" || scheme == "https")) {
                    flippedProtocolHosts.add(host)
                    hostSchemeOverrides[host] = if (scheme == "https") "http" else "https"
                } else if (host.isNotEmpty() && !clearedDnsHosts.contains(host)) {
                    clearedDnsHosts.add(host)
                    clearDnsForUrl(effectiveUri.toString())
                } else if (!retriedSameHost) {
                    retriedSameHost = true
                } else if (mirrorCount > 1) {
                    VodMediaCache.markVodCdnHostDegraded(mirror.url)
                    currentMirrorIdx = (currentMirrorIdx + 1) % mirrorCount
                    retriedSameHost = false
                }
            }

            attempt++
            if (attempt < maxAttempts) {
                val backoffMs = when {
                    mirrorCount > 1 && !retriedSameHost -> 80L
                    attempt == 1 -> 150L
                    attempt == 2 -> 350L
                    else -> 650L
                }
                try {
                    Thread.sleep(backoffMs)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw InterruptedIOException("Interrupted while recovering VOD chunk")
                }
            }
        }
        throw lastErr ?: IOException("Failed to open VOD chunk at $currentPosition")
    }

    private fun reopenAtCurrentOffset(preferNextMirror: Boolean): Boolean {
        closeUpstreamQuietly()
        if (preferNextMirror && mirrors.size > 1) {
            currentMirrorIdx = (currentMirrorIdx + 1) % mirrors.size
        }
        return try {
            Thread.sleep(if (preferNextMirror) 80L else 140L)
            openNextChunk(initial = false)
        } catch (_: EndOfStreamRangeException) {
            false
        } catch (io: IOException) {
            if (Thread.currentThread().isInterrupted) throw io
            Log.w(TAG, "VOD chunk reopen failed at $currentPosition: ${io.message}")
            false
        }
    }

    private fun pickInitialHealthyMirrorIndex(): Int {
        if (mirrors.isEmpty()) return 0
        val idx = mirrors.indexOfFirst { !VodMediaCache.isVodCdnHostDegraded(it.url) }
        return if (idx >= 0) idx else 0
    }

    private fun parseTotalLengthFromHeaders(headers: Map<String, List<String>>): Long? {
        val contentRangeVal = headers.entries.firstOrNull {
            it.key.equals("Content-Range", ignoreCase = true)
        }?.value?.firstOrNull()?.trim().orEmpty()
        if (contentRangeVal.isNotBlank()) {
            val slashTotal = contentRangeVal.substringAfter('/', "").trim().toLongOrNull()
            if (slashTotal != null && slashTotal > 0L) return slashTotal
        }
        return null
    }

    private fun shouldDemoteHostOnError(io: IOException): Boolean {
        val http = io as? HttpDataSource.InvalidResponseCodeException ?: return true
        return http.responseCode == 403 ||
            http.responseCode == 404 ||
            http.responseCode == 410 ||
            http.responseCode == 429 ||
            http.responseCode == 451 ||
            http.responseCode >= 500
    }

    private fun isFatalHttpCode(code: Int): Boolean {
        return code == 400 || code == 401 || code == 403 || code == 404 || code == 410 || code == 451
    }

    private fun clearDnsForUrl(url: String) {
        val host = runCatching { Uri.parse(url).host }.getOrNull()
        if (!host.isNullOrBlank()) {
            DnsXResolver.clearCache(host)
        }
    }

    private fun checkInterrupted() {
        if (Thread.currentThread().isInterrupted) {
            throw InterruptedIOException("VOD read cancelled")
        }
    }

    private fun closeUpstreamQuietly() {
        if (upstreamOpened) {
            upstreamOpened = false
            runCatching { activeUpstream?.close() }
        }
    }

    override fun getUri(): Uri? = rootUri ?: activeUpstream?.uri

    override fun getResponseHeaders(): Map<String, List<String>> =
        activeUpstream?.responseHeaders ?: emptyMap()

    override fun close() {
        closeUpstreamQuietly()
        cachedSourcesByUrl.values.forEach { ds ->
            if (ds !== activeUpstream) {
                runCatching { ds.close() }
            }
        }
        cachedSourcesByUrl.clear()
        activeUpstream = null
        rootSpec = null
        rootUri = null
        chunkBytesRemaining = 0L
        if (sourceOpened) {
            sourceOpened = false
            transferEnded()
        }
    }

    private class EndOfStreamRangeException : IOException()

    companion object {
        private const val TAG = "VodResilientDS"
    }
}
