package cu.mitvplus.raat.ui.screens

import android.graphics.Color as AndroidColor
import android.net.Uri
import android.util.TypedValue
import android.view.View
import androidx.annotation.OptIn
import androidx.compose.ui.graphics.toArgb
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.hls.DefaultHlsExtractorFactory
import androidx.media3.exoplayer.hls.HlsMediaSource
import cu.mitvplus.raat.data.model.BackupStreamUrl
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.source.SingleSampleMediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleExtractor
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import cu.mitvplus.raat.data.model.DetectedAudioTrack
import cu.mitvplus.raat.data.model.EpisodeItem
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.StreamQualityVariant
import cu.mitvplus.raat.data.model.SubtitleBackground
import cu.mitvplus.raat.data.model.SubtitleColor
import cu.mitvplus.raat.data.model.SubtitleSize
import cu.mitvplus.raat.data.model.SubtitleTrackInfo
import cu.mitvplus.raat.data.portal.VodMirrorEndpoint
import cu.mitvplus.raat.data.portal.VodResilientDataSourceFactory
import cu.mitvplus.raat.data.youtube.YouTubeChunkedRangeDataSourceFactory
import cu.mitvplus.raat.data.youtube.YouTubeStrategyHealth
import cu.mitvplus.raat.ui.PlayerTarget
import cu.mitvplus.raat.ui.theme.SubtitleCyan
import cu.mitvplus.raat.ui.theme.SubtitleLime
import cu.mitvplus.raat.ui.theme.SubtitleYellow
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import okhttp3.OkHttpClient

internal data class DetectedTextTrackOption(
    val trackKey: String,
    val label: String,
    val languageCode: String,
    val isClosedCaption: Boolean,
    val groupIndex: Int,
    val trackIndex: Int,
    val isSelected: Boolean
)

internal data class ExternalSubtitleCue(
    val startMs: Long,
    val endMs: Long,
    val text: String
)

internal sealed interface VodEndAction {
    data class ReconnectAt(val resumePositionMs: Long) : VodEndAction
    data class AdvanceToEpisode(val nextEpisode: EpisodeItem, val episodeKey: String) : VodEndAction
    data object SeriesCompleted : VodEndAction
    data object None : VodEndAction
}

@OptIn(UnstableApi::class)
internal object VodSubtitleSupport {

    fun isClosedCaptionMimeOrLabel(
        mime: String?,
        label: String?,
        codecs: String? = null
    ): Boolean {
        val m = mime.orEmpty().lowercase()
        val c = codecs.orEmpty().lowercase()
        val l = label.orEmpty().lowercase().trim()
        val hasCcFormat = listOf(m, c).any { f ->
            "cea-608" in f || "cea-708" in f || "cea608" in f || "cea708" in f ||
                "eia-608" in f || "scte" in f
        }
        return hasCcFormat ||
            l == "cc" || l.startsWith("cc ") || l.contains("closed caption")
    }

    fun normalizeLanguageCode(rawLang: String): String {
        val low = rawLang.trim().lowercase()
        return when {
            low.isEmpty() || low == "und" -> ""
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
                low.startsWith("de-") || low.startsWith("de_") ||
                "alemán" in low || "aleman" in low || "german" in low -> "de"
            low == "it" || low == "ita" ||
                low.startsWith("it-") || low.startsWith("it_") ||
                "italiano" in low || "italian" in low -> "it"
            low == "ja" || low == "jpn" ||
                low.startsWith("ja-") || low.startsWith("ja_") ||
                "japonés" in low || "japones" in low || "japanese" in low -> "ja"
            else -> low.substringBefore('-').substringBefore('_')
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
                low.startsWith("fr-") || low.startsWith("fr_") ||
                "francés" in low || "frances" in low || "french" in low -> "Francés"
            low == "de" || low == "deu" || low == "ger" || "german" in low || "alemán" in low -> "Alemán"
            low == "it" || low == "ita" || "italian" in low || "italiano" in low -> "Italiano"
            low == "ja" || low == "jpn" || "japanese" in low || "japonés" in low -> "Japonés"
            else -> trimmed.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        }
    }

    fun preferredTextLanguagesFor(preferenceLanguage: String): List<String> {
        val code = normalizeLanguageCode(preferenceLanguage).ifEmpty { "es" }
        return when (code) {
            "es" -> listOf("es", "spa", "es-419", "es-ES", "es-MX", "Español", "Latino")
            "en" -> listOf("en", "eng", "en-US", "en-GB", "Inglés", "English")
            "pt" -> listOf("pt", "por", "pt-BR", "Portugués", "Portuguese")
            "fr" -> listOf("fr", "fra", "fre", "Francés", "French")
            else -> listOf(preferenceLanguage.trim(), code).distinct().filter { it.isNotBlank() }
        }
    }

    fun preferredAudioLanguagesFor(preferenceLanguage: String): List<String> {
        val trimmed = preferenceLanguage.trim()
        if (trimmed.isEmpty() || trimmed.equals("Original", ignoreCase = true)) return emptyList()
        val low = trimmed.lowercase()
        if ("latino" in low || "latam" in low || "419" in low) {
            return listOf("es-419", "es-MX", "es", "spa", "Latino", "Español Latino")
        }
        return when (normalizeLanguageCode(trimmed)) {
            "es" -> listOf("es", "spa", "es-ES", "es-419", "Español", "Castellano")
            "en" -> listOf("en", "eng", "en-US", "en-GB", "Inglés", "English")
            "pt" -> listOf("pt", "por", "pt-BR", "Portugués", "Portuguese")
            "fr" -> listOf("fr", "fra", "fre", "Francés", "French")
            "de" -> listOf("de", "deu", "ger", "Alemán", "German")
            "it" -> listOf("it", "ita", "Italiano", "Italian")
            "ja" -> listOf("ja", "jpn", "Japonés", "Japanese")
            else -> listOf(trimmed).filter { it.isNotBlank() }
        }
    }

    fun resolveAudioPreferenceChoice(rawLabelOrInfo: String): String? {
        val formatted = formatAudioOptionLabel(rawLabelOrInfo).trim()
        if (formatted.isEmpty()) return null
        if (formatted.startsWith("Audio ", ignoreCase = true) &&
            formatted.removePrefix("Audio ").trim().all { it.isDigit() }
        ) {
            return null
        }
        return formatted
    }

    fun resolveEffectiveVodDurationMs(
        playerDurationMs: Long,
        metadataDurationMinutes: Int
    ): Long {
        val metaMs = if (metadataDurationMinutes > 0) metadataDurationMinutes.toLong() * 60_000L else 0L
        if (playerDurationMs > 0L && playerDurationMs != C.TIME_UNSET) {
            if (metaMs >= 120_000L && playerDurationMs < 60_000L) {
                return metaMs
            }
            if (metaMs >= 300_000L && playerDurationMs < (metaMs * 0.45).toLong()) {
                return metaMs
            }
            return playerDurationMs
        }
        return metaMs
    }

    fun didVodSeekSnapBack(
        currentPosMs: Long,
        targetSeekMs: Long
    ): Boolean {
        if (targetSeekMs <= 3_000L) return false
        if (currentPosMs < 2_500L) return true
        return targetSeekMs >= 30_000L &&
            currentPosMs < 15_000L &&
            (targetSeekMs - currentPosMs) > 20_000L
    }

    /**
     * Detects when a seek landed far off its requested timestamp (e.g., 30s-90s CBR/keyframe jump)
     * without snapping all the way back to 0:00.
     */
    fun didVodSeekDrift(
        currentPosMs: Long,
        targetSeekMs: Long
    ): Boolean {
        if (targetSeekMs <= 10_000L) return false
        if (didVodSeekSnapBack(currentPosMs, targetSeekMs)) return false
        return kotlin.math.abs(currentPosMs - targetSeekMs) > 12_000L
    }

    fun preserveVodSeekRecoveryPositionMs(
        currentPosMs: Long,
        lastSavedPosMs: Long,
        resumeSeekTargetMs: Long,
        lastCommittedSeekTargetMs: Long,
        msSinceLastUserSeek: Long
    ): Long {
        val hasRecentCommittedSeek = lastCommittedSeekTargetMs > 3_000L && msSinceLastUserSeek in 0L..45_000L
        if (hasRecentCommittedSeek &&
            (didVodSeekSnapBack(currentPosMs, lastCommittedSeekTargetMs) ||
                didVodSeekDrift(currentPosMs, lastCommittedSeekTargetMs))
        ) {
            return lastCommittedSeekTargetMs
        }
        if (currentPosMs > 2_500L) return currentPosMs
        return lastCommittedSeekTargetMs.takeIf { it > 1_000L }
            ?: lastSavedPosMs.takeIf { it > 1_000L }
            ?: resumeSeekTargetMs.coerceAtLeast(0L)
    }

    fun shouldClearCommittedVodSeek(
        isResolvingStream: Boolean,
        isBuffering: Boolean,
        isPlaying: Boolean,
        isReadyState: Boolean,
        currentPosMs: Long,
        lastCommittedSeekTargetMs: Long,
        msSinceLastUserSeek: Long
    ): Boolean {
        if (lastCommittedSeekTargetMs <= 1_000L) return true
        val nearTarget = when {
            lastCommittedSeekTargetMs <= 2_500L -> true
            lastCommittedSeekTargetMs <= 20_000L -> {
                currentPosMs >= (lastCommittedSeekTargetMs - 5_000L).coerceAtLeast(2_000L) &&
                    currentPosMs <= lastCommittedSeekTargetMs + 12_000L
            }
            else -> {
                kotlin.math.abs(currentPosMs - lastCommittedSeekTargetMs) <= 12_000L
            }
        }
        val settled = !isResolvingStream &&
            !isBuffering &&
            isPlaying &&
            isReadyState &&
            nearTarget
        return settled || msSinceLastUserSeek > 45_000L
    }

    fun resolveVodStallThresholdSeconds(
        isYouTubeVod: Boolean,
        isLongYouTubeVod: Boolean,
        inInitialVodPrep: Boolean,
        inPostSeekGrace: Boolean
    ): Int = when {
        isLongYouTubeVod && (inInitialVodPrep || inPostSeekGrace) -> 36
        isYouTubeVod && (inInitialVodPrep || inPostSeekGrace) -> 24
        isYouTubeVod -> 16
        else -> 65
    }

    fun isVodStreamTokenStale(
        isYouTubeVod: Boolean,
        blockedError: Boolean,
        streamAgeMs: Long,
        isYouTubeUrlExpiringSoon: Boolean
    ): Boolean = blockedError ||
        (isYouTubeVod && (streamAgeMs >= 8L * 60_000L || isYouTubeUrlExpiringSoon))

    fun shouldResetVodRecoveryCounters(steadyAdvanceMs: Long): Boolean =
        steadyAdvanceMs >= 120_000L

    fun isActivelyBufferingVodDownload(
        isVodTarget: Boolean,
        isYouTubeVod: Boolean,
        isBufferingState: Boolean,
        nowBufferedPosMs: Long,
        lastBufferedPosMs: Long,
        activeBufferingSeconds: Int = 0
    ): Boolean = isVodTarget &&
        !isYouTubeVod &&
        isBufferingState &&
        activeBufferingSeconds < 90 &&
        nowBufferedPosMs > lastBufferedPosMs + 256L

    fun isVodVideoDecoderActuallyFrozen(
        renderedNow: Int,
        lastRenderedFrames: Int,
        droppedNow: Int,
        lastDroppedFrames: Int,
        skippedNow: Int,
        lastSkippedFrames: Int
    ): Boolean = renderedNow >= 0 &&
        lastRenderedFrames >= 0 &&
        renderedNow == lastRenderedFrames &&
        ((droppedNow > lastDroppedFrames && lastDroppedFrames >= 0) ||
            (skippedNow > lastSkippedFrames && lastSkippedFrames >= 0))

    fun resolveVodLoadRetryCount(
        isLiveTarget: Boolean,
        isYouTubeVod: Boolean,
        @Suppress("UNUSED_PARAMETER") hasBackupMirrors: Boolean
    ): Int = when {
        isYouTubeVod -> 5
        !isLiveTarget -> 6
        else -> 5
    }

    fun shouldShowPlayerLoader(
        errorMessage: String?,
        isBuffering: Boolean,
        isResolvingStream: Boolean,
        isWaitingVodResumeSync: Boolean,
        isWaitingVodSeekSync: Boolean,
        isWaitingLiveFrameSync: Boolean,
        isInPlaceAudioSwitch: Boolean,
        isVodTarget: Boolean,
        waitingFirstVideoFrame: Boolean = false
    ): Boolean {
        if (errorMessage != null) return false
        val vodWaitingSyncNow = isVodTarget &&
            (isWaitingVodResumeSync || isWaitingVodSeekSync || waitingFirstVideoFrame)
        return (isBuffering || isResolvingStream || vodWaitingSyncNow || isWaitingLiveFrameSync) &&
            !isInPlaceAudioSwitch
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

    fun shouldForwardStreamHeaders(requestUri: Uri?, targetStreamUrl: String): Boolean {
        val reqHost = requestUri?.host?.trim()?.lowercase().orEmpty()
        if (reqHost.isEmpty()) return false
        val targetHost = runCatching { Uri.parse(targetStreamUrl).host?.trim()?.lowercase().orEmpty() }
            .getOrDefault("")
        if (targetHost.isEmpty()) return false
        if (reqHost == targetHost) return true
        val reqDomain = reqHost.split('.').takeLast(2).joinToString(".")
        val targetDomain = targetHost.split('.').takeLast(2).joinToString(".")
        return reqDomain.isNotEmpty() && reqDomain == targetDomain
    }

    fun buildVodSubtitleConfigurations(
        subtitles: List<SubtitleTrackInfo>,
        subtitleEnabled: Boolean,
        preferredLanguage: String
    ): List<Media3Item.SubtitleConfiguration> {
        if (subtitles.isEmpty()) return emptyList()
        val prefCode = normalizeLanguageCode(preferredLanguage).ifEmpty { "es" }
        val allowDefault = subtitleEnabled && !preferredLanguage.equals("Desactivado", ignoreCase = true)
        val matchingIndex = subtitles.indexOfFirst { sub ->
            normalizeLanguageCode(sub.language) == prefCode
        }.takeIf { it >= 0 } ?: 0

        return subtitles.mapIndexedNotNull { idx, sub ->
            val cleanUrl = sub.url.trim()
            if (cleanUrl.isEmpty()) return@mapIndexedNotNull null
            val isoLang = normalizeLanguageCode(sub.language).ifEmpty { "es" }
            val label = displayLanguageLabel(sub.language)
            val mime = resolveSubtitleMimeType(sub.format, cleanUrl)
            Media3Item.SubtitleConfiguration.Builder(Uri.parse(cleanUrl))
                .setId("vod_sub_$idx")
                .setMimeType(mime)
                .setLanguage(isoLang)
                .setLabel(label)
                .setSelectionFlags(if (allowDefault && idx == matchingIndex) C.SELECTION_FLAG_DEFAULT else 0)
                .build()
        }
    }

    /**
     * Returns ONLY the single active subtitle track when VOD subtitles are enabled, or emptyList()
     * when disabled, preventing [MergingMediaSource] from blocking playback start downloading
     * unused subtitle files.
     */
    fun selectActiveVodSubtitleConfigurations(
        subtitles: List<SubtitleTrackInfo>,
        subtitleEnabled: Boolean,
        preferredLanguage: String
    ): List<Media3Item.SubtitleConfiguration> {
        if (!subtitleEnabled || preferredLanguage.equals("Desactivado", ignoreCase = true)) {
            return emptyList()
        }
        val all = buildVodSubtitleConfigurations(
            subtitles = subtitles,
            subtitleEnabled = true,
            preferredLanguage = preferredLanguage
        )
        if (all.size <= 1) return all
        val preferred = all.firstOrNull { (it.selectionFlags and C.SELECTION_FLAG_DEFAULT) != 0 } ?: all.first()
        return listOf(preferred)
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
        subtitleBackground: SubtitleBackground,
        player: Player? = null,
        liveSubtitleEnabled: Boolean = false
    ) {
        val sv = subtitleView ?: return
        val shouldShow = if (isVod) {
            subtitleEnabled && !subtitleLanguage.equals("Desactivado", ignoreCase = true)
        } else {
            liveSubtitleEnabled
        }
        val desiredVisibility = if (shouldShow) View.VISIBLE else View.GONE
        val changedVisibility = sv.visibility != desiredVisibility
        if (changedVisibility) {
            sv.visibility = desiredVisibility
        }
        if (shouldShow) {
            sv.setApplyEmbeddedStyles(false)
            sv.setApplyEmbeddedFontSizes(false)
            sv.setBottomPaddingFraction(0.08f)
            sv.setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, subtitleSize.fontSizeSp)
            sv.setStyle(buildCaptionStyle(subtitleColor, subtitleBackground))
            if (changedVisibility) {
                player?.currentCues?.cues?.let { cues ->
                    sv.setCues(cues)
                }
                sv.requestLayout()
                sv.invalidate()
            }
        } else if (changedVisibility) {
            sv.setCues(emptyList())
        }
    }

    fun extractLiveTextTrackOptions(tracks: Tracks): List<DetectedTextTrackOption> {
        data class RawTextEntry(
            val trackKey: String,
            val baseLabel: String,
            val languageCode: String,
            val isClosedCaption: Boolean,
            val groupIndex: Int,
            val trackIndex: Int,
            val isSelected: Boolean
        )

        val rawEntries = mutableListOf<RawTextEntry>()
        tracks.groups.forEachIndexed { gIdx, group ->
            if (group.type != C.TRACK_TYPE_TEXT) return@forEachIndexed
            for (tIdx in 0 until group.length) {
                val support = group.getTrackSupport(tIdx)
                if (support == C.FORMAT_UNSUPPORTED_TYPE || support == C.FORMAT_UNSUPPORTED_SUBTYPE) continue
                val fmt = group.getTrackFormat(tIdx)
                val isCc = isClosedCaptionMimeOrLabel(fmt.sampleMimeType, fmt.label, fmt.codecs) ||
                    fmt.accessibilityChannel != Format.NO_VALUE
                val rawLang = fmt.language?.takeIf { it.isNotBlank() && !it.equals("und", ignoreCase = true) }.orEmpty()
                val rawLabel = fmt.label?.takeIf { it.isNotBlank() && !it.equals("und", ignoreCase = true) }.orEmpty()
                val langCode = normalizeLanguageCode(rawLang).ifEmpty { normalizeLanguageCode(rawLabel) }

                val baseLabel = if (isCc) {
                    when {
                        langCode.isNotEmpty() -> "CC · ${displayLanguageLabel(langCode)}"
                        rawLabel.isNotEmpty() &&
                            !rawLabel.equals("cc", ignoreCase = true) &&
                            !rawLabel.equals("closed captions", ignoreCase = true) &&
                            !rawLabel.equals("closed caption", ignoreCase = true) -> {
                            val cleanRaw = rawLabel.trim()
                            if (cleanRaw.startsWith("CC", ignoreCase = true)) cleanRaw else "CC · $cleanRaw"
                        }
                        fmt.accessibilityChannel != Format.NO_VALUE && fmt.accessibilityChannel > 0 -> {
                            "CC ${fmt.accessibilityChannel}"
                        }
                        else -> "CC"
                    }
                } else {
                    when {
                        langCode.isNotEmpty() -> displayLanguageLabel(langCode)
                        rawLabel.isNotEmpty() -> displayLanguageLabel(rawLabel)
                        else -> "Subtítulo ${rawEntries.size + 1}"
                    }
                }

                val stableKey = fmt.id?.trim()?.takeIf { it.isNotEmpty() }?.let { "id:$it" }
                    ?: if (isCc) {
                        val ch = fmt.accessibilityChannel.takeIf { it != Format.NO_VALUE } ?: tIdx
                        "cc:${ch}:${langCode}:${rawLabel.trim().lowercase()}:$gIdx:$tIdx"
                    } else {
                        "sub:${langCode}:${rawLabel.trim().lowercase()}:$gIdx:$tIdx"
                    }

                rawEntries += RawTextEntry(
                    trackKey = stableKey,
                    baseLabel = baseLabel,
                    languageCode = langCode,
                    isClosedCaption = isCc,
                    groupIndex = gIdx,
                    trackIndex = tIdx,
                    isSelected = group.isTrackSelected(tIdx)
                )
            }
        }

        val labelCounts = rawEntries.groupingBy { it.baseLabel }.eachCount()
        val seenCounts = mutableMapOf<String, Int>()
        return rawEntries.map { entry ->
            val totalForLabel = labelCounts[entry.baseLabel] ?: 1
            val finalLabel = if (totalForLabel > 1) {
                val ord = (seenCounts[entry.baseLabel] ?: 0) + 1
                seenCounts[entry.baseLabel] = ord
                if (entry.baseLabel == "CC") "CC $ord" else "${entry.baseLabel} ($ord)"
            } else {
                entry.baseLabel
            }
            DetectedTextTrackOption(
                trackKey = entry.trackKey,
                label = finalLabel,
                languageCode = entry.languageCode,
                isClosedCaption = entry.isClosedCaption,
                groupIndex = entry.groupIndex,
                trackIndex = entry.trackIndex,
                isSelected = entry.isSelected
            )
        }
    }

    fun applyTrackSelection(
        player: Player,
        target: PlayerTarget,
        subtitleEnabled: Boolean,
        subtitleLanguage: String,
        liveChannelSubtitleEnabled: Boolean = false,
        liveChannelPreferredTrackId: String? = null,
        liveChannelPreferredLanguage: String = ""
    ) {
        // Live TV defaults to OFF and ignores global VOD subtitle defaults; only per-channel opt-in enables CC/subtitles
        if (target !is PlayerTarget.Vod) {
            if (!liveChannelSubtitleEnabled) {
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

            val currentTracks = player.currentTracks
            val liveOptions = extractLiveTextTrackOptions(currentTracks)
            val prefCode = normalizeLanguageCode(liveChannelPreferredLanguage)
            val bestLive = liveOptions.firstOrNull {
                !liveChannelPreferredTrackId.isNullOrBlank() && it.trackKey == liveChannelPreferredTrackId
            } ?: liveOptions.firstOrNull {
                prefCode.isNotEmpty() && it.languageCode == prefCode
            } ?: liveOptions.firstOrNull {
                liveChannelPreferredLanguage.isNotBlank() && it.label.equals(liveChannelPreferredLanguage, ignoreCase = true)
            } ?: liveOptions.firstOrNull { it.isSelected } ?: liveOptions.firstOrNull()

            val builder = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setIgnoredTextSelectionFlags(0)
                .setSelectUndeterminedTextLanguage(true)
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            if (liveChannelPreferredLanguage.isNotBlank()) {
                builder.setPreferredTextLanguages(*preferredTextLanguagesFor(liveChannelPreferredLanguage).toTypedArray())
            }
            if (bestLive != null && bestLive.groupIndex in currentTracks.groups.indices) {
                builder.addOverride(
                    TrackSelectionOverride(
                        currentTracks.groups[bestLive.groupIndex].mediaTrackGroup,
                        bestLive.trackIndex
                    )
                )
            }
            val liveOnParams = builder.build()
            if (liveOnParams != player.trackSelectionParameters) {
                player.trackSelectionParameters = liveOnParams
            }
            return
        }

        val wantsSubtitles = subtitleEnabled && !subtitleLanguage.equals("Desactivado", ignoreCase = true)
        if (!wantsSubtitles) {
            // Keep TextRenderer enabled if already active; SubtitleView visibility=GONE hides cues instantly
            // without forcing ExoPlayer to reset/resync audio and video renderers.
            if (!player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)) {
                return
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
                if (isClosedCaptionMimeOrLabel(fmt.sampleMimeType, fmt.label, fmt.codecs)) continue
                val support = group.getTrackSupport(tIdx)
                if (support == C.FORMAT_UNSUPPORTED_TYPE || support == C.FORMAT_UNSUPPORTED_SUBTYPE) continue

                val langCode = fmt.language?.takeIf { it.isNotBlank() && !it.equals("und", true) }
                    ?.let(::normalizeLanguageCode)?.takeIf { it.isNotEmpty() }
                val labelCode = fmt.label?.takeIf { it.isNotBlank() }
                    ?.let(::normalizeLanguageCode)?.takeIf { it.isNotEmpty() }
                val matchesLang = preferredCode.isNotEmpty() &&
                    (langCode == preferredCode || labelCode == preferredCode)

                var score = 0
                if (matchesLang) score += 100
                if (support == C.FORMAT_HANDLED) score += 20
                if (langCode != null || labelCode != null) score += 5
                if (group.isTrackSelected(tIdx)) score += 2
                candidates += Candidate(group, tIdx, score)
            }
        }

        val bestCandidate = candidates.maxByOrNull { it.score }
        if (bestCandidate != null &&
            bestCandidate.group.isTrackSelected(bestCandidate.trackIndex) &&
            !player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
        ) {
            return
        }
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

    /**
     * Merges ONLY real available subtitle languages for a specific VOD.
     * Returns emptyList() when the VOD has no subtitles available (no fake "Español"/"Inglés").
     */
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
                if (isClosedCaptionMimeOrLabel(fmt.sampleMimeType, fmt.label, fmt.codecs)) continue
                val support = group.getTrackSupport(tIdx)
                if (support == C.FORMAT_UNSUPPORTED_TYPE || support == C.FORMAT_UNSUPPORTED_SUBTYPE) continue
                val raw = fmt.label?.takeIf { it.isNotBlank() }
                    ?: fmt.language?.takeIf { it.isNotBlank() && !it.equals("und", true) }
                    ?: "Subtítulo ${detected.size + 1}"
                detected += displayLanguageLabel(raw)
            }
        }
        val baseWithoutOff = itemLanguages
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.equals("Desactivado", ignoreCase = true) }
        val merged = (detected + baseWithoutOff).distinct()
        return if (merged.isEmpty()) emptyList() else merged + "Desactivado"
    }

    fun formatAudioOptionLabel(raw: String): String {
        val clean = raw.trim()
        if (clean.isEmpty()) return ""
        val low = clean.lowercase()
        return when {
            "latino" in low || "latam" in low || "419" in low -> "Español Latino"
            low == "es" || low == "spa" || low == "esp" || "español" in low || "espanol" in low || "spanish" in low -> "Español"
            low == "en" || low == "eng" || "english" in low || "inglés" in low || "ingles" in low -> "Inglés"
            "subtitul" in low -> "Subtitulado"
            else -> clean.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        }
    }

    fun mergeAudioLanguageOptions(
        itemAudioTracks: List<String>,
        qualityVariants: List<StreamQualityVariant>,
        detectedAudioTracks: List<DetectedAudioTrack>
    ): List<String> {
        val out = linkedSetOf<String>()
        detectedAudioTracks.forEach { tr ->
            val label = formatAudioOptionLabel(tr.label)
            if (label.isNotEmpty()) out += label
        }
        qualityVariants.forEach { v ->
            val label = formatAudioOptionLabel(v.audioInfo)
            if (label.isNotEmpty()) out += label
        }
        if (out.isEmpty()) {
            itemAudioTracks.forEach { raw ->
                val clean = raw.trim()
                if (clean.isNotEmpty()) out += clean
            }
        }
        return out.toList()
    }

    internal fun normalizeSubtitlePayload(rawBytes: ByteArray, expectedMimeType: String?): ByteArray {
        val rawStr = rawBytes.toString(StandardCharsets.UTF_8)
            .removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace('\r', '\n')
        val trimmedStart = rawStr.trimStart()
        val lowStart = trimmedStart.take(64).lowercase()
        val isHtmlError = lowStart.startsWith("<!doctype") || lowStart.startsWith("<html")
        if (trimmedStart.isBlank() || isHtmlError) {
            return if (expectedMimeType == MimeTypes.TEXT_VTT) {
                "WEBVTT\n\n".toByteArray(StandardCharsets.UTF_8)
            } else {
                ByteArray(0)
            }
        }
        if (expectedMimeType == MimeTypes.TEXT_VTT) {
            if (trimmedStart.startsWith("WEBVTT", ignoreCase = true)) {
                return rawStr.toByteArray(StandardCharsets.UTF_8)
            }
            if ("-->" in trimmedStart) {
                return convertSrtBodyToWebVtt(trimmedStart).toByteArray(StandardCharsets.UTF_8)
            }
            return "WEBVTT\n\n".toByteArray(StandardCharsets.UTF_8)
        }
        if (expectedMimeType == MimeTypes.APPLICATION_SUBRIP &&
            trimmedStart.startsWith("WEBVTT", ignoreCase = true)
        ) {
            return convertWebVttToSrt(trimmedStart).toByteArray(StandardCharsets.UTF_8)
        }
        return rawStr.toByteArray(StandardCharsets.UTF_8)
    }

    private fun convertSrtBodyToWebVtt(srtText: String): String {
        val lines = srtText.lines()
        val out = StringBuilder("WEBVTT\n\n")
        val timeRegex = Regex("""(\d{1,2}:\d{2}:\d{2}),(\d{3})""")
        for (line in lines) {
            out.append(
                if ("-->" in line) timeRegex.replace(line, "$1.$2") else line
            ).append('\n')
        }
        return out.toString()
    }

    private fun convertWebVttToSrt(vttText: String): String {
        val blocks = vttText.split(Regex("""\n{2,}"""))
        val out = StringBuilder()
        var index = 1
        val fullTimeRegex = Regex("""(\d{2}:\d{2}:\d{2})\.(\d{3})""")
        val shortTimeRegex = Regex("""(?<!\d:)(\d{2}:\d{2})\.(\d{3})""")
        for (block in blocks) {
            val lines = block.lines().map { it.trimEnd() }.filter { it.isNotBlank() }
            if (lines.isEmpty()) continue
            val first = lines.first().trim()
            if (first.startsWith("WEBVTT", ignoreCase = true) ||
                first.startsWith("NOTE", ignoreCase = true) ||
                first.startsWith("STYLE", ignoreCase = true) ||
                first.startsWith("REGION", ignoreCase = true)
            ) {
                continue
            }
            val cueTimeIdx = lines.indexOfFirst { "-->" in it }
            if (cueTimeIdx < 0) continue
            out.append(index++).append('\n')
            val rawTiming = lines[cueTimeIdx]
                .substringBefore(" align:")
                .substringBefore(" position:")
                .substringBefore(" line:")
                .substringBefore(" size:")
                .trim()
            val fixedTiming = shortTimeRegex.replace(
                fullTimeRegex.replace(rawTiming, "$1,$2"),
                "00:$1,$2"
            )
            out.append(fixedTiming).append('\n')
            for (i in (cueTimeIdx + 1) until lines.size) {
                out.append(lines[i]).append('\n')
            }
            out.append('\n')
        }
        return out.toString()
    }

    fun buildVodMediaSource(
        baseMediaItem: Media3Item,
        targetUrl: String,
        targetHeaders: Map<String, String>,
        userAgent: String,
        isHls: Boolean,
        tsFlags: Int,
        httpClient: OkHttpClient,
        dataSourceFactory: DataSource.Factory,
        loadErrorHandlingPolicy: LoadErrorHandlingPolicy,
        subConfigs: List<Media3Item.SubtitleConfiguration>,
        audioStreamUrl: String? = null,
        audioHeaders: Map<String, String> = emptyMap()
    ): MediaSource {
        val subtitleParserFactory = DefaultSubtitleParserFactory()
        val mainSource: MediaSource = if (isHls) {
            HlsMediaSource.Factory(dataSourceFactory)
                .setExtractorFactory(DefaultHlsExtractorFactory(tsFlags, false))
                .setSubtitleParserFactory(subtitleParserFactory)
                .experimentalParseSubtitlesDuringExtraction(true)
                .setAllowChunklessPreparation(true)
                .setLoadErrorHandlingPolicy(loadErrorHandlingPolicy)
                .createMediaSource(baseMediaItem)
        } else {
            val extractorsFactory = DefaultExtractorsFactory()
                .setTsExtractorFlags(tsFlags)
                .setTsExtractorTimestampSearchBytes(2_000 * 1024)
                .setConstantBitrateSeekingEnabled(true)
                .setConstantBitrateSeekingAlwaysEnabled(false)
                .setTextTrackTranscodingEnabled(true)
                .setSubtitleParserFactory(subtitleParserFactory)
            DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory)
                .setLoadErrorHandlingPolicy(loadErrorHandlingPolicy)
                .createMediaSource(baseMediaItem)
        }

        val audioSource: MediaSource? = if (!isHls && !audioStreamUrl.isNullOrBlank()) {
            val mergedAudioHeaders = if (audioHeaders.isNotEmpty()) audioHeaders else targetHeaders
            val audioUa = mergedAudioHeaders.entries
                .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }
                ?.value ?: userAgent
            val rawAudioHttpFactory = OkHttpDataSource.Factory(httpClient).apply {
                setUserAgent(audioUa)
                if (mergedAudioHeaders.isNotEmpty()) {
                    setDefaultRequestProperties(mergedAudioHeaders)
                }
            }
            val audioHttpFactory: DataSource.Factory = if (YouTubeStrategyHealth.isYouTubeProgressiveCdnUrl(audioStreamUrl)) {
                YouTubeChunkedRangeDataSourceFactory(rawAudioHttpFactory)
            } else {
                VodResilientDataSourceFactory(
                    mirrors = listOf(VodMirrorEndpoint(url = audioStreamUrl, headers = mergedAudioHeaders)),
                    endpointFactoryProvider = { rawAudioHttpFactory }
                )
            }
            val audioExtractorsFactory = DefaultExtractorsFactory()
                .setConstantBitrateSeekingEnabled(true)
                .setConstantBitrateSeekingAlwaysEnabled(false)
            DefaultMediaSourceFactory(audioHttpFactory, audioExtractorsFactory)
                .setLoadErrorHandlingPolicy(loadErrorHandlingPolicy)
                .createMediaSource(Media3Item.fromUri(audioStreamUrl))
        } else {
            null
        }

        if (subConfigs.isEmpty() && audioSource == null) return mainSource

        val subSources = subConfigs.map { subCfg ->
            val subMime = subCfg.mimeType ?: MimeTypes.APPLICATION_SUBRIP
            val subFormat = Format.Builder()
                .setSampleMimeType(subMime)
                .setLanguage(subCfg.language)
                .setSelectionFlags(subCfg.selectionFlags)
                .setRoleFlags(subCfg.roleFlags)
                .setLabel(subCfg.label)
                .setId(subCfg.id)
                .build()
            val subDataFactory = ResilientSubtitleDataSourceFactory(
                httpClient = httpClient,
                userAgent = userAgent,
                targetStreamUrl = targetUrl,
                streamHeaders = targetHeaders,
                expectedMimeType = subMime
            )
            if (subtitleParserFactory.supportsFormat(subFormat)) {
                val subExtractorsFactory = ExtractorsFactory {
                    arrayOf(SubtitleExtractor(subtitleParserFactory.create(subFormat), subFormat))
                }
                ProgressiveMediaSource.Factory(subDataFactory, subExtractorsFactory)
                    .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(1))
                    .createMediaSource(Media3Item.fromUri(subCfg.uri))
            } else {
                SingleSampleMediaSource.Factory(subDataFactory)
                    .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(1))
                    .setTreatLoadErrorsAsEndOfStream(true)
                    .createMediaSource(subCfg, C.TIME_UNSET)
            }
        }
        val extraSources = buildList {
            if (audioSource != null) add(audioSource)
            addAll(subSources)
        }
        return MergingMediaSource(mainSource, *extraSources.toTypedArray())
    }

    private class ResilientSubtitleDataSourceFactory(
        private val httpClient: OkHttpClient,
        private val userAgent: String,
        private val targetStreamUrl: String,
        private val streamHeaders: Map<String, String>,
        private val expectedMimeType: String?
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource {
            return ResilientSubtitleDataSource(
                httpClient = httpClient,
                userAgent = userAgent,
                targetStreamUrl = targetStreamUrl,
                streamHeaders = streamHeaders,
                expectedMimeType = expectedMimeType
            )
        }
    }

    private class ResilientSubtitleDataSource(
        httpClient: OkHttpClient,
        userAgent: String,
        private val targetStreamUrl: String,
        private val streamHeaders: Map<String, String>,
        private val expectedMimeType: String?
    ) : BaseDataSource(/* isNetwork = */ true) {

        private val plainFactory = OkHttpDataSource.Factory(httpClient).apply {
            setUserAgent(userAgent)
        }
        private val headeredFactory = OkHttpDataSource.Factory(httpClient).apply {
            setUserAgent(userAgent)
            if (streamHeaders.isNotEmpty()) {
                setDefaultRequestProperties(streamHeaders)
            }
        }

        private var activeUri: Uri? = null
        private var payload: ByteArray = ByteArray(0)
        private var readPos: Int = 0
        private var opened: Boolean = false

        override fun open(dataSpec: DataSpec): Long {
            transferInitializing(dataSpec)
            activeUri = dataSpec.uri
            val cacheKey = "${dataSpec.uri}|${expectedMimeType.orEmpty()}"
            val cached = normalizedSubtitleCache[cacheKey]
            val normalized = if (cached != null) {
                cached
            } else {
                val useStreamHeaders = shouldForwardStreamHeaders(dataSpec.uri, targetStreamUrl) &&
                    streamHeaders.isNotEmpty()
                val upstream = if (useStreamHeaders) {
                    headeredFactory.createDataSource()
                } else {
                    plainFactory.createDataSource()
                }
                val rawBytes = runCatching {
                    try {
                        upstream.open(dataSpec.withUri(dataSpec.uri))
                        val buffer = ByteArray(8192)
                        val out = ByteArrayOutputStream()
                        var total = 0
                        val maxBytes = 4 * 1024 * 1024
                        while (total < maxBytes) {
                            val read = upstream.read(buffer, 0, buffer.size)
                            if (read == C.RESULT_END_OF_INPUT || read <= 0) break
                            out.write(buffer, 0, read)
                            total += read
                        }
                        out.toByteArray()
                    } finally {
                        runCatching { upstream.close() }
                    }
                }.getOrDefault(ByteArray(0))

                normalizeSubtitlePayload(rawBytes, expectedMimeType).also { parsed ->
                    if (parsed.isNotEmpty()) {
                        if (normalizedSubtitleCache.size >= 24) {
                            normalizedSubtitleCache.clear()
                        }
                        normalizedSubtitleCache[cacheKey] = parsed
                    }
                }
            }
            val startOffset = dataSpec.position.coerceAtLeast(0L).toInt().coerceAtMost(normalized.size)
            payload = if (startOffset > 0) normalized.copyOfRange(startOffset, normalized.size) else normalized
            readPos = 0
            opened = true
            transferStarted(dataSpec)
            return payload.size.toLong()
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            val remaining = payload.size - readPos
            if (remaining <= 0) return C.RESULT_END_OF_INPUT
            val toCopy = minOf(length, remaining)
            System.arraycopy(payload, readPos, buffer, offset, toCopy)
            readPos += toCopy
            bytesTransferred(toCopy)
            return toCopy
        }

        override fun getUri(): Uri? = activeUri

        override fun close() {
            activeUri = null
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }

    private val normalizedSubtitleCache = ConcurrentHashMap<String, ByteArray>()

    private fun parseCueTimestampMs(raw: String): Long? {
        val clean = raw.trim().replace(',', '.')
        val parts = clean.split(':')
        if (parts.size !in 2..3) return null
        val h: Long
        val m: Long
        val secPart: String
        if (parts.size == 3) {
            h = parts[0].toLongOrNull() ?: return null
            m = parts[1].toLongOrNull() ?: return null
            secPart = parts[2]
        } else {
            h = 0L
            m = parts[0].toLongOrNull() ?: return null
            secPart = parts[1]
        }
        val secSplit = secPart.split('.')
        val s = secSplit[0].toLongOrNull() ?: return null
        val msStr = secSplit.getOrNull(1)?.padEnd(3, '0')?.take(3) ?: "0"
        val ms = msStr.toLongOrNull() ?: 0L
        return ((h * 3600L) + (m * 60L) + s) * 1000L + ms
    }

    internal fun parseExternalSubtitleCues(rawBytes: ByteArray): List<ExternalSubtitleCue> {
        if (rawBytes.isEmpty()) return emptyList()
        val text = rawBytes.toString(StandardCharsets.UTF_8)
            .removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace('\r', '\n')
        val lowStart = text.trimStart().take(64).lowercase()
        if (lowStart.startsWith("<!doctype") || lowStart.startsWith("<html")) return emptyList()

        val tagStripRegex = Regex("""<[^>]+>""")
        val assOverrideRegex = Regex("""\{\\[^}]+\}""")
        val out = ArrayList<ExternalSubtitleCue>(256)
        val blocks = text.split(Regex("""\n{2,}"""))
        for (block in blocks) {
            val lines = block.lines().map { it.trimEnd() }.filter { it.isNotBlank() }
            if (lines.isEmpty()) continue
            val first = lines.first().trim()
            if (first.startsWith("WEBVTT", ignoreCase = true) ||
                first.startsWith("NOTE", ignoreCase = true) ||
                first.startsWith("STYLE", ignoreCase = true) ||
                first.startsWith("REGION", ignoreCase = true)
            ) {
                continue
            }
            val arrowIdx = lines.indexOfFirst { "-->" in it }
            if (arrowIdx < 0) continue
            val timingLine = lines[arrowIdx]
            val startRaw = timingLine.substringBefore("-->").trim()
            val endRaw = timingLine.substringAfter("-->").trim().substringBefore(' ').trim()
            val startMs = parseCueTimestampMs(startRaw) ?: continue
            val endMs = parseCueTimestampMs(endRaw) ?: (startMs + 2_000L)
            if (endMs <= startMs) continue
            val body = lines.drop(arrowIdx + 1)
                .joinToString("\n") { line ->
                    assOverrideRegex.replace(tagStripRegex.replace(line, ""), "").trim()
                }
                .trim()
            if (body.isNotEmpty()) {
                out += ExternalSubtitleCue(startMs = startMs, endMs = endMs, text = body)
            }
        }
        return out.sortedBy { it.startMs }
    }

    internal fun findCueTextAtPosition(cues: List<ExternalSubtitleCue>, positionMs: Long): String {
        if (cues.isEmpty() || positionMs < 0L) return ""
        var lo = 0
        var hi = cues.lastIndex
        var candidate = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (cues[mid].startMs <= positionMs) {
                candidate = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        if (candidate < 0) return ""
        val matches = mutableListOf<String>()
        var idx = candidate
        while (idx >= 0 && positionMs - cues[idx].startMs <= 20_000L) {
            val cue = cues[idx]
            if (positionMs in cue.startMs..cue.endMs) {
                matches.add(0, cue.text)
            }
            idx--
        }
        return matches.joinToString("\n")
    }

    internal fun fetchExternalSubtitleCues(
        httpClient: OkHttpClient,
        userAgent: String,
        subTrack: SubtitleTrackInfo,
        targetStreamUrl: String,
        streamHeaders: Map<String, String>
    ): List<ExternalSubtitleCue> {
        val cleanUrl = subTrack.url.trim()
        if (cleanUrl.isEmpty()) return emptyList()
        val mime = resolveSubtitleMimeType(subTrack.format, cleanUrl)
        val cacheKey = "$cleanUrl|$mime"
        val cached = normalizedSubtitleCache[cacheKey]
        if (cached != null) {
            return parseExternalSubtitleCues(cached)
        }
        val reqBuilder = okhttp3.Request.Builder()
            .url(cleanUrl)
            .get()
            .header("User-Agent", userAgent)
        if (shouldForwardStreamHeaders(Uri.parse(cleanUrl), targetStreamUrl) && streamHeaders.isNotEmpty()) {
            streamHeaders.forEach { (k, v) ->
                if (!k.equals("User-Agent", ignoreCase = true) && v.isNotBlank()) {
                    reqBuilder.header(k, v)
                }
            }
        }
        val rawBytes = runCatching {
            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) ByteArray(0)
                else resp.body?.bytes() ?: ByteArray(0)
            }
        }.getOrDefault(ByteArray(0))
        val normalized = normalizeSubtitlePayload(rawBytes, mime)
        if (normalized.isNotEmpty()) {
            if (normalizedSubtitleCache.size >= 24) {
                normalizedSubtitleCache.clear()
            }
            normalizedSubtitleCache[cacheKey] = normalized
        }
        return parseExternalSubtitleCues(normalized)
    }

    fun buildEpisodeKey(mediaId: String, episode: EpisodeItem?): String {
        val epPart = episode?.id?.takeIf { it.isNotBlank() }
            ?: episode?.let { "s${it.seasonNumber}_e${it.episodeNumber}" }
            ?: "movie"
        return "$mediaId|$epPart"
    }

    fun findNextDistinctEpisode(
        item: MediaItem,
        currentEpisode: EpisodeItem?
    ): EpisodeItem? {
        val allEps = item.seasons.flatMap { it.episodes }
        if (allEps.isEmpty()) return null
        val curIdx = when {
            currentEpisode == null -> -1
            currentEpisode.id.isNotBlank() -> {
                val byId = allEps.indexOfFirst { it.id == currentEpisode.id }
                if (byId >= 0) byId
                else allEps.indexOfFirst {
                    it.seasonNumber == currentEpisode.seasonNumber &&
                        it.episodeNumber == currentEpisode.episodeNumber
                }
            }
            else -> allEps.indexOfFirst {
                it.seasonNumber == currentEpisode.seasonNumber &&
                    it.episodeNumber == currentEpisode.episodeNumber
            }
        }
        if (curIdx < 0) return null
        val cur = allEps[curIdx]
        for (idx in (curIdx + 1) until allEps.size) {
            val candidate = allEps[idx]
            val bothHaveId = cur.id.isNotBlank() && candidate.id.isNotBlank()
            if (bothHaveId) {
                if (candidate.id != cur.id) return candidate
            } else {
                val sameNumbering = cur.seasonNumber > 0 && cur.episodeNumber > 0 &&
                    candidate.seasonNumber == cur.seasonNumber &&
                    candidate.episodeNumber == cur.episodeNumber
                if (!sameNumbering) return candidate
            }
        }
        return null
    }

    fun isPrematureVodEnd(
        item: MediaItem,
        currentEpisode: EpisodeItem?,
        currentPosMs: Long,
        realDurationMs: Long
    ): Boolean {
        val metaDurationMs = if (currentEpisode != null) {
            currentEpisode.durationMinutes.takeIf { it > 0 }?.let { it * 60_000L } ?: 0L
        } else {
            item.durationMinutes.takeIf { it > 0 }?.let { it * 60_000L } ?: 0L
        }
        val effectiveDurationMs = when {
            realDurationMs > 60_000L -> realDurationMs
            metaDurationMs > 60_000L -> metaDurationMs
            else -> realDurationMs
        }
        val isBeforeKnownEnd = when {
            effectiveDurationMs > 30_000L -> currentPosMs < (effectiveDurationMs - 25_000L)
            else -> currentPosMs < 60_000L
        }
        return currentPosMs > 0L && isBeforeKnownEnd
    }

    fun decideVodEndAction(
        item: MediaItem,
        currentEpisode: EpisodeItem?,
        currentPosMs: Long,
        realDurationMs: Long,
        alreadyReconnectedForEpisode: Boolean,
        lastAutoAdvanceKey: String?,
        lastAutoAdvanceAtMs: Long,
        nowMs: Long,
        episodeLoadedElapsedMs: Long = Long.MAX_VALUE
    ): VodEndAction {
        val epKey = buildEpisodeKey(item.id, currentEpisode)
        val metaDurationMs = if (currentEpisode != null) {
            currentEpisode.durationMinutes.takeIf { it > 0 }?.let { it * 60_000L } ?: 0L
        } else {
            item.durationMinutes.takeIf { it > 0 }?.let { it * 60_000L } ?: 0L
        }
        val effectiveDurationMs = when {
            realDurationMs > 60_000L -> realDurationMs
            metaDurationMs > 60_000L -> metaDurationMs
            else -> realDurationMs
        }
        if (isPrematureVodEnd(item, currentEpisode, currentPosMs, realDurationMs)) {
            return if (!alreadyReconnectedForEpisode) {
                VodEndAction.ReconnectAt(currentPosMs)
            } else {
                VodEndAction.None
            }
        }
        val allEps = item.seasons.flatMap { it.episodes }
        if (allEps.isEmpty()) {
            return VodEndAction.None
        }
        val atRealEnd = effectiveDurationMs > 60_000L && currentPosMs >= (effectiveDurationMs - 25_000L)
        if (!atRealEnd && (currentPosMs <= 3_000L || (episodeLoadedElapsedMs in 0L until 60_000L && currentPosMs < 120_000L))) {
            return VodEndAction.None
        }
        val elapsedSinceAdvance = nowMs - lastAutoAdvanceAtMs
        if (lastAutoAdvanceAtMs > 0L && elapsedSinceAdvance in 0L until 45_000L) {
            return VodEndAction.None
        }
        if (lastAutoAdvanceKey == epKey && elapsedSinceAdvance in 0L until 90_000L) {
            return VodEndAction.None
        }
        val nextEp = findNextDistinctEpisode(item, currentEpisode)
        return if (nextEp != null) {
            VodEndAction.AdvanceToEpisode(nextEpisode = nextEp, episodeKey = epKey)
        } else {
            VodEndAction.SeriesCompleted
        }
    }

    fun pickNextUntriedLiveVariantIndex(
        variants: List<StreamQualityVariant>,
        triedIndices: Set<Int>,
        currentIdx: Int?
    ): Int? {
        if (variants.size <= 1) return null
        fun codecRank(codec: String): Int {
            val norm = codec.lowercase().replace(Regex("[^a-z0-9]"), "")
            return when {
                "h264" in norm || "avc" in norm -> 0
                norm.isEmpty() -> 1
                "h265" in norm || "hevc" in norm -> 2
                else -> 1
            }
        }
        fun heightRank(h: Int): Int = when {
            h in 680..760 -> 0
            h in 900..1120 -> 1
            h in 440..679 -> 2
            h <= 0 -> 3
            else -> 4
        }
        return variants.withIndex()
            .filter { (idx, v) ->
                idx != currentIdx && idx !in triedIndices && v.streamUrl.isNotBlank()
            }
            .minByOrNull { (_, v) -> codecRank(v.codec) * 10 + heightRank(v.heightPx) }
            ?.index
    }

    fun rewriteLiveBackupsForVariant(
        primaryUrl: String,
        variantUrl: String,
        variantHeaders: Map<String, String>,
        originalBackups: List<BackupStreamUrl>
    ): List<BackupStreamUrl> {
        if (originalBackups.isEmpty()) return emptyList()
        val oldPlayCode = primaryUrl.substringAfterLast("/live/", "").substringBefore(".m3u8")
        val newPlayCode = variantUrl.substringAfterLast("/live/", "").substringBefore(".m3u8")
        if (oldPlayCode.isEmpty() || newPlayCode.isEmpty()) return emptyList()
        val oldSuffix = "/live/$oldPlayCode.m3u8"
        val newSuffix = "/live/$newPlayCode.m3u8"
        val licenseOverride = variantHeaders.entries
            .firstOrNull { it.key.equals("Content-License", ignoreCase = true) }
            ?.value
        return buildList {
            val seen = hashSetOf(variantUrl.trim())
            originalBackups.forEach { backup ->
                if (oldSuffix in backup.url) {
                    val rewrittenUrl = backup.url.replace(oldSuffix, newSuffix).trim()
                    if (seen.add(rewrittenUrl)) {
                        val mergedHeaders = if (!licenseOverride.isNullOrBlank()) {
                            LinkedHashMap(backup.headers).apply {
                                put("Content-License", licenseOverride)
                            }
                        } else {
                            backup.headers
                        }
                        add(BackupStreamUrl(url = rewrittenUrl, headers = mergedHeaders))
                    }
                }
            }
        }
    }

    fun isNotFoundHttpPlaybackError(error: PlaybackException): Boolean {
        var cur: Throwable? = error.cause
        var depth = 0
        while (cur != null && depth < 8) {
            if (cur is HttpDataSource.InvalidResponseCodeException &&
                (cur.responseCode == 404 || cur.responseCode == 410)
            ) {
                return true
            }
            cur = cur.cause
            depth++
        }
        return false
    }

    fun isAuthExpiredHttpPlaybackError(error: PlaybackException): Boolean {
        var cur: Throwable? = error.cause
        var depth = 0
        while (cur != null && depth < 8) {
            if (cur is HttpDataSource.InvalidResponseCodeException &&
                (cur.responseCode == 401 || cur.responseCode == 410)
            ) {
                return true
            }
            cur = cur.cause
            depth++
        }
        return false
    }
}
