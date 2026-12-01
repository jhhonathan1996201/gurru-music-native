package com.gurru.music.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class YoutubePlayHistoryRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `records youtube play counts sorts most played first and persists`() {
        val dir = tempFolder.newFolder("yt_hist")
        YoutubePlayHistoryRepository.initForTesting(dir)

        val trackA = Track(
            id = "youtube-vidA",
            title = "Canción A",
            artist = "Artista A",
            album = "Álbum A",
            durationSec = 200.0,
            artUri = "https://img/a.jpg",
            audioUri = "",
            folder = "",
            origin = TrackOrigin.YOUTUBE,
            youtubeId = "vidA"
        )
        val trackB = trackA.copy(
            id = "youtube-vidB",
            title = "Canción B",
            artist = "Artista B",
            youtubeId = "vidB"
        )
        val localTrack = trackA.copy(
            id = "local-1",
            origin = TrackOrigin.LOCAL,
            youtubeId = null
        )

        YoutubePlayHistoryRepository.recordTrack(localTrack, nowMs = 100L)
        assertTrue(YoutubePlayHistoryRepository.topPlayed.value.isEmpty())

        YoutubePlayHistoryRepository.recordTrack(trackA, nowMs = 1000L)
        YoutubePlayHistoryRepository.recordTrack(trackB, nowMs = 2000L)
        YoutubePlayHistoryRepository.recordTrack(trackB, nowMs = 3000L)

        val top = YoutubePlayHistoryRepository.topPlayed.value
        assertEquals(2, top.size)
        assertEquals("vidB", top[0].track.videoId)
        assertEquals(2, top[0].playCount)
        assertEquals("vidA", top[1].track.videoId)
        assertEquals(1, top[1].playCount)

        // Recargar desde disco
        YoutubePlayHistoryRepository.initForTesting(dir)
        val reloaded = YoutubePlayHistoryRepository.topPlayed.value
        assertEquals(2, reloaded.size)
        assertEquals("vidB", reloaded[0].track.videoId)
        assertEquals(2, reloaded[0].playCount)
        assertEquals("Álbum A", reloaded[0].track.album)
    }
}
