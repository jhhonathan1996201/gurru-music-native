package com.gurru.music.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FavoritesRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `local favorites toggle preserves most recent order without duplicates`() {
        val dir = tempFolder.newFolder("favs_local")
        FavoritesRepository.initForTesting(dir)

        assertTrue(FavoritesRepository.toggleLocalFavorite("local-1"))
        assertTrue(FavoritesRepository.toggleLocalFavorite("local-2"))
        assertEquals(listOf("local-2", "local-1"), FavoritesRepository.localFavoriteIds.value)
        assertTrue(FavoritesRepository.isLocalFavorite("local-1"))

        // Quitar local-1
        assertFalse(FavoritesRepository.toggleLocalFavorite("local-1"))
        assertEquals(listOf("local-2"), FavoritesRepository.localFavoriteIds.value)
        assertFalse(FavoritesRepository.isLocalFavorite("local-1"))
    }

    @Test
    fun `youtube favorites persist across reload and deduplicate by videoId`() {
        val dir = tempFolder.newFolder("favs_yt")
        FavoritesRepository.initForTesting(dir)

        val songA = YoutubeSearchResult(
            videoId = "vidA",
            title = "Yellow",
            artist = "Coldplay",
            durationSec = 269.0,
            thumbnailUrl = "https://img/a.jpg",
            album = "Parachutes"
        )
        val songB = YoutubeSearchResult(
            videoId = "vidB",
            title = "Rosa Pastel",
            artist = "Belanova",
            durationSec = 186.0,
            thumbnailUrl = "https://img/b.jpg",
            album = "Dulce Beat"
        )

        assertTrue(FavoritesRepository.toggleYoutubeFavorite(songA))
        assertTrue(FavoritesRepository.toggleYoutubeFavorite(songB))
        assertEquals(listOf("vidB", "vidA"), FavoritesRepository.youtubeFavorites.value.map { it.videoId })

        // Re-inicializar desde el mismo directorio para verificar persistencia en disco
        FavoritesRepository.initForTesting(dir)
        val reloaded = FavoritesRepository.youtubeFavorites.value
        assertEquals(2, reloaded.size)
        assertEquals("vidB", reloaded[0].videoId)
        assertEquals("Parachutes", reloaded[1].album)
        assertTrue(FavoritesRepository.isYoutubeFavorite("vidA"))
    }

    @Test
    fun `local and youtube favorites remain strictly separated`() {
        val dir = tempFolder.newFolder("favs_sep")
        FavoritesRepository.initForTesting(dir)

        val localTrack = Track(
            id = "local-100",
            title = "Mi Canción Local",
            artist = "Artista Local",
            album = "Álbum Local",
            durationSec = 200.0,
            artUri = null,
            audioUri = "content://media/external/audio/media/100",
            folder = "/Music",
            origin = TrackOrigin.LOCAL
        )
        val ytTrack = Track(
            id = "youtube-abc123",
            title = "Canción Online",
            artist = "Artista YT",
            album = "Álbum YT",
            durationSec = 210.0,
            artUri = "https://img/yt.jpg",
            audioUri = "https://stream/yt",
            folder = "",
            origin = TrackOrigin.YOUTUBE,
            youtubeId = "abc123"
        )

        assertTrue(FavoritesRepository.toggleTrackFavorite(localTrack))
        assertTrue(FavoritesRepository.toggleTrackFavorite(ytTrack))

        assertEquals(listOf("local-100"), FavoritesRepository.localFavoriteIds.value)
        assertEquals(listOf("abc123"), FavoritesRepository.youtubeFavorites.value.map { it.videoId })
        assertTrue(FavoritesRepository.isTrackFavorite(localTrack))
        assertTrue(FavoritesRepository.isTrackFavorite(ytTrack))

        // Quitar local no afecta a YouTube
        assertFalse(FavoritesRepository.toggleTrackFavorite(localTrack))
        assertTrue(FavoritesRepository.localFavoriteIds.value.isEmpty())
        assertEquals(1, FavoritesRepository.youtubeFavorites.value.size)
    }
}
