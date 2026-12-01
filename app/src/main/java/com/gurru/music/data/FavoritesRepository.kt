package com.gurru.music.data

import android.content.Context
import androidx.annotation.VisibleForTesting
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/* Repositorio singleton para las canciones marcadas con "Me gusta".
   Mantiene dos listas completamente separadas y persistidas en disco:
   - local_favorites.json: IDs de canciones locales de la Biblioteca.
   - youtube_favorites.json: canciones de YouTube con todos sus metadatos. */
object FavoritesRepository {

    private const val LOCAL_FILE = "local_favorites.json"
    private const val YOUTUBE_FILE = "youtube_favorites.json"

    private val lock = Any()
    private var favoritesDir: File? = null

    private val _localFavoriteIds = MutableStateFlow<List<String>>(emptyList())
    val localFavoriteIds: StateFlow<List<String>> = _localFavoriteIds.asStateFlow()

    private val _youtubeFavorites = MutableStateFlow<List<YoutubeSearchResult>>(emptyList())
    val youtubeFavorites: StateFlow<List<YoutubeSearchResult>> = _youtubeFavorites.asStateFlow()

    fun init(context: Context) {
        synchronized(lock) {
            if (favoritesDir != null) return
            val dir = File(context.applicationContext.filesDir, "favorites").apply { mkdirs() }
            favoritesDir = dir
            loadAllLocked(dir)
        }
    }

    @VisibleForTesting
    internal fun initForTesting(dir: File) {
        synchronized(lock) {
            dir.mkdirs()
            favoritesDir = dir
            loadAllLocked(dir)
        }
    }

    fun isLocalFavorite(trackId: String): Boolean {
        if (trackId.isBlank()) return false
        return _localFavoriteIds.value.contains(trackId)
    }

    fun toggleLocalFavorite(trackId: String): Boolean {
        if (trackId.isBlank()) return false
        synchronized(lock) {
            val current = _localFavoriteIds.value
            val exists = current.contains(trackId)
            val updated = if (exists) {
                current.filterNot { it == trackId }
            } else {
                listOf(trackId) + current.filterNot { it == trackId }
            }
            _localFavoriteIds.value = updated
            saveLocalLocked(updated)
            return !exists
        }
    }

    fun isYoutubeFavorite(videoId: String): Boolean {
        if (videoId.isBlank()) return false
        return _youtubeFavorites.value.any { it.videoId == videoId }
    }

    fun toggleYoutubeFavorite(item: YoutubeSearchResult): Boolean {
        if (item.videoId.isBlank()) return false
        synchronized(lock) {
            val current = _youtubeFavorites.value
            val exists = current.any { it.videoId == item.videoId }
            val updated = if (exists) {
                current.filterNot { it.videoId == item.videoId }
            } else {
                listOf(item) + current.filterNot { it.videoId == item.videoId }
            }
            _youtubeFavorites.value = updated
            saveYoutubeLocked(updated)
            return !exists
        }
    }

    fun isTrackFavorite(track: Track): Boolean = when (track.origin) {
        TrackOrigin.LOCAL -> isLocalFavorite(track.id)
        TrackOrigin.YOUTUBE -> track.youtubeId?.let { isYoutubeFavorite(it) } ?: false
    }

    fun toggleTrackFavorite(track: Track): Boolean = when (track.origin) {
        TrackOrigin.LOCAL -> toggleLocalFavorite(track.id)
        TrackOrigin.YOUTUBE -> {
            val vid = track.youtubeId
            if (vid.isNullOrBlank()) false
            else toggleYoutubeFavorite(
                YoutubeSearchResult(
                    videoId = vid,
                    title = track.title,
                    artist = track.artist,
                    durationSec = track.durationSec,
                    thumbnailUrl = track.artUri,
                    album = track.album
                )
            )
        }
    }

    fun replaceAll(localIds: List<String>, youtube: List<YoutubeSearchResult>) {
        synchronized(lock) {
            val cleanLocal = localIds.map { it.trim() }.filter { it.isNotBlank() }.distinct()
            val seenYt = HashSet<String>()
            val cleanYt = youtube.filter { it.videoId.isNotBlank() && seenYt.add(it.videoId) }
            _localFavoriteIds.value = cleanLocal
            _youtubeFavorites.value = cleanYt
            saveLocalLocked(cleanLocal)
            saveYoutubeLocked(cleanYt)
        }
    }

    private fun loadAllLocked(dir: File) {
        _localFavoriteIds.value = readLocalLocked(File(dir, LOCAL_FILE))
        _youtubeFavorites.value = readYoutubeLocked(File(dir, YOUTUBE_FILE))
    }

    private fun readLocalLocked(file: File): List<String> {
        if (!file.exists()) return emptyList()
        return try {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            val result = ArrayList<String>(arr.length())
            val seen = HashSet<String>()
            for (i in 0 until arr.length()) {
                val id = arr.optString(i).trim()
                if (id.isNotBlank() && seen.add(id)) {
                    result.add(id)
                }
            }
            result
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveLocalLocked(ids: List<String>) {
        val dir = favoritesDir ?: return
        try {
            val arr = JSONArray()
            for (id in ids) arr.put(id)
            File(dir, LOCAL_FILE).writeText(arr.toString(), Charsets.UTF_8)
        } catch (_: Exception) {
        }
    }

    private fun readYoutubeLocked(file: File): List<YoutubeSearchResult> {
        if (!file.exists()) return emptyList()
        return try {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            val result = ArrayList<YoutubeSearchResult>(arr.length())
            val seen = HashSet<String>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val vid = obj.optString("videoId").trim()
                if (vid.isBlank() || !seen.add(vid)) continue
                result.add(
                    YoutubeSearchResult(
                        videoId = vid,
                        title = obj.optString("title", ""),
                        artist = obj.optString("artist", ""),
                        durationSec = obj.optDouble("durationSec", 0.0),
                        thumbnailUrl = obj.optString("thumbnailUrl", "").takeIf { it.isNotBlank() },
                        album = obj.optString("album", "")
                    )
                )
            }
            result
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveYoutubeLocked(items: List<YoutubeSearchResult>) {
        val dir = favoritesDir ?: return
        try {
            val arr = JSONArray()
            for (item in items) {
                arr.put(JSONObject().apply {
                    put("videoId", item.videoId)
                    put("title", item.title)
                    put("artist", item.artist)
                    put("durationSec", item.durationSec)
                    put("thumbnailUrl", item.thumbnailUrl ?: "")
                    put("album", item.album)
                })
            }
            File(dir, YOUTUBE_FILE).writeText(arr.toString(), Charsets.UTF_8)
        } catch (_: Exception) {
        }
    }
}
