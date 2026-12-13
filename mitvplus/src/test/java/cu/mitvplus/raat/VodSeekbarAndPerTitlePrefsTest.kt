package cu.mitvplus.raat

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipeRight
import androidx.media3.common.C
import androidx.test.core.app.ApplicationProvider
import cu.mitvplus.raat.data.AppUpdateUiState
import cu.mitvplus.raat.data.PreferencesRepository
import cu.mitvplus.raat.data.model.FavoriteSortOrder
import cu.mitvplus.raat.data.model.HomeTab
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.MediaKind
import cu.mitvplus.raat.data.model.PlaybackMode
import cu.mitvplus.raat.data.model.ResolvedStream
import cu.mitvplus.raat.data.model.StreamQualityVariant
import cu.mitvplus.raat.data.model.SubtitleTrackInfo
import cu.mitvplus.raat.data.model.UserPreferencesState
import cu.mitvplus.raat.ui.PlayerTarget
import cu.mitvplus.raat.ui.SettingsPanel
import cu.mitvplus.raat.ui.screens.Media3PlayerHost
import cu.mitvplus.raat.ui.screens.SettingsScreen
import cu.mitvplus.raat.ui.screens.VodSubtitleSupport
import cu.mitvplus.raat.ui.theme.XuperTVTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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
class VodSeekbarAndPerTitlePrefsTest {

  @get:Rule
  val composeTestRule = createComposeRule()

  private fun bringHerBackSample(): MediaItem = MediaItem(
    id = "4EDDB74BB2714419887F62B903B01D90",
    title = "Haz Que Regrese (Bring Her Back)",
    year = 2025,
    rating = 7.4,
    durationMinutes = 104,
    kind = MediaKind.MOVIE,
    sections = setOf(HomeTab.FEATURED, HomeTab.MOVIES),
    railName = "Destacados",
    genres = listOf("Terror", "Suspenso"),
    director = "Danny Philippou",
    cast = emptyList(),
    synopsis = "Dos hermanos descubren un ritual aterrador.",
    posterUrl = "",
    backdropUrl = "",
    streamUrl = "https://example.com/bring_her_back_media.ts",
    audioTracks = listOf("Español Latino", "Inglés"),
    subtitleLanguages = listOf("Español", "Inglés"),
    qualityVariants = listOf(
      StreamQualityVariant(
        label = "720p · Español Latino",
        heightPx = 720,
        streamUrl = "https://example.com/bring_her_back_lat.mp4",
        audioInfo = "Español Latino",
        trackIndex = 0
      ),
      StreamQualityVariant(
        label = "720p · Inglés",
        heightPx = 720,
        streamUrl = "https://example.com/bring_her_back_en.mp4",
        audioInfo = "Inglés",
        trackIndex = 1
      )
    )
  )

  @Test
  fun `vod duration fallback uses metadata minutes when player duration is unset`() {
    assertEquals(
      6_240_000L,
      VodSubtitleSupport.resolveEffectiveVodDurationMs(
        playerDurationMs = C.TIME_UNSET,
        metadataDurationMinutes = 104
      )
    )
    assertEquals(
      6_240_000L,
      VodSubtitleSupport.resolveEffectiveVodDurationMs(
        playerDurationMs = 0L,
        metadataDurationMinutes = 104
      )
    )
    assertEquals(
      5_432_000L,
      VodSubtitleSupport.resolveEffectiveVodDurationMs(
        playerDurationMs = 5_432_000L,
        metadataDurationMinutes = 104
      )
    )
    assertEquals("Inglés", VodSubtitleSupport.resolveAudioPreferenceChoice("EN"))
    assertEquals("Español Latino", VodSubtitleSupport.resolveAudioPreferenceChoice("Latino"))
    assertEquals(null, VodSubtitleSupport.resolveAudioPreferenceChoice("Audio 1"))
    assertTrue(VodSubtitleSupport.preferredAudioLanguagesFor("Español Latino").contains("es-419"))
    assertTrue(VodSubtitleSupport.preferredAudioLanguagesFor("Original").isEmpty())
  }

  @OptIn(ExperimentalTestApi::class)
  @Test
  fun `vod unified osd matches live bar hides actions until dpad right on tv and quick seeks via background free overlay`() {
    val movie = bringHerBackSample()
    val savedPositions = mutableListOf<Long>()
    val savedDurations = mutableListOf<Long>()

    composeTestRule.setContent {
      XuperTVTheme {
        Media3PlayerHost(
          externalTarget = PlayerTarget.Vod(item = movie, startPositionMs = 0L),
          isCompactScale = false,
          allLiveChannels = emptyList(),
          isLiveFavoritesMode = false,
          favoriteSortOrder = FavoriteSortOrder.BY_NAME_ASC,
          preferences = UserPreferencesState(),
          effectiveVodPlaybackMode = PlaybackMode.NORMAL,
          onTargetChanged = {},
          onClosePlayer = {},
          onSaveVodProgress = { _, _, pos, dur ->
            savedPositions += pos
            savedDurations += dur
          },
          onSetPerTitlePlaybackMode = { _, _ -> },
          onToggleLiveFavoritesMode = {},
          onCycleFavoriteSortOrder = {},
          onUpdateAspectRatio = {},
          onUpdatePreferredResolution = {},
          onUpdateAudioAndSubs = { _, _, _, _, _, _ -> },
          onResolvePlayback = { _, _, _, _ ->
            delay(15_000L)
            Result.success(ResolvedStream(url = "https://example.com/bring_her_back_media.ts"))
          },
          onToggleChannelFavorite = {},
          onToggleMyList = {}
        )
      }
    }

    composeTestRule.waitForIdle()
    // Unified VOD bottom bar shows poster, info, non-selectable progress bar, and elapsed/total times
    composeTestRule.onNodeWithTag("player_bottom_vod_photo").assertExists()
    composeTestRule.onNodeWithTag("player_vod_info_container").assertExists()
    composeTestRule.onNodeWithTag("vod_osd_progress_bar").assertExists()
    composeTestRule.onNodeWithTag("vod_modern_osd_dock").assertDoesNotExist()
    composeTestRule.onNodeWithTag("vod_seekbar").assertDoesNotExist()
    composeTestRule.onNodeWithTag("player_rewind_15s_button").assertDoesNotExist()
    composeTestRule.onNodeWithTag("player_forward_15s_button").assertDoesNotExist()
    composeTestRule.onAllNodes(hasText("01:44:00", substring = true))[0].assertExists()

    if (!BuildConfig.IS_MOBILE) {
      // TV: Action buttons remain hidden initially just like Live TV until DPAD_RIGHT
      composeTestRule.onNodeWithTag("player_play_pause_button").assertDoesNotExist()
      composeTestRule.onNodeWithTag("player_settings_button").assertDoesNotExist()

      composeTestRule.onRoot().performKeyInput {
        pressKey(Key.DirectionRight)
      }
      composeTestRule.waitUntil(timeoutMillis = 2_000L) {
        composeTestRule.onAllNodes(hasTestTag("player_play_pause_button")).fetchSemanticsNodes().isNotEmpty()
      }
      composeTestRule.onNodeWithTag("player_settings_button").assertExists()
      composeTestRule.onNodeWithTag("player_next_episode_button").assertDoesNotExist()
      composeTestRule.onNodeWithTag("player_episodes_button").assertDoesNotExist()

      composeTestRule.waitUntil(timeoutMillis = 2_000L) {
        runCatching {
          composeTestRule.onNodeWithTag("player_play_pause_button").assertIsFocused()
          true
        }.getOrDefault(false)
      }
      composeTestRule.onRoot().performKeyInput {
        pressKey(Key.DirectionUp)
      }
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("vod_osd_progress_bar").assertIsNotFocused()
      composeTestRule.onNodeWithTag("player_play_pause_button").assertIsFocused()

      // Dismiss OSD, then seek using background-free hidden quick-seek bar via DPAD_RIGHT + Enter
      composeTestRule.onRoot().performKeyInput { pressKey(Key.Back) }
      composeTestRule.waitUntil(timeoutMillis = 2_000L) {
        composeTestRule.onAllNodes(hasTestTag("player_vod_info_container")).fetchSemanticsNodes().isEmpty()
      }
      composeTestRule.onRoot().performKeyInput {
        pressKey(Key.DirectionRight)
      }
      composeTestRule.waitUntil(timeoutMillis = 2_000L) {
        composeTestRule.onAllNodes(hasTestTag("vod_silent_seek_indicator")).fetchSemanticsNodes().isNotEmpty()
      }
      composeTestRule.onRoot().performKeyInput {
        pressKey(Key.Enter)
      }
      composeTestRule.waitForIdle()
      assertTrue(savedPositions.any { it > 0L })
      assertTrue(savedDurations.any { it == 6_240_000L })
      composeTestRule.onNodeWithTag("player_play_pause_button").assertDoesNotExist()
    } else {
      // Mobile: Action buttons appear directly in touch OSD
      composeTestRule.onNodeWithTag("player_play_pause_button").assertExists()
      composeTestRule.onNodeWithTag("player_settings_button").assertExists()

      // Swipe right or double-tap right side triggers background-free quick-seek overlay without opening button OSD
      composeTestRule.onNodeWithTag("player_touch_surface").performTouchInput {
        doubleClick(Offset(width * 0.8f, height * 0.5f))
      }
      composeTestRule.waitUntil(timeoutMillis = 2_000L) {
        composeTestRule.onAllNodes(hasTestTag("vod_silent_seek_indicator")).fetchSemanticsNodes().isNotEmpty()
      }
      composeTestRule.onNodeWithTag("player_play_pause_button").assertDoesNotExist()
      composeTestRule.mainClock.advanceTimeBy(900L)
      composeTestRule.waitForIdle()
      assertTrue(savedPositions.any { it > 0L })
      assertTrue(savedDurations.any { it == 6_240_000L })

      // Horizontal touch swipe scrub also works smoothly
      composeTestRule.onNodeWithTag("player_touch_surface").performTouchInput {
        swipeRight(startX = width * 0.2f, endX = width * 0.7f)
      }
      composeTestRule.waitUntil(timeoutMillis = 2_000L) {
        savedPositions.size >= 2
      }
      composeTestRule.onNodeWithTag("player_play_pause_button").assertDoesNotExist()
    }
  }

  @OptIn(ExperimentalTestApi::class)
  @Test
  fun `series vod osd shows season and episode label and reveals next episodes settings on dpad right`() {
    val ep3 = cu.mitvplus.raat.data.model.EpisodeItem(
      id = "ser_ep_3",
      seasonNumber = 2,
      episodeNumber = 3,
      title = "El Regreso",
      durationMinutes = 48,
      streamUrl = "https://example.com/s2e3.mp4",
      synopsis = "Capítulo 3"
    )
    val series = MediaItem(
      id = "ser_osd_1",
      title = "Mi Serie Favorita",
      year = 2025,
      rating = 8.5,
      durationMinutes = 48,
      kind = MediaKind.SERIES,
      sections = setOf(HomeTab.SERIES),
      railName = "Series",
      genres = listOf("Drama"),
      director = "Dir",
      cast = emptyList(),
      synopsis = "Sinopsis",
      posterUrl = "",
      backdropUrl = "",
      streamUrl = "",
      seasons = listOf(
        cu.mitvplus.raat.data.model.SeasonInfo(
          seasonNumber = 2,
          title = "Temporada 2",
          episodes = listOf(ep3)
        )
      )
    )

    composeTestRule.setContent {
      XuperTVTheme {
        Media3PlayerHost(
          externalTarget = PlayerTarget.Vod(item = series, episode = ep3, startPositionMs = 0L),
          isCompactScale = false,
          allLiveChannels = emptyList(),
          isLiveFavoritesMode = false,
          favoriteSortOrder = FavoriteSortOrder.BY_NAME_ASC,
          preferences = UserPreferencesState(),
          effectiveVodPlaybackMode = PlaybackMode.NORMAL,
          onTargetChanged = {},
          onClosePlayer = {},
          onSaveVodProgress = { _, _, _, _ -> },
          onSetPerTitlePlaybackMode = { _, _ -> },
          onToggleLiveFavoritesMode = {},
          onCycleFavoriteSortOrder = {},
          onUpdateAspectRatio = {},
          onUpdatePreferredResolution = {},
          onUpdateAudioAndSubs = { _, _, _, _, _, _ -> },
          onResolvePlayback = { _, _, _, _ ->
            delay(15_000L)
            Result.success(ResolvedStream(url = ep3.streamUrl))
          },
          onToggleChannelFavorite = {},
          onToggleMyList = {}
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("player_bottom_vod_photo").assertExists()
    composeTestRule.onNodeWithTag("player_vod_info_container").assertExists()
    composeTestRule.onNodeWithTag("vod_osd_progress_bar").assertExists()
    composeTestRule.onAllNodes(hasText("Mi Serie Favorita", substring = true))[0].assertExists()
    composeTestRule.onAllNodes(hasText("T2 · E3", substring = true))[0].assertExists()
    composeTestRule.onAllNodes(hasText("48:00", substring = true))[0].assertExists()

    if (!BuildConfig.IS_MOBILE) {
      composeTestRule.onNodeWithTag("player_next_episode_button").assertDoesNotExist()
      composeTestRule.onNodeWithTag("player_episodes_button").assertDoesNotExist()
      composeTestRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
      composeTestRule.waitUntil(timeoutMillis = 2_000L) {
        composeTestRule.onAllNodes(hasTestTag("player_play_pause_button")).fetchSemanticsNodes().isNotEmpty()
      }
    }
    composeTestRule.onNodeWithTag("player_play_pause_button").assertExists()
    composeTestRule.onNodeWithTag("player_next_episode_button").assertExists()
    composeTestRule.onNodeWithTag("player_episodes_button").assertExists()
    composeTestRule.onNodeWithTag("player_settings_button").assertExists()
  }

  @Test
  fun `per vod subtitle and audio changes isolate to that vod without mutating global defaults`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = PreferencesRepository(context)

    // Ensure clean baseline global defaults: subtitles OFF, Español, Español Latino
    repo.updatePlaybackSettings(
      subtitleEnabled = false,
      subtitleLanguage = "Español",
      audioLanguage = "Español Latino"
    )

    val bringHerBack = bringHerBackSample()
    val otherVodId = "vod_other_title_999"

    // Change subtitle + audio ONLY for Bring Her Back
    repo.setPerTitleAudioAndSubtitles(
      mediaId = bringHerBack.id,
      audioLanguage = "Inglés",
      subtitleEnabled = true,
      subtitleLanguage = "Inglés"
    )

    val state = repo.preferencesFlow.first()
    // Global defaults MUST remain untouched
    assertFalse(state.subtitleEnabled)
    assertEquals("Español", state.subtitleLanguage)
    assertEquals("Español Latino", state.audioLanguage)

    // Bring Her Back gets its own overrides
    val bringHerBackEffective = state.effectivePreferencesForVod(bringHerBack.id)
    assertTrue(bringHerBackEffective.subtitleEnabled)
    assertEquals("Inglés", bringHerBackEffective.subtitleLanguage)
    assertEquals("Inglés", bringHerBackEffective.audioLanguage)

    // Any other VOD stays on the untouched global defaults
    val otherEffective = state.effectivePreferencesForVod(otherVodId)
    assertFalse(otherEffective.subtitleEnabled)
    assertEquals("Español", otherEffective.subtitleLanguage)
    assertEquals("Español Latino", otherEffective.audioLanguage)
  }

  @OptIn(ExperimentalTestApi::class)
  @Test
  fun `in player subtitle and audio variant switches persist only via per vod callback`() {
    val movie = bringHerBackSample()
    var globalUpdates = 0
    val vodUpdates = mutableListOf<Triple<String, String?, Boolean?>>()

    composeTestRule.setContent {
      XuperTVTheme {
        Media3PlayerHost(
          externalTarget = PlayerTarget.Vod(item = movie, startPositionMs = 0L),
          isCompactScale = false,
          allLiveChannels = emptyList(),
          isLiveFavoritesMode = false,
          favoriteSortOrder = FavoriteSortOrder.BY_NAME_ASC,
          preferences = UserPreferencesState(
            subtitleEnabled = false,
            subtitleLanguage = "Español",
            audioLanguage = "Español Latino"
          ),
          effectiveVodPlaybackMode = PlaybackMode.NORMAL,
          onTargetChanged = {},
          onClosePlayer = {},
          onSaveVodProgress = { _, _, _, _ -> },
          onSetPerTitlePlaybackMode = { _, _ -> },
          onToggleLiveFavoritesMode = {},
          onCycleFavoriteSortOrder = {},
          onUpdateAspectRatio = {},
          onUpdatePreferredResolution = {},
          onUpdateAudioAndSubs = { _, _, _, _, _, _ -> globalUpdates += 1 },
          onUpdateVodAudioAndSubs = { mediaId, audio, subEnabled, _, _, _, _ ->
            vodUpdates += Triple(mediaId, audio, subEnabled)
          },
          onResolvePlayback = { _, _, _, _ ->
            Result.success(
              ResolvedStream(
                url = "https://example.com/bring_her_back_lat.mp4",
                qualityVariants = movie.qualityVariants,
                subtitles = listOf(
                  SubtitleTrackInfo(
                    language = "es",
                    url = "https://subs.example.com/bring_es.vtt",
                    format = "vtt"
                  )
                )
              )
            )
          },
          onToggleChannelFavorite = {},
          onToggleMyList = {}
        )
      }
    }

    composeTestRule.waitForIdle()
    if (!BuildConfig.IS_MOBILE) {
      composeTestRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
      composeTestRule.waitUntil(timeoutMillis = 2_000L) {
        composeTestRule.onAllNodes(hasTestTag("player_settings_button")).fetchSemanticsNodes().isNotEmpty()
      }
    }
    composeTestRule.onNodeWithTag("player_settings_button").performClick()
    composeTestRule.waitUntil(timeoutMillis = 2_000L) {
      composeTestRule.onAllNodes(hasTestTag("player_open_audio_subs")).fetchSemanticsNodes().isNotEmpty()
    }

    // Switching multi-audio stream variant inside player settings saves Inglés per-VOD without touching global callback
    composeTestRule.onNodeWithTag("quality_variant_720_1").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    assertEquals(0, globalUpdates)
    assertTrue(vodUpdates.any { it.first == movie.id && it.second == "Inglés" })

    // Toggling subtitles ON inside Audio y Subtítulos saves subtitleEnabled=true ONLY for this VOD
    composeTestRule.onNodeWithTag("player_open_audio_subs").performScrollTo().performClick()
    composeTestRule.waitUntil(timeoutMillis = 2_000L) {
      composeTestRule.onAllNodes(hasTestTag("audio_subs_toggle")).fetchSemanticsNodes().isNotEmpty()
    }
    composeTestRule.onNodeWithTag("audio_subs_toggle").performScrollTo().performClick()
    composeTestRule.waitForIdle()

    assertEquals(0, globalUpdates)
    assertTrue(vodUpdates.any { it.first == movie.id && it.third == true })
  }

  @Test
  fun `settings subtitles and audio panel allows changing global default audio language`() {
    var prefs by mutableStateOf(UserPreferencesState())
    var updatedGlobalAudio: String? = null

    composeTestRule.setContent {
      XuperTVTheme {
        SettingsScreen(
          initialPanel = SettingsPanel.SUBTITLES,
          preferences = prefs,
          allVodItems = emptyList(),
          diagnosticResults = emptyList(),
          isRunningDiagnostics = false,
          m3uStatusMessage = null,
          isM3uBusy = false,
          updateState = AppUpdateUiState(),
          onUpdatePlayback = { _, _, _, subEnabled, _, audioLang, _, _, _ ->
            if (audioLang != null) {
              updatedGlobalAudio = audioLang
              prefs = prefs.copy(audioLanguage = audioLang)
            }
            if (subEnabled != null) {
              prefs = prefs.copy(subtitleEnabled = subEnabled)
            }
          },
          onToggleM3uSource = {},
          onAddCustomM3uSource = { _, _ -> },
          onRemoveM3uSource = {},
          onRunDiagnostics = {},
          onCheckForUpdates = {},
          onDownloadAndInstallUpdate = {},
          onClearWatchHistory = {},
          onRemoveSavedTitle = {},
          onOpenDetail = {},
          onBack = {}
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("settings_audio_lang_ingles").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    assertEquals("Inglés", updatedGlobalAudio)
    assertEquals("Inglés", prefs.audioLanguage)
  }
}
