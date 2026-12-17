package cu.mitvplus.raat.data

import cu.mitvplus.raat.data.model.HomeTab
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.MediaKind
import cu.mitvplus.raat.data.youtube.YouTubeChannelSubscription
import cu.mitvplus.raat.data.youtube.YouTubeFilter
import cu.mitvplus.raat.data.youtube.YouTubeVideoItem

object NovedadesRailBuilder {

    private val RELEASE_RAIL_HINT_REGEX = Regex(
        """(estreno|teatral|cartelera|novedad|reciente|nuevo|2026)""",
        RegexOption.IGNORE_CASE
    )

    fun badgeForItem(item: MediaItem): String = when {
        item.isYouTubeLive -> "YT VIVO"
        item.isYouTube -> "YouTube"
        item.kind == MediaKind.ANIME || HomeTab.ANIME in item.sections -> "Anime"
        item.kind == MediaKind.KIDS || HomeTab.KIDS in item.sections -> "Animado"
        item.kind == MediaKind.NOVELA ||
            HomeTab.NOVELAS in item.sections ||
            M3uAndCatalogParser.isNovelaCandidate(item) -> "Novela"
        item.isSeriesLike || item.kind == MediaKind.SERIES || HomeTab.SERIES in item.sections -> "Serie"
        else -> "Película"
    }

    fun build(
        youtubeSubscriptions: List<YouTubeChannelSubscription>,
        youtubeVideos: List<YouTubeVideoItem>,
        allVodItems: List<MediaItem>,
        vodByTab: Map<HomeTab, List<MediaItem>> = emptyMap(),
        nowMs: Long = System.currentTimeMillis()
    ): List<MediaItem> {
        val result = mutableListOf<MediaItem>()
        val seenIds = HashSet<String>()

        // 1. Priority #1: YouTube — strictly 1 latest video per subscribed channel
        if (youtubeSubscriptions.isNotEmpty() && youtubeVideos.isNotEmpty()) {
            val sortedYt = youtubeVideos.sortedWith(
                compareByDescending<YouTubeVideoItem> { YouTubeFilter.effectivePublishedTimestampMs(it, nowMs) }
                    .thenByDescending { if (it.isLive) 1 else 0 }
            )
            val perChannelLatest = mutableListOf<YouTubeVideoItem>()
            val pickedVideoIds = HashSet<String>()
            for (sub in youtubeSubscriptions) {
                val match = sortedYt.firstOrNull { video ->
                    video.videoId.isNotBlank() &&
                        video.videoId !in pickedVideoIds &&
                        (sub.matches(video.channelId, video.channelHandle, video.channelName) ||
                            (sub.name.isNotBlank() &&
                                sub.name.trim().equals(video.channelName.trim(), ignoreCase = true)))
                }
                if (match != null) {
                    pickedVideoIds += match.videoId
                    perChannelLatest += match
                }
            }
            perChannelLatest
                .sortedWith(
                    compareByDescending<YouTubeVideoItem> { YouTubeFilter.effectivePublishedTimestampMs(it, nowMs) }
                        .thenByDescending { if (it.isLive) 1 else 0 }
                )
                .forEach { video ->
                    val media = video.toMediaItem(railName = "Novedades")
                    if (seenIds.add(media.id)) {
                        result += media
                    }
                }
        }

        // 2. VOD categories — 2 latest releases of the year per category:
        //    Películas, Series, Animados, Animes, Novelas
        val safeCombined = filterSafeVod(allVodItems)

        fun poolFor(
            tab: HomeTab,
            primaryPredicate: (MediaItem) -> Boolean,
            fallbackPredicate: ((MediaItem) -> Boolean)? = null
        ): List<MediaItem> {
            val tabItems = filterSafeVod(vodByTab[tab].orEmpty())
            val merged = if (tabItems.isNotEmpty()) {
                (tabItems + safeCombined).distinctBy { it.id }
            } else {
                safeCombined
            }
            val primary = merged.filter(primaryPredicate)
            return if (primary.isNotEmpty() || fallbackPredicate == null) {
                primary
            } else {
                merged.filter(fallbackPredicate)
            }
        }

        val moviesPool = poolFor(
            tab = HomeTab.MOVIES,
            primaryPredicate = { item ->
                !item.isSeriesLike &&
                    item.kind == MediaKind.MOVIE &&
                    HomeTab.KIDS !in item.sections &&
                    HomeTab.ANIME !in item.sections &&
                    HomeTab.NOVELAS !in item.sections
            },
            fallbackPredicate = { item ->
                !item.isSeriesLike && item.kind == MediaKind.MOVIE
            }
        )

        val seriesPool = poolFor(
            tab = HomeTab.SERIES,
            primaryPredicate = { item ->
                item.kind != MediaKind.ANIME &&
                    item.kind != MediaKind.KIDS &&
                    item.kind != MediaKind.NOVELA &&
                    HomeTab.ANIME !in item.sections &&
                    HomeTab.KIDS !in item.sections &&
                    !M3uAndCatalogParser.isNovelaCandidate(item) &&
                    (item.kind == MediaKind.SERIES || HomeTab.SERIES in item.sections)
            },
            fallbackPredicate = { item ->
                item.isSeriesLike &&
                    item.kind != MediaKind.ANIME &&
                    item.kind != MediaKind.KIDS &&
                    !M3uAndCatalogParser.isNovelaCandidate(item)
            }
        )

        val kidsPool = poolFor(
            tab = HomeTab.KIDS,
            primaryPredicate = { item ->
                item.kind == MediaKind.KIDS || HomeTab.KIDS in item.sections
            }
        )

        val animePool = poolFor(
            tab = HomeTab.ANIME,
            primaryPredicate = { item ->
                item.kind == MediaKind.ANIME || HomeTab.ANIME in item.sections
            }
        )

        val novelasPool = poolFor(
            tab = HomeTab.NOVELAS,
            primaryPredicate = { item ->
                item.kind == MediaKind.NOVELA ||
                    HomeTab.NOVELAS in item.sections ||
                    M3uAndCatalogParser.isNovelaCandidate(item)
            }
        )

        val categoryPools = listOf(moviesPool, seriesPool, kidsPool, animePool, novelasPool)
        for (pool in categoryPools) {
            pickLatestReleases(pool, count = 2, excludeIds = seenIds).forEach { item ->
                if (seenIds.add(item.id)) {
                    result += item
                }
            }
        }

        return result
    }

    private fun filterSafeVod(items: List<MediaItem>): List<MediaItem> {
        if (items.isEmpty()) return emptyList()
        return items.filter { item ->
            !item.isYouTube &&
                !item.isAdultContent &&
                !M3uAndCatalogParser.isProhibitedAdultEntry(
                    item.title,
                    item.alias,
                    item.railName,
                    item.genres.joinToString(" ")
                )
        }
    }

    private fun pickLatestReleases(
        pool: List<MediaItem>,
        count: Int,
        excludeIds: Set<String>
    ): List<MediaItem> {
        if (pool.isEmpty() || count <= 0) return emptyList()
        return pool.asSequence()
            .withIndex()
            .filter { (_, item) -> item.id !in excludeIds }
            .sortedWith(
                compareByDescending<IndexedValue<MediaItem>> { (_, item) ->
                    effectiveReleaseYear(item)
                }.thenByDescending { (_, item) ->
                    if (isReleaseRailItem(item)) 1 else 0
                }.thenByDescending { (_, item) ->
                    if (item.posterUrl.isNotBlank() || item.backdropUrl.isNotBlank()) 1 else 0
                }.thenBy { (idx, _) ->
                    idx
                }
            )
            .map { it.value }
            .distinctBy { it.id }
            .take(count)
            .toList()
    }

    private fun effectiveReleaseYear(item: MediaItem): Int {
        val raw = item.year.coerceAtLeast(0)
        return if (item.is2026Release && raw < 2026) 2026 else raw
    }

    private fun isReleaseRailItem(item: MediaItem): Boolean {
        if (item.is2026Release) return true
        return item.effectiveRailNames.any { RELEASE_RAIL_HINT_REGEX.containsMatchIn(it) }
    }
}
