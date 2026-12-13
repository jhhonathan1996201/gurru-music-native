package com.gurru.music.data

/* Canción de la biblioteca.
   LOCAL  → música del teléfono (Fase 1, incluyendo FLAC / WAV / ALAC / Hi-Res).
   YOUTUBE → stream de YouTube (Fase 3). */
enum class TrackOrigin { LOCAL, YOUTUBE }

data class Track(
    val id: String,            // "local-<MediaStore id>" | "youtube-<videoId>"
    val title: String,
    val artist: String,
    val album: String,
    val durationSec: Double,   // segundos
    val artUri: String?,       // content://...albumart/<id> (local) | thumbnail HTTPS (youtube)
    val audioUri: String,      // content:// URI del archivo (local) | URL del stream (youtube)
    val folder: String,        // carpeta del archivo (local) | "" (youtube)
    val origin: TrackOrigin = TrackOrigin.LOCAL,
    val youtubeId: String? = null, // ID del video; solo cuando origin == YOUTUBE
    val dateAddedSec: Long = 0L,   // fecha de agregado/modificado (MediaStore) para ordenar por recientes
    val audioFormat: String = "",  // "FLAC", "WAV", "ALAC", "MP3", "AAC", etc.
    val sampleRateHz: Int = 0,     // p.ej. 44100, 48000, 96000, 192000
    val bitDepth: Int = 0,         // p.ej. 16, 24, 32
    val bitrateKbps: Int = 0       // bitrate reportado por MediaStore o runtime
) {
    val isLossless: Boolean
        get() = AudioQualityDetector.isLosslessCodec(audioFormat)

    val isHiRes: Boolean
        get() = AudioQualityDetector.classifyTier(
            isLossless = isLossless,
            sampleRateHz = sampleRateHz,
            bitDepth = bitDepth,
            bitrateKbps = bitrateKbps,
            codec = audioFormat
        ) == AudioQualityTier.HI_RES

    val qualityBadge: String
        get() = when {
            isHiRes -> "HI-RES"
            isLossless -> audioFormat
            else -> ""
        }
}
