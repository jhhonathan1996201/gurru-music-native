package com.gurru.music.dj

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/* Detector de ritmo en Kotlin puro, sin librerías externas ni modelos.
   Técnica estándar de análisis musical, escrita a nuestro modo:
   el bombo marca el pulso, así que se sigue la energía de los graves,
   se marcan sus subidas (onsets) y se busca con autocorrelación el
   intervalo que más se repite. Ese intervalo es el golpe; su fase se
   afina buscando el desplazamiento donde más energía de onsets cae
   sobre la parrilla. Solo necesita unos 10–25 s de audio.
   Se alimenta muestra por muestra (mono) y al final se pide estimar(). */
class DetectorRitmo(private val sampleRate: Int) {

    /* Un paso de análisis ≈ 10 ms de audio. */
    private val muestrasPorPaso = max(1, sampleRate / 100)
    private val pasoMs = muestrasPorPaso * 1000f / sampleRate

    /* Pasa-bajas de un polo para la banda de graves (el bombo). */
    private val alfaGraves: Double = run {
        val rc = 1.0 / (2.0 * PI * BANDA_GRAVES_HZ)
        val dt = 1.0 / sampleRate
        dt / (rc + dt)
    }
    private var estadoGraves = 0.0

    private var acumTotal = 0.0
    private var acumGraves = 0.0
    private var muestrasEnPaso = 0

    private val rmsTotal = FloatArray(MAX_PASOS)
    private val rmsGraves = FloatArray(MAX_PASOS)
    private var pasos = 0

    /* Una muestra de audio mono, entre -1 y 1. Cuando se llena un paso
       de ~10 ms se guarda su RMS total y su RMS de graves. */
    fun alimentar(muestra: Float) {
        if (pasos >= MAX_PASOS) return
        val valor = muestra.toDouble()
        acumTotal += valor * valor
        estadoGraves += alfaGraves * (valor - estadoGraves)
        acumGraves += estadoGraves * estadoGraves
        muestrasEnPaso++
        if (muestrasEnPaso < muestrasPorPaso) return
        rmsTotal[pasos] = sqrt(acumTotal / muestrasEnPaso).toFloat()
        rmsGraves[pasos] = sqrt(acumGraves / muestrasEnPaso).toFloat()
        pasos++
        acumTotal = 0.0
        acumGraves = 0.0
        muestrasEnPaso = 0
    }

    /* Estima el tempo y el primer golpe del audio alimentado hasta
       ahora. Devuelve NINGUNO si no hay suficiente audio o no se
       encontró un pulso claro (silencio, ruido, música sin ritmo). */
    fun estimar(): RitmoGrid {
        if (pasos < MIN_PASOS) return RitmoGrid.NINGUNO
        val envolvente = envolventeCombinada()
        val n = envolvente.size
        if (n == 0) return RitmoGrid.NINGUNO
        val maxLag = min(MAX_LAG_PASOS, n / 2)
        if (maxLag <= MIN_LAG_PASOS) return RitmoGrid.NINGUNO

        val media = envolvente.average()
        var energiaCero = 0.0
        for (v in envolvente) {
            val centrado = v.toDouble() - media
            energiaCero += centrado * centrado
        }
        energiaCero /= n
        if (energiaCero <= 1e-12) return RitmoGrid.NINGUNO

        /* Autocorrelación: para cada retardo, qué tanto se parece la
           envolvente a sí misma desplazada. El mejor retardo es la
           duración del golpe. Se refuerzan los múltiplos (el doble y
           el cuádruple también puntúan) y se prefiere levemente el
           tempo cercano a 120 BPM cuando hay empate entre octavas. */
        val correlacion = DoubleArray(maxLag + 1)
        for (lag in MIN_LAG_PASOS..maxLag) {
            var suma = 0.0
            for (i in 0 until n - lag) {
                suma += (envolvente[i].toDouble() - media) * (envolvente[i + lag].toDouble() - media)
            }
            correlacion[lag] = suma / n / energiaCero
        }
        var mejorLag = -1
        var mejorPuntaje = Double.NEGATIVE_INFINITY
        for (lag in MIN_LAG_PASOS..maxLag) {
            var puntaje = correlacion[lag]
            if (2 * lag <= maxLag) puntaje += 0.5 * correlacion[2 * lag]
            if (4 * lag <= maxLag) puntaje += 0.25 * correlacion[4 * lag]
            puntaje *= preferenciaTempo(lagABpm(lag.toDouble()))
            if (puntaje > mejorPuntaje) {
                mejorPuntaje = puntaje
                mejorLag = lag
            }
        }
        if (mejorLag < 0) return RitmoGrid.NINGUNO

        /* El pico se afina con una parábola y el BPM se pliega al
           rango que se reporta (70–190), duplicando o dividiendo. */
        val lagFino = refinarPico(correlacion, mejorLag, maxLag)
        var bpmGrueso = lagABpm(lagFino)
        while (bpmGrueso > 0.0 && bpmGrueso < BPM_MIN) bpmGrueso *= 2.0
        while (bpmGrueso > BPM_MAX) bpmGrueso /= 2.0
        if (bpmGrueso <= 0.0 || !bpmGrueso.isFinite()) return RitmoGrid.NINGUNO

        /* La fase se afina con un peine: se prueba cada periodo
           cercano y cada desplazamiento, y se queda el que más
           energía de onsets junta sobre la parrilla. */
        val (periodo, desfase) = refinarPeriodoYFase(envolvente, 60_000.0 / bpmGrueso / pasoMs.toDouble())
        val bpm = (60_000.0 / (periodo * pasoMs.toDouble())).toFloat()
        if (bpm <= 0f || !bpm.isFinite()) return RitmoGrid.NINGUNO

        /* La confianza mezcla qué tan periódica es la envolvente con
           qué tan rítmica suena la canción (densidad de transitorios). */
        val densidad = densidadTransitorios()
        val ritmico = ((densidad - DENSIDAD_MIN) / (DENSIDAD_LLENA - DENSIDAD_MIN))
            .coerceIn(0.0, 1.0)
        return RitmoGrid(
            bpm = bpm,
            primerGolpeMs = desfase * pasoMs,
            confianza = (correlacion[mejorLag].coerceIn(0.0, 1.0) * ritmico).toFloat()
        )
    }

    fun reiniciar() {
        estadoGraves = 0.0
        acumTotal = 0.0
        acumGraves = 0.0
        muestrasEnPaso = 0
        pasos = 0
    }

    /* Envolvente de onsets: las subidas del RMS, con más peso en los
       graves (ahí vive el bombo) y el resto en la banda completa.
       Cada banda se normaliza por su propia media para que ninguna
       tape a la otra. */
    private fun envolventeCombinada(): FloatArray {
        val n = pasos
        val onsetsGraves = fuerzaOnsets(rmsGraves, n)
        val onsetsTotal = fuerzaOnsets(rmsTotal, n)
        var mediaGraves = 0.0
        var mediaTotal = 0.0
        for (i in 0 until n) {
            mediaGraves += onsetsGraves[i].toDouble()
            mediaTotal += onsetsTotal[i].toDouble()
        }
        mediaGraves /= n
        mediaTotal /= n
        val pesoGraves = if (mediaGraves > 1e-9) PESO_GRAVES / mediaGraves else 0.0
        val pesoTotal = if (mediaTotal > 1e-9) PESO_TOTAL / mediaTotal else 0.0
        if (pesoGraves == 0.0 && pesoTotal == 0.0) return FloatArray(0)
        return FloatArray(n) { i ->
            onsetsGraves[i] * pesoGraves.toFloat() + onsetsTotal[i] * pesoTotal.toFloat()
        }
    }

    /* La fuerza de onset de cada paso es lo que subió el RMS respecto
       al paso anterior; las bajadas no cuentan. */
    private fun fuerzaOnsets(rms: FloatArray, n: Int): FloatArray {
        val onsets = FloatArray(n)
        for (i in 1 until n) {
            onsets[i] = max(0f, rms[i] - rms[i - 1])
        }
        return onsets
    }

    /* Qué tan rítmica es la canción: fracción de pasos donde el nivel
       (suavizado) salta fuerte. Un metrónomo da casi 1; un ruido
       ambiente da casi 0. */
    private fun densidadTransitorios(): Double {
        val n = pasos
        val nivel = FloatArray(n)
        for (i in 0 until n) {
            var suma = 0.0
            var cuenta = 0
            for (k in -RADIO_SUAVIZADO..RADIO_SUAVIZADO) {
                val j = i + k
                if (j in 0 until n) {
                    suma += rmsTotal[j].toDouble()
                    cuenta++
                }
            }
            nivel[i] = (suma / cuenta).toFloat()
        }
        var mediaNivel = 0.0
        for (v in nivel) mediaNivel += v.toDouble()
        mediaNivel /= n
        if (mediaNivel <= 1e-9) return 0.0
        var saltos = 0
        for (i in 1 until n) {
            if ((nivel[i] - nivel[i - 1]).toDouble() / mediaNivel > UMBRAL_SALTO) saltos++
        }
        return saltos.toDouble() / n
    }

    private fun refinarPeriodoYFase(
        envolvente: FloatArray,
        periodoGrueso: Double
    ): Pair<Double, Int> {
        var mejorPeriodo = periodoGrueso
        var mejorDesfase = 0
        var mejorPuntaje = -1.0
        for (paso in -PASOS_REFINO..PASOS_REFINO) {
            val periodo = periodoGrueso * (1.0 + paso * FRACCION_REFINO)
            if (periodo < 1.0) continue
            val rangoDesfase = max(1, periodo.roundToInt())
            for (desfase in 0 until rangoDesfase) {
                var energia = 0.0
                var golpes = 0
                var pos = desfase.toDouble()
                while (pos < envolvente.size) {
                    energia += envolvente[pos.roundToInt().coerceAtMost(envolvente.size - 1)].toDouble()
                    golpes++
                    pos += periodo
                }
                if (golpes == 0) continue
                val puntaje = energia / golpes
                if (puntaje > mejorPuntaje) {
                    mejorPuntaje = puntaje
                    mejorPeriodo = periodo
                    mejorDesfase = desfase
                }
            }
        }
        return mejorPeriodo to mejorDesfase
    }

    private fun refinarPico(correlacion: DoubleArray, lag: Int, maxLag: Int): Double {
        if (lag <= MIN_LAG_PASOS || lag >= maxLag) return lag.toDouble()
        val izq = correlacion[lag - 1]
        val centro = correlacion[lag]
        val der = correlacion[lag + 1]
        val denominador = izq - 2.0 * centro + der
        if (abs(denominador) < 1e-12) return lag.toDouble()
        val delta = 0.5 * (izq - der) / denominador
        return if (abs(delta) > 1.0) lag.toDouble() else lag + delta
    }

    private fun lagABpm(lag: Double): Double = 60_000.0 / (lag * pasoMs.toDouble())

    /* Preferencia suave por tempos cercanos a 120 BPM (gaussiana en
       octavas): solo desempata entre lecturas emparentadas, nunca
       mueve un tempo fuera de su retardo medido. */
    private fun preferenciaTempo(bpm: Double): Double {
        if (bpm <= 0.0) return 0.0
        val octavas = ln(bpm / BPM_PREFERIDO) / LN_2
        val z = octavas / ANCHO_PREFERENCIA_OCTAVAS
        return exp(-0.5 * z * z)
    }

    companion object {
        private const val BANDA_GRAVES_HZ = 200.0
        private const val PESO_GRAVES = 0.65
        private const val PESO_TOTAL = 0.35

        private const val RADIO_SUAVIZADO = 2
        private const val UMBRAL_SALTO = 0.5
        private const val DENSIDAD_MIN = 0.004
        private const val DENSIDAD_LLENA = 0.015

        /* Retardos de 30 a 100 pasos (≈300 ms–1 s → 60–200 BPM). */
        private const val MIN_LAG_PASOS = 30
        private const val MAX_LAG_PASOS = 100

        /* Ventana de análisis: mínimo 10 s, máximo 25 s de audio. */
        private const val MIN_PASOS = 1000
        private const val MAX_PASOS = 2500

        private const val BPM_MIN = 70.0
        private const val BPM_MAX = 190.0

        private const val PASOS_REFINO = 40
        private const val FRACCION_REFINO = 0.0005

        private const val BPM_PREFERIDO = 120.0
        private const val ANCHO_PREFERENCIA_OCTAVAS = 0.9
        private val LN_2 = ln(2.0)
    }
}
