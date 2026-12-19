package cu.mitvplus.raat.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import cu.mitvplus.raat.MainActivity
import cu.mitvplus.raat.R
import cu.mitvplus.raat.data.model.EpisodeItem
import cu.mitvplus.raat.data.model.HomeTab
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.MediaKind
import cu.mitvplus.raat.data.portal.DnsXResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    FAILED,
    CANCELLED
}

data class DownloadTaskRecord(
    val id: String,
    val mediaId: String,
    val title: String,
    val posterUrl: String = "",
    val backdropUrl: String = "",
    val portalType: String = "movie",
    val isPortal: Boolean = false,
    val isExternalVod: Boolean = false,
    val episodeId: String? = null,
    val episodeTitle: String = "",
    val seasonNumber: Int = 1,
    val episodeNumber: Int = 1,
    val episodeSeriesId: String = "",
    val resolutionLabel: String,
    val heightPx: Int,
    val streamUrl: String,
    val headers: Map<String, String> = emptyMap(),
    val isHls: Boolean = false,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val progressFraction: Float = 0f,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val etaSeconds: Long = -1L,
    val relativePath: String? = null,
    val localUri: String? = null,
    val errorMessage: String? = null,
    val autoRetryCount: Int = 0,
    val scheduledRetryCount: Int = 0,
    val nextAutoRetryAtMs: Long = 0L,
    val deviceUserAgent: String = "",
    val deviceMacAddress: String = "",
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
    val audioStreamUrl: String? = null,
    val isAudioMp3: Boolean = false
) {
    val isActive: Boolean
        get() = status == DownloadStatus.QUEUED || status == DownloadStatus.DOWNLOADING

    val displaySubtitle: String
        get() = when {
            isAudioMp3 -> "YouTube · Audio MP3"
            portalType.equals("youtube", ignoreCase = true) || mediaId.startsWith("yt_") -> "YouTube · Video"
            !episodeId.isNullOrBlank() -> {
                val epName = episodeTitle.ifBlank { "Episodio $episodeNumber" }
                "T$seasonNumber · E$episodeNumber · $epName"
            }
            else -> "Película"
        }

    fun toVodDownloadOption(): VodDownloadOption = VodDownloadOption(
        label = resolutionLabel,
        heightPx = heightPx,
        url = streamUrl,
        headers = headers,
        isHls = isHls,
        audioUrl = audioStreamUrl,
        audioHeaders = headers,
        isAudioMp3 = isAudioMp3
    )

    fun resolveIdentity(): DownloadIdentity {
        return if (deviceUserAgent.isNotBlank() && deviceMacAddress.isNotBlank()) {
            DownloadIdentity(deviceUserAgent, deviceMacAddress)
        } else {
            VodDownloadManager.generateUniqueIdentity()
        }
    }

    fun toMediaItem(): MediaItem = MediaItem(
        id = mediaId,
        title = title,
        year = 2026,
        rating = 8.0,
        durationMinutes = 90,
        kind = if (!episodeId.isNullOrBlank()) MediaKind.SERIES else MediaKind.MOVIE,
        sections = setOf(HomeTab.FEATURED),
        railName = "Descargas",
        genres = listOf("Descargado"),
        director = "Mi TV +",
        cast = emptyList(),
        synopsis = "Archivo descargado localmente ($relativePath).",
        posterUrl = posterUrl,
        backdropUrl = backdropUrl.ifBlank { posterUrl },
        streamUrl = localUri ?: streamUrl,
        portalType = portalType,
        isPortal = isPortal,
        isExternalVod = isExternalVod
    )

    fun toEpisodeItem(): EpisodeItem? = if (!episodeId.isNullOrBlank()) {
        EpisodeItem(
            id = episodeId,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            title = episodeTitle.ifBlank { "Episodio $episodeNumber" },
            durationMinutes = 45,
            streamUrl = localUri ?: streamUrl,
            synopsis = "",
            thumbnailUrl = backdropUrl.ifBlank { posterUrl },
            seriesId = episodeSeriesId.ifBlank { mediaId }
        )
    } else {
        null
    }
}

object DownloadFormatting {
    fun formatSizeMb(bytes: Long): String {
        if (bytes <= 0L) return "0.0 MB"
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1024.0) {
            String.format(Locale.US, "%.2f GB", mb / 1024.0)
        } else {
            String.format(Locale.US, "%.1f MB", mb)
        }
    }

    fun formatSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return "Calculando…"
        return when {
            bytesPerSec >= 1024L * 1024L ->
                String.format(Locale.US, "%.1f MB/s", bytesPerSec / (1024.0 * 1024.0))
            bytesPerSec >= 1024L ->
                String.format(Locale.US, "%.0f KB/s", bytesPerSec / 1024.0)
            else -> "$bytesPerSec B/s"
        }
    }

    fun formatEta(etaSeconds: Long): String {
        if (etaSeconds < 0L) return ""
        val mins = etaSeconds / 60L
        val secs = etaSeconds % 60L
        return when {
            mins >= 60L -> "${mins / 60L}h ${mins % 60L}m"
            mins > 0L -> "${mins}m ${secs}s"
            else -> "${secs}s"
        }
    }
}

class VodDownloadQueueManager(private val context: Context) {

    companion object {
        const val CHANNEL_ID = "mitvplus_downloads"
        const val EXTRA_OPEN_DOWNLOADS = "extra_open_downloads"
        const val MAX_CONCURRENT_DOWNLOADS = 10
        const val MAX_AUTO_RETRIES = 2
        const val MAX_SCHEDULED_AUTO_RETRIES = 4
        private const val PERSISTENCE_FILE = "vod_downloads_queue.json"
        private const val NOTIFICATION_BASE_ID = 4100

        @Volatile
        private var sharedInstance: VodDownloadQueueManager? = null

        fun getInstance(context: Context): VodDownloadQueueManager {
            return sharedInstance ?: synchronized(this) {
                sharedInstance ?: VodDownloadQueueManager(context.applicationContext).also {
                    sharedInstance = it
                }
            }
        }
    }

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _tasks = MutableStateFlow<List<DownloadTaskRecord>>(emptyList())
    val tasksFlow: StateFlow<List<DownloadTaskRecord>> = _tasks.asStateFlow()

    private val cancelledIds = ConcurrentHashMap.newKeySet<String>()
    private val pausedIds = ConcurrentHashMap.newKeySet<String>()
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val taskExecutionLocks = ConcurrentHashMap<String, Mutex>()
    private val concurrencySemaphore = Semaphore(MAX_CONCURRENT_DOWNLOADS)
    private val dispatchLock = Any()
    private val monitorLock = Any()
    private var scheduledRetryJob: Job? = null
    private var lastNotificationUpdateMs = ConcurrentHashMap<String, Long>()
    private var lastPersistUpdateMs = ConcurrentHashMap<String, Long>()

    internal var maxAutoRetries: Int? = if (cu.mitvplus.raat.BuildConfig.IS_MOBILE) null else MAX_AUTO_RETRIES
    internal var maxScheduledAutoRetries: Int? = if (cu.mitvplus.raat.BuildConfig.IS_MOBILE) null else MAX_SCHEDULED_AUTO_RETRIES
    internal var retryBackoffMs: Long = 2_000L
    internal var scheduledRetryIntervalMs: Long = 15_000L
    internal var urlRefresher: (suspend (DownloadTaskRecord) -> VodDownloadOption?)? = null
    internal var downloadRunner: suspend (
        task: DownloadTaskRecord,
        identity: DownloadIdentity,
        isCancelled: () -> Boolean,
        onProgress: (VodDownloadProgress) -> Unit
    ) -> Result<VodDownloadCompleted> = { task, identity, isCancelled, onProgress ->
        VodDownloadManager.downloadVodToTarget(
            context = appContext,
            client = DnsXResolver.downloadOkHttpClient(),
            appName = "Mi TV +",
            item = task.toMediaItem(),
            episode = task.toEpisodeItem(),
            option = task.toVodDownloadOption(),
            identity = identity,
            taskTag = task.id,
            isCancelled = isCancelled,
            onProgress = onProgress
        )
    }

    init {
        if (cu.mitvplus.raat.BuildConfig.IS_MOBILE) {
            createNotificationChannel()
            restorePersistedQueueOnStartup()
        }
    }

    private fun syncForegroundService() {
        val hasActive = _tasks.value.any { it.isActive }
        VodDownloadForegroundService.syncServiceState(appContext, hasActive)
    }

    internal fun restorePersistedQueueOnStartup() {
        val restored = loadPersistedTasks().map { rec ->
            val withCheckpoint = mergeCheckpoint(rec)
            when (withCheckpoint.status) {
                DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING -> {
                    val freshIdentity = VodDownloadManager.generateUniqueIdentity()
                    withCheckpoint.copy(
                        status = DownloadStatus.QUEUED,
                        speedBytesPerSec = 0L,
                        etaSeconds = -1L,
                        errorMessage = null,
                        nextAutoRetryAtMs = 0L,
                        deviceUserAgent = freshIdentity.userAgent,
                        deviceMacAddress = freshIdentity.macAddress
                    )
                }
                DownloadStatus.PAUSED -> withCheckpoint.copy(
                    speedBytesPerSec = 0L,
                    etaSeconds = -1L,
                    errorMessage = null,
                    nextAutoRetryAtMs = 0L
                )
                else -> withCheckpoint
            }
        }
        restored.filter { it.status == DownloadStatus.PAUSED }.forEach { pausedIds.add(it.id) }
        _tasks.value = restored
        persistTasks()
        if (restored.any { it.status == DownloadStatus.QUEUED }) {
            dispatchQueuedTasks()
        }
        if (restored.any { it.status == DownloadStatus.FAILED && it.nextAutoRetryAtMs > 0L }) {
            ensureScheduledRetryMonitor()
        }
        syncForegroundService()
    }

    private fun mergeCheckpoint(rec: DownloadTaskRecord): DownloadTaskRecord {
        if (rec.status == DownloadStatus.COMPLETED || rec.status == DownloadStatus.CANCELLED) {
            return rec
        }
        val ckpt = VodDownloadManager.inspectTaskCheckpoint(appContext, rec.id) ?: return rec
        val bytes = maxOf(rec.downloadedBytes, ckpt.first)
        val total = maxOf(rec.totalBytes, ckpt.second)
        val frac = if (total > 0L) {
            (bytes.toFloat() / total.toFloat()).coerceIn(0f, 0.99f)
        } else {
            rec.progressFraction.coerceIn(0f, 0.99f)
        }
        return rec.copy(
            downloadedBytes = bytes,
            totalBytes = total,
            progressFraction = frac
        )
    }

    fun enqueue(
        item: MediaItem,
        episode: EpisodeItem?,
        option: VodDownloadOption
    ): DownloadTaskRecord {
        val cleanTitle = M3uAndCatalogParser.cleanVodProgramTitle(item.title).ifBlank { item.title }
        val cleanEpTitle = if (episode != null) {
            M3uAndCatalogParser.cleanEpisodeTitle(episode.title, cleanTitle, episode.episodeNumber)
        } else {
            ""
        }
        val taskId = buildTaskId(item.id, episode?.id, option.heightPx, option.label)
        cancelledIds.remove(taskId)
        pausedIds.remove(taskId)
        val identity = VodDownloadManager.generateUniqueIdentity()
        val now = System.currentTimeMillis()
        val ckpt = VodDownloadManager.inspectTaskCheckpoint(appContext, taskId)
        val initBytes = ckpt?.first ?: 0L
        val initTotal = ckpt?.second ?: 0L
        val initFrac = if (initTotal > 0L) (initBytes.toFloat() / initTotal.toFloat()).coerceIn(0f, 0.99f) else 0f
        val record = DownloadTaskRecord(
            id = taskId,
            mediaId = item.id,
            title = cleanTitle,
            posterUrl = item.posterUrl,
            backdropUrl = item.backdropUrl,
            portalType = item.portalType,
            isPortal = item.isPortal,
            isExternalVod = item.isExternalVod,
            episodeId = episode?.id,
            episodeTitle = cleanEpTitle,
            seasonNumber = episode?.seasonNumber ?: 1,
            episodeNumber = episode?.episodeNumber ?: 1,
            episodeSeriesId = episode?.seriesId.orEmpty(),
            resolutionLabel = option.label,
            heightPx = option.heightPx,
            streamUrl = option.url,
            headers = option.headers,
            isHls = option.isHls,
            status = DownloadStatus.QUEUED,
            progressFraction = initFrac,
            downloadedBytes = initBytes,
            totalBytes = initTotal,
            speedBytesPerSec = 0L,
            etaSeconds = -1L,
            relativePath = null,
            localUri = null,
            errorMessage = null,
            autoRetryCount = 0,
            scheduledRetryCount = 0,
            nextAutoRetryAtMs = 0L,
            deviceUserAgent = identity.userAgent,
            deviceMacAddress = identity.macAddress,
            createdAtMs = now,
            updatedAtMs = now,
            audioStreamUrl = option.audioUrl,
            isAudioMp3 = option.isAudioMp3
        )
        _tasks.update { current ->
            listOf(record) + current.filterNot { it.id == taskId }
        }
        persistTasks()
        postProgressNotification(record)
        dispatchQueuedTasks()
        return record
    }

    fun pause(taskId: String) {
        pausedIds.add(taskId)
        cancelledIds.remove(taskId)
        activeJobs.remove(taskId)?.cancel()
        DnsXResolver.cancelDownloadTaskCalls(taskId)
        val ckpt = VodDownloadManager.inspectTaskCheckpoint(appContext, taskId)
        updateTask(taskId) {
            if (it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.DOWNLOADING) {
                val bytes = maxOf(it.downloadedBytes, ckpt?.first ?: 0L)
                val total = maxOf(it.totalBytes, ckpt?.second ?: 0L)
                val frac = if (total > 0L) (bytes.toFloat() / total.toFloat()).coerceIn(0f, 0.99f) else it.progressFraction.coerceIn(0f, 0.99f)
                it.copy(
                    status = DownloadStatus.PAUSED,
                    downloadedBytes = bytes,
                    totalBytes = total,
                    progressFraction = frac,
                    speedBytesPerSec = 0L,
                    etaSeconds = -1L,
                    errorMessage = null,
                    nextAutoRetryAtMs = 0L,
                    updatedAtMs = System.currentTimeMillis()
                )
            } else {
                it
            }
        }
        _tasks.value.firstOrNull { it.id == taskId }?.let { postPausedNotification(it) }
        persistTasks()
        dispatchQueuedTasks()
    }

    fun resume(taskId: String) {
        pausedIds.remove(taskId)
        cancelledIds.remove(taskId)
        val freshIdentity = VodDownloadManager.generateUniqueIdentity()
        val ckpt = VodDownloadManager.inspectTaskCheckpoint(appContext, taskId)
        updateTask(taskId) {
            val bytes = maxOf(it.downloadedBytes, ckpt?.first ?: 0L)
            val total = maxOf(it.totalBytes, ckpt?.second ?: 0L)
            val frac = if (total > 0L) (bytes.toFloat() / total.toFloat()).coerceIn(0f, 0.99f) else it.progressFraction.coerceIn(0f, 0.99f)
            it.copy(
                status = DownloadStatus.QUEUED,
                downloadedBytes = bytes,
                totalBytes = total,
                progressFraction = frac,
                speedBytesPerSec = 0L,
                etaSeconds = -1L,
                errorMessage = null,
                autoRetryCount = 0,
                scheduledRetryCount = 0,
                nextAutoRetryAtMs = 0L,
                deviceUserAgent = freshIdentity.userAgent,
                deviceMacAddress = freshIdentity.macAddress,
                updatedAtMs = System.currentTimeMillis()
            )
        }
        persistTasks()
        _tasks.value.firstOrNull { it.id == taskId }?.let { postProgressNotification(it) }
        dispatchQueuedTasks()
    }

    fun cancel(taskId: String) {
        cancelledIds.add(taskId)
        pausedIds.remove(taskId)
        activeJobs.remove(taskId)?.cancel()
        DnsXResolver.cancelDownloadTaskCalls(taskId)
        VodDownloadManager.clearTaskStaging(appContext, taskId)
        updateTask(taskId) {
            if (it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.PAUSED) {
                it.copy(
                    status = DownloadStatus.CANCELLED,
                    speedBytesPerSec = 0L,
                    etaSeconds = -1L,
                    nextAutoRetryAtMs = 0L,
                    errorMessage = "Descarga cancelada.",
                    updatedAtMs = System.currentTimeMillis()
                )
            } else {
                it
            }
        }
        NotificationManagerCompat.from(appContext).cancel(notificationIdFor(taskId))
        persistTasks()
        dispatchQueuedTasks()
    }

    fun retry(taskId: String) {
        cancelledIds.remove(taskId)
        pausedIds.remove(taskId)
        val freshIdentity = VodDownloadManager.generateUniqueIdentity()
        val ckpt = VodDownloadManager.inspectTaskCheckpoint(appContext, taskId)
        updateTask(taskId) {
            val bytes = maxOf(it.downloadedBytes, ckpt?.first ?: 0L)
            val total = maxOf(it.totalBytes, ckpt?.second ?: 0L)
            val frac = if (total > 0L) (bytes.toFloat() / total.toFloat()).coerceIn(0f, 0.99f) else it.progressFraction.coerceIn(0f, 0.99f)
            it.copy(
                status = DownloadStatus.QUEUED,
                progressFraction = frac,
                downloadedBytes = bytes,
                totalBytes = total,
                speedBytesPerSec = 0L,
                etaSeconds = -1L,
                errorMessage = null,
                autoRetryCount = 0,
                scheduledRetryCount = 0,
                nextAutoRetryAtMs = 0L,
                deviceUserAgent = freshIdentity.userAgent,
                deviceMacAddress = freshIdentity.macAddress,
                updatedAtMs = System.currentTimeMillis()
            )
        }
        persistTasks()
        _tasks.value.firstOrNull { it.id == taskId }?.let { postProgressNotification(it) }
        dispatchQueuedTasks()
    }

    fun retryAllFailed(): Int {
        val failedIds = _tasks.value
            .filter { it.status == DownloadStatus.FAILED }
            .map { it.id }
        if (failedIds.isEmpty()) return 0
        val failedSet = failedIds.toHashSet()
        failedIds.forEach {
            cancelledIds.remove(it)
            pausedIds.remove(it)
        }
        val now = System.currentTimeMillis()
        _tasks.update { list ->
            list.map { rec ->
                if (rec.id in failedSet && rec.status == DownloadStatus.FAILED) {
                    val freshIdentity = VodDownloadManager.generateUniqueIdentity()
                    val ckpt = VodDownloadManager.inspectTaskCheckpoint(appContext, rec.id)
                    val bytes = maxOf(rec.downloadedBytes, ckpt?.first ?: 0L)
                    val total = maxOf(rec.totalBytes, ckpt?.second ?: 0L)
                    val frac = if (total > 0L) (bytes.toFloat() / total.toFloat()).coerceIn(0f, 0.99f) else rec.progressFraction.coerceIn(0f, 0.99f)
                    rec.copy(
                        status = DownloadStatus.QUEUED,
                        progressFraction = frac,
                        downloadedBytes = bytes,
                        totalBytes = total,
                        speedBytesPerSec = 0L,
                        etaSeconds = -1L,
                        errorMessage = null,
                        autoRetryCount = 0,
                        scheduledRetryCount = 0,
                        nextAutoRetryAtMs = 0L,
                        deviceUserAgent = freshIdentity.userAgent,
                        deviceMacAddress = freshIdentity.macAddress,
                        updatedAtMs = now
                    )
                } else {
                    rec
                }
            }
        }
        persistTasks()
        _tasks.value.filter { it.id in failedSet }.forEach { postProgressNotification(it) }
        dispatchQueuedTasks()
        return failedIds.size
    }

    fun remove(taskId: String) {
        cancelledIds.add(taskId)
        pausedIds.remove(taskId)
        activeJobs.remove(taskId)?.cancel()
        DnsXResolver.cancelDownloadTaskCalls(taskId)
        VodDownloadManager.clearTaskStaging(appContext, taskId)
        _tasks.update { list -> list.filterNot { it.id == taskId } }
        NotificationManagerCompat.from(appContext).cancel(notificationIdFor(taskId))
        persistTasks()
        dispatchQueuedTasks()
    }

    fun clearFinished() {
        val current = _tasks.value
        current.filter { !(it.isActive || it.status == DownloadStatus.PAUSED) }.forEach {
            VodDownloadManager.clearTaskStaging(appContext, it.id)
        }
        _tasks.update { list -> list.filter { it.isActive || it.status == DownloadStatus.PAUSED } }
        persistTasks()
    }

    private fun dispatchQueuedTasks() {
        synchronized(dispatchLock) {
            syncForegroundService()
            val queued = _tasks.value.filter { it.status == DownloadStatus.QUEUED }
            for (candidate in queued.asReversed()) {
                if (activeJobs.containsKey(candidate.id) || cancelledIds.contains(candidate.id) || pausedIds.contains(candidate.id)) continue
                lateinit var job: Job
                job = scope.launch(start = CoroutineStart.LAZY) {
                    try {
                        val taskLock = taskExecutionLocks.computeIfAbsent(candidate.id) { Mutex() }
                        taskLock.withLock {
                            concurrencySemaphore.withPermit {
                                val latest = _tasks.value.firstOrNull { it.id == candidate.id } ?: return@withPermit
                                if (latest.status != DownloadStatus.QUEUED || cancelledIds.contains(candidate.id) || pausedIds.contains(candidate.id)) {
                                    return@withPermit
                                }
                                executeTask(latest)
                            }
                        }
                    } finally {
                        activeJobs.remove(candidate.id, job)
                        dispatchQueuedTasks()
                    }
                }
                activeJobs[candidate.id] = job
                job.start()
            }
        }
    }

    private fun ensureScheduledRetryMonitor() {
        synchronized(monitorLock) {
            if (scheduledRetryJob?.isActive == true) return
            scheduledRetryJob = scope.launch {
                val pollMs = minOf(1_000L, (scheduledRetryIntervalMs / 2L).coerceAtLeast(25L))
                while (true) {
                    val now = System.currentTimeMillis()
                    val pendingScheduled = _tasks.value.filter {
                        it.status == DownloadStatus.FAILED && it.nextAutoRetryAtMs > 0L
                    }
                    if (pendingScheduled.isEmpty()) break
                    val dueIds = pendingScheduled
                        .filter { now >= it.nextAutoRetryAtMs }
                        .map { it.id }
                        .toHashSet()
                    if (dueIds.isNotEmpty()) {
                        dueIds.forEach {
                            cancelledIds.remove(it)
                            pausedIds.remove(it)
                        }
                        _tasks.update { list ->
                            list.map { rec ->
                                if (rec.id in dueIds && rec.status == DownloadStatus.FAILED) {
                                    val freshIdentity = VodDownloadManager.generateUniqueIdentity()
                                    val ckpt = VodDownloadManager.inspectTaskCheckpoint(appContext, rec.id)
                                    val bytes = maxOf(rec.downloadedBytes, ckpt?.first ?: 0L)
                                    val total = maxOf(rec.totalBytes, ckpt?.second ?: 0L)
                                    val frac = if (total > 0L) (bytes.toFloat() / total.toFloat()).coerceIn(0f, 0.99f) else rec.progressFraction.coerceIn(0f, 0.99f)
                                    rec.copy(
                                        status = DownloadStatus.QUEUED,
                                        downloadedBytes = bytes,
                                        totalBytes = total,
                                        progressFraction = frac,
                                        speedBytesPerSec = 0L,
                                        etaSeconds = -1L,
                                        errorMessage = null,
                                        autoRetryCount = 0,
                                        scheduledRetryCount = rec.scheduledRetryCount + 1,
                                        nextAutoRetryAtMs = 0L,
                                        deviceUserAgent = freshIdentity.userAgent,
                                        deviceMacAddress = freshIdentity.macAddress,
                                        updatedAtMs = now
                                    )
                                } else {
                                    rec
                                }
                            }
                        }
                        persistTasks()
                        _tasks.value.filter { it.id in dueIds }.forEach { postProgressNotification(it) }
                        dispatchQueuedTasks()
                    }
                    delay(pollMs)
                }
            }
        }
    }

    private suspend fun executeTask(task: DownloadTaskRecord) {
        if (cancelledIds.contains(task.id) || pausedIds.contains(task.id)) return
        var attempt = 0
        var activeIdentity = task.resolveIdentity()

        while (true) {
            if (cancelledIds.contains(task.id) || pausedIds.contains(task.id)) return
            updateTask(task.id) {
                it.copy(
                    status = DownloadStatus.DOWNLOADING,
                    errorMessage = null,
                    nextAutoRetryAtMs = 0L,
                    autoRetryCount = attempt,
                    deviceUserAgent = activeIdentity.userAgent,
                    deviceMacAddress = activeIdentity.macAddress,
                    updatedAtMs = System.currentTimeMillis()
                )
            }
            _tasks.value.firstOrNull { it.id == task.id }?.let { postProgressNotification(it) }

            val snapshotTask = _tasks.value.firstOrNull { it.id == task.id } ?: task
            val result = downloadRunner(
                snapshotTask,
                activeIdentity,
                { cancelledIds.contains(task.id) || pausedIds.contains(task.id) },
                { prog ->
                    updateTask(task.id) { cur ->
                        if (cur.status != DownloadStatus.DOWNLOADING) cur
                        else {
                            val keepFloor = cur.downloadedBytes > 0L &&
                                prog.fraction < 1f &&
                                prog.downloadedBytes < cur.downloadedBytes
                            val safeBytes = if (keepFloor) cur.downloadedBytes else prog.downloadedBytes
                            val safeTotal = maxOf(cur.totalBytes, prog.totalBytes)
                            val safeFraction = if (prog.fraction >= 1f) {
                                1f
                            } else if (keepFloor) {
                                if (safeTotal > 0L) {
                                    (safeBytes.toFloat() / safeTotal.toFloat()).coerceIn(cur.progressFraction, 0.99f)
                                } else {
                                    cur.progressFraction.coerceIn(0f, 0.99f)
                                }
                            } else {
                                maxOf(cur.progressFraction, prog.fraction).coerceIn(0f, 0.99f)
                            }
                            cur.copy(
                                progressFraction = safeFraction,
                                downloadedBytes = safeBytes,
                                totalBytes = safeTotal,
                                speedBytesPerSec = prog.speedBytesPerSec,
                                etaSeconds = prog.etaSeconds,
                                updatedAtMs = System.currentTimeMillis()
                            )
                        }
                    }
                    val now = System.currentTimeMillis()
                    val lastNotif = lastNotificationUpdateMs[task.id] ?: 0L
                    if (now - lastNotif >= 650L) {
                        lastNotificationUpdateMs[task.id] = now
                        _tasks.value.firstOrNull { it.id == task.id }?.let { postProgressNotification(it) }
                    }
                    val lastPersist = lastPersistUpdateMs[task.id] ?: 0L
                    if (now - lastPersist >= 1_500L) {
                        lastPersistUpdateMs[task.id] = now
                        persistTasks()
                    }
                }
            )

            if (result.isSuccess) {
                val completed = result.getOrThrow()
                updateTask(task.id) {
                    it.copy(
                        status = DownloadStatus.COMPLETED,
                        progressFraction = 1f,
                        totalBytes = it.totalBytes.coerceAtLeast(it.downloadedBytes),
                        speedBytesPerSec = 0L,
                        etaSeconds = 0L,
                        nextAutoRetryAtMs = 0L,
                        relativePath = completed.relativePath,
                        localUri = completed.localUri,
                        errorMessage = null,
                        updatedAtMs = System.currentTimeMillis()
                    )
                }
                _tasks.value.firstOrNull { it.id == task.id }?.let { postCompletedNotification(it) }
                persistTasks()
                return
            }

            if (pausedIds.contains(task.id)) {
                val ckpt = VodDownloadManager.inspectTaskCheckpoint(appContext, task.id)
                updateTask(task.id) {
                    val bytes = maxOf(it.downloadedBytes, ckpt?.first ?: 0L)
                    val total = maxOf(it.totalBytes, ckpt?.second ?: 0L)
                    val frac = if (total > 0L) (bytes.toFloat() / total.toFloat()).coerceIn(0f, 0.99f) else it.progressFraction.coerceIn(0f, 0.99f)
                    it.copy(
                        status = DownloadStatus.PAUSED,
                        downloadedBytes = bytes,
                        totalBytes = total,
                        progressFraction = frac,
                        speedBytesPerSec = 0L,
                        etaSeconds = -1L,
                        errorMessage = null,
                        nextAutoRetryAtMs = 0L,
                        updatedAtMs = System.currentTimeMillis()
                    )
                }
                _tasks.value.firstOrNull { it.id == task.id }?.let { postPausedNotification(it) }
                persistTasks()
                return
            }

            val err = result.exceptionOrNull()
            val cancelled = cancelledIds.contains(task.id) ||
                err is InterruptedException ||
                err is CancellationException

            val retryLimit = maxAutoRetries
            if (!cancelled && (retryLimit == null || attempt < retryLimit)) {
                attempt += 1
                activeIdentity = VodDownloadManager.generateUniqueIdentity()
                val currentSnap = _tasks.value.firstOrNull { it.id == task.id } ?: snapshotTask
                val refreshedOption = urlRefresher?.let { refresher ->
                    runCatching { refresher(currentSnap) }.getOrNull()
                }
                val ckpt = VodDownloadManager.inspectTaskCheckpoint(appContext, task.id)
                updateTask(task.id) {
                    val bytes = maxOf(it.downloadedBytes, ckpt?.first ?: 0L)
                    val total = maxOf(it.totalBytes, ckpt?.second ?: 0L)
                    val frac = if (total > 0L) (bytes.toFloat() / total.toFloat()).coerceIn(0f, 0.99f) else it.progressFraction.coerceIn(0f, 0.99f)
                    it.copy(
                        streamUrl = refreshedOption?.url ?: it.streamUrl,
                        headers = refreshedOption?.headers ?: it.headers,
                        isHls = refreshedOption?.isHls ?: it.isHls,
                        status = DownloadStatus.DOWNLOADING,
                        progressFraction = frac,
                        downloadedBytes = bytes,
                        totalBytes = total,
                        speedBytesPerSec = 0L,
                        etaSeconds = -1L,
                        autoRetryCount = attempt,
                        errorMessage = if (retryLimit == null) {
                            "Reintentando automáticamente (#$attempt)…"
                        } else {
                            "Reintentando automáticamente ($attempt/$retryLimit)…"
                        },
                        deviceUserAgent = activeIdentity.userAgent,
                        deviceMacAddress = activeIdentity.macAddress,
                        updatedAtMs = System.currentTimeMillis()
                    )
                }
                _tasks.value.firstOrNull { it.id == task.id }?.let { postProgressNotification(it) }
                persistTasks()
                delay(retryBackoffMs * attempt.coerceAtMost(8))
                continue
            }

            val cleanErr = M3uAndCatalogParser.sanitizeUserErrorMessage(
                err?.message,
                "Error al descargar el archivo. Verifica tu conexión."
            )
            val ckpt = VodDownloadManager.inspectTaskCheckpoint(appContext, task.id)
            val latestRecord = _tasks.value.firstOrNull { it.id == task.id } ?: snapshotTask
            val scheduledLimit = maxScheduledAutoRetries
            val canScheduleRetry = !cancelled && (scheduledLimit == null || latestRecord.scheduledRetryCount < scheduledLimit)
            val nextScheduleAt = if (canScheduleRetry) {
                System.currentTimeMillis() + scheduledRetryIntervalMs * (latestRecord.scheduledRetryCount.coerceAtMost(4) + 1)
            } else {
                0L
            }
            updateTask(task.id) {
                val bytes = maxOf(it.downloadedBytes, ckpt?.first ?: 0L)
                val total = maxOf(it.totalBytes, ckpt?.second ?: 0L)
                val frac = if (total > 0L) (bytes.toFloat() / total.toFloat()).coerceIn(0f, 0.99f) else it.progressFraction.coerceIn(0f, 0.99f)
                it.copy(
                    status = if (cancelled) DownloadStatus.CANCELLED else DownloadStatus.FAILED,
                    downloadedBytes = bytes,
                    totalBytes = total,
                    progressFraction = frac,
                    speedBytesPerSec = 0L,
                    etaSeconds = -1L,
                    autoRetryCount = attempt,
                    nextAutoRetryAtMs = nextScheduleAt,
                    errorMessage = if (cancelled) "Descarga cancelada." else cleanErr,
                    updatedAtMs = System.currentTimeMillis()
                )
            }
            if (cancelled) {
                NotificationManagerCompat.from(appContext).cancel(notificationIdFor(task.id))
            } else {
                _tasks.value.firstOrNull { it.id == task.id }?.let { postFailedNotification(it) }
                if (nextScheduleAt > 0L) {
                    ensureScheduledRetryMonitor()
                }
            }
            persistTasks()
            return
        }
    }

    private fun updateTask(taskId: String, transform: (DownloadTaskRecord) -> DownloadTaskRecord) {
        _tasks.update { list ->
            list.map { if (it.id == taskId) transform(it) else it }
        }
    }

    private fun buildTaskId(
        mediaId: String,
        episodeId: String?,
        heightPx: Int,
        label: String
    ): String {
        return "${mediaId}_${episodeId ?: "movie"}_${heightPx}_${label.hashCode()}"
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Descargas de video",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Progreso de películas y episodios descargados"
                setShowBadge(true)
            }
            val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            manager?.createNotificationChannel(channel)
        }
    }

    private fun canPostNotifications(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return NotificationManagerCompat.from(appContext).areNotificationsEnabled()
    }

    private fun notificationIdFor(taskId: String): Int =
        NOTIFICATION_BASE_ID + (taskId.hashCode() and 0x0FFF)

    private fun openDownloadsPendingIntent(taskId: String): PendingIntent {
        val intent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_DOWNLOADS, true)
        }
        return PendingIntent.getActivity(
            appContext,
            notificationIdFor(taskId),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun postProgressNotification(task: DownloadTaskRecord) {
        if (!canPostNotifications()) return
        val pct = (task.progressFraction * 100f).toInt().coerceIn(0, 100)
        val indeterminate = task.status == DownloadStatus.QUEUED || task.totalBytes <= 0L
        val statusText = if (task.status == DownloadStatus.QUEUED) {
            "En cola (${task.resolutionLabel})…"
        } else {
            val down = DownloadFormatting.formatSizeMb(task.downloadedBytes)
            val totalPart = if (task.totalBytes > 0L) " / ${DownloadFormatting.formatSizeMb(task.totalBytes)}" else ""
            val speed = DownloadFormatting.formatSpeed(task.speedBytesPerSec)
            val eta = DownloadFormatting.formatEta(task.etaSeconds).takeIf { it.isNotEmpty() }?.let { " · ~$it" }.orEmpty()
            "$pct% · $down$totalPart · $speed$eta"
        }

        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("${task.title}${if (!task.episodeId.isNullOrBlank()) " · T${task.seasonNumber}E${task.episodeNumber}" else ""}")
            .setContentText(statusText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setProgress(100, pct, indeterminate)
            .setContentIntent(openDownloadsPendingIntent(task.id))
            .build()

        runCatching {
            NotificationManagerCompat.from(appContext).notify(notificationIdFor(task.id), notification)
        }
    }

    private fun postCompletedNotification(task: DownloadTaskRecord) {
        if (!canPostNotifications()) return
        val sizeStr = DownloadFormatting.formatSizeMb(task.downloadedBytes)
        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Descarga completada: ${task.title}")
            .setContentText("${task.displaySubtitle} · ${task.resolutionLabel} ($sizeStr)")
            .setOngoing(false)
            .setAutoCancel(true)
            .setProgress(0, 0, false)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openDownloadsPendingIntent(task.id))
            .build()

        runCatching {
            NotificationManagerCompat.from(appContext).notify(notificationIdFor(task.id), notification)
        }
    }

    private fun postPausedNotification(task: DownloadTaskRecord) {
        if (!canPostNotifications()) return
        val pct = (task.progressFraction * 100f).toInt().coerceIn(0, 100)
        val down = DownloadFormatting.formatSizeMb(task.downloadedBytes)
        val totalPart = if (task.totalBytes > 0L) " / ${DownloadFormatting.formatSizeMb(task.totalBytes)}" else ""
        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("En pausa: ${task.title}")
            .setContentText("$pct% · $down$totalPart · Pulsa para reanudar")
            .setOngoing(false)
            .setAutoCancel(true)
            .setProgress(100, pct, false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openDownloadsPendingIntent(task.id))
            .build()

        runCatching {
            NotificationManagerCompat.from(appContext).notify(notificationIdFor(task.id), notification)
        }
    }

    private fun postFailedNotification(task: DownloadTaskRecord) {
        if (!canPostNotifications()) return
        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Error en descarga: ${task.title}")
            .setContentText(task.errorMessage ?: "Pulsa para reintentar desde Descargas")
            .setOngoing(false)
            .setAutoCancel(true)
            .setProgress(0, 0, false)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openDownloadsPendingIntent(task.id))
            .build()

        runCatching {
            NotificationManagerCompat.from(appContext).notify(notificationIdFor(task.id), notification)
        }
    }

    private fun persistTasks() {
        runCatching {
            val file = File(appContext.filesDir, PERSISTENCE_FILE)
            val arr = JSONArray()
            _tasks.value.take(60).forEach { t ->
                val headersObj = JSONObject().apply {
                    t.headers.forEach { (k, v) -> put(k, v) }
                }
                arr.put(
                    JSONObject().apply {
                        put("id", t.id)
                        put("mediaId", t.mediaId)
                        put("title", t.title)
                        put("posterUrl", t.posterUrl)
                        put("backdropUrl", t.backdropUrl)
                        put("portalType", t.portalType)
                        put("isPortal", t.isPortal)
                        put("isExternalVod", t.isExternalVod)
                        put("episodeId", t.episodeId ?: "")
                        put("episodeTitle", t.episodeTitle)
                        put("seasonNumber", t.seasonNumber)
                        put("episodeNumber", t.episodeNumber)
                        put("episodeSeriesId", t.episodeSeriesId)
                        put("resolutionLabel", t.resolutionLabel)
                        put("heightPx", t.heightPx)
                        put("streamUrl", t.streamUrl)
                        put("headers", headersObj)
                        put("isHls", t.isHls)
                        put("status", t.status.name)
                        put("progressFraction", t.progressFraction.toDouble())
                        put("downloadedBytes", t.downloadedBytes)
                        put("totalBytes", t.totalBytes)
                        put("relativePath", t.relativePath ?: "")
                        put("localUri", t.localUri ?: "")
                        put("errorMessage", t.errorMessage ?: "")
                        put("autoRetryCount", t.autoRetryCount)
                        put("scheduledRetryCount", t.scheduledRetryCount)
                        put("nextAutoRetryAtMs", t.nextAutoRetryAtMs)
                        put("deviceUserAgent", t.deviceUserAgent)
                        put("deviceMacAddress", t.deviceMacAddress)
                        put("createdAtMs", t.createdAtMs)
                        put("updatedAtMs", t.updatedAtMs)
                        if (!t.audioStreamUrl.isNullOrBlank()) put("audioStreamUrl", t.audioStreamUrl)
                        if (t.isAudioMp3) put("isAudioMp3", true)
                    }
                )
            }
            file.writeText(arr.toString())
        }
    }

    private fun loadPersistedTasks(): List<DownloadTaskRecord> {
        return runCatching {
            val file = File(appContext.filesDir, PERSISTENCE_FILE)
            if (!file.exists()) return emptyList()
            val arr = JSONArray(file.readText())
            val list = mutableListOf<DownloadTaskRecord>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                val title = obj.optString("title").takeIf { it.isNotBlank() } ?: continue
                val headersObj = obj.optJSONObject("headers")
                val headersMap = buildMap {
                    if (headersObj != null) {
                        val keys = headersObj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            put(k, headersObj.optString(k))
                        }
                    }
                }
                val status = runCatching {
                    DownloadStatus.valueOf(obj.optString("status", DownloadStatus.FAILED.name))
                }.getOrDefault(DownloadStatus.FAILED)

                list += DownloadTaskRecord(
                    id = id,
                    mediaId = obj.optString("mediaId", id),
                    title = title,
                    posterUrl = obj.optString("posterUrl", ""),
                    backdropUrl = obj.optString("backdropUrl", ""),
                    portalType = obj.optString("portalType", "movie"),
                    isPortal = obj.optBoolean("isPortal", false),
                    isExternalVod = obj.optBoolean("isExternalVod", false),
                    episodeId = obj.optString("episodeId", "").takeIf { it.isNotBlank() },
                    episodeTitle = obj.optString("episodeTitle", ""),
                    seasonNumber = obj.optInt("seasonNumber", 1),
                    episodeNumber = obj.optInt("episodeNumber", 1),
                    episodeSeriesId = obj.optString("episodeSeriesId", ""),
                    resolutionLabel = obj.optString("resolutionLabel", "HD"),
                    heightPx = obj.optInt("heightPx", 0),
                    streamUrl = obj.optString("streamUrl", ""),
                    headers = headersMap,
                    isHls = obj.optBoolean("isHls", false),
                    status = status,
                    progressFraction = obj.optDouble("progressFraction", 0.0).toFloat(),
                    downloadedBytes = obj.optLong("downloadedBytes", 0L),
                    totalBytes = obj.optLong("totalBytes", 0L),
                    relativePath = obj.optString("relativePath", "").takeIf { it.isNotBlank() },
                    localUri = obj.optString("localUri", "").takeIf { it.isNotBlank() },
                    errorMessage = obj.optString("errorMessage", "").takeIf { it.isNotBlank() },
                    autoRetryCount = obj.optInt("autoRetryCount", 0),
                    scheduledRetryCount = obj.optInt("scheduledRetryCount", 0),
                    nextAutoRetryAtMs = obj.optLong("nextAutoRetryAtMs", 0L),
                    deviceUserAgent = obj.optString("deviceUserAgent", ""),
                    deviceMacAddress = obj.optString("deviceMacAddress", ""),
                    createdAtMs = obj.optLong("createdAtMs", System.currentTimeMillis()),
                    updatedAtMs = obj.optLong("updatedAtMs", System.currentTimeMillis()),
                    audioStreamUrl = obj.optString("audioStreamUrl", "").takeIf { it.isNotBlank() },
                    isAudioMp3 = obj.optBoolean("isAudioMp3", false)
                )
            }
            list
        }.getOrDefault(emptyList())
    }
}
