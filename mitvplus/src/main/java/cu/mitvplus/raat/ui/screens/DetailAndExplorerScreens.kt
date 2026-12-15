package cu.mitvplus.raat.ui.screens

import android.graphics.Bitmap
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.Coil
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import cu.mitvplus.raat.BuildConfig
import cu.mitvplus.raat.R
import cu.mitvplus.raat.data.M3uAndCatalogParser
import cu.mitvplus.raat.data.WatchHistoryHelper
import cu.mitvplus.raat.data.model.EpisodeItem
import cu.mitvplus.raat.data.model.HomeTab
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.ResolvedStream
import cu.mitvplus.raat.data.model.SubtitleBackground
import cu.mitvplus.raat.data.model.SubtitleColor
import cu.mitvplus.raat.data.model.SubtitleSize
import cu.mitvplus.raat.data.model.UserPreferencesState
import cu.mitvplus.raat.data.model.WatchHistoryEntry
import cu.mitvplus.raat.data.portal.PosterRescueResolver
import cu.mitvplus.raat.ui.components.CountryFlagsRow
import cu.mitvplus.raat.ui.components.ResilientMediaImage
import cu.mitvplus.raat.ui.components.SeasonalParticlesOverlay
import cu.mitvplus.raat.ui.components.VodPreviewPlayerBox
import cu.mitvplus.raat.ui.components.XuperPosterCard
import cu.mitvplus.raat.ui.components.XuperTvPillButton
import cu.mitvplus.raat.ui.components.requestFocusReliable
import cu.mitvplus.raat.ui.components.tvHandleBackPress
import cu.mitvplus.raat.ui.components.tvSafeDirectionalFocus
import cu.mitvplus.raat.ui.components.tvTrapFocusGroup
import cu.mitvplus.raat.ui.theme.CinemaBackground
import cu.mitvplus.raat.ui.theme.CinemaBorder
import cu.mitvplus.raat.ui.theme.CinemaScrimDark
import cu.mitvplus.raat.ui.theme.CinemaScrimDeep
import cu.mitvplus.raat.ui.theme.CinemaSurface
import cu.mitvplus.raat.ui.theme.CinemaSurfaceElevated
import cu.mitvplus.raat.ui.theme.CinemaSurfaceHigh
import cu.mitvplus.raat.ui.theme.CinemaVoid
import cu.mitvplus.raat.ui.theme.FocusRingWhite
import cu.mitvplus.raat.ui.theme.LiveEmerald
import cu.mitvplus.raat.ui.theme.LocalSeasonalPalette
import cu.mitvplus.raat.ui.theme.TextMuted
import cu.mitvplus.raat.ui.theme.TextPrimary
import cu.mitvplus.raat.ui.theme.TextSecondary
import cu.mitvplus.raat.ui.theme.XuperCrimson
import cu.mitvplus.raat.ui.theme.XuperCrimsonBright
import cu.mitvplus.raat.ui.theme.XuperCrimsonDark
import cu.mitvplus.raat.ui.theme.XuperGold

import cu.mitvplus.raat.data.portal.DnsXResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VodDetailScreen(
    item: MediaItem,
    relatedItems: List<MediaItem>,
    preferences: UserPreferencesState,
    isLoadingDetail: Boolean = false,
    pausePreview: Boolean = false,
    isCompactScale: Boolean,
    listState: LazyListState = rememberLazyListState(),
    lastFocusedKey: String? = null,
    focusRestoreNonce: Int = 0,
    activeDownloadKeys: Set<String> = emptySet(),
    completedDownloadKeys: Set<String> = emptySet(),
    onRememberFocus: (String) -> Unit = {},
    onBack: () -> Unit,
    onPlay: (MediaItem, EpisodeItem?) -> Unit,
    onOpenDownload: (MediaItem, EpisodeItem?) -> Unit = { _, _ -> },
    onToggleMyList: (String) -> Unit = {},
    onUpdateAudioAndSubtitles: (
        audioLang: String?,
        subEnabled: Boolean?,
        subLang: String?,
        subSize: SubtitleSize?,
        subColor: SubtitleColor?,
        subBg: SubtitleBackground?
    ) -> Unit,
    onSelectRelated: (MediaItem) -> Unit,
    onPrewarmVod: (MediaItem, EpisodeItem?) -> Unit = { _, _ -> },
    onResolvePreview: suspend (MediaItem, EpisodeItem?, Int) -> Result<ResolvedStream> = { _, _, _ ->
        Result.failure(IllegalStateException("Vista previa no disponible"))
    }
) {
    val isMobile = BuildConfig.IS_MOBILE
    var showAudioSubsModal by remember(item.id) { mutableStateOf(false) }
    var selectedSeasonIndex by remember(item.id) { mutableIntStateOf(0) }
    var resolvedModalStream by remember(item.id) { mutableStateOf<ResolvedStream?>(null) }
    var resolvedModalStreamKey by remember(item.id) { mutableStateOf<String?>(null) }
    var isResolvingModalTracks by remember(item.id) { mutableStateOf(false) }
    val sidePad = when {
        isMobile -> 16.dp
        isCompactScale -> 40.dp
        else -> 30.dp
    }
    val focusRequesters = remember(item.id) { mutableMapOf<String, FocusRequester>() }
    val detailScope = rememberCoroutineScope()
    fun requesterFor(key: String): FocusRequester =
        focusRequesters.getOrPut(key) { FocusRequester() }

    val historyEntry: WatchHistoryEntry? = preferences.watchHistory[item.id]
    val resumeEpisode = remember(item, historyEntry) {
        WatchHistoryHelper.resolveResumeEpisode(item, historyEntry)
    }
    val hasResumeProgress = historyEntry != null &&
        (historyEntry.positionMs >= 3000L || !historyEntry.episodeId.isNullOrBlank())
    val hasResumeBanner = hasResumeProgress && (
        resumeEpisode != null ||
            !historyEntry?.episodeId.isNullOrBlank() ||
            (historyEntry?.positionMs ?: 0L) >= 3000L
        )
    val actionRowListIndex = if (hasResumeBanner) 2 else 1
    val seasonsListIndex = actionRowListIndex + 1
    val relatedListIndex = if (item.seasons.isNotEmpty()) seasonsListIndex + 1 else seasonsListIndex

    fun focusPreviewOrScrollTop(): Boolean {
        val immediate = runCatching {
            requesterFor("detail_preview_box").requestFocus()
            true
        }.getOrDefault(false)
        if (immediate) return true
        detailScope.launch {
            runCatching { listState.scrollToItem(0) }
            if (!requesterFor("detail_preview_box").requestFocusReliable(maxAttempts = 4)) {
                requesterFor("detail_back_button").requestFocusReliable(maxAttempts = 3)
            }
        }
        return true
    }

    fun focusDetailTarget(key: String, scrollToIndex: Int? = null): Boolean {
        val immediate = runCatching {
            requesterFor(key).requestFocus()
            true
        }.getOrDefault(false)
        if (immediate) return true
        detailScope.launch {
            if (scrollToIndex != null) {
                runCatching { listState.scrollToItem(scrollToIndex) }
            }
            requesterFor(key).requestFocusReliable(maxAttempts = 5)
        }
        return true
    }

    val safeSeasonIndexEarly = if (item.seasons.isNotEmpty()) {
        selectedSeasonIndex.coerceIn(0, item.seasons.lastIndex)
    } else {
        -1
    }
    var selectedEpisodePage by remember(item.id, safeSeasonIndexEarly) { mutableIntStateOf(0) }

    LaunchedEffect(item.id, focusRestoreNonce) {
        if (!isMobile) {
            if (focusRestoreNonce == 0) {
                runCatching { listState.scrollToItem(0) }
                if (!requesterFor("detail_preview_box").requestFocusReliable()) {
                    requesterFor("detail_back_button").requestFocusReliable()
                }
            } else {
                if (!lastFocusedKey.isNullOrBlank() && lastFocusedKey.startsWith("episode_") && safeSeasonIndexEarly >= 0) {
                    val epIdx = item.seasons[safeSeasonIndexEarly].episodes.indexOfFirst { ep ->
                        lastFocusedKey.startsWith("episode_${ep.id}_")
                    }
                    if (epIdx >= 0) {
                        selectedEpisodePage = epIdx / DETAIL_EPISODES_PAGE_SIZE
                    }
                }
                val target = if (!lastFocusedKey.isNullOrBlank()) {
                    requesterFor(lastFocusedKey)
                } else {
                    requesterFor("detail_preview_box")
                }
                var restored = target.requestFocusReliable(maxAttempts = 3)
                if (!restored && !lastFocusedKey.isNullOrBlank()) {
                    val scrollIdx = when {
                        lastFocusedKey.startsWith("detail_related_") -> relatedListIndex
                        lastFocusedKey.startsWith("detail_season_") ||
                            lastFocusedKey.startsWith("detail_ep_page_") ||
                            lastFocusedKey.startsWith("episode_") -> seasonsListIndex
                        lastFocusedKey == "detail_play_button" ||
                            lastFocusedKey == "detail_audio_subs_button" -> actionRowListIndex
                        else -> null
                    }
                    if (scrollIdx != null) {
                        runCatching { listState.scrollToItem(scrollIdx) }
                        restored = target.requestFocusReliable(maxAttempts = 4)
                    }
                }
                if (!restored) {
                    restored = requesterFor("detail_play_button").requestFocusReliable()
                }
                if (!restored) {
                    runCatching { listState.scrollToItem(0) }
                    if (!requesterFor("detail_preview_box").requestFocusReliable()) {
                        requesterFor("detail_back_button").requestFocusReliable()
                    }
                }
            }
        }
    }

    var prevAudioSubsModal by remember(item.id) { mutableStateOf(showAudioSubsModal) }
    LaunchedEffect(item.id, showAudioSubsModal) {
        if (!isMobile && prevAudioSubsModal && !showAudioSubsModal) {
            val target = focusRequesters["detail_audio_subs_button"]
                ?: lastFocusedKey?.let { focusRequesters[it] }
                ?: focusRequesters["detail_preview_box"]
            target?.requestFocusReliable()
        }
        prevAudioSubsModal = showAudioSubsModal
    }

    val resumeLabel = if (historyEntry != null && historyEntry.positionMs >= 3000L) {
        WatchHistoryHelper.formatResumeTime(historyEntry.positionMs)
    } else {
        ""
    }
    val resumeProgressFraction = remember(historyEntry) {
        if (historyEntry != null && historyEntry.durationMs > 0L && historyEntry.positionMs >= 3000L) {
            (historyEntry.positionMs.toFloat() / historyEntry.durationMs.toFloat()).coerceIn(0.03f, 1f)
        } else {
            0f
        }
    }
    val resumeBannerText = remember(historyEntry, resumeEpisode, resumeLabel) {
        if (historyEntry == null) ""
        else {
            val epTag = when {
                resumeEpisode != null -> "T${resumeEpisode.seasonNumber} · E${resumeEpisode.episodeNumber}"
                !historyEntry.episodeId.isNullOrBlank() -> "T${historyEntry.seasonNumber} · E${historyEntry.episodeNumber}"
                else -> null
            }
            when {
                epTag != null && resumeLabel.isNotEmpty() -> "Dejado en $epTag · min $resumeLabel"
                epTag != null -> "Último episodio visto: $epTag"
                resumeLabel.isNotEmpty() -> "Dejado en $resumeLabel"
                else -> ""
            }
        }
    }

    LaunchedEffect(item.id, item.seasons.size, historyEntry?.episodeId, historyEntry?.seasonNumber) {
        if (item.seasons.isNotEmpty() && historyEntry != null) {
            val idxByEp = historyEntry.episodeId?.let { epId ->
                item.seasons.indexOfFirst { season -> season.episodes.any { it.id == epId } }
            } ?: -1
            val idxBySeasonNum = item.seasons.indexOfFirst { it.seasonNumber == historyEntry.seasonNumber }
            val targetIdx = when {
                idxByEp >= 0 -> idxByEp
                idxBySeasonNum >= 0 -> idxBySeasonNum
                else -> 0
            }
            selectedSeasonIndex = targetIdx
            val targetEpIdx = historyEntry.episodeId?.let { epId ->
                item.seasons.getOrNull(targetIdx)?.episodes?.indexOfFirst { it.id == epId }
            } ?: -1
            if (targetEpIdx >= 0) {
                selectedEpisodePage = targetEpIdx / DETAIL_EPISODES_PAGE_SIZE
            }
        }
    }

    var imdbFacts by remember(item.id) {
        mutableStateOf<PosterRescueResolver.ImdbFactsMeta?>(null)
    }
    LaunchedEffect(item.id, item.alias, item.title, item.year) {
        if (imdbFacts?.liveImdbRating == null) {
            val meta = withContext(Dispatchers.IO) {
                runCatching {
                    PosterRescueResolver.resolveImdbFacts(DnsXResolver.portalOkHttpClient(), item)
                }.getOrNull()
            }
            if (meta != null) {
                imdbFacts = meta
            }
        }
    }

    val safeSeasonIndex = safeSeasonIndexEarly
    val currentSeason = if (safeSeasonIndex >= 0) item.seasons[safeSeasonIndex] else null
    val seasonTitle = currentSeason?.displayTitle?.takeIf { it.isNotBlank() }
    val displayTitle = seasonTitle ?: item.title
    val displayYear = imdbFacts?.year?.takeIf { it in 1900..2100 }
        ?: currentSeason?.year?.takeIf { it > 1900 }
        ?: item.year
    val displayRating = imdbFacts?.liveImdbRating?.takeIf { it > 0.0 } ?: 0.0
    val displayRatingText = imdbFacts?.liveImdbRatingText?.takeIf { it.isNotBlank() }
    val displayDuration = currentSeason?.durationMinutes?.takeIf { it > 0 }
        ?: currentSeason?.episodes?.firstOrNull { it.durationMinutes > 0 }?.durationMinutes
        ?: item.durationMinutes
    val displayDirector = currentSeason?.director?.takeIf { it.isNotBlank() } ?: item.director
    val displayGenres = currentSeason?.genres?.takeIf { it.isNotEmpty() } ?: item.genres
    val displayCast = currentSeason?.cast?.takeIf { it.isNotEmpty() } ?: item.cast
    val seasonSynopsis = currentSeason?.synopsis?.takeIf { it.isNotBlank() }
    val displaySynopsis = seasonSynopsis ?: item.synopsis
    val displayPosterUrl = currentSeason?.posterUrl?.takeIf { it.isNotBlank() } ?: item.posterUrl
    val displayBackdropUrl = currentSeason?.backdropUrl?.takeIf { it.isNotBlank() } ?: item.backdropUrl
    val displayLandscapeUrl = currentSeason?.landscapeUrl?.takeIf { it.isNotBlank() } ?: item.landscapeUrl
    val catalogCountry = currentSeason?.country?.takeIf { it.isNotBlank() } ?: item.country
    val imdbCountry = imdbFacts?.country?.takeIf {
        it.isNotBlank() && M3uAndCatalogParser.countryIsoCodesFromText(it).isNotEmpty()
    }
    val displayCountry = imdbCountry ?: catalogCountry
    val displayMediaItem = remember(
        item,
        displayTitle,
        displayYear,
        displayRating,
        displayDuration,
        displayDirector,
        displayGenres,
        displayCast,
        displaySynopsis,
        displayPosterUrl,
        displayBackdropUrl,
        displayLandscapeUrl,
        displayCountry
    ) {
        item.copy(
            title = displayTitle,
            year = displayYear,
            rating = displayRating,
            durationMinutes = displayDuration,
            director = displayDirector,
            genres = displayGenres,
            cast = displayCast,
            synopsis = displaySynopsis,
            posterUrl = displayPosterUrl,
            backdropUrl = displayBackdropUrl,
            landscapeUrl = displayLandscapeUrl,
            country = displayCountry
        )
    }

    val previewArtworkKey = "${displayMediaItem.id}|${displayMediaItem.backdropUrl}|${displayMediaItem.landscapeUrl}"
    var previewArtwork by remember(previewArtworkKey) {
        mutableStateOf(PosterRescueResolver.peekCachedHorizontalPreview(displayMediaItem))
    }
    var previewArtworkSettled by remember(previewArtworkKey) {
        mutableStateOf(previewArtwork != null)
    }
    LaunchedEffect(previewArtworkKey) {
        if (!previewArtworkSettled) {
            previewArtwork = PosterRescueResolver.resolveHorizontalPreviewArtwork(
                item = displayMediaItem,
                excludeUrls = setOfNotNull(displayMediaItem.backdropUrl.takeIf { it.isNotBlank() })
            )
            previewArtworkSettled = true
        }
    }
    val excludedBackdropUrls = remember(previewArtwork, displayLandscapeUrl, displayMediaItem.backdropUrl) {
        buildSet {
            previewArtwork?.imageUrl?.takeIf { it.isNotBlank() }?.let { add(it) }
            previewArtwork?.logoUrl?.takeIf { it.isNotBlank() }?.let { add(it) }
            val usableLandscape = PosterRescueResolver.resolveUsableCatalogUrl(displayLandscapeUrl)
            if (usableLandscape != null && !usableLandscape.equals(displayMediaItem.backdropUrl.trim(), ignoreCase = true)) {
                add(usableLandscape)
            }
        }
    }
    val canLoadBackdropImmediately = remember(displayMediaItem.backdropUrl, excludedBackdropUrls, previewArtworkSettled) {
        val raw = displayMediaItem.backdropUrl.trim()
        val isAliveCatalog = raw.isNotEmpty() &&
            !PosterRescueResolver.isKnownDeadUrl(raw) &&
            excludedBackdropUrls.none { it.equals(raw, ignoreCase = true) }
        isAliveCatalog || previewArtworkSettled
    }

    val seasonSummaryLabel = currentSeason?.let { season ->
        val epCount = season.episodes.size
        val epWord = if (epCount == 1) "episodio" else "episodios"
        if (epCount > 0) "${season.title} · $epCount $epWord" else season.title
    }
    val previewEpisode = when {
        currentSeason != null && resumeEpisode != null && resumeEpisode.seasonNumber == currentSeason.seasonNumber -> resumeEpisode
        currentSeason != null -> currentSeason.episodes.firstOrNull()
        else -> resumeEpisode ?: item.seasons.firstOrNull()?.episodes?.firstOrNull()
    }
    val previewStartMs = if (hasResumeProgress && historyEntry != null &&
        (previewEpisode == null || historyEntry.episodeId == previewEpisode.id)
    ) {
        historyEntry.positionMs
    } else {
        0L
    }

    LaunchedEffect(item.id, previewEpisode?.id, preferences.preferredResolutionHeight) {
        if (previewEpisode != null || !item.isSeriesLike) {
            onPrewarmVod(item, previewEpisode)
        }
    }

    BackHandler {
        if (showAudioSubsModal) {
            showAudioSubsModal = false
        } else {
            onBack()
        }
    }

    val seasonalPalette = LocalSeasonalPalette.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CinemaBackground)
            .focusGroup()
            .tvHandleBackPress(enabled = !isMobile) {
                if (showAudioSubsModal) {
                    showAudioSubsModal = false
                } else {
                    onBack()
                }
            }
    ) {
        // Fullscreen atmospheric backdrop using the VOD's secondary photo (or backup) + seasonal overlay
        ResilientMediaImage(
            item = displayMediaItem,
            preferBackdrop = true,
            highResBackdrop = true,
            fullscreenBackdrop = true,
            shouldLoadImage = canLoadBackdropImmediately,
            excludeRescueUrls = excludedBackdropUrls,
            useSecondaryBackdropResolver = true,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to CinemaScrimDark.copy(alpha = 0.62f),
                        0.45f to CinemaBackground.copy(alpha = 0.72f),
                        1.0f to CinemaBackground.copy(alpha = 0.90f)
                    )
                )
        )
        SeasonalParticlesOverlay(palette = seasonalPalette)

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = sidePad)
                .testTag("detail_lazy_column"),
            contentPadding = PaddingValues(top = if (isMobile) 14.dp else 24.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(if (isMobile) 16.dp else 20.dp)
        ) {
            // Header + Poster Preview Card
            item {
                val formattedDuration = remember(displayDuration) {
                    M3uAndCatalogParser.formatDurationHoursMinutes(displayDuration)
                }
                val countryIsoCodes = remember(displayCountry) {
                    M3uAndCatalogParser.countryIsoCodesFromText(displayCountry)
                }
                val metaLine = remember(formattedDuration, displayDirector) {
                    listOfNotNull(
                        formattedDuration.takeIf { it.isNotEmpty() },
                        displayDirector.takeIf { it.isNotBlank() }?.let { "Dir. $it" }
                    ).joinToString(" · ")
                }

                if (isMobile) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateContentSize(
                                animationSpec = spring(dampingRatio = 0.85f, stiffness = 320f)
                            ),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        XuperTvPillButton(
                            text = stringResource(R.string.action_back),
                            icon = Icons.AutoMirrored.Filled.ArrowBack,
                            onClick = onBack,
                            testTag = "detail_back_button",
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                        )

                        VodPreviewPlayerBox(
                            item = displayMediaItem,
                            previewEpisode = previewEpisode,
                            startPositionMs = previewStartMs,
                            preferredResolutionHeight = preferences.preferredResolutionHeight,
                            isLoadingDetail = isLoadingDetail,
                            pausePlayback = showAudioSubsModal || pausePreview,
                            previewArtwork = previewArtwork,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(16f / 9f)
                                .focusRequester(requesterFor("detail_preview_box"))
                                .onFocusChanged { if (it.isFocused) onRememberFocus("detail_preview_box") },
                            onResolvePreview = onResolvePreview,
                            onPlayFullscreen = { onPlay(item, previewEpisode) }
                        )

                        AnimatedContent(
                            targetState = displayTitle,
                            transitionSpec = {
                                (fadeIn(tween(380)) +
                                    slideInVertically(tween(380)) { it / 5 } +
                                    scaleIn(initialScale = 0.97f, animationSpec = tween(380)))
                                    .togetherWith(
                                        fadeOut(tween(180)) +
                                            slideOutVertically(tween(180)) { -it / 6 }
                                    )
                            },
                            label = "mobile_detail_title_restructure"
                        ) { animatedTitle ->
                            Text(
                                text = animatedTitle,
                                style = MaterialTheme.typography.headlineMedium,
                                color = TextPrimary
                            )
                        }

                        VodDetailMetaSummaryRow(
                            year = displayYear,
                            countryIsoCodes = countryIsoCodes,
                            rating = displayRating,
                            ratingText = displayRatingText,
                            metaLine = metaLine
                        )

                        if (!seasonSummaryLabel.isNullOrBlank()) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(CinemaSurfaceElevated)
                                    .border(1.dp, XuperGold.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                                    .testTag("detail_season_info_badge")
                            ) {
                                Text(
                                    text = seasonSummaryLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = XuperGold,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        AnimatedContent(
                            targetState = displayGenres,
                            transitionSpec = {
                                fadeIn(tween(320)).togetherWith(fadeOut(tween(160)))
                            },
                            label = "mobile_detail_genres_restructure"
                        ) { animatedGenres ->
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                animatedGenres.forEach { genre ->
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(20.dp))
                                            .background(CinemaSurfaceElevated)
                                            .border(1.dp, CinemaBorder, RoundedCornerShape(20.dp))
                                            .padding(horizontal = 12.dp, vertical = 5.dp)
                                    ) {
                                        Text(
                                            text = genre,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = TextPrimary
                                        )
                                    }
                                }
                            }
                        }

                        AnimatedContent(
                            targetState = displaySynopsis,
                            transitionSpec = {
                                (fadeIn(tween(400)) +
                                    slideInVertically(tween(400)) { it / 8 } +
                                    scaleIn(initialScale = 0.985f, animationSpec = tween(400)))
                                    .togetherWith(
                                        fadeOut(tween(180)) +
                                            slideOutVertically(tween(180)) { -it / 10 }
                                    )
                            },
                            label = "mobile_detail_synopsis_restructure"
                        ) { animatedSynopsis ->
                            Text(
                                text = animatedSynopsis,
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimary,
                                modifier = Modifier.testTag("detail_synopsis_text")
                            )
                        }

                        if (displayCast.isNotEmpty()) {
                            Text(
                                text = "Reparto: ${displayCast.joinToString(", ")}",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1.25f)
                                .animateContentSize(
                                    animationSpec = spring(dampingRatio = 0.85f, stiffness = 320f)
                                )
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                XuperTvPillButton(
                                    text = stringResource(R.string.action_back),
                                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                                    onClick = onBack,
                                    testTag = "detail_back_button",
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                    modifier = Modifier
                                        .focusRequester(requesterFor("detail_back_button"))
                                        .tvSafeDirectionalFocus(
                                            enabled = !isMobile,
                                            onUp = { true },
                                            onRight = {
                                                runCatching {
                                                    requesterFor("detail_preview_box").requestFocus()
                                                    true
                                                }.getOrDefault(false)
                                            },
                                            onDown = {
                                                runCatching {
                                                    requesterFor("detail_play_button").requestFocus()
                                                    true
                                                }.getOrDefault(false)
                                            }
                                        )
                                )
                            }

                            Spacer(modifier = Modifier.height(14.dp))

                            AnimatedContent(
                                targetState = displayTitle,
                                transitionSpec = {
                                    (fadeIn(tween(380)) +
                                        slideInVertically(tween(380)) { it / 5 } +
                                        scaleIn(initialScale = 0.97f, animationSpec = tween(380)))
                                        .togetherWith(
                                            fadeOut(tween(180)) +
                                                slideOutVertically(tween(180)) { -it / 6 }
                                        )
                                },
                                label = "tv_detail_title_restructure"
                            ) { animatedTitle ->
                                Text(
                                    text = animatedTitle,
                                    style = MaterialTheme.typography.displaySmall,
                                    color = TextPrimary
                                )
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            VodDetailMetaSummaryRow(
                                year = displayYear,
                                countryIsoCodes = countryIsoCodes,
                                rating = displayRating,
                                ratingText = displayRatingText,
                                metaLine = metaLine
                            )

                            if (!seasonSummaryLabel.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(CinemaSurfaceElevated)
                                        .border(1.dp, XuperGold.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                        .testTag("detail_season_info_badge")
                                ) {
                                    Text(
                                        text = seasonSummaryLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = XuperGold,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            AnimatedContent(
                                targetState = displayGenres,
                                transitionSpec = {
                                    fadeIn(tween(320)).togetherWith(fadeOut(tween(160)))
                                },
                                label = "tv_detail_genres_restructure"
                            ) { animatedGenres ->
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    animatedGenres.forEach { genre ->
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(20.dp))
                                                .background(CinemaSurfaceElevated)
                                                .border(1.dp, CinemaBorder, RoundedCornerShape(20.dp))
                                                .padding(horizontal = 12.dp, vertical = 5.dp)
                                        ) {
                                            Text(
                                                text = genre,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = TextPrimary
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            AnimatedContent(
                                targetState = displaySynopsis,
                                transitionSpec = {
                                    (fadeIn(tween(400)) +
                                        slideInVertically(tween(400)) { it / 8 } +
                                        scaleIn(initialScale = 0.985f, animationSpec = tween(400)))
                                        .togetherWith(
                                            fadeOut(tween(180)) +
                                                slideOutVertically(tween(180)) { -it / 10 }
                                        )
                                },
                                label = "tv_detail_synopsis_restructure"
                            ) { animatedSynopsis ->
                                Text(
                                    text = animatedSynopsis,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary,
                                    modifier = Modifier.testTag("detail_synopsis_text")
                                )
                            }

                            if (displayCast.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Reparto: ${displayCast.joinToString(", ")}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary
                                )
                            }
                        }

                        // Right Playable Poster Card (D-pad focusable & selectable, zero autoplay)
                        VodPreviewPlayerBox(
                            item = displayMediaItem,
                            previewEpisode = previewEpisode,
                            startPositionMs = previewStartMs,
                            preferredResolutionHeight = preferences.preferredResolutionHeight,
                            isLoadingDetail = isLoadingDetail,
                            pausePlayback = showAudioSubsModal || pausePreview,
                            previewArtwork = previewArtwork,
                            modifier = Modifier
                                .weight(0.9f)
                                .aspectRatio(16f / 9f)
                                .focusRequester(requesterFor("detail_preview_box"))
                                .tvSafeDirectionalFocus(
                                    enabled = !isMobile,
                                    onUp = { true },
                                    onLeft = {
                                        runCatching {
                                            requesterFor("detail_back_button").requestFocus()
                                            true
                                        }.getOrDefault(false)
                                    },
                                    onDown = {
                                        runCatching {
                                            requesterFor("detail_play_button").requestFocus()
                                            true
                                        }.getOrDefault(false)
                                    }
                                )
                                .onFocusChanged { if (it.isFocused) onRememberFocus("detail_preview_box") },
                            onResolvePreview = onResolvePreview,
                            onPlayFullscreen = { onPlay(item, previewEpisode) }
                        )
                    }
                }
            }

            // Resume status banner when opened from History or partially watched
            if (hasResumeProgress && resumeBannerText.isNotBlank()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(CinemaSurfaceElevated.copy(alpha = 0.85f))
                            .border(1.dp, XuperGold.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .testTag("detail_resume_banner"),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PlayArrow,
                                contentDescription = null,
                                tint = XuperGold,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = resumeBannerText,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = XuperGold
                            )
                        }
                        if (resumeProgressFraction > 0f) {
                            LinearProgressIndicator(
                                progress = { resumeProgressFraction },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(3.dp)),
                                color = XuperCrimsonBright,
                                trackColor = CinemaVoid
                            )
                        }
                    }
                }
            }

            // Primary Action Buttons
            item {
                val targetEpisodeForPlay = if (hasResumeProgress) {
                    resumeEpisode
                } else {
                    currentSeason?.episodes?.firstOrNull() ?: resumeEpisode
                }
                val playButtonText = when {
                    hasResumeProgress && resumeEpisode != null && resumeLabel.isNotEmpty() ->
                        "${stringResource(R.string.action_resume)} T${resumeEpisode.seasonNumber}·E${resumeEpisode.episodeNumber} ($resumeLabel)"
                    hasResumeProgress && resumeEpisode != null ->
                        "${stringResource(R.string.action_resume)} T${resumeEpisode.seasonNumber}·E${resumeEpisode.episodeNumber}"
                    resumeLabel.isNotEmpty() ->
                        "${stringResource(R.string.action_resume)} ($resumeLabel)"
                    else -> stringResource(R.string.action_play)
                }
                val downFromActionTarget: () -> Boolean = {
                    when {
                        item.seasons.isNotEmpty() && currentSeason != null ->
                            focusDetailTarget("detail_season_$safeSeasonIndex", seasonsListIndex)
                        relatedItems.isNotEmpty() ->
                            focusDetailTarget("detail_related_${relatedItems.first().id}", relatedListIndex)
                        else -> true
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    XuperTvPillButton(
                        text = playButtonText,
                        icon = Icons.Filled.PlayArrow,
                        isSelected = true,
                        onClick = { onPlay(item, targetEpisodeForPlay) },
                        testTag = "detail_play_button",
                        fontSize = 13.sp,
                        maxLines = 2,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .focusRequester(requesterFor("detail_play_button"))
                            .tvSafeDirectionalFocus(
                                enabled = !isMobile,
                                onUp = { focusPreviewOrScrollTop() },
                                onDown = downFromActionTarget,
                                onLeft = { true },
                                onRight = { focusDetailTarget("detail_audio_subs_button", actionRowListIndex) }
                            )
                            .onFocusChanged { if (it.isFocused) onRememberFocus("detail_play_button") }
                    )
                    val isSeriesContent = item.isSeriesLike || item.seasons.isNotEmpty()
                    if (isMobile && !isSeriesContent) {
                        val movieDlKey = "${item.id}_movie"
                        val isMovieDownloading = movieDlKey in activeDownloadKeys
                        val isMovieDownloaded = movieDlKey in completedDownloadKeys
                        XuperTvPillButton(
                            text = when {
                                isMovieDownloading -> stringResource(R.string.download_in_progress)
                                isMovieDownloaded -> "Descargado"
                                else -> stringResource(R.string.action_download)
                            },
                            icon = if (isMovieDownloaded && !isMovieDownloading) {
                                Icons.Filled.CheckCircle
                            } else {
                                Icons.Filled.Download
                            },
                            isGoldAccent = true,
                            onClick = { onOpenDownload(item, null) },
                            testTag = "detail_download_button",
                            fontSize = 13.sp,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                        )
                    }
                    XuperTvPillButton(
                        text = stringResource(R.string.action_audio_subs),
                        icon = Icons.Filled.Subtitles,
                        onClick = { showAudioSubsModal = true },
                        testTag = "detail_audio_subs_button",
                        fontSize = 13.sp,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .focusRequester(requesterFor("detail_audio_subs_button"))
                            .tvSafeDirectionalFocus(
                                enabled = !isMobile,
                                onUp = { focusPreviewOrScrollTop() },
                                onDown = downFromActionTarget,
                                onLeft = { focusDetailTarget("detail_play_button", actionRowListIndex) },
                                onRight = { true }
                            )
                            .onFocusChanged { if (it.isFocused) onRememberFocus("detail_audio_subs_button") }
                    )
                }
            }

            // Series / Novela Seasons & Episodes Browser (D-pad 2D Grid + Range Pagination)
            val episodesInSeason = currentSeason?.episodes.orEmpty()
            val episodePageCount = if (episodesInSeason.isEmpty()) 1 else ((episodesInSeason.size - 1) / DETAIL_EPISODES_PAGE_SIZE) + 1
            val safeEpisodePage = selectedEpisodePage.coerceIn(0, episodePageCount - 1)
            val episodePageStart = safeEpisodePage * DETAIL_EPISODES_PAGE_SIZE
            val episodePageEnd = minOf(episodePageStart + DETAIL_EPISODES_PAGE_SIZE, episodesInSeason.size)
            val pagedEpisodes = if (episodesInSeason.isEmpty()) {
                emptyList()
            } else {
                episodesInSeason.subList(episodePageStart, episodePageEnd)
            }

            if (item.seasons.isNotEmpty() && currentSeason != null) {
                val safeIndex = safeSeasonIndex
                val firstEpisodeKeyOnPage = pagedEpisodes.firstOrNull()?.let { ep ->
                    "episode_${ep.id}_$episodePageStart"
                }

                item(key = "detail_seasons_episodes_section") {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        // Season Grid Section
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "Temporadas",
                                        style = MaterialTheme.typography.headlineSmall,
                                        color = TextPrimary
                                    )
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(CinemaSurfaceElevated)
                                            .border(1.dp, CinemaBorder, RoundedCornerShape(8.dp))
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                    ) {
                                        Text(
                                            text = "${item.seasons.size}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = XuperGold,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                                if (currentSeason.episodes.isNotEmpty()) {
                                    Text(
                                        text = "${currentSeason.title} · ${currentSeason.episodes.size} eps",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = TextSecondary
                                    )
                                }
                            }

                            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                                val seasonCols = when {
                                    !isMobile && maxWidth >= 760.dp -> 4
                                    !isMobile && maxWidth >= 500.dp -> 3
                                    isMobile && maxWidth >= 540.dp -> 3
                                    else -> 2
                                }.coerceAtMost(item.seasons.size.coerceAtLeast(1))
                                val seasonRows = item.seasons.chunked(seasonCols)
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    seasonRows.forEachIndexed { rowIdx, rowSeasons ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            rowSeasons.forEachIndexed { colIdx, season ->
                                                val idx = rowIdx * seasonCols + colIdx
                                                val seasonKey = "detail_season_$idx"
                                                SeasonSelectorCardButton(
                                                    title = season.title,
                                                    episodeCount = season.episodes.size,
                                                    isSelected = idx == safeIndex,
                                                    isTv = !isMobile,
                                                    testTag = seasonKey,
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .focusRequester(requesterFor(seasonKey))
                                                        .tvSafeDirectionalFocus(
                                                            enabled = !isMobile,
                                                            onUp = {
                                                                if (rowIdx > 0) {
                                                                    val upIdx = (rowIdx - 1) * seasonCols + colIdx
                                                                    focusDetailTarget("detail_season_$upIdx", seasonsListIndex)
                                                                } else {
                                                                    focusDetailTarget("detail_play_button", actionRowListIndex)
                                                                }
                                                            },
                                                            onDown = {
                                                                val nextRowStart = (rowIdx + 1) * seasonCols
                                                                when {
                                                                    nextRowStart <= item.seasons.lastIndex -> {
                                                                        val downIdx = (nextRowStart + colIdx).coerceAtMost(item.seasons.lastIndex)
                                                                        focusDetailTarget("detail_season_$downIdx", seasonsListIndex)
                                                                    }
                                                                    episodePageCount > 1 ->
                                                                        focusDetailTarget("detail_ep_page_$safeEpisodePage", seasonsListIndex)
                                                                    firstEpisodeKeyOnPage != null ->
                                                                        focusDetailTarget(firstEpisodeKeyOnPage, seasonsListIndex)
                                                                    relatedItems.isNotEmpty() ->
                                                                        focusDetailTarget("detail_related_${relatedItems.first().id}", relatedListIndex)
                                                                    else -> true
                                                                }
                                                            },
                                                            onLeft = {
                                                                if (colIdx > 0) {
                                                                    focusDetailTarget("detail_season_${idx - 1}", seasonsListIndex)
                                                                } else {
                                                                    true
                                                                }
                                                            },
                                                            onRight = {
                                                                if (colIdx + 1 < rowSeasons.size) {
                                                                    focusDetailTarget("detail_season_${idx + 1}", seasonsListIndex)
                                                                } else {
                                                                    true
                                                                }
                                                            }
                                                        )
                                                        .onFocusChanged { if (it.isFocused) onRememberFocus(seasonKey) },
                                                    onClick = {
                                                        selectedSeasonIndex = idx
                                                        selectedEpisodePage = 0
                                                    }
                                                )
                                            }
                                            repeat(seasonCols - rowSeasons.size) {
                                                Spacer(modifier = Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Episodes Header + Optional Page/Range Bar + 2D Episodes Grid
                        if (episodesInSeason.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Episodios",
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = TextPrimary
                                )
                                Text(
                                    text = if (episodePageCount > 1) {
                                        "${episodePageStart + 1}–$episodePageEnd de ${episodesInSeason.size}"
                                    } else {
                                        val word = if (episodesInSeason.size == 1) "episodio" else "episodios"
                                        "${episodesInSeason.size} $word"
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = TextSecondary
                                )
                            }

                            if (episodePageCount > 1) {
                                val resumedGlobalIdx = historyEntry?.episodeId?.let { epId ->
                                    episodesInSeason.indexOfFirst { it.id == epId }
                                } ?: -1
                                val resumedPageIdx = if (resumedGlobalIdx >= 0) {
                                    resumedGlobalIdx / DETAIL_EPISODES_PAGE_SIZE
                                } else {
                                    -1
                                }
                                val pageIndices = (0 until episodePageCount).toList()
                                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                                    val pageCols = when {
                                        !isMobile && maxWidth >= 720.dp -> 6
                                        !isMobile -> 4
                                        maxWidth >= 460.dp -> 4
                                        else -> 3
                                    }.coerceAtMost(episodePageCount)
                                    val pageRows = pageIndices.chunked(pageCols)
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        pageRows.forEachIndexed { pRowIdx, rowPages ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                rowPages.forEachIndexed { pColIdx, pIdx ->
                                                    val startNum = pIdx * DETAIL_EPISODES_PAGE_SIZE + 1
                                                    val endNum = minOf((pIdx + 1) * DETAIL_EPISODES_PAGE_SIZE, episodesInSeason.size)
                                                    val pageKey = "detail_ep_page_$pIdx"
                                                    val hasResumedOnPage = pIdx == resumedPageIdx
                                                    val label = if (hasResumedOnPage) {
                                                        "• $startNum–$endNum"
                                                    } else {
                                                        "$startNum–$endNum"
                                                    }
                                                    XuperTvPillButton(
                                                        text = label,
                                                        isSelected = pIdx == safeEpisodePage,
                                                        isGoldAccent = hasResumedOnPage && pIdx != safeEpisodePage,
                                                        onClick = { selectedEpisodePage = pIdx },
                                                        testTag = pageKey,
                                                        fontSize = 12.sp,
                                                        minHeight = 38.dp,
                                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .focusRequester(requesterFor(pageKey))
                                                            .tvSafeDirectionalFocus(
                                                                enabled = !isMobile,
                                                                onUp = {
                                                                    if (pRowIdx > 0) {
                                                                        val upPage = (pRowIdx - 1) * pageCols + pColIdx
                                                                        focusDetailTarget("detail_ep_page_$upPage", seasonsListIndex)
                                                                    } else {
                                                                        focusDetailTarget("detail_season_$safeIndex", seasonsListIndex)
                                                                    }
                                                                },
                                                                onDown = {
                                                                    val nextPageRowStart = (pRowIdx + 1) * pageCols
                                                                    when {
                                                                        nextPageRowStart < episodePageCount -> {
                                                                            val downPage = (nextPageRowStart + pColIdx).coerceAtMost(episodePageCount - 1)
                                                                            focusDetailTarget("detail_ep_page_$downPage", seasonsListIndex)
                                                                        }
                                                                        firstEpisodeKeyOnPage != null ->
                                                                            focusDetailTarget(firstEpisodeKeyOnPage, seasonsListIndex)
                                                                        else -> true
                                                                    }
                                                                },
                                                                onLeft = {
                                                                    if (pColIdx > 0) {
                                                                        focusDetailTarget("detail_ep_page_${pIdx - 1}", seasonsListIndex)
                                                                    } else {
                                                                        true
                                                                    }
                                                                },
                                                                onRight = {
                                                                    if (pColIdx + 1 < rowPages.size) {
                                                                        focusDetailTarget("detail_ep_page_${pIdx + 1}", seasonsListIndex)
                                                                    } else {
                                                                        true
                                                                    }
                                                                }
                                                            )
                                                            .onFocusChanged { if (it.isFocused) onRememberFocus(pageKey) }
                                                    )
                                                }
                                                repeat(pageCols - rowPages.size) {
                                                    Spacer(modifier = Modifier.weight(1f))
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                                val epCols = when {
                                    !isMobile && maxWidth >= 700.dp -> 3
                                    !isMobile -> 2
                                    maxWidth >= 460.dp -> 2
                                    else -> 1
                                }.coerceAtMost(pagedEpisodes.size.coerceAtLeast(1))
                                val epRows = pagedEpisodes.chunked(epCols)
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    epRows.forEachIndexed { rowIdx, rowEpisodes ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            rowEpisodes.forEachIndexed { colIdx, ep ->
                                                val localIdx = rowIdx * epCols + colIdx
                                                val globalIdx = episodePageStart + localIdx
                                                val epKey = "episode_${ep.id}_$globalIdx"
                                                val epDlKey = "${item.id}_${ep.id}"
                                                EpisodeCard(
                                                    episode = ep,
                                                    seriesTitle = displayTitle,
                                                    isLastWatched = historyEntry?.episodeId == ep.id,
                                                    showDownloadAction = isMobile,
                                                    isDownloading = epDlKey in activeDownloadKeys,
                                                    isDownloaded = epDlKey in completedDownloadKeys,
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .focusRequester(requesterFor(epKey))
                                                        .tvSafeDirectionalFocus(
                                                            enabled = !isMobile,
                                                            onUp = {
                                                                if (rowIdx > 0) {
                                                                    val upLocal = (rowIdx - 1) * epCols + colIdx
                                                                    val upEp = pagedEpisodes[upLocal]
                                                                    focusDetailTarget("episode_${upEp.id}_${episodePageStart + upLocal}", seasonsListIndex)
                                                                } else if (episodePageCount > 1) {
                                                                    focusDetailTarget("detail_ep_page_$safeEpisodePage", seasonsListIndex)
                                                                } else {
                                                                    focusDetailTarget("detail_season_$safeIndex", seasonsListIndex)
                                                                }
                                                            },
                                                            onDown = {
                                                                val nextEpRowStart = (rowIdx + 1) * epCols
                                                                when {
                                                                    nextEpRowStart <= pagedEpisodes.lastIndex -> {
                                                                        val downLocal = (nextEpRowStart + colIdx).coerceAtMost(pagedEpisodes.lastIndex)
                                                                        val downEp = pagedEpisodes[downLocal]
                                                                        focusDetailTarget("episode_${downEp.id}_${episodePageStart + downLocal}", seasonsListIndex)
                                                                    }
                                                                    relatedItems.isNotEmpty() ->
                                                                        focusDetailTarget("detail_related_${relatedItems.first().id}", relatedListIndex)
                                                                    else -> true
                                                                }
                                                            },
                                                            onLeft = {
                                                                if (colIdx > 0) {
                                                                    val leftLocal = localIdx - 1
                                                                    val leftEp = pagedEpisodes[leftLocal]
                                                                    focusDetailTarget("episode_${leftEp.id}_${episodePageStart + leftLocal}", seasonsListIndex)
                                                                } else {
                                                                    true
                                                                }
                                                            },
                                                            onRight = {
                                                                if (colIdx + 1 < rowEpisodes.size) {
                                                                    val rightLocal = localIdx + 1
                                                                    val rightEp = pagedEpisodes[rightLocal]
                                                                    focusDetailTarget("episode_${rightEp.id}_${episodePageStart + rightLocal}", seasonsListIndex)
                                                                } else {
                                                                    true
                                                                }
                                                            }
                                                        )
                                                        .onFocusChanged { if (it.isFocused) onRememberFocus(epKey) },
                                                    onClick = { onPlay(item, ep) },
                                                    onDownloadClick = { onOpenDownload(item, ep) }
                                                )
                                            }
                                            repeat(epCols - rowEpisodes.size) {
                                                Spacer(modifier = Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Related Titles
            if (relatedItems.isNotEmpty()) {
                item(key = "detail_related_section") {
                    val relatedRowState = rememberLazyListState()
                    val isRelatedSectionVisible by remember(listState) {
                        derivedStateOf {
                            listState.layoutInfo.visibleItemsInfo.any { it.key == "detail_related_section" }
                        }
                    }
                    val isOuterSettled by remember(listState) {
                        derivedStateOf { !listState.isScrollInProgress }
                    }
                    val visibleRelatedKeys by remember(relatedRowState) {
                        derivedStateOf {
                            relatedRowState.layoutInfo.visibleItemsInfo.mapTo(HashSet<Any>()) { it.key }
                        }
                    }
                    val isRelatedRowSettled by remember(relatedRowState) {
                        derivedStateOf { !relatedRowState.isScrollInProgress }
                    }
                    val relatedUpKey = when {
                        pagedEpisodes.isNotEmpty() -> {
                            val ep = pagedEpisodes.first()
                            "episode_${ep.id}_$episodePageStart"
                        }
                        item.seasons.isNotEmpty() && currentSeason != null -> "detail_season_$safeSeasonIndex"
                        else -> "detail_play_button"
                    }
                    val relatedUpScrollIndex = if (item.seasons.isNotEmpty() && currentSeason != null) {
                        seasonsListIndex
                    } else {
                        actionRowListIndex
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Títulos Relacionados",
                            style = MaterialTheme.typography.headlineSmall,
                            color = TextPrimary
                        )
                        LazyRow(
                            state = relatedRowState,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            itemsIndexed(relatedItems, key = { _, it -> it.id }) { relIdx, related ->
                                val relKey = "detail_related_${related.id}"
                                XuperPosterCard(
                                    item = related,
                                    onClick = { onSelectRelated(related) },
                                    width = 148.dp,
                                    isVisibleInViewport = isRelatedSectionVisible && (related.id in visibleRelatedKeys),
                                    isScrollSettled = isOuterSettled && isRelatedRowSettled,
                                    testTag = relKey,
                                    modifier = Modifier
                                        .focusRequester(requesterFor(relKey))
                                        .tvSafeDirectionalFocus(
                                            enabled = !isMobile,
                                            onUp = { focusDetailTarget(relatedUpKey, relatedUpScrollIndex) },
                                            onDown = { true },
                                            onLeft = if (relIdx == 0) ({ true }) else null,
                                            onRight = if (relIdx == relatedItems.lastIndex) ({ true }) else null
                                        )
                                        .onFocusChanged { if (it.isFocused) onRememberFocus(relKey) }
                                )
                            }
                        }
                    }
                }
            }
        }

        if (showAudioSubsModal) {
            val trackTargetKey = "${displayMediaItem.id}:${previewEpisode?.id.orEmpty()}"
            LaunchedEffect(showAudioSubsModal, trackTargetKey) {
                val hasExplicitMetadata = item.subtitleLanguages.isNotEmpty() && item.audioTracks.isNotEmpty()
                if (!hasExplicitMetadata && resolvedModalStreamKey != trackTargetKey) {
                    isResolvingModalTracks = true
                    val res = runCatching {
                        onResolvePreview(
                            displayMediaItem,
                            previewEpisode,
                            preferences.preferredResolutionHeight
                        )
                    }.getOrNull()
                    resolvedModalStream = res?.getOrNull()
                    resolvedModalStreamKey = trackTargetKey
                    isResolvingModalTracks = false
                }
            }
            val effectiveAudioTracks = remember(item.audioTracks, resolvedModalStream?.qualityVariants) {
                VodSubtitleSupport.mergeAudioLanguageOptions(
                    itemAudioTracks = item.audioTracks,
                    qualityVariants = resolvedModalStream?.qualityVariants.orEmpty(),
                    detectedAudioTracks = emptyList()
                )
            }
            val effectiveSubLanguages = remember(item.subtitleLanguages, resolvedModalStream?.subtitles) {
                VodSubtitleSupport.mergeSubtitleLanguageOptions(
                    itemLanguages = item.subtitleLanguages,
                    streamSubtitles = resolvedModalStream?.subtitles.orEmpty(),
                    tracks = androidx.media3.common.Tracks.EMPTY
                )
            }
            val effectiveDialogPreferences = remember(preferences, item.id) {
                preferences.effectivePreferencesForVod(item.id)
            }
            AudioAndSubtitlesDialog(
                item = displayMediaItem.copy(
                    audioTracks = effectiveAudioTracks,
                    subtitleLanguages = effectiveSubLanguages
                ),
                preferences = effectiveDialogPreferences,
                isLoadingTracks = isResolvingModalTracks,
                onUpdate = onUpdateAudioAndSubtitles,
                onClose = { showAudioSubsModal = false }
            )
        }
    }
}

private const val DETAIL_EPISODES_PAGE_SIZE = 12

@Composable
private fun SeasonSelectorCardButton(
    title: String,
    episodeCount: Int,
    isSelected: Boolean,
    isTv: Boolean,
    testTag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val bgColor = when {
        isFocused -> XuperCrimsonBright
        isSelected -> XuperCrimsonDark.copy(alpha = 0.88f)
        else -> CinemaSurfaceElevated
    }
    val borderColor = when {
        isFocused -> FocusRingWhite
        isSelected -> XuperGold
        else -> CinemaBorder
    }
    Surface(
        modifier = modifier
            .defaultMinSize(minHeight = if (isTv) 54.dp else 50.dp)
            .testTag(testTag)
            .onFocusChanged { isFocused = it.isFocused }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        shape = RoundedCornerShape(12.dp),
        color = bgColor,
        border = BorderStroke(
            width = if (isFocused) 2.5.dp else if (isSelected) 1.6.dp else 1.dp,
            color = borderColor
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (isSelected || isFocused) FontWeight.Bold else FontWeight.SemiBold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (episodeCount > 0) {
                    val word = if (episodeCount == 1) "episodio" else "episodios"
                    Text(
                        text = "$episodeCount $word",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isFocused) TextPrimary.copy(alpha = 0.9f) else if (isSelected) XuperGold else TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (isSelected) {
                Spacer(modifier = Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (isFocused) FocusRingWhite else XuperGold)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VodDetailMetaSummaryRow(
    year: Int,
    countryIsoCodes: List<String>,
    rating: Double,
    ratingText: String? = null,
    metaLine: String
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.align(Alignment.CenterVertically),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (year > 0) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    XuperCrimsonDark.copy(alpha = 0.85f),
                                    CinemaSurfaceElevated
                                )
                            )
                        )
                        .border(1.2.dp, XuperGold.copy(alpha = 0.85f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 3.dp)
                        .testTag("detail_year_badge")
                ) {
                    Text(
                        text = year.toString(),
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.8.sp
                        ),
                        color = XuperGold
                    )
                }
            }
            if (countryIsoCodes.isNotEmpty()) {
                CountryFlagsRow(isoCodes = countryIsoCodes)
            }
            if (rating > 0.0) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.Star,
                        contentDescription = null,
                        tint = XuperGold,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = ratingText ?: String.format(Locale.US, "%.1f", rating),
                        style = MaterialTheme.typography.titleMedium,
                        color = XuperGold,
                        modifier = Modifier.testTag("detail_imdb_rating")
                    )
                }
            }
        }
        if (metaLine.isNotEmpty()) {
            Text(
                text = metaLine,
                style = MaterialTheme.typography.titleSmall,
                color = TextSecondary,
                modifier = Modifier.align(Alignment.CenterVertically)
            )
        }
    }
}

@Composable
private fun EpisodeCard(
    episode: EpisodeItem,
    seriesTitle: String,
    isLastWatched: Boolean,
    showDownloadAction: Boolean = false,
    isDownloading: Boolean = false,
    isDownloaded: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onDownloadClick: () -> Unit = {}
) {
    var isFocused by remember { mutableStateOf(false) }
    val cleanEpisodeTitle = remember(episode.id, episode.title, seriesTitle, episode.episodeNumber) {
        M3uAndCatalogParser.cleanEpisodeTitle(
            rawEpisodeTitle = episode.title,
            seriesTitle = seriesTitle,
            episodeNumber = episode.episodeNumber
        )
    }
    val displayTitle = cleanEpisodeTitle.ifBlank { "Episodio ${episode.episodeNumber}" }
    val isGenericTitle = displayTitle.equals("Episodio ${episode.episodeNumber}", ignoreCase = true)
    val headerBadge = if (isGenericTitle) {
        "T${episode.seasonNumber} · E${episode.episodeNumber}"
    } else {
        "E${episode.episodeNumber}"
    }
    val formattedDuration = remember(episode.durationMinutes) {
        M3uAndCatalogParser.formatDurationHoursMinutes(episode.durationMinutes)
    }
    val cleanSynopsis = remember(episode.id, episode.synopsis, displayTitle, episode.episodeNumber) {
        val raw = episode.synopsis.trim()
        val trimmed = raw.trimEnd('.', ' ')
        when {
            raw.isBlank() -> ""
            trimmed.equals("Episodio ${episode.episodeNumber}", ignoreCase = true) -> ""
            trimmed.equals(displayTitle.trimEnd('.', ' '), ignoreCase = true) -> ""
            else -> raw
        }
    }
    Surface(
        modifier = modifier
            .defaultMinSize(minHeight = if (showDownloadAction) 108.dp else 116.dp)
            .testTag("episode_card_${episode.id}")
            .onFocusChanged { isFocused = it.isFocused }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        shape = RoundedCornerShape(14.dp),
        color = if (isFocused) XuperCrimsonDark.copy(alpha = 0.85f) else CinemaSurfaceElevated,
        border = BorderStroke(
            width = if (isFocused) 2.5.dp else if (isLastWatched) 1.5.dp else 1.dp,
            color = if (isFocused) FocusRingWhite else if (isLastWatched) XuperGold else CinemaBorder
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (isFocused) XuperCrimsonBright else CinemaSurfaceHigh)
                            .border(
                                1.dp,
                                if (isFocused) FocusRingWhite else XuperGold.copy(alpha = 0.65f),
                                RoundedCornerShape(6.dp)
                            )
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = headerBadge,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (isFocused) TextPrimary else XuperGold
                        )
                    }
                    if (isLastWatched) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(XuperGold.copy(alpha = 0.16f))
                                .border(1.dp, XuperGold.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "Visto",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = XuperGold
                            )
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (formattedDuration.isNotEmpty()) {
                        Text(
                            text = formattedDuration,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isFocused) TextPrimary.copy(alpha = 0.9f) else TextMuted
                        )
                    }
                    if (isFocused && !showDownloadAction) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(FocusRingWhite),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PlayArrow,
                                contentDescription = null,
                                tint = XuperCrimsonDark,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    if (showDownloadAction) {
                        IconButton(
                            onClick = onDownloadClick,
                            modifier = Modifier
                                .size(44.dp)
                                .testTag("episode_download_${episode.id}")
                        ) {
                            when {
                                isDownloading -> CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    color = XuperGold,
                                    strokeWidth = 2.5.dp
                                )
                                isDownloaded -> Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = "Descargado $displayTitle",
                                    tint = LiveEmerald,
                                    modifier = Modifier.size(22.dp)
                                )
                                else -> Icon(
                                    imageVector = Icons.Filled.Download,
                                    contentDescription = "Descargar $displayTitle",
                                    tint = XuperGold,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }
                }
            }
            Text(
                text = displayTitle,
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (cleanSynopsis.isNotBlank()) {
                Text(
                    text = cleanSynopsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isFocused) TextPrimary.copy(alpha = 0.85f) else TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun AudioAndSubtitlesDialog(
    item: MediaItem,
    preferences: UserPreferencesState,
    isLoadingTracks: Boolean = false,
    onUpdate: (
        audioLang: String?,
        subEnabled: Boolean?,
        subLang: String?,
        subSize: SubtitleSize?,
        subColor: SubtitleColor?,
        subBg: SubtitleBackground?
    ) -> Unit,
    onClose: () -> Unit
) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        AudioAndSubtitlesOverlay(
            item = item,
            preferences = preferences,
            isLoadingTracks = isLoadingTracks,
            onUpdate = onUpdate,
            onClose = onClose,
            modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
        )
    }
}

@Composable
fun AudioAndSubtitlesOverlay(
    item: MediaItem,
    preferences: UserPreferencesState,
    onUpdate: (
        audioLang: String?,
        subEnabled: Boolean?,
        subLang: String?,
        subSize: SubtitleSize?,
        subColor: SubtitleColor?,
        subBg: SubtitleBackground?
    ) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    isLoadingTracks: Boolean = false,
    onUserInteraction: () -> Unit = {}
) {
    val isMobile = BuildConfig.IS_MOBILE
    val closeFocusRequester = remember { FocusRequester() }
    val scrollState = rememberScrollState()
    LaunchedEffect(Unit) {
        if (!isMobile) {
            closeFocusRequester.requestFocusReliable()
        }
    }
    LaunchedEffect(scrollState.isScrollInProgress) {
        if (scrollState.isScrollInProgress) {
            onUserInteraction()
        }
    }

    BackHandler { onClose() }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(CinemaScrimDeep)
            .tvHandleBackPress(enabled = !isMobile) { onClose() }
            .pointerInput(Unit) {
                detectTapGestures { onClose() }
            }
            .padding(
                horizontal = if (isMobile) 12.dp else 32.dp,
                vertical = if (isMobile) 8.dp else 24.dp
            ),
        contentAlignment = Alignment.Center
    ) {
        val isLandscapeCompact = isMobile && maxHeight < 480.dp
        val cardMaxWidth = if (isMobile) {
            (maxWidth - 16.dp).coerceAtMost(640.dp)
        } else {
            (maxWidth * 0.84f).coerceAtMost(860.dp)
        }
        val cardMaxHeight = if (isLandscapeCompact) {
            (maxHeight - 8.dp).coerceAtLeast(220.dp)
        } else {
            maxHeight * 0.88f
        }

        Column(
            modifier = Modifier
                .widthIn(max = cardMaxWidth)
                .fillMaxWidth()
                .heightIn(max = cardMaxHeight)
                .clip(RoundedCornerShape(16.dp))
                .background(CinemaSurfaceElevated)
                .border(1.dp, CinemaBorder, RoundedCornerShape(16.dp))
                .trackModalTouchInteraction(onUserInteraction)
                .pointerInput(Unit) { detectTapGestures { } }
                .tvTrapFocusGroup()
                .padding(if (isLandscapeCompact) 14.dp else if (isMobile) 16.dp else 24.dp),
            verticalArrangement = Arrangement.spacedBy(if (isLandscapeCompact) 10.dp else 14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Ajustes · ${item.title}",
                    style = if (isLandscapeCompact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                    color = TextPrimary,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                )
                XuperTvPillButton(
                    text = "Listo",
                    icon = Icons.Filled.Close,
                    onClick = onClose,
                    testTag = "audio_subs_close_button",
                    fontSize = if (isLandscapeCompact) 12.sp else 13.sp,
                    contentPadding = PaddingValues(
                        horizontal = 12.dp,
                        vertical = if (isLandscapeCompact) 6.dp else 8.dp
                    ),
                    modifier = Modifier.focusRequester(closeFocusRequester)
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .fillMaxWidth()
                    .verticalScroll(scrollState),
                verticalArrangement = Arrangement.spacedBy(if (isLandscapeCompact) 10.dp else 12.dp)
            ) {
                if (item.audioTracks.isNotEmpty()) {
                    val selectedAudio = item.audioTracks.firstOrNull {
                        it.equals(preferences.audioLanguage, ignoreCase = true)
                    } ?: item.audioTracks.firstOrNull { opt ->
                        val pCode = VodSubtitleSupport.normalizeLanguageCode(preferences.audioLanguage)
                        pCode.isNotEmpty() && VodSubtitleSupport.normalizeLanguageCode(opt) == pCode
                    } ?: preferences.audioLanguage
                    OptionRow(
                        label = "Audio",
                        options = item.audioTracks,
                        selected = selectedAudio,
                        onSelect = { onUpdate(it, null, null, null, null, null) }
                    )
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Text(
                            text = "Audio",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextSecondary,
                            modifier = Modifier.width(if (isMobile) 100.dp else 116.dp)
                        )
                        Text(
                            text = if (isLoadingTracks) "Comprobando pistas disponibles…" else "Audio original del título",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                }

                val realSubLanguages = remember(item.subtitleLanguages) {
                    item.subtitleLanguages
                        .map { it.trim() }
                        .filter { it.isNotEmpty() && !it.equals("Desactivado", ignoreCase = true) }
                }
                if (realSubLanguages.isEmpty()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.testTag("audio_subs_unavailable")
                    ) {
                        Text(
                            text = "Subtítulos",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextSecondary,
                            modifier = Modifier.width(if (isMobile) 100.dp else 116.dp)
                        )
                        Text(
                            text = if (isLoadingTracks) {
                                "Comprobando subtítulos disponibles…"
                            } else {
                                "No hay subtítulos disponibles para este título"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                } else {
                    val subOptionsWithOff = remember(realSubLanguages, item.subtitleLanguages) {
                        if (item.subtitleLanguages.any { it.equals("Desactivado", ignoreCase = true) }) {
                            realSubLanguages + "Desactivado"
                        } else {
                            realSubLanguages + "Desactivado"
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Text(
                            text = "Subtítulos",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextSecondary,
                            modifier = Modifier.width(if (isMobile) 100.dp else 116.dp)
                        )
                        XuperTvPillButton(
                            text = if (preferences.subtitleEnabled) "Activado" else "Desactivado",
                            isSelected = preferences.subtitleEnabled,
                            onClick = {
                                val nextEnabled = !preferences.subtitleEnabled
                                val prefCode = VodSubtitleSupport.normalizeLanguageCode(preferences.subtitleLanguage)
                                val matchingRealLang = realSubLanguages.firstOrNull {
                                    it.equals(preferences.subtitleLanguage, ignoreCase = true)
                                } ?: realSubLanguages.firstOrNull {
                                    prefCode.isNotEmpty() && VodSubtitleSupport.normalizeLanguageCode(it) == prefCode
                                }
                                val nextLang = if (nextEnabled &&
                                    (preferences.subtitleLanguage.equals("Desactivado", ignoreCase = true) ||
                                        matchingRealLang == null)
                                ) {
                                    matchingRealLang ?: realSubLanguages.first()
                                } else {
                                    null
                                }
                                onUpdate(null, nextEnabled, nextLang, null, null, null)
                            },
                            testTag = "audio_subs_toggle"
                        )
                    }
                    val selectedSubLangOption = if (!preferences.subtitleEnabled) {
                        "Desactivado"
                    } else {
                        val prefCode = VodSubtitleSupport.normalizeLanguageCode(preferences.subtitleLanguage)
                        realSubLanguages.firstOrNull {
                            it.equals(preferences.subtitleLanguage, ignoreCase = true)
                        } ?: realSubLanguages.firstOrNull {
                            prefCode.isNotEmpty() && VodSubtitleSupport.normalizeLanguageCode(it) == prefCode
                        } ?: realSubLanguages.first()
                    }
                    OptionRow(
                        label = "Idioma Sub",
                        options = subOptionsWithOff,
                        selected = selectedSubLangOption,
                        onSelect = { chosen ->
                            if (chosen.equals("Desactivado", ignoreCase = true)) {
                                onUpdate(null, false, null, null, null, null)
                            } else {
                                onUpdate(null, true, chosen, null, null, null)
                            }
                        }
                    )
                    OptionRow(
                        label = "Tamaño",
                        options = SubtitleSize.entries.map { it.label },
                        selected = preferences.subtitleSize.label,
                        onSelect = { label ->
                            SubtitleSize.entries.find { it.label == label }?.let {
                                onUpdate(null, null, null, it, null, null)
                            }
                        }
                    )
                    OptionRow(
                        label = "Color",
                        options = SubtitleColor.entries.map { it.label },
                        selected = preferences.subtitleColor.label,
                        onSelect = { label ->
                            SubtitleColor.entries.find { it.label == label }?.let {
                                onUpdate(null, null, null, null, it, null)
                            }
                        }
                    )
                    OptionRow(
                        label = "Fondo",
                        options = SubtitleBackground.entries.map { it.label },
                        selected = preferences.subtitleBackground.label,
                        onSelect = { label ->
                            SubtitleBackground.entries.find { it.label == label }?.let {
                                onUpdate(null, null, null, null, null, it)
                            }
                        }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OptionRow(
    label: String,
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit
) {
    if (BuildConfig.IS_MOBILE) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                color = TextSecondary
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                options.forEach { opt ->
                    XuperTvPillButton(
                        text = opt,
                        isSelected = opt == selected,
                        onClick = { onSelect(opt) },
                        testTag = "opt_${label.hashCode()}_${opt.hashCode()}",
                        fontSize = 12.5.sp,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                color = TextSecondary,
                modifier = Modifier
                    .width(116.dp)
                    .padding(top = 8.dp)
            )
            FlowRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                options.forEach { opt ->
                    XuperTvPillButton(
                        text = opt,
                        isSelected = opt == selected,
                        onClick = { onSelect(opt) },
                        testTag = "opt_${label.hashCode()}_${opt.hashCode()}",
                        fontSize = 12.5.sp,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun SectionExplorerScreen(
    tab: HomeTab,
    initialRailTitle: String?,
    items: List<MediaItem>,
    pinnedRailItems: List<MediaItem> = emptyList(),
    isCompactScale: Boolean,
    gridState: LazyGridState = rememberLazyGridState(),
    lastFocusedKey: String? = null,
    focusRestoreNonce: Int = 0,
    onRememberFocus: (String) -> Unit = {},
    onFocusVodItem: (MediaItem) -> Unit = {},
    onBack: () -> Unit,
    onOpenDetail: (MediaItem) -> Unit
) {
    BackHandler { onBack() }

    val isMobile = BuildConfig.IS_MOBILE
    val sidePad = when {
        isMobile -> 16.dp
        isCompactScale -> 36.dp
        else -> 28.dp
    }
    val focusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    val backFocusRequester = remember { FocusRequester() }
    fun requesterFor(key: String): FocusRequester =
        focusRequesters.getOrPut(key) { FocusRequester() }

    val genres = remember(items) {
        listOf("Todos") + items.flatMap { it.genres }.distinct().sorted()
    }
    var selectedGenre by remember { mutableStateOf("Todos") }

    val filtered = remember(items, pinnedRailItems, selectedGenre, initialRailTitle, tab) {
        val base = if (initialRailTitle != null && selectedGenre == "Todos") {
            if (pinnedRailItems.isNotEmpty()) {
                pinnedRailItems
            } else {
                val matching = items.filter { item ->
                    item.effectiveRailNames.any { rn ->
                        rn == initialRailTitle ||
                            M3uAndCatalogParser.normalizePortalRailTitle(rn, tab) == initialRailTitle
                    }
                }
                matching.ifEmpty { items }
            }
        } else {
            items
        }
        if (selectedGenre == "Todos") base
        else items.filter { selectedGenre in it.genres }
    }

    val explorerScope = rememberCoroutineScope()
    val firstGenreRequester = remember { FocusRequester() }
    LaunchedEffect(focusRestoreNonce) {
        if (!isMobile) {
            if (focusRestoreNonce > 0 && !lastFocusedKey.isNullOrBlank()) {
                val targetId = lastFocusedKey.removePrefix("explorer_")
                val idx = filtered.indexOfFirst { it.id == targetId }
                if (idx >= 0 && gridState.layoutInfo.visibleItemsInfo.none { it.index == idx }) {
                    runCatching { gridState.scrollToItem(idx) }
                    withFrameNanos { }
                }
                val focused = requesterFor(lastFocusedKey).requestFocusReliable(maxAttempts = 6)
                if (!focused) {
                    backFocusRequester.requestFocusReliable()
                }
            } else if (filtered.isNotEmpty()) {
                val firstKey = "explorer_${filtered.first().id}"
                requesterFor(firstKey).requestFocusReliable()
            } else {
                backFocusRequester.requestFocusReliable()
            }
        }
    }

    fun focusExplorerGridIndex(targetIdx: Int): Boolean {
        if (targetIdx !in filtered.indices) return false
        val targetKey = "explorer_${filtered[targetIdx].id}"
        val immediate = runCatching {
            focusRequesters[targetKey]?.requestFocus()
            true
        }.getOrDefault(false)
        if (immediate) return true
        explorerScope.launch {
            runCatching { gridState.scrollToItem(targetIdx) }
            withFrameNanos { }
            requesterFor(targetKey).requestFocusReliable(maxAttempts = 6)
        }
        return true
    }

    val isSeasonalExplorer = LocalSeasonalPalette.current.isSeasonal
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(if (isSeasonalExplorer) Color.Transparent else CinemaBackground)
            .tvHandleBackPress(enabled = !isMobile) { onBack() }
            .padding(horizontal = sidePad, vertical = if (isMobile) 14.dp else 20.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            XuperTvPillButton(
                text = stringResource(R.string.action_back),
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                onClick = onBack,
                testTag = "explorer_back_button",
                modifier = Modifier
                    .focusRequester(backFocusRequester)
                    .tvSafeDirectionalFocus(
                        enabled = !isMobile,
                        onDown = {
                            runCatching {
                                firstGenreRequester.requestFocus()
                                true
                            }.getOrDefault(false)
                        }
                    )
            )
            Text(
                text = initialRailTitle ?: tab.label,
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary,
                modifier = Modifier.weight(1f, fill = false)
            )
            Text(
                text = "${filtered.size} títulos",
                style = MaterialTheme.typography.titleMedium,
                color = XuperGold
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(genres) { genre ->
                val isFirst = genre == genres.firstOrNull()
                XuperTvPillButton(
                    text = genre,
                    isSelected = genre == selectedGenre,
                    onClick = { selectedGenre = genre },
                    testTag = "explorer_genre_${genre.hashCode()}",
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier
                        .then(if (isFirst) Modifier.focusRequester(firstGenreRequester) else Modifier)
                        .tvSafeDirectionalFocus(
                            enabled = !isMobile,
                            onUp = {
                                runCatching {
                                    backFocusRequester.requestFocus()
                                    true
                                }.getOrDefault(false)
                            },
                            onDown = {
                                val firstVisIdx = gridState.layoutInfo.visibleItemsInfo.minByOrNull { it.index }?.index
                                    ?: gridState.firstVisibleItemIndex.coerceAtLeast(0)
                                focusExplorerGridIndex(firstVisIdx)
                            }
                        )
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        val visibleGridKeys by remember(gridState) {
            derivedStateOf {
                gridState.layoutInfo.visibleItemsInfo.mapTo(HashSet<Any>()) { it.key }
            }
        }
        val isGridSettled by remember(gridState) {
            derivedStateOf { !gridState.isScrollInProgress }
        }
        val explorerPrefetchCtx = LocalContext.current
        LaunchedEffect(filtered, gridState.firstVisibleItemIndex, isGridSettled) {
            if (!isGridSettled || filtered.isEmpty()) return@LaunchedEffect
            delay(110L)
            val loader = Coil.imageLoader(explorerPrefetchCtx)
            val isTv = !BuildConfig.IS_MOBILE
            val reqW = if (isTv) 210 else 280
            val reqH = if (isTv) 310 else 412
            val startIdx = (gridState.firstVisibleItemIndex + 6).coerceAtMost(filtered.lastIndex)
            val endIdx = (startIdx + 14).coerceAtMost(filtered.lastIndex)
            for (i in startIdx..endIdx) {
                val u = filtered[i].posterUrl.ifBlank { filtered[i].backdropUrl }
                if (u.startsWith("http", ignoreCase = true)) {
                    loader.enqueue(
                        ImageRequest.Builder(explorerPrefetchCtx)
                            .data(u)
                            .size(reqW, reqH)
                            .scale(Scale.FILL)
                            .precision(Precision.INEXACT)
                            .bitmapConfig(Bitmap.Config.RGB_565)
                            .allowHardware(true)
                            .build()
                    )
                }
            }
        }
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            val minCellWidth = if (isMobile) 108.dp else 152.dp
            val colCount = ((maxWidth + 12.dp) / (minCellWidth + 12.dp)).toInt().coerceAtLeast(1)
            val lastRowIndex = if (filtered.isEmpty()) 0 else filtered.lastIndex / colCount
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(colCount),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .focusGroup()
            ) {
                gridItemsIndexed(filtered, key = { _, it -> it.id }) { idx, item ->
                    val itemKey = "explorer_${item.id}"
                    val colIdx = idx % colCount
                    val rowIdx = idx / colCount
                    XuperPosterCard(
                        item = item,
                        onClick = { onOpenDetail(item) },
                        width = androidx.compose.ui.unit.Dp.Unspecified,
                        useGoldBorderOnFocus = true,
                        isVisibleInViewport = item.id in visibleGridKeys,
                        isScrollSettled = isGridSettled,
                        testTag = "explorer_card_${item.id}",
                        modifier = Modifier
                            .focusRequester(requesterFor(itemKey))
                            .onFocusChanged {
                                if (it.isFocused) {
                                    onRememberFocus(itemKey)
                                    onFocusVodItem(item)
                                }
                            }
                            .onPreviewKeyEvent { keyEvent ->
                                if (!isMobile && keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                    when (keyEvent.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_LEFT -> if (colIdx == 0) {
                                            return@onPreviewKeyEvent true
                                        }
                                        KeyEvent.KEYCODE_DPAD_RIGHT -> if (colIdx == colCount - 1 || idx == filtered.lastIndex) {
                                            return@onPreviewKeyEvent true
                                        }
                                        KeyEvent.KEYCODE_DPAD_UP -> {
                                            if (rowIdx == 0) {
                                                runCatching { firstGenreRequester.requestFocus() }
                                            } else {
                                                focusExplorerGridIndex((idx - colCount).coerceAtLeast(0))
                                            }
                                            return@onPreviewKeyEvent true
                                        }
                                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                                            if (rowIdx >= lastRowIndex) {
                                                return@onPreviewKeyEvent true
                                            }
                                            focusExplorerGridIndex((idx + colCount).coerceAtMost(filtered.lastIndex))
                                            return@onPreviewKeyEvent true
                                        }
                                    }
                                }
                                false
                            }
                    )
                }
            }
        }
    }
}
