package cu.mtw.raat.player

import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import cu.mtw.raat.data.model.TvChannel
import cu.mtw.raat.data.model.VideoQualityOption
import cu.mtw.raat.data.repository.ChannelRepository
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

data class PlayerUiState(
  val isLoading: Boolean = false,
  val statusMessage: String = "",
  val errorMessage: String? = null,
  val isPlaying: Boolean = false,
  val isMuted: Boolean = false,
  val volume: Float = 1f,
  val qualities: List<VideoQualityOption> = emptyList(),
  val selectedQualityId: String = ChannelRepository.QUALITY_AUTO,
  val activeResolutionLabel: String = "Auto",
  val isOnMobileData: Boolean = false,
  val isWebEmbed: Boolean = false,
  val embedReloadNonce: Int = 0,
)

@OptIn(UnstableApi::class)
class MiTvPlayerManager(
  context: Context,
  okHttpClient: OkHttpClient,
  private val repository: ChannelRepository,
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
    .setUserAgent("MiTV-Android/1.0")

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
    .setAudioAttributes(
      AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
        .build(),
      /* handleAudioFocus = */ true,
    )
    .setWakeMode(C.WAKE_MODE_NETWORK)
    .build()

  private val _state = MutableStateFlow(PlayerUiState())
  val state: StateFlow<PlayerUiState> = _state.asStateFlow()

  private var currentChannel: TvChannel? = null
  private var timeoutJob: Job? = null
  private var networkRetryCount = 0
  private var lastKnownMobileData: Boolean = isMobileDataActive()
  private var controllerFuture: ListenableFuture<MediaController>? = null
  private var onPreviousHandler: () -> Unit = {}
  private var onNextHandler: () -> Unit = {}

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
          "No se pudo conectar. Verifica tu conexión o prueba otro canal."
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
    MiTvPlaybackBridge.attach(
      exoPlayer = player,
      onPrevious = { onPreviousHandler() },
      onNext = { onNextHandler() },
    )
    MiTvPlaybackBridge.attachWebEmbedPlayPauseHandler { shouldPlay ->
      if (currentChannel?.isWebEmbed == true) {
        _state.update { it.copy(isPlaying = shouldPlay) }
      }
    }
    runCatching {
      connectivityManager?.registerDefaultNetworkCallback(networkCallback)
    }
  }

  fun setSkipHandlers(
    onPrevious: () -> Unit,
    onNext: () -> Unit,
  ) {
    onPreviousHandler = onPrevious
    onNextHandler = onNext
    MiTvPlaybackBridge.attach(
      exoPlayer = player,
      onPrevious = onPrevious,
      onNext = onNext,
    )
  }

  /**
   * Returns true when active network is cellular/mobile data (not Wi-Fi or Ethernet).
   */
  fun isMobileDataActive(): Boolean {
    val cm = connectivityManager ?: return false
    val network = cm.activeNetwork ?: return false
    val caps = cm.getNetworkCapabilities(network) ?: return false
    if (
      caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
      caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    ) {
      return false
    }
    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
      return true
    }
    return cm.isActiveNetworkMetered
  }

  fun recommendedQualityForNetwork(isMobile: Boolean = isMobileDataActive()): String =
    if (isMobile) ChannelRepository.QUALITY_DATA_SAVER else ChannelRepository.QUALITY_AUTO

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

  fun playChannel(channel: TvChannel) {
    currentChannel = channel
    networkRetryCount = 0

    val mobileNow = isMobileDataActive()
    lastKnownMobileData = mobileNow

    if (channel.isWebEmbed) {
      cancelWatchdog()
      player.playWhenReady = false
      player.stop()
      player.clearMediaItems()
      MiTvPlaybackBridge.setWebEmbedState(channel, isPlaying = true)
      ensurePlaybackServiceConnected()
      _state.update { prev ->
        PlayerUiState(
          isLoading = false,
          statusMessage = "",
          errorMessage = null,
          isPlaying = true,
          isMuted = prev.isMuted,
          volume = prev.volume,
          qualities = emptyList(),
          selectedQualityId = ChannelRepository.QUALITY_AUTO,
          activeResolutionLabel = "En vivo",
          isOnMobileData = mobileNow,
          isWebEmbed = true,
          embedReloadNonce = prev.embedReloadNonce + 1,
        )
      }
      return
    }

    MiTvPlaybackBridge.setWebEmbedState(null, isPlaying = false)

    val savedQuality = repository.getSavedQuality(channel.id)
    val initialQualityId = when {
      savedQuality != null -> savedQuality
      mobileNow -> ChannelRepository.QUALITY_DATA_SAVER
      else -> ChannelRepository.QUALITY_AUTO
    }

    ensurePlaybackServiceConnected()

    _state.update {
      PlayerUiState(
        isLoading = true,
        statusMessage = "Conectando…",
        errorMessage = null,
        isMuted = it.isMuted,
        volume = it.volume,
        qualities = baseQualityOptions(),
        selectedQualityId = initialQualityId,
        activeResolutionLabel = labelForQualityId(initialQualityId),
        isOnMobileData = mobileNow,
        isWebEmbed = false,
        embedReloadNonce = it.embedReloadNonce,
      )
    }

    applyQualityConstraints(initialQualityId, emptyList())

    val metadata = MediaMetadata.Builder()
      .setTitle(channel.name)
      .setArtist(channel.category.ifBlank { "En vivo" })
      .setAlbumTitle("Mi TV")
      .setIsPlayable(true)
      .apply {
        val artwork = channel.logoUrl.trim()
        if (artwork.startsWith("https://") || artwork.startsWith("http://")) {
          setArtworkUri(Uri.parse(artwork))
        }
      }
      .build()

    val mediaItem = MediaItem.Builder()
      .setMediaId(channel.id)
      .setUri(Uri.parse(channel.url))
      .setMimeType(MimeTypes.APPLICATION_M3U8)
      .setMediaMetadata(metadata)
      .build()

    val mediaSource = hlsMediaSourceFactory.createMediaSource(mediaItem)
    player.setMediaSource(mediaSource)
    player.volume = if (_state.value.isMuted) 0f else _state.value.volume
    player.playWhenReady = true
    player.prepare()
    startWatchdog()
  }

  private fun ensurePlaybackServiceConnected() {
    if (controllerFuture != null) return
    runCatching {
      val token = SessionToken(
        appContext,
        ComponentName(appContext, MiTvPlaybackService::class.java),
      )
      val future = MediaController.Builder(appContext, token).buildAsync()
      controllerFuture = future
      future.addListener(
        { runCatching { future.get() } },
        ContextCompat.getMainExecutor(appContext),
      )
    }
  }

  private fun disconnectPlaybackService() {
    controllerFuture?.let { MediaController.releaseFuture(it) }
    controllerFuture = null
  }

  fun pause() {
    if (currentChannel?.isWebEmbed == true) {
      MiTvPlaybackBridge.setWebEmbedState(currentChannel, isPlaying = false)
      _state.update { it.copy(isPlaying = false) }
    } else {
      player.pause()
    }
  }

  fun retry() {
    currentChannel?.let { playChannel(it) }
  }

  fun togglePlayPause() {
    if (currentChannel?.isWebEmbed == true) {
      val nextPlaying = !_state.value.isPlaying
      MiTvPlaybackBridge.setWebEmbedState(currentChannel, isPlaying = nextPlaying)
      _state.update { it.copy(isPlaying = nextPlaying) }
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

  fun toggleMute() {
    val newMuted = !_state.value.isMuted
    player.volume = if (newMuted) 0f else _state.value.volume
    _state.update { it.copy(isMuted = newMuted) }
  }

  fun setVolume(volume: Float) {
    val clamped = volume.coerceIn(0f, 1f)
    val muted = clamped == 0f
    player.volume = clamped
    _state.update { it.copy(volume = clamped, isMuted = muted) }
  }

  fun selectQuality(option: VideoQualityOption) {
    val ch = currentChannel ?: return
    repository.saveQuality(ch.id, option.id)
    val currentQualities = _state.value.qualities
    applyQualityConstraints(option.id, currentQualities)
    _state.update {
      it.copy(
        selectedQualityId = option.id,
        activeResolutionLabel = option.label,
      )
    }
  }

  fun stop() {
    cancelWatchdog()
    currentChannel = null
    MiTvPlaybackBridge.setWebEmbedState(null, isPlaying = false)
    player.stop()
    player.clearMediaItems()
    disconnectPlaybackService()
    _state.update {
      it.copy(
        isLoading = false,
        isPlaying = false,
        errorMessage = null,
        statusMessage = "",
        qualities = emptyList(),
        isWebEmbed = false,
      )
    }
  }

  fun release() {
    cancelWatchdog()
    disconnectPlaybackService()
    MiTvPlaybackBridge.detach(player)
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
      id = ChannelRepository.QUALITY_AUTO,
      label = "Automático",
      subtitle = "Según tu ancho de banda",
      isAuto = true,
    ),
    VideoQualityOption(
      id = ChannelRepository.QUALITY_DATA_SAVER,
      label = "Ahorro de datos (360p)",
      subtitle = "Menor consumo en datos móviles",
      isDataSaver = true,
      heightPx = 360,
    ),
  )

  private fun labelForQualityId(id: String): String = when (id) {
    ChannelRepository.QUALITY_AUTO -> "Auto"
    ChannelRepository.QUALITY_DATA_SAVER -> "360p"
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
      savedQuality == ChannelRepository.QUALITY_AUTO -> ChannelRepository.QUALITY_AUTO
      savedQuality == ChannelRepository.QUALITY_DATA_SAVER -> ChannelRepository.QUALITY_DATA_SAVER
      // 3. If saved quality was a specific resolution, match by label (e.g. "720p", "1080p", "480p", "360p")
      savedQuality != null && fullList.any { it.label.equals(labelForQualityId(savedQuality), ignoreCase = true) } -> {
        fullList.first { it.label.equals(labelForQualityId(savedQuality), ignoreCase = true) }.id
      }
      // 4. If current selected is still valid in fullList
      fullList.any { it.id == currentSelected } -> currentSelected
      currentSelected == ChannelRepository.QUALITY_AUTO || currentSelected == ChannelRepository.QUALITY_DATA_SAVER -> currentSelected
      // 5. Default network recommendation
      else -> recommendedQualityForNetwork()
    }

    applyQualityConstraints(effectiveId, fullList)

    val badgeLabel = when (effectiveId) {
      ChannelRepository.QUALITY_AUTO -> if (activeHeight > 0) "Auto (${activeHeight}p)" else "Auto"
      ChannelRepository.QUALITY_DATA_SAVER -> "360p"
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
      ChannelRepository.QUALITY_AUTO -> {
        builder.clearVideoSizeConstraints()
        builder.setMaxVideoBitrate(Int.MAX_VALUE)
      }
      ChannelRepository.QUALITY_DATA_SAVER -> {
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
