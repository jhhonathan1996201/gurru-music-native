package com.gurru.music.data

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class MetadataRepairProgress(
    val running: Boolean = false,
    val total: Int = 0,
    val done: Int = 0,
    val updated: Int = 0,
    val skipped: Int = 0,
    val failed: Int = 0,
    val currentTitle: String = "",
    val pendingPermissionUris: List<Uri> = emptyList(),
    val summaryMessage: String? = null
)

data class RepairCandidate(
    val key: String,
    val title: String,
    val artist: String,
    val album: String,
    val videoId: String? = null,
    val thumbnailUrl: String? = null,
    val contentUri: Uri? = null,
    val filePath: String? = null,
    val mimeOrExt: String = "m4a",
    val localTrackId: String? = null,
    val hasCover: Boolean = false
)

sealed class RepairOutcome {
    data class Updated(
        val title: String,
        val artist: String,
        val album: String,
        val thumbnailUrl: String?
    ) : RepairOutcome()

    data class NeedsWritePermission(val uri: Uri) : RepairOutcome()
    object Failed : RepairOutcome()
}

/* Repara metadatos reales (título, artista, álbum y portada HD) en canciones
   ya descargadas o locales (.m4a y .mp3) usando YouTube Music + iTunes. */
object AudioMetadataRepairer {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _progress = MutableStateFlow(MetadataRepairProgress())
    val progress: StateFlow<MetadataRepairProgress> = _progress.asStateFlow()

    private var pendingCandidates: List<RepairCandidate> = emptyList()

    private val GENERIC_ALBUMS = setOf("", "gurru music", "music", "musica", "música", "download", "downloads", "desconocido", "<unknown>")
    private val GENERIC_ARTISTS = setOf("", "artista desconocido", "desconocido", "<unknown>", "unknown artist", "unknown")

    fun repairedCoverFile(context: Context, localTrackId: String): File {
        val safeId = localTrackId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val dir = File(context.applicationContext.filesDir, "repaired_covers")
        return File(dir, "$safeId.jpg")
    }

    internal fun needsMetadataRepair(album: String, artist: String, hasCover: Boolean): Boolean {
        if (!hasCover) return true
        if (album.trim().lowercase() in GENERIC_ALBUMS) return true
        if (artist.trim().lowercase() in GENERIC_ARTISTS) return true
        return false
    }

    internal fun parseArtistAndTitleFromFileName(rawTitle: String, rawArtist: String): Pair<String, String> {
        var cleanTitle = rawTitle
            .replace(Regex("\\.(m4a|mp3|mp4|aac|opus|ogg|wav|flac)$", RegexOption.IGNORE_CASE), "")
            .replace(
                Regex("\\s*[(\\[]\\s*(official\\s*(music\\s*)?(video|audio|lyric\\s*video)|letra|audio|video\\s*oficial|hd|4k)\\s*[)\\]]", RegexOption.IGNORE_CASE),
                ""
            )
            .trim()
        var cleanArtist = rawArtist.trim()
        if (cleanArtist.lowercase() in GENERIC_ARTISTS && cleanTitle.contains(" - ")) {
            val parts = cleanTitle.split(" - ", limit = 2)
            val parsedArtist = parts[0].trim()
            val parsedTitle = parts[1].trim()
            if (parsedArtist.isNotBlank() && parsedTitle.isNotBlank()) {
                cleanArtist = parsedArtist
                cleanTitle = parsedTitle
            }
        }
        return cleanArtist to cleanTitle
    }

    fun clearSummary() {
        _progress.value = _progress.value.copy(summaryMessage = null, pendingPermissionUris = emptyList())
    }

    fun startRepairBatch(
        context: Context,
        candidates: List<RepairCandidate>,
        onlyMissing: Boolean = false,
        onCandidateUpdated: (RepairCandidate, RepairOutcome.Updated) -> Unit = { _, _ -> },
        onFinished: () -> Unit = {}
    ) {
        if (_progress.value.running) return
        val appCtx = context.applicationContext
        val filtered = if (onlyMissing) {
            candidates.filter { needsMetadataRepair(it.album, it.artist, it.hasCover) }
        } else {
            candidates
        }

        if (filtered.isEmpty()) {
            _progress.value = MetadataRepairProgress(
                running = false,
                total = 0,
                done = 0,
                skipped = candidates.size,
                summaryMessage = "Todas las canciones seleccionadas ya tienen sus metadatos y carátula completos."
            )
            return
        }

        scope.launch {
            runBatchInternal(appCtx, filtered, onCandidateUpdated, onFinished)
        }
    }

    fun retryPendingPermissions(
        context: Context,
        onCandidateUpdated: (RepairCandidate, RepairOutcome.Updated) -> Unit = { _, _ -> },
        onFinished: () -> Unit = {}
    ) {
        if (_progress.value.running || pendingCandidates.isEmpty()) return
        val toRetry = pendingCandidates
        pendingCandidates = emptyList()
        scope.launch {
            runBatchInternal(context.applicationContext, toRetry, onCandidateUpdated, onFinished)
        }
    }

    private suspend fun runBatchInternal(
        appCtx: Context,
        items: List<RepairCandidate>,
        onCandidateUpdated: (RepairCandidate, RepairOutcome.Updated) -> Unit,
        onFinished: () -> Unit
    ) {
        _progress.value = MetadataRepairProgress(
            running = true,
            total = items.size,
            done = 0,
            currentTitle = items.firstOrNull()?.title.orEmpty()
        )
        var updatedCount = 0
        var failedCount = 0
        val needPerm = mutableListOf<RepairCandidate>()
        val needPermUris = mutableListOf<Uri>()

        for ((idx, candidate) in items.withIndex()) {
            _progress.value = _progress.value.copy(
                done = idx,
                updated = updatedCount,
                failed = failedCount,
                currentTitle = candidate.title
            )
            when (val res = repairTrackFile(appCtx, candidate)) {
                is RepairOutcome.Updated -> {
                    updatedCount++
                    onCandidateUpdated(candidate, res)
                }
                is RepairOutcome.NeedsWritePermission -> {
                    needPerm.add(candidate)
                    needPermUris.add(res.uri)
                }
                RepairOutcome.Failed -> failedCount++
            }
        }

        pendingCandidates = needPerm
        val summary = buildString {
            append("Listo: $updatedCount canciones actualizadas")
            if (needPermUris.isNotEmpty()) {
                append(", ${needPermUris.size} requieren permiso de escritura")
            }
            if (failedCount > 0) {
                append(", $failedCount sin cambios")
            }
            append(".")
        }

        _progress.value = MetadataRepairProgress(
            running = false,
            total = items.size,
            done = items.size,
            updated = updatedCount,
            failed = failedCount,
            currentTitle = "",
            pendingPermissionUris = needPermUris,
            summaryMessage = summary
        )
        onFinished()
    }

    suspend fun repairTrackFile(context: Context, candidate: RepairCandidate): RepairOutcome {
        val (parsedArtist, parsedTitle) = parseArtistAndTitleFromFileName(candidate.title, candidate.artist)
        val searchTitle = parsedTitle.ifBlank { candidate.title }
        val searchArtist = if (parsedArtist.lowercase() in GENERIC_ARTISTS) "" else parsedArtist

        val resolvedMeta = YoutubeRepository.resolveTrackMetadata(
            videoId = candidate.videoId.orEmpty(),
            title = searchTitle,
            artist = searchArtist
        )

        val finalTitle = resolvedMeta?.title?.takeIf { it.isNotBlank() } ?: searchTitle
        val finalArtist = resolvedMeta?.artist?.takeIf {
            it.isNotBlank() && it.lowercase() !in GENERIC_ARTISTS
        } ?: searchArtist.ifBlank { candidate.artist }
        val finalAlbum = resolvedMeta?.album?.takeIf { it.isNotBlank() }
            ?: candidate.album.takeIf { it.lowercase() !in GENERIC_ALBUMS }
            ?: "Gurru Music"

        val coverUrl = resolvedMeta?.thumbnailUrl?.takeIf { it.isNotBlank() }
            ?: candidate.thumbnailUrl?.takeIf { it.isNotBlank() }
            ?: candidate.videoId?.takeIf { it.isNotBlank() }?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }

        val coverBytes = downloadCoverBytes(coverUrl)

        val workDir = File(context.cacheDir, "metadata_repair_tmp").apply { mkdirs() }
        val ext = resolveExtension(candidate)
        val inputFile = File(workDir, "in_${System.nanoTime()}.$ext")
        val outputFile = File(workDir, "out_${System.nanoTime()}.$ext")

        return try {
            val copied = copySourceToTemp(context, candidate, inputFile)
            if (!copied || !inputFile.exists() || inputFile.length() < 16L) {
                return RepairOutcome.Failed
            }

            val tagged = when (ext.lowercase()) {
                "mp3" -> Mp3MetadataTagger.writeTags(
                    inputFile = inputFile,
                    outputFile = outputFile,
                    title = finalTitle,
                    artist = finalArtist,
                    album = finalAlbum,
                    coverBytes = coverBytes
                )
                "m4a", "mp4", "aac" -> Mp4MetadataTagger.writeTags(
                    inputFile = inputFile,
                    outputFile = outputFile,
                    title = finalTitle,
                    artist = finalArtist,
                    album = finalAlbum,
                    coverBytes = coverBytes
                )
                else -> false
            }

            if (tagged && outputFile.exists() && outputFile.length() > 0L) {
                val writeResult = writeBackToDestination(context, candidate, outputFile, finalTitle, finalArtist, finalAlbum)
                if (writeResult is RepairOutcome.NeedsWritePermission) {
                    return writeResult
                }
                if (writeResult == RepairOutcome.Failed) {
                    return RepairOutcome.Failed
                }
            } else if (candidate.contentUri != null) {
                // Para otros formatos (ogg/opus/flac), actualizar al menos metadatos en MediaStore
                val updatedStore = updateMediaStoreTextOnly(context, candidate.contentUri, finalTitle, finalArtist, finalAlbum)
                if (updatedStore is RepairOutcome.NeedsWritePermission) return updatedStore
                if (updatedStore == RepairOutcome.Failed && coverBytes == null) return RepairOutcome.Failed
            } else {
                return RepairOutcome.Failed
            }

            // Guardar caché local de carátula para actualización instantánea en Biblioteca
            val localId = candidate.localTrackId ?: resolveMediaStoreTrackId(context, candidate.contentUri)
            if (localId != null && coverBytes != null && coverBytes.isNotEmpty()) {
                runCatching {
                    val f = repairedCoverFile(context, localId)
                    f.parentFile?.mkdirs()
                    f.writeBytes(coverBytes)
                }
            }

            RepairOutcome.Updated(
                title = finalTitle,
                artist = finalArtist,
                album = finalAlbum,
                thumbnailUrl = coverUrl
            )
        } catch (_: Exception) {
            RepairOutcome.Failed
        } finally {
            runCatching { inputFile.delete() }
            runCatching { outputFile.delete() }
        }
    }

    private fun resolveExtension(candidate: RepairCandidate): String {
        val fromPath = candidate.filePath?.substringAfterLast('.', "")?.lowercase().orEmpty()
        if (fromPath in listOf("m4a", "mp4", "mp3", "aac")) return fromPath
        val fromMime = candidate.mimeOrExt.lowercase()
        return when {
            fromMime.contains("mpeg") || fromMime == "mp3" -> "mp3"
            fromMime.contains("mp4") || fromMime.contains("m4a") || fromMime == "aac" -> "m4a"
            else -> "m4a"
        }
    }

    private fun copySourceToTemp(context: Context, candidate: RepairCandidate, dest: File): Boolean {
        val uri = candidate.contentUri
        if (uri != null && uri.scheme == "content") {
            return try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    dest.outputStream().use { out ->
                        input.copyTo(out)
                    }
                    true
                } ?: false
            } catch (_: Exception) {
                false
            }
        }
        val path = candidate.filePath ?: uri?.path
        if (!path.isNullOrBlank()) {
            val src = File(path)
            if (src.exists() && src.canRead()) {
                src.copyTo(dest, overwrite = true)
                return true
            }
        }
        return false
    }

    private fun writeBackToDestination(
        context: Context,
        candidate: RepairCandidate,
        taggedFile: File,
        title: String,
        artist: String,
        album: String
    ): RepairOutcome {
        val uri = candidate.contentUri
        if (uri != null && uri.scheme == "content") {
            return try {
                val out = context.contentResolver.openOutputStream(uri, "wt")
                    ?: return RepairOutcome.Failed
                out.use { stream ->
                    taggedFile.inputStream().use { input -> input.copyTo(stream) }
                    stream.flush()
                }
                val values = ContentValues().apply {
                    put(MediaStore.Audio.Media.TITLE, title)
                    put(MediaStore.Audio.Media.ARTIST, artist)
                    put(MediaStore.Audio.Media.ALBUM, album)
                }
                runCatching { context.contentResolver.update(uri, values, null, null) }
                RepairOutcome.Updated(title, artist, album, candidate.thumbnailUrl)
            } catch (_: SecurityException) {
                RepairOutcome.NeedsWritePermission(uri)
            } catch (_: Exception) {
                RepairOutcome.Failed
            }
        }

        val path = candidate.filePath ?: uri?.path
        if (!path.isNullOrBlank()) {
            return try {
                val target = File(path)
                taggedFile.copyTo(target, overwrite = true)
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(target.absolutePath),
                    null,
                    null
                )
                RepairOutcome.Updated(title, artist, album, candidate.thumbnailUrl)
            } catch (_: SecurityException) {
                if (uri != null) RepairOutcome.NeedsWritePermission(uri) else RepairOutcome.Failed
            } catch (_: Exception) {
                RepairOutcome.Failed
            }
        }
        return RepairOutcome.Failed
    }

    private fun updateMediaStoreTextOnly(
        context: Context,
        uri: Uri,
        title: String,
        artist: String,
        album: String
    ): RepairOutcome {
        return try {
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.TITLE, title)
                put(MediaStore.Audio.Media.ARTIST, artist)
                put(MediaStore.Audio.Media.ALBUM, album)
            }
            val rows = context.contentResolver.update(uri, values, null, null)
            if (rows > 0) RepairOutcome.Updated(title, artist, album, null) else RepairOutcome.Failed
        } catch (_: SecurityException) {
            RepairOutcome.NeedsWritePermission(uri)
        } catch (_: Exception) {
            RepairOutcome.Failed
        }
    }

    private fun resolveMediaStoreTrackId(context: Context, uri: Uri?): String? {
        if (uri == null || uri.scheme != "content") return null
        return runCatching {
            val id = ContentUris.parseId(uri)
            if (id > 0L) "local-$id" else null
        }.getOrNull()
    }

    /* Descubre todos los archivos dentro de Music/Gurru Music (aunque vengan de
       versiones o instalaciones anteriores que ya no estén en DataStore). */
    fun discoverGurruFolderCandidates(context: Context): List<RepairCandidate> {
        val out = mutableListOf<RepairCandidate>()
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.MIME_TYPE
        )
        val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?"
        } else {
            "${MediaStore.Audio.Media.DATA} LIKE ?"
        }
        val arg = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "%${Environment.DIRECTORY_MUSIC}/Gurru Music%"
        } else {
            "%/Gurru Music/%"
        }

        runCatching {
            context.contentResolver.query(
                collection,
                projection,
                selection,
                arrayOf(arg),
                null
            )?.use { c ->
                val iId = c.getColumnIndex(MediaStore.Audio.Media._ID)
                val iTitle = c.getColumnIndex(MediaStore.Audio.Media.TITLE)
                val iArtist = c.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                val iAlbum = c.getColumnIndex(MediaStore.Audio.Media.ALBUM)
                val iAlbumId = c.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID)
                val iName = c.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                val iData = c.getColumnIndex(MediaStore.Audio.Media.DATA)
                val iMime = c.getColumnIndex(MediaStore.Audio.Media.MIME_TYPE)

                while (c.moveToNext()) {
                    val id = if (iId >= 0) c.getLong(iId) else -1L
                    if (id <= 0L) continue
                    val localId = "local-$id"
                    val uri = ContentUris.withAppendedId(collection, id)
                    val displayName = if (iName >= 0) c.getString(iName).orEmpty() else ""
                    val rawTitle = if (iTitle >= 0) c.getString(iTitle).orEmpty() else ""
                    val title = rawTitle.ifBlank { displayName }
                    val artist = if (iArtist >= 0) c.getString(iArtist).orEmpty() else ""
                    val album = if (iAlbum >= 0) c.getString(iAlbum).orEmpty() else ""
                    val albumId = if (iAlbumId >= 0) c.getLong(iAlbumId) else -1L
                    val path = if (iData >= 0) c.getString(iData) else null
                    val mime = if (iMime >= 0) c.getString(iMime).orEmpty() else "audio/mp4"
                    val repairedFile = repairedCoverFile(context, localId)
                    val hasCover = (repairedFile.exists() && repairedFile.length() > 0L) || albumId > 0L

                    out.add(
                        RepairCandidate(
                            key = localId,
                            title = title,
                            artist = artist,
                            album = album,
                            contentUri = uri,
                            filePath = path,
                            mimeOrExt = displayName.substringAfterLast('.', mime),
                            localTrackId = localId,
                            hasCover = hasCover
                        )
                    )
                }
            }
        }
        return out
    }

    private fun downloadCoverBytes(thumbnailUrl: String?): ByteArray? {
        if (thumbnailUrl.isNullOrBlank()) return null
        return try {
            val conn = URL(thumbnailUrl).openConnection() as HttpURLConnection
            conn.connectTimeout = 8_000
            conn.readTimeout = 8_000
            conn.setRequestProperty("User-Agent", "GurruMusic/1.0 (Android)")
            conn.instanceFollowRedirects = true
            try {
                if (conn.responseCode !in 200..299) return null
                conn.inputStream.use { it.readBytes() }.takeIf { it.isNotEmpty() }
            } finally {
                conn.disconnect()
            }
        } catch (_: Exception) {
            null
        }
    }
}
