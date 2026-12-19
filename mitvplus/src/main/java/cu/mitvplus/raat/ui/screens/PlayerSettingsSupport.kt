package cu.mitvplus.raat.ui.screens

import cu.mitvplus.raat.data.M3uAndCatalogParser
import cu.mitvplus.raat.data.model.AspectRatioMode
import cu.mitvplus.raat.data.model.DetectedAudioTrack
import cu.mitvplus.raat.data.model.DetectedVideoTrack
import cu.mitvplus.raat.data.model.StreamQualityVariant
import cu.mitvplus.raat.data.model.SubtitleBackground
import java.text.Normalizer
import kotlin.math.abs

internal data class UnifiedQualityOption(
    val label: String,
    val heightPx: Int,
    val isSelected: Boolean,
    val testTag: String,
    val isAuto: Boolean = false,
    val hlsTrack: DetectedVideoTrack? = null,
    val variantIndex: Int? = null,
    val badgeNumber: Int? = null
)

internal data class UnifiedAudioOption(
    val label: String,
    val isSelected: Boolean,
    val testTag: String,
    val track: DetectedAudioTrack? = null,
    val variantIndex: Int? = null,
    val preferenceLanguageValue: String = label
)

internal object PlayerSettingsSupport {

    private val CODEC_OR_TECH_REGEX = Regex(
        """\b(?:e-?ac-?3|ac-?3|aac|mp2|mp3|dts(?:-?hd)?|opus|flac|pcm|dolby(?:\s+digital(?:\s+plus)?)?|atmos|hevc|h\.?265|h\.?264|avc1?|av0?1|vp9|mpeg-?2|x264|x265|hdr10\+?|hdr)\b""",
        RegexOption.IGNORE_CASE
    )
    private val BITRATE_REGEX = Regex("""\b\d+(?:[.,]\d+)?\s*(?:mbps|kbps|bps)\b""", RegexOption.IGNORE_CASE)
    private val CHANNEL_LAYOUT_REGEX = Regex("""\b(?:\d+(?:\.\d+)?\s*ch|2\.0|2\.1|5\.1|6\.1|7\.1)\b""", RegexOption.IGNORE_CASE)
    private val RESOLUTION_TOKEN_REGEX = Regex("""\b(?:2160|1440|1080|720|576|480|360|240)p\b""", RegexOption.IGNORE_CASE)
    private val DIACRITICS_REGEX = Regex("""\p{InCombiningDiacriticalMarks}+""")
    private val NON_ALNUM_SLUG_REGEX = Regex("""[^a-z0-9]+""")
    private val EMPTY_PARENS_REGEX = Regex("""\(\s*\)""")
    private val EMPTY_BRACKETS_REGEX = Regex("""\[\s*]""")
    private val SEPARATORS_REGEX = Regex("""[·|•/\\]+""")
    private val MULTI_SPACE_REGEX = Regex("""\s{2,}""")
    private val SOURCE_OPTION_REGEX = Regex("""^(?:fuente|opci[oó]n)\s*\d+$""", RegexOption.IGNORE_CASE)
    private val AD_WORD_REGEX = Regex("""\bad\b""")
    private val GENERIC_AUDIO_REGEX = Regex("""^audio\s*\d*$""")

    fun toTestTagSlug(raw: String): String {
        val normalized = Normalizer.normalize(raw.trim().lowercase(), Normalizer.Form.NFD)
            .replace(DIACRITICS_REGEX, "")
            .replace(NON_ALNUM_SLUG_REGEX, "_")
            .trim('_')
        return normalized.ifEmpty { "opcion" }
    }

    fun stripTechnicalJargon(raw: String): String {
        var cleaned = raw.trim()
        if (cleaned.isEmpty()) return ""
        cleaned = BITRATE_REGEX.replace(cleaned, " ")
        cleaned = CODEC_OR_TECH_REGEX.replace(cleaned, " ")
        cleaned = CHANNEL_LAYOUT_REGEX.replace(cleaned, " ")
        cleaned = cleaned
            .replace(EMPTY_PARENS_REGEX, " ")
            .replace(EMPTY_BRACKETS_REGEX, " ")
            .replace(SEPARATORS_REGEX, " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim(' ', '-', ':', '·', '|', '(', ')', '[', ']')
        return cleaned
    }

    fun friendlyQualityLabel(
        heightPx: Int,
        rawLabel: String = "",
        disambigSuffix: String = ""
    ): String {
        val inferredHeight = if (heightPx > 0) {
            heightPx
        } else {
            M3uAndCatalogParser.parseResolutionHeight(rawLabel)
        }
        val base = when {
            inferredHeight >= 2160 -> "${inferredHeight}p"
            inferredHeight > 0 -> "${inferredHeight}p"
            else -> {
                val stripped = stripTechnicalJargon(
                    RESOLUTION_TOKEN_REGEX.replace(rawLabel, " ")
                )
                val low = stripped.lowercase()
                when {
                    "4k" in low || "uhd" in low || "ultra" in low -> "2160p"
                    "fhd" in low || "full hd" in low -> "1080p"
                    low == "hd" || low == "sd" || "alta" in low || "estándar" in low || "estandar" in low -> "Detectando…"
                    SOURCE_OPTION_REGEX.matches(stripped) -> stripped
                    else -> "Detectando…"
                }
            }
        }
        return if (disambigSuffix.isNotBlank()) "$base · $disambigSuffix" else base
    }

    fun cleanHumanAudioLabel(raw: String, fallbackNumber: Int = 1): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.equals("und", ignoreCase = true)) {
            return if (fallbackNumber <= 1) "Audio original" else "Audio $fallbackNumber"
        }
        val withoutRes = RESOLUTION_TOKEN_REGEX.replace(trimmed, " ")
        val stripped = stripTechnicalJargon(withoutRes)
        val low = stripped.lowercase()
        val isDescriptive = "descript" in low || "audiodes" in low || "narr" in low ||
            AD_WORD_REGEX.containsMatchIn(trimmed.lowercase())

        if (low.isEmpty() || low == "und" || GENERIC_AUDIO_REGEX.matches(low)) {
            return if (fallbackNumber <= 1) "Audio original" else "Audio $fallbackNumber"
        }

        val base = VodSubtitleSupport.formatAudioOptionLabel(stripped)
            .takeIf { it.isNotBlank() && !it.equals("Und", ignoreCase = true) }
            ?: if (fallbackNumber <= 1) "Audio original" else "Audio $fallbackNumber"

        return if (isDescriptive && !base.contains("Descriptivo", ignoreCase = true)) {
            "$base (Descriptivo)"
        } else {
            base
        }
    }

    private fun extractVariantAudioRaw(variant: StreamQualityVariant): String {
        if (variant.audioInfo.isNotBlank()) return variant.audioInfo
        val cleaned = RESOLUTION_TOKEN_REGEX.replace(variant.label, " ")
        val stripped = stripTechnicalJargon(cleaned)
        val low = stripped.lowercase()
        val hasAudioHint = "latino" in low || "latam" in low || "español" in low || "espanol" in low ||
            "spanish" in low || "castellano" in low || "inglés" in low || "ingles" in low ||
            "english" in low || "portugu" in low || "franc" in low || "subtitul" in low ||
            "original" in low || "dual" in low
        return if (hasAudioHint) stripped else ""
    }

    fun buildUnifiedAudioOptions(
        isVod: Boolean,
        detectedAudioTracks: List<DetectedAudioTrack>,
        qualityVariants: List<StreamQualityVariant>,
        activeVariantIdx: Int,
        itemAudioTracks: List<String>,
        preferredAudioLanguage: String,
        isResolvingStream: Boolean
    ): List<UnifiedAudioOption> {
        val options = mutableListOf<UnifiedAudioOption>()
        val usedTagSlugs = mutableMapOf<String, Int>()

        fun nextTag(label: String): String {
            val base = toTestTagSlug(label)
            val count = (usedTagSlugs[base] ?: 0) + 1
            usedTagSlugs[base] = count
            return if (count == 1) "player_audio_$base" else "player_audio_${base}_$count"
        }

        val activeVariant = qualityVariants.getOrNull(activeVariantIdx)
        val activeVariantAudioRaw = activeVariant?.let(::extractVariantAudioRaw).orEmpty()
        val activeVariantCleanAudio = if (activeVariantAudioRaw.isNotBlank()) {
            cleanHumanAudioLabel(activeVariantAudioRaw)
        } else {
            ""
        }

        // Collect clean variant audio buckets grouped by normalized clean label
        val variantGroupsByAudio = linkedMapOf<String, MutableList<IndexedValue<StreamQualityVariant>>>()
        qualityVariants.forEachIndexed { idx, variant ->
            val rawAudio = extractVariantAudioRaw(variant)
            if (rawAudio.isNotBlank()) {
                val cleanLabel = cleanHumanAudioLabel(rawAudio)
                variantGroupsByAudio.getOrPut(cleanLabel) { mutableListOf() }
                    .add(IndexedValue(idx, variant))
            }
        }

        val activeHeight = activeVariant?.heightPx ?: 0
        fun bestVariantIndexForAudio(entries: List<IndexedValue<StreamQualityVariant>>): Int {
            if (entries.size == 1) return entries.first().index
            if (activeVariantIdx >= 0) {
                entries.firstOrNull { it.index == activeVariantIdx }?.let { return it.index }
            }
            if (activeHeight > 0) {
                entries.minByOrNull { abs(it.value.heightPx - activeHeight) }?.let { return it.index }
            }
            return entries.first().index
        }

        // 1. Embedded ExoPlayer tracks (clean & deduplicate pure codec/channel duplicates first)
        val embeddedByCleanLabel = linkedMapOf<String, DetectedAudioTrack>()
        detectedAudioTracks.forEachIndexed { idx, tr ->
            val cleanLabel = cleanHumanAudioLabel(tr.label, fallbackNumber = idx + 1)
            val existing = embeddedByCleanLabel[cleanLabel]
            if (existing == null || (!existing.isSelected && tr.isSelected)) {
                embeddedByCleanLabel[cleanLabel] = tr
            }
        }

        embeddedByCleanLabel.forEach { (baseLabel, track) ->
            val isGenericTrack = baseLabel == "Audio original" || baseLabel.startsWith("Audio ")
            val refinedLabel = when {
                isGenericTrack && activeVariantCleanAudio.isNotBlank() && embeddedByCleanLabel.size == 1 -> {
                    activeVariantCleanAudio
                }
                track.isSelected &&
                    activeVariantCleanAudio.isNotBlank() &&
                    VodSubtitleSupport.normalizeLanguageCode(baseLabel) ==
                    VodSubtitleSupport.normalizeLanguageCode(activeVariantCleanAudio) &&
                    embeddedByCleanLabel.keys.count {
                        VodSubtitleSupport.normalizeLanguageCode(it) == VodSubtitleSupport.normalizeLanguageCode(baseLabel)
                    } == 1 &&
                    !variantGroupsByAudio.keys.any {
                        it.equals(baseLabel, ignoreCase = true) && !it.equals(activeVariantCleanAudio, ignoreCase = true)
                    } -> {
                    activeVariantCleanAudio
                }
                else -> baseLabel
            }
            if (options.none { it.label.equals(refinedLabel, ignoreCase = true) }) {
                options += UnifiedAudioOption(
                    label = refinedLabel,
                    isSelected = track.isSelected,
                    testTag = nextTag(refinedLabel),
                    track = track,
                    preferenceLanguageValue = VodSubtitleSupport.resolveAudioPreferenceChoice(refinedLabel) ?: refinedLabel
                )
            }
        }

        // 2. Unify stream-level multi-audio variants without duplicating embedded tracks
        variantGroupsByAudio.forEach { (variantLabel, entries) ->
            val targetCode = VodSubtitleSupport.normalizeLanguageCode(variantLabel)
            val alreadyRepresented = options.any { existing ->
                existing.label.equals(variantLabel, ignoreCase = true) ||
                    (targetCode.isNotEmpty() &&
                        variantGroupsByAudio.keys.count { VodSubtitleSupport.normalizeLanguageCode(it) == targetCode } <= 1 &&
                        VodSubtitleSupport.normalizeLanguageCode(existing.label) == targetCode)
            }
            if (!alreadyRepresented) {
                val chosenVariantIdx = bestVariantIndexForAudio(entries)
                val isSelected = when {
                    options.any { it.isSelected } -> false
                    activeVariantIdx >= 0 -> entries.any { it.index == activeVariantIdx }
                    else -> variantLabel.equals(preferredAudioLanguage, ignoreCase = true)
                }
                options += UnifiedAudioOption(
                    label = variantLabel,
                    isSelected = isSelected,
                    testTag = nextTag(variantLabel),
                    variantIndex = chosenVariantIdx,
                    preferenceLanguageValue = VodSubtitleSupport.resolveAudioPreferenceChoice(variantLabel) ?: variantLabel
                )
            }
        }

        // Ensure at least one option looks selected when variants exist
        if (options.isNotEmpty() && options.none { it.isSelected }) {
            val prefIdx = options.indexOfFirst {
                it.label.equals(preferredAudioLanguage, ignoreCase = true) ||
                    (VodSubtitleSupport.normalizeLanguageCode(preferredAudioLanguage).isNotEmpty() &&
                        VodSubtitleSupport.normalizeLanguageCode(it.label) ==
                        VodSubtitleSupport.normalizeLanguageCode(preferredAudioLanguage))
            }.takeIf { it >= 0 } ?: 0
            options[prefIdx] = options[prefIdx].copy(isSelected = true)
        }

        if (options.isNotEmpty()) return options

        // 3. Pre-resolution VOD metadata fallback
        if (isVod && itemAudioTracks.isNotEmpty()) {
            val cleanMeta = itemAudioTracks.map { cleanHumanAudioLabel(it) }.distinct()
            val prefCode = VodSubtitleSupport.normalizeLanguageCode(preferredAudioLanguage)
            val selectedIdx = cleanMeta.indexOfFirst {
                it.equals(preferredAudioLanguage, ignoreCase = true) ||
                    (prefCode.isNotEmpty() && VodSubtitleSupport.normalizeLanguageCode(it) == prefCode)
            }.takeIf { it >= 0 } ?: 0
            return cleanMeta.mapIndexed { idx, lbl ->
                UnifiedAudioOption(
                    label = lbl,
                    isSelected = idx == selectedIdx,
                    testTag = nextTag(lbl),
                    preferenceLanguageValue = VodSubtitleSupport.resolveAudioPreferenceChoice(lbl) ?: lbl
                )
            }
        }

        if (isResolvingStream) return emptyList()

        return listOf(
            UnifiedAudioOption(
                label = "Audio original",
                isSelected = true,
                testTag = "player_audio_original",
                preferenceLanguageValue = "Original"
            )
        )
    }

    fun buildUnifiedQualityOptions(
        detectedVideoTracks: List<DetectedVideoTrack>,
        qualityVariants: List<StreamQualityVariant>,
        activeVariantIdx: Int,
        manualAutoSelected: Boolean,
        detectedVideoHeight: Int,
        activeVariantLabel: String?,
        probedHeightsByVariant: Map<Int, Int> = emptyMap()
    ): List<UnifiedQualityOption> {
        // Case 1: Adaptive HLS/DASH tracks detected by ExoPlayer
        if (detectedVideoTracks.size > 1) {
            val out = mutableListOf<UnifiedQualityOption>()
            out += UnifiedQualityOption(
                label = "Automático",
                heightPx = 0,
                isSelected = manualAutoSelected,
                testTag = "quality_track_auto",
                isAuto = true
            )
            val groupedByHeight = detectedVideoTracks.groupBy { it.heightPx }
            val heightCounters = mutableMapOf<Int, Int>()
            detectedVideoTracks.forEach { track ->
                val sameHeightTracks = groupedByHeight[track.heightPx].orEmpty()
                val ordinal = heightCounters[track.heightPx] ?: 0
                heightCounters[track.heightPx] = ordinal + 1
                val suffix = when {
                    sameHeightTracks.size <= 1 -> ""
                    sameHeightTracks.size == 2 -> if (ordinal == 0) "Mejor" else "Ahorro"
                    else -> ""
                }
                val hlsBadge = if (sameHeightTracks.size > 2) ordinal + 1 else null
                out += UnifiedQualityOption(
                    label = friendlyQualityLabel(track.heightPx, track.label, suffix),
                    heightPx = track.heightPx,
                    isSelected = !manualAutoSelected && track.isSelected,
                    testTag = "quality_track_${track.heightPx}_${track.trackIndex}",
                    hlsTrack = track,
                    badgeNumber = hlsBadge
                )
            }
            return out
        }

        // Case 2: Multiple portal / source variants — filter out pure audio-language duplicates!
        if (qualityVariants.size > 1) {
            val activeVariant = qualityVariants.getOrNull(activeVariantIdx)
            val activeAudioClean = activeVariant?.let(::extractVariantAudioRaw)
                ?.takeIf { it.isNotBlank() }
                ?.let { cleanHumanAudioLabel(it) }
                .orEmpty()

            // Keep variants that match active audio (if multi-audio variants exist), else keep all
            val matchingAudioIndexed = qualityVariants.mapIndexed { idx, v -> IndexedValue(idx, v) }
                .filter { (_, v) ->
                    if (activeAudioClean.isEmpty()) {
                        true
                    } else {
                        val vAudio = extractVariantAudioRaw(v)
                        vAudio.isBlank() || cleanHumanAudioLabel(vAudio).equals(activeAudioClean, ignoreCase = true)
                    }
                }
            val pool = matchingAudioIndexed.ifEmpty {
                qualityVariants.mapIndexed { idx, v -> IndexedValue(idx, v) }
            }

            if (pool.size > 1) {
                val effectiveHeights = pool.map { (origIdx, variant) ->
                    val probeKey = variant.trackIndex.takeIf { it >= 0 } ?: origIdx
                    when {
                        origIdx == activeVariantIdx && detectedVideoHeight > 0 -> detectedVideoHeight
                        variant.heightPx > 0 -> variant.heightPx
                        else -> probedHeightsByVariant[probeKey] ?: 0
                    }
                }
                val baseLabels = pool.mapIndexed { pos, (_, variant) ->
                    friendlyQualityLabel(effectiveHeights[pos], variant.label)
                }
                val countsByBase = baseLabels.groupingBy { it.lowercase() }.eachCount()
                val seenByBase = mutableMapOf<String, Int>()
                return pool.mapIndexed { pos, (origIdx, _) ->
                    val base = baseLabels[pos]
                    val key = base.lowercase()
                    val bCount = countsByBase[key] ?: 1
                    val ord = (seenByBase[key] ?: 0) + 1
                    seenByBase[key] = ord
                    UnifiedQualityOption(
                        label = base,
                        heightPx = effectiveHeights[pos],
                        isSelected = origIdx == activeVariantIdx,
                        testTag = "quality_variant_${effectiveHeights[pos]}_$origIdx",
                        variantIndex = origIdx,
                        badgeNumber = if (bCount > 1) ord else null
                    )
                }
            }
        }

        // Case 3: Single quality available
        val selectedTrack = detectedVideoTracks.firstOrNull { it.isSelected }
        val activeVar = qualityVariants.getOrNull(activeVariantIdx) ?: qualityVariants.firstOrNull()
        val activeProbeKey = activeVar?.trackIndex?.takeIf { it >= 0 } ?: activeVariantIdx
        val bestHeight = (selectedTrack?.heightPx ?: 0)
            .takeIf { it > 0 }
            ?: detectedVideoHeight.takeIf { it > 0 }
            ?: (activeVar?.heightPx ?: 0).takeIf { it > 0 }
            ?: probedHeightsByVariant[activeProbeKey]
            ?: 0
        val rawFallback = selectedTrack?.label ?: activeVar?.label ?: activeVariantLabel.orEmpty()
        return listOf(
            UnifiedQualityOption(
                label = friendlyQualityLabel(bestHeight, rawFallback),
                heightPx = bestHeight,
                isSelected = true,
                testTag = "quality_single_info"
            )
        )
    }

    fun activeQualitySummary(
        qualityOptions: List<UnifiedQualityOption>,
        detectedVideoHeight: Int,
        manualAutoSelected: Boolean
    ): String {
        val selected = qualityOptions.firstOrNull { it.isSelected }
        if (manualAutoSelected) {
            return if (detectedVideoHeight > 0) {
                "Automático · ${friendlyQualityLabel(detectedVideoHeight)}"
            } else {
                "Automático"
            }
        }
        return selected?.label
            ?: if (detectedVideoHeight > 0) friendlyQualityLabel(detectedVideoHeight) else "Automático"
    }

    fun aspectRatioFriendlyLabel(mode: AspectRatioMode): String = when (mode) {
        AspectRatioMode.FULLSCREEN -> "Llenar pantalla"
        AspectRatioMode.CONTAIN -> "Original"
        AspectRatioMode.RATIO_16_9 -> "Panorámica"
        AspectRatioMode.RATIO_4_3 -> "Clásica"
    }

    fun subtitleBackgroundFriendlyLabel(bg: SubtitleBackground): String = when (bg) {
        SubtitleBackground.OUTLINE -> "Contorno"
        SubtitleBackground.NONE -> "Sin fondo"
        SubtitleBackground.BOX -> "Recuadro oscuro"
    }
}
