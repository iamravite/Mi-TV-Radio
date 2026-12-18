package cu.mitvplus.raat.ui.screens

import android.content.Context
import android.net.Uri
import android.view.KeyEvent
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Hd
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLivePlaybackSpeedControl
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.compose.ui.text.font.FontFamily
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.DefaultAudioTrackBufferSizeProvider
import androidx.media3.exoplayer.hls.DefaultHlsExtractorFactory
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistTracker
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.imageLoader
import cu.mitvplus.raat.BuildConfig
import cu.mitvplus.raat.R
import cu.mitvplus.raat.data.M3uAndCatalogParser
import cu.mitvplus.raat.data.WatchHistoryHelper
import cu.mitvplus.raat.data.model.AspectRatioMode
import cu.mitvplus.raat.data.model.DetectedAudioTrack
import cu.mitvplus.raat.data.model.DetectedVideoTrack
import cu.mitvplus.raat.data.model.EpisodeItem
import cu.mitvplus.raat.data.model.FavoriteSortOrder
import cu.mitvplus.raat.data.model.LiveChannel
import cu.mitvplus.raat.data.model.LiveChannelSubtitleOverride
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.ResolvedStream
import cu.mitvplus.raat.data.model.StreamQualityVariant
import cu.mitvplus.raat.data.model.SubtitleBackground
import cu.mitvplus.raat.data.model.SubtitleColor
import cu.mitvplus.raat.data.model.SubtitleSize
import cu.mitvplus.raat.data.model.UserPreferencesState
import cu.mitvplus.raat.data.portal.DnsXResolver
import cu.mitvplus.raat.data.portal.LiveDebugTelemetry
import cu.mitvplus.raat.data.portal.LiveHlsBufferInterceptor
import cu.mitvplus.raat.data.portal.LiveHlsPlaylistParserFactory
import cu.mitvplus.raat.data.portal.LiveResilientDataSourceFactory
import cu.mitvplus.raat.data.portal.VodMediaCache
import cu.mitvplus.raat.data.youtube.YouTubeChunkedRangeDataSourceFactory
import cu.mitvplus.raat.data.youtube.YouTubeDownloadFormat
import cu.mitvplus.raat.data.youtube.YouTubeStrategyHealth
import cu.mitvplus.raat.ui.PlayerTarget
import cu.mitvplus.raat.ui.components.SeasonalPlayerBottomBarEffect
import cu.mitvplus.raat.ui.components.TvKeyBackGuard
import cu.mitvplus.raat.ui.components.XuperIconButton
import cu.mitvplus.raat.ui.components.XuperTvPillButton
import cu.mitvplus.raat.ui.components.requestFocusReliable
import cu.mitvplus.raat.ui.components.tvTrapFocusGroup
import cu.mitvplus.raat.ui.theme.CinemaBorder
import cu.mitvplus.raat.ui.theme.CinemaScrimDark
import cu.mitvplus.raat.ui.theme.CinemaScrimDeep
import cu.mitvplus.raat.ui.theme.CinemaSurface
import cu.mitvplus.raat.ui.theme.CinemaSurfaceElevated
import cu.mitvplus.raat.ui.theme.CinemaVoid
import cu.mitvplus.raat.ui.theme.FocusRingWhite
import cu.mitvplus.raat.ui.theme.LiveEmerald
import cu.mitvplus.raat.ui.theme.LocalSeasonalPalette
import cu.mitvplus.raat.ui.theme.PureBlack
import cu.mitvplus.raat.ui.theme.SubtitleCyan
import cu.mitvplus.raat.ui.theme.SubtitleLime
import cu.mitvplus.raat.ui.theme.SubtitleYellow
import cu.mitvplus.raat.ui.theme.TextPrimary
import cu.mitvplus.raat.ui.theme.TextSecondary
import cu.mitvplus.raat.ui.theme.XuperCrimson
import cu.mitvplus.raat.ui.theme.XuperCrimsonBright
import cu.mitvplus.raat.ui.theme.XuperCrimsonDark
import cu.mitvplus.raat.ui.theme.XuperGold
import cu.mitvplus.raat.util.CubaTimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Fullscreen Media3 player host for Live TV & VOD playback.
 */
@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable
fun Media3PlayerHost(
    externalTarget: PlayerTarget,
    isCompactScale: Boolean,
    hydratedVodItem: MediaItem? = null,
    previousLiveChannel: LiveChannel? = null,
    allLiveChannels: List<LiveChannel>,
    isLiveFavoritesMode: Boolean,
    favoriteSortOrder: FavoriteSortOrder,
    preferences: UserPreferencesState,
    effectiveResolutionHeight: Int = preferences.preferredResolutionHeight,
    isMobileLandscape: Boolean = false,
    onToggleMobileOrientation: () -> Unit = {},
    onPlaybackBufferingChanged: (Boolean) -> Unit = {},
    onTargetChanged: (PlayerTarget) -> Unit,
    onClosePlayer: () -> Unit,
    onSaveVodProgress: (item: MediaItem, episode: EpisodeItem?, positionMs: Long, durationMs: Long) -> Unit,
    onRemoveVodProgress: (mediaId: String) -> Unit = {},
    onToggleLiveFavoritesMode: () -> Unit,
    onCycleFavoriteSortOrder: () -> Unit,
    onUpdateAspectRatio: (AspectRatioMode) -> Unit,
    onUpdatePreferredResolution: (Int) -> Unit,
    onUpdateChannelResolution: (String, Int) -> Unit = { _, _ -> },
    onUpdateChannelSubtitles: (
        channelId: String,
        subtitleEnabled: Boolean?,
        subtitleTrackId: String?,
        subtitleLanguage: String?,
        subtitleSize: cu.mitvplus.raat.data.model.SubtitleSize?,
        subtitleColor: SubtitleColor?,
        subtitleBackground: SubtitleBackground?
    ) -> Unit = { _, _, _, _, _, _, _ -> },
    onUpdateAudioAndSubs: (String?, Boolean?, String?, cu.mitvplus.raat.data.model.SubtitleSize?, SubtitleColor?, SubtitleBackground?) -> Unit,
    onUpdateVodAudioAndSubs: (
        mediaId: String,
        audioLanguage: String?,
        subtitleEnabled: Boolean?,
        subtitleLanguage: String?,
        subtitleSize: cu.mitvplus.raat.data.model.SubtitleSize?,
        subtitleColor: SubtitleColor?,
        subtitleBackground: SubtitleBackground?
    ) -> Unit = { _, audio, subEnabled, subLang, subSize, subColor, subBg ->
        onUpdateAudioAndSubs(audio, subEnabled, subLang, subSize, subColor, subBg)
    },
    onResolvePlayback: suspend (target: PlayerTarget, preferredHeight: Int, trackIndex: Int?, force: Boolean) -> Result<ResolvedStream>,
    onRecoverBlockedPlayback: (suspend (target: PlayerTarget, preferredHeight: Int, trackIndex: Int?) -> Result<ResolvedStream>)? = null,
    onResolveSeekableFallback: (suspend (target: PlayerTarget.Vod, excludedUrls: Set<String>) -> Result<ResolvedStream>)? = null,
    onToggleChannelFavorite: (String) -> Unit,
    onToggleMyList: (String) -> Unit = {},
    onPrewarmNextVodEpisode: (MediaItem, EpisodeItem) -> Unit = { _, _ -> },
    isYouTubeSubscribed: Boolean = false,
    onToggleYouTubeSubscribe: (channelId: String, handle: String, name: String, avatarUrl: String) -> Unit = { _, _, _, _ -> },
    onUpdateYouTubeVideoResolution: (mediaId: String, heightPx: Int) -> Unit = { _, _ -> },
    youtubeDownloadFormats: List<YouTubeDownloadFormat> = emptyList(),
    isLoadingYouTubeDownloadFormats: Boolean = false,
    youtubeDownloadFormatsError: String? = null,
    onOpenYouTubeDownloadFormats: (MediaItem) -> Unit = {},
    onStartYouTubeDownload: (MediaItem, YouTubeDownloadFormat) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val isMobile = BuildConfig.IS_MOBILE

    var activeTarget by remember { mutableStateOf(externalTarget) }
    val isLiveSession = activeTarget is PlayerTarget.Live
    val currentEffectivePref = when (val t = activeTarget) {
        is PlayerTarget.Live -> preferences.perChannelResolutionHeight[t.channel.id]
            ?: preferences.preferredResolutionHeight
        is PlayerTarget.Vod -> if (t.item.isYouTube) {
            effectiveResolutionHeight
        } else {
            preferences.preferredResolutionHeight
        }
    }
    var pendingExplicitPrefHeight by remember(activeTarget) { mutableStateOf<Int?>(null) }
    LaunchedEffect(currentEffectivePref) {
        pendingExplicitPrefHeight = null
    }
    val effectivePrefNow = pendingExplicitPrefHeight ?: currentEffectivePref
    var activeStreamOverrideUrl by remember(activeTarget) { mutableStateOf<String?>(null) }
    var activeAudioOverrideUrl by remember(activeTarget) { mutableStateOf<String?>(null) }
    var activeAudioOverrideHeaders by remember(activeTarget) { mutableStateOf<Map<String, String>?>(null) }
    var activeVariantHeaders by remember(activeTarget) { mutableStateOf<Map<String, String>?>(null) }
    var activeVariantLabel by remember(activeTarget) { mutableStateOf<String?>(null) }
    var selectedVariantIndex by remember(activeTarget) { mutableStateOf<Int?>(null) }
    var variantSelectionNonce by remember(activeTarget) { mutableIntStateOf(0) }
    var selectedVodTrackIndex by remember(activeTarget) { mutableStateOf<Int?>(null) }
    var selectedLiveVariantTrackIndex by remember(activeTarget) { mutableStateOf<Int?>(null) }
    var resolvedStream by remember(activeTarget) { mutableStateOf<ResolvedStream?>(null) }
    var streamResolvedAtMs by remember(activeTarget) { mutableLongStateOf(System.currentTimeMillis()) }
    var backupIndex by remember(activeTarget, selectedVodTrackIndex, selectedLiveVariantTrackIndex) { mutableIntStateOf(-1) }
    var liveFormatOverride by remember(activeTarget, selectedLiveVariantTrackIndex, backupIndex) { mutableIntStateOf(0) }
    var retryCounter by remember(activeTarget) { mutableIntStateOf(0) }
    var autoResetNextRetry by remember(activeTarget) { mutableStateOf(false) }
    var isResolvingStream by remember(activeTarget) { mutableStateOf(true) }
    var sponsorSkipEnabled by remember(activeTarget) { mutableStateOf(true) }
    var sponsorSkipBanner by remember(activeTarget) { mutableStateOf<String?>(null) }
    var lastSkippedSponsorUuid by remember(activeTarget) { mutableStateOf<String?>(null) }
    var showYouTubeDownloadModal by remember(activeTarget) { mutableStateOf(false) }
    var resumeSeekTargetMs by remember(activeTarget) {
        mutableLongStateOf((activeTarget as? PlayerTarget.Vod)?.startPositionMs ?: 0L)
    }
    var resumeSeekAttempts by remember(activeTarget) { mutableIntStateOf(0) }
    var isWaitingResumeSync by remember(activeTarget) {
        mutableStateOf((activeTarget as? PlayerTarget.Vod)?.startPositionMs?.let { it > 1000L } == true)
    }
    var isWaitingSeekSync by remember(activeTarget) { mutableStateOf(false) }
    var isWaitingLiveFrameSync by remember(activeTarget) { mutableStateOf(false) }
    var liveFrameSyncNonce by remember(activeTarget) { mutableIntStateOf(0) }
    var shouldResumePlayAfterSync by remember(activeTarget) { mutableStateOf(true) }
    var seekSyncNonce by remember(activeTarget) { mutableIntStateOf(0) }
    var seekDiscontinuitySeq by remember(activeTarget) { mutableIntStateOf(0) }
    var expectedSeekDiscontinuitySeq by remember(activeTarget) { mutableIntStateOf(0) }
    var expectResumeSeekDiscontinuity by remember(activeTarget) { mutableStateOf(false) }
    var renderedFirstFrameSeq by remember(activeTarget) { mutableIntStateOf(0) }
    var seekBaselineFirstFrameSeq by remember(activeTarget) { mutableIntStateOf(0) }
    var pendingVodSeekTargetMs by remember(activeTarget) { mutableLongStateOf(-1L) }
    var lastCommittedVodSeekTargetMs by remember(activeTarget) { mutableLongStateOf(-1L) }
    var vodSeekSnapRetryCount by remember(activeTarget) { mutableIntStateOf(0) }
    var bypassVodCache by remember(activeTarget) { mutableStateOf(false) }
    val unseekableVodUrls = remember(activeTarget) { mutableStateListOf<String>() }
    var seekableRescueAttempted by remember(activeTarget) { mutableStateOf(false) }
    var seekableRescuePendingTargetMs by remember(activeTarget) { mutableLongStateOf(-1L) }
    var seekableRescueNonce by remember(activeTarget) { mutableIntStateOf(0) }
    var isInPlaceAudioSwitch by remember(activeTarget) { mutableStateOf(false) }
    var audioSwitchNonce by remember(activeTarget) { mutableIntStateOf(0) }
    var isInPlaceVodSwitch by remember(activeTarget) { mutableStateOf(false) }
    var subtitleReloadNonce by remember(activeTarget) { mutableIntStateOf(0) }
    var tracksRevision by remember(activeTarget) { mutableIntStateOf(0) }
    var hasRenderedCurrentStreamFrame by remember(activeTarget) { mutableStateOf(false) }
    var playerInstanceNonce by remember(isLiveSession) { mutableIntStateOf(0) }
    var liveDecoderPossiblyWedged by remember { mutableStateOf(false) }
    var vodBaselineRenderedFrames by remember(activeTarget) { mutableIntStateOf(0) }
    var seekBaselineRenderedFrames by remember(activeTarget) { mutableIntStateOf(0) }
    var liveBaselineRenderedFrames by remember(activeTarget) { mutableIntStateOf(0) }
    var liveRebufferBaselineFrames by remember(activeTarget) { mutableIntStateOf(-1) }
    var lastUserVodSeekAtMs by remember(activeTarget) { mutableLongStateOf(0L) }
    var externalOverlaySubCues by remember(activeTarget) { mutableStateOf<List<ExternalSubtitleCue>>(emptyList()) }
    var activeExternalOverlayCueText by remember(activeTarget) { mutableStateOf("") }
    var vodEndedEventNonce by remember { mutableIntStateOf(0) }
    var endedVodPositionMs by remember { mutableLongStateOf(0L) }
    var endedVodRealDurationMs by remember { mutableLongStateOf(0L) }
    var lastHandledEndedInstanceKey by remember { mutableStateOf("") }
    var prematureEndReconnectedKey by remember { mutableStateOf("") }
    var prematureEndReconnectCount by remember(activeTarget) { mutableIntStateOf(0) }
    var lastAutoAdvanceKey by remember { mutableStateOf<String?>(null) }
    var lastAutoAdvanceAtMs by remember { mutableLongStateOf(0L) }
    var episodeLoadedAtMs by remember(activeTarget) { mutableLongStateOf(System.currentTimeMillis()) }
    var vodFreezeRecoveryCount by remember(activeTarget) { mutableIntStateOf(0) }
    val vodInteractiveSeekParams = remember { SeekParameters.EXACT }
    val lastObservedVodPosMsHolder = remember(activeTarget) { longArrayOf(0L) }

    val effectiveVodItem = remember(activeTarget, hydratedVodItem) {
        (activeTarget as? PlayerTarget.Vod)?.let { vod ->
            val h = hydratedVodItem
            if (h != null && h.id == vod.item.id) {
                vod.item.copy(
                    title = M3uAndCatalogParser.cleanVodProgramTitle(h.title.ifBlank { vod.item.title }),
                    posterUrl = h.posterUrl.ifBlank { vod.item.posterUrl },
                    backdropUrl = h.backdropUrl.ifBlank { vod.item.backdropUrl },
                    landscapeUrl = h.landscapeUrl.ifBlank { vod.item.landscapeUrl },
                    durationMinutes = vod.item.durationMinutes.takeIf { it > 0 } ?: h.durationMinutes,
                    seasons = if (vod.item.seasons.isEmpty()) h.seasons else vod.item.seasons,
                    portalType = h.portalType.ifBlank { vod.item.portalType },
                    synopsis = h.synopsis.ifBlank { vod.item.synopsis }
                )
            } else {
                vod.item.copy(title = M3uAndCatalogParser.cleanVodProgramTitle(vod.item.title))
            }
        }
    }

    val vodMetadataDurationMinutes = remember(activeTarget, effectiveVodItem) {
        when (val t = activeTarget) {
            is PlayerTarget.Vod -> {
                if (t.episode != null) {
                    t.episode.durationMinutes.coerceAtLeast(0)
                } else {
                    effectiveVodItem?.durationMinutes?.takeIf { it > 0 }
                        ?: t.item.durationMinutes.coerceAtLeast(0)
                }
            }
            is PlayerTarget.Live -> 0
        }
    }

    LaunchedEffect(activeTarget, effectiveVodItem) {
        val vodTarget = activeTarget as? PlayerTarget.Vod ?: return@LaunchedEffect
        val itemNow = effectiveVodItem ?: vodTarget.item
        val preloadUrl = itemNow.backdropUrl.trim().takeIf { it.isNotEmpty() }
            ?: itemNow.landscapeUrl.trim().takeIf { it.isNotEmpty() }
            ?: itemNow.posterUrl.trim().takeIf { it.isNotEmpty() }
            ?: vodTarget.episode?.thumbnailUrl?.trim().orEmpty()
        if (preloadUrl.isNotEmpty()) {
            context.imageLoader.enqueue(
                ImageRequest.Builder(context)
                    .data(preloadUrl)
                    .build()
            )
        }
    }

    val effectiveVodPrefs = remember(preferences, activeTarget) {
        (activeTarget as? PlayerTarget.Vod)?.let { vod ->
            preferences.effectivePreferencesForVod(vod.item.id)
        } ?: preferences
    }

    var pendingChannelSubOverride by remember(activeTarget, preferences.perChannelSubtitleOverrides) {
        mutableStateOf<LiveChannelSubtitleOverride?>(null)
    }
    val effectiveLiveChannelSub = when (val t = activeTarget) {
        is PlayerTarget.Live -> pendingChannelSubOverride ?: preferences.effectiveSubtitlesForChannel(t.channel.id)
        is PlayerTarget.Vod -> LiveChannelSubtitleOverride()
    }
    var pendingSubSize by remember(preferences.subtitleSize) {
        mutableStateOf<cu.mitvplus.raat.data.model.SubtitleSize?>(null)
    }
    var pendingSubColor by remember(preferences.subtitleColor) {
        mutableStateOf<SubtitleColor?>(null)
    }
    var pendingSubBg by remember(preferences.subtitleBackground) {
        mutableStateOf<SubtitleBackground?>(null)
    }
    val activeSubSize = pendingSubSize ?: effectiveVodPrefs.subtitleSize
    val activeSubColor = pendingSubColor ?: effectiveVodPrefs.subtitleColor
    val activeSubBg = pendingSubBg ?: effectiveVodPrefs.subtitleBackground

    var isBuffering by remember { mutableStateOf(true) }
    var isPlaying by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var currentPosMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember(activeTarget) {
        mutableLongStateOf(
            VodSubtitleSupport.resolveEffectiveVodDurationMs(0L, vodMetadataDurationMinutes)
        )
    }

    LaunchedEffect(activeTarget, vodMetadataDurationMinutes) {
        if (activeTarget is PlayerTarget.Vod && durationMs <= 0L && vodMetadataDurationMinutes > 0) {
            durationMs = VodSubtitleSupport.resolveEffectiveVodDurationMs(0L, vodMetadataDurationMinutes)
        }
    }

    // Notify ViewModel so heavy background M3U/portal network jobs pause while stream initializes
    LaunchedEffect(isBuffering, isResolvingStream, isWaitingResumeSync, isWaitingSeekSync, activeTarget) {
        onPlaybackBufferingChanged(isBuffering || isResolvingStream || isWaitingResumeSync || isWaitingSeekSync)
    }
    DisposableEffect(Unit) {
        onDispose { onPlaybackBufferingChanged(false) }
    }

    // Smooth debounced VOD scrubbing state (audio pauses during scrub, seeks only on final position)
    var isScrubbing by remember { mutableStateOf(false) }
    var isTouchDraggingSeekbar by remember { mutableStateOf(false) }
    var isKeyHoldingSeek by remember(activeTarget) { mutableStateOf(false) }
    var scrubFraction by remember { mutableFloatStateOf(0f) }
    var scrubTick by remember { mutableIntStateOf(0) }
    var pausedForScrub by remember { mutableStateOf(false) }

    var detectedVideoTracks by remember { mutableStateOf<List<DetectedVideoTrack>>(emptyList()) }
    var detectedAudioTracks by remember { mutableStateOf<List<DetectedAudioTrack>>(emptyList()) }
    var detectedLiveTextTracks by remember(activeTarget) { mutableStateOf<List<DetectedTextTrackOption>>(emptyList()) }
    var detectedVideoWidth by remember(activeTarget) { mutableIntStateOf(0) }
    var detectedVideoHeight by remember(activeTarget) { mutableIntStateOf(0) }
    var detectedVideoFps by remember(activeTarget) { mutableFloatStateOf(0f) }
    var detectedVideoCodec by remember(activeTarget) { mutableStateOf("") }
    var manualAutoSelected by remember(activeTarget) { mutableStateOf(currentEffectivePref == 0) }
    var userExplicitVideoOverride by remember(activeTarget) { mutableStateOf(false) }
    var userExplicitTrackKey by remember(activeTarget) { mutableStateOf<Pair<Int, Int>?>(null) }
    var userExplicitAudioOverride by remember(activeTarget) { mutableStateOf(false) }

    var showOsd by remember { mutableStateOf(true) }
    var showSilentVodSeekOverlay by remember(activeTarget) { mutableStateOf(false) }
    var silentVodSeekTick by remember(activeTarget) { mutableLongStateOf(0L) }
    var showLiveZapBanner by remember { mutableStateOf(false) }
    var liveZapBannerTick by remember { mutableLongStateOf(0L) }
    var showLiveBottomActions by remember(activeTarget) { mutableStateOf(false) }
    var showVodBottomActions by remember(activeTarget) { mutableStateOf(false) }
    var osdInteractionTick by remember { mutableLongStateOf(0L) }
    var hideAfterSeekCommit by remember(activeTarget) { mutableStateOf(false) }
    var showChannelDrawer by remember { mutableStateOf(false) }
    var activePopupInteractionTick by remember { mutableLongStateOf(0L) }
    var activePopupScrolling by remember { mutableStateOf(false) }
    var showEpisodesDrawer by remember { mutableStateOf(false) }
    var liveAutoRecoveryCount by remember(activeTarget) { mutableIntStateOf(0) }
    val networkChangeVersion by DnsXResolver.networkChangeVersion.collectAsStateWithLifecycle()
    var handledNetworkChangeVersion by remember { mutableLongStateOf(networkChangeVersion) }
    var showPlayerSettingsModal by remember { mutableStateOf(false) }
    var stageIsFocused by remember { mutableStateOf(false) }
    var suppressNextCenterActionUp by remember { mutableStateOf(false) }

    // Dedicated FocusRequesters per mode (prevents referencing unattached FocusRequesters on Live vs VOD)
    val stageFocusRequester = remember { FocusRequester() }
    val topPrimaryFocusRequester = remember { FocusRequester() }
    val vodPlayPauseFocusRequester = remember { FocusRequester() }
    val livePrimaryFocusRequester = remember { FocusRequester() }
    val episodesButtonFocusRequester = remember { FocusRequester() }
    val settingsButtonFocusRequester = remember { FocusRequester() }
    val errorRetryFocusRequester = remember { FocusRequester() }
    var pendingOsdFocusTarget by remember { mutableStateOf<String?>("primary") }

    val baseQualityVariants: List<StreamQualityVariant> = when (val t = activeTarget) {
        is PlayerTarget.Live -> t.channel.qualityVariants
        is PlayerTarget.Vod -> t.episode?.qualityVariants?.takeIf { it.isNotEmpty() } ?: t.item.qualityVariants
    }
    val qualityVariants: List<StreamQualityVariant> =
        resolvedStream?.qualityVariants?.takeIf { it.isNotEmpty() } ?: baseQualityVariants

    // Build resilient ExoPlayer tuned for Android 9 FireTV:
    // - Generous AudioTrack PCM buffer stabilizes FFmpeg software-audio clock so MediaCodecVideoRenderer never micro-stutters.
    // - VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF prevents FireOS 7 panel VSYNC hiccups.
    // - playerInstanceNonce allows recreating ExoPlayer/MediaCodec cleanly if a live hardware video decoder wedges.
    val bandwidthMeter = remember(isLiveSession, playerInstanceNonce) {
        DefaultBandwidthMeter.Builder(context)
            .setInitialBitrateEstimate(if (isLiveSession) 6_500_000L else 8_000_000L)
            .setResetOnNetworkTypeChange(true)
            .build()
    }
    val exoPlayer = remember(isLiveSession, playerInstanceNonce) {
        val loadControl = if (isLiveSession) {
            DefaultLoadControl.Builder()
                .setAllocator(DefaultAllocator(true, 64 * 1024))
                .setBufferDurationsMs(30_000, 75_000, 4_000, 8_000)
                .setTargetBufferBytes(C.LENGTH_UNSET)
                .setBackBuffer(15_000, false)
                .setPrioritizeTimeOverSizeThresholds(true)
                .build()
        } else {
            DefaultLoadControl.Builder()
                .setAllocator(DefaultAllocator(true, 64 * 1024))
                .setBufferDurationsMs(45_000, 300_000, 1_200, 2_500)
                .setTargetBufferBytes(C.LENGTH_UNSET)
                .setBackBuffer(120_000, true)
                .setPrioritizeTimeOverSizeThresholds(true)
                .build()
        }
        val renderersFactory = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(false)
                    .setEnableAudioTrackPlaybackParams(false)
                    .setAudioTrackBufferSizeProvider(
                        DefaultAudioTrackBufferSizeProvider.Builder()
                            .setMinPcmBufferDurationUs(250_000)
                            .setMaxPcmBufferDurationUs(650_000)
                            .setPcmBufferMultiplicationFactor(3)
                            .build()
                    )
                    .build()
            }
        }.apply {
            setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            setEnableAudioTrackPlaybackParams(false)
            setEnableDecoderFallback(true)
            setAllowedVideoJoiningTimeMs(2_500L)
        }
        val adaptiveFactory = if (isLiveSession) {
            AdaptiveTrackSelection.Factory(
                10_000, // minDurationForQualityIncreaseMs (avoid premature jumps on Starlink bursts)
                4_000,  // maxDurationForQualityDecreaseMs (step down quickly if throughput dips)
                16_000, // minDurationToRetainAfterDiscardMs
                0.65f   // bandwidthFraction (conservative headroom for Starlink Mini jitter)
            )
        } else {
            AdaptiveTrackSelection.Factory(
                6_000, // minDurationForQualityIncreaseMs
                3_500, // maxDurationForQualityDecreaseMs
                14_000, // minDurationToRetainAfterDiscardMs
                0.70f // bandwidthFraction
            )
        }
        val trackSelector = DefaultTrackSelector(context, adaptiveFactory).apply {
            setParameters(
                buildUponParameters()
                    .setAllowAudioMixedMimeTypeAdaptiveness(true)
                    .setAllowAudioMixedSampleRateAdaptiveness(true)
                    .setAllowAudioMixedChannelCountAdaptiveness(true)
                    .setAllowAudioMixedDecoderSupportAdaptiveness(true)
                    .setExceedAudioConstraintsIfNecessary(true)
                    .setExceedVideoConstraintsIfNecessary(true)
                    .setExceedRendererCapabilitiesIfNecessary(true)
                    .setAllowVideoMixedMimeTypeAdaptiveness(true)
                    .setTunnelingEnabled(false)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .setIgnoredTextSelectionFlags(
                        C.SELECTION_FLAG_DEFAULT or C.SELECTION_FLAG_FORCED or C.SELECTION_FLAG_AUTOSELECT
                    )
                    .setSelectUndeterminedTextLanguage(false)
            )
        }
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        ExoPlayer.Builder(context, renderersFactory)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .setBandwidthMeter(bandwidthMeter)
            .apply {
                if (isLiveSession) {
                    setLivePlaybackSpeedControl(
                        DefaultLivePlaybackSpeedControl.Builder()
                            .setFallbackMinPlaybackSpeed(1.0f)
                            .setFallbackMaxPlaybackSpeed(1.0f)
                            .setMinPossibleLiveOffsetSmoothingFactor(0.99f)
                            .setProportionalControlFactor(0.01f)
                            .build()
                    )
                }
            }
            .setAudioAttributes(audioAttributes, true)
            .build()
            .apply {
                videoChangeFrameRateStrategy = C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF
                playWhenReady = true
                val initialVodPrefs = (externalTarget as? PlayerTarget.Vod)?.let { vod ->
                    preferences.effectivePreferencesForVod(vod.item.id)
                } ?: preferences
                val allowVodText = externalTarget is PlayerTarget.Vod &&
                    initialVodPrefs.subtitleEnabled &&
                    !initialVodPrefs.subtitleLanguage.equals("Desactivado", ignoreCase = true)
                val initialLiveChannelSub = (externalTarget as? PlayerTarget.Live)?.let { live ->
                    preferences.effectiveSubtitlesForChannel(live.channel.id)
                }
                val allowLiveText = initialLiveChannelSub?.subtitleEnabled == true
                val allowAnyText = allowVodText || allowLiveText
                val disableTextAtStart = externalTarget is PlayerTarget.Live && !allowLiveText
                val paramsBuilder = trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, disableTextAtStart)
                    .setIgnoredTextSelectionFlags(
                        if (allowAnyText) 0
                        else C.SELECTION_FLAG_DEFAULT or C.SELECTION_FLAG_FORCED or C.SELECTION_FLAG_AUTOSELECT
                    )
                    .setSelectUndeterminedTextLanguage(allowAnyText)
                if (allowVodText) {
                    paramsBuilder.setPreferredTextLanguages(
                        *VodSubtitleSupport.preferredTextLanguagesFor(initialVodPrefs.subtitleLanguage).toTypedArray()
                    )
                } else if (allowLiveText) {
                    val liveLang = initialLiveChannelSub?.subtitleLanguage?.takeIf { it.isNotBlank() }
                    if (liveLang != null) {
                        paramsBuilder.setPreferredTextLanguages(
                            *VodSubtitleSupport.preferredTextLanguagesFor(liveLang).toTypedArray()
                        )
                    }
                }
                if (externalTarget is PlayerTarget.Vod && !externalTarget.item.isYouTube) {
                    val prefAudioLangs = VodSubtitleSupport.preferredAudioLanguagesFor(initialVodPrefs.audioLanguage)
                    if (prefAudioLangs.isNotEmpty()) {
                        paramsBuilder.setPreferredAudioLanguages(*prefAudioLangs.toTypedArray())
                    }
                } else {
                    paramsBuilder.setPreferredAudioLanguages()
                }
                if (effectiveResolutionHeight > 0) {
                    paramsBuilder.setMaxVideoSize(Int.MAX_VALUE, effectiveResolutionHeight + 40)
                }
                trackSelectionParameters = paramsBuilder.build()
            }
    }

    val latestTargetState by rememberUpdatedState(activeTarget)
    val latestEffectiveVodItem by rememberUpdatedState(effectiveVodItem)
    val latestVodMetadataDurationMinutes by rememberUpdatedState(vodMetadataDurationMinutes)
    val latestSaveVodProgress by rememberUpdatedState(onSaveVodProgress)
    val latestPreferences by rememberUpdatedState(effectiveVodPrefs)
    val latestLiveChannelSub by rememberUpdatedState(effectiveLiveChannelSub)
    val latestEffectivePrefHeight by rememberUpdatedState(effectivePrefNow)
    val latestManualAutoSelected by rememberUpdatedState(manualAutoSelected)
    val latestUserExplicitOverride by rememberUpdatedState(userExplicitVideoOverride)
    val latestUserExplicitTrackKey by rememberUpdatedState(userExplicitTrackKey)
    val latestUserExplicitAudioOverride by rememberUpdatedState(userExplicitAudioOverride)

    fun extractNormalizedVideo(tracks: Tracks): List<DetectedVideoTrack> {
        return VideoResolutionSupport.extractNormalizedVideoTracks(
            tracks = tracks,
            manualAutoSelected = latestManualAutoSelected,
            trackSelectionParameters = exoPlayer.trackSelectionParameters,
            userExplicitTrackKey = latestUserExplicitTrackKey,
            activeDecodedFormat = exoPlayer.videoFormat,
            preferredHeight = latestEffectivePrefHeight
        )
    }

    fun shouldSkipClobberingSavedVodBookmark(posMs: Long): Boolean {
        val vod = activeTarget as? PlayerTarget.Vod ?: return false
        return vod.startPositionMs > 30_000L &&
            lastUserVodSeekAtMs == 0L &&
            posMs < 25_000L &&
            (resumeSeekTargetMs > 1000L || !exoPlayer.isCurrentMediaItemSeekable || seekableRescuePendingTargetMs > 0L)
    }

    fun saveVodProgressSnapshot(
        targetPosMs: Long = exoPlayer.currentPosition.coerceAtLeast(0L),
        forceOnSeek: Boolean = false
    ) {
        val vod = activeTarget as? PlayerTarget.Vod ?: return
        if (vod.item.isYouTubeLive) return
        if (exoPlayer.playbackState == Player.STATE_ENDED && !forceOnSeek) return
        if (!forceOnSeek && shouldSkipClobberingSavedVodBookmark(targetPosMs)) return
        if ((forceOnSeek || resumeSeekTargetMs <= 1000L) && targetPosMs > 2000L) {
            val itemToSave = effectiveVodItem ?: vod.item
            val dur = VodSubtitleSupport.resolveEffectiveVodDurationMs(
                playerDurationMs = exoPlayer.duration,
                metadataDurationMinutes = vodMetadataDurationMinutes
            )
            val durMinutes = vod.episode?.durationMinutes?.takeIf { it > 0 } ?: itemToSave.durationMinutes
            if (WatchHistoryHelper.isCompletedPosition(targetPosMs, dur, durMinutes)) {
                onRemoveVodProgress(itemToSave.id)
            } else {
                onSaveVodProgress(itemToSave, vod.episode, targetPosMs, dur)
            }
        }
    }

    fun hardStopCurrentStream(closeLiveSockets: Boolean = activeTarget is PlayerTarget.Live) {
        runCatching {
            exoPlayer.playWhenReady = false
            exoPlayer.stop()
            exoPlayer.clearMediaItems()
        }
        resolvedStream = null
        isResolvingStream = false
        VodMediaCache.cancelLivePrefetch()
        LiveHlsBufferInterceptor.resetSession(cancelConnections = true)
        DnsXResolver.cancelPlaybackResolutionCalls()
        if (closeLiveSockets) {
            DnsXResolver.cancelAndCloseLiveStreamConnections()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            VodMediaCache.cancelLivePrefetch()
            LiveHlsBufferInterceptor.resetSession(cancelConnections = true)
            DnsXResolver.cancelPlaybackResolutionCalls()
            if (latestTargetState is PlayerTarget.Live) {
                DnsXResolver.cancelAndCloseLiveStreamConnections()
            }
        }
    }

    fun prepareVodAntiFreezeSync(isResume: Boolean, playAfterSync: Boolean = true) {
        shouldResumePlayAfterSync = playAfterSync
        vodBaselineRenderedFrames = exoPlayer.videoDecoderCounters?.renderedOutputBufferCount ?: 0
        seekBaselineRenderedFrames = vodBaselineRenderedFrames
        seekBaselineFirstFrameSeq = renderedFirstFrameSeq
        expectedSeekDiscontinuitySeq = seekDiscontinuitySeq
        expectResumeSeekDiscontinuity = isResume
        if (isResume) {
            hasRenderedCurrentStreamFrame = false
            isWaitingResumeSync = true
            isWaitingSeekSync = false
            seekSyncNonce += 1
            exoPlayer.volume = 0f
            exoPlayer.setSeekParameters(SeekParameters.EXACT)
        } else {
            isWaitingResumeSync = false
            isWaitingSeekSync = false
            exoPlayer.volume = 1f
            exoPlayer.setSeekParameters(vodInteractiveSeekParams)
        }
        exoPlayer.playWhenReady = playAfterSync
        isBuffering = true
    }

    fun closePlayerCleanly() {
        saveVodProgressSnapshot()
        val closingVod = activeTarget as? PlayerTarget.Vod
        if (closingVod != null && !closingVod.item.isYouTube && errorMessage != null) {
            val activeUrl = activeStreamOverrideUrl
                ?: resolvedStream?.backupUrls?.getOrNull(backupIndex)?.url
                ?: resolvedStream?.url
            if (!activeUrl.isNullOrBlank()) {
                VodMediaCache.markVodCdnHostDegraded(activeUrl)
            }
            VodMediaCache.invalidateResolvedStream(closingVod.item.id, closingVod.episode?.id)
            DnsXResolver.evictVodConnections()
        }
        hardStopCurrentStream()
        onClosePlayer()
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                val currentVod = latestTargetState as? PlayerTarget.Vod ?: return@LifecycleEventObserver
                val pos = runCatching { exoPlayer.currentPosition.coerceAtLeast(0L) }.getOrDefault(0L)
                val isSeekableNow = runCatching { exoPlayer.isCurrentMediaItemSeekable }.getOrDefault(true)
                val clobbersResume = currentVod.startPositionMs > 30_000L &&
                    lastUserVodSeekAtMs == 0L &&
                    pos < 25_000L &&
                    !isSeekableNow
                val playbackEndedNow = runCatching { exoPlayer.playbackState == Player.STATE_ENDED }.getOrDefault(false)
                if (!playbackEndedNow && !clobbersResume && resumeSeekTargetMs <= 1000L && pos > 2000L) {
                    val itemToSave = latestEffectiveVodItem ?: currentVod.item
                    val dur = VodSubtitleSupport.resolveEffectiveVodDurationMs(
                        playerDurationMs = runCatching { exoPlayer.duration }.getOrDefault(C.TIME_UNSET),
                        metadataDurationMinutes = latestVodMetadataDurationMinutes
                    )
                    latestSaveVodProgress(itemToSave, currentVod.episode, pos, dur)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(externalTarget) {
        if (activeTarget != externalTarget) {
            saveVodProgressSnapshot()
            hardStopCurrentStream(
                closeLiveSockets = activeTarget is PlayerTarget.Live || externalTarget is PlayerTarget.Live
            )
            if (externalTarget is PlayerTarget.Live) {
                VodMediaCache.prepareForLiveChannel(externalTarget.channel.id)
            }
            if (externalTarget is PlayerTarget.Live && liveDecoderPossiblyWedged) {
                liveDecoderPossiblyWedged = false
                playerInstanceNonce += 1
            }
            hasRenderedCurrentStreamFrame = false
            liveRebufferBaselineFrames = -1
            activeStreamOverrideUrl = null
            activeAudioOverrideUrl = null
            activeAudioOverrideHeaders = null
            activeVariantHeaders = null
            activeVariantLabel = null
            selectedVariantIndex = null
            variantSelectionNonce = 0
            selectedVodTrackIndex = null
            selectedLiveVariantTrackIndex = null
            liveFormatOverride = 0
            userExplicitVideoOverride = false
            userExplicitTrackKey = null
            pendingExplicitPrefHeight = null
            userExplicitAudioOverride = false
            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                .build()
            isScrubbing = false
            isTouchDraggingSeekbar = false
            isKeyHoldingSeek = false
            isWaitingSeekSync = false
            isWaitingLiveFrameSync = false
            expectResumeSeekDiscontinuity = false
            pendingVodSeekTargetMs = -1L
            lastCommittedVodSeekTargetMs = -1L
            vodSeekSnapRetryCount = 0
            prematureEndReconnectCount = 0
            bypassVodCache = false
            unseekableVodUrls.clear()
            seekableRescueAttempted = false
            seekableRescuePendingTargetMs = -1L
            seekableRescueNonce = 0
            isWaitingResumeSync = (externalTarget as? PlayerTarget.Vod)?.let { it.startPositionMs > 1000L } == true
            isInPlaceAudioSwitch = false
            isInPlaceVodSwitch = false
            subtitleReloadNonce = 0
            externalOverlaySubCues = emptyList()
            activeExternalOverlayCueText = ""
            pausedForScrub = false
            showChannelDrawer = false
            showEpisodesDrawer = false
            showPlayerSettingsModal = false
            activeTarget = externalTarget
        }
    }

    LaunchedEffect(activeTarget, effectivePrefNow, manualAutoSelected, exoPlayer) {
        val pref = effectivePrefNow
        val builder = exoPlayer.trackSelectionParameters.buildUpon()
        if (manualAutoSelected || pref <= 0) {
            userExplicitTrackKey = null
            builder.clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                .setMaxVideoSize(Int.MAX_VALUE, Int.MAX_VALUE)
            exoPlayer.trackSelectionParameters = builder.build()
            if (detectedVideoTracks.isNotEmpty()) {
                detectedVideoTracks = detectedVideoTracks.map { it.copy(isSelected = false) }
            }
        } else if (!userExplicitVideoOverride) {
            val currentTracks = exoPlayer.currentTracks
            val extracted = extractNormalizedVideo(currentTracks)
            val preferredTrack = if (extracted.size > 1) {
                pickPreferredAdaptiveTrack(extracted, pref)
            } else null
            if (preferredTrack != null && preferredTrack.groupIndex in currentTracks.groups.indices) {
                val mediaGroup = currentTracks.groups[preferredTrack.groupIndex].mediaTrackGroup
                builder.clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                    .setMaxVideoSize(Int.MAX_VALUE, pref + 40)
                    .addOverride(TrackSelectionOverride(mediaGroup, preferredTrack.trackIndex))
                exoPlayer.trackSelectionParameters = builder.build()
                userExplicitTrackKey = preferredTrack.groupIndex to preferredTrack.trackIndex
                detectedVideoTracks = extracted.map {
                    it.copy(isSelected = it.groupIndex == preferredTrack.groupIndex && it.trackIndex == preferredTrack.trackIndex)
                }
            } else {
                builder.clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                    .setMaxVideoSize(Int.MAX_VALUE, pref + 40)
                exoPlayer.trackSelectionParameters = builder.build()
            }
        }
    }

    // Apply VOD subtitle preferences OR per-channel Live TV CC/subtitle opt-in
    LaunchedEffect(
        activeTarget,
        effectiveVodPrefs.subtitleEnabled,
        effectiveVodPrefs.subtitleLanguage,
        effectiveLiveChannelSub,
        resolvedStream,
        tracksRevision,
        exoPlayer
    ) {
        VodSubtitleSupport.applyTrackSelection(
            player = exoPlayer,
            target = activeTarget,
            subtitleEnabled = effectiveVodPrefs.subtitleEnabled,
            subtitleLanguage = effectiveVodPrefs.subtitleLanguage,
            liveChannelSubtitleEnabled = effectiveLiveChannelSub.subtitleEnabled,
            liveChannelPreferredTrackId = effectiveLiveChannelSub.subtitleTrackId,
            liveChannelPreferredLanguage = effectiveLiveChannelSub.subtitleLanguage.orEmpty()
        )
    }

    // Load external .vtt/.srt subtitles in background if turned ON or switched mid-playback
    // without tearing down ExoPlayer's MediaSource (eliminates audio/video micro-drops).
    LaunchedEffect(
        activeTarget,
        resolvedStream,
        effectiveVodPrefs.subtitleEnabled,
        effectiveVodPrefs.subtitleLanguage,
        tracksRevision
    ) {
        val stream = resolvedStream
        if (activeTarget !is PlayerTarget.Vod ||
            stream == null ||
            stream.subtitles.isEmpty() ||
            !effectiveVodPrefs.subtitleEnabled ||
            effectiveVodPrefs.subtitleLanguage.equals("Desactivado", ignoreCase = true)
        ) {
            externalOverlaySubCues = emptyList()
            activeExternalOverlayCueText = ""
            return@LaunchedEffect
        }
        val targetCode = VodSubtitleSupport.normalizeLanguageCode(effectiveVodPrefs.subtitleLanguage)
        val hasLoadedNativeExternalSub = exoPlayer.currentTracks.groups.any { grp ->
            grp.type == C.TRACK_TYPE_TEXT && (0 until grp.length).any { idx ->
                val fmt = grp.getTrackFormat(idx)
                val fmtLang = VodSubtitleSupport.normalizeLanguageCode(fmt.language.orEmpty())
                val fmtLbl = VodSubtitleSupport.normalizeLanguageCode(fmt.label.orEmpty())
                fmt.id?.startsWith("vod_sub_") == true &&
                    (targetCode.isEmpty() || fmtLang == targetCode || fmtLbl == targetCode)
            }
        }
        if (hasLoadedNativeExternalSub) {
            externalOverlaySubCues = emptyList()
            activeExternalOverlayCueText = ""
            return@LaunchedEffect
        }
        val matchedSubTrack = stream.subtitles.firstOrNull { sub ->
            targetCode.isNotEmpty() && VodSubtitleSupport.normalizeLanguageCode(sub.language) == targetCode
        } ?: stream.subtitles.firstOrNull { it.url.isNotBlank() }
        if (matchedSubTrack == null) {
            externalOverlaySubCues = emptyList()
            activeExternalOverlayCueText = ""
            return@LaunchedEffect
        }
        val targetStreamUrl = activeStreamOverrideUrl ?: stream.url
        val targetHeaders = activeVariantHeaders ?: stream.headers
        val userAgent = targetHeaders.entries.firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
            ?: if (isMobile) "MiTVPlus-Movil/${BuildConfig.VERSION_NAME}" else "MiTVPlus-TV/${BuildConfig.VERSION_NAME}"
        val loadedCues = withContext(Dispatchers.IO) {
            VodSubtitleSupport.fetchExternalSubtitleCues(
                httpClient = DnsXResolver.portalOkHttpClient(),
                userAgent = userAgent,
                subTrack = matchedSubTrack,
                targetStreamUrl = targetStreamUrl,
                streamHeaders = targetHeaders
            )
        }
        externalOverlaySubCues = loadedCues
    }

    LaunchedEffect(
        externalOverlaySubCues,
        effectiveVodPrefs.subtitleEnabled,
        effectiveVodPrefs.subtitleLanguage,
        activeTarget,
        exoPlayer
    ) {
        if (activeTarget !is PlayerTarget.Vod ||
            externalOverlaySubCues.isEmpty() ||
            !effectiveVodPrefs.subtitleEnabled ||
            effectiveVodPrefs.subtitleLanguage.equals("Desactivado", ignoreCase = true)
        ) {
            activeExternalOverlayCueText = ""
            return@LaunchedEffect
        }
        while (true) {
            val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
            val cueText = VodSubtitleSupport.findCueTextAtPosition(externalOverlaySubCues, pos)
            if (activeExternalOverlayCueText != cueText) {
                activeExternalOverlayCueText = cueText
            }
            delay(120L)
        }
    }

    // Keep preferred audio language synced to the active VOD's own preference without leaking across titles
    LaunchedEffect(activeTarget, effectiveVodPrefs.audioLanguage, exoPlayer) {
        val paramsBuilder = exoPlayer.trackSelectionParameters.buildUpon()
        val activeVod = activeTarget as? PlayerTarget.Vod
        if (activeVod != null && !activeVod.item.isYouTube) {
            val prefAudioLangs = VodSubtitleSupport.preferredAudioLanguagesFor(effectiveVodPrefs.audioLanguage)
            paramsBuilder.setPreferredAudioLanguages(*prefAudioLangs.toTypedArray())
        } else {
            paramsBuilder.setPreferredAudioLanguages()
        }
        val nextParams = paramsBuilder.build()
        if (nextParams != exoPlayer.trackSelectionParameters) {
            exoPlayer.trackSelectionParameters = nextParams
        }
    }

    // Step 1: Dynamically resolve portal / TvPlus / MovieZone / direct URL & headers
    LaunchedEffect(activeTarget, selectedVodTrackIndex, retryCounter) {
        if (activeTarget is PlayerTarget.Live || retryCounter > 0) {
            LiveHlsBufferInterceptor.resetSession(cancelConnections = retryCounter > 0)
            if (activeTarget is PlayerTarget.Live && retryCounter > 0) {
                DnsXResolver.cancelAndCloseLiveStreamConnections()
            }
        }
        errorMessage = null
        isResolvingStream = true
        isBuffering = true
        resolvedStream = null
        backupIndex = -1
        detectedVideoTracks = emptyList()

        val resolvePrefHeight = currentEffectivePref
        val requestedTrackIdx = when (activeTarget) {
            is PlayerTarget.Vod -> selectedVodTrackIndex
            is PlayerTarget.Live -> if (retryCounter > 0) selectedLiveVariantTrackIndex else null
        }
        val shouldAutoReset = autoResetNextRetry
        autoResetNextRetry = false
        val resolveTimeoutMs = if ((activeTarget as? PlayerTarget.Vod)?.item?.isYouTube == true) 35_000L else 25_000L
        val result = withTimeoutOrNull(resolveTimeoutMs) {
            if (shouldAutoReset && onRecoverBlockedPlayback != null) {
                onRecoverBlockedPlayback(
                    activeTarget,
                    resolvePrefHeight,
                    requestedTrackIdx
                )
            } else {
                onResolvePlayback(
                    activeTarget,
                    resolvePrefHeight,
                    requestedTrackIdx,
                    retryCounter > 0
                )
            }
        } ?: Result.failure(Exception("Tiempo de espera agotado al conectar con el video."))
        result.fold(
            onSuccess = { stream ->
                var chosenIdx = stream.selectedTrackIndex.takeIf { it in stream.qualityVariants.indices } ?: 0
                val activeVodTarget = activeTarget as? PlayerTarget.Vod
                if (activeVodTarget != null &&
                    !activeVodTarget.item.isYouTube &&
                    activeStreamOverrideUrl == null &&
                    selectedVodTrackIndex == null &&
                    stream.qualityVariants.size > 1
                ) {
                    val prefAudio = effectiveVodPrefs.audioLanguage
                    val prefAudioCode = VodSubtitleSupport.normalizeLanguageCode(prefAudio)
                    val chosenAudioLabel = VodSubtitleSupport.formatAudioOptionLabel(
                        stream.qualityVariants.getOrNull(chosenIdx)?.audioInfo.orEmpty()
                    )
                    val chosenMatches = chosenAudioLabel.equals(prefAudio, ignoreCase = true) ||
                        (prefAudioCode.isNotEmpty() && VodSubtitleSupport.normalizeLanguageCode(chosenAudioLabel) == prefAudioCode)
                    if (!chosenMatches) {
                        val preferredVarIdx = stream.qualityVariants.indexOfFirst { v ->
                            val vLbl = VodSubtitleSupport.formatAudioOptionLabel(v.audioInfo)
                            vLbl.equals(prefAudio, ignoreCase = true) ||
                                v.label.contains(prefAudio, ignoreCase = true) ||
                                (prefAudioCode.isNotEmpty() && VodSubtitleSupport.normalizeLanguageCode(vLbl) == prefAudioCode)
                        }
                        if (preferredVarIdx >= 0 && stream.qualityVariants[preferredVarIdx].streamUrl.isNotBlank()) {
                            val prefVar = stream.qualityVariants[preferredVarIdx]
                            chosenIdx = preferredVarIdx
                            activeStreamOverrideUrl = prefVar.streamUrl
                            activeAudioOverrideUrl = prefVar.audioStreamUrl
                            activeAudioOverrideHeaders = prefVar.audioHeaders.takeIf { it.isNotEmpty() }
                            activeVariantHeaders = prefVar.headers.takeIf { it.isNotEmpty() }
                            activeVariantLabel = prefVar.label
                            selectedVariantIndex = preferredVarIdx
                        }
                    }
                }
                resolvedStream = stream
                streamResolvedAtMs = System.currentTimeMillis()
                isResolvingStream = false
                if (stream.qualityVariants.isNotEmpty()) {
                    if (selectedVariantIndex == null || activeStreamOverrideUrl == null) {
                        selectedVariantIndex = chosenIdx
                    }
                    if (activeAudioOverrideUrl == null) {
                        val chosenVar = stream.qualityVariants.getOrNull(selectedVariantIndex ?: chosenIdx)
                        activeAudioOverrideUrl = chosenVar?.audioStreamUrl
                        activeAudioOverrideHeaders = chosenVar?.audioHeaders?.takeIf { it.isNotEmpty() }
                    }
                    if (activeVariantLabel == null) {
                        activeVariantLabel = stream.qualityVariants[chosenIdx].label
                    }
                }
            },
            onFailure = { err ->
                if (err is CancellationException) throw err
                if (activeTarget is PlayerTarget.Live) {
                    LiveDebugTelemetry.recordLoadError(
                        kind = "PORTAL",
                        host = "resolveLive",
                        detail = err.message.orEmpty().ifBlank { err.javaClass.simpleName },
                        willRetry = false
                    )
                }
                isResolvingStream = false
                isBuffering = false
                isWaitingResumeSync = false
                isWaitingSeekSync = false
                pendingVodSeekTargetMs = -1L
                resumeSeekTargetMs = 0L
                exoPlayer.volume = 1f
                errorMessage = M3uAndCatalogParser.sanitizeUserErrorMessage(
                    err.message,
                    "No se pudo conectar con la señal. Verifica tu internet e inténtalo de nuevo."
                )
                showOsd = true
            }
        )
    }

    // Transparent seekable-stream rescue (e.g. MovieZone HLS .m3u8) when a Magis track lacks seek index/HTTP Range
    LaunchedEffect(seekableRescueNonce, activeTarget) {
        val vodTarget = activeTarget as? PlayerTarget.Vod ?: return@LaunchedEffect
        val pendingTargetMs = seekableRescuePendingTargetMs
        val resolver = onResolveSeekableFallback ?: return@LaunchedEffect
        if (seekableRescueNonce <= 0 || pendingTargetMs <= 0L) return@LaunchedEffect

        isResolvingStream = true
        isBuffering = true
        val rescueResult = withTimeoutOrNull(18_000L) {
            resolver(vodTarget, unseekableVodUrls.toSet())
        } ?: Result.failure(Exception("No se pudo cargar fuente alternativa."))

        val rescued = rescueResult.getOrNull()
        if (rescued != null && rescued.url.isNotBlank()) {
            seekableRescuePendingTargetMs = -1L
            resolvedStream = rescued
            streamResolvedAtMs = System.currentTimeMillis()
            activeStreamOverrideUrl = null
            activeVariantHeaders = null
            val chosenIdx = rescued.selectedTrackIndex.takeIf { it in rescued.qualityVariants.indices } ?: 0
            selectedVariantIndex = if (rescued.qualityVariants.isNotEmpty()) chosenIdx else null
            activeVariantLabel = rescued.qualityVariants.getOrNull(chosenIdx)?.label
            backupIndex = -1
            bypassVodCache = true
            vodSeekSnapRetryCount = 0
            resumeSeekAttempts = 0
            resumeSeekTargetMs = pendingTargetMs
            lastCommittedVodSeekTargetMs = pendingTargetMs
            currentPosMs = pendingTargetMs
            isResolvingStream = false
            prepareVodAntiFreezeSync(isResume = true, playAfterSync = true)
        } else {
            seekableRescuePendingTargetMs = -1L
            isResolvingStream = false
            isWaitingResumeSync = false
            isWaitingSeekSync = false
            pendingVodSeekTargetMs = -1L
            resumeSeekTargetMs = 0L
            lastCommittedVodSeekTargetMs = -1L
            exoPlayer.volume = 1f
            if (exoPlayer.playbackState == Player.STATE_READY) {
                isBuffering = false
            }
        }
    }

    // Step 2: Prepare MediaSource using dedicated OkHttpDataSource + VodMediaCache (SimpleCache)
    LaunchedEffect(resolvedStream, activeStreamOverrideUrl, variantSelectionNonce, subtitleReloadNonce, backupIndex, bypassVodCache, liveFormatOverride, exoPlayer) {
        val stream = resolvedStream ?: return@LaunchedEffect
        val chosenBackup = if (backupIndex >= 0) stream.backupUrls.getOrNull(backupIndex) else null
        val targetUrl = activeStreamOverrideUrl ?: chosenBackup?.url ?: stream.url
        val targetHeaders = activeVariantHeaders ?: chosenBackup?.headers ?: stream.headers
        if (targetUrl.isBlank()) return@LaunchedEffect

        (activeTarget as? PlayerTarget.Live)?.let { liveTarget ->
            VodMediaCache.cancelLivePrefetch()
            LiveHlsBufferInterceptor.resetSession(cancelConnections = retryCounter > 0)
            LiveDebugTelemetry.reset(
                "${liveTarget.channel.name} bk=$backupIndex retry=$retryCounter"
            )
        }
        errorMessage = null
        isBuffering = true
        detectedVideoWidth = 0
        detectedVideoHeight = 0
        detectedVideoFps = 0f
        detectedVideoCodec = ""
        detectedVideoTracks = emptyList()
        detectedAudioTracks = emptyList()
        detectedLiveTextTracks = emptyList()
        if (!userExplicitVideoOverride || !userExplicitAudioOverride) {
            val resetBuilder = exoPlayer.trackSelectionParameters.buildUpon()
            if (!userExplicitVideoOverride) {
                userExplicitTrackKey = null
                val prefCap = effectivePrefNow
                resetBuilder.clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                    .setMaxVideoSize(
                        Int.MAX_VALUE,
                        if (manualAutoSelected || prefCap <= 0) Int.MAX_VALUE else prefCap + 40
                    )
            }
            if (!userExplicitAudioOverride) {
                resetBuilder.clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                val activeVodForReset = activeTarget as? PlayerTarget.Vod
                val prefAudioLangs = if (activeVodForReset != null && !activeVodForReset.item.isYouTube) {
                    VodSubtitleSupport.preferredAudioLanguagesFor(effectiveVodPrefs.audioLanguage)
                } else {
                    emptyList()
                }
                resetBuilder.setPreferredAudioLanguages(*prefAudioLangs.toTypedArray())
            }
            exoPlayer.trackSelectionParameters = resetBuilder.build()
        }

        val isYouTubeVodTarget = (activeTarget as? PlayerTarget.Vod)?.item?.isYouTube == true ||
            YouTubeStrategyHealth.isYouTubeProgressiveCdnUrl(targetUrl)
        val httpClient = when {
            activeTarget is PlayerTarget.Live -> DnsXResolver.playerStreamOkHttpClient()
            isYouTubeVodTarget -> DnsXResolver.youtubeVodStreamOkHttpClient()
            else -> DnsXResolver.playerVodStreamOkHttpClient()
        }
        val streamUserAgent = targetHeaders.entries.firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
            ?: if (isMobile) "MiTVPlus-Movil/${BuildConfig.VERSION_NAME}" else "MiTVPlus-TV/${BuildConfig.VERSION_NAME}"
        val rawHttpDataSourceFactory = OkHttpDataSource.Factory(httpClient).apply {
            setUserAgent(streamUserAgent)
            setTransferListener(bandwidthMeter)
            if (targetHeaders.isNotEmpty()) {
                setDefaultRequestProperties(targetHeaders)
            }
        }
        val activeVariantForMedia = selectedVariantIndex?.let { stream.qualityVariants.getOrNull(it) }
        val baseLooksLikeHls = (activeVariantForMedia?.isHls == true) ||
            stream.mimeType?.contains("mpegurl", ignoreCase = true) == true ||
            targetUrl.contains(".m3u8", ignoreCase = true) ||
            Regex("""(?:format=m3u8|type=m3u8|/m3u8(?:/|$|\?))""", RegexOption.IGNORE_CASE).containsMatchIn(targetUrl)
        val looksLikeHls = when {
            activeTarget is PlayerTarget.Live && liveFormatOverride == 1 -> true
            activeTarget is PlayerTarget.Live && liveFormatOverride == 2 -> false
            else -> baseLooksLikeHls
        }
        val isYouTubeProgressive = !looksLikeHls && isYouTubeVodTarget
        val httpDataSourceFactory: DataSource.Factory = if (isYouTubeProgressive) {
            YouTubeChunkedRangeDataSourceFactory(rawHttpDataSourceFactory)
        } else {
            rawHttpDataSourceFactory
        }
        val activeMirrorsForVod = if (activeTarget is PlayerTarget.Vod &&
            !isYouTubeVodTarget &&
            activeStreamOverrideUrl == null
        ) {
            if (backupIndex < 0) stream.backupUrls else stream.backupUrls.drop(backupIndex + 1)
        } else {
            emptyList()
        }
        val activeMirrorsForLive = if (activeTarget is PlayerTarget.Live &&
            !isYouTubeVodTarget &&
            activeStreamOverrideUrl == null
        ) {
            if (backupIndex < 0) stream.backupUrls else stream.backupUrls.drop(backupIndex + 1)
        } else {
            emptyList()
        }
        val dataSourceFactory = if (activeTarget is PlayerTarget.Vod) {
            VodMediaCache.buildVodDataSourceFactory(
                context = context,
                httpDataSourceFactory = httpDataSourceFactory,
                targetUrl = targetUrl,
                isHls = looksLikeHls,
                bypassCache = bypassVodCache,
                targetHeaders = targetHeaders,
                backupMirrors = activeMirrorsForVod,
                resilientHttpClient = httpClient,
                userAgent = streamUserAgent,
                transferListener = bandwidthMeter
            )
        } else if (!isYouTubeVodTarget &&
            (targetUrl.startsWith("http://", ignoreCase = true) ||
                targetUrl.startsWith("https://", ignoreCase = true))
        ) {
            VodMediaCache.buildLiveDataSourceFactory(
                context = context,
                rawHttpDataSourceFactory = rawHttpDataSourceFactory,
                fallbackFactory = httpDataSourceFactory,
                targetUrl = targetUrl,
                isHls = looksLikeHls,
                targetHeaders = targetHeaders,
                backupMirrors = activeMirrorsForLive,
                resilientHttpClient = httpClient,
                userAgent = streamUserAgent,
                transferListener = bandwidthMeter
            )
        } else {
            DefaultDataSource.Factory(context, httpDataSourceFactory)
        }
        val mediaItemBuilder = Media3Item.Builder().setUri(targetUrl)
        val inferredMime = if (looksLikeHls) MimeTypes.APPLICATION_M3U8 else null
        if (inferredMime != null) {
            mediaItemBuilder.setMimeType(inferredMime)
        }
        if (activeTarget is PlayerTarget.Live) {
            mediaItemBuilder.setLiveConfiguration(
                Media3Item.LiveConfiguration.Builder()
                    .setTargetOffsetMs(15_000L)
                    .setMinOffsetMs(10_000L)
                    .setMaxOffsetMs(60_000L)
                    .setMinPlaybackSpeed(1.0f)
                    .setMaxPlaybackSpeed(1.0f)
                    .build()
            )
        }
        val vodSubConfigs = if (activeTarget is PlayerTarget.Vod && stream.subtitles.isNotEmpty()) {
            VodSubtitleSupport.selectActiveVodSubtitleConfigurations(
                subtitles = stream.subtitles,
                subtitleEnabled = effectiveVodPrefs.subtitleEnabled,
                preferredLanguage = effectiveVodPrefs.subtitleLanguage
            )
        } else {
            emptyList()
        }

        val isLiveTarget = activeTarget is PlayerTarget.Live
        val hasVodBackups = !isLiveTarget &&
            activeStreamOverrideUrl == null &&
            stream.backupUrls.size > (backupIndex + 1).coerceAtLeast(0)
        val maxLoadRetries = VodSubtitleSupport.resolveVodLoadRetryCount(
            isLiveTarget = isLiveTarget,
            isYouTubeVod = isYouTubeVodTarget,
            hasBackupMirrors = hasVodBackups
        )
        val resilientLoadErrorPolicy = object : DefaultLoadErrorHandlingPolicy(maxLoadRetries) {
            override fun getMinimumLoadableRetryCount(dataType: Int): Int = maxLoadRetries
            override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
                val ex = loadErrorInfo.exception
                if (ex is HttpDataSource.InvalidResponseCodeException &&
                    (ex.responseCode == 403 || ex.responseCode == 404 || ex.responseCode == 410 || ex.responseCode == 416)
                ) {
                    return C.TIME_UNSET
                }
                if (loadErrorInfo.errorCount > maxLoadRetries) return C.TIME_UNSET
                if (isLiveTarget && (
                        ex is HlsPlaylistTracker.PlaylistResetException ||
                            ex is HlsPlaylistTracker.PlaylistStuckException
                        )
                ) {
                    return when {
                        loadErrorInfo.errorCount <= 1 -> 350L
                        loadErrorInfo.errorCount <= 2 -> 800L
                        loadErrorInfo.errorCount <= 3 -> 1_500L
                        else -> C.TIME_UNSET
                    }
                }
                return when {
                    isYouTubeVodTarget -> when {
                        loadErrorInfo.errorCount <= 1 -> 250L
                        loadErrorInfo.errorCount <= 2 -> 550L
                        loadErrorInfo.errorCount <= 3 -> 1_000L
                        else -> 1_600L
                    }
                    !isLiveTarget -> when {
                        loadErrorInfo.errorCount <= 1 -> 350L
                        loadErrorInfo.errorCount <= 2 -> 900L
                        loadErrorInfo.errorCount <= 3 -> 1_800L
                        loadErrorInfo.errorCount <= 4 -> 3_000L
                        loadErrorInfo.errorCount <= 5 -> 4_500L
                        else -> 6_000L
                    }
                    else -> when {
                        loadErrorInfo.errorCount <= 1 -> 300L
                        loadErrorInfo.errorCount <= 2 -> 600L
                        loadErrorInfo.errorCount <= 3 -> 1_200L
                        else -> 2_000L
                    }
                }
            }
        }
        // Allow Open-GOP / non-IDR recovery frames on Live TS streams (e.g., Spanish TDT/Atresmedia)
        // so streams decode immediately instead of dropping frames waiting indefinitely on the loader.
        val vodTsFlags = 0
        val liveTsFlags = VodSubtitleSupport.resolveLiveTsExtractorFlags()
        val builtMediaItem = mediaItemBuilder.build()
        val isHlsStream = looksLikeHls
        val targetAudioUrl = if (backupIndex >= 0) {
            null
        } else {
            activeAudioOverrideUrl ?: activeVariantForMedia?.audioStreamUrl
        }
        val targetAudioHeaders = if (backupIndex >= 0) {
            emptyMap()
        } else {
            activeAudioOverrideHeaders
                ?: activeVariantForMedia?.audioHeaders?.takeIf { it.isNotEmpty() }
                ?: targetHeaders
        }
        val mediaSource = if (activeTarget is PlayerTarget.Vod) {
            VodSubtitleSupport.buildVodMediaSource(
                baseMediaItem = builtMediaItem,
                targetUrl = targetUrl,
                targetHeaders = targetHeaders,
                userAgent = streamUserAgent,
                isHls = isHlsStream,
                tsFlags = vodTsFlags,
                httpClient = httpClient,
                dataSourceFactory = dataSourceFactory,
                loadErrorHandlingPolicy = resilientLoadErrorPolicy,
                subConfigs = vodSubConfigs,
                audioStreamUrl = targetAudioUrl,
                audioHeaders = targetAudioHeaders
            )
        } else if (isHlsStream) {
            val liveSubtitleParserFactory = DefaultSubtitleParserFactory()
            val liveChannelKey = (activeTarget as? PlayerTarget.Live)?.channel?.id ?: targetUrl
            HlsMediaSource.Factory(dataSourceFactory)
                .setPlaylistParserFactory(LiveHlsPlaylistParserFactory(liveChannelKey))
                .setExtractorFactory(DefaultHlsExtractorFactory(liveTsFlags, true))
                .setSubtitleParserFactory(liveSubtitleParserFactory)
                .experimentalParseSubtitlesDuringExtraction(false)
                .setAllowChunklessPreparation(VodSubtitleSupport.resolveLiveAllowChunklessPreparation())
                .setTimestampAdjusterInitializationTimeoutMs(8_000L)
                .setLoadErrorHandlingPolicy(resilientLoadErrorPolicy)
                .createMediaSource(builtMediaItem)
        } else {
            val liveSubtitleParserFactory = DefaultSubtitleParserFactory()
            val tsExtractorsFactory = DefaultExtractorsFactory()
                .setTsExtractorFlags(liveTsFlags)
                .setTsExtractorTimestampSearchBytes(600 * 1024)
                .setTextTrackTranscodingEnabled(true)
                .setSubtitleParserFactory(liveSubtitleParserFactory)
            DefaultMediaSourceFactory(dataSourceFactory, tsExtractorsFactory)
                .setLoadErrorHandlingPolicy(resilientLoadErrorPolicy)
                .createMediaSource(builtMediaItem)
        }
        val fallbackRecentSeekMs = if (
            activeTarget is PlayerTarget.Vod &&
            lastCommittedVodSeekTargetMs > 3_000L &&
            System.currentTimeMillis() - lastUserVodSeekAtMs < 45_000L
        ) {
            if (lastObservedVodPosMsHolder[0] > lastCommittedVodSeekTargetMs + 15_000L) {
                lastObservedVodPosMsHolder[0]
            } else {
                lastCommittedVodSeekTargetMs
            }
        } else {
            0L
        }
        val initialSeekMs = if (activeTarget is PlayerTarget.Vod) {
            resumeSeekTargetMs.takeIf { it > 1000L } ?: fallbackRecentSeekMs
        } else {
            0L
        }
        if (initialSeekMs > 1000L && resumeSeekTargetMs <= 1000L) {
            resumeSeekTargetMs = initialSeekMs
        }
        if (isInPlaceVodSwitch && activeTarget is PlayerTarget.Vod) {
            if (initialSeekMs > 0L) {
                prepareVodAntiFreezeSync(isResume = true, playAfterSync = true)
                exoPlayer.setMediaSource(mediaSource, initialSeekMs)
                exoPlayer.prepare()
            } else {
                hasRenderedCurrentStreamFrame = true
                isWaitingResumeSync = false
                exoPlayer.setSeekParameters(vodInteractiveSeekParams)
                exoPlayer.volume = 1f
                exoPlayer.setMediaSource(mediaSource)
                exoPlayer.prepare()
                exoPlayer.playWhenReady = true
            }
        } else {
            if (!hasRenderedCurrentStreamFrame) {
                hasRenderedCurrentStreamFrame = false
            }
            vodBaselineRenderedFrames = exoPlayer.videoDecoderCounters?.renderedOutputBufferCount ?: 0
            if (activeTarget is PlayerTarget.Vod) {
                if (initialSeekMs > 1000L) {
                    prepareVodAntiFreezeSync(isResume = true, playAfterSync = true)
                    exoPlayer.setMediaSource(mediaSource, initialSeekMs)
                } else {
                    isWaitingResumeSync = false
                    exoPlayer.setSeekParameters(vodInteractiveSeekParams)
                    exoPlayer.volume = 1f
                    exoPlayer.setMediaSource(mediaSource)
                    exoPlayer.playWhenReady = true
                }
                exoPlayer.prepare()
            } else {
                isWaitingResumeSync = false
                exoPlayer.setSeekParameters(SeekParameters.DEFAULT)
                liveBaselineRenderedFrames = vodBaselineRenderedFrames
                liveRebufferBaselineFrames = -1
                if (!hasRenderedCurrentStreamFrame) {
                    exoPlayer.volume = 0f
                }
                isWaitingLiveFrameSync = true
                liveFrameSyncNonce += 1
                isBuffering = true
                exoPlayer.setMediaSource(mediaSource)
                exoPlayer.playWhenReady = true
                exoPlayer.prepare()
            }
        }
    }

    fun recoverVodSeekSnap(rawTargetMs: Long): Boolean {
        val vodTarget = activeTarget as? PlayerTarget.Vod ?: return false
        if (seekableRescuePendingTargetMs > 0L) return true
        val readyDur = VodSubtitleSupport.resolveEffectiveVodDurationMs(
            playerDurationMs = exoPlayer.duration,
            metadataDurationMinutes = latestVodMetadataDurationMinutes
        )
        val clamped = if (readyDur > 2_000L) rawTargetMs.coerceAtMost(readyDur - 2_000L) else rawTargetMs
        if (clamped <= 3_000L) return false
        val isCurrentSeekable = runCatching { exoPlayer.isCurrentMediaItemSeekable }.getOrDefault(false)
        if (vodSeekSnapRetryCount == 0 && isCurrentSeekable) {
            vodSeekSnapRetryCount += 1
            exoPlayer.setSeekParameters(SeekParameters.EXACT)
            pendingVodSeekTargetMs = clamped
            resumeSeekTargetMs = clamped
            lastCommittedVodSeekTargetMs = clamped
            isWaitingSeekSync = true
            seekSyncNonce += 1
            exoPlayer.seekTo(clamped)
            exoPlayer.playWhenReady = true
            currentPosMs = clamped
            return true
        }
        val activeUrl = (activeStreamOverrideUrl
            ?: resolvedStream?.let { s ->
                if (backupIndex >= 0 && backupIndex < s.backupUrls.size) s.backupUrls[backupIndex].url else s.url
            }).orEmpty().trim()
        if (activeUrl.isNotBlank() && activeUrl !in unseekableVodUrls) {
            unseekableVodUrls.add(activeUrl)
        }
        val activeHost = activeUrl.takeIf { it.isNotBlank() }?.let { runCatching { Uri.parse(it).host }.getOrNull() }
        if (!isCurrentSeekable && activeUrl.isNotBlank()) {
            VodMediaCache.evictUrlCache(activeUrl)
        }
        if (!bypassVodCache && !isCurrentSeekable) {
            vodSeekSnapRetryCount += 1
            bypassVodCache = true
            resumeSeekTargetMs = clamped
            lastCommittedVodSeekTargetMs = clamped
            resumeSeekAttempts = 0
            currentPosMs = clamped
            isWaitingResumeSync = true
            seekSyncNonce += 1
            isBuffering = true
            return true
        }
        val variants = resolvedStream?.qualityVariants.orEmpty()
        if (variants.size > 1) {
            val prefAudioCode = VodSubtitleSupport.normalizeLanguageCode(effectiveVodPrefs.audioLanguage)
            val altEntry = variants.withIndex()
                .filter { (_, v) ->
                    v.streamUrl.isNotBlank() && v.streamUrl.trim() !in unseekableVodUrls
                }
                .sortedByDescending { (_, v) ->
                    val vAudioCode = VodSubtitleSupport.normalizeLanguageCode(
                        VodSubtitleSupport.formatAudioOptionLabel(v.audioInfo)
                    )
                    if (prefAudioCode.isNotEmpty() && vAudioCode == prefAudioCode) 1 else 0
                }
                .firstOrNull()
            if (altEntry != null) {
                vodSeekSnapRetryCount += 1
                activeVariantLabel = altEntry.value.label
                selectedVariantIndex = altEntry.index
                activeVariantHeaders = altEntry.value.headers.takeIf { it.isNotEmpty() }
                activeStreamOverrideUrl = altEntry.value.streamUrl
                variantSelectionNonce += 1
                bypassVodCache = true
                resumeSeekTargetMs = clamped
                lastCommittedVodSeekTargetMs = clamped
                resumeSeekAttempts = 0
                currentPosMs = clamped
                isWaitingResumeSync = true
                seekSyncNonce += 1
                isBuffering = true
                return true
            }
        }
        val backups = resolvedStream?.backupUrls.orEmpty()
        val canTryBackupMirror = exoPlayer.isCurrentMediaItemSeekable || backupIndex < 0
        if (activeStreamOverrideUrl == null && canTryBackupMirror && backupIndex + 1 < backups.size) {
            val nextIdx = (backupIndex + 1 until backups.size).firstOrNull { idx ->
                backups[idx].url.trim() !in unseekableVodUrls
            }
            if (nextIdx != null) {
                vodSeekSnapRetryCount += 1
                resumeSeekTargetMs = clamped
                lastCommittedVodSeekTargetMs = clamped
                resumeSeekAttempts = 0
                currentPosMs = clamped
                isWaitingResumeSync = true
                seekSyncNonce += 1
                isBuffering = true
                backupIndex = nextIdx
                return true
            }
        }
        if (onResolveSeekableFallback != null && !seekableRescueAttempted) {
            seekableRescueAttempted = true
            seekableRescuePendingTargetMs = clamped
            resumeSeekTargetMs = clamped
            lastCommittedVodSeekTargetMs = clamped
            currentPosMs = clamped
            isWaitingResumeSync = true
            seekSyncNonce += 1
            isResolvingStream = true
            isBuffering = true
            seekableRescueNonce += 1
            return true
        }
        if (vodSeekSnapRetryCount < 3 && exoPlayer.isCurrentMediaItemSeekable) {
            vodSeekSnapRetryCount += 1
            VodMediaCache.invalidateResolvedStream(vodTarget.item.id, vodTarget.episode?.id)
            DnsXResolver.clearCache(activeHost)
            autoResetNextRetry = true
            resumeSeekTargetMs = clamped
            lastCommittedVodSeekTargetMs = clamped
            resumeSeekAttempts = 0
            currentPosMs = clamped
            isBuffering = true
            activeStreamOverrideUrl = null
            activeVariantHeaders = null
            retryCounter += 1
            return true
        }
        return false
    }

    // Track state & video/audio tracks
    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                    seekDiscontinuitySeq += 1
                }
            }

            override fun onRenderedFirstFrame() {
                if (latestTargetState is PlayerTarget.Vod) {
                    val curVodPos = exoPlayer.currentPosition.coerceAtLeast(0L)
                    val unpositionedResume = resumeSeekTargetMs > 1000L && curVodPos < 2_000L
                    val unpositionedSeek = pendingVodSeekTargetMs > 3_000L && curVodPos < 2_500L
                    if (unpositionedResume || unpositionedSeek) {
                        seekBaselineRenderedFrames = exoPlayer.videoDecoderCounters?.renderedOutputBufferCount
                            ?: seekBaselineRenderedFrames
                        return
                    }
                    hasRenderedCurrentStreamFrame = true
                    renderedFirstFrameSeq += 1
                    if (exoPlayer.playbackState == Player.STATE_READY &&
                        resumeSeekTargetMs <= 1000L &&
                        !isResolvingStream
                    ) {
                        isWaitingResumeSync = false
                        isWaitingSeekSync = false
                        pendingVodSeekTargetMs = -1L
                        exoPlayer.volume = 1f
                        isBuffering = false
                    }
                } else {
                    hasRenderedCurrentStreamFrame = true
                    liveRebufferBaselineFrames = -1
                    liveDecoderPossiblyWedged = false
                    renderedFirstFrameSeq += 1
                    if (!isResolvingStream &&
                        !isWaitingLiveFrameSync &&
                        errorMessage == null &&
                        exoPlayer.playbackState == Player.STATE_READY
                    ) {
                        if (exoPlayer.volume < 0.99f) exoPlayer.volume = 1f
                        isBuffering = false
                    }
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    detectedVideoWidth = videoSize.width
                    detectedVideoHeight = videoSize.height
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (latestTargetState is PlayerTarget.Live) {
                    if (playbackState == Player.STATE_BUFFERING) {
                        val leadMs = (exoPlayer.bufferedPosition - exoPlayer.currentPosition).coerceAtLeast(0L)
                        val liveOffMs = exoPlayer.currentLiveOffset.takeIf { it != C.TIME_UNSET && it >= 0L } ?: -1L
                        val cause = when {
                            isResolvingStream -> "resolving"
                            isWaitingLiveFrameSync -> "frameSync"
                            LiveDebugTelemetry.currentStallMs() > 0L -> "buffering"
                            leadMs < 500L -> "underrun(${leadMs}ms)"
                            else -> "waitBuf(${leadMs}ms)"
                        }
                        val offText = if (liveOffMs >= 0L) " off=${String.format(java.util.Locale.US, "%.1fs", liveOffMs / 1000.0)}" else ""
                        LiveDebugTelemetry.recordBufferingStarted("$cause$offText")
                    } else if (playbackState == Player.STATE_READY) {
                        LiveDebugTelemetry.recordBufferingEnded()
                    } else if (playbackState == Player.STATE_ENDED) {
                        LiveDebugTelemetry.logEvent("STATE_ENDED (EOF/ENDLIST)")
                    } else if (playbackState == Player.STATE_IDLE) {
                        LiveDebugTelemetry.logEvent("STATE_IDLE")
                    }
                }
                if (playbackState == Player.STATE_READY) {
                    errorMessage = null
                    val readyDur = VodSubtitleSupport.resolveEffectiveVodDurationMs(
                        playerDurationMs = exoPlayer.duration,
                        metadataDurationMinutes = latestVodMetadataDurationMinutes
                    )
                    durationMs = readyDur
                    val readyTracks = exoPlayer.currentTracks
                    val readyVideo = extractNormalizedVideo(readyTracks)
                    if (readyVideo.isNotEmpty()) detectedVideoTracks = readyVideo
                    val readyAudio = extractAudioTracks(readyTracks)
                    if (readyAudio.isNotEmpty()) detectedAudioTracks = readyAudio
                    if (latestTargetState is PlayerTarget.Live) {
                        val readyText = VodSubtitleSupport.extractLiveTextTrackOptions(readyTracks)
                        if (readyText.isNotEmpty()) detectedLiveTextTracks = readyText
                    }
                    exoPlayer.videoFormat?.let { vf ->
                        if (vf.width > 0) detectedVideoWidth = vf.width
                        if (vf.height > 0) detectedVideoHeight = vf.height
                        if (vf.frameRate > 0f) detectedVideoFps = vf.frameRate
                        readableVideoCodec(vf.sampleMimeType).takeIf { it.isNotBlank() }?.let {
                            detectedVideoCodec = it
                        }
                    }
                    if (resumeSeekTargetMs > 1000L && latestTargetState is PlayerTarget.Vod) {
                        val metaTotalMs = if (latestVodMetadataDurationMinutes > 0) {
                            latestVodMetadataDurationMinutes.toLong() * 60_000L
                        } else {
                            0L
                        }
                        val readyDurLooksTruncated = metaTotalMs >= 300_000L && readyDur < (metaTotalMs * 0.45).toLong()
                        val isInitialNearEndResume = readyDur > 120_000L &&
                            !readyDurLooksTruncated &&
                            lastUserVodSeekAtMs == 0L &&
                            prematureEndReconnectedKey.isBlank() &&
                            resumeSeekTargetMs >= readyDur - 20_000L &&
                            resumeSeekTargetMs <= readyDur + 30_000L
                        if (isInitialNearEndResume) {
                            resumeSeekTargetMs = 0L
                            currentPosMs = 0L
                            isWaitingResumeSync = false
                            exoPlayer.volume = 1f
                            exoPlayer.setSeekParameters(vodInteractiveSeekParams)
                            if (exoPlayer.currentPosition > 3_000L && exoPlayer.isCurrentMediaItemSeekable) {
                                exoPlayer.seekTo(0L)
                            }
                            exoPlayer.playWhenReady = true
                        } else {
                            val clamped = if (readyDur > 2000L && !readyDurLooksTruncated) {
                                resumeSeekTargetMs.coerceAtMost(readyDur - 2000L)
                            } else {
                                resumeSeekTargetMs
                            }
                            val curVodPos = exoPlayer.currentPosition.coerceAtLeast(0L)
                            val missedInitialSeek = clamped > 3_000L &&
                                (VodSubtitleSupport.didVodSeekSnapBack(curVodPos, clamped) ||
                                    VodSubtitleSupport.didVodSeekDrift(curVodPos, clamped))
                            if (!missedInitialSeek) {
                                currentPosMs = curVodPos
                                lastObservedVodPosMsHolder[0] = curVodPos
                                resumeSeekTargetMs = 0L
                                exoPlayer.setSeekParameters(vodInteractiveSeekParams)
                                val renderedNow = exoPlayer.videoDecoderCounters?.renderedOutputBufferCount ?: 0
                                val targetFrameAlreadyShown = renderedFirstFrameSeq > seekBaselineFirstFrameSeq ||
                                    renderedNow > seekBaselineRenderedFrames ||
                                    exoPlayer.videoFormat == null
                                if (targetFrameAlreadyShown) {
                                    hasRenderedCurrentStreamFrame = true
                                    isWaitingResumeSync = false
                                    exoPlayer.volume = 1f
                                } else {
                                    isWaitingResumeSync = true
                                    seekSyncNonce += 1
                                }
                            } else if (resumeSeekAttempts == 0 && exoPlayer.isCurrentMediaItemSeekable) {
                                expectedSeekDiscontinuitySeq = seekDiscontinuitySeq
                                expectResumeSeekDiscontinuity = true
                                pendingVodSeekTargetMs = clamped
                                resumeSeekAttempts += 1
                                shouldResumePlayAfterSync = true
                                hasRenderedCurrentStreamFrame = false
                                isWaitingResumeSync = true
                                seekBaselineFirstFrameSeq = renderedFirstFrameSeq
                                seekBaselineRenderedFrames = exoPlayer.videoDecoderCounters?.renderedOutputBufferCount ?: 0
                                seekSyncNonce += 1
                                exoPlayer.setSeekParameters(SeekParameters.EXACT)
                                exoPlayer.volume = 0f
                                exoPlayer.seekTo(clamped)
                                exoPlayer.playWhenReady = true
                                currentPosMs = clamped
                            } else if (!recoverVodSeekSnap(clamped) && !isResolvingStream && seekableRescuePendingTargetMs <= 0L) {
                                currentPosMs = curVodPos
                                resumeSeekTargetMs = 0L
                                lastCommittedVodSeekTargetMs = -1L
                                pendingVodSeekTargetMs = -1L
                                isWaitingResumeSync = false
                                exoPlayer.volume = 1f
                                exoPlayer.setSeekParameters(vodInteractiveSeekParams)
                            }
                        }
                    } else if (latestTargetState is PlayerTarget.Vod &&
                        lastCommittedVodSeekTargetMs > 3_000L &&
                        System.currentTimeMillis() - lastUserVodSeekAtMs < 45_000L
                    ) {
                        val curVodPos = exoPlayer.currentPosition.coerceAtLeast(0L)
                        if (VodSubtitleSupport.didVodSeekSnapBack(curVodPos, lastCommittedVodSeekTargetMs) ||
                            (VodSubtitleSupport.didVodSeekDrift(curVodPos, lastCommittedVodSeekTargetMs) && vodSeekSnapRetryCount == 0)
                        ) {
                            recoverVodSeekSnap(lastCommittedVodSeekTargetMs)
                        } else if (!VodSubtitleSupport.didVodSeekDrift(curVodPos, lastCommittedVodSeekTargetMs) &&
                            !isWaitingSeekSync &&
                            !isWaitingResumeSync
                        ) {
                            lastCommittedVodSeekTargetMs = -1L
                        }
                    }
                    if (isInPlaceAudioSwitch) {
                        isInPlaceAudioSwitch = false
                        exoPlayer.setSeekParameters(
                            if (latestTargetState is PlayerTarget.Vod) vodInteractiveSeekParams else SeekParameters.DEFAULT
                        )
                    }
                    if (isInPlaceVodSwitch && exoPlayer.isPlaying) {
                        isInPlaceVodSwitch = false
                        exoPlayer.setSeekParameters(
                            if (latestTargetState is PlayerTarget.Vod) vodInteractiveSeekParams else SeekParameters.DEFAULT
                        )
                    }
                } else if (playbackState == Player.STATE_ENDED) {
                    isWaitingResumeSync = false
                    isWaitingSeekSync = false
                    isWaitingLiveFrameSync = false
                    isInPlaceAudioSwitch = false
                    isInPlaceVodSwitch = false
                    pendingVodSeekTargetMs = -1L
                    exoPlayer.volume = 1f
                    if (latestTargetState is PlayerTarget.Vod) {
                        val rawEndedPos = exoPlayer.currentPosition.coerceAtLeast(0L)
                        val observedFallback = maxOf(currentPosMs, lastObservedVodPosMsHolder[0])
                        val recentSeekTarget = lastCommittedVodSeekTargetMs.takeIf {
                            it > 3_000L && System.currentTimeMillis() - lastUserVodSeekAtMs < 45_000L
                        } ?: resumeSeekTargetMs.takeIf { it > 3_000L } ?: observedFallback.takeIf { it > 2_500L } ?: 0L
                        endedVodPositionMs = if (rawEndedPos > 2_500L) rawEndedPos else recentSeekTarget
                        endedVodRealDurationMs = exoPlayer.duration.takeIf { it > 0L && it != C.TIME_UNSET } ?: 0L
                        vodEndedEventNonce += 1
                    } else if (latestTargetState is PlayerTarget.Live) {
                        // Unexpected EOF / #EXT-X-ENDLIST on a Live channel: auto-reconnect cleanly
                        val backups = resolvedStream?.backupUrls.orEmpty()
                        if (activeStreamOverrideUrl == null && backupIndex + 1 < backups.size && liveAutoRecoveryCount < 6) {
                            liveAutoRecoveryCount += 1
                            isBuffering = true
                            backupIndex += 1
                        } else if (liveAutoRecoveryCount < 6) {
                            liveAutoRecoveryCount += 1
                            isBuffering = true
                            activeStreamOverrideUrl = null
                            activeVariantHeaders = null
                            retryCounter += 1
                        } else {
                            isBuffering = false
                            errorMessage = "La señal se detuvo. Pulsa Reintentar o cambia de canal."
                            showOsd = true
                        }
                    }
                }

                val pendingVodSyncNow = isWaitingResumeSync ||
                    isWaitingSeekSync ||
                    resumeSeekTargetMs > 1000L ||
                    pendingVodSeekTargetMs > 1000L
                val liveRenderedNow = exoPlayer.videoDecoderCounters?.renderedOutputBufferCount ?: 0
                if (latestTargetState is PlayerTarget.Live &&
                    playbackState == Player.STATE_READY &&
                    liveRenderedNow > liveBaselineRenderedFrames
                ) {
                    hasRenderedCurrentStreamFrame = true
                }
                if (latestTargetState is PlayerTarget.Live &&
                    playbackState == Player.STATE_READY &&
                    liveRebufferBaselineFrames >= 0 &&
                    (exoPlayer.videoFormat == null || liveRenderedNow > liveRebufferBaselineFrames)
                ) {
                    liveRebufferBaselineFrames = -1
                    liveDecoderPossiblyWedged = false
                    if (!isWaitingLiveFrameSync && exoPlayer.volume < 0.99f) {
                        exoPlayer.volume = 1f
                    }
                }
                val waitingPostRebufferLiveFrame = latestTargetState is PlayerTarget.Live &&
                    playbackState == Player.STATE_READY &&
                    exoPlayer.videoFormat != null &&
                    isWaitingLiveFrameSync
                val waitingInitialVodFrame = latestTargetState is PlayerTarget.Vod &&
                    playbackState == Player.STATE_READY &&
                    !hasRenderedCurrentStreamFrame &&
                    !isInPlaceVodSwitch &&
                    exoPlayer.videoFormat != null &&
                    (exoPlayer.videoDecoderCounters?.renderedOutputBufferCount ?: 0) <= vodBaselineRenderedFrames
                isBuffering = if (latestTargetState is PlayerTarget.Vod) {
                    errorMessage == null && (
                        isResolvingStream ||
                            pendingVodSyncNow ||
                            waitingInitialVodFrame ||
                            (!isInPlaceAudioSwitch && playbackState == Player.STATE_BUFFERING)
                        )
                } else {
                    errorMessage == null && (
                        isResolvingStream ||
                            isWaitingLiveFrameSync ||
                            playbackState == Player.STATE_BUFFERING ||
                            waitingPostRebufferLiveFrame
                        )
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (playing &&
                    latestTargetState is PlayerTarget.Vod &&
                    !isWaitingResumeSync &&
                    !isWaitingSeekSync &&
                    !isResolvingStream &&
                    errorMessage == null &&
                    exoPlayer.playbackState == Player.STATE_READY
                ) {
                    val vodRenderedNow = exoPlayer.videoDecoderCounters?.renderedOutputBufferCount ?: 0
                    if (vodRenderedNow > vodBaselineRenderedFrames) {
                        hasRenderedCurrentStreamFrame = true
                    }
                    val frameReadyNow = hasRenderedCurrentStreamFrame ||
                        exoPlayer.videoFormat == null ||
                        isInPlaceVodSwitch
                    val posNow = exoPlayer.currentPosition.coerceAtLeast(0L)
                    if (frameReadyNow && (resumeSeekTargetMs <= 1000L || posNow >= 2_500L)) {
                        resumeSeekTargetMs = 0L
                        isInPlaceAudioSwitch = false
                        isInPlaceVodSwitch = false
                        exoPlayer.setSeekParameters(vodInteractiveSeekParams)
                        isBuffering = false
                    }
                } else if (playing &&
                    latestTargetState is PlayerTarget.Live &&
                    !isResolvingStream &&
                    !isWaitingLiveFrameSync &&
                    errorMessage == null &&
                    exoPlayer.playbackState == Player.STATE_READY
                ) {
                    val liveRenderedNow = exoPlayer.videoDecoderCounters?.renderedOutputBufferCount ?: 0
                    if (liveRenderedNow > liveBaselineRenderedFrames || exoPlayer.currentPosition > 1_200L) {
                        hasRenderedCurrentStreamFrame = true
                    }
                    val freshAfterRebuffer = liveRebufferBaselineFrames < 0 || liveRenderedNow > liveRebufferBaselineFrames
                    if (exoPlayer.videoFormat == null || (hasRenderedCurrentStreamFrame && freshAfterRebuffer)) {
                        liveRebufferBaselineFrames = -1
                        liveDecoderPossiblyWedged = false
                        if (exoPlayer.volume < 0.99f) exoPlayer.volume = 1f
                        isBuffering = false
                    }
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                tracksRevision += 1
                val extracted = extractNormalizedVideo(tracks)
                detectedVideoTracks = extracted
                val extractedAudio = extractAudioTracks(tracks)
                detectedAudioTracks = extractedAudio
                exoPlayer.videoFormat?.let { vf ->
                    if (vf.width > 0) detectedVideoWidth = vf.width
                    if (vf.height > 0) detectedVideoHeight = vf.height
                    if (vf.frameRate > 0f) detectedVideoFps = vf.frameRate
                    readableVideoCodec(vf.sampleMimeType).takeIf { it.isNotBlank() }?.let {
                        detectedVideoCodec = it
                    }
                }

                if (latestTargetState is PlayerTarget.Live) {
                    detectedLiveTextTracks = VodSubtitleSupport.extractLiveTextTrackOptions(tracks)
                }
                val textGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
                if (textGroups.isNotEmpty() || latestTargetState is PlayerTarget.Vod) {
                    VodSubtitleSupport.applyTrackSelection(
                        player = exoPlayer,
                        target = latestTargetState,
                        subtitleEnabled = latestPreferences.subtitleEnabled,
                        subtitleLanguage = latestPreferences.subtitleLanguage,
                        liveChannelSubtitleEnabled = latestLiveChannelSub.subtitleEnabled,
                        liveChannelPreferredTrackId = latestLiveChannelSub.subtitleTrackId,
                        liveChannelPreferredLanguage = latestLiveChannelSub.subtitleLanguage.orEmpty()
                    )
                }

                if (extractedAudio.isNotEmpty()) {
                    val isYouTubePlayback = (latestTargetState as? PlayerTarget.Vod)?.item?.isYouTube == true
                    val prefAudio = latestPreferences.audioLanguage
                    val prefAudioCode = VodSubtitleSupport.normalizeLanguageCode(prefAudio)
                    val preferredAudioTrack = if (isYouTubePlayback &&
                        !latestUserExplicitAudioOverride &&
                        extractedAudio.size > 1
                    ) {
                        val isDubbedOrSecondary: (DetectedAudioTrack) -> Boolean = { tr ->
                            val low = tr.label.lowercase()
                            val fmt = tracks.groups.getOrNull(tr.groupIndex)?.getTrackFormat(tr.trackIndex)
                            val roleDub = fmt != null && (
                                (fmt.roleFlags and C.ROLE_FLAG_DUB) != 0 ||
                                    (fmt.roleFlags and C.ROLE_FLAG_DESCRIBES_VIDEO) != 0
                                )
                            roleDub ||
                                "dubbed" in low ||
                                "auto-dub" in low ||
                                "autodub" in low ||
                                "doblado" in low ||
                                "doblaje" in low ||
                                "descriptiv" in low
                        }
                        val isExplicitOriginalTrack: (DetectedAudioTrack) -> Boolean = { tr ->
                            val low = tr.label.lowercase()
                            val fmt = tracks.groups.getOrNull(tr.groupIndex)?.getTrackFormat(tr.trackIndex)
                            val roleMain = fmt != null && (fmt.roleFlags and C.ROLE_FLAG_MAIN) != 0
                            !isDubbedOrSecondary(tr) && ("original" in low || roleMain)
                        }
                        extractedAudio.firstOrNull(isExplicitOriginalTrack)
                            ?: extractedAudio.firstOrNull { tr ->
                                tr.isSelected && !isDubbedOrSecondary(tr)
                            }
                            ?: extractedAudio.firstOrNull { !isDubbedOrSecondary(it) }
                    } else if (latestTargetState is PlayerTarget.Vod &&
                        !isYouTubePlayback &&
                        !latestUserExplicitAudioOverride &&
                        extractedAudio.size > 1
                    ) {
                        extractedAudio.firstOrNull { tr ->
                            val lbl = VodSubtitleSupport.formatAudioOptionLabel(tr.label)
                            lbl.equals(prefAudio, ignoreCase = true) ||
                                (prefAudioCode.isNotEmpty() && VodSubtitleSupport.normalizeLanguageCode(lbl) == prefAudioCode)
                        }
                    } else null
                    val targetAudio = preferredAudioTrack?.takeIf { !it.isSelected }
                        ?: if (extractedAudio.none { it.isSelected }) extractedAudio.first() else null
                    if (targetAudio != null) {
                        val groups = tracks.groups
                        if (targetAudio.groupIndex in groups.indices) {
                            val mediaGroup = groups[targetAudio.groupIndex].mediaTrackGroup
                            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
                                .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                                .addOverride(TrackSelectionOverride(mediaGroup, targetAudio.trackIndex))
                                .build()
                            detectedAudioTracks = extractedAudio.map {
                                it.copy(isSelected = it.groupIndex == targetAudio.groupIndex && it.trackIndex == targetAudio.trackIndex)
                            }
                        }
                    }
                }

                val pref = latestEffectivePrefHeight
                if (!latestManualAutoSelected && !latestUserExplicitOverride && pref > 0 && extracted.size > 1) {
                    val preferredTrack = pickPreferredAdaptiveTrack(extracted, pref)
                    if (preferredTrack != null &&
                        !VideoResolutionSupport.hasSingleVideoTrackOverrideFor(
                            exoPlayer.trackSelectionParameters,
                            tracks,
                            preferredTrack
                        )
                    ) {
                        val groups = tracks.groups
                        if (preferredTrack.groupIndex in groups.indices) {
                            val mediaGroup = groups[preferredTrack.groupIndex].mediaTrackGroup
                            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
                                .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                                .setMaxVideoSize(Int.MAX_VALUE, pref + 40)
                                .addOverride(TrackSelectionOverride(mediaGroup, preferredTrack.trackIndex))
                                .build()
                            userExplicitTrackKey = preferredTrack.groupIndex to preferredTrack.trackIndex
                            detectedVideoTracks = extracted.map {
                                it.copy(
                                    isSelected = it.groupIndex == preferredTrack.groupIndex &&
                                        it.trackIndex == preferredTrack.trackIndex
                                )
                            }
                        }
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val activeHost = runCatching {
                    val u = activeStreamOverrideUrl ?: resolvedStream?.url ?: ""
                    Uri.parse(u).host
                }.getOrNull()
                if (latestTargetState is PlayerTarget.Live) {
                    LiveDebugTelemetry.recordLoadError(
                        kind = "PLAYER",
                        host = activeHost.orEmpty(),
                        detail = "${error.errorCodeName}: ${error.message.orEmpty()}",
                        willRetry = false
                    )
                }
                if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW &&
                    latestTargetState is PlayerTarget.Live
                ) {
                    LiveHlsBufferInterceptor.resetSession(cancelConnections = false)
                    isBuffering = true
                    exoPlayer.seekToDefaultPosition()
                    exoPlayer.prepare()
                    exoPlayer.playWhenReady = true
                    return
                }
                val blockedError = isBlockedPlaybackError(error)
                val vodTarget = latestTargetState as? PlayerTarget.Vod
                val effectiveVodDurMs = maxOf(
                    durationMs,
                    vodTarget?.item?.durationMinutes?.toLong()?.times(60_000L) ?: 0L,
                    vodTarget?.item?.youtubeDurationSeconds?.toLong()?.times(1_000L) ?: 0L
                )
                val isLongYouTubeVod = vodTarget?.item?.isYouTube == true &&
                    !vodTarget.item.isYouTubeLive &&
                    effectiveVodDurMs >= 45L * 60_000L
                val failingUrlLower = (activeStreamOverrideUrl
                    ?: resolvedStream?.backupUrls?.getOrNull(backupIndex)?.url
                    ?: resolvedStream?.url).orEmpty().lowercase()
                val failingIsHls = ".m3u8" in failingUrlLower ||
                    resolvedStream?.mimeType?.contains("mpegurl", ignoreCase = true) == true
                if (latestTargetState is PlayerTarget.Live && liveFormatOverride == 0) {
                    val isContainerError = error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
                        error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ||
                        generateSequence(error.cause) { it.cause }.take(6).any {
                            it.javaClass.simpleName == "UnrecognizedInputFormatException"
                        }
                    val isManifestError = error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ||
                        error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED
                    if (isContainerError && !failingIsHls) {
                        isBuffering = true
                        liveFormatOverride = 1
                        return
                    }
                    if (isManifestError && failingIsHls) {
                        isBuffering = true
                        liveFormatOverride = 2
                        return
                    }
                }
                if (vodTarget != null && vodTarget.item.isYouTube && !isLongYouTubeVod && !failingIsHls) {
                    val ytVidId = vodTarget.item.youtubeVideoId.ifBlank { vodTarget.item.id }
                    YouTubeStrategyHealth.markProgressiveStalled(ytVidId)
                }
                val isStaleVodToken = vodTarget != null && VodSubtitleSupport.isVodStreamTokenStale(
                    isYouTubeVod = vodTarget.item.isYouTube,
                    blockedError = blockedError,
                    streamAgeMs = System.currentTimeMillis() - streamResolvedAtMs,
                    isYouTubeUrlExpiringSoon = YouTubeStrategyHealth.isStreamUrlExpiredOrExpiringSoon(
                        activeStreamOverrideUrl ?: resolvedStream?.url
                    )
                )
                val backups = resolvedStream?.backupUrls.orEmpty()
                val nextBackupIdx = if (activeStreamOverrideUrl == null && backupIndex + 1 < backups.size) {
                    val preferMp4OverHlsForLongVod = isLongYouTubeVod
                    val selectedCandidate = if (vodTarget?.item?.isYouTube == true) {
                        ((backupIndex + 1) until backups.size).firstOrNull { idx ->
                            val isM3u8 = ".m3u8" in backups[idx].url.lowercase()
                            if (preferMp4OverHlsForLongVod) !isM3u8 else isM3u8
                        }
                    } else null
                    selectedCandidate ?: (backupIndex + 1)
                } else null
                val isOutOfRangeError = error.errorCode == PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE
                val isStaleLiveToken = latestTargetState is PlayerTarget.Live &&
                    (blockedError || (System.currentTimeMillis() - streamResolvedAtMs) >= 75L * 60_000L)
                val isDecoderOrRendererError = error.errorCode in setOf(
                    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                    PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
                    PlaybackException.ERROR_CODE_DECODING_FAILED,
                    PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
                    PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED
                )
                if (!isStaleVodToken && !isStaleLiveToken && nextBackupIdx != null) {
                    if (vodTarget != null) {
                        val failingUrl = activeStreamOverrideUrl
                            ?: backups.getOrNull(backupIndex)?.url
                            ?: resolvedStream?.url
                        if (!vodTarget.item.isYouTube && !failingUrl.isNullOrBlank()) {
                            VodMediaCache.markVodCdnHostDegraded(failingUrl)
                            if (isOutOfRangeError) {
                                VodMediaCache.evictUrlCache(failingUrl)
                                bypassVodCache = true
                            }
                        }
                        val curPos = exoPlayer.currentPosition.coerceAtLeast(0L)
                        val recoveryPos = VodSubtitleSupport.preserveVodSeekRecoveryPositionMs(
                            currentPosMs = curPos,
                            lastSavedPosMs = maxOf(currentPosMs, lastObservedVodPosMsHolder[0]),
                            resumeSeekTargetMs = resumeSeekTargetMs,
                            lastCommittedSeekTargetMs = lastCommittedVodSeekTargetMs,
                            msSinceLastUserSeek = System.currentTimeMillis() - lastUserVodSeekAtMs
                        )
                        if (recoveryPos > 1000L) {
                            resumeSeekTargetMs = recoveryPos
                        }
                    } else if (latestTargetState is PlayerTarget.Live) {
                        val failingLiveUrl = activeStreamOverrideUrl
                            ?: backups.getOrNull(backupIndex)?.url
                            ?: resolvedStream?.url
                        if (!failingLiveUrl.isNullOrBlank()) {
                            if (blockedError) {
                                VodMediaCache.markLiveHostBlocked403(failingLiveUrl, cooldownMs = 180_000L)
                            } else {
                                VodMediaCache.markVodCdnHostDegraded(failingLiveUrl, cooldownMs = 6_000L)
                            }
                        }
                        isBuffering = true
                        if (isDecoderOrRendererError) {
                            liveDecoderPossiblyWedged = true
                            liveRebufferBaselineFrames = -1
                            exoPlayer.volume = 0f
                            playerInstanceNonce += 1
                        }
                    }
                    DnsXResolver.clearCache(activeHost)
                    if (vodTarget != null) DnsXResolver.evictVodConnections()
                    backupIndex = nextBackupIdx
                    return
                }
                if (latestTargetState is PlayerTarget.Live && liveAutoRecoveryCount < 6) {
                    val failingLiveUrl = activeStreamOverrideUrl
                        ?: backups.getOrNull(backupIndex)?.url
                        ?: resolvedStream?.url
                    if (!failingLiveUrl.isNullOrBlank()) {
                        if (blockedError) {
                            VodMediaCache.markLiveHostBlocked403(failingLiveUrl, cooldownMs = 180_000L)
                        } else {
                            VodMediaCache.markVodCdnHostDegraded(failingLiveUrl, cooldownMs = 6_000L)
                        }
                    }
                    if (liveAutoRecoveryCount >= 1) {
                        autoResetNextRetry = true
                    }
                    isBuffering = true
                    if (isDecoderOrRendererError) {
                        liveDecoderPossiblyWedged = true
                        hasRenderedCurrentStreamFrame = false
                        liveRebufferBaselineFrames = -1
                        exoPlayer.volume = 0f
                        playerInstanceNonce += 1
                    }
                    liveAutoRecoveryCount += 1
                    DnsXResolver.clearCache(activeHost)
                    activeStreamOverrideUrl = null
                    activeVariantHeaders = null
                    retryCounter += 1
                    return
                }
                if (vodTarget != null && liveAutoRecoveryCount < 4) {
                    if (vodTarget.item.isYouTube || blockedError || isStaleVodToken || liveAutoRecoveryCount >= 1) {
                        autoResetNextRetry = true
                    }
                    if (vodTarget.item.isYouTube || blockedError || liveAutoRecoveryCount >= 1) {
                        hasRenderedCurrentStreamFrame = false
                        isBuffering = true
                        exoPlayer.volume = 0f
                        playerInstanceNonce += 1
                    }
                    liveAutoRecoveryCount += 1
                    val errPos = exoPlayer.currentPosition.coerceAtLeast(0L)
                    resumeSeekTargetMs = VodSubtitleSupport.preserveVodSeekRecoveryPositionMs(
                        currentPosMs = errPos,
                        lastSavedPosMs = maxOf(currentPosMs, lastObservedVodPosMsHolder[0]),
                        resumeSeekTargetMs = resumeSeekTargetMs,
                        lastCommittedSeekTargetMs = lastCommittedVodSeekTargetMs,
                        msSinceLastUserSeek = System.currentTimeMillis() - lastUserVodSeekAtMs
                    )
                    val activeUrl = activeStreamOverrideUrl
                        ?: resolvedStream?.backupUrls?.getOrNull(backupIndex)?.url
                        ?: resolvedStream?.url
                    if (!activeUrl.isNullOrBlank() && (blockedError || isStaleVodToken || isOutOfRangeError)) {
                        if (!vodTarget.item.isYouTube) {
                            VodMediaCache.markVodCdnHostDegraded(activeUrl)
                        }
                        if (isOutOfRangeError) {
                            VodMediaCache.evictUrlCache(activeUrl)
                        }
                    }
                    if (blockedError || isStaleVodToken || isOutOfRangeError) {
                        VodMediaCache.invalidateResolvedStream(vodTarget.item.id, vodTarget.episode?.id)
                        if (isOutOfRangeError) {
                            bypassVodCache = true
                        }
                    }
                    DnsXResolver.clearCache(activeHost)
                    DnsXResolver.evictVodConnections()
                    activeStreamOverrideUrl = null
                    activeAudioOverrideUrl = null
                    activeAudioOverrideHeaders = null
                    activeVariantHeaders = null
                    retryCounter += 1
                    return
                }
                if (vodTarget != null) {
                    if (isOutOfRangeError) {
                        val activeUrl = activeStreamOverrideUrl
                            ?: resolvedStream?.backupUrls?.getOrNull(backupIndex)?.url
                            ?: resolvedStream?.url
                        if (!activeUrl.isNullOrBlank()) {
                            VodMediaCache.evictUrlCache(activeUrl)
                        }
                    }
                    VodMediaCache.invalidateResolvedStream(vodTarget.item.id, vodTarget.episode?.id)
                }
                isBuffering = false
                isWaitingResumeSync = false
                isWaitingSeekSync = false
                isWaitingLiveFrameSync = false
                pendingVodSeekTargetMs = -1L
                lastCommittedVodSeekTargetMs = -1L
                resumeSeekTargetMs = 0L
                exoPlayer.volume = 1f
                errorMessage = "No se pudo reproducir el video. Puedes reintentar o ajustar la calidad."
                showOsd = true
            }
        }
        val analyticsListener = object : AnalyticsListener {
            override fun onLoadCompleted(
                eventTime: AnalyticsListener.EventTime,
                loadEventInfo: LoadEventInfo,
                mediaLoadData: MediaLoadData
            ) {
                if (latestTargetState !is PlayerTarget.Live) return
                val host = loadEventInfo.uri.host.orEmpty()
                val elapsed = loadEventInfo.loadDurationMs
                val bytes = loadEventInfo.bytesLoaded
                if (mediaLoadData.dataType == C.DATA_TYPE_MANIFEST) {
                    LiveDebugTelemetry.recordPlaylistFetch(host, 200, bytes, elapsed)
                } else if (mediaLoadData.dataType == C.DATA_TYPE_MEDIA) {
                    LiveDebugTelemetry.recordSegmentFetch(host, 200, bytes, elapsed)
                }
            }

            override fun onLoadError(
                eventTime: AnalyticsListener.EventTime,
                loadEventInfo: LoadEventInfo,
                mediaLoadData: MediaLoadData,
                error: java.io.IOException,
                wasCanceled: Boolean
            ) {
                if (latestTargetState !is PlayerTarget.Live || wasCanceled) return
                val kind = when (mediaLoadData.dataType) {
                    C.DATA_TYPE_MANIFEST -> "M3U"
                    C.DATA_TYPE_MEDIA -> "SEG"
                    else -> "IO"
                }
                val host = loadEventInfo.uri.host.orEmpty()
                val detail = when (error) {
                    is HttpDataSource.InvalidResponseCodeException -> "HTTP ${error.responseCode}"
                    else -> {
                        val msg = error.message.orEmpty()
                        if (msg.contains("Malformed URL", ignoreCase = true)) {
                            "${error.javaClass.simpleName}: $msg [${loadEventInfo.uri}]"
                        } else {
                            "${error.javaClass.simpleName}: $msg"
                        }
                    }
                }
                LiveDebugTelemetry.recordLoadError(kind, host, detail, willRetry = true)
            }

            override fun onVideoDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long
            ) {
                if (latestTargetState !is PlayerTarget.Live) return
                LiveDebugTelemetry.recordDecoder(decoderName)
            }

            override fun onDroppedVideoFrames(
                eventTime: AnalyticsListener.EventTime,
                droppedFrames: Int,
                elapsedMs: Long
            ) {
                if (latestTargetState !is PlayerTarget.Live) return
                LiveDebugTelemetry.recordDroppedFrames(droppedFrames)
            }
        }
        exoPlayer.addListener(listener)
        exoPlayer.addAnalyticsListener(analyticsListener)
        onDispose {
            val currentVod = latestTargetState as? PlayerTarget.Vod
            val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
            val isSeekableDispose = runCatching { exoPlayer.isCurrentMediaItemSeekable }.getOrDefault(true)
            val clobbersDispose = currentVod != null &&
                currentVod.startPositionMs > 30_000L &&
                lastUserVodSeekAtMs == 0L &&
                pos < 25_000L &&
                !isSeekableDispose
            if (currentVod != null && !clobbersDispose && resumeSeekTargetMs <= 1000L && pos > 2000L) {
                val itemToSave = latestEffectiveVodItem ?: currentVod.item
                latestSaveVodProgress(
                    itemToSave,
                    currentVod.episode,
                    pos,
                    VodSubtitleSupport.resolveEffectiveVodDurationMs(
                        playerDurationMs = exoPlayer.duration,
                        metadataDurationMinutes = latestVodMetadataDurationMinutes
                    )
                )
            }
            exoPlayer.removeAnalyticsListener(analyticsListener)
            exoPlayer.removeListener(listener)
            runCatching {
                exoPlayer.playWhenReady = false
                exoPlayer.stop()
                exoPlayer.clearMediaItems()
                exoPlayer.release()
            }
        }
    }

    // Periodic progress & throttled watch-history saver (writes to DataStore every 10s instead of 1s,
    // and avoids mutating Compose position state every second while fullscreen OSD is hidden)
    LaunchedEffect(exoPlayer, activeTarget) {
        var lastPersistedAtMs = 0L
        while (true) {
            val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
            if (activeTarget is PlayerTarget.Vod &&
                exoPlayer.playbackState != Player.STATE_ENDED &&
                pos > 2_500L &&
                !isScrubbing &&
                resumeSeekTargetMs <= 1_000L &&
                lastCommittedVodSeekTargetMs <= 1_000L
            ) {
                lastObservedVodPosMsHolder[0] = pos
            }
            val dur = VodSubtitleSupport.resolveEffectiveVodDurationMs(
                playerDurationMs = exoPlayer.duration,
                metadataDurationMinutes = vodMetadataDurationMinutes
            )
            if (showOsd || isScrubbing || durationMs == 0L) {
                if (durationMs != dur && dur > 0L) durationMs = dur
            }
            val seekGraceElapsed = System.currentTimeMillis() - lastUserVodSeekAtMs
            if (resumeSeekTargetMs > 1000L) {
                val nearResumeTarget = !VodSubtitleSupport.didVodSeekSnapBack(pos, resumeSeekTargetMs)
                if (!isResolvingStream &&
                    seekableRescuePendingTargetMs <= 0L &&
                    !isBuffering &&
                    !isWaitingResumeSync &&
                    !isWaitingSeekSync &&
                    isPlaying &&
                    exoPlayer.playbackState == Player.STATE_READY &&
                    nearResumeTarget
                ) {
                    if (showOsd || isScrubbing) currentPosMs = pos
                    resumeSeekTargetMs = 0L
                } else if (showOsd || isScrubbing) {
                    currentPosMs = if (dur > 2000L) resumeSeekTargetMs.coerceAtMost(dur - 2000L) else resumeSeekTargetMs
                }
            } else if (lastCommittedVodSeekTargetMs > 1000L) {
                val snappedOrDrifted = activeTarget is PlayerTarget.Vod &&
                    lastCommittedVodSeekTargetMs > 3_000L &&
                    !isResolvingStream &&
                    seekableRescuePendingTargetMs <= 0L &&
                    exoPlayer.playbackState == Player.STATE_READY &&
                    seekGraceElapsed in 350L..45_000L &&
                    (VodSubtitleSupport.didVodSeekSnapBack(pos, lastCommittedVodSeekTargetMs) ||
                        (VodSubtitleSupport.didVodSeekDrift(pos, lastCommittedVodSeekTargetMs) &&
                            !isBuffering &&
                            vodSeekSnapRetryCount == 0 &&
                            seekGraceElapsed >= 1_000L))
                if (snappedOrDrifted && recoverVodSeekSnap(lastCommittedVodSeekTargetMs)) {
                    if (showOsd || isScrubbing) {
                        currentPosMs = if (dur > 2000L) lastCommittedVodSeekTargetMs.coerceAtMost(dur - 2000L) else lastCommittedVodSeekTargetMs
                    }
                } else {
                    val shouldClear = seekableRescuePendingTargetMs <= 0L &&
                        VodSubtitleSupport.shouldClearCommittedVodSeek(
                            isResolvingStream = isResolvingStream,
                            isBuffering = isBuffering,
                            isPlaying = isPlaying,
                            isReadyState = exoPlayer.playbackState == Player.STATE_READY,
                            currentPosMs = pos,
                            lastCommittedSeekTargetMs = lastCommittedVodSeekTargetMs,
                            msSinceLastUserSeek = seekGraceElapsed
                        )
                    if (shouldClear) {
                        lastCommittedVodSeekTargetMs = -1L
                        if (showOsd || isScrubbing) currentPosMs = pos
                    } else if (showOsd || isScrubbing) {
                        currentPosMs = if (dur > 2000L) lastCommittedVodSeekTargetMs.coerceAtMost(dur - 2000L) else lastCommittedVodSeekTargetMs
                    }
                }
            } else if (showOsd || isScrubbing) {
                currentPosMs = pos
            }
            val currentVod = activeTarget as? PlayerTarget.Vod
            val nowMs = System.currentTimeMillis()
            if (currentVod != null &&
                exoPlayer.playbackState != Player.STATE_ENDED &&
                resumeSeekTargetMs <= 1000L &&
                lastCommittedVodSeekTargetMs <= 1000L &&
                !isResolvingStream &&
                !isBuffering &&
                isPlaying &&
                !isScrubbing &&
                pos > 3000L &&
                nowMs - lastPersistedAtMs >= 10_000L
            ) {
                lastPersistedAtMs = nowMs
                val itemToSave = effectiveVodItem ?: currentVod.item
                onSaveVodProgress(itemToSave, currentVod.episode, pos, dur)
            }
            if (!isResolvingStream &&
                !isWaitingResumeSync &&
                !isWaitingSeekSync &&
                !isWaitingLiveFrameSync &&
                !isInPlaceAudioSwitch &&
                !isInPlaceVodSwitch
            ) {
                if (exoPlayer.volume < 0.99f) {
                    exoPlayer.volume = 1f
                }
                if (isBuffering &&
                    exoPlayer.playbackState == Player.STATE_READY &&
                    (exoPlayer.isPlaying || !exoPlayer.playWhenReady) &&
                    (resumeSeekTargetMs <= 1000L || pos >= 2_500L)
                ) {
                    resumeSeekTargetMs = 0L
                    isBuffering = false
                }
            }
            delay(1000L)
        }
    }

    // Synchronize VOD resume and forward/rewind seek so target frame decodes BEFORE lifting the featured backdrop shield
    LaunchedEffect(isWaitingResumeSync, isWaitingSeekSync, seekSyncNonce, activeTarget, exoPlayer) {
        if (activeTarget !is PlayerTarget.Vod || (!isWaitingResumeSync && !isWaitingSeekSync)) {
            return@LaunchedEffect
        }
        val waitStart = System.currentTimeMillis()
        val isYouTubeVodActive = (activeTarget as? PlayerTarget.Vod)?.item?.isYouTube == true
        val maxSyncWaitMs = when {
            isYouTubeVodActive -> 14_000L
            isWaitingResumeSync -> 12_000L
            else -> 10_000L
        }
        var readyAtMs = -1L
        var snapRecoverTriggered = false
        while ((isWaitingResumeSync || isWaitingSeekSync) && activeTarget is PlayerTarget.Vod) {
            val state = exoPlayer.playbackState
            if (state == Player.STATE_ENDED || errorMessage != null) {
                break
            }
            val nowMs = System.currentTimeMillis()
            val curPos = exoPlayer.currentPosition.coerceAtLeast(0L)
            val expectedSeekMs = pendingVodSeekTargetMs.takeIf { it > 0L } ?: resumeSeekTargetMs
            val positionedOk = !VodSubtitleSupport.didVodSeekSnapBack(curPos, expectedSeekMs)

            if (!isResolvingStream && seekableRescuePendingTargetMs <= 0L && state == Player.STATE_READY) {
                if (readyAtMs < 0L) readyAtMs = nowMs
                val postReadyElapsed = nowMs - readyAtMs
                val snapCheckDelayMs = if (isYouTubeVodActive) 900L else 320L
                if (!positionedOk && !snapRecoverTriggered && postReadyElapsed >= snapCheckDelayMs && lastCommittedVodSeekTargetMs > 3_000L) {
                    snapRecoverTriggered = true
                    if (recoverVodSeekSnap(lastCommittedVodSeekTargetMs)) {
                        readyAtMs = -1L
                    }
                }
                val renderedNow = exoPlayer.videoDecoderCounters?.renderedOutputBufferCount ?: 0
                val frameDecoded = renderedFirstFrameSeq > seekBaselineFirstFrameSeq ||
                    renderedNow > seekBaselineRenderedFrames ||
                    exoPlayer.videoFormat == null
                val postReadyFallbackMs = when {
                    exoPlayer.videoFormat == null -> 260L
                    shouldResumePlayAfterSync -> 2_800L
                    else -> 500L
                }
                if (resumeSeekTargetMs <= 1000L && positionedOk && (frameDecoded || postReadyElapsed >= postReadyFallbackMs)) {
                    break
                }
                if (nowMs - waitStart >= 5_500L) {
                    if (positionedOk && resumeSeekTargetMs > 1000L) {
                        resumeSeekTargetMs = 0L
                    }
                    if (resumeSeekTargetMs <= 1000L && (frameDecoded || postReadyElapsed >= postReadyFallbackMs)) {
                        break
                    }
                }
            } else {
                readyAtMs = -1L
            }

            if ((!isResolvingStream && seekableRescuePendingTargetMs <= 0L && nowMs - waitStart >= maxSyncWaitMs) ||
                nowMs - waitStart >= 24_000L
            ) {
                break
            }
            delay(16L)
        }
        val finalExpectedMs = pendingVodSeekTargetMs.takeIf { it > 1000L } ?: resumeSeekTargetMs
        pendingVodSeekTargetMs = -1L
        if (isResolvingStream || seekableRescuePendingTargetMs > 0L) {
            return@LaunchedEffect
        }
        exoPlayer.volume = 1f
        expectResumeSeekDiscontinuity = false
        isWaitingResumeSync = false
        isWaitingSeekSync = false
        if (exoPlayer.playbackState == Player.STATE_READY && !isResolvingStream) {
            val finalPos = exoPlayer.currentPosition.coerceAtLeast(0L)
            if (finalExpectedMs > 3_000L &&
                VodSubtitleSupport.didVodSeekSnapBack(finalPos, finalExpectedMs) &&
                lastCommittedVodSeekTargetMs > 3_000L
            ) {
                if (!snapRecoverTriggered) {
                    recoverVodSeekSnap(lastCommittedVodSeekTargetMs)
                }
            } else if (!VodSubtitleSupport.didVodSeekSnapBack(finalPos, finalExpectedMs)) {
                hasRenderedCurrentStreamFrame = true
                resumeSeekTargetMs = 0L
                isBuffering = false
            }
        }
    }

    // Synchronize Live TV first video frame before unmuting audio or lifting loader (prevents audio-only / frozen frame)
    LaunchedEffect(isWaitingLiveFrameSync, liveFrameSyncNonce, activeTarget, exoPlayer) {
        if (!isWaitingLiveFrameSync || activeTarget !is PlayerTarget.Live) return@LaunchedEffect

        val readyWaitStart = System.currentTimeMillis()
        while (isWaitingLiveFrameSync && exoPlayer.playbackState != Player.STATE_READY) {
            if (exoPlayer.playbackState == Player.STATE_ENDED || errorMessage != null) {
                exoPlayer.volume = 1f
                isWaitingLiveFrameSync = false
                isBuffering = false
                return@LaunchedEffect
            }
            if (System.currentTimeMillis() - readyWaitStart >= 7_000L) break
            delay(25L)
        }

        val frameWaitStart = System.currentTimeMillis()
        val initialDropped = exoPlayer.videoDecoderCounters?.droppedBufferCount ?: 0
        while (isWaitingLiveFrameSync) {
            val elapsed = System.currentTimeMillis() - frameWaitStart
            val renderedNow = exoPlayer.videoDecoderCounters?.renderedOutputBufferCount ?: 0
            val droppedNow = exoPlayer.videoDecoderCounters?.droppedBufferCount ?: 0
            val hasAudioOnlyStream = exoPlayer.videoFormat == null &&
                exoPlayer.currentTracks.groups.any { it.type == C.TRACK_TYPE_AUDIO }
            val posAdvancing = exoPlayer.isPlaying && exoPlayer.currentPosition > 150L
            val frameReady = hasRenderedCurrentStreamFrame ||
                renderedNow > liveBaselineRenderedFrames ||
                droppedNow > initialDropped ||
                hasAudioOnlyStream ||
                posAdvancing
            if (exoPlayer.playbackState == Player.STATE_READY && frameReady) {
                hasRenderedCurrentStreamFrame = true
                break
            }
            if (exoPlayer.playbackState == Player.STATE_ENDED ||
                errorMessage != null ||
                elapsed >= 9_000L
            ) {
                break
            }
            delay(25L)
        }

        val finalRenderedNow = exoPlayer.videoDecoderCounters?.renderedOutputBufferCount ?: 0
        val finalDroppedNow = exoPlayer.videoDecoderCounters?.droppedBufferCount ?: 0
        val finalPosAdvancing = exoPlayer.isPlaying && exoPlayer.currentPosition > 150L
        val timedOutWithoutVideoFrame = exoPlayer.playbackState == Player.STATE_READY &&
            exoPlayer.videoFormat != null &&
            !hasRenderedCurrentStreamFrame &&
            finalRenderedNow <= liveBaselineRenderedFrames &&
            finalDroppedNow <= initialDropped &&
            !finalPosAdvancing &&
            errorMessage == null

        if (timedOutWithoutVideoFrame) {
            isWaitingLiveFrameSync = false
            isBuffering = true
            val backups = resolvedStream?.backupUrls.orEmpty()
            if (liveAutoRecoveryCount >= 1) {
                liveDecoderPossiblyWedged = true
                exoPlayer.volume = 0f
                LiveHlsBufferInterceptor.resetSession(cancelConnections = true)
                DnsXResolver.cancelAndCloseLiveStreamConnections()
                playerInstanceNonce += 1
            }
            if (activeStreamOverrideUrl == null && backupIndex + 1 < backups.size) {
                liveAutoRecoveryCount += 1
                backupIndex += 1
            } else if (liveAutoRecoveryCount < 6) {
                if (liveAutoRecoveryCount >= 1) {
                    autoResetNextRetry = true
                }
                liveAutoRecoveryCount += 1
                activeStreamOverrideUrl = null
                activeVariantHeaders = null
                retryCounter += 1
            } else {
                isBuffering = false
                exoPlayer.volume = 1f
                errorMessage = "La señal no mostró imagen. Pulsa Reintentar o cambia de canal."
                showOsd = true
            }
        } else {
            exoPlayer.volume = 1f
            exoPlayer.playWhenReady = true
            isWaitingLiveFrameSync = false
            if (exoPlayer.playbackState == Player.STATE_READY && !isResolvingStream) {
                hasRenderedCurrentStreamFrame = true
                liveRebufferBaselineFrames = -1
                liveDecoderPossiblyWedged = false
                isBuffering = false
            }
        }
    }

    // Transparently recover active Live TV (or stalled/errored VOD) on OS network switches (Wi-Fi <-> 4G/5G)
    LaunchedEffect(networkChangeVersion, activeTarget) {
        if (networkChangeVersion <= handledNetworkChangeVersion) return@LaunchedEffect
        handledNetworkChangeVersion = networkChangeVersion
        liveAutoRecoveryCount = 0
        if (activeTarget is PlayerTarget.Live) {
            val hadError = errorMessage != null
            errorMessage = null
            LiveHlsBufferInterceptor.resetSession(cancelConnections = true)
            delay(180L)
            if (isResolvingStream || hadError || resolvedStream == null || exoPlayer.playbackState == Player.STATE_IDLE) {
                activeStreamOverrideUrl = null
                activeVariantHeaders = null
                retryCounter += 1
            } else {
                isBuffering = true
                exoPlayer.seekToDefaultPosition()
                exoPlayer.prepare()
                exoPlayer.playWhenReady = true
                delay(1_800L)
                if (!exoPlayer.isPlaying && !isResolvingStream && errorMessage == null) {
                    activeStreamOverrideUrl = null
                    activeVariantHeaders = null
                    retryCounter += 1
                }
            }
        } else if (activeTarget is PlayerTarget.Vod) {
            val stalledOrErrored = errorMessage != null ||
                exoPlayer.playbackState == Player.STATE_IDLE ||
                isBuffering ||
                !exoPlayer.isPlaying
            if (stalledOrErrored) {
                val curPos = exoPlayer.currentPosition.coerceAtLeast(0L)
                val preserved = lastCommittedVodSeekTargetMs.takeIf { it > 1000L }
                    ?: maxOf(currentPosMs, lastObservedVodPosMsHolder[0]).takeIf { it > 1000L }
                    ?: resumeSeekTargetMs
                val recoveryPos = if (curPos > 1_000L) curPos else preserved
                if (recoveryPos > 1_000L) {
                    resumeSeekTargetMs = recoveryPos
                }
                val hadError = errorMessage != null
                errorMessage = null
                delay(180L)
                if (hadError || resolvedStream == null || exoPlayer.playbackState == Player.STATE_IDLE) {
                    retryCounter += 1
                } else {
                    exoPlayer.prepare()
                    exoPlayer.playWhenReady = true
                }
            }
        }
    }

    // Background prewarm next VOD episode once active VOD playback renders cleanly (never prewarm Live channels)
    LaunchedEffect(hasRenderedCurrentStreamFrame, activeTarget, resolvedStream, effectiveVodItem) {
        if (!hasRenderedCurrentStreamFrame || resolvedStream == null) return@LaunchedEffect
        val current = activeTarget as? PlayerTarget.Vod ?: return@LaunchedEffect
        val baseItem = effectiveVodItem ?: current.item
        val nextEp = VodSubtitleSupport.findNextDistinctEpisode(baseItem, current.episode)
        if (nextEp != null) {
            delay(1_500L)
            onPrewarmNextVodEpisode(baseItem, nextEp)
        }
    }

    // Safety fallback so initial Live TV and VOD streams never get stuck behind loader once ready/playing
    LaunchedEffect(isBuffering, hasRenderedCurrentStreamFrame, isWaitingResumeSync, isWaitingSeekSync, isWaitingLiveFrameSync, isResolvingStream, activeTarget, resolvedStream, exoPlayer) {
        if (activeTarget is PlayerTarget.Vod &&
            (isBuffering || !hasRenderedCurrentStreamFrame) &&
            !isWaitingResumeSync &&
            !isWaitingSeekSync &&
            !isResolvingStream &&
            resolvedStream != null &&
            errorMessage == null
        ) {
            val startWaitMs = System.currentTimeMillis()
            var readyPlayingSinceMs = 0L
            while ((isBuffering || !hasRenderedCurrentStreamFrame) &&
                !isWaitingResumeSync &&
                !isWaitingSeekSync &&
                errorMessage == null &&
                System.currentTimeMillis() - startWaitMs < 25_000L
            ) {
                val nowMs = System.currentTimeMillis()
                val renderedNow = exoPlayer.videoDecoderCounters?.renderedOutputBufferCount ?: 0
                val frameDecoded = hasRenderedCurrentStreamFrame ||
                    exoPlayer.videoFormat == null ||
                    renderedNow > vodBaselineRenderedFrames
                if (exoPlayer.playbackState == Player.STATE_READY &&
                    frameDecoded &&
                    (exoPlayer.isPlaying || !exoPlayer.playWhenReady)
                ) {
                    hasRenderedCurrentStreamFrame = true
                    isBuffering = false
                    return@LaunchedEffect
                }
                if (exoPlayer.playbackState == Player.STATE_READY && exoPlayer.isPlaying && exoPlayer.videoFormat != null) {
                    if (readyPlayingSinceMs == 0L) {
                        readyPlayingSinceMs = nowMs
                    } else if (nowMs - readyPlayingSinceMs >= 4_500L) {
                        break
                    }
                } else {
                    readyPlayingSinceMs = 0L
                }
                delay(50L)
            }
            val finalRendered = exoPlayer.videoDecoderCounters?.renderedOutputBufferCount ?: 0
            if (exoPlayer.playbackState == Player.STATE_READY &&
                (hasRenderedCurrentStreamFrame || exoPlayer.videoFormat == null || finalRendered > vodBaselineRenderedFrames)
            ) {
                hasRenderedCurrentStreamFrame = true
                if (exoPlayer.isPlaying) isBuffering = false
            } else if (readyPlayingSinceMs > 0L &&
                System.currentTimeMillis() - readyPlayingSinceMs >= 4_500L &&
                exoPlayer.playbackState == Player.STATE_READY &&
                exoPlayer.isPlaying &&
                exoPlayer.videoFormat != null &&
                !hasRenderedCurrentStreamFrame
            ) {
                // Decoder produced 0 frames while playing: treat as wedged initial decoder and recover cleanly
                val curPos = exoPlayer.currentPosition.coerceAtLeast(0L)
                val vodTarget = activeTarget as PlayerTarget.Vod
                val backups = resolvedStream?.backupUrls.orEmpty()
                hasRenderedCurrentStreamFrame = false
                isBuffering = true
                exoPlayer.volume = 0f
                if (curPos > 1_000L) resumeSeekTargetMs = curPos
                playerInstanceNonce += 1
                if (vodFreezeRecoveryCount < 4) {
                    vodFreezeRecoveryCount += 1
                    if (activeStreamOverrideUrl == null && backupIndex + 1 < backups.size) {
                        backupIndex += 1
                    } else {
                        VodMediaCache.invalidateResolvedStream(vodTarget.item.id, vodTarget.episode?.id)
                        autoResetNextRetry = true
                        activeStreamOverrideUrl = null
                        activeAudioOverrideUrl = null
                        activeAudioOverrideHeaders = null
                        activeVariantHeaders = null
                        retryCounter += 1
                    }
                } else {
                    hasRenderedCurrentStreamFrame = true
                    isBuffering = false
                    exoPlayer.volume = 1f
                }
            }
        } else if (activeTarget is PlayerTarget.Live &&
            isBuffering &&
            !isWaitingLiveFrameSync &&
            !isResolvingStream &&
            resolvedStream != null &&
            errorMessage == null
        ) {
            val startWaitMs = System.currentTimeMillis()
            var nudgedPrepare = false
            while (isBuffering && !isWaitingLiveFrameSync && !isResolvingStream && errorMessage == null && System.currentTimeMillis() - startWaitMs < 4_500L) {
                val elapsed = System.currentTimeMillis() - startWaitMs
                if (!nudgedPrepare && elapsed >= 350L && exoPlayer.playbackState == Player.STATE_IDLE && exoPlayer.mediaItemCount > 0) {
                    nudgedPrepare = true
                    runCatching {
                        exoPlayer.prepare()
                        exoPlayer.playWhenReady = true
                    }
                }
                val renderedNow = exoPlayer.videoDecoderCounters?.renderedOutputBufferCount ?: 0
                if (renderedNow > liveBaselineRenderedFrames || (exoPlayer.isPlaying && exoPlayer.currentPosition > 300L)) {
                    hasRenderedCurrentStreamFrame = true
                }
                val freshAfterRebuffer = liveRebufferBaselineFrames < 0 || renderedNow > liveRebufferBaselineFrames
                val videoReady = exoPlayer.videoFormat == null || (hasRenderedCurrentStreamFrame && freshAfterRebuffer)
                if (exoPlayer.playbackState == Player.STATE_READY &&
                    videoReady &&
                    (exoPlayer.isPlaying || hasRenderedCurrentStreamFrame || (exoPlayer.videoFormat == null && exoPlayer.playWhenReady))
                ) {
                    liveRebufferBaselineFrames = -1
                    liveDecoderPossiblyWedged = false
                    if (exoPlayer.volume < 0.99f) exoPlayer.volume = 1f
                    isBuffering = false
                    return@LaunchedEffect
                }
                delay(50L)
            }
            if (!isWaitingLiveFrameSync &&
                !isResolvingStream &&
                errorMessage == null &&
                exoPlayer.playbackState == Player.STATE_READY &&
                (exoPlayer.isPlaying || exoPlayer.playWhenReady)
            ) {
                hasRenderedCurrentStreamFrame = true
                liveRebufferBaselineFrames = -1
                liveDecoderPossiblyWedged = false
                if (exoPlayer.volume < 0.99f) exoPlayer.volume = 1f
                isBuffering = false
            }
        }
    }

    // Guarantee in-place audio or variant switches never freeze the loader or leave SeekParameters altered
    LaunchedEffect(isInPlaceAudioSwitch, audioSwitchNonce, exoPlayer) {
        if (!isInPlaceAudioSwitch) return@LaunchedEffect
        delay(1_200L)
        isInPlaceAudioSwitch = false
        if (!isWaitingResumeSync && !isWaitingSeekSync) {
            exoPlayer.setSeekParameters(
                if (activeTarget is PlayerTarget.Vod) vodInteractiveSeekParams else SeekParameters.DEFAULT
            )
        }
        if (exoPlayer.playbackState == Player.STATE_READY) {
            isBuffering = false
        }
    }

    LaunchedEffect(isInPlaceVodSwitch, variantSelectionNonce, subtitleReloadNonce, exoPlayer) {
        if (!isInPlaceVodSwitch) return@LaunchedEffect
        delay(1_800L)
        isInPlaceVodSwitch = false
        if (!isWaitingResumeSync && !isWaitingSeekSync) {
            exoPlayer.setSeekParameters(
                if (activeTarget is PlayerTarget.Vod) vodInteractiveSeekParams else SeekParameters.DEFAULT
            )
        }
        if (exoPlayer.playbackState == Player.STATE_READY) {
            isBuffering = false
        }
    }

    // Enhanced Buffering + Video-Freeze Watchdog:
    // Detects BOTH timeline stalls AND frozen video decoders where audio continues playing.
    LaunchedEffect(activeTarget, resolvedStream, backupIndex, isResolvingStream, errorMessage, exoPlayer) {
        if (resolvedStream == null || isResolvingStream || errorMessage != null) return@LaunchedEffect
        var lastObservedPos = exoPlayer.currentPosition.coerceAtLeast(0L)
        var lastBufferedPos = exoPlayer.bufferedPosition.coerceAtLeast(0L)
        var lastRenderedFrames = exoPlayer.videoDecoderCounters?.renderedOutputBufferCount ?: -1
        var lastDroppedFrames = exoPlayer.videoDecoderCounters?.droppedBufferCount ?: -1
        var lastSkippedFrames = exoPlayer.videoDecoderCounters?.skippedOutputBufferCount ?: -1
        var stalledSeconds = 0
        var activeBufferingSeconds = 0
        var frozenBufferSeconds = 0
        var videoFreezeSeconds = 0
        var steadyAdvanceMs = 0L

        while (true) {
            delay(1000L)
            val state = exoPlayer.playbackState
            val playing = exoPlayer.isPlaying
            val wantPlay = exoPlayer.playWhenReady
            val nowPos = exoPlayer.currentPosition.coerceAtLeast(0L)
            val nowBufferedPos = exoPlayer.bufferedPosition.coerceAtLeast(0L)
            val counters = exoPlayer.videoDecoderCounters
            val renderedNow = counters?.renderedOutputBufferCount ?: -1
            val droppedNow = counters?.droppedBufferCount ?: -1
            val skippedNow = counters?.skippedOutputBufferCount ?: -1

            if (state == Player.STATE_ENDED ||
                (state == Player.STATE_IDLE && !wantPlay) ||
                (!wantPlay && !playing && state == Player.STATE_READY) ||
                isScrubbing ||
                isWaitingResumeSync ||
                isWaitingSeekSync ||
                isInPlaceAudioSwitch ||
                isInPlaceVodSwitch
            ) {
                stalledSeconds = 0
                activeBufferingSeconds = 0
                frozenBufferSeconds = 0
                videoFreezeSeconds = 0
                lastObservedPos = nowPos
                lastBufferedPos = nowBufferedPos
                lastRenderedFrames = renderedNow
                lastDroppedFrames = droppedNow
                lastSkippedFrames = skippedNow
                continue
            }

            val delta = nowPos - lastObservedPos
            val hasVideoTrack = exoPlayer.videoFormat != null
            val msSinceUserSeek = if (lastUserVodSeekAtMs > 0L) {
                System.currentTimeMillis() - lastUserVodSeekAtMs
            } else {
                Long.MAX_VALUE
            }
            val inPostSeekGrace = activeTarget is PlayerTarget.Vod && msSinceUserSeek in 0L..16_000L
            val recentUserVodSeek = inPostSeekGrace

            val canWatchVodFreeze = activeTarget is PlayerTarget.Vod &&
                !recentUserVodSeek &&
                resumeSeekTargetMs <= 1000L &&
                lastCommittedVodSeekTargetMs <= 1000L
            val freezeDeltaThreshold = if (activeTarget is PlayerTarget.Vod) 400L else 150L
            if (activeTarget is PlayerTarget.Live &&
                !isWaitingLiveFrameSync &&
                !isResolvingStream &&
                state == Player.STATE_READY &&
                playing &&
                delta > freezeDeltaThreshold &&
                hasVideoTrack &&
                VodSubtitleSupport.isVodVideoDecoderActuallyFrozen(
                    renderedNow = renderedNow,
                    lastRenderedFrames = lastRenderedFrames,
                    droppedNow = droppedNow,
                    lastDroppedFrames = lastDroppedFrames,
                    skippedNow = skippedNow,
                    lastSkippedFrames = lastSkippedFrames
                )
            ) {
                videoFreezeSeconds += 1
            } else if (canWatchVodFreeze &&
                state == Player.STATE_READY &&
                playing &&
                delta > freezeDeltaThreshold &&
                hasVideoTrack &&
                VodSubtitleSupport.isVodVideoDecoderActuallyFrozen(
                    renderedNow = renderedNow,
                    lastRenderedFrames = lastRenderedFrames,
                    droppedNow = droppedNow,
                    lastDroppedFrames = lastDroppedFrames,
                    skippedNow = skippedNow,
                    lastSkippedFrames = lastSkippedFrames
                )
            ) {
                videoFreezeSeconds += 1
            } else {
                videoFreezeSeconds = 0
            }

            if (activeTarget is PlayerTarget.Live &&
                liveRebufferBaselineFrames >= 0 &&
                renderedNow > liveRebufferBaselineFrames &&
                state == Player.STATE_READY &&
                !isWaitingLiveFrameSync
            ) {
                liveRebufferBaselineFrames = -1
                liveDecoderPossiblyWedged = false
                if (exoPlayer.volume < 0.99f) exoPlayer.volume = 1f
                isBuffering = false
            }

            if (activeTarget is PlayerTarget.Live && videoFreezeSeconds >= 10) {
                videoFreezeSeconds = 0
                stalledSeconds = 0
                liveDecoderPossiblyWedged = true
                hasRenderedCurrentStreamFrame = false
                liveRebufferBaselineFrames = -1
                isBuffering = true
                exoPlayer.volume = 0f
                LiveHlsBufferInterceptor.resetSession(cancelConnections = true)
                val failingLiveUrl = activeStreamOverrideUrl
                    ?: resolvedStream?.backupUrls?.getOrNull(backupIndex)?.url
                    ?: resolvedStream?.url
                    ?: ""
                if (failingLiveUrl.isNotBlank()) {
                    VodMediaCache.markVodCdnHostDegraded(failingLiveUrl, cooldownMs = 6_000L)
                }
                DnsXResolver.clearCache(runCatching { Uri.parse(failingLiveUrl).host }.getOrNull())
                val backups = resolvedStream?.backupUrls.orEmpty()
                if (activeStreamOverrideUrl == null && backupIndex + 1 < backups.size && liveAutoRecoveryCount == 0) {
                    liveAutoRecoveryCount += 1
                    backupIndex += 1
                } else {
                    playerInstanceNonce += 1
                    if (activeStreamOverrideUrl == null && backupIndex + 1 < backups.size) {
                        DnsXResolver.cancelAndCloseLiveStreamConnections()
                        backupIndex += 1
                    } else if (liveAutoRecoveryCount < 6) {
                        if (liveAutoRecoveryCount >= 1) {
                            autoResetNextRetry = true
                        }
                        DnsXResolver.cancelAndCloseLiveStreamConnections()
                        liveAutoRecoveryCount += 1
                        activeStreamOverrideUrl = null
                        activeVariantHeaders = null
                        retryCounter += 1
                    } else {
                        isBuffering = false
                        exoPlayer.volume = 1f
                        errorMessage = "La imagen se detuvo. Pulsa Reintentar o cambia de canal."
                        showOsd = true
                    }
                }
                lastObservedPos = nowPos
                lastRenderedFrames = renderedNow
                lastDroppedFrames = droppedNow
                lastSkippedFrames = skippedNow
                continue
            } else if (activeTarget is PlayerTarget.Vod && videoFreezeSeconds >= 18) {
                videoFreezeSeconds = 0
                stalledSeconds = 0
                val vodTarget = activeTarget as PlayerTarget.Vod
                if (vodFreezeRecoveryCount < 4) {
                    vodFreezeRecoveryCount += 1
                    hasRenderedCurrentStreamFrame = false
                    isBuffering = true
                    exoPlayer.volume = 0f
                    val recoveryPos = VodSubtitleSupport.preserveVodSeekRecoveryPositionMs(
                        currentPosMs = nowPos,
                        lastSavedPosMs = maxOf(currentPosMs, lastObservedVodPosMsHolder[0]),
                        resumeSeekTargetMs = resumeSeekTargetMs,
                        lastCommittedSeekTargetMs = lastCommittedVodSeekTargetMs,
                        msSinceLastUserSeek = System.currentTimeMillis() - lastUserVodSeekAtMs
                    )
                    resumeSeekTargetMs = recoveryPos
                    resumeSeekAttempts = 0
                    playerInstanceNonce += 1
                    val backups = resolvedStream?.backupUrls.orEmpty()
                    if (activeStreamOverrideUrl == null && backupIndex + 1 < backups.size && vodFreezeRecoveryCount <= 2) {
                        backupIndex += 1
                    } else {
                        VodMediaCache.invalidateResolvedStream(vodTarget.item.id, vodTarget.episode?.id)
                        autoResetNextRetry = true
                        activeStreamOverrideUrl = null
                        activeAudioOverrideUrl = null
                        activeAudioOverrideHeaders = null
                        activeVariantHeaders = null
                        retryCounter += 1
                    }
                } else {
                    isBuffering = false
                    isWaitingResumeSync = false
                    isWaitingSeekSync = false
                    pendingVodSeekTargetMs = -1L
                    lastCommittedVodSeekTargetMs = -1L
                    resumeSeekTargetMs = 0L
                    exoPlayer.volume = 1f
                    errorMessage = "La imagen se detuvo. Pulsa Reintentar para recargar el video."
                    showOsd = true
                }
                lastObservedPos = nowPos
                lastRenderedFrames = renderedNow
                lastDroppedFrames = droppedNow
                lastSkippedFrames = skippedNow
                continue
            }

            if (state == Player.STATE_READY && playing && delta > 150L) {
                stalledSeconds = 0
                activeBufferingSeconds = 0
                frozenBufferSeconds = 0
                steadyAdvanceMs += delta.coerceAtMost(2_000L)
                val shouldResetCounters = if (activeTarget is PlayerTarget.Vod) {
                    VodSubtitleSupport.shouldResetVodRecoveryCounters(steadyAdvanceMs)
                } else {
                    steadyAdvanceMs >= 4_000L
                }
                if (shouldResetCounters) {
                    liveAutoRecoveryCount = 0
                    vodFreezeRecoveryCount = 0
                    vodSeekSnapRetryCount = 0
                    prematureEndReconnectedKey = ""
                    prematureEndReconnectCount = 0
                }
            } else if (!isResolvingStream && wantPlay && (state == Player.STATE_BUFFERING || state == Player.STATE_IDLE || !playing || delta <= 50L)) {
                if (state == Player.STATE_IDLE && stalledSeconds == 3 && exoPlayer.mediaItemCount > 0) {
                    runCatching {
                        exoPlayer.prepare()
                        exoPlayer.playWhenReady = true
                    }
                }
                val vodTargetNow = activeTarget as? PlayerTarget.Vod
                val isYouTubeVod = vodTargetNow?.item?.isYouTube == true
                if (VodSubtitleSupport.isActivelyBufferingVodDownload(
                        isVodTarget = vodTargetNow != null,
                        isYouTubeVod = isYouTubeVod,
                        isBufferingState = state == Player.STATE_BUFFERING,
                        nowBufferedPosMs = nowBufferedPos,
                        lastBufferedPosMs = lastBufferedPos,
                        activeBufferingSeconds = activeBufferingSeconds
                    ) || VodSubtitleSupport.isActivelyBufferingLiveDownload(
                        isLiveTarget = activeTarget is PlayerTarget.Live,
                        isBufferingState = state == Player.STATE_BUFFERING,
                        nowBufferedPosMs = nowBufferedPos,
                        lastBufferedPosMs = lastBufferedPos,
                        activeBufferingSeconds = activeBufferingSeconds
                    )
                ) {
                    activeBufferingSeconds += 1
                    stalledSeconds = 0
                    steadyAdvanceMs = 0L
                    lastObservedPos = nowPos
                    lastBufferedPos = nowBufferedPos
                    lastRenderedFrames = renderedNow
                    lastDroppedFrames = droppedNow
                    lastSkippedFrames = skippedNow
                    continue
                }
                stalledSeconds += 1
                steadyAdvanceMs = 0L
                val effectiveVodDurMs = maxOf(
                    durationMs,
                    vodTargetNow?.item?.durationMinutes?.toLong()?.times(60_000L) ?: 0L,
                    vodTargetNow?.item?.youtubeDurationSeconds?.toLong()?.times(1_000L) ?: 0L
                )
                val isLongYouTubeVod = isYouTubeVod &&
                    vodTargetNow?.item?.isYouTubeLive != true &&
                    effectiveVodDurMs >= 45L * 60_000L
                val activeUrlNow = (activeStreamOverrideUrl
                    ?: resolvedStream?.backupUrls?.getOrNull(backupIndex)?.url
                    ?: resolvedStream?.url).orEmpty().lowercase()
                val activeIsHlsNow = ".m3u8" in activeUrlNow ||
                    resolvedStream?.mimeType?.contains("mpegurl", ignoreCase = true) == true
                val inInitialVodPrep = activeTarget is PlayerTarget.Vod &&
                    !hasRenderedCurrentStreamFrame &&
                    nowPos <= 1_500L
                val bufferedLeadMs = (nowBufferedPos - nowPos).coerceAtLeast(0L)
                if (isYouTubeVod &&
                    !activeIsHlsNow &&
                    !inInitialVodPrep &&
                    !inPostSeekGrace &&
                    state == Player.STATE_BUFFERING &&
                    nowBufferedPos <= lastBufferedPos + 150L &&
                    bufferedLeadMs < 1_000L
                ) {
                    frozenBufferSeconds += 1
                } else {
                    frozenBufferSeconds = 0
                }
                val switchThreshold = if (activeTarget is PlayerTarget.Live) {
                    14
                } else {
                    VodSubtitleSupport.resolveVodStallThresholdSeconds(
                        isYouTubeVod = isYouTubeVod,
                        isLongYouTubeVod = isLongYouTubeVod,
                        inInitialVodPrep = inInitialVodPrep,
                        inPostSeekGrace = inPostSeekGrace
                    )
                }

                // Never force seekToDefaultPosition() on transient Live TV stalls;
                // it destroys the monotonic HLS sequence state and resets ExoPlayer's buffer.
                if (stalledSeconds >= switchThreshold ||
                    (isYouTubeVod && !activeIsHlsNow && !inInitialVodPrep && !inPostSeekGrace && frozenBufferSeconds >= 8)
                ) {
                    stalledSeconds = 0
                    frozenBufferSeconds = 0
                    LiveHlsBufferInterceptor.resetSession()
                    val activeHost = runCatching {
                        Uri.parse(activeStreamOverrideUrl ?: resolvedStream?.url ?: "").host
                    }.getOrNull()
                    DnsXResolver.clearCache(activeHost)
                    val canStepDownLiveQuality = activeTarget is PlayerTarget.Live &&
                        !userExplicitVideoOverride &&
                        selectedLiveVariantTrackIndex == null &&
                        !manualAutoSelected &&
                        qualityVariants.size > 1 &&
                        liveAutoRecoveryCount >= 1
                    val lowerVariantEntry = if (canStepDownLiveQuality) {
                        val curIdx = selectedVariantIndex?.takeIf { it in qualityVariants.indices }
                            ?: resolvedStream?.selectedTrackIndex?.takeIf { it in qualityVariants.indices }
                            ?: -1
                        val currentH = qualityVariants.getOrNull(curIdx)?.heightPx
                            ?: effectivePrefNow.takeIf { it > 0 }
                            ?: 1080
                        qualityVariants.withIndex()
                            .filter { (_, v) -> v.heightPx in 1 until currentH && v.streamUrl.isNotBlank() }
                            .maxByOrNull { (_, v) -> v.heightPx }
                    } else {
                        null
                    }
                    val vodTarget = activeTarget as? PlayerTarget.Vod
                    if (vodTarget != null && vodTarget.item.isYouTube && !inPostSeekGrace && !isLongYouTubeVod && !activeIsHlsNow) {
                        val ytVidId = vodTarget.item.youtubeVideoId.ifBlank { vodTarget.item.id }
                        YouTubeStrategyHealth.markProgressiveStalled(ytVidId)
                    }
                    val isStaleVodToken = vodTarget != null && VodSubtitleSupport.isVodStreamTokenStale(
                        isYouTubeVod = vodTarget.item.isYouTube,
                        blockedError = false,
                        streamAgeMs = System.currentTimeMillis() - streamResolvedAtMs,
                        isYouTubeUrlExpiringSoon = YouTubeStrategyHealth.isStreamUrlExpiredOrExpiringSoon(
                            activeStreamOverrideUrl ?: resolvedStream?.url
                        )
                    )
                    val backups = resolvedStream?.backupUrls.orEmpty()
                    val nextBackupIdx = if (activeStreamOverrideUrl == null && backupIndex + 1 < backups.size) {
                        val preferMp4OverHlsForLongVod = isLongYouTubeVod
                        val selectedCandidate = if (vodTarget?.item?.isYouTube == true) {
                            ((backupIndex + 1) until backups.size).firstOrNull { idx ->
                                val isM3u8 = ".m3u8" in backups[idx].url.lowercase()
                                if (preferMp4OverHlsForLongVod) !isM3u8 else isM3u8
                            }
                        } else null
                        selectedCandidate ?: (backupIndex + 1)
                    } else null
                    val isStaleLiveToken = activeTarget is PlayerTarget.Live &&
                        (System.currentTimeMillis() - streamResolvedAtMs) >= 75L * 60_000L
                    if (lowerVariantEntry != null) {
                        liveAutoRecoveryCount += 1
                        pendingExplicitPrefHeight = lowerVariantEntry.value.heightPx
                        activeVariantLabel = lowerVariantEntry.value.label
                        selectedVariantIndex = lowerVariantEntry.index
                        activeVariantHeaders = lowerVariantEntry.value.headers.takeIf { it.isNotEmpty() }
                        activeStreamOverrideUrl = lowerVariantEntry.value.streamUrl
                        variantSelectionNonce += 1
                    } else if (!isStaleVodToken && !isStaleLiveToken && nextBackupIdx != null) {
                        if (vodTarget != null) {
                            val failingUrl = activeStreamOverrideUrl
                                ?: backups.getOrNull(backupIndex)?.url
                                ?: resolvedStream?.url
                            if (!vodTarget.item.isYouTube && !failingUrl.isNullOrBlank()) {
                                VodMediaCache.markVodCdnHostDegraded(failingUrl)
                            }
                            DnsXResolver.evictVodConnections()
                            val recoveryPos = VodSubtitleSupport.preserveVodSeekRecoveryPositionMs(
                                currentPosMs = nowPos,
                                lastSavedPosMs = maxOf(currentPosMs, lastObservedVodPosMsHolder[0]),
                                resumeSeekTargetMs = resumeSeekTargetMs,
                                lastCommittedSeekTargetMs = lastCommittedVodSeekTargetMs,
                                msSinceLastUserSeek = System.currentTimeMillis() - lastUserVodSeekAtMs
                            )
                            if (recoveryPos > 1000L) {
                                resumeSeekTargetMs = recoveryPos
                            }
                            if (vodTarget.item.isYouTube) {
                                hasRenderedCurrentStreamFrame = false
                                playerInstanceNonce += 1
                            }
                        } else if (activeTarget is PlayerTarget.Live) {
                            val failingLiveUrl = activeStreamOverrideUrl
                                ?: backups.getOrNull(backupIndex)?.url
                                ?: resolvedStream?.url
                            if (!failingLiveUrl.isNullOrBlank()) {
                                VodMediaCache.markVodCdnHostDegraded(failingLiveUrl, cooldownMs = 6_000L)
                            }
                            DnsXResolver.cancelAndCloseLiveStreamConnections()
                        }
                        backupIndex = nextBackupIdx
                    } else if (liveAutoRecoveryCount < 6) {
                        if ((vodTarget != null && (vodTarget.item.isYouTube || isStaleVodToken || liveAutoRecoveryCount >= 1)) ||
                            (activeTarget is PlayerTarget.Live && liveAutoRecoveryCount >= 1)
                        ) {
                            autoResetNextRetry = true
                        }
                        if ((activeTarget is PlayerTarget.Live && liveAutoRecoveryCount >= 2 && !hasRenderedCurrentStreamFrame) ||
                            (vodTarget != null && (vodTarget.item.isYouTube || liveAutoRecoveryCount >= 1))
                        ) {
                            liveDecoderPossiblyWedged = true
                            hasRenderedCurrentStreamFrame = false
                            liveRebufferBaselineFrames = -1
                            playerInstanceNonce += 1
                        }
                        if (activeTarget is PlayerTarget.Live) {
                            DnsXResolver.cancelAndCloseLiveStreamConnections()
                        }
                        liveAutoRecoveryCount += 1
                        if (vodTarget != null) {
                            resumeSeekTargetMs = VodSubtitleSupport.preserveVodSeekRecoveryPositionMs(
                                currentPosMs = nowPos,
                                lastSavedPosMs = maxOf(currentPosMs, lastObservedVodPosMsHolder[0]),
                                resumeSeekTargetMs = resumeSeekTargetMs,
                                lastCommittedSeekTargetMs = lastCommittedVodSeekTargetMs,
                                msSinceLastUserSeek = System.currentTimeMillis() - lastUserVodSeekAtMs
                            )
                            val activeUrl = activeStreamOverrideUrl
                                ?: resolvedStream?.backupUrls?.getOrNull(backupIndex)?.url
                                ?: resolvedStream?.url
                            if (!activeUrl.isNullOrBlank() && !vodTarget.item.isYouTube) {
                                VodMediaCache.markVodCdnHostDegraded(activeUrl)
                            }
                            VodMediaCache.invalidateResolvedStream(vodTarget.item.id, vodTarget.episode?.id)
                            DnsXResolver.evictVodConnections()
                            if (isStaleVodToken) {
                                bypassVodCache = true
                            }
                        } else if (activeTarget is PlayerTarget.Live) {
                            val activeUrl = activeStreamOverrideUrl
                                ?: resolvedStream?.backupUrls?.getOrNull(backupIndex)?.url
                                ?: resolvedStream?.url
                            if (!activeUrl.isNullOrBlank()) {
                                VodMediaCache.markVodCdnHostDegraded(activeUrl, cooldownMs = 6_000L)
                            }
                        }
                        activeStreamOverrideUrl = null
                        activeAudioOverrideUrl = null
                        activeAudioOverrideHeaders = null
                        activeVariantHeaders = null
                        retryCounter += 1
                    } else {
                        if (vodTarget != null) {
                            VodMediaCache.invalidateResolvedStream(vodTarget.item.id, vodTarget.episode?.id)
                        }
                        isBuffering = false
                        isWaitingResumeSync = false
                        isWaitingSeekSync = false
                        isWaitingLiveFrameSync = false
                        pendingVodSeekTargetMs = -1L
                        lastCommittedVodSeekTargetMs = -1L
                        resumeSeekTargetMs = 0L
                        exoPlayer.volume = 1f
                        errorMessage = "La señal se detuvo. Pulsa Reintentar o cambia de canal."
                        showOsd = true
                    }
                }
            }
            lastObservedPos = nowPos
            lastBufferedPos = nowBufferedPos
            lastRenderedFrames = renderedNow
            lastDroppedFrames = droppedNow
            lastSkippedFrames = skippedNow
        }
    }

    fun bumpOsd(clearPostSeekFastHide: Boolean = true) {
        if (clearPostSeekFastHide) {
            hideAfterSeekCommit = false
        }
        showSilentVodSeekOverlay = false
        showLiveZapBanner = false
        showOsd = true
        osdInteractionTick++
    }

    fun beginOrStepScrub(newFraction: Float, revealFullOsd: Boolean = true) {
        if (durationMs <= 0L) return
        if (!isScrubbing) {
            pausedForScrub = exoPlayer.isPlaying || isWaitingSeekSync || (shouldResumePlayAfterSync && isWaitingResumeSync)
            if (exoPlayer.isPlaying || exoPlayer.playWhenReady) {
                exoPlayer.pause()
            }
        }
        isWaitingSeekSync = false
        isScrubbing = true
        scrubFraction = newFraction.coerceIn(0f, 1f)
        scrubTick += 1
        if (revealFullOsd) {
            bumpOsd(clearPostSeekFastHide = true)
        } else {
            showOsd = false
            showSilentVodSeekOverlay = true
            silentVodSeekTick += 1L
        }
    }

    fun commitScrubSeek() {
        val playAfter = pausedForScrub || exoPlayer.playWhenReady || isWaitingSeekSync
        val didSeekVod = durationMs > 0L && activeTarget is PlayerTarget.Vod
        val keepSilentMode = !showOsd && showSilentVodSeekOverlay && didSeekVod
        isTouchDraggingSeekbar = false
        isKeyHoldingSeek = false
        if (durationMs > 0L) {
            val targetMs = (scrubFraction * durationMs).toLong().coerceIn(0L, durationMs)
            lastUserVodSeekAtMs = System.currentTimeMillis()
            if (didSeekVod) {
                lastCommittedVodSeekTargetMs = targetMs
                vodSeekSnapRetryCount = 0
            }
            if (didSeekVod && (resolvedStream == null || isResolvingStream || seekableRescuePendingTargetMs > 0L)) {
                shouldResumePlayAfterSync = playAfter
                resumeSeekTargetMs = targetMs
                pendingVodSeekTargetMs = targetMs
                if (seekableRescuePendingTargetMs > 0L) {
                    seekableRescuePendingTargetMs = targetMs
                }
                seekBaselineFirstFrameSeq = renderedFirstFrameSeq
                seekBaselineRenderedFrames = exoPlayer.videoDecoderCounters?.renderedOutputBufferCount ?: 0
                isWaitingResumeSync = targetMs > 1000L
                isWaitingSeekSync = false
                isBuffering = true
                seekSyncNonce += 1
            } else if (didSeekVod &&
                targetMs > 3_000L &&
                exoPlayer.playbackState == Player.STATE_READY &&
                !exoPlayer.isCurrentMediaItemSeekable &&
                recoverVodSeekSnap(targetMs)
            ) {
                shouldResumePlayAfterSync = playAfter
                pendingVodSeekTargetMs = targetMs
                seekBaselineFirstFrameSeq = renderedFirstFrameSeq
                seekBaselineRenderedFrames = exoPlayer.videoDecoderCounters?.renderedOutputBufferCount ?: 0
            } else {
                val curPos = exoPlayer.currentPosition.coerceAtLeast(0L)
                val backBufStart = (curPos - 110_000L).coerceAtLeast(0L)
                val inRamBuffer = didSeekVod &&
                    exoPlayer.playbackState == Player.STATE_READY &&
                    targetMs in backBufStart..exoPlayer.bufferedPosition
                val needVodSeekShield = didSeekVod &&
                    exoPlayer.playbackState != Player.STATE_ENDED &&
                    (!inRamBuffer || !hasRenderedCurrentStreamFrame || (curPos < 2_500L && targetMs > 3_000L))
                resumeSeekTargetMs = 0L
                exoPlayer.setSeekParameters(
                    if (didSeekVod) vodInteractiveSeekParams else SeekParameters.DEFAULT
                )
                isWaitingResumeSync = false
                if (needVodSeekShield) {
                    seekBaselineFirstFrameSeq = renderedFirstFrameSeq
                    seekBaselineRenderedFrames = exoPlayer.videoDecoderCounters?.renderedOutputBufferCount ?: 0
                    pendingVodSeekTargetMs = targetMs
                    shouldResumePlayAfterSync = playAfter
                    isWaitingSeekSync = true
                    isBuffering = true
                    exoPlayer.volume = 0f
                    seekSyncNonce += 1
                } else {
                    pendingVodSeekTargetMs = -1L
                    isWaitingSeekSync = false
                    exoPlayer.volume = 1f
                }
                exoPlayer.seekTo(targetMs)
                if (playAfter) {
                    exoPlayer.play()
                }
            }
            if (didSeekVod) {
                lastObservedVodPosMsHolder[0] = targetMs
            }
            currentPosMs = targetMs
            saveVodProgressSnapshot(targetMs, forceOnSeek = true)
        }
        isScrubbing = false
        pausedForScrub = false
        if (keepSilentMode) {
            hideAfterSeekCommit = false
            showOsd = false
            showSilentVodSeekOverlay = true
            silentVodSeekTick += 1L
        } else {
            hideAfterSeekCommit = playAfter
            bumpOsd(clearPostSeekFastHide = false)
        }
    }

    fun effectiveSeekBasePosMs(): Long = when {
        isScrubbing && durationMs > 0L -> (scrubFraction * durationMs).toLong()
        isWaitingSeekSync && pendingVodSeekTargetMs >= 0L -> pendingVodSeekTargetMs
        resumeSeekTargetMs > 1000L -> resumeSeekTargetMs
        lastCommittedVodSeekTargetMs > 1000L &&
            System.currentTimeMillis() - lastUserVodSeekAtMs < 45_000L &&
            (isBuffering || !isPlaying || exoPlayer.playbackState != Player.STATE_READY ||
                VodSubtitleSupport.didVodSeekSnapBack(exoPlayer.currentPosition.coerceAtLeast(0L), lastCommittedVodSeekTargetMs)) ->
            lastCommittedVodSeekTargetMs
        maxOf(currentPosMs, lastObservedVodPosMsHolder[0]) > 2_500L && exoPlayer.currentPosition <= 2_500L ->
            maxOf(currentPosMs, lastObservedVodPosMsHolder[0])
        else -> exoPlayer.currentPosition.coerceAtLeast(0L)
    }

    fun stepRelativeVodSeek(deltaMs: Long, revealFullOsd: Boolean = true) {
        if (activeTarget !is PlayerTarget.Vod) return
        val basePos = effectiveSeekBasePosMs()
        val rawTargetMs = (basePos + deltaMs).coerceAtLeast(0L)
        val targetMs = if (durationMs > 0L) rawTargetMs.coerceAtMost(durationMs) else rawTargetMs
        val playAfter = pausedForScrub || exoPlayer.isPlaying || exoPlayer.playWhenReady || isWaitingSeekSync
        lastUserVodSeekAtMs = System.currentTimeMillis()
        lastCommittedVodSeekTargetMs = targetMs
        vodSeekSnapRetryCount = 0
        isScrubbing = false
        isTouchDraggingSeekbar = false
        isKeyHoldingSeek = false
        pausedForScrub = false
        if (resolvedStream == null || isResolvingStream || seekableRescuePendingTargetMs > 0L) {
            shouldResumePlayAfterSync = playAfter
            resumeSeekTargetMs = targetMs
            pendingVodSeekTargetMs = targetMs
            if (seekableRescuePendingTargetMs > 0L) {
                seekableRescuePendingTargetMs = targetMs
            }
            seekBaselineFirstFrameSeq = renderedFirstFrameSeq
            seekBaselineRenderedFrames = exoPlayer.videoDecoderCounters?.renderedOutputBufferCount ?: 0
            isWaitingResumeSync = targetMs > 1000L
            isWaitingSeekSync = false
            isBuffering = true
            seekSyncNonce += 1
        } else if (targetMs > 3_000L &&
            exoPlayer.playbackState == Player.STATE_READY &&
            !exoPlayer.isCurrentMediaItemSeekable &&
            recoverVodSeekSnap(targetMs)
        ) {
            shouldResumePlayAfterSync = playAfter
            pendingVodSeekTargetMs = targetMs
            seekBaselineFirstFrameSeq = renderedFirstFrameSeq
            seekBaselineRenderedFrames = exoPlayer.videoDecoderCounters?.renderedOutputBufferCount ?: 0
        } else {
            val curPos = exoPlayer.currentPosition.coerceAtLeast(0L)
            val backBufStart = (curPos - 110_000L).coerceAtLeast(0L)
            val inRamBuffer = exoPlayer.playbackState == Player.STATE_READY &&
                targetMs in backBufStart..exoPlayer.bufferedPosition
            val needVodSeekShield = exoPlayer.playbackState != Player.STATE_ENDED &&
                (!inRamBuffer || !hasRenderedCurrentStreamFrame || (curPos < 2_500L && targetMs > 3_000L))
            resumeSeekTargetMs = 0L
            exoPlayer.setSeekParameters(vodInteractiveSeekParams)
            isWaitingResumeSync = false
            if (needVodSeekShield) {
                seekBaselineFirstFrameSeq = renderedFirstFrameSeq
                seekBaselineRenderedFrames = exoPlayer.videoDecoderCounters?.renderedOutputBufferCount ?: 0
                pendingVodSeekTargetMs = targetMs
                shouldResumePlayAfterSync = playAfter
                isWaitingSeekSync = true
                isBuffering = true
                exoPlayer.volume = 0f
                seekSyncNonce += 1
            } else {
                pendingVodSeekTargetMs = -1L
                isWaitingSeekSync = false
                exoPlayer.volume = 1f
            }
            exoPlayer.seekTo(targetMs)
            if (playAfter) {
                exoPlayer.playWhenReady = true
            }
        }
        lastObservedVodPosMsHolder[0] = targetMs
        currentPosMs = targetMs
        saveVodProgressSnapshot(targetMs, forceOnSeek = true)
        if (revealFullOsd) {
            hideAfterSeekCommit = playAfter
            bumpOsd(clearPostSeekFastHide = false)
        } else {
            hideAfterSeekCommit = false
            showOsd = false
            showSilentVodSeekOverlay = true
            silentVodSeekTick += 1L
        }
    }

    // Commit VOD seek quickly once D-pad key release or touch drag stops moving (never auto-commits mid-hold/drag)
    LaunchedEffect(isScrubbing, scrubTick, isTouchDraggingSeekbar, isKeyHoldingSeek) {
        if (isScrubbing && !isTouchDraggingSeekbar && !isKeyHoldingSeek) {
            delay(160L)
            if (isScrubbing && !isTouchDraggingSeekbar && !isKeyHoldingSeek) {
                commitScrubSeek()
            }
        }
    }

    // Safety fallback if a remote drops ACTION_UP after a long press (>900ms without key repeats)
    LaunchedEffect(isKeyHoldingSeek, scrubTick) {
        if (isKeyHoldingSeek) {
            delay(900L)
            if (isKeyHoldingSeek) {
                isKeyHoldingSeek = false
            }
        }
    }

    LaunchedEffect(showOsd) {
        if (!showOsd) {
            hideAfterSeekCommit = false
            showLiveBottomActions = false
            showVodBottomActions = false
        } else {
            showSilentVodSeekOverlay = false
            showLiveZapBanner = false
        }
    }

    // Auto-hide OSD after inactivity (or promptly once post-seek playback resumes, even if focus stays on seekbar)
    LaunchedEffect(
        showOsd,
        osdInteractionTick,
        showChannelDrawer,
        showEpisodesDrawer,
        showPlayerSettingsModal,
        isScrubbing,
        hideAfterSeekCommit,
        isBuffering,
        errorMessage
    ) {
        if (showOsd &&
            errorMessage == null &&
            !showChannelDrawer &&
            !showEpisodesDrawer &&
            !showPlayerSettingsModal &&
            !isScrubbing
        ) {
            if (hideAfterSeekCommit) {
                if (!isBuffering) {
                    delay(2_200L)
                    hideAfterSeekCommit = false
                    showOsd = false
                }
            } else {
                delay(5_000L)
                showOsd = false
            }
        }
    }

    val anyModalOpenNow = showChannelDrawer || showEpisodesDrawer || showPlayerSettingsModal || showYouTubeDownloadModal

    // SponsorBlock auto-skip loop for native YouTube ad/promo segments
    LaunchedEffect(activeTarget, resolvedStream, sponsorSkipEnabled, isPlaying, isScrubbing, isResolvingStream) {
        val segments = resolvedStream?.sponsorSegments.orEmpty()
        if (!sponsorSkipEnabled || segments.isEmpty() || !isPlaying || isScrubbing || isResolvingStream) {
            return@LaunchedEffect
        }
        while (true) {
            val nowPos = exoPlayer.currentPosition.coerceAtLeast(0L)
            val match = segments.firstOrNull { seg ->
                nowPos in seg.startMs until seg.endMs &&
                    (seg.endMs - seg.startMs) >= 1_000L &&
                    seg.uuid != lastSkippedSponsorUuid
            }
            if (match != null) {
                lastSkippedSponsorUuid = match.uuid
                val skipTo = (match.endMs + 250L).let { target ->
                    if (durationMs > 0L) target.coerceAtMost(durationMs) else target
                }
                exoPlayer.seekTo(skipTo)
                currentPosMs = skipTo
                sponsorSkipBanner = "AdBlock: ${match.categoryLabelEs} saltado"
            }
            delay(500L)
        }
    }

    LaunchedEffect(sponsorSkipBanner) {
        if (!sponsorSkipBanner.isNullOrBlank()) {
            delay(2_800L)
            sponsorSkipBanner = null
        }
    }

    LaunchedEffect(
        showSilentVodSeekOverlay,
        silentVodSeekTick,
        isScrubbing,
        isBuffering,
        isWaitingSeekSync,
        showOsd,
        anyModalOpenNow,
        errorMessage,
        activeTarget
    ) {
        if (showSilentVodSeekOverlay) {
            if (showOsd || anyModalOpenNow || errorMessage != null || activeTarget !is PlayerTarget.Vod) {
                showSilentVodSeekOverlay = false
            } else if (!isScrubbing && !isBuffering && !isWaitingSeekSync) {
                delay(1_400L)
                if (!showOsd && !isScrubbing) {
                    showSilentVodSeekOverlay = false
                }
            }
        }
    }

    LaunchedEffect(
        showLiveZapBanner,
        liveZapBannerTick,
        showOsd,
        anyModalOpenNow,
        activeTarget,
        errorMessage
    ) {
        if (showLiveZapBanner) {
            if (showOsd || anyModalOpenNow || errorMessage != null || activeTarget !is PlayerTarget.Live) {
                showLiveZapBanner = false
            } else {
                delay(3_500L)
                if (!showOsd && !anyModalOpenNow) {
                    showLiveZapBanner = false
                }
            }
        }
    }

    LaunchedEffect(anyModalOpenNow) {
        if (!anyModalOpenNow) {
            activePopupScrolling = false
        }
    }

    LaunchedEffect(
        showChannelDrawer,
        showEpisodesDrawer,
        showPlayerSettingsModal,
        activePopupInteractionTick,
        activePopupScrolling
    ) {
        if (anyModalOpenNow && !activePopupScrolling) {
            delay(5_000L)
            when {
                showPlayerSettingsModal -> {
                    showPlayerSettingsModal = false
                    if (!isMobile) pendingOsdFocusTarget = if (showOsd) "settings" else "none"
                }
                showEpisodesDrawer -> {
                    showEpisodesDrawer = false
                    if (!isMobile) pendingOsdFocusTarget = if (showOsd) "episodes" else "none"
                }
                showChannelDrawer -> {
                    showChannelDrawer = false
                    if (!isMobile) pendingOsdFocusTarget = if (showOsd) "primary" else "none"
                }
            }
            if (showOsd) {
                osdInteractionTick += 1L
            }
        }
    }

    // Deterministic Fire TV D-pad focus handoff
    LaunchedEffect(showOsd, showLiveBottomActions, showVodBottomActions, anyModalOpenNow, errorMessage, activeTarget) {
        if (isMobile || anyModalOpenNow) return@LaunchedEffect
        if (errorMessage != null) {
            errorRetryFocusRequester.requestFocusReliable()
        } else if (showOsd) {
            val targetMode = pendingOsdFocusTarget
            pendingOsdFocusTarget = "primary"
            val liveActionsAvailable = isMobile || showLiveBottomActions
            val vodActionsAvailable = isMobile || showVodBottomActions
            when (targetMode) {
                "none" -> stageFocusRequester.requestFocusReliable()
                "episodes" -> if (!(vodActionsAvailable && episodesButtonFocusRequester.requestFocusReliable())) {
                    if (vodActionsAvailable) vodPlayPauseFocusRequester.requestFocusReliable()
                    else stageFocusRequester.requestFocusReliable()
                }
                "settings" -> if (!(
                        (activeTarget is PlayerTarget.Vod && vodActionsAvailable ||
                            activeTarget is PlayerTarget.Live && liveActionsAvailable) &&
                            settingsButtonFocusRequester.requestFocusReliable()
                        )
                ) {
                    val fallback = when {
                        activeTarget is PlayerTarget.Vod && vodActionsAvailable -> vodPlayPauseFocusRequester
                        activeTarget is PlayerTarget.Live && liveActionsAvailable -> livePrimaryFocusRequester
                        else -> stageFocusRequester
                    }
                    fallback.requestFocusReliable()
                }
                else -> {
                    val targetRequester = when {
                        activeTarget is PlayerTarget.Vod && vodActionsAvailable -> vodPlayPauseFocusRequester
                        activeTarget is PlayerTarget.Live && liveActionsAvailable -> livePrimaryFocusRequester
                        else -> stageFocusRequester
                    }
                    targetRequester.requestFocusReliable()
                }
            }
        } else {
            stageFocusRequester.requestFocusReliable()
        }
    }

    fun selectHlsTrack(track: DetectedVideoTrack?) {
        val currentLive = activeTarget as? PlayerTarget.Live
        val vodTarget = activeTarget as? PlayerTarget.Vod
        if (track == null) {
            manualAutoSelected = true
            userExplicitVideoOverride = false
            userExplicitTrackKey = null
            pendingExplicitPrefHeight = 0
            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                .setMaxVideoSize(Int.MAX_VALUE, Int.MAX_VALUE)
                .build()
            detectedVideoTracks = detectedVideoTracks.map { it.copy(isSelected = false) }
            when {
                currentLive != null -> onUpdateChannelResolution(currentLive.channel.id, 0)
                vodTarget?.item?.isYouTube == true -> onUpdateYouTubeVideoResolution(vodTarget.item.id, 0)
                else -> onUpdatePreferredResolution(0)
            }
        } else {
            val currentTracks = exoPlayer.currentTracks
            val groups = currentTracks.groups
            val resolvedKey = VideoResolutionSupport.resolveTargetTrackInCurrentTracks(currentTracks, track)
            if (resolvedKey != null) {
                val (targetGroupIdx, targetTrackIdx) = resolvedKey
                val mediaGroup = groups[targetGroupIdx].mediaTrackGroup
                manualAutoSelected = false
                userExplicitVideoOverride = true
                userExplicitTrackKey = targetGroupIdx to targetTrackIdx
                if (track.heightPx > 0) {
                    pendingExplicitPrefHeight = track.heightPx
                    detectedVideoHeight = track.heightPx
                }
                exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
                    .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                    .setMaxVideoSize(
                        Int.MAX_VALUE,
                        if (track.heightPx > 0) track.heightPx + 40 else Int.MAX_VALUE
                    )
                    .addOverride(TrackSelectionOverride(mediaGroup, targetTrackIdx))
                    .build()
                detectedVideoTracks = detectedVideoTracks.map { cand ->
                    val sameOriginal = cand.groupIndex == track.groupIndex && cand.trackIndex == track.trackIndex
                    val sameResolved = cand.groupIndex == targetGroupIdx && cand.trackIndex == targetTrackIdx
                    cand.copy(isSelected = sameOriginal || sameResolved)
                }
                if (track.heightPx > 0) {
                    when {
                        currentLive != null -> onUpdateChannelResolution(currentLive.channel.id, track.heightPx)
                        vodTarget?.item?.isYouTube == true -> onUpdateYouTubeVideoResolution(vodTarget.item.id, track.heightPx)
                        else -> onUpdatePreferredResolution(track.heightPx)
                    }
                }
            } else {
                // Fallback even before tracks repopulate so UI state & cap respond immediately
                manualAutoSelected = false
                userExplicitVideoOverride = true
                userExplicitTrackKey = track.groupIndex to track.trackIndex
                if (track.heightPx > 0) {
                    pendingExplicitPrefHeight = track.heightPx
                    detectedVideoHeight = track.heightPx
                    exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
                        .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                        .setMaxVideoSize(Int.MAX_VALUE, track.heightPx + 40)
                        .build()
                }
                detectedVideoTracks = detectedVideoTracks.map {
                    it.copy(isSelected = it.groupIndex == track.groupIndex && it.trackIndex == track.trackIndex)
                }
                if (track.heightPx > 0) {
                    when {
                        currentLive != null -> onUpdateChannelResolution(currentLive.channel.id, track.heightPx)
                        vodTarget?.item?.isYouTube == true -> onUpdateYouTubeVideoResolution(vodTarget.item.id, track.heightPx)
                        else -> onUpdatePreferredResolution(track.heightPx)
                    }
                }
            }
        }
    }

    fun selectAudioTrack(track: DetectedAudioTrack, preferredChoiceLabel: String? = null) {
        val groups = exoPlayer.currentTracks.groups
        if (track.groupIndex in groups.indices) {
            userExplicitAudioOverride = true
            val vodTarget = activeTarget as? PlayerTarget.Vod
            if (vodTarget != null) {
                val chosenAudio = preferredChoiceLabel?.takeIf { it.isNotBlank() }
                    ?: VodSubtitleSupport.resolveAudioPreferenceChoice(track.label)
                chosenAudio?.let { chosen ->
                    onUpdateVodAudioAndSubs(
                        vodTarget.item.id,
                        chosen,
                        null,
                        null,
                        null,
                        null,
                        null
                    )
                }
            }
            val alreadySelected = detectedAudioTracks.any {
                it.groupIndex == track.groupIndex && it.trackIndex == track.trackIndex && it.isSelected
            }
            if (alreadySelected) return
            val mediaGroup = groups[track.groupIndex].mediaTrackGroup
            val streamUrlNow = activeStreamOverrideUrl ?: resolvedStream?.url.orEmpty()
            val isHlsNow = streamUrlNow.contains(".m3u8", ignoreCase = true) ||
                resolvedStream?.mimeType?.contains("mpegurl", ignoreCase = true) == true
            val canQuickResyncProgressive = activeTarget is PlayerTarget.Vod &&
                !isHlsNow &&
                durationMs > 0L &&
                exoPlayer.currentPosition > 500L
            if (activeTarget is PlayerTarget.Vod) {
                isInPlaceAudioSwitch = true
                audioSwitchNonce += 1
                hasRenderedCurrentStreamFrame = true
                isBuffering = false
                if (canQuickResyncProgressive) {
                    exoPlayer.setSeekParameters(SeekParameters.EXACT)
                }
            }
            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                .addOverride(TrackSelectionOverride(mediaGroup, track.trackIndex))
                .build()
            if (canQuickResyncProgressive) {
                val curPos = exoPlayer.currentPosition.coerceAtLeast(0L)
                exoPlayer.seekTo(curPos)
            }
            detectedAudioTracks = detectedAudioTracks.map {
                it.copy(isSelected = it.groupIndex == track.groupIndex && it.trackIndex == track.trackIndex)
            }
        }
    }

    fun selectStreamVariant(variant: StreamQualityVariant, variantIdx: Int) {
        val currentLive = activeTarget as? PlayerTarget.Live
        val vodTarget = activeTarget as? PlayerTarget.Vod
        resumeSeekTargetMs = if (vodTarget != null && !vodTarget.item.isYouTubeLive) {
            effectiveSeekBasePosMs().coerceAtLeast(0L)
        } else {
            0L
        }
        activeVariantLabel = variant.label
        selectedVariantIndex = variantIdx
        manualAutoSelected = false
        userExplicitVideoOverride = false
        userExplicitTrackKey = null
        pendingExplicitPrefHeight = variant.heightPx.takeIf { it > 0 }
        detectedVideoTracks = emptyList()
        detectedVideoHeight = 0
        detectedVideoWidth = 0
        detectedVideoFps = 0f
        detectedVideoCodec = ""
        if (vodTarget != null) {
            val variantAudioChoice = VodSubtitleSupport.resolveAudioPreferenceChoice(variant.audioInfo)
                ?: VodSubtitleSupport.resolveAudioPreferenceChoice(variant.label)
            if (variantAudioChoice != null &&
                (variantAudioChoice.equals("Español Latino", ignoreCase = true) ||
                    variantAudioChoice.equals("Español", ignoreCase = true) ||
                    variantAudioChoice.equals("Inglés", ignoreCase = true) ||
                    variantAudioChoice.equals("Subtitulado", ignoreCase = true))
            ) {
                onUpdateVodAudioAndSubs(
                    vodTarget.item.id,
                    variantAudioChoice,
                    null,
                    null,
                    null,
                    null,
                    null
                )
            }
        }
        if (activeTarget is PlayerTarget.Vod && variant.streamUrl.isNotBlank() && resolvedStream != null) {
            isInPlaceVodSwitch = true
            activeVariantHeaders = variant.headers.takeIf { it.isNotEmpty() }
            activeStreamOverrideUrl = variant.streamUrl
            activeAudioOverrideUrl = variant.audioStreamUrl
            activeAudioOverrideHeaders = variant.audioHeaders.takeIf { it.isNotEmpty() }
            variantSelectionNonce += 1
        } else if (activeTarget is PlayerTarget.Vod && variant.trackIndex >= 0) {
            isInPlaceVodSwitch = true
            activeStreamOverrideUrl = null
            activeAudioOverrideUrl = null
            activeAudioOverrideHeaders = null
            activeVariantHeaders = null
            selectedVodTrackIndex = variant.trackIndex
        } else {
            activeVariantHeaders = variant.headers.takeIf { it.isNotEmpty() }
            activeStreamOverrideUrl = variant.streamUrl
            activeAudioOverrideUrl = variant.audioStreamUrl
            activeAudioOverrideHeaders = variant.audioHeaders.takeIf { it.isNotEmpty() }
            selectedLiveVariantTrackIndex = variant.trackIndex.takeIf { it >= 0 }
            variantSelectionNonce += 1
        }
        if (variant.heightPx > 0) {
            when {
                currentLive != null -> onUpdateChannelResolution(currentLive.channel.id, variant.heightPx)
                vodTarget?.item?.isYouTube == true -> onUpdateYouTubeVideoResolution(vodTarget.item.id, variant.heightPx)
                else -> onUpdatePreferredResolution(variant.heightPx)
            }
        }
    }

    fun switchLiveTarget(nextChannel: LiveChannel, revealOsd: Boolean = true) {
        hardStopCurrentStream()
        VodMediaCache.prepareForLiveChannel(nextChannel.id)
        if (liveDecoderPossiblyWedged) {
            liveDecoderPossiblyWedged = false
            playerInstanceNonce += 1
        }
        hasRenderedCurrentStreamFrame = false
        liveRebufferBaselineFrames = -1
        isWaitingLiveFrameSync = false
        isBuffering = true
        activeStreamOverrideUrl = null
        activeVariantHeaders = null
        activeVariantLabel = null
        selectedVariantIndex = null
        variantSelectionNonce = 0
        selectedVodTrackIndex = null
        selectedLiveVariantTrackIndex = null
        userExplicitVideoOverride = false
        userExplicitTrackKey = null
        pendingExplicitPrefHeight = null
        detectedVideoTracks = emptyList()
        detectedVideoHeight = 0
        detectedVideoWidth = 0
        detectedVideoFps = 0f
        detectedVideoCodec = ""
        showLiveBottomActions = false
        val nextTarget = PlayerTarget.Live(nextChannel)
        activeTarget = nextTarget
        onTargetChanged(nextTarget)
        if (revealOsd) {
            showLiveZapBanner = false
            bumpOsd()
        } else {
            showOsd = false
            showLiveZapBanner = true
            liveZapBannerTick += 1L
        }
    }

    fun switchChannel(offset: Int, revealOsd: Boolean = true) {
        val currentLive = activeTarget as? PlayerTarget.Live ?: return
        if (allLiveChannels.isEmpty()) return
        val idx = allLiveChannels.indexOfFirst { it.id == currentLive.channel.id }.takeIf { it >= 0 } ?: 0
        val next = allLiveChannels[(idx + offset + allLiveChannels.size) % allLiveChannels.size]
        switchLiveTarget(next, revealOsd = revealOsd)
    }

    fun recallPreviousChannel() {
        val currentLive = activeTarget as? PlayerTarget.Live ?: return
        val targetPrev = previousLiveChannel?.takeIf { it.id != currentLive.channel.id }
            ?: preferences.recentLiveChannels.firstOrNull { it.id != currentLive.channel.id }
        if (targetPrev != null) {
            switchLiveTarget(targetPrev)
        } else {
            activePopupInteractionTick += 1L
            showChannelDrawer = true
        }
    }

    fun switchToVodEpisode(
        baseItem: MediaItem,
        next: EpisodeItem,
        saveCurrentProgress: Boolean = true
    ) {
        if (saveCurrentProgress) {
            saveVodProgressSnapshot()
        }
        hardStopCurrentStream()
        activeStreamOverrideUrl = null
        activeVariantHeaders = null
        activeVariantLabel = null
        selectedVariantIndex = null
        variantSelectionNonce = 0
        userExplicitVideoOverride = false
        userExplicitAudioOverride = false
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .build()
        resumeSeekTargetMs = 0L
        lastCommittedVodSeekTargetMs = -1L
        vodSeekSnapRetryCount = 0
        prematureEndReconnectCount = 0
        bypassVodCache = false
        unseekableVodUrls.clear()
        seekableRescueAttempted = false
        seekableRescuePendingTargetMs = -1L
        seekableRescueNonce = 0
        isInPlaceVodSwitch = false
        isInPlaceAudioSwitch = false
        isWaitingResumeSync = false
        isWaitingSeekSync = false
        isBuffering = true
        exoPlayer.volume = 1f
        val nextTarget = PlayerTarget.Vod(baseItem, next, 0L)
        activeTarget = nextTarget
        onTargetChanged(nextTarget)
        bumpOsd()
    }

    fun playNextEpisode() {
        val vod = activeTarget as? PlayerTarget.Vod ?: return
        val baseItem = effectiveVodItem ?: vod.item
        val next = VodSubtitleSupport.findNextDistinctEpisode(baseItem, vod.episode) ?: return
        switchToVodEpisode(baseItem, next)
    }

    LaunchedEffect(vodEndedEventNonce) {
        if (vodEndedEventNonce <= 0) return@LaunchedEffect
        val vod = activeTarget as? PlayerTarget.Vod ?: return@LaunchedEffect
        val baseItem = effectiveVodItem ?: vod.item
        val episodeKey = VodSubtitleSupport.buildEpisodeKey(baseItem.id, vod.episode)
        val instanceKey = "$episodeKey|$retryCounter|$backupIndex"
        if (lastHandledEndedInstanceKey == instanceKey) return@LaunchedEffect
        lastHandledEndedInstanceKey = instanceKey

        when (
            val action = VodSubtitleSupport.decideVodEndAction(
                item = baseItem,
                currentEpisode = vod.episode,
                currentPosMs = endedVodPositionMs,
                realDurationMs = endedVodRealDurationMs,
                alreadyReconnectedForEpisode = prematureEndReconnectedKey == episodeKey && prematureEndReconnectCount >= 2,
                lastAutoAdvanceKey = lastAutoAdvanceKey,
                lastAutoAdvanceAtMs = lastAutoAdvanceAtMs,
                nowMs = System.currentTimeMillis(),
                episodeLoadedElapsedMs = (System.currentTimeMillis() - episodeLoadedAtMs).coerceAtLeast(0L)
            )
        ) {
            is VodEndAction.ReconnectAt -> {
                if (prematureEndReconnectedKey != episodeKey) {
                    prematureEndReconnectedKey = episodeKey
                    prematureEndReconnectCount = 1
                } else {
                    prematureEndReconnectCount += 1
                }
                DnsXResolver.evictVodConnections()
                resumeSeekTargetMs = action.resumePositionMs
                resumeSeekAttempts = 0
                isWaitingResumeSync = false
                isBuffering = true
                retryCounter += 1
            }
            is VodEndAction.AdvanceToEpisode -> {
                onRemoveVodProgress(baseItem.id)
                lastAutoAdvanceKey = action.episodeKey
                lastAutoAdvanceAtMs = System.currentTimeMillis()
                switchToVodEpisode(baseItem, action.nextEpisode, saveCurrentProgress = false)
            }
            VodEndAction.SeriesCompleted -> {
                onRemoveVodProgress(baseItem.id)
                showOsd = true
                osdInteractionTick += 1L
            }
            VodEndAction.None -> {
                val naturalShortEnd = endedVodRealDurationMs in 1_000L..30_000L &&
                    endedVodPositionMs >= endedVodRealDurationMs - 3_000L
                val prematureCut = VodSubtitleSupport.isPrematureVodEnd(
                    item = baseItem,
                    currentEpisode = vod.episode,
                    currentPosMs = endedVodPositionMs,
                    realDurationMs = endedVodRealDurationMs
                )
                if (!prematureCut || naturalShortEnd) {
                    onRemoveVodProgress(baseItem.id)
                }
                showOsd = true
                osdInteractionTick += 1L
            }
        }
    }

    val resizeMode = when (preferences.aspectRatioMode) {
        AspectRatioMode.FULLSCREEN -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        AspectRatioMode.CONTAIN -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        AspectRatioMode.RATIO_16_9 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        AspectRatioMode.RATIO_4_3 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
    }

    val activeVariantIdx = selectedVariantIndex
        ?.takeIf { it in qualityVariants.indices }
        ?: resolvedStream?.selectedTrackIndex?.takeIf { it in qualityVariants.indices }
        ?: if (activeStreamOverrideUrl != null) {
            qualityVariants.indexOfFirst { it.streamUrl == activeStreamOverrideUrl }
        } else {
            -1
        }

    fun handlePlayerBackPress() {
        when {
            showPlayerSettingsModal -> {
                showPlayerSettingsModal = false
                pendingOsdFocusTarget = "settings"
            }
            showEpisodesDrawer -> {
                showEpisodesDrawer = false
                pendingOsdFocusTarget = "episodes"
            }
            showChannelDrawer -> {
                showChannelDrawer = false
                pendingOsdFocusTarget = "primary"
            }
            showOsd -> showOsd = false
            else -> closePlayerCleanly()
        }
    }

    // Back closes any open modal first, then hides OSD, then exits playback cleanly
    BackHandler {
        handlePlayerBackPress()
    }

    val renderLiveBottomActions = isMobile || showLiveBottomActions
    val renderVodBottomActions = isMobile || showVodBottomActions
    val topDownTarget = when {
        activeTarget is PlayerTarget.Vod && renderVodBottomActions -> vodPlayPauseFocusRequester
        activeTarget is PlayerTarget.Live && renderLiveBottomActions -> livePrimaryFocusRequester
        else -> stageFocusRequester
    }
    val bottomUpTarget = when {
        activeTarget is PlayerTarget.Vod -> if (renderVodBottomActions) vodPlayPauseFocusRequester else stageFocusRequester
        else -> topPrimaryFocusRequester
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(PureBlack)
            .zIndex(30f)
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                val action = native.action
                val code = native.keyCode
                if (TvKeyBackGuard.shouldConsumeFollowUpKeyEvent(native)) {
                    return@onPreviewKeyEvent true
                }
                if (!isMobile && (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE)) {
                    if (action == KeyEvent.ACTION_DOWN) {
                        if (native.repeatCount == 0) {
                            TvKeyBackGuard.markBackHandledNow()
                            handlePlayerBackPress()
                        }
                        return@onPreviewKeyEvent true
                    }
                }
                if (action == KeyEvent.ACTION_UP &&
                    (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) &&
                    suppressNextCenterActionUp
                ) {
                    suppressNextCenterActionUp = false
                    return@onPreviewKeyEvent true
                }
                if (action == KeyEvent.ACTION_UP &&
                    (code == KeyEvent.KEYCODE_DPAD_LEFT ||
                        code == KeyEvent.KEYCODE_DPAD_RIGHT ||
                        code == KeyEvent.KEYCODE_MEDIA_REWIND ||
                        code == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD)
                ) {
                    if (isKeyHoldingSeek) {
                        isKeyHoldingSeek = false
                        scrubTick += 1
                        return@onPreviewKeyEvent true
                    }
                }
                if (action == KeyEvent.ACTION_DOWN) {
                    val anyModalOpen = showChannelDrawer || showEpisodesDrawer || showPlayerSettingsModal
                    if (anyModalOpen && code != KeyEvent.KEYCODE_BACK && code != KeyEvent.KEYCODE_ESCAPE) {
                        activePopupInteractionTick += 1L
                    }
                    if (!anyModalOpen) {
                        if (showOsd && errorMessage == null && code != KeyEvent.KEYCODE_BACK && code != KeyEvent.KEYCODE_MENU) {
                            bumpOsd()
                        }
                        when (code) {
                            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                                // Live TV cannot be paused
                                if (activeTarget !is PlayerTarget.Live) {
                                    if (isWaitingSeekSync) {
                                        isWaitingSeekSync = false
                                        exoPlayer.setSeekParameters(
                                            if (activeTarget is PlayerTarget.Vod) vodInteractiveSeekParams else SeekParameters.DEFAULT
                                        )
                                        exoPlayer.volume = 1f
                                    }
                                    if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                                } else {
                                    exoPlayer.playWhenReady = true
                                }
                                bumpOsd()
                                return@onPreviewKeyEvent true
                            }
                            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                                if (!showOsd && showSilentVodSeekOverlay && isScrubbing && errorMessage == null) {
                                    suppressNextCenterActionUp = true
                                    commitScrubSeek()
                                    return@onPreviewKeyEvent true
                                } else if (!showOsd && errorMessage == null) {
                                    // Consume matching ACTION_UP so Play/Pause button isn't triggered immediately on OSD reveal
                                    suppressNextCenterActionUp = true
                                    pendingOsdFocusTarget = if (isMobile) "primary" else "none"
                                    bumpOsd()
                                    return@onPreviewKeyEvent true
                                } else if (showOsd && stageIsFocused && errorMessage == null) {
                                    suppressNextCenterActionUp = true
                                    showOsd = false
                                    return@onPreviewKeyEvent true
                                }
                            }
                            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> {
                                if (!showOsd && errorMessage == null) {
                                    if (activeTarget is PlayerTarget.Live) {
                                        switchChannel(-1, revealOsd = false)
                                    } else {
                                        pendingOsdFocusTarget = if (isMobile) "primary" else "none"
                                        bumpOsd()
                                    }
                                    return@onPreviewKeyEvent true
                                }
                            }
                            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                                if (!showOsd && errorMessage == null) {
                                    if (activeTarget is PlayerTarget.Live) {
                                        switchChannel(+1, revealOsd = false)
                                    } else {
                                        pendingOsdFocusTarget = if (isMobile) "primary" else "none"
                                        bumpOsd()
                                    }
                                    return@onPreviewKeyEvent true
                                }
                            }
                            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> {
                                if (code == KeyEvent.KEYCODE_DPAD_LEFT && errorMessage == null && activeTarget is PlayerTarget.Live && (!showOsd || stageIsFocused)) {
                                    recallPreviousChannel()
                                    return@onPreviewKeyEvent true
                                } else if ((code == KeyEvent.KEYCODE_MEDIA_REWIND || !showOsd) && errorMessage == null && activeTarget is PlayerTarget.Vod) {
                                    val revealFullOsd = false
                                    if (durationMs > 0L) {
                                        val base = effectiveSeekBasePosMs()
                                        val step = 10_000L
                                        isKeyHoldingSeek = true
                                        beginOrStepScrub(
                                            newFraction = (base - step).coerceAtLeast(0L).toFloat() / durationMs.toFloat(),
                                            revealFullOsd = revealFullOsd
                                        )
                                    } else {
                                        stepRelativeVodSeek(-10_000L, revealFullOsd = revealFullOsd)
                                    }
                                    return@onPreviewKeyEvent true
                                }
                            }
                            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                                if (code == KeyEvent.KEYCODE_DPAD_RIGHT &&
                                    !isMobile &&
                                    showOsd &&
                                    errorMessage == null &&
                                    ((activeTarget is PlayerTarget.Live && !showLiveBottomActions) ||
                                        (activeTarget is PlayerTarget.Vod && !showVodBottomActions))
                                ) {
                                    pendingOsdFocusTarget = "primary"
                                    if (activeTarget is PlayerTarget.Live) {
                                        showLiveBottomActions = true
                                    } else {
                                        showVodBottomActions = true
                                    }
                                    bumpOsd()
                                    return@onPreviewKeyEvent true
                                } else if (code == KeyEvent.KEYCODE_DPAD_RIGHT && !showOsd && errorMessage == null) {
                                    if (activeTarget is PlayerTarget.Live) {
                                        showLiveZapBanner = false
                                        activePopupInteractionTick += 1L
                                        showChannelDrawer = true
                                    } else if (activeTarget is PlayerTarget.Vod) {
                                        if (durationMs > 0L) {
                                            val base = effectiveSeekBasePosMs()
                                            val step = 10_000L
                                            isKeyHoldingSeek = true
                                            beginOrStepScrub(
                                                newFraction = (base + step).coerceAtMost(durationMs).toFloat() / durationMs.toFloat(),
                                                revealFullOsd = false
                                            )
                                        } else {
                                            stepRelativeVodSeek(10_000L, revealFullOsd = false)
                                        }
                                    } else {
                                        pendingOsdFocusTarget = "settings"
                                        bumpOsd()
                                    }
                                    return@onPreviewKeyEvent true
                                } else if (code == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD && errorMessage == null && activeTarget is PlayerTarget.Vod) {
                                    if (durationMs > 0L) {
                                        val base = effectiveSeekBasePosMs()
                                        val step = 10_000L
                                        isKeyHoldingSeek = true
                                        beginOrStepScrub(
                                            newFraction = (base + step).coerceAtMost(durationMs).toFloat() / durationMs.toFloat(),
                                            revealFullOsd = false
                                        )
                                    } else {
                                        stepRelativeVodSeek(10_000L, revealFullOsd = false)
                                    }
                                    return@onPreviewKeyEvent true
                                }
                            }
                            KeyEvent.KEYCODE_MENU -> {
                                activePopupInteractionTick += 1L
                                showPlayerSettingsModal = true
                                return@onPreviewKeyEvent true
                            }
                        }
                    }
                }
                false
            }
    ) {
        if (!anyModalOpenNow && errorMessage == null) {
            Box(
                modifier = Modifier
                    .size(1.dp)
                    .focusRequester(stageFocusRequester)
                    .onFocusChanged { stageIsFocused = it.isFocused }
                    .focusProperties {
                        if (showOsd) {
                            if (activeTarget is PlayerTarget.Live) {
                                up = topPrimaryFocusRequester
                            }
                            if ((activeTarget is PlayerTarget.Vod && renderVodBottomActions) ||
                                (activeTarget is PlayerTarget.Live && renderLiveBottomActions)
                            ) {
                                down = topDownTarget
                                left = topDownTarget
                                right = settingsButtonFocusRequester
                            } else {
                                down = stageFocusRequester
                                left = stageFocusRequester
                                right = stageFocusRequester
                                if (activeTarget is PlayerTarget.Vod) {
                                    up = stageFocusRequester
                                }
                            }
                        }
                    }
                    .focusable()
            )
        }

        // Media3 Video Surface enforcing true aspect ratios (mobile supports tap OSD toggle, double-tap -15s/+15s, and horizontal swipe quick-seek)
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .testTag("player_touch_surface")
                .then(
                    if (isMobile) {
                        Modifier
                            .pointerInput(activeTarget, anyModalOpenNow, errorMessage, showOsd) {
                                detectTapGestures(
                                    onTap = {
                                        if (!anyModalOpenNow && errorMessage == null) {
                                            if (showOsd) showOsd = false else bumpOsd()
                                        }
                                    },
                                    onDoubleTap = { offset ->
                                        if (!anyModalOpenNow && errorMessage == null && activeTarget is PlayerTarget.Vod) {
                                            val deltaMs = if (offset.x < size.width / 2f) -15_000L else 15_000L
                                            if (durationMs > 0L) {
                                                val base = effectiveSeekBasePosMs()
                                                val target = (base + deltaMs).coerceIn(0L, durationMs)
                                                beginOrStepScrub(
                                                    newFraction = target.toFloat() / durationMs.toFloat(),
                                                    revealFullOsd = false
                                                )
                                            } else {
                                                stepRelativeVodSeek(deltaMs, revealFullOsd = false)
                                            }
                                        }
                                    }
                                )
                            }
                            .pointerInput(activeTarget, durationMs, anyModalOpenNow, errorMessage) {
                                if (activeTarget is PlayerTarget.Vod) {
                                    var dragStartPosMs = 0L
                                    var dragAccumX = 0f
                                    detectHorizontalDragGestures(
                                        onDragStart = {
                                            if (!anyModalOpenNow && errorMessage == null) {
                                                dragStartPosMs = effectiveSeekBasePosMs()
                                                dragAccumX = 0f
                                                isTouchDraggingSeekbar = true
                                                showOsd = false
                                                showSilentVodSeekOverlay = true
                                                silentVodSeekTick += 1L
                                            }
                                        },
                                        onHorizontalDrag = { change, dragAmount ->
                                            if (!anyModalOpenNow && errorMessage == null) {
                                                change.consume()
                                                dragAccumX += dragAmount
                                                val w = size.width.toFloat().coerceAtLeast(1f)
                                                val windowMs = if (durationMs > 0L) {
                                                    durationMs.coerceIn(60_000L, 480_000L)
                                                } else {
                                                    240_000L
                                                }
                                                val deltaMs = ((dragAccumX / w) * windowMs).toLong()
                                                if (durationMs > 0L) {
                                                    val target = (dragStartPosMs + deltaMs).coerceIn(0L, durationMs)
                                                    beginOrStepScrub(
                                                        newFraction = target.toFloat() / durationMs.toFloat(),
                                                        revealFullOsd = false
                                                    )
                                                } else {
                                                    showOsd = false
                                                    showSilentVodSeekOverlay = true
                                                    silentVodSeekTick += 1L
                                                }
                                            }
                                        },
                                        onDragEnd = {
                                            isTouchDraggingSeekbar = false
                                            if (!anyModalOpenNow && errorMessage == null) {
                                                if (durationMs > 0L && isScrubbing) {
                                                    commitScrubSeek()
                                                } else {
                                                    val w = size.width.toFloat().coerceAtLeast(1f)
                                                    val deltaMs = ((dragAccumX / w) * 240_000L).toLong()
                                                    if (kotlin.math.abs(deltaMs) >= 1_500L) {
                                                        stepRelativeVodSeek(deltaMs, revealFullOsd = false)
                                                    }
                                                }
                                            }
                                        },
                                        onDragCancel = {
                                            isTouchDraggingSeekbar = false
                                            if (isScrubbing && durationMs > 0L) {
                                                commitScrubSeek()
                                            }
                                        }
                                    )
                                }
                            }
                    } else {
                        Modifier
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            val containerRatio = if (maxHeight.value > 0f) maxWidth.value / maxHeight.value else 16f / 9f
            val videoModifier = when (preferences.aspectRatioMode) {
                AspectRatioMode.RATIO_16_9 -> {
                    val targetRatio = 16f / 9f
                    if (containerRatio > targetRatio) {
                        Modifier.fillMaxHeight().aspectRatio(targetRatio, matchHeightConstraintsFirst = true)
                    } else {
                        Modifier.fillMaxWidth().aspectRatio(targetRatio, matchHeightConstraintsFirst = false)
                    }
                }
                AspectRatioMode.RATIO_4_3 -> {
                    val targetRatio = 4f / 3f
                    if (containerRatio > targetRatio) {
                        Modifier.fillMaxHeight().aspectRatio(targetRatio, matchHeightConstraintsFirst = true)
                    } else {
                        Modifier.fillMaxWidth().aspectRatio(targetRatio, matchHeightConstraintsFirst = false)
                    }
                }
                AspectRatioMode.FULLSCREEN, AspectRatioMode.CONTAIN -> Modifier.fillMaxSize()
            }
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        isFocusable = false
                        isFocusableInTouchMode = false
                        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                        keepScreenOn = true
                        setKeepContentOnPlayerReset(false)
                        setShutterBackgroundColor(android.graphics.Color.BLACK)
                        subtitleView?.visibility = android.view.View.GONE
                        player = exoPlayer
                    }
                },
                update = { view ->
                    if (view.player !== exoPlayer) view.player = exoPlayer
                    if (view.resizeMode != resizeMode) view.resizeMode = resizeMode
                    view.setKeepContentOnPlayerReset(false)
                    VodSubtitleSupport.applyStyleToSubtitleView(
                        subtitleView = view.subtitleView,
                        isVod = activeTarget is PlayerTarget.Vod,
                        subtitleEnabled = effectiveVodPrefs.subtitleEnabled && externalOverlaySubCues.isEmpty(),
                        subtitleLanguage = effectiveVodPrefs.subtitleLanguage,
                        subtitleSize = activeSubSize,
                        subtitleColor = activeSubColor,
                        subtitleBackground = activeSubBg,
                        player = exoPlayer,
                        liveSubtitleEnabled = effectiveLiveChannelSub.subtitleEnabled
                    )
                },
                modifier = videoModifier
            )
        }

        // Compose external subtitle overlay for mid-playback .vtt/.srt toggles (zero MediaSource reload)
        if (activeTarget is PlayerTarget.Vod &&
            effectiveVodPrefs.subtitleEnabled &&
            !effectiveVodPrefs.subtitleLanguage.equals("Desactivado", ignoreCase = true) &&
            activeExternalOverlayCueText.isNotBlank()
        ) {
            val subTextColor = when (activeSubColor) {
                SubtitleColor.WHITE -> Color.White
                SubtitleColor.YELLOW -> SubtitleYellow
                SubtitleColor.CYAN -> SubtitleCyan
                SubtitleColor.LIME -> SubtitleLime
            }
            val subBgColor = when (activeSubBg) {
                SubtitleBackground.BOX -> Color(0xD2000000)
                SubtitleBackground.NONE, SubtitleBackground.OUTLINE -> Color.Transparent
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 36.dp, vertical = 34.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = activeExternalOverlayCueText,
                    color = subTextColor,
                    fontSize = activeSubSize.fontSizeSp.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleMedium.copy(
                        shadow = if (activeSubBg != SubtitleBackground.BOX) {
                            Shadow(
                                color = PureBlack,
                                offset = Offset(1.5f, 1.5f),
                                blurRadius = 4f
                            )
                        } else null
                    ),
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(subBgColor)
                        .padding(
                            horizontal = if (activeSubBg == SubtitleBackground.BOX) 12.dp else 4.dp,
                            vertical = if (activeSubBg == SubtitleBackground.BOX) 6.dp else 2.dp
                        )
                )
            }
        }

        // Buffering / Resolving / Seek / Resume Loader:
        // Backdrop artwork and circular loader always mount and unmount atomically together so
        // VOD always shows its featured backdrop (open, resume, seek forward/back, rebuffer) and
        // Live TV always shows the active splash artwork.
        val vodWaitingSyncNow = activeTarget is PlayerTarget.Vod &&
            (isWaitingResumeSync || isWaitingSeekSync)
        val waitingFirstVodFrame = (activeTarget is PlayerTarget.Vod) &&
            !hasRenderedCurrentStreamFrame &&
            !isInPlaceVodSwitch &&
            !(exoPlayer.playbackState == Player.STATE_READY && exoPlayer.videoFormat == null)
        val rawShouldShowLoader = VodSubtitleSupport.shouldShowPlayerLoader(
            errorMessage = errorMessage,
            isBuffering = isBuffering,
            isResolvingStream = isResolvingStream,
            isWaitingVodResumeSync = isWaitingResumeSync,
            isWaitingVodSeekSync = isWaitingSeekSync,
            isWaitingLiveFrameSync = isWaitingLiveFrameSync,
            isInPlaceAudioSwitch = isInPlaceAudioSwitch,
            isVodTarget = activeTarget is PlayerTarget.Vod,
            waitingFirstVideoFrame = waitingFirstVodFrame
        )
        val immediateLoaderRequired = isResolvingStream ||
            vodWaitingSyncNow ||
            isWaitingLiveFrameSync ||
            waitingFirstVodFrame ||
            !hasRenderedCurrentStreamFrame
        var showSteadyRebufferLoader by remember(activeTarget) { mutableStateOf(rawShouldShowLoader) }
        LaunchedEffect(rawShouldShowLoader, immediateLoaderRequired, errorMessage, lastUserVodSeekAtMs) {
            if (errorMessage != null) {
                showSteadyRebufferLoader = false
            } else if (immediateLoaderRequired && rawShouldShowLoader) {
                showSteadyRebufferLoader = true
            } else if (rawShouldShowLoader) {
                val recentVodSeek = activeTarget is PlayerTarget.Vod &&
                    (System.currentTimeMillis() - lastUserVodSeekAtMs) < 1_500L
                val debounceMs = when {
                    recentVodSeek -> 40L
                    activeTarget is PlayerTarget.Live -> 450L
                    else -> 180L
                }
                delay(debounceMs)
                if (rawShouldShowLoader && errorMessage == null) {
                    showSteadyRebufferLoader = true
                }
            } else {
                if (showSteadyRebufferLoader) {
                    delay(160L)
                }
                if (!rawShouldShowLoader || errorMessage != null) {
                    showSteadyRebufferLoader = false
                }
            }
        }

        val showLoaderNow = errorMessage == null && (
            (rawShouldShowLoader && immediateLoaderRequired) ||
                showSteadyRebufferLoader
            )
        if (showLoaderNow) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(2f)
            ) {
                when (val target = activeTarget) {
                    is PlayerTarget.Live -> {
                        val showFullLiveSplash = !hasRenderedCurrentStreamFrame ||
                            isResolvingStream ||
                            isWaitingLiveFrameSync
                        if (showFullLiveSplash) {
                            val seasonalPalette = LocalSeasonalPalette.current
                            val liveSplashResId = seasonalPalette.backgroundResId ?: R.drawable.splash_mitvplus
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(PureBlack)
                                    .testTag("live_antifreeze_shield")
                            ) {
                                Image(
                                    painter = painterResource(id = liveSplashResId),
                                    contentDescription = target.channel.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer { alpha = 0.72f }
                                        .testTag("live_loading_backdrop_image")
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(
                                            Brush.verticalGradient(
                                                colors = listOf(
                                                    PureBlack.copy(alpha = 0.45f),
                                                    PureBlack.copy(alpha = 0.25f),
                                                    PureBlack.copy(alpha = 0.78f)
                                                )
                                            )
                                        )
                                )
                            }
                            LiveChannelLogoLoader(
                                channel = target.channel,
                                modifier = Modifier.align(Alignment.Center)
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(PureBlack.copy(alpha = 0.55f))
                                    .padding(14.dp)
                                    .testTag("live_rebuffer_indicator"),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(
                                    color = XuperGold,
                                    strokeWidth = 3.dp,
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                        }
                    }
                    is PlayerTarget.Vod -> {
                        if (!isInPlaceVodSwitch) {
                            val vodItemNow = effectiveVodItem ?: target.item
                            val loadingBackdropUrl = vodItemNow.backdropUrl.trim().takeIf { it.isNotEmpty() }
                                ?: vodItemNow.landscapeUrl.trim().takeIf { it.isNotEmpty() }
                                ?: vodItemNow.posterUrl.trim().takeIf { it.isNotEmpty() }
                                ?: target.episode?.thumbnailUrl?.trim().orEmpty()
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(PureBlack)
                                    .testTag("vod_antifreeze_shield")
                            ) {
                                if (loadingBackdropUrl.isNotEmpty()) {
                                    AsyncImage(
                                        model = ImageRequest.Builder(LocalContext.current)
                                            .data(loadingBackdropUrl)
                                            .crossfade(false)
                                            .build(),
                                        contentDescription = M3uAndCatalogParser.cleanVodProgramTitle(vodItemNow.title),
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .graphicsLayer { alpha = 0.72f }
                                            .testTag("vod_loading_backdrop_image")
                                    )
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(
                                                Brush.verticalGradient(
                                                    colors = listOf(
                                                        PureBlack.copy(alpha = 0.45f),
                                                        PureBlack.copy(alpha = 0.25f),
                                                        PureBlack.copy(alpha = 0.78f)
                                                    )
                                                )
                                            )
                                    )
                                }
                            }
                            VodArtworkLoader(
                                item = vodItemNow,
                                episode = target.episode,
                                modifier = Modifier.align(Alignment.Center)
                            )
                        }
                    }
                }
            }
        }

        if (activeTarget is PlayerTarget.Live) {
            var debugLines by remember(activeTarget) { mutableStateOf(listOf("DBG iniciando...")) }
            LaunchedEffect(activeTarget, exoPlayer, bandwidthMeter) {
                while (true) {
                    val stateLabel = when (exoPlayer.playbackState) {
                        Player.STATE_IDLE -> "IDLE"
                        Player.STATE_BUFFERING -> "BUFFERING"
                        Player.STATE_READY -> "READY"
                        Player.STATE_ENDED -> "ENDED"
                        else -> "?"
                    }
                    val leadSec = ((exoPlayer.bufferedPosition - exoPlayer.currentPosition).coerceAtLeast(0L)) / 1000.0
                    val liveOffMs = exoPlayer.currentLiveOffset.takeIf { it != C.TIME_UNSET && it >= 0L }
                    val offStr = if (liveOffMs != null) String.format(java.util.Locale.US, "%.1fs", liveOffMs / 1000.0) else "-"
                    val bwMbps = bandwidthMeter.bitrateEstimate / 1_000_000.0
                    val counters = exoPlayer.videoDecoderCounters
                    val ren = counters?.renderedOutputBufferCount ?: 0
                    val drop = counters?.droppedBufferCount ?: 0
                    val skip = counters?.skippedOutputBufferCount ?: 0
                    val stallNowSec = LiveDebugTelemetry.currentStallMs() / 1000.0
                    val lastStallSec = LiveDebugTelemetry.lastStallDurationMs / 1000.0
                    val loaderWhy = buildList {
                        if (isResolvingStream) add("resolving")
                        if (isWaitingLiveFrameSync) add("frameSync")
                        if (exoPlayer.playbackState == Player.STATE_BUFFERING) add("exoBuf")
                        if (isBuffering) add("uiBuf")
                        if (!hasRenderedCurrentStreamFrame) add("noFrame")
                    }.joinToString(",").ifEmpty { "none" }
                    val backupTotal = resolvedStream?.backupUrls?.size ?: 0
                    val line1 = String.format(
                        java.util.Locale.US,
                        "ST=%s play=%b pwr=%b loader=[%s] stall=%.1fs(last %.1fs) reb=%d",
                        stateLabel,
                        exoPlayer.isPlaying,
                        exoPlayer.playWhenReady,
                        loaderWhy,
                        stallNowSec,
                        lastStallSec,
                        LiveDebugTelemetry.rebufferCount
                    )
                    val line2 = String.format(
                        java.util.Locale.US,
                        "LEAD=%.1fs OFF=%s BW=%.1fM %dx%d@%.0f %s dec=%s",
                        leadSec,
                        offStr,
                        bwMbps,
                        detectedVideoWidth,
                        detectedVideoHeight,
                        detectedVideoFps,
                        detectedVideoCodec.ifBlank { "-" },
                        LiveDebugTelemetry.lastDecoderName
                    )
                    val line3 = "REN=$ren DROP=$drop SKIP=$skip MIR=${LiveDebugTelemetry.lastMirrorInfo} BK=${backupIndex + 1}/$backupTotal REC=$liveAutoRecoveryCount HOST=${LiveDebugTelemetry.lastHost}"
                    val line4 = "${LiveDebugTelemetry.lastPlaylistSummary} | ${LiveDebugTelemetry.lastSegmentSummary}"
                    val line5 = "ERR(${LiveDebugTelemetry.httpErrorCount}): ${LiveDebugTelemetry.lastErrorSummary} | SEQJ=${LiveDebugTelemetry.playlistSeqJumps} SW=${LiveDebugTelemetry.mirrorSwitchCount}"
                    val events = LiveDebugTelemetry.recentEventsFormatted(3)
                    debugLines = buildList {
                        add(line1)
                        add(line2)
                        add(line3)
                        add(line4)
                        add(line5)
                        if (LiveDebugTelemetry.lastSeqJumpSummary.isNotBlank()) {
                            add("LAST_SEQ: ${LiveDebugTelemetry.lastSeqJumpSummary}")
                        }
                        events.forEach { add(it) }
                    }
                    delay(250L)
                }
            }
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 10.dp, top = 8.dp, end = 10.dp)
                    .zIndex(12f)
                    .widthIn(max = if (isMobile) 380.dp else 760.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(PureBlack.copy(alpha = 0.78f))
                    .border(1.dp, XuperGold.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 5.dp)
                    .testTag("live_debug_overlay"),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                debugLines.forEachIndexed { idx, txt ->
                    Text(
                        text = txt,
                        color = when {
                            idx == 0 && txt.contains("BUFFERING") -> XuperGold
                            txt.startsWith("ERR(") && !txt.contains("ERR(0): -") -> Color(0xFFFF7A7A)
                            txt.startsWith("LAST_SEQ:") || txt.contains("SLOW_SEG") || txt.contains("DROP_FRAMES") -> Color(0xFFFFC857)
                            else -> Color(0xFFE8F1F2)
                        },
                        fontFamily = FontFamily.Monospace,
                        fontSize = if (isMobile) 8.5.sp else 10.sp,
                        lineHeight = if (isMobile) 10.5.sp else 12.sp,
                        maxLines = 2
                    )
                }
            }
        }

        if (!sponsorSkipBanner.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = if (isMobile) 56.dp else 72.dp)
                    .zIndex(9f)
                    .clip(RoundedCornerShape(999.dp))
                    .background(CinemaScrimDeep.copy(alpha = 0.92f))
                    .border(1.dp, XuperGold, RoundedCornerShape(999.dp))
                    .padding(horizontal = 14.dp, vertical = 6.dp)
                    .testTag("player_sponsorblock_banner"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Shield,
                    contentDescription = null,
                    tint = XuperGold,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = sponsorSkipBanner ?: "",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
            }
        }

        if (errorMessage != null) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .zIndex(10f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(CinemaScrimDeep)
                    .border(1.dp, XuperCrimsonBright, RoundedCornerShape(14.dp))
                    .padding(horizontal = 22.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(errorMessage ?: "", color = TextPrimary, style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    XuperTvPillButton(
                        text = "Reintentar",
                        isSelected = true,
                        onClick = {
                            errorMessage = null
                            autoResetNextRetry = true
                            retryCounter += 1
                        },
                        testTag = "player_error_retry",
                        modifier = Modifier.focusRequester(errorRetryFocusRequester)
                    )
                    XuperTvPillButton(
                        text = "Ajustes",
                        onClick = {
                            activePopupInteractionTick += 1L
                            showPlayerSettingsModal = true
                        },
                        testTag = "player_error_quality"
                    )
                }
            }
        }

        // Top & Bottom TV OSD Controls
        AnimatedVisibility(
            visible = showOsd && !anyModalOpenNow,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.zIndex(7f)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (isMobile) Modifier.windowInsetsPadding(WindowInsets.displayCutout) else Modifier)
            ) {
                // Top Info Bar (Mobile includes Back + Rotate buttons; TV keeps Star primary focus)
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(CinemaScrimDeep, Color.Transparent)))
                        .padding(
                            horizontal = if (isMobile) 14.dp else 28.dp,
                            vertical = if (isMobile) 12.dp else 20.dp
                        ),
                    horizontalArrangement = Arrangement.spacedBy(if (isMobile) 10.dp else 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isMobile) {
                        XuperIconButton(
                            icon = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Salir del reproductor",
                            onClick = { closePlayerCleanly() },
                            testTag = "player_mobile_back_button"
                        )
                    }
                    val liveTargetForStar = activeTarget as? PlayerTarget.Live
                    if (liveTargetForStar != null) {
                        val isFav = liveTargetForStar.channel.id in preferences.favoriteChannelIds
                        XuperIconButton(
                            icon = if (isFav) Icons.Filled.Star else Icons.Outlined.StarOutline,
                            contentDescription = if (isFav) "Quitar de favoritos" else "Agregar a favoritos",
                            isSelected = isFav,
                            isGoldAccent = true,
                            onClick = {
                                onToggleChannelFavorite(liveTargetForStar.channel.id)
                                bumpOsd()
                            },
                            testTag = "player_fav_button",
                            modifier = Modifier
                                .focusRequester(topPrimaryFocusRequester)
                                .focusProperties { down = topDownTarget }
                        )
                    }
                    Spacer(modifier = Modifier.weight(1f))

                    if (isMobile) {
                        XuperIconButton(
                            icon = if (isMobileLandscape) Icons.Filled.FullscreenExit else Icons.Filled.ScreenRotation,
                            contentDescription = if (isMobileLandscape) "Modo vertical" else "Girar a horizontal",
                            isSelected = isMobileLandscape,
                            onClick = {
                                onToggleMobileOrientation()
                                bumpOsd()
                            },
                            testTag = "player_mobile_rotate_button"
                        )
                    }

                    PlayerTopClockBadge()
                }

                // Bottom Control Bar (shared uniform aesthetic between Live TV and VOD)
                val seasonalPalette = LocalSeasonalPalette.current
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, CinemaScrimDeep, CinemaVoid)))
                ) {
                    SeasonalPlayerBottomBarEffect(
                        palette = seasonalPalette,
                        modifier = Modifier.matchParentSize()
                    )
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (isMobile) {
                                    Modifier
                                        .windowInsetsPadding(WindowInsets.navigationBars)
                                        .pointerInput(Unit) {
                                            detectTapGestures { bumpOsd() }
                                        }
                                } else {
                                    Modifier
                                }
                            )
                            .padding(
                                horizontal = if (isMobile) 14.dp else 28.dp,
                                vertical = if (isMobile) 12.dp else 16.dp
                            )
                    ) {
                    val isNarrowPortrait = maxWidth < 600.dp
                    val bottomActionMinHeight = if (isMobile) 48.dp else 40.dp
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                    if (activeTarget is PlayerTarget.Vod) {
                        val vodTarget = activeTarget as PlayerTarget.Vod
                        val vodInfoItem = effectiveVodItem ?: vodTarget.item
                        val cleanVodTitle = M3uAndCatalogParser.cleanVodProgramTitle(vodInfoItem.title)
                        val displayProgress = if (isScrubbing) {
                            scrubFraction.coerceIn(0f, 1f)
                        } else if (durationMs > 0L) {
                            (currentPosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                        } else {
                            0f
                        }
                        val displayPosMs = if (isScrubbing && durationMs > 0L) {
                            (displayProgress * durationMs).toLong()
                        } else {
                            currentPosMs
                        }

                        val epThumb = vodTarget.episode?.thumbnailUrl?.trim().orEmpty()
                        val vodPhotoUrl = when {
                            epThumb.isNotEmpty() -> epThumb
                            vodInfoItem.posterUrl.isNotBlank() -> vodInfoItem.posterUrl
                            else -> vodInfoItem.backdropUrl
                        }
                        val isLandscapePhoto = epThumb.isNotEmpty() || vodInfoItem.posterUrl.isBlank()

                        @Composable
                        fun VodBottomPhoto() {
                            Box(
                                modifier = Modifier
                                    .size(
                                        width = if (isLandscapePhoto) {
                                            if (isNarrowPortrait) 68.dp else 80.dp
                                        } else {
                                            if (isNarrowPortrait) 44.dp else 48.dp
                                        },
                                        height = if (isLandscapePhoto) {
                                            if (isNarrowPortrait) 46.dp else 54.dp
                                        } else {
                                            if (isNarrowPortrait) 60.dp else 66.dp
                                        }
                                    )
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(CinemaSurfaceElevated)
                                    .border(1.5.dp, CinemaBorder, RoundedCornerShape(12.dp))
                                    .testTag("player_bottom_vod_photo"),
                                contentAlignment = Alignment.Center
                            ) {
                                if (vodPhotoUrl.isNotBlank()) {
                                    val photoReq = remember(vodPhotoUrl) {
                                        ImageRequest.Builder(context)
                                            .data(vodPhotoUrl)
                                            .size(180, 180)
                                            .crossfade(false)
                                            .build()
                                    }
                                    AsyncImage(
                                        model = photoReq,
                                        contentDescription = cleanVodTitle,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Filled.Movie,
                                        contentDescription = cleanVodTitle,
                                        tint = XuperGold,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                            }
                        }

                        @Composable
                        fun VodBottomInfoRow(modifier: Modifier = Modifier) {
                            Row(
                                modifier = modifier,
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                VodBottomPhoto()

                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("player_vod_info_container"),
                                    verticalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    val seasonEpisodeLabel = vodTarget.episode?.let { ep ->
                                        val epClean = M3uAndCatalogParser.cleanEpisodeTitle(
                                            rawEpisodeTitle = ep.title,
                                            seriesTitle = cleanVodTitle,
                                            episodeNumber = ep.episodeNumber
                                        )
                                        val baseSeasonEp = "T${ep.seasonNumber} · E${ep.episodeNumber}"
                                        when {
                                            epClean.isBlank() ||
                                                epClean.equals(cleanVodTitle, ignoreCase = true) ||
                                                epClean.equals("Episodio ${ep.episodeNumber}", ignoreCase = true) -> baseSeasonEp
                                            else -> "$baseSeasonEp · $epClean"
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = cleanVodTitle,
                                            style = if (isNarrowPortrait) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                                            color = TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (!seasonEpisodeLabel.isNullOrBlank()) {
                                            Text(
                                                text = "/ $seasonEpisodeLabel",
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = XuperGold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }

                                    // Playback progress bar below title with elapsed and total duration (non-selectable)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Text(
                                            text = formatDuration(displayPosMs),
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            color = TextPrimary,
                                            maxLines = 1
                                        )
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(5.dp)
                                                .clip(RoundedCornerShape(3.dp))
                                                .background(CinemaBorder)
                                                .focusProperties { canFocus = false }
                                                .focusable()
                                                .testTag("vod_osd_progress_bar")
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxHeight()
                                                    .fillMaxWidth(displayProgress.coerceIn(0f, 1f))
                                                    .clip(RoundedCornerShape(3.dp))
                                                    .background(XuperCrimsonBright)
                                            )
                                        }
                                        Text(
                                            text = if (durationMs > 0L) formatDuration(durationMs) else "--:--",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = XuperGold,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }

                        @Composable
                        fun VodBottomActions() {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (isMobile) {
                                    XuperTvPillButton(
                                        text = "-15s",
                                        icon = Icons.Filled.FastRewind,
                                        onClick = { stepRelativeVodSeek(-15_000L, revealFullOsd = true) },
                                        testTag = "vod_mobile_rewind_button",
                                        fontSize = 12.5.sp,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                        minHeight = bottomActionMinHeight
                                    )
                                }
                                XuperTvPillButton(
                                    text = if (isPlaying) "Pausa" else "Play",
                                    icon = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    onClick = {
                                        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                                        bumpOsd()
                                    },
                                    testTag = "player_play_pause_button",
                                    modifier = Modifier
                                        .focusRequester(vodPlayPauseFocusRequester)
                                        .focusProperties {
                                            up = bottomUpTarget
                                            down = vodPlayPauseFocusRequester
                                        },
                                    fontSize = 12.5.sp,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                    minHeight = bottomActionMinHeight
                                )
                                if (isMobile) {
                                    XuperTvPillButton(
                                        text = "+15s",
                                        icon = Icons.Filled.FastForward,
                                        onClick = { stepRelativeVodSeek(15_000L, revealFullOsd = true) },
                                        testTag = "vod_mobile_forward_button",
                                        fontSize = 12.5.sp,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                        minHeight = bottomActionMinHeight
                                    )
                                }
                                if (vodInfoItem.seasons.isNotEmpty()) {
                                    XuperTvPillButton(
                                        text = "Siguiente",
                                        icon = Icons.Filled.SkipNext,
                                        onClick = { playNextEpisode() },
                                        testTag = "player_next_episode_button",
                                        modifier = Modifier.focusProperties {
                                            up = bottomUpTarget
                                            down = vodPlayPauseFocusRequester
                                        },
                                        fontSize = 12.5.sp,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                        minHeight = bottomActionMinHeight
                                    )
                                    XuperTvPillButton(
                                        text = "Episodios",
                                        icon = Icons.AutoMirrored.Filled.List,
                                        onClick = {
                                            pendingOsdFocusTarget = "episodes"
                                            activePopupInteractionTick += 1L
                                            showEpisodesDrawer = true
                                        },
                                        testTag = "player_episodes_button",
                                        modifier = Modifier
                                            .focusRequester(episodesButtonFocusRequester)
                                            .focusProperties {
                                                up = bottomUpTarget
                                                down = vodPlayPauseFocusRequester
                                            },
                                        fontSize = 12.5.sp,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                        minHeight = bottomActionMinHeight
                                    )
                                }
                                if (vodInfoItem.isYouTube) {
                                    XuperTvPillButton(
                                        text = if (isYouTubeSubscribed) "Suscrito" else "Suscribirse",
                                        icon = if (isYouTubeSubscribed) Icons.Filled.Check else Icons.Filled.Add,
                                        isSelected = isYouTubeSubscribed,
                                        isGoldAccent = isYouTubeSubscribed,
                                        onClick = {
                                            onToggleYouTubeSubscribe(
                                                vodInfoItem.youtubeChannelId,
                                                vodInfoItem.youtubeChannelHandle,
                                                vodInfoItem.youtubeChannelName,
                                                ""
                                            )
                                            bumpOsd()
                                        },
                                        testTag = "player_youtube_subscribe_btn",
                                        modifier = Modifier.focusProperties {
                                            up = bottomUpTarget
                                            down = vodPlayPauseFocusRequester
                                        },
                                        fontSize = 12.5.sp,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                        minHeight = bottomActionMinHeight
                                    )
                                    if (isMobile && !vodInfoItem.isYouTubeLive) {
                                        XuperTvPillButton(
                                            text = "Descargar",
                                            icon = Icons.Filled.Download,
                                            isGoldAccent = true,
                                            onClick = {
                                                activePopupInteractionTick += 1L
                                                showYouTubeDownloadModal = true
                                                onOpenYouTubeDownloadFormats(vodInfoItem)
                                            },
                                            testTag = "player_youtube_download_btn",
                                            fontSize = 12.5.sp,
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                            minHeight = bottomActionMinHeight
                                        )
                                    }
                                }
                                XuperTvPillButton(
                                    text = "Ajustes",
                                    icon = Icons.Filled.Settings,
                                    onClick = {
                                        pendingOsdFocusTarget = "settings"
                                        activePopupInteractionTick += 1L
                                        showPlayerSettingsModal = true
                                    },
                                    testTag = "player_settings_button",
                                    modifier = Modifier
                                        .focusRequester(settingsButtonFocusRequester)
                                        .focusProperties {
                                            up = bottomUpTarget
                                            down = vodPlayPauseFocusRequester
                                        },
                                    fontSize = 12.5.sp,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                    minHeight = bottomActionMinHeight
                                )
                            }
                        }

                        if (isNarrowPortrait) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                VodBottomInfoRow(modifier = Modifier.fillMaxWidth())
                                if (renderVodBottomActions) {
                                    VodBottomActions()
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                VodBottomInfoRow(modifier = Modifier.weight(1f))
                                if (renderVodBottomActions) {
                                    VodBottomActions()
                                }
                            }
                        }
                    } else {
                        val liveChannel = (activeTarget as PlayerTarget.Live).channel
                        val countryOrCategory = remember(liveChannel.name, liveChannel.category) {
                            M3uAndCatalogParser.inferChannelCategory(liveChannel.name, liveChannel.category)
                                .ifBlank { liveChannel.category }
                        }
                        val countryTimeZone = remember(countryOrCategory) {
                            CubaTimeUtils.resolveCountryTimeZone(countryOrCategory)
                        }

                        @Composable
                        fun LiveBottomInfoRow(modifier: Modifier = Modifier) {
                            Row(
                                modifier = modifier,
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(if (isNarrowPortrait) 52.dp else 62.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(CinemaSurfaceElevated)
                                        .border(1.5.dp, CinemaBorder, RoundedCornerShape(12.dp))
                                        .testTag("player_bottom_channel_logo"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (liveChannel.logoUrl.isNotBlank()) {
                                        val logoReq = remember(liveChannel.logoUrl) {
                                            ImageRequest.Builder(context)
                                                .data(liveChannel.logoUrl)
                                                .size(124, 124)
                                                .crossfade(false)
                                                .build()
                                        }
                                        AsyncImage(
                                            model = logoReq,
                                            contentDescription = liveChannel.name,
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(5.dp)
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Filled.LiveTv,
                                            contentDescription = liveChannel.name,
                                            tint = XuperGold,
                                            modifier = Modifier.size(26.dp)
                                        )
                                    }
                                }

                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("player_live_tech_container"),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = liveChannel.name,
                                        style = if (isNarrowPortrait) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )

                                    if (countryOrCategory.isNotBlank()) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                text = countryOrCategory,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = TextSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            if (countryTimeZone != null) {
                                                var countryClockStr by remember(countryTimeZone.id) {
                                                    mutableStateOf(CubaTimeUtils.formatClock12h(countryTimeZone))
                                                }
                                                LaunchedEffect(countryTimeZone.id) {
                                                    while (true) {
                                                        countryClockStr = CubaTimeUtils.formatClock12h(countryTimeZone)
                                                        delay(10_000L)
                                                    }
                                                }
                                                Text(
                                                    text = " - $countryClockStr",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = TextSecondary,
                                                    maxLines = 1,
                                                    modifier = Modifier.testTag("player_live_country_clock")
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        @Composable
                        fun LiveBottomActions() {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                XuperTvPillButton(
                                    text = "Canales (${allLiveChannels.size})",
                                    icon = Icons.AutoMirrored.Filled.List,
                                    onClick = {
                                        activePopupInteractionTick += 1L
                                        showChannelDrawer = true
                                    },
                                    testTag = "player_channels_drawer_button",
                                    modifier = Modifier
                                        .focusRequester(livePrimaryFocusRequester)
                                        .focusProperties { up = bottomUpTarget },
                                    fontSize = 12.5.sp,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                    minHeight = bottomActionMinHeight
                                )
                                XuperTvPillButton(
                                    text = "Ajustes",
                                    icon = Icons.Filled.Settings,
                                    onClick = {
                                        pendingOsdFocusTarget = "settings"
                                        activePopupInteractionTick += 1L
                                        showPlayerSettingsModal = true
                                    },
                                    testTag = "player_settings_button",
                                    modifier = Modifier
                                        .focusRequester(settingsButtonFocusRequester)
                                        .focusProperties { up = bottomUpTarget },
                                    fontSize = 12.5.sp,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                    minHeight = bottomActionMinHeight
                                )
                            }
                        }

                        if (isNarrowPortrait) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                LiveBottomInfoRow(modifier = Modifier.fillMaxWidth())
                                if (renderLiveBottomActions) {
                                    LiveBottomActions()
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                LiveBottomInfoRow(modifier = Modifier.weight(1f))
                                if (renderLiveBottomActions) {
                                    LiveBottomActions()
                                }
                            }
                        }
                    }
                    }
                    }
                }
            }
        }

        // Compact non-focusable background-free VOD seek indicator during silent DPAD Left/Right or mobile touch swipe/double-tap
        AnimatedVisibility(
            visible = showSilentVodSeekOverlay && !showOsd && !anyModalOpenNow && errorMessage == null && activeTarget is PlayerTarget.Vod,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .zIndex(6f)
                .fillMaxWidth()
                .then(if (isMobile) Modifier.windowInsetsPadding(WindowInsets.navigationBars) else Modifier)
                .padding(horizontal = if (isMobile) 16.dp else 32.dp, vertical = if (isMobile) 14.dp else 20.dp)
        ) {
            val vodInfoItem = effectiveVodItem ?: (activeTarget as PlayerTarget.Vod).item
            val cleanVodTitle = M3uAndCatalogParser.cleanVodProgramTitle(vodInfoItem.title)
            val displayProgress = if (isScrubbing) {
                scrubFraction.coerceIn(0f, 1f)
            } else if (durationMs > 0L) {
                (currentPosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
            val displayPosMs = if (isScrubbing && durationMs > 0L) {
                (displayProgress * durationMs).toLong()
            } else {
                currentPosMs
            }
            val textShadow = Shadow(
                color = PureBlack.copy(alpha = 0.88f),
                offset = Offset(0f, 1.5f),
                blurRadius = 6f
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("vod_silent_seek_indicator"),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = cleanVodTitle,
                        style = MaterialTheme.typography.titleMedium.copy(shadow = textShadow),
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = if (durationMs > 0L) {
                            "${formatDuration(displayPosMs)} / ${formatDuration(durationMs)}"
                        } else {
                            formatDuration(displayPosMs)
                        },
                        style = MaterialTheme.typography.titleSmall.copy(shadow = textShadow),
                        fontWeight = FontWeight.Bold,
                        color = XuperGold
                    )
                }
                LinearProgressIndicator(
                    progress = { displayProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp)),
                    color = XuperCrimsonBright,
                    trackColor = PureBlack.copy(alpha = 0.42f)
                )
            }
        }

        // Non-focusable Live TV bottom channel identification banner on DPAD_UP/DOWN zapping
        AnimatedVisibility(
            visible = showLiveZapBanner && !showOsd && !anyModalOpenNow && errorMessage == null && activeTarget is PlayerTarget.Live,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        ) {
            val zapChannel = (activeTarget as PlayerTarget.Live).channel
            val zapCountryOrCategory = remember(zapChannel.name, zapChannel.category) {
                M3uAndCatalogParser.inferChannelCategory(zapChannel.name, zapChannel.category)
                    .ifBlank { zapChannel.category }
            }
            val seasonalPalette = LocalSeasonalPalette.current
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, CinemaScrimDeep, CinemaVoid)))
                    .testTag("player_live_zap_banner")
            ) {
                SeasonalPlayerBottomBarEffect(
                    palette = seasonalPalette,
                    modifier = Modifier.matchParentSize()
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (isMobile) Modifier.windowInsetsPadding(WindowInsets.navigationBars) else Modifier)
                        .padding(horizontal = if (isMobile) 14.dp else 28.dp, vertical = if (isMobile) 12.dp else 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(if (isMobile) 52.dp else 58.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(CinemaSurfaceElevated)
                            .border(1.5.dp, CinemaBorder, RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (zapChannel.logoUrl.isNotBlank()) {
                            val logoReq = remember(zapChannel.logoUrl) {
                                ImageRequest.Builder(context)
                                    .data(zapChannel.logoUrl)
                                    .size(124, 124)
                                    .crossfade(false)
                                    .build()
                            }
                            AsyncImage(
                                model = logoReq,
                                contentDescription = zapChannel.name,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(5.dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.LiveTv,
                                contentDescription = zapChannel.name,
                                tint = XuperGold,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = zapChannel.name,
                            style = MaterialTheme.typography.titleLarge,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (zapCountryOrCategory.isNotBlank()) {
                            Text(
                                text = zapCountryOrCategory,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    PlayerTopClockBadge()
                }
            }
        }

        // Live Channel Visual Icon Grid Drawer (auto-centered & focused on active channel, NO Cerrar button)
        if (showChannelDrawer && activeTarget is PlayerTarget.Live) {
            val currentChannelId = (activeTarget as PlayerTarget.Live).channel.id
            val currentChannelIdx = remember(allLiveChannels, currentChannelId) {
                allLiveChannels.indexOfFirst { it.id == currentChannelId }.coerceAtLeast(0)
            }
            val drawerGridState = rememberLazyGridState()
            val currentChannelFocus = remember(currentChannelId) { FocusRequester() }
            LaunchedEffect(drawerGridState.isScrollInProgress) {
                activePopupScrolling = drawerGridState.isScrollInProgress
                if (drawerGridState.isScrollInProgress) {
                    activePopupInteractionTick += 1L
                }
            }
            LaunchedEffect(showChannelDrawer, currentChannelIdx, allLiveChannels.size) {
                if (allLiveChannels.isNotEmpty()) {
                    runCatching {
                        val preRowIdx = (currentChannelIdx - 3).coerceAtLeast(0)
                        drawerGridState.scrollToItem(preRowIdx)
                    }
                    delay(45L)
                    runCatching {
                        val layoutInfo = drawerGridState.layoutInfo
                        val viewportH = layoutInfo.viewportSize.height
                        val tileH = layoutInfo.visibleItemsInfo.firstOrNull()?.size?.height ?: 140
                        if (viewportH > tileH) {
                            val centerOffset = -((viewportH - tileH) / 2)
                            drawerGridState.scrollToItem(currentChannelIdx, centerOffset)
                        } else {
                            drawerGridState.scrollToItem(currentChannelIdx)
                        }
                    }
                    if (!isMobile) {
                        currentChannelFocus.requestFocusReliable()
                    }
                }
            }
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(60f)
                    .background(CinemaScrimDark)
                    .pointerInput(Unit) {
                        detectTapGestures { showChannelDrawer = false }
                    }
                    .then(if (isMobile) Modifier.windowInsetsPadding(WindowInsets.displayCutout) else Modifier)
                    .padding(
                        horizontal = if (isMobile) 12.dp else 24.dp,
                        vertical = if (isMobile) 8.dp else 24.dp
                    ),
                contentAlignment = if (isMobile) Alignment.Center else Alignment.CenterStart
            ) {
                val isLandscapeCompact = isMobile && maxHeight < 480.dp
                val drawerCols = when {
                    maxWidth < 520.dp -> 2
                    isLandscapeCompact -> 4
                    else -> 3
                }
                val cardMaxHeight = when {
                    isLandscapeCompact -> (maxHeight - 8.dp).coerceAtLeast(220.dp)
                    isMobile -> maxHeight * 0.90f
                    else -> maxHeight
                }
                Column(
                    modifier = Modifier
                        .then(
                            if (isMobile) Modifier.widthIn(max = 680.dp).fillMaxWidth() else Modifier.width(560.dp)
                        )
                        .heightIn(max = cardMaxHeight)
                        .fillMaxHeight(if (isMobile) 0.94f else 1f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(CinemaSurfaceElevated)
                        .border(1.dp, CinemaBorder, RoundedCornerShape(16.dp))
                        .trackModalTouchInteraction { activePopupInteractionTick += 1L }
                        .pointerInput(Unit) { detectTapGestures { } }
                        .tvTrapFocusGroup()
                        .padding(if (isLandscapeCompact) 12.dp else if (isMobile) 14.dp else 18.dp),
                    verticalArrangement = Arrangement.spacedBy(if (isLandscapeCompact) 8.dp else 12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Canales (${allLiveChannels.size})",
                            style = if (isLandscapeCompact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (isMobile) {
                            XuperTvPillButton(
                                text = "Cerrar",
                                icon = Icons.Filled.Close,
                                onClick = { showChannelDrawer = false },
                                testTag = "player_drawer_close",
                                fontSize = if (isLandscapeCompact) 12.sp else 13.sp,
                                contentPadding = PaddingValues(
                                    horizontal = 12.dp,
                                    vertical = if (isLandscapeCompact) 6.dp else 8.dp
                                )
                            )
                        }
                    }

                        if (allLiveChannels.isEmpty()) {
                            Text(
                                text = "No hay canales disponibles.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                                modifier = Modifier.padding(vertical = 16.dp)
                            )
                        } else {
                            val visibleDrawerChannelIds by remember(drawerGridState) {
                                derivedStateOf {
                                    drawerGridState.layoutInfo.visibleItemsInfo.mapTo(HashSet<Any>()) { it.key }
                                }
                            }
                            val isDrawerGridSettled by remember(drawerGridState) {
                                derivedStateOf { !drawerGridState.isScrollInProgress }
                            }
                            LazyVerticalGrid(
                                state = drawerGridState,
                                columns = GridCells.Fixed(drawerCols),
                                contentPadding = PaddingValues(4.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                gridItems(allLiveChannels.indices.toList(), key = { idx -> allLiveChannels[idx].id }) { idx ->
                                    val ch = allLiveChannels[idx]
                                    var tileFocused by remember { mutableStateOf(false) }
                                    val isCurrent = ch.id == currentChannelId
                                    val isVisibleInDrawer = ch.id in visibleDrawerChannelIds
                                    val shouldLoadDrawerLogo = isVisibleInDrawer
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .then(
                                                if (idx == currentChannelIdx) {
                                                    Modifier.focusRequester(currentChannelFocus)
                                                } else {
                                                    Modifier
                                                }
                                            )
                                            .testTag("player_drawer_ch_${ch.id}")
                                            .onFocusChanged {
                                                tileFocused = it.isFocused
                                                if (it.isFocused) {
                                                    activePopupInteractionTick += 1L
                                                }
                                            }
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null,
                                                onClick = {
                                                    showChannelDrawer = false
                                                    switchLiveTarget(ch)
                                                }
                                            ),
                                        shape = RoundedCornerShape(12.dp),
                                        color = when {
                                            tileFocused -> XuperCrimsonDark.copy(alpha = 0.72f)
                                            isCurrent -> XuperCrimson.copy(alpha = 0.35f)
                                            else -> CinemaSurface
                                        },
                                        border = BorderStroke(
                                            width = if (tileFocused) 2.5.dp else 1.dp,
                                            color = when {
                                                tileFocused -> FocusRingWhite
                                                isCurrent -> XuperGold
                                                else -> CinemaBorder
                                            }
                                        )
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 8.dp, vertical = 10.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(56.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(CinemaVoid),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (shouldLoadDrawerLogo && ch.logoUrl.isNotBlank()) {
                                                    val logoReq = remember(ch.logoUrl) {
                                                        ImageRequest.Builder(context)
                                                            .data(ch.logoUrl)
                                                            .size(112, 112)
                                                            .crossfade(false)
                                                            .build()
                                                    }
                                                    AsyncImage(
                                                        model = logoReq,
                                                        contentDescription = ch.name,
                                                        contentScale = ContentScale.Fit,
                                                        modifier = Modifier
                                                            .fillMaxSize()
                                                            .padding(4.dp)
                                                    )
                                                } else {
                                                    Icon(
                                                        imageVector = Icons.Filled.LiveTv,
                                                        contentDescription = ch.name,
                                                        tint = XuperGold,
                                                        modifier = Modifier.size(26.dp)
                                                    )
                                                }
                                            }
                                            Text(
                                                text = ch.name,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = TextPrimary,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                textAlign = TextAlign.Center
                                            )
                                        }
                                    }
                                }
                            }
                        }
                }
            }
        }

        // Series Episodes Drawer: Current Season ONLY in a Visual Icon/Thumbnail Grid
        if (showEpisodesDrawer && activeTarget is PlayerTarget.Vod) {
            val vod = activeTarget as PlayerTarget.Vod
            val baseVodItem = effectiveVodItem ?: vod.item
            val currentSeasonNumber = vod.episode?.seasonNumber
                ?: baseVodItem.seasons.firstOrNull()?.seasonNumber
                ?: 1
            val currentSeason = baseVodItem.seasons.firstOrNull { it.seasonNumber == currentSeasonNumber }
                ?: baseVodItem.seasons.firstOrNull()
            val seasonEpisodes = currentSeason?.episodes ?: emptyList()
            val currentEpIdx = remember(seasonEpisodes, vod.episode?.id) {
                seasonEpisodes.indexOfFirst { it.id == vod.episode?.id }.coerceAtLeast(0)
            }
            val episodesGridState = rememberLazyGridState()
            val currentEpFocus = remember(vod.episode?.id, currentSeasonNumber) { FocusRequester() }
            LaunchedEffect(episodesGridState.isScrollInProgress) {
                activePopupScrolling = episodesGridState.isScrollInProgress
                if (episodesGridState.isScrollInProgress) {
                    activePopupInteractionTick += 1L
                }
            }
            LaunchedEffect(showEpisodesDrawer, currentEpIdx, seasonEpisodes.size) {
                if (seasonEpisodes.isNotEmpty()) {
                    runCatching {
                        episodesGridState.scrollToItem((currentEpIdx - 3).coerceAtLeast(0))
                    }
                    if (!isMobile) {
                        currentEpFocus.requestFocusReliable()
                    }
                }
            }
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(60f)
                    .background(CinemaScrimDeep)
                    .pointerInput(Unit) {
                        detectTapGestures { showEpisodesDrawer = false }
                    }
                    .then(if (isMobile) Modifier.windowInsetsPadding(WindowInsets.displayCutout) else Modifier)
                    .padding(
                        horizontal = if (isMobile) 12.dp else 28.dp,
                        vertical = if (isMobile) 8.dp else 24.dp
                    ),
                contentAlignment = Alignment.Center
            ) {
                val isLandscapeCompact = isMobile && maxHeight < 480.dp
                val episodeCols = if (maxWidth < 520.dp) 1 else 3
                val cardMaxWidth = if (isMobile) {
                    (maxWidth - 16.dp).coerceAtMost(760.dp)
                } else {
                    maxWidth * 0.82f
                }
                val cardMaxHeight = when {
                    isLandscapeCompact -> (maxHeight - 8.dp).coerceAtLeast(220.dp)
                    isMobile -> maxHeight * 0.88f
                    else -> maxHeight * 0.86f
                }
                Column(
                    modifier = Modifier
                        .widthIn(max = cardMaxWidth)
                        .fillMaxWidth()
                        .heightIn(max = cardMaxHeight)
                        .fillMaxHeight(if (isLandscapeCompact) 0.96f else if (isMobile) 0.88f else 0.86f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(CinemaSurfaceElevated)
                        .border(1.dp, CinemaBorder, RoundedCornerShape(16.dp))
                        .trackModalTouchInteraction { activePopupInteractionTick += 1L }
                        .pointerInput(Unit) { detectTapGestures { } }
                        .tvTrapFocusGroup()
                        .testTag("player_episodes_drawer")
                        .padding(if (isLandscapeCompact) 12.dp else if (isMobile) 16.dp else 22.dp),
                    verticalArrangement = Arrangement.spacedBy(if (isLandscapeCompact) 8.dp else 14.dp)
                ) {
                    val cleanSeriesDrawerTitle = M3uAndCatalogParser.cleanVodProgramTitle(baseVodItem.title)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Temporada $currentSeasonNumber · $cleanSeriesDrawerTitle",
                            style = if (isLandscapeCompact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp)
                        )
                        if (isMobile) {
                            XuperTvPillButton(
                                text = "Cerrar",
                                icon = Icons.Filled.Close,
                                onClick = { showEpisodesDrawer = false },
                                testTag = "player_episodes_close",
                                fontSize = if (isLandscapeCompact) 12.sp else 13.sp,
                                contentPadding = PaddingValues(
                                    horizontal = 12.dp,
                                    vertical = if (isLandscapeCompact) 6.dp else 8.dp
                                )
                            )
                        }
                    }

                        if (seasonEpisodes.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "No hay episodios en esta temporada.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary
                                )
                            }
                        } else {
                            val visibleEpisodeIds by remember(episodesGridState) {
                                derivedStateOf {
                                    episodesGridState.layoutInfo.visibleItemsInfo.mapTo(HashSet<Any>()) { it.key }
                                }
                            }
                            val isEpisodesGridSettled by remember(episodesGridState) {
                                derivedStateOf { !episodesGridState.isScrollInProgress }
                            }
                            LazyVerticalGrid(
                                state = episodesGridState,
                                columns = GridCells.Fixed(episodeCols),
                                contentPadding = PaddingValues(4.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                gridItems(seasonEpisodes.indices.toList(), key = { idx -> seasonEpisodes[idx].id }) { idx ->
                                    val ep = seasonEpisodes[idx]
                                    var epFocused by remember { mutableStateOf(false) }
                                    val isCurrentEp = ep.id == vod.episode?.id
                                    val isEpVisible = ep.id in visibleEpisodeIds
                                    val shouldLoadEpThumb = isEpVisible
                                    val thumbUrl = ep.thumbnailUrl
                                        .ifBlank { baseVodItem.backdropUrl }
                                        .ifBlank { baseVodItem.posterUrl }
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .then(
                                                if (idx == currentEpIdx) {
                                                    Modifier.focusRequester(currentEpFocus)
                                                } else {
                                                    Modifier
                                                }
                                            )
                                            .testTag("player_ep_pick_${ep.id}")
                                            .onFocusChanged {
                                                epFocused = it.isFocused
                                                if (it.isFocused) {
                                                    activePopupInteractionTick += 1L
                                                }
                                            }
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null,
                                                onClick = {
                                                    saveVodProgressSnapshot()
                                                    hardStopCurrentStream()
                                                    activeStreamOverrideUrl = null
                                                    activeVariantHeaders = null
                                                    activeVariantLabel = null
                                                    selectedVariantIndex = null
                                                    variantSelectionNonce = 0
                                                    selectedVodTrackIndex = null
                                                    userExplicitVideoOverride = false
                                                    userExplicitAudioOverride = false
                                                    exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
                                                        .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                                                        .build()
                                                    resumeSeekTargetMs = 0L
                                                    isInPlaceVodSwitch = false
                                                    isInPlaceAudioSwitch = false
                                                    isWaitingResumeSync = false
                                                    isWaitingSeekSync = false
                                                    isBuffering = true
                                                    exoPlayer.volume = 1f
                                                    val nextTarget = PlayerTarget.Vod(baseVodItem, ep, 0L)
                                                    activeTarget = nextTarget
                                                    onTargetChanged(nextTarget)
                                                    showEpisodesDrawer = false
                                                    bumpOsd()
                                                }
                                            ),
                                        shape = RoundedCornerShape(12.dp),
                                        color = when {
                                            epFocused -> XuperCrimsonDark.copy(alpha = 0.78f)
                                            isCurrentEp -> XuperCrimson.copy(alpha = 0.36f)
                                            else -> CinemaSurface
                                        },
                                        border = BorderStroke(
                                            width = if (epFocused) 2.5.dp else 1.dp,
                                            color = when {
                                                epFocused -> FocusRingWhite
                                                isCurrentEp -> XuperGold
                                                else -> CinemaBorder
                                            }
                                        )
                                    ) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .aspectRatio(16f / 9f)
                                                    .background(CinemaVoid),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (shouldLoadEpThumb && thumbUrl.isNotBlank()) {
                                                    val epImgReq = remember(thumbUrl) {
                                                        ImageRequest.Builder(context)
                                                            .data(thumbUrl)
                                                            .size(320, 180)
                                                            .crossfade(false)
                                                            .build()
                                                    }
                                                    AsyncImage(
                                                        model = epImgReq,
                                                        contentDescription = ep.title,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.fillMaxSize()
                                                    )
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxSize()
                                                            .background(CinemaVoid.copy(alpha = 0.35f))
                                                    )
                                                }
                                                Icon(
                                                    imageVector = Icons.Filled.PlayCircle,
                                                    contentDescription = null,
                                                    tint = if (epFocused || isCurrentEp) XuperGold else TextPrimary.copy(alpha = 0.9f),
                                                    modifier = Modifier.size(34.dp)
                                                )
                                                Box(
                                                    modifier = Modifier
                                                        .align(Alignment.TopStart)
                                                        .padding(8.dp)
                                                        .clip(RoundedCornerShape(6.dp))
                                                        .background(CinemaScrimDeep.copy(alpha = 0.85f))
                                                        .padding(horizontal = 7.dp, vertical = 2.dp)
                                                ) {
                                                    Text(
                                                        text = "E${ep.episodeNumber}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = XuperGold,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                }
                                                if (ep.durationMinutes > 0) {
                                                    Box(
                                                        modifier = Modifier
                                                            .align(Alignment.BottomEnd)
                                                            .padding(8.dp)
                                                            .clip(RoundedCornerShape(6.dp))
                                                            .background(CinemaScrimDeep.copy(alpha = 0.85f))
                                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                                    ) {
                                                        Text(
                                                            text = M3uAndCatalogParser.formatDurationCompactHm(ep.durationMinutes),
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = TextPrimary
                                                        )
                                                    }
                                                }
                                            }
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                                verticalArrangement = Arrangement.spacedBy(2.dp)
                                            ) {
                                                val cleanEpDrawerTitle = M3uAndCatalogParser.cleanEpisodeTitle(
                                                    rawEpisodeTitle = ep.title,
                                                    seriesTitle = baseVodItem.title,
                                                    episodeNumber = ep.episodeNumber
                                                )
                                                Text(
                                                    text = cleanEpDrawerTitle,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = TextPrimary,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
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

        // Unified Single-Screen Playback Settings Modal (Quality, Unified Audio, Subtitles, Screen Fit, Smoothness)
        if (showPlayerSettingsModal) {
            val settingsCloseFocus = remember { FocusRequester() }
            val settingsFirstOptionFocus = remember { FocusRequester() }
            val settingsAspectFocus = remember { FocusRequester() }
            val settingsScrollState = rememberScrollState()
            val optionMinHeight = if (isMobile) 48.dp else 40.dp
            val activeTargetTitle = when (val t = activeTarget) {
                is PlayerTarget.Live -> t.channel.name
                is PlayerTarget.Vod -> {
                    val baseTitle = M3uAndCatalogParser.cleanVodProgramTitle((effectiveVodItem ?: t.item).title)
                    val ep = t.episode
                    if (ep != null) "$baseTitle · T${ep.seasonNumber} E${ep.episodeNumber}" else baseTitle
                }
            }
            val unifiedQualityOptions = remember(
                detectedVideoTracks,
                qualityVariants,
                activeVariantIdx,
                manualAutoSelected,
                detectedVideoHeight,
                activeVariantLabel
            ) {
                PlayerSettingsSupport.buildUnifiedQualityOptions(
                    detectedVideoTracks = detectedVideoTracks,
                    qualityVariants = qualityVariants,
                    activeVariantIdx = activeVariantIdx,
                    manualAutoSelected = manualAutoSelected,
                    detectedVideoHeight = detectedVideoHeight,
                    activeVariantLabel = activeVariantLabel
                )
            }
            val qualitySummary = remember(
                unifiedQualityOptions,
                detectedVideoHeight,
                manualAutoSelected
            ) {
                PlayerSettingsSupport.activeQualitySummary(
                    qualityOptions = unifiedQualityOptions,
                    detectedVideoHeight = detectedVideoHeight,
                    manualAutoSelected = manualAutoSelected
                )
            }
            val vodItemForSettings = (activeTarget as? PlayerTarget.Vod)?.let { effectiveVodItem ?: it.item }
            val unifiedAudioOptions = remember(
                activeTarget,
                detectedAudioTracks,
                qualityVariants,
                activeVariantIdx,
                vodItemForSettings?.audioTracks,
                effectiveVodPrefs.audioLanguage,
                isResolvingStream
            ) {
                PlayerSettingsSupport.buildUnifiedAudioOptions(
                    isVod = activeTarget is PlayerTarget.Vod,
                    detectedAudioTracks = detectedAudioTracks,
                    qualityVariants = qualityVariants,
                    activeVariantIdx = activeVariantIdx,
                    itemAudioTracks = if (resolvedStream != null) emptyList() else vodItemForSettings?.audioTracks.orEmpty(),
                    preferredAudioLanguage = effectiveVodPrefs.audioLanguage,
                    isResolvingStream = isResolvingStream
                )
            }
            val audioSummary = unifiedAudioOptions.firstOrNull { it.isSelected }?.label
                ?: if (isResolvingStream) "Cargando…" else "Audio original"

            LaunchedEffect(settingsScrollState.isScrollInProgress) {
                activePopupScrolling = settingsScrollState.isScrollInProgress
                if (settingsScrollState.isScrollInProgress) {
                    activePopupInteractionTick += 1L
                }
            }
            LaunchedEffect(Unit) {
                val freshTracks = exoPlayer.currentTracks
                val freshVideo = extractNormalizedVideo(freshTracks)
                if (freshVideo.isNotEmpty()) detectedVideoTracks = freshVideo
                val freshAudio = extractAudioTracks(freshTracks)
                if (freshAudio.isNotEmpty()) detectedAudioTracks = freshAudio
                if (activeTarget is PlayerTarget.Live) {
                    val freshText = VodSubtitleSupport.extractLiveTextTrackOptions(freshTracks)
                    if (freshText.isNotEmpty()) detectedLiveTextTracks = freshText
                }
                if (!isMobile) {
                    if (!settingsFirstOptionFocus.requestFocusReliable(maxAttempts = 4)) {
                        settingsAspectFocus.requestFocusReliable(maxAttempts = 4)
                    }
                }
            }
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(60f)
                    .background(CinemaScrimDeep)
                    .pointerInput(Unit) {
                        detectTapGestures { showPlayerSettingsModal = false }
                    }
                    .then(
                        if (isMobile) {
                            Modifier
                                .windowInsetsPadding(WindowInsets.displayCutout)
                                .windowInsetsPadding(WindowInsets.navigationBars)
                        } else {
                            Modifier
                        }
                    )
                    .padding(
                        horizontal = if (isMobile) 12.dp else 24.dp,
                        vertical = if (isMobile) 8.dp else 18.dp
                    ),
                contentAlignment = Alignment.Center
            ) {
                val isLandscapeCompact = isMobile && maxHeight < 480.dp
                val cardMaxWidth = if (isMobile) {
                    (maxWidth - 12.dp).coerceAtMost(680.dp)
                } else {
                    (maxWidth * 0.86f).coerceAtMost(880.dp)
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
                        .clip(RoundedCornerShape(20.dp))
                        .background(CinemaSurfaceElevated)
                        .border(1.dp, CinemaBorder, RoundedCornerShape(20.dp))
                        .trackModalTouchInteraction { activePopupInteractionTick += 1L }
                        .pointerInput(Unit) { detectTapGestures { } }
                        .tvTrapFocusGroup()
                        .testTag("player_settings_modal")
                        .padding(if (isLandscapeCompact) 14.dp else if (isMobile) 16.dp else 22.dp),
                    verticalArrangement = Arrangement.spacedBy(if (isLandscapeCompact) 10.dp else 14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(if (isLandscapeCompact) 34.dp else 38.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(XuperCrimsonDark.copy(alpha = 0.6f))
                                    .border(1.dp, XuperGold.copy(alpha = 0.45f), RoundedCornerShape(10.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Tune,
                                    contentDescription = null,
                                    tint = XuperGold,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(
                                    text = "Ajustes",
                                    style = if (isLandscapeCompact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (activeTargetTitle.isNotBlank()) {
                                    Text(
                                        text = activeTargetTitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        if (isMobile) {
                            XuperTvPillButton(
                                text = "Listo",
                                icon = Icons.Filled.Check,
                                onClick = { showPlayerSettingsModal = false },
                                testTag = "player_settings_close",
                                fontSize = if (isLandscapeCompact) 12.sp else 13.sp,
                                minHeight = optionMinHeight,
                                contentPadding = PaddingValues(
                                    horizontal = 14.dp,
                                    vertical = if (isLandscapeCompact) 6.dp else 8.dp
                                ),
                                modifier = Modifier.focusRequester(settingsCloseFocus)
                            )
                        }
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .fillMaxWidth()
                            .verticalScroll(settingsScrollState),
                        verticalArrangement = Arrangement.spacedBy(if (isLandscapeCompact) 10.dp else 12.dp)
                    ) {
                        // 1. Calidad de imagen
                        PlayerSettingsSectionCard(
                            title = "Calidad de imagen",
                            summary = qualitySummary,
                            icon = Icons.Filled.Hd
                        ) {
                            if (detectedVideoTracks.isEmpty() && qualityVariants.size <= 1 && (isResolvingStream || isBuffering)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CircularProgressIndicator(
                                        color = XuperCrimsonBright,
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp
                                    )
                                    Text(
                                        text = "Comprobando calidades disponibles…",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary
                                    )
                                }
                            } else {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    unifiedQualityOptions.forEachIndexed { idx, opt ->
                                        XuperTvPillButton(
                                            text = opt.label,
                                            icon = if (opt.isAuto) Icons.Filled.Hd else null,
                                            isSelected = opt.isSelected,
                                            isGoldAccent = opt.isAuto,
                                            onClick = {
                                                activePopupInteractionTick += 1L
                                                when {
                                                    opt.isAuto -> selectHlsTrack(null)
                                                    opt.hlsTrack != null -> selectHlsTrack(opt.hlsTrack)
                                                    opt.variantIndex != null -> {
                                                        qualityVariants.getOrNull(opt.variantIndex)?.let { variant ->
                                                            selectStreamVariant(variant, opt.variantIndex)
                                                        }
                                                    }
                                                }
                                            },
                                            testTag = opt.testTag,
                                            fontSize = 12.5.sp,
                                            minHeight = optionMinHeight,
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                            modifier = if (idx == 0) Modifier.focusRequester(settingsFirstOptionFocus) else Modifier
                                        )
                                    }
                                }
                            }
                        }

                        // 2. Audio unificado (sin duplicados ni tecnicismos)
                        PlayerSettingsSectionCard(
                            title = "Audio",
                            summary = audioSummary,
                            icon = Icons.Filled.Audiotrack
                        ) {
                            if (unifiedAudioOptions.isEmpty() && isResolvingStream) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CircularProgressIndicator(
                                        color = XuperCrimsonBright,
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp
                                    )
                                    Text(
                                        text = "Comprobando audios disponibles…",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary
                                    )
                                }
                            } else {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    unifiedAudioOptions.forEachIndexed { idx, audioOpt ->
                                        XuperTvPillButton(
                                            text = audioOpt.label,
                                            icon = Icons.Filled.Audiotrack,
                                            isSelected = audioOpt.isSelected,
                                            onClick = {
                                                activePopupInteractionTick += 1L
                                                when {
                                                    audioOpt.track != null -> {
                                                        selectAudioTrack(audioOpt.track, audioOpt.preferenceLanguageValue)
                                                    }
                                                    audioOpt.variantIndex != null -> {
                                                        qualityVariants.getOrNull(audioOpt.variantIndex)?.let { variant ->
                                                            selectStreamVariant(variant, audioOpt.variantIndex)
                                                        }
                                                    }
                                                    activeTarget is PlayerTarget.Vod -> {
                                                        val vodId = (activeTarget as PlayerTarget.Vod).item.id
                                                        onUpdateVodAudioAndSubs(
                                                            vodId,
                                                            audioOpt.preferenceLanguageValue,
                                                            null,
                                                            null,
                                                            null,
                                                            null,
                                                            null
                                                        )
                                                    }
                                                }
                                            },
                                            testTag = audioOpt.testTag,
                                            fontSize = 12.5.sp,
                                            minHeight = optionMinHeight,
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                            modifier = if (unifiedQualityOptions.isEmpty() && idx == 0) Modifier.focusRequester(settingsFirstOptionFocus) else Modifier
                                        )
                                    }
                                }
                            }
                        }

                        // 3. Subtítulos / CC (VOD y Canales en vivo cuando el stream incluye CC o subtítulos)
                        if (activeTarget is PlayerTarget.Vod) {
                            val vodItem = (activeTarget as PlayerTarget.Vod).item
                            val mergedSubLangs = remember(
                                vodItem.subtitleLanguages,
                                resolvedStream,
                                tracksRevision
                            ) {
                                VodSubtitleSupport.mergeSubtitleLanguageOptions(
                                    itemLanguages = if (resolvedStream != null) emptyList() else vodItem.subtitleLanguages,
                                    streamSubtitles = resolvedStream?.subtitles.orEmpty(),
                                    tracks = exoPlayer.currentTracks
                                )
                            }
                            val realSubLangs = remember(mergedSubLangs) {
                                mergedSubLangs
                                    .map { it.trim() }
                                    .filter { it.isNotEmpty() && !it.equals("Desactivado", ignoreCase = true) }
                            }
                            val selectedSubLang = remember(
                                realSubLangs,
                                effectiveVodPrefs.subtitleEnabled,
                                effectiveVodPrefs.subtitleLanguage
                            ) {
                                if (!effectiveVodPrefs.subtitleEnabled || realSubLangs.isEmpty()) {
                                    ""
                                } else {
                                    val prefCode = VodSubtitleSupport.normalizeLanguageCode(effectiveVodPrefs.subtitleLanguage)
                                    realSubLangs.firstOrNull {
                                        it.equals(effectiveVodPrefs.subtitleLanguage, ignoreCase = true)
                                    } ?: realSubLangs.firstOrNull {
                                        prefCode.isNotEmpty() && VodSubtitleSupport.normalizeLanguageCode(it) == prefCode
                                    } ?: realSubLangs.first()
                                }
                            }
                            val subSummary = when {
                                realSubLangs.isEmpty() -> if (isResolvingStream) "Comprobando…" else "No disponibles"
                                effectiveVodPrefs.subtitleEnabled -> selectedSubLang
                                else -> "Desactivados"
                            }

                            PlayerSettingsSectionCard(
                                title = "Subtítulos",
                                summary = subSummary,
                                icon = Icons.Filled.Subtitles,
                                modifier = Modifier.animateContentSize()
                            ) {
                                if (realSubLangs.isEmpty()) {
                                    Text(
                                        text = if (isResolvingStream) {
                                            "Buscando subtítulos disponibles…"
                                        } else {
                                            "No hay subtítulos disponibles para este título"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary,
                                        modifier = Modifier.testTag("audio_subs_unavailable")
                                    )
                                } else {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        XuperTvPillButton(
                                            text = if (effectiveVodPrefs.subtitleEnabled) "Activados" else "Desactivados",
                                            isSelected = effectiveVodPrefs.subtitleEnabled,
                                            isGoldAccent = effectiveVodPrefs.subtitleEnabled,
                                            onClick = {
                                                activePopupInteractionTick += 1L
                                                val nextEnabled = !effectiveVodPrefs.subtitleEnabled
                                                val prefCode = VodSubtitleSupport.normalizeLanguageCode(effectiveVodPrefs.subtitleLanguage)
                                                val matchingRealLang = realSubLangs.firstOrNull {
                                                    it.equals(effectiveVodPrefs.subtitleLanguage, ignoreCase = true)
                                                } ?: realSubLangs.firstOrNull {
                                                    prefCode.isNotEmpty() && VodSubtitleSupport.normalizeLanguageCode(it) == prefCode
                                                }
                                                val nextLang = if (nextEnabled &&
                                                    (effectiveVodPrefs.subtitleLanguage.equals("Desactivado", ignoreCase = true) ||
                                                        matchingRealLang == null)
                                                ) {
                                                    matchingRealLang ?: realSubLangs.first()
                                                } else {
                                                    null
                                                }
                                                onUpdateVodAudioAndSubs(
                                                    vodItem.id,
                                                    null,
                                                    nextEnabled,
                                                    nextLang,
                                                    null,
                                                    null,
                                                    null
                                                )
                                                VodSubtitleSupport.applyTrackSelection(
                                                    player = exoPlayer,
                                                    target = activeTarget,
                                                    subtitleEnabled = nextEnabled,
                                                    subtitleLanguage = nextLang ?: effectiveVodPrefs.subtitleLanguage
                                                )
                                            },
                                            testTag = "audio_subs_toggle",
                                            fontSize = 12.5.sp,
                                            minHeight = optionMinHeight,
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                                        )
                                        realSubLangs.forEach { lang ->
                                            XuperTvPillButton(
                                                text = lang,
                                                isSelected = effectiveVodPrefs.subtitleEnabled && lang == selectedSubLang,
                                                onClick = {
                                                    activePopupInteractionTick += 1L
                                                    onUpdateVodAudioAndSubs(
                                                        vodItem.id,
                                                        null,
                                                        true,
                                                        lang,
                                                        null,
                                                        null,
                                                        null
                                                    )
                                                    VodSubtitleSupport.applyTrackSelection(
                                                        player = exoPlayer,
                                                        target = activeTarget,
                                                        subtitleEnabled = true,
                                                        subtitleLanguage = lang
                                                    )
                                                },
                                                testTag = "player_sub_lang_${PlayerSettingsSupport.toTestTagSlug(lang)}",
                                                fontSize = 12.5.sp,
                                                minHeight = optionMinHeight,
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                                            )
                                        }
                                    }

                                    if (effectiveVodPrefs.subtitleEnabled) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(top = 4.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            PlayerSettingsSubRow(label = "Tamaño") {
                                                SubtitleSize.entries.forEach { size ->
                                                    XuperTvPillButton(
                                                        text = size.label,
                                                        isSelected = activeSubSize == size,
                                                        onClick = {
                                                            activePopupInteractionTick += 1L
                                                            pendingSubSize = size
                                                            onUpdateVodAudioAndSubs(
                                                                vodItem.id,
                                                                null,
                                                                null,
                                                                null,
                                                                size,
                                                                null,
                                                                null
                                                            )
                                                        },
                                                        testTag = "player_sub_size_${size.name.lowercase()}",
                                                        fontSize = 12.sp,
                                                        minHeight = optionMinHeight,
                                                        contentPadding = PaddingValues(horizontal = 11.dp, vertical = 6.dp)
                                                    )
                                                }
                                            }
                                            PlayerSettingsSubRow(label = "Color") {
                                                SubtitleColor.entries.forEach { color ->
                                                    XuperTvPillButton(
                                                        text = color.label,
                                                        isSelected = activeSubColor == color,
                                                        onClick = {
                                                            activePopupInteractionTick += 1L
                                                            pendingSubColor = color
                                                            onUpdateVodAudioAndSubs(
                                                                vodItem.id,
                                                                null,
                                                                null,
                                                                null,
                                                                null,
                                                                color,
                                                                null
                                                            )
                                                        },
                                                        testTag = "player_sub_color_${color.name.lowercase()}",
                                                        fontSize = 12.sp,
                                                        minHeight = optionMinHeight,
                                                        contentPadding = PaddingValues(horizontal = 11.dp, vertical = 6.dp)
                                                    )
                                                }
                                            }
                                            PlayerSettingsSubRow(label = "Fondo") {
                                                SubtitleBackground.entries.forEach { bg ->
                                                    XuperTvPillButton(
                                                        text = PlayerSettingsSupport.subtitleBackgroundFriendlyLabel(bg),
                                                        isSelected = activeSubBg == bg,
                                                        onClick = {
                                                            activePopupInteractionTick += 1L
                                                            pendingSubBg = bg
                                                            onUpdateVodAudioAndSubs(
                                                                vodItem.id,
                                                                null,
                                                                null,
                                                                null,
                                                                null,
                                                                null,
                                                                bg
                                                            )
                                                        },
                                                        testTag = "player_sub_bg_${bg.name.lowercase()}",
                                                        fontSize = 12.sp,
                                                        minHeight = optionMinHeight,
                                                        contentPadding = PaddingValues(horizontal = 11.dp, vertical = 6.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        } else if (activeTarget is PlayerTarget.Live) {
                            val liveChannel = (activeTarget as PlayerTarget.Live).channel
                            val liveTextTracks = remember(detectedLiveTextTracks, tracksRevision) {
                                detectedLiveTextTracks.ifEmpty {
                                    VodSubtitleSupport.extractLiveTextTrackOptions(exoPlayer.currentTracks)
                                }
                            }
                            val selectedLiveTrack = remember(
                                liveTextTracks,
                                effectiveLiveChannelSub
                            ) {
                                if (!effectiveLiveChannelSub.subtitleEnabled || liveTextTracks.isEmpty()) {
                                    null
                                } else {
                                    val prefCode = VodSubtitleSupport.normalizeLanguageCode(
                                        effectiveLiveChannelSub.subtitleLanguage.orEmpty()
                                    )
                                    liveTextTracks.firstOrNull {
                                        !effectiveLiveChannelSub.subtitleTrackId.isNullOrBlank() &&
                                            it.trackKey == effectiveLiveChannelSub.subtitleTrackId
                                    } ?: liveTextTracks.firstOrNull {
                                        prefCode.isNotEmpty() && it.languageCode == prefCode
                                    } ?: liveTextTracks.firstOrNull {
                                        !effectiveLiveChannelSub.subtitleLanguage.isNullOrBlank() &&
                                            it.label.equals(effectiveLiveChannelSub.subtitleLanguage, ignoreCase = true)
                                    } ?: liveTextTracks.firstOrNull { it.isSelected } ?: liveTextTracks.first()
                                }
                            }
                            val liveSubSummary = when {
                                liveTextTracks.isEmpty() -> if (isResolvingStream || isBuffering) "Comprobando…" else "No disponibles"
                                effectiveLiveChannelSub.subtitleEnabled -> selectedLiveTrack?.label ?: "Activados"
                                else -> "Desactivados"
                            }

                            PlayerSettingsSectionCard(
                                title = "Subtítulos / CC",
                                summary = liveSubSummary,
                                icon = Icons.Filled.Subtitles,
                                modifier = Modifier.animateContentSize()
                            ) {
                                if (liveTextTracks.isEmpty()) {
                                    Text(
                                        text = if (isResolvingStream || isBuffering) {
                                            "Buscando subtítulos o CC disponibles…"
                                        } else {
                                            "No hay subtítulos ni CC disponibles para este canal"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary,
                                        modifier = Modifier.testTag("audio_subs_unavailable")
                                    )
                                } else {
                                    val usedLiveTagSlugs = mutableMapOf<String, Int>()
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        XuperTvPillButton(
                                            text = if (effectiveLiveChannelSub.subtitleEnabled) "Activados" else "Desactivados",
                                            isSelected = effectiveLiveChannelSub.subtitleEnabled,
                                            isGoldAccent = effectiveLiveChannelSub.subtitleEnabled,
                                            onClick = {
                                                activePopupInteractionTick += 1L
                                                val nextEnabled = !effectiveLiveChannelSub.subtitleEnabled
                                                val chosenTrack = if (nextEnabled) {
                                                    val prefCode = VodSubtitleSupport.normalizeLanguageCode(
                                                        effectiveLiveChannelSub.subtitleLanguage.orEmpty()
                                                    )
                                                    liveTextTracks.firstOrNull {
                                                        !effectiveLiveChannelSub.subtitleTrackId.isNullOrBlank() &&
                                                            it.trackKey == effectiveLiveChannelSub.subtitleTrackId
                                                    } ?: liveTextTracks.firstOrNull {
                                                        prefCode.isNotEmpty() && it.languageCode == prefCode
                                                    } ?: liveTextTracks.first()
                                                } else {
                                                    null
                                                }
                                                val nextOverride = effectiveLiveChannelSub.copy(
                                                    subtitleEnabled = nextEnabled,
                                                    subtitleTrackId = chosenTrack?.trackKey ?: effectiveLiveChannelSub.subtitleTrackId,
                                                    subtitleLanguage = chosenTrack?.label ?: effectiveLiveChannelSub.subtitleLanguage
                                                )
                                                pendingChannelSubOverride = nextOverride
                                                onUpdateChannelSubtitles(
                                                    liveChannel.id,
                                                    nextEnabled,
                                                    chosenTrack?.trackKey,
                                                    chosenTrack?.label,
                                                    null,
                                                    null,
                                                    null
                                                )
                                                VodSubtitleSupport.applyTrackSelection(
                                                    player = exoPlayer,
                                                    target = activeTarget,
                                                    subtitleEnabled = false,
                                                    subtitleLanguage = "",
                                                    liveChannelSubtitleEnabled = nextEnabled,
                                                    liveChannelPreferredTrackId = nextOverride.subtitleTrackId,
                                                    liveChannelPreferredLanguage = nextOverride.subtitleLanguage.orEmpty()
                                                )
                                            },
                                            testTag = "audio_subs_toggle",
                                            fontSize = 12.5.sp,
                                            minHeight = optionMinHeight,
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                                        )
                                        liveTextTracks.forEach { trackOpt ->
                                            val baseSlug = PlayerSettingsSupport.toTestTagSlug(trackOpt.label)
                                            val slugOrd = (usedLiveTagSlugs[baseSlug] ?: 0) + 1
                                            usedLiveTagSlugs[baseSlug] = slugOrd
                                            val pillTag = if (slugOrd == 1) {
                                                "player_sub_lang_$baseSlug"
                                            } else {
                                                "player_sub_lang_${baseSlug}_$slugOrd"
                                            }
                                            XuperTvPillButton(
                                                text = trackOpt.label,
                                                isSelected = effectiveLiveChannelSub.subtitleEnabled &&
                                                    selectedLiveTrack?.trackKey == trackOpt.trackKey,
                                                onClick = {
                                                    activePopupInteractionTick += 1L
                                                    val nextOverride = LiveChannelSubtitleOverride(
                                                        subtitleEnabled = true,
                                                        subtitleTrackId = trackOpt.trackKey,
                                                        subtitleLanguage = trackOpt.label
                                                    )
                                                    pendingChannelSubOverride = nextOverride
                                                    onUpdateChannelSubtitles(
                                                        liveChannel.id,
                                                        true,
                                                        trackOpt.trackKey,
                                                        trackOpt.label,
                                                        null,
                                                        null,
                                                        null
                                                    )
                                                    VodSubtitleSupport.applyTrackSelection(
                                                        player = exoPlayer,
                                                        target = activeTarget,
                                                        subtitleEnabled = false,
                                                        subtitleLanguage = "",
                                                        liveChannelSubtitleEnabled = true,
                                                        liveChannelPreferredTrackId = trackOpt.trackKey,
                                                        liveChannelPreferredLanguage = trackOpt.label
                                                    )
                                                },
                                                testTag = pillTag,
                                                fontSize = 12.5.sp,
                                                minHeight = optionMinHeight,
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                                            )
                                        }
                                    }

                                    if (effectiveLiveChannelSub.subtitleEnabled) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(top = 4.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            PlayerSettingsSubRow(label = "Tamaño") {
                                                SubtitleSize.entries.forEach { size ->
                                                    XuperTvPillButton(
                                                        text = size.label,
                                                        isSelected = activeSubSize == size,
                                                        onClick = {
                                                            activePopupInteractionTick += 1L
                                                            pendingSubSize = size
                                                            onUpdateChannelSubtitles(
                                                                liveChannel.id,
                                                                null,
                                                                null,
                                                                null,
                                                                size,
                                                                null,
                                                                null
                                                            )
                                                        },
                                                        testTag = "player_sub_size_${size.name.lowercase()}",
                                                        fontSize = 12.sp,
                                                        minHeight = optionMinHeight,
                                                        contentPadding = PaddingValues(horizontal = 11.dp, vertical = 6.dp)
                                                    )
                                                }
                                            }
                                            PlayerSettingsSubRow(label = "Color") {
                                                SubtitleColor.entries.forEach { color ->
                                                    XuperTvPillButton(
                                                        text = color.label,
                                                        isSelected = activeSubColor == color,
                                                        onClick = {
                                                            activePopupInteractionTick += 1L
                                                            pendingSubColor = color
                                                            onUpdateChannelSubtitles(
                                                                liveChannel.id,
                                                                null,
                                                                null,
                                                                null,
                                                                null,
                                                                color,
                                                                null
                                                            )
                                                        },
                                                        testTag = "player_sub_color_${color.name.lowercase()}",
                                                        fontSize = 12.sp,
                                                        minHeight = optionMinHeight,
                                                        contentPadding = PaddingValues(horizontal = 11.dp, vertical = 6.dp)
                                                    )
                                                }
                                            }
                                            PlayerSettingsSubRow(label = "Fondo") {
                                                SubtitleBackground.entries.forEach { bg ->
                                                    XuperTvPillButton(
                                                        text = PlayerSettingsSupport.subtitleBackgroundFriendlyLabel(bg),
                                                        isSelected = activeSubBg == bg,
                                                        onClick = {
                                                            activePopupInteractionTick += 1L
                                                            pendingSubBg = bg
                                                            onUpdateChannelSubtitles(
                                                                liveChannel.id,
                                                                null,
                                                                null,
                                                                null,
                                                                null,
                                                                null,
                                                                bg
                                                            )
                                                        },
                                                        testTag = "player_sub_bg_${bg.name.lowercase()}",
                                                        fontSize = 12.sp,
                                                        minHeight = optionMinHeight,
                                                        contentPadding = PaddingValues(horizontal = 11.dp, vertical = 6.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 4. Tamaño de pantalla
                        PlayerSettingsSectionCard(
                            title = "Tamaño de pantalla",
                            summary = PlayerSettingsSupport.aspectRatioFriendlyLabel(preferences.aspectRatioMode),
                            icon = Icons.Filled.AspectRatio
                        ) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AspectRatioMode.entries.forEachIndexed { idx, ratio ->
                                    XuperTvPillButton(
                                        text = PlayerSettingsSupport.aspectRatioFriendlyLabel(ratio),
                                        icon = Icons.Filled.AspectRatio,
                                        isSelected = preferences.aspectRatioMode == ratio,
                                        onClick = {
                                            activePopupInteractionTick += 1L
                                            onUpdateAspectRatio(ratio)
                                        },
                                        testTag = "player_aspect_${ratio.name.lowercase()}",
                                        fontSize = 12.5.sp,
                                        minHeight = optionMinHeight,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                        modifier = if (idx == 0) Modifier.focusRequester(settingsAspectFocus) else Modifier
                                    )
                                }
                            }
                        }

                        if ((activeTarget as? PlayerTarget.Vod)?.item?.isYouTube == true) {
                            PlayerSettingsSectionCard(
                                title = "Bloqueador de anuncios",
                                summary = if (sponsorSkipEnabled) "Activo" else "Pausado",
                                icon = Icons.Filled.Shield
                            ) {
                                XuperTvPillButton(
                                    text = if (sponsorSkipEnabled) {
                                        "SponsorBlock + AdBlock activado"
                                    } else {
                                        "Saltar patrocinios pausado"
                                    },
                                    icon = Icons.Filled.Shield,
                                    isSelected = sponsorSkipEnabled,
                                    isGoldAccent = sponsorSkipEnabled,
                                    onClick = {
                                        activePopupInteractionTick += 1L
                                        sponsorSkipEnabled = !sponsorSkipEnabled
                                    },
                                    testTag = "player_sponsorblock_toggle",
                                    fontSize = 12.5.sp,
                                    minHeight = optionMinHeight,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(2.dp))
                    }
                }
            }
        }

        val vodForDownload = (activeTarget as? PlayerTarget.Vod)?.let { effectiveVodItem ?: it.item }
        if (isMobile && showYouTubeDownloadModal && vodForDownload != null && vodForDownload.isYouTube) {
            YouTubeDownloadFormatDialog(
                media = vodForDownload,
                formats = youtubeDownloadFormats,
                isLoading = isLoadingYouTubeDownloadFormats,
                errorMessage = youtubeDownloadFormatsError,
                onRetryLoad = { onOpenYouTubeDownloadFormats(vodForDownload) },
                onSelectFormat = { fmt ->
                    onStartYouTubeDownload(vodForDownload, fmt)
                    showYouTubeDownloadModal = false
                },
                onDismiss = { showYouTubeDownloadModal = false }
            )
        }
    }
}

@Composable
private fun PlayerSettingsSectionCard(
    title: String,
    summary: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CinemaSurface.copy(alpha = 0.72f))
            .border(1.dp, CinemaBorder.copy(alpha = 0.65f), RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = XuperGold,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (summary.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(CinemaVoid.copy(alpha = 0.78f))
                        .border(1.dp, CinemaBorder.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.labelMedium,
                        color = XuperGold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        content()
    }
}

@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlayerSettingsSubRow(
    label: String,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = TextSecondary
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            content()
        }
    }
}

internal fun Modifier.trackModalTouchInteraction(onInteraction: () -> Unit): Modifier =
    pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.any {
                        it.changedToDownIgnoreConsumed() || (it.pressed && it.positionChanged())
                    }
                ) {
                    onInteraction()
                }
            }
        }
    }



@OptIn(UnstableApi::class)
private fun extractAudioTracks(tracks: Tracks): List<DetectedAudioTrack> {
    val result = mutableListOf<DetectedAudioTrack>()
    tracks.groups.forEachIndexed { groupIdx, group ->
        if (group.type == C.TRACK_TYPE_AUDIO) {
            for (trackIdx in 0 until group.length) {
                val support = group.getTrackSupport(trackIdx)
                if (support == C.FORMAT_UNSUPPORTED_TYPE || support == C.FORMAT_UNSUPPORTED_SUBTYPE) {
                    continue
                }
                val format = group.getTrackFormat(trackIdx)
                val lang = format.language?.takeIf { it.isNotBlank() && it != "und" }?.uppercase()
                val label = format.label?.takeIf { it.isNotBlank() }
                    ?: lang
                    ?: "Audio ${result.size + 1}"
                val mime = format.sampleMimeType.orEmpty().lowercase()
                val codec = when {
                    "eac3" in mime -> "E-AC3"
                    "ac3" in mime -> "AC3"
                    "mp4a" in mime -> "AAC"
                    "mpeg-l2" in mime -> "MP2"
                    "mpeg" in mime -> "MP3"
                    "dts" in mime -> "DTS"
                    "opus" in mime -> "Opus"
                    else -> ""
                }
                val chLabel = if (format.channelCount > 2) " ${format.channelCount}.0" else ""
                result += DetectedAudioTrack(
                    id = "${groupIdx}_${trackIdx}",
                    label = "$label$chLabel".trim(),
                    codecLabel = codec,
                    groupIndex = groupIdx,
                    trackIndex = trackIdx,
                    isSelected = group.isTrackSelected(trackIdx)
                )
            }
        }
    }
    return result
}

private fun pickPreferredAdaptiveTrack(
    tracks: List<DetectedVideoTrack>,
    preferredHeight: Int
): DetectedVideoTrack? {
    if (tracks.isEmpty() || preferredHeight <= 0) return null
    val idx = M3uAndCatalogParser.selectBestHeightIndex(tracks.map { it.heightPx }, preferredHeight)
    return tracks.getOrNull(idx)
}

private fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0) String.format("%02d:%02d:%02d", h, m, s)
    else String.format("%02d:%02d", m, s)
}

@Composable
private fun PlayerTopClockBadge() {
    var clockStr by remember { mutableStateOf(getCubaClockTime()) }
    LaunchedEffect(Unit) {
        while (true) {
            clockStr = getCubaClockTime()
            delay(10_000L)
        }
    }
    Text(
        text = clockStr,
        style = MaterialTheme.typography.titleMedium,
        color = XuperGold,
        modifier = Modifier.testTag("player_top_clock")
    )
}

private fun getCubaClockTime(): String = CubaTimeUtils.formatCubaClock12h()

private fun readableVideoCodec(mime: String?): String {
    val m = mime.orEmpty().lowercase()
    return when {
        "hevc" in m || "hvc1" in m || "hev1" in m -> "H.265"
        "avc" in m -> "H.264"
        "av01" in m || "av1" in m -> "AV1"
        "vp9" in m -> "VP9"
        "mpeg2" in m -> "MPEG-2"
        else -> ""
    }
}

@Composable
internal fun LiveChannelLogoLoader(
    channel: LiveChannel,
    modifier: Modifier = Modifier
) {
    CircularArtworkLoader(
        imageUrl = channel.logoUrl,
        contentDescription = channel.name,
        fallbackIcon = Icons.Filled.LiveTv,
        contentScale = ContentScale.Fit,
        imagePadding = 9.dp,
        testTag = "live_channel_logo_loader",
        modifier = modifier
    )
}

@Composable
internal fun VodArtworkLoader(
    item: MediaItem,
    episode: EpisodeItem? = null,
    modifier: Modifier = Modifier
) {
    val cleanTitle = M3uAndCatalogParser.cleanVodProgramTitle(item.title)
    val epThumb = episode?.thumbnailUrl?.trim().orEmpty()
    val artworkUrl = when {
        epThumb.isNotEmpty() -> epThumb
        item.posterUrl.isNotBlank() -> item.posterUrl
        else -> item.backdropUrl
    }
    CircularArtworkLoader(
        imageUrl = artworkUrl,
        contentDescription = cleanTitle,
        fallbackIcon = Icons.Filled.Movie,
        contentScale = ContentScale.Crop,
        imagePadding = 0.dp,
        testTag = "vod_artwork_loader",
        modifier = modifier
    )
}

@Composable
internal fun CircularArtworkLoader(
    imageUrl: String = "",
    contentDescription: String,
    fallbackIcon: androidx.compose.ui.graphics.vector.ImageVector,
    contentScale: ContentScale,
    imagePadding: androidx.compose.ui.unit.Dp,
    testTag: String,
    modifier: Modifier = Modifier,
    @DrawableRes drawableResId: Int? = null,
    imageScale: Float = 1f
) {
    val context = LocalContext.current
    val transition = rememberInfiniteTransition(label = "circularArtworkLoader")
    val orbitAngleState = transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1350, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orbitAngle"
    )
    val counterOrbitAngleState = transition.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "counterOrbitAngle"
    )
    val pulseState = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 950, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )

    val haloBrush = remember {
        Brush.radialGradient(
            colors = listOf(
                XuperCrimsonBright.copy(alpha = 0.55f),
                XuperCrimsonDark.copy(alpha = 0.25f),
                Color.Transparent
            )
        )
    }
    val orbitArcBrush = remember {
        Brush.sweepGradient(
            colors = listOf(
                XuperCrimsonDark,
                XuperCrimsonBright,
                XuperGold,
                XuperCrimsonBright
            )
        )
    }
    val trackBgColor = remember { CinemaBorder.copy(alpha = 0.45f) }
    val innerArcColor = remember { XuperGold.copy(alpha = 0.72f) }

    var imageFailed by remember(imageUrl) { mutableStateOf(false) }

    Box(
        modifier = modifier
            .size(104.dp)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(98.dp)
                .graphicsLayer {
                    val p = pulseState.value
                    val haloScale = 0.92f + 0.14f * p
                    scaleX = haloScale
                    scaleY = haloScale
                    alpha = 0.24f + 0.28f * p
                }
                .clip(CircleShape)
                .background(haloBrush)
        )

        Box(
            modifier = Modifier
                .size(88.dp)
                .clip(CircleShape)
                .background(CinemaScrimDeep.copy(alpha = 0.84f))
        )

        Canvas(modifier = Modifier.size(88.dp)) {
            val outerStroke = 3.2.dp.toPx()
            val innerStroke = 1.8.dp.toPx()
            val insetOuter = outerStroke / 2f + 1.dp.toPx()
            val insetInner = insetOuter + 5.5.dp.toPx()

            drawArc(
                color = trackBgColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(insetOuter, insetOuter),
                size = Size(this.size.width - insetOuter * 2, this.size.height - insetOuter * 2),
                style = Stroke(width = outerStroke)
            )

            drawArc(
                brush = orbitArcBrush,
                startAngle = orbitAngleState.value,
                sweepAngle = 125f,
                useCenter = false,
                topLeft = Offset(insetOuter, insetOuter),
                size = Size(this.size.width - insetOuter * 2, this.size.height - insetOuter * 2),
                style = Stroke(width = outerStroke, cap = StrokeCap.Round)
            )

            drawArc(
                color = innerArcColor,
                startAngle = counterOrbitAngleState.value,
                sweepAngle = 56f,
                useCenter = false,
                topLeft = Offset(insetInner, insetInner),
                size = Size(this.size.width - insetInner * 2, this.size.height - insetInner * 2),
                style = Stroke(width = innerStroke, cap = StrokeCap.Round)
            )
        }

        Box(
            modifier = Modifier
                .size(60.dp)
                .graphicsLayer {
                    val emblemScale = 0.96f + 0.05f * pulseState.value
                    scaleX = emblemScale
                    scaleY = emblemScale
                }
                .clip(CircleShape)
                .background(CinemaVoid.copy(alpha = 0.94f))
                .border(1.dp, CinemaBorder.copy(alpha = 0.65f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (drawableResId != null) {
                Image(
                    painter = painterResource(id = drawableResId),
                    contentDescription = contentDescription,
                    contentScale = contentScale,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(imagePadding)
                        .graphicsLayer {
                            scaleX = imageScale
                            scaleY = imageScale
                        }
                )
            } else if (imageUrl.isNotBlank() && !imageFailed) {
                val artReq = remember(imageUrl) {
                    ImageRequest.Builder(context)
                        .data(imageUrl)
                        .size(144, 144)
                        .crossfade(false)
                        .build()
                }
                AsyncImage(
                    model = artReq,
                    contentDescription = contentDescription,
                    contentScale = contentScale,
                    onError = { imageFailed = true },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(imagePadding)
                )
            } else {
                Icon(
                    imageVector = fallbackIcon,
                    contentDescription = contentDescription,
                    tint = XuperGold,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
    }
}

@OptIn(UnstableApi::class)
private fun isBlockedPlaybackError(error: PlaybackException): Boolean {
    if (error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
        error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
        error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED
    ) {
        return true
    }
    var cur: Throwable? = error.cause
    var depth = 0
    while (cur != null && depth < 8) {
        if (cur is HttpDataSource.InvalidResponseCodeException &&
            cur.responseCode in setOf(401, 403, 410, 429, 451)
        ) {
            return true
        }
        cur = cur.cause
        depth++
    }
    return false
}


