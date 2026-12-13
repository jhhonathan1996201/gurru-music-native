package com.gurru.music.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GurruThemesTest {

    @Test
    fun `style and color presets expose expected unique entries`() {
        val styleIds = GurruStylePresets.map { it.id }
        assertEquals(listOf("clasico", "amoled", "aurora", "vinilo", "cyberpunk", "bosque"), styleIds)
        assertEquals(styleIds.size, styleIds.toSet().size)

        val colorIds = GurruColorPresets.map { it.id }
        assertEquals(
            listOf("azul", "turquesa", "rojo", "naranja", "verde", "rosa", "violeta", "dorado"),
            colorIds
        )
        assertEquals(colorIds.size, colorIds.toSet().size)
    }

    @Test
    fun `themeByName combines style and accent color independently`() {
        val vinylRed = themeByName("vinilo:rojo")
        assertEquals("vinilo", vinylRed.styleId)
        assertEquals("rojo", vinylRed.colorId)
        assertEquals(GurruDesignStyle.VINYL_STUDIO, vinylRed.designStyle)
        assertEquals(Color(0xFF16110E), vinylRed.background)
        assertEquals(colorPresetById("rojo").accent, vinylRed.accent)

        val amoledGreen = themeByName("amoled:verde")
        assertEquals("amoled", amoledGreen.styleId)
        assertEquals("verde", amoledGreen.colorId)
        assertEquals(GurruDesignStyle.AMOLED_MINIMAL, amoledGreen.designStyle)
        assertEquals(Color(0xFF000000), amoledGreen.background)
        assertEquals(colorPresetById("verde").accent, amoledGreen.accent)

        val cyberBlue = themeByName("cyberpunk:azul")
        assertEquals("cyberpunk", cyberBlue.styleId)
        assertEquals("azul", cyberBlue.colorId)
        assertEquals(GurruDesignStyle.CYBER_GRID, cyberBlue.designStyle)
        assertEquals(colorPresetById("azul").accent, cyberBlue.accent)
    }

    @Test
    fun `themeByName preserves backward compatibility with legacy style and color names`() {
        val legacyRed = themeByName("rojo")
        assertEquals("clasico", legacyRed.styleId)
        assertEquals("rojo", legacyRed.colorId)
        assertEquals(GurruDesignStyle.NEON_PILL, legacyRed.designStyle)

        val legacyVinyl = themeByName("vinilo")
        assertEquals("vinilo", legacyVinyl.styleId)
        assertEquals("dorado", legacyVinyl.colorId)
        assertEquals(GurruDesignStyle.VINYL_STUDIO, legacyVinyl.designStyle)

        val legacyAmoled = themeByName("amoled")
        assertEquals("amoled", legacyAmoled.styleId)
        assertEquals("azul", legacyAmoled.colorId)
        assertEquals(GurruDesignStyle.AMOLED_MINIMAL, legacyAmoled.designStyle)

        val legacyCyber = themeByName("cyberpunk")
        assertEquals("cyberpunk", legacyCyber.styleId)
        assertEquals("rosa", legacyCyber.colorId)

        val fallback = themeByName("no_existe")
        assertEquals("clasico", fallback.styleId)
        assertEquals("azul", fallback.colorId)
        assertTrue(fallback.category == GurruThemeCategory.CLASSIC_NEON)
    }
}
