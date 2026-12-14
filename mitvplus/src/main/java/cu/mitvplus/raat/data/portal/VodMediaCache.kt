package cu.mitvplus.raat.data.portal

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import cu.mitvplus.raat.BuildConfig
import cu.mitvplus.raat.data.model.ResolvedStream
import cu.mitvplus.raat.ui.screens.VodSubtitleSupport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Provides:
 * 1. Singleton sparse-range [SimpleCache] + [CacheDataSource.Factory] for instant back-seeks,
 *    resume head/moov reads, and resilience against Starlink Mini micro-handovers.
 * 2. Short-TTL resolved stream cache & single-flight background pre-warmer triggered when opening
 *    VOD details so pressing Play / Resume hits a warm DNS+TLS socket without poisoning cache metadata.
 */
@OptIn(UnstableApi::class)
object VodMediaCache {

    private const val RESOLVED_TTL_MS = 15L * 60_000L
    private const val MAX_RESOLVED_ENTRIES = 64
    private const val PREWARM_RANGE_END_BYTE = 32_767L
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
    private val prewarmScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var activePrewarmJob: Job? = null

    @Volatile
    private var activePrewarmKey: String? = null

    @Volatile
    private var activeBatchPrewarmJob: Job? = null

    @Volatile
    private var activeLivePrewarmJob: Job? = null

    @Volatile
    private var activeLivePrewarmChannelId: String? = null

    @Volatile
    private var simpleCache: SimpleCache? = null

    @Volatile
    private var cacheInitAttempted: Boolean = false

    private val cacheLock = Any()

    private fun resolutionKey(
        mediaId: String,
        episodeId: String?,
        preferredHeight: Int
    ): String = "${mediaId.trim()}|${episodeId.orEmpty().trim()}|$preferredHeight"

    fun getCachedResolvedStream(
        mediaId: String,
        episodeId: String?,
        preferredHeight: Int,
        trackIndex: Int?,
        force: Boolean
    ): ResolvedStream? {
        if (force || trackIndex != null) return null
        val key = resolutionKey(mediaId, episodeId, preferredHeight)
        val entry = resolutionCache[key] ?: return null
        if (System.currentTimeMillis() - entry.resolvedAtMs > RESOLVED_TTL_MS) {
            resolutionCache.remove(key)
            return null
        }
        return entry.stream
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

    /**
     * Wraps [httpDataSourceFactory] in an LRU sparse-range [CacheDataSource.Factory] for remote
     * progressive VOD streams while bypassing cache for local `file://` / `content://` and `.m3u8` HLS manifests.
     */
    fun buildVodDataSourceFactory(
        context: Context,
        httpDataSourceFactory: DataSource.Factory,
        targetUrl: String
    ): DataSource.Factory {
        val defaultUpstream = DefaultDataSource.Factory(context, httpDataSourceFactory)
        val isLocalOrHls = targetUrl.startsWith("file://", ignoreCase = true) ||
            targetUrl.startsWith("content://", ignoreCase = true) ||
            targetUrl.contains(".m3u8", ignoreCase = true)
        if (isLocalOrHls) return defaultUpstream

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

    fun cancelPrewarm(keepLiveChannelId: String? = null) {
        activePrewarmJob?.cancel()
        activePrewarmJob = null
        activePrewarmKey = null
        activeBatchPrewarmJob?.cancel()
        activeBatchPrewarmJob = null
        if (keepLiveChannelId == null || activeLivePrewarmChannelId != keepLiveChannelId) {
            activeLivePrewarmJob?.cancel()
            activeLivePrewarmJob = null
            activeLivePrewarmChannelId = null
        }
    }

    private suspend fun prewarmSingleVod(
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
        val stream = cached ?: resolveBlock().getOrNull()?.also { resolved ->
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

        val reqBuilder = Request.Builder()
            .url(targetUrl)
            .get()
            .header("User-Agent", userAgent)
        if (!targetUrl.contains(".m3u8", ignoreCase = true)) {
            reqBuilder.header("Range", "bytes=0-$PREWARM_RANGE_END_BYTE")
        }
        targetHeaders.forEach { (hKey, hVal) ->
            if (!hKey.equals("User-Agent", ignoreCase = true) && hVal.isNotBlank()) {
                reqBuilder.header(hKey, hVal)
            }
        }
        DnsXResolver.executeCancellable(httpClient, reqBuilder.build()).use { resp ->
            if (resp.isSuccessful && !targetUrl.contains(".m3u8", ignoreCase = true)) {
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
     * Resolves and pre-warms DNS and the HTTP/1.1 keep-alive TLS socket while the user browses
     * [VodDetailScreen], without writing bounded range responses into [SimpleCache].
     */
    fun prewarmVodStreamAsync(
        @Suppress("UNUSED_PARAMETER") context: Context,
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
        activePrewarmJob = prewarmScope.launch {
            try {
                prewarmSingleVod(
                    mediaId = mediaId,
                    episodeId = episodeId,
                    preferredHeight = preferredHeight,
                    preferredAudioLanguage = preferredAudioLanguage,
                    resolveBlock = resolveBlock
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                // Best-effort prewarm; playback path will handle real errors cleanly
            }
        }
    }

    /**
     * Batch-prewarms all "Continuar viendo" VOD entries concurrently (bounded) during the splash
     * loader so resuming directly from Home hits a resolved stream and warm DNS/TLS socket.
     */
    fun startBatchPrewarmAsync(
        context: Context,
        candidates: List<PrewarmCandidate>,
        maxConcurrency: Int = if (BuildConfig.IS_MOBILE) 5 else 4,
        perItemTimeoutMs: Long = 6_000L,
        onPrepare: (suspend () -> Unit)? = null
    ): Job {
        activeBatchPrewarmJob?.cancel()
        val job = prewarmScope.launch {
            runCatching { getOrCreateCache(context) }
            if (onPrepare != null) {
                try {
                    onPrepare()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                }
            }
            if (candidates.isEmpty()) return@launch
            val semaphore = kotlinx.coroutines.sync.Semaphore(maxConcurrency.coerceIn(1, 8))
            kotlinx.coroutines.coroutineScope {
                candidates.map { candidate ->
                    launch {
                        try {
                            semaphore.withPermit {
                                kotlinx.coroutines.withTimeoutOrNull(perItemTimeoutMs) {
                                    prewarmSingleVod(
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
