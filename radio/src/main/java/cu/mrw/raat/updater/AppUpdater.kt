package cu.mrw.raat.updater

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import java.io.IOException
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject

class AppUpdater(private val context: Context) {

  private val client = OkHttpClient()

  fun checkForUpdate(currentVersionName: String, repoOwner: String, repoName: String) {
    val apiUrl = "https://api.github.com/repos/$repoOwner/$repoName/releases/latest"
    val request = Request.Builder()
      .url(apiUrl)
      .header("Accept", "application/vnd.github+json")
      .build()

    client.newCall(request).enqueue(object : Callback {
      override fun onFailure(call: Call, e: IOException) {}

      override fun onResponse(call: Call, response: Response) {
        if (!response.isSuccessful) return
        val body = response.body?.string() ?: return
        runCatching {
          val json = JSONObject(body)
          val latestVersion = json.optString("tag_name", "").removePrefix("v").trim()
          if (latestVersion.isNotEmpty() && latestVersion != currentVersionName) {
            val assets = json.optJSONArray("assets") ?: return@runCatching
            var hasRadioAsset = false
            for (i in 0 until assets.length()) {
              val assetName = assets.optJSONObject(i)?.optString("name", "").orEmpty()
              if (assetName.contains("MiRadio", ignoreCase = true) && assetName.endsWith(".apk")) {
                hasRadioAsset = true
                break
              }
            }
            if (hasRadioAsset) {
              showApklisUpdateNotification(latestVersion)
            }
          }
        }
      }
    })
  }

  private fun showApklisUpdateNotification(newVersion: String) {
    val channelId = "apklis_radio_update_channel"
    val notificationManager =
      context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val channel = NotificationChannel(
        channelId,
        "Actualizaciones Apklis",
        NotificationManager.IMPORTANCE_HIGH,
      ).apply {
        description = "Notificaciones de nuevas versiones de Mi Radio en Apklis"
      }
      notificationManager.createNotificationChannel(channel)
    }

    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://apklis.cu/application/cu.mrw.raat")).apply {
      flags = Intent.FLAG_ACTIVITY_NEW_TASK
    }
    val pendingIntent = PendingIntent.getActivity(
      context,
      0,
      intent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    val notification = NotificationCompat.Builder(context, channelId)
      .setSmallIcon(cu.mrw.raat.R.drawable.ic_stat_notify)
      .setContentTitle("¡Actualización en Apklis! (v$newVersion)")
      .setContentText("Toca para actualizar Mi Radio desde Apklis.")
      .setPriority(NotificationCompat.PRIORITY_HIGH)
      .setAutoCancel(true)
      .setContentIntent(pendingIntent)
      .build()

    notificationManager.notify(1011, notification)
  }
}
