package cu.mitvplus.raat.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cu.mitvplus.raat.BuildConfig
import cu.mitvplus.raat.data.AppUpdateUiState
import cu.mitvplus.raat.data.CatalogDiskCache
import cu.mitvplus.raat.data.DefaultFavoriteChannels
import cu.mitvplus.raat.data.DownloadTaskRecord
import cu.mitvplus.raat.data.GitHubUpdateManager
import cu.mitvplus.raat.data.M3uAndCatalogParser
import cu.mitvplus.raat.data.NetworkRepository
import cu.mitvplus.raat.data.PreferencesRepository
import cu.mitvplus.raat.data.SampleCatalogProvider
import cu.mitvplus.raat.data.VodDownloadManager
import cu.mitvplus.raat.data.VodDownloadOption
import cu.mitvplus.raat.data.VodDownloadQueueManager
import cu.mitvplus.raat.data.WatchHistoryHelper
import cu.mitvplus.raat.data.ai.GeminiVodLocalizationRepository
import cu.mitvplus.raat.data.ai.VodAiLocalizationRepository
import cu.mitvplus.raat.data.ai.VodLocalizedEntry
import cu.mitvplus.raat.data.ai.VodSpanishHeuristic
import cu.mitvplus.raat.data.ai.episodeCacheKey
import cu.mitvplus.raat.data.ai.seasonCacheKey
import cu.mitvplus.raat.data.portal.DnsXResolver
import cu.mitvplus.raat.data.portal.LiveHlsBufferInterceptor
import cu.mitvplus.raat.data.portal.PosterRescueResolver
import cu.mitvplus.raat.data.portal.VodMediaCache
import cu.mitvplus.raat.data.tmdb.TmdbMetadataRepository
import cu.mitvplus.raat.data.model.AspectRatioMode
import cu.mitvplus.raat.data.model.CatalogLoadState
import cu.mitvplus.raat.data.model.CatalogRail
import cu.mitvplus.raat.data.model.DnsSystemMode
import cu.mitvplus.raat.data.model.EpisodeItem
import cu.mitvplus.raat.data.model.FavoriteSortOrder
import cu.mitvplus.raat.data.model.HomeTab
import cu.mitvplus.raat.data.model.LiveCategoryInfo
import cu.mitvplus.raat.data.model.LiveChannel
import cu.mitvplus.raat.data.model.M3uAddonSource
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.MediaKind
import cu.mitvplus.raat.data.model.NetworkCheckResult
import cu.mitvplus.raat.data.model.ResolvedStream
import cu.mitvplus.raat.data.model.SubtitleBackground
import cu.mitvplus.raat.data.model.SubtitleColor
import cu.mitvplus.raat.data.model.SubtitleSize
import cu.mitvplus.raat.data.model.UserPreferencesState
import cu.mitvplus.raat.data.model.WatchHistoryEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

sealed interface AppScreen {
    data object Welcome : AppScreen
    data object Home : AppScreen
    data class Detail(val mediaId: String) : AppScreen
    data class SectionExplorer(val tab: HomeTab, val railTitle: String? = null) : AppScreen
    data object Search : AppScreen
    data object LiveTvSearch : AppScreen
    data class Settings(val initialPanel: SettingsPanel = SettingsPanel.PLAYBACK) : AppScreen
    data object Downloads : AppScreen
    data class Player(val target: PlayerTarget) : AppScreen
}

enum class SettingsPanel(val title: String) {
    PLAYBACK("Reproducción y Pantalla"),
    SUBTITLES("Subtítulos y Audio"),
    MY_LIST("Mi Lista e Historial"),
    M3U_SOURCES("Listas IPTV (M3U)"),
    DIAGNOSTICS("Diagnóstico de Red"),
    ABOUT("Acerca de Mi TV +")
}

sealed interface PlayerTarget {
    data class Vod(
        val item: MediaItem,
        val episode: EpisodeItem? = null,
        val startPositionMs: Long = 0L
    ) : PlayerTarget

    data class Live(
        val channel: LiveChannel
    ) : PlayerTarget
}

data class VodDownloadUiState(
    val resolvingKeys: Set<String> = emptySet(),
    val feedbackMessage: String? = null,
    val isErrorFeedback: Boolean = false
)

data class PrecomputedSearchResults(
    val query: String = "",
    val exactChannels: List<M3uAndCatalogParser.RankedChannelMatch> = emptyList(),
    val partialChannels: List<M3uAndCatalogParser.RankedChannelMatch> = emptyList(),
    val exactVod: List<M3uAndCatalogParser.RankedVodMatch> = emptyList(),
    val partialMovies: List<M3uAndCatalogParser.RankedVodMatch> = emptyList(),
    val partialSeries: List<M3uAndCatalogParser.RankedVodMatch> = emptyList()
) {
    val totalCount: Int
        get() = exactChannels.size + partialChannels.size + exactVod.size + partialMovies.size + partialSeries.size
}

data class XuperUiState(
    val backStack: List<AppScreen> = listOf(AppScreen.Welcome),
    val activeTab: HomeTab = HomeTab.FEATURED,
    val activePlayback: PlayerTarget? = null,
    val previousLiveChannel: LiveChannel? = null,
    val catalogState: CatalogLoadState = CatalogLoadState.Loading,
    val vodItems: List<MediaItem> = emptyList(),
    val popularVodItems: List<MediaItem> = emptyList(),
    val portalLiveCategories: List<LiveCategoryInfo> = SampleCatalogProvider.defaultLiveCategories,
    val liveChannels: List<LiveChannel> = SampleCatalogProvider.curatedExtraFeaturedChannels + SampleCatalogProvider.curatedDirectvEspnChannels,
    val visibleLiveChannels: List<LiveChannel> = SampleCatalogProvider.curatedExtraFeaturedChannels + SampleCatalogProvider.curatedDirectvEspnChannels,
    val liveCategoryNames: List<String> = SampleCatalogProvider.defaultLiveCategories.map { it.name },
    val searchableChannels: List<LiveChannel> = SampleCatalogProvider.curatedExtraFeaturedChannels + SampleCatalogProvider.curatedDirectvEspnChannels,
    val selectedLiveChannelId: String = SampleCatalogProvider.curatedExtraFeaturedChannels.first().id,
    val liveCategoryFilter: String = "Todos",
    val liveFavoritesOnly: Boolean = false,
    val liveSearchQuery: String = "",
    val isLoadingLiveCategory: Boolean = false,
    val isSyncingMoreLiveChannels: Boolean = false,
    val livePortalStatusMessage: String? = null,
    val isLoadingDetail: Boolean = false,
    val localizingDetailId: String? = null,
    val searchQuery: String = "",
    val submittedSearchQuery: String = "",
    val searchSubmissionNonce: Int = 0,
    val searchResultsResetNonce: Int = 0,
    val pendingSearchAutoFocus: Boolean = false,
    val remoteSearchResults: List<MediaItem> = emptyList(),
    val precomputedSearchResults: PrecomputedSearchResults = PrecomputedSearchResults(),
    val isSearchingRemote: Boolean = false,
    val isNumericSearchKeyboard: Boolean = false,
    val isNumericLiveSearchKeyboard: Boolean = false,
    val diagnosticResults: List<NetworkCheckResult> = emptyList(),
    val isRunningDiagnostics: Boolean = false,
    val m3uStatusMessage: String? = null,
    val isM3uBusy: Boolean = false,
    val focusRestoreNonce: Int = 0,
    val hasAppliedInitialHomeFocus: Boolean = false,
    val updateState: AppUpdateUiState = AppUpdateUiState(),
    val vodDownloadState: VodDownloadUiState = VodDownloadUiState(),
    val detailRevision: Int = 0
) {
    val currentScreen: AppScreen
        get() = backStack.lastOrNull() ?: AppScreen.Home
}

class XuperViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val prefsRepo = PreferencesRepository(appContext)
    private val networkRepo = NetworkRepository(appContext)
    private val downloadQueue = VodDownloadQueueManager.getInstance(appContext)
    private val aiLocalizationRepo: VodAiLocalizationRepository = GeminiVodLocalizationRepository(appContext.filesDir)
    private val tmdbMetadataRepo = TmdbMetadataRepository(appContext.filesDir)

    val preferences: StateFlow<UserPreferencesState> = prefsRepo.preferencesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = UserPreferencesState()
    )

    val downloadTasks: StateFlow<List<DownloadTaskRecord>> = downloadQueue.tasksFlow

    private val _uiState = MutableStateFlow(XuperUiState())
    val uiState: StateFlow<XuperUiState> = _uiState.asStateFlow()

    private data class TabVodProjection(
        val filtered: List<MediaItem>,
        val heroItems: List<MediaItem>,
        val unseenPool: List<MediaItem>,
        val rails: List<CatalogRail>
    )

    private val knownChannelsById = java.util.concurrent.ConcurrentHashMap<String, LiveChannel>()
    private val portalChannelsByCatId = java.util.concurrent.ConcurrentHashMap<String, List<LiveChannel>>()
    private val portalCategoryFetchedAtMs = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val m3uChannels = java.util.concurrent.CopyOnWriteArrayList<LiveChannel>()
    private val detailCache = java.util.concurrent.ConcurrentHashMap<String, MediaItem>()
    private val defaultFavSeedMutex = Mutex()
    private val vodTabProjections = mutableMapOf<HomeTab, TabVodProjection>()
    private val vodByTab = java.util.concurrent.ConcurrentHashMap<HomeTab, List<MediaItem>>()
    private var projectedVodSource: List<MediaItem>? = null
    private var activeSearchToken: Long = 0L
    private var userToggledLiveFavorites: Boolean = false
    private var searchJob: Job? = null
    private var searchComputeJob: Job? = null
    private var searchableChannelsJob: Job? = null
    private var liveProjectionJob: Job? = null
    private var liveCategoryLoadJob: Job? = null
    private var liveBootstrapJob: Job? = null
    private var m3uRefreshJob: Job? = null
    private var initialCatalogSyncJob: Job? = null
    private var backgroundVodSyncJob: Job? = null
    private val loadedRemoteVodTabs = java.util.concurrent.ConcurrentHashMap.newKeySet<HomeTab>()
    private val attemptedDetailCountryIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val vodTabSessionSyncedAtMs = java.util.concurrent.ConcurrentHashMap<HomeTab, Long>()
    private val liveCategorySessionSyncedAtMs = java.util.concurrent.ConcurrentHashMap<String, Long>()
    @Volatile
    private var liveCategoriesSessionSyncedAtMs: Long = 0L
    private val vodTabLoadJobs = java.util.concurrent.ConcurrentHashMap<HomeTab, Job>()
    private val detailAiLocalizationJobs = java.util.concurrent.ConcurrentHashMap<String, Job>()
    private val detailAiLocalizationSignatures = java.util.concurrent.ConcurrentHashMap<String, String>()
    private var hasBootstrappedLivePortal = false
    private var hasRefreshedInitialM3u = false
    private val liveDiskCachePreloadMutex = Mutex()
    @Volatile
    private var hasPreloadedLiveDiskCache = false
    companion object {
        private const val SESSION_REFRESH_COOLDOWN_MS = 3L * 60_000L
    }

    private val vodDownloadResolveJobs = java.util.concurrent.ConcurrentHashMap<String, Job>()
    private var liveAdjacentPrewarmJob: Job? = null
    private var focusedVodPrewarmJob: Job? = null
    private var focusedLivePrewarmJob: Job? = null
    private var lastUpdateCheckMs: Long = 0L
    private var lastInstallerLaunchMs: Long = 0L
    private val isPlaybackActiveFlow = MutableStateFlow(false)
    private val isPlayerBufferingFlow = MutableStateFlow(false)
    private val homeFocusByTab = java.util.concurrent.ConcurrentHashMap<HomeTab, String>()
    private val detailFocusByMediaId = java.util.concurrent.ConcurrentHashMap<String, String>()
    @Volatile
    private var lastSearchFocusKey: String? = null
    @Volatile
    private var lastExplorerFocusKey: String? = null

    private fun cancelActivePlaybackConnections() {
        LiveHlsBufferInterceptor.resetSession(cancelConnections = true)
        DnsXResolver.cancelPlaybackResolutionCalls()
    }

    private fun cancelBackgroundCatalogSyncForPlayback() {
        initialCatalogSyncJob?.cancel()
        initialCatalogSyncJob = null
        backgroundVodSyncJob?.cancel()
        backgroundVodSyncJob = null
        vodTabLoadJobs.values.forEach { it.cancel() }
        vodTabLoadJobs.clear()
        viewModelScope.launch(Dispatchers.IO) {
            DnsXResolver.cancelCatalogSyncCalls()
        }
    }

    fun reportPlayerBufferingChanged(isBuffering: Boolean) {
        isPlayerBufferingFlow.value = isBuffering
    }

    fun prepareForFullExit() {
        initialCatalogSyncJob?.cancel()
        initialCatalogSyncJob = null
        backgroundVodSyncJob?.cancel()
        backgroundVodSyncJob = null
        vodTabLoadJobs.values.forEach { it.cancel() }
        vodTabLoadJobs.clear()
        liveCategoryLoadJob?.cancel()
        liveCategoryLoadJob = null
        liveBootstrapJob?.cancel()
        liveBootstrapJob = null
        m3uRefreshJob?.cancel()
        m3uRefreshJob = null
        searchJob?.cancel()
        searchJob = null
        searchComputeJob?.cancel()
        searchComputeJob = null
        searchableChannelsJob?.cancel()
        searchableChannelsJob = null
        liveProjectionJob?.cancel()
        liveProjectionJob = null
        liveAdjacentPrewarmJob?.cancel()
        liveAdjacentPrewarmJob = null
        focusedVodPrewarmJob?.cancel()
        focusedVodPrewarmJob = null
        focusedLivePrewarmJob?.cancel()
        focusedLivePrewarmJob = null
        detailAiLocalizationJobs.values.forEach { it.cancel() }
        detailAiLocalizationJobs.clear()
        detailAiLocalizationSignatures.clear()
        isPlaybackActiveFlow.value = false
        isPlayerBufferingFlow.value = false
        _uiState.update { it.copy(activePlayback = null) }
        VodMediaCache.cancelPrewarm()
        cancelActivePlaybackConnections()
        DnsXResolver.cancelCatalogSyncCalls()
    }

    override fun onCleared() {
        super.onCleared()
        VodMediaCache.cancelPrewarm()
        cancelActivePlaybackConnections()
    }

    private suspend fun awaitPlaybackYield() {
        while (isPlaybackActiveFlow.value) {
            delay(400L)
        }
    }

    private suspend fun awaitInitialStreamSettled() {
        var waitedMs = 0L
        while (isPlaybackActiveFlow.value && isPlayerBufferingFlow.value && waitedMs < 4_500L) {
            delay(150L)
            waitedMs += 150L
        }
    }

    init {
        val repoForRefresh = networkRepo
        downloadQueue.urlRefresher = { task ->
            val media = detailCache[task.mediaId] ?: task.toMediaItem()
            val ep = task.toEpisodeItem()
            val resolved = repoForRefresh.resolveVodStream(
                item = media,
                episode = ep,
                preferredHeight = task.heightPx.takeIf { it > 0 } ?: 720,
                trackIndex = null
            ).getOrNull()
            if (resolved != null) {
                val options = VodDownloadManager.resolveDownloadOptions(
                    stream = resolved,
                    client = DnsXResolver.playerStreamOkHttpClient()
                )
                options.firstOrNull { it.heightPx == task.heightPx && it.isHls == task.isHls }
                    ?: VodDownloadManager.selectDefaultDownloadOption(options)
            } else {
                null
            }
        }
        registerChannels(SampleCatalogProvider.curatedExtraFeaturedChannels + SampleCatalogProvider.curatedDirectvEspnChannels)
        scheduleLiveProjectionRecompute()
        viewModelScope.launch {
            prefsRepo.preferencesFlow.collect { prefs ->
                DnsXResolver.setDnsMode(prefs.dnsSystemMode)
                scheduleLiveProjectionRecompute(prefs)
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            PosterRescueResolver.initDiskCache(appContext.filesDir)
            GitHubUpdateManager.cleanupUpdateApks(appContext, deleteAll = true)
            runCatching {
                java.io.File(appContext.filesDir, "epg_cache_v1.json").takeIf { it.exists() }?.delete()
                appContext.cacheDir.listFiles()?.forEach { f ->
                    if (f.isFile && (f.name.startsWith("mv_frag_") || f.name.endsWith(".apk"))) {
                        f.delete()
                    }
                }
                if (!BuildConfig.IS_MOBILE) {
                    java.io.File(appContext.filesDir, "vod_download_queue.json").takeIf { it.exists() }?.delete()
                    if (appContext.cacheDir.usableSpace < 150L * 1024L * 1024L) {
                        java.io.File(appContext.cacheDir, "image_cache").deleteRecursively()
                    }
                }
            }
            // Pre-warm MediaCodecList, DNS, & OkHttp pool off the main thread so first TV launch & first zap are instant
            runCatching {
                DnsXResolver.prewarmHostsAsync(cu.mitvplus.raat.data.portal.MagisPortalClient.INITIAL_HOSTS)
            }
            runCatching {
                android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos
            }
            runCatching {
                DnsXResolver.playerStreamOkHttpClient()
                DnsXResolver.playerVodStreamOkHttpClient()
            }
            if (!hasPreloadedLiveDiskCache) {
                preloadLiveDiskCachesIfNeeded(publishToUi = true)
            }
        }
        loadInitialData()
        viewModelScope.launch {
            delay(if (BuildConfig.IS_MOBILE) 1_500L else 4_500L)
            awaitPlaybackYield()
            checkForUpdates(autoPrompt = true)
        }
    }

    private fun registerChannels(list: List<LiveChannel>) {
        if (list.isEmpty()) return
        for (ch in list) {
            if (!ch.isAdult && !M3uAndCatalogParser.isProhibitedAdultEntry(ch.name, ch.category)) {
                knownChannelsById[ch.id] = ch
            }
        }
        refreshSearchableChannelsAsync()
    }

    private fun refreshSearchableChannelsAsync() {
        val knownSnap = knownChannelsById.values.toList()
        val stateChannels = _uiState.value.liveChannels
        searchableChannelsJob?.cancel()
        searchableChannelsJob = viewModelScope.launch(Dispatchers.Default) {
            val filtered = (stateChannels + knownSnap)
                .distinctBy { it.id }
                .filter { ch ->
                    !ch.isAdult && !M3uAndCatalogParser.isProhibitedAdultEntry(ch.name, ch.category)
                }
            _uiState.update { state ->
                if (state.searchableChannels == filtered) state
                else state.copy(searchableChannels = filtered)
            }
        }
    }

    private fun seedDefaultFavoritesIfNeeded(channels: List<LiveChannel>) {
        if (channels.isEmpty()) return
        viewModelScope.launch {
            defaultFavSeedMutex.withLock {
                val currentPrefs = prefsRepo.preferencesFlow.first()
                val (matchedIds, matchedKeys) = withContext(Dispatchers.Default) {
                    DefaultFavoriteChannels.findNewlyMatchedFavorites(
                        channels = channels,
                        alreadySeededKeys = currentPrefs.seededDefaultFavoriteKeys
                    )
                }
                if (matchedIds.isNotEmpty() || matchedKeys.isNotEmpty()) {
                    prefsRepo.seedDefaultChannelFavorites(matchedIds, matchedKeys)
                    if (!userToggledLiveFavorites &&
                        !_uiState.value.liveFavoritesOnly &&
                        (matchedIds.isNotEmpty() || currentPrefs.favoriteChannelIds.isNotEmpty())
                    ) {
                        _uiState.update { it.copy(liveFavoritesOnly = true) }
                        ensureSelectedLiveChannelInVisibleList()
                    }
                }
            }
        }
    }

    private fun loadInitialData() {
        viewModelScope.launch {
            val prefs = prefsRepo.preferencesFlow.first()
            DnsXResolver.setDnsMode(prefs.dnsSystemMode)
            if (prefs.favoriteChannelIds.isNotEmpty()) {
                _uiState.update { it.copy(liveFavoritesOnly = true) }
            }
            seedDefaultFavoritesIfNeeded(
                SampleCatalogProvider.curatedExtraFeaturedChannels + SampleCatalogProvider.curatedDirectvEspnChannels
            )
            initialCatalogSyncJob?.cancel()
            initialCatalogSyncJob = viewModelScope.launch {
                loadCatalogInternal(initialPrefs = prefs)
            }
        }
    }

    private fun ensureLiveMenuOpened() {
        val hasAnyPortalChannels = portalChannelsByCatId.values.any { it.isNotEmpty() }
        if ((!hasBootstrappedLivePortal || !hasAnyPortalChannels) &&
            liveBootstrapJob?.isActive != true &&
            liveCategoryLoadJob?.isActive != true
        ) {
            bootstrapLivePortal(forceRefresh = false)
        }
        ensureM3uSourcesLoaded()
    }

    fun ensureM3uSourcesLoaded() {
        if (hasRefreshedInitialM3u || m3uRefreshJob?.isActive == true) return
        val sources = preferences.value.installedM3uSources
        if (sources.none { it.isEnabled }) {
            hasRefreshedInitialM3u = true
            return
        }
        m3uRefreshJob?.cancel()
        m3uRefreshJob = viewModelScope.launch {
            refreshEnabledM3uPlaylists(sources, forceRefresh = false)
            hasRefreshedInitialM3u = true
        }
    }

    private suspend fun preloadLiveDiskCachesIfNeeded(
        publishToUi: Boolean
    ): Pair<CatalogDiskCache.LivePortalCacheSnapshot, Boolean> = liveDiskCachePreloadMutex.withLock {
        val diskSnap = withContext(Dispatchers.IO) {
            CatalogDiskCache.readLivePortalCache(appContext.filesDir)
        }
        val m3uSnap = withContext(Dispatchers.IO) {
            CatalogDiskCache.readM3uCache(appContext.filesDir)
        }
        val cachedChannelsBatch = mutableListOf<LiveChannel>()
        if (diskSnap.categories.isNotEmpty() || diskSnap.channelsByCatId.isNotEmpty()) {
            for ((catId, entry) in diskSnap.channelsByCatId) {
                if (portalChannelsByCatId[catId].isNullOrEmpty() && entry.channels.isNotEmpty()) {
                    portalChannelsByCatId[catId] = entry.channels
                    portalCategoryFetchedAtMs[catId] = entry.savedAtMs
                    cachedChannelsBatch += entry.channels
                } else if ((portalCategoryFetchedAtMs[catId] ?: 0L) == 0L && entry.savedAtMs > 0L) {
                    portalCategoryFetchedAtMs[catId] = entry.savedAtMs
                }
            }
        }
        val signature = CatalogDiskCache.computeM3uSignature(preferences.value.installedM3uSources)
        val hasFreshM3uDisk = m3uSnap.channels.isNotEmpty() &&
            m3uSnap.sourceSignature == signature &&
            CatalogDiskCache.isFresh(m3uSnap.savedAtMs)
        if (hasFreshM3uDisk && m3uChannels.isEmpty()) {
            m3uChannels += m3uSnap.channels
            cachedChannelsBatch += m3uSnap.channels
        }
        if (cachedChannelsBatch.isNotEmpty()) {
            registerChannels(cachedChannelsBatch)
            seedDefaultFavoritesIfNeeded(cachedChannelsBatch)
        }
        if (publishToUi && (cachedChannelsBatch.isNotEmpty() || diskSnap.categories.isNotEmpty())) {
            val todosOrAny = portalChannelsByCatId["76182"]
                ?: portalChannelsByCatId.values.firstOrNull { it.isNotEmpty() }
                ?: emptyList()
            val m3uList = m3uChannels.toList()
            val mergedCached = withContext(Dispatchers.Default) {
                (todosOrAny + SampleCatalogProvider.curatedExtraFeaturedChannels + SampleCatalogProvider.curatedDirectvEspnChannels + m3uList)
                    .distinctBy { it.id }
            }
            _uiState.update { state ->
                state.copy(
                    portalLiveCategories = if (diskSnap.categories.isNotEmpty()) diskSnap.categories else state.portalLiveCategories,
                    liveChannels = if (mergedCached.isNotEmpty()) mergedCached else state.liveChannels,
                    livePortalStatusMessage = null
                )
            }
            ensureSelectedLiveChannelInVisibleList()
        }
        hasPreloadedLiveDiskCache = true
        diskSnap to hasFreshM3uDisk
    }

    private fun bootstrapLivePortal(forceRefresh: Boolean = false) {
        liveBootstrapJob?.cancel()
        liveBootstrapJob = viewModelScope.launch {
            val (diskSnap, _) = preloadLiveDiskCachesIfNeeded(publishToUi = true)
            if (!forceRefresh) {
                awaitInitialStreamSettled()
            }
            val nowMs = System.currentTimeMillis()
            val needsSessionCatRefresh = forceRefresh ||
                liveCategoriesSessionSyncedAtMs == 0L ||
                (nowMs - liveCategoriesSessionSyncedAtMs) >= SESSION_REFRESH_COOLDOWN_MS ||
                diskSnap.categories.isEmpty() ||
                !CatalogDiskCache.isFresh(diskSnap.categoriesSavedAtMs, nowMs)

            val cats = if (!needsSessionCatRefresh && diskSnap.categories.isNotEmpty()) {
                diskSnap.categories
            } else {
                val remoteCats = networkRepo.fetchLiveCategories(forceRefresh = true)
                if (remoteCats.isNotEmpty()) {
                    liveCategoriesSessionSyncedAtMs = System.currentTimeMillis()
                    withContext(Dispatchers.IO) {
                        CatalogDiskCache.writeLivePortalCategories(appContext.filesDir, remoteCats)
                    }
                    remoteCats
                } else {
                    diskSnap.categories.ifEmpty { _uiState.value.portalLiveCategories }
                }
            }
            if (cats.isNotEmpty()) {
                hasBootstrappedLivePortal = true
            }
            _uiState.update { it.copy(portalLiveCategories = cats) }
            scheduleLiveProjectionRecompute()

            val activeName = _uiState.value.liveCategoryFilter
            val defaultCat = if (_uiState.value.liveFavoritesOnly) {
                cats.firstOrNull { it.id == "76182" || it.name == "Todos" }
                    ?: cats.firstOrNull { !it.isAddon && !it.isDirectvEspn }
            } else {
                cats.firstOrNull { it.name.equals(activeName, ignoreCase = true) }
                    ?: cats.firstOrNull { it.name == "Todos" }
                    ?: cats.firstOrNull()
            }
            val hasCachedChannels = defaultCat != null && !portalChannelsByCatId[defaultCat.id].isNullOrEmpty()
            val lastCatSessionSync = defaultCat?.let { liveCategorySessionSyncedAtMs[it.id] ?: 0L } ?: 0L
            val needsSessionChannelRefresh = defaultCat != null && (
                forceRefresh ||
                    !hasCachedChannels ||
                    lastCatSessionSync == 0L ||
                    (System.currentTimeMillis() - lastCatSessionSync) >= SESSION_REFRESH_COOLDOWN_MS ||
                    !CatalogDiskCache.isFresh(portalCategoryFetchedAtMs[defaultCat.id] ?: 0L)
                )
            if (defaultCat != null &&
                !defaultCat.isAddon &&
                !defaultCat.isDirectvEspn &&
                needsSessionChannelRefresh
            ) {
                if (!forceRefresh) {
                    awaitInitialStreamSettled()
                }
                startLiveCategoryLoad(
                    catInfo = defaultCat,
                    silent = hasCachedChannels || _uiState.value.activePlayback != null
                )
            }
        }
    }

    fun retryLivePortal() {
        bootstrapLivePortal(forceRefresh = true)
    }

    fun enableLatamIptvBackup() {
        userToggledLiveFavorites = true
        viewModelScope.launch {
            val currentSources = preferences.value.installedM3uSources
            val targetIds = setOf("latam_spa", "sports_iptv")
            val updated = currentSources.map { src ->
                if (src.id in targetIds) src.copy(isEnabled = true) else src
            }
            prefsRepo.saveM3uSources(updated)
            _uiState.update {
                it.copy(
                    liveCategoryFilter = "Todos",
                    liveFavoritesOnly = false,
                    livePortalStatusMessage = null
                )
            }
            refreshEnabledM3uPlaylists(updated, forceRefresh = true)
            ensureSelectedLiveChannelInVisibleList()
        }
    }

    fun finishWelcome() {
        _uiState.update { state ->
            if (state.backStack.size == 1 && state.backStack.first() == AppScreen.Welcome) {
                state.copy(backStack = listOf(AppScreen.Home))
            } else {
                state
            }
        }
    }

    fun selectTab(tab: HomeTab) {
        val prevTab = _uiState.value.activeTab
        if (prevTab == HomeTab.LIVE && tab != HomeTab.LIVE) {
            liveCategoryLoadJob?.cancel()
            liveBootstrapJob?.cancel()
            _uiState.update {
                it.copy(isLoadingLiveCategory = false, isSyncingMoreLiveChannels = false)
            }
        }

        _uiState.update { state ->
            val shouldAutoFocusFavorites =
                tab == HomeTab.LIVE &&
                    state.activeTab != HomeTab.LIVE &&
                    !userToggledLiveFavorites &&
                    preferences.value.favoriteChannelIds.isNotEmpty()
            val updatedFavMode = if (shouldAutoFocusFavorites) true else state.liveFavoritesOnly
            val lastId = preferences.value.lastWatchedChannelId
            val updatedChannelId = if (tab == HomeTab.LIVE && lastId.isNotBlank()) lastId else state.selectedLiveChannelId
            state.copy(
                activeTab = tab,
                liveFavoritesOnly = updatedFavMode,
                selectedLiveChannelId = updatedChannelId
            )
        }
        if (tab == HomeTab.LIVE) {
            cancelBackgroundCatalogSyncForPlayback()
            val prefs = preferences.value
            val lastId = prefs.lastWatchedChannelId
            val lastChannel = if (lastId.isNotBlank()) {
                knownChannelsById[lastId]
                    ?: prefs.recentLiveChannels.firstOrNull { it.id == lastId }
                    ?: _uiState.value.liveChannels.firstOrNull { it.id == lastId }
            } else {
                null
            }
            val targetChannel = lastChannel
                ?: prefs.recentLiveChannels.firstOrNull()
                ?: knownChannelsById[_uiState.value.selectedLiveChannelId]
                ?: visibleLiveChannels().firstOrNull()
                ?: allKnownLiveChannels().firstOrNull()
            if (targetChannel != null) {
                homeFocusByTab[HomeTab.LIVE] = "home_live_ch_${targetChannel.id}"
                openLivePlayback(targetChannel)
            } else {
                ensureSelectedLiveChannelInVisibleList()
            }
            ensureLiveMenuOpened()
        } else {
            ensureVodTabLoaded(tab)
        }
    }

    fun currentHomeFocusKey(tab: HomeTab = _uiState.value.activeTab): String? =
        homeFocusByTab[tab]

    fun rememberHomeFocus(tab: HomeTab, key: String) {
        if (key.isBlank()) return
        homeFocusByTab[tab] = key
    }

    fun currentDetailFocusKey(mediaId: String): String? =
        detailFocusByMediaId[mediaId]

    fun rememberDetailFocus(mediaId: String, key: String) {
        if (mediaId.isBlank() || key.isBlank()) return
        detailFocusByMediaId[mediaId] = key
    }

    fun currentSearchFocusKey(): String? = lastSearchFocusKey

    fun rememberSearchFocus(key: String) {
        if (key.isBlank()) return
        lastSearchFocusKey = key
    }

    fun currentExplorerFocusKey(): String? = lastExplorerFocusKey

    fun rememberExplorerFocus(key: String) {
        if (key.isBlank()) return
        lastExplorerFocusKey = key
    }

    fun consumeInitialHomeFocus() {
        _uiState.update { state ->
            if (state.hasAppliedInitialHomeFocus) state else state.copy(hasAppliedInitialHomeFocus = true)
        }
    }

    fun navigateTo(screen: AppScreen) {
        _uiState.update { state ->
            if (state.currentScreen == screen) state
            else state.copy(backStack = state.backStack + screen)
        }
    }

    fun navigateBack(): Boolean {
        val current = _uiState.value.backStack
        if (current.size <= 1) return false
        val popped = current.lastOrNull()
        val isLeavingSearch = popped is AppScreen.Search || popped is AppScreen.LiveTvSearch
        if (isLeavingSearch) {
            searchJob?.cancel()
            searchComputeJob?.cancel()
            ++activeSearchToken
            lastSearchFocusKey = null
        }
        if (popped is AppScreen.Detail && _uiState.value.activePlayback == null) {
            viewModelScope.launch(Dispatchers.IO) {
                cancelActivePlaybackConnections()
            }
        }
        _uiState.update {
            if (isLeavingSearch) {
                it.copy(
                    backStack = current.dropLast(1),
                    focusRestoreNonce = it.focusRestoreNonce + 1,
                    searchQuery = "",
                    submittedSearchQuery = "",
                    remoteSearchResults = emptyList(),
                    precomputedSearchResults = PrecomputedSearchResults(),
                    pendingSearchAutoFocus = false,
                    searchResultsResetNonce = it.searchResultsResetNonce + 1,
                    isSearchingRemote = false
                )
            } else {
                it.copy(
                    backStack = current.dropLast(1),
                    focusRestoreNonce = it.focusRestoreNonce + 1
                )
            }
        }
        return true
    }

    fun retryCatalogLoad() {
        val currentTab = _uiState.value.activeTab
        if (currentTab == HomeTab.LIVE) {
            retryLivePortal()
        } else {
            ensureVodTabLoaded(currentTab, forceReload = true)
        }
    }

    private fun startContinueWatchingPrewarm(
        prefs: UserPreferencesState,
        seedItems: List<MediaItem> = emptyList(),
        maxEntries: Int? = null
    ): Job? {
        val rawHistoryEntries = prefs.watchHistory.values.sortedByDescending { it.updatedAtMs }
        val historyEntries = if (maxEntries != null && maxEntries > 0) {
            rawHistoryEntries.take(maxEntries)
        } else {
            rawHistoryEntries
        }
        if (historyEntries.isEmpty()) {
            viewModelScope.launch(Dispatchers.IO) {
                runCatching { VodMediaCache.getOrCreateCache(appContext) }
            }
            return null
        }

        val seedById = if (seedItems.isNotEmpty()) seedItems.associateBy { it.id } else emptyMap()
        val resolvedMediaList = historyEntries.mapNotNull { entry ->
            val media = detailCache[entry.mediaId]
                ?: seedById[entry.mediaId]
                ?: findMediaById(entry.mediaId)
                ?: WatchHistoryHelper.toMediaItem(entry)
                ?: return@mapNotNull null
            if (!media.isPortal && !media.isMovieZone && !media.streamUrl.startsWith("http")) {
                return@mapNotNull null
            }
            entry to media
        }
        if (resolvedMediaList.isEmpty()) return null

        val detailNeedsFetch = resolvedMediaList.filter { (_, media) ->
            (media.isPortal || media.isMovieZone) && (
                (media.isSeriesLike && media.seasons.isEmpty()) ||
                    media.posterUrl.isBlank() ||
                    media.synopsis.isBlank() ||
                    media.synopsis.startsWith("Disponible en Mi TV +") ||
                    media.synopsis.startsWith("Disponible en MultiVision") ||
                    media.synopsis.startsWith("Continuar reproducción")
                )
        }
        val detailDeferredMap = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Deferred<MediaItem>>()

        val detailEnrichJob = if (detailNeedsFetch.isNotEmpty()) {
            viewModelScope.launch(Dispatchers.IO) {
                val sem = Semaphore(4)
                detailNeedsFetch.forEach { (_, media) ->
                    val def = kotlinx.coroutines.CompletableDeferred<MediaItem>()
                    detailDeferredMap[media.id] = def
                    launch {
                        val enriched = try {
                            sem.withPermit {
                                if (isPlaybackActiveFlow.value) {
                                    media
                                } else {
                                    withTimeoutOrNull(4_500L) {
                                        networkRepo.fetchMediaDetail(media)
                                    } ?: media
                                }
                            }
                        } catch (ce: CancellationException) {
                            def.complete(media)
                            throw ce
                        } catch (_: Exception) {
                            media
                        }
                        if (enriched != media) {
                            detailCache[enriched.id] = enriched
                            replaceItemInState(enriched)
                        }
                        def.complete(enriched)
                    }
                }
            }
        } else {
            null
        }

        val candidates = resolvedMediaList.map { (entry, media) ->
            val initialEpisode = WatchHistoryHelper.resolveResumeEpisode(media, entry)
            val needsSeasonsBeforeResolve = media.isSeriesLike &&
                media.seasons.isEmpty() &&
                (entry.episodeId.isNullOrBlank() || entry.episodeSeriesId.isBlank())
            val effectiveAudio = prefs.effectivePreferencesForVod(media.id).audioLanguage
            VodMediaCache.PrewarmCandidate(
                mediaId = media.id,
                episodeId = initialEpisode?.id,
                preferredHeight = prefs.preferredResolutionHeight,
                preferredAudioLanguage = effectiveAudio
            ) {
                val itemForResolve = if (needsSeasonsBeforeResolve) {
                    val latestCached = detailCache[media.id]
                    if (latestCached != null && latestCached.seasons.isNotEmpty()) {
                        latestCached
                    } else {
                        detailDeferredMap[media.id]?.await() ?: media
                    }
                } else {
                    detailCache[media.id] ?: media
                }
                val episodeForResolve = WatchHistoryHelper.resolveResumeEpisode(itemForResolve, entry)
                val res = networkRepo.resolveVodStream(
                    item = itemForResolve,
                    episode = episodeForResolve,
                    preferredHeight = prefs.preferredResolutionHeight,
                    trackIndex = null,
                    force = false
                )
                // If detail hydration changed episodeId from initialEpisode, mirror under exact cache key
                val resolvedStream = res.getOrNull()
                if (resolvedStream != null && episodeForResolve?.id != initialEpisode?.id) {
                    VodMediaCache.putCachedResolvedStream(
                        mediaId = itemForResolve.id,
                        episodeId = episodeForResolve?.id,
                        preferredHeight = prefs.preferredResolutionHeight,
                        trackIndex = null,
                        stream = resolvedStream
                    )
                }
                res
            }
        }

        val batchJob = VodMediaCache.startBatchPrewarmAsync(
            context = appContext,
            candidates = candidates,
            onPrepare = {
                withTimeoutOrNull(4_500L) {
                    networkRepo.portalClient.ensureSession()
                }
            }
        )

        return viewModelScope.launch {
            batchJob.join()
            detailEnrichJob?.join()
        }
    }

    private fun startLastLiveChannelPrewarm(prefs: UserPreferencesState): Job? {
        if (isPlaybackActiveFlow.value) return null
        return viewModelScope.launch(Dispatchers.IO) {
            if (isPlaybackActiveFlow.value) return@launch
            val lastId = prefs.lastWatchedChannelId
            var targetChannel = if (lastId.isNotBlank()) {
                knownChannelsById[lastId]
                    ?: prefs.recentLiveChannels.firstOrNull { it.id == lastId }
                    ?: _uiState.value.liveChannels.firstOrNull { it.id == lastId }
            } else {
                null
            }
            if (targetChannel == null) {
                if (!hasPreloadedLiveDiskCache) {
                    preloadLiveDiskCachesIfNeeded(publishToUi = true)
                }
                targetChannel = (if (lastId.isNotBlank()) {
                    knownChannelsById[lastId]
                        ?: _uiState.value.liveChannels.firstOrNull { it.id == lastId }
                } else null)
                    ?: prefs.recentLiveChannels.firstOrNull()
                    ?: knownChannelsById[_uiState.value.selectedLiveChannelId]
                    ?: _uiState.value.visibleLiveChannels.firstOrNull()
                    ?: _uiState.value.liveChannels.firstOrNull()
                    ?: knownChannelsById.values.firstOrNull {
                        !it.isAdult && !M3uAndCatalogParser.isProhibitedAdultEntry(it.name, it.category)
                    }
                    ?: SampleCatalogProvider.curatedExtraFeaturedChannels.firstOrNull()
            }
            if (targetChannel == null || isPlaybackActiveFlow.value) return@launch
            val preferredHeight = prefs.perChannelResolutionHeight[targetChannel.id]
                ?: prefs.preferredResolutionHeight
            val job = VodMediaCache.prewarmLiveChannelAsync(
                channelId = targetChannel.id,
                timeoutMs = 4_500L
            ) {
                if (isPlaybackActiveFlow.value) {
                    Result.failure(CancellationException("Playback started"))
                } else {
                    networkRepo.resolveLiveStream(
                        channel = targetChannel,
                        preferredHeight = preferredHeight,
                        trackIndex = null,
                        force = false
                    )
                }
            }
            job.join()
        }
    }

    private fun partitionSnapshotForMissingTabs(
        snapshot: List<MediaItem>,
        cachedByTab: Map<HomeTab, List<MediaItem>>
    ): MutableMap<HomeTab, List<MediaItem>> {
        val out = linkedMapOf<HomeTab, List<MediaItem>>()
        for (tab in HomeTab.entries) {
            if (tab == HomeTab.LIVE) continue
            val existing = cachedByTab[tab]
            if (!existing.isNullOrEmpty()) {
                out[tab] = existing
            } else {
                out[tab] = when (tab) {
                    HomeTab.FEATURED -> snapshot.filter { HomeTab.FEATURED in it.sections }
                    HomeTab.MOVIES -> snapshot.filter { HomeTab.MOVIES in it.sections }
                    HomeTab.SERIES -> snapshot.filter { HomeTab.SERIES in it.sections }
                    HomeTab.ANIME -> snapshot.filter { HomeTab.ANIME in it.sections }
                    HomeTab.KIDS -> snapshot.filter { HomeTab.KIDS in it.sections }
                    HomeTab.NOVELAS -> snapshot.filter {
                        HomeTab.NOVELAS in it.sections || M3uAndCatalogParser.isNovelaCandidate(it)
                    }
                    HomeTab.LIVE -> emptyList()
                }
            }
        }
        return out
    }

    private fun buildCombinedVodCatalog(byTab: Map<HomeTab, List<MediaItem>>): List<MediaItem> {
        val ordered = buildList {
            for (tab in listOf(
                HomeTab.FEATURED,
                HomeTab.MOVIES,
                HomeTab.SERIES,
                HomeTab.KIDS,
                HomeTab.ANIME,
                HomeTab.NOVELAS
            )) {
                byTab[tab]?.let(::addAll)
            }
        }
        return M3uAndCatalogParser.normalizeCatalogItems(ordered)
    }

    private fun hasInternetNetwork(): Boolean = runCatching {
        val cm = appContext.getSystemService(android.net.ConnectivityManager::class.java) ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(true)

    private suspend fun loadCatalogInternal(
        allowLiveReplacement: Boolean = false,
        initialPrefs: UserPreferencesState? = null
    ) {
        val activeTab = _uiState.value.activeTab.takeIf { it != HomeTab.LIVE } ?: HomeTab.FEATURED
        _uiState.update { it.copy(catalogState = CatalogLoadState.Loading) }

        val identityResetJob = if (!allowLiveReplacement) {
            viewModelScope.launch(Dispatchers.IO) {
                runCatching { networkRepo.resetPortalIdentity() }
            }
        } else {
            null
        }

        val prefsForPrewarm = initialPrefs ?: prefsRepo.preferencesFlow.first()

        val (cachedByTab, vodTabTimestamps) = withContext(Dispatchers.IO) {
            val cached = CatalogDiskCache.readVodTabCatalogs(appContext.filesDir)
            val timestamps = if (cached.isNotEmpty()) CatalogDiskCache.readVodTabTimestamps(appContext.filesDir) else emptyMap()
            cached to timestamps
        }
        val nowMs = System.currentTimeMillis()
        val freshCachedVodTabs = HomeTab.entries
            .filter { tab ->
                tab != HomeTab.LIVE &&
                    CatalogDiskCache.isFresh(vodTabTimestamps[tab.name] ?: 0L, nowMs) &&
                    (cachedByTab[tab]?.size ?: 0) >= 5
            }
            .toSet()
        if (!allowLiveReplacement) {
            loadedRemoteVodTabs.addAll(freshCachedVodTabs)
        }
        val isActiveTabCacheFresh = activeTab in freshCachedVodTabs

        val (initialTabMap, initialBase, initialProjection, initialPopular) = withContext(Dispatchers.Default) {
            val snapshot = if (freshCachedVodTabs.size < HomeTab.entries.count { it != HomeTab.LIVE }) {
                SampleCatalogProvider.loadPortalSnapshot(appContext)
            } else {
                emptyList()
            }
            val partitioned = partitionSnapshotForMissingTabs(snapshot, cachedByTab)
            val normalized = buildCombinedVodCatalog(partitioned)
            val featuredPool = partitioned[HomeTab.FEATURED].orEmpty()
            val featuredProj = buildTabProjection(featuredPool, HomeTab.FEATURED)
            val activePool = partitioned[activeTab].orEmpty()
            val projection = if (activeTab == HomeTab.FEATURED) featuredProj else buildTabProjection(activePool, activeTab)
            val popular = computePopularVodItemsFromPool(featuredProj.filtered)
            listOf(partitioned, normalized, projection, popular)
        }.let { list ->
            @Suppress("UNCHECKED_CAST")
            Tuple4(
                list[0] as Map<HomeTab, List<MediaItem>>,
                list[1] as List<MediaItem>,
                list[2] as TabVodProjection,
                list[3] as List<MediaItem>
            )
        }

        if (prefsForPrewarm.watchHistory.isNotEmpty()) {
            val cwIds = prefsForPrewarm.watchHistory.keys
            initialBase.forEach { item ->
                if (item.id in cwIds) {
                    detailCache[item.id] = item
                }
            }
        }

        if (identityResetJob != null) {
            val splashWaitMs = if (hasInternetNetwork()) 2_800L else 120L
            withTimeoutOrNull(splashWaitMs) {
                identityResetJob.join()
            }
        }

        val continueWatchingPrewarmJob = if (!allowLiveReplacement) {
            startContinueWatchingPrewarm(
                prefs = prefsForPrewarm,
                seedItems = initialBase,
                maxEntries = if (BuildConfig.IS_MOBILE) 6 else 4
            )
        } else {
            null
        }
        val lastLivePrewarmJob = if (!allowLiveReplacement) {
            startLastLiveChannelPrewarm(prefsForPrewarm)
        } else {
            null
        }

        vodByTab.clear()
        vodByTab.putAll(initialTabMap)
        projectedVodSource = initialBase
        vodTabProjections.clear()
        vodTabProjections[activeTab] = initialProjection

        val hydratedBase = initialBase.map { item ->
            val cachedItem = detailCache[item.id] ?: item
            applyCachedMetadata(cachedItem)
        }
        if (hydratedBase !== initialBase) {
            projectedVodSource = hydratedBase
        }

        // Instant UI reveal from local cache/snapshot; remote refresh and prewarming run asynchronously
        _uiState.update {
            it.copy(
                vodItems = hydratedBase,
                popularVodItems = initialPopular.map { applyCachedMetadata(it) },
                catalogState = CatalogLoadState.Ready("Mi TV + · ${hydratedBase.size} títulos")
            )
        }

        val activeSyncedThisSession = (vodTabSessionSyncedAtMs[activeTab] ?: 0L).let {
            it > 0L && (System.currentTimeMillis() - it) < SESSION_REFRESH_COOLDOWN_MS
        }
        val remoteJob = if (allowLiveReplacement || !isActiveTabCacheFresh || !activeSyncedThisSession) {
            viewModelScope.launch {
                fetchAndMergeRemoteVodTab(activeTab, forceUpdateProjection = true)
            }.also {
                vodTabLoadJobs[activeTab] = it
                initialCatalogSyncJob = it
            }
        } else {
            null
        }

        viewModelScope.launch {
            continueWatchingPrewarmJob?.join()
            lastLivePrewarmJob?.join()
            remoteJob?.join()
            scheduleBackgroundVodTabSync()
        }
    }

    private data class Tuple4<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

    private fun scheduleBackgroundVodTabSync() {
        backgroundVodSyncJob?.cancel()
        backgroundVodSyncJob = viewModelScope.launch {
            val syncOrder = listOf(
                HomeTab.MOVIES,
                HomeTab.SERIES,
                HomeTab.KIDS,
                HomeTab.ANIME,
                HomeTab.NOVELAS,
                HomeTab.FEATURED
            )
            for (tab in syncOrder) {
                val lastSynced = vodTabSessionSyncedAtMs[tab] ?: 0L
                val isFreshInSession = lastSynced > 0L && (System.currentTimeMillis() - lastSynced) < SESSION_REFRESH_COOLDOWN_MS
                if (isFreshInSession) continue
                awaitPlaybackYield()
                val existingJob = vodTabLoadJobs[tab]
                if (existingJob?.isActive == true) {
                    existingJob.join()
                    continue
                }
                fetchAndMergeRemoteVodTab(tab, forceUpdateProjection = false)
            }
        }
    }

    private fun ensureVodTabLoaded(tab: HomeTab, forceReload: Boolean = false) {
        if (tab == HomeTab.LIVE) return
        val lastSynced = vodTabSessionSyncedAtMs[tab] ?: 0L
        val syncedRecently = lastSynced > 0L && (System.currentTimeMillis() - lastSynced) < SESSION_REFRESH_COOLDOWN_MS
        if (!forceReload && syncedRecently && tab in loadedRemoteVodTabs) return
        if (!forceReload && vodTabLoadJobs[tab]?.isActive == true) return
        vodTabLoadJobs[tab]?.cancel()
        vodTabLoadJobs[tab] = viewModelScope.launch {
            fetchAndMergeRemoteVodTab(tab, forceUpdateProjection = true)
        }
    }

    private suspend fun fetchAndMergeRemoteVodTab(
        tab: HomeTab,
        forceUpdateProjection: Boolean = false
    ) {
        awaitPlaybackYield()
        val rawFetched = networkRepo.fetchPortalCatalogForTab(tab).getOrElse { err ->
            if (err is CancellationException) throw err
            emptyList()
        }
        if (rawFetched.isEmpty()) return
        val fetched = rawFetched.map { applyCachedMetadata(it) }

        val nowMs = System.currentTimeMillis()
        loadedRemoteVodTabs += tab
        vodTabSessionSyncedAtMs[tab] = nowMs
        fetched.forEach { cacheVodItem(it) }

        val prevTabItems = vodByTab[tab].orEmpty()
        vodByTab[tab] = fetched
        val snapshotByTab = vodByTab.toMap()

        val currentBase = _uiState.value.vodItems
        val combinedResult = withContext(Dispatchers.Default) {
            val combined = buildCombinedVodCatalog(snapshotByTab)
            val tabChanged = prevTabItems.size != fetched.size ||
                prevTabItems.map { it.id to it.railName } != fetched.map { it.id to it.railName }
            val shouldUpdate = tabChanged ||
                combined.size != currentBase.size ||
                combined.map { it.id } != currentBase.map { it.id } ||
                forceUpdateProjection
            if (shouldUpdate) {
                val active = _uiState.value.activeTab.takeIf { it != HomeTab.LIVE } ?: tab
                val featuredPool = snapshotByTab[HomeTab.FEATURED].orEmpty()
                val featuredProj = buildTabProjection(featuredPool, HomeTab.FEATURED)
                val map = buildMap {
                    put(HomeTab.FEATURED, featuredProj)
                    if (tab != HomeTab.FEATURED) {
                        put(tab, buildTabProjection(fetched, tab))
                    }
                    if (active != HomeTab.FEATURED && active != tab) {
                        val activePool = snapshotByTab[active].orEmpty()
                        put(active, buildTabProjection(activePool, active))
                    }
                }
                val popular = computePopularVodItemsFromPool(featuredProj.filtered)
                Triple(combined, map, popular)
            } else {
                Triple(combined, null, null)
            }
        }
        val (combined, projections, updatedPopular) = combinedResult
        withContext(Dispatchers.IO) {
            CatalogDiskCache.writeVodTabCatalog(appContext.filesDir, tab, fetched)
            CatalogDiskCache.markVodTabUpdated(appContext.filesDir, tab, nowMs)
        }
        if (projections != null) {
            projectedVodSource = combined
            vodTabProjections.clear()
            vodTabProjections.putAll(projections)
            _uiState.update {
                it.copy(
                    vodItems = combined,
                    popularVodItems = updatedPopular ?: it.popularVodItems,
                    catalogState = CatalogLoadState.Ready("Catálogo actualizado (${combined.size} títulos)")
                )
            }
        }
    }

    fun cacheVodItem(item: MediaItem) {
        val current = detailCache[item.id]
        if (current == null || (current.seasons.isEmpty() && item.seasons.isNotEmpty())) {
            detailCache[item.id] = applyCachedMetadata(item)
            if (detailCache.size > 2500) {
                val protectedIds = buildSet {
                    addAll(preferences.value.watchHistory.keys)
                    _uiState.value.backStack.forEach { screen ->
                        if (screen is AppScreen.Detail) add(screen.mediaId)
                    }
                    (_uiState.value.activePlayback as? PlayerTarget.Vod)?.let { add(it.item.id) }
                    add(item.id)
                }
                val oldestEvictable = detailCache.keys.firstOrNull { it !in protectedIds }
                    ?: detailCache.keys.firstOrNull()
                if (oldestEvictable != null) detailCache.remove(oldestEvictable)
            }
        }
    }

    fun loadDetailIfNeeded(mediaId: String) {
        val existing = findMediaById(mediaId) ?: return
        val candidate = detailCache[mediaId] ?: existing
        if (candidate != existing) {
            replaceItemInState(candidate)
        }
        if (!candidate.isPortal && !candidate.isMovieZone) return

        val needsCoreMeta = (candidate.isSeriesLike && candidate.seasons.isEmpty()) ||
            candidate.posterUrl.isBlank() ||
            candidate.synopsis.isBlank() ||
            candidate.synopsis.startsWith("Disponible en Mi TV +") ||
            candidate.synopsis.startsWith("Disponible en MultiVision") ||
            candidate.synopsis.startsWith("Continuar reproducción")
        val needsCountryOnly = !needsCoreMeta &&
            candidate.isPortal &&
            candidate.country.isBlank() &&
            attemptedDetailCountryIds.add(mediaId)
        if (!needsCoreMeta && !needsCountryOnly) return

        viewModelScope.launch {
            if (needsCoreMeta) {
                _uiState.update { it.copy(isLoadingDetail = true) }
            }
            try {
                val rawEnriched = networkRepo.fetchMediaDetail(candidate)
                val latestKnown = detailCache[mediaId] ?: candidate
                val enriched = mergeLocalizedTitleWithFetchedDetail(latestKnown, rawEnriched)
                detailCache[mediaId] = enriched
                replaceItemInState(enriched)
                if ((_uiState.value.currentScreen as? AppScreen.Detail)?.mediaId == mediaId) {
                    val cachedTmdb = tmdbMetadataRepo.peekCached(mediaId)
                    val stillNeedsSyn = cachedTmdb?.hasSpanishSynopsis != true &&
                        !VodSpanishHeuristic.isPlaceholderSynopsis(enriched.synopsis) &&
                        VodSpanishHeuristic.needsLocalization("", enriched.synopsis)
                    val seasonNeedsLoc = enriched.seasons.size != latestKnown.seasons.size &&
                        enriched.seasons.isNotEmpty()
                    if (stillNeedsSyn || seasonNeedsLoc || cachedTmdb == null) {
                        ensureVodItemLocalized(enriched, forceRestartIfSignatureChanged = true)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Keep cached/partial candidate on network error without crashing or hanging loader
            } finally {
                if (needsCoreMeta) {
                    _uiState.update { it.copy(isLoadingDetail = false) }
                }
            }
        }
    }

    private fun applyCachedMetadata(item: MediaItem): MediaItem {
        val tmdbMeta = tmdbMetadataRepo.peekCached(item.id)
        val tmdbApplied = tmdbMeta?.applyToMediaItem(item) ?: item
        val needAiTitle = tmdbMeta?.hasSpanishTitle != true &&
            VodSpanishHeuristic.needsLocalization(tmdbApplied.title, "")
        val needAiSynopsis = tmdbMeta?.hasSpanishSynopsis != true &&
            !VodSpanishHeuristic.isPlaceholderSynopsis(tmdbApplied.synopsis) &&
            VodSpanishHeuristic.needsLocalization("", tmdbApplied.synopsis)
        val seasonNeedsAi = tmdbApplied.seasons.any { season ->
            val tmdbSeasonHasSyn = tmdbMeta?.seasonMeta?.get(season.seasonNumber)?.hasSpanishSynopsis == true
            val seasonTitleNeeds = season.displayTitle.isNotBlank() &&
                VodSpanishHeuristic.needsLocalization(season.displayTitle, "")
            val seasonSynNeeds = !tmdbSeasonHasSyn &&
                season.synopsis.isNotBlank() &&
                !VodSpanishHeuristic.isPlaceholderSynopsis(season.synopsis) &&
                VodSpanishHeuristic.needsLocalization("", season.synopsis)
            seasonTitleNeeds || seasonSynNeeds
        }
        if (!needAiTitle && !needAiSynopsis && !seasonNeedsAi) {
            return tmdbApplied
        }
        val aiApplied = aiLocalizationRepo.applyCachedToMediaItem(tmdbApplied)
        return tmdbApplied.copy(
            title = if (needAiTitle) aiApplied.title else tmdbApplied.title,
            alias = if (needAiTitle) aiApplied.alias else tmdbApplied.alias,
            synopsis = if (needAiSynopsis) aiApplied.synopsis else tmdbApplied.synopsis,
            seasons = if (seasonNeedsAi) {
                aiApplied.seasons.mapIndexed { idx, aiSeason ->
                    val baseSeason = tmdbApplied.seasons.getOrNull(idx) ?: return@mapIndexed aiSeason
                    val tmdbSeasonHasSyn = tmdbMeta?.seasonMeta?.get(baseSeason.seasonNumber)?.hasSpanishSynopsis == true
                    aiSeason.copy(
                        synopsis = if (tmdbSeasonHasSyn) baseSeason.synopsis else aiSeason.synopsis
                    )
                }
            } else {
                tmdbApplied.seasons
            }
        )
    }

    private fun mergeLocalizedTitleWithFetchedDetail(
        previous: MediaItem,
        rawEnriched: MediaItem
    ): MediaItem {
        val enriched = applyCachedMetadata(rawEnriched)
        val tmdbMeta = tmdbMetadataRepo.peekCached(rawEnriched.id)
        val titleStillRaw = enriched.title.equals(rawEnriched.title, ignoreCase = true)
        val prevHadTranslatedTitle = !previous.title.equals(rawEnriched.title, ignoreCase = true) &&
            (previous.alias.equals(rawEnriched.title, ignoreCase = true) ||
                !VodSpanishHeuristic.hasClearForeignSignal(previous.title))
        val keepPrevTitle = titleStillRaw && prevHadTranslatedTitle

        val prevHasRealSyn = !VodSpanishHeuristic.isPlaceholderSynopsis(previous.synopsis) &&
            !VodSpanishHeuristic.hasClearForeignSignal(previous.synopsis)
        val enrichedNeedsSyn = VodSpanishHeuristic.isPlaceholderSynopsis(enriched.synopsis) ||
            VodSpanishHeuristic.needsLocalization("", enriched.synopsis)
        val keepPrevSyn = prevHasRealSyn && enrichedNeedsSyn && tmdbMeta?.hasSpanishSynopsis != true

        return enriched.copy(
            title = if (keepPrevTitle) previous.title else enriched.title,
            alias = if (keepPrevTitle) previous.alias.ifBlank { rawEnriched.title } else enriched.alias,
            synopsis = if (keepPrevSyn) previous.synopsis else enriched.synopsis
        )
    }

    fun ensureVodItemLocalized(
        item: MediaItem,
        selectedSeasonNumber: Int? = null,
        forceRestartIfSignatureChanged: Boolean = false
    ) {
        if ((_uiState.value.currentScreen as? AppScreen.Detail)?.mediaId != item.id) return
        val baseSnapshot = detailCache[item.id] ?: item
        val snapshotSeason = selectedSeasonNumber?.let { sNum ->
            baseSnapshot.seasons.firstOrNull { it.seasonNumber == sNum }
        } ?: baseSnapshot.seasons.firstOrNull()

        val tmdbDone = !tmdbMetadataRepo.hasConfiguredApiKey() ||
            tmdbMetadataRepo.wasCheckedRecently(baseSnapshot, snapshotSeason?.seasonNumber)
        val cachedTmdb = tmdbMetadataRepo.peekCached(baseSnapshot.id)
        val mainNeedsAi = (cachedTmdb?.hasSpanishTitle != true &&
            VodSpanishHeuristic.needsLocalization(baseSnapshot.title, "")) ||
            (cachedTmdb?.hasSpanishSynopsis != true &&
                !VodSpanishHeuristic.isPlaceholderSynopsis(baseSnapshot.synopsis) &&
                VodSpanishHeuristic.needsLocalization("", baseSnapshot.synopsis))
        val cachedSeasonHasSyn = snapshotSeason != null &&
            cachedTmdb?.seasonMeta?.get(snapshotSeason.seasonNumber)?.hasSpanishSynopsis == true
        val seasonNeedsAi = snapshotSeason != null &&
            ((snapshotSeason.displayTitle.isNotBlank() &&
                VodSpanishHeuristic.needsLocalization(snapshotSeason.displayTitle, "")) ||
                (!cachedSeasonHasSyn &&
                    snapshotSeason.synopsis.isNotBlank() &&
                    !VodSpanishHeuristic.isPlaceholderSynopsis(snapshotSeason.synopsis) &&
                    VodSpanishHeuristic.needsLocalization("", snapshotSeason.synopsis)))
        if (tmdbDone && !mainNeedsAi && !seasonNeedsAi && !_uiState.value.isLoadingDetail) {
            return
        }

        val jobKey = "${baseSnapshot.id}_${snapshotSeason?.seasonNumber ?: -1}"
        val signature = buildString {
            append(baseSnapshot.title.trim()).append('|')
            append(baseSnapshot.synopsis.trim()).append('|')
            append(snapshotSeason?.displayTitle.orEmpty().trim()).append('|')
            append(snapshotSeason?.synopsis.orEmpty().trim()).append('|')
            append(tmdbDone)
        }
        val activeJob = detailAiLocalizationJobs[jobKey]
        if (activeJob?.isActive == true) {
            if (!forceRestartIfSignatureChanged || detailAiLocalizationSignatures[jobKey] == signature) {
                return
            }
            activeJob.cancel()
        }
        detailAiLocalizationSignatures[jobKey] = signature

        lateinit var launchedJob: Job
        launchedJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                if ((_uiState.value.currentScreen as? AppScreen.Detail)?.mediaId != item.id) {
                    return@launch
                }
                _uiState.update { it.copy(localizingDetailId = item.id) }

                // 1) Immediately query TMDb using the opened card's title & year (no blocking wait)
                val latestStart = detailCache[item.id] ?: item
                val seasonNumForTmdb = selectedSeasonNumber ?: latestStart.seasons.firstOrNull()?.seasonNumber
                val tmdbMeta = if (tmdbMetadataRepo.hasConfiguredApiKey()) {
                    tmdbMetadataRepo.resolveForDetail(latestStart, seasonNumForTmdb)
                } else {
                    tmdbMetadataRepo.peekCached(latestStart.id)
                }
                if ((_uiState.value.currentScreen as? AppScreen.Detail)?.mediaId != item.id) {
                    return@launch
                }

                val currentBase = detailCache[item.id] ?: latestStart
                val tmdbHydrated = tmdbMeta?.applyToMediaItem(currentBase) ?: currentBase
                if (tmdbHydrated != currentBase) {
                    detailCache[tmdbHydrated.id] = tmdbHydrated
                    replaceItemInState(tmdbHydrated)
                }

                val preHydrated = applyCachedMetadata(detailCache[item.id] ?: tmdbHydrated)
                if (preHydrated != tmdbHydrated) {
                    detailCache[preHydrated.id] = preHydrated
                    replaceItemInState(preHydrated)
                }

                if (!aiLocalizationRepo.hasConfiguredApiKey()) {
                    return@launch
                }

                // 2) Only if TMDb lacked Spanish synopsis and portal detail is still loading a placeholder synopsis,
                // wait briefly so Gemini can translate the portal synopsis when it arrives.
                var waitedCycles = 0
                while (tmdbMeta?.hasSpanishSynopsis != true &&
                    _uiState.value.isLoadingDetail &&
                    VodSpanishHeuristic.isPlaceholderSynopsis((detailCache[item.id] ?: preHydrated).synopsis) &&
                    waitedCycles < 15
                ) {
                    if ((_uiState.value.currentScreen as? AppScreen.Detail)?.mediaId != item.id) {
                        return@launch
                    }
                    delay(100L)
                    waitedCycles++
                }
                if ((_uiState.value.currentScreen as? AppScreen.Detail)?.mediaId != item.id) {
                    return@launch
                }

                val latestForAi = applyCachedMetadata(detailCache[item.id] ?: preHydrated)
                if (latestForAi != (detailCache[item.id] ?: preHydrated)) {
                    detailCache[latestForAi.id] = latestForAi
                    replaceItemInState(latestForAi)
                }

                val currentSeason = selectedSeasonNumber?.let { sNum ->
                    latestForAi.seasons.firstOrNull { it.seasonNumber == sNum }
                } ?: latestForAi.seasons.firstOrNull()

                val resolvedEntries = linkedMapOf<String, VodLocalizedEntry>()

                val tmdbHasTitle = tmdbMeta?.hasSpanishTitle == true
                val tmdbHasSynopsis = tmdbMeta?.hasSpanishSynopsis == true
                val needMainTitleAi = !tmdbHasTitle &&
                    VodSpanishHeuristic.needsLocalization(latestForAi.title, "")
                val needMainSynopsisAi = !tmdbHasSynopsis &&
                    !VodSpanishHeuristic.isPlaceholderSynopsis(latestForAi.synopsis) &&
                    VodSpanishHeuristic.needsLocalization("", latestForAi.synopsis)

                if ((needMainTitleAi || needMainSynopsisAi) &&
                    !aiLocalizationRepo.isAlreadyResolvedOutput(latestForAi.id, latestForAi.title, latestForAi.synopsis)
                ) {
                    val mainRes = aiLocalizationRepo.localizeSingle(
                        cacheKey = latestForAi.id,
                        rawTitle = latestForAi.title,
                        rawSynopsis = if (needMainSynopsisAi) latestForAi.synopsis else ""
                    )
                    if (mainRes.isSuccess) {
                        val aiEntry = mainRes.getOrThrow()
                        resolvedEntries[latestForAi.id] = aiEntry.copy(
                            title = if (needMainTitleAi) aiEntry.title else latestForAi.title,
                            synopsis = if (needMainSynopsisAi) aiEntry.synopsis else latestForAi.synopsis
                        )
                    }
                }

                if (currentSeason != null &&
                    (currentSeason.displayTitle.isNotBlank() || currentSeason.synopsis.isNotBlank()) &&
                    (_uiState.value.currentScreen as? AppScreen.Detail)?.mediaId == item.id
                ) {
                    val resolvedMain = resolvedEntries[latestForAi.id]
                    val sKey = seasonCacheKey(latestForAi.id, currentSeason.seasonNumber)
                    val sTitle = currentSeason.displayTitle.ifBlank { resolvedMain?.title ?: latestForAi.title }
                    val sSyn = currentSeason.synopsis.ifBlank { resolvedMain?.synopsis ?: latestForAi.synopsis }
                    val sameAsMain = currentSeason.displayTitle.isBlank() &&
                        (currentSeason.synopsis.isBlank() || currentSeason.synopsis.trim() == latestForAi.synopsis.trim())
                    val tmdbSeasonHasSyn = tmdbMeta?.seasonMeta?.get(currentSeason.seasonNumber)?.hasSpanishSynopsis == true
                    val seasonNeedTitleAi = currentSeason.displayTitle.isNotBlank() &&
                        VodSpanishHeuristic.needsLocalization(sTitle, "")
                    val seasonNeedSynAi = !tmdbSeasonHasSyn &&
                        !VodSpanishHeuristic.isPlaceholderSynopsis(sSyn) &&
                        VodSpanishHeuristic.needsLocalization("", sSyn)
                    if (!sameAsMain &&
                        (seasonNeedTitleAi || seasonNeedSynAi) &&
                        !aiLocalizationRepo.isAlreadyResolvedOutput(sKey, sTitle, sSyn)
                    ) {
                        val seasonRes = aiLocalizationRepo.localizeSingle(
                            cacheKey = sKey,
                            rawTitle = sTitle,
                            rawSynopsis = if (seasonNeedSynAi) sSyn else ""
                        )
                        if (seasonRes.isSuccess) {
                            val sEntry = seasonRes.getOrThrow()
                            resolvedEntries[sKey] = sEntry.copy(
                                title = if (seasonNeedTitleAi) sEntry.title else currentSeason.displayTitle,
                                synopsis = if (seasonNeedSynAi) sEntry.synopsis else currentSeason.synopsis
                            )
                        }
                    }
                }

                if (resolvedEntries.isNotEmpty()) {
                    val latestBase = detailCache[latestForAi.id] ?: latestForAi
                    val updatedItem = applyLocalizedEntriesToMediaItem(latestBase, resolvedEntries)
                    if (updatedItem != latestBase) {
                        detailCache[updatedItem.id] = updatedItem
                        replaceItemInState(updatedItem)
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Keep original metadata on transient translation failures
            } finally {
                detailAiLocalizationJobs.remove(jobKey, launchedJob)
                _uiState.update { state ->
                    val hasActiveForMedia = detailAiLocalizationJobs.entries.any { (k, j) ->
                        k.startsWith("${item.id}_") && j.isActive
                    }
                    if (state.localizingDetailId == item.id && !hasActiveForMedia) {
                        state.copy(localizingDetailId = null)
                    } else {
                        state
                    }
                }
            }
        }
        detailAiLocalizationJobs[jobKey] = launchedJob
    }

    private fun applyLocalizedEntriesToMediaItem(
        item: MediaItem,
        entries: Map<String, VodLocalizedEntry>
    ): MediaItem {
        val mainEntry = entries[item.id]
        val nextTitle = mainEntry?.title?.takeIf { it.isNotBlank() } ?: item.title
        val entryHasRealSynopsis = mainEntry != null &&
            mainEntry.synopsis.isNotBlank() &&
            !VodSpanishHeuristic.isPlaceholderSynopsis(mainEntry.synopsis)
        val itemHasRealSynopsis = item.synopsis.isNotBlank() &&
            !VodSpanishHeuristic.isPlaceholderSynopsis(item.synopsis)
        val nextSynopsis = when {
            entryHasRealSynopsis -> mainEntry.synopsis
            itemHasRealSynopsis -> item.synopsis
            mainEntry?.synopsis?.isNotBlank() == true -> mainEntry.synopsis
            else -> item.synopsis
        }
        val nextAlias = if (!nextTitle.equals(item.title, ignoreCase = true) && item.alias.isBlank()) {
            item.title
        } else {
            item.alias
        }
        val nextSeasons = if (item.seasons.isEmpty()) {
            item.seasons
        } else {
            item.seasons.map { season ->
                val sEntry = entries[seasonCacheKey(item.id, season.seasonNumber)]
                val nextEps = season.episodes.map { ep ->
                    val epEntry = entries[episodeCacheKey(item.id, ep.id)]
                    if (epEntry != null) {
                        val epEntryHasRealSyn = epEntry.synopsis.isNotBlank() &&
                            !VodSpanishHeuristic.isPlaceholderSynopsis(epEntry.synopsis)
                        val epHasRealSyn = ep.synopsis.isNotBlank() &&
                            !VodSpanishHeuristic.isPlaceholderSynopsis(ep.synopsis)
                        ep.copy(
                            title = epEntry.title.ifBlank { ep.title },
                            synopsis = when {
                                epEntryHasRealSyn -> epEntry.synopsis
                                epHasRealSyn -> ep.synopsis
                                else -> epEntry.synopsis.ifBlank { ep.synopsis }
                            }
                        )
                    } else {
                        ep
                    }
                }
                if (sEntry != null || nextEps != season.episodes) {
                    val sEntryHasRealSyn = sEntry != null &&
                        sEntry.synopsis.isNotBlank() &&
                        !VodSpanishHeuristic.isPlaceholderSynopsis(sEntry.synopsis)
                    val sHasRealSyn = season.synopsis.isNotBlank() &&
                        !VodSpanishHeuristic.isPlaceholderSynopsis(season.synopsis)
                    season.copy(
                        displayTitle = sEntry?.title?.takeIf { it.isNotBlank() } ?: season.displayTitle,
                        synopsis = when {
                            sEntryHasRealSyn -> sEntry.synopsis
                            sHasRealSyn -> season.synopsis
                            else -> sEntry?.synopsis?.takeIf { it.isNotBlank() } ?: season.synopsis
                        },
                        episodes = nextEps
                    )
                } else {
                    season
                }
            }
        }
        return item.copy(
            title = nextTitle,
            synopsis = nextSynopsis,
            alias = nextAlias,
            seasons = nextSeasons
        )
    }

    private fun replaceItemInState(updated: MediaItem) {
        vodByTab.forEach { (tab, list) ->
            if (list.any { it.id == updated.id }) {
                vodByTab[tab] = list.map {
                    if (it.id == updated.id) {
                        updated.copy(
                            railName = it.railName,
                            railNames = it.effectiveRailNames,
                            sections = it.sections,
                            country = updated.country.ifBlank { it.country }
                        )
                    } else {
                        it
                    }
                }
            }
        }
        _uiState.update { state ->
            val inVod = state.vodItems.any { it.id == updated.id }
            val inPopular = state.popularVodItems.any { it.id == updated.id }
            val inRemote = state.remoteSearchResults.any { it.id == updated.id }
            val pre = state.precomputedSearchResults
            val inPre = pre.exactVod.any { it.item.id == updated.id } ||
                pre.partialMovies.any { it.item.id == updated.id } ||
                pre.partialSeries.any { it.item.id == updated.id }
            state.copy(
                vodItems = if (inVod) {
                    state.vodItems.map {
                        if (it.id == updated.id) {
                            updated.copy(
                                railName = it.railName,
                                railNames = it.effectiveRailNames,
                                sections = it.sections,
                                country = updated.country.ifBlank { it.country }
                            )
                        } else {
                            it
                        }
                    }
                } else {
                    state.vodItems
                },
                popularVodItems = if (inPopular) {
                    state.popularVodItems.map {
                        if (it.id == updated.id) {
                            updated.copy(
                                railName = it.railName,
                                railNames = it.effectiveRailNames,
                                sections = it.sections,
                                country = updated.country.ifBlank { it.country }
                            )
                        } else {
                            it
                        }
                    }
                } else {
                    state.popularVodItems
                },
                remoteSearchResults = if (inRemote) state.remoteSearchResults.map { if (it.id == updated.id) updated else it } else state.remoteSearchResults,
                precomputedSearchResults = if (inPre) {
                    pre.copy(
                        exactVod = pre.exactVod.map { if (it.item.id == updated.id) it.copy(item = updated) else it },
                        partialMovies = pre.partialMovies.map { if (it.item.id == updated.id) it.copy(item = updated) else it },
                        partialSeries = pre.partialSeries.map { if (it.item.id == updated.id) it.copy(item = updated) else it }
                    )
                } else pre,
                detailRevision = state.detailRevision + 1
            )
        }
    }

    private fun buildTabProjection(tabItems: List<MediaItem>, tab: HomeTab): TabVodProjection {
        val pool = tabItems.filter { item ->
            !item.isAdultContent &&
                !M3uAndCatalogParser.isProhibitedAdultEntry(item.title, item.alias, item.railName)
        }
        val heroItems = M3uAndCatalogParser.selectHeroItems(pool, tab, count = 6)
        val ranked = M3uAndCatalogParser.rankNewestAndPopular(pool, tab)
        val unseenPool = M3uAndCatalogParser.unseenHeroRotation(ranked, heroItems)
        val rails = M3uAndCatalogParser.buildCuratedTabRails(pool, tab)
        return TabVodProjection(
            filtered = pool,
            heroItems = heroItems,
            unseenPool = unseenPool,
            rails = rails
        )
    }

    private fun sourceItemsForTab(tab: HomeTab, fallbackAll: List<MediaItem>): List<MediaItem> {
        val scoped = vodByTab[tab]
        if (!scoped.isNullOrEmpty()) return scoped
        return when (tab) {
            HomeTab.NOVELAS -> fallbackAll.filter {
                HomeTab.NOVELAS in it.sections || M3uAndCatalogParser.isNovelaCandidate(it)
            }
            else -> fallbackAll.filter { tab in it.sections }
        }
    }

    private fun projectionForTab(tab: HomeTab): TabVodProjection {
        val currentItems = _uiState.value.vodItems
        if (projectedVodSource !== currentItems) {
            projectedVodSource = currentItems
            vodTabProjections.clear()
        }
        return vodTabProjections.getOrPut(tab) {
            buildTabProjection(sourceItemsForTab(tab, currentItems), tab)
        }
    }

    fun filteredVodForTab(tab: HomeTab): List<MediaItem> = projectionForTab(tab).filtered

    fun heroItemsForTab(tab: HomeTab): List<MediaItem> = projectionForTab(tab).heroItems

    fun unseenRotationPoolForTab(tab: HomeTab): List<MediaItem> = projectionForTab(tab).unseenPool

    private fun computePopularVodItemsFromPool(pool: List<MediaItem>): List<MediaItem> =
        M3uAndCatalogParser.rankNewestAndPopular(pool, HomeTab.FEATURED)
            .distinctBy { it.id }

    fun popularVodItems(): List<MediaItem> {
        val precomputed = _uiState.value.popularVodItems
        if (precomputed.isNotEmpty()) return precomputed
        val pool = filteredVodForTab(HomeTab.FEATURED)
        return computePopularVodItemsFromPool(pool)
    }

    fun railsForTab(tab: HomeTab): List<CatalogRail> = projectionForTab(tab).rails

    fun findMediaById(mediaId: String): MediaItem? {
        return detailCache[mediaId]
            ?: _uiState.value.vodItems.find { it.id == mediaId }
            ?: _uiState.value.remoteSearchResults.find { it.id == mediaId }
            ?: preferences.value.watchHistory[mediaId]?.let { WatchHistoryHelper.toMediaItem(it) }
    }

    fun prewarmVodDetail(item: MediaItem, episode: EpisodeItem? = null) {
        if (isPlaybackActiveFlow.value) return
        val prefHeight = preferences.value.preferredResolutionHeight
        val prefAudio = preferences.value.effectivePreferencesForVod(item.id).audioLanguage
        VodMediaCache.prewarmVodStreamAsync(
            context = appContext,
            mediaId = item.id,
            episodeId = episode?.id,
            preferredHeight = prefHeight,
            preferredAudioLanguage = prefAudio
        ) {
            networkRepo.resolveVodStream(
                item = item,
                episode = episode,
                preferredHeight = prefHeight,
                trackIndex = null,
                force = false
            )
        }
    }

    fun prewarmNextVodEpisode(item: MediaItem, episode: EpisodeItem) {
        val prefHeight = preferences.value.preferredResolutionHeight
        val prefAudio = preferences.value.effectivePreferencesForVod(item.id).audioLanguage
        VodMediaCache.prewarmNextEpisodeAsync(
            context = appContext,
            mediaId = item.id,
            episodeId = episode.id,
            preferredHeight = prefHeight,
            preferredAudioLanguage = prefAudio
        ) {
            networkRepo.resolveVodStream(
                item = item,
                episode = episode,
                preferredHeight = prefHeight,
                trackIndex = null,
                force = false
            )
        }
    }

    fun prewarmFocusedVodItem(item: MediaItem) {
        if (isPlaybackActiveFlow.value) return
        focusedVodPrewarmJob?.cancel()
        focusedVodPrewarmJob = viewModelScope.launch(Dispatchers.IO) {
            delay(220L)
            if (isPlaybackActiveFlow.value) return@launch
            cacheVodItem(item)
            val candidate = detailCache[item.id] ?: item
            val needsDetail = (candidate.isPortal || candidate.isMovieZone) && (
                (candidate.isSeriesLike && candidate.seasons.isEmpty()) ||
                    candidate.posterUrl.isBlank() ||
                    candidate.synopsis.isBlank() ||
                    candidate.synopsis.startsWith("Disponible en Mi TV +") ||
                    candidate.synopsis.startsWith("Disponible en MultiVision")
                )
            val enriched = if (needsDetail) {
                runCatching { networkRepo.fetchMediaDetail(candidate) }
                    .getOrNull()
                    ?.let { raw -> mergeLocalizedTitleWithFetchedDetail(candidate, raw) }
                    ?.also {
                        detailCache[item.id] = it
                        replaceItemInState(it)
                    } ?: candidate
            } else {
                applyCachedMetadata(candidate)
            }
            if (isPlaybackActiveFlow.value) return@launch
            val history = preferences.value.watchHistory[enriched.id]
            val resumeEp = WatchHistoryHelper.resolveResumeEpisode(enriched, history)
            prewarmVodDetail(enriched, resumeEp)
        }
    }

    fun prewarmFocusedLiveChannel(channel: LiveChannel) {
        if (isPlaybackActiveFlow.value) return
        focusedLivePrewarmJob?.cancel()
        focusedLivePrewarmJob = viewModelScope.launch(Dispatchers.IO) {
            delay(260L)
            if (isPlaybackActiveFlow.value) return@launch
            val prefHeight = preferences.value.perChannelResolutionHeight[channel.id]
                ?: preferences.value.preferredResolutionHeight
            VodMediaCache.prewarmLiveUrlAndDnsAsync(timeoutMs = 3_500L) {
                if (isPlaybackActiveFlow.value) {
                    Result.failure(CancellationException("Playback started"))
                } else {
                    networkRepo.resolveLiveStream(
                        channel = channel,
                        preferredHeight = prefHeight,
                        trackIndex = null,
                        force = false
                    )
                }
            }
        }
    }

    fun openVodPlayback(item: MediaItem, episode: EpisodeItem? = null) {
        focusedVodPrewarmJob?.cancel()
        focusedLivePrewarmJob?.cancel()
        cancelBackgroundCatalogSyncForPlayback()
        if (_uiState.value.activePlayback != null) {
            cancelActivePlaybackConnections()
        }
        isPlayerBufferingFlow.value = true
        isPlaybackActiveFlow.value = true
        cacheVodItem(item)
        val effectiveItem = findMediaById(item.id)?.let { known ->
            if (item.seasons.isEmpty() && known.seasons.isNotEmpty()) known else item
        } ?: item
        val history = preferences.value.watchHistory[effectiveItem.id]
        val episodeToPlay = episode ?: WatchHistoryHelper.resolveResumeEpisode(effectiveItem, history)
        val resumeMs = WatchHistoryHelper.resolveResumePositionMs(history, episodeToPlay)
        VodMediaCache.cancelPrewarm(
            keepVodMediaId = effectiveItem.id,
            keepVodEpisodeId = episodeToPlay?.id
        )
        if ((episodeToPlay != null || effectiveItem.isSeriesLike) &&
            effectiveItem.seasons.isEmpty() &&
            (effectiveItem.isPortal || effectiveItem.isMovieZone)
        ) {
            loadDetailIfNeeded(effectiveItem.id)
        }
        _uiState.update {
            it.copy(
                activePlayback = PlayerTarget.Vod(
                    item = effectiveItem,
                    episode = episodeToPlay,
                    startPositionMs = resumeMs
                )
            )
        }
    }

    fun openLivePlayback(channel: LiveChannel) {
        focusedVodPrewarmJob?.cancel()
        focusedLivePrewarmJob?.cancel()
        liveAdjacentPrewarmJob?.cancel()
        VodMediaCache.cancelPrewarm(keepLiveChannelId = channel.id)
        cancelBackgroundCatalogSyncForPlayback()
        val currentOpen = _uiState.value.activePlayback
        if (currentOpen != null && (currentOpen as? PlayerTarget.Live)?.channel?.id != channel.id) {
            cancelActivePlaybackConnections()
        }
        isPlayerBufferingFlow.value = true
        isPlaybackActiveFlow.value = true
        knownChannelsById[channel.id] = channel
        homeFocusByTab[HomeTab.LIVE] = "home_live_ch_${channel.id}"
        val fallbackRecent = preferences.value.recentLiveChannels.firstOrNull { it.id != channel.id }
        _uiState.update { state ->
            val currentOpenChannel = (state.activePlayback as? PlayerTarget.Live)?.channel
            val prevChannel = when {
                currentOpenChannel != null && currentOpenChannel.id != channel.id -> currentOpenChannel
                state.previousLiveChannel != null && state.previousLiveChannel.id != channel.id -> state.previousLiveChannel
                else -> fallbackRecent
            }
            state.copy(
                selectedLiveChannelId = channel.id,
                previousLiveChannel = prevChannel,
                activePlayback = PlayerTarget.Live(channel)
            )
        }
        viewModelScope.launch {
            prefsRepo.recordLiveChannelWatched(channel)
        }
    }

    fun updateActivePlaybackTarget(target: PlayerTarget) {
        if (_uiState.value.activePlayback != target) {
            liveAdjacentPrewarmJob?.cancel()
            cancelActivePlaybackConnections()
            isPlayerBufferingFlow.value = true
        }
        isPlaybackActiveFlow.value = true
        if (target is PlayerTarget.Live) {
            knownChannelsById[target.channel.id] = target.channel
            homeFocusByTab[HomeTab.LIVE] = "home_live_ch_${target.channel.id}"
            val fallbackRecent = preferences.value.recentLiveChannels.firstOrNull { it.id != target.channel.id }
            _uiState.update { state ->
                val currentOpen = (state.activePlayback as? PlayerTarget.Live)?.channel
                val prevChannel = when {
                    currentOpen != null && currentOpen.id != target.channel.id -> currentOpen
                    state.previousLiveChannel != null && state.previousLiveChannel.id != target.channel.id -> state.previousLiveChannel
                    else -> fallbackRecent
                }
                state.copy(
                    selectedLiveChannelId = target.channel.id,
                    previousLiveChannel = prevChannel,
                    activePlayback = target
                )
            }
            viewModelScope.launch {
                prefsRepo.recordLiveChannelWatched(target.channel)
            }
        } else {
            _uiState.update { state ->
                state.copy(activePlayback = target)
            }
        }
    }

    fun closePlayer() {
        val closingTarget = _uiState.value.activePlayback
        val closingLiveChannel = (closingTarget as? PlayerTarget.Live)?.channel
        liveAdjacentPrewarmJob?.cancel()
        liveAdjacentPrewarmJob = null
        isPlaybackActiveFlow.value = false
        isPlayerBufferingFlow.value = false
        cancelActivePlaybackConnections()
        if (closingLiveChannel != null) {
            knownChannelsById[closingLiveChannel.id] = closingLiveChannel
            homeFocusByTab[HomeTab.LIVE] = "home_live_ch_${closingLiveChannel.id}"
        }
        _uiState.update { state ->
            state.copy(
                selectedLiveChannelId = closingLiveChannel?.id ?: state.selectedLiveChannelId,
                activePlayback = null,
                focusRestoreNonce = state.focusRestoreNonce + 1
            )
        }
        if (closingTarget is PlayerTarget.Vod) {
            viewModelScope.launch {
                val latestPrefs = prefsRepo.preferencesFlow.first()
                startContinueWatchingPrewarm(
                    prefs = latestPrefs,
                    seedItems = _uiState.value.vodItems,
                    maxEntries = 2
                )
            }
        }
    }

    suspend fun resolvePlayback(
        target: PlayerTarget,
        preferredHeight: Int,
        trackIndex: Int? = null,
        force: Boolean = false,
        autoResetOnBlock: Boolean = false
    ): Result<ResolvedStream> {
        if (autoResetOnBlock) {
            detailCache.clear()
        }
        return when (target) {
            is PlayerTarget.Vod -> networkRepo.resolveVodStream(
                item = target.item,
                episode = target.episode,
                preferredHeight = preferredHeight,
                trackIndex = trackIndex,
                force = force,
                autoResetOnBlock = autoResetOnBlock
            )
            is PlayerTarget.Live -> networkRepo.resolveLiveStream(
                channel = target.channel,
                preferredHeight = preferredHeight,
                trackIndex = trackIndex,
                force = force,
                autoResetOnBlock = autoResetOnBlock
            )
        }
    }

    fun prewarmAdjacentLiveChannels(currentChannelId: String) {
        val visible = _uiState.value.visibleLiveChannels.ifEmpty { visibleLiveChannels() }
        if (visible.size <= 1) return
        val idx = visible.indexOfFirst { it.id == currentChannelId }
        if (idx < 0) return
        val nextChannel = visible[(idx + 1) % visible.size]
        val prevChannel = visible[(idx - 1 + visible.size) % visible.size]
        val candidates = listOf(nextChannel, prevChannel).distinctBy { it.id }
            .filter { it.id != currentChannelId }
        if (candidates.isEmpty()) return
        liveAdjacentPrewarmJob?.cancel()
        liveAdjacentPrewarmJob = viewModelScope.launch(Dispatchers.IO) {
            delay(450L)
            for (ch in candidates) {
                if (!isPlaybackActiveFlow.value || isPlayerBufferingFlow.value) break
                val prefH = preferences.value.perChannelResolutionHeight[ch.id]
                    ?: preferences.value.preferredResolutionHeight
                runCatching {
                    networkRepo.resolveLiveStream(
                        channel = ch,
                        preferredHeight = prefH,
                        trackIndex = null,
                        force = false
                    )
                }
            }
        }
    }

    fun selectLiveChannel(channel: LiveChannel) {
        knownChannelsById[channel.id] = channel
        _uiState.update { it.copy(selectedLiveChannelId = channel.id) }
        viewModelScope.launch {
            prefsRepo.recordLiveChannelWatched(channel)
        }
    }

    private fun computeVisibleLiveChannelsSnapshot(
        state: XuperUiState,
        prefs: UserPreferencesState,
        knownSnap: List<LiveChannel>,
        m3uSnap: List<LiveChannel>,
        portalCatsSnap: Map<String, List<LiveChannel>>
    ): List<LiveChannel> {
        val query = state.liveSearchQuery.trim()

        if (state.liveFavoritesOnly) {
            val favPool = knownSnap.filter { ch ->
                ch.id in prefs.favoriteChannelIds &&
                    (query.isBlank() ||
                        ch.name.contains(query, ignoreCase = true) ||
                        ch.category.contains(query, ignoreCase = true))
            }
            return when (prefs.favoriteSortOrder) {
                FavoriteSortOrder.BY_NAME_ASC -> favPool.sortedBy { it.name.lowercase() }
                FavoriteSortOrder.BY_NAME_DESC -> favPool.sortedByDescending { it.name.lowercase() }
                FavoriteSortOrder.BY_NUMBER -> favPool.sortedBy { it.number }
            }
        }

        val activeCatInfo = state.portalLiveCategories.firstOrNull {
            it.name.equals(state.liveCategoryFilter, ignoreCase = true)
        }

        val baseList: List<LiveChannel> = when {
            activeCatInfo?.isAddon == true -> m3uSnap
            activeCatInfo?.isDirectvEspn == true -> SampleCatalogProvider.curatedDirectvEspnChannels
            state.liveCategoryFilter.equals("Todos", ignoreCase = true) -> {
                val todosPortal = portalCatsSnap["76182"].orEmpty()
                (todosPortal + state.liveChannels + SampleCatalogProvider.curatedExtraFeaturedChannels + SampleCatalogProvider.curatedDirectvEspnChannels + m3uSnap)
                    .distinctBy { it.id }
            }
            else -> {
                val portalSpecific = activeCatInfo?.let { portalCatsSnap[it.id].orEmpty() }.orEmpty()
                val allPooled = (
                    portalCatsSnap["76182"].orEmpty() +
                        state.liveChannels +
                        knownSnap +
                        SampleCatalogProvider.curatedExtraFeaturedChannels +
                        SampleCatalogProvider.curatedDirectvEspnChannels +
                        m3uSnap
                    ).distinctBy { it.id }
                val inferredMatches = allPooled.filter { ch ->
                    M3uAndCatalogParser.channelMatchesCategory(ch, state.liveCategoryFilter)
                }
                (portalSpecific + inferredMatches).distinctBy { it.id }
            }
        }

        return baseList.filter { ch ->
            val adultPass = !ch.isAdult && !M3uAndCatalogParser.isProhibitedAdultEntry(ch.name, ch.category)
            val queryPass = query.isBlank() ||
                ch.name.contains(query, ignoreCase = true) ||
                ch.category.contains(query, ignoreCase = true)
            adultPass && queryPass
        }
    }

    private fun computeLiveCategoriesSnapshot(
        portalCategories: List<LiveCategoryInfo>,
        knownSnap: List<LiveChannel>,
        m3uSnap: List<LiveChannel>
    ): List<String> {
        val portalCatNames = portalCategories
            .filterNot { it.id == "76208" || M3uAndCatalogParser.isProhibitedAdultText(it.name) }
            .map { it.name }
        val knownExisting = portalCatNames.map { M3uAndCatalogParser.normalizeForSearch(it) }.toSet()
        val extraChannelCats = (knownSnap + m3uSnap)
            .filterNot { it.isAdult || M3uAndCatalogParser.isProhibitedAdultEntry(it.name, it.category) }
            .map { M3uAndCatalogParser.inferChannelCategory(it.name, it.category) }
            .filter { cat ->
                cat.isNotBlank() &&
                    !cat.equals("Todos", ignoreCase = true) &&
                    !cat.equals("General", ignoreCase = true) &&
                    M3uAndCatalogParser.normalizeForSearch(cat) !in knownExisting &&
                    !M3uAndCatalogParser.isProhibitedAdultText(cat)
            }
        return (portalCatNames + extraChannelCats).distinct()
    }

    private fun scheduleLiveProjectionRecompute(prefsOverride: UserPreferencesState? = null) {
        liveProjectionJob?.cancel()
        liveProjectionJob = viewModelScope.launch(Dispatchers.Default) {
            val stateSnap = _uiState.value
            val prefsSnap = prefsOverride ?: preferences.value
            val knownSnap = knownChannelsById.values.toList()
            val m3uSnap = m3uChannels.toList()
            val portalCatsSnap = portalChannelsByCatId.toMap()
            val visible = computeVisibleLiveChannelsSnapshot(
                state = stateSnap,
                prefs = prefsSnap,
                knownSnap = knownSnap,
                m3uSnap = m3uSnap,
                portalCatsSnap = portalCatsSnap
            )
            val cats = computeLiveCategoriesSnapshot(
                portalCategories = stateSnap.portalLiveCategories,
                knownSnap = knownSnap,
                m3uSnap = m3uSnap
            )
            _uiState.update { cur ->
                val nextSelected = if (visible.isNotEmpty() && visible.none { it.id == cur.selectedLiveChannelId }) {
                    visible.first().id
                } else {
                    cur.selectedLiveChannelId
                }
                if (cur.visibleLiveChannels == visible &&
                    cur.liveCategoryNames == cats &&
                    cur.selectedLiveChannelId == nextSelected
                ) {
                    cur
                } else {
                    cur.copy(
                        visibleLiveChannels = visible,
                        liveCategoryNames = cats,
                        selectedLiveChannelId = nextSelected
                    )
                }
            }
        }
    }

    fun visibleLiveChannels(): List<LiveChannel> {
        return computeVisibleLiveChannelsSnapshot(
            state = _uiState.value,
            prefs = preferences.value,
            knownSnap = knownChannelsById.values.toList(),
            m3uSnap = m3uChannels.toList(),
            portalCatsSnap = portalChannelsByCatId.toMap()
        )
    }

    fun allKnownLiveChannels(): List<LiveChannel> {
        return (visibleLiveChannels() + knownChannelsById.values.toList())
            .distinctBy { it.id }
            .filter { ch ->
                !ch.isAdult &&
                    !M3uAndCatalogParser.isProhibitedAdultEntry(ch.name, ch.category)
            }
    }

    private fun ensureSelectedLiveChannelInVisibleList() {
        scheduleLiveProjectionRecompute()
        val visible = visibleLiveChannels()
        if (visible.isNotEmpty() && visible.none { it.id == _uiState.value.selectedLiveChannelId }) {
            _uiState.update { it.copy(selectedLiveChannelId = visible.first().id) }
        }
    }

    fun liveCategories(): List<String> {
        return computeLiveCategoriesSnapshot(
            portalCategories = _uiState.value.portalLiveCategories,
            knownSnap = knownChannelsById.values.toList(),
            m3uSnap = m3uChannels.toList()
        )
    }

    fun setLiveCategoryFilter(category: String) {
        userToggledLiveFavorites = true
        _uiState.update { it.copy(liveCategoryFilter = category, liveFavoritesOnly = false) }
        val catInfo = _uiState.value.portalLiveCategories.firstOrNull {
            it.name.equals(category, ignoreCase = true)
        }
        val cached = if (catInfo != null) portalChannelsByCatId[catInfo.id] else null
        val hasCached = !cached.isNullOrEmpty()
        val lastSessionSync = catInfo?.let { liveCategorySessionSyncedAtMs[it.id] ?: 0L } ?: 0L
        val syncedRecently = lastSessionSync > 0L && (System.currentTimeMillis() - lastSessionSync) < SESSION_REFRESH_COOLDOWN_MS
        val isFresh = catInfo != null &&
            hasCached &&
            syncedRecently &&
            CatalogDiskCache.isFresh(portalCategoryFetchedAtMs[catInfo.id] ?: 0L)
        if (catInfo != null &&
            !catInfo.isAddon &&
            !catInfo.isDirectvEspn &&
            !isFresh
        ) {
            scheduleLiveProjectionRecompute()
            startLiveCategoryLoad(catInfo, silent = hasCached)
        } else {
            ensureSelectedLiveChannelInVisibleList()
        }
    }

    private fun startLiveCategoryLoad(catInfo: LiveCategoryInfo, silent: Boolean) {
        liveCategoryLoadJob?.cancel()
        liveCategoryLoadJob = viewModelScope.launch {
            loadLiveCategoryFromPortal(catInfo, silent)
        }
    }

    private suspend fun loadLiveCategoryFromPortal(catInfo: LiveCategoryInfo, silent: Boolean) {
        _uiState.update {
            it.copy(
                isLoadingLiveCategory = !silent,
                isSyncingMoreLiveChannels = true,
                livePortalStatusMessage = null
            )
        }
        var lastEmittedSize = 0
        val res = networkRepo.fetchLiveChannelsForCategory(
            category = catInfo,
            shouldPause = {
                (isPlaybackActiveFlow.value && _uiState.value.activePlayback is PlayerTarget.Vod) ||
                    (isPlaybackActiveFlow.value && isPlayerBufferingFlow.value)
            },
            onPageLoaded = { partialList ->
                if (partialList.isNotEmpty()) {
                    val isFirstBatch = lastEmittedSize == 0
                    val enoughDelta = partialList.size - lastEmittedSize >= 400
                    if (!isFirstBatch && !enoughDelta) {
                        return@fetchLiveChannelsForCategory
                    }
                    lastEmittedSize = partialList.size
                    portalChannelsByCatId[catInfo.id] = partialList
                    registerChannels(partialList)
                    seedDefaultFavoritesIfNeeded(partialList)
                    val todosPortal = portalChannelsByCatId["76182"].orEmpty()
                    val m3uSnap = m3uChannels.toList()
                    val mergedForState = withContext(Dispatchers.Default) {
                        if (catInfo.id == "76182" || todosPortal.isEmpty()) {
                            (partialList + SampleCatalogProvider.curatedExtraFeaturedChannels + SampleCatalogProvider.curatedDirectvEspnChannels + m3uSnap)
                                .distinctBy { it.id }
                        } else {
                            (todosPortal + SampleCatalogProvider.curatedExtraFeaturedChannels + SampleCatalogProvider.curatedDirectvEspnChannels + m3uSnap)
                                .distinctBy { it.id }
                        }
                    }
                    _uiState.update { state ->
                        state.copy(
                            liveChannels = mergedForState,
                            isLoadingLiveCategory = false,
                            livePortalStatusMessage = null
                        )
                    }
                    ensureSelectedLiveChannelInVisibleList()
                }
            }
        )
        res.fold(
            onSuccess = { list ->
                if (list.isNotEmpty()) {
                    val nowMs = System.currentTimeMillis()
                    portalChannelsByCatId[catInfo.id] = list
                    portalCategoryFetchedAtMs[catInfo.id] = nowMs
                    liveCategorySessionSyncedAtMs[catInfo.id] = nowMs
                    registerChannels(list)
                    seedDefaultFavoritesIfNeeded(list)
                    withContext(Dispatchers.IO) {
                        CatalogDiskCache.writeLiveCategoryChannels(appContext.filesDir, catInfo.id, list, nowMs)
                    }
                    val todosPortal = portalChannelsByCatId["76182"].orEmpty()
                    val m3uSnap = m3uChannels.toList()
                    val mergedFinal = withContext(Dispatchers.Default) {
                        if (catInfo.id == "76182" || todosPortal.isEmpty()) {
                            (list + SampleCatalogProvider.curatedExtraFeaturedChannels + SampleCatalogProvider.curatedDirectvEspnChannels + m3uSnap)
                                .distinctBy { it.id }
                        } else {
                            (todosPortal + SampleCatalogProvider.curatedExtraFeaturedChannels + SampleCatalogProvider.curatedDirectvEspnChannels + m3uSnap)
                                .distinctBy { it.id }
                        }
                    }
                    _uiState.update {
                        it.copy(
                            liveChannels = mergedFinal,
                            isLoadingLiveCategory = false,
                            isSyncingMoreLiveChannels = false,
                            livePortalStatusMessage = null
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            isLoadingLiveCategory = false,
                            isSyncingMoreLiveChannels = false,
                            livePortalStatusMessage = formatPortalUnavailableMessage(null)
                        )
                    }
                }
            },
            onFailure = { err ->
                if (err is CancellationException) throw err
                _uiState.update {
                    it.copy(
                        isLoadingLiveCategory = false,
                        isSyncingMoreLiveChannels = false,
                        livePortalStatusMessage = formatPortalUnavailableMessage(err.message)
                    )
                }
            }
        )
        ensureSelectedLiveChannelInVisibleList()
    }

    private fun formatPortalUnavailableMessage(rawErr: String?): String {
        val statusErr = networkRepo.portalStatus().lastError
        val combined = listOfNotNull(rawErr, statusErr).joinToString(" ")
        return when {
            combined.contains("portal100024", ignoreCase = true) ->
                "Guía principal ocupada en tu región. Pulsa Reintentar o activa +800 canales IPTV."
            combined.contains("aaa100027", ignoreCase = true) ||
                combined.contains("aaa100028", ignoreCase = true) ->
                "Sesión temporal expirada. Pulsa Reintentar o activa +800 canales IPTV."
            else ->
                "No se pudo actualizar la guía completa. Pulsa Reintentar o activa +800 canales IPTV."
        }
    }

    fun toggleLiveFavoritesOnly() {
        userToggledLiveFavorites = true
        val nextFavoritesOnly = !_uiState.value.liveFavoritesOnly
        _uiState.update { it.copy(liveFavoritesOnly = nextFavoritesOnly) }
        if (!nextFavoritesOnly && _uiState.value.activeTab == HomeTab.LIVE) {
            val activeCat = _uiState.value.portalLiveCategories.firstOrNull {
                it.name.equals(_uiState.value.liveCategoryFilter, ignoreCase = true)
            }
            val hasCached = activeCat != null && !portalChannelsByCatId[activeCat.id].isNullOrEmpty()
            val lastSessionSync = activeCat?.let { liveCategorySessionSyncedAtMs[it.id] ?: 0L } ?: 0L
            val syncedRecently = lastSessionSync > 0L && (System.currentTimeMillis() - lastSessionSync) < SESSION_REFRESH_COOLDOWN_MS
            val isFresh = activeCat != null &&
                hasCached &&
                syncedRecently &&
                CatalogDiskCache.isFresh(portalCategoryFetchedAtMs[activeCat.id] ?: 0L)
            if (activeCat != null &&
                !activeCat.isAddon &&
                !activeCat.isDirectvEspn &&
                !isFresh
            ) {
                startLiveCategoryLoad(activeCat, silent = hasCached)
                return
            }
        }
        ensureSelectedLiveChannelInVisibleList()
    }

    fun cycleFavoriteSortOrder() {
        val entries = FavoriteSortOrder.entries
        val current = preferences.value.favoriteSortOrder
        val next = entries[(entries.indexOf(current) + 1) % entries.size]
        viewModelScope.launch {
            prefsRepo.setFavoriteSortOrder(next)
        }
    }

    fun setLiveSearchQuery(query: String) {
        _uiState.update { it.copy(liveSearchQuery = query) }
        scheduleLiveProjectionRecompute()
    }

    fun toggleNumericLiveSearchKeyboard() {
        _uiState.update { it.copy(isNumericLiveSearchKeyboard = !it.isNumericLiveSearchKeyboard) }
    }

    fun toggleChannelFavorite(channelId: String) {
        viewModelScope.launch {
            prefsRepo.toggleChannelFavorite(channelId)
        }
    }

    fun toggleMyList(mediaId: String) {
        viewModelScope.launch { prefsRepo.toggleMyList(mediaId) }
    }

    fun saveWatchProgress(
        item: MediaItem,
        episode: EpisodeItem?,
        positionMs: Long,
        durationMs: Long
    ) {
        if (positionMs <= 0L) return
        cacheVodItem(item)
        val entry = WatchHistoryHelper.toWatchHistoryEntry(
            item = item,
            episode = episode,
            positionMs = positionMs,
            durationMs = durationMs
        )
        viewModelScope.launch {
            prefsRepo.saveWatchProgress(entry)
        }
    }

    fun clearWatchHistory() {
        viewModelScope.launch {
            prefsRepo.clearWatchHistory()
        }
    }

    fun removeSavedTitle(mediaId: String) {
        viewModelScope.launch {
            prefsRepo.removeSavedTitle(mediaId)
        }
    }

    fun effectiveResolutionForChannel(channelId: String): Int {
        return preferences.value.perChannelResolutionHeight[channelId]
            ?: preferences.value.preferredResolutionHeight
    }

    fun setPerChannelResolution(channelId: String, heightPx: Int) {
        viewModelScope.launch {
            prefsRepo.setPerChannelResolution(channelId, heightPx)
        }
    }

    fun clearPerChannelResolutions() {
        viewModelScope.launch {
            prefsRepo.clearPerChannelResolutions()
        }
    }

    fun setPerTitleAudioAndSubtitles(
        mediaId: String,
        audioLanguage: String? = null,
        subtitleEnabled: Boolean? = null,
        subtitleLanguage: String? = null,
        subtitleSize: SubtitleSize? = null,
        subtitleColor: SubtitleColor? = null,
        subtitleBackground: SubtitleBackground? = null
    ) {
        viewModelScope.launch {
            prefsRepo.setPerTitleAudioAndSubtitles(
                mediaId = mediaId,
                audioLanguage = audioLanguage,
                subtitleEnabled = subtitleEnabled,
                subtitleLanguage = subtitleLanguage,
                subtitleSize = subtitleSize,
                subtitleColor = subtitleColor,
                subtitleBackground = subtitleBackground
            )
        }
    }

    fun setPerChannelSubtitles(
        channelId: String,
        subtitleEnabled: Boolean? = null,
        subtitleTrackId: String? = null,
        subtitleLanguage: String? = null,
        subtitleSize: SubtitleSize? = null,
        subtitleColor: SubtitleColor? = null,
        subtitleBackground: SubtitleBackground? = null
    ) {
        viewModelScope.launch {
            prefsRepo.setPerChannelSubtitles(
                channelId = channelId,
                subtitleEnabled = subtitleEnabled,
                subtitleTrackId = subtitleTrackId,
                subtitleLanguage = subtitleLanguage,
                subtitleSize = subtitleSize,
                subtitleColor = subtitleColor,
                subtitleBackground = subtitleBackground
            )
        }
    }

    fun updatePlaybackSettings(
        preferredResolutionHeight: Int? = null,
        aspectRatio: AspectRatioMode? = null,
        subtitleEnabled: Boolean? = null,
        subtitleLanguage: String? = null,
        audioLanguage: String? = null,
        subtitleSize: SubtitleSize? = null,
        subtitleColor: SubtitleColor? = null,
        subtitleBackground: SubtitleBackground? = null,
        dnsSystemMode: DnsSystemMode? = null,
        seasonalThemeMode: cu.mitvplus.raat.data.model.SeasonalThemeMode? = null
    ) {
        dnsSystemMode?.let { DnsXResolver.setDnsMode(it) }
        viewModelScope.launch {
            prefsRepo.updatePlaybackSettings(
                preferredResolutionHeight = preferredResolutionHeight,
                aspectRatio = aspectRatio,
                subtitleEnabled = subtitleEnabled,
                subtitleLanguage = subtitleLanguage,
                audioLanguage = audioLanguage,
                subtitleSize = subtitleSize,
                subtitleColor = subtitleColor,
                subtitleBackground = subtitleBackground,
                dnsSystemMode = dnsSystemMode,
                seasonalThemeMode = seasonalThemeMode
            )
        }
    }

    fun consumeSearchAutoFocus() {
        _uiState.update { state ->
            if (!state.pendingSearchAutoFocus) state else state.copy(pendingSearchAutoFocus = false)
        }
    }

    fun clearSearchQuery() {
        searchJob?.cancel()
        searchComputeJob?.cancel()
        ++activeSearchToken
        lastSearchFocusKey = null
        _uiState.update {
            it.copy(
                searchQuery = "",
                submittedSearchQuery = "",
                remoteSearchResults = emptyList(),
                precomputedSearchResults = PrecomputedSearchResults(),
                pendingSearchAutoFocus = false,
                searchResultsResetNonce = it.searchResultsResetNonce + 1,
                isSearchingRemote = false
            )
        }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    private fun buildPrecomputedSearchResults(
        query: String,
        vodItems: List<MediaItem>,
        remoteResults: List<MediaItem>,
        channels: List<LiveChannel>
    ): PrecomputedSearchResults {
        val clean = query.trim()
        if (clean.isEmpty()) return PrecomputedSearchResults()
        val combinedPool = M3uAndCatalogParser.normalizeCatalogItems(remoteResults + vodItems)
        val rankedVod = M3uAndCatalogParser.rankVodSearchResults(clean, combinedPool)
        val rankedChannels = M3uAndCatalogParser.rankChannelSearchResults(clean, channels)
        val exactChannels = rankedChannels.filter { it.isExact }
        val partialChannels = rankedChannels.filterNot { it.isExact }
        val exactVod = rankedVod.filter { it.isExact }
        val partialVod = rankedVod.filterNot { it.isExact }
        val partialMovies = partialVod.filter { !it.item.isSeriesLike && it.item.seasons.isEmpty() }
        val partialSeries = partialVod.filter { it.item.isSeriesLike || it.item.seasons.isNotEmpty() }
        return PrecomputedSearchResults(
            query = clean,
            exactChannels = exactChannels,
            partialChannels = partialChannels,
            exactVod = exactVod,
            partialMovies = partialMovies,
            partialSeries = partialSeries
        )
    }

    fun submitSearchQuery(query: String) {
        val clean = query.trim()
        searchJob?.cancel()
        searchComputeJob?.cancel()
        val token = ++activeSearchToken
        lastSearchFocusKey = null
        _uiState.update {
            it.copy(
                searchQuery = query,
                submittedSearchQuery = clean,
                searchSubmissionNonce = it.searchSubmissionNonce + 1,
                searchResultsResetNonce = it.searchResultsResetNonce + 1,
                pendingSearchAutoFocus = false,
                remoteSearchResults = emptyList(),
                precomputedSearchResults = PrecomputedSearchResults(),
                isSearchingRemote = clean.length >= 2
            )
        }
        if (clean.isEmpty()) return

        if (clean.length < 2) {
            searchComputeJob = viewModelScope.launch {
                val stateSnap = _uiState.value
                val channels = stateSnap.searchableChannels.ifEmpty { allKnownLiveChannels() }
                val precomputed = withContext(Dispatchers.Default) {
                    buildPrecomputedSearchResults(clean, stateSnap.vodItems, emptyList(), channels)
                }
                if (activeSearchToken == token) {
                    _uiState.update {
                        it.copy(
                            precomputedSearchResults = precomputed,
                            pendingSearchAutoFocus = precomputed.totalCount > 0,
                            searchSubmissionNonce = it.searchSubmissionNonce + 1
                        )
                    }
                }
            }
            return
        }

        searchJob = viewModelScope.launch {
            var remote = emptyList<MediaItem>()
            try {
                remote = networkRepo.searchRemote(clean).map {
                    applyCachedMetadata(it)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                remote = emptyList()
            } finally {
                if (activeSearchToken == token) {
                    val stateSnap = _uiState.value
                    val channels = stateSnap.searchableChannels.ifEmpty { allKnownLiveChannels() }
                    val precomputed = withContext(Dispatchers.Default) {
                        buildPrecomputedSearchResults(clean, stateSnap.vodItems, remote, channels)
                    }
                    if (activeSearchToken == token) {
                        _uiState.update {
                            it.copy(
                                remoteSearchResults = remote,
                                precomputedSearchResults = precomputed,
                                isSearchingRemote = false,
                                pendingSearchAutoFocus = precomputed.totalCount > 0,
                                searchSubmissionNonce = it.searchSubmissionNonce + 1
                            )
                        }
                    }
                }
            }
        }
    }

    fun toggleNumericSearchKeyboard() {
        _uiState.update { it.copy(isNumericSearchKeyboard = !it.isNumericSearchKeyboard) }
    }

    fun searchVodResults(query: String): List<MediaItem> {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return emptyList()
        val combinedPool = M3uAndCatalogParser.normalizeCatalogItems(
            _uiState.value.remoteSearchResults + _uiState.value.vodItems
        )
        return M3uAndCatalogParser.rankVodSearchResults(cleanQuery, combinedPool).map { it.item }
    }

    fun searchChannelResults(query: String): List<LiveChannel> {
        val q = query.trim()
        val pool = knownChannelsById.values.filter { ch ->
            !ch.isAdult &&
                !M3uAndCatalogParser.isProhibitedAdultEntry(ch.name, ch.category)
        }
        if (q.isEmpty()) return pool
        return pool.filter { ch ->
            ch.name.contains(q, ignoreCase = true) ||
                ch.category.contains(q, ignoreCase = true) ||
                ch.number.toString() == q
        }
    }

    fun addCustomM3uSource(name: String, url: String) {
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("http://", ignoreCase = true) &&
            !cleanUrl.startsWith("https://", ignoreCase = true)
        ) {
            _uiState.update { it.copy(m3uStatusMessage = "La URL debe comenzar con http:// o https://") }
            return
        }
        val cleanName = name.trim().ifEmpty { "Lista IPTV personalizada" }
        val newSource = M3uAddonSource(
            id = "custom_${System.currentTimeMillis()}",
            name = cleanName,
            description = "Lista M3U personalizada",
            url = cleanUrl,
            isEnabled = true,
            isPreset = false
        )
        viewModelScope.launch {
            val updated = preferences.value.installedM3uSources + newSource
            prefsRepo.saveM3uSources(updated)
            refreshEnabledM3uPlaylists(updated, forceRefresh = true)
        }
    }

    fun toggleM3uSource(sourceId: String) {
        viewModelScope.launch {
            val updated = preferences.value.installedM3uSources.map {
                if (it.id == sourceId) it.copy(isEnabled = !it.isEnabled) else it
            }
            prefsRepo.saveM3uSources(updated)
            refreshEnabledM3uPlaylists(updated, forceRefresh = true)
        }
    }

    fun removeM3uSource(sourceId: String) {
        viewModelScope.launch {
            val updated = preferences.value.installedM3uSources.filterNot {
                it.id == sourceId && !it.isPreset
            }
            prefsRepo.saveM3uSources(updated)
            refreshEnabledM3uPlaylists(updated, forceRefresh = true)
        }
    }

    private suspend fun refreshEnabledM3uPlaylists(
        sources: List<M3uAddonSource>,
        forceRefresh: Boolean = false
    ) {
        val enabled = sources.filter { it.isEnabled }
        m3uChannels.clear()
        if (enabled.isEmpty()) {
            withContext(Dispatchers.IO) {
                CatalogDiskCache.writeM3uCache(appContext.filesDir, sources, emptyList())
            }
            val currentPortalTodos = portalChannelsByCatId["76182"].orEmpty()
            val combined = (currentPortalTodos + SampleCatalogProvider.curatedExtraFeaturedChannels + SampleCatalogProvider.curatedDirectvEspnChannels)
                .distinctBy { it.id }
            _uiState.update { it.copy(liveChannels = combined, isM3uBusy = false) }
            scheduleLiveProjectionRecompute()
            return
        }

        if (!forceRefresh) {
            val signature = CatalogDiskCache.computeM3uSignature(sources)
            val diskM3u = withContext(Dispatchers.IO) {
                CatalogDiskCache.readM3uCache(appContext.filesDir)
            }
            if (diskM3u.channels.isNotEmpty() &&
                diskM3u.sourceSignature == signature &&
                CatalogDiskCache.isFresh(diskM3u.savedAtMs)
            ) {
                m3uChannels += diskM3u.channels
                registerChannels(diskM3u.channels)
                seedDefaultFavoritesIfNeeded(diskM3u.channels)
                val currentPortalTodos = portalChannelsByCatId["76182"].orEmpty()
                val m3uSnap = m3uChannels.toList()
                val combined = (currentPortalTodos + SampleCatalogProvider.curatedExtraFeaturedChannels + SampleCatalogProvider.curatedDirectvEspnChannels + m3uSnap)
                    .distinctBy { it.id }
                _uiState.update {
                    it.copy(
                        liveChannels = combined,
                        isM3uBusy = false,
                        m3uStatusMessage = "${m3uSnap.size} canales M3U en caché"
                    )
                }
                scheduleLiveProjectionRecompute()
                return
            }
        }

        awaitInitialStreamSettled()
        _uiState.update { it.copy(isM3uBusy = true, m3uStatusMessage = "Actualizando listas M3U…") }
        var nextNumber = 700
        val updatedCounts = mutableMapOf<String, Int>()
        var lastError: String? = null

        for (src in enabled) {
            awaitPlaybackYield()
            val res = networkRepo.fetchM3uChannels(src, nextNumber)
            res.fold(
                onSuccess = { list ->
                    val limited = list
                    m3uChannels += limited
                    registerChannels(limited)
                    seedDefaultFavoritesIfNeeded(limited)
                    updatedCounts[src.id] = limited.size
                    nextNumber += limited.size
                },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    lastError = err.message
                }
            )
        }

        val updatedSources = sources.map { src ->
            updatedCounts[src.id]?.let { count -> src.copy(channelCount = count) } ?: src
        }
        prefsRepo.saveM3uSources(updatedSources)

        if (m3uChannels.isNotEmpty()) {
            withContext(Dispatchers.IO) {
                CatalogDiskCache.writeM3uCache(appContext.filesDir, updatedSources, m3uChannels)
            }
        }

        val currentPortalTodos = portalChannelsByCatId["76182"].orEmpty()
        val m3uSnap = m3uChannels.toList()
        val combined = (currentPortalTodos + SampleCatalogProvider.curatedExtraFeaturedChannels + SampleCatalogProvider.curatedDirectvEspnChannels + m3uSnap)
            .distinctBy { it.id }

        val safeError = lastError?.let {
            M3uAndCatalogParser.sanitizeUserErrorMessage(it, "No se pudo actualizar la lista de canales.")
        }
        _uiState.update {
            it.copy(
                liveChannels = combined,
                isM3uBusy = false,
                m3uStatusMessage = safeError ?: "${m3uSnap.size} canales M3U activos"
            )
        }
        scheduleLiveProjectionRecompute()
    }

    fun runNetworkDiagnostics() {
        viewModelScope.launch {
            _uiState.update { it.copy(isRunningDiagnostics = true) }
            val results = networkRepo.runDiagnostics()
            _uiState.update {
                it.copy(
                    diagnosticResults = results,
                    isRunningDiagnostics = false
                )
            }
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // App Releases Auto-Updater & Fire TV Sideload Permissions
    // ─────────────────────────────────────────────────────────────────────────────

    fun checkForUpdates(autoPrompt: Boolean = false) {
        if (_uiState.value.updateState.isChecking || _uiState.value.updateState.isDownloading) return
        lastUpdateCheckMs = System.currentTimeMillis()
        viewModelScope.launch {
            val canInstall = GitHubUpdateManager.canRequestPackageInstalls(appContext)
            _uiState.update {
                it.copy(
                    updateState = it.updateState.copy(
                        isChecking = true,
                        errorMessage = null,
                        statusMessage = if (autoPrompt) null else "Buscando nueva versión…",
                        canInstallUnknownApps = canInstall
                    )
                )
            }

            val (localSize, localSha256, currentSig) = withContext(Dispatchers.IO) {
                GitHubUpdateManager.computeLocalApkInfo(appContext)
            }
            val (savedSig, savedAckFp, pendingFp) = prefsRepo.getUpdateTrackingState()
            val effectiveAckFp = if (currentSig != savedSig) {
                val promoted = pendingFp.takeIf { it.isNotBlank() } ?: ""
                prefsRepo.saveUpdateTrackingState(
                    installedSignature = currentSig,
                    acknowledgedFingerprint = promoted,
                    pendingInstalledFingerprint = ""
                )
                withContext(Dispatchers.IO) {
                    GitHubUpdateManager.cleanupUpdateApks(appContext, deleteAll = true)
                }
                promoted
            } else {
                withContext(Dispatchers.IO) {
                    GitHubUpdateManager.cleanupUpdateApks(
                        context = appContext,
                        installedApkSha256 = localSha256,
                        deleteAll = false
                    )
                }
                savedAckFp
            }

            val result = GitHubUpdateManager.fetchRawLatestRelease()
            result.fold(
                onSuccess = { rawRelease ->
                    val release = if (rawRelease != null && GitHubUpdateManager.isUpdateAvailable(
                            release = rawRelease,
                            currentVersionCode = cu.mitvplus.raat.BuildConfig.VERSION_CODE,
                            installedApkSizeBytes = localSize,
                            installedApkSha256 = localSha256,
                            acknowledgedFingerprint = effectiveAckFp
                        )
                    ) {
                        rawRelease
                    } else {
                        null
                    }
                    if (rawRelease != null && release == null &&
                        effectiveAckFp != rawRelease.fingerprint()
                    ) {
                        prefsRepo.saveUpdateTrackingState(acknowledgedFingerprint = rawRelease.fingerprint())
                    }
                    _uiState.update { state ->
                        if (release != null) {
                            state.copy(
                                updateState = state.updateState.copy(
                                    isChecking = false,
                                    isUpToDate = false,
                                    availableRelease = release,
                                    showPromptDialog = if (autoPrompt) true else state.updateState.showPromptDialog || true,
                                    canInstallUnknownApps = GitHubUpdateManager.canRequestPackageInstalls(appContext),
                                    statusMessage = "Actualización ${release.tagName} disponible"
                                )
                            )
                        } else {
                            state.copy(
                                updateState = state.updateState.copy(
                                    isChecking = false,
                                    isUpToDate = true,
                                    availableRelease = null,
                                    downloadedApkPath = null,
                                    statusMessage = if (autoPrompt) null else "Tu app ya está en la última versión"
                                )
                            )
                        }
                    }
                },
                onFailure = { err ->
                    val safeMsg = M3uAndCatalogParser.sanitizeUserErrorMessage(
                        err.message,
                        "No se pudo comprobar si hay actualizaciones."
                    )
                    _uiState.update { state ->
                        state.copy(
                            updateState = state.updateState.copy(
                                isChecking = false,
                                errorMessage = if (autoPrompt) null else safeMsg,
                                statusMessage = if (autoPrompt) null else "Error al comprobar actualizaciones"
                            )
                        )
                    }
                }
            )
        }
    }

    fun onAppResumed() {
        refreshInstallPermission()
        viewModelScope.launch(Dispatchers.IO) {
            val (_, localSha256, currentSig) = GitHubUpdateManager.computeLocalApkInfo(appContext)
            val (savedSig, _, pendingFp) = prefsRepo.getUpdateTrackingState()
            val sigChanged = currentSig != savedSig && savedSig.isNotBlank()
            if (sigChanged) {
                if (pendingFp.isNotBlank()) {
                    prefsRepo.saveUpdateTrackingState(
                        installedSignature = currentSig,
                        acknowledgedFingerprint = pendingFp,
                        pendingInstalledFingerprint = ""
                    )
                }
                GitHubUpdateManager.cleanupUpdateApks(appContext, deleteAll = true)
            } else if (!_uiState.value.updateState.isDownloading) {
                val recentlyLaunchedInstaller = lastInstallerLaunchMs > 0L &&
                    System.currentTimeMillis() - lastInstallerLaunchMs >= 1500L
                GitHubUpdateManager.cleanupUpdateApks(
                    context = appContext,
                    installedApkSha256 = localSha256,
                    deleteAll = recentlyLaunchedInstaller
                )
            }
            val currentPath = _uiState.value.updateState.downloadedApkPath
            if (!currentPath.isNullOrBlank() && !java.io.File(currentPath).exists()) {
                _uiState.update {
                    it.copy(updateState = it.updateState.copy(downloadedApkPath = null))
                }
            }
        }
        val elapsedSinceLastCheck = System.currentTimeMillis() - lastUpdateCheckMs
        if (elapsedSinceLastCheck >= 30L * 60L * 1000L) {
            checkForUpdates(autoPrompt = true)
        }
    }

    fun dismissUpdateDialog() {
        _uiState.update {
            it.copy(
                updateState = it.updateState.copy(showPromptDialog = false),
                focusRestoreNonce = it.focusRestoreNonce + 1
            )
        }
    }

    fun refreshInstallPermission() {
        val canInstall = GitHubUpdateManager.canRequestPackageInstalls(appContext)
        _uiState.update {
            it.copy(updateState = it.updateState.copy(canInstallUnknownApps = canInstall))
        }
    }

    fun downloadAndInstallUpdate() {
        val current = _uiState.value.updateState
        val release = current.availableRelease ?: return
        if (current.isDownloading) return

        val existingPath = current.downloadedApkPath
        if (!existingPath.isNullOrBlank()) {
            val file = java.io.File(existingPath)
            if (file.exists()) {
                launchInstallerOrPromptPermission(file)
                return
            }
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    updateState = it.updateState.copy(
                        isDownloading = true,
                        downloadProgress = 0f,
                        downloadedBytes = 0L,
                        totalBytes = release.apkSizeBytes,
                        errorMessage = null,
                        statusMessage = "Descargando ${release.tagName}…"
                    )
                )
            }

            val downloadRes = GitHubUpdateManager.downloadApk(
                context = appContext,
                release = release
            ) { downloaded, total, progress ->
                _uiState.update { state ->
                    state.copy(
                        updateState = state.updateState.copy(
                            downloadProgress = progress,
                            downloadedBytes = downloaded,
                            totalBytes = total
                        )
                    )
                }
            }

            downloadRes.fold(
                onSuccess = { apkFile ->
                    prefsRepo.saveUpdateTrackingState(pendingInstalledFingerprint = release.fingerprint())
                    val canInstall = GitHubUpdateManager.canRequestPackageInstalls(appContext)
                    _uiState.update {
                        it.copy(
                            updateState = it.updateState.copy(
                                isDownloading = false,
                                downloadProgress = 1f,
                                downloadedApkPath = apkFile.absolutePath,
                                canInstallUnknownApps = canInstall,
                                statusMessage = if (canInstall) {
                                    "Descarga lista. Abriendo instalador…"
                                } else {
                                    "Activa 'Orígenes desconocidos' en Ajustes para instalar."
                                }
                            )
                        )
                    }
                    if (canInstall) {
                        launchInstallerOrPromptPermission(apkFile)
                    }
                },
                onFailure = { err ->
                    val safeMsg = M3uAndCatalogParser.sanitizeUserErrorMessage(
                        err.message,
                        "No se pudo descargar la actualización."
                    )
                    _uiState.update {
                        it.copy(
                            updateState = it.updateState.copy(
                                isDownloading = false,
                                errorMessage = safeMsg
                            )
                        )
                    }
                }
            )
        }
    }

    private fun launchInstallerOrPromptPermission(apkFile: java.io.File) {
        val canInstall = GitHubUpdateManager.canRequestPackageInstalls(appContext)
        if (!canInstall) {
            _uiState.update {
                it.copy(
                    updateState = it.updateState.copy(
                        canInstallUnknownApps = false,
                        statusMessage = "Habilita 'Instalar apps desconocidas' y pulsa Instalar nuevamente."
                    )
                )
            }
            GitHubUpdateManager.openUnknownAppSourcesSettings(appContext)
            return
        }
        val launched = GitHubUpdateManager.launchApkInstaller(appContext, apkFile)
        if (launched) {
            lastInstallerLaunchMs = System.currentTimeMillis()
            // Wait enough time for PackageInstaller to stream over FileProvider before removing cached APK
            viewModelScope.launch(Dispatchers.IO) {
                delay(45_000L)
                GitHubUpdateManager.cleanupUpdateApks(appContext, deleteAll = true)
                _uiState.update {
                    it.copy(updateState = it.updateState.copy(downloadedApkPath = null))
                }
            }
        } else {
            _uiState.update {
                it.copy(
                    updateState = it.updateState.copy(
                        errorMessage = "No se pudo abrir el instalador del sistema. Revisa Opciones de desarrollador en Ajustes."
                    )
                )
            }
        }
    }

    fun openUnknownSourcesSettings() {
        GitHubUpdateManager.openUnknownAppSourcesSettings(appContext)
    }

    fun openDeveloperOptionsSettings() {
        GitHubUpdateManager.openDeveloperOptionsSettings(appContext)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Mobile VOD Downloader & Unified Queue Manager
    // ─────────────────────────────────────────────────────────────────────────────

    fun openDownloadsScreen() {
        if (!BuildConfig.IS_MOBILE) return
        _uiState.update { state ->
            val current = state.currentScreen
            if (current == AppScreen.Downloads) state
            else state.copy(backStack = state.backStack.filterNot { it == AppScreen.Downloads } + AppScreen.Downloads)
        }
    }

    fun downloadTargetKey(mediaId: String, episodeId: String?): String =
        "${mediaId}_${episodeId ?: "movie"}"

    fun startDirectVodDownload(item: MediaItem, episode: EpisodeItem? = null) {
        if (!BuildConfig.IS_MOBILE) return
        cacheVodItem(item)
        val effectiveItem = findMediaById(item.id)?.let { known ->
            if (item.seasons.isEmpty() && known.seasons.isNotEmpty()) known else item
        } ?: item
        val targetEpisode = episode
        val targetKey = downloadTargetKey(effectiveItem.id, targetEpisode?.id)

        val alreadyActive = downloadQueue.tasksFlow.value.any {
            it.mediaId == effectiveItem.id && it.episodeId == targetEpisode?.id && it.isActive
        }
        val alreadyResolving = vodDownloadResolveJobs[targetKey]?.isActive == true
        if (alreadyActive || alreadyResolving) {
            _uiState.update {
                it.copy(
                    vodDownloadState = it.vodDownloadState.copy(
                        feedbackMessage = "Ya está en la cola de descargas.",
                        isErrorFeedback = false
                    )
                )
            }
            return
        }

        _uiState.update { state ->
            state.copy(
                vodDownloadState = state.vodDownloadState.copy(
                    resolvingKeys = state.vodDownloadState.resolvingKeys + targetKey,
                    feedbackMessage = "Iniciando descarga…",
                    isErrorFeedback = false
                )
            )
        }

        val job = viewModelScope.launch {
            try {
                val res = networkRepo.resolveVodStream(
                    item = effectiveItem,
                    episode = targetEpisode,
                    preferredHeight = 720,
                    trackIndex = null
                )
                res.fold(
                    onSuccess = { stream ->
                        val options = VodDownloadManager.resolveDownloadOptions(
                            stream = stream,
                            client = DnsXResolver.playerStreamOkHttpClient()
                        )
                        val selected = VodDownloadManager.selectDefaultDownloadOption(options)
                        if (selected == null) {
                            _uiState.update { state ->
                                state.copy(
                                    vodDownloadState = state.vodDownloadState.copy(
                                        resolvingKeys = state.vodDownloadState.resolvingKeys - targetKey,
                                        feedbackMessage = "No se encontró enlace descargable.",
                                        isErrorFeedback = true
                                    )
                                )
                            }
                        } else {
                            downloadQueue.enqueue(
                                item = effectiveItem,
                                episode = targetEpisode,
                                option = selected
                            )
                            val label = if (targetEpisode != null) {
                                "Descargando T${targetEpisode.seasonNumber}·E${targetEpisode.episodeNumber}"
                            } else {
                                "Descarga iniciada"
                            }
                            _uiState.update { state ->
                                state.copy(
                                    vodDownloadState = state.vodDownloadState.copy(
                                        resolvingKeys = state.vodDownloadState.resolvingKeys - targetKey,
                                        feedbackMessage = label,
                                        isErrorFeedback = false
                                    )
                                )
                            }
                        }
                    },
                    onFailure = { err ->
                        val safeMsg = M3uAndCatalogParser.sanitizeUserErrorMessage(
                            err.message,
                            "No se pudo iniciar la descarga."
                        )
                        _uiState.update { state ->
                            state.copy(
                                vodDownloadState = state.vodDownloadState.copy(
                                    resolvingKeys = state.vodDownloadState.resolvingKeys - targetKey,
                                    feedbackMessage = safeMsg,
                                    isErrorFeedback = true
                                )
                            )
                        }
                    }
                )
            } finally {
                vodDownloadResolveJobs.remove(targetKey)
                _uiState.update { state ->
                    if (targetKey in state.vodDownloadState.resolvingKeys) {
                        state.copy(
                            vodDownloadState = state.vodDownloadState.copy(
                                resolvingKeys = state.vodDownloadState.resolvingKeys - targetKey
                            )
                        )
                    } else {
                        state
                    }
                }
            }
        }
        vodDownloadResolveJobs[targetKey] = job
    }

    fun clearVodDownloadFeedback() {
        _uiState.update { state ->
            state.copy(
                vodDownloadState = state.vodDownloadState.copy(
                    feedbackMessage = null,
                    isErrorFeedback = false
                )
            )
        }
    }

    fun pauseDownloadTask(taskId: String) {
        downloadQueue.pause(taskId)
    }

    fun resumeDownloadTask(taskId: String) {
        downloadQueue.resume(taskId)
    }

    fun cancelDownloadTask(taskId: String) {
        downloadQueue.cancel(taskId)
    }

    fun retryDownloadTask(taskId: String) {
        downloadQueue.retry(taskId)
    }

    fun retryAllFailedDownloads() {
        downloadQueue.retryAllFailed()
    }

    fun removeDownloadTask(taskId: String) {
        downloadQueue.remove(taskId)
    }

    fun clearFinishedDownloads() {
        downloadQueue.clearFinished()
    }

    fun playDownloadedTask(task: DownloadTaskRecord) {
        val media = task.toMediaItem()
        val ep = task.toEpisodeItem()
        cacheVodItem(media)
        isPlaybackActiveFlow.value = true
        _uiState.update {
            it.copy(
                activePlayback = PlayerTarget.Vod(
                    item = media,
                    episode = ep,
                    startPositionMs = 0L
                )
            )
        }
    }
}
