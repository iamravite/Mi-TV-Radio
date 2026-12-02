package cu.mtw.raat.notifications

import android.text.Html
import com.google.firebase.Timestamp
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import org.json.JSONArray
import org.json.JSONObject

enum class PanelMessageType {
  PUSH,
  IN_APP,
  SILENT,
  ;

  companion object {
    fun fromRaw(raw: String?): PanelMessageType = when (raw?.trim()?.lowercase(Locale.ROOT)) {
      "in_app", "inapp", "in-app" -> IN_APP
      "silent", "silenciosa" -> SILENT
      else -> PUSH
    }
  }
}

enum class InAppStyle {
  MODAL,
  TOP_BANNER,
  POLL,
  ;

  companion object {
    fun fromRaw(raw: String?): InAppStyle = when (raw?.trim()?.lowercase(Locale.ROOT)) {
      "banner superior", "banner_superior", "banner", "top_banner" -> TOP_BANNER
      "encuesta", "poll", "survey" -> POLL
      else -> MODAL
    }
  }
}

enum class SoundProfile(val channelId: String) {
  DEFAULT("panel_channel_default"),
  ALERT("panel_channel_alerta"),
  SOFT("panel_channel_suave"),
  ;

  companion object {
    fun fromRaw(raw: String?): SoundProfile = when (raw?.trim()?.lowercase(Locale.ROOT)) {
      "alerta", "alert", "high", "urgente" -> ALERT
      "suave", "soft", "low", "discreto" -> SOFT
      else -> DEFAULT
    }
  }
}

enum class ContactType {
  WHATSAPP,
  TELEGRAM,
  PHONE,
  ;

  companion object {
    fun fromRaw(raw: String?): ContactType? = when (raw?.trim()?.lowercase(Locale.ROOT)) {
      "whatsapp", "wa" -> WHATSAPP
      "telegram", "tg" -> TELEGRAM
      "telefono", "teléfono", "phone", "tel", "llamada" -> PHONE
      else -> null
    }
  }
}

data class PanelMessage(
  val id: String,
  val tipo: PanelMessageType,
  val inAppStyle: InAppStyle,
  val titulo: String,
  val cuerpo: String,
  val imageUrls: List<String> = emptyList(),
  val soundProfile: SoundProfile = SoundProfile.DEFAULT,
  val webUrl: String = "",
  val correo: String = "",
  val contactoDirecto: String = "",
  val tipoContacto: ContactType? = null,
  val textoCopiar: String = "",
  val permitirRespuesta: Boolean = false,
  val pantallaDestino: String = "",
  val parametroId: String = "",
  val encuestaPregunta: String = "",
  val opciones: List<String> = emptyList(),
  val pedirEstrellas: Boolean = false,
  val countdownTimestampMs: Long? = null,
  val expiresAtMs: Long? = null,
) {
  val notificationId: Int
    get() = 2000 + abs(id.hashCode() % 50000)

  val hasPoll: Boolean
    get() = opciones.isNotEmpty() || encuestaPregunta.isNotBlank()

  val hasInteractiveWidgets: Boolean
    get() = tipo == PanelMessageType.IN_APP ||
      imageUrls.isNotEmpty() ||
      hasPoll ||
      pedirEstrellas ||
      permitirRespuesta ||
      countdownTimestampMs != null ||
      webUrl.isNotBlank() ||
      correo.isNotBlank() ||
      contactoDirecto.isNotBlank() ||
      textoCopiar.isNotBlank()

  fun toJsonString(): String = JSONObject().apply {
    put("id", id)
    put("tipo", tipo.name)
    put("inAppStyle", inAppStyle.name)
    put("titulo", titulo)
    put("cuerpo", cuerpo)
    put("imageUrls", JSONArray(imageUrls))
    put("soundProfile", soundProfile.name)
    put("webUrl", webUrl)
    put("correo", correo)
    put("contactoDirecto", contactoDirecto)
    put("tipoContacto", tipoContacto?.name ?: "")
    put("textoCopiar", textoCopiar)
    put("permitirRespuesta", permitirRespuesta)
    put("pantallaDestino", pantallaDestino)
    put("parametroId", parametroId)
    put("encuestaPregunta", encuestaPregunta)
    put("opciones", JSONArray(opciones))
    put("pedirEstrellas", pedirEstrellas)
    if (countdownTimestampMs != null) put("countdownTimestampMs", countdownTimestampMs)
    if (expiresAtMs != null) put("expiresAtMs", expiresAtMs)
  }.toString()
}

data class AppUpdateConfig(
  val versionCode: Long,
  val apklisUrl: String,
  val notas: String,
  val obligatoria: Boolean,
)

data class DeepLinkCommand(
  val pantallaDestino: String,
  val parametroId: String,
)

data class CountdownParts(
  val days: Long,
  val hours: Long,
  val minutes: Long,
  val seconds: Long,
)

fun parsePanelMessageFromMap(
  data: Map<String, String>,
  fallbackTitle: String,
  fallbackId: String? = null,
  nowMs: Long = System.currentTimeMillis(),
): PanelMessage? {
  if (data.isEmpty()) return null

  val rawTipo = data["tipo"] ?: data["type"]
  val tipo = PanelMessageType.fromRaw(rawTipo)

  val expiresAtMs = parseFlexibleTimestampMs(data["expires_at_ms"] ?: data["expires_at"])
  if (expiresAtMs != null && expiresAtMs <= nowMs) {
    return null
  }

  val titulo = cleanPanelText(
    data["titulo"]
      ?: data["title"]
      ?: fallbackTitle,
  ).ifBlank { fallbackTitle }

  val cuerpo = cleanPanelText(
    data["cuerpo"]
      ?: data["body"]
      ?: data["message"]
      ?: "",
  )

  val rawId = (data["message_id"] ?: data["id"] ?: fallbackId)?.trim().orEmpty()
  val id = rawId.ifBlank { "${tipo.name}_${titulo}_${cuerpo}".hashCode().toString() }

  if (tipo != PanelMessageType.SILENT && cuerpo.isBlank() && titulo == fallbackTitle) {
    // Allow if there's an image, poll, or action; otherwise drop empty payload
    val hasExtra = !data["imagenes_urls"].isNullOrBlank() ||
      !data["encuesta_pregunta"].isNullOrBlank() ||
      !data["opcion_1"].isNullOrBlank() ||
      !data["web_url"].isNullOrBlank()
    if (!hasExtra) return null
  }

  val imageUrls = parseImageUrls(data["imagenes_urls"] ?: data["imagen_url"])
  val opciones = listOfNotNull(
    data["opcion_1"]?.trim()?.takeIf { it.isNotEmpty() },
    data["opcion_2"]?.trim()?.takeIf { it.isNotEmpty() },
    data["opcion_3"]?.trim()?.takeIf { it.isNotEmpty() },
  )

  val style = InAppStyle.fromRaw(data["in_app_estilo"])
  val resolvedStyle = if (style == InAppStyle.MODAL && (opciones.isNotEmpty() || !data["encuesta_pregunta"].isNullOrBlank()) &&
    data["in_app_estilo"].isNullOrBlank()
  ) {
    InAppStyle.POLL
  } else {
    style
  }

  val contactRaw = data["contacto_directo"]?.trim().orEmpty()
  val contactType = ContactType.fromRaw(data["tipo_contacto"])

  return PanelMessage(
    id = id,
    tipo = tipo,
    inAppStyle = resolvedStyle,
    titulo = titulo,
    cuerpo = cuerpo,
    imageUrls = imageUrls,
    soundProfile = SoundProfile.fromRaw(data["sonido"]),
    webUrl = data["web_url"]?.trim().orEmpty(),
    correo = data["correo"]?.trim().orEmpty(),
    contactoDirecto = contactRaw,
    tipoContacto = contactType,
    textoCopiar = data["texto_copiar"]?.trim().orEmpty(),
    permitirRespuesta = parseFlexibleBoolean(data["permitir_respuesta"]),
    pantallaDestino = data["pantalla_destino"]?.trim().orEmpty(),
    parametroId = data["parametro_id"]?.trim().orEmpty(),
    encuestaPregunta = cleanPanelText(data["encuesta_pregunta"].orEmpty()),
    opciones = opciones,
    pedirEstrellas = parseFlexibleBoolean(data["pedir_estrellas"]),
    countdownTimestampMs = parseFlexibleTimestampMs(data["countdown_timestamp"]),
    expiresAtMs = expiresAtMs,
  )
}

fun parsePanelMessageFromFirestore(
  docId: String,
  data: Map<String, Any?>,
  fallbackTitle: String,
  nowMs: Long = System.currentTimeMillis(),
): PanelMessage? {
  val status = data["status"]?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
  val scheduledAtMs = parseFlexibleTimestampMs(data["scheduled_at_ms"] ?: data["scheduled_at"])
  val isDeliverable = status == "sent" || (scheduledAtMs != null && scheduledAtMs <= nowMs)
  if (!isDeliverable) return null

  val expiresAtMs = parseFlexibleTimestampMs(data["expires_at_ms"] ?: data["expires_at"])
  if (expiresAtMs != null && expiresAtMs <= nowMs) return null

  val stringMap = buildMap<String, String> {
    data.forEach { (key, value) ->
      if (value != null) {
        when (key) {
          "expires_at", "scheduled_at", "countdown_timestamp" -> {
            val ms = parseFlexibleTimestampMs(value)
            if (ms != null) put(key, ms.toString()) else put(key, value.toString())
          }
          "imagenes_urls" -> {
            if (value is List<*>) {
              put(key, value.mapNotNull { it?.toString()?.trim() }.joinToString(","))
            } else {
              put(key, value.toString())
            }
          }
          else -> put(key, value.toString())
        }
      }
    }
    if (!containsKey("message_id") && !containsKey("id")) {
      put("message_id", docId)
    }
  }

  return parsePanelMessageFromMap(
    data = stringMap,
    fallbackTitle = fallbackTitle,
    fallbackId = docId,
    nowMs = nowMs,
  )
}

fun parsePanelMessageFromJson(rawJson: String): PanelMessage? = runCatching {
  val json = JSONObject(rawJson)
  val images = buildList {
    val arr = json.optJSONArray("imageUrls")
    if (arr != null) {
      for (i in 0 until arr.length()) {
        arr.optString(i).takeIf { it.isNotBlank() }?.let(::add)
      }
    }
  }
  val options = buildList {
    val arr = json.optJSONArray("opciones")
    if (arr != null) {
      for (i in 0 until arr.length()) {
        arr.optString(i).takeIf { it.isNotBlank() }?.let(::add)
      }
    }
  }
  PanelMessage(
    id = json.getString("id"),
    tipo = PanelMessageType.valueOf(json.optString("tipo", PanelMessageType.IN_APP.name)),
    inAppStyle = InAppStyle.valueOf(json.optString("inAppStyle", InAppStyle.MODAL.name)),
    titulo = json.optString("titulo"),
    cuerpo = json.optString("cuerpo"),
    imageUrls = images,
    soundProfile = SoundProfile.valueOf(json.optString("soundProfile", SoundProfile.DEFAULT.name)),
    webUrl = json.optString("webUrl"),
    correo = json.optString("correo"),
    contactoDirecto = json.optString("contactoDirecto"),
    tipoContacto = json.optString("tipoContacto").takeIf { it.isNotBlank() }?.let { ContactType.valueOf(it) },
    textoCopiar = json.optString("textoCopiar"),
    permitirRespuesta = json.optBoolean("permitirRespuesta", false),
    pantallaDestino = json.optString("pantallaDestino"),
    parametroId = json.optString("parametroId"),
    encuestaPregunta = json.optString("encuestaPregunta"),
    opciones = options,
    pedirEstrellas = json.optBoolean("pedirEstrellas", false),
    countdownTimestampMs = if (json.has("countdownTimestampMs")) json.getLong("countdownTimestampMs") else null,
    expiresAtMs = if (json.has("expiresAtMs")) json.getLong("expiresAtMs") else null,
  )
}.getOrNull()

fun parseRemoteUpdateConfig(
  data: Map<String, Any?>,
  defaultApklisUrl: String,
): AppUpdateConfig? {
  val rawVersion = data["version_code"] ?: return null
  val versionCode = when (rawVersion) {
    is Number -> rawVersion.toLong()
    else -> rawVersion.toString().trim().toLongOrNull()
  } ?: return null

  val apklisUrl = data["apklis_url"]?.toString()?.trim()?.takeIf { it.isNotBlank() } ?: defaultApklisUrl
  val notas = cleanPanelText(data["notas"]?.toString().orEmpty())
  val obligatoria = parseFlexibleBoolean(data["obligatoria"])

  return AppUpdateConfig(
    versionCode = versionCode,
    apklisUrl = apklisUrl,
    notas = notas,
    obligatoria = obligatoria,
  )
}

fun shouldShowRemoteUpdate(config: AppUpdateConfig?, currentVersionCode: Long): Boolean =
  config != null && config.versionCode > currentVersionCode

fun resolveContactUri(contactoDirecto: String, tipoContacto: ContactType?): String? {
  val trimmed = contactoDirecto.trim()
  if (trimmed.isEmpty()) return null
  return when (tipoContacto) {
    ContactType.WHATSAPP -> {
      if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
        trimmed
      } else {
        val digits = trimmed.filter { it.isDigit() }
        if (digits.isNotEmpty()) "https://wa.me/$digits" else "https://wa.me/$trimmed"
      }
    }
    ContactType.TELEGRAM -> {
      if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
        trimmed
      } else {
        "https://t.me/${trimmed.removePrefix("@").trim()}"
      }
    }
    ContactType.PHONE -> {
      val cleanPhone = trimmed.filter { it.isDigit() || it == '+' }
      if (cleanPhone.isNotEmpty()) "tel:$cleanPhone" else null
    }
    null -> {
      if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true) || trimmed.startsWith("tel:", true)) {
        trimmed
      } else {
        null
      }
    }
  }
}

fun formatCountdownRemaining(targetMs: Long, nowMs: Long = System.currentTimeMillis()): CountdownParts? {
  val remainingMs = targetMs - nowMs
  if (remainingMs <= 0L) return null
  val totalSeconds = remainingMs / 1000L
  val days = totalSeconds / 86_400L
  val hours = (totalSeconds % 86_400L) / 3_600L
  val minutes = (totalSeconds % 3_600L) / 60L
  val seconds = totalSeconds % 60L
  return CountdownParts(days = days, hours = hours, minutes = minutes, seconds = seconds)
}

fun parseImageUrls(raw: String?): List<String> =
  raw.orEmpty()
    .split(',')
    .map { it.trim() }
    .filter { it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) }

fun parseFlexibleBoolean(raw: Any?): Boolean = when (raw) {
  is Boolean -> raw
  is Number -> raw.toInt() != 0
  else -> raw?.toString()?.trim()?.lowercase(Locale.ROOT) in setOf("true", "1", "yes", "si", "sí")
}

fun parseFlexibleTimestampMs(raw: Any?): Long? {
  if (raw == null) return null
  if (raw is Timestamp) {
    return raw.toDate().time
  }
  if (raw is Number) {
    val num = raw.toLong()
    return if (num <= 0L) null else if (num < 10_000_000_000L) num * 1000L else num
  }
  val text = raw.toString().trim()
  if (text.isEmpty()) return null
  text.toLongOrNull()?.let { num ->
    return if (num <= 0L) null else if (num < 10_000_000_000L) num * 1000L else num
  }
  val formats = listOf(
    "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
    "yyyy-MM-dd'T'HH:mm:ss'Z'",
    "yyyy-MM-dd HH:mm:ss",
    "yyyy-MM-dd",
  )
  for (pattern in formats) {
    val parsed = runCatching {
      SimpleDateFormat(pattern, Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
      }.parse(text)?.time
    }.getOrNull()
    if (parsed != null) return parsed
  }
  return null
}

fun cleanPanelText(raw: String): String {
  if (raw.isBlank()) return ""
  val withHtmlBreaks = raw
    .replace("\r\n", "\n")
    .replace("\n", "<br>")
  val unescaped = runCatching {
    Html.fromHtml(withHtmlBreaks, Html.FROM_HTML_MODE_LEGACY).toString()
  }.getOrElse {
    withHtmlBreaks
      .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
      .replace(Regex("</p\\s*>", RegexOption.IGNORE_CASE), "\n")
      .replace(Regex("<[^>]*>"), "")
      .replace("&amp;", "&")
      .replace("&lt;", "<")
      .replace("&gt;", ">")
      .replace("&quot;", "\"")
      .replace("&#39;", "'")
      .replace("&nbsp;", " ")
  }
  return unescaped
    .lines()
    .joinToString("\n") { it.trim() }
    .replace(Regex("\n{3,}"), "\n\n")
    .trim()
}
