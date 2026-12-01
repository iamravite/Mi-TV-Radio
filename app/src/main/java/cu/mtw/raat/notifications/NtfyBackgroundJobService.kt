package cu.mtw.raat.notifications

import android.app.job.JobParameters
import android.app.job.JobService
import androidx.annotation.Keep
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

@Keep
class NtfyBackgroundJobService : JobService() {

  private val jobScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private var activeJob: Job? = null

  override fun onStartJob(params: JobParameters?): Boolean {
    activeJob = jobScope.launch {
      val success = NtfyPushManager.pollPendingMessagesWithRetries(applicationContext, attempts = 2)
      jobFinished(params, !success)
    }
    return true
  }

  override fun onStopJob(params: JobParameters?): Boolean {
    activeJob?.cancel()
    return true
  }

  override fun onDestroy() {
    activeJob?.cancel()
    jobScope.cancel()
    super.onDestroy()
  }
}
