package cu.mrw.raat

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import cu.mrw.raat.data.repository.RadioRepository
import cu.mrw.raat.notifications.parseNtfyJsonEvent
import cu.mrw.raat.notifications.resolveSinceCursor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MiRadioRepositoryTest {

  @Test
  fun `priority cuban radio stations contain all 10 icecast streams with logos and none blocked`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = RadioRepository(context)
    val priority = repo.getPriorityStations()

    val expectedUrls = listOf(
      "https://icecast.teveo.cu/kHKL7tWd",
      "https://icecast.teveo.cu/zrXXWK9F",
      "https://icecast.teveo.cu/XjfW7qWN",
      "https://icecast.teveo.cu/3MCwWg3V",
      "https://icecast.teveo.cu/9Rnrbjzq",
      "https://icecast.teveo.cu/Nbtz7HT3",
      "https://icecast.teveo.cu/XRHCz9jx",
      "https://icecast.teveo.cu/hmVcdgM7",
      "https://icecast.teveo.cu/Jdq3Rbrg",
      "https://icecast.teveo.cu/McW3fLhs",
    )

    assertEquals(10, priority.size)
    assertEquals(expectedUrls, priority.map { it.url })
    priority.forEach { station ->
      assertTrue("${station.id} must be priority", station.isPriority)
      assertTrue("${station.id} must have logoUrl", station.logoUrl.isNotBlank())
      assertFalse("${station.id} must not be blocked", RadioRepository.isBlockedStation(station.name, station.url))
    }
  }

  @Test
  fun `blocks radio marti variants regardless of accents`() {
    assertTrue(RadioRepository.isBlockedStation("Radio Martí 1180 AM"))
    assertTrue(RadioRepository.isBlockedStation("Radio Marti Live"))
    assertTrue(RadioRepository.isBlockedStation("Emisora Martí", "https://stream.example.com/live"))
    assertTrue(RadioRepository.isBlockedStation("Noticias", "https://ocb-ingest.example.com/audio.mp3"))
    assertFalse(RadioRepository.isBlockedStation("Radio Rebelde Cuba"))
    assertFalse(RadioRepository.isBlockedStation("Cadena SER España"))
  }

  @Test
  fun `parses radio-browser json, filters blocked stations, and avoids priority duplicates`() {
    val json = """
      [
        {"stationuuid":"1","name":"Radio Martí","url_resolved":"https://example.com/m.mp3","url":"https://example.com/m.mp3","favicon":"","country":"USA"},
        {"stationuuid":"2","name":"Radio Habana Cuba","url_resolved":"https://icecast.teveo.cu/McW3fLhs","url":"https://icecast.teveo.cu/McW3fLhs","favicon":"https://example.com/rhc.png","country":"Cuba","tags":"news"},
        {"stationuuid":"3","name":"Cadena SER","url_resolved":"https://example.com/ser.mp3","url":"https://example.com/ser.mp3","favicon":"https://example.com/ser.png","country":"Spain","tags":"news"},
        {"stationuuid":"4","name":"No URL","url_resolved":"","url":""}
      ]
    """.trimIndent()

    val stations = RadioRepository.parseStationsJson(
      json,
      excludedPriorityUrls = setOf("https://icecast.teveo.cu/mcw3flhs"),
    )
    assertEquals(1, stations.size)
    assertEquals("Cadena SER", stations[0].name)
    assertEquals("https://example.com/ser.mp3", stations[0].url)
    assertEquals("Spain", stations[0].country)
  }

  @Test
  fun `parses ntfy json html and prefers saved id cursor`() {
    val event = parseNtfyJsonEvent(
      """{"id":"r123","time":1700050,"event":"message","topic":"cu-mrw-raat","title":"<b>Nueva Emisora</b>","message":"Escucha <a href=\"https://apklis.cu/application/cu.mrw.raat\">aquí</a><br>En vivo"}""",
      "Mi Radio",
    )
    assertNotNull(event)
    assertEquals("r123", event?.id)
    assertEquals("Nueva Emisora", event?.title)
    assertEquals("Escucha aquí\nEn vivo", event?.message)
    assertEquals("https://apklis.cu/application/cu.mrw.raat", event?.linkUrl)
    assertEquals("r123", resolveSinceCursor(event?.id, 1700000L))
  }
}
