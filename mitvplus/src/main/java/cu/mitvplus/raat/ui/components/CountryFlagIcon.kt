package cu.mitvplus.raat.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cu.mitvplus.raat.ui.theme.CinemaBorder
import cu.mitvplus.raat.ui.theme.CinemaSurfaceElevated
import cu.mitvplus.raat.ui.theme.TextPrimary
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun CountryFlagsRow(
    isoCodes: List<String>,
    modifier: Modifier = Modifier,
    flagWidth: Dp = 24.dp,
    flagHeight: Dp = 16.dp
) {
    if (isoCodes.isEmpty()) return
    Row(
        modifier = modifier.testTag("detail_country_flags"),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        isoCodes.take(2).forEach { code ->
            CountryFlagIcon(
                isoCode = code,
                flagWidth = flagWidth,
                flagHeight = flagHeight
            )
        }
    }
}

@Composable
fun CountryFlagIcon(
    isoCode: String,
    modifier: Modifier = Modifier,
    flagWidth: Dp = 24.dp,
    flagHeight: Dp = 16.dp
) {
    val upper = isoCode.trim().uppercase(Locale.ROOT)
    val countryLabel = Locale.Builder().setRegion(upper).build()
        .getDisplayCountry(Locale.forLanguageTag("es"))
        .ifBlank { upper }
    val shape = RoundedCornerShape(3.dp)

    if (upper !in SUPPORTED_FLAG_CODES) {
        Surface(
            modifier = modifier
                .height(flagHeight)
                .semantics { contentDescription = countryLabel },
            shape = shape,
            color = CinemaSurfaceElevated,
            border = BorderStroke(0.8.dp, CinemaBorder)
        ) {
            Box(
                modifier = Modifier.padding(horizontal = 5.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = upper,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = TextPrimary
                )
            }
        }
        return
    }

    Box(
        modifier = modifier
            .width(flagWidth)
            .height(flagHeight)
            .clip(shape)
            .background(Color.Black)
            .border(0.75.dp, Color.White.copy(alpha = 0.28f), shape)
            .semantics { contentDescription = countryLabel }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawNativeFlag(upper)
        }
    }
}

private val SUPPORTED_FLAG_CODES = setOf(
    "US", "GB", "ES", "MX", "CU", "CO", "VE", "EC", "AR", "CL",
    "PE", "BR", "DO", "PR", "CA", "KR", "JP", "CN", "TW", "HK",
    "TR", "FR", "DE", "IT", "PT", "IN", "AU", "NZ", "RU", "SE",
    "NO", "DK", "FI", "IS", "NL", "BE", "IE", "PL", "TH", "IL",
    "CZ", "AT", "CH", "HU", "RO", "GR", "UA", "ZA", "EG", "MA",
    "NG", "PH", "ID", "MY", "SG", "VN", "PK", "IR", "SA", "AE",
    "UY", "PY", "BO", "CR", "PA", "HN", "SV", "GT", "NI", "LU",
    "HR", "RS", "BG", "SK", "SI", "LB", "JO"
)

private val FlagRed = Color(0xFFD52B1E)
private val FlagCrimson = Color(0xFFB22234)
private val FlagBlue = Color(0xFF0038A8)
private val FlagNavy = Color(0xFF012169)
private val FlagSkyBlue = Color(0xFF74ACDF)
private val FlagYellow = Color(0xFFFCD116)
private val FlagGold = Color(0xFFFFCD00)
private val FlagGreen = Color(0xFF006847)
private val FlagBrazilGreen = Color(0xFF009B3A)
private val FlagSaffron = Color(0xFFFF9933)
private val FlagOrange = Color(0xFFFF883E)

private fun DrawScope.drawNativeFlag(code: String) {
    val w = size.width
    val h = size.height
    when (code) {
        "US" -> drawUsFlag(w, h)
        "GB" -> drawUnionJack(w, h, 0f, 0f, w, h)
        "ES" -> {
            drawHorizontalBands(w, h, listOf(FlagRed to 1f, FlagYellow to 2f, FlagRed to 1f))
            drawRect(FlagCrimson, Offset(w * 0.23f, h * 0.36f), Size(w * 0.12f, h * 0.28f))
            drawRect(FlagGold, Offset(w * 0.25f, h * 0.40f), Size(w * 0.08f, h * 0.18f))
        }
        "MX" -> {
            drawVerticalBands(w, h, listOf(FlagGreen, Color.White, FlagRed))
            drawCircle(Color(0xFF7A5230), radius = h * 0.14f, center = Offset(w * 0.5f, h * 0.5f))
        }
        "CU" -> {
            drawStripes(w, h, 5, Color(0xFF002A8F), Color.White)
            drawTriangleLeft(w, h, w * 0.46f, Color(0xFFCF142B))
            drawStar(Offset(w * 0.16f, h * 0.5f), h * 0.17f, Color.White)
        }
        "PR" -> {
            drawStripes(w, h, 5, FlagRed, Color.White)
            drawTriangleLeft(w, h, w * 0.46f, Color(0xFF0050F0))
            drawStar(Offset(w * 0.16f, h * 0.5f), h * 0.17f, Color.White)
        }
        "CO" -> drawHorizontalBands(w, h, listOf(FlagYellow to 2f, FlagBlue to 1f, FlagRed to 1f))
        "VE" -> {
            drawHorizontalBands(w, h, listOf(FlagYellow to 1f, FlagBlue to 1f, FlagRed to 1f))
            for (i in -3..3) {
                val angle = (i * 15f - 90f) * PI / 180.0
                val sx = w * 0.5f + (h * 0.22f) * cos(angle).toFloat()
                val sy = h * 0.62f + (h * 0.15f) * sin(angle).toFloat()
                drawCircle(Color.White, radius = h * 0.025f, center = Offset(sx, sy))
            }
        }
        "EC" -> {
            drawHorizontalBands(w, h, listOf(FlagYellow to 2f, FlagBlue to 1f, FlagRed to 1f))
            drawCircle(Color(0xFF8C6239), radius = h * 0.11f, center = Offset(w * 0.5f, h * 0.5f))
        }
        "AR" -> {
            drawHorizontalBands(w, h, listOf(FlagSkyBlue to 1f, Color.White to 1f, FlagSkyBlue to 1f))
            drawCircle(Color(0xFFF6B40E), radius = h * 0.12f, center = Offset(w * 0.5f, h * 0.5f))
        }
        "CL" -> {
            drawRect(Color.White, Offset.Zero, Size(w, h * 0.5f))
            drawRect(FlagRed, Offset(0f, h * 0.5f), Size(w, h * 0.5f))
            drawRect(FlagBlue, Offset.Zero, Size(w * 0.36f, h * 0.5f))
            drawStar(Offset(w * 0.18f, h * 0.25f), h * 0.14f, Color.White)
        }
        "PE" -> drawVerticalBands(w, h, listOf(FlagRed, Color.White, FlagRed))
        "BR" -> {
            drawRect(FlagBrazilGreen, Offset.Zero, size)
            val diamond = Path().apply {
                moveTo(w * 0.5f, h * 0.12f)
                lineTo(w * 0.88f, h * 0.5f)
                lineTo(w * 0.5f, h * 0.88f)
                lineTo(w * 0.12f, h * 0.5f)
                close()
            }
            drawPath(diamond, FlagYellow)
            drawCircle(Color(0xFF002776), radius = h * 0.22f, center = Offset(w * 0.5f, h * 0.5f))
            drawLine(
                color = Color.White,
                start = Offset(w * 0.36f, h * 0.48f),
                end = Offset(w * 0.64f, h * 0.53f),
                strokeWidth = h * 0.05f
            )
        }
        "DO" -> {
            drawRect(FlagBlue, Offset.Zero, Size(w * 0.5f, h * 0.5f))
            drawRect(FlagRed, Offset(w * 0.5f, 0f), Size(w * 0.5f, h * 0.5f))
            drawRect(FlagRed, Offset(0f, h * 0.5f), Size(w * 0.5f, h * 0.5f))
            drawRect(FlagBlue, Offset(w * 0.5f, h * 0.5f), Size(w * 0.5f, h * 0.5f))
            drawRect(Color.White, Offset(w * 0.42f, 0f), Size(w * 0.16f, h))
            drawRect(Color.White, Offset(0f, h * 0.39f), Size(w, h * 0.22f))
            drawCircle(FlagGreen, radius = h * 0.07f, center = Offset(w * 0.5f, h * 0.5f))
        }
        "CA" -> {
            drawHorizontalBands(w, h, listOf(Color.White to 1f))
            drawRect(Color(0xFFFF0000), Offset.Zero, Size(w * 0.26f, h))
            drawRect(Color(0xFFFF0000), Offset(w * 0.74f, 0f), Size(w * 0.26f, h))
            val leaf = Path().apply {
                moveTo(w * 0.5f, h * 0.16f)
                lineTo(w * 0.56f, h * 0.34f)
                lineTo(w * 0.66f, h * 0.32f)
                lineTo(w * 0.61f, h * 0.50f)
                lineTo(w * 0.67f, h * 0.57f)
                lineTo(w * 0.53f, h * 0.64f)
                lineTo(w * 0.52f, h * 0.82f)
                lineTo(w * 0.48f, h * 0.82f)
                lineTo(w * 0.47f, h * 0.64f)
                lineTo(w * 0.33f, h * 0.57f)
                lineTo(w * 0.39f, h * 0.50f)
                lineTo(w * 0.34f, h * 0.32f)
                lineTo(w * 0.44f, h * 0.34f)
                close()
            }
            drawPath(leaf, Color(0xFFFF0000))
        }
        "KR" -> {
            drawRect(Color.White, Offset.Zero, size)
            drawArc(
                color = Color(0xFFCD2E3A),
                startAngle = 180f,
                sweepAngle = 180f,
                useCenter = true,
                topLeft = Offset(w * 0.5f - h * 0.24f, h * 0.26f),
                size = Size(h * 0.48f, h * 0.48f)
            )
            drawArc(
                color = Color(0xFF0047A0),
                startAngle = 0f,
                sweepAngle = 180f,
                useCenter = true,
                topLeft = Offset(w * 0.5f - h * 0.24f, h * 0.26f),
                size = Size(h * 0.48f, h * 0.48f)
            )
            val barStroke = h * 0.055f
            drawLine(Color.Black, Offset(w * 0.18f, h * 0.28f), Offset(w * 0.28f, h * 0.16f), barStroke)
            drawLine(Color.Black, Offset(w * 0.72f, h * 0.16f), Offset(w * 0.82f, h * 0.28f), barStroke)
            drawLine(Color.Black, Offset(w * 0.18f, h * 0.72f), Offset(w * 0.28f, h * 0.84f), barStroke)
            drawLine(Color.Black, Offset(w * 0.72f, h * 0.84f), Offset(w * 0.82f, h * 0.72f), barStroke)
        }
        "JP" -> {
            drawRect(Color.White, Offset.Zero, size)
            drawCircle(Color(0xFFBC002D), radius = h * 0.28f, center = Offset(w * 0.5f, h * 0.5f))
        }
        "CN" -> {
            drawRect(Color(0xFFDE2910), Offset.Zero, size)
            drawStar(Offset(w * 0.20f, h * 0.30f), h * 0.16f, Color(0xFFFFDE00))
            drawCircle(Color(0xFFFFDE00), radius = h * 0.04f, center = Offset(w * 0.35f, h * 0.16f))
            drawCircle(Color(0xFFFFDE00), radius = h * 0.04f, center = Offset(w * 0.40f, h * 0.28f))
            drawCircle(Color(0xFFFFDE00), radius = h * 0.04f, center = Offset(w * 0.39f, h * 0.42f))
            drawCircle(Color(0xFFFFDE00), radius = h * 0.04f, center = Offset(w * 0.34f, h * 0.52f))
        }
        "TW" -> {
            drawRect(Color(0xFFFE0000), Offset.Zero, size)
            drawRect(Color(0xFF000095), Offset.Zero, Size(w * 0.46f, h * 0.5f))
            drawCircle(Color.White, radius = h * 0.14f, center = Offset(w * 0.23f, h * 0.25f))
        }
        "HK" -> {
            drawRect(Color(0xFFDE2910), Offset.Zero, size)
            for (i in 0 until 5) {
                val a = i * 72.0 * PI / 180.0
                drawCircle(
                    Color.White,
                    radius = h * 0.10f,
                    center = Offset(w * 0.5f + h * 0.14f * cos(a).toFloat(), h * 0.5f + h * 0.14f * sin(a).toFloat())
                )
            }
        }
        "TR" -> {
            drawRect(Color(0xFFE30A17), Offset.Zero, size)
            drawCircle(Color.White, radius = h * 0.24f, center = Offset(w * 0.36f, h * 0.5f))
            drawCircle(Color(0xFFE30A17), radius = h * 0.19f, center = Offset(w * 0.42f, h * 0.5f))
            drawStar(Offset(w * 0.62f, h * 0.5f), h * 0.13f, Color.White)
        }
        "FR" -> drawVerticalBands(w, h, listOf(Color(0xFF0055A4), Color.White, Color(0xFFEF4135)))
        "DE" -> drawHorizontalBands(w, h, listOf(Color.Black to 1f, Color(0xFFDD0000) to 1f, Color(0xFFFFCE00) to 1f))
        "IT" -> drawVerticalBands(w, h, listOf(Color(0xFF009246), Color.White, Color(0xFFCE2B37)))
        "PT" -> {
            drawRect(Color(0xFF006600), Offset.Zero, Size(w * 0.4f, h))
            drawRect(Color(0xFFFF0000), Offset(w * 0.4f, 0f), Size(w * 0.6f, h))
            drawCircle(FlagYellow, radius = h * 0.18f, center = Offset(w * 0.4f, h * 0.5f))
            drawCircle(FlagBlue, radius = h * 0.10f, center = Offset(w * 0.4f, h * 0.5f))
        }
        "IN" -> {
            drawHorizontalBands(w, h, listOf(FlagSaffron to 1f, Color.White to 1f, Color(0xFF138808) to 1f))
            drawCircle(Color(0xFF000080), radius = h * 0.12f, center = Offset(w * 0.5f, h * 0.5f), style = Stroke(h * 0.04f))
        }
        "AU" -> {
            drawRect(FlagNavy, Offset.Zero, size)
            drawUnionJack(w, h, 0f, 0f, w * 0.48f, h * 0.52f)
            drawStar(Offset(w * 0.24f, h * 0.76f), h * 0.13f, Color.White)
            drawCircle(Color.White, radius = h * 0.045f, center = Offset(w * 0.72f, h * 0.24f))
            drawCircle(Color.White, radius = h * 0.045f, center = Offset(w * 0.84f, h * 0.42f))
            drawCircle(Color.White, radius = h * 0.045f, center = Offset(w * 0.62f, h * 0.50f))
            drawCircle(Color.White, radius = h * 0.045f, center = Offset(w * 0.74f, h * 0.78f))
        }
        "NZ" -> {
            drawRect(FlagNavy, Offset.Zero, size)
            drawUnionJack(w, h, 0f, 0f, w * 0.48f, h * 0.52f)
            drawCircle(Color(0xFFCC142B), radius = h * 0.055f, center = Offset(w * 0.73f, h * 0.24f))
            drawCircle(Color(0xFFCC142B), radius = h * 0.055f, center = Offset(w * 0.84f, h * 0.43f))
            drawCircle(Color(0xFFCC142B), radius = h * 0.055f, center = Offset(w * 0.63f, h * 0.48f))
            drawCircle(Color(0xFFCC142B), radius = h * 0.055f, center = Offset(w * 0.74f, h * 0.78f))
        }
        "RU" -> drawHorizontalBands(w, h, listOf(Color.White to 1f, FlagBlue to 1f, FlagRed to 1f))
        "SE" -> drawNordicCross(w, h, Color(0xFF006AA7), Color(0xFFFECC00), null)
        "NO" -> drawNordicCross(w, h, Color(0xFFBA0C2F), Color(0xFF00205B), Color.White)
        "DK" -> drawNordicCross(w, h, Color(0xFFC60C30), Color.White, null)
        "FI" -> drawNordicCross(w, h, Color.White, Color(0xFF002F6C), null)
        "IS" -> drawNordicCross(w, h, Color(0xFF02529C), Color(0xFFDC1E35), Color.White)
        "NL" -> drawHorizontalBands(w, h, listOf(Color(0xFFAE1C28) to 1f, Color.White to 1f, Color(0xFF21468B) to 1f))
        "BE" -> drawVerticalBands(w, h, listOf(Color.Black, Color(0xFFFDDA24), Color(0xFFEF3340)))
        "IE" -> drawVerticalBands(w, h, listOf(Color(0xFF169B62), Color.White, FlagOrange))
        "PL" -> drawHorizontalBands(w, h, listOf(Color.White to 1f, Color(0xFFDC143C) to 1f))
        "TH" -> drawHorizontalBands(
            w, h,
            listOf(
                Color(0xFFA51931) to 1f,
                Color.White to 1f,
                Color(0xFF2D2A4A) to 2f,
                Color.White to 1f,
                Color(0xFFA51931) to 1f
            )
        )
        "IL" -> {
            drawRect(Color.White, Offset.Zero, size)
            drawRect(FlagBlue, Offset(0f, h * 0.14f), Size(w, h * 0.14f))
            drawRect(FlagBlue, Offset(0f, h * 0.72f), Size(w, h * 0.14f))
            drawStar(Offset(w * 0.5f, h * 0.5f), h * 0.16f, FlagBlue)
        }
        "CZ" -> {
            drawHorizontalBands(w, h, listOf(Color.White to 1f, Color(0xFFD7141A) to 1f))
            drawTriangleLeft(w, h, w * 0.45f, Color(0xFF11457E))
        }
        "AT" -> drawHorizontalBands(w, h, listOf(Color(0xFFED2939) to 1f, Color.White to 1f, Color(0xFFED2939) to 1f))
        "CH" -> {
            drawRect(Color(0xFFFF0000), Offset.Zero, size)
            drawRect(Color.White, Offset(w * 0.42f, h * 0.22f), Size(w * 0.16f, h * 0.56f))
            drawRect(Color.White, Offset(w * 0.30f, h * 0.40f), Size(w * 0.40f, h * 0.20f))
        }
        "HU" -> drawHorizontalBands(w, h, listOf(Color(0xFFCD2A3E) to 1f, Color.White to 1f, Color(0xFF436F4D) to 1f))
        "RO" -> drawVerticalBands(w, h, listOf(Color(0xFF002B7F), FlagYellow, Color(0xFFCE1126)))
        "GR" -> {
            drawStripes(w, h, 9, Color(0xFF0D5EAF), Color.White)
            drawRect(Color(0xFF0D5EAF), Offset.Zero, Size(w * 0.40f, h * 0.55f))
            drawRect(Color.White, Offset(w * 0.16f, 0f), Size(w * 0.08f, h * 0.55f))
            drawRect(Color.White, Offset(0f, h * 0.22f), Size(w * 0.40f, h * 0.11f))
        }
        "UA" -> drawHorizontalBands(w, h, listOf(Color(0xFF0057B7) to 1f, Color(0xFFFFD700) to 1f))
        "ZA" -> {
            drawHorizontalBands(w, h, listOf(Color(0xFFE03C31) to 1f, Color.White to 0.3f, Color(0xFF001489) to 1f))
            drawLine(Color(0xFF007749), Offset(0f, 0f), Offset(w * 0.5f, h * 0.5f), h * 0.24f)
            drawLine(Color(0xFF007749), Offset(0f, h), Offset(w * 0.5f, h * 0.5f), h * 0.24f)
            drawLine(Color(0xFF007749), Offset(w * 0.45f, h * 0.5f), Offset(w, h * 0.5f), h * 0.24f)
            drawTriangleLeft(w, h, w * 0.34f, Color.Black)
        }
        "EG" -> {
            drawHorizontalBands(w, h, listOf(Color(0xFFCE1126) to 1f, Color.White to 1f, Color.Black to 1f))
            drawCircle(Color(0xFFC09300), radius = h * 0.10f, center = Offset(w * 0.5f, h * 0.5f))
        }
        "MA" -> {
            drawRect(Color(0xFFC1272D), Offset.Zero, size)
            drawStar(Offset(w * 0.5f, h * 0.5f), h * 0.20f, Color(0xFF006233))
        }
        "NG" -> drawVerticalBands(w, h, listOf(Color(0xFF008751), Color.White, Color(0xFF008751)))
        "PH" -> {
            drawHorizontalBands(w, h, listOf(FlagBlue to 1f, FlagRed to 1f))
            drawTriangleLeft(w, h, w * 0.42f, Color.White)
            drawCircle(FlagYellow, radius = h * 0.11f, center = Offset(w * 0.16f, h * 0.5f))
        }
        "ID" -> drawHorizontalBands(w, h, listOf(Color(0xFFFF0000) to 1f, Color.White to 1f))
        "MY" -> {
            drawStripes(w, h, 9, Color(0xFFCC0001), Color.White)
            drawRect(Color(0xFF010066), Offset.Zero, Size(w * 0.48f, h * 0.55f))
            drawCircle(Color(0xFFFFCC00), radius = h * 0.14f, center = Offset(w * 0.21f, h * 0.27f))
        }
        "SG" -> {
            drawHorizontalBands(w, h, listOf(Color(0xFFEF3340) to 1f, Color.White to 1f))
            drawCircle(Color.White, radius = h * 0.14f, center = Offset(w * 0.20f, h * 0.25f))
            drawCircle(Color(0xFFEF3340), radius = h * 0.11f, center = Offset(w * 0.24f, h * 0.25f))
        }
        "VN" -> {
            drawRect(Color(0xFFDA251D), Offset.Zero, size)
            drawStar(Offset(w * 0.5f, h * 0.5f), h * 0.24f, Color(0xFFFFFF00))
        }
        "PK" -> {
            drawRect(Color.White, Offset.Zero, Size(w * 0.25f, h))
            drawRect(Color(0xFF01411C), Offset(w * 0.25f, 0f), Size(w * 0.75f, h))
            drawCircle(Color.White, radius = h * 0.20f, center = Offset(w * 0.62f, h * 0.5f))
            drawCircle(Color(0xFF01411C), radius = h * 0.16f, center = Offset(w * 0.67f, h * 0.47f))
        }
        "IR" -> drawHorizontalBands(w, h, listOf(Color(0xFF239F40) to 1f, Color.White to 1f, Color(0xFFDA0000) to 1f))
        "SA" -> {
            drawRect(Color(0xFF006C35), Offset.Zero, size)
            drawLine(Color.White, Offset(w * 0.26f, h * 0.66f), Offset(w * 0.74f, h * 0.66f), h * 0.08f)
            drawLine(Color.White, Offset(w * 0.30f, h * 0.42f), Offset(w * 0.70f, h * 0.42f), h * 0.10f)
        }
        "AE" -> {
            drawHorizontalBands(w, h, listOf(Color(0xFF00732F) to 1f, Color.White to 1f, Color.Black to 1f))
            drawRect(Color(0xFFFF0000), Offset.Zero, Size(w * 0.26f, h))
        }
        "UY" -> {
            drawStripes(w, h, 9, Color.White, Color(0xFF0038A8))
            drawRect(Color.White, Offset.Zero, Size(w * 0.40f, h * 0.55f))
            drawCircle(FlagYellow, radius = h * 0.15f, center = Offset(w * 0.20f, h * 0.28f))
        }
        "PY" -> {
            drawHorizontalBands(w, h, listOf(FlagRed to 1f, Color.White to 1f, FlagBlue to 1f))
            drawCircle(FlagGold, radius = h * 0.09f, center = Offset(w * 0.5f, h * 0.5f))
        }
        "BO" -> drawHorizontalBands(w, h, listOf(FlagRed to 1f, FlagYellow to 1f, FlagGreen to 1f))
        "CR" -> drawHorizontalBands(
            w, h,
            listOf(
                Color(0xFF002B7F) to 1f,
                Color.White to 1f,
                Color(0xFFCE1126) to 2f,
                Color.White to 1f,
                Color(0xFF002B7F) to 1f
            )
        )
        "PA" -> {
            drawRect(Color.White, Offset.Zero, Size(w * 0.5f, h * 0.5f))
            drawRect(Color(0xFFD21034), Offset(w * 0.5f, 0f), Size(w * 0.5f, h * 0.5f))
            drawRect(Color(0xFF005293), Offset(0f, h * 0.5f), Size(w * 0.5f, h * 0.5f))
            drawRect(Color.White, Offset(w * 0.5f, h * 0.5f), Size(w * 0.5f, h * 0.5f))
            drawStar(Offset(w * 0.25f, h * 0.25f), h * 0.13f, Color(0xFF005293))
            drawStar(Offset(w * 0.75f, h * 0.75f), h * 0.13f, Color(0xFFD21034))
        }
        "HN" -> {
            drawHorizontalBands(w, h, listOf(Color(0xFF00BCE4) to 1f, Color.White to 1f, Color(0xFF00BCE4) to 1f))
            drawCircle(Color(0xFF00BCE4), radius = h * 0.05f, center = Offset(w * 0.5f, h * 0.5f))
        }
        "SV", "NI" -> {
            drawHorizontalBands(w, h, listOf(Color(0xFF0F47AF) to 1f, Color.White to 1f, Color(0xFF0F47AF) to 1f))
            drawCircle(FlagGold, radius = h * 0.09f, center = Offset(w * 0.5f, h * 0.5f))
        }
        "GT" -> {
            drawVerticalBands(w, h, listOf(Color(0xFF4997D0), Color.White, Color(0xFF4997D0)))
            drawCircle(FlagGreen, radius = h * 0.10f, center = Offset(w * 0.5f, h * 0.5f))
        }
        "LU" -> drawHorizontalBands(w, h, listOf(Color(0xFFEF3340) to 1f, Color.White to 1f, Color(0xFF00A3E0) to 1f))
        "HR" -> {
            drawHorizontalBands(w, h, listOf(Color(0xFFFF0000) to 1f, Color.White to 1f, Color(0xFF171796) to 1f))
            drawRect(Color(0xFFFF0000), Offset(w * 0.42f, h * 0.30f), Size(w * 0.16f, h * 0.38f))
        }
        "RS" -> drawHorizontalBands(w, h, listOf(Color(0xFFC6363C) to 1f, Color(0xFF0C4076) to 1f, Color.White to 1f))
        "BG" -> drawHorizontalBands(w, h, listOf(Color.White to 1f, Color(0xFF00966E) to 1f, Color(0xFFD62612) to 1f))
        "SK", "SI" -> {
            drawHorizontalBands(w, h, listOf(Color.White to 1f, Color(0xFF0B4EA2) to 1f, Color(0xFFEE1C25) to 1f))
            drawCircle(Color(0xFFEE1C25), radius = h * 0.11f, center = Offset(w * 0.32f, h * 0.45f))
        }
        "LB" -> {
            drawHorizontalBands(w, h, listOf(Color(0xFFED1C24) to 1f, Color.White to 2f, Color(0xFFED1C24) to 1f))
            drawCircle(Color(0xFF00A651), radius = h * 0.15f, center = Offset(w * 0.5f, h * 0.5f))
        }
        "JO" -> {
            drawHorizontalBands(w, h, listOf(Color.Black to 1f, Color.White to 1f, Color(0xFF007A3D) to 1f))
            drawTriangleLeft(w, h, w * 0.42f, Color(0xFFCE1126))
        }
    }
}

private fun DrawScope.drawHorizontalBands(
    w: Float,
    h: Float,
    bands: List<Pair<Color, Float>>
) {
    val totalWeight = bands.sumOf { it.second.toDouble() }.toFloat().coerceAtLeast(1f)
    var y = 0f
    bands.forEach { (color, weight) ->
        val bandH = h * (weight / totalWeight)
        drawRect(color = color, topLeft = Offset(0f, y), size = Size(w, bandH + 0.5f))
        y += bandH
    }
}

private fun DrawScope.drawVerticalBands(
    w: Float,
    h: Float,
    colors: List<Color>
) {
    val bandW = w / colors.size.coerceAtLeast(1)
    colors.forEachIndexed { idx, color ->
        drawRect(color = color, topLeft = Offset(idx * bandW, 0f), size = Size(bandW + 0.5f, h))
    }
}

private fun DrawScope.drawStripes(
    w: Float,
    h: Float,
    count: Int,
    first: Color,
    second: Color
) {
    val stripeH = h / count.coerceAtLeast(1)
    for (i in 0 until count) {
        drawRect(
            color = if (i % 2 == 0) first else second,
            topLeft = Offset(0f, i * stripeH),
            size = Size(w, stripeH + 0.5f)
        )
    }
}

private fun DrawScope.drawTriangleLeft(w: Float, h: Float, tipX: Float, color: Color) {
    val path = Path().apply {
        moveTo(0f, 0f)
        lineTo(tipX.coerceAtMost(w), h * 0.5f)
        lineTo(0f, h)
        close()
    }
    drawPath(path, color)
}

private fun DrawScope.drawNordicCross(
    w: Float,
    h: Float,
    bg: Color,
    cross: Color,
    fimbriation: Color?
) {
    drawRect(bg, Offset.Zero, Size(w, h))
    if (fimbriation != null) {
        drawRect(fimbriation, Offset(w * 0.27f, 0f), Size(w * 0.19f, h))
        drawRect(fimbriation, Offset(0f, h * 0.34f), Size(w, h * 0.32f))
    }
    drawRect(cross, Offset(w * 0.30f, 0f), Size(w * 0.13f, h))
    drawRect(cross, Offset(0f, h * 0.40f), Size(w, h * 0.20f))
}

private fun DrawScope.drawUsFlag(w: Float, h: Float) {
    drawStripes(w, h, 9, FlagCrimson, Color.White)
    val cw = w * 0.44f
    val ch = h * (5f / 9f)
    drawRect(Color(0xFF3C3B6E), Offset.Zero, Size(cw, ch))
    for (r in 0..2) {
        for (c in 0..3) {
            drawCircle(
                Color.White,
                radius = h * 0.032f,
                center = Offset(cw * (0.16f + c * 0.22f), ch * (0.20f + r * 0.30f))
            )
        }
    }
}

private fun DrawScope.drawUnionJack(
    @Suppress("UNUSED_PARAMETER") totalW: Float,
    @Suppress("UNUSED_PARAMETER") totalH: Float,
    x: Float,
    y: Float,
    w: Float,
    h: Float
) {
    drawRect(FlagNavy, Offset(x, y), Size(w, h))
    drawLine(Color.White, Offset(x, y), Offset(x + w, y + h), h * 0.20f)
    drawLine(Color.White, Offset(x + w, y), Offset(x, y + h), h * 0.20f)
    drawLine(Color(0xFFC8102E), Offset(x, y), Offset(x + w, y + h), h * 0.10f)
    drawLine(Color(0xFFC8102E), Offset(x + w, y), Offset(x, y + h), h * 0.10f)
    drawRect(Color.White, Offset(x + w * 0.39f, y), Size(w * 0.22f, h))
    drawRect(Color.White, Offset(x, y + h * 0.35f), Size(w, h * 0.30f))
    drawRect(Color(0xFFC8102E), Offset(x + w * 0.43f, y), Size(w * 0.14f, h))
    drawRect(Color(0xFFC8102E), Offset(x, y + h * 0.41f), Size(w, h * 0.18f))
}

private fun DrawScope.drawStar(center: Offset, radius: Float, color: Color) {
    val path = Path()
    val innerRadius = radius * 0.40f
    for (i in 0 until 10) {
        val r = if (i % 2 == 0) radius else innerRadius
        val angle = (-90.0 + i * 36.0) * PI / 180.0
        val px = center.x + r * cos(angle).toFloat()
        val py = center.y + r * sin(angle).toFloat()
        if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
    }
    path.close()
    drawPath(path, color)
}
