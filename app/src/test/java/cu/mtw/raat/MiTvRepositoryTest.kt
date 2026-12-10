package cu.mtw.raat

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import cu.mtw.raat.data.repository.ChannelRepository
import cu.mtw.raat.player.MiTvPlayerManager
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
    val expectedCubanTopIds = listOf(
      "cubavision",
      "telerebelde",
      "multivision",
      "canal_caribe",
      "cubavision_internacional",
    )
    assertEquals(expectedCubanTopIds, priority.take(5).map { it.id })
    priority.take(5).forEach { ch ->
      assertTrue("${ch.id} should be hero priority", ch.isPriority && ch.isHeroPriority)
      assertTrue("${ch.id} should be web embed", ch.isWebEmbed)
      assertTrue("${ch.id} should use teveo.cu embed", ch.url.startsWith("https://teveo.cu/live/video/"))
      assertTrue("${ch.id} should have logoUrl", ch.logoUrl.isNotBlank())
    }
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

  @Test
  fun `ui strings exclude m3u, iptv, and package references`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val uiTexts = listOf(
      context.getString(R.string.disclaimer_p1),
      context.getString(R.string.disclaimer_p2),
      context.getString(R.string.disclaimer_p3),
      context.getString(R.string.error_loading_catalog),
      context.getString(R.string.contact_facebook),
    ).joinToString(" ").lowercase()

    assertFalse(uiTexts.contains("m3u"))
    assertFalse(uiTexts.contains("iptv"))
    assertFalse(uiTexts.contains("cu.mtw.raat"))
    assertEquals("Facebook", context.getString(R.string.contact_facebook))
  }

  @Test
  fun `network quality defaults to auto on wifi and data saver on mobile data`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = ChannelRepository(context)
    val manager = MiTvPlayerManager(context, repo.okHttpClient, repo)
    try {
      assertEquals(ChannelRepository.QUALITY_AUTO, manager.recommendedQualityForNetwork(isMobile = false))
      assertEquals(ChannelRepository.QUALITY_DATA_SAVER, manager.recommendedQualityForNetwork(isMobile = true))
    } finally {
      manager.release()
    }
  }

  @Test
  fun `recently added international channels use wikimedia commons logos`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = ChannelRepository(context)
    val priorityById = repo.getPriorityChannels().associateBy { it.id }

    listOf("dw", "venevision", "azteca", "revry_latinx", "rt", "ewtn").forEach { id ->
      val channel = priorityById[id]
      assertTrue("Channel $id must exist", channel != null)
      assertTrue(
        "Channel $id logoUrl must point to upload.wikimedia.org, got: ${channel?.logoUrl}",
        channel!!.logoUrl.startsWith("https://upload.wikimedia.org/"),
      )
    }
  }

  @Test
  fun `popular section strings and filter tab use Populares`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    assertEquals("Populares", context.getString(R.string.priority_section_title))
    assertEquals("Populares", cu.mtw.raat.data.model.ChannelFilterTab.PRIORITY.label)
  }

  @Test
  fun `m3u parser extracts country from tvg-id and normalizes category to Spanish`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = ChannelRepository(context)

    val sampleM3u = """
      #EXTM3U
      #EXTINF:-1 tvg-id="7TV.es@Andalucia" tvg-logo="https://example.com/7tv.png" group-title="News",7TV Andalucía
      https://example.com/7tv.m3u8
      #EXTINF:-1 tvg-id="5tv.ar@SD" group-title="Sports",5TV Deportes
      https://example.com/5tv.m3u8
      #EXTINF:-1 tvg-id="CineMix.mx@HD" group-title="Movies;Series",Cine Mix
      https://example.com/cinemix.m3u8
    """.trimIndent()

    val parsed = repo.parseM3u(sampleM3u)
    assertEquals(3, parsed.size)

    assertEquals("España", parsed[0].country)
    assertEquals("Noticias", parsed[0].category)

    assertEquals("Argentina", parsed[1].country)
    assertEquals("Deportes", parsed[1].category)

    assertEquals("México", parsed[2].country)
    assertEquals("Cine y Series", parsed[2].category)
  }

  @Test
  fun `extra playlist parsing fixes names, classifies Colombia and regional channels, and excludes nsfw`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = ChannelRepository(context)

    val sampleExtra = """
      #EXTM3U
      #EXTINF:-1,Canal Caracol
      http://181.78.211.244:8005/caracol/index.m3u8
      #EXTINF:-1,Win
      http://181.78.211.244:8005/win/index.m3u8
      #EXTINF:-1,De PelŦcula
      http://181.78.211.244:8005/depelicula/index.m3u8
      #EXTINF:-1,TV Perœ
      http://181.78.211.244:8005/tvperu/index.m3u8
      #EXTINF:-1,Gamavisiðn
      http://181.78.211.244:8005/gamavision/index.m3u8
      #EXTINF:-1,ATV
      http://181.78.211.244:8005/atv/index.m3u8
      #EXTINF:-1,Sextreme
      http://181.78.211.244:8005/sextreme/index.m3u8
    """.trimIndent()

    val parsed = repo.parseM3u(
      rawText = sampleExtra,
      allowHttp = true,
      isExtraServer = true,
    )

    assertEquals(6, parsed.size)
    assertFalse(parsed.any { it.name.contains("Sextreme", ignoreCase = true) })

    val caracol = parsed.first { it.name == "Canal Caracol" }
    assertEquals("Colombia", caracol.country)
    assertTrue(caracol.logoUrl.startsWith("https://upload.wikimedia.org/"))

    val win = parsed.first { it.name == "Win" }
    assertEquals("Colombia", win.country)
    assertEquals("Deportes", win.category)

    val dePelicula = parsed.first { it.name == "De Película" }
    assertEquals("México", dePelicula.country)
    assertEquals("Cine y Series", dePelicula.category)

    val tvPeru = parsed.first { it.name == "TV Perú" }
    assertEquals("Perú", tvPeru.country)
    assertEquals("Público", tvPeru.category)

    val gamavision = parsed.first { it.name == "Gamavisión" }
    assertEquals("Ecuador", gamavision.country)

    val atv = parsed.first { it.name == "ATV" }
    assertEquals("Perú", atv.country)
  }
}

