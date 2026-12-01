package com.gurru.music.data

import android.content.Context
import androidx.annotation.VisibleForTesting
import com.gurru.music.player.RepeatMode
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class SavedPlaybackState(
    val queue: List<Track>,
    val currentIndex: Int,
    val positionMs: Long,
    val shuffle: Boolean,
    val repeatMode: RepeatMode
)

/* Persiste la cola y la pista actual en disco para que, si el sistema
   cierra el proceso mientras está en pausa o segundo plano, al volver a
   abrir la app siga mostrando lo que estabas escuchando y listo para reanudar. */
object PlaybackStateStore {

    private const val FILE_NAME = "playback_state.json"
    private val lock = Any()
    private var stateDir: File? = null

    fun init(context: Context) {
        synchronized(lock) {
            if (stateDir != null) return
            stateDir = context.applicationContext.filesDir
        }
    }

    @VisibleForTesting
    internal fun initForTesting(dir: File) {
        synchronized(lock) {
            dir.mkdirs()
            stateDir = dir
        }
    }

    fun save(state: SavedPlaybackState) {
        synchronized(lock) {
            val dir = stateDir ?: return
            if (state.queue.isEmpty() || state.currentIndex !in state.queue.indices) {
                clearLocked(dir)
                return
            }
            try {
                val tracksArr = JSONArray()
                // Limitar a máximo 120 pistas para mantener el JSON ligero
                val capped = state.queue.take(120)
                val safeIndex = state.currentIndex.coerceIn(0, capped.lastIndex)
                for (t in capped) {
                    tracksArr.put(JSONObject().apply {
                        put("id", t.id)
                        put("title", t.title)
                        put("artist", t.artist)
                        put("album", t.album)
                        put("durationSec", t.durationSec)
                        put("artUri", t.artUri ?: "")
                        // Para YouTube no guardamos URLs efímeras; se resuelven frescas al dar Play
                        put("audioUri", if (t.origin == TrackOrigin.LOCAL) t.audioUri else "")
                        put("folder", t.folder)
                        put("origin", t.origin.name)
                        put("youtubeId", t.youtubeId ?: "")
                        put("dateAddedSec", t.dateAddedSec)
                    })
                }
                val root = JSONObject().apply {
                    put("currentIndex", safeIndex)
                    put("positionMs", state.positionMs.coerceAtLeast(0L))
                    put("shuffle", state.shuffle)
                    put("repeatMode", state.repeatMode.name)
                    put("queue", tracksArr)
                }
                File(dir, FILE_NAME).writeText(root.toString(), Charsets.UTF_8)
            } catch (_: Exception) {
            }
        }
    }

    fun load(): SavedPlaybackState? {
        synchronized(lock) {
            val dir = stateDir ?: return null
            val file = File(dir, FILE_NAME)
            if (!file.exists()) return null
            return try {
                val root = JSONObject(file.readText(Charsets.UTF_8))
                val arr = root.optJSONArray("queue") ?: return null
                val queue = ArrayList<Track>(arr.length())
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id").trim()
                    if (id.isBlank()) continue
                    val originStr = o.optString("origin", TrackOrigin.LOCAL.name)
                    val origin = try {
                        TrackOrigin.valueOf(originStr)
                    } catch (_: Exception) {
                        TrackOrigin.LOCAL
                    }
                    queue.add(
                        Track(
                            id = id,
                            title = o.optString("title", ""),
                            artist = o.optString("artist", ""),
                            album = o.optString("album", ""),
                            durationSec = o.optDouble("durationSec", 0.0),
                            artUri = o.optString("artUri", "").takeIf { it.isNotBlank() },
                            audioUri = o.optString("audioUri", ""),
                            folder = o.optString("folder", ""),
                            origin = origin,
                            youtubeId = o.optString("youtubeId", "").takeIf { it.isNotBlank() },
                            dateAddedSec = o.optLong("dateAddedSec", 0L)
                        )
                    )
                }
                if (queue.isEmpty()) return null
                val idx = root.optInt("currentIndex", 0).coerceIn(queue.indices)
                val pos = root.optLong("positionMs", 0L).coerceAtLeast(0L)
                val shuffle = root.optBoolean("shuffle", false)
                val repeat = try {
                    RepeatMode.valueOf(root.optString("repeatMode", RepeatMode.OFF.name))
                } catch (_: Exception) {
                    RepeatMode.OFF
                }
                SavedPlaybackState(
                    queue = queue,
                    currentIndex = idx,
                    positionMs = pos,
                    shuffle = shuffle,
                    repeatMode = repeat
                )
            } catch (_: Exception) {
                null
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            val dir = stateDir ?: return
            clearLocked(dir)
        }
    }

    fun exportJsonString(): String? {
        synchronized(lock) {
            val dir = stateDir ?: return null
            val file = File(dir, FILE_NAME)
            if (!file.exists()) return null
            return try {
                val text = file.readText(Charsets.UTF_8).trim()
                if (text.isBlank()) null else {
                    JSONObject(text)
                    text
                }
            } catch (_: Exception) {
                null
            }
        }
    }

    fun importJsonString(rawJson: String?) {
        synchronized(lock) {
            val dir = stateDir ?: return
            if (rawJson.isNullOrBlank()) {
                clearLocked(dir)
                return
            }
            try {
                val obj = JSONObject(rawJson)
                File(dir, FILE_NAME).writeText(obj.toString(), Charsets.UTF_8)
            } catch (_: Exception) {
            }
        }
    }

    private fun clearLocked(dir: File) {
        try {
            File(dir, FILE_NAME).delete()
        } catch (_: Exception) {
        }
    }
}
