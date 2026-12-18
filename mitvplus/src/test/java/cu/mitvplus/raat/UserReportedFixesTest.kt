package cu.mitvplus.raat

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import cu.mitvplus.raat.data.DownloadStatus
import cu.mitvplus.raat.data.M3uAndCatalogParser
import cu.mitvplus.raat.data.VodDownloadCompleted
import cu.mitvplus.raat.data.VodDownloadManager
import cu.mitvplus.raat.data.VodDownloadOption
import cu.mitvplus.raat.data.VodDownloadProgress
import cu.mitvplus.raat.data.VodDownloadQueueManager
import cu.mitvplus.raat.data.WatchHistoryHelper
import cu.mitvplus.raat.data.model.CatalogLoadState
import cu.mitvplus.raat.data.model.EpisodeItem
import cu.mitvplus.raat.data.model.FavoriteSortOrder
import cu.mitvplus.raat.data.model.HomeTab
import cu.mitvplus.raat.data.model.LiveChannel
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.MediaKind
import cu.mitvplus.raat.data.model.ResolvedStream
import cu.mitvplus.raat.data.model.SeasonInfo
import cu.mitvplus.raat.data.model.UserPreferencesState
import cu.mitvplus.raat.data.model.WatchHistoryEntry
import cu.mitvplus.raat.ui.AppScreen
import cu.mitvplus.raat.ui.PlayerTarget
import cu.mitvplus.raat.ui.XuperViewModel
import cu.mitvplus.raat.ui.screens.Media3PlayerHost
import cu.mitvplus.raat.ui.screens.VodDetailScreen
import cu.mitvplus.raat.ui.screens.VodEndAction
import cu.mitvplus.raat.ui.screens.VodSubtitleSupport
import cu.mitvplus.raat.ui.screens.WelcomeScreen
import cu.mitvplus.raat.ui.theme.XuperTVTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UserReportedFixesTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun makeMedia(
        id: String,
        title: String,
        kind: MediaKind = MediaKind.MOVIE,
        genres: List<String> = emptyList(),
        synopsis: String = "",
        railName: String = "Destacados",
        director: String = "",
        cast: List<String> = emptyList(),
        year: Int = 2023,
        rating: Double = 7.5
    ): MediaItem = MediaItem(
        id = id,
        title = title,
        year = year,
        rating = rating,
        durationMinutes = 100,
        kind = kind,
        sections = setOf(
            HomeTab.FEATURED,
            if (kind == MediaKind.SERIES) HomeTab.SERIES else HomeTab.MOVIES
        ),
        railName = railName,
        genres = genres,
        director = director,
        cast = cast,
        synopsis = synopsis,
        posterUrl = "",
        backdropUrl = "",
        streamUrl = "https://example.com/$id.mp4"
    )

    @Test
    fun `welcome screen uses unified circular orb loader`() {
        composeTestRule.setContent {
            XuperTVTheme {
                WelcomeScreen(
                    catalogState = CatalogLoadState.Loading,
                    onContinue = {}
                )
            }
        }
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.onNodeWithTag("welcome_progress_bar").assertExists()
    }

    @Test
    fun `navigating back from Search clears query and results while returning from Detail keeps Search intact`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = XuperViewModel(app)
        try {
            vm.finishWelcome()
            vm.navigateTo(AppScreen.Search)
            assertEquals(AppScreen.Search, vm.uiState.value.currentScreen)

            vm.updateSearchQuery("Smiley")
            vm.submitSearchQuery("Smiley")
            assertEquals("Smiley", vm.uiState.value.searchQuery)
            assertEquals("Smiley", vm.uiState.value.submittedSearchQuery)

            val movie = makeMedia("mv_1", "Smiley")
            vm.cacheVodItem(movie)
            vm.navigateTo(AppScreen.Detail(movie.id))
            assertTrue(vm.uiState.value.currentScreen is AppScreen.Detail)

            // Back from Detail back into Search preserves search state
            assertTrue(vm.navigateBack())
            assertEquals(AppScreen.Search, vm.uiState.value.currentScreen)
            assertEquals("Smiley", vm.uiState.value.searchQuery)

            // Exiting Search clears term and increments reset nonce
            val nonceBefore = vm.uiState.value.searchResultsResetNonce
            assertTrue(vm.navigateBack())
            assertEquals(AppScreen.Home, vm.uiState.value.currentScreen)
            assertEquals("", vm.uiState.value.searchQuery)
            assertEquals("", vm.uiState.value.submittedSearchQuery)
            assertTrue(vm.uiState.value.remoteSearchResults.isEmpty())
            assertEquals(nonceBefore + 1, vm.uiState.value.searchResultsResetNonce)
        } finally {
            vm.prepareForFullExit()
        }
    }

    @Test
    fun `prepareForFullExit clears activePlayback so next launch does not resume playback`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = XuperViewModel(app)
        val movie = makeMedia("mv_exit", "Película Activa")
        vm.openVodPlayback(movie)
        assertTrue(vm.uiState.value.activePlayback != null)

        vm.prepareForFullExit()
        assertNull(vm.uiState.value.activePlayback)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `vod detail switching to related title updates cleanly without crashing`() {
        val first = makeMedia("mv_first", "Bros", genres = listOf("Romance", "Comedia"))
        val second = makeMedia("sr_second", "Smiley", kind = MediaKind.SERIES, genres = listOf("Romance", "Comedia"))

        composeTestRule.setContent {
            XuperTVTheme {
                var currentItem by remember { mutableStateOf(first) }
                VodDetailScreen(
                    item = currentItem,
                    relatedItems = if (currentItem.id == first.id) listOf(second) else listOf(first),
                    preferences = UserPreferencesState(),
                    isCompactScale = BuildConfig.IS_MOBILE,
                    onBack = {},
                    onPlay = { _, _ -> },
                    onUpdateAudioAndSubtitles = { _, _, _, _, _, _ -> },
                    onSelectRelated = { currentItem = it }
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("detail_lazy_column")
            .performScrollToNode(hasTestTag("detail_related_sr_second"))
        composeTestRule.onNodeWithTag("detail_related_sr_second").assertExists().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("detail_lazy_column")
            .performScrollToNode(hasTestTag("detail_related_mv_first"))
        composeTestRule.onNodeWithTag("detail_related_mv_first").assertExists()
    }

    @Test
    fun `mobile vod player displays minus 15s and plus 15s seek buttons`() {
        if (!BuildConfig.IS_MOBILE) return
        val movie = makeMedia("mv_mobile_seek", "Película Móvil")
        composeTestRule.setContent {
            XuperTVTheme {
                Media3PlayerHost(
                    externalTarget = PlayerTarget.Vod(item = movie, startPositionMs = 30_000L),
                    isCompactScale = true,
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
        composeTestRule.onNodeWithTag("vod_mobile_rewind_button").assertExists().performClick()
        composeTestRule.onNodeWithTag("vod_mobile_forward_button").assertExists().performClick()
    }

    @Test
    fun `downloadDirectStaged preserves sequential checkpoint if server ignores Range on resume`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val taskId = "seq_preserve_checkpoint_test"
        VodDownloadManager.clearTaskStaging(context, taskId)
        val stagingDir = VodDownloadManager.stagingDirForTask(context, taskId).apply { mkdirs() }

        val payload = ByteArray(1024) { idx -> ((idx * 19 + 3) and 0xFF).toByte() }
        val seqPart = File(stagingDir, "seq.part")
        seqPart.writeBytes(payload.sliceArray(0 until 512))

        // First client: server refuses Range and returns 200 OK instead of 206 -> must preserve 512 bytes in seq.part
        val nonResumingClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val range = req.header("Range").orEmpty()
                if (range == "bytes=0-0") {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Length", payload.size.toString())
                        .body(object : ResponseBody() {
                            override fun contentType() = null
                            override fun contentLength() = payload.size.toLong()
                            override fun source(): BufferedSource = Buffer().write(byteArrayOf(payload[0]))
                        })
                        .build()
                } else {
                    // Simulate server ignoring Range: bytes=512- with full 200 OK
                    val stream = payload.sliceArray(0 until 128)
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Length", payload.size.toString())
                        .body(object : ResponseBody() {
                            override fun contentType() = null
                            override fun contentLength() = payload.size.toLong()
                            override fun source(): BufferedSource = Buffer().write(stream)
                        })
                        .build()
                }
            }
            .build()

        val identity = VodDownloadManager.generateUniqueIdentity()
        try {
            val failedAttempt = runCatching {
                VodDownloadManager.downloadDirectStaged(
                    stagingDir = stagingDir,
                    client = nonResumingClient,
                    url = "https://cdn.example.com/seq_preserve.mp4",
                    headers = emptyMap(),
                    identity = identity,
                    taskTag = taskId,
                    isCancelled = { false },
                    onProgress = {}
                )
            }
            assertTrue("Expected retryable error when server ignores Range", failedAttempt.isFailure)
            assertEquals("seq.part must NOT be truncated to 0!", 512L, seqPart.length())

            // Next attempt: server honors 206 Partial Content from byte 512 onward
            val resumingClient = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val req = chain.request()
                    val range = req.header("Range").orEmpty()
                    if (range == "bytes=0-0") {
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .header("Content-Length", payload.size.toString())
                            .body(object : ResponseBody() {
                                override fun contentType() = null
                                override fun contentLength() = payload.size.toLong()
                                override fun source(): BufferedSource = Buffer().write(byteArrayOf(payload[0]))
                            })
                            .build()
                    } else {
                        assertEquals("bytes=512-", range)
                        val tail = payload.sliceArray(512 until payload.size)
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(206)
                            .message("Partial Content")
                            .header("Content-Range", "bytes 512-${payload.size - 1}/${payload.size}")
                            .body(ResponseBody.create(null, tail))
                            .build()
                    }
                }
                .build()

            val files = VodDownloadManager.downloadDirectStaged(
                stagingDir = stagingDir,
                client = resumingClient,
                url = "https://cdn.example.com/seq_preserve.mp4",
                headers = emptyMap(),
                identity = identity,
                taskTag = taskId,
                isCancelled = { false },
                onProgress = {}
            )
            assertEquals(1, files.size)
            assertArrayEquals(payload, files[0].readBytes())
        } finally {
            VodDownloadManager.clearTaskStaging(context, taskId)
        }
    }

    @Test
    fun `queue manager retains monotonic progress across retries and url refreshes`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = VodDownloadQueueManager(context).apply {
            maxAutoRetries = 1
            maxScheduledAutoRetries = 0
            retryBackoffMs = 40L
        }
        val item = makeMedia("mv_retry_floor", "Película Reintento")
        val option = VodDownloadOption("720p HD", 720, "https://cdn.example.com/old.mp4")

        var attempts = 0
        val observedFractions = mutableListOf<Float>()
        manager.urlRefresher = { _ ->
            VodDownloadOption("720p HD", 720, "https://cdn.example.com/refreshed.mp4")
        }
        manager.downloadRunner = { task, _, _, onProgress ->
            attempts++
            if (attempts == 1) {
                onProgress(VodDownloadProgress(downloadedBytes = 600L, totalBytes = 1000L, fraction = 0.60f))
                Result.failure(IllegalStateException("Enlace expirado o rechazado (403)"))
            } else {
                assertEquals("https://cdn.example.com/refreshed.mp4", task.streamUrl)
                // Emit a smaller transient reading before finishing; monotonic floor must hold >= 0.60f
                onProgress(VodDownloadProgress(downloadedBytes = 100L, totalBytes = 1000L, fraction = 0.10f))
                observedFractions += manager.tasksFlow.value.first { it.id == task.id }.progressFraction
                Result.success(
                    VodDownloadCompleted(
                        relativePath = "Movies/Mi TV +/Película Reintento.mp4",
                        localUri = "content://downloads/test.mp4"
                    )
                )
            }
        }

        val taskId = manager.enqueue(item = item, episode = null, option = option).id
        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            val status = manager.tasksFlow.value.firstOrNull { it.id == taskId }?.status
            if (status == DownloadStatus.COMPLETED || status == DownloadStatus.FAILED) break
            delay(30L)
        }

        val finalTask = manager.tasksFlow.value.first { it.id == taskId }
        assertEquals(DownloadStatus.COMPLETED, finalTask.status)
        assertTrue("Progress floor must never drop back to 0%", (observedFractions.firstOrNull() ?: 0f) >= 0.60f)
        manager.remove(taskId)
    }

    @Test
    fun `watchHistoryHelper prioritizes episode id over repeated number and discards near end positions`() {
        val epA = EpisodeItem(
            id = "ep_real_a",
            seasonNumber = 1,
            episodeNumber = 1,
            title = "Capítulo A",
            durationMinutes = 45,
            streamUrl = "https://cdn.example.com/a.mp4",
            synopsis = ""
        )
        val epBWithRepeatedNumber = EpisodeItem(
            id = "ep_real_b",
            seasonNumber = 1,
            episodeNumber = 1,
            title = "Capítulo B",
            durationMinutes = 45,
            streamUrl = "https://cdn.example.com/b.mp4",
            synopsis = ""
        )
        val history = WatchHistoryEntry(
            mediaId = "ser_repeat",
            episodeId = "ep_real_a",
            positionMs = 900_000L,
            durationMs = 2_700_000L,
            updatedAtMs = 1_000L,
            seasonNumber = 1,
            episodeNumber = 1
        )
        assertEquals(900_000L, WatchHistoryHelper.resolveResumePositionMs(history, epA))
        assertEquals(0L, WatchHistoryHelper.resolveResumePositionMs(history, epBWithRepeatedNumber))
        assertEquals(0L, WatchHistoryHelper.resolveResumePositionMs(history, null))

        val nearEndHistory = history.copy(positionMs = 2_685_000L, durationMs = 2_700_000L)
        assertEquals(0L, WatchHistoryHelper.resolveResumePositionMs(nearEndHistory, epA))
    }

    @androidx.media3.common.util.UnstableApi
    @Test
    fun `vodSubtitleSupport advances by id when numbers repeat and enforces global brake and unplayed guards`() {
        val ep1 = EpisodeItem("id_101", 1, 1, "Cap 1", 40, "https://cdn.example.com/1.mp4", "")
        val ep2RepeatedNum = EpisodeItem("id_102", 1, 1, "Cap 2", 42, "https://cdn.example.com/2.mp4", "")
        val ep3 = EpisodeItem("id_103", 1, 3, "Cap 3", 45, "https://cdn.example.com/3.mp4", "")
        val series = makeMedia("ser_chain", "Serie Cadena").copy(
            kind = MediaKind.SERIES,
            durationMinutes = 420,
            seasons = listOf(SeasonInfo(1, "T1", listOf(ep1, ep2RepeatedNum, ep3)))
        )

        val next = VodSubtitleSupport.findNextDistinctEpisode(series, ep1)
        assertEquals("id_102", next?.id)

        // 0s / unplayed stream must never trigger auto-advance
        val unplayed = VodSubtitleSupport.decideVodEndAction(
            item = series,
            currentEpisode = ep1,
            currentPosMs = 2_000L,
            realDurationMs = 0L,
            alreadyReconnectedForEpisode = true,
            lastAutoAdvanceKey = null,
            lastAutoAdvanceAtMs = 0L,
            nowMs = 100_000L,
            episodeLoadedElapsedMs = 5_000L
        )
        assertEquals(VodEndAction.None, unplayed)

        // Barely-loaded chapter ending early without real duration evidence must stay stopped
        val quickCut = VodSubtitleSupport.decideVodEndAction(
            item = series,
            currentEpisode = ep1.copy(durationMinutes = 0),
            currentPosMs = 65_000L,
            realDurationMs = 0L,
            alreadyReconnectedForEpisode = true,
            lastAutoAdvanceKey = null,
            lastAutoAdvanceAtMs = 0L,
            nowMs = 100_000L,
            episodeLoadedElapsedMs = 10_000L
        )
        assertEquals(VodEndAction.None, quickCut)

        // Global 45s cooldown blocks chaining from ep2 -> ep3 right after ep1 -> ep2
        val chainedBrake = VodSubtitleSupport.decideVodEndAction(
            item = series,
            currentEpisode = ep2RepeatedNum,
            currentPosMs = 2_510_000L,
            realDurationMs = 2_520_000L,
            alreadyReconnectedForEpisode = false,
            lastAutoAdvanceKey = VodSubtitleSupport.buildEpisodeKey(series.id, ep1),
            lastAutoAdvanceAtMs = 100_000L,
            nowMs = 120_000L,
            episodeLoadedElapsedMs = 90_000L
        )
        assertEquals(VodEndAction.None, chainedBrake)
    }

    @Test
    fun `magisPortalClient normalizes millisecond durations to minutes`() {
        val client = cu.mitvplus.raat.data.portal.MagisPortalClient()
        assertEquals(90, client.parseDurationMinutes("5400000"))
        assertEquals(45, client.parseDurationMinutes("2700"))
        assertEquals(112, client.parseDurationMinutes("112 min"))
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `vod player displays featured backdrop behind initial loading shield`() {
        val vod = makeMedia("mv_backdrop_load", "Película Backdrop").copy(
            backdropUrl = "https://cdn.example.com/featured_backdrop.jpg",
            posterUrl = "https://cdn.example.com/poster.jpg"
        )
        composeTestRule.setContent {
            XuperTVTheme {
                Media3PlayerHost(
                    externalTarget = PlayerTarget.Vod(vod),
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
                        delay(2_000L)
                        Result.success(ResolvedStream(url = "https://example.com/movie.mp4"))
                    },
                    onToggleChannelFavorite = {}
                )
            }
        }

        composeTestRule.waitUntil(timeoutMillis = 2_000L) {
            composeTestRule.onAllNodes(hasTestTag("vod_antifreeze_shield")).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("vod_antifreeze_shield").assertExists()
        composeTestRule.onNodeWithTag("vod_loading_backdrop_image", useUnmergedTree = true).assertExists()
        composeTestRule.onNodeWithTag("vod_artwork_loader").assertExists()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `resumed vod keeps featured backdrop and loader coordinated during seek sync`() {
        val vod = makeMedia("mv_resume_backdrop", "Película Reanudada").copy(
            backdropUrl = "https://cdn.example.com/featured_resume.jpg",
            posterUrl = "https://cdn.example.com/poster_resume.jpg"
        )
        composeTestRule.setContent {
            XuperTVTheme {
                Media3PlayerHost(
                    externalTarget = PlayerTarget.Vod(item = vod, startPositionMs = 420_000L),
                    isCompactScale = BuildConfig.IS_MOBILE,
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
                        delay(2_000L)
                        Result.success(ResolvedStream(url = "https://example.com/resume_movie.mp4"))
                    },
                    onToggleChannelFavorite = {}
                )
            }
        }

        composeTestRule.waitUntil(timeoutMillis = 2_000L) {
            composeTestRule.onAllNodes(hasTestTag("vod_antifreeze_shield")).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("vod_antifreeze_shield").assertExists()
        composeTestRule.onNodeWithTag("vod_loading_backdrop_image", useUnmergedTree = true).assertExists()
        composeTestRule.onNodeWithTag("vod_artwork_loader").assertExists()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `live channel player displays splash backdrop coordinated with channel logo loader`() {
        val channel = LiveChannel(
            id = "ch_splash_test",
            number = 7,
            name = "Canal Cine HD",
            category = "Cine",
            logoUrl = "https://cdn.example.com/channel_logo.png",
            streamUrl = "https://example.com/live.m3u8"
        )
        composeTestRule.setContent {
            XuperTVTheme {
                Media3PlayerHost(
                    externalTarget = PlayerTarget.Live(channel),
                    isCompactScale = BuildConfig.IS_MOBILE,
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
                        delay(2_000L)
                        Result.success(ResolvedStream(url = channel.streamUrl))
                    },
                    onToggleChannelFavorite = {}
                )
            }
        }

        composeTestRule.waitUntil(timeoutMillis = 2_000L) {
            composeTestRule.onAllNodes(hasTestTag("live_antifreeze_shield")).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("live_antifreeze_shield").assertExists()
        composeTestRule.onNodeWithTag("live_loading_backdrop_image", useUnmergedTree = true).assertExists()
        composeTestRule.onNodeWithTag("live_channel_logo_loader").assertExists()
        composeTestRule.onNodeWithTag("live_rebuffer_indicator").assertDoesNotExist()
    }
}

