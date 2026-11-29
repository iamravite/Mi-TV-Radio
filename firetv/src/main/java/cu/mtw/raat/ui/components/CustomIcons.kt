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
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.ImageLoader
import coil.compose.SubcomposeAsyncImage
import cu.mtw.raat.ui.theme.CrimsonDeep
import cu.mtw.raat.ui.theme.CrimsonPrimary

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

    drawRoundRect(
      color = tint,
      topLeft = Offset(w * 0.08f, h * 0.14f),
      size = Size(w * 0.84f, h * 0.56f),
      cornerRadius = CornerRadius(w * 0.14f, w * 0.14f),
      style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )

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
fun FacebookSocialIcon(
  modifier: Modifier = Modifier,
  size: Dp = 22.dp,
  brandBlue: Color = Color(0xFF1877F2),
) {
  Canvas(modifier = modifier.size(size)) {
    val w = this.size.width
    val h = this.size.height

    drawCircle(color = Color.White)

    val fPath = Path().apply {
      moveTo(w * 0.555f, h * 0.99f)
      lineTo(w * 0.555f, h * 0.58f)
      lineTo(w * 0.685f, h * 0.58f)
      lineTo(w * 0.708f, h * 0.445f)
      lineTo(w * 0.555f, h * 0.445f)
      lineTo(w * 0.555f, h * 0.365f)
      cubicTo(w * 0.555f, h * 0.315f, w * 0.578f, h * 0.288f, w * 0.642f, h * 0.288f)
      lineTo(w * 0.715f, h * 0.288f)
      lineTo(w * 0.715f, h * 0.172f)
      cubicTo(w * 0.680f, h * 0.166f, w * 0.645f, h * 0.162f, w * 0.605f, h * 0.162f)
      cubicTo(w * 0.475f, h * 0.162f, w * 0.415f, h * 0.235f, w * 0.415f, h * 0.352f)
      lineTo(w * 0.415f, h * 0.445f)
      lineTo(w * 0.295f, h * 0.445f)
      lineTo(w * 0.295f, h * 0.58f)
      lineTo(w * 0.415f, h * 0.58f)
      lineTo(w * 0.415f, h * 0.99f)
      close()
    }
    drawPath(path = fPath, color = brandBlue)
  }
}

@Composable
fun LivePulseBadge(
  modifier: Modifier = Modifier,
  label: String = "EN VIVO",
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
      .background(CrimsonPrimary.copy(alpha = 0.20f))
      .border(1.dp, CrimsonPrimary.copy(alpha = 0.55f), RoundedCornerShape(999.dp))
      .padding(horizontal = 10.dp, vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Box(
      modifier = Modifier
        .size(8.dp)
        .clip(CircleShape)
        .background(CrimsonPrimary.copy(alpha = alpha)),
    )
    Text(
      text = label,
      color = CrimsonPrimary,
      fontSize = 11.sp,
      fontWeight = FontWeight.ExtraBold,
      letterSpacing = 1.sp,
    )
  }
}

@Composable
fun TvChannelLogo(
  logoUrl: String,
  fallbackLogoUrl: String,
  name: String,
  imageLoader: ImageLoader,
  modifier: Modifier = Modifier,
  fallbackIconSize: Dp = 28.dp,
) {
  if (logoUrl.isBlank()) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
      MiTvBrandIcon(size = fallbackIconSize, tint = CrimsonDeep.copy(alpha = 0.9f))
    }
  } else {
    SubcomposeAsyncImage(
      model = logoUrl,
      imageLoader = imageLoader,
      contentDescription = name,
      contentScale = ContentScale.Fit,
      modifier = modifier,
      loading = {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
          MiTvBrandIcon(size = fallbackIconSize * 0.85f, tint = CrimsonDeep.copy(alpha = 0.45f))
        }
      },
      error = {
        if (fallbackLogoUrl.isNotBlank() && fallbackLogoUrl != logoUrl) {
          SubcomposeAsyncImage(
            model = fallbackLogoUrl,
            imageLoader = imageLoader,
            contentDescription = name,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
            error = {
              Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                MiTvBrandIcon(size = fallbackIconSize, tint = CrimsonDeep.copy(alpha = 0.9f))
              }
            },
          )
        } else {
          Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            MiTvBrandIcon(size = fallbackIconSize, tint = CrimsonDeep.copy(alpha = 0.9f))
          }
        }
      },
    )
  }
}
