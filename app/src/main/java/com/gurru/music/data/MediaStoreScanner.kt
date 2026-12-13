package com.gurru.music.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/* Escaneo de la música del teléfono (MediaStore). Incluyendo formatos
   sin pérdida y Hi-Res (.flac, .wav, .alac, .aiff) con lectura rápida
   de cabecera para conocer bitDepth y sampleRate reales. */
class MediaStoreScanner(private val context: Context) {

    /** Permiso de lectura de audio según la versión de Android. */
    fun requiredPermission(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            Manifest.permission.READ_MEDIA_AUDIO
        else
            Manifest.permission.READ_EXTERNAL_STORAGE

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, requiredPermission()) ==
            PackageManager.PERMISSION_GRANTED

    suspend fun scan(): List<Track> = withContext(Dispatchers.IO) {
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projectionList = mutableListOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.DATE_MODIFIED,
            MediaStore.Audio.Media.MIME_TYPE
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            projectionList += MediaStore.Audio.Media.BITRATE
        }
        val projection = projectionList.toTypedArray()

        /* Música marcada como tal, audios largos (>= 60 s) o archivos sin pérdida
           (.flac, .wav, .aiff, .alac) aunque Android no les ponga IS_MUSIC. */
        val selection = MediaStore.Audio.Media.IS_MUSIC + " != 0 OR " +
            MediaStore.Audio.Media.DURATION + " >= 60000 OR " +
            MediaStore.Audio.Media.MIME_TYPE + " LIKE '%flac%' OR " +
            MediaStore.Audio.Media.MIME_TYPE + " LIKE '%wav%' OR " +
            MediaStore.Audio.Media.MIME_TYPE + " LIKE '%aiff%' OR " +
            MediaStore.Audio.Media.MIME_TYPE + " LIKE '%alac%'"

        val songs = ArrayList<Track>()
        val cursor = context.contentResolver.query(
            collection, projection, selection, null,
            MediaStore.Audio.Media.TITLE + " ASC"
        )
        cursor?.use {
            val iId = it.getColumnIndex(MediaStore.Audio.Media._ID)
            val iTitle = it.getColumnIndex(MediaStore.Audio.Media.TITLE)
            val iArtist = it.getColumnIndex(MediaStore.Audio.Media.ARTIST)
            val iAlbum = it.getColumnIndex(MediaStore.Audio.Media.ALBUM)
            val iAlbumId = it.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID)
            val iDur = it.getColumnIndex(MediaStore.Audio.Media.DURATION)
            val iName = it.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
            val iPath = it.getColumnIndex(MediaStore.Audio.Media.DATA)
            val iDateAdded = it.getColumnIndex(MediaStore.Audio.Media.DATE_ADDED)
            val iDateModified = it.getColumnIndex(MediaStore.Audio.Media.DATE_MODIFIED)
            val iMimeType = it.getColumnIndex(MediaStore.Audio.Media.MIME_TYPE)
            val iBitrate = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                it.getColumnIndex(MediaStore.Audio.Media.BITRATE)
            } else {
                -1
            }

            while (it.moveToNext()) {
                val id = if (iId >= 0) it.getLong(iId) else -1L
                if (id < 0) continue
                var title = if (iTitle >= 0) it.getString(iTitle) else null
                val name = if (iName >= 0) it.getString(iName) else null
                /* Fuera los audios de WhatsApp: sus archivos empiezan
                   con "aud" (AUD-...opus) o "ptt" y viven en la carpeta
                   de WhatsApp. No son música aunque duren más de un
                   minuto. */
                val path = if (iPath >= 0) it.getString(iPath) else null
                val nameLow = name?.lowercase() ?: ""
                val pathLow = path?.lowercase() ?: ""
                if (nameLow.startsWith("aud") || nameLow.startsWith("ptt") ||
                    pathLow.contains("whatsapp")
                ) continue
                if (title.isNullOrBlank()) {
                    title = name?.replace(Regex("\\.[^.]+$"), "") ?: "Canción"
                }
                var artist = if (iArtist >= 0) it.getString(iArtist) else null
                if (artist.isNullOrBlank() || artist == "<unknown>") {
                    artist = "Artista desconocido"
                }
                /* Carpeta: el nombre de la carpeta que contiene el
                   archivo (ej. "Espinoza Paz", "Music", "Download").
                   Sin ruta, "Música". */
                var folder = "Música"
                if (path != null) {
                    val lastSlash = path.lastIndexOf('/')
                    if (lastSlash > 0) {
                        val parent = path.substring(0, lastSlash)
                        val prevSlash = parent.lastIndexOf('/')
                        folder = if (prevSlash >= 0) parent.substring(prevSlash + 1) else parent
                        if (folder.isEmpty()) folder = "Música"
                    }
                }
                val album = if (iAlbum >= 0) it.getString(iAlbum) ?: "" else ""
                val albumId = if (iAlbumId >= 0) it.getLong(iAlbumId) else -1L
                val durMs = if (iDur >= 0) it.getLong(iDur) else 0L
                val dateAdded = if (iDateAdded >= 0) it.getLong(iDateAdded) else 0L
                val dateModified = if (iDateModified >= 0) it.getLong(iDateModified) else 0L
                val addedSec = maxOf(dateAdded, dateModified)
                val mimeType = if (iMimeType >= 0) it.getString(iMimeType) else null
                val bitrateBps = if (iBitrate >= 0) it.getInt(iBitrate) else 0
                val bitrateKbps = if (bitrateBps > 0) bitrateBps / 1000 else 0

                val audioContentUri = ContentUris.withAppendedId(collection, id)
                val codec = AudioQualityDetector.codecFromMimeOrExtension(mimeType, name ?: path)
                var sampleRateHz = 0
                var bitDepth = 0
                if (codec == "FLAC" || codec == "WAV") {
                    val headerInfo = readLosslessHeader(audioContentUri, codec)
                    if (headerInfo != null) {
                        sampleRateHz = headerInfo.first
                        bitDepth = headerInfo.second
                    }
                }

                val repairedCover = AudioMetadataRepairer.repairedCoverFile(context, "local-$id")
                val artUri = when {
                    repairedCover.exists() && repairedCover.length() > 0L ->
                        "${Uri.fromFile(repairedCover)}?v=${repairedCover.lastModified()}"
                    albumId > 0 ->
                        ContentUris.withAppendedId(
                            Uri.parse("content://media/external/audio/albumart"),
                            albumId
                        ).toString()
                    else -> null
                }
                songs.add(
                    Track(
                        id = "local-$id",
                        title = title,
                        artist = artist,
                        album = album,
                        durationSec = durMs / 1000.0,
                        artUri = artUri,
                        audioUri = audioContentUri.toString(),
                        folder = folder,
                        dateAddedSec = addedSec,
                        audioFormat = codec,
                        sampleRateHz = sampleRateHz,
                        bitDepth = bitDepth,
                        bitrateKbps = bitrateKbps
                    )
                )
            }
        }
        songs
    }

    private fun readLosslessHeader(uri: Uri, codec: String): Pair<Int, Int>? {
        return runCatching {
            val buf = ByteArray(128)
            var totalRead = 0
            context.contentResolver.openInputStream(uri)?.use { stream ->
                while (totalRead < buf.size) {
                    val n = stream.read(buf, totalRead, buf.size - totalRead)
                    if (n <= 0) break
                    totalRead += n
                }
            }
            if (totalRead < 36) return null
            val slice = if (totalRead == buf.size) buf else buf.copyOf(totalRead)
            when (codec) {
                "FLAC" -> AudioQualityDetector.parseFlacStreamInfo(slice)
                "WAV" -> AudioQualityDetector.parseWavFormatInfo(slice)
                else -> null
            }
        }.getOrNull()
    }
}
