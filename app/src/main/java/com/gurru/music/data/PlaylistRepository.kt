package com.gurru.music.data

import android.content.Context
import androidx.annotation.VisibleForTesting
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/* Playlist creada por el usuario para música local (Biblioteca). */
data class LocalPlaylist(
    val id: String,
    val name: String,
    val trackIds: List<String> = emptyList()
)

/* Playlist creada por el usuario para canciones online (YouTube). */
data class YoutubePlaylist(
    val id: String,
    val name: String,
    val tracks: List<YoutubeSearchResult> = emptyList()
)

/* Repositorio singleton que persiste las playlists personalizadas de
   música local y de YouTube en archivos JSON separados. */
object PlaylistRepository {

    private const val LOCAL_PLAYLISTS_FILE = "local_playlists.json"
    private const val YOUTUBE_PLAYLISTS_FILE = "youtube_playlists.json"

    private val lock = Any()
    private var playlistsDir: File? = null

    private val _localPlaylists = MutableStateFlow<List<LocalPlaylist>>(emptyList())
    val localPlaylists: StateFlow<List<LocalPlaylist>> = _localPlaylists.asStateFlow()

    private val _youtubePlaylists = MutableStateFlow<List<YoutubePlaylist>>(emptyList())
    val youtubePlaylists: StateFlow<List<YoutubePlaylist>> = _youtubePlaylists.asStateFlow()

    fun init(context: Context) {
        synchronized(lock) {
            if (playlistsDir != null) return
            val dir = File(context.applicationContext.filesDir, "playlists").apply { mkdirs() }
            playlistsDir = dir
            loadAllLocked(dir)
        }
    }

    @VisibleForTesting
    internal fun initForTesting(dir: File) {
        synchronized(lock) {
            dir.mkdirs()
            playlistsDir = dir
            loadAllLocked(dir)
        }
    }

    // ── Playlists Locales ─────────────────────────────────────────────────────

    fun createLocalPlaylist(name: String): LocalPlaylist? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        synchronized(lock) {
            val existing = _localPlaylists.value
            val created = LocalPlaylist(
                id = "lp-${UUID.randomUUID()}",
                name = trimmed,
                trackIds = emptyList()
            )
            val updated = listOf(created) + existing
            _localPlaylists.value = updated
            saveLocalLocked(updated)
            return created
        }
    }

    fun deleteLocalPlaylist(playlistId: String) {
        synchronized(lock) {
            val updated = _localPlaylists.value.filterNot { it.id == playlistId }
            _localPlaylists.value = updated
            saveLocalLocked(updated)
        }
    }

    fun renameLocalPlaylist(playlistId: String, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        synchronized(lock) {
            val updated = _localPlaylists.value.map {
                if (it.id == playlistId) it.copy(name = trimmed) else it
            }
            _localPlaylists.value = updated
            saveLocalLocked(updated)
        }
    }

    fun addTrackToLocalPlaylist(playlistId: String, trackId: String): Boolean {
        if (trackId.isBlank()) return false
        synchronized(lock) {
            var changed = false
            val updated = _localPlaylists.value.map { playlist ->
                if (playlist.id == playlistId && !playlist.trackIds.contains(trackId)) {
                    changed = true
                    playlist.copy(trackIds = playlist.trackIds + trackId)
                } else {
                    playlist
                }
            }
            if (changed) {
                _localPlaylists.value = updated
                saveLocalLocked(updated)
            }
            return changed
        }
    }

    fun removeTrackFromLocalPlaylist(playlistId: String, trackId: String) {
        synchronized(lock) {
            val updated = _localPlaylists.value.map { playlist ->
                if (playlist.id == playlistId) {
                    playlist.copy(trackIds = playlist.trackIds.filterNot { it == trackId })
                } else {
                    playlist
                }
            }
            _localPlaylists.value = updated
            saveLocalLocked(updated)
        }
    }

    // ── Playlists YouTube ─────────────────────────────────────────────────────

    fun createYoutubePlaylist(name: String): YoutubePlaylist? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        synchronized(lock) {
            val created = YoutubePlaylist(
                id = "yp-${UUID.randomUUID()}",
                name = trimmed,
                tracks = emptyList()
            )
            val updated = listOf(created) + _youtubePlaylists.value
            _youtubePlaylists.value = updated
            saveYoutubeLocked(updated)
            return created
        }
    }

    fun importYoutubePlaylist(name: String, tracks: List<YoutubeSearchResult>): YoutubePlaylist? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        synchronized(lock) {
            val seenIds = HashSet<String>()
            val cleanTracks = tracks.filter { it.videoId.isNotBlank() && seenIds.add(it.videoId) }
            val created = YoutubePlaylist(
                id = "yp-${UUID.randomUUID()}",
                name = trimmed,
                tracks = cleanTracks
            )
            val updated = listOf(created) + _youtubePlaylists.value
            _youtubePlaylists.value = updated
            saveYoutubeLocked(updated)
            return created
        }
    }

    fun deleteYoutubePlaylist(playlistId: String) {
        synchronized(lock) {
            val updated = _youtubePlaylists.value.filterNot { it.id == playlistId }
            _youtubePlaylists.value = updated
            saveYoutubeLocked(updated)
        }
    }

    fun renameYoutubePlaylist(playlistId: String, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        synchronized(lock) {
            val updated = _youtubePlaylists.value.map {
                if (it.id == playlistId) it.copy(name = trimmed) else it
            }
            _youtubePlaylists.value = updated
            saveYoutubeLocked(updated)
        }
    }

    fun addTrackToYoutubePlaylist(playlistId: String, track: YoutubeSearchResult): Boolean {
        if (track.videoId.isBlank()) return false
        synchronized(lock) {
            var changed = false
            val updated = _youtubePlaylists.value.map { playlist ->
                if (playlist.id == playlistId && playlist.tracks.none { it.videoId == track.videoId }) {
                    changed = true
                    playlist.copy(tracks = playlist.tracks + track)
                } else {
                    playlist
                }
            }
            if (changed) {
                _youtubePlaylists.value = updated
                saveYoutubeLocked(updated)
            }
            return changed
        }
    }

    fun removeTrackFromYoutubePlaylist(playlistId: String, videoId: String) {
        synchronized(lock) {
            val updated = _youtubePlaylists.value.map { playlist ->
                if (playlist.id == playlistId) {
                    playlist.copy(tracks = playlist.tracks.filterNot { it.videoId == videoId })
                } else {
                    playlist
                }
            }
            _youtubePlaylists.value = updated
            saveYoutubeLocked(updated)
        }
    }

    fun replaceAll(local: List<LocalPlaylist>, youtube: List<YoutubePlaylist>) {
        synchronized(lock) {
            val seenLocalIds = HashSet<String>()
            val cleanLocal = local.mapNotNull { p ->
                val pid = p.id.trim()
                val pname = p.name.trim()
                if (pid.isBlank() || pname.isBlank() || !seenLocalIds.add(pid)) null
                else LocalPlaylist(
                    id = pid,
                    name = pname,
                    trackIds = p.trackIds.map { it.trim() }.filter { it.isNotBlank() }.distinct()
                )
            }
            val seenYtIds = HashSet<String>()
            val cleanYt = youtube.mapNotNull { p ->
                val pid = p.id.trim()
                val pname = p.name.trim()
                if (pid.isBlank() || pname.isBlank() || !seenYtIds.add(pid)) null
                else {
                    val seenVids = HashSet<String>()
                    YoutubePlaylist(
                        id = pid,
                        name = pname,
                        tracks = p.tracks.filter { it.videoId.isNotBlank() && seenVids.add(it.videoId) }
                    )
                }
            }
            _localPlaylists.value = cleanLocal
            _youtubePlaylists.value = cleanYt
            saveLocalLocked(cleanLocal)
            saveYoutubeLocked(cleanYt)
        }
    }

    // ── Persistencia JSON ─────────────────────────────────────────────────────

    private fun loadAllLocked(dir: File) {
        _localPlaylists.value = readLocalLocked(File(dir, LOCAL_PLAYLISTS_FILE))
        _youtubePlaylists.value = readYoutubeLocked(File(dir, YOUTUBE_PLAYLISTS_FILE))
    }

    private fun readLocalLocked(file: File): List<LocalPlaylist> {
        if (!file.exists()) return emptyList()
        return try {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            val result = ArrayList<LocalPlaylist>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").trim()
                val name = obj.optString("name").trim()
                if (id.isBlank() || name.isBlank()) continue
                val idsArr = obj.optJSONArray("trackIds") ?: JSONArray()
                val ids = ArrayList<String>(idsArr.length())
                val seen = HashSet<String>()
                for (j in 0 until idsArr.length()) {
                    val tid = idsArr.optString(j).trim()
                    if (tid.isNotBlank() && seen.add(tid)) ids.add(tid)
                }
                result.add(LocalPlaylist(id = id, name = name, trackIds = ids))
            }
            result
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveLocalLocked(playlists: List<LocalPlaylist>) {
        val dir = playlistsDir ?: return
        try {
            val arr = JSONArray()
            for (p in playlists) {
                val idsArr = JSONArray()
                for (id in p.trackIds) idsArr.put(id)
                arr.put(JSONObject().apply {
                    put("id", p.id)
                    put("name", p.name)
                    put("trackIds", idsArr)
                })
            }
            File(dir, LOCAL_PLAYLISTS_FILE).writeText(arr.toString(), Charsets.UTF_8)
        } catch (_: Exception) {
        }
    }

    private fun readYoutubeLocked(file: File): List<YoutubePlaylist> {
        if (!file.exists()) return emptyList()
        return try {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            val result = ArrayList<YoutubePlaylist>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").trim()
                val name = obj.optString("name").trim()
                if (id.isBlank() || name.isBlank()) continue
                val tracksArr = obj.optJSONArray("tracks") ?: JSONArray()
                val tracks = ArrayList<YoutubeSearchResult>(tracksArr.length())
                val seen = HashSet<String>()
                for (j in 0 until tracksArr.length()) {
                    val t = tracksArr.optJSONObject(j) ?: continue
                    val vid = t.optString("videoId").trim()
                    if (vid.isBlank() || !seen.add(vid)) continue
                    tracks.add(
                        YoutubeSearchResult(
                            videoId = vid,
                            title = t.optString("title", ""),
                            artist = t.optString("artist", ""),
                            durationSec = t.optDouble("durationSec", 0.0),
                            thumbnailUrl = t.optString("thumbnailUrl", "").takeIf { it.isNotBlank() },
                            album = t.optString("album", "")
                        )
                    )
                }
                result.add(YoutubePlaylist(id = id, name = name, tracks = tracks))
            }
            result
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveYoutubeLocked(playlists: List<YoutubePlaylist>) {
        val dir = playlistsDir ?: return
        try {
            val arr = JSONArray()
            for (p in playlists) {
                val tracksArr = JSONArray()
                for (t in p.tracks) {
                    tracksArr.put(JSONObject().apply {
                        put("videoId", t.videoId)
                        put("title", t.title)
                        put("artist", t.artist)
                        put("durationSec", t.durationSec)
                        put("thumbnailUrl", t.thumbnailUrl ?: "")
                        put("album", t.album)
                    })
                }
                arr.put(JSONObject().apply {
                    put("id", p.id)
                    put("name", p.name)
                    put("tracks", tracksArr)
                })
            }
            File(dir, YOUTUBE_PLAYLISTS_FILE).writeText(arr.toString(), Charsets.UTF_8)
        } catch (_: Exception) {
        }
    }
}
