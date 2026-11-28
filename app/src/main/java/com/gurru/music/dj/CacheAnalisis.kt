package com.gurru.music.dj

import android.content.Context
import androidx.annotation.VisibleForTesting
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/* Análisis de ritmo guardado en disco, uno por canción local. Cuando
   una canción ya se analizó, su BPM y su primer golpe se leen de aquí
   y no se vuelve a decodificar. Mismo patrón que FavoritesRepository
   (singleton con init en la app y un archivo JSON en filesDir). */
data class AnalisisCancion(
    val trackId: String,
    val bpm: Float,
    val primerGolpeMs: Float,
    val confianza: Float,
    val duracionSec: Double,
    val version: Int = VERSION
) {
    fun aGrid(): RitmoGrid = RitmoGrid(bpm, primerGolpeMs, confianza)

    companion object {
        const val VERSION = 1
    }
}

object CacheAnalisis {

    private const val ARCHIVO = "analisis.json"

    private val lock = Any()
    private var dir: File? = null
    private val mapa = mutableMapOf<String, AnalisisCancion>()

    fun init(context: Context) {
        synchronized(lock) {
            if (dir != null) return
            val d = File(context.applicationContext.filesDir, "dj-analisis")
                .apply { mkdirs() }
            dir = d
            cargar(d)
        }
    }

    @VisibleForTesting
    internal fun initForTesting(d: File) {
        synchronized(lock) {
            d.mkdirs()
            dir = d
            mapa.clear()
            cargar(d)
        }
    }

    fun obtener(trackId: String): AnalisisCancion? {
        if (trackId.isBlank()) return null
        return synchronized(lock) { mapa[trackId] }
    }

    fun guardar(analisis: AnalisisCancion) {
        if (analisis.trackId.isBlank()) return
        synchronized(lock) {
            mapa[analisis.trackId] = analisis
            dir?.let { guardarEnDisco(it) }
        }
    }

    private fun cargar(d: File) {
        val archivo = File(d, ARCHIVO)
        if (!archivo.exists()) return
        try {
            val raiz = JSONObject(archivo.readText())
            if (raiz.optInt("version", 0) != AnalisisCancion.VERSION) return
            val items = raiz.optJSONArray("items") ?: return
            for (i in 0 until items.length()) {
                val obj = items.optJSONObject(i) ?: continue
                val id = obj.optString("trackId", "")
                if (id.isBlank()) continue
                mapa[id] = AnalisisCancion(
                    trackId = id,
                    bpm = obj.optDouble("bpm", 0.0).toFloat(),
                    primerGolpeMs = obj.optDouble("primerGolpeMs", 0.0).toFloat(),
                    confianza = obj.optDouble("confianza", 0.0).toFloat(),
                    duracionSec = obj.optDouble("duracionSec", 0.0),
                    version = obj.optInt("version", AnalisisCancion.VERSION)
                )
            }
        } catch (_: Exception) {
        }
    }

    private fun guardarEnDisco(d: File) {
        try {
            val items = JSONArray()
            for (a in mapa.values) {
                val obj = JSONObject()
                obj.put("trackId", a.trackId)
                obj.put("bpm", a.bpm.toDouble())
                obj.put("primerGolpeMs", a.primerGolpeMs.toDouble())
                obj.put("confianza", a.confianza.toDouble())
                obj.put("duracionSec", a.duracionSec)
                obj.put("version", a.version)
                items.put(obj)
            }
            val raiz = JSONObject()
            raiz.put("version", AnalisisCancion.VERSION)
            raiz.put("items", items)
            File(d, ARCHIVO).writeText(raiz.toString())
        } catch (_: Exception) {
        }
    }
}
