package cu.mitvplus.raat.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import cu.mitvplus.raat.R
import cu.mitvplus.raat.data.model.SeasonalThemeMode
import java.util.Calendar

enum class ActiveSeason {
    NONE,
    CHRISTMAS,
    NEW_YEAR,
    PRIDE,
    HALLOWEEN,
    THANKSGIVING
}

@Immutable
data class SeasonalPalette(
    val season: ActiveSeason,
    val badgeLabel: String,
    val shortBadgeLabel: String,
    val splashGreeting: String,
    val backgroundResId: Int?,
    val accentPrimary: Color,
    val accentSecondary: Color,
    val ambientGlowTop: Color,
    val ambientGlowBottom: Color,
    val borderHighlight: Color,
    val badgeBackground: Color,
    val prideColors: List<Color> = emptyList()
) {
    val isSeasonal: Boolean get() = season != ActiveSeason.NONE

    fun hairlineBrush(): Brush {
        val colors = when {
            prideColors.isNotEmpty() -> prideColors
            season == ActiveSeason.CHRISTMAS -> listOf(
                XuperCrimsonBright,
                accentSecondary,
                accentPrimary,
                XuperCrimsonBright
            )
            else -> listOf(
                accentPrimary.copy(alpha = 0.25f),
                accentPrimary,
                accentSecondary,
                accentPrimary.copy(alpha = 0.25f)
            )
        }
        return Brush.horizontalGradient(colors)
    }
}

object SeasonalThemeResolver {

    private val prideSpectrum = listOf(
        Color(0xFFFF595E),
        Color(0xFFFF924C),
        Color(0xFFFFCA3A),
        Color(0xFF8AC926),
        Color(0xFF1982C4),
        Color(0xFF9B5DE5)
    )

    private val classicPalette = SeasonalPalette(
        season = ActiveSeason.NONE,
        badgeLabel = "",
        shortBadgeLabel = "",
        splashGreeting = "",
        backgroundResId = null,
        accentPrimary = XuperCrimsonBright,
        accentSecondary = XuperGold,
        ambientGlowTop = XuperCrimsonDark.copy(alpha = 0.24f),
        ambientGlowBottom = CinemaVoid,
        borderHighlight = CinemaBorder,
        badgeBackground = CinemaSurfaceHigh
    )

    private val christmasPalette = SeasonalPalette(
        season = ActiveSeason.CHRISTMAS,
        badgeLabel = "Feliz Navidad",
        shortBadgeLabel = "Navidad",
        splashGreeting = "Celebrando la magia de la Navidad",
        backgroundResId = R.drawable.img_season_christmas,
        accentPrimary = Color(0xFFFBBF24),
        accentSecondary = Color(0xFF22C55E),
        ambientGlowTop = Color(0xFF7F1D1D).copy(alpha = 0.34f),
        ambientGlowBottom = Color(0xFF062C1E).copy(alpha = 0.28f),
        borderHighlight = Color(0xFFFBBF24).copy(alpha = 0.55f),
        badgeBackground = Color(0xFF2A0C10).copy(alpha = 0.88f)
    )

    private val newYearPalette = SeasonalPalette(
        season = ActiveSeason.NEW_YEAR,
        badgeLabel = "¡Feliz Año Nuevo!",
        shortBadgeLabel = "Año Nuevo",
        splashGreeting = "¡Brindemos por un gran Año Nuevo!",
        backgroundResId = R.drawable.img_season_newyear,
        accentPrimary = Color(0xFFFDE047),
        accentSecondary = Color(0xFF818CF8),
        ambientGlowTop = Color(0xFF312E81).copy(alpha = 0.34f),
        ambientGlowBottom = Color(0xFF78350F).copy(alpha = 0.22f),
        borderHighlight = Color(0xFFFDE047).copy(alpha = 0.58f),
        badgeBackground = Color(0xFF19152E).copy(alpha = 0.90f)
    )

    private val pridePalette = SeasonalPalette(
        season = ActiveSeason.PRIDE,
        badgeLabel = "Mes del Orgullo",
        shortBadgeLabel = "Pride",
        splashGreeting = "Cine y televisión para todos",
        backgroundResId = R.drawable.img_season_pride,
        accentPrimary = Color(0xFFF472B6),
        accentSecondary = Color(0xFF38BDF8),
        ambientGlowTop = Color(0xFF4C1D95).copy(alpha = 0.30f),
        ambientGlowBottom = Color(0xFF0F172A).copy(alpha = 0.32f),
        borderHighlight = Color(0xFFE879F9).copy(alpha = 0.55f),
        badgeBackground = Color(0xFF1B1028).copy(alpha = 0.90f),
        prideColors = prideSpectrum
    )

    private val halloweenPalette = SeasonalPalette(
        season = ActiveSeason.HALLOWEEN,
        badgeLabel = "Halloween",
        shortBadgeLabel = "Halloween",
        splashGreeting = "Noches de misterio y cine",
        backgroundResId = R.drawable.img_season_halloween,
        accentPrimary = Color(0xFFF97316),
        accentSecondary = Color(0xFFA855F7),
        ambientGlowTop = Color(0xFF4C1D95).copy(alpha = 0.36f),
        ambientGlowBottom = Color(0xFF7C2D12).copy(alpha = 0.26f),
        borderHighlight = Color(0xFFF97316).copy(alpha = 0.58f),
        badgeBackground = Color(0xFF23112B).copy(alpha = 0.90f)
    )

    private val thanksgivingPalette = SeasonalPalette(
        season = ActiveSeason.THANKSGIVING,
        badgeLabel = "Acción de Gracias",
        shortBadgeLabel = "Gracias",
        splashGreeting = "Compartiendo grandes historias",
        backgroundResId = R.drawable.img_season_thanksgiving,
        accentPrimary = Color(0xFFF59E0B),
        accentSecondary = Color(0xFFEA580C),
        ambientGlowTop = Color(0xFF7C2D12).copy(alpha = 0.38f),
        ambientGlowBottom = Color(0xFF451A03).copy(alpha = 0.30f),
        borderHighlight = Color(0xFFF59E0B).copy(alpha = 0.56f),
        badgeBackground = Color(0xFF281308).copy(alpha = 0.90f)
    )

    fun resolveSeasonForDate(monthOneBased: Int, dayOfMonth: Int): ActiveSeason {
        return when {
            monthOneBased == 12 && dayOfMonth in 1..25 -> ActiveSeason.CHRISTMAS
            (monthOneBased == 12 && dayOfMonth >= 26) || (monthOneBased == 1 && dayOfMonth in 1..3) -> ActiveSeason.NEW_YEAR
            monthOneBased == 7 -> ActiveSeason.PRIDE
            monthOneBased == 10 -> ActiveSeason.HALLOWEEN
            monthOneBased == 11 -> ActiveSeason.THANKSGIVING
            else -> ActiveSeason.NONE
        }
    }

    fun resolveActiveSeason(
        mode: SeasonalThemeMode,
        calendar: Calendar = Calendar.getInstance()
    ): ActiveSeason {
        return when (mode) {
            SeasonalThemeMode.AUTO -> {
                val month = calendar.get(Calendar.MONTH) + 1
                val day = calendar.get(Calendar.DAY_OF_MONTH)
                resolveSeasonForDate(month, day)
            }
            SeasonalThemeMode.OFF -> ActiveSeason.NONE
            SeasonalThemeMode.CHRISTMAS -> ActiveSeason.CHRISTMAS
            SeasonalThemeMode.NEW_YEAR -> ActiveSeason.NEW_YEAR
            SeasonalThemeMode.PRIDE -> ActiveSeason.PRIDE
            SeasonalThemeMode.HALLOWEEN -> ActiveSeason.HALLOWEEN
            SeasonalThemeMode.THANKSGIVING -> ActiveSeason.THANKSGIVING
        }
    }

    fun paletteFor(season: ActiveSeason): SeasonalPalette {
        return when (season) {
            ActiveSeason.NONE -> classicPalette
            ActiveSeason.CHRISTMAS -> christmasPalette
            ActiveSeason.NEW_YEAR -> newYearPalette
            ActiveSeason.PRIDE -> pridePalette
            ActiveSeason.HALLOWEEN -> halloweenPalette
            ActiveSeason.THANKSGIVING -> thanksgivingPalette
        }
    }
}

val LocalSeasonalPalette = staticCompositionLocalOf {
    SeasonalThemeResolver.paletteFor(ActiveSeason.NONE)
}
