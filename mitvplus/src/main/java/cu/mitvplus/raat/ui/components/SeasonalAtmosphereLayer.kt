package cu.mitvplus.raat.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Celebration
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cu.mitvplus.raat.BuildConfig
import cu.mitvplus.raat.ui.theme.ActiveSeason
import cu.mitvplus.raat.ui.theme.CinemaBackground
import cu.mitvplus.raat.ui.theme.CinemaVoid
import cu.mitvplus.raat.ui.theme.SeasonalPalette
import cu.mitvplus.raat.ui.theme.TextPrimary
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private data class SeasonalParticleSeed(
    val xFraction: Float,
    val yOffset: Float,
    val speedFactor: Float,
    val radiusDp: Float,
    val swayPhase: Float,
    val swayAmplitude: Float,
    val colorIndex: Int
)

private fun buildParticleSeeds(count: Int): List<SeasonalParticleSeed> {
    return List(count) { idx ->
        val f = idx.toFloat()
        SeasonalParticleSeed(
            xFraction = ((idx * 37 + 13) % 97) / 97f,
            yOffset = ((idx * 53 + 7) % 100) / 100f,
            speedFactor = 0.65f + ((idx * 19) % 7) * 0.12f,
            radiusDp = 1.8f + ((idx * 11) % 5) * 0.85f,
            swayPhase = (f * 1.37f) % (2f * PI.toFloat()),
            swayAmplitude = 10f + ((idx * 23) % 18),
            colorIndex = idx
        )
    }
}

@Composable
fun SeasonalAtmosphereLayer(
    palette: SeasonalPalette,
    active: Boolean,
    isSplash: Boolean = false,
    modifier: Modifier = Modifier
) {
    if (!active || !palette.isSeasonal) return

    val isMobile = BuildConfig.IS_MOBILE
    val particleCount = if (isMobile) 20 else 16
    val seeds = remember(palette.season, particleCount) { buildParticleSeeds(particleCount) }

    val transition = rememberInfiniteTransition(label = "seasonal_atmosphere")
    val driftProgress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 16_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "seasonal_drift"
    )
    val pulsePhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 5_200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "seasonal_pulse"
    )

    val bgAlpha = if (isSplash) 0.48f else if (isMobile) 0.30f else 0.28f
    val reusablePath = remember { Path() }

    Box(modifier = modifier.fillMaxSize()) {
        palette.backgroundResId?.let { resId ->
            Image(
                painter = painterResource(id = resId),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(bgAlpha)
            )
        }

        // Smooth cinema vignette & ambient glow so content & posters keep crisp contrast
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to palette.ambientGlowTop,
                        0.28f to CinemaBackground.copy(alpha = if (isSplash) 0.42f else 0.56f),
                        0.68f to CinemaBackground.copy(alpha = if (isSplash) 0.68f else 0.86f),
                        1.0f to CinemaVoid.copy(alpha = if (isSplash) 0.86f else 0.94f)
                    )
                )
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            Color.Transparent,
                            palette.ambientGlowBottom.copy(alpha = 0.55f),
                            CinemaVoid.copy(alpha = if (isSplash) 0.55f else 0.72f)
                        )
                    )
                )
        )

        // Top prism ribbon for Pride or soft accent aura at the very top edge (never on splash)
        if (!isSplash && palette.season == ActiveSeason.PRIDE && palette.prideColors.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .align(Alignment.TopCenter)
                    .background(palette.hairlineBrush())
            )
        }

        // Subtle seasonal animated Canvas details
        SeasonalParticlesCanvas(
            palette = palette,
            seeds = seeds,
            driftProgress = driftProgress,
            pulsePhase = pulsePhase,
            reusablePath = reusablePath
        )
    }
}

@Composable
fun SeasonalParticlesOverlay(
    palette: SeasonalPalette,
    modifier: Modifier = Modifier
) {
    if (!palette.isSeasonal) return

    val isMobile = BuildConfig.IS_MOBILE
    val particleCount = if (isMobile) 20 else 16
    val seeds = remember(palette.season, particleCount) { buildParticleSeeds(particleCount) }

    val transition = rememberInfiniteTransition(label = "seasonal_detail_particles")
    val driftProgress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 16_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "seasonal_detail_drift"
    )
    val pulsePhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 5_200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "seasonal_detail_pulse"
    )
    val reusablePath = remember { Path() }

    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to palette.ambientGlowTop.copy(alpha = 0.28f),
                        0.5f to Color.Transparent,
                        1.0f to palette.ambientGlowBottom.copy(alpha = 0.24f)
                    )
                )
        )
        if (palette.season == ActiveSeason.PRIDE && palette.prideColors.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .align(Alignment.TopCenter)
                    .background(palette.hairlineBrush())
            )
        }
        SeasonalParticlesCanvas(
            palette = palette,
            seeds = seeds,
            driftProgress = driftProgress,
            pulsePhase = pulsePhase,
            reusablePath = reusablePath
        )
    }
}

@Composable
fun SeasonalPlayerBottomBarEffect(
    palette: SeasonalPalette,
    modifier: Modifier = Modifier
) {
    if (!palette.isSeasonal) return

    val isMobile = BuildConfig.IS_MOBILE
    val particleCount = if (isMobile) 14 else 12
    val seeds = remember(palette.season, particleCount) { buildParticleSeeds(particleCount) }

    val transition = rememberInfiniteTransition(label = "seasonal_player_bar")
    val driftProgress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 16_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "seasonal_player_bar_drift"
    )
    val pulsePhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 5_200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "seasonal_player_bar_pulse"
    )
    val reusablePath = remember { Path() }

    Box(
        modifier = modifier
            .clipToBounds()
            .testTag("player_bottom_seasonal_effect")
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.32f to palette.ambientGlowTop.copy(alpha = 0.28f),
                        1.0f to palette.ambientGlowBottom.copy(alpha = 0.46f)
                    )
                )
        )
        SeasonalParticlesCanvas(
            palette = palette,
            seeds = seeds,
            driftProgress = driftProgress,
            pulsePhase = pulsePhase,
            reusablePath = reusablePath,
            compactBar = true
        )
        SeasonalAccentHairline(
            palette = palette,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .alpha(0.78f)
        )
    }
}

@Composable
private fun SeasonalParticlesCanvas(
    palette: SeasonalPalette,
    seeds: List<SeasonalParticleSeed>,
    driftProgress: Float,
    pulsePhase: Float,
    reusablePath: Path,
    compactBar: Boolean = false
) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        when (palette.season) {
            ActiveSeason.CHRISTMAS -> drawChristmasParticles(
                seeds = seeds,
                progress = driftProgress,
                pulse = pulsePhase,
                gold = palette.accentPrimary,
                emerald = palette.accentSecondary,
                compactBar = compactBar
            )
            ActiveSeason.NEW_YEAR -> drawNewYearParticles(
                seeds = seeds,
                progress = driftProgress,
                pulse = pulsePhase,
                champagne = palette.accentPrimary,
                indigo = palette.accentSecondary,
                path = reusablePath,
                compactBar = compactBar
            )
            ActiveSeason.PRIDE -> drawPrideBokeh(
                seeds = seeds,
                progress = driftProgress,
                pulse = pulsePhase,
                colors = palette.prideColors,
                compactBar = compactBar
            )
            ActiveSeason.HALLOWEEN -> drawHalloweenAtmosphere(
                seeds = seeds,
                progress = driftProgress,
                pulse = pulsePhase,
                amber = palette.accentPrimary,
                violet = palette.accentSecondary,
                path = reusablePath,
                compactBar = compactBar
            )
            ActiveSeason.THANKSGIVING -> drawThanksgivingLeaves(
                seeds = seeds,
                progress = driftProgress,
                pulse = pulsePhase,
                gold = palette.accentPrimary,
                copper = palette.accentSecondary,
                path = reusablePath,
                compactBar = compactBar
            )
            ActiveSeason.NONE -> Unit
        }
    }
}

private fun DrawScope.drawChristmasParticles(
    seeds: List<SeasonalParticleSeed>,
    progress: Float,
    pulse: Float,
    gold: Color,
    emerald: Color,
    compactBar: Boolean = false
) {
    // Twinkling garland fairy-light dots
    val lightCount = if (compactBar) 13 else 11
    for (i in 0 until lightCount) {
        val x = size.width * ((i + 0.5f) / lightCount)
        val y = if (compactBar) {
            size.height * 0.30f + (sin(i * 1.1f) * 4f).dp.toPx()
        } else {
            (10f + sin(i * 1.1f) * 6f).dp.toPx()
        }
        val twinkle = 0.35f + 0.45f * ((sin(pulse + i * 0.9f) + 1f) * 0.5f)
        val tint = when (i % 3) {
            0 -> gold
            1 -> emerald
            else -> Color(0xFFFF6B6B)
        }
        drawCircle(
            color = tint.copy(alpha = twinkle * 0.35f),
            radius = 9.dp.toPx(),
            center = Offset(x, y)
        )
        drawCircle(
            color = tint.copy(alpha = twinkle),
            radius = 2.2.dp.toPx(),
            center = Offset(x, y)
        )
    }

    // Soft drifting snow crystals
    seeds.forEach { s ->
        val y = ((s.yOffset + progress * s.speedFactor) % 1f) * size.height
        val sway = sin(progress * 2f * PI.toFloat() + s.swayPhase) * s.swayAmplitude.dp.toPx()
        val x = (s.xFraction * size.width + sway).coerceIn(0f, size.width)
        val r = s.radiusDp.dp.toPx()
        val alpha = 0.16f + (s.colorIndex % 3) * 0.09f
        drawCircle(
            color = Color.White.copy(alpha = alpha),
            radius = r,
            center = Offset(x, y)
        )
        if (s.colorIndex % 4 == 0) {
            drawCircle(
                color = gold.copy(alpha = alpha * 0.65f),
                radius = r * 0.45f,
                center = Offset(x, y)
            )
        }
    }
}

private fun DrawScope.drawNewYearParticles(
    seeds: List<SeasonalParticleSeed>,
    progress: Float,
    pulse: Float,
    champagne: Color,
    indigo: Color,
    path: Path,
    compactBar: Boolean = false
) {
    // Delicate champagne starburst glints
    val bursts = if (compactBar) {
        listOf(
            Offset(size.width * 0.14f, size.height * 0.36f),
            Offset(size.width * 0.86f, size.height * 0.42f),
            Offset(size.width * 0.62f, size.height * 0.30f)
        )
    } else {
        listOf(
            Offset(size.width * 0.14f, size.height * 0.13f),
            Offset(size.width * 0.86f, size.height * 0.16f),
            Offset(size.width * 0.62f, size.height * 0.09f)
        )
    }
    bursts.forEachIndexed { idx, center ->
        val twinkle = 0.25f + 0.5f * ((sin(pulse + idx * 1.9f) + 1f) * 0.5f)
        val arm = (8f + idx * 3f).dp.toPx() * (0.7f + 0.3f * twinkle)
        path.reset()
        path.moveTo(center.x - arm, center.y)
        path.lineTo(center.x + arm, center.y)
        path.moveTo(center.x, center.y - arm)
        path.lineTo(center.x, center.y + arm)
        drawPath(
            path = path,
            color = champagne.copy(alpha = twinkle * 0.55f),
            style = Stroke(width = 1.4.dp.toPx())
        )
        drawCircle(
            color = Color.White.copy(alpha = twinkle * 0.7f),
            radius = 2.dp.toPx(),
            center = center
        )
    }

    // Rising champagne sparkles
    seeds.forEach { s ->
        val rawY = (s.yOffset - progress * s.speedFactor)
        val wrappedY = ((rawY % 1f) + 1f) % 1f
        val y = wrappedY * size.height
        val sway = sin(progress * 2f * PI.toFloat() + s.swayPhase) * (s.swayAmplitude * 0.6f).dp.toPx()
        val x = (s.xFraction * size.width + sway).coerceIn(0f, size.width)
        val color = if (s.colorIndex % 4 == 0) indigo else champagne
        val shimmer = 0.20f + 0.22f * ((sin(pulse + s.swayPhase) + 1f) * 0.5f)
        drawCircle(
            color = color.copy(alpha = shimmer),
            radius = (s.radiusDp * 0.85f).dp.toPx(),
            center = Offset(x, y)
        )
    }
}

private fun DrawScope.drawPrideBokeh(
    seeds: List<SeasonalParticleSeed>,
    progress: Float,
    pulse: Float,
    colors: List<Color>,
    compactBar: Boolean = false
) {
    if (colors.isEmpty()) return
    seeds.forEach { s ->
        val rawFrac = (s.yOffset + progress * (s.speedFactor * 0.45f)) % 1f
        val y = if (compactBar) {
            (0.22f + rawFrac * 0.72f) * size.height
        } else {
            rawFrac * (size.height * 0.55f)
        }
        val sway = sin(progress * 2f * PI.toFloat() + s.swayPhase) * s.swayAmplitude.dp.toPx()
        val x = (s.xFraction * size.width + sway).coerceIn(0f, size.width)
        val tint = colors[s.colorIndex % colors.size]
        val glowAlpha = 0.08f + 0.09f * ((sin(pulse + s.swayPhase) + 1f) * 0.5f)
        drawCircle(
            color = tint.copy(alpha = glowAlpha),
            radius = (s.radiusDp * 3.4f).dp.toPx(),
            center = Offset(x, y)
        )
        drawCircle(
            color = tint.copy(alpha = glowAlpha * 2.1f),
            radius = (s.radiusDp * 0.8f).dp.toPx(),
            center = Offset(x, y)
        )
    }
}

private fun DrawScope.drawHalloweenAtmosphere(
    seeds: List<SeasonalParticleSeed>,
    progress: Float,
    pulse: Float,
    amber: Color,
    violet: Color,
    path: Path,
    compactBar: Boolean = false
) {
    // Subtle corner cobweb filigree in top-right corner
    val webRadius = (if (compactBar) 52f else 86f).dp.toPx()
    val origin = Offset(size.width, 0f)
    val webColor = violet.copy(alpha = 0.16f)
    for (angleDeg in listOf(105f, 130f, 155f, 175f)) {
        val rad = angleDeg * (PI / 180.0)
        drawLine(
            color = webColor,
            start = origin,
            end = Offset(
                origin.x + (cos(rad) * webRadius).toFloat(),
                origin.y + (sin(rad) * webRadius).toFloat()
            ),
            strokeWidth = 1.dp.toPx()
        )
    }
    for (ring in listOf(0.38f, 0.68f, 0.96f)) {
        val r = webRadius * ring
        drawArc(
            color = webColor,
            startAngle = 90f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = Offset(origin.x - r, origin.y - r),
            size = androidx.compose.ui.geometry.Size(r * 2f, r * 2f),
            style = Stroke(width = 0.9.dp.toPx())
        )
    }

    // 3 tiny silhouetted bats gliding gently in upper mist
    for (b in 0 until 3) {
        val bx = (((b * 0.31f) + progress * (0.4f + b * 0.12f)) % 1.1f - 0.05f) * size.width
        val by = if (compactBar) {
            size.height * (0.30f + b * 0.14f) + sin(pulse + b * 2.1f) * 4.dp.toPx()
        } else {
            size.height * (0.08f + b * 0.055f) + sin(pulse + b * 2.1f) * 8.dp.toPx()
        }
        val wingSpan = (9f + b * 2f).dp.toPx()
        val wingLift = sin(pulse * 3f + b) * 3.5.dp.toPx()
        path.reset()
        path.moveTo(bx - wingSpan, by - wingLift)
        path.quadraticTo(bx - wingSpan * 0.45f, by - 5.dp.toPx(), bx, by)
        path.quadraticTo(bx + wingSpan * 0.45f, by - 5.dp.toPx(), bx + wingSpan, by - wingLift)
        drawPath(
            path = path,
            color = Color(0xFF0A0510).copy(alpha = 0.55f),
            style = Stroke(width = 2.2.dp.toPx())
        )
    }

    // Drifting amber & mystical violet embers
    seeds.forEach { s ->
        val rawY = (s.yOffset - progress * (s.speedFactor * 0.7f))
        val y = (((rawY % 1f) + 1f) % 1f) * size.height
        val sway = sin(progress * 2f * PI.toFloat() + s.swayPhase) * s.swayAmplitude.dp.toPx()
        val x = (s.xFraction * size.width + sway).coerceIn(0f, size.width)
        val tint = if (s.colorIndex % 3 == 0) violet else amber
        drawCircle(
            color = tint.copy(alpha = 0.22f),
            radius = (s.radiusDp * 0.95f).dp.toPx(),
            center = Offset(x, y)
        )
    }
}

private fun DrawScope.drawThanksgivingLeaves(
    seeds: List<SeasonalParticleSeed>,
    progress: Float,
    pulse: Float,
    gold: Color,
    copper: Color,
    path: Path,
    compactBar: Boolean = false
) {
    seeds.forEach { s ->
        val y = ((s.yOffset + progress * (s.speedFactor * 0.65f)) % 1f) * size.height
        val sway = sin(progress * 2f * PI.toFloat() + s.swayPhase) * (s.swayAmplitude * 1.2f).dp.toPx()
        val x = (s.xFraction * size.width + sway).coerceIn(0f, size.width)
        val leafSize = (s.radiusDp * (if (compactBar) 1.15f else 1.45f)).dp.toPx()
        val tint = when (s.colorIndex % 3) {
            0 -> gold
            1 -> copper
            else -> Color(0xFFB91C1C)
        }
        val tilt = sin(pulse * 0.7f + s.swayPhase) * 0.65f
        val dx = cos(tilt) * leafSize
        val dy = sin(tilt) * leafSize
        path.reset()
        path.moveTo(x, y - leafSize)
        path.lineTo(x + dx, y + dy * 0.3f)
        path.lineTo(x, y + leafSize * 0.85f)
        path.lineTo(x - dx, y - dy * 0.3f)
        path.close()
        drawPath(
            path = path,
            color = tint.copy(alpha = 0.26f)
        )
    }
}

@Composable
fun SeasonalAccentHairline(
    palette: SeasonalPalette,
    modifier: Modifier = Modifier
) {
    if (!palette.isSeasonal) return
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(2.dp)
            .background(palette.hairlineBrush())
    )
}

fun seasonalIconFor(season: ActiveSeason): ImageVector = when (season) {
    ActiveSeason.CHRISTMAS -> Icons.Filled.AcUnit
    ActiveSeason.NEW_YEAR -> Icons.Filled.Celebration
    ActiveSeason.PRIDE -> Icons.Filled.AutoAwesome
    ActiveSeason.HALLOWEEN -> Icons.Filled.NightsStay
    ActiveSeason.THANKSGIVING -> Icons.Filled.Spa
    ActiveSeason.NONE -> Icons.Filled.AutoAwesome
}

@Composable
fun SeasonalHeaderBadge(
    palette: SeasonalPalette,
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    if (!palette.isSeasonal) return
    val shape = RoundedCornerShape(999.dp)
    val borderModifier = if (palette.prideColors.isNotEmpty()) {
        Modifier.border(1.dp, Brush.horizontalGradient(palette.prideColors), shape)
    } else {
        Modifier.border(1.dp, palette.borderHighlight, shape)
    }

    Row(
        modifier = modifier
            .clip(shape)
            .background(palette.badgeBackground)
            .then(borderModifier)
            .padding(
                horizontal = if (compact) 8.dp else 12.dp,
                vertical = if (compact) 3.dp else 5.dp
            )
            .testTag("seasonal_header_badge"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp)
    ) {
        Icon(
            imageVector = seasonalIconFor(palette.season),
            contentDescription = null,
            tint = palette.accentPrimary,
            modifier = Modifier.size(if (compact) 12.dp else 14.dp)
        )
        Text(
            text = if (compact) palette.shortBadgeLabel else palette.badgeLabel,
            style = MaterialTheme.typography.labelSmall,
            fontSize = if (compact) 10.sp else 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
