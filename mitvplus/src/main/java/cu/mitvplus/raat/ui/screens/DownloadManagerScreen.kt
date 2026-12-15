package cu.mitvplus.raat.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import cu.mitvplus.raat.BuildConfig
import cu.mitvplus.raat.R
import cu.mitvplus.raat.data.DownloadFormatting
import cu.mitvplus.raat.data.DownloadStatus
import cu.mitvplus.raat.data.DownloadTaskRecord
import cu.mitvplus.raat.data.VodDownloadQueueManager
import cu.mitvplus.raat.ui.components.XuperTvPillButton
import cu.mitvplus.raat.ui.components.tvHandleBackPress
import cu.mitvplus.raat.ui.theme.CinemaBackground
import cu.mitvplus.raat.ui.theme.CinemaBorder
import cu.mitvplus.raat.ui.theme.CinemaSurface
import cu.mitvplus.raat.ui.theme.CinemaSurfaceElevated
import cu.mitvplus.raat.ui.theme.CinemaVoid
import cu.mitvplus.raat.ui.theme.LiveEmerald
import cu.mitvplus.raat.ui.theme.LocalSeasonalPalette
import cu.mitvplus.raat.ui.theme.StatusAmber
import cu.mitvplus.raat.ui.theme.TextMuted
import cu.mitvplus.raat.ui.theme.TextPrimary
import cu.mitvplus.raat.ui.theme.TextSecondary
import cu.mitvplus.raat.ui.theme.XuperCrimson
import cu.mitvplus.raat.ui.theme.XuperCrimsonBright
import cu.mitvplus.raat.ui.theme.XuperCrimsonDark
import cu.mitvplus.raat.ui.theme.XuperGold

private enum class DownloadFilterTab(val label: String) {
    ALL("Todas"),
    ACTIVE("En curso"),
    COMPLETED("Completadas"),
    ERRORS("Errores")
}

@Composable
fun DownloadManagerScreen(
    tasks: List<DownloadTaskRecord>,
    onBack: () -> Unit,
    onPauseTask: (String) -> Unit = {},
    onResumeTask: (String) -> Unit = {},
    onCancelTask: (String) -> Unit,
    onRetryTask: (String) -> Unit,
    onRetryAllFailed: () -> Unit = {},
    onRemoveTask: (String) -> Unit,
    onClearFinished: () -> Unit,
    onPlayCompleted: (DownloadTaskRecord) -> Unit
) {
    BackHandler { onBack() }

    var activeFilter by remember { mutableStateOf(DownloadFilterTab.ALL) }

    val hasScheduledRetries = remember(tasks) {
        tasks.any { it.status == DownloadStatus.FAILED && it.nextAutoRetryAtMs > 0L }
    }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(hasScheduledRetries) {
        if (!hasScheduledRetries) return@LaunchedEffect
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1_000L)
        }
    }

    val activeCount = remember(tasks) { tasks.count { it.isActive || it.status == DownloadStatus.PAUSED } }
    val completedCount = remember(tasks) { tasks.count { it.status == DownloadStatus.COMPLETED } }
    val failedCount = remember(tasks) { tasks.count { it.status == DownloadStatus.FAILED } }
    val hasFinished = remember(tasks) { tasks.any { !it.isActive && it.status != DownloadStatus.PAUSED } }

    val filteredTasks = remember(tasks, activeFilter) {
        when (activeFilter) {
            DownloadFilterTab.ALL -> tasks
            DownloadFilterTab.ACTIVE -> tasks.filter { it.isActive || it.status == DownloadStatus.PAUSED }
            DownloadFilterTab.COMPLETED -> tasks.filter { it.status == DownloadStatus.COMPLETED }
            DownloadFilterTab.ERRORS -> tasks.filter {
                it.status == DownloadStatus.FAILED || it.status == DownloadStatus.CANCELLED
            }
        }
    }

    val isSeasonalDownloads = LocalSeasonalPalette.current.isSeasonal
    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (isSeasonalDownloads) {
                    Modifier.background(Color.Transparent)
                } else {
                    Modifier.background(
                        Brush.verticalGradient(
                            colors = listOf(CinemaBackground, CinemaVoid)
                        )
                    )
                }
            )
            .tvHandleBackPress(enabled = !BuildConfig.IS_MOBILE) { onBack() }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                XuperTvPillButton(
                    text = stringResource(R.string.action_back),
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    onClick = onBack,
                    testTag = "downloads_back_button",
                    fontSize = 12.sp,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.download_manager_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "$activeCount en curso · $completedCount completadas",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (activeCount > 0) XuperGold else TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (failedCount > 0) {
                    XuperTvPillButton(
                        text = "Reintentar ($failedCount)",
                        icon = Icons.Filled.Refresh,
                        isSelected = true,
                        onClick = onRetryAllFailed,
                        testTag = "downloads_retry_all_failed_btn",
                        fontSize = 12.sp,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
                if (hasFinished) {
                    XuperTvPillButton(
                        text = "Limpiar",
                        icon = Icons.Filled.DeleteSweep,
                        onClick = onClearFinished,
                        testTag = "downloads_clear_finished_btn",
                        fontSize = 12.sp,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
            }
        }

        // Filter row
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(DownloadFilterTab.entries) { tab ->
                XuperTvPillButton(
                    text = tab.label,
                    isSelected = activeFilter == tab,
                    onClick = { activeFilter = tab },
                    testTag = "downloads_filter_${tab.name.lowercase()}",
                    fontSize = 12.5.sp,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }

        if (filteredTasks.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(CinemaSurfaceElevated.copy(alpha = 0.65f))
                    .border(1.dp, CinemaBorder, RoundedCornerShape(18.dp))
                    .padding(24.dp)
                    .testTag("downloads_empty_state"),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(XuperCrimson.copy(alpha = 0.22f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Download,
                            contentDescription = null,
                            tint = XuperGold,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Text(
                        text = stringResource(R.string.download_manager_empty),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Text(
                        text = stringResource(R.string.download_manager_empty_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            }
        } else {
            val listState = rememberLazyListState()
            val visibleTaskIds by remember(listState) {
                derivedStateOf {
                    listState.layoutInfo.visibleItemsInfo.mapTo(HashSet<Any>()) { it.key }
                }
            }
            val isListSettled by remember(listState) {
                derivedStateOf { !listState.isScrollInProgress }
            }
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("downloads_task_list"),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(filteredTasks, key = { it.id }) { task ->
                    DownloadTaskCard(
                        task = task,
                        nowMs = nowMs,
                        shouldLoadPoster = task.id in visibleTaskIds,
                        onPause = { onPauseTask(task.id) },
                        onResume = { onResumeTask(task.id) },
                        onCancel = { onCancelTask(task.id) },
                        onRetry = { onRetryTask(task.id) },
                        onRemove = { onRemoveTask(task.id) },
                        onPlay = { onPlayCompleted(task) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DownloadTaskCard(
    task: DownloadTaskRecord,
    nowMs: Long,
    shouldLoadPoster: Boolean = true,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onRemove: () -> Unit,
    onPlay: () -> Unit
) {
    val context = LocalContext.current
    val statusColor = when (task.status) {
        DownloadStatus.DOWNLOADING -> XuperGold
        DownloadStatus.QUEUED, DownloadStatus.PAUSED -> StatusAmber
        DownloadStatus.COMPLETED -> LiveEmerald
        DownloadStatus.FAILED, DownloadStatus.CANCELLED -> XuperCrimsonBright
    }
    val statusLabel = when (task.status) {
        DownloadStatus.QUEUED -> "En cola"
        DownloadStatus.DOWNLOADING -> "Descargando"
        DownloadStatus.PAUSED -> "En pausa"
        DownloadStatus.COMPLETED -> "Completada"
        DownloadStatus.FAILED -> "Error"
        DownloadStatus.CANCELLED -> "Cancelada"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CinemaSurfaceElevated.copy(alpha = 0.85f))
            .border(
                width = 1.dp,
                color = if (task.status == DownloadStatus.DOWNLOADING) XuperGold.copy(alpha = 0.55f) else CinemaBorder,
                shape = RoundedCornerShape(16.dp)
            )
            .padding(14.dp)
            .testTag("download_task_card_${task.id}"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .width(56.dp)
                    .height(80.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(CinemaVoid)
                    .border(1.dp, CinemaBorder, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                val imgUrl = task.posterUrl.ifBlank { task.backdropUrl }
                if (shouldLoadPoster && imgUrl.isNotBlank()) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(imgUrl)
                            .crossfade(false)
                            .build(),
                        contentDescription = task.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.Download,
                        contentDescription = null,
                        tint = XuperGold,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = task.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = task.displaySubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(statusColor.copy(alpha = 0.16f))
                            .border(1.dp, statusColor.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = when (task.status) {
                                    DownloadStatus.COMPLETED -> Icons.Filled.CheckCircle
                                    DownloadStatus.FAILED, DownloadStatus.CANCELLED -> Icons.Filled.ErrorOutline
                                    else -> Icons.Filled.Download
                                },
                                contentDescription = null,
                                tint = statusColor,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = statusLabel,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = statusColor
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(CinemaVoid)
                            .border(1.dp, CinemaBorder, RoundedCornerShape(6.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = task.resolutionLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = XuperGold,
                            maxLines = 1
                        )
                    }

                    if (task.autoRetryCount > 0 && task.status == DownloadStatus.DOWNLOADING) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(StatusAmber.copy(alpha = 0.18f))
                                .border(1.dp, StatusAmber.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            val retryBadgeText = if (BuildConfig.IS_MOBILE) {
                                "Reintento ${task.autoRetryCount}"
                            } else {
                                "Reintento ${task.autoRetryCount}/${VodDownloadQueueManager.MAX_AUTO_RETRIES}"
                            }
                            Text(
                                text = retryBadgeText,
                                style = MaterialTheme.typography.labelSmall,
                                color = StatusAmber,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        // Progress details (percentage, MB, speed, ETA)
        if (task.status == DownloadStatus.DOWNLOADING ||
            task.status == DownloadStatus.QUEUED ||
            task.status == DownloadStatus.PAUSED
        ) {
            val pct = (task.progressFraction * 100f).toInt().coerceIn(0, 100)
            val downloaded = DownloadFormatting.formatSizeMb(task.downloadedBytes)
            val totalPart = if (task.totalBytes > 0L) " / ${DownloadFormatting.formatSizeMb(task.totalBytes)}" else ""
            val speed = when (task.status) {
                DownloadStatus.PAUSED -> "En pausa — pulsa Reanudar"
                DownloadStatus.DOWNLOADING -> {
                    if (!task.errorMessage.isNullOrBlank()) {
                        task.errorMessage
                    } else {
                        DownloadFormatting.formatSpeed(task.speedBytesPerSec)
                    }
                }
                else -> if (task.downloadedBytes > 0L) "Reanudando en cola…" else "Esperando turno…"
            }
            val eta = if (task.status == DownloadStatus.DOWNLOADING && task.errorMessage.isNullOrBlank()) {
                DownloadFormatting.formatEta(task.etaSeconds).takeIf { it.isNotEmpty() }?.let { " · Restante ~$it" }.orEmpty()
            } else {
                ""
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LinearProgressIndicator(
                    progress = { task.progressFraction.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = if (task.status == DownloadStatus.PAUSED) StatusAmber else XuperGold,
                    trackColor = CinemaVoid
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "$pct% · $downloaded$totalPart",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextPrimary
                    )
                    Text(
                        text = "$speed$eta",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (task.status == DownloadStatus.PAUSED || !task.errorMessage.isNullOrBlank()) StatusAmber else XuperGold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.End,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .padding(start = 8.dp)
                    )
                }
            }
        } else if (task.status == DownloadStatus.COMPLETED) {
            val sizeStr = DownloadFormatting.formatSizeMb(task.downloadedBytes)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(CinemaVoid.copy(alpha = 0.7f))
                    .padding(horizontal = 10.dp, vertical = 7.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Folder,
                    contentDescription = null,
                    tint = LiveEmerald,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "${task.relativePath ?: "Descargas/Mi TV +"} · $sizeStr",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        } else {
            if (task.status == DownloadStatus.FAILED && (task.downloadedBytes > 0L || task.progressFraction > 0f)) {
                val pct = (task.progressFraction * 100f).toInt().coerceIn(0, 100)
                val downloaded = DownloadFormatting.formatSizeMb(task.downloadedBytes)
                val totalPart = if (task.totalBytes > 0L) " / ${DownloadFormatting.formatSizeMb(task.totalBytes)}" else ""
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    LinearProgressIndicator(
                        progress = { task.progressFraction.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = StatusAmber,
                        trackColor = CinemaVoid
                    )
                    Text(
                        text = "$pct% · $downloaded$totalPart guardado para reanudar",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
            }
            if (!task.errorMessage.isNullOrBlank()) {
                val suffix = if (task.status == DownloadStatus.FAILED && task.autoRetryCount > 0) {
                    " (tras ${task.autoRetryCount} reintentos)"
                } else {
                    ""
                }
                Text(
                    text = "${task.errorMessage}$suffix",
                    style = MaterialTheme.typography.bodySmall,
                    color = XuperCrimsonBright
                )
            }
            if (task.status == DownloadStatus.FAILED && task.nextAutoRetryAtMs > 0L) {
                val remainingSec = ((task.nextAutoRetryAtMs - nowMs).coerceAtLeast(0L) + 999L) / 1000L
                Text(
                    text = "Reintento automático en ${remainingSec}s",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = StatusAmber,
                    modifier = Modifier.testTag("download_auto_retry_countdown_${task.id}")
                )
            }
        }

        // Action row
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            when (task.status) {
                DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING -> {
                    XuperTvPillButton(
                        text = "Pausar",
                        icon = Icons.Filled.Pause,
                        onClick = onPause,
                        testTag = "download_pause_${task.id}",
                        fontSize = 12.sp,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    )
                    XuperTvPillButton(
                        text = "Cancelar",
                        icon = Icons.Filled.Close,
                        onClick = onCancel,
                        testTag = "download_cancel_${task.id}",
                        fontSize = 12.sp,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
                DownloadStatus.PAUSED -> {
                    XuperTvPillButton(
                        text = "Reanudar",
                        icon = Icons.Filled.PlayArrow,
                        isSelected = true,
                        onClick = onResume,
                        testTag = "download_resume_${task.id}",
                        fontSize = 12.sp,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    )
                    XuperTvPillButton(
                        text = "Cancelar",
                        icon = Icons.Filled.Close,
                        onClick = onCancel,
                        testTag = "download_cancel_${task.id}",
                        fontSize = 12.sp,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
                DownloadStatus.COMPLETED -> {
                    if (!task.localUri.isNullOrBlank()) {
                        XuperTvPillButton(
                            text = "Reproducir",
                            icon = Icons.Filled.PlayArrow,
                            isSelected = true,
                            onClick = onPlay,
                            testTag = "download_play_${task.id}",
                            fontSize = 12.sp,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                    XuperTvPillButton(
                        text = "Quitar",
                        icon = Icons.Filled.Close,
                        onClick = onRemove,
                        testTag = "download_remove_${task.id}",
                        fontSize = 12.sp,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
                DownloadStatus.FAILED, DownloadStatus.CANCELLED -> {
                    XuperTvPillButton(
                        text = "Reintentar",
                        icon = Icons.Filled.Refresh,
                        isSelected = true,
                        onClick = onRetry,
                        testTag = "download_retry_${task.id}",
                        fontSize = 12.sp,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    )
                    XuperTvPillButton(
                        text = "Quitar",
                        icon = Icons.Filled.Close,
                        onClick = onRemove,
                        testTag = "download_remove_${task.id}",
                        fontSize = 12.sp,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}
