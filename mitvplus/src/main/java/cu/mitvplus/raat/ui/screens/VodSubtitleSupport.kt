package cu.mitvplus.raat.ui.screens

import android.graphics.Color as AndroidColor
import android.net.Uri
import android.util.TypedValue
import android.view.View
import androidx.annotation.OptIn
import androidx.compose.ui.graphics.toArgb
import androidx.media3.common.C
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import cu.mitvplus.raat.data.model.SubtitleBackground
import cu.mitvplus.raat.data.model.SubtitleColor
import cu.mitvplus.raat.data.model.SubtitleSize
import cu.mitvplus.raat.data.model.SubtitleTrackInfo
import cu.mitvplus.raat.ui.PlayerTarget
import cu.mitvplus.raat.ui.theme.SubtitleCyan
import cu.mitvplus.raat.ui.theme.SubtitleLime
import cu.mitvplus.raat.ui.theme.SubtitleYellow

@OptIn(UnstableApi::class)
internal object VodSubtitleSupport {

    fun isClosedCaptionMimeOrLabel(mime: String?, label: String?): Boolean {
        val m = mime.orEmpty().lowercase()
        val l = label.orEmpty().lowercase().trim()
        return "cea-608" in m || "cea-708" in m || "cea608" in m || "cea708" in m ||
            "eia-608" in m || "scte" in m ||
            l == "cc" || l.startsWith("cc ") || l.contains("closed caption")
    }

    fun normalizeLanguageCode(rawLang: String): String {
        val low = rawLang.trim().lowercase()
        return when {
            low.isEmpty() || low == "und" -> "es"
            low == "es" || low == "spa" || low == "esp" ||
                low.startsWith("es-") || low.startsWith("es_") ||
                "español" in low || "espanol" in low || "spanish" in low ||
                "latino" in low || "latam" in low || "castellano" in low || "419" in low -> "es"
            low == "en" || low == "eng" ||
                low.startsWith("en-") || low.startsWith("en_") ||
                "inglés" in low || "ingles" in low || "english" in low -> "en"
            low == "pt" || low == "por" ||
                low.startsWith("pt-") || low.startsWith("pt_") ||
                "portugués" in low || "portugues" in low || "portuguese" in low || "brasil" in low -> "pt"
            low == "fr" || low == "fra" || low == "fre" ||
                low.startsWith("fr-") || low.startsWith("fr_") ||
                "francés" in low || "frances" in low || "french" in low -> "fr"
            low == "de" || low == "deu" || low == "ger" ||
                "alemán" in low || "aleman" in low || "german" in low -> "de"
            low == "it" || low == "ita" ||
                "italiano" in low || "italian" in low -> "it"
            low == "ja" || low == "jpn" ||
                "japonés" in low || "japones" in low || "japanese" in low -> "ja"
            else -> low.substringBefore('-').substringBefore('_').ifBlank { "es" }
        }
    }

    fun displayLanguageLabel(rawLang: String): String {
        val trimmed = rawLang.trim()
        if (trimmed.isEmpty() || trimmed.equals("und", ignoreCase = true)) return "Español"
        val low = trimmed.lowercase()
        return when {
            low == "es" || low == "spa" || low == "esp" ||
                low.startsWith("es-") || low.startsWith("es_") ||
                "español" in low || "espanol" in low || "spanish" in low -> "Español"
            "latino" in low || "latam" in low -> "Español"
            low == "en" || low == "eng" ||
                low.startsWith("en-") || low.startsWith("en_") ||
                "inglés" in low || "ingles" in low || "english" in low -> "Inglés"
            low == "pt" || low == "por" ||
                low.startsWith("pt-") || low.startsWith("pt_") ||
                "portugués" in low || "portugues" in low || "portuguese" in low -> "Portugués"
            low == "fr" || low == "fra" || low == "fre" ||
                "francés" in low || "frances" in low || "french" in low -> "Francés"
            low == "de" || low == "deu" || low == "ger" || "german" in low || "alemán" in low -> "Alemán"
            low == "it" || low == "ita" || "italian" in low || "italiano" in low -> "Italiano"
            low == "ja" || low == "jpn" || "japanese" in low || "japonés" in low -> "Japonés"
            else -> trimmed.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        }
    }

    fun preferredTextLanguagesFor(preferenceLanguage: String): List<String> {
        val code = normalizeLanguageCode(preferenceLanguage)
        return when (code) {
            "es" -> listOf("es", "spa", "es-419", "es-ES", "es-MX", "Español", "Latino")
            "en" -> listOf("en", "eng", "en-US", "en-GB", "Inglés", "English")
            "pt" -> listOf("pt", "por", "pt-BR", "Portugués", "Portuguese")
            "fr" -> listOf("fr", "fra", "fre", "Francés", "French")
            else -> listOf(preferenceLanguage.trim(), code).distinct().filter { it.isNotBlank() }
        }
    }

    fun resolveSubtitleMimeType(format: String, url: String): String {
        val fmt = format.trim().lowercase()
        val cleanUrl = url.substringBefore('?').substringBefore('#').trim().lowercase()
        return when {
            "vtt" in fmt || cleanUrl.endsWith(".vtt") -> MimeTypes.TEXT_VTT
            "ass" in fmt || "ssa" in fmt || cleanUrl.endsWith(".ass") || cleanUrl.endsWith(".ssa") -> MimeTypes.TEXT_SSA
            "ttml" in fmt || "dfxp" in fmt || "xml" in fmt ||
                cleanUrl.endsWith(".ttml") || cleanUrl.endsWith(".dfxp") || cleanUrl.endsWith(".xml") -> MimeTypes.APPLICATION_TTML
            else -> MimeTypes.APPLICATION_SUBRIP
        }
    }

    fun buildVodSubtitleConfigurations(
        subtitles: List<SubtitleTrackInfo>,
        subtitleEnabled: Boolean,
        preferredLanguage: String
    ): List<Media3Item.SubtitleConfiguration> {
        if (subtitles.isEmpty()) return emptyList()
        val prefCode = normalizeLanguageCode(preferredLanguage)
        val allowDefault = subtitleEnabled && !preferredLanguage.equals("Desactivado", ignoreCase = true)
        val matchingIndex = subtitles.indexOfFirst { sub ->
            normalizeLanguageCode(sub.language) == prefCode
        }.takeIf { it >= 0 } ?: 0

        return subtitles.mapIndexedNotNull { idx, sub ->
            val cleanUrl = sub.url.trim()
            if (cleanUrl.isEmpty()) return@mapIndexedNotNull null
            val isoLang = normalizeLanguageCode(sub.language)
            val label = displayLanguageLabel(sub.language)
            val mime = resolveSubtitleMimeType(sub.format, cleanUrl)
            Media3Item.SubtitleConfiguration.Builder(Uri.parse(cleanUrl))
                .setMimeType(mime)
                .setLanguage(isoLang)
                .setLabel(label)
                .setSelectionFlags(if (allowDefault && idx == matchingIndex) C.SELECTION_FLAG_DEFAULT else 0)
                .build()
        }
    }

    fun buildCaptionStyle(
        color: SubtitleColor,
        background: SubtitleBackground
    ): CaptionStyleCompat {
        val fgColor = when (color) {
            SubtitleColor.WHITE -> AndroidColor.WHITE
            SubtitleColor.YELLOW -> SubtitleYellow.toArgb()
            SubtitleColor.CYAN -> SubtitleCyan.toArgb()
            SubtitleColor.LIME -> SubtitleLime.toArgb()
        }
        val bgColor = when (background) {
            SubtitleBackground.NONE, SubtitleBackground.OUTLINE -> AndroidColor.TRANSPARENT
            SubtitleBackground.BOX -> AndroidColor.argb(210, 0, 0, 0)
        }
        val edgeType = when (background) {
            SubtitleBackground.OUTLINE -> CaptionStyleCompat.EDGE_TYPE_OUTLINE
            SubtitleBackground.NONE -> CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW
            SubtitleBackground.BOX -> CaptionStyleCompat.EDGE_TYPE_NONE
        }
        val edgeColor = when (background) {
            SubtitleBackground.BOX -> AndroidColor.TRANSPARENT
            SubtitleBackground.OUTLINE, SubtitleBackground.NONE -> AndroidColor.BLACK
        }
        return CaptionStyleCompat(
            fgColor,
            bgColor,
            AndroidColor.TRANSPARENT,
            edgeType,
            edgeColor,
            null
        )
    }

    fun applyStyleToSubtitleView(
        subtitleView: SubtitleView?,
        isVod: Boolean,
        subtitleEnabled: Boolean,
        subtitleLanguage: String,
        subtitleSize: SubtitleSize,
        subtitleColor: SubtitleColor,
        subtitleBackground: SubtitleBackground
    ) {
        val sv = subtitleView ?: return
        val shouldShow = isVod &&
            subtitleEnabled &&
            !subtitleLanguage.equals("Desactivado", ignoreCase = true)
        val desiredVisibility = if (shouldShow) View.VISIBLE else View.GONE
        if (sv.visibility != desiredVisibility) {
            sv.visibility = desiredVisibility
        }
        if (isVod) {
            sv.setApplyEmbeddedStyles(false)
            sv.setApplyEmbeddedFontSizes(false)
            sv.setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, subtitleSize.fontSizeSp)
            sv.setStyle(buildCaptionStyle(subtitleColor, subtitleBackground))
        }
    }

    fun applyTrackSelection(
        player: Player,
        target: PlayerTarget,
        subtitleEnabled: Boolean,
        subtitleLanguage: String
    ) {
        // Keep Live TV channel subtitle / CC blocking strictly untouched
        if (target !is PlayerTarget.Vod) {
            val liveParams = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .setIgnoredTextSelectionFlags(
                    C.SELECTION_FLAG_DEFAULT or C.SELECTION_FLAG_FORCED or C.SELECTION_FLAG_AUTOSELECT
                )
                .setSelectUndeterminedTextLanguage(false)
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .build()
            if (liveParams != player.trackSelectionParameters) {
                player.trackSelectionParameters = liveParams
            }
            return
        }

        val wantsSubtitles = subtitleEnabled && !subtitleLanguage.equals("Desactivado", ignoreCase = true)
        if (!wantsSubtitles) {
            val offParams = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setSelectUndeterminedTextLanguage(false)
                .build()
            if (offParams != player.trackSelectionParameters) {
                player.trackSelectionParameters = offParams
            }
            return
        }

        val currentTracks = player.currentTracks
        val textGroups = currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
        val preferredCode = normalizeLanguageCode(subtitleLanguage)

        data class Candidate(
            val group: Tracks.Group,
            val trackIndex: Int,
            val score: Int
        )

        val candidates = mutableListOf<Candidate>()
        for (group in textGroups) {
            for (tIdx in 0 until group.length) {
                val fmt = group.getTrackFormat(tIdx)
                if (isClosedCaptionMimeOrLabel(fmt.sampleMimeType, fmt.label)) continue
                val support = group.getTrackSupport(tIdx)
                if (support == C.FORMAT_UNSUPPORTED_TYPE || support == C.FORMAT_UNSUPPORTED_SUBTYPE) continue

                val langCode = fmt.language?.takeIf { it.isNotBlank() && !it.equals("und", true) }
                    ?.let(::normalizeLanguageCode)
                val labelCode = fmt.label?.takeIf { it.isNotBlank() }
                    ?.let(::normalizeLanguageCode)
                val matchesLang = langCode == preferredCode || labelCode == preferredCode

                var score = 0
                if (matchesLang) score += 100
                if (support == C.FORMAT_HANDLED) score += 20
                if (group.isTrackSelected(tIdx)) score += 2
                candidates += Candidate(group, tIdx, score)
            }
        }

        val bestCandidate = candidates.maxByOrNull { it.score }
        val builder = player.trackSelectionParameters.buildUpon()
            .setIgnoredTextSelectionFlags(0)
            .setSelectUndeterminedTextLanguage(true)
            .setPreferredTextLanguages(*preferredTextLanguagesFor(subtitleLanguage).toTypedArray())
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)

        if (bestCandidate != null) {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .addOverride(TrackSelectionOverride(bestCandidate.group.mediaTrackGroup, bestCandidate.trackIndex))
        } else if (textGroups.isNotEmpty()) {
            // Only Closed Captions exist in the stream -> keep text disabled so CEA-608/708 never render
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        } else {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
        }

        val vodParams = builder.build()
        if (vodParams != player.trackSelectionParameters) {
            player.trackSelectionParameters = vodParams
        }
    }

    fun mergeSubtitleLanguageOptions(
        itemLanguages: List<String>,
        streamSubtitles: List<SubtitleTrackInfo>,
        tracks: Tracks
    ): List<String> {
        val detected = linkedSetOf<String>()
        streamSubtitles.forEach { sub ->
            if (sub.url.isNotBlank()) {
                detected += displayLanguageLabel(sub.language)
            }
        }
        tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }.forEach { group ->
            for (tIdx in 0 until group.length) {
                val fmt = group.getTrackFormat(tIdx)
                if (isClosedCaptionMimeOrLabel(fmt.sampleMimeType, fmt.label)) continue
                val support = group.getTrackSupport(tIdx)
                if (support == C.FORMAT_UNSUPPORTED_TYPE || support == C.FORMAT_UNSUPPORTED_SUBTYPE) continue
                val raw = fmt.label?.takeIf { it.isNotBlank() }
                    ?: fmt.language?.takeIf { it.isNotBlank() && !it.equals("und", true) }
                    ?: "Español"
                detected += displayLanguageLabel(raw)
            }
        }
        val baseWithoutOff = itemLanguages.filterNot { it.equals("Desactivado", ignoreCase = true) }
        val merged = (detected + baseWithoutOff).distinct()
        return merged + "Desactivado"
    }
}
