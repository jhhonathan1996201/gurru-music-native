package com.gurru.music.ui.tv

import com.gurru.music.data.LyricLine
import org.junit.Assert.assertEquals
import org.junit.Test

class TvModeHelperTest {

    @Test
    fun formatRoomQrPayload_normalizesPrefixAndCase() {
        assertEquals("GM-ABC123", TvHelpers.formatRoomQrPayload("abc123"))
        assertEquals("GM-ABC123", TvHelpers.formatRoomQrPayload(" gm-abc123 "))
        assertEquals("", TvHelpers.formatRoomQrPayload("   "))
    }

    @Test
    fun activeLyricLineIndex_respectsTimestampsAndOffset() {
        val lines = listOf(
            LyricLine(5_000L, "Línea 1"),
            LyricLine(12_000L, "Línea 2"),
            LyricLine(20_000L, "Línea 3")
        )
        assertEquals(-1, TvHelpers.activeLyricLineIndex(lines, 1_000L))
        assertEquals(0, TvHelpers.activeLyricLineIndex(lines, 6_000L))
        assertEquals(1, TvHelpers.activeLyricLineIndex(lines, 13_000L))
        assertEquals(0, TvHelpers.activeLyricLineIndex(lines, 13_000L, offsetMs = -2_000L))
        assertEquals(2, TvHelpers.activeLyricLineIndex(lines, 19_000L, offsetMs = 1_500L))

        val plain = listOf(LyricLine(-1L, "Sin tiempo"))
        assertEquals(-1, TvHelpers.activeLyricLineIndex(plain, 10_000L))
    }
}
