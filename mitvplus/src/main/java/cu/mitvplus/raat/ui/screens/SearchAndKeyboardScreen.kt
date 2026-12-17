package cu.mitvplus.raat.ui.screens

import android.graphics.Bitmap
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SpaceBar
import androidx.compose.material.icons.filled.Star
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.Coil
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import cu.mitvplus.raat.BuildConfig
import cu.mitvplus.raat.R
import cu.mitvplus.raat.data.M3uAndCatalogParser
import cu.mitvplus.raat.data.model.LiveChannel
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.MediaKind
import cu.mitvplus.raat.data.youtube.YouTubeChannelSubscription
import cu.mitvplus.raat.data.youtube.YouTubeVideoItem
import cu.mitvplus.raat.ui.PrecomputedSearchResults
import cu.mitvplus.raat.ui.components.XuperIconButton
import cu.mitvplus.raat.ui.components.XuperPosterCard
import cu.mitvplus.raat.ui.components.XuperTvPillButton
import cu.mitvplus.raat.ui.components.requestFocusReliable
import cu.mitvplus.raat.ui.components.tvHandleBackPress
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
import cu.mitvplus.raat.ui.theme.XuperCrimsonDark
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
    onQueryChange: (String) -> Unit,
    onClearSearch: () -> Unit,
    onSearchSubmit: (String) -> Unit,
    onToggleKeyboardMode: () -> Unit,
    onOpenDetail: (MediaItem) -> Unit,
    onPlayChannel: (LiveChannel) -> Unit,
    onBack: () -> Unit,
    youtubeSubscriptions: List<YouTubeChannelSubscription> = emptyList(),
    onPlayYouTubeVideo: (MediaItem) -> Unit = onOpenDetail,
    onToggleYouTubeSubscription: (channelId: String, handle: String, name: String, avatarUrl: String) -> Unit = { _, _, _, _ -> },
    onDownloadYouTubeVideo: ((MediaItem) -> Unit)? = null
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
    val youtubeResults = remember(precomputedResults, trimmedSubmittedQuery) {
        if (precomputedResults != null && trimmedSubmittedQuery.isNotBlank() && precomputedResults.query == trimmedSubmittedQuery) {
            precomputedResults.youtubeResults
        } else {
            emptyList()
        }
    }
    val totalChannelCount = exactChannels.size + partialChannels.size
    val totalVodCount = exactVod.size + moviesList.size + seriesList.size
    val totalYouTubeCount = youtubeResults.size

    // Stable key of the very first result (exact match first!) so D-pad auto-focuses it on search submit
    val firstResultFocusKey: String? = remember(exactChannels, exactVod, partialChannels, moviesList, seriesList, youtubeResults) {
        when {
            exactChannels.isNotEmpty() -> "search_exact_ch_${exactChannels.first().channel.id}"
            exactVod.isNotEmpty() -> "search_exact_vod_${exactVod.first().item.id}"
            partialChannels.isNotEmpty() -> "search_ch_${partialChannels.first().channel.id}"
            moviesList.isNotEmpty() -> "search_vod_${moviesList.first().item.id}"
            seriesList.isNotEmpty() -> "search_vod_${seriesList.first().item.id}"
            youtubeResults.isNotEmpty() -> "search_yt_${youtubeResults.first().videoId}"
            else -> null
        }
    }

    val resultFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    val backFocusRequester = remember { FocusRequester() }
    val kbFirstAlphaRequester = remember { FocusRequester() }
    val mobileSearchInputRequester = remember { FocusRequester() }
    val suggestionRequesters = remember(suggestions) { List(suggestions.size) { FocusRequester() } }
    var lastFocusedSuggestionIndex by remember { mutableIntStateOf(0) }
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

    fun focusGenresRow(preferredIndex: Int? = null): Boolean {
        if (suggestions.isEmpty()) return false
        val selectedIdx = suggestions.indexOfFirst {
            it.equals(trimmedSubmittedQuery, ignoreCase = true)
        }
        val visibleFirstIdx = suggestionRowState.layoutInfo.visibleItemsInfo.firstOrNull()?.index ?: 0
        val targetIdx = (preferredIndex ?: when {
            selectedIdx >= 0 -> selectedIdx
            lastFocusedSuggestionIndex in suggestions.indices -> lastFocusedSuggestionIndex
            else -> visibleFirstIdx
        }).coerceIn(0, suggestions.lastIndex)

        val immediate = runCatching {
            suggestionRequesters[targetIdx].requestFocus()
            true
        }.getOrDefault(false)
        if (immediate) return true

        if (preferredIndex == null) {
            val anyVisibleIdx = suggestionRowState.layoutInfo.visibleItemsInfo.firstOrNull()?.index
            if (anyVisibleIdx != null && anyVisibleIdx in suggestionRequesters.indices) {
                val visibleOk = runCatching {
                    suggestionRequesters[anyVisibleIdx].requestFocus()
                    true
                }.getOrDefault(false)
                if (visibleOk) return true
            }
        }

        coroutineScope.launch {
            runCatching { suggestionRowState.scrollToItem(targetIdx) }
            withFrameNanos { }
            suggestionRequesters[targetIdx].requestFocusReliable(maxAttempts = 5)
        }
        return true
    }

    fun gridKeyToFocusKey(gridKey: Any): String? {
        val s = gridKey as? String ?: return null
        return when {
            s.startsWith("exact_ch_") -> "search_exact_ch_${s.removePrefix("exact_ch_")}"
            s.startsWith("exact_vod_") -> "search_exact_vod_${s.removePrefix("exact_vod_")}"
            s.startsWith("partial_ch_") -> "search_ch_${s.removePrefix("partial_ch_")}"
            s.startsWith("movie_vod_") -> "search_vod_${s.removePrefix("movie_vod_")}"
            s.startsWith("series_vod_") -> "search_vod_${s.removePrefix("series_vod_")}"
            s.startsWith("mobile_ch_") -> "search_ch_${s.removePrefix("mobile_ch_")}"
            s.startsWith("mobile_movie_vod_") -> "search_vod_${s.removePrefix("mobile_movie_vod_")}"
            s.startsWith("mobile_series_vod_") -> "search_vod_${s.removePrefix("mobile_series_vod_")}"
            s.startsWith("yt_res_") -> "search_yt_${s.removePrefix("yt_res_")}"
            s.startsWith("pop_") -> "search_pop_${s.removePrefix("pop_")}"
            else -> null
        }
    }

    fun moveFocusToResultsPane(fallbackToGenres: Boolean = true): Boolean {
        val preferredKey = when {
            isComputingResults -> null
            trimmedSubmittedQuery.isNotBlank() -> {
                if (isMobile) {
                    val allMatchedChannels = exactChannels + partialChannels
                    val allMovies = exactVod.filter { it.item.kind == MediaKind.MOVIE } + moviesList
                    val allSeries = exactVod.filter { it.item.kind != MediaKind.MOVIE } + seriesList
                    when {
                        allMatchedChannels.isNotEmpty() -> "search_ch_${allMatchedChannels.first().channel.id}"
                        allMovies.isNotEmpty() -> "search_vod_${allMovies.first().item.id}"
                        allSeries.isNotEmpty() -> "search_vod_${allSeries.first().item.id}"
                        youtubeResults.isNotEmpty() -> "search_yt_${youtubeResults.first().videoId}"
                        else -> null
                    }
                } else {
                    firstResultFocusKey
                }
            }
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
                withFrameNanos { }
                if (!requesterFor(preferredKey).requestFocusReliable(maxAttempts = 4)) {
                    if (fallbackToGenres) {
                        focusGenresRow()
                    }
                }
            }
            return true
        }

        return if (fallbackToGenres) {
            focusGenresRow()
        } else {
            // Keep focus where it is (e.g. on genre chip when results are empty/loading)
            true
        }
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
        fun focusGridTarget(target: SearchGridFocusTarget): Boolean {
            val immediate = runCatching {
                requesterFor(target.focusKey).requestFocus()
                true
            }.getOrDefault(false)
            if (immediate) return true
            coroutineScope.launch {
                runCatching { gridState.scrollToItem(target.gridIndex) }
                withFrameNanos { }
                requesterFor(target.focusKey).requestFocusReliable(maxAttempts = 6)
            }
            return true
        }

        fun Modifier.searchGridDpad(
            rowIdx: Int,
            colIdx: Int,
            focusRows: List<List<SearchGridFocusTarget>>
        ): Modifier = onPreviewKeyEvent { keyEvent ->
            val native = keyEvent.nativeKeyEvent
            if (native.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
            when (native.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (rowIdx <= 0) {
                        focusGenresRow()
                    } else {
                        val prevRow = focusRows[rowIdx - 1]
                        focusGridTarget(prevRow[colIdx.coerceAtMost(prevRow.lastIndex)])
                    }
                    true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (rowIdx >= focusRows.lastIndex) {
                        true
                    } else {
                        val nextRow = focusRows[rowIdx + 1]
                        focusGridTarget(nextRow[colIdx.coerceAtMost(nextRow.lastIndex)])
                    }
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (colIdx <= 0) {
                        if (!isMobile) {
                            focusKeyboardFallback()
                        }
                        true
                    } else {
                        focusGridTarget(focusRows[rowIdx][colIdx - 1])
                        true
                    }
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (colIdx >= focusRows[rowIdx].lastIndex) {
                        true
                    } else {
                        focusGridTarget(focusRows[rowIdx][colIdx + 1])
                        true
                    }
                }
                else -> false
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
                itemsIndexed(suggestions) { idx, chip ->
                    val isFirstChip = idx == 0
                    val isLastChip = idx == suggestions.lastIndex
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
                            .focusRequester(suggestionRequesters[idx])
                            .onFocusChanged {
                                if (it.isFocused) {
                                    lastFocusedSuggestionIndex = idx
                                }
                            }
                            .tvSafeDirectionalFocus(
                                enabled = true,
                                onUp = {
                                    if (isMobile) {
                                        runCatching {
                                            mobileSearchInputRequester.requestFocus()
                                            true
                                        }.getOrDefault(true)
                                    } else {
                                        true
                                    }
                                },
                                onDown = {
                                    moveFocusToResultsPane(fallbackToGenres = false)
                                },
                                onLeft = {
                                    if (isFirstChip) {
                                        if (!isMobile) {
                                            focusKeyboardFallback()
                                        }
                                        true
                                    } else {
                                        focusGenresRow(preferredIndex = idx - 1)
                                    }
                                },
                                onRight = {
                                    if (isLastChip) {
                                        true
                                    } else {
                                        focusGenresRow(preferredIndex = idx + 1)
                                    }
                                }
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

                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    val minCellWidth = if (isMobile) 108.dp else 136.dp
                    val colCount = ((maxWidth + 12.dp) / (minCellWidth + 12.dp)).toInt().coerceAtLeast(1)
                    val popularFocusRows = remember(popularItems, colCount) {
                        popularItems.indices.chunked(colCount).map { rowIndices ->
                            rowIndices.map { idx ->
                                SearchGridFocusTarget(
                                    focusKey = "search_pop_${popularItems[idx].id}",
                                    gridIndex = idx
                                )
                            }
                        }
                    }
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Fixed(colCount),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(popularItems.size, key = { idx -> "pop_${popularItems[idx].id}" }) { idx ->
                            val item = popularItems[idx]
                            val focusKey = "search_pop_${item.id}"
                            val rowIdx = idx / colCount
                            val colIdx = idx % colCount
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
                                    .searchGridDpad(rowIdx, colIdx, popularFocusRows)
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
            } else if (totalVodCount == 0 && totalChannelCount == 0 && totalYouTubeCount == 0) {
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
                        text = "Resultados (${totalChannelCount + totalVodCount + totalYouTubeCount})",
                        style = MaterialTheme.typography.headlineSmall,
                        color = TextPrimary
                    )
                }

                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    val minCellWidth = if (isMobile) 114.dp else 136.dp
                    val colCount = ((maxWidth + 12.dp) / (minCellWidth + 12.dp)).toInt().coerceAtLeast(1)

                    val allMatchedChannels = remember(exactChannels, partialChannels) {
                        exactChannels + partialChannels
                    }
                    val allMobileMovies = remember(exactVod, moviesList) {
                        exactVod.filter { it.item.kind == MediaKind.MOVIE } + moviesList
                    }
                    val allMobileSeries = remember(exactVod, seriesList) {
                        exactVod.filter { it.item.kind != MediaKind.MOVIE } + seriesList
                    }

                    val (focusRows, coordByFocusKey) = remember(
                        isMobile,
                        colCount,
                        exactChannels,
                        exactVod,
                        partialChannels,
                        moviesList,
                        seriesList,
                        youtubeResults,
                        allMatchedChannels,
                        allMobileMovies,
                        allMobileSeries
                    ) {
                        val rows = mutableListOf<List<SearchGridFocusTarget>>()
                        val coords = mutableMapOf<String, Pair<Int, Int>>()
                        var gridIdx = 0

                        fun addSingleColumnRow(focusKey: String) {
                            val r = rows.size
                            val target = SearchGridFocusTarget(focusKey = focusKey, gridIndex = gridIdx++)
                            rows.add(listOf(target))
                            coords[focusKey] = r to 0
                        }

                        fun addYouTubeRow(videoId: String) {
                            val r = rows.size
                            val gIdx = gridIdx++
                            val playKey = "search_yt_$videoId"
                            val subKey = "search_yt_sub_$videoId"
                            coords[playKey] = r to 0
                            coords[subKey] = r to 1
                            rows.add(
                                listOf(
                                    SearchGridFocusTarget(focusKey = playKey, gridIndex = gIdx),
                                    SearchGridFocusTarget(focusKey = subKey, gridIndex = gIdx)
                                )
                            )
                        }

                        fun addChunkedRows(keys: List<String>) {
                            keys.chunked(colCount).forEach { chunk ->
                                val r = rows.size
                                val rowTargets = chunk.mapIndexed { c, fk ->
                                    coords[fk] = r to c
                                    SearchGridFocusTarget(focusKey = fk, gridIndex = gridIdx++)
                                }
                                rows.add(rowTargets)
                            }
                        }

                        if (isMobile) {
                            if (allMatchedChannels.isNotEmpty()) {
                                gridIdx++ // hdr_mobile_ch
                                allMatchedChannels.forEach { addSingleColumnRow("search_ch_${it.channel.id}") }
                            }
                            if (allMobileMovies.isNotEmpty()) {
                                gridIdx++ // hdr_mobile_movies_sec
                                addChunkedRows(allMobileMovies.map { "search_vod_${it.item.id}" })
                            }
                            if (allMobileSeries.isNotEmpty()) {
                                gridIdx++ // hdr_mobile_series_sec
                                addChunkedRows(allMobileSeries.map { "search_vod_${it.item.id}" })
                            }
                            if (youtubeResults.isNotEmpty()) {
                                gridIdx++ // hdr_yt_sec
                                youtubeResults.forEach { addYouTubeRow(it.videoId) }
                            }
                        } else {
                            if (exactChannels.isNotEmpty() || exactVod.isNotEmpty()) {
                                gridIdx++ // hdr_exact
                                exactChannels.forEach { addSingleColumnRow("search_exact_ch_${it.channel.id}") }
                                addChunkedRows(exactVod.map { "search_exact_vod_${it.item.id}" })
                            }
                            if (partialChannels.isNotEmpty()) {
                                gridIdx++ // hdr_partial_ch
                                partialChannels.forEach { addSingleColumnRow("search_ch_${it.channel.id}") }
                            }
                            if (moviesList.isNotEmpty()) {
                                gridIdx++ // hdr_movies_sec
                                addChunkedRows(moviesList.map { "search_vod_${it.item.id}" })
                            }
                            if (seriesList.isNotEmpty()) {
                                gridIdx++ // hdr_series_sec
                                addChunkedRows(seriesList.map { "search_vod_${it.item.id}" })
                            }
                            if (youtubeResults.isNotEmpty()) {
                                gridIdx++ // hdr_yt_sec
                                youtubeResults.forEach { addYouTubeRow(it.videoId) }
                            }
                        }
                        rows to coords
                    }

                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Fixed(colCount),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        if (isMobile) {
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
                                    val (r, c) = coordByFocusKey[focusKey] ?: (0 to 0)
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
                                            .searchGridDpad(r, c, focusRows)
                                            .onFocusChanged {
                                                if (it.isFocused) {
                                                    onRememberFocus(focusKey)
                                                }
                                            }
                                    )
                                }
                            }

                            if (allMobileMovies.isNotEmpty()) {
                                item(key = "hdr_mobile_movies_sec", span = { GridItemSpan(maxLineSpan) }) {
                                    Text(
                                        text = "Películas (${allMobileMovies.size})",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = XuperGold,
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                }
                                gridItems(allMobileMovies, key = { "mobile_movie_vod_${it.item.id}" }) { match ->
                                    val item = match.item
                                    val focusKey = "search_vod_${item.id}"
                                    val (r, c) = coordByFocusKey[focusKey] ?: (0 to 0)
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
                                            .searchGridDpad(r, c, focusRows)
                                            .onFocusChanged {
                                                if (it.isFocused) {
                                                    onRememberFocus(focusKey)
                                                    onFocusVodItem(item)
                                                }
                                            }
                                    )
                                }
                            }

                            if (allMobileSeries.isNotEmpty()) {
                                item(key = "hdr_mobile_series_sec", span = { GridItemSpan(maxLineSpan) }) {
                                    Text(
                                        text = "Series y Novelas (${allMobileSeries.size})",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = XuperGold,
                                        modifier = Modifier.padding(top = 8.dp)
                                    )
                                }
                                gridItems(allMobileSeries, key = { "mobile_series_vod_${it.item.id}" }) { match ->
                                    val item = match.item
                                    val focusKey = "search_vod_${item.id}"
                                    val (r, c) = coordByFocusKey[focusKey] ?: (0 to 0)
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
                                            .searchGridDpad(r, c, focusRows)
                                            .onFocusChanged {
                                                if (it.isFocused) {
                                                    onRememberFocus(focusKey)
                                                    onFocusVodItem(item)
                                                }
                                            }
                                    )
                                }
                            }

                            if (youtubeResults.isNotEmpty()) {
                                item(key = "hdr_yt_sec", span = { GridItemSpan(maxLineSpan) }) {
                                    Text(
                                        text = "YouTube (${youtubeResults.size})",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = XuperGold,
                                        modifier = Modifier.padding(top = 8.dp)
                                    )
                                }
                                gridItems(
                                    items = youtubeResults,
                                    key = { "yt_res_${it.videoId}" },
                                    span = { GridItemSpan(maxLineSpan) }
                                ) { yt ->
                                    val playKey = "search_yt_${yt.videoId}"
                                    val subKey = "search_yt_sub_${yt.videoId}"
                                    val (r, _) = coordByFocusKey[playKey] ?: (0 to 0)
                                    val isSubscribed = youtubeSubscriptions.any { sub ->
                                        (yt.channelId.isNotBlank() && sub.channelId.equals(yt.channelId, ignoreCase = true)) ||
                                            (yt.channelHandle.isNotBlank() && sub.handle.equals(yt.channelHandle, ignoreCase = true)) ||
                                            sub.name.equals(yt.channelName, ignoreCase = true)
                                    }
                                    val ytMedia = remember(yt) { yt.toMediaItem() }
                                    SearchYouTubeResultCard(
                                        video = yt,
                                        isSubscribed = isSubscribed,
                                        isMobile = isMobile,
                                        onPlay = {
                                            onRememberFocus(playKey)
                                            onPlayYouTubeVideo(ytMedia)
                                        },
                                        onToggleSubscribe = {
                                            onToggleYouTubeSubscription(
                                                yt.channelId,
                                                yt.channelHandle,
                                                yt.channelName,
                                                yt.channelAvatarUrl
                                            )
                                        },
                                        onDownload = onDownloadYouTubeVideo?.let { dl -> { dl(ytMedia) } },
                                        playModifier = Modifier
                                            .focusRequester(requesterFor(playKey))
                                            .searchGridDpad(r, 0, focusRows)
                                            .onFocusChanged { if (it.isFocused) onRememberFocus(playKey) },
                                        subModifier = Modifier
                                            .focusRequester(requesterFor(subKey))
                                            .searchGridDpad(r, 1, focusRows)
                                            .onFocusChanged { if (it.isFocused) onRememberFocus(subKey) }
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
                                    val (r, c) = coordByFocusKey[focusKey] ?: (0 to 0)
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
                                            .searchGridDpad(r, c, focusRows)
                                            .onFocusChanged {
                                                if (it.isFocused) {
                                                    onRememberFocus(focusKey)
                                                }
                                            }
                                    )
                                }
                                gridItems(exactVod, key = { "exact_vod_${it.item.id}" }) { match ->
                                    val item = match.item
                                    val focusKey = "search_exact_vod_${item.id}"
                                    val (r, c) = coordByFocusKey[focusKey] ?: (0 to 0)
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
                                            .searchGridDpad(r, c, focusRows)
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
                                    val (r, c) = coordByFocusKey[focusKey] ?: (0 to 0)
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
                                            .searchGridDpad(r, c, focusRows)
                                            .onFocusChanged {
                                                if (it.isFocused) {
                                                    onRememberFocus(focusKey)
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
                                        val (r, c) = coordByFocusKey[focusKey] ?: (0 to 0)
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
                                                .searchGridDpad(r, c, focusRows)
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
                                        val (r, c) = coordByFocusKey[focusKey] ?: (0 to 0)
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
                                                .searchGridDpad(r, c, focusRows)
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

                            if (youtubeResults.isNotEmpty()) {
                                item(key = "hdr_yt_sec", span = { GridItemSpan(maxLineSpan) }) {
                                    Text(
                                        text = "YouTube (${youtubeResults.size})",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = XuperGold,
                                        modifier = Modifier.padding(top = 8.dp)
                                    )
                                }
                                gridItems(
                                    items = youtubeResults,
                                    key = { "yt_res_${it.videoId}" },
                                    span = { GridItemSpan(maxLineSpan) }
                                ) { yt ->
                                    val playKey = "search_yt_${yt.videoId}"
                                    val subKey = "search_yt_sub_${yt.videoId}"
                                    val (r, _) = coordByFocusKey[playKey] ?: (0 to 0)
                                    val isSubscribed = youtubeSubscriptions.any { sub ->
                                        (yt.channelId.isNotBlank() && sub.channelId.equals(yt.channelId, ignoreCase = true)) ||
                                            (yt.channelHandle.isNotBlank() && sub.handle.equals(yt.channelHandle, ignoreCase = true)) ||
                                            sub.name.equals(yt.channelName, ignoreCase = true)
                                    }
                                    val ytMedia = remember(yt) { yt.toMediaItem() }
                                    SearchYouTubeResultCard(
                                        video = yt,
                                        isSubscribed = isSubscribed,
                                        isMobile = isMobile,
                                        onPlay = {
                                            onRememberFocus(playKey)
                                            onPlayYouTubeVideo(ytMedia)
                                        },
                                        onToggleSubscribe = {
                                            onToggleYouTubeSubscription(
                                                yt.channelId,
                                                yt.channelHandle,
                                                yt.channelName,
                                                yt.channelAvatarUrl
                                            )
                                        },
                                        onDownload = onDownloadYouTubeVideo?.let { dl -> { dl(ytMedia) } },
                                        playModifier = Modifier
                                            .focusRequester(requesterFor(playKey))
                                            .searchGridDpad(r, 0, focusRows)
                                            .onFocusChanged { if (it.isFocused) onRememberFocus(playKey) },
                                        subModifier = Modifier
                                            .focusRequester(requesterFor(subKey))
                                            .searchGridDpad(r, 1, focusRows)
                                            .onFocusChanged { if (it.isFocused) onRememberFocus(subKey) }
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
                    testTag = "search_back_button",
                    modifier = Modifier.tvSafeDirectionalFocus(
                        enabled = true,
                        onUp = { true },
                        onDown = { focusGenresRow() }
                    )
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
                        .focusRequester(mobileSearchInputRequester)
                        .tvSafeDirectionalFocus(
                            enabled = true,
                            onUp = { true },
                            onDown = { focusGenresRow() }
                        )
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
                    testTag = "kb_submit_search_button",
                    modifier = Modifier.tvSafeDirectionalFocus(
                        enabled = true,
                        onUp = { true },
                        onDown = { focusGenresRow() }
                    )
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
                onMoveFocusToGenres = { focusGenresRow() },
                onMoveFocusRight = { moveFocusToResultsPane(fallbackToGenres = true) },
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

private data class SearchGridFocusTarget(
    val focusKey: String,
    val gridIndex: Int
)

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
    onMoveFocusToGenres: () -> Boolean = { false },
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
                    .tvSafeDirectionalFocus(
                        onUp = { true },
                        onLeft = { true },
                        onRight = onMoveFocusToGenres
                    )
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
                modifier = Modifier
                    .weight(1.25f)
                    .tvSafeDirectionalFocus(onLeft = { true }),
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
                    .tvSafeDirectionalFocus(onRight = onMoveFocusToGenres),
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
            rows.forEachIndexed { rowIdx, keyRow ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    keyRow.forEachIndexed { colIdx, ch ->
                        val isLeftEdge = colIdx == 0
                        val isRightEdge = colIdx == keyRow.lastIndex
                        val rightAction = if (rowIdx == 0) onMoveFocusToGenres else onMoveFocusRight
                        TvKeyTile(
                            label = ch,
                            onClick = { onQueryChange(query + ch) },
                            modifier = Modifier
                                .weight(1f)
                                .then(if (ch == "Q") Modifier.focusRequester(firstAlphaRequester) else Modifier)
                                .tvSafeDirectionalFocus(
                                    enabled = isLeftEdge || isRightEdge,
                                    onLeft = if (isLeftEdge) ({ true }) else null,
                                    onRight = if (isRightEdge) rightAction else null
                                )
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
                .tvSafeDirectionalFocus(
                    onLeft = { true },
                    onDown = { true },
                    onRight = onMoveFocusRight
                ),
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

@Composable
private fun SearchYouTubeResultCard(
    video: YouTubeVideoItem,
    isSubscribed: Boolean,
    isMobile: Boolean,
    onPlay: () -> Unit,
    onToggleSubscribe: () -> Unit,
    onDownload: (() -> Unit)?,
    playModifier: Modifier = Modifier,
    subModifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var isPlayFocused by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(
            onClick = onPlay,
            shape = RoundedCornerShape(12.dp),
            color = if (isPlayFocused) CinemaSurfaceElevated else CinemaSurface,
            border = BorderStroke(
                width = if (isPlayFocused) 2.dp else 1.dp,
                color = if (isPlayFocused) FocusRingWhite else CinemaBorder
            ),
            modifier = playModifier
                .weight(1f)
                .onFocusChanged { isPlayFocused = it.isFocused }
                .testTag("search_yt_${video.videoId}")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(if (isMobile) 124.dp else 136.dp)
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(CinemaVoid),
                    contentAlignment = Alignment.Center
                ) {
                    if (video.thumbnailUrl.isNotBlank()) {
                        val req = remember(video.thumbnailUrl) {
                            ImageRequest.Builder(context)
                                .data(video.thumbnailUrl)
                                .size(320, 180)
                                .crossfade(false)
                                .build()
                        }
                        AsyncImage(
                            model = req,
                            contentDescription = video.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.OndemandVideo,
                            contentDescription = null,
                            tint = XuperGold,
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    val badgeText = if (video.isLiveStream) "EN VIVO" else video.durationLabel
                    if (badgeText.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(4.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(
                                    if (video.isLiveStream) XuperCrimsonBright else CinemaScrimDeep.copy(alpha = 0.88f)
                                )
                                .padding(horizontal = 5.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = video.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val channelLabel = video.channelName.trim()
                    val dateDurationLabel = video.dateAndDurationText()
                    if (channelLabel.isNotBlank() || dateDurationLabel.isNotBlank()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            if (channelLabel.isNotBlank()) {
                                Text(
                                    text = channelLabel,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontSize = 11.5.sp,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                            }
                            if (dateDurationLabel.isNotBlank()) {
                                val suffix = if (channelLabel.isNotBlank()) "· $dateDurationLabel" else dateDurationLabel
                                Text(
                                    text = suffix,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontSize = 11.5.sp,
                                    color = TextSecondary.copy(alpha = 0.90f),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            }
        }

        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            XuperTvPillButton(
                text = if (isSubscribed) "Suscrito" else "Suscribirse",
                icon = if (isSubscribed) Icons.Filled.Check else Icons.Filled.Add,
                isSelected = isSubscribed,
                isGoldAccent = isSubscribed,
                onClick = onToggleSubscribe,
                testTag = "search_yt_sub_${video.videoId}",
                fontSize = 11.5.sp,
                minHeight = if (isMobile) 48.dp else 36.dp,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = subModifier
            )
            if (isMobile && !video.isLiveStream && onDownload != null) {
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(CinemaSurfaceElevated)
                        .border(1.dp, XuperGold.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                        .clickable(onClick = onDownload)
                        .testTag("search_yt_dl_${video.videoId}"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Download,
                        contentDescription = "Descargar video o MP3",
                        tint = XuperGold,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

