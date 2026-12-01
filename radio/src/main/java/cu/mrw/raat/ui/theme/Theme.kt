package cu.mrw.raat.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val MiRadioColorScheme = darkColorScheme(
  primary = CrimsonPrimary,
  onPrimary = Color.White,
  primaryContainer = CrimsonDeep,
  onPrimaryContainer = Color.White,
  secondary = CrimsonGlow,
  onSecondary = ObsidianBgDeep,
  secondaryContainer = CrimsonSurfaceHigh,
  onSecondaryContainer = RoseText,
  tertiary = GoldAccent,
  onTertiary = ObsidianBgDeep,
  background = ObsidianBg,
  onBackground = RoseText,
  surface = CrimsonSurface,
  onSurface = RoseText,
  surfaceVariant = CrimsonSurfaceLow,
  onSurfaceVariant = RoseTextSecondary,
  surfaceContainerLowest = ObsidianBgDeep,
  surfaceContainerLow = CrimsonSurfaceLow,
  surfaceContainer = CrimsonSurface,
  surfaceContainerHigh = CrimsonSurfaceHigh,
  surfaceContainerHighest = CrimsonSurfaceHighest,
  outline = CrimsonBorder,
  outlineVariant = CrimsonBorderBright,
  error = CrimsonPrimary,
  onError = Color.White,
)

private val MiRadioShapes = Shapes(
  extraSmall = RoundedCornerShape(8.dp),
  small = RoundedCornerShape(12.dp),
  medium = RoundedCornerShape(16.dp),
  large = RoundedCornerShape(22.dp),
  extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun MiRadioTheme(content: @Composable () -> Unit) {
  MaterialTheme(
    colorScheme = MiRadioColorScheme,
    typography = MiRadioTypography,
    shapes = MiRadioShapes,
    content = content,
  )
}
