package com.gurru.music.player

import android.app.Application
import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SilenceMediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.test.utils.TestExoPlayerBuilder
import androidx.media3.test.utils.robolectric.TestPlayerRunHelper
import androidx.test.core.app.ApplicationProvider
import com.gurru.music.data.Track
import com.gurru.music.data.TrackOrigin
import kotlinx.coroutines.delay
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
@OptIn(UnstableApi::class)
class PlayerManagerYoutubeAutoplayTest {

    private lateinit var context: Context
    private lateinit var testPlayer: ExoPlayer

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
                return SilenceMediaSource.Factory()
                    .setDurationUs(500_000L)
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
        PlayerManager.resetForTesting()
        testPlayer.release()
    }

    private fun ytTrack(idNum: Int) = Track(
        id = "youtube-v$idNum",
        title = "Canción YT $idNum",
        artist = "Artista $idNum",
        album = "Álbum $idNum",
        durationSec = 180.0,
        artUri = "https://i.ytimg.com/vi/v$idNum/hqdefault.jpg",
        audioUri = "test://yt/v$idNum",
        folder = "",
        origin = TrackOrigin.YOUTUBE,
        youtubeId = "v$idNum"
    )

    private fun waitUntil(timeoutMs: Long = 3_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper()
            if (predicate()) return
            Thread.sleep(20)
        }
        ShadowLooper.idleMainLooper()
        assertTrue("Condición no cumplida en ${timeoutMs}ms", predicate())
    }

    @Test
    fun `single youtube track fetches suggestions and auto-advances when ended`() {
        val first = ytTrack(1)
        val suggested = ytTrack(2)
        var fetchCalls = 0
        PlayerManager.relatedTracksFetcher = { seed ->
            fetchCalls++
            if (seed.youtubeId == "v1") listOf(suggested) else emptyList()
        }

        PlayerManager.playQueue(listOf(first), 0)
        waitUntil { PlayerManager.queue.value.size >= 2 }

        assertEquals(1, fetchCalls)
        waitUntil(timeoutMs = 5_000L) {
            PlayerManager.currentTrack.value?.id == "youtube-v2" &&
                testPlayer.playbackState == Player.STATE_READY
        }

        assertEquals("youtube-v2", PlayerManager.currentTrack.value?.id)
        assertTrue("Debe seguir reproduciendo la sugerencia", testPlayer.playWhenReady)
    }

    @Test
    fun `ending before radio completes still auto-advances once suggestions arrive and replays reset seed`() {
        val first = ytTrack(10)
        val suggested = ytTrack(20)
        var fetchCalls = 0
        PlayerManager.relatedTracksFetcher = { seed ->
            fetchCalls++
            delay(180)
            if (seed.youtubeId == "v10") listOf(suggested) else emptyList()
        }

        PlayerManager.playQueue(listOf(first), 0)
        TestPlayerRunHelper.runUntilPlaybackState(testPlayer, Player.STATE_ENDED)
        ShadowLooper.idleMainLooper()

        waitUntil(timeoutMs = 4_000L) {
            PlayerManager.currentTrack.value?.id == "youtube-v20" &&
                testPlayer.playbackState == Player.STATE_READY
        }
        assertTrue("Debe reanudar al llegar la sugerencia tardía", testPlayer.playWhenReady)

        // Volver a reproducir la misma canción en una nueva cola vuelve a pedir sugerencias
        PlayerManager.playQueue(listOf(first), 0)
        waitUntil(timeoutMs = 4_000L) { fetchCalls >= 2 }
        assertTrue(fetchCalls >= 2)
    }

    @Test
    fun `isYoutubeStreamUrlExpired detects expired, near-expiry and fresh urls`() {
        val nowMs = 1_700_000_000_000L
        val expiredSec = (nowMs / 1000L) - 60L
        val nearExpirySec = (nowMs / 1000L) + 90L // <= 120s
        val freshSec = (nowMs / 1000L) + 3600L

        assertTrue(PlayerManager.isYoutubeStreamUrlExpired("", nowMs))
        assertTrue(
            PlayerManager.isYoutubeStreamUrlExpired(
                "https://rr1---sn.googlevideo.com/videoplayback?expire=$expiredSec&itag=140",
                nowMs
            )
        )
        assertTrue(
            PlayerManager.isYoutubeStreamUrlExpired(
                "https://rr1---sn.googlevideo.com/videoplayback?expire=$nearExpirySec&itag=140",
                nowMs
            )
        )
        assertFalse(
            PlayerManager.isYoutubeStreamUrlExpired(
                "https://rr1---sn.googlevideo.com/videoplayback?expire=$freshSec&itag=140",
                nowMs
            )
        )
        assertFalse(PlayerManager.isYoutubeStreamUrlExpired("test://yt/v1", nowMs))
    }

    @Test
    fun `resolving next youtube track with blank audioUri keeps transitioning active and auto-advances without losing queue`() {
        val first = ytTrack(101)
        val secondLazy = ytTrack(102).copy(audioUri = "")
        var sawTransitioning = false

        PlayerManager.streamUrlResolver = { vid, _ ->
            if (PlayerManager.isTransitioningYoutube.value) {
                sawTransitioning = true
            }
            delay(160)
            "test://yt/$vid"
        }

        PlayerManager.playQueue(listOf(first, secondLazy), 0)
        TestPlayerRunHelper.runUntilPlaybackState(testPlayer, Player.STATE_ENDED)
        ShadowLooper.idleMainLooper()

        assertTrue(
            "Al terminar la primera canción debe quedar en transición sin perder cola",
            PlayerManager.isTransitioningYoutube.value || sawTransitioning
        )

        waitUntil(timeoutMs = 4_000L) {
            PlayerManager.currentTrack.value?.id == "youtube-v102" &&
                testPlayer.playbackState == Player.STATE_READY &&
                !PlayerManager.isTransitioningYoutube.value
        }

        assertEquals(2, PlayerManager.queue.value.size)
        assertEquals("youtube-v102", PlayerManager.currentTrack.value?.id)
        assertTrue("Debe reproducir automáticamente la segunda canción", testPlayer.playWhenReady)
        assertTrue("Debe haberse activado el estado de transición", sawTransitioning)
    }
}
