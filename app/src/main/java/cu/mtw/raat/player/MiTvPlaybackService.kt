package cu.mtw.raat.player

import android.app.Activity
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import cu.mtw.raat.MainActivity
import cu.mtw.raat.R
import cu.mtw.raat.data.model.TvChannel
import java.lang.ref.WeakReference

internal object MiTvPlaybackBridge {
  @Volatile
  var player: ExoPlayer? = null

  @Volatile
  var onPreviousChannel: (() -> Unit)? = null

  @Volatile
  var onNextChannel: (() -> Unit)? = null

  @Volatile
  var onCloseApp: (() -> Unit)? = null

  @Volatile
  var webEmbedChannel: TvChannel? = null

  @Volatile
  var isWebEmbedPlaying: Boolean = false

  @Volatile
  var onWebEmbedPlayPause: ((Boolean) -> Unit)? = null

  @Volatile
  private var onModeChanged: (() -> Unit)? = null

  @Volatile
  private var activityRef: WeakReference<Activity>? = null

  fun attach(
    exoPlayer: ExoPlayer,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
  ) {
    player = exoPlayer
    onPreviousChannel = onPrevious
    onNextChannel = onNext
  }

  fun attachCloseHandler(handler: () -> Unit) {
    onCloseApp = handler
  }

  fun attachWebEmbedPlayPauseHandler(handler: (Boolean) -> Unit) {
    onWebEmbedPlayPause = handler
  }

  fun setWebEmbedState(channel: TvChannel?, isPlaying: Boolean) {
    webEmbedChannel = channel
    isWebEmbedPlaying = isPlaying
    val listener = onModeChanged ?: return
    if (Looper.myLooper() == Looper.getMainLooper()) {
      listener.invoke()
    } else {
      Handler(Looper.getMainLooper()).post { listener.invoke() }
    }
  }

  fun setServiceModeListener(listener: (() -> Unit)?) {
    onModeChanged = listener
  }

  fun registerActivity(activity: Activity) {
    activityRef = WeakReference(activity)
  }

  fun unregisterActivity(activity: Activity) {
    if (activityRef?.get() === activity) {
      activityRef = null
    }
  }

  fun closeAppCompletely(service: MediaSessionService) {
    webEmbedChannel = null
    isWebEmbedPlaying = false
    runCatching { onCloseApp?.invoke() }
    runCatching {
      player?.apply {
        playWhenReady = false
        stop()
        clearMediaItems()
      }
    }
    val activity = activityRef?.get()
    if (activity != null && !activity.isFinishing && !activity.isDestroyed) {
      activity.runOnUiThread {
        runCatching {
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            activity.finishAndRemoveTask()
          } else {
            activity.finishAffinity()
          }
        }
      }
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
      service.stopForeground(Service.STOP_FOREGROUND_REMOVE)
    } else {
      @Suppress("DEPRECATION")
      service.stopForeground(true)
    }
    service.stopSelf()
  }

  fun detach(exoPlayer: ExoPlayer) {
    if (player === exoPlayer) {
      player = null
      onPreviousChannel = null
      onNextChannel = null
      webEmbedChannel = null
      isWebEmbedPlaying = false
      onWebEmbedPlayPause = null
    }
  }
}

@OptIn(UnstableApi::class)
class MiTvPlaybackService : MediaSessionService() {

  private var mediaSession: MediaSession? = null
  private var ownedFallbackPlayer: ExoPlayer? = null
  private var exoSessionPlayer: Player? = null
  private var webSessionPlayer: WebEmbedSessionPlayer? = null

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

    val basePlayer = MiTvPlaybackBridge.player ?: ExoPlayer.Builder(this)
      .setAudioAttributes(
        AudioAttributes.Builder()
          .setUsage(C.USAGE_MEDIA)
          .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
          .build(),
        true,
      )
      .setWakeMode(C.WAKE_MODE_NETWORK)
      .build()
      .also { ownedFallbackPlayer = it }

    val wrappedExoPlayer = object : ForwardingPlayer(basePlayer) {
      override fun getAvailableCommands(): Player.Commands {
        val builder = super.getAvailableCommands().buildUpon()
        if (MiTvPlaybackBridge.onPreviousChannel != null) {
          builder.add(Player.COMMAND_SEEK_TO_PREVIOUS)
          builder.add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
        }
        if (MiTvPlaybackBridge.onNextChannel != null) {
          builder.add(Player.COMMAND_SEEK_TO_NEXT)
          builder.add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
        }
        return builder.build()
      }

      override fun isCommandAvailable(command: Int): Boolean {
        return when (command) {
          Player.COMMAND_SEEK_TO_PREVIOUS,
          Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> MiTvPlaybackBridge.onPreviousChannel != null
          Player.COMMAND_SEEK_TO_NEXT,
          Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> MiTvPlaybackBridge.onNextChannel != null
          else -> super.isCommandAvailable(command)
        }
      }

      override fun hasPreviousMediaItem(): Boolean = MiTvPlaybackBridge.onPreviousChannel != null

      override fun hasNextMediaItem(): Boolean = MiTvPlaybackBridge.onNextChannel != null

      override fun seekToPrevious() {
        MiTvPlaybackBridge.onPreviousChannel?.invoke() ?: super.seekToPrevious()
      }

      override fun seekToPreviousMediaItem() {
        MiTvPlaybackBridge.onPreviousChannel?.invoke() ?: super.seekToPreviousMediaItem()
      }

      override fun seekToNext() {
        MiTvPlaybackBridge.onNextChannel?.invoke() ?: super.seekToNext()
      }

      override fun seekToNextMediaItem() {
        MiTvPlaybackBridge.onNextChannel?.invoke() ?: super.seekToNextMediaItem()
      }
    }
    exoSessionPlayer = wrappedExoPlayer
    val webPlayer = WebEmbedSessionPlayer(Looper.getMainLooper())
    webSessionPlayer = webPlayer

    val closeSessionCommand = SessionCommand(ACTION_CLOSE_APP, Bundle.EMPTY)
    val closeButton = CommandButton.Builder(CommandButton.ICON_UNDEFINED)
      .setSessionCommand(closeSessionCommand)
      .setCustomIconResId(R.drawable.ic_stat_close)
      .setDisplayName(getString(R.string.notification_close_app))
      .setSlots(CommandButton.SLOT_OVERFLOW)
      .build()

    val launchIntent = Intent(this, MainActivity::class.java).apply {
      flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
      putExtra(EXTRA_OPEN_PLAYER, true)
    }
    val sessionActivity = PendingIntent.getActivity(
      this,
      2001,
      launchIntent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    val callback = object : MediaSession.Callback {
      override fun onConnect(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
      ): MediaSession.ConnectionResult {
        val availableSessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
          .buildUpon()
          .add(closeSessionCommand)
          .build()
        return MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
          .setAvailableSessionCommands(availableSessionCommands)
          .setMediaButtonPreferences(listOf(closeButton))
          .build()
      }

      override fun onCustomCommand(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
        customCommand: SessionCommand,
        args: Bundle,
      ): ListenableFuture<SessionResult> {
        if (customCommand.customAction == ACTION_CLOSE_APP) {
          MiTvPlaybackBridge.closeAppCompletely(this@MiTvPlaybackService)
          return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
        return super.onCustomCommand(session, controller, customCommand, args)
      }
    }

    val initialPlayer: Player = if (MiTvPlaybackBridge.webEmbedChannel != null) {
      webPlayer
    } else {
      wrappedExoPlayer
    }

    mediaSession = MediaSession.Builder(this, initialPlayer)
      .setSessionActivity(sessionActivity)
      .setCallback(callback)
      .setMediaButtonPreferences(listOf(closeButton))
      .build()

    MiTvPlaybackBridge.setServiceModeListener {
      syncActiveSessionPlayer()
    }
  }

  private fun syncActiveSessionPlayer() {
    val session = mediaSession ?: return
    val targetPlayer: Player = if (MiTvPlaybackBridge.webEmbedChannel != null) {
      webSessionPlayer?.also { it.syncFromBridge() } ?: return
    } else {
      exoSessionPlayer ?: return
    }
    if (session.player !== targetPlayer) {
      session.player = targetPlayer
    }
    if (targetPlayer is WebEmbedSessionPlayer) {
      targetPlayer.syncFromBridge()
    }
  }

  override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
    mediaSession

  override fun onTaskRemoved(rootIntent: Intent?) {
    val player = mediaSession?.player
    val hasActiveWeb = MiTvPlaybackBridge.webEmbedChannel != null && MiTvPlaybackBridge.isWebEmbedPlaying
    if (!hasActiveWeb && (player == null || !player.playWhenReady || player.playbackState == Player.STATE_IDLE)) {
      stopSelf()
    }
  }

  override fun onDestroy() {
    MiTvPlaybackBridge.setServiceModeListener(null)
    mediaSession?.run {
      release()
    }
    mediaSession = null
    webSessionPlayer?.release()
    webSessionPlayer = null
    ownedFallbackPlayer?.release()
    ownedFallbackPlayer = null
    super.onDestroy()
  }

  @OptIn(UnstableApi::class)
  private inner class WebEmbedSessionPlayer(looper: Looper) : SimpleBasePlayer(looper) {

    fun syncFromBridge() {
      invalidateState()
    }

    override fun getState(): State {
      val channel = MiTvPlaybackBridge.webEmbedChannel
      val commandsBuilder = Player.Commands.Builder().addAll(
        Player.COMMAND_PLAY_PAUSE,
        Player.COMMAND_STOP,
        Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
        Player.COMMAND_GET_TIMELINE,
        Player.COMMAND_GET_METADATA,
      )
      if (MiTvPlaybackBridge.onPreviousChannel != null) {
        commandsBuilder.add(Player.COMMAND_SEEK_TO_PREVIOUS)
        commandsBuilder.add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
      }
      if (MiTvPlaybackBridge.onNextChannel != null) {
        commandsBuilder.add(Player.COMMAND_SEEK_TO_NEXT)
        commandsBuilder.add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
      }

      if (channel == null) {
        return State.Builder()
          .setAvailableCommands(commandsBuilder.build())
          .setPlaybackState(Player.STATE_IDLE)
          .setPlayWhenReady(false, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
          .build()
      }

      val metadata = MediaMetadata.Builder()
        .setTitle(channel.name)
        .setArtist(channel.category.ifBlank { "En vivo" })
        .setAlbumTitle("Mi TV")
        .setIsPlayable(true)
        .apply {
          val art = channel.logoUrl.trim()
          if (art.startsWith("https://") || art.startsWith("http://")) {
            setArtworkUri(Uri.parse(art))
          }
        }
        .build()

      val mediaItem = MediaItem.Builder()
        .setMediaId(channel.id)
        .setUri(Uri.parse(channel.url))
        .setMediaMetadata(metadata)
        .build()

      val itemData = MediaItemData.Builder(channel.id)
        .setMediaItem(mediaItem)
        .setMediaMetadata(metadata)
        .setIsSeekable(false)
        .setIsDynamic(true)
        .build()

      return State.Builder()
        .setAvailableCommands(commandsBuilder.build())
        .setPlaybackState(Player.STATE_READY)
        .setPlayWhenReady(
          MiTvPlaybackBridge.isWebEmbedPlaying,
          PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST,
        )
        .setPlaylist(listOf(itemData))
        .setCurrentMediaItemIndex(0)
        .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
      MiTvPlaybackBridge.isWebEmbedPlaying = playWhenReady
      MiTvPlaybackBridge.onWebEmbedPlayPause?.invoke(playWhenReady)
      invalidateState()
      return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
      MiTvPlaybackBridge.closeAppCompletely(this@MiTvPlaybackService)
      return Futures.immediateVoidFuture()
    }

    override fun handleSeek(
      mediaItemIndex: Int,
      positionMs: Long,
      seekCommand: Int,
    ): ListenableFuture<*> {
      when (seekCommand) {
        Player.COMMAND_SEEK_TO_PREVIOUS,
        Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> MiTvPlaybackBridge.onPreviousChannel?.invoke()
        Player.COMMAND_SEEK_TO_NEXT,
        Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> MiTvPlaybackBridge.onNextChannel?.invoke()
      }
      return Futures.immediateVoidFuture()
    }
  }

  companion object {
    const val CHANNEL_ID = "mitv_playback"
    const val EXTRA_OPEN_PLAYER = "extra_open_tv_player"
    const val ACTION_CLOSE_APP = "cu.mtw.raat.ACTION_CLOSE_APP"
  }
}
