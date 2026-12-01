package cu.mtw.raat

import cu.mtw.raat.notifications.parseNtfyJsonEvent
import cu.mtw.raat.notifications.resolveSinceCursor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class NtfyPushParserTest {

  @Test
  fun `ignores ntfy open and keepalive events`() {
    assertNull(
      parseNtfyJsonEvent(
        """{"id":"abc","time":1700000,"event":"open","topic":"cu-mtw-raat"}""",
        "Mi TV",
      )
    )
    assertNull(
      parseNtfyJsonEvent(
        """{"id":"def","time":1700010,"event":"keepalive","topic":"cu-mtw-raat"}""",
        "Mi TV",
      )
    )
  }

  @Test
  fun `parses html title and body with embedded anchor link`() {
    val parsed = parseNtfyJsonEvent(
      """{"id":"msg1","time":1700020,"event":"message","topic":"cu-mtw-raat","title":"<b>Nuevo &amp; Destacado</b>","message":"<p>Mira la transmisión <a href=\"https://example.com/live\">aquí</a>.<br>Disponible ahora.</p>"}""",
      "Mi TV",
    )
    assertNotNull(parsed)
    assertEquals("msg1", parsed?.id)
    assertEquals(1700020L, parsed?.timestampSec)
    assertEquals("Nuevo & Destacado", parsed?.title)
    assertEquals("Mira la transmisión aquí.\nDisponible ahora.", parsed?.message)
    assertNull(parsed?.clickUrl)
    assertEquals("https://example.com/live", parsed?.linkUrl)
  }

  @Test
  fun `parses plain url and explicit click url`() {
    val parsed = parseNtfyJsonEvent(
      """{"id":"msg2","time":1700030,"event":"message","topic":"cu-mtw-raat","message":"Visita https://apklis.cu/application/cu.mtw.raat para actualizar.","click":"https://apklis.cu/application/cu.mtw.raat"}""",
      "Mi TV",
    )
    assertNotNull(parsed)
    assertEquals("Mi TV", parsed?.title)
    assertEquals(
      "Visita https://apklis.cu/application/cu.mtw.raat para actualizar.",
      parsed?.message,
    )
    assertEquals("https://apklis.cu/application/cu.mtw.raat", parsed?.clickUrl)
    assertEquals("https://apklis.cu/application/cu.mtw.raat", parsed?.linkUrl)
  }

  @Test
  fun `resolveSinceCursor prefers saved message id over timestamp`() {
    assertEquals("abc123", resolveSinceCursor("abc123", 1700000L))
    assertEquals("1700000", resolveSinceCursor(null, 1700000L))
    assertEquals("1700000", resolveSinceCursor("   ", 1700000L))
  }
}
