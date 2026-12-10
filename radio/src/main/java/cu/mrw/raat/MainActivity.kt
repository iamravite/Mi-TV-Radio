package cu.mrw.raat

import android.Manifest
import android.content.Intent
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
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cu.mrw.raat.notifications.PanelMessagingManager
import cu.mrw.raat.ui.components.AboutDialog
import cu.mrw.raat.ui.components.InAppMessagingOverlay
import cu.mrw.raat.ui.components.LivePulseBadge
import cu.mrw.raat.ui.components.RemoteUpdateDialog
import cu.mrw.raat.ui.screens.RadioHomeScreen
import cu.mrw.raat.ui.screens.RadioPlayerOverlay
import cu.mrw.raat.ui.theme.CrimsonDeep
import cu.mrw.raat.ui.theme.CrimsonPrimary
import cu.mrw.raat.ui.theme.CrimsonSurfaceHigh
import cu.mrw.raat.ui.theme.GoldAccent
import cu.mrw.raat.ui.theme.MiRadioTheme
import cu.mrw.raat.ui.theme.ObsidianBg
import cu.mrw.raat.ui.theme.ObsidianBgDeep
import cu.mrw.raat.ui.theme.RoseTextSecondary
import cu.mrw.raat.ui.viewmodel.MiRadioViewModel
import kotlinx.coroutines.delay

import cu.mrw.raat.player.MiRadioPlaybackService
import cu.mrw.raat.player.RadioPlaybackBridge

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    RadioPlaybackBridge.registerActivity(this)
    enableEdgeToEdge(
      statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
      navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
    )

    PanelMessagingManager.handleLaunchIntent(this, intent)

    setContent {
      MiRadioTheme {
        RequestNotificationsPermissionOnAndroid13Plus()
        val viewModel: MiRadioViewModel = viewModel()
        LaunchedEffect(intent) {
          if (intent?.getBooleanExtra(MiRadioPlaybackService.EXTRA_OPEN_PLAYER, false) == true) {
            viewModel.expandPlayer()
          }
        }
        MiRadioApp(viewModel = viewModel)
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    PanelMessagingManager.handleLaunchIntent(this, intent)
    if (intent.getBooleanExtra(MiRadioPlaybackService.EXTRA_OPEN_PLAYER, false)) {
      PanelMessagingManager.triggerDeepLink("player", "")
    }
  }

  override fun onStart() {
    super.onStart()
    PanelMessagingManager.onForegroundChanged(this, inForeground = true)
  }

  override fun onStop() {
    super.onStop()
    if (!isChangingConfigurations) {
      PanelMessagingManager.onForegroundChanged(this, inForeground = false)
    }
  }

  override fun onDestroy() {
    RadioPlaybackBridge.unregisterActivity(this)
    super.onDestroy()
  }
}

@Composable
private fun RequestNotificationsPermissionOnAndroid13Plus() {
  if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
  val context = LocalContext.current
  val launcher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.RequestPermission(),
  ) { _ -> }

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
fun MiRadioApp(viewModel: MiRadioViewModel = viewModel()) {
  val context = LocalContext.current
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val playerState by viewModel.playerState.collectAsStateWithLifecycle()
  val activeInApp by PanelMessagingManager.activeInAppMessage.collectAsStateWithLifecycle()
  val pendingUpdate by PanelMessagingManager.pendingUpdateConfig.collectAsStateWithLifecycle()
  val pendingDeepLink by PanelMessagingManager.pendingDeepLink.collectAsStateWithLifecycle()
  var showSplash by remember { mutableStateOf(true) }

  LaunchedEffect(Unit) {
    delay(650L)
    showSplash = false
  }

  LaunchedEffect(pendingDeepLink) {
    pendingDeepLink?.let { command ->
      if (command.pantallaDestino == "player" && command.parametroId.isBlank()) {
        viewModel.expandPlayer()
      } else {
        viewModel.handleDeepLink(command)
      }
      PanelMessagingManager.consumeDeepLink()
    }
  }

  Box(modifier = Modifier.fillMaxSize()) {
    RadioHomeScreen(
      uiState = uiState,
      playerState = playerState,
      imageLoader = viewModel.imageLoader,
      onSearchChange = viewModel::onSearchQueryChange,
      onSelectTab = viewModel::onSelectTab,
      onSelectCountry = viewModel::onSelectCountry,
      onSelectCategory = viewModel::onSelectCategory,
      onClearFilters = viewModel::clearCountryCategoryFilters,
      onStationClick = viewModel::openStation,
      onToggleFavorite = viewModel::toggleFavorite,
      onLoadMore = viewModel::loadNextPage,
      onRetryCatalog = viewModel::loadInitialStations,
      onExpandPlayer = viewModel::expandPlayer,
      onTogglePlayPause = viewModel.playerManager::togglePlayPause,
      onPreviousStation = viewModel::playPreviousStation,
      onNextStation = viewModel::playNextStation,
      onClosePlayer = viewModel::closePlayer,
      onAboutClick = viewModel::openAbout,
    )

    AnimatedVisibility(
      visible = uiState.activeStation != null && uiState.isPlayerExpanded,
      enter = fadeIn(),
      exit = fadeOut(),
    ) {
      uiState.activeStation?.let { activeStation ->
        RadioPlayerOverlay(
          station = activeStation,
          playerState = playerState,
          isFavorite = uiState.favoriteIds.contains(activeStation.id),
          imageLoader = viewModel.imageLoader,
          onMinimize = viewModel::minimizePlayer,
          onToggleFavorite = { viewModel.toggleFavorite(activeStation.id) },
          onPreviousStation = viewModel::playPreviousStation,
          onNextStation = viewModel::playNextStation,
          onTogglePlayPause = viewModel.playerManager::togglePlayPause,
          onToggleMute = viewModel.playerManager::toggleMute,
          onVolumeChange = viewModel.playerManager::setVolume,
          onStartSleepTimer = viewModel.playerManager::startSleepTimer,
          onCancelSleepTimer = viewModel.playerManager::cancelSleepTimer,
          onRetry = viewModel.playerManager::retry,
          onClose = viewModel::closePlayer,
        )
      }
    }

    if (uiState.showAboutDialog) {
      AboutDialog(onDismiss = viewModel::closeAbout)
    }

    InAppMessagingOverlay(
      message = activeInApp,
      imageLoader = viewModel.imageLoader,
      onDismiss = { PanelMessagingManager.dismissInAppMessage(context) },
      onNavigateDeepLink = { screen, paramId ->
        PanelMessagingManager.triggerDeepLink(screen, paramId)
      },
    )

    RemoteUpdateDialog(
      config = pendingUpdate,
      onDismissOptional = PanelMessagingManager::dismissOptionalUpdateDialog,
    )

    AnimatedVisibility(
      visible = showSplash,
      enter = fadeIn(),
      exit = fadeOut(animationSpec = tween(durationMillis = 300)),
    ) {
      MiRadioVerticalSplash()
    }
  }
}

@Composable
private fun MiRadioVerticalSplash() {
  val transition = rememberInfiniteTransition(label = "radio_splash_glow")
  val glowPulse by transition.animateFloat(
    initialValue = 0.72f,
    targetValue = 1f,
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = 850),
      repeatMode = RepeatMode.Reverse,
    ),
    label = "radio_glow_pulse",
  )

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(
        Brush.verticalGradient(
          colors = listOf(ObsidianBgDeep, ObsidianBg, Color(0xFF19060A)),
        )
      )
      .drawBehind {
        drawCircle(
          brush = Brush.radialGradient(
            colors = listOf(CrimsonDeep.copy(alpha = 0.24f * glowPulse), Color.Transparent),
            center = Offset(size.width * 0.5f, size.height * 0.44f),
            radius = size.width * 0.68f,
          ),
          radius = size.width * 0.68f,
          center = Offset(size.width * 0.5f, size.height * 0.44f),
        )
      },
    contentAlignment = Alignment.Center,
  ) {
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(16.dp),
      modifier = Modifier.padding(horizontal = 32.dp),
    ) {
      Box(
        modifier = Modifier
          .size(116.dp)
          .clip(CircleShape)
          .background(CrimsonPrimary.copy(alpha = 0.14f))
          .border(2.dp, CrimsonPrimary.copy(alpha = 0.45f * glowPulse), CircleShape)
          .padding(10.dp),
        contentAlignment = Alignment.Center,
      ) {
        Image(
          painter = painterResource(id = R.mipmap.ic_launcher),
          contentDescription = stringResource(R.string.app_name),
          contentScale = ContentScale.Fit,
          modifier = Modifier
            .fillMaxSize()
            .clip(CircleShape),
        )
      }

      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Text(
          text = stringResource(R.string.app_name),
          style = MaterialTheme.typography.headlineMedium.copy(
            fontSize = 36.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 0.8.sp,
          ),
          color = Color.White,
        )
        Text(
          text = stringResource(R.string.splash_tagline),
          style = MaterialTheme.typography.bodyMedium,
          color = RoseTextSecondary,
        )
      }

      LivePulseBadge(label = stringResource(R.string.live_badge))

      Spacer(modifier = Modifier.height(6.dp))

      Box(
        modifier = Modifier
          .width(120.dp)
          .height(3.dp)
          .clip(RoundedCornerShape(999.dp))
          .background(CrimsonSurfaceHigh),
      ) {
        Box(
          modifier = Modifier
            .fillMaxWidth(0.55f * glowPulse)
            .height(3.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(
              Brush.horizontalGradient(
                colors = listOf(CrimsonDeep, CrimsonPrimary, GoldAccent),
              )
            ),
        )
      }
    }
  }
}
