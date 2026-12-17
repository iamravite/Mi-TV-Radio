package cu.mitvplus.raat.data

import cu.mitvplus.raat.data.model.HomeTab
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.MediaKind
import cu.mitvplus.raat.data.youtube.YouTubeChannelSubscription
import cu.mitvplus.raat.data.youtube.YouTubeFilter
import cu.mitvplus.raat.data.youtube.YouTubeVideoItem
import java.util.Calendar
import java.util.TimeZone

object NovedadesRailBuilder {

    private val RELEASE_RAIL_HINT_REGEX = Regex(
        """(estreno|teatral|cartelera|novedad|reciente|nuevo|2026)""",
        RegexOption.IGNORE_CASE
    )
    private val CLASSIC_RAIL_HINT_REGEX = Regex(
        """(cl[áa]sic|retro|vintage|antigu)""",
        RegexOption.IGNORE_CASE
    )
    private val TRAILER_HINT_REGEX = Regex(
        """^\s*\(?\s*tr[áa]iler\b""",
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
        val currentYear = resolveCurrentYear(nowMs)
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

        // 2. VOD categories — strictly 1 latest current-year release per category:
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
            pickLatestReleases(
                pool = pool,
                count = 1,
                currentYear = currentYear,
                excludeIds = seenIds
            ).forEach { item ->
                if (seenIds.add(item.id)) {
                    result += item
                }
            }
        }

        return result
    }

    private fun resolveCurrentYear(nowMs: Long): Int {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("America/Havana")).apply {
            timeInMillis = nowMs
        }
        return cal.get(Calendar.YEAR).coerceAtLeast(2026)
    }

    private fun filterSafeVod(items: List<MediaItem>): List<MediaItem> {
        if (items.isEmpty()) return emptyList()
        return items.filter { item ->
            !item.isYouTube &&
                !item.isAdultContent &&
                !isTrailerItem(item) &&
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
        currentYear: Int,
        excludeIds: Set<String>
    ): List<MediaItem> {
        if (pool.isEmpty() || count <= 0) return emptyList()
        val eligible = pool.asSequence()
            .withIndex()
            .filter { (_, item) ->
                item.id !in excludeIds &&
                    !isClassicRailItem(item) &&
                    (item.year <= 0 || item.year >= currentYear - 1 || item.is2026Release)
            }
            .sortedWith(
                compareByDescending<IndexedValue<MediaItem>> { (_, item) ->
                    releaseTier(item, currentYear)
                }.thenByDescending { (_, item) ->
                    effectiveReleaseYear(item, currentYear)
                }.thenByDescending { (_, item) ->
                    if (item.year >= currentYear) 1 else 0
                }.thenByDescending { (_, item) ->
                    if (isReleaseRailItem(item, currentYear)) 1 else 0
                }.thenByDescending { (_, item) ->
                    if (item.posterUrl.isNotBlank() || item.backdropUrl.isNotBlank()) 1 else 0
                }.thenByDescending { (_, item) ->
                    if (item.rating.isFinite()) item.rating else 0.0
                }.thenBy { (idx, _) ->
                    idx
                }
            )
            .map { it.value }
            .distinctBy { it.id }
            .take(count)
            .toList()
        return eligible
    }

    private fun releaseTier(item: MediaItem, currentYear: Int): Int {
        val effYear = effectiveReleaseYear(item, currentYear)
        return when {
            effYear >= currentYear -> 3
            effYear == currentYear - 1 -> 2
            item.year <= 0 -> 1
            else -> 0
        }
    }

    private fun effectiveReleaseYear(item: MediaItem, currentYear: Int): Int {
        val raw = item.year.coerceAtLeast(0)
        return if (item.is2026Release && raw < currentYear) currentYear else raw
    }

    private fun isReleaseRailItem(item: MediaItem, currentYear: Int): Boolean {
        if (item.is2026Release) return true
        val yearStr = currentYear.toString()
        return item.effectiveRailNames.any {
            RELEASE_RAIL_HINT_REGEX.containsMatchIn(it) || it.contains(yearStr)
        }
    }

    private fun isClassicRailItem(item: MediaItem): Boolean {
        return item.effectiveRailNames.any { CLASSIC_RAIL_HINT_REGEX.containsMatchIn(it) }
    }

    private fun isTrailerItem(item: MediaItem): Boolean {
        if (TRAILER_HINT_REGEX.containsMatchIn(item.title)) return true
        return item.effectiveRailNames.any {
            it.equals("Tráiler", ignoreCase = true) || it.equals("Trailer", ignoreCase = true)
        }
    }
}
