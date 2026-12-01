package com.gurru.music.data

import android.content.Context
import android.os.Build
import androidx.annotation.VisibleForTesting
import com.gurru.music.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

enum class FeedbackCategory(val label: String) {
    BUG("Error / Fallo"),
    SUGGESTION("Sugerencia"),
    IMPROVEMENT("Mejora"),
    OTHER("Otro")
}

data class FeedbackEntry(
    val id: String,
    val category: FeedbackCategory,
    val rating: Int,
    val message: String,
    val includeDiagnostics: Boolean,
    val appVersion: String,
    val deviceInfo: String,
    val createdAtMs: Long,
    val sent: Boolean = false
)

sealed class FeedbackSendResult {
    object Sent : FeedbackSendResult()
    data class Failed(val userMessage: String) : FeedbackSendResult()
}

/* Repositorio de retroalimentación (Feedback) en Ajustes.
   Guarda los comentarios del usuario en disco, permite enviarlos en segundo
   plano al desarrollador sin mostrar el correo destino y conserva un
   resumen compatible para respaldo. */
object FeedbackRepository {

    private const val FILE_NAME = "entries.json"
    private const val MAX_ENTRIES = 50
    private const val RECIPIENT_B64 = "amhoaGhvbmF0aGFuLjE5OTYuMjBAZ21haWwuY29t"
    private const val SEND_FAILED_MSG =
        "Se guardó localmente, pero no se pudo enviar ahora. Revisa tu conexión e inténtalo de nuevo."

    private val lock = Any()
    private var feedbackDir: File? = null
    private var appFilesDir: File? = null

    @VisibleForTesting
    internal var remoteSender: (suspend (FeedbackEntry, String) -> Boolean)? = null

    private val _entries = MutableStateFlow<List<FeedbackEntry>>(emptyList())
    val entries: StateFlow<List<FeedbackEntry>> = _entries.asStateFlow()

    fun init(context: Context) {
        synchronized(lock) {
            if (feedbackDir != null) return
            val files = context.applicationContext.filesDir
            appFilesDir = files
            val dir = File(files, "feedback").apply { mkdirs() }
            feedbackDir = dir
            _entries.value = readLocked(File(dir, FILE_NAME))
        }
    }

    @VisibleForTesting
    internal fun initForTesting(dir: File, filesRoot: File = dir) {
        synchronized(lock) {
            dir.mkdirs()
            appFilesDir = filesRoot
            feedbackDir = dir
            _entries.value = readLocked(File(dir, FILE_NAME))
        }
    }

    fun hasRecentCrashLog(): Boolean {
        val root = appFilesDir ?: return false
        val crashFile = File(root, "last_crash.txt")
        return crashFile.exists() && crashFile.length() > 0L
    }

    fun readRecentCrashLog(maxChars: Int = 1500): String? {
        val root = appFilesDir ?: return null
        val crashFile = File(root, "last_crash.txt")
        if (!crashFile.exists()) return null
        return try {
            val text = crashFile.readText(Charsets.UTF_8).trim()
            if (text.isBlank()) null else text.take(maxChars)
        } catch (_: Exception) {
            null
        }
    }

    fun submit(
        category: FeedbackCategory,
        rating: Int,
        message: String,
        includeDiagnostics: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): FeedbackEntry? {
        val cleanMsg = message.trim()
        if (cleanMsg.isEmpty()) return null
        synchronized(lock) {
            val entry = FeedbackEntry(
                id = "fb-${UUID.randomUUID()}",
                category = category,
                rating = rating.coerceIn(1, 5),
                message = cleanMsg,
                includeDiagnostics = includeDiagnostics,
                appVersion = BuildConfig.VERSION_NAME,
                deviceInfo = "${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, SDK ${Build.VERSION.SDK_INT})",
                createdAtMs = nowMs
            )
            val updated = (listOf(entry) + _entries.value).take(MAX_ENTRIES)
            _entries.value = updated
            saveLocked(updated)
            return entry
        }
    }

    fun delete(id: String) {
        synchronized(lock) {
            val updated = _entries.value.filterNot { it.id == id }
            _entries.value = updated
            saveLocked(updated)
        }
    }

    fun replaceAll(newEntries: List<FeedbackEntry>) {
        synchronized(lock) {
            val seen = HashSet<String>()
            val cleaned = newEntries.filter { it.id.isNotBlank() && it.message.isNotBlank() && seen.add(it.id) }
                .take(MAX_ENTRIES)
            _entries.value = cleaned
            saveLocked(cleaned)
        }
    }

    suspend fun sendToDeveloper(entry: FeedbackEntry): FeedbackSendResult {
        val recipient = decodeRecipient()
        if (recipient.isBlank()) {
            return FeedbackSendResult.Failed(SEND_FAILED_MSG)
        }

        val delivered = try {
            val customSender = remoteSender
            if (customSender != null) {
                customSender.invoke(entry, recipient)
            } else {
                sendViaFormSubmit(entry, recipient)
            }
        } catch (_: Exception) {
            false
        }

        if (delivered) {
            markSent(entry.id)
            return FeedbackSendResult.Sent
        }
        return FeedbackSendResult.Failed(SEND_FAILED_MSG)
    }

    private fun markSent(id: String) {
        synchronized(lock) {
            var changed = false
            val updated = _entries.value.map {
                if (it.id == id && !it.sent) {
                    changed = true
                    it.copy(sent = true)
                } else {
                    it
                }
            }
            if (changed) {
                _entries.value = updated
                saveLocked(updated)
            }
        }
    }

    private suspend fun sendViaFormSubmit(entry: FeedbackEntry, recipient: String): Boolean =
        withContext(Dispatchers.IO) {
            val url = URL("https://formsubmit.co/ajax/$recipient")
            val conn = url.openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "POST"
                conn.connectTimeout = 15_000
                conn.readTimeout = 15_000
                conn.doOutput = true
                conn.doInput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                conn.setRequestProperty("Accept", "application/json")
                conn.setRequestProperty("Origin", "https://gurrumusic.app")
                conn.setRequestProperty("Referer", "https://gurrumusic.app/feedback")
                conn.setRequestProperty("User-Agent", "GurruMusic-Android/${BuildConfig.VERSION_NAME}")

                val crashText = if (entry.includeDiagnostics) {
                    readRecentCrashLog() ?: "Sin fallos recientes"
                } else {
                    "No incluido"
                }

                val payload = JSONObject().apply {
                    put("_subject", "Gurru Music Feedback (${entry.category.label}) - ${entry.rating}/5")
                    put("_template", "table")
                    put("_captcha", "false")
                    put("categoria", entry.category.label)
                    put("calificacion", "${entry.rating}/5")
                    put("mensaje", entry.message)
                    put("version", entry.appVersion)
                    put("dispositivo", if (entry.includeDiagnostics) entry.deviceInfo else "No incluido")
                    put("diagnostico", crashText)
                }

                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(payload.toString())
                    writer.flush()
                }

                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
                val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (code !in 200..299) return@withContext false
                val obj = try { JSONObject(body) } catch (_: Exception) { null }
                val rawSuccess = obj?.opt("success")?.toString()?.lowercase(Locale.US)
                rawSuccess == "true" || rawSuccess == "success"
            } catch (_: Exception) {
                false
            } finally {
                conn.disconnect()
            }
        }

    private fun decodeRecipient(): String = decodeBase64Utf8(RECIPIENT_B64).trim()

    private fun decodeBase64Utf8(input: String): String {
        val clean = input.trim()
        if (clean.isEmpty()) return ""
        val out = ByteArrayOutputStream()
        var buffer = 0
        var bitsCollected = 0
        for (ch in clean) {
            if (ch == '=') break
            val value = when (ch) {
                in 'A'..'Z' -> ch.code - 'A'.code
                in 'a'..'z' -> ch.code - 'a'.code + 26
                in '0'..'9' -> ch.code - '0'.code + 52
                '+' -> 62
                '/' -> 63
                else -> continue
            }
            buffer = (buffer shl 6) or value
            bitsCollected += 6
            if (bitsCollected >= 8) {
                bitsCollected -= 8
                out.write((buffer shr bitsCollected) and 0xFF)
            }
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    fun formatForShare(entry: FeedbackEntry): String {
        val dateStr = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
            .format(Date(entry.createdAtMs))
        val stars = "★".repeat(entry.rating) + "☆".repeat(5 - entry.rating)
        val sb = StringBuilder()
        sb.appendLine("Gurru Music — Feedback")
        sb.appendLine("Categoría: ${entry.category.label}")
        sb.appendLine("Calificación: $stars (${entry.rating}/5)")
        sb.appendLine("Fecha: $dateStr")
        sb.appendLine()
        sb.appendLine(entry.message)
        if (entry.includeDiagnostics) {
            sb.appendLine()
            sb.appendLine("--- Diagnóstico ---")
            sb.appendLine("Versión: ${entry.appVersion}")
            sb.appendLine("Dispositivo: ${entry.deviceInfo}")
            val crash = readRecentCrashLog()
            if (!crash.isNullOrBlank()) {
                sb.appendLine("Último registro de fallo:")
                sb.appendLine(crash)
            }
        }
        return sb.toString().trim()
    }

    private fun readLocked(file: File): List<FeedbackEntry> {
        if (!file.exists()) return emptyList()
        return try {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            val result = ArrayList<FeedbackEntry>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").trim()
                val msg = obj.optString("message").trim()
                if (id.isBlank() || msg.isBlank()) continue
                val cat = try {
                    FeedbackCategory.valueOf(obj.optString("category", FeedbackCategory.SUGGESTION.name))
                } catch (_: Exception) {
                    FeedbackCategory.OTHER
                }
                result.add(
                    FeedbackEntry(
                        id = id,
                        category = cat,
                        rating = obj.optInt("rating", 5).coerceIn(1, 5),
                        message = msg,
                        includeDiagnostics = obj.optBoolean("includeDiagnostics", true),
                        appVersion = obj.optString("appVersion", ""),
                        deviceInfo = obj.optString("deviceInfo", ""),
                        createdAtMs = obj.optLong("createdAtMs", 0L),
                        sent = obj.optBoolean("sent", false)
                    )
                )
            }
            result
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveLocked(entries: List<FeedbackEntry>) {
        val dir = feedbackDir ?: return
        try {
            val arr = JSONArray()
            for (e in entries) {
                arr.put(JSONObject().apply {
                    put("id", e.id)
                    put("category", e.category.name)
                    put("rating", e.rating)
                    put("message", e.message)
                    put("includeDiagnostics", e.includeDiagnostics)
                    put("appVersion", e.appVersion)
                    put("deviceInfo", e.deviceInfo)
                    put("createdAtMs", e.createdAtMs)
                    put("sent", e.sent)
                })
            }
            File(dir, FILE_NAME).writeText(arr.toString(), Charsets.UTF_8)
        } catch (_: Exception) {
        }
    }
}
