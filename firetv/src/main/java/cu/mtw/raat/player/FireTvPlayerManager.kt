package cu.mtw.raat.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import cu.mtw.raat.data.model.FireTvChannel
import cu.mtw.raat.data.model.VideoQualityOption
import cu.mtw.raat.data.repository.FireTvChannelRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

data class FireTvPlayerUiState(
  val isLoading: Boolean = false,
  val statusMessage: String = "",
  val errorMessage: String? = null,
  val isPlaying: Boolean = false,
  val qualities: List<VideoQualityOption> = emptyList(),
  val selectedQualityId: String = FireTvChannelRepository.QUALITY_AUTO,
  val activeResolutionLabel: String = "Auto",
  val isOnMobileData: Boolean = false,
  val youtubeReloadNonce: Int = 0,
  val webEmbedReloadNonce: Int = 0,
)

@OptIn(UnstableApi::class)
class FireTvPlayerManager(
  context: Context,
  okHttpClient: OkHttpClient,
  private val repository: FireTvChannelRepository,
) {
  private val appContext = context.applicationContext
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

  private val connectivityManager =
    appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

  private val trackSelector = DefaultTrackSelector(appContext).apply {
    parameters = buildUponParameters()
      .setAllowVideoMixedMimeTypeAdaptiveness(true)
      .setAllowAudioMixedMimeTypeAdaptiveness(true)
      .setPreferredAudioLanguage("es")
      .build()
  }

  private val dataSourceFactory = OkHttpDataSource.Factory(okHttpClient)
    .setUserAgent("MiTV-FireTV/1.0")

  private val hlsMediaSourceFactory = HlsMediaSource.Factory(dataSourceFactory)
    .setAllowChunklessPreparation(true)

  private val loadControl = DefaultLoadControl.Builder()
    .setBufferDurationsMs(
      /* minBufferMs = */ 2000,
      /* maxBufferMs = */ 25000,
      /* bufferForPlaybackMs = */ 500,
      /* bufferForPlaybackAfterRebufferMs = */ 1500,
    )
    .setPrioritizeTimeOverSizeThresholds(true)
    .build()

  val player: ExoPlayer = ExoPlayer.Builder(appContext)
    .setTrackSelector(trackSelector)
    .setLoadControl(loadControl)
    .build()

  private val _state = MutableStateFlow(FireTvPlayerUiState())
  val state: StateFlow<FireTvPlayerUiState> = _state.asStateFlow()

  private var currentChannel: FireTvChannel? = null
  private var timeoutJob: Job? = null
  private var networkRetryCount = 0
  private var lastKnownMobileData: Boolean = isMobileDataActive()

  private val networkCallback = object : ConnectivityManager.NetworkCallback() {
    override fun onAvailable(network: Network) {
      handleNetworkChange()
    }

    override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
      handleNetworkChange()
    }

    override fun onLost(network: Network) {
      handleNetworkChange()
    }
  }

  private val listener = object : Player.Listener {
    override fun onPlaybackStateChanged(playbackState: Int) {
      when (playbackState) {
        Player.STATE_BUFFERING -> {
          _state.update {
            it.copy(
              isLoading = true,
              statusMessage = if (networkRetryCount > 0) "Reconectando…" else "Conectando…",
            )
          }
          startWatchdog()
        }
        Player.STATE_READY -> {
          cancelWatchdog()
          networkRetryCount = 0
          _state.update {
            it.copy(
              isLoading = false,
              errorMessage = null,
              statusMessage = "",
            )
          }
        }
        Player.STATE_ENDED -> {
          cancelWatchdog()
          currentChannel?.let { playChannel(it) }
        }
        Player.STATE_IDLE -> {
          cancelWatchdog()
        }
      }
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
      _state.update { it.copy(isPlaying = isPlaying) }
      if (isPlaying) {
        cancelWatchdog()
        _state.update { it.copy(isLoading = false, errorMessage = null) }
      }
    }

    override fun onTracksChanged(tracks: Tracks) {
      updateQualitiesFromTracks(tracks)
    }

    override fun onPlayerError(error: PlaybackException) {
      cancelWatchdog()
      val msg = (error.message ?: "") + " " + (error.cause?.message ?: "")
      val lower = msg.lowercase()
      val isSsl = lower.contains("ssl") || lower.contains("cert") || lower.contains("trust")

      if (!isSsl && networkRetryCount < 1 && currentChannel != null) {
        networkRetryCount++
        _state.update {
          it.copy(
            isLoading = true,
            errorMessage = null,
            statusMessage = "Reconectando…",
          )
        }
        player.prepare()
        player.play()
        startWatchdog()
        return
      }

      val friendlyError = when {
        isSsl -> "Canal no disponible (error de certificado SSL del origen)."
        error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
          error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
          "No se pudo conectar. Verifica tu conexión o cambia de canal con la cruceta."
        else -> "Canal no disponible en este momento."
      }

      _state.update {
        it.copy(
          isLoading = false,
          isPlaying = false,
          errorMessage = friendlyError,
          statusMessage = "",
        )
      }
    }
  }

  init {
    player.addListener(listener)
    runCatching {
      connectivityManager?.registerDefaultNetworkCallback(networkCallback)
    }
  }

  /**
   * Returns true on cellular/metered hotspots and false on unmetered Wi-Fi or Ethernet.
   */
  fun isMobileDataActive(): Boolean {
    val cm = connectivityManager ?: return false
    val network = cm.activeNetwork ?: return false
    val caps = cm.getNetworkCapabilities(network) ?: return false
    if (
      caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
      caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    ) {
      return cm.isActiveNetworkMetered
    }
    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
      return true
    }
    return cm.isActiveNetworkMetered
  }

  fun recommendedQualityForNetwork(isMobile: Boolean = isMobileDataActive()): String =
    if (isMobile) FireTvChannelRepository.QUALITY_DATA_SAVER else FireTvChannelRepository.QUALITY_AUTO

  private fun handleNetworkChange() {
    scope.launch {
      val mobileNow = isMobileDataActive()
      if (mobileNow != lastKnownMobileData) {
        lastKnownMobileData = mobileNow
        val ch = currentChannel
        val userSavedQuality = ch?.let { repository.getSavedQuality(it.id) }
        // If the user has manually chosen a resolution for this channel, preserve it.
        // Only adapt automatically if no manual quality was chosen for this channel.
        if (userSavedQuality == null) {
          val targetQualityId = recommendedQualityForNetwork(mobileNow)
          if (ch != null) {
            val currentQualities = _state.value.qualities
            applyQualityConstraints(targetQualityId, currentQualities)
            _state.update {
              it.copy(
                isOnMobileData = mobileNow,
                selectedQualityId = targetQualityId,
                activeResolutionLabel = labelForQualityId(targetQualityId),
              )
            }
          } else {
            _state.update { it.copy(isOnMobileData = mobileNow) }
          }
        } else {
          _state.update { it.copy(isOnMobileData = mobileNow) }
        }
      }
    }
  }

  fun playChannel(channel: FireTvChannel) {
    currentChannel = channel
    networkRetryCount = 0

    val mobileNow = isMobileDataActive()
    lastKnownMobileData = mobileNow

    if (channel.isYouTube) {
      cancelWatchdog()
      player.playWhenReady = false
      player.stop()
      player.clearMediaItems()
      _state.update { prev ->
        FireTvPlayerUiState(
          isLoading = false,
          statusMessage = "",
          errorMessage = null,
          isPlaying = true,
          qualities = listOf(baseQualityOptions().first()),
          selectedQualityId = FireTvChannelRepository.QUALITY_AUTO,
          activeResolutionLabel = "Auto",
          isOnMobileData = mobileNow,
          youtubeReloadNonce = prev.youtubeReloadNonce + 1,
          webEmbedReloadNonce = prev.webEmbedReloadNonce,
        )
      }
      return
    }

    if (channel.isWebEmbed) {
      cancelWatchdog()
      player.playWhenReady = false
      player.stop()
      player.clearMediaItems()
      _state.update { prev ->
        FireTvPlayerUiState(
          isLoading = false,
          statusMessage = "",
          errorMessage = null,
          isPlaying = true,
          qualities = listOf(baseQualityOptions().first()),
          selectedQualityId = FireTvChannelRepository.QUALITY_AUTO,
          activeResolutionLabel = "Web",
          isOnMobileData = mobileNow,
          youtubeReloadNonce = prev.youtubeReloadNonce,
          webEmbedReloadNonce = prev.webEmbedReloadNonce + 1,
        )
      }
      return
    }

    val savedQuality = repository.getSavedQuality(channel.id)
    val initialQualityId = when {
      savedQuality != null -> savedQuality
      mobileNow -> FireTvChannelRepository.QUALITY_DATA_SAVER
      else -> FireTvChannelRepository.QUALITY_AUTO
    }

    _state.update {
      FireTvPlayerUiState(
        isLoading = true,
        statusMessage = "Conectando…",
        errorMessage = null,
        qualities = baseQualityOptions(),
        selectedQualityId = initialQualityId,
        activeResolutionLabel = labelForQualityId(initialQualityId),
        isOnMobileData = mobileNow,
      )
    }

    applyQualityConstraints(initialQualityId, emptyList())

    val mediaItem = MediaItem.Builder()
      .setUri(Uri.parse(channel.url))
      .setMimeType(MimeTypes.APPLICATION_M3U8)
      .build()

    val mediaSource = hlsMediaSourceFactory.createMediaSource(mediaItem)
    player.setMediaSource(mediaSource)
    player.playWhenReady = true
    player.prepare()
    startWatchdog()
  }

  fun retry() {
    currentChannel?.let { playChannel(it) }
  }

  fun togglePlayPause() {
    if (currentChannel?.isYouTube == true || currentChannel?.isWebEmbed == true) {
      return
    }
    if (player.isPlaying) {
      player.pause()
    } else {
      if (player.playbackState == Player.STATE_IDLE && currentChannel != null) {
        retry()
      } else {
        player.play()
      }
    }
  }

  fun selectQuality(option: VideoQualityOption) {
    val ch = currentChannel ?: return
    repository.saveQuality(ch.id, option.id)
    val currentQualities = _state.value.qualities
    applyQualityConstraints(option.id, currentQualities)
    val compactLabel = when {
      option.isAuto -> "Auto"
      option.isDataSaver -> "360p"
      else -> option.label
    }
    _state.update {
      it.copy(
        selectedQualityId = option.id,
        activeResolutionLabel = compactLabel,
      )
    }
  }

  fun stopPlayback() {
    cancelWatchdog()
    player.playWhenReady = false
    player.stop()
    player.clearMediaItems()
    _state.update {
      it.copy(
        isLoading = false,
        isPlaying = false,
        statusMessage = "",
      )
    }
  }

  fun release() {
    cancelWatchdog()
    runCatching {
      connectivityManager?.unregisterNetworkCallback(networkCallback)
    }
    player.removeListener(listener)
    player.release()
    scope.cancel()
  }

  private fun startWatchdog() {
    cancelWatchdog()
    timeoutJob = scope.launch {
      delay(12_000L)
      if (player.playbackState == Player.STATE_BUFFERING && !player.isPlaying) {
        player.stop()
        _state.update {
          it.copy(
            isLoading = false,
            errorMessage = "Tiempo de espera agotado. Prueba otro canal o reintenta.",
            statusMessage = "",
          )
        }
      }
    }
  }

  private fun cancelWatchdog() {
    timeoutJob?.cancel()
    timeoutJob = null
  }

  private fun baseQualityOptions(): List<VideoQualityOption> = listOf(
    VideoQualityOption(
      id = FireTvChannelRepository.QUALITY_AUTO,
      label = "Automático",
      subtitle = "Según tu ancho de banda",
      isAuto = true,
    ),
    VideoQualityOption(
      id = FireTvChannelRepository.QUALITY_DATA_SAVER,
      label = "Ahorro de datos (360p)",
      subtitle = "Menor consumo en datos móviles",
      isDataSaver = true,
      heightPx = 360,
    ),
  )

  private fun labelForQualityId(id: String): String = when (id) {
    FireTvChannelRepository.QUALITY_AUTO -> "Auto"
    FireTvChannelRepository.QUALITY_DATA_SAVER -> "360p"
    else -> id.substringAfter('_', "Auto")
  }

  private fun updateQualitiesFromTracks(tracks: Tracks) {
    val videoOptions = mutableListOf<VideoQualityOption>()
    var activeHeight = 0

    tracks.groups.forEachIndexed { groupIdx, group ->
      if (group.type == C.TRACK_TYPE_VIDEO && group.isSupported) {
        for (trackIdx in 0 until group.length) {
          if (!group.isTrackSupported(trackIdx)) continue
          val format = group.getTrackFormat(trackIdx)
          if (group.isTrackSelected(trackIdx) && format.height > 0) {
            activeHeight = format.height
          }
          val height = format.height
          val bitrate = format.bitrate
          val label = when {
            height > 0 -> "${height}p"
            bitrate > 0 -> "${bitrate / 1000} kbps"
            else -> "Nivel ${trackIdx + 1}"
          }
          val sub = if (bitrate > 0) "${bitrate / 1000} kbps" else ""
          val optionId = "track_${groupIdx}_${trackIdx}_${label}"
          videoOptions.add(
            VideoQualityOption(
              id = optionId,
              label = label,
              subtitle = sub,
              trackGroupIndex = groupIdx,
              trackIndex = trackIdx,
              heightPx = height,
              bitrateBps = bitrate,
            )
          )
        }
      }
    }

    val sortedDistinct = videoOptions
      .distinctBy { "${it.heightPx}_${it.bitrateBps / 50000}" }
      .sortedWith(compareByDescending<VideoQualityOption> { it.heightPx }.thenByDescending { it.bitrateBps })

    val fullList = baseQualityOptions() + sortedDistinct
    val ch = currentChannel
    val savedQuality = ch?.let { repository.getSavedQuality(it.id) }
    val currentSelected = _state.value.selectedQualityId

    val effectiveId = when {
      // 1. If saved quality is an exact match in fullList
      savedQuality != null && fullList.any { it.id == savedQuality } -> savedQuality
      // 2. If saved quality was Auto or Data Saver
      savedQuality == FireTvChannelRepository.QUALITY_AUTO -> FireTvChannelRepository.QUALITY_AUTO
      savedQuality == FireTvChannelRepository.QUALITY_DATA_SAVER -> FireTvChannelRepository.QUALITY_DATA_SAVER
      // 3. If saved quality was a specific resolution, match by label (e.g. "720p", "1080p", "480p", "360p")
      savedQuality != null && fullList.any { it.label.equals(labelForQualityId(savedQuality), ignoreCase = true) } -> {
        fullList.first { it.label.equals(labelForQualityId(savedQuality), ignoreCase = true) }.id
      }
      // 4. If current selected is still valid in fullList
      fullList.any { it.id == currentSelected } -> currentSelected
      currentSelected == FireTvChannelRepository.QUALITY_AUTO || currentSelected == FireTvChannelRepository.QUALITY_DATA_SAVER -> currentSelected
      // 5. Default network recommendation
      else -> recommendedQualityForNetwork()
    }

    applyQualityConstraints(effectiveId, fullList)

    val badgeLabel = when (effectiveId) {
      FireTvChannelRepository.QUALITY_AUTO -> if (activeHeight > 0) "Auto (${activeHeight}p)" else "Auto"
      FireTvChannelRepository.QUALITY_DATA_SAVER -> "360p"
      else -> fullList.firstOrNull { it.id == effectiveId }?.label ?: labelForQualityId(effectiveId)
    }

    _state.update {
      it.copy(
        qualities = fullList,
        selectedQualityId = effectiveId,
        activeResolutionLabel = badgeLabel,
      )
    }
  }

  private fun applyQualityConstraints(
    qualityId: String,
    options: List<VideoQualityOption>,
  ) {
    val builder = player.trackSelectionParameters.buildUpon()
      .clearOverridesOfType(C.TRACK_TYPE_VIDEO)

    when (qualityId) {
      FireTvChannelRepository.QUALITY_AUTO -> {
        builder.clearVideoSizeConstraints()
        builder.setMaxVideoBitrate(Int.MAX_VALUE)
      }
      FireTvChannelRepository.QUALITY_DATA_SAVER -> {
        builder.setMaxVideoSize(640, 360)
        builder.setMaxVideoBitrate(850_000)
      }
      else -> {
        val opt = options.firstOrNull { it.id == qualityId }
          ?: options.firstOrNull { it.label.equals(labelForQualityId(qualityId), ignoreCase = true) }
        val groupIdx = opt?.trackGroupIndex
        val trackIdx = opt?.trackIndex
        if (groupIdx != null && trackIdx != null) {
          val groups = player.currentTracks.groups
          if (groupIdx in groups.indices) {
            val group = groups[groupIdx]
            if (trackIdx in 0 until group.length) {
              builder.clearVideoSizeConstraints()
              builder.setMaxVideoBitrate(Int.MAX_VALUE)
              builder.setOverrideForType(
                TrackSelectionOverride(group.mediaTrackGroup, listOf(trackIdx))
              )
            }
          }
        } else if (opt?.heightPx != null && opt.heightPx > 0) {
          builder.setMaxVideoSize(Int.MAX_VALUE, opt.heightPx)
        }
      }
    }

    player.trackSelectionParameters = builder.build()
  }
}
