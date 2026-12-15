package cu.mitvplus.raat.ui.screens

import android.view.KeyEvent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Animation
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.ChildCare
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cu.mitvplus.raat.BuildConfig
import cu.mitvplus.raat.R
import cu.mitvplus.raat.data.model.CatalogLoadState
import cu.mitvplus.raat.data.model.HomeTab
import cu.mitvplus.raat.ui.components.SeasonalAccentHairline
import cu.mitvplus.raat.ui.components.SeasonalHeaderBadge
import cu.mitvplus.raat.ui.components.XuperIconButton
import cu.mitvplus.raat.ui.components.XuperTvPillButton
import cu.mitvplus.raat.ui.components.requestFocusReliable
import cu.mitvplus.raat.ui.theme.CinemaBackground
import cu.mitvplus.raat.ui.theme.CinemaBorder
import cu.mitvplus.raat.ui.theme.CinemaScrimDark
import cu.mitvplus.raat.ui.theme.CinemaSurface
import cu.mitvplus.raat.ui.theme.CinemaVoid
import cu.mitvplus.raat.ui.theme.LocalSeasonalPalette
import cu.mitvplus.raat.ui.theme.TextPrimary
import cu.mitvplus.raat.ui.theme.TextSecondary
import cu.mitvplus.raat.ui.theme.XuperCrimson
import cu.mitvplus.raat.ui.theme.XuperCrimsonBright
import cu.mitvplus.raat.ui.theme.XuperCrimsonDark
import cu.mitvplus.raat.ui.theme.XuperGold
import cu.mitvplus.raat.util.CubaTimeUtils
import kotlinx.coroutines.delay

@Composable
fun WelcomeScreen(
    catalogState: CatalogLoadState,
    onContinue: () -> Unit
) {
    val isMobile = BuildConfig.IS_MOBILE
    val seasonalPalette = LocalSeasonalPalette.current

    LaunchedEffect(catalogState) {
        if (catalogState !is CatalogLoadState.Loading) {
            delay(if (isMobile) 200L else 120L)
            onContinue()
        }
    }

    val containerBgModifier = when {
        seasonalPalette.isSeasonal -> Modifier.background(Color.Transparent)
        isMobile -> Modifier.background(
            Brush.radialGradient(
                colors = listOf(XuperCrimsonDark.copy(alpha = 0.45f), CinemaBackground, CinemaVoid)
            )
        )
        else -> Modifier.background(CinemaBackground)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(containerBgModifier)
            .padding(
                horizontal = if (isMobile) 24.dp else 48.dp,
                vertical = if (isMobile) 24.dp else 32.dp
            )
    ) {
        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            CircularArtworkLoader(
                drawableResId = R.drawable.splash_mitvplus,
                contentDescription = stringResource(R.string.app_name),
                fallbackIcon = Icons.Filled.LiveTv,
                contentScale = ContentScale.Crop,
                imagePadding = 0.dp,
                imageScale = 1.18f,
                testTag = "welcome_progress_bar"
            )

            Spacer(modifier = Modifier.height(18.dp))

            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.displaySmall,
                color = TextPrimary
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = "v${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.labelLarge,
                color = TextSecondary
            )

            if (seasonalPalette.isSeasonal) {
                Spacer(modifier = Modifier.height(14.dp))
                SeasonalHeaderBadge(
                    palette = seasonalPalette,
                    compact = false
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = seasonalPalette.splashGreeting,
                    style = MaterialTheme.typography.bodySmall,
                    color = seasonalPalette.accentPrimary.copy(alpha = 0.92f),
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun CubaClockBadge(
    isMobile: Boolean,
    modifier: Modifier = Modifier
) {
    var currentTime by remember { mutableStateOf(formatClock()) }
    LaunchedEffect(Unit) {
        while (true) {
            currentTime = formatClock()
            delay(10_000L)
        }
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
    ) {
        Text(
            text = currentTime,
            style = if (isMobile) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
            color = TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.testTag("top_clock_text")
        )
    }
}

@Stable
class HomeTvFocusBridge {
    private val railTabRequesters: MutableMap<HomeTab, FocusRequester> = mutableMapOf()
    val railSearchRequester: FocusRequester = FocusRequester()
    val railMyListRequester: FocusRequester = FocusRequester()
    val railSettingsRequester: FocusRequester = FocusRequester()

    var isRailFocused: Boolean by mutableStateOf(false)
    var moveFocusToContent: (() -> Boolean)? = null

    fun requesterForTab(tab: HomeTab): FocusRequester =
        railTabRequesters.getOrPut(tab) { FocusRequester() }

    fun requesterForKey(key: String): FocusRequester? = when {
        key == "rail_btn_search" -> railSearchRequester
        key == "rail_btn_mylist" -> railMyListRequester
        key == "rail_btn_settings" -> railSettingsRequester
        key.startsWith("rail_tab_") -> {
            val tabName = key.removePrefix("rail_tab_")
            HomeTab.entries.firstOrNull { it.name == tabName }?.let { requesterForTab(it) }
        }
        else -> null
    }

    fun requestRailKeyFocus(key: String): Boolean {
        val req = requesterForKey(key) ?: return false
        return runCatching {
            req.requestFocus()
            true
        }.getOrDefault(false)
    }

    suspend fun requestRailKeyFocusReliable(key: String): Boolean {
        val req = requesterForKey(key) ?: return false
        return req.requestFocusReliable()
    }

    fun requestTabFocus(tab: HomeTab): Boolean {
        val primary = runCatching {
            requesterForTab(tab).requestFocus()
            true
        }.getOrDefault(false)
        if (primary) return true
        return runCatching {
            requesterForTab(HomeTab.FEATURED).requestFocus()
            true
        }.getOrDefault(false)
    }

    fun requestContentFocus(): Boolean = moveFocusToContent?.invoke() == true
}

/**
 * Left vertical TV Navigation Rail:
 * - Zero compressed horizontal text or cut letters.
 * - Utility buttons (Search, My List, Settings) use clean icon-only tiles.
 * - Category tabs stack in a non-lazy focusGroup Column so all 7 tabs are always composed
 *   and reachable via D-pad without clipping or scroll focus loss.
 */
@Composable
fun XuperSideNavigationRail(
    activeTab: HomeTab,
    onSelectTab: (HomeTab) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenMyList: () -> Unit,
    onOpenSettings: () -> Unit,
    isCompactScale: Boolean,
    initialHomeTabFocusPending: Boolean = false,
    focusFeaturedTabSignal: Int = 0,
    lastFocusedKey: String? = null,
    focusRestoreNonce: Int = 0,
    suppressPassiveFocusMemory: Boolean = false,
    focusBridge: HomeTvFocusBridge = remember { HomeTvFocusBridge() },
    onRememberFocus: (String) -> Unit = {},
    onConsumeRestoreNonce: (Int) -> Unit = {},
    onConsumeInitialHomeFocus: () -> Unit = {}
) {
    val featuredFocusRequester = remember(focusBridge) { focusBridge.requesterForTab(HomeTab.FEATURED) }
    var isFeaturedTabFocused by remember { mutableStateOf(false) }
    var lastHandledSignal by remember { mutableIntStateOf(focusFeaturedTabSignal) }
    LaunchedEffect(initialHomeTabFocusPending, focusFeaturedTabSignal) {
        val signalTriggered = focusFeaturedTabSignal > lastHandledSignal
        if (initialHomeTabFocusPending || signalTriggered) {
            lastHandledSignal = focusFeaturedTabSignal
            if (!isFeaturedTabFocused) {
                for (waitMs in listOf(0L, 16L, 35L, 60L, 100L, 160L, 240L)) {
                    if (waitMs > 0L) delay(waitMs)
                    withFrameNanos { }
                    if (isFeaturedTabFocused) break
                    runCatching { featuredFocusRequester.requestFocus() }
                    withFrameNanos { }
                    if (isFeaturedTabFocused) break
                }
            }
            if (initialHomeTabFocusPending) {
                onConsumeInitialHomeFocus()
            }
        }
    }

    LaunchedEffect(focusRestoreNonce, lastFocusedKey, activeTab) {
        if (focusRestoreNonce > 0 && lastFocusedKey?.startsWith("rail_") == true) {
            val restored = focusBridge.requestRailKeyFocusReliable(lastFocusedKey)
            if (!restored) {
                focusBridge.requesterForTab(activeTab).requestFocusReliable()
            }
            onConsumeRestoreNonce(focusRestoreNonce)
        }
    }

    val railWidth = if (isCompactScale) 172.dp else 158.dp
    val firstTabRequester = remember(focusBridge) { focusBridge.requesterForTab(HomeTab.entries.first()) }
    val seasonalPalette = LocalSeasonalPalette.current
    val railBgModifier = if (seasonalPalette.isSeasonal) {
        Modifier.background(
            Brush.verticalGradient(
                listOf(
                    CinemaVoid.copy(alpha = 0.88f),
                    CinemaVoid.copy(alpha = 0.82f),
                    CinemaVoid.copy(alpha = 0.90f)
                )
            )
        )
    } else {
        Modifier.background(CinemaVoid)
    }
    val railBorderColor = if (seasonalPalette.isSeasonal) {
        seasonalPalette.borderHighlight.copy(alpha = 0.48f)
    } else {
        CinemaBorder.copy(alpha = 0.45f)
    }

    Column(
        modifier = Modifier
            .width(railWidth)
            .fillMaxHeight()
            .then(railBgModifier)
            .border(1.dp, railBorderColor)
            .onFocusChanged { focusBridge.isRailFocused = it.hasFocus }
            .focusGroup()
            .padding(horizontal = 11.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Clean Brand Header & Independent Clock (no shared button background)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 1.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Image(
                    painter = painterResource(id = R.mipmap.ic_launcher),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(22.dp)
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Mi TV",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = " +",
                        style = MaterialTheme.typography.titleSmall,
                        color = if (seasonalPalette.isSeasonal) seasonalPalette.accentPrimary else XuperGold,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }

            CubaClockBadge(
                isMobile = false,
                modifier = Modifier.fillMaxWidth()
            )

            if (seasonalPalette.isSeasonal) {
                SeasonalHeaderBadge(
                    palette = seasonalPalette,
                    compact = true,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )
                SeasonalAccentHairline(palette = seasonalPalette)
            } else {
                HorizontalDivider(color = CinemaBorder.copy(alpha = 0.5f))
            }
        }

        // Icon-Only Utility Actions (Search, My List, Settings)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .focusGroup(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            XuperIconButton(
                icon = Icons.Filled.Search,
                contentDescription = stringResource(R.string.action_search),
                onClick = {
                    onRememberFocus("rail_btn_search")
                    onOpenSearch()
                },
                testTag = "top_search_button",
                modifier = Modifier
                    .focusRequester(focusBridge.railSearchRequester)
                    .onFocusChanged { if (it.isFocused && !suppressPassiveFocusMemory) onRememberFocus("rail_btn_search") }
                    .focusProperties {
                        up = focusBridge.railSearchRequester
                        left = focusBridge.railSearchRequester
                        right = focusBridge.railMyListRequester
                        down = firstTabRequester
                    }
            )
            XuperIconButton(
                icon = Icons.Filled.Bookmark,
                contentDescription = stringResource(R.string.action_mylist),
                onClick = {
                    onRememberFocus("rail_btn_mylist")
                    onOpenMyList()
                },
                testTag = "top_mylist_button",
                isGoldAccent = true,
                modifier = Modifier
                    .focusRequester(focusBridge.railMyListRequester)
                    .onFocusChanged { if (it.isFocused && !suppressPassiveFocusMemory) onRememberFocus("rail_btn_mylist") }
                    .focusProperties {
                        up = focusBridge.railMyListRequester
                        left = focusBridge.railSearchRequester
                        right = focusBridge.railSettingsRequester
                        down = firstTabRequester
                    }
            )
            XuperIconButton(
                icon = Icons.Filled.Settings,
                contentDescription = stringResource(R.string.action_settings),
                onClick = {
                    onRememberFocus("rail_btn_settings")
                    onOpenSettings()
                },
                testTag = "top_settings_button",
                modifier = Modifier
                    .focusRequester(focusBridge.railSettingsRequester)
                    .onFocusChanged { if (it.isFocused && !suppressPassiveFocusMemory) onRememberFocus("rail_btn_settings") }
                    .focusProperties {
                        up = focusBridge.railSettingsRequester
                        left = focusBridge.railMyListRequester
                        down = firstTabRequester
                    }
                    .onPreviewKeyEvent { keyEvent ->
                        if (keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN &&
                            keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                        ) {
                            focusBridge.requestContentFocus()
                            return@onPreviewKeyEvent true
                        }
                        false
                    }
            )
        }

        // Non-lazy Vertical Category Column so all 7 tabs fit cleanly and never drop focus
        Column(
            modifier = Modifier
                .weight(1f)
                .focusGroup(),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            val entries = HomeTab.entries
            entries.forEachIndexed { idx, tab ->
                val (label, icon) = when (tab) {
                    HomeTab.LIVE -> "TV" to Icons.Filled.LiveTv
                    HomeTab.FEATURED -> "Inicio" to Icons.Filled.AutoAwesome
                    HomeTab.MOVIES -> "Películas" to Icons.Filled.Movie
                    HomeTab.SERIES -> "Series" to Icons.Filled.Tv
                    HomeTab.KIDS -> "Kids" to Icons.Filled.ChildCare
                    HomeTab.ANIME -> "Anime" to Icons.Filled.Animation
                    HomeTab.NOVELAS -> "Novelas" to Icons.Filled.Favorite
                }
                val tabRequester = remember(focusBridge, tab) { focusBridge.requesterForTab(tab) }
                val prevRequester = remember(focusBridge, idx) {
                    if (idx == 0) focusBridge.railSearchRequester else focusBridge.requesterForTab(entries[idx - 1])
                }
                val nextRequester = remember(focusBridge, idx) {
                    if (idx == entries.lastIndex) tabRequester else focusBridge.requesterForTab(entries[idx + 1])
                }
                val tabKey = "rail_tab_${tab.name}"
                XuperTvPillButton(
                    text = label,
                    icon = icon,
                    onClick = {
                        onRememberFocus(tabKey)
                        onSelectTab(tab)
                    },
                    isSelected = activeTab == tab,
                    isGoldAccent = tab == HomeTab.LIVE,
                    fontSize = 13.sp,
                    horizontalArrangement = Arrangement.Start,
                    testTag = "nav_tab_${tab.name.lowercase()}",
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    minHeight = 36.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(tabRequester)
                        .onFocusChanged { state ->
                            if (state.isFocused && !suppressPassiveFocusMemory) {
                                onRememberFocus(tabKey)
                            }
                            if (tab == HomeTab.FEATURED) {
                                isFeaturedTabFocused = state.isFocused
                            }
                        }
                        .focusProperties {
                            up = prevRequester
                            down = nextRequester
                            left = tabRequester
                        }
                        .onPreviewKeyEvent { keyEvent ->
                            if (keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN &&
                                keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                            ) {
                                focusBridge.requestContentFocus()
                                return@onPreviewKeyEvent true
                            }
                            false
                        }
                )
            }
        }
    }
}

@Composable
fun XuperMobileTopBar(
    activeTab: HomeTab,
    activeDownloadCount: Int = 0,
    onSelectTab: (HomeTab) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenMyList: () -> Unit,
    onOpenDownloads: () -> Unit = {},
    onOpenSettings: () -> Unit
) {
    val seasonalPalette = LocalSeasonalPalette.current
    val topBarBg = if (seasonalPalette.isSeasonal) {
        Brush.verticalGradient(listOf(CinemaVoid.copy(alpha = 0.86f), CinemaBackground.copy(alpha = 0.56f)))
    } else {
        Brush.verticalGradient(listOf(CinemaVoid, CinemaBackground))
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(topBarBg)
            .padding(top = 10.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.mipmap.ic_launcher),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(26.dp)
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Mi TV",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = " +",
                            style = MaterialTheme.typography.titleMedium,
                            color = if (seasonalPalette.isSeasonal) seasonalPalette.accentPrimary else XuperGold,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CubaClockBadge(isMobile = true)
                    if (seasonalPalette.isSeasonal) {
                        SeasonalHeaderBadge(
                            palette = seasonalPalette,
                            compact = true
                        )
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                XuperIconButton(
                    icon = Icons.Filled.Search,
                    contentDescription = stringResource(R.string.action_search),
                    onClick = onOpenSearch,
                    testTag = "top_search_button"
                )
                Box {
                    XuperIconButton(
                        icon = Icons.Filled.Download,
                        contentDescription = stringResource(R.string.action_downloads),
                        onClick = onOpenDownloads,
                        isSelected = activeDownloadCount > 0,
                        isGoldAccent = activeDownloadCount > 0,
                        testTag = "top_downloads_button"
                    )
                    if (activeDownloadCount > 0) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(XuperCrimsonBright),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = activeDownloadCount.coerceAtMost(9).toString(),
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                        }
                    }
                }
                XuperIconButton(
                    icon = Icons.Filled.Bookmark,
                    contentDescription = stringResource(R.string.action_mylist),
                    onClick = onOpenMyList,
                    isGoldAccent = true,
                    testTag = "top_mylist_button"
                )
                XuperIconButton(
                    icon = Icons.Filled.Settings,
                    contentDescription = stringResource(R.string.action_settings),
                    onClick = onOpenSettings,
                    testTag = "top_settings_button"
                )
            }
        }

        val mobileTabs = listOf(
            HomeTab.FEATURED,
            HomeTab.MOVIES,
            HomeTab.SERIES,
            HomeTab.KIDS,
            HomeTab.ANIME,
            HomeTab.NOVELAS,
            HomeTab.LIVE
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(mobileTabs) { tab ->
                val (label, icon) = when (tab) {
                    HomeTab.LIVE -> "TV Vivo" to Icons.Filled.LiveTv
                    HomeTab.FEATURED -> "Inicio" to Icons.Filled.AutoAwesome
                    HomeTab.MOVIES -> "Películas" to Icons.Filled.Movie
                    HomeTab.SERIES -> "Series" to Icons.Filled.Tv
                    HomeTab.KIDS -> "Kids" to Icons.Filled.ChildCare
                    HomeTab.ANIME -> "Anime" to Icons.Filled.Animation
                    HomeTab.NOVELAS -> "Novelas" to Icons.Filled.Favorite
                }
                XuperTvPillButton(
                    text = label,
                    icon = icon,
                    onClick = { onSelectTab(tab) },
                    isSelected = activeTab == tab,
                    isGoldAccent = tab == HomeTab.LIVE,
                    fontSize = 12.5.sp,
                    testTag = "nav_tab_${tab.name.lowercase()}",
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }
        if (seasonalPalette.isSeasonal) {
            SeasonalAccentHairline(palette = seasonalPalette)
        } else {
            HorizontalDivider(color = CinemaBorder.copy(alpha = 0.45f))
        }
    }
}

@Composable
fun XuperMobileBottomNavBar(
    activeTab: HomeTab,
    onSelectTab: (HomeTab) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val seasonalPalette = LocalSeasonalPalette.current
    Column(modifier = Modifier.fillMaxWidth()) {
        if (seasonalPalette.isSeasonal) {
            SeasonalAccentHairline(palette = seasonalPalette)
        }
    NavigationBar(
        containerColor = if (seasonalPalette.isSeasonal) CinemaVoid.copy(alpha = 0.90f) else CinemaVoid,
        contentColor = TextPrimary,
        tonalElevation = 0.dp
    ) {
        NavigationBarItem(
            selected = activeTab != HomeTab.LIVE,
            onClick = { onSelectTab(HomeTab.FEATURED) },
            icon = { Icon(Icons.Filled.Home, contentDescription = "Inicio") },
            label = { Text("Inicio", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            modifier = Modifier.testTag("bottom_nav_home"),
            colors = NavigationBarItemDefaults.colors(
                selectedIconColor = XuperCrimsonBright,
                selectedTextColor = TextPrimary,
                indicatorColor = XuperCrimson.copy(alpha = 0.25f),
                unselectedIconColor = TextSecondary,
                unselectedTextColor = TextSecondary
            )
        )
        NavigationBarItem(
            selected = activeTab == HomeTab.LIVE,
            onClick = { onSelectTab(HomeTab.LIVE) },
            icon = { Icon(Icons.Filled.LiveTv, contentDescription = "TV") },
            label = { Text("TV Vivo", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            modifier = Modifier.testTag("bottom_nav_live"),
            colors = NavigationBarItemDefaults.colors(
                selectedIconColor = XuperGold,
                selectedTextColor = XuperGold,
                indicatorColor = XuperGold.copy(alpha = 0.18f),
                unselectedIconColor = TextSecondary,
                unselectedTextColor = TextSecondary
            )
        )
        NavigationBarItem(
            selected = false,
            onClick = onOpenSearch,
            icon = { Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.action_search)) },
            label = { Text(stringResource(R.string.action_search), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            modifier = Modifier.testTag("bottom_nav_search"),
            colors = NavigationBarItemDefaults.colors(
                unselectedIconColor = TextSecondary,
                unselectedTextColor = TextSecondary
            )
        )
        NavigationBarItem(
            selected = false,
            onClick = onOpenSettings,
            icon = { Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.action_settings)) },
            label = { Text(stringResource(R.string.action_settings), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            modifier = Modifier.testTag("bottom_nav_settings"),
            colors = NavigationBarItemDefaults.colors(
                unselectedIconColor = TextSecondary,
                unselectedTextColor = TextSecondary
            )
        )
    }
    }
}

private fun formatClock(): String = CubaTimeUtils.formatCubaClock12h()
