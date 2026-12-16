package cu.mitvplus.raat.ui.screens

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed as rowItemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import coil.compose.AsyncImage
import coil.request.ImageRequest
import cu.mitvplus.raat.BuildConfig
import cu.mitvplus.raat.R
import cu.mitvplus.raat.data.model.HomeTab
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.WatchHistoryEntry
import cu.mitvplus.raat.data.youtube.YouTubeChannelSubscription
import cu.mitvplus.raat.data.youtube.YouTubeDownloadFormat
import cu.mitvplus.raat.data.youtube.YouTubeVideoItem
import cu.mitvplus.raat.ui.components.XuperIconButton
import cu.mitvplus.raat.ui.components.XuperTvPillButton
import cu.mitvplus.raat.ui.components.requestFocusReliable
import cu.mitvplus.raat.ui.components.tvHandleBackPress
import cu.mitvplus.raat.ui.theme.CinemaBackground
import cu.mitvplus.raat.ui.theme.CinemaBorder
import cu.mitvplus.raat.ui.theme.CinemaScrimDark
import cu.mitvplus.raat.ui.theme.CinemaScrimDeep
import cu.mitvplus.raat.ui.theme.CinemaSurface
import cu.mitvplus.raat.ui.theme.CinemaSurfaceElevated
import cu.mitvplus.raat.ui.theme.CinemaVoid
import cu.mitvplus.raat.ui.theme.FocusRingWhite
import cu.mitvplus.raat.ui.theme.LocalSeasonalPalette
import cu.mitvplus.raat.ui.theme.PureBlack
import cu.mitvplus.raat.ui.theme.TextPrimary
import cu.mitvplus.raat.ui.theme.TextSecondary
import cu.mitvplus.raat.ui.theme.XuperCrimson
import cu.mitvplus.raat.ui.theme.XuperCrimsonBright
import cu.mitvplus.raat.ui.theme.XuperCrimsonDark
import cu.mitvplus.raat.ui.theme.XuperGold
import kotlinx.coroutines.launch

@Composable
fun YouTubeHomeContent(
    videos: List<YouTubeVideoItem>,
    subscriptions: List<YouTubeChannelSubscription>,
    selectedChannelKey: String?,
    watchHistory: Map<String, WatchHistoryEntry>,
    isLoading: Boolean,
    errorMessage: String?,
    youtubeDownloadFormats: List<YouTubeDownloadFormat>,
    isLoadingDownloadFormats: Boolean,
    downloadFormatsError: String?,
    isCompactScale: Boolean,
    focusBridge: HomeTvFocusBridge? = null,
    lastFocusedKey: String? = null,
    focusRestoreNonce: Int = 0,
    onRememberFocus: (String) -> Unit = {},
    onConsumeRestoreNonce: (Int) -> Unit = {},
    onSelectChannelFilter: (String) -> Unit,
    onRefreshFeed: () -> Unit,
    onToggleSubscription: (channelId: String, handle: String, name: String, avatarUrl: String) -> Unit,
    onPlayVideo: (MediaItem) -> Unit,
    onLoadDownloadFormats: (MediaItem) -> Unit,
    onStartDownload: (MediaItem, YouTubeDownloadFormat) -> Unit
) {
    val isMobile = BuildConfig.IS_MOBILE
    val isSeasonal = LocalSeasonalPalette.current.isSeasonal
    val sidePad = when {
        isMobile -> 16.dp
        isCompactScale -> 24.dp
        else -> 20.dp
    }
    val gridState = rememberLazyGridState()
    val channelRowState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val focusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    fun requesterFor(key: String): FocusRequester =
        focusRequesters.getOrPut(key) { FocusRequester() }

    var downloadTargetMedia by remember { mutableStateOf<MediaItem?>(null) }
    var unsubButtonHadFocus by remember { mutableStateOf(false) }
    var pendingFocusAfterUnsub by remember { mutableStateOf(false) }

    val isAllFilter = selectedChannelKey.isNullOrBlank() || selectedChannelKey.equals("ALL", ignoreCase = true)
    val filteredVideos = remember(videos, selectedChannelKey, isAllFilter) {
        if (isAllFilter) {
            videos
        } else {
            videos.filter { video ->
                video.channelId.equals(selectedChannelKey, ignoreCase = true) ||
                    video.channelHandle.equals(selectedChannelKey, ignoreCase = true)
            }
        }
    }

    val selectedSub = remember(subscriptions, selectedChannelKey, isAllFilter) {
        if (isAllFilter) null
        else subscriptions.firstOrNull {
            it.stableKey.equals(selectedChannelKey, ignoreCase = true) ||
                it.channelId.equals(selectedChannelKey, ignoreCase = true) ||
                it.handle.equals(selectedChannelKey, ignoreCase = true)
        }
    }

    LaunchedEffect(selectedSub?.stableKey, subscriptions.size, pendingFocusAfterUnsub) {
        if (!isMobile && (pendingFocusAfterUnsub || unsubButtonHadFocus) && selectedSub == null) {
            unsubButtonHadFocus = false
            pendingFocusAfterUnsub = false
            withFrameNanos { }
            val moved = requesterFor("yt_chip_all").requestFocusReliable(maxAttempts = 8)
            if (!moved) {
                requesterFor("yt_refresh_btn").requestFocusReliable(maxAttempts = 4)
            }
        }
    }

    LaunchedEffect(focusRestoreNonce) {
        if (!isMobile && focusRestoreNonce > 0) {
            if (lastFocusedKey?.startsWith("rail_") == true) {
                onConsumeRestoreNonce(focusRestoreNonce)
                return@LaunchedEffect
            }
            withFrameNanos { }
            val restoreKey = lastFocusedKey?.takeUnless { it.startsWith("rail_") }
            val restored = if (!restoreKey.isNullOrBlank()) {
                requesterFor(restoreKey).requestFocusReliable(maxAttempts = 6)
            } else {
                false
            }
            if (!restored && focusBridge?.requestContentFocus() != true) {
                if (!requesterFor("yt_chip_all").requestFocusReliable(maxAttempts = 4)) {
                    focusBridge?.requestTabFocus(HomeTab.YOUTUBE)
                }
            }
            onConsumeRestoreNonce(focusRestoreNonce)
        } else if (focusRestoreNonce > 0) {
            onConsumeRestoreNonce(focusRestoreNonce)
        }
    }

    DisposableEffect(focusBridge, filteredVideos, subscriptions) {
        val bridge = focusBridge
        val handler: () -> Boolean = handler@{
            val remembered = lastFocusedKey?.takeUnless { it.startsWith("rail_") }
            if (!remembered.isNullOrBlank() &&
                runCatching { requesterFor(remembered).requestFocus(); true }.getOrDefault(false)
            ) {
                return@handler true
            }
            val firstVideoKey = filteredVideos.firstOrNull()?.let { "yt_card_${it.videoId}" }
            if (firstVideoKey != null &&
                runCatching { requesterFor(firstVideoKey).requestFocus(); true }.getOrDefault(false)
            ) {
                return@handler true
            }
            runCatching { requesterFor("yt_chip_all").requestFocus(); true }.getOrDefault(false) ||
                runCatching { requesterFor("yt_refresh_btn").requestFocus(); true }.getOrDefault(false)
        }
        if (bridge != null) {
            bridge.moveFocusToContent = handler
        }
        onDispose {
            if (bridge != null && bridge.moveFocusToContent === handler) {
                bridge.moveFocusToContent = null
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(if (isSeasonal) Color.Transparent else CinemaBackground)
            .focusGroup()
            .padding(top = 12.dp)
            .testTag("youtube_home_screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header row: Title + Refresh + optional Unsubscribe for selected channel
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = sidePad),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(XuperCrimsonDark.copy(alpha = 0.85f))
                        .border(1.dp, XuperGold.copy(alpha = 0.5f), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.OndemandVideo,
                        contentDescription = null,
                        tint = XuperGold,
                        modifier = Modifier.size(19.dp)
                    )
                }
                Text(
                    text = "YouTube",
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (selectedSub != null) {
                    XuperTvPillButton(
                        text = "Suscrito",
                        icon = Icons.Filled.Check,
                        isSelected = true,
                        isGoldAccent = true,
                        onClick = {
                            if (!isMobile) {
                                pendingFocusAfterUnsub = true
                                onRememberFocus("yt_chip_all")
                                runCatching { requesterFor("yt_chip_all").requestFocus() }
                            }
                            onToggleSubscription(
                                selectedSub.channelId,
                                selectedSub.handle,
                                selectedSub.name,
                                selectedSub.avatarUrl
                            )
                        },
                        testTag = "yt_selected_channel_unsubscribe",
                        fontSize = 12.sp,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        minHeight = if (isMobile) 48.dp else 36.dp,
                        modifier = Modifier
                            .focusRequester(requesterFor("yt_unsub_selected"))
                            .onFocusChanged { state ->
                                unsubButtonHadFocus = state.isFocused
                                if (state.isFocused) onRememberFocus("yt_unsub_selected")
                            }
                            .onPreviewKeyEvent { keyEvent ->
                                if (!isMobile && keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                    when (keyEvent.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                                            focusBridge?.requestTabFocus(HomeTab.YOUTUBE)
                                            return@onPreviewKeyEvent true
                                        }
                                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                                            coroutineScope.launch {
                                                runCatching { requesterFor("yt_chip_all").requestFocus() }
                                            }
                                            return@onPreviewKeyEvent true
                                        }
                                    }
                                }
                                false
                            }
                    )
                }
                XuperIconButton(
                    icon = Icons.Filled.Refresh,
                    contentDescription = "Actualizar videos de YouTube",
                    onClick = onRefreshFeed,
                    testTag = "yt_refresh_button",
                    modifier = Modifier
                        .focusRequester(requesterFor("yt_refresh_btn"))
                        .onFocusChanged { if (it.isFocused) onRememberFocus("yt_refresh_btn") }
                        .onPreviewKeyEvent { keyEvent ->
                            if (!isMobile &&
                                selectedSub == null &&
                                keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN &&
                                keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                            ) {
                                focusBridge?.requestTabFocus(HomeTab.YOUTUBE)
                                return@onPreviewKeyEvent true
                            }
                            false
                        }
                )
            }
        }

        // Subscribed channels horizontal filter chips
        LazyRow(
            state = channelRowState,
            contentPadding = PaddingValues(horizontal = sidePad),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .focusGroup()
        ) {
            item(key = "yt_chip_all") {
                val focusKey = "yt_chip_all"
                XuperTvPillButton(
                    text = "Todos (${subscriptions.size})",
                    icon = Icons.Filled.NotificationsActive,
                    isSelected = isAllFilter,
                    isGoldAccent = true,
                    onClick = {
                        onRememberFocus(focusKey)
                        onSelectChannelFilter("ALL")
                    },
                    testTag = "yt_channel_chip_all",
                    fontSize = 12.5.sp,
                    contentPadding = PaddingValues(horizontal = 13.dp, vertical = 7.dp),
                    minHeight = if (isMobile) 48.dp else 36.dp,
                    modifier = Modifier
                        .focusRequester(requesterFor(focusKey))
                        .onFocusChanged { if (it.isFocused) onRememberFocus(focusKey) }
                        .onPreviewKeyEvent { keyEvent ->
                            if (!isMobile &&
                                keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN &&
                                keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                            ) {
                                focusBridge?.requestTabFocus(HomeTab.YOUTUBE)
                                return@onPreviewKeyEvent true
                            }
                            false
                        }
                )
            }

            rowItemsIndexed(
                items = subscriptions,
                key = { _, sub -> "yt_chip_${sub.stableKey}" }
            ) { _, sub ->
                val focusKey = "yt_chip_${sub.stableKey}"
                val isSelected = !isAllFilter && selectedChannelKey != null && (
                    selectedChannelKey.equals(sub.stableKey, ignoreCase = true) ||
                        selectedChannelKey.equals(sub.channelId, ignoreCase = true) ||
                        selectedChannelKey.equals(sub.handle, ignoreCase = true)
                    )
                YouTubeChannelChip(
                    subscription = sub,
                    isSelected = isSelected,
                    minHeight = if (isMobile) 48.dp else 36.dp,
                    onClick = {
                        onRememberFocus(focusKey)
                        onSelectChannelFilter(if (isSelected) "ALL" else sub.stableKey)
                    },
                    modifier = Modifier
                        .focusRequester(requesterFor(focusKey))
                        .onFocusChanged { if (it.isFocused) onRememberFocus(focusKey) }
                        .testTag("yt_channel_chip_${sub.stableKey}")
                )
            }
        }

        // Body: loading, error, empty, or responsive grid
        when {
            isLoading && filteredVideos.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(sidePad),
                    contentAlignment = Alignment.Center
                ) {
                    CircularArtworkLoader(
                        drawableResId = R.drawable.splash_mitvplus,
                        contentDescription = stringResource(R.string.app_name),
                        fallbackIcon = Icons.Filled.LiveTv,
                        contentScale = ContentScale.Crop,
                        imagePadding = 0.dp,
                        imageScale = 1.18f,
                        testTag = "youtube_loading_indicator"
                    )
                }
            }

            !errorMessage.isNullOrBlank() && filteredVideos.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(sidePad),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 460.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(CinemaSurface)
                            .border(1.dp, XuperCrimsonBright, RoundedCornerShape(16.dp))
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = errorMessage,
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                        XuperTvPillButton(
                            text = "Reintentar",
                            icon = Icons.Filled.Refresh,
                            isSelected = true,
                            onClick = onRefreshFeed,
                            testTag = "yt_error_retry",
                            minHeight = if (isMobile) 48.dp else 38.dp,
                            modifier = Modifier
                                .focusRequester(requesterFor("yt_retry_btn"))
                                .onPreviewKeyEvent { keyEvent ->
                                    if (!isMobile &&
                                        keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN &&
                                        keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                                    ) {
                                        focusBridge?.requestTabFocus(HomeTab.YOUTUBE)
                                        return@onPreviewKeyEvent true
                                    }
                                    false
                                }
                        )
                    }
                }
            }

            filteredVideos.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(sidePad),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = if (subscriptions.isEmpty()) {
                                "No tienes canales suscritos. Busca videos para suscribirte."
                            } else {
                                "No hay videos disponibles en este momento."
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = TextSecondary
                        )
                        XuperTvPillButton(
                            text = "Reintentar",
                            icon = Icons.Filled.Refresh,
                            isSelected = true,
                            onClick = onRefreshFeed,
                            testTag = "yt_empty_retry"
                        )
                    }
                }
            }

            else -> {
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    val minCardWidth = if (isMobile) 280.dp else 246.dp
                    val gap = if (isMobile) 14.dp else 16.dp
                    val colCount = ((maxWidth - sidePad * 2 + gap) / (minCardWidth + gap))
                        .toInt()
                        .coerceAtLeast(1)

                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Fixed(colCount),
                        contentPadding = PaddingValues(
                            start = sidePad,
                            end = sidePad,
                            top = 4.dp,
                            bottom = 28.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(gap),
                        horizontalArrangement = Arrangement.spacedBy(gap),
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("youtube_videos_grid")
                    ) {
                        itemsIndexed(
                            items = filteredVideos,
                            key = { _, video -> "yt_vid_${video.videoId}" }
                        ) { idx, video ->
                            val media = remember(video) { video.toMediaItem() }
                            val historyEntry = watchHistory[media.id]
                            val progress = if (historyEntry != null && historyEntry.durationMs > 0L) {
                                (historyEntry.positionMs.toFloat() / historyEntry.durationMs.toFloat())
                                    .coerceIn(0.03f, 1f)
                            } else {
                                null
                            }
                            val focusKey = "yt_card_${video.videoId}"
                            val isLeftCol = (idx % colCount) == 0

                            YouTubeVideoCard(
                                video = video,
                                watchProgress = progress,
                                showMobileDownload = isMobile,
                                onPlay = {
                                    onRememberFocus(focusKey)
                                    onPlayVideo(media)
                                },
                                onDownload = {
                                    downloadTargetMedia = media
                                    onLoadDownloadFormats(media)
                                },
                                modifier = Modifier
                                    .focusRequester(requesterFor(focusKey))
                                    .onFocusChanged { if (it.isFocused) onRememberFocus(focusKey) }
                                    .onPreviewKeyEvent { keyEvent ->
                                        if (!isMobile && keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                            when (keyEvent.nativeKeyEvent.keyCode) {
                                                KeyEvent.KEYCODE_DPAD_LEFT -> if (isLeftCol) {
                                                    focusBridge?.requestTabFocus(HomeTab.YOUTUBE)
                                                    return@onPreviewKeyEvent true
                                                }
                                                KeyEvent.KEYCODE_DPAD_UP -> if (idx < colCount) {
                                                    val firstChip = requesterFor("yt_chip_all")
                                                    coroutineScope.launch {
                                                        runCatching { firstChip.requestFocus() }
                                                    }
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
    }

    val activeDownloadItem = downloadTargetMedia
    if (isMobile && activeDownloadItem != null) {
        YouTubeDownloadFormatDialog(
            media = activeDownloadItem,
            formats = youtubeDownloadFormats,
            isLoading = isLoadingDownloadFormats,
            errorMessage = downloadFormatsError,
            onRetryLoad = { onLoadDownloadFormats(activeDownloadItem) },
            onSelectFormat = { fmt ->
                onStartDownload(activeDownloadItem, fmt)
                downloadTargetMedia = null
            },
            onDismiss = { downloadTargetMedia = null }
        )
    }
}

@Composable
private fun YouTubeChannelChip(
    subscription: YouTubeChannelSubscription,
    isSelected: Boolean,
    minHeight: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var isFocused by remember { mutableStateOf(false) }
    val bgColor = when {
        isSelected -> XuperCrimsonDark.copy(alpha = 0.85f)
        isFocused -> CinemaSurfaceElevated
        else -> CinemaSurface
    }
    val borderColor = when {
        isFocused -> FocusRingWhite
        isSelected -> XuperGold
        else -> CinemaBorder
    }

    Row(
        modifier = modifier
            .heightIn(min = minHeight)
            .clip(RoundedCornerShape(999.dp))
            .background(bgColor)
            .border(if (isFocused || isSelected) 1.5.dp else 1.dp, borderColor, RoundedCornerShape(999.dp))
            .onFocusChanged { isFocused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(XuperCrimson.copy(alpha = 0.75f)),
            contentAlignment = Alignment.Center
        ) {
            if (subscription.avatarUrl.isNotBlank()) {
                val req = remember(subscription.avatarUrl) {
                    ImageRequest.Builder(context)
                        .data(subscription.avatarUrl)
                        .size(64, 64)
                        .crossfade(false)
                        .build()
                }
                AsyncImage(
                    model = req,
                    contentDescription = subscription.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text(
                    text = subscription.name.take(1).uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        Text(
            text = subscription.name,
            style = MaterialTheme.typography.labelLarge,
            fontSize = 12.5.sp,
            color = if (isSelected) XuperGold else TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun YouTubeVideoCard(
    video: YouTubeVideoItem,
    watchProgress: Float?,
    showMobileDownload: Boolean,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var isFocused by remember { mutableStateOf(false) }

    Surface(
        onClick = onPlay,
        shape = RoundedCornerShape(14.dp),
        color = if (isFocused) CinemaSurfaceElevated else CinemaSurface,
        border = BorderStroke(
            width = if (isFocused) 2.5.dp else 1.dp,
            color = if (isFocused) FocusRingWhite else CinemaBorder
        ),
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { isFocused = it.isFocused }
            .testTag("yt_video_card_${video.videoId}")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 16:9 Thumbnail
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .background(CinemaVoid)
            ) {
                val thumbUrl = video.thumbnailUrl
                if (thumbUrl.isNotBlank()) {
                    val req = remember(thumbUrl) {
                        ImageRequest.Builder(context)
                            .data(thumbUrl)
                            .size(480, 270)
                            .crossfade(false)
                            .build()
                    }
                    AsyncImage(
                        model = req,
                        contentDescription = video.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.OndemandVideo,
                            contentDescription = null,
                            tint = XuperGold,
                            modifier = Modifier.size(38.dp)
                        )
                    }
                }

                // Subtle bottom gradient for badge readability
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(44.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, CinemaScrimDark)
                            )
                        )
                )

                // Duration or 16:9 LIVE badge
                if (video.isLiveStream) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(XuperCrimsonBright)
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.LiveTv,
                            contentDescription = null,
                            tint = TextPrimary,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = "EN VIVO",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            fontSize = 10.sp
                        )
                    }
                } else if (video.durationLabel.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(CinemaScrimDeep.copy(alpha = 0.88f))
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = video.durationLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary,
                            fontSize = 10.5.sp
                        )
                    }
                }

                // Watch-history progress bar
                if (watchProgress != null && !video.isLiveStream) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .height(4.dp)
                            .background(CinemaBorder.copy(alpha = 0.65f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(watchProgress)
                                .background(XuperCrimsonBright)
                        )
                    }
                }
            }

            // Title & Channel row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(XuperCrimsonDark)
                        .border(1.dp, XuperGold.copy(alpha = 0.4f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (video.channelAvatarUrl.isNotBlank()) {
                        val avatarReq = remember(video.channelAvatarUrl) {
                            ImageRequest.Builder(context)
                                .data(video.channelAvatarUrl)
                                .size(72, 72)
                                .crossfade(false)
                                .build()
                        }
                        AsyncImage(
                            model = avatarReq,
                            contentDescription = video.channelName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Text(
                            text = video.channelName.take(1).uppercase().ifBlank { "Y" },
                            style = MaterialTheme.typography.labelMedium,
                            color = XuperGold,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = video.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val meta = listOf(video.channelName, video.publishedText.ifBlank { video.viewCountText })
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (showMobileDownload && !video.isLiveStream) {
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(CinemaSurfaceElevated)
                            .border(1.dp, XuperGold.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                            .clickable(onClick = onDownload)
                            .testTag("yt_download_${video.videoId}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Download,
                            contentDescription = "Descargar video o MP3",
                            tint = XuperGold,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun YouTubeDownloadFormatDialog(
    media: MediaItem,
    formats: List<YouTubeDownloadFormat>,
    isLoading: Boolean,
    errorMessage: String?,
    onRetryLoad: () -> Unit,
    onSelectFormat: (YouTubeDownloadFormat) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        BackHandler { onDismiss() }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(PureBlack.copy(alpha = 0.80f))
                .tvHandleBackPress(enabled = !BuildConfig.IS_MOBILE) { onDismiss() }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
                .padding(18.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 500.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(CinemaSurface)
                    .border(1.5.dp, XuperGold, RoundedCornerShape(18.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .padding(18.dp)
                    .testTag("youtube_download_dialog"),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Descargar de YouTube",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = XuperGold
                        )
                        Text(
                            text = media.title,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    XuperIconButton(
                        icon = Icons.Filled.Close,
                        contentDescription = "Cerrar",
                        onClick = onDismiss,
                        testTag = "yt_download_dialog_close"
                    )
                }

                when {
                    isLoading -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 22.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(
                                color = XuperCrimsonBright,
                                modifier = Modifier.size(28.dp),
                                strokeWidth = 3.dp
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = "Analizando resoluciones y MP3…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimary
                            )
                        }
                    }

                    !errorMessage.isNullOrBlank() && formats.isEmpty() -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = errorMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = XuperCrimsonBright
                            )
                            XuperTvPillButton(
                                text = "Reintentar",
                                icon = Icons.Filled.Refresh,
                                isSelected = true,
                                onClick = onRetryLoad,
                                testTag = "yt_download_formats_retry",
                                minHeight = 48.dp
                            )
                        }
                    }

                    formats.isEmpty() -> {
                        Text(
                            text = "No se encontraron formatos descargables.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }

                    else -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 380.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            formats.forEach { fmt ->
                                val sizeLabel = if (fmt.sizeBytes > 0L) {
                                    val mb = fmt.sizeBytes / (1024.0 * 1024.0)
                                    String.format(" · %.1f MB", mb)
                                } else {
                                    ""
                                }
                                val subtitle = when {
                                    fmt.isAudioOnly -> "Solo audio · MP3 192 kbps$sizeLabel"
                                    fmt.requiresAudioMux -> "Video MP4 (audio combinado)$sizeLabel"
                                    else -> "Video MP4 directo$sizeLabel"
                                }
                                Surface(
                                    onClick = { onSelectFormat(fmt) },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (fmt.isAudioOnly) {
                                        XuperCrimsonDark.copy(alpha = 0.55f)
                                    } else {
                                        CinemaSurfaceElevated
                                    },
                                    border = BorderStroke(
                                        width = 1.dp,
                                        color = if (fmt.isAudioOnly) XuperGold else CinemaBorder
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 52.dp)
                                        .testTag("yt_format_${fmt.id}")
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (fmt.isAudioOnly) {
                                                Icons.Filled.AudioFile
                                            } else {
                                                Icons.Filled.VideoFile
                                            },
                                            contentDescription = null,
                                            tint = if (fmt.isAudioOnly) XuperGold else XuperCrimsonBright,
                                            modifier = Modifier.size(22.dp)
                                        )
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Text(
                                                text = fmt.label,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = if (fmt.isAudioOnly) XuperGold else TextPrimary
                                            )
                                            Text(
                                                text = subtitle,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = TextSecondary
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.Filled.Download,
                                            contentDescription = "Descargar ${fmt.label}",
                                            tint = XuperGold,
                                            modifier = Modifier.size(20.dp)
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
}
