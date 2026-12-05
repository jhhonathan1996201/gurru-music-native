package com.gurru.music.player

import android.Manifest
import android.app.Application
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SilenceMediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaController
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import androidx.media3.session.legacy.MediaMetadataCompat
import androidx.media3.session.legacy.MediaSessionCompat
import androidx.media3.test.utils.FakeClock
import androidx.media3.test.utils.TestExoPlayerBuilder
import androidx.media3.test.utils.robolectric.TestPlayerRunHelper
import androidx.test.core.app.ApplicationProvider
import com.google.common.collect.ImmutableList
import com.gurru.music.MainActivity
import com.gurru.music.data.Track
import com.gurru.music.data.TrackOrigin
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
@OptIn(UnstableApi::class)
class MusicServiceNotificationAndBluetoothTest {

    private lateinit var context: Context
    private lateinit var testPlayer: ExoPlayer
    private var serviceController: ServiceController<MusicService>? = null
    private var durationUsForUri: (String) -> Long = { 180_000_000L }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()

        val silenceFactory = object : MediaSource.Factory {
            override fun setDrmSessionManagerProvider(
                drmSessionManagerProvider: DrmSessionManagerProvider
            ): MediaSource.Factory = this

            override fun setLoadErrorHandlingPolicy(
                loadErrorHandlingPolicy: LoadErrorHandlingPolicy
            ): MediaSource.Factory = this

            override fun getSupportedTypes(): IntArray = intArrayOf(C.CONTENT_TYPE_OTHER)

            override fun createMediaSource(mediaItem: MediaItem): MediaSource {
                val uri = mediaItem.localConfiguration?.uri?.toString().orEmpty()
                return SilenceMediaSource.Factory()
                    .setDurationUs(durationUsForUri(uri))
                    .createMediaSource()
                    .apply { updateMediaItem(mediaItem) }
            }
        }

        testPlayer = TestExoPlayerBuilder(context)
            .setMediaSourceFactory(silenceFactory)
            .build()

        PlayerManager.initForTesting(context, testPlayer, startPolling = true)
    }

    @After
    fun tearDown() {
        serviceController?.destroy()
        serviceController = null
        PlayerManager.resetForTesting()
        testPlayer.release()
    }

    private fun startServiceAndGetSession(): MediaSession {
        val controller = Robolectric.buildService(MusicService::class.java).create()
        serviceController = controller
        val service = controller.get()
        assertTrue("MusicService debe registrar la sesión con addSession()", service.sessions.isNotEmpty())
        val testController = MediaSession.ControllerInfo.createTestOnlyControllerInfo(
            "com.android.bluetooth",
            1000,
            1000,
            MediaSession.ControllerInfo.LEGACY_CONTROLLER_VERSION,
            MediaSession.ControllerInfo.LEGACY_CONTROLLER_INTERFACE_VERSION,
            false,
            Bundle.EMPTY
        )
        return requireNotNull(service.onGetSession(testController))
    }

    private fun getSessionCompat(session: MediaSession): MediaSessionCompat {
        val method = MediaSession::class.java.getDeclaredMethod("getSessionCompat")
        method.isAccessible = true
        return method.invoke(session) as MediaSessionCompat
    }

    private fun readFieldInHierarchy(target: Any, fieldName: String): Any? {
        var cls: Class<*>? = target.javaClass
        while (cls != null) {
            try {
                val field = cls.getDeclaredField(fieldName)
                field.isAccessible = true
                return field.get(target)
            } catch (_: NoSuchFieldException) {
                cls = cls.superclass
            }
        }
        throw NoSuchFieldException("$fieldName on ${target.javaClass.name}")
    }

    private fun getLegacyMetadata(sessionCompat: MediaSessionCompat): MediaMetadataCompat? {
        val impl = readFieldInHierarchy(sessionCompat, "mImpl") ?: return null
        return readFieldInHierarchy(impl, "mMetadata") as? MediaMetadataCompat
    }

    private fun buildMedia3Controller(session: MediaSession): MediaController {
        val future = MediaController.Builder(context, session.token).buildAsync()
        ShadowLooper.idleMainLooper()
        return future.get(5, TimeUnit.SECONDS)
    }

    private fun sampleTrack(
        id: String,
        title: String,
        artist: String,
        album: String = "Álbum Prueba",
        durationSec: Double = 180.0,
        artUri: String = "content://media/external/audio/albumart/$id",
        audioUri: String = "test://track/$id",
        origin: TrackOrigin = TrackOrigin.LOCAL,
        youtubeId: String? = null
    ) = Track(
        id = id,
        title = title,
        artist = artist,
        album = album,
        durationSec = durationSec,
        artUri = artUri,
        audioUri = audioUri,
        folder = "/music",
        origin = origin,
        youtubeId = youtubeId
    )

    @Test
    fun manifestDeclaresPostNotificationsPermission() {
        @Suppress("DEPRECATION")
        val packageInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS
        )
        val permissions = packageInfo.requestedPermissions?.toList().orEmpty()
        assertTrue(
            "AndroidManifest debe declarar POST_NOTIFICATIONS",
            permissions.contains(Manifest.permission.POST_NOTIFICATIONS)
        )
    }

    @Test
    fun forwardingPlayerPreservesNextPrevCommandsInListenersAndOnEvents() {
        val session = startServiceAndGetSession()
        val forwarding = session.player

        var lastCommands: Player.Commands? = null
        var lastEventPlayer: Player? = null
        var eventsCount = 0

        val testListener = object : Player.Listener {
            override fun onAvailableCommandsChanged(availableCommands: Player.Commands) {
                lastCommands = availableCommands
            }

            override fun onEvents(player: Player, events: Player.Events) {
                lastEventPlayer = player
                eventsCount++
            }
        }

        forwarding.addListener(testListener)

        // Cargar 1 pista en ExoPlayer dispara cambios de comandos reales en ExoPlayer
        PlayerManager.playQueue(listOf(sampleTrack("1", "Uno", "Artista 1")), 0)
        TestPlayerRunHelper.runUntilPlaybackState(testPlayer, Player.STATE_READY)
        ShadowLooper.idleMainLooper()

        assertTrue(forwarding.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT))
        assertTrue(forwarding.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM))
        assertTrue(forwarding.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS))
        assertTrue(forwarding.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM))

        val available = forwarding.availableCommands
        assertTrue(available.contains(Player.COMMAND_SEEK_TO_NEXT))
        assertTrue(available.contains(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM))
        assertTrue(available.contains(Player.COMMAND_SEEK_TO_PREVIOUS))
        assertTrue(available.contains(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM))

        assertNotNull(lastCommands)
        assertTrue(lastCommands!!.contains(Player.COMMAND_SEEK_TO_NEXT))
        assertTrue(lastCommands!!.contains(Player.COMMAND_SEEK_TO_PREVIOUS))
        assertTrue(lastEventPlayer === forwarding)

        val countBeforeRemove = eventsCount
        forwarding.removeListener(testListener)
        testPlayer.pause()
        ShadowLooper.idleMainLooper()
        assertEquals(countBeforeRemove, eventsCount)
    }

    @Test
    fun defaultMediaNotificationProviderExposesTransportActionsAndSessionActivity() {
        val session = startServiceAndGetSession()
        PlayerManager.playQueue(
            listOf(
                sampleTrack("1", "Canción 1", "Artista 1"),
                sampleTrack("2", "Canción 2", "Artista 2")
            ),
            0
        )
        TestPlayerRunHelper.runUntilPlaybackState(testPlayer, Player.STATE_READY)
        ShadowLooper.idleMainLooper()

        val sessionActivity = session.sessionActivity
        assertNotNull("MediaSession debe exponer sessionActivity", sessionActivity)
        val shadowPendingIntent = Shadows.shadowOf(sessionActivity)
        assertEquals(
            MainActivity::class.java.name,
            shadowPendingIntent.savedIntent.component?.className
        )

        val provider = DefaultMediaNotificationProvider.Builder(context)
            .setChannelId(MusicService.NOTIFICATION_CHANNEL_ID)
            .setChannelName(com.gurru.music.R.string.media_notification_channel_name)
            .build()

        val recordedCommands = mutableListOf<Int>()
        val recordedCustomActions = mutableListOf<String>()

        val actionFactory = object : MediaNotification.ActionFactory {
            override fun createMediaAction(
                mediaSession: MediaSession,
                icon: IconCompat,
                title: CharSequence,
                command: Int
            ): NotificationCompat.Action {
                recordedCommands.add(command)
                val pi = PendingIntent.getBroadcast(
                    context,
                    command,
                    Intent("action_$command"),
                    PendingIntent.FLAG_IMMUTABLE
                )
                return NotificationCompat.Action.Builder(icon, title, pi).build()
            }

            override fun createCustomAction(
                mediaSession: MediaSession,
                icon: IconCompat,
                title: CharSequence,
                customAction: String,
                extras: Bundle
            ): NotificationCompat.Action {
                recordedCustomActions.add(customAction)
                val pi = PendingIntent.getBroadcast(
                    context,
                    customAction.hashCode(),
                    Intent(customAction),
                    PendingIntent.FLAG_IMMUTABLE
                )
                return NotificationCompat.Action.Builder(icon, title, pi).build()
            }

            override fun createCustomActionFromCustomCommandButton(
                mediaSession: MediaSession,
                customCommandButton: CommandButton
            ): NotificationCompat.Action {
                val action = customCommandButton.sessionCommand?.customAction ?: "unknown"
                recordedCustomActions.add(action)
                val pi = PendingIntent.getBroadcast(
                    context,
                    action.hashCode(),
                    Intent(action),
                    PendingIntent.FLAG_IMMUTABLE
                )
                return NotificationCompat.Action.Builder(
                    IconCompat.createWithResource(context, customCommandButton.iconResId),
                    customCommandButton.displayName,
                    pi
                ).build()
            }

            override fun createMediaActionPendingIntent(
                mediaSession: MediaSession,
                command: Long
            ): PendingIntent {
                return PendingIntent.getBroadcast(
                    context,
                    command.toInt() + 1000,
                    Intent("pending_$command"),
                    PendingIntent.FLAG_IMMUTABLE
                )
            }
        }

        val mediaNotification = provider.createNotification(
            session,
            ImmutableList.copyOf(session.customLayout),
            actionFactory
        ) { }

        assertNotNull(mediaNotification.notification)
        assertTrue(
            "La notificación debe incluir Previous: $recordedCommands",
            recordedCommands.contains(Player.COMMAND_SEEK_TO_PREVIOUS) ||
                recordedCommands.contains(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
        )
        assertTrue(
            "La notificación debe incluir Play/Pause: $recordedCommands",
            recordedCommands.contains(Player.COMMAND_PLAY_PAUSE)
        )
        assertTrue(
            "La notificación debe incluir Next: $recordedCommands",
            recordedCommands.contains(Player.COMMAND_SEEK_TO_NEXT) ||
                recordedCommands.contains(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
        )
        assertTrue(
            "La notificación debe incluir acción personalizada Detener",
            recordedCustomActions.contains(MusicService.ACTION_STOP)
        )
    }

    @Test
    fun mediaMetadataAndPlatformControllerReportFullDurationAndContinuousProgressWithout2sReset() {
        val session = startServiceAndGetSession()
        val sessionCompat = getSessionCompat(session)
        val media3Controller = buildMedia3Controller(session)
        try {
            durationUsForUri = { uri ->
                if (uri.contains("unknown_dur")) 120_000_000L else 180_000_000L
            }

            // Caso 1: track con durationSec conocido (180s)
            PlayerManager.playQueue(
                listOf(sampleTrack("known", "Pista 180s", "Artista", durationSec = 180.0)),
                0
            )
            TestPlayerRunHelper.runUntilPlaybackState(testPlayer, Player.STATE_READY)
            ShadowLooper.idleMainLooper()

            assertEquals(180_000L, session.player.duration)
            assertEquals(180_000L, media3Controller.duration)
            assertEquals(180_000L, PlayerManager.durationMs.value)
            val legacyMeta1 = getLegacyMetadata(sessionCompat)
            assertNotNull("MediaSessionCompat debe publicar metadata", legacyMeta1)
            assertEquals(
                180_000L,
                legacyMeta1!!.getLong(MediaMetadataCompat.METADATA_KEY_DURATION)
            )

            // Avanzar reproducción más allá de 2 segundos (1s -> 2.5s -> 5s) sin reiniciarse a 0
            val clock = testPlayer.clock as FakeClock
            fun advancePlayback(totalMs: Long) {
                val steps = (totalMs / 250L).toInt().coerceAtLeast(1)
                repeat(steps) {
                    clock.advanceTime(250L)
                    ShadowLooper.idleMainLooper(250, TimeUnit.MILLISECONDS)
                }
                ShadowLooper.idleMainLooper()
            }

            advancePlayback(1_250L)
            val pos1s = PlayerManager.positionMs.value

            advancePlayback(1_500L)
            val pos2_5s = PlayerManager.positionMs.value

            advancePlayback(1_500L)
            val pos5s = PlayerManager.positionMs.value

            assertTrue("Posición a ~1s debe ser >= 900ms, fue $pos1s", pos1s >= 900L)
            assertTrue("Posición a ~2.5s debe superar 2000ms sin reiniciarse, fue $pos2_5s", pos2_5s > 2_000L)
            assertTrue("Posición a ~5s debe avanzar monotónicamente ($pos2_5s -> $pos5s)", pos5s > pos2_5s)
            assertTrue("MediaController debe reportar > 2000ms sin reiniciarse", media3Controller.currentPosition > 2_000L)
            assertEquals(180_000L, PlayerManager.durationMs.value)
            assertEquals(
                180_000L,
                getLegacyMetadata(sessionCompat)?.getLong(MediaMetadataCompat.METADATA_KEY_DURATION)
            )

            // Caso 2: track con durationSec == 0.0 -> se actualiza al llegar a STATE_READY sin reiniciar stream
            PlayerManager.playQueue(
                listOf(sampleTrack("unknown_dur", "Sin Duración Previa", "Artista", durationSec = 0.0)),
                0
            )
            TestPlayerRunHelper.runUntilPlaybackState(testPlayer, Player.STATE_READY)
            ShadowLooper.idleMainLooper()

            assertEquals(120_000L, PlayerManager.durationMs.value)
            assertEquals(120_000L, session.player.duration)
            assertEquals(120_000L, media3Controller.duration)
            assertEquals(
                120_000L,
                getLegacyMetadata(sessionCompat)?.getLong(MediaMetadataCompat.METADATA_KEY_DURATION)
            )
        } finally {
            media3Controller.release()
            ShadowLooper.idleMainLooper()
        }
    }

    @Test
    fun bluetoothNextAndPrevUpdateCurrentTrackMetadataAndArtUri() {
        val session = startServiceAndGetSession()
        val sessionCompat = getSessionCompat(session)
        val media3Controller = buildMedia3Controller(session)
        try {
            val track1 = sampleTrack(
                id = "bt-1",
                title = "Primera Canción",
                artist = "Banda Uno",
                album = "Disco A",
                durationSec = 200.0,
                artUri = "content://media/external/audio/albumart/101"
            )
            val track2 = sampleTrack(
                id = "bt-2",
                title = "Segunda Canción",
                artist = "Banda Dos",
                album = "Disco B",
                durationSec = 240.0,
                artUri = "https://lh3.googleusercontent.com/art-202"
            )
            val lazyYtTrack = sampleTrack(
                id = "youtube-xyz",
                title = "Stream Perezoso",
                artist = "Artista YT",
                album = "",
                durationSec = 195.0,
                artUri = "https://i.ytimg.com/vi/xyz/hqdefault.jpg",
                audioUri = "",
                origin = TrackOrigin.YOUTUBE,
                youtubeId = "xyz"
            )

            durationUsForUri = { uri ->
                when {
                    uri.contains("bt-1") -> 200_000_000L
                    uri.contains("bt-2") -> 240_000_000L
                    else -> 195_000_000L
                }
            }

            PlayerManager.playQueue(listOf(track1, track2, lazyYtTrack), 0)
            TestPlayerRunHelper.runUntilPlaybackState(testPlayer, Player.STATE_READY)
            ShadowLooper.idleMainLooper()

            assertEquals("bt-1", PlayerManager.currentTrack.value?.id)
            assertEquals("Primera Canción", getLegacyMetadata(sessionCompat)?.getString(MediaMetadataCompat.METADATA_KEY_TITLE))
            assertEquals(
                "content://media/external/audio/albumart/101",
                getLegacyMetadata(sessionCompat)?.getString(MediaMetadataCompat.METADATA_KEY_ALBUM_ART_URI)
            )

            // Comando externo/Bluetooth vía MediaSession: Siguiente -> track2
            assertTrue(media3Controller.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT))
            assertTrue(media3Controller.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS))
            media3Controller.seekToNext()
            ShadowLooper.idleMainLooper()
            TestPlayerRunHelper.runUntilPlaybackState(testPlayer, Player.STATE_READY)
            ShadowLooper.idleMainLooper()

            assertEquals("bt-2", PlayerManager.currentTrack.value?.id)
            assertEquals("Segunda Canción", session.player.mediaMetadata.title?.toString())
            assertEquals("Banda Dos", session.player.mediaMetadata.artist?.toString())
            assertEquals(
                "https://lh3.googleusercontent.com/art-202",
                session.player.mediaMetadata.artworkUri?.toString()
            )
            assertEquals("Segunda Canción", media3Controller.mediaMetadata.title?.toString())
            assertEquals(
                "https://lh3.googleusercontent.com/art-202",
                media3Controller.mediaMetadata.artworkUri?.toString()
            )
            assertEquals(
                "Segunda Canción",
                getLegacyMetadata(sessionCompat)?.getString(MediaMetadataCompat.METADATA_KEY_TITLE)
            )
            assertEquals(
                "https://lh3.googleusercontent.com/art-202",
                getLegacyMetadata(sessionCompat)?.getString(MediaMetadataCompat.METADATA_KEY_ALBUM_ART_URI)
            )
            assertEquals(
                240_000L,
                getLegacyMetadata(sessionCompat)?.getLong(MediaMetadataCompat.METADATA_KEY_DURATION)
            )

            // Comando externo/Bluetooth vía MediaSession: Anterior (en < 3s vuelve a track1)
            PlayerManager.seekTo(0L)
            ShadowLooper.idleMainLooper()
            media3Controller.seekToPrevious()
            ShadowLooper.idleMainLooper()
            TestPlayerRunHelper.runUntilPlaybackState(testPlayer, Player.STATE_READY)
            ShadowLooper.idleMainLooper()

            assertEquals("bt-1", PlayerManager.currentTrack.value?.id)
            assertEquals(
                "Primera Canción",
                getLegacyMetadata(sessionCompat)?.getString(MediaMetadataCompat.METADATA_KEY_TITLE)
            )
            assertEquals(
                "content://media/external/audio/albumart/101",
                getLegacyMetadata(sessionCompat)?.getString(MediaMetadataCompat.METADATA_KEY_ALBUM_ART_URI)
            )

            // Saltar al índice 2 (YouTube con audioUri = ""): pausa audio previo y actualiza metadatos al instante
            PlayerManager.playAt(2)
            ShadowLooper.idleMainLooper()
            assertEquals("youtube-xyz", PlayerManager.currentTrack.value?.id)
            assertFalse("Debe pausar el audio anterior mientras resuelve YouTube", testPlayer.playWhenReady)
            assertEquals(Player.STATE_BUFFERING, session.player.playbackState)
            assertTrue("MusicService debe mantener playWhenReady=true durante transición YouTube", session.player.playWhenReady)
            assertEquals("Stream Perezoso", session.player.mediaMetadata.title?.toString())
            assertEquals(
                "https://i.ytimg.com/vi/xyz/hqdefault.jpg",
                session.player.mediaMetadata.artworkUri?.toString()
            )
            assertEquals(
                195_000L,
                session.player.mediaMetadata.durationMs
            )
            assertEquals(
                "Stream Perezoso",
                getLegacyMetadata(sessionCompat)?.getString(MediaMetadataCompat.METADATA_KEY_TITLE)
            )
        } finally {
            media3Controller.release()
            ShadowLooper.idleMainLooper()
        }
    }

    @Test
    fun externalStopCommandPausesWithoutClearingQueue() {
        val session = startServiceAndGetSession()
        val track1 = sampleTrack(id = "bt-stop-1", title = "Canción Uno", artist = "Artista Uno", durationSec = 180.0)
        val track2 = sampleTrack(id = "bt-stop-2", title = "Canción Dos", artist = "Artista Dos", durationSec = 200.0)

        PlayerManager.playQueue(listOf(track1, track2), 0)
        TestPlayerRunHelper.runUntilPlaybackState(testPlayer, Player.STATE_READY)
        ShadowLooper.idleMainLooper()

        assertTrue(testPlayer.playWhenReady)

        // Simula STOP externo de Bluetooth AVRCP / Media3: NO debe vaciar la cola
        session.player.stop()
        ShadowLooper.idleMainLooper()

        assertFalse("STOP externo debe pausar el reproductor", testPlayer.playWhenReady)
        assertEquals(2, PlayerManager.queue.value.size)
        assertEquals("bt-stop-1", PlayerManager.currentTrack.value?.id)
    }
}
