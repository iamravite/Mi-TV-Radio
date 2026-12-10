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
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Headphones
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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
      // Initial single frame before slot bounds arrive; stays hidden sized 0 to avoid jump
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

  val shape = if (roundedCorners) RoundedCornerShape(if (targetBounds != null && targetBounds.width < 500f) 10.dp else 16.dp) else RoundedCornerShape(0.dp)

  Box(
    modifier = boundsModifier
      .clip(shape)
      .background(Color.Black),
  ) {
    // Poster background behind surface before first frame arrives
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
 * Dark backdrop + portrait theater info banner below the expanded video slot.
 * Keeps an empty transparent anchor box so [MiTvVideoStage] renders underneath the controls layer.
 */
@Composable
fun ExpandedPlayerBackdropAndInfo(
  channel: TvChannel,
  playerState: PlayerUiState,
  isFullscreen: Boolean,
  isFavorite: Boolean,
  isAudioBackgroundEnabled: Boolean,
  onToggleFavorite: () -> Unit,
  onSwitchChannel: (TvChannel) -> Unit,
  onVideoSlotPositioned: (Rect) -> Unit,
) {
  var currentClock by remember { mutableStateOf(formatTimeDate()) }
  LaunchedEffect(Unit) {
    while (true) {
      currentClock = formatTimeDate()
      delay(15_000L)
    }
  }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(ObsidianBgDeep.copy(alpha = 0.96f))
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
          .fillMaxWidth()
          .widthIn(max = 760.dp)
          .statusBarsPadding()
          .navigationBarsPadding()
          .padding(horizontal = 12.dp, vertical = 12.dp)
      },
      verticalArrangement = Arrangement.Center,
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      val videoBoxModifier = if (isFullscreen) {
        Modifier.fillMaxSize()
      } else {
        Modifier
          .fillMaxWidth()
          .aspectRatio(16f / 9f)
          .clip(RoundedCornerShape(16.dp))
          .border(1.dp, CrimsonPrimary.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
      }

      // Anchor box positioned cleanly for MiTvVideoStage
      Box(
        modifier = videoBoxModifier.onGloballyPositioned { coords ->
          onVideoSlotPositioned(coords.boundsInRoot())
        },
      )

      if (!isFullscreen) {
        Spacer(modifier = Modifier.height(12.dp))
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(
              Brush.verticalGradient(colors = listOf(CrimsonSurface, CrimsonSurfaceLow)),
            )
            .border(1.dp, CrimsonBorder, RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = channel.name,
              style = MaterialTheme.typography.titleMedium,
              color = RoseText,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(3.dp))
            val bgModeNote = if (isAudioBackgroundEnabled && !channel.isWebEmbed) {
              " • ${stringResource(R.string.bg_audio_active_short)}"
            } else {
              ""
            }
            Text(
              text = "${stringResource(R.string.live_badge)} • ${channel.category.ifBlank { "Señal oficial" }} • ${playerState.activeResolutionLabel}$bgModeNote",
              style = MaterialTheme.typography.bodySmall,
              color = RoseTextSecondary,
              maxLines = 2,
              overflow = TextOverflow.Ellipsis,
            )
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

          Column(horizontalAlignment = Alignment.End) {
            Text(
              text = currentClock.first,
              style = MaterialTheme.typography.titleMedium,
              color = RoseText,
              fontWeight = FontWeight.ExtraBold,
            )
            Text(
              text = currentClock.second,
              style = MaterialTheme.typography.labelSmall,
              color = RoseTextSecondary,
            )
          }
        }

        if (channel.subChannels.isNotEmpty()) {
          Spacer(modifier = Modifier.height(8.dp))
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

/**
 * Interactive player controls, loading/error states, PiP trigger, background-audio toggle,
 * minimize-to-mini-player action, and fullscreen/orientation manager.
 */
@Composable
fun ExpandedPlayerControlsOverlay(
  channel: TvChannel,
  playerState: PlayerUiState,
  targetBounds: Rect?,
  isFullscreen: Boolean,
  isPipSupported: Boolean,
  isAudioBackgroundEnabled: Boolean,
  onMinimize: () -> Unit,
  onEnterPip: () -> Unit,
  onToggleAudioBackground: () -> Unit,
  onPreviousChannel: () -> Unit,
  onNextChannel: () -> Unit,
  onTogglePlayPause: () -> Unit,
  onToggleMute: () -> Unit,
  onVolumeChange: (Float) -> Unit,
  onSelectQuality: (VideoQualityOption) -> Unit,
  onToggleFullscreen: () -> Unit,
  onRetry: () -> Unit,
  onClose: () -> Unit,
) {
  val context = LocalContext.current
  val activity = context as? Activity
  val density = LocalDensity.current

  var controlsVisible by remember { mutableStateOf(true) }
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
      delay(3_600L)
      controlsVisible = false
    }
  }

  var currentClock by remember { mutableStateOf(formatTimeDate()) }
  LaunchedEffect(Unit) {
    while (true) {
      currentClock = formatTimeDate()
      delay(15_000L)
    }
  }

  val overlayModifier = if (isFullscreen || targetBounds == null || targetBounds.width <= 1f || targetBounds.height <= 1f) {
    if (isFullscreen) Modifier.fillMaxSize() else Modifier.size(0.dp)
  } else {
    with(density) {
      Modifier
        .offset { IntOffset(targetBounds.left.roundToInt(), targetBounds.top.roundToInt()) }
        .size(targetBounds.width.toDp(), targetBounds.height.toDp())
        .clip(RoundedCornerShape(16.dp))
    }
  }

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
    // Loading Overlay (ExoPlayer streams; WebEmbed handles its own spinner)
    AnimatedVisibility(
      visible = !channel.isWebEmbed && playerState.isLoading && playerState.errorMessage == null,
      enter = fadeIn(),
      exit = fadeOut(),
      modifier = Modifier.fillMaxSize(),
    ) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .background(ObsidianBgDeep.copy(alpha = 0.78f)),
        contentAlignment = Alignment.Center,
      ) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          CircularProgressIndicator(
            modifier = Modifier.size(40.dp),
            color = CrimsonPrimary,
            strokeWidth = 3.dp,
          )
          Text(
            text = playerState.statusMessage.ifBlank { stringResource(R.string.connecting) },
            style = MaterialTheme.typography.bodyMedium,
            color = RoseText,
          )
        }
      }
    }

    // Error Overlay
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

    // Center Play button when paused (ExoPlayer only)
    AnimatedVisibility(
      visible = !channel.isWebEmbed && !playerState.isPlaying && !playerState.isLoading && playerState.errorMessage == null,
      enter = fadeIn(),
      exit = fadeOut(),
      modifier = Modifier.align(Alignment.Center),
    ) {
      Box(
        modifier = Modifier
          .size(64.dp)
          .clip(CircleShape)
          .background(CrimsonDeep.copy(alpha = 0.92f))
          .border(2.dp, Color.White.copy(alpha = 0.28f), CircleShape)
          .clickable {
            onTogglePlayPause()
            interactionTick++
          }
          .testTag("player_big_play_button"),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = Icons.Rounded.PlayArrow,
          contentDescription = stringResource(R.string.play_pause),
          tint = Color.White,
          modifier = Modifier.size(34.dp),
        )
      }
    }

    // Controls HUD
    AnimatedVisibility(
      visible = channel.isWebEmbed || controlsVisible || playerState.errorMessage != null,
      enter = fadeIn(),
      exit = fadeOut(),
      modifier = Modifier.fillMaxSize(),
    ) {
      Box(modifier = Modifier.fillMaxSize()) {
        // Top Bar (keep lightweight on WebEmbed so native Video.js controls stay reachable)
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .align(Alignment.TopCenter)
            .background(
              Brush.verticalGradient(
                colors = listOf(Color.Black.copy(alpha = 0.85f), Color.Transparent),
              ),
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          IconButton(
            onClick = {
              onMinimize()
              interactionTick++
            },
            modifier = Modifier
              .size(36.dp)
              .clip(CircleShape)
              .background(Color.White.copy(alpha = 0.14f))
              .testTag("player_minimize_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.KeyboardArrowDown,
              contentDescription = stringResource(R.string.minimize_player),
              tint = Color.White,
              modifier = Modifier.size(20.dp),
            )
          }

          Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Text(
              text = channel.name,
              style = MaterialTheme.typography.titleSmall,
              color = Color.White,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.weight(1f, fill = false),
            )
            LivePulseBadge(compact = true)
          }

          if (channel.isWebEmbed) {
            IconButton(
              onClick = onPreviousChannel,
              modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.14f))
                .testTag("player_previous_button"),
            ) {
              Icon(
                imageVector = Icons.Rounded.SkipPrevious,
                contentDescription = stringResource(R.string.previous_channel),
                tint = Color.White,
                modifier = Modifier.size(18.dp),
              )
            }
            IconButton(
              onClick = onNextChannel,
              modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.14f))
                .testTag("player_next_button"),
            ) {
              Icon(
                imageVector = Icons.Rounded.SkipNext,
                contentDescription = stringResource(R.string.next_channel),
                tint = Color.White,
                modifier = Modifier.size(18.dp),
              )
            }
            IconButton(
              onClick = onRetry,
              modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.14f))
                .testTag("player_embed_retry_button"),
            ) {
              Icon(
                imageVector = Icons.Rounded.Refresh,
                contentDescription = stringResource(R.string.retry),
                tint = Color.White,
                modifier = Modifier.size(17.dp),
              )
            }
            if (isPipSupported) {
              IconButton(
                onClick = onEnterPip,
                modifier = Modifier
                  .size(34.dp)
                  .clip(CircleShape)
                  .background(Color.White.copy(alpha = 0.14f))
                  .testTag("player_pip_button"),
              ) {
                Icon(
                  imageVector = Icons.Rounded.PictureInPictureAlt,
                  contentDescription = stringResource(R.string.pip_mode),
                  tint = Color.White,
                  modifier = Modifier.size(17.dp),
                )
              }
            }
            IconButton(
              onClick = onToggleFullscreen,
              modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.14f))
                .testTag("player_fullscreen_button"),
            ) {
              Icon(
                imageVector = if (isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                contentDescription = stringResource(R.string.fullscreen),
                tint = Color.White,
                modifier = Modifier.size(18.dp),
              )
            }
          } else {
            // Background audio toggle
            IconButton(
              onClick = {
                onToggleAudioBackground()
                interactionTick++
              },
              modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(
                  if (isAudioBackgroundEnabled) GoldAccent.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.14f),
                )
                .border(
                  width = 1.dp,
                  color = if (isAudioBackgroundEnabled) GoldAccent else Color.Transparent,
                  shape = CircleShape,
                )
                .testTag("player_bg_audio_button"),
            ) {
              Icon(
                imageVector = Icons.Rounded.Headphones,
                contentDescription = stringResource(R.string.background_audio_toggle),
                tint = if (isAudioBackgroundEnabled) GoldAccent else Color.White,
                modifier = Modifier.size(17.dp),
              )
            }

            if (isPipSupported) {
              IconButton(
                onClick = {
                  onEnterPip()
                  interactionTick++
                },
                modifier = Modifier
                  .size(34.dp)
                  .clip(CircleShape)
                  .background(Color.White.copy(alpha = 0.14f))
                  .testTag("player_pip_button"),
              ) {
                Icon(
                  imageVector = Icons.Rounded.PictureInPictureAlt,
                  contentDescription = stringResource(R.string.pip_mode),
                  tint = Color.White,
                  modifier = Modifier.size(17.dp),
                )
              }
            }

            // Quality selector pill
            Row(
              modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(Color.White.copy(alpha = 0.14f))
                .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(999.dp))
                .clickable {
                  showQualitySheet = true
                  interactionTick++
                }
                .padding(horizontal = 9.dp, vertical = 5.dp)
                .testTag("player_quality_button"),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.HighQuality,
                contentDescription = stringResource(R.string.quality_label),
                tint = GoldAccent,
                modifier = Modifier.size(15.dp),
              )
              Text(
                text = playerState.activeResolutionLabel,
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
              )
            }
          }

          IconButton(
            onClick = onClose,
            modifier = Modifier
              .size(36.dp)
              .clip(CircleShape)
              .background(Color.White.copy(alpha = 0.14f))
              .testTag("player_close_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Close,
              contentDescription = stringResource(R.string.close),
              tint = Color.White,
              modifier = Modifier.size(18.dp),
            )
          }
        }

        // Bottom Controls Bar (ExoPlayer streams)
        if (!channel.isWebEmbed) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .align(Alignment.BottomCenter)
              .background(
                Brush.verticalGradient(
                  colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.90f)),
                ),
              )
              .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            IconButton(
              onClick = {
                onPreviousChannel()
                interactionTick++
              },
              modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.12f))
                .testTag("player_previous_button"),
            ) {
              Icon(
                imageVector = Icons.Rounded.SkipPrevious,
                contentDescription = stringResource(R.string.previous_channel),
                tint = Color.White,
                modifier = Modifier.size(20.dp),
              )
            }

            IconButton(
              onClick = {
                onTogglePlayPause()
                interactionTick++
              },
              modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(CrimsonDeep)
                .testTag("player_play_pause_button"),
            ) {
              Icon(
                imageVector = if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = stringResource(R.string.play_pause),
                tint = Color.White,
                modifier = Modifier.size(21.dp),
              )
            }

            IconButton(
              onClick = {
                onNextChannel()
                interactionTick++
              },
              modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.12f))
                .testTag("player_next_button"),
            ) {
              Icon(
                imageVector = Icons.Rounded.SkipNext,
                contentDescription = stringResource(R.string.next_channel),
                tint = Color.White,
                modifier = Modifier.size(20.dp),
              )
            }

            IconButton(
              onClick = {
                onToggleMute()
                interactionTick++
              },
              modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.12f))
                .testTag("player_mute_button"),
            ) {
              Icon(
                imageVector = if (playerState.isMuted || playerState.volume == 0f) {
                  Icons.AutoMirrored.Rounded.VolumeOff
                } else {
                  Icons.AutoMirrored.Rounded.VolumeUp
                },
                contentDescription = stringResource(R.string.mute_unmute),
                tint = Color.White,
                modifier = Modifier.size(18.dp),
              )
            }

            Slider(
              value = if (playerState.isMuted) 0f else playerState.volume,
              onValueChange = {
                onVolumeChange(it)
                interactionTick++
              },
              modifier = Modifier
                .weight(1f)
                .height(24.dp),
              colors = SliderDefaults.colors(
                thumbColor = CrimsonPrimary,
                activeTrackColor = CrimsonPrimary,
                inactiveTrackColor = Color.White.copy(alpha = 0.25f),
              ),
            )

            if (isFullscreen) {
              Text(
                text = currentClock.first,
                color = Color.White.copy(alpha = 0.85f),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(end = 4.dp),
              )
            }

            IconButton(
              onClick = {
                onToggleFullscreen()
                interactionTick++
              },
              modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.12f))
                .testTag("player_fullscreen_button"),
            ) {
              Icon(
                imageVector = if (isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                contentDescription = stringResource(R.string.fullscreen),
                tint = Color.White,
              )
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
