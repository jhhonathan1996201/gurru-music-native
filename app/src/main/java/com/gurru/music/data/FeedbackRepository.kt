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
    val sent: Boolean = false,
    val ticketId: String? = null,
    val contactEmail: String = "",
    val contextSummary: String = "",
    val screenshotPath: String? = null
)

sealed class FeedbackSendResult {
    data class Sent(val ticketId: String) : FeedbackSendResult()
    data class QueuedOffline(val userMessage: String) : FeedbackSendResult()
}

/* Repositorio de retroalimentación profesional:
   - Guarda localmente cada reporte con opcional captura comprimida.
   - Envía al endpoint de Cloudflare Worker (sin correo destino en el APK).
   - Recibe folio #GM-XXXXXX y soporta reintento automático offline via WorkManager. */
object FeedbackRepository {

    private const val FILE_NAME = "entries.json"
    private const val ATTACHMENTS_DIR = "attachments"
    private const val MAX_ENTRIES = 50
    private const val QUEUED_OFFLINE_MSG =
        "Tu reporte quedó guardado en cola y se enviará automáticamente en cuanto recuperes conexión."
    private const val RATE_LIMITED_MSG =
        "Has enviado varios reportes seguidos. Quedó guardado en cola y se reintentará automáticamente más tarde."

    private val lock = Any()
    private var feedbackDir: File? = null
    private var appFilesDir: File? = null

    @VisibleForTesting
    internal var remoteSender: (suspend (FeedbackEntry) -> String?)? = null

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

    fun buildPlaybackContextSummary(
        originName: String?,
        isPlaying: Boolean,
        queueSize: Int
    ): String {
        val playbackPart = if (originName.isNullOrBlank()) {
            "Sin pista activa"
        } else {
            val state = if (isPlaying) "Reproduciendo" else "En pausa"
            "$originName · $state · Cola: $queueSize"
        }
        return "$playbackPart · Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})"
    }

    fun submit(
        category: FeedbackCategory,
        rating: Int,
        message: String,
        includeDiagnostics: Boolean,
        contactEmail: String = "",
        contextSummary: String = "",
        screenshotJpegBytes: ByteArray? = null,
        nowMs: Long = System.currentTimeMillis()
    ): FeedbackEntry? {
        val cleanMsg = message.trim()
        if (cleanMsg.isEmpty()) return null
        val cleanEmail = contactEmail.trim().take(254)
        val cleanContext = if (includeDiagnostics) contextSummary.trim().take(300) else ""

        synchronized(lock) {
            val entryId = "fb-${UUID.randomUUID()}"
            var savedScreenshotPath: String? = null
            val dir = feedbackDir
            if (dir != null && screenshotJpegBytes != null && screenshotJpegBytes.isNotEmpty()) {
                try {
                    val attDir = File(dir, ATTACHMENTS_DIR).apply { mkdirs() }
                    val file = File(attDir, "$entryId.jpg")
                    file.writeBytes(screenshotJpegBytes)
                    savedScreenshotPath = file.absolutePath
                } catch (_: Exception) {
                    savedScreenshotPath = null
                }
            }

            val entry = FeedbackEntry(
                id = entryId,
                category = category,
                rating = rating.coerceIn(1, 5),
                message = cleanMsg,
                includeDiagnostics = includeDiagnostics,
                appVersion = BuildConfig.VERSION_NAME,
                deviceInfo = "${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, SDK ${Build.VERSION.SDK_INT})",
                createdAtMs = nowMs,
                sent = false,
                ticketId = null,
                contactEmail = cleanEmail,
                contextSummary = cleanContext,
                screenshotPath = savedScreenshotPath
            )
            val updated = (listOf(entry) + _entries.value).take(MAX_ENTRIES)
            _entries.value = updated
            saveLocked(updated)
            return entry
        }
    }

    fun pendingEntries(): List<FeedbackEntry> =
        _entries.value.filter { !it.sent }

    fun delete(id: String) {
        synchronized(lock) {
            val removed = _entries.value.firstOrNull { it.id == id }
            removed?.screenshotPath?.let { path ->
                runCatching { File(path).delete() }
            }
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
        val existingTicket = entry.ticketId?.takeIf { entry.sent && it.isNotBlank() }
        if (existingTicket != null) {
            return FeedbackSendResult.Sent(existingTicket)
        }

        val customSender = remoteSender
        if (customSender != null) {
            val ticket = try {
                customSender.invoke(entry)?.trim()?.takeIf { it.isNotEmpty() }
            } catch (_: Exception) {
                null
            }
            return if (ticket != null) {
                markSent(entry.id, ticket)
                FeedbackSendResult.Sent(ticket)
            } else {
                FeedbackSendResult.QueuedOffline(QUEUED_OFFLINE_MSG)
            }
        }

        val endpoint = BuildConfig.FEEDBACK_ENDPOINT_URL.trim()
        if (endpoint.isEmpty()) {
            return FeedbackSendResult.QueuedOffline(QUEUED_OFFLINE_MSG)
        }

        return when (val outcome = sendToWorkerEndpoint(entry, endpoint)) {
            is WorkerOutcome.Success -> {
                markSent(entry.id, outcome.ticketId)
                FeedbackSendResult.Sent(outcome.ticketId)
            }
            WorkerOutcome.RateLimited -> FeedbackSendResult.QueuedOffline(RATE_LIMITED_MSG)
            WorkerOutcome.Failed -> FeedbackSendResult.QueuedOffline(QUEUED_OFFLINE_MSG)
        }
    }

    private fun markSent(id: String, ticketId: String) {
        synchronized(lock) {
            var changed = false
            val updated = _entries.value.map {
                if (it.id == id && (!it.sent || it.ticketId != ticketId)) {
                    changed = true
                    it.copy(sent = true, ticketId = ticketId)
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

    private sealed class WorkerOutcome {
        data class Success(val ticketId: String) : WorkerOutcome()
        object RateLimited : WorkerOutcome()
        object Failed : WorkerOutcome()
    }

    private suspend fun sendToWorkerEndpoint(entry: FeedbackEntry, endpoint: String): WorkerOutcome =
        withContext(Dispatchers.IO) {
            val conn = (URL(endpoint).openConnection() as HttpURLConnection)
            try {
                conn.requestMethod = "POST"
                conn.connectTimeout = 15_000
                conn.readTimeout = 20_000
                conn.doOutput = true
                conn.doInput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                conn.setRequestProperty("Accept", "application/json")
                conn.setRequestProperty("User-Agent", "GurruMusic-Android/${BuildConfig.VERSION_NAME}")
                val appKey = BuildConfig.FEEDBACK_APP_KEY.trim()
                if (appKey.isNotEmpty()) {
                    conn.setRequestProperty("X-Gurru-App-Key", appKey)
                }

                val screenshotBase64 = entry.screenshotPath?.let { path ->
                    runCatching {
                        val f = File(path)
                        if (f.exists() && f.length() in 1L..380_000L) {
                            encodeBase64(f.readBytes())
                        } else null
                    }.getOrNull()
                }

                val payload = JSONObject().apply {
                    put("clientRef", entry.id)
                    put("category", entry.category.name)
                    put("rating", entry.rating)
                    put("message", entry.message)
                    if (entry.contactEmail.isNotBlank()) {
                        put("contactEmail", entry.contactEmail)
                    }
                    put("includeDiagnostics", entry.includeDiagnostics)
                    if (entry.includeDiagnostics) {
                        put("appVersion", entry.appVersion)
                        put("deviceInfo", entry.deviceInfo)
                        if (entry.contextSummary.isNotBlank()) {
                            put("contextSummary", entry.contextSummary)
                        }
                        readRecentCrashLog()?.let { put("crashLog", it) }
                    }
                    if (!screenshotBase64.isNullOrBlank()) {
                        put("screenshotBase64", screenshotBase64)
                        put("screenshotMime", "image/jpeg")
                    }
                }

                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(payload.toString())
                    writer.flush()
                }

                val code = conn.responseCode
                if (code == 429) return@withContext WorkerOutcome.RateLimited
                if (code !in 200..299) return@withContext WorkerOutcome.Failed

                val body = conn.inputStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                val obj = try { JSONObject(body) } catch (_: Exception) { null } ?: return@withContext WorkerOutcome.Failed
                val ok = obj.optBoolean("ok", false)
                val ticketId = obj.optString("ticketId", "").trim()
                if (ok && ticketId.isNotEmpty()) {
                    WorkerOutcome.Success(ticketId)
                } else {
                    WorkerOutcome.Failed
                }
            } catch (_: Exception) {
                WorkerOutcome.Failed
            } finally {
                conn.disconnect()
            }
        }

    internal fun encodeBase64(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val table = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val sb = StringBuilder(((bytes.size + 2) / 3) * 4)
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            val hasB1 = i + 1 < bytes.size
            val hasB2 = i + 2 < bytes.size
            val b1 = if (hasB1) (bytes[i + 1].toInt() and 0xFF) else 0
            val b2 = if (hasB2) (bytes[i + 2].toInt() and 0xFF) else 0
            val triple = (b0 shl 16) or (b1 shl 8) or b2
            sb.append(table[(triple ushr 18) and 0x3F])
            sb.append(table[(triple ushr 12) and 0x3F])
            sb.append(if (hasB1) table[(triple ushr 6) and 0x3F] else '=')
            sb.append(if (hasB2) table[triple and 0x3F] else '=')
            i += 3
        }
        return sb.toString()
    }

    fun formatForShare(entry: FeedbackEntry): String {
        val dateStr = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
            .format(Date(entry.createdAtMs))
        val stars = "★".repeat(entry.rating) + "☆".repeat(5 - entry.rating)
        val sb = StringBuilder()
        sb.appendLine("Gurru Music — Feedback")
        entry.ticketId?.takeIf { it.isNotBlank() }?.let { sb.appendLine("Folio: #$it") }
        sb.appendLine("Categoría: ${entry.category.label}")
        sb.appendLine("Calificación: $stars (${entry.rating}/5)")
        sb.appendLine("Fecha: $dateStr")
        if (entry.contactEmail.isNotBlank()) {
            sb.appendLine("Contacto: ${entry.contactEmail}")
        }
        sb.appendLine()
        sb.appendLine(entry.message)
        if (entry.includeDiagnostics) {
            sb.appendLine()
            sb.appendLine("--- Diagnóstico ---")
            sb.appendLine("Versión: ${entry.appVersion}")
            sb.appendLine("Dispositivo: ${entry.deviceInfo}")
            if (entry.contextSummary.isNotBlank()) {
                sb.appendLine("Contexto: ${entry.contextSummary}")
            }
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
                        sent = obj.optBoolean("sent", false),
                        ticketId = obj.optString("ticketId", "").takeIf { it.isNotBlank() },
                        contactEmail = obj.optString("contactEmail", ""),
                        contextSummary = obj.optString("contextSummary", ""),
                        screenshotPath = obj.optString("screenshotPath", "").takeIf { it.isNotBlank() }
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
                    if (!e.ticketId.isNullOrBlank()) put("ticketId", e.ticketId)
                    if (e.contactEmail.isNotBlank()) put("contactEmail", e.contactEmail)
                    if (e.contextSummary.isNotBlank()) put("contextSummary", e.contextSummary)
                    if (!e.screenshotPath.isNullOrBlank()) put("screenshotPath", e.screenshotPath)
                })
            }
            File(dir, FILE_NAME).writeText(arr.toString(), Charsets.UTF_8)
        } catch (_: Exception) {
        }
    }
}
