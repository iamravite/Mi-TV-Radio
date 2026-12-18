package cu.mitvplus.raat.data

import cu.mitvplus.raat.data.model.CatalogRail
import cu.mitvplus.raat.data.model.HomeTab
import cu.mitvplus.raat.data.model.LiveChannel
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.MediaKind
import cu.mitvplus.raat.data.model.StreamQualityVariant
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

object M3uAndCatalogParser {

    private val NON_ANIME_TITLE_REGEX = Regex(
        """\b(mickey|dasher|duggee|curious george|incredibles|los increibles|tinker bell|campanita|hermanastras|gungo|bebefinn|dbillions|south park)\b""",
        RegexOption.IGNORE_CASE
    )

    private val RELEASE_RAIL_REGEX = Regex(
        """(estreno|teatral|cartelera|novedad|2026)""",
        RegexOption.IGNORE_CASE
    )

    private val PROVIDER_WORD_REGEX = Regex(
        """(xupertv|magistv|magis\s*portal|moviezone|tvplus|kino)""",
        RegexOption.IGNORE_CASE
    )

    private val ADULT_CONTENT_REGEX = Regex(
        """(\b(xxx|porn|porno|pornograf[ií]a|pornographic|er[oó]tic[oa]?|hentai|nsfw|onlyfans|playboy|penthouse|hustler|brazzers|xvideos|xnxx|redtube|youporn|sexmex|adulto|adultos|solo\s*adultos)\b|\+?18\+|18\s*\+|\+18\b|para\s*adultos)""",
        RegexOption.IGNORE_CASE
    )

    fun isProhibitedAdultText(text: String): Boolean {
        val clean = text.trim()
        if (clean.isEmpty()) return false
        val withoutSafeBrand = clean.replace("adult swim", "", ignoreCase = true)
        if (ADULT_CONTENT_REGEX.containsMatchIn(withoutSafeBrand)) return true
        return withoutSafeBrand.contains("76208") ||
            Regex("""\badult\b""", RegexOption.IGNORE_CASE).containsMatchIn(withoutSafeBrand)
    }

    fun isProhibitedAdultEntry(vararg fields: String?): Boolean {
        return fields.any { !it.isNullOrBlank() && isProhibitedAdultText(it) }
    }

    private val VOD_SEASON_EPISODE_PAIR_REGEX = Regex(
        """(?:\s*[-·:|/_]\s*|\s+|\()?\b[TtSs]\s*\d{1,2}(?:\s*[-·:|/xX_.]?\s*[Ee]\s*\d{1,3}|[_./-]\s*\d{1,3})\b\)?""",
        RegexOption.IGNORE_CASE
    )

    private val VOD_TRAILING_SEASON_SPACE_EP_REGEX = Regex(
        """(?:\s*[-·:|/_]\s*|\s+)\b[TtSs]\d{1,2}\s+\d{1,3}\s*$""",
        RegexOption.IGNORE_CASE
    )

    private val VOD_X_EPISODE_REGEX = Regex(
        """(?:\s*[-·:|/]\s*|\s+)\d{1,2}[x×]\d{1,3}\b"""
    )

    private val VOD_TEMPORADA_EPISODIO_REGEX = Regex(
        """(?:[\(\[\-·:|/\s]+)?\b(?:temporada|season|temp\.?)\s*\d{1,2}(?:\s*[-·:|/\s]*\b(?:episodio|episode|cap[ií]tulo|cap\.?|ep\.?)\s*\d{1,3})?[\)\]]?""",
        RegexOption.IGNORE_CASE
    )

    private val VOD_TRAILING_EPISODIO_REGEX = Regex(
        """(?:[\(\[\-·:|/\s]+)?\b(?:episodio|episode|cap[ií]tulo|ep\.?|cap\.?)\s*\d{1,3}[\)\]]?\s*$""",
        RegexOption.IGNORE_CASE
    )

    private val VOD_TRAILING_SEASON_CODE_REGEX = Regex(
        """(?:[\(\[\-·:|/_\s]+)?\b[TtSs]\d{1,2}[\)\]]?\s*$"""
    )

    private val VOD_MINISERIES_MARKER_REGEX = Regex(
        """\b(?:miniserie|mini[\s-]?series|tv\s*series|telenovela)\b""",
        RegexOption.IGNORE_CASE
    )

    fun hasExplicitSeasonOrEpisodeMarker(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        val withoutMovieFalsePositive = trimmed.replace(
            Regex("""\bopen\s+season\b""", RegexOption.IGNORE_CASE),
            ""
        )
        return VOD_SEASON_EPISODE_PAIR_REGEX.containsMatchIn(withoutMovieFalsePositive) ||
            VOD_TRAILING_SEASON_SPACE_EP_REGEX.containsMatchIn(withoutMovieFalsePositive) ||
            VOD_X_EPISODE_REGEX.containsMatchIn(withoutMovieFalsePositive) ||
            VOD_TEMPORADA_EPISODIO_REGEX.containsMatchIn(withoutMovieFalsePositive) ||
            VOD_TRAILING_EPISODIO_REGEX.containsMatchIn(withoutMovieFalsePositive) ||
            VOD_TRAILING_SEASON_CODE_REGEX.containsMatchIn(withoutMovieFalsePositive) ||
            VOD_MINISERIES_MARKER_REGEX.containsMatchIn(withoutMovieFalsePositive)
    }

    private fun stripSeasonEpisodeTokens(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        var cleaned = VOD_SEASON_EPISODE_PAIR_REGEX.replace(trimmed, " ")
        cleaned = VOD_TRAILING_SEASON_SPACE_EP_REGEX.replace(cleaned, " ")
        cleaned = VOD_X_EPISODE_REGEX.replace(cleaned, " ")
        cleaned = VOD_TEMPORADA_EPISODIO_REGEX.replace(cleaned, " ")
        cleaned = VOD_TRAILING_EPISODIO_REGEX.replace(cleaned, " ")
        cleaned = VOD_TRAILING_SEASON_CODE_REGEX.replace(cleaned, "")
        return cleaned
            .replace(Regex("""\s{2,}"""), " ")
            .trim(' ', '-', '·', ':', '|', '/', ',', '_')
    }

    fun cleanVodProgramTitle(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        return stripSeasonEpisodeTokens(trimmed).ifEmpty { trimmed }
    }

    fun cleanEpisodeTitle(
        rawEpisodeTitle: String,
        seriesTitle: String = "",
        episodeNumber: Int = 0
    ): String {
        val fallback = if (episodeNumber > 0) "Episodio $episodeNumber" else ""
        val trimmed = rawEpisodeTitle.trim()
        if (trimmed.isEmpty()) return fallback

        var cleaned = stripSeasonEpisodeTokens(trimmed)
        val cleanSeries = cleanVodProgramTitle(seriesTitle)
        if (cleanSeries.isNotBlank() && cleaned.isNotBlank()) {
            if (cleaned.equals(cleanSeries, ignoreCase = true) ||
                normalizeForSearch(cleaned) == normalizeForSearch(cleanSeries)
            ) {
                cleaned = ""
            } else if (cleaned.startsWith(cleanSeries, ignoreCase = true)) {
                cleaned = cleaned.substring(cleanSeries.length)
                    .trim(' ', '-', '·', ':', '|', '/', ',', '_')
                cleaned = stripSeasonEpisodeTokens(cleaned)
            }
        }
        return cleaned.ifBlank { fallback }
    }

    /**
     * Formats duration in hours and minutes (e.g. "1 h 55 min", "2 h", "45 min").
     */
    fun formatDurationHoursMinutes(totalMinutes: Int): String {
        if (totalMinutes <= 0) return ""
        val hours = totalMinutes / 60
        val mins = totalMinutes % 60
        return when {
            hours > 0 && mins > 0 -> "${hours} h ${mins} min"
            hours > 0 -> "${hours} h"
            else -> "${mins} min"
        }
    }

    /**
     * Formats duration compactly in hours and minutes (e.g. "2h 30m", "2h", "45m").
     */
    fun formatDurationCompactHm(totalMinutes: Int): String {
        if (totalMinutes <= 0) return ""
        val hours = totalMinutes / 60
        val mins = totalMinutes % 60
        return when {
            hours > 0 && mins > 0 -> "${hours}h ${mins}m"
            hours > 0 -> "${hours}h"
            else -> "${mins}m"
        }
    }

    private val COUNTRY_CODE_COL = Regex("""(?i)(?:\bCOL\b|\[COL\]|\bCOLOMBIA\b|\bCARACOL\b|\bRCN\b|\bNTN\s*24\b|\bWIN\s*SPORTS\b|\bSE[ÑN]AL\s*COLOMBIA\b|\bTELEANTIOQUIA\b|\bTELECARIBE\b|\bTELEPACIFICO\b|\bCANAL\s*CAPITAL\b|\bCITY\s*TV\b|\bCABLENOTICIAS\b|\bCANAL\s*(?:1|UNO)\b)""")
    private val COUNTRY_CODE_VEN = Regex("""(?i)(?:\bVEN\b|\[VEN\]|\bVENEZUELA\b|\bVENEVISION\b|\bTELEVEN\b|\bGLOBOVISION\b|\bVTV\b|\bMERIDIANO\b|\bIVC\b|\bTVES\b)""")
    private val COUNTRY_CODE_ECU = Regex("""(?i)(?:\bECU\b|\bEC\b|\[EC\]|\bECUADOR\b|\bECUAVISA\b|\bTELEAMAZONAS\b|\bTC\s*TELEVISION\b|\bGAMAVISION\b|\bRTS\b)""")
    private val COUNTRY_CODE_CHL = Regex("""(?i)(?:\bCL\b|\bCHI\b|\bCHL\b|\[CL\]|\bCHILE\b|\bCHILEVISION\b|\bCHV\b|\bMEGA\s*CL\b|\bTVN\s*CHILE\b|\bCANAL\s*13\b|\bTNT\s*SPORTS\s*CL\b)""")
    private val COUNTRY_CODE_MEX = Regex("""(?i)(?:\bMEX\b|\bMX\b|\[MX\]|\bM[EÉ]XICO\b|\bAZTECA\b|\bLAS\s*ESTRELLAS\b|\bFORO\s*TV\b|\bTELEHIT\b|\bUNICABLE\b|\bTUDN\b|\bCANAL\s*5\b|\bIMAGEN\s*TV\b|\bMILENIO\b|\bMULTIMEDIOS\b|\bBANDAMAX\b|\bDISTRITO\s*COMEDIA\b|\bDE\s*PELICULA\b)""")
    private val COUNTRY_CODE_PER = Regex("""(?i)(?:\bPE\b|\bPER\b|\[PE\]|\bPER[UÚ]\b|\bLATINA\b|\bAMERICA\s*TV\b|\bPANAMERICANA\b|\bWILLAX\b|\bATV\b|\bTV\s*PERU\b|\bL1\s*MAX\b|\bGOL\s*PERU\b)""")
    private val COUNTRY_CODE_ARG = Regex("""(?i)(?:\bARG\b|\[ARG\]|\bARGENTINA\b|\bEL\s*TRECE\b|\bTELEFE\b|\bTYC\b|\bTN\b|\bC5N\b|\bA24\b|\bAMERICA\s*24\b|\bCRONICA\b|\bTV\s*PUBLICA\b)""")
    private val COUNTRY_CODE_BOL = Regex("""(?i)(?:\bBOL\b|\bBO\b|\[BO\]|\bBOLIVIA\b|\bUNITEL\b|\bRED\s*UNO\b|\bBOLIVISION\b|\bATB\b)""")
    private val COUNTRY_CODE_URY = Regex("""(?i)(?:\bURU\b|\bUY\b|\[UY\]|\bURUGUAY\b|\bTELEDOCE\b|\bMONTE\s*CARLO\b|\bCANAL\s*10\s*UY\b)""")
    private val COUNTRY_CODE_PRY = Regex("""(?i)(?:\bPAR\b|\bPY\b|\[PY\]|\bPARAGUAY\b|\bTELEFUTURO\b|\bSNT\b|\bUNICANAL\b)""")
    private val COUNTRY_CODE_PAN = Regex("""(?i)(?:\bPAN\b|\bPA\b|\[PA\]|\bPANAM[AÁ]\b|\bTELEMETRO\b|\bRPC\b|\bSERTV\b)""")
    private val COUNTRY_CODE_PR = Regex("""(?i)(?:\bPR\b|\[PR\]|\bPUERTO\s*RICO\b|\bTELEONCE\b|\bWAPA\b|\bWIPR\b)""")
    private val COUNTRY_CODE_ESP = Regex("""(?i)(?:\bESP\b|\bES\b|\[ES\]|\bESPA[ÑN]A\b|\bTVE\b|\bANTENA\s*3\b|\bLA\s*1\b|\bLA\s*2\b|\bCUATRO\b|\bTELECINCO\b|\bLA\s*SEXTA\b|\bMOVISTAR\b|\bODISEA\b|\bEL\s*GOURMET\b|\bNEOX\b|\bNOVA\b|\bATRES\b)""")
    private val COUNTRY_CODE_CRI = Regex("""(?i)(?:\bCR\b|\[CR\]|\bCOSTA\s*RICA\b|\bTELETICA\b|\bREPRETEL\b|\bTD\s*MAS\b)""")
    private val COUNTRY_CODE_USA = Regex("""(?i)(?:\bUSA\b|\bUS\b|\[US\]|\bESTADOS\s*UNIDOS\b|\bUNIVISION\b|\bTELEMUNDO\b|\bUNIMAS\b|\bGALAVISION\b|\bESTRELLA\s*TV\b|\bABC\b|\bCBS\b|\bNBC\b|\bTBS\b)""")
    private val COUNTRY_CODE_HND = Regex("""(?i)(?:\bHN\b|\bHON\b|\[HN\]|\bHONDURAS\b|\bTELEVICENTRO\b|\bHCH\b)""")
    private val COUNTRY_CODE_SLV = Regex("""(?i)(?:\bSV\b|\bSLV\b|\[SV\]|\bEL\s*SALVADOR\b|\bSALVADOR\b|\bTCS\b)""")
    private val COUNTRY_CODE_DOM = Regex("""(?i)(?:\bDOM\b|\bRD\b|\[DO\]|\bDOMINICANA\b|\bTELEMICRO\b|\bCOLOR\s*VISION\b|\bTELESISTEMA\b|\bANTENA\s*7\b)""")
    private val COUNTRY_CODE_CUB = Regex("""(?i)(?:\bCUB\b|\bCU\b|\[CU\]|\bCUBA\b|\bCUBAVISION\b|\bTELEREBELDE\b|\bMARTI\b)""")
    private val TOPIC_SPORTS = Regex("""(?i)(?:\bESPN\b|\bDSPORTS\b|\bDIRECTV\s*SPORTS\b|\bFOX\s*SPORTS\b|\bWIN\s*SPORTS\b|\bTYC\b|\bTUDN\b|\bLIGA\s*1\b|\bDEPORTE|\bFUTBOL\b|\bNFL\b|\bNBA\b|\bMLB\b|\bUFC\b|\bF1\b|\bDAZN\b|\bGOL\s*TV\b|\bBEIN\b|\bCLARO\s*SPORTS\b|\bTNT\s*SPORTS\b)""")
    private val TOPIC_NEWS = Regex("""(?i)(?:\bCNN\b|\bDW\b|\bNOTICIAS\b|\bNTN\s*24\b|\bFRANCE\s*24\b|\bEURONEWS\b|\bTELESUR\b|\bBBC\b|\bCNBC\b|\bBLOOMBERG\b|\b24\s*HORAS\b|\bC5N\b|\bMILENIO\b|\bCABLENOTICIAS\b)""")
    private val TOPIC_CINEMA = Regex("""(?i)(?:\bHBO\b|\bCINEMAX\b|\bSTAR\s*CHANNEL\b|\bWARNER\b|\bTNT\b|\bAXN\b|\bSONY\b|\bPARAMOUNT\b|\bUNIVERSAL\b|\bAMC\b|\bSTUDIO\s*UNIVERSAL\b|\bTCM\b|\bGOLDEN\b|\bDE\s*PELICULA\b|\bCINE|\bSERIES\b|\bSYFY\b|\bFX\b)""")
    private val TOPIC_KIDS = Regex("""(?i)(?:\bCARTOON\b|\bNICKELODEON\b|\bNICK\s*JR\b|\bDISNEY\b|\bDISCOVERY\s*KIDS\b|\bBABY\s*TV\b|\bCLAN\b|\bINFANTIL\b|\bKIDS\b|\bTOONCAST\b|\bBOOMERANG\b|\bDREAMWORKS\b)""")
    private val TOPIC_MUSIC = Regex("""(?i)(?:\bMTV\b|\bVH1\b|\bHTV\b|\bTELEHIT\b|\bBANDAMAX\b|\bMUSICA\b|\bMÚSICA\b|\bRITMOSON\b)""")
    private val TOPIC_CULTURE = Regex("""(?i)(?:\bDISCOVERY\b|\bNAT\s*GEO\b|\bNATIONAL\s*GEOGRAPHIC\b|\bHISTORY\b|\bANIMAL\s*PLANET\b|\bHGTV\b|\bODISEA\b|\bCULTURA\b|\bDOCUMENTAL\b)""")
    private val TOPIC_RELIGION = Regex("""(?i)(?:\bENLACE\b|\bEWTN\b|\bTBN\b|\bESNE\b|\bMARIA\s*VISION\b|\bRELIGIO|\bCRISTIAN)""")

    fun inferChannelCategory(name: String, originalCategory: String): String {
        val cleanCat = originalCategory.trim()
        if (cleanCat.isNotBlank() &&
            !cleanCat.equals("Todos", ignoreCase = true) &&
            !cleanCat.equals("General", ignoreCase = true)
        ) {
            return cleanCat
        }
        return when {
            COUNTRY_CODE_COL.containsMatchIn(name) -> "Colombia"
            COUNTRY_CODE_VEN.containsMatchIn(name) -> "Venezuela"
            COUNTRY_CODE_ECU.containsMatchIn(name) -> "Ecuador"
            COUNTRY_CODE_CHL.containsMatchIn(name) -> "Chile"
            COUNTRY_CODE_MEX.containsMatchIn(name) -> "México"
            COUNTRY_CODE_PER.containsMatchIn(name) -> "Perú"
            COUNTRY_CODE_ARG.containsMatchIn(name) -> "Argentina"
            COUNTRY_CODE_BOL.containsMatchIn(name) -> "Bolivia"
            COUNTRY_CODE_URY.containsMatchIn(name) -> "Uruguay"
            COUNTRY_CODE_PRY.containsMatchIn(name) -> "Paraguay"
            COUNTRY_CODE_PAN.containsMatchIn(name) -> "Panamá"
            COUNTRY_CODE_PR.containsMatchIn(name) -> "Puerto Rico"
            COUNTRY_CODE_ESP.containsMatchIn(name) -> "España"
            COUNTRY_CODE_CRI.containsMatchIn(name) -> "Costa Rica"
            COUNTRY_CODE_USA.containsMatchIn(name) -> "Estados Unidos"
            COUNTRY_CODE_HND.containsMatchIn(name) -> "Honduras"
            COUNTRY_CODE_SLV.containsMatchIn(name) -> "El Salvador"
            COUNTRY_CODE_DOM.containsMatchIn(name) -> "República Dominicana"
            COUNTRY_CODE_CUB.containsMatchIn(name) -> "Cuba"
            TOPIC_SPORTS.containsMatchIn(name) -> "Deportes"
            TOPIC_NEWS.containsMatchIn(name) -> "Noticias"
            TOPIC_KIDS.containsMatchIn(name) -> "Infantil"
            TOPIC_CINEMA.containsMatchIn(name) -> "Cine y Series"
            TOPIC_MUSIC.containsMatchIn(name) -> "Música"
            TOPIC_CULTURE.containsMatchIn(name) -> "Cultura"
            TOPIC_RELIGION.containsMatchIn(name) -> "Religioso"
            name.contains("24/7") -> "24/7"
            else -> cleanCat.ifBlank { "General" }
        }
    }

    fun channelMatchesCategory(channel: LiveChannel, category: String): Boolean {
        val target = normalizeForSearch(category)
        if (target.isEmpty() || target == "todos") return true

        val storedCat = normalizeForSearch(channel.category)
        if (storedCat == target) return true
        // Support legacy grouped label compatibility if any M3U uses "México / USA"
        if (storedCat == "mexico usa" && (target == "mexico" || target == "estados unidos")) return true

        val inferred = normalizeForSearch(inferChannelCategory(channel.name, "Todos"))
        if (inferred == target) return true

        val name = channel.name
        return when (target) {
            "deportes" -> TOPIC_SPORTS.containsMatchIn(name)
            "noticias" -> TOPIC_NEWS.containsMatchIn(name)
            "cine y series" -> TOPIC_CINEMA.containsMatchIn(name)
            "infantil" -> TOPIC_KIDS.containsMatchIn(name)
            "musica" -> TOPIC_MUSIC.containsMatchIn(name)
            "cultura" -> TOPIC_CULTURE.containsMatchIn(name)
            "religioso" -> TOPIC_RELIGION.containsMatchIn(name)
            "24 7" -> channel.is247 || name.contains("24/7")
            "full hd" -> name.contains("FHD", ignoreCase = true) ||
                name.contains("1080", ignoreCase = true) ||
                name.contains("UHD", ignoreCase = true) ||
                name.contains("4K", ignoreCase = true)
            "centroamerica" -> inferred in setOf("costa rica", "panama", "honduras", "el salvador") ||
                name.contains("GUATEMALA", ignoreCase = true) ||
                name.contains("NICARAGUA", ignoreCase = true)
            else -> false
        }
    }

    fun sanitizeProviderText(raw: String, fallback: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return fallback
        if (!PROVIDER_WORD_REGEX.containsMatchIn(trimmed)) return trimmed
        val cleaned = trimmed
            .replace(PROVIDER_WORD_REGEX, "")
            .replace(Regex("""\s{2,}"""), " ")
            .trim(' ', '-', '·', ':', '|', '.', ',')
        return cleaned.ifEmpty { fallback }
    }

    private val URL_LEAK_REGEX = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)
    private val IP_PORT_LEAK_REGEX = Regex("""/?\b\d{1,3}(?:\.\d{1,3}){3}(?::\d{1,5})?\b""")
    private val HOST_PORT_LEAK_REGEX = Regex(
        """\b[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\.[a-z0-9-]{2,63})+\b(?::\d{1,5})?""",
        RegexOption.IGNORE_CASE
    )
    private val EXCEPTION_CLASS_REGEX = Regex(
        """\b(?:java|javax|okhttp3|okio|android)\.[a-zA-Z0-9_.$]+(?::\s*)?"""
    )

    /**
     * Strips URLs, IP addresses, ports, hostnames, and low-level Java/OkHttp exception details
     * so user-facing UI never leaks server origins or network endpoints.
     */
    fun sanitizeUserErrorMessage(
        raw: String?,
        fallback: String = "No se pudo conectar. Verifica tu conexión a internet e inténtalo de nuevo."
    ): String {
        val text = raw?.trim().orEmpty()
        if (text.isBlank()) return fallback
        val lower = text.lowercase()

        if ("geo_blocked" in lower || "451" in lower || "bloqueo regional" in lower) {
            return "Contenido no disponible en tu región en este momento."
        }
        if ("timeout" in lower || "timed out" in lower || "sockettimeout" in lower) {
            return "Tiempo de espera agotado. Verifica tu conexión e inténtalo de nuevo."
        }
        if ("failed to connect" in lower ||
            "unable to resolve host" in lower ||
            "unknownhost" in lower ||
            "connectexception" in lower ||
            "no route to host" in lower ||
            "network is unreachable" in lower ||
            "connection refused" in lower ||
            "connection reset" in lower ||
            "software caused connection abort" in lower ||
            "broken pipe" in lower ||
            "eofexception" in lower ||
            "ssl" in lower ||
            "certpath" in lower ||
            "handshake" in lower ||
            "econn" in lower ||
            "enetunreach" in lower
        ) {
            return "Sin conexión estable con el servicio. Revisa tu internet e inténtalo de nuevo."
        }
        if ("http " in lower && Regex("""\b[45]\d{2}\b""").containsMatchIn(lower)) {
            return "El servicio no está disponible temporalmente. Intenta de nuevo en unos momentos."
        }

        val hasOriginLeak = URL_LEAK_REGEX.containsMatchIn(text) ||
            IP_PORT_LEAK_REGEX.containsMatchIn(text) ||
            HOST_PORT_LEAK_REGEX.containsMatchIn(text) ||
            EXCEPTION_CLASS_REGEX.containsMatchIn(text) ||
            PROVIDER_WORD_REGEX.containsMatchIn(text)

        if (!hasOriginLeak) {
            return text
        }

        var cleaned = URL_LEAK_REGEX.replace(text, "")
        cleaned = IP_PORT_LEAK_REGEX.replace(cleaned, "")
        cleaned = HOST_PORT_LEAK_REGEX.replace(cleaned, "")
        cleaned = EXCEPTION_CLASS_REGEX.replace(cleaned, "")
        cleaned = PROVIDER_WORD_REGEX.replace(cleaned, "")
        cleaned = cleaned
            .replace(Regex("""\(\s*\)"""), "")
            .replace(Regex("""\s{2,}"""), " ")
            .trim(' ', '-', '·', ':', '|', '.', ',', '/', '(', ')')

        return if (cleaned.length < 12 || cleaned.endsWith("al", ignoreCase = true) || cleaned.endsWith("con", ignoreCase = true)) {
            fallback
        } else {
            cleaned
        }
    }

    fun parseM3uPlaylist(
        rawContent: String,
        sourceId: String,
        startingChannelNumber: Int = 100
    ): List<LiveChannel> {
        val lines = rawContent.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val channels = mutableListOf<LiveChannel>()
        var pendingName = ""
        var pendingGroup = "General"
        var pendingLogo = ""
        var nextNum = startingChannelNumber

        for (line in lines) {
            if (line.startsWith("#EXTINF", ignoreCase = true)) {
                pendingName = line.substringAfterLast(',', "").trim().ifEmpty { "Canal $nextNum" }
                pendingGroup = extractAttr(line, "group-title").ifEmpty { "General" }
                pendingLogo = extractAttr(line, "tvg-logo")
            } else if (!line.startsWith("#")) {
                if (line.startsWith("http://", ignoreCase = true) ||
                    line.startsWith("https://", ignoreCase = true)
                ) {
                    val safeName = pendingName.ifEmpty { "Stream $nextNum" }
                    val resolvedCategory = inferChannelCategory(safeName, pendingGroup)
                    if (!isProhibitedAdultEntry(safeName, resolvedCategory, line)) {
                        channels += LiveChannel(
                            id = "${sourceId}_${nextNum}_${safeName.hashCode()}",
                            number = nextNum,
                            name = safeName,
                            category = resolvedCategory,
                            logoUrl = pendingLogo,
                            streamUrl = line,
                            is247 = resolvedCategory.contains("24/7", ignoreCase = true) || safeName.contains("24/7"),
                            sourceId = sourceId,
                            isAdult = false
                        )
                    }
                    nextNum++
                    pendingName = ""
                    pendingGroup = "General"
                    pendingLogo = ""
                }
            }
        }
        return channels
    }

    private fun extractAttr(line: String, attrName: String): String {
        val regex = Regex("""$attrName\s*=\s*"([^"]*)"""", RegexOption.IGNORE_CASE)
        return regex.find(line)?.groupValues?.getOrNull(1)?.trim().orEmpty()
    }

    fun parseVodCatalogJson(rawJson: String): List<MediaItem> {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) return emptyList()

        val array: JSONArray = when {
            trimmed.startsWith("[") -> JSONArray(trimmed)
            trimmed.startsWith("{") -> extractArrayFromObject(JSONObject(trimmed))
            else -> return emptyList()
        }

        val parsed = mutableListOf<MediaItem>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val rawTitle = firstNonEmpty(
                obj,
                "title", "name", "programName", "programTitle", "original_title"
            )
            if (rawTitle.isEmpty()) continue
            val title = cleanVodProgramTitle(rawTitle)

            val id = firstNonEmpty(
                obj,
                "id", "vodId", "programId", "program_id", "tmdb_id"
            ).ifEmpty { "custom_${i}_${title.hashCode()}" }

            val rawCategory = firstNonEmpty(
                obj,
                "category", "section", "collection", "homeSection"
            )
            val rawRailName = obj.optString("railName").ifEmpty {
                rawCategory.split(',').firstOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: "Catálogo Externo"
            }
            val railName = sanitizeProviderText(rawRailName, "Catálogo Externo")

            val sections = mapSections(rawCategory, title)
            val rawType = firstNonEmpty(obj, "kind", "type", "media_type", "programType")
            val kind = inferKind(rawType, sections, rawTitle)
            val isSeries = kind == MediaKind.SERIES ||
                kind == MediaKind.NOVELA ||
                HomeTab.SERIES in sections ||
                HomeTab.NOVELAS in sections ||
                rawType.trim().lowercase() in SERIES_PORTAL_TYPES ||
                hasExplicitSeasonOrEpisodeMarker(rawTitle)
            val rating = firstDouble(obj, "score", "vote_average", "rating", "movieRate", "programScore", default = 7.8)
            val year = parseYear(firstNonEmpty(obj, "year", "release_year", "programYear", "release_date"))
            val duration = obj.optInt("duration", obj.optInt("runtime", obj.optInt("runtimeMinutes", 95))).coerceAtLeast(1)

            val genres = parseStringList(obj, "genres", "genre")
                .filterNot { PROVIDER_WORD_REGEX.containsMatchIn(it) }
                .ifEmpty { listOf(if (isSeries) "Serie" else "Cine") }
            val cast = parseStringList(obj, "actors", "cast")
            val director = sanitizeProviderText(obj.optString("director", ""), "Mi TV +")
            val synopsis = sanitizeProviderText(
                firstNonEmpty(obj, "synopsis", "overview", "description", "programUpdateContent"),
                "Título disponible desde catálogo configurado."
            )

            val posterUrl = firstNonEmpty(
                obj,
                "posterUrl", "poster_url", "poster", "poster_path", "image", "imageUrl", "cover", "coverUrl", "programPoster", "programImage"
            )
            val landscapeUrl = firstNonEmpty(
                obj,
                "landscapeUrl", "landscape_url", "landscape"
            )
            val backdropUrl = firstNonEmpty(
                obj,
                "backdropUrl", "backdrop_url", "backdrop", "backdrop_path"
            ).ifEmpty { landscapeUrl.ifEmpty { posterUrl } }
            val streamUrl = firstNonEmpty(obj, "streamUrl", "stream_url", "url")

            if (streamUrl.isEmpty()) continue
            if (isProhibitedAdultEntry(title, rawCategory, railName, genres.joinToString(" "))) {
                continue
            }

            val rawCountry = firstNonEmpty(obj, "country", "area", "areaName", "countryName", "origin", "pais", "region")
            val resolvedCountry = normalizeCountryName(rawCountry)
                .ifEmpty { inferCountryFromHint(railName, genres) }

            parsed += ensureConsistentMediaClassification(
                MediaItem(
                    id = id,
                    title = title,
                    year = year,
                    rating = rating,
                    durationMinutes = duration,
                    kind = kind,
                    sections = sections,
                    railName = railName,
                    genres = genres,
                    director = director,
                    cast = cast,
                    synopsis = synopsis,
                    posterUrl = posterUrl,
                    backdropUrl = backdropUrl,
                    streamUrl = streamUrl,
                    is2026Release = year >= 2026 || RELEASE_RAIL_REGEX.containsMatchIn(railName),
                    portalType = if (isSeries) "teleplay" else "movie",
                    country = resolvedCountry,
                    railNames = listOf(railName),
                    landscapeUrl = landscapeUrl
                )
            )
        }
        return normalizeCatalogItems(parsed)
    }

    fun serializeCatalogCacheJson(items: List<MediaItem>): String {
        val arr = JSONArray()
        for (item in items) {
            val obj = JSONObject()
            obj.put("id", item.id)
            obj.put("title", cleanVodProgramTitle(item.title))
            obj.put("year", item.year)
            obj.put("rating", item.rating)
            obj.put("durationMinutes", item.durationMinutes)
            obj.put("kind", item.kind.name)
            obj.put("sections", JSONArray(item.sections.map { it.name }))
            obj.put("railName", item.railName)
            obj.put("railNames", JSONArray(item.effectiveRailNames))
            obj.put("genres", JSONArray(item.genres))
            obj.put("director", item.director)
            obj.put("cast", JSONArray(item.cast))
            obj.put("synopsis", item.synopsis)
            obj.put("posterUrl", item.posterUrl)
            obj.put("backdropUrl", item.backdropUrl)
            obj.put("landscapeUrl", item.landscapeUrl)
            obj.put("streamUrl", item.streamUrl)
            obj.put("is2026Release", item.is2026Release)
            obj.put("portalType", item.portalType)
            obj.put("isPortal", item.isPortal)
            obj.put("isMovieZone", item.isMovieZone)
            obj.put("alias", item.alias)
            obj.put("country", item.country)
            obj.put("releaseDateMs", item.releaseDateMs)
            obj.put("catalogPublishedAtMs", item.catalogPublishedAtMs)
            arr.put(obj)
        }
        return arr.toString()
    }

    fun parseCatalogCacheJson(rawJson: String): List<MediaItem> {
        val trimmed = rawJson.trim()
        if (!trimmed.startsWith("[")) return emptyList()
        val arr = runCatching { JSONArray(trimmed) }.getOrNull() ?: return emptyList()
        val out = ArrayList<MediaItem>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id", "").trim()
            val title = cleanVodProgramTitle(obj.optString("title", ""))
            if (id.isEmpty() || title.isEmpty()) continue
            val kind = runCatching { MediaKind.valueOf(obj.optString("kind", "MOVIE")) }.getOrDefault(MediaKind.MOVIE)
            val secArr = obj.optJSONArray("sections")
            val sections = buildSet {
                if (secArr != null) {
                    for (s in 0 until secArr.length()) {
                        runCatching { HomeTab.valueOf(secArr.optString(s)) }.getOrNull()?.let { add(it) }
                    }
                }
            }.ifEmpty { setOf(HomeTab.MOVIES) }
            val genres = parseStringList(obj, "genres").ifEmpty { listOf("Cine") }
            val cast = parseStringList(obj, "cast")
            val railName = sanitizeProviderText(obj.optString("railName", "Destacados"), "Destacados")
            val parsedRailNames = parseStringList(obj, "railNames")
                .map { sanitizeProviderText(it, "") }
                .filter { it.isNotEmpty() }
                .ifEmpty { listOf(railName) }
                .distinct()
            if (isProhibitedAdultEntry(title, obj.optString("alias", ""), railName, genres.joinToString(" "))) {
                continue
            }
            val rawCountry = obj.optString("country", "").trim()
            val country = normalizeCountryName(rawCountry)
                .ifEmpty { inferCountryFromHint(railName, genres) }
            out += MediaItem(
                id = id,
                title = title,
                year = obj.optInt("year", 0),
                rating = obj.optDouble("rating", 7.5),
                durationMinutes = obj.optInt("durationMinutes", 95).coerceAtLeast(1),
                kind = kind,
                sections = sections,
                railName = railName,
                genres = genres,
                director = sanitizeProviderText(obj.optString("director", ""), "Mi TV +"),
                cast = cast,
                synopsis = sanitizeProviderText(obj.optString("synopsis", ""), "Disponible en Mi TV +."),
                posterUrl = obj.optString("posterUrl", ""),
                backdropUrl = obj.optString("backdropUrl", ""),
                streamUrl = obj.optString("streamUrl", ""),
                is2026Release = obj.optBoolean("is2026Release", false),
                portalType = obj.optString("portalType", "movie"),
                isPortal = obj.optBoolean("isPortal", false),
                isMovieZone = obj.optBoolean("isMovieZone", false),
                alias = obj.optString("alias", ""),
                country = country,
                railNames = parsedRailNames,
                landscapeUrl = obj.optString("landscapeUrl", ""),
                releaseDateMs = obj.optLong("releaseDateMs", 0L),
                catalogPublishedAtMs = obj.optLong("catalogPublishedAtMs", 0L)
            )
        }
        return normalizeCatalogItems(out)
    }

    fun parseCatalogDateMs(raw: String): Long {
        val clean = raw.trim()
        if (clean.isEmpty() || clean == "—" || clean.equals("null", ignoreCase = true)) return 0L
        clean.toLongOrNull()?.let { num ->
            return when {
                num >= 1_000_000_000_000L -> num
                num in 100_000_000L..9_999_999_999L -> num * 1000L
                else -> 0L
            }
        }
        val tz = java.util.TimeZone.getTimeZone("America/Havana")
        val ymd = Regex("""(19\d{2}|20\d{2})[-/](\d{1,2})(?:[-/](\d{1,2}))?""").find(clean)
        if (ymd != null) {
            val y = ymd.groupValues[1].toIntOrNull() ?: return 0L
            val m = (ymd.groupValues[2].toIntOrNull() ?: 1).coerceIn(1, 12)
            val d = (ymd.groupValues[3].toIntOrNull() ?: 1).coerceIn(1, 31)
            val hms = Regex("""(\d{1,2}):(\d{2})(?::(\d{2}))?""").find(clean)
            val cal = java.util.Calendar.getInstance(tz).apply {
                clear()
                set(y, m - 1, d, hms?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0, hms?.groupValues?.getOrNull(2)?.toIntOrNull() ?: 0, hms?.groupValues?.getOrNull(3)?.toIntOrNull() ?: 0)
            }
            return cal.timeInMillis
        }
        val dmy = Regex("""(\d{1,2})[-/](\d{1,2})[-/](19\d{2}|20\d{2})""").find(clean)
        if (dmy != null) {
            val d = (dmy.groupValues[1].toIntOrNull() ?: 1).coerceIn(1, 31)
            val m = (dmy.groupValues[2].toIntOrNull() ?: 1).coerceIn(1, 12)
            val y = dmy.groupValues[3].toIntOrNull() ?: return 0L
            val cal = java.util.Calendar.getInstance(tz).apply {
                clear()
                set(y, m - 1, d, 0, 0, 0)
            }
            return cal.timeInMillis
        }
        return 0L
    }

    private val SERIES_PORTAL_TYPES = setOf(
        "teleplay", "series", "serie", "tvshows", "tvshow", "tv",
        "serial", "novels", "novela", "collections", "miniseries", "mini-series",
        "animes", "ep", "episode"
    )

    private val NOVELA_CANDIDATE_REGEX = Regex(
        """(novela|telenovela|turqu|turca|turco|corean|dorama|kdrama|k-drama)""",
        RegexOption.IGNORE_CASE
    )

    fun isNovelaCandidate(item: MediaItem, extraText: String = ""): Boolean {
        if (item.kind == MediaKind.NOVELA || HomeTab.NOVELAS in item.sections) return true
        val haystack = buildString {
            append(item.railName).append(' ')
            append(item.genres.joinToString(" ")).append(' ')
            append(item.title).append(' ')
            append(item.alias).append(' ')
            append(extraText)
        }
        return NOVELA_CANDIDATE_REGEX.containsMatchIn(haystack)
    }

    fun ensureConsistentMediaClassification(item: MediaItem): MediaItem {
        val cleanedTitle = cleanVodProgramTitle(item.title).ifBlank { item.title.trim() }
        val pType = item.portalType.trim().lowercase()
        val isNonAnimeCartoon = HomeTab.ANIME in item.sections && isNonAnimeFamilyCartoon(cleanedTitle)
        val isSeries = item.seasons.isNotEmpty() ||
            pType in SERIES_PORTAL_TYPES ||
            item.kind == MediaKind.SERIES ||
            item.kind == MediaKind.NOVELA ||
            HomeTab.SERIES in item.sections ||
            HomeTab.NOVELAS in item.sections ||
            hasExplicitSeasonOrEpisodeMarker(item.title) ||
            hasExplicitSeasonOrEpisodeMarker(item.alias)

        val resolvedSections = buildSet {
            addAll(item.sections)
            if (isNonAnimeCartoon) {
                remove(HomeTab.ANIME)
                add(HomeTab.KIDS)
            }
            if (isSeries) {
                remove(HomeTab.MOVIES)
                if (HomeTab.FEATURED !in this &&
                    HomeTab.ANIME !in this &&
                    HomeTab.KIDS !in this &&
                    HomeTab.NOVELAS !in this
                ) {
                    add(HomeTab.SERIES)
                }
            } else {
                remove(HomeTab.SERIES)
                remove(HomeTab.NOVELAS)
                if (HomeTab.FEATURED !in this &&
                    HomeTab.ANIME !in this &&
                    HomeTab.KIDS !in this
                ) {
                    add(HomeTab.MOVIES)
                }
            }
            if (isEmpty()) {
                add(if (isSeries) HomeTab.SERIES else HomeTab.MOVIES)
            }
        }

        val resolvedKind = when {
            isNonAnimeCartoon -> MediaKind.KIDS
            HomeTab.ANIME in resolvedSections -> MediaKind.ANIME
            HomeTab.KIDS in resolvedSections -> MediaKind.KIDS
            HomeTab.NOVELAS in resolvedSections -> MediaKind.NOVELA
            isSeries -> MediaKind.SERIES
            else -> MediaKind.MOVIE
        }

        val resolvedPortalType = if (isSeries) {
            if (pType in SERIES_PORTAL_TYPES) item.portalType else "teleplay"
        } else {
            if (pType.isNotEmpty() && pType !in SERIES_PORTAL_TYPES) item.portalType else "movie"
        }

        return if (cleanedTitle == item.title &&
            resolvedKind == item.kind &&
            resolvedSections == item.sections &&
            resolvedPortalType == item.portalType
        ) {
            item
        } else {
            item.copy(
                title = cleanedTitle,
                kind = resolvedKind,
                sections = resolvedSections,
                portalType = resolvedPortalType
            )
        }
    }

    /**
     * Implements catalog-ux-recovery rules:
     * - Strips any adult/pornographic entries unconditionally.
     * - Preserves first rail/row assignment when duplicate IDs appear across rails.
     * - Reassigns non-anime Western family cartoons out of ANIME into KIDS.
     * - Enforces strict Movie vs. Series section/kind/portalType consistency.
     */
    fun normalizeCatalogItems(items: List<MediaItem>): List<MediaItem> {
        val safeItems = items.filterNot { item ->
            item.isAdultContent || isProhibitedAdultEntry(
                item.title,
                item.alias,
                item.railName,
                item.genres.joinToString(" ")
            )
        }
        return deduplicatePreservingFirstRow(safeItems).map { ensureConsistentMediaClassification(it) }
    }

    fun isNonAnimeFamilyCartoon(title: String): Boolean {
        return NON_ANIME_TITLE_REGEX.containsMatchIn(title)
    }

    fun deduplicatePreservingFirstRow(items: List<MediaItem>): List<MediaItem> {
        val seen = linkedMapOf<String, MediaItem>()
        for (item in items) {
            val existing = seen[item.id]
            if (existing == null) {
                seen[item.id] = item
            } else {
                val mergedIsSeries = existing.isSeriesLike || item.isSeriesLike
                val mergedSections = (existing.sections + item.sections).let { secs ->
                    if (mergedIsSeries) secs - HomeTab.MOVIES else secs - HomeTab.SERIES - HomeTab.NOVELAS
                }.ifEmpty {
                    setOf(if (mergedIsSeries) HomeTab.SERIES else HomeTab.MOVIES)
                }
                val mergedGenres = (existing.genres + item.genres)
                    .filter { it.isNotBlank() }
                    .distinct()
                    .let { combined ->
                        val specific = combined.filterNot {
                            it.equals("Cine", ignoreCase = true) || it.equals("Serie", ignoreCase = true)
                        }
                        specific.ifEmpty { combined }
                    }
                val mergedRailNames = (existing.effectiveRailNames + item.effectiveRailNames)
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .distinct()
                seen[item.id] = ensureConsistentMediaClassification(
                    existing.copy(
                        year = maxOf(existing.year, item.year),
                        is2026Release = existing.is2026Release || item.is2026Release,
                        releaseDateMs = maxOf(existing.releaseDateMs, item.releaseDateMs),
                        catalogPublishedAtMs = maxOf(existing.catalogPublishedAtMs, item.catalogPublishedAtMs),
                        sections = mergedSections,
                        portalType = if (mergedIsSeries) "teleplay" else existing.portalType,
                        seasons = existing.seasons.ifEmpty { item.seasons },
                        genres = mergedGenres,
                        posterUrl = existing.posterUrl.ifEmpty { item.posterUrl },
                        backdropUrl = existing.backdropUrl.ifEmpty { item.backdropUrl },
                        landscapeUrl = existing.landscapeUrl.ifEmpty { item.landscapeUrl },
                        synopsis = existing.synopsis.ifEmpty { item.synopsis },
                        alias = existing.alias.ifEmpty { item.alias },
                        country = existing.country.ifBlank { item.country },
                        railNames = mergedRailNames
                    )
                )
            }
        }
        return seen.values.toList()
    }

    private val POPULAR_RAIL_REGEX = Regex(
        """(top\s*15|popular|tendencia|taquilla|recomendad|destacad)""",
        RegexOption.IGNORE_CASE
    )

    fun normalizeForSearch(text: String): String {
        val decomposed = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
        return decomposed
            .replace(Regex("""\p{Mn}+"""), "")
            .replace(Regex("""[^a-z0-9\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private val RES_DIM_REGEX = Regex("""\d{3,4}\s*[x×]\s*(\d{3,4})""")
    private val RES_2160_REGEX = Regex("""\b(4k|uhd|2160p?)\b""", RegexOption.IGNORE_CASE)
    private val RES_1440_REGEX = Regex("""\b1440p?\b""", RegexOption.IGNORE_CASE)
    private val RES_1080_REGEX = Regex("""\b1080p?\b|\bfhd\b""", RegexOption.IGNORE_CASE)
    private val RES_720_REGEX = Regex("""\b720p?\b|\bhd\b""", RegexOption.IGNORE_CASE)
    private val RES_540_REGEX = Regex("""\b540p?\b""", RegexOption.IGNORE_CASE)
    private val RES_480_REGEX = Regex("""\b480p?\b|\bsd\b""", RegexOption.IGNORE_CASE)
    private val RES_360_REGEX = Regex("""\b360p?\b""", RegexOption.IGNORE_CASE)

    /**
     * Parses a video vertical resolution height (e.g. 2160, 1080, 720, 480, 360) from text,
     * dimensions, width, or bitrate (accepting both kbps and bps). Returns 0 if genuinely unknown.
     */
    fun parseResolutionHeight(
        rawText: String,
        heightPx: Int = 0,
        widthPx: Int = 0,
        bitrateBps: Long = 0L
    ): Int {
        if (heightPx > 0) return heightPx
        val text = rawText.trim().lowercase()
        if (text.isNotEmpty()) {
            val dimMatch = RES_DIM_REGEX.find(text)
            val dimH = dimMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (dimH != null && dimH > 0) return dimH
            when {
                RES_2160_REGEX.containsMatchIn(text) -> return 2160
                RES_1440_REGEX.containsMatchIn(text) -> return 1440
                RES_1080_REGEX.containsMatchIn(text) -> return 1080
                RES_720_REGEX.containsMatchIn(text) -> return 720
                RES_540_REGEX.containsMatchIn(text) -> return 540
                RES_480_REGEX.containsMatchIn(text) -> return 480
                RES_360_REGEX.containsMatchIn(text) -> return 360
            }
        }
        if (widthPx > 0) {
            return when {
                widthPx >= 3600 -> 2160
                widthPx >= 2400 -> 1440
                widthPx >= 1800 -> 1080
                widthPx >= 1200 -> 720
                widthPx >= 900 -> 540
                widthPx >= 640 -> 480
                else -> 360
            }
        }
        if (bitrateBps > 0L) {
            val normalizedBps = if (bitrateBps in 1L..25_000L) bitrateBps * 1000L else bitrateBps
            return when {
                normalizedBps >= 8_500_000L -> 2160
                normalizedBps >= 3_800_000L -> 1080
                normalizedBps >= 1_600_000L -> 720
                normalizedBps >= 700_000L -> 480
                else -> 360
            }
        }
        return 0
    }

    /**
     * Picks the best index from [heights] for [preferredHeight].
     * - When [preferredHeight] <= 0 (Auto), picks the highest known positive height (or 0).
     * - When [preferredHeight] is in 1..900 (e.g. 720p default), prefers closest <= 900p over 1080p+.
     * - Unknown heights (<= 0) are heavily penalized so they never beat valid resolutions.
     */
    fun selectBestHeightIndex(
        heights: List<Int>,
        preferredHeight: Int
    ): Int {
        if (heights.size <= 1) return 0
        if (preferredHeight <= 0) {
            return heights.withIndex()
                .filter { it.value > 0 }
                .maxByOrNull { it.value }
                ?.index ?: 0
        }
        val best = heights.withIndex().minByOrNull { (_, h) ->
            when {
                h <= 0 -> 10_000
                preferredHeight in 1..900 -> when {
                    abs(h - preferredHeight) <= 40 -> abs(h - preferredHeight)
                    h in 1..900 -> 500 + abs(preferredHeight - h)
                    else -> 5_000 + abs(h - preferredHeight)
                }
                else -> when {
                    abs(h - preferredHeight) <= 40 -> abs(h - preferredHeight)
                    h <= preferredHeight -> 500 + (preferredHeight - h)
                    else -> 3_000 + (h - preferredHeight)
                }
            }
        }
        return best?.index ?: 0
    }

    /**
     * Picks the variant index matching [preferredHeight] (720p default, preferring closest <= 900p
     * rather than Full HD 1080p when [preferredHeight] is in 1..900).
     */
    fun selectBestVariantIndex(
        variants: List<StreamQualityVariant>,
        preferredHeight: Int
    ): Int {
        if (variants.size <= 1) return 0
        return selectBestHeightIndex(variants.map { it.heightPx }, preferredHeight)
    }

    /**
     * Ranks items by newest release + popularity/rating, prioritizing movies on FEATURED/MOVIES.
     */
    fun rankNewestAndPopular(items: List<MediaItem>, tab: HomeTab): List<MediaItem> {
        if (items.isEmpty()) return emptyList()
        return items.sortedWith(
            compareByDescending<MediaItem> { item ->
                if (tab == HomeTab.FEATURED) {
                    !item.isSeriesLike && item.kind == MediaKind.MOVIE
                } else {
                    true
                }
            }.thenByDescending { item ->
                if (tab == HomeTab.FEATURED) !item.isSeriesLike else true
            }.thenByDescending { item ->
                when {
                    item.year >= 2026 || item.is2026Release || RELEASE_RAIL_REGEX.containsMatchIn(item.railName) -> 3
                    item.year >= 2024 || POPULAR_RAIL_REGEX.containsMatchIn(item.railName) -> 2
                    item.year >= 2020 -> 1
                    else -> 0
                }
            }.thenByDescending { it.year }
                .thenByDescending { it.rating }
                .thenByDescending { if (it.backdropUrl.isNotBlank() || it.posterUrl.isNotBlank()) 1 else 0 }
        )
    }

    /**
     * Selects up to [count] items for the large top Hero Bento showcase:
     * - On FEATURED/MOVIES/SERIES/NOVELAS, prioritizes the portal's release/estrenos row
     *   (or row 0 if unavailable) in portal order, then newest/popular items.
     * - On KIDS and ANIME, respects the section's own curated first row rather than
     *   pulling cross-category 2026 releases.
     * - Deduplicates by base program title so multiple seasons of the same series do not crowd the hero.
     */
    fun selectHeroItems(
        items: List<MediaItem>,
        tab: HomeTab,
        count: Int = 6
    ): List<MediaItem> {
        if (items.isEmpty()) return emptyList()
        val valid = items.filter {
            it.landscapeUrl.isNotBlank() || it.backdropUrl.isNotBlank() || it.posterUrl.isNotBlank()
        }.ifEmpty { items }

        val explicitBanner = if (tab == HomeTab.FEATURED) {
            valid.filter {
                it.railName.equals("Destacados", ignoreCase = true) ||
                    it.railName.equals("Cabecera · Destacados", ignoreCase = true)
            }
        } else {
            emptyList()
        }

        val preferNewReleases = tab != HomeTab.KIDS && tab != HomeTab.ANIME
        val curated = if (explicitBanner.isNotEmpty()) {
            explicitBanner
        } else {
            val rowOrder = valid.map { it.railName.trim() }.filter { it.isNotEmpty() }.distinct()
            val heroRow = if (preferNewReleases) {
                rowOrder.firstOrNull { row ->
                    RELEASE_RAIL_REGEX.containsMatchIn(row) || row.equals("2025", ignoreCase = true)
                } ?: rowOrder.firstOrNull()
            } else {
                rowOrder.firstOrNull()
            }
            if (heroRow != null) {
                valid.filter { item ->
                    item.railName.trim().equals(heroRow, ignoreCase = true) ||
                        item.effectiveRailNames.any { r -> r.trim().equals(heroRow, ignoreCase = true) }
                }
            } else {
                emptyList()
            }
        }

        val curatedIds = curated.mapTo(HashSet()) { it.id }
        val others = rankNewestAndPopular(valid.filterNot { it.id in curatedIds }, tab)
        val combined = curated + others

        val picked = mutableListOf<MediaItem>()
        val seenIds = HashSet<String>()
        val seenBaseTitles = HashSet<String>()
        for (item in combined) {
            if (!seenIds.add(item.id)) continue
            val baseKey = normalizeForSearch(cleanVodProgramTitle(item.title.ifBlank { item.alias }))
            if (baseKey.isNotEmpty() && !seenBaseTitles.add(baseKey)) continue
            picked += item
            if (picked.size >= count) break
        }
        return picked
    }

    /**
     * Builds the portal API's own Destacados header ("cabecera propia de la API") as a standard
     * list of poster items (following the original masnew_featured curation: banner/head rows if
     * returned, otherwise the portal's release/estrenos row or row 0 of masnew_featured in portal
     * order, topped up from featured items).
     */
    fun selectApiFeaturedHeaderItems(
        items: List<MediaItem>,
        maxCount: Int = 10
    ): List<MediaItem> {
        if (items.isEmpty()) return emptyList()
        val featuredOnly = items.filter { HomeTab.FEATURED in it.sections }.ifEmpty { items }
        val explicitBanner = featuredOnly.filter {
            it.railName.equals("Destacados", ignoreCase = true) ||
                it.railName.equals("Cabecera · Destacados", ignoreCase = true)
        }
        if (explicitBanner.isNotEmpty()) {
            return explicitBanner.distinctBy { it.id }.take(maxCount)
        }

        val rowOrder = featuredOnly.map { it.railName.trim() }.filter { it.isNotEmpty() }.distinct()
        val headerRow = rowOrder.firstOrNull { row ->
            RELEASE_RAIL_REGEX.containsMatchIn(row) || row.equals("2025", ignoreCase = true)
        } ?: rowOrder.firstOrNull()

        val curated = if (headerRow != null) {
            featuredOnly.filter { it.railName.trim().equals(headerRow, ignoreCase = true) }
        } else {
            emptyList()
        }
        val remainingRanked = rankNewestAndPopular(
            featuredOnly.filterNot { it in curated },
            HomeTab.FEATURED
        )
        val combined = curated + remainingRanked
        val seenIds = HashSet<String>()
        val seenTitles = HashSet<String>()
        val picked = mutableListOf<MediaItem>()
        for (item in combined) {
            if (!seenIds.add(item.id)) continue
            val normTitle = normalizeForSearch(cleanVodProgramTitle(item.title))
            if (normTitle.isNotEmpty() && !seenTitles.add(normTitle)) continue
            picked += item
            if (picked.size >= maxCount) break
        }
        return picked
    }

    /**
     * Returns rotation pool strictly excluding titles already displayed in the Bento grid.
     */
    fun unseenHeroRotation(pool: List<MediaItem>, shownItems: List<MediaItem>): List<MediaItem> {
        val shownIds = shownItems.map { it.id }.toSet()
        return pool.filterNot { it.id in shownIds }
    }

    data class RankedVodMatch(val item: MediaItem, val isExact: Boolean)
    data class RankedChannelMatch(val channel: LiveChannel, val isExact: Boolean)

    private val CANONICAL_GENRE_GROUPS: List<Set<String>> = listOf(
        setOf("accion", "action"),
        setOf("aventura", "adventure"),
        setOf("comedia", "comedy"),
        setOf("drama"),
        setOf("terror", "horror", "miedo"),
        setOf("ciencia ficcion", "sci fi", "scifi", "science fiction"),
        setOf("animacion", "animation", "cartoon", "caricatura", "caricaturas"),
        setOf("documental", "documentary", "docuseries"),
        setOf("romance", "romantica", "romantico", "romantic"),
        setOf("suspenso", "suspense", "thriller"),
        setOf("crimen", "crime", "policiaca", "policiaco"),
        setOf("fantasia", "fantasy"),
        setOf("misterio", "mystery"),
        setOf("guerra", "war", "belica", "belico"),
        setOf("historia", "history", "historica", "historico"),
        setOf("musica", "music", "musical"),
        setOf("familia", "family", "familiar", "infantil", "kids", "ninos"),
        setOf("deporte", "deportes", "sport", "sports"),
        setOf("biografia", "biography"),
        setOf("western", "vaqueros", "oeste"),
        setOf("reality", "reality tv"),
        setOf("novela", "novelas", "telenovela", "telenovelas", "dorama", "kdrama"),
        setOf("anime")
    )

    private val SEARCH_GENRE_BY_TERM: Map<String, Set<String>> = buildMap {
        for (group in CANONICAL_GENRE_GROUPS) {
            for (term in group) {
                put(term, group)
            }
        }
    }

    private val MOVIE_TYPE_QUERY_TOKENS = setOf("pelicula", "peliculas", "cine", "movie", "movies")
    private val SERIES_TYPE_QUERY_TOKENS = setOf("serie", "series")
    private val NOVELA_TYPE_QUERY_TOKENS = setOf("novela", "novelas", "telenovela", "telenovelas")

    private fun containsWholeTerm(normalizedText: String, normalizedTerm: String): Boolean {
        if (normalizedText.isEmpty() || normalizedTerm.isEmpty()) return false
        return " $normalizedText ".contains(" $normalizedTerm ")
    }

    fun rankVodSearchResults(query: String, items: List<MediaItem>): List<RankedVodMatch> {
        val qNorm = normalizeForSearch(query)
        if (qNorm.isEmpty()) return emptyList()
        val rawTokens = qNorm.split(' ').filter { it.isNotEmpty() }

        var requiredSeriesFilter: Boolean? = null
        var requireNovelaFilter = false
        val remainingTokens = mutableListOf<String>()
        for (token in rawTokens) {
            when {
                token in MOVIE_TYPE_QUERY_TOKENS -> requiredSeriesFilter = false
                token in SERIES_TYPE_QUERY_TOKENS -> requiredSeriesFilter = true
                token in NOVELA_TYPE_QUERY_TOKENS -> {
                    requiredSeriesFilter = true
                    requireNovelaFilter = true
                    remainingTokens += token
                }
                else -> remainingTokens += token
            }
        }

        // If user literally searched a single word like "Cine" vs "Películas", check whether it's a pure type filter.
        val isPureTypeFilter = remainingTokens.isEmpty() && (requiredSeriesFilter != null || requireNovelaFilter)
        val effectiveNorm = if (remainingTokens.isNotEmpty()) remainingTokens.joinToString(" ") else qNorm
        val wholeQueryGenreGroup = SEARCH_GENRE_BY_TERM[effectiveNorm]
        val isSingleGenreQuery = wholeQueryGenreGroup != null

        val scored = mutableListOf<Triple<MediaItem, Int, Double>>()
        for (rawItem in items) {
            if (rawItem.isAdultContent || isProhibitedAdultEntry(rawItem.title, rawItem.alias, rawItem.railName)) continue
            val item = ensureConsistentMediaClassification(rawItem)
            val itemIsSeries = item.isSeriesLike || item.seasons.isNotEmpty()

            if (requiredSeriesFilter == false && itemIsSeries) continue
            if (requiredSeriesFilter == true && !itemIsSeries) continue

            val normTitle = normalizeForSearch(item.title)
            val normAlias = normalizeForSearch(item.alias)
            val normGenresList = item.genres.map { normalizeForSearch(it) }.filter { it.isNotEmpty() }
            val genresNorm = normGenresList.joinToString(" ")
            val railNorm = normalizeForSearch(item.railName)

            if (requireNovelaFilter) {
                val isNovela = item.kind == MediaKind.NOVELA ||
                    HomeTab.NOVELAS in item.sections ||
                    containsWholeTerm(genresNorm, "novela") ||
                    containsWholeTerm(genresNorm, "telenovela") ||
                    containsWholeTerm(railNorm, "novela") ||
                    containsWholeTerm(railNorm, "telenovela") ||
                    containsWholeTerm(normTitle, "novela") ||
                    containsWholeTerm(normTitle, "telenovela")
                if (!isNovela) continue
            }

            if (isPureTypeFilter) {
                val inPreferredTab = when {
                    requireNovelaFilter -> item.kind == MediaKind.NOVELA || HomeTab.NOVELAS in item.sections
                    requiredSeriesFilter == true -> item.kind == MediaKind.SERIES || HomeTab.SERIES in item.sections
                    else -> item.kind == MediaKind.MOVIE || HomeTab.MOVIES in item.sections
                }
                val tier = if (inPreferredTab) 1 else 2
                val safeRating = if (item.rating.isFinite()) item.rating else 0.0
                val score = safeRating + if (item.is2026Release) 1.5 else 0.0
                scored += Triple(item, tier, score)
                continue
            }

            if (isSingleGenreQuery && wholeQueryGenreGroup != null) {
                val isExactTitle = requiredSeriesFilter == null &&
                    (normTitle == effectiveNorm || (normAlias.isNotEmpty() && normAlias == effectiveNorm))
                val genreHit = normGenresList.any { g ->
                    wholeQueryGenreGroup.any { term -> g == term || containsWholeTerm(g, term) }
                }
                val railGenreHit = wholeQueryGenreGroup.any { term -> containsWholeTerm(railNorm, term) }
                val titleGenreHit = wholeQueryGenreGroup.any { term ->
                    containsWholeTerm(normTitle, term) || containsWholeTerm(normAlias, term)
                }
                val tabCategoryHit = when (effectiveNorm) {
                    "anime" -> (item.kind == MediaKind.ANIME || HomeTab.ANIME in item.sections) &&
                        !isNonAnimeFamilyCartoon(item.title)
                    "infantil", "kids", "familia", "family" ->
                        item.kind == MediaKind.KIDS || HomeTab.KIDS in item.sections
                    else -> false
                }
                if (!isExactTitle && !genreHit && !railGenreHit && !titleGenreHit && !tabCategoryHit) {
                    continue
                }
                // For "anime" genre/category searches, exclude Western non-anime cartoons unless title literally asks for it
                if (effectiveNorm == "anime" && isNonAnimeFamilyCartoon(item.title) && !isExactTitle) {
                    continue
                }
                val tier = when {
                    isExactTitle -> 0
                    genreHit || tabCategoryHit -> 1
                    railGenreHit -> 2
                    else -> 3
                }
                val safeRating = if (item.rating.isFinite()) item.rating else 0.0
                val score = safeRating + if (item.is2026Release) 1.5 else 0.0
                scored += Triple(item, tier, score)
                continue
            }

            val isExact = requiredSeriesFilter == null &&
                (normTitle == qNorm || (normAlias.isNotEmpty() && normAlias == qNorm))
            val titleTokensHit = remainingTokens.isNotEmpty() && remainingTokens.all {
                normTitle.contains(it) || normAlias.contains(it)
            }
            val haystack = normalizeForSearch(
                buildString {
                    append(item.title).append(' ')
                    append(item.alias).append(' ')
                    append(item.director).append(' ')
                    append(item.country).append(' ')
                    append(item.year).append(' ')
                    append(item.effectiveRailNames.joinToString(" ")).append(' ')
                    append(item.genres.joinToString(" ")).append(' ')
                    append(item.cast.joinToString(" "))
                }
            )
            val haystackMatch = remainingTokens.all { token ->
                val group = SEARCH_GENRE_BY_TERM[token]
                haystack.contains(token) || (group != null && group.any { term -> containsWholeTerm(haystack, term) })
            }
            if (!isExact && !titleTokensHit && !haystackMatch) continue

            val tier = when {
                isExact -> 0
                normTitle.startsWith(effectiveNorm) || normAlias.startsWith(effectiveNorm) -> 1
                titleTokensHit -> 2
                else -> 3
            }
            val safeRating = if (item.rating.isFinite()) item.rating else 0.0
            val score = safeRating + if (item.is2026Release) 1.5 else 0.0
            scored += Triple(item, tier, score)
        }

        return scored
            .distinctBy { it.first.id }
            .sortedWith(compareBy<Triple<MediaItem, Int, Double>> { it.second }.thenByDescending { it.third })
            .map { RankedVodMatch(it.first, isExact = it.second == 0) }
    }

    fun rankChannelSearchResults(query: String, channels: List<LiveChannel>): List<RankedChannelMatch> {
        val qNorm = normalizeForSearch(query)
        if (qNorm.isEmpty()) return emptyList()
        val tokens = qNorm.split(' ').filter { it.isNotEmpty() }

        val scored = mutableListOf<Pair<LiveChannel, Int>>()
        for (ch in channels) {
            if (ch.isAdult || isProhibitedAdultEntry(ch.name, ch.category)) continue
            val normName = normalizeForSearch(ch.name)
            val normCategory = normalizeForSearch(ch.category)
            val isExact = normName == qNorm || ch.number.toString() == qNorm
            val nameTokensHit = tokens.isNotEmpty() && tokens.all { normName.contains(it) }
            val anyHit = tokens.all { normName.contains(it) || normCategory.contains(it) }
            if (!isExact && !nameTokensHit && !anyHit) continue

            val tier = when {
                isExact -> 0
                normName.startsWith(qNorm) -> 1
                nameTokensHit -> 2
                else -> 3
            }
            scored += (ch to tier)
        }

        return scored
            .distinctBy { it.first.id }
            .sortedWith(compareBy<Pair<LiveChannel, Int>> { it.second }.thenBy { it.first.name.lowercase() })
            .map { RankedChannelMatch(it.first, isExact = it.second == 0) }
    }

    private fun extractArrayFromObject(obj: JSONObject): JSONArray {
        val keys = listOf(
            "items", "movies", "results", "recommendList",
            "movieList", "totalMovieList", "programList", "data"
        )
        for (key in keys) {
            val optArr = obj.optJSONArray(key)
            if (optArr != null) return optArr
            val nested = obj.optJSONObject(key)
            if (nested != null) {
                val inner = extractArrayFromObject(nested)
                if (inner.length() > 0) return inner
            }
        }
        return JSONArray()
    }

    private fun mapSections(rawCategory: String, title: String): Set<HomeTab> {
        val tokens = rawCategory.lowercase().split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val result = mutableSetOf<HomeTab>()
        for (token in tokens) {
            when {
                "destacado" in token || "featured" in token -> result += HomeTab.FEATURED
                "pelicula" in token || "película" in token || "movie" in token || "uhd" in token || "gratis" in token -> result += HomeTab.MOVIES
                "serie" in token -> result += HomeTab.SERIES
                "infantil" in token || "kid" in token -> result += HomeTab.KIDS
                "anime" in token -> if (!isNonAnimeFamilyCartoon(title)) result += HomeTab.ANIME else result += HomeTab.KIDS
                "novela" in token -> result += HomeTab.NOVELAS
            }
        }
        if (result.isEmpty()) result += HomeTab.MOVIES
        return result
    }

    private fun inferKind(rawType: String, sections: Set<HomeTab>, rawTitle: String = ""): MediaKind {
        val lower = rawType.lowercase()
        return when {
            "anime" in lower || HomeTab.ANIME in sections -> MediaKind.ANIME
            "kid" in lower || "infantil" in lower || HomeTab.KIDS in sections -> MediaKind.KIDS
            "novela" in lower || HomeTab.NOVELAS in sections -> MediaKind.NOVELA
            lower in SERIES_PORTAL_TYPES ||
                "serie" in lower ||
                "teleplay" in lower ||
                HomeTab.SERIES in sections ||
                hasExplicitSeasonOrEpisodeMarker(rawTitle) -> MediaKind.SERIES
            else -> MediaKind.MOVIE
        }
    }

    private fun firstNonEmpty(obj: JSONObject, vararg keys: String): String {
        for (key in keys) {
            val v = obj.optString(key, "").trim()
            if (v.isNotEmpty() && v != "null") return v
        }
        return ""
    }

    private fun firstDouble(obj: JSONObject, vararg keys: String, default: Double): Double {
        for (key in keys) {
            if (obj.has(key) && !obj.isNull(key)) {
                val d = obj.optDouble(key, Double.NaN)
                if (d.isFinite() && d > 0.0) return d
            }
        }
        return default
    }

    private fun parseYear(raw: String): Int {
        if (raw.length >= 4) {
            raw.substring(0, 4).toIntOrNull()?.let { if (it in 1900..2100) return it }
        }
        return 2026
    }

    private fun parseStringList(obj: JSONObject, vararg keys: String): List<String> {
        for (key in keys) {
            val arr = obj.optJSONArray(key)
            if (arr != null) {
                val list = mutableListOf<String>()
                for (i in 0 until arr.length()) {
                    val s = arr.optString(i).trim()
                    if (s.isNotEmpty()) list += s
                }
                if (list.isNotEmpty()) return list
            }
            val str = obj.optString(key, "").trim()
            if (str.isNotEmpty() && str != "null") {
                return str.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            }
        }
        return emptyList()
    }

    private val COUNTRY_ALIASES: Map<String, String> = mapOf(
        "us" to "Estados Unidos",
        "usa" to "Estados Unidos",
        "u s" to "Estados Unidos",
        "u s a" to "Estados Unidos",
        "united states" to "Estados Unidos",
        "united states of america" to "Estados Unidos",
        "estados unidos" to "Estados Unidos",
        "ee uu" to "Estados Unidos",
        "eeuu" to "Estados Unidos",
        "uk" to "Reino Unido",
        "gb" to "Reino Unido",
        "great britain" to "Reino Unido",
        "united kingdom" to "Reino Unido",
        "england" to "Reino Unido",
        "reino unido" to "Reino Unido",
        "inglaterra" to "Reino Unido",
        "mx" to "México",
        "mex" to "México",
        "mexico" to "México",
        "es" to "España",
        "esp" to "España",
        "spain" to "España",
        "espana" to "España",
        "kr" to "Corea del Sur",
        "kor" to "Corea del Sur",
        "korea" to "Corea del Sur",
        "south korea" to "Corea del Sur",
        "republic of korea" to "Corea del Sur",
        "corea" to "Corea del Sur",
        "corea del sur" to "Corea del Sur",
        "tr" to "Turquía",
        "tur" to "Turquía",
        "turkey" to "Turquía",
        "turkiye" to "Turquía",
        "turquia" to "Turquía",
        "jp" to "Japón",
        "jpn" to "Japón",
        "japan" to "Japón",
        "japon" to "Japón",
        "fr" to "Francia",
        "fra" to "Francia",
        "france" to "Francia",
        "francia" to "Francia",
        "de" to "Alemania",
        "ger" to "Alemania",
        "germany" to "Alemania",
        "alemania" to "Alemania",
        "it" to "Italia",
        "ita" to "Italia",
        "italy" to "Italia",
        "italia" to "Italia",
        "ca" to "Canadá",
        "can" to "Canadá",
        "canada" to "Canadá",
        "br" to "Brasil",
        "bra" to "Brasil",
        "brazil" to "Brasil",
        "brasil" to "Brasil",
        "ar" to "Argentina",
        "arg" to "Argentina",
        "argentina" to "Argentina",
        "co" to "Colombia",
        "col" to "Colombia",
        "colombia" to "Colombia",
        "cl" to "Chile",
        "chl" to "Chile",
        "chile" to "Chile",
        "pe" to "Perú",
        "per" to "Perú",
        "peru" to "Perú",
        "ve" to "Venezuela",
        "ven" to "Venezuela",
        "venezuela" to "Venezuela",
        "cu" to "Cuba",
        "cub" to "Cuba",
        "cuba" to "Cuba",
        "do" to "República Dominicana",
        "dominican republic" to "República Dominicana",
        "republica dominicana" to "República Dominicana",
        "pr" to "Puerto Rico",
        "puerto rico" to "Puerto Rico",
        "cn" to "China",
        "chn" to "China",
        "china" to "China",
        "tw" to "Taiwán",
        "taiwan" to "Taiwán",
        "hk" to "Hong Kong",
        "hong kong" to "Hong Kong",
        "in" to "India",
        "ind" to "India",
        "india" to "India",
        "au" to "Australia",
        "aus" to "Australia",
        "australia" to "Australia",
        "nz" to "Nueva Zelanda",
        "new zealand" to "Nueva Zelanda",
        "nueva zelanda" to "Nueva Zelanda",
        "ru" to "Rusia",
        "rus" to "Rusia",
        "russia" to "Rusia",
        "rusia" to "Rusia",
        "se" to "Suecia",
        "sweden" to "Suecia",
        "suecia" to "Suecia",
        "no" to "Noruega",
        "norway" to "Noruega",
        "noruega" to "Noruega",
        "dk" to "Dinamarca",
        "denmark" to "Dinamarca",
        "dinamarca" to "Dinamarca",
        "nl" to "Países Bajos",
        "netherlands" to "Países Bajos",
        "be" to "Bélgica",
        "belgium" to "Bélgica",
        "ie" to "Irlanda",
        "ireland" to "Irlanda",
        "irlanda" to "Irlanda",
        "pl" to "Polonia",
        "poland" to "Polonia",
        "polonia" to "Polonia",
        "pt" to "Portugal",
        "portugal" to "Portugal",
        "th" to "Tailandia",
        "thailand" to "Tailandia",
        "tailandia" to "Tailandia",
        "il" to "Israel",
        "israel" to "Israel"
    )

    fun normalizeCountryName(raw: String): String {
        val clean = sanitizeProviderText(raw, "")
            .takeUnless { it.equals("null", true) || it.equals("undefined", true) || it == "—" || it == "-" }
            .orEmpty()
        if (clean.isEmpty()) return ""
        val parts = clean.split(',', '/', '|')
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.equals("null", true) }
        if (parts.isEmpty()) return ""
        return parts.map { token ->
            val key = normalizeForSearch(token)
            COUNTRY_ALIASES[key] ?: token
        }.distinct().take(2).joinToString(", ")
    }

    private val COUNTRY_NAME_TO_ISO: Map<String, String> by lazy {
        buildMap {
            put("us", "US")
            put("usa", "US")
            put("u s", "US")
            put("u s a", "US")
            put("united states", "US")
            put("united states of america", "US")
            put("estados unidos", "US")
            put("ee uu", "US")
            put("eeuu", "US")

            put("uk", "GB")
            put("gb", "GB")
            put("gbr", "GB")
            put("great britain", "GB")
            put("gran bretana", "GB")
            put("united kingdom", "GB")
            put("reino unido", "GB")
            put("england", "GB")
            put("inglaterra", "GB")
            put("escocia", "GB")
            put("scotland", "GB")
            put("gales", "GB")
            put("wales", "GB")

            put("mx", "MX")
            put("mex", "MX")
            put("mexico", "MX")

            put("es", "ES")
            put("esp", "ES")
            put("spain", "ES")
            put("espana", "ES")

            put("kr", "KR")
            put("kor", "KR")
            put("korea", "KR")
            put("south korea", "KR")
            put("republic of korea", "KR")
            put("corea", "KR")
            put("corea del sur", "KR")

            put("tr", "TR")
            put("tur", "TR")
            put("turkey", "TR")
            put("turkiye", "TR")
            put("turquia", "TR")

            put("jp", "JP")
            put("jpn", "JP")
            put("japan", "JP")
            put("japon", "JP")

            put("fr", "FR")
            put("fra", "FR")
            put("france", "FR")
            put("francia", "FR")

            put("de", "DE")
            put("ger", "DE")
            put("deu", "DE")
            put("germany", "DE")
            put("alemania", "DE")

            put("it", "IT")
            put("ita", "IT")
            put("italy", "IT")
            put("italia", "IT")

            put("ca", "CA")
            put("can", "CA")
            put("canada", "CA")

            put("br", "BR")
            put("bra", "BR")
            put("brazil", "BR")
            put("brasil", "BR")

            put("ar", "AR")
            put("arg", "AR")
            put("argentina", "AR")

            put("co", "CO")
            put("col", "CO")
            put("colombia", "CO")

            put("cl", "CL")
            put("chl", "CL")
            put("chile", "CL")

            put("pe", "PE")
            put("per", "PE")
            put("peru", "PE")

            put("ve", "VE")
            put("ven", "VE")
            put("venezuela", "VE")

            put("cu", "CU")
            put("cub", "CU")
            put("cuba", "CU")

            put("do", "DO")
            put("dom", "DO")
            put("dominican republic", "DO")
            put("republica dominicana", "DO")

            put("pr", "PR")
            put("pri", "PR")
            put("puerto rico", "PR")

            put("cn", "CN")
            put("chn", "CN")
            put("china", "CN")

            put("tw", "TW")
            put("twn", "TW")
            put("taiwan", "TW")

            put("hk", "HK")
            put("hkg", "HK")
            put("hong kong", "HK")

            put("in", "IN")
            put("ind", "IN")
            put("india", "IN")

            put("au", "AU")
            put("aus", "AU")
            put("australia", "AU")

            put("nz", "NZ")
            put("nzl", "NZ")
            put("new zealand", "NZ")
            put("nueva zelanda", "NZ")

            put("ru", "RU")
            put("rus", "RU")
            put("russia", "RU")
            put("rusia", "RU")
            put("union sovietica", "RU")
            put("soviet union", "RU")
            put("ussr", "RU")

            put("se", "SE")
            put("swe", "SE")
            put("sweden", "SE")
            put("suecia", "SE")

            put("no", "NO")
            put("nor", "NO")
            put("norway", "NO")
            put("noruega", "NO")

            put("dk", "DK")
            put("dnk", "DK")
            put("denmark", "DK")
            put("dinamarca", "DK")

            put("nl", "NL")
            put("nld", "NL")
            put("netherlands", "NL")
            put("paises bajos", "NL")
            put("holanda", "NL")

            put("be", "BE")
            put("bel", "BE")
            put("belgium", "BE")
            put("belgica", "BE")

            put("ie", "IE")
            put("irl", "IE")
            put("ireland", "IE")
            put("irlanda", "IE")

            put("pl", "PL")
            put("pol", "PL")
            put("poland", "PL")
            put("polonia", "PL")

            put("pt", "PT")
            put("prt", "PT")
            put("portugal", "PT")

            put("th", "TH")
            put("tha", "TH")
            put("thailand", "TH")
            put("tailandia", "TH")

            put("il", "IL")
            put("isr", "IL")
            put("israel", "IL")

            put("cz", "CZ")
            put("chequia", "CZ")
            put("republica checa", "CZ")
            put("czech republic", "CZ")
            put("czechia", "CZ")
            put("at", "AT")
            put("austria", "AT")
            put("ch", "CH")
            put("suiza", "CH")
            put("switzerland", "CH")
            put("fi", "FI")
            put("finlandia", "FI")
            put("finland", "FI")
            put("hu", "HU")
            put("hungria", "HU")
            put("hungary", "HU")
            put("ro", "RO")
            put("rumania", "RO")
            put("romania", "RO")
            put("gr", "GR")
            put("grecia", "GR")
            put("greece", "GR")
            put("ua", "UA")
            put("ucrania", "UA")
            put("ukraine", "UA")
            put("za", "ZA")
            put("sudafrica", "ZA")
            put("south africa", "ZA")
            put("eg", "EG")
            put("egipto", "EG")
            put("egypt", "EG")
            put("ma", "MA")
            put("marruecos", "MA")
            put("morocco", "MA")
            put("ng", "NG")
            put("nigeria", "NG")
            put("ph", "PH")
            put("filipinas", "PH")
            put("philippines", "PH")
            put("id", "ID")
            put("indonesia", "ID")
            put("my", "MY")
            put("malasia", "MY")
            put("malaysia", "MY")
            put("sg", "SG")
            put("singapur", "SG")
            put("singapore", "SG")
            put("vn", "VN")
            put("vietnam", "VN")
            put("pk", "PK")
            put("pakistan", "PK")
            put("ir", "IR")
            put("iran", "IR")
            put("sa", "SA")
            put("arabia saudita", "SA")
            put("saudi arabia", "SA")
            put("ae", "AE")
            put("emiratos arabes unidos", "AE")
            put("united arab emirates", "AE")
            put("uy", "UY")
            put("uruguay", "UY")
            put("py", "PY")
            put("paraguay", "PY")
            put("bo", "BO")
            put("bolivia", "BO")
            put("ec", "EC")
            put("ecuador", "EC")
            put("pa", "PA")
            put("panama", "PA")
            put("cr", "CR")
            put("costa rica", "CR")
            put("hn", "HN")
            put("honduras", "HN")
            put("sv", "SV")
            put("el salvador", "SV")
            put("gt", "GT")
            put("guatemala", "GT")
            put("ni", "NI")
            put("nicaragua", "NI")
            put("is", "IS")
            put("islandia", "IS")
            put("iceland", "IS")
            put("lu", "LU")
            put("luxemburgo", "LU")
            put("luxembourg", "LU")
            put("hr", "HR")
            put("croacia", "HR")
            put("croatia", "HR")
            put("rs", "RS")
            put("serbia", "RS")
            put("bg", "BG")
            put("bulgaria", "BG")
            put("sk", "SK")
            put("eslovaquia", "SK")
            put("slovakia", "SK")
            put("si", "SI")
            put("eslovenia", "SI")
            put("slovenia", "SI")
            put("lb", "LB")
            put("libano", "LB")
            put("lebanon", "LB")
            put("jo", "JO")
            put("jordania", "JO")
            put("jordan", "JO")

            val esLocale = Locale.forLanguageTag("es")
            for (iso in Locale.getISOCountries()) {
                val upperIso = iso.uppercase(Locale.ROOT)
                putIfAbsent(upperIso.lowercase(Locale.ROOT), upperIso)
                val loc = Locale.Builder().setRegion(upperIso).build()
                val esName = normalizeForSearch(loc.getDisplayCountry(esLocale))
                if (esName.isNotEmpty()) putIfAbsent(esName, upperIso)
                val enName = normalizeForSearch(loc.getDisplayCountry(Locale.ENGLISH))
                if (enName.isNotEmpty()) putIfAbsent(enName, upperIso)
            }
        }
    }

    fun countryIsoCodesFromText(rawCountry: String): List<String> {
        val clean = sanitizeProviderText(rawCountry, "")
            .takeUnless { it.equals("null", true) || it.equals("undefined", true) || it == "—" || it == "-" }
            .orEmpty()
        if (clean.isEmpty()) return emptyList()
        return clean.split(',', '/', '|')
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.equals("null", true) }
            .mapNotNull { token ->
                val key = normalizeForSearch(token)
                COUNTRY_NAME_TO_ISO[key]?.takeIf { it.length == 2 }
            }
            .distinct()
            .take(2)
            .toList()
    }

    fun inferCountryFromHint(railName: String, genres: List<String> = emptyList()): String {
        val combined = normalizeForSearch("$railName ${genres.joinToString(" ")}")
        if (combined.isEmpty()) return ""
        return when {
            containsWholeTerm(combined, "turquia") || containsWholeTerm(combined, "turca") || containsWholeTerm(combined, "turco") -> "Turquía"
            containsWholeTerm(combined, "coreano") || containsWholeTerm(combined, "coreana") || containsWholeTerm(combined, "corea") || containsWholeTerm(combined, "kdrama") -> "Corea del Sur"
            containsWholeTerm(combined, "mexico") || containsWholeTerm(combined, "mexicana") || containsWholeTerm(combined, "mexicano") -> "México"
            containsWholeTerm(combined, "espana") || containsWholeTerm(combined, "espanola") || containsWholeTerm(combined, "espanol") && containsWholeTerm(combined, "cine") -> "España"
            containsWholeTerm(combined, "colombia") || containsWholeTerm(combined, "colombiana") -> "Colombia"
            containsWholeTerm(combined, "argentina") || containsWholeTerm(combined, "argentino") -> "Argentina"
            containsWholeTerm(combined, "brasil") || containsWholeTerm(combined, "brasilena") -> "Brasil"
            containsWholeTerm(combined, "cuba") || containsWholeTerm(combined, "cubana") || containsWholeTerm(combined, "cubano") -> "Cuba"
            containsWholeTerm(combined, "bollywood") -> "India"
            else -> ""
        }
    }

    private val NON_DRAMA_GENRE_TOKENS = setOf(
        "cartoon", "caricatura", "caricaturas", "anime", "infantil", "kids", "ninos",
        "animacion", "animation"
    )

    private val KIDS_SONG_TITLE_REGEX = Regex(
        """(bebefinn|d\s*billions|dbillions|cocomelon|baby\s*shark|canciones\s*infantiles|kids\s*songs|superkitties|supergatitos|pingu|hey\s*duggee|barbapapa)""",
        RegexOption.IGNORE_CASE
    )

    fun isAuthenticDramaItem(item: MediaItem): Boolean {
        if (item.kind == MediaKind.KIDS || item.kind == MediaKind.ANIME) return false
        if (HomeTab.KIDS in item.sections || HomeTab.ANIME in item.sections) return false
        if (isNonAnimeFamilyCartoon(item.title) || KIDS_SONG_TITLE_REGEX.containsMatchIn(item.title) || KIDS_SONG_TITLE_REGEX.containsMatchIn(item.alias)) {
            return false
        }
        val normGenres = item.genres.map { normalizeForSearch(it) }.filter { it.isNotEmpty() }
        if (normGenres.any { g -> NON_DRAMA_GENRE_TOKENS.any { tok -> containsWholeTerm(g, tok) } }) {
            return false
        }
        return normGenres.any { g ->
            containsWholeTerm(g, "drama") ||
                containsWholeTerm(g, "novela") ||
                containsWholeTerm(g, "telenovela")
        } || item.kind == MediaKind.NOVELA
    }

    fun normalizePortalRailTitle(rawTitle: String, tab: HomeTab): String {
        val clean = rawTitle.trim()
        if (clean.isEmpty()) return tab.label
        return when (clean.lowercase()) {
            "all", "todos", "todo" -> when (tab) {
                HomeTab.SERIES -> "Todas las series"
                HomeTab.MOVIES -> "Todas las películas"
                HomeTab.NOVELAS -> "Todas las novelas"
                HomeTab.KIDS -> "Todo Infantil"
                HomeTab.ANIME -> "Todo Anime"
                HomeTab.FEATURED -> "Todo el catálogo"
                HomeTab.LIVE -> "Todos"
                HomeTab.YOUTUBE -> "YouTube"
            }
            "free.movies" -> "Películas gratis"
            "free.tv series", "free.series" -> "Series gratis"
            "free.kids" -> "Infantil gratis"
            "tv series" -> "Series de TV"
            "2026" -> "Novedades 2026"
            "2026 peliculas teatrales", "2026 películas teatrales" -> "Estrenos 2026"
            else -> clean
        }
    }

    private val RAIL_GENRE_MATCHERS: Map<String, Set<String>> = mapOf(
        "accion" to setOf("accion", "action"),
        "aventuras" to setOf("aventura", "aventuras", "adventure"),
        "aventura" to setOf("aventura", "aventuras", "adventure"),
        "biografia" to setOf("biografia", "biography"),
        "ciencia ficcion" to setOf("ciencia ficcion", "sci fi", "scifi", "science fiction"),
        "comedia" to setOf("comedia", "comedy"),
        "comedia de situacion" to setOf("comedia", "comedy", "sitcom"),
        "crimen" to setOf("crimen", "crime"),
        "documental" to setOf("documental", "documentary", "docuseries"),
        "familia" to setOf("familia", "family"),
        "fantastico" to setOf("fantasia", "fantastico", "fantasy"),
        "fantasia" to setOf("fantasia", "fantastico", "fantasy"),
        "guerra" to setOf("guerra", "war"),
        "historia" to setOf("historia", "history"),
        "horror" to setOf("horror", "terror"),
        "terror" to setOf("horror", "terror"),
        "misterio" to setOf("misterio", "mystery"),
        "romantico" to setOf("romance", "romantico", "romantica", "romantic"),
        "romance" to setOf("romance", "romantico", "romantica", "romantic"),
        "suspenso" to setOf("suspenso", "suspense", "thriller"),
        "telenovelas" to setOf("novela", "telenovela", "drama", "romance")
    )

    fun buildCuratedTabRails(pool: List<MediaItem>, tab: HomeTab): List<CatalogRail> {
        if (pool.isEmpty()) return emptyList()

        val grouped = linkedMapOf<String, MutableList<MediaItem>>()
        val seenPerRail = hashMapOf<String, HashSet<String>>()
        for (item in pool) {
            val railsForItem = item.effectiveRailNames.ifEmpty { listOf(tab.label) }
            for (rawRail in railsForItem) {
                val railTitle = normalizePortalRailTitle(rawRail, tab).ifBlank { tab.label }
                val seen = seenPerRail.getOrPut(railTitle) { HashSet() }
                if (seen.add(item.id)) {
                    grouped.getOrPut(railTitle) { mutableListOf() }.add(item)
                }
            }
        }

        val allRailTitle = normalizePortalRailTitle("All", tab)
        val rankedTabPool = rankNewestAndPopular(pool, tab)

        val curated = mutableListOf<CatalogRail>()
        for ((title, rawList) in grouped) {
            val normTitle = normalizeForSearch(title)
            val finalList: List<MediaItem> = when {
                title == allRailTitle -> {
                    val seen = HashSet<String>(pool.size)
                    val combined = ArrayList<MediaItem>(pool.size)
                    for (item in rawList) {
                        if (seen.add(item.id)) combined += item
                    }
                    for (item in rankedTabPool) {
                        if (seen.add(item.id)) combined += item
                    }
                    combined
                }
                normTitle == "dramas clasificados top15" || normTitle == "drama" -> {
                    val targetCount = if (normTitle.contains("top15")) 15 else 12
                    val authenticInRail = rawList.filter { isAuthenticDramaItem(it) }
                    val seen = authenticInRail.mapTo(HashSet()) { it.id }
                    val topUp = pool
                        .asSequence()
                        .filter { it.id !in seen && isAuthenticDramaItem(it) }
                        .sortedWith(
                            compareByDescending<MediaItem> { it.rating }
                                .thenByDescending { it.year }
                        )
                        .take((targetCount - authenticInRail.size).coerceAtLeast(0))
                        .toList()
                    val combined = authenticInRail + topUp
                    combined.ifEmpty {
                        rawList.filterNot {
                            it.kind == MediaKind.KIDS ||
                                it.kind == MediaKind.ANIME ||
                                KIDS_SONG_TITLE_REGEX.containsMatchIn(it.title)
                        }
                    }
                }
                normTitle == "2026" || normTitle == "novedades 2026" || normTitle == "estrenos 2026" -> {
                    if (rawList.size >= 8) {
                        rawList
                    } else {
                        val seen = rawList.mapTo(HashSet()) { it.id }
                        val topUp = rankedTabPool
                            .filter { it.id !in seen && (it.year >= 2026 || it.is2026Release) }
                            .take((12 - rawList.size).coerceAtLeast(0))
                        rawList + topUp
                    }
                }
                RAIL_GENRE_MATCHERS.containsKey(normTitle) && rawList.size < 6 -> {
                    val matchTerms = RAIL_GENRE_MATCHERS.getValue(normTitle)
                    val seen = rawList.mapTo(HashSet()) { it.id }
                    val topUp = pool
                        .asSequence()
                        .filter { item ->
                            item.id !in seen && (
                                item.genres.any { g ->
                                    val ng = normalizeForSearch(g)
                                    matchTerms.any { term -> ng == term || containsWholeTerm(ng, term) }
                                } || (normTitle == "telenovelas" && isNovelaCandidate(item))
                                )
                        }
                        .sortedWith(
                            compareByDescending<MediaItem> { it.rating }
                                .thenByDescending { it.year }
                        )
                        .take((10 - rawList.size).coerceAtLeast(0))
                        .toList()
                    rawList + topUp
                }
                else -> rawList
            }
            if (finalList.isNotEmpty()) {
                curated += CatalogRail(title = title, items = finalList)
            }
        }

        val richCount = curated.count { it.items.size >= 2 }
        val pruned = if (pool.size >= 8 && richCount >= 2) {
            curated.filter { rail ->
                rail.items.size >= 2 ||
                    rail.title == allRailTitle ||
                    rail.title.equals("Destacados", ignoreCase = true)
            }
        } else {
            curated
        }

        val ordered = if (tab != HomeTab.KIDS && tab != HomeTab.ANIME && pruned.size > 3) {
            val yearRails = mutableListOf<CatalogRail>()
            val otherRails = mutableListOf<CatalogRail>()
            for (rail in pruned) {
                val n = normalizeForSearch(rail.title)
                val isRelease2026 = rail.title != allRailTitle &&
                    (n == "2026" || n == "novedades 2026" || n == "estrenos 2026" ||
                        n.contains("estrenos") || n.contains("novedad"))
                if (isRelease2026) yearRails += rail else otherRails += rail
            }
            if (yearRails.isNotEmpty() && otherRails.size > 3) {
                otherRails.take(3) + yearRails + otherRails.drop(3)
            } else {
                pruned
            }
        } else {
            pruned
        }

        return if (ordered.size == 1 && pool.size >= 4) {
            ordered + CatalogRail("Recomendados en ${tab.label}", pool.reversed())
        } else {
            ordered
        }
    }
}


