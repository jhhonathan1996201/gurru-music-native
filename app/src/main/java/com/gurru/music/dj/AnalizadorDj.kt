package com.gurru.music.dj

import android.content.Context
import com.gurru.music.data.Track
import com.gurru.music.data.TrackOrigin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/* Coordina el análisis de ritmo de las canciones de una mezcla:
   primero busca en el caché de disco; si no está, decodifica el
   inicio del archivo y lo pasa por el DetectorRitmo. Todo en segundo
   plano, sin tocar la reproducción: si una canción todavía no está
   analizada cuando toca el cambio, el cruce cae al crossfade normal. */
class AnalizadorDj(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var trabajoMezcla: Job? = null

    init {
        CacheAnalisis.init(appContext)
    }

    /* Parrilla en caché para esta canción, si ya se analizó y la
       duración coincide (si el archivo cambió, se vuelve a analizar). */
    fun gridEnCache(track: Track): RitmoGrid? {
        val analisis = CacheAnalisis.obtener(track.id) ?: return null
        if (abs(analisis.duracionSec - track.durationSec) > 2.0) return null
        return analisis.aGrid()
    }

    /* Analiza una canción (caché o decodificación). Null si no se pudo
       (sin audio local, archivo ilegible o ritmo no detectable). */
    suspend fun analizar(track: Track): RitmoGrid? {
        if (track.origin != TrackOrigin.LOCAL || track.audioUri.isBlank()) {
            return null
        }
        gridEnCache(track)?.let { return it }
        return try {
            val muestras = withContext(Dispatchers.IO) {
                DecodificadorAudio.decodificarInicio(appContext, track.audioUri)
            } ?: return null
            val grid = withContext(Dispatchers.Default) {
                val detector = DetectorRitmo(DecodificadorAudio.SAMPLE_RATE)
                for (muestra in muestras) detector.alimentar(muestra)
                detector.estimar()
            }
            if (grid.bpm <= 0f) return null
            CacheAnalisis.guardar(
                AnalisisCancion(
                    trackId = track.id,
                    bpm = grid.bpm,
                    primerGolpeMs = grid.primerGolpeMs,
                    confianza = grid.confianza,
                    duracionSec = track.durationSec
                )
            )
            grid
        } catch (_: Exception) {
            null
        }
    }

    /* Analiza las canciones de la mezcla en orden, en segundo plano.
       Devuelve el trabajo para poder cancelarlo al salir de la mezcla. */
    fun analizarMezcla(tracks: List<Track>): Job {
        trabajoMezcla?.cancel()
        trabajoMezcla = scope.launch {
            for (track in tracks) {
                try {
                    analizar(track)
                } catch (_: Exception) {
                }
            }
        }
        return trabajoMezcla!!
    }

    fun cancelar() {
        trabajoMezcla?.cancel()
        trabajoMezcla = null
    }
}
