package cu.mrw.raat

import android.app.Application
import cu.mrw.raat.notifications.PanelMessagingManager

class MiRadioApplication : Application() {
  override fun onCreate() {
    super.onCreate()
    PanelMessagingManager.initializeOnAppStart(this)
  }
}
