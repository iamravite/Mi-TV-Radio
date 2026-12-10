package cu.mtw.raat

import android.Manifest
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Rect as AndroidRect
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cu.mtw.raat.notifications.PanelMessagingManager
import cu.mtw.raat.player.MiTvPlaybackBridge
import cu.mtw.raat.player.MiTvPlaybackService
import cu.mtw.raat.ui.components.AboutDialog
import cu.mtw.raat.ui.components.InAppMessagingOverlay
import cu.mtw.raat.ui.components.LivePulseBadge
import cu.mtw.raat.ui.components.RemoteUpdateDialog
import cu.mtw.raat.ui.screens.ExpandedPlayerBackdropAndInfo
import cu.mtw.raat.ui.screens.ExpandedPlayerControlsOverlay
import cu.mtw.raat.ui.screens.HomeScreen
import cu.mtw.raat.ui.screens.MiTvVideoStage
import cu.mtw.raat.ui.theme.CrimsonDeep
import cu.mtw.raat.ui.theme.CrimsonPrimary
import cu.mtw.raat.ui.theme.CrimsonSurfaceHigh
import cu.mtw.raat.ui.theme.GoldAccent
import cu.mtw.raat.ui.theme.MiTvTheme
import cu.mtw.raat.ui.theme.ObsidianBg
import cu.mtw.raat.ui.theme.ObsidianBgDeep
import cu.mtw.raat.ui.theme.RoseTextSecondary
import cu.mtw.raat.ui.viewmodel.MiTvViewModel
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {

  private lateinit var mitvViewModel: MiTvViewModel
  private var latestSourceRect: AndroidRect? = null
  private var isPipReceiverRegistered = false

  private val pipActionReceiver = object : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
      if (!::mitvViewModel.isInitialized) return
      when (intent?.action) {
        ACTION_PIP_PLAY_PAUSE -> mitvViewModel.playerManager.togglePlayPause()
        ACTION_PIP_MUTE -> mitvViewModel.playerManager.toggleMute()
        ACTION_PIP_PREV -> mitvViewModel.playPreviousChannel()
        ACTION_PIP_NEXT -> mitvViewModel.playNextChannel()
      }
    }
  }

  private val isPipSupported: Boolean by lazy {
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
      packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    MiTvPlaybackBridge.registerActivity(this)
    enableEdgeToEdge(
      statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
      navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
    )

    mitvViewModel = ViewModelProvider(this)[MiTvViewModel::class.java]
    if (savedInstanceState == null &&
      intent?.getBooleanExtra(MiTvPlaybackService.EXTRA_OPEN_PLAYER, false) == true
    ) {
      mitvViewModel.expandPlayer()
    }

    PanelMessagingManager.handleLaunchIntent(this, intent)

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val filter = IntentFilter().apply {
        addAction(ACTION_PIP_PLAY_PAUSE)
        addAction(ACTION_PIP_MUTE)
        addAction(ACTION_PIP_PREV)
        addAction(ACTION_PIP_NEXT)
      }
      ContextCompat.registerReceiver(
        this,
        pipActionReceiver,
        filter,
        ContextCompat.RECEIVER_NOT_EXPORTED,
      )
      isPipReceiverRegistered = true
    }

    setContent {
      MiTvTheme {
        RequestNotificationsPermissionOnAndroid13Plus()
        MiTvApp(
          viewModel = mitvViewModel,
          isPipSupported = isPipSupported,
          onEnterPip = { enterPipIfPossible() },
          onUpdatePipParams = { rect, isPlaying, isMuted, isWebEmbed, shouldAutoPip ->
            latestSourceRect = rect
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && isPipSupported) {
              runCatching {
                setPictureInPictureParams(
                  buildPipParams(
                    sourceRect = rect,
                    isPlaying = isPlaying,
                    isMuted = isMuted,
                    isWebEmbed = isWebEmbed,
                    autoEnter = shouldAutoPip,
                  ),
                )
              }
            }
          },
        )
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    PanelMessagingManager.handleLaunchIntent(this, intent)
    if (intent.getBooleanExtra(MiTvPlaybackService.EXTRA_OPEN_PLAYER, false) &&
      ::mitvViewModel.isInitialized
    ) {
      mitvViewModel.expandPlayer()
    }
  }

  override fun onUserLeaveHint() {
    super.onUserLeaveHint()
    if (Build.VERSION.SDK_INT in Build.VERSION_CODES.O until Build.VERSION_CODES.S) {
      if (shouldAutoEnterPip()) {
        enterPipIfPossible()
      }
    }
  }

  override fun onPictureInPictureModeChanged(
    isInPictureInPictureMode: Boolean,
    newConfig: Configuration,
  ) {
    super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
    if (::mitvViewModel.isInitialized) {
      mitvViewModel.setInPipMode(isInPictureInPictureMode)
      val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
      val isScreenOn = powerManager?.isInteractive ?: true
      if (!isInPictureInPictureMode && isScreenOn && lifecycle.currentState == Lifecycle.State.CREATED) {
        mitvViewModel.pauseForPipDismiss()
      }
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
    MiTvPlaybackBridge.unregisterActivity(this)
    if (isPipReceiverRegistered) {
      runCatching { unregisterReceiver(pipActionReceiver) }
      isPipReceiverRegistered = false
    }
    super.onDestroy()
  }

  private fun shouldAutoEnterPip(): Boolean {
    if (!isPipSupported || !::mitvViewModel.isInitialized) return false
    val ui = mitvViewModel.uiState.value
    val pState = mitvViewModel.playerState.value
    return ui.activeChannel != null &&
      pState.errorMessage == null &&
      (pState.isPlaying || pState.isLoading || ui.activeChannel.isWebEmbed)
  }

  private fun enterPipIfPossible() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !isPipSupported) return
    val ui = mitvViewModel.uiState.value
    val pState = mitvViewModel.playerState.value
    if (ui.activeChannel == null) return
    runCatching {
      enterPictureInPictureMode(
        buildPipParams(
          sourceRect = latestSourceRect,
          isPlaying = pState.isPlaying,
          isMuted = pState.isMuted,
          isWebEmbed = ui.activeChannel.isWebEmbed,
          autoEnter = shouldAutoEnterPip(),
        ),
      )
    }
  }

  @RequiresApi(Build.VERSION_CODES.O)
  private fun buildPipParams(
    sourceRect: AndroidRect?,
    isPlaying: Boolean,
    isMuted: Boolean,
    isWebEmbed: Boolean,
    autoEnter: Boolean,
  ): PictureInPictureParams {
    val actions = if (isWebEmbed) {
      listOf(
        createRemoteAction(
          iconResId = android.R.drawable.ic_media_previous,
          title = getString(R.string.pip_prev),
          action = ACTION_PIP_PREV,
          requestCode = 11,
        ),
        createRemoteAction(
          iconResId = android.R.drawable.ic_media_next,
          title = getString(R.string.pip_next),
          action = ACTION_PIP_NEXT,
          requestCode = 12,
        ),
      )
    } else {
      listOf(
        createRemoteAction(
          iconResId = if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
          title = getString(R.string.pip_play_pause),
          action = ACTION_PIP_PLAY_PAUSE,
          requestCode = 13,
        ),
        createRemoteAction(
          iconResId = if (isMuted) android.R.drawable.ic_lock_silent_mode_off else android.R.drawable.ic_lock_silent_mode,
          title = getString(R.string.pip_mute),
          action = ACTION_PIP_MUTE,
          requestCode = 14,
        ),
      )
    }

    val builder = PictureInPictureParams.Builder()
      .setAspectRatio(Rational(16, 9))
      .setActions(actions)

    if (sourceRect != null && !sourceRect.isEmpty) {
      builder.setSourceRectHint(sourceRect)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      builder.setAutoEnterEnabled(autoEnter)
      builder.setSeamlessResizeEnabled(true)
    }
    return builder.build()
  }

  @RequiresApi(Build.VERSION_CODES.O)
  private fun createRemoteAction(
    iconResId: Int,
    title: String,
    action: String,
    requestCode: Int,
  ): RemoteAction {
    val intent = Intent(action).setPackage(packageName)
    val pendingIntent = PendingIntent.getBroadcast(
      this,
      requestCode,
      intent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    return RemoteAction(
      Icon.createWithResource(this, iconResId),
      title,
      title,
      pendingIntent,
    )
  }

  companion object {
    private const val ACTION_PIP_PLAY_PAUSE = "cu.mtw.raat.ACTION_PIP_PLAY_PAUSE"
    private const val ACTION_PIP_MUTE = "cu.mtw.raat.ACTION_PIP_MUTE"
    private const val ACTION_PIP_PREV = "cu.mtw.raat.ACTION_PIP_PREV"
    private const val ACTION_PIP_NEXT = "cu.mtw.raat.ACTION_PIP_NEXT"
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
fun MiTvApp(
  viewModel: MiTvViewModel = viewModel(),
  isPipSupported: Boolean = false,
  onEnterPip: () -> Unit = {},
  onUpdatePipParams: (
    sourceRect: AndroidRect?,
    isPlaying: Boolean,
    isMuted: Boolean,
    isWebEmbed: Boolean,
    shouldAutoPip: Boolean,
  ) -> Unit = { _, _, _, _, _ -> },
) {
  val context = LocalContext.current
  val density = LocalDensity.current
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val playerState by viewModel.playerState.collectAsStateWithLifecycle()
  val activeInApp by PanelMessagingManager.activeInAppMessage.collectAsStateWithLifecycle()
  val pendingUpdate by PanelMessagingManager.pendingUpdateConfig.collectAsStateWithLifecycle()
  val pendingDeepLink by PanelMessagingManager.pendingDeepLink.collectAsStateWithLifecycle()
  var showSplash by remember { mutableStateOf(true) }

  var rootSize by remember { mutableStateOf(IntSize.Zero) }
  var expandedVideoBounds by remember { mutableStateOf<Rect?>(null) }
  var miniVideoBounds by remember { mutableStateOf<Rect?>(null) }

  LaunchedEffect(Unit) {
    delay(650L)
    showSplash = false
  }

  LaunchedEffect(pendingDeepLink) {
    pendingDeepLink?.let { command ->
      viewModel.handleDeepLink(command)
      PanelMessagingManager.consumeDeepLink()
    }
  }

  val activeChannel = uiState.activeChannel
  val targetStageBounds = if (uiState.isPlayerExpanded) expandedVideoBounds else miniVideoBounds

  LaunchedEffect(
    activeChannel?.id,
    activeChannel?.isWebEmbed,
    uiState.isPlayerExpanded,
    uiState.isFullscreen,
    playerState.isPlaying,
    playerState.isMuted,
    playerState.isLoading,
    playerState.errorMessage,
    targetStageBounds,
  ) {
    val androidRect = targetStageBounds?.takeIf { it.width > 1f && it.height > 1f }?.let { rect ->
      AndroidRect(
        rect.left.roundToInt(),
        rect.top.roundToInt(),
        rect.right.roundToInt(),
        rect.bottom.roundToInt(),
      )
    }
    val shouldAutoPip = activeChannel != null &&
      playerState.errorMessage == null &&
      (playerState.isPlaying || playerState.isLoading || activeChannel.isWebEmbed)

    onUpdatePipParams(
      androidRect,
      playerState.isPlaying,
      playerState.isMuted,
      activeChannel?.isWebEmbed == true,
      shouldAutoPip,
    )
  }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .onGloballyPositioned { coords ->
        rootSize = coords.size
      },
  ) {
    if (!uiState.isInPipMode) {
      HomeScreen(
        uiState = uiState,
        playerState = playerState,
        imageLoader = viewModel.imageLoader,
        onSearchChange = viewModel::onSearchQueryChange,
        onSelectTab = viewModel::onSelectTab,
        onSelectCountry = viewModel::onSelectCountry,
        onSelectCategory = viewModel::onSelectCategory,
        onClearFilters = viewModel::clearCountryCategoryFilters,
        onChannelClick = viewModel::openChannel,
        onToggleFavorite = viewModel::toggleFavorite,
        onExpandPlayer = viewModel::expandPlayer,
        onTogglePlayPause = viewModel.playerManager::togglePlayPause,
        onClosePlayer = viewModel::closePlayer,
        onMiniVideoSlotPositioned = { rect -> miniVideoBounds = rect },
        onAboutClick = viewModel::openAbout,
      )
    }

    if (!uiState.isInPipMode && activeChannel != null && uiState.isPlayerExpanded) {
      ExpandedPlayerBackdropAndInfo(
        channel = activeChannel,
        playerState = playerState,
        isFullscreen = uiState.isFullscreen,
        isPipSupported = isPipSupported,
        isFavorite = uiState.favoriteIds.contains(activeChannel.id),
        onMinimize = viewModel::minimizePlayer,
        onClose = viewModel::closePlayer,
        onToggleFavorite = { viewModel.toggleFavorite(activeChannel.id) },
        onPreviousChannel = viewModel::playPreviousChannel,
        onTogglePlayPause = viewModel.playerManager::togglePlayPause,
        onNextChannel = viewModel::playNextChannel,
        onEnterPip = onEnterPip,
        onToggleFullscreen = viewModel::toggleFullscreen,
        onRetry = viewModel.playerManager::retry,
        onSelectQuality = viewModel::selectQuality,
        onSwitchChannel = viewModel::openChannel,
        onVideoSlotPositioned = { rect -> expandedVideoBounds = rect },
      )
    }

    // Single persistent video player stage (never unmounts between Mini / Expanded / Fullscreen / PiP)
    if (activeChannel != null) {
      MiTvVideoStage(
        channel = activeChannel,
        player = viewModel.playerManager.player,
        playerState = playerState,
        targetBounds = targetStageBounds,
        rootSize = rootSize,
        fillFullScreen = uiState.isInPipMode || uiState.isFullscreen,
        roundedCorners = !uiState.isInPipMode && !uiState.isFullscreen,
      )
    }

    if (!uiState.isInPipMode && activeChannel != null) {
      if (uiState.isPlayerExpanded) {
        ExpandedPlayerControlsOverlay(
          channel = activeChannel,
          playerState = playerState,
          targetBounds = expandedVideoBounds,
          isFullscreen = uiState.isFullscreen,
          isPipSupported = isPipSupported,
          onMinimize = viewModel::minimizePlayer,
          onEnterPip = onEnterPip,
          onPreviousChannel = viewModel::playPreviousChannel,
          onNextChannel = viewModel::playNextChannel,
          onTogglePlayPause = viewModel.playerManager::togglePlayPause,
          onSelectQuality = viewModel::selectQuality,
          onToggleFullscreen = viewModel::toggleFullscreen,
          onRetry = viewModel.playerManager::retry,
        )
      } else {
        // Transparent click overlay over mini video slot so tapping live preview re-expands player cleanly
        miniVideoBounds?.takeIf { it.width > 1f && it.height > 1f }?.let { bounds ->
          Box(
            modifier = with(density) {
              Modifier
                .offset { IntOffset(bounds.left.roundToInt(), bounds.top.roundToInt()) }
                .size(bounds.width.toDp(), bounds.height.toDp())
                .clip(RoundedCornerShape(10.dp))
                .clickable(
                  interactionSource = remember { MutableInteractionSource() },
                  indication = null,
                  onClick = viewModel::expandPlayer,
                )
                .testTag("tv_mini_video_tap_expand")
            },
          )
        }
      }
    }

    if (!uiState.isInPipMode) {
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
    }

    AnimatedVisibility(
      visible = showSplash,
      enter = fadeIn(),
      exit = fadeOut(animationSpec = tween(durationMillis = 300)),
    ) {
      MiTvVerticalSplash()
    }
  }
}

@Composable
private fun MiTvVerticalSplash() {
  val transition = rememberInfiniteTransition(label = "mobile_splash_glow")
  val glowPulse by transition.animateFloat(
    initialValue = 0.72f,
    targetValue = 1f,
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = 850),
      repeatMode = RepeatMode.Reverse,
    ),
    label = "mobile_glow_pulse",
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
          text = stringResource(R.string.priority_section_subtitle),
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
