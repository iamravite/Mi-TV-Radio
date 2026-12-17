package cu.mitvplus.raat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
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
        is2026Release: Boolean = year >= 2026
    ) = MediaItem(
        id = id,
        title = title,
        year = year,
        rating = rating,
        durationMinutes = 100,
        kind = kind,
        sections = setOf(tab),
        railName = railName,
        genres = listOf(tab.label),
        director = "Director",
        cast = emptyList(),
        synopsis = "Sinopsis",
        posterUrl = "https://example.com/$id.jpg",
        backdropUrl = "https://example.com/${id}_bg.jpg",
        streamUrl = "portal:$id",
        is2026Release = is2026Release,
        portalType = if (kind == MediaKind.SERIES || kind == MediaKind.NOVELA) "teleplay" else "movie",
        isPortal = true
    )

    @Test
    fun `novedades builder puts 1 latest youtube video per subscribed channel first, then 2 latest per vod category`() {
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
            // Películas
            sampleVod("mv_2023", "Peli Vieja", 2023, MediaKind.MOVIE, HomeTab.MOVIES, rating = 9.5),
            sampleVod("mv_2026_1", "Peli Estreno 1", 2026, MediaKind.MOVIE, HomeTab.MOVIES, railName = "Estrenos 2026"),
            sampleVod("mv_2026_2", "Peli Estreno 2", 2026, MediaKind.MOVIE, HomeTab.MOVIES, railName = "2026"),
            // Series
            sampleVod("ser_2022", "Serie Vieja", 2022, MediaKind.SERIES, HomeTab.SERIES),
            sampleVod("ser_2026", "Serie 2026", 2026, MediaKind.SERIES, HomeTab.SERIES, railName = "Estrenos 2026"),
            sampleVod("ser_2025", "Serie 2025", 2025, MediaKind.SERIES, HomeTab.SERIES),
            // Animados (Kids)
            sampleVod("kid_2020", "Animado Viejo", 2020, MediaKind.KIDS, HomeTab.KIDS),
            sampleVod("kid_2026_1", "Animado 2026 1", 2026, MediaKind.KIDS, HomeTab.KIDS),
            sampleVod("kid_2026_2", "Animado 2026 2", 2026, MediaKind.KIDS, HomeTab.KIDS),
            // Animes
            sampleVod("ani_2021", "Anime Viejo", 2021, MediaKind.ANIME, HomeTab.ANIME),
            sampleVod("ani_2026", "Anime 2026", 2026, MediaKind.ANIME, HomeTab.ANIME),
            sampleVod("ani_2025", "Anime 2025", 2025, MediaKind.ANIME, HomeTab.ANIME),
            // Novelas
            sampleVod("nov_2019", "Novela Vieja", 2019, MediaKind.NOVELA, HomeTab.NOVELAS),
            sampleVod("nov_2026", "Novela 2026", 2026, MediaKind.NOVELA, HomeTab.NOVELAS),
            sampleVod("nov_2025", "Novela 2025", 2025, MediaKind.NOVELA, HomeTab.NOVELAS)
        )

        val result = NovedadesRailBuilder.build(
            youtubeSubscriptions = subs,
            youtubeVideos = ytVideos,
            allVodItems = vodItems
        )

        val expectedIds = listOf(
            // YouTube first (newest first, 1 per subscribed channel)
            "yt_b_new",
            "yt_a_new",
            // 2 latest Películas
            "mv_2026_1",
            "mv_2026_2",
            // 2 latest Series
            "ser_2026",
            "ser_2025",
            // 2 latest Animados
            "kid_2026_1",
            "kid_2026_2",
            // 2 latest Animes
            "ani_2026",
            "ani_2025",
            // 2 latest Novelas
            "nov_2026",
            "nov_2025"
        )
        assertEquals(expectedIds, result.map { it.id })
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `home renders novedades below continuar viendo, handles clicks, and preserves dpad navigation`() {
        val historyMovie = sampleVod("cw_1", "En Progreso", 2025, MediaKind.MOVIE, HomeTab.FEATURED)
        val ytItem = YouTubeVideoItem(
            videoId = "yt_nov_1",
            title = "Video Nuevo Suscrito",
            channelId = "UC_A",
            channelName = "Canal A",
            channelHandle = "@canalA",
            thumbnailUrl = "https://i.ytimg.com/vi/yt_nov_1/hqdefault.jpg",
            durationSeconds = 900,
            publishedText = "2026-12-16"
        ).toMediaItem("Novedades")
        val vodNewMovie = sampleVod("nov_mv_1", "Estreno 2026", 2026, MediaKind.MOVIE, HomeTab.MOVIES)
        val firstRailItem = sampleVod("rail_item_1", "Destacado 1", 2026, MediaKind.MOVIE, HomeTab.FEATURED)

        val playedIds = mutableListOf<String>()
        val openedDetailIds = mutableListOf<String>()

        composeTestRule.setContent {
            XuperTVTheme {
                Box(modifier = Modifier.requiredSize(1280.dp, 960.dp)) {
                    VodCategoryHomeContent(
                        tab = HomeTab.FEATURED,
                        catalogState = CatalogLoadState.Ready("OK"),
                        rails = listOf(CatalogRail("Destacados", listOf(firstRailItem))),
                        watchHistory = mapOf(
                            historyMovie.id to WatchHistoryEntry(
                                mediaId = historyMovie.id,
                                title = historyMovie.title,
                                posterUrl = historyMovie.posterUrl,
                                backdropUrl = historyMovie.backdropUrl,
                                portalType = "movie",
                                positionMs = 60_000L,
                                durationMs = 600_000L,
                                updatedAtMs = 1_000_000L
                            )
                        ),
                        allVodItems = listOf(historyMovie, vodNewMovie, firstRailItem),
                        novedadesItems = listOf(ytItem, vodNewMovie),
                        isCompactScale = BuildConfig.IS_MOBILE,
                        onRetryCatalog = {},
                        onOpenDetail = { openedDetailIds += it.id },
                        onPlayImmediate = { playedIds += it.id },
                        onExploreSection = { _, _ -> }
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Continuar viendo").assertExists()
        composeTestRule.onNodeWithText("Novedades").assertExists()
        composeTestRule.onNodeWithTag("novedades_card_yt_yt_nov_1").assertExists()
        composeTestRule.onNodeWithTag("novedades_card_nov_mv_1").assertExists()

        // Verify vertical placement: Continuar viendo -> Novedades -> Destacados
        val cwBounds = composeTestRule.onNodeWithText("Continuar viendo").fetchSemanticsNode().boundsInRoot
        val novBounds = composeTestRule.onNodeWithText("Novedades").fetchSemanticsNode().boundsInRoot
        val destBounds = composeTestRule.onNodeWithText("Destacados").fetchSemanticsNode().boundsInRoot
        assertTrue(cwBounds.bottom < novBounds.top)
        assertTrue(novBounds.bottom < destBounds.top)

        // Click behavior: YouTube plays immediately, VOD opens detail
        composeTestRule.onNodeWithTag("novedades_card_yt_yt_nov_1").performClick()
        assertEquals(listOf("yt_yt_nov_1"), playedIds)
        composeTestRule.onNodeWithTag("novedades_card_nov_mv_1").performClick()
        assertEquals(listOf("nov_mv_1"), openedDetailIds)

        // TV DPAD navigation across history -> Novedades -> regular rail and back up
        if (!BuildConfig.IS_MOBILE) {
            composeTestRule.onNodeWithTag("history_card_cw_1")
                .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("history_card_cw_1").assertIsFocused()

            composeTestRule.onNodeWithTag("history_card_cw_1").performKeyInput {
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

            composeTestRule.onNodeWithTag("novedades_card_yt_yt_nov_1").performKeyInput {
                pressKey(Key.DirectionUp)
            }
            composeTestRule.waitUntil(timeoutMillis = 2_000L) {
                runCatching {
                    composeTestRule.onNodeWithTag("history_card_cw_1").assertIsFocused()
                    true
                }.getOrDefault(false)
            }
        }
    }
}
