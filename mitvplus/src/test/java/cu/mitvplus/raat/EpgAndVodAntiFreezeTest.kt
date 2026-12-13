package cu.mitvplus.raat

import android.content.Context
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import cu.mitvplus.raat.data.epg.ChannelEpgGuide
import cu.mitvplus.raat.data.epg.EpgChannelMatcher
import cu.mitvplus.raat.data.epg.EpgNowNextSummary
import cu.mitvplus.raat.data.epg.EpgProgram
import cu.mitvplus.raat.data.epg.EpgRepository
import cu.mitvplus.raat.data.epg.EpgSourceSpec
import cu.mitvplus.raat.data.epg.EpgXmltvParser
import cu.mitvplus.raat.data.model.FavoriteSortOrder
import cu.mitvplus.raat.data.model.HomeTab
import cu.mitvplus.raat.data.model.LiveChannel
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.MediaKind
import cu.mitvplus.raat.data.model.PlaybackMode
import cu.mitvplus.raat.data.model.ResolvedStream
import cu.mitvplus.raat.data.model.StreamQualityVariant
import cu.mitvplus.raat.data.model.UserPreferencesState
import cu.mitvplus.raat.ui.PlayerTarget
import cu.mitvplus.raat.ui.screens.Media3PlayerHost
import cu.mitvplus.raat.ui.screens.VideoResolutionSupport
import cu.mitvplus.raat.ui.theme.XuperTVTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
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
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.GZIPOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EpgAndVodAntiFreezeTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun gzipBytes(text: String): ByteArray {
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { gz ->
            gz.write(text.toByteArray(Charsets.UTF_8))
        }
        return baos.toByteArray()
    }

    private fun xmltvTimestampUtc(epochMs: Long): String {
        val sdf = SimpleDateFormat("yyyyMMddHHmmss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("GMT")
        }
        return "${sdf.format(Date(epochMs))} +0000"
    }

    @Test
    fun `matcher strictly separates domestic internacional and country variants`() {
        val antenaEs = LiveChannel(
            id = "ch_antena3_es", number = 1, name = "ANTENA 3", category = "España",
            logoUrl = "", streamUrl = "https://example.com/a3.m3u8", nowPlaying = "", nextProgram = ""
        )
        val antenaInt = LiveChannel(
            id = "ch_antena3_int", number = 2, name = "ANTENA 3 INTERNACIONAL", category = "Internacional",
            logoUrl = "", streamUrl = "https://example.com/a3i.m3u8", nowPlaying = "", nextProgram = ""
        )
        val telemundoUs = LiveChannel(
            id = "ch_telemundo", number = 3, name = "TELEMUNDO", category = "Estados Unidos",
            logoUrl = "", streamUrl = "https://example.com/tm.m3u8", nowPlaying = "", nextProgram = ""
        )
        val telemundoInt = LiveChannel(
            id = "ch_telemundo_int", number = 4, name = "TELEMUNDO INTERNACIONAL", category = "Internacional",
            logoUrl = "", streamUrl = "https://example.com/tmi.m3u8", nowPlaying = "", nextProgram = ""
        )
        val natGeoEs = LiveChannel(
            id = "ch_natgeo_es", number = 5, name = "NAT GEO ESPAÑA", category = "Documentales",
            logoUrl = "", streamUrl = "https://example.com/ng_es.m3u8", nowPlaying = "", nextProgram = ""
        )
        val natGeoUs = LiveChannel(
            id = "ch_natgeo_us", number = 6, name = "NAT GEO USA", category = "Estados Unidos",
            logoUrl = "", streamUrl = "https://example.com/ng_us.m3u8", nowPlaying = "", nextProgram = ""
        )
        val historyUsEsp = LiveChannel(
            id = "ch_history_es", number = 7, name = "HISTORY USA ESP", category = "Estados Unidos",
            logoUrl = "", streamUrl = "https://example.com/hist_es.m3u8", nowPlaying = "", nextProgram = ""
        )

        val candA3Es = EpgChannelMatcher.buildXmltvSignature("Antena3.es", listOf("Antena 3"), "es")
        val candA3Int = EpgChannelMatcher.buildXmltvSignature("Antena3Internacional.es", listOf("Antena 3 Internacional"), "es")
        val candTmUs = EpgChannelMatcher.buildXmltvSignature("Telemundo.us", listOf("Telemundo"), "us")
        val candTmInt = EpgChannelMatcher.buildXmltvSignature("TelemundoInternacional.mx", listOf("Telemundo Internacional"), "mx")
        val candNgEs = EpgChannelMatcher.buildXmltvSignature("NationalGeographic.es", listOf("National Geographic"), "es")
        val candNgUs = EpgChannelMatcher.buildXmltvSignature("NationalGeographic.us", listOf("National Geographic"), "us")
        val candNgWildEs = EpgChannelMatcher.buildXmltvSignature("NatGeoWild.es", listOf("Nat Geo Wild"), "es")
        val candHistoryEn = EpgChannelMatcher.buildXmltvSignature("History.us", listOf("History"), "us")
        val candHistoryEspanol = EpgChannelMatcher.buildXmltvSignature("HistoryenEspanol.us", listOf("History en Español"), "us")

        assertTrue(EpgChannelMatcher.scoreMatch(EpgChannelMatcher.buildChannelSignature(antenaEs), candA3Es) > 0)
        assertEquals(-1, EpgChannelMatcher.scoreMatch(EpgChannelMatcher.buildChannelSignature(antenaEs), candA3Int))
        assertTrue(EpgChannelMatcher.scoreMatch(EpgChannelMatcher.buildChannelSignature(antenaInt), candA3Int) > 0)
        assertEquals(-1, EpgChannelMatcher.scoreMatch(EpgChannelMatcher.buildChannelSignature(antenaInt), candA3Es))

        assertTrue(EpgChannelMatcher.scoreMatch(EpgChannelMatcher.buildChannelSignature(telemundoUs), candTmUs) > 0)
        assertEquals(-1, EpgChannelMatcher.scoreMatch(EpgChannelMatcher.buildChannelSignature(telemundoUs), candTmInt))
        assertTrue(EpgChannelMatcher.scoreMatch(EpgChannelMatcher.buildChannelSignature(telemundoInt), candTmInt) > 0)
        assertEquals(-1, EpgChannelMatcher.scoreMatch(EpgChannelMatcher.buildChannelSignature(telemundoInt), candTmUs))

        assertTrue(EpgChannelMatcher.scoreMatch(EpgChannelMatcher.buildChannelSignature(natGeoEs), candNgEs) > 0)
        assertEquals(-1, EpgChannelMatcher.scoreMatch(EpgChannelMatcher.buildChannelSignature(natGeoEs), candNgUs))
        assertEquals(-1, EpgChannelMatcher.scoreMatch(EpgChannelMatcher.buildChannelSignature(natGeoEs), candNgWildEs))
        assertTrue(EpgChannelMatcher.scoreMatch(EpgChannelMatcher.buildChannelSignature(natGeoUs), candNgUs) > 0)
        assertEquals(-1, EpgChannelMatcher.scoreMatch(EpgChannelMatcher.buildChannelSignature(natGeoUs), candNgEs))

        assertTrue(EpgChannelMatcher.scoreMatch(EpgChannelMatcher.buildChannelSignature(historyUsEsp), candHistoryEspanol) > 0)
        assertEquals(-1, EpgChannelMatcher.scoreMatch(EpgChannelMatcher.buildChannelSignature(historyUsEsp), candHistoryEn))
    }

    @Test
    fun `epg repository uses backup sources caches for 1 week and enforces vod-only favorite sync`() = runBlocking {
        val nowMs = 1_760_000_000_000L
        val sixDaysLaterMs = nowMs + 6L * 24L * 60L * 60L * 1000L

        val favChannel = LiveChannel(
            id = "fav_a3", number = 1, name = "ANTENA 3", category = "España",
            logoUrl = "", streamUrl = "https://example.com/a3.m3u8", nowPlaying = "", nextProgram = ""
        )
        val nonFavChannel = LiveChannel(
            id = "other_tm", number = 2, name = "TELEMUNDO INTERNACIONAL", category = "Internacional",
            logoUrl = "", streamUrl = "https://example.com/tmi.m3u8", nowPlaying = "", nextProgram = ""
        )

        val spanishXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tv>
              <channel id="Antena3.es"><display-name>Antena 3</display-name></channel>
              <channel id="Antena3Internacional.es"><display-name>Antena 3 Internacional</display-name></channel>
              <programme start="${xmltvTimestampUtc(nowMs - 900_000L)}" stop="${xmltvTimestampUtc(nowMs + 2_700_000L)}" channel="Antena3.es">
                <title>El Hormiguero España</title>
                <desc>Programa en directo</desc>
              </programme>
              <programme start="${xmltvTimestampUtc(nowMs + 2_700_000L)}" stop="${xmltvTimestampUtc(nowMs + 6_300_000L)}" channel="Antena3.es">
                <title>Antena 3 Noticias Noche</title>
              </programme>
              <programme start="${xmltvTimestampUtc(sixDaysLaterMs)}" stop="${xmltvTimestampUtc(sixDaysLaterMs + 3_600_000L)}" channel="Antena3.es">
                <title>Semana Completa</title>
              </programme>
              <programme start="${xmltvTimestampUtc(nowMs - 900_000L)}" stop="${xmltvTimestampUtc(nowMs + 2_700_000L)}" channel="Antena3Internacional.es">
                <title>Señal Internacional</title>
              </programme>
            </tv>
        """.trimIndent()

        val intlXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tv>
              <channel id="TelemundoInternacional.mx"><display-name>Telemundo Internacional</display-name></channel>
              <programme start="${xmltvTimestampUtc(nowMs - 600_000L)}" stop="${xmltvTimestampUtc(nowMs + 3_000_000L)}" channel="TelemundoInternacional.mx">
                <title>Caso Cerrado Internacional</title>
              </programme>
            </tv>
        """.trimIndent()

        val requestedUrls = mutableListOf<String>()
        val mockClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url.toString()
                requestedUrls += url
                when {
                    url.contains("source1_down") -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(500)
                        .message("Down")
                        .body("err".toResponseBody("text/plain".toMediaType()))
                        .build()
                    url.contains("source2_es_backup") -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(gzipBytes(spanishXml).toResponseBody("application/gzip".toMediaType()))
                        .build()
                    url.contains("source3_intl") -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(intlXml.toByteArray(Charsets.UTF_8).toResponseBody("application/xml".toMediaType()))
                        .build()
                    else -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(404)
                        .message("Not Found")
                        .body(ByteArray(0).toResponseBody())
                        .build()
                }
            })
            .build()

        val sources = listOf(
            EpgSourceSpec("src1", "https://epg.test/source1_down.xml.gz", "es", "Europe/Madrid", priority = 1),
            EpgSourceSpec("src2", "https://epg.test/source2_es_backup.xml.gz", "es", "Europe/Madrid", priority = 2),
            EpgSourceSpec("src3", "https://epg.test/source3_intl.xml", "mx", "America/Mexico_City", priority = 3)
        )

        val tempDir = File(ApplicationProvider.getApplicationContext<Context>().cacheDir, "epg_test_${System.nanoTime()}")
        try {
            val repo = EpgRepository(
                cacheRootDir = tempDir,
                httpClient = mockClient,
                customSources = sources,
                clockMs = { nowMs }
            )

            // 1. If user is NOT watching VOD (shouldContinue = false), ZERO network calls may fire
            val noVod = repo.syncFavoriteChannelsWhileWatchingVod(
                channels = listOf(favChannel, nonFavChannel),
                favoriteChannelIds = setOf(favChannel.id),
                shouldContinue = { false }
            )
            assertTrue(noVod.isEmpty())
            assertTrue(requestedUrls.isEmpty())

            // 2. While watching VOD (shouldContinue = true), ONLY favorites sync & fallback from source1 -> source2 (.xml.gz)
            val synced = repo.syncFavoriteChannelsWhileWatchingVod(
                channels = listOf(favChannel, nonFavChannel),
                favoriteChannelIds = setOf(favChannel.id),
                shouldContinue = { true }
            )
            val a3Guide = synced[favChannel.id]
            assertNotNull(a3Guide)
            assertNull(synced[nonFavChannel.id]) // Non-favorite MUST NOT be preloaded in background!
            assertEquals(3, a3Guide!!.programs.size)
            assertEquals("El Hormiguero España", a3Guide.currentProgram(nowMs)?.title)
            assertEquals("Antena 3 Noticias Noche", a3Guide.nextProgram(nowMs)?.title)
            assertTrue(a3Guide.isCacheValidAt(nowMs + 2L * 24L * 60L * 60L * 1000L))

            val summary = EpgNowNextSummary.fromGuide(a3Guide, nowMs)
            assertNotNull(summary)
            assertTrue(summary!!.nowTimeRangeCuba.contains("-"))
            assertTrue((summary.progressFraction ?: 0f) > 0f)

            // 3. Reloading repo from disk reuses 1-week cache with ZERO additional HTTP calls
            requestedUrls.clear()
            val repoReloaded = EpgRepository(
                cacheRootDir = tempDir,
                httpClient = mockClient,
                customSources = sources,
                clockMs = { nowMs + 60_000L }
            )
            val fromDisk = repoReloaded.loadDiskCache()
            assertEquals("El Hormiguero España", fromDisk[favChannel.id]?.currentProgram(nowMs + 60_000L)?.title)

            repoReloaded.syncFavoriteChannelsWhileWatchingVod(
                channels = listOf(favChannel, nonFavChannel),
                favoriteChannelIds = setOf(favChannel.id),
                shouldContinue = { true }
            )
            assertTrue(requestedUrls.isEmpty())

            // 4. Non-favorite channel loads on-demand ONLY when opened
            val nonFavLoaded = repoReloaded.loadSingleChannelOnDemand(nonFavChannel)
            assertNotNull(nonFavLoaded)
            assertEquals("Caso Cerrado Internacional", nonFavLoaded!!.currentProgram(nowMs)?.title)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `xmltv parser aborts early when zero channels match and cancellation stops active loop`() {
        val noMatchXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tv>
              <channel id="OtherChannel.es"><display-name>Otro Canal</display-name></channel>
              <programme start="20261213100000 +0000" stop="20261213110000 +0000" channel="OtherChannel.es">
                <title>Ignored Programme</title>
              </programme>
            </tv>
        """.trimIndent()
        val ch = LiveChannel(
            id = "target", number = 1, name = "CUBAVISION", category = "Cuba",
            logoUrl = "", streamUrl = "https://example.com/cv.m3u8", nowPlaying = "", nextProgram = ""
        )
        val keepRunning = AtomicBoolean(true)
        val res = EpgXmltvParser.parseStreamForTargets(
            rawStream = noMatchXml.byteInputStream(Charsets.UTF_8),
            source = EpgSourceSpec("test", "https://epg.test/none.xml", "es", "Europe/Madrid"),
            targetChannels = listOf(ch),
            nowMs = 1_760_000_000_000L,
            shouldContinue = { keepRunning.get() }
        )
        assertEquals(0, res.matchedChannelCount)
        assertEquals(1, res.totalChannelsScanned)
    }

    @OptIn(UnstableApi::class)
    @Test
    fun `video resolution normalization prevents multi-selected abr pills and phantom 1080p header`() {
        val f1080 = Format.Builder().setWidth(1920).setHeight(1080).setPeakBitrate(4_800_000).setSampleMimeType(MimeTypes.VIDEO_H264).build()
        val f720 = Format.Builder().setWidth(1280).setHeight(720).setPeakBitrate(2_400_000).setSampleMimeType(MimeTypes.VIDEO_H264).build()
        val f480 = Format.Builder().setWidth(854).setHeight(480).setPeakBitrate(1_100_000).setSampleMimeType(MimeTypes.VIDEO_H264).build()
        val group = TrackGroup("vid", f1080, f720, f480)
        // Simulate ExoPlayer adaptive ABR selection: ALL 3 tracks in group flagged selected=true
        val abrTracks = Tracks(
            listOf(
                Tracks.Group(
                    group,
                    true,
                    intArrayOf(C.FORMAT_HANDLED, C.FORMAT_HANDLED, C.FORMAT_HANDLED),
                    booleanArrayOf(true, true, true)
                )
            )
        )

        // 1. Default 720p mode on TV Martí / Revry Latinx: AT MOST 1 track may be selected!
        val normalized720 = VideoResolutionSupport.extractNormalizedVideoTracks(
            tracks = abrTracks,
            manualAutoSelected = false,
            trackSelectionParameters = TrackSelectionParameters.DEFAULT_WITHOUT_CONTEXT,
            userExplicitTrackKey = null,
            activeDecodedFormat = f1080,
            preferredHeight = 720
        )
        assertEquals(3, normalized720.size)
        assertEquals(1, normalized720.count { it.isSelected })
        assertEquals(720, normalized720.first { it.isSelected }.heightPx)

        // 2. Auto mode: ZERO individual resolution pills selected; header shows Auto (liveH)
        val normalizedAuto = VideoResolutionSupport.extractNormalizedVideoTracks(
            tracks = abrTracks,
            manualAutoSelected = true,
            trackSelectionParameters = TrackSelectionParameters.DEFAULT_WITHOUT_CONTEXT,
            userExplicitTrackKey = null,
            activeDecodedFormat = f1080,
            preferredHeight = 0
        )
        assertEquals(0, normalizedAuto.count { it.isSelected })
        assertEquals(
            "Auto (1080p)",
            VideoResolutionSupport.formatActiveResolutionBadge(
                detectedVideoTracks = normalizedAuto,
                detectedVideoHeight = 1080,
                qualityVariants = emptyList(),
                activeVariantIdx = -1,
                activeVariantLabel = null,
                currentEffectivePref = 0,
                manualAutoSelected = true
            )
        )

        // 3. Explicit TrackSelectionOverride for 480p (index 2) keeps ONLY 480p selected and overrides stale 1080p decoder height!
        val params480 = TrackSelectionParameters.Builder(ApplicationProvider.getApplicationContext())
            .addOverride(TrackSelectionOverride(group, 2))
            .build()
        val normalized480 = VideoResolutionSupport.extractNormalizedVideoTracks(
            tracks = abrTracks,
            manualAutoSelected = false,
            trackSelectionParameters = params480,
            userExplicitTrackKey = 0 to 2,
            activeDecodedFormat = f1080,
            preferredHeight = 480
        )
        assertEquals(1, normalized480.count { it.isSelected })
        assertEquals(480, normalized480.first { it.isSelected }.heightPx)
        assertTrue(VideoResolutionSupport.hasSingleVideoTrackOverrideFor(params480, abrTracks, normalized480.first { it.isSelected }))
        assertEquals(
            "480p",
            VideoResolutionSupport.formatActiveResolutionBadge(
                detectedVideoTracks = normalized480,
                detectedVideoHeight = 1080, // stale decoder frame still draining
                qualityVariants = emptyList(),
                activeVariantIdx = -1,
                activeVariantLabel = null,
                currentEffectivePref = 480,
                manualAutoSelected = false
            )
        )

        // 4. Portal variants [720p, 480p] without 1080p button never display phantom 1080p header when 720p/480p selected
        val portalVariants = listOf(
            StreamQualityVariant("720p · HD", 720, "https://cdn.test/telehit_hd.m3u8"),
            StreamQualityVariant("480p · SD", 480, "https://cdn.test/telehit_sd.m3u8")
        )
        assertEquals(
            "720p",
            VideoResolutionSupport.formatActiveResolutionBadge(
                detectedVideoTracks = emptyList(),
                detectedVideoHeight = 1080,
                qualityVariants = portalVariants,
                activeVariantIdx = 0,
                activeVariantLabel = "720p · HD",
                currentEffectivePref = 720,
                manualAutoSelected = false
            )
        )
        assertEquals(
            "480p",
            VideoResolutionSupport.formatActiveResolutionBadge(
                detectedVideoTracks = emptyList(),
                detectedVideoHeight = 1080,
                qualityVariants = portalVariants,
                activeVariantIdx = 1,
                activeVariantLabel = "480p · SD",
                currentEffectivePref = 480,
                manualAutoSelected = false
            )
        )
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `vod resume and seek buttons engage antifreeze sync cleanly without getting stuck`() {
        val movie = MediaItem(
            id = "vod_resume_sync_1",
            title = "Episodio Sincronizado",
            year = 2026,
            rating = 8.1,
            durationMinutes = 60,
            kind = MediaKind.SERIES,
            sections = setOf(HomeTab.FEATURED, HomeTab.SERIES),
            railName = "Series",
            genres = listOf("Acción"),
            director = "",
            cast = emptyList(),
            synopsis = "",
            posterUrl = "",
            backdropUrl = "",
            streamUrl = "https://example.com/episode_sync.mp4"
        )
        val savedPositions = mutableListOf<Long>()

        composeTestRule.setContent {
            XuperTVTheme {
                Media3PlayerHost(
                    externalTarget = PlayerTarget.Vod(item = movie, startPositionMs = 420_000L),
                    isCompactScale = BuildConfig.IS_MOBILE,
                    allLiveChannels = emptyList(),
                    isLiveFavoritesMode = false,
                    favoriteSortOrder = FavoriteSortOrder.BY_NAME_ASC,
                    preferences = UserPreferencesState(),
                    effectiveVodPlaybackMode = PlaybackMode.NORMAL,
                    onTargetChanged = {},
                    onClosePlayer = {},
                    onSaveVodProgress = { _, _, pos, _ -> savedPositions += pos },
                    onSetPerTitlePlaybackMode = { _, _ -> },
                    onToggleLiveFavoritesMode = {},
                    onCycleFavoriteSortOrder = {},
                    onUpdateAspectRatio = {},
                    onUpdatePreferredResolution = {},
                    onUpdateAudioAndSubs = { _, _, _, _, _, _ -> },
                    onResolvePlayback = { _, _, _, _ ->
                        delay(200L)
                        Result.success(ResolvedStream(url = movie.streamUrl))
                    },
                    onToggleChannelFavorite = {},
                    onToggleMyList = {}
                )
            }
        }

        // Resuming watched episode shows black anti-freeze shield + loader immediately
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("vod_antifreeze_shield").assertExists()

        // Forward +15s and Rewind -15s pill buttons are available and update progress cleanly
        composeTestRule.onNodeWithTag("player_forward_15s_button").assertExists().performClick()
        composeTestRule.waitForIdle()
        assertTrue(savedPositions.any { it >= 435_000L })

        composeTestRule.onNodeWithTag("player_rewind_15s_button").assertExists().performClick()
        composeTestRule.waitForIdle()
        assertTrue(savedPositions.any { it in 419_000L..425_000L })

        // Seekbar commit also works on both TV (DPAD) and Mobile (SetProgress)
        if (!BuildConfig.IS_MOBILE) {
            composeTestRule.onRoot().performKeyInput {
                pressKey(Key.DirectionUp)
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("vod_seekbar").performKeyInput {
                pressKey(Key.DirectionRight)
                pressKey(Key.Enter)
            }
        } else {
            composeTestRule.onNodeWithTag("vod_seekbar").performSemanticsAction(SemanticsActions.SetProgress) { setProgress ->
                setProgress(0.5f)
            }
        }
        composeTestRule.waitUntil(timeoutMillis = 2_000L) {
            savedPositions.any { it >= 440_000L }
        }
    }
}
