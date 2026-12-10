package com.gurru.music.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import com.gurru.music.data.AudioMetadataRepairer
import com.gurru.music.data.DownloadRepository
import com.gurru.music.data.DownloadTask
import com.gurru.music.data.MetadataRepairProgress
import com.gurru.music.data.RepairCandidate
import com.gurru.music.data.Track
import com.gurru.music.data.TrackOrigin
import com.gurru.music.data.YoutubeSearchResult
import com.gurru.music.player.PlayerManager
import kotlinx.coroutines.flow.StateFlow

/* ViewModel de la pestaña de Descargas.
   Maneja el estado de las descargas en curso y completadas,
   la reparación de metadatos/portadas y la reproducción offline. */
class DownloadsViewModel(application: Application) : AndroidViewModel(application) {

    val downloads: StateFlow<List<DownloadTask>> = DownloadRepository.downloads
    val repairProgress: StateFlow<MetadataRepairProgress> = AudioMetadataRepairer.progress

    init {
        DownloadRepository.init(application)
    }

    fun startDownload(result: YoutubeSearchResult) {
        DownloadRepository.startDownload(result)
    }

    fun cancelDownload(videoId: String) {
        DownloadRepository.cancelDownload(videoId)
    }

    fun deleteDownload(videoId: String) {
        DownloadRepository.deleteDownload(videoId)
    }

    fun retryDownload(task: DownloadTask) {
        DownloadRepository.retryDownload(task)
    }

    fun repairAllDownloads(onlyMissing: Boolean = false, onFinished: () -> Unit = {}) {
        DownloadRepository.repairDownloadedTracks(onlyMissing = onlyMissing, onFinished = onFinished)
    }

    fun repairSingleDownload(task: DownloadTask, onFinished: () -> Unit = {}) {
        DownloadRepository.repairSingleDownload(task, onFinished = onFinished)
    }

    fun repairLocalTracks(tracks: List<Track>, onlyMissing: Boolean = true, onFinished: () -> Unit = {}) {
        val ctx = getApplication<Application>().applicationContext
        val candidates = tracks
            .filter { it.origin == TrackOrigin.LOCAL && it.audioUri.isNotBlank() }
            .map { t ->
                val uri = runCatching { Uri.parse(t.audioUri) }.getOrNull()
                val repairedCover = AudioMetadataRepairer.repairedCoverFile(ctx, t.id)
                val hasCover = !t.artUri.isNullOrBlank() || (repairedCover.exists() && repairedCover.length() > 0L)
                RepairCandidate(
                    key = t.id,
                    title = t.title,
                    artist = t.artist,
                    album = t.album,
                    thumbnailUrl = null,
                    contentUri = uri,
                    filePath = if (uri?.scheme == "file") uri.path else null,
                    mimeOrExt = "m4a",
                    localTrackId = t.id,
                    hasCover = hasCover
                )
            }
        AudioMetadataRepairer.startRepairBatch(
            context = ctx,
            candidates = candidates,
            onlyMissing = onlyMissing,
            onFinished = onFinished
        )
    }

    fun retryPendingRepairs(onFinished: () -> Unit = {}) {
        DownloadRepository.retryPendingPermissionRepairs(onFinished = onFinished)
    }

    fun clearRepairSummary() {
        AudioMetadataRepairer.clearSummary()
    }

    /* Pone a sonar una canción descargada directamente en el reproductor nativo */
    fun playDownloaded(task: DownloadTask, onOpenPlayer: () -> Unit) {
        val uri = task.localUri ?: task.localPath ?: return
        val track = Track(
            id          = "download-${task.videoId}",
            title       = task.title,
            artist      = task.artist,
            album       = task.album.ifBlank { "Gurru Music" },
            durationSec = task.durationSec,
            artUri      = task.thumbnailUrl,
            audioUri    = uri,
            folder      = "Gurru Music",
            origin      = TrackOrigin.LOCAL
        )
        PlayerManager.playQueue(listOf(track), 0)
        onOpenPlayer()
    }
}
