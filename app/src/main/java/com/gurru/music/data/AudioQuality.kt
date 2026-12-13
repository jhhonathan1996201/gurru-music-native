package com.gurru.music.data

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import androidx.media3.common.C
import java.util.Locale

enum class AudioQualityTier(val label: String) {
    HI_RES("Hi-Res Lossless"),
    LOSSLESS("Lossless"),
    HIGH("Alta calidad"),
    STANDARD("Estándar")
}

data class AudioStreamInfo(
    val codecLabel: String,
    val sampleRateHz: Int = 0,
    val bitDepth: Int = 0,
    val bitrateKbps: Int = 0,
    val channelCount: Int = 0,
    val isLossless: Boolean = false,
    val tier: AudioQualityTier = AudioQualityTier.STANDARD
) {
    val isHiRes: Boolean
        get() = tier == AudioQualityTier.HI_RES

    fun shortBadge(): String = when {
        isHiRes -> "HI-RES"
        isLossless -> codecLabel.ifBlank { "LOSSLESS" }
        else -> codecLabel
    }

    fun detailedSpec(): String {
        val parts = mutableListOf<String>()
        if (codecLabel.isNotBlank()) parts += codecLabel
        if (bitDepth > 0 && isLossless) {
            parts += "$bitDepth-bit"
        } else if (bitrateKbps > 0) {
            parts += "$bitrateKbps kbps"
        }
        val formattedRate = AudioQualityDetector.formatSampleRate(sampleRateHz)
        if (formattedRate.isNotEmpty()) {
            parts += formattedRate
        }
        return if (parts.isEmpty()) "Audio" else parts.joinToString(" · ")
    }
}

/* Detecta el formato real, frecuencia de muestreo y profundidad de bits de
   archivos FLAC/WAV/ALAC/MP3/OPUS y combina los metadatos de archivo con la
   telemetría activa de ExoPlayer. */
object AudioQualityDetector {

    private val LOSSLESS_CODECS = setOf(
        "FLAC", "ALAC", "WAV", "AIFF", "DSD", "WV", "APE", "PCM"
    )

    fun codecFromMimeOrExtension(mimeType: String?, fileNameOrPath: String?): String {
        val mime = mimeType?.trim()?.lowercase(Locale.US).orEmpty()
        val ext = fileNameOrPath
            ?.substringAfterLast('.', "")
            ?.substringBefore('?')
            ?.trim()
            ?.lowercase(Locale.US)
            .orEmpty()

        return when {
            "flac" in mime || ext == "flac" -> "FLAC"
            "alac" in mime || ext == "alac" -> "ALAC"
            "wav" in mime || "x-wav" in mime || "wave" in mime || ext == "wav" -> "WAV"
            "aiff" in mime || "aif" in mime || ext == "aiff" || ext == "aif" -> "AIFF"
            "dsd" in mime || "dsf" in mime || ext == "dsf" || ext == "dff" -> "DSD"
            "wavpack" in mime || ext == "wv" -> "WV"
            "ape" in mime || "monkeys-audio" in mime || ext == "ape" -> "APE"
            "opus" in mime || ext == "opus" -> "OPUS"
            "vorbis" in mime || "ogg" in mime || ext == "ogg" -> "OGG"
            "mpeg" in mime || "mp3" in mime || ext == "mp3" -> "MP3"
            "mp4a" in mime || "aac" in mime || "mp4" in mime || ext == "m4a" || ext == "aac" -> "AAC"
            "webm" in mime -> "OPUS"
            mime.startsWith("audio/raw") || mime.startsWith("audio/pcm") -> "PCM"
            ext.isNotBlank() && ext.length <= 5 -> ext.uppercase(Locale.US)
            else -> ""
        }
    }

    fun isLosslessCodec(codec: String): Boolean =
        codec.trim().uppercase(Locale.US) in LOSSLESS_CODECS

    fun formatSampleRate(hz: Int): String {
        if (hz <= 0) return ""
        val khz = hz / 1000.0
        return if (hz % 1000 == 0) {
            "${hz / 1000} kHz"
        } else {
            val formatted = String.format(Locale.US, "%.1f", khz)
            "$formatted kHz"
        }
    }

    fun bitDepthFromPcmEncoding(pcmEncoding: Int): Int = when (pcmEncoding) {
        C.ENCODING_PCM_8BIT -> 8
        C.ENCODING_PCM_16BIT -> 16
        C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> 24
        C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN, C.ENCODING_PCM_FLOAT -> 32
        else -> 0
    }

    fun classifyTier(
        isLossless: Boolean,
        sampleRateHz: Int,
        bitDepth: Int,
        bitrateKbps: Int,
        codec: String
    ): AudioQualityTier {
        if (isLossless) {
            val normalizedCodec = codec.trim().uppercase(Locale.US)
            return if (sampleRateHz > 48_000 || bitDepth > 16 || normalizedCodec == "DSD") {
                AudioQualityTier.HI_RES
            } else {
                AudioQualityTier.LOSSLESS
            }
        }
        val normalizedCodec = codec.trim().uppercase(Locale.US)
        return if (bitrateKbps >= 256 || (normalizedCodec == "OPUS" && bitrateKbps >= 160)) {
            AudioQualityTier.HIGH
        } else {
            AudioQualityTier.STANDARD
        }
    }

    fun parseFlacStreamInfo(headerBytes: ByteArray): Pair<Int, Int>? {
        if (headerBytes.size < 42) return null
        if (headerBytes[0] != 'f'.code.toByte() ||
            headerBytes[1] != 'L'.code.toByte() ||
            headerBytes[2] != 'a'.code.toByte() ||
            headerBytes[3] != 'C'.code.toByte()
        ) {
            return null
        }
        val blockType = headerBytes[4].toInt() and 0x7F
        if (blockType != 0) return null
        val blockLen = ((headerBytes[5].toInt() and 0xFF) shl 16) or
            ((headerBytes[6].toInt() and 0xFF) shl 8) or
            (headerBytes[7].toInt() and 0xFF)
        if (blockLen < 34) return null

        val b18 = headerBytes[18].toInt() and 0xFF
        val b19 = headerBytes[19].toInt() and 0xFF
        val b20 = headerBytes[20].toInt() and 0xFF
        val b21 = headerBytes[21].toInt() and 0xFF

        val sampleRate = (b18 shl 12) or (b19 shl 4) or (b20 ushr 4)
        val bitsPerSample = (((b20 and 0x01) shl 4) or ((b21 and 0xF0) ushr 4)) + 1

        if (sampleRate !in 8_000..768_000 || bitsPerSample !in 8..32) return null
        return sampleRate to bitsPerSample
    }

    fun parseWavFormatInfo(headerBytes: ByteArray): Pair<Int, Int>? {
        if (headerBytes.size < 36) return null
        if (headerBytes[0] != 'R'.code.toByte() ||
            headerBytes[1] != 'I'.code.toByte() ||
            headerBytes[2] != 'F'.code.toByte() ||
            headerBytes[3] != 'F'.code.toByte()
        ) {
            return null
        }
        if (headerBytes[8] != 'W'.code.toByte() ||
            headerBytes[9] != 'A'.code.toByte() ||
            headerBytes[10] != 'V'.code.toByte() ||
            headerBytes[11] != 'E'.code.toByte()
        ) {
            return null
        }

        var offset = 12
        while (offset + 8 <= headerBytes.size) {
            val isFmt = headerBytes[offset] == 'f'.code.toByte() &&
                headerBytes[offset + 1] == 'm'.code.toByte() &&
                headerBytes[offset + 2] == 't'.code.toByte() &&
                headerBytes[offset + 3] == ' '.code.toByte()

            val chunkSizeUnsigned = ((headerBytes[offset + 4].toLong() and 0xFFL)) or
                ((headerBytes[offset + 5].toLong() and 0xFFL) shl 8) or
                ((headerBytes[offset + 6].toLong() and 0xFFL) shl 16) or
                ((headerBytes[offset + 7].toLong() and 0xFFL) shl 24)

            if (isFmt) {
                if (chunkSizeUnsigned < 16L || offset + 8 + 16 > headerBytes.size) return null
                val dataStart = offset + 8
                val sampleRateUnsigned = ((headerBytes[dataStart + 4].toLong() and 0xFFL)) or
                    ((headerBytes[dataStart + 5].toLong() and 0xFFL) shl 8) or
                    ((headerBytes[dataStart + 6].toLong() and 0xFFL) shl 16) or
                    ((headerBytes[dataStart + 7].toLong() and 0xFFL) shl 24)
                val bitsPerSample = (headerBytes[dataStart + 14].toInt() and 0xFF) or
                    ((headerBytes[dataStart + 15].toInt() and 0xFF) shl 8)

                if (sampleRateUnsigned !in 8_000L..768_000L || bitsPerSample !in 8..32) {
                    return null
                }
                return sampleRateUnsigned.toInt() to bitsPerSample
            }

            if (chunkSizeUnsigned < 0L || chunkSizeUnsigned > Int.MAX_VALUE - 16) return null
            val padded = chunkSizeUnsigned.toInt() + (chunkSizeUnsigned.toInt() and 1)
            val nextOffset = offset + 8 + padded
            if (nextOffset <= offset) return null
            offset = nextOffset
        }
        return null
    }

    fun fromTrack(track: Track): AudioStreamInfo? {
        val codec = track.audioFormat.trim().uppercase(Locale.US)
        if (codec.isBlank() && track.sampleRateHz <= 0 && track.bitDepth <= 0 && track.bitrateKbps <= 0) {
            return null
        }
        val lossless = isLosslessCodec(codec)
        val tier = classifyTier(
            isLossless = lossless,
            sampleRateHz = track.sampleRateHz,
            bitDepth = track.bitDepth,
            bitrateKbps = track.bitrateKbps,
            codec = codec
        )
        return AudioStreamInfo(
            codecLabel = codec,
            sampleRateHz = track.sampleRateHz,
            bitDepth = track.bitDepth,
            bitrateKbps = track.bitrateKbps,
            channelCount = 0,
            isLossless = lossless,
            tier = tier
        )
    }

    fun mergeTrackAndRuntimeFormat(
        track: Track?,
        runtimeCodec: String,
        runtimeSampleRateHz: Int,
        runtimeBitDepth: Int,
        runtimeBitrateKbps: Int,
        runtimeChannels: Int
    ): AudioStreamInfo {
        val trackCodec = track?.audioFormat?.trim()?.uppercase(Locale.US).orEmpty()
        val cleanedRuntimeCodec = runtimeCodec.trim().uppercase(Locale.US)
        val effectiveCodec = when {
            trackCodec.isNotBlank() && isLosslessCodec(trackCodec) -> trackCodec
            cleanedRuntimeCodec.isNotBlank() && cleanedRuntimeCodec != "PCM" -> cleanedRuntimeCodec
            trackCodec.isNotBlank() -> trackCodec
            else -> cleanedRuntimeCodec
        }

        val lossless = isLosslessCodec(effectiveCodec)
        val sampleRate = when {
            runtimeSampleRateHz > 0 -> runtimeSampleRateHz
            (track?.sampleRateHz ?: 0) > 0 -> track!!.sampleRateHz
            else -> 0
        }

        val trackBitDepth = track?.bitDepth ?: 0
        val effectiveBitDepth = when {
            lossless && trackBitDepth > 0 && (runtimeBitDepth == 32 || runtimeBitDepth <= 0) -> trackBitDepth
            runtimeBitDepth > 0 -> runtimeBitDepth
            trackBitDepth > 0 -> trackBitDepth
            else -> 0
        }

        val effectiveBitrate = when {
            runtimeBitrateKbps > 0 -> runtimeBitrateKbps
            (track?.bitrateKbps ?: 0) > 0 -> track!!.bitrateKbps
            else -> 0
        }

        val tier = classifyTier(
            isLossless = lossless,
            sampleRateHz = sampleRate,
            bitDepth = effectiveBitDepth,
            bitrateKbps = effectiveBitrate,
            codec = effectiveCodec
        )

        return AudioStreamInfo(
            codecLabel = effectiveCodec,
            sampleRateHz = sampleRate,
            bitDepth = effectiveBitDepth,
            bitrateKbps = effectiveBitrate,
            channelCount = runtimeChannels.coerceAtLeast(0),
            isLossless = lossless,
            tier = tier
        )
    }

    fun detectActiveAudioOutputLabel(context: Context): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            return "Salida estándar del sistema"
        }
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return "Altavoz del dispositivo"
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val types = outputs.map { it.type }.toSet()

        return when {
            AudioDeviceInfo.TYPE_USB_DEVICE in types ||
                AudioDeviceInfo.TYPE_USB_HEADSET in types ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && AudioDeviceInfo.TYPE_USB_ACCESSORY in types) ->
                "DAC / Audio USB"
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES in types ||
                AudioDeviceInfo.TYPE_WIRED_HEADSET in types ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && AudioDeviceInfo.TYPE_LINE_ANALOG in types) ->
                "Audífonos cableados"
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP in types ||
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO in types ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && AudioDeviceInfo.TYPE_BLE_HEADSET in types) ->
                "Bluetooth"
            else -> "Altavoz del dispositivo"
        }
    }
}
