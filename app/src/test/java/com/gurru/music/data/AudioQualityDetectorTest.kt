package com.gurru.music.data

import androidx.media3.common.C
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioQualityDetectorTest {

    private fun buildFlacHeader(
        sampleRateHz: Int,
        bitsPerSample: Int,
        channels: Int = 2
    ): ByteArray {
        val bytes = ByteArray(42)
        bytes[0] = 'f'.code.toByte()
        bytes[1] = 'L'.code.toByte()
        bytes[2] = 'a'.code.toByte()
        bytes[3] = 'C'.code.toByte()
        bytes[4] = 0x80.toByte() // last-metadata-block = 1, type = 0 (STREAMINFO)
        bytes[5] = 0x00
        bytes[6] = 0x00
        bytes[7] = 34.toByte()

        val packed = (sampleRateHz shl 12) or
            (((channels - 1) and 0x07) shl 9) or
            (((bitsPerSample - 1) and 0x1F) shl 4)
        bytes[18] = ((packed ushr 24) and 0xFF).toByte()
        bytes[19] = ((packed ushr 16) and 0xFF).toByte()
        bytes[20] = ((packed ushr 8) and 0xFF).toByte()
        bytes[21] = (packed and 0xFF).toByte()
        return bytes
    }

    private fun buildWavHeader(
        sampleRateHz: Int,
        bitsPerSample: Int,
        channels: Int = 2
    ): ByteArray {
        val bytes = ByteArray(44)
        "RIFF".toByteArray(Charsets.US_ASCII).copyInto(bytes, 0)
        bytes[4] = 36
        "WAVE".toByteArray(Charsets.US_ASCII).copyInto(bytes, 8)
        "fmt ".toByteArray(Charsets.US_ASCII).copyInto(bytes, 12)
        bytes[16] = 16 // fmt chunk size
        bytes[20] = 1  // PCM
        bytes[22] = channels.toByte()
        bytes[24] = (sampleRateHz and 0xFF).toByte()
        bytes[25] = ((sampleRateHz ushr 8) and 0xFF).toByte()
        bytes[26] = ((sampleRateHz ushr 16) and 0xFF).toByte()
        bytes[27] = ((sampleRateHz ushr 24) and 0xFF).toByte()
        bytes[34] = (bitsPerSample and 0xFF).toByte()
        bytes[35] = ((bitsPerSample ushr 8) and 0xFF).toByte()
        "data".toByteArray(Charsets.US_ASCII).copyInto(bytes, 36)
        return bytes
    }

    @Test
    fun `parseFlacStreamInfo extracts sample rate and bit depth accurately`() {
        val h2496 = buildFlacHeader(96_000, 24)
        assertEquals(96_000 to 24, AudioQualityDetector.parseFlacStreamInfo(h2496))

        val h1644 = buildFlacHeader(44_100, 16)
        assertEquals(44_100 to 16, AudioQualityDetector.parseFlacStreamInfo(h1644))

        val h24192 = buildFlacHeader(192_000, 24)
        assertEquals(192_000 to 24, AudioQualityDetector.parseFlacStreamInfo(h24192))
    }

    @Test
    fun `parseFlacStreamInfo rejects invalid or truncated headers`() {
        assertNull(AudioQualityDetector.parseFlacStreamInfo(ByteArray(20)))
        val badMagic = buildFlacHeader(96_000, 24).apply { this[0] = 'I'.code.toByte() }
        assertNull(AudioQualityDetector.parseFlacStreamInfo(badMagic))

        val nonStreamInfo = buildFlacHeader(96_000, 24).apply { this[4] = 0x04 }
        assertNull(AudioQualityDetector.parseFlacStreamInfo(nonStreamInfo))
    }

    @Test
    fun `parseWavFormatInfo extracts sample rate and bit depth accurately and rejects invalid`() {
        val w2496 = buildWavHeader(96_000, 24)
        assertEquals(96_000 to 24, AudioQualityDetector.parseWavFormatInfo(w2496))

        val w1644 = buildWavHeader(44_100, 16)
        assertEquals(44_100 to 16, AudioQualityDetector.parseWavFormatInfo(w1644))

        assertNull(AudioQualityDetector.parseWavFormatInfo(ByteArray(16)))
        val notWave = buildWavHeader(44_100, 16).apply { this[8] = 'A'.code.toByte() }
        assertNull(AudioQualityDetector.parseWavFormatInfo(notWave))
    }

    @Test
    fun `codec detection formatting tier classification and detailedSpec work as expected`() {
        assertEquals("FLAC", AudioQualityDetector.codecFromMimeOrExtension("audio/flac", "song.flac"))
        assertEquals("WAV", AudioQualityDetector.codecFromMimeOrExtension("audio/x-wav", "track.wav"))
        assertEquals("ALAC", AudioQualityDetector.codecFromMimeOrExtension(null, "master.alac"))
        assertEquals("MP3", AudioQualityDetector.codecFromMimeOrExtension("audio/mpeg", "hit.mp3"))
        assertEquals("OPUS", AudioQualityDetector.codecFromMimeOrExtension("audio/opus", "stream.opus"))

        assertTrue(AudioQualityDetector.isLosslessCodec("FLAC"))
        assertTrue(AudioQualityDetector.isLosslessCodec("WAV"))
        assertFalse(AudioQualityDetector.isLosslessCodec("MP3"))

        assertEquals("44.1 kHz", AudioQualityDetector.formatSampleRate(44_100))
        assertEquals("48 kHz", AudioQualityDetector.formatSampleRate(48_000))
        assertEquals("96 kHz", AudioQualityDetector.formatSampleRate(96_000))
        assertEquals("192 kHz", AudioQualityDetector.formatSampleRate(192_000))

        assertEquals(
            AudioQualityTier.HI_RES,
            AudioQualityDetector.classifyTier(true, 96_000, 24, 0, "FLAC")
        )
        assertEquals(
            AudioQualityTier.LOSSLESS,
            AudioQualityDetector.classifyTier(true, 44_100, 16, 0, "FLAC")
        )
        assertEquals(
            AudioQualityTier.HIGH,
            AudioQualityDetector.classifyTier(false, 44_100, 0, 320, "MP3")
        )
        assertEquals(
            AudioQualityTier.STANDARD,
            AudioQualityDetector.classifyTier(false, 44_100, 0, 128, "MP3")
        )

        val hiResSpec = AudioStreamInfo(
            codecLabel = "FLAC",
            sampleRateHz = 96_000,
            bitDepth = 24,
            isLossless = true,
            tier = AudioQualityTier.HI_RES
        )
        assertEquals("HI-RES", hiResSpec.shortBadge())
        assertEquals("FLAC · 24-bit · 96 kHz", hiResSpec.detailedSpec())
    }

    @Test
    fun `mergeTrackAndRuntimeFormat preserves real 24-bit source depth when decoded as float 32-bit`() {
        val flacTrack = Track(
            id = "local-101",
            title = "Master Track",
            artist = "Artist",
            album = "Hi-Res Album",
            durationSec = 240.0,
            artUri = null,
            audioUri = "content://media/external/audio/media/101",
            folder = "Music",
            audioFormat = "FLAC",
            sampleRateHz = 96_000,
            bitDepth = 24
        )

        val merged = AudioQualityDetector.mergeTrackAndRuntimeFormat(
            track = flacTrack,
            runtimeCodec = "PCM",
            runtimeSampleRateHz = 96_000,
            runtimeBitDepth = AudioQualityDetector.bitDepthFromPcmEncoding(C.ENCODING_PCM_FLOAT),
            runtimeBitrateKbps = 0,
            runtimeChannels = 2
        )

        assertNotNull(merged)
        assertEquals("FLAC", merged.codecLabel)
        assertEquals(24, merged.bitDepth)
        assertEquals(96_000, merged.sampleRateHz)
        assertEquals(2, merged.channelCount)
        assertTrue(merged.isLossless)
        assertTrue(merged.isHiRes)
        assertEquals(AudioQualityTier.HI_RES, merged.tier)
    }
}
