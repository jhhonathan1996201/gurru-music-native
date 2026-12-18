package com.gurru.music

import android.app.Application
import android.content.ContentValues
import android.provider.MediaStore
import com.gurru.music.data.AuthRepository
import com.gurru.music.data.CrashReporter
import com.gurru.music.data.DownloadRepository
import com.gurru.music.data.FavoritesRepository
import com.gurru.music.data.FeedbackRepository
import com.gurru.music.data.FeedbackSyncScheduler
import com.gurru.music.data.LyricsRepository
import com.gurru.music.data.PlaybackStateStore
import com.gurru.music.data.PlaylistRepository
import com.gurru.music.data.YoutubePlayHistoryRepository
import com.gurru.music.data.YoutubeRepository
import com.gurru.music.player.PlayerManager
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.util.Date

/* La app arranca el reproductor compartido al inicio, para que exista
   antes que cualquier pantalla o que el servicio en segundo plano.
   Además, si la app se cierra sola, guarda el motivo en
   Documents/Gurru Music/gurru-crash-log.txt y en filesDir/last_crash.txt. */
class GurruApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        installCrashLog()
        CrashReporter.init(this)
        PlaybackStateStore.init(this)
        PlayerManager.init(this)
        YoutubeRepository.init(this)           // Fase 3: YouTube online
        YoutubePlayHistoryRepository.init(this) // Para ti: historial YouTube
        DownloadRepository.init(this)          // Descargas online
        LyricsRepository.init(this)            // Caché de letras en la app
        FavoritesRepository.init(this)         // Favoritos (local y YouTube)
        PlaylistRepository.init(this)          // Playlists personalizadas (local y YouTube)
        FeedbackRepository.init(this)          // Retroalimentación en Ajustes
        FeedbackSyncScheduler.enqueueIfPending(this)
        AuthRepository.init(this)              // Cuenta de usuario opcional (Firebase Auth)
    }

    private fun installCrashLog() {
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val trace = StringWriter().apply {
                    throwable.printStackTrace(PrintWriter(this))
                }.toString()
                val text = "Gurru Music - fallo ${Date()}\nHilo: ${thread.name}\n$trace\n"
                try {
                    File(filesDir, "last_crash.txt").writeText(text, Charsets.UTF_8)
                } catch (_: Exception) {
                }
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, "gurru-crash-log.txt")
                    put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "Documents/Gurru Music")
                }
                val uri = contentResolver.insert(
                    MediaStore.Files.getContentUri("external"), values
                )
                uri?.let {
                    contentResolver.openOutputStream(it)?.use { out ->
                        out.write(text.toByteArray())
                    }
                }
            } catch (_: Exception) {
            }
            defaultHandler?.uncaughtException(thread, throwable)
        }
    }
}
