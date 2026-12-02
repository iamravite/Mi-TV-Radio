package cu.mtw.raat.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.telephony.TelephonyManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.firestore
import com.google.firebase.messaging.messaging
import cu.mtw.raat.BuildConfig
import cu.mtw.raat.MainActivity
import cu.mtw.raat.R
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

private val Context.panelDataStore by preferencesDataStore(name = "panel_messaging_prefs")

object PanelMessagingManager {

  const val TOPIC_GLOBAL = "global"
  const val EXTRA_PANEL_MESSAGE_JSON = "extra_panel_message_json"
  const val EXTRA_OPENED_FROM_PUSH = "extra_opened_from_push"
  const val EXTRA_MESSAGE_ID = "extra_message_id"
  const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
  const val EXTRA_COPY_TEXT = "extra_copy_text"
  const val ACTION_INLINE_REPLY = "cu.mtw.raat.ACTION_INLINE_REPLY"
  const val ACTION_COPY_TEXT = "cu.mtw.raat.ACTION_COPY_TEXT"
  const val KEY_TEXT_REPLY = "key_text_reply"

  private val KEY_INSTALL_UUID = stringPreferencesKey("install_uuid")
  private val KEY_INSTALL_CREATED = booleanPreferencesKey("install_created_recorded")
  private val KEY_SEEN_IDS = stringSetPreferencesKey("seen_message_ids")
  private val KEY_PENDING_IN_APP_JSON = stringPreferencesKey("pending_in_app_json")

  private const val MAX_STORED_SEEN_IDS = 120
  private const val SYNC_THROTTLE_MS = 15_000L

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val lastForegroundSyncMs = AtomicLong(0L)

  @Volatile
  private var isAppInForeground = false

  private val _activeInAppMessage = MutableStateFlow<PanelMessage?>(null)
  val activeInAppMessage: StateFlow<PanelMessage?> = _activeInAppMessage.asStateFlow()

  private val _pendingUpdateConfig = MutableStateFlow<AppUpdateConfig?>(null)
  val pendingUpdateConfig: StateFlow<AppUpdateConfig?> = _pendingUpdateConfig.asStateFlow()

  private val _pendingDeepLink = MutableStateFlow<DeepLinkCommand?>(null)
  val pendingDeepLink: StateFlow<DeepLinkCommand?> = _pendingDeepLink.asStateFlow()

  private val imageHttpClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
      .connectTimeout(8, TimeUnit.SECONDS)
      .readTimeout(10, TimeUnit.SECONDS)
      .followRedirects(true)
      .followSslRedirects(true)
      .build()
  }

  private fun isFirebaseReady(context: Context): Boolean =
    runCatching { FirebaseApp.getApps(context.applicationContext).isNotEmpty() }.getOrDefault(false)

  fun ensureChannels(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val appCtx = context.applicationContext
    val manager = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    val defaultSoundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
    val defaultChannel = NotificationChannel(
      SoundProfile.DEFAULT.channelId,
      appCtx.getString(R.string.panel_channel_default_name),
      NotificationManager.IMPORTANCE_DEFAULT,
    ).apply {
      description = appCtx.getString(R.string.panel_channel_default_desc)
      setSound(
        defaultSoundUri,
        AudioAttributes.Builder()
          .setUsage(AudioAttributes.USAGE_NOTIFICATION)
          .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
          .build(),
      )
      enableVibration(true)
    }

    val alertSoundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
    val alertChannel = NotificationChannel(
      SoundProfile.ALERT.channelId,
      appCtx.getString(R.string.panel_channel_alert_name),
      NotificationManager.IMPORTANCE_HIGH,
    ).apply {
      description = appCtx.getString(R.string.panel_channel_alert_desc)
      setSound(
        alertSoundUri,
        AudioAttributes.Builder()
          .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
          .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
          .build(),
      )
      enableLights(true)
      enableVibration(true)
      vibrationPattern = longArrayOf(0L, 300L, 150L, 300L)
    }

    val softChannel = NotificationChannel(
      SoundProfile.SOFT.channelId,
      appCtx.getString(R.string.panel_channel_soft_name),
      NotificationManager.IMPORTANCE_LOW,
    ).apply {
      description = appCtx.getString(R.string.panel_channel_soft_desc)
      setSound(null, null)
      enableVibration(false)
    }

    manager.createNotificationChannels(listOf(defaultChannel, alertChannel, softChannel))
  }

  fun initializeOnAppStart(context: Context) {
    val appCtx = context.applicationContext
    ensureChannels(appCtx)
    scope.launch {
      restorePendingInApp(appCtx)
      subscribeToTopics(appCtx)
      syncInstallTelemetry(appCtx)
      refreshConfigsAndMessages(appCtx, force = true)
    }
  }

  fun onForegroundChanged(context: Context, inForeground: Boolean) {
    isAppInForeground = inForeground
    if (inForeground) {
      val appCtx = context.applicationContext
      scope.launch {
        restorePendingInApp(appCtx)
        val now = System.currentTimeMillis()
        if (now - lastForegroundSyncMs.get() >= SYNC_THROTTLE_MS) {
          refreshConfigsAndMessages(appCtx, force = false)
        }
      }
    }
  }

  fun subscribeToTopics(context: Context) {
    if (!isFirebaseReady(context)) return
    runCatching {
      val messaging = Firebase.messaging
      messaging.subscribeToTopic(TOPIC_GLOBAL)
      messaging.subscribeToTopic(BuildConfig.APPLICATION_ID)
    }
  }

  suspend fun getOrCreateInstallUuid(context: Context): String {
    val store = context.applicationContext.panelDataStore
    val existing = store.data.first()[KEY_INSTALL_UUID]
    if (!existing.isNullOrBlank()) return existing
    val generated = UUID.randomUUID().toString()
    store.edit { prefs ->
      if (prefs[KEY_INSTALL_UUID].isNullOrBlank()) {
        prefs[KEY_INSTALL_UUID] = generated
      }
    }
    return store.data.first()[KEY_INSTALL_UUID] ?: generated
  }

  private suspend fun restorePendingInApp(context: Context) {
    if (_activeInAppMessage.value != null) return
    val rawJson = context.applicationContext.panelDataStore.data.first()[KEY_PENDING_IN_APP_JSON] ?: return
    val msg = parsePanelMessageFromJson(rawJson)
    if (msg == null || (msg.expiresAtMs != null && msg.expiresAtMs <= System.currentTimeMillis())) {
      context.applicationContext.panelDataStore.edit { it.remove(KEY_PENDING_IN_APP_JSON) }
      return
    }
    _activeInAppMessage.value = msg
  }

  suspend fun handleIncomingFcmData(context: Context, data: Map<String, String>) {
    val appCtx = context.applicationContext
    ensureChannels(appCtx)
    val fallbackTitle = appCtx.getString(R.string.app_name)
    val message = parsePanelMessageFromMap(data = data, fallbackTitle = fallbackTitle) ?: return

    if (message.tipo == PanelMessageType.SILENT) {
      markMessageSeen(appCtx, message.id)
      refreshConfigsAndMessages(appCtx, force = true)
      return
    }

    if (isMessageSeen(appCtx, message.id)) return
    markMessageSeen(appCtx, message.id)

    when (message.tipo) {
      PanelMessageType.IN_APP -> {
        savePendingInApp(appCtx, message)
        _activeInAppMessage.value = message
        if (!isAppInForeground) {
          showRichNotification(appCtx, message)
        } else {
          recordUserResponse(appCtx, message.id, "open")
        }
      }
      PanelMessageType.PUSH -> {
        showRichNotification(appCtx, message)
      }
      PanelMessageType.SILENT -> Unit
    }
  }

  suspend fun refreshConfigsAndMessages(context: Context, force: Boolean) {
    val appCtx = context.applicationContext
    if (!isFirebaseReady(appCtx)) return
    val now = System.currentTimeMillis()
    if (!force && now - lastForegroundSyncMs.get() < SYNC_THROTTLE_MS) return
    lastForegroundSyncMs.set(now)

    fetchRemoteUpdateConfig(appCtx)
    syncMissedAppMessages(appCtx)
  }

  private suspend fun syncInstallTelemetry(context: Context) {
    if (!isFirebaseReady(context)) return
    runCatching {
      val uuid = getOrCreateInstallUuid(context)
      val store = context.panelDataStore
      val alreadyCreated = store.data.first()[KEY_INSTALL_CREATED] ?: false
      val deviceModel = listOf(Build.MANUFACTURER, Build.MODEL)
        .filter { it.isNotBlank() }
        .joinToString(" ")
        .trim()
      val country = resolveCountryCode(context)

      val payload = hashMapOf<String, Any>(
        "uuid" to uuid,
        "package_name" to BuildConfig.APPLICATION_ID,
        "version_code" to BuildConfig.VERSION_CODE,
        "version_name" to BuildConfig.VERSION_NAME,
        "device_model" to deviceModel,
        "android_version" to (Build.VERSION.RELEASE ?: Build.VERSION.SDK_INT.toString()),
        "country" to country,
        "province" to "",
        "city" to "",
        "last_active" to FieldValue.serverTimestamp(),
      )
      if (!alreadyCreated) {
        payload["created_at"] = FieldValue.serverTimestamp()
      }

      Firebase.firestore
        .collection("app_installs")
        .document(uuid)
        .set(payload, SetOptions.merge())
        .await()

      if (!alreadyCreated) {
        store.edit { it[KEY_INSTALL_CREATED] = true }
      }
    }
  }

  private suspend fun fetchRemoteUpdateConfig(context: Context) {
    if (!isFirebaseReady(context)) return
    runCatching {
      val snap = Firebase.firestore
        .collection("app_configs")
        .document(BuildConfig.APPLICATION_ID)
        .get()
        .await()
      if (!snap.exists()) return@runCatching
      val data = snap.data ?: return@runCatching
      val config = parseRemoteUpdateConfig(
        data = data,
        defaultApklisUrl = "https://apklis.cu/application/${BuildConfig.APPLICATION_ID}",
      )
      if (shouldShowRemoteUpdate(config, BuildConfig.VERSION_CODE.toLong())) {
        _pendingUpdateConfig.value = config
      } else {
        _pendingUpdateConfig.value = null
      }
    }
  }

  private suspend fun syncMissedAppMessages(context: Context) {
    if (!isFirebaseReady(context)) return
    runCatching {
      val snapshot = Firebase.firestore
        .collection("app_messages")
        .whereIn("target_channel", listOf(TOPIC_GLOBAL, BuildConfig.APPLICATION_ID))
        .get()
        .await()

      val seen = context.panelDataStore.data.first()[KEY_SEEN_IDS] ?: emptySet()
      val nowMs = System.currentTimeMillis()
      val fallbackTitle = context.getString(R.string.app_name)

      val pendingMessages = snapshot.documents
        .mapNotNull { doc ->
          if (seen.contains(doc.id)) return@mapNotNull null
          val data = doc.data ?: return@mapNotNull null
          parsePanelMessageFromFirestore(
            docId = doc.id,
            data = data,
            fallbackTitle = fallbackTitle,
            nowMs = nowMs,
          )
        }

      for (msg in pendingMessages) {
        markMessageSeen(context, msg.id)
        if (msg.tipo == PanelMessageType.SILENT) continue
        if (_activeInAppMessage.value == null) {
          savePendingInApp(context, msg)
          _activeInAppMessage.value = msg
          recordUserResponse(context, msg.id, "open")
        } else {
          showRichNotification(context, msg)
        }
      }
    }
  }

  suspend fun recordUserResponse(
    context: Context,
    messageId: String,
    type: String,
    encuestaPregunta: String? = null,
    selectedOption: String? = null,
    stars: Double? = null,
    replyText: String? = null,
  ) {
    val appCtx = context.applicationContext
    if (!isFirebaseReady(appCtx) || messageId.isBlank()) return
    runCatching {
      val uuid = getOrCreateInstallUuid(appCtx)
      val payload = hashMapOf<String, Any>(
        "package_name" to BuildConfig.APPLICATION_ID,
        "created_at" to FieldValue.serverTimestamp(),
        "uuid" to uuid,
        "message_id" to messageId,
        "opened" to true,
        "type" to type,
      )
      if (!encuestaPregunta.isNullOrBlank()) payload["encuesta_pregunta"] = encuestaPregunta
      if (!selectedOption.isNullOrBlank()) payload["selected_option"] = selectedOption
      if (stars != null) payload["stars"] = stars
      if (!replyText.isNullOrBlank()) payload["reply_text"] = replyText

      Firebase.firestore
        .collection("user_responses")
        .add(payload)
        .await()
    }
  }

  fun submitPollVote(context: Context, message: PanelMessage, option: String) {
    val appCtx = context.applicationContext
    scope.launch {
      recordUserResponse(
        context = appCtx,
        messageId = message.id,
        type = "poll",
        encuestaPregunta = message.encuestaPregunta.ifBlank { message.titulo },
        selectedOption = option,
      )
    }
  }

  fun submitStarRating(context: Context, message: PanelMessage, stars: Int) {
    val appCtx = context.applicationContext
    scope.launch {
      recordUserResponse(
        context = appCtx,
        messageId = message.id,
        type = "stars",
        stars = stars.toDouble(),
      )
    }
  }

  fun submitTextReply(context: Context, messageId: String, replyText: String) {
    val trimmed = replyText.trim()
    if (trimmed.isEmpty()) return
    val appCtx = context.applicationContext
    scope.launch {
      recordUserResponse(
        context = appCtx,
        messageId = messageId,
        type = "reply",
        replyText = trimmed,
      )
    }
  }

  fun dismissInAppMessage(context: Context) {
    _activeInAppMessage.value = null
    val appCtx = context.applicationContext
    scope.launch {
      appCtx.panelDataStore.edit { it.remove(KEY_PENDING_IN_APP_JSON) }
    }
  }

  fun dismissOptionalUpdateDialog() {
    val current = _pendingUpdateConfig.value ?: return
    if (!current.obligatoria) {
      _pendingUpdateConfig.value = null
    }
  }

  fun handleLaunchIntent(context: Context, intent: Intent?) {
    if (intent == null) return
    val rawJson = intent.getStringExtra(EXTRA_PANEL_MESSAGE_JSON) ?: return
    intent.removeExtra(EXTRA_PANEL_MESSAGE_JSON)
    val message = parsePanelMessageFromJson(rawJson) ?: return
    val appCtx = context.applicationContext

    scope.launch {
      recordUserResponse(appCtx, message.id, "open")
      appCtx.panelDataStore.edit { it.remove(KEY_PENDING_IN_APP_JSON) }
    }

    if (message.pantallaDestino.isNotBlank()) {
      _pendingDeepLink.value = DeepLinkCommand(
        pantallaDestino = message.pantallaDestino,
        parametroId = message.parametroId,
      )
    }

    if (message.hasInteractiveWidgets || message.pantallaDestino.isBlank()) {
      _activeInAppMessage.value = message
    }
  }

  fun consumeDeepLink() {
    _pendingDeepLink.value = null
  }

  fun triggerDeepLink(pantallaDestino: String, parametroId: String = "") {
    if (pantallaDestino.isNotBlank() || parametroId.isNotBlank()) {
      _pendingDeepLink.value = DeepLinkCommand(pantallaDestino, parametroId)
    }
  }

  private suspend fun showRichNotification(context: Context, message: PanelMessage) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      val granted = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.POST_NOTIFICATIONS,
      ) == PackageManager.PERMISSION_GRANTED
      if (!granted) return
    }

    val bigPicture = message.imageUrls.firstOrNull()?.let { downloadBitmap(it) }
    val largeIcon = runCatching {
      BitmapFactory.decodeResource(context.resources, R.mipmap.ic_launcher)
    }.getOrNull()

    val tapIntent = Intent(context, MainActivity::class.java).apply {
      flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
      putExtra(EXTRA_PANEL_MESSAGE_JSON, message.toJsonString())
      putExtra(EXTRA_OPENED_FROM_PUSH, true)
    }
    val tapPendingIntent = PendingIntent.getActivity(
      context,
      message.notificationId,
      tapIntent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    val priority = when (message.soundProfile) {
      SoundProfile.ALERT -> NotificationCompat.PRIORITY_HIGH
      SoundProfile.DEFAULT -> NotificationCompat.PRIORITY_DEFAULT
      SoundProfile.SOFT -> NotificationCompat.PRIORITY_LOW
    }

    val builder = NotificationCompat.Builder(context, message.soundProfile.channelId)
      .setSmallIcon(R.drawable.ic_stat_notify)
      .setColor(ContextCompat.getColor(context, R.color.crimson_deep))
      .setContentTitle(message.titulo)
      .setContentText(message.cuerpo)
      .setPriority(priority)
      .setAutoCancel(true)
      .setContentIntent(tapPendingIntent)

    if (largeIcon != null) {
      builder.setLargeIcon(largeIcon)
    }

    if (bigPicture != null) {
      builder.setStyle(
        NotificationCompat.BigPictureStyle()
          .bigPicture(bigPicture)
          .bigLargeIcon(null as Bitmap?)
          .setSummaryText(message.cuerpo),
      )
    } else if (message.cuerpo.isNotBlank()) {
      builder.setStyle(
        NotificationCompat.BigTextStyle()
          .bigText(message.cuerpo),
      )
    }

    var actionCount = 0
    val maxActions = 3

    if (message.permitirRespuesta && actionCount < maxActions) {
      val remoteInput = RemoteInput.Builder(KEY_TEXT_REPLY)
        .setLabel(context.getString(R.string.panel_reply_hint))
        .build()
      val replyIntent = Intent(context, NotificationActionReceiver::class.java).apply {
        action = ACTION_INLINE_REPLY
        putExtra(EXTRA_MESSAGE_ID, message.id)
        putExtra(EXTRA_NOTIFICATION_ID, message.notificationId)
      }
      val replyFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
      } else {
        PendingIntent.FLAG_UPDATE_CURRENT
      }
      val replyPending = PendingIntent.getBroadcast(
        context,
        message.notificationId + 1,
        replyIntent,
        replyFlags,
      )
      val replyAction = NotificationCompat.Action.Builder(
        R.drawable.ic_stat_notify,
        context.getString(R.string.panel_reply_action),
        replyPending,
      )
        .addRemoteInput(remoteInput)
        .setAllowGeneratedReplies(true)
        .build()
      builder.addAction(replyAction)
      actionCount++
    }

    if (message.webUrl.isNotBlank() && actionCount < maxActions) {
      val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse(message.webUrl)).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK
      }
      val webPending = PendingIntent.getActivity(
        context,
        message.notificationId + 2,
        webIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
      builder.addAction(
        R.drawable.ic_stat_notify,
        context.getString(R.string.panel_open_link),
        webPending,
      )
      actionCount++
    }

    val contactUri = resolveContactUri(message.contactoDirecto, message.tipoContacto)
    if (contactUri != null && actionCount < maxActions) {
      val contactLabel = when (message.tipoContacto) {
        ContactType.WHATSAPP -> context.getString(R.string.panel_contact_whatsapp)
        ContactType.TELEGRAM -> context.getString(R.string.panel_contact_telegram)
        ContactType.PHONE -> context.getString(R.string.panel_contact_phone)
        null -> context.getString(R.string.panel_open_link)
      }
      val intentAction = if (message.tipoContacto == ContactType.PHONE) Intent.ACTION_DIAL else Intent.ACTION_VIEW
      val contactIntent = Intent(intentAction, Uri.parse(contactUri)).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK
      }
      val contactPending = PendingIntent.getActivity(
        context,
        message.notificationId + 3,
        contactIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
      builder.addAction(R.drawable.ic_stat_notify, contactLabel, contactPending)
      actionCount++
    }

    if (message.correo.isNotBlank() && actionCount < maxActions) {
      val mailIntent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${message.correo}")).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK
      }
      val mailPending = PendingIntent.getActivity(
        context,
        message.notificationId + 4,
        mailIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
      builder.addAction(
        R.drawable.ic_stat_notify,
        context.getString(R.string.panel_send_email),
        mailPending,
      )
      actionCount++
    }

    if (message.textoCopiar.isNotBlank() && actionCount < maxActions) {
      val copyIntent = Intent(context, NotificationActionReceiver::class.java).apply {
        action = ACTION_COPY_TEXT
        putExtra(EXTRA_MESSAGE_ID, message.id)
        putExtra(EXTRA_NOTIFICATION_ID, message.notificationId)
        putExtra(EXTRA_COPY_TEXT, message.textoCopiar)
      }
      val copyPending = PendingIntent.getBroadcast(
        context,
        message.notificationId + 5,
        copyIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
      builder.addAction(
        R.drawable.ic_stat_notify,
        context.getString(R.string.panel_copy_text),
        copyPending,
      )
    }

    runCatching {
      NotificationManagerCompat.from(context).notify(message.notificationId, builder.build())
    }
  }

  private suspend fun downloadBitmap(url: String): Bitmap? = withContext(Dispatchers.IO) {
    runCatching {
      val request = Request.Builder().url(url).build()
      imageHttpClient.newCall(request).execute().use { response ->
        if (!response.isSuccessful) return@use null
        val bytes = response.body?.bytes() ?: return@use null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sampleSize = 1
        while (bounds.outWidth / sampleSize > 1024 || bounds.outHeight / sampleSize > 1024) {
          sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
      }
    }.getOrNull()
  }

  private suspend fun isMessageSeen(context: Context, messageId: String): Boolean {
    val seen = context.panelDataStore.data.first()[KEY_SEEN_IDS] ?: emptySet()
    return seen.contains(messageId)
  }

  private suspend fun markMessageSeen(context: Context, messageId: String) {
    context.panelDataStore.edit { prefs ->
      val current = prefs[KEY_SEEN_IDS]?.toMutableList() ?: mutableListOf()
      if (!current.contains(messageId)) {
        current.add(messageId)
      }
      prefs[KEY_SEEN_IDS] = current.takeLast(MAX_STORED_SEEN_IDS).toSet()
    }
  }

  private suspend fun savePendingInApp(context: Context, message: PanelMessage) {
    context.panelDataStore.edit { prefs ->
      prefs[KEY_PENDING_IN_APP_JSON] = message.toJsonString()
    }
  }

  private fun resolveCountryCode(context: Context): String {
    val telephony = runCatching {
      context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
    }.getOrNull()
    val netCountry = telephony?.networkCountryIso?.trim().orEmpty()
    if (netCountry.length == 2) return netCountry.uppercase(Locale.ROOT)
    val simCountry = telephony?.simCountryIso?.trim().orEmpty()
    if (simCountry.length == 2) return simCountry.uppercase(Locale.ROOT)
    val localeCountry = Locale.getDefault().country.trim()
    return if (localeCountry.isNotEmpty()) localeCountry.uppercase(Locale.ROOT) else ""
  }
}
