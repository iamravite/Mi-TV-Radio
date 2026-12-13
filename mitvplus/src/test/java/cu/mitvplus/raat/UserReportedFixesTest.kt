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
import cu.mitvplus.raat.data.model.CatalogLoadState
import cu.mitvplus.raat.data.model.FavoriteSortOrder
import cu.mitvplus.raat.data.model.HomeTab
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.MediaKind
import cu.mitvplus.raat.data.model.PlaybackMode
import cu.mitvplus.raat.data.model.ResolvedStream
import cu.mitvplus.raat.data.model.UserPreferencesState
import cu.mitvplus.raat.ui.AppScreen
import cu.mitvplus.raat.ui.PlayerTarget
import cu.mitvplus.raat.ui.XuperViewModel
import cu.mitvplus.raat.ui.screens.Media3PlayerHost
import cu.mitvplus.raat.ui.screens.VodDetailScreen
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
    fun `findRelatedMedia for Bros returns LGBTQ titles like Smiley instead of random Featured action`() {
        val bros = makeMedia(
            id = "mv_bros",
            title = "Bros",
            kind = MediaKind.MOVIE,
            genres = listOf("Comedia", "Romance"),
            synopsis = "Dos hombres gays con fobia al compromiso intentan una relación en Nueva York.",
            railName = "Destacados"
        )
        val smiley = makeMedia(
            id = "sr_smiley",
            title = "Smiley",
            kind = MediaKind.SERIES,
            genres = listOf("Comedia", "Romance"),
            synopsis = "Álex y Bruno viven una historia de amor queer en Barcelona.",
            railName = "Series"
        )
        val callMe = makeMedia(
            id = "mv_cmbyn",
            title = "Call Me by Your Name",
            kind = MediaKind.MOVIE,
            genres = listOf("Drama", "Romance"),
            synopsis = "Romance gay en el verano italiano.",
            railName = "Drama"
        )
        val randomAction = makeMedia(
            id = "mv_random_action",
            title = "Misión Explosiva 9",
            kind = MediaKind.MOVIE,
            genres = listOf("Acción", "Ciencia Ficción"),
            synopsis = "Un comando lucha contra robots en el espacio.",
            railName = "Destacados",
            rating = 9.4
        )
        val randomHorror = makeMedia(
            id = "mv_random_horror",
            title = "La Casa Maldita",
            kind = MediaKind.MOVIE,
            genres = listOf("Terror"),
            synopsis = "Fantasmas en una mansión abandonada.",
            railName = "Destacados",
            rating = 9.1
        )

        val related = M3uAndCatalogParser.findRelatedMedia(
            target = bros,
            pool = listOf(bros, randomAction, randomHorror, smiley, callMe),
            limit = 4
        )

        val relatedIds = related.map { it.id }
        assertFalse("Target item itself must not appear", "mv_bros" in relatedIds)
        assertTrue("Smiley should be among top LGBTQ related items", "sr_smiley" in relatedIds.take(2))
        assertTrue("Call Me by Your Name should be among top LGBTQ related items", "mv_cmbyn" in relatedIds.take(2))
        assertTrue(
            "LGBTQ items must rank strictly ahead of unrelated Destacados titles",
            relatedIds.indexOf("sr_smiley") < relatedIds.indexOf("mv_random_action").let { if (it == -1) Int.MAX_VALUE else it }
        )
    }

    @Test
    fun `findRelatedMedia across 3000 items runs fast using cached semantic profiles`() {
        val target = makeMedia(
            id = "mv_target",
            title = "Bros",
            genres = listOf("Comedia", "Romance"),
            synopsis = "Historia romántica gay en Nueva York."
        )
        val match = makeMedia(
            id = "sr_match",
            title = "Smiley",
            kind = MediaKind.SERIES,
            genres = listOf("Comedia", "Romance"),
            synopsis = "Comedia romántica queer."
        )
        val largePool = List(3000) { idx ->
            makeMedia(
                id = "mv_bulk_$idx",
                title = "Película Genérica $idx",
                genres = listOf("Acción", "Suspenso"),
                synopsis = "Un agente enfrenta una misión secreta número $idx en la ciudad."
            )
        } + target + match

        val startMs = System.currentTimeMillis()
        val firstRun = M3uAndCatalogParser.findRelatedMedia(target, largePool, limit = 10)
        val secondRun = M3uAndCatalogParser.findRelatedMedia(target, largePool, limit = 10)
        val elapsedMs = System.currentTimeMillis() - startMs

        assertEquals("sr_match", firstRun.first().id)
        assertEquals(firstRun.map { it.id }, secondRun.map { it.id })
        assertTrue("Expected fast execution even for 3000 items, took ${elapsedMs}ms", elapsedMs < 5_000L)
    }

    @Test
    fun `findRelatedMedia returns varied suggestions across untagged titles instead of identical top list`() {
        val pool = (1..40).map { idx ->
            makeMedia(
                id = "mv_untagged_$idx",
                title = "Película $idx",
                genres = listOf("Cine"),
                rating = 7.0 + (idx % 3) * 0.5
            )
        }
        val targetA = makeMedia("mv_alpha", "Título Alfa", genres = listOf("Cine"))
        val targetB = makeMedia("mv_beta_different", "Título Beta", genres = listOf("Cine"))

        val relA = M3uAndCatalogParser.findRelatedMedia(targetA, pool + targetA + targetB, limit = 10)
        val relB = M3uAndCatalogParser.findRelatedMedia(targetB, pool + targetA + targetB, limit = 10)

        assertEquals(10, relA.size)
        assertEquals(10, relB.size)
        assertFalse("Expected varied ordering between unrelated targets", relA.map { it.id } == relB.map { it.id })
    }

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
    fun `welcome screen exits automatically after bounded timeout even if catalogState stays Loading`() {
        var continuedCount = 0
        composeTestRule.setContent {
            XuperTVTheme {
                WelcomeScreen(
                    catalogState = CatalogLoadState.Loading,
                    onContinue = { continuedCount++ }
                )
            }
        }
        composeTestRule.mainClock.advanceTimeBy(6_500L)
        composeTestRule.waitForIdle()
        assertEquals(1, continuedCount)
    }

    @Test
    fun `warmRelatedIndex precomputes catalog entries so subsequent related lookup is immediate`() {
        val pool = List(2500) { idx ->
            makeMedia(
                id = "mv_warm_$idx",
                title = "Película $idx",
                genres = if (idx % 5 == 0) listOf("Comedia", "Romance") else listOf("Acción"),
                synopsis = "Sinopsis de prueba $idx"
            )
        }
        val target = makeMedia("mv_warm_target", "Título Prueba", genres = listOf("Comedia", "Romance"))
        M3uAndCatalogParser.warmRelatedIndex(pool + target)
        val startNs = System.nanoTime()
        val related = M3uAndCatalogParser.findRelatedMedia(target, pool + target, limit = 10)
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
        assertEquals(10, related.size)
        assertTrue("Expected fast pre-warmed lookup (<150ms), took ${elapsedMs}ms", elapsedMs < 150L)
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
                    effectivePlaybackMode = PlaybackMode.NORMAL,
                    isCompactScale = BuildConfig.IS_MOBILE,
                    onBack = {},
                    onPlay = { _, _ -> },
                    onTogglePlaybackMode = {},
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
}
