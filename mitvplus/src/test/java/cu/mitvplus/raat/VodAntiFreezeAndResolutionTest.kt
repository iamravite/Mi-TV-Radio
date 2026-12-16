package cu.mitvplus.raat

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import cu.mitvplus.raat.data.M3uAndCatalogParser
import cu.mitvplus.raat.data.model.FavoriteSortOrder
import cu.mitvplus.raat.data.model.HomeTab
import cu.mitvplus.raat.data.model.LiveChannel
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.MediaKind
import cu.mitvplus.raat.data.model.ResolvedStream
import cu.mitvplus.raat.data.model.StreamQualityVariant
import cu.mitvplus.raat.data.model.UserPreferencesState
import cu.mitvplus.raat.ui.PlayerTarget
import cu.mitvplus.raat.ui.screens.Media3PlayerHost
import cu.mitvplus.raat.ui.screens.VideoResolutionSupport
import cu.mitvplus.raat.ui.theme.XuperTVTheme
import kotlinx.coroutines.delay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VodAntiFreezeAndResolutionTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `live resolution badge avoids phantom 1080p when only 720p and 480p variants exist`() {
        val variants = listOf(
            StreamQualityVariant(label = "720p HD", heightPx = 720, streamUrl = "https://example.com/720.m3u8", trackIndex = 0),
            StreamQualityVariant(label = "480p SD", heightPx = 480, streamUrl = "https://example.com/480.m3u8", trackIndex = 1)
        )
        val badgeWhenSelected720 = VideoResolutionSupport.formatActiveResolutionBadge(
            detectedVideoTracks = emptyList(),
            detectedVideoHeight = 0,
            qualityVariants = variants,
            activeVariantIdx = 0,
            activeVariantLabel = "720p HD",
            currentEffectivePref = 1080,
            manualAutoSelected = false
        )
        assertEquals("720p", badgeWhenSelected720)

        val badgeWhenSelected480 = VideoResolutionSupport.formatActiveResolutionBadge(
            detectedVideoTracks = emptyList(),
            detectedVideoHeight = 0,
            qualityVariants = variants,
            activeVariantIdx = 1,
            activeVariantLabel = "480p SD",
            currentEffectivePref = 1080,
            manualAutoSelected = false
        )
        assertEquals("480p", badgeWhenSelected480)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `live bottom bar and zap banner display country or category first followed by resolution`() {
        val ch1 = LiveChannel(
            id = "caracol_col",
            number = 10,
            name = "Caracol HD COL",
            category = "Todos",
            logoUrl = "",
            streamUrl = "https://example.com/caracol.m3u8"
        )
        val ch2 = LiveChannel(
            id = "azteca_mx",
            number = 11,
            name = "Azteca 1 HD",
            category = "Todos",
            logoUrl = "",
            streamUrl = "https://example.com/azteca.m3u8"
        )
        val variants = listOf(
            StreamQualityVariant(label = "720p HD", heightPx = 720, streamUrl = "https://example.com/720.m3u8", trackIndex = 0),
            StreamQualityVariant(label = "480p SD", heightPx = 480, streamUrl = "https://example.com/480.m3u8", trackIndex = 1)
        )
        val expectedCat1 = M3uAndCatalogParser.inferChannelCategory(ch1.name, ch1.category)
        val expectedCat2 = M3uAndCatalogParser.inferChannelCategory(ch2.name, ch2.category)
        val bufferingEvents = mutableListOf<Boolean>()

        composeTestRule.setContent {
            XuperTVTheme {
                Media3PlayerHost(
                    externalTarget = PlayerTarget.Live(ch1),
                    isCompactScale = false,
                    allLiveChannels = listOf(ch1, ch2),
                    isLiveFavoritesMode = false,
                    favoriteSortOrder = FavoriteSortOrder.BY_NUMBER,
                    preferences = UserPreferencesState(),
                    onPlaybackBufferingChanged = { bufferingEvents += it },
                    onTargetChanged = {},
                    onClosePlayer = {},
                    onSaveVodProgress = { _, _, _, _ -> },
                    onToggleLiveFavoritesMode = {},
                    onCycleFavoriteSortOrder = {},
                    onUpdateAspectRatio = {},
                    onUpdatePreferredResolution = {},
                    onUpdateAudioAndSubs = { _, _, _, _, _, _ -> },
                    onResolvePlayback = { _, _, _, _ ->
                        Result.success(
                            ResolvedStream(
                                url = "https://example.com/720.m3u8",
                                qualityVariants = variants,
                                selectedTrackIndex = 0
                            )
                        )
                    },
                    onToggleChannelFavorite = {}
                )
            }
        }

        composeTestRule.waitUntil(timeoutMillis = 2_000L) {
            composeTestRule.onAllNodes(hasText("720p · HD")).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("player_live_tech_container").assertExists()
        composeTestRule.onAllNodes(hasText(expectedCat1))[0].assertExists()
        composeTestRule.onAllNodes(hasText("720p · HD"))[0].assertExists()
        // Buffering signal reports actively during startup
        assertTrue(bufferingEvents.isNotEmpty())

        if (!BuildConfig.IS_MOBILE) {
            // Hide OSD and zap to Azteca 1 HD: zap banner shows country/category + resolution without EPG
            composeTestRule.onRoot().performKeyInput { pressKey(Key.Back) }
            composeTestRule.waitUntil(timeoutMillis = 2_000L) {
                composeTestRule.onAllNodes(hasTestTag("player_fav_button")).fetchSemanticsNodes().isEmpty()
            }
            composeTestRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
            composeTestRule.waitUntil(timeoutMillis = 2_000L) {
                composeTestRule.onAllNodes(hasTestTag("player_live_zap_banner")).fetchSemanticsNodes().isNotEmpty()
            }
            composeTestRule.onAllNodes(hasText(expectedCat2))[0].assertExists()
            composeTestRule.onAllNodes(hasText("720p · HD"))[0].assertExists()
        }
    }

    @Test
    fun `resumed vod engages antifreeze shield and loader immediately`() {
        val seriesEp = MediaItem(
            id = "ser_test_1",
            title = "Serie Demo",
            year = 2025,
            rating = 8.1,
            durationMinutes = 48,
            kind = MediaKind.SERIES,
            sections = setOf(HomeTab.SERIES),
            railName = "Series",
            genres = listOf("Drama"),
            director = "",
            cast = emptyList(),
            synopsis = "",
            posterUrl = "",
            backdropUrl = "",
            streamUrl = "https://example.com/ep1.mp4"
        )

        composeTestRule.setContent {
            XuperTVTheme {
                Media3PlayerHost(
                    externalTarget = PlayerTarget.Vod(item = seriesEp, startPositionMs = 420_000L),
                    isCompactScale = false,
                    allLiveChannels = emptyList(),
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
                        delay(10_000L)
                        Result.success(ResolvedStream(url = "https://example.com/ep1.mp4"))
                    },
                    onToggleChannelFavorite = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("vod_antifreeze_shield").assertExists()
        composeTestRule.onNodeWithTag("vod_artwork_loader").assertExists()
    }

    @Test
    fun `fresh vod at zero start position also engages antifreeze shield and loader immediately`() {
        val movie = MediaItem(
            id = "mov_fresh_test_1",
            title = "Película Demo",
            year = 2025,
            rating = 8.4,
            durationMinutes = 112,
            kind = MediaKind.MOVIE,
            sections = setOf(HomeTab.MOVIES),
            railName = "Películas",
            genres = listOf("Acción"),
            director = "",
            cast = emptyList(),
            synopsis = "",
            posterUrl = "",
            backdropUrl = "",
            streamUrl = "https://example.com/movie1.mp4"
        )

        composeTestRule.setContent {
            XuperTVTheme {
                Media3PlayerHost(
                    externalTarget = PlayerTarget.Vod(item = movie, startPositionMs = 0L),
                    isCompactScale = false,
                    allLiveChannels = emptyList(),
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
                        delay(10_000L)
                        Result.success(ResolvedStream(url = "https://example.com/movie1.mp4"))
                    },
                    onToggleChannelFavorite = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("vod_antifreeze_shield").assertExists()
        composeTestRule.onNodeWithTag("vod_artwork_loader").assertExists()
    }

    @Test
    fun `active vod subtitle selection returns empty when disabled and single active track when enabled`() {
        val subs = listOf(
            cu.mitvplus.raat.data.model.SubtitleTrackInfo(
                language = "en",
                url = "https://subs.example.com/en.srt",
                format = "srt"
            ),
            cu.mitvplus.raat.data.model.SubtitleTrackInfo(
                language = "es",
                url = "https://subs.example.com/es.vtt",
                format = "vtt"
            )
        )
        val disabled = cu.mitvplus.raat.ui.screens.VodSubtitleSupport.selectActiveVodSubtitleConfigurations(
            subtitles = subs,
            subtitleEnabled = false,
            preferredLanguage = "Español"
        )
        assertTrue(disabled.isEmpty())

        val enabled = cu.mitvplus.raat.ui.screens.VodSubtitleSupport.selectActiveVodSubtitleConfigurations(
            subtitles = subs,
            subtitleEnabled = true,
            preferredLanguage = "Español"
        )
        assertEquals(1, enabled.size)
        assertEquals("es", enabled.first().language)
    }

    @Test
    fun `vod media cache caches resolved stream and picks matching audio variant`() {
        val variants = listOf(
            StreamQualityVariant(
                label = "1080p · H264 (Inglés)",
                heightPx = 1080,
                streamUrl = "https://cdn.example.com/en.mp4",
                audioInfo = "Inglés",
                trackIndex = 0
            ),
            StreamQualityVariant(
                label = "1080p · H264 (Español Latino)",
                heightPx = 1080,
                streamUrl = "https://cdn.example.com/lat.mp4",
                audioInfo = "Español Latino",
                trackIndex = 1
            )
        )
        val stream = ResolvedStream(
            url = variants.first().streamUrl,
            qualityVariants = variants,
            selectedTrackIndex = 0
        )
        cu.mitvplus.raat.data.portal.VodMediaCache.putCachedResolvedStream(
            mediaId = "vod_cache_test_1",
            episodeId = null,
            preferredHeight = 1080,
            trackIndex = null,
            stream = stream
        )
        val hit = cu.mitvplus.raat.data.portal.VodMediaCache.getCachedResolvedStream(
            mediaId = "vod_cache_test_1",
            episodeId = null,
            preferredHeight = 1080,
            trackIndex = null,
            force = false
        )
        assertEquals(stream, hit)

        val (pickedUrl, _) = cu.mitvplus.raat.data.portal.VodMediaCache.selectPreferredVariantUrlAndHeaders(
            stream = stream,
            preferredAudioLanguage = "Español Latino"
        )
        assertEquals("https://cdn.example.com/lat.mp4", pickedUrl)
    }

    @Test
    fun `resumed vod failure clears antifreeze shield and reveals error retry control`() {
        val resumedMovie = MediaItem(
            id = "mov_resumed_err_1",
            title = "TCMS13 Demo",
            year = 2025,
            rating = 8.0,
            durationMinutes = 110,
            kind = MediaKind.MOVIE,
            sections = setOf(HomeTab.MOVIES),
            railName = "Películas",
            genres = listOf("Sci-Fi"),
            director = "",
            cast = emptyList(),
            synopsis = "",
            posterUrl = "",
            backdropUrl = "",
            streamUrl = "https://example.com/tcms13.mp4"
        )

        composeTestRule.setContent {
            XuperTVTheme {
                Media3PlayerHost(
                    externalTarget = PlayerTarget.Vod(item = resumedMovie, startPositionMs = 2_880_000L),
                    isCompactScale = false,
                    allLiveChannels = emptyList(),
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
                        Result.failure(RuntimeException("Timeout de prueba"))
                    },
                    onToggleChannelFavorite = {}
                )
            }
        }

        composeTestRule.waitUntil(timeoutMillis = 3_000L) {
            composeTestRule.onAllNodes(hasTestTag("player_error_retry")).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("player_error_retry").assertExists()
        assertEquals(0, composeTestRule.onAllNodes(hasTestTag("vod_antifreeze_shield")).fetchSemanticsNodes().size)
    }
}
