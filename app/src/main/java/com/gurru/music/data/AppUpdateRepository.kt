package com.gurru.music.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.gurru.music.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class AppUpdateInfo(
    val tagName: String,
    val versionName: String,
    val releaseTitle: String,
    val releaseNotes: String,
    val apkDownloadUrl: String,
    val apkFileName: String,
    val apkSizeBytes: Long,
    val htmlUrl: String
)

sealed class UpdateCheckResult {
    data class UpdateAvailable(val info: AppUpdateInfo) : UpdateCheckResult()
    data class UpToDate(val currentVersion: String, val latestVersion: String) : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

/* Consulta el último Release oficial en GitHub (solo releases publicados,
   ignorando borradores y pre-releases), compara versiones y descarga el APK
   de forma segura para instalarlo con FileProvider. */
object AppUpdateRepository {

    const val LATEST_RELEASE_API_URL =
        "https://api.github.com/repos/jhhonathan1996201/gurru-music-native/releases/latest"
    const val RELEASES_PAGE_URL =
        "https://github.com/jhhonathan1996201/gurru-music-native/releases/latest"
    const val AUTO_CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L

    private const val PREFS_NAME = "gurru_app_update_prefs"
    private const val KEY_LAST_CHECK_MS = "last_check_ms"
    private const val KEY_DISMISSED_TAG = "dismissed_tag"
    private const val UPDATES_CACHE_DIR = "updates"
    private const val MIN_APK_SIZE_BYTES = 1_000_000L
    private const val MAX_REDIRECTS = 5
    private const val MAX_RELEASE_NOTES_CHARS = 4000

    fun normalizeVersion(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.startsWith("v", ignoreCase = true)) {
            trimmed.substring(1).trim()
        } else {
            trimmed
        }
    }

    fun parseVersionParts(version: String): List<Int> {
        val normalized = normalizeVersion(version)
        if (normalized.isEmpty()) return listOf(0)
        val parts = normalized.split('.').map { segment ->
            val digits = segment.trim().takeWhile { it.isDigit() }
            digits.toIntOrNull() ?: 0
        }
        return parts.ifEmpty { listOf(0) }
    }

    fun isRemoteVersionNewer(currentVersion: String, remoteVersion: String): Boolean {
        val currentParts = parseVersionParts(currentVersion)
        val remoteParts = parseVersionParts(remoteVersion)
        val count = maxOf(currentParts.size, remoteParts.size)
        for (i in 0 until count) {
            val currentPart = currentParts.getOrElse(i) { 0 }
            val remotePart = remoteParts.getOrElse(i) { 0 }
            if (remotePart > currentPart) return true
            if (remotePart < currentPart) return false
        }
        return false
    }

    fun parseLatestReleaseJson(rawJson: String): AppUpdateInfo? {
        return try {
            val root = JSONObject(rawJson)
            if (root.optBoolean("draft", false) || root.optBoolean("prerelease", false)) {
                return null
            }

            val tagName = root.optString("tag_name", "").trim()
            if (tagName.isBlank()) return null

            val versionName = normalizeVersion(tagName)
            if (versionName.isBlank()) return null

            val assets = root.optJSONArray("assets") ?: return null
            var apkName: String? = null
            var apkUrl: String? = null
            var apkSize = 0L

            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name", "").trim()
                val downloadUrl = asset.optString("browser_download_url", "").trim()
                if (name.endsWith(".apk", ignoreCase = true) &&
                    downloadUrl.startsWith("https://", ignoreCase = true)
                ) {
                    apkName = name
                    apkUrl = downloadUrl
                    apkSize = asset.optLong("size", 0L).coerceAtLeast(0L)
                    break
                }
            }

            if (apkName == null || apkUrl == null) return null

            val releaseTitle = root.optString("name", "").trim()
                .ifBlank { "Gurru Music $tagName" }

            val cleanedBody = root.optString("body", "")
                .replace("\r\n", "\n")
                .trim()
                .ifBlank { "Mejoras de rendimiento y corrección de errores." }
                .let { notes ->
                    if (notes.length > MAX_RELEASE_NOTES_CHARS) {
                        notes.take(MAX_RELEASE_NOTES_CHARS - 3).trimEnd() + "..."
                    } else {
                        notes
                    }
                }

            val htmlUrl = root.optString("html_url", "").trim()
                .takeIf { it.startsWith("https://", ignoreCase = true) }
                ?: RELEASES_PAGE_URL

            AppUpdateInfo(
                tagName = tagName,
                versionName = versionName,
                releaseTitle = releaseTitle,
                releaseNotes = cleanedBody,
                apkDownloadUrl = apkUrl,
                apkFileName = apkName,
                apkSizeBytes = apkSize,
                htmlUrl = htmlUrl
            )
        } catch (_: Exception) {
            null
        }
    }

    suspend fun checkForUpdate(
        currentVersion: String = BuildConfig.VERSION_NAME
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            val url = URL(LATEST_RELEASE_API_URL)
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 12_000
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "GurruMusic-Android/$currentVersion")
            }

            val code = conn.responseCode
            when (code) {
                HttpURLConnection.HTTP_OK -> {
                    val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val info = parseLatestReleaseJson(body)
                        ?: return@withContext UpdateCheckResult.Error(
                            "No se encontró un APK válido en el último lanzamiento."
                        )
                    if (isRemoteVersionNewer(currentVersion, info.versionName)) {
                        UpdateCheckResult.UpdateAvailable(info)
                    } else {
                        UpdateCheckResult.UpToDate(
                            currentVersion = normalizeVersion(currentVersion),
                            latestVersion = info.versionName
                        )
                    }
                }
                HttpURLConnection.HTTP_NOT_FOUND ->
                    UpdateCheckResult.Error("Aún no hay versiones publicadas.")
                HttpURLConnection.HTTP_FORBIDDEN ->
                    UpdateCheckResult.Error(
                        "Límite temporal de GitHub alcanzado. Intenta de nuevo en unos minutos."
                    )
                else ->
                    UpdateCheckResult.Error("No se pudo comprobar actualizaciones (HTTP $code).")
            }
        } catch (_: Exception) {
            UpdateCheckResult.Error("No se pudo conectar para buscar actualizaciones.")
        } finally {
            conn?.disconnect()
        }
    }

    suspend fun downloadApk(
        context: Context,
        info: AppUpdateInfo,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val updatesDir = File(context.cacheDir, UPDATES_CACHE_DIR).apply { mkdirs() }
        updatesDir.listFiles()?.forEach { existing ->
            if (existing.isFile && (existing.name.endsWith(".apk", ignoreCase = true) ||
                    existing.name.endsWith(".part", ignoreCase = true))
            ) {
                existing.delete()
            }
        }

        val sanitizedBase = info.apkFileName
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .ifBlank { "gurru-music-update.apk" }
        val finalName = if (sanitizedBase.endsWith(".apk", ignoreCase = true)) {
            sanitizedBase
        } else {
            "$sanitizedBase.apk"
        }
        val partFile = File(updatesDir, "$finalName.part")
        val targetFile = File(updatesDir, finalName)

        var conn: HttpURLConnection? = null
        try {
            conn = openWithRedirects(info.apkDownloadUrl)
            val responseCode = conn.responseCode
            if (responseCode !in 200..299) {
                throw IOException("Error al descargar el APK (HTTP $responseCode).")
            }

            val contentLength = conn.contentLengthLong.takeIf { it > 0L } ?: info.apkSizeBytes
            val buffer = ByteArray(16 * 1024)
            var downloaded = 0L
            var lastReportedBytes = 0L

            onProgress(0L, contentLength)

            conn.inputStream.use { input ->
                FileOutputStream(partFile).use { output ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (downloaded - lastReportedBytes >= 64 * 1024 ||
                            (contentLength > 0L && downloaded >= contentLength)
                        ) {
                            lastReportedBytes = downloaded
                            onProgress(downloaded, contentLength)
                        }
                    }
                    output.flush()
                }
            }

            currentCoroutineContext().ensureActive()
            onProgress(downloaded, contentLength)

            if (downloaded <= MIN_APK_SIZE_BYTES) {
                throw IOException("El archivo descargado está incompleto o dañado.")
            }

            if (targetFile.exists()) {
                targetFile.delete()
            }
            if (!partFile.renameTo(targetFile)) {
                throw IOException("No se pudo preparar el archivo APK para instalar.")
            }
            targetFile
        } catch (t: Throwable) {
            partFile.delete()
            throw t
        } finally {
            conn?.disconnect()
        }
    }

    private fun openWithRedirects(initialUrl: String): HttpURLConnection {
        var currentUrl = initialUrl
        for (attempt in 0..MAX_REDIRECTS) {
            if (!currentUrl.startsWith("https://", ignoreCase = true)) {
                throw IOException("URL de descarga no segura.")
            }
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "GurruMusic-Android/${BuildConfig.VERSION_NAME}")
            }
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                code == HttpURLConnection.HTTP_MOVED_TEMP ||
                code == HttpURLConnection.HTTP_SEE_OTHER ||
                code == 307 ||
                code == 308
            ) {
                val location = conn.getHeaderField("Location")?.trim()
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw IOException("Redirección de descarga inválida.")
                }
                currentUrl = URL(URL(currentUrl), location).toString()
                continue
            }
            return conn
        }
        throw IOException("Demasiadas redirecciones al descargar la actualización.")
    }

    fun canRequestPackageInstalls(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun buildUnknownSourcesSettingsIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            )
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS)
        }
    }

    fun buildInstallIntent(context: Context, apkFile: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun shouldAutoCheck(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        val lastCheck = prefs(context).getLong(KEY_LAST_CHECK_MS, 0L)
        return nowMs - lastCheck >= AUTO_CHECK_INTERVAL_MS
    }

    fun markCheckedNow(context: Context, nowMs: Long = System.currentTimeMillis()) {
        prefs(context).edit().putLong(KEY_LAST_CHECK_MS, nowMs).apply()
    }

    fun isVersionDismissed(context: Context, tagName: String): Boolean {
        val dismissed = prefs(context).getString(KEY_DISMISSED_TAG, null)
        return !dismissed.isNullOrBlank() && dismissed == tagName
    }

    fun dismissVersion(context: Context, tagName: String) {
        prefs(context).edit().putString(KEY_DISMISSED_TAG, tagName).apply()
    }

    fun clearDismissedVersion(context: Context) {
        prefs(context).edit().remove(KEY_DISMISSED_TAG).apply()
    }
}
