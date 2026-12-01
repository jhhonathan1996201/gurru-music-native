package com.gurru.music.data

import com.gurru.music.player.RepeatMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PlaybackStateStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `save load and clear playback state stripping ephemeral youtube urls`() {
        val dir = tempFolder.newFolder("playback_state")
        PlaybackStateStore.initForTesting(dir)

        val local = Track(
            id = "local-1",
            title = "Local",
            artist = "Artista Local",
            album = "Disco 1",
            durationSec = 180.0,
            artUri = "content://art/1",
            audioUri = "content://audio/1",
            folder = "Music",
            origin = TrackOrigin.LOCAL
        )
        val yt = Track(
            id = "youtube-abc",
            title = "Online",
            artist = "Artista YT",
            album = "Disco YT",
            durationSec = 210.0,
            artUri = "https://img/abc.jpg",
            audioUri = "https://googlevideo.com/expired_url",
            folder = "",
            origin = TrackOrigin.YOUTUBE,
            youtubeId = "abc"
        )

        PlaybackStateStore.save(
            SavedPlaybackState(
                queue = listOf(local, yt),
                currentIndex = 1,
                positionMs = 45_000L,
                shuffle = true,
                repeatMode = RepeatMode.ALL
            )
        )

        val loaded = PlaybackStateStore.load()
        assertNotNull(loaded)
        val state = loaded!!
        assertEquals(2, state.queue.size)
        assertEquals(1, state.currentIndex)
        assertEquals(45_000L, state.positionMs)
        assertEquals(true, state.shuffle)
        assertEquals(RepeatMode.ALL, state.repeatMode)
        assertEquals("content://audio/1", state.queue[0].audioUri)
        // YouTube URL efímera no se persiste para forzar resolución fresca
        assertEquals("", state.queue[1].audioUri)
        assertEquals("abc", state.queue[1].youtubeId)

        PlaybackStateStore.clear()
        assertNull(PlaybackStateStore.load())
    }
}
