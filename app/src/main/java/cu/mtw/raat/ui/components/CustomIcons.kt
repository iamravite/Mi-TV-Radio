package cu.mtw.raat.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cu.mtw.raat.ui.theme.CrimsonPrimary

/**
 * Custom-drawn TV + Play outline mark matching the Mi TV brand emblem.
 */
@Composable
fun MiTvBrandIcon(
  modifier: Modifier = Modifier,
  size: Dp = 28.dp,
  tint: Color = MaterialTheme.colorScheme.primary,
) {
  Canvas(
    modifier = modifier
      .size(size)
      .semantics { contentDescription = "Mi TV" }
  ) {
    val w = this.size.width
    val h = this.size.height
    val strokeW = w * 0.085f

    // Outer screen frame
    drawRoundRect(
      color = tint,
      topLeft = Offset(w * 0.08f, h * 0.14f),
      size = Size(w * 0.84f, h * 0.56f),
      cornerRadius = CornerRadius(w * 0.14f, w * 0.14f),
      style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )

    // Diagonal screen glare lines
    drawLine(
      color = tint,
      start = Offset(w * 0.22f, h * 0.34f),
      end = Offset(w * 0.30f, h * 0.26f),
      strokeWidth = strokeW * 0.78f,
      cap = StrokeCap.Round,
    )
    drawLine(
      color = tint,
      start = Offset(w * 0.22f, h * 0.44f),
      end = Offset(w * 0.35f, h * 0.31f),
      strokeWidth = strokeW * 0.78f,
      cap = StrokeCap.Round,
    )

    // Center play triangle
    val playPath = Path().apply {
      moveTo(w * 0.44f, h * 0.31f)
      lineTo(w * 0.63f, h * 0.42f)
      lineTo(w * 0.44f, h * 0.53f)
      close()
    }
    drawPath(
      path = playPath,
      color = tint,
      style = Stroke(width = strokeW * 0.9f, join = StrokeJoin.Round, cap = StrokeCap.Round),
    )

    // Stand neck and base
    drawLine(
      color = tint,
      start = Offset(w * 0.50f, h * 0.70f),
      end = Offset(w * 0.50f, h * 0.83f),
      strokeWidth = strokeW,
      cap = StrokeCap.Round,
    )
    drawLine(
      color = tint,
      start = Offset(w * 0.30f, h * 0.85f),
      end = Offset(w * 0.70f, h * 0.85f),
      strokeWidth = strokeW,
      cap = StrokeCap.Round,
    )
  }
}

/**
 * Custom bespoke Email envelope icon for the About contact button.
 */
@Composable
fun EmailContactIcon(
  modifier: Modifier = Modifier,
  size: Dp = 18.dp,
  tint: Color = Color.White,
) {
  Canvas(modifier = modifier.size(size)) {
    val w = this.size.width
    val h = this.size.height
    val strokeW = w * 0.10f

    drawRoundRect(
      color = tint,
      topLeft = Offset(w * 0.08f, h * 0.18f),
      size = Size(w * 0.84f, h * 0.64f),
      cornerRadius = CornerRadius(w * 0.14f, w * 0.14f),
      style = Stroke(width = strokeW, join = StrokeJoin.Round),
    )

    val flapPath = Path().apply {
      moveTo(w * 0.12f, h * 0.24f)
      lineTo(w * 0.50f, h * 0.54f)
      lineTo(w * 0.88f, h * 0.24f)
    }
    drawPath(
      path = flapPath,
      color = tint,
      style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
  }
}

/**
 * Custom bespoke YouTube rounded-rectangle play logo icon for the About social button.
 */
@Composable
fun YouTubeSocialIcon(
  modifier: Modifier = Modifier,
  size: Dp = 20.dp,
  badgeColor: Color = Color.White,
  playColor: Color = Color(0xFFB91C1C),
) {
  Canvas(modifier = modifier.size(size)) {
    val w = this.size.width
    val h = this.size.height

    drawRoundRect(
      color = badgeColor,
      topLeft = Offset(w * 0.05f, h * 0.18f),
      size = Size(w * 0.90f, h * 0.64f),
      cornerRadius = CornerRadius(w * 0.20f, w * 0.20f),
    )

    val playPath = Path().apply {
      moveTo(w * 0.42f, h * 0.34f)
      lineTo(w * 0.67f, h * 0.50f)
      lineTo(w * 0.42f, h * 0.66f)
      close()
    }
    drawPath(path = playPath, color = playColor)
  }
}

@Composable
fun LivePulseBadge(
  modifier: Modifier = Modifier,
  label: String = "EN VIVO",
  compact: Boolean = false,
) {
  val transition = rememberInfiniteTransition(label = "live_pulse")
  val alpha by transition.animateFloat(
    initialValue = 1f,
    targetValue = 0.3f,
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = 850),
      repeatMode = RepeatMode.Reverse,
    ),
    label = "dot_alpha",
  )

  Row(
    modifier = modifier
      .clip(RoundedCornerShape(999.dp))
      .background(CrimsonPrimary.copy(alpha = 0.16f))
      .border(1.dp, CrimsonPrimary.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
      .padding(horizontal = if (compact) 7.dp else 9.dp, vertical = if (compact) 3.dp else 4.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(5.dp),
  ) {
    Box(
      modifier = Modifier
        .size(if (compact) 6.dp else 7.dp)
        .clip(CircleShape)
        .background(CrimsonPrimary.copy(alpha = alpha)),
    )
    Text(
      text = label,
      color = CrimsonPrimary,
      fontSize = if (compact) 9.sp else 10.sp,
      fontWeight = FontWeight.ExtraBold,
      letterSpacing = 0.9.sp,
    )
  }
}
