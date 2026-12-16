package cu.mitvplus.raat

import android.Manifest
import android.app.Activity
import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.view.WindowManager
import kotlin.system.exitProcess
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.Coil
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import cu.mitvplus.raat.data.AppUpdateUiState
import cu.mitvplus.raat.data.DownloadStatus
import cu.mitvplus.raat.data.VodDownloadQueueManager
import cu.mitvplus.raat.data.model.EpisodeItem
import cu.mitvplus.raat.data.model.HomeTab
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.portal.DnsXResolver
import cu.mitvplus.raat.data.portal.MagisPortalClient
import cu.mitvplus.raat.ui.AppScreen
import cu.mitvplus.raat.ui.PlayerTarget
import cu.mitvplus.raat.ui.SettingsPanel
import cu.mitvplus.raat.ui.XuperViewModel
import cu.mitvplus.raat.ui.components.XuperTvPillButton
import cu.mitvplus.raat.ui.components.requestFocusReliable
import cu.mitvplus.raat.ui.components.tvHandleBackPress
import kotlinx.coroutines.delay
import cu.mitvplus.raat.ui.screens.DownloadManagerScreen
import cu.mitvplus.raat.ui.screens.HomeTvFocusBridge
import cu.mitvplus.raat.ui.screens.LiveTvHomeContent
import cu.mitvplus.raat.ui.screens.Media3PlayerHost
import cu.mitvplus.raat.ui.screens.SearchScreen
import cu.mitvplus.raat.ui.screens.SectionExplorerScreen
import cu.mitvplus.raat.ui.screens.SettingsScreen
import cu.mitvplus.raat.ui.screens.VodCategoryHomeContent
import cu.mitvplus.raat.ui.screens.VodDetailScreen
import cu.mitvplus.raat.ui.screens.WelcomeScreen
import cu.mitvplus.raat.ui.screens.XuperMobileBottomNavBar
import cu.mitvplus.raat.ui.screens.XuperMobileTopBar
import cu.mitvplus.raat.ui.screens.XuperSideNavigationRail
import cu.mitvplus.raat.ui.screens.YouTubeDownloadFormatDialog
import cu.mitvplus.raat.ui.screens.YouTubeHomeContent
import androidx.compose.ui.graphics.Color
import cu.mitvplus.raat.ui.components.SeasonalAtmosphereLayer
import cu.mitvplus.raat.ui.theme.CinemaBackground
import cu.mitvplus.raat.ui.theme.CinemaBorder
import cu.mitvplus.raat.ui.theme.CinemaSurface
import cu.mitvplus.raat.ui.theme.LiveEmerald
import cu.mitvplus.raat.ui.theme.LocalSeasonalPalette
import cu.mitvplus.raat.ui.theme.PureBlack
import cu.mitvplus.raat.ui.theme.SeasonalThemeResolver
import cu.mitvplus.raat.ui.theme.TextPrimary
import cu.mitvplus.raat.ui.theme.TextSecondary
import cu.mitvplus.raat.ui.theme.XuperCrimson
import cu.mitvplus.raat.ui.theme.XuperGold
import cu.mitvplus.raat.ui.theme.XuperTVTheme

class MainActivity : ComponentActivity() {

    private var openDownloadsSignal by mutableIntStateOf(0)
    private var windowFocusSignal by mutableIntStateOf(0)
    private var attachedViewModel: XuperViewModel? = null
    private var screenOffReceiver: BroadcastReceiver? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    @Volatile
    private var lastDefaultNetworkHandle: Long = -1L
    @Volatile
    private var hadDefaultNetworkLoss: Boolean = false

    fun exitTvAppCompletely() {
        attachedViewModel?.prepareForFullExit()
        runCatching { finishAndRemoveTask() }
            .onFailure { runCatching { finish() } }
        val isRobolectric = Build.FINGERPRINT.equals("robolectric", ignoreCase = true) ||
            Build.HARDWARE.equals("robolectric", ignoreCase = true)
        if (!BuildConfig.IS_MOBILE && !isRobolectric) {
            Handler(Looper.getMainLooper()).postDelayed({
                runCatching { Process.killProcess(Process.myPid()) }
                runCatching { exitProcess(0) }
            }, 120L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = if (BuildConfig.IS_MOBILE) {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        }
        if (intent?.getBooleanExtra(VodDownloadQueueManager.EXTRA_OPEN_DOWNLOADS, false) == true) {
            openDownloadsSignal++
        }
        if (!BuildConfig.IS_MOBILE && screenOffReceiver == null) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                        exitTvAppCompletely()
                    }
                }
            }
            screenOffReceiver = receiver
            runCatching {
                ContextCompat.registerReceiver(
                    this,
                    receiver,
                    IntentFilter(Intent.ACTION_SCREEN_OFF),
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
            }
        }
        enableEdgeToEdge()
        val isMobile = BuildConfig.IS_MOBILE
        val isLowRamDevice = runCatching {
            (applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)
                ?.isLowRamDevice == true
        }.getOrDefault(false)
        val usableCacheBytes = runCatching { applicationContext.cacheDir.usableSpace }.getOrDefault(Long.MAX_VALUE)
        val maxDiskCacheBytes = when {
            isMobile -> if (usableCacheBytes < 600L * 1024L * 1024L) 36L * 1024L * 1024L else 110L * 1024L * 1024L
            usableCacheBytes < 350L * 1024L * 1024L -> 12L * 1024L * 1024L
            usableCacheBytes < 700L * 1024L * 1024L -> 24L * 1024L * 1024L
            else -> 48L * 1024L * 1024L
        }
        val maxMemPercent = when {
            isMobile -> 0.20
            isLowRamDevice -> 0.06
            else -> 0.12
        }
        Coil.setImageLoader(
            ImageLoader.Builder(applicationContext)
                .okHttpClient(DnsXResolver.imageOkHttpClient())
                .bitmapConfig(Bitmap.Config.RGB_565)
                .allowRgb565(true)
                .bitmapFactoryMaxParallelism(if (isMobile) 6 else if (isLowRamDevice) 2 else 4)
                .crossfade(false)
                .respectCacheHeaders(false)
                .memoryCache {
                    MemoryCache.Builder(applicationContext)
                        .maxSizePercent(maxMemPercent)
                        .build()
                }
                .diskCache {
                    DiskCache.Builder()
                        .directory(applicationContext.cacheDir.resolve("image_cache"))
                        .maxSizeBytes(maxDiskCacheBytes)
                        .build()
                }
                .build()
        )
        runCatching {
            val cm = getSystemService(ConnectivityManager::class.java)
            if (cm != null && networkCallback == null) {
                val cb = object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        val handle = network.networkHandle
                        if (lastDefaultNetworkHandle != -1L &&
                            (lastDefaultNetworkHandle != handle || hadDefaultNetworkLoss)
                        ) {
                            hadDefaultNetworkLoss = false
                            DnsXResolver.onNetworkChanged(MagisPortalClient.INITIAL_HOSTS)
                        }
                        lastDefaultNetworkHandle = handle
                    }

                    override fun onLost(network: Network) {
                        if (network.networkHandle == lastDefaultNetworkHandle) {
                            hadDefaultNetworkLoss = true
                        }
                    }

                    override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                        val handle = network.networkHandle
                        if (lastDefaultNetworkHandle != -1L &&
                            lastDefaultNetworkHandle != handle &&
                            networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        ) {
                            lastDefaultNetworkHandle = handle
                            hadDefaultNetworkLoss = false
                            DnsXResolver.onNetworkChanged(MagisPortalClient.INITIAL_HOSTS)
                        } else if (lastDefaultNetworkHandle == -1L) {
                            lastDefaultNetworkHandle = handle
                        }
                    }
                }
                networkCallback = cb
                cm.registerDefaultNetworkCallback(cb)
            }
        }
        setContent {
            XuperTVTheme {
                val vm: XuperViewModel = viewModel()
                attachedViewModel = vm
                XuperTVApp(
                    openDownloadsSignal = openDownloadsSignal,
                    windowFocusSignal = windowFocusSignal,
                    viewModel = vm,
                    onExitTvAppCompletely = { exitTvAppCompletely() }
                )
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (!BuildConfig.IS_MOBILE && !isChangingConfigurations) {
            val isInteractive = runCatching {
                getSystemService(PowerManager::class.java)?.isInteractive ?: true
            }.getOrDefault(true)
            if (!isInteractive) {
                exitTvAppCompletely()
            }
        }
    }

    override fun onDestroy() {
        networkCallback?.let { cb ->
            runCatching { getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb) }
        }
        networkCallback = null
        screenOffReceiver?.let { receiver ->
            runCatching { unregisterReceiver(receiver) }
        }
        screenOffReceiver = null
        attachedViewModel = null
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            windowFocusSignal++
        }
    }

    @Suppress("DEPRECATION")
    @kotlin.OptIn(coil.annotation.ExperimentalCoilApi::class)
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE ||
            level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
        ) {
            runCatching { Coil.imageLoader(applicationContext).memoryCache?.clear() }
            DnsXResolver.evictIdleConnections()
            if (!BuildConfig.IS_MOBILE) {
                val usableBytes = runCatching { applicationContext.cacheDir.usableSpace }.getOrDefault(Long.MAX_VALUE)
                if (usableBytes < 320L * 1024L * 1024L ||
                    level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE
                ) {
                    runCatching { Coil.imageLoader(applicationContext).diskCache?.clear() }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(VodDownloadQueueManager.EXTRA_OPEN_DOWNLOADS, false)) {
            openDownloadsSignal++
        }
    }
}

@Composable
fun XuperTVApp(
    openDownloadsSignal: Int = 0,
    windowFocusSignal: Int = 0,
    viewModel: XuperViewModel = viewModel(),
    onExitTvAppCompletely: (() -> Unit)? = null
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val downloadTasks by viewModel.downloadTasks.collectAsStateWithLifecycle()
    val activeDownloadCount = remember(downloadTasks, uiState.vodDownloadState.resolvingKeys) {
        downloadTasks.count { it.isActive } + uiState.vodDownloadState.resolvingKeys.size
    }
    val activeDownloadKeys = remember(downloadTasks, uiState.vodDownloadState.resolvingKeys) {
        buildSet {
            addAll(uiState.vodDownloadState.resolvingKeys)
            downloadTasks.filter { it.isActive }.forEach { task ->
                add(viewModel.downloadTargetKey(task.mediaId, task.episodeId))
            }
        }
    }
    val activeDownloadProgress = remember(downloadTasks) {
        buildMap {
            downloadTasks.filter { it.status == DownloadStatus.DOWNLOADING }.forEach { task ->
                if (task.progressFraction > 0f) {
                    put(viewModel.downloadTargetKey(task.mediaId, task.episodeId), task.progressFraction)
                }
            }
        }
    }
    val completedDownloadKeys = remember(downloadTasks) {
        downloadTasks
            .filter { it.status == DownloadStatus.COMPLETED }
            .map { viewModel.downloadTargetKey(it.mediaId, it.episodeId) }
            .toSet()
    }
    val isCompactScale = false
    val isMobile = BuildConfig.IS_MOBILE
    val context = LocalContext.current
    val activity = context as? Activity

    var askedNotificationPermission by remember { mutableStateOf(false) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    fun triggerDirectDownload(media: MediaItem, episode: EpisodeItem?) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !askedNotificationPermission &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            askedNotificationPermission = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        viewModel.startDirectVodDownload(media, episode)
    }

    LaunchedEffect(openDownloadsSignal, isMobile) {
        if (openDownloadsSignal > 0 && isMobile) {
            viewModel.finishWelcome()
            viewModel.openDownloadsScreen()
        }
    }

    var resumeSignal by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                resumeSignal++
                viewModel.onAppResumed()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val homeVodListStates = remember { mutableMapOf<HomeTab, LazyListState>() }
    val homeVodRowStates = remember { mutableMapOf<String, LazyListState>() }
    val liveGridState = rememberLazyGridState()
    val searchGridState = rememberLazyGridState()
    val explorerGridStates = remember { mutableMapOf<String, LazyGridState>() }
    val detailListStates = remember { mutableMapOf<String, LazyListState>() }

    val isFullscreenPlayer = uiState.activePlayback != null
    var isPlayerLandscape by remember { mutableStateOf(false) }
    var wasFullscreenPlayback by remember { mutableStateOf(false) }

    LaunchedEffect(isFullscreenPlayer, isMobile) {
        if (isMobile) {
            if (!isFullscreenPlayer) {
                isPlayerLandscape = false
                wasFullscreenPlayback = false
            } else if (!wasFullscreenPlayback) {
                isPlayerLandscape = true
                wasFullscreenPlayback = true
            }
        }
    }

    LaunchedEffect(isFullscreenPlayer, isPlayerLandscape, isMobile) {
        if (isMobile) {
            activity?.requestedOrientation = if (isFullscreenPlayer && isPlayerLandscape) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
        }
    }

    LaunchedEffect(isFullscreenPlayer, isPlayerLandscape, isMobile, resumeSignal, windowFocusSignal) {
        if (isMobile) {
            applyMobileImmersiveMode(activity = activity, immersive = isFullscreenPlayer)
        }
    }

    DisposableEffect(isMobile, activity) {
        onDispose {
            if (isMobile) {
                applyMobileImmersiveMode(activity = activity, immersive = false)
            }
        }
    }

    var focusFeaturedTabSignal by remember { mutableIntStateOf(0) }
    val homeFocusBridge = remember { HomeTvFocusBridge() }
    var homeRootHasFocus by remember { mutableStateOf(false) }
    var handledHomeRestoreNonce by remember { mutableIntStateOf(uiState.focusRestoreNonce) }
    val pendingHomeRestoreNonce = if (uiState.focusRestoreNonce > handledHomeRestoreNonce) {
        uiState.focusRestoreNonce
    } else {
        0
    }

    var isHomeModalOpen by remember { mutableStateOf(false) }
    var pendingExitConfirmation by remember { mutableStateOf(false) }

    LaunchedEffect(pendingExitConfirmation) {
        if (pendingExitConfirmation) {
            delay(2_200L)
            pendingExitConfirmation = false
        }
    }

    LaunchedEffect(
        uiState.currentScreen,
        uiState.activeTab,
        isFullscreenPlayer,
        isHomeModalOpen,
        uiState.updateState.showPromptDialog
    ) {
        pendingExitConfirmation = false
        if (uiState.currentScreen != AppScreen.Home || uiState.activeTab != HomeTab.LIVE) {
            isHomeModalOpen = false
        }
    }

    val seasonalPalette = remember(resumeSignal) {
        val season = SeasonalThemeResolver.resolveActiveSeason(
            cu.mitvplus.raat.data.model.SeasonalThemeMode.AUTO
        )
        SeasonalThemeResolver.paletteFor(season)
    }

    CompositionLocalProvider(LocalSeasonalPalette provides seasonalPalette) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (isMobile && isFullscreenPlayer) PureBlack else CinemaBackground)
    ) {
        SeasonalAtmosphereLayer(
            palette = seasonalPalette,
            active = !isFullscreenPlayer && uiState.currentScreen !is AppScreen.Detail,
            isSplash = uiState.currentScreen == AppScreen.Welcome
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .focusProperties { canFocus = !isFullscreenPlayer }
        ) {
            when (val screen = uiState.currentScreen) {
                AppScreen.Welcome -> {
                    WelcomeScreen(
                        catalogState = uiState.catalogState,
                        onContinue = { viewModel.finishWelcome() }
                    )
                }

                AppScreen.Home -> {
                    fun handleHomeBackPress() {
                        if (!isMobile && !homeFocusBridge.isRailFocused) {
                            pendingExitConfirmation = false
                            if (!homeFocusBridge.requestTabFocus(uiState.activeTab)) {
                                handledHomeRestoreNonce = uiState.focusRestoreNonce
                                viewModel.selectTab(HomeTab.FEATURED)
                                focusFeaturedTabSignal++
                            }
                            return
                        }
                        if (uiState.activeTab != HomeTab.FEATURED) {
                            pendingExitConfirmation = false
                            handledHomeRestoreNonce = uiState.focusRestoreNonce
                            viewModel.selectTab(HomeTab.FEATURED)
                            focusFeaturedTabSignal++
                            return
                        }
                        if (!pendingExitConfirmation) {
                            pendingExitConfirmation = true
                        } else {
                            pendingExitConfirmation = false
                            if (!isMobile) {
                                val exitAction = onExitTvAppCompletely
                                if (exitAction != null) {
                                    exitAction()
                                } else {
                                    viewModel.prepareForFullExit()
                                    (activity as? MainActivity)?.exitTvAppCompletely()
                                        ?: activity?.finishAndRemoveTask()
                                }
                            } else {
                                activity?.finish()
                            }
                        }
                    }

                    BackHandler(
                        enabled = !isFullscreenPlayer &&
                            !uiState.updateState.showPromptDialog &&
                            !isHomeModalOpen
                    ) {
                        handleHomeBackPress()
                    }

                    if (!isMobile) {
                        LaunchedEffect(
                            isFullscreenPlayer,
                            isHomeModalOpen,
                            uiState.isLoadingLiveCategory,
                            uiState.updateState.showPromptDialog,
                            uiState.hasAppliedInitialHomeFocus,
                            uiState.activeTab,
                            homeRootHasFocus,
                            uiState.catalogState,
                            pendingHomeRestoreNonce
                        ) {
                            if (uiState.hasAppliedInitialHomeFocus &&
                                !isFullscreenPlayer &&
                                !isHomeModalOpen &&
                                !uiState.isLoadingLiveCategory &&
                                !uiState.updateState.showPromptDialog &&
                                !homeRootHasFocus &&
                                pendingHomeRestoreNonce == 0
                            ) {
                                withFrameNanos { }
                                delay(80L)
                                if (!homeRootHasFocus &&
                                    !isFullscreenPlayer &&
                                    !isHomeModalOpen &&
                                    !uiState.isLoadingLiveCategory &&
                                    !uiState.updateState.showPromptDialog
                                ) {
                                    val savedKey = viewModel.currentHomeFocusKey(uiState.activeTab)
                                    val restored = when {
                                        savedKey?.startsWith("rail_") == true ->
                                            homeFocusBridge.requestRailKeyFocusReliable(savedKey)
                                        !savedKey.isNullOrBlank() ->
                                            homeFocusBridge.requestContentFocus()
                                        else -> false
                                    }
                                    if (!restored && !homeRootHasFocus) {
                                        if (!homeFocusBridge.requestTabFocus(uiState.activeTab)) {
                                            homeFocusBridge.requestContentFocus()
                                        }
                                    }
                                }
                            }
                        }
                    }

                    @Composable
                    fun HomeTabBody(modifier: Modifier = Modifier) {
                        Box(modifier = modifier) {
                            if (uiState.activeTab == HomeTab.LIVE) {
                                val visibleChannels = uiState.visibleLiveChannels
                                val liveCats = uiState.liveCategoryNames
                                LiveTvHomeContent(
                                    channels = visibleChannels,
                                    selectedChannelId = uiState.selectedLiveChannelId,
                                    favoriteIds = preferences.favoriteChannelIds,
                                    favoriteSortOrder = preferences.favoriteSortOrder,
                                    categories = liveCats,
                                    activeCategory = uiState.liveCategoryFilter,
                                    favoritesOnly = uiState.liveFavoritesOnly,
                                    m3uSources = preferences.installedM3uSources,
                                    m3uStatusMessage = uiState.m3uStatusMessage,
                                    isM3uBusy = uiState.isM3uBusy,
                                    isLoadingCategory = uiState.isLoadingLiveCategory,
                                    isSyncingMoreChannels = uiState.isSyncingMoreLiveChannels,
                                    livePortalStatusMessage = uiState.livePortalStatusMessage,
                                    suppressImageLoads = isFullscreenPlayer,
                                    isCompactScale = isCompactScale,
                                    gridState = liveGridState,
                                    lastFocusedKey = viewModel.currentHomeFocusKey(HomeTab.LIVE),
                                    focusRestoreNonce = pendingHomeRestoreNonce,
                                    focusBridge = homeFocusBridge,
                                    onConsumeRestoreNonce = { nonce ->
                                        if (nonce > handledHomeRestoreNonce) {
                                            handledHomeRestoreNonce = nonce
                                        }
                                    },
                                    onRememberFocus = {
                                        if (pendingHomeRestoreNonce == 0 && !isFullscreenPlayer) {
                                            viewModel.rememberHomeFocus(HomeTab.LIVE, it)
                                        }
                                    },
                                    onFocusLiveChannel = { channel ->
                                        viewModel.prewarmFocusedLiveChannel(channel)
                                    },
                                    onModalOpenChanged = { isHomeModalOpen = it },
                                    onOpenLiveSearch = { viewModel.navigateTo(AppScreen.Search) },
                                    onPlayFullscreen = { viewModel.openLivePlayback(it) },
                                    onToggleFavorite = { viewModel.toggleChannelFavorite(it) },
                                    onSelectCategory = { viewModel.setLiveCategoryFilter(it) },
                                    onToggleFavoritesOnly = { viewModel.toggleLiveFavoritesOnly() },
                                    onCycleFavoriteSortOrder = { viewModel.cycleFavoriteSortOrder() },
                                    onRetryLivePortal = { viewModel.retryLivePortal() },
                                    onEnableLatamIptvBackup = { viewModel.enableLatamIptvBackup() },
                                    onToggleM3uSource = { viewModel.toggleM3uSource(it) },
                                    onAddCustomM3uSource = { name, url -> viewModel.addCustomM3uSource(name, url) },
                                    onRemoveM3uSource = { viewModel.removeM3uSource(it) }
                                )
                            } else if (uiState.activeTab == HomeTab.YOUTUBE) {
                                YouTubeHomeContent(
                                    videos = uiState.youtubeVideos,
                                    subscriptions = preferences.youtubeSubscriptions,
                                    selectedChannelKey = uiState.selectedYouTubeChannelKey,
                                    watchHistory = preferences.watchHistory,
                                    isLoading = uiState.isLoadingYouTube,
                                    errorMessage = uiState.youtubeError,
                                    youtubeDownloadFormats = uiState.youtubeDownloadFormats,
                                    isLoadingDownloadFormats = uiState.isLoadingYouTubeDownloadFormats,
                                    downloadFormatsError = uiState.youtubeDownloadFormatsError,
                                    isCompactScale = isCompactScale,
                                    focusBridge = homeFocusBridge,
                                    lastFocusedKey = viewModel.currentHomeFocusKey(HomeTab.YOUTUBE),
                                    focusRestoreNonce = pendingHomeRestoreNonce,
                                    onRememberFocus = { viewModel.rememberHomeFocus(HomeTab.YOUTUBE, it) },
                                    onConsumeRestoreNonce = { nonce ->
                                        if (nonce > handledHomeRestoreNonce) {
                                            handledHomeRestoreNonce = nonce
                                        }
                                    },
                                    onSelectChannelFilter = { viewModel.selectYouTubeChannelFilter(it) },
                                    onRefreshFeed = { viewModel.loadYouTubeFeedIfNeeded(forceRefresh = true) },
                                    onToggleSubscription = { chId, handle, name, avatar ->
                                        viewModel.toggleYouTubeSubscription(chId, handle, name, avatar)
                                    },
                                    onPlayVideo = { media -> viewModel.openVodPlayback(media) },
                                    onLoadDownloadFormats = { media -> viewModel.loadYouTubeDownloadFormats(media) },
                                    onStartDownload = { media, fmt -> viewModel.startYouTubeDownload(media, fmt) }
                                )
                            } else {
                                val tab = uiState.activeTab
                                val vodSnapshot = uiState.vodItems
                                val rails = remember(tab, vodSnapshot) { viewModel.railsForTab(tab) }
                                val tabListState = homeVodListStates.getOrPut(tab) { LazyListState() }
                                VodCategoryHomeContent(
                                    tab = tab,
                                    catalogState = uiState.catalogState,
                                    rails = rails,
                                    watchHistory = preferences.watchHistory,
                                    allVodItems = vodSnapshot,
                                    isCompactScale = isCompactScale,
                                    listState = tabListState,
                                    rowListStates = homeVodRowStates,
                                    lastFocusedKey = viewModel.currentHomeFocusKey(tab),
                                    focusRestoreNonce = pendingHomeRestoreNonce,
                                    shouldAutoFocusEntry = !uiState.hasAppliedInitialHomeFocus,
                                    focusBridge = homeFocusBridge,
                                    onConsumeRestoreNonce = { nonce ->
                                        if (nonce > handledHomeRestoreNonce) {
                                            handledHomeRestoreNonce = nonce
                                        }
                                    },
                                    onConsumeInitialAutoFocus = { viewModel.consumeInitialHomeFocus() },
                                    onRememberFocus = { viewModel.rememberHomeFocus(tab, it) },
                                    onRetryCatalog = { viewModel.retryCatalogLoad() },
                                    onOpenDetail = { item -> viewModel.navigateTo(AppScreen.Detail(item.id)) },
                                    onPlayImmediate = { item -> viewModel.openVodPlayback(item) },
                                    onExploreSection = { targetTab, rail ->
                                        viewModel.navigateTo(AppScreen.SectionExplorer(targetTab, rail))
                                    },
                                    onFocusVodItem = { item -> viewModel.prewarmFocusedVodItem(item) }
                                )
                            }
                        }
                    }

                    if (isMobile) {
                        Scaffold(
                            containerColor = if (seasonalPalette.isSeasonal) Color.Transparent else CinemaBackground,
                            contentWindowInsets = WindowInsets(0, 0, 0, 0),
                            topBar = {
                                XuperMobileTopBar(
                                    activeTab = uiState.activeTab,
                                    activeDownloadCount = activeDownloadCount,
                                    onSelectTab = { viewModel.selectTab(it) },
                                    onOpenSearch = { viewModel.navigateTo(AppScreen.Search) },
                                    onOpenMyList = { viewModel.navigateTo(AppScreen.Settings(SettingsPanel.MY_LIST)) },
                                    onOpenDownloads = { viewModel.openDownloadsScreen() },
                                    onOpenSettings = { viewModel.navigateTo(AppScreen.Settings(SettingsPanel.PLAYBACK)) }
                                )
                            },
                            bottomBar = {
                                XuperMobileBottomNavBar(
                                    activeTab = uiState.activeTab,
                                    onSelectTab = { viewModel.selectTab(it) },
                                    onOpenSearch = { viewModel.navigateTo(AppScreen.Search) },
                                    onOpenSettings = { viewModel.navigateTo(AppScreen.Settings(SettingsPanel.PLAYBACK)) }
                                )
                            }
                        ) { innerPadding ->
                            HomeTabBody(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(innerPadding)
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .onFocusChanged { homeRootHasFocus = it.hasFocus }
                                .tvHandleBackPress(
                                    enabled = !isFullscreenPlayer &&
                                        !uiState.updateState.showPromptDialog &&
                                        !isHomeModalOpen
                                ) {
                                    handleHomeBackPress()
                                }
                        ) {
                            XuperSideNavigationRail(
                                activeTab = uiState.activeTab,
                                onSelectTab = { viewModel.selectTab(it) },
                                onOpenSearch = { viewModel.navigateTo(AppScreen.Search) },
                                onOpenMyList = { viewModel.navigateTo(AppScreen.Settings(SettingsPanel.MY_LIST)) },
                                onOpenSettings = { viewModel.navigateTo(AppScreen.Settings(SettingsPanel.PLAYBACK)) },
                                isCompactScale = isCompactScale,
                                initialHomeTabFocusPending = !uiState.hasAppliedInitialHomeFocus,
                                focusFeaturedTabSignal = focusFeaturedTabSignal,
                                lastFocusedKey = viewModel.currentHomeFocusKey(uiState.activeTab),
                                focusRestoreNonce = pendingHomeRestoreNonce,
                                suppressPassiveFocusMemory = isFullscreenPlayer || pendingHomeRestoreNonce > 0,
                                focusBridge = homeFocusBridge,
                                onRememberFocus = { viewModel.rememberHomeFocus(uiState.activeTab, it) },
                                onConsumeRestoreNonce = { nonce ->
                                    if (nonce > handledHomeRestoreNonce) {
                                        handledHomeRestoreNonce = nonce
                                    }
                                },
                                onConsumeInitialHomeFocus = { viewModel.consumeInitialHomeFocus() }
                            )
                            HomeTabBody(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                            )
                        }
                    }
                }

                is AppScreen.Detail -> {
                    key(screen.mediaId) {
                        LaunchedEffect(screen.mediaId) {
                            viewModel.loadDetailIfNeeded(screen.mediaId)
                        }
                        val item = viewModel.findMediaById(screen.mediaId)
                        if (item == null) {
                            LaunchedEffect(screen.mediaId) {
                                viewModel.navigateBack()
                            }
                        } else {
                            val related = remember(item.id, uiState.vodItems) {
                                uiState.vodItems
                                    .filter { it.id != item.id && it.genres.any { g -> g in item.genres } }
                                    .ifEmpty { uiState.vodItems.filter { it.id != item.id } }
                                    .take(8)
                            }
                            val detailListState = detailListStates.getOrPut(screen.mediaId) { LazyListState() }
                            VodDetailScreen(
                                item = item,
                                relatedItems = related,
                                preferences = preferences,
                                isLoadingDetail = uiState.isLoadingDetail,
                                pausePreview = isFullscreenPlayer || uiState.updateState.showPromptDialog,
                                isCompactScale = isCompactScale,
                                listState = detailListState,
                                lastFocusedKey = viewModel.currentDetailFocusKey(screen.mediaId),
                                focusRestoreNonce = uiState.focusRestoreNonce,
                                activeDownloadKeys = activeDownloadKeys,
                                activeDownloadProgress = activeDownloadProgress,
                                completedDownloadKeys = completedDownloadKeys,
                                onRememberFocus = { viewModel.rememberDetailFocus(screen.mediaId, it) },
                                onBack = { viewModel.navigateBack() },
                                onPlay = { media, episode -> viewModel.openVodPlayback(media, episode) },
                                onOpenDownload = { media, episode -> triggerDirectDownload(media, episode) },
                                onCancelDownload = { media, episode -> viewModel.cancelDirectVodDownload(media, episode) },
                                onReloadDetail = { viewModel.loadDetailIfNeeded(screen.mediaId, force = true) },
                                onToggleMyList = { viewModel.toggleMyList(it) },
                                onUpdateAudioAndSubtitles = { audio, subEnabled, subLang, subSize, subColor, subBg ->
                                    viewModel.setPerTitleAudioAndSubtitles(
                                        mediaId = item.id,
                                        audioLanguage = audio,
                                        subtitleEnabled = subEnabled,
                                        subtitleLanguage = subLang,
                                        subtitleSize = subSize,
                                        subtitleColor = subColor,
                                        subtitleBackground = subBg
                                    )
                                },
                                onSelectRelated = { relatedItem ->
                                    viewModel.cacheVodItem(relatedItem)
                                    viewModel.navigateTo(AppScreen.Detail(relatedItem.id))
                                },
                                onPrewarmVod = { media, episode ->
                                    viewModel.prewarmVodDetail(media, episode)
                                },
                                onResolvePreview = { media, episode, prefHeight ->
                                    viewModel.resolvePlayback(
                                        target = PlayerTarget.Vod(media, episode, 0L),
                                        preferredHeight = prefHeight,
                                        trackIndex = null,
                                        force = false
                                    )
                                }
                            )
                        }
                    }
                }

                is AppScreen.SectionExplorer -> {
                    val explorerKey = "${screen.tab.name}_${screen.railTitle.orEmpty()}"
                    val explorerGridState = explorerGridStates.getOrPut(explorerKey) { LazyGridState() }
                    val pinnedRailItems = remember(screen.tab, screen.railTitle, uiState.vodItems) {
                        screen.railTitle?.let { rt ->
                            viewModel.railsForTab(screen.tab).firstOrNull { it.title == rt }?.items
                        }.orEmpty()
                    }
                    val tabItems = remember(screen.tab, uiState.vodItems) {
                        viewModel.filteredVodForTab(screen.tab)
                    }
                    SectionExplorerScreen(
                        tab = screen.tab,
                        initialRailTitle = screen.railTitle,
                        items = tabItems,
                        pinnedRailItems = pinnedRailItems,
                        isCompactScale = isCompactScale,
                        gridState = explorerGridState,
                        lastFocusedKey = viewModel.currentExplorerFocusKey(),
                        focusRestoreNonce = uiState.focusRestoreNonce,
                        onRememberFocus = { viewModel.rememberExplorerFocus(it) },
                        onFocusVodItem = { item -> viewModel.prewarmFocusedVodItem(item) },
                        onBack = { viewModel.navigateBack() },
                        onOpenDetail = { item ->
                            viewModel.cacheVodItem(item)
                            viewModel.navigateTo(AppScreen.Detail(item.id))
                        }
                    )
                }

                AppScreen.Search, AppScreen.LiveTvSearch -> {
                    val popularItems = uiState.popularVodItems.ifEmpty {
                        remember(uiState.vodItems) { viewModel.popularVodItems() }
                    }
                    var searchYouTubeDownloadTarget by remember { mutableStateOf<MediaItem?>(null) }
                    SearchScreen(
                        query = uiState.searchQuery,
                        submittedQuery = uiState.submittedSearchQuery,
                        searchSubmissionNonce = uiState.searchSubmissionNonce,
                        isNumericKeyboard = uiState.isNumericSearchKeyboard,
                        popularItems = popularItems,
                        allVodItems = uiState.vodItems,
                        remoteSearchResults = uiState.remoteSearchResults,
                        allChannels = uiState.searchableChannels,
                        favoriteIds = preferences.favoriteChannelIds,
                        isSearchingRemote = uiState.isSearchingRemote,
                        isCompactScale = isCompactScale,
                        gridState = searchGridState,
                        lastFocusedKey = viewModel.currentSearchFocusKey(),
                        focusRestoreNonce = uiState.focusRestoreNonce,
                        precomputedResults = uiState.precomputedSearchResults,
                        pendingAutoFocus = uiState.pendingSearchAutoFocus,
                        onConsumeAutoFocus = { viewModel.consumeSearchAutoFocus() },
                        onRememberFocus = { viewModel.rememberSearchFocus(it) },
                        onFocusVodItem = { item -> viewModel.prewarmFocusedVodItem(item) },
                        onFocusLiveChannel = { ch -> viewModel.prewarmFocusedLiveChannel(ch) },
                        onQueryChange = { viewModel.updateSearchQuery(it) },
                        onClearSearch = { viewModel.clearSearchQuery() },
                        onSearchSubmit = { viewModel.submitSearchQuery(it) },
                        onToggleKeyboardMode = { viewModel.toggleNumericSearchKeyboard() },
                        onOpenDetail = { item ->
                            viewModel.cacheVodItem(item)
                            viewModel.navigateTo(AppScreen.Detail(item.id))
                        },
                        onPlayChannel = { ch -> viewModel.openLivePlayback(ch) },
                        onBack = { viewModel.navigateBack() },
                        youtubeSubscriptions = preferences.youtubeSubscriptions,
                        onPlayYouTubeVideo = { ytMedia -> viewModel.openVodPlayback(ytMedia) },
                        onToggleYouTubeSubscription = { chId, handle, name, avatar ->
                            viewModel.toggleYouTubeSubscription(chId, handle, name, avatar)
                        },
                        onDownloadYouTubeVideo = if (isMobile) { ytMedia ->
                            searchYouTubeDownloadTarget = ytMedia
                            viewModel.loadYouTubeDownloadFormats(ytMedia)
                        } else null
                    )
                    val dlMedia = searchYouTubeDownloadTarget
                    if (isMobile && dlMedia != null) {
                        YouTubeDownloadFormatDialog(
                            media = dlMedia,
                            formats = uiState.youtubeDownloadFormats,
                            isLoading = uiState.isLoadingYouTubeDownloadFormats,
                            errorMessage = uiState.youtubeDownloadFormatsError,
                            onRetryLoad = { viewModel.loadYouTubeDownloadFormats(dlMedia) },
                            onSelectFormat = { fmt ->
                                viewModel.startYouTubeDownload(dlMedia, fmt)
                                searchYouTubeDownloadTarget = null
                            },
                            onDismiss = { searchYouTubeDownloadTarget = null }
                        )
                    }
                }

                is AppScreen.Settings -> {
                    SettingsScreen(
                        initialPanel = screen.initialPanel,
                        preferences = preferences,
                        allVodItems = uiState.vodItems,
                        diagnosticResults = uiState.diagnosticResults,
                        isRunningDiagnostics = uiState.isRunningDiagnostics,
                        m3uStatusMessage = uiState.m3uStatusMessage,
                        isM3uBusy = uiState.isM3uBusy,
                        updateState = uiState.updateState,
                        focusRestoreNonce = uiState.focusRestoreNonce,
                        onUpdatePlayback = { resHeight, aspect, subEnabled, subLang, audioLang, subSize, subColor, subBg ->
                            viewModel.updatePlaybackSettings(
                                preferredResolutionHeight = resHeight,
                                aspectRatio = aspect,
                                subtitleEnabled = subEnabled,
                                subtitleLanguage = subLang,
                                audioLanguage = audioLang,
                                subtitleSize = subSize,
                                subtitleColor = subColor,
                                subtitleBackground = subBg
                            )
                        },
                        onToggleM3uSource = { id -> viewModel.toggleM3uSource(id) },
                        onAddCustomM3uSource = { name, url -> viewModel.addCustomM3uSource(name, url) },
                        onRemoveM3uSource = { id -> viewModel.removeM3uSource(id) },
                        onRunDiagnostics = { viewModel.runNetworkDiagnostics() },
                        onCheckForUpdates = { viewModel.checkForUpdates(autoPrompt = false) },
                        onDownloadAndInstallUpdate = { viewModel.downloadAndInstallUpdate() },
                        onClearWatchHistory = { viewModel.clearWatchHistory() },
                        onRemoveSavedTitle = { mediaId -> viewModel.removeSavedTitle(mediaId) },
                        onResetChannelResolutions = { viewModel.clearPerChannelResolutions() },
                        onUpdateDnsSystemMode = { mode -> viewModel.updatePlaybackSettings(dnsSystemMode = mode) },
                        onM3uPanelOpened = { viewModel.ensureM3uSourcesLoaded() },
                        onOpenDetail = { item ->
                            viewModel.cacheVodItem(item)
                            viewModel.navigateTo(AppScreen.Detail(item.id))
                        },
                        onBack = { viewModel.navigateBack() }
                    )
                }

                AppScreen.Downloads -> {
                    DownloadManagerScreen(
                        tasks = downloadTasks,
                        onBack = { viewModel.navigateBack() },
                        onPauseTask = { viewModel.pauseDownloadTask(it) },
                        onResumeTask = { viewModel.resumeDownloadTask(it) },
                        onCancelTask = { viewModel.cancelDownloadTask(it) },
                        onRetryTask = { viewModel.retryDownloadTask(it) },
                        onRetryAllFailed = { viewModel.retryAllFailedDownloads() },
                        onRemoveTask = { viewModel.removeDownloadTask(it) },
                        onClearFinished = { viewModel.clearFinishedDownloads() },
                        onPlayCompleted = { viewModel.playDownloadedTask(it) }
                    )
                }

                is AppScreen.Player -> {}
            }
        }

        uiState.activePlayback?.let { target ->
            val hydratedVodItem = (target as? PlayerTarget.Vod)?.let { vod ->
                viewModel.findMediaById(vod.item.id)
            }
            val effectiveResHeight = when (target) {
                is PlayerTarget.Live -> viewModel.effectiveResolutionForChannel(target.channel.id)
                is PlayerTarget.Vod -> if (target.item.isYouTube) {
                    viewModel.effectiveResolutionForYouTubeVideo(target.item.id)
                } else {
                    preferences.preferredResolutionHeight
                }
            }
            val isYouTubeSub = (target as? PlayerTarget.Vod)?.item?.let { vodItem ->
                vodItem.isYouTube && viewModel.isYouTubeChannelSubscribed(
                    channelId = vodItem.youtubeChannelId,
                    handle = vodItem.youtubeChannelHandle,
                    name = vodItem.youtubeChannelName
                )
            } ?: false
            val playerLiveChannels = uiState.visibleLiveChannels
            Media3PlayerHost(
                externalTarget = target,
                isCompactScale = isCompactScale,
                hydratedVodItem = hydratedVodItem,
                allLiveChannels = playerLiveChannels,
                isLiveFavoritesMode = uiState.liveFavoritesOnly,
                favoriteSortOrder = preferences.favoriteSortOrder,
                preferences = preferences,
                effectiveResolutionHeight = effectiveResHeight,
                previousLiveChannel = uiState.previousLiveChannel,
                isMobileLandscape = isPlayerLandscape,
                onToggleMobileOrientation = { isPlayerLandscape = !isPlayerLandscape },
                onPlaybackBufferingChanged = { viewModel.reportPlayerBufferingChanged(it) },
                onTargetChanged = { viewModel.updateActivePlaybackTarget(it) },
                onClosePlayer = {
                    isPlayerLandscape = false
                    viewModel.closePlayer()
                },
                onSaveVodProgress = { mediaItem, ep, pos, dur ->
                    viewModel.saveWatchProgress(mediaItem, ep, pos, dur)
                },
                onRemoveVodProgress = { mediaId ->
                    viewModel.removeWatchProgress(mediaId)
                },
                onToggleLiveFavoritesMode = { viewModel.toggleLiveFavoritesOnly() },
                onCycleFavoriteSortOrder = { viewModel.cycleFavoriteSortOrder() },
                onUpdateAspectRatio = { ratio ->
                    viewModel.updatePlaybackSettings(aspectRatio = ratio)
                },
                onUpdatePreferredResolution = { height ->
                    viewModel.updatePlaybackSettings(preferredResolutionHeight = height)
                },
                onUpdateChannelResolution = { channelId, height ->
                    viewModel.setPerChannelResolution(channelId, height)
                },
                onUpdateChannelSubtitles = { channelId, subEnabled, trackId, subLang, subSize, subColor, subBg ->
                    viewModel.setPerChannelSubtitles(
                        channelId = channelId,
                        subtitleEnabled = subEnabled,
                        subtitleTrackId = trackId,
                        subtitleLanguage = subLang,
                        subtitleSize = subSize,
                        subtitleColor = subColor,
                        subtitleBackground = subBg
                    )
                },
                onUpdateAudioAndSubs = { audio, subEnabled, subLang, subSize, subColor, subBg ->
                    val vodTarget = target as? PlayerTarget.Vod
                    if (vodTarget != null) {
                        viewModel.setPerTitleAudioAndSubtitles(
                            mediaId = vodTarget.item.id,
                            audioLanguage = audio,
                            subtitleEnabled = subEnabled,
                            subtitleLanguage = subLang,
                            subtitleSize = subSize,
                            subtitleColor = subColor,
                            subtitleBackground = subBg
                        )
                    } else {
                        viewModel.updatePlaybackSettings(
                            audioLanguage = audio,
                            subtitleEnabled = subEnabled,
                            subtitleLanguage = subLang,
                            subtitleSize = subSize,
                            subtitleColor = subColor,
                            subtitleBackground = subBg
                        )
                    }
                },
                onUpdateVodAudioAndSubs = { mediaId, audio, subEnabled, subLang, subSize, subColor, subBg ->
                    viewModel.setPerTitleAudioAndSubtitles(
                        mediaId = mediaId,
                        audioLanguage = audio,
                        subtitleEnabled = subEnabled,
                        subtitleLanguage = subLang,
                        subtitleSize = subSize,
                        subtitleColor = subColor,
                        subtitleBackground = subBg
                    )
                },
                onResolvePlayback = { playTarget, prefHeight, trackIdx, force ->
                    viewModel.resolvePlayback(playTarget, prefHeight, trackIdx, force)
                },
                onRecoverBlockedPlayback = { playTarget, prefHeight, trackIdx ->
                    viewModel.resolvePlayback(
                        target = playTarget,
                        preferredHeight = prefHeight,
                        trackIndex = trackIdx,
                        force = true,
                        autoResetOnBlock = true
                    )
                },
                onResolveSeekableFallback = { vodTarget, excludedUrls ->
                    viewModel.resolveSeekableVodFallback(vodTarget, excludedUrls)
                },
                onToggleChannelFavorite = { chId -> viewModel.toggleChannelFavorite(chId) },
                onToggleMyList = { mediaId -> viewModel.toggleMyList(mediaId) },
                onPrewarmNextVodEpisode = { mediaItem, nextEp ->
                    viewModel.prewarmNextVodEpisode(mediaItem, nextEp)
                },
                onPrewarmAdjacentLiveChannels = { channelId ->
                    viewModel.prewarmAdjacentLiveChannels(channelId)
                },
                isYouTubeSubscribed = isYouTubeSub,
                onToggleYouTubeSubscribe = { chId, handle, name, avatar ->
                    viewModel.toggleYouTubeSubscription(chId, handle, name, avatar)
                },
                onUpdateYouTubeVideoResolution = { mediaId, height ->
                    viewModel.setYouTubeVideoResolution(mediaId, height)
                },
                youtubeDownloadFormats = uiState.youtubeDownloadFormats,
                isLoadingYouTubeDownloadFormats = uiState.isLoadingYouTubeDownloadFormats,
                youtubeDownloadFormatsError = uiState.youtubeDownloadFormatsError,
                onOpenYouTubeDownloadFormats = { media ->
                    viewModel.loadYouTubeDownloadFormats(media)
                },
                onStartYouTubeDownload = { media, fmt ->
                    viewModel.startYouTubeDownload(media, fmt)
                }
            )
        }

        val downloadFeedback = uiState.vodDownloadState.feedbackMessage
        if (isMobile && !downloadFeedback.isNullOrBlank()) {
            LaunchedEffect(downloadFeedback) {
                kotlinx.coroutines.delay(2_600L)
                viewModel.clearVodDownloadFeedback()
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 20.dp, vertical = 22.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(CinemaSurface)
                    .border(
                        width = 1.dp,
                        color = if (uiState.vodDownloadState.isErrorFeedback) XuperCrimson else XuperGold,
                        shape = RoundedCornerShape(24.dp)
                    )
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .testTag("vod_download_feedback_banner")
            ) {
                Text(
                    text = downloadFeedback,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (uiState.vodDownloadState.isErrorFeedback) XuperCrimson else TextPrimary
                )
            }
        }

        if (pendingExitConfirmation && !isFullscreenPlayer) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 20.dp, vertical = 22.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(CinemaSurface)
                    .border(
                        width = 1.dp,
                        color = XuperGold,
                        shape = RoundedCornerShape(24.dp)
                    )
                    .padding(horizontal = 18.dp, vertical = 10.dp)
                    .testTag("exit_confirm_banner")
            ) {
                Text(
                    text = stringResource(R.string.exit_press_back_again),
                    style = MaterialTheme.typography.labelLarge,
                    color = TextPrimary
                )
            }
        }

        if (uiState.updateState.showPromptDialog && uiState.updateState.availableRelease != null) {
            AppUpdateDialog(
                updateState = uiState.updateState,
                onDownloadAndInstall = { viewModel.downloadAndInstallUpdate() },
                onDismiss = { viewModel.dismissUpdateDialog() }
            )
        }
    }
    }
}

@Composable
private fun AppUpdateDialog(
    updateState: AppUpdateUiState,
    onDownloadAndInstall: () -> Unit,
    onDismiss: () -> Unit
) {
    updateState.availableRelease ?: return
    val isMobile = BuildConfig.IS_MOBILE
    val updateInstallFocus = remember { FocusRequester() }
    val updateDismissFocus = remember { FocusRequester() }
    LaunchedEffect(updateState.isDownloading) {
        if (!isMobile && !updateState.isDownloading) {
            updateInstallFocus.requestFocusReliable()
        }
    }

    Dialog(
        onDismissRequest = { if (!updateState.isDownloading) onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        BackHandler(enabled = !updateState.isDownloading) { onDismiss() }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(PureBlack.copy(alpha = 0.80f))
                .tvHandleBackPress(enabled = !isMobile && !updateState.isDownloading) { onDismiss() },
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 480.dp)
                    .fillMaxWidth(if (isMobile) 0.90f else 0.72f)
                    .clip(RoundedCornerShape(18.dp))
                    .background(CinemaSurface)
                    .border(1.5.dp, XuperGold, RoundedCornerShape(18.dp))
                    .padding(if (isMobile) 20.dp else 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "Nueva versión disponible",
                    style = MaterialTheme.typography.headlineSmall,
                    color = TextPrimary
                )
                Text(
                    text = "Hay una nueva versión disponible. Te sugerimos descargarla e instalarla.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )

                if (updateState.isDownloading) {
                    LinearProgressIndicator(
                        progress = { updateState.downloadProgress.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("update_download_progress"),
                        color = XuperGold
                    )
                } else {
                    Row(
                        modifier = Modifier.focusGroup(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        XuperTvPillButton(
                            text = "Instalar",
                            isSelected = true,
                            onClick = onDownloadAndInstall,
                            testTag = "update_install_now_btn",
                            modifier = Modifier
                                .focusRequester(updateInstallFocus)
                                .focusProperties {
                                    up = updateInstallFocus
                                    down = updateInstallFocus
                                    left = updateInstallFocus
                                    right = updateDismissFocus
                                }
                        )
                        XuperTvPillButton(
                            text = "Omitir",
                            onClick = onDismiss,
                            testTag = "update_dismiss_btn",
                            modifier = Modifier
                                .focusRequester(updateDismissFocus)
                                .focusProperties {
                                    up = updateDismissFocus
                                    down = updateDismissFocus
                                    left = updateInstallFocus
                                    right = updateDismissFocus
                                }
                        )
                    }
                }
            }
        }
    }
}

private fun applyMobileImmersiveMode(activity: Activity?, immersive: Boolean) {
    val window = activity?.window ?: return
    val controller = WindowCompat.getInsetsController(window, window.decorView)
    if (immersive) {
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val attrs = window.attributes
            if (attrs.layoutInDisplayCutoutMode !=
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            ) {
                attrs.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                window.attributes = attrs
            }
        }
    } else {
        controller.show(WindowInsetsCompat.Type.systemBars())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val attrs = window.attributes
            if (attrs.layoutInDisplayCutoutMode !=
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
            ) {
                attrs.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
                window.attributes = attrs
            }
        }
    }
}
