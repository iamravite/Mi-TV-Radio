package cu.mtw.raat

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import cu.mtw.raat.data.repository.FireTvChannelRepository
import cu.mtw.raat.player.FireTvPlayerManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class FireTvRepositoryTest {

  @Test
  fun `firetv catalog contains exact second html tv channels including youtube embeds and tv marti without radio`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    assertEquals("Mi TV", context.getString(R.string.app_name))

    val repo = FireTvChannelRepository(context)
    val all = repo.getAllZapChannels()
    val ids = all.map { it.id }.toSet()

    val expectedIds = setOf(
      "marti",
      "telemundo",
      "telemundo_miami",
      "univision",
      "univision_247",
      "cnn",
      "revry_latinx",
      "dw",
      "euronews",
      "rt",
      "caracol",
      "venevision",
      "azteca",
      "cubavision_internacional",
      "ewtn",
    )
    assertEquals(expectedIds, ids)

    val cubavisionIntl = all.first { it.id == "cubavision_internacional" }
    assertTrue(cubavisionIntl.inOtros)
    assertTrue(cubavisionIntl.isWebEmbed)
    assertEquals("https://teveo.cu/live/video/AKDdWvMTYzfsfnNJ/embed?auto=true", cubavisionIntl.embedUrl)
    assertFalse(ids.contains("cubavision"))
    assertFalse(ids.contains("telerebelde"))
    assertFalse(ids.contains("multivision"))
    assertFalse(ids.contains("canal_caribe"))

    val euronews = all.first { it.id == "euronews" }
    val caracol = all.first { it.id == "caracol" }
    assertTrue(euronews.isYouTube)
    assertEquals("O9mOtdZ-nSk", euronews.youtubeId)
    assertTrue(caracol.isYouTube)
    assertEquals("HyuGqSkoeJg", caracol.youtubeId)

    val allText = all.flatMap { listOf(it.name.lowercase(), it.url.lowercase()) }
    assertFalse(allText.any { it.contains("radio") || it.contains("spa.m3u") })
    assertEquals("marti", repo.getInitialChannel().id)
  }

  @Test
  fun `firetv ui strings exclude m3u, iptv, and package references`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val uiTexts = listOf(
      context.getString(R.string.disclaimer_p1),
      context.getString(R.string.disclaimer_p2),
      context.getString(R.string.disclaimer_p3),
      context.getString(R.string.remote_hint),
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
    val repo = FireTvChannelRepository(context)
    val manager = FireTvPlayerManager(context, repo.okHttpClient, repo)
    try {
      assertEquals(FireTvChannelRepository.QUALITY_AUTO, manager.recommendedQualityForNetwork(isMobile = false))
      assertEquals(FireTvChannelRepository.QUALITY_DATA_SAVER, manager.recommendedQualityForNetwork(isMobile = true))
    } finally {
      manager.release()
    }
  }
}
