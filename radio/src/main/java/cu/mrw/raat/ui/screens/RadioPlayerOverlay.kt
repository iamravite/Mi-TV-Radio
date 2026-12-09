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
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import cu.mrw.raat.ui.theme.ObsidianBgDeep
import cu.mrw.raat.ui.theme.RoseText
import cu.mrw.raat.ui.theme.RoseTextSecondary

@Composable
fun RadioPlayerOverlay(
  station: RadioStation,
  playerState: RadioPlayerUiState,
  imageLoader: ImageLoader,
  onTogglePlayPause: () -> Unit,
  onToggleMute: () -> Unit,
  onVolumeChange: (Float) -> Unit,
  onRetry: () -> Unit,
  onClose: () -> Unit,
) {
  BackHandler {
    onClose()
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
      .padding(horizontal = 16.dp, vertical = 16.dp),
    contentAlignment = Alignment.Center,
  ) {
    Column(
      modifier = Modifier
        .widthIn(max = 420.dp)
        .fillMaxWidth()
        .aspectRatio(1f)
        .clip(RoundedCornerShape(22.dp))
        .background(
          Brush.verticalGradient(colors = listOf(CrimsonSurfaceHigh, ObsidianBgDeep)),
        )
        .border(1.dp, CrimsonBorderBright, RoundedCornerShape(22.dp))
        .drawBehind {
          drawCircle(
            brush = Brush.radialGradient(
              colors = listOf(
                CrimsonDeep.copy(alpha = if (playerState.isPlaying) 0.26f * auraPulse else 0.14f),
                Color.Transparent,
              ),
              center = Offset(size.width * 0.5f, size.height * 0.44f),
              radius = size.width * 0.46f,
            ),
            radius = size.width * 0.46f,
            center = Offset(size.width * 0.5f, size.height * 0.44f),
          )
        },
    ) {
      // Top bar: brand + Live badge + close button
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .background(
            Brush.verticalGradient(
              colors = listOf(ObsidianBgDeep.copy(alpha = 0.88f), Color.Transparent),
            )
          )
          .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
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

      // Center artwork + station identity + status/error overlay
      Box(
        modifier = Modifier
          .weight(1f)
          .fillMaxWidth()
          .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
      ) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Box(
            modifier = Modifier
              .size(88.dp)
              .clip(RoundedCornerShape(20.dp))
              .background(CrimsonSurface)
              .border(1.dp, CrimsonBorderBright, RoundedCornerShape(20.dp))
              .padding(10.dp),
            contentAlignment = Alignment.Center,
          ) {
            StationLogo(
              logoUrl = station.logoUrl,
              fallbackLogoUrl = station.fallbackLogoUrl,
              localLogoResId = station.localLogoResId,
              name = station.name,
              imageLoader = imageLoader,
              modifier = Modifier.fillMaxSize(),
              fallbackIconSize = 44.dp,
            )
          }

          Text(
            text = station.name,
            style = MaterialTheme.typography.titleMedium,
            color = CrimsonPrimary,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
          )

          if (station.country.isNotBlank()) {
            Text(
              text = station.country,
              style = MaterialTheme.typography.bodySmall,
              color = RoseTextSecondary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }

          AudioWaveIndicator(
            isAnimating = playerState.isPlaying && !playerState.isLoading && playerState.errorMessage == null,
            barColor = CrimsonPrimary,
          )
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

      // Bottom audio controls bar
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .background(
            Brush.verticalGradient(
              colors = listOf(Color.Transparent, ObsidianBgDeep.copy(alpha = 0.96f)),
            )
          )
          .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        IconButton(
          onClick = onTogglePlayPause,
          modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(CrimsonDeep)
            .testTag("player_play_pause_button"),
        ) {
          Icon(
            imageVector = if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            contentDescription = stringResource(R.string.play_pause),
            tint = Color.White,
            modifier = Modifier.size(22.dp),
          )
        }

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
