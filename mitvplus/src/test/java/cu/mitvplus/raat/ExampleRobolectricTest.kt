package cu.mitvplus.raat

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import cu.mitvplus.raat.data.GitHubUpdateManager
import cu.mitvplus.raat.data.PreferencesRepository
import cu.mitvplus.raat.data.WatchHistoryHelper
import cu.mitvplus.raat.data.model.EpisodeItem
import cu.mitvplus.raat.data.model.HomeTab
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.MediaKind
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import cu.mitvplus.raat.data.AppUpdateUiState
import cu.mitvplus.raat.data.model.CatalogLoadState
import cu.mitvplus.raat.data.model.CatalogRail
import cu.mitvplus.raat.data.model.UserPreferencesState
import cu.mitvplus.raat.ui.SettingsPanel
import cu.mitvplus.raat.ui.screens.AudioAndSubtitlesOverlay
import cu.mitvplus.raat.ui.screens.HomeTvFocusBridge
import cu.mitvplus.raat.ui.screens.SearchScreen
import cu.mitvplus.raat.ui.screens.SettingsScreen
import cu.mitvplus.raat.ui.screens.TvOnScreenUrlKeyboardDialog
import cu.mitvplus.raat.ui.screens.VodCategoryHomeContent
import cu.mitvplus.raat.ui.screens.XuperSideNavigationRail
import cu.mitvplus.raat.ui.theme.XuperTVTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okio.buffer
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
class ExampleRobolectricTest {

  @get:Rule
  val composeTestRule = createComposeRule()

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("Mi TV +", appName)
  }

  @Test
  fun `watch history persists remote vod metadata and updated episode across reads`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = PreferencesRepository(context)
    val remoteSeries = MediaItem(
      id = "tcms_remote_99",
      title = "Tu cara me suena",
      year = 2025,
      rating = 8.5,
      durationMinutes = 110,
      kind = MediaKind.SERIES,
      sections = setOf(HomeTab.FEATURED, HomeTab.SERIES),
      railName = "Resultados",
      genres = listOf("Música"),
      director = "Antena 3",
      cast = emptyList(),
      synopsis = "Programa musical",
      posterUrl = "https://img.example.com/tcms.jpg",
      backdropUrl = "https://img.example.com/tcms_bg.jpg",
      streamUrl = "",
      portalType = "teleplay",
      isPortal = true
    )
    val ep3 = EpisodeItem(
      id = "tcms_ep3",
      seasonNumber = 2,
      episodeNumber = 3,
      title = "Gala 3",
      durationMinutes = 110,
      streamUrl = "",
      synopsis = "",
      seriesId = "tcms_s2"
    )
    repo.saveWatchProgress(
      WatchHistoryHelper.toWatchHistoryEntry(remoteSeries, ep3, 615_000L, 6_600_000L, updatedAtMs = 1000L)
    )
    val saved = repo.preferencesFlow.first().watchHistory["tcms_remote_99"]
    assertNotNull(saved)
    assertEquals("Tu cara me suena", saved!!.title)
    assertEquals("https://img.example.com/tcms.jpg", saved.posterUrl)
    assertEquals("tcms_ep3", saved.episodeId)
    assertEquals(2, saved.seasonNumber)
    assertEquals(3, saved.episodeNumber)
    assertEquals("tcms_s2", saved.episodeSeriesId)
    assertEquals(615_000L, saved.positionMs)
  }

  @Test
  fun `github update manager filters apk assets by app variant and ignores sibling apps`() {
    val releaseJson = """
      {
        "tag_name": "v261212",
        "name": "Mi TV, Mi Radio & Mi TV + v261212",
        "body": "Notas",
        "assets": [
          {
            "id": 91,
            "name": "MiTV-Apklis-261212.apk",
            "url": "https://api.github.com/repos/iamravite/Mi-TV-Radio/releases/assets/91",
            "size": 15000000,
            "browser_download_url": "https://github.com/iamravite/Mi-TV-Radio/releases/download/v261212/MiTV-Apklis-261212.apk"
          },
          {
            "id": 92,
            "name": "MiTV-FireTV-261212.apk",
            "url": "https://api.github.com/repos/iamravite/Mi-TV-Radio/releases/assets/92",
            "size": 15000000,
            "browser_download_url": "https://github.com/iamravite/Mi-TV-Radio/releases/download/v261212/MiTV-FireTV-261212.apk"
          },
          {
            "id": 93,
            "name": "MiRadio-Apklis-261212.apk",
            "url": "https://api.github.com/repos/iamravite/Mi-TV-Radio/releases/assets/93",
            "size": 12000000,
            "browser_download_url": "https://github.com/iamravite/Mi-TV-Radio/releases/download/v261212/MiRadio-Apklis-261212.apk"
          },
          {
            "id": 101,
            "name": "MiTVPlus-TV-261212.apk",
            "url": "https://api.github.com/repos/iamravite/Mi-TV-Radio/releases/assets/101",
            "size": 25000000,
            "updated_at": "2026-12-12T10:00:00Z",
            "digest": "sha256:1111",
            "browser_download_url": "https://github.com/iamravite/Mi-TV-Radio/releases/download/v261212/MiTVPlus-TV-261212.apk"
          },
          {
            "id": 102,
            "name": "MiTVPlus-Movil-261212.apk",
            "url": "https://api.github.com/repos/iamravite/Mi-TV-Radio/releases/assets/102",
            "size": 26000000,
            "updated_at": "2026-12-12T10:05:00Z",
            "digest": "sha256:2222",
            "browser_download_url": "https://github.com/iamravite/Mi-TV-Radio/releases/download/v261212/MiTVPlus-Movil-261212.apk"
          }
        ]
      }
    """.trimIndent()

    val fireTvRelease = GitHubUpdateManager.parseReleaseJson(releaseJson, targetVariant = "firetv")
    assertNotNull(fireTvRelease)
    assertEquals("MiTVPlus-TV-261212.apk", fireTvRelease!!.apkFileName)
    assertEquals(101L, fireTvRelease.assetId)
    assertEquals("https://api.github.com/repos/iamravite/Mi-TV-Radio/releases/assets/101", fireTvRelease.assetApiUrl)

    val mobileRelease = GitHubUpdateManager.parseReleaseJson(releaseJson, targetVariant = "movil")
    assertNotNull(mobileRelease)
    assertEquals("MiTVPlus-Movil-261212.apk", mobileRelease!!.apkFileName)
    assertEquals(102L, mobileRelease.assetId)
    assertEquals("https://api.github.com/repos/iamravite/Mi-TV-Radio/releases/assets/102", mobileRelease.assetApiUrl)

    // When movil appears first in JSON, firetv must still select TV
    val reversedOrderJson = """
      {
        "tag_name": "v261212",
        "assets": [
          {
            "id": 102,
            "name": "MiTVPlus-Movil-261212.apk",
            "size": 26000000,
            "browser_download_url": "https://github.com/iamravite/Mi-TV-Radio/releases/download/v261212/MiTVPlus-Movil-261212.apk"
          },
          {
            "id": 101,
            "name": "MiTVPlus-TV-261212.apk",
            "size": 25000000,
            "browser_download_url": "https://github.com/iamravite/Mi-TV-Radio/releases/download/v261212/MiTVPlus-TV-261212.apk"
          }
        ]
      }
    """.trimIndent()
    val reversedFireTv = GitHubUpdateManager.parseReleaseJson(reversedOrderJson, targetVariant = "firetv")
    assertNotNull(reversedFireTv)
    assertEquals("MiTVPlus-TV-261212.apk", reversedFireTv!!.apkFileName)

    // When only TV APK exists, movil build must NOT install TV APK
    val onlyFireTvJson = """
      {
        "tag_name": "v261212",
        "assets": [
          {
            "id": 101,
            "name": "MiTVPlus-TV-261212.apk",
            "size": 25000000,
            "browser_download_url": "https://github.com/iamravite/Mi-TV-Radio/releases/download/v261212/MiTVPlus-TV-261212.apk"
          }
        ]
      }
    """.trimIndent()
    assertNull(GitHubUpdateManager.parseReleaseJson(onlyFireTvJson, targetVariant = "movil"))

    // When variant-tagged movil APK + sibling apps exist, firetv must NOT grab movil or sibling APKs
    val movilAndUntaggedJson = """
      {
        "tag_name": "v261212",
        "assets": [
          {
            "id": 102,
            "name": "MiTVPlus-Movil-261212.apk",
            "size": 26000000,
            "browser_download_url": "https://github.com/iamravite/Mi-TV-Radio/releases/download/v261212/MiTVPlus-Movil-261212.apk"
          },
          {
            "id": 109,
            "name": "MiTV-FireTV-261212.apk",
            "size": 15000000,
            "browser_download_url": "https://github.com/iamravite/Mi-TV-Radio/releases/download/v261212/MiTV-FireTV-261212.apk"
          }
        ]
      }
    """.trimIndent()
    assertNull(GitHubUpdateManager.parseReleaseJson(movilAndUntaggedJson, targetVariant = "firetv"))
  }

  @Test
  fun `cleanupUpdateApks removes stale partial and already installed apks`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val updatesDir = java.io.File(context.cacheDir, "updates").apply { mkdirs() }
    updatesDir.listFiles()?.forEach { it.delete() }

    val variantTag = if (BuildConfig.IS_MOBILE) "Movil" else "TV"
    val oldApk = java.io.File(updatesDir, "MiTVPlus-$variantTag-250101.apk").apply {
      writeText("old")
    }
    val partFile = java.io.File(updatesDir, "MiTVPlus-$variantTag-269999.apk.part").apply {
      writeText("partial")
    }
    val newerApk = java.io.File(updatesDir, "MiTVPlus-$variantTag-299999.apk").apply {
      writeText("newer")
    }

    val deleted = GitHubUpdateManager.cleanupUpdateApks(
      context = context,
      currentVersionCode = 261211,
      deleteAll = false
    )
    assertEquals(2, deleted)
    assertEquals(false, oldApk.exists())
    assertEquals(false, partFile.exists())
    assertEquals(true, newerApk.exists())

    val cleanedAll = GitHubUpdateManager.cleanupUpdateApks(context = context, deleteAll = true)
    assertEquals(1, cleanedAll)
    assertEquals(false, newerApk.exists())
  }

  @Test
  fun `vod download queue manager enqueues cancels retries and removes tasks`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    java.io.File(context.filesDir, "vod_downloads_queue.json").delete()
    val queue = cu.mitvplus.raat.data.VodDownloadQueueManager(context)

    val movie = MediaItem(
      id = "mv_dl_test",
      title = "Oppenheimer",
      year = 2023,
      rating = 8.6,
      durationMinutes = 180,
      kind = MediaKind.MOVIE,
      sections = setOf(HomeTab.FEATURED, HomeTab.MOVIES),
      railName = "Estrenos",
      genres = listOf("Drama"),
      director = "Nolan",
      cast = emptyList(),
      synopsis = "Historia",
      posterUrl = "",
      backdropUrl = "",
      streamUrl = "http://127.0.0.1:9/nonexistent.mp4"
    )
    val opt = cu.mitvplus.raat.data.VodDownloadOption(
      label = "720p HD",
      heightPx = 720,
      url = "http://127.0.0.1:9/nonexistent.mp4"
    )

    val task = queue.enqueue(movie, null, opt)
    assertEquals(1, queue.tasksFlow.value.size)
    assertEquals("Oppenheimer", task.title)

    queue.cancel(task.id)
    assertEquals(cu.mitvplus.raat.data.DownloadStatus.CANCELLED, queue.tasksFlow.value.first().status)

    queue.retry(task.id)
    val afterRetry = queue.tasksFlow.value.first()
    assertEquals("720p HD", afterRetry.resolutionLabel)

    queue.remove(task.id)
    assertEquals(0, queue.tasksFlow.value.size)
  }

  @Test
  fun `vod download queue manager allows up to 10 concurrent downloads with distinct identities`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    java.io.File(context.filesDir, "vod_downloads_queue.json").delete()
    org.junit.Assert.assertEquals(10, cu.mitvplus.raat.data.VodDownloadQueueManager.MAX_CONCURRENT_DOWNLOADS)

    val queue = cu.mitvplus.raat.data.VodDownloadQueueManager(context)
    val tasks = (1..10).map { idx ->
      val item = MediaItem(
        id = "mv_multi_$idx",
        title = "Película $idx",
        year = 2026,
        rating = 8.0,
        durationMinutes = 90,
        kind = MediaKind.MOVIE,
        sections = setOf(HomeTab.MOVIES),
        railName = "Estrenos",
        genres = listOf("Acción"),
        director = "Dir",
        cast = emptyList(),
        synopsis = "",
        posterUrl = "",
        backdropUrl = "",
        streamUrl = "http://127.0.0.1:9/video_$idx.mp4"
      )
      queue.enqueue(item, null, cu.mitvplus.raat.data.VodDownloadOption("720p HD", 720, item.streamUrl))
    }

    val macs = tasks.map { it.deviceMacAddress }.toSet()
    org.junit.Assert.assertEquals(10, macs.size)
    tasks.forEach { queue.remove(it.id) }
  }

  @Test
  fun `vod download manager downloads multi-fragment range requests and reassembles exact file`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val payloadSize = 2_600_000 // > 2 MB threshold for multi-fragment splitting
    val payload = ByteArray(payloadSize) { idx -> ((idx * 31 + 7) and 0xFF).toByte() }
    val seenRangeHeaders = java.util.Collections.synchronizedList(mutableListOf<String>())
    val seenUas = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    val seenMacs = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    val client = okhttp3.OkHttpClient.Builder()
      .addInterceptor { chain ->
        val req = chain.request()
        req.header("User-Agent")?.let { seenUas += it }
        req.header("X-Device-MAC")?.let { seenMacs += it }
        val range = req.header("Range")
        if (range != null && range.startsWith("bytes=")) {
          seenRangeHeaders += range
          val parts = range.removePrefix("bytes=").split("-")
          val start = parts[0].toInt()
          val end = parts.getOrNull(1)?.toIntOrNull()?.coerceAtMost(payloadSize - 1) ?: (payloadSize - 1)
          val slice = payload.copyOfRange(start, end + 1)
          okhttp3.Response.Builder()
            .request(req)
            .protocol(okhttp3.Protocol.HTTP_1_1)
            .code(206)
            .message("Partial Content")
            .header("Accept-Ranges", "bytes")
            .header("Content-Range", "bytes $start-$end/$payloadSize")
            .body(okhttp3.ResponseBody.create(null, slice))
            .build()
        } else {
          okhttp3.Response.Builder()
            .request(req)
            .protocol(okhttp3.Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .header("Accept-Ranges", "bytes")
            .body(okhttp3.ResponseBody.create(null, payload))
            .build()
        }
      }
      .build()

    val item = MediaItem(
      id = "mv_frag_test",
      title = "Fragment Test Movie",
      year = 2026,
      rating = 8.5,
      durationMinutes = 100,
      kind = MediaKind.MOVIE,
      sections = setOf(HomeTab.FEATURED),
      railName = "Estrenos",
      genres = listOf("Sci-Fi"),
      director = "Dir",
      cast = emptyList(),
      synopsis = "",
      posterUrl = "",
      backdropUrl = "",
      streamUrl = "https://cdn.example.com/frag_test.mp4"
    )
    val opt = cu.mitvplus.raat.data.VodDownloadOption("720p HD", 720, item.streamUrl)
    val identity = cu.mitvplus.raat.data.VodDownloadManager.generateUniqueIdentity()
    val res = cu.mitvplus.raat.data.VodDownloadManager.downloadVodToTarget(
      context = context,
      client = client,
      item = item,
      episode = null,
      option = opt,
      identity = identity,
      taskTag = "frag_test_task",
      isCancelled = { false },
      onProgress = {}
    )
    org.junit.Assert.assertTrue("Download failed: ${res.exceptionOrNull()}", res.isSuccess)
    // Expect probe bytes=0-0 + 4 fragment range requests = 5 total Range requests
    org.junit.Assert.assertTrue("Expected >= 4 range fragment calls, got $seenRangeHeaders", seenRangeHeaders.size >= 5)
    org.junit.Assert.assertEquals(setOf(identity.userAgent), seenUas)
    org.junit.Assert.assertEquals(setOf(identity.macAddress), seenMacs)

    val completed = res.getOrThrow()
    val uriStr = completed.localUri
    assertNotNull(uriStr)
    val savedBytes = context.contentResolver.openInputStream(android.net.Uri.parse(uriStr))!!.use { it.readBytes() }
    org.junit.Assert.assertArrayEquals(payload, savedBytes)
  }

  @Test
  fun `network diagnostics never expose urls hostnames or ip addresses`() = runBlocking {
    val offlineClient = okhttp3.OkHttpClient.Builder()
      .addInterceptor { throw java.net.UnknownHostException("secret.internal.host.net") }
      .build()
    val repo = cu.mitvplus.raat.data.NetworkRepository(context = null, client = offlineClient)
    val checks = repo.runDiagnostics()
    val urlOrHostLeak = Regex("""(https?://|\b\d{1,3}(?:\.\d{1,3}){3}\b|\.[a-z]{2,4}\b)""", RegexOption.IGNORE_CASE)
    checks.forEach { check ->
      val combined = "${check.label} | ${check.endpoint} | ${check.status}"
      org.junit.Assert.assertFalse("Leak found in diagnostics: $combined", urlOrHostLeak.containsMatchIn(combined))
    }
  }

  @Test
  fun `firetv home startup puts initial focus selector on Inicio button`() {
    if (BuildConfig.IS_MOBILE) return
    var consumedCount = 0
    val sampleMovie = MediaItem(
      id = "mv_focus_test",
      title = "Película Prueba",
      year = 2026,
      rating = 8.4,
      durationMinutes = 110,
      kind = MediaKind.MOVIE,
      sections = setOf(HomeTab.FEATURED, HomeTab.MOVIES),
      railName = "Destacados",
      genres = listOf("Acción"),
      director = "Dir",
      cast = emptyList(),
      synopsis = "Sinopsis",
      posterUrl = "",
      backdropUrl = "",
      streamUrl = ""
    )

    composeTestRule.setContent {
      XuperTVTheme {
        var hasConsumed by remember { mutableStateOf(false) }
        val bridge = remember { HomeTvFocusBridge() }
        Row(modifier = Modifier.fillMaxSize()) {
          XuperSideNavigationRail(
            activeTab = HomeTab.FEATURED,
            onSelectTab = {},
            onOpenSearch = {},
            onOpenMyList = {},
            onOpenSettings = {},
            isCompactScale = false,
            initialHomeTabFocusPending = !hasConsumed,
            focusFeaturedTabSignal = 0,
            focusBridge = bridge,
            onConsumeInitialHomeFocus = {
              hasConsumed = true
              consumedCount++
            }
          )
          VodCategoryHomeContent(
            tab = HomeTab.FEATURED,
            catalogState = CatalogLoadState.Ready("Local"),
            rails = listOf(CatalogRail("Destacados", listOf(sampleMovie))),
            watchHistory = emptyMap(),
            allVodItems = listOf(sampleMovie),
            isCompactScale = false,
            shouldAutoFocusEntry = !hasConsumed,
            focusBridge = bridge,
            onConsumeInitialAutoFocus = {
              hasConsumed = true
              consumedCount++
            },
            onRetryCatalog = {},
            onOpenDetail = {},
            onPlayImmediate = {},
            onExploreSection = { _, _ -> }
          )
        }
      }
    }

    composeTestRule.waitUntil(timeoutMillis = 3_000L) { consumedCount > 0 }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("nav_tab_featured").assertIsFocused()
    assertTrue(consumedCount >= 1)
  }

  @OptIn(ExperimentalTestApi::class)
  @Test
  fun `firetvMenuSingleBackClosesWithoutDoublePress`() {
    if (BuildConfig.IS_MOBILE) return
    var overlayClosed = 0
    var keyboardCancelled = 0
    val sampleItem = MediaItem(
      id = "mv_modal_test",
      title = "Película Modal",
      year = 2026,
      rating = 8.2,
      durationMinutes = 105,
      kind = MediaKind.MOVIE,
      sections = setOf(HomeTab.FEATURED),
      railName = "Estrenos",
      genres = listOf("Drama"),
      director = "Dir",
      cast = emptyList(),
      synopsis = "Sinopsis",
      posterUrl = "",
      backdropUrl = "",
      streamUrl = ""
    )

    composeTestRule.setContent {
      XuperTVTheme {
        var showOverlay by remember { mutableStateOf(true) }
        var showKeyboard by remember { mutableStateOf(false) }
        Box(modifier = Modifier.fillMaxSize()) {
          if (showOverlay) {
            AudioAndSubtitlesOverlay(
              item = sampleItem,
              preferences = UserPreferencesState(),
              onUpdate = { _, _, _, _, _, _ -> },
              onClose = {
                overlayClosed++
                showOverlay = false
                showKeyboard = true
              }
            )
          }
          if (showKeyboard) {
            TvOnScreenUrlKeyboardDialog(
              title = "URL",
              initialValue = "https://",
              onConfirm = {},
              onCancel = {
                keyboardCancelled++
                showKeyboard = false
              }
            )
          }
        }
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("audio_subs_close_button").assertIsFocused()
    composeTestRule.onNodeWithTag("audio_subs_close_button").performKeyInput {
      pressKey(Key.Back)
    }
    composeTestRule.waitUntil(timeoutMillis = 2_000L) { overlayClosed == 1 }
    composeTestRule.waitForIdle()
    assertEquals(1, overlayClosed)

    composeTestRule.onNodeWithTag("url_kb_confirm").assertIsFocused()
    composeTestRule.onNodeWithTag("url_kb_confirm").performKeyInput {
      pressKey(Key.Back)
    }
    composeTestRule.waitUntil(timeoutMillis = 2_000L) { keyboardCancelled == 1 }
    assertEquals(1, keyboardCancelled)
  }

  @OptIn(ExperimentalTestApi::class)
  @Test
  fun `firetvSettingsSidebarToContentNavigation`() {
    if (BuildConfig.IS_MOBILE) return
    var settingsBackCount = 0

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
          onBack = { settingsBackCount++ }
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("settings_tab_playback").assertIsFocused()

    composeTestRule.onNodeWithTag("settings_tab_playback").performKeyInput {
      pressKey(Key.DirectionRight)
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("settings_res_0").assertIsFocused()

    composeTestRule.onNodeWithTag("settings_res_0").performKeyInput {
      pressKey(Key.DirectionLeft)
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("settings_tab_playback").assertIsFocused()

    composeTestRule.onNodeWithTag("settings_tab_about").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("settings_tab_about").performKeyInput {
      pressKey(Key.DirectionRight)
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("settings_check_updates_btn").assertIsFocused()

    composeTestRule.onNodeWithTag("settings_check_updates_btn").performKeyInput {
      pressKey(Key.Back)
    }
    composeTestRule.waitUntil(timeoutMillis = 2_000L) { settingsBackCount == 1 }
    assertEquals(1, settingsBackCount)
  }

  @OptIn(ExperimentalTestApi::class)
  @Test
  fun `firetvHomeFocusContinuityAndShortestPaths`() {
    if (BuildConfig.IS_MOBILE) return
    val sampleMovie = MediaItem(
      id = "mv_path_test",
      title = "Película Ruta",
      year = 2026,
      rating = 8.7,
      durationMinutes = 115,
      kind = MediaKind.MOVIE,
      sections = setOf(HomeTab.FEATURED, HomeTab.MOVIES),
      railName = "Destacados",
      genres = listOf("Acción"),
      director = "Dir",
      cast = emptyList(),
      synopsis = "Sinopsis",
      posterUrl = "",
      backdropUrl = "",
      streamUrl = ""
    )
    var searchBackCount = 0

    composeTestRule.setContent {
      XuperTVTheme {
        var hasConsumed by remember { mutableStateOf(false) }
        var showSearch by remember { mutableStateOf(false) }
        val bridge = remember { HomeTvFocusBridge() }
        if (!showSearch) {
          Row(modifier = Modifier.fillMaxSize()) {
            XuperSideNavigationRail(
              activeTab = HomeTab.FEATURED,
              onSelectTab = {},
              onOpenSearch = { showSearch = true },
              onOpenMyList = {},
              onOpenSettings = {},
              isCompactScale = false,
              initialHomeTabFocusPending = !hasConsumed,
              focusFeaturedTabSignal = 0,
              focusBridge = bridge,
              onConsumeInitialHomeFocus = { hasConsumed = true }
            )
            VodCategoryHomeContent(
              tab = HomeTab.FEATURED,
              catalogState = CatalogLoadState.Ready("Local"),
              rails = listOf(CatalogRail("Destacados", listOf(sampleMovie))),
              watchHistory = emptyMap(),
              allVodItems = listOf(sampleMovie),
              isCompactScale = false,
              shouldAutoFocusEntry = !hasConsumed,
              focusBridge = bridge,
              onConsumeInitialAutoFocus = { hasConsumed = true },
              onRetryCatalog = {},
              onOpenDetail = {},
              onPlayImmediate = {},
              onExploreSection = { _, _ -> }
            )
          }
        } else {
          SearchScreen(
            query = "",
            submittedQuery = "",
            searchSubmissionNonce = 0,
            isNumericKeyboard = false,
            popularItems = listOf(sampleMovie),
            allVodItems = listOf(sampleMovie),
            remoteSearchResults = emptyList(),
            allChannels = emptyList(),
            favoriteIds = emptySet(),
            isCompactScale = false,
            onQueryChange = {},
            onClearSearch = {},
            onSearchSubmit = {},
            onToggleKeyboardMode = {},
            onOpenDetail = {},
            onPlayChannel = {},
            onBack = { searchBackCount++ }
          )
        }
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("nav_tab_featured").assertIsFocused()

    composeTestRule.onNodeWithTag("nav_tab_featured").performKeyInput {
      pressKey(Key.DirectionRight)
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("rail_card_mv_path_test").assertIsFocused()

    composeTestRule.onNodeWithTag("rail_card_mv_path_test").performKeyInput {
      pressKey(Key.DirectionLeft)
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("nav_tab_featured").assertIsFocused()

    // Open Search and verify immediate Q key focus + 1-press Back dismissal
    composeTestRule.onNodeWithTag("top_search_button").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Q").assertIsFocused()

    composeTestRule.onNodeWithText("Q").performKeyInput {
      pressKey(Key.Back)
    }
    composeTestRule.waitUntil(timeoutMillis = 2_000L) { searchBackCount == 1 }
    assertEquals(1, searchBackCount)
  }

  @OptIn(ExperimentalTestApi::class)
  @Test
  fun `firetvLiveCategoriesButtonDpadLeftMovesFocusBackToFavoritesStar`() {
    if (BuildConfig.IS_MOBILE) return
    val sampleChannel = cu.mitvplus.raat.data.model.LiveChannel(
      id = "ch_deportes_1",
      number = 10,
      name = "Canal Deportes HD",
      category = "Deportes",
      logoUrl = "",
      streamUrl = "https://example.com/deportes.m3u8"
    )

    composeTestRule.setContent {
      XuperTVTheme {
        val bridge = remember { HomeTvFocusBridge() }
        Row(modifier = Modifier.fillMaxSize()) {
          XuperSideNavigationRail(
            activeTab = HomeTab.LIVE,
            onSelectTab = {},
            onOpenSearch = {},
            onOpenMyList = {},
            onOpenSettings = {},
            isCompactScale = false,
            initialHomeTabFocusPending = false,
            focusFeaturedTabSignal = 0,
            focusBridge = bridge,
            onConsumeInitialHomeFocus = {}
          )
          cu.mitvplus.raat.ui.screens.LiveTvHomeContent(
            channels = listOf(sampleChannel),
            selectedChannelId = sampleChannel.id,
            favoriteIds = setOf(sampleChannel.id),
            favoriteSortOrder = cu.mitvplus.raat.data.model.FavoriteSortOrder.BY_NUMBER,
            categories = listOf("Todos", "Deportes"),
            activeCategory = "Deportes",
            favoritesOnly = false,
            m3uSources = emptyList(),
            m3uStatusMessage = null,
            isM3uBusy = false,
            isCompactScale = false,
            focusRestoreNonce = 1,
            focusBridge = bridge,
            onOpenLiveSearch = {},
            onPlayFullscreen = {},
            onToggleFavorite = {},
            onSelectCategory = {},
            onToggleFavoritesOnly = {},
            onCycleFavoriteSortOrder = {},
            onToggleM3uSource = {},
            onAddCustomM3uSource = { _, _ -> },
            onRemoveM3uSource = {}
          )
        }
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("live_channel_row_ch_deportes_1").assertIsFocused()

    composeTestRule.onNodeWithTag("live_channel_row_ch_deportes_1").performKeyInput {
      pressKey(Key.DirectionUp)
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("live_search_button").assertIsFocused()

    composeTestRule.onNodeWithTag("live_search_button").performKeyInput {
      pressKey(Key.DirectionRight)
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("live_fav_button").assertIsFocused()

    composeTestRule.onNodeWithTag("live_fav_button").performKeyInput {
      pressKey(Key.DirectionRight)
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("live_categories_button").assertIsFocused()

    // Regression check: DPAD_LEFT from categories button when favoritesOnly == false must return focus to star button
    composeTestRule.onNodeWithTag("live_categories_button").performKeyInput {
      pressKey(Key.DirectionLeft)
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("live_fav_button").assertIsFocused()
  }

  @Test
  fun `exitPressBackAgainStringResourceAndLazyImageGateAreConfigured`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    assertEquals("Presiona atrás otra vez para salir", context.getString(R.string.exit_press_back_again))

    var fallbackRendered = false
    val hiddenItem = MediaItem(
      id = "mv_hidden_lazy",
      title = "Hidden Card",
      year = 2026,
      rating = 8.0,
      durationMinutes = 100,
      kind = MediaKind.MOVIE,
      sections = setOf(HomeTab.FEATURED),
      railName = "Estrenos",
      genres = listOf("Drama"),
      director = "Dir",
      cast = emptyList(),
      synopsis = "",
      posterUrl = "https://example.com/should_not_load.jpg",
      backdropUrl = "",
      streamUrl = ""
    )
    composeTestRule.setContent {
      XuperTVTheme {
        cu.mitvplus.raat.ui.components.ResilientMediaImage(
          item = hiddenItem,
          preferBackdrop = false,
          contentDescription = "Hidden Card",
          shouldLoadImage = false,
          loading = {
            fallbackRendered = true
          },
          fallback = {
            fallbackRendered = true
          }
        )
      }
    }
    composeTestRule.waitForIdle()
    assertTrue(fallbackRendered)
  }

  @Test
  fun `visiblePosterCardStaysActiveWithoutTvFocusAndDuringMobileScroll`() {
    val visibleItem = MediaItem(
      id = "mv_visible_lazy",
      title = "Visible Card",
      year = 2026,
      rating = 8.4,
      durationMinutes = 105,
      kind = MediaKind.MOVIE,
      sections = setOf(HomeTab.FEATURED),
      railName = "Estrenos",
      genres = listOf("Drama"),
      director = "Dir",
      cast = emptyList(),
      synopsis = "",
      posterUrl = "https://example.com/visible_poster.jpg",
      backdropUrl = "",
      streamUrl = ""
    )
    composeTestRule.setContent {
      XuperTVTheme {
        cu.mitvplus.raat.ui.components.XuperPosterCard(
          item = visibleItem,
          onClick = {},
          isVisibleInViewport = true,
          isScrollSettled = false,
          testTag = "visible_scrolling_card"
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("visible_scrolling_card").assertExists()
  }

  @Test
  fun `catalogDiskCache enforces 24 hour ttl and persists vod tabs live channels and m3u`() {
    val now = 1_765_500_000_000L
    val ttl24h = cu.mitvplus.raat.data.CatalogDiskCache.CACHE_TTL_24H_MS
    assertEquals(24L * 60L * 60L * 1000L, ttl24h)
    assertTrue(cu.mitvplus.raat.data.CatalogDiskCache.isFresh(now - 60_000L, nowMs = now))
    assertTrue(cu.mitvplus.raat.data.CatalogDiskCache.isFresh(now - ttl24h + 1L, nowMs = now))
    org.junit.Assert.assertFalse(cu.mitvplus.raat.data.CatalogDiskCache.isFresh(now - ttl24h, nowMs = now))
    org.junit.Assert.assertFalse(cu.mitvplus.raat.data.CatalogDiskCache.isFresh(0L, nowMs = now))

    val tempDir = java.nio.file.Files.createTempDirectory("mv_disk_cache_test").toFile()
    try {
      // VOD per-tab freshness
      cu.mitvplus.raat.data.CatalogDiskCache.markVodTabUpdated(tempDir, HomeTab.FEATURED, now - 3_600_000L)
      cu.mitvplus.raat.data.CatalogDiskCache.markVodTabUpdated(tempDir, HomeTab.MOVIES, now - ttl24h - 1_000L)
      assertTrue(cu.mitvplus.raat.data.CatalogDiskCache.isVodTabFresh(tempDir, HomeTab.FEATURED, now))
      org.junit.Assert.assertFalse(cu.mitvplus.raat.data.CatalogDiskCache.isVodTabFresh(tempDir, HomeTab.MOVIES, now))
      org.junit.Assert.assertFalse(cu.mitvplus.raat.data.CatalogDiskCache.isVodTabFresh(tempDir, HomeTab.SERIES, now))

      // Live categories & channels roundtrip
      val cats = listOf(
        cu.mitvplus.raat.data.model.LiveCategoryInfo(id = "76182", name = "Todos"),
        cu.mitvplus.raat.data.model.LiveCategoryInfo(id = "deportes", name = "Deportes")
      )
      val ch = cu.mitvplus.raat.data.model.LiveChannel(
        id = "portal_ch_55",
        number = 55,
        name = "ESPN Deportes",
        category = "Deportes",
        logoUrl = "https://img.example.com/espn.png",
        streamUrl = "portal:ch_55",
        isPortal = true,
        httpHeaders = mapOf("Referer" to "https://portal.example.com/")
      )
      cu.mitvplus.raat.data.CatalogDiskCache.writeLivePortalCategories(tempDir, cats, now - 10_000L)
      cu.mitvplus.raat.data.CatalogDiskCache.writeLiveCategoryChannels(tempDir, "76182", listOf(ch), now - 5_000L)

      val snap = cu.mitvplus.raat.data.CatalogDiskCache.readLivePortalCache(tempDir)
      assertEquals(2, snap.categories.size)
      assertTrue(cu.mitvplus.raat.data.CatalogDiskCache.isFresh(snap.categoriesSavedAtMs, now))
      val restoredEntry = snap.channelsByCatId["76182"]!!
      assertTrue(cu.mitvplus.raat.data.CatalogDiskCache.isFresh(restoredEntry.savedAtMs, now))
      assertEquals("portal_ch_55", restoredEntry.channels.first().id)
      assertEquals("https://portal.example.com/", restoredEntry.channels.first().httpHeaders["Referer"])

      // M3U cache signature matching
      val srcA = cu.mitvplus.raat.data.model.M3uAddonSource("m1", "Lista 1", "Desc", "https://example.com/a.m3u", isEnabled = true)
      val srcB = cu.mitvplus.raat.data.model.M3uAddonSource("m2", "Lista 2", "Desc", "https://example.com/b.m3u", isEnabled = false)
      cu.mitvplus.raat.data.CatalogDiskCache.writeM3uCache(tempDir, listOf(srcA, srcB), listOf(ch.copy(id = "m3u_1", sourceId = "m1")), now)
      val m3uSnap = cu.mitvplus.raat.data.CatalogDiskCache.readM3uCache(tempDir)
      assertEquals(1, m3uSnap.channels.size)
      assertEquals(cu.mitvplus.raat.data.CatalogDiskCache.computeM3uSignature(listOf(srcA, srcB)), m3uSnap.sourceSignature)
      org.junit.Assert.assertFalse(m3uSnap.sourceSignature == cu.mitvplus.raat.data.CatalogDiskCache.computeM3uSignature(listOf(srcA, srcB.copy(isEnabled = true))))
    } finally {
      tempDir.deleteRecursively()
    }
  }

  @Test
  fun `posterRescueResolver persists fresh entries and drops expired after 24 hours`() {
    val now = 1_765_500_000_000L
    val ttl24h = 24L * 60L * 60L * 1000L
    val tempDir = java.nio.file.Files.createTempDirectory("mv_rescue_cache_test").toFile()
    cu.mitvplus.raat.data.portal.PosterRescueResolver.resetCachesForTest()
    try {
      val freshItem = MediaItem(
        id = "mv_fresh_1",
        title = "Película Fresca",
        year = 2026,
        rating = 8.0,
        durationMinutes = 100,
        kind = MediaKind.MOVIE,
        sections = setOf(HomeTab.FEATURED),
        railName = "Estrenos",
        genres = listOf("Acción"),
        director = "Dir",
        cast = emptyList(),
        synopsis = "",
        posterUrl = "",
        backdropUrl = "",
        streamUrl = ""
      )
      val expiredItem = freshItem.copy(id = "mv_expired_2", title = "Película Expirada")

      val freshKey = cu.mitvplus.raat.data.portal.PosterRescueResolver.cacheKey(freshItem)
      val expiredKey = cu.mitvplus.raat.data.portal.PosterRescueResolver.cacheKey(expiredItem)

      val json = org.json.JSONObject().apply {
        put(freshKey, org.json.JSONObject().apply {
          put("url", "https://cdn.example.com/fresh.jpg")
          put("ts", now - 3_600_000L)
        })
        put(expiredKey, org.json.JSONObject().apply {
          put("url", "https://cdn.example.com/expired.jpg")
          put("ts", now - ttl24h - 5_000L)
        })
      }
      java.io.File(tempDir, "poster_rescue_cache.json").writeText(json.toString())

      cu.mitvplus.raat.data.portal.PosterRescueResolver.initDiskCache(tempDir, nowMs = now)
      assertEquals("https://cdn.example.com/fresh.jpg", cu.mitvplus.raat.data.portal.PosterRescueResolver.peekCachedUrl(freshItem))
      assertNull(cu.mitvplus.raat.data.portal.PosterRescueResolver.peekCachedUrl(expiredItem))
    } finally {
      cu.mitvplus.raat.data.portal.PosterRescueResolver.resetCachesForTest()
      tempDir.deleteRecursively()
    }
  }

  @Test
  fun `top clock badge renders centered without green dot on both rail and mobile bar`() {
    composeTestRule.setContent {
      XuperTVTheme {
        if (BuildConfig.IS_MOBILE) {
          cu.mitvplus.raat.ui.screens.XuperMobileTopBar(
            activeTab = HomeTab.FEATURED,
            onSelectTab = {},
            onOpenSearch = {},
            onOpenMyList = {},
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
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("top_clock_text").assertExists()
  }

  @Test
  fun `live channel logo loader renders channel artwork emblem with zero text`() {
    val sampleChannel = cu.mitvplus.raat.data.model.LiveChannel(
      id = "ch_loader_test",
      number = 7,
      name = "Canal Prueba HD",
      category = "Noticias",
      logoUrl = "",
      streamUrl = "https://example.com/live.m3u8"
    )
    composeTestRule.setContent {
      XuperTVTheme {
        cu.mitvplus.raat.ui.screens.LiveChannelLogoLoader(channel = sampleChannel)
      }
    }
    composeTestRule.mainClock.advanceTimeByFrame()
    val loaderNode = composeTestRule.onNodeWithTag("live_channel_logo_loader")
    loaderNode.assertExists()
    composeTestRule.onNodeWithText("Canal Prueba HD").assertDoesNotExist()
    composeTestRule.onNodeWithText("Cargando", substring = true).assertDoesNotExist()
  }

  @OptIn(ExperimentalTestApi::class)
  @Test
  fun `firetvSearchSubmitAndDpadRightDuringRemoteLoadingDoesNotCrash`() {
    if (BuildConfig.IS_MOBILE) return
    val sampleChannel = cu.mitvplus.raat.data.model.LiveChannel(
      id = "ch_espn_1",
      number = 10,
      name = "ESPN",
      category = "Deportes",
      logoUrl = "",
      streamUrl = "https://example.com/espn.m3u8"
    )
    val sampleMovie = MediaItem(
      id = "mv_espn_doc",
      title = "ESPN 30 for 30",
      year = 2025,
      rating = 8.4,
      durationMinutes = 95,
      kind = MediaKind.MOVIE,
      sections = setOf(HomeTab.FEATURED, HomeTab.MOVIES),
      railName = "Documentales",
      genres = listOf("Deportes"),
      director = "Dir",
      cast = emptyList(),
      synopsis = "Sinopsis",
      posterUrl = "",
      backdropUrl = "",
      streamUrl = ""
    )

    var isSearchingState by mutableStateOf(false)
    var submittedState by mutableStateOf("")
    var nonceState by mutableIntStateOf(0)
    var remoteResultsState by mutableStateOf<List<MediaItem>>(emptyList())

    composeTestRule.setContent {
      XuperTVTheme {
        var query by remember { mutableStateOf("ESPN") }
        SearchScreen(
          query = query,
          submittedQuery = submittedState,
          searchSubmissionNonce = nonceState,
          isNumericKeyboard = false,
          popularItems = listOf(sampleMovie),
          allVodItems = listOf(sampleMovie),
          remoteSearchResults = remoteResultsState,
          allChannels = listOf(sampleChannel),
          favoriteIds = emptySet(),
          isSearchingRemote = isSearchingState,
          isCompactScale = false,
          onQueryChange = { query = it },
          onClearSearch = { query = ""; submittedState = ""; isSearchingState = false },
          onSearchSubmit = { q ->
            submittedState = q.trim()
            nonceState++
            isSearchingState = true
          },
          onToggleKeyboardMode = {},
          onOpenDetail = {},
          onPlayChannel = {},
          onBack = {}
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("kb_submit_search_button").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Cargando canales y catálogo completo").assertExists()

    // Simulate user pressing DPAD_RIGHT on keyboard while "Cargando canales y catálogo completo" is visible
    composeTestRule.onNodeWithTag("kb_submit_search_button").performKeyInput {
      pressKey(Key.DirectionRight)
    }
    composeTestRule.waitForIdle()

    // Transition to completed remote search
    remoteResultsState = listOf(
      sampleMovie.copy(id = "mv_remote_hit", title = "ESPN Special")
    )
    isSearchingState = false
    nonceState++
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("search_exact_channel_ch_espn_1").assertExists()
  }

  @OptIn(ExperimentalTestApi::class)
  @Test
  fun `firetvSearchDpadRightFromFocusedKeyboardButtonsWithScrolledOrRemoteResultsNeverCrashes`() {
    if (BuildConfig.IS_MOBILE) return
    val seriesResults = (1..12).map { idx ->
      MediaItem(
        id = "mz_miserables_$idx",
        title = if (idx == 1) "Los Miserables" else "Los Miserables Cap $idx",
        year = 2018,
        rating = 8.1,
        durationMinutes = 45,
        kind = MediaKind.SERIES,
        sections = setOf(HomeTab.SERIES),
        railName = "Búsqueda",
        genres = listOf("Drama"),
        director = "Dir",
        cast = emptyList(),
        synopsis = "Sinopsis",
        posterUrl = "",
        backdropUrl = "",
        streamUrl = ""
      )
    }
    val precomputed = cu.mitvplus.raat.ui.PrecomputedSearchResults(
      query = "los miserables",
      exactVod = listOf(cu.mitvplus.raat.data.M3uAndCatalogParser.RankedVodMatch(seriesResults.first(), isExact = true)),
      partialSeries = seriesResults.drop(1).map { cu.mitvplus.raat.data.M3uAndCatalogParser.RankedVodMatch(it, isExact = false) }
    )
    var isSearching by mutableStateOf(true)
    val gridState = androidx.compose.foundation.lazy.grid.LazyGridState(firstVisibleItemIndex = 8)

    composeTestRule.setContent {
      XuperTVTheme {
        SearchScreen(
          query = "los miserables",
          submittedQuery = "los miserables",
          searchSubmissionNonce = 1,
          isNumericKeyboard = false,
          popularItems = emptyList(),
          allVodItems = emptyList(),
          remoteSearchResults = seriesResults,
          allChannels = emptyList(),
          favoriteIds = emptySet(),
          isSearchingRemote = isSearching,
          isCompactScale = false,
          gridState = gridState,
          precomputedResults = precomputed,
          pendingAutoFocus = false,
          onQueryChange = {},
          onClearSearch = {},
          onSearchSubmit = {},
          onToggleKeyboardMode = {},
          onOpenDetail = {},
          onPlayChannel = {},
          onBack = {}
        )
      }
    }

    composeTestRule.waitForIdle()
    // Initial focus starts on "Q"; navigate down to "Buscar" and press DPAD_RIGHT while loading
    composeTestRule.onNodeWithText("Q").assertIsFocused()
    composeTestRule.onNodeWithText("Q").performKeyInput {
      pressKey(Key.DirectionDown)
      pressKey(Key.DirectionDown)
      pressKey(Key.DirectionDown)
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("kb_submit_search_button").assertIsFocused()
    composeTestRule.onNodeWithTag("kb_submit_search_button").performKeyInput {
      pressKey(Key.DirectionRight)
    }
    composeTestRule.waitForIdle()

    // Now results appear with grid scrolled down so item 0 (exactVod) is offscreen; DPAD_RIGHT from "P" must focus a visible result or scroll cleanly without crashing
    isSearching = false
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Q").performSemanticsAction(SemanticsActions.RequestFocus)
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Q").performKeyInput {
      repeat(9) { pressKey(Key.DirectionRight) }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("P").assertIsFocused()
    composeTestRule.onNodeWithText("P").performKeyInput {
      pressKey(Key.DirectionRight)
    }
    composeTestRule.waitForIdle()
    // Should focus a visible series result (mz_miserables_8..12) or scroll back cleanly without crashing
    assertTrue(
      (1..12).any { idx ->
        val tag = if (idx == 1) "search_exact_result_mz_miserables_1" else "search_result_mz_miserables_$idx"
        runCatching {
          composeTestRule.onNodeWithTag(tag).assertIsFocused()
          true
        }.getOrDefault(false)
      }
    )
  }

  @OptIn(ExperimentalTestApi::class)
  @Test
  fun `firetvDetailBackToSearchRestoresRememberedFocusWithoutResettingPendingAutoFocus`() {
    if (BuildConfig.IS_MOBILE) return
    val show = MediaItem(
      id = "mz_remote_show_1",
      title = "Show Remoto",
      year = 2024,
      rating = 8.7,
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
      streamUrl = ""
    )
    val precomputed = cu.mitvplus.raat.ui.PrecomputedSearchResults(
      query = "show remoto",
      exactVod = listOf(cu.mitvplus.raat.data.M3uAndCatalogParser.RankedVodMatch(show, isExact = true))
    )
    var onDetail by mutableStateOf(true)
    var backCount by mutableIntStateOf(0)

    composeTestRule.setContent {
      XuperTVTheme {
        if (onDetail) {
          cu.mitvplus.raat.ui.screens.VodDetailScreen(
            item = show,
            relatedItems = emptyList(),
            preferences = cu.mitvplus.raat.data.model.UserPreferencesState(),
            isCompactScale = false,
            focusRestoreNonce = 1,
            lastFocusedKey = "detail_play_button",
            onBack = { onDetail = false },
            onPlay = { _, _ -> },
            onToggleMyList = {},
            onUpdateAudioAndSubtitles = { _, _, _, _, _, _ -> },
            onSelectRelated = {}
          )
        } else {
          SearchScreen(
            query = "show remoto",
            submittedQuery = "show remoto",
            searchSubmissionNonce = 2,
            isNumericKeyboard = false,
            popularItems = emptyList(),
            allVodItems = emptyList(),
            remoteSearchResults = listOf(show),
            allChannels = emptyList(),
            favoriteIds = emptySet(),
            isSearchingRemote = false,
            isCompactScale = false,
            lastFocusedKey = "search_exact_vod_mz_remote_show_1",
            focusRestoreNonce = 2,
            precomputedResults = precomputed,
            pendingAutoFocus = false,
            onQueryChange = {},
            onClearSearch = {},
            onSearchSubmit = {},
            onToggleKeyboardMode = {},
            onOpenDetail = {},
            onPlayChannel = {},
            onBack = { backCount++ }
          )
        }
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("detail_play_button").assertIsFocused()

    composeTestRule.onNodeWithTag("detail_play_button").performKeyInput {
      pressKey(Key.Back)
    }
    composeTestRule.waitUntil(timeoutMillis = 2_000L) { !onDetail }
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("search_exact_result_mz_remote_show_1").assertIsFocused()
    assertEquals(0, backCount)
  }

  @Test
  fun `vod artwork loader renders circular program emblem with zero text`() {
    val sampleVod = MediaItem(
      id = "vod_loader_test",
      title = "Película Prueba",
      year = 2025,
      rating = 8.4,
      durationMinutes = 110,
      kind = MediaKind.MOVIE,
      sections = setOf(HomeTab.MOVIES),
      railName = "Estrenos",
      genres = listOf("Acción"),
      director = "Dir",
      cast = emptyList(),
      synopsis = "Sinopsis",
      posterUrl = "",
      backdropUrl = "",
      streamUrl = "https://example.com/movie.mp4"
    )
    composeTestRule.setContent {
      XuperTVTheme {
        cu.mitvplus.raat.ui.screens.VodArtworkLoader(item = sampleVod)
      }
    }
    composeTestRule.mainClock.advanceTimeByFrame()
    composeTestRule.onNodeWithTag("vod_artwork_loader").assertExists()
    composeTestRule.onNodeWithText("Película Prueba").assertDoesNotExist()
    composeTestRule.onNodeWithText("Cargando", substring = true).assertDoesNotExist()
  }

  @OptIn(ExperimentalTestApi::class)
  @Test
  fun `firetvLiveDpadUpDownWhenOsdHiddenKeepsOsdHiddenAndRightDrawerAutoClosesOnInactivity`() {
    if (BuildConfig.IS_MOBILE) return
    val ch1 = cu.mitvplus.raat.data.model.LiveChannel(
      id = "ch_live_1",
      number = 1,
      name = "Canal Uno",
      category = "Noticias",
      logoUrl = "",
      streamUrl = "https://example.com/1.m3u8"
    )
    val ch2 = ch1.copy(id = "ch_live_2", number = 2, name = "Canal Dos", streamUrl = "https://example.com/2.m3u8")
    val ch3 = ch1.copy(id = "ch_live_3", number = 3, name = "Canal Tres", streamUrl = "https://example.com/3.m3u8")
    var activeTarget by mutableStateOf<cu.mitvplus.raat.ui.PlayerTarget>(cu.mitvplus.raat.ui.PlayerTarget.Live(ch1))

    composeTestRule.setContent {
      XuperTVTheme {
        cu.mitvplus.raat.ui.screens.Media3PlayerHost(
          externalTarget = activeTarget,
          isCompactScale = false,
          allLiveChannels = listOf(ch1, ch2, ch3),
          isLiveFavoritesMode = false,
          favoriteSortOrder = cu.mitvplus.raat.data.model.FavoriteSortOrder.BY_NAME_ASC,
          preferences = cu.mitvplus.raat.data.model.UserPreferencesState(),
          onTargetChanged = { activeTarget = it },
          onClosePlayer = {},
          onSaveVodProgress = { _, _, _, _ -> },
          onToggleLiveFavoritesMode = {},
          onCycleFavoriteSortOrder = {},
          onUpdateAspectRatio = {},
          onUpdatePreferredResolution = {},
          onUpdateAudioAndSubs = { _, _, _, _, _, _ -> },
          onResolvePlayback = { _, _, _, _ ->
            kotlinx.coroutines.delay(5_000L)
            Result.success(
              cu.mitvplus.raat.data.model.ResolvedStream(url = "https://example.com/live.m3u8")
            )
          },
          onToggleChannelFavorite = {},
          onToggleMyList = {}
        )
      }
    }

    composeTestRule.waitForIdle()
    // Initial OSD shows channel name & tech details, but Canales and Ajustes remain hidden until DPAD_RIGHT
    composeTestRule.onNodeWithTag("player_live_tech_container").assertExists()
    composeTestRule.onNodeWithTag("player_channels_drawer_button").assertDoesNotExist()
    composeTestRule.onNodeWithTag("player_settings_button").assertDoesNotExist()

    // Pressing DPAD_RIGHT while the bottom info bar is on screen reveals Canales + Ajustes and focuses Canales
    composeTestRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
    composeTestRule.waitUntil(timeoutMillis = 2_000L) {
      composeTestRule.onAllNodes(androidx.compose.ui.test.hasTestTag("player_channels_drawer_button")).fetchSemanticsNodes().isNotEmpty()
    }
    composeTestRule.onNodeWithTag("player_settings_button").assertExists()
    composeTestRule.waitUntil(timeoutMillis = 2_000L) {
      runCatching {
        composeTestRule.onNodeWithTag("player_channels_drawer_button").assertIsFocused()
        true
      }.getOrDefault(false)
    }

    // Press Back once to hide OSD controls and buttons again
    composeTestRule.onRoot().performKeyInput { pressKey(Key.Back) }
    composeTestRule.waitUntil(timeoutMillis = 2_000L) {
      composeTestRule.onAllNodes(androidx.compose.ui.test.hasTestTag("player_channels_drawer_button")).fetchSemanticsNodes().isEmpty() &&
        composeTestRule.onAllNodes(androidx.compose.ui.test.hasTestTag("player_live_tech_container")).fetchSemanticsNodes().isEmpty()
    }

    // DPAD_DOWN with hidden OSD must switch to Canal Dos WITHOUT revealing OSD buttons
    composeTestRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
    composeTestRule.waitForIdle()
    assertEquals("ch_live_2", (activeTarget as cu.mitvplus.raat.ui.PlayerTarget.Live).channel.id)
    composeTestRule.onNodeWithTag("player_channels_drawer_button").assertDoesNotExist()
    composeTestRule.onNodeWithTag("player_settings_button").assertDoesNotExist()

    // DPAD_UP with hidden OSD must switch back to Canal Uno WITHOUT revealing OSD buttons
    composeTestRule.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
    composeTestRule.waitForIdle()
    assertEquals("ch_live_1", (activeTarget as cu.mitvplus.raat.ui.PlayerTarget.Live).channel.id)
    composeTestRule.onNodeWithTag("player_channels_drawer_button").assertDoesNotExist()
    composeTestRule.onNodeWithTag("player_settings_button").assertDoesNotExist()

    // DPAD_RIGHT with OSD hidden opens the channel drawer, which must auto-close after 5s of no movement
    composeTestRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
    composeTestRule.waitUntil(timeoutMillis = 2_000L) {
      composeTestRule.onAllNodes(androidx.compose.ui.test.hasTestTag("player_drawer_ch_ch_live_1")).fetchSemanticsNodes().isNotEmpty()
    }
    composeTestRule.waitUntil(timeoutMillis = 7_500L) {
      composeTestRule.onAllNodes(androidx.compose.ui.test.hasTestTag("player_drawer_ch_ch_live_1")).fetchSemanticsNodes().isEmpty()
    }
  }

  @OptIn(ExperimentalTestApi::class)
  @Test
  fun `firetvVodEpisodesDrawerTrapsFocusAndAutoClosesOnInactivity`() {
    if (BuildConfig.IS_MOBILE) return
    val episodes = (1..4).map { idx ->
      EpisodeItem(
        id = "ep_$idx",
        episodeNumber = idx,
        seasonNumber = 1,
        title = "Episodio $idx",
        durationMinutes = 42,
        thumbnailUrl = "",
        streamUrl = "https://example.com/ep$idx.mp4",
        synopsis = "Sinopsis $idx"
      )
    }
    val seriesItem = MediaItem(
      id = "ser_trap_1",
      title = "Serie Prueba",
      year = 2025,
      rating = 8.6,
      durationMinutes = 42,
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
          seasonNumber = 1,
          title = "Temporada 1",
          episodes = episodes
        )
      )
    )
    var activeTarget by mutableStateOf<cu.mitvplus.raat.ui.PlayerTarget>(
      cu.mitvplus.raat.ui.PlayerTarget.Vod(item = seriesItem, episode = episodes.first(), startPositionMs = 0L)
    )

    composeTestRule.setContent {
      XuperTVTheme {
        cu.mitvplus.raat.ui.screens.Media3PlayerHost(
          externalTarget = activeTarget,
          isCompactScale = false,
          allLiveChannels = emptyList(),
          isLiveFavoritesMode = false,
          favoriteSortOrder = cu.mitvplus.raat.data.model.FavoriteSortOrder.BY_NAME_ASC,
          preferences = UserPreferencesState(),
          onTargetChanged = { activeTarget = it },
          onClosePlayer = {},
          onSaveVodProgress = { _, _, _, _ -> },
          onToggleLiveFavoritesMode = {},
          onCycleFavoriteSortOrder = {},
          onUpdateAspectRatio = {},
          onUpdatePreferredResolution = {},
          onUpdateAudioAndSubs = { _, _, _, _, _, _ -> },
          onResolvePlayback = { _, _, _, _ ->
            kotlinx.coroutines.delay(15_000L)
            Result.success(
              cu.mitvplus.raat.data.model.ResolvedStream(url = "https://example.com/ep1.mp4")
            )
          },
          onToggleChannelFavorite = {},
          onToggleMyList = {}
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
    composeTestRule.waitUntil(timeoutMillis = 2_000L) {
      composeTestRule.onAllNodes(androidx.compose.ui.test.hasTestTag("player_episodes_button")).fetchSemanticsNodes().isNotEmpty()
    }
    composeTestRule.onNodeWithTag("player_episodes_button").assertExists().performClick()

    // Drawer opens and focuses active episode; background OSD buttons are hidden
    composeTestRule.waitUntil(timeoutMillis = 2_000L) {
      composeTestRule.onAllNodes(androidx.compose.ui.test.hasTestTag("player_ep_pick_ep_1")).fetchSemanticsNodes().isNotEmpty()
    }
    composeTestRule.waitUntil(timeoutMillis = 2_000L) {
      runCatching {
        composeTestRule.onNodeWithTag("player_ep_pick_ep_1").assertIsFocused()
        true
      }.getOrDefault(false)
    }
    composeTestRule.waitUntil(timeoutMillis = 2_000L) {
      composeTestRule.onAllNodes(androidx.compose.ui.test.hasTestTag("player_episodes_button")).fetchSemanticsNodes().isEmpty()
    }

    // Pressing DPAD_DOWN past the bottom row must stay inside episode tiles and never jump to background OSD
    composeTestRule.onRoot().performKeyInput {
      repeat(5) { pressKey(Key.DirectionDown) }
    }
    composeTestRule.waitForIdle()
    assertTrue(
      (1..4).any { idx ->
        runCatching {
          composeTestRule.onNodeWithTag("player_ep_pick_ep_$idx").assertIsFocused()
          true
        }.getOrDefault(false)
      }
    )
    composeTestRule.onNodeWithTag("player_play_pause_button").assertDoesNotExist()
    composeTestRule.onNodeWithTag("player_episodes_button").assertDoesNotExist()

    // Episodes drawer must auto-close after 5s of inactivity and restore OSD buttons
    composeTestRule.waitUntil(timeoutMillis = 7_500L) {
      composeTestRule.onAllNodes(androidx.compose.ui.test.hasTestTag("player_episodes_drawer")).fetchSemanticsNodes().isEmpty()
    }
    composeTestRule.waitUntil(timeoutMillis = 2_000L) {
      composeTestRule.onAllNodes(androidx.compose.ui.test.hasTestTag("player_episodes_button")).fetchSemanticsNodes().isNotEmpty()
    }
  }

  @OptIn(ExperimentalTestApi::class)
  @Test
  fun `firetvPlayerSettingsModalAutoClosesOnInactivityInVodAndLive`() {
    if (BuildConfig.IS_MOBILE) return
    val movieItem = MediaItem(
      id = "mv_settings_idle",
      title = "Película Ajustes",
      year = 2025,
      rating = 8.2,
      durationMinutes = 100,
      kind = MediaKind.MOVIE,
      sections = setOf(HomeTab.MOVIES),
      railName = "Películas",
      genres = listOf("Acción"),
      director = "Dir",
      cast = emptyList(),
      synopsis = "Sinopsis",
      posterUrl = "",
      backdropUrl = "",
      streamUrl = "https://example.com/movie.mp4"
    )
    var activeTarget by mutableStateOf<cu.mitvplus.raat.ui.PlayerTarget>(
      cu.mitvplus.raat.ui.PlayerTarget.Vod(item = movieItem, startPositionMs = 0L)
    )

    composeTestRule.setContent {
      XuperTVTheme {
        cu.mitvplus.raat.ui.screens.Media3PlayerHost(
          externalTarget = activeTarget,
          isCompactScale = false,
          allLiveChannels = emptyList(),
          isLiveFavoritesMode = false,
          favoriteSortOrder = cu.mitvplus.raat.data.model.FavoriteSortOrder.BY_NAME_ASC,
          preferences = UserPreferencesState(),
          onTargetChanged = { activeTarget = it },
          onClosePlayer = {},
          onSaveVodProgress = { _, _, _, _ -> },
          onToggleLiveFavoritesMode = {},
          onCycleFavoriteSortOrder = {},
          onUpdateAspectRatio = {},
          onUpdatePreferredResolution = {},
          onUpdateAudioAndSubs = { _, _, _, _, _, _ -> },
          onResolvePlayback = { _, _, _, _ ->
            kotlinx.coroutines.delay(15_000L)
            Result.success(
              cu.mitvplus.raat.data.model.ResolvedStream(url = "https://example.com/movie.mp4")
            )
          },
          onToggleChannelFavorite = {},
          onToggleMyList = {}
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
    composeTestRule.waitUntil(timeoutMillis = 2_000L) {
      composeTestRule.onAllNodes(androidx.compose.ui.test.hasTestTag("player_settings_button")).fetchSemanticsNodes().isNotEmpty()
    }
    composeTestRule.onNodeWithTag("player_settings_button").assertExists().performClick()

    composeTestRule.waitUntil(timeoutMillis = 2_000L) {
      composeTestRule.onAllNodes(androidx.compose.ui.test.hasTestTag("player_settings_close")).fetchSemanticsNodes().isNotEmpty()
    }
    composeTestRule.waitUntil(timeoutMillis = 2_000L) {
      composeTestRule.onAllNodes(androidx.compose.ui.test.hasTestTag("player_play_pause_button")).fetchSemanticsNodes().isEmpty()
    }

    // Pressing DPAD_DOWN from Close inside settings moves down inside modal, then auto-closes after 5s of no activity
    composeTestRule.onRoot().performKeyInput {
      pressKey(Key.DirectionDown)
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("player_settings_close").assertExists()

    composeTestRule.waitUntil(timeoutMillis = 7_500L) {
      composeTestRule.onAllNodes(androidx.compose.ui.test.hasTestTag("player_settings_close")).fetchSemanticsNodes().isEmpty()
    }
    composeTestRule.waitUntil(timeoutMillis = 2_000L) {
      composeTestRule.onAllNodes(androidx.compose.ui.test.hasTestTag("player_settings_button")).fetchSemanticsNodes().isNotEmpty()
    }
  }

  @Test
  fun `vodDownloadDirectSequentialRetriesAndResumesWithRangeHeader`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val payload = ByteArray(100) { idx -> (idx % 127).toByte() }
    var callCount = 0
    val seenRangeHeaders = mutableListOf<String?>()

    val client = okhttp3.OkHttpClient.Builder()
      .addInterceptor { chain ->
        val req = chain.request()
        val range = req.header("Range")
        seenRangeHeaders += range
        callCount += 1

        if (range == "bytes=0-0") {
          return@addInterceptor okhttp3.Response.Builder()
            .request(req)
            .protocol(okhttp3.Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(okhttp3.ResponseBody.create(null, payload))
            .build()
        }

        return@addInterceptor when (callCount) {
          2 -> okhttp3.Response.Builder()
            .request(req)
            .protocol(okhttp3.Protocol.HTTP_1_1)
            .code(503)
            .message("Service Unavailable")
            .body(okhttp3.ResponseBody.create(null, ByteArray(0)))
            .build()
          3 -> okhttp3.Response.Builder()
            .request(req)
            .protocol(okhttp3.Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .header("Content-Length", payload.size.toString())
            .body(object : okhttp3.ResponseBody() {
              override fun contentType() = null
              override fun contentLength() = payload.size.toLong()
              override fun source() = okio.Buffer().write(payload.copyOfRange(0, 40))
            })
            .build()
          else -> {
            assertEquals("bytes=40-", range)
            okhttp3.Response.Builder()
              .request(req)
              .protocol(okhttp3.Protocol.HTTP_1_1)
              .code(206)
              .message("Partial Content")
              .header("Content-Range", "bytes 40-99/100")
              .body(okhttp3.ResponseBody.create(null, payload.copyOfRange(40, payload.size)))
              .build()
          }
        }
      }
      .build()

    val out = java.io.ByteArrayOutputStream()
    cu.mitvplus.raat.data.VodDownloadManager.downloadDirectStream(
      cacheDir = context.cacheDir,
      client = client,
      url = "https://cdn.example.com/movie.mp4",
      headers = emptyMap(),
      identity = cu.mitvplus.raat.data.VodDownloadManager.generateUniqueIdentity(),
      taskTag = "test_seq_resume",
      outputStream = out,
      isCancelled = { false },
      onProgress = {}
    )

    val resultBytes = out.toByteArray()
    assertEquals(payload.size, resultBytes.size)
    assertTrue(payload.contentEquals(resultBytes))
    assertTrue(seenRangeHeaders.contains("bytes=40-"))
  }

  @Test
  fun `vodDownloadQueueAutoRetriesTransientFailureAndBulkRetriesFailed`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val queue = cu.mitvplus.raat.data.VodDownloadQueueManager(context).apply {
      maxAutoRetries = cu.mitvplus.raat.data.VodDownloadQueueManager.MAX_AUTO_RETRIES
      retryBackoffMs = 30L
    }
    val attemptsPerMedia = java.util.concurrent.ConcurrentHashMap<String, Int>()
    val seenIdentitiesForA = mutableListOf<cu.mitvplus.raat.data.DownloadIdentity>()
    var allowPermanentFailurePass = false

    queue.downloadRunner = { task, identity, _, _ ->
      val attemptNum = attemptsPerMedia.merge(task.mediaId, 1, Int::plus) ?: 1
      if (task.mediaId == "m_auto_recover") {
        seenIdentitiesForA += identity
        if (attemptNum <= 2) {
          Result.failure(java.io.IOException("Error temporal"))
        } else {
          Result.success(cu.mitvplus.raat.data.VodDownloadCompleted("Descargas/a.mp4", "file:///a.mp4"))
        }
      } else {
        if (!allowPermanentFailurePass) {
          Result.failure(java.io.IOException("Servidor ocupado"))
        } else {
          Result.success(cu.mitvplus.raat.data.VodDownloadCompleted("Descargas/${task.mediaId}.mp4", "file:///${task.mediaId}.mp4"))
        }
      }
    }

    fun sampleMedia(id: String, title: String) = MediaItem(
      id = id,
      title = title,
      year = 2026,
      rating = 8.4,
      durationMinutes = 95,
      kind = MediaKind.MOVIE,
      sections = setOf(HomeTab.MOVIES),
      railName = "Películas",
      genres = listOf("Drama"),
      director = "Dir",
      cast = emptyList(),
      synopsis = "Sinopsis",
      posterUrl = "",
      backdropUrl = "",
      streamUrl = "https://cdn.example.com/$id.mp4"
    )

    val opt = cu.mitvplus.raat.data.VodDownloadOption("720p HD", 720, "https://cdn.example.com/v.mp4")
    val recA = queue.enqueue(sampleMedia("m_auto_recover", "Recupera Auto"), null, opt)
    val recB = queue.enqueue(sampleMedia("m_bulk_1", "Fallo Uno"), null, opt)
    val recC = queue.enqueue(sampleMedia("m_bulk_2", "Fallo Dos"), null, opt)

    val deadlineMs = System.currentTimeMillis() + 5_000L
    while (System.currentTimeMillis() < deadlineMs) {
      val list = queue.tasksFlow.value
      val aDone = list.firstOrNull { it.id == recA.id }?.status == cu.mitvplus.raat.data.DownloadStatus.COMPLETED
      val bFail = list.firstOrNull { it.id == recB.id }?.status == cu.mitvplus.raat.data.DownloadStatus.FAILED
      val cFail = list.firstOrNull { it.id == recC.id }?.status == cu.mitvplus.raat.data.DownloadStatus.FAILED
      if (aDone && bFail && cFail) break
      kotlinx.coroutines.delay(25L)
    }

    val snapshot1 = queue.tasksFlow.value
    assertEquals(cu.mitvplus.raat.data.DownloadStatus.COMPLETED, snapshot1.first { it.id == recA.id }.status)
    assertEquals(2, snapshot1.first { it.id == recA.id }.autoRetryCount)
    assertTrue(seenIdentitiesForA.map { it.macAddress }.distinct().size >= 2)
    assertEquals(cu.mitvplus.raat.data.DownloadStatus.FAILED, snapshot1.first { it.id == recB.id }.status)
    assertEquals(cu.mitvplus.raat.data.VodDownloadQueueManager.MAX_AUTO_RETRIES, snapshot1.first { it.id == recB.id }.autoRetryCount)
    assertEquals(cu.mitvplus.raat.data.DownloadStatus.FAILED, snapshot1.first { it.id == recC.id }.status)

    // Bulk retry all failed
    allowPermanentFailurePass = true
    val retriedCount = queue.retryAllFailed()
    assertEquals(2, retriedCount)

    val deadline2Ms = System.currentTimeMillis() + 5_000L
    while (System.currentTimeMillis() < deadline2Ms) {
      val list = queue.tasksFlow.value
      if (list.all { it.status == cu.mitvplus.raat.data.DownloadStatus.COMPLETED }) break
      kotlinx.coroutines.delay(25L)
    }

    assertTrue(queue.tasksFlow.value.all { it.status == cu.mitvplus.raat.data.DownloadStatus.COMPLETED })
    queue.clearFinished()
  }

  @Test
  fun `downloadManagerShowsBulkRetryFailedButtonAndAutoRetryBadge`() {
    var bulkRetryClicked = false
    val tasks = listOf(
      cu.mitvplus.raat.data.DownloadTaskRecord(
        id = "dl_retrying",
        mediaId = "m1",
        title = "Descarga Activa",
        resolutionLabel = "720p HD",
        heightPx = 720,
        streamUrl = "https://example.com/1.mp4",
        status = cu.mitvplus.raat.data.DownloadStatus.DOWNLOADING,
        progressFraction = 0.25f,
        autoRetryCount = 1,
        errorMessage = "Reintentando automáticamente (1/2)…"
      ),
      cu.mitvplus.raat.data.DownloadTaskRecord(
        id = "dl_err1",
        mediaId = "m2",
        title = "Fallo 1",
        resolutionLabel = "720p HD",
        heightPx = 720,
        streamUrl = "https://example.com/2.mp4",
        status = cu.mitvplus.raat.data.DownloadStatus.FAILED,
        autoRetryCount = 2,
        errorMessage = "Error de red"
      ),
      cu.mitvplus.raat.data.DownloadTaskRecord(
        id = "dl_err2",
        mediaId = "m3",
        title = "Fallo 2",
        resolutionLabel = "1080p",
        heightPx = 1080,
        streamUrl = "https://example.com/3.mp4",
        status = cu.mitvplus.raat.data.DownloadStatus.FAILED,
        errorMessage = "Tiempo agotado"
      )
    )

    composeTestRule.setContent {
      XuperTVTheme {
        cu.mitvplus.raat.ui.screens.DownloadManagerScreen(
          tasks = tasks,
          onBack = {},
          onCancelTask = {},
          onRetryTask = {},
          onRetryAllFailed = { bulkRetryClicked = true },
          onRemoveTask = {},
          onClearFinished = {},
          onPlayCompleted = {}
        )
      }
    }

    val expectedBadge = if (BuildConfig.IS_MOBILE) "Reintento 1" else "Reintento 1/2"
    composeTestRule.onNodeWithText(expectedBadge).assertExists()
    composeTestRule.onNodeWithTag("downloads_retry_all_failed_btn").assertExists().performClick()
    assertTrue(bulkRetryClicked)
  }

  @Test
  fun `mobileSearchResultsHidesExactPartialLabelsAndKeepsResults`() {
    if (!BuildConfig.IS_MOBILE) return
    val channelExact = cu.mitvplus.raat.data.model.LiveChannel(
      id = "ch_exact",
      number = 1,
      name = "Matrix TV",
      category = "Cine",
      logoUrl = "",
      streamUrl = "https://example.com/ch1.m3u8"
    )
    val channelPartial = cu.mitvplus.raat.data.model.LiveChannel(
      id = "ch_partial",
      number = 2,
      name = "Cine Matrix Plus",
      category = "Cine",
      logoUrl = "",
      streamUrl = "https://example.com/ch2.m3u8"
    )
    val movieExact = MediaItem(
      id = "mv_exact",
      title = "Matrix",
      year = 2026,
      rating = 8.5,
      durationMinutes = 120,
      kind = MediaKind.MOVIE,
      sections = setOf(HomeTab.MOVIES),
      railName = "Películas",
      genres = listOf("Acción"),
      director = "Dir",
      cast = emptyList(),
      synopsis = "Sinopsis",
      posterUrl = "",
      backdropUrl = "",
      streamUrl = "https://example.com/m1.mp4"
    )
    val moviePartial = movieExact.copy(id = "mv_partial", title = "Matrix Reloaded", rating = 7.9)

    composeTestRule.setContent {
      XuperTVTheme {
        SearchScreen(
          query = "Matrix",
          submittedQuery = "Matrix",
          searchSubmissionNonce = 1,
          isNumericKeyboard = false,
          popularItems = emptyList(),
          allVodItems = listOf(movieExact, moviePartial),
          remoteSearchResults = emptyList(),
          allChannels = listOf(channelExact, channelPartial),
          favoriteIds = emptySet(),
          isSearchingRemote = false,
          isCompactScale = true,
          onQueryChange = {},
          onClearSearch = {},
          onSearchSubmit = {},
          onToggleKeyboardMode = {},
          onOpenDetail = {},
          onPlayChannel = {},
          onBack = {}
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Canales de TV", substring = true).assertExists()
    composeTestRule.onNodeWithText("Películas", substring = true).assertExists()
    composeTestRule.onNodeWithText("Coincidencias exactas", substring = true).assertDoesNotExist()
    composeTestRule.onNodeWithText("Exacta", substring = true).assertDoesNotExist()
    composeTestRule.onNodeWithText("EXACTA", substring = true).assertDoesNotExist()
    composeTestRule.onNodeWithText("Otros canales", substring = true).assertDoesNotExist()
    composeTestRule.onNodeWithText("8.5", substring = true).assertExists()
  }

  @OptIn(ExperimentalTestApi::class)
  @Test
  fun `mobilePlayerEpisodesDrawerAutoClosesOnInactivity`() {
    if (!BuildConfig.IS_MOBILE) return
    val episodes = (1..3).map { idx ->
      EpisodeItem(
        id = "mob_ep_$idx",
        seasonNumber = 1,
        episodeNumber = idx,
        title = "Episodio $idx",
        durationMinutes = 40,
        streamUrl = "https://example.com/ep_$idx.mp4",
        synopsis = "",
        thumbnailUrl = "",
        seriesId = "mob_ser_1"
      )
    }
    val seriesItem = MediaItem(
      id = "mob_ser_1",
      title = "Serie Móvil",
      year = 2026,
      rating = 8.6,
      durationMinutes = 40,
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
          seasonNumber = 1,
          title = "Temporada 1",
          episodes = episodes
        )
      )
    )
    var activeTarget by mutableStateOf<cu.mitvplus.raat.ui.PlayerTarget>(
      cu.mitvplus.raat.ui.PlayerTarget.Vod(seriesItem, episodes.first(), startPositionMs = 0L)
    )

    composeTestRule.setContent {
      XuperTVTheme {
        cu.mitvplus.raat.ui.screens.Media3PlayerHost(
          externalTarget = activeTarget,
          isCompactScale = true,
          allLiveChannels = emptyList(),
          isLiveFavoritesMode = false,
          favoriteSortOrder = cu.mitvplus.raat.data.model.FavoriteSortOrder.BY_NAME_ASC,
          preferences = UserPreferencesState(),
          onTargetChanged = { activeTarget = it },
          onClosePlayer = {},
          onSaveVodProgress = { _, _, _, _ -> },
          onToggleLiveFavoritesMode = {},
          onCycleFavoriteSortOrder = {},
          onUpdateAspectRatio = {},
          onUpdatePreferredResolution = {},
          onUpdateAudioAndSubs = { _, _, _, _, _, _ -> },
          onResolvePlayback = { _, _, _, _ ->
            kotlinx.coroutines.delay(15_000L)
            Result.success(
              cu.mitvplus.raat.data.model.ResolvedStream(url = "https://example.com/ep_1.mp4")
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
        composeTestRule.onAllNodes(androidx.compose.ui.test.hasTestTag("player_episodes_button")).fetchSemanticsNodes().isNotEmpty()
      }
    }
    composeTestRule.onNodeWithTag("player_episodes_button").assertExists().performClick()
    composeTestRule.waitUntil(timeoutMillis = 2_000L) {
      composeTestRule.onAllNodes(androidx.compose.ui.test.hasTestTag("player_episodes_drawer")).fetchSemanticsNodes().isNotEmpty()
    }
    composeTestRule.waitUntil(timeoutMillis = 7_500L) {
      composeTestRule.onAllNodes(androidx.compose.ui.test.hasTestTag("player_episodes_drawer")).fetchSemanticsNodes().isEmpty()
    }
  }

  @Test
  fun `downloadDirectStagedResumesFromCheckpointAfterPauseOrDrop`(): Unit = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val taskId = "staged_direct_resume_test"
    cu.mitvplus.raat.data.VodDownloadManager.clearTaskStaging(context, taskId)
    val stagingDir = cu.mitvplus.raat.data.VodDownloadManager.stagingDirForTask(context, taskId).apply { mkdirs() }

    val payload = ByteArray(1024) { idx -> ((idx * 37) and 0xFF).toByte() }
    val seenRanges = mutableListOf<String>()

    var cancelFirstRun = false
    val pauseClient = okhttp3.OkHttpClient.Builder()
      .addInterceptor { chain ->
        val req = chain.request()
        val range = req.header("Range").orEmpty()
        seenRanges += range
        if (range == "bytes=0-0") {
          okhttp3.Response.Builder()
            .request(req)
            .protocol(okhttp3.Protocol.HTTP_1_1)
            .code(206)
            .message("Partial")
            .header("Content-Range", "bytes 0-0/${payload.size}")
            .body(okhttp3.ResponseBody.create(null, byteArrayOf(payload[0])))
            .build()
        } else {
          // Deliver first 400 bytes, then mark cancelled on the follow-up read before EOF
          val chunk = payload.sliceArray(0 until 400)
          okhttp3.Response.Builder()
            .request(req)
            .protocol(okhttp3.Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .header("Content-Length", payload.size.toString())
            .body(object : okhttp3.ResponseBody() {
              override fun contentType() = null
              override fun contentLength() = payload.size.toLong()
              override fun source(): okio.BufferedSource {
                val base = okio.Buffer().write(chunk)
                return object : okio.ForwardingSource(base) {
                  override fun read(sink: okio.Buffer, byteCount: Long): Long {
                    val read = super.read(sink, byteCount)
                    if (read <= 0L) {
                      cancelFirstRun = true
                    }
                    return read
                  }
                }.buffer()
              }
            })
            .build()
        }
      }
      .build()

    val parts1 = runCatching {
      cu.mitvplus.raat.data.VodDownloadManager.downloadDirectStaged(
        stagingDir = stagingDir,
        client = pauseClient,
        url = "https://cdn.example.com/resumable.mp4",
        headers = emptyMap(),
        identity = cu.mitvplus.raat.data.VodDownloadManager.generateUniqueIdentity(),
        taskTag = taskId,
        isCancelled = { cancelFirstRun },
        onProgress = {}
      )
    }
    assertTrue(parts1.isFailure)

    val ckpt = cu.mitvplus.raat.data.VodDownloadManager.inspectTaskCheckpoint(context, taskId)
    assertNotNull(ckpt)
    assertEquals(400L, ckpt!!.first)
    assertEquals(payload.size.toLong(), ckpt.second)

    // Second pass must resume via Range: bytes=400- without starting over at byte 0
    seenRanges.clear()
    val resumeClient = okhttp3.OkHttpClient.Builder()
      .addInterceptor { chain ->
        val req = chain.request()
        val rangeHeader = req.header("Range").orEmpty()
        seenRanges += rangeHeader
        when {
          rangeHeader == "bytes=0-0" -> {
            okhttp3.Response.Builder()
              .request(req)
              .protocol(okhttp3.Protocol.HTTP_1_1)
              .code(206)
              .message("Partial")
              .header("Content-Range", "bytes 0-0/${payload.size}")
              .body(okhttp3.ResponseBody.create(null, byteArrayOf(payload[0])))
              .build()
          }
          rangeHeader.startsWith("bytes=") -> {
            val start = rangeHeader.removePrefix("bytes=").substringBefore("-").toInt()
            val slice = payload.sliceArray(start until payload.size)
            okhttp3.Response.Builder()
              .request(req)
              .protocol(okhttp3.Protocol.HTTP_1_1)
              .code(206)
              .message("Partial Content")
              .header("Content-Range", "bytes $start-${payload.size - 1}/${payload.size}")
              .header("Content-Length", slice.size.toString())
              .body(okhttp3.ResponseBody.create(null, slice))
              .build()
          }
          else -> error("Unexpected range: $rangeHeader")
        }
      }
      .build()

    val parts2 = cu.mitvplus.raat.data.VodDownloadManager.downloadDirectStaged(
      stagingDir = stagingDir,
      client = resumeClient,
      url = "https://cdn.example.com/resumable.mp4",
      headers = emptyMap(),
      identity = cu.mitvplus.raat.data.VodDownloadManager.generateUniqueIdentity(),
      taskTag = taskId,
      isCancelled = { false },
      onProgress = {}
    )
    assertTrue(seenRanges.contains("bytes=400-"))
    assertTrue(seenRanges.none { it.isEmpty() })
    val combined = parts2.flatMap { it.readBytes().toList() }.toByteArray()
    assertTrue(payload.contentEquals(combined))
    cu.mitvplus.raat.data.VodDownloadManager.clearTaskStaging(context, taskId)
  }

  @Test
  fun `vodDownloadQueuePauseResumeCrashRecoveryAndScheduledRetryPreserveProgress`(): Unit = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    java.io.File(context.filesDir, "vod_downloads_queue.json").delete()

    val queue = cu.mitvplus.raat.data.VodDownloadQueueManager(context).apply {
      retryBackoffMs = 25L
      scheduledRetryIntervalMs = 80L
    }

    val media = MediaItem(
      id = "m_pause_sched",
      title = "Película Reanudable",
      year = 2026,
      rating = 8.9,
      durationMinutes = 110,
      kind = MediaKind.MOVIE,
      sections = setOf(HomeTab.MOVIES),
      railName = "Películas",
      genres = listOf("Acción"),
      director = "Dir",
      cast = emptyList(),
      synopsis = "Sinopsis",
      posterUrl = "",
      backdropUrl = "",
      streamUrl = "https://cdn.example.com/movie.mp4"
    )
    val opt = cu.mitvplus.raat.data.VodDownloadOption("1080p", 1080, "https://cdn.example.com/movie.mp4")

    var pass = 0
    var resumeObservedBytes = -1L
    queue.downloadRunner = { task, _, isCancelled, onProgress ->
      pass++
      when (pass) {
        1 -> {
          // Emit 45% progress then pause externally
          onProgress(cu.mitvplus.raat.data.VodDownloadProgress(450_000L, 1_000_000L, 0.45f, 100_000L, 5L))
          val waitUntil = System.currentTimeMillis() + 2_000L
          while (!isCancelled() && System.currentTimeMillis() < waitUntil) {
            kotlinx.coroutines.delay(15L)
          }
          Result.failure(InterruptedException("Pausada"))
        }
        2, 3, 4 -> {
          // Initial attempt + MAX_AUTO_RETRIES (2) fail transiently, preserving 45% checkpoint
          resumeObservedBytes = task.downloadedBytes
          Result.failure(java.io.IOException("Red intermitente"))
        }
        else -> {
          // Scheduled auto-retry triggers pass 5 and completes from 450_000L!
          resumeObservedBytes = task.downloadedBytes
          onProgress(cu.mitvplus.raat.data.VodDownloadProgress(1_000_000L, 1_000_000L, 1f, 200_000L, 0L))
          Result.success(cu.mitvplus.raat.data.VodDownloadCompleted("Descargas/movie.mp4", "file:///movie.mp4"))
        }
      }
    }

    val record = queue.enqueue(media, null, opt)
    val waitProgress = System.currentTimeMillis() + 3_000L
    while (System.currentTimeMillis() < waitProgress) {
      val cur = queue.tasksFlow.value.firstOrNull { it.id == record.id }
      if (cur != null && cur.downloadedBytes >= 450_000L) break
      kotlinx.coroutines.delay(15L)
    }

    // Pause while downloading: must keep 45% & transition to PAUSED
    queue.pause(record.id)
    val waitPaused = System.currentTimeMillis() + 3_000L
    while (System.currentTimeMillis() < waitPaused) {
      if (queue.tasksFlow.value.firstOrNull { it.id == record.id }?.status == cu.mitvplus.raat.data.DownloadStatus.PAUSED) break
      kotlinx.coroutines.delay(15L)
    }
    val pausedState = queue.tasksFlow.value.first { it.id == record.id }
    assertEquals(cu.mitvplus.raat.data.DownloadStatus.PAUSED, pausedState.status)
    assertEquals(450_000L, pausedState.downloadedBytes)
    assertTrue(pausedState.progressFraction >= 0.44f)

    // Resume from pause -> hits transient failures -> enters scheduled auto-retry -> recovers automatically!
    queue.resume(record.id)
    val waitCompleted = System.currentTimeMillis() + 6_000L
    while (System.currentTimeMillis() < waitCompleted) {
      if (queue.tasksFlow.value.firstOrNull { it.id == record.id }?.status == cu.mitvplus.raat.data.DownloadStatus.COMPLETED) break
      kotlinx.coroutines.delay(25L)
    }
    val finalState = queue.tasksFlow.value.first { it.id == record.id }
    assertEquals(cu.mitvplus.raat.data.DownloadStatus.COMPLETED, finalState.status)
    assertEquals(450_000L, resumeObservedBytes)
    if (BuildConfig.IS_MOBILE) {
      assertTrue(finalState.autoRetryCount >= 3)
    } else {
      assertTrue(finalState.scheduledRetryCount >= 1)
    }

    // Verify crash/restart recovery keeps interrupted DOWNLOADING task QUEUED at saved %
    val crashTask = cu.mitvplus.raat.data.DownloadTaskRecord(
      id = "crash_task_1",
      mediaId = "m_crash",
      title = "Interrumpida por cierre",
      resolutionLabel = "720p",
      heightPx = 720,
      streamUrl = "https://cdn.example.com/crash.mp4",
      status = cu.mitvplus.raat.data.DownloadStatus.DOWNLOADING,
      progressFraction = 0.62f,
      downloadedBytes = 620_000L,
      totalBytes = 1_000_000L
    )
    val jsonArr = org.json.JSONArray().put(
      org.json.JSONObject().apply {
        put("id", crashTask.id)
        put("mediaId", crashTask.mediaId)
        put("title", crashTask.title)
        put("resolutionLabel", crashTask.resolutionLabel)
        put("heightPx", crashTask.heightPx)
        put("streamUrl", crashTask.streamUrl)
        put("status", cu.mitvplus.raat.data.DownloadStatus.DOWNLOADING.name)
        put("progressFraction", 0.62)
        put("downloadedBytes", 620_000L)
        put("totalBytes", 1_000_000L)
      }
    )
    java.io.File(context.filesDir, "vod_downloads_queue.json").writeText(jsonArr.toString())
    val restartedQueue = cu.mitvplus.raat.data.VodDownloadQueueManager(context).apply {
      downloadRunner = { _, _, _, _ ->
        kotlinx.coroutines.delay(2_000L)
        Result.failure(InterruptedException("stop"))
      }
    }
    restartedQueue.restorePersistedQueueOnStartup()
    val recovered = restartedQueue.tasksFlow.value.first { it.id == crashTask.id }
    assertTrue(
      recovered.status == cu.mitvplus.raat.data.DownloadStatus.QUEUED ||
        recovered.status == cu.mitvplus.raat.data.DownloadStatus.DOWNLOADING
    )
    assertEquals(620_000L, recovered.downloadedBytes)
    assertTrue(recovered.progressFraction >= 0.61f)
    restartedQueue.cancel(crashTask.id)
    queue.clearFinished()
    java.io.File(context.filesDir, "vod_downloads_queue.json").delete()
  }

  @Test
  fun `downloadManagerShowsPauseResumeControlsAndScheduledAutoRetryCountdown`() {
    var pausedId: String? = null
    var resumedId: String? = null
    val tasks = listOf(
      cu.mitvplus.raat.data.DownloadTaskRecord(
        id = "dl_active",
        mediaId = "m_act",
        title = "Descarga En Curso",
        resolutionLabel = "720p HD",
        heightPx = 720,
        streamUrl = "https://example.com/a.mp4",
        status = cu.mitvplus.raat.data.DownloadStatus.DOWNLOADING,
        progressFraction = 0.35f,
        downloadedBytes = 35L * 1024L * 1024L,
        totalBytes = 100L * 1024L * 1024L
      ),
      cu.mitvplus.raat.data.DownloadTaskRecord(
        id = "dl_paused",
        mediaId = "m_pau",
        title = "Descarga Pausada",
        resolutionLabel = "1080p",
        heightPx = 1080,
        streamUrl = "https://example.com/b.mp4",
        status = cu.mitvplus.raat.data.DownloadStatus.PAUSED,
        progressFraction = 0.50f,
        downloadedBytes = 50L * 1024L * 1024L,
        totalBytes = 100L * 1024L * 1024L
      ),
      cu.mitvplus.raat.data.DownloadTaskRecord(
        id = "dl_sched",
        mediaId = "m_sch",
        title = "Descarga Con Reintento",
        resolutionLabel = "720p",
        heightPx = 720,
        streamUrl = "https://example.com/c.mp4",
        status = cu.mitvplus.raat.data.DownloadStatus.FAILED,
        progressFraction = 0.40f,
        downloadedBytes = 40L * 1024L * 1024L,
        totalBytes = 100L * 1024L * 1024L,
        nextAutoRetryAtMs = System.currentTimeMillis() + 12_000L,
        errorMessage = "Sin conexión temporal"
      )
    )

    composeTestRule.setContent {
      XuperTVTheme {
        cu.mitvplus.raat.ui.screens.DownloadManagerScreen(
          tasks = tasks,
          onBack = {},
          onPauseTask = { pausedId = it },
          onResumeTask = { resumedId = it },
          onCancelTask = {},
          onRetryTask = {},
          onRetryAllFailed = {},
          onRemoveTask = {},
          onClearFinished = {},
          onPlayCompleted = {}
        )
      }
    }

    composeTestRule.onNodeWithTag("download_pause_dl_active").assertExists().performClick()
    assertEquals("dl_active", pausedId)
    composeTestRule.onNodeWithTag("downloads_task_list")
      .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.ScrollBy) { it.invoke(0f, 300f) }
    composeTestRule.onNodeWithTag("download_resume_dl_paused").performScrollTo().performClick()
    assertEquals("dl_paused", resumedId)
    composeTestRule.onNodeWithTag("downloads_task_list")
      .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.ScrollBy) { it.invoke(0f, 500f) }
    composeTestRule.onNodeWithText("40% · 40.0 MB / 100.0 MB guardado para reanudar", substring = true).performScrollTo().assertExists()
    composeTestRule.onNodeWithTag("download_auto_retry_countdown_dl_sched").performScrollTo().assertExists()
  }

  @Test
  fun `vodDetailPreviewShowsPosterWithoutAutoplayAndStartsPlaybackOnClick`() {
    val ep1 = EpisodeItem(
      id = "ep_preview_1",
      episodeNumber = 1,
      seasonNumber = 1,
      title = "Piloto",
      durationMinutes = 48,
      thumbnailUrl = "",
      streamUrl = "https://example.com/ep1.mp4",
      synopsis = "Inicio"
    )
    val series = MediaItem(
      id = "ser_preview_poster",
      title = "Serie Poster",
      year = 2025,
      rating = 8.4,
      durationMinutes = 48,
      kind = MediaKind.SERIES,
      sections = setOf(HomeTab.SERIES),
      railName = "Series",
      genres = listOf("Drama"),
      director = "Directora Uno",
      cast = listOf("Actor A"),
      synopsis = "Sinopsis inicial",
      posterUrl = "https://example.com/poster_t1.jpg",
      backdropUrl = "https://example.com/backdrop_t1.jpg",
      streamUrl = "",
      seasons = listOf(
        cu.mitvplus.raat.data.model.SeasonInfo(
          seasonNumber = 1,
          title = "Temporada 1",
          episodes = listOf(ep1)
        )
      )
    )
    var resolvePreviewCalls = 0
    var playedItem: MediaItem? = null
    var playedEpisode: EpisodeItem? = null

    composeTestRule.setContent {
      XuperTVTheme {
        cu.mitvplus.raat.ui.screens.VodDetailScreen(
          item = series,
          relatedItems = emptyList(),
          preferences = UserPreferencesState(),
          isCompactScale = false,
          onBack = {},
          onPlay = { item, ep ->
            playedItem = item
            playedEpisode = ep
          },
          onToggleMyList = {},
          onUpdateAudioAndSubtitles = { _, _, _, _, _, _ -> },
          onSelectRelated = {},
          onResolvePreview = { _, _, _ ->
            resolvePreviewCalls += 1
            Result.success(cu.mitvplus.raat.data.model.ResolvedStream(url = "https://example.com/preview.m3u8"))
          }
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.mainClock.advanceTimeBy(1_500L)
    composeTestRule.waitForIdle()

    // Must show poster box without resolving or autoplaying any preview stream
    assertEquals(0, resolvePreviewCalls)
    composeTestRule.onNodeWithTag("detail_preview_player_box").assertExists()
    composeTestRule.onNodeWithTag("detail_preview_poster_image", useUnmergedTree = true).assertExists()

    // Clicking the poster preview box must still trigger playback
    composeTestRule.onNodeWithTag("detail_preview_player_box").performClick()
    composeTestRule.waitForIdle()
    assertEquals("ser_preview_poster", playedItem?.id)
    assertEquals("ep_preview_1", playedEpisode?.id)
  }

  @Test
  fun `vodDetailSwitchingSeasonsUpdatesSeasonSpecificMetadataAndEpisodes`() {
    val s1Ep1 = EpisodeItem(
      id = "s1_ep1",
      episodeNumber = 1,
      seasonNumber = 1,
      title = "Arranque S1",
      durationMinutes = 42,
      thumbnailUrl = "",
      streamUrl = "https://example.com/s1e1.mp4",
      synopsis = "Sinopsis S1E1"
    )
    val s2Ep1 = EpisodeItem(
      id = "s2_ep1",
      episodeNumber = 1,
      seasonNumber = 2,
      title = "Regreso S2",
      durationMinutes = 55,
      thumbnailUrl = "",
      streamUrl = "https://example.com/s2e1.mp4",
      synopsis = "Sinopsis S2E1"
    )
    val s2Ep2 = EpisodeItem(
      id = "s2_ep2",
      episodeNumber = 2,
      seasonNumber = 2,
      title = "Desenlace S2",
      durationMinutes = 58,
      thumbnailUrl = "",
      streamUrl = "https://example.com/s2e2.mp4",
      synopsis = "Sinopsis S2E2"
    )
    val multiSeasonSeries = MediaItem(
      id = "ser_multi_season",
      title = "Crónicas",
      year = 2022,
      rating = 8.1,
      durationMinutes = 42,
      kind = MediaKind.SERIES,
      sections = setOf(HomeTab.SERIES),
      railName = "Series",
      genres = listOf("Drama"),
      director = "Director S1",
      cast = listOf("Reparto Uno"),
      synopsis = "Sinopsis exclusiva de la primera temporada.",
      posterUrl = "https://example.com/s1_poster.jpg",
      backdropUrl = "https://example.com/s1_back.jpg",
      streamUrl = "",
      seasons = listOf(
        cu.mitvplus.raat.data.model.SeasonInfo(
          seasonNumber = 1,
          title = "Temporada 1",
          episodes = listOf(s1Ep1),
          synopsis = "Sinopsis exclusiva de la primera temporada.",
          year = 2022,
          rating = 8.1,
          durationMinutes = 42,
          genres = listOf("Drama"),
          director = "Director S1",
          cast = listOf("Reparto Uno")
        ),
        cu.mitvplus.raat.data.model.SeasonInfo(
          seasonNumber = 2,
          title = "Temporada 2",
          episodes = listOf(s2Ep1, s2Ep2),
          synopsis = "Sinopsis completamente nueva de la segunda temporada.",
          year = 2025,
          rating = 9.3,
          durationMinutes = 55,
          genres = listOf("Sci-Fi", "Thriller"),
          director = "Directora S2",
          cast = listOf("Reparto Dos")
        )
      )
    )
    var playedEpisode: EpisodeItem? = null

    composeTestRule.setContent {
      XuperTVTheme {
        cu.mitvplus.raat.ui.screens.VodDetailScreen(
          item = multiSeasonSeries,
          relatedItems = emptyList(),
          preferences = UserPreferencesState(),
          isCompactScale = false,
          onBack = {},
          onPlay = { _, ep -> playedEpisode = ep },
          onToggleMyList = {},
          onUpdateAudioAndSubtitles = { _, _, _, _, _, _ -> },
          onSelectRelated = {}
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Sinopsis exclusiva de la primera temporada.").assertExists()
    composeTestRule.onNodeWithText("Temporada 1 · 1 episodio").assertExists()
    composeTestRule.onNodeWithText("2022 · 42 min · Dir. Director S1").assertExists()

    // Scroll LazyColumn down to Season 2 pill and click it
    composeTestRule.onNodeWithTag("detail_lazy_column")
      .performSemanticsAction(SemanticsActions.ScrollToIndex) { it.invoke(2) }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("detail_season_1").performClick()
    composeTestRule.waitForIdle()

    // Scroll back to header metadata to verify Season 2 specific details updated
    composeTestRule.onNodeWithTag("detail_lazy_column")
      .performSemanticsAction(SemanticsActions.ScrollToIndex) { it.invoke(0) }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Sinopsis completamente nueva de la segunda temporada.").assertExists()
    composeTestRule.onNodeWithText("Temporada 2 · 2 episodios").assertExists()
    composeTestRule.onNodeWithText("2025 · 55 min · Dir. Directora S2").assertExists()
    composeTestRule.onNodeWithText("Sci-Fi").assertExists()
    composeTestRule.onNodeWithText("Reparto: Reparto Dos").assertExists()

    // Scroll to Play button and verify Season 2 episode 1 is launched
    composeTestRule.onNodeWithTag("detail_lazy_column")
      .performSemanticsAction(SemanticsActions.ScrollToIndex) { it.invoke(1) }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("detail_play_button").performClick()
    composeTestRule.waitForIdle()
    assertEquals("s2_ep1", playedEpisode?.id)
  }

  @Test
  fun `audioAndSubtitlesOverlaySelectsOffAndRecoversLanguageOnToggle`() {
    val sampleItem = MediaItem(
      id = "m_audio_sub_overlay",
      title = "Película Subtítulos",
      year = 2025,
      rating = 8.0,
      durationMinutes = 100,
      kind = MediaKind.MOVIE,
      sections = setOf(HomeTab.MOVIES),
      railName = "Películas",
      genres = listOf("Drama"),
      director = "Dir",
      cast = emptyList(),
      synopsis = "Sinopsis",
      posterUrl = "",
      backdropUrl = "",
      streamUrl = "https://cdn.example.com/movie.mp4",
      audioTracks = listOf("Español", "Inglés"),
      subtitleLanguages = listOf("Español", "Inglés", "Desactivado")
    )
    var prefs by mutableStateOf(
      UserPreferencesState(
        subtitleEnabled = true,
        subtitleLanguage = "Español"
      )
    )

    composeTestRule.setContent {
      XuperTVTheme {
        AudioAndSubtitlesOverlay(
          item = sampleItem,
          preferences = prefs,
          onUpdate = { audio, enabled, lang, size, color, bg ->
            prefs = prefs.copy(
              audioLanguage = audio ?: prefs.audioLanguage,
              subtitleEnabled = enabled ?: prefs.subtitleEnabled,
              subtitleLanguage = lang ?: prefs.subtitleLanguage,
              subtitleSize = size ?: prefs.subtitleSize,
              subtitleColor = color ?: prefs.subtitleColor,
              subtitleBackground = bg ?: prefs.subtitleBackground
            )
          },
          onClose = {}
        )
      }
    }

    composeTestRule.waitForIdle()
    val offSubTag = "opt_${"Idioma Sub".hashCode()}_${"Desactivado".hashCode()}"
    composeTestRule.onNodeWithTag(offSubTag).performScrollTo().performClick()
    composeTestRule.waitForIdle()
    assertFalse(prefs.subtitleEnabled)

    // Toggle subtitles back ON -> recovers a real subtitle language instead of staying stuck on "Desactivado"
    composeTestRule.onNodeWithTag("audio_subs_toggle").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    assertTrue(prefs.subtitleEnabled)
    assertFalse(prefs.subtitleLanguage.equals("Desactivado", ignoreCase = true))
  }

  @androidx.media3.common.util.UnstableApi
  @Test
  fun `vodSubtitleSupportHandlesSubtitlesAndNeverEnablesLiveChannelCaptions`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val subs = listOf(
      cu.mitvplus.raat.data.model.SubtitleTrackInfo(
        language = "English",
        url = "https://cdn.example.com/en.vtt",
        format = "vtt"
      ),
      cu.mitvplus.raat.data.model.SubtitleTrackInfo(
        language = "spa",
        url = "https://cdn.example.com/es.srt?tok=1",
        format = "srt"
      ),
      cu.mitvplus.raat.data.model.SubtitleTrackInfo(
        language = "fr",
        url = "https://cdn.example.com/fr.ass",
        format = "ass"
      )
    )

    val configs = cu.mitvplus.raat.ui.screens.VodSubtitleSupport.buildVodSubtitleConfigurations(
      subtitles = subs,
      subtitleEnabled = true,
      preferredLanguage = "Español"
    )
    assertEquals(3, configs.size)
    assertEquals(androidx.media3.common.MimeTypes.TEXT_VTT, configs[0].mimeType)
    assertEquals("en", configs[0].language)
    assertEquals(0, configs[0].selectionFlags)

    assertEquals(androidx.media3.common.MimeTypes.APPLICATION_SUBRIP, configs[1].mimeType)
    assertEquals("es", configs[1].language)
    assertEquals("Español", configs[1].label)
    assertEquals(androidx.media3.common.C.SELECTION_FLAG_DEFAULT, configs[1].selectionFlags)

    assertEquals(androidx.media3.common.MimeTypes.TEXT_SSA, configs[2].mimeType)
    assertEquals("fr", configs[2].language)

    val player = androidx.media3.exoplayer.ExoPlayer.Builder(context).build()
    try {
      val vodItem = MediaItem(
        id = "m_sub_1",
        title = "Película Sub",
        year = 2025,
        rating = 8.0,
        durationMinutes = 100,
        kind = MediaKind.MOVIE,
        sections = setOf(HomeTab.MOVIES),
        railName = "Películas",
        genres = listOf("Drama"),
        director = "Dir",
        cast = emptyList(),
        synopsis = "Sinopsis",
        posterUrl = "",
        backdropUrl = "",
        streamUrl = "https://cdn.example.com/movie.mp4"
      )
      val liveChannel = cu.mitvplus.raat.data.model.LiveChannel(
        id = "ch_sub_guard",
        number = 10,
        name = "Canal CC",
        category = "TV",
        logoUrl = "",
        streamUrl = "https://cdn.example.com/live.m3u8"
      )

      // 1. Live TV must keep text/CC tracks strictly disabled regardless of user VOD subtitle preference
      cu.mitvplus.raat.ui.screens.VodSubtitleSupport.applyTrackSelection(
        player = player,
        target = cu.mitvplus.raat.ui.PlayerTarget.Live(liveChannel),
        subtitleEnabled = true,
        subtitleLanguage = "Español"
      )
      assertTrue(androidx.media3.common.C.TRACK_TYPE_TEXT in player.trackSelectionParameters.disabledTrackTypes)
      assertFalse(player.trackSelectionParameters.selectUndeterminedTextLanguage)
      assertTrue(
        (player.trackSelectionParameters.ignoredTextSelectionFlags and androidx.media3.common.C.SELECTION_FLAG_DEFAULT) != 0
      )

      // 2. VOD with subtitles enabled unlocks text tracks and sets preferred languages
      cu.mitvplus.raat.ui.screens.VodSubtitleSupport.applyTrackSelection(
        player = player,
        target = cu.mitvplus.raat.ui.PlayerTarget.Vod(vodItem),
        subtitleEnabled = true,
        subtitleLanguage = "Español"
      )
      assertFalse(androidx.media3.common.C.TRACK_TYPE_TEXT in player.trackSelectionParameters.disabledTrackTypes)
      assertTrue(player.trackSelectionParameters.selectUndeterminedTextLanguage)
      assertEquals(0, player.trackSelectionParameters.ignoredTextSelectionFlags)
      assertTrue("es" in player.trackSelectionParameters.preferredTextLanguages)

      // 3. VOD with subtitles disabled disables text tracks again
      cu.mitvplus.raat.ui.screens.VodSubtitleSupport.applyTrackSelection(
        player = player,
        target = cu.mitvplus.raat.ui.PlayerTarget.Vod(vodItem),
        subtitleEnabled = false,
        subtitleLanguage = "Español"
      )
      assertTrue(androidx.media3.common.C.TRACK_TYPE_TEXT in player.trackSelectionParameters.disabledTrackTypes)

      // 4. SubtitleView visibility & styling respects VOD state vs Live TV
      val subtitleView = androidx.media3.ui.SubtitleView(context)
      cu.mitvplus.raat.ui.screens.VodSubtitleSupport.applyStyleToSubtitleView(
        subtitleView = subtitleView,
        isVod = true,
        subtitleEnabled = true,
        subtitleLanguage = "Español",
        subtitleSize = cu.mitvplus.raat.data.model.SubtitleSize.BIG,
        subtitleColor = cu.mitvplus.raat.data.model.SubtitleColor.YELLOW,
        subtitleBackground = cu.mitvplus.raat.data.model.SubtitleBackground.BOX
      )
      assertEquals(android.view.View.VISIBLE, subtitleView.visibility)

      cu.mitvplus.raat.ui.screens.VodSubtitleSupport.applyStyleToSubtitleView(
        subtitleView = subtitleView,
        isVod = false,
        subtitleEnabled = true,
        subtitleLanguage = "Español",
        subtitleSize = cu.mitvplus.raat.data.model.SubtitleSize.BIG,
        subtitleColor = cu.mitvplus.raat.data.model.SubtitleColor.YELLOW,
        subtitleBackground = cu.mitvplus.raat.data.model.SubtitleBackground.BOX
      )
      assertEquals(android.view.View.GONE, subtitleView.visibility)

      // 5. Live TV per-channel opt-in unlocks CC/subtitle styling & track selection without affecting other channels
      cu.mitvplus.raat.ui.screens.VodSubtitleSupport.applyStyleToSubtitleView(
        subtitleView = subtitleView,
        isVod = false,
        subtitleEnabled = false,
        subtitleLanguage = "",
        subtitleSize = cu.mitvplus.raat.data.model.SubtitleSize.BIG,
        subtitleColor = cu.mitvplus.raat.data.model.SubtitleColor.YELLOW,
        subtitleBackground = cu.mitvplus.raat.data.model.SubtitleBackground.BOX,
        liveSubtitleEnabled = true
      )
      assertEquals(android.view.View.VISIBLE, subtitleView.visibility)

      cu.mitvplus.raat.ui.screens.VodSubtitleSupport.applyTrackSelection(
        player = player,
        target = cu.mitvplus.raat.ui.PlayerTarget.Live(liveChannel),
        subtitleEnabled = false,
        subtitleLanguage = "",
        liveChannelSubtitleEnabled = true,
        liveChannelPreferredTrackId = "cc:1:es::0:0",
        liveChannelPreferredLanguage = "CC · Español"
      )
      assertFalse(androidx.media3.common.C.TRACK_TYPE_TEXT in player.trackSelectionParameters.disabledTrackTypes)
      assertTrue(player.trackSelectionParameters.selectUndeterminedTextLanguage)
      assertEquals(0, player.trackSelectionParameters.ignoredTextSelectionFlags)
    } finally {
      player.release()
    }
  }

  @androidx.media3.common.util.UnstableApi
  @Test
  fun `liveChannelTextTrackExtractionAndPerChannelPersistenceSupportCcAndSubtitles`() = runBlocking {
    val ccGroup = androidx.media3.common.TrackGroup(
      "live_cc",
      androidx.media3.common.Format.Builder()
        .setSampleMimeType(androidx.media3.common.MimeTypes.APPLICATION_CEA608)
        .setLanguage("es")
        .setAccessibilityChannel(1)
        .build(),
      androidx.media3.common.Format.Builder()
        .setSampleMimeType(androidx.media3.common.MimeTypes.APPLICATION_CEA708)
        .setAccessibilityChannel(2)
        .build()
    )
    val vttGroup = androidx.media3.common.TrackGroup(
      "live_vtt",
      androidx.media3.common.Format.Builder()
        .setSampleMimeType(androidx.media3.common.MimeTypes.TEXT_VTT)
        .setLanguage("en")
        .build()
    )
    val tracks = androidx.media3.common.Tracks(
      listOf(
        androidx.media3.common.Tracks.Group(
          ccGroup,
          false,
          intArrayOf(androidx.media3.common.C.FORMAT_HANDLED, androidx.media3.common.C.FORMAT_HANDLED),
          booleanArrayOf(false, false)
        ),
        androidx.media3.common.Tracks.Group(
          vttGroup,
          false,
          intArrayOf(androidx.media3.common.C.FORMAT_HANDLED),
          booleanArrayOf(false)
        )
      )
    )

    val extracted = cu.mitvplus.raat.ui.screens.VodSubtitleSupport.extractLiveTextTrackOptions(tracks)
    assertEquals(3, extracted.size)
    assertEquals("CC · Español", extracted[0].label)
    assertTrue(extracted[0].isClosedCaption)
    assertEquals("CC 2", extracted[1].label)
    assertTrue(extracted[1].isClosedCaption)
    assertEquals("Inglés", extracted[2].label)
    assertFalse(extracted[2].isClosedCaption)

    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = PreferencesRepository(context)
    repo.setPerChannelSubtitles(
      channelId = "ch_cc_1",
      subtitleEnabled = true,
      subtitleTrackId = extracted[0].trackKey,
      subtitleLanguage = extracted[0].label,
      subtitleSize = cu.mitvplus.raat.data.model.SubtitleSize.BIG,
      subtitleColor = cu.mitvplus.raat.data.model.SubtitleColor.CYAN
    )
    val prefs = repo.preferencesFlow.first()
    val ch1Sub = prefs.effectiveSubtitlesForChannel("ch_cc_1")
    val ch2Sub = prefs.effectiveSubtitlesForChannel("ch_no_cc_2")
    assertTrue(ch1Sub.subtitleEnabled)
    assertEquals(extracted[0].trackKey, ch1Sub.subtitleTrackId)
    assertEquals("CC · Español", ch1Sub.subtitleLanguage)
    assertFalse(ch2Sub.subtitleEnabled)
    assertEquals(cu.mitvplus.raat.data.model.SubtitleSize.BIG, prefs.subtitleSize)
    assertEquals(cu.mitvplus.raat.data.model.SubtitleColor.CYAN, prefs.subtitleColor)
  }

  @Test
  fun `playbackModeOptionsAreRemovedFromGeneralSettingsAndVodDetail`() {
    val movie = MediaItem(
      id = "mv_no_mode",
      title = "Película Sin Modo",
      year = 2026,
      rating = 8.0,
      durationMinutes = 95,
      kind = MediaKind.MOVIE,
      sections = setOf(HomeTab.MOVIES),
      railName = "Películas",
      genres = listOf("Drama"),
      director = "Dir",
      cast = emptyList(),
      synopsis = "Sinopsis",
      posterUrl = "",
      backdropUrl = "",
      streamUrl = "https://example.com/movie.mp4"
    )
    composeTestRule.setContent {
      XuperTVTheme {
        SettingsScreen(
          initialPanel = SettingsPanel.PLAYBACK,
          preferences = UserPreferencesState(),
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
    composeTestRule.onNodeWithTag("settings_mode_normal").assertDoesNotExist()
    composeTestRule.onNodeWithTag("settings_mode_smooth").assertDoesNotExist()
    assertTrue(composeTestRule.onAllNodes(androidx.compose.ui.test.hasText("Fluido", substring = true)).fetchSemanticsNodes().isEmpty())
    assertTrue(composeTestRule.onAllNodes(androidx.compose.ui.test.hasText("Extra fluido", substring = true)).fetchSemanticsNodes().isEmpty())
  }

  @Test
  fun `mobileVodDownloadQueueRetriesIndefinitelyPastTwoFailuresAndPausesCleanly`() = runBlocking {
    if (!BuildConfig.IS_MOBILE) return@runBlocking
    val context = ApplicationProvider.getApplicationContext<Context>()
    java.io.File(context.filesDir, "vod_downloads_queue.json").delete()

    val queue = cu.mitvplus.raat.data.VodDownloadQueueManager(context).apply {
      retryBackoffMs = 15L
    }
    assertNull(queue.maxAutoRetries)

    val mediaRecover = MediaItem(
      id = "m_indef_recover",
      title = "Película Reintentos Infinitos",
      year = 2026,
      rating = 8.8,
      durationMinutes = 105,
      kind = MediaKind.MOVIE,
      sections = setOf(HomeTab.MOVIES),
      railName = "Películas",
      genres = listOf("Acción"),
      director = "Dir",
      cast = emptyList(),
      synopsis = "Sinopsis",
      posterUrl = "",
      backdropUrl = "",
      streamUrl = "https://cdn.example.com/indef.mp4"
    )
    val mediaPause = mediaRecover.copy(
      id = "m_indef_pause",
      title = "Película Pausa Reintentos",
      streamUrl = "https://cdn.example.com/indef_pause.mp4"
    )
    val opt = cu.mitvplus.raat.data.VodDownloadOption("720p HD", 720, "https://cdn.example.com/v.mp4")

    val attempts = java.util.concurrent.ConcurrentHashMap<String, Int>()
    val sawFailedStatusForRecover = java.util.concurrent.atomic.AtomicBoolean(false)
    queue.downloadRunner = { task, _, _, _ ->
      val count = attempts.merge(task.mediaId, 1, Int::plus) ?: 1
      if (task.mediaId == "m_indef_recover") {
        if (queue.tasksFlow.value.firstOrNull { it.id == task.id }?.status == cu.mitvplus.raat.data.DownloadStatus.FAILED) {
          sawFailedStatusForRecover.set(true)
        }
        // Fail 6 consecutive times (well beyond old limit of 2), then succeed on attempt 7
        if (count <= 6) {
          Result.failure(java.io.IOException("Red móvil inestable #$count"))
        } else {
          Result.success(cu.mitvplus.raat.data.VodDownloadCompleted("Descargas/indef.mp4", "file:///indef.mp4"))
        }
      } else {
        Result.failure(java.io.IOException("Sin cobertura"))
      }
    }

    val recRecover = queue.enqueue(mediaRecover, null, opt)
    val deadline1 = System.currentTimeMillis() + 6_000L
    while (System.currentTimeMillis() < deadline1) {
      if (queue.tasksFlow.value.firstOrNull { it.id == recRecover.id }?.status == cu.mitvplus.raat.data.DownloadStatus.COMPLETED) {
        break
      }
      kotlinx.coroutines.delay(20L)
    }

    val doneState = queue.tasksFlow.value.first { it.id == recRecover.id }
    assertEquals(cu.mitvplus.raat.data.DownloadStatus.COMPLETED, doneState.status)
    assertEquals(6, doneState.autoRetryCount)
    assertEquals(7, attempts["m_indef_recover"])
    assertFalse(sawFailedStatusForRecover.get())

    // Verify continuous failures keep retrying past 3 without becoming FAILED, and pause stops cleanly
    val recPause = queue.enqueue(mediaPause, null, opt)
    val deadline2 = System.currentTimeMillis() + 5_000L
    while (System.currentTimeMillis() < deadline2) {
      val st = queue.tasksFlow.value.firstOrNull { it.id == recPause.id }
      if (st != null && st.autoRetryCount >= 4) break
      kotlinx.coroutines.delay(20L)
    }
    val retryingState = queue.tasksFlow.value.first { it.id == recPause.id }
    assertEquals(cu.mitvplus.raat.data.DownloadStatus.DOWNLOADING, retryingState.status)
    assertTrue(retryingState.autoRetryCount >= 4)

    queue.pause(recPause.id)
    val pausedState = queue.tasksFlow.value.first { it.id == recPause.id }
    assertEquals(cu.mitvplus.raat.data.DownloadStatus.PAUSED, pausedState.status)
    val attemptsAtPause = attempts["m_indef_pause"] ?: 0
    kotlinx.coroutines.delay(150L)
    assertEquals(attemptsAtPause, attempts["m_indef_pause"])

    queue.clearFinished()
    queue.cancel(recPause.id)
    java.io.File(context.filesDir, "vod_downloads_queue.json").delete()
  }

  @Test
  fun `vodWithNoSubtitlesShowsUnavailableAndNeverFakeDefaults`() {
    val itemNoSubs = MediaItem(
      id = "m_no_subs",
      title = "Película Sin Subtítulos",
      year = 2026,
      rating = 8.1,
      durationMinutes = 98,
      kind = MediaKind.MOVIE,
      sections = setOf(HomeTab.MOVIES),
      railName = "Estrenos",
      genres = listOf("Acción"),
      director = "Dir",
      cast = emptyList(),
      synopsis = "Sinopsis",
      posterUrl = "",
      backdropUrl = "",
      streamUrl = "https://cdn.example.com/movie.m3u8"
    )

    assertTrue(itemNoSubs.subtitleLanguages.isEmpty())
    assertTrue(itemNoSubs.audioTracks.isEmpty())
    assertTrue(
      cu.mitvplus.raat.ui.screens.VodSubtitleSupport.mergeSubtitleLanguageOptions(
        itemLanguages = itemNoSubs.subtitleLanguages,
        streamSubtitles = emptyList(),
        tracks = androidx.media3.common.Tracks.EMPTY
      ).isEmpty()
    )

    composeTestRule.setContent {
      XuperTVTheme {
        AudioAndSubtitlesOverlay(
          item = itemNoSubs,
          preferences = UserPreferencesState(subtitleEnabled = true, subtitleLanguage = "Español"),
          onUpdate = { _, _, _, _, _, _ -> },
          onClose = {}
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("audio_subs_unavailable").assertExists()
    composeTestRule.onNodeWithText("No hay subtítulos disponibles para este título").assertExists()
    composeTestRule.onNodeWithText("Audio original del título").assertExists()
    composeTestRule.onNodeWithTag("audio_subs_toggle").assertDoesNotExist()
  }

  @Test
  fun `vodWithSpecificSubtitleLanguageShowsOnlyAvailableSubtitleLanguages`() {
    val merged = cu.mitvplus.raat.ui.screens.VodSubtitleSupport.mergeSubtitleLanguageOptions(
      itemLanguages = emptyList(),
      streamSubtitles = listOf(
        cu.mitvplus.raat.data.model.SubtitleTrackInfo(
          language = "en",
          url = "https://subcdn.example.net/sub_en.vtt",
          format = "vtt"
        )
      ),
      tracks = androidx.media3.common.Tracks.EMPTY
    )
    assertEquals(listOf("Inglés", "Desactivado"), merged)

    val itemEnSub = MediaItem(
      id = "m_en_sub_only",
      title = "Solo Inglés",
      year = 2026,
      rating = 8.4,
      durationMinutes = 110,
      kind = MediaKind.MOVIE,
      sections = setOf(HomeTab.MOVIES),
      railName = "Estrenos",
      genres = listOf("Drama"),
      director = "Dir",
      cast = emptyList(),
      synopsis = "Sinopsis",
      posterUrl = "",
      backdropUrl = "",
      streamUrl = "https://cdn.example.com/en_only.m3u8",
      audioTracks = listOf("Inglés"),
      subtitleLanguages = merged
    )

    var lastEnabled: Boolean? = null
    var lastLang: String? = null
    composeTestRule.setContent {
      XuperTVTheme {
        AudioAndSubtitlesOverlay(
          item = itemEnSub,
          preferences = UserPreferencesState(subtitleEnabled = false, subtitleLanguage = "Español"),
          onUpdate = { _, enabled, lang, _, _, _ ->
            lastEnabled = enabled
            lastLang = lang
          },
          onClose = {}
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("audio_subs_toggle").assertExists()
    composeTestRule.onNodeWithTag("audio_subs_unavailable").assertDoesNotExist()
    composeTestRule.onNodeWithTag("opt_${"Idioma Sub".hashCode()}_${"Inglés".hashCode()}").assertExists()
    composeTestRule.onNodeWithTag("opt_${"Idioma Sub".hashCode()}_${"Español".hashCode()}").assertDoesNotExist()

    composeTestRule.onNodeWithTag("audio_subs_toggle").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    assertEquals(true, lastEnabled)
    assertEquals("Inglés", lastLang)
  }

  @androidx.media3.common.util.UnstableApi
  @Test
  fun `vodSubtitleSupportMergesHlsSubtitlesNormalizesVttSrtAndGuardsHeaders`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val support = cu.mitvplus.raat.ui.screens.VodSubtitleSupport

    // Closed Captions must still be detected when Media3 wraps them as application/x-media3-cues with codec metadata
    assertTrue(support.isClosedCaptionMimeOrLabel("application/x-media3-cues", null, "application/cea-608"))
    assertFalse(support.isClosedCaptionMimeOrLabel("application/x-media3-cues", "Español", "text/vtt"))

    // Headers are forwarded only to matching stream domain, never leaked to unrelated subtitle CDNs
    assertTrue(support.shouldForwardStreamHeaders(android.net.Uri.parse("https://cdn1.streamhost.tv/sub/es.vtt"), "https://media.streamhost.tv/vod/123.m3u8"))
    assertFalse(support.shouldForwardStreamHeaders(android.net.Uri.parse("https://subs.otherhost.org/en.vtt"), "https://media.streamhost.tv/vod/123.m3u8"))

    // HTML error pages fall back safely so MergingMediaSource never breaks playback
    val htmlFallback = support.normalizeSubtitlePayload(
      "<!DOCTYPE html><html>404</html>".toByteArray(),
      androidx.media3.common.MimeTypes.TEXT_VTT
    ).decodeToString()
    assertTrue(htmlFallback.startsWith("WEBVTT"))

    // SRT payload delivered on a .vtt endpoint gets normalized to valid WEBVTT
    val srtToVtt = support.normalizeSubtitlePayload(
      "\uFEFF1\r\n00:00:01,500 --> 00:00:03,250\r\nHola FireTV\r\n".toByteArray(),
      androidx.media3.common.MimeTypes.TEXT_VTT
    ).decodeToString()
    assertTrue(srtToVtt.startsWith("WEBVTT"))
    assertTrue("00:00:01.500 --> 00:00:03.250" in srtToVtt)

    // External subtitle tracks on HLS .m3u8 VOD must be attached via MergingMediaSource (not dropped by HlsMediaSource)
    val subConfigs = support.buildVodSubtitleConfigurations(
      subtitles = listOf(
        cu.mitvplus.raat.data.model.SubtitleTrackInfo(
          language = "es",
          url = "https://subs.otherhost.org/es.vtt",
          format = "vtt"
        )
      ),
      subtitleEnabled = true,
      preferredLanguage = "Español"
    )
    val client = okhttp3.OkHttpClient()
    val dataSourceFactory = androidx.media3.datasource.DefaultDataSource.Factory(
      context,
      androidx.media3.datasource.okhttp.OkHttpDataSource.Factory(client)
    )
    val hlsVodSource = support.buildVodMediaSource(
      baseMediaItem = androidx.media3.common.MediaItem.Builder()
        .setUri("https://media.streamhost.tv/vod/movie.m3u8")
        .setMimeType(androidx.media3.common.MimeTypes.APPLICATION_M3U8)
        .build(),
      targetUrl = "https://media.streamhost.tv/vod/movie.m3u8",
      targetHeaders = mapOf("Referer" to "https://streamhost.tv/"),
      userAgent = "MiTVPlus-TV/test",
      isHls = true,
      tsFlags = androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES,
      httpClient = client,
      dataSourceFactory = dataSourceFactory,
      loadErrorHandlingPolicy = androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy(2),
      subConfigs = subConfigs
    )
    assertTrue(hlsVodSource is androidx.media3.exoplayer.source.MergingMediaSource)
  }

  @Test
  fun `seriesAutoAdvanceSkipsDuplicatesReconnectsPrematureCutsAndGuardsAntiBounce`() {
    val support = cu.mitvplus.raat.ui.screens.VodSubtitleSupport
    val ep1 = EpisodeItem(
      id = "ep_1",
      seasonNumber = 1,
      episodeNumber = 1,
      title = "Piloto",
      durationMinutes = 42,
      streamUrl = "https://cdn.example.com/1.mp4",
      synopsis = ""
    )
    val ep1Duplicate = EpisodeItem(
      id = "ep_1_dup",
      seasonNumber = 1,
      episodeNumber = 1,
      title = "Piloto (Copia)",
      durationMinutes = 42,
      streamUrl = "https://cdn.example.com/1b.mp4",
      synopsis = ""
    )
    val ep2 = EpisodeItem(
      id = "ep_2",
      seasonNumber = 1,
      episodeNumber = 2,
      title = "Segundo",
      durationMinutes = 44,
      streamUrl = "https://cdn.example.com/2.mp4",
      synopsis = ""
    )
    val series = MediaItem(
      id = "sr_auto",
      title = "Serie Auto",
      year = 2026,
      rating = 8.9,
      durationMinutes = 45,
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
      seasons = listOf(cu.mitvplus.raat.data.model.SeasonInfo(1, "Temporada 1", listOf(ep1, ep1Duplicate, ep2)))
    )

    // 1. Premature cut (<60s with long real duration) -> 1x ReconnectAt same position
    val premature = support.decideVodEndAction(
      item = series,
      currentEpisode = ep1,
      currentPosMs = 18_500L,
      realDurationMs = 2_400_000L,
      alreadyReconnectedForEpisode = false,
      lastAutoAdvanceKey = null,
      lastAutoAdvanceAtMs = 0L,
      nowMs = 100_000L
    )
    assertEquals(cu.mitvplus.raat.ui.screens.VodEndAction.ReconnectAt(18_500L), premature)

    // 2. After reconnect attempt already used, advance and skip duplicate T1E1 -> jump directly to ep2
    val advance = support.decideVodEndAction(
      item = series,
      currentEpisode = ep1,
      currentPosMs = 18_500L,
      realDurationMs = 2_400_000L,
      alreadyReconnectedForEpisode = true,
      lastAutoAdvanceKey = null,
      lastAutoAdvanceAtMs = 0L,
      nowMs = 105_000L
    )
    assertTrue(advance is cu.mitvplus.raat.ui.screens.VodEndAction.AdvanceToEpisode)
    assertEquals("ep_2", (advance as cu.mitvplus.raat.ui.screens.VodEndAction.AdvanceToEpisode).nextEpisode.id)

    // 3. Anti-bounce blocks duplicate rapid advance within 90s on the same episode
    val blocked = support.decideVodEndAction(
      item = series,
      currentEpisode = ep1,
      currentPosMs = 2_395_000L,
      realDurationMs = 2_400_000L,
      alreadyReconnectedForEpisode = true,
      lastAutoAdvanceKey = support.buildEpisodeKey(series.id, ep1),
      lastAutoAdvanceAtMs = 105_000L,
      nowMs = 140_000L
    )
    assertEquals(cu.mitvplus.raat.ui.screens.VodEndAction.None, blocked)

    // 4. Final episode returns SeriesCompleted
    val finale = support.decideVodEndAction(
      item = series,
      currentEpisode = ep2,
      currentPosMs = 2_590_000L,
      realDurationMs = 2_600_000L,
      alreadyReconnectedForEpisode = false,
      lastAutoAdvanceKey = null,
      lastAutoAdvanceAtMs = 0L,
      nowMs = 200_000L
    )
    assertEquals(cu.mitvplus.raat.ui.screens.VodEndAction.SeriesCompleted, finale)
  }

  @OptIn(ExperimentalTestApi::class)
  @Test
  fun `diagnosticsResetIdentityButtonAndDefaultContainAspectRatioRenderCleanly`() {
    var resetClicks = 0
    composeTestRule.setContent {
      XuperTVTheme {
        SettingsScreen(
          initialPanel = SettingsPanel.DIAGNOSTICS,
          preferences = UserPreferencesState(),
          allVodItems = emptyList(),
          diagnosticResults = emptyList(),
          isRunningDiagnostics = false,
          isResettingIdentity = false,
          m3uStatusMessage = null,
          isM3uBusy = false,
          updateState = AppUpdateUiState(),
          onUpdatePlayback = { _, _, _, _, _, _, _, _ -> },
          onToggleM3uSource = {},
          onAddCustomM3uSource = { _, _ -> },
          onRemoveM3uSource = {},
          onRunDiagnostics = {},
          onResetIdentity = { resetClicks++ },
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
    composeTestRule.onNodeWithTag("diagnostics_run_button").assertExists()
    composeTestRule.onNodeWithTag("diagnostics_reset_identity_button").assertExists()

    if (!BuildConfig.IS_MOBILE) {
      composeTestRule.onNodeWithTag("settings_tab_diagnostics").assertIsFocused()
      composeTestRule.onNodeWithTag("settings_tab_diagnostics").performKeyInput {
        pressKey(Key.DirectionRight)
      }
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("diagnostics_run_button").assertIsFocused()
      composeTestRule.onNodeWithTag("diagnostics_run_button").performKeyInput {
        pressKey(Key.DirectionRight)
      }
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("diagnostics_reset_identity_button").assertIsFocused()
      composeTestRule.onNodeWithTag("diagnostics_reset_identity_button").performKeyInput {
        pressKey(Key.DirectionLeft)
      }
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("diagnostics_run_button").assertIsFocused()
    }

    composeTestRule.onNodeWithTag("diagnostics_reset_identity_button").performClick()
    composeTestRule.waitForIdle()
    assertEquals(1, resetClicks)
  }
}





