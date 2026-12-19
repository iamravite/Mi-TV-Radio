package cu.mitvplus.raat.data.youtube

import cu.mitvplus.raat.data.PreferencesRepository
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.ResolvedStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

class YouTubeRepository(
    private val client: YouTubeInnerTubeClient = YouTubeInnerTubeClient(),
    private val preferencesRepository: PreferencesRepository? = null
) {
    private val channelFeedCache = ConcurrentHashMap<String, CachedChannelFeed>()
    private val streamCache = ConcurrentHashMap<String, CachedResolvedStream>()
    private val searchCache = ConcurrentHashMap<String, CachedSearchResult>()

    private data class CachedChannelFeed(
        val subscription: YouTubeChannelSubscription,
        val videos: List<YouTubeVideoItem>,
        val fetchedAtMs: Long
    )

    private data class CachedResolvedStream(
        val stream: ResolvedStream,
        val fetchedAtMs: Long
    )

    private data class CachedSearchResult(
        val videos: List<YouTubeVideoItem>,
        val fetchedAtMs: Long
    )

    suspend fun loadSubscribedFeed(
        subscriptions: List<YouTubeChannelSubscription>,
        forceRefresh: Boolean = false
    ): List<YouTubeVideoItem> = withContext(Dispatchers.IO) {
        if (subscriptions.isEmpty()) return@withContext emptyList()
        val now = System.currentTimeMillis()
        val gate = Semaphore(6)

        val channelResults = coroutineScope {
            subscriptions.map { sub ->
                async {
                    gate.withPermit {
                        val key = sub.stableKey.lowercase()
                        val cached = channelFeedCache[key]
                        if (!forceRefresh && cached != null &&
                            cu.mitvplus.raat.data.CatalogDiskCache.isFresh(cached.fetchedAtMs, now)
                        ) {
                            return@withPermit cached.videos
                        }
                        val fetchedPair = kotlinx.coroutines.withTimeoutOrNull(5_500L) {
                            runCatching { client.fetchChannelVideos(sub, maxVideos = 14) }.getOrNull()
                        }
                        if (fetchedPair == null) {
                            return@withPermit cached?.videos.orEmpty()
                        }
                        val (updatedSub, videos) = fetchedPair
                        if (updatedSub.channelId != sub.channelId ||
                            updatedSub.avatarUrl != sub.avatarUrl ||
                            updatedSub.name != sub.name
                        ) {
                            preferencesRepository?.updateYouTubeChannelMetadata(
                                handleOrKey = sub.stableKey,
                                resolvedChannelId = updatedSub.channelId,
                                resolvedName = updatedSub.name,
                                resolvedAvatarUrl = updatedSub.avatarUrl
                            )
                        }
                        val normalizedVideos = videos.map { v ->
                            v.copy(
                                channelId = v.channelId.ifBlank { updatedSub.channelId },
                                channelName = v.channelName.ifBlank { updatedSub.name },
                                channelHandle = v.channelHandle.ifBlank { updatedSub.normalizedHandle },
                                channelAvatarUrl = v.channelAvatarUrl.ifBlank { updatedSub.avatarUrl }
                            )
                        }
                        if (normalizedVideos.isNotEmpty() || cached == null) {
                            channelFeedCache[key] = CachedChannelFeed(
                                subscription = updatedSub,
                                videos = normalizedVideos,
                                fetchedAtMs = now
                            )
                        }
                        normalizedVideos.ifEmpty { cached?.videos.orEmpty() }
                    }
                }
            }.awaitAll()
        }

        // Order all videos strictly by publication recency (newest first) regardless of channel
        val deduped = linkedMapOf<String, YouTubeVideoItem>()
        channelResults.forEach { list ->
            list.forEach { item ->
                val existing = deduped[item.videoId]
                if (existing == null || item.publishedTimestampMs > existing.publishedTimestampMs) {
                    deduped[item.videoId] = item
                }
            }
        }
        deduped.values.sortedWith(
            compareByDescending<YouTubeVideoItem> { YouTubeFilter.effectivePublishedTimestampMs(it, now) }
                .thenByDescending { if (it.isLive) 1 else 0 }
        )
    }

    suspend fun searchVideos(query: String, limit: Int = 18): List<YouTubeVideoItem> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.length < 2) return@withContext emptyList()
        val key = clean.lowercase()
        val now = System.currentTimeMillis()
        searchCache[key]?.takeIf { (now - it.fetchedAtMs) < SEARCH_TTL_MS }?.let {
            return@withContext it.videos
        }
        val results = client.searchVideos(clean, limit = limit)
        if (results.isNotEmpty()) {
            searchCache[key] = CachedSearchResult(videos = results, fetchedAtMs = now)
        }
        results
    }

    suspend fun resolvePlayback(
        item: MediaItem,
        preferredHeight: Int,
        forceRefresh: Boolean = false,
        rotateStrategyOnBlock: Boolean = false
    ): ResolvedStream? = withContext(Dispatchers.IO) {
        val videoId = item.youtubeVideoId.ifBlank {
            item.id.removePrefix("yt_")
        }
        if (videoId.isBlank()) return@withContext null
        val now = System.currentTimeMillis()
        val cached = if (!forceRefresh && !rotateStrategyOnBlock) {
            streamCache[videoId]
                ?.takeIf { (now - it.fetchedAtMs) < STREAM_TTL_MS }
                ?.stream
                ?.takeUnless { stream ->
                    YouTubeStrategyHealth.isStreamUrlExpiredOrExpiringSoon(stream.url)
                }
        } else {
            streamCache.remove(videoId)
            null
        }
        if (cached != null) {
            val idx = pickIndex(cached.qualityVariants, preferredHeight)
            val chosen = cached.qualityVariants.getOrNull(idx)
            val chosenExpired = chosen != null && (
                YouTubeStrategyHealth.isStreamUrlExpiredOrExpiringSoon(chosen.streamUrl) ||
                    (!chosen.audioStreamUrl.isNullOrBlank() &&
                        YouTubeStrategyHealth.isStreamUrlExpiredOrExpiringSoon(chosen.audioStreamUrl))
                )
            if (!chosenExpired) {
                return@withContext if (chosen != null) {
                    cached.copy(
                        url = chosen.streamUrl,
                        headers = chosen.headers,
                        selectedTrackIndex = idx,
                        sourceLabel = if (cached.isYouTubeLive) "YouTube Live" else "YouTube ${chosen.label}"
                    )
                } else cached
            } else {
                streamCache.remove(videoId)
            }
        }
        val rotateOnFailure = forceRefresh || rotateStrategyOnBlock
        val resolved = client.resolvePlaybackStream(
            videoId = videoId,
            preferredHeight = preferredHeight,
            existingItem = item,
            rotateOnFailure = rotateOnFailure,
            preferSafeCodec = rotateStrategyOnBlock
        )
        if (resolved != null) {
            streamCache[videoId] = CachedResolvedStream(stream = resolved, fetchedAtMs = now)
        }
        resolved
    }

    fun reportPlaybackIssue(item: MediaItem, isHardBlock: Boolean = true) {
        val videoId = item.youtubeVideoId.ifBlank { item.id.removePrefix("yt_") }
        if (videoId.isBlank()) return
        streamCache.remove(videoId)
        YouTubeStrategyHealth.demoteLastStrategyForVideo(videoId, isHardBlock = isHardBlock)
    }

    suspend fun resolveDownloadFormats(item: MediaItem): List<YouTubeDownloadFormat> {
        val videoId = item.youtubeVideoId.ifBlank { item.id.removePrefix("yt_") }
        return client.resolveDownloadFormats(videoId)
    }

    fun invalidateChannelFeedCache(channelKey: String) {
        channelFeedCache.remove(channelKey.trim().lowercase())
    }

    private fun pickIndex(variants: List<cu.mitvplus.raat.data.model.StreamQualityVariant>, preferredHeight: Int): Int {
        if (variants.isEmpty() || preferredHeight <= 0) return 0
        val exact = variants.indexOfFirst { it.heightPx == preferredHeight }
        if (exact >= 0) return exact
        return variants.withIndex()
            .filter { it.value.heightPx in 1..preferredHeight }
            .maxByOrNull { it.value.heightPx }?.index
            ?: variants.withIndex().minByOrNull { kotlin.math.abs(it.value.heightPx - preferredHeight) }?.index
            ?: 0
    }

    companion object {
        private const val SEARCH_TTL_MS = 5 * 60_000L
        private const val STREAM_TTL_MS = 30 * 60_000L
    }
}
