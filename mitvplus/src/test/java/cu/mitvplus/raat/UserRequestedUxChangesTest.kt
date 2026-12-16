package cu.mitvplus.raat

import android.content.Context
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ApplicationProvider
import cu.mitvplus.raat.data.PreferencesRepository
import cu.mitvplus.raat.data.WatchHistoryHelper
import cu.mitvplus.raat.data.model.CatalogLoadState
import cu.mitvplus.raat.data.model.EpisodeItem
import cu.mitvplus.raat.data.model.FavoriteSortOrder
import cu.mitvplus.raat.data.model.HomeTab
import cu.mitvplus.raat.data.model.LiveChannel
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.MediaKind
import cu.mitvplus.raat.data.model.ResolvedStream
import cu.mitvplus.raat.data.model.UserPreferencesState
import cu.mitvplus.raat.data.model.WatchHistoryEntry
import cu.mitvplus.raat.data.youtube.YouTubeVideoItem
import cu.mitvplus.raat.ui.PlayerTarget
import cu.mitvplus.raat.ui.screens.Media3PlayerHost
import cu.mitvplus.raat.ui.screens.VodCategoryHomeContent
import cu.mitvplus.raat.ui.screens.YouTubeHomeContent
import cu.mitvplus.raat.ui.theme.XuperTVTheme
import cu.mitvplus.raat.util.CubaTimeUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UserRequestedUxChangesTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `continue watching excludes finished episodes and keeps only newest video per youtube channel`() {
        val finishedSeries = WatchHistoryEntry(
            mediaId = "ser_done",
            episodeId = "ep_1",
            positionMs = 2_690_000L,
            durationMs = 2_700_000L,
            updatedAtMs = 9_000L,
            title = "Serie Terminada",
            portalType = "teleplay",
            durationMinutes = 45,
            seasonNumber = 1,
            episodeNumber = 1
        )
        val midSeries = WatchHistoryEntry(
            mediaId = "ser_mid",
            episodeId = "ep_2",
            positionMs = 600_000L,
            durationMs = 2_700_000L,
            updatedAtMs = 8_000L,
            title = "Serie Pendiente",
            portalType = "teleplay",
            durationMinutes = 45,
            seasonNumber = 1,
            episodeNumber = 2
        )
        val ytCh1Older = WatchHistoryEntry(
            mediaId = "yt_v1",
            positionMs = 120_000L,
            durationMs = 600_000L,
            updatedAtMs = 5_000L,
            title = "Video Viejo Canal 1",
            portalType = "youtube",
            youtubeChannelId = "UC_CH1",
            youtubeChannelName = "Canal Uno"
        )
        val ytCh1Newer = WatchHistoryEntry(
            mediaId = "yt_v2",
            positionMs = 180_000L,
            durationMs = 600_000L,
            updatedAtMs = 7_000L,
            title = "Video Reciente Canal 1",
            portalType = "youtube",
            youtubeChannelId = "UC_CH1",
            youtubeChannelName = "Canal Uno"
        )
        val ytCh2Mid = WatchHistoryEntry(
            mediaId = "yt_v3",
            positionMs = 90_000L,
            durationMs = 500_000L,
            updatedAtMs = 6_000L,
            title = "Video Canal 2",
            portalType = "youtube",
            youtubeChannelId = "UC_CH2",
            youtubeChannelName = "Canal Dos"
        )
        val ytCh2FinishedNewest = WatchHistoryEntry(
            mediaId = "yt_v4",
            positionMs = 495_000L,
            durationMs = 500_000L,
            updatedAtMs = 9_500L,
            title = "Video Terminado Canal 2",
            portalType = "youtube",
            youtubeChannelId = "UC_CH2",
            youtubeChannelName = "Canal Dos"
        )

        val historyMap = listOf(
            finishedSeries,
            midSeries,
            ytCh1Older,
            ytCh1Newer,
            ytCh2Mid,
            ytCh2FinishedNewest
        ).associateBy { it.mediaId }

        val filtered = WatchHistoryHelper.continueWatchingEntries(historyMap)
        assertEquals(listOf("ser_mid", "yt_v2", "yt_v3"), filtered.map { it.mediaId })
    }

    @Test
    fun `preferences repository removes completed entry from watch history while keeping my list`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = PreferencesRepository(context)
        repo.clearWatchHistory()
        val series = MediaItem(
            id = "ser_repo_done_test",
            title = "Serie Repo",
            year = 2025,
            rating = 8.0,
            durationMinutes = 40,
            kind = MediaKind.SERIES,
            sections = setOf(HomeTab.FEATURED, HomeTab.SERIES),
            railName = "Series",
            genres = emptyList(),
            director = "",
            cast = emptyList(),
            synopsis = "",
            posterUrl = "",
            backdropUrl = "",
            streamUrl = "",
            portalType = "teleplay",
            isPortal = true
        )
        val ep1 = EpisodeItem("ep_r1", 1, 1, "Episodio 1", 40, "", "")
        repo.toggleMyList(series.id)
        repo.saveWatchProgress(WatchHistoryHelper.toWatchHistoryEntry(series, ep1, 600_000L, 2_400_000L, updatedAtMs = 100L))
        assertNotNull(repo.preferencesFlow.first().watchHistory[series.id])

        // Saving completed progress must remove it from watchHistory but keep myListIds intact
        repo.saveWatchProgress(WatchHistoryHelper.toWatchHistoryEntry(series, ep1, 2_392_000L, 2_400_000L, updatedAtMs = 200L))
        val updated = repo.preferencesFlow.first()
        assertNull(updated.watchHistory[series.id])
        assertTrue(series.id in updated.myListIds)
    }

    @Test
    fun `youtube home omits reload button in header`() {
        val sampleVideo = YouTubeVideoItem(
            videoId = "abc123xyz",
            title = "Video Demo",
            channelId = "UC_DEMO",
            channelHandle = "@demo",
            channelName = "Canal Demo",
            thumbnailUrl = "https://i.ytimg.com/vi/abc123xyz/hqdefault.jpg"
        )
        composeTestRule.setContent {
            XuperTVTheme {
                YouTubeHomeContent(
                    videos = listOf(sampleVideo),
                    subscriptions = emptyList(),
                    selectedChannelKey = "ALL",
                    watchHistory = emptyMap(),
                    isLoading = false,
                    errorMessage = null,
                    youtubeDownloadFormats = emptyList(),
                    isLoadingDownloadFormats = false,
                    downloadFormatsError = null,
                    isCompactScale = BuildConfig.IS_MOBILE,
                    onSelectChannelFilter = {},
                    onRefreshFeed = {},
                    onToggleSubscription = { _, _, _, _ -> },
                    onPlayVideo = {},
                    onLoadDownloadFormats = {},
                    onStartDownload = { _, _ -> }
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("youtube_home_screen").assertExists()
        composeTestRule.onNodeWithTag("yt_refresh_button").assertDoesNotExist()
    }

    @Test
    fun `home continue watching displays only unfinished items and 1 video per youtube channel`() {
        val watchHistory = mapOf(
            "ser_fin" to WatchHistoryEntry(
                mediaId = "ser_fin",
                episodeId = "ep1",
                positionMs = 2_690_000L,
                durationMs = 2_700_000L,
                updatedAtMs = 9_000L,
                title = "Episodio Completado",
                portalType = "teleplay",
                durationMinutes = 45
            ),
            "yt_c1_old" to WatchHistoryEntry(
                mediaId = "yt_c1_old",
                positionMs = 60_000L,
                durationMs = 600_000L,
                updatedAtMs = 3_000L,
                title = "YT Antiguo",
                portalType = "youtube",
                youtubeChannelId = "UC_ONE",
                youtubeChannelName = "Tech"
            ),
            "yt_c1_new" to WatchHistoryEntry(
                mediaId = "yt_c1_new",
                positionMs = 150_000L,
                durationMs = 600_000L,
                updatedAtMs = 8_000L,
                title = "YT Nuevo",
                portalType = "youtube",
                youtubeChannelId = "UC_ONE",
                youtubeChannelName = "Tech"
            )
        )
        composeTestRule.setContent {
            XuperTVTheme {
                VodCategoryHomeContent(
                    tab = HomeTab.FEATURED,
                    catalogState = CatalogLoadState.Ready("test"),
                    rails = emptyList(),
                    watchHistory = watchHistory,
                    allVodItems = emptyList(),
                    isCompactScale = BuildConfig.IS_MOBILE,
                    onRetryCatalog = {},
                    onOpenDetail = {},
                    onPlayImmediate = {},
                    onExploreSection = { _, _ -> }
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("history_card_ser_fin").assertDoesNotExist()
        composeTestRule.onNodeWithTag("history_card_yt_c1_old").assertDoesNotExist()
        composeTestRule.onNodeWithTag("history_card_yt_c1_new").assertExists()
    }

    @Test
    fun `country timezone resolver handles countries and rejects topic categories`() {
        assertEquals("America/Bogota", CubaTimeUtils.resolveCountryTimeZone("Colombia")?.id)
        assertEquals("America/Mexico_City", CubaTimeUtils.resolveCountryTimeZone("México")?.id)
        assertEquals("Europe/Madrid", CubaTimeUtils.resolveCountryTimeZone("España")?.id)
        assertEquals("America/New_York", CubaTimeUtils.resolveCountryTimeZone("Estados Unidos")?.id)
        assertEquals("America/Santo_Domingo", CubaTimeUtils.resolveCountryTimeZone("República Dominicana")?.id)
        assertEquals(CubaTimeUtils.CUBA_TIMEZONE.id, CubaTimeUtils.resolveCountryTimeZone("Cuba")?.id)

        assertNull(CubaTimeUtils.resolveCountryTimeZone("Deportes"))
        assertNull(CubaTimeUtils.resolveCountryTimeZone("Noticias"))
        assertNull(CubaTimeUtils.resolveCountryTimeZone("Entretenimiento"))
        assertNull(CubaTimeUtils.resolveCountryTimeZone("General"))

        val formatted = CubaTimeUtils.formatClock12h(
            CubaTimeUtils.resolveCountryTimeZone("Colombia")!!,
            1_700_000_000_000L
        )
        assertTrue("12h clock must include AM/PM: $formatted", formatted.endsWith("AM") || formatted.endsWith("PM"))
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `live bottom bar shows country 12h clock at all times including when action buttons are visible`() {
        val colombiaChannel = LiveChannel(
            id = "ch_co_1",
            number = 10,
            name = "Caracol TV",
            category = "Colombia",
            logoUrl = "",
            streamUrl = "https://example.com/caracol.m3u8"
        )
        val expectedClock = CubaTimeUtils.formatClock12h(CubaTimeUtils.resolveCountryTimeZone("Colombia")!!)

        composeTestRule.setContent {
            XuperTVTheme {
                Media3PlayerHost(
                    externalTarget = PlayerTarget.Live(colombiaChannel),
                    isCompactScale = BuildConfig.IS_MOBILE,
                    allLiveChannels = listOf(colombiaChannel),
                    isLiveFavoritesMode = false,
                    favoriteSortOrder = FavoriteSortOrder.BY_NUMBER,
                    preferences = UserPreferencesState(),
                    onTargetChanged = {},
                    onClosePlayer = {},
                    onSaveVodProgress = { _, _, _, _ -> },
                    onToggleLiveFavoritesMode = {},
                    onCycleFavoriteSortOrder = {},
                    onUpdateAspectRatio = {},
                    onUpdatePreferredResolution = {},
                    onUpdateAudioAndSubs = { _, _, _, _, _, _ -> },
                    onResolvePlayback = { _, _, _, _ ->
                        delay(5_000L)
                        Result.success(ResolvedStream(url = "https://example.com/caracol.m3u8"))
                    },
                    onToggleChannelFavorite = {},
                    onToggleMyList = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // Country + inline clock must always be shown for country-categorized channels
        composeTestRule.onNodeWithTag("player_live_country_clock").assertExists()
        assertTrue(
            composeTestRule.onAllNodes(hasText("Colombia")).fetchSemanticsNodes().isNotEmpty()
        )
        assertTrue(
            composeTestRule.onAllNodes(hasText(" - $expectedClock")).fetchSemanticsNodes().isNotEmpty()
        )

        if (!BuildConfig.IS_MOBILE) {
            composeTestRule.onNodeWithTag("player_channels_drawer_button").assertDoesNotExist()

            // Press DPAD_RIGHT to reveal Canales + Ajustes: country clock must stay visible
            composeTestRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
            composeTestRule.waitUntil(timeoutMillis = 2_000L) {
                composeTestRule.onAllNodes(hasTestTag("player_channels_drawer_button")).fetchSemanticsNodes().isNotEmpty()
            }
            composeTestRule.onNodeWithTag("player_live_country_clock").assertExists()
            assertTrue(
                composeTestRule.onAllNodes(hasText(" - $expectedClock")).fetchSemanticsNodes().isNotEmpty()
            )
        } else {
            // On mobile, Canales + Ajustes are immediately visible and country clock stays visible too
            composeTestRule.onNodeWithTag("player_channels_drawer_button").assertExists()
            composeTestRule.onNodeWithTag("player_live_country_clock").assertExists()
        }
    }

    @Test
    fun `live bottom bar does not show country clock for non-country categories`() {
        val sportsChannel = LiveChannel(
            id = "ch_sports_1",
            number = 20,
            name = "ESPN Deportes",
            category = "Deportes",
            logoUrl = "",
            streamUrl = "https://example.com/espn.m3u8"
        )

        composeTestRule.setContent {
            XuperTVTheme {
                Media3PlayerHost(
                    externalTarget = PlayerTarget.Live(sportsChannel),
                    isCompactScale = BuildConfig.IS_MOBILE,
                    allLiveChannels = listOf(sportsChannel),
                    isLiveFavoritesMode = false,
                    favoriteSortOrder = FavoriteSortOrder.BY_NUMBER,
                    preferences = UserPreferencesState(),
                    onTargetChanged = {},
                    onClosePlayer = {},
                    onSaveVodProgress = { _, _, _, _ -> },
                    onToggleLiveFavoritesMode = {},
                    onCycleFavoriteSortOrder = {},
                    onUpdateAspectRatio = {},
                    onUpdatePreferredResolution = {},
                    onUpdateAudioAndSubs = { _, _, _, _, _, _ -> },
                    onResolvePlayback = { _, _, _, _ ->
                        delay(5_000L)
                        Result.success(ResolvedStream(url = "https://example.com/espn.m3u8"))
                    },
                    onToggleChannelFavorite = {},
                    onToggleMyList = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("player_live_country_clock").assertDoesNotExist()
    }
}
