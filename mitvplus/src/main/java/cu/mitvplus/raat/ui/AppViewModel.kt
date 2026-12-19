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
import cu.mitvplus.raat.data.WeatherRepository
import cu.mitvplus.raat.data.WeatherUiState
import cu.mitvplus.raat.data.portal.DnsXResolver
import cu.mitvplus.raat.data.portal.LiveLocalProxyServer
import cu.mitvplus.raat.data.portal.PosterRescueResolver
import cu.mitvplus.raat.data.portal.VodMediaCache
import cu.mitvplus.raat.data.model.AspectRatioMode
import cu.mitvplus.raat.data.model.CatalogLoadState
import cu.mitvplus.raat.data.model.CatalogRail
import cu.mitvplus.raat.data.model.EpisodeItem
import cu.mitvplus.raat.data.model.FavoriteSortOrder
import cu.mitvplus.raat.data.model.HomeTab
import cu.mitvplus.raat.data.model.LiveCategoryInfo
import cu.mitvplus.raat.data.model.LiveChannel
import cu.mitvplus.raat.data.model.M3uAddonSource
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.NetworkCheckResult
import cu.mitvplus.raat.data.model.ResolvedStream
import cu.mitvplus.raat.data.model.SubtitleBackground
import cu.mitvplus.raat.data.model.SubtitleColor
import cu.mitvplus.raat.data.model.SubtitleSize
import cu.mitvplus.raat.data.model.UserPreferencesState
import cu.mitvplus.raat.data.youtube.YouTubeChannelSubscription
import cu.mitvplus.raat.data.youtube.YouTubeDownloadFormat
import cu.mitvplus.raat.data.youtube.YouTubeRepository
import cu.mitvplus.raat.data.youtube.YouTubeVideoItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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

data class PortalSessionInfoUiState(
    val ready: Boolean = false,
    val modeLabel: String = "Sin sesión activa",
    val userId: String = "",
    val sn: String = "",
    val activeSeedId: String = "",
    val usableSeeds: Int = 0,
    val totalSeeds: Int = 0,
    val deadSeedsCount: Int = 0,
    val deviceSummary: String = "",
    val macAddress: String = "",
    val apkVersion: String = "49920",
    val preferredHost: String = "",
    val sessionAgeMinutes: Long = -1L,
    val seedsUpdatedAgeMinutes: Long = -1L,
    val lastError: String = "",
    val provenLiveServers: List<String> = emptyList(),
    val penalizedLiveServers: List<Pair<String, Long>> = emptyList(),
    val provenVodServers: List<String> = emptyList(),
    val penalizedVodServers: List<Pair<String, Long>> = emptyList(),
    val isResettingSession: Boolean = false,
    val sessionActionMessage: String? = null,
    val sessionActionSuccess: Boolean? = null
)

data class PrecomputedSearchResults(
    val query: String = "",
    val exactChannels: List<M3uAndCatalogParser.RankedChannelMatch> = emptyList(),
    val partialChannels: List<M3uAndCatalogParser.RankedChannelMatch> = emptyList(),
    val exactVod: List<M3uAndCatalogParser.RankedVodMatch> = emptyList(),
    val partialMovies: List<M3uAndCatalogParser.RankedVodMatch> = emptyList(),
    val partialSeries: List<M3uAndCatalogParser.RankedVodMatch> = emptyList(),
    val youtubeResults: List<YouTubeVideoItem> = emptyList()
) {
    val totalCount: Int
        get() = exactChannels.size + partialChannels.size + exactVod.size +
            partialMovies.size + partialSeries.size + youtubeResults.size
}

data class AppUiState(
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
    val portalSessionInfo: PortalSessionInfoUiState = PortalSessionInfoUiState(),
    val m3uStatusMessage: String? = null,
    val isM3uBusy: Boolean = false,
    val focusRestoreNonce: Int = 0,
    val hasAppliedInitialHomeFocus: Boolean = false,
    val updateState: AppUpdateUiState = AppUpdateUiState(),
    val vodDownloadState: VodDownloadUiState = VodDownloadUiState(),
    val detailRevision: Int = 0,
    val youtubeVideos: List<YouTubeVideoItem> = emptyList(),
    val isLoadingYouTube: Boolean = false,
    val youtubeError: String? = null,
    val selectedYouTubeChannelKey: String = "ALL",
    val perYouTubeVideoResolutionHeight: Map<String, Int> = emptyMap(),
    val youtubeDownloadFormats: List<YouTubeDownloadFormat> = emptyList(),
    val isLoadingYouTubeDownloadFormats: Boolean = false,
    val youtubeDownloadFormatsError: String? = null,
    val weatherState: WeatherUiState = WeatherUiState(hasApiKey = BuildConfig.OPENWEATHER_API_KEY.isNotBlank())
) {
    val currentScreen: AppScreen
        get() = backStack.lastOrNull() ?: AppScreen.Home
}

class AppViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val prefsRepo = PreferencesRepository(appContext)
    private val networkRepo = NetworkRepository(appContext)
    private val youtubeRepo = YouTubeRepository(preferencesRepository = prefsRepo)
    private val weatherRepo = WeatherRepository()
    private val downloadQueue = VodDownloadQueueManager.getInstance(appContext)

    val preferences: StateFlow<UserPreferencesState> = prefsRepo.preferencesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = UserPreferencesState()
    )

    val downloadTasks: StateFlow<List<DownloadTaskRecord>> = downloadQueue.tasksFlow

    private val _uiState = MutableStateFlow(AppUiState())
    val uiState: StateFlow<AppUiState> = _uiState.asStateFlow()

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
    private val attemptedDetailDiscoveryIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val vodTabSessionSyncedAtMs = java.util.concurrent.ConcurrentHashMap<HomeTab, Long>()
    private val liveCategorySessionSyncedAtMs = java.util.concurrent.ConcurrentHashMap<String, Long>()
    @Volatile
    private var liveCategoriesSessionSyncedAtMs: Long = 0L
    private val vodTabLoadJobs = java.util.concurrent.ConcurrentHashMap<HomeTab, Job>()
    private var hasBootstrappedLivePortal = false
    private var hasRefreshedInitialM3u = false
    private val liveDiskCachePreloadMutex = Mutex()
    @Volatile
    private var hasPreloadedLiveDiskCache = false
    companion object {
        private const val SESSION_REFRESH_COOLDOWN_MS = 3L * 60_000L
    }

    private val vodDownloadResolveJobs = java.util.concurrent.ConcurrentHashMap<String, Job>()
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
    private val youtubeVideoCache = java.util.concurrent.ConcurrentHashMap<String, MediaItem>()
    private var youtubeFeedJob: Job? = null
    @Volatile
    private var youtubeFeedLoadedAtMs: Long = 0L
    @Volatile
    private var lockedNovedadesItems: List<MediaItem>? = null
    @Volatile
    private var lockedNovedadesSubsKey: String = ""
    @Volatile
    private var lockedNovedadesHasYoutube: Boolean = false
    private var weatherRefreshJob: Job? = null
    @Volatile
    private var lastObservedWeatherCityId: String = ""

    private fun cancelActivePlaybackConnections(closeLiveSockets: Boolean = false) {
        DnsXResolver.cancelPlaybackResolutionCalls()
        if (closeLiveSockets) {
            LiveLocalProxyServer.abortMedia()
        }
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
        isPlaybackActiveFlow.value = false
        isPlayerBufferingFlow.value = false
        _uiState.update { it.copy(activePlayback = null) }
        VodMediaCache.clearAllMediaCachesOnExit(appContext)
        cancelActivePlaybackConnections(closeLiveSockets = true)
        DnsXResolver.cancelCatalogSyncCalls()
    }

    override fun onCleared() {
        super.onCleared()
        VodMediaCache.clearAllMediaCachesOnExit(appContext)
        cancelActivePlaybackConnections(closeLiveSockets = true)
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
        val ytRepoForRefresh = youtubeRepo
        downloadQueue.urlRefresher = { task ->
            val media = detailCache[task.mediaId] ?: task.toMediaItem()
            if (media.isYouTube) {
                val formats = runCatching { ytRepoForRefresh.resolveDownloadFormats(media) }.getOrDefault(emptyList())
                val matched = formats.firstOrNull { fmt ->
                    if (task.isAudioMp3) fmt.isAudioMp3 else !fmt.isAudioMp3 && fmt.heightPx == task.heightPx
                } ?: formats.firstOrNull { it.isAudioMp3 == task.isAudioMp3 }
                matched?.let { fmt ->
                    VodDownloadOption(
                        label = fmt.qualityLabel,
                        heightPx = fmt.heightPx,
                        url = fmt.streamUrl,
                        headers = fmt.headers,
                        isHls = false,
                        audioUrl = fmt.audioStreamUrl,
                        audioHeaders = fmt.headers,
                        isAudioMp3 = fmt.isAudioMp3
                    )
                }
            } else {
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
                        client = DnsXResolver.playerVodStreamOkHttpClient()
                    )
                    options.firstOrNull { it.heightPx == task.heightPx && it.isHls == task.isHls }
                        ?: VodDownloadManager.selectDefaultDownloadOption(options)
                } else {
                    null
                }
            }
        }
        registerChannels(SampleCatalogProvider.curatedExtraFeaturedChannels + SampleCatalogProvider.curatedDirectvEspnChannels)
        scheduleLiveProjectionRecompute()
        viewModelScope.launch {
            prefsRepo.preferencesFlow.collect { prefs ->
                DnsXResolver.setMode(prefs.dnsMode)
                DnsXResolver.setUnstableNetworkMode(prefs.unstableNetworkMode)
                scheduleLiveProjectionRecompute(prefs)
                if (prefs.weatherCityId != lastObservedWeatherCityId) {
                    lastObservedWeatherCityId = prefs.weatherCityId
                    refreshWeather(cityId = prefs.weatherCityId, forceRefresh = true)
                }
            }
        }
        viewModelScope.launch {
            while (true) {
                delay(20L * 60_000L)
                val targetCityId = preferences.value.weatherCityId
                refreshWeather(cityId = targetCityId, forceRefresh = true)
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            PosterRescueResolver.initDiskCache(appContext.filesDir)
            VodMediaCache.cleanupOrphanedMediaCachesOnStartup(appContext)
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
                }
            }
            // Warm MediaCodecList & OkHttp pool off the main thread without DNS/channel prewarming
            runCatching {
                android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos
            }
            runCatching {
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
            prefsRepo.ensureDefaultYouTubeSubscriptionsSeeded()
            val prefs = prefsRepo.preferencesFlow.first()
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
            cancelActivePlaybackConnections(closeLiveSockets = true)
            _uiState.update {
                it.copy(isLoadingLiveCategory = false, isSyncingMoreLiveChannels = false)
            }
        }

        _uiState.update { state ->
            val prefs = preferences.value
            val hasNeverOpenedChannel = prefs.lastWatchedChannelId.isBlank() && prefs.recentLiveChannels.isEmpty()
            val shouldAutoFocusFavorites =
                tab == HomeTab.LIVE &&
                    ((state.activeTab != HomeTab.LIVE && !userToggledLiveFavorites && prefs.favoriteChannelIds.isNotEmpty()) ||
                        hasNeverOpenedChannel)
            val updatedFavMode = if (shouldAutoFocusFavorites) true else state.liveFavoritesOnly
            val lastId = prefs.lastWatchedChannelId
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
            val hasNeverOpenedChannel = lastId.isBlank() && prefs.recentLiveChannels.isEmpty()
            val lastChannel = if (lastId.isNotBlank()) {
                knownChannelsById[lastId]
                    ?: prefs.recentLiveChannels.firstOrNull { it.id == lastId }
                    ?: _uiState.value.liveChannels.firstOrNull { it.id == lastId }
            } else {
                null
            }
            val targetChannel = if (hasNeverOpenedChannel) {
                null
            } else {
                lastChannel
                    ?: prefs.recentLiveChannels.firstOrNull()
                    ?: knownChannelsById[_uiState.value.selectedLiveChannelId]
                    ?: visibleLiveChannels().firstOrNull()
                    ?: allKnownLiveChannels().firstOrNull()
            }
            if (targetChannel != null) {
                homeFocusByTab[HomeTab.LIVE] = "home_live_ch_${targetChannel.id}"
                openLivePlayback(targetChannel)
            } else {
                ensureSelectedLiveChannelInVisibleList()
            }
            ensureLiveMenuOpened()
        } else if (tab == HomeTab.YOUTUBE) {
            loadYouTubeFeedIfNeeded(forceRefresh = true)
        } else {
            ensureVodTabLoaded(tab)
            if (tab == HomeTab.FEATURED) {
                loadYouTubeFeedIfNeeded(forceRefresh = false)
            }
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
            VodMediaCache.cancelPrewarm()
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
        when (currentTab) {
            HomeTab.LIVE -> retryLivePortal()
            HomeTab.YOUTUBE -> {
                invalidateNovedadesLock()
                loadYouTubeFeedIfNeeded(forceRefresh = true)
            }
            else -> {
                invalidateNovedadesLock()
                ensureVodTabLoaded(currentTab, forceReload = true)
            }
        }
    }

    private fun startContinueWatchingPrewarm(
        prefs: UserPreferencesState,
        seedItems: List<MediaItem> = emptyList(),
        maxEntries: Int? = null
    ): Job? {
        val rawHistoryEntries = WatchHistoryHelper.continueWatchingEntries(prefs.watchHistory)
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
            if (!media.isPortal && !media.isExternalVod && !media.isYouTube && !media.streamUrl.startsWith("http")) {
                return@mapNotNull null
            }
            entry to media
        }
        if (resolvedMediaList.isEmpty()) return null

        val detailNeedsFetch = resolvedMediaList.filter { (_, media) ->
            (media.isPortal || media.isExternalVod) && (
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
            val effectivePrefHeight = if (media.isYouTube) {
                _uiState.value.perYouTubeVideoResolutionHeight[media.id] ?: prefs.preferredResolutionHeight
            } else {
                prefs.preferredResolutionHeight
            }
            val effectiveEstimatedDurMs = when {
                entry.durationMs > 30_000L -> entry.durationMs
                initialEpisode != null && initialEpisode.durationMinutes > 0 -> initialEpisode.durationMinutes.toLong() * 60_000L
                media.durationMinutes > 0 -> media.durationMinutes.toLong() * 60_000L
                entry.durationMinutes > 0 -> entry.durationMinutes.toLong() * 60_000L
                else -> 0L
            }
            val effectiveResumePosMs = WatchHistoryHelper.resolveResumePositionMs(entry, initialEpisode)
            VodMediaCache.PrewarmCandidate(
                mediaId = media.id,
                episodeId = initialEpisode?.id,
                preferredHeight = effectivePrefHeight,
                preferredAudioLanguage = effectiveAudio,
                resumePositionMs = effectiveResumePosMs,
                estimatedDurationMs = effectiveEstimatedDurMs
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
                if (itemForResolve.isYouTube) {
                    val ytStream = youtubeRepo.resolvePlayback(itemForResolve, effectivePrefHeight)
                    if (ytStream != null) Result.success(ytStream)
                    else Result.failure(Exception("YouTube stream unavailable"))
                } else {
                    val episodeForResolve = WatchHistoryHelper.resolveResumeEpisode(itemForResolve, entry)
                    val res = networkRepo.resolveVodStream(
                        item = itemForResolve,
                        episode = episodeForResolve,
                        preferredHeight = effectivePrefHeight,
                        trackIndex = null,
                        force = false
                    )
                    // If detail hydration changed episodeId from initialEpisode, mirror under exact cache key
                    val resolvedStream = res.getOrNull()
                    if (resolvedStream != null && episodeForResolve?.id != initialEpisode?.id) {
                        VodMediaCache.putCachedResolvedStream(
                            mediaId = itemForResolve.id,
                            episodeId = episodeForResolve?.id,
                            preferredHeight = effectivePrefHeight,
                            trackIndex = null,
                            stream = resolvedStream
                        )
                    }
                    res
                }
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

    private fun partitionSnapshotForMissingTabs(
        snapshot: List<MediaItem>,
        cachedByTab: Map<HomeTab, List<MediaItem>>
    ): MutableMap<HomeTab, List<MediaItem>> {
        val out = linkedMapOf<HomeTab, List<MediaItem>>()
        for (tab in HomeTab.entries) {
            if (tab == HomeTab.LIVE || tab == HomeTab.YOUTUBE) continue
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
                    HomeTab.LIVE, HomeTab.YOUTUBE -> emptyList()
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
        val activeTab = _uiState.value.activeTab.takeIf { it != HomeTab.LIVE && it != HomeTab.YOUTUBE } ?: HomeTab.FEATURED
        _uiState.update { it.copy(catalogState = CatalogLoadState.Loading) }

        val sessionWarmJob = if (!allowLiveReplacement && hasInternetNetwork()) {
            viewModelScope.launch(Dispatchers.IO) {
                runCatching { networkRepo.portalClient.ensureSession() }
            }
        } else {
            null
        }

        val prefsForPrewarm = initialPrefs ?: prefsRepo.preferencesFlow.first()

        invalidateNovedadesLock()
        val (cachedByTab, vodTabTimestamps, cachedYouTubeSnap) = withContext(Dispatchers.IO) {
            val cached = CatalogDiskCache.readVodTabCatalogs(appContext.filesDir)
            val timestamps = if (cached.isNotEmpty()) CatalogDiskCache.readVodTabTimestamps(appContext.filesDir) else emptyMap()
            val ytSnap = CatalogDiskCache.readYouTubeFeedCache(appContext.filesDir)
            Triple(cached, timestamps, ytSnap)
        }
        val cachedYtVideos = CatalogDiskCache.filterYouTubeVideosForSubscriptions(
            videos = cachedYouTubeSnap.videos,
            subscriptions = prefsForPrewarm.youtubeSubscriptions
        )
        if (cachedYtVideos.isNotEmpty()) {
            cachedYtVideos.forEach { yt ->
                val media = yt.toMediaItem()
                youtubeVideoCache[media.id] = media
                cacheVodItem(media)
            }
        }
        val nowMs = System.currentTimeMillis()
        val freshCachedVodTabs = HomeTab.entries
            .filter { tab ->
                tab != HomeTab.LIVE &&
                    tab != HomeTab.YOUTUBE &&
                    CatalogDiskCache.isFresh(vodTabTimestamps[tab.name] ?: 0L, nowMs) &&
                    (cachedByTab[tab]?.size ?: 0) >= 5
            }
            .toSet()
        if (!allowLiveReplacement) {
            loadedRemoteVodTabs.addAll(freshCachedVodTabs)
            for (tab in freshCachedVodTabs) {
                vodTabTimestamps[tab.name]?.let { ts ->
                    vodTabSessionSyncedAtMs[tab] = ts
                }
            }
        }
        val isActiveTabCacheFresh = activeTab in freshCachedVodTabs

        val (initialTabMap, initialBase, initialProjection, initialPopular) = withContext(Dispatchers.Default) {
            val snapshot = if (freshCachedVodTabs.size < HomeTab.entries.count { it != HomeTab.LIVE && it != HomeTab.YOUTUBE }) {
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

        val novedadesVodTabs = listOf(
            HomeTab.FEATURED,
            HomeTab.MOVIES,
            HomeTab.SERIES,
            HomeTab.KIDS,
            HomeTab.ANIME,
            HomeTab.NOVELAS
        )
        val tabsToSyncInSplash = novedadesVodTabs.filter { tab ->
            allowLiveReplacement || tab !in freshCachedVodTabs
        }
        val isYouTubeDiskCacheFresh = cachedYtVideos.isNotEmpty() &&
            CatalogDiskCache.isFresh(cachedYouTubeSnap.savedAtMs, nowMs)
        if (isYouTubeDiskCacheFresh) {
            youtubeFeedLoadedAtMs = cachedYouTubeSnap.savedAtMs
        }

        if (sessionWarmJob != null && tabsToSyncInSplash.isNotEmpty()) {
            val splashWaitMs = if (hasInternetNetwork()) 2_400L else 120L
            withTimeoutOrNull(splashWaitMs) {
                sessionWarmJob.join()
            }
        }

        val continueWatchingPrewarmJob = if (!allowLiveReplacement) {
            startContinueWatchingPrewarm(
                prefs = prefsForPrewarm,
                seedItems = initialBase,
                maxEntries = if (BuildConfig.IS_MOBILE) 5 else 4
            )
        } else {
            null
        }

        val hasOnlineNetwork = hasInternetNetwork()

        vodByTab.clear()
        vodByTab.putAll(initialTabMap)
        projectedVodSource = initialBase
        vodTabProjections.clear()
        vodTabProjections[activeTab] = initialProjection

        val hydratedBase = initialBase.map { item -> detailCache[item.id] ?: item }
        projectedVodSource = hydratedBase

        _uiState.update { state ->
            state.copy(
                vodItems = hydratedBase,
                popularVodItems = initialPopular,
                youtubeVideos = cachedYtVideos.ifEmpty { state.youtubeVideos }
            )
        }

        // During Splash: warm Continue Watching + sync only VOD categories / YouTube whose 24h midnight cache expired
        // (no Live TV channel pre-warming during splash).
        val needsSplashNetworkSync = tabsToSyncInSplash.isNotEmpty() || (!isYouTubeDiskCacheFresh && hasOnlineNetwork)
        val splashSyncBudgetMs = if (hasOnlineNetwork && (needsSplashNetworkSync || continueWatchingPrewarmJob != null)) 8_500L else 0L
        if (splashSyncBudgetMs > 0L) {
            withTimeoutOrNull(splashSyncBudgetMs) {
                coroutineScope {
                    if (continueWatchingPrewarmJob != null) {
                        launch {
                            withTimeoutOrNull(4_200L) {
                                continueWatchingPrewarmJob.join()
                            }
                        }
                    }
                    if (tabsToSyncInSplash.isNotEmpty() && hasOnlineNetwork) {
                        val vodGate = Semaphore(3)
                        tabsToSyncInSplash.forEach { tab ->
                            launch {
                                vodGate.withPermit {
                                    fetchAndMergeRemoteVodTab(
                                        tab = tab,
                                        forceUpdateProjection = tab == HomeTab.FEATURED || tab == activeTab,
                                        publishReadyState = false
                                    )
                                }
                            }
                        }
                    }
                    if (hasOnlineNetwork && !isYouTubeDiskCacheFresh) {
                        launch {
                            refreshYouTubeFeedInternal(forceRefresh = false)
                        }
                    }
                }
            }
        }

        val settledVod = _uiState.value.vodItems.ifEmpty { hydratedBase }
        val settledYt = _uiState.value.youtubeVideos
        val settledSubs = prefsRepo.preferencesFlow.first().youtubeSubscriptions
        lockNovedadesSnapshot(
            vodItems = settledVod,
            youtubeVideos = settledYt,
            youtubeSubscriptions = settledSubs
        )

        val latestBase = _uiState.value.vodItems.ifEmpty { hydratedBase }
        _uiState.update {
            it.copy(
                vodItems = latestBase,
                popularVodItems = it.popularVodItems.ifEmpty { initialPopular },
                isLoadingYouTube = false,
                catalogState = CatalogLoadState.Ready("Mi TV + · ${latestBase.size} títulos")
            )
        }

        val activeSyncedToday = (vodTabSessionSyncedAtMs[activeTab] ?: 0L).let {
            CatalogDiskCache.isFresh(it, System.currentTimeMillis())
        }
        val remoteJob = if (activeTab != HomeTab.FEATURED &&
            (allowLiveReplacement || !isActiveTabCacheFresh || !activeSyncedToday)
        ) {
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
                val isFreshToday = tab in loadedRemoteVodTabs &&
                    CatalogDiskCache.isFresh(lastSynced, System.currentTimeMillis())
                if (isFreshToday) continue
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
        if (tab == HomeTab.LIVE || tab == HomeTab.YOUTUBE) return
        val lastSynced = vodTabSessionSyncedAtMs[tab] ?: 0L
        val syncedRecently = CatalogDiskCache.isFresh(lastSynced, System.currentTimeMillis())
        if (!forceReload && syncedRecently && tab in loadedRemoteVodTabs) return
        if (!forceReload && vodTabLoadJobs[tab]?.isActive == true) return
        vodTabLoadJobs[tab]?.cancel()
        vodTabLoadJobs[tab] = viewModelScope.launch {
            fetchAndMergeRemoteVodTab(tab, forceUpdateProjection = true)
        }
    }

    private suspend fun fetchAndMergeRemoteVodTab(
        tab: HomeTab,
        forceUpdateProjection: Boolean = false,
        publishReadyState: Boolean = true
    ) {
        awaitPlaybackYield()
        val fetched = networkRepo.fetchPortalCatalogForTab(tab).getOrElse { err ->
            if (err is CancellationException) throw err
            emptyList()
        }
        if (fetched.isEmpty()) return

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
                    catalogState = if (publishReadyState) {
                        CatalogLoadState.Ready("Catálogo actualizado (${combined.size} títulos)")
                    } else {
                        it.catalogState
                    }
                )
            }
        }
    }

    fun cacheVodItem(item: MediaItem) {
        val current = detailCache[item.id]
        if (current == null || (current.seasons.isEmpty() && item.seasons.isNotEmpty())) {
            detailCache[item.id] = item
        }
    }

    fun loadDetailIfNeeded(mediaId: String, force: Boolean = false) {
        val existing = findMediaById(mediaId) ?: return
        val candidate = detailCache[mediaId] ?: existing
        if (candidate != existing) {
            replaceItemInState(candidate)
        }
        if (!candidate.isPortal && !candidate.isExternalVod) return

        val needsCoreMeta = (candidate.isSeriesLike && candidate.seasons.isEmpty()) ||
            candidate.posterUrl.isBlank() ||
            candidate.synopsis.isBlank() ||
            candidate.synopsis.startsWith("Disponible en Mi TV +") ||
            candidate.synopsis.startsWith("Disponible en MultiVision") ||
            candidate.synopsis.startsWith("Continuar reproducción")
        val needsSeriesDiscovery = !needsCoreMeta &&
            candidate.seasons.isEmpty() &&
            (force || attemptedDetailDiscoveryIds.add(mediaId))
        val needsCountryOnly = !needsCoreMeta &&
            !needsSeriesDiscovery &&
            candidate.isPortal &&
            candidate.country.isBlank() &&
            attemptedDetailCountryIds.add(mediaId)
        if (!force && !needsCoreMeta && !needsSeriesDiscovery && !needsCountryOnly) return

        val showLoader = needsCoreMeta || needsSeriesDiscovery || force
        viewModelScope.launch {
            if (showLoader) {
                _uiState.update { it.copy(isLoadingDetail = true) }
            }
            try {
                val enriched = networkRepo.fetchMediaDetail(candidate)
                detailCache[mediaId] = enriched
                replaceItemInState(enriched)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Keep cached/partial candidate on network error without crashing or hanging loader
            } finally {
                if (showLoader) {
                    _uiState.update { it.copy(isLoadingDetail = false) }
                }
            }
        }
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

    private fun computeSubsSignature(subs: List<YouTubeChannelSubscription>): String =
        subs.map { it.stableKey.lowercase() }.sorted().joinToString("|")

    private fun invalidateNovedadesLock() {
        lockedNovedadesItems = null
        lockedNovedadesSubsKey = ""
        lockedNovedadesHasYoutube = false
    }

    private fun lockNovedadesSnapshot(
        vodItems: List<MediaItem>,
        youtubeVideos: List<YouTubeVideoItem>,
        youtubeSubscriptions: List<YouTubeChannelSubscription>
    ): List<MediaItem> {
        val built = cu.mitvplus.raat.data.NovedadesRailBuilder.build(
            youtubeSubscriptions = youtubeSubscriptions,
            youtubeVideos = youtubeVideos,
            allVodItems = vodItems,
            vodByTab = vodByTab.toMap()
        )
        lockedNovedadesItems = built
        lockedNovedadesSubsKey = computeSubsSignature(youtubeSubscriptions)
        lockedNovedadesHasYoutube = built.any { it.isYouTube }
        return built
    }

    fun novedadesItems(
        vodItems: List<MediaItem> = _uiState.value.vodItems,
        youtubeVideos: List<cu.mitvplus.raat.data.youtube.YouTubeVideoItem> = _uiState.value.youtubeVideos,
        youtubeSubscriptions: List<YouTubeChannelSubscription> = preferences.value.youtubeSubscriptions
    ): List<MediaItem> {
        val matchesLiveState = vodItems === _uiState.value.vodItems &&
            youtubeVideos === _uiState.value.youtubeVideos
        val subsSig = computeSubsSignature(youtubeSubscriptions)
        val settled = lockedNovedadesItems
        if (matchesLiveState && settled != null && lockedNovedadesSubsKey == subsSig) {
            if (lockedNovedadesHasYoutube || youtubeVideos.isEmpty()) {
                return settled
            }
            // Splash finished before YouTube videos arrived; fill them once cleanly without shifting again
            return lockNovedadesSnapshot(vodItems, youtubeVideos, youtubeSubscriptions)
        }
        return cu.mitvplus.raat.data.NovedadesRailBuilder.build(
            youtubeSubscriptions = youtubeSubscriptions,
            youtubeVideos = youtubeVideos,
            allVodItems = vodItems,
            vodByTab = vodByTab.toMap()
        )
    }

    fun findMediaById(mediaId: String): MediaItem? {
        return detailCache[mediaId]
            ?: youtubeVideoCache[mediaId]
            ?: _uiState.value.youtubeVideos.firstOrNull { "yt_${it.videoId}" == mediaId }?.toMediaItem()
            ?: _uiState.value.precomputedSearchResults.youtubeResults.firstOrNull { "yt_${it.videoId}" == mediaId }?.toMediaItem()
            ?: _uiState.value.vodItems.find { it.id == mediaId }
            ?: _uiState.value.remoteSearchResults.find { it.id == mediaId }
            ?: preferences.value.watchHistory[mediaId]?.let { WatchHistoryHelper.toMediaItem(it) }
    }

    fun prewarmVodDetail(item: MediaItem, episode: EpisodeItem? = null) {
        if (isPlaybackActiveFlow.value) return
        val prefHeight = if (item.isYouTube) {
            effectiveResolutionForYouTubeVideo(item.id)
        } else {
            preferences.value.preferredResolutionHeight
        }
        val historyEntry = preferences.value.watchHistory[item.id]
        val resumePosMs = WatchHistoryHelper.resolveResumePositionMs(historyEntry, episode)
        val estimatedDurMs = when {
            historyEntry != null && historyEntry.durationMs > 30_000L -> historyEntry.durationMs
            episode != null && episode.durationMinutes > 0 -> episode.durationMinutes.toLong() * 60_000L
            item.durationMinutes > 0 -> item.durationMinutes.toLong() * 60_000L
            else -> 0L
        }
        val prefAudio = preferences.value.effectivePreferencesForVod(item.id).audioLanguage
        VodMediaCache.prewarmVodStreamAsync(
            context = appContext,
            mediaId = item.id,
            episodeId = episode?.id,
            preferredHeight = prefHeight,
            preferredAudioLanguage = prefAudio,
            resumePositionMs = resumePosMs,
            estimatedDurationMs = estimatedDurMs
        ) {
            if (item.isYouTube) {
                val ytStream = youtubeRepo.resolvePlayback(item, prefHeight)
                if (ytStream != null) Result.success(ytStream)
                else Result.failure(Exception("YouTube stream unavailable"))
            } else {
                networkRepo.resolveVodStream(
                    item = item,
                    episode = episode,
                    preferredHeight = prefHeight,
                    trackIndex = null,
                    force = false
                )
            }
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

    fun openVodPlayback(item: MediaItem, episode: EpisodeItem? = null) {
        cancelBackgroundCatalogSyncForPlayback()
        val prevOpen = _uiState.value.activePlayback
        if (prevOpen != null) {
            cancelActivePlaybackConnections(closeLiveSockets = prevOpen is PlayerTarget.Live)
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
            (effectiveItem.isPortal || effectiveItem.isExternalVod)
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
        VodMediaCache.cancelPrewarm()
        cancelBackgroundCatalogSyncForPlayback()
        val currentOpen = _uiState.value.activePlayback
        val isSameAsOpen = (currentOpen as? PlayerTarget.Live)?.channel?.id == channel.id
        if (!isSameAsOpen) {
            cancelActivePlaybackConnections(closeLiveSockets = true)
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
        val previousTarget = _uiState.value.activePlayback
        if (previousTarget != target) {
            cancelActivePlaybackConnections(
                closeLiveSockets = previousTarget is PlayerTarget.Live || target is PlayerTarget.Live
            )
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
        isPlaybackActiveFlow.value = false
        isPlayerBufferingFlow.value = false
        cancelActivePlaybackConnections(closeLiveSockets = closingLiveChannel != null)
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
            is PlayerTarget.Vod -> {
                if (target.item.isYouTube) {
                    val effectiveYtHeight = _uiState.value.perYouTubeVideoResolutionHeight[target.item.id]
                        ?: preferredHeight
                    val ytStream = youtubeRepo.resolvePlayback(
                        item = target.item,
                        preferredHeight = effectiveYtHeight,
                        forceRefresh = force || autoResetOnBlock,
                        rotateStrategyOnBlock = autoResetOnBlock
                    )
                    if (ytStream != null) {
                        Result.success(ytStream)
                    } else {
                        Result.failure(Exception("No se pudo conectar con este video de YouTube."))
                    }
                } else {
                    networkRepo.resolveVodStream(
                        item = target.item,
                        episode = target.episode,
                        preferredHeight = preferredHeight,
                        trackIndex = trackIndex,
                        force = force,
                        autoResetOnBlock = autoResetOnBlock
                    )
                }
            }
            is PlayerTarget.Live -> {
                if (force || autoResetOnBlock) {
                    networkRepo.invalidateLiveStreamCache(target.channel)
                }
                networkRepo.resolveLiveStream(
                    channel = target.channel,
                    preferredHeight = preferredHeight,
                    trackIndex = trackIndex,
                    force = force,
                    autoResetOnBlock = autoResetOnBlock
                )
            }
        }
    }

    suspend fun resolveSeekableVodFallback(
        target: PlayerTarget.Vod,
        excludedUrls: Set<String> = emptySet()
    ): Result<ResolvedStream> {
        return networkRepo.rescueVodToSeekableStream(
            item = target.item,
            episode = target.episode,
            excludedUrls = excludedUrls
        )
    }

    fun selectLiveChannel(channel: LiveChannel) {
        knownChannelsById[channel.id] = channel
        _uiState.update { it.copy(selectedLiveChannelId = channel.id) }
        viewModelScope.launch {
            prefsRepo.recordLiveChannelWatched(channel)
        }
    }

    private fun computeVisibleLiveChannelsSnapshot(
        state: AppUiState,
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
                    !M3uAndCatalogParser.isGenericChannelCategory(cat) &&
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
            if (WatchHistoryHelper.isCompleted(entry)) {
                prefsRepo.removeWatchHistoryEntry(item.id)
            } else {
                prefsRepo.saveWatchProgress(entry)
            }
        }
    }

    fun removeWatchProgress(mediaId: String) {
        if (mediaId.isBlank()) return
        viewModelScope.launch {
            prefsRepo.removeWatchHistoryEntry(mediaId)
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
        seasonalThemeMode: cu.mitvplus.raat.data.model.SeasonalThemeMode? = null
    ) {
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
                seasonalThemeMode = seasonalThemeMode
            )
        }
    }

    fun setWeatherCityId(cityId: String) {
        val clean = cityId.trim().filter { it.isDigit() }
            .ifEmpty { WeatherUiState.DEFAULT_CITY_ID }
        lastObservedWeatherCityId = clean
        viewModelScope.launch {
            prefsRepo.setWeatherCityId(clean)
            refreshWeather(cityId = clean, forceRefresh = true)
        }
    }

    fun refreshWeather(
        cityId: String = preferences.value.weatherCityId,
        forceRefresh: Boolean = true
    ) {
        val cleanCityId = cityId.trim().filter { it.isDigit() }
            .ifEmpty { WeatherUiState.DEFAULT_CITY_ID }
        if (!weatherRepo.hasConfiguredApiKey()) {
            _uiState.update {
                it.copy(
                    weatherState = WeatherUiState(
                        cityId = cleanCityId,
                        hasApiKey = false,
                        errorMessage = null
                    )
                )
            }
            return
        }
        weatherRefreshJob?.cancel()
        weatherRefreshJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    weatherState = it.weatherState.copy(
                        cityId = cleanCityId,
                        isLoading = true,
                        hasApiKey = true
                    )
                )
            }
            val result = weatherRepo.fetchCurrentWeather(
                rawCityId = cleanCityId,
                forceRefresh = forceRefresh
            )
            _uiState.update { it.copy(weatherState = result) }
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
        channels: List<LiveChannel>,
        youtubeResults: List<YouTubeVideoItem> = emptyList()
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
            partialSeries = partialSeries,
            youtubeResults = youtubeResults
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
            var ytResults = emptyList<YouTubeVideoItem>()
            try {
                coroutineScope {
                    val remoteDeferred = async {
                        runCatching { networkRepo.searchRemote(clean) }.getOrDefault(emptyList())
                    }
                    val ytDeferred = async {
                        runCatching { youtubeRepo.searchVideos(clean, limit = 14) }.getOrDefault(emptyList())
                    }
                    remote = remoteDeferred.await()
                    ytResults = ytDeferred.await()
                }
                ytResults.forEach { yt ->
                    val media = yt.toMediaItem()
                    youtubeVideoCache[media.id] = media
                    cacheVodItem(media)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                remote = emptyList()
                ytResults = emptyList()
            } finally {
                if (activeSearchToken == token) {
                    val stateSnap = _uiState.value
                    val channels = stateSnap.searchableChannels.ifEmpty { allKnownLiveChannels() }
                    val precomputed = withContext(Dispatchers.Default) {
                        buildPrecomputedSearchResults(clean, stateSnap.vodItems, remote, channels, ytResults)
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

    private fun buildPortalSessionSnapshot(
        existing: PortalSessionInfoUiState = _uiState.value.portalSessionInfo
    ): PortalSessionInfoUiState {
        val status = networkRepo.portalClient.status()
        val modeLabel = when {
            !status.ready -> "Sin sesión activa"
            status.usesSeed -> "Semilla de respaldo"
            status.isShared -> "Cuenta compartida"
            else -> "Dispositivo propio"
        }
        return existing.copy(
            ready = status.ready,
            modeLabel = modeLabel,
            userId = status.userId,
            sn = status.sn,
            activeSeedId = status.activeSeedId,
            usableSeeds = status.usableSeeds,
            totalSeeds = status.totalSeeds,
            deadSeedsCount = status.deadSeedsCount,
            deviceSummary = status.deviceSummary,
            macAddress = status.macAddress,
            apkVersion = status.apkVersion,
            preferredHost = status.preferredHost,
            sessionAgeMinutes = status.sessionAgeMinutes,
            seedsUpdatedAgeMinutes = status.seedsUpdatedAgeMinutes,
            lastError = status.lastError,
            provenLiveServers = DnsXResolver.provenLiveServerHosts(),
            penalizedLiveServers = DnsXResolver.penalizedLiveServerHostsWithRemainingSec(),
            provenVodServers = VodMediaCache.provenVodHosts(),
            penalizedVodServers = VodMediaCache.degradedVodHostsWithRemainingSec()
        )
    }

    fun refreshPortalSessionInfo() {
        viewModelScope.launch(Dispatchers.IO) {
            val snapshot = buildPortalSessionSnapshot()
            _uiState.update { it.copy(portalSessionInfo = snapshot) }
        }
    }

    fun resetPortalSession() {
        if (_uiState.value.portalSessionInfo.isResettingSession) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    portalSessionInfo = it.portalSessionInfo.copy(
                        isResettingSession = true,
                        sessionActionMessage = "Reiniciando sesión e identidad…",
                        sessionActionSuccess = null
                    )
                )
            }
            val result = withContext(Dispatchers.IO) {
                networkRepo.resetPortalIdentity()
            }
            val snapshot = withContext(Dispatchers.IO) {
                buildPortalSessionSnapshot()
            }
            _uiState.update {
                it.copy(
                    portalSessionInfo = snapshot.copy(
                        isResettingSession = false,
                        sessionActionMessage = result.status,
                        sessionActionSuccess = result.isHealthy
                    )
                )
            }
        }
    }

    fun setDnsMode(mode: String) {
        val normalized = when (mode.trim().lowercase()) {
            "system", "direct", "directo" -> "system"
            "doh", "secure", "seguro" -> "doh"
            else -> "auto"
        }
        DnsXResolver.setMode(normalized)
        viewModelScope.launch {
            prefsRepo.setDnsMode(normalized)
            val snapshot = withContext(Dispatchers.IO) { buildPortalSessionSnapshot() }
            _uiState.update { it.copy(portalSessionInfo = snapshot) }
        }
    }

    fun setUnstableNetworkMode(enabled: Boolean) {
        DnsXResolver.setUnstableNetworkMode(enabled)
        viewModelScope.launch {
            prefsRepo.setUnstableNetworkMode(enabled)
        }
    }

    fun runNetworkDiagnostics() {
        viewModelScope.launch {
            _uiState.update { it.copy(isRunningDiagnostics = true) }
            val results = networkRepo.runDiagnostics()
            val snapshot = withContext(Dispatchers.IO) { buildPortalSessionSnapshot() }
            _uiState.update {
                it.copy(
                    diagnosticResults = results,
                    isRunningDiagnostics = false,
                    portalSessionInfo = snapshot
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
                            client = DnsXResolver.playerVodStreamOkHttpClient()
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

    fun cancelDirectVodDownload(item: MediaItem, episode: EpisodeItem? = null) {
        if (!BuildConfig.IS_MOBILE) return
        val targetKey = downloadTargetKey(item.id, episode?.id)
        vodDownloadResolveJobs.remove(targetKey)?.cancel()
        val matchingActiveTasks = downloadQueue.tasksFlow.value.filter {
            it.mediaId == item.id && it.episodeId == episode?.id && it.isActive
        }
        matchingActiveTasks.forEach { task ->
            downloadQueue.cancel(task.id)
        }
        val epLabel = if (episode != null) {
            "Descarga cancelada (T${episode.seasonNumber}·E${episode.episodeNumber})"
        } else {
            "Descarga cancelada"
        }
        _uiState.update { state ->
            state.copy(
                vodDownloadState = state.vodDownloadState.copy(
                    resolvingKeys = state.vodDownloadState.resolvingKeys - targetKey,
                    feedbackMessage = epLabel,
                    isErrorFeedback = false
                )
            )
        }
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

    // ─────────────────────────────────────────────────────────────────────────────
    // Native YouTube (16:9 Only, Ad-Blocked, Subscriptions, MP4/MP3 Downloads)
    // ─────────────────────────────────────────────────────────────────────────────

    private suspend fun refreshYouTubeFeedInternal(forceRefresh: Boolean = false) {
        val current = _uiState.value
        val now = System.currentTimeMillis()
        val isFresh = current.youtubeVideos.isNotEmpty() &&
            CatalogDiskCache.isFresh(youtubeFeedLoadedAtMs, now)
        if (!forceRefresh && isFresh) return

        _uiState.update { it.copy(isLoadingYouTube = true, youtubeError = null) }
        try {
            prefsRepo.ensureDefaultYouTubeSubscriptionsSeeded()
            val subs = prefsRepo.preferencesFlow.first().youtubeSubscriptions
            val fetchedVideos = youtubeRepo.loadSubscribedFeed(subs, forceRefresh = forceRefresh)
            val existingForSubs = CatalogDiskCache.filterYouTubeVideosForSubscriptions(
                videos = _uiState.value.youtubeVideos,
                subscriptions = subs
            )
            // Keep existing cached channel videos if a network fetch returns partial or empty
            val fetchedChannelIds = fetchedVideos.mapTo(HashSet()) { it.channelId.ifBlank { it.channelHandle } }
            val merged = (fetchedVideos + existingForSubs.filter { old ->
                val oldKey = old.channelId.ifBlank { old.channelHandle }
                oldKey !in fetchedChannelIds
            })
                .distinctBy { it.videoId }
                .sortedWith(
                    compareByDescending<YouTubeVideoItem> {
                        cu.mitvplus.raat.data.youtube.YouTubeFilter.effectivePublishedTimestampMs(it, now)
                    }.thenByDescending { if (it.isLive) 1 else 0 }
                )

            if (merged.isNotEmpty()) {
                youtubeFeedLoadedAtMs = System.currentTimeMillis()
                merged.forEach { yt ->
                    val media = yt.toMediaItem()
                    youtubeVideoCache[media.id] = media
                    cacheVodItem(media)
                }
                withContext(Dispatchers.IO) {
                    CatalogDiskCache.writeYouTubeFeedCache(appContext.filesDir, merged)
                }
            }
            _uiState.update {
                it.copy(
                    youtubeVideos = merged,
                    isLoadingYouTube = false,
                    youtubeError = null
                )
            }
        } catch (ce: CancellationException) {
            _uiState.update { it.copy(isLoadingYouTube = false) }
            throw ce
        } catch (err: Throwable) {
            _uiState.update {
                it.copy(
                    isLoadingYouTube = false,
                    youtubeError = M3uAndCatalogParser.sanitizeUserErrorMessage(
                        err.message,
                        "No se pudieron cargar los canales de YouTube."
                    )
                )
            }
        }
    }

    fun loadYouTubeFeedIfNeeded(forceRefresh: Boolean = false) {
        if (forceRefresh) {
            invalidateNovedadesLock()
        }
        val current = _uiState.value
        val now = System.currentTimeMillis()
        val isFresh = current.youtubeVideos.isNotEmpty() &&
            CatalogDiskCache.isFresh(youtubeFeedLoadedAtMs, now)
        if (!forceRefresh && (isFresh || youtubeFeedJob?.isActive == true)) return

        youtubeFeedJob?.cancel()
        youtubeFeedJob = viewModelScope.launch {
            refreshYouTubeFeedInternal(forceRefresh = forceRefresh)
        }
    }

    fun selectYouTubeChannelFilter(channelKey: String) {
        _uiState.update { it.copy(selectedYouTubeChannelKey = channelKey.ifBlank { "ALL" }) }
    }

    fun isYouTubeChannelSubscribed(channelId: String, handle: String = "", name: String = ""): Boolean {
        return preferences.value.youtubeSubscriptions.any { it.matches(channelId, handle, name) }
    }

    fun toggleYouTubeSubscription(
        channelId: String,
        handle: String = "",
        name: String = "",
        avatarUrl: String = ""
    ) {
        invalidateNovedadesLock()
        viewModelScope.launch {
            prefsRepo.ensureDefaultYouTubeSubscriptionsSeeded()
            val subs = prefsRepo.preferencesFlow.first().youtubeSubscriptions
            val existing = subs.firstOrNull { it.matches(channelId, handle, name) }
            if (existing != null) {
                prefsRepo.unsubscribeYouTubeChannel(
                    channelId = existing.channelId.ifBlank { channelId },
                    handle = existing.normalizedHandle.ifBlank { handle },
                    name = existing.name.ifBlank { name }
                )
                youtubeRepo.invalidateChannelFeedCache(existing.stableKey)
                val updatedSubs = prefsRepo.preferencesFlow.first().youtubeSubscriptions
                val currentFilter = _uiState.value.selectedYouTubeChannelKey
                val resetFilter = currentFilter != "ALL" && updatedSubs.none {
                    it.stableKey.equals(currentFilter, ignoreCase = true)
                }
                val prunedVideos = _uiState.value.youtubeVideos.filterNot { video ->
                    existing.matches(video.channelId, video.channelHandle, video.channelName)
                }
                withContext(Dispatchers.IO) {
                    CatalogDiskCache.writeYouTubeFeedCache(appContext.filesDir, prunedVideos)
                }
                _uiState.update { state ->
                    state.copy(
                        selectedYouTubeChannelKey = if (resetFilter) "ALL" else state.selectedYouTubeChannelKey,
                        youtubeVideos = prunedVideos
                    )
                }
                loadYouTubeFeedIfNeeded(forceRefresh = false)
            } else {
                val sub = YouTubeChannelSubscription(
                    channelId = channelId.trim(),
                    handle = handle.trim(),
                    name = name.trim().ifBlank { handle.trim().ifBlank { "Canal de YouTube" } },
                    avatarUrl = avatarUrl.trim(),
                    addedAtMs = System.currentTimeMillis()
                )
                prefsRepo.subscribeYouTubeChannel(sub)
                youtubeRepo.invalidateChannelFeedCache(sub.stableKey)
                loadYouTubeFeedIfNeeded(forceRefresh = true)
            }
        }
    }

    fun effectiveResolutionForYouTubeVideo(mediaId: String): Int {
        return _uiState.value.perYouTubeVideoResolutionHeight[mediaId]
            ?: preferences.value.preferredResolutionHeight
    }

    fun setYouTubeVideoResolution(mediaId: String, heightPx: Int) {
        if (mediaId.isBlank()) return
        _uiState.update { state ->
            state.copy(
                perYouTubeVideoResolutionHeight = state.perYouTubeVideoResolutionHeight + (mediaId to heightPx)
            )
        }
    }

    fun loadYouTubeDownloadFormats(item: MediaItem) {
        if (!BuildConfig.IS_MOBILE) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    youtubeDownloadFormats = emptyList(),
                    isLoadingYouTubeDownloadFormats = true,
                    youtubeDownloadFormatsError = null
                )
            }
            runCatching {
                youtubeRepo.resolveDownloadFormats(item)
            }.fold(
                onSuccess = { formats ->
                    _uiState.update {
                        it.copy(
                            youtubeDownloadFormats = formats,
                            isLoadingYouTubeDownloadFormats = false,
                            youtubeDownloadFormatsError = if (formats.isEmpty()) {
                                "No se encontraron formatos descargables para este video."
                            } else {
                                null
                            }
                        )
                    }
                },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    _uiState.update {
                        it.copy(
                            youtubeDownloadFormats = emptyList(),
                            isLoadingYouTubeDownloadFormats = false,
                            youtubeDownloadFormatsError = M3uAndCatalogParser.sanitizeUserErrorMessage(
                                err.message,
                                "No se pudieron obtener las resoluciones disponibles."
                            )
                        )
                    }
                }
            )
        }
    }

    fun startYouTubeDownload(item: MediaItem, format: YouTubeDownloadFormat) {
        if (!BuildConfig.IS_MOBILE) return
        cacheVodItem(item)
        val option = VodDownloadOption(
            label = format.qualityLabel,
            heightPx = format.heightPx,
            url = format.streamUrl,
            headers = format.headers,
            isHls = false,
            audioUrl = format.audioStreamUrl,
            audioHeaders = format.headers,
            isAudioMp3 = format.isAudioMp3
        )
        downloadQueue.enqueue(
            item = item,
            episode = null,
            option = option
        )
        val msg = if (format.isAudioMp3) {
            "Descarga MP3 iniciada"
        } else {
            "Descarga ${format.qualityLabel} iniciada"
        }
        _uiState.update { state ->
            state.copy(
                vodDownloadState = state.vodDownloadState.copy(
                    feedbackMessage = msg,
                    isErrorFeedback = false
                )
            )
        }
    }
}
