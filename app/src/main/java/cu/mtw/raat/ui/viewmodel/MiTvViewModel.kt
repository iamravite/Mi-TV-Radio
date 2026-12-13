package cu.mtw.raat.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import coil.ImageLoader
import coil.decode.SvgDecoder
import coil.disk.DiskCache
import coil.memory.MemoryCache
import cu.mtw.raat.data.model.CatalogFilterOption
import cu.mtw.raat.data.model.ChannelFilterTab
import cu.mtw.raat.data.model.TvChannel
import cu.mtw.raat.data.model.VideoQualityOption
import cu.mtw.raat.data.repository.ChannelRepository
import cu.mtw.raat.notifications.DeepLinkCommand
import cu.mtw.raat.player.MiTvPlaybackBridge
import cu.mtw.raat.player.MiTvPlayerManager
import cu.mtw.raat.player.PlayerUiState
import java.io.File
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HomeUiState(
  val priorityHeroes: List<TvChannel> = emptyList(),
  val prioritySecondary: List<TvChannel> = emptyList(),
  val catalogChannels: List<TvChannel> = emptyList(),
  val favoriteIds: Set<String> = emptySet(),
  val searchQuery: String = "",
  val selectedTab: ChannelFilterTab = ChannelFilterTab.ALL,
  val selectedCountry: String? = null,
  val selectedCategory: String? = null,
  val availableCountries: List<CatalogFilterOption> = emptyList(),
  val availableCategories: List<CatalogFilterOption> = emptyList(),
  val isRefreshing: Boolean = false,
  val catalogError: String? = null,
  val activeChannel: TvChannel? = null,
  val isPlayerExpanded: Boolean = true,
  val isFullscreen: Boolean = false,
  val isInPipMode: Boolean = false,
  val showAboutDialog: Boolean = false,
) {
  val totalVisibleCount: Int
    get() = priorityHeroes.size + prioritySecondary.size + catalogChannels.size
}

class MiTvViewModel(application: Application) : AndroidViewModel(application) {

  private val repository = ChannelRepository(application)
  val playerManager = MiTvPlayerManager(application, repository.okHttpClient, repository)

  private val imageHttpClient = repository.okHttpClient.newBuilder()
    .addInterceptor { chain ->
      val req = chain.request().newBuilder()
        .header(
          "User-Agent",
          "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36",
        )
        .header(
          "Accept",
          "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8",
        )
        .build()
      chain.proceed(req)
    }
    .build()

  val imageLoader: ImageLoader = ImageLoader.Builder(application)
    .okHttpClient(imageHttpClient)
    .components {
      add(SvgDecoder.Factory())
    }
    .memoryCache {
      MemoryCache.Builder(application)
        .maxSizePercent(0.20)
        .build()
    }
    .diskCache {
      DiskCache.Builder()
        .directory(File(application.cacheDir, "coil_logo_cache"))
        .maxSizeBytes(30L * 1024L * 1024L)
        .build()
    }
    .crossfade(180)
    .build()

  private val allPriorityChannels: List<TvChannel> = repository.getPriorityChannels()

  private val _spaChannels = MutableStateFlow<List<TvChannel>>(emptyList())
  private val _favoriteIds = MutableStateFlow(repository.getFavoriteIds())
  private val _searchQuery = MutableStateFlow("")
  private val _selectedTab = MutableStateFlow(ChannelFilterTab.ALL)
  private val _selectedCountry = MutableStateFlow<String?>(null)
  private val _selectedCategory = MutableStateFlow<String?>(null)
  private val _isRefreshing = MutableStateFlow(false)
  private val _catalogError = MutableStateFlow<String?>(null)
  private val _activeChannel = MutableStateFlow<TvChannel?>(null)
  private val _isPlayerExpanded = MutableStateFlow(true)
  private val _isFullscreen = MutableStateFlow(false)
  private val _isInPipMode = MutableStateFlow(false)
  private val _showAboutDialog = MutableStateFlow(false)
  private var pendingDeepLinkChannelKey: String? = null

  val playerState: StateFlow<PlayerUiState> = playerManager.state

  private val facetInputs = combine(_selectedCountry, _selectedCategory) { country, category ->
    country to category
  }

  private val filterInputs = combine(
    _spaChannels,
    _favoriteIds,
    _searchQuery,
    _selectedTab,
    facetInputs,
  ) { spa, favs, query, tab, facets ->
    FilterSnapshot(spa, favs, query, tab, facets.first, facets.second)
  }

  private val playbackModeInputs = combine(
    _activeChannel,
    _isPlayerExpanded,
    _isFullscreen,
    _isInPipMode,
  ) { active, expanded, fullscreen, pip ->
    PlaybackModeSnapshot(active, expanded, fullscreen, pip)
  }

  private val metaInputs = combine(
    _isRefreshing,
    _catalogError,
    _showAboutDialog,
    playbackModeInputs,
  ) { refreshing, error, about, mode ->
    MetaSnapshot(
      isRefreshing = refreshing,
      catalogError = error,
      activeChannel = mode.activeChannel,
      isPlayerExpanded = mode.isPlayerExpanded,
      isFullscreen = mode.isFullscreen,
      isInPipMode = mode.isInPipMode,
      showAboutDialog = about,
    )
  }

  val uiState: StateFlow<HomeUiState> = combine(filterInputs, metaInputs) { f, m ->
    val q = f.query.trim().lowercase()

    fun matchesQuery(ch: TvChannel): Boolean {
      if (q.isEmpty()) return true
      if (ch.name.lowercase().contains(q)) return true
      if (ch.country.lowercase().contains(q)) return true
      if (ch.category.lowercase().contains(q)) return true
      return ch.subChannels.any { it.name.lowercase().contains(q) }
    }

    fun matchesTab(ch: TvChannel): Boolean = when (f.tab) {
      ChannelFilterTab.ALL -> true
      ChannelFilterTab.PRIORITY -> ch.isPriority
      ChannelFilterTab.FAVORITES ->
        f.favs.contains(ch.id) || ch.subChannels.any { f.favs.contains(it.id) }
    }

    fun matchesCountry(ch: TvChannel): Boolean =
      f.selectedCountry == null || ch.country.equals(f.selectedCountry, ignoreCase = true)

    fun matchesCategory(ch: TvChannel): Boolean =
      f.selectedCategory == null || ch.category.equals(f.selectedCategory, ignoreCase = true)

    val combinedScopeChannels = if (f.tab == ChannelFilterTab.PRIORITY) {
      allPriorityChannels
    } else {
      allPriorityChannels + f.spa
    }

    val countries = combinedScopeChannels
      .filter { matchesTab(it) && matchesCategory(it) && it.country.isNotBlank() }
      .groupingBy { it.country }
      .eachCount()
      .entries
      .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
      .map { CatalogFilterOption(it.key, it.value) }

    val categories = combinedScopeChannels
      .filter { matchesTab(it) && matchesCountry(it) && it.category.isNotBlank() }
      .groupingBy { it.category }
      .eachCount()
      .entries
      .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
      .map { CatalogFilterOption(it.key, it.value) }

    val heroes = allPriorityChannels
      .filter {
        it.isHeroPriority && matchesQuery(it) && matchesTab(it) &&
          matchesCountry(it) && matchesCategory(it)
      }

    val secondary = allPriorityChannels
      .filter {
        !it.isHeroPriority && matchesQuery(it) && matchesTab(it) &&
          matchesCountry(it) && matchesCategory(it)
      }

    val catalog = if (f.tab == ChannelFilterTab.PRIORITY) {
      emptyList()
    } else {
      f.spa.filter {
        matchesQuery(it) && matchesTab(it) && matchesCountry(it) && matchesCategory(it)
      }.distinctBy { it.id }
    }

    HomeUiState(
      priorityHeroes = heroes,
      prioritySecondary = secondary,
      catalogChannels = catalog,
      favoriteIds = f.favs,
      searchQuery = f.query,
      selectedTab = f.tab,
      selectedCountry = f.selectedCountry,
      selectedCategory = f.selectedCategory,
      availableCountries = countries,
      availableCategories = categories,
      isRefreshing = m.isRefreshing,
      catalogError = m.catalogError,
      activeChannel = m.activeChannel,
      isPlayerExpanded = m.isPlayerExpanded,
      isFullscreen = m.isFullscreen,
      isInPipMode = m.isInPipMode,
      showAboutDialog = m.showAboutDialog,
    )
  }.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = HomeUiState(
      priorityHeroes = allPriorityChannels.filter { it.isHeroPriority },
      prioritySecondary = allPriorityChannels.filter { !it.isHeroPriority },
      favoriteIds = _favoriteIds.value,
    ),
  )

  init {
    playerManager.setSkipHandlers(
      onPrevious = ::playPreviousChannel,
      onNext = ::playNextChannel,
    )
    MiTvPlaybackBridge.attachCloseHandler(::closePlayer)
    loadInitialCatalog()
  }

  private fun loadInitialCatalog() {
    viewModelScope.launch {
      val cached = repository.loadCachedSpaChannels()
      if (cached.isNotEmpty()) {
        _spaChannels.value = cached
        resolvePendingDeepLinkChannel()
      }
      refreshCatalog()
    }
  }

  fun refreshCatalog() {
    if (_isRefreshing.value) return
    viewModelScope.launch {
      _isRefreshing.value = true
      _catalogError.value = null
      repository.fetchSpaChannels()
        .onSuccess { list ->
          _spaChannels.value = list
          _catalogError.value = null
          resolvePendingDeepLinkChannel()
        }
        .onFailure {
          if (_spaChannels.value.isEmpty()) {
            _catalogError.value = "No se pudo cargar el catálogo general. Puedes ver los canales populares."
          }
        }
      _isRefreshing.value = false
    }
  }

  fun onSearchQueryChange(query: String) {
    _searchQuery.value = query
  }

  fun onSelectTab(tab: ChannelFilterTab) {
    _selectedTab.value = tab
  }

  fun onSelectCountry(country: String?) {
    _selectedCountry.value = country
  }

  fun onSelectCategory(category: String?) {
    _selectedCategory.value = category
  }

  fun clearCountryCategoryFilters() {
    _selectedCountry.value = null
    _selectedCategory.value = null
  }

  fun toggleFavorite(channelId: String) {
    _favoriteIds.value = repository.toggleFavorite(channelId)
  }

  fun openChannel(channel: TvChannel) {
    _activeChannel.value = channel
    _isPlayerExpanded.value = true
    playerManager.playChannel(channel)
  }

  fun minimizePlayer() {
    if (_activeChannel.value != null) {
      _isFullscreen.value = false
      _isPlayerExpanded.value = false
    }
  }

  fun expandPlayer() {
    if (_activeChannel.value != null) {
      _isPlayerExpanded.value = true
    }
  }

  fun setInPipMode(inPip: Boolean) {
    _isInPipMode.value = inPip
    if (inPip && _activeChannel.value != null) {
      _isFullscreen.value = false
      _isPlayerExpanded.value = true
    }
  }

  fun pauseForPipDismiss() {
    playerManager.pause()
  }

  fun closePlayer() {
    _isFullscreen.value = false
    _isPlayerExpanded.value = true
    _isInPipMode.value = false
    _activeChannel.value = null
    playerManager.stop()
  }

  fun playNextChannel() {
    stepChannel(delta = 1)
  }

  fun playPreviousChannel() {
    stepChannel(delta = -1)
  }

  private fun stepChannel(delta: Int) {
    val state = uiState.value
    val queue = (state.priorityHeroes + state.prioritySecondary + state.catalogChannels)
      .ifEmpty { allPriorityChannels + _spaChannels.value }
      .distinctBy { it.id }
    if (queue.isEmpty()) return

    val currentId = _activeChannel.value?.id
    val currentIdx = queue.indexOfFirst { it.id == currentId }
    val targetIdx = if (currentIdx == -1) {
      0
    } else {
      ((currentIdx + delta) % queue.size + queue.size) % queue.size
    }
    val nextChannel = queue[targetIdx]
    _activeChannel.value = nextChannel
    playerManager.playChannel(nextChannel)
  }

  fun toggleFullscreen() {
    _isFullscreen.update { !it }
  }

  fun setFullscreen(fullscreen: Boolean) {
    _isFullscreen.value = fullscreen
  }

  fun selectQuality(option: VideoQualityOption) {
    playerManager.selectQuality(option)
  }

  fun openAbout() {
    _showAboutDialog.value = true
  }

  fun closeAbout() {
    _showAboutDialog.value = false
  }

  fun handleDeepLink(command: DeepLinkCommand) {
    val screen = command.pantallaDestino.trim().lowercase(Locale.ROOT)
    val param = command.parametroId.trim()

    when (screen) {
      "acerca", "about" -> openAbout()
      "favoritos", "favorites" -> {
        closePlayer()
        onSelectTab(ChannelFilterTab.FAVORITES)
      }
      "populares", "popular", "prioritarios", "priority" -> {
        closePlayer()
        onSelectTab(ChannelFilterTab.PRIORITY)
      }
      "inicio", "home", "catalogo", "todos" -> {
        closePlayer()
        onSelectTab(ChannelFilterTab.ALL)
        if (param.isNotBlank()) onSearchQueryChange(param)
      }
      "buscar", "search" -> {
        closePlayer()
        onSelectTab(ChannelFilterTab.ALL)
        onSearchQueryChange(param)
      }
      "player", "canal", "channel", "reproductor" -> {
        if (param.isNotBlank()) {
          val match = findChannelByKey(param)
          if (match != null) {
            pendingDeepLinkChannelKey = null
            openChannel(match)
          } else {
            pendingDeepLinkChannelKey = param
            onSearchQueryChange(param)
          }
        }
      }
      else -> {
        if (param.isNotBlank()) {
          val match = findChannelByKey(param)
          if (match != null) {
            openChannel(match)
          } else {
            onSearchQueryChange(param)
          }
        }
      }
    }
  }

  private fun resolvePendingDeepLinkChannel() {
    val key = pendingDeepLinkChannelKey ?: return
    val match = findChannelByKey(key) ?: return
    pendingDeepLinkChannelKey = null
    openChannel(match)
  }

  private fun findChannelByKey(rawKey: String): TvChannel? {
    val needle = rawKey.trim().lowercase(Locale.ROOT)
    if (needle.isEmpty()) return null
    val flatPriority = allPriorityChannels.flatMap { listOf(it) + it.subChannels }
    val all = flatPriority + _spaChannels.value
    return all.firstOrNull { it.id.equals(needle, ignoreCase = true) }
      ?: all.firstOrNull { it.name.equals(needle, ignoreCase = true) }
      ?: all.firstOrNull { it.name.lowercase(Locale.ROOT).contains(needle) }
  }

  override fun onCleared() {
    super.onCleared()
    playerManager.release()
  }

  private data class FilterSnapshot(
    val spa: List<TvChannel>,
    val favs: Set<String>,
    val query: String,
    val tab: ChannelFilterTab,
    val selectedCountry: String?,
    val selectedCategory: String?,
  )

  private data class PlaybackModeSnapshot(
    val activeChannel: TvChannel?,
    val isPlayerExpanded: Boolean,
    val isFullscreen: Boolean,
    val isInPipMode: Boolean,
  )

  private data class MetaSnapshot(
    val isRefreshing: Boolean,
    val catalogError: String?,
    val activeChannel: TvChannel?,
    val isPlayerExpanded: Boolean,
    val isFullscreen: Boolean,
    val isInPipMode: Boolean,
    val showAboutDialog: Boolean,
  )
}
