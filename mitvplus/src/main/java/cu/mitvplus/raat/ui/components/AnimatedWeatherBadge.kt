package cu.mitvplus.raat.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cu.mitvplus.raat.data.WeatherConditionGroup
import cu.mitvplus.raat.data.WeatherUiState
import cu.mitvplus.raat.ui.theme.AppGold
import cu.mitvplus.raat.ui.theme.TextPrimary
import cu.mitvplus.raat.ui.theme.TextSecondary
import cu.mitvplus.raat.util.CubaTimeUtils
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val SunAmber = Color(0xFFFFC145)
private val MoonSilver = Color(0xFFE5ECFF)
private val CloudLight = Color(0xFFE6ECF5)
private val CloudSlate = Color(0xFFB4C2D6)
private val RainBlue = Color(0xFF5EC2FF)
private val SnowIce = Color(0xFFDDF4FF)
private val MistGray = Color(0xFFB8C4D4)

@Composable
fun ClockAndWeatherBadge(
    weatherState: WeatherUiState,
    isMobile: Boolean,
    modifier: Modifier = Modifier
) {
    var currentTime by remember { mutableStateOf(CubaTimeUtils.formatCubaClock12h()) }
    LaunchedEffect(Unit) {
        while (true) {
            currentTime = CubaTimeUtils.formatCubaClock12h()
            delay(10_000L)
        }
    }

    val textStyle = if (isMobile) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelMedium
    val iconSize = if (isMobile) 18.dp else 16.dp
    val temp = weatherState.tempCelsius
    val condition = weatherState.conditionGroup

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Text(
            text = currentTime,
            style = textStyle,
            color = TextSecondary,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.testTag("top_clock_text")
        )

        if (temp != null && condition != null) {
            Text(
                text = " · ",
                style = textStyle,
                color = TextSecondary.copy(alpha = 0.7f),
                maxLines = 1
            )
            AnimatedWeatherIcon(
                conditionGroup = condition,
                iconSize = iconSize,
                modifier = Modifier.testTag("top_weather_icon")
            )
            Text(
                text = " ${temp}°C",
                style = textStyle,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
                modifier = Modifier.testTag("top_weather_temp")
            )
        }
    }
}

@Composable
fun AnimatedWeatherIcon(
    conditionGroup: WeatherConditionGroup,
    iconSize: Dp = 18.dp,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "weatherAnim")
    val linearCycle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 12_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "weatherCycle"
    )
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2_200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "weatherPulse"
    )
    val dropPhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1_300, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "weatherDrops"
    )

    Canvas(modifier = modifier.size(iconSize)) {
        val w = size.width
        val h = size.height
        when (conditionGroup) {
            WeatherConditionGroup.CLEAR_DAY -> {
                drawSun(
                    center = Offset(w * 0.5f, h * 0.5f),
                    radius = w * 0.23f,
                    rayOuter = w * 0.44f,
                    rotationDeg = linearCycle * 360f,
                    glowAlpha = 0.20f + 0.16f * pulse
                )
            }

            WeatherConditionGroup.CLEAR_NIGHT -> {
                drawMoonWithStars(
                    w = w,
                    h = h,
                    twinkle = pulse
                )
            }

            WeatherConditionGroup.PARTLY_CLOUDY_DAY -> {
                drawSun(
                    center = Offset(w * 0.36f, h * 0.36f),
                    radius = w * 0.17f,
                    rayOuter = w * 0.31f,
                    rotationDeg = linearCycle * 360f,
                    glowAlpha = 0.18f + 0.12f * pulse
                )
                val drift = (pulse - 0.5f) * w * 0.08f
                drawCloud(
                    topLeft = Offset(w * 0.22f + drift, h * 0.36f),
                    cloudWidth = w * 0.68f,
                    cloudHeight = h * 0.42f,
                    color = CloudLight
                )
            }

            WeatherConditionGroup.PARTLY_CLOUDY_NIGHT -> {
                drawMoonWithStars(
                    w = w * 0.78f,
                    h = h * 0.78f,
                    twinkle = pulse,
                    offset = Offset(w * 0.02f, -h * 0.02f)
                )
                val drift = (pulse - 0.5f) * w * 0.08f
                drawCloud(
                    topLeft = Offset(w * 0.22f + drift, h * 0.38f),
                    cloudWidth = w * 0.68f,
                    cloudHeight = h * 0.42f,
                    color = CloudSlate
                )
            }

            WeatherConditionGroup.CLOUDY -> {
                val driftBack = (0.5f - pulse) * w * 0.07f
                val driftFront = (pulse - 0.5f) * w * 0.09f
                drawCloud(
                    topLeft = Offset(w * 0.24f + driftBack, h * 0.20f),
                    cloudWidth = w * 0.60f,
                    cloudHeight = h * 0.36f,
                    color = CloudSlate.copy(alpha = 0.85f)
                )
                drawCloud(
                    topLeft = Offset(w * 0.10f + driftFront, h * 0.34f),
                    cloudWidth = w * 0.76f,
                    cloudHeight = h * 0.44f,
                    color = CloudLight
                )
            }

            WeatherConditionGroup.RAIN -> {
                val bob = (pulse - 0.5f) * h * 0.04f
                drawCloud(
                    topLeft = Offset(w * 0.12f, h * 0.14f + bob),
                    cloudWidth = w * 0.76f,
                    cloudHeight = h * 0.42f,
                    color = CloudSlate
                )
                drawRainDrops(w = w, h = h, phase = dropPhase)
            }

            WeatherConditionGroup.THUNDERSTORM -> {
                val bob = (pulse - 0.5f) * h * 0.04f
                drawCloud(
                    topLeft = Offset(w * 0.12f, h * 0.12f + bob),
                    cloudWidth = w * 0.76f,
                    cloudHeight = h * 0.40f,
                    color = CloudSlate
                )
                val flashAlpha = if (dropPhase < 0.22f || (dropPhase in 0.32f..0.44f)) 1f else 0.45f
                val bolt = Path().apply {
                    moveTo(w * 0.54f, h * 0.48f)
                    lineTo(w * 0.40f, h * 0.70f)
                    lineTo(w * 0.52f, h * 0.70f)
                    lineTo(w * 0.43f, h * 0.92f)
                    lineTo(w * 0.64f, h * 0.64f)
                    lineTo(w * 0.51f, h * 0.64f)
                    close()
                }
                drawPath(path = bolt, color = AppGold.copy(alpha = flashAlpha))
            }

            WeatherConditionGroup.SNOW -> {
                val bob = (pulse - 0.5f) * h * 0.04f
                drawCloud(
                    topLeft = Offset(w * 0.12f, h * 0.14f + bob),
                    cloudWidth = w * 0.76f,
                    cloudHeight = h * 0.42f,
                    color = CloudLight
                )
                for (i in 0 until 3) {
                    val p = (dropPhase + i * 0.33f) % 1f
                    val x = w * (0.28f + i * 0.22f) + sin((p * 2f * PI).toFloat()) * w * 0.04f
                    val y = h * (0.58f + p * 0.34f)
                    drawCircle(
                        color = SnowIce.copy(alpha = 1f - p * 0.45f),
                        radius = w * 0.055f,
                        center = Offset(x, y)
                    )
                }
            }

            WeatherConditionGroup.MIST -> {
                val stroke = (h * 0.09f).coerceAtLeast(1.4f)
                val shift = (pulse - 0.5f) * w * 0.12f
                listOf(0.28f to 1f, 0.50f to -1f, 0.72f to 0.7f).forEach { (yFrac, dir) ->
                    val dx = shift * dir
                    drawLine(
                        color = MistGray.copy(alpha = 0.85f),
                        start = Offset(w * 0.16f + dx, h * yFrac),
                        end = Offset(w * 0.84f + dx, h * yFrac),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawSun(
    center: Offset,
    radius: Float,
    rayOuter: Float,
    rotationDeg: Float,
    glowAlpha: Float
) {
    drawCircle(
        color = SunAmber.copy(alpha = glowAlpha),
        radius = radius * 1.45f,
        center = center
    )
    rotate(degrees = rotationDeg, pivot = center) {
        val rayInner = radius * 1.25f
        val stroke = (size.width * 0.075f).coerceAtLeast(1.3f)
        for (i in 0 until 8) {
            val angleRad = (i * 45.0) * PI / 180.0
            val cosA = cos(angleRad).toFloat()
            val sinA = sin(angleRad).toFloat()
            drawLine(
                color = SunAmber,
                start = Offset(center.x + rayInner * cosA, center.y + rayInner * sinA),
                end = Offset(center.x + rayOuter * cosA, center.y + rayOuter * sinA),
                strokeWidth = stroke,
                cap = StrokeCap.Round
            )
        }
    }
    drawCircle(
        color = SunAmber,
        radius = radius,
        center = center
    )
}

private fun DrawScope.drawMoonWithStars(
    w: Float,
    h: Float,
    twinkle: Float,
    offset: Offset = Offset.Zero
) {
    val cx = offset.x + w * 0.44f
    val cy = offset.y + h * 0.52f
    val r = w * 0.27f
    val path = Path().apply {
        addOval(androidx.compose.ui.geometry.Rect(cx - r, cy - r, cx + r, cy + r))
    }
    val cut = Path().apply {
        val cr = r * 0.82f
        val cutX = cx + r * 0.42f
        val cutY = cy - r * 0.26f
        addOval(androidx.compose.ui.geometry.Rect(cutX - cr, cutY - cr, cutX + cr, cutY + cr))
    }
    val crescent = Path().apply {
        op(path, cut, androidx.compose.ui.graphics.PathOperation.Difference)
    }
    drawPath(path = crescent, color = MoonSilver)
    drawCircle(
        color = AppGold.copy(alpha = 0.45f + 0.55f * twinkle),
        radius = w * 0.055f,
        center = Offset(offset.x + w * 0.76f, offset.y + h * 0.26f)
    )
    drawCircle(
        color = MoonSilver.copy(alpha = 0.95f - 0.55f * twinkle),
        radius = w * 0.04f,
        center = Offset(offset.x + w * 0.82f, offset.y + h * 0.48f)
    )
}

private fun DrawScope.drawCloud(
    topLeft: Offset,
    cloudWidth: Float,
    cloudHeight: Float,
    color: Color
) {
    val baseHeight = cloudHeight * 0.54f
    val baseTop = topLeft.y + cloudHeight - baseHeight
    drawRoundRect(
        color = color,
        topLeft = Offset(topLeft.x, baseTop),
        size = Size(cloudWidth, baseHeight),
        cornerRadius = CornerRadius(baseHeight * 0.5f, baseHeight * 0.5f)
    )
    drawCircle(
        color = color,
        radius = cloudWidth * 0.26f,
        center = Offset(topLeft.x + cloudWidth * 0.36f, baseTop + baseHeight * 0.05f)
    )
    drawCircle(
        color = color,
        radius = cloudWidth * 0.20f,
        center = Offset(topLeft.x + cloudWidth * 0.65f, baseTop + baseHeight * 0.14f)
    )
}

private fun DrawScope.drawRainDrops(w: Float, h: Float, phase: Float) {
    val stroke = (w * 0.08f).coerceAtLeast(1.3f)
    for (i in 0 until 3) {
        val p = (phase + i * 0.33f) % 1f
        val x = w * (0.30f + i * 0.20f)
        val y = h * (0.56f + p * 0.26f)
        drawLine(
            color = RainBlue.copy(alpha = 1f - p * 0.4f),
            start = Offset(x, y),
            end = Offset(x - w * 0.05f, y + h * 0.14f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
    }
}
