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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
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
    val isMovieZone: Boolean = false,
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
    val deviceUserAgent: String = "",
    val deviceMacAddress: String = "",
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    val isActive: Boolean
        get() = status == DownloadStatus.QUEUED || status == DownloadStatus.DOWNLOADING

    val displaySubtitle: String
        get() = if (!episodeId.isNullOrBlank()) {
            val epName = episodeTitle.ifBlank { "Episodio $episodeNumber" }
            "T$seasonNumber · E$episodeNumber · $epName"
        } else {
            "Película"
        }

    fun toVodDownloadOption(): VodDownloadOption = VodDownloadOption(
        label = resolutionLabel,
        heightPx = heightPx,
        url = streamUrl,
        headers = headers,
        isHls = isHls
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
        isMovieZone = isMovieZone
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
        private const val PERSISTENCE_FILE = "vod_downloads_queue.json"
        private const val NOTIFICATION_BASE_ID = 4100
    }

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _tasks = MutableStateFlow<List<DownloadTaskRecord>>(emptyList())
    val tasksFlow: StateFlow<List<DownloadTaskRecord>> = _tasks.asStateFlow()

    private val cancelledIds = ConcurrentHashMap.newKeySet<String>()
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val concurrencySemaphore = Semaphore(MAX_CONCURRENT_DOWNLOADS)
    private val dispatchLock = Any()
    private var lastNotificationUpdateMs = ConcurrentHashMap<String, Long>()

    internal var retryBackoffMs: Long = 2_000L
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
            val restored = loadPersistedTasks().map { rec ->
                if (rec.status == DownloadStatus.QUEUED || rec.status == DownloadStatus.DOWNLOADING) {
                    rec.copy(
                        status = DownloadStatus.CANCELLED,
                        speedBytesPerSec = 0L,
                        etaSeconds = -1L,
                        errorMessage = "Descarga interrumpida. Pulsa Reintentar para reanudar."
                    )
                } else {
                    rec
                }
            }
            _tasks.value = restored
        }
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
        val identity = VodDownloadManager.generateUniqueIdentity()
        val now = System.currentTimeMillis()
        val record = DownloadTaskRecord(
            id = taskId,
            mediaId = item.id,
            title = cleanTitle,
            posterUrl = item.posterUrl,
            backdropUrl = item.backdropUrl,
            portalType = item.portalType,
            isPortal = item.isPortal,
            isMovieZone = item.isMovieZone,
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
            progressFraction = 0f,
            downloadedBytes = 0L,
            totalBytes = 0L,
            speedBytesPerSec = 0L,
            etaSeconds = -1L,
            relativePath = null,
            localUri = null,
            errorMessage = null,
            autoRetryCount = 0,
            deviceUserAgent = identity.userAgent,
            deviceMacAddress = identity.macAddress,
            createdAtMs = now,
            updatedAtMs = now
        )
        _tasks.update { current ->
            listOf(record) + current.filterNot { it.id == taskId }
        }
        persistTasks()
        postProgressNotification(record)
        dispatchQueuedTasks()
        return record
    }

    fun cancel(taskId: String) {
        cancelledIds.add(taskId)
        activeJobs.remove(taskId)?.cancel()
        DnsXResolver.cancelDownloadTaskCalls(taskId)
        updateTask(taskId) {
            if (it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.DOWNLOADING) {
                it.copy(
                    status = DownloadStatus.CANCELLED,
                    speedBytesPerSec = 0L,
                    etaSeconds = -1L,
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
        val freshIdentity = VodDownloadManager.generateUniqueIdentity()
        updateTask(taskId) {
            it.copy(
                status = DownloadStatus.QUEUED,
                progressFraction = 0f,
                downloadedBytes = 0L,
                totalBytes = 0L,
                speedBytesPerSec = 0L,
                etaSeconds = -1L,
                errorMessage = null,
                autoRetryCount = 0,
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
        failedIds.forEach { cancelledIds.remove(it) }
        val now = System.currentTimeMillis()
        _tasks.update { list ->
            list.map { rec ->
                if (rec.id in failedSet && rec.status == DownloadStatus.FAILED) {
                    val freshIdentity = VodDownloadManager.generateUniqueIdentity()
                    rec.copy(
                        status = DownloadStatus.QUEUED,
                        progressFraction = 0f,
                        downloadedBytes = 0L,
                        totalBytes = 0L,
                        speedBytesPerSec = 0L,
                        etaSeconds = -1L,
                        errorMessage = null,
                        autoRetryCount = 0,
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
        activeJobs.remove(taskId)?.cancel()
        DnsXResolver.cancelDownloadTaskCalls(taskId)
        _tasks.update { list -> list.filterNot { it.id == taskId } }
        NotificationManagerCompat.from(appContext).cancel(notificationIdFor(taskId))
        persistTasks()
        dispatchQueuedTasks()
    }

    fun clearFinished() {
        _tasks.update { list -> list.filter { it.isActive } }
        persistTasks()
    }

    private fun dispatchQueuedTasks() {
        synchronized(dispatchLock) {
            val queued = _tasks.value.filter { it.status == DownloadStatus.QUEUED }
            for (candidate in queued.asReversed()) {
                if (activeJobs.containsKey(candidate.id) || cancelledIds.contains(candidate.id)) continue
                val job = scope.launch {
                    try {
                        concurrencySemaphore.withPermit {
                            val latest = _tasks.value.firstOrNull { it.id == candidate.id } ?: return@withPermit
                            if (latest.status != DownloadStatus.QUEUED || cancelledIds.contains(candidate.id)) {
                                return@withPermit
                            }
                            executeTask(latest)
                        }
                    } finally {
                        activeJobs.remove(candidate.id)
                        dispatchQueuedTasks()
                    }
                }
                activeJobs[candidate.id] = job
            }
        }
    }

    private suspend fun executeTask(task: DownloadTaskRecord) {
        if (cancelledIds.contains(task.id)) return
        var attempt = 0
        var activeIdentity = task.resolveIdentity()

        while (true) {
            if (cancelledIds.contains(task.id)) return
            updateTask(task.id) {
                it.copy(
                    status = DownloadStatus.DOWNLOADING,
                    errorMessage = null,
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
                { cancelledIds.contains(task.id) },
                { prog ->
                    updateTask(task.id) { cur ->
                        if (cur.status != DownloadStatus.DOWNLOADING) cur
                        else cur.copy(
                            progressFraction = prog.fraction,
                            downloadedBytes = prog.downloadedBytes,
                            totalBytes = prog.totalBytes,
                            speedBytesPerSec = prog.speedBytesPerSec,
                            etaSeconds = prog.etaSeconds,
                            updatedAtMs = System.currentTimeMillis()
                        )
                    }
                    val now = System.currentTimeMillis()
                    val lastNotif = lastNotificationUpdateMs[task.id] ?: 0L
                    if (now - lastNotif >= 650L) {
                        lastNotificationUpdateMs[task.id] = now
                        _tasks.value.firstOrNull { it.id == task.id }?.let { postProgressNotification(it) }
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

            val err = result.exceptionOrNull()
            val cancelled = cancelledIds.contains(task.id) ||
                err is InterruptedException ||
                err is CancellationException

            if (!cancelled && attempt < MAX_AUTO_RETRIES) {
                attempt += 1
                activeIdentity = VodDownloadManager.generateUniqueIdentity()
                updateTask(task.id) {
                    it.copy(
                        status = DownloadStatus.DOWNLOADING,
                        progressFraction = 0f,
                        downloadedBytes = 0L,
                        totalBytes = 0L,
                        speedBytesPerSec = 0L,
                        etaSeconds = -1L,
                        autoRetryCount = attempt,
                        errorMessage = "Reintentando automáticamente ($attempt/$MAX_AUTO_RETRIES)…",
                        deviceUserAgent = activeIdentity.userAgent,
                        deviceMacAddress = activeIdentity.macAddress,
                        updatedAtMs = System.currentTimeMillis()
                    )
                }
                _tasks.value.firstOrNull { it.id == task.id }?.let { postProgressNotification(it) }
                delay(retryBackoffMs * attempt)
                continue
            }

            val cleanErr = M3uAndCatalogParser.sanitizeUserErrorMessage(
                err?.message,
                "Error al descargar el archivo. Verifica tu conexión."
            )
            updateTask(task.id) {
                it.copy(
                    status = if (cancelled) DownloadStatus.CANCELLED else DownloadStatus.FAILED,
                    speedBytesPerSec = 0L,
                    etaSeconds = -1L,
                    autoRetryCount = attempt,
                    errorMessage = if (cancelled) "Descarga cancelada." else cleanErr,
                    updatedAtMs = System.currentTimeMillis()
                )
            }
            if (cancelled) {
                NotificationManagerCompat.from(appContext).cancel(notificationIdFor(task.id))
            } else {
                _tasks.value.firstOrNull { it.id == task.id }?.let { postFailedNotification(it) }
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
                        put("isMovieZone", t.isMovieZone)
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
                        put("deviceUserAgent", t.deviceUserAgent)
                        put("deviceMacAddress", t.deviceMacAddress)
                        put("createdAtMs", t.createdAtMs)
                        put("updatedAtMs", t.updatedAtMs)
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
                    isMovieZone = obj.optBoolean("isMovieZone", false),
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
                    deviceUserAgent = obj.optString("deviceUserAgent", ""),
                    deviceMacAddress = obj.optString("deviceMacAddress", ""),
                    createdAtMs = obj.optLong("createdAtMs", System.currentTimeMillis()),
                    updatedAtMs = obj.optLong("updatedAtMs", System.currentTimeMillis())
                )
            }
            list
        }.getOrDefault(emptyList())
    }
}
