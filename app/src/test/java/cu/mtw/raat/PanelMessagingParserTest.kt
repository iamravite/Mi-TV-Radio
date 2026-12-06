package cu.mtw.raat

import cu.mtw.raat.notifications.ContactType
import cu.mtw.raat.notifications.InAppStyle
import cu.mtw.raat.notifications.PanelActionKind
import cu.mtw.raat.notifications.PanelMessageType
import cu.mtw.raat.notifications.SoundProfile
import cu.mtw.raat.notifications.formatCountdownRemaining
import cu.mtw.raat.notifications.parseFlexibleTimestampMs
import cu.mtw.raat.notifications.parseInAppMessageFromFirestore
import cu.mtw.raat.notifications.parsePanelMessageFromJson
import cu.mtw.raat.notifications.parsePanelMessageFromMap
import cu.mtw.raat.notifications.parseRemoteUpdateConfig
import cu.mtw.raat.notifications.resolveContactUri
import cu.mtw.raat.notifications.resolveReadableCountryName
import cu.mtw.raat.notifications.resolveUniquePanelActions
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
  fun `parses rich fcm payload with iso-8601 dates, html, images, actions, poll, stars, and countdown`() {
    val now = parseFlexibleTimestampMs("2026-12-03T12:00:00Z")!!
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
      "countdown_timestamp" to "2026-12-04T13:01:05Z",
      "expires_at" to "2026-12-10T18:00:00Z",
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

    val roundtrip = parsePanelMessageFromJson(parsed.toJsonString())
    assertEquals(parsed, roundtrip)

    val parts = formatCountdownRemaining(parsed.countdownTimestampMs!!, nowMs = now)
    assertNotNull(parts)
    assertEquals(1L, parts!!.days)
    assertEquals(1L, parts.hours)
    assertEquals(1L, parts.minutes)
    assertEquals(5L, parts.seconds)
  }

  @Test
  fun `parses iso-8601 offsets and fractional seconds cleanly`() {
    val zulu = parseFlexibleTimestampMs("2026-12-03T18:00:00Z")
    val micro = parseFlexibleTimestampMs("2026-12-03T18:00:00.000000Z")
    val offset = parseFlexibleTimestampMs("2026-12-03T13:00:00-05:00")
    assertNotNull(zulu)
    assertEquals(zulu, micro)
    assertEquals(zulu, offset)
  }

  @Test
  fun `filters in_app_messages by active, topic or package_name, scheduled_at, and expires_at`() {
    val now = parseFlexibleTimestampMs("2026-12-03T12:00:00Z")!!
    val targets = setOf("global", "cu.mtw.raat")

    val valid = parseInAppMessageFromFirestore(
      docId = "doc_123",
      data = mapOf(
        "active" to true,
        "topic" to "global",
        "in_app_estilo" to "Banner Superior",
        "titulo" to "Aviso Firestore",
        "cuerpo" to "Sincronizado en caché offline",
        "sonido" to "suave",
        "scheduled_at" to "2026-12-03T10:00:00Z",
        "expires_at" to "2026-12-04T18:00:00Z",
      ),
      targetTopics = targets,
      fallbackTitle = "Mi TV",
      nowMs = now,
    )
    assertNotNull(valid)
    assertEquals("doc_123", valid?.id)
    assertEquals(InAppStyle.TOP_BANNER, valid?.inAppStyle)
    assertEquals(SoundProfile.SOFT, valid?.soundProfile)

    val byPackageFallback = parseInAppMessageFromFirestore(
      docId = "doc_pkg",
      data = mapOf(
        "active" to true,
        "package_name" to "cu.mtw.raat",
        "titulo" to "Solo Mi TV",
        "cuerpo" to "Mensaje exclusivo",
      ),
      targetTopics = targets,
      fallbackTitle = "Mi TV",
      nowMs = now,
    )
    assertNotNull(byPackageFallback)

    val futureScheduled = parseInAppMessageFromFirestore(
      docId = "doc_future",
      data = mapOf(
        "active" to true,
        "topic" to "global",
        "titulo" to "Futuro",
        "cuerpo" to "Aún no",
        "scheduled_at" to "2026-12-03T15:00:00Z",
      ),
      targetTopics = targets,
      fallbackTitle = "Mi TV",
      nowMs = now,
    )
    assertNull(futureScheduled)

    val expired = parseInAppMessageFromFirestore(
      docId = "doc_expired",
      data = mapOf(
        "active" to true,
        "topic" to "global",
        "titulo" to "Expirado",
        "cuerpo" to "Ya pasó",
        "expires_at" to "2026-12-03T11:59:59Z",
      ),
      targetTopics = targets,
      fallbackTitle = "Mi TV",
      nowMs = now,
    )
    assertNull(expired)
  }

  @Test
  fun `resolves contact uris, readable country name, and remote update config`() {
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
    assertEquals("Cuba", resolveReadableCountryName("cu"))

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
    assertTrue(shouldShowRemoteUpdate(config, 261203))
    assertFalse(shouldShowRemoteUpdate(config, 261205))
    assertTrue(config!!.obligatoria)
  }

  @Test
  fun `deduplicates overlapping web_url, contacto_directo, and correo actions`() {
    val duplicateWhatsApp = parsePanelMessageFromMap(
      data = mapOf(
        "message_id" to "dup_wa",
        "tipo" to "in_app",
        "titulo" to "Soporte",
        "cuerpo" to "Escríbenos",
        "contacto_directo" to "+53 5555-1234",
        "tipo_contacto" to "whatsapp",
        "web_url" to "https://wa.me/5355551234/",
        "correo" to "soporte@example.com",
        "texto_copiar" to "CL8RAV",
      ),
      fallbackTitle = "Mi TV",
    )!!

    val actions = resolveUniquePanelActions(duplicateWhatsApp)
    assertEquals(
      listOf(PanelActionKind.WHATSAPP, PanelActionKind.EMAIL, PanelActionKind.COPY_TEXT),
      actions.map { it.kind },
    )

    val webMailDuplicate = parsePanelMessageFromMap(
      data = mapOf(
        "message_id" to "dup_mail",
        "tipo" to "push",
        "titulo" to "Correo",
        "cuerpo" to "Contacto",
        "correo" to "info@example.com",
        "web_url" to "mailto:info@example.com",
      ),
      fallbackTitle = "Mi TV",
    )!!

    val mailActions = resolveUniquePanelActions(webMailDuplicate)
    assertEquals(listOf(PanelActionKind.EMAIL), mailActions.map { it.kind })
  }
}
