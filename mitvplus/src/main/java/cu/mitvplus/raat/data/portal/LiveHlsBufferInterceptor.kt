package cu.mitvplus.raat.data.portal

import cu.mitvplus.raat.BuildConfig
import kotlinx.coroutines.CompletableJob
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.BufferedSource
import okio.buffer
import okio.source
import java.io.IOException
import java.util.Locale
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Stabilizes Live HLS playback across multi-origin IPTV/CDN edges (Starlink / Magis):
 * 1. Normalizes #EXT-X-MEDIA-SEQUENCE monotonically per segment URI so CDN replica offsets
 *    (-43 / +47 jumps) never freeze video or loop audio at 10-20 seconds.
 * 2. Injects a safe #EXT-X-START offset when missing on sliding live windows so playback starts
 *    inside a pre-buffered cushion instead of starving at the live edge.
 * 3. Maintains an in-memory 28 MB segment ring buffer + background prefetcher so the next live TS
 *    segments are already cached in RAM before ExoPlayer requests them.
 */
object LiveHlsBufferInterceptor : Interceptor {

    private val MAX_CACHE_BYTES: Int
        get() = if (BuildConfig.IS_MOBILE) 44 * 1024 * 1024 else 28 * 1024 * 1024
    private val MAX_SINGLE_SEGMENT_BYTES: Int
        get() = 12 * 1024 * 1024
    private const val CACHE_TTL_MS = 90_000L

    private data class CachedSegment(
        val bytes: ByteArray,
        val mediaType: MediaType?,
        val cachedAtMs: Long
    )

    private class PlaylistSeqState {
        val lock = Any()
        val seqBySegmentKey = LinkedHashMap<String, Long>()
        var nextSeq: Long = 0L
        var lastFirstSeq: Long = -1L
        var initialized: Boolean = false
    }

    private val cacheLock = Any()
    private val segmentCacheMap = LinkedHashMap<String, CachedSegment>(24, 0.75f, true)
    private var currentCacheBytes: Int = 0

    private fun getCachedSegment(key: String): CachedSegment? = synchronized(cacheLock) {
        segmentCacheMap[key]
    }

    private fun putCachedSegment(key: String, value: CachedSegment) = synchronized(cacheLock) {
        val removedOld = segmentCacheMap.remove(key)
        if (removedOld != null) {
            currentCacheBytes = (currentCacheBytes - removedOld.bytes.size).coerceAtLeast(0)
        }
        segmentCacheMap[key] = value
        currentCacheBytes += value.bytes.size
        val cap = MAX_CACHE_BYTES
        while (currentCacheBytes > cap && segmentCacheMap.size > 1) {
            val eldest = segmentCacheMap.entries.iterator().next()
            currentCacheBytes = (currentCacheBytes - eldest.value.bytes.size).coerceAtLeast(0)
            segmentCacheMap.remove(eldest.key)
        }
    }

    private val seqStates = ConcurrentHashMap<String, PlaylistSeqState>()
    private val knownHlsSegmentUrls = java.util.Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    private val inFlightPrefetches = ConcurrentHashMap<String, CompletableFuture<CachedSegment?>>()
    private val prefetchSemaphore = Semaphore(1)
    private val scopeLock = Any()
    @Volatile
    private var prefetchParentJob: CompletableJob = SupervisorJob()
    @Volatile
    private var prefetchScope: CoroutineScope = CoroutineScope(prefetchParentJob + Dispatchers.IO)
    private val sessionGeneration = AtomicLong(0L)

    @Volatile
    private var rawClientProvider: (() -> OkHttpClient)? = null

    fun registerRawClientProvider(provider: () -> OkHttpClient) {
        rawClientProvider = provider
    }

    fun resetSession(cancelConnections: Boolean = true) {
        if (cancelConnections) {
            sessionGeneration.incrementAndGet()
        }
        synchronized(scopeLock) {
            prefetchParentJob.cancel()
            val nextJob = SupervisorJob()
            prefetchParentJob = nextJob
            prefetchScope = CoroutineScope(nextJob + Dispatchers.IO)
        }
        if (cancelConnections) {
            seqStates.clear()
            knownHlsSegmentUrls.clear()
        }
        synchronized(cacheLock) {
            segmentCacheMap.clear()
            currentCacheBytes = 0
        }
        val keys = inFlightPrefetches.keys.toList()
        keys.forEach { k ->
            inFlightPrefetches.remove(k)?.complete(null)
        }
        if (cancelConnections) {
            DnsXResolver.cancelPlayerStreamCalls()
        }
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!request.method.equals("GET", ignoreCase = true)) {
            return chain.proceed(request)
        }

        val urlStr = request.url.toString()
        val lowerPath = request.url.encodedPath.lowercase(Locale.US)
        val gen = sessionGeneration.get()

        if (isLiveSegmentRequest(lowerPath, request)) {
            val cacheKey = urlStr
            val cached = getCachedSegment(cacheKey)
            if (cached != null && System.currentTimeMillis() - cached.cachedAtMs < CACHE_TTL_MS) {
                return buildCachedResponse(request, cached)
            }

            // Only consume an in-flight prefetch if it already finished; never block ExoPlayer
            // waiting seconds on a background prefetch or buffer entire 1080p segments into RAM.
            val existingFuture = inFlightPrefetches[cacheKey]
            if (existingFuture != null && existingFuture.isDone) {
                val prefetched = runCatching { existingFuture.getNow(null) }.getOrNull()
                if (prefetched != null) {
                    return buildCachedResponse(request, prefetched)
                }
            }

            val response = chain.proceed(request)
            if (sessionGeneration.get() != gen) {
                response.close()
                throw IOException("Playback session cancelled")
            }
            return response
        }

        if (sessionGeneration.get() != gen) {
            throw IOException("Playback session cancelled")
        }
        val response = chain.proceed(request)
        if (sessionGeneration.get() != gen) {
            response.close()
            throw IOException("Playback session cancelled")
        }
        if (!response.isSuccessful) return response

        val contentType = response.header("Content-Type")?.lowercase(Locale.US).orEmpty()
        val isM3u8 = lowerPath.endsWith(".m3u8") ||
            contentType.contains("mpegurl") ||
            urlStr.contains(".m3u8", ignoreCase = true)
        if (!isM3u8) {
            return response
        }

        val rawText = response.body?.string() ?: return response
        val streamKey = "${request.url.host}${request.url.encodedPath}"
        val processed = normalizeLiveManifest(
            rawManifest = rawText,
            streamKey = streamKey,
            baseUrl = request.url
        )

        if (sessionGeneration.get() == gen && processed.prefetchTargets.isNotEmpty()) {
            schedulePrefetch(processed.prefetchTargets, request.headers)
        }

        val mediaType = response.body?.contentType()
            ?: "application/vnd.apple.mpegurl".toMediaTypeOrNull()
        val outBytes = processed.manifestText.toByteArray(Charsets.UTF_8)
        return response.newBuilder()
            .removeHeader("Content-Length")
            .header("Content-Length", outBytes.size.toString())
            .body(outBytes.toResponseBody(mediaType))
            .build()
    }

    data class ProcessedManifest(
        val manifestText: String,
        val prefetchTargets: List<String>
    )

    fun normalizeLiveManifest(
        rawManifest: String,
        streamKey: String,
        baseUrl: HttpUrl?
    ): ProcessedManifest {
        val cleaned = rawManifest.removePrefix("\uFEFF")
        val lines = cleaned.split(Regex("""\r?\n""")).toMutableList()

        var isFinite = false
        var isMaster = false
        var targetDuration = 5.0
        var hasStartTag = false
        var existingStartOffsetSec: Double? = null
        var headerInsertIdx = 0
        var mediaSequenceIdx = -1
        var originalMediaSequence = 0L

        val rawSegIndices = mutableListOf<Int>()
        val rawSegDurations = mutableListOf<Double>()
        var lastExtinfDuration = 0.0
        val keyUrls = mutableListOf<String>()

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
                        targetDuration = line.substringAfter(':').trim().toDoubleOrNull() ?: 5.0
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
                        val offsetMatch = Regex("""TIME-OFFSET=(-?\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE).find(line)
                        existingStartOffsetSec = offsetMatch?.groupValues?.getOrNull(1)?.toDoubleOrNull()
                    }
                    line.startsWith("#EXTINF:", ignoreCase = true) -> {
                        lastExtinfDuration = line.substringAfter(':')
                            .substringBefore(',')
                            .trim()
                            .toDoubleOrNull() ?: targetDuration
                    }
                    line.startsWith("#EXT-X-KEY:", ignoreCase = true) && baseUrl != null -> {
                        val uriMatch = Regex("""URI=("|')([^"']+)\1""").find(line)
                        val rawKeyUri = uriMatch?.groupValues?.getOrNull(2).orEmpty()
                        if (rawKeyUri.isNotBlank() && !rawKeyUri.startsWith("data:", ignoreCase = true)) {
                            baseUrl.resolve(rawKeyUri)?.toString()?.let { keyUrls += it }
                        }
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

        // 1. Monotonic #EXT-X-MEDIA-SEQUENCE normalization per segment URI
        // Keep segment-identifying query parameters (e.g. ?seq=123, ?id=456) while ignoring
        // volatile auth/signature params so query-keyed IPTV streams advance monotonically.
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
                    // preserve existing sequence mappings and hold lastFirstSeq without skipping.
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
            if (headerInsertIdx >= insertPos - 1) headerInsertIdx = insertPos
        }

        // 2. Inject safe #EXT-X-START offset on sliding windows >= 4 segments when absent
        var effectiveStartOffsetSec: Double? = existingStartOffsetSec
        if (!hasStartTag && rawSegIndices.size >= 4) {
            val totalWindowSec = rawSegDurations.sum().coerceAtLeast(targetDuration * rawSegIndices.size)
            val safeOffset = (totalWindowSec * 0.35)
                .coerceIn(3.5, (totalWindowSec - targetDuration).coerceAtLeast(3.5))
                .coerceAtMost(9.0)
            effectiveStartOffsetSec = -safeOffset
            val startLine = String.format(Locale.US, "#EXT-X-START:TIME-OFFSET=-%.1f,PRECISE=NO", safeOffset)
            val insertAt = (headerInsertIdx + 1).coerceIn(0, lines.size)
            lines.add(insertAt, startLine)
        }

        // 3. Collect encryption keys, playback-entry (#EXT-X-START) cushion segments, and live-edge tail segments
        val prefetchUrls = mutableListOf<String>()
        if (baseUrl != null) {
            for (kUrl in keyUrls) {
                knownHlsSegmentUrls.add(kUrl)
                prefetchUrls += kUrl
            }
            for (idx in rawSegIndices) {
                val segLine = lines[idx].trim()
                if (segLine.isNotEmpty() && !segLine.startsWith("#")) {
                    baseUrl.resolve(segLine)?.toString()?.let { resolved ->
                        knownHlsSegmentUrls.add(resolved)
                    }
                }
            }
            if (knownHlsSegmentUrls.size > 600) {
                val trimIt = knownHlsSegmentUrls.iterator()
                repeat(200) {
                    if (trimIt.hasNext()) {
                        trimIt.next()
                        trimIt.remove()
                    }
                }
            }
            val startSegPos = effectiveStartOffsetSec?.let { offsetSec ->
                if (offsetSec < 0.0) {
                    val backFromEndSec = -offsetSec
                    var acc = 0.0
                    var found = (rawSegIndices.size - 1).coerceAtLeast(0)
                    for (pos in rawSegDurations.indices.reversed()) {
                        acc += rawSegDurations[pos].coerceAtLeast(0.5)
                        found = pos
                        if (acc >= backFromEndSec) break
                    }
                    found
                } else {
                    var acc = 0.0
                    var found = 0
                    for (pos in rawSegDurations.indices) {
                        acc += rawSegDurations[pos].coerceAtLeast(0.5)
                        found = pos
                        if (acc >= offsetSec) break
                    }
                    found
                }
            }
            if (startSegPos != null) {
                for (pos in startSegPos..(startSegPos + 1).coerceAtMost(rawSegIndices.lastIndex)) {
                    val segLine = lines[rawSegIndices[pos]].trim()
                    if (segLine.isNotEmpty() && !segLine.startsWith("#")) {
                        baseUrl.resolve(segLine)?.toString()?.let { prefetchUrls += it }
                    }
                }
            }
            val tailSegIndices = if (rawSegIndices.size >= 3) {
                rawSegIndices.takeLast(3)
            } else {
                rawSegIndices
            }
            for (idx in tailSegIndices.asReversed()) {
                val segLine = lines[idx].trim()
                if (segLine.isNotEmpty() && !segLine.startsWith("#")) {
                    baseUrl.resolve(segLine)?.toString()?.let { prefetchUrls += it }
                }
            }
        }

            // Only prefetch key + 1 upcoming segment when playlist has >= 4 segments so short
            // low-latency IPTV windows don't experience concurrent-connection throttling.
            val prefetchList = if (rawSegIndices.size >= 4) {
                prefetchUrls.distinct().take(2)
            } else {
                prefetchUrls.filter { it.substringBefore('?').lowercase(Locale.US).endsWith(".key") }.distinct()
            }
        return ProcessedManifest(
            manifestText = lines.joinToString("\n"),
            prefetchTargets = prefetchList
        )
    }

    private fun canonicalSegmentKey(uri: String): String {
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

    private fun schedulePrefetch(urls: List<String>, headers: Headers) {
        val client = rawClientProvider?.invoke() ?: return
        val gen = sessionGeneration.get()
        // Prefetch gently: keys + at most 1 upcoming segment serialized via semaphore(1)
        // so background prefetching never competes with ExoPlayer or triggers CDN rate limits.
        val keys = urls.filter { it.substringBefore('?').lowercase(Locale.US).endsWith(".key") }
        val nonKeysAll = urls.filterNot { it.substringBefore('?').lowercase(Locale.US).endsWith(".key") }
        val nonKeys = nonKeysAll.take(1)
        val uncached = (keys + nonKeys).filter { url ->
            val cached = getCachedSegment(url)
            cached == null || System.currentTimeMillis() - cached.cachedAtMs >= CACHE_TTL_MS
        }.take(2)
        if (uncached.isEmpty()) return

        val activeScope = synchronized(scopeLock) { prefetchScope }
        for (targetUrl in uncached) {
            if (inFlightPrefetches.containsKey(targetUrl)) continue
            val future = CompletableFuture<CachedSegment?>()
            if (inFlightPrefetches.putIfAbsent(targetUrl, future) != null) continue

            activeScope.launch {
                try {
                    prefetchSemaphore.withPermit {
                        if (sessionGeneration.get() != gen) {
                            future.complete(null)
                            return@withPermit
                        }
                        val reqBuilder = Request.Builder().url(targetUrl).get()
                        for (i in 0 until headers.size) {
                            val name = headers.name(i)
                            if (!name.equals("Range", ignoreCase = true) &&
                                !name.equals("Accept-Encoding", ignoreCase = true)
                            ) {
                                reqBuilder.header(name, headers.value(i))
                            }
                        }
                        client.newCall(reqBuilder.build()).execute().use { resp ->
                            if (!resp.isSuccessful || sessionGeneration.get() != gen) {
                                future.complete(null)
                                return@use
                            }
                            val maxSeg = MAX_SINGLE_SEGMENT_BYTES
                            val len = resp.body?.contentLength() ?: -1L
                            if (len > maxSeg) {
                                future.complete(null)
                                return@use
                            }
                            val bytes = readBoundedBytes(resp.body, maxSeg, len)
                            if (bytes != null && bytes.isNotEmpty() && bytes.size <= maxSeg && sessionGeneration.get() == gen) {
                                val cached = CachedSegment(bytes, resp.body?.contentType(), System.currentTimeMillis())
                                putCachedSegment(targetUrl, cached)
                                future.complete(cached)
                            } else {
                                future.complete(null)
                            }
                        }
                    }
                } catch (_: Exception) {
                    future.complete(null)
                } finally {
                    inFlightPrefetches.remove(targetUrl, future)
                }
            }
        }
    }

    private sealed interface BoundedReadResult {
        data class Complete(val bytes: ByteArray) : BoundedReadResult
        data class Overflow(val combinedStream: java.io.InputStream) : BoundedReadResult
        data object Failed : BoundedReadResult
    }

    private fun readBoundedBytesPreservingOverflow(
        body: okhttp3.ResponseBody,
        maxBytes: Int,
        expectedLength: Long = -1L
    ): BoundedReadResult {
        return runCatching {
            val input = body.byteStream()
            if (expectedLength in 1L..maxBytes.toLong()) {
                val expected = expectedLength.toInt()
                val exact = ByteArray(expected)
                var offset = 0
                while (offset < expected) {
                    val r = input.read(exact, offset, expected - offset)
                    if (r <= 0) break
                    offset += r
                }
                if (offset == expected && input.read() == -1) {
                    input.close()
                    return@runCatching BoundedReadResult.Complete(exact)
                }
                val out = java.io.ByteArrayOutputStream((offset + 32 * 1024).coerceAtMost(maxBytes))
                out.write(exact, 0, offset)
                val buf = ByteArray(16 * 1024)
                var total = offset
                while (true) {
                    val r = input.read(buf)
                    if (r <= 0) break
                    total += r
                    if (total > maxBytes) {
                        val prefix = out.toByteArray()
                        val tailStream = java.io.SequenceInputStream(
                            java.io.ByteArrayInputStream(buf, 0, r),
                            input
                        )
                        val combined = java.io.SequenceInputStream(
                            java.io.ByteArrayInputStream(prefix),
                            tailStream
                        )
                        return@runCatching BoundedReadResult.Overflow(combined)
                    }
                    out.write(buf, 0, r)
                }
                input.close()
                return@runCatching BoundedReadResult.Complete(out.toByteArray())
            }
            val initialCapacity = if (BuildConfig.IS_MOBILE) 256 * 1024 else 192 * 1024
            val out = java.io.ByteArrayOutputStream(initialCapacity)
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val r = input.read(buf)
                if (r <= 0) break
                total += r
                if (total > maxBytes) {
                    val prefix = out.toByteArray()
                    val tailStream = java.io.SequenceInputStream(
                        java.io.ByteArrayInputStream(buf, 0, r),
                        input
                    )
                    val combined = java.io.SequenceInputStream(
                        java.io.ByteArrayInputStream(prefix),
                        tailStream
                    )
                    return@runCatching BoundedReadResult.Overflow(combined)
                }
                out.write(buf, 0, r)
            }
            input.close()
            BoundedReadResult.Complete(out.toByteArray())
        }.getOrElse { BoundedReadResult.Failed }
    }

    private fun readBoundedBytes(
        body: okhttp3.ResponseBody?,
        maxBytes: Int,
        expectedLength: Long = -1L
    ): ByteArray? {
        body ?: return null
        return runCatching {
            body.byteStream().use { input ->
                if (expectedLength in 1L..maxBytes.toLong()) {
                    val expected = expectedLength.toInt()
                    val exact = ByteArray(expected)
                    var offset = 0
                    while (offset < expected) {
                        val r = input.read(exact, offset, expected - offset)
                        if (r <= 0) break
                        offset += r
                    }
                    if (offset == expected && input.read() == -1) {
                        return@runCatching exact
                    }
                    val out = java.io.ByteArrayOutputStream((offset + 32 * 1024).coerceAtMost(maxBytes))
                    out.write(exact, 0, offset)
                    val buf = ByteArray(16 * 1024)
                    var total = offset
                    while (true) {
                        val r = input.read(buf)
                        if (r <= 0) break
                        total += r
                        if (total > maxBytes) return@runCatching null
                        out.write(buf, 0, r)
                    }
                    return@runCatching out.toByteArray()
                }
                val initialCapacity = if (BuildConfig.IS_MOBILE) 256 * 1024 else 192 * 1024
                val out = java.io.ByteArrayOutputStream(initialCapacity)
                val buf = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val r = input.read(buf)
                    if (r <= 0) break
                    total += r
                    if (total > maxBytes) {
                        return@runCatching null
                    }
                    out.write(buf, 0, r)
                }
                out.toByteArray()
            }
        }.getOrNull()
    }

    private fun buildCachedResponse(request: Request, cached: CachedSegment): Response {
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK (Memory Buffer)")
            .header("Content-Length", cached.bytes.size.toString())
            .body(cached.bytes.toResponseBody(cached.mediaType))
            .build()
    }

    private fun isLiveSegmentRequest(lowerPath: String, request: Request): Boolean {
        if (request.header("Range") != null) return false
        return lowerPath.endsWith(".ts") ||
            lowerPath.endsWith(".m4s") ||
            lowerPath.endsWith(".aac") ||
            lowerPath.endsWith(".key")
    }
}
