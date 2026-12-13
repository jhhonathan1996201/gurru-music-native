package com.gurru.music.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GurruThemesTest {

    @Test
    fun `gurru themes include all 7 classic themes and 5 signature styles with unique names`() {
        assertEquals(12, GurruThemes.size)
        val names = GurruThemes.map { it.name }
        assertEquals(names.size, names.toSet().size)

        val expectedClassic = listOf("azul", "rojo", "naranja", "verde", "rosa", "violeta", "dorado")
        val classic = GurruThemes.filter { it.category == GurruThemeCategory.CLASSIC_NEON }.map { it.name }
        assertEquals(expectedClassic, classic)

        val expectedSignature = listOf("amoled", "aurora", "vinilo", "cyberpunk", "bosque")
        val signature = GurruThemes.filter { it.category == GurruThemeCategory.SIGNATURE_STYLES }.map { it.name }
        assertEquals(expectedSignature, signature)
    }

    @Test
    fun `themeByName resolves signature styles accurately and falls back to azul`() {
        assertEquals(GurruDesignStyle.AMOLED_MINIMAL, themeByName("amoled").designStyle)
        assertEquals(GurruDesignStyle.VINYL_STUDIO, themeByName("vinilo").designStyle)
        assertEquals(GurruDesignStyle.CYBER_GRID, themeByName("cyberpunk").designStyle)
        assertEquals(GurruDesignStyle.GLASS_AURORA, themeByName("aurora").designStyle)
        assertEquals(GurruDesignStyle.GLASS_AURORA, themeByName("bosque").designStyle)

        val fallback = themeByName("no_existe")
        assertEquals("azul", fallback.name)
        assertTrue(fallback.category == GurruThemeCategory.CLASSIC_NEON)
    }
}
