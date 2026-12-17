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
        """(estreno|teatral|cartelera|novedad|reciente|nuevo|actualiz|2026)""",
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
    private val ANIMATION_OR_KIDS_GENRE_REGEX = Regex(
        """(?:^|[^\p{L}\p{N}_])(animation|animaci[oó]n|animado|animada|anime|cartoon|infantil|kids|dibujos)(?=$|[^\p{L}\p{N}_])""",
        RegexOption.IGNORE_CASE
    )
    private val ANIMATION_OR_KIDS_RAIL_REGEX = Regex(
        """(animaci[oó]n|animado|animada|anime|infantil|kids|cartoon)""",
        RegexOption.IGNORE_CASE
    )
    private val ANIME_HINT_REGEX = Regex(
        """(?:^|[^\p{L}\p{N}_])anime(?=$|[^\p{L}\p{N}_])""",
        RegexOption.IGNORE_CASE
    )
    private val KIDS_HINT_REGEX = Regex(
        """(?:^|[^\p{L}\p{N}_])(infantil|kids|dibujos|preescolar)(?=$|[^\p{L}\p{N}_])""",
        RegexOption.IGNORE_CASE
    )
    private val FAMILY_OR_KIDS_HINT_REGEX = Regex(
        """(?:^|[^\p{L}\p{N}_])(family|familia|infantil|kids|niñ[oa]s?|dibujos|preescolar)(?=$|[^\p{L}\p{N}_])""",
        RegexOption.IGNORE_CASE
    )
    private val JAPAN_COUNTRY_REGEX = Regex(
        """(?:^|[^\p{L}\p{N}_])(jap[oó]n|japan|jp)(?=$|[^\p{L}\p{N}_])""",
        RegexOption.IGNORE_CASE
    )

    fun badgeForItem(item: MediaItem): String = when {
        item.isYouTubeLive -> "YT VIVO"
        item.isYouTube -> "YouTube"
        isAnimeItem(item) -> "Anime"
        isKidsItem(item) -> "Animado"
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

        // 2. VOD categories — strictly 1 latest published current-year (2026) release per category:
        //    Película (no animation), Serie/Show (no animation; considers latest season year),
        //    Película Kids, Anime, Novela.
        val safeCombined = filterSafeVod(allVodItems)

        fun mergedSourceFor(vararg tabs: HomeTab): List<MediaItem> {
            val tabItems = tabs.flatMap { tab -> filterSafeVod(vodByTab[tab].orEmpty()) }
            return if (tabItems.isNotEmpty()) {
                (tabItems + safeCombined).distinctBy { it.id }
            } else {
                safeCombined
            }
        }

        val moviesSource = mergedSourceFor(HomeTab.MOVIES)
        val moviesPool = moviesSource.filter { item ->
            !item.isSeriesLike &&
                !M3uAndCatalogParser.hasExplicitSeasonOrEpisodeMarker(item.title) &&
                item.kind == MediaKind.MOVIE &&
                !isAnimationOrCartoonOrAnime(item) &&
                !M3uAndCatalogParser.isNovelaCandidate(item)
        }

        val seriesSource = mergedSourceFor(HomeTab.SERIES)
        val seriesPool = seriesSource.filter { item ->
            (item.isSeriesLike || item.kind == MediaKind.SERIES || HomeTab.SERIES in item.sections) &&
                !isAnimationOrCartoonOrAnime(item) &&
                !M3uAndCatalogParser.isNovelaCandidate(item)
        }

        val kidsSource = mergedSourceFor(HomeTab.KIDS, HomeTab.MOVIES)
        val kidsMoviesPool = kidsSource.filter { item ->
            !item.isSeriesLike &&
                !M3uAndCatalogParser.hasExplicitSeasonOrEpisodeMarker(item.title) &&
                !isAnimeItem(item) &&
                !M3uAndCatalogParser.isNovelaCandidate(item) &&
                (isKidsItem(item) || (isAnimationGenreOrRail(item) && isFamilyOrKidsHint(item)))
        }

        val animeSource = mergedSourceFor(HomeTab.ANIME, HomeTab.SERIES, HomeTab.MOVIES)
        val animePool = animeSource.filter { item ->
            isAnimeItem(item) &&
                !M3uAndCatalogParser.isNovelaCandidate(item)
        }

        val novelasSource = mergedSourceFor(HomeTab.NOVELAS, HomeTab.SERIES)
        val novelasPool = novelasSource.filter { item ->
            item.kind == MediaKind.NOVELA ||
                HomeTab.NOVELAS in item.sections ||
                M3uAndCatalogParser.isNovelaCandidate(item)
        }

        val categoryConfigs = listOf(
            CategoryPickConfig(pool = moviesPool, preferKidsTab = false),
            CategoryPickConfig(pool = seriesPool, preferKidsTab = false),
            CategoryPickConfig(pool = kidsMoviesPool, preferKidsTab = true),
            CategoryPickConfig(pool = animePool, preferKidsTab = false),
            CategoryPickConfig(pool = novelasPool, preferKidsTab = false)
        )

        for (config in categoryConfigs) {
            pickLatestReleases(
                pool = config.pool,
                count = 1,
                currentYear = currentYear,
                excludeIds = seenIds,
                preferKidsTab = config.preferKidsTab
            ).forEach { item ->
                if (seenIds.add(item.id)) {
                    result += item
                }
            }
        }

        return result
    }

    private data class CategoryPickConfig(
        val pool: List<MediaItem>,
        val preferKidsTab: Boolean
    )

    private fun isAnimeItem(item: MediaItem): Boolean {
        val isNonAnimeCartoon = M3uAndCatalogParser.isNonAnimeFamilyCartoon(item.title)
        if (isNonAnimeCartoon) return false
        if (item.kind == MediaKind.ANIME || HomeTab.ANIME in item.sections) return true
        if (item.genres.any { ANIME_HINT_REGEX.containsMatchIn(it) }) return true
        if (item.effectiveRailNames.any { ANIME_HINT_REGEX.containsMatchIn(it) }) return true
        if (isAnimationGenreOrRail(item) && item.country.isNotBlank() && JAPAN_COUNTRY_REGEX.containsMatchIn(item.country)) {
            return true
        }
        return false
    }

    private fun isKidsItem(item: MediaItem): Boolean {
        if (isAnimeItem(item)) return false
        if (item.kind == MediaKind.KIDS || HomeTab.KIDS in item.sections) return true
        if (item.genres.any { KIDS_HINT_REGEX.containsMatchIn(it) }) return true
        if (item.effectiveRailNames.any { KIDS_HINT_REGEX.containsMatchIn(it) }) return true
        return false
    }

    private fun isAnimationGenreOrRail(item: MediaItem): Boolean {
        return item.genres.any { ANIMATION_OR_KIDS_GENRE_REGEX.containsMatchIn(it) } ||
            item.effectiveRailNames.any { ANIMATION_OR_KIDS_RAIL_REGEX.containsMatchIn(it) }
    }

    private fun isFamilyOrKidsHint(item: MediaItem): Boolean {
        return item.genres.any { FAMILY_OR_KIDS_HINT_REGEX.containsMatchIn(it) } ||
            item.effectiveRailNames.any { FAMILY_OR_KIDS_HINT_REGEX.containsMatchIn(it) } ||
            M3uAndCatalogParser.isNonAnimeFamilyCartoon(item.title)
    }

    private fun isAnimationOrCartoonOrAnime(item: MediaItem): Boolean {
        if (item.kind == MediaKind.ANIME || item.kind == MediaKind.KIDS) return true
        if (HomeTab.ANIME in item.sections || HomeTab.KIDS in item.sections) return true
        if (isAnimationGenreOrRail(item)) return true
        return false
    }

    private fun resolveCurrentYear(nowMs: Long): Int {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("America/Havana")).apply {
            timeInMillis = nowMs
        }
        return cal.get(Calendar.YEAR).coerceAtLeast(2026)
    }

    private fun yearFromTimestampMs(ms: Long): Int {
        if (ms <= 0L) return 0
        val cal = Calendar.getInstance(TimeZone.getTimeZone("America/Havana")).apply {
            timeInMillis = ms
        }
        return cal.get(Calendar.YEAR).takeIf { it in 1900..2100 } ?: 0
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
        excludeIds: Set<String>,
        preferKidsTab: Boolean = false
    ): List<MediaItem> {
        if (pool.isEmpty() || count <= 0) return emptyList()
        return pool.asSequence()
            .withIndex()
            .filter { (_, item) ->
                item.id !in excludeIds &&
                    !isClassicRailItem(item) &&
                    releaseTier(item, currentYear) >= 1
            }
            .sortedWith(
                compareByDescending<IndexedValue<MediaItem>> { (_, item) ->
                    releaseTier(item, currentYear)
                }.thenByDescending { (_, item) ->
                    effectivePublishedTimestampMs(item, currentYear)
                }.thenByDescending { (_, item) ->
                    if (preferKidsTab && (item.kind == MediaKind.KIDS || HomeTab.KIDS in item.sections)) 1 else 0
                }.thenByDescending { (_, item) ->
                    effectiveReleaseYear(item, currentYear)
                }.thenByDescending { (_, item) ->
                    if (isExplicitReleaseRailItem(item, currentYear)) 1 else 0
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

    private fun releaseTier(item: MediaItem, currentYear: Int): Int {
        val effYear = effectiveReleaseYear(item, currentYear)
        val catalogPubYear = yearFromTimestampMs(item.catalogPublishedAtMs)
        return when {
            effYear >= currentYear -> 4
            item.isSeriesLike && item.seasons.isEmpty() && catalogPubYear >= currentYear -> 3
            effYear == currentYear - 1 -> 2
            effYear <= 0 -> 1
            else -> 0
        }
    }

    private fun effectiveReleaseYear(item: MediaItem, currentYear: Int): Int {
        val latestSeasonYear = item.seasons.maxOfOrNull { it.year } ?: 0
        val releaseTsYear = yearFromTimestampMs(item.releaseDateMs)
        val baseYear = maxOf(item.year.coerceAtLeast(0), latestSeasonYear, releaseTsYear)
        return if ((item.is2026Release || hasCurrentYearRail(item, currentYear)) && baseYear < currentYear) {
            currentYear
        } else {
            baseYear
        }
    }

    private fun effectivePublishedTimestampMs(item: MediaItem, currentYear: Int): Long {
        val releaseInCurrentYear = if (yearFromTimestampMs(item.releaseDateMs) >= currentYear) {
            item.releaseDateMs
        } else {
            0L
        }
        val catalogInCurrentYear = if (yearFromTimestampMs(item.catalogPublishedAtMs) >= currentYear) {
            item.catalogPublishedAtMs
        } else {
            0L
        }
        return when {
            catalogInCurrentYear > 0L || releaseInCurrentYear > 0L -> maxOf(catalogInCurrentYear, releaseInCurrentYear)
            item.catalogPublishedAtMs > 0L -> item.catalogPublishedAtMs
            else -> item.releaseDateMs
        }
    }

    private fun hasCurrentYearRail(item: MediaItem, currentYear: Int): Boolean {
        val yearStr = currentYear.toString()
        return item.effectiveRailNames.any { it.contains(yearStr) }
    }

    private fun isExplicitReleaseRailItem(item: MediaItem, currentYear: Int): Boolean {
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

