package cu.mtw.raat.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import coil.ImageLoader
import coil.compose.AsyncImage
import cu.mtw.raat.R
import cu.mtw.raat.notifications.AppUpdateConfig
import cu.mtw.raat.notifications.CountdownParts
import cu.mtw.raat.notifications.InAppStyle
import cu.mtw.raat.notifications.PanelActionItem
import cu.mtw.raat.notifications.PanelActionKind
import cu.mtw.raat.notifications.PanelMessage
import cu.mtw.raat.notifications.PanelMessagingManager
import cu.mtw.raat.notifications.SoundProfile
import cu.mtw.raat.notifications.formatCountdownRemaining
import cu.mtw.raat.notifications.resolveUniquePanelActions
import cu.mtw.raat.ui.theme.CrimsonBorder
import cu.mtw.raat.ui.theme.CrimsonBorderBright
import cu.mtw.raat.ui.theme.CrimsonDeep
import cu.mtw.raat.ui.theme.CrimsonMuted
import cu.mtw.raat.ui.theme.CrimsonPrimary
import cu.mtw.raat.ui.theme.CrimsonSurface
import cu.mtw.raat.ui.theme.CrimsonSurfaceHigh
import cu.mtw.raat.ui.theme.CrimsonSurfaceHighest
import cu.mtw.raat.ui.theme.CrimsonSurfaceLow
import cu.mtw.raat.ui.theme.GoldAccent
import cu.mtw.raat.ui.theme.LiveGreen
import cu.mtw.raat.ui.theme.ObsidianBgDeep
import cu.mtw.raat.ui.theme.RoseText
import cu.mtw.raat.ui.theme.RoseTextSecondary
import kotlinx.coroutines.delay

@Composable
fun InAppMessagingOverlay(
  message: PanelMessage?,
  imageLoader: ImageLoader,
  onDismiss: () -> Unit,
  onNavigateDeepLink: (String, String) -> Unit,
) {
  if (message == null) return

  if (message.inAppStyle == InAppStyle.TOP_BANNER) {
    TopBannerOverlay(
      message = message,
      imageLoader = imageLoader,
      onDismiss = onDismiss,
      onNavigateDeepLink = onNavigateDeepLink,
    )
  } else {
    Dialog(
      onDismissRequest = onDismiss,
      properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
      Surface(
        modifier = Modifier
          .padding(horizontal = 18.dp, vertical = 24.dp)
          .widthIn(max = 460.dp)
          .fillMaxWidth()
          .border(1.dp, CrimsonBorderBright, RoundedCornerShape(26.dp))
          .testTag("in_app_modal_card"),
        shape = RoundedCornerShape(26.dp),
        color = CrimsonSurface,
        tonalElevation = 12.dp,
        shadowElevation = 24.dp,
      ) {
        Column(
          modifier = Modifier
            .background(
              Brush.verticalGradient(
                colors = listOf(CrimsonSurfaceHigh, CrimsonSurface, ObsidianBgDeep),
              ),
            )
            .drawBehind {
              drawCircle(
                brush = Brush.radialGradient(
                  colors = listOf(CrimsonPrimary.copy(alpha = 0.16f), Color.Transparent),
                  center = Offset(size.width * 0.2f, 0f),
                  radius = size.width * 0.72f,
                ),
                radius = size.width * 0.72f,
                center = Offset(size.width * 0.2f, 0f),
              )
            }
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
          verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
          ModalHeader(message = message, onDismiss = onDismiss)
          MessageMediaGallery(imageUrls = message.imageUrls, imageLoader = imageLoader)

          if (message.cuerpo.isNotBlank()) {
            Text(
              text = message.cuerpo,
              style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
              color = RoseText,
            )
          }

          CountdownStrip(targetMs = message.countdownTimestampMs)

          InteractivePanelSections(
            message = message,
            compact = false,
            onDismiss = onDismiss,
            onNavigateDeepLink = onNavigateDeepLink,
          )
        }
      }
    }
  }
}

@Composable
private fun TopBannerOverlay(
  message: PanelMessage,
  imageLoader: ImageLoader,
  onDismiss: () -> Unit,
  onNavigateDeepLink: (String, String) -> Unit,
) {
  AnimatedVisibility(
    visible = true,
    enter = fadeIn() + slideInVertically(animationSpec = spring(dampingRatio = 0.82f)) { -it },
    exit = fadeOut() + slideOutVertically { -it },
  ) {
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .windowInsetsPadding(WindowInsets.statusBars)
        .padding(horizontal = 12.dp, vertical = 10.dp),
      contentAlignment = Alignment.TopCenter,
    ) {
      Surface(
        modifier = Modifier
          .widthIn(max = 520.dp)
          .fillMaxWidth()
          .border(1.dp, CrimsonBorderBright, RoundedCornerShape(22.dp))
          .testTag("in_app_top_banner"),
        shape = RoundedCornerShape(22.dp),
        color = CrimsonSurfaceHigh,
        shadowElevation = 18.dp,
      ) {
        Column(
          modifier = Modifier
            .background(
              Brush.horizontalGradient(
                colors = listOf(CrimsonSurfaceHighest, CrimsonSurfaceHigh, CrimsonSurface),
              ),
            )
            .padding(14.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            if (message.imageUrls.isNotEmpty()) {
              AsyncImage(
                model = message.imageUrls.first(),
                imageLoader = imageLoader,
                contentDescription = message.titulo,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                  .size(48.dp)
                  .clip(RoundedCornerShape(12.dp))
                  .border(1.dp, CrimsonBorderBright, RoundedCornerShape(12.dp)),
              )
            } else {
              Box(
                modifier = Modifier
                  .size(42.dp)
                  .clip(CircleShape)
                  .background(CrimsonPrimary.copy(alpha = 0.16f))
                  .border(1.dp, CrimsonPrimary.copy(alpha = 0.45f), CircleShape),
                contentAlignment = Alignment.Center,
              ) {
                MiTvBrandIcon(size = 22.dp, tint = CrimsonPrimary)
              }
            }

            Column(
              modifier = Modifier.weight(1f),
              verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
              Text(
                text = message.titulo,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
              )
              if (message.cuerpo.isNotBlank()) {
                Text(
                  text = message.cuerpo,
                  style = MaterialTheme.typography.bodySmall,
                  color = RoseTextSecondary,
                  maxLines = 3,
                  overflow = TextOverflow.Ellipsis,
                )
              }
            }

            IconButton(
              onClick = onDismiss,
              modifier = Modifier
                .minimumInteractiveComponentSize()
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.08f))
                .testTag("in_app_banner_close"),
            ) {
              Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.close),
                tint = Color.White,
                modifier = Modifier.size(18.dp),
              )
            }
          }

          CountdownStrip(targetMs = message.countdownTimestampMs)

          InteractivePanelSections(
            message = message,
            compact = true,
            onDismiss = onDismiss,
            onNavigateDeepLink = onNavigateDeepLink,
          )
        }
      }
    }
  }
}

@Composable
private fun ModalHeader(message: PanelMessage, onDismiss: () -> Unit) {
  val (badgeText, badgeColor) = when {
    message.hasPoll || message.inAppStyle == InAppStyle.POLL ->
      stringResource(R.string.panel_badge_poll) to GoldAccent
    message.soundProfile == SoundProfile.ALERT ->
      stringResource(R.string.panel_badge_alert) to CrimsonPrimary
    else ->
      stringResource(R.string.panel_badge_notice) to CrimsonPrimary
  }

  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.Top,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Box(
      modifier = Modifier
        .size(44.dp)
        .clip(CircleShape)
        .background(
          Brush.linearGradient(
            colors = listOf(CrimsonPrimary.copy(alpha = 0.24f), CrimsonDeep.copy(alpha = 0.14f)),
          ),
        )
        .border(1.dp, badgeColor.copy(alpha = 0.50f), CircleShape),
      contentAlignment = Alignment.Center,
    ) {
      MiTvBrandIcon(size = 24.dp, tint = badgeColor)
    }

    Column(
      modifier = Modifier.weight(1f),
      verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      Box(
        modifier = Modifier
          .clip(RoundedCornerShape(999.dp))
          .background(badgeColor.copy(alpha = 0.15f))
          .border(1.dp, badgeColor.copy(alpha = 0.40f), RoundedCornerShape(999.dp))
          .padding(horizontal = 8.dp, vertical = 2.dp),
      ) {
        Text(
          text = badgeText,
          color = badgeColor,
          fontSize = 10.sp,
          fontWeight = FontWeight.ExtraBold,
          letterSpacing = 0.9.sp,
        )
      }
      Text(
        text = message.titulo,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
        color = Color.White,
      )
    }

    IconButton(
      onClick = onDismiss,
      modifier = Modifier
        .minimumInteractiveComponentSize()
        .clip(CircleShape)
        .background(Color.White.copy(alpha = 0.08f))
        .border(1.dp, Color.White.copy(alpha = 0.10f), CircleShape)
        .testTag("in_app_close_button"),
    ) {
      Icon(
        imageVector = Icons.Rounded.Close,
        contentDescription = stringResource(R.string.close),
        tint = Color.White,
        modifier = Modifier.size(20.dp),
      )
    }
  }
}

@Composable
private fun MessageMediaGallery(imageUrls: List<String>, imageLoader: ImageLoader) {
  if (imageUrls.isEmpty()) return
  if (imageUrls.size == 1) {
    AsyncImage(
      model = imageUrls.first(),
      imageLoader = imageLoader,
      contentDescription = null,
      contentScale = ContentScale.Crop,
      modifier = Modifier
        .fillMaxWidth()
        .height(190.dp)
        .clip(RoundedCornerShape(18.dp))
        .border(1.dp, CrimsonBorderBright, RoundedCornerShape(18.dp)),
    )
  } else {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      imageUrls.forEachIndexed { index, url ->
        Box(
          modifier = Modifier
            .width(248.dp)
            .height(168.dp)
            .clip(RoundedCornerShape(16.dp))
            .border(1.dp, CrimsonBorderBright, RoundedCornerShape(16.dp)),
        ) {
          AsyncImage(
            model = url,
            imageLoader = imageLoader,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.matchParentSize(),
          )
          Box(
            modifier = Modifier
              .align(Alignment.BottomEnd)
              .padding(8.dp)
              .clip(RoundedCornerShape(999.dp))
              .background(Color.Black.copy(alpha = 0.62f))
              .padding(horizontal = 8.dp, vertical = 3.dp),
          ) {
            Text(
              text = "${index + 1}/${imageUrls.size}",
              style = MaterialTheme.typography.labelSmall,
              color = Color.White,
              fontWeight = FontWeight.SemiBold,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun CountdownStrip(targetMs: Long?) {
  if (targetMs == null) return
  var remaining by remember(targetMs) { mutableStateOf(formatCountdownRemaining(targetMs)) }

  LaunchedEffect(targetMs) {
    while (true) {
      val next = formatCountdownRemaining(targetMs)
      remaining = next
      if (next == null) break
      delay(1_000L)
    }
  }

  Surface(
    shape = RoundedCornerShape(16.dp),
    color = CrimsonSurfaceLow,
    modifier = Modifier
      .fillMaxWidth()
      .border(1.dp, GoldAccent.copy(alpha = 0.35f), RoundedCornerShape(16.dp)),
  ) {
    val parts: CountdownParts? = remaining
    if (parts == null) {
      Row(
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
      ) {
        Icon(Icons.Rounded.Timer, contentDescription = null, tint = LiveGreen, modifier = Modifier.size(18.dp))
        Text(
          text = stringResource(R.string.panel_countdown_ended),
          style = MaterialTheme.typography.labelLarge,
          color = LiveGreen,
          fontWeight = FontWeight.Bold,
        )
      }
    } else {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        CountdownCell(value = parts.days, label = "DÍAS")
        CountdownSeparator()
        CountdownCell(value = parts.hours, label = "HRS")
        CountdownSeparator()
        CountdownCell(value = parts.minutes, label = "MIN")
        CountdownSeparator()
        CountdownCell(value = parts.seconds, label = "SEG")
      }
    }
  }
}

@Composable
private fun CountdownSeparator() {
  Text(
    text = ":",
    style = MaterialTheme.typography.titleMedium,
    fontWeight = FontWeight.Bold,
    color = GoldAccent.copy(alpha = 0.55f),
    modifier = Modifier.padding(bottom = 12.dp),
  )
}

@Composable
private fun CountdownCell(value: Long, label: String) {
  Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Text(
      text = value.toString().padStart(2, '0'),
      style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
      fontWeight = FontWeight.ExtraBold,
      color = GoldAccent,
    )
    Text(
      text = label,
      fontSize = 9.sp,
      fontWeight = FontWeight.SemiBold,
      letterSpacing = 0.6.sp,
      color = RoseTextSecondary,
    )
  }
}

@Composable
private fun InteractivePanelSections(
  message: PanelMessage,
  compact: Boolean,
  onDismiss: () -> Unit,
  onNavigateDeepLink: (String, String) -> Unit,
) {
  val context = LocalContext.current
  var selectedOption by remember(message.id) { mutableStateOf<String?>(null) }
  var selectedStars by remember(message.id) { mutableIntStateOf(0) }
  var replyText by remember(message.id) { mutableStateOf("") }
  var replySent by remember(message.id) { mutableStateOf(false) }

  if (message.hasPoll) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(18.dp))
        .background(CrimsonSurfaceLow)
        .border(1.dp, CrimsonBorderBright.copy(alpha = 0.7f), RoundedCornerShape(18.dp))
        .padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      if (message.encuestaPregunta.isNotBlank()) {
        Text(
          text = message.encuestaPregunta,
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.SemiBold,
          color = Color.White,
        )
      }
      message.opciones.forEachIndexed { idx, option ->
        val isChosen = selectedOption == option
        val canVote = selectedOption == null
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(14.dp))
            .background(
              if (isChosen) CrimsonPrimary.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.04f),
            )
            .border(
              width = if (isChosen) 1.5.dp else 1.dp,
              color = if (isChosen) CrimsonPrimary else CrimsonBorder,
              shape = RoundedCornerShape(14.dp),
            )
            .clickable(enabled = canVote) {
              selectedOption = option
              PanelMessagingManager.submitPollVote(context, message, option)
              Toast.makeText(
                context,
                context.getString(R.string.panel_thanks_feedback),
                Toast.LENGTH_SHORT,
              ).show()
            }
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag("in_app_poll_option_${idx + 1}"),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Text(
            text = option,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (isChosen) FontWeight.Bold else FontWeight.Medium,
            color = if (isChosen) Color.White else RoseText,
            modifier = Modifier.weight(1f),
          )
          if (isChosen) {
            Icon(
              imageVector = Icons.Rounded.CheckCircle,
              contentDescription = null,
              tint = LiveGreen,
              modifier = Modifier.size(20.dp),
            )
          } else {
            Box(
              modifier = Modifier
                .size(18.dp)
                .clip(CircleShape)
                .border(1.5.dp, RoseTextSecondary.copy(alpha = 0.55f), CircleShape),
            )
          }
        }
      }
    }
  }

  if (message.pedirEstrellas) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(18.dp))
        .background(CrimsonSurfaceLow)
        .border(1.dp, CrimsonBorder, RoundedCornerShape(18.dp))
        .padding(horizontal = 14.dp, vertical = 12.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Text(
        text = if (selectedStars > 0) {
          stringResource(R.string.panel_thanks_feedback)
        } else {
          stringResource(R.string.panel_rate_prompt)
        },
        style = MaterialTheme.typography.labelLarge,
        color = if (selectedStars > 0) LiveGreen else RoseText,
      )
      Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (star in 1..5) {
          IconButton(
            onClick = {
              selectedStars = star
              PanelMessagingManager.submitStarRating(context, message, star)
              Toast.makeText(
                context,
                context.getString(R.string.panel_thanks_feedback),
                Toast.LENGTH_SHORT,
              ).show()
            },
            modifier = Modifier
              .minimumInteractiveComponentSize()
              .testTag("in_app_star_$star"),
          ) {
            Icon(
              imageVector = if (star <= selectedStars) Icons.Rounded.Star else Icons.Rounded.StarBorder,
              contentDescription = "$star",
              tint = if (star <= selectedStars) GoldAccent else RoseTextSecondary,
              modifier = Modifier.size(30.dp),
            )
          }
        }
      }
    }
  }

  if (message.permitirRespuesta) {
    if (replySent) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .clip(RoundedCornerShape(14.dp))
          .background(LiveGreen.copy(alpha = 0.14f))
          .border(1.dp, LiveGreen.copy(alpha = 0.40f), RoundedCornerShape(14.dp))
          .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = LiveGreen, modifier = Modifier.size(18.dp))
        Text(
          text = stringResource(R.string.panel_reply_sent),
          style = MaterialTheme.typography.labelLarge,
          color = LiveGreen,
          fontWeight = FontWeight.SemiBold,
        )
      }
    } else {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedTextField(
          value = replyText,
          onValueChange = { replyText = it },
          placeholder = { Text(stringResource(R.string.panel_reply_hint), color = RoseTextSecondary) },
          singleLine = true,
          shape = RoundedCornerShape(999.dp),
          colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = CrimsonPrimary,
            unfocusedBorderColor = CrimsonBorderBright,
            focusedContainerColor = CrimsonSurfaceLow,
            unfocusedContainerColor = CrimsonSurfaceLow,
            focusedTextColor = Color.White,
            unfocusedTextColor = RoseText,
          ),
          modifier = Modifier
            .weight(1f)
            .testTag("in_app_reply_input"),
        )
        val canSend = replyText.isNotBlank()
        Box(
          modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(
              if (canSend) {
                Brush.linearGradient(colors = listOf(CrimsonPrimary, CrimsonDeep))
              } else {
                Brush.linearGradient(colors = listOf(CrimsonSurfaceHighest, CrimsonSurfaceLow))
              },
            )
            .border(1.dp, if (canSend) CrimsonPrimary else CrimsonBorder, CircleShape)
            .clickable(enabled = canSend) {
              PanelMessagingManager.submitTextReply(context, message.id, replyText)
              replySent = true
              Toast.makeText(
                context,
                context.getString(R.string.panel_reply_sent),
                Toast.LENGTH_SHORT,
              ).show()
            }
            .testTag("in_app_reply_send"),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Rounded.Send,
            contentDescription = stringResource(R.string.panel_reply_send),
            tint = if (canSend) Color.White else RoseTextSecondary.copy(alpha = 0.5f),
            modifier = Modifier.size(20.dp),
          )
        }
      }
    }
  }

  val actions = remember(message) {
    val deduped = resolveUniquePanelActions(message)
    if (compact) deduped.take(2) else deduped
  }

  if (actions.isNotEmpty()) {
    PanelActionGrid(
      actions = actions,
      messageTitle = message.titulo,
      compact = compact,
      onDeepLink = { screen, paramId ->
        onNavigateDeepLink(screen, paramId)
        onDismiss()
      },
    )
  }
}

@Composable
private fun PanelActionGrid(
  actions: List<PanelActionItem>,
  messageTitle: String,
  compact: Boolean,
  onDeepLink: (String, String) -> Unit,
) {
  Column(
    modifier = Modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    val startIndex = if (actions.size % 2 == 1) {
      PanelActionPillButton(
        item = actions.first(),
        messageTitle = messageTitle,
        compact = compact,
        modifier = Modifier.fillMaxWidth(),
        onDeepLink = onDeepLink,
      )
      1
    } else {
      0
    }

    var idx = startIndex
    while (idx < actions.size) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        PanelActionPillButton(
          item = actions[idx],
          messageTitle = messageTitle,
          compact = compact,
          modifier = Modifier.weight(1f),
          onDeepLink = onDeepLink,
        )
        if (idx + 1 < actions.size) {
          PanelActionPillButton(
            item = actions[idx + 1],
            messageTitle = messageTitle,
            compact = compact,
            modifier = Modifier.weight(1f),
            onDeepLink = onDeepLink,
          )
        }
      }
      idx += 2
    }
  }
}

@Composable
private fun PanelActionPillButton(
  item: PanelActionItem,
  messageTitle: String,
  compact: Boolean,
  modifier: Modifier = Modifier,
  onDeepLink: (String, String) -> Unit,
) {
  val context = LocalContext.current
  var copiedRecently by remember(item.target) { mutableStateOf(false) }

  LaunchedEffect(copiedRecently) {
    if (copiedRecently) {
      delay(2_000L)
      copiedRecently = false
    }
  }

  val lowerTarget = item.target.lowercase()
  val isFacebook = item.kind == PanelActionKind.WEB_LINK &&
    (lowerTarget.contains("facebook.com") || lowerTarget.contains("fb.com"))
  val isApklis = item.kind == PanelActionKind.WEB_LINK && lowerTarget.contains("apklis.cu")

  val backgroundBrush = when {
    item.kind == PanelActionKind.DEEP_LINK ->
      Brush.linearGradient(colors = listOf(CrimsonPrimary, CrimsonDeep))
    item.kind == PanelActionKind.WHATSAPP ->
      Brush.linearGradient(colors = listOf(Color(0xFF25D366), Color(0xFF128C7E)))
    item.kind == PanelActionKind.TELEGRAM ->
      Brush.linearGradient(colors = listOf(Color(0xFF2AABEE), Color(0xFF1A8CD8)))
    item.kind == PanelActionKind.PHONE ->
      Brush.linearGradient(colors = listOf(Color(0xFF10B981), Color(0xFF047857)))
    item.kind == PanelActionKind.EMAIL ->
      Brush.linearGradient(colors = listOf(CrimsonDeep, CrimsonMuted))
    isFacebook ->
      Brush.linearGradient(colors = listOf(Color(0xFF1877F2), Color(0xFF0E5FD8)))
    isApklis ->
      Brush.linearGradient(colors = listOf(CrimsonPrimary, CrimsonDeep))
    item.kind == PanelActionKind.COPY_TEXT && copiedRecently ->
      Brush.linearGradient(colors = listOf(Color(0xFF16A34A), Color(0xFF15803D)))
    item.kind == PanelActionKind.COPY_TEXT ->
      Brush.linearGradient(colors = listOf(CrimsonSurfaceHighest, CrimsonSurfaceLow))
    else ->
      Brush.linearGradient(colors = listOf(CrimsonSurfaceHighest, CrimsonSurface))
  }

  val borderColor = when {
    item.kind == PanelActionKind.DEEP_LINK || isApklis -> CrimsonPrimary.copy(alpha = 0.65f)
    item.kind == PanelActionKind.WHATSAPP -> Color(0xFF86EFAC).copy(alpha = 0.45f)
    item.kind == PanelActionKind.TELEGRAM -> Color(0xFF7DD3FC).copy(alpha = 0.45f)
    item.kind == PanelActionKind.PHONE -> Color(0xFF6EE7B7).copy(alpha = 0.45f)
    isFacebook -> Color(0xFF60A5FA).copy(alpha = 0.45f)
    item.kind == PanelActionKind.COPY_TEXT && copiedRecently -> LiveGreen
    else -> CrimsonBorderBright
  }

  val label = when {
    item.kind == PanelActionKind.DEEP_LINK -> stringResource(R.string.panel_open_section)
    item.kind == PanelActionKind.WHATSAPP -> stringResource(R.string.panel_contact_whatsapp)
    item.kind == PanelActionKind.TELEGRAM -> stringResource(R.string.panel_contact_telegram)
    item.kind == PanelActionKind.PHONE -> stringResource(R.string.panel_contact_phone)
    item.kind == PanelActionKind.EMAIL -> stringResource(R.string.panel_send_email)
    isFacebook -> stringResource(R.string.contact_facebook)
    isApklis -> stringResource(R.string.panel_open_apklis)
    item.kind == PanelActionKind.COPY_TEXT && copiedRecently -> stringResource(R.string.panel_copied_short)
    item.kind == PanelActionKind.COPY_TEXT -> stringResource(R.string.panel_copy_text)
    else -> stringResource(R.string.panel_open_link)
  }

  val vPad = if (compact) 9.dp else 12.dp
  Row(
    modifier = modifier
      .minimumInteractiveComponentSize()
      .clip(RoundedCornerShape(999.dp))
      .background(backgroundBrush)
      .border(1.dp, borderColor, RoundedCornerShape(999.dp))
      .clickable {
        when (item.kind) {
          PanelActionKind.DEEP_LINK -> onDeepLink(item.target, item.secondaryParam)
          PanelActionKind.WHATSAPP, PanelActionKind.TELEGRAM, PanelActionKind.WEB_LINK ->
            openExternalUri(context, item.target, Intent.ACTION_VIEW)
          PanelActionKind.PHONE ->
            openExternalUri(context, item.target, Intent.ACTION_DIAL)
          PanelActionKind.EMAIL ->
            openEmailIntent(context, item.secondaryParam.ifBlank { item.target.removePrefix("mailto:") }, messageTitle)
          PanelActionKind.COPY_TEXT -> {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("panel_copy", item.target))
            copiedRecently = true
            Toast.makeText(context, context.getString(R.string.panel_copied_toast), Toast.LENGTH_SHORT).show()
          }
        }
      }
      .padding(horizontal = 14.dp, vertical = vPad)
      .testTag("in_app_action_${item.kind.name.lowercase()}"),
    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    when {
      item.kind == PanelActionKind.WHATSAPP -> WhatsAppBrandIcon(size = 20.dp)
      item.kind == PanelActionKind.TELEGRAM -> TelegramBrandIcon(size = 20.dp)
      item.kind == PanelActionKind.EMAIL -> EmailContactIcon(size = 20.dp)
      isFacebook -> FacebookSocialIcon(size = 20.dp)
      isApklis -> Icon(Icons.Rounded.Download, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
      item.kind == PanelActionKind.DEEP_LINK -> Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
      item.kind == PanelActionKind.PHONE -> Icon(Icons.Rounded.Call, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
      item.kind == PanelActionKind.COPY_TEXT && copiedRecently -> Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
      item.kind == PanelActionKind.COPY_TEXT -> Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = GoldAccent, modifier = Modifier.size(17.dp))
      else -> Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, tint = CrimsonPrimary, modifier = Modifier.size(17.dp))
    }
    Text(
      text = label,
      color = Color.White,
      style = MaterialTheme.typography.labelLarge,
      fontWeight = FontWeight.SemiBold,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
  }
}

@Composable
fun RemoteUpdateDialog(
  config: AppUpdateConfig?,
  onDismissOptional: () -> Unit,
) {
  if (config == null) return
  val context = LocalContext.current

  Dialog(
    onDismissRequest = { if (!config.obligatoria) onDismissOptional() },
    properties = DialogProperties(
      dismissOnBackPress = !config.obligatoria,
      dismissOnClickOutside = !config.obligatoria,
      usePlatformDefaultWidth = false,
    ),
  ) {
    Surface(
      modifier = Modifier
        .padding(horizontal = 22.dp, vertical = 24.dp)
        .widthIn(max = 440.dp)
        .fillMaxWidth()
        .border(1.dp, CrimsonBorderBright, RoundedCornerShape(26.dp))
        .testTag("remote_update_dialog"),
      shape = RoundedCornerShape(26.dp),
      color = CrimsonSurface,
      tonalElevation = 12.dp,
      shadowElevation = 24.dp,
    ) {
      Column(
        modifier = Modifier
          .background(
            Brush.verticalGradient(
              colors = listOf(CrimsonSurfaceHigh, CrimsonSurface, ObsidianBgDeep),
            ),
          )
          .drawBehind {
            drawCircle(
              brush = Brush.radialGradient(
                colors = listOf(CrimsonPrimary.copy(alpha = 0.16f), Color.Transparent),
                center = Offset(size.width * 0.25f, 0f),
                radius = size.width * 0.7f,
              ),
              radius = size.width * 0.7f,
              center = Offset(size.width * 0.25f, 0f),
            )
          }
          .padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Box(
            modifier = Modifier
              .size(46.dp)
              .clip(CircleShape)
              .background(CrimsonPrimary.copy(alpha = 0.16f))
              .border(1.dp, CrimsonPrimary.copy(alpha = 0.48f), CircleShape),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = Icons.Rounded.SystemUpdate,
              contentDescription = null,
              tint = CrimsonPrimary,
              modifier = Modifier.size(24.dp),
            )
          }
          Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
          ) {
            Text(
              text = stringResource(R.string.update_dialog_title),
              style = MaterialTheme.typography.titleLarge,
              fontWeight = FontWeight.Bold,
              color = Color.White,
            )
            Box(
              modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(GoldAccent.copy(alpha = 0.16f))
                .padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
              Text(
                text = "v${config.versionCode}",
                style = MaterialTheme.typography.labelSmall,
                color = GoldAccent,
                fontWeight = FontWeight.Bold,
              )
            }
          }
        }

        if (config.notas.isNotBlank()) {
          Box(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(16.dp))
              .background(CrimsonSurfaceLow)
              .border(1.dp, CrimsonBorder, RoundedCornerShape(16.dp))
              .padding(14.dp),
          ) {
            Text(
              text = config.notas,
              style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp),
              color = RoseText,
            )
          }
        }

        if (config.obligatoria) {
          Text(
            text = stringResource(R.string.update_dialog_mandatory_note),
            style = MaterialTheme.typography.bodySmall,
            color = CrimsonPrimary,
            fontWeight = FontWeight.Medium,
          )
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.End,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          if (!config.obligatoria) {
            TextButton(
              onClick = onDismissOptional,
              modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("remote_update_later_button"),
            ) {
              Text(stringResource(R.string.update_dialog_later), color = RoseTextSecondary)
            }
            Spacer(Modifier.width(8.dp))
          }

          Row(
            modifier = Modifier
              .then(if (config.obligatoria) Modifier.fillMaxWidth() else Modifier)
              .minimumInteractiveComponentSize()
              .clip(RoundedCornerShape(999.dp))
              .background(Brush.linearGradient(colors = listOf(CrimsonPrimary, CrimsonDeep)))
              .border(1.dp, CrimsonPrimary.copy(alpha = 0.65f), RoundedCornerShape(999.dp))
              .clickable { openExternalUri(context, config.apklisUrl) }
              .padding(horizontal = 20.dp, vertical = 12.dp)
              .testTag("remote_update_action_button"),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(Icons.Rounded.Download, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            Text(
              text = stringResource(R.string.update_dialog_button),
              color = Color.White,
              style = MaterialTheme.typography.labelLarge,
              fontWeight = FontWeight.Bold,
            )
          }
        }
      }
    }
  }
}

private fun openExternalUri(
  context: Context,
  rawUri: String,
  action: String = Intent.ACTION_VIEW,
) {
  runCatching {
    val intent = Intent(action, Uri.parse(rawUri)).apply {
      flags = Intent.FLAG_ACTIVITY_NEW_TASK
    }
    context.startActivity(intent)
  }
}

private fun openEmailIntent(context: Context, correo: String, subject: String) {
  runCatching {
    val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$correo")).apply {
      putExtra(Intent.EXTRA_SUBJECT, subject)
      flags = Intent.FLAG_ACTIVITY_NEW_TASK
    }
    context.startActivity(intent)
  }
}
