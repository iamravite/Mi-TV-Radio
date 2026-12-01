package cu.mtw.raat.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import coil.ImageLoader
import coil.decode.SvgDecoder
import coil.disk.DiskCache
import coil.memory.MemoryCache
import cu.mtw.raat.data.model.FireTvChannel
import cu.mtw.raat.data.model.VideoQualityOption
import cu.mtw.raat.data.repository.FireTvChannelRepository
import cu.mtw.raat.player.FireTvPlayerManager
import cu.mtw.raat.player.FireTvPlayerUiState
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class FireTvPanel {
  NONE,
  QUALITY,
  OTROS,
}

data class FireTvUiState(
  val mainChannels: List<FireTvChannel> = emptyList(),
  val otrosChannels: List<FireTvChannel> = emptyList(),
  val activeChannel: FireTvChannel,
  val isOsdVisible: Boolean = true,
  val activePanel: FireTvPanel = FireTvPanel.NONE,
  val expandedSubParentId: String? = null,
  val showAboutDialog: Boolean = false,
  val clockTime: String = "",
  val clockDate: String = "",
)

class FireTvViewModel(application: Application) : AndroidViewModel(application) {

  private val repository = FireTvChannelRepository(application)
  val playerManager = FireTvPlayerManager(application, repository.okHttpClient, repository)

  private val imageHttpClient = repository.okHttpClient.newBuilder()
    .addInterceptor { chain ->
      val req = chain.request().newBuilder()
        .header(
          "User-Agent",
          "Mozilla/5.0 (Linux; Android 9; AFTMM) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36",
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
    .crossfade(160)
    .build()

  private val mainChannels = repository.getMainBarChannels()
  private val otrosChannels = repository.getOtrosChannels()
  private val allZapChannels = repository.getAllZapChannels()
  private val initialChannel = repository.getInitialChannel()

  private val timeFormat = SimpleDateFormat("hh:mm a", Locale("es", "ES"))
  private val dateFormat = SimpleDateFormat("EEE, d MMM", Locale("es", "ES"))

  private val _uiState = MutableStateFlow(
    FireTvUiState(
      mainChannels = mainChannels,
      otrosChannels = otrosChannels,
      activeChannel = initialChannel,
      isOsdVisible = true,
      clockTime = formatTimeNow(),
      clockDate = formatDateNow(),
    )
  )
  val uiState: StateFlow<FireTvUiState> = _uiState.asStateFlow()
  val playerState: StateFlow<FireTvPlayerUiState> = playerManager.state

  private var autoHideJob: Job? = null

  init {
    startClockTicker()
    playerManager.playChannel(initialChannel)
    scheduleAutoHideOsd()
  }

  private fun formatTimeNow(): String = timeFormat.format(Date())

  private fun formatDateNow(): String {
    val raw = dateFormat.format(Date())
    return raw.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale("es", "ES")) else it.toString() }
  }

  private fun startClockTicker() {
    viewModelScope.launch {
      while (isActive) {
        _uiState.update {
          it.copy(
            clockTime = formatTimeNow(),
            clockDate = formatDateNow(),
          )
        }
        delay(15_000L)
      }
    }
  }

  fun showOsdAndResetTimer() {
    _uiState.update { it.copy(isOsdVisible = true) }
    scheduleAutoHideOsd()
  }

  fun hideOsd() {
    autoHideJob?.cancel()
    _uiState.update {
      it.copy(
        isOsdVisible = false,
        activePanel = FireTvPanel.NONE,
        expandedSubParentId = null,
      )
    }
  }

  fun selectChannel(channel: FireTvChannel) {
    repository.saveLastChannelId(channel.id)
    _uiState.update {
      it.copy(
        activeChannel = channel,
        activePanel = FireTvPanel.NONE,
        expandedSubParentId = null,
        isOsdVisible = true,
      )
    }
    playerManager.playChannel(channel)
    scheduleAutoHideOsd()
  }

  fun zapChannel(delta: Int) {
    if (allZapChannels.isEmpty()) return
    val currentId = _uiState.value.activeChannel.id
    val currentIndex = allZapChannels.indexOfFirst { it.id == currentId }.coerceAtLeast(0)
    val nextIndex = ((currentIndex + delta) % allZapChannels.size + allZapChannels.size) % allZapChannels.size
    selectChannel(allZapChannels[nextIndex])
  }

  fun togglePanel(panel: FireTvPanel) {
    _uiState.update {
      val next = if (it.activePanel == panel) FireTvPanel.NONE else panel
      it.copy(
        isOsdVisible = true,
        activePanel = next,
        expandedSubParentId = null,
      )
    }
    scheduleAutoHideOsd()
  }

  fun closePanel() {
    _uiState.update { it.copy(activePanel = FireTvPanel.NONE) }
    scheduleAutoHideOsd()
  }

  fun setExpandedSubParent(parentId: String?) {
    _uiState.update { it.copy(expandedSubParentId = parentId) }
    scheduleAutoHideOsd()
  }

  fun selectQuality(option: VideoQualityOption) {
    playerManager.selectQuality(option)
    _uiState.update { it.copy(activePanel = FireTvPanel.NONE) }
    scheduleAutoHideOsd()
  }

  fun setAboutDialogVisible(visible: Boolean) {
    _uiState.update {
      it.copy(
        showAboutDialog = visible,
        activePanel = if (visible) FireTvPanel.NONE else it.activePanel,
        isOsdVisible = if (visible) true else it.isOsdVisible,
      )
    }
    if (visible) {
      autoHideJob?.cancel()
    } else {
      scheduleAutoHideOsd()
    }
  }

  fun retryPlayback() {
    playerManager.retry()
    scheduleAutoHideOsd()
  }

  fun togglePlayPause() {
    playerManager.togglePlayPause()
    showOsdAndResetTimer()
  }

  private fun scheduleAutoHideOsd() {
    autoHideJob?.cancel()
    val state = _uiState.value
    if (state.activePanel != FireTvPanel.NONE || state.showAboutDialog) {
      return
    }
    autoHideJob = viewModelScope.launch {
      delay(6_500L)
      val latest = _uiState.value
      if (latest.activePanel == FireTvPanel.NONE && !latest.showAboutDialog && playerState.value.errorMessage == null) {
        _uiState.update {
          it.copy(
            isOsdVisible = false,
            expandedSubParentId = null,
          )
        }
      }
    }
  }

  fun shutdownPlayback() {
    autoHideJob?.cancel()
    playerManager.stopPlayback()
  }

  override fun onCleared() {
    super.onCleared()
    autoHideJob?.cancel()
    playerManager.release()
    imageLoader.shutdown()
  }
}
