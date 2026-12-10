package com.gurru.music.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AudioMetadataRepairTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `Mp3MetadataTagger writes ID3v2_3 header, frames and preserves audio payload on raw mp3`() {
        val rawMp3 = tempFolder.newFile("raw.mp3")
        val taggedMp3 = tempFolder.newFile("tagged.mp3")
        val fakeAudio = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x64.toByte(), 1, 2, 3, 4, 5, 6, 7, 8)
        rawMp3.writeBytes(fakeAudio)

        val jpegCover = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 9, 10, 11)
        val ok = Mp3MetadataTagger.writeTags(
            inputFile = rawMp3,
            outputFile = taggedMp3,
            title = "Luces de Neón",
            artist = "Valeria Sol",
            album = "Noche Urbana",
            coverBytes = jpegCover
        )
        assertTrue(ok)

        val outBytes = taggedMp3.readBytes()
        assertEquals('I'.code.toByte(), outBytes[0])
        assertEquals('D'.code.toByte(), outBytes[1])
        assertEquals('3'.code.toByte(), outBytes[2])
        assertEquals(3.toByte(), outBytes[3]) // ID3v2.3

        val tagSize = ((outBytes[6].toInt() and 0x7F) shl 21) or
            ((outBytes[7].toInt() and 0x7F) shl 14) or
            ((outBytes[8].toInt() and 0x7F) shl 7) or
            (outBytes[9].toInt() and 0x7F)

        val headerAndFrames = String(outBytes, 0, 10 + tagSize, Charsets.ISO_8859_1)
        assertTrue(headerAndFrames.contains("TIT2"))
        assertTrue(headerAndFrames.contains("TPE1"))
        assertTrue(headerAndFrames.contains("TALB"))
        assertTrue(headerAndFrames.contains("APIC"))
        assertTrue(headerAndFrames.contains("image/jpeg"))

        val trailingAudio = outBytes.copyOfRange(10 + tagSize, outBytes.size)
        assertArrayEquals(fakeAudio, trailingAudio)
    }

    @Test
    fun `Mp3MetadataTagger strips previous ID3 tag and supports PNG cover`() {
        val oldTagged = tempFolder.newFile("old.mp3")
        val retagged = tempFolder.newFile("retagged.mp3")

        val oldTagPayload = ByteArray(12) { 0x41 }
        val oldTag = byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 3, 0, 0, 0, 0, 0, 12) + oldTagPayload
        val audioPayload = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x44, 0x11, 0x22, 0x33)
        oldTagged.writeBytes(oldTag + audioPayload)

        val pngCover = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2)
        val ok = Mp3MetadataTagger.writeTags(
            inputFile = oldTagged,
            outputFile = retagged,
            title = "Nueva Canción",
            artist = "Artista Real",
            album = "Disco Real",
            coverBytes = pngCover
        )
        assertTrue(ok)

        val outBytes = retagged.readBytes()
        val tagSize = ((outBytes[6].toInt() and 0x7F) shl 21) or
            ((outBytes[7].toInt() and 0x7F) shl 14) or
            ((outBytes[8].toInt() and 0x7F) shl 7) or
            (outBytes[9].toInt() and 0x7F)
        val headerAndFrames = String(outBytes, 0, 10 + tagSize, Charsets.ISO_8859_1)
        assertTrue(headerAndFrames.contains("image/png"))

        val trailingAudio = outBytes.copyOfRange(10 + tagSize, outBytes.size)
        assertArrayEquals(audioPayload, trailingAudio)
    }

    @Test
    fun `parseArtistAndTitleFromFileName extracts clean artist and title when artist is generic`() {
        val (artist1, title1) = AudioMetadataRepairer.parseArtistAndTitleFromFileName(
            rawTitle = "Coldplay - Yellow (Official Video).m4a",
            rawArtist = "Artista desconocido"
        )
        assertEquals("Coldplay", artist1)
        assertEquals("Yellow", title1)

        val (artist2, title2) = AudioMetadataRepairer.parseArtistAndTitleFromFileName(
            rawTitle = "Daft Punk - Instant Crush (Audio).mp3",
            rawArtist = "Daft Punk"
        )
        assertEquals("Daft Punk", artist2)
        assertEquals("Daft Punk - Instant Crush", title2)
    }

    @Test
    fun `needsMetadataRepair flags missing cover, generic album or unknown artist`() {
        assertTrue(AudioMetadataRepairer.needsMetadataRepair("A Rush of Blood to the Head", "Coldplay", hasCover = false))
        assertTrue(AudioMetadataRepairer.needsMetadataRepair("Gurru Music", "Coldplay", hasCover = true))
        assertTrue(AudioMetadataRepairer.needsMetadataRepair("Álbum Real", "<unknown>", hasCover = true))
        assertFalse(AudioMetadataRepairer.needsMetadataRepair("Parachutes", "Coldplay", hasCover = true))
    }
}
