package com.gurru.music.dj

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/* Pruebas del DetectorRitmo con pistas sintéticas: golpes de bombo
   (seno de 80 Hz con caída) a un tempo exacto, como un metrónomo. */
class DetectorRitmoTest {

    private fun pistaClicks(bpm: Double, segundos: Int, sampleRate: Int = 22050): FloatArray {
        val total = segundos * sampleRate
        val muestras = FloatArray(total)
        val intervalo = (60.0 / bpm * sampleRate).toInt()
        var i = 0
        while (i < total) {
            val largoGolpe = (0.05 * sampleRate).toInt()
            for (k in 0 until largoGolpe) {
                val idx = i + k
                if (idx >= total) break
                val t = k.toDouble() / sampleRate
                val env = exp(-t * 60.0)
                muestras[idx] += (sin(2.0 * PI * 80.0 * t) * env * 0.9).toFloat()
            }
            i += intervalo
        }
        return muestras
    }

    private fun detectar(muestras: FloatArray, sampleRate: Int = 22050): RitmoGrid {
        val detector = DetectorRitmo(sampleRate)
        for (muestra in muestras) detector.alimentar(muestra)
        return detector.estimar()
    }

    @Test
    fun `detecta 120 BPM en pista de clicks`() {
        val grid = detectar(pistaClicks(120.0, 20))
        assertTrue("BPM ${grid.bpm}", grid.bpm in 116f..124f)
        assertTrue("confianza ${grid.confianza}", grid.confianza > 0.25f)
    }

    @Test
    fun `detecta 90 BPM en pista de clicks`() {
        val grid = detectar(pistaClicks(90.0, 20))
        assertTrue("BPM ${grid.bpm}", grid.bpm in 87f..93f)
        assertTrue("confianza ${grid.confianza}", grid.confianza > 0.25f)
    }

    @Test
    fun `silencio no da ritmo`() {
        val grid = detectar(FloatArray(20 * 22050))
        assertEquals(0f, grid.bpm, 0.001f)
    }

    @Test
    fun `menos de 10 segundos no alcanza para estimar`() {
        val grid = detectar(pistaClicks(120.0, 5))
        assertEquals(0f, grid.bpm, 0.001f)
    }

    @Test
    fun `la parrilla halla el golpe siguiente y el limite de frase`() {
        val grid = RitmoGrid(120f, 0f, 0.9f)
        /* Golpe cada 500 ms; frase de 16 golpes = 8000 ms. */
        assertEquals(500f, grid.golpeEnODespuesDe(1L), 1f)
        assertEquals(8000f, grid.fraseEnOAntesDe(8500L), 1f)
        assertEquals(0f, grid.fraseEnOAntesDe(7999L), 1f)
    }
}
