package cu.mrw.raat.data.repository

import cu.mrw.raat.data.model.RadioStation
import java.text.Normalizer

internal object RadioCatalogClassifier {

  const val COUNTRY_OTHER = "Internacional"
  const val CATEGORY_GENERAL = "General"

  private val DIACRITICS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")

  val FEATURED_COUNTRIES = listOf(
    "Cuba",
    "Colombia",
    "España",
    "México",
    "Argentina",
    "Estados Unidos",
    "Perú",
    "Chile",
    "Venezuela",
    "Ecuador",
    "República Dominicana",
    "Uruguay",
    "Paraguay",
    "Bolivia",
    "Costa Rica",
    "Guatemala",
    "Honduras",
    "Panamá",
    "Puerto Rico",
  )

  private val CODE_TO_SPANISH = mapOf(
    "ar" to "Argentina",
    "bo" to "Bolivia",
    "br" to "Brasil",
    "ca" to "Canadá",
    "cl" to "Chile",
    "co" to "Colombia",
    "cr" to "Costa Rica",
    "cu" to "Cuba",
    "de" to "Alemania",
    "do" to "República Dominicana",
    "ec" to "Ecuador",
    "es" to "España",
    "fr" to "Francia",
    "gb" to "Reino Unido",
    "gt" to "Guatemala",
    "hn" to "Honduras",
    "it" to "Italia",
    "mx" to "México",
    "ni" to "Nicaragua",
    "pa" to "Panamá",
    "pe" to "Perú",
    "pr" to "Puerto Rico",
    "pt" to "Portugal",
    "py" to "Paraguay",
    "ru" to "Rusia",
    "sv" to "El Salvador",
    "uk" to "Reino Unido",
    "us" to "Estados Unidos",
    "uy" to "Uruguay",
    "ve" to "Venezuela",
  )

  private val ENGLISH_NAME_TO_SPANISH = mapOf(
    "argentina" to "Argentina",
    "bolivia" to "Bolivia",
    "brazil" to "Brasil",
    "canada" to "Canadá",
    "chile" to "Chile",
    "colombia" to "Colombia",
    "costa rica" to "Costa Rica",
    "cuba" to "Cuba",
    "dominican republic" to "República Dominicana",
    "ecuador" to "Ecuador",
    "el salvador" to "El Salvador",
    "france" to "Francia",
    "germany" to "Alemania",
    "guatemala" to "Guatemala",
    "honduras" to "Honduras",
    "italy" to "Italia",
    "mexico" to "México",
    "nicaragua" to "Nicaragua",
    "panama" to "Panamá",
    "paraguay" to "Paraguay",
    "peru" to "Perú",
    "portugal" to "Portugal",
    "puerto rico" to "Puerto Rico",
    "russia" to "Rusia",
    "russian federation" to "Rusia",
    "spain" to "España",
    "united kingdom" to "Reino Unido",
    "united states" to "Estados Unidos",
    "the united states of america" to "Estados Unidos",
    "usa" to "Estados Unidos",
    "uruguay" to "Uruguay",
    "venezuela" to "Venezuela",
  )

  private val SPANISH_TO_CODE = CODE_TO_SPANISH.entries
    .associate { (code, name) -> name to code.uppercase() }

  private fun normalizeKey(value: String): String {
    val nfd = Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD)
    return DIACRITICS_REGEX.replace(nfd, "").trim()
  }

  fun normalizeCountry(rawCountry: String, rawCountryCode: String = ""): String {
    val code = rawCountryCode.trim().lowercase()
    if (code.isNotEmpty()) {
      CODE_TO_SPANISH[code]?.let { return it }
    }
    val normName = normalizeKey(rawCountry)
    if (normName.isEmpty()) return COUNTRY_OTHER
    return ENGLISH_NAME_TO_SPANISH[normName] ?: rawCountry.trim().ifBlank { COUNTRY_OTHER }
  }

  fun countryCodeForSpanishName(spanishName: String): String? =
    SPANISH_TO_CODE[spanishName]

  fun normalizeCategoryFromTags(tags: String): String {
    val norm = normalizeKey(tags)
    if (norm.isBlank()) return CATEGORY_GENERAL
    val tokens = norm.split(',', ';', '/').map { it.trim() }.filter { it.isNotBlank() }

    fun hasAny(vararg keywords: String): Boolean =
      tokens.any { token -> keywords.any { kw -> token == kw || token.contains(kw) } }

    return when {
      hasAny("news", "noticia", "noticias", "talk", "informat", "actualidad", "politica", "journalism") -> "Noticias"
      hasAny("sport", "deport", "futbol", "soccer", "baseball") -> "Deportes"
      hasAny("classic", "clasica", "symphon", "opera") -> "Clásica"
      hasAny("christ", "catolic", "catholic", "gospel", "relig", "evangel", "iglesia") -> "Religiosa"
      hasAny("juvenil", "youth", "teen", "top 40", "hits", "urban", "reggaeton") -> "Juvenil"
      hasAny("cultur", "education", "educa", "patrimonio", "history", "literatura") -> "Cultura"
      hasAny("provincial", "territorial", "local", "community", "comunitaria") -> "Provincial"
      hasAny(
        "music", "musica", "pop", "rock", "latin", "latina", "salsa", "cumbia",
        "tropical", "bachata", "merengue", "dance", "electronic", "house", "jazz",
        "balada", "romantica", "bolero", "instrumental", "oldies", "folk", "ranchera",
      ) -> "Música"
      hasAny("variedad", "variety", "entertainment", "entretenimiento", "magazine") -> "Variedades"
      else -> CATEGORY_GENERAL
    }
  }

  fun primaryCategory(station: RadioStation): String {
    val combined = normalizeKey("${station.category} ${station.tags}")
    return when {
      combined.contains("provincial") || combined.contains("territorial") -> "Provincial"
      combined.contains("noticia") || combined.contains("informat") || combined.contains("news") -> "Noticias"
      combined.contains("deport") || combined.contains("sport") -> "Deportes"
      combined.contains("clasica") || combined.contains("classic") -> "Clásica"
      combined.contains("juvenil") || combined.contains("youth") -> "Juvenil"
      combined.contains("cultur") -> "Cultura"
      combined.contains("relig") -> "Religiosa"
      combined.contains("variedad") -> "Variedades"
      combined.contains("music") || combined.contains("musical") || combined.contains("instrumental") -> "Música"
      else -> normalizeCategoryFromTags(station.tags)
    }
  }
}
