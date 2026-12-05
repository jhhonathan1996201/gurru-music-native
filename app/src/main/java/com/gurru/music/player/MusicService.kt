package com.gurru.music.player

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.gurru.music.MainActivity
import com.gurru.music.R
import java.util.Collections
import java.util.IdentityHashMap

/* Servicio en primer plano (Media3) que publica la sesión de Gurru
   Music: notificación con controles, pantalla de bloqueo y Bluetooth,
   y la música sigue sonando con la pantalla apagada o fuera de la app.
   Envuelve el ExoPlayer compartido en un ForwardingPlayer que conserva
   los comandos de Siguiente/Anterior en listeners y callbacks, y
   enruta todo el transporte a PlayerManager. */
@OptIn(UnstableApi::class)
class MusicService : MediaSessionService() {

    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        PlayerManager.init(applicationContext)

        val listenerMap = Collections.synchronizedMap(
            IdentityHashMap<Player.Listener, Player.Listener>()
        )

        val forwardingPlayer = object : ForwardingPlayer(PlayerManager.player) {

            private fun augmentCommands(base: Player.Commands): Player.Commands {
                return base.buildUpon()
                    .add(Player.COMMAND_SEEK_TO_NEXT)
                    .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                    .add(Player.COMMAND_SEEK_TO_PREVIOUS)
                    .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                    .build()
            }

            inner class ForwardingListener(
                private val wrapperPlayer: Player,
                private val delegate: Player.Listener
            ) : Player.Listener {

                override fun onEvents(player: Player, events: Player.Events) {
                    delegate.onEvents(wrapperPlayer, events)
                }

                override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                    delegate.onTimelineChanged(timeline, reason)
                }

                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    delegate.onMediaItemTransition(mediaItem, reason)
                }

                override fun onTracksChanged(tracks: Tracks) {
                    delegate.onTracksChanged(tracks)
                }

                override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                    delegate.onMediaMetadataChanged(mediaMetadata)
                }

                override fun onPlaylistMetadataChanged(mediaMetadata: MediaMetadata) {
                    delegate.onPlaylistMetadataChanged(mediaMetadata)
                }

                override fun onIsLoadingChanged(isLoading: Boolean) {
                    delegate.onIsLoadingChanged(isLoading)
                }

                @Deprecated("Deprecated in Java")
                override fun onLoadingChanged(isLoading: Boolean) {
                    @Suppress("DEPRECATION")
                    delegate.onLoadingChanged(isLoading)
                }

                override fun onAvailableCommandsChanged(availableCommands: Player.Commands) {
                    delegate.onAvailableCommandsChanged(augmentCommands(availableCommands))
                }

                override fun onTrackSelectionParametersChanged(parameters: TrackSelectionParameters) {
                    delegate.onTrackSelectionParametersChanged(parameters)
                }

                @Deprecated("Deprecated in Java")
                override fun onPlayerStateChanged(playWhenReady: Boolean, playbackState: Int) {
                    @Suppress("DEPRECATION")
                    delegate.onPlayerStateChanged(playWhenReady, playbackState)
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    val effectiveState = if (PlayerManager.isTransitioningYoutube.value) {
                        Player.STATE_BUFFERING
                    } else {
                        playbackState
                    }
                    delegate.onPlaybackStateChanged(effectiveState)
                }

                override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                    val effectivePlayWhenReady = if (PlayerManager.isTransitioningYoutube.value) {
                        true
                    } else {
                        playWhenReady
                    }
                    delegate.onPlayWhenReadyChanged(effectivePlayWhenReady, reason)
                }

                override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
                    delegate.onPlaybackSuppressionReasonChanged(playbackSuppressionReason)
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    delegate.onIsPlayingChanged(isPlaying)
                }

                override fun onRepeatModeChanged(repeatMode: Int) {
                    delegate.onRepeatModeChanged(repeatMode)
                }

                override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                    delegate.onShuffleModeEnabledChanged(shuffleModeEnabled)
                }

                override fun onPlayerError(error: PlaybackException) {
                    delegate.onPlayerError(error)
                }

                override fun onPlayerErrorChanged(error: PlaybackException?) {
                    delegate.onPlayerErrorChanged(error)
                }

                @Deprecated("Deprecated in Java")
                override fun onPositionDiscontinuity(reason: Int) {
                    @Suppress("DEPRECATION")
                    delegate.onPositionDiscontinuity(reason)
                }

                override fun onPositionDiscontinuity(
                    oldPosition: Player.PositionInfo,
                    newPosition: Player.PositionInfo,
                    reason: Int
                ) {
                    delegate.onPositionDiscontinuity(oldPosition, newPosition, reason)
                }

                override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                    delegate.onPlaybackParametersChanged(playbackParameters)
                }

                override fun onSeekBackIncrementChanged(seekBackIncrementMs: Long) {
                    delegate.onSeekBackIncrementChanged(seekBackIncrementMs)
                }

                override fun onSeekForwardIncrementChanged(seekForwardIncrementMs: Long) {
                    delegate.onSeekForwardIncrementChanged(seekForwardIncrementMs)
                }

                override fun onMaxSeekToPreviousPositionChanged(maxSeekToPreviousPositionMs: Long) {
                    delegate.onMaxSeekToPreviousPositionChanged(maxSeekToPreviousPositionMs)
                }

                override fun onAudioSessionIdChanged(audioSessionId: Int) {
                    delegate.onAudioSessionIdChanged(audioSessionId)
                }

                override fun onAudioAttributesChanged(audioAttributes: AudioAttributes) {
                    delegate.onAudioAttributesChanged(audioAttributes)
                }

                override fun onVolumeChanged(volume: Float) {
                    delegate.onVolumeChanged(volume)
                }

                override fun onSkipSilenceEnabledChanged(skipSilenceEnabled: Boolean) {
                    delegate.onSkipSilenceEnabledChanged(skipSilenceEnabled)
                }

                override fun onDeviceInfoChanged(deviceInfo: DeviceInfo) {
                    delegate.onDeviceInfoChanged(deviceInfo)
                }

                override fun onDeviceVolumeChanged(volume: Int, muted: Boolean) {
                    delegate.onDeviceVolumeChanged(volume, muted)
                }

                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    delegate.onVideoSizeChanged(videoSize)
                }

                override fun onSurfaceSizeChanged(width: Int, height: Int) {
                    delegate.onSurfaceSizeChanged(width, height)
                }

                override fun onRenderedFirstFrame() {
                    delegate.onRenderedFirstFrame()
                }

                @Deprecated("Deprecated in Java")
                override fun onCues(cues: MutableList<Cue>) {
                    @Suppress("DEPRECATION")
                    delegate.onCues(cues)
                }

                override fun onCues(cueGroup: CueGroup) {
                    delegate.onCues(cueGroup)
                }

                override fun onMetadata(metadata: Metadata) {
                    delegate.onMetadata(metadata)
                }
            }

            override fun addListener(listener: Player.Listener) {
                val wrapper = synchronized(listenerMap) {
                    listenerMap.getOrPut(listener) { ForwardingListener(this, listener) }
                }
                super.addListener(wrapper)
            }

            override fun removeListener(listener: Player.Listener) {
                val wrapper = synchronized(listenerMap) { listenerMap.remove(listener) }
                if (wrapper != null) {
                    super.removeListener(wrapper)
                } else {
                    super.removeListener(listener)
                }
            }

            override fun getAvailableCommands(): Player.Commands {
                return augmentCommands(super.getAvailableCommands())
            }

            override fun isCommandAvailable(command: Int): Boolean {
                return when (command) {
                    Player.COMMAND_SEEK_TO_NEXT,
                    Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                    Player.COMMAND_SEEK_TO_PREVIOUS,
                    Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> true
                    else -> super.isCommandAvailable(command)
                }
            }

            override fun hasNextMediaItem(): Boolean = true

            override fun hasPreviousMediaItem(): Boolean = true

            override fun seekToNext() {
                PlayerManager.next()
            }

            override fun seekToNextMediaItem() {
                PlayerManager.next()
            }

            override fun seekToPrevious() {
                PlayerManager.prev()
            }

            override fun seekToPreviousMediaItem() {
                PlayerManager.prev()
            }

            override fun play() {
                PlayerManager.play()
            }

            override fun pause() {
                PlayerManager.pause()
            }

            override fun setPlayWhenReady(playWhenReady: Boolean) {
                if (playWhenReady) PlayerManager.play() else PlayerManager.pause()
            }

            override fun getPlaybackState(): Int {
                if (PlayerManager.isTransitioningYoutube.value) return Player.STATE_BUFFERING
                return super.getPlaybackState()
            }

            override fun getPlayWhenReady(): Boolean {
                if (PlayerManager.isTransitioningYoutube.value) return true
                return super.getPlayWhenReady()
            }

            override fun stop() {
                // Bluetooth AVRCP / SystemUI / Media3 pueden enviar STOP al pausar o desconectar audífonos:
                // pausamos sin borrar la cola ni el estado. Solo ACTION_STOP de la notificación borra todo.
                PlayerManager.pause()
            }

            override fun seekTo(positionMs: Long) {
                PlayerManager.seekTo(positionMs)
            }

            override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
                if (mediaItemIndex == currentMediaItemIndex || mediaItemIndex == C.INDEX_UNSET) {
                    PlayerManager.seekTo(positionMs)
                } else {
                    super.seekTo(mediaItemIndex, positionMs)
                }
            }

            override fun seekToDefaultPosition() {
                PlayerManager.seekTo(0L)
            }

            override fun seekToDefaultPosition(mediaItemIndex: Int) {
                if (mediaItemIndex == currentMediaItemIndex || mediaItemIndex == C.INDEX_UNSET) {
                    PlayerManager.seekTo(0L)
                } else {
                    super.seekToDefaultPosition(mediaItemIndex)
                }
            }

            override fun getDuration(): Long {
                val d = super.getDuration()
                if (d != C.TIME_UNSET && d > 0L) return d
                val fallback = PlayerManager.durationMs.value
                return if (fallback > 0L) fallback else C.TIME_UNSET
            }

            override fun getMediaMetadata(): MediaMetadata {
                val track = PlayerManager.currentTrack.value
                val superMeta = super.getMediaMetadata()
                if (track != null && (super.getCurrentMediaItem()?.mediaId != track.id || superMeta.durationMs == null)) {
                    return track.toMediaMetadata(PlayerManager.durationMs.value)
                }
                return superMeta
            }
        }

        PlayerManager.metadataHintListener = { metadata ->
            val snapshot = synchronized(listenerMap) { listenerMap.values.toList() }
            snapshot.forEach { wrapper ->
                wrapper.onMediaMetadataChanged(metadata)
            }
        }
        PlayerManager.transitionStateListener = {
            val state = forwardingPlayer.playbackState
            val ready = forwardingPlayer.playWhenReady
            val snapshot = synchronized(listenerMap) { listenerMap.values.toList() }
            snapshot.forEach { wrapper ->
                wrapper.onPlaybackStateChanged(state)
                wrapper.onPlayWhenReadyChanged(ready, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            }
        }

        val callback = object : MediaSession.Callback {
            override fun onConnect(
                session: MediaSession,
                controller: MediaSession.ControllerInfo
            ): MediaSession.ConnectionResult {
                val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                    .add(SessionCommand(ACTION_STOP, Bundle.EMPTY))
                    .build()
                val playerCommands = MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon()
                    .add(Player.COMMAND_SEEK_TO_NEXT)
                    .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                    .add(Player.COMMAND_SEEK_TO_PREVIOUS)
                    .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                    .build()
                return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailableSessionCommands(sessionCommands)
                    .setAvailablePlayerCommands(playerCommands)
                    .build()
            }

            override fun onCustomCommand(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
                customCommand: SessionCommand,
                args: Bundle
            ): ListenableFuture<SessionResult> {
                if (customCommand.customAction == ACTION_STOP) {
                    PlayerManager.stop()
                }
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
        }

        val activityIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            activityIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .setChannelId(NOTIFICATION_CHANNEL_ID)
            .setChannelName(R.string.media_notification_channel_name)
            .build()
        setMediaNotificationProvider(notificationProvider)

        val builtSession = MediaSession.Builder(this, forwardingPlayer)
            .setCallback(callback)
            .setSessionActivity(sessionActivity)
            .build()
        session = builtSession

        builtSession.setCustomLayout(
            listOf(
                CommandButton.Builder()
                    .setDisplayName("Detener")
                    .setIconResId(android.R.drawable.ic_menu_close_clear_cancel)
                    .setSessionCommand(SessionCommand(ACTION_STOP, Bundle.EMPTY))
                    .build()
            )
        )
        addSession(builtSession)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        val isActive = p != null && (
            p.playWhenReady ||
                p.isPlaying ||
                p.playbackState == Player.STATE_BUFFERING ||
                PlayerManager.isResolvingTrack.value ||
                PlayerManager.isTransitioningYoutube.value
            )
        if (!isActive) {
            // No borrar la cola del reproductor al quitar la app de recientes: solo detener el servicio si estaba en pausa
            stopSelf()
        }
    }

    override fun onDestroy() {
        PlayerManager.metadataHintListener = null
        PlayerManager.transitionStateListener = null
        PlayerManager.onServiceDestroyed()
        session?.release()
        session = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.gurru.music.STOP"
        const val NOTIFICATION_CHANNEL_ID = "gurru_music_playback"
    }
}
