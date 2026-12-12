package cu.mitvplus.raat.ui.components

import android.graphics.SurfaceTexture
import android.view.TextureView
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.DefaultHlsExtractorFactory
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.ui.AspectRatioFrameLayout
import cu.mitvplus.raat.BuildConfig
import cu.mitvplus.raat.data.model.EpisodeItem
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.ResolvedStream
import cu.mitvplus.raat.data.portal.DnsXResolver
import cu.mitvplus.raat.data.portal.LiveHlsBufferInterceptor
import cu.mitvplus.raat.ui.theme.CinemaBorder
import cu.mitvplus.raat.ui.theme.CinemaScrimDark
import cu.mitvplus.raat.ui.theme.CinemaScrimDeep
import cu.mitvplus.raat.ui.theme.CinemaSurface
import cu.mitvplus.raat.ui.theme.FocusRingWhite
import cu.mitvplus.raat.ui.theme.TextPrimary
import cu.mitvplus.raat.ui.theme.XuperCrimson
import cu.mitvplus.raat.ui.theme.XuperCrimsonBright
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlin.math.abs

/**
 * Interactive VOD preview box with synchronized audio + TextureView video playback.
 * Fixes series detail race conditions, avoids re-attaching TextureView on recomposition,
 * disables video tunneling for TextureView compatibility, and guarantees backdrop reveal
 * once decoded video frames are ready.
 */
@OptIn(UnstableApi::class)
@Composable
fun VodPreviewPlayerBox(
    item: MediaItem,
    previewEpisode: EpisodeItem?,
    startPositionMs: Long,
    preferredResolutionHeight: Int,
    isLoadingDetail: Boolean,
    pausePlayback: Boolean,
    modifier: Modifier = Modifier,
    onResolvePreview: suspend (MediaItem, EpisodeItem?, Int) -> Result<ResolvedStream>,
    onPlayFullscreen: () -> Unit
) {
    if (!BuildConfig.IS_MOBILE) {
        var isFocused by remember { mutableStateOf(false) }
        Surface(
            modifier = modifier
                .testTag("detail_preview_player_box")
                .onFocusChanged { isFocused = it.isFocused }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onPlayFullscreen
                ),
            shape = RoundedCornerShape(14.dp),
            color = CinemaSurface,
            border = BorderStroke(
                width = if (isFocused) 2.5.dp else 1.dp,
                color = if (isFocused) FocusRingWhite else CinemaBorder
            )
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                ResilientMediaImage(
                    item = item,
                    preferBackdrop = true,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(CinemaScrimDark.copy(alpha = 0.42f))
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(if (isFocused) XuperCrimson else CinemaScrimDeep),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = "Reproducir en pantalla completa",
                        tint = TextPrimary,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
        }
        return
    }

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var isFocused by remember { mutableStateOf(false) }
    var resolvedStream by remember(item.id, previewEpisode?.id) { mutableStateOf<ResolvedStream?>(null) }
    var backupIndex by remember(item.id, previewEpisode?.id) { mutableIntStateOf(-1) }
    var isResolving by remember(item.id, previewEpisode?.id) { mutableStateOf(false) }
    var hasRenderedFrame by remember(item.id, previewEpisode?.id) { mutableStateOf(false) }
    var previewFailed by remember(item.id, previewEpisode?.id) { mutableStateOf(false) }
    var appliedInitialSeek by remember(item.id, previewEpisode?.id, startPositionMs) { mutableStateOf(false) }
    var boundTextureView by remember(item.id) { mutableStateOf<TextureView?>(null) }

    val latestStartPositionMs by rememberUpdatedState(startPositionMs)
    val latestPausePlayback by rememberUpdatedState(pausePlayback)

    // Wait briefly for series seasons/episodes to begin loading before attempting series preview resolution
    var initialDetailGraceElapsed by remember(item.id) {
        mutableStateOf(!item.isSeriesLike || previewEpisode != null)
    }
    LaunchedEffect(item.id, previewEpisode?.id, isLoadingDetail, item.seasons.size) {
        if (!item.isSeriesLike || previewEpisode != null || item.seasons.isNotEmpty()) {
            initialDetailGraceElapsed = true
        } else if (!isLoadingDetail) {
            delay(350L)
            if (!isLoadingDetail) {
                initialDetailGraceElapsed = true
            }
        }
    }
    val canResolvePreview = !item.isSeriesLike || previewEpisode != null || (!isLoadingDetail && initialDetailGraceElapsed)

    val previewPlayer = remember(item.id) {
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(4_000, 15_000, 1_500, 3_000)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        val renderersFactory = DefaultRenderersFactory(context).apply {
            setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            setEnableAudioTrackPlaybackParams(false)
            setEnableDecoderFallback(true)
        }
        val trackSelector = DefaultTrackSelector(context).apply {
            setParameters(
                buildUponParameters()
                    .setAllowVideoMixedMimeTypeAdaptiveness(true)
                    .setAllowAudioMixedMimeTypeAdaptiveness(true)
                    .setExceedVideoConstraintsIfNecessary(true)
                    .setExceedAudioConstraintsIfNecessary(true)
                    .setExceedRendererCapabilitiesIfNecessary(true)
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
            .setAudioAttributes(audioAttributes, true)
            .build()
            .apply {
                volume = 1f
                playWhenReady = true
                repeatMode = Player.REPEAT_MODE_ONE
                val paramsBuilder = trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .setSelectUndeterminedTextLanguage(false)
                if (preferredResolutionHeight > 0) {
                    paramsBuilder.setMaxVideoSize(Int.MAX_VALUE, preferredResolutionHeight + 40)
                }
                trackSelectionParameters = paramsBuilder.build()
            }
    }

    fun stopPreviewConnection() {
        hasRenderedFrame = false
        runCatching {
            previewPlayer.playWhenReady = false
            previewPlayer.stop()
            previewPlayer.clearMediaItems()
        }
        LiveHlsBufferInterceptor.resetSession(cancelConnections = true)
        DnsXResolver.cancelPlaybackResolutionCalls()
    }

    LaunchedEffect(item.id, previewEpisode?.id, canResolvePreview, preferredResolutionHeight) {
        if (!canResolvePreview) return@LaunchedEffect
        isResolving = true
        previewFailed = false
        hasRenderedFrame = false
        backupIndex = -1
        resolvedStream = null

        val result = onResolvePreview(item, previewEpisode, preferredResolutionHeight)
        result.fold(
            onSuccess = { stream ->
                resolvedStream = stream
                isResolving = false
            },
            onFailure = { err ->
                if (err is CancellationException) throw err
                isResolving = false
                previewFailed = true
            }
        )
    }

    LaunchedEffect(resolvedStream, backupIndex, previewPlayer, pausePlayback) {
        if (pausePlayback) return@LaunchedEffect
        val stream = resolvedStream ?: return@LaunchedEffect
        val chosenBackup = if (backupIndex >= 0) stream.backupUrls.getOrNull(backupIndex) else null
        val targetUrl = chosenBackup?.url ?: stream.url
        val targetHeaders = chosenBackup?.headers ?: stream.headers
        if (targetUrl.isBlank()) {
            previewFailed = true
            return@LaunchedEffect
        }

        hasRenderedFrame = false
        previewFailed = false
        appliedInitialSeek = false

        val defaultUa = if (BuildConfig.IS_MOBILE) "MiTVPlus-Movil/1.0" else "MiTVPlus-TV/1.0"
        val httpFactory = OkHttpDataSource.Factory(DnsXResolver.playerStreamOkHttpClient()).apply {
            val ua = targetHeaders.entries.firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
                ?: defaultUa
            setUserAgent(ua)
            if (targetHeaders.isNotEmpty()) {
                setDefaultRequestProperties(targetHeaders)
            }
        }
        val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)
        val inferredMime = when {
            targetUrl.contains(".m3u8", ignoreCase = true) -> MimeTypes.APPLICATION_M3U8
            stream.mimeType?.contains("mpegurl", ignoreCase = true) == true -> MimeTypes.APPLICATION_M3U8
            else -> null
        }
        val mediaItemBuilder = Media3Item.Builder().setUri(targetUrl)
        if (inferredMime != null) {
            mediaItemBuilder.setMimeType(inferredMime)
        }
        val builtItem = mediaItemBuilder.build()
        val tsFlags = DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS
        val mediaSource = if (inferredMime == MimeTypes.APPLICATION_M3U8) {
            HlsMediaSource.Factory(dataSourceFactory)
                .setExtractorFactory(DefaultHlsExtractorFactory(tsFlags, true))
                .createMediaSource(builtItem)
        } else {
            val extractors = DefaultExtractorsFactory().setTsExtractorFlags(tsFlags)
            DefaultMediaSourceFactory(dataSourceFactory, extractors).createMediaSource(builtItem)
        }

        boundTextureView?.takeIf { it.isAvailable }?.let { tv ->
            previewPlayer.setVideoTextureView(tv)
        }

        val seekMs = latestStartPositionMs.takeIf { it >= 3_000L } ?: 0L
        if (seekMs > 0L) {
            previewPlayer.setMediaSource(mediaSource, seekMs)
        } else {
            previewPlayer.setMediaSource(mediaSource)
        }
        previewPlayer.volume = 1f
        previewPlayer.prepare()
        previewPlayer.playWhenReady = true
    }

    // Fallback check: never leave the static backdrop blocking active video playback
    LaunchedEffect(resolvedStream, hasRenderedFrame, previewFailed, previewPlayer) {
        if (resolvedStream == null || hasRenderedFrame || previewFailed) return@LaunchedEffect
        repeat(24) {
            delay(250L)
            if (hasRenderedFrame || previewFailed) return@LaunchedEffect
            val readyWithVideo = previewPlayer.playbackState == Player.STATE_READY &&
                (previewPlayer.videoSize.width > 0 ||
                    previewPlayer.videoFormat != null ||
                    previewPlayer.currentTracks.groups.any { it.type == C.TRACK_TYPE_VIDEO && it.isSelected })
            if (readyWithVideo) {
                hasRenderedFrame = true
                return@LaunchedEffect
            }
        }
    }

    // Apply resume timestamp if detail history updates slightly after initial media preparation
    LaunchedEffect(startPositionMs, resolvedStream, previewPlayer) {
        val target = startPositionMs
        if (target >= 3_000L && resolvedStream != null && !appliedInitialSeek) {
            if (previewPlayer.playbackState == Player.STATE_READY) {
                if (abs(previewPlayer.currentPosition - target) > 6_000L) {
                    previewPlayer.seekTo(target)
                }
                appliedInitialSeek = true
            }
        }
    }

    LaunchedEffect(pausePlayback, previewPlayer) {
        if (pausePlayback) {
            stopPreviewConnection()
        }
    }

    DisposableEffect(previewPlayer, lifecycleOwner) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                hasRenderedFrame = true
                previewFailed = false
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    hasRenderedFrame = true
                    previewFailed = false
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                val hasSelectedVideo = tracks.groups.any { it.type == C.TRACK_TYPE_VIDEO && it.isSelected }
                if (hasSelectedVideo && previewPlayer.playbackState == Player.STATE_READY) {
                    hasRenderedFrame = true
                    previewFailed = false
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying &&
                    (previewPlayer.videoSize.width > 0 || previewPlayer.videoFormat != null)
                ) {
                    hasRenderedFrame = true
                    previewFailed = false
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    val target = latestStartPositionMs
                    if (target >= 3_000L && !appliedInitialSeek) {
                        if (abs(previewPlayer.currentPosition - target) > 6_000L) {
                            previewPlayer.seekTo(target)
                        }
                        appliedInitialSeek = true
                    }
                    if (previewPlayer.videoSize.width > 0 || previewPlayer.videoFormat != null) {
                        hasRenderedFrame = true
                        previewFailed = false
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val backups = resolvedStream?.backupUrls.orEmpty()
                if (backupIndex + 1 < backups.size) {
                    backupIndex += 1
                } else {
                    previewFailed = true
                    hasRenderedFrame = false
                }
            }
        }
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> stopPreviewConnection()
                Lifecycle.Event.ON_RESUME -> {
                    boundTextureView?.takeIf { it.isAvailable }?.let { tv ->
                        previewPlayer.setVideoTextureView(tv)
                    }
                    if (!latestPausePlayback && resolvedStream != null && !previewFailed) {
                        previewPlayer.prepare()
                        previewPlayer.playWhenReady = true
                    }
                }
                else -> Unit
            }
        }
        previewPlayer.addListener(listener)
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
            previewPlayer.removeListener(listener)
            stopPreviewConnection()
            previewPlayer.setVideoTextureView(null)
            previewPlayer.release()
        }
    }

    Surface(
        modifier = modifier
            .testTag("detail_preview_player_box")
            .onFocusChanged { isFocused = it.isFocused }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {
                    stopPreviewConnection()
                    onPlayFullscreen()
                }
            ),
        shape = RoundedCornerShape(14.dp),
        color = CinemaSurface,
        border = BorderStroke(
            width = if (isFocused) 2.5.dp else 1.dp,
            color = if (isFocused) FocusRingWhite else CinemaBorder
        )
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            AndroidView(
                factory = { ctx ->
                    val frame = AspectRatioFrameLayout(ctx).apply {
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        setAspectRatio(16f / 9f)
                        isClickable = false
                        isFocusable = false
                        isFocusableInTouchMode = false
                        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    }
                    val textureView = TextureView(ctx).apply {
                        isClickable = false
                        isFocusable = false
                        isFocusableInTouchMode = false
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                                boundTextureView = this@apply
                                previewPlayer.setVideoTextureView(this@apply)
                            }

                            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) = Unit

                            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                if (boundTextureView === this@apply) {
                                    boundTextureView = null
                                }
                                previewPlayer.clearVideoTextureView(this@apply)
                                return true
                            }

                            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {
                                if (!hasRenderedFrame &&
                                    previewPlayer.playbackState == Player.STATE_READY &&
                                    (previewPlayer.videoSize.width > 0 || previewPlayer.videoFormat != null)
                                ) {
                                    hasRenderedFrame = true
                                    previewFailed = false
                                }
                            }
                        }
                    }
                    frame.addView(textureView)
                    frame.tag = textureView
                    boundTextureView = textureView
                    previewPlayer.setVideoTextureView(textureView)
                    frame
                },
                update = { frame ->
                    val textureView = frame.tag as? TextureView
                    val vs = previewPlayer.videoSize
                    if (vs.width > 0 && vs.height > 0) {
                        frame.setAspectRatio((vs.width.toFloat() * vs.pixelWidthHeightRatio) / vs.height.toFloat())
                    }
                    if (textureView != null && textureView.isAvailable && boundTextureView !== textureView) {
                        boundTextureView = textureView
                        previewPlayer.setVideoTextureView(textureView)
                    }
                },
                modifier = Modifier.fillMaxSize()
            )

            // Keep backdrop visible until the preview video renders its first frame
            if (!hasRenderedFrame) {
                ResilientMediaImage(
                    item = item,
                    preferBackdrop = true,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Subtle bottom gradient so prompt chip stays readable
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.Transparent,
                                CinemaScrimDeep.copy(alpha = 0.88f)
                            )
                        )
                    )
            )

            // Center Play button indicator when focused or when preview stream isn't active
            if (isFocused || previewFailed) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(if (isFocused) XuperCrimson else CinemaScrimDark.copy(alpha = 0.78f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = "Reproducir en pantalla completa",
                        tint = TextPrimary,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }

            if (isLoadingDetail || (isResolving && !hasRenderedFrame)) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(12.dp)
                ) {
                    CircularProgressIndicator(
                        color = XuperCrimsonBright,
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.5.dp
                    )
                }
            }
        }
    }
}
