package cu.mitvplus.raat.ui.screens

import android.graphics.Bitmap
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import cu.mitvplus.raat.BuildConfig
import cu.mitvplus.raat.R
import cu.mitvplus.raat.data.WatchHistoryHelper
import cu.mitvplus.raat.data.model.CatalogLoadState
import cu.mitvplus.raat.data.model.CatalogRail
import cu.mitvplus.raat.data.model.FavoriteSortOrder
import cu.mitvplus.raat.data.model.HomeTab
import cu.mitvplus.raat.data.model.LiveChannel
import cu.mitvplus.raat.data.model.M3uAddonSource
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.MediaKind
import cu.mitvplus.raat.data.model.WatchHistoryEntry
import cu.mitvplus.raat.ui.components.XuperIconButton
import cu.mitvplus.raat.ui.components.XuperPosterCard
import cu.mitvplus.raat.ui.components.XuperTvPillButton
import cu.mitvplus.raat.ui.components.requestFocusReliable
import cu.mitvplus.raat.ui.components.tvHandleBackPress
import cu.mitvplus.raat.ui.components.tvSafeDirectionalFocus
import cu.mitvplus.raat.ui.theme.CinemaBackground
import cu.mitvplus.raat.ui.theme.CinemaBorder
import cu.mitvplus.raat.ui.theme.CinemaScrimDark
import cu.mitvplus.raat.ui.theme.CinemaScrimDeep
import cu.mitvplus.raat.ui.theme.CinemaSurface
import cu.mitvplus.raat.ui.theme.CinemaSurfaceElevated
import cu.mitvplus.raat.ui.theme.CinemaSurfaceHigh
import cu.mitvplus.raat.ui.theme.CinemaVoid
import cu.mitvplus.raat.ui.theme.FocusRingWhite
import cu.mitvplus.raat.ui.theme.LiveEmerald
import cu.mitvplus.raat.ui.theme.LocalSeasonalPalette
import cu.mitvplus.raat.ui.theme.StatusAmber
import cu.mitvplus.raat.ui.theme.TextPrimary
import cu.mitvplus.raat.ui.theme.TextSecondary
import cu.mitvplus.raat.ui.theme.XuperCrimson
import cu.mitvplus.raat.ui.theme.XuperCrimsonBright
import cu.mitvplus.raat.ui.theme.XuperCrimsonDark
import cu.mitvplus.raat.ui.theme.XuperGold
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun VodCategoryHomeContent(
    tab: HomeTab,
    catalogState: CatalogLoadState,
    rails: List<CatalogRail>,
    watchHistory: Map<String, WatchHistoryEntry>,
    allVodItems: List<MediaItem>,
    novedadesItems: List<MediaItem> = emptyList(),
    isCompactScale: Boolean,
    listState: LazyListState = rememberLazyListState(),
    rowListStates: MutableMap<String, LazyListState> = remember { mutableMapOf() },
    lastFocusedKey: String? = null,
    focusRestoreNonce: Int = 0,
    shouldAutoFocusEntry: Boolean = false,
    focusBridge: HomeTvFocusBridge? = null,
    onConsumeRestoreNonce: (Int) -> Unit = {},
    onConsumeInitialAutoFocus: () -> Unit = {},
    onRememberFocus: (String) -> Unit = {},
    onRetryCatalog: () -> Unit,
    onOpenDetail: (MediaItem) -> Unit,
    onPlayImmediate: (MediaItem) -> Unit,
    onExploreSection: (HomeTab, String?) -> Unit,
    onFocusVodItem: (MediaItem) -> Unit = {},
    onRemoveContinueWatching: (MediaItem) -> Unit = {}
) {
    val isMobile = BuildConfig.IS_MOBILE
    val coroutineScope = rememberCoroutineScope()
    val sidePad = when {
        isMobile -> 16.dp
        isCompactScale -> 28.dp
        else -> 20.dp
    }
    val cardWidth = when {
        isMobile -> 124.dp
        isCompactScale -> 162.dp
        else -> 146.dp
    }
    val focusRequesters = remember(tab) { mutableMapOf<String, FocusRequester>() }
    val retryFocusRequester = remember(tab) { FocusRequester() }
    fun requesterFor(key: String): FocusRequester =
        focusRequesters.getOrPut(key) { FocusRequester() }
    fun rowStateFor(key: String): LazyListState =
        rowListStates.getOrPut(key) { LazyListState() }

    val historyDisplayItems = remember(tab, watchHistory, allVodItems) {
        if (tab != HomeTab.FEATURED) return@remember emptyList()
        val byId = allVodItems.associateBy { it.id }
        WatchHistoryHelper.continueWatchingEntries(watchHistory).mapNotNull { entry ->
            val matched = byId[entry.mediaId]
            val resolvedItem = if (matched != null) {
                val epSummary = if (entry.episodeId != null) {
                    val baseEp = cu.mitvplus.raat.data.M3uAndCatalogParser.cleanEpisodeTitle(
                        rawEpisodeTitle = entry.episodeTitle,
                        seriesTitle = matched.title,
                        episodeNumber = entry.episodeNumber
                    )
                    if (baseEp.isNotEmpty() && !baseEp.equals("Episodio ${entry.episodeNumber}", ignoreCase = true)) {
                        "T${entry.seasonNumber} · E${entry.episodeNumber} · $baseEp"
                    } else {
                        "T${entry.seasonNumber} · E${entry.episodeNumber}"
                    }
                } else {
                    matched.synopsis
                }
                matched.copy(
                    synopsis = epSummary,
                    portalType = if (entry.episodeId != null) "teleplay" else matched.portalType
                )
            } else {
                WatchHistoryHelper.toMediaItem(entry)
            }
            resolvedItem?.let { item ->
                val progress = if (entry.durationMs > 0L) {
                    (entry.positionMs.toFloat() / entry.durationMs.toFloat()).coerceIn(0.03f, 1f)
                } else {
                    0.05f
                }
                val epBadge = when {
                    item.isYouTubeLive -> "YT VIVO"
                    item.isYouTube -> "YouTube"
                    entry.episodeId != null -> "T${entry.seasonNumber}·E${entry.episodeNumber}"
                    else -> null
                }
                Triple(item, progress, epBadge)
            }
        }
    }

    val bannerCount = if (catalogState is CatalogLoadState.Loading || catalogState is CatalogLoadState.Error) 1 else 0
    val hasHistoryRow = tab == HomeTab.FEATURED && historyDisplayItems.isNotEmpty()
    val historyOffset = if (hasHistoryRow) 1 else 0
    val hasNovedadesRow = tab == HomeTab.FEATURED && novedadesItems.isNotEmpty()
    val novedadesOffset = if (hasNovedadesRow) 1 else 0

    var lastContentFocusKey by remember(tab) {
        mutableStateOf(lastFocusedKey?.takeUnless { it.startsWith("rail_") })
    }
    LaunchedEffect(lastFocusedKey, tab) {
        if (!lastFocusedKey.isNullOrBlank() && !lastFocusedKey.startsWith("rail_")) {
            lastContentFocusKey = lastFocusedKey
        }
    }

    var activeHistoryDeleteId by remember(tab) { mutableStateOf<String?>(null) }
    var pendingFocusHistoryDeleteId by remember(tab) { mutableStateOf<String?>(null) }
    LaunchedEffect(historyDisplayItems) {
        if (activeHistoryDeleteId != null && historyDisplayItems.none { it.first.id == activeHistoryDeleteId }) {
            activeHistoryDeleteId = null
        }
        if (pendingFocusHistoryDeleteId != null && historyDisplayItems.none { it.first.id == pendingFocusHistoryDeleteId }) {
            pendingFocusHistoryDeleteId = null
        }
    }

    fun requestExistingFocus(key: String): Boolean {
        val req = focusRequesters[key] ?: return false
        return runCatching {
            req.requestFocus()
            true
        }.getOrDefault(false)
    }

    fun focusHistoryIndex(targetIdx: Int): Boolean {
        if (!hasHistoryRow) return false
        val historyRowState = rowStateFor("history_${tab.name}")
        val coercedIdx = targetIdx.coerceIn(0, historyDisplayItems.lastIndex)
        val targetKey = "home_history_${tab.name}_${historyDisplayItems[coercedIdx].first.id}"
        val visibleInfo = historyRowState.layoutInfo.visibleItemsInfo
            .firstOrNull { it.index == coercedIdx }
        if (visibleInfo != null && visibleInfo.offset >= 0 && requestExistingFocus(targetKey)) {
            return true
        }
        coroutineScope.launch {
            runCatching { listState.scrollToItem(bannerCount) }
            runCatching { historyRowState.scrollToItem(coercedIdx) }
            withFrameNanos { }
            requesterFor(targetKey).requestFocusReliable(maxAttempts = 6)
        }
        return true
    }

    fun focusHistoryCard(preferredCol: Int): Boolean {
        if (!hasHistoryRow) return false
        val historyRowState = rowStateFor("history_${tab.name}")
        val visStart = historyRowState.firstVisibleItemIndex.coerceIn(0, historyDisplayItems.lastIndex)
        val targetIdx = (visStart + preferredCol).coerceIn(0, historyDisplayItems.lastIndex)
        return focusHistoryIndex(targetIdx)
    }

    fun focusNovedadesIndex(targetIdx: Int): Boolean {
        if (!hasNovedadesRow) return false
        val novedadesRowState = rowStateFor("novedades_${tab.name}")
        val coercedIdx = targetIdx.coerceIn(0, novedadesItems.lastIndex)
        val targetKey = "home_novedades_${tab.name}_${novedadesItems[coercedIdx].id}"
        val visibleInfo = novedadesRowState.layoutInfo.visibleItemsInfo
            .firstOrNull { it.index == coercedIdx }
        if (visibleInfo != null && visibleInfo.offset >= 0 && requestExistingFocus(targetKey)) {
            return true
        }
        coroutineScope.launch {
            runCatching { listState.scrollToItem(bannerCount + historyOffset) }
            runCatching { novedadesRowState.scrollToItem(coercedIdx) }
            withFrameNanos { }
            requesterFor(targetKey).requestFocusReliable(maxAttempts = 6)
        }
        return true
    }

    fun focusNovedadesCard(preferredCol: Int): Boolean {
        if (!hasNovedadesRow) return false
        val novedadesRowState = rowStateFor("novedades_${tab.name}")
        val visStart = novedadesRowState.firstVisibleItemIndex.coerceIn(0, novedadesItems.lastIndex)
        val targetIdx = (visStart + preferredCol).coerceIn(0, novedadesItems.lastIndex)
        return focusNovedadesIndex(targetIdx)
    }

    fun focusVodRailCard(targetRailIdx: Int, preferredCol: Int): Boolean {
        if (targetRailIdx !in rails.indices) return false
        val targetRail = rails[targetRailIdx]
        val preview = targetRail.items
        if (preview.isEmpty()) return false
        val targetRowState = rowStateFor("rail_${tab.name}_${targetRail.title}")
        val visStart = targetRowState.firstVisibleItemIndex.coerceIn(0, preview.lastIndex)
        val targetIdx = (visStart + preferredCol).coerceIn(0, preview.lastIndex)
        val targetKey = "home_rail_${tab.name}_${targetRail.title}_${preview[targetIdx].id}"
        if (requestExistingFocus(targetKey)) return true
        coroutineScope.launch {
            runCatching { listState.scrollToItem(bannerCount + historyOffset + novedadesOffset + targetRailIdx) }
            withFrameNanos { }
            val visibleRowItems = targetRowState.layoutInfo.visibleItemsInfo
            val targetItemKey = "${targetRail.title}_${preview[targetIdx].id}"
            if (visibleRowItems.none { it.key == targetItemKey }) {
                runCatching { targetRowState.scrollToItem(targetIdx) }
                withFrameNanos { }
            }
            requesterFor(targetKey).requestFocusReliable(maxAttempts = 6)
        }
        return true
    }

    fun performRemoveHistory(idx: Int, item: MediaItem) {
        activeHistoryDeleteId = null
        pendingFocusHistoryDeleteId = null
        val nextFallbackId = when {
            historyDisplayItems.size <= 1 -> null
            idx < historyDisplayItems.lastIndex -> historyDisplayItems[idx + 1].first.id
            else -> historyDisplayItems[idx - 1].first.id
        }
        onRemoveContinueWatching(item)
        if (!isMobile) {
            coroutineScope.launch {
                withFrameNanos { }
                withFrameNanos { }
                if (nextFallbackId != null) {
                    val nextKey = "home_history_${tab.name}_$nextFallbackId"
                    if (!requesterFor(nextKey).requestFocusReliable(maxAttempts = 6)) {
                        focusBridge?.requestTabFocus(tab)
                    }
                } else {
                    when {
                        hasNovedadesRow -> focusNovedadesCard(0)
                        rails.isNotEmpty() -> focusVodRailCard(0, 0)
                        else -> focusBridge?.requestTabFocus(tab)
                    }
                }
            }
        }
    }

    suspend fun scrollAndFocusRememberedKey(targetKey: String): Boolean {
        when {
            targetKey.startsWith("home_history_${tab.name}_") -> {
                val targetId = targetKey.removePrefix("home_history_${tab.name}_")
                runCatching { listState.scrollToItem(bannerCount) }
                historyDisplayItems.indexOfFirst { it.first.id == targetId }
                    .takeIf { it >= 0 }
                    ?.let { idx -> runCatching { rowStateFor("history_${tab.name}").scrollToItem(idx) } }
                withFrameNanos { }
            }
            targetKey.startsWith("home_novedades_${tab.name}_") -> {
                val targetId = targetKey.removePrefix("home_novedades_${tab.name}_")
                runCatching { listState.scrollToItem(bannerCount + historyOffset) }
                novedadesItems.indexOfFirst { it.id == targetId }
                    .takeIf { it >= 0 }
                    ?.let { idx -> runCatching { rowStateFor("novedades_${tab.name}").scrollToItem(idx) } }
                withFrameNanos { }
            }
            targetKey.startsWith("home_rail_${tab.name}_") -> {
                val rest = targetKey.removePrefix("home_rail_${tab.name}_")
                val railIdx = rails.indexOfFirst { rest.startsWith("${it.title}_") }
                if (railIdx >= 0) {
                    val rail = rails[railIdx]
                    val targetId = rest.removePrefix("${rail.title}_")
                    runCatching { listState.scrollToItem(bannerCount + historyOffset + novedadesOffset + railIdx) }
                    withFrameNanos { }
                    val itemIdx = rail.items.indexOfFirst { it.id == targetId }
                    if (itemIdx >= 0) {
                        runCatching { rowStateFor("rail_${tab.name}_${rail.title}").scrollToItem(itemIdx) }
                        withFrameNanos { }
                    }
                }
            }
            targetKey.startsWith("home_seemore_${tab.name}_") -> {
                val railTitle = targetKey.removePrefix("home_seemore_${tab.name}_")
                val railIdx = rails.indexOfFirst { it.title == railTitle }
                if (railIdx >= 0) {
                    runCatching { listState.scrollToItem(bannerCount + historyOffset + novedadesOffset + railIdx) }
                    withFrameNanos { }
                }
            }
        }
        return requesterFor(targetKey).requestFocusReliable(maxAttempts = 6)
    }

    LaunchedEffect(focusRestoreNonce, tab) {
        if (!isMobile && focusRestoreNonce > 0) {
            if (lastFocusedKey?.startsWith("rail_") == true) {
                return@LaunchedEffect
            }
            withFrameNanos { }
            val restoreKey = lastFocusedKey?.takeUnless { it.startsWith("rail_") } ?: lastContentFocusKey
            val restored = if (!restoreKey.isNullOrBlank()) {
                scrollAndFocusRememberedKey(restoreKey)
            } else {
                false
            }
            if (!restored) {
                if (focusBridge?.requestContentFocus() != true) {
                    focusBridge?.requestTabFocus(tab)
                }
            }
            onConsumeRestoreNonce(focusRestoreNonce)
        } else if (focusRestoreNonce > 0) {
            onConsumeRestoreNonce(focusRestoreNonce)
        }
    }

    // Deterministic entry focus when moving DPAD_RIGHT from the left navigation rail
    DisposableEffect(focusBridge, tab, historyDisplayItems, novedadesItems, rails, catalogState, lastFocusedKey, lastContentFocusKey) {
        val bridge = focusBridge
        val handler: () -> Boolean = handler@{
            val rememberedContentKey = lastFocusedKey?.takeUnless { it.startsWith("rail_") } ?: lastContentFocusKey
            // 1. On Inicio, if at top and "Continuar viendo" exists (and user wasn't focused on a lower rail), focus first history card
            if (tab == HomeTab.FEATURED &&
                hasHistoryRow &&
                listState.firstVisibleItemIndex <= 1 &&
                (rememberedContentKey.isNullOrBlank() || rememberedContentKey.startsWith("home_history_"))
            ) {
                return@handler focusHistoryCard(0)
            }
            // 1b. On Inicio, if at top and "Novedades" exists (when no history row, or user was focused on Novedades), focus first Novedades card
            if (tab == HomeTab.FEATURED &&
                hasNovedadesRow &&
                listState.firstVisibleItemIndex <= (bannerCount + historyOffset) &&
                (rememberedContentKey.isNullOrBlank() || rememberedContentKey.startsWith("home_novedades_"))
            ) {
                return@handler focusNovedadesCard(0)
            }
            // 2. If a previously focused card/button on this tab is remembered, restore & scroll to it cleanly
            if (!rememberedContentKey.isNullOrBlank()) {
                if (requestExistingFocus(rememberedContentKey)) return@handler true
                coroutineScope.launch {
                    if (!scrollAndFocusRememberedKey(rememberedContentKey)) {
                        val visibleRailIdx = (listState.firstVisibleItemIndex - bannerCount - historyOffset - novedadesOffset)
                            .coerceIn(0, (rails.lastIndex).coerceAtLeast(0))
                        if (!focusVodRailCard(visibleRailIdx, 0)) {
                            focusBridge?.requestTabFocus(tab)
                        }
                    }
                }
                return@handler true
            }
            // 3. Otherwise focus the currently visible rail (or first rail's first card)
            val firstNonEmptyIdx = rails.indexOfFirst { it.items.isNotEmpty() }
            if (firstNonEmptyIdx >= 0) {
                val visibleRailIdx = (listState.firstVisibleItemIndex - bannerCount - historyOffset - novedadesOffset)
                    .coerceIn(firstNonEmptyIdx, rails.lastIndex)
                val targetRailIdx = if (rails[visibleRailIdx].items.isNotEmpty()) visibleRailIdx else firstNonEmptyIdx
                return@handler focusVodRailCard(targetRailIdx, 0)
            }
            // 4. Error retry button fallback
            if (catalogState is CatalogLoadState.Error) {
                return@handler runCatching {
                    retryFocusRequester.requestFocus()
                    true
                }.getOrDefault(false)
            }
            false
        }
        if (bridge != null) {
            bridge.moveFocusToContent = handler
        }
        onDispose {
            if (bridge != null && bridge.moveFocusToContent === handler) {
                bridge.moveFocusToContent = null
            }
        }
    }

    // Initial TV focus belongs on "Inicio" in XuperSideNavigationRail; do not consume it early here.

    val visibleRowKeys by remember(listState) {
        derivedStateOf {
            listState.layoutInfo.visibleItemsInfo.mapTo(HashSet<Any>()) { it.key }
        }
    }
    val isOuterScrollSettled by remember(listState) {
        derivedStateOf { !listState.isScrollInProgress }
    }

    val prefetchContext = LocalContext.current
    LaunchedEffect(tab, novedadesItems, rails, listState.firstVisibleItemIndex, isOuterScrollSettled) {
        if (!isOuterScrollSettled || (rails.isEmpty() && novedadesItems.isEmpty())) return@LaunchedEffect
        delay(120L)
        val loader = coil.Coil.imageLoader(prefetchContext)
        val isTv = !BuildConfig.IS_MOBILE
        val reqW = if (isTv) 210 else 280
        val reqH = if (isTv) 310 else 412
        val startRailIdx = (listState.firstVisibleItemIndex - historyOffset - novedadesOffset - bannerCount).coerceAtLeast(0)
        val upcomingUrls = buildList {
            if (tab == HomeTab.FEATURED && listState.firstVisibleItemIndex <= bannerCount + historyOffset + 1) {
                for (item in novedadesItems.take(8)) {
                    val u = item.posterUrl.ifBlank { item.backdropUrl }
                    if (u.startsWith("http", ignoreCase = true)) add(u)
                }
            }
            if (rails.isNotEmpty()) {
                for (rIdx in startRailIdx..(startRailIdx + 2).coerceAtMost(rails.lastIndex)) {
                    for (item in rails[rIdx].items.take(8)) {
                        val u = item.posterUrl.ifBlank { item.backdropUrl }
                        if (u.startsWith("http", ignoreCase = true)) add(u)
                    }
                }
            }
        }.distinct().take(18)
        for (url in upcomingUrls) {
            loader.enqueue(
                coil.request.ImageRequest.Builder(prefetchContext)
                    .data(url)
                    .size(reqW, reqH)
                    .scale(coil.size.Scale.FILL)
                    .precision(coil.size.Precision.INEXACT)
                    .bitmapConfig(Bitmap.Config.RGB_565)
                    .allowHardware(true)
                    .build()
            )
        }
    }

    val isSeasonal = LocalSeasonalPalette.current.isSeasonal
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .background(if (isSeasonal) Color.Transparent else CinemaBackground)
            .focusGroup()
            .testTag("vod_home_list"),
        contentPadding = PaddingValues(top = 18.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp)
    ) {
        if (catalogState is CatalogLoadState.Loading) {
            item(key = "catalog_loading_spinner", contentType = "spinner") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(28.dp),
                        color = XuperCrimsonBright,
                        strokeWidth = 3.dp
                    )
                }
            }
        } else if (catalogState is CatalogLoadState.Error) {
            item(key = "catalog_status", contentType = "error") {
                CatalogErrorBanner(
                    message = catalogState.message,
                    onRetry = onRetryCatalog,
                    retryButtonModifier = Modifier
                        .focusRequester(retryFocusRequester)
                        .onPreviewKeyEvent { keyEvent ->
                            if (!isMobile &&
                                keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN &&
                                keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                            ) {
                                focusBridge?.requestTabFocus(tab)
                                return@onPreviewKeyEvent true
                            }
                            false
                        },
                    modifier = Modifier.padding(horizontal = sidePad)
                )
            }
        }

        if (tab == HomeTab.FEATURED && historyDisplayItems.isNotEmpty()) {
            item(key = "continue_watching_rail", contentType = "continue_watching") {
                val historyRowState = rowStateFor("history_${tab.name}")
                val isHistoryRowVisible = "continue_watching_rail" in visibleRowKeys
                val visibleHistoryKeys by remember(historyRowState) {
                    derivedStateOf {
                        historyRowState.layoutInfo.visibleItemsInfo.mapTo(HashSet<Any>()) { it.key }
                    }
                }
                val isHistoryRowSettled by remember(historyRowState) {
                    derivedStateOf { !historyRowState.isScrollInProgress }
                }
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = sidePad),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = "Continuar viendo",
                                style = MaterialTheme.typography.headlineSmall,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(XuperCrimsonDark.copy(alpha = 0.7f))
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "${historyDisplayItems.size}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = XuperGold
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    LazyRow(
                        state = historyRowState,
                        modifier = Modifier.focusGroup(),
                        contentPadding = PaddingValues(horizontal = sidePad),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        itemsIndexed(
                            items = historyDisplayItems,
                            key = { _, entry -> "history_${entry.first.id}" },
                            contentType = { _, _ -> "poster_card" }
                        ) { idx, (item, progress, _) ->
                            val focusKey = "home_history_${tab.name}_${item.id}"
                            val delKey = "home_history_del_${tab.name}_${item.id}"
                            val showDeleteButton = isMobile || activeHistoryDeleteId == item.id
                            Box(modifier = Modifier.width(cardWidth)) {
                                XuperPosterCard(
                                    item = item,
                                    onClick = {
                                        onRememberFocus(focusKey)
                                        onPlayImmediate(item)
                                    },
                                    width = cardWidth,
                                    aspectRatio = 0.68f,
                                    progressFraction = progress,
                                    showTopLeftBadge = false,
                                    isVisibleInViewport = isHistoryRowVisible && ("history_${item.id}" in visibleHistoryKeys),
                                    isScrollSettled = isOuterScrollSettled && isHistoryRowSettled,
                                    testTag = "history_card_${item.id}",
                                    modifier = Modifier
                                        .focusRequester(requesterFor(focusKey))
                                        .onFocusChanged {
                                            if (it.isFocused) {
                                                if (activeHistoryDeleteId != null && activeHistoryDeleteId != item.id) {
                                                    activeHistoryDeleteId = null
                                                    pendingFocusHistoryDeleteId = null
                                                }
                                                onRememberFocus(focusKey)
                                                onFocusVodItem(item)
                                            }
                                        }
                                        .onPreviewKeyEvent { keyEvent ->
                                            if (!isMobile && keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                                when (keyEvent.nativeKeyEvent.keyCode) {
                                                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                        if (idx == 0) {
                                                            focusBridge?.requestTabFocus(tab)
                                                        } else {
                                                            focusHistoryIndex(idx - 1)
                                                        }
                                                        return@onPreviewKeyEvent true
                                                    }
                                                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                                        if (idx < historyDisplayItems.lastIndex) {
                                                            focusHistoryIndex(idx + 1)
                                                        }
                                                        return@onPreviewKeyEvent true
                                                    }
                                                    KeyEvent.KEYCODE_DPAD_UP -> {
                                                        activeHistoryDeleteId = item.id
                                                        pendingFocusHistoryDeleteId = item.id
                                                        return@onPreviewKeyEvent true
                                                    }
                                                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                        activeHistoryDeleteId = null
                                                        pendingFocusHistoryDeleteId = null
                                                        val visualCol = (idx - historyRowState.firstVisibleItemIndex).coerceAtLeast(0)
                                                        when {
                                                            hasNovedadesRow -> focusNovedadesCard(visualCol)
                                                            rails.isNotEmpty() -> focusVodRailCard(0, visualCol)
                                                        }
                                                        return@onPreviewKeyEvent true
                                                    }
                                                }
                                            }
                                            false
                                        }
                                )
                                if (showDeleteButton) {
                                    var isDeleteFocused by remember(item.id) { mutableStateOf(false) }
                                    val removeDesc = stringResource(R.string.history_remove_card, item.title)
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .zIndex(5f)
                                            .size(48.dp)
                                            .testTag("history_delete_${item.id}")
                                            .then(
                                                if (!isMobile) {
                                                    Modifier
                                                        .focusRequester(requesterFor(delKey))
                                                        .onFocusChanged { focusState ->
                                                            isDeleteFocused = focusState.isFocused
                                                        }
                                                        .onPreviewKeyEvent { keyEvent ->
                                                            if (keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                                                when (keyEvent.nativeKeyEvent.keyCode) {
                                                                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                                        activeHistoryDeleteId = null
                                                                        pendingFocusHistoryDeleteId = null
                                                                        if (!requestExistingFocus(focusKey)) {
                                                                            focusHistoryIndex(idx)
                                                                        }
                                                                        return@onPreviewKeyEvent true
                                                                    }
                                                                    KeyEvent.KEYCODE_DPAD_UP -> {
                                                                        if (catalogState is CatalogLoadState.Error) {
                                                                            activeHistoryDeleteId = null
                                                                            pendingFocusHistoryDeleteId = null
                                                                            runCatching { retryFocusRequester.requestFocus() }
                                                                        }
                                                                        return@onPreviewKeyEvent true
                                                                    }
                                                                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                                        activeHistoryDeleteId = null
                                                                        pendingFocusHistoryDeleteId = null
                                                                        if (idx == 0) {
                                                                            focusBridge?.requestTabFocus(tab)
                                                                        } else {
                                                                            focusHistoryIndex(idx - 1)
                                                                        }
                                                                        return@onPreviewKeyEvent true
                                                                    }
                                                                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                                                        activeHistoryDeleteId = null
                                                                        pendingFocusHistoryDeleteId = null
                                                                        if (idx < historyDisplayItems.lastIndex) {
                                                                            focusHistoryIndex(idx + 1)
                                                                        }
                                                                        return@onPreviewKeyEvent true
                                                                    }
                                                                    KeyEvent.KEYCODE_BACK,
                                                                    KeyEvent.KEYCODE_ESCAPE -> {
                                                                        activeHistoryDeleteId = null
                                                                        pendingFocusHistoryDeleteId = null
                                                                        if (!requestExistingFocus(focusKey)) {
                                                                            focusHistoryIndex(idx)
                                                                        }
                                                                        return@onPreviewKeyEvent true
                                                                    }
                                                                }
                                                            }
                                                            false
                                                        }
                                                } else {
                                                    Modifier
                                                }
                                            )
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null,
                                                onClickLabel = removeDesc,
                                                onClick = { performRemoveHistory(idx, item) }
                                            ),
                                        contentAlignment = Alignment.TopEnd
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .padding(top = 6.dp, end = 6.dp)
                                                .size(if (isMobile) 28.dp else 32.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (isDeleteFocused) {
                                                        XuperCrimsonBright
                                                    } else {
                                                        CinemaScrimDeep.copy(alpha = 0.9f)
                                                    }
                                                )
                                                .border(
                                                    width = if (isDeleteFocused) 2.5.dp else 1.dp,
                                                    color = if (isDeleteFocused) {
                                                        FocusRingWhite
                                                    } else {
                                                        XuperGold.copy(alpha = 0.75f)
                                                    },
                                                    shape = CircleShape
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Delete,
                                                contentDescription = removeDesc,
                                                tint = TextPrimary,
                                                modifier = Modifier.size(if (isMobile) 16.dp else 18.dp)
                                            )
                                        }
                                    }
                                    if (!isMobile && pendingFocusHistoryDeleteId == item.id) {
                                        LaunchedEffect(item.id, pendingFocusHistoryDeleteId) {
                                            if (pendingFocusHistoryDeleteId == item.id) {
                                                withFrameNanos { }
                                                requesterFor(delKey).requestFocusReliable(maxAttempts = 6)
                                                pendingFocusHistoryDeleteId = null
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (tab == HomeTab.FEATURED && novedadesItems.isNotEmpty()) {
            item(key = "novedades_rail", contentType = "novedades") {
                val novedadesRowState = rowStateFor("novedades_${tab.name}")
                val isNovedadesRowVisible = "novedades_rail" in visibleRowKeys
                val visibleNovedadesKeys by remember(novedadesRowState) {
                    derivedStateOf {
                        novedadesRowState.layoutInfo.visibleItemsInfo.mapTo(HashSet<Any>()) { it.key }
                    }
                }
                val isNovedadesRowSettled by remember(novedadesRowState) {
                    derivedStateOf { !novedadesRowState.isScrollInProgress }
                }
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = sidePad),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = "Novedades",
                                style = MaterialTheme.typography.headlineSmall,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(XuperCrimsonDark.copy(alpha = 0.7f))
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "${novedadesItems.size}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = XuperGold
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    LazyRow(
                        state = novedadesRowState,
                        modifier = Modifier
                            .focusGroup()
                            .testTag("novedades_rail_row"),
                        contentPadding = PaddingValues(horizontal = sidePad),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        itemsIndexed(
                            items = novedadesItems,
                            key = { _, item -> "novedades_${item.id}" },
                            contentType = { _, _ -> "poster_card" }
                        ) { idx, item ->
                            val focusKey = "home_novedades_${tab.name}_${item.id}"
                            XuperPosterCard(
                                item = item,
                                onClick = {
                                    onRememberFocus(focusKey)
                                    if (item.isYouTube) {
                                        onPlayImmediate(item)
                                    } else {
                                        onOpenDetail(item)
                                    }
                                },
                                width = cardWidth,
                                aspectRatio = 0.68f,
                                showTopLeftBadge = false,
                                isVisibleInViewport = isNovedadesRowVisible && ("novedades_${item.id}" in visibleNovedadesKeys),
                                isScrollSettled = isOuterScrollSettled && isNovedadesRowSettled,
                                testTag = "novedades_card_${item.id}",
                                modifier = Modifier
                                    .focusRequester(requesterFor(focusKey))
                                    .onFocusChanged {
                                        if (it.isFocused) {
                                            if (activeHistoryDeleteId != null) {
                                                activeHistoryDeleteId = null
                                                pendingFocusHistoryDeleteId = null
                                            }
                                            onRememberFocus(focusKey)
                                            if (!item.isYouTube) {
                                                onFocusVodItem(item)
                                            }
                                        }
                                    }
                                    .onPreviewKeyEvent { keyEvent ->
                                        if (!isMobile && keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                            when (keyEvent.nativeKeyEvent.keyCode) {
                                                KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                    if (idx == 0) {
                                                        focusBridge?.requestTabFocus(tab)
                                                    } else {
                                                        focusNovedadesIndex(idx - 1)
                                                    }
                                                    return@onPreviewKeyEvent true
                                                }
                                                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                                    if (idx < novedadesItems.lastIndex) {
                                                        focusNovedadesIndex(idx + 1)
                                                    }
                                                    return@onPreviewKeyEvent true
                                                }
                                                KeyEvent.KEYCODE_DPAD_UP -> {
                                                    val visualCol = (idx - novedadesRowState.firstVisibleItemIndex).coerceAtLeast(0)
                                                    when {
                                                        hasHistoryRow -> focusHistoryCard(visualCol)
                                                        catalogState is CatalogLoadState.Error -> runCatching { retryFocusRequester.requestFocus() }
                                                    }
                                                    return@onPreviewKeyEvent true
                                                }
                                                KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                    if (rails.isNotEmpty()) {
                                                        val visualCol = (idx - novedadesRowState.firstVisibleItemIndex).coerceAtLeast(0)
                                                        focusVodRailCard(0, visualCol)
                                                    }
                                                    return@onPreviewKeyEvent true
                                                }
                                            }
                                        }
                                        false
                                    }
                            )
                        }
                    }
                }
            }
        }

        itemsIndexed(
            items = rails,
            key = { _, rail -> "${tab.name}_${rail.title}" },
            contentType = { _, _ -> "vod_rail" }
        ) { railIdx, rail ->
            val railPreview = remember(rail.title, rail.items) { rail.items }
            val railRowState = rowStateFor("rail_${tab.name}_${rail.title}")
            val isRailRowVisible = "${tab.name}_${rail.title}" in visibleRowKeys
            val visibleRailItemKeys by remember(railRowState) {
                derivedStateOf {
                    railRowState.layoutInfo.visibleItemsInfo.mapTo(HashSet<Any>()) { it.key }
                }
            }
            val isRailRowSettled by remember(railRowState) {
                derivedStateOf { !railRowState.isScrollInProgress }
            }
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = sidePad),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = rail.title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    val seeMoreKey = "home_seemore_${tab.name}_${rail.title}"
                    XuperTvPillButton(
                        text = stringResource(R.string.action_see_more),
                        onClick = {
                            onRememberFocus(seeMoreKey)
                            onExploreSection(tab, rail.title)
                        },
                        testTag = "see_more_${rail.title.hashCode()}",
                        fontSize = 12.5.sp,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier
                            .focusRequester(requesterFor(seeMoreKey))
                            .onFocusChanged { if (it.isFocused) onRememberFocus(seeMoreKey) }
                            .onPreviewKeyEvent { keyEvent ->
                                if (!isMobile && keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                    when (keyEvent.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                                            focusBridge?.requestTabFocus(tab)
                                            return@onPreviewKeyEvent true
                                        }
                                        KeyEvent.KEYCODE_DPAD_RIGHT -> return@onPreviewKeyEvent true
                                        KeyEvent.KEYCODE_DPAD_UP -> {
                                            when {
                                                railIdx > 0 -> focusVodRailCard(railIdx - 1, 0)
                                                hasNovedadesRow -> focusNovedadesCard(0)
                                                hasHistoryRow -> focusHistoryCard(0)
                                                catalogState is CatalogLoadState.Error -> runCatching { retryFocusRequester.requestFocus() }
                                            }
                                            return@onPreviewKeyEvent true
                                        }
                                        KeyEvent.KEYCODE_DPAD_DOWN -> if (railPreview.isNotEmpty()) {
                                            val firstVisibleIdx = railRowState.firstVisibleItemIndex.coerceIn(0, railPreview.lastIndex)
                                            val targetItem = railPreview[firstVisibleIdx]
                                            val targetKey = "home_rail_${tab.name}_${rail.title}_${targetItem.id}"
                                            if (!requestExistingFocus(targetKey)) {
                                                focusVodRailCard(railIdx, 0)
                                            }
                                            return@onPreviewKeyEvent true
                                        }
                                    }
                                }
                                false
                            }
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                LazyRow(
                    state = railRowState,
                    modifier = Modifier.focusGroup(),
                    contentPadding = PaddingValues(horizontal = sidePad),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    itemsIndexed(
                        items = railPreview,
                        key = { _, item -> "${rail.title}_${item.id}" },
                        contentType = { _, _ -> "poster_card" }
                    ) { idx, item ->
                        val focusKey = "home_rail_${tab.name}_${rail.title}_${item.id}"
                        XuperPosterCard(
                            item = item,
                            onClick = {
                                onRememberFocus(focusKey)
                                onOpenDetail(item)
                            },
                            width = cardWidth,
                            aspectRatio = 0.68f,
                            isVisibleInViewport = isRailRowVisible && ("${rail.title}_${item.id}" in visibleRailItemKeys),
                            isScrollSettled = isOuterScrollSettled && isRailRowSettled,
                            testTag = "rail_card_${item.id}",
                            modifier = Modifier
                                .focusRequester(requesterFor(focusKey))
                                .onFocusChanged {
                                    if (it.isFocused) {
                                        onRememberFocus(focusKey)
                                        onFocusVodItem(item)
                                    }
                                }
                                .onPreviewKeyEvent { keyEvent ->
                                    if (!isMobile && keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                        when (keyEvent.nativeKeyEvent.keyCode) {
                                            KeyEvent.KEYCODE_DPAD_LEFT -> if (idx == 0) {
                                                focusBridge?.requestTabFocus(tab)
                                                return@onPreviewKeyEvent true
                                            }
                                            KeyEvent.KEYCODE_DPAD_RIGHT -> if (idx == railPreview.lastIndex) {
                                                return@onPreviewKeyEvent true
                                            }
                                            KeyEvent.KEYCODE_DPAD_UP -> {
                                                val visualCol = (idx - railRowState.firstVisibleItemIndex).coerceAtLeast(0)
                                                when {
                                                    railIdx > 0 -> {
                                                        focusVodRailCard(railIdx - 1, visualCol)
                                                        return@onPreviewKeyEvent true
                                                    }
                                                    hasNovedadesRow -> {
                                                        focusNovedadesCard(visualCol)
                                                        return@onPreviewKeyEvent true
                                                    }
                                                    hasHistoryRow -> {
                                                        focusHistoryCard(visualCol)
                                                        return@onPreviewKeyEvent true
                                                    }
                                                    catalogState !is CatalogLoadState.Error -> {
                                                        runCatching {
                                                            focusRequesters["home_seemore_${tab.name}_${rail.title}"]?.requestFocus()
                                                        }
                                                        return@onPreviewKeyEvent true
                                                    }
                                                    else -> {
                                                        runCatching { retryFocusRequester.requestFocus() }
                                                        return@onPreviewKeyEvent true
                                                    }
                                                }
                                            }
                                            KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                val visualCol = (idx - railRowState.firstVisibleItemIndex).coerceAtLeast(0)
                                                if (railIdx < rails.lastIndex) {
                                                    focusVodRailCard(railIdx + 1, visualCol)
                                                }
                                                return@onPreviewKeyEvent true
                                            }
                                        }
                                    }
                                    false
                                }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CatalogErrorBanner(
    message: String,
    onRetry: () -> Unit,
    retryButtonModifier: Modifier = Modifier,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(XuperCrimsonDark.copy(alpha = 0.4f))
            .border(1.dp, XuperCrimsonBright, RoundedCornerShape(12.dp))
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.ErrorOutline,
                contentDescription = null,
                tint = XuperGold,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        XuperTvPillButton(
            text = stringResource(R.string.action_retry),
            icon = Icons.Filled.Refresh,
            onClick = onRetry,
            testTag = "catalog_retry_button",
            modifier = retryButtonModifier
        )
    }
}

/**
 * Direct-play Live TV Channel Grid:
 * - Selecting & clicking any channel opens it immediately in fullscreen playback.
 * - Dead/unresponsive channels are automatically filtered out via background ping.
 * - Dedicated TV Search button separates Live TV search from VOD search.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LiveTvHomeContent(
    channels: List<LiveChannel>,
    selectedChannelId: String,
    favoriteIds: Set<String>,
    favoriteSortOrder: FavoriteSortOrder,
    categories: List<String>,
    activeCategory: String,
    favoritesOnly: Boolean,
    m3uSources: List<M3uAddonSource>,
    m3uStatusMessage: String?,
    isM3uBusy: Boolean,
    isLoadingCategory: Boolean = false,
    isSyncingMoreChannels: Boolean = false,
    livePortalStatusMessage: String? = null,
    suppressImageLoads: Boolean = false,
    isCompactScale: Boolean,
    gridState: LazyGridState = rememberLazyGridState(),
    lastFocusedKey: String? = null,
    focusRestoreNonce: Int = 0,
    focusBridge: HomeTvFocusBridge? = null,
    onConsumeRestoreNonce: (Int) -> Unit = {},
    onRememberFocus: (String) -> Unit = {},
    onModalOpenChanged: (Boolean) -> Unit = {},
    onOpenLiveSearch: () -> Unit,
    onPlayFullscreen: (LiveChannel) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onSelectCategory: (String) -> Unit,
    onToggleFavoritesOnly: () -> Unit,
    onCycleFavoriteSortOrder: () -> Unit,
    onRetryLivePortal: () -> Unit = {},
    onEnableLatamIptvBackup: () -> Unit = {},
    onToggleM3uSource: (String) -> Unit,
    onAddCustomM3uSource: (String, String) -> Unit,
    onRemoveM3uSource: (String) -> Unit
) {
    val isMobile = BuildConfig.IS_MOBILE
    val coroutineScope = rememberCoroutineScope()
    val sidePad = when {
        isMobile -> 16.dp
        isCompactScale -> 28.dp
        else -> 20.dp
    }
    val liveFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    val liveSearchFocusRequester = remember { FocusRequester() }
    val liveFavFocusRequester = remember { FocusRequester() }
    val liveSortFocusRequester = remember { FocusRequester() }
    val liveCategoriesFocusRequester = remember { FocusRequester() }
    val liveAddonsFocusRequester = remember { FocusRequester() }
    val liveRetryBannerFocusRequester = remember { FocusRequester() }
    val liveIptvBannerFocusRequester = remember { FocusRequester() }
    val liveResetFilterFocusRequester = remember { FocusRequester() }
    var currentColCount by remember { mutableIntStateOf(3) }
    val isBannerVisible = !favoritesOnly && !livePortalStatusMessage.isNullOrBlank()

    fun requesterFor(key: String): FocusRequester =
        liveFocusRequesters.getOrPut(key) { FocusRequester() }

    fun focusHeaderTarget(preferredCol: Int): Boolean {
        val candidates = when {
            preferredCol <= 0 -> listOf(liveSearchFocusRequester, liveFavFocusRequester, liveCategoriesFocusRequester)
            preferredCol == 1 && favoritesOnly -> listOf(liveSortFocusRequester, liveFavFocusRequester, liveCategoriesFocusRequester)
            preferredCol == 1 -> listOf(liveFavFocusRequester, liveCategoriesFocusRequester, liveSearchFocusRequester)
            preferredCol >= 3 -> listOf(liveAddonsFocusRequester, liveCategoriesFocusRequester, liveSearchFocusRequester)
            else -> listOf(liveCategoriesFocusRequester, liveAddonsFocusRequester, liveSearchFocusRequester)
        }
        for (req in candidates) {
            if (runCatching { req.requestFocus(); true }.getOrDefault(false)) {
                return true
            }
        }
        return false
    }

    fun focusChannelGridEntry(preferredCol: Int? = null, bypassBanner: Boolean = false): Boolean {
        if (preferredCol != null && !bypassBanner && isBannerVisible) {
            val bannerCandidates = if (preferredCol >= 2) {
                listOf(liveIptvBannerFocusRequester, liveRetryBannerFocusRequester)
            } else {
                listOf(liveRetryBannerFocusRequester, liveIptvBannerFocusRequester)
            }
            for (req in bannerCandidates) {
                if (runCatching { req.requestFocus(); true }.getOrDefault(false)) {
                    return true
                }
            }
        }
        if (channels.isEmpty()) {
            if (runCatching { liveResetFilterFocusRequester.requestFocus(); true }.getOrDefault(false)) {
                return true
            }
            return focusHeaderTarget(2)
        }

        val cols = currentColCount.coerceAtLeast(1)
        val visibleItems = gridState.layoutInfo.visibleItemsInfo
        val targetKey = if (preferredCol != null) {
            val firstRowIdx = visibleItems.minByOrNull { it.index }?.index
                ?: gridState.firstVisibleItemIndex.coerceIn(0, channels.lastIndex)
            val rowStart = (firstRowIdx / cols) * cols
            val rowEnd = (rowStart + cols - 1).coerceAtMost(channels.lastIndex)
            val clampedIdx = (rowStart + preferredCol).coerceIn(rowStart, rowEnd)
            "home_live_ch_${channels[clampedIdx].id}"
        } else {
            val rememberedKey = lastFocusedKey?.takeIf { it.startsWith("home_live_ch_") }
            val rememberedId = rememberedKey?.removePrefix("home_live_ch_")
            val rememberedVisible = rememberedId != null &&
                visibleItems.any { item -> channels.getOrNull(item.index)?.id == rememberedId }
            val selectedVisible = visibleItems.any { item -> channels.getOrNull(item.index)?.id == selectedChannelId }
            when {
                rememberedVisible && rememberedKey != null -> rememberedKey
                selectedVisible -> "home_live_ch_$selectedChannelId"
                visibleItems.isNotEmpty() -> {
                    val firstVisIdx = (visibleItems.minByOrNull { it.index }?.index ?: 0)
                        .coerceIn(0, channels.lastIndex)
                    "home_live_ch_${channels[firstVisIdx].id}"
                }
                else -> "home_live_ch_${channels.first().id}"
            }
        }

        if (runCatching { requesterFor(targetKey).requestFocus(); true }.getOrDefault(false)) {
            return true
        }
        val firstVisible = visibleItems.minByOrNull { it.index }?.let { item ->
            channels.getOrNull(item.index)?.let { ch -> "home_live_ch_${ch.id}" }
        }
        if (firstVisible != null && runCatching { requesterFor(firstVisible).requestFocus(); true }.getOrDefault(false)) {
            return true
        }
        coroutineScope.launch {
            runCatching { gridState.scrollToItem(0) }
            delay(40L)
            val firstCh = channels.firstOrNull() ?: return@launch
            val fallbackKey = "home_live_ch_${firstCh.id}"
            runCatching { requesterFor(fallbackKey).requestFocus() }
        }
        return true
    }

    DisposableEffect(focusBridge, channels, selectedChannelId, favoritesOnly, isBannerVisible, lastFocusedKey, currentColCount) {
        val bridge = focusBridge
        val handler: () -> Boolean = { focusChannelGridEntry(preferredCol = null, bypassBanner = false) }
        if (bridge != null) {
            bridge.moveFocusToContent = handler
        }
        onDispose {
            if (bridge != null && bridge.moveFocusToContent === handler) {
                bridge.moveFocusToContent = null
            }
        }
    }

    LaunchedEffect(focusRestoreNonce) {
        if (!isMobile && focusRestoreNonce > 0) {
            if (lastFocusedKey?.startsWith("rail_") == true) {
                return@LaunchedEffect
            }
            withFrameNanos { }
            val preferredKey = lastFocusedKey?.takeIf { it.startsWith("home_live_ch_") }
                ?: selectedChannelId.takeIf { it.isNotBlank() }?.let { "home_live_ch_$it" }
            val targetChannelId = preferredKey?.removePrefix("home_live_ch_").orEmpty()
            val targetIdx = if (targetChannelId.isNotBlank()) {
                channels.indexOfFirst { it.id == targetChannelId }
            } else {
                -1
            }
            if (targetIdx >= 0) {
                val isVisible = gridState.layoutInfo.visibleItemsInfo.any { it.index == targetIdx }
                if (!isVisible) {
                    runCatching { gridState.scrollToItem(targetIdx) }
                    withFrameNanos { }
                }
            }
            var focused = preferredKey?.let { requesterFor(it).requestFocusReliable(maxAttempts = 8) } ?: false
            if (!focused && selectedChannelId.isNotBlank()) {
                val selectedIdx = channels.indexOfFirst { it.id == selectedChannelId }
                if (selectedIdx >= 0) {
                    runCatching { gridState.scrollToItem(selectedIdx) }
                    withFrameNanos { }
                    focused = requesterFor("home_live_ch_$selectedChannelId").requestFocusReliable(maxAttempts = 6)
                }
            }
            if (!focused && channels.isNotEmpty()) {
                val firstVisibleKey = gridState.layoutInfo.visibleItemsInfo.minByOrNull { it.index }?.let { info ->
                    channels.getOrNull(info.index)?.let { "home_live_ch_${it.id}" }
                } ?: "home_live_ch_${channels.first().id}"
                focused = requesterFor(firstVisibleKey).requestFocusReliable(maxAttempts = 6)
            }
            if (!focused) {
                focused = focusHeaderTarget(2)
            }
            if (!focused) {
                focusBridge?.requestTabFocus(HomeTab.LIVE)
            }
            onConsumeRestoreNonce(focusRestoreNonce)
        } else if (focusRestoreNonce > 0) {
            onConsumeRestoreNonce(focusRestoreNonce)
        }
    }

    var showCategoryModal by remember { mutableStateOf(false) }
    var showAddonModal by remember { mutableStateOf(false) }
    var showUrlKeyboard by remember { mutableStateOf(false) }
    var customM3uUrlDraft by remember { mutableStateOf("https://") }
    var prevCategoryModal by remember { mutableStateOf(false) }
    var prevAddonModal by remember { mutableStateOf(false) }

    LaunchedEffect(showCategoryModal) {
        if (!isMobile && prevCategoryModal && !showCategoryModal) {
            liveCategoriesFocusRequester.requestFocusReliable()
        }
        prevCategoryModal = showCategoryModal
    }

    LaunchedEffect(showAddonModal) {
        if (!isMobile && prevAddonModal && !showAddonModal) {
            liveAddonsFocusRequester.requestFocusReliable()
        }
        prevAddonModal = showAddonModal
    }

    val isAnyModalOpen = showCategoryModal || showAddonModal || showUrlKeyboard
    LaunchedEffect(isAnyModalOpen) {
        onModalOpenChanged(isAnyModalOpen)
    }
    DisposableEffect(Unit) {
        onDispose { onModalOpenChanged(false) }
    }

    BackHandler(enabled = showUrlKeyboard || showAddonModal || showCategoryModal) {
        when {
            showUrlKeyboard -> showUrlKeyboard = false
            showAddonModal -> showAddonModal = false
            showCategoryModal -> showCategoryModal = false
        }
    }

    val isSeasonalLive = LocalSeasonalPalette.current.isSeasonal
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (isSeasonalLive) Color.Transparent else CinemaBackground)
            .focusGroup()
            .padding(horizontal = sidePad, vertical = 14.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header + Clean Non-Duplicate Actions
            @Composable
            fun HeaderTitle() {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = if (isMobile) Modifier.fillMaxWidth() else Modifier
                ) {
                    Text(
                        text = if (favoritesOnly) "★ Favoritos · ${favoriteSortOrder.label}" else "Televisión · $activeCategory",
                        style = MaterialTheme.typography.headlineSmall,
                        color = if (favoritesOnly) XuperGold else TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Text(
                        text = "${channels.size}",
                        style = MaterialTheme.typography.labelLarge,
                        color = XuperGold
                    )
                    if (isSyncingMoreChannels) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = XuperGold,
                            strokeWidth = 2.dp
                        )
                    }
                }
            }

            fun Modifier.tvHeaderKeyModifier(
                selfRequester: FocusRequester,
                preferredGridCol: Int,
                leftRequester: FocusRequester? = null,
                rightRequester: FocusRequester? = null,
                goRailOnLeft: Boolean = false
            ): Modifier = this
                .focusRequester(selfRequester)
                .focusProperties {
                    up = selfRequester
                    if (leftRequester != null) left = leftRequester
                    if (rightRequester != null) right = rightRequester
                }
                .onPreviewKeyEvent { keyEvent ->
                    if (!isMobile && keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                        when (keyEvent.nativeKeyEvent.keyCode) {
                            KeyEvent.KEYCODE_DPAD_DOWN -> {
                                focusChannelGridEntry(preferredCol = preferredGridCol, bypassBanner = false)
                                return@onPreviewKeyEvent true
                            }
                            KeyEvent.KEYCODE_DPAD_LEFT -> if (goRailOnLeft) {
                                focusBridge?.requestTabFocus(HomeTab.LIVE)
                                return@onPreviewKeyEvent true
                            }
                        }
                    }
                    false
                }

            @Composable
            fun HeaderButtonsContent() {
                val afterFavRequester = if (favoritesOnly) liveSortFocusRequester else liveCategoriesFocusRequester
                XuperIconButton(
                    icon = Icons.Filled.Search,
                    contentDescription = stringResource(R.string.action_search_tv),
                    onClick = onOpenLiveSearch,
                    testTag = "live_search_button",
                    modifier = Modifier.tvHeaderKeyModifier(
                        selfRequester = liveSearchFocusRequester,
                        preferredGridCol = 0,
                        rightRequester = liveFavFocusRequester,
                        goRailOnLeft = true
                    )
                )
                XuperIconButton(
                    icon = if (favoritesOnly) Icons.Filled.Star else Icons.Outlined.StarOutline,
                    contentDescription = "${stringResource(R.string.live_favorites)} (${favoriteIds.size})",
                    isSelected = favoritesOnly,
                    isGoldAccent = true,
                    onClick = onToggleFavoritesOnly,
                    testTag = "live_fav_button",
                    modifier = Modifier.tvHeaderKeyModifier(
                        selfRequester = liveFavFocusRequester,
                        preferredGridCol = 1,
                        leftRequester = liveSearchFocusRequester,
                        rightRequester = afterFavRequester
                    )
                )
                if (favoritesOnly) {
                    XuperTvPillButton(
                        text = favoriteSortOrder.label,
                        isGoldAccent = true,
                        onClick = onCycleFavoriteSortOrder,
                        testTag = "live_sort_fav_button",
                        fontSize = 12.5.sp,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier.tvHeaderKeyModifier(
                            selfRequester = liveSortFocusRequester,
                            preferredGridCol = 1,
                            leftRequester = liveFavFocusRequester,
                            rightRequester = liveCategoriesFocusRequester
                        )
                    )
                }
                XuperTvPillButton(
                    text = stringResource(R.string.live_categories),
                    icon = Icons.Filled.Category,
                    onClick = { showCategoryModal = true },
                    testTag = "live_categories_button",
                    fontSize = 12.5.sp,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.tvHeaderKeyModifier(
                        selfRequester = liveCategoriesFocusRequester,
                        preferredGridCol = 2,
                        leftRequester = if (favoritesOnly) liveSortFocusRequester else liveFavFocusRequester,
                        rightRequester = liveAddonsFocusRequester
                    )
                )
                XuperTvPillButton(
                    text = stringResource(R.string.live_addons),
                    icon = Icons.AutoMirrored.Filled.PlaylistAdd,
                    onClick = { showAddonModal = true },
                    testTag = "live_addons_button",
                    fontSize = 12.5.sp,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.tvHeaderKeyModifier(
                        selfRequester = liveAddonsFocusRequester,
                        preferredGridCol = 2,
                        leftRequester = liveCategoriesFocusRequester,
                        rightRequester = liveAddonsFocusRequester
                    )
                )
            }

            if (isMobile) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    HeaderTitle()
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        HeaderButtonsContent()
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusGroup(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        HeaderTitle()
                    }
                    Row(
                        modifier = Modifier.focusGroup(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        HeaderButtonsContent()
                    }
                }
            }

            if (isBannerVisible) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(XuperCrimsonDark.copy(alpha = 0.28f))
                        .border(1.dp, XuperCrimson.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                        .focusGroup()
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("live_portal_notice_banner"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = livePortalStatusMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        XuperTvPillButton(
                            text = "Reintentar",
                            icon = Icons.Filled.Refresh,
                            onClick = onRetryLivePortal,
                            testTag = "live_retry_portal_button",
                            fontSize = 12.sp,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier
                                .focusRequester(liveRetryBannerFocusRequester)
                                .focusProperties { right = liveIptvBannerFocusRequester }
                                .onPreviewKeyEvent { keyEvent ->
                                    if (!isMobile && keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                        when (keyEvent.nativeKeyEvent.keyCode) {
                                            KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                focusBridge?.requestTabFocus(HomeTab.LIVE)
                                                return@onPreviewKeyEvent true
                                            }
                                            KeyEvent.KEYCODE_DPAD_UP -> {
                                                focusHeaderTarget(2)
                                                return@onPreviewKeyEvent true
                                            }
                                            KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                focusChannelGridEntry(preferredCol = 0, bypassBanner = true)
                                                return@onPreviewKeyEvent true
                                            }
                                        }
                                    }
                                    false
                                }
                        )
                        XuperTvPillButton(
                            text = "+800 IPTV",
                            icon = Icons.Filled.LiveTv,
                            isGoldAccent = true,
                            onClick = onEnableLatamIptvBackup,
                            testTag = "live_enable_iptv_button",
                            fontSize = 12.sp,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier
                                .focusRequester(liveIptvBannerFocusRequester)
                                .focusProperties {
                                    left = liveRetryBannerFocusRequester
                                    right = liveIptvBannerFocusRequester
                                }
                                .onPreviewKeyEvent { keyEvent ->
                                    if (!isMobile && keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                        when (keyEvent.nativeKeyEvent.keyCode) {
                                            KeyEvent.KEYCODE_DPAD_UP -> {
                                                focusHeaderTarget(3)
                                                return@onPreviewKeyEvent true
                                            }
                                            KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                focusChannelGridEntry(preferredCol = 2, bypassBanner = true)
                                                return@onPreviewKeyEvent true
                                            }
                                        }
                                    }
                                    false
                                }
                        )
                    }
                }
            }

            // Channel Grid or Pure Loader
            if (isLoadingCategory && channels.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        color = XuperCrimsonBright,
                        modifier = Modifier.size(38.dp)
                    )
                }
            } else if (channels.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "No hay canales disponibles en este filtro",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextSecondary
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        XuperTvPillButton(
                            text = "Ver todos",
                            onClick = { onSelectCategory("Todos") },
                            testTag = "live_reset_filter_button",
                            modifier = Modifier
                                .focusRequester(liveResetFilterFocusRequester)
                                .onPreviewKeyEvent { keyEvent ->
                                    if (!isMobile && keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                        when (keyEvent.nativeKeyEvent.keyCode) {
                                            KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                focusBridge?.requestTabFocus(HomeTab.LIVE)
                                                return@onPreviewKeyEvent true
                                            }
                                            KeyEvent.KEYCODE_DPAD_UP -> {
                                                if (isBannerVisible) {
                                                    runCatching { liveRetryBannerFocusRequester.requestFocus() }
                                                } else {
                                                    focusHeaderTarget(2)
                                                }
                                                return@onPreviewKeyEvent true
                                            }
                                            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                                return@onPreviewKeyEvent true
                                            }
                                        }
                                    }
                                    false
                                }
                        )
                    }
                }
            } else {
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    val colCount = when {
                        isMobile && maxWidth < 520.dp -> 1
                        maxWidth < 520.dp -> 2
                        else -> 3
                    }
                    SideEffect {
                        if (currentColCount != colCount) {
                            currentColCount = colCount
                        }
                    }
                    val lastRowIndex = if (channels.isEmpty()) 0 else channels.lastIndex / colCount
                    val visibleChannelIds by remember(gridState) {
                        derivedStateOf {
                            gridState.layoutInfo.visibleItemsInfo.mapTo(HashSet<Any>()) { it.key }
                        }
                    }
                    val isGridSettled by remember(gridState) {
                        derivedStateOf { !gridState.isScrollInProgress }
                    }
                    val livePrefetchCtx = LocalContext.current
                    LaunchedEffect(channels, gridState.firstVisibleItemIndex, isGridSettled, suppressImageLoads) {
                        if (suppressImageLoads || !isGridSettled || channels.isEmpty()) return@LaunchedEffect
                        delay(100L)
                        val loader = coil.Coil.imageLoader(livePrefetchCtx)
                        val logoSizePx = if (!BuildConfig.IS_MOBILE) 78 else 104
                        val startIdx = (gridState.firstVisibleItemIndex + 6).coerceAtMost(channels.lastIndex)
                        val endIdx = (startIdx + 14).coerceAtMost(channels.lastIndex)
                        for (i in startIdx..endIdx) {
                            val logo = channels[i].logoUrl
                            if (logo.startsWith("http", ignoreCase = true)) {
                                loader.enqueue(
                                    coil.request.ImageRequest.Builder(livePrefetchCtx)
                                        .data(logo)
                                        .size(logoSizePx, logoSizePx)
                                        .precision(coil.size.Precision.INEXACT)
                                        .bitmapConfig(Bitmap.Config.RGB_565)
                                        .allowHardware(true)
                                        .build()
                                )
                            }
                        }
                    }
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Fixed(colCount),
                        contentPadding = PaddingValues(6.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .focusGroup()
                            .testTag("live_channel_list")
                    ) {
                        itemsIndexed(channels, key = { _, ch -> ch.id }) { idx, channel ->
                            val isSelected = channel.id == selectedChannelId
                            val focusKey = "home_live_ch_${channel.id}"
                            val colIdx = idx % colCount
                            val rowIdx = idx / colCount
                            LiveChannelCard(
                                channel = channel,
                                isSelected = isSelected,
                                isVisibleInViewport = !suppressImageLoads && (channel.id in visibleChannelIds),
                                isScrollSettled = isGridSettled,
                                onOpenFullscreen = {
                                    onRememberFocus(focusKey)
                                    onPlayFullscreen(channel)
                                },
                                modifier = Modifier
                                    .focusRequester(requesterFor(focusKey))
                                    .onFocusChanged {
                                        if (it.isFocused) {
                                            onRememberFocus(focusKey)
                                        }
                                    }
                                    .onPreviewKeyEvent { keyEvent ->
                                        if (!isMobile && keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                            when (keyEvent.nativeKeyEvent.keyCode) {
                                                KeyEvent.KEYCODE_DPAD_LEFT -> if (colIdx == 0) {
                                                    focusBridge?.requestTabFocus(HomeTab.LIVE)
                                                    return@onPreviewKeyEvent true
                                                }
                                                KeyEvent.KEYCODE_DPAD_RIGHT -> if (colIdx == colCount - 1 || idx == channels.lastIndex) {
                                                    return@onPreviewKeyEvent true
                                                }
                                                KeyEvent.KEYCODE_DPAD_UP -> if (rowIdx == 0) {
                                                    if (isBannerVisible) {
                                                        val targetBanner = if (colIdx >= 2) {
                                                            liveIptvBannerFocusRequester
                                                        } else {
                                                            liveRetryBannerFocusRequester
                                                        }
                                                        runCatching { targetBanner.requestFocus() }
                                                    } else {
                                                        focusHeaderTarget(colIdx)
                                                    }
                                                    return@onPreviewKeyEvent true
                                                }
                                                KeyEvent.KEYCODE_DPAD_DOWN -> if (rowIdx >= lastRowIndex) {
                                                    return@onPreviewKeyEvent true
                                                } else if (idx + colCount > channels.lastIndex) {
                                                    val lastCh = channels.lastOrNull() ?: return@onPreviewKeyEvent true
                                                    val lastChKey = "home_live_ch_${lastCh.id}"
                                                    runCatching { requesterFor(lastChKey).requestFocus() }
                                                    return@onPreviewKeyEvent true
                                                }
                                            }
                                        }
                                        false
                                    }
                            )
                        }
                    }
                }
            }
        }

        if (showCategoryModal) {
            LiveCategoriesModal(
                categories = categories,
                activeCategory = activeCategory,
                onSelect = {
                    onSelectCategory(it)
                    showCategoryModal = false
                },
                onClose = { showCategoryModal = false }
            )
        }

        if (showAddonModal) {
            M3uAddonsModal(
                sources = m3uSources,
                statusMessage = m3uStatusMessage,
                isBusy = isM3uBusy,
                customUrlDraft = customM3uUrlDraft,
                isUrlKeyboardOpen = showUrlKeyboard,
                onCustomUrlDraftChange = { customM3uUrlDraft = it },
                onOpenUrlKeyboard = { showUrlKeyboard = true },
                onAddCustom = { url -> onAddCustomM3uSource("", url) },
                onToggleSource = onToggleM3uSource,
                onRemoveSource = onRemoveM3uSource,
                onClose = { showAddonModal = false }
            )
        }

        if (showUrlKeyboard) {
            TvOnScreenUrlKeyboardDialog(
                title = "Escribir URL de Lista M3U / M3U8",
                initialValue = customM3uUrlDraft,
                onConfirm = { typed ->
                    customM3uUrlDraft = typed
                    showUrlKeyboard = false
                },
                onCancel = { showUrlKeyboard = false }
            )
        }
    }
}

@Composable
private fun LiveChannelCard(
    channel: LiveChannel,
    isSelected: Boolean,
    isVisibleInViewport: Boolean = true,
    isScrollSettled: Boolean = true,
    onOpenFullscreen: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    var hasLoadedLogo by remember(channel.id, channel.logoUrl) { mutableStateOf(false) }
    val isTv = !BuildConfig.IS_MOBILE
    val shouldLoadLogo = isVisibleInViewport || hasLoadedLogo

    val bgModifier = if (isTv) {
        val solidColor = when {
            isFocused -> XuperCrimsonBright
            isSelected -> XuperCrimsonDark
            else -> CinemaSurfaceElevated
        }
        Modifier.background(solidColor)
    } else {
        val startBg by animateColorAsState(
            targetValue = when {
                isFocused -> XuperCrimsonBright
                isSelected -> XuperCrimson.copy(alpha = 0.34f)
                else -> CinemaSurfaceElevated
            },
            label = "live_card_start_bg"
        )
        val endBg by animateColorAsState(
            targetValue = when {
                isFocused -> XuperCrimsonDark
                isSelected -> CinemaSurfaceElevated
                else -> CinemaSurface
            },
            label = "live_card_end_bg"
        )
        Modifier.background(Brush.horizontalGradient(listOf(startBg, endBg)))
    }

    val borderColor = if (isTv) {
        when {
            isFocused -> FocusRingWhite
            isSelected -> XuperGold
            else -> CinemaBorder.copy(alpha = 0.55f)
        }
    } else {
        val animated by animateColorAsState(
            targetValue = when {
                isFocused -> FocusRingWhite
                isSelected -> XuperGold.copy(alpha = 0.78f)
                else -> CinemaBorder.copy(alpha = 0.55f)
            },
            label = "live_card_border"
        )
        animated
    }

    val scaleModifier = if (isTv) {
        Modifier
    } else {
        val focusScale by animateFloatAsState(
            targetValue = if (isFocused) 1.025f else 1f,
            label = "live_card_scale"
        )
        Modifier.graphicsLayer {
            scaleX = focusScale
            scaleY = focusScale
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(86.dp)
            .zIndex(if (isFocused) 2f else 0f)
            .then(scaleModifier)
            .testTag("live_channel_row_${channel.id}")
            .clip(RoundedCornerShape(14.dp))
            .then(bgModifier)
            .border(
                width = if (isFocused) 2.5.dp else 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(14.dp)
            )
            .onFocusChanged { isFocused = it.isFocused }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onOpenFullscreen
            )
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(CinemaVoid)
                .border(1.dp, CinemaBorder.copy(alpha = 0.45f), RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (shouldLoadLogo && channel.logoUrl.isNotBlank()) {
                val context = LocalContext.current
                val logoSizePx = if (isTv) 78 else 104
                val logoReq = remember(channel.logoUrl, logoSizePx) {
                    coil.request.ImageRequest.Builder(context)
                        .data(channel.logoUrl)
                        .size(logoSizePx, logoSizePx)
                        .precision(coil.size.Precision.INEXACT)
                        .bitmapConfig(Bitmap.Config.RGB_565)
                        .allowHardware(true)
                        .crossfade(false)
                        .build()
                }
                AsyncImage(
                    model = logoReq,
                    contentDescription = channel.name,
                    contentScale = ContentScale.Fit,
                    onSuccess = { hasLoadedLogo = true },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(4.dp)
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.LiveTv,
                    contentDescription = null,
                    tint = XuperGold,
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = channel.name,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (isFocused || isSelected) FontWeight.Bold else FontWeight.SemiBold,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = channel.category.ifBlank { "TV en vivo" },
                style = MaterialTheme.typography.labelMedium,
                color = if (isFocused) TextPrimary.copy(alpha = 0.88f) else TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun LiveCategoriesModal(
    categories: List<String>,
    activeCategory: String,
    onSelect: (String) -> Unit,
    onClose: () -> Unit
) {
    val isMobile = BuildConfig.IS_MOBILE
    val closeFocusRequester = remember { FocusRequester() }
    val categoryRequesters = remember(categories) {
        categories.associateWith { FocusRequester() }
    }
    LaunchedEffect(categories, activeCategory) {
        if (!isMobile) {
            val preferred = categoryRequesters[activeCategory]
                ?: categories.firstOrNull()?.let { categoryRequesters[it] }
            preferred?.requestFocusReliable()
        }
    }
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        BackHandler { onClose() }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(CinemaScrimDeep)
                .tvHandleBackPress(enabled = !isMobile) { onClose() }
                .padding(if (isMobile) 12.dp else 24.dp),
            contentAlignment = Alignment.Center
        ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(if (isMobile) 0.96f else 0.84f)
                .fillMaxHeight(if (isMobile) 0.88f else 0.86f)
                .clip(RoundedCornerShape(16.dp))
                .background(CinemaSurfaceElevated)
                .border(1.dp, CinemaBorder, RoundedCornerShape(16.dp))
                .focusGroup()
                .padding(if (isMobile) 16.dp else 20.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Categorías de TV",
                    style = MaterialTheme.typography.headlineSmall,
                    color = TextPrimary
                )
                if (isMobile) {
                    XuperTvPillButton(
                        text = "Cerrar",
                        icon = Icons.Filled.Close,
                        onClick = onClose,
                        testTag = "live_categories_close_button",
                        modifier = Modifier
                            .focusRequester(closeFocusRequester)
                            .tvSafeDirectionalFocus(
                                enabled = !isMobile,
                                onUp = { true },
                                onLeft = { true },
                                onRight = { true },
                                onDown = {
                                    val target = categoryRequesters[activeCategory]
                                        ?: categories.firstOrNull()?.let { categoryRequesters[it] }
                                    if (target != null) {
                                        runCatching {
                                            target.requestFocus()
                                            true
                                        }.getOrDefault(false)
                                    } else {
                                        false
                                    }
                                }
                            )
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            val safeCategories = remember(categories) { categories.distinct() }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 155.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .focusGroup()
            ) {
                itemsIndexed(
                    items = safeCategories,
                    key = { _, cat -> cat }
                ) { index, cat ->
                    val catRequester = categoryRequesters[cat] ?: remember(cat) { FocusRequester() }
                    XuperTvPillButton(
                        text = cat,
                        isSelected = cat == activeCategory,
                        onClick = { onSelect(cat) },
                        testTag = "live_category_item_${cat.hashCode()}",
                        fontSize = 13.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(catRequester)
                            .onPreviewKeyEvent { keyEvent ->
                                if (!isMobile &&
                                    keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN &&
                                    keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_UP &&
                                    index == 0
                                ) {
                                    return@onPreviewKeyEvent true
                                }
                                false
                            }
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun M3uAddonsModal(
    sources: List<M3uAddonSource>,
    statusMessage: String?,
    isBusy: Boolean,
    customUrlDraft: String,
    isUrlKeyboardOpen: Boolean = false,
    onCustomUrlDraftChange: (String) -> Unit,
    onOpenUrlKeyboard: () -> Unit,
    onAddCustom: (String) -> Unit,
    onToggleSource: (String) -> Unit,
    onRemoveSource: (String) -> Unit,
    onClose: () -> Unit
) {
    val isMobile = BuildConfig.IS_MOBILE
    val closeFocusRequester = remember { FocusRequester() }
    val keyboardFocusRequester = remember { FocusRequester() }
    val addFocusRequester = remember { FocusRequester() }
    var prevKeyboardOpen by remember { mutableStateOf(isUrlKeyboardOpen) }
    LaunchedEffect(Unit) {
        if (!isMobile) {
            keyboardFocusRequester.requestFocusReliable()
        }
    }
    LaunchedEffect(isUrlKeyboardOpen) {
        if (!isMobile && prevKeyboardOpen && !isUrlKeyboardOpen) {
            keyboardFocusRequester.requestFocusReliable()
        }
        prevKeyboardOpen = isUrlKeyboardOpen
    }
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        BackHandler(enabled = !isUrlKeyboardOpen) { onClose() }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(CinemaScrimDeep)
                .tvHandleBackPress(enabled = !isMobile && !isUrlKeyboardOpen) { onClose() }
                .padding(if (isMobile) 12.dp else 24.dp),
            contentAlignment = Alignment.Center
        ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(if (isMobile) 0.96f else 0.88f)
                .fillMaxHeight(0.88f)
                .clip(RoundedCornerShape(16.dp))
                .background(CinemaSurfaceElevated)
                .border(1.dp, CinemaBorder, RoundedCornerShape(16.dp))
                .focusGroup()
                .padding(if (isMobile) 16.dp else 20.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Listas IPTV (M3U)",
                        style = MaterialTheme.typography.headlineSmall,
                        color = TextPrimary
                    )
                    if (!statusMessage.isNullOrBlank()) {
                        Text(
                            text = statusMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isBusy) StatusAmber else XuperGold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (isMobile) {
                    XuperTvPillButton(
                        text = "Cerrar",
                        icon = Icons.Filled.Close,
                        onClick = onClose,
                        testTag = "m3u_modal_close_button",
                        modifier = Modifier
                            .focusRequester(closeFocusRequester)
                            .focusProperties {
                                up = closeFocusRequester
                                down = if (isMobile) closeFocusRequester else addFocusRequester
                            }
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (isMobile) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = customUrlDraft,
                        onValueChange = onCustomUrlDraftChange,
                        singleLine = true,
                        label = { Text("URL lista M3U / M3U8") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            focusedBorderColor = XuperGold,
                            unfocusedBorderColor = CinemaBorder,
                            focusedContainerColor = CinemaSurface,
                            unfocusedContainerColor = CinemaSurface
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("m3u_custom_url_input")
                    )
                    XuperTvPillButton(
                        text = "+ Agregar lista",
                        isSelected = true,
                        onClick = { onAddCustom(customUrlDraft) },
                        testTag = "m3u_add_custom_button",
                        fontSize = 13.sp,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusGroup(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(CinemaSurface)
                            .border(1.dp, CinemaBorder, RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 12.dp)
                    ) {
                        Text(
                            text = customUrlDraft,
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    XuperTvPillButton(
                        text = "Teclado",
                        onClick = onOpenUrlKeyboard,
                        testTag = "m3u_open_keyboard_button",
                        fontSize = 12.5.sp,
                        modifier = Modifier
                            .focusRequester(keyboardFocusRequester)
                            .focusProperties {
                                left = keyboardFocusRequester
                                right = addFocusRequester
                                up = keyboardFocusRequester
                            }
                    )
                    XuperTvPillButton(
                        text = "+ Agregar",
                        isSelected = true,
                        onClick = { onAddCustom(customUrlDraft) },
                        testTag = "m3u_add_custom_button",
                        fontSize = 12.5.sp,
                        modifier = Modifier
                            .focusRequester(addFocusRequester)
                            .focusProperties {
                                left = keyboardFocusRequester
                                right = addFocusRequester
                                up = addFocusRequester
                            }
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .focusGroup(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(sources, key = { it.id }) { src ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(CinemaSurface)
                            .border(1.dp, CinemaBorder, RoundedCornerShape(10.dp))
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = src.name,
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${src.description}${if (src.channelCount > 0) " · ${src.channelCount} canales" else ""}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            XuperTvPillButton(
                                text = if (src.isEnabled) "Activada" else "Activar",
                                isSelected = src.isEnabled,
                                onClick = { onToggleSource(src.id) },
                                testTag = "m3u_toggle_${src.id}",
                                fontSize = 12.5.sp
                            )
                            if (!src.isPreset) {
                                XuperTvPillButton(
                                    text = "Quitar",
                                    onClick = { onRemoveSource(src.id) },
                                    testTag = "m3u_remove_${src.id}",
                                    fontSize = 12.5.sp
                                )
                            }
                        }
                    }
                }
            }
        }
        }
    }
}
