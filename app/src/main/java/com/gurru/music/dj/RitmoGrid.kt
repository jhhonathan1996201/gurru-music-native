package com.gurru.music.dj

import kotlin.math.ceil
import kotlin.math.floor

/* Parrilla de ritmo de una canción: su tempo (BPM), el instante del
   primer golpe detectado y qué tan segura es la lectura. Es lo que
   necesita el auto-DJ para alinear dos canciones: con el BPM se
   calcula cuánto acelerar o frenar la que entra, y con el primer
   golpe y la duración del golpe se hallan los límites de frase
   (16 golpes) donde suena natural hacer el cambio. */
data class RitmoGrid(
    val bpm: Float,
    val primerGolpeMs: Float,
    val confianza: Float
) {
    /* Milisegundos que dura un golpe a este tempo. */
    val golpeMs: Float get() = if (bpm > 0f) 60_000f / bpm else 0f

    /* El golpe en o después de esta posición (ms). */
    fun golpeEnODespuesDe(posicionMs: Long): Float {
        val golpe = golpeMs
        if (golpe <= 0f) return posicionMs.toFloat()
        val golpes = ceil((posicionMs.toDouble() - primerGolpeMs.toDouble()) / golpe.toDouble())
        return primerGolpeMs + (golpes.toFloat() * golpe)
    }

    /* El inicio de frase (16 golpes) en o antes de esta posición (ms).
       El cambio de canción se hace en un límite de frase para que el
       corte no caiga a mitad de una idea musical. */
    fun fraseEnOAntesDe(posicionMs: Long, golpesPorFrase: Int = GOLPES_POR_FRASE): Float {
        val frase = golpeMs * golpesPorFrase
        if (frase <= 0f) return posicionMs.toFloat()
        val frases = floor((posicionMs.toDouble() - primerGolpeMs.toDouble()) / frase.toDouble())
        return primerGolpeMs + (frases.toFloat() * frase)
    }

    companion object {
        const val GOLPES_POR_FRASE = 16
        val NINGUNO = RitmoGrid(0f, 0f, 0f)
    }
}
