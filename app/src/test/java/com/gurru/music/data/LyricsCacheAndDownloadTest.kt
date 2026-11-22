package com.gurru.music.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LyricsCacheAndDownloadTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `lyrics cache avoids duplicates across case and accent variations`() {
        val dir = tempFolder.newFolder("lyrics_cache")
        LyricsCache.initForTesting(dir)

        val lyrics = LyricsData(
            title = "Rosa Pastel",
            artist = "Belanova",
            lines = listOf(
                LyricLine(10_000L, "Sí, ya lo sé"),
                LyricLine(15_000L, "No me importa")
            ),
            isSynced = true,
            source = "LRCLIB"
        )

        LyricsCache.save("Belanova", "Rosa Pastel", lyrics)
        LyricsCache.save("belanova", "Rosa pastel!", lyrics)
        LyricsCache.save("BELANOVA", "Rósa Pastél", lyrics)

        assertEquals(1, LyricsCache.count())
        val loaded = LyricsCache.get("BELANOVA", "rosa pastel")
        assertNotNull(loaded)
        assertEquals(2, loaded!!.lines.size)
        assertTrue(LyricsCache.has("Belanova", "Rosa Pastel"))
    }

    @Test
    fun `lyrics offset persists per song and can be reset`() {
        val dir = tempFolder.newFolder("lyrics_offset")
        LyricsCache.initForTesting(dir)

        assertEquals(0L, LyricsCache.getOffsetMs("Coldplay", "Yellow"))

        LyricsCache.saveOffsetMs("Coldplay", "Yellow", 1_500L)
        LyricsCache.saveOffsetMs("Belanova", "Por Ti", -500L)

        assertEquals(1_500L, LyricsCache.getOffsetMs("coldplay", "yellow"))
        assertEquals(-500L, LyricsCache.getOffsetMs("Belanova", "Por Ti"))

        LyricsCache.saveOffsetMs("Coldplay", "Yellow", 0L)
        assertEquals(0L, LyricsCache.getOffsetMs("Coldplay", "Yellow"))
    }

    @Test
    fun `lrc sidecar is created alongside audio file without duplicates`() {
        val musicDir = tempFolder.newFolder("GurruMusic")
        val audioFile = File(musicDir, "Coldplay - Yellow.m4a").apply { writeText("audio") }

        val lyrics = LyricsData(
            title = "Yellow",
            artist = "Coldplay",
            lines = listOf(
                LyricLine(5_000L, "Look at the stars"),
                LyricLine(12_500L, "Look how they shine for you")
            ),
            isSynced = true,
            source = "LRCLIB"
        )

        val firstLrc = DownloadRepository.writeLrcSidecarToFile(audioFile, lyrics)
        val secondLrc = DownloadRepository.writeLrcSidecarToFile(audioFile, lyrics)

        assertNotNull(firstLrc)
        assertEquals(firstLrc!!.absolutePath, secondLrc!!.absolutePath)
        assertTrue(firstLrc.exists())

        val lrcFiles = musicDir.listFiles { f -> f.extension == "lrc" } ?: emptyArray()
        assertEquals(1, lrcFiles.size)

        val content = firstLrc.readText(Charsets.UTF_8)
        assertTrue(content.contains("[00:05.00]Look at the stars"))
        assertTrue(content.contains("[00:12.50]Look how they shine for you"))
    }
}
