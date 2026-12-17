package cu.mitvplus.raat

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import cu.mitvplus.raat.data.CatalogDiskCache
import cu.mitvplus.raat.data.M3uAndCatalogParser
import cu.mitvplus.raat.data.NetworkRepository
import cu.mitvplus.raat.data.model.BackupStreamUrl
import cu.mitvplus.raat.data.model.EpisodeItem
import cu.mitvplus.raat.data.model.HomeTab
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.MediaKind
import cu.mitvplus.raat.data.model.ResolvedStream
import cu.mitvplus.raat.data.model.SeasonInfo
import cu.mitvplus.raat.data.model.StreamQualityVariant
import cu.mitvplus.raat.data.portal.MagisPortalClient
import cu.mitvplus.raat.data.portal.VodMediaCache
import cu.mitvplus.raat.ui.screens.VodEndAction
import cu.mitvplus.raat.ui.screens.VodSubtitleSupport
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CatalogIsolationAndSeekResilienceTest {

    @Test
    fun `featured only items stay strictly in featured without leaking into movies or series`() {
        val featuredMovie = MediaItem(
            id = "feat_1",
            title = "Película Portada",
            year = 2026,
            rating = 8.3,
            durationMinutes = 110,
            kind = MediaKind.MOVIE,
            sections = setOf(HomeTab.FEATURED),
            railName = "Películas TOP15 clasificadas",
            genres = listOf("Acción"),
            director = "",
            cast = emptyList(),
            synopsis = "",
            posterUrl = "",
            backdropUrl = "",
            streamUrl = "",
            portalType = "movie",
            isPortal = true
        )
        val featuredSeries = featuredMovie.copy(
            id = "feat_2",
            title = "Serie Portada",
            kind = MediaKind.SERIES,
            railName = "Dramas clasificados TOP15",
            portalType = "teleplay"
        )

        val classifiedMovie = M3uAndCatalogParser.ensureConsistentMediaClassification(featuredMovie)
        val classifiedSeries = M3uAndCatalogParser.ensureConsistentMediaClassification(featuredSeries)

        assertEquals(setOf(HomeTab.FEATURED), classifiedMovie.sections)
        assertEquals(setOf(HomeTab.FEATURED), classifiedSeries.sections)
    }

    @Test
    fun `portal tab fetch scopes featured kids and novelas cleanly and disk cache preserves per tab railNames`() = runBlocking {
        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()
            val buf = Buffer()
            req.body?.writeTo(buf)
            val reqJson = if (buf.size > 0) JSONObject(MagisPortalClient.decryptBlob(buf.readUtf8())) else JSONObject()

            val payload = when {
                url.endsWith("v3/snToken") -> JSONObject().apply {
                    put("snToken", "iso_sn_tok")
                    put("sn", "iso_sn")
                }
                url.endsWith("v8/active") -> JSONObject().apply {
                    put("userId", "iso_uid")
                    put("userToken", "iso_utok")
                }
                url.endsWith("getNextColumns") -> {
                    val colCode = reqJson.optString("columnCode")
                    val recList = JSONArray()
                    when (colCode) {
                        "masnew_featured" -> {
                            recList.put(JSONObject().apply {
                                put("name", "TOP15 Oficial")
                                put("assetList", JSONArray().put(JSONObject().apply {
                                    put("contentId", "shared_top_1")
                                    put("name", "Terror Estreno")
                                    put("programType", "movie")
                                    put("tags", "Terror,Anime")
                                }))
                            })
                        }
                        "masnew_movies" -> {
                            recList.put(JSONObject().apply {
                                put("name", "Estrenos de Cine")
                                put("assetList", JSONArray().put(JSONObject().apply {
                                    put("contentId", "shared_top_1")
                                    put("name", "Terror Estreno")
                                    put("programType", "movie")
                                    put("tags", "Terror,Anime")
                                }))
                            })
                        }
                        "masnew_kids" -> {
                            recList.put(JSONObject().apply {
                                put("name", "Aventura Infantil")
                                put("assetList", JSONArray().put(JSONObject().apply {
                                    put("contentId", "kid_only_1")
                                    put("name", "Mundo Pequeño")
                                    put("programType", "movie")
                                    put("tags", "Infantil")
                                }))
                            })
                        }
                        "masnew_free" -> {
                            recList.put(JSONObject().apply {
                                put("name", "Cine Gratis")
                                put("assetList", JSONArray().put(JSONObject().apply {
                                    put("contentId", "free_adult_movie_1")
                                    put("name", "Crimen Urbano")
                                    put("programType", "movie")
                                    put("tags", "Acción,Crimen")
                                }))
                            })
                            recList.put(JSONObject().apply {
                                put("name", "Free.Kids")
                                put("assetList", JSONArray().put(JSONObject().apply {
                                    put("contentId", "free_kid_only_1")
                                    put("name", "Pequeños Amigos")
                                    put("programType", "movie")
                                    put("tags", "Infantil")
                                }))
                            })
                        }
                        "masnew_series" -> {
                            recList.put(JSONObject().apply {
                                put("name", "Crimen y Suspenso")
                                put("assetList", JSONArray().put(JSONObject().apply {
                                    put("contentId", "crime_series_1")
                                    put("name", "Detective Urbano")
                                    put("programType", "teleplay")
                                    put("tags", "Crimen,Suspenso")
                                }))
                            })
                            recList.put(JSONObject().apply {
                                put("name", "Telenovelas")
                                put("assetList", JSONArray().put(JSONObject().apply {
                                    put("contentId", "novela_1")
                                    put("name", "Amor en Estambul")
                                    put("programType", "teleplay")
                                    put("tags", "Novela,Drama")
                                }))
                            })
                        }
                    }
                    JSONObject().apply {
                        put("totalCount", recList.length())
                        put("recommendList", recList)
                    }
                }
                else -> JSONObject()
            }

            val wrapped = JSONObject().apply {
                put("returnCode", "0")
                put("data", MagisPortalClient.encryptBody(payload.toString()))
            }.toString()
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(wrapped.toResponseBody("application/json".toMediaType()))
                .build()
        }

        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = NetworkRepository(
            context = context,
            client = OkHttpClient.Builder().addInterceptor(interceptor).build()
        )

        val featured = repo.fetchPortalCatalogForTab(HomeTab.FEATURED).getOrThrow()
        assertEquals(listOf("shared_top_1"), featured.map { it.id })
        assertEquals(setOf(HomeTab.FEATURED), featured.first().sections)
        assertEquals("TOP15 Oficial", featured.first().railName)

        val movies = repo.fetchPortalCatalogForTab(HomeTab.MOVIES).getOrThrow()
        assertTrue(movies.any { it.id == "shared_top_1" && it.railName == "Estrenos de Cine" })
        assertTrue(movies.all { HomeTab.MOVIES in it.sections })

        val kids = repo.fetchPortalCatalogForTab(HomeTab.KIDS).getOrThrow()
        assertTrue(kids.any { it.id == "kid_only_1" })
        assertTrue(kids.any { it.id == "free_kid_only_1" })
        assertFalse(kids.any { it.id == "free_adult_movie_1" })

        val novelas = repo.fetchPortalCatalogForTab(HomeTab.NOVELAS).getOrThrow()
        assertEquals(listOf("novela_1"), novelas.map { it.id })
        assertFalse(novelas.any { it.id == "crime_series_1" })

        val tempDir = File(context.cacheDir, "tab_cache_test_${System.nanoTime()}").apply { mkdirs() }
        try {
            CatalogDiskCache.writeVodTabCatalog(tempDir, HomeTab.FEATURED, featured)
            CatalogDiskCache.writeVodTabCatalog(tempDir, HomeTab.MOVIES, movies)
            val restored = CatalogDiskCache.readVodTabCatalogs(tempDir)
            assertEquals("TOP15 Oficial", restored[HomeTab.FEATURED]?.first()?.railName)
            assertEquals("Estrenos de Cine", restored[HomeTab.MOVIES]?.first()?.railName)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `decideVodEndAction reconnects on mid stream large seek drop and respects real completion`() {
        val ep1 = EpisodeItem("ep_1", 1, 1, "Piloto", 50, "", "")
        val ep2 = EpisodeItem("ep_2", 1, 2, "Capítulo 2", 50, "", "")
        val series = MediaItem(
            id = "ser_seek",
            title = "Serie Larga",
            year = 2026,
            rating = 8.4,
            durationMinutes = 90,
            kind = MediaKind.SERIES,
            sections = setOf(HomeTab.SERIES),
            railName = "Series",
            genres = listOf("Drama"),
            director = "",
            cast = emptyList(),
            synopsis = "",
            posterUrl = "",
            backdropUrl = "",
            streamUrl = "",
            seasons = listOf(SeasonInfo(1, "T1", listOf(ep1, ep2)))
        )

        // Mid-stream EOF after a large seek to minute 45 of 90 (2,700s / 5,400s) MUST reconnect, not skip episode
        val midDrop = VodSubtitleSupport.decideVodEndAction(
            item = series,
            currentEpisode = ep1,
            currentPosMs = 2_700_000L,
            realDurationMs = 5_400_000L,
            alreadyReconnectedForEpisode = false,
            lastAutoAdvanceKey = null,
            lastAutoAdvanceAtMs = 0L,
            nowMs = 500_000L
        )
        assertEquals(VodEndAction.ReconnectAt(2_700_000L), midDrop)

        // Real completion within final 25s advances cleanly without triggering reconnect
        val realEnd = VodSubtitleSupport.decideVodEndAction(
            item = series,
            currentEpisode = ep1,
            currentPosMs = 5_385_000L,
            realDurationMs = 5_400_000L,
            alreadyReconnectedForEpisode = false,
            lastAutoAdvanceKey = null,
            lastAutoAdvanceAtMs = 0L,
            nowMs = 500_000L
        )
        assertTrue(realEnd is VodEndAction.AdvanceToEpisode)
    }

    @Test
    fun `vod media cache adapts across preferredHeight and single-flight joins active prewarm`() = runBlocking {
        VodMediaCache.clearResolvedStreamCache()
        val variants = listOf(
            StreamQualityVariant(label = "1080p HD", heightPx = 1080, streamUrl = "https://cdn.test/1080.mp4", trackIndex = 0),
            StreamQualityVariant(label = "720p HD", heightPx = 720, streamUrl = "https://cdn.test/720.mp4", trackIndex = 1)
        )
        VodMediaCache.putCachedResolvedStream(
            mediaId = "cw_cross_res",
            episodeId = "ep_9",
            preferredHeight = 1080,
            trackIndex = null,
            stream = ResolvedStream(
                url = "https://cdn.test/1080.mp4",
                qualityVariants = variants,
                selectedTrackIndex = 0
            )
        )

        // Querying with Auto (0) or 720p reuses the prewarmed resolution cleanly
        val adapted720 = VodMediaCache.getCachedResolvedStream(
            mediaId = "cw_cross_res",
            episodeId = "ep_9",
            preferredHeight = 720,
            trackIndex = null,
            force = false
        )
        assertNotNull(adapted720)
        assertEquals("https://cdn.test/720.mp4", adapted720?.url)

        // Concurrent awaitOrExecuteVodResolve calls execute the network resolver only ONCE
        val calls = AtomicInteger(0)
        val started = CompletableDeferred<Unit>()
        val job1 = async {
            VodMediaCache.awaitOrExecuteVodResolve("sf_movie", null, 1080) {
                calls.incrementAndGet()
                started.complete(Unit)
                delay(80L)
                Result.success(ResolvedStream(url = "https://cdn.test/sf_1080.mp4", qualityVariants = variants, selectedTrackIndex = 0))
            }
        }
        started.await()
        val job2 = async {
            VodMediaCache.awaitOrExecuteVodResolve("sf_movie", null, 720) {
                calls.incrementAndGet()
                Result.success(ResolvedStream(url = "https://cdn.test/dup.mp4"))
            }
        }
        val r1 = job1.await().getOrThrow()
        val r2 = job2.await().getOrThrow()
        assertEquals(1, calls.get())
        assertEquals("https://cdn.test/sf_1080.mp4", r1.url)
        assertEquals("https://cdn.test/720.mp4", r2.url)

        assertNull(
            VodMediaCache.getCachedResolvedStream("missing_id", null, 720, trackIndex = null, force = false)
        )
    }

    @Test
    fun `resolveEffectiveVodDurationMs ignores tiny probe durations when metadata exists`() {
        // Metadata 119 min = 7_140_000 ms; bogus < 60s probe (e.g. 12s) must NOT clamp +10/+20m FW seeks
        assertEquals(
            7_140_000L,
            VodSubtitleSupport.resolveEffectiveVodDurationMs(playerDurationMs = 12_000L, metadataDurationMinutes = 119)
        )
        // Real full probe duration (>= 60s) is still preferred
        assertEquals(
            7_155_000L,
            VodSubtitleSupport.resolveEffectiveVodDurationMs(playerDurationMs = 7_155_000L, metadataDurationMinutes = 119)
        )
    }

    @Test
    fun `preserveVodSeekRecoveryPositionMs retains +20m forward target during slow buffering and snaps`() {
        val target20Min = 1_200_000L
        // Slow CDN buffering taking 18s (beyond old 10s limit) where player snapped back to 0ms
        assertEquals(
            target20Min,
            VodSubtitleSupport.preserveVodSeekRecoveryPositionMs(
                currentPosMs = 0L,
                lastSavedPosMs = 30_000L,
                resumeSeekTargetMs = 0L,
                lastCommittedSeekTargetMs = target20Min,
                msSinceLastUserSeek = 18_000L
            )
        )
        // Player transiently jumped near start (5s) while +20m seek is still committed
        assertEquals(
            target20Min,
            VodSubtitleSupport.preserveVodSeekRecoveryPositionMs(
                currentPosMs = 5_000L,
                lastSavedPosMs = 30_000L,
                resumeSeekTargetMs = 0L,
                lastCommittedSeekTargetMs = target20Min,
                msSinceLastUserSeek = 22_000L
            )
        )
        // Must NOT clear committed seek while still buffering at 18s
        assertFalse(
            VodSubtitleSupport.shouldClearCommittedVodSeek(
                isResolvingStream = false,
                isBuffering = true,
                isPlaying = false,
                isReadyState = false,
                currentPosMs = 0L,
                lastCommittedSeekTargetMs = target20Min,
                msSinceLastUserSeek = 18_000L
            )
        )
        // Clears cleanly once playback settles past 2.5s in READY + isPlaying
        assertTrue(
            VodSubtitleSupport.shouldClearCommittedVodSeek(
                isResolvingStream = false,
                isBuffering = false,
                isPlaying = true,
                isReadyState = true,
                currentPosMs = 1_202_000L,
                lastCommittedSeekTargetMs = target20Min,
                msSinceLastUserSeek = 6_000L
            )
        )
    }

    @Test
    fun `shouldShowPlayerLoader never obscures error dialog and clears once settled`() {
        assertFalse(
            VodSubtitleSupport.shouldShowPlayerLoader(
                errorMessage = "Error de conexión",
                isBuffering = true,
                isResolvingStream = true,
                isWaitingVodResumeSync = true,
                isWaitingVodSeekSync = true,
                isWaitingLiveFrameSync = false,
                isInPlaceAudioSwitch = false,
                isVodTarget = true
            )
        )
        assertFalse(
            VodSubtitleSupport.shouldShowPlayerLoader(
                errorMessage = null,
                isBuffering = false,
                isResolvingStream = false,
                isWaitingVodResumeSync = false,
                isWaitingVodSeekSync = false,
                isWaitingLiveFrameSync = false,
                isInPlaceAudioSwitch = false,
                isVodTarget = true
            )
        )
        assertTrue(
            VodSubtitleSupport.shouldShowPlayerLoader(
                errorMessage = null,
                isBuffering = false,
                isResolvingStream = false,
                isWaitingVodResumeSync = true,
                isWaitingVodSeekSync = false,
                isWaitingLiveFrameSync = false,
                isInPlaceAudioSwitch = false,
                isVodTarget = true
            )
        )
    }

    @Test
    fun `vod watchdog prevents periodic forward jumps on long 720p and anime streams`() {
        // Non-YouTube VOD allows 65s tolerance (above 60s OkHttp read timeout)
        assertEquals(
            65,
            VodSubtitleSupport.resolveVodStallThresholdSeconds(
                isYouTubeVod = false,
                isLongYouTubeVod = false,
                inInitialVodPrep = false,
                inPostSeekGrace = false
            )
        )
        assertEquals(
            36,
            VodSubtitleSupport.resolveVodStallThresholdSeconds(
                isYouTubeVod = true,
                isLongYouTubeVod = true,
                inInitialVodPrep = false,
                inPostSeekGrace = true
            )
        )

        // Regular VOD stream past 1h37m must NOT be flagged stale unless blocked (403/410)
        assertFalse(
            VodSubtitleSupport.isVodStreamTokenStale(
                isYouTubeVod = false,
                blockedError = false,
                streamAgeMs = 97L * 60_000L,
                isYouTubeUrlExpiringSoon = false
            )
        )
        assertTrue(
            VodSubtitleSupport.isVodStreamTokenStale(
                isYouTubeVod = false,
                blockedError = true,
                streamAgeMs = 1_000L,
                isYouTubeUrlExpiringSoon = false
            )
        )
        assertTrue(
            VodSubtitleSupport.isVodStreamTokenStale(
                isYouTubeVod = true,
                blockedError = false,
                streamAgeMs = 8L * 60_000L,
                isYouTubeUrlExpiringSoon = false
            )
        )

        // Recovery counters must not reset after 8s; require 2 full minutes (120s)
        assertFalse(VodSubtitleSupport.shouldResetVodRecoveryCounters(8_000L))
        assertTrue(VodSubtitleSupport.shouldResetVodRecoveryCounters(120_000L))

        // Static anime frames (e.g. Inuyasha held cels) must NOT trigger fake video freeze seek/reload
        assertFalse(
            VodSubtitleSupport.isVodVideoDecoderActuallyFrozen(
                renderedNow = 14_400,
                lastRenderedFrames = 14_400,
                droppedNow = 0,
                lastDroppedFrames = 0,
                skippedNow = 0,
                lastSkippedFrames = 0
            )
        )
        // Real decoder stall: rendered frames stuck while dropped/skipped buffers keep climbing
        assertTrue(
            VodSubtitleSupport.isVodVideoDecoderActuallyFrozen(
                renderedNow = 14_400,
                lastRenderedFrames = 14_400,
                droppedNow = 25,
                lastDroppedFrames = 10,
                skippedNow = 0,
                lastSkippedFrames = 0
            )
        )

        // Active HTTP download advancing bufferedPosition pauses stall countdown up to 90s
        assertTrue(
            VodSubtitleSupport.isActivelyBufferingVodDownload(
                isVodTarget = true,
                isYouTubeVod = false,
                isBufferingState = true,
                nowBufferedPosMs = 5_820_512L,
                lastBufferedPosMs = 5_820_000L,
                activeBufferingSeconds = 60
            )
        )
        assertFalse(
            VodSubtitleSupport.isActivelyBufferingVodDownload(
                isVodTarget = true,
                isYouTubeVod = false,
                isBufferingState = true,
                nowBufferedPosMs = 5_820_100L,
                lastBufferedPosMs = 5_820_000L
            )
        )
        assertFalse(
            VodSubtitleSupport.isActivelyBufferingVodDownload(
                isVodTarget = true,
                isYouTubeVod = false,
                isBufferingState = true,
                nowBufferedPosMs = 5_821_000L,
                lastBufferedPosMs = 5_820_000L,
                activeBufferingSeconds = 90
            )
        )

        // Patient retry policy avoids premature reloads/re-seeks on transient CDN hiccups
        assertEquals(6, VodSubtitleSupport.resolveVodLoadRetryCount(isLiveTarget = false, isYouTubeVod = false, hasBackupMirrors = true))
        assertEquals(6, VodSubtitleSupport.resolveVodLoadRetryCount(isLiveTarget = false, isYouTubeVod = false, hasBackupMirrors = false))

        // Degraded VOD CDN host is demoted immediately on re-entry / cached resolution
        VodMediaCache.clearResolvedStreamCache()
        VodMediaCache.clearDegradedVodCdnHosts()
        val stalledPrimary = "https://cdn-slow.example.com/vod/ep9_media.mp4"
        val healthyMirror = "https://cdn-fast.example.com/vod/ep9_media.mp4"
        VodMediaCache.putCachedResolvedStream(
            mediaId = "tcms_s13",
            episodeId = "ep9",
            preferredHeight = 720,
            trackIndex = null,
            stream = ResolvedStream(
                url = stalledPrimary,
                headers = mapOf("Content-Auth" to "a"),
                backupUrls = listOf(BackupStreamUrl(healthyMirror, mapOf("Content-Auth" to "b")))
            )
        )
        VodMediaCache.markVodCdnHostDegraded(stalledPrimary)
        val reordered = VodMediaCache.getCachedResolvedStream(
            mediaId = "tcms_s13",
            episodeId = "ep9",
            preferredHeight = 720,
            trackIndex = null,
            force = false
        )
        assertEquals(healthyMirror, reordered?.url)
        assertEquals(stalledPrimary, reordered?.backupUrls?.lastOrNull()?.url)
        VodMediaCache.clearDegradedVodCdnHosts()
        VodMediaCache.clearResolvedStreamCache()
    }

    @Test
    fun `vod and live network clients use generous timeouts without premature drops`() {
        val vodClient = cu.mitvplus.raat.data.portal.DnsXResolver.playerVodStreamOkHttpClient()
        val liveClient = cu.mitvplus.raat.data.portal.DnsXResolver.playerStreamOkHttpClient()
        assertTrue(vodClient.readTimeoutMillis >= 60_000)
        assertTrue(liveClient.readTimeoutMillis >= 30_000)
    }

    @Test
    fun `vodMediaCache supports active disk caching and uncapped resolved entries`() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        VodMediaCache.clearResolvedStreamCache()
        for (i in 0 until 80) {
            VodMediaCache.putCachedResolvedStream(
                mediaId = "vod_uncapped_$i",
                episodeId = null,
                preferredHeight = 720,
                trackIndex = null,
                stream = ResolvedStream(url = "https://cdn.example.com/vod/$i.mp4")
            )
        }
        assertNotNull(
            VodMediaCache.getCachedResolvedStream(
                mediaId = "vod_uncapped_0",
                episodeId = null,
                preferredHeight = 720,
                trackIndex = null,
                force = false
            )
        )
        val dsFactory = VodMediaCache.buildVodDataSourceFactory(
            context = context,
            httpDataSourceFactory = androidx.media3.datasource.okhttp.OkHttpDataSource.Factory(
                cu.mitvplus.raat.data.portal.DnsXResolver.playerVodStreamOkHttpClient()
            ),
            targetUrl = "https://cdn.example.com/vod/inuyasha_ep1_media.mp4",
            isHls = false,
            bypassCache = false
        )
        assertTrue(dsFactory is androidx.media3.datasource.cache.CacheDataSource.Factory)
        VodMediaCache.clearResolvedStreamCache()
    }
}
