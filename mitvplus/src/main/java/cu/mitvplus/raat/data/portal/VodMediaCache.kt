package cu.mitvplus.raat.data.portal

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import cu.mitvplus.raat.BuildConfig
import cu.mitvplus.raat.data.M3uAndCatalogParser
import cu.mitvplus.raat.data.model.ResolvedStream
import cu.mitvplus.raat.data.youtube.YouTubeStrategyHealth
import cu.mitvplus.raat.ui.screens.VodSubtitleSupport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * Provides:
 * 1. Singleton sparse-range [SimpleCache] + [CacheDataSource.Factory] for instant back-seeks,
 *    resume head/moov reads, and resilience against Starlink Mini micro-handovers.
 * 2. Short-TTL resolved stream cache, single-flight in-flight resolve deduplication, and
 *    background pre-warmer that caches head/moov bytes in [SimpleCache] + warms DNS/TLS sockets.
 */
@OptIn(UnstableApi::class)
object VodMediaCache {

    private const val RESOLVED_TTL_MS = 15L * 60_000L
    private const val MAX_RESOLVED_ENTRIES = 64
    private const val PREWARM_RANGE_END_BYTE = 524_287L
    private const val PREWARM_TAIL_BYTES = 262_144L
    private const val CACHE_FRAGMENT_BYTES = 2L * 1024L * 1024L
    private const val FIRETV_MAX_CACHE_BYTES = 220L * 1024L * 1024L
    private const val MOBILE_MAX_CACHE_BYTES = 450L * 1024L * 1024L
    private const val MIN_REQUIRED_FREE_SPACE_BYTES = 96L * 1024L * 1024L

    data class PrewarmCandidate(
        val mediaId: String,
        val episodeId: String?,
        val preferredHeight: Int,
        val preferredAudioLanguage: String,
        val resolveBlock: suspend () -> Result<ResolvedStream>
    )

    private data class CachedResolution(
        val resolvedAtMs: Long,
        val stream: ResolvedStream
    )

    private val resolutionCache = ConcurrentHashMap<String, CachedResolution>()
    private val inFlightVodResolves = ConcurrentHashMap<String, CompletableDeferred<Result<ResolvedStream>>>()
    private val prewarmScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var activePrewarmJob: Job? = null

    @Volatile
    private var activePrewarmKey: String? = null

    @Volatile
    private var activeBatchPrewarmJob: Job? = null

    @Volatile
    private var activeNextEpisodePrewarmJob: Job? = null

    @Volatile
    private var activeLivePrewarmJob: Job? = null

    @Volatile
    private var activeLiveFocusPrewarmJob: Job? = null

    @Volatile
    private var activeLivePrewarmChannelId: String? = null

    @Volatile
    private var simpleCache: SimpleCache? = null

    @Volatile
    private var cacheInitAttempted: Boolean = false

    private val cacheLock = Any()

    private fun baseVodKey(mediaId: String, episodeId: String?): String =
        "${mediaId.trim()}|${episodeId.orEmpty().trim()}"

    private fun resolutionKey(
        mediaId: String,
        episodeId: String?,
        preferredHeight: Int
    ): String = "${baseVodKey(mediaId, episodeId)}|$preferredHeight"

    private fun adaptStreamForPreferredHeight(
        stream: ResolvedStream,
        preferredHeight: Int
    ): ResolvedStream {
        val variants = stream.qualityVariants
        if (variants.size <= 1) return stream
        val chosenIdx = M3uAndCatalogParser.selectBestVariantIndex(variants, preferredHeight)
        val chosen = variants.getOrNull(chosenIdx) ?: return stream
        if (chosen.streamUrl.isBlank()) return stream
        return stream.copy(
            url = chosen.streamUrl,
            headers = chosen.headers.ifEmpty { stream.headers },
            selectedTrackIndex = chosenIdx
        )
    }

    fun getCachedResolvedStream(
        mediaId: String,
        episodeId: String?,
        preferredHeight: Int,
        trackIndex: Int?,
        force: Boolean
    ): ResolvedStream? {
        if (force || trackIndex != null) return null
        val now = System.currentTimeMillis()
        val key = resolutionKey(mediaId, episodeId, preferredHeight)
        resolutionCache[key]?.let { entry ->
            val expiredYt = entry.stream.isYouTube &&
                YouTubeStrategyHealth.isStreamUrlExpiredOrExpiringSoon(entry.stream.url)
            if (now - entry.resolvedAtMs > RESOLVED_TTL_MS || expiredYt) {
                resolutionCache.remove(key)
            } else {
                return entry.stream
            }
        }
        val prefix = "${baseVodKey(mediaId, episodeId)}|"
        val fallbackEntry = resolutionCache.entries.firstOrNull { (k, v) ->
            k.startsWith(prefix) &&
                (now - v.resolvedAtMs <= RESOLVED_TTL_MS) &&
                !(v.stream.isYouTube && YouTubeStrategyHealth.isStreamUrlExpiredOrExpiringSoon(v.stream.url))
        } ?: return null
        return adaptStreamForPreferredHeight(fallbackEntry.value.stream, preferredHeight)
    }

    fun putCachedResolvedStream(
        mediaId: String,
        episodeId: String?,
        preferredHeight: Int,
        trackIndex: Int?,
        stream: ResolvedStream
    ) {
        if (trackIndex != null || stream.url.isBlank()) return
        val now = System.currentTimeMillis()
        val key = resolutionKey(mediaId, episodeId, preferredHeight)
        resolutionCache[key] = CachedResolution(now, stream)
        if (resolutionCache.size > MAX_RESOLVED_ENTRIES) {
            resolutionCache.entries.removeIf { now - it.value.resolvedAtMs > RESOLVED_TTL_MS }
            while (resolutionCache.size > MAX_RESOLVED_ENTRIES) {
                val oldestKey = resolutionCache.entries.minByOrNull { it.value.resolvedAtMs }?.key ?: break
                resolutionCache.remove(oldestKey)
            }
        }
    }

    private class VodResolveGuard(val keys: Set<String>) : AbstractCoroutineContextElement(Key) {
        companion object Key : CoroutineContext.Key<VodResolveGuard>
    }

    suspend fun awaitOrExecuteVodResolve(
        mediaId: String,
        episodeId: String?,
        preferredHeight: Int,
        block: suspend () -> Result<ResolvedStream>
    ): Result<ResolvedStream> {
        val baseKey = baseVodKey(mediaId, episodeId)
        val guard = currentCoroutineContext()[VodResolveGuard]
        if (guard != null && baseKey in guard.keys) {
            return block()
        }
        val existing = inFlightVodResolves[baseKey]
        if (existing != null) {
            val shared = runCatching { withTimeoutOrNull(12_000L) { existing.await() } }.getOrNull()
            if (shared != null && shared.isSuccess) {
                return shared.map { adaptStreamForPreferredHeight(it, preferredHeight) }
            }
            if (shared == null && inFlightVodResolves[baseKey] === existing) {
                return block()
            }
        }
        val own = CompletableDeferred<Result<ResolvedStream>>()
        val racer = inFlightVodResolves.putIfAbsent(baseKey, own)
        if (racer != null) {
            val shared = runCatching { withTimeoutOrNull(12_000L) { racer.await() } }.getOrNull()
            if (shared != null && shared.isSuccess) {
                return shared.map { adaptStreamForPreferredHeight(it, preferredHeight) }
            }
            if (shared == null && inFlightVodResolves[baseKey] === racer) {
                return block()
            }
        }
        val nextGuard = VodResolveGuard((guard?.keys ?: emptySet()) + baseKey)
        return try {
            val res = withContext(nextGuard) { block() }
            own.complete(res)
            res
        } catch (ce: CancellationException) {
            own.cancel(ce)
            throw ce
        } catch (t: Throwable) {
            val fail = Result.failure<ResolvedStream>(t)
            own.complete(fail)
            fail
        } finally {
            inFlightVodResolves.remove(baseKey, own)
        }
    }

    fun invalidateResolvedStream(mediaId: String, episodeId: String? = null) {
        val prefix = "${baseVodKey(mediaId, episodeId)}|"
        resolutionCache.keys.removeIf { it.startsWith(prefix) }
    }

    fun clearResolvedStreamCache() {
        resolutionCache.clear()
    }

    fun getOrCreateCache(context: Context): SimpleCache? {
        simpleCache?.let { return it }
        if (cacheInitAttempted) return simpleCache
        synchronized(cacheLock) {
            simpleCache?.let { return it }
            if (cacheInitAttempted) return simpleCache
            cacheInitAttempted = true
            return runCatching {
                val appContext = context.applicationContext
                val legacyDir = File(appContext.cacheDir, "vod_media_cache")
                if (legacyDir.exists()) {
                    prewarmScope.launch { runCatching { legacyDir.deleteRecursively() } }
                }
                val cacheDir = File(appContext.cacheDir, "vod_media_cache_v2")
                if (!cacheDir.exists()) {
                    cacheDir.mkdirs()
                }
                val usableBytes = cacheDir.usableSpace.coerceAtLeast(appContext.cacheDir.usableSpace)
                if (usableBytes in 1 until MIN_REQUIRED_FREE_SPACE_BYTES) {
                    return@runCatching null
                }
                val capBytes = if (BuildConfig.IS_MOBILE) MOBILE_MAX_CACHE_BYTES else FIRETV_MAX_CACHE_BYTES
                val fractionBytes = if (usableBytes > 0L) (usableBytes * 15L) / 100L else capBytes
                val maxBytes = minOf(capBytes, fractionBytes).coerceAtLeast(48L * 1024L * 1024L)
                val evictor = LeastRecentlyUsedCacheEvictor(maxBytes)
                val dbProvider = StandaloneDatabaseProvider(appContext)
                SimpleCache(cacheDir, evictor, dbProvider).also {
                    simpleCache = it
                }
            }.getOrNull()
        }
    }

    fun evictUrlCache(url: String) {
        val clean = url.trim()
        if (clean.isBlank()) return
        runCatching {
            simpleCache?.removeResource(clean)
        }
    }

    /**
     * Wraps [httpDataSourceFactory] in a read-only LRU sparse-range [CacheDataSource.Factory]
     * during active VOD playback so prewarmed head/moov bytes open instantly without flash writes
     * or stale range metadata interfering with forward seeks.
     */
    fun buildVodDataSourceFactory(
        context: Context,
        httpDataSourceFactory: DataSource.Factory,
        targetUrl: String,
        isHls: Boolean = false,
        bypassCache: Boolean = false
    ): DataSource.Factory {
        val defaultUpstream = DefaultDataSource.Factory(context, httpDataSourceFactory)
        val isLocalOrHls = bypassCache ||
            isHls ||
            targetUrl.startsWith("file://", ignoreCase = true) ||
            targetUrl.startsWith("content://", ignoreCase = true) ||
            targetUrl.contains(".m3u8", ignoreCase = true) ||
            Regex("""(?:format=m3u8|type=m3u8|/m3u8(?:/|$|\?))""", RegexOption.IGNORE_CASE).containsMatchIn(targetUrl)
        if (isLocalOrHls) return defaultUpstream

        val cache = getOrCreateCache(context) ?: return defaultUpstream
        return CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(defaultUpstream)
            .setCacheWriteDataSinkFactory(null)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    private fun buildPrewarmWriteDataSourceFactory(
        context: Context,
        httpDataSourceFactory: DataSource.Factory
    ): DataSource.Factory {
        val defaultUpstream = DefaultDataSource.Factory(context, httpDataSourceFactory)
        val cache = getOrCreateCache(context) ?: return defaultUpstream
        val cacheSinkFactory = CacheDataSink.Factory()
            .setCache(cache)
            .setFragmentSize(CACHE_FRAGMENT_BYTES)
        return CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(defaultUpstream)
            .setCacheWriteDataSinkFactory(cacheSinkFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    fun selectPreferredVariantUrlAndHeaders(
        stream: ResolvedStream,
        preferredAudioLanguage: String
    ): Pair<String, Map<String, String>> {
        if (stream.qualityVariants.size <= 1) {
            return stream.url to stream.headers
        }
        val chosenIdx = stream.selectedTrackIndex.takeIf { it in stream.qualityVariants.indices } ?: 0
        val prefAudioCode = VodSubtitleSupport.normalizeLanguageCode(preferredAudioLanguage)
        val chosenAudioLabel = VodSubtitleSupport.formatAudioOptionLabel(
            stream.qualityVariants.getOrNull(chosenIdx)?.audioInfo.orEmpty()
        )
        val chosenMatches = chosenAudioLabel.equals(preferredAudioLanguage, ignoreCase = true) ||
            (prefAudioCode.isNotEmpty() && VodSubtitleSupport.normalizeLanguageCode(chosenAudioLabel) == prefAudioCode)
        if (chosenMatches) {
            return stream.url to stream.headers
        }
        val preferredVar = stream.qualityVariants.firstOrNull { v ->
            val vLbl = VodSubtitleSupport.formatAudioOptionLabel(v.audioInfo)
            vLbl.equals(preferredAudioLanguage, ignoreCase = true) ||
                v.label.contains(preferredAudioLanguage, ignoreCase = true) ||
                (prefAudioCode.isNotEmpty() && VodSubtitleSupport.normalizeLanguageCode(vLbl) == prefAudioCode)
        }
        return if (preferredVar != null && preferredVar.streamUrl.isNotBlank()) {
            preferredVar.streamUrl to preferredVar.headers
        } else {
            stream.url to stream.headers
        }
    }

    fun cancelPrewarm(
        keepLiveChannelId: String? = null,
        keepVodMediaId: String? = null,
        keepVodEpisodeId: String? = null
    ) {
        val keepVodBase = keepVodMediaId?.takeIf { it.isNotBlank() }?.let { baseVodKey(it, keepVodEpisodeId) }
        val activeBaseMatches = keepVodBase != null &&
            activePrewarmKey?.startsWith("$keepVodBase|") == true
        if (!activeBaseMatches) {
            activePrewarmJob?.cancel()
            activePrewarmJob = null
            activePrewarmKey = null
        }
        if (keepVodBase == null || inFlightVodResolves[keepVodBase] == null) {
            activeBatchPrewarmJob?.cancel()
            activeBatchPrewarmJob = null
        }
        if (keepVodBase == null) {
            activeNextEpisodePrewarmJob?.cancel()
            activeNextEpisodePrewarmJob = null
        }
        if (keepLiveChannelId == null || activeLivePrewarmChannelId != keepLiveChannelId) {
            activeLivePrewarmJob?.cancel()
            activeLivePrewarmJob = null
            activeLivePrewarmChannelId = null
        }
        if (keepLiveChannelId == null) {
            activeLiveFocusPrewarmJob?.cancel()
            activeLiveFocusPrewarmJob = null
        }
    }

    private suspend fun prewarmSingleVod(
        context: Context?,
        mediaId: String,
        episodeId: String?,
        preferredHeight: Int,
        preferredAudioLanguage: String,
        resolveBlock: suspend () -> Result<ResolvedStream>
    ) {
        val cached = getCachedResolvedStream(
            mediaId = mediaId,
            episodeId = episodeId,
            preferredHeight = preferredHeight,
            trackIndex = null,
            force = false
        )
        val stream = cached ?: awaitOrExecuteVodResolve(
            mediaId = mediaId,
            episodeId = episodeId,
            preferredHeight = preferredHeight,
            block = resolveBlock
        ).getOrNull()?.also { resolved ->
            putCachedResolvedStream(
                mediaId = mediaId,
                episodeId = episodeId,
                preferredHeight = preferredHeight,
                trackIndex = null,
                stream = resolved
            )
        } ?: return

        val (targetUrl, targetHeaders) = selectPreferredVariantUrlAndHeaders(
            stream = stream,
            preferredAudioLanguage = preferredAudioLanguage
        )
        if (targetUrl.isBlank() ||
            targetUrl.startsWith("file://", ignoreCase = true) ||
            targetUrl.startsWith("content://", ignoreCase = true)
        ) {
            return
        }

        val parsedUri = Uri.parse(targetUrl)
        parsedUri.host?.takeIf { it.isNotBlank() }?.let { host ->
            runCatching { DnsXResolver.lookup(host) }
        }

        val httpClient = DnsXResolver.playerVodStreamOkHttpClient()
        val userAgent = targetHeaders.entries
            .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
            ?: if (BuildConfig.IS_MOBILE) "MiTVPlus-Movil/${BuildConfig.VERSION_NAME}" else "MiTVPlus-TV/${BuildConfig.VERSION_NAME}"

        val isHls = targetUrl.contains(".m3u8", ignoreCase = true)
        if (!isHls && context != null) {
            val httpFactory = OkHttpDataSource.Factory(httpClient).apply {
                setUserAgent(userAgent)
                if (targetHeaders.isNotEmpty()) {
                    setDefaultRequestProperties(targetHeaders)
                }
            }
            val dataSourceFactory = buildPrewarmWriteDataSourceFactory(
                context = context,
                httpDataSourceFactory = httpFactory
            )
            val prewarmedViaCache = runCatching {
                val ds = dataSourceFactory.createDataSource()
                val spec = DataSpec.Builder()
                    .setUri(targetUrl)
                    .setPosition(0L)
                    .setLength(PREWARM_RANGE_END_BYTE + 1L)
                    .build()
                var totalLengthBytes: Long? = null
                try {
                    ds.open(spec)
                    totalLengthBytes = ds.responseHeaders.entries
                        .firstOrNull { it.key.equals("Content-Range", ignoreCase = true) }
                        ?.value
                        ?.firstOrNull()
                        ?.substringAfterLast('/')
                        ?.trim()
                        ?.toLongOrNull()
                    val buf = ByteArray(16 * 1024)
                    var readTotal = 0L
                    while (readTotal <= PREWARM_RANGE_END_BYTE) {
                        currentCoroutineContext().ensureActive()
                        val r = ds.read(buf, 0, buf.size)
                        if (r <= 0) break
                        readTotal += r.toLong()
                    }
                } finally {
                    runCatching { ds.close() }
                }
                if (totalLengthBytes == null || totalLengthBytes <= 0L) {
                    evictUrlCache(targetUrl)
                    return@runCatching true
                }
                currentCoroutineContext().ensureActive()
                // Pre-cache trailing moov atom for non-faststart MP4s so open & seek start at 0ms
                val tailStart = totalLengthBytes.takeIf {
                    it > PREWARM_RANGE_END_BYTE + 1L + PREWARM_TAIL_BYTES
                }?.minus(PREWARM_TAIL_BYTES)
                if (tailStart != null) {
                    val tailDs = dataSourceFactory.createDataSource()
                    val tailSpec = DataSpec.Builder()
                        .setUri(targetUrl)
                        .setPosition(tailStart)
                        .setLength(PREWARM_TAIL_BYTES)
                        .build()
                    runCatching {
                        try {
                            tailDs.open(tailSpec)
                            val buf = ByteArray(16 * 1024)
                            var tailRead = 0L
                            while (tailRead < PREWARM_TAIL_BYTES) {
                                currentCoroutineContext().ensureActive()
                                val r = tailDs.read(buf, 0, buf.size)
                                if (r <= 0) break
                                tailRead += r.toLong()
                            }
                        } finally {
                            runCatching { tailDs.close() }
                        }
                    }
                }
                true
            }.getOrDefault(false)
            if (prewarmedViaCache) return
        }

        val reqBuilder = Request.Builder()
            .url(targetUrl)
            .get()
            .header("User-Agent", userAgent)
        if (!isHls) {
            reqBuilder.header("Range", "bytes=0-$PREWARM_RANGE_END_BYTE")
        }
        targetHeaders.forEach { (hKey, hVal) ->
            if (!hKey.equals("User-Agent", ignoreCase = true) && hVal.isNotBlank()) {
                reqBuilder.header(hKey, hVal)
            }
        }
        DnsXResolver.executeCancellable(httpClient, reqBuilder.build()).use { resp ->
            if (resp.isSuccessful && !isHls) {
                val buf = ByteArray(8 * 1024)
                val bodyStream = resp.body?.byteStream()
                if (bodyStream != null) {
                    var readTotal = 0L
                    while (readTotal <= PREWARM_RANGE_END_BYTE) {
                        val r = bodyStream.read(buf)
                        if (r <= 0) break
                        readTotal += r.toLong()
                    }
                }
            }
        }
    }

    /**
     * Resolves and pre-warms DNS, HTTP/1.1 keep-alive TLS socket, and head/moov bytes in [SimpleCache]
     * while the user browses [VodDetailScreen].
     */
    fun prewarmVodStreamAsync(
        context: Context,
        mediaId: String,
        episodeId: String?,
        preferredHeight: Int,
        preferredAudioLanguage: String,
        resolveBlock: suspend () -> Result<ResolvedStream>
    ) {
        val key = resolutionKey(mediaId, episodeId, preferredHeight)
        if (activePrewarmKey == key && activePrewarmJob?.isActive == true) return
        activePrewarmJob?.cancel()
        activePrewarmKey = key
        val appCtx = context.applicationContext
        activePrewarmJob = prewarmScope.launch {
            try {
                withTimeoutOrNull(15_000L) {
                    prewarmSingleVod(
                        context = appCtx,
                        mediaId = mediaId,
                        episodeId = episodeId,
                        preferredHeight = preferredHeight,
                        preferredAudioLanguage = preferredAudioLanguage,
                        resolveBlock = resolveBlock
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                // Best-effort prewarm; playback path will handle real errors cleanly
            }
        }
    }

    /**
     * Silently pre-resolves & caches the next episode while watching a series episode
     * so auto-next / episode switching starts instantaneously.
     */
    fun prewarmNextEpisodeAsync(
        context: Context,
        mediaId: String,
        episodeId: String?,
        preferredHeight: Int,
        preferredAudioLanguage: String,
        resolveBlock: suspend () -> Result<ResolvedStream>
    ) {
        val appCtx = context.applicationContext
        activeNextEpisodePrewarmJob?.cancel()
        activeNextEpisodePrewarmJob = prewarmScope.launch {
            runCatching {
                withTimeoutOrNull(8_000L) {
                    prewarmSingleVod(
                        context = appCtx,
                        mediaId = mediaId,
                        episodeId = episodeId,
                        preferredHeight = preferredHeight,
                        preferredAudioLanguage = preferredAudioLanguage,
                        resolveBlock = resolveBlock
                    )
                }
            }
        }
    }

    /**
     * Lightweight focus prewarmer for Live TV channels: resolves stream URL & primes DNS
     * without fetching TS video segments, keeping mobile data and RAM untouched.
     */
    fun prewarmLiveUrlAndDnsAsync(
        timeoutMs: Long = 3_500L,
        resolveBlock: suspend () -> Result<ResolvedStream>
    ): Job {
        activeLiveFocusPrewarmJob?.cancel()
        val job = prewarmScope.launch {
            try {
                withTimeoutOrNull(timeoutMs) {
                    val stream = resolveBlock().getOrNull() ?: return@withTimeoutOrNull
                    val host = runCatching { Uri.parse(stream.url.trim()).host }.getOrNull()
                    if (!host.isNullOrBlank()) {
                        DnsXResolver.prewarmHostsAsync(listOf(host))
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
            }
        }
        activeLiveFocusPrewarmJob = job
        return job
    }

    /**
     * Batch-prewarms all "Continuar viendo" VOD entries concurrently (bounded) during the splash
     * loader so resuming directly from Home hits a resolved stream, cached head bytes, and warm socket.
     */
    fun startBatchPrewarmAsync(
        context: Context,
        candidates: List<PrewarmCandidate>,
        maxConcurrency: Int = if (BuildConfig.IS_MOBILE) 5 else 4,
        perItemTimeoutMs: Long = 6_000L,
        onPrepare: (suspend () -> Unit)? = null
    ): Job {
        activeBatchPrewarmJob?.cancel()
        val appCtx = context.applicationContext
        val job = prewarmScope.launch {
            runCatching { getOrCreateCache(appCtx) }
            if (onPrepare != null) {
                try {
                    onPrepare()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                }
            }
            if (candidates.isEmpty()) return@launch
            val semaphore = Semaphore(maxConcurrency.coerceIn(1, 8))
            coroutineScope {
                candidates.map { candidate ->
                    launch {
                        try {
                            semaphore.withPermit {
                                withTimeoutOrNull(perItemTimeoutMs) {
                                    prewarmSingleVod(
                                        context = appCtx,
                                        mediaId = candidate.mediaId,
                                        episodeId = candidate.episodeId,
                                        preferredHeight = candidate.preferredHeight,
                                        preferredAudioLanguage = candidate.preferredAudioLanguage,
                                        resolveBlock = candidate.resolveBlock
                                    )
                                }
                            }
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Exception) {
                            // Keep warming remaining Continue Watching entries
                        }
                    }
                }
            }
        }
        activeBatchPrewarmJob = job
        return job
    }

    /**
     * Pre-warms the last watched Live TV channel during the splash loader:
     * resolves the portal/TvPlus/M3U stream into its cache, primes DNS, and warms
     * the CDN HTTP/1.1 keep-alive socket without polluting [LiveHlsBufferInterceptor] segments.
     */
    fun prewarmLiveChannelAsync(
        channelId: String,
        timeoutMs: Long = 4_500L,
        resolveBlock: suspend () -> Result<ResolvedStream>
    ): Job {
        activeLivePrewarmJob?.cancel()
        activeLivePrewarmChannelId = channelId
        val job = prewarmScope.launch {
            try {
                withTimeoutOrNull(timeoutMs) {
                    val stream = resolveBlock().getOrNull() ?: return@withTimeoutOrNull
                    val targetUrl = stream.url.trim()
                    if (targetUrl.isBlank() ||
                        targetUrl.startsWith("file://", ignoreCase = true) ||
                        targetUrl.startsWith("content://", ignoreCase = true)
                    ) {
                        return@withTimeoutOrNull
                    }

                    val parsedUri = Uri.parse(targetUrl)
                    parsedUri.host?.takeIf { it.isNotBlank() }?.let { host ->
                        runCatching { DnsXResolver.lookup(host) }
                    }

                    val isHls = targetUrl.contains(".m3u8", ignoreCase = true) ||
                        stream.mimeType?.contains("mpegurl", ignoreCase = true) == true
                    val httpClient = DnsXResolver.rawPlayerStreamOkHttpClient()
                    val userAgent = stream.headers.entries
                        .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
                        ?: if (BuildConfig.IS_MOBILE) "MiTVPlus-Movil/${BuildConfig.VERSION_NAME}" else "MiTVPlus-TV/${BuildConfig.VERSION_NAME}"

                    val reqBuilder = Request.Builder()
                        .url(targetUrl)
                        .get()
                        .header("User-Agent", userAgent)
                    if (!isHls) {
                        reqBuilder.header("Range", "bytes=0-$PREWARM_RANGE_END_BYTE")
                    }
                    stream.headers.forEach { (hKey, hVal) ->
                        if (!hKey.equals("User-Agent", ignoreCase = true) && hVal.isNotBlank()) {
                            reqBuilder.header(hKey, hVal)
                        }
                    }

                    DnsXResolver.executeCancellable(httpClient, reqBuilder.build()).use { resp ->
                        if (resp.isSuccessful) {
                            val buf = ByteArray(8 * 1024)
                            val bodyStream = resp.body?.byteStream()
                            if (bodyStream != null) {
                                val maxBytes = if (isHls) 64 * 1024L else PREWARM_RANGE_END_BYTE
                                val out = if (isHls) java.io.ByteArrayOutputStream() else null
                                var readTotal = 0L
                                while (readTotal <= maxBytes) {
                                    val r = bodyStream.read(buf)
                                    if (r <= 0) break
                                    out?.write(buf, 0, r)
                                    readTotal += r.toLong()
                                }
                                if (out != null && isHls) {
                                    val playlistText = out.toString(Charsets.UTF_8.name())
                                    val nestedUrl = playlistText.lineSequence()
                                        .map { it.trim() }
                                        .firstOrNull { line ->
                                            line.startsWith("http://", ignoreCase = true) ||
                                                line.startsWith("https://", ignoreCase = true)
                                        }
                                    val nestedHost = nestedUrl?.let { runCatching { Uri.parse(it).host }.getOrNull() }
                                    if (!nestedHost.isNullOrBlank() && nestedHost != parsedUri.host) {
                                        runCatching { DnsXResolver.lookup(nestedHost) }
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                // Best-effort live prewarm; normal player open handles errors cleanly
            }
        }
        activeLivePrewarmJob = job
        return job
    }
}
