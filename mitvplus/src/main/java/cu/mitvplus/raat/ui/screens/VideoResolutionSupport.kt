package cu.mitvplus.raat.ui.screens

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import cu.mitvplus.raat.data.M3uAndCatalogParser
import cu.mitvplus.raat.data.model.DetectedVideoTrack
import cu.mitvplus.raat.data.model.StreamQualityVariant
import kotlin.math.abs

/**
 * Pure, deterministic helpers for extracting, deduplicating, and normalizing
 * Media3 video track selections across adaptive HLS/DASH and explicit portal variants.
 *
 * Prevents:
 * - Multiple resolution pills highlighting simultaneously when ExoPlayer ABR selects a set of tracks.
 * - Phantom resolution headers (e.g. "1080p" at the top when only <=720p variants exist or stale decoder height persists).
 * - Stale TrackGroup indices / missing explicit overrides on resolution button clicks.
 */
@OptIn(UnstableApi::class)
internal object VideoResolutionSupport {

    private data class VideoTrackCandidate(
        val track: DetectedVideoTrack,
        val rawManifestHeight: Int,
        val rawGroupSelected: Boolean
    )

    fun extractNormalizedVideoTracks(
        tracks: Tracks,
        manualAutoSelected: Boolean,
        trackSelectionParameters: TrackSelectionParameters,
        userExplicitTrackKey: Pair<Int, Int>?,
        activeDecodedFormat: Format?,
        preferredHeight: Int
    ): List<DetectedVideoTrack> {
        val candidates = mutableListOf<VideoTrackCandidate>()
        tracks.groups.forEachIndexed { groupIdx, group ->
            if (group.type == C.TRACK_TYPE_VIDEO) {
                for (trackIdx in 0 until group.length) {
                    val support = group.getTrackSupport(trackIdx)
                    if (support == C.FORMAT_UNSUPPORTED_TYPE || support == C.FORMAT_UNSUPPORTED_SUBTYPE) {
                        continue
                    }
                    val format = group.getTrackFormat(trackIdx)
                    val rawH = format.height.coerceAtLeast(0)
                    var inferredHeight = M3uAndCatalogParser.parseResolutionHeight(
                        rawText = format.label.orEmpty(),
                        heightPx = rawH,
                        widthPx = format.width.coerceAtLeast(0),
                        bitrateBps = format.bitrate.coerceAtLeast(0).toLong()
                    )
                    // If the master manifest omitted RESOLUTION=, calibrate exact bitrate match from active decoder format
                    if (rawH <= 0 &&
                        activeDecodedFormat != null &&
                        activeDecodedFormat.height > 0 &&
                        activeDecodedFormat.bitrate > 0 &&
                        format.bitrate > 0 &&
                        abs(activeDecodedFormat.bitrate - format.bitrate) <= 150_000
                    ) {
                        inferredHeight = activeDecodedFormat.height
                    }
                    if (format.height > 0 || format.width > 0 || format.bitrate > 0 || group.length > 1) {
                        val label = when {
                            rawH > 0 -> "${rawH}p"
                            inferredHeight > 0 -> "${inferredHeight}p"
                            !format.label.isNullOrBlank() -> format.label!!
                            else -> "Calidad ${trackIdx + 1}"
                        }
                        candidates += VideoTrackCandidate(
                            track = DetectedVideoTrack(
                                id = "${groupIdx}_${trackIdx}_${inferredHeight}",
                                label = label,
                                heightPx = inferredHeight,
                                widthPx = format.width.coerceAtLeast(1),
                                bitrateBps = format.bitrate.coerceAtLeast(0),
                                groupIndex = groupIdx,
                                trackIndex = trackIdx,
                                isSelected = group.isTrackSelected(trackIdx)
                            ),
                            rawManifestHeight = rawH,
                            rawGroupSelected = group.isTrackSelected(trackIdx)
                        )
                    }
                }
            }
        }

        if (candidates.isEmpty()) return emptyList()

        // Find explicit single-track video override in TrackSelectionParameters if any
        val overrideKey: Pair<Int, Int>? = trackSelectionParameters.overrides.values
            .firstOrNull { ov ->
                ov.type == C.TRACK_TYPE_VIDEO && ov.trackIndices.size == 1
            }
            ?.let { ov ->
                val targetTrackIdx = ov.trackIndices.first()
                candidates.firstOrNull { cand ->
                    val grp = tracks.groups.getOrNull(cand.track.groupIndex)
                    grp != null &&
                        grp.mediaTrackGroup == ov.mediaTrackGroup &&
                        cand.track.trackIndex == targetTrackIdx
                }?.let { it.track.groupIndex to it.track.trackIndex }
            }

        val deduped: List<VideoTrackCandidate> = candidates
            .sortedWith(
                compareByDescending<VideoTrackCandidate> {
                    val key = it.track.groupIndex to it.track.trackIndex
                    when {
                        overrideKey == key -> 3
                        userExplicitTrackKey == key -> 2
                        it.rawGroupSelected -> 1
                        else -> 0
                    }
                }
                    .thenByDescending { it.track.heightPx }
                    .thenByDescending { it.track.bitrateBps }
            )
            .distinctBy { "${it.track.heightPx}_${it.track.bitrateBps}_${it.track.label}" }
            .sortedWith(
                compareByDescending<VideoTrackCandidate> { it.track.heightPx }
                    .thenByDescending { it.track.bitrateBps }
            )

        if (manualAutoSelected) {
            return deduped.map { it.track.copy(isSelected = false) }
        }

        // Strict single-selection rule: NEVER highlight 2+ tracks at the same time
        val chosenKey: Pair<Int, Int>? = when {
            overrideKey != null && deduped.any { it.track.groupIndex == overrideKey.first && it.track.trackIndex == overrideKey.second } ->
                overrideKey
            userExplicitTrackKey != null && deduped.any { it.track.groupIndex == userExplicitTrackKey.first && it.track.trackIndex == userExplicitTrackKey.second } ->
                userExplicitTrackKey
            else -> {
                val rawSelected = deduped.filter { it.rawGroupSelected }
                val winner: VideoTrackCandidate? = when {
                    rawSelected.size == 1 -> rawSelected.first()
                    preferredHeight > 0 -> {
                        val pool = if (rawSelected.isNotEmpty()) rawSelected else deduped
                        val bestIdx = M3uAndCatalogParser.selectBestHeightIndex(
                            pool.map { it.track.heightPx },
                            preferredHeight
                        )
                        pool.getOrNull(bestIdx)
                    }
                    activeDecodedFormat != null && activeDecodedFormat.height > 0 -> {
                        val pool = if (rawSelected.isNotEmpty()) rawSelected else deduped
                        pool.minByOrNull { cand ->
                            val hDiff = abs(cand.track.heightPx - activeDecodedFormat.height)
                            val bDiff = if (activeDecodedFormat.bitrate > 0 && cand.track.bitrateBps > 0) {
                                abs(cand.track.bitrateBps - activeDecodedFormat.bitrate) / 100_000
                            } else 0
                            hDiff * 100 + bDiff
                        }
                    }
                    rawSelected.isNotEmpty() -> rawSelected.first()
                    else -> deduped.firstOrNull()
                }
                winner?.let { cand -> cand.track.groupIndex to cand.track.trackIndex }
            }
        }

        return deduped.map { cand ->
            val key = cand.track.groupIndex to cand.track.trackIndex
            cand.track.copy(isSelected = key == chosenKey)
        }
    }

    fun hasSingleVideoTrackOverrideFor(
        params: TrackSelectionParameters,
        tracks: Tracks,
        track: DetectedVideoTrack
    ): Boolean {
        val group = tracks.groups.getOrNull(track.groupIndex) ?: return false
        val override = params.overrides[group.mediaTrackGroup] ?: return false
        return override.trackIndices.size == 1 && override.trackIndices.first() == track.trackIndex
    }

    fun resolveTargetTrackInCurrentTracks(
        tracks: Tracks,
        clickedTrack: DetectedVideoTrack
    ): Pair<Int, Int>? {
        val groups = tracks.groups
        if (clickedTrack.groupIndex in groups.indices &&
            groups[clickedTrack.groupIndex].type == C.TRACK_TYPE_VIDEO &&
            clickedTrack.trackIndex in 0 until groups[clickedTrack.groupIndex].length
        ) {
            return clickedTrack.groupIndex to clickedTrack.trackIndex
        }
        var bestKey: Pair<Int, Int>? = null
        var bestScore = Int.MAX_VALUE
        groups.forEachIndexed { gIdx, grp ->
            if (grp.type == C.TRACK_TYPE_VIDEO) {
                for (tIdx in 0 until grp.length) {
                    val fmt = grp.getTrackFormat(tIdx)
                    val h = M3uAndCatalogParser.parseResolutionHeight(
                        rawText = fmt.label.orEmpty(),
                        heightPx = fmt.height.coerceAtLeast(0),
                        widthPx = fmt.width.coerceAtLeast(0),
                        bitrateBps = fmt.bitrate.coerceAtLeast(0).toLong()
                    )
                    val hDiff = if (clickedTrack.heightPx > 0 && h > 0) abs(h - clickedTrack.heightPx) else 500
                    val bDiff = if (clickedTrack.bitrateBps > 0 && fmt.bitrate > 0) {
                        abs(fmt.bitrate - clickedTrack.bitrateBps) / 50_000
                    } else 50
                    val score = hDiff * 100 + bDiff
                    if (score < bestScore) {
                        bestScore = score
                        bestKey = gIdx to tIdx
                    }
                }
            }
        }
        return bestKey
    }

    fun formatActiveResolutionBadge(
        detectedVideoTracks: List<DetectedVideoTrack>,
        detectedVideoHeight: Int,
        qualityVariants: List<StreamQualityVariant>,
        activeVariantIdx: Int,
        activeVariantLabel: String?,
        currentEffectivePref: Int,
        manualAutoSelected: Boolean
    ): String {
        val showHlsTracks = detectedVideoTracks.size > 1
        val showStreamVariants = qualityVariants.size > 1
        val selectedTrack = detectedVideoTracks.firstOrNull { it.isSelected }
        val activeVariant = qualityVariants.getOrNull(activeVariantIdx)
        val liveH = (selectedTrack?.heightPx ?: 0).takeIf { it > 0 } ?: detectedVideoHeight

        return when {
            manualAutoSelected && liveH > 0 -> "Auto (${liveH}p)"
            manualAutoSelected -> "Automático"
            showHlsTracks -> when {
                selectedTrack != null && selectedTrack.heightPx > 0 -> "${selectedTrack.heightPx}p"
                selectedTrack != null -> selectedTrack.label
                detectedVideoHeight > 0 -> "${detectedVideoHeight}p"
                currentEffectivePref > 0 -> "${currentEffectivePref}p"
                else -> "Automático"
            }
            showStreamVariants && activeVariant != null -> when {
                activeVariant.heightPx > 0 -> "${activeVariant.heightPx}p"
                detectedVideoHeight > 0 -> "${detectedVideoHeight}p"
                else -> activeVariant.label
            }
            selectedTrack != null && selectedTrack.heightPx > 0 -> "${selectedTrack.heightPx}p"
            detectedVideoHeight > 0 -> "${detectedVideoHeight}p"
            activeVariantLabel != null -> activeVariantLabel
            currentEffectivePref > 0 -> "${currentEffectivePref}p"
            else -> "Automático"
        }
    }
}
