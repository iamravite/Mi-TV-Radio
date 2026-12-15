package cu.mitvplus.raat.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import cu.mitvplus.raat.data.model.EpisodeItem
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.ResolvedStream
import cu.mitvplus.raat.ui.theme.CinemaBorder
import cu.mitvplus.raat.ui.theme.CinemaScrimDark
import cu.mitvplus.raat.ui.theme.CinemaScrimDeep
import cu.mitvplus.raat.ui.theme.CinemaSurface
import cu.mitvplus.raat.ui.theme.FocusRingWhite
import cu.mitvplus.raat.ui.theme.TextPrimary
import cu.mitvplus.raat.ui.theme.XuperCrimson
import cu.mitvplus.raat.ui.theme.XuperCrimsonBright

/**
 * VOD detail preview card displaying the title/season poster without autoplay
 * while remaining clickable and focusable to launch fullscreen playback.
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
    onResolvePreview: suspend (MediaItem, EpisodeItem?, Int) -> Result<ResolvedStream> = { _, _, _ ->
        Result.failure(IllegalStateException("Vista previa estática"))
    },
    onPlayFullscreen: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier
            .testTag("detail_preview_player_box")
            .onFocusChanged { isFocused = it.isFocused }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onPlayFullscreen
            ),
        shape = RoundedCornerShape(14.dp),
        color = CinemaSurface,
        border = BorderStroke(
            width = if (isFocused) 2.5.dp else 1.dp,
            color = if (isFocused) FocusRingWhite else CinemaBorder
        )
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            val hasDistinctBackdrop = item.backdropUrl.isNotBlank() &&
                !item.backdropUrl.equals(item.posterUrl, ignoreCase = true)

            if (hasDistinctBackdrop) {
                ResilientMediaImage(
                    item = item,
                    preferBackdrop = true,
                    highResBackdrop = true,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("detail_preview_poster_image")
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    CinemaScrimDark.copy(alpha = 0.24f),
                                    Color.Transparent,
                                    CinemaScrimDeep.copy(alpha = 0.56f)
                                )
                            )
                        )
                )
            } else {
                if (item.posterUrl.isNotBlank() || item.backdropUrl.isNotBlank()) {
                    ResilientMediaImage(
                        item = item,
                        preferBackdrop = true,
                        highResBackdrop = true,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .alpha(0.24f)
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
