package com.gurru.music.data

import android.content.Context
import com.gurru.music.BuildConfig
import com.gurru.music.player.PlayerManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class BackupPayload(
    val exportedAtMs: Long,
    val appVersion: String,
    val themeName: String,
    val librarySortOrder: LibrarySortOrder,
    val hideYoutubeRecents: Boolean,
    val youtubeLastQuery: String,
    val youtubeLastResults: List<YoutubeSearchResult>,
    val youtubeRecents: List<YoutubeSearchResult>,
    val youtubePlayHistory: List<YoutubePlayedTrack>,
    val localFavoriteIds: List<String>,
    val youtubeFavorites: List<YoutubeSearchResult>,
    val localPlaylists: List<LocalPlaylist>,
    val youtubePlaylists: List<YoutubePlaylist>,
    val localPlayCounts: Map<String, Int>,
    val feedbackEntries: List<FeedbackEntry>,
    val lyricsOffsets: Map<String, Long>,
    val playbackStateJson: String?
)

data class BackupSummary(
    val exportedAtMs: Long,
    val favoritesCount: Int,
    val playlistsCount: Int,
    val youtubeRecentsCount: Int,
    val youtubeHistoryCount: Int,
    val localPlayCountsCount: Int,
    val feedbackCount: Int,
    val lyricsOffsetsCount: Int
)

/* Serializa, valida, exporta e importa en JSON toda la información del
   usuario: tema, orden de biblioteca, búsquedas y recientes de YouTube,
   historial "Para ti", favoritos, playlists, conteos locales, feedback,
   desfases de letras y cola/estado de reproducción guardado. */
object AppBackupRepository {

    const val BACKUP_APP_ID = "gurru-music"
    const val SCHEMA_VERSION = 1

    suspend fun exportAll(context: Context): String = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val themeRepo = ThemeRepository(appCtx)
        val playCountRepo = PlayCountRepository(appCtx)
        YoutubeRepository.init(appCtx)
        FavoritesRepository.init(appCtx)
        PlaylistRepository.init(appCtx)
        YoutubePlayHistoryRepository.init(appCtx)
        FeedbackRepository.init(appCtx)
        LyricsCache.init(appCtx)
        PlaybackStateStore.init(appCtx)

        val (lastQuery, lastResults) = YoutubeRepository.getLastSearch()
        val payload = BackupPayload(
            exportedAtMs = System.currentTimeMillis(),
            appVersion = BuildConfig.VERSION_NAME,
            themeName = themeRepo.themeName.first(),
            librarySortOrder = themeRepo.librarySortOrder.first(),
            hideYoutubeRecents = YoutubeRepository.getHideRecents(),
            youtubeLastQuery = lastQuery,
            youtubeLastResults = lastResults,
            youtubeRecents = YoutubeRepository.getRecents(),
            youtubePlayHistory = YoutubePlayHistoryRepository.topPlayed.value,
            localFavoriteIds = FavoritesRepository.localFavoriteIds.value,
            youtubeFavorites = FavoritesRepository.youtubeFavorites.value,
            localPlaylists = PlaylistRepository.localPlaylists.value,
            youtubePlaylists = PlaylistRepository.youtubePlaylists.value,
            localPlayCounts = playCountRepo.getCountsOnce(),
            feedbackEntries = FeedbackRepository.entries.value,
            lyricsOffsets = LyricsCache.exportOffsets(),
            playbackStateJson = PlaybackStateStore.exportJsonString()
        )
        serializeBackup(payload)
    }

    suspend fun importAll(context: Context, rawJson: String): BackupSummary = withContext(Dispatchers.IO) {
        val payload = parseBackup(rawJson)
        val appCtx = context.applicationContext
        val themeRepo = ThemeRepository(appCtx)
        val playCountRepo = PlayCountRepository(appCtx)
        YoutubeRepository.init(appCtx)
        FavoritesRepository.init(appCtx)
        PlaylistRepository.init(appCtx)
        YoutubePlayHistoryRepository.init(appCtx)
        FeedbackRepository.init(appCtx)
        LyricsCache.init(appCtx)
        PlaybackStateStore.init(appCtx)

        themeRepo.setThemeName(payload.themeName)
        themeRepo.setLibrarySortOrder(payload.librarySortOrder)
        YoutubeRepository.restoreUserData(
            lastQuery = payload.youtubeLastQuery,
            lastResults = payload.youtubeLastResults,
            recents = payload.youtubeRecents,
            hideRecents = payload.hideYoutubeRecents
        )
        YoutubePlayHistoryRepository.replaceAll(payload.youtubePlayHistory)
        FavoritesRepository.replaceAll(payload.localFavoriteIds, payload.youtubeFavorites)
        PlaylistRepository.replaceAll(payload.localPlaylists, payload.youtubePlaylists)
        playCountRepo.replaceAll(payload.localPlayCounts)
        FeedbackRepository.replaceAll(payload.feedbackEntries)
        LyricsCache.importOffsets(payload.lyricsOffsets)
        PlaybackStateStore.importJsonString(payload.playbackStateJson)
        PlayerManager.reloadSavedStateIfIdle()

        summarize(payload)
    }

    fun summarize(payload: BackupPayload): BackupSummary = BackupSummary(
        exportedAtMs = payload.exportedAtMs,
        favoritesCount = payload.localFavoriteIds.size + payload.youtubeFavorites.size,
        playlistsCount = payload.localPlaylists.size + payload.youtubePlaylists.size,
        youtubeRecentsCount = payload.youtubeRecents.size,
        youtubeHistoryCount = payload.youtubePlayHistory.size,
        localPlayCountsCount = payload.localPlayCounts.size,
        feedbackCount = payload.feedbackEntries.size,
        lyricsOffsetsCount = payload.lyricsOffsets.size
    )

    fun serializeBackup(payload: BackupPayload): String {
        val root = JSONObject().apply {
            put("app", BACKUP_APP_ID)
            put("schemaVersion", SCHEMA_VERSION)
            put("exportedAtMs", payload.exportedAtMs)
            put("appVersion", payload.appVersion)

            put("settings", JSONObject().apply {
                put("themeName", payload.themeName)
                put("librarySortOrder", payload.librarySortOrder.storageValue)
                put("hideYoutubeRecents", payload.hideYoutubeRecents)
            })

            put("youtube", JSONObject().apply {
                put("lastQuery", payload.youtubeLastQuery)
                put("lastResults", youtubeResultsToArray(payload.youtubeLastResults))
                put("recents", youtubeResultsToArray(payload.youtubeRecents))
                put("playHistory", youtubeHistoryToArray(payload.youtubePlayHistory))
            })

            put("favorites", JSONObject().apply {
                put("localIds", JSONArray().apply {
                    payload.localFavoriteIds.forEach { put(it) }
                })
                put("youtube", youtubeResultsToArray(payload.youtubeFavorites))
            })

            put("playlists", JSONObject().apply {
                put("local", localPlaylistsToArray(payload.localPlaylists))
                put("youtube", youtubePlaylistsToArray(payload.youtubePlaylists))
            })

            put("localPlayCounts", JSONObject().apply {
                payload.localPlayCounts.forEach { (id, count) -> put(id, count) }
            })

            put("feedback", feedbackToArray(payload.feedbackEntries))

            put("lyricsOffsets", JSONObject().apply {
                payload.lyricsOffsets.forEach { (key, offset) -> put(key, offset) }
            })

            if (!payload.playbackStateJson.isNullOrBlank()) {
                val parsedState = try {
                    JSONObject(payload.playbackStateJson)
                } catch (_: Exception) {
                    null
                }
                if (parsedState != null) {
                    put("playbackState", parsedState)
                }
            }
        }
        return root.toString(2)
    }

    fun parseBackup(rawJson: String): BackupPayload {
        val root = try {
            JSONObject(rawJson)
        } catch (e: Exception) {
            throw IllegalArgumentException("El archivo no es un JSON válido de Gurru Music.", e)
        }

        if (root.optString("app") != BACKUP_APP_ID || root.optInt("schemaVersion", 0) < 1) {
            throw IllegalArgumentException("El archivo no corresponde a un respaldo válido de Gurru Music.")
        }

        val settingsObj = root.optJSONObject("settings") ?: JSONObject()
        val ytObj = root.optJSONObject("youtube") ?: JSONObject()
        val favObj = root.optJSONObject("favorites") ?: JSONObject()
        val plObj = root.optJSONObject("playlists") ?: JSONObject()

        val localFavArr = favObj.optJSONArray("localIds") ?: JSONArray()
        val localFavIds = ArrayList<String>(localFavArr.length())
        for (i in 0 until localFavArr.length()) {
            val id = localFavArr.optString(i).trim()
            if (id.isNotBlank()) localFavIds.add(id)
        }

        val countsObj = root.optJSONObject("localPlayCounts") ?: JSONObject()
        val playCounts = LinkedHashMap<String, Int>()
        val countKeys = countsObj.keys()
        while (countKeys.hasNext()) {
            val key = countKeys.next()
            val value = countsObj.optInt(key, 0)
            if (key.isNotBlank() && value > 0) {
                playCounts[key] = value
            }
        }

        val offsetsObj = root.optJSONObject("lyricsOffsets") ?: JSONObject()
        val lyricsOffsets = LinkedHashMap<String, Long>()
        val offsetKeys = offsetsObj.keys()
        while (offsetKeys.hasNext()) {
            val key = offsetKeys.next()
            val value = offsetsObj.optLong(key, 0L)
            if (key.isNotBlank() && value != 0L) {
                lyricsOffsets[key] = value
            }
        }

        val playbackStateJson = root.optJSONObject("playbackState")?.toString()

        return BackupPayload(
            exportedAtMs = root.optLong("exportedAtMs", 0L),
            appVersion = root.optString("appVersion", ""),
            themeName = settingsObj.optString("themeName", "azul").ifBlank { "azul" },
            librarySortOrder = LibrarySortOrder.fromStorage(settingsObj.optString("librarySortOrder", "")),
            hideYoutubeRecents = settingsObj.optBoolean("hideYoutubeRecents", false),
            youtubeLastQuery = ytObj.optString("lastQuery", ""),
            youtubeLastResults = arrayToYoutubeResults(ytObj.optJSONArray("lastResults")),
            youtubeRecents = arrayToYoutubeResults(ytObj.optJSONArray("recents")),
            youtubePlayHistory = arrayToYoutubeHistory(ytObj.optJSONArray("playHistory")),
            localFavoriteIds = localFavIds,
            youtubeFavorites = arrayToYoutubeResults(favObj.optJSONArray("youtube")),
            localPlaylists = arrayToLocalPlaylists(plObj.optJSONArray("local")),
            youtubePlaylists = arrayToYoutubePlaylists(plObj.optJSONArray("youtube")),
            localPlayCounts = playCounts,
            feedbackEntries = arrayToFeedback(root.optJSONArray("feedback")),
            lyricsOffsets = lyricsOffsets,
            playbackStateJson = playbackStateJson
        )
    }

    private fun youtubeResultsToArray(items: List<YoutubeSearchResult>): JSONArray {
        val arr = JSONArray()
        for (r in items) {
            arr.put(JSONObject().apply {
                put("videoId", r.videoId)
                put("title", r.title)
                put("artist", r.artist)
                put("durationSec", r.durationSec)
                put("thumbnailUrl", r.thumbnailUrl ?: "")
                put("album", r.album)
            })
        }
        return arr
    }

    private fun arrayToYoutubeResults(arr: JSONArray?): List<YoutubeSearchResult> {
        if (arr == null) return emptyList()
        val list = ArrayList<YoutubeSearchResult>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val vid = o.optString("videoId").trim()
            if (vid.isBlank()) continue
            val thumb = o.optString("thumbnailUrl").ifBlank { o.optString("thumbUrl") }
                .takeIf { it.isNotBlank() }
            list.add(
                YoutubeSearchResult(
                    videoId = vid,
                    title = o.optString("title", ""),
                    artist = o.optString("artist", ""),
                    durationSec = o.optDouble("durationSec", 0.0),
                    thumbnailUrl = thumb,
                    album = o.optString("album", "")
                )
            )
        }
        return list
    }

    private fun youtubeHistoryToArray(items: List<YoutubePlayedTrack>): JSONArray {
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
        return arr
    }

    private fun arrayToYoutubeHistory(arr: JSONArray?): List<YoutubePlayedTrack> {
        if (arr == null) return emptyList()
        val list = ArrayList<YoutubePlayedTrack>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val vid = o.optString("videoId").trim()
            if (vid.isBlank()) continue
            list.add(
                YoutubePlayedTrack(
                    track = YoutubeSearchResult(
                        videoId = vid,
                        title = o.optString("title", ""),
                        artist = o.optString("artist", ""),
                        durationSec = o.optDouble("durationSec", 0.0),
                        thumbnailUrl = o.optString("thumbnailUrl", "").takeIf { it.isNotBlank() },
                        album = o.optString("album", "")
                    ),
                    playCount = o.optInt("playCount", 1).coerceAtLeast(1),
                    lastPlayedAtMs = o.optLong("lastPlayedAtMs", 0L)
                )
            )
        }
        return list
    }

    private fun localPlaylistsToArray(playlists: List<LocalPlaylist>): JSONArray {
        val arr = JSONArray()
        for (p in playlists) {
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("trackIds", JSONArray().apply { p.trackIds.forEach { put(it) } })
            })
        }
        return arr
    }

    private fun arrayToLocalPlaylists(arr: JSONArray?): List<LocalPlaylist> {
        if (arr == null) return emptyList()
        val list = ArrayList<LocalPlaylist>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id").trim()
            val name = o.optString("name").trim()
            if (id.isBlank() || name.isBlank()) continue
            val idsArr = o.optJSONArray("trackIds") ?: JSONArray()
            val ids = ArrayList<String>(idsArr.length())
            for (j in 0 until idsArr.length()) {
                val tid = idsArr.optString(j).trim()
                if (tid.isNotBlank()) ids.add(tid)
            }
            list.add(LocalPlaylist(id = id, name = name, trackIds = ids))
        }
        return list
    }

    private fun youtubePlaylistsToArray(playlists: List<YoutubePlaylist>): JSONArray {
        val arr = JSONArray()
        for (p in playlists) {
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("tracks", youtubeResultsToArray(p.tracks))
            })
        }
        return arr
    }

    private fun arrayToYoutubePlaylists(arr: JSONArray?): List<YoutubePlaylist> {
        if (arr == null) return emptyList()
        val list = ArrayList<YoutubePlaylist>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id").trim()
            val name = o.optString("name").trim()
            if (id.isBlank() || name.isBlank()) continue
            list.add(
                YoutubePlaylist(
                    id = id,
                    name = name,
                    tracks = arrayToYoutubeResults(o.optJSONArray("tracks"))
                )
            )
        }
        return list
    }

    private fun feedbackToArray(entries: List<FeedbackEntry>): JSONArray {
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
            })
        }
        return arr
    }

    private fun arrayToFeedback(arr: JSONArray?): List<FeedbackEntry> {
        if (arr == null) return emptyList()
        val list = ArrayList<FeedbackEntry>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id").trim()
            val msg = o.optString("message").trim()
            if (id.isBlank() || msg.isBlank()) continue
            val cat = try {
                FeedbackCategory.valueOf(o.optString("category", FeedbackCategory.SUGGESTION.name))
            } catch (_: Exception) {
                FeedbackCategory.OTHER
            }
            list.add(
                FeedbackEntry(
                    id = id,
                    category = cat,
                    rating = o.optInt("rating", 5).coerceIn(1, 5),
                    message = msg,
                    includeDiagnostics = o.optBoolean("includeDiagnostics", true),
                    appVersion = o.optString("appVersion", ""),
                    deviceInfo = o.optString("deviceInfo", ""),
                    createdAtMs = o.optLong("createdAtMs", 0L),
                    sent = o.optBoolean("sent", false),
                    ticketId = o.optString("ticketId", "").takeIf { it.isNotBlank() },
                    contactEmail = o.optString("contactEmail", ""),
                    contextSummary = o.optString("contextSummary", "")
                )
            )
        }
        return list
    }
}
