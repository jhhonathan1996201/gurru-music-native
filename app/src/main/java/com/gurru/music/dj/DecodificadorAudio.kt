package com.gurru.music.dj

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import androidx.annotation.WorkerThread
import java.nio.ByteOrder
import kotlin.math.min

/* Decodifica el inicio de un archivo de audio local (MP3, M4A…) a
   muestras mono a 22050 Hz, listas para el DetectorRitmo. Usa
   MediaExtractor + MediaCodec del sistema, sin códecs externos.
   Solo decodifica los primeros segundos: para el ritmo basta con
   25–30 s. Corre en segundo plano; devuelve null si el archivo no
   se puede abrir o decodificar. */
object DecodificadorAudio {

    const val SAMPLE_RATE = 22050
    const val SEGUNDOS_MAX = 30

    @WorkerThread
    fun decodificarInicio(
        context: Context,
        audioUri: String,
        segundosMax: Int = SEGUNDOS_MAX
    ): FloatArray? {
        if (audioUri.isBlank()) return null
        var extractor: MediaExtractor? = null
        var codec: MediaCodec? = null
        try {
            extractor = MediaExtractor()
            extractor.setDataSource(context, Uri.parse(audioUri), null)
            var pistaAudio = -1
            var formato: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    pistaAudio = i
                    formato = f
                    break
                }
            }
            if (pistaAudio < 0 || formato == null) return null
            val mime = formato.getString(MediaFormat.KEY_MIME) ?: return null
            extractor.selectTrack(pistaAudio)
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(formato, null, null, 0)
            codec.start()

            var rateOrigen = formato.entero(MediaFormat.KEY_SAMPLE_RATE, 44100)
                .coerceIn(8000, 96000)
            var canalesOrigen = formato.entero(MediaFormat.KEY_CHANNEL_COUNT, 2)
                .coerceIn(1, 8)
            val capacidadOrigen = segundosMax * rateOrigen
            val pcmOrigen = FloatArray(capacidadOrigen)
            var totalOrigen = 0

            val info = MediaCodec.BufferInfo()
            var entradaTerminada = false
            var salidaTerminada = false
            var intentosSinAvance = 0
            while (!salidaTerminada && totalOrigen < capacidadOrigen) {
                if (!entradaTerminada) {
                    val entrada = codec.dequeueInputBuffer(10_000)
                    if (entrada >= 0) {
                        val buffer = codec.getInputBuffer(entrada) ?: return null
                        val leidos = extractor.readSampleData(buffer, 0)
                        if (leidos < 0) {
                            codec.queueInputBuffer(
                                entrada, 0, 0, 0,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            entradaTerminada = true
                        } else {
                            codec.queueInputBuffer(
                                entrada, 0, leidos, extractor.sampleTime, 0
                            )
                            extractor.advance()
                        }
                    }
                }
                val salida = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    salida >= 0 -> {
                        intentosSinAvance = 0
                        val buffer = codec.getOutputBuffer(salida)
                        if (buffer != null && info.size > 0) {
                            buffer.order(ByteOrder.LITTLE_ENDIAN)
                            val shorts = info.size / 2
                            val tramas = shorts / canalesOrigen
                            var trama = 0
                            while (trama < tramas && totalOrigen < capacidadOrigen) {
                                var suma = 0f
                                for (c in 0 until canalesOrigen) {
                                    suma += buffer.short / 32768f
                                }
                                pcmOrigen[totalOrigen++] = suma / canalesOrigen
                                trama++
                            }
                        }
                        codec.releaseOutputBuffer(salida, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            salidaTerminada = true
                        }
                    }
                    salida == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val formatoSalida = codec.outputFormat
                        rateOrigen = formatoSalida.entero(
                            MediaFormat.KEY_SAMPLE_RATE, rateOrigen
                        ).coerceIn(8000, 96000)
                        canalesOrigen = formatoSalida.entero(
                            MediaFormat.KEY_CHANNEL_COUNT, canalesOrigen
                        ).coerceIn(1, 8)
                    }
                    salida == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        intentosSinAvance++
                        if (intentosSinAvance > 200) break
                    }
                }
            }
            if (totalOrigen == 0) return null
            return remuestrear(pcmOrigen, totalOrigen, rateOrigen, segundosMax)
        } catch (_: Exception) {
            return null
        } finally {
            try {
                codec?.stop()
            } catch (_: Exception) {
            }
            try {
                codec?.release()
            } catch (_: Exception) {
            }
            try {
                extractor?.release()
            } catch (_: Exception) {
            }
        }
    }

    /* Remuestreo lineal a 22050 Hz mono. Si la fuente ya viene a
       22050, solo se recorta. */
    private fun remuestrear(
        pcmOrigen: FloatArray,
        totalOrigen: Int,
        rateOrigen: Int,
        segundosMax: Int
    ): FloatArray {
        val destinoMax = segundosMax * SAMPLE_RATE
        if (rateOrigen == SAMPLE_RATE) {
            return pcmOrigen.copyOf(min(totalOrigen, destinoMax))
        }
        val cantidad = min(
            destinoMax,
            (totalOrigen.toDouble() * SAMPLE_RATE / rateOrigen).toInt()
        )
        if (cantidad <= 0) return FloatArray(0)
        val destino = FloatArray(cantidad)
        for (i in destino.indices) {
            val pos = i.toDouble() * rateOrigen / SAMPLE_RATE
            val idx = pos.toInt().coerceAtMost(totalOrigen - 1)
            val frac = pos - idx
            val a = pcmOrigen[idx]
            val b = pcmOrigen[(idx + 1).coerceAtMost(totalOrigen - 1)]
            destino[i] = (a + (b - a) * frac).toFloat()
        }
        return destino
    }

    private fun MediaFormat.entero(clave: String, defecto: Int): Int =
        if (containsKey(clave)) getInteger(clave) else defecto
}
