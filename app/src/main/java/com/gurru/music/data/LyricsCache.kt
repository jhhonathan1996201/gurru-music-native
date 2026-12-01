package com.gurru.music.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/* Caché de letras en el almacenamiento interno de la app
   (filesDir/lyrics/), para que las letras se vean sin internet.
   Cada letra se guarda como un JSON indexado por artista + título.
   Se llena sola: al ver una letra, al terminar una descarga y al
   bajar las letras de la Biblioteca desde Ajustes. */
object LyricsCache {

    private var lyricsDir: File? = null

    fun init(context: Context) {
        if (lyricsDir != null) return
        lyricsDir = File(context.applicationContext.filesDir, "lyrics").apply { mkdirs() }
    }

    @androidx.annotation.VisibleForTesting
    internal fun initForTesting(dir: File) {
        dir.mkdirs()
        lyricsDir = dir
    }

    fun formatAsLrc(lyrics: LyricsData): String {
        val sb = StringBuilder()
        if (lyrics.title.isNotBlank()) sb.append("[ti:${lyrics.title}]\n")
        if (lyrics.artist.isNotBlank()) sb.append("[ar:${lyrics.artist}]\n")
        for (line in lyrics.lines) {
            if (lyrics.isSynced && line.timeMs >= 0L) {
                val totalSec = line.timeMs / 1000L
                val min = totalSec / 60L
                val sec = totalSec % 60L
                val cs = (line.timeMs % 1000L) / 10L
                sb.append("[%02d:%02d.%02d]%s\n".format(min, sec, cs, line.text))
            } else {
                sb.append(line.text).append('\n')
            }
        }
        return sb.toString()
    }

    /* Clave estable normalizada para una canción: MD5 de "artista|título"
       normalizados (sin acentos/mayúsculas/signos) para evitar duplicados. */
    fun keyFor(artist: String, title: String): String {
        val normArtist = normalizeForMatch(artist).ifBlank { artist.lowercase().trim() }
        val normTitle = normalizeForMatch(title).ifBlank { title.lowercase().trim() }
        val raw = "$normArtist|$normTitle"
        val md = MessageDigest.getInstance("MD5")
        val bytes = md.digest(raw.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun legacyKeyFor(artist: String, title: String): String {
        val raw = "${artist.lowercase().trim()}|${title.lowercase().trim()}"
        val md = MessageDigest.getInstance("MD5")
        val bytes = md.digest(raw.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun findLyricsFile(dir: File, artist: String, title: String): File? {
        val primary = File(dir, "${keyFor(artist, title)}.json")
        if (primary.exists()) return primary
        val legacy = File(dir, "${legacyKeyFor(artist, title)}.json")
        if (legacy.exists()) return legacy
        return null
    }

    fun get(artist: String, title: String): LyricsData? {
        val dir = lyricsDir ?: return null
        return try {
            val file = findLyricsFile(dir, artist, title) ?: return null
            val obj = JSONObject(file.readText(Charsets.UTF_8))
            val lines = mutableListOf<LyricLine>()
            val arr = obj.optJSONArray("lines") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                lines.add(LyricLine(timeMs = o.optLong("t", -1L), text = o.optString("x", "")))
            }
            if (lines.isEmpty()) return null
            LyricsData(
                title = obj.optString("title", title),
                artist = obj.optString("artist", artist),
                lines = lines,
                isSynced = obj.optBoolean("isSynced", false),
                source = obj.optString("source", "")
            )
        } catch (_: Exception) {
            null
        }
    }

    /* Guarda la letra indexada por el artista y título normalizados.
       Si ya existe un archivo previo, lo actualiza sin crear duplicados. */
    fun save(artist: String, title: String, lyrics: LyricsData) {
        val dir = lyricsDir ?: return
        try {
            val obj = JSONObject().apply {
                put("title", lyrics.title)
                put("artist", lyrics.artist)
                put("source", lyrics.source)
                put("isSynced", lyrics.isSynced)
                val arr = JSONArray()
                for (line in lyrics.lines) {
                    arr.put(JSONObject().apply {
                        put("t", line.timeMs)
                        put("x", line.text)
                    })
                }
                put("lines", arr)
            }
            val primaryKey = keyFor(artist, title)
            val file = File(dir, "$primaryKey.json")
            file.writeText(obj.toString(), Charsets.UTF_8)
            // Eliminar archivo legacy si tenía otra clave para no duplicar en count()
            val legacyKey = legacyKeyFor(artist, title)
            if (legacyKey != primaryKey) {
                File(dir, "$legacyKey.json").takeIf { it.exists() }?.delete()
            }
        } catch (_: Exception) {
        }
    }

    fun has(artist: String, title: String): Boolean {
        val dir = lyricsDir ?: return false
        return findLyricsFile(dir, artist, title) != null
    }

    fun getOffsetMs(artist: String, title: String): Long {
        val dir = lyricsDir ?: return 0L
        return try {
            val file = File(dir, "${keyFor(artist, title)}.offset")
            if (!file.exists()) return 0L
            file.readText(Charsets.UTF_8).trim().toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        }
    }

    fun saveOffsetMs(artist: String, title: String, offsetMs: Long) {
        val dir = lyricsDir ?: return
        try {
            val file = File(dir, "${keyFor(artist, title)}.offset")
            if (offsetMs == 0L) {
                if (file.exists()) file.delete()
            } else {
                file.writeText(offsetMs.toString(), Charsets.UTF_8)
            }
        } catch (_: Exception) {
        }
    }

    fun exportOffsets(): Map<String, Long> {
        val dir = lyricsDir ?: return emptyMap()
        return try {
            val result = LinkedHashMap<String, Long>()
            dir.listFiles()?.forEach { f ->
                if (f.name.endsWith(".offset")) {
                    val key = f.name.removeSuffix(".offset")
                    val value = f.readText(Charsets.UTF_8).trim().toLongOrNull()
                    if (key.isNotBlank() && value != null && value != 0L) {
                        result[key] = value
                    }
                }
            }
            result
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun importOffsets(offsets: Map<String, Long>) {
        val dir = lyricsDir ?: return
        try {
            dir.listFiles()?.forEach { f ->
                if (f.name.endsWith(".offset")) {
                    f.delete()
                }
            }
            for ((key, value) in offsets) {
                if (key.isNotBlank() && key.all { it.isLetterOrDigit() } && value != 0L) {
                    File(dir, "$key.offset")
                        .writeText(value.coerceIn(-30_000L, 30_000L).toString(), Charsets.UTF_8)
                }
            }
        } catch (_: Exception) {
        }
    }

    fun count(): Int {
        val dir = lyricsDir ?: return 0
        return try {
            dir.listFiles()?.count { it.name.endsWith(".json") } ?: 0
        } catch (_: Exception) {
            0
        }
    }
}
