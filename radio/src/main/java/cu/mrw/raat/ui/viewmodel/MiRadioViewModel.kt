package cu.mrw.raat.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import coil.ImageLoader
import coil.decode.SvgDecoder
import coil.disk.DiskCache
import coil.memory.MemoryCache
import cu.mrw.raat.data.model.RadioFilterOption
import cu.mrw.raat.data.model.RadioStation
import cu.mrw.raat.data.model.StationFilterTab
import cu.mrw.raat.data.repository.RadioCatalogClassifier
import cu.mrw.raat.data.repository.RadioRepository
import cu.mrw.raat.notifications.DeepLinkCommand
import cu.mrw.raat.player.MiRadioPlayerManager
import cu.mrw.raat.player.RadioPlayerUiState
import java.io.File
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RadioHomeUiState(
  val priorityStations: List<RadioStation> = emptyList(),
  val allStations: List<RadioStation> = emptyList(),
  val visibleStations: List<RadioStation> = emptyList(),
  val favoriteIds: Set<String> = emptySet(),
  val searchQuery: String = "",
  val selectedTab: StationFilterTab = StationFilterTab.ALL,
  val selectedCountry: String? = null,
  val selectedCategory: String? = null,
  val availableCountries: List<RadioFilterOption> = emptyList(),
  val availableCategories: List<RadioFilterOption> = emptyList(),
  val isInitialLoading: Boolean = true,
  val isLoadingMore: Boolean = false,
  val hasMorePages: Boolean = true,
  val catalogError: String? = null,
  val activeStation: RadioStation? = null,
  val isPlayerExpanded: Boolean = true,
  val showAboutDialog: Boolean = false,
) {
  val totalVisibleCount: Int
    get() = priorityStations.size + visibleStations.size
}

class MiRadioViewModel(application: Application) : AndroidViewModel(application) {

  private val repository = RadioRepository(application)
  val playerManager = MiRadioPlayerManager(application, repository.okHttpClient)

  private val imageHttpClient = repository.okHttpClient.newBuilder()
    .addInterceptor { chain ->
      val req = chain.request().newBuilder()
        .header(
          "User-Agent",
          "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36",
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
        .directory(File(application.cacheDir, "coil_radio_logos"))
        .maxSizeBytes(30L * 1024L * 1024L)
        .build()
    }
    .crossfade(160)
    .build()

  private val allPriorityStations: List<RadioStation> = repository.getPriorityStations()
  private var nextPage = 0
  private var pendingDeepLinkStationKey: String? = null
  private val fetchedCountryCodes = HashSet<String>()

  private val _uiState = MutableStateFlow(
    applyFilters(
      RadioHomeUiState(
        priorityStations = allPriorityStations,
        favoriteIds = repository.loadFavoriteIds(),
        isInitialLoading = true,
      ),
    ),
  )
  val uiState: StateFlow<RadioHomeUiState> = _uiState.asStateFlow()
  val playerState: StateFlow<RadioPlayerUiState> = playerManager.state

  init {
    playerManager.setSkipHandlers(
      onPrevious = ::playPreviousStation,
      onNext = ::playNextStation,
    )
    cu.mrw.raat.player.RadioPlaybackBridge.attachCloseHandler(::closePlayer)
    loadInitialStations()
  }

  fun loadInitialStations() {
    nextPage = 0
    _uiState.update {
      it.copy(
        isInitialLoading = true,
        isLoadingMore = false,
        hasMorePages = true,
        catalogError = null,
        allStations = emptyList(),
        visibleStations = emptyList(),
      )
    }
    loadNextPage()
  }

  fun loadNextPage() {
    val current = _uiState.value
    if (current.isLoadingMore || !current.hasMorePages) return
    if (current.searchQuery.isNotBlank() && current.allStations.isNotEmpty()) return

    _uiState.update { it.copy(isLoadingMore = true, catalogError = null) }
    viewModelScope.launch {
      try {
        val offset = nextPage * RadioRepository.PAGE_LIMIT
        val result = repository.fetchStationsPage(offset = offset, limit = RadioRepository.PAGE_LIMIT)
        nextPage++

        _uiState.update { state ->
          val existingUrls = state.allStations.mapTo(HashSet()) { it.url.lowercase() }
          val appended = result.stations.filter { existingUrls.add(it.url.lowercase()) }
          val combined = state.allStations + appended
          val next = state.copy(
            allStations = combined,
            isInitialLoading = false,
            isLoadingMore = false,
            hasMorePages = result.hasMore,
            catalogError = null,
          )
          applyFilters(next)
        }
        resolvePendingDeepLinkStation()
      } catch (_: Exception) {
        _uiState.update { state ->
          state.copy(
            isInitialLoading = false,
            isLoadingMore = false,
            catalogError = if (state.allStations.isEmpty()) {
              "No se pudieron cargar las emisoras. Verifica tu conexión."
            } else {
              null
            },
          )
        }
      }
    }
  }

  fun onSearchQueryChange(query: String) {
    _uiState.update { state ->
      applyFilters(state.copy(searchQuery = query))
    }
  }

  fun onSelectTab(tab: StationFilterTab) {
    _uiState.update { state ->
      applyFilters(state.copy(selectedTab = tab))
    }
  }

  fun onSelectCountry(country: String?) {
    _uiState.update { state ->
      applyFilters(state.copy(selectedCountry = country))
    }
    if (country != null) {
      val code = RadioCatalogClassifier.countryCodeForSpanishName(country)
      if (code != null && fetchedCountryCodes.add(code)) {
        viewModelScope.launch {
          _uiState.update { it.copy(isLoadingMore = true) }
          runCatching { repository.fetchStationsByCountry(code) }
            .onSuccess { fetched ->
              _uiState.update { state ->
                val existingUrls = state.allStations.mapTo(HashSet()) { it.url.lowercase() }
                val appended = fetched.filter { existingUrls.add(it.url.lowercase()) }
                val next = state.copy(
                  allStations = state.allStations + appended,
                  isLoadingMore = false,
                )
                applyFilters(next)
              }
            }
            .onFailure {
              fetchedCountryCodes.remove(code)
              _uiState.update { it.copy(isLoadingMore = false) }
            }
        }
      }
    }
  }

  fun onSelectCategory(category: String?) {
    _uiState.update { state ->
      applyFilters(state.copy(selectedCategory = category))
    }
  }

  fun clearCountryCategoryFilters() {
    _uiState.update { state ->
      applyFilters(state.copy(selectedCountry = null, selectedCategory = null))
    }
  }

  fun toggleFavorite(stationId: String) {
    _uiState.update { state ->
      val updated = state.favoriteIds.toMutableSet().apply {
        if (!add(stationId)) remove(stationId)
      }.toSet()
      repository.saveFavoriteIds(updated)
      applyFilters(state.copy(favoriteIds = updated))
    }
  }

  fun openStation(station: RadioStation) {
    _uiState.update { it.copy(activeStation = station, isPlayerExpanded = true) }
    playerManager.playStation(station)
  }

  fun minimizePlayer() {
    if (_uiState.value.activeStation != null) {
      _uiState.update { it.copy(isPlayerExpanded = false) }
    }
  }

  fun expandPlayer() {
    if (_uiState.value.activeStation != null) {
      _uiState.update { it.copy(isPlayerExpanded = true) }
    }
  }

  fun closePlayer() {
    playerManager.stop()
    _uiState.update { it.copy(activeStation = null, isPlayerExpanded = true) }
  }

  fun playNextStation() {
    stepStation(delta = 1)
  }

  fun playPreviousStation() {
    stepStation(delta = -1)
  }

  private fun stepStation(delta: Int) {
    val state = _uiState.value
    val queue = (state.priorityStations + state.visibleStations)
      .ifEmpty { allPriorityStations + state.allStations }
      .distinctBy { it.id }
    if (queue.isEmpty()) return

    val currentId = state.activeStation?.id
    val currentIdx = queue.indexOfFirst { it.id == currentId }
    val targetIdx = if (currentIdx == -1) {
      0
    } else {
      ((currentIdx + delta) % queue.size + queue.size) % queue.size
    }
    val nextStation = queue[targetIdx]
    _uiState.update { it.copy(activeStation = nextStation) }
    playerManager.playStation(nextStation)
  }

  fun openAbout() {
    _uiState.update { it.copy(showAboutDialog = true) }
  }

  fun closeAbout() {
    _uiState.update { it.copy(showAboutDialog = false) }
  }

  fun handleDeepLink(command: DeepLinkCommand) {
    val screen = command.pantallaDestino.trim().lowercase(Locale.ROOT)
    val param = command.parametroId.trim()

    when (screen) {
      "acerca", "about" -> openAbout()
      "favoritas", "favoritos", "favorites" -> {
        closePlayer()
        onSelectTab(StationFilterTab.FAVORITES)
      }
      "populares", "popular", "prioritarias", "prioritarios", "priority" -> {
        closePlayer()
        onSelectTab(StationFilterTab.PRIORITY)
      }
      "inicio", "home", "catalogo", "todas" -> {
        closePlayer()
        onSelectTab(StationFilterTab.ALL)
        if (param.isNotBlank()) onSearchQueryChange(param)
      }
      "buscar", "search" -> {
        closePlayer()
        onSelectTab(StationFilterTab.ALL)
        onSearchQueryChange(param)
      }
      "player", "emisora", "radio", "station", "reproductor" -> {
        if (param.isNotBlank()) {
          val match = findStationByKey(param)
          if (match != null) {
            pendingDeepLinkStationKey = null
            openStation(match)
          } else {
            pendingDeepLinkStationKey = param
            onSearchQueryChange(param)
          }
        }
      }
      else -> {
        if (param.isNotBlank()) {
          val match = findStationByKey(param)
          if (match != null) {
            openStation(match)
          } else {
            onSearchQueryChange(param)
          }
        }
      }
    }
  }

  private fun resolvePendingDeepLinkStation() {
    val key = pendingDeepLinkStationKey ?: return
    val match = findStationByKey(key) ?: return
    pendingDeepLinkStationKey = null
    openStation(match)
  }

  private fun findStationByKey(rawKey: String): RadioStation? {
    val needle = rawKey.trim().lowercase(Locale.ROOT)
    if (needle.isEmpty()) return null
    val all = allPriorityStations + _uiState.value.allStations
    return all.firstOrNull { it.id.equals(needle, ignoreCase = true) }
      ?: all.firstOrNull { it.name.equals(needle, ignoreCase = true) }
      ?: all.firstOrNull { it.name.lowercase(Locale.ROOT).contains(needle) }
  }

  private fun applyFilters(state: RadioHomeUiState): RadioHomeUiState {
    val q = state.searchQuery.trim().lowercase()

    fun matchesSearch(station: RadioStation): Boolean {
      if (q.isEmpty()) return true
      return station.name.lowercase().contains(q) ||
        station.country.lowercase().contains(q) ||
        station.category.lowercase().contains(q) ||
        station.tags.lowercase().contains(q) ||
        RadioCatalogClassifier.primaryCategory(station).lowercase().contains(q)
    }

    fun matchesCountry(station: RadioStation): Boolean =
      state.selectedCountry == null || station.country.equals(state.selectedCountry, ignoreCase = true)

    fun matchesCategory(station: RadioStation): Boolean =
      state.selectedCategory == null ||
        RadioCatalogClassifier.primaryCategory(station).equals(state.selectedCategory, ignoreCase = true)

    fun matchesTab(station: RadioStation): Boolean = when (state.selectedTab) {
      StationFilterTab.ALL -> true
      StationFilterTab.PRIORITY -> station.isPriority
      StationFilterTab.FAVORITES -> state.favoriteIds.contains(station.id)
    }

    val scopeStations = if (state.selectedTab == StationFilterTab.PRIORITY) {
      allPriorityStations
    } else {
      allPriorityStations + state.allStations
    }

    val loadedCountryCounts = scopeStations
      .filter { matchesTab(it) && matchesCategory(it) && it.country.isNotBlank() }
      .groupingBy { it.country }
      .eachCount()

    val countryMap = LinkedHashMap<String, Int>(loadedCountryCounts.size + RadioCatalogClassifier.FEATURED_COUNTRIES.size)
    loadedCountryCounts.entries
      .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
      .forEach { (k, v) -> countryMap[k] = v }

    if (state.selectedTab != StationFilterTab.FAVORITES && state.selectedTab != StationFilterTab.PRIORITY) {
      RadioCatalogClassifier.FEATURED_COUNTRIES.forEach { featured ->
        countryMap.putIfAbsent(featured, 0)
      }
    }
    val countries = countryMap.entries.map { RadioFilterOption(it.key, it.value) }

    val categories = scopeStations
      .filter { matchesTab(it) && matchesCountry(it) }
      .groupingBy { RadioCatalogClassifier.primaryCategory(it) }
      .eachCount()
      .entries
      .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
      .map { RadioFilterOption(it.key, it.value) }

    val filteredPriority = allPriorityStations.filter { station ->
      matchesTab(station) && matchesSearch(station) && matchesCountry(station) && matchesCategory(station)
    }

    val filteredCatalog = if (state.selectedTab == StationFilterTab.PRIORITY) {
      emptyList()
    } else {
      state.allStations.filter { station ->
        matchesTab(station) && matchesSearch(station) && matchesCountry(station) && matchesCategory(station)
      }
    }

    return state.copy(
      priorityStations = filteredPriority,
      visibleStations = filteredCatalog,
      availableCountries = countries,
      availableCategories = categories,
    )
  }

  override fun onCleared() {
    super.onCleared()
    playerManager.release()
    imageLoader.shutdown()
  }
}
