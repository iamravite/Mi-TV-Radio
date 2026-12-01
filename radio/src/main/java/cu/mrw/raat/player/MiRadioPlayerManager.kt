package cu.mrw.raat.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import cu.mrw.raat.data.model.RadioStation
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

data class RadioPlayerUiState(
  val isLoading: Boolean = false,
  val statusMessage: String = "",
  val errorMessage: String? = null,
  val isPlaying: Boolean = false,
  val isMuted: Boolean = false,
  val volume: Float = 1f,
)

@OptIn(UnstableApi::class)
class MiRadioPlayerManager(
  context: Context,
  okHttpClient: OkHttpClient,
) {
  private val appContext = context.applicationContext
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

  private val dataSourceFactory = OkHttpDataSource.Factory(okHttpClient)
    .setUserAgent("MiRadio-Android/1.0")

  private val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)

  private val loadControl = DefaultLoadControl.Builder()
    .setBufferDurationsMs(
      /* minBufferMs = */ 1500,
      /* maxBufferMs = */ 20000,
      /* bufferForPlaybackMs = */ 400,
      /* bufferForPlaybackAfterRebufferMs = */ 1000,
    )
    .setPrioritizeTimeOverSizeThresholds(true)
    .build()

  val player: ExoPlayer = ExoPlayer.Builder(appContext)
    .setMediaSourceFactory(mediaSourceFactory)
    .setLoadControl(loadControl)
    .setAudioAttributes(
      AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
        .build(),
      /* handleAudioFocus = */ true,
    )
    .build()

  private val _state = MutableStateFlow(RadioPlayerUiState())
  val state: StateFlow<RadioPlayerUiState> = _state.asStateFlow()

  private var currentStation: RadioStation? = null
  private var timeoutJob: Job? = null
  private var retryCount = 0

  private val listener = object : Player.Listener {
    override fun onPlaybackStateChanged(playbackState: Int) {
      when (playbackState) {
        Player.STATE_BUFFERING -> {
          _state.update {
            it.copy(
              isLoading = true,
              statusMessage = if (retryCount > 0) "Reconectando…" else "Conectando…",
            )
          }
          startWatchdog()
        }
        Player.STATE_READY -> {
          cancelWatchdog()
          retryCount = 0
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
          currentStation?.let { playStation(it) }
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

    override fun onPlayerError(error: PlaybackException) {
      cancelWatchdog()
      val msg = (error.message ?: "") + " " + (error.cause?.message ?: "")
      val lower = msg.lowercase()
      val isSsl = lower.contains("ssl") || lower.contains("cert") || lower.contains("trust")

      if (!isSsl && retryCount < 1 && currentStation != null) {
        retryCount++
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
        isSsl -> "Emisora no disponible (problema de certificado del servidor de origen)."
        error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
          error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
          "No se pudo conectar. Verifica tu conexión o prueba otra emisora."
        else -> "Emisora no disponible en este momento."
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
  }

  fun playStation(station: RadioStation) {
    currentStation = station
    retryCount = 0

    _state.update { prev ->
      prev.copy(
        isLoading = true,
        statusMessage = "Conectando…",
        errorMessage = null,
      )
    }

    val mediaItem = MediaItem.fromUri(Uri.parse(station.url))
    player.setMediaItem(mediaItem)
    player.volume = if (_state.value.isMuted) 0f else _state.value.volume
    player.playWhenReady = true
    player.prepare()
    startWatchdog()
  }

  fun retry() {
    currentStation?.let { playStation(it) }
  }

  fun togglePlayPause() {
    if (player.isPlaying) {
      player.pause()
    } else {
      if (player.playbackState == Player.STATE_IDLE && currentStation != null) {
        retry()
      } else {
        player.play()
      }
    }
  }

  fun toggleMute() {
    val nextMuted = !_state.value.isMuted
    player.volume = if (nextMuted) 0f else _state.value.volume
    _state.update { it.copy(isMuted = nextMuted) }
  }

  fun setVolume(volume: Float) {
    val clamped = volume.coerceIn(0f, 1f)
    val shouldUnmute = clamped > 0f && _state.value.isMuted
    player.volume = clamped
    _state.update {
      it.copy(
        volume = clamped,
        isMuted = if (shouldUnmute) false else it.isMuted,
      )
    }
  }

  fun stop() {
    cancelWatchdog()
    currentStation = null
    player.stop()
    player.clearMediaItems()
    _state.update {
      it.copy(
        isLoading = false,
        isPlaying = false,
        errorMessage = null,
        statusMessage = "",
      )
    }
  }

  fun release() {
    stop()
    player.removeListener(listener)
    player.release()
    scope.cancel()
  }

  private fun startWatchdog() {
    cancelWatchdog()
    timeoutJob = scope.launch {
      delay(10_000L)
      if (player.playbackState == Player.STATE_BUFFERING && !player.isPlaying) {
        player.stop()
        _state.update {
          it.copy(
            isLoading = false,
            errorMessage = "Emisora no disponible en este momento.",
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
}
