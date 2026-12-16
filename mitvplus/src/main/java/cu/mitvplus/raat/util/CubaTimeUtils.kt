package cu.mitvplus.raat.util

import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object CubaTimeUtils {
    val CUBA_TIMEZONE: TimeZone = TimeZone.getTimeZone("GMT-4")

    private val DIACRITICS_REGEX = Regex("\\p{Mn}+")
    private val NON_ALNUM_SPACE_REGEX = Regex("[^a-z0-9\\s]")
    private val MULTI_SPACE_REGEX = Regex("\\s+")

    private val COUNTRY_TIMEZONE_IDS: Map<String, String> = mapOf(
        "colombia" to "America/Bogota",
        "col" to "America/Bogota",
        "venezuela" to "America/Caracas",
        "ven" to "America/Caracas",
        "ecuador" to "America/Guayaquil",
        "ecu" to "America/Guayaquil",
        "chile" to "America/Santiago",
        "chl" to "America/Santiago",
        "chi" to "America/Santiago",
        "mexico" to "America/Mexico_City",
        "mex" to "America/Mexico_City",
        "peru" to "America/Lima",
        "per" to "America/Lima",
        "argentina" to "America/Argentina/Buenos_Aires",
        "arg" to "America/Argentina/Buenos_Aires",
        "bolivia" to "America/La_Paz",
        "bol" to "America/La_Paz",
        "uruguay" to "America/Montevideo",
        "uru" to "America/Montevideo",
        "ury" to "America/Montevideo",
        "paraguay" to "America/Asuncion",
        "par" to "America/Asuncion",
        "pry" to "America/Asuncion",
        "panama" to "America/Panama",
        "pan" to "America/Panama",
        "puerto rico" to "America/Puerto_Rico",
        "espana" to "Europe/Madrid",
        "esp" to "Europe/Madrid",
        "spain" to "Europe/Madrid",
        "costa rica" to "America/Costa_Rica",
        "cri" to "America/Costa_Rica",
        "estados unidos" to "America/New_York",
        "eeuu" to "America/New_York",
        "ee uu" to "America/New_York",
        "usa" to "America/New_York",
        "united states" to "America/New_York",
        "honduras" to "America/Tegucigalpa",
        "hnd" to "America/Tegucigalpa",
        "hon" to "America/Tegucigalpa",
        "el salvador" to "America/El_Salvador",
        "salvador" to "America/El_Salvador",
        "slv" to "America/El_Salvador",
        "republica dominicana" to "America/Santo_Domingo",
        "dominicana" to "America/Santo_Domingo",
        "dom" to "America/Santo_Domingo",
        "rd" to "America/Santo_Domingo",
        "guatemala" to "America/Guatemala",
        "gtm" to "America/Guatemala",
        "gua" to "America/Guatemala",
        "nicaragua" to "America/Managua",
        "nic" to "America/Managua",
        "brasil" to "America/Sao_Paulo",
        "brazil" to "America/Sao_Paulo",
        "bra" to "America/Sao_Paulo",
        "canada" to "America/Toronto",
        "can" to "America/Toronto",
        "reino unido" to "Europe/London",
        "united kingdom" to "Europe/London",
        "inglaterra" to "Europe/London",
        "uk" to "Europe/London",
        "francia" to "Europe/Paris",
        "france" to "Europe/Paris",
        "fra" to "Europe/Paris",
        "italia" to "Europe/Rome",
        "italy" to "Europe/Rome",
        "ita" to "Europe/Rome",
        "alemania" to "Europe/Berlin",
        "germany" to "Europe/Berlin",
        "deu" to "Europe/Berlin",
        "portugal" to "Europe/Lisbon",
        "prt" to "Europe/Lisbon",
        "japon" to "Asia/Tokyo",
        "japan" to "Asia/Tokyo",
        "jpn" to "Asia/Tokyo",
        "corea del sur" to "Asia/Seoul",
        "south korea" to "Asia/Seoul"
    )

    private fun normalizeCountryKey(raw: String): String {
        val decomposed = Normalizer.normalize(raw.trim(), Normalizer.Form.NFD)
        val noAccents = DIACRITICS_REGEX.replace(decomposed, "").lowercase(Locale.ROOT)
        return MULTI_SPACE_REGEX.replace(NON_ALNUM_SPACE_REGEX.replace(noAccents, " "), " ").trim()
    }

    fun resolveCountryTimeZone(categoryOrCountry: String): TimeZone? {
        val key = normalizeCountryKey(categoryOrCountry)
        if (key.isEmpty()) return null
        if (key == "cuba" || key == "cub") return CUBA_TIMEZONE
        val tzId = COUNTRY_TIMEZONE_IDS[key] ?: return null
        return TimeZone.getTimeZone(tzId)
    }

    fun formatClock12h(timeZone: TimeZone, epochMs: Long = System.currentTimeMillis()): String {
        val sdf = SimpleDateFormat("hh:mm a", Locale.US)
        sdf.timeZone = timeZone
        return sdf.format(Date(epochMs))
    }

    fun formatCubaClock12h(epochMs: Long = System.currentTimeMillis()): String =
        formatClock12h(CUBA_TIMEZONE, epochMs)
}
