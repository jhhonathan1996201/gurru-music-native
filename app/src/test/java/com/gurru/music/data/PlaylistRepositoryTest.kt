package com.gurru.music.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PlaylistRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `local playlists create add remove delete and persist`() {
        val dir = tempFolder.newFolder("pl_local")
        PlaylistRepository.initForTesting(dir)

        val created = PlaylistRepository.createLocalPlaylist("Para entrenar")
        assertNotNull(created)
        assertEquals("Para entrenar", created!!.name)
        assertTrue(PlaylistRepository.addTrackToLocalPlaylist(created.id, "local-10"))
        assertTrue(PlaylistRepository.addTrackToLocalPlaylist(created.id, "local-20"))
        // No duplicar la misma pista
        assertEquals(false, PlaylistRepository.addTrackToLocalPlaylist(created.id, "local-10"))

        // Recargar desde disco
        PlaylistRepository.initForTesting(dir)
        val reloaded = PlaylistRepository.localPlaylists.value.firstOrNull { it.id == created.id }
        assertNotNull(reloaded)
        assertEquals(listOf("local-10", "local-20"), reloaded!!.trackIds)

        PlaylistRepository.removeTrackFromLocalPlaylist(created.id, "local-10")
        assertEquals(
            listOf("local-20"),
            PlaylistRepository.localPlaylists.value.first { it.id == created.id }.trackIds
        )

        PlaylistRepository.deleteLocalPlaylist(created.id)
        assertNull(PlaylistRepository.localPlaylists.value.firstOrNull { it.id == created.id })
    }

    @Test
    fun `youtube playlists persist album and track metadata`() {
        val dir = tempFolder.newFolder("pl_yt")
        PlaylistRepository.initForTesting(dir)

        val pl = PlaylistRepository.createYoutubePlaylist("Corridos y Más")!!
        val song = YoutubeSearchResult(
            videoId = "yt-999",
            title = "Ella Baila Sola",
            artist = "Eslabón Armado",
            durationSec = 165.0,
            thumbnailUrl = "https://img/cover.jpg",
            album = "Desvelado"
        )
        assertTrue(PlaylistRepository.addTrackToYoutubePlaylist(pl.id, song))

        PlaylistRepository.initForTesting(dir)
        val reloaded = PlaylistRepository.youtubePlaylists.value.first { it.id == pl.id }
        assertEquals(1, reloaded.tracks.size)
        assertEquals("Desvelado", reloaded.tracks[0].album)
        assertEquals("https://img/cover.jpg", reloaded.tracks[0].thumbnailUrl)

        PlaylistRepository.removeTrackFromYoutubePlaylist(pl.id, "yt-999")
        assertTrue(PlaylistRepository.youtubePlaylists.value.first { it.id == pl.id }.tracks.isEmpty())
    }
}
