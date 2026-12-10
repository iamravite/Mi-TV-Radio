package cu.mrw.raat

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import cu.mrw.raat.data.repository.RadioRepository
import cu.mrw.raat.notifications.InAppStyle
import cu.mrw.raat.notifications.PanelMessageType
import cu.mrw.raat.notifications.SoundProfile
import cu.mrw.raat.notifications.parseFlexibleTimestampMs
import cu.mrw.raat.notifications.parseInAppMessageFromFirestore
import cu.mrw.raat.notifications.parsePanelMessageFromMap
import cu.mrw.raat.notifications.parseRemoteUpdateConfig
import cu.mrw.raat.notifications.shouldShowRemoteUpdate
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
  fun `priority cuban radio stations contain national and provincial icecast streams without icrt, with bundled logos, and none blocked`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = RadioRepository(context)
    val priority = repo.getPriorityStations()

    val expectedUrls = listOf(
      "https://icecast.teveo.cu/kHKL7tWd",
      "https://icecast.teveo.cu/zrXXWK9F",
      "https://icecast.teveo.cu/b3jbfThq",
      "https://icecast.teveo.cu/XjfW7qWN",
      "https://icecast.teveo.cu/3MCwWg3V",
      "https://icecast.teveo.cu/9Rnrbjzq",
      "https://icecast.teveo.cu/Nbtz7HT3",
      "https://icecast.teveo.cu/XRHCz9jx",
      "https://icecast.teveo.cu/Jdq3Rbrg",
      "https://icecast.teveo.cu/McW3fLhs",
      "https://icecast.teveo.cu/ngcdcV3k",
      "https://icecast.teveo.cu/9HzjRcjX",
      "https://icecast.teveo.cu/g73XCjCH",
      "https://icecast.teveo.cu/Rsrm7P9h",
      "https://icecast.teveo.cu/LsxKNz7b",
      "https://icecast.teveo.cu/CL7jRXqn",
      "https://icecast.teveo.cu/TsxMM94R",
      "https://icecast.teveo.cu/NqWrgw7j",
      "https://icecast.teveo.cu/F9tgnJVT",
      "https://icecast.teveo.cu/j99xztkT",
      "https://icecast.teveo.cu/P77NJX4X",
      "https://icecast.teveo.cu/hmVcdgM7",
      "https://icecast.teveo.cu/7hdNcTbM",
      "https://icecast.teveo.cu/C9vVPN7h",
      "https://icecast.teveo.cu/Csb3zdfv",
      "https://icecast.teveo.cu/dXhtHs4P",
    )

    assertEquals(26, priority.size)
    assertEquals(expectedUrls, priority.map { it.url })
    assertEquals(priority.size, priority.map { it.id }.toSet().size)
    assertEquals(priority.size, priority.map { it.url.lowercase() }.toSet().size)
    priority.forEach { station ->
      assertTrue("${station.id} must be priority", station.isPriority)
      assertTrue("${station.id} must have logoUrl", station.logoUrl.isNotBlank())
      assertNotNull("${station.id} must have bundled localLogoResId", station.localLogoResId)
      assertFalse("${station.id} stream URL must not contain icrt", station.url.contains("icrt", ignoreCase = true))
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
    assertEquals("España", stations[0].country)
    assertEquals("Noticias", stations[0].category)
  }

  @Test
  fun `parses panel fcm payload, in_app_messages, and remote update config for Mi Radio`() {
    val now = parseFlexibleTimestampMs("2026-12-03T12:00:00Z")!!
    val msg = parsePanelMessageFromMap(
      data = mapOf(
        "message_id" to "radio_notice_1",
        "tipo" to "in_app",
        "in_app_estilo" to "Banner Superior",
        "titulo" to "<b>Nueva Emisora</b>",
        "cuerpo" to "Escucha en vivo<br>Audio HD",
        "sonido" to "suave",
        "pantalla_destino" to "emisora",
        "parametro_id" to "radio_rebelde_fm",
        "expires_at" to "2026-12-04T12:00:00Z",
      ),
      fallbackTitle = "Mi Radio",
      nowMs = now,
    )
    assertNotNull(msg)
    assertEquals("radio_notice_1", msg?.id)
    assertEquals(PanelMessageType.IN_APP, msg?.tipo)
    assertEquals(InAppStyle.TOP_BANNER, msg?.inAppStyle)
    assertEquals(SoundProfile.SOFT, msg?.soundProfile)
    assertEquals("Nueva Emisora", msg?.titulo)
    assertEquals("Escucha en vivo\nAudio HD", msg?.cuerpo)

    val firestoreDoc = parseInAppMessageFromFirestore(
      docId = "radio_fs_1",
      data = mapOf(
        "active" to true,
        "topic" to "cu.mrw.raat",
        "titulo" to "Aviso Radio",
        "cuerpo" to "Activo ahora",
        "scheduled_at" to "2026-12-03T11:00:00Z",
        "expires_at" to "2026-12-05T11:00:00Z",
      ),
      targetTopics = setOf("global", "cu.mrw.raat"),
      fallbackTitle = "Mi Radio",
      nowMs = now,
    )
    assertNotNull(firestoreDoc)

    val update = parseRemoteUpdateConfig(
      data = mapOf(
        "version_code" to "261205",
        "apklis_url" to "https://apklis.cu/application/cu.mrw.raat",
        "notas" to "Audio optimizado",
        "obligatoria" to false,
      ),
      defaultApklisUrl = "https://apklis.cu/application/cu.mrw.raat",
    )
    assertTrue(shouldShowRemoteUpdate(update, 261203))
    assertFalse(update!!.obligatoria)
  }

  @Test
  fun `radio reloj and radio musical nacional use verified wikimedia commons logo urls`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = RadioRepository(context)
    val byId = repo.getPriorityStations().associateBy { it.id }

    val reloj = byId["radio_reloj"]
    val cmbf = byId["radio_musical_nacional"]
    assertNotNull(reloj)
    assertNotNull(cmbf)
    assertEquals("https://upload.wikimedia.org/wikipedia/commons/c/c7/Radio_Reloj.png", reloj?.logoUrl)
    assertEquals("https://upload.wikimedia.org/wikipedia/commons/7/70/Cmbf_LOGO.jpg", cmbf?.logoUrl)
  }

  @Test
  fun `sleep timer starts and cancels cleanly on player manager`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = RadioRepository(context)
    val manager = cu.mrw.raat.player.MiRadioPlayerManager(context, repo.okHttpClient)
    try {
      manager.startSleepTimer(15)
      assertEquals(15 * 60, manager.state.value.sleepTimerRemainingSec)
      manager.cancelSleepTimer()
      assertEquals(null, manager.state.value.sleepTimerRemainingSec)
    } finally {
      manager.release()
    }
  }

  @Test
  fun `popular section strings and filter tab use Populares`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    assertEquals("Populares", context.getString(R.string.priority_section_title))
    assertEquals("Populares", cu.mrw.raat.data.model.StationFilterTab.PRIORITY.label)
  }

  @Test
  fun `radio catalog classifier normalizes countries, categories, and iso codes`() {
    val classifier = cu.mrw.raat.data.repository.RadioCatalogClassifier
    assertEquals("Colombia", classifier.normalizeCountry("Colombia", "co"))
    assertEquals("España", classifier.normalizeCountry("Spain", ""))
    assertEquals("Estados Unidos", classifier.normalizeCountry("The United States Of America", "US"))
    assertEquals("Internacional", classifier.normalizeCountry("", ""))

    assertEquals("CO", classifier.countryCodeForSpanishName("Colombia"))
    assertEquals("ES", classifier.countryCodeForSpanishName("España"))
    assertEquals(null, classifier.countryCodeForSpanishName("Desconocido"))

    assertEquals("Noticias", classifier.normalizeCategoryFromTags("news,talk,actualidad"))
    assertEquals("Deportes", classifier.normalizeCategoryFromTags("deportes,futbol"))
    assertEquals("Música", classifier.normalizeCategoryFromTags("salsa,tropical,latin"))
    assertEquals("General", classifier.normalizeCategoryFromTags(""))

    val sampleStation = cu.mrw.raat.data.model.RadioStation(
      id = "cmbf",
      name = "CMBF",
      url = "https://example.com/cmbf",
      country = "Cuba",
      tags = "clasica,instrumental",
      category = "Cultura • Música Clásica",
    )
    assertEquals("Clásica", classifier.primaryCategory(sampleStation))
  }
}
