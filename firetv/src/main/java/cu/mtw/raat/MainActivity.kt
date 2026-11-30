package cu.mtw.raat

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cu.mtw.raat.ui.screens.FireTvPlayerScreen
import cu.mtw.raat.ui.theme.MiTvTheme
import cu.mtw.raat.ui.viewmodel.FireTvViewModel
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {

  private val viewModel: FireTvViewModel by viewModels()

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    hideSystemBars()

    setContent {
      MiTvTheme {
        val uiState by viewModel.uiState.collectAsStateWithLifecycle()
        val playerState by viewModel.playerState.collectAsStateWithLifecycle()
        var showSplash by remember { mutableStateOf(true) }

        LaunchedEffect(Unit) {
          delay(1050L)
          showSplash = false
        }

        FireTvPlayerScreen(
          uiState = uiState,
          playerState = playerState,
          player = viewModel.playerManager.player,
          imageLoader = viewModel.imageLoader,
          showSplash = showSplash,
          onSelectChannel = viewModel::selectChannel,
          onZapChannel = viewModel::zapChannel,
          onTogglePanel = viewModel::togglePanel,
          onClosePanel = viewModel::closePanel,
          onSelectQuality = viewModel::selectQuality,
          onExpandedSubParentChange = viewModel::setExpandedSubParent,
          onShowOsd = viewModel::showOsdAndResetTimer,
          onHideOsd = viewModel::hideOsd,
          onAboutVisibilityChange = viewModel::setAboutDialogVisible,
          onRetryPlayback = viewModel::retryPlayback,
          onTogglePlayPause = viewModel::togglePlayPause,
        )
      }
    }

    // Comprobar y descargar APK de FireTV automáticamente desde GitHub Releases (con filtrado estricto y auto-borrado)
    val fireUpdater = cu.mtw.raat.updater.AppUpdater(this, isFireTv = true)
    val currentVersion = packageManager.getPackageInfo(packageName, 0).versionName ?: BuildConfig.VERSION_NAME
    fireUpdater.checkForUpdate(currentVersion, "iamravite", "MiTV-APK")
  }

  override fun onWindowFocusChanged(hasFocus: Boolean) {
    super.onWindowFocusChanged(hasFocus)
    if (hasFocus) {
      hideSystemBars()
    }
  }

  private fun hideSystemBars() {
    val controller = WindowCompat.getInsetsController(window, window.decorView)
    controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    controller.hide(WindowInsetsCompat.Type.systemBars())
  }
}
