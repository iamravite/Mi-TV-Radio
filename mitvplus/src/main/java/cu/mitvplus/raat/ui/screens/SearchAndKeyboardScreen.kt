package cu.mitvplus.raat.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SpaceBar
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.Coil
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import cu.mitvplus.raat.BuildConfig
import cu.mitvplus.raat.R
import cu.mitvplus.raat.data.M3uAndCatalogParser
import cu.mitvplus.raat.data.model.LiveChannel
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.MediaKind
import cu.mitvplus.raat.ui.PrecomputedSearchResults
import cu.mitvplus.raat.ui.components.XuperIconButton
import cu.mitvplus.raat.ui.components.XuperPosterCard
import cu.mitvplus.raat.ui.components.XuperTvPillButton
import cu.mitvplus.raat.ui.components.requestFocusReliable
import cu.mitvplus.raat.ui.components.tvHandleBackPress
import cu.mitvplus.raat.ui.components.tvLeftEdgeBackTo
import cu.mitvplus.raat.ui.components.tvSafeDirectionalFocus
import cu.mitvplus.raat.ui.theme.CinemaBackground
import cu.mitvplus.raat.ui.theme.CinemaBorder
import cu.mitvplus.raat.ui.theme.CinemaScrimDeep
import cu.mitvplus.raat.ui.theme.CinemaSurface
import cu.mitvplus.raat.ui.theme.CinemaSurfaceElevated
import cu.mitvplus.raat.ui.theme.CinemaVoid
import cu.mitvplus.raat.ui.theme.FocusRingWhite
import cu.mitvplus.raat.ui.theme.LocalSeasonalPalette
import cu.mitvplus.raat.ui.theme.TextMuted
import cu.mitvplus.raat.ui.theme.TextPrimary
import cu.mitvplus.raat.ui.theme.TextSecondary
import cu.mitvplus.raat.ui.theme.XuperCrimson
import cu.mitvplus.raat.ui.theme.XuperCrimsonBright
import cu.mitvplus.raat.ui.theme.XuperGold
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Unified Search Screen:
 * Combines Live TV channels and VOD items in one place.
 * Includes explicit "Espacio" & "Buscar" buttons; only executes search when submitted,
 * shows & auto-focuses exact matches first, then partial matches, and restores D-pad selection.
 */
@Composable
fun SearchScreen(
    query: String,
    submittedQuery: String,
    searchSubmissionNonce: Int,
    isNumericKeyboard: Boolean,
    popularItems: List<MediaItem>,
    allVodItems: List<MediaItem>,
    remoteSearchResults: List<MediaItem>,
    allChannels: List<LiveChannel>,
    favoriteIds: Set<String>,
    isSearchingRemote: Boolean = false,
    isCompactScale: Boolean,
    gridState: LazyGridState = rememberLazyGridState(),
    lastFocusedKey: String? = null,
    focusRestoreNonce: Int = 0,
    precomputedResults: PrecomputedSearchResults? = null,
    pendingAutoFocus: Boolean = false,
    onConsumeAutoFocus: () -> Unit = {},
    onRememberFocus: (String) -> Unit = {},
    onFocusVodItem: (MediaItem) -> Unit = {},
    onFocusLiveChannel: (LiveChannel) -> Unit = {},
    onQueryChange: (String) -> Unit,
    onClearSearch: () -> Unit,
    onSearchSubmit: (String) -> Unit,
    onToggleKeyboardMode: () -> Unit,
    onOpenDetail: (MediaItem) -> Unit,
    onPlayChannel: (LiveChannel) -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val isMobile = BuildConfig.IS_MOBILE
    val sidePad = when {
        isMobile -> 16.dp
        isCompactScale -> 28.dp
        else -> 20.dp
    }
    val suggestions = remember {
        listOf(
            "Acción", "Aventura", "Comedia", "Drama", "Terror", "Ciencia Ficción",
            "Animación", "Documental", "Romance", "Suspenso", "Crimen", "Fantasía",
            "Series", "Películas", "Novelas", "Anime", "ESPN", "Deportes", "Telemundo"
        )
    }

    val trimmedSubmittedQuery = submittedQuery.trim()
    val isComputingResults = isSearchingRemote || (
        precomputedResults != null &&
            trimmedSubmittedQuery.isNotBlank() &&
            precomputedResults.query != trimmedSubmittedQuery
        )

    val fallbackRankedVod = remember(submittedQuery, allVodItems, remoteSearchResults, precomputedResults) {
        if (precomputedResults != null || submittedQuery.isBlank()) emptyList()
        else {
            val combinedPool = M3uAndCatalogParser.normalizeCatalogItems(remoteSearchResults + allVodItems)
            M3uAndCatalogParser.rankVodSearchResults(submittedQuery, combinedPool)
        }
    }

    val fallbackRankedChannels = remember(submittedQuery, allChannels, precomputedResults) {
        if (precomputedResults != null || submittedQuery.isBlank()) emptyList()
        else M3uAndCatalogParser.rankChannelSearchResults(submittedQuery, allChannels)
    }

    val exactChannels = remember(precomputedResults, fallbackRankedChannels, trimmedSubmittedQuery) {
        if (precomputedResults != null) {
            if (trimmedSubmittedQuery.isNotBlank() && precomputedResults.query == trimmedSubmittedQuery) {
                precomputedResults.exactChannels
            } else {
                emptyList()
            }
        } else {
            fallbackRankedChannels.filter { it.isExact }
        }
    }
    val partialChannels = remember(precomputedResults, fallbackRankedChannels, trimmedSubmittedQuery) {
        if (precomputedResults != null) {
            if (trimmedSubmittedQuery.isNotBlank() && precomputedResults.query == trimmedSubmittedQuery) {
                precomputedResults.partialChannels
            } else {
                emptyList()
            }
        } else {
            fallbackRankedChannels.filterNot { it.isExact }
        }
    }
    val exactVod = remember(precomputedResults, fallbackRankedVod, trimmedSubmittedQuery) {
        if (precomputedResults != null) {
            if (trimmedSubmittedQuery.isNotBlank() && precomputedResults.query == trimmedSubmittedQuery) {
                precomputedResults.exactVod
            } else {
                emptyList()
            }
        } else {
            fallbackRankedVod.filter { it.isExact }
        }
    }
    val moviesList = remember(precomputedResults, fallbackRankedVod, trimmedSubmittedQuery) {
        if (precomputedResults != null) {
            if (trimmedSubmittedQuery.isNotBlank() && precomputedResults.query == trimmedSubmittedQuery) {
                precomputedResults.partialMovies
            } else {
                emptyList()
            }
        } else {
            fallbackRankedVod.filter { !it.isExact && !it.item.isSeriesLike && it.item.seasons.isEmpty() }
        }
    }
    val seriesList = remember(precomputedResults, fallbackRankedVod, trimmedSubmittedQuery) {
        if (precomputedResults != null) {
            if (trimmedSubmittedQuery.isNotBlank() && precomputedResults.query == trimmedSubmittedQuery) {
                precomputedResults.partialSeries
            } else {
                emptyList()
            }
        } else {
            fallbackRankedVod.filter { !it.isExact && (it.item.isSeriesLike || it.item.seasons.isNotEmpty()) }
        }
    }
    val totalChannelCount = exactChannels.size + partialChannels.size
    val totalVodCount = exactVod.size + moviesList.size + seriesList.size

    // Stable key of the very first result (exact match first!) so D-pad auto-focuses it on search submit
    val firstResultFocusKey: String? = remember(exactChannels, exactVod, partialChannels, moviesList, seriesList) {
        when {
            exactChannels.isNotEmpty() -> "search_exact_ch_${exactChannels.first().channel.id}"
            exactVod.isNotEmpty() -> "search_exact_vod_${exactVod.first().item.id}"
            partialChannels.isNotEmpty() -> "search_ch_${partialChannels.first().channel.id}"
            moviesList.isNotEmpty() -> "search_vod_${moviesList.first().item.id}"
            seriesList.isNotEmpty() -> "search_vod_${seriesList.first().item.id}"
            else -> null
        }
    }

    val resultFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    val backFocusRequester = remember { FocusRequester() }
    val kbFirstAlphaRequester = remember { FocusRequester() }
    val firstSuggestionRequester = remember { FocusRequester() }
    val suggestionRowState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    fun requesterFor(key: String): FocusRequester =
        resultFocusRequesters.getOrPut(key) { FocusRequester() }

    fun focusKeyboardFallback(): Boolean {
        return runCatching {
            kbFirstAlphaRequester.requestFocus()
            true
        }.getOrDefault(false) || runCatching {
            backFocusRequester.requestFocus()
            true
        }.getOrDefault(false)
    }

    fun gridKeyToFocusKey(gridKey: Any): String? {
        val s = gridKey as? String ?: return null
        return when {
            s.startsWith("exact_ch_") -> "search_exact_ch_${s.removePrefix("exact_ch_")}"
            s.startsWith("exact_vod_") -> "search_exact_vod_${s.removePrefix("exact_vod_")}"
            s.startsWith("partial_ch_") -> "search_ch_${s.removePrefix("partial_ch_")}"
            s.startsWith("movie_vod_") -> "search_vod_${s.removePrefix("movie_vod_")}"
            s.startsWith("series_vod_") -> "search_vod_${s.removePrefix("series_vod_")}"
            s.startsWith("pop_") -> "search_pop_${s.removePrefix("pop_")}"
            else -> null
        }
    }

    fun moveFocusToResultsPane(): Boolean {
        val preferredKey = when {
            isComputingResults -> null
            trimmedSubmittedQuery.isNotBlank() -> firstResultFocusKey
            popularItems.isNotEmpty() -> "search_pop_${popularItems.first().id}"
            else -> null
        }
        if (preferredKey != null) {
            val focusedPreferred = runCatching {
                requesterFor(preferredKey).requestFocus()
                true
            }.getOrDefault(false)
            if (focusedPreferred) return true

            for (info in gridState.layoutInfo.visibleItemsInfo) {
                val focusKey = gridKeyToFocusKey(info.key) ?: continue
                val focusedVisible = runCatching {
                    requesterFor(focusKey).requestFocus()
                    true
                }.getOrDefault(false)
                if (focusedVisible) return true
            }

            coroutineScope.launch {
                runCatching { gridState.scrollToItem(0) }
                if (!requesterFor(preferredKey).requestFocusReliable(maxAttempts = 4)) {
                    runCatching { firstSuggestionRequester.requestFocus() }
                }
            }
            return true
        }

        val focusedSuggestion = runCatching {
            firstSuggestionRequester.requestFocus()
            true
        }.getOrDefault(false)
        if (focusedSuggestion) return true

        coroutineScope.launch {
            runCatching { suggestionRowState.scrollToItem(0) }
            firstSuggestionRequester.requestFocusReliable(maxAttempts = 3)
        }
        return true
    }

    // Auto-focus first exact / top result only for a fresh search submission (never on Detail -> Search back)
    val shouldRunAutoFocus = if (precomputedResults != null) {
        pendingAutoFocus
    } else {
        searchSubmissionNonce > 0 && focusRestoreNonce == 0
    }

    // Initial TV entry focus goes straight to "Q" so typing starts with zero detours
    LaunchedEffect(Unit) {
        if (!isMobile && focusRestoreNonce == 0 && !shouldRunAutoFocus && lastFocusedKey.isNullOrBlank()) {
            if (!kbFirstAlphaRequester.requestFocusReliable()) {
                backFocusRequester.requestFocusReliable()
            }
        }
    }

    LaunchedEffect(searchSubmissionNonce, isComputingResults, firstResultFocusKey, shouldRunAutoFocus) {
        if (!isMobile && shouldRunAutoFocus && trimmedSubmittedQuery.isNotBlank() && !isComputingResults && firstResultFocusKey != null) {
            runCatching { gridState.scrollToItem(0) }
            requesterFor(firstResultFocusKey).requestFocusReliable()
            onConsumeAutoFocus()
        }
    }

    // Restore D-pad focus to the exact item selected before opening Detail / Player (TV only)
    LaunchedEffect(focusRestoreNonce) {
        if (!isMobile && focusRestoreNonce > 0 && !shouldRunAutoFocus) {
            val focused = if (!lastFocusedKey.isNullOrBlank()) {
                requesterFor(lastFocusedKey).requestFocusReliable()
            } else {
                false
            }
            if (!focused) {
                if (!kbFirstAlphaRequester.requestFocusReliable()) {
                    backFocusRequester.requestFocusReliable()
                }
            }
        }
    }

    @Composable
    fun SearchResultsPane(modifier: Modifier = Modifier) {
        val visibleGridKeys by remember(gridState) {
            derivedStateOf {
                gridState.layoutInfo.visibleItemsInfo.mapTo(HashSet<Any>()) { it.key }
            }
        }
        val isGridSettled by remember(gridState) {
            derivedStateOf { !gridState.isScrollInProgress }
        }
        val searchPrefetchItems = remember(submittedQuery, popularItems, exactVod, moviesList, seriesList) {
            if (submittedQuery.isBlank()) {
                popularItems
            } else {
                buildList {
                    exactVod.forEach { add(it.item) }
                    moviesList.forEach { add(it.item) }
                    seriesList.forEach { add(it.item) }
                }
            }
        }
        val searchPrefetchCtx = LocalContext.current
        LaunchedEffect(searchPrefetchItems, gridState.firstVisibleItemIndex, isGridSettled) {
            if (!isGridSettled || searchPrefetchItems.isEmpty()) return@LaunchedEffect
            delay(110L)
            val loader = Coil.imageLoader(searchPrefetchCtx)
            val isTv = !BuildConfig.IS_MOBILE
            val reqW = if (isTv) 210 else 280
            val reqH = if (isTv) 310 else 412
            val startIdx = (gridState.firstVisibleItemIndex + 4).coerceAtMost(searchPrefetchItems.lastIndex)
            val endIdx = (startIdx + 12).coerceAtMost(searchPrefetchItems.lastIndex)
            for (i in startIdx..endIdx) {
                val u = searchPrefetchItems[i].posterUrl.ifBlank { searchPrefetchItems[i].backdropUrl }
                if (u.startsWith("http", ignoreCase = true)) {
                    loader.enqueue(
                        ImageRequest.Builder(searchPrefetchCtx)
                            .data(u)
                            .size(reqW, reqH)
                            .scale(Scale.FILL)
                            .precision(Precision.INEXACT)
                            .bitmapConfig(Bitmap.Config.RGB_565)
                            .allowHardware(true)
                            .build()
                    )
                }
            }
        }
        Column(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            LazyRow(
                state = suggestionRowState,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(suggestions) { chip ->
                    val isFirstChip = chip == suggestions.firstOrNull()
                    XuperTvPillButton(
                        text = chip,
                        isSelected = submittedQuery.equals(chip, ignoreCase = true),
                        isGoldAccent = chip.equals("ESPN", true) || chip.equals("Deportes", true) || chip.equals("Telemundo", true),
                        onClick = {
                            onQueryChange(chip)
                            onSearchSubmit(chip)
                        },
                        testTag = "search_suggestion_${chip.lowercase()}",
                        fontSize = 12.5.sp,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
                        modifier = Modifier
                            .then(if (isFirstChip) Modifier.focusRequester(firstSuggestionRequester) else Modifier)
                            .tvSafeDirectionalFocus(
                                enabled = !isMobile && isFirstChip,
                                onLeft = { focusKeyboardFallback() }
                            )
                    )
                }
            }

            if (submittedQuery.isBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.search_popular_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = TextPrimary
                    )
                    Text(
                        text = "${popularItems.size}",
                        style = MaterialTheme.typography.labelLarge,
                        color = XuperGold
                    )
                }

                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Adaptive(minSize = if (isMobile) 108.dp else 136.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    gridItems(popularItems, key = { "pop_${it.id}" }) { item ->
                        val focusKey = "search_pop_${item.id}"
                        XuperPosterCard(
                            item = item,
                            onClick = {
                                onRememberFocus(focusKey)
                                onOpenDetail(item)
                            },
                            width = androidx.compose.ui.unit.Dp.Unspecified,
                            useGoldBorderOnFocus = true,
                            isVisibleInViewport = "pop_${item.id}" in visibleGridKeys,
                            isScrollSettled = isGridSettled,
                            testTag = "search_popular_${item.id}",
                            modifier = Modifier
                                .focusRequester(requesterFor(focusKey))
                                .tvLeftEdgeBackTo(enabled = !isMobile) {
                                    runCatching { kbFirstAlphaRequester.requestFocus() }
                                }
                                .onFocusChanged {
                                    if (it.isFocused) {
                                        onRememberFocus(focusKey)
                                        onFocusVodItem(item)
                                    }
                                }
                        )
                    }
                }
            } else if (isComputingResults) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(14.dp))
                        .background(CinemaSurface),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(24.dp)
                    ) {
                        CircularProgressIndicator(
                            color = XuperCrimsonBright,
                            strokeWidth = 3.5.dp,
                            modifier = Modifier.size(40.dp)
                        )
                        Text(
                            text = "Buscando \"$submittedQuery\"...",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                        Text(
                            text = "Cargando canales y catálogo completo",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            } else if (totalVodCount == 0 && totalChannelCount == 0) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(14.dp))
                        .background(CinemaSurface),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Text(
                            text = "Sin resultados para \"$submittedQuery\"",
                            style = MaterialTheme.typography.headlineSmall,
                            color = TextPrimary
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Escribe otro término y pulsa Buscar.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Resultados (${totalChannelCount + totalVodCount})",
                        style = MaterialTheme.typography.headlineSmall,
                        color = TextPrimary
                    )
                }

                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Adaptive(minSize = if (isMobile) 114.dp else 136.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    if (isMobile) {
                        val allMatchedChannels = exactChannels + partialChannels
                        val allMovies = exactVod.filter { it.item.kind == MediaKind.MOVIE } + moviesList
                        val allSeries = exactVod.filter { it.item.kind != MediaKind.MOVIE } + seriesList

                        if (allMatchedChannels.isNotEmpty()) {
                            item(key = "hdr_mobile_ch", span = { GridItemSpan(maxLineSpan) }) {
                                Text(
                                    text = "Canales de TV (${allMatchedChannels.size})",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = XuperGold,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                            gridItems(
                                items = allMatchedChannels,
                                key = { "mobile_ch_${it.channel.id}" },
                                span = { GridItemSpan(maxLineSpan) }
                            ) { match ->
                                val ch = match.channel
                                val isFav = ch.id in favoriteIds
                                val focusKey = "search_ch_${ch.id}"
                                XuperTvPillButton(
                                    text = ch.name,
                                    icon = if (isFav) Icons.Filled.Star else Icons.Filled.LiveTv,
                                    isSelected = isFav,
                                    isGoldAccent = isFav,
                                    onClick = {
                                        onRememberFocus(focusKey)
                                        onPlayChannel(ch)
                                    },
                                    testTag = "search_channel_${ch.id}",
                                    fontSize = 13.sp,
                                    horizontalArrangement = Arrangement.Start,
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRequester(requesterFor(focusKey))
                                        .onFocusChanged {
                                            if (it.isFocused) {
                                                onRememberFocus(focusKey)
                                                onFocusLiveChannel(ch)
                                            }
                                        }
                                )
                            }
                        }

                        if (allMovies.isNotEmpty()) {
                            item(key = "hdr_mobile_movies_sec", span = { GridItemSpan(maxLineSpan) }) {
                                Text(
                                    text = "Películas (${allMovies.size})",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = XuperGold,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                            gridItems(allMovies, key = { "mobile_movie_vod_${it.item.id}" }) { match ->
                                val item = match.item
                                val focusKey = "search_vod_${item.id}"
                                XuperPosterCard(
                                    item = item,
                                    onClick = {
                                        onRememberFocus(focusKey)
                                        onOpenDetail(item)
                                    },
                                    width = androidx.compose.ui.unit.Dp.Unspecified,
                                    useGoldBorderOnFocus = true,
                                    isVisibleInViewport = "mobile_movie_vod_${item.id}" in visibleGridKeys,
                                    isScrollSettled = isGridSettled,
                                    testTag = "search_result_${item.id}",
                                    modifier = Modifier
                                        .focusRequester(requesterFor(focusKey))
                                        .onFocusChanged {
                                            if (it.isFocused) {
                                                onRememberFocus(focusKey)
                                                onFocusVodItem(item)
                                            }
                                        }
                                )
                            }
                        }

                        if (allSeries.isNotEmpty()) {
                            item(key = "hdr_mobile_series_sec", span = { GridItemSpan(maxLineSpan) }) {
                                Text(
                                    text = "Series y Novelas (${allSeries.size})",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = XuperGold,
                                    modifier = Modifier.padding(top = 8.dp)
                                )
                            }
                            gridItems(allSeries, key = { "mobile_series_vod_${it.item.id}" }) { match ->
                                val item = match.item
                                val focusKey = "search_vod_${item.id}"
                                XuperPosterCard(
                                    item = item,
                                    onClick = {
                                        onRememberFocus(focusKey)
                                        onOpenDetail(item)
                                    },
                                    width = androidx.compose.ui.unit.Dp.Unspecified,
                                    useGoldBorderOnFocus = true,
                                    isVisibleInViewport = "mobile_series_vod_${item.id}" in visibleGridKeys,
                                    isScrollSettled = isGridSettled,
                                    testTag = "search_result_${item.id}",
                                    modifier = Modifier
                                        .focusRequester(requesterFor(focusKey))
                                        .onFocusChanged {
                                            if (it.isFocused) {
                                                onRememberFocus(focusKey)
                                                onFocusVodItem(item)
                                            }
                                        }
                                )
                            }
                        }
                    } else {
                        if (exactChannels.isNotEmpty() || exactVod.isNotEmpty()) {
                            item(key = "hdr_exact", span = { GridItemSpan(maxLineSpan) }) {
                                Text(
                                    text = "★ Coincidencias exactas (${exactChannels.size + exactVod.size})",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = XuperGold
                                )
                            }
                            gridItems(
                                items = exactChannels,
                                key = { "exact_ch_${it.channel.id}" },
                                span = { GridItemSpan(maxLineSpan) }
                            ) { match ->
                                val ch = match.channel
                                val isFav = ch.id in favoriteIds
                                val focusKey = "search_exact_ch_${ch.id}"
                                XuperTvPillButton(
                                    text = "${ch.name} · Exacta",
                                    icon = if (isFav) Icons.Filled.Star else Icons.Filled.LiveTv,
                                    isSelected = true,
                                    isGoldAccent = true,
                                    onClick = {
                                        onRememberFocus(focusKey)
                                        onPlayChannel(ch)
                                    },
                                    testTag = "search_exact_channel_${ch.id}",
                                    fontSize = 13.5.sp,
                                    horizontalArrangement = Arrangement.Start,
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRequester(requesterFor(focusKey))
                                        .tvSafeDirectionalFocus(
                                            enabled = !isMobile,
                                            onLeft = { focusKeyboardFallback() }
                                        )
                                        .onFocusChanged {
                                            if (it.isFocused) {
                                                onRememberFocus(focusKey)
                                                onFocusLiveChannel(ch)
                                            }
                                        }
                                )
                            }
                            gridItems(exactVod, key = { "exact_vod_${it.item.id}" }) { match ->
                                val item = match.item
                                val focusKey = "search_exact_vod_${item.id}"
                                XuperPosterCard(
                                    item = item,
                                    onClick = {
                                        onRememberFocus(focusKey)
                                        onOpenDetail(item)
                                    },
                                    width = androidx.compose.ui.unit.Dp.Unspecified,
                                    useGoldBorderOnFocus = true,
                                    topLeftBadgeOverride = "EXACTA",
                                    isVisibleInViewport = "exact_vod_${item.id}" in visibleGridKeys,
                                    isScrollSettled = isGridSettled,
                                    testTag = "search_exact_result_${item.id}",
                                    modifier = Modifier
                                        .focusRequester(requesterFor(focusKey))
                                        .tvLeftEdgeBackTo(enabled = !isMobile) {
                                            runCatching { kbFirstAlphaRequester.requestFocus() }
                                        }
                                        .onFocusChanged {
                                            if (it.isFocused) {
                                                onRememberFocus(focusKey)
                                                onFocusVodItem(item)
                                            }
                                        }
                                )
                            }
                        }

                        if (partialChannels.isNotEmpty()) {
                            item(key = "hdr_partial_ch", span = { GridItemSpan(maxLineSpan) }) {
                                Text(
                                    text = if (exactChannels.isNotEmpty()) {
                                        "Otros canales de TV (${partialChannels.size})"
                                    } else {
                                        "Canales de TV (${partialChannels.size})"
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    color = XuperGold,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                            gridItems(
                                items = partialChannels,
                                key = { "partial_ch_${it.channel.id}" },
                                span = { GridItemSpan(maxLineSpan) }
                            ) { match ->
                                val ch = match.channel
                                val isFav = ch.id in favoriteIds
                                val focusKey = "search_ch_${ch.id}"
                                XuperTvPillButton(
                                    text = ch.name,
                                    icon = if (isFav) Icons.Filled.Star else Icons.Filled.LiveTv,
                                    isSelected = isFav,
                                    isGoldAccent = isFav,
                                    onClick = {
                                        onRememberFocus(focusKey)
                                        onPlayChannel(ch)
                                    },
                                    testTag = "search_channel_${ch.id}",
                                    fontSize = 13.sp,
                                    horizontalArrangement = Arrangement.Start,
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRequester(requesterFor(focusKey))
                                        .tvSafeDirectionalFocus(
                                            enabled = !isMobile,
                                            onLeft = { focusKeyboardFallback() }
                                        )
                                        .onFocusChanged {
                                            if (it.isFocused) {
                                                onRememberFocus(focusKey)
                                                onFocusLiveChannel(ch)
                                            }
                                        }
                                )
                            }
                        }

                        if (moviesList.isNotEmpty() || seriesList.isNotEmpty()) {
                            if (moviesList.isNotEmpty()) {
                                item(key = "hdr_movies_sec", span = { GridItemSpan(maxLineSpan) }) {
                                    Text(
                                        text = "Películas (${moviesList.size})",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = XuperGold,
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                }
                                gridItems(moviesList, key = { "movie_vod_${it.item.id}" }) { match ->
                                    val item = match.item
                                    val focusKey = "search_vod_${item.id}"
                                    XuperPosterCard(
                                        item = item,
                                        onClick = {
                                            onRememberFocus(focusKey)
                                            onOpenDetail(item)
                                        },
                                        width = androidx.compose.ui.unit.Dp.Unspecified,
                                        useGoldBorderOnFocus = true,
                                        isVisibleInViewport = "movie_vod_${item.id}" in visibleGridKeys,
                                        isScrollSettled = isGridSettled,
                                        testTag = "search_result_${item.id}",
                                        modifier = Modifier
                                            .focusRequester(requesterFor(focusKey))
                                            .tvLeftEdgeBackTo(enabled = !isMobile) {
                                                runCatching { kbFirstAlphaRequester.requestFocus() }
                                            }
                                            .onFocusChanged {
                                                if (it.isFocused) {
                                                    onRememberFocus(focusKey)
                                                    onFocusVodItem(item)
                                                }
                                            }
                                    )
                                }
                            }

                            if (seriesList.isNotEmpty()) {
                                item(key = "hdr_series_sec", span = { GridItemSpan(maxLineSpan) }) {
                                    Text(
                                        text = "Series y Novelas (${seriesList.size})",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = XuperGold,
                                        modifier = Modifier.padding(top = 8.dp)
                                    )
                                }
                                gridItems(seriesList, key = { "series_vod_${it.item.id}" }) { match ->
                                    val item = match.item
                                    val focusKey = "search_vod_${item.id}"
                                    XuperPosterCard(
                                        item = item,
                                        onClick = {
                                            onRememberFocus(focusKey)
                                            onOpenDetail(item)
                                        },
                                        width = androidx.compose.ui.unit.Dp.Unspecified,
                                        useGoldBorderOnFocus = true,
                                        isVisibleInViewport = "series_vod_${item.id}" in visibleGridKeys,
                                        isScrollSettled = isGridSettled,
                                        testTag = "search_result_${item.id}",
                                        modifier = Modifier
                                            .focusRequester(requesterFor(focusKey))
                                            .tvLeftEdgeBackTo(enabled = !isMobile) {
                                                runCatching { kbFirstAlphaRequester.requestFocus() }
                                            }
                                            .onFocusChanged {
                                                if (it.isFocused) {
                                                    onRememberFocus(focusKey)
                                                    onFocusVodItem(item)
                                                }
                                            }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val isSeasonalSearch = LocalSeasonalPalette.current.isSeasonal
    if (isMobile) {
        val keyboardController = LocalSoftwareKeyboardController.current
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(if (isSeasonalSearch) Color.Transparent else CinemaBackground)
                .padding(horizontal = sidePad, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                XuperIconButton(
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.action_back),
                    onClick = onBack,
                    testTag = "search_back_button"
                )
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    placeholder = { Text("Buscar canal, película o serie…") },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(
                                onClick = onClearSearch,
                                modifier = Modifier.testTag("kb_clear_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Clear,
                                    contentDescription = "Limpiar búsqueda",
                                    tint = TextSecondary
                                )
                            }
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            keyboardController?.hide()
                            onSearchSubmit(query)
                        }
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        focusedBorderColor = XuperGold,
                        unfocusedBorderColor = CinemaBorder,
                        focusedContainerColor = CinemaSurface,
                        unfocusedContainerColor = CinemaSurface
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("search_query_display")
                )
                XuperIconButton(
                    icon = Icons.Filled.Search,
                    contentDescription = "Buscar",
                    isSelected = true,
                    isGoldAccent = true,
                    onClick = {
                        keyboardController?.hide()
                        onSearchSubmit(query)
                    },
                    testTag = "kb_submit_search_button"
                )
            }

            SearchResultsPane(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            )
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .background(if (isSeasonalSearch) Color.Transparent else CinemaBackground)
                .tvHandleBackPress(enabled = true) { onBack() }
                .padding(horizontal = sidePad, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            TvKeyboardPanelWithSubmit(
                query = query,
                placeholder = "Buscar canal, película o serie…",
                isNumericKeyboard = isNumericKeyboard,
                onQueryChange = onQueryChange,
                onClearSearch = onClearSearch,
                onSearchSubmit = onSearchSubmit,
                onToggleKeyboardMode = onToggleKeyboardMode,
                onBack = onBack,
                backFocusRequester = backFocusRequester,
                firstAlphaRequester = kbFirstAlphaRequester,
                onMoveFocusRight = { moveFocusToResultsPane() },
                modifier = Modifier
                    .weight(0.46f)
                    .fillMaxHeight()
            )
            SearchResultsPane(
                modifier = Modifier
                    .weight(0.54f)
                    .fillMaxHeight()
            )
        }
    }
}

@Composable
private fun TvKeyboardPanelWithSubmit(
    query: String,
    placeholder: String,
    isNumericKeyboard: Boolean,
    onQueryChange: (String) -> Unit,
    onClearSearch: () -> Unit,
    onSearchSubmit: (String) -> Unit,
    onToggleKeyboardMode: () -> Unit,
    onBack: () -> Unit,
    backFocusRequester: FocusRequester = remember { FocusRequester() },
    firstAlphaRequester: FocusRequester = remember { FocusRequester() },
    onMoveFocusRight: () -> Boolean = { false },
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(CinemaSurface)
            .border(1.dp, CinemaBorder, RoundedCornerShape(16.dp))
            .focusGroup()
            .padding(14.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Start,
            verticalAlignment = Alignment.CenterVertically
        ) {
            XuperTvPillButton(
                text = stringResource(R.string.action_back),
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                onClick = onBack,
                testTag = "search_back_button",
                fontSize = 12.5.sp,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier
                    .focusRequester(backFocusRequester)
                    .tvSafeDirectionalFocus(onRight = onMoveFocusRight)
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(CinemaVoid)
                .border(1.dp, XuperGold, RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Text(
                text = query.ifEmpty { placeholder },
                style = MaterialTheme.typography.titleMedium,
                color = if (query.isEmpty()) TextMuted else TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("search_query_display")
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            XuperTvPillButton(
                text = "Espacio",
                icon = Icons.Filled.SpaceBar,
                onClick = { onQueryChange("$query ") },
                testTag = "kb_space_button",
                modifier = Modifier.weight(1.25f),
                fontSize = 12.sp,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
            )
            XuperTvPillButton(
                text = "Borrar",
                icon = Icons.AutoMirrored.Filled.Backspace,
                onClick = { if (query.isNotEmpty()) onQueryChange(query.dropLast(1)) },
                testTag = "kb_backspace_button",
                modifier = Modifier.weight(1f),
                fontSize = 12.sp,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
            )
            XuperTvPillButton(
                text = "Limpiar",
                icon = Icons.Filled.Clear,
                onClick = onClearSearch,
                testTag = "kb_clear_button",
                modifier = Modifier
                    .weight(1f)
                    .tvSafeDirectionalFocus(onRight = onMoveFocusRight),
                fontSize = 12.sp,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
            )
        }

        // Combined Numbers (1..0) + Full Alphabet QWERTY + Ñ
        val rows = listOf(
            listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"),
            listOf("Q", "W", "E", "R", "T", "Y", "U", "I", "O", "P"),
            listOf("A", "S", "D", "F", "G", "H", "J", "K", "L", "Ñ"),
            listOf("Z", "X", "C", "V", "B", "N", "M", "-")
        )

        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            rows.forEach { keyRow ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    keyRow.forEachIndexed { colIdx, ch ->
                        val isRightEdge = colIdx == keyRow.lastIndex
                        TvKeyTile(
                            label = ch,
                            onClick = { onQueryChange(query + ch) },
                            modifier = Modifier
                                .weight(1f)
                                .then(if (ch == "Q") Modifier.focusRequester(firstAlphaRequester) else Modifier)
                                .tvSafeDirectionalFocus(enabled = isRightEdge, onRight = onMoveFocusRight)
                        )
                    }
                }
            }
        }

        XuperTvPillButton(
            text = "Buscar",
            icon = Icons.Filled.Search,
            isSelected = true,
            isGoldAccent = true,
            onClick = { onSearchSubmit(query) },
            testTag = "kb_submit_search_button",
            modifier = Modifier
                .fillMaxWidth()
                .tvSafeDirectionalFocus(onRight = onMoveFocusRight),
            fontSize = 13.5.sp,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp)
        )
    }
}

@Composable
private fun TvKeyTile(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .height(38.dp)
            .defaultMinSize(minWidth = 0.dp, minHeight = 36.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (isFocused) XuperCrimson else CinemaSurfaceElevated)
            .border(
                width = if (isFocused) 2.dp else 1.dp,
                color = if (isFocused) FocusRingWhite else CinemaBorder,
                shape = RoundedCornerShape(8.dp)
            )
            .onFocusChanged { isFocused = it.isFocused }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 14.sp,
            style = MaterialTheme.typography.titleSmall,
            color = TextPrimary,
            maxLines = 1,
            softWrap = false
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TvOnScreenUrlKeyboardDialog(
    title: String,
    initialValue: String,
    onConfirm: (String) -> Unit,
    onCancel: () -> Unit
) {
    val confirmFocusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { confirmFocusRequester.requestFocusReliable() }

    var draft by remember(initialValue) { mutableStateOf(initialValue) }
    val urlRows = listOf(
        listOf("h", "t", "p", "s", ":", "/", ".", "-", "_"),
        listOf("a", "b", "c", "d", "e", "f", "g", "i", "j"),
        listOf("k", "l", "m", "n", "o", "q", "r", "u", "v"),
        listOf("w", "x", "y", "z", "0", "1", "2", "3", "4"),
        listOf("5", "6", "7", "8", "9", "?", "=", "&", "%")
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
                .background(CinemaScrimDeep)
                .tvHandleBackPress(enabled = !BuildConfig.IS_MOBILE) { onCancel() }
                .padding(20.dp),
            contentAlignment = Alignment.Center
        ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.90f)
                .fillMaxHeight(0.90f)
                .clip(RoundedCornerShape(16.dp))
                .background(CinemaSurfaceElevated)
                .border(1.dp, CinemaBorder, RoundedCornerShape(16.dp))
                .padding(18.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(CinemaVoid)
                    .border(1.dp, XuperGold, RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Text(
                    text = draft.ifEmpty { "https://" },
                    style = MaterialTheme.typography.bodyLarge,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                XuperTvPillButton(
                    text = "Borrar",
                    onClick = { if (draft.isNotEmpty()) draft = draft.dropLast(1) },
                    testTag = "url_kb_backspace",
                    fontSize = 12.5.sp,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                )
                XuperTvPillButton(
                    text = "https://",
                    onClick = { draft = "https://" },
                    testTag = "url_kb_reset",
                    fontSize = 12.5.sp,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                )
                XuperTvPillButton(
                    text = "Listo",
                    isSelected = true,
                    onClick = { onConfirm(draft) },
                    testTag = "url_kb_confirm",
                    modifier = Modifier.focusRequester(confirmFocusRequester),
                    fontSize = 12.5.sp,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                )
                XuperTvPillButton(
                    text = "Cancelar",
                    onClick = onCancel,
                    testTag = "url_kb_cancel",
                    fontSize = 12.5.sp,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                urlRows.forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        row.forEach { ch ->
                            TvKeyTile(
                                label = ch,
                                onClick = { draft += ch },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
        }
    }
}
