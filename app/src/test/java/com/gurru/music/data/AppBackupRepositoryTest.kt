package com.gurru.music.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppBackupRepositoryTest {

    @Test
    fun `serializeBackup and parseBackup round-trip all user data accurately`() {
        val sampleYt = YoutubeSearchResult(
            videoId = "vid-1",
            title = "Mi Rolón",
            artist = "Artista X",
            durationSec = 215.0,
            thumbnailUrl = "https://img.example/1.jpg",
            album = "Disco 1"
        )
        val samplePlaybackJson = JSONObject().apply {
            put("currentIndex", 0)
            put("positionMs", 42000L)
            put("shuffle", true)
            put("repeatMode", "ALL")
        }.toString()

        val payload = BackupPayload(
            exportedAtMs = 1_700_000_000_123L,
            appVersion = "1.0-test",
            themeName = "violeta",
            librarySortOrder = LibrarySortOrder.RECENT,
            hideYoutubeRecents = true,
            youtubeLastQuery = "bad bunny",
            youtubeLastResults = listOf(sampleYt),
            youtubeRecents = listOf(sampleYt),
            youtubePlayHistory = listOf(YoutubePlayedTrack(sampleYt, playCount = 7, lastPlayedAtMs = 999L)),
            localFavoriteIds = listOf("local-1", "local-2"),
            youtubeFavorites = listOf(sampleYt),
            localPlaylists = listOf(LocalPlaylist("lp-1", "Gym", listOf("local-1"))),
            youtubePlaylists = listOf(YoutubePlaylist("yp-1", "Chill", listOf(sampleYt))),
            localPlayCounts = mapOf("local-1" to 12, "local-2" to 4),
            feedbackEntries = listOf(
                FeedbackEntry(
                    id = "fb-1",
                    category = FeedbackCategory.IMPROVEMENT,
                    rating = 5,
                    message = "Todo genial",
                    includeDiagnostics = true,
                    appVersion = "1.0",
                    deviceInfo = "Pixel",
                    createdAtMs = 1_700_000_000_000L,
                    sent = true,
                    ticketId = "GM-8X4M2P",
                    contactEmail = "user@example.com",
                    contextSummary = "YOUTUBE · Reproduciendo"
                )
            ),
            lyricsOffsets = mapOf("abc123" to -500L),
            playbackStateJson = samplePlaybackJson
        )

        val json = AppBackupRepository.serializeBackup(payload)
        val parsed = AppBackupRepository.parseBackup(json)

        assertEquals(payload.exportedAtMs, parsed.exportedAtMs)
        assertEquals(payload.appVersion, parsed.appVersion)
        assertEquals("violeta", parsed.themeName)
        assertEquals(LibrarySortOrder.RECENT, parsed.librarySortOrder)
        assertTrue(parsed.hideYoutubeRecents)
        assertEquals("bad bunny", parsed.youtubeLastQuery)
        assertEquals(1, parsed.youtubeLastResults.size)
        assertEquals("vid-1", parsed.youtubeLastResults[0].videoId)
        assertEquals(1, parsed.youtubeRecents.size)
        assertEquals(7, parsed.youtubePlayHistory[0].playCount)
        assertEquals(listOf("local-1", "local-2"), parsed.localFavoriteIds)
        assertEquals(1, parsed.youtubeFavorites.size)
        assertEquals("Gym", parsed.localPlaylists[0].name)
        assertEquals("Chill", parsed.youtubePlaylists[0].name)
        assertEquals(12, parsed.localPlayCounts["local-1"])
        assertTrue(parsed.feedbackEntries[0].sent)
        assertEquals("GM-8X4M2P", parsed.feedbackEntries[0].ticketId)
        assertEquals("user@example.com", parsed.feedbackEntries[0].contactEmail)
        assertEquals("YOUTUBE · Reproduciendo", parsed.feedbackEntries[0].contextSummary)
        assertEquals(-500L, parsed.lyricsOffsets["abc123"])
        assertNotNull(parsed.playbackStateJson)

        val summary = AppBackupRepository.summarize(parsed)
        assertEquals(3, summary.favoritesCount)
        assertEquals(2, summary.playlistsCount)
        assertEquals(1, summary.youtubeRecentsCount)
        assertEquals(1, summary.youtubeHistoryCount)
        assertEquals(2, summary.localPlayCountsCount)
        assertEquals(1, summary.feedbackCount)
        assertEquals(1, summary.lyricsOffsetsCount)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `parseBackup rejects invalid json`() {
        AppBackupRepository.parseBackup("{not valid json")
    }

    @Test(expected = IllegalArgumentException::class)
    fun `parseBackup rejects json from another app`() {
        AppBackupRepository.parseBackup("""{"app":"other-app","schemaVersion":1}""")
    }
}
