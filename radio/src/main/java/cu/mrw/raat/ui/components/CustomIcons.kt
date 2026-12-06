package cu.mrw.raat.ui.components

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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import cu.mrw.raat.ui.theme.CrimsonPrimary

/**
 * Custom-drawn retro radio outline mark matching the Mi Radio brand emblem.
 */
@Composable
fun MiRadioBrandIcon(
  modifier: Modifier = Modifier,
  size: Dp = 28.dp,
  tint: Color = MaterialTheme.colorScheme.primary,
) {
  Canvas(
    modifier = modifier
      .size(size)
      .semantics { contentDescription = "Mi Radio" }
  ) {
    val w = this.size.width
    val h = this.size.height
    val strokeW = w * 0.075f

    // Antenna
    drawLine(
      color = tint,
      start = Offset(w * 0.78f, h * 0.28f),
      end = Offset(w * 0.78f, h * 0.11f),
      strokeWidth = strokeW,
      cap = StrokeCap.Round,
    )

    // Radio outer cabinet
    drawRoundRect(
      color = tint,
      topLeft = Offset(w * 0.10f, h * 0.28f),
      size = Size(w * 0.80f, h * 0.56f),
      cornerRadius = CornerRadius(w * 0.10f, w * 0.10f),
      style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )

    // Tuning scale window
    drawRoundRect(
      color = tint,
      topLeft = Offset(w * 0.19f, h * 0.37f),
      size = Size(w * 0.62f, h * 0.12f),
      cornerRadius = CornerRadius(w * 0.03f, w * 0.03f),
      style = Stroke(width = strokeW * 0.85f),
    )

    // Tuning needle inside window
    drawLine(
      color = tint,
      start = Offset(w * 0.64f, h * 0.43f),
      end = Offset(w * 0.64f, h * 0.49f),
      strokeWidth = strokeW * 0.85f,
      cap = StrokeCap.Round,
    )

    // Two small round knobs on left
    drawCircle(
      color = tint,
      radius = w * 0.045f,
      center = Offset(w * 0.23f, h * 0.60f),
      style = Stroke(width = strokeW * 0.8f),
    )
    drawCircle(
      color = tint,
      radius = w * 0.045f,
      center = Offset(w * 0.36f, h * 0.60f),
      style = Stroke(width = strokeW * 0.8f),
    )

    // Rectangular preset button lower-left
    drawRoundRect(
      color = tint,
      topLeft = Offset(w * 0.19f, h * 0.71f),
      size = Size(w * 0.14f, h * 0.07f),
      cornerRadius = CornerRadius(w * 0.02f, w * 0.02f),
      style = Stroke(width = strokeW * 0.75f),
    )

    // Concentric main speaker / dial wheel on right
    drawCircle(
      color = tint,
      radius = w * 0.13f,
      center = Offset(w * 0.68f, h * 0.67f),
      style = Stroke(width = strokeW * 0.85f),
    )
    drawCircle(
      color = tint,
      radius = w * 0.055f,
      center = Offset(w * 0.68f, h * 0.67f),
      style = Stroke(width = strokeW * 0.75f),
    )
  }
}

@Composable
fun EmailContactIcon(
  modifier: Modifier = Modifier,
  size: Dp = 22.dp,
) {
  Canvas(modifier = modifier.size(size)) {
    val w = this.size.width
    val h = this.size.height

    drawCircle(color = Color.White)

    val leftBlue = Path().apply {
      moveTo(w * 0.23f, h * 0.67f)
      lineTo(w * 0.23f, h * 0.39f)
      lineTo(w * 0.34f, h * 0.48f)
      lineTo(w * 0.34f, h * 0.67f)
      close()
    }
    drawPath(leftBlue, Color(0xFF4285F4))

    val rightGreen = Path().apply {
      moveTo(w * 0.66f, h * 0.67f)
      lineTo(w * 0.66f, h * 0.48f)
      lineTo(w * 0.77f, h * 0.39f)
      lineTo(w * 0.77f, h * 0.67f)
      close()
    }
    drawPath(rightGreen, Color(0xFF34A853))

    val centerRed = Path().apply {
      moveTo(w * 0.34f, h * 0.48f)
      lineTo(w * 0.50f, h * 0.60f)
      lineTo(w * 0.66f, h * 0.48f)
      lineTo(w * 0.66f, h * 0.36f)
      lineTo(w * 0.50f, h * 0.48f)
      lineTo(w * 0.34f, h * 0.36f)
      close()
    }
    drawPath(centerRed, Color(0xFFEA4335))

    val leftCorner = Path().apply {
      moveTo(w * 0.23f, h * 0.39f)
      lineTo(w * 0.23f, h * 0.35f)
      cubicTo(w * 0.23f, h * 0.31f, w * 0.28f, h * 0.30f, w * 0.34f, h * 0.36f)
      lineTo(w * 0.34f, h * 0.48f)
      close()
    }
    drawPath(leftCorner, Color(0xFFC5221F))

    val rightCorner = Path().apply {
      moveTo(w * 0.66f, h * 0.36f)
      cubicTo(w * 0.72f, h * 0.30f, w * 0.77f, h * 0.31f, w * 0.77f, h * 0.35f)
      lineTo(w * 0.77f, h * 0.39f)
      lineTo(w * 0.66f, h * 0.48f)
      close()
    }
    drawPath(rightCorner, Color(0xFFFBBC04))
  }
}

@Composable
fun YouTubeSocialIcon(
  modifier: Modifier = Modifier,
  size: Dp = 22.dp,
  brandRed: Color = Color(0xFFFF0000),
) {
  Canvas(modifier = modifier.size(size)) {
    val w = this.size.width
    val h = this.size.height

    drawCircle(color = Color.White)

    drawRoundRect(
      color = brandRed,
      topLeft = Offset(w * 0.18f, h * 0.28f),
      size = Size(w * 0.64f, h * 0.44f),
      cornerRadius = CornerRadius(w * 0.12f, w * 0.12f),
    )

    val playPath = Path().apply {
      moveTo(w * 0.43f, h * 0.39f)
      lineTo(w * 0.61f, h * 0.50f)
      lineTo(w * 0.43f, h * 0.61f)
      close()
    }
    drawPath(path = playPath, color = Color.White)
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

@Composable
fun AudioWaveIndicator(
  isAnimating: Boolean,
  modifier: Modifier = Modifier,
  barColor: Color = CrimsonPrimary,
) {
  val transition = rememberInfiniteTransition(label = "audio_wave")
  val bars = listOf(
    transition.animateFloat(
      initialValue = 0.35f,
      targetValue = 0.95f,
      animationSpec = infiniteRepeatable(tween(420), RepeatMode.Reverse),
      label = "bar1",
    ),
    transition.animateFloat(
      initialValue = 0.85f,
      targetValue = 0.30f,
      animationSpec = infiniteRepeatable(tween(520), RepeatMode.Reverse),
      label = "bar2",
    ),
    transition.animateFloat(
      initialValue = 0.45f,
      targetValue = 1.0f,
      animationSpec = infiniteRepeatable(tween(380), RepeatMode.Reverse),
      label = "bar3",
    ),
    transition.animateFloat(
      initialValue = 0.90f,
      targetValue = 0.25f,
      animationSpec = infiniteRepeatable(tween(470), RepeatMode.Reverse),
      label = "bar4",
    ),
  )

  Row(
    modifier = modifier.height(20.dp),
    verticalAlignment = Alignment.Bottom,
    horizontalArrangement = Arrangement.spacedBy(3.dp),
  ) {
    bars.forEach { anim ->
      val ratio = if (isAnimating) anim.value else 0.28f
      Box(
        modifier = Modifier
          .width(3.5.dp)
          .height((20.dp * ratio).coerceAtLeast(4.dp))
          .clip(RoundedCornerShape(999.dp))
          .background(barColor),
      )
    }
  }
}

/**
 * Custom WhatsApp-style speech bubble + handset emblem inside a white circle badge.
 */
@Composable
fun WhatsAppBrandIcon(
  modifier: Modifier = Modifier,
  size: Dp = 22.dp,
  brandGreen: Color = Color(0xFF16A34A),
) {
  Canvas(modifier = modifier.size(size)) {
    val w = this.size.width
    val h = this.size.height
    drawCircle(color = Color.White)

    drawCircle(
      color = brandGreen,
      radius = w * 0.30f,
      center = Offset(w * 0.51f, h * 0.49f),
      style = Stroke(width = w * 0.085f),
    )
    val tail = Path().apply {
      moveTo(w * 0.27f, h * 0.65f)
      lineTo(w * 0.21f, h * 0.80f)
      lineTo(w * 0.37f, h * 0.74f)
      close()
    }
    drawPath(tail, color = brandGreen)

    val phone = Path().apply {
      moveTo(w * 0.41f, h * 0.37f)
      cubicTo(w * 0.37f, h * 0.41f, w * 0.39f, h * 0.50f, w * 0.46f, h * 0.56f)
      cubicTo(w * 0.52f, h * 0.62f, w * 0.60f, h * 0.63f, w * 0.64f, h * 0.59f)
    }
    drawPath(
      path = phone,
      color = brandGreen,
      style = Stroke(width = w * 0.095f, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
  }
}

/**
 * Custom Telegram paper-plane emblem inside a white circle badge.
 */
@Composable
fun TelegramBrandIcon(
  modifier: Modifier = Modifier,
  size: Dp = 22.dp,
  brandBlue: Color = Color(0xFF1A8CD8),
) {
  Canvas(modifier = modifier.size(size)) {
    val w = this.size.width
    val h = this.size.height
    drawCircle(color = Color.White)

    val plane = Path().apply {
      moveTo(w * 0.77f, h * 0.25f)
      lineTo(w * 0.20f, h * 0.48f)
      lineTo(w * 0.41f, h * 0.56f)
      lineTo(w * 0.68f, h * 0.36f)
      lineTo(w * 0.48f, h * 0.60f)
      lineTo(w * 0.64f, h * 0.74f)
      close()
    }
    drawPath(plane, color = brandBlue)
  }
}

