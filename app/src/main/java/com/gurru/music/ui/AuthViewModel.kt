package com.gurru.music.ui

import android.app.Application
import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.gurru.music.data.AppBackupRepository
import com.gurru.music.data.AuthActionResult
import com.gurru.music.data.AuthRepository
import com.gurru.music.data.AuthValidation
import com.gurru.music.data.BackupSummary
import com.gurru.music.data.CloudSyncResult
import com.gurru.music.data.GurruUser
import com.gurru.music.data.ThemeRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AuthViewModel(application: Application) : AndroidViewModel(application) {

    private val themeRepo = ThemeRepository(application.applicationContext)

    init {
        AuthRepository.init(application.applicationContext)
    }

    val currentUser: StateFlow<GurruUser?> = AuthRepository.currentUser
    val isFirebaseConfigured: StateFlow<Boolean> = AuthRepository.isFirebaseConfigured

    val onboardingDismissed: StateFlow<Boolean?> = themeRepo.authOnboardingDismissed
        .map<Boolean, Boolean?> { it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val lastCloudSyncMs: StateFlow<Long> = themeRepo.lastCloudSyncMs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0L)

    private val _authBusy = MutableStateFlow(false)
    val authBusy: StateFlow<Boolean> = _authBusy.asStateFlow()

    private val _authError = MutableStateFlow<String?>(null)
    val authError: StateFlow<String?> = _authError.asStateFlow()

    private val _authInfoMessage = MutableStateFlow<String?>(null)
    val authInfoMessage: StateFlow<String?> = _authInfoMessage.asStateFlow()

    private val _syncBusy = MutableStateFlow(false)
    val syncBusy: StateFlow<Boolean> = _syncBusy.asStateFlow()

    private val _syncStatusMessage = MutableStateFlow<String?>(null)
    val syncStatusMessage: StateFlow<String?> = _syncStatusMessage.asStateFlow()

    private val _pendingCloudRestore = MutableStateFlow<Pair<String, BackupSummary>?>(null)
    val pendingCloudRestore: StateFlow<Pair<String, BackupSummary>?> = _pendingCloudRestore.asStateFlow()

    fun clearMessages() {
        _authError.value = null
        _authInfoMessage.value = null
    }

    fun skipAuth() {
        clearMessages()
        viewModelScope.launch {
            themeRepo.setAuthOnboardingDismissed(true)
        }
    }

    fun signInWithEmail(email: String, password: String, onSuccess: () -> Unit) {
        if (_authBusy.value) return
        val err = AuthValidation.validateSignIn(email, password)
        if (err != null) {
            _authError.value = err
            return
        }
        viewModelScope.launch {
            _authBusy.value = true
            clearMessages()
            try {
                when (val res = AuthRepository.signInWithEmail(email, password)) {
                    is AuthActionResult.Success -> {
                        themeRepo.setAuthOnboardingDismissed(true)
                        handlePostSignInCloudCheck(res.hasCloudBackup)
                        onSuccess()
                    }
                    is AuthActionResult.Error -> {
                        _authError.value = res.message
                    }
                }
            } finally {
                _authBusy.value = false
            }
        }
    }

    fun registerWithEmail(
        displayName: String,
        email: String,
        password: String,
        confirmPassword: String,
        onSuccess: () -> Unit
    ) {
        if (_authBusy.value) return
        val err = AuthValidation.validateSignUp(email, password, confirmPassword)
        if (err != null) {
            _authError.value = err
            return
        }
        viewModelScope.launch {
            _authBusy.value = true
            clearMessages()
            try {
                when (val res = AuthRepository.registerWithEmail(displayName, email, password)) {
                    is AuthActionResult.Success -> {
                        themeRepo.setAuthOnboardingDismissed(true)
                        // Migra automáticamente los datos locales del modo invitado a la nube
                        uploadBackupInBackground()
                        onSuccess()
                    }
                    is AuthActionResult.Error -> {
                        _authError.value = res.message
                    }
                }
            } finally {
                _authBusy.value = false
            }
        }
    }

    fun signInWithGoogle(activityContext: Context, onSuccess: () -> Unit) {
        if (_authBusy.value) return
        if (!AuthRepository.isFirebaseConfigured.value) {
            _authError.value =
                "Firebase aún no está configurado en esta compilación. Puedes tocar Omitir y usar la app sin cuenta."
            return
        }
        val webClientId = AuthRepository.resolveWebClientId(activityContext)
        if (webClientId.isBlank()) {
            _authError.value =
                "Falta configurar el Web Client ID de Google en Firebase (google-services.json)."
            return
        }

        viewModelScope.launch {
            _authBusy.value = true
            clearMessages()
            try {
                val credentialManager = CredentialManager.create(activityContext)
                val signInWithGoogleRequest = GetCredentialRequest.Builder()
                    .addCredentialOption(GetSignInWithGoogleOption.Builder(webClientId).build())
                    .build()

                val response = try {
                    credentialManager.getCredential(activityContext, signInWithGoogleRequest)
                } catch (_: NoCredentialException) {
                    val googleOption = GetGoogleIdOption.Builder()
                        .setFilterByAuthorizedAccounts(false)
                        .setServerClientId(webClientId)
                        .setAutoSelectEnabled(false)
                        .build()
                    val fallbackRequest = GetCredentialRequest.Builder()
                        .addCredentialOption(googleOption)
                        .build()
                    credentialManager.getCredential(activityContext, fallbackRequest)
                }
                val cred = response.credential
                if (cred is CustomCredential &&
                    cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                ) {
                    val googleCred = GoogleIdTokenCredential.createFrom(cred.data)
                    when (val res = AuthRepository.signInWithGoogleIdToken(googleCred.idToken)) {
                        is AuthActionResult.Success -> {
                            themeRepo.setAuthOnboardingDismissed(true)
                            handlePostSignInCloudCheck(res.hasCloudBackup)
                            onSuccess()
                        }
                        is AuthActionResult.Error -> {
                            _authError.value = res.message
                        }
                    }
                } else {
                    _authError.value = "No se recibió una credencial válida de Google."
                }
            } catch (_: GetCredentialCancellationException) {
                // El usuario canceló el selector de Google; no mostrar error.
            } catch (_: NoCredentialException) {
                _authError.value = "No hay una cuenta de Google configurada o disponible en este dispositivo."
            } catch (e: Exception) {
                _authError.value = e.localizedMessage?.takeIf { it.isNotBlank() }
                    ?: "No se pudo iniciar sesión con Google."
            } finally {
                _authBusy.value = false
            }
        }
    }

    fun sendPasswordReset(email: String) {
        if (_authBusy.value) return
        if (!AuthValidation.isValidEmail(email)) {
            _authError.value = "Escribe tu correo primero para enviarte el enlace de recuperación."
            return
        }
        viewModelScope.launch {
            _authBusy.value = true
            clearMessages()
            try {
                val res = AuthRepository.sendPasswordReset(email)
                if (res.isSuccess) {
                    _authInfoMessage.value =
                        "Te enviamos un enlace para restablecer tu contraseña a ${email.trim()}."
                } else {
                    _authError.value = res.exceptionOrNull()?.message
                        ?: "No se pudo enviar el correo de recuperación."
                }
            } finally {
                _authBusy.value = false
            }
        }
    }

    fun uploadBackupNow() {
        if (_syncBusy.value) return
        viewModelScope.launch {
            _syncBusy.value = true
            _syncStatusMessage.value = null
            try {
                val ctx = getApplication<Application>().applicationContext
                when (val res = AuthRepository.uploadCloudBackup(ctx)) {
                    is CloudSyncResult.Uploaded -> {
                        _syncStatusMessage.value =
                            "Respaldo en la nube actualizado (${res.summary.favoritesCount} favoritos, ${res.summary.playlistsCount} playlists)."
                    }
                    is CloudSyncResult.Error -> {
                        _syncStatusMessage.value = res.message
                    }
                    else -> Unit
                }
            } finally {
                _syncBusy.value = false
            }
        }
    }

    fun requestRestoreFromCloud() {
        if (_syncBusy.value) return
        viewModelScope.launch {
            _syncBusy.value = true
            _syncStatusMessage.value = null
            try {
                when (val res = AuthRepository.fetchCloudBackup()) {
                    is CloudSyncResult.Downloaded -> {
                        _pendingCloudRestore.value = res.rawJson to res.summary
                    }
                    CloudSyncResult.NoCloudBackup -> {
                        _syncStatusMessage.value = "Aún no tienes ningún respaldo guardado en la nube."
                    }
                    is CloudSyncResult.Error -> {
                        _syncStatusMessage.value = res.message
                    }
                    else -> Unit
                }
            } finally {
                _syncBusy.value = false
            }
        }
    }

    fun confirmCloudRestore(onRestored: () -> Unit) {
        val pending = _pendingCloudRestore.value ?: return
        if (_syncBusy.value) return
        viewModelScope.launch {
            _syncBusy.value = true
            try {
                val ctx = getApplication<Application>().applicationContext
                val summary = withContext(Dispatchers.IO) {
                    AppBackupRepository.importAll(ctx, pending.first)
                }
                themeRepo.setLastCloudSyncMs(System.currentTimeMillis())
                _pendingCloudRestore.value = null
                _syncStatusMessage.value =
                    "Cuenta sincronizada desde la nube (${summary.favoritesCount} favoritos, ${summary.playlistsCount} playlists)."
                onRestored()
            } catch (e: Exception) {
                _syncStatusMessage.value = e.message ?: "No se pudieron restaurar los datos de la nube."
            } finally {
                _syncBusy.value = false
            }
        }
    }

    fun cancelCloudRestore() {
        _pendingCloudRestore.value = null
    }

    fun signOut() {
        val ctx = getApplication<Application>().applicationContext
        AuthRepository.signOut()
        _syncStatusMessage.value = "Sesión cerrada. Tus datos locales siguen guardados en este dispositivo."
        viewModelScope.launch {
            runCatching {
                CredentialManager.create(ctx).clearCredentialState(ClearCredentialStateRequest())
            }
        }
    }

    private fun handlePostSignInCloudCheck(hasCloudBackup: Boolean) {
        if (hasCloudBackup) {
            requestRestoreFromCloud()
        } else {
            uploadBackupInBackground()
        }
    }

    private fun uploadBackupInBackground() {
        viewModelScope.launch {
            val ctx = getApplication<Application>().applicationContext
            when (val res = AuthRepository.uploadCloudBackup(ctx)) {
                is CloudSyncResult.Uploaded -> {
                    _syncStatusMessage.value =
                        "Tus datos locales se guardaron automáticamente en tu cuenta."
                }
                else -> Unit
            }
        }
    }
}
