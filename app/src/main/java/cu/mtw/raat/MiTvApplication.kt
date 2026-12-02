package cu.mtw.raat

import android.app.Application
import cu.mtw.raat.notifications.PanelMessagingManager

class MiTvApplication : Application() {
  override fun onCreate() {
    super.onCreate()
    PanelMessagingManager.initializeOnAppStart(this)
  }
}
