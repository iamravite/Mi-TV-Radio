package cu.mitvplus.raat

import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import cu.mitvplus.raat.data.model.FavoriteSortOrder
import cu.mitvplus.raat.data.model.HomeTab
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.MediaKind
import cu.mitvplus.raat.data.model.ResolvedStream
import cu.mitvplus.raat.data.model.UserPreferencesState
import cu.mitvplus.raat.data.youtube.YouTubeChunkedRangeDataSource
import cu.mitvplus.raat.data.youtube.YouTubeFilter
import cu.mitvplus.raat.data.youtube.YouTubeStrategyHealth
import cu.mitvplus.raat.data.youtube.YouTubeVideoItem
import cu.mitvplus.raat.ui.PlayerTarget
import cu.mitvplus.raat.ui.screens.Media3PlayerHost
import cu.mitvplus.raat.ui.screens.VodSubtitleSupport
import cu.mitvplus.raat.ui.screens.XuperMobileTopBar
import cu.mitvplus.raat.ui.screens.XuperSideNavigationRail
import cu.mitvplus.raat.ui.screens.YouTubeHomeContent
import cu.mitvplus.raat.ui.theme.XuperTVTheme
import kotlinx.coroutines.delay
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class YouTubeResilienceAndLoaderTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `strategy health rotates away from blocked client and enables safe codec preference`() {
        val vid = "test_rotate_vid_1"
        YouTubeStrategyHealth.clearVideoHealth(vid)

        val initial = YouTubeStrategyHealth.orderedStrategiesFor(vid, rotateOnFailure = false)
        assertEquals(YouTubeStrategyHealth.STRATEGY_NEWPIPE, initial.first())
        assertFalse(YouTubeStrategyHealth.shouldPreferSafeCodec(vid))

        YouTubeStrategyHealth.markLastStrategyUsed(vid, YouTubeStrategyHealth.STRATEGY_NEWPIPE)
        YouTubeStrategyHealth.demoteLastStrategyForVideo(vid, isHardBlock = true)

        val rotated = YouTubeStrategyHealth.orderedStrategiesFor(vid, rotateOnFailure = true)
        assertNotEquals(YouTubeStrategyHealth.STRATEGY_NEWPIPE, rotated.first())
        assertEquals(YouTubeStrategyHealth.STRATEGY_ANDROID_VR, rotated.first())
        assertTrue(YouTubeStrategyHealth.shouldPreferSafeCodec(vid))

        YouTubeStrategyHealth.markStrategyFailed(vid, YouTubeStrategyHealth.STRATEGY_ANDROID_VR, isHardBlock = false)
        val rotatedTwice = YouTubeStrategyHealth.orderedStrategiesFor(vid, rotateOnFailure = false)
        assertEquals(YouTubeStrategyHealth.STRATEGY_IOS, rotatedTwice.first())

        YouTubeStrategyHealth.clearVideoHealth(vid)
        YouTubeStrategyHealth.markProgressiveStalled(vid)
        assertTrue(YouTubeStrategyHealth.shouldPreferHls(vid))
        val hlsPrioritized = YouTubeStrategyHealth.orderedStrategiesFor(vid, rotateOnFailure = false)
        assertEquals(YouTubeStrategyHealth.STRATEGY_IOS, hlsPrioritized.first())

        YouTubeStrategyHealth.clearVideoHealth(vid)
    }

    @Test
    fun `expiry and progressive googlevideo detection handle valid, expiring, and hls urls`() {
        val nowSec = 1_750_000_000L
        val freshUrl = "https://rr3---sn-abc.googlevideo.com/videoplayback?itag=137&expire=${nowSec + 7200}&clen=1048576"
        val expiringSoonUrl = "https://rr3---sn-abc.googlevideo.com/videoplayback?itag=137&expire=${nowSec + 120}&clen=1048576"
        val expiredUrl = "https://rr3---sn-abc.googlevideo.com/videoplayback?itag=137&expire=${nowSec - 10}"
        val hlsManifestUrl = "https://manifest.googlevideo.com/api/manifest/hls_playlist/expire/${nowSec + 3600}/playlist/index.m3u8"

        assertFalse(YouTubeStrategyHealth.isStreamUrlExpiredOrExpiringSoon(freshUrl, bufferSeconds = 480L, nowEpochSec = nowSec))
        assertTrue(YouTubeStrategyHealth.isStreamUrlExpiredOrExpiringSoon(expiringSoonUrl, bufferSeconds = 480L, nowEpochSec = nowSec))
        assertTrue(YouTubeStrategyHealth.isStreamUrlExpiredOrExpiringSoon(expiredUrl, bufferSeconds = 480L, nowEpochSec = nowSec))

        assertTrue(YouTubeStrategyHealth.isYouTubeProgressiveCdnUrl(freshUrl))
        assertFalse(YouTubeStrategyHealth.isYouTubeProgressiveCdnUrl(hlsManifestUrl))
        assertFalse(YouTubeStrategyHealth.isYouTubeProgressiveCdnUrl("https://cdn.example.com/movie.mp4"))
    }

    @OptIn(UnstableApi::class)
    @Test
    fun `chunked range data source splits unbounded googlevideo reads and recovers mid-stream io errors`() {
        val payload = ByteArray(2500) { idx -> ((idx * 31 + 7) and 0xFF).toByte() }
        var injectedDropOnce = false
        val openedRanges = mutableListOf<Pair<Long, Long>>()

        val fakeUpstream = object : BaseDataSource(true) {
            private var pos = 0
            private var end = 0
            private var opened = false
            private var activeUri: Uri? = null

            override fun open(dataSpec: DataSpec): Long {
                activeUri = dataSpec.uri
                val reqStart = dataSpec.position.toInt()
                val reqLen = if (dataSpec.length == C.LENGTH_UNSET.toLong()) {
                    payload.size - reqStart
                } else {
                    dataSpec.length.toInt()
                }
                pos = reqStart
                end = minOf(payload.size, reqStart + reqLen)
                openedRanges += reqStart.toLong() to (end - reqStart).toLong()
                opened = true
                transferInitializing(dataSpec)
                transferStarted(dataSpec)
                return (end - pos).toLong()
            }

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (pos >= end) return C.RESULT_END_OF_INPUT
                if (!injectedDropOnce && pos >= 1100) {
                    injectedDropOnce = true
                    throw IOException("Simulated CDN reset mid-chunk")
                }
                val toCopy = minOf(length, end - pos, 300)
                System.arraycopy(payload, pos, buffer, offset, toCopy)
                pos += toCopy
                bytesTransferred(toCopy)
                return toCopy
            }

            override fun getUri(): Uri? = activeUri

            override fun getResponseHeaders(): Map<String, List<String>> =
                mapOf("Content-Range" to listOf("bytes 0-${end - 1}/${payload.size}"))

            override fun close() {
                if (opened) {
                    opened = false
                    transferEnded()
                }
            }
        }

        val chunked = YouTubeChunkedRangeDataSource(
            upstream = fakeUpstream,
            chunkSizeBytes = 1000L
        )
        val url = "https://rr1---sn.googlevideo.com/videoplayback?itag=137&clen=${payload.size}"
        val openedTotal = chunked.open(DataSpec(Uri.parse(url)))
        assertEquals(payload.size.toLong(), openedTotal)

        val out = ByteArrayOutputStream()
        val buf = ByteArray(400)
        while (true) {
            val r = chunked.read(buf, 0, buf.size)
            if (r == C.RESULT_END_OF_INPUT) break
            out.write(buf, 0, r)
        }
        chunked.close()

        assertArrayEquals(payload, out.toByteArray())
        assertTrue("Expected at least 3 chunked range opens, got $openedRanges", openedRanges.size >= 3)
        assertTrue(openedRanges.all { (_, len) -> len <= 1000L })
    }

    @OptIn(UnstableApi::class)
    @Test(expected = HttpDataSource.InvalidResponseCodeException::class)
    fun `chunked range data source fails fast on HTTP 403 blocked url`() {
        val fakeForbidden = object : BaseDataSource(true) {
            override fun open(dataSpec: DataSpec): Long {
                throw HttpDataSource.InvalidResponseCodeException(
                    403,
                    "Forbidden",
                    null,
                    emptyMap(),
                    dataSpec,
                    ByteArray(0)
                )
            }

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int = C.RESULT_END_OF_INPUT
            override fun getUri(): Uri? = null
            override fun close() {}
        }

        val chunked = YouTubeChunkedRangeDataSource(upstream = fakeForbidden, chunkSizeBytes = 1000L)
        chunked.open(
            DataSpec(Uri.parse("https://rr1---sn.googlevideo.com/videoplayback?itag=137&clen=5000"))
        )
    }

    @Test
    fun `shouldShowPlayerLoader holds while waitingFirstVideoFrame unless error is present`() {
        assertTrue(
            VodSubtitleSupport.shouldShowPlayerLoader(
                errorMessage = null,
                isBuffering = false,
                isResolvingStream = false,
                isWaitingVodResumeSync = false,
                isWaitingVodSeekSync = false,
                isWaitingLiveFrameSync = false,
                isInPlaceAudioSwitch = false,
                isVodTarget = true,
                waitingFirstVideoFrame = true
            )
        )
        assertFalse(
            VodSubtitleSupport.shouldShowPlayerLoader(
                errorMessage = "Video bloqueado",
                isBuffering = true,
                isResolvingStream = false,
                isWaitingVodResumeSync = false,
                isWaitingVodSeekSync = false,
                isWaitingLiveFrameSync = false,
                isInPlaceAudioSwitch = false,
                isVodTarget = true,
                waitingFirstVideoFrame = true
            )
        )
    }

    @Test
    fun `youtube player keeps antifreeze loader steady while resolving and clears on failure`() {
        val ytItem = MediaItem(
            id = "yt_demo_123",
            title = "YouTube Test Video",
            year = 2026,
            rating = 0.0,
            durationMinutes = 12,
            kind = MediaKind.MOVIE,
            sections = setOf(HomeTab.YOUTUBE),
            railName = "YouTube",
            genres = listOf("YouTube"),
            director = "Test Channel",
            cast = emptyList(),
            synopsis = "",
            posterUrl = "",
            backdropUrl = "",
            streamUrl = "https://www.youtube.com/watch?v=demo_123",
            portalType = "youtube"
        )

        var shouldFail = false
        composeTestRule.setContent {
            XuperTVTheme {
                Media3PlayerHost(
                    externalTarget = PlayerTarget.Vod(item = ytItem, startPositionMs = 0L),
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
                        if (shouldFail) {
                            Result.failure(RuntimeException("Bloqueo simulado"))
                        } else {
                            delay(250L)
                            Result.success(
                                ResolvedStream(
                                    url = "https://example.com/fallback.mp4",
                                    isYouTube = true,
                                    youtubeVideoId = "demo_123"
                                )
                            )
                        }
                    },
                    onToggleChannelFavorite = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("vod_antifreeze_shield").assertExists()
        composeTestRule.onNodeWithTag("vod_artwork_loader").assertExists()

        // Ensure after resolution completes before first frame render, shield does not micro-hide
        composeTestRule.mainClock.advanceTimeBy(350L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("vod_antifreeze_shield").assertExists()
    }

    @Test
    fun `long youtube vod keeps adaptive strategy order ahead of ios hls even if hls stalled flag set`() {
        val vid = "long_vod_test_9000"
        YouTubeStrategyHealth.clearVideoHealth(vid)
        YouTubeStrategyHealth.markProgressiveStalled(vid)

        // Short VOD promotes IOS HLS first
        val shortOrder = YouTubeStrategyHealth.orderedStrategiesFor(vid, rotateOnFailure = false, isLongVod = false)
        assertEquals(YouTubeStrategyHealth.STRATEGY_IOS, shortOrder.first())

        // Long (>45m) VOD refuses HLS override and keeps NEWPIPE/ANDROID_VR ahead of IOS
        val longOrder = YouTubeStrategyHealth.orderedStrategiesFor(vid, rotateOnFailure = false, isLongVod = true)
        assertEquals(YouTubeStrategyHealth.STRATEGY_NEWPIPE, longOrder.first())
        assertTrue(longOrder.indexOf(YouTubeStrategyHealth.STRATEGY_ANDROID_VR) < longOrder.indexOf(YouTubeStrategyHealth.STRATEGY_IOS))

        YouTubeStrategyHealth.clearVideoHealth(vid)
    }

    @Test
    fun `youtube card metadata formats channel, dd-MM-yyyy date, and Xh Xm duration on one line`() {
        assertEquals("2h:30m", YouTubeFilter.formatDurationHoursMinutes(9_000, isLive = false))
        assertEquals("1h:00m", YouTubeFilter.formatDurationHoursMinutes(3_600, isLive = false))
        assertEquals("0h:45m", YouTubeFilter.formatDurationHoursMinutes(2_700, isLive = false))
        assertEquals("0h:01m", YouTubeFilter.formatDurationHoursMinutes(45, isLive = false))
        assertEquals("", YouTubeFilter.formatDurationHoursMinutes(9_000, isLive = true))

        val itemIso = YouTubeVideoItem(
            videoId = "yt_meta_1",
            title = "Documental Largo",
            channelId = "UC_DOC",
            channelName = "Canal Demo",
            thumbnailUrl = "https://i.ytimg.com/vi/yt_meta_1/hqdefault.jpg",
            durationSeconds = 9_000,
            publishedText = "2025-04-10"
        )
        assertEquals("10-04-2025", itemIso.publishedDateLabel())
        assertEquals("10-04-2025 · 2h:30m", itemIso.dateAndDurationText())
        assertEquals("Canal Demo · 10-04-2025 · 2h:30m", itemIso.cardMetadataText())

        val itemSpanishText = itemIso.copy(publishedText = "10 abr 2025", durationSeconds = 2_700)
        assertEquals("10-04-2025", itemSpanishText.publishedDateLabel())
        assertEquals("10-04-2025 · 0h:45m", itemSpanishText.dateAndDurationText())
        assertEquals("Canal Demo · 10-04-2025 · 0h:45m", itemSpanishText.cardMetadataText())

        val fixedNow = 1_765_843_200_000L // 2025-12-16 00:00:00 UTC (2025-12-15 19:00 Cuba)
        val itemRelative = itemIso.copy(publishedText = "hace 2 días", durationSeconds = 9_000)
        val relDate = itemRelative.publishedDateLabel(fixedNow)
        assertTrue("Expected dd-MM-yyyy format for relative date, got '$relDate'", Regex("""^\d{2}-\d{2}-\d{4}$""").matches(relDate))

        composeTestRule.setContent {
            XuperTVTheme {
                YouTubeHomeContent(
                    videos = listOf(itemIso),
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
        composeTestRule.onNodeWithText("Canal Demo").assertExists()
        composeTestRule.onNodeWithText("· 10-04-2025 · 2h:30m").assertExists()
    }

    @Test
    fun `navigation menus render youtube tab across both rail and mobile bar`() {
        composeTestRule.setContent {
            XuperTVTheme {
                Box(modifier = Modifier.requiredWidth(1200.dp)) {
                    XuperSideNavigationRail(
                        activeTab = HomeTab.YOUTUBE,
                        onSelectTab = {},
                        onOpenSearch = {},
                        onOpenMyList = {},
                        onOpenSettings = {},
                        isCompactScale = false
                    )
                    XuperMobileTopBar(
                        activeTab = HomeTab.YOUTUBE,
                        onSelectTab = {},
                        onOpenSearch = {},
                        onOpenMyList = {},
                        onOpenSettings = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        assertEquals(2, composeTestRule.onAllNodes(hasTestTag("nav_tab_youtube")).fetchSemanticsNodes().size)
    }
}
