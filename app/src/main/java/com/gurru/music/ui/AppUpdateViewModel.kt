package com.gurru.music.ui

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gurru.music.BuildConfig
import com.gurru.music.data.AppUpdateInfo
import com.gurru.music.data.AppUpdateRepository
import com.gurru.music.data.UpdateCheckResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class AppUpdateUiState(
    val isChecking: Boolean = false,
    val availableUpdate: AppUpdateInfo? = null,
    val showDialog: Boolean = false,
    val isDownloading: Boolean = false,
    val downloadProgress: Float? = null,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val downloadedApkFile: File? = null,
    val needsInstallPermission: Boolean = false,
    val statusMessage: String? = null,
    val dialogError: String? = null
)

class AppUpdateViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(AppUpdateUiState())
    val uiState: StateFlow<AppUpdateUiState> = _uiState.asStateFlow()

    private var downloadJob: Job? = null

    fun checkAutomaticallyIfNeeded() {
        val ctx = getApplication<Application>().applicationContext
        if (!AppUpdateRepository.shouldAutoCheck(ctx)) return
        if (_uiState.value.isChecking) return

        viewModelScope.launch {
            _uiState.update { it.copy(isChecking = true) }
            try {
                when (val result = AppUpdateRepository.checkForUpdate(BuildConfig.VERSION_NAME)) {
                    is UpdateCheckResult.UpdateAvailable -> {
                        AppUpdateRepository.markCheckedNow(ctx)
                        val info = result.info
                        val sameVersionFile = _uiState.value.downloadedApkFile?.takeIf {
                            it.exists() && _uiState.value.availableUpdate?.tagName == info.tagName
                        }
                        val dismissed = AppUpdateRepository.isVersionDismissed(ctx, info.tagName)
                        _uiState.update {
                            it.copy(
                                availableUpdate = info,
                                showDialog = !dismissed,
                                downloadedApkFile = sameVersionFile,
                                dialogError = null
                            )
                        }
                    }
                    is UpdateCheckResult.UpToDate -> {
                        AppUpdateRepository.markCheckedNow(ctx)
                        _uiState.update { it.copy(availableUpdate = null) }
                    }
                    is UpdateCheckResult.Error -> {
                        // En verificación automática no interrumpimos al usuario si no hay red.
                    }
                }
            } finally {
                _uiState.update { it.copy(isChecking = false) }
            }
        }
    }

    fun checkManually() {
        if (_uiState.value.isChecking) return
        val ctx = getApplication<Application>().applicationContext

        viewModelScope.launch {
            AppUpdateRepository.clearDismissedVersion(ctx)
            _uiState.update {
                it.copy(
                    isChecking = true,
                    statusMessage = null,
                    dialogError = null
                )
            }
            try {
                when (val result = AppUpdateRepository.checkForUpdate(BuildConfig.VERSION_NAME)) {
                    is UpdateCheckResult.UpdateAvailable -> {
                        AppUpdateRepository.markCheckedNow(ctx)
                        val info = result.info
                        val sameVersionFile = _uiState.value.downloadedApkFile?.takeIf {
                            it.exists() && _uiState.value.availableUpdate?.tagName == info.tagName
                        }
                        _uiState.update {
                            it.copy(
                                availableUpdate = info,
                                showDialog = true,
                                downloadedApkFile = sameVersionFile,
                                needsInstallPermission = false,
                                statusMessage = "Nueva versión disponible: ${info.tagName}",
                                dialogError = null
                            )
                        }
                    }
                    is UpdateCheckResult.UpToDate -> {
                        AppUpdateRepository.markCheckedNow(ctx)
                        _uiState.update {
                            it.copy(
                                availableUpdate = null,
                                showDialog = false,
                                downloadedApkFile = null,
                                statusMessage = "Ya tienes la última versión (v${BuildConfig.VERSION_NAME})"
                            )
                        }
                    }
                    is UpdateCheckResult.Error -> {
                        _uiState.update { it.copy(statusMessage = result.message) }
                    }
                }
            } finally {
                _uiState.update { it.copy(isChecking = false) }
            }
        }
    }

    fun openAvailableUpdateDialog() {
        if (_uiState.value.availableUpdate == null) return
        _uiState.update { it.copy(showDialog = true, dialogError = null) }
    }

    fun startDownloadAndInstall() {
        val info = _uiState.value.availableUpdate ?: return
        if (_uiState.value.isDownloading) return

        val ctx = getApplication<Application>().applicationContext
        val existingFile = _uiState.value.downloadedApkFile
        if (existingFile != null && existingFile.exists() && existingFile.length() > 1_000_000L) {
            if (AppUpdateRepository.canRequestPackageInstalls(ctx)) {
                installDownloadedApk()
            } else {
                _uiState.update { it.copy(needsInstallPermission = true, dialogError = null) }
            }
            return
        }

        downloadJob?.cancel()
        downloadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isDownloading = true,
                    downloadProgress = 0f,
                    downloadedBytes = 0L,
                    totalBytes = info.apkSizeBytes,
                    downloadedApkFile = null,
                    needsInstallPermission = false,
                    dialogError = null
                )
            }
            try {
                val apkFile = AppUpdateRepository.downloadApk(ctx, info) { downloaded, total ->
                    val progress = if (total > 0L) {
                        (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                    } else {
                        null
                    }
                    _uiState.update {
                        it.copy(
                            downloadProgress = progress,
                            downloadedBytes = downloaded,
                            totalBytes = total
                        )
                    }
                }

                val canInstall = AppUpdateRepository.canRequestPackageInstalls(ctx)
                _uiState.update {
                    it.copy(
                        isDownloading = false,
                        downloadProgress = 1f,
                        downloadedApkFile = apkFile,
                        needsInstallPermission = !canInstall,
                        dialogError = null
                    )
                }
                if (canInstall) {
                    installDownloadedApk()
                }
            } catch (ce: CancellationException) {
                _uiState.update {
                    it.copy(
                        isDownloading = false,
                        downloadProgress = null,
                        downloadedBytes = 0L,
                        totalBytes = 0L
                    )
                }
                throw ce
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isDownloading = false,
                        downloadProgress = null,
                        dialogError = e.message ?: "No se pudo descargar la actualización."
                    )
                }
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        _uiState.update {
            it.copy(
                isDownloading = false,
                downloadProgress = null,
                downloadedBytes = 0L,
                totalBytes = 0L
            )
        }
    }

    fun onInstallPermissionReturned() {
        val ctx = getApplication<Application>().applicationContext
        if (AppUpdateRepository.canRequestPackageInstalls(ctx)) {
            _uiState.update { it.copy(needsInstallPermission = false, dialogError = null) }
            if (_uiState.value.downloadedApkFile?.exists() == true) {
                installDownloadedApk()
            }
        } else {
            _uiState.update {
                it.copy(
                    needsInstallPermission = true,
                    dialogError = "Activa \"Permitir desde esta fuente\" para poder instalar la actualización."
                )
            }
        }
    }

    fun installDownloadedApk(): Boolean {
        val apkFile = _uiState.value.downloadedApkFile ?: return false
        if (!apkFile.exists()) {
            _uiState.update {
                it.copy(
                    downloadedApkFile = null,
                    dialogError = "El archivo descargado ya no existe. Descárgalo nuevamente."
                )
            }
            return false
        }

        val ctx = getApplication<Application>().applicationContext
        if (!AppUpdateRepository.canRequestPackageInstalls(ctx)) {
            _uiState.update { it.copy(needsInstallPermission = true, dialogError = null) }
            return false
        }

        return try {
            ctx.startActivity(AppUpdateRepository.buildInstallIntent(ctx, apkFile))
            _uiState.update { it.copy(dialogError = null) }
            true
        } catch (_: ActivityNotFoundException) {
            _uiState.update {
                it.copy(dialogError = "No se encontró el instalador del sistema en este dispositivo.")
            }
            false
        } catch (e: Exception) {
            _uiState.update {
                it.copy(dialogError = e.message ?: "No se pudo iniciar la instalación.")
            }
            false
        }
    }

    fun dismissDialog(rememberSkip: Boolean) {
        if (_uiState.value.isDownloading) {
            cancelDownload()
        }
        val ctx = getApplication<Application>().applicationContext
        if (rememberSkip) {
            _uiState.value.availableUpdate?.let { info ->
                AppUpdateRepository.dismissVersion(ctx, info.tagName)
            }
        }
        _uiState.update { it.copy(showDialog = false, dialogError = null) }
    }

    fun openReleasePageInBrowser() {
        val ctx = getApplication<Application>().applicationContext
        val url = _uiState.value.availableUpdate?.htmlUrl ?: AppUpdateRepository.RELEASES_PAGE_URL
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(intent)
        } catch (_: Exception) {
            _uiState.update {
                it.copy(dialogError = "No se pudo abrir el navegador en este dispositivo.")
            }
        }
    }

    override fun onCleared() {
        downloadJob?.cancel()
        super.onCleared()
    }
}
