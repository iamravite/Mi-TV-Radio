package cu.mtw.raat.ui.components

import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cu.mtw.raat.BuildConfig
import cu.mtw.raat.R
import cu.mtw.raat.ui.theme.CrimsonBorderBright
import cu.mtw.raat.ui.theme.CrimsonDeep
import cu.mtw.raat.ui.theme.CrimsonPrimary
import cu.mtw.raat.ui.theme.CrimsonSurface
import cu.mtw.raat.ui.theme.CrimsonSurfaceHigh
import cu.mtw.raat.ui.theme.CrimsonSurfaceLow
import cu.mtw.raat.ui.theme.FocusRingWhite
import cu.mtw.raat.ui.theme.RoseText
import cu.mtw.raat.ui.theme.RoseTextSecondary

@Composable
fun FireTvAboutDialog(onDismiss: () -> Unit) {
  val closeFocusRequester = remember { FocusRequester() }
  var closeFocused by remember { mutableStateOf(false) }

  LaunchedEffect(Unit) {
    runCatching { closeFocusRequester.requestFocus() }
  }

  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(usePlatformDefaultWidth = false),
  ) {
    Surface(
      modifier = Modifier
        .padding(horizontal = 48.dp, vertical = 24.dp)
        .widthIn(max = 580.dp)
        .fillMaxWidth()
        .border(1.5.dp, CrimsonBorderBright, RoundedCornerShape(24.dp)),
      shape = RoundedCornerShape(24.dp),
      color = CrimsonSurface,
      tonalElevation = 10.dp,
    ) {
      Column(
        modifier = Modifier
          .background(
            Brush.verticalGradient(
              colors = listOf(CrimsonSurfaceHigh, CrimsonSurface, CrimsonSurfaceLow),
            )
          )
          .verticalScroll(rememberScrollState())
          .padding(horizontal = 28.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Box(modifier = Modifier.fillMaxWidth()) {
          Text(
            text = stringResource(R.string.about_title),
            style = MaterialTheme.typography.titleLarge,
            color = CrimsonPrimary,
            modifier = Modifier.align(Alignment.Center),
          )

          val closeScale by animateFloatAsState(
            targetValue = if (closeFocused) 1.12f else 1f,
            label = "close_scale",
          )
          Box(
            modifier = Modifier
              .align(Alignment.CenterEnd)
              .scale(closeScale)
              .size(48.dp)
              .clip(CircleShape)
              .background(
                if (closeFocused) CrimsonPrimary else Color.White.copy(alpha = 0.12f),
              )
              .border(
                width = if (closeFocused) 2.5.dp else 1.dp,
                color = if (closeFocused) FocusRingWhite else Color.White.copy(alpha = 0.25f),
                shape = CircleShape,
              )
              .focusRequester(closeFocusRequester)
              .onFocusChanged { closeFocused = it.isFocused }
              .focusable()
              .clickable(onClick = onDismiss)
              .testTag("about_close_button"),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = Icons.Rounded.Close,
              contentDescription = stringResource(R.string.close),
              tint = Color.White,
            )
          }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
          Box(
            modifier = Modifier
              .size(104.dp)
              .clip(CircleShape)
              .border(
                width = 3.dp,
                brush = Brush.linearGradient(colors = listOf(CrimsonPrimary, CrimsonDeep)),
                shape = CircleShape,
              ),
            contentAlignment = Alignment.Center,
          ) {
            Image(
              painter = painterResource(id = R.drawable.dev_avatar),
              contentDescription = stringResource(R.string.author_photo_desc),
              contentScale = ContentScale.Crop,
              modifier = Modifier.fillMaxSize(),
            )
          }

          Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Text(
              text = stringResource(R.string.author_name),
              style = MaterialTheme.typography.titleMedium,
              color = CrimsonPrimary,
              fontWeight = FontWeight.Bold,
            )
            Text(
              text = stringResource(R.string.author_title),
              style = MaterialTheme.typography.bodyMedium,
              fontStyle = FontStyle.Italic,
              color = RoseTextSecondary,
            )
            Text(
              text = "Versión ${BuildConfig.VERSION_NAME}",
              style = MaterialTheme.typography.labelMedium,
              color = RoseText.copy(alpha = 0.78f),
            )
          }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Column(
          modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CrimsonDeep.copy(alpha = 0.12f))
            .border(1.dp, CrimsonDeep.copy(alpha = 0.30f), RoundedCornerShape(14.dp))
            .padding(14.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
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
      }
    }
  }
}
