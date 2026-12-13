package cu.mitvplus.raat.data.epg

import cu.mitvplus.raat.data.model.LiveChannel
import java.text.Normalizer
import kotlin.math.abs

/**
 * Strict country-aware and feed-variant-aware channel identity matcher for XMLTV guides.
 *
 * Guarantees separation between:
 * - Domestic vs International feeds (e.g. Antena 3 [es] != Antena 3 Internacional [int],
 *   Telemundo [us/pr] != Telemundo Internacional [int], TVE [es] != TVE Internacional [int]).
 * - Country variants of shared brands (e.g. Nat Geo España [es] != Nat Geo USA [us],
 *   History USA != History Latinoamérica, ESPN México != ESPN Sur).
 * - Sub-brands & numbered channels (e.g. History != History 2, Nat Geo != Nat Geo Wild != Nat Geo Mundo,
 *   Discovery != Discovery Kids != Discovery Science != Discovery TLC != Discovery H&H).
 */
object EpgChannelMatcher {

    data class ChannelSignature(
        val rawName: String,
        val rawTvgId: String,
        val normalizedFull: String,
        val coreTokens: List<String>,
        val coreString: String,
        val countryCode: String, // "" if unknown/neutral
        val isInternacional: Boolean,
        val variantTokens: Set<String>
    )

    private val DIACRITICS_REGEX = Regex("""\p{Mn}+""")
    private val NON_ALNUM_REGEX = Regex("""[^a-z0-9\s.]""")
    private val WHITESPACE_REGEX = Regex("""\s+""")
    private val BRACKET_TAG_REGEX = Regex("""\[[^\]]+\]|\([^\)]+\)""")

    private val QUALITY_NOISE_TOKENS = setOf(
        "hd", "fhd", "uhd", "sd", "4k", "hevc", "h264", "h265", "60fps",
        "tv", "channel", "canal", "live", "en", "vivo", "plus", "feed", "backup", "op1", "op2"
    )

    private val INTERNACIONAL_TOKENS = setOf(
        "internacional", "international", "intl", "intern", "internacio", "int"
    )

    private val VARIANT_MARKER_TOKENS = setOf(
        "1", "2", "3", "4", "5", "6", "7", "8", "23", "51", "24", "7",
        "east", "west", "este", "oeste", "sur", "norte",
        "wild", "mundo", "kids", "science", "tlc", "id", "hh", "home", "health", "world",
        "junior", "jr", "xd", "cinema", "classic", "action", "extra", "xtra",
        "premium", "deportes", "sports", "news", "noticias", "espanol", "esp", "latino"
    )

    private val COUNTRY_SUFFIX_MAP = mapOf(
        "es" to "es", "esp" to "es", "spain" to "es", "espana" to "es",
        "us" to "us", "usa" to "us", "eeuu" to "us", "unitedstates" to "us",
        "mx" to "mx", "mex" to "mx", "mexico" to "mx",
        "co" to "co", "col" to "co", "colombia" to "co",
        "ar" to "ar", "arg" to "ar", "argentina" to "ar",
        "cl" to "cl", "chl" to "cl", "chi" to "cl", "chile" to "cl",
        "pe" to "pe", "per" to "pe", "peru" to "pe",
        "ve" to "ve", "ven" to "ve", "venezuela" to "ve",
        "pr" to "pr", "pur" to "pr", "puertorico" to "pr",
        "do" to "do", "dom" to "do", "rd" to "do", "dominicana" to "do",
        "ec" to "ec", "ecu" to "ec", "ecuador" to "ec",
        "uy" to "uy", "uru" to "uy", "uruguay" to "uy",
        "py" to "py", "par" to "py", "paraguay" to "py",
        "bo" to "bo", "bol" to "bo", "bolivia" to "bo",
        "pa" to "pa", "pan" to "pa", "panama" to "pa",
        "cr" to "cr", "cri" to "cr", "costarica" to "cr",
        "hn" to "hn", "hon" to "hn", "honduras" to "hn",
        "sv" to "sv", "slv" to "sv", "elsalvador" to "sv",
        "cu" to "cu", "cub" to "cu", "cuba" to "cu",
        "de" to "de", "ger" to "de", "alemania" to "de",
        "latam" to "latam", "lat" to "latam", "la" to "latam"
    )

    private val COUNTRY_WORD_TOKENS = setOf(
        "es", "esp", "espana", "spain",
        "us", "usa", "eeuu",
        "mx", "mex", "mexico",
        "co", "col", "colombia",
        "ar", "arg", "argentina",
        "cl", "chl", "chi", "chile",
        "pe", "per", "peru",
        "ve", "ven", "venezuela",
        "pr", "pur",
        "do", "dom", "rd", "dominicana",
        "ec", "ecu", "ecuador",
        "uy", "uru", "uruguay",
        "py", "par", "paraguay",
        "bo", "bol", "bolivia",
        "pa", "pan", "panama",
        "cr", "cri",
        "hn", "hon", "honduras",
        "sv", "slv",
        "cu", "cub", "cuba",
        "latam"
    )

    private val CATEGORY_TO_COUNTRY = mapOf(
        "espana" to "es",
        "estados unidos" to "us",
        "mexico" to "mx",
        "colombia" to "co",
        "argentina" to "ar",
        "chile" to "cl",
        "peru" to "pe",
        "venezuela" to "ve",
        "puerto rico" to "pr",
        "republica dominicana" to "do",
        "ecuador" to "ec",
        "uruguay" to "uy",
        "paraguay" to "py",
        "bolivia" to "bo",
        "panama" to "pa",
        "costa rica" to "cr",
        "honduras" to "hn",
        "el salvador" to "sv",
        "cuba" to "cu"
    )

    fun normalizeRaw(text: String): String {
        val decomposed = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
        return decomposed
            .replace(DIACRITICS_REGEX, "")
            .replace('&', ' ')
            .replace('+', ' ')
            .replace('/', ' ')
            .replace('-', ' ')
            .replace('_', ' ')
            .replace(NON_ALNUM_REGEX, " ")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
    }

    private fun extractCountryFromTvgId(tvgId: String): String {
        val clean = tvgId.trim().lowercase()
        if (clean.isEmpty()) return ""
        val afterAt = clean.substringAfter('@', "")
        if (afterAt.isNotEmpty()) {
            COUNTRY_SUFFIX_MAP[afterAt]?.let { return it }
        }
        val dotPart = clean.substringAfterLast('.', "").substringBefore('@')
        if (dotPart.isNotEmpty()) {
            COUNTRY_SUFFIX_MAP[dotPart]?.let { return it }
        }
        return ""
    }

    private fun inferCountryFromKnownChannelBrand(normName: String, hasInternacional: Boolean): String {
        if (hasInternacional) return ""
        return when {
            normName == "antena 3" || normName.startsWith("antena 3 ") ||
                normName == "la 1" || normName.startsWith("la 1 ") ||
                normName == "la 2" || normName.startsWith("la 2 ") ||
                normName.startsWith("telecinco") || normName.startsWith("cuatro") ||
                normName.startsWith("lasexta") || normName.startsWith("la sexta") ||
                normName.startsWith("dark espana") || normName == "tve" || normName.startsWith("tve ") ||
                normName.startsWith("odisea") || normName.startsWith("neox") || normName.startsWith("nova") -> "es"

            normName.startsWith("telemundo 51") || normName.startsWith("telemundo east") ||
                normName.startsWith("telemundo west") || normName.startsWith("telemundo ") ||
                normName == "telemundo" ||
                normName.startsWith("univision") || normName.startsWith("unimas") ||
                normName.startsWith("history usa") || normName.startsWith("tv marti") ||
                normName.startsWith("revry latinx") || normName.startsWith("caso cerrado") -> "us"

            normName.startsWith("teleonce") || normName.startsWith("wapa") -> "pr"
            normName.startsWith("caracol") || normName == "rcn" || normName.startsWith("rcn ") ||
                normName.startsWith("win sports") -> "co"
            normName.startsWith("azteca") || normName.contains("las estrellas") ||
                normName.startsWith("unicable") || normName.startsWith("telehit") ||
                normName.startsWith("tudn") || normName.contains("mexico") -> "mx"
            normName.startsWith("canal 13 chile") || normName.startsWith("chilevision") ||
                normName.startsWith("tvn chile") -> "cl"
            normName.startsWith("telefe") || normName.startsWith("tyc sports") ||
                normName.startsWith("el trece") -> "ar"
            normName.startsWith("venevision") || normName.startsWith("televen") ||
                normName.startsWith("globovision") -> "ve"
            normName.startsWith("cubavision") || normName.startsWith("telerebelde") -> "cu"
            else -> ""
        }
    }

    fun buildChannelSignature(
        channel: LiveChannel
    ): ChannelSignature = buildSignature(
        rawName = channel.tvgName.ifBlank { channel.name }.ifBlank { channel.name },
        fallbackName = channel.name,
        rawTvgId = channel.tvgId,
        rawCategory = channel.category,
        sourceCountryHint = ""
    )

    fun buildXmltvSignature(
        xmltvId: String,
        displayNames: List<String>,
        sourceCountryHint: String
    ): ChannelSignature {
        val primaryName = displayNames.firstOrNull { it.isNotBlank() } ?: xmltvId
        return buildSignature(
            rawName = primaryName,
            fallbackName = displayNames.joinToString(" "),
            rawTvgId = xmltvId,
            rawCategory = "",
            sourceCountryHint = sourceCountryHint
        )
    }

    fun buildSignature(
        rawName: String,
        fallbackName: String = "",
        rawTvgId: String = "",
        rawCategory: String = "",
        sourceCountryHint: String = ""
    ): ChannelSignature {
        val combinedRaw = listOf(rawName, fallbackName).filter { it.isNotBlank() }.distinct().joinToString(" ")
        val bracketMatches = BRACKET_TAG_REGEX.findAll(combinedRaw).map { normalizeRaw(it.value) }.toList()
        val normName = normalizeRaw(rawName.ifBlank { fallbackName })
        val normTvgName = normalizeRaw(rawTvgId.substringBefore('.').substringBefore('@'))
        val rawTokens = normName.replace('.', ' ').split(' ').filter { it.isNotBlank() }

        val hasInternacional = rawTokens.any { it in INTERNACIONAL_TOKENS } ||
            normTvgName.split(' ').any { it in INTERNACIONAL_TOKENS } ||
            rawName.contains("internac", ignoreCase = true) ||
            rawTvgId.contains("internac", ignoreCase = true) ||
            rawTvgId.contains(".int", ignoreCase = true)

        var explicitCountry = extractCountryFromTvgId(rawTvgId)
        if (explicitCountry.isEmpty()) {
            // Check country markers inside name or brackets (ignoring "esp" right after "usa", e.g., "HISTORY USA ESP")
            val hasUsaToken = rawTokens.any { it == "usa" || it == "us" }
            val hasEspanaWord = rawTokens.any { it == "espana" || it == "spain" || it == "es" }
            explicitCountry = when {
                hasUsaToken -> "us"
                hasEspanaWord -> "es"
                else -> {
                    val foundBracketCountry = bracketMatches.firstNotNullOfOrNull { tag ->
                        tag.split(' ').firstNotNullOfOrNull { COUNTRY_SUFFIX_MAP[it] }
                    }
                    foundBracketCountry ?: rawTokens.firstNotNullOfOrNull { tok ->
                        // Treat standalone "esp" as Spain ONLY when not paired with USA/Latino context
                        if (tok == "esp" && (normName.contains("usa") || normName.contains("lat"))) null
                        else if (tok in COUNTRY_WORD_TOKENS) COUNTRY_SUFFIX_MAP[tok]
                        else null
                    }.orEmpty()
                }
            }
        }
        if (explicitCountry.isEmpty() && rawCategory.isNotBlank()) {
            val normCat = normalizeRaw(rawCategory)
            explicitCountry = CATEGORY_TO_COUNTRY[normCat].orEmpty()
        }
        if (explicitCountry.isEmpty()) {
            explicitCountry = inferCountryFromKnownChannelBrand(normName, hasInternacional)
        }
        if (explicitCountry.isEmpty() && sourceCountryHint.isNotBlank()) {
            explicitCountry = sourceCountryHint.lowercase()
        }

        val effectiveCountry = if (hasInternacional && explicitCountry.isEmpty()) "int" else explicitCountry

        val isSpanishInUsOrLatam = rawTokens.any { it == "usa" || it == "us" || it == "lat" || it == "latino" } ||
            explicitCountry == "us" ||
            explicitCountry == "latam"

        // Build canonical core tokens preserving brand & feed disambiguators, stripping quality/country noise
        val coreTokens = rawTokens
            .map { token ->
                if (token == "esp" && isSpanishInUsOrLatam) "espanol" else token
            }
            .filterNot { token ->
                token in QUALITY_NOISE_TOKENS ||
                    token in INTERNACIONAL_TOKENS ||
                    (token in COUNTRY_WORD_TOKENS && token != "13" && token != "1" && token != "2" && token != "3")
            }
            .let { tokens ->
                // Normalize "national geographic" <-> "nat geo" so ES/US/Latam feeds align on brand name
                val joined = tokens.joinToString(" ")
                when {
                    joined.startsWith("national geographic wild") -> listOf("nat", "geo", "wild") + tokens.drop(3)
                    joined.startsWith("national geographic mundo") -> listOf("nat", "geo", "mundo") + tokens.drop(3)
                    joined.startsWith("national geographic") -> listOf("nat", "geo") + tokens.drop(2)
                    joined == "h y h" || joined == "discovery h h" || joined == "discovery h y h" ||
                        joined == "discovery home health" || joined == "discovery home and health" ->
                        listOf("discovery", "hh")
                    joined == "a e" -> listOf("ae")
                    joined == "tve la 1" || joined == "la uno" -> listOf("la", "1")
                    joined == "azteca uno" || joined == "tv azteca uno" -> listOf("azteca", "1")
                    joined == "el trece" -> listOf("el", "13")
                    joined == "canal de las estrellas" || joined == "el canal de las estrellas" ->
                        listOf("las", "estrellas")
                    joined == "history channel" -> listOf("history")
                    joined == "h2" -> listOf("history", "2")
                    else -> tokens
                }
            }

        val variantTokens = buildSet {
            for (t in coreTokens) {
                if (t in VARIANT_MARKER_TOKENS || t.all { it.isDigit() }) add(t)
            }
            if ("estrellas" in coreTokens) add("estrellas")
            if ("hh" in coreTokens) add("hh")
            if ("wild" in coreTokens) add("wild")
            if ("mundo" in coreTokens) add("mundo")
            if ("ae" in coreTokens) add("ae")
        }

        return ChannelSignature(
            rawName = rawName,
            rawTvgId = rawTvgId,
            normalizedFull = normName,
            coreTokens = coreTokens,
            coreString = coreTokens.joinToString(" "),
            countryCode = effectiveCountry,
            isInternacional = hasInternacional,
            variantTokens = variantTokens
        )
    }

    /**
     * Returns match score (> 0) or -1 if incompatible.
     * Enforces strict separation of Domestic vs Internacional and country variants.
     */
    fun scoreMatch(target: ChannelSignature, candidate: ChannelSignature): Int {
        // 1. NEVER cross Domestic <-> Internacional feeds
        if (target.isInternacional != candidate.isInternacional) return -1

        // 2. Country compatibility check:
        // If both specify a country (other than neutral "" or "int"), they MUST match!
        val tCountry = target.countryCode
        val cCountry = candidate.countryCode
        if (tCountry.isNotEmpty() && cCountry.isNotEmpty() &&
            tCountry != "int" && cCountry != "int" &&
            tCountry != "latam" && cCountry != "latam" &&
            tCountry != cCountry
        ) {
            return -1
        }

        // 3. Variant/Sub-brand conflict check (e.g. History vs History 2, Nat Geo vs Nat Geo Wild, Telemundo 51 vs East)
        if (target.variantTokens != candidate.variantTokens) {
            // Allow omitted trailing generic marker only when exact tvgId matches; otherwise disallow variant mismatch
            val exactTvg = target.rawTvgId.isNotBlank() &&
                target.rawTvgId.equals(candidate.rawTvgId, ignoreCase = true)
            if (!exactTvg) return -1
        }

        // 4. Exact XMLTV ID match (when country & internacional guards passed)
        if (target.rawTvgId.isNotBlank() && target.rawTvgId.equals(candidate.rawTvgId, ignoreCase = true)) {
            return 1000
        }

        if (target.coreString.isBlank() || candidate.coreString.isBlank()) return -1

        var score = 0
        if (target.coreString == candidate.coreString) {
            score = 500
        } else {
            val targetSet = target.coreTokens.toSet()
            val candidateSet = candidate.coreTokens.toSet()
            if (targetSet == candidateSet) {
                score = 440
            } else {
                // Allow minor token wrapper (like "canal rcn" vs "rcn", "canal 13 chile" vs "canal 13")
                // ONLY if all discriminating variant tokens already matched (checked above) and overlap >= 2 or single core word exact
                val strippedTarget = targetSet - setOf("canal", "channel", "de", "la", "el")
                val strippedCand = candidateSet - setOf("canal", "channel", "de", "la", "el")
                if (strippedTarget.isNotEmpty() && strippedTarget == strippedCand) {
                    score = 390
                } else {
                    return -1
                }
            }
        }

        // Country affinity bonus
        if (tCountry.isNotEmpty() && cCountry == tCountry) {
            score += 200
        } else if (tCountry.isEmpty() && cCountry in setOf("mx", "co", "ar", "es", "us", "latam")) {
            score += 40
        }

        // Exact Internacional affinity bonus
        if (target.isInternacional && candidate.isInternacional) {
            score += 120
        }

        // Penalize large token count divergence slightly
        score -= abs(target.coreTokens.size - candidate.coreTokens.size) * 5
        return score
    }

    /**
     * Preferred country source priority order for a given channel.
     */
    fun preferredCountriesForChannel(channel: LiveChannel): List<String> {
        val sig = buildChannelSignature(channel)
        if (sig.isInternacional) {
            // International Spanish feeds frequently live in ES, US, MX, CO, or AR guides
            return listOf("es", "us", "mx", "co", "ar", "cl", "pe", "ve", "pr")
        }
        if (sig.countryCode.isNotEmpty() && sig.countryCode != "latam" && sig.countryCode != "int") {
            return listOf(sig.countryCode)
        }
        // Generic Spanish/Latam pan-regional channels (Nat Geo, HBO, Discovery, History, A&E, etc.)
        return listOf("mx", "co", "ar", "es", "us", "cl", "pe", "ve")
    }
}
