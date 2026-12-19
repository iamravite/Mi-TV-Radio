package cu.mitvplus.raat.ui.components

import android.graphics.Bitmap
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import cu.mitvplus.raat.BuildConfig
import cu.mitvplus.raat.R
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.portal.PosterRescueResolver
import cu.mitvplus.raat.ui.theme.CinemaBorder
import cu.mitvplus.raat.ui.theme.CinemaScrimDeep
import cu.mitvplus.raat.ui.theme.CinemaSurface
import cu.mitvplus.raat.ui.theme.CinemaSurfaceElevated
import cu.mitvplus.raat.ui.theme.CinemaSurfaceHigh
import cu.mitvplus.raat.ui.theme.FocusRingWhite
import cu.mitvplus.raat.ui.theme.TextMuted
import cu.mitvplus.raat.ui.theme.TextPrimary
import cu.mitvplus.raat.ui.theme.TextSecondary
import cu.mitvplus.raat.ui.theme.AppCrimson
import cu.mitvplus.raat.ui.theme.AppCrimsonBright
import cu.mitvplus.raat.ui.theme.AppCrimsonDark
import cu.mitvplus.raat.ui.theme.AppGold
import cu.mitvplus.raat.ui.theme.AppGoldDeep
import kotlinx.coroutines.delay

/**
 * Prevents KEYCODE_BACK ACTION_UP from leaking to an underlying screen/host after
 * the active modal or overlay already handled ACTION_DOWN and unmounted, and prevents
 * Compose FocusDirection.Exit inside focusGroup containers from eating the first Back press.
 */
object TvKeyBackGuard {
    private var lastHandledBackDownMs: Long = -1L
    private var awaitingHandledBackUp: Boolean = false

    fun markBackHandledNow() {
        lastHandledBackDownMs = SystemClock.uptimeMillis()
        awaitingHandledBackUp = true
    }

    fun consumeLeakedBackCallbackIfPending(): Boolean {
        if (!awaitingHandledBackUp) return false
        val delta = SystemClock.uptimeMillis() - lastHandledBackDownMs
        awaitingHandledBackUp = false
        return delta in 0L..4_500L
    }

    fun shouldConsumeFollowUpKeyEvent(nativeEvent: KeyEvent): Boolean {
        val code = nativeEvent.keyCode
        if (code != KeyEvent.KEYCODE_BACK && code != KeyEvent.KEYCODE_ESCAPE) {
            return false
        }
        if (nativeEvent.action == KeyEvent.ACTION_DOWN) {
            if (nativeEvent.repeatCount > 0) {
                return true
            }
            // A fresh non-repeat key press supersedes any unconsumed previous UP
            awaitingHandledBackUp = false
            return false
        }
        if (nativeEvent.action == KeyEvent.ACTION_UP && awaitingHandledBackUp) {
            val delta = SystemClock.uptimeMillis() - lastHandledBackDownMs
            awaitingHandledBackUp = false
            if (delta in 0L..4_500L) {
                return true
            }
        }
        return false
    }
}

fun Modifier.tvHandleBackPress(
    enabled: Boolean = true,
    onBack: () -> Unit
): Modifier = onPreviewKeyEvent { keyEvent ->
    val native = keyEvent.nativeKeyEvent
    val code = native.keyCode
    if (code != KeyEvent.KEYCODE_BACK && code != KeyEvent.KEYCODE_ESCAPE) {
        return@onPreviewKeyEvent false
    }
    if (TvKeyBackGuard.shouldConsumeFollowUpKeyEvent(native)) {
        return@onPreviewKeyEvent true
    }
    if (!enabled) return@onPreviewKeyEvent false
    if (native.action == KeyEvent.ACTION_DOWN) {
        if (native.repeatCount == 0) {
            TvKeyBackGuard.markBackHandledNow()
            onBack()
        }
        return@onPreviewKeyEvent true
    }
    false
}

fun Modifier.tvSafeDirectionalFocus(
    enabled: Boolean = true,
    onUp: (() -> Boolean)? = null,
    onDown: (() -> Boolean)? = null,
    onLeft: (() -> Boolean)? = null,
    onRight: (() -> Boolean)? = null
): Modifier {
    if (!enabled) return this
    return onPreviewKeyEvent { keyEvent ->
        val native = keyEvent.nativeKeyEvent
        if (native.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
        when (native.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> onUp?.invoke() ?: false
            KeyEvent.KEYCODE_DPAD_DOWN -> onDown?.invoke() ?: false
            KeyEvent.KEYCODE_DPAD_LEFT -> onLeft?.invoke() ?: false
            KeyEvent.KEYCODE_DPAD_RIGHT -> onRight?.invoke() ?: false
            else -> false
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.tvTrapFocusGroup(): Modifier = this
    .focusProperties {
        exit = { FocusRequester.Cancel }
    }
    .focusGroup()

suspend fun FocusRequester.requestFocusReliable(maxAttempts: Int = 6): Boolean {
    val waits = longArrayOf(0L, 16L, 35L, 60L, 100L, 160L)
    for (i in 0 until maxAttempts.coerceAtMost(waits.size)) {
        if (waits[i] > 0L) delay(waits[i])
        withFrameNanos { }
        val ok = runCatching {
            requestFocus()
            true
        }.getOrDefault(false)
        if (ok) return true
    }
    return false
}

fun Modifier.tvLeftEdgeBackTo(
    enabled: Boolean = true,
    initialIsLeftEdge: Boolean = false,
    onLeftEdge: () -> Unit
): Modifier = composed {
    if (!enabled) return@composed this
    var isLeftEdge by remember { mutableStateOf(initialIsLeftEdge) }
    this
        .onGloballyPositioned { coords ->
            if (coords.isAttached) {
                isLeftEdge = coords.positionInParent().x < 16f
            }
        }
        .onPreviewKeyEvent { keyEvent ->
            val native = keyEvent.nativeKeyEvent
            if (native.action == KeyEvent.ACTION_DOWN &&
                native.keyCode == KeyEvent.KEYCODE_DPAD_LEFT &&
                isLeftEdge
            ) {
                onLeftEdge()
                return@onPreviewKeyEvent true
            }
            false
        }
}

@Composable
fun YouTubeLogoIcon(
    modifier: Modifier = Modifier,
    width: Dp = 20.dp,
    height: Dp = 14.dp,
    highlightBorder: Boolean = false
) {
    Canvas(modifier = modifier.size(width = width, height = height)) {
        val w = size.width
        val h = size.height
        val cornerRadius = h * 0.28f
        drawRoundRect(
            color = Color(0xFFFF0000),
            cornerRadius = CornerRadius(cornerRadius, cornerRadius)
        )
        if (highlightBorder) {
            drawRoundRect(
                color = Color.White.copy(alpha = 0.55f),
                cornerRadius = CornerRadius(cornerRadius, cornerRadius),
                style = Stroke(width = 1.dp.toPx())
            )
        }
        val triLeft = w * 0.40f
        val triRight = w * 0.67f
        val triTop = h * 0.27f
        val triBottom = h * 0.73f
        val triMidY = h * 0.50f
        val playPath = Path().apply {
            moveTo(triLeft, triTop)
            lineTo(triRight, triMidY)
            lineTo(triLeft, triBottom)
            close()
        }
        drawPath(path = playPath, color = Color.White)
    }
}

val YouTubeMenuIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "YouTubeMenu",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(
            fill = SolidColor(Color.Black),
            pathFillType = PathFillType.EvenOdd
        ) {
            // Classic YouTube rounded-rectangle play button silhouette
            moveTo(21.58f, 7.19f)
            curveTo(21.35f, 6.33f, 20.67f, 5.65f, 19.81f, 5.42f)
            curveTo(18.25f, 5.0f, 12.0f, 5.0f, 12.0f, 5.0f)
            curveTo(12.0f, 5.0f, 5.75f, 5.0f, 4.19f, 5.42f)
            curveTo(3.33f, 5.65f, 2.65f, 6.33f, 2.42f, 7.19f)
            curveTo(2.0f, 8.75f, 2.0f, 12.0f, 2.0f, 12.0f)
            curveTo(2.0f, 12.0f, 2.0f, 15.25f, 2.42f, 16.81f)
            curveTo(2.65f, 17.67f, 3.33f, 18.35f, 4.19f, 18.58f)
            curveTo(5.75f, 19.0f, 12.0f, 19.0f, 12.0f, 19.0f)
            curveTo(12.0f, 19.0f, 18.25f, 19.0f, 19.81f, 18.58f)
            curveTo(20.67f, 18.35f, 21.35f, 17.67f, 21.58f, 16.81f)
            curveTo(22.0f, 15.25f, 22.0f, 12.0f, 22.0f, 12.0f)
            curveTo(22.0f, 12.0f, 22.0f, 8.75f, 21.58f, 7.19f)
            close()
            // Hollow play triangle inside
            moveTo(10.0f, 15.0f)
            lineTo(15.19f, 12.0f)
            lineTo(10.0f, 9.0f)
            close()
        }
    }.build()
}

/**
 * Unified MiTVPlus TV Pill / Button:
 * single consistent focus treatment (crimson gradient + luminous white focus ring + smooth scale),
 * optimized for TV remote D-pad navigation and compact screen boundaries without clipping letters.
 */
@Composable
fun AppPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String,
    icon: ImageVector? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    isSelected: Boolean = false,
    isGoldAccent: Boolean = false,
    fontSize: androidx.compose.ui.unit.TextUnit = androidx.compose.ui.unit.TextUnit.Unspecified,
    maxLines: Int = 1,
    overflow: TextOverflow = TextOverflow.Clip,
    horizontalArrangement: Arrangement.Horizontal = Arrangement.Center,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
    minHeight: Dp = 40.dp
) {
    var isFocused by remember { mutableStateOf(false) }
    val isTv = !BuildConfig.IS_MOBILE
    val targetBorderColor = when {
        isFocused -> FocusRingWhite
        isSelected -> AppCrimsonBright
        else -> CinemaBorder
    }
    val borderColor = if (isTv) {
        targetBorderColor
    } else {
        val animated by animateColorAsState(
            targetValue = targetBorderColor,
            animationSpec = tween(90),
            label = "pillBorder"
        )
        animated
    }
    val solidBgColor = when {
        isFocused && isGoldAccent -> AppGoldDeep
        isFocused -> AppCrimsonBright
        isSelected -> AppCrimsonDark
        else -> CinemaSurfaceElevated
    }
    val bgModifier = if (isTv) {
        Modifier.background(solidBgColor)
    } else {
        val bgBrush = when {
            isFocused && isGoldAccent -> Brush.horizontalGradient(listOf(AppGoldDeep, AppCrimsonDark))
            isFocused -> Brush.horizontalGradient(listOf(AppCrimsonBright, AppCrimsonDark))
            isSelected -> Brush.horizontalGradient(listOf(AppCrimson.copy(alpha = 0.85f), AppCrimsonDark.copy(alpha = 0.9f)))
            else -> Brush.horizontalGradient(listOf(CinemaSurfaceElevated, CinemaSurface))
        }
        Modifier.background(bgBrush)
    }

    val baseStyle = MaterialTheme.typography.labelLarge
    val textStyle = if (fontSize != androidx.compose.ui.unit.TextUnit.Unspecified) {
        baseStyle.copy(fontSize = fontSize, lineHeight = (fontSize.value + 4f).sp)
    } else {
        baseStyle
    }

    Box(
        modifier = modifier
            .testTag(testTag)
            .zIndex(if (isFocused) 2f else 0f)
            .then(
                if (isTv) {
                    Modifier
                } else {
                    val scale = if (isFocused) 1.04f else 1f
                    Modifier.graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
                }
            )
            .defaultMinSize(minWidth = 36.dp, minHeight = minHeight)
            .clip(RoundedCornerShape(10.dp))
            .then(bgModifier)
            .border(
                width = if (isFocused) 2.5.dp else 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(10.dp)
            )
            .onFocusChanged { isFocused = it.isFocused }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(contentPadding),
        contentAlignment = if (horizontalArrangement == Arrangement.Start) Alignment.CenterStart else Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = horizontalArrangement
        ) {
            if (leadingContent != null) {
                leadingContent()
                Spacer(modifier = Modifier.width(8.dp))
            } else if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = when {
                        isFocused || isSelected -> TextPrimary
                        isGoldAccent -> AppGold
                        else -> TextSecondary
                    },
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
            }
            Text(
                text = text,
                style = textStyle,
                color = if (isFocused || isSelected) TextPrimary else TextSecondary,
                maxLines = maxLines,
                softWrap = maxLines > 1,
                overflow = overflow
            )
        }
    }
}

@Composable
fun AppIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    isSelected: Boolean = false,
    isGoldAccent: Boolean = false
) {
    var isFocused by remember { mutableStateOf(false) }
    val isTv = !BuildConfig.IS_MOBILE
    val targetBorderColor = when {
        isFocused -> FocusRingWhite
        isSelected && isGoldAccent -> AppGold
        isSelected -> AppCrimsonBright
        else -> CinemaBorder
    }
    val borderColor = if (isTv) {
        targetBorderColor
    } else {
        val animated by animateColorAsState(
            targetValue = targetBorderColor,
            animationSpec = tween(90),
            label = "iconBtnBorder"
        )
        animated
    }
    val bgModifier = if (isTv) {
        val solidColor = when {
            isFocused && isGoldAccent -> AppGoldDeep
            isFocused -> AppCrimsonBright
            isSelected && isGoldAccent -> AppGoldDeep
            isSelected -> AppCrimsonDark
            else -> CinemaSurfaceElevated
        }
        Modifier.background(solidColor)
    } else {
        val bgBrush = when {
            isFocused && isGoldAccent -> Brush.horizontalGradient(listOf(AppGoldDeep, AppCrimsonDark))
            isFocused -> Brush.horizontalGradient(listOf(AppCrimsonBright, AppCrimsonDark))
            isSelected && isGoldAccent -> Brush.horizontalGradient(listOf(AppGoldDeep.copy(alpha = 0.85f), CinemaSurfaceElevated))
            isSelected -> Brush.horizontalGradient(listOf(AppCrimson.copy(alpha = 0.85f), AppCrimsonDark.copy(alpha = 0.9f)))
            else -> Brush.horizontalGradient(listOf(CinemaSurfaceElevated, CinemaSurface))
        }
        Modifier.background(bgBrush)
    }

    Box(
        modifier = modifier
            .testTag(testTag)
            .zIndex(if (isFocused) 2f else 0f)
            .then(
                if (isTv) {
                    Modifier
                } else {
                    val scale = if (isFocused) 1.07f else 1f
                    Modifier.graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
                }
            )
            .size(44.dp)
            .clip(RoundedCornerShape(10.dp))
            .then(bgModifier)
            .border(
                width = if (isFocused) 2.5.dp else if (isSelected && isGoldAccent) 1.5.dp else 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(10.dp)
            )
            .onFocusChanged { isFocused = it.isFocused }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = when {
                isSelected && isGoldAccent -> AppGold
                isFocused || isSelected -> TextPrimary
                isGoldAccent -> AppGold
                else -> TextSecondary
            },
            modifier = Modifier.size(20.dp)
        )
    }
}

/**
 * Loads media artwork with automatic recovery when portal/portal snapshot CDN hosts expire:
 * immediately bypasses dead hosts, tries live portal CDN host rewrites or alternate URLs,
 * and falls back to PosterRescueResolver (IMDb / respaldo VOD artwork) seamlessly.
 */
@Composable
fun ResilientMediaImage(
    item: MediaItem,
    preferBackdrop: Boolean,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    shouldLoadImage: Boolean = true,
    isScrollSettled: Boolean = true,
    highResBackdrop: Boolean = false,
    fullscreenBackdrop: Boolean = false,
    excludeRescueUrls: Set<String> = emptySet(),
    useSecondaryBackdropResolver: Boolean = false,
    onLoadSuccessStateChanged: (Boolean) -> Unit = {},
    loading: @Composable () -> Unit = {},
    fallback: @Composable () -> Unit = {}
) {
    val normalizedExcluded = remember(excludeRescueUrls) {
        excludeRescueUrls.mapNotNull { it.trim().takeIf { u -> u.isNotEmpty() } }.toSet()
    }
    fun isExcluded(url: String): Boolean {
        val clean = url.trim()
        return clean.isNotEmpty() && normalizedExcluded.any { it.equals(clean, ignoreCase = true) }
    }

    val primaryUrl = remember(item.id, item.posterUrl, item.backdropUrl, preferBackdrop, useSecondaryBackdropResolver) {
        when {
            useSecondaryBackdropResolver -> item.backdropUrl
            preferBackdrop -> item.backdropUrl.ifBlank { item.posterUrl }
            else -> item.posterUrl.ifBlank { item.backdropUrl }
        }
    }
    val alternateUrl = remember(item.id, item.posterUrl, item.backdropUrl, preferBackdrop) {
        if (preferBackdrop) item.posterUrl else item.backdropUrl
    }

    val initialCandidate = remember(item.id, primaryUrl, alternateUrl, normalizedExcluded, useSecondaryBackdropResolver) {
        val rewrittenPrimary = PosterRescueResolver.rewriteToActivePortalOrigin(primaryUrl)
        val rewrittenAlternate = PosterRescueResolver.rewriteToActivePortalOrigin(alternateUrl)
        when {
            primaryUrl.isNotBlank() &&
                !PosterRescueResolver.isKnownDeadUrl(primaryUrl) &&
                !isExcluded(primaryUrl) -> primaryUrl
            rewrittenPrimary != null &&
                !PosterRescueResolver.isKnownDeadUrl(rewrittenPrimary) &&
                !isExcluded(rewrittenPrimary) -> rewrittenPrimary
            !useSecondaryBackdropResolver &&
                alternateUrl.isNotBlank() &&
                !PosterRescueResolver.isKnownDeadUrl(alternateUrl) &&
                !isExcluded(alternateUrl) -> alternateUrl
            !useSecondaryBackdropResolver &&
                rewrittenAlternate != null &&
                !PosterRescueResolver.isKnownDeadUrl(rewrittenAlternate) &&
                !isExcluded(rewrittenAlternate) -> rewrittenAlternate
            !useSecondaryBackdropResolver ->
                PosterRescueResolver.peekCachedUrl(item)?.takeUnless { isExcluded(it) }
            else -> null
        }
    }

    var activeUrl by remember(item.id, primaryUrl, alternateUrl, normalizedExcluded) { mutableStateOf(initialCandidate) }
    var isRescuing by remember(item.id, primaryUrl, alternateUrl, normalizedExcluded) { mutableStateOf(initialCandidate == null) }
    var triedAlternate by remember(item.id, primaryUrl, alternateUrl, normalizedExcluded) { mutableStateOf(false) }
    var triedRescue by remember(item.id, primaryUrl, alternateUrl, normalizedExcluded) { mutableStateOf(false) }
    var rescueExhausted by remember(item.id, primaryUrl, alternateUrl, normalizedExcluded) { mutableStateOf(false) }

    LaunchedEffect(
        item.id,
        primaryUrl,
        normalizedExcluded,
        useSecondaryBackdropResolver,
        isRescuing,
        shouldLoadImage,
        isScrollSettled
    ) {
        if (!shouldLoadImage || !isRescuing || triedRescue) return@LaunchedEffect
        if (!isScrollSettled) {
            delay(120L)
        }
        onLoadSuccessStateChanged(false)
        val rescued = if (useSecondaryBackdropResolver) {
            PosterRescueResolver.resolveSecondaryBackdropUrl(
                item = item,
                excludeUrls = normalizedExcluded
            ) ?: alternateUrl.takeIf {
                it.isNotBlank() &&
                    !PosterRescueResolver.isKnownDeadUrl(it) &&
                    !isExcluded(it)
            }
        } else {
            PosterRescueResolver.resolvePosterUrl(
                item = item,
                failedUrl = primaryUrl.ifBlank { alternateUrl },
                preferWide = preferBackdrop
            )?.takeUnless { isExcluded(it) }
        }
        triedRescue = true
        if (!rescued.isNullOrBlank()) {
            activeUrl = rescued
            isRescuing = false
            rescueExhausted = false
        } else {
            isRescuing = false
            rescueExhausted = true
        }
    }

    val currentUrl = activeUrl
    var imageStage by remember(item.id, currentUrl) { mutableIntStateOf(0) } // 0=loading, 1=ready, 2=error
    if (!shouldLoadImage) {
        Box(modifier = modifier) {
            if (rescueExhausted) fallback() else loading()
        }
    } else if (currentUrl.isNullOrBlank()) {
        Box(modifier = modifier) {
            if (isRescuing) loading() else fallback()
        }
    } else {
        val context = LocalContext.current
        val isTv = !BuildConfig.IS_MOBILE
        val request = remember(currentUrl, preferBackdrop, isTv, highResBackdrop, fullscreenBackdrop) {
            val reqWidth = when {
                preferBackdrop && fullscreenBackdrop -> 480
                preferBackdrop && highResBackdrop -> 480
                isTv && preferBackdrop -> 384
                preferBackdrop -> 440
                isTv -> 176
                else -> 216
            }
            val reqHeight = when {
                preferBackdrop && fullscreenBackdrop -> 270
                preferBackdrop && highResBackdrop -> 270
                isTv && preferBackdrop -> 216
                preferBackdrop -> 248
                isTv -> 260
                else -> 318
            }
            ImageRequest.Builder(context)
                .data(currentUrl)
                .size(reqWidth, reqHeight)
                .scale(Scale.FILL)
                .precision(Precision.INEXACT)
                .bitmapConfig(Bitmap.Config.RGB_565)
                .allowHardware(true)
                .apply {
                    if (fullscreenBackdrop) crossfade(180) else crossfade(false)
                }
                .build()
        }
        Box(modifier = modifier) {
            if (imageStage != 1) {
                if (rescueExhausted || imageStage == 2) fallback() else loading()
            }
            AsyncImage(
                model = request,
                contentDescription = contentDescription,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize(),
                onLoading = { imageStage = 0 },
                onSuccess = {
                    imageStage = 1
                    onLoadSuccessStateChanged(true)
                },
                onError = { errResult ->
                    imageStage = 2
                    onLoadSuccessStateChanged(false)
                    PosterRescueResolver.markUrlFailed(currentUrl, errResult.result.throwable)
                    if (!useSecondaryBackdropResolver &&
                        !triedAlternate &&
                        alternateUrl.isNotBlank() &&
                        alternateUrl != currentUrl &&
                        !PosterRescueResolver.isKnownDeadUrl(alternateUrl) &&
                        !isExcluded(alternateUrl)
                    ) {
                        triedAlternate = true
                        activeUrl = alternateUrl
                    } else if (!triedRescue) {
                        isRescuing = true
                        activeUrl = null
                    } else {
                        rescueExhausted = true
                    }
                }
            )
        }
    }
}

/**
 * TV-focusable poster card with Coil image loading, automatic broken-CDN recovery,
 * crisp focus zoom, unified focus border, rating + 2026 badge, and clean offline poster card.
 */
@Composable
fun AppPosterCard(
    item: MediaItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 156.dp,
    aspectRatio: Float = 0.68f,
    isHeroTile: Boolean = false,
    useGoldBorderOnFocus: Boolean = false,
    progressFraction: Float? = null,
    topLeftBadgeOverride: String? = null,
    showTopLeftBadge: Boolean = true,
    isVisibleInViewport: Boolean = true,
    isScrollSettled: Boolean = true,
    testTag: String
) {
    var isFocused by remember { mutableStateOf(false) }
    var hasLoadedPoster by remember(item.id) { mutableStateOf(false) }
    val isTv = !BuildConfig.IS_MOBILE
    val shouldLoadArtwork = isVisibleInViewport || hasLoadedPoster
    val focusStrokeColor = if (useGoldBorderOnFocus) AppGold else FocusRingWhite

    Surface(
        modifier = modifier
            .testTag(testTag)
            .zIndex(if (isFocused) 3f else 0f)
            .then(
                if (isTv) {
                    Modifier
                } else {
                    val scale = if (isFocused) 1.045f else 1f
                    Modifier.graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
                }
            )
            .then(if (width != Dp.Unspecified) Modifier.width(width) else Modifier)
            .aspectRatio(aspectRatio)
            .onFocusChanged { isFocused = it.isFocused }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        shape = RoundedCornerShape(12.dp),
        color = CinemaSurface,
        border = BorderStroke(
            width = if (isFocused) 3.dp else 1.dp,
            color = if (isFocused) focusStrokeColor else CinemaBorder.copy(alpha = 0.55f)
        ),
        shadowElevation = 0.dp
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            ResilientMediaImage(
                item = item,
                preferBackdrop = isHeroTile,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                shouldLoadImage = shouldLoadArtwork,
                isScrollSettled = isScrollSettled,
                onLoadSuccessStateChanged = { hasLoadedPoster = it },
                loading = {
                    PosterLoadingPlaceholder(item = item)
                },
                fallback = {
                    NoPosterFallback(item = item)
                }
            )

            // Top badges (e.g. 2026 release)
            val topLeftLabel = if (showTopLeftBadge) {
                topLeftBadgeOverride ?: if (item.is2026Release) "2026" else null
            } else {
                null
            }
            val badgeTextStyle = if (isTv) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelSmall
            if (topLeftLabel != null) {
                Box(
                    modifier = Modifier
                        .padding(if (isTv) 8.dp else 6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (topLeftBadgeOverride != null) CinemaScrimDeep else AppCrimson)
                        .padding(
                            horizontal = if (isTv) 7.dp else 5.dp,
                            vertical = if (isTv) 3.dp else 2.dp
                        )
                ) {
                    Text(
                        text = topLeftLabel,
                        style = badgeTextStyle,
                        color = if (topLeftBadgeOverride != null) AppGold else TextPrimary,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Bottom title gradient overlay (only on hero tiles or when focused, matching all VOD cards)
            val showOverlay = isHeroTile || isFocused
            if (showOverlay) {
                val overlayModifier = if (isTv) {
                    Modifier.background(CinemaScrimDeep)
                } else {
                    Modifier.background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, CinemaScrimDeep)
                        )
                    )
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .then(overlayModifier)
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Column {
                        Text(
                            text = item.title,
                            style = if (isHeroTile) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (isHeroTile || isFocused || !hasLoadedPoster) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (isFocused) {
                                    Icon(
                                        imageVector = Icons.Filled.PlayArrow,
                                        contentDescription = null,
                                        tint = AppCrimsonBright,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                }
                                val subtitleText = if (item.isYouTube) {
                                    val ch = item.youtubeChannelName.trim().ifBlank { "YouTube" }
                                    val dateLabel = cu.mitvplus.raat.data.youtube.YouTubeFilter.formatPublishedDateDdMmYyyy(
                                        cu.mitvplus.raat.data.youtube.YouTubeVideoItem(
                                            videoId = item.youtubeVideoId,
                                            title = item.title,
                                            channelId = item.youtubeChannelId,
                                            channelName = ch,
                                            thumbnailUrl = item.posterUrl,
                                            durationSeconds = item.youtubeDurationSeconds,
                                            publishedText = item.publishedText,
                                            isLive = item.isYouTubeLive
                                        )
                                    )
                                    val durLabel = cu.mitvplus.raat.data.youtube.YouTubeFilter.formatDurationHoursMinutes(
                                        item.youtubeDurationSeconds,
                                        item.isYouTubeLive
                                    )
                                    buildList {
                                        add(ch)
                                        if (dateLabel.isNotBlank()) add(dateLabel)
                                        if (durLabel.isNotBlank()) add(durLabel)
                                        if (item.isYouTubeLive) add("EN VIVO")
                                    }.joinToString(" · ")
                                } else {
                                    listOfNotNull(
                                        item.year.takeIf { it in 1900..2100 }?.toString(),
                                        item.genres.take(2).joinToString(" · ").takeIf { it.isNotBlank() }
                                    ).joinToString(" · ")
                                }
                                Text(
                                    text = subtitleText,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            if (progressFraction != null && progressFraction > 0f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(CinemaScrimDeep)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(progressFraction.coerceIn(0.04f, 1f))
                            .background(AppCrimsonBright)
                    )
                }
            }
        }
    }
}

@Composable
private fun PosterLoadingPlaceholder(item: MediaItem) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CinemaSurfaceHigh)
            .padding(12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = item.title,
            style = MaterialTheme.typography.titleSmall,
            color = TextSecondary,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun NoPosterFallback(item: MediaItem) {
    val bgModifier = if (!BuildConfig.IS_MOBILE) {
        Modifier.background(CinemaSurfaceHigh)
    } else {
        Modifier.background(
            Brush.linearGradient(
                listOf(CinemaSurfaceHigh, AppCrimsonDark.copy(alpha = 0.48f), CinemaSurface)
            )
        )
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(bgModifier)
            .padding(12.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(CinemaScrimDeep),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (item.isSeriesLike) Icons.Filled.Tv else Icons.Filled.Movie,
                    contentDescription = null,
                    tint = AppGold,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall,
                color = TextPrimary,
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = item.genres.firstOrNull() ?: stringResource(R.string.no_poster_available),
                style = MaterialTheme.typography.labelMedium,
                color = TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

class FocusRequesterMap {
    private val map = mutableMapOf<String, FocusRequester>()
    operator fun get(key: String): FocusRequester? = map[key]
    fun getOrCreate(key: String): FocusRequester = map.getOrPut(key) { FocusRequester() }
}

@Composable
fun rememberFocusRequesterMap(key1: Any? = Unit): FocusRequesterMap =
    remember(key1) { FocusRequesterMap() }
