package cu.mitvplus.raat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import cu.mitvplus.raat.data.NovedadesRailBuilder
import cu.mitvplus.raat.data.model.CatalogLoadState
import cu.mitvplus.raat.data.model.CatalogRail
import cu.mitvplus.raat.data.model.HomeTab
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.MediaKind
import cu.mitvplus.raat.data.model.WatchHistoryEntry
import cu.mitvplus.raat.data.youtube.YouTubeChannelSubscription
import cu.mitvplus.raat.data.youtube.YouTubeVideoItem
import cu.mitvplus.raat.ui.screens.VodCategoryHomeContent
import cu.mitvplus.raat.ui.theme.XuperTVTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NovedadesRailTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun sampleVod(
        id: String,
        title: String,
        year: Int,
        kind: MediaKind,
        tab: HomeTab,
        railName: String = "Catálogo",
        rating: Double = 7.5,
        is2026Release: Boolean = year >= 2026,
        genres: List<String> = listOf(tab.label),
        country: String = "",
        seasons: List<cu.mitvplus.raat.data.model.SeasonInfo> = emptyList(),
        releaseDateMs: Long = 0L,
        catalogPublishedAtMs: Long = 0L
    ) = MediaItem(
        id = id,
        title = title,
        year = year,
        rating = rating,
        durationMinutes = 100,
        kind = kind,
        sections = setOf(tab),
        railName = railName,
        genres = genres,
        director = "Director",
        cast = emptyList(),
        synopsis = "Sinopsis",
        posterUrl = "https://example.com/$id.jpg",
        backdropUrl = "https://example.com/${id}_bg.jpg",
        streamUrl = "portal:$id",
        seasons = seasons,
        is2026Release = is2026Release,
        portalType = if (kind == MediaKind.SERIES || kind == MediaKind.NOVELA || seasons.isNotEmpty()) "teleplay" else "movie",
        isPortal = true,
        country = country,
        releaseDateMs = releaseDateMs,
        catalogPublishedAtMs = catalogPublishedAtMs
    )

    @Test
    fun `novedades builder puts 1 latest youtube video per subscribed channel first, then 1 latest current-year release per vod category excluding classics`() {
        val subs = listOf(
            YouTubeChannelSubscription(channelId = "UC_A", handle = "@canalA", name = "Canal A"),
            YouTubeChannelSubscription(channelId = "UC_B", handle = "@canalB", name = "Canal B")
        )
        val ytVideos = listOf(
            YouTubeVideoItem(
                videoId = "a_old",
                title = "Canal A viejo",
                channelId = "UC_A",
                channelName = "Canal A",
                channelHandle = "@canalA",
                thumbnailUrl = "https://i.ytimg.com/vi/a_old/hqdefault.jpg",
                publishedTimestampMs = 1_000L
            ),
            YouTubeVideoItem(
                videoId = "a_new",
                title = "Canal A ultimo",
                channelId = "UC_A",
                channelName = "Canal A",
                channelHandle = "@canalA",
                thumbnailUrl = "https://i.ytimg.com/vi/a_new/hqdefault.jpg",
                publishedTimestampMs = 5_000L
            ),
            YouTubeVideoItem(
                videoId = "b_old",
                title = "Canal B viejo",
                channelId = "UC_B",
                channelName = "Canal B",
                channelHandle = "@canalB",
                thumbnailUrl = "https://i.ytimg.com/vi/b_old/hqdefault.jpg",
                publishedTimestampMs = 2_000L
            ),
            YouTubeVideoItem(
                videoId = "b_new",
                title = "Canal B ultimo",
                channelId = "UC_B",
                channelName = "Canal B",
                channelHandle = "@canalB",
                thumbnailUrl = "https://i.ytimg.com/vi/b_new/hqdefault.jpg",
                publishedTimestampMs = 9_000L
            ),
            YouTubeVideoItem(
                videoId = "c_unsub",
                title = "No suscrito",
                channelId = "UC_C",
                channelName = "Canal C",
                channelHandle = "@canalC",
                thumbnailUrl = "https://i.ytimg.com/vi/c_unsub/hqdefault.jpg",
                publishedTimestampMs = 15_000L
            )
        )

        val vodItems = listOf(
            // Películas (should ignore trailer & 2023, pick only 1 latest 2026)
            sampleVod("mv_trailer", "(Tráiler) Peli 2026", 2026, MediaKind.MOVIE, HomeTab.MOVIES, railName = "Tráiler"),
            sampleVod("mv_2023", "Peli Vieja", 2023, MediaKind.MOVIE, HomeTab.MOVIES, rating = 9.5),
            sampleVod("mv_2026_1", "Peli Estreno 1", 2026, MediaKind.MOVIE, HomeTab.MOVIES, railName = "Estrenos 2026"),
            sampleVod("mv_2026_2", "Peli Estreno 2", 2026, MediaKind.MOVIE, HomeTab.MOVIES, railName = "2026"),
            // Series (pick only 1 latest 2026)
            sampleVod("ser_2022", "Serie Vieja", 2022, MediaKind.SERIES, HomeTab.SERIES),
            sampleVod("ser_2026", "Serie 2026", 2026, MediaKind.SERIES, HomeTab.SERIES, railName = "Estrenos 2026"),
            sampleVod("ser_2025", "Serie 2025", 2025, MediaKind.SERIES, HomeTab.SERIES),
            // Animados (must reject 2001/Animación Clásica even with unknown year 0!)
            sampleVod("kid_classic", "El viaje de Chihiro", 0, MediaKind.KIDS, HomeTab.KIDS, railName = "Animación Clásica", is2026Release = false),
            sampleVod("kid_2001", "Clásico 2001", 2001, MediaKind.KIDS, HomeTab.KIDS, railName = "Infantil", is2026Release = false),
            sampleVod("kid_2026_1", "Animado 2026 1", 2026, MediaKind.KIDS, HomeTab.KIDS, railName = "2026"),
            sampleVod("kid_2026_2", "Animado 2026 2", 2026, MediaKind.KIDS, HomeTab.KIDS, railName = "2026"),
            // Animes (pick only 1 latest 2026)
            sampleVod("ani_2021", "Anime Viejo", 2021, MediaKind.ANIME, HomeTab.ANIME),
            sampleVod("ani_2026", "Anime 2026", 2026, MediaKind.ANIME, HomeTab.ANIME, railName = "2026"),
            sampleVod("ani_2025", "Anime 2025", 2025, MediaKind.ANIME, HomeTab.ANIME),
            // Novelas (pick only 1 latest 2026)
            sampleVod("nov_2019", "Novela Vieja", 2019, MediaKind.NOVELA, HomeTab.NOVELAS),
            sampleVod("nov_2026", "Novela 2026", 2026, MediaKind.NOVELA, HomeTab.NOVELAS, railName = "2026"),
            sampleVod("nov_2025", "Novela 2025", 2025, MediaKind.NOVELA, HomeTab.NOVELAS)
        )

        val result = NovedadesRailBuilder.build(
            youtubeSubscriptions = subs,
            youtubeVideos = ytVideos,
            allVodItems = vodItems,
            nowMs = 1_776_000_000_000L // 2026
        )

        val expectedIds = listOf(
            // YouTube first (newest first, 1 per subscribed channel)
            "yt_b_new",
            "yt_a_new",
            // Strictly 1 latest release per VOD category
            "mv_2026_1",
            "ser_2026",
            "kid_2026_1",
            "ani_2026",
            "nov_2026"
        )
        assertEquals(expectedIds, result.map { it.id })
        assertFalse(result.any { it.id == "kid_classic" || it.id == "kid_2001" })
    }

    @Test
    fun `novedades excludes animation from movie and series slots, prefers last published 2026 item, uses 2026 latest season for shows, and picks kids movies over kids series`() {
        val nov2026Early = 1_772_323_200_000L // 2026-03-01
        val nov2026Mid = 1_785_542_400_000L   // 2026-08-01
        val nov2026Late = 1_797_292_800_000L  // 2026-12-15

        val moviesTab = listOf(
            // Animated movie sitting inside Movies 2026 with higher rating — MUST NOT win Movie slot
            sampleVod(
                id = "mv_anim_leak",
                title = "Chainsaw Man - La película: El arco de Reze",
                year = 2026,
                kind = MediaKind.MOVIE,
                tab = HomeTab.MOVIES,
                railName = "2026 Peliculas teatrales",
                rating = 9.4,
                genres = listOf("Animation", "Action", "Fantasy"),
                country = "Japan",
                catalogPublishedAtMs = nov2026Late
            ),
            sampleVod(
                id = "mv_live_early",
                title = "Peli Acción Marzo 2026",
                year = 2026,
                kind = MediaKind.MOVIE,
                tab = HomeTab.MOVIES,
                railName = "2026",
                rating = 9.1,
                genres = listOf("Action", "Thriller"),
                catalogPublishedAtMs = nov2026Early
            ),
            sampleVod(
                id = "mv_live_latest",
                title = "Peli Drama Diciembre 2026",
                year = 2026,
                kind = MediaKind.MOVIE,
                tab = HomeTab.MOVIES,
                railName = "2026",
                rating = 7.2,
                genres = listOf("Drama", "Mystery"),
                catalogPublishedAtMs = nov2026Late
            )
        )

        val seriesTab = listOf(
            // Anime sitting inside Series 2026 with Animation genre & higher rating — MUST NOT win Serie slot
            sampleVod(
                id = "ser_anime_leak",
                title = "Tensei shita Daiseijo T1",
                year = 2026,
                kind = MediaKind.SERIES,
                tab = HomeTab.SERIES,
                railName = "2026",
                rating = 9.2,
                genres = listOf("Animation", "Fantasy"),
                country = "Japan",
                catalogPublishedAtMs = nov2026Late
            ),
            // Multi-season live-action show started in 2020 whose latest season aired in 2026
            sampleVod(
                id = "ser_live_season_2026",
                title = "Gran Serie T5",
                year = 2020,
                kind = MediaKind.SERIES,
                tab = HomeTab.SERIES,
                railName = "Series Populares",
                rating = 8.1,
                is2026Release = false,
                genres = listOf("Drama", "Crime"),
                seasons = listOf(
                    cu.mitvplus.raat.data.model.SeasonInfo(1, "Temporada 1", emptyList(), year = 2020),
                    cu.mitvplus.raat.data.model.SeasonInfo(5, "Temporada 5", emptyList(), year = 2026)
                ),
                catalogPublishedAtMs = nov2026Late
            ),
            sampleVod(
                id = "ser_live_early",
                title = "Salario Minimo T1",
                year = 2026,
                kind = MediaKind.SERIES,
                tab = HomeTab.SERIES,
                railName = "2026",
                rating = 8.9,
                genres = listOf("Comedy"),
                catalogPublishedAtMs = nov2026Early
            )
        )

        val kidsTab = listOf(
            // Kids TV series in 2026 must NOT win "Película Kids"
            sampleVod(
                id = "kid_series_2026",
                title = "Serie Infantil T3",
                year = 2026,
                kind = MediaKind.KIDS,
                tab = HomeTab.KIDS,
                railName = "2026",
                genres = listOf("Animation", "Family"),
                seasons = listOf(
                    cu.mitvplus.raat.data.model.SeasonInfo(3, "Temporada 3", emptyList(), year = 2026)
                ),
                catalogPublishedAtMs = nov2026Late
            ),
            sampleVod(
                id = "kid_movie_early",
                title = "Aventura Kids Marzo 2026",
                year = 2026,
                kind = MediaKind.KIDS,
                tab = HomeTab.KIDS,
                railName = "Infantil",
                genres = listOf("Animation", "Family"),
                catalogPublishedAtMs = nov2026Early
            ),
            sampleVod(
                id = "kid_movie_latest",
                title = "Película Kids Diciembre 2026",
                year = 2026,
                kind = MediaKind.KIDS,
                tab = HomeTab.KIDS,
                railName = "Infantil",
                genres = listOf("Animation", "Family", "Comedy"),
                catalogPublishedAtMs = nov2026Mid
            )
        )

        val animeTab = listOf(
            sampleVod(
                id = "ani_2026_early",
                title = "Anime Marzo 2026",
                year = 2026,
                kind = MediaKind.ANIME,
                tab = HomeTab.ANIME,
                railName = "2026",
                genres = listOf("Anime", "Action"),
                catalogPublishedAtMs = nov2026Early
            ),
            sampleVod(
                id = "ani_2026_latest",
                title = "Anime Diciembre 2026",
                year = 2026,
                kind = MediaKind.ANIME,
                tab = HomeTab.ANIME,
                railName = "2026",
                genres = listOf("Anime", "Adventure"),
                catalogPublishedAtMs = nov2026Late
            )
        )

        val novelasTab = listOf(
            sampleVod(
                id = "nov_2026_early",
                title = "Novela Marzo 2026",
                year = 2026,
                kind = MediaKind.NOVELA,
                tab = HomeTab.NOVELAS,
                railName = "Telenovelas",
                genres = listOf("Drama", "Romance"),
                catalogPublishedAtMs = nov2026Early
            ),
            sampleVod(
                id = "nov_2026_latest",
                title = "Novela Diciembre 2026",
                year = 2026,
                kind = MediaKind.NOVELA,
                tab = HomeTab.NOVELAS,
                railName = "Telenovelas",
                genres = listOf("Drama", "Romance"),
                catalogPublishedAtMs = nov2026Late
            )
        )

        val vodByTab = mapOf(
            HomeTab.MOVIES to moviesTab,
            HomeTab.SERIES to seriesTab,
            HomeTab.KIDS to kidsTab,
            HomeTab.ANIME to animeTab,
            HomeTab.NOVELAS to novelasTab
        )
        val combined = moviesTab + seriesTab + kidsTab + animeTab + novelasTab

        val result = NovedadesRailBuilder.build(
            youtubeSubscriptions = emptyList(),
            youtubeVideos = emptyList(),
            allVodItems = combined,
            vodByTab = vodByTab,
            nowMs = nov2026Late
        )

        assertEquals(
            listOf(
                "mv_live_latest",
                "ser_live_season_2026",
                "kid_movie_latest",
                "ani_2026_latest",
                "nov_2026_latest"
            ),
            result.map { it.id }
        )
    }

    @Test
    fun `novedades never picks classic animation movie when no 2026 kids release exists`() {
        val vodItems = listOf(
            sampleVod("kid_chihiro", "El viaje de Chihiro", 2001, MediaKind.KIDS, HomeTab.KIDS, railName = "Animación Clásica", is2026Release = false),
            sampleVod("kid_chihiro_0", "La sirenita", 0, MediaKind.KIDS, HomeTab.KIDS, railName = "Animación Clásica", is2026Release = false),
            sampleVod("kid_recent", "Moana 2", 2025, MediaKind.KIDS, HomeTab.KIDS, railName = "Películas del Globo de Oro 2025", is2026Release = false)
        )

        val result = NovedadesRailBuilder.build(
            youtubeSubscriptions = emptyList(),
            youtubeVideos = emptyList(),
            allVodItems = vodItems,
            nowMs = 1_776_000_000_000L
        )
        assertEquals(listOf("kid_recent"), result.map { it.id })
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `home hides corner labels on continuar viendo and novedades, preserves dpad left in novedades, and supports delete button`() {
        val historyMovie = sampleVod("cw_1", "Serie En Progreso", 2026, MediaKind.SERIES, HomeTab.FEATURED, is2026Release = true)
        val historySecond = sampleVod("cw_2", "Otra Peli", 2026, MediaKind.MOVIE, HomeTab.FEATURED, is2026Release = true)
        val ytItem1 = YouTubeVideoItem(
            videoId = "yt_nov_1",
            title = "Video Nuevo Suscrito",
            channelId = "UC_A",
            channelName = "Canal A",
            channelHandle = "@canalA",
            thumbnailUrl = "https://i.ytimg.com/vi/yt_nov_1/hqdefault.jpg",
            durationSeconds = 900,
            publishedText = "2026-12-16"
        ).toMediaItem("Novedades")
        val ytItem2 = YouTubeVideoItem(
            videoId = "yt_nov_2",
            title = "Segundo Video",
            channelId = "UC_B",
            channelName = "Canal B",
            channelHandle = "@canalB",
            thumbnailUrl = "https://i.ytimg.com/vi/yt_nov_2/hqdefault.jpg",
            durationSeconds = 600,
            publishedText = "2026-12-15"
        ).toMediaItem("Novedades")
        val extraNovedades = listOf(
            ytItem1,
            ytItem2,
            sampleVod("nov_mv_1", "Estreno 2026", 2026, MediaKind.MOVIE, HomeTab.MOVIES),
            sampleVod("nov_ser_1", "Serie 2026", 2026, MediaKind.SERIES, HomeTab.SERIES),
            sampleVod("nov_kid_1", "Animado 2026", 2026, MediaKind.KIDS, HomeTab.KIDS),
            sampleVod("nov_ani_1", "Anime 2026", 2026, MediaKind.ANIME, HomeTab.ANIME),
            sampleVod("nov_nov_1", "Novela 2026", 2026, MediaKind.NOVELA, HomeTab.NOVELAS)
        )
        val firstRailItem = sampleVod("rail_item_1", "Destacado 1", 2026, MediaKind.MOVIE, HomeTab.FEATURED)

        val playedIds = mutableListOf<String>()
        val openedDetailIds = mutableListOf<String>()
        val removedIds = mutableListOf<String>()

        var watchHistoryState by mutableStateOf(
            mapOf(
                historyMovie.id to WatchHistoryEntry(
                    mediaId = historyMovie.id,
                    episodeId = "ep_1",
                    seasonNumber = 1,
                    episodeNumber = 2,
                    title = historyMovie.title,
                    posterUrl = historyMovie.posterUrl,
                    backdropUrl = historyMovie.backdropUrl,
                    portalType = "teleplay",
                    positionMs = 60_000L,
                    durationMs = 600_000L,
                    updatedAtMs = 2_000_000L
                ),
                historySecond.id to WatchHistoryEntry(
                    mediaId = historySecond.id,
                    title = historySecond.title,
                    posterUrl = historySecond.posterUrl,
                    backdropUrl = historySecond.backdropUrl,
                    portalType = "movie",
                    positionMs = 30_000L,
                    durationMs = 600_000L,
                    updatedAtMs = 1_000_000L
                )
            )
        )

        composeTestRule.setContent {
            XuperTVTheme {
                Box(modifier = Modifier.requiredSize(960.dp, 900.dp)) {
                    VodCategoryHomeContent(
                        tab = HomeTab.FEATURED,
                        catalogState = CatalogLoadState.Ready("OK"),
                        rails = listOf(CatalogRail("Destacados", listOf(firstRailItem))),
                        watchHistory = watchHistoryState,
                        allVodItems = listOf(historyMovie, historySecond, firstRailItem),
                        novedadesItems = extraNovedades,
                        isCompactScale = BuildConfig.IS_MOBILE,
                        onRetryCatalog = {},
                        onOpenDetail = { openedDetailIds += it.id },
                        onPlayImmediate = { playedIds += it.id },
                        onExploreSection = { _, _ -> },
                        onRemoveContinueWatching = { item ->
                            removedIds += item.id
                            watchHistoryState = watchHistoryState - item.id
                        }
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Continuar viendo").assertExists()
        composeTestRule.onNodeWithText("Novedades").assertExists()
        composeTestRule.onNodeWithText("2").assertDoesNotExist()
        composeTestRule.onNodeWithText("7").assertDoesNotExist()

        // Vertical placement: Continuar viendo -> Novedades -> Destacados
        val cwBounds = composeTestRule.onNodeWithText("Continuar viendo").fetchSemanticsNode().boundsInRoot
        val novBounds = composeTestRule.onNodeWithText("Novedades").fetchSemanticsNode().boundsInRoot
        val destBounds = composeTestRule.onNodeWithText("Destacados").fetchSemanticsNode().boundsInRoot
        assertTrue(cwBounds.bottom < novBounds.top)
        assertTrue(novBounds.bottom < destBounds.top)

        // No corner labels on Continuar viendo or Novedades cards (only regular rail_card_rail_item_1 keeps "2026")
        composeTestRule.onNodeWithText("T1·E2").assertDoesNotExist()
        composeTestRule.onNodeWithText("YouTube").assertDoesNotExist()
        composeTestRule.onNodeWithText("Película").assertDoesNotExist()
        composeTestRule.onNodeWithText("Serie").assertDoesNotExist()
        composeTestRule.onAllNodesWithText("2026").assertCountEquals(1)

        // Click behavior in Novedades: YouTube plays immediately, VOD opens detail
        composeTestRule.onNodeWithTag("novedades_card_yt_yt_nov_1").performClick()
        assertEquals(listOf("yt_yt_nov_1"), playedIds)
        composeTestRule.onNodeWithTag("novedades_card_nov_mv_1").performClick()
        assertEquals(listOf("nov_mv_1"), openedDetailIds)

        if (BuildConfig.IS_MOBILE) {
            // Mobile: delete button is visible in top-right corner at all times and removes item
            composeTestRule.onNodeWithTag("history_delete_cw_1").assertExists()
            composeTestRule.onNodeWithTag("history_delete_cw_1").performClick()
            composeTestRule.waitForIdle()
            assertEquals(listOf("cw_1"), removedIds)
            composeTestRule.onNodeWithTag("history_card_cw_1").assertDoesNotExist()
            composeTestRule.onNodeWithTag("history_card_cw_2").assertExists()
        } else {
            // Fire TV: delete button hidden until DPAD_UP on a Continue Watching card
            composeTestRule.onNodeWithTag("history_delete_cw_1").assertDoesNotExist()
            composeTestRule.onNodeWithTag("history_card_cw_1")
                .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("history_card_cw_1").assertIsFocused()

            // DPAD_UP reveals & auto-focuses the delete button
            composeTestRule.onNodeWithTag("history_card_cw_1").performKeyInput {
                pressKey(Key.DirectionUp)
            }
            composeTestRule.waitUntil(timeoutMillis = 2_000L) {
                runCatching {
                    composeTestRule.onNodeWithTag("history_delete_cw_1").assertIsFocused()
                    true
                }.getOrDefault(false)
            }

            // DPAD_DOWN returns focus back to the card and hides delete button
            composeTestRule.onNodeWithTag("history_delete_cw_1").performKeyInput {
                pressKey(Key.DirectionDown)
            }
            composeTestRule.waitUntil(timeoutMillis = 2_000L) {
                runCatching {
                    composeTestRule.onNodeWithTag("history_card_cw_1").assertIsFocused()
                    true
                }.getOrDefault(false)
            }
            composeTestRule.onNodeWithTag("history_delete_cw_1").assertDoesNotExist()

            // DPAD_UP again -> click delete button removes cw_1 and hands focus to cw_2
            composeTestRule.onNodeWithTag("history_card_cw_1").performKeyInput {
                pressKey(Key.DirectionUp)
            }
            composeTestRule.waitUntil(timeoutMillis = 2_000L) {
                runCatching {
                    composeTestRule.onNodeWithTag("history_delete_cw_1").assertIsFocused()
                    true
                }.getOrDefault(false)
            }
            composeTestRule.onNodeWithTag("history_delete_cw_1").performClick()
            composeTestRule.waitUntil(timeoutMillis = 2_000L) {
                runCatching {
                    composeTestRule.onNodeWithTag("history_card_cw_2").assertIsFocused()
                    true
                }.getOrDefault(false)
            }
            assertEquals(listOf("cw_1"), removedIds)
            composeTestRule.onNodeWithTag("history_card_cw_1").assertDoesNotExist()

            // Down from Continuar viendo -> Novedades -> Destacados -> back up
            composeTestRule.onNodeWithTag("history_card_cw_2").performKeyInput {
                pressKey(Key.DirectionDown)
            }
            composeTestRule.waitUntil(timeoutMillis = 2_000L) {
                runCatching {
                    composeTestRule.onNodeWithTag("novedades_card_yt_yt_nov_1").assertIsFocused()
                    true
                }.getOrDefault(false)
            }
            composeTestRule.onNodeWithTag("novedades_card_yt_yt_nov_1").performKeyInput {
                pressKey(Key.DirectionDown)
            }
            composeTestRule.waitUntil(timeoutMillis = 2_000L) {
                runCatching {
                    composeTestRule.onNodeWithTag("rail_card_rail_item_1").assertIsFocused()
                    true
                }.getOrDefault(false)
            }
            composeTestRule.onNodeWithTag("rail_card_rail_item_1").performKeyInput {
                pressKey(Key.DirectionUp)
            }
            composeTestRule.waitUntil(timeoutMillis = 2_000L) {
                runCatching {
                    composeTestRule.onNodeWithTag("novedades_card_yt_yt_nov_1").assertIsFocused()
                    true
                }.getOrDefault(false)
            }

            // Move right across scrolling cards in Novedades, then LEFT back to start without losing focus!
            val expectedNovTags = extraNovedades.map { "novedades_card_${it.id}" }
            for (nextIdx in 1..4) {
                val currentTag = expectedNovTags[nextIdx - 1]
                val nextTag = expectedNovTags[nextIdx]
                composeTestRule.onNodeWithTag(currentTag).performKeyInput {
                    pressKey(Key.DirectionRight)
                }
                composeTestRule.waitUntil(timeoutMillis = 2_000L) {
                    runCatching {
                        composeTestRule.onNodeWithTag(nextTag).assertIsFocused()
                        true
                    }.getOrDefault(false)
                }
            }
            for (prevIdx in 3 downTo 0) {
                val currentTag = expectedNovTags[prevIdx + 1]
                val prevTag = expectedNovTags[prevIdx]
                composeTestRule.onNodeWithTag(currentTag).performKeyInput {
                    pressKey(Key.DirectionLeft)
                }
                composeTestRule.waitUntil(timeoutMillis = 2_000L) {
                    runCatching {
                        composeTestRule.onNodeWithTag(prevTag).assertIsFocused()
                        true
                    }.getOrDefault(false)
                }
            }
        }
    }

    @Test
    fun `youtube cards in continuar viendo and novedades only show title and channel overlay when focused`() {
        val ytCwItem = YouTubeVideoItem(
            videoId = "yt_cw_1",
            title = "Video En Curso",
            channelId = "UC_CW",
            channelName = "Canal CW",
            channelHandle = "@canalcw",
            thumbnailUrl = "https://i.ytimg.com/vi/yt_cw_1/hqdefault.jpg",
            durationSeconds = 900,
            publishedText = "2026-12-16"
        ).toMediaItem("Continuar viendo")
        val ytNovItem = YouTubeVideoItem(
            videoId = "yt_nov_focus",
            title = "Video Novedad YT",
            channelId = "UC_NOV",
            channelName = "Canal Novedad",
            channelHandle = "@canalnov",
            thumbnailUrl = "https://i.ytimg.com/vi/yt_nov_focus/hqdefault.jpg",
            durationSeconds = 600,
            publishedText = "2026-12-15"
        ).toMediaItem("Novedades")
        val otherVod = sampleVod("vod_1", "Peli Destacada", 2026, MediaKind.MOVIE, HomeTab.FEATURED)

        val watchHistory = mapOf(
            ytCwItem.id to WatchHistoryEntry(
                mediaId = ytCwItem.id,
                title = ytCwItem.title,
                posterUrl = ytCwItem.posterUrl,
                backdropUrl = ytCwItem.backdropUrl,
                portalType = "youtube",
                positionMs = 30_000L,
                durationMs = 600_000L,
                updatedAtMs = 2_000_000L,
                youtubeChannelId = "UC_CW",
                youtubeChannelName = "Canal CW",
                youtubeChannelHandle = "@canalcw"
            )
        )

        composeTestRule.setContent {
            XuperTVTheme {
                Box(modifier = Modifier.requiredSize(960.dp, 900.dp)) {
                    VodCategoryHomeContent(
                        tab = HomeTab.FEATURED,
                        catalogState = CatalogLoadState.Ready("OK"),
                        rails = listOf(CatalogRail("Destacados", listOf(otherVod))),
                        watchHistory = watchHistory,
                        allVodItems = listOf(ytCwItem, otherVod),
                        novedadesItems = listOf(ytNovItem),
                        isCompactScale = BuildConfig.IS_MOBILE,
                        onRetryCatalog = {},
                        onOpenDetail = {},
                        onPlayImmediate = {},
                        onExploreSection = { _, _ -> }
                    )
                }
            }
        }

        composeTestRule.waitForIdle()

        // Unfocused YouTube cards must NOT show channel/date/duration dark bottom overlay
        composeTestRule.onNodeWithText("Canal CW", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Canal Novedad", substring = true).assertDoesNotExist()

        // Focusing the YouTube card in Continuar viendo reveals its dark overlay with channel metadata
        composeTestRule.onNodeWithTag("history_card_${ytCwItem.id}")
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Canal CW", substring = true).assertExists()
        composeTestRule.onNodeWithText("Canal Novedad", substring = true).assertDoesNotExist()

        // Moving focus to the YouTube card in Novedades hides the first overlay and reveals Novedades' overlay
        composeTestRule.onNodeWithTag("novedades_card_${ytNovItem.id}")
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Canal CW", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Canal Novedad", substring = true).assertExists()
    }
}

