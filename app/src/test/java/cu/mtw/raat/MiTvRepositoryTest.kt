package cu.mtw.raat

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import cu.mtw.raat.data.repository.ChannelRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MiTvRepositoryTest {

  @Test
  fun `app name and priority channels match requirements without radio or marti`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    assertEquals("Mi TV", context.getString(R.string.app_name))

    val repo = ChannelRepository(context)
    val priority = repo.getPriorityChannels()
    assertTrue(priority.any { it.name == "Telemundo" })
    assertTrue(priority.any { it.name == "Univisión" })
    assertTrue(priority.any { it.name == "CNN en Español" })

    val allNamesAndUrls = priority.flatMap { ch ->
      listOf(ch.name.lowercase(), ch.url.lowercase()) +
        ch.subChannels.flatMap { sub -> listOf(sub.name.lowercase(), sub.url.lowercase()) }
    }
    assertFalse(allNamesAndUrls.any { it.contains("marti") || it.contains("martí") || it.contains("radio") })
  }

  @Test
  fun `m3u parser excludes http, radio, and marti channels`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = ChannelRepository(context)

    val sampleM3u = """
      #EXTM3U
      #EXTINF:-1 tvg-logo="https://example.com/1.png" group-title="News",Canal Cubano
      https://example.com/live/cubano.m3u8
      #EXTINF:-1 tvg-logo="https://example.com/2.png" group-title="News",TV Martí
      https://ocb-ingest.akamaized.net/hls/live/2037032-b/tvmc01/playlist.m3u8
      #EXTINF:-1 tvg-logo="https://example.com/3.png" group-title="Radio",Radio Havana
      https://example.com/stream.mp3
      #EXTINF:-1 tvg-logo="https://example.com/4.png",Canal Inseguro
      http://example.com/insecure.m3u8
    """.trimIndent()

    val parsed = repo.parseM3u(sampleM3u)
    assertEquals(1, parsed.size)
    assertEquals("Canal Cubano", parsed.first().name)
  }
}
