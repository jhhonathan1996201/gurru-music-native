package com.gurru.music.data

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.UserProfileChangeRequest
import com.google.firebase.firestore.FirebaseFirestore
import com.gurru.music.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

data class GurruUser(
    val uid: String,
    val email: String,
    val displayName: String,
    val photoUrl: String?,
    val provider: String,
    val emailVerified: Boolean
)

sealed class AuthActionResult {
    data class Success(val user: GurruUser, val hasCloudBackup: Boolean = false) : AuthActionResult()
    data class Error(val message: String) : AuthActionResult()
}

sealed class CloudSyncResult {
    data class Uploaded(val summary: BackupSummary, val syncedAtMs: Long) : CloudSyncResult()
    data class Downloaded(val rawJson: String, val summary: BackupSummary) : CloudSyncResult()
    object NoCloudBackup : CloudSyncResult()
    data class Error(val message: String) : CloudSyncResult()
}

/* Validación pura y traducción de errores de Firebase Auth al español. */
object AuthValidation {

    private val EMAIL_REGEX = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")

    fun isValidEmail(email: String): Boolean {
        val clean = email.trim()
        return clean.length <= 254 && EMAIL_REGEX.matches(clean)
    }

    fun validateSignIn(email: String, password: String): String? {
        if (!isValidEmail(email)) return "Ingresa un correo electrónico válido."
        if (password.isBlank()) return "Ingresa tu contraseña."
        return null
    }

    fun validateSignUp(email: String, password: String, confirmPassword: String): String? {
        if (!isValidEmail(email)) return "Ingresa un correo electrónico válido."
        if (password.length < 6) return "La contraseña debe tener al menos 6 caracteres."
        if (password != confirmPassword) return "Las contraseñas no coinciden."
        return null
    }

    fun mapAuthErrorToSpanish(errorCode: String?, fallbackMessage: String?): String {
        return when (errorCode) {
            "ERROR_INVALID_EMAIL" -> "El formato del correo electrónico no es válido."
            "ERROR_WRONG_PASSWORD",
            "ERROR_INVALID_CREDENTIAL" -> "Correo o contraseña incorrectos."
            "ERROR_USER_NOT_FOUND" -> "No existe una cuenta registrada con ese correo."
            "ERROR_EMAIL_ALREADY_IN_USE" -> "Ya existe una cuenta registrada con ese correo."
            "ERROR_WEAK_PASSWORD" -> "La contraseña es demasiado débil (mínimo 6 caracteres)."
            "ERROR_USER_DISABLED" -> "Esta cuenta ha sido deshabilitada."
            "ERROR_TOO_MANY_REQUESTS" -> "Demasiados intentos seguidos. Intenta nuevamente en unos minutos."
            "ERROR_NETWORK_REQUEST_FAILED" -> "Sin conexión a internet. Revisa tu red e inténtalo de nuevo."
            "ERROR_OPERATION_NOT_ALLOWED" -> "Este método de acceso no está habilitado en Firebase."
            else -> fallbackMessage?.takeIf { it.isNotBlank() } ?: "No se pudo completar la autenticación."
        }
    }
}

/* Repositorio de cuentas de usuario (Firebase Authentication) y sincronización
   opcional en la nube (Cloud Firestore reutilizando AppBackupRepository).
   Si aún no existe google-services.json en la compilación, inicializa en modo
   inactivo sin lanzar excepciones para permitir usar toda la app como invitado. */
object AuthRepository {

    private const val COLLECTION_USERS = "users"
    private const val COLLECTION_BACKUPS = "backups"
    private const val DOC_LATEST = "latest"
    private const val NOT_CONFIGURED_MSG =
        "Firebase aún no está configurado en esta compilación (falta google-services.json). Puedes usar la app sin cuenta mientras tanto."

    private val lock = Any()
    private var authListenerAttached = false

    private val _currentUser = MutableStateFlow<GurruUser?>(null)
    val currentUser: StateFlow<GurruUser?> = _currentUser.asStateFlow()

    private val _isFirebaseConfigured = MutableStateFlow(false)
    val isFirebaseConfigured: StateFlow<Boolean> = _isFirebaseConfigured.asStateFlow()

    fun init(context: Context) {
        val appCtx = context.applicationContext
        synchronized(lock) {
            runCatching {
                if (FirebaseApp.getApps(appCtx).isEmpty()) {
                    FirebaseApp.initializeApp(appCtx)
                }
            }
            val available = FirebaseApp.getApps(appCtx).isNotEmpty()
            _isFirebaseConfigured.value = available
            if (!available || authListenerAttached) return

            runCatching {
                val auth = FirebaseAuth.getInstance()
                _currentUser.value = auth.currentUser?.toGurruUser()
                auth.addAuthStateListener { firebaseAuth ->
                    _currentUser.value = firebaseAuth.currentUser?.toGurruUser()
                }
                authListenerAttached = true
            }.onFailure {
                _isFirebaseConfigured.value = false
            }
        }
    }

    fun resolveWebClientId(context: Context): String {
        val fromConfig = BuildConfig.FIREBASE_WEB_CLIENT_ID.trim()
        if (fromConfig.isNotEmpty()) return fromConfig
        val resId = context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
        if (resId == 0) return ""
        return runCatching { context.getString(resId).trim() }.getOrDefault("")
    }

    suspend fun signInWithEmail(email: String, password: String): AuthActionResult =
        withContext(Dispatchers.IO) {
            if (!_isFirebaseConfigured.value) return@withContext AuthActionResult.Error(NOT_CONFIGURED_MSG)
            try {
                val result = FirebaseAuth.getInstance()
                    .signInWithEmailAndPassword(email.trim(), password)
                    .await()
                val fbUser = result.user ?: return@withContext AuthActionResult.Error("No se pudo obtener la sesión.")
                val user = fbUser.toGurruUser()
                _currentUser.value = user
                val hasBackup = hasCloudBackup(user.uid)
                AuthActionResult.Success(user, hasCloudBackup = hasBackup)
            } catch (e: Exception) {
                AuthActionResult.Error(mapFirebaseException(e))
            }
        }

    suspend fun registerWithEmail(
        displayName: String,
        email: String,
        password: String
    ): AuthActionResult = withContext(Dispatchers.IO) {
        if (!_isFirebaseConfigured.value) return@withContext AuthActionResult.Error(NOT_CONFIGURED_MSG)
        try {
            val auth = FirebaseAuth.getInstance()
            val result = auth.createUserWithEmailAndPassword(email.trim(), password).await()
            val fbUser = result.user ?: return@withContext AuthActionResult.Error("No se pudo crear la cuenta.")

            val cleanName = displayName.trim()
            if (cleanName.isNotEmpty()) {
                runCatching {
                    val req = UserProfileChangeRequest.Builder()
                        .setDisplayName(cleanName)
                        .build()
                    fbUser.updateProfile(req).await()
                }
            }
            // Envía verificación sin bloquear el acceso a la app
            runCatching { fbUser.sendEmailVerification() }

            val user = fbUser.toGurruUser(overrideName = cleanName.takeIf { it.isNotEmpty() })
            _currentUser.value = user
            AuthActionResult.Success(user, hasCloudBackup = false)
        } catch (e: Exception) {
            AuthActionResult.Error(mapFirebaseException(e))
        }
    }

    suspend fun signInWithGoogleIdToken(idToken: String): AuthActionResult =
        withContext(Dispatchers.IO) {
            if (!_isFirebaseConfigured.value) return@withContext AuthActionResult.Error(NOT_CONFIGURED_MSG)
            if (idToken.isBlank()) return@withContext AuthActionResult.Error("Token de Google inválido.")
            try {
                val credential = GoogleAuthProvider.getCredential(idToken, null)
                val result = FirebaseAuth.getInstance().signInWithCredential(credential).await()
                val fbUser = result.user ?: return@withContext AuthActionResult.Error("No se pudo iniciar sesión con Google.")
                val user = fbUser.toGurruUser()
                _currentUser.value = user
                val hasBackup = hasCloudBackup(user.uid)
                AuthActionResult.Success(user, hasCloudBackup = hasBackup)
            } catch (e: Exception) {
                AuthActionResult.Error(mapFirebaseException(e))
            }
        }

    suspend fun sendPasswordReset(email: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (!_isFirebaseConfigured.value) {
            return@withContext Result.failure(IllegalStateException(NOT_CONFIGURED_MSG))
        }
        try {
            FirebaseAuth.getInstance().sendPasswordResetEmail(email.trim()).await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(IllegalStateException(mapFirebaseException(e), e))
        }
    }

    fun signOut() {
        if (_isFirebaseConfigured.value) {
            runCatching { FirebaseAuth.getInstance().signOut() }
        }
        _currentUser.value = null
    }

    suspend fun hasCloudBackup(uid: String): Boolean = withContext(Dispatchers.IO) {
        if (!_isFirebaseConfigured.value || uid.isBlank()) return@withContext false
        try {
            val snap = FirebaseFirestore.getInstance()
                .collection(COLLECTION_USERS)
                .document(uid)
                .collection(COLLECTION_BACKUPS)
                .document(DOC_LATEST)
                .get()
                .await()
            snap.exists() && !snap.getString("payloadJson").isNullOrBlank()
        } catch (_: Exception) {
            false
        }
    }

    suspend fun uploadCloudBackup(context: Context): CloudSyncResult = withContext(Dispatchers.IO) {
        if (!_isFirebaseConfigured.value) return@withContext CloudSyncResult.Error(NOT_CONFIGURED_MSG)
        val user = _currentUser.value ?: return@withContext CloudSyncResult.Error("Inicia sesión para respaldar en la nube.")
        try {
            val rawJson = AppBackupRepository.exportAll(context)
            val parsed = AppBackupRepository.parseBackup(rawJson)
            val summary = AppBackupRepository.summarize(parsed)
            val nowMs = System.currentTimeMillis()
            val doc = hashMapOf(
                "payloadJson" to rawJson,
                "exportedAtMs" to nowMs,
                "appVersion" to BuildConfig.VERSION_NAME,
                "schemaVersion" to AppBackupRepository.SCHEMA_VERSION
            )
            FirebaseFirestore.getInstance()
                .collection(COLLECTION_USERS)
                .document(user.uid)
                .collection(COLLECTION_BACKUPS)
                .document(DOC_LATEST)
                .set(doc)
                .await()
            ThemeRepository(context.applicationContext).setLastCloudSyncMs(nowMs)
            CloudSyncResult.Uploaded(summary, nowMs)
        } catch (e: Exception) {
            CloudSyncResult.Error(e.message?.takeIf { it.isNotBlank() } ?: "No se pudo subir el respaldo a la nube.")
        }
    }

    suspend fun fetchCloudBackup(): CloudSyncResult = withContext(Dispatchers.IO) {
        if (!_isFirebaseConfigured.value) return@withContext CloudSyncResult.Error(NOT_CONFIGURED_MSG)
        val user = _currentUser.value ?: return@withContext CloudSyncResult.Error("Inicia sesión para restaurar desde la nube.")
        try {
            val snap = FirebaseFirestore.getInstance()
                .collection(COLLECTION_USERS)
                .document(user.uid)
                .collection(COLLECTION_BACKUPS)
                .document(DOC_LATEST)
                .get()
                .await()
            val rawJson = snap.getString("payloadJson")
            if (!snap.exists() || rawJson.isNullOrBlank()) {
                return@withContext CloudSyncResult.NoCloudBackup
            }
            val parsed = AppBackupRepository.parseBackup(rawJson)
            val summary = AppBackupRepository.summarize(parsed)
            CloudSyncResult.Downloaded(rawJson, summary)
        } catch (e: Exception) {
            CloudSyncResult.Error(e.message?.takeIf { it.isNotBlank() } ?: "No se pudo leer el respaldo de la nube.")
        }
    }

    private fun mapFirebaseException(e: Exception): String {
        val code = (e as? FirebaseAuthException)?.errorCode
        return AuthValidation.mapAuthErrorToSpanish(code, e.localizedMessage)
    }

    private fun FirebaseUser.toGurruUser(overrideName: String? = null): GurruUser {
        val providers = providerData.mapNotNull { it.providerId }
        val providerLabel = when {
            providers.contains(GoogleAuthProvider.PROVIDER_ID) -> "Google"
            else -> "Correo"
        }
        val name = (overrideName ?: displayName).orEmpty().trim()
            .ifBlank { email.orEmpty().substringBefore("@").ifBlank { "Usuario" } }
        return GurruUser(
            uid = uid,
            email = email.orEmpty(),
            displayName = name,
            photoUrl = photoUrl?.toString(),
            provider = providerLabel,
            emailVerified = isEmailVerified
        )
    }
}
