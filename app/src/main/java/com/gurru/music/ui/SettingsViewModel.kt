package com.gurru.music.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gurru.music.data.AppBackupRepository
import com.gurru.music.data.BackupSummary
import com.gurru.music.data.FeedbackCategory
import com.gurru.music.data.FeedbackEntry
import com.gurru.music.data.FeedbackRepository
import com.gurru.music.data.FeedbackSendResult
import com.gurru.music.data.FeedbackSyncScheduler
import com.gurru.music.data.HiResAudioPreferences
import com.gurru.music.data.ThemeRepository
import com.gurru.music.player.PlayerManager
import com.gurru.music.ui.theme.GurruColorPreset
import com.gurru.music.ui.theme.GurruColorPresets
import com.gurru.music.ui.theme.GurruStylePreset
import com.gurru.music.ui.theme.GurruStylePresets
import com.gurru.music.ui.theme.GurruTheme
import com.gurru.music.ui.theme.GurruThemes
import com.gurru.music.ui.theme.encodeThemeId
import com.gurru.music.ui.theme.themeByName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/* Tema de color actual de la app, lista de los 7 temas y gestión de
   retroalimentación (Feedback) para la pantalla de Ajustes. */
class SettingsViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = ThemeRepository(application.applicationContext)

    init {
        FeedbackRepository.init(application.applicationContext)
        HiResAudioPreferences.init(application.applicationContext)
    }

    val themes: List<GurruTheme> = GurruThemes
    val stylePresets: List<GurruStylePreset> = GurruStylePresets
    val colorPresets: List<GurruColorPreset> = GurruColorPresets

    val hiResFloatPcm: StateFlow<Boolean> = HiResAudioPreferences.floatPcmEnabled
    private val _hiResRestartNotice = MutableStateFlow(false)
    val hiResRestartNotice: StateFlow<Boolean> = _hiResRestartNotice.asStateFlow()

    fun setHiResFloatPcm(enabled: Boolean) {
        HiResAudioPreferences.setFloatPcmEnabled(
            getApplication<Application>().applicationContext,
            enabled
        )
        _hiResRestartNotice.value = true
    }

    val theme: StateFlow<GurruTheme> = repository.themeName
        .map { themeByName(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), themeByName("azul"))

    val feedbackEntries: StateFlow<List<FeedbackEntry>> = FeedbackRepository.entries

    private val _feedbackSending = MutableStateFlow(false)
    val feedbackSending: StateFlow<Boolean> = _feedbackSending.asStateFlow()

    private val _feedbackStatusMessage = MutableStateFlow<String?>(null)
    val feedbackStatusMessage: StateFlow<String?> = _feedbackStatusMessage.asStateFlow()

    private val _backupBusy = MutableStateFlow(false)
    val backupBusy: StateFlow<Boolean> = _backupBusy.asStateFlow()

    private val _backupStatusMessage = MutableStateFlow<String?>(null)
    val backupStatusMessage: StateFlow<String?> = _backupStatusMessage.asStateFlow()

    private val _pendingImport = MutableStateFlow<Pair<String, BackupSummary>?>(null)
    val pendingImport: StateFlow<Pair<String, BackupSummary>?> = _pendingImport.asStateFlow()

    fun selectTheme(name: String) {
        viewModelScope.launch {
            repository.setThemeName(name)
        }
    }

    fun selectStyle(styleId: String) {
        val currentColorId = theme.value.colorId
        viewModelScope.launch {
            repository.setThemeName(encodeThemeId(styleId, currentColorId))
        }
    }

    fun selectColor(colorId: String) {
        val currentStyleId = theme.value.styleId
        viewModelScope.launch {
            repository.setThemeName(encodeThemeId(currentStyleId, colorId))
        }
    }

    fun hasRecentCrashLog(): Boolean = FeedbackRepository.hasRecentCrashLog()

    fun clearFeedbackStatus() {
        _feedbackStatusMessage.value = null
    }

    fun submitAndSendFeedback(
        category: FeedbackCategory,
        rating: Int,
        message: String,
        contactEmail: String,
        includeDiagnostics: Boolean,
        screenshotUri: Uri?
    ) {
        if (_feedbackSending.value) return
        viewModelScope.launch {
            _feedbackSending.value = true
            _feedbackStatusMessage.value = null
            try {
                val screenshotBytes = if (screenshotUri != null) {
                    withContext(Dispatchers.IO) { compressScreenshotFromUri(screenshotUri) }
                } else null

                val curTrack = PlayerManager.currentTrack.value
                val contextSummary = FeedbackRepository.buildPlaybackContextSummary(
                    originName = curTrack?.origin?.name,
                    isPlaying = PlayerManager.isPlaying.value,
                    queueSize = PlayerManager.queue.value.size
                )

                val created = FeedbackRepository.submit(
                    category = category,
                    rating = rating,
                    message = message,
                    includeDiagnostics = includeDiagnostics,
                    contactEmail = contactEmail,
                    contextSummary = contextSummary,
                    screenshotJpegBytes = screenshotBytes
                ) ?: return@launch

                deliverFeedbackEntry(created)
            } finally {
                _feedbackSending.value = false
            }
        }
    }

    fun retrySendFeedback(entry: FeedbackEntry) {
        if (_feedbackSending.value) return
        viewModelScope.launch {
            _feedbackSending.value = true
            _feedbackStatusMessage.value = null
            try {
                deliverFeedbackEntry(entry)
            } finally {
                _feedbackSending.value = false
            }
        }
    }

    private suspend fun deliverFeedbackEntry(entry: FeedbackEntry) {
        val ctx = getApplication<Application>().applicationContext
        when (val result = FeedbackRepository.sendToDeveloper(entry)) {
            is FeedbackSendResult.Sent -> {
                _feedbackStatusMessage.value =
                    "¡Gracias! Tu reporte #${result.ticketId} fue recibido."
            }
            is FeedbackSendResult.QueuedOffline -> {
                FeedbackSyncScheduler.enqueue(ctx)
                _feedbackStatusMessage.value = result.userMessage
            }
        }
    }

    private fun compressScreenshotFromUri(uri: Uri): ByteArray? {
        val resolver = getApplication<Application>().contentResolver
        return try {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOpts)
            }
            val srcW = boundsOpts.outWidth
            val srcH = boundsOpts.outHeight
            if (srcW <= 0 || srcH <= 0) return null

            var sampleSize = 1
            while (maxOf(srcW / sampleSize, srcH / sampleSize) > 2160) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: return null

            val maxDim = maxOf(decoded.width, decoded.height)
            val scaled = if (maxDim > 1080) {
                val ratio = 1080f / maxDim.toFloat()
                val targetW = (decoded.width * ratio).toInt().coerceAtLeast(1)
                val targetH = (decoded.height * ratio).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(decoded, targetW, targetH, true)
            } else {
                decoded
            }

            val out75 = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 75, out75)
            val bytes = if (out75.size() > 350_000) {
                val out55 = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, 55, out55)
                out55.toByteArray()
            } else {
                out75.toByteArray()
            }

            if (scaled !== decoded) {
                scaled.recycle()
            }
            decoded.recycle()
            bytes.takeIf { it.isNotEmpty() && it.size <= 380_000 }
        } catch (_: Exception) {
            null
        }
    }

    fun deleteFeedback(id: String) {
        FeedbackRepository.delete(id)
    }

    fun exportBackupToUri(uri: Uri) {
        if (_backupBusy.value) return
        viewModelScope.launch {
            _backupBusy.value = true
            _backupStatusMessage.value = null
            try {
                val ctx = getApplication<Application>().applicationContext
                val json = AppBackupRepository.exportAll(ctx)
                val summary = AppBackupRepository.summarize(AppBackupRepository.parseBackup(json))
                withContext(Dispatchers.IO) {
                    val out = ctx.contentResolver.openOutputStream(uri)
                        ?: throw IllegalStateException("No se pudo abrir el archivo de destino.")
                    out.use { stream ->
                        stream.write(json.toByteArray(Charsets.UTF_8))
                        stream.flush()
                    }
                }
                _backupStatusMessage.value =
                    "Respaldo exportado (${summary.favoritesCount} favoritos, ${summary.playlistsCount} playlists, ${summary.youtubeHistoryCount} historial)."
            } catch (e: Exception) {
                _backupStatusMessage.value = e.message ?: "No se pudo exportar el respaldo."
            } finally {
                _backupBusy.value = false
            }
        }
    }

    fun prepareImportFromUri(uri: Uri) {
        if (_backupBusy.value) return
        viewModelScope.launch {
            _backupBusy.value = true
            _backupStatusMessage.value = null
            try {
                val ctx = getApplication<Application>().applicationContext
                val rawJson = withContext(Dispatchers.IO) {
                    val input = ctx.contentResolver.openInputStream(uri)
                        ?: throw IllegalStateException("No se pudo abrir el archivo seleccionado.")
                    input.bufferedReader(Charsets.UTF_8).use { it.readText() }
                }
                val summary = AppBackupRepository.summarize(AppBackupRepository.parseBackup(rawJson))
                _pendingImport.value = rawJson to summary
            } catch (e: Exception) {
                _backupStatusMessage.value = e.message ?: "No se pudo leer el archivo seleccionado."
            } finally {
                _backupBusy.value = false
            }
        }
    }

    fun cancelPendingImport() {
        _pendingImport.value = null
    }

    fun confirmPendingImport(onImported: () -> Unit) {
        val pending = _pendingImport.value ?: return
        if (_backupBusy.value) return
        viewModelScope.launch {
            _backupBusy.value = true
            try {
                val ctx = getApplication<Application>().applicationContext
                val summary = AppBackupRepository.importAll(ctx, pending.first)
                _pendingImport.value = null
                _backupStatusMessage.value =
                    "Datos importados correctamente (${summary.favoritesCount} favoritos, ${summary.playlistsCount} playlists, ${summary.youtubeRecentsCount} recientes)."
                onImported()
            } catch (e: Exception) {
                _backupStatusMessage.value = e.message ?: "Error al importar los datos."
            } finally {
                _backupBusy.value = false
            }
        }
    }
}
