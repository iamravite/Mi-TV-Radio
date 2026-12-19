package cu.mitvplus.raat.ui.screens

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DisplaySettings
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import cu.mitvplus.raat.BuildConfig
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import cu.mitvplus.raat.R
import cu.mitvplus.raat.data.AppUpdateUiState
import cu.mitvplus.raat.data.WatchHistoryHelper
import cu.mitvplus.raat.data.WeatherRepository
import cu.mitvplus.raat.data.WeatherUiState
import cu.mitvplus.raat.data.model.AspectRatioMode
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.NetworkCheckResult
import cu.mitvplus.raat.data.model.SubtitleBackground
import cu.mitvplus.raat.data.model.SubtitleColor
import cu.mitvplus.raat.data.model.SubtitleSize
import cu.mitvplus.raat.data.model.UserPreferencesState
import cu.mitvplus.raat.ui.PortalSessionInfoUiState
import cu.mitvplus.raat.ui.SettingsPanel
import cu.mitvplus.raat.ui.components.AppPosterCard
import cu.mitvplus.raat.ui.components.AppPillButton
import cu.mitvplus.raat.ui.components.requestFocusReliable
import cu.mitvplus.raat.ui.components.tvHandleBackPress
import cu.mitvplus.raat.ui.components.tvLeftEdgeBackTo
import cu.mitvplus.raat.ui.theme.CinemaBackground
import cu.mitvplus.raat.ui.theme.CinemaBorder
import cu.mitvplus.raat.ui.theme.CinemaSurface
import cu.mitvplus.raat.ui.theme.CinemaSurfaceElevated
import cu.mitvplus.raat.ui.theme.CinemaSurfaceHigh
import cu.mitvplus.raat.ui.theme.CinemaVoid
import cu.mitvplus.raat.ui.theme.FocusRingWhite
import cu.mitvplus.raat.ui.theme.LiveEmerald
import cu.mitvplus.raat.ui.theme.LocalSeasonalPalette
import cu.mitvplus.raat.ui.theme.PureBlack
import cu.mitvplus.raat.ui.theme.StatusAmber
import cu.mitvplus.raat.ui.theme.SubtitleCyan
import cu.mitvplus.raat.ui.theme.SubtitleLime
import cu.mitvplus.raat.ui.theme.SubtitleYellow
import cu.mitvplus.raat.ui.theme.TextMuted
import cu.mitvplus.raat.ui.theme.TextPrimary
import cu.mitvplus.raat.ui.theme.TextSecondary
import cu.mitvplus.raat.ui.theme.AppCrimson
import cu.mitvplus.raat.ui.theme.AppCrimsonBright
import cu.mitvplus.raat.ui.theme.AppCrimsonDark
import cu.mitvplus.raat.ui.theme.AppGold
import cu.mitvplus.raat.ui.theme.AppGoldDeep

@Composable
fun SettingsScreen(
    initialPanel: SettingsPanel,
    preferences: UserPreferencesState,
    allVodItems: List<MediaItem>,
    diagnosticResults: List<NetworkCheckResult>,
    isRunningDiagnostics: Boolean,
    portalSessionInfo: PortalSessionInfoUiState = PortalSessionInfoUiState(),
    m3uStatusMessage: String?,
    isM3uBusy: Boolean,
    updateState: AppUpdateUiState,
    weatherState: WeatherUiState = WeatherUiState(),
    focusRestoreNonce: Int = 0,
    onUpdatePlayback: (
        preferredResHeight: Int?,
        aspectRatio: AspectRatioMode?,
        subEnabled: Boolean?,
        subLang: String?,
        audioLang: String?,
        subSize: SubtitleSize?,
        subColor: SubtitleColor?,
        subBg: SubtitleBackground?
    ) -> Unit,
    onSetWeatherCoordinates: (String) -> Unit = {},
    onToggleM3uSource: (String) -> Unit,
    onAddCustomM3uSource: (String, String) -> Unit,
    onRemoveM3uSource: (String) -> Unit,
    onRunDiagnostics: () -> Unit,
    onSetDnsMode: (String) -> Unit = {},
    onSetUnstableNetworkMode: (Boolean) -> Unit = {},
    onRefreshSessionInfo: () -> Unit = {},
    onResetSession: () -> Unit = {},
    onCheckForUpdates: () -> Unit,
    onDownloadAndInstallUpdate: () -> Unit,
    onClearWatchHistory: () -> Unit,
    onRemoveSavedTitle: (String) -> Unit,
    onResetChannelResolutions: () -> Unit = {},
    onM3uPanelOpened: () -> Unit = {},
    onOpenDetail: (MediaItem) -> Unit,
    onBack: () -> Unit
) {
    var activePanel by remember(initialPanel) { mutableStateOf(initialPanel) }
    var showM3uKeyboard by remember { mutableStateOf(false) }
    var prevShowM3uKeyboard by remember { mutableStateOf(false) }
    var showCityIdKeyboard by remember { mutableStateOf(false) }
    var prevShowCityIdKeyboard by remember { mutableStateOf(false) }
    var customM3uDraft by remember { mutableStateOf("https://") }
    var coordsDraft by remember(preferences.weatherCoordinates) { mutableStateOf(preferences.weatherCoordinates) }
    var settingsRootHasFocus by remember { mutableStateOf(false) }
    var enterPanelNonce by remember { mutableIntStateOf(0) }
    val coroutineScope = rememberCoroutineScope()
    val sidebarFocusRequesters = remember { SettingsPanel.entries.associateWith { FocusRequester() } }
    val panelEntryRequesters = remember { SettingsPanel.entries.associateWith { FocusRequester() } }
    val playbackListState = rememberLazyListState()
    val subtitlesListState = rememberLazyListState()
    val myListGridState = rememberLazyGridState()
    val m3uListState = rememberLazyListState()
    val aboutScrollState = rememberScrollState()

    fun sidebarRequesterFor(panel: SettingsPanel): FocusRequester =
        sidebarFocusRequesters.getValue(panel)

    fun focusSidebar(panel: SettingsPanel = activePanel) {
        coroutineScope.launch {
            sidebarRequesterFor(panel).requestFocusReliable(maxAttempts = 4)
        }
    }

    val isMobile = BuildConfig.IS_MOBILE

    fun handleSettingsBack() {
        when {
            showM3uKeyboard -> showM3uKeyboard = false
            showCityIdKeyboard -> showCityIdKeyboard = false
            else -> onBack()
        }
    }

    BackHandler { handleSettingsBack() }

    LaunchedEffect(initialPanel, focusRestoreNonce) {
        if (!isMobile) {
            sidebarRequesterFor(activePanel).requestFocusReliable(maxAttempts = 6)
        }
    }

    LaunchedEffect(enterPanelNonce) {
        if (!isMobile && enterPanelNonce > 0) {
            when (activePanel) {
                SettingsPanel.PLAYBACK -> runCatching { playbackListState.scrollToItem(0) }
                SettingsPanel.SUBTITLES -> runCatching { subtitlesListState.scrollToItem(0) }
                SettingsPanel.MY_LIST -> runCatching { myListGridState.scrollToItem(0) }
                SettingsPanel.M3U_SOURCES -> runCatching { m3uListState.scrollToItem(0) }
                SettingsPanel.DIAGNOSTICS -> Unit
                SettingsPanel.ABOUT -> {
                    withFrameNanos { }
                    runCatching { aboutScrollState.scrollTo(aboutScrollState.maxValue) }
                }
            }
            val entered = panelEntryRequesters.getValue(activePanel).requestFocusReliable(maxAttempts = 6)
            if (!entered) {
                sidebarRequesterFor(activePanel).requestFocusReliable(maxAttempts = 3)
            }
        }
    }

    LaunchedEffect(showM3uKeyboard) {
        if (!isMobile && prevShowM3uKeyboard && !showM3uKeyboard) {
            panelEntryRequesters.getValue(SettingsPanel.M3U_SOURCES).requestFocusReliable(maxAttempts = 6)
        }
        prevShowM3uKeyboard = showM3uKeyboard
    }

    LaunchedEffect(showCityIdKeyboard) {
        if (!isMobile && prevShowCityIdKeyboard && !showCityIdKeyboard) {
            panelEntryRequesters.getValue(SettingsPanel.PLAYBACK).requestFocusReliable(maxAttempts = 6)
        }
        prevShowCityIdKeyboard = showCityIdKeyboard
    }

    // Watchdog: never allow Fire TV Settings selector to vanish into null focus
    LaunchedEffect(isMobile, showM3uKeyboard, showCityIdKeyboard, activePanel, settingsRootHasFocus) {
        if (!isMobile && !showM3uKeyboard && !showCityIdKeyboard && !settingsRootHasFocus) {
            withFrameNanos { }
            delay(75L)
            if (!settingsRootHasFocus && !showM3uKeyboard && !showCityIdKeyboard) {
                sidebarRequesterFor(activePanel).requestFocusReliable(maxAttempts = 4)
            }
        }
    }

    val sidePad = if (isMobile) 14.dp else 24.dp

    val savedCount = remember(preferences.myListIds, preferences.watchHistory) {
        (preferences.watchHistory.keys + preferences.myListIds).distinct().size
    }
    val enabledM3uCount = remember(preferences.installedM3uSources) {
        preferences.installedM3uSources.count { it.isEnabled }
    }

    val seasonalPalette = LocalSeasonalPalette.current
    val rootBgModifier = when {
        seasonalPalette.isSeasonal -> Modifier.background(Color.Transparent)
        isMobile -> Modifier.background(
            Brush.radialGradient(
                colors = listOf(
                    AppCrimsonDark.copy(alpha = 0.22f),
                    CinemaBackground,
                    CinemaVoid
                )
            )
        )
        else -> Modifier.background(CinemaBackground)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(rootBgModifier)
            .onFocusChanged { settingsRootHasFocus = it.hasFocus }
            .tvHandleBackPress(enabled = !isMobile) { handleSettingsBack() }
            .padding(horizontal = sidePad, vertical = if (isMobile) 12.dp else 18.dp)
    ) {
        if (isMobile) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AppPillButton(
                        text = stringResource(R.string.action_back),
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        onClick = onBack,
                        testTag = "settings_back_button",
                        fontSize = 12.sp,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    )
                    Text(
                        text = "Ajustes",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                }

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(SettingsPanel.entries, key = { it.name }) { panel ->
                        val shortLabel = when (panel) {
                            SettingsPanel.PLAYBACK -> "Reproducción"
                            SettingsPanel.SUBTITLES -> "Subtítulos"
                            SettingsPanel.MY_LIST -> "Mi Lista"
                            SettingsPanel.M3U_SOURCES -> "Listas M3U"
                            SettingsPanel.DIAGNOSTICS -> "Diagnóstico"
                            SettingsPanel.ABOUT -> "Acerca de"
                        }
                        AppPillButton(
                            text = shortLabel,
                            isSelected = activePanel == panel,
                            onClick = { activePanel = panel },
                            testTag = "settings_tab_${panel.name.lowercase()}",
                            fontSize = 12.5.sp,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    CinemaSurfaceElevated.copy(alpha = if (seasonalPalette.isSeasonal) 0.50f else 0.55f),
                                    CinemaSurface.copy(alpha = if (seasonalPalette.isSeasonal) 0.80f else 1f),
                                    CinemaVoid.copy(alpha = if (seasonalPalette.isSeasonal) 0.86f else 0.94f)
                                )
                            )
                        )
                        .border(
                            1.dp,
                            if (seasonalPalette.isSeasonal) seasonalPalette.borderHighlight.copy(alpha = 0.55f) else CinemaBorder.copy(alpha = 0.85f),
                            RoundedCornerShape(18.dp)
                        )
                        .padding(horizontal = 14.dp, vertical = 14.dp)
                ) {
                    when (activePanel) {
                        SettingsPanel.PLAYBACK -> PlaybackSettingsPanel(
                            preferences = preferences,
                            weatherState = weatherState,
                            coordsDraft = coordsDraft,
                            onCoordsDraftChange = { coordsDraft = it },
                            onOpenCoordsKeyboard = { showCityIdKeyboard = true },
                            onSaveWeatherCoordinates = onSetWeatherCoordinates,
                            onUpdatePlayback = onUpdatePlayback,
                            onResetChannelResolutions = onResetChannelResolutions
                        )

                        SettingsPanel.SUBTITLES -> SubtitlesAndAudioPanel(
                            preferences = preferences,
                            onUpdatePlayback = onUpdatePlayback
                        )

                        SettingsPanel.MY_LIST -> MyListAndHistoryPanel(
                            preferences = preferences,
                            allVodItems = allVodItems,
                            onOpenDetail = onOpenDetail,
                            onClearWatchHistory = onClearWatchHistory,
                            onRemoveSavedTitle = onRemoveSavedTitle
                        )

                        SettingsPanel.M3U_SOURCES -> M3uSettingsPanel(
                            preferences = preferences,
                            m3uStatusMessage = m3uStatusMessage,
                            isM3uBusy = isM3uBusy,
                            customUrlDraft = customM3uDraft,
                            onDraftChange = { customM3uDraft = it },
                            onOpenKeyboard = { showM3uKeyboard = true },
                            onAddCustom = { onAddCustomM3uSource("", customM3uDraft) },
                            onToggleSource = onToggleM3uSource,
                            onRemoveSource = onRemoveM3uSource,
                            onPanelOpened = onM3uPanelOpened
                        )

                        SettingsPanel.DIAGNOSTICS -> DiagnosticsPanel(
                            results = diagnosticResults,
                            isRunning = isRunningDiagnostics,
                            dnsMode = preferences.dnsMode,
                            unstableNetworkMode = preferences.unstableNetworkMode,
                            sessionInfo = portalSessionInfo,
                            onSetDnsMode = onSetDnsMode,
                            onSetUnstableNetworkMode = onSetUnstableNetworkMode,
                            onRefreshSessionInfo = onRefreshSessionInfo,
                            onResetSession = onResetSession,
                            onRunDiagnostics = onRunDiagnostics
                        )

                        SettingsPanel.ABOUT -> AboutAppPanel(
                            updateState = updateState,
                            onCheckForUpdates = onCheckForUpdates,
                            onDownloadAndInstallUpdate = onDownloadAndInstallUpdate
                        )
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                val settingsBackRequester = remember { FocusRequester() }
                val sidebarEntries = SettingsPanel.entries
                // Left Modern Fire TV Settings Sidebar
                Column(
                    modifier = Modifier
                        .weight(0.33f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (seasonalPalette.isSeasonal) CinemaSurface.copy(alpha = 0.84f) else CinemaSurface)
                        .border(1.dp, if (seasonalPalette.isSeasonal) seasonalPalette.borderHighlight.copy(alpha = 0.55f) else CinemaBorder.copy(alpha = 0.85f), RoundedCornerShape(20.dp))
                        .focusGroup()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AppPillButton(
                            text = stringResource(R.string.action_back),
                            icon = Icons.AutoMirrored.Filled.ArrowBack,
                            onClick = onBack,
                            testTag = "settings_back_button",
                            fontSize = 12.sp,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp),
                            modifier = Modifier
                                .focusRequester(settingsBackRequester)
                                .focusProperties {
                                    up = settingsBackRequester
                                    left = settingsBackRequester
                                    down = sidebarRequesterFor(sidebarEntries.first())
                                }
                                .onPreviewKeyEvent { keyEvent ->
                                    if (keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN &&
                                        keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                                    ) {
                                        enterPanelNonce++
                                        return@onPreviewKeyEvent true
                                    }
                                    false
                                }
                        )
                        Column {
                            Text(
                                text = "Ajustes",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                            Text(
                                text = "Centro de control",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(CinemaBorder)
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .focusGroup(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        sidebarEntries.forEachIndexed { idx, panel ->
                            val (icon, subtitle) = sidebarMetaFor(
                                panel = panel,
                                preferences = preferences,
                                savedCount = savedCount,
                                enabledM3uCount = enabledM3uCount,
                                updateState = updateState
                            )
                            val selfReq = sidebarRequesterFor(panel)
                            val prevReq = if (idx == 0) settingsBackRequester else sidebarRequesterFor(sidebarEntries[idx - 1])
                            val nextReq = if (idx == sidebarEntries.lastIndex) selfReq else sidebarRequesterFor(sidebarEntries[idx + 1])
                            SettingsSidebarItem(
                                title = panel.title,
                                subtitle = subtitle,
                                icon = icon,
                                isSelected = activePanel == panel,
                                onClick = {
                                    activePanel = panel
                                    if (!isMobile) focusSidebar(panel)
                                },
                                testTag = "settings_tab_${panel.name.lowercase()}",
                                modifier = Modifier
                                    .focusRequester(selfReq)
                                    .focusProperties {
                                        up = prevReq
                                        down = nextReq
                                        left = selfReq
                                    }
                                    .onPreviewKeyEvent { keyEvent ->
                                        if (keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN &&
                                            keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                                        ) {
                                            activePanel = panel
                                            enterPanelNonce++
                                            return@onPreviewKeyEvent true
                                        }
                                        false
                                    }
                            )
                        }
                    }
                }

                // Right Elevated Settings Detail Workspace
                Box(
                    modifier = Modifier
                        .weight(0.67f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (seasonalPalette.isSeasonal) CinemaSurface.copy(alpha = 0.84f) else CinemaSurface)
                        .border(1.dp, if (seasonalPalette.isSeasonal) seasonalPalette.borderHighlight.copy(alpha = 0.55f) else CinemaBorder.copy(alpha = 0.85f), RoundedCornerShape(20.dp))
                        .focusGroup()
                        .padding(horizontal = 24.dp, vertical = 20.dp)
                ) {
                    val activeEntryRequester = panelEntryRequesters.getValue(activePanel)
                    when (activePanel) {
                        SettingsPanel.PLAYBACK -> PlaybackSettingsPanel(
                            preferences = preferences,
                            weatherState = weatherState,
                            coordsDraft = coordsDraft,
                            listState = playbackListState,
                            entryRequester = activeEntryRequester,
                            onFocusSidebar = { focusSidebar(SettingsPanel.PLAYBACK) },
                            onCoordsDraftChange = { coordsDraft = it },
                            onOpenCoordsKeyboard = { showCityIdKeyboard = true },
                            onSaveWeatherCoordinates = onSetWeatherCoordinates,
                            onUpdatePlayback = onUpdatePlayback,
                            onResetChannelResolutions = onResetChannelResolutions
                        )

                        SettingsPanel.SUBTITLES -> SubtitlesAndAudioPanel(
                            preferences = preferences,
                            listState = subtitlesListState,
                            entryRequester = activeEntryRequester,
                            onFocusSidebar = { focusSidebar(SettingsPanel.SUBTITLES) },
                            onUpdatePlayback = onUpdatePlayback
                        )

                        SettingsPanel.MY_LIST -> MyListAndHistoryPanel(
                            preferences = preferences,
                            allVodItems = allVodItems,
                            gridState = myListGridState,
                            entryRequester = activeEntryRequester,
                            onFocusSidebar = { focusSidebar(SettingsPanel.MY_LIST) },
                            onOpenDetail = onOpenDetail,
                            onClearWatchHistory = onClearWatchHistory,
                            onRemoveSavedTitle = onRemoveSavedTitle
                        )

                        SettingsPanel.M3U_SOURCES -> M3uSettingsPanel(
                            preferences = preferences,
                            m3uStatusMessage = m3uStatusMessage,
                            isM3uBusy = isM3uBusy,
                            customUrlDraft = customM3uDraft,
                            listState = m3uListState,
                            entryRequester = activeEntryRequester,
                            onFocusSidebar = { focusSidebar(SettingsPanel.M3U_SOURCES) },
                            onDraftChange = { customM3uDraft = it },
                            onOpenKeyboard = { showM3uKeyboard = true },
                            onAddCustom = { onAddCustomM3uSource("", customM3uDraft) },
                            onToggleSource = onToggleM3uSource,
                            onRemoveSource = onRemoveM3uSource,
                            onPanelOpened = onM3uPanelOpened
                        )

                        SettingsPanel.DIAGNOSTICS -> DiagnosticsPanel(
                            results = diagnosticResults,
                            isRunning = isRunningDiagnostics,
                            dnsMode = preferences.dnsMode,
                            unstableNetworkMode = preferences.unstableNetworkMode,
                            sessionInfo = portalSessionInfo,
                            entryRequester = activeEntryRequester,
                            onFocusSidebar = { focusSidebar(SettingsPanel.DIAGNOSTICS) },
                            onSetDnsMode = onSetDnsMode,
                            onSetUnstableNetworkMode = onSetUnstableNetworkMode,
                            onRefreshSessionInfo = onRefreshSessionInfo,
                            onResetSession = onResetSession,
                            onRunDiagnostics = onRunDiagnostics
                        )

                        SettingsPanel.ABOUT -> AboutAppPanel(
                            updateState = updateState,
                            scrollState = aboutScrollState,
                            entryRequester = activeEntryRequester,
                            onFocusSidebar = { focusSidebar(SettingsPanel.ABOUT) },
                            onCheckForUpdates = onCheckForUpdates,
                            onDownloadAndInstallUpdate = onDownloadAndInstallUpdate
                        )
                    }
                }
            }
        }

        if (showM3uKeyboard) {
            TvOnScreenUrlKeyboardDialog(
                title = "Escribir URL de Lista IPTV (M3U / M3U8)",
                initialValue = customM3uDraft,
                onConfirm = { typed ->
                    customM3uDraft = typed
                    showM3uKeyboard = false
                },
                onCancel = { showM3uKeyboard = false }
            )
        }

        if (showCityIdKeyboard) {
            TvOnScreenCoordinatesKeyboardDialog(
                initialValue = coordsDraft,
                onConfirm = { typed ->
                    val clean = WeatherRepository.normalizeCoordinates(typed)
                    coordsDraft = clean
                    onSetWeatherCoordinates(clean)
                    showCityIdKeyboard = false
                },
                onCancel = { showCityIdKeyboard = false }
            )
        }
    }
}

private fun sidebarMetaFor(
    panel: SettingsPanel,
    preferences: UserPreferencesState,
    savedCount: Int,
    enabledM3uCount: Int,
    updateState: AppUpdateUiState
): Pair<ImageVector, String> {
    return when (panel) {
        SettingsPanel.PLAYBACK -> {
            val resLabel = when (preferences.preferredResolutionHeight) {
                0 -> "Auto"
                else -> "${preferences.preferredResolutionHeight}p"
            }
            Icons.Filled.DisplaySettings to "$resLabel · ${preferences.aspectRatioMode.label}"
        }
        SettingsPanel.SUBTITLES -> {
            val subState = if (preferences.subtitleEnabled) "Sub. Activos" else "Sub. Desactivados"
            Icons.Filled.Subtitles to "${preferences.audioLanguage} · $subState"
        }
        SettingsPanel.MY_LIST -> {
            val label = if (savedCount == 1) "1 título guardado" else "$savedCount títulos guardados"
            Icons.Filled.Bookmarks to label
        }
        SettingsPanel.M3U_SOURCES -> {
            val label = if (enabledM3uCount == 1) "1 lista activa" else "$enabledM3uCount listas activas"
            Icons.Filled.LiveTv to label
        }
        SettingsPanel.DIAGNOSTICS -> {
            Icons.Filled.NetworkCheck to "Sesión, semillas y red"
        }
        SettingsPanel.ABOUT -> {
            val suffix = if (updateState.availableRelease != null) {
                "Nueva ${updateState.availableRelease.tagName}"
            } else {
                "v${BuildConfig.VERSION_NAME} · Autor"
            }
            Icons.Filled.Info to suffix
        }
    }
}

@Composable
private fun SettingsSidebarItem(
    title: String,
    subtitle: String,
    icon: ImageVector,
    isSelected: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    val isTv = !BuildConfig.IS_MOBILE
    val borderColor = if (isTv) {
        when {
            isFocused -> FocusRingWhite
            isSelected -> AppCrimsonBright
            else -> CinemaBorder.copy(alpha = 0.55f)
        }
    } else {
        val animated by animateColorAsState(
            targetValue = when {
                isFocused -> FocusRingWhite
                isSelected -> AppCrimsonBright.copy(alpha = 0.85f)
                else -> CinemaBorder.copy(alpha = 0.55f)
            },
            animationSpec = tween(100),
            label = "sidebarItemBorder"
        )
        animated
    }
    val bgModifier = if (isTv) {
        val solidColor = when {
            isFocused -> AppCrimsonBright
            isSelected -> AppCrimsonDark.copy(alpha = 0.72f)
            else -> CinemaSurfaceElevated
        }
        Modifier.background(solidColor)
    } else {
        val bgBrush = when {
            isFocused -> Brush.horizontalGradient(
                listOf(AppCrimsonBright.copy(alpha = 0.92f), AppCrimsonDark.copy(alpha = 0.95f))
            )
            isSelected -> Brush.horizontalGradient(
                listOf(AppCrimson.copy(alpha = 0.28f), CinemaSurfaceHigh.copy(alpha = 0.90f))
            )
            else -> Brush.horizontalGradient(
                listOf(CinemaSurfaceElevated.copy(alpha = 0.58f), CinemaSurface.copy(alpha = 0.72f))
            )
        }
        Modifier.background(bgBrush)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .testTag(testTag)
            .zIndex(if (isFocused) 2f else 0f)
            .then(
                if (isTv) {
                    Modifier
                } else {
                    val scale = if (isFocused) 1.025f else 1f
                    Modifier.graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
                }
            )
            .clip(RoundedCornerShape(14.dp))
            .then(bgModifier)
            .border(
                width = if (isFocused) 2.dp else 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(14.dp)
            )
            .onFocusChanged { isFocused = it.isFocused }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp)
    ) {
        // Active accent rail bar
        Box(
            modifier = Modifier
                .width(3.5.dp)
                .height(30.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(
                    when {
                        isFocused -> FocusRingWhite
                        isSelected -> AppGold
                        else -> Color.Transparent
                    }
                )
        )

        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(
                    when {
                        isFocused -> PureBlack.copy(alpha = 0.28f)
                        isSelected -> AppCrimson.copy(alpha = 0.35f)
                        else -> CinemaVoid.copy(alpha = 0.65f)
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = when {
                    isFocused -> TextPrimary
                    isSelected -> AppGold
                    else -> TextSecondary
                },
                modifier = Modifier.size(19.dp)
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (isSelected || isFocused) FontWeight.Bold else FontWeight.SemiBold,
                color = if (isFocused || isSelected) TextPrimary else TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = when {
                    isFocused -> TextPrimary.copy(alpha = 0.88f)
                    isSelected -> AppGold
                    else -> TextMuted
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SettingsPanelHeader(
    title: String,
    subtitle: String,
    icon: ImageVector,
    trailing: (@Composable () -> Unit)? = null
) {
    val isMobile = BuildConfig.IS_MOBILE
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(if (isMobile) 38.dp else 42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(AppCrimson.copy(alpha = 0.32f), AppCrimsonDark.copy(alpha = 0.55f))
                            )
                        )
                        .border(1.dp, AppCrimsonBright.copy(alpha = 0.45f), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = AppGold,
                        modifier = Modifier.size(if (isMobile) 20.dp else 22.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = if (isMobile) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = if (isMobile) 2 else 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (!isMobile && trailing != null) {
                Spacer(modifier = Modifier.width(12.dp))
                trailing()
            }
        }
        if (isMobile && trailing != null) {
            Box(modifier = Modifier.fillMaxWidth()) {
                trailing()
            }
        }
        HorizontalDivider(color = CinemaBorder.copy(alpha = 0.65f))
    }
}

@Composable
private fun SettingsGroupCard(
    title: String,
    icon: ImageVector? = null,
    activeBadge: String? = null,
    accentGold: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CinemaSurfaceElevated.copy(alpha = 0.68f))
            .border(1.dp, CinemaBorder.copy(alpha = 0.8f), RoundedCornerShape(16.dp))
            .padding(if (BuildConfig.IS_MOBILE) 14.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (accentGold) AppGold else TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (accentGold) AppGold else TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (!activeBadge.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(CinemaVoid.copy(alpha = 0.78f))
                        .border(1.dp, CinemaBorder, RoundedCornerShape(8.dp))
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = activeBadge,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = AppGold,
                        maxLines = 1
                    )
                }
            }
        }
        content()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlaybackSettingsPanel(
    preferences: UserPreferencesState,
    weatherState: WeatherUiState = WeatherUiState(),
    coordsDraft: String = preferences.weatherCoordinates,
    listState: LazyListState = rememberLazyListState(),
    entryRequester: FocusRequester = remember { FocusRequester() },
    onFocusSidebar: () -> Unit = {},
    onCoordsDraftChange: (String) -> Unit = {},
    onOpenCoordsKeyboard: () -> Unit = {},
    onSaveWeatherCoordinates: (String) -> Unit = {},
    onUpdatePlayback: (
        Int?, AspectRatioMode?, Boolean?, String?, String?,
        SubtitleSize?, SubtitleColor?, SubtitleBackground?
    ) -> Unit,
    onResetChannelResolutions: () -> Unit
) {
    val isMobile = BuildConfig.IS_MOBILE
    val resolutionOptions = listOf(
        0 to "Automático",
        1080 to "1080p Full HD",
        720 to "720p HD",
        480 to "480p SD",
        360 to "360p Ahorro"
    )
    val currentResLabel = resolutionOptions.firstOrNull { it.first == preferences.preferredResolutionHeight }?.second
        ?: "${preferences.preferredResolutionHeight}p"

    LazyColumn(
        state = listState,
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(bottom = 12.dp)
    ) {
        item {
            SettingsPanelHeader(
                title = "Reproducción y Pantalla",
                subtitle = "Ajusta calidad, formato de imagen y coordenadas del clima",
                icon = Icons.Filled.DisplaySettings
            )
        }

        item {
            SettingsGroupCard(
                title = "Resolución Máxima Preferida",
                icon = Icons.Filled.HighQuality,
                activeBadge = currentResLabel,
                accentGold = true
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    resolutionOptions.forEachIndexed { idx, (height, label) ->
                        val displayText = if (height == 720) "$label (Recomendada)" else label
                        AppPillButton(
                            text = displayText,
                            isSelected = preferences.preferredResolutionHeight == height,
                            onClick = { onUpdatePlayback(height, null, null, null, null, null, null, null) },
                            testTag = "settings_res_$height",
                            modifier = Modifier
                                .then(if (idx == 0) Modifier.focusRequester(entryRequester) else Modifier)
                                .tvLeftEdgeBackTo(
                                    enabled = !isMobile,
                                    initialIsLeftEdge = idx == 0,
                                    onLeftEdge = onFocusSidebar
                                )
                        )
                    }
                    if (preferences.perChannelResolutionHeight.isNotEmpty()) {
                        AppPillButton(
                            text = "Restablecer canales (${preferences.perChannelResolutionHeight.size})",
                            onClick = onResetChannelResolutions,
                            testTag = "settings_reset_channel_res",
                            modifier = Modifier.tvLeftEdgeBackTo(
                                enabled = !isMobile,
                                onLeftEdge = onFocusSidebar
                            )
                        )
                    }
                }
            }
        }

        item {
            SettingsGroupCard(
                title = "Relación de Aspecto",
                icon = Icons.Filled.AspectRatio,
                activeBadge = preferences.aspectRatioMode.label
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AspectRatioMode.entries.forEachIndexed { idx, ratio ->
                        val ratioText = if (ratio == AspectRatioMode.CONTAIN) {
                            "${ratio.label} (Por defecto)"
                        } else {
                            ratio.label
                        }
                        AppPillButton(
                            text = ratioText,
                            isSelected = preferences.aspectRatioMode == ratio,
                            onClick = { onUpdatePlayback(null, ratio, null, null, null, null, null, null) },
                            testTag = "settings_aspect_${ratio.name.lowercase()}",
                            modifier = Modifier.tvLeftEdgeBackTo(
                                enabled = !isMobile,
                                initialIsLeftEdge = idx == 0,
                                onLeftEdge = onFocusSidebar
                            )
                        )
                    }
                }
            }
        }

        item {
            val (parsedLat, parsedLon) = WeatherRepository.parseCoordinates(preferences.weatherCoordinates)
            val badgeLabel = if (WeatherRepository.isDefaultCoordinates(parsedLat, parsedLon)) {
                WeatherUiState.DEFAULT_LOCATION_NAME
            } else {
                preferences.weatherCoordinates
            }
            SettingsGroupCard(
                title = "Clima y Temperatura (Open-Meteo)",
                icon = Icons.Filled.WbSunny,
                activeBadge = badgeLabel
            ) {
                val statusLine = when {
                    weatherState.tempCelsius != null -> {
                        val loc = weatherState.cityName.ifBlank { weatherState.coordinates }
                        val desc = weatherState.description.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                        "Actual: $loc · ${weatherState.tempCelsius}°C$desc"
                    }
                    weatherState.isLoading -> "Consultando temperatura actual en Open-Meteo…"
                    !weatherState.errorMessage.isNullOrBlank() -> "Error: ${weatherState.errorMessage}"
                    else -> null
                }
                if (!statusLine.isNullOrBlank()) {
                    Text(
                        text = statusLine,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = when {
                            weatherState.tempCelsius != null -> LiveEmerald
                            weatherState.isLoading -> AppGold
                            else -> StatusAmber
                        }
                    )
                }

                Text(
                    text = "Introduce las coordenadas (latitud, longitud) para mostrar el clima junto a la hora. Por defecto: ${WeatherUiState.DEFAULT_COORDINATES} (Buenaventura, Holguín, Cuba).",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )

                if (isMobile) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = coordsDraft,
                            onValueChange = { typed ->
                                onCoordsDraftChange(WeatherRepository.sanitizeCoordinatesDraft(typed))
                            },
                            singleLine = true,
                            placeholder = { Text("Ej: ${WeatherUiState.DEFAULT_COORDINATES}", color = TextMuted) },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Ascii,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(onDone = { onSaveWeatherCoordinates(coordsDraft) }),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary,
                                focusedBorderColor = AppGold,
                                unfocusedBorderColor = CinemaBorder,
                                focusedContainerColor = CinemaVoid,
                                unfocusedContainerColor = CinemaVoid
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_weather_city_input")
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AppPillButton(
                                text = "Guardar",
                                isSelected = true,
                                onClick = {
                                    val clean = WeatherRepository.normalizeCoordinates(coordsDraft)
                                    onCoordsDraftChange(clean)
                                    onSaveWeatherCoordinates(clean)
                                },
                                testTag = "settings_weather_city_save"
                            )
                            AppPillButton(
                                text = WeatherUiState.DEFAULT_LOCATION_NAME,
                                onClick = {
                                    onCoordsDraftChange(WeatherUiState.DEFAULT_COORDINATES)
                                    onSaveWeatherCoordinates(WeatherUiState.DEFAULT_COORDINATES)
                                },
                                testTag = "settings_weather_city_default"
                            )
                        }
                    }
                } else {
                    val kbRequester = remember { FocusRequester() }
                    val saveRequester = remember { FocusRequester() }
                    val defaultRequester = remember { FocusRequester() }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(CinemaVoid)
                                .border(1.dp, CinemaBorder, RoundedCornerShape(10.dp))
                                .padding(horizontal = 14.dp, vertical = 12.dp)
                        ) {
                            Text(
                                text = "Coords: ${coordsDraft.ifBlank { WeatherUiState.DEFAULT_COORDINATES }}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        AppPillButton(
                            text = "Teclado",
                            onClick = onOpenCoordsKeyboard,
                            testTag = "settings_weather_city_kb",
                            modifier = Modifier
                                .focusRequester(kbRequester)
                                .focusProperties { right = saveRequester }
                                .tvLeftEdgeBackTo(
                                    enabled = true,
                                    initialIsLeftEdge = true,
                                    onLeftEdge = onFocusSidebar
                                )
                        )
                        AppPillButton(
                            text = "Guardar",
                            isSelected = true,
                            onClick = {
                                val clean = WeatherRepository.normalizeCoordinates(coordsDraft)
                                onCoordsDraftChange(clean)
                                onSaveWeatherCoordinates(clean)
                            },
                            testTag = "settings_weather_city_save",
                            modifier = Modifier
                                .focusRequester(saveRequester)
                                .focusProperties {
                                    left = kbRequester
                                    right = defaultRequester
                                }
                        )
                        AppPillButton(
                            text = WeatherUiState.DEFAULT_LOCATION_NAME,
                            onClick = {
                                onCoordsDraftChange(WeatherUiState.DEFAULT_COORDINATES)
                                onSaveWeatherCoordinates(WeatherUiState.DEFAULT_COORDINATES)
                            },
                            testTag = "settings_weather_city_default",
                            modifier = Modifier
                                .focusRequester(defaultRequester)
                                .focusProperties { left = saveRequester }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TvOnScreenCoordinatesKeyboardDialog(
    initialValue: String,
    onConfirm: (String) -> Unit,
    onCancel: () -> Unit
) {
    val confirmFocusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { confirmFocusRequester.requestFocusReliable() }

    var draft by remember(initialValue) {
        mutableStateOf(WeatherRepository.sanitizeCoordinatesDraft(initialValue))
    }
    val rows = listOf(
        listOf("1", "2", "3", "4", "5"),
        listOf("6", "7", "8", "9", "0"),
        listOf(".", "-", ",", " ")
    )

    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        BackHandler { onCancel() }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(CinemaVoid.copy(alpha = 0.88f))
                .tvHandleBackPress(enabled = !BuildConfig.IS_MOBILE) { onCancel() }
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth(0.68f)
                    .clip(RoundedCornerShape(18.dp))
                    .background(CinemaSurfaceElevated)
                    .border(1.dp, CinemaBorder, RoundedCornerShape(18.dp))
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Coordenadas Open-Meteo (latitud, longitud)",
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(CinemaVoid)
                        .border(1.dp, AppGold, RoundedCornerShape(10.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Text(
                        text = draft.ifBlank { WeatherUiState.DEFAULT_COORDINATES },
                        style = MaterialTheme.typography.titleMedium,
                        color = if (draft.isBlank()) TextMuted else TextPrimary,
                        maxLines = 1
                    )
                }

                rows.forEach { rowKeys ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        rowKeys.forEach { keyChar ->
                            val label = if (keyChar == " ") "Espacio" else keyChar
                            val tagKey = when (keyChar) {
                                "." -> "dot"
                                "-" -> "minus"
                                "," -> "comma"
                                " " -> "space"
                                else -> keyChar
                            }
                            AppPillButton(
                                text = label,
                                onClick = {
                                    if (draft.length < 28) {
                                        draft += keyChar
                                    }
                                },
                                testTag = "coords_kb_key_$tagKey",
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AppPillButton(
                        text = "Borrar",
                        onClick = { if (draft.isNotEmpty()) draft = draft.dropLast(1) },
                        testTag = "coords_kb_backspace"
                    )
                    AppPillButton(
                        text = "Limpiar",
                        onClick = { draft = "" },
                        testTag = "coords_kb_clear"
                    )
                    AppPillButton(
                        text = WeatherUiState.DEFAULT_LOCATION_NAME,
                        onClick = { draft = WeatherUiState.DEFAULT_COORDINATES },
                        testTag = "coords_kb_default"
                    )
                    AppPillButton(
                        text = "Guardar",
                        isSelected = true,
                        onClick = { onConfirm(draft) },
                        testTag = "coords_kb_confirm",
                        modifier = Modifier.focusRequester(confirmFocusRequester)
                    )
                    AppPillButton(
                        text = "Cancelar",
                        onClick = onCancel,
                        testTag = "coords_kb_cancel"
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SubtitlesAndAudioPanel(
    preferences: UserPreferencesState,
    listState: LazyListState = rememberLazyListState(),
    entryRequester: FocusRequester = remember { FocusRequester() },
    onFocusSidebar: () -> Unit = {},
    onUpdatePlayback: (
        Int?, AspectRatioMode?, Boolean?, String?, String?,
        SubtitleSize?, SubtitleColor?, SubtitleBackground?
    ) -> Unit
) {
    val isMobile = BuildConfig.IS_MOBILE
    val firstAudioLangRequester = remember { FocusRequester() }
    val firstSizeRequester = remember { FocusRequester() }
    val audioLanguageOptions = listOf("Español Latino", "Español", "Inglés", "Original")
    val subColor = when (preferences.subtitleColor) {
        SubtitleColor.WHITE -> TextPrimary
        SubtitleColor.YELLOW -> SubtitleYellow
        SubtitleColor.CYAN -> SubtitleCyan
        SubtitleColor.LIME -> SubtitleLime
    }
    val subBg = when (preferences.subtitleBackground) {
        SubtitleBackground.NONE -> Color.Transparent
        SubtitleBackground.OUTLINE -> CinemaVoid.copy(alpha = 0.72f)
        SubtitleBackground.BOX -> PureBlack
    }

    LazyColumn(
        state = listState,
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(bottom = 12.dp)
    ) {
        item {
            SettingsPanelHeader(
                title = "Subtítulos y Audio",
                subtitle = "Valores por defecto para todos los VOD (cambiarlos en un título no altera esta configuración)",
                icon = Icons.Filled.Subtitles,
                trailing = {
                    AppPillButton(
                        text = if (preferences.subtitleEnabled) "Activados" else "Desactivados",
                        icon = Icons.Filled.ClosedCaption,
                        isSelected = preferences.subtitleEnabled,
                        onClick = {
                            onUpdatePlayback(null, null, !preferences.subtitleEnabled, null, null, null, null, null)
                        },
                        testTag = "settings_subs_toggle",
                        modifier = Modifier
                            .focusRequester(entryRequester)
                            .focusProperties {
                                down = firstAudioLangRequester
                            }
                            .onPreviewKeyEvent { keyEvent ->
                                if (!isMobile && keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                    when (keyEvent.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                                            onFocusSidebar()
                                            return@onPreviewKeyEvent true
                                        }
                                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                                            runCatching { firstAudioLangRequester.requestFocus() }
                                            return@onPreviewKeyEvent true
                                        }
                                    }
                                }
                                false
                            }
                    )
                }
            )
        }

        // Cinema-style live subtitle preview frame
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(108.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0xFF141824),
                                Color(0xFF0A0C12),
                                PureBlack
                            )
                        )
                    )
                    .border(1.dp, CinemaBorder, RoundedCornerShape(16.dp))
                    .padding(16.dp)
            ) {
                Text(
                    text = "VISTA PREVIA EN PANTALLA",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                    modifier = Modifier.align(Alignment.TopStart)
                )
                Text(
                    text = if (preferences.subtitleEnabled) {
                        "Vista previa de subtítulos en pantalla"
                    } else {
                        "Subtítulos desactivados actualmente"
                    },
                    fontSize = preferences.subtitleSize.fontSizeSp.sp,
                    color = if (preferences.subtitleEnabled) subColor else TextMuted,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (preferences.subtitleEnabled) subBg else Color.Transparent)
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }
        }

        item {
            SettingsGroupCard(
                title = "Idioma de Audio Preferido",
                activeBadge = preferences.audioLanguage,
                accentGold = true
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    audioLanguageOptions.forEachIndexed { idx, lang ->
                        val tagSuffix = lang.lowercase()
                            .replace("á", "a")
                            .replace("é", "e")
                            .replace("í", "i")
                            .replace("ó", "o")
                            .replace("ú", "u")
                            .replace("ñ", "n")
                            .replace(" ", "_")
                        AppPillButton(
                            text = lang,
                            isSelected = preferences.audioLanguage.equals(lang, ignoreCase = true),
                            onClick = { onUpdatePlayback(null, null, null, null, lang, null, null, null) },
                            testTag = "settings_audio_lang_$tagSuffix",
                            modifier = Modifier
                                .then(if (idx == 0) Modifier.focusRequester(firstAudioLangRequester) else Modifier)
                                .focusProperties { up = entryRequester }
                                .tvLeftEdgeBackTo(
                                    enabled = !isMobile,
                                    initialIsLeftEdge = idx == 0,
                                    onLeftEdge = onFocusSidebar
                                )
                        )
                    }
                }
            }
        }

        item {
            SettingsGroupCard(
                title = "Tamaño del Texto",
                activeBadge = preferences.subtitleSize.label
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SubtitleSize.entries.forEachIndexed { idx, size ->
                        AppPillButton(
                            text = size.label,
                            isSelected = preferences.subtitleSize == size,
                            onClick = { onUpdatePlayback(null, null, null, null, null, size, null, null) },
                            testTag = "settings_sub_size_${size.name.lowercase()}",
                            modifier = Modifier
                                .then(if (idx == 0) Modifier.focusRequester(firstSizeRequester) else Modifier)
                                .focusProperties { up = firstAudioLangRequester }
                                .tvLeftEdgeBackTo(
                                    enabled = !isMobile,
                                    initialIsLeftEdge = idx == 0,
                                    onLeftEdge = onFocusSidebar
                                )
                        )
                    }
                }
            }
        }

        item {
            SettingsGroupCard(
                title = "Color del Texto",
                activeBadge = preferences.subtitleColor.label
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SubtitleColor.entries.forEachIndexed { idx, col ->
                        AppPillButton(
                            text = col.label,
                            isSelected = preferences.subtitleColor == col,
                            onClick = { onUpdatePlayback(null, null, null, null, null, null, col, null) },
                            testTag = "settings_sub_color_${col.name.lowercase()}",
                            modifier = Modifier.tvLeftEdgeBackTo(
                                enabled = !isMobile,
                                initialIsLeftEdge = idx == 0,
                                onLeftEdge = onFocusSidebar
                            )
                        )
                    }
                }
            }
        }

        item {
            SettingsGroupCard(
                title = "Fondo de Subtítulos",
                activeBadge = preferences.subtitleBackground.label
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SubtitleBackground.entries.forEachIndexed { idx, bg ->
                        AppPillButton(
                            text = bg.label,
                            isSelected = preferences.subtitleBackground == bg,
                            onClick = { onUpdatePlayback(null, null, null, null, null, null, null, bg) },
                            testTag = "settings_sub_bg_${bg.name.lowercase()}",
                            modifier = Modifier.tvLeftEdgeBackTo(
                                enabled = !isMobile,
                                initialIsLeftEdge = idx == 0,
                                onLeftEdge = onFocusSidebar
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MyListAndHistoryPanel(
    preferences: UserPreferencesState,
    allVodItems: List<MediaItem>,
    gridState: LazyGridState = rememberLazyGridState(),
    entryRequester: FocusRequester = remember { FocusRequester() },
    onFocusSidebar: () -> Unit = {},
    onOpenDetail: (MediaItem) -> Unit,
    onClearWatchHistory: () -> Unit,
    onRemoveSavedTitle: (String) -> Unit
) {
    val isMobile = BuildConfig.IS_MOBILE
    val savedItems = remember(preferences.myListIds, preferences.watchHistory, allVodItems) {
        val vodById = allVodItems.associateBy { it.id }
        val orderedIds = (preferences.watchHistory.values
            .sortedByDescending { it.updatedAtMs }
            .map { it.mediaId } + preferences.myListIds).distinct()
        orderedIds.mapNotNull { id ->
            vodById[id] ?: preferences.watchHistory[id]?.let { WatchHistoryHelper.toMediaItem(it) }
        }
    }

    val removeFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    val cardFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    val emptyBoxFocusRequester = remember { FocusRequester() }
    val clearHistoryFocusRequester = remember { FocusRequester() }
    var pendingFocusAfterRemoveIdx by remember { mutableStateOf<Int?>(null) }
    val savedIds = remember(savedItems) { savedItems.map { it.id } }

    LaunchedEffect(savedIds) {
        val targetIdx = pendingFocusAfterRemoveIdx
        if (targetIdx != null) {
            pendingFocusAfterRemoveIdx = null
            if (!isMobile) {
                delay(60L)
                if (savedIds.isNotEmpty()) {
                    val safeIdx = targetIdx.coerceIn(0, savedIds.lastIndex)
                    val targetId = savedIds[safeIdx]
                    val focusedRemove = runCatching {
                        removeFocusRequesters[targetId]?.requestFocus()
                        true
                    }.getOrDefault(false)
                    if (!focusedRemove) {
                        runCatching { cardFocusRequesters[targetId]?.requestFocus() }
                    }
                } else {
                    emptyBoxFocusRequester.requestFocusReliable(maxAttempts = 4)
                }
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SettingsPanelHeader(
            title = "Mi Lista e Historial",
            subtitle = "Accede rápidamente a tus películas y series guardadas o vistas recientemente",
            icon = Icons.Filled.Bookmarks,
            trailing = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (preferences.watchHistory.isNotEmpty()) {
                        AppPillButton(
                            text = "Borrar historial",
                            icon = Icons.Filled.DeleteSweep,
                            onClick = {
                                pendingFocusAfterRemoveIdx = 0
                                onClearWatchHistory()
                            },
                            testTag = "settings_clear_history_btn",
                            fontSize = 12.sp,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
                            modifier = Modifier
                                .focusRequester(clearHistoryFocusRequester)
                                .onPreviewKeyEvent { keyEvent ->
                                    if (!isMobile && keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                        when (keyEvent.nativeKeyEvent.keyCode) {
                                            KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                onFocusSidebar()
                                                return@onPreviewKeyEvent true
                                            }
                                            KeyEvent.KEYCODE_DPAD_DOWN -> if (savedItems.isNotEmpty()) {
                                                runCatching {
                                                    cardFocusRequesters[savedItems.first().id]?.requestFocus()
                                                }
                                                return@onPreviewKeyEvent true
                                            }
                                        }
                                    }
                                    false
                                }
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(CinemaSurfaceElevated)
                            .border(1.dp, CinemaBorder, RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "${savedItems.size} títulos",
                            style = MaterialTheme.typography.labelLarge,
                            color = AppGold
                        )
                    }
                }
            }
        )

        if (savedItems.isEmpty()) {
            var emptyFocused by remember { mutableStateOf(false) }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("mylist_empty_state")
                    .focusRequester(entryRequester)
                    .focusRequester(emptyBoxFocusRequester)
                    .onFocusChanged { emptyFocused = it.isFocused }
                    .onPreviewKeyEvent { keyEvent ->
                        if (!isMobile &&
                            keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN &&
                            keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                        ) {
                            onFocusSidebar()
                            return@onPreviewKeyEvent true
                        }
                        false
                    }
                    .focusable()
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        if (emptyFocused) AppCrimsonDark.copy(alpha = 0.42f)
                        else CinemaSurfaceElevated.copy(alpha = 0.55f)
                    )
                    .border(
                        width = if (emptyFocused) 2.5.dp else 1.dp,
                        color = if (emptyFocused) FocusRingWhite else CinemaBorder.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(16.dp)
                    )
                    .padding(28.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(AppCrimson.copy(alpha = 0.2f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Bookmarks,
                            contentDescription = null,
                            tint = AppGold,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Text(
                        text = "Tu lista aún está vacía",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                    Text(
                        text = "Inicia una reproducción en cualquier título para guardarlo en tu historial.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            }
        } else {
            val visibleGridKeys by remember(gridState) {
                derivedStateOf {
                    gridState.layoutInfo.visibleItemsInfo.mapTo(HashSet<Any>()) { it.key }
                }
            }
            val isGridSettled by remember(gridState) {
                derivedStateOf { !gridState.isScrollInProgress }
            }
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Adaptive(minSize = if (isMobile) 128.dp else 148.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("mylist_history_grid")
            ) {
                itemsIndexed(savedItems, key = { _, it -> it.id }) { idx, item ->
                    val removeReq = removeFocusRequesters.getOrPut(item.id) { FocusRequester() }
                    val cardReq = cardFocusRequesters.getOrPut(item.id) { FocusRequester() }
                    val histEntry = preferences.watchHistory[item.id]
                    val progressFraction = if (histEntry != null && histEntry.durationMs > 0L && histEntry.positionMs >= 3000L) {
                        (histEntry.positionMs.toFloat() / histEntry.durationMs.toFloat()).coerceIn(0.04f, 1f)
                    } else {
                        0f
                    }
                    val resumeHint = remember(histEntry) {
                        if (histEntry == null) null
                        else {
                            val timePart = if (histEntry.positionMs >= 3000L) {
                                WatchHistoryHelper.formatResumeTime(histEntry.positionMs)
                            } else {
                                ""
                            }
                            when {
                                !histEntry.episodeId.isNullOrBlank() && timePart.isNotEmpty() ->
                                    "T${histEntry.seasonNumber}·E${histEntry.episodeNumber} · $timePart"
                                !histEntry.episodeId.isNullOrBlank() ->
                                    "T${histEntry.seasonNumber}·E${histEntry.episodeNumber}"
                                timePart.isNotEmpty() ->
                                    "Dejado en $timePart"
                                else -> null
                            }
                        }
                    }

                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvLeftEdgeBackTo(
                                enabled = !isMobile,
                                initialIsLeftEdge = idx == 0,
                                onLeftEdge = onFocusSidebar
                            )
                    ) {
                        AppPosterCard(
                            item = item,
                            onClick = { onOpenDetail(item) },
                            width = androidx.compose.ui.unit.Dp.Unspecified,
                            useGoldBorderOnFocus = true,
                            isVisibleInViewport = item.id in visibleGridKeys,
                            isScrollSettled = isGridSettled,
                            testTag = "mylist_card_${item.id}",
                            modifier = Modifier
                                .then(if (idx == 0) Modifier.focusRequester(entryRequester) else Modifier)
                                .focusRequester(cardReq)
                        )
                        if (progressFraction > 0f) {
                            LinearProgressIndicator(
                                progress = { progressFraction },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(2.dp)),
                                color = AppCrimsonBright,
                                trackColor = CinemaVoid
                            )
                        }
                        if (!resumeHint.isNullOrBlank()) {
                            Text(
                                text = resumeHint,
                                style = MaterialTheme.typography.labelSmall,
                                color = AppGold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        AppPillButton(
                            text = "Quitar",
                            icon = Icons.Filled.Close,
                            onClick = {
                                pendingFocusAfterRemoveIdx = idx
                                onRemoveSavedTitle(item.id)
                            },
                            testTag = "mylist_remove_${item.id}",
                            fontSize = 11.5.sp,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(removeReq)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun M3uSettingsPanel(
    preferences: UserPreferencesState,
    m3uStatusMessage: String?,
    isM3uBusy: Boolean,
    customUrlDraft: String,
    listState: LazyListState = rememberLazyListState(),
    entryRequester: FocusRequester = remember { FocusRequester() },
    onFocusSidebar: () -> Unit = {},
    onDraftChange: (String) -> Unit,
    onOpenKeyboard: () -> Unit,
    onAddCustom: () -> Unit,
    onToggleSource: (String) -> Unit,
    onRemoveSource: (String) -> Unit,
    onPanelOpened: () -> Unit = {}
) {
    LaunchedEffect(Unit) {
        onPanelOpened()
    }
    val isMobile = BuildConfig.IS_MOBILE
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 12.dp)
    ) {
        item {
            SettingsPanelHeader(
                title = "Listas IPTV (M3U / M3U8)",
                subtitle = m3uStatusMessage ?: "Activa listas recomendadas o agrega tus propias URLs M3U",
                icon = Icons.Filled.LiveTv
            )
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(CinemaSurfaceElevated.copy(alpha = 0.68f))
                    .border(1.dp, CinemaBorder.copy(alpha = 0.8f), RoundedCornerShape(16.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Agregar nueva lista remota",
                        style = MaterialTheme.typography.titleSmall,
                        color = AppGold
                    )
                    if (isM3uBusy) {
                        Text(
                            text = "Sincronizando…",
                            style = MaterialTheme.typography.labelSmall,
                            color = StatusAmber
                        )
                    }
                }
                if (isMobile) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = customUrlDraft,
                            onValueChange = onDraftChange,
                            singleLine = true,
                            placeholder = { Text("https://ejemplo.com/lista.m3u", color = TextMuted) },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Uri,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(onDone = { onAddCustom() }),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary,
                                focusedBorderColor = AppGold,
                                unfocusedBorderColor = CinemaBorder,
                                focusedContainerColor = CinemaVoid,
                                unfocusedContainerColor = CinemaVoid
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_m3u_url_input")
                        )
                        AppPillButton(
                            text = "+ Agregar",
                            isSelected = true,
                            onClick = onAddCustom,
                            testTag = "settings_m3u_add_btn"
                        )
                    }
                } else {
                    val addBtnRequester = remember { FocusRequester() }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(CinemaVoid)
                                .border(1.dp, CinemaBorder, RoundedCornerShape(10.dp))
                                .padding(horizontal = 14.dp, vertical = 12.dp)
                        ) {
                            Text(
                                text = customUrlDraft,
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        AppPillButton(
                            text = "Teclado",
                            onClick = onOpenKeyboard,
                            testTag = "settings_m3u_kb_btn",
                            modifier = Modifier
                                .focusRequester(entryRequester)
                                .focusProperties { right = addBtnRequester }
                                .onPreviewKeyEvent { keyEvent ->
                                    if (keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN &&
                                        keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                                    ) {
                                        onFocusSidebar()
                                        return@onPreviewKeyEvent true
                                    }
                                    false
                                }
                        )
                        AppPillButton(
                            text = "+ Agregar",
                            isSelected = true,
                            onClick = onAddCustom,
                            testTag = "settings_m3u_add_btn",
                            modifier = Modifier
                                .focusRequester(addBtnRequester)
                                .focusProperties { left = entryRequester }
                        )
                    }
                }
            }
        }

        items(preferences.installedM3uSources, key = { it.id }) { src ->
            if (isMobile) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (src.isEnabled) CinemaSurfaceElevated.copy(alpha = 0.9f)
                            else CinemaSurfaceElevated.copy(alpha = 0.55f)
                        )
                        .border(
                            width = 1.dp,
                            color = if (src.isEnabled) LiveEmerald.copy(alpha = 0.45f) else CinemaBorder,
                            shape = RoundedCornerShape(14.dp)
                        )
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(if (src.isEnabled) LiveEmerald else TextMuted.copy(alpha = 0.5f))
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = src.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${src.description}${if (src.channelCount > 0) " · ${src.channelCount} canales" else ""}",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AppPillButton(
                            text = if (src.isEnabled) "Activada" else "Activar",
                            isSelected = src.isEnabled,
                            onClick = { onToggleSource(src.id) },
                            testTag = "settings_m3u_toggle_${src.id}",
                            fontSize = 12.sp,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                        )
                        if (!src.isPreset) {
                            AppPillButton(
                                text = "Quitar",
                                onClick = { onRemoveSource(src.id) },
                                testTag = "settings_m3u_remove_${src.id}",
                                fontSize = 12.sp,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (src.isEnabled) CinemaSurfaceElevated.copy(alpha = 0.9f)
                            else CinemaSurfaceElevated.copy(alpha = 0.55f)
                        )
                        .border(
                            width = 1.dp,
                            color = if (src.isEnabled) LiveEmerald.copy(alpha = 0.45f) else CinemaBorder,
                            shape = RoundedCornerShape(14.dp)
                        )
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(if (src.isEnabled) LiveEmerald else TextMuted.copy(alpha = 0.5f))
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = src.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${src.description}${if (src.channelCount > 0) " · ${src.channelCount} canales" else ""}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppPillButton(
                            text = if (src.isEnabled) "Activada" else "Activar",
                            isSelected = src.isEnabled,
                            onClick = { onToggleSource(src.id) },
                            testTag = "settings_m3u_toggle_${src.id}",
                            modifier = Modifier.onPreviewKeyEvent { keyEvent ->
                                if (keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN &&
                                    keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                                ) {
                                    onFocusSidebar()
                                    return@onPreviewKeyEvent true
                                }
                                false
                            }
                        )
                        if (!src.isPreset) {
                            AppPillButton(
                                text = "Quitar",
                                onClick = { onRemoveSource(src.id) },
                                testTag = "settings_m3u_remove_${src.id}"
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DiagnosticsPanel(
    results: List<NetworkCheckResult>,
    isRunning: Boolean,
    dnsMode: String = "auto",
    unstableNetworkMode: Boolean = false,
    sessionInfo: PortalSessionInfoUiState = PortalSessionInfoUiState(),
    entryRequester: FocusRequester = remember { FocusRequester() },
    onFocusSidebar: () -> Unit = {},
    onSetDnsMode: (String) -> Unit = {},
    onSetUnstableNetworkMode: (Boolean) -> Unit = {},
    onRefreshSessionInfo: () -> Unit = {},
    onResetSession: () -> Unit = {},
    onRunDiagnostics: () -> Unit
) {
    val config = LocalConfiguration.current
    val context = LocalContext.current
    val metrics = context.resources.displayMetrics
    val isMobile = BuildConfig.IS_MOBILE

    LaunchedEffect(Unit) {
        onRefreshSessionInfo()
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SettingsPanelHeader(
            title = "Diagnóstico de Red",
            subtitle = "Pantalla ${metrics.widthPixels}×${metrics.heightPixels}px · ${config.screenWidthDp}×${config.screenHeightDp}dp · Escala 720p HD",
            icon = Icons.Filled.NetworkCheck
        )

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AppPillButton(
                text = if (isRunning) "Analizando…" else "Probar red",
                icon = if (isRunning) Icons.Filled.Refresh else Icons.Filled.NetworkCheck,
                isSelected = true,
                onClick = { if (!isRunning) onRunDiagnostics() },
                testTag = "diagnostics_run_button",
                modifier = Modifier
                    .focusRequester(entryRequester)
                    .onPreviewKeyEvent { keyEvent ->
                        if (!isMobile &&
                            keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN &&
                            keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                        ) {
                            onFocusSidebar()
                            return@onPreviewKeyEvent true
                        }
                        false
                    }
            )
            AppPillButton(
                text = if (sessionInfo.isResettingSession) "Reiniciando sesión…" else "Reiniciar sesión",
                icon = Icons.Filled.Security,
                isSelected = false,
                onClick = { if (!sessionInfo.isResettingSession) onResetSession() },
                testTag = "diagnostics_reset_session_button"
            )
            AppPillButton(
                text = "DoH (Seguro)",
                icon = Icons.Filled.Security,
                isSelected = dnsMode != "system",
                onClick = { onSetDnsMode("doh") },
                testTag = "diagnostics_dns_doh_button"
            )
            AppPillButton(
                text = "DNS directo",
                icon = Icons.Filled.Dns,
                isSelected = dnsMode == "system",
                onClick = { onSetDnsMode("system") },
                testTag = "diagnostics_dns_direct_button"
            )
            AppPillButton(
                text = "Modo Normal",
                icon = Icons.Filled.NetworkCheck,
                isSelected = !unstableNetworkMode,
                onClick = { onSetUnstableNetworkMode(false) },
                testTag = "diagnostics_network_normal_button"
            )
            AppPillButton(
                text = "Modo Inestable",
                icon = Icons.Filled.Tune,
                isSelected = unstableNetworkMode,
                onClick = { onSetUnstableNetworkMode(true) },
                testTag = "diagnostics_network_unstable_button"
            )
        }

        if (!sessionInfo.sessionActionMessage.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        when (sessionInfo.sessionActionSuccess) {
                            true -> LiveEmerald.copy(alpha = 0.14f)
                            false -> AppCrimson.copy(alpha = 0.18f)
                            null -> CinemaSurfaceElevated.copy(alpha = 0.72f)
                        }
                    )
                    .border(
                        1.dp,
                        when (sessionInfo.sessionActionSuccess) {
                            true -> LiveEmerald.copy(alpha = 0.45f)
                            false -> AppCrimson.copy(alpha = 0.50f)
                            null -> AppGold.copy(alpha = 0.40f)
                        },
                        RoundedCornerShape(12.dp)
                    )
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Text(
                    text = sessionInfo.sessionActionMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = when (sessionInfo.sessionActionSuccess) {
                        true -> LiveEmerald
                        false -> AppCrimsonBright
                        null -> AppGold
                    }
                )
            }
        }

        if (isRunning) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(CinemaSurfaceElevated.copy(alpha = 0.68f))
                    .border(1.dp, CinemaBorder, RoundedCornerShape(14.dp))
                    .padding(18.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        color = AppGold,
                        strokeWidth = 2.5.dp
                    )
                    Text(
                        text = "Verificando conectividad HTTPS y latencia de servidores…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .testTag("diagnostics_results_list"),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 12.dp)
        ) {
            item {
                var identityCardFocused by remember { mutableStateOf(false) }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            if (identityCardFocused) AppCrimsonDark.copy(alpha = 0.40f)
                            else CinemaSurfaceElevated.copy(alpha = 0.72f)
                        )
                        .border(
                            width = if (identityCardFocused) 2.dp else 1.dp,
                            color = if (identityCardFocused) FocusRingWhite else CinemaBorder.copy(alpha = 0.85f),
                            shape = RoundedCornerShape(16.dp)
                        )
                        .then(
                            if (!isMobile) {
                                Modifier
                                    .onFocusChanged { identityCardFocused = it.isFocused }
                                    .onPreviewKeyEvent { keyEvent ->
                                        if (keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN &&
                                            keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                                        ) {
                                            onFocusSidebar()
                                            return@onPreviewKeyEvent true
                                        }
                                        false
                                    }
                                    .focusable()
                            } else {
                                Modifier
                            }
                        )
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Identidad, Semillas y Servidores",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = AppGold
                        )
                        Text(
                            text = if (sessionInfo.ready) "Activa" else "Inactiva",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (sessionInfo.ready) LiveEmerald else AppCrimsonBright
                        )
                    }
                    HorizontalDivider(color = CinemaBorder.copy(alpha = 0.6f))
                    Text(
                        text = "Modo: ${sessionInfo.modeLabel} · Versión portal: ${sessionInfo.apkVersion} · DNS: ${if (dnsMode == "system") "Directo" else "DoH (Seguro)"} · Red: ${if (unstableNetworkMode) "Inestable" else "Normal"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimary
                    )
                    Text(
                        text = "User ID: ${sessionInfo.userId.ifBlank { "Sin asignar" }} · SN: ${sessionInfo.sn.ifBlank { "Sin asignar" }}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    if (sessionInfo.deviceSummary.isNotBlank() || sessionInfo.macAddress.isNotBlank()) {
                        Text(
                            text = "Dispositivo: ${sessionInfo.deviceSummary.ifBlank { "-" }} · MAC: ${sessionInfo.macAddress.ifBlank { "-" }}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                    Text(
                        text = "Host portal: ${sessionInfo.preferredHost.ifBlank { "-" }}${if (sessionInfo.sessionAgeMinutes >= 0L) " · Sesión hace ${sessionInfo.sessionAgeMinutes} min" else ""}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Text(
                        text = "Semillas: ${sessionInfo.usableSeeds} válidas / ${sessionInfo.totalSeeds} en pool · ${sessionInfo.deadSeedsCount} descartadas${if (sessionInfo.seedsUpdatedAgeMinutes >= 0L) " · Act. hace ${sessionInfo.seedsUpdatedAgeMinutes} min" else ""}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimary
                    )
                    if (sessionInfo.activeSeedId.isNotBlank()) {
                        Text(
                            text = "Semilla en uso: ${sessionInfo.activeSeedId}",
                            style = MaterialTheme.typography.bodySmall,
                            color = AppGold
                        )
                    }
                    val liveProvenText = if (sessionInfo.provenLiveServers.isEmpty()) {
                        "Ninguno aún"
                    } else {
                        sessionInfo.provenLiveServers.joinToString(", ")
                    }
                    val livePenalizedText = if (sessionInfo.penalizedLiveServers.isEmpty()) {
                        "Ninguno"
                    } else {
                        sessionInfo.penalizedLiveServers.joinToString(", ") { (h, sec) -> "$h (${sec}s)" }
                    }
                    Text(
                        text = "TV comprobados: $liveProvenText",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (sessionInfo.provenLiveServers.isNotEmpty()) LiveEmerald else TextSecondary
                    )
                    Text(
                        text = "TV penalizados: $livePenalizedText",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (sessionInfo.penalizedLiveServers.isNotEmpty()) AppCrimsonBright else TextSecondary
                    )
                    val vodProvenText = if (sessionInfo.provenVodServers.isEmpty()) {
                        "Ninguno aún"
                    } else {
                        sessionInfo.provenVodServers.joinToString(", ")
                    }
                    val vodPenalizedText = if (sessionInfo.penalizedVodServers.isEmpty()) {
                        "Ninguno"
                    } else {
                        sessionInfo.penalizedVodServers.joinToString(", ") { (h, sec) -> "$h (${sec}s)" }
                    }
                    Text(
                        text = "VOD comprobados: $vodProvenText",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (sessionInfo.provenVodServers.isNotEmpty()) LiveEmerald else TextSecondary
                    )
                    Text(
                        text = "VOD penalizados: $vodPenalizedText",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (sessionInfo.penalizedVodServers.isNotEmpty()) AppCrimsonBright else TextSecondary
                    )
                    if (sessionInfo.lastError.isNotBlank()) {
                        Text(
                            text = "Último aviso: ${sessionInfo.lastError}",
                            style = MaterialTheme.typography.bodySmall,
                            color = StatusAmber
                        )
                    }
                }
            }

            if (results.isEmpty() && !isRunning) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(CinemaSurfaceElevated.copy(alpha = 0.68f))
                            .border(1.dp, CinemaBorder, RoundedCornerShape(16.dp))
                            .padding(18.dp)
                    ) {
                        Text(
                            text = "Pulsa 'Probar red' para verificar conectividad HTTPS y latencia, o 'Reiniciar sesión' para generar una identidad nueva y limpiar servidores penalizados.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                }
            } else {
                items(results, key = { "${it.label}_${it.endpoint}" }) { check ->
                    var rowFocused by remember { mutableStateOf(false) }
                    val cardBg = if (rowFocused) AppCrimsonDark.copy(alpha = 0.55f) else CinemaSurfaceElevated.copy(alpha = 0.72f)
                    val cardBorderColor = when {
                        rowFocused -> FocusRingWhite
                        check.isHealthy -> LiveEmerald.copy(alpha = 0.35f)
                        else -> AppCrimson.copy(alpha = 0.45f)
                    }
                    if (isMobile) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(cardBg)
                                .border(width = 1.dp, color = cardBorderColor, shape = RoundedCornerShape(14.dp))
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(if (check.isHealthy) LiveEmerald else AppCrimsonBright)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = check.label,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = TextPrimary
                                    )
                                    Text(
                                        text = check.endpoint,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        if (check.isHealthy) LiveEmerald.copy(alpha = 0.14f)
                                        else AppCrimson.copy(alpha = 0.18f)
                                    )
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    text = "${check.status} · ${check.latencyMs}ms",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (check.isHealthy) LiveEmerald else AppCrimsonBright
                                )
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(cardBg)
                                .border(
                                    width = if (rowFocused) 2.5.dp else 1.dp,
                                    color = cardBorderColor,
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .onFocusChanged { rowFocused = it.isFocused }
                                .onPreviewKeyEvent { keyEvent ->
                                    if (keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN &&
                                        keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                                    ) {
                                        onFocusSidebar()
                                        return@onPreviewKeyEvent true
                                    }
                                    false
                                }
                                .focusable()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(if (check.isHealthy) LiveEmerald else AppCrimsonBright)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = check.label,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary
                                )
                                Text(
                                    text = check.endpoint,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        if (check.isHealthy) LiveEmerald.copy(alpha = 0.14f)
                                        else AppCrimson.copy(alpha = 0.18f)
                                    )
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    text = "${check.status} · ${check.latencyMs}ms",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (check.isHealthy) LiveEmerald else AppCrimsonBright
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AboutAppPanel(
    updateState: AppUpdateUiState,
    scrollState: ScrollState = rememberScrollState(),
    entryRequester: FocusRequester = remember { FocusRequester() },
    onFocusSidebar: () -> Unit = {},
    onCheckForUpdates: () -> Unit,
    onDownloadAndInstallUpdate: () -> Unit
) {
    val isMobile = BuildConfig.IS_MOBILE
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        SettingsPanelHeader(
            title = "Mi TV +",
            subtitle = "Versión ${BuildConfig.VERSION_NAME} · Compilación ${BuildConfig.VERSION_CODE}",
            icon = Icons.Filled.Info,
            trailing = {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(AppGoldDeep.copy(alpha = 0.25f), AppCrimsonDark.copy(alpha = 0.45f))
                            )
                        )
                        .border(1.dp, AppGold.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = "v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = AppGold
                    )
                }
            }
        )

        // Developer Profile Card
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            CinemaSurfaceElevated,
                            CinemaSurfaceHigh.copy(alpha = 0.85f),
                            AppCrimsonDark.copy(alpha = 0.26f)
                        )
                    )
                )
                .border(1.dp, AppGold.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                .padding(if (isMobile) 14.dp else 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (isMobile) 12.dp else 16.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_dev_rafael),
                contentDescription = "Rafael Angel Avila Tejeda",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(if (isMobile) 64.dp else 84.dp)
                    .clip(CircleShape)
                    .border(2.5.dp, AppGold, CircleShape)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "DESARROLLADOR",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp,
                    color = AppGold
                )
                Text(
                    text = "Rafael Angel Avila Tejeda",
                    style = if (isMobile) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                Text(
                    text = "Pediatra | Locutor | Developer | CL8RAV",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = TextSecondary
                )
            }
        }

        // App Description & Legal Disclaimers
        SettingsGroupCard(
            title = "Acerca de la aplicación",
            icon = Icons.Filled.Security
        ) {
            Text(
                text = "Mi TV + es un reproductor nativo de televisión en vivo y video bajo demanda en español con carga rápida y control de calidad.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextPrimary
            )
            Text(
                text = "Las transmisiones pueden dejar de funcionar en cualquier momento si la fuente las retira o cambia. Esta aplicación solo actúa como reproductor y no aloja ni distribuye contenido alguno.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            Text(
                text = "Aviso: algunos contenidos pueden no estar disponibles por restricciones geográficas o certificados del servidor de origen. Si una señal no carga, prueba con otra.",
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted
            )
        }

        // Single Update Action Card
        SettingsGroupCard(
            title = "Actualización de Mi TV +",
            icon = Icons.Filled.SystemUpdate,
            accentGold = true
        ) {
            val statusMsg = updateState.errorMessage
                ?: updateState.statusMessage
                ?: "Verifica si existe una nueva versión oficial disponible."
            Text(
                text = statusMsg,
                style = MaterialTheme.typography.bodyMedium,
                color = when {
                    updateState.errorMessage != null -> AppCrimsonBright
                    updateState.availableRelease != null -> LiveEmerald
                    else -> TextSecondary
                }
            )

            if (updateState.isDownloading) {
                LinearProgressIndicator(
                    progress = { updateState.downloadProgress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                    color = AppGold
                )
            }

            AppPillButton(
                text = when {
                    updateState.isChecking -> "Buscando…"
                    updateState.isDownloading -> "Descargando…"
                    updateState.availableRelease != null -> "Actualizar a ${updateState.availableRelease.tagName}"
                    else -> "Buscar actualización"
                },
                icon = Icons.Filled.Refresh,
                isSelected = updateState.availableRelease != null,
                onClick = {
                    if (!updateState.isChecking && !updateState.isDownloading) {
                        if (updateState.availableRelease != null) {
                            onDownloadAndInstallUpdate()
                        } else {
                            onCheckForUpdates()
                        }
                    }
                },
                testTag = "settings_check_updates_btn",
                modifier = Modifier
                    .focusRequester(entryRequester)
                    .onPreviewKeyEvent { keyEvent ->
                        if (!isMobile &&
                            keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN &&
                            keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                        ) {
                            onFocusSidebar()
                            return@onPreviewKeyEvent true
                        }
                        false
                    }
            )
        }
    }
}
