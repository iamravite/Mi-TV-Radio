package cu.mitvplus.raat.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import cu.mitvplus.raat.BuildConfig
import cu.mitvplus.raat.MainActivity
import cu.mitvplus.raat.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class VodDownloadForegroundService : Service() {

    companion object {
        private const val ACTION_SYNC = "cu.mitvplus.raat.action.SYNC_DOWNLOADS"
        private const val ACTION_STOP = "cu.mitvplus.raat.action.STOP_DOWNLOADS"
        private const val NOTIFICATION_SERVICE_ID = 4099
        private const val WAKE_LOCK_TAG = "MiTvPlus:VodDownloadWakeLock"
        private const val WIFI_LOCK_TAG = "MiTvPlus:VodDownloadWifiLock"

        fun syncServiceState(context: Context, hasActiveDownloads: Boolean) {
            if (!BuildConfig.IS_MOBILE) return
            val isRobolectric = Build.FINGERPRINT.equals("robolectric", ignoreCase = true) ||
                Build.HARDWARE.equals("robolectric", ignoreCase = true)
            if (isRobolectric) return
            val appCtx = context.applicationContext
            if (hasActiveDownloads) {
                val intent = Intent(appCtx, VodDownloadForegroundService::class.java).apply {
                    action = ACTION_SYNC
                }
                runCatching {
                    ContextCompat.startForegroundService(appCtx, intent)
                }
            } else {
                val intent = Intent(appCtx, VodDownloadForegroundService::class.java).apply {
                    action = ACTION_STOP
                }
                runCatching {
                    appCtx.stopService(intent)
                }
            }
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var observerJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
        acquireLocks()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!BuildConfig.IS_MOBILE || intent?.action == ACTION_STOP) {
            stopServiceCleanly()
            return START_NOT_STICKY
        }

        val queue = VodDownloadQueueManager.getInstance(applicationContext)
        val initialActive = queue.tasksFlow.value.filter { it.isActive }
        startForegroundSafely(buildSummaryNotification(initialActive))

        if (observerJob?.isActive != true) {
            observerJob = serviceScope.launch {
                queue.tasksFlow.collectLatest { tasks ->
                    val active = tasks.filter { it.isActive }
                    if (active.isEmpty()) {
                        stopServiceCleanly()
                    } else {
                        runCatching {
                            NotificationManagerCompat.from(applicationContext)
                                .notify(NOTIFICATION_SERVICE_ID, buildSummaryNotification(active))
                        }
                    }
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        observerJob?.cancel()
        serviceScope.cancel()
        releaseLocks()
        super.onDestroy()
    }

    private fun startForegroundSafely(notification: Notification) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_SERVICE_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(NOTIFICATION_SERVICE_ID, notification)
            }
        }
    }

    private fun stopServiceCleanly() {
        releaseLocks()
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        }
        stopSelf()
    }

    private fun acquireLocks() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            if (pm != null && wakeLock == null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
                    setReferenceCounted(false)
                    acquire(4L * 60L * 60L * 1000L)
                }
            }
        }
        runCatching {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            if (wm != null && wifiLock == null) {
                @Suppress("DEPRECATION")
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                @Suppress("DEPRECATION")
                wifiLock = wm.createWifiLock(mode, WIFI_LOCK_TAG).apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        }
    }

    private fun releaseLocks() {
        runCatching {
            wakeLock?.let { if (it.isHeld) it.release() }
        }
        wakeLock = null
        runCatching {
            wifiLock?.let { if (it.isHeld) it.release() }
        }
        wifiLock = null
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            if (manager?.getNotificationChannel(VodDownloadQueueManager.CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    VodDownloadQueueManager.CHANNEL_ID,
                    "Descargas de video",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Progreso de películas y episodios descargados"
                    setShowBadge(true)
                }
                manager?.createNotificationChannel(channel)
            }
        }
    }

    private fun buildSummaryNotification(activeTasks: List<DownloadTaskRecord>): Notification {
        val count = activeTasks.size
        val title = if (count <= 1) {
            activeTasks.firstOrNull()?.title ?: "Descargas en segundo plano"
        } else {
            "$count descargas activas en segundo plano"
        }
        val totalBytes = activeTasks.sumOf { it.totalBytes.coerceAtLeast(0L) }
        val downloadedBytes = activeTasks.sumOf { it.downloadedBytes.coerceAtLeast(0L) }
        val pct = if (totalBytes > 0L) {
            ((downloadedBytes.toDouble() / totalBytes.toDouble()) * 100.0).toInt().coerceIn(0, 100)
        } else {
            activeTasks.firstOrNull()?.let { (it.progressFraction * 100f).toInt().coerceIn(0, 100) } ?: 0
        }
        val contentText = if (count == 0) {
            "Preparando cola de descargas…"
        } else {
            val downStr = DownloadFormatting.formatSizeMb(downloadedBytes)
            val totalStr = if (totalBytes > 0L) " / ${DownloadFormatting.formatSizeMb(totalBytes)}" else ""
            "$pct% · $downStr$totalStr"
        }
        val openIntent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(VodDownloadQueueManager.EXTRA_OPEN_DOWNLOADS, true)
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            NOTIFICATION_SERVICE_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(applicationContext, VodDownloadQueueManager.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setProgress(100, pct, count == 0 || (totalBytes <= 0L && pct == 0))
            .setContentIntent(pendingIntent)
            .build()
    }
}
