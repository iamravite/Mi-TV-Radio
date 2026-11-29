package cu.mtw.raat.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cu.mtw.raat.BuildConfig
import cu.mtw.raat.R
import cu.mtw.raat.ui.theme.CrimsonBorder
import cu.mtw.raat.ui.theme.CrimsonBorderBright
import cu.mtw.raat.ui.theme.CrimsonDeep
import cu.mtw.raat.ui.theme.CrimsonMuted
import cu.mtw.raat.ui.theme.CrimsonPrimary
import cu.mtw.raat.ui.theme.CrimsonSurface
import cu.mtw.raat.ui.theme.CrimsonSurfaceHigh
import cu.mtw.raat.ui.theme.CrimsonSurfaceLow
import cu.mtw.raat.ui.theme.ObsidianBgDeep
import cu.mtw.raat.ui.theme.RoseText
import cu.mtw.raat.ui.theme.RoseTextSecondary

@Composable
fun AboutDialog(onDismiss: () -> Unit) {
  val context = LocalContext.current

  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(usePlatformDefaultWidth = false),
  ) {
    Surface(
      modifier = Modifier
        .padding(horizontal = 20.dp, vertical = 24.dp)
        .widthIn(max = 460.dp)
        .fillMaxWidth()
        .border(1.dp, CrimsonBorderBright, RoundedCornerShape(24.dp)),
      shape = RoundedCornerShape(24.dp),
      color = CrimsonSurface,
      tonalElevation = 8.dp,
    ) {
      Column(
        modifier = Modifier
          .background(
            Brush.verticalGradient(
              colors = listOf(CrimsonSurfaceHigh, CrimsonSurface, CrimsonSurfaceLow),
            )
          )
          .verticalScroll(rememberScrollState())
          .padding(22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Box(modifier = Modifier.fillMaxWidth()) {
          Text(
            text = stringResource(R.string.about_title),
            style = MaterialTheme.typography.titleLarge,
            color = CrimsonPrimary,
            modifier = Modifier.align(Alignment.Center),
          )
          IconButton(
            onClick = onDismiss,
            modifier = Modifier
              .align(Alignment.CenterEnd)
              .minimumInteractiveComponentSize()
              .clip(CircleShape)
              .background(Color.White.copy(alpha = 0.08f))
              .testTag("about_close_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Close,
              contentDescription = stringResource(R.string.close),
              tint = Color.White,
            )
          }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Stylized author emblem with CL8RAV callsign badge
        Box(
          modifier = Modifier
            .size(92.dp)
            .clip(CircleShape)
            .background(
              Brush.radialGradient(
                colors = listOf(CrimsonDeep.copy(alpha = 0.45f), ObsidianBgDeep),
              )
            )
            .border(2.5.dp, CrimsonDeep, CircleShape),
          contentAlignment = Alignment.Center,
        ) {
          Column(horizontalAlignment = Alignment.CenterHorizontally) {
            MiTvBrandIcon(size = 34.dp, tint = CrimsonPrimary)
            Spacer(modifier = Modifier.height(2.dp))
            Text(
              text = "CL8RAV",
              color = RoseText,
              fontSize = 11.sp,
              fontWeight = FontWeight.ExtraBold,
              letterSpacing = 1.1.sp,
            )
          }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Text(
          text = stringResource(R.string.author_name),
          style = MaterialTheme.typography.titleMedium,
          color = CrimsonPrimary,
          fontWeight = FontWeight.Bold,
          textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
          text = stringResource(R.string.author_title),
          style = MaterialTheme.typography.bodyMedium,
          fontStyle = FontStyle.Italic,
          color = RoseTextSecondary,
          textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(14.dp))

        Column(
          modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CrimsonDeep.copy(alpha = 0.10f))
            .border(1.dp, CrimsonDeep.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
            .padding(14.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Text(
            text = stringResource(R.string.disclaimer_p1),
            style = MaterialTheme.typography.bodyMedium,
            color = RoseText,
          )
          Text(
            text = stringResource(R.string.disclaimer_p2),
            style = MaterialTheme.typography.bodySmall,
            color = RoseText.copy(alpha = 0.88f),
          )
          Text(
            text = stringResource(R.string.disclaimer_p3),
            style = MaterialTheme.typography.bodySmall,
            color = RoseTextSecondary,
          )
        }

        Spacer(modifier = Modifier.height(18.dp))

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        ) {
          Row(
            modifier = Modifier
              .weight(1f)
              .minimumInteractiveComponentSize()
              .clip(RoundedCornerShape(999.dp))
              .background(
                Brush.linearGradient(colors = listOf(CrimsonDeep, CrimsonMuted)),
              )
              .border(1.dp, CrimsonBorder, RoundedCornerShape(999.dp))
              .clickable {
                runCatching {
                  val intent = Intent(Intent.ACTION_SENDTO).apply {
                    data = Uri.parse("mailto:cl8rav@gmail.com")
                    putExtra(Intent.EXTRA_SUBJECT, "Mi TV (${BuildConfig.VERSION_NAME})")
                  }
                  context.startActivity(intent)
                }
              }
              .padding(horizontal = 14.dp, vertical = 12.dp)
              .testTag("about_email_button"),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            EmailContactIcon(size = 18.dp, tint = Color.White)
            Text(
              text = stringResource(R.string.contact_email),
              color = Color.White,
              style = MaterialTheme.typography.labelLarge,
            )
          }

          Row(
            modifier = Modifier
              .weight(1f)
              .minimumInteractiveComponentSize()
              .clip(RoundedCornerShape(999.dp))
              .background(
                Brush.linearGradient(colors = listOf(Color(0xFFB91C1C), Color(0xFF7F1D1D))),
              )
              .border(1.dp, CrimsonBorder, RoundedCornerShape(999.dp))
              .clickable {
                runCatching {
                  val intent = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://youtube.com/@cl8rav"),
                  )
                  context.startActivity(intent)
                }
              }
              .padding(horizontal = 14.dp, vertical = 12.dp)
              .testTag("about_youtube_button"),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            YouTubeSocialIcon(
              size = 20.dp,
              badgeColor = Color.White,
              playColor = Color(0xFFB91C1C),
            )
            Text(
              text = stringResource(R.string.contact_youtube),
              color = Color.White,
              style = MaterialTheme.typography.labelLarge,
            )
          }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Text(
          text = "Versión ${BuildConfig.VERSION_NAME} • cu.mtw.raat",
          style = MaterialTheme.typography.labelSmall,
          color = RoseTextSecondary.copy(alpha = 0.7f),
        )
      }
    }
  }
}
