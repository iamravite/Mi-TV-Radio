package cu.mrw.raat.player

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import cu.mrw.raat.MainActivity
import cu.mrw.raat.R

internal object RadioPlaybackBridge {
  @Volatile
  var player: ExoPlayer? = null

  @Volatile
  var onPreviousStation: (() -> Unit)? = null

  @Volatile
  var onNextStation: (() -> Unit)? = null

  fun attach(
    exoPlayer: ExoPlayer,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
  ) {
    player = exoPlayer
    onPreviousStation = onPrevious
    onNextStation = onNext
  }

  fun detach(exoPlayer: ExoPlayer) {
    if (player === exoPlayer) {
      player = null
      onPreviousStation = null
      onNextStation = null
    }
  }
}

@OptIn(UnstableApi::class)
class MiRadioPlaybackService : MediaSessionService() {

  private var mediaSession: MediaSession? = null
  private var ownedFallbackPlayer: ExoPlayer? = null

  override fun onCreate() {
    super.onCreate()

    val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
      .setChannelId(CHANNEL_ID)
      .setChannelName(R.string.playback_notification_channel_name)
      .build()
      .apply {
        setSmallIcon(R.drawable.ic_stat_notify)
      }
    setMediaNotificationProvider(notificationProvider)

    val basePlayer = RadioPlaybackBridge.player ?: ExoPlayer.Builder(this)
      .setAudioAttributes(
        AudioAttributes.Builder()
          .setUsage(C.USAGE_MEDIA)
          .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
          .build(),
        true,
      )
      .setWakeMode(C.WAKE_MODE_NETWORK)
      .build()
      .also { ownedFallbackPlayer = it }

    val sessionPlayer = object : ForwardingPlayer(basePlayer) {
      override fun getAvailableCommands(): Player.Commands {
        val builder = super.getAvailableCommands().buildUpon()
        if (RadioPlaybackBridge.onPreviousStation != null) {
          builder.add(Player.COMMAND_SEEK_TO_PREVIOUS)
          builder.add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
        }
        if (RadioPlaybackBridge.onNextStation != null) {
          builder.add(Player.COMMAND_SEEK_TO_NEXT)
          builder.add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
        }
        return builder.build()
      }

      override fun isCommandAvailable(command: Int): Boolean {
        return when (command) {
          Player.COMMAND_SEEK_TO_PREVIOUS,
          Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> RadioPlaybackBridge.onPreviousStation != null
          Player.COMMAND_SEEK_TO_NEXT,
          Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> RadioPlaybackBridge.onNextStation != null
          else -> super.isCommandAvailable(command)
        }
      }

      override fun hasPreviousMediaItem(): Boolean = RadioPlaybackBridge.onPreviousStation != null

      override fun hasNextMediaItem(): Boolean = RadioPlaybackBridge.onNextStation != null

      override fun seekToPrevious() {
        RadioPlaybackBridge.onPreviousStation?.invoke() ?: super.seekToPrevious()
      }

      override fun seekToPreviousMediaItem() {
        RadioPlaybackBridge.onPreviousStation?.invoke() ?: super.seekToPreviousMediaItem()
      }

      override fun seekToNext() {
        RadioPlaybackBridge.onNextStation?.invoke() ?: super.seekToNext()
      }

      override fun seekToNextMediaItem() {
        RadioPlaybackBridge.onNextStation?.invoke() ?: super.seekToNextMediaItem()
      }
    }

    val launchIntent = Intent(this, MainActivity::class.java).apply {
      flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
      putExtra(EXTRA_OPEN_PLAYER, true)
    }
    val sessionActivity = PendingIntent.getActivity(
      this,
      1001,
      launchIntent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    mediaSession = MediaSession.Builder(this, sessionPlayer)
      .setSessionActivity(sessionActivity)
      .build()
  }

  override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
    mediaSession

  override fun onTaskRemoved(rootIntent: Intent?) {
    val player = mediaSession?.player
    if (player == null || !player.playWhenReady || player.playbackState == Player.STATE_IDLE) {
      stopSelf()
    }
  }

  override fun onDestroy() {
    mediaSession?.run {
      release()
    }
    mediaSession = null
    ownedFallbackPlayer?.release()
    ownedFallbackPlayer = null
    super.onDestroy()
  }

  companion object {
    const val CHANNEL_ID = "miradio_playback"
    const val EXTRA_OPEN_PLAYER = "extra_open_radio_player"
  }
}
