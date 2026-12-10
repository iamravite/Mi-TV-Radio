package cu.mrw.raat.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil.ImageLoader
import cu.mrw.raat.R
import cu.mrw.raat.data.model.RadioStation
import cu.mrw.raat.player.RadioPlayerUiState
import cu.mrw.raat.ui.components.AudioWaveIndicator
import cu.mrw.raat.ui.components.LivePulseBadge
import cu.mrw.raat.ui.components.MiRadioBrandIcon
import cu.mrw.raat.ui.theme.CrimsonBorder
import cu.mrw.raat.ui.theme.CrimsonBorderBright
import cu.mrw.raat.ui.theme.CrimsonDeep
import cu.mrw.raat.ui.theme.CrimsonPrimary
import cu.mrw.raat.ui.theme.CrimsonSurface
import cu.mrw.raat.ui.theme.CrimsonSurfaceHigh
import cu.mrw.raat.ui.theme.CrimsonSurfaceLow
import cu.mrw.raat.ui.theme.GoldAccent
import cu.mrw.raat.ui.theme.ObsidianBgDeep
import cu.mrw.raat.ui.theme.RoseText
import cu.mrw.raat.ui.theme.RoseTextSecondary
import java.util.Locale

@Composable
fun RadioPlayerOverlay(
  station: RadioStation,
  playerState: RadioPlayerUiState,
  isFavorite: Boolean,
  imageLoader: ImageLoader,
  onMinimize: () -> Unit,
  onToggleFavorite: () -> Unit,
  onPreviousStation: () -> Unit,
  onNextStation: () -> Unit,
  onTogglePlayPause: () -> Unit,
  onToggleMute: () -> Unit,
  onVolumeChange: (Float) -> Unit,
  onStartSleepTimer: (Int) -> Unit,
  onCancelSleepTimer: () -> Unit,
  onRetry: () -> Unit,
  onClose: () -> Unit,
) {
  var showSleepTimerDialog by remember { mutableStateOf(false) }

  BackHandler {
    if (showSleepTimerDialog) {
      showSleepTimerDialog = false
    } else {
      onMinimize()
    }
  }

  val pulseTransition = rememberInfiniteTransition(label = "radio_aura")
  val auraPulse by pulseTransition.animateFloat(
    initialValue = 0.72f,
    targetValue = 1.05f,
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = 1200),
      repeatMode = RepeatMode.Reverse,
    ),
    label = "aura_pulse",
  )

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(ObsidianBgDeep.copy(alpha = 0.96f))
      .clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        onClick = {},
      )
      .systemBarsPadding()
      .padding(horizontal = 16.dp, vertical = 14.dp),
    contentAlignment = Alignment.Center,
  ) {
    Column(
      modifier = Modifier
        .widthIn(max = 440.dp)
        .fillMaxWidth()
        .clip(RoundedCornerShape(24.dp))
        .background(
          Brush.verticalGradient(colors = listOf(CrimsonSurfaceHigh, ObsidianBgDeep)),
        )
        .border(1.dp, CrimsonBorderBright, RoundedCornerShape(24.dp))
        .drawBehind {
          drawCircle(
            brush = Brush.radialGradient(
              colors = listOf(
                CrimsonDeep.copy(alpha = if (playerState.isPlaying) 0.28f * auraPulse else 0.14f),
                Color.Transparent,
              ),
              center = Offset(size.width * 0.5f, size.height * 0.38f),
              radius = size.width * 0.48f,
            ),
            radius = size.width * 0.48f,
            center = Offset(size.width * 0.5f, size.height * 0.38f),
          )
        },
    ) {
      // Top bar: Minimize, Brand + Live badge, Favorite & Close
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .background(
            Brush.verticalGradient(
              colors = listOf(ObsidianBgDeep.copy(alpha = 0.88f), Color.Transparent),
            )
          )
          .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          IconButton(
            onClick = onMinimize,
            modifier = Modifier
              .size(40.dp)
              .clip(CircleShape)
              .background(Color.White.copy(alpha = 0.10f))
              .border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape)
              .testTag("player_minimize_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.KeyboardArrowDown,
              contentDescription = stringResource(R.string.minimize_player),
              tint = Color.White,
              modifier = Modifier.size(22.dp),
            )
          }

          MiRadioBrandIcon(size = 20.dp, tint = CrimsonPrimary)
          Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.titleSmall,
            color = CrimsonPrimary,
            fontWeight = FontWeight.Bold,
          )
          LivePulseBadge(
            label = stringResource(R.string.live_badge),
            compact = true,
          )
        }

        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          IconButton(
            onClick = onToggleFavorite,
            modifier = Modifier
              .size(38.dp)
              .clip(CircleShape)
              .background(Color.White.copy(alpha = 0.10f))
              .border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape)
              .testTag("player_favorite_button"),
          ) {
            Icon(
              imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
              contentDescription = stringResource(R.string.toggle_favorite_desc),
              tint = if (isFavorite) CrimsonPrimary else Color.White,
              modifier = Modifier.size(18.dp),
            )
          }

          IconButton(
            onClick = onClose,
            modifier = Modifier
              .size(38.dp)
              .clip(CircleShape)
              .background(Color.White.copy(alpha = 0.10f))
              .border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape)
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
      }

      // Center artwork + station identity + ICY metadata + sleep timer + status/error overlay
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 20.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center,
      ) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Box(
            modifier = Modifier
              .size(116.dp)
              .clip(RoundedCornerShape(24.dp))
              .background(CrimsonSurface)
              .border(
                width = 1.5.dp,
                color = if (playerState.isPlaying) CrimsonPrimary else CrimsonBorderBright,
                shape = RoundedCornerShape(24.dp),
              )
              .padding(14.dp),
            contentAlignment = Alignment.Center,
          ) {
            StationLogo(
              logoUrl = station.logoUrl,
              fallbackLogoUrl = station.fallbackLogoUrl,
              localLogoResId = station.localLogoResId,
              name = station.name,
              imageLoader = imageLoader,
              modifier = Modifier.fillMaxSize(),
              fallbackIconSize = 48.dp,
            )
          }

          Text(
            text = station.name,
            style = MaterialTheme.typography.titleLarge,
            color = RoseText,
            fontWeight = FontWeight.ExtraBold,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
          )

          val subtitle = station.category.ifBlank { station.country }
          if (subtitle.isNotBlank()) {
            Text(
              text = subtitle,
              style = MaterialTheme.typography.bodySmall,
              color = RoseTextSecondary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }

          if (playerState.nowPlayingTitle.isNotBlank()) {
            Row(
              modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(CrimsonSurface.copy(alpha = 0.85f))
                .border(1.dp, CrimsonBorder, RoundedCornerShape(999.dp))
                .padding(horizontal = 12.dp, vertical = 5.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = GoldAccent,
                modifier = Modifier.size(14.dp),
              )
              Text(
                text = playerState.nowPlayingTitle,
                style = MaterialTheme.typography.labelMedium,
                color = RoseText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }

          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            AudioWaveIndicator(
              isAnimating = playerState.isPlaying && !playerState.isLoading && playerState.errorMessage == null,
              barColor = CrimsonPrimary,
            )

            // Sleep Timer Pill
            val timerSec = playerState.sleepTimerRemainingSec
            val timerLabel = if (timerSec != null && timerSec > 0) {
              formatTimerCountdown(timerSec)
            } else {
              stringResource(R.string.sleep_timer_label)
            }
            Row(
              modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(
                  if (timerSec != null) CrimsonDeep.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.08f),
                )
                .border(
                  width = 1.dp,
                  color = if (timerSec != null) GoldAccent.copy(alpha = 0.7f) else CrimsonBorder,
                  shape = RoundedCornerShape(999.dp),
                )
                .clickable { showSleepTimerDialog = true }
                .padding(horizontal = 10.dp, vertical = 5.dp)
                .testTag("player_sleep_timer_button"),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.Bedtime,
                contentDescription = stringResource(R.string.sleep_timer_title),
                tint = if (timerSec != null) GoldAccent else RoseTextSecondary,
                modifier = Modifier.size(14.dp),
              )
              Text(
                text = timerLabel,
                style = MaterialTheme.typography.labelSmall,
                color = if (timerSec != null) GoldAccent else RoseTextSecondary,
                fontWeight = if (timerSec != null) FontWeight.Bold else FontWeight.Medium,
              )
            }
          }
        }

        androidx.compose.animation.AnimatedVisibility(
          visible = playerState.isLoading && playerState.errorMessage == null,
          enter = fadeIn(),
          exit = fadeOut(),
        ) {
          Column(
            modifier = Modifier
              .clip(RoundedCornerShape(16.dp))
              .background(ObsidianBgDeep.copy(alpha = 0.88f))
              .border(1.dp, CrimsonBorder, RoundedCornerShape(16.dp))
              .padding(horizontal = 22.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            CircularProgressIndicator(
              color = CrimsonPrimary,
              strokeWidth = 3.dp,
              modifier = Modifier.size(32.dp),
            )
            Text(
              text = playerState.statusMessage.ifBlank { stringResource(R.string.connecting) },
              style = MaterialTheme.typography.bodySmall,
              color = RoseText,
            )
          }
        }

        if (playerState.errorMessage != null) {
          Column(
            modifier = Modifier
              .clip(RoundedCornerShape(16.dp))
              .background(ObsidianBgDeep.copy(alpha = 0.94f))
              .border(1.dp, CrimsonBorderBright, RoundedCornerShape(16.dp))
              .padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Text(
              text = playerState.errorMessage,
              style = MaterialTheme.typography.bodySmall,
              color = RoseText,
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
                modifier = Modifier.size(16.dp),
              )
              Spacer(modifier = Modifier.width(6.dp))
              Text(text = stringResource(R.string.retry))
            }
          }
        }
      }

      // Transport Controls + Volume Slider
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .background(
            Brush.verticalGradient(
              colors = listOf(Color.Transparent, ObsidianBgDeep.copy(alpha = 0.96f)),
            )
          )
          .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.Center,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          IconButton(
            onClick = onPreviousStation,
            modifier = Modifier
              .size(48.dp)
              .clip(CircleShape)
              .background(Color.White.copy(alpha = 0.08f))
              .border(1.dp, CrimsonBorder, CircleShape)
              .testTag("player_previous_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.SkipPrevious,
              contentDescription = stringResource(R.string.previous_station),
              tint = Color.White,
              modifier = Modifier.size(26.dp),
            )
          }

          Spacer(modifier = Modifier.width(20.dp))

          IconButton(
            onClick = onTogglePlayPause,
            modifier = Modifier
              .size(58.dp)
              .clip(CircleShape)
              .background(
                Brush.linearGradient(colors = listOf(CrimsonDeep, CrimsonPrimary)),
              )
              .border(1.5.dp, Color.White.copy(alpha = 0.28f), CircleShape)
              .testTag("player_play_pause_button"),
          ) {
            Icon(
              imageVector = if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
              contentDescription = stringResource(R.string.play_pause),
              tint = Color.White,
              modifier = Modifier.size(30.dp),
            )
          }

          Spacer(modifier = Modifier.width(20.dp))

          IconButton(
            onClick = onNextStation,
            modifier = Modifier
              .size(48.dp)
              .clip(CircleShape)
              .background(Color.White.copy(alpha = 0.08f))
              .border(1.dp, CrimsonBorder, CircleShape)
              .testTag("player_next_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.SkipNext,
              contentDescription = stringResource(R.string.next_station),
              tint = Color.White,
              modifier = Modifier.size(26.dp),
            )
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          IconButton(
            onClick = onToggleMute,
            modifier = Modifier
              .size(38.dp)
              .clip(CircleShape)
              .background(Color.White.copy(alpha = 0.10f))
              .border(1.dp, Color.White.copy(alpha = 0.15f), CircleShape)
              .testTag("player_mute_button"),
          ) {
            Icon(
              imageVector = if (playerState.isMuted) {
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
            onValueChange = onVolumeChange,
            valueRange = 0f..1f,
            colors = SliderDefaults.colors(
              thumbColor = CrimsonPrimary,
              activeTrackColor = CrimsonPrimary,
              inactiveTrackColor = Color.White.copy(alpha = 0.22f),
            ),
            modifier = Modifier
              .weight(1f)
              .testTag("player_volume_slider"),
          )
        }
      }
    }
  }

  if (showSleepTimerDialog) {
    SleepTimerDialog(
      activeRemainingSec = playerState.sleepTimerRemainingSec,
      onSelectMinutes = { mins ->
        if (mins <= 0) {
          onCancelSleepTimer()
        } else {
          onStartSleepTimer(mins)
        }
        showSleepTimerDialog = false
      },
      onDismiss = { showSleepTimerDialog = false },
    )
  }
}

@Composable
private fun SleepTimerDialog(
  activeRemainingSec: Int?,
  onSelectMinutes: (Int) -> Unit,
  onDismiss: () -> Unit,
) {
  val options = listOf(0, 15, 30, 45, 60)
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
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(
            text = stringResource(R.string.sleep_timer_title),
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

        if (activeRemainingSec != null && activeRemainingSec > 0) {
          Text(
            text = "Se pausará automáticamente en ${formatTimerCountdown(activeRemainingSec)}",
            style = MaterialTheme.typography.bodySmall,
            color = GoldAccent,
          )
        }

        options.forEach { mins ->
          val isOffSelected = mins == 0 && activeRemainingSec == null
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(12.dp))
              .background(
                if (isOffSelected) CrimsonDeep.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.05f),
              )
              .border(
                width = 1.dp,
                color = if (isOffSelected) CrimsonPrimary else CrimsonBorder,
                shape = RoundedCornerShape(12.dp),
              )
              .clickable { onSelectMinutes(mins) }
              .padding(horizontal = 14.dp, vertical = 12.dp)
              .testTag("sleep_timer_option_$mins"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(
              text = if (mins == 0) stringResource(R.string.sleep_timer_off) else "$mins minutos",
              style = MaterialTheme.typography.titleSmall,
              color = RoseText,
              fontSize = 14.sp,
            )
            if (isOffSelected) {
              Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = GoldAccent,
                modifier = Modifier.size(18.dp),
              )
            }
          }
        }
      }
    }
  }
}

private fun formatTimerCountdown(totalSeconds: Int): String {
  val minutes = totalSeconds / 60
  val seconds = totalSeconds % 60
  return String.format(Locale.US, "%02d:%02d", minutes, seconds)
}
