package cu.mitvplus.raat

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.test.core.app.ApplicationProvider
import cu.mitvplus.raat.data.CatalogDiskCache
import cu.mitvplus.raat.data.portal.LiveHlsBufferInterceptor
import cu.mitvplus.raat.data.portal.LiveSegmentMemoryCache
import cu.mitvplus.raat.data.portal.VodMediaCache
import cu.mitvplus.raat.data.youtube.YouTubeChannelSubscription
import cu.mitvplus.raat.data.youtube.YouTubeVideoItem
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MediaCacheAndSplashStabilityTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        VodMediaCache.clearAllMediaCachesOnExit(context)
    }

    @After
    fun tearDown() {
        VodMediaCache.clearAllMediaCachesOnExit(context)
        LiveHlsBufferInterceptor.resetSession(cancelConnections = true)
    }

    @Test
    fun `generous session vod and live media cache ceilings are configured per variant`() {
        val mobileCombined = VodMediaCache.VOD_CACHE_CAP_BYTES_MOBILE + VodMediaCache.LIVE_DISK_CACHE_CAP_BYTES
        val tvCombined = VodMediaCache.VOD_CACHE_CAP_BYTES_TV + VodMediaCache.LIVE_DISK_CACHE_CAP_BYTES

        assertTrue("Mobile VOD cache cap must be generous (>= 256 MB)", VodMediaCache.VOD_CACHE_CAP_BYTES_MOBILE >= 256L * 1024L * 1024L)
        assertTrue("Fire TV VOD cache cap must be generous (>= 256 MB)", VodMediaCache.VOD_CACHE_CAP_BYTES_TV >= 256L * 1024L * 1024L)
        assertTrue("Live TV disk cache cap must be generous (>= 128 MB)", VodMediaCache.LIVE_DISK_CACHE_CAP_BYTES >= 128L * 1024L * 1024L)
        assertEquals(
            if (BuildConfig.IS_MOBILE) mobileCombined else tvCombined,
            VodMediaCache.currentCombinedMediaCacheCapBytes()
        )
    }

    @Test
    fun `clearLiveMediaCachesOnExit purges only live ram and disk cache while keeping vod and image caches intact`() {
        VodMediaCache.prepareForLiveChannel("ch_live_1")
        VodMediaCache.getOrCreateCache(context)
        VodMediaCache.getOrCreateLiveCache(context)
        LiveSegmentMemoryCache.put(
            "https://edge.example.com/live/ch1/seg_10.ts",
            ByteArray(2048) { 0x33 }
        )
        assertTrue(LiveSegmentMemoryCache.currentSizeBytes() > 0L)

        val vodDir = File(context.cacheDir, VodMediaCache.VOD_CACHE_DIR_NAME).apply { mkdirs() }
        val liveDir = File(context.cacheDir, VodMediaCache.LIVE_CACHE_DIR_NAME).apply { mkdirs() }
        val imageCacheDir = File(context.cacheDir, "image_cache").apply { mkdirs() }
        val coilEntry = File(imageCacheDir, "channel_logo_1.0").apply { writeText("png-bytes") }

        VodMediaCache.clearLiveMediaCachesOnExit(context)

        assertFalse("Live cache dir must be deleted when exiting TV", liveDir.exists())
        assertEquals(0L, LiveSegmentMemoryCache.currentSizeBytes())
        assertTrue("VOD cache dir must remain intact when exiting TV", vodDir.exists())
        assertTrue("Coil image_cache must remain intact when exiting TV", coilEntry.exists())
    }

    @Test
    fun `switching live channel clears live memory cache and live retry budget fails over quickly`() {
        VodMediaCache.prepareForLiveChannel("ch_one")
        LiveSegmentMemoryCache.put(
            "https://edge.example.com/live/ch1/seg_1.ts",
            ByteArray(1024) { 0x11 }
        )
        assertTrue(LiveSegmentMemoryCache.currentSizeBytes() > 0L)
        assertTrue(VodMediaCache.isLiveChannelWarmedOrActive("ch_one"))

        VodMediaCache.prepareForLiveChannel("ch_two")
        assertEquals(0L, LiveSegmentMemoryCache.currentSizeBytes())
        assertFalse(VodMediaCache.isLiveChannelWarmedOrActive("ch_one"))

        assertEquals(
            2,
            cu.mitvplus.raat.ui.screens.VodSubtitleSupport.resolveVodLoadRetryCount(
                isLiveTarget = true,
                isYouTubeVod = false,
                hasBackupMirrors = true
            )
        )
    }

    @Test
    fun `canonicalSegmentKey strips volatile auth tokens while preserving segment timestamps`() {
        val seg1 = "https://cdn.example.com/live/ch1/chunk.ts?ts=1700001000&token=abc&sign2=xyz&start_moment=111"
        val seg2 = "https://cdn.example.com/live/ch1/chunk.ts?ts=1700001006&token=def&sign2=uvw&start_moment=222"
        val seg1OtherMirror = "https://cdn2.example.com/live/ch1/chunk.ts?ts=1700001000&token=ghi&expires=999"

        val k1 = LiveSegmentMemoryCache.canonicalKey(seg1)
        val k2 = LiveSegmentMemoryCache.canonicalKey(seg2)
        val k1Mirror = LiveSegmentMemoryCache.canonicalKey(seg1OtherMirror)

        assertEquals(k1, k1Mirror)
        assertFalse("Segments with distinct ts timestamps must not collide", k1 == k2)
    }

    @Test
    fun `clearAllMediaCachesOnExit deletes only vod and live media caches while preserving all image caches and catalog files`() {
        // 1. Touch real SimpleCaches (VOD + Live) and in-memory live segment cache
        VodMediaCache.getOrCreateCache(context)
        VodMediaCache.getOrCreateLiveCache(context)
        LiveSegmentMemoryCache.put(
            "https://edge.example.com/live/ch1/seg_1.ts",
            ByteArray(1024) { 0x42 }
        )
        assertTrue(LiveSegmentMemoryCache.currentSizeBytes() > 0L)

        val vodDir = File(context.cacheDir, VodMediaCache.VOD_CACHE_DIR_NAME).apply { mkdirs() }
        val legacyVodDir = File(context.cacheDir, "vod_media_cache").apply { mkdirs() }
        val liveDir = File(context.cacheDir, VodMediaCache.LIVE_CACHE_DIR_NAME).apply { mkdirs() }
        val tempFrag = File(context.cacheDir, "mv_frag_12345.tmp").apply { writeText("frag") }

        // 2. Create Coil image_cache + PosterRescueResolver + Catalog files that MUST survive exit
        val imageCacheDir = File(context.cacheDir, "image_cache").apply { mkdirs() }
        val coilEntry = File(imageCacheDir, "poster_thumb_1.0").apply { writeText("jpeg-bytes") }
        val posterRescueDir = File(context.filesDir, "poster_rescue_cache").apply { mkdirs() }
        val rescueIndex = File(posterRescueDir, "poster_index.json").apply { writeText("{}") }
        val catalogFile = File(context.filesDir, "youtube_feed_cache_v1.json").apply { writeText("{}") }

        assertTrue(vodDir.exists())
        assertTrue(legacyVodDir.exists())
        assertTrue(liveDir.exists())
        assertTrue(tempFrag.exists())

        // 3. Clear media caches on exit
        VodMediaCache.clearAllMediaCachesOnExit(context)

        assertFalse("VOD cache dir must be deleted on exit", vodDir.exists())
        assertFalse("Legacy VOD cache dir must be deleted on exit", legacyVodDir.exists())
        assertFalse("Live cache dir must be deleted on exit", liveDir.exists())
        assertFalse("Temp mv_frag files must be deleted on exit", tempFrag.exists())
        assertEquals(0L, LiveSegmentMemoryCache.currentSizeBytes())

        // Images and catalog metadata must stay intact!
        assertTrue("Coil image_cache must be preserved on exit", coilEntry.exists())
        assertTrue("Poster rescue cache must be preserved on exit", rescueIndex.exists())
        assertTrue("Catalog metadata files must be preserved on exit", catalogFile.exists())

        // 4. Orphaned startup cleanup removes leftover media dirs without touching images
        vodDir.mkdirs()
        liveDir.mkdirs()
        VodMediaCache.cleanupOrphanedMediaCachesOnStartup(context)
        assertFalse(vodDir.exists())
        assertFalse(liveDir.exists())
        assertTrue(coilEntry.exists())
    }

    @Test
    fun `live data source factory wraps single-url hls channels caches ts segments and never caches m3u8 playlists`() {
        val playlistUrl = "https://live.example.com/channels/telemundo51/index.m3u8?token=abc"
        val segmentUrl = "https://live.example.com/channels/telemundo51/seg_101.ts?token=abc"
        val playlistBytes = "#EXTM3U\n#EXTINF:6.0,\nseg_101.ts\n".toByteArray()
        val segmentBytes = ByteArray(2048) { idx -> ((idx * 13 + 5) and 0xFF).toByte() }
        var segmentFetches = 0
        var playlistFetches = 0

        val rawFactory = object : HttpDataSource.Factory {
            override fun createDataSource(): HttpDataSource = object : BaseDataSource(true), HttpDataSource {
                private var payload: ByteArray = ByteArray(0)
                private var pos = 0
                private var currentUri: Uri? = null

                override fun open(dataSpec: DataSpec): Long {
                    currentUri = dataSpec.uri
                    pos = 0
                    payload = if (dataSpec.uri.toString().contains(".m3u8")) {
                        playlistFetches++
                        playlistBytes
                    } else {
                        segmentFetches++
                        segmentBytes
                    }
                    transferInitializing(dataSpec)
                    transferStarted(dataSpec)
                    return payload.size.toLong()
                }

                override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                    if (length == 0) return 0
                    if (pos >= payload.size) return C.RESULT_END_OF_INPUT
                    val count = minOf(length, payload.size - pos)
                    System.arraycopy(payload, pos, buffer, offset, count)
                    pos += count
                    bytesTransferred(count)
                    return count
                }

                override fun getUri(): Uri? = currentUri
                override fun close() {
                    currentUri = null
                }
                override fun getResponseCode(): Int = 200
                override fun getResponseHeaders(): Map<String, List<String>> = emptyMap()
                override fun setRequestProperty(name: String, value: String) = Unit
                override fun clearRequestProperty(name: String) = Unit
                override fun clearAllRequestProperties() = Unit
            }

            override fun setDefaultRequestProperties(defaultRequestProperties: Map<String, String>): HttpDataSource.Factory = this
        }

        val liveFactory = VodMediaCache.buildLiveDataSourceFactory(
            context = context,
            rawHttpDataSourceFactory = rawFactory,
            fallbackFactory = rawFactory,
            targetUrl = playlistUrl,
            isHls = true,
            backupMirrors = emptyList(),
            resilientHttpClient = OkHttpClient(),
            userAgent = "MiTVPlus-Test"
        )

        fun readAll(url: String): ByteArray {
            val ds = liveFactory.createDataSource()
            ds.open(DataSpec(Uri.parse(url)))
            val out = ByteArrayOutputStream()
            val buf = ByteArray(512)
            while (true) {
                val n = ds.read(buf, 0, buf.size)
                if (n == C.RESULT_END_OF_INPUT) break
                out.write(buf, 0, n)
            }
            ds.close()
            return out.toByteArray()
        }

        // Playlist (.m3u8) must ALWAYS bypass disk/memory segment cache and hit network every time
        assertArrayEquals(playlistBytes, readAll(playlistUrl))
        assertArrayEquals(playlistBytes, readAll(playlistUrl))
        assertEquals(2, playlistFetches)

        // TS segment (.ts) hits network once, then serves identically from live_media_cache_v1 without re-fetching
        assertArrayEquals(segmentBytes, readAll(segmentUrl))
        assertArrayEquals(segmentBytes, readAll(segmentUrl))
        assertEquals(1, segmentFetches)
        assertTrue((VodMediaCache.getOrCreateLiveCache(context)?.cacheSpace ?: 0L) >= segmentBytes.size.toLong())
    }

    @Test
    fun `youtube feed cache roundtrips subscribed videos cleanly and excludes unsubscribed channels`() {
        val tempFilesDir = File(context.cacheDir, "yt_cache_test_${System.currentTimeMillis()}").apply {
            mkdirs()
        }
        try {
            val videos = listOf(
                YouTubeVideoItem(
                    videoId = "vid_sub_1",
                    title = "Noticia de Hoy",
                    channelId = "UC_NEWS",
                    channelName = "Noticias Hoy",
                    channelHandle = "@noticiashoy",
                    thumbnailUrl = "https://i.ytimg.com/vi/vid_sub_1/hqdefault.jpg",
                    durationSeconds = 420,
                    publishedText = "2026-12-18",
                    publishedTimestampMs = 1_797_552_000_000L,
                    isLive = false
                ),
                YouTubeVideoItem(
                    videoId = "vid_unsub_2",
                    title = "Otro Canal",
                    channelId = "UC_OTHER",
                    channelName = "Otro Canal",
                    channelHandle = "@otro",
                    thumbnailUrl = "https://i.ytimg.com/vi/vid_unsub_2/hqdefault.jpg",
                    durationSeconds = 300,
                    publishedText = "2026-12-18",
                    publishedTimestampMs = 1_797_551_000_000L
                )
            )
            CatalogDiskCache.writeYouTubeFeedCache(tempFilesDir, videos, nowMs = 1_797_552_500_000L)
            val snap = CatalogDiskCache.readYouTubeFeedCache(tempFilesDir)
            assertEquals(2, snap.videos.size)

            val subs = listOf(
                YouTubeChannelSubscription(
                    channelId = "UC_NEWS",
                    handle = "@noticiashoy",
                    name = "Noticias Hoy"
                )
            )
            val filtered = CatalogDiskCache.filterYouTubeVideosForSubscriptions(snap.videos, subs)
            assertEquals(listOf("vid_sub_1"), filtered.map { it.videoId })
        } finally {
            tempFilesDir.deleteRecursively()
        }
    }

    @Test
    fun `live hls manifest emits trailing segment prefetch targets widens long windows to 20s and preloads live cache`() {
        val basePlaylistUrl = "https://edge1.example.com/live/telecinco/index.m3u8?token=tok1"
        val playlistText = buildString {
            appendLine("#EXTM3U")
            appendLine("#EXT-X-VERSION:3")
            appendLine("#EXT-X-TARGETDURATION:6")
            appendLine("#EXT-X-MEDIA-SEQUENCE:900")
            for (i in 1..10) {
                appendLine("#EXTINF:6.0,")
                appendLine("seg_90$i.ts?token=tok1")
            }
        }
        val processed = LiveHlsBufferInterceptor.normalizeLiveManifest(
            rawManifest = playlistText,
            streamKey = "starlink_telecinco_test",
            baseUrl = okhttp3.HttpUrl.Companion.run { basePlaylistUrl.toHttpUrlOrNull() }
        )

        val match = Regex("""#EXT-X-START:TIME-OFFSET=-(\d+(?:\.\d+)?)""").find(processed.manifestText)
        assertTrue(match != null)
        val offsetSec = match!!.groupValues[1].toDouble()
        assertTrue("Expected 20s cushion for 60s window, got $offsetSec", offsetSec in 18.0..20.1)

        assertEquals(
            listOf(
                "https://edge1.example.com/live/telecinco/seg_908.ts?token=tok1",
                "https://edge1.example.com/live/telecinco/seg_909.ts?token=tok1",
                "https://edge1.example.com/live/telecinco/seg_9010.ts?token=tok1"
            ),
            processed.prefetchTargets
        )

        val segBytes = ByteArray(1536) { idx -> ((idx * 7 + 11) and 0xFF).toByte() }
        var networkHits = 0
        val rawFactory = object : HttpDataSource.Factory {
            override fun createDataSource(): HttpDataSource = object : BaseDataSource(true), HttpDataSource {
                private var pos = 0
                private var uri: Uri? = null
                override fun open(dataSpec: DataSpec): Long {
                    uri = dataSpec.uri
                    pos = 0
                    networkHits++
                    transferInitializing(dataSpec)
                    transferStarted(dataSpec)
                    return segBytes.size.toLong()
                }
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                    if (length == 0) return 0
                    if (pos >= segBytes.size) return C.RESULT_END_OF_INPUT
                    val count = minOf(length, segBytes.size - pos)
                    System.arraycopy(segBytes, pos, buffer, offset, count)
                    pos += count
                    bytesTransferred(count)
                    return count
                }
                override fun getUri(): Uri? = uri
                override fun close() { uri = null }
                override fun getResponseCode(): Int = 200
                override fun getResponseHeaders(): Map<String, List<String>> = emptyMap()
                override fun setRequestProperty(name: String, value: String) = Unit
                override fun clearRequestProperty(name: String) = Unit
                override fun clearAllRequestProperties() = Unit
            }
            override fun setDefaultRequestProperties(defaultRequestProperties: Map<String, String>): HttpDataSource.Factory = this
        }

        val liveFactory = VodMediaCache.buildLiveDataSourceFactory(
            context = context,
            rawHttpDataSourceFactory = rawFactory,
            fallbackFactory = rawFactory,
            targetUrl = basePlaylistUrl,
            isHls = true,
            resilientHttpClient = OkHttpClient(),
            userAgent = "MiTVPlus-Test"
        )

        VodMediaCache.prefetchLiveSegmentsAsync(
            context = context,
            segmentUrls = processed.prefetchTargets,
            liveDataSourceFactory = liveFactory
        )

        val deadline = System.currentTimeMillis() + 3_000L
        while (networkHits < 3 && System.currentTimeMillis() < deadline) {
            Thread.sleep(40L)
        }
        assertEquals(3, networkHits)

        // Reading prefetched segment immediately hits disk/memory cache without any extra network fetch
        val ds = liveFactory.createDataSource()
        ds.open(DataSpec(Uri.parse(processed.prefetchTargets.last())))
        val out = ByteArrayOutputStream()
        val buf = ByteArray(512)
        while (true) {
            val n = ds.read(buf, 0, buf.size)
            if (n == C.RESULT_END_OF_INPUT) break
            out.write(buf, 0, n)
        }
        ds.close()
        assertArrayEquals(segBytes, out.toByteArray())
        assertEquals(3, networkHits)
    }
}
