package cu.mitvplus.raat.ui.screens

import android.graphics.Bitmap
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Tv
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
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import cu.mitvplus.raat.BuildConfig
import cu.mitvplus.raat.R
import cu.mitvplus.raat.data.M3uAndCatalogParser
import cu.mitvplus.raat.data.VodTranslator
import cu.mitvplus.raat.data.WatchHistoryHelper
import cu.mitvplus.raat.data.model.EpisodeItem
import cu.mitvplus.raat.data.model.HomeTab
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.ResolvedStream
import cu.mitvplus.raat.data.model.SeasonInfo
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
import cu.mitvplus.raat.ui.components.AppPosterCard
import cu.mitvplus.raat.ui.components.AppPillButton
import cu.mitvplus.raat.ui.components.rememberFocusRequesterMap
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
import cu.mitvplus.raat.ui.theme.AppCrimsonBright
import cu.mitvplus.raat.ui.theme.AppCrimsonDark
import cu.mitvplus.raat.ui.theme.AppGold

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
    activeDownloadProgress: Map<String, Float> = emptyMap(),
    completedDownloadKeys: Set<String> = emptySet(),
    onRememberFocus: (String) -> Unit = {},
    onBack: () -> Unit,
    onPlay: (MediaItem, EpisodeItem?) -> Unit,
    onOpenDownload: (MediaItem, EpisodeItem?) -> Unit = { _, _ -> },
    onCancelDownload: (MediaItem, EpisodeItem?) -> Unit = { _, _ -> },
    onReloadDetail: () -> Unit = {},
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
    var showSeasonEpisodePicker by remember(item.id) { mutableStateOf(false) }
    var pickerReturnFocusKey by remember(item.id) { mutableStateOf("detail_play_button") }
    var resolvedModalStream by remember(item.id) { mutableStateOf<ResolvedStream?>(null) }
    var resolvedModalStreamKey by remember(item.id) { mutableStateOf<String?>(null) }
    var isResolvingModalTracks by remember(item.id) { mutableStateOf(false) }
    val sidePad = when {
        isMobile -> 16.dp
        isCompactScale -> 40.dp
        else -> 30.dp
    }
    val focusRequesters = rememberFocusRequesterMap(item.id)
    val detailScope = rememberCoroutineScope()
    fun requesterFor(key: String): FocusRequester = focusRequesters.getOrCreate(key)

    val historyEntry: WatchHistoryEntry? = preferences.watchHistory[item.id]
    val resumeEpisode = remember(item, historyEntry) {
        WatchHistoryHelper.resolveResumeEpisode(item, historyEntry)
    }
    val hasResumeProgress = historyEntry != null && historyEntry.positionMs >= 3000L
    val hasResumeBanner = hasResumeProgress && (
        resumeEpisode != null ||
            !historyEntry.episodeId.isNullOrBlank() ||
            historyEntry.positionMs >= 3000L
        )
    val actionRowListIndex = if (hasResumeBanner) 2 else 1
    val relatedListIndex = actionRowListIndex + 1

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

    var imdbFacts by remember(item.id) {
        mutableStateOf<PosterRescueResolver.ImdbFactsMeta?>(null)
    }
    var imdbFactsSettled by remember(item.id) { mutableStateOf(false) }

    val fallbackSeasonForInit = item.seasons.firstOrNull()
    val rawTitle = item.title
    val rawSynopsis = item.synopsis.takeIf { it.isNotBlank() } ?: fallbackSeasonForInit?.synopsis.orEmpty()

    var translatedTitle by remember(item.id) { mutableStateOf(VodTranslator.peekCached(rawTitle)) }
    var translatedSynopsis by remember(item.id) { mutableStateOf(VodTranslator.peekCached(rawSynopsis)) }
    var translationSettled by remember(item.id) {
        val titleCached = VodTranslator.peekCached(rawTitle) != null
        val synopsisCached = VodTranslator.peekCached(rawSynopsis) != null
        mutableStateOf(!isLoadingDetail && titleCached && synopsisCached)
    }
    var backdropPrefetchSettled by remember(item.id) { mutableStateOf(false) }
    var loaderCapElapsed by remember(item.id) { mutableStateOf(false) }
    var entryLoaderDismissed by remember(item.id) { mutableStateOf(false) }

    val showDetailEntryLoader = !entryLoaderDismissed && !loaderCapElapsed

    LaunchedEffect(item.id, focusRestoreNonce, showDetailEntryLoader) {
        if (!isMobile && !showDetailEntryLoader) {
            if (focusRestoreNonce == 0) {
                runCatching { listState.scrollToItem(0) }
                if (!requesterFor("detail_preview_box").requestFocusReliable()) {
                    requesterFor("detail_back_button").requestFocusReliable()
                }
            } else {
                val restoredKey = when {
                    !lastFocusedKey.isNullOrBlank() && (
                        lastFocusedKey.startsWith("detail_season_") ||
                            lastFocusedKey.startsWith("episode_")
                        ) -> "detail_play_button"
                    !lastFocusedKey.isNullOrBlank() -> lastFocusedKey
                    else -> "detail_preview_box"
                }
                val target = requesterFor(restoredKey)
                var restored = target.requestFocusReliable(maxAttempts = 3)
                if (!restored) {
                    val scrollIdx = when {
                        restoredKey.startsWith("detail_related_") -> relatedListIndex
                        restoredKey == "detail_play_button" ||
                            restoredKey == "detail_explore_button" ||
                            restoredKey == "detail_audio_subs_button" -> actionRowListIndex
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

    var prevSeasonEpisodePicker by remember(item.id) { mutableStateOf(showSeasonEpisodePicker) }
    LaunchedEffect(item.id, showSeasonEpisodePicker) {
        if (!isMobile && prevSeasonEpisodePicker && !showSeasonEpisodePicker) {
            when (pickerReturnFocusKey) {
                "detail_preview_box" -> focusPreviewOrScrollTop()
                "detail_explore_button" -> focusDetailTarget("detail_explore_button", actionRowListIndex)
                else -> focusDetailTarget("detail_play_button", actionRowListIndex)
            }
        }
        prevSeasonEpisodePicker = showSeasonEpisodePicker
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
        imdbFactsSettled = true
    }

    LaunchedEffect(item.id, rawTitle, rawSynopsis, isLoadingDetail) {
        if (isLoadingDetail) return@LaunchedEffect
        val cachedTitle = VodTranslator.peekCached(rawTitle)
        val cachedSynopsis = VodTranslator.peekCached(rawSynopsis)
        if (cachedTitle != null && cachedSynopsis != null) {
            translatedTitle = cachedTitle
            translatedSynopsis = cachedSynopsis
            translationSettled = true
            return@LaunchedEffect
        }
        val translated = VodTranslator.translateDetail(
            originalTitle = rawTitle,
            originalSynopsis = rawSynopsis
        )
        translatedTitle = translated.title
        translatedSynopsis = translated.synopsis
        translationSettled = true
    }

    val fallbackSeason = item.seasons.firstOrNull()
    val displayTitle = translatedTitle?.takeIf { it.isNotBlank() } ?: rawTitle
    val displayYear = imdbFacts?.year?.takeIf { it in 1900..2100 }
        ?: item.year.takeIf { it > 1900 }
        ?: fallbackSeason?.year?.takeIf { it > 1900 }
        ?: 0
    val displayRating = imdbFacts?.liveImdbRating?.takeIf { it > 0.0 } ?: 0.0
    val displayRatingText = imdbFacts?.liveImdbRatingText?.takeIf { it.isNotBlank() }
    val displayDuration = item.durationMinutes.takeIf { it > 0 }
        ?: fallbackSeason?.durationMinutes?.takeIf { it > 0 }
        ?: fallbackSeason?.episodes?.firstOrNull { it.durationMinutes > 0 }?.durationMinutes
        ?: 0
    val displayDirector = item.director.takeIf { it.isNotBlank() } ?: fallbackSeason?.director.orEmpty()
    val displayGenres = item.genres.takeIf { it.isNotEmpty() } ?: fallbackSeason?.genres.orEmpty()
    val displayCast = item.cast.takeIf { it.isNotEmpty() } ?: fallbackSeason?.cast.orEmpty()
    val displaySynopsis = translatedSynopsis?.takeIf { it.isNotBlank() } ?: rawSynopsis
    val displayPosterUrl = item.posterUrl.takeIf { it.isNotBlank() } ?: fallbackSeason?.posterUrl.orEmpty()
    val displayBackdropUrl = item.backdropUrl.takeIf { it.isNotBlank() } ?: fallbackSeason?.backdropUrl.orEmpty()
    val displayLandscapeUrl = item.landscapeUrl.takeIf { it.isNotBlank() } ?: fallbackSeason?.landscapeUrl.orEmpty()
    val catalogCountry = item.country.takeIf { it.isNotBlank() } ?: fallbackSeason?.country.orEmpty()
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

    val context = LocalContext.current
    val targetBackdropForPrefetch = remember(displayBackdropUrl, displayPosterUrl) {
        displayBackdropUrl.ifBlank { displayPosterUrl }.trim()
    }
    LaunchedEffect(item.id, targetBackdropForPrefetch, previewArtworkSettled) {
        if (targetBackdropForPrefetch.isNotBlank()) {
            withContext(Dispatchers.IO) {
                runCatching {
                    Coil.imageLoader(context).execute(
                        ImageRequest.Builder(context)
                            .data(targetBackdropForPrefetch)
                            .build()
                    )
                }
            }
            backdropPrefetchSettled = true
        } else if (previewArtworkSettled) {
            backdropPrefetchSettled = true
        }
    }

    LaunchedEffect(item.id) {
        delay(4200L)
        loaderCapElapsed = true
    }

    val allDetailReady = !isLoadingDetail &&
        imdbFactsSettled &&
        previewArtworkSettled &&
        translationSettled &&
        backdropPrefetchSettled
    LaunchedEffect(item.id, allDetailReady, loaderCapElapsed) {
        if (allDetailReady || loaderCapElapsed) {
            entryLoaderDismissed = true
        }
    }

    val isSeriesContent = item.isSeriesLike || item.seasons.isNotEmpty()
    val previewEpisode = resumeEpisode ?: item.seasons.firstOrNull()?.episodes?.firstOrNull()
    val previewStartMs = if (hasResumeProgress &&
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

    val shouldOpenSeriesPicker = isSeriesContent && !hasResumeProgress
    val showExploreButton = isSeriesContent && hasResumeProgress
    val onPreviewBoxClick: () -> Unit = {
        if (shouldOpenSeriesPicker) {
            pickerReturnFocusKey = "detail_preview_box"
            showSeasonEpisodePicker = true
        } else {
            onPlay(item, previewEpisode)
        }
    }

    val handleDetailBack: () -> Unit = {
        when {
            showAudioSubsModal -> showAudioSubsModal = false
            showSeasonEpisodePicker -> showSeasonEpisodePicker = false
            else -> onBack()
        }
    }

    BackHandler { handleDetailBack() }

    val seasonalPalette = LocalSeasonalPalette.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CinemaBackground)
            .focusGroup()
            .tvHandleBackPress(enabled = !isMobile) { handleDetailBack() }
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
                val formattedDuration = remember(displayDuration, isSeriesContent) {
                    if (isSeriesContent) "" else M3uAndCatalogParser.formatDurationHoursMinutes(displayDuration)
                }
                val countryIsoCodes = remember(displayCountry) {
                    M3uAndCatalogParser.countryIsoCodesFromText(displayCountry)
                }
                val metaLine = remember(formattedDuration) {
                    formattedDuration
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
                        AppPillButton(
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
                            pausePlayback = showAudioSubsModal || showSeasonEpisodePicker || pausePreview,
                            previewArtwork = previewArtwork,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(16f / 9f)
                                .focusRequester(requesterFor("detail_preview_box"))
                                .onFocusChanged { if (it.isFocused) onRememberFocus("detail_preview_box") },
                            onResolvePreview = onResolvePreview,
                            onPlayFullscreen = onPreviewBoxClick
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

                        if (displayDirector.isNotBlank()) {
                            Text(
                                text = "Director: $displayDirector",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                modifier = Modifier.testTag("detail_director_text")
                            )
                        }

                        if (displayCast.isNotEmpty()) {
                            Text(
                                text = "Reparto: ${displayCast.joinToString(", ")}",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                modifier = Modifier.testTag("detail_cast_text")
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
                                AppPillButton(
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

                            if (displayDirector.isNotBlank()) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Director: $displayDirector",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary,
                                    modifier = Modifier.testTag("detail_director_text")
                                )
                            }

                            if (displayCast.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(if (displayDirector.isNotBlank()) 4.dp else 6.dp))
                                Text(
                                    text = "Reparto: ${displayCast.joinToString(", ")}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary,
                                    modifier = Modifier.testTag("detail_cast_text")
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
                            pausePlayback = showAudioSubsModal || showSeasonEpisodePicker || pausePreview,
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
                            onPlayFullscreen = onPreviewBoxClick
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
                            .border(1.dp, AppGold.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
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
                                tint = AppGold,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = resumeBannerText,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = AppGold
                            )
                        }
                        if (resumeProgressFraction > 0f) {
                            LinearProgressIndicator(
                                progress = { resumeProgressFraction },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(3.dp)),
                                color = AppCrimsonBright,
                                trackColor = CinemaVoid
                            )
                        }
                    }
                }
            }

            // Primary Action Row (Play -> opens Seasons/Episodes popup for series + Audio/Subs)
            item(key = "detail_actions_and_dropdowns") {
                val playButtonText = when {
                    shouldOpenSeriesPicker -> stringResource(R.string.action_play)
                    hasResumeProgress && resumeLabel.isNotEmpty() ->
                        "${stringResource(R.string.action_resume)} ($resumeLabel)"
                    else -> stringResource(R.string.action_play)
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AppPillButton(
                        text = playButtonText,
                        icon = Icons.Filled.PlayArrow,
                        isSelected = true,
                        onClick = {
                            if (shouldOpenSeriesPicker) {
                                pickerReturnFocusKey = "detail_play_button"
                                showSeasonEpisodePicker = true
                            } else {
                                onPlay(item, resumeEpisode)
                            }
                        },
                        testTag = "detail_play_button",
                        fontSize = 13.5.sp,
                        maxLines = 1,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        minHeight = 48.dp,
                        modifier = Modifier
                            .focusRequester(requesterFor("detail_play_button"))
                            .tvSafeDirectionalFocus(
                                enabled = !isMobile,
                                onUp = { focusPreviewOrScrollTop() },
                                onDown = {
                                    if (relatedItems.isNotEmpty()) {
                                        focusDetailTarget("detail_related_${relatedItems.first().id}", relatedListIndex)
                                    } else {
                                        true
                                    }
                                },
                                onLeft = { true },
                                onRight = {
                                    focusDetailTarget(
                                        if (showExploreButton) "detail_explore_button" else "detail_audio_subs_button",
                                        actionRowListIndex
                                    )
                                }
                            )
                            .onFocusChanged { if (it.isFocused) onRememberFocus("detail_play_button") }
                    )

                    if (showExploreButton) {
                        AppPillButton(
                            text = stringResource(R.string.action_explore),
                            icon = Icons.Filled.Tv,
                            isSelected = false,
                            onClick = {
                                pickerReturnFocusKey = "detail_explore_button"
                                showSeasonEpisodePicker = true
                            },
                            testTag = "detail_explore_button",
                            fontSize = 13.5.sp,
                            maxLines = 1,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                            minHeight = 48.dp,
                            modifier = Modifier
                                .focusRequester(requesterFor("detail_explore_button"))
                                .tvSafeDirectionalFocus(
                                    enabled = !isMobile,
                                    onUp = { focusPreviewOrScrollTop() },
                                    onDown = {
                                        if (relatedItems.isNotEmpty()) {
                                            focusDetailTarget("detail_related_${relatedItems.first().id}", relatedListIndex)
                                        } else {
                                            true
                                        }
                                    },
                                    onLeft = { focusDetailTarget("detail_play_button", actionRowListIndex) },
                                    onRight = { focusDetailTarget("detail_audio_subs_button", actionRowListIndex) }
                                )
                                .onFocusChanged { if (it.isFocused) onRememberFocus("detail_explore_button") }
                        )
                    }

                    if (isMobile && !isSeriesContent) {
                        val movieDlKey = "${item.id}_movie"
                        val isMovieDownloading = movieDlKey in activeDownloadKeys
                        val isMovieDownloaded = movieDlKey in completedDownloadKeys
                        val movieDlProgress = activeDownloadProgress[movieDlKey]
                        AppPillButton(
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
                            leadingContent = if (isMovieDownloading) {
                                {
                                    Box(
                                        modifier = Modifier.size(22.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (movieDlProgress != null && movieDlProgress > 0f) {
                                            CircularProgressIndicator(
                                                progress = { movieDlProgress.coerceIn(0f, 1f) },
                                                modifier = Modifier.size(22.dp),
                                                color = AppGold,
                                                strokeWidth = 2.2.dp
                                            )
                                        } else {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(22.dp),
                                                color = AppGold,
                                                strokeWidth = 2.2.dp
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.Filled.Close,
                                            contentDescription = "Cancelar descarga",
                                            tint = AppGold,
                                            modifier = Modifier.size(11.dp)
                                        )
                                    }
                                }
                            } else {
                                null
                            },
                            isGoldAccent = true,
                            onClick = {
                                if (isMovieDownloading) {
                                    onCancelDownload(item, null)
                                } else {
                                    onOpenDownload(item, null)
                                }
                            },
                            testTag = "detail_download_button",
                            fontSize = 13.sp,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            minHeight = 48.dp
                        )
                    }

                    AppPillButton(
                        text = stringResource(R.string.action_audio_subs),
                        icon = Icons.Filled.Subtitles,
                        onClick = { showAudioSubsModal = true },
                        testTag = "detail_audio_subs_button",
                        fontSize = 13.sp,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        minHeight = 48.dp,
                        modifier = Modifier
                            .focusRequester(requesterFor("detail_audio_subs_button"))
                            .tvSafeDirectionalFocus(
                                enabled = !isMobile,
                                onUp = { focusPreviewOrScrollTop() },
                                onDown = {
                                    if (relatedItems.isNotEmpty()) {
                                        focusDetailTarget("detail_related_${relatedItems.first().id}", relatedListIndex)
                                    } else {
                                        true
                                    }
                                },
                                onLeft = {
                                    focusDetailTarget(
                                        if (showExploreButton) "detail_explore_button" else "detail_play_button",
                                        actionRowListIndex
                                    )
                                },
                                onRight = { true }
                            )
                            .onFocusChanged { if (it.isFocused) onRememberFocus("detail_audio_subs_button") }
                    )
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
                                AppPosterCard(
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
                                            onUp = { focusDetailTarget("detail_play_button", actionRowListIndex) },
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

        if (showSeasonEpisodePicker) {
            SeasonEpisodePickerDialog(
                item = displayMediaItem,
                seasons = item.seasons,
                isLoadingSeasons = isLoadingDetail && item.seasons.isEmpty(),
                lastWatchedSeasonNumber = historyEntry?.seasonNumber,
                lastWatchedEpisodeId = historyEntry?.episodeId,
                activeDownloadKeys = activeDownloadKeys,
                completedDownloadKeys = completedDownloadKeys,
                onSelectEpisode = { episode ->
                    showSeasonEpisodePicker = false
                    onPlay(item, episode)
                },
                onDownloadEpisode = { episode ->
                    onOpenDownload(item, episode)
                },
                onCancelEpisodeDownload = { episode ->
                    onCancelDownload(item, episode)
                },
                onRetryLoadSeasons = onReloadDetail,
                onClose = { showSeasonEpisodePicker = false }
            )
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

        AnimatedVisibility(
            visible = showDetailEntryLoader,
            enter = EnterTransition.None,
            exit = fadeOut(animationSpec = tween(durationMillis = 260))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(CinemaBackground)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .testTag("vod_detail_entry_loader"),
                contentAlignment = Alignment.Center
            ) {
                if (displayBackdropUrl.isNotBlank() || displayPosterUrl.isNotBlank()) {
                    ResilientMediaImage(
                        item = displayMediaItem,
                        preferBackdrop = true,
                        highResBackdrop = true,
                        fullscreenBackdrop = true,
                        shouldLoadImage = true,
                        excludeRescueUrls = excludedBackdropUrls,
                        useSecondaryBackdropResolver = true,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(CinemaVoid.copy(alpha = 0.72f))
                    )
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    VodArtworkLoader(item = displayMediaItem)
                    Text(
                        text = "Cargando ficha…",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = TextSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun SeasonEpisodePickerDialog(
    item: MediaItem,
    seasons: List<SeasonInfo>,
    isLoadingSeasons: Boolean,
    lastWatchedSeasonNumber: Int?,
    lastWatchedEpisodeId: String?,
    activeDownloadKeys: Set<String>,
    completedDownloadKeys: Set<String>,
    onSelectEpisode: (EpisodeItem) -> Unit,
    onDownloadEpisode: (EpisodeItem) -> Unit,
    onCancelEpisodeDownload: (EpisodeItem) -> Unit = {},
    onRetryLoadSeasons: () -> Unit = {},
    onClose: () -> Unit
) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val isMobile = BuildConfig.IS_MOBILE
        var chosenSeasonIndex by remember(item.id) { mutableStateOf<Int?>(null) }
        var lastFocusedSeasonIdx by remember(item.id) { mutableIntStateOf(0) }
        val seasonListState = rememberLazyListState()
        val episodeListState = rememberLazyListState()
        val scope = rememberCoroutineScope()

        val closeRequester = remember { FocusRequester() }
        val backSeasonsRequester = remember { FocusRequester() }
        val seasonRequesters = remember(item.id) { mutableMapOf<Int, FocusRequester>() }
        val episodeRequesters = remember(item.id) { mutableMapOf<Int, FocusRequester>() }
        fun seasonRequester(index: Int): FocusRequester =
            seasonRequesters.getOrPut(index) { FocusRequester() }
        fun episodeRequester(index: Int): FocusRequester =
            episodeRequesters.getOrPut(index) { FocusRequester() }

        fun focusPickerRow(
            listState: LazyListState,
            targetIndex: Int,
            requester: FocusRequester
        ): Boolean {
            val isVisible = listState.layoutInfo.visibleItemsInfo.any { it.index == targetIndex }
            if (isVisible) {
                val immediate = runCatching {
                    requester.requestFocus()
                    true
                }.getOrDefault(false)
                if (immediate) return true
            }
            scope.launch {
                runCatching { listState.scrollToItem(targetIndex) }
                withFrameNanos { }
                requester.requestFocusReliable(maxAttempts = 6)
            }
            return true
        }

        val currentChosenSeason = chosenSeasonIndex?.let { idx ->
            seasons.getOrNull(idx)
        }

        val handlePopupBack: () -> Unit = {
            if (chosenSeasonIndex != null) {
                chosenSeasonIndex = null
            } else {
                onClose()
            }
        }

        val retrySeasonsRequester = remember { FocusRequester() }

        LaunchedEffect(item.id) {
            if (seasons.isEmpty() && !isLoadingSeasons) {
                onRetryLoadSeasons()
            }
        }

        LaunchedEffect(chosenSeasonIndex, seasons.size, isLoadingSeasons) {
            if (!isMobile) {
                if (chosenSeasonIndex == null) {
                    if (seasons.isNotEmpty()) {
                        val targetIdx = lastFocusedSeasonIdx.coerceIn(0, seasons.lastIndex)
                        runCatching { seasonListState.scrollToItem(targetIdx) }
                        withFrameNanos { }
                        seasonRequester(targetIdx).requestFocusReliable(maxAttempts = 6)
                    } else if (!isLoadingSeasons) {
                        retrySeasonsRequester.requestFocusReliable(maxAttempts = 4)
                    }
                } else {
                    val eps = currentChosenSeason?.episodes.orEmpty()
                    if (eps.isNotEmpty()) {
                        runCatching { episodeListState.scrollToItem(0) }
                        withFrameNanos { }
                        if (!episodeRequester(0).requestFocusReliable(maxAttempts = 6)) {
                            backSeasonsRequester.requestFocusReliable(maxAttempts = 4)
                        }
                    } else {
                        backSeasonsRequester.requestFocusReliable(maxAttempts = 4)
                    }
                }
            }
        }

        BackHandler { handlePopupBack() }

        BoxWithConstraints(
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .fillMaxSize()
                .background(CinemaScrimDeep)
                .tvHandleBackPress(enabled = !isMobile) { handlePopupBack() }
                .pointerInput(Unit) { detectTapGestures { onClose() } }
                .padding(
                    horizontal = if (isMobile) 14.dp else 40.dp,
                    vertical = if (isMobile) 14.dp else 28.dp
                ),
            contentAlignment = Alignment.Center
        ) {
            val cardMaxWidth = if (isMobile) {
                (maxWidth - 8.dp).coerceAtMost(560.dp)
            } else {
                (maxWidth * 0.72f).coerceAtMost(760.dp)
            }
            val cardMaxHeight = if (isMobile) {
                (maxHeight * 0.86f).coerceAtLeast(320.dp)
            } else {
                (maxHeight * 0.84f).coerceAtLeast(360.dp)
            }

            Column(
                modifier = Modifier
                    .widthIn(max = cardMaxWidth)
                    .fillMaxWidth()
                    .heightIn(max = cardMaxHeight)
                    .clip(RoundedCornerShape(20.dp))
                    .background(
                        Brush.verticalGradient(
                            listOf(CinemaSurfaceElevated, CinemaSurface)
                        )
                    )
                    .border(
                        width = 1.5.dp,
                        brush = Brush.horizontalGradient(
                            listOf(
                                AppGold.copy(alpha = 0.6f),
                                AppCrimsonBright.copy(alpha = 0.45f),
                                CinemaBorder
                            )
                        ),
                        shape = RoundedCornerShape(20.dp)
                    )
                    .pointerInput(Unit) { detectTapGestures { } }
                    .tvTrapFocusGroup()
                    .padding(if (isMobile) 16.dp else 24.dp)
                    .testTag("season_episode_picker_dialog"),
                verticalArrangement = Arrangement.spacedBy(if (isMobile) 12.dp else 16.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!isMobile || item.posterUrl.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .size(width = if (isMobile) 42.dp else 48.dp, height = if (isMobile) 60.dp else 68.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .border(1.dp, AppGold.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                        ) {
                            ResilientMediaImage(
                                item = item,
                                preferBackdrop = false,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = if (currentChosenSeason == null) {
                                "SELECCIONAR TEMPORADA"
                            } else {
                                "${currentChosenSeason.title.uppercase()} · ELIGE UN CAPÍTULO"
                            },
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 1.1.sp
                            ),
                            color = AppGold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = item.title,
                            style = if (isMobile) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val subtitleText = if (currentChosenSeason == null) {
                            val sWord = if (seasons.size == 1) "temporada disponible" else "temporadas disponibles"
                            "${seasons.size} $sWord"
                        } else {
                            val epCount = currentChosenSeason.episodes.size
                            val epWord = if (epCount == 1) "capítulo" else "capítulos"
                            "$epCount $epWord · Pulsa OK para reproducir"
                        }
                        Text(
                            text = subtitleText,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (currentChosenSeason != null) {
                            AppPillButton(
                                text = "Temporadas",
                                icon = Icons.AutoMirrored.Filled.ArrowBack,
                                onClick = { chosenSeasonIndex = null },
                                testTag = "picker_back_seasons_button",
                                fontSize = 12.5.sp,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .focusRequester(backSeasonsRequester)
                                    .tvSafeDirectionalFocus(
                                        enabled = !isMobile,
                                        onUp = { true },
                                        onLeft = { true },
                                        onRight = {
                                            if (isMobile) {
                                                runCatching {
                                                    closeRequester.requestFocus()
                                                    true
                                                }.getOrDefault(false)
                                            } else {
                                                true
                                            }
                                        },
                                        onDown = {
                                            val eps = currentChosenSeason.episodes
                                            if (eps.isNotEmpty()) {
                                                val firstVis = episodeListState.layoutInfo.visibleItemsInfo.minByOrNull { it.index }?.index
                                                    ?: 0
                                                val targetIdx = firstVis.coerceIn(0, eps.lastIndex)
                                                focusPickerRow(episodeListState, targetIdx, episodeRequester(targetIdx))
                                            } else {
                                                true
                                            }
                                        }
                                    )
                            )
                        }
                        if (isMobile) {
                            AppPillButton(
                                text = "Cerrar",
                                icon = Icons.Filled.Close,
                                onClick = onClose,
                                testTag = "picker_close_button",
                                fontSize = 12.5.sp,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .focusRequester(closeRequester)
                                    .tvSafeDirectionalFocus(
                                        enabled = !isMobile,
                                        onUp = { true },
                                        onRight = { true },
                                        onLeft = {
                                            if (currentChosenSeason != null) {
                                                runCatching {
                                                    backSeasonsRequester.requestFocus()
                                                    true
                                                }.getOrDefault(false)
                                            } else {
                                                true
                                            }
                                        },
                                        onDown = {
                                            if (currentChosenSeason == null && seasons.isNotEmpty()) {
                                                val firstVis = seasonListState.layoutInfo.visibleItemsInfo.minByOrNull { it.index }?.index
                                                    ?: 0
                                                val targetIdx = firstVis.coerceIn(0, seasons.lastIndex)
                                                focusPickerRow(seasonListState, targetIdx, seasonRequester(targetIdx))
                                            } else if (currentChosenSeason != null && currentChosenSeason.episodes.isNotEmpty()) {
                                                val firstVis = episodeListState.layoutInfo.visibleItemsInfo.minByOrNull { it.index }?.index
                                                    ?: 0
                                                val targetIdx = firstVis.coerceIn(0, currentChosenSeason.episodes.lastIndex)
                                                focusPickerRow(episodeListState, targetIdx, episodeRequester(targetIdx))
                                            } else {
                                                true
                                            }
                                        }
                                    )
                            )
                        }
                    }
                }

                // Subtle separator bar
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    AppGold.copy(alpha = 0.45f),
                                    CinemaBorder,
                                    Color.Transparent
                                )
                            )
                        )
                )

                // Step Content: Seasons -> Episodes
                AnimatedContent(
                    targetState = chosenSeasonIndex,
                    transitionSpec = {
                        val forward = targetState != null && initialState == null
                        (fadeIn(tween(220)) + slideInVertically(tween(220)) { if (forward) it / 8 else -it / 8 })
                            .togetherWith(
                                fadeOut(tween(150)) + slideOutVertically(tween(150)) { if (forward) -it / 10 else it / 10 }
                            )
                    },
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth(),
                    label = "season_episode_picker_step"
                ) { activeSeasonIdx ->
                    if (activeSeasonIdx == null) {
                        when {
                            isLoadingSeasons -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(180.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        CircularProgressIndicator(
                                            color = AppGold,
                                            modifier = Modifier.size(24.dp),
                                            strokeWidth = 2.5.dp
                                        )
                                        Text(
                                            text = "Cargando temporadas…",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = TextSecondary
                                        )
                                    }
                                }
                            }
                            seasons.isEmpty() -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(140.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Text(
                                            text = "No hay temporadas disponibles en este momento.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = TextSecondary
                                        )
                                        AppPillButton(
                                            text = stringResource(R.string.action_retry),
                                            onClick = onRetryLoadSeasons,
                                            testTag = "picker_retry_seasons_button",
                                            fontSize = 12.5.sp,
                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                            modifier = Modifier.focusRequester(retrySeasonsRequester)
                                        )
                                    }
                                }
                            }
                            else -> {
                                LazyColumn(
                                    state = seasonListState,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("picker_season_list"),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    itemsIndexed(
                                        seasons,
                                        key = { idx, s -> "${s.seasonNumber}_${s.title}_$idx" }
                                    ) { idx, season ->
                                        PickerSeasonCardRow(
                                            season = season,
                                            isLastWatched = lastWatchedSeasonNumber != null &&
                                                season.seasonNumber == lastWatchedSeasonNumber,
                                            testTag = "picker_season_$idx",
                                            modifier = Modifier
                                                .focusRequester(seasonRequester(idx))
                                                .onFocusChanged {
                                                    if (it.isFocused) {
                                                        lastFocusedSeasonIdx = idx
                                                    }
                                                }
                                                .tvSafeDirectionalFocus(
                                                    enabled = !isMobile,
                                                    onUp = {
                                                        if (idx > 0) {
                                                            focusPickerRow(seasonListState, idx - 1, seasonRequester(idx - 1))
                                                        } else if (isMobile) {
                                                            runCatching {
                                                                closeRequester.requestFocus()
                                                                true
                                                            }.getOrDefault(false)
                                                        } else {
                                                            true
                                                        }
                                                    },
                                                    onDown = {
                                                        if (idx < seasons.lastIndex) {
                                                            focusPickerRow(seasonListState, idx + 1, seasonRequester(idx + 1))
                                                        } else {
                                                            true
                                                        }
                                                    },
                                                    onLeft = { true },
                                                    onRight = { true }
                                                ),
                                            onClick = {
                                                lastFocusedSeasonIdx = idx
                                                chosenSeasonIndex = idx
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        val season = seasons.getOrNull(activeSeasonIdx)
                        val episodes = season?.episodes.orEmpty()
                        if (episodes.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(140.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Esta temporada aún no tiene capítulos disponibles.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary
                                )
                            }
                        } else {
                            LazyColumn(
                                state = episodeListState,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("picker_episode_list"),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                itemsIndexed(
                                    episodes,
                                    key = { idx, ep -> "${ep.id}_$idx" }
                                ) { idx, ep ->
                                    val epDlKey = "${item.id}_${ep.id}"
                                    DropdownEpisodeItemRow(
                                        episode = ep,
                                        seriesTitle = item.title,
                                        isSelected = false,
                                        isLastWatched = lastWatchedEpisodeId == ep.id,
                                        showDownloadAction = isMobile,
                                        isDownloading = epDlKey in activeDownloadKeys,
                                        isDownloaded = epDlKey in completedDownloadKeys,
                                        modifier = Modifier
                                            .focusRequester(episodeRequester(idx))
                                            .tvSafeDirectionalFocus(
                                                enabled = !isMobile,
                                                onUp = {
                                                    if (idx > 0) {
                                                        focusPickerRow(episodeListState, idx - 1, episodeRequester(idx - 1))
                                                    } else {
                                                        runCatching {
                                                            backSeasonsRequester.requestFocus()
                                                            true
                                                        }.getOrDefault(false)
                                                    }
                                                },
                                                onDown = {
                                                    if (idx < episodes.lastIndex) {
                                                        focusPickerRow(episodeListState, idx + 1, episodeRequester(idx + 1))
                                                    } else {
                                                        true
                                                    }
                                                },
                                                onLeft = { true },
                                                onRight = { true }
                                            ),
                                        onClick = { onSelectEpisode(ep) },
                                        onDownloadClick = {
                                            if (epDlKey in activeDownloadKeys) {
                                                onCancelEpisodeDownload(ep)
                                            } else {
                                                onDownloadEpisode(ep)
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PickerSeasonCardRow(
    season: SeasonInfo,
    isLastWatched: Boolean,
    testTag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val bgColor = if (isFocused) AppCrimsonBright else CinemaSurfaceHigh
    val borderColor = when {
        isFocused -> FocusRingWhite
        isLastWatched -> AppGold.copy(alpha = 0.7f)
        else -> CinemaBorder.copy(alpha = 0.8f)
    }
    val epCount = season.episodes.size
    val epWord = if (epCount == 1) "capítulo" else "capítulos"
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .testTag(testTag)
            .onFocusChanged { isFocused = it.isFocused }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        border = BorderStroke(
            width = if (isFocused) 2.5.dp else 1.dp,
            color = borderColor
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isFocused) FocusRingWhite else CinemaSurfaceElevated)
                    .border(
                        1.dp,
                        if (isFocused) FocusRingWhite else AppGold.copy(alpha = 0.55f),
                        RoundedCornerShape(10.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Tv,
                    contentDescription = null,
                    tint = if (isFocused) AppCrimsonDark else AppGold,
                    modifier = Modifier.size(19.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = season.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (isFocused) FontWeight.ExtraBold else FontWeight.SemiBold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (epCount > 0 || season.year > 1900) {
                    val details = listOfNotNull(
                        epCount.takeIf { it > 0 }?.let { "$it $epWord" },
                        season.year.takeIf { it > 1900 }?.toString()
                    ).joinToString(" · ")
                    Text(
                        text = details,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isFocused) TextPrimary.copy(alpha = 0.9f) else TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (isLastWatched) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (isFocused) FocusRingWhite.copy(alpha = 0.18f) else CinemaSurfaceElevated)
                        .border(
                            1.dp,
                            if (isFocused) FocusRingWhite else AppGold.copy(alpha = 0.65f),
                            RoundedCornerShape(20.dp)
                        )
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "Última vista",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (isFocused) FocusRingWhite else AppGold
                    )
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = if (isFocused) FocusRingWhite else TextSecondary,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun DropdownEpisodeItemRow(
    episode: EpisodeItem,
    seriesTitle: String,
    isSelected: Boolean,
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
    val displayTitle = cleanEpisodeTitle.ifBlank { "Capítulo ${episode.episodeNumber}" }
    val formattedDuration = remember(episode.durationMinutes) {
        M3uAndCatalogParser.formatDurationCompactHm(episode.durationMinutes)
    }
    val bgColor = when {
        isFocused -> AppCrimsonBright
        isSelected -> AppCrimsonDark.copy(alpha = 0.72f)
        else -> CinemaSurfaceHigh
    }
    val borderColor = when {
        isFocused -> FocusRingWhite
        isSelected || isLastWatched -> AppGold.copy(alpha = 0.75f)
        else -> CinemaBorder.copy(alpha = 0.7f)
    }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .testTag("episode_card_${episode.id}")
            .onFocusChanged { isFocused = it.isFocused }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        shape = RoundedCornerShape(12.dp),
        color = bgColor,
        border = BorderStroke(
            width = if (isFocused) 2.5.dp else if (isSelected || isLastWatched) 1.3.dp else 1.dp,
            color = borderColor
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isFocused) FocusRingWhite else CinemaSurfaceElevated)
                    .border(
                        1.dp,
                        if (isFocused) FocusRingWhite else AppGold.copy(alpha = 0.65f),
                        RoundedCornerShape(8.dp)
                    )
                    .padding(horizontal = 9.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "E${episode.episodeNumber}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (isFocused) AppCrimsonDark else AppGold
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = displayTitle,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (isFocused || isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (isLastWatched || formattedDuration.isNotEmpty()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isLastWatched) {
                            Text(
                                text = "Último visto",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (isFocused) FocusRingWhite else AppGold
                            )
                        }
                        if (formattedDuration.isNotEmpty()) {
                            Text(
                                text = formattedDuration,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isFocused) TextPrimary.copy(alpha = 0.88f) else TextMuted
                            )
                        }
                    }
                }
            }
            if (!showDownloadAction) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(if (isFocused) FocusRingWhite else CinemaSurfaceElevated),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = null,
                        tint = if (isFocused) AppCrimsonDark else AppGold,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
            if (showDownloadAction) {
                IconButton(
                    onClick = onDownloadClick,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("episode_download_${episode.id}")
                ) {
                    when {
                        isDownloading -> Box(
                            modifier = Modifier.size(28.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(26.dp),
                                color = AppGold,
                                strokeWidth = 2.4.dp
                            )
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Cancelar descarga $displayTitle",
                                tint = AppGold,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                        isDownloaded -> Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = "Descargado $displayTitle",
                            tint = LiveEmerald,
                            modifier = Modifier.size(20.dp)
                        )
                        else -> Icon(
                            imageVector = Icons.Filled.Download,
                            contentDescription = "Descargar $displayTitle",
                            tint = AppGold,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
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
                                    AppCrimsonDark.copy(alpha = 0.85f),
                                    CinemaSurfaceElevated
                                )
                            )
                        )
                        .border(1.2.dp, AppGold.copy(alpha = 0.85f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 3.dp)
                        .testTag("detail_year_badge")
                ) {
                    Text(
                        text = year.toString(),
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.8.sp
                        ),
                        color = AppGold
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
                        tint = AppGold,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = ratingText ?: String.format(Locale.US, "%.1f", rating),
                        style = MaterialTheme.typography.titleMedium,
                        color = AppGold,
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
    val firstContentFocusRequester = remember { FocusRequester() }
    val scrollState = rememberScrollState()
    LaunchedEffect(Unit) {
        if (!isMobile) {
            firstContentFocusRequester.requestFocusReliable(maxAttempts = 4)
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
                if (isMobile) {
                    AppPillButton(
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
                        firstOptionFocusRequester = firstContentFocusRequester,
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
                        AppPillButton(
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
                            testTag = "audio_subs_toggle",
                            modifier = if (item.audioTracks.isEmpty()) Modifier.focusRequester(firstContentFocusRequester) else Modifier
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
    firstOptionFocusRequester: FocusRequester? = null,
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
                options.forEachIndexed { idx, opt ->
                    AppPillButton(
                        text = opt,
                        isSelected = opt == selected,
                        onClick = { onSelect(opt) },
                        testTag = "opt_${label.hashCode()}_${opt.hashCode()}",
                        fontSize = 12.5.sp,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = if (idx == 0 && firstOptionFocusRequester != null) {
                            Modifier.focusRequester(firstOptionFocusRequester)
                        } else {
                            Modifier
                        }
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
                options.forEachIndexed { idx, opt ->
                    AppPillButton(
                        text = opt,
                        isSelected = opt == selected,
                        onClick = { onSelect(opt) },
                        testTag = "opt_${label.hashCode()}_${opt.hashCode()}",
                        fontSize = 12.5.sp,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = if (idx == 0 && firstOptionFocusRequester != null) {
                            Modifier.focusRequester(firstOptionFocusRequester)
                        } else {
                            Modifier
                        }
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
    val focusRequesters = rememberFocusRequesterMap()
    val backFocusRequester = remember { FocusRequester() }
    fun requesterFor(key: String): FocusRequester = focusRequesters.getOrCreate(key)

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
            AppPillButton(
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
                color = AppGold
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(genres, key = { it }) { genre ->
                val isFirst = genre == genres.firstOrNull()
                AppPillButton(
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
            val reqW = if (isTv) 176 else 216
            val reqH = if (isTv) 260 else 318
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
                    AppPosterCard(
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
