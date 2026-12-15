package cu.mitvplus.raat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import cu.mitvplus.raat.data.model.CatalogLoadState
import cu.mitvplus.raat.data.model.FavoriteSortOrder
import cu.mitvplus.raat.data.model.HomeTab
import cu.mitvplus.raat.data.model.LiveChannel
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.MediaKind
import cu.mitvplus.raat.data.model.ResolvedStream
import cu.mitvplus.raat.data.model.SeasonalThemeMode
import cu.mitvplus.raat.data.model.UserPreferencesState
import cu.mitvplus.raat.ui.PlayerTarget
import cu.mitvplus.raat.ui.components.SeasonalPlayerBottomBarEffect
import cu.mitvplus.raat.ui.screens.Media3PlayerHost
import cu.mitvplus.raat.ui.screens.VodDetailScreen
import cu.mitvplus.raat.ui.screens.WelcomeScreen
import cu.mitvplus.raat.ui.screens.XuperMobileTopBar
import cu.mitvplus.raat.ui.screens.XuperSideNavigationRail
import cu.mitvplus.raat.ui.theme.ActiveSeason
import cu.mitvplus.raat.ui.theme.LocalSeasonalPalette
import cu.mitvplus.raat.ui.theme.SeasonalThemeResolver
import cu.mitvplus.raat.ui.theme.XuperTVTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SeasonalThemeTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun seasonalTheme_welcomeAndClock_hideHolidayTextWhileKeepingAesthetics() {
        val season = SeasonalThemeResolver.resolveActiveSeason(SeasonalThemeMode.CHRISTMAS)
        val christmasPalette = SeasonalThemeResolver.paletteFor(season)
        assertEquals(ActiveSeason.CHRISTMAS, christmasPalette.season)

        composeTestRule.setContent {
            CompositionLocalProvider(LocalSeasonalPalette provides christmasPalette) {
                XuperTVTheme {
                    WelcomeScreen(
                        catalogState = CatalogLoadState.Loading,
                        onContinue = {}
                    )
                }
            }
        }
        composeTestRule.onNodeWithText(christmasPalette.splashGreeting, substring = true)
            .assertDoesNotExist()
        composeTestRule.onNodeWithText(christmasPalette.shortBadgeLabel, substring = true)
            .assertDoesNotExist()
    }

    @Test
    fun topBars_doNotRenderSeasonalBadgeTextUnderClock() {
        val season = SeasonalThemeResolver.resolveActiveSeason(SeasonalThemeMode.HALLOWEEN)
        val halloweenPalette = SeasonalThemeResolver.paletteFor(season)
        assertEquals(ActiveSeason.HALLOWEEN, halloweenPalette.season)

        composeTestRule.setContent {
            CompositionLocalProvider(LocalSeasonalPalette provides halloweenPalette) {
                XuperTVTheme {
                    if (BuildConfig.IS_MOBILE) {
                        XuperMobileTopBar(
                            activeTab = HomeTab.FEATURED,
                            onSelectTab = {},
                            onOpenSearch = {},
                            onOpenMyList = {},
                            onOpenDownloads = {},
                            onOpenSettings = {}
                        )
                    } else {
                        XuperSideNavigationRail(
                            activeTab = HomeTab.FEATURED,
                            onSelectTab = {},
                            onOpenSearch = {},
                            onOpenMyList = {},
                            onOpenSettings = {},
                            isCompactScale = false
                        )
                    }
                }
            }
        }
        composeTestRule.onNodeWithTag("nav_tab_featured").assertExists()
        composeTestRule.onNodeWithText(halloweenPalette.shortBadgeLabel, substring = true)
            .assertDoesNotExist()
    }

    @Test
    fun playerBottomBarSeasonalEffect_rendersOnlyWhenSeasonalThemeActive() {
        val christmasPalette = SeasonalThemeResolver.paletteFor(ActiveSeason.CHRISTMAS)
        composeTestRule.setContent {
            CompositionLocalProvider(LocalSeasonalPalette provides christmasPalette) {
                XuperTVTheme {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(96.dp)
                    ) {
                        SeasonalPlayerBottomBarEffect(
                            palette = christmasPalette,
                            modifier = Modifier.matchParentSize()
                        )
                    }
                }
            }
        }
        composeTestRule.onNodeWithTag("player_bottom_seasonal_effect").assertExists()
    }

    @Test
    fun playerBottomBarSeasonalEffect_hiddenWhenClassicThemeActive() {
        val classicPalette = SeasonalThemeResolver.paletteFor(ActiveSeason.NONE)
        assertEquals(ActiveSeason.NONE, classicPalette.season)
        composeTestRule.setContent {
            CompositionLocalProvider(LocalSeasonalPalette provides classicPalette) {
                XuperTVTheme {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(96.dp)
                    ) {
                        SeasonalPlayerBottomBarEffect(
                            palette = classicPalette,
                            modifier = Modifier.matchParentSize()
                        )
                    }
                }
            }
        }
        composeTestRule.onNodeWithTag("player_bottom_seasonal_effect").assertDoesNotExist()
    }

    @Test
    fun vodAndLivePlayerBottomBars_renderSeasonalEffectWhenSeasonalThemeActive() {
        val christmasPalette = SeasonalThemeResolver.paletteFor(ActiveSeason.CHRISTMAS)
        val movie = MediaItem(
            id = "vod_season_1",
            title = "Película de Prueba",
            year = 2025,
            rating = 8.0,
            durationMinutes = 100,
            kind = MediaKind.MOVIE,
            sections = setOf(HomeTab.MOVIES),
            railName = "Películas",
            genres = listOf("Drama"),
            director = "",
            cast = emptyList(),
            synopsis = "Sinopsis",
            posterUrl = "",
            backdropUrl = "",
            streamUrl = "https://example.com/movie.mp4"
        )
        composeTestRule.setContent {
            CompositionLocalProvider(LocalSeasonalPalette provides christmasPalette) {
                XuperTVTheme {
                    Media3PlayerHost(
                        externalTarget = PlayerTarget.Vod(movie),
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
                            Result.success(ResolvedStream(url = "https://example.com/movie.mp4"))
                        },
                        onToggleChannelFavorite = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("player_vod_info_container").assertExists()
        composeTestRule.onNodeWithTag("player_bottom_seasonal_effect").assertExists()
    }

    @Test
    fun liveChannelPlayerBottomBar_rendersSeasonalEffectWhenSeasonalThemeActive() {
        val halloweenPalette = SeasonalThemeResolver.paletteFor(ActiveSeason.HALLOWEEN)
        val channel = LiveChannel(
            id = "live_season_1",
            number = 1,
            name = "Canal Prueba HD",
            category = "Noticias",
            logoUrl = "",
            streamUrl = "https://example.com/live.m3u8"
        )
        composeTestRule.setContent {
            CompositionLocalProvider(LocalSeasonalPalette provides halloweenPalette) {
                XuperTVTheme {
                    Media3PlayerHost(
                        externalTarget = PlayerTarget.Live(channel),
                        isCompactScale = false,
                        allLiveChannels = listOf(channel),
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
                            Result.success(ResolvedStream(url = "https://example.com/live.m3u8"))
                        },
                        onToggleChannelFavorite = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("player_live_tech_container").assertExists()
        composeTestRule.onNodeWithTag("player_bottom_seasonal_effect").assertExists()
    }

    @Test
    fun vodDetailScreen_usesCatalogMetadataWithoutLocalizationBadge() {
        val christmasPalette = SeasonalThemeResolver.paletteFor(ActiveSeason.CHRISTMAS)
        val item = MediaItem(
            id = "cat_1",
            title = "Catalog Original Title",
            year = 2025,
            rating = 8.1,
            durationMinutes = 110,
            kind = MediaKind.MOVIE,
            sections = setOf(HomeTab.MOVIES),
            railName = "Estrenos",
            genres = listOf("Acción"),
            director = "Director",
            cast = listOf("Actor 1"),
            synopsis = "Sinopsis original del catálogo.",
            posterUrl = "",
            backdropUrl = "",
            streamUrl = "https://example.com/movie.mp4"
        )
        composeTestRule.setContent {
            CompositionLocalProvider(LocalSeasonalPalette provides christmasPalette) {
                XuperTVTheme {
                    VodDetailScreen(
                        item = item,
                        relatedItems = emptyList(),
                        preferences = UserPreferencesState(),
                        isCompactScale = false,
                        onBack = {},
                        onPlay = { _, _ -> },
                        onUpdateAudioAndSubtitles = { _, _, _, _, _, _ -> },
                        onSelectRelated = {}
                    )
                }
            }
        }
        composeTestRule.onNodeWithText("Catalog Original Title").assertExists()
        composeTestRule.onNodeWithText("Sinopsis original del catálogo.").assertExists()
        composeTestRule.onNodeWithTag("detail_localizing_badge").assertDoesNotExist()
    }
}
