package cu.mitvplus.raat.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import cu.mitvplus.raat.data.model.EpisodeItem
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.ResolvedStream
import cu.mitvplus.raat.data.portal.PosterRescueResolver
import cu.mitvplus.raat.ui.theme.CinemaBorder
import cu.mitvplus.raat.ui.theme.CinemaScrimDark
import cu.mitvplus.raat.ui.theme.CinemaScrimDeep
import cu.mitvplus.raat.ui.theme.CinemaSurface
import cu.mitvplus.raat.ui.theme.FocusRingWhite
import cu.mitvplus.raat.ui.theme.TextPrimary
import cu.mitvplus.raat.ui.theme.TextSecondary
import cu.mitvplus.raat.ui.theme.XuperCrimson
import cu.mitvplus.raat.ui.theme.XuperCrimsonBright

/**
 * VOD detail preview card displaying a representative horizontal poster-style image
 * (catalog horizontal poster or external clearlogo/background artwork), distinct from
 * the fullscreen detail backdrop, while remaining clickable and focusable for playback.
 */
@Suppress("UNUSED_PARAMETER")
@Composable
fun VodPreviewPlayerBox(
    item: MediaItem,
    previewEpisode: EpisodeItem?,
    startPositionMs: Long,
    preferredResolutionHeight: Int,
    isLoadingDetail: Boolean,
    pausePlayback: Boolean,
    modifier: Modifier = Modifier,
    previewArtwork: PosterRescueResolver.HorizontalPreviewArtwork? = null,
    onResolvePreview: suspend (MediaItem, EpisodeItem?, Int) -> Result<ResolvedStream> = { _, _, _ ->
        Result.failure(IllegalStateException("Vista previa estática"))
    },
    onPlayFullscreen: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }

    val usableLandscapeUrl = remember(item.id, item.landscapeUrl, item.backdropUrl) {
        PosterRescueResolver.resolveUsableCatalogUrl(item.landscapeUrl)?.takeUnless {
            it.equals(item.backdropUrl.trim(), ignoreCase = true) ||
                it.equals(item.posterUrl.trim(), ignoreCase = true)
        }
    }

    val candidateHorizontalUrl = previewArtwork?.imageUrl?.takeIf {
        it.isNotBlank() && !PosterRescueResolver.isKnownDeadUrl(it)
    } ?: usableLandscapeUrl

    var horizontalLoadFailed by remember(item.id, candidateHorizontalUrl) { mutableStateOf(false) }
    var logoLoadFailed by remember(item.id, previewArtwork?.logoUrl) { mutableStateOf(false) }

    val activeHorizontalUrl = candidateHorizontalUrl?.takeUnless { horizontalLoadFailed }
    val activeSource = if (previewArtwork != null && activeHorizontalUrl == previewArtwork.imageUrl) {
        previewArtwork.source
    } else if (activeHorizontalUrl != null) {
        "catalog_landscape"
    } else {
        ""
    }
    val activeLogoUrl = if (previewArtwork != null && activeHorizontalUrl == previewArtwork.imageUrl) {
        previewArtwork.logoUrl.takeIf { it.isNotBlank() && !logoLoadFailed }.orEmpty()
    } else {
        ""
    }

    val currentOnPlayFullscreen by rememberUpdatedState(onPlayFullscreen)

    Surface(
        modifier = modifier
            .testTag("detail_preview_player_box")
            .onFocusChanged { isFocused = it.isFocused }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { currentOnPlayFullscreen() }
            ),
        shape = RoundedCornerShape(14.dp),
        color = CinemaSurface,
        border = BorderStroke(
            width = if (isFocused) 2.5.dp else 1.dp,
            color = if (isFocused) FocusRingWhite else CinemaBorder
        )
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (!activeHorizontalUrl.isNullOrBlank()) {
                val context = LocalContext.current
                val horizontalRequest = remember(activeHorizontalUrl) {
                    ImageRequest.Builder(context)
                        .data(activeHorizontalUrl)
                        .size(640, 360)
                        .scale(Scale.FILL)
                        .precision(Precision.INEXACT)
                        .bitmapConfig(Bitmap.Config.RGB_565)
                        .allowHardware(true)
                        .crossfade(220)
                        .build()
                }
                AsyncImage(
                    model = horizontalRequest,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("detail_preview_poster_image"),
                    onError = { err ->
                        PosterRescueResolver.markUrlFailed(activeHorizontalUrl, err.result.throwable)
                        horizontalLoadFailed = true
                    }
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to CinemaScrimDark.copy(alpha = 0.16f),
                                0.45f to Color.Transparent,
                                1.0f to CinemaScrimDeep.copy(alpha = if (activeLogoUrl.isNotEmpty() || activeSource != "catalog_landscape") 0.84f else 0.48f)
                            )
                        )
                )

                // Horizontal poster title treatment (clearlogo when available, or clean poster title caption)
                if (activeLogoUrl.isNotEmpty()) {
                    val logoRequest = remember(activeLogoUrl) {
                        ImageRequest.Builder(context)
                            .data(activeLogoUrl)
                            .size(360, 120)
                            .scale(Scale.FIT)
                            .precision(Precision.INEXACT)
                            .crossfade(200)
                            .build()
                    }
                    AsyncImage(
                        model = logoRequest,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        alignment = Alignment.BottomStart,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 14.dp, end = 14.dp, bottom = 10.dp)
                            .widthIn(max = 220.dp)
                            .heightIn(max = 56.dp)
                            .testTag("detail_preview_poster_logo"),
                        onError = {
                            logoLoadFailed = true
                        }
                    )
                } else if (activeSource.isNotEmpty() && activeSource != "catalog_landscape") {
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 52.dp, bottom = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        val subtitleTag = listOfNotNull(
                            item.year.takeIf { it in 1900..2100 }?.toString(),
                            item.genres.firstOrNull()?.takeIf { it.isNotBlank() }
                        ).joinToString(" · ")
                        if (subtitleTag.isNotEmpty()) {
                            Text(
                                text = subtitleTag.uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            } else {
                // Fallback to vertical poster centered over dark gradient while horizontal resolves or if unavailable
                if (item.posterUrl.isNotBlank()) {
                    ResilientMediaImage(
                        item = item,
                        preferBackdrop = false,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .alpha(0.20f)
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    CinemaScrimDark.copy(alpha = 0.38f),
                                    Color.Transparent,
                                    CinemaScrimDeep.copy(alpha = 0.72f)
                                )
                            )
                        )
                )
                ResilientMediaImage(
                    item = item,
                    preferBackdrop = false,
                    contentDescription = item.title,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(vertical = 4.dp)
                        .testTag("detail_preview_poster_image")
                )
            }

            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(if (isFocused) XuperCrimson else CinemaScrimDeep.copy(alpha = 0.86f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = "Reproducir en pantalla completa",
                    tint = TextPrimary,
                    modifier = Modifier.size(30.dp)
                )
            }
            if (isLoadingDetail) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(12.dp)
                ) {
                    CircularProgressIndicator(
                        color = XuperCrimsonBright,
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.5.dp
                    )
                }
            }
        }
    }
}
