package cu.mtw.raat.notifications

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import androidx.annotation.Keep
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.text.HtmlCompat
import cu.mtw.raat.MainActivity
import cu.mtw.raat.R
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

@Keep
data class NtfyMessageEvent(
  val id: String,
  val timestampSec: Long,
  val title: String,
  val message: String,
  val clickUrl: String?,
  val linkUrl: String?,
)

private val ANCHOR_HREF_REGEX = Regex(
  """<a\s+[^>]*href\s*=\s*["'](https?://[^"'\s<>]+)["'][^>]*>""",
  setOf(RegexOption.IGNORE_CASE),
)

private val PLAIN_URL_REGEX = Regex(
  """https?://[^\s<>"')\]]+""",
  setOf(RegexOption.IGNORE_CASE),
)

private val HTML_TAG_DETECT_REGEX = Regex("""<[a-zA-Z!/][^>]*>""")

internal fun decodeHtmlToReadableText(raw: String): String {
  if (raw.isBlank()) return ""
  val looksLikeHtml = HTML_TAG_DETECT_REGEX.containsMatchIn(raw) || raw.contains("&")
  val decoded = if (looksLikeHtml) {
    HtmlCompat.fromHtml(raw, HtmlCompat.FROM_HTML_MODE_COMPACT).toString()
  } else {
    raw
  }
  return decoded
    .replace('\u00A0', ' ')
    .lines()
    .map { it.trimEnd() }
    .joinToString("\n")
    .replace(Regex("\n{3,}"), "\n\n")
    .trim()
}

internal fun extractHttpUrls(rawText: String, decodedText: String): List<String> {
  val found = LinkedHashSet<String>()
  ANCHOR_HREF_REGEX.findAll(rawText).forEach { match ->
    match.groupValues.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }?.let { found.add(it) }
  }
  PLAIN_URL_REGEX.findAll(decodedText).forEach { match ->
    match.value.trim().trimEnd('.', ',', ';', ':').takeIf { it.isNotEmpty() }?.let { found.add(it) }
  }
  PLAIN_URL_REGEX.findAll(rawText).forEach { match ->
    match.value.trim().trimEnd('.', ',', ';', ':').takeIf { it.isNotEmpty() }?.let { found.add(it) }
  }
  return found.toList()
}

internal fun parseNtfyJsonEvent(
  rawJson: String,
  defaultTitle: String,
): NtfyMessageEvent? {
  val trimmed = rawJson.trim()
  if (trimmed.isEmpty() || !trimmed.startsWith("{")) return null

  return runCatching {
    val json = JSONObject(trimmed)
    if (json.optString("event", "") != "message") return@runCatching null

    val id = json.optString("id", "").trim()
    val timestampSec = json.optLong("time", 0L)
    val rawTitle = json.optString("title", "").trim()
    val rawMessage = json.optString("message", "").trim()

    val cleanTitle = decodeHtmlToReadableText(rawTitle).ifBlank { defaultTitle }
    val cleanMessage = decodeHtmlToReadableText(rawMessage)

    if (cleanMessage.isBlank() && rawTitle.isBlank()) {
      return@runCatching null
    }

    val explicitClickUrl = json.optString("click", "").trim()
      .takeIf { it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true) }

    var actionViewUrl: String? = null
    val actions = json.optJSONArray("actions")
    if (actions != null) {
      for (i in 0 until actions.length()) {
        val act = actions.optJSONObject(i) ?: continue
        val url = act.optString("url", "").trim()
        if (url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true)) {
          actionViewUrl = url
          break
        }
      }
    }

    val extractedUrls = extractHttpUrls(rawMessage, cleanMessage)
    val firstLinkUrl = explicitClickUrl ?: actionViewUrl ?: extractedUrls.firstOrNull()

    NtfyMessageEvent(
      id = id,
      timestampSec = timestampSec,
      title = cleanTitle,
      message = cleanMessage.ifBlank { cleanTitle },
      clickUrl = explicitClickUrl,
      linkUrl = firstLinkUrl,
    )
  }.getOrNull()
}

@Keep
object NtfyPushManager {

  const val NTFY_SSE_URL = "https://ntfy.sh/cu-mtw-raat/sse"
  const val NTFY_POLL_URL = "https://ntfy.sh/cu-mtw-raat/json"
  private const val PREFS_NAME = "mitv_ntfy_prefs"
  private const val KEY_LAST_TIMESTAMP = "last_timestamp_sec"
  private const val KEY_SEEN_IDS = "seen_ids"
  private const val MESSAGES_CHANNEL_ID = "ntfy_messages_channel"
  private const val MESSAGE_NOTIFICATION_BASE_ID = 3000
  private const val BACKGROUND_POLL_JOB_ID = 4101
  private const val MAX_SEEN_IDS = 120

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val isStreaming = AtomicBoolean(false)
  private val notificationSeq = AtomicInteger(0)

  private val streamClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
      .connectTimeout(15, TimeUnit.SECONDS)
      .readTimeout(0, TimeUnit.MILLISECONDS)
      .writeTimeout(15, TimeUnit.SECONDS)
      .retryOnConnectionFailure(true)
      .build()
  }

  private val pollClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
      .connectTimeout(12, TimeUnit.SECONDS)
      .readTimeout(15, TimeUnit.SECONDS)
      .writeTimeout(12, TimeUnit.SECONDS)
      .retryOnConnectionFailure(true)
      .build()
  }

  @Volatile
  private var activeStreamCall: Call? = null

  @Volatile
  private var streamJob: Job? = null

  fun startInAppStream(context: Context) {
    val appCtx = context.applicationContext
    ensureNotificationChannel(appCtx)
    ensureBaselineTimestamp(appCtx)
    scheduleBackgroundPolling(appCtx)

    if (!isStreaming.compareAndSet(false, true)) return

    streamJob = scope.launch {
      var backoffMs = 3_000L
      while (isActive && isStreaming.get()) {
        val ok = runSseConnection(appCtx)
        if (!isActive || !isStreaming.get()) break
        backoffMs = if (ok) 3_000L else (backoffMs * 2).coerceAtMost(30_000L)
        delay(backoffMs)
      }
    }
  }

  fun stopInAppStream() {
    isStreaming.set(false)
    activeStreamCall?.cancel()
    activeStreamCall = null
    streamJob?.cancel()
    streamJob = null
  }

  fun scheduleBackgroundPolling(context: Context) {
    val appCtx = context.applicationContext
    ensureBaselineTimestamp(appCtx)
    val scheduler = appCtx.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
    if (scheduler.getPendingJob(BACKGROUND_POLL_JOB_ID) != null) return

    val jobInfo = JobInfo.Builder(
      BACKGROUND_POLL_JOB_ID,
      ComponentName(appCtx, NtfyBackgroundJobService::class.java),
    )
      .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
      .setPeriodic(15L * 60L * 1000L)
      .setPersisted(true)
      .build()

    runCatching { scheduler.schedule(jobInfo) }
  }

  fun pollPendingMessages(context: Context): Boolean {
    val appCtx = context.applicationContext
    ensureNotificationChannel(appCtx)
    val sinceSec = ensureBaselineTimestamp(appCtx)
    val url = "$NTFY_POLL_URL?poll=1&since=$sinceSec"
    val request = Request.Builder()
      .url(url)
      .header("Accept", "application/x-ndjson, application/json")
      .build()

    return try {
      pollClient.newCall(request).execute().use { response ->
        if (!response.isSuccessful) return false
        val body = response.body?.string().orEmpty()
        if (body.isNotBlank()) {
          body.lineSequence().forEach { line ->
            processIncomingJson(appCtx, line)
          }
        }
        true
      }
    } catch (_ignored: IOException) {
      false
    } catch (_ignored: Exception) {
      false
    }
  }

  private fun runSseConnection(context: Context): Boolean {
    val sinceSec = ensureBaselineTimestamp(context)
    val streamUrl = "$NTFY_SSE_URL?since=$sinceSec"

    val request = Request.Builder()
      .url(streamUrl)
      .header("Accept", "text/event-stream")
      .header("Cache-Control", "no-cache")
      .build()

    val call = streamClient.newCall(request)
    activeStreamCall = call

    return try {
      call.execute().use { response ->
        if (!response.isSuccessful) return false
        val source = response.body?.source() ?: return false
        val dataBuffer = StringBuilder()
        var currentEventName = ""

        while (scope.isActive && isStreaming.get()) {
          val line = source.readUtf8Line() ?: break
          when {
            line.isEmpty() -> {
              if (dataBuffer.isNotEmpty()) {
                if (currentEventName != "open" && currentEventName != "keepalive") {
                  processIncomingJson(context, dataBuffer.toString())
                }
                dataBuffer.setLength(0)
              }
              currentEventName = ""
            }
            line.startsWith(":") -> {
              // SSE heartbeat comment
            }
            line.startsWith("event:") -> {
              currentEventName = line.removePrefix("event:").trim()
            }
            line.startsWith("data:") -> {
              if (dataBuffer.isNotEmpty()) dataBuffer.append('\n')
              dataBuffer.append(line.removePrefix("data:").trimStart())
            }
          }
        }
        true
      }
    } catch (_ignored: IOException) {
      false
    } catch (_ignored: Exception) {
      false
    } finally {
      if (activeStreamCall === call) {
        activeStreamCall = null
      }
    }
  }

  private fun processIncomingJson(context: Context, rawJson: String) {
    val defaultTitle = context.getString(R.string.app_name)
    val event = parseNtfyJsonEvent(rawJson, defaultTitle) ?: return

    synchronized(this) {
      val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      val editor = prefs.edit()

      if (event.id.isNotBlank()) {
        val currentSeen = prefs.getStringSet(KEY_SEEN_IDS, emptySet())
          ?.toMutableList()
          ?: mutableListOf()
        if (currentSeen.contains(event.id)) {
          return
        }
        currentSeen.add(event.id)
        if (currentSeen.size > MAX_SEEN_IDS) {
          currentSeen.removeAt(0)
        }
        editor.putStringSet(KEY_SEEN_IDS, currentSeen.toSet())
      }

      if (event.timestampSec > 0L) {
        val prevTime = prefs.getLong(KEY_LAST_TIMESTAMP, 0L)
        if (event.timestampSec >= prevTime) {
          editor.putLong(KEY_LAST_TIMESTAMP, event.timestampSec + 1L)
        }
      }
      editor.apply()
    }

    showNativeNotification(context, event)
  }

  private fun ensureBaselineTimestamp(context: Context): Long {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val existing = prefs.getLong(KEY_LAST_TIMESTAMP, 0L)
    if (existing > 0L) return existing
    val nowSec = System.currentTimeMillis() / 1000L
    prefs.edit().putLong(KEY_LAST_TIMESTAMP, nowSec).apply()
    return nowSec
  }

  private fun ensureNotificationChannel(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    if (manager.getNotificationChannel(MESSAGES_CHANNEL_ID) != null) return

    val channel = NotificationChannel(
      MESSAGES_CHANNEL_ID,
      context.getString(R.string.ntfy_messages_channel_name),
      NotificationManager.IMPORTANCE_HIGH,
    ).apply {
      description = context.getString(R.string.ntfy_messages_channel_desc)
      enableVibration(true)
      enableLights(true)
    }
    manager.createNotificationChannel(channel)
  }

  @SuppressLint("MissingPermission")
  private fun showNativeNotification(context: Context, event: NtfyMessageEvent) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      val granted = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.POST_NOTIFICATIONS,
      ) == PackageManager.PERMISSION_GRANTED
      if (!granted) return
    }

    val seq = notificationSeq.incrementAndGet()
    val notificationId = MESSAGE_NOTIFICATION_BASE_ID + (seq % 1000)

    val tapIntent = if (!event.clickUrl.isNullOrBlank()) {
      Intent(Intent.ACTION_VIEW, Uri.parse(event.clickUrl)).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK
      }
    } else {
      Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
      }
    }

    val contentPendingIntent = PendingIntent.getActivity(
      context,
      notificationId,
      tapIntent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    val appLargeIcon = runCatching {
      BitmapFactory.decodeResource(context.resources, R.mipmap.ic_launcher)
    }.getOrNull()

    val builder = NotificationCompat.Builder(context, MESSAGES_CHANNEL_ID)
      .setSmallIcon(R.drawable.ic_stat_notify)
      .setColor(ContextCompat.getColor(context, R.color.crimson_deep))
      .setContentTitle(event.title)
      .setContentText(event.message)
      .setStyle(
        NotificationCompat.BigTextStyle()
          .setBigContentTitle(event.title)
          .bigText(event.message),
      )
      .setPriority(NotificationCompat.PRIORITY_HIGH)
      .setCategory(NotificationCompat.CATEGORY_MESSAGE)
      .setDefaults(NotificationCompat.DEFAULT_ALL)
      .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
      .setAutoCancel(true)
      .setContentIntent(contentPendingIntent)

    if (appLargeIcon != null) {
      builder.setLargeIcon(appLargeIcon)
    }

    if (!event.linkUrl.isNullOrBlank()) {
      val openLinkIntent = Intent(Intent.ACTION_VIEW, Uri.parse(event.linkUrl)).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK
      }
      val linkPendingIntent = PendingIntent.getActivity(
        context,
        notificationId + 10_000,
        openLinkIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
      builder.addAction(
        0,
        context.getString(R.string.ntfy_open_link),
        linkPendingIntent,
      )
    }

    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    manager.notify(notificationId, builder.build())
  }
}
