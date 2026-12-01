package cu.mrw.raat

import android.app.Application
import cu.mrw.raat.notifications.NtfyPushManager

class MiRadioApplication : Application() {
  override fun onCreate() {
    super.onCreate()
    NtfyPushManager.ensureInitialized(this)
  }
}
