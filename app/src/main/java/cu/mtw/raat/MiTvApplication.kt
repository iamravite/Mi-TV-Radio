package cu.mtw.raat

import android.app.Application
import cu.mtw.raat.notifications.NtfyPushManager

class MiTvApplication : Application() {
  override fun onCreate() {
    super.onCreate()
    NtfyPushManager.ensureInitialized(this)
  }
}
