package cu.mtw.raat.ui.screens

import android.app.Activity
import android.content.pm.ActivityInfo
import android.view.LayoutInflater
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import cu.mtw.raat.R
import cu.mtw.raat.data.model.TvChannel
import cu.mtw.raat.data.model.VideoQualityOption
import cu.mtw.raat.player.PlayerUiState
import cu.mtw.raat.ui.components.LivePulseBadge
import cu.mtw.raat.ui.components.MiTvBrandIcon
import cu.mtw.raat.ui.components.WebEmbedPlayer
import cu.mtw.raat.ui.theme.CrimsonBorder
import cu.mtw.raat.ui.theme.CrimsonBorderBright
import cu.mtw.raat.ui.theme.CrimsonDeep
import cu.mtw.raat.ui.theme.CrimsonPrimary
import cu.mtw.raat.ui.theme.CrimsonSurface
import cu.mtw.raat.ui.theme.CrimsonSurfaceHigh
import cu.mtw.raat.ui.theme.CrimsonSurfaceLow
import cu.mtw.raat.ui.theme.GoldAccent
import cu.mtw.raat.ui.theme.ObsidianBgDeep
import cu.mtw.raat.ui.theme.RoseText
import cu.mtw.raat.ui.theme.RoseTextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/**
 * Single persistent video stage kept mounted while switching seamlessly between
 * Expanded theater, Fullscreen, docked Mini-Player, and system Picture-in-Picture.
 */
@OptIn(UnstableApi::class)
@Composable
fun MiTvVideoStage(
  channel: TvChannel,
  player: Player,
  playerState: PlayerUiState,
  targetBounds: Rect?,
  rootSize: IntSize,
  fillFullScreen: Boolean,
  roundedCorners: Boolean,
) {
  val density = LocalDensity.current
  val boundsModifier = if (fillFullScreen || targetBounds == null || targetBounds.width <= 1f || targetBounds.height <= 1f) {
    if (fillFullScreen) {
      Modifier.fillMaxSize()
    } else if (rootSize.width > 0 && rootSize.height > 0) {
      Modifier.size(0.dp)
    } else {
      Modifier.fillMaxSize()
    }
  } else {
    with(density) {
      Modifier
        .offset { IntOffset(targetBounds.left.roundToInt(), targetBounds.top.roundToInt()) }
        .size(targetBounds.width.toDp(), targetBounds.height.toDp())
    }
  }

  val shape = if (roundedCorners) {
    RoundedCornerShape(if (targetBounds != null && targetBounds.width < 500f) 10.dp else 14.dp)
  } else {
    RoundedCornerShape(0.dp)
  }

  Box(
    modifier = boundsModifier
      .clip(shape)
      .background(Color.Black),
  ) {
    Box(
      modifier = Modifier
        .fillMaxSize()
        .background(
          Brush.verticalGradient(colors = listOf(CrimsonSurfaceHigh, Color.Black)),
        ),
      contentAlignment = Alignment.Center,
    ) {
      MiTvBrandIcon(size = 44.dp, tint = CrimsonDeep.copy(alpha = 0.45f))
    }

    if (channel.isWebEmbed) {
      WebEmbedPlayer(
        embedUrl = channel.url,
        reloadNonce = playerState.embedReloadNonce,
        shouldPlay = playerState.isPlaying,
        modifier = Modifier.fillMaxSize(),
      )
    } else {
      AndroidView(
        factory = { ctx ->
          val inflated = LayoutInflater.from(ctx)
            .inflate(R.layout.mitv_texture_player_view, null, false) as PlayerView
          inflated.apply {
            this.player = player
            keepScreenOn = true
          }
        },
        update = { view ->
          if (view.player !== player) {
            view.player = player
          }
        },
        modifier = Modifier.fillMaxSize(),
      )
    }
  }
}

/**
 * Cinema-first theater backdrop:
 * - Minimal header ABOVE the video (no overlap on the image)
 * - Unobstructed 16:9 video frame in the center
 * - Clean info & transport controls BELOW the video
 */
@Composable
fun ExpandedPlayerBackdropAndInfo(
  channel: TvChannel,
  playerState: PlayerUiState,
  isFullscreen: Boolean,
  isPipSupported: Boolean,
  isFavorite: Boolean,
  onMinimize: () -> Unit,
  onClose: () -> Unit,
  onToggleFavorite: () -> Unit,
  onPreviousChannel: () -> Unit,
  onTogglePlayPause: () -> Unit,
  onNextChannel: () -> Unit,
  onEnterPip: () -> Unit,
  onToggleFullscreen: () -> Unit,
  onRetry: () -> Unit,
  onSelectQuality: (VideoQualityOption) -> Unit,
  onSwitchChannel: (TvChannel) -> Unit,
  onVideoSlotPositioned: (Rect) -> Unit,
) {
  var currentClock by remember { mutableStateOf(formatTimeDate()) }
  var showQualitySheet by remember { mutableStateOf(false) }

  LaunchedEffect(Unit) {
    while (true) {
      currentClock = formatTimeDate()
      delay(15_000L)
    }
  }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(ObsidianBgDeep)
      .clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        onClick = {},
      ),
    contentAlignment = Alignment.Center,
  ) {
    Column(
      modifier = if (isFullscreen) {
        Modifier.fillMaxSize()
      } else {
        Modifier
          .fillMaxSize()
          .widthIn(max = 760.dp)
          .statusBarsPadding()
          .navigationBarsPadding()
          .padding(horizontal = 10.dp, vertical = 8.dp)
      },
      verticalArrangement = if (isFullscreen) Arrangement.Center else Arrangement.spacedBy(8.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      if (!isFullscreen) {
        // Minimal top header cleanly ABOVE the video frame
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          IconButton(
            onClick = onMinimize,
            modifier = Modifier
              .size(40.dp)
              .clip(CircleShape)
              .background(CrimsonSurface.copy(alpha = 0.75f))
              .testTag("player_minimize_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.KeyboardArrowDown,
              contentDescription = stringResource(R.string.minimize_player),
              tint = RoseText,
              modifier = Modifier.size(22.dp),
            )
          }

          Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Text(
              text = channel.name,
              style = MaterialTheme.typography.titleMedium,
              color = RoseText,
              fontWeight = FontWeight.Bold,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.weight(1f, fill = false),
            )
            LivePulseBadge(compact = true)
          }

          IconButton(
            onClick = onClose,
            modifier = Modifier
              .size(40.dp)
              .clip(CircleShape)
              .background(CrimsonSurface.copy(alpha = 0.75f))
              .testTag("player_close_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Close,
              contentDescription = stringResource(R.string.close),
              tint = RoseText,
              modifier = Modifier.size(20.dp),
            )
          }
        }
      }

      // 16:9 unobstructed video anchor
      val videoBoxModifier = if (isFullscreen) {
        Modifier.fillMaxSize()
      } else {
        Modifier
          .fillMaxWidth()
          .aspectRatio(16f / 9f)
          .clip(RoundedCornerShape(14.dp))
          .border(1.dp, CrimsonBorder, RoundedCornerShape(14.dp))
      }

      Box(
        modifier = videoBoxModifier.onGloballyPositioned { coords ->
          onVideoSlotPositioned(coords.boundsInRoot())
        },
      )

      if (!isFullscreen) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .weight(1f)
            .verticalScroll(rememberScrollState())
            .padding(top = 4.dp, bottom = 6.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          // Clean channel info & quick utility card
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(16.dp))
              .background(
                Brush.verticalGradient(colors = listOf(CrimsonSurface, CrimsonSurfaceLow)),
              )
              .border(1.dp, CrimsonBorder, RoundedCornerShape(16.dp))
              .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Column(modifier = Modifier.weight(1f)) {
              val playerMeta = listOf(channel.country, channel.category)
                .filter { it.isNotBlank() }
                .joinToString(" • ")
                .ifBlank { "En vivo" }
              Text(
                text = playerMeta,
                style = MaterialTheme.typography.labelLarge,
                color = RoseText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Spacer(modifier = Modifier.height(2.dp))
              Text(
                text = "${currentClock.first} • ${currentClock.second}",
                style = MaterialTheme.typography.labelSmall,
                color = RoseTextSecondary,
              )
            }

            if (channel.isWebEmbed) {
              IconButton(
                onClick = onRetry,
                modifier = Modifier
                  .size(38.dp)
                  .clip(CircleShape)
                  .background(Color.White.copy(alpha = 0.08f))
                  .testTag("player_embed_retry_button"),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Refresh,
                  contentDescription = stringResource(R.string.retry),
                  tint = RoseText,
                  modifier = Modifier.size(19.dp),
                )
              }
            } else {
              Row(
                modifier = Modifier
                  .clip(RoundedCornerShape(999.dp))
                  .background(Color.White.copy(alpha = 0.08f))
                  .border(1.dp, CrimsonBorderBright, RoundedCornerShape(999.dp))
                  .clickable { showQualitySheet = true }
                  .padding(horizontal = 10.dp, vertical = 6.dp)
                  .testTag("player_quality_button"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.HighQuality,
                  contentDescription = stringResource(R.string.quality_label),
                  tint = GoldAccent,
                  modifier = Modifier.size(16.dp),
                )
                Text(
                  text = playerState.activeResolutionLabel,
                  color = RoseText,
                  fontSize = 12.sp,
                  fontWeight = FontWeight.SemiBold,
                )
              }
            }

            IconButton(
              onClick = onToggleFavorite,
              modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.08f))
                .testTag("player_favorite_button"),
            ) {
              Icon(
                imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                contentDescription = stringResource(R.string.toggle_favorite_desc),
                tint = if (isFavorite) CrimsonPrimary else RoseTextSecondary,
                modifier = Modifier.size(20.dp),
              )
            }
          }

          // Spacious cinema transport bar BELOW the video
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(18.dp))
              .background(CrimsonSurfaceLow)
              .border(1.dp, CrimsonBorder, RoundedCornerShape(18.dp))
              .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly,
          ) {
            IconButton(
              onClick = onPreviousChannel,
              modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(CrimsonSurface)
                .testTag("player_previous_button"),
            ) {
              Icon(
                imageVector = Icons.Rounded.SkipPrevious,
                contentDescription = stringResource(R.string.previous_channel),
                tint = RoseText,
                modifier = Modifier.size(24.dp),
              )
            }

            IconButton(
              onClick = onTogglePlayPause,
              modifier = Modifier
                .size(54.dp)
                .clip(CircleShape)
                .background(CrimsonDeep)
                .testTag("player_play_pause_button"),
            ) {
              Icon(
                imageVector = if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = stringResource(R.string.play_pause),
                tint = Color.White,
                modifier = Modifier.size(28.dp),
              )
            }

            IconButton(
              onClick = onNextChannel,
              modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(CrimsonSurface)
                .testTag("player_next_button"),
            ) {
              Icon(
                imageVector = Icons.Rounded.SkipNext,
                contentDescription = stringResource(R.string.next_channel),
                tint = RoseText,
                modifier = Modifier.size(24.dp),
              )
            }

            if (isPipSupported) {
              IconButton(
                onClick = onEnterPip,
                modifier = Modifier
                  .size(48.dp)
                  .clip(CircleShape)
                  .background(CrimsonSurface)
                  .testTag("player_pip_button"),
              ) {
                Icon(
                  imageVector = Icons.Rounded.PictureInPictureAlt,
                  contentDescription = stringResource(R.string.pip_mode),
                  tint = RoseText,
                  modifier = Modifier.size(22.dp),
                )
              }
            }

            IconButton(
              onClick = onToggleFullscreen,
              modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(CrimsonSurface)
                .testTag("player_fullscreen_button"),
            ) {
              Icon(
                imageVector = Icons.Rounded.Fullscreen,
                contentDescription = stringResource(R.string.fullscreen),
                tint = RoseText,
                modifier = Modifier.size(24.dp),
              )
            }
          }

          if (channel.subChannels.isNotEmpty()) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              channel.subChannels.forEach { sub ->
                Box(
                  modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(CrimsonSurfaceHigh)
                    .border(1.dp, CrimsonBorderBright, RoundedCornerShape(999.dp))
                    .clickable { onSwitchChannel(sub) }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                  Text(
                    text = "Cambiar a ${sub.name}",
                    style = MaterialTheme.typography.labelMedium,
                    color = RoseText,
                  )
                }
              }
            }
          }
        }
      }
    }
  }

  if (showQualitySheet) {
    QualityPickerDialog(
      qualities = playerState.qualities,
      selectedQualityId = playerState.selectedQualityId,
      onSelect = { opt ->
        onSelectQuality(opt)
        showQualitySheet = false
      },
      onDismiss = { showQualitySheet = false },
    )
  }
}

/**
 * Lightweight video-surface HUD:
 * - Portrait: keeps 100% of video clear except loading/error or a quick tap-to-pause circle on ExoPlayer.
 * - Fullscreen: minimal auto-hiding HUD (ExoPlayer) or a single discrete Exit Fullscreen pill (WebEmbed).
 */
@Composable
fun ExpandedPlayerControlsOverlay(
  channel: TvChannel,
  playerState: PlayerUiState,
  targetBounds: Rect?,
  isFullscreen: Boolean,
  isPipSupported: Boolean,
  onMinimize: () -> Unit,
  onEnterPip: () -> Unit,
  onPreviousChannel: () -> Unit,
  onNextChannel: () -> Unit,
  onTogglePlayPause: () -> Unit,
  onSelectQuality: (VideoQualityOption) -> Unit,
  onToggleFullscreen: () -> Unit,
  onRetry: () -> Unit,
) {
  val context = LocalContext.current
  val activity = context as? Activity
  val density = LocalDensity.current

  var controlsVisible by remember(isFullscreen) { mutableStateOf(false) }
  var showQualitySheet by remember { mutableStateOf(false) }
  var interactionTick by remember { mutableLongStateOf(0L) }

  BackHandler {
    when {
      showQualitySheet -> showQualitySheet = false
      isFullscreen -> onToggleFullscreen()
      else -> onMinimize()
    }
  }

  DisposableEffect(isFullscreen) {
    val window = activity?.window
    if (activity != null && window != null) {
      val controller = WindowCompat.getInsetsController(window, window.decorView)
      if (isFullscreen) {
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        controller.systemBarsBehavior =
          WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
      } else {
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        controller.show(WindowInsetsCompat.Type.systemBars())
      }
    }
    onDispose {
      if (activity != null && window != null && !isFullscreen) {
        WindowCompat.getInsetsController(window, window.decorView)
          .show(WindowInsetsCompat.Type.systemBars())
      }
    }
  }

  DisposableEffect(Unit) {
    onDispose {
      activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
      activity?.window?.let { win ->
        WindowCompat.getInsetsController(win, win.decorView)
          .show(WindowInsetsCompat.Type.systemBars())
      }
    }
  }

  LaunchedEffect(controlsVisible, playerState.isPlaying, playerState.isLoading, showQualitySheet, interactionTick) {
    if (controlsVisible && playerState.isPlaying && !playerState.isLoading && !showQualitySheet) {
      delay(2_600L)
      controlsVisible = false
    }
  }

  val overlayModifier = if (isFullscreen || targetBounds == null || targetBounds.width <= 1f || targetBounds.height <= 1f) {
    if (isFullscreen) Modifier.fillMaxSize() else Modifier.size(0.dp)
  } else {
    with(density) {
      Modifier
        .offset { IntOffset(targetBounds.left.roundToInt(), targetBounds.top.roundToInt()) }
        .size(targetBounds.width.toDp(), targetBounds.height.toDp())
        .clip(RoundedCornerShape(14.dp))
    }
  }

  // On WebEmbed in portrait, do not cover or intercept clicks on Video.js
  val tapModifier = if (channel.isWebEmbed) {
    Modifier
  } else {
    Modifier.clickable(
      interactionSource = remember { MutableInteractionSource() },
      indication = null,
    ) {
      controlsVisible = !controlsVisible
      interactionTick++
    }
  }

  Box(modifier = overlayModifier.then(tapModifier)) {
    // Loading Overlay (ExoPlayer streams)
    AnimatedVisibility(
      visible = !channel.isWebEmbed && playerState.isLoading && playerState.errorMessage == null,
      enter = fadeIn(),
      exit = fadeOut(),
      modifier = Modifier.fillMaxSize(),
    ) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .background(ObsidianBgDeep.copy(alpha = 0.72f)),
        contentAlignment = Alignment.Center,
      ) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          CircularProgressIndicator(
            modifier = Modifier.size(38.dp),
            color = CrimsonPrimary,
            strokeWidth = 3.dp,
          )
          Text(
            text = playerState.statusMessage.ifBlank { stringResource(R.string.connecting) },
            style = MaterialTheme.typography.bodySmall,
            color = RoseText,
          )
        }
      }
    }

    // Error Overlay (ExoPlayer streams)
    if (!channel.isWebEmbed && playerState.errorMessage != null) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .background(ObsidianBgDeep.copy(alpha = 0.88f))
          .padding(20.dp),
        contentAlignment = Alignment.Center,
      ) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Text(
            text = playerState.errorMessage,
            style = MaterialTheme.typography.bodyMedium,
            color = CrimsonPrimary,
            textAlign = TextAlign.Center,
          )
          Button(
            onClick = onRetry,
            colors = ButtonDefaults.buttonColors(containerColor = CrimsonDeep),
            shape = RoundedCornerShape(999.dp),
            modifier = Modifier.testTag("player_retry_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Refresh,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(text = stringResource(R.string.retry))
          }
        }
      }
    }

    // Minimal WebEmbed fullscreen exit pill (top-right corner only, 98% unobstructed video)
    if (channel.isWebEmbed && isFullscreen) {
      IconButton(
        onClick = onToggleFullscreen,
        modifier = Modifier
          .align(Alignment.TopEnd)
          .statusBarsPadding()
          .padding(12.dp)
          .size(40.dp)
          .clip(CircleShape)
          .background(Color.Black.copy(alpha = 0.55f))
          .border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape)
          .testTag("player_fullscreen_exit_button"),
      ) {
        Icon(
          imageVector = Icons.Rounded.FullscreenExit,
          contentDescription = stringResource(R.string.fullscreen_exit),
          tint = Color.White,
          modifier = Modifier.size(20.dp),
        )
      }
    }

    // ExoPlayer tap-to-reveal minimal HUD
    if (!channel.isWebEmbed) {
      val showCenterPlayPause =
        (!playerState.isPlaying && !playerState.isLoading && playerState.errorMessage == null) || controlsVisible

      AnimatedVisibility(
        visible = showCenterPlayPause && playerState.errorMessage == null && !playerState.isLoading,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier.align(Alignment.Center),
      ) {
        Box(
          modifier = Modifier
            .size(58.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.62f))
            .border(1.5.dp, Color.White.copy(alpha = 0.35f), CircleShape)
            .clickable {
              onTogglePlayPause()
              interactionTick++
            }
            .testTag("player_overlay_play_pause_button"),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            imageVector = if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            contentDescription = stringResource(R.string.play_pause),
            tint = Color.White,
            modifier = Modifier.size(30.dp),
          )
        }
      }

      if (isFullscreen) {
        AnimatedVisibility(
          visible = controlsVisible || playerState.errorMessage != null,
          enter = fadeIn(),
          exit = fadeOut(),
          modifier = Modifier.fillMaxSize(),
        ) {
          Box(modifier = Modifier.fillMaxSize()) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(
                  Brush.verticalGradient(
                    colors = listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent),
                  ),
                )
                .padding(horizontal = 16.dp, vertical = 12.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Text(
                  text = channel.name,
                  style = MaterialTheme.typography.titleMedium,
                  color = Color.White,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                LivePulseBadge(compact = true)
              }

              IconButton(
                onClick = onToggleFullscreen,
                modifier = Modifier
                  .size(40.dp)
                  .clip(CircleShape)
                  .background(Color.White.copy(alpha = 0.16f))
                  .testTag("player_fullscreen_exit_button"),
              ) {
                Icon(
                  imageVector = Icons.Rounded.FullscreenExit,
                  contentDescription = stringResource(R.string.fullscreen_exit),
                  tint = Color.White,
                  modifier = Modifier.size(22.dp),
                )
              }
            }

            Row(
              modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(
                  Brush.verticalGradient(
                    colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f)),
                  ),
                )
                .padding(horizontal = 16.dp, vertical = 12.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                IconButton(
                  onClick = {
                    onPreviousChannel()
                    interactionTick++
                  },
                  modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.16f)),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.SkipPrevious,
                    contentDescription = stringResource(R.string.previous_channel),
                    tint = Color.White,
                  )
                }
                IconButton(
                  onClick = {
                    onNextChannel()
                    interactionTick++
                  },
                  modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.16f)),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = stringResource(R.string.next_channel),
                    tint = Color.White,
                  )
                }
              }

              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                Row(
                  modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.White.copy(alpha = 0.16f))
                    .clickable {
                      showQualitySheet = true
                      interactionTick++
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.HighQuality,
                    contentDescription = stringResource(R.string.quality_label),
                    tint = GoldAccent,
                    modifier = Modifier.size(16.dp),
                  )
                  Text(
                    text = playerState.activeResolutionLabel,
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                  )
                }

                if (isPipSupported) {
                  IconButton(
                    onClick = {
                      onEnterPip()
                      interactionTick++
                    },
                    modifier = Modifier
                      .size(40.dp)
                      .clip(CircleShape)
                      .background(Color.White.copy(alpha = 0.16f)),
                  ) {
                    Icon(
                      imageVector = Icons.Rounded.PictureInPictureAlt,
                      contentDescription = stringResource(R.string.pip_mode),
                      tint = Color.White,
                      modifier = Modifier.size(20.dp),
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

  if (showQualitySheet) {
    QualityPickerDialog(
      qualities = playerState.qualities,
      selectedQualityId = playerState.selectedQualityId,
      onSelect = { opt ->
        onSelectQuality(opt)
        showQualitySheet = false
        interactionTick++
      },
      onDismiss = { showQualitySheet = false },
    )
  }
}

@Composable
private fun QualityPickerDialog(
  qualities: List<VideoQualityOption>,
  selectedQualityId: String,
  onSelect: (VideoQualityOption) -> Unit,
  onDismiss: () -> Unit,
) {
  Dialog(onDismissRequest = onDismiss) {
    Surface(
      shape = RoundedCornerShape(20.dp),
      color = CrimsonSurface,
      modifier = Modifier
        .fillMaxWidth()
        .border(1.dp, CrimsonBorderBright, RoundedCornerShape(20.dp)),
    ) {
      Column(
        modifier = Modifier
          .background(
            Brush.verticalGradient(colors = listOf(CrimsonSurfaceHigh, CrimsonSurfaceLow)),
          )
          .padding(18.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(
            text = "Calidad de video",
            style = MaterialTheme.typography.titleMedium,
            color = CrimsonPrimary,
            fontWeight = FontWeight.Bold,
          )
          IconButton(
            onClick = onDismiss,
            modifier = Modifier.minimumInteractiveComponentSize(),
          ) {
            Icon(
              imageVector = Icons.Rounded.Close,
              contentDescription = stringResource(R.string.close),
              tint = RoseTextSecondary,
            )
          }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Column(
          modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          qualities.forEach { option ->
            val selected = option.id == selectedQualityId
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(
                  if (selected) CrimsonDeep.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.04f),
                )
                .border(
                  width = 1.dp,
                  color = if (selected) CrimsonPrimary else CrimsonBorder,
                  shape = RoundedCornerShape(12.dp),
                )
                .clickable { onSelect(option) }
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .testTag("quality_option_${option.id}"),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = option.label,
                  style = MaterialTheme.typography.titleSmall,
                  color = if (selected) Color.White else RoseText,
                )
                if (option.subtitle.isNotBlank()) {
                  Text(
                    text = option.subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = RoseTextSecondary,
                  )
                }
              }
              if (selected) {
                Icon(
                  imageVector = Icons.Rounded.Check,
                  contentDescription = "Seleccionado",
                  tint = GoldAccent,
                  modifier = Modifier.size(20.dp),
                )
              }
            }
          }
        }
      }
    }
  }
}

private fun formatTimeDate(): Pair<String, String> {
  val now = Date()
  val locale = Locale("es", "ES")
  val timeFmt = SimpleDateFormat("h:mm a", locale)
  val dateFmt = SimpleDateFormat("EEE, d MMM", locale)
  return timeFmt.format(now).uppercase(locale) to dateFmt.format(now)
}
