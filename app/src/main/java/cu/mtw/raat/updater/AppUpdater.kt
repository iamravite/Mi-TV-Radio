package cu.mtw.raat.updater

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import okhttp3.*
import org.json.JSONObject
import java.io.File
import java.io.IOException

class AppUpdater(private val context: Context, private val isFireTv: Boolean) {

    private val client = OkHttpClient()

    fun checkForUpdate(currentVersionName: String, repoOwner: String, repoName: String) {
        val apiUrl = "https://api.github.com/repos/$repoOwner/$repoName/releases/latest"
        val request = Request.Builder().url(apiUrl).header("Accept", "application/vnd.github+json").build()

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {}

            override fun onResponse(call: Call, response: Response) {
                if (!response.isSuccessful) return
                val body = response.body?.string() ?: return
                try {
                    val json = JSONObject(body)
                    val tagName = json.optString("tag_name", "").removePrefix("v")
                    if (tagName.isNotEmpty() && tagName != currentVersionName) {
                        val assets = json.getJSONArray("assets")
                        var targetAssetUrl: String? = null
                        var targetAssetName: String? = null

                        for (i in 0 until assets.length()) {
                            val asset = assets.getJSONObject(i)
                            val name = asset.getString("name")
                            val downloadUrl = asset.getString("browser_download_url")

                            // Filtrado estricto por variante (FireTV vs Apklis)
                            if (isFireTv) {
                                if (name.contains("FireTV", ignoreCase = true) && name.endsWith(".apk")) {
                                    targetAssetUrl = downloadUrl
                                    targetAssetName = name
                                    break
                                }
                            } else {
                                if (name.contains("Apklis", ignoreCase = true) && name.endsWith(".apk")) {
                                    targetAssetUrl = downloadUrl
                                    targetAssetName = name
                                    break
                                }
                            }
                        }

                        if (targetAssetUrl != null && targetAssetName != null) {
                            if (isFireTv) {
                                downloadAndInstallFireTvApk(tagName, targetAssetUrl, targetAssetName)
                            } else {
                                showApklisUpdateNotification(tagName)
                            }
                        }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        })
    }

    private fun showApklisUpdateNotification(newVersion: String) {
        val channelId = "apklis_update_channel"
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, "Actualizaciones Apklis", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Notificaciones de nuevas versiones en Apklis"
            }
            notificationManager.createNotificationChannel(channel)
        }

        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://apklis.cu/application/cu.mtw.raat")).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        val pendingIntent = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_menu_upload)
            .setContentTitle("¡Actualización en Apklis! (v$newVersion)")
            .setContentText("Toca para actualizar desde la web de Apklis.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        notificationManager.notify(1001, notification)
    }

    private fun downloadAndInstallFireTvApk(newVersion: String, apkUrl: String, fileName: String) {
        val request = Request.Builder().url(apkUrl).build()
        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {}

            override fun onResponse(call: Call, response: Response) {
                if (!response.isSuccessful) return
                val body = response.body ?: return
                
                val downloadDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.cacheDir
                val apkFile = File(downloadDir, fileName)

                try {
                    apkFile.outputStream().use { output ->
                        body.byteStream().copyTo(output)
                    }

                    // Borrar el APK descargado tras un breve tiempo para liberar espacio en FireTV
                    showInstallNotification(newVersion, apkFile)
                } catch (ex: Exception) {
                    ex.printStackTrace()
                }
            }
        })
    }

    private fun showInstallNotification(newVersion: String, apkFile: File) {
        val channelId = "firetv_update_channel"
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, "Actualizaciones FireTV", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Instalador automático para FireTV"
            }
            notificationManager.createNotificationChannel(channel)
        }

        val apkUri: Uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        } else {
            Uri.fromFile(apkFile)
        }

        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val pendingIntent = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_menu_upload)
            .setContentTitle("Actualización FireTV v$newVersion lista")
            .setContentText("Toca para instalar. El archivo se borrará al finalizar.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        notificationManager.notify(1002, notification)

        // Limpiar el archivo descargado después de 5 minutos para no acumular basura en FireTV
        android.os.Handler(context.mainLooper).postDelayed({
            try {
                if (apkFile.exists()) {
                    apkFile.delete()
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }, 300000L)
    }
}
