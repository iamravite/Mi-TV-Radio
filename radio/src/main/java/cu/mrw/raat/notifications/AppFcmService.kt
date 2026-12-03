package cu.mrw.raat.notifications

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

class AppFcmService : FirebaseMessagingService() {

  @Suppress("OVERRIDE_DEPRECATION")
  override fun onNewToken(token: String) {
    super.onNewToken(token)
    PanelMessagingManager.onNewFcmToken(applicationContext, token)
  }

  override fun onMessageReceived(message: RemoteMessage) {
    super.onMessageReceived(message)
    val mergedData = buildMap<String, String> {
      putAll(message.data)
      val notification = message.notification
      if (notification != null) {
        if (!containsKey("titulo") && !containsKey("title") && !notification.title.isNullOrBlank()) {
          put("titulo", notification.title.orEmpty())
        }
        if (!containsKey("cuerpo") && !containsKey("body") && !notification.body.isNullOrBlank()) {
          put("cuerpo", notification.body.orEmpty())
        }
      }
      if (!containsKey("message_id") && !containsKey("id") && !message.messageId.isNullOrBlank()) {
        put("message_id", message.messageId.orEmpty())
      }
    }
    if (mergedData.isEmpty()) return

    runBlocking(Dispatchers.IO) {
      PanelMessagingManager.handleIncomingFcmData(applicationContext, mergedData)
    }
  }
}
