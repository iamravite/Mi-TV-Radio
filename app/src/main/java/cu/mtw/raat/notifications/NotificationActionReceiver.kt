package cu.mtw.raat.notifications

import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import cu.mtw.raat.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class NotificationActionReceiver : BroadcastReceiver() {

  override fun onReceive(context: Context, intent: Intent) {
    val messageId = intent.getStringExtra(PanelMessagingManager.EXTRA_MESSAGE_ID).orEmpty()
    val notificationId = intent.getIntExtra(PanelMessagingManager.EXTRA_NOTIFICATION_ID, -1)

    when (intent.action) {
      PanelMessagingManager.ACTION_INLINE_REPLY -> {
        val replyText = RemoteInput.getResultsFromIntent(intent)
          ?.getCharSequence(PanelMessagingManager.KEY_TEXT_REPLY)
          ?.toString()
          ?.trim()
          .orEmpty()

        if (notificationId >= 0) {
          NotificationManagerCompat.from(context).cancel(notificationId)
        }
        if (replyText.isNotEmpty() && messageId.isNotEmpty()) {
          Toast.makeText(context, context.getString(R.string.panel_reply_sent), Toast.LENGTH_SHORT).show()
          val pendingResult = goAsync()
          CoroutineScope(Dispatchers.IO).launch {
            try {
              PanelMessagingManager.recordUserResponse(
                context = context,
                messageId = messageId,
                type = "reply",
                replyText = replyText,
              )
            } finally {
              pendingResult.finish()
            }
          }
        }
      }

      PanelMessagingManager.ACTION_COPY_TEXT -> {
        val textToCopy = intent.getStringExtra(PanelMessagingManager.EXTRA_COPY_TEXT).orEmpty()
        if (textToCopy.isNotEmpty()) {
          val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
          clipboard.setPrimaryClip(ClipData.newPlainText("panel_copy", textToCopy))
          Toast.makeText(context, context.getString(R.string.panel_copied_toast), Toast.LENGTH_SHORT).show()
        }
        if (notificationId >= 0) {
          NotificationManagerCompat.from(context).cancel(notificationId)
        }
        if (messageId.isNotEmpty()) {
          val pendingResult = goAsync()
          CoroutineScope(Dispatchers.IO).launch {
            try {
              PanelMessagingManager.recordUserResponse(
                context = context,
                messageId = messageId,
                type = "open",
              )
            } finally {
              pendingResult.finish()
            }
          }
        }
      }
    }
  }
}
