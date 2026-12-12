package cu.mitvplus.raat.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val XuperDarkColorScheme = darkColorScheme(
    primary = XuperCrimson,
    onPrimary = TextPrimary,
    primaryContainer = XuperCrimsonDark,
    onPrimaryContainer = TextPrimary,
    secondary = XuperGold,
    onSecondary = CinemaVoid,
    secondaryContainer = CinemaSurfaceHigh,
    onSecondaryContainer = XuperGold,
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

val XuperShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp)
)

@Composable
fun XuperTVTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = XuperDarkColorScheme,
        typography = XuperTypography,
        shapes = XuperShapes,
        content = content
    )
}
