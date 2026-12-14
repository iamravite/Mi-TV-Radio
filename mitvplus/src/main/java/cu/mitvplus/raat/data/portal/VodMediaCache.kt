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
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import cu.mitvplus.raat.BuildConfig
import cu.mitvplus.raat.data.model.ResolvedStream
import cu.mitvplus.raat.ui.screens.VodSubtitleSupport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Provides:
 * 1. Singleton sparse-range [SimpleCache] + [CacheDataSource.Factory] for instant back-seeks,
 *    resume head/moov reads, and resilience against Starlink Mini micro-handovers.
 * 2. Short-TTL resolved stream cache & single-flight background pre-warmer triggered when opening
 *    VOD details so pressing Play / Resume hits a warm DNS+TLS socket and cached MP4 header.
 */
@OptIn(UnstableApi::class)
object VodMediaCache {

    private const val RESOLVED_TTL_MS = 60_000L
    private const val PREWARM_HEAD_BYTES = 384L * 1024L
    private const val FIRETV_MAX_CACHE_BYTES = 220L * 1024L * 1024L
    private const val MOBILE_MAX_CACHE_BYTES = 450L * 1024L * 1024L
    private const val MIN_REQUIRED_FREE_SPACE_BYTES = 96L * 1024L * 1024L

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
        val key = resolutionKey(mediaId, episodeId, preferredHeight)
        resolutionCache[key] = CachedResolution(System.currentTimeMillis(), stream)
        if (resolutionCache.size > 24) {
            val now = System.currentTimeMillis()
            resolutionCache.entries.removeIf { now - it.value.resolvedAtMs > RESOLVED_TTL_MS }
        }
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
                val cacheDir = File(appContext.cacheDir, "vod_media_cache")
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
     * progressive/HLS VOD streams while bypassing cache for local `file://` / `content://` items.
     */
    fun buildVodDataSourceFactory(
        context: Context,
        httpDataSourceFactory: DataSource.Factory,
        targetUrl: String
    ): DataSource.Factory {
        val defaultUpstream = DefaultDataSource.Factory(context, httpDataSourceFactory)
        val isLocal = targetUrl.startsWith("file://", ignoreCase = true) ||
            targetUrl.startsWith("content://", ignoreCase = true)
        if (isLocal) return defaultUpstream

        val cache = getOrCreateCache(context) ?: return defaultUpstream
        val cacheSinkFactory = CacheDataSink.Factory()
            .setCache(cache)
            .setFragmentSize(2L * 1024L * 1024L)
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

    fun cancelPrewarm() {
        activePrewarmJob?.cancel()
        activePrewarmJob = null
        activePrewarmKey = null
    }

    /**
     * Resolves and pre-warms DNS, TLS socket, and initial MP4/TS header bytes in [SimpleCache]
     * while the user is browsing [VodDetailScreen], without holding back active playback.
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
        activePrewarmJob = prewarmScope.launch {
            try {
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
                } ?: return@launch

                val (targetUrl, targetHeaders) = selectPreferredVariantUrlAndHeaders(
                    stream = stream,
                    preferredAudioLanguage = preferredAudioLanguage
                )
                if (targetUrl.isBlank() ||
                    targetUrl.startsWith("file://", ignoreCase = true) ||
                    targetUrl.startsWith("content://", ignoreCase = true)
                ) {
                    return@launch
                }

                val parsedUri = Uri.parse(targetUrl)
                parsedUri.host?.takeIf { it.isNotBlank() }?.let { host ->
                    runCatching { DnsXResolver.lookup(host) }
                }

                // Skip byte-range caching for .m3u8 manifests (they are short text playlists)
                if (targetUrl.contains(".m3u8", ignoreCase = true)) {
                    return@launch
                }

                val httpClient = DnsXResolver.playerVodStreamOkHttpClient()
                val userAgent = targetHeaders.entries
                    .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
                    ?: if (BuildConfig.IS_MOBILE) "MiTVPlus-Movil/${BuildConfig.VERSION_NAME}" else "MiTVPlus-TV/${BuildConfig.VERSION_NAME}"

                val httpFactory = OkHttpDataSource.Factory(httpClient).apply {
                    setUserAgent(userAgent)
                    if (targetHeaders.isNotEmpty()) {
                        setDefaultRequestProperties(targetHeaders)
                    }
                }
                val cacheFactory = buildVodDataSourceFactory(
                    context = context,
                    httpDataSourceFactory = httpFactory,
                    targetUrl = targetUrl
                )
                val ds = cacheFactory.createDataSource()
                try {
                    val dataSpec = DataSpec.Builder()
                        .setUri(parsedUri)
                        .setPosition(0L)
                        .setLength(PREWARM_HEAD_BYTES)
                        .build()
                    ds.open(dataSpec)
                    val buf = ByteArray(16 * 1024)
                    var remaining = PREWARM_HEAD_BYTES
                    while (remaining > 0L) {
                        val toRead = minOf(buf.size.toLong(), remaining).toInt()
                        val read = ds.read(buf, 0, toRead)
                        if (read == C.RESULT_END_OF_INPUT || read <= 0) break
                        remaining -= read.toLong()
                    }
                } finally {
                    runCatching { ds.close() }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                // Best-effort prewarm; playback path will handle real errors cleanly
            }
        }
    }
}
