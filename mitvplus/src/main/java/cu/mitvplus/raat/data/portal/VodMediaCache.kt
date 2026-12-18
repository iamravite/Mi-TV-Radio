package cu.mitvplus.raat.data.portal

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheKeyFactory
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import cu.mitvplus.raat.BuildConfig
import cu.mitvplus.raat.data.M3uAndCatalogParser
import cu.mitvplus.raat.data.model.BackupStreamUrl
import cu.mitvplus.raat.data.model.ResolvedStream
import cu.mitvplus.raat.data.youtube.YouTubeStrategyHealth
import cu.mitvplus.raat.ui.screens.VodSubtitleSupport
import okhttp3.OkHttpClient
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
    private const val PREWARM_RANGE_END_BYTE = 524_287L
    private const val PREWARM_TAIL_BYTES = 262_144L
    private const val PREWARM_RESUME_WINDOW_BYTES = 1_572_864L // 1.5 MB around saved resume offset
    private const val PREWARM_RESUME_BACKTRACK_BYTES = 262_144L
    private const val CACHE_FRAGMENT_BYTES = 4L * 1024L * 1024L
    private const val LIVE_CACHE_FRAGMENT_BYTES = 2L * 1024L * 1024L
    private const val MIN_REQUIRED_FREE_SPACE_BYTES = 128L * 1024L * 1024L
    // Generous session caches bounded by free device space (purged on TV exit / app exit).
    // Coil image_cache & poster_rescue_cache are separate and untouched.
    internal const val VOD_CACHE_CAP_BYTES_MOBILE = 512L * 1024L * 1024L
    internal const val VOD_CACHE_CAP_BYTES_TV = 320L * 1024L * 1024L
    internal const val LIVE_DISK_CACHE_CAP_BYTES = 192L * 1024L * 1024L
    internal const val VOD_CACHE_DIR_NAME = "vod_media_cache_v2"
    internal const val LIVE_CACHE_DIR_NAME = "live_media_cache_v1"

    fun currentVodCacheCapBytes(): Long =
        if (BuildConfig.IS_MOBILE) VOD_CACHE_CAP_BYTES_MOBILE else VOD_CACHE_CAP_BYTES_TV

    fun currentCombinedMediaCacheCapBytes(): Long =
        currentVodCacheCapBytes() + LIVE_DISK_CACHE_CAP_BYTES

    private val TRANSIENT_QUERY_PARAMS = setOf(
        "token", "auth", "expires", "exp", "sign", "sig", "hdnea", "st", "e", "md5", "t"
    )

    data class PrewarmCandidate(
        val mediaId: String,
        val episodeId: String?,
        val preferredHeight: Int,
        val preferredAudioLanguage: String,
        val resumePositionMs: Long = 0L,
        val estimatedDurationMs: Long = 0L,
        val resolveBlock: suspend () -> Result<ResolvedStream>
    )

    private data class CachedResolution(
        val resolvedAtMs: Long,
        val stream: ResolvedStream
    )

    private val resolutionCache = ConcurrentHashMap<String, CachedResolution>()
    private val inFlightVodResolves = ConcurrentHashMap<String, CompletableDeferred<Result<ResolvedStream>>>()
    private val vodHostDegradedUntil = ConcurrentHashMap<String, Long>()
    private val prewarmScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun extractVodHost(urlOrHost: String?): String {
        val raw = urlOrHost?.trim().orEmpty()
        if (raw.isEmpty()) return ""
        return if ("://" in raw) {
            runCatching { Uri.parse(raw).host?.trim()?.lowercase().orEmpty() }
                .getOrElse { raw.substringAfter("://").substringBefore('/').substringBefore(':').lowercase() }
        } else {
            raw.substringBefore('/').substringBefore(':').lowercase()
        }
    }

    fun markVodCdnHostDegraded(urlOrHost: String?, cooldownMs: Long = 180_000L) {
        val host = extractVodHost(urlOrHost)
        if (host.isEmpty()) return
        vodHostDegradedUntil[host] = System.currentTimeMillis() + cooldownMs.coerceAtLeast(5_000L)
    }

    fun isVodCdnHostDegraded(urlOrHost: String?, nowMs: Long = System.currentTimeMillis()): Boolean {
        val host = extractVodHost(urlOrHost)
        if (host.isEmpty()) return false
        val until = vodHostDegradedUntil[host] ?: return false
        if (nowMs >= until) {
            vodHostDegradedUntil.remove(host, until)
            return false
        }
        return true
    }

    fun clearDegradedVodCdnHosts() {
        vodHostDegradedUntil.clear()
    }

    fun reorderHealthyMirrors(stream: ResolvedStream): ResolvedStream {
        if (stream.isYouTube || stream.backupUrls.isEmpty()) return stream
        if (!isVodCdnHostDegraded(stream.url)) return stream
        val healthyIdx = stream.backupUrls.indexOfFirst { !isVodCdnHostDegraded(it.url) }
        if (healthyIdx < 0) return stream
        val promoted = stream.backupUrls[healthyIdx]
        val oldPrimaryBackup = cu.mitvplus.raat.data.model.BackupStreamUrl(
            url = stream.url,
            headers = stream.headers
        )
        val reorderedBackups = buildList {
            stream.backupUrls.forEachIndexed { idx, entry ->
                if (idx != healthyIdx && !isVodCdnHostDegraded(entry.url)) add(entry)
            }
            add(oldPrimaryBackup)
            stream.backupUrls.forEachIndexed { idx, entry ->
                if (idx != healthyIdx && isVodCdnHostDegraded(entry.url)) add(entry)
            }
        }
        return stream.copy(
            url = promoted.url,
            headers = promoted.headers.ifEmpty { stream.headers },
            backupUrls = reorderedBackups
        )
    }

    @Volatile
    private var activePrewarmJob: Job? = null

    @Volatile
    private var activePrewarmKey: String? = null

    @Volatile
    private var activeBatchPrewarmJob: Job? = null

    @Volatile
    private var activeNextEpisodePrewarmJob: Job? = null

    @Volatile
    private var activeLivePrefetchJob: Job? = null

    @Volatile
    private var activeLivePrewarmJob: Job? = null

    @Volatile
    private var activeLivePrewarmChannelId: String? = null

    @Volatile
    private var activeLiveChannelScope: String = ""

    private val prefetchedLiveSegmentKeys = LinkedHashSet<String>()
    private val livePrefetchLock = Any()

    @Volatile
    private var simpleCache: SimpleCache? = null

    @Volatile
    private var cacheInitAttempted: Boolean = false

    @Volatile
    private var liveSimpleCache: SimpleCache? = null

    @Volatile
    private var liveCacheInitAttempted: Boolean = false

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
                return reorderHealthyMirrors(entry.stream)
            }
        }
        val prefix = "${baseVodKey(mediaId, episodeId)}|"
        val fallbackEntry = resolutionCache.entries.firstOrNull { (k, v) ->
            k.startsWith(prefix) &&
                (now - v.resolvedAtMs <= RESOLVED_TTL_MS) &&
                !(v.stream.isYouTube && YouTubeStrategyHealth.isStreamUrlExpiredOrExpiringSoon(v.stream.url))
        } ?: return null
        return reorderHealthyMirrors(adaptStreamForPreferredHeight(fallbackEntry.value.stream, preferredHeight))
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
        resolutionCache.entries.removeIf { now - it.value.resolvedAtMs > RESOLVED_TTL_MS }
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
                val cacheDir = File(appContext.cacheDir, VOD_CACHE_DIR_NAME)
                if (!cacheDir.exists()) {
                    cacheDir.mkdirs()
                }
                val usableBytes = cacheDir.usableSpace.coerceAtLeast(appContext.cacheDir.usableSpace)
                if (usableBytes in 1 until MIN_REQUIRED_FREE_SPACE_BYTES) {
                    return@runCatching null
                }
                val targetCapBytes = currentVodCacheCapBytes()
                val maxBytes = if (usableBytes > MIN_REQUIRED_FREE_SPACE_BYTES) {
                    minOf(
                        targetCapBytes,
                        ((usableBytes - MIN_REQUIRED_FREE_SPACE_BYTES) / 3L).coerceAtLeast(32L * 1024L * 1024L)
                    )
                } else {
                    targetCapBytes
                }
                val evictor = LeastRecentlyUsedCacheEvictor(maxBytes)
                val dbProvider = StandaloneDatabaseProvider(appContext)
                SimpleCache(cacheDir, evictor, dbProvider).also { created ->
                    simpleCache = created
                    if (created.cacheSpace > maxBytes) {
                        prewarmScope.launch {
                            trimExcessCacheSpans(created, maxBytes)
                        }
                    }
                }
            }.getOrNull()
        }
    }

    fun getOrCreateLiveCache(context: Context): SimpleCache? {
        liveSimpleCache?.let { return it }
        if (liveCacheInitAttempted) return liveSimpleCache
        synchronized(cacheLock) {
            liveSimpleCache?.let { return it }
            if (liveCacheInitAttempted) return liveSimpleCache
            liveCacheInitAttempted = true
            return runCatching {
                val appContext = context.applicationContext
                val cacheDir = File(appContext.cacheDir, LIVE_CACHE_DIR_NAME)
                if (!cacheDir.exists()) {
                    cacheDir.mkdirs()
                }
                val usableBytes = cacheDir.usableSpace.coerceAtLeast(appContext.cacheDir.usableSpace)
                if (usableBytes in 1 until MIN_REQUIRED_FREE_SPACE_BYTES) {
                    return@runCatching null
                }
                val maxBytes = if (usableBytes > MIN_REQUIRED_FREE_SPACE_BYTES) {
                    minOf(
                        LIVE_DISK_CACHE_CAP_BYTES,
                        ((usableBytes - MIN_REQUIRED_FREE_SPACE_BYTES) / 4L).coerceAtLeast(16L * 1024L * 1024L)
                    )
                } else {
                    LIVE_DISK_CACHE_CAP_BYTES
                }
                val evictor = LeastRecentlyUsedCacheEvictor(maxBytes)
                val dbProvider = StandaloneDatabaseProvider(appContext)
                SimpleCache(cacheDir, evictor, dbProvider).also { created ->
                    liveSimpleCache = created
                    if (created.cacheSpace > maxBytes) {
                        prewarmScope.launch {
                            trimExcessCacheSpans(created, maxBytes)
                        }
                    }
                }
            }.getOrNull()
        }
    }

    fun prepareForLiveChannel(channelId: String) {
        val cleanId = channelId.trim()
        if (cleanId.isEmpty()) return
        if (activeLiveChannelScope != cleanId) {
            cancelLivePrefetch()
            if (activeLivePrewarmChannelId != cleanId) {
                activeLivePrewarmJob?.cancel()
                activeLivePrewarmJob = null
                activeLivePrewarmChannelId = null
            }
            LiveSegmentMemoryCache.clear()
            activeLiveChannelScope = cleanId
        }
    }

    fun isLiveChannelWarmedOrActive(channelId: String): Boolean {
        val cleanId = channelId.trim()
        if (cleanId.isEmpty()) return false
        return activeLiveChannelScope == cleanId &&
            (activeLivePrewarmChannelId == cleanId || LiveSegmentMemoryCache.currentSizeBytes() > 0L)
    }

    /**
     * Releases and deletes ONLY Live TV RAM + disk caches when exiting TV playback or leaving
     * the TV section, keeping VOD and Coil/poster image caches completely intact.
     */
    fun clearLiveMediaCachesOnExit(context: Context) {
        val appContext = context.applicationContext
        activeLivePrewarmJob?.cancel()
        activeLivePrewarmJob = null
        activeLivePrewarmChannelId = null
        cancelLivePrefetch()
        LiveSegmentMemoryCache.clear()
        activeLiveChannelScope = ""
        synchronized(cacheLock) {
            runCatching { liveSimpleCache?.release() }
            liveSimpleCache = null
            liveCacheInitAttempted = false
            runCatching {
                val dir = File(appContext.cacheDir, LIVE_CACHE_DIR_NAME)
                if (dir.exists()) {
                    dir.deleteRecursively()
                }
            }
        }
    }

    private fun deleteMediaCacheDirsInternal(appContext: Context) {
        val cacheRoot = appContext.cacheDir ?: return
        // Delete ONLY VOD and Live TV media caches — NEVER touch Coil "image_cache" or filesDir poster caches.
        listOf(VOD_CACHE_DIR_NAME, "vod_media_cache", LIVE_CACHE_DIR_NAME).forEach { dirName ->
            runCatching {
                val dir = File(cacheRoot, dirName)
                if (dir.exists()) {
                    dir.deleteRecursively()
                }
            }
        }
        runCatching {
            cacheRoot.listFiles()?.forEach { f ->
                if (f.isFile && f.name.startsWith("mv_frag_")) {
                    f.delete()
                }
            }
        }
    }

    /**
     * Releases VOD and Live TV media caches and deletes their cache directories on app exit
     * so they never accumulate storage, while keeping all image caches intact.
     */
    fun clearAllMediaCachesOnExit(context: Context) {
        val appContext = context.applicationContext
        activeLivePrewarmJob?.cancel()
        activeLivePrewarmJob = null
        activeLivePrewarmChannelId = null
        cancelPrewarm()
        cancelLivePrefetch()
        resolutionCache.clear()
        inFlightVodResolves.clear()
        vodHostDegradedUntil.clear()
        LiveSegmentMemoryCache.clear()
        activeLiveChannelScope = ""
        synchronized(cacheLock) {
            runCatching { simpleCache?.release() }
            simpleCache = null
            cacheInitAttempted = false
            runCatching { liveSimpleCache?.release() }
            liveSimpleCache = null
            liveCacheInitAttempted = false
            deleteMediaCacheDirsInternal(appContext)
        }
    }

    /**
     * Removes orphaned VOD/Live media cache directories left behind by a prior force-kill
     * before media caches are initialized in the new process. Preserves all image caches.
     */
    fun cleanupOrphanedMediaCachesOnStartup(context: Context) {
        val appContext = context.applicationContext
        synchronized(cacheLock) {
            if (simpleCache == null && liveSimpleCache == null) {
                deleteMediaCacheDirsInternal(appContext)
            }
        }
    }

    private fun trimExcessCacheSpans(cache: SimpleCache, maxBytes: Long) {
        runCatching {
            if (cache.cacheSpace <= maxBytes) return
            val allSpans = cache.keys
                .flatMap { key -> runCatching { cache.getCachedSpans(key).toList() }.getOrDefault(emptyList()) }
                .sortedBy { it.lastTouchTimestamp }
            for (span in allSpans) {
                if (cache.cacheSpace <= maxBytes) break
                runCatching { cache.removeSpan(span) }
            }
        }
    }

    fun canonicalVodCacheKey(uri: Uri?): String {
        uri ?: return ""
        val raw = uri.toString().trim()
        if (raw.isEmpty()) return ""
        val lower = raw.lowercase()
        if (lower.startsWith("file://") ||
            lower.startsWith("content://") ||
            ".m3u8" in lower ||
            YouTubeStrategyHealth.isYouTubeProgressiveCdnUrl(raw)
        ) {
            return raw
        }
        val path = uri.encodedPath?.trim().orEmpty()
        val vodIdx = path.indexOf("/vod/", ignoreCase = true)
        if (vodIdx >= 0) {
            val vodPath = path.substring(vodIdx)
            if (vodPath.length > 5) {
                return "vod_cdn:$vodPath"
            }
        }
        val queryNames = runCatching { uri.queryParameterNames }.getOrNull().orEmpty()
        val hasTransientParam = queryNames.any { it.lowercase() in TRANSIENT_QUERY_PARAMS }
        if (!hasTransientParam) return raw

        val stableParams = queryNames
            .filter { it.lowercase() !in TRANSIENT_QUERY_PARAMS }
            .sorted()
            .mapNotNull { name ->
                uri.getQueryParameter(name)?.let { value -> "$name=$value" }
            }
        val base = buildString {
            append(uri.scheme?.lowercase().orEmpty())
            append("://")
            append(uri.host?.lowercase().orEmpty())
            if (uri.port > 0) append(':').append(uri.port)
            append(path)
            if (stableParams.isNotEmpty()) {
                append('?')
                append(stableParams.joinToString("&"))
            }
        }
        return base.ifBlank { raw }
    }

    private val vodCacheKeyFactory = CacheKeyFactory { dataSpec ->
        dataSpec.key ?: canonicalVodCacheKey(dataSpec.uri)
    }

    fun evictUrlCache(url: String) {
        val clean = url.trim()
        if (clean.isBlank()) return
        runCatching {
            simpleCache?.removeResource(clean)
            val canonical = runCatching { canonicalVodCacheKey(Uri.parse(clean)) }.getOrNull()
            if (!canonical.isNullOrBlank() && canonical != clean) {
                simpleCache?.removeResource(canonical)
            }
        }
    }

    /**
     * Wraps [httpDataSourceFactory] with [VodResilientDataSourceFactory] (3 MB HTTP Range bursts +
     * transparent multi-mirror failover) and a read/write [CacheDataSource.Factory] keyed canonically
     * across CDN mirrors so downloaded segments stay cached for instant seeks & recovery.
     */
    fun buildVodDataSourceFactory(
        context: Context,
        httpDataSourceFactory: DataSource.Factory,
        targetUrl: String,
        isHls: Boolean = false,
        bypassCache: Boolean = false,
        targetHeaders: Map<String, String> = emptyMap(),
        backupMirrors: List<BackupStreamUrl> = emptyList(),
        resilientHttpClient: OkHttpClient? = null,
        userAgent: String = "",
        transferListener: TransferListener? = null
    ): DataSource.Factory {
        val isYouTube = YouTubeStrategyHealth.isYouTubeProgressiveCdnUrl(targetUrl)
        val isHttpTarget = targetUrl.startsWith("http://", ignoreCase = true) ||
            targetUrl.startsWith("https://", ignoreCase = true)
        val looksLikeHls = isHls ||
            targetUrl.contains(".m3u8", ignoreCase = true) ||
            Regex("""(?:format=m3u8|type=m3u8|/m3u8(?:/|$|\?))""", RegexOption.IGNORE_CASE).containsMatchIn(targetUrl)

        val effectiveHttpFactory: DataSource.Factory = if (!looksLikeHls &&
            !isYouTube &&
            isHttpTarget &&
            httpDataSourceFactory is HttpDataSource.Factory
        ) {
            val orderedMirrors = VodResilientDataSourceFactory.buildOrderedMirrors(
                primaryUrl = targetUrl,
                primaryHeaders = targetHeaders,
                backupUrls = backupMirrors
            )
            val fallbackClient = resilientHttpClient ?: DnsXResolver.playerVodStreamOkHttpClient()
            val resolvedUa = userAgent.ifBlank {
                if (BuildConfig.IS_MOBILE) "MiTVPlus-Movil/${BuildConfig.VERSION_NAME}" else "MiTVPlus-TV/${BuildConfig.VERSION_NAME}"
            }
            VodResilientDataSourceFactory(
                mirrors = orderedMirrors,
                endpointFactoryProvider = { mirror ->
                    if (mirror.url == targetUrl.trim() && backupMirrors.isEmpty()) {
                        httpDataSourceFactory
                    } else {
                        val mUa = mirror.headers.entries
                            .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
                            ?: resolvedUa
                        OkHttpDataSource.Factory(fallbackClient).apply {
                            setUserAgent(mUa)
                            if (transferListener != null) {
                                setTransferListener(transferListener)
                            }
                            if (mirror.headers.isNotEmpty()) {
                                setDefaultRequestProperties(mirror.headers)
                            }
                        }
                    }
                }
            )
        } else {
            httpDataSourceFactory
        }

        val defaultUpstream = DefaultDataSource.Factory(context, effectiveHttpFactory)
        val isLocalOrHls = bypassCache ||
            looksLikeHls ||
            targetUrl.startsWith("file://", ignoreCase = true) ||
            targetUrl.startsWith("content://", ignoreCase = true)
        if (isLocalOrHls) return defaultUpstream

        val cache = getOrCreateCache(context) ?: return defaultUpstream
        val cacheSinkFactory = CacheDataSink.Factory()
            .setCache(cache)
            .setFragmentSize(CACHE_FRAGMENT_BYTES)
        return CacheDataSource.Factory()
            .setCache(cache)
            .setCacheKeyFactory(vodCacheKeyFactory)
            .setUpstreamDataSourceFactory(defaultUpstream)
            .setCacheWriteDataSinkFactory(cacheSinkFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    private val liveSegmentCacheKeyFactory = CacheKeyFactory { dataSpec ->
        val rawKey = dataSpec.key ?: LiveSegmentMemoryCache.canonicalKey(dataSpec.uri.toString())
        val scope = activeLiveChannelScope
        if (scope.isNotBlank() && rawKey.isNotEmpty() && !rawKey.startsWith("ch:")) {
            "ch:$scope|$rawKey"
        } else {
            rawKey
        }
    }

    private fun isCacheableLiveSegmentSpec(dataSpec: DataSpec): Boolean {
        if (dataSpec.httpMethod != DataSpec.HTTP_METHOD_GET) return false
        val scheme = dataSpec.uri.scheme?.lowercase().orEmpty()
        if (scheme != "http" && scheme != "https") return false
        val raw = dataSpec.uri.toString().lowercase()
        if (".m3u8" in raw || "format=m3u8" in raw || "type=m3u8" in raw) return false
        val path = dataSpec.uri.encodedPath?.lowercase().orEmpty()
        val hasSegExt = ".ts" in path || ".m4s" in path || ".aac" in path || ".mp4" in path ||
            ".ts" in raw || ".m4s" in raw || ".aac" in raw
        if (!hasSegExt) return false
        if (dataSpec.length != C.LENGTH_UNSET.toLong() && dataSpec.length > 16L * 1024L * 1024L) {
            return false
        }
        return true
    }

    private class LiveSelectiveCacheDataSource(
        private val networkUpstream: DataSource,
        private val cachedUpstream: DataSource
    ) : DataSource {
        private var active: DataSource? = null
        private val transferListeners = mutableListOf<TransferListener>()

        override fun addTransferListener(transferListener: TransferListener) {
            transferListeners += transferListener
            networkUpstream.addTransferListener(transferListener)
            cachedUpstream.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            val target = if (isCacheableLiveSegmentSpec(dataSpec)) cachedUpstream else networkUpstream
            active = target
            return target.open(dataSpec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            return (active ?: return androidx.media3.common.C.RESULT_END_OF_INPUT).read(buffer, offset, length)
        }

        override fun getUri(): Uri? = active?.uri

        override fun getResponseHeaders(): Map<String, List<String>> =
            active?.responseHeaders ?: emptyMap()

        override fun close() {
            val cur = active
            active = null
            cur?.close()
        }
    }

    /**
     * Builds a resilient Live TV [DataSource.Factory] wrapping ALL HTTP Live channels (single-URL
     * or multi-CDN) in [LiveResilientDataSourceFactory] with RAM segment caching, plus a generous
     * session-scoped [SimpleCache] disk ring for HLS media segments only (never caching `.m3u8`
     * playlists or endless non-HLS streams). Purged completely on TV exit / app exit.
     */
    fun buildLiveDataSourceFactory(
        context: Context,
        rawHttpDataSourceFactory: HttpDataSource.Factory,
        fallbackFactory: DataSource.Factory,
        targetUrl: String,
        isHls: Boolean,
        targetHeaders: Map<String, String> = emptyMap(),
        backupMirrors: List<BackupStreamUrl> = emptyList(),
        resilientHttpClient: OkHttpClient,
        userAgent: String,
        transferListener: TransferListener? = null
    ): DataSource.Factory {
        val isHttpTarget = targetUrl.startsWith("http://", ignoreCase = true) ||
            targetUrl.startsWith("https://", ignoreCase = true)
        if (!isHttpTarget) {
            return DefaultDataSource.Factory(context, fallbackFactory)
        }
        val orderedMirrors = LiveResilientDataSourceFactory.buildOrderedMirrors(
            primaryUrl = targetUrl,
            primaryHeaders = targetHeaders,
            backupUrls = backupMirrors
        )
        val resilientLiveHttpFactory = LiveResilientDataSourceFactory(
            mirrors = orderedMirrors,
            enableSegmentCache = true,
            fallbackFactory = rawHttpDataSourceFactory,
            endpointFactoryProvider = { mirror ->
                if (mirror.url == targetUrl.trim()) {
                    rawHttpDataSourceFactory
                } else {
                    val mUa = mirror.headers.entries
                        .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
                        ?: userAgent
                    OkHttpDataSource.Factory(resilientHttpClient).apply {
                        setUserAgent(mUa)
                        if (transferListener != null) {
                            setTransferListener(transferListener)
                        }
                        if (mirror.headers.isNotEmpty()) {
                            setDefaultRequestProperties(mirror.headers)
                        }
                    }
                }
            }
        )
        val defaultUpstream = DefaultDataSource.Factory(context, resilientLiveHttpFactory)
        if (!isHls) return defaultUpstream
        val liveCache = getOrCreateLiveCache(context) ?: return defaultUpstream
        val liveSinkFactory = CacheDataSink.Factory()
            .setCache(liveCache)
            .setFragmentSize(LIVE_CACHE_FRAGMENT_BYTES)
        val cachedFactory = CacheDataSource.Factory()
            .setCache(liveCache)
            .setCacheKeyFactory(liveSegmentCacheKeyFactory)
            .setUpstreamDataSourceFactory(defaultUpstream)
            .setCacheWriteDataSinkFactory(liveSinkFactory)
            .setFlags(CacheDataSource.FLAG_BLOCK_ON_CACHE or CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        return DataSource.Factory {
            LiveSelectiveCacheDataSource(
                networkUpstream = defaultUpstream.createDataSource(),
                cachedUpstream = cachedFactory.createDataSource()
            )
        }
    }

    fun cancelLivePrefetch() {
        activeLivePrefetchJob?.cancel()
        activeLivePrefetchJob = null
        synchronized(livePrefetchLock) {
            prefetchedLiveSegmentKeys.clear()
        }
    }

    /**
     * Prefetches the latest 1-2 upcoming HLS Live segments into `live_media_cache_v1` in the background
     * so Starlink Mini satellite handovers (2-4s micro-outages) read the next segment directly from cache.
     */
    fun prefetchLiveSegmentsAsync(
        context: Context,
        segmentUrls: List<String>,
        liveDataSourceFactory: DataSource.Factory
    ) {
        if (segmentUrls.isEmpty()) return
        val appCtx = context.applicationContext
        val liveCache = getOrCreateLiveCache(appCtx) ?: return
        val pendingUrls = synchronized(livePrefetchLock) {
            segmentUrls.mapNotNull { rawUrl ->
                val clean = rawUrl.trim()
                if (clean.isEmpty()) return@mapNotNull null
                val key = LiveSegmentMemoryCache.canonicalKey(clean)
                if (key.isEmpty()) return@mapNotNull null
                val alreadyInMem = LiveSegmentMemoryCache.get(clean) != null
                val diskKey = run {
                    val scope = activeLiveChannelScope
                    if (scope.isNotBlank() && !key.startsWith("ch:")) "ch:$scope|$key" else key
                }
                val alreadyInDisk = runCatching {
                    liveCache.getCachedLength(diskKey, 0L, 1L) > 0L
                }.getOrDefault(false)
                if (alreadyInMem || alreadyInDisk || !prefetchedLiveSegmentKeys.add(diskKey)) {
                    null
                } else {
                    while (prefetchedLiveSegmentKeys.size > 96) {
                        val oldest = prefetchedLiveSegmentKeys.firstOrNull() ?: break
                        prefetchedLiveSegmentKeys.remove(oldest)
                    }
                    clean
                }
            }
        }
        if (pendingUrls.isEmpty()) return

        activeLivePrefetchJob?.cancel()
        activeLivePrefetchJob = prewarmScope.launch {
            val gate = Semaphore(2)
            coroutineScope {
                pendingUrls.forEach { segUrl ->
                    launch {
                        runCatching {
                            gate.withPermit {
                                withTimeoutOrNull(12_000L) {
                                    val ds = liveDataSourceFactory.createDataSource()
                                    val spec = DataSpec.Builder()
                                        .setUri(segUrl)
                                        .build()
                                    try {
                                        ds.open(spec)
                                        val buf = ByteArray(16 * 1024)
                                        var totalRead = 0L
                                        while (totalRead < 16L * 1024L * 1024L) {
                                            currentCoroutineContext().ensureActive()
                                            val r = ds.read(buf, 0, buf.size)
                                            if (r <= 0) break
                                            totalRead += r.toLong()
                                        }
                                    } finally {
                                        runCatching { ds.close() }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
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
            .setCacheKeyFactory(vodCacheKeyFactory)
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
        keepVodMediaId: String? = null,
        keepVodEpisodeId: String? = null,
        keepLiveChannelId: String? = null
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
        val keepLive = !keepLiveChannelId.isNullOrBlank() &&
            keepLiveChannelId.trim() == activeLivePrewarmChannelId
        if (!keepLive) {
            activeLivePrewarmJob?.cancel()
            activeLivePrewarmJob = null
            activeLivePrewarmChannelId = null
        }
        if (keepVodBase == null && !keepLive) {
            activeNextEpisodePrewarmJob?.cancel()
            activeNextEpisodePrewarmJob = null
            cancelLivePrefetch()
        } else if (keepVodBase == null && keepLive) {
            activeNextEpisodePrewarmJob?.cancel()
            activeNextEpisodePrewarmJob = null
        }
    }

    /**
     * Resolves and pre-warms the last watched Live TV channel during Splash so pressing TV
     * immediately hits a warm portal resolution, warm DNS/TLS socket, and pre-cached trailing
     * HLS segments in both RAM ([LiveSegmentMemoryCache]) and disk (`live_media_cache_v1`).
     */
    fun prewarmLiveChannelAsync(
        context: Context,
        channelId: String,
        preferredHeight: Int,
        resolveBlock: suspend () -> Result<ResolvedStream>
    ): Job? {
        val cleanChannelId = channelId.trim()
        if (cleanChannelId.isEmpty()) return null
        if (activeLivePrewarmChannelId == cleanChannelId && activeLivePrewarmJob?.isActive == true) {
            return activeLivePrewarmJob
        }
        activeLivePrewarmJob?.cancel()
        activeLivePrewarmChannelId = cleanChannelId
        prepareForLiveChannel(cleanChannelId)
        val appCtx = context.applicationContext
        val job = prewarmScope.launch {
            try {
                withTimeoutOrNull(5_500L) {
                    runCatching { getOrCreateLiveCache(appCtx) }
                    val stream = resolveBlock().getOrNull() ?: return@withTimeoutOrNull
                    currentCoroutineContext().ensureActive()
                    val targetUrl = stream.url.trim()
                    if (targetUrl.isBlank() ||
                        (!targetUrl.startsWith("http://", ignoreCase = true) &&
                            !targetUrl.startsWith("https://", ignoreCase = true))
                    ) {
                        return@withTimeoutOrNull
                    }
                    val targetHeaders = stream.headers
                    val hostList = buildList {
                        runCatching { Uri.parse(targetUrl).host }.getOrNull()?.takeIf { it.isNotBlank() }?.let(::add)
                        stream.backupUrls.forEach { b ->
                            runCatching { Uri.parse(b.url).host }.getOrNull()?.takeIf { it.isNotBlank() }?.let(::add)
                        }
                    }.distinct()
                    if (hostList.isNotEmpty()) {
                        DnsXResolver.prewarmHostsAsync(hostList)
                    }

                    val liveClient = DnsXResolver.playerStreamOkHttpClient()
                    val userAgent = targetHeaders.entries
                        .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
                        ?: if (BuildConfig.IS_MOBILE) "MiTVPlus-Movil/${BuildConfig.VERSION_NAME}" else "MiTVPlus-TV/${BuildConfig.VERSION_NAME}"
                    val isHls = stream.mimeType?.contains("mpegurl", ignoreCase = true) == true ||
                        targetUrl.contains(".m3u8", ignoreCase = true) ||
                        Regex("""(?:format=m3u8|type=m3u8|/m3u8(?:/|$|\?))""", RegexOption.IGNORE_CASE).containsMatchIn(targetUrl)

                    val rawHttpFactory = OkHttpDataSource.Factory(liveClient).apply {
                        setUserAgent(userAgent)
                        if (targetHeaders.isNotEmpty()) {
                            setDefaultRequestProperties(targetHeaders)
                        }
                    }
                    val liveFactory = buildLiveDataSourceFactory(
                        context = appCtx,
                        rawHttpDataSourceFactory = rawHttpFactory,
                        fallbackFactory = rawHttpFactory,
                        targetUrl = targetUrl,
                        isHls = isHls,
                        targetHeaders = targetHeaders,
                        backupMirrors = stream.backupUrls,
                        resilientHttpClient = liveClient,
                        userAgent = userAgent
                    )

                    fun readPlaylistText(urlToFetch: String): Pair<String, String>? {
                        val ds = liveFactory.createDataSource()
                        return try {
                            ds.open(DataSpec.Builder().setUri(urlToFetch).build())
                            val finalUrl = ds.uri?.toString()?.takeIf { it.isNotBlank() } ?: urlToFetch
                            val out = java.io.ByteArrayOutputStream()
                            val buf = ByteArray(8 * 1024)
                            var total = 0
                            while (total < 1024 * 1024) {
                                val r = ds.read(buf, 0, buf.size)
                                if (r <= 0) break
                                out.write(buf, 0, r)
                                total += r
                            }
                            finalUrl to out.toString(Charsets.UTF_8.name())
                        } finally {
                            runCatching { ds.close() }
                        }
                    }

                    if (!isHls) {
                        val ds = liveFactory.createDataSource()
                        runCatching {
                            ds.open(DataSpec.Builder().setUri(targetUrl).build())
                            val buf = ByteArray(16 * 1024)
                            ds.read(buf, 0, buf.size)
                        }
                        runCatching { ds.close() }
                        return@withTimeoutOrNull
                    }

                    val (firstFinalUrl, firstBody) = runCatching { readPlaylistText(targetUrl) }.getOrNull()
                        ?: return@withTimeoutOrNull
                    currentCoroutineContext().ensureActive()

                    var mediaUrl = firstFinalUrl
                    var mediaBody = firstBody
                    if (mediaBody.contains("-STREAM-INF", ignoreCase = true)) {
                        val variantCandidates = parseMasterHlsVariants(mediaBody, mediaUrl)
                        if (variantCandidates.isNotEmpty()) {
                            val chosenVariantUrl = selectMasterVariantUrl(variantCandidates, preferredHeight)
                            if (chosenVariantUrl != null) {
                                val subPair = runCatching { readPlaylistText(chosenVariantUrl) }.getOrNull()
                                if (subPair != null) {
                                    mediaUrl = subPair.first
                                    mediaBody = subPair.second
                                }
                            }
                        }
                    }
                    currentCoroutineContext().ensureActive()

                    val parsedMediaUri = Uri.parse(mediaUrl)
                    val streamKey = "$cleanChannelId|${parsedMediaUri.path.orEmpty()}"
                    val httpUrl = runCatching { okhttp3.HttpUrl.Companion.run { mediaUrl.toHttpUrlOrNull() } }.getOrNull()
                    val processed = LiveHlsBufferInterceptor.normalizeLiveManifest(
                        rawManifest = mediaBody,
                        streamKey = streamKey,
                        baseUrl = httpUrl
                    )
                    val segsToWarm = processed.prefetchTargets.takeLast(2)
                    if (segsToWarm.isNotEmpty()) {
                        prefetchLiveSegmentsAsync(
                            context = appCtx,
                            segmentUrls = segsToWarm,
                            liveDataSourceFactory = liveFactory
                        )
                        activeLivePrefetchJob?.join()
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                // Best-effort Live prewarm
            }
        }
        activeLivePrewarmJob = job
        return job
    }

    private fun parseMasterHlsVariants(masterText: String, baseUrl: String): List<Pair<Int, String>> {
        val base = runCatching { okhttp3.HttpUrl.Companion.run { baseUrl.toHttpUrlOrNull() } }.getOrNull()
            ?: return emptyList()
        val lines = masterText.split(Regex("""\r?\n"""))
        val out = mutableListOf<Pair<Int, String>>()
        var pendingHeight = -1
        for (raw in lines) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#EXT-X-STREAM-INF", ignoreCase = true)) {
                val resMatch = Regex("""RESOLUTION=\d+x(\d+)""", RegexOption.IGNORE_CASE).find(line)
                pendingHeight = resMatch?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            } else if (!line.startsWith("#") && pendingHeight >= 0) {
                val resolved = base.resolve(line)?.toString()?.trim().orEmpty()
                if (resolved.isNotEmpty()) {
                    out += pendingHeight to resolved
                }
                pendingHeight = -1
            }
        }
        return out
    }

    private fun selectMasterVariantUrl(variants: List<Pair<Int, String>>, preferredHeight: Int): String? {
        if (variants.isEmpty()) return null
        if (preferredHeight <= 0) return variants.maxByOrNull { it.first }?.second ?: variants.first().second
        val sorted = variants.sortedBy { it.first }
        return sorted.lastOrNull { it.first in 1..preferredHeight }?.second
            ?: sorted.firstOrNull { it.first > preferredHeight }?.second
            ?: variants.first().second
    }

    private suspend fun prewarmSingleVod(
        context: Context?,
        mediaId: String,
        episodeId: String?,
        preferredHeight: Int,
        preferredAudioLanguage: String,
        resumePositionMs: Long = 0L,
        estimatedDurationMs: Long = 0L,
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
            val backupMirrors = if (targetUrl == stream.url) stream.backupUrls else emptyList()
            val orderedMirrors = VodResilientDataSourceFactory.buildOrderedMirrors(
                primaryUrl = targetUrl,
                primaryHeaders = targetHeaders,
                backupUrls = backupMirrors
            )
            val httpFactory: DataSource.Factory = if (YouTubeStrategyHealth.isYouTubeProgressiveCdnUrl(targetUrl) || orderedMirrors.isEmpty()) {
                OkHttpDataSource.Factory(httpClient).apply {
                    setUserAgent(userAgent)
                    if (targetHeaders.isNotEmpty()) {
                        setDefaultRequestProperties(targetHeaders)
                    }
                }
            } else {
                VodResilientDataSourceFactory(
                    mirrors = orderedMirrors,
                    endpointFactoryProvider = { mirror ->
                        val mUa = mirror.headers.entries
                            .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
                            ?: userAgent
                        OkHttpDataSource.Factory(httpClient).apply {
                            setUserAgent(mUa)
                            if (mirror.headers.isNotEmpty()) {
                                setDefaultRequestProperties(mirror.headers)
                            }
                        }
                    }
                )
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
                // For Continue Watching titles with saved timestamp, also cache ~1.5 MB near estimated byte offset
                if (resumePositionMs > 15_000L &&
                    estimatedDurationMs > 30_000L &&
                    totalLengthBytes > 8L * 1024L * 1024L &&
                    resumePositionMs < estimatedDurationMs - 15_000L
                ) {
                    currentCoroutineContext().ensureActive()
                    val ratio = (resumePositionMs.toDouble() / estimatedDurationMs.toDouble()).coerceIn(0.01, 0.98)
                    val approxStart = ((totalLengthBytes.toDouble() * ratio).toLong() - PREWARM_RESUME_BACKTRACK_BYTES)
                        .coerceIn(PREWARM_RANGE_END_BYTE + 1L, (totalLengthBytes - PREWARM_TAIL_BYTES - 1L).coerceAtLeast(0L))
                    val approxLen = minOf(PREWARM_RESUME_WINDOW_BYTES, (totalLengthBytes - approxStart).coerceAtLeast(0L))
                    if (approxLen > 65_536L) {
                        val resumeDs = dataSourceFactory.createDataSource()
                        val resumeSpec = DataSpec.Builder()
                            .setUri(targetUrl)
                            .setPosition(approxStart)
                            .setLength(approxLen)
                            .build()
                        runCatching {
                            try {
                                resumeDs.open(resumeSpec)
                                val buf = ByteArray(16 * 1024)
                                var resumeRead = 0L
                                while (resumeRead < approxLen) {
                                    currentCoroutineContext().ensureActive()
                                    val r = resumeDs.read(buf, 0, buf.size)
                                    if (r <= 0) break
                                    resumeRead += r.toLong()
                                }
                            } finally {
                                runCatching { resumeDs.close() }
                            }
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
     * Resolves and pre-warms DNS, HTTP/1.1 keep-alive TLS socket, and head/moov/resume bytes in [SimpleCache]
     * while the user browses [VodDetailScreen].
     */
    fun prewarmVodStreamAsync(
        context: Context,
        mediaId: String,
        episodeId: String?,
        preferredHeight: Int,
        preferredAudioLanguage: String,
        resumePositionMs: Long = 0L,
        estimatedDurationMs: Long = 0L,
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
                        resumePositionMs = resumePositionMs,
                        estimatedDurationMs = estimatedDurationMs,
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
     * Batch-prewarms all "Continuar viendo" VOD entries concurrently (bounded) during the splash
     * loader so resuming directly from Home hits a resolved stream, cached head/moov/resume bytes, and warm socket.
     */
    fun startBatchPrewarmAsync(
        context: Context,
        candidates: List<PrewarmCandidate>,
        maxConcurrency: Int = if (BuildConfig.IS_MOBILE) 5 else 4,
        perItemTimeoutMs: Long = 8_000L,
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
                                        resumePositionMs = candidate.resumePositionMs,
                                        estimatedDurationMs = candidate.estimatedDurationMs,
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
}
