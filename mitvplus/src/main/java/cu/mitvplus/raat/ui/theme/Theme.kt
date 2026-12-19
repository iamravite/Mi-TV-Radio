package cu.mitvplus.raat.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val AppDarkColorScheme = darkColorScheme(
    primary = AppCrimson,
    onPrimary = TextPrimary,
    primaryContainer = AppCrimsonDark,
    onPrimaryContainer = TextPrimary,
    secondary = AppGold,
    onSecondary = CinemaVoid,
    secondaryContainer = CinemaSurfaceHigh,
    onSecondaryContainer = AppGold,
    tertiary = LiveEmerald,
    onTertiary = CinemaVoid,
    background = CinemaBackground,
    onBackground = TextPrimary,
    surface = CinemaSurface,
    onSurface = TextPrimary,
    surfaceVariant = CinemaSurfaceElevated,
    onSurfaceVariant = TextSecondary,
    outline = CinemaBorder,
    outlineVariant = CinemaSurfaceHigh
)

val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp)
)

@Composable
fun MiTvPlusTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = AppDarkColorScheme,
        typography = AppTypography,
        shapes = AppShapes,
        content = content
    )
}
