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
import cu.mitvplus.raat.data.portal.VodMediaCache
import cu.mitvplus.raat.data.youtube.YouTubeChannelSubscription
import cu.mitvplus.raat.data.youtube.YouTubeVideoItem
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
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
    }

    @Test
    fun `generous session vod media cache ceilings are configured per variant`() {
        assertTrue("Mobile VOD cache cap must be generous (>= 256 MB)", VodMediaCache.VOD_CACHE_CAP_BYTES_MOBILE >= 256L * 1024L * 1024L)
        assertTrue("Fire TV VOD cache cap must be generous (>= 256 MB)", VodMediaCache.VOD_CACHE_CAP_BYTES_TV >= 256L * 1024L * 1024L)
        assertEquals(
            if (BuildConfig.IS_MOBILE) VodMediaCache.VOD_CACHE_CAP_BYTES_MOBILE else VodMediaCache.VOD_CACHE_CAP_BYTES_TV,
            VodMediaCache.currentCombinedMediaCacheCapBytes()
        )
    }

    @Test
    fun `clearAllMediaCachesOnExit deletes vod media caches while preserving all image caches and catalog files`() {
        VodMediaCache.getOrCreateCache(context)

        val vodDir = File(context.cacheDir, VodMediaCache.VOD_CACHE_DIR_NAME).apply { mkdirs() }
        val legacyVodDir = File(context.cacheDir, "vod_media_cache").apply { mkdirs() }
        val tempFrag = File(context.cacheDir, "mv_frag_12345.tmp").apply { writeText("frag") }

        val imageCacheDir = File(context.cacheDir, "image_cache").apply { mkdirs() }
        val coilEntry = File(imageCacheDir, "poster_thumb_1.0").apply { writeText("jpeg-bytes") }
        val posterRescueDir = File(context.filesDir, "poster_rescue_cache").apply { mkdirs() }
        val rescueIndex = File(posterRescueDir, "poster_index.json").apply { writeText("{}") }
        val catalogFile = File(context.filesDir, "youtube_feed_cache_v1.json").apply { writeText("{}") }

        assertTrue(vodDir.exists())
        assertTrue(legacyVodDir.exists())
        assertTrue(tempFrag.exists())

        VodMediaCache.clearAllMediaCachesOnExit(context)

        assertFalse("VOD cache dir must be deleted on exit", vodDir.exists())
        assertFalse("Legacy VOD cache dir must be deleted on exit", legacyVodDir.exists())
        assertFalse("Temp mv_frag files must be deleted on exit", tempFrag.exists())

        assertTrue("Coil image_cache must be preserved on exit", coilEntry.exists())
        assertTrue("Poster rescue cache must be preserved on exit", rescueIndex.exists())
        assertTrue("Catalog metadata files must be preserved on exit", catalogFile.exists())

        vodDir.mkdirs()
        VodMediaCache.cleanupOrphanedMediaCachesOnStartup(context)
        assertFalse(vodDir.exists())
        assertTrue(coilEntry.exists())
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

}
