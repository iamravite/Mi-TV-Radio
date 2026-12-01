package cu.mtw.raat.ui.screens

import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.SubdirectoryArrowRight
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.ImageLoader
import cu.mtw.raat.R
import cu.mtw.raat.data.model.FireTvChannel
import cu.mtw.raat.data.model.VideoQualityOption
import cu.mtw.raat.player.FireTvPlayerUiState
import cu.mtw.raat.ui.components.FireTvAboutDialog
import cu.mtw.raat.ui.components.LivePulseBadge
import cu.mtw.raat.ui.components.MiTvBrandIcon
import cu.mtw.raat.ui.components.TvChannelLogo
import cu.mtw.raat.ui.components.WebEmbedPlayer
import cu.mtw.raat.ui.components.YouTubeAssetWebPlayer
import cu.mtw.raat.ui.theme.CrimsonBorder
import cu.mtw.raat.ui.theme.CrimsonBorderBright
import cu.mtw.raat.ui.theme.CrimsonDeep
import cu.mtw.raat.ui.theme.CrimsonMuted
import cu.mtw.raat.ui.theme.CrimsonPrimary
import cu.mtw.raat.ui.theme.CrimsonSurface
import cu.mtw.raat.ui.theme.CrimsonSurfaceHigh
import cu.mtw.raat.ui.theme.FocusRingWhite
import cu.mtw.raat.ui.theme.GoldAccent
import cu.mtw.raat.ui.theme.ObsidianBgDeep
import cu.mtw.raat.ui.theme.RoseText
import cu.mtw.raat.ui.theme.RoseTextSecondary
import cu.mtw.raat.ui.viewmodel.FireTvPanel
import cu.mtw.raat.ui.viewmodel.FireTvUiState
import kotlinx.coroutines.delay

@OptIn(UnstableApi::class)
@Composable
fun FireTvPlayerScreen(
  uiState: FireTvUiState,
  playerState: FireTvPlayerUiState,
  player: Player,
  imageLoader: ImageLoader,
  showSplash: Boolean,
  isAppActive: Boolean = true,
  onSelectChannel: (FireTvChannel) -> Unit,
  onZapChannel: (Int) -> Unit,
  onTogglePanel: (FireTvPanel) -> Unit,
  onClosePanel: () -> Unit,
  onSelectQuality: (VideoQualityOption) -> Unit,
  onExpandedSubParentChange: (String?) -> Unit,
  onShowOsd: () -> Unit,
  onHideOsd: () -> Unit,
  onAboutVisibilityChange: (Boolean) -> Unit,
  onRetryPlayback: () -> Unit,
  onTogglePlayPause: () -> Unit,
) {
  val qualityButtonFocus = remember { FocusRequester() }
  val otrosButtonFocus = remember { FocusRequester() }
  val aboutButtonFocus = remember { FocusRequester() }
  val retryButtonFocus = remember { FocusRequester() }
  val mainFocusRequesters = remember(uiState.mainChannels) {
    uiState.mainChannels.associate { it.id to FocusRequester() }
  }
  val subFocusRequesters = remember(uiState.mainChannels) {
    uiState.mainChannels
      .flatMap { it.subChannels }
      .associate { it.id to FocusRequester() }
  }

  fun requestFocusForActiveBarItem() {
    val active = uiState.activeChannel
    val target = when {
      active.inOtros -> otrosButtonFocus
      active.parentId != null -> mainFocusRequesters[active.parentId] ?: mainFocusRequesters.values.firstOrNull()
      else -> mainFocusRequesters[active.id] ?: mainFocusRequesters.values.firstOrNull()
    }
    target?.let { runCatching { it.requestFocus() } }
  }

  // Handle Back key cleanly across Dialog -> Panel -> OSD -> System exit
  BackHandler(enabled = uiState.showAboutDialog || uiState.activePanel != FireTvPanel.NONE || uiState.isOsdVisible) {
    when {
      uiState.showAboutDialog -> {
        onAboutVisibilityChange(false)
        runCatching { aboutButtonFocus.requestFocus() }
      }
      uiState.activePanel == FireTvPanel.QUALITY -> {
        onClosePanel()
        runCatching { qualityButtonFocus.requestFocus() }
      }
      uiState.activePanel == FireTvPanel.OTROS -> {
        onClosePanel()
        runCatching { otrosButtonFocus.requestFocus() }
      }
      uiState.isOsdVisible -> {
        onHideOsd()
      }
    }
  }

  // Initial focus when OSD becomes visible
  LaunchedEffect(uiState.isOsdVisible, showSplash) {
    if (uiState.isOsdVisible && !showSplash && uiState.activePanel == FireTvPanel.NONE && !uiState.showAboutDialog) {
      delay(40)
      requestFocusForActiveBarItem()
    }
  }

  LaunchedEffect(playerState.errorMessage, uiState.isOsdVisible) {
    if (playerState.errorMessage != null && !uiState.isOsdVisible && !uiState.showAboutDialog) {
      delay(50)
      runCatching { retryButtonFocus.requestFocus() }
    }
  }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(Color.Black)
      .onPreviewKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false

        when (event.key) {
          Key.ChannelUp -> {
            onZapChannel(1)
            true
          }
          Key.ChannelDown -> {
            onZapChannel(-1)
            true
          }
          Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause, Key.Spacebar -> {
            onTogglePlayPause()
            true
          }
          Key.DirectionUp,
          Key.DirectionDown,
          Key.DirectionLeft,
          Key.DirectionRight,
          Key.DirectionCenter,
          Key.Enter,
          Key.NumPadEnter,
          Key.Menu -> {
            if (!uiState.isOsdVisible && !uiState.showAboutDialog) {
              onShowOsd()
              true
            } else {
              onShowOsd()
              false
            }
          }
          else -> false
        }
      },
  ) {
    // Video Surface: YouTube via WebViewAssetLoader, web embed (teveo.cu), or HLS ExoPlayer
    if (isAppActive && uiState.activeChannel.isYouTube) {
      YouTubeAssetWebPlayer(
        videoId = uiState.activeChannel.youtubeId.orEmpty(),
        channelName = uiState.activeChannel.name,
        channelLogoUrl = uiState.activeChannel.logoUrl,
        channelFallbackLogoUrl = uiState.activeChannel.fallbackLogoUrl,
        imageLoader = imageLoader,
        reloadNonce = playerState.youtubeReloadNonce,
        modifier = Modifier
          .fillMaxSize()
          .clickable(enabled = !uiState.isOsdVisible) { onShowOsd() },
      )
    } else if (isAppActive && uiState.activeChannel.isWebEmbed) {
      WebEmbedPlayer(
        embedUrl = uiState.activeChannel.embedUrl.orEmpty(),
        channelName = uiState.activeChannel.name,
        channelLogoUrl = uiState.activeChannel.logoUrl,
        channelFallbackLogoUrl = uiState.activeChannel.fallbackLogoUrl,
        imageLoader = imageLoader,
        reloadNonce = playerState.webEmbedReloadNonce,
        modifier = Modifier
          .fillMaxSize()
          .clickable(enabled = !uiState.isOsdVisible) { onShowOsd() },
      )
    } else if (isAppActive) {
      AndroidView(
        factory = { ctx ->
          PlayerView(ctx).apply {
            useController = false
            keepScreenOn = true
            isFocusable = false
            isFocusableInTouchMode = false
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
            this.player = player
          }
        },
        update = { view ->
          if (view.player !== player) {
            view.player = player
          }
        },
        modifier = Modifier
          .fillMaxSize()
          .clickable(enabled = !uiState.isOsdVisible) { onShowOsd() },
      )
    }

    // Loading state indicator
    AnimatedVisibility(
      visible = playerState.isLoading && !showSplash && playerState.errorMessage == null,
      enter = fadeIn(),
      exit = fadeOut(),
      modifier = Modifier.align(Alignment.Center),
    ) {
      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
          .clip(RoundedCornerShape(18.dp))
          .background(ObsidianBgDeep.copy(alpha = 0.80f))
          .border(1.dp, CrimsonBorder, RoundedCornerShape(18.dp))
          .padding(horizontal = 24.dp, vertical = 18.dp),
      ) {
        CircularProgressIndicator(
          color = CrimsonPrimary,
          strokeWidth = 3.5.dp,
          modifier = Modifier.size(38.dp),
        )
        Text(
          text = playerState.statusMessage.ifBlank { stringResource(R.string.connecting) },
          style = MaterialTheme.typography.titleSmall,
          color = Color.White,
        )
      }
    }

    // Stream error overlay with D-pad focusable Retry button
    if (playerState.errorMessage != null && !showSplash) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .background(ObsidianBgDeep.copy(alpha = 0.65f)),
        contentAlignment = Alignment.Center,
      ) {
        Column(
          modifier = Modifier
            .widthIn(max = 480.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(CrimsonSurface.copy(alpha = 0.96f))
            .border(1.5.dp, CrimsonBorderBright, RoundedCornerShape(22.dp))
            .padding(horizontal = 28.dp, vertical = 22.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
          MiTvBrandIcon(size = 40.dp, tint = CrimsonPrimary)
          Text(
            text = playerState.errorMessage,
            style = MaterialTheme.typography.titleSmall,
            color = RoseText,
            textAlign = TextAlign.Center,
          )
          TvFocusableRetryButton(
            focusRequester = retryButtonFocus,
            onClick = onRetryPlayback,
          )
        }
      }
    }

    // FireTV Floating D-pad OSD (Top Channel Bar + Sub-channel slot + Dropdowns + Bottom Live Banner)
    AnimatedVisibility(
      visible = uiState.isOsdVisible && !showSplash,
      enter = fadeIn(),
      exit = fadeOut(),
      modifier = Modifier.fillMaxSize(),
    ) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .background(
            Brush.verticalGradient(
              0.0f to ObsidianBgDeep.copy(alpha = 0.86f),
              0.24f to Color.Transparent,
              0.72f to Color.Transparent,
              1.0f to ObsidianBgDeep.copy(alpha = 0.90f),
            )
          )
          // Overscan-safe margins tuned for 32" Insignia F20 Fire TV
          .padding(horizontal = 24.dp, vertical = 18.dp),
      ) {
        // TOP CONTROLS & DROPDOWN OVERLAYS
        Column(
          modifier = Modifier
            .align(Alignment.TopCenter)
            .fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            // Left: Calidad button
            TvBarActionPill(
              text = stringResource(R.string.quality_label),
              badgeText = playerState.activeResolutionLabel,
              isActive = uiState.activePanel == FireTvPanel.QUALITY,
              focusRequester = qualityButtonFocus,
              onFocused = {
                onExpandedSubParentChange(null)
                onShowOsd()
              },
              onClick = { onTogglePanel(FireTvPanel.QUALITY) },
              leadingIcon = {
                Icon(
                  imageVector = Icons.Rounded.HighQuality,
                  contentDescription = null,
                  tint = Color.White,
                  modifier = Modifier.size(15.dp),
                )
              },
              testTag = "firetv_quality_button",
            )

            // Center: Main Channel Bar + Otros
            Row(
              modifier = Modifier.weight(1f),
              horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
              verticalAlignment = Alignment.Top,
            ) {
              uiState.mainChannels.forEach { channel ->
                val hasSub = channel.subChannels.isNotEmpty()
                val isParentOrSubActive =
                  uiState.activeChannel.id == channel.id ||
                    channel.subChannels.any { it.id == uiState.activeChannel.id }
                val parentFocus = mainFocusRequesters[channel.id] ?: remember { FocusRequester() }
                val subChannel = channel.subChannels.firstOrNull()
                val subFocus = subChannel?.let { subFocusRequesters[it.id] }

                Column(
                  horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                  TvChannelPill(
                    channel = channel,
                    isActive = isParentOrSubActive,
                    hasSubChannel = hasSub,
                    imageLoader = imageLoader,
                    focusRequester = parentFocus,
                    downTargetFocusRequester = subFocus,
                    onFocused = {
                      onShowOsd()
                      onExpandedSubParentChange(if (hasSub) channel.id else null)
                    },
                    onClick = { onSelectChannel(channel) },
                  )

                  if (subChannel != null && subFocus != null) {
                    val showSubSlot = uiState.expandedSubParentId == channel.id ||
                      uiState.activeChannel.id == subChannel.id
                    AnimatedVisibility(
                      visible = showSubSlot && uiState.activePanel == FireTvPanel.NONE,
                      enter = fadeIn() + slideInVertically { -it / 3 },
                      exit = fadeOut() + slideOutVertically { -it / 3 },
                    ) {
                      TvSubChannelPill(
                        channel = subChannel,
                        isActive = uiState.activeChannel.id == subChannel.id,
                        focusRequester = subFocus,
                        upTargetFocusRequester = parentFocus,
                        onFocused = {
                          onShowOsd()
                          onExpandedSubParentChange(channel.id)
                        },
                        onClick = { onSelectChannel(subChannel) },
                        modifier = Modifier.padding(top = 6.dp),
                      )
                    }
                  }
                }
              }

              // "Otros" dropdown trigger pill (kept compact so it never clips or compresses)
              TvBarActionPill(
                text = stringResource(R.string.others_channels),
                badgeText = null,
                showIndicatorDot = uiState.activeChannel.inOtros,
                isActive = uiState.activeChannel.inOtros || uiState.activePanel == FireTvPanel.OTROS,
                focusRequester = otrosButtonFocus,
                onFocused = {
                  onExpandedSubParentChange(null)
                  onShowOsd()
                },
                onClick = { onTogglePanel(FireTvPanel.OTROS) },
                leadingIcon = {
                  Icon(
                    imageVector = Icons.Rounded.Tv,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(15.dp),
                  )
                },
                trailingIcon = {
                  Icon(
                    imageVector = Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.size(15.dp),
                  )
                },
                testTag = "firetv_otros_button",
              )
            }

            // Right: Acerca de button
            TvBarActionPill(
              text = stringResource(R.string.about_button_label),
              badgeText = null,
              isActive = uiState.showAboutDialog,
              focusRequester = aboutButtonFocus,
              onFocused = {
                onExpandedSubParentChange(null)
                onShowOsd()
              },
              onClick = { onAboutVisibilityChange(true) },
              leadingIcon = {
                Icon(
                  imageVector = Icons.Outlined.Info,
                  contentDescription = stringResource(R.string.about_button_desc),
                  tint = Color.White,
                  modifier = Modifier.size(15.dp),
                )
              },
              testTag = "firetv_about_button",
            )
          }

          // Floating Quality Dropdown Panel (left-aligned below Calidad)
          if (uiState.activePanel == FireTvPanel.QUALITY) {
            Spacer(modifier = Modifier.height(10.dp))
            Box(modifier = Modifier.fillMaxWidth()) {
              TvQualityDropdownPanel(
                qualities = playerState.qualities,
                selectedQualityId = playerState.selectedQualityId,
                isOnMobileData = playerState.isOnMobileData,
                onSelectQuality = { option ->
                  onSelectQuality(option)
                  runCatching { qualityButtonFocus.requestFocus() }
                },
                onClose = {
                  onClosePanel()
                  runCatching { qualityButtonFocus.requestFocus() }
                },
                modifier = Modifier.align(Alignment.TopStart),
              )
            }
          }

          // Floating "Otros" Channels Panel (centered-right below Otros)
          if (uiState.activePanel == FireTvPanel.OTROS) {
            Spacer(modifier = Modifier.height(10.dp))
            Box(modifier = Modifier.fillMaxWidth()) {
              TvOtrosDropdownPanel(
                channels = uiState.otrosChannels,
                activeChannelId = uiState.activeChannel.id,
                imageLoader = imageLoader,
                onSelectChannel = { channel ->
                  onSelectChannel(channel)
                  runCatching { otrosButtonFocus.requestFocus() }
                },
                onClose = {
                  onClosePanel()
                  runCatching { otrosButtonFocus.requestFocus() }
                },
                modifier = Modifier
                  .align(Alignment.TopEnd)
                  .padding(end = 90.dp),
              )
            }
          }
        }

        // BOTTOM LIVE BANNER (matching index_feb8ef98.html live banner)
        TvLiveBottomBanner(
          channel = uiState.activeChannel,
          activeResolutionLabel = playerState.activeResolutionLabel,
          isOnMobileData = playerState.isOnMobileData,
          clockTime = uiState.clockTime,
          clockDate = uiState.clockDate,
          imageLoader = imageLoader,
          modifier = Modifier.align(Alignment.BottomCenter),
        )
      }
    }

    // About Dialog
    if (uiState.showAboutDialog) {
      FireTvAboutDialog(
        onDismiss = {
          onAboutVisibilityChange(false)
          runCatching { aboutButtonFocus.requestFocus() }
        },
      )
    }

    // Modern Horizontal FireTV Splash Screen featuring app icon
    AnimatedVisibility(
      visible = showSplash,
      enter = fadeIn(),
      exit = fadeOut(animationSpec = tween(durationMillis = 320)),
      modifier = Modifier.fillMaxSize(),
    ) {
      FireTvHorizontalSplash()
    }
  }
}

@Composable
private fun FireTvHorizontalSplash() {
  val transition = rememberInfiniteTransition(label = "tv_splash_glow")
  val glowPulse by transition.animateFloat(
    initialValue = 0.72f,
    targetValue = 1f,
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = 900),
      repeatMode = RepeatMode.Reverse,
    ),
    label = "tv_glow_pulse",
  )

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(
        Brush.verticalGradient(
          colors = listOf(ObsidianBgDeep, Color(0xFF160408), ObsidianBgDeep),
        )
      )
      .drawBehind {
        drawCircle(
          brush = Brush.radialGradient(
            colors = listOf(CrimsonDeep.copy(alpha = 0.24f * glowPulse), Color.Transparent),
            center = Offset(size.width * 0.36f, size.height * 0.5f),
            radius = size.height * 0.65f,
          ),
          radius = size.height * 0.65f,
          center = Offset(size.width * 0.36f, size.height * 0.5f),
        )
        drawCircle(
          brush = Brush.radialGradient(
            colors = listOf(CrimsonPrimary.copy(alpha = 0.14f), Color.Transparent),
            center = Offset(size.width * 0.72f, size.height * 0.45f),
            radius = size.height * 0.55f,
          ),
          radius = size.height * 0.55f,
          center = Offset(size.width * 0.72f, size.height * 0.45f),
        )
      },
    contentAlignment = Alignment.Center,
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(28.dp),
      modifier = Modifier.padding(horizontal = 48.dp),
    ) {
      Box(
        modifier = Modifier
          .size(116.dp)
          .clip(CircleShape)
          .background(CrimsonPrimary.copy(alpha = 0.14f))
          .border(2.dp, CrimsonPrimary.copy(alpha = 0.45f * glowPulse), CircleShape)
          .padding(10.dp),
        contentAlignment = Alignment.Center,
      ) {
        Image(
          painter = painterResource(id = R.mipmap.ic_launcher),
          contentDescription = stringResource(R.string.app_name),
          contentScale = ContentScale.Fit,
          modifier = Modifier
            .fillMaxSize()
            .clip(CircleShape),
        )
      }

      Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineMedium.copy(
              fontSize = 46.sp,
              fontWeight = FontWeight.ExtraBold,
              letterSpacing = 1.sp,
            ),
            color = Color.White,
          )
          LivePulseBadge(label = stringResource(R.string.live_badge))
        }

        Text(
          text = stringResource(R.string.live_subtitle) + " • Fire TV",
          style = MaterialTheme.typography.titleMedium,
          color = RoseTextSecondary,
        )

        Spacer(modifier = Modifier.height(4.dp))

        Box(
          modifier = Modifier
            .width(190.dp)
            .height(3.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(CrimsonSurfaceHigh),
        ) {
          Box(
            modifier = Modifier
              .fillMaxWidth(0.55f * glowPulse)
              .height(3.dp)
              .clip(RoundedCornerShape(999.dp))
              .background(
                Brush.horizontalGradient(
                  colors = listOf(CrimsonDeep, CrimsonPrimary, GoldAccent),
                )
              )
              .alpha(0.95f),
          )
        }
      }
    }
  }
}

@Composable
private fun TvChannelPill(
  channel: FireTvChannel,
  isActive: Boolean,
  hasSubChannel: Boolean,
  imageLoader: ImageLoader,
  focusRequester: FocusRequester,
  downTargetFocusRequester: FocusRequester?,
  onFocused: () -> Unit,
  onClick: () -> Unit,
) {
  var isFocused by remember { mutableStateOf(false) }
  val scale by animateFloatAsState(
    targetValue = if (isFocused) 1.07f else 1f,
    label = "channel_pill_scale",
  )

  val bgBrush = when {
    isActive -> Brush.linearGradient(colors = listOf(CrimsonPrimary, CrimsonDeep))
    isFocused -> Brush.linearGradient(colors = listOf(CrimsonSurfaceHigh, CrimsonSurface))
    else -> Brush.linearGradient(colors = listOf(Color(0xD91A0609), Color(0xCC120406)))
  }

  val borderColor = when {
    isFocused -> FocusRingWhite
    isActive -> CrimsonPrimary.copy(alpha = 0.85f)
    else -> Color.White.copy(alpha = 0.22f)
  }

  Row(
    modifier = Modifier
      .scale(scale)
      .height(38.dp)
      .clip(RoundedCornerShape(11.dp))
      .background(bgBrush)
      .border(
        width = if (isFocused) 2.5.dp else 1.dp,
        color = borderColor,
        shape = RoundedCornerShape(11.dp),
      )
      .focusRequester(focusRequester)
      .focusProperties {
        if (downTargetFocusRequester != null) {
          down = downTargetFocusRequester
        }
      }
      .onFocusChanged { state ->
        isFocused = state.isFocused
        if (state.isFocused) onFocused()
      }
      .focusable()
      .clickable(onClick = onClick)
      .padding(horizontal = 8.dp)
      .testTag("firetv_channel_${channel.id}"),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(5.dp),
  ) {
    Box(
      modifier = Modifier
        .size(22.dp)
        .clip(RoundedCornerShape(6.dp))
        .background(Color.White.copy(alpha = 0.94f))
        .padding(2.dp),
      contentAlignment = Alignment.Center,
    ) {
      TvChannelLogo(
        logoUrl = channel.logoUrl,
        fallbackLogoUrl = channel.fallbackLogoUrl,
        name = channel.name,
        imageLoader = imageLoader,
        modifier = Modifier.fillMaxSize(),
        fallbackIconSize = 14.dp,
      )
    }

    Text(
      text = channel.name,
      fontSize = 12.sp,
      fontWeight = if (isActive || isFocused) FontWeight.Bold else FontWeight.SemiBold,
      color = Color.White,
      maxLines = 1,
      softWrap = false,
      overflow = TextOverflow.Ellipsis,
    )

    if (hasSubChannel) {
      Icon(
        imageVector = Icons.Rounded.ExpandMore,
        contentDescription = null,
        tint = Color.White.copy(alpha = 0.82f),
        modifier = Modifier.size(14.dp),
      )
    }
  }
}

@Composable
private fun TvSubChannelPill(
  channel: FireTvChannel,
  isActive: Boolean,
  focusRequester: FocusRequester,
  upTargetFocusRequester: FocusRequester,
  onFocused: () -> Unit,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var isFocused by remember { mutableStateOf(false) }
  val scale by animateFloatAsState(
    targetValue = if (isFocused) 1.06f else 1f,
    label = "sub_pill_scale",
  )

  Row(
    modifier = modifier
      .scale(scale)
      .height(36.dp)
      .clip(RoundedCornerShape(10.dp))
      .background(
        when {
          isActive -> CrimsonDeep
          isFocused -> CrimsonSurfaceHigh
          else -> Color(0xEE180508)
        }
      )
      .border(
        width = if (isFocused) 2.5.dp else 1.dp,
        color = if (isFocused) FocusRingWhite else CrimsonBorderBright,
        shape = RoundedCornerShape(10.dp),
      )
      .focusRequester(focusRequester)
      .focusProperties {
        up = upTargetFocusRequester
      }
      .onFocusChanged { state ->
        isFocused = state.isFocused
        if (state.isFocused) onFocused()
      }
      .focusable()
      .clickable(onClick = onClick)
      .padding(horizontal = 10.dp)
      .testTag("firetv_subchannel_${channel.id}"),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(5.dp),
  ) {
    Icon(
      imageVector = Icons.Rounded.SubdirectoryArrowRight,
      contentDescription = null,
      tint = CrimsonGlowColor(isActive, isFocused),
      modifier = Modifier.size(14.dp),
    )
    Text(
      text = channel.name,
      fontSize = 11.sp,
      fontWeight = FontWeight.Bold,
      color = Color.White,
      maxLines = 1,
      softWrap = false,
    )
  }
}

@Composable
private fun CrimsonGlowColor(isActive: Boolean, isFocused: Boolean): Color =
  if (isActive || isFocused) Color.White else CrimsonPrimary

@Composable
private fun TvBarActionPill(
  text: String,
  badgeText: String?,
  isActive: Boolean,
  focusRequester: FocusRequester,
  onFocused: () -> Unit,
  onClick: () -> Unit,
  leadingIcon: @Composable () -> Unit,
  trailingIcon: (@Composable () -> Unit)? = null,
  showIndicatorDot: Boolean = false,
  testTag: String,
) {
  var isFocused by remember { mutableStateOf(false) }
  val scale by animateFloatAsState(
    targetValue = if (isFocused) 1.06f else 1f,
    label = "action_pill_scale",
  )

  Row(
    modifier = Modifier
      .scale(scale)
      .height(38.dp)
      .clip(RoundedCornerShape(11.dp))
      .background(
        when {
          isActive -> CrimsonDeep
          isFocused -> CrimsonSurfaceHigh
          else -> Color(0xD91A0609)
        }
      )
      .border(
        width = if (isFocused) 2.5.dp else 1.dp,
        color = when {
          isFocused -> FocusRingWhite
          isActive -> CrimsonPrimary
          else -> Color.White.copy(alpha = 0.24f)
        },
        shape = RoundedCornerShape(11.dp),
      )
      .focusRequester(focusRequester)
      .onFocusChanged { state ->
        isFocused = state.isFocused
        if (state.isFocused) onFocused()
      }
      .focusable()
      .clickable(onClick = onClick)
      .padding(horizontal = 9.dp)
      .testTag(testTag),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(5.dp),
  ) {
    leadingIcon()
    Text(
      text = text,
      fontSize = 12.sp,
      fontWeight = FontWeight.SemiBold,
      color = Color.White,
      maxLines = 1,
      softWrap = false,
    )
    if (showIndicatorDot) {
      Box(
        modifier = Modifier
          .size(6.dp)
          .clip(CircleShape)
          .background(GoldAccent),
      )
    }
    if (!badgeText.isNullOrBlank()) {
      Text(
        text = badgeText,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        color = if (isActive) Color.White else GoldAccent,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier
          .clip(RoundedCornerShape(6.dp))
          .background(Color.White.copy(alpha = 0.14f))
          .padding(horizontal = 5.dp, vertical = 1.dp),
      )
    }
    trailingIcon?.invoke()
  }
}

@Composable
private fun TvQualityDropdownPanel(
  qualities: List<VideoQualityOption>,
  selectedQualityId: String,
  isOnMobileData: Boolean,
  onSelectQuality: (VideoQualityOption) -> Unit,
  onClose: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val itemRequesters = remember(qualities) { qualities.map { FocusRequester() } }

  LaunchedEffect(qualities) {
    val idx = qualities.indexOfFirst { it.id == selectedQualityId }.coerceAtLeast(0)
    delay(35)
    itemRequesters.getOrNull(idx)?.let { runCatching { it.requestFocus() } }
  }

  Column(
    modifier = modifier
      .width(300.dp)
      .heightIn(max = 320.dp)
      .clip(RoundedCornerShape(18.dp))
      .background(Color(0xF51A0509))
      .border(1.5.dp, CrimsonBorderBright, RoundedCornerShape(18.dp))
      .onPreviewKeyEvent { event ->
        if (event.type == KeyEventType.KeyDown) {
          when (event.key) {
            Key.Back, Key.Escape -> {
              onClose()
              true
            }
            // Keep D-pad Left/Right trapped cleanly inside the vertical dropdown
            Key.DirectionLeft, Key.DirectionRight -> true
            else -> false
          }
        } else {
          false
        }
      }
      .padding(12.dp)
      .testTag("firetv_quality_panel"),
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 6.dp, vertical = 2.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Text(
        text = stringResource(R.string.quality_label),
        style = MaterialTheme.typography.titleSmall,
        color = CrimsonPrimary,
      )
      Text(
        text = if (isOnMobileData) "Red móvil" else "Wi-Fi / Red",
        style = MaterialTheme.typography.labelSmall,
        color = if (isOnMobileData) GoldAccent else RoseTextSecondary,
      )
    }

    Column(
      modifier = Modifier.verticalScroll(rememberScrollState()),
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      qualities.forEachIndexed { index, option ->
        val selected = option.id == selectedQualityId
        var focused by remember { mutableStateOf(false) }

        Row(
          modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(
              when {
                selected -> CrimsonDeep.copy(alpha = 0.85f)
                focused -> CrimsonSurfaceHigh
                else -> Color.White.copy(alpha = 0.05f)
              }
            )
            .border(
              width = if (focused) 2.5.dp else 1.dp,
              color = if (focused) FocusRingWhite else if (selected) CrimsonPrimary else Color.Transparent,
              shape = RoundedCornerShape(12.dp),
            )
            .focusRequester(itemRequesters[index])
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable { onSelectQuality(option) }
            .padding(horizontal = 12.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = option.label,
              style = MaterialTheme.typography.labelLarge,
              color = Color.White,
              fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
              maxLines = 1,
            )
            if (option.subtitle.isNotBlank()) {
              Text(
                text = option.subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = RoseTextSecondary,
                maxLines = 1,
              )
            }
          }
          if (selected) {
            Icon(
              imageVector = Icons.Rounded.Check,
              contentDescription = null,
              tint = Color.White,
              modifier = Modifier.size(18.dp),
            )
          }
        }
      }
    }
  }
}

@Composable
private fun TvOtrosDropdownPanel(
  channels: List<FireTvChannel>,
  activeChannelId: String,
  imageLoader: ImageLoader,
  onSelectChannel: (FireTvChannel) -> Unit,
  onClose: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val itemRequesters = remember(channels) { channels.map { FocusRequester() } }

  LaunchedEffect(channels) {
    val idx = channels.indexOfFirst { it.id == activeChannelId }.coerceAtLeast(0)
    delay(35)
    itemRequesters.getOrNull(idx)?.let { runCatching { it.requestFocus() } }
  }

  Column(
    modifier = modifier
      .width(290.dp)
      .heightIn(max = 360.dp)
      .clip(RoundedCornerShape(18.dp))
      .background(Color(0xF51A0509))
      .border(1.5.dp, CrimsonBorderBright, RoundedCornerShape(18.dp))
      .onPreviewKeyEvent { event ->
        if (event.type == KeyEventType.KeyDown) {
          when (event.key) {
            Key.Back, Key.Escape -> {
              onClose()
              true
            }
            Key.DirectionLeft, Key.DirectionRight -> true
            else -> false
          }
        } else {
          false
        }
      }
      .padding(12.dp)
      .testTag("firetv_otros_panel"),
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Text(
      text = stringResource(R.string.others_channels),
      style = MaterialTheme.typography.titleSmall,
      color = CrimsonPrimary,
      modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
    )

    Column(
      modifier = Modifier.verticalScroll(rememberScrollState()),
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      channels.forEachIndexed { index, channel ->
        val selected = channel.id == activeChannelId
        var focused by remember { mutableStateOf(false) }

        Row(
          modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(
              when {
                selected -> CrimsonDeep.copy(alpha = 0.85f)
                focused -> CrimsonSurfaceHigh
                else -> Color.White.copy(alpha = 0.05f)
              }
            )
            .border(
              width = if (focused) 2.5.dp else 1.dp,
              color = if (focused) FocusRingWhite else if (selected) CrimsonPrimary else Color.Transparent,
              shape = RoundedCornerShape(12.dp),
            )
            .focusRequester(itemRequesters[index])
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable { onSelectChannel(channel) }
            .padding(horizontal = 10.dp)
            .testTag("firetv_otros_${channel.id}"),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Box(
            modifier = Modifier
              .size(32.dp)
              .clip(RoundedCornerShape(8.dp))
              .background(Color.White.copy(alpha = 0.94f))
              .padding(3.dp),
            contentAlignment = Alignment.Center,
          ) {
            TvChannelLogo(
              logoUrl = channel.logoUrl,
              fallbackLogoUrl = channel.fallbackLogoUrl,
              name = channel.name,
              imageLoader = imageLoader,
              modifier = Modifier.fillMaxSize(),
              fallbackIconSize = 18.dp,
            )
          }

          Text(
            text = channel.name,
            style = MaterialTheme.typography.labelLarge,
            color = Color.White,
            fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
          )

          if (selected) {
            Icon(
              imageVector = Icons.Rounded.Check,
              contentDescription = null,
              tint = Color.White,
              modifier = Modifier.size(18.dp),
            )
          }
        }
      }
    }
  }
}

@Composable
private fun TvLiveBottomBanner(
  channel: FireTvChannel,
  activeResolutionLabel: String,
  isOnMobileData: Boolean,
  clockTime: String,
  clockDate: String,
  imageLoader: ImageLoader,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier = modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(20.dp))
      .background(
        Brush.horizontalGradient(
          colors = listOf(Color(0xEB1A0509), Color(0xE025090F), Color(0xEB150407)),
        )
      )
      .border(1.dp, CrimsonBorderBright, RoundedCornerShape(20.dp))
      .padding(horizontal = 20.dp, vertical = 14.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(16.dp),
      modifier = Modifier.weight(1f),
    ) {
      Box(
        modifier = Modifier
          .size(62.dp)
          .clip(RoundedCornerShape(14.dp))
          .background(Color.White.copy(alpha = 0.96f))
          .padding(6.dp),
        contentAlignment = Alignment.Center,
      ) {
        TvChannelLogo(
          logoUrl = channel.logoUrl,
          fallbackLogoUrl = channel.fallbackLogoUrl,
          name = channel.name,
          imageLoader = imageLoader,
          modifier = Modifier.fillMaxSize(),
          fallbackIconSize = 30.dp,
        )
      }

      Column(
        verticalArrangement = Arrangement.spacedBy(5.dp),
      ) {
        Text(
          text = channel.name,
          style = MaterialTheme.typography.headlineMedium,
          color = Color.White,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          LivePulseBadge(label = stringResource(R.string.live_badge))
          Text(
            text = stringResource(R.string.live_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = RoseTextSecondary,
          )
          Text(
            text = activeResolutionLabel,
            style = MaterialTheme.typography.labelMedium,
            color = Color.White,
            modifier = Modifier
              .clip(RoundedCornerShape(8.dp))
              .background(CrimsonDeep.copy(alpha = 0.60f))
              .padding(horizontal = 8.dp, vertical = 2.dp),
          )
          if (isOnMobileData) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp),
              modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(GoldAccent.copy(alpha = 0.16f))
                .padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.SignalCellularAlt,
                contentDescription = null,
                tint = GoldAccent,
                modifier = Modifier.size(13.dp),
              )
              Text(
                text = "Ahorro móvil",
                style = MaterialTheme.typography.labelSmall,
                color = GoldAccent,
              )
            }
          }
        }
      }
    }

    Column(
      horizontalAlignment = Alignment.End,
      verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
      Text(
        text = clockTime,
        style = MaterialTheme.typography.titleLarge,
        color = Color.White,
        fontWeight = FontWeight.Bold,
      )
      Text(
        text = clockDate,
        style = MaterialTheme.typography.bodySmall,
        color = RoseTextSecondary,
      )
      Text(
        text = stringResource(R.string.remote_hint),
        style = MaterialTheme.typography.labelSmall,
        color = RoseText.copy(alpha = 0.55f),
      )
    }
  }
}

@Composable
private fun TvFocusableRetryButton(
  focusRequester: FocusRequester,
  onClick: () -> Unit,
) {
  var focused by remember { mutableStateOf(false) }
  val scale by animateFloatAsState(
    targetValue = if (focused) 1.07f else 1f,
    label = "retry_scale",
  )

  Row(
    modifier = Modifier
      .scale(scale)
      .height(48.dp)
      .clip(RoundedCornerShape(999.dp))
      .background(Brush.linearGradient(colors = listOf(CrimsonPrimary, CrimsonMuted)))
      .border(
        width = if (focused) 2.5.dp else 1.dp,
        color = if (focused) FocusRingWhite else CrimsonBorderBright,
        shape = RoundedCornerShape(999.dp),
      )
      .focusRequester(focusRequester)
      .onFocusChanged { focused = it.isFocused }
      .focusable()
      .clickable(onClick = onClick)
      .padding(horizontal = 24.dp)
      .testTag("firetv_retry_button"),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Icon(
      imageVector = Icons.Rounded.Refresh,
      contentDescription = null,
      tint = Color.White,
      modifier = Modifier.size(20.dp),
    )
    Text(
      text = stringResource(R.string.retry),
      style = MaterialTheme.typography.labelLarge,
      color = Color.White,
      fontWeight = FontWeight.Bold,
    )
  }
}
