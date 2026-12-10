package cu.mtw.raat.data.repository

import java.text.Normalizer

internal data class ExtraChannelMeta(
  val country: String,
  val category: String,
  val logoUrl: String = "",
)

internal object ChannelCatalogClassifier {

  const val COUNTRY_OTHER = "Internacional"
  const val CATEGORY_GENERAL = "General"

  private val DIACRITICS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
  private val TVG_COUNTRY_REGEX = Regex("\\.([a-z]{2})(?:@|$)", RegexOption.IGNORE_CASE)

  private val COUNTRY_NAMES_ES = mapOf(
    "ar" to "Argentina",
    "aw" to "Aruba",
    "be" to "Bélgica",
    "bo" to "Bolivia",
    "br" to "Brasil",
    "bz" to "Belice",
    "ca" to "Canadá",
    "cl" to "Chile",
    "cn" to "China",
    "co" to "Colombia",
    "cr" to "Costa Rica",
    "cu" to "Cuba",
    "de" to "Alemania",
    "do" to "República Dominicana",
    "ec" to "Ecuador",
    "es" to "España",
    "fr" to "Francia",
    "gb" to "Reino Unido",
    "gq" to "Guinea Ecuatorial",
    "gt" to "Guatemala",
    "hn" to "Honduras",
    "in" to "India",
    "ir" to "Irán",
    "it" to "Italia",
    "jp" to "Japón",
    "mx" to "México",
    "ni" to "Nicaragua",
    "pa" to "Panamá",
    "pe" to "Perú",
    "pr" to "Puerto Rico",
    "pt" to "Portugal",
    "py" to "Paraguay",
    "ru" to "Rusia",
    "sv" to "El Salvador",
    "tr" to "Turquía",
    "uk" to "Reino Unido",
    "us" to "Estados Unidos",
    "uy" to "Uruguay",
    "ve" to "Venezuela",
  )

  private val GROUP_TO_CATEGORY_ES = mapOf(
    "news" to "Noticias",
    "noticias" to "Noticias",
    "business" to "Noticias",
    "weather" to "Noticias",
    "sports" to "Deportes",
    "deportes" to "Deportes",
    "movies" to "Cine y Series",
    "series" to "Cine y Series",
    "classic" to "Cine y Series",
    "cine" to "Cine y Series",
    "entertainment" to "Entretenimiento",
    "entretenimiento" to "Entretenimiento",
    "comedy" to "Entretenimiento",
    "kids" to "Infantil",
    "animation" to "Infantil",
    "family" to "Infantil",
    "infantil" to "Infantil",
    "music" to "Música",
    "musica" to "Música",
    "música" to "Música",
    "documentary" to "Documentales",
    "documentales" to "Documentales",
    "science" to "Documentales",
    "culture" to "Cultura",
    "cultura" to "Cultura",
    "education" to "Educación",
    "educacion" to "Educación",
    "religious" to "Religioso",
    "religioso" to "Religioso",
    "lifestyle" to "Variedades",
    "cooking" to "Variedades",
    "travel" to "Variedades",
    "outdoor" to "Variedades",
    "auto" to "Variedades",
    "relax" to "Variedades",
    "variedades" to "Variedades",
    "legislative" to "Público",
    "public" to "Público",
    "shop" to "General",
    "general" to "General",
    "undefined" to "General",
  )

  private val EXTRA_NSFW_KEYWORDS = listOf(
    "sextreme",
    "playboy",
    "venus",
    "penthouse",
    "brazzers",
    "adult",
    "xxx",
  )

  private val CORRUPTED_NAME_FIXES = mapOf(
    "De PelŦcula" to "De Película",
    "Gamavisiðn" to "Gamavisión",
    "TV Perœ" to "TV Perú",
    "Senal Colombia" to "Señal Colombia",
    "Telecafe" to "Telecafé",
    "Telepacifico" to "Telepacífico",
    "CNN Espanol" to "CNN en Español",
    "Canal RCN" to "Canal RCN",
    "Caracol_BK" to "Caracol (Respaldo)",
    "RCN_BK" to "RCN (Respaldo)",
    "ESPN_COL" to "ESPN Colombia",
    "GLOBAL_HOGAR TV INTERNET" to "Global Hogar TV",
    "GLOBAL_TELE NOSTALGIA INTERNET" to "Global Tele Nostalgia",
    "GLOBAL_TV AGRO INTERNET" to "Global TV Agro",
    "SON LATINO INTERNET" to "Son Latino",
    "GOLDEN_S" to "Golden",
    "Discovery Channel  HD" to "Discovery Channel HD",
  )

  private val EXTRA_LOGOS = mapOf(
    "canal caracol" to "https://upload.wikimedia.org/wikipedia/commons/e/e5/Caracol_Televisi%C3%B3n_logo.svg",
    "caracol respaldo" to "https://upload.wikimedia.org/wikipedia/commons/e/e5/Caracol_Televisi%C3%B3n_logo.svg",
    "canal rcn" to "https://upload.wikimedia.org/wikipedia/commons/0/0a/Canal_RCN_logo_2022.svg",
    "rcn respaldo" to "https://upload.wikimedia.org/wikipedia/commons/0/0a/Canal_RCN_logo_2022.svg",
    "canal uno" to "https://upload.wikimedia.org/wikipedia/commons/0/09/Canal_1_%28Colombia%29_logo.svg",
    "senal colombia" to "https://upload.wikimedia.org/wikipedia/commons/4/49/Se%C3%B1al_Colombia_2021.svg",
    "canal institucional" to "https://upload.wikimedia.org/wikipedia/commons/6/64/Canal_Institucional_logo.svg",
    "city tv" to "https://upload.wikimedia.org/wikipedia/commons/7/7c/Citytv_Bogot%C3%A1_logo.svg",
    "teleantioquia" to "https://upload.wikimedia.org/wikipedia/commons/4/41/Teleantioquia_logo.svg",
    "telecaribe" to "https://upload.wikimedia.org/wikipedia/commons/2/23/Telecaribe_logo.svg",
    "telepacifico" to "https://upload.wikimedia.org/wikipedia/commons/7/79/Logo_Telepacifico.svg",
    "telecafe" to "https://upload.wikimedia.org/wikipedia/commons/c/cb/Telecaf%C3%A9_logo.svg",
    "tro" to "https://upload.wikimedia.org/wikipedia/commons/8/87/Canal_TRO_logo.svg",
    "trece" to "https://upload.wikimedia.org/wikipedia/commons/7/79/Canal_Trece_Colombia_logo.svg",
    "cablenoticias" to "https://upload.wikimedia.org/wikipedia/commons/9/96/Cablenoticias_logo.svg",
    "ntn 24" to "https://upload.wikimedia.org/wikipedia/commons/5/59/NTN24_logo.svg",
    "nuestra tele" to "https://upload.wikimedia.org/wikipedia/commons/4/44/RCN_Nuestra_Tele_Internacional.png",
    "cristovision" to "https://upload.wikimedia.org/wikipedia/commons/1/19/Cristovisi%C3%B3n_logo.png",
    "win" to "https://upload.wikimedia.org/wikipedia/commons/b/b7/Win_Sports_logo.svg",
    "canal del congreso" to "https://upload.wikimedia.org/wikipedia/commons/6/65/Canal_Congreso_Colombia.png",
    "capital" to "https://upload.wikimedia.org/wikipedia/commons/0/02/Canal_Capital_logo.svg",
    "espn" to "https://upload.wikimedia.org/wikipedia/commons/2/2f/ESPN_wordmark.svg",
    "espn hd" to "https://upload.wikimedia.org/wikipedia/commons/2/2f/ESPN_wordmark.svg",
    "espn 2" to "https://upload.wikimedia.org/wikipedia/commons/b/bf/ESPN2_logo.svg",
    "espn 2 hd" to "https://upload.wikimedia.org/wikipedia/commons/b/bf/ESPN2_logo.svg",
    "espn 3 hd" to "https://upload.wikimedia.org/wikipedia/commons/c/cb/ESPN3_logo.svg",
    "espn 4" to "https://upload.wikimedia.org/wikipedia/commons/2/2f/ESPN_wordmark.svg",
    "espn 4 hd" to "https://upload.wikimedia.org/wikipedia/commons/2/2f/ESPN_wordmark.svg",
    "espn colombia" to "https://upload.wikimedia.org/wikipedia/commons/2/2f/ESPN_wordmark.svg",
    "cnn en espanol" to "https://upload.wikimedia.org/wikipedia/commons/b/b6/Logo_de_CNN_en_Espa%C3%B1ol_%282010-2015%29.svg",
    "france 24" to "https://upload.wikimedia.org/wikipedia/commons/8/8a/France24.png",
    "ewtn" to "https://upload.wikimedia.org/wikipedia/commons/e/e5/EWTN-Logo.svg",
    "tnt" to "https://upload.wikimedia.org/wikipedia/commons/2/24/TNT_Logo_2016.svg",
    "warner" to "https://upload.wikimedia.org/wikipedia/commons/6/64/Warner_Channel_2022.svg",
    "cartoon network" to "https://upload.wikimedia.org/wikipedia/commons/8/80/Cartoon_Network_2010_logo.svg",
    "disney channel" to "https://upload.wikimedia.org/wikipedia/commons/d/d2/2019_Disney_Channel_logo.svg",
    "discovery channel" to "https://upload.wikimedia.org/wikipedia/commons/2/27/Discovery_Channel_-_Logo_2019.svg",
    "discovery channel hd" to "https://upload.wikimedia.org/wikipedia/commons/2/27/Discovery_Channel_-_Logo_2019.svg",
    "history channel hd" to "https://upload.wikimedia.org/wikipedia/commons/f/f5/History_Logo.svg",
    "national geographic" to "https://upload.wikimedia.org/wikipedia/commons/f/fc/Natgeologo.svg",
    "nat geo hd" to "https://upload.wikimedia.org/wikipedia/commons/f/fc/Natgeologo.svg",
    "animal planet" to "https://upload.wikimedia.org/wikipedia/commons/2/20/2018_Animal_Planet_logo.svg",
    "mtv hd" to "https://upload.wikimedia.org/wikipedia/commons/0/0d/MTV-2021.svg",
    "venevision" to "https://upload.wikimedia.org/wikipedia/commons/a/ac/Venevisi%C3%B3n2007.svg",
    "telesur" to "https://upload.wikimedia.org/wikipedia/commons/2/27/TeleSUR_logo.svg",
    "canal las estrellas" to "https://upload.wikimedia.org/wikipedia/commons/8/8b/Las_Estrellas_logo_2016.svg",
    "tv peru" to "https://upload.wikimedia.org/wikipedia/commons/e/ed/TV_Per%C3%BA_2019.svg",
    "america tv hd" to "https://upload.wikimedia.org/wikipedia/commons/f/f1/Am%C3%A9rica_Televisi%C3%B3n_%28Per%C3%BA%29_2020.svg",
    "latina hd" to "https://upload.wikimedia.org/wikipedia/commons/3/30/Latina_Televisi%C3%B3n_logo.svg",
    "atv" to "https://upload.wikimedia.org/wikipedia/commons/2/27/ATV_%28Per%C3%BA%29_logo_2017.svg",
    "panamericana" to "https://upload.wikimedia.org/wikipedia/commons/2/27/Panamericana_Televisi%C3%B3n_logo_2022.svg",
    "teleamazonas" to "https://upload.wikimedia.org/wikipedia/commons/9/9b/Teleamazonas_logo.svg",
    "mega hd" to "https://upload.wikimedia.org/wikipedia/commons/3/33/Mega_logo_2020.svg",
    "telemundo" to "https://thumb.wikimedia.org/wikipedia/commons/thumb/6/68/Telemundo_logo_2018.svg/512px-Telemundo_logo_2018.svg.png",
  )

  fun normalizeKey(value: String): String {
    val nfd = Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD)
    return DIACRITICS_REGEX.replace(nfd, "")
      .replace(Regex("[^a-z0-9]+"), " ")
      .trim()
  }

  fun countryNameFromCode(rawCode: String): String {
    val code = rawCode.trim().lowercase()
    return COUNTRY_NAMES_ES[code] ?: COUNTRY_OTHER
  }

  fun extractCountryFromTvgId(tvgId: String): String {
    val match = TVG_COUNTRY_REGEX.find(tvgId.trim()) ?: return COUNTRY_OTHER
    return countryNameFromCode(match.groupValues[1])
  }

  fun normalizeTvCategory(rawGroupTitle: String): String {
    val tokens = rawGroupTitle
      .split(';', ',', '/', '|')
      .map { it.trim().lowercase() }
      .filter { it.isNotBlank() }

    if (tokens.isEmpty()) return CATEGORY_GENERAL
    for (token in tokens) {
      val mapped = GROUP_TO_CATEGORY_ES[token]
      if (mapped != null && mapped != CATEGORY_GENERAL) {
        return mapped
      }
    }
    return GROUP_TO_CATEGORY_ES[tokens.first()] ?: CATEGORY_GENERAL
  }

  fun fixExtraPlaylistName(rawName: String): String {
    val trimmed = rawName.trim()
    return CORRUPTED_NAME_FIXES[trimmed] ?: trimmed
  }

  fun isExtraNsfwOrBlocked(name: String, urlLower: String): Boolean {
    val key = normalizeKey(name)
    return EXTRA_NSFW_KEYWORDS.any { kw -> key.contains(kw) || urlLower.contains(kw) }
  }

  fun classifyExtraChannel(cleanName: String): ExtraChannelMeta {
    val key = normalizeKey(cleanName)
    val logo = EXTRA_LOGOS[key].orEmpty()

    val country = when {
      key in setOf(
        "cablenoticias",
        "cristovision",
        "canal caracol",
        "caracol respaldo",
        "canal institucional",
        "canal rcn",
        "rcn respaldo",
        "canal uno",
        "canal del congreso",
        "capital",
        "city tv",
        "espn colombia",
        "global hogar tv",
        "global tele nostalgia",
        "global tv agro",
        "ntn 24",
        "nuestra tele",
        "rumba tv",
        "son latino",
        "senal colombia",
        "tro",
        "teleantioquia",
        "telecafe",
        "telecaribe",
        "teleislas",
        "telepacifico",
        "trece",
        "win",
      ) -> "Colombia"
      key in setOf("atv", "america tv hd", "exitosa tv", "global", "latina hd", "panamericana", "rpp", "tv peru") -> "Perú"
      key in setOf("gamavision", "rts", "teleamazonas") -> "Ecuador"
      key == "mega hd" -> "Chile"
      key in setOf("canal las estrellas", "cinelatino", "de pelicula", "golden edge", "golden", "multipremier", "telenovelas") -> "México"
      key in setOf("venevision", "telesur") -> "Venezuela"
      key == "televicentro" -> "Honduras"
      key == "atres series hd" -> "España"
      key == "france 24" -> "Francia"
      else -> "Estados Unidos"
    }

    val category = when {
      key in setOf("cablenoticias", "cnn en espanol", "france 24", "ntn 24", "rpp", "telesur", "exitosa tv") -> "Noticias"
      key.startsWith("espn") || key == "win" -> "Deportes"
      key in setOf("cristovision", "ewtn", "enlace") -> "Religioso"
      key in setOf("baby tv", "cartoonito", "cartoon network", "discovery kids", "disney channel", "disney jr", "tooncast") -> "Infantil"
      key in setOf("htv", "mtv hd", "rumba tv", "son latino", "stingray concerts hd") -> "Música"
      key in setOf(
        "animal planet",
        "discovery channel",
        "discovery channel hd",
        "discovery science",
        "discovery turbo",
        "history channel hd",
        "nat geo hd",
        "national geographic",
      ) -> "Documentales"
      key in setOf(
        "amc",
        "amc hd",
        "atres series hd",
        "cinecanal",
        "cinelatino",
        "cinemax",
        "dhe hd",
        "de pelicula",
        "fx",
        "fx hd",
        "golden edge",
        "golden",
        "multipremier",
        "pasiones hd",
        "space",
        "star channel hd",
        "studio universal hd",
        "studio universal sd",
        "tcm",
        "telenovelas",
        "tnt",
        "tnt novelas",
        "tnt series",
        "universal channel",
        "universal",
        "warner",
      ) -> "Cine y Series"
      key in setOf("canal institucional", "canal del congreso", "senal colombia", "tv peru") -> "Público"
      key in setOf("el gourmet hd", "food network", "hgtv", "home and health", "id", "sun channel hd", "tlc", "global hogar tv", "global tv agro") -> "Variedades"
      key in setOf("a e", "adult swim", "clover", "global tele nostalgia") -> "Entretenimiento"
      else -> "General"
    }

    return ExtraChannelMeta(
      country = country,
      category = category,
      logoUrl = logo,
    )
  }
}
