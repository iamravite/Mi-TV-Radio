package cu.mtw.raat

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cu.mtw.raat.notifications.NtfyPushManager
import cu.mtw.raat.ui.components.AboutDialog
import cu.mtw.raat.ui.screens.HomeScreen
import cu.mtw.raat.ui.screens.PlayerOverlay
import cu.mtw.raat.ui.theme.MiTvTheme
import cu.mtw.raat.ui.viewmodel.MiTvViewModel
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge(
      statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
      navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
    )

    setContent {
      MiTvTheme {
        RequestNotificationsPermissionOnAndroid13Plus()
        MiTvApp()
      }
    }

    // Comprobar actualización automáticamente en segundo plano
    val updater = cu.mtw.raat.updater.AppUpdater(this, isFireTv = false)
    val currentVersion = packageManager.getPackageInfo(packageName, 0).versionName ?: BuildConfig.VERSION_NAME
    updater.checkForUpdate(currentVersion, "iamravite", "MiTV-APK")
  }

  override fun onStart() {
    super.onStart()
    NtfyPushManager.startInAppStream(this)
  }

  override fun onStop() {
    super.onStop()
    if (!isChangingConfigurations) {
      NtfyPushManager.stopInAppStream()
      NtfyPushManager.scheduleBackgroundPolling(this)
    }
  }
}

@Composable
private fun RequestNotificationsPermissionOnAndroid13Plus() {
  if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
  val context = LocalContext.current
  val launcher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.RequestPermission(),
  ) { _ ->
    // NtfyPushService already runs while app is open; granted permission enables posting alerts.
  }

  LaunchedEffect(Unit) {
    val granted = ContextCompat.checkSelfPermission(
      context,
      Manifest.permission.POST_NOTIFICATIONS,
    ) == PackageManager.PERMISSION_GRANTED
    if (!granted) {
      launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
  }
}

@Composable
fun MiTvApp(viewModel: MiTvViewModel = viewModel()) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val playerState by viewModel.playerState.collectAsStateWithLifecycle()
  var showSplash by remember { mutableStateOf(true) }

  LaunchedEffect(Unit) {
    delay(450L)
    showSplash = false
  }

  Box(modifier = Modifier.fillMaxSize()) {
    HomeScreen(
      uiState = uiState,
      imageLoader = viewModel.imageLoader,
      onSearchChange = viewModel::onSearchQueryChange,
      onSelectTab = viewModel::onSelectTab,
      onChannelClick = viewModel::openChannel,
      onToggleFavorite = viewModel::toggleFavorite,
      onAboutClick = viewModel::openAbout,
    )

    AnimatedVisibility(
      visible = uiState.activeChannel != null,
      enter = fadeIn(),
      exit = fadeOut(),
    ) {
      uiState.activeChannel?.let { activeChannel ->
        PlayerOverlay(
          channel = activeChannel,
          player = viewModel.playerManager.player,
          playerState = playerState,
          isFullscreen = uiState.isFullscreen,
          onTogglePlayPause = viewModel.playerManager::togglePlayPause,
          onToggleMute = viewModel.playerManager::toggleMute,
          onVolumeChange = viewModel.playerManager::setVolume,
          onSelectQuality = viewModel::selectQuality,
          onToggleFullscreen = viewModel::toggleFullscreen,
          onRetry = viewModel.playerManager::retry,
          onSwitchChannel = viewModel::openChannel,
          onClose = viewModel::closePlayer,
        )
      }
    }

    if (uiState.showAboutDialog) {
      AboutDialog(onDismiss = viewModel::closeAbout)
    }

    AnimatedVisibility(
      visible = showSplash,
      enter = fadeIn(),
      exit = fadeOut(),
    ) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .background(Color(0xFF2B2B2B)),
        contentAlignment = Alignment.Center,
      ) {
        Image(
          painter = painterResource(id = R.drawable.splash_mitv),
          contentDescription = "Mi TV",
          contentScale = ContentScale.Crop,
          modifier = Modifier.fillMaxSize(),
        )
      }
    }
  }
}
