package cu.mtw.raat.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.ImageLoader
import coil.compose.AsyncImage
import cu.mtw.raat.R
import cu.mtw.raat.notifications.AppUpdateConfig
import cu.mtw.raat.notifications.ContactType
import cu.mtw.raat.notifications.CountdownParts
import cu.mtw.raat.notifications.InAppStyle
import cu.mtw.raat.notifications.PanelMessage
import cu.mtw.raat.notifications.PanelMessagingManager
import cu.mtw.raat.notifications.formatCountdownRemaining
import cu.mtw.raat.notifications.resolveContactUri
import cu.mtw.raat.ui.theme.CrimsonBorder
import cu.mtw.raat.ui.theme.CrimsonBorderBright
import cu.mtw.raat.ui.theme.CrimsonDeep
import cu.mtw.raat.ui.theme.CrimsonPrimary
import cu.mtw.raat.ui.theme.CrimsonSurface
import cu.mtw.raat.ui.theme.CrimsonSurfaceHigh
import cu.mtw.raat.ui.theme.CrimsonSurfaceLow
import cu.mtw.raat.ui.theme.GoldAccent
import cu.mtw.raat.ui.theme.LiveGreen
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
          .widthIn(max = 480.dp)
          .fillMaxWidth()
          .border(1.dp, CrimsonBorderBright, RoundedCornerShape(24.dp))
          .testTag("in_app_modal_card"),
        shape = RoundedCornerShape(24.dp),
        color = CrimsonSurface,
        tonalElevation = 10.dp,
      ) {
        Column(
          modifier = Modifier
            .background(
              Brush.verticalGradient(
                colors = listOf(CrimsonSurfaceHigh, CrimsonSurface, CrimsonSurfaceLow),
              ),
            )
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
          verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
          ModalHeader(title = message.titulo, onDismiss = onDismiss)
          MessageMediaGallery(imageUrls = message.imageUrls, imageLoader = imageLoader)

          if (message.cuerpo.isNotBlank()) {
            Text(
              text = message.cuerpo,
              style = MaterialTheme.typography.bodyMedium,
              color = RoseText,
            )
          }

          CountdownStrip(targetMs = message.countdownTimestampMs)

          InteractivePanelSections(
            message = message,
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
    enter = fadeIn() + slideInVertically { -it },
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
          .border(1.dp, CrimsonBorderBright, RoundedCornerShape(20.dp))
          .testTag("in_app_top_banner"),
        shape = RoundedCornerShape(20.dp),
        color = CrimsonSurfaceHigh,
        shadowElevation = 14.dp,
      ) {
        Column(
          modifier = Modifier.padding(14.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            if (message.imageUrls.isNotEmpty()) {
              AsyncImage(
                model = message.imageUrls.first(),
                imageLoader = imageLoader,
                contentDescription = message.titulo,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                  .size(46.dp)
                  .clip(RoundedCornerShape(10.dp)),
              )
            } else {
              Box(
                modifier = Modifier
                  .size(40.dp)
                  .clip(CircleShape)
                  .background(CrimsonPrimary.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
              ) {
                Icon(
                  imageVector = Icons.Rounded.NotificationsActive,
                  contentDescription = null,
                  tint = CrimsonPrimary,
                )
              }
            }

            Column(modifier = Modifier.weight(1f)) {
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
                .testTag("in_app_banner_close"),
            ) {
              Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.close),
                tint = RoseTextSecondary,
              )
            }
          }

          CountdownStrip(targetMs = message.countdownTimestampMs)

          InteractivePanelSections(
            message = message,
            onDismiss = onDismiss,
            onNavigateDeepLink = onNavigateDeepLink,
          )
        }
      }
    }
  }
}

@Composable
private fun ModalHeader(title: String, onDismiss: () -> Unit) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Box(
      modifier = Modifier
        .size(38.dp)
        .clip(CircleShape)
        .background(CrimsonPrimary.copy(alpha = 0.16f))
        .border(1.dp, CrimsonPrimary.copy(alpha = 0.4f), CircleShape),
      contentAlignment = Alignment.Center,
    ) {
      Icon(
        imageVector = Icons.Rounded.NotificationsActive,
        contentDescription = null,
        tint = CrimsonPrimary,
        modifier = Modifier.size(20.dp),
      )
    }

    Text(
      text = title,
      style = MaterialTheme.typography.titleLarge,
      fontWeight = FontWeight.Bold,
      color = Color.White,
      modifier = Modifier.weight(1f),
    )

    IconButton(
      onClick = onDismiss,
      modifier = Modifier
        .minimumInteractiveComponentSize()
        .clip(CircleShape)
        .background(Color.White.copy(alpha = 0.08f))
        .testTag("in_app_close_button"),
    ) {
      Icon(
        imageVector = Icons.Rounded.Close,
        contentDescription = stringResource(R.string.close),
        tint = Color.White,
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
        .clip(RoundedCornerShape(16.dp))
        .border(1.dp, CrimsonBorder, RoundedCornerShape(16.dp)),
    )
  } else {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      imageUrls.forEach { url ->
        AsyncImage(
          model = url,
          imageLoader = imageLoader,
          contentDescription = null,
          contentScale = ContentScale.Crop,
          modifier = Modifier
            .width(240.dp)
            .height(165.dp)
            .clip(RoundedCornerShape(14.dp))
            .border(1.dp, CrimsonBorder, RoundedCornerShape(14.dp)),
        )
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
    shape = RoundedCornerShape(14.dp),
    color = CrimsonDeep.copy(alpha = 0.16f),
    modifier = Modifier
      .fillMaxWidth()
      .border(1.dp, CrimsonPrimary.copy(alpha = 0.35f), RoundedCornerShape(14.dp)),
  ) {
    val parts: CountdownParts? = remaining
    if (parts == null) {
      Row(
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Icon(Icons.Rounded.Timer, contentDescription = null, tint = LiveGreen)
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
        CountdownCell(value = parts.days, label = "D")
        CountdownCell(value = parts.hours, label = "H")
        CountdownCell(value = parts.minutes, label = "M")
        CountdownCell(value = parts.seconds, label = "S")
      }
    }
  }
}

@Composable
private fun CountdownCell(value: Long, label: String) {
  Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Text(
      text = value.toString().padStart(2, '0'),
      style = MaterialTheme.typography.titleMedium,
      fontWeight = FontWeight.ExtraBold,
      color = GoldAccent,
    )
    Text(
      text = label,
      style = MaterialTheme.typography.labelSmall,
      color = RoseTextSecondary,
    )
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InteractivePanelSections(
  message: PanelMessage,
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
        .clip(RoundedCornerShape(16.dp))
        .background(CrimsonSurfaceLow)
        .border(1.dp, CrimsonBorder, RoundedCornerShape(16.dp))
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
        OutlinedButton(
          onClick = {
            if (selectedOption == null) {
              selectedOption = option
              PanelMessagingManager.submitPollVote(context, message, option)
              Toast.makeText(
                context,
                context.getString(R.string.panel_thanks_feedback),
                Toast.LENGTH_SHORT,
              ).show()
            }
          },
          modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .testTag("in_app_poll_option_${idx + 1}"),
          colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (isChosen) CrimsonPrimary.copy(alpha = 0.22f) else Color.Transparent,
            contentColor = if (isChosen) Color.White else RoseText,
          ),
        ) {
          Text(text = option, modifier = Modifier.weight(1f))
          if (isChosen) {
            Text(text = "✓", fontWeight = FontWeight.Bold, color = LiveGreen)
          }
        }
      }
    }
  }

  if (message.pedirEstrellas) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(16.dp))
        .background(CrimsonSurfaceLow)
        .border(1.dp, CrimsonBorder, RoundedCornerShape(16.dp))
        .padding(14.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(8.dp),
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
      Text(
        text = stringResource(R.string.panel_reply_sent),
        style = MaterialTheme.typography.labelLarge,
        color = LiveGreen,
      )
    } else {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedTextField(
          value = replyText,
          onValueChange = { replyText = it },
          placeholder = { Text(stringResource(R.string.panel_reply_hint)) },
          singleLine = true,
          colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = CrimsonPrimary,
            unfocusedBorderColor = CrimsonBorderBright,
            focusedTextColor = Color.White,
            unfocusedTextColor = RoseText,
          ),
          modifier = Modifier
            .weight(1f)
            .testTag("in_app_reply_input"),
        )
        FilledTonalButton(
          onClick = {
            if (replyText.isNotBlank()) {
              PanelMessagingManager.submitTextReply(context, message.id, replyText)
              replySent = true
              Toast.makeText(
                context,
                context.getString(R.string.panel_reply_sent),
                Toast.LENGTH_SHORT,
              ).show()
            }
          },
          enabled = replyText.isNotBlank(),
          modifier = Modifier
            .minimumInteractiveComponentSize()
            .testTag("in_app_reply_send"),
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Rounded.Send,
            contentDescription = stringResource(R.string.panel_reply_send),
          )
        }
      }
    }
  }

  val contactUri = resolveContactUri(message.contactoDirecto, message.tipoContacto)
  val hasButtons = message.pantallaDestino.isNotBlank() ||
    message.webUrl.isNotBlank() ||
    message.correo.isNotBlank() ||
    contactUri != null ||
    message.textoCopiar.isNotBlank()

  if (hasButtons) {
    FlowRow(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      if (message.pantallaDestino.isNotBlank()) {
        Button(
          onClick = {
            onNavigateDeepLink(message.pantallaDestino, message.parametroId)
            onDismiss()
          },
          colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary),
          modifier = Modifier.minimumInteractiveComponentSize(),
        ) {
          Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text(stringResource(R.string.panel_open_section))
        }
      }

      if (message.webUrl.isNotBlank()) {
        FilledTonalButton(
          onClick = { openExternalUri(context, message.webUrl) },
          modifier = Modifier.minimumInteractiveComponentSize(),
        ) {
          Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text(stringResource(R.string.panel_open_link))
        }
      }

      if (message.correo.isNotBlank()) {
        FilledTonalButton(
          onClick = { openEmailIntent(context, message.correo, message.titulo) },
          modifier = Modifier.minimumInteractiveComponentSize(),
        ) {
          Icon(Icons.Rounded.Email, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text(stringResource(R.string.panel_send_email))
        }
      }

      if (contactUri != null) {
        val label = when (message.tipoContacto) {
          ContactType.WHATSAPP -> stringResource(R.string.panel_contact_whatsapp)
          ContactType.TELEGRAM -> stringResource(R.string.panel_contact_telegram)
          ContactType.PHONE -> stringResource(R.string.panel_contact_phone)
          null -> stringResource(R.string.panel_open_link)
        }
        val icon = if (message.tipoContacto == ContactType.PHONE) Icons.Rounded.Call else Icons.AutoMirrored.Rounded.Chat
        FilledTonalButton(
          onClick = {
            val action = if (message.tipoContacto == ContactType.PHONE) Intent.ACTION_DIAL else Intent.ACTION_VIEW
            openExternalUri(context, contactUri, action)
          },
          modifier = Modifier.minimumInteractiveComponentSize(),
        ) {
          Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text(label)
        }
      }

      if (message.textoCopiar.isNotBlank()) {
        OutlinedButton(
          onClick = {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("panel_copy", message.textoCopiar))
            Toast.makeText(context, context.getString(R.string.panel_copied_toast), Toast.LENGTH_SHORT).show()
          },
          modifier = Modifier.minimumInteractiveComponentSize(),
        ) {
          Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text(stringResource(R.string.panel_copy_text))
        }
      }
    }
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
        .border(1.dp, CrimsonBorderBright, RoundedCornerShape(24.dp))
        .testTag("remote_update_dialog"),
      shape = RoundedCornerShape(24.dp),
      color = CrimsonSurface,
      tonalElevation = 12.dp,
    ) {
      Column(
        modifier = Modifier
          .background(
            Brush.verticalGradient(
              colors = listOf(CrimsonSurfaceHigh, CrimsonSurface, CrimsonSurfaceLow),
            ),
          )
          .padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Box(
            modifier = Modifier
              .size(44.dp)
              .clip(CircleShape)
              .background(CrimsonPrimary.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = Icons.Rounded.SystemUpdate,
              contentDescription = null,
              tint = CrimsonPrimary,
            )
          }
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = stringResource(R.string.update_dialog_title),
              style = MaterialTheme.typography.titleLarge,
              fontWeight = FontWeight.Bold,
              color = Color.White,
            )
            Text(
              text = "Compilación ${config.versionCode}",
              style = MaterialTheme.typography.labelMedium,
              color = GoldAccent,
            )
          }
        }

        if (config.notas.isNotBlank()) {
          Text(
            text = config.notas,
            style = MaterialTheme.typography.bodyMedium,
            color = RoseText,
          )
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

          Button(
            onClick = { openExternalUri(context, config.apklisUrl) },
            colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary),
            modifier = Modifier
              .minimumInteractiveComponentSize()
              .testTag("remote_update_action_button"),
          ) {
            Text(stringResource(R.string.update_dialog_button), color = Color.White)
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
