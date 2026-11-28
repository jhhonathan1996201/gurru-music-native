package com.gurru.music.dj

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanMezclaTest {

    private fun grid(bpm: Float, confianza: Float, primerGolpeMs: Float = 0f) =
        RitmoGrid(bpm, primerGolpeMs, confianza)

    @Test
    fun `sin analisis es crossfade simple`() {
        val plan = PlanificadorMezcla.planear(null, null, 200_000L, 8_000L, 1.0f)
        assertEquals(NivelMezcla.SIMPLE, plan.nivel)
        assertEquals(192_000L, plan.inicioFadeMs)
        assertEquals(1.0f, plan.velocidadEntrante, 0.001f)
        assertEquals(0L, plan.cueEntranteMs)
    }

    @Test
    fun `mismo tempo con confianza alta es beatmatch completo`() {
        val plan = PlanificadorMezcla.planear(
            grid(120f, 0.9f), grid(120f, 0.9f, 120f),
            200_000L, 8_000L, 1.0f
        )
        assertEquals(NivelMezcla.COMPLETA, plan.nivel)
        assertEquals(1.0f, plan.velocidadEntrante, 0.01f)
        assertEquals(120L, plan.cueEntranteMs)
        /* El inicio cae en un límite de frase (16 golpes de 500 ms). */
        assertEquals(0L, plan.inicioFadeMs % 8000L)
    }

    @Test
    fun `tempo doble se iguala con factor de octava`() {
        val plan = PlanificadorMezcla.planear(
            grid(60f, 0.9f), grid(120f, 0.9f),
            200_000L, 8_000L, 1.0f
        )
        assertEquals(NivelMezcla.COMPLETA, plan.nivel)
        assertEquals(1.0f, plan.velocidadEntrante, 0.01f)
    }

    @Test
    fun `estiramiento mayor a 6 por ciento cae a simple`() {
        val plan = PlanificadorMezcla.planear(
            grid(120f, 0.9f), grid(128f, 0.9f),
            200_000L, 8_000L, 1.0f
        )
        assertEquals(NivelMezcla.SIMPLE, plan.nivel)
        assertEquals(192_000L, plan.inicioFadeMs)
    }

    @Test
    fun `confianza media da crossfade inteligente con tempo ajustado`() {
        val plan = PlanificadorMezcla.planear(
            grid(120f, 0.3f), grid(124f, 0.3f),
            200_000L, 8_000L, 1.0f
        )
        assertEquals(NivelMezcla.INTELIGENTE, plan.nivel)
        /* 120/124 = 0.9677 */
        assertEquals(0.968f, plan.velocidadEntrante, 0.01f)
    }

    @Test
    fun `la velocidad total respeta el rango del tempo`() {
        val plan = PlanificadorMezcla.planear(
            grid(120f, 0.9f), grid(126f, 0.9f),
            200_000L, 8_000L, 1.2f
        )
        assertTrue(plan.velocidadEntrante <= 1.2f)
        assertTrue(plan.velocidadEntrante >= 0.8f)
    }

    @Test
    fun `el cue de la entrante es su primer golpe`() {
        val plan = PlanificadorMezcla.planear(
            grid(100f, 0.9f), grid(100f, 0.9f, 450f),
            200_000L, 8_000L, 1.0f
        )
        assertEquals(450L, plan.cueEntranteMs)
    }
}
