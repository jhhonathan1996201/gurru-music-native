package com.gurru.music.data

import android.content.Context
import androidx.annotation.VisibleForTesting
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class YoutubePlayedTrack(
    val track: YoutubeSearchResult,
    val playCount: Int,
    val lastPlayedAtMs: Long
)

/* Historial y conteo de reproducciones de canciones de YouTube para
   alimentar la pestaña "Para ti" (canciones más escuchadas + semilla
   para sugerencias personalizadas). */
object YoutubePlayHistoryRepository {

    private const val FILE_NAME = "play_counts.json"
    private const val MAX_ENTRIES = 100

    private val lock = Any()
    private var historyDir: File? = null

    private val _topPlayed = MutableStateFlow<List<YoutubePlayedTrack>>(emptyList())
    val topPlayed: StateFlow<List<YoutubePlayedTrack>> = _topPlayed.asStateFlow()

    fun init(context: Context) {
        synchronized(lock) {
            if (historyDir != null) return
            val dir = File(context.applicationContext.filesDir, "youtube_history").apply { mkdirs() }
            historyDir = dir
            _topPlayed.value = readLocked(File(dir, FILE_NAME))
        }
    }

    @VisibleForTesting
    internal fun initForTesting(dir: File) {
        synchronized(lock) {
            dir.mkdirs()
            historyDir = dir
            _topPlayed.value = readLocked(File(dir, FILE_NAME))
        }
    }

    fun recordTrack(track: Track, nowMs: Long = System.currentTimeMillis()) {
        if (track.origin != TrackOrigin.YOUTUBE) return
        val vid = track.youtubeId?.takeIf { it.isNotBlank() } ?: return
        recordResult(
            YoutubeSearchResult(
                videoId = vid,
                title = track.title,
                artist = track.artist,
                durationSec = track.durationSec,
                thumbnailUrl = track.artUri,
                album = track.album
            ),
            nowMs = nowMs
        )
    }

    fun recordResult(result: YoutubeSearchResult, nowMs: Long = System.currentTimeMillis()) {
        if (result.videoId.isBlank()) return
        synchronized(lock) {
            val current = _topPlayed.value.toMutableList()
            val existingIdx = current.indexOfFirst { it.track.videoId == result.videoId }
            if (existingIdx >= 0) {
                val old = current[existingIdx]
                val mergedTrack = old.track.copy(
                    title = result.title.ifBlank { old.track.title },
                    artist = result.artist.ifBlank { old.track.artist },
                    durationSec = if (result.durationSec > 0.0) result.durationSec else old.track.durationSec,
                    thumbnailUrl = result.thumbnailUrl ?: old.track.thumbnailUrl,
                    album = result.album.ifBlank { old.track.album }
                )
                current[existingIdx] = YoutubePlayedTrack(
                    track = mergedTrack,
                    playCount = old.playCount + 1,
                    lastPlayedAtMs = nowMs
                )
            } else {
                current.add(
                    YoutubePlayedTrack(
                        track = result,
                        playCount = 1,
                        lastPlayedAtMs = nowMs
                    )
                )
            }
            val sorted = current
                .sortedWith(
                    compareByDescending<YoutubePlayedTrack> { it.playCount }
                        .thenByDescending { it.lastPlayedAtMs }
                )
                .take(MAX_ENTRIES)
            _topPlayed.value = sorted
            saveLocked(sorted)
        }
    }

    fun replaceAll(items: List<YoutubePlayedTrack>) {
        synchronized(lock) {
            val seen = HashSet<String>()
            val cleaned = items
                .filter { it.track.videoId.isNotBlank() && seen.add(it.track.videoId) }
                .map { it.copy(playCount = it.playCount.coerceAtLeast(1)) }
                .sortedWith(
                    compareByDescending<YoutubePlayedTrack> { it.playCount }
                        .thenByDescending { it.lastPlayedAtMs }
                )
                .take(MAX_ENTRIES)
            _topPlayed.value = cleaned
            saveLocked(cleaned)
        }
    }

    private fun readLocked(file: File): List<YoutubePlayedTrack> {
        if (!file.exists()) return emptyList()
        return try {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            val result = ArrayList<YoutubePlayedTrack>(arr.length())
            val seen = HashSet<String>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val vid = obj.optString("videoId").trim()
                if (vid.isBlank() || !seen.add(vid)) continue
                result.add(
                    YoutubePlayedTrack(
                        track = YoutubeSearchResult(
                            videoId = vid,
                            title = obj.optString("title", ""),
                            artist = obj.optString("artist", ""),
                            durationSec = obj.optDouble("durationSec", 0.0),
                            thumbnailUrl = obj.optString("thumbnailUrl", "").takeIf { it.isNotBlank() },
                            album = obj.optString("album", "")
                        ),
                        playCount = obj.optInt("playCount", 1).coerceAtLeast(1),
                        lastPlayedAtMs = obj.optLong("lastPlayedAtMs", 0L)
                    )
                )
            }
            result.sortedWith(
                compareByDescending<YoutubePlayedTrack> { it.playCount }
                    .thenByDescending { it.lastPlayedAtMs }
            )
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveLocked(items: List<YoutubePlayedTrack>) {
        val dir = historyDir ?: return
        try {
            val arr = JSONArray()
            for (item in items) {
                arr.put(JSONObject().apply {
                    put("videoId", item.track.videoId)
                    put("title", item.track.title)
                    put("artist", item.track.artist)
                    put("durationSec", item.track.durationSec)
                    put("thumbnailUrl", item.track.thumbnailUrl ?: "")
                    put("album", item.track.album)
                    put("playCount", item.playCount)
                    put("lastPlayedAtMs", item.lastPlayedAtMs)
                })
            }
            File(dir, FILE_NAME).writeText(arr.toString(), Charsets.UTF_8)
        } catch (_: Exception) {
        }
    }
}
