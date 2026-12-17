package cu.mitvplus.raat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.pressKey
import cu.mitvplus.raat.data.AppUpdateUiState
import cu.mitvplus.raat.data.DefaultFavoriteChannels
import cu.mitvplus.raat.data.model.CatalogLoadState
import cu.mitvplus.raat.data.model.CatalogRail
import cu.mitvplus.raat.data.model.FavoriteSortOrder
import cu.mitvplus.raat.data.model.HomeTab
import cu.mitvplus.raat.data.model.LiveChannel
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.MediaKind
import cu.mitvplus.raat.data.model.ResolvedStream
import cu.mitvplus.raat.data.model.UserPreferencesState
import cu.mitvplus.raat.data.model.WatchHistoryEntry
import cu.mitvplus.raat.ui.PlayerTarget
import cu.mitvplus.raat.ui.SettingsPanel
import cu.mitvplus.raat.ui.screens.HomeTvFocusBridge
import cu.mitvplus.raat.ui.screens.LiveTvHomeContent
import cu.mitvplus.raat.ui.screens.Media3PlayerHost
import cu.mitvplus.raat.ui.screens.SettingsScreen
import cu.mitvplus.raat.ui.screens.VodCategoryHomeContent
import cu.mitvplus.raat.ui.screens.VodDetailScreen
import cu.mitvplus.raat.ui.screens.XuperSideNavigationRail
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
@Config(sdk = [36], qualifiers = "w960dp-h540dp-land")
class FireTvNavigationAndUxFixesTest {

  @get:Rule
  val composeTestRule = createComposeRule()

  private fun sampleMovie(id: String = "mv_bring_her_back", title: String = "Bring Her Back"): MediaItem = MediaItem(
    id = id,
    title = title,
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
    streamUrl = "https://example.com/movie.mp4"
  )

  private fun sampleChannel(id: String, num: Int, name: String): LiveChannel = LiveChannel(
    id = id,
    number = num,
    name = name,
    category = "Entretenimiento",
    logoUrl = "",
    streamUrl = "https://example.com/$id.m3u8"
  )

  @OptIn(ExperimentalTestApi::class)
  @Test
  fun `firetv vod left and right seek silently without full osd while up down ok show osd`() {
    if (BuildConfig.IS_MOBILE) return
    val movie = sampleMovie()
    val savedPositions = mutableListOf<Long>()

    composeTestRule.setContent {
      XuperTVTheme {
        Media3PlayerHost(
          externalTarget = PlayerTarget.Vod(item = movie, startPositionMs = 0L),
          isCompactScale = false,
          allLiveChannels = emptyList(),
          isLiveFavoritesMode = false,
          favoriteSortOrder = FavoriteSortOrder.BY_NAME_ASC,
          preferences = UserPreferencesState(),
          onTargetChanged = {},
          onClosePlayer = {},
          onSaveVodProgress = { _, _, pos, _ -> savedPositions += pos },
          onToggleLiveFavoritesMode = {},
          onCycleFavoriteSortOrder = {},
          onUpdateAspectRatio = {},
          onUpdatePreferredResolution = {},
          onUpdateAudioAndSubs = { _, _, _, _, _, _ -> },
          onResolvePlayback = { _, _, _, _ ->
            delay(15_000L)
            Result.success(ResolvedStream(url = movie.streamUrl))
          },
          onToggleChannelFavorite = {}
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("player_vod_info_container").assertExists()
    composeTestRule.onNodeWithTag("player_play_pause_button").assertDoesNotExist()

    // Dismiss initial OSD
    composeTestRule.onRoot().performKeyInput { pressKey(Key.Back) }
    composeTestRule.waitUntil(timeoutMillis = 2_000L) {
      composeTestRule.onAllNodes(hasTestTag("player_vod_info_container")).fetchSemanticsNodes().isEmpty()
    }

    // Pressing DPAD_RIGHT seeks silently without revealing OSD info or buttons
    composeTestRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
    composeTestRule.waitUntil(timeoutMillis = 2_000L) {
      composeTestRule.onAllNodes(hasTestTag("vod_silent_seek_indicator")).fetchSemanticsNodes().isNotEmpty()
    }
    composeTestRule.onNodeWithTag("player_vod_info_container").assertDoesNotExist()
    composeTestRule.onNodeWithTag("player_play_pause_button").assertDoesNotExist()
    composeTestRule.onNodeWithTag("player_settings_button").assertDoesNotExist()

    // Pressing DPAD_LEFT keeps OSD hidden
    composeTestRule.onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("vod_silent_seek_indicator").assertExists()
    composeTestRule.onNodeWithTag("player_play_pause_button").assertDoesNotExist()

    // Advance clock for debounced silent scrub commit; OSD must stay hidden
    composeTestRule.onRoot().performKeyInput {
      pressKey(Key.DirectionRight)
      pressKey(Key.DirectionRight)
    }
    composeTestRule.mainClock.advanceTimeBy(900L)
    composeTestRule.waitForIdle()
    assertTrue(savedPositions.any { it > 0L })
    composeTestRule.onNodeWithTag("player_play_pause_button").assertDoesNotExist()

    // Pressing DPAD_UP reveals VOD info bar, then DPAD_RIGHT reveals action buttons
    composeTestRule.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
    composeTestRule.waitUntil(timeoutMillis = 2_000L) {
      composeTestRule.onAllNodes(hasTestTag("player_vod_info_container")).fetchSemanticsNodes().isNotEmpty()
    }
    composeTestRule.onNodeWithTag("vod_silent_seek_indicator").assertDoesNotExist()
    composeTestRule.onNodeWithTag("player_play_pause_button").assertDoesNotExist()
    composeTestRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
    composeTestRule.waitUntil(timeoutMillis = 2_000L) {
      composeTestRule.onAllNodes(hasTestTag("player_play_pause_button")).fetchSemanticsNodes().isNotEmpty()
    }

    // Hide OSD again, pressing DPAD_DOWN reveals VOD info bar
    composeTestRule.onRoot().performKeyInput { pressKey(Key.Back) }
    composeTestRule.waitUntil(timeoutMillis = 2_000L) {
      composeTestRule.onAllNodes(hasTestTag("player_vod_info_container")).fetchSemanticsNodes().isEmpty()
    }
    composeTestRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
    composeTestRule.waitUntil(timeoutMillis = 2_000L) {
      composeTestRule.onAllNodes(hasTestTag("player_vod_info_container")).fetchSemanticsNodes().isNotEmpty()
    }

    // Hide OSD again, pressing Enter/OK reveals VOD info bar
    composeTestRule.onRoot().performKeyInput { pressKey(Key.Back) }
    composeTestRule.waitUntil(timeoutMillis = 2_000L) {
      composeTestRule.onAllNodes(hasTestTag("player_vod_info_container")).fetchSemanticsNodes().isEmpty()
    }
    composeTestRule.onRoot().performKeyInput { pressKey(Key.Enter) }
    composeTestRule.waitUntil(timeoutMillis = 2_000L) {
      composeTestRule.onAllNodes(hasTestTag("player_vod_info_container")).fetchSemanticsNodes().isNotEmpty()
    }
  }

  @OptIn(ExperimentalTestApi::class)
  @Test
  fun `firetv live up down channel zap shows bottom channel info bar without full osd`() {
    if (BuildConfig.IS_MOBILE) return
    val ch1 = sampleChannel("ch_1", 1, "Canal 1 HD")
    val ch2 = sampleChannel("ch_2", 2, "Canal 2 HD")
    val ch3 = sampleChannel("ch_3", 3, "Canal 3 HD")
    val switchedIds = mutableListOf<String>()

    composeTestRule.setContent {
      XuperTVTheme {
        Media3PlayerHost(
          externalTarget = PlayerTarget.Live(ch1),
          isCompactScale = false,
          allLiveChannels = listOf(ch1, ch2, ch3),
          isLiveFavoritesMode = false,
          favoriteSortOrder = FavoriteSortOrder.BY_NUMBER,
          preferences = UserPreferencesState(),
          onTargetChanged = { target ->
            if (target is PlayerTarget.Live) {
              switchedIds += target.channel.id
            }
          },
          onClosePlayer = {},
          onSaveVodProgress = { _, _, _, _ -> },
          onToggleLiveFavoritesMode = {},
          onCycleFavoriteSortOrder = {},
          onUpdateAspectRatio = {},
          onUpdatePreferredResolution = {},
          onUpdateAudioAndSubs = { _, _, _, _, _, _ -> },
          onResolvePlayback = { _, _, _, _ ->
            delay(15_000L)
            Result.success(ResolvedStream(url = "https://example.com/live.m3u8"))
          },
          onToggleChannelFavorite = {}
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onRoot().performKeyInput { pressKey(Key.Back) }
    composeTestRule.waitUntil(timeoutMillis = 2_000L) {
      composeTestRule.onAllNodes(hasTestTag("player_fav_button")).fetchSemanticsNodes().isEmpty()
    }

    // Zap down to next channel: bottom identification banner appears while full OSD stays hidden
    composeTestRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
    composeTestRule.waitUntil(timeoutMillis = 2_000L) {
      composeTestRule.onAllNodes(hasTestTag("player_live_zap_banner")).fetchSemanticsNodes().isNotEmpty()
    }
    assertEquals("ch_2", switchedIds.lastOrNull())
    composeTestRule.onAllNodes(hasText("Canal 2 HD"))[0].assertExists()
    composeTestRule.onNodeWithTag("player_fav_button").assertDoesNotExist()

    // Zap up back to Canal 1 HD: banner updates immediately
    composeTestRule.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
    composeTestRule.waitUntil(timeoutMillis = 2_000L) {
      switchedIds.lastOrNull() == "ch_1" &&
        composeTestRule.onAllNodes(hasText("Canal 1 HD")).fetchSemanticsNodes().isNotEmpty()
    }
    composeTestRule.onNodeWithTag("player_live_zap_banner").assertExists()
    composeTestRule.onNodeWithTag("player_fav_button").assertDoesNotExist()
  }

  @OptIn(ExperimentalTestApi::class)
  @Test
  fun `firetv vod home retains focus going down halfway and back up to top and sidebar`() {
    if (BuildConfig.IS_MOBILE) return
    val rails = (0..7).map { r ->
      CatalogRail(
        title = "Categoría $r",
        items = (0..3).map { c ->
          sampleMovie(id = "r${r}_c$c", title = "Película $r-$c")
        }
      )
    }

    composeTestRule.setContent {
      XuperTVTheme {
        var rememberedKey by remember { mutableStateOf<String?>(null) }
        val bridge = remember { HomeTvFocusBridge() }
        Row(modifier = Modifier.fillMaxSize()) {
          XuperSideNavigationRail(
            activeTab = HomeTab.FEATURED,
            onSelectTab = {},
            onOpenSearch = {},
            onOpenMyList = {},
            onOpenSettings = {},
            isCompactScale = false,
            initialHomeTabFocusPending = true,
            lastFocusedKey = rememberedKey,
            focusBridge = bridge,
            onRememberFocus = { rememberedKey = it },
            onConsumeInitialHomeFocus = {}
          )
          VodCategoryHomeContent(
            tab = HomeTab.FEATURED,
            catalogState = CatalogLoadState.Ready("Ok"),
            rails = rails,
            watchHistory = emptyMap(),
            allVodItems = rails.flatMap { it.items },
            isCompactScale = false,
            lastFocusedKey = rememberedKey,
            focusBridge = bridge,
            onRememberFocus = { rememberedKey = it },
            onRetryCatalog = {},
            onOpenDetail = {},
            onPlayImmediate = {},
            onExploreSection = { _, _ -> }
          )
        }
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("nav_tab_featured").assertIsFocused()

    // Enter rail 0 first card
    composeTestRule.onNodeWithTag("nav_tab_featured").performKeyInput { pressKey(Key.DirectionRight) }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("rail_card_r0_c0").assertIsFocused()

    // Step halfway down across 4 category rails without dropping focus
    repeat(4) { step ->
      composeTestRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
      composeTestRule.waitUntil(timeoutMillis = 2_000L) {
        runCatching {
          composeTestRule.onNodeWithTag("rail_card_r${step + 1}_c0").assertIsFocused()
          true
        }.getOrDefault(false)
      }
    }
    composeTestRule.onNodeWithTag("rail_card_r4_c0").assertIsFocused()

    // Return to sidebar from halfway down, then re-enter right back to rail 4
    composeTestRule.onNodeWithTag("rail_card_r4_c0").performKeyInput { pressKey(Key.DirectionLeft) }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("nav_tab_featured").assertIsFocused()

    composeTestRule.onNodeWithTag("nav_tab_featured").performKeyInput { pressKey(Key.DirectionRight) }
    composeTestRule.waitUntil(timeoutMillis = 2_000L) {
      runCatching {
        composeTestRule.onNodeWithTag("rail_card_r4_c0").assertIsFocused()
        true
      }.getOrDefault(false)
    }

    // Step all the way back up to rail 0 without losing focus
    for (targetRow in 3 downTo 0) {
      composeTestRule.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
      composeTestRule.waitUntil(timeoutMillis = 2_000L) {
        runCatching {
          composeTestRule.onNodeWithTag("rail_card_r${targetRow}_c0").assertIsFocused()
          true
        }.getOrDefault(false)
      }
    }
    composeTestRule.onNodeWithTag("rail_card_r0_c0").assertIsFocused()

    composeTestRule.onNodeWithTag("rail_card_r0_c0").performKeyInput { pressKey(Key.DirectionLeft) }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("nav_tab_featured").assertIsFocused()
  }

  @OptIn(ExperimentalTestApi::class)
  @Test
  fun `firetv live exit focus restores to channel selected via drawer instead of search button`() {
    if (BuildConfig.IS_MOBILE) return
    val channels = (1..12).map { idx -> sampleChannel("ch_$idx", idx, "Canal $idx HD") }

    composeTestRule.setContent {
      XuperTVTheme {
        var activeLiveTarget by remember { mutableStateOf<PlayerTarget?>(PlayerTarget.Live(channels[0])) }
        var selectedLiveChannelId by remember { mutableStateOf(channels[0].id) }
        var focusRestoreNonce by remember { mutableIntStateOf(0) }
        var handledRestoreNonce by remember { mutableIntStateOf(0) }
        var rememberedLiveFocusKey by remember { mutableStateOf<String?>("home_live_ch_${channels[0].id}") }
        val bridge = remember { HomeTvFocusBridge() }
        val gridState = rememberLazyGridState()
        val pendingRestore = if (focusRestoreNonce > handledRestoreNonce) focusRestoreNonce else 0
        val isFullscreen = activeLiveTarget != null

        Box(modifier = Modifier.fillMaxSize()) {
          Row(
            modifier = Modifier
              .fillMaxSize()
              .focusProperties { canFocus = !isFullscreen }
          ) {
            XuperSideNavigationRail(
              activeTab = HomeTab.LIVE,
              onSelectTab = {},
              onOpenSearch = {},
              onOpenMyList = {},
              onOpenSettings = {},
              isCompactScale = false,
              initialHomeTabFocusPending = false,
              lastFocusedKey = rememberedLiveFocusKey,
              focusRestoreNonce = pendingRestore,
              suppressPassiveFocusMemory = isFullscreen || pendingRestore > 0,
              focusBridge = bridge,
              onRememberFocus = { rememberedLiveFocusKey = it },
              onConsumeRestoreNonce = { if (it > handledRestoreNonce) handledRestoreNonce = it }
            )
            LiveTvHomeContent(
              channels = channels,
              selectedChannelId = selectedLiveChannelId,
              favoriteIds = emptySet(),
              favoriteSortOrder = FavoriteSortOrder.BY_NUMBER,
              categories = listOf("Todos"),
              activeCategory = "Todos",
              favoritesOnly = false,
              m3uSources = emptyList(),
              m3uStatusMessage = null,
              isM3uBusy = false,
              isCompactScale = false,
              gridState = gridState,
              lastFocusedKey = rememberedLiveFocusKey,
              focusRestoreNonce = pendingRestore,
              focusBridge = bridge,
              onConsumeRestoreNonce = { if (it > handledRestoreNonce) handledRestoreNonce = it },
              onRememberFocus = {
                if (pendingRestore == 0 && !isFullscreen) {
                  rememberedLiveFocusKey = it
                }
              },
              onOpenLiveSearch = {},
              onPlayFullscreen = { activeLiveTarget = PlayerTarget.Live(it) },
              onToggleFavorite = {},
              onSelectCategory = {},
              onToggleFavoritesOnly = {},
              onCycleFavoriteSortOrder = {},
              onToggleM3uSource = {},
              onAddCustomM3uSource = { _, _ -> },
              onRemoveM3uSource = {}
            )
          }

          activeLiveTarget?.let { target ->
            Media3PlayerHost(
              externalTarget = target,
              isCompactScale = false,
              allLiveChannels = channels,
              isLiveFavoritesMode = false,
              favoriteSortOrder = FavoriteSortOrder.BY_NUMBER,
              preferences = UserPreferencesState(),
              onTargetChanged = { nextTarget ->
                if (nextTarget is PlayerTarget.Live) {
                  activeLiveTarget = nextTarget
                  selectedLiveChannelId = nextTarget.channel.id
                  rememberedLiveFocusKey = "home_live_ch_${nextTarget.channel.id}"
                }
              },
              onClosePlayer = {
                val lastCh = (activeLiveTarget as? PlayerTarget.Live)?.channel
                if (lastCh != null) {
                  selectedLiveChannelId = lastCh.id
                  rememberedLiveFocusKey = "home_live_ch_${lastCh.id}"
                }
                activeLiveTarget = null
                focusRestoreNonce += 1
              },
              onSaveVodProgress = { _, _, _, _ -> },
              onToggleLiveFavoritesMode = {},
              onCycleFavoriteSortOrder = {},
              onUpdateAspectRatio = {},
              onUpdatePreferredResolution = {},
              onUpdateAudioAndSubs = { _, _, _, _, _, _ -> },
              onResolvePlayback = { _, _, _, _ ->
                delay(15_000L)
                Result.success(ResolvedStream(url = "https://example.com/live.m3u8"))
              },
              onToggleChannelFavorite = {}
            )
          }
        }
      }
    }

    composeTestRule.waitForIdle()
    // Hide OSD, press Right to open channel selector drawer, select channel 10
    composeTestRule.onRoot().performKeyInput { pressKey(Key.Back) }
    composeTestRule.waitUntil(timeoutMillis = 2_000L) {
      composeTestRule.onAllNodes(hasTestTag("player_fav_button")).fetchSemanticsNodes().isEmpty()
    }
    composeTestRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
    composeTestRule.waitUntil(timeoutMillis = 2_000L) {
      composeTestRule.onAllNodes(hasTestTag("player_drawer_ch_ch_1")).fetchSemanticsNodes().isNotEmpty()
    }
    composeTestRule.onNodeWithTag("player_drawer_ch_ch_10").performClick()
    composeTestRule.waitForIdle()

    // Exit player cleanly via Back -> Back (since switching via drawer opens OSD, Back hides OSD, second Back exits)
    composeTestRule.onRoot().performKeyInput { pressKey(Key.Back) }
    composeTestRule.waitUntil(timeoutMillis = 2_000L) {
      composeTestRule.onAllNodes(hasTestTag("player_fav_button")).fetchSemanticsNodes().isEmpty()
    }
    composeTestRule.onRoot().performKeyInput { pressKey(Key.Back) }

    // Focus must restore to Canal 10 HD card, NOT Search button!
    composeTestRule.waitUntil(timeoutMillis = 3_000L) {
      runCatching {
        composeTestRule.onNodeWithTag("live_channel_row_ch_10").assertIsFocused()
        true
      }.getOrDefault(false)
    }
  }

  @Test
  fun `default favorite channels matching normalizes names reliably`() {
    val channels = listOf(
      sampleChannel("id_estrellas", 1, "Canal de las Estrellas"),
      sampleChannel("id_hbo", 2, "HBO HD"),
      sampleChannel("id_caracol", 3, "Caracol Col. HD"),
      sampleChannel("id_other", 4, "Canal Random 99")
    )
    val (ids, keys) = DefaultFavoriteChannels.findNewlyMatchedFavorites(channels, emptySet())
    assertTrue("id_estrellas" in ids)
    assertTrue("id_hbo" in ids)
    assertTrue("id_caracol" in ids)
    assertTrue("id_other" !in ids)
    assertTrue("hbo_hd" in keys)
  }

  @Test
  fun `vod removes my list button on detail and vod player while live star and settings history remain`() {
    val movie = sampleMovie()
    val channel = sampleChannel("ch_live_1", 1, "Canal Live")

    composeTestRule.setContent {
      XuperTVTheme {
        VodDetailScreen(
          item = movie,
          relatedItems = emptyList(),
          preferences = UserPreferencesState(myListIds = setOf(movie.id)),
          isCompactScale = false,
          onBack = {},
          onPlay = { _, _ -> },
          onUpdateAudioAndSubtitles = { _, _, _, _, _, _ -> },
          onSelectRelated = {}
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("detail_lazy_column")
      .performScrollToNode(hasTestTag("detail_play_button"))
    composeTestRule.onNodeWithTag("detail_play_button").assertExists()
    composeTestRule.onNodeWithTag("detail_mylist_button").assertDoesNotExist()
  }

  @Test
  fun `vod player hides star button while live player keeps channel favorite star button`() {
    val movie = sampleMovie()
    composeTestRule.setContent {
      XuperTVTheme {
        Media3PlayerHost(
          externalTarget = PlayerTarget.Vod(item = movie, startPositionMs = 0L),
          isCompactScale = false,
          allLiveChannels = emptyList(),
          isLiveFavoritesMode = false,
          favoriteSortOrder = FavoriteSortOrder.BY_NAME_ASC,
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
            delay(15_000L)
            Result.success(ResolvedStream(url = movie.streamUrl))
          },
          onToggleChannelFavorite = {}
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("player_vod_info_container").assertExists()
    composeTestRule.onNodeWithTag("player_fav_button").assertDoesNotExist()
  }

  @Test
  fun `live player retains favorite star button and settings my list panel displays watch history`() {
    val movie = sampleMovie()
    val channel = sampleChannel("ch_live_1", 1, "Canal Live")
    val historyEntry = WatchHistoryEntry(
      mediaId = movie.id,
      title = movie.title,
      posterUrl = "",
      backdropUrl = "",
      portalType = "movie",
      positionMs = 120_000L,
      durationMs = 600_000L,
      updatedAtMs = 1_000_000L
    )
    composeTestRule.setContent {
      XuperTVTheme {
        SettingsScreen(
          initialPanel = SettingsPanel.MY_LIST,
          preferences = UserPreferencesState(watchHistory = mapOf(movie.id to historyEntry)),
          allVodItems = listOf(movie),
          diagnosticResults = emptyList(),
          isRunningDiagnostics = false,
          m3uStatusMessage = null,
          isM3uBusy = false,
          updateState = AppUpdateUiState(),
          onUpdatePlayback = { _, _, _, _, _, _, _, _ -> },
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
    composeTestRule.onNodeWithTag("mylist_history_grid").assertExists()
  }

  @Test
  fun `live player retains favorite star button`() {
    val channel = sampleChannel("ch_live_1", 1, "Canal Live")
    composeTestRule.setContent {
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
            delay(15_000L)
            Result.success(ResolvedStream(url = channel.streamUrl))
          },
          onToggleChannelFavorite = {}
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("player_fav_button").assertExists()
  }

  @Test
  fun `settings playback panel omits dns selector and direct dns labels`() {
    composeTestRule.setContent {
      XuperTVTheme {
        SettingsScreen(
          initialPanel = SettingsPanel.PLAYBACK,
          preferences = UserPreferencesState(),
          allVodItems = emptyList(),
          diagnosticResults = emptyList(),
          isRunningDiagnostics = false,
          m3uStatusMessage = null,
          isM3uBusy = false,
          updateState = AppUpdateUiState(),
          onUpdatePlayback = { _, _, _, _, _, _, _, _ -> },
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
    composeTestRule.onNodeWithText("Sistema DNS de la Aplicación", substring = true).assertDoesNotExist()
    composeTestRule.onNodeWithText("DNS Directo", substring = true).assertDoesNotExist()
    composeTestRule.onNodeWithText("DNS API", substring = true).assertDoesNotExist()
  }
}
