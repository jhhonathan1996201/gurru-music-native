package com.gurru.music.dj

import kotlin.math.abs

/* Niveles de mezcla del auto-DJ Fase 2 (beatmatch):
   COMPLETA     → las dos canciones tienen ritmo claro y el tempo se
                  puede igualar estirando 6 % o menos: se alinean los
                  golpes y el cambio cae en un límite de frase.
   INTELIGENTE  → el tempo se puede igualar, pero el ritmo no es tan
                  seguro: crossfade con el tempo ajustado, sin alinear
                  a frase.
   SIMPLE       → sin análisis, ritmo poco claro o tempos muy lejos:
                  crossfade normal, como en la Fase 1. */
enum class NivelMezcla { COMPLETA, INTELIGENTE, SIMPLE }

/* El plan de un cambio de canción dentro de una mezcla:
   - velocidadEntrante: velocidad TOTAL con la que debe sonar la que
     entra (tempo del usuario × ajuste de beatmatch).
   - inicioFadeMs: en qué momento de la saliente arranca el crossfade.
   - cueEntranteMs: desde dónde arranca la entrante (su primer golpe). */
data class PlanMezcla(
    val nivel: NivelMezcla,
    val velocidadEntrante: Float,
    val inicioFadeMs: Long,
    val cueEntranteMs: Long
)

object PlanificadorMezcla {

    private const val CONFIANZA_MIN_INTELIGENTE = 0.20f
    private const val CONFIANZA_MIN_COMPLETA = 0.45f
    private const val ESTIRAMIENTO_MAX = 0.06f

    /* Factores de octava: el tempo se puede igualar a mitad o doble
       tiempo (60 y 120 BPM mezclan bien). */
    private val FACTORES_OCTAVA = floatArrayOf(0.5f, 1f, 2f)

    fun planear(
        saliente: RitmoGrid?,
        entrante: RitmoGrid?,
        duracionSalienteMs: Long,
        crossfadeMs: Long,
        tempoUsuario: Float
    ): PlanMezcla {
        val inicioSimple = (duracionSalienteMs - crossfadeMs).coerceAtLeast(0L)
        if (saliente == null || entrante == null ||
            saliente.bpm <= 0f || entrante.bpm <= 0f
        ) {
            return PlanMezcla(NivelMezcla.SIMPLE, tempoUsuario, inicioSimple, 0L)
        }
        val confianzaMin = minOf(saliente.confianza, entrante.confianza)
            .coerceAtLeast(0f)
        if (confianzaMin < CONFIANZA_MIN_INTELIGENTE) {
            return PlanMezcla(NivelMezcla.SIMPLE, tempoUsuario, inicioSimple, 0L)
        }

        /* El factor de octava que menos estira la entrante. */
        var mejorVelocidad = 1f
        var mejorEstiramiento = Float.MAX_VALUE
        for (factor in FACTORES_OCTAVA) {
            val velocidad = saliente.bpm / (entrante.bpm * factor)
            val estiramiento = abs(velocidad - 1f)
            if (estiramiento < mejorEstiramiento) {
                mejorEstiramiento = estiramiento
                mejorVelocidad = velocidad
            }
        }
        if (mejorEstiramiento > ESTIRAMIENTO_MAX) {
            return PlanMezcla(NivelMezcla.SIMPLE, tempoUsuario, inicioSimple, 0L)
        }

        val velocidadTotal = (tempoUsuario * mejorVelocidad)
            .coerceIn(0.80f, 1.20f)
        val cue = entrante.primerGolpeMs.toLong().coerceIn(0L, 10_000L)
        if (confianzaMin >= CONFIANZA_MIN_COMPLETA) {
            /* Beatmatch completo: el cambio cae en el límite de frase
               de la saliente más cercano al momento del crossfade. */
            val inicioFrase = saliente.fraseEnOAntesDe(
                duracionSalienteMs - crossfadeMs
            ).toLong()
            val inicio = if (inicioFrase >= 0L &&
                inicioFrase + crossfadeMs <= duracionSalienteMs - 500L
            ) {
                inicioFrase
            } else {
                inicioSimple
            }
            return PlanMezcla(NivelMezcla.COMPLETA, velocidadTotal, inicio, cue)
        }
        return PlanMezcla(NivelMezcla.INTELIGENTE, velocidadTotal, inicioSimple, cue)
    }
}
