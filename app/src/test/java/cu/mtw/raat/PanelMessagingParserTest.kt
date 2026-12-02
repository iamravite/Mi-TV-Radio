package cu.mtw.raat

import cu.mtw.raat.notifications.ContactType
import cu.mtw.raat.notifications.InAppStyle
import cu.mtw.raat.notifications.PanelMessageType
import cu.mtw.raat.notifications.SoundProfile
import cu.mtw.raat.notifications.formatCountdownRemaining
import cu.mtw.raat.notifications.parsePanelMessageFromFirestore
import cu.mtw.raat.notifications.parsePanelMessageFromJson
import cu.mtw.raat.notifications.parsePanelMessageFromMap
import cu.mtw.raat.notifications.parseRemoteUpdateConfig
import cu.mtw.raat.notifications.resolveContactUri
import cu.mtw.raat.notifications.shouldShowRemoteUpdate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PanelMessagingParserTest {

  @Test
  fun `parses rich fcm payload with html, images, actions, poll, stars, and countdown`() {
    val now = 1_700_000_000_000L
    val payload = mapOf(
      "message_id" to "msg_2026_01",
      "tipo" to "in_app",
      "in_app_estilo" to "Encuesta",
      "titulo" to "<b>Gran Estreno</b> &amp; Encuesta",
      "cuerpo" to "Mira el nuevo canal.<br>¿Cuál prefieres?",
      "imagenes_urls" to "https://example.com/a.jpg, https://example.com/b.png",
      "sonido" to "alerta",
      "web_url" to "https://apklis.cu/application/cu.mtw.raat",
      "correo" to "soporte@example.com",
      "contacto_directo" to "+53 55551234",
      "tipo_contacto" to "whatsapp",
      "texto_copiar" to "PROMO2026",
      "permitir_respuesta" to "true",
      "pantalla_destino" to "canal",
      "parametro_id" to "cubavision",
      "encuesta_pregunta" to "¿Te gusta la nueva guía?",
      "opcion_1" to "Mucho",
      "opcion_2" to "Regular",
      "opcion_3" to "Mejorar",
      "pedir_estrellas" to "true",
      "countdown_timestamp" to (now + 90_065_000L).toString(),
      "expires_at_ms" to (now + 86_400_000L).toString(),
    )

    val parsed = parsePanelMessageFromMap(payload, fallbackTitle = "Mi TV", nowMs = now)
    assertNotNull(parsed)
    parsed!!
    assertEquals("msg_2026_01", parsed.id)
    assertEquals(PanelMessageType.IN_APP, parsed.tipo)
    assertEquals(InAppStyle.POLL, parsed.inAppStyle)
    assertEquals("Gran Estreno & Encuesta", parsed.titulo)
    assertEquals("Mira el nuevo canal.\n¿Cuál prefieres?", parsed.cuerpo)
    assertEquals(listOf("https://example.com/a.jpg", "https://example.com/b.png"), parsed.imageUrls)
    assertEquals(SoundProfile.ALERT, parsed.soundProfile)
    assertEquals("PROMO2026", parsed.textoCopiar)
    assertTrue(parsed.permitirRespuesta)
    assertEquals("canal", parsed.pantallaDestino)
    assertEquals("cubavision", parsed.parametroId)
    assertEquals(listOf("Mucho", "Regular", "Mejorar"), parsed.opciones)
    assertTrue(parsed.pedirEstrellas)

    // Roundtrip JSON persistence
    val roundtrip = parsePanelMessageFromJson(parsed.toJsonString())
    assertEquals(parsed, roundtrip)

    // Countdown parts
    val parts = formatCountdownRemaining(parsed.countdownTimestampMs!!, nowMs = now)
    assertNotNull(parts)
    assertEquals(1L, parts!!.days)
    assertEquals(1L, parts.hours)
    assertEquals(1L, parts.minutes)
    assertEquals(5L, parts.seconds)
  }

  @Test
  fun `drops expired messages and parses firestore scheduled docs`() {
    val now = 1_700_000_000_000L
    val expired = parsePanelMessageFromMap(
      data = mapOf(
        "tipo" to "push",
        "titulo" to "Expirado",
        "cuerpo" to "Ya pasó",
        "expires_at_ms" to (now - 1000L).toString(),
      ),
      fallbackTitle = "Mi TV",
      nowMs = now,
    )
    assertNull(expired)

    val firestoreMsg = parsePanelMessageFromFirestore(
      docId = "doc_123",
      data = mapOf(
        "status" to "sent",
        "tipo" to "in_app",
        "in_app_estilo" to "Banner Superior",
        "titulo" to "Aviso Firestore",
        "cuerpo" to "Sincronizado en línea",
        "sonido" to "suave",
        "expires_at_ms" to (now + 60_000L),
      ),
      fallbackTitle = "Mi TV",
      nowMs = now,
    )
    assertNotNull(firestoreMsg)
    assertEquals("doc_123", firestoreMsg?.id)
    assertEquals(InAppStyle.TOP_BANNER, firestoreMsg?.inAppStyle)
    assertEquals(SoundProfile.SOFT, firestoreMsg?.soundProfile)
  }

  @Test
  fun `resolves contact uris and remote update config`() {
    assertEquals(
      "https://wa.me/5355551234",
      resolveContactUri("+53 5555-1234", ContactType.WHATSAPP),
    )
    assertEquals(
      "https://t.me/devravite",
      resolveContactUri("@devravite", ContactType.TELEGRAM),
    )
    assertEquals(
      "tel:+5355551234",
      resolveContactUri("+53 5555 1234", ContactType.PHONE),
    )

    val config = parseRemoteUpdateConfig(
      data = mapOf(
        "version_code" to "261205",
        "apklis_url" to "https://apklis.cu/application/cu.mtw.raat",
        "notas" to "Mejoras de estabilidad",
        "obligatoria" to true,
      ),
      defaultApklisUrl = "https://apklis.cu/application/cu.mtw.raat",
    )
    assertNotNull(config)
    assertTrue(shouldShowRemoteUpdate(config, 261202L))
    assertFalse(shouldShowRemoteUpdate(config, 261205L))
    assertTrue(config!!.obligatoria)
  }
}
