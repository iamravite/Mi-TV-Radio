package cu.mitvplus.raat.data

import cu.mitvplus.raat.data.model.LiveChannel
import java.text.Normalizer

/**
 * Matches the 52 favorite channels (#3 through #54) requested by the user screenshots
 * so they are automatically added to Favorites as soon as live channels load.
 */
object DefaultFavoriteChannels {

    data class PresetChannelRule(
        val key: String,
        val matcher: (normalizedName: String) -> Boolean
    )

    val presetRules: List<PresetChannelRule> = listOf(
        PresetChannelRule("ae_hd") { it == "a e hd" || it == "a e" || it == "ae hd" },
        PresetChannelRule("adult_swim") { it.startsWith("adult swim") },
        PresetChannelRule("animal_planet_hd") { it.startsWith("animal planet") },
        PresetChannelRule("antena_3_hd") { it == "antena 3 hd" || it == "antena 3" },
        PresetChannelRule("antena_3_int") { it.startsWith("antena 3 intern") },
        PresetChannelRule("azteca_1_hd") { it.startsWith("azteca 1") || it.startsWith("azteca uno") },
        PresetChannelRule("canal_13_chile_hd") { it.startsWith("canal 13 chile") },
        PresetChannelRule("canal_las_estrellas") { it.contains("canal de las estrellas") || it == "las estrellas" || it == "las estrellas hd" },
        PresetChannelRule("caracol_col_hd") { it.startsWith("caracol col") || it == "caracol hd" || it == "caracol tv" },
        PresetChannelRule("caso_cerrado") { it.startsWith("caso cerrado") },
        PresetChannelRule("cnn_espanol") { it.startsWith("cnn espanol") || it.startsWith("cnn en espanol") },
        PresetChannelRule("dark_espana_hd") { it.startsWith("dark espana") || it == "dark hd" },
        PresetChannelRule("discovery_channel") { it == "discovery channel" || it == "discovery channel hd" },
        PresetChannelRule("discovery_hh") { it == "discovery h h" || it == "discovery hh" || it == "discovery h y h" },
        PresetChannelRule("discovery_hd") { it == "discovery hd" || it == "discovery" },
        PresetChannelRule("discovery_home_health") { it.startsWith("discovery home") },
        PresetChannelRule("discovery_id_hd") { it.startsWith("discovery id") || it == "id discovery" },
        PresetChannelRule("discovery_science") { it.startsWith("discovery science") },
        PresetChannelRule("discovery_tlc_hd") { it.startsWith("discovery tlc") || it == "tlc hd" },
        PresetChannelRule("discovery_world") { it.startsWith("discovery world") },
        PresetChannelRule("dw_espanol") { it.startsWith("dw en espanol") || it == "dw espanol" },
        PresetChannelRule("el_gourmet_hd") { it.startsWith("el gourmet") },
        PresetChannelRule("ewtn_hd") { it.startsWith("ewtn") },
        PresetChannelRule("food_network") { it.startsWith("food network") },
        PresetChannelRule("hbo_hd") { it == "hbo hd" || it == "hbo" },
        PresetChannelRule("hgtv_hd") { it.startsWith("hgtv") },
        PresetChannelRule("history_2_hd") { it.startsWith("history 2") || it == "h2 hd" },
        PresetChannelRule("history_hd") { it == "history hd" || it == "history" || it == "history channel" },
        PresetChannelRule("history_usa_esp") { it.startsWith("history usa esp") },
        PresetChannelRule("hola_tv_hd") { it.startsWith("hola tv") },
        PresetChannelRule("la_1_hd") { it == "la 1 hd" || it == "la 1" || it == "tve la 1" },
        PresetChannelRule("mas_chic_hd") { it.startsWith("mas chic") },
        PresetChannelRule("nat_geo_hd") { it == "nat geo hd" || it == "nat geo" },
        PresetChannelRule("nat_geo_mundo") { it.startsWith("nat geo mundo") },
        PresetChannelRule("nat_geo_wild_hd") { it.startsWith("nat geo wild") },
        PresetChannelRule("national_geographic") { it.startsWith("national geographic") },
        PresetChannelRule("odisea_hd") { it.startsWith("odisea") },
        PresetChannelRule("rcn_hd") { it == "rcn hd" || it == "rcn" || it == "canal rcn" },
        PresetChannelRule("revry_latinx") { it.startsWith("revry latinx") || it.startsWith("ravery") || it.startsWith("revry tv") },
        PresetChannelRule("telecinco_hd") { it.startsWith("telecinco") },
        PresetChannelRule("telehit_hd") { it == "telehit hd" || it == "telehit" },
        PresetChannelRule("telemundo_51") { it.startsWith("telemundo 51") },
        PresetChannelRule("telemundo_east") { it.startsWith("telemundo east") },
        PresetChannelRule("telemundo_int") { it.startsWith("telemundo intern") },
        PresetChannelRule("teleonce_pr_hd") { it.startsWith("teleonce pr") || it == "teleonce" },
        PresetChannelRule("televen") { it == "televen" || it == "televen hd" },
        PresetChannelRule("tv_marti") { it == "tv marti" || it.startsWith("tv marti ") },
        PresetChannelRule("tve") { it == "tve" || it == "tve hd" },
        PresetChannelRule("tve_internacional_hd") { it.startsWith("tve internacio") || it == "iternacional hd" || it == "internacional hd" },
        PresetChannelRule("unicable_hd") { it.startsWith("unicable") },
        PresetChannelRule("unimas_east_hd") { it.startsWith("unimas east") || it == "unimas hd" },
        PresetChannelRule("univision_23") { it.startsWith("univision 23") },
        PresetChannelRule("univision_east_hd") { it.startsWith("univision east") },
        PresetChannelRule("venevision_hd") { it.startsWith("venevision") }
    )

    private val DIACRITICS_REGEX = Regex("""\p{Mn}+""")
    private val NON_ALNUM_REGEX = Regex("""[^a-z0-9\s]""")
    private val WHITESPACE_REGEX = Regex("""\s+""")

    fun normalizeChannelName(raw: String): String {
        val decomposed = Normalizer.normalize(raw.lowercase(), Normalizer.Form.NFD)
        return decomposed
            .replace(DIACRITICS_REGEX, "")
            .replace('&', ' ')
            .replace(NON_ALNUM_REGEX, " ")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
    }

    /**
     * Finds newly matching preset favorite channel IDs and their corresponding preset keys
     * among [channels], ignoring any preset keys already in [alreadySeededKeys].
     */
    fun findNewlyMatchedFavorites(
        channels: List<LiveChannel>,
        alreadySeededKeys: Set<String>
    ): Pair<Set<String>, Set<String>> {
        val pendingRules = presetRules.filterNot { it.key in alreadySeededKeys }
        if (pendingRules.isEmpty() || channels.isEmpty()) return emptySet<String>() to emptySet()

        val matchedChannelIds = linkedSetOf<String>()
        val matchedKeys = linkedSetOf<String>()

        for (channel in channels) {
            val norm = normalizeChannelName(channel.name)
            if (norm.isEmpty()) continue
            for (rule in pendingRules) {
                if (rule.key in matchedKeys) continue
                if (rule.matcher(norm)) {
                    matchedChannelIds += channel.id
                    matchedKeys += rule.key
                }
            }
        }
        return matchedChannelIds to matchedKeys
    }
}
