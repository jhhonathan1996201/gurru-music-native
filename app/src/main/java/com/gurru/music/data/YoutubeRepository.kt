package com.gurru.music.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/* DataStore privado de YouTube: persiste última búsqueda y recientes. */
private val Context.youtubeDs by preferencesDataStore(name = "gurru_youtube")

/* Repositorio singleton para YouTube Music.
   Usa la API interna de YouTube (InnerTube) con cliente VISIONOS para
   la reproducción directa sin necesidad de API keys ni librerías pesadas.
   
   - Búsqueda: YouTube Music InnerTube (WEB_REMIX) para canciones con artista real y carátulas HD.
   - Stream de audio: InnerTube Player con cliente VISIONOS (Apple Vision Pro) para URLs directas de audio.
   - Radio infinita: Endpoint Next de YouTube Music con la emisora automática (RDAMVM<videoId>).
   - Persistencia: DataStore Preferences.
*/
object YoutubeRepository {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private data class CachedStream(val url: String, val expiresAtMs: Long)

    /* Cache en memoria de URLs de stream con expiración: videoId → CachedStream */
    private val streamCache = ConcurrentHashMap<String, CachedStream>()

    /* Cache de visitorData de YouTube */
    @Volatile
    private var cachedVisitorData: String? = null

    private lateinit var appCtx: Context

    private val KEY_LAST_QUERY   = stringPreferencesKey("yt_last_query")
    private val KEY_LAST_RESULTS = stringPreferencesKey("yt_last_results")
    private val KEY_RECENTS      = stringPreferencesKey("yt_recents")
    private val KEY_HIDE_RECENTS = booleanPreferencesKey("yt_hide_recents")

    private const val USER_AGENT_WEB =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"
    private const val USER_AGENT_VISIONOS =
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15"
    private const val USER_AGENT_IOS =
        "com.google.ios.youtube/19.29.1 (iPhone16,2; U; CPU iOS 17_5_1 like Mac OS X;)"

    const val STREAM_USER_AGENT = USER_AGENT_VISIONOS

    // ── Inicialización ─────────────────────────────────────────────────────────

    fun init(context: Context) {
        if (::appCtx.isInitialized) return
        appCtx = context.applicationContext

        // Precargar visitorData en segundo plano al arrancar la app
        scope.launch {
            try {
                ensureVisitorData()
            } catch (_: Exception) {
                // Si no hay red al inicio, se reintentará en la primera búsqueda
            }
        }
    }

    // ── Búsqueda en YouTube Music ──────────────────────────────────────────────

    /* Busca en YouTube Music usando InnerTube API (WEB_REMIX).
       Filtra por canciones para obtener el artista real, álbum, duración y portada HD. */
    suspend fun search(query: String): List<YoutubeSearchResult> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()

        val results = searchSongs(trimmed)

        // Persistir última búsqueda en DataStore
        try {
            appCtx.youtubeDs.edit { prefs ->
                prefs[KEY_LAST_QUERY]   = trimmed
                prefs[KEY_LAST_RESULTS] = resultsToJson(results)
            }
        } catch (_: Exception) { }

        results
    }

    /* Búsqueda de canciones SIN guardar en DataStore. La usa la página
       del artista (top 10 y canciones de un álbum) para no sobrescribir
       la última búsqueda del usuario. */
    suspend fun searchSongs(query: String): List<YoutubeSearchResult> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()
        executeMusicSearch(trimmed, withSongsFilter = true).ifEmpty {
            executeMusicSearch(trimmed, withSongsFilter = false)
        }
    }

    /* Busca información oficial del artista (nombre, foto HD, oyentes/subtítulo, browseId)
       a través de la InnerTube API de YouTube Music. */
    suspend fun getArtistInfo(artistName: String): ArtistCardData? = withContext(Dispatchers.IO) {
        val trimmed = artistName.trim()
        if (trimmed.isEmpty()) return@withContext null
        try {
            val endpoint = "https://music.youtube.com/youtubei/v1/search"
            val visitor = cachedVisitorData ?: fetchVisitorData()

            val body = JSONObject().apply {
                put("context", JSONObject().apply {
                    put("client", JSONObject().apply {
                        put("clientName", "WEB_REMIX")
                        put("clientVersion", "1.20241104.01.00")
                        put("hl", "es")
                        put("gl", "US")
                        if (!visitor.isNullOrBlank()) {
                            put("visitorData", visitor)
                        }
                    })
                })
                put("query", trimmed)
            }

            val jsonResponse = postJson(
                urlStr = endpoint,
                jsonBody = body.toString(),
                userAgent = USER_AGENT_WEB,
                headers = mapOf(
                    "Origin" to "https://music.youtube.com",
                    "Referer" to "https://music.youtube.com/"
                )
            )

            val root = JSONObject(jsonResponse)
            val tabs = root.optJSONObject("contents")
                ?.optJSONObject("tabbedSearchResultsRenderer")
                ?.optJSONArray("tabs") ?: return@withContext null

            val tabRenderer = tabs.optJSONObject(0)?.optJSONObject("tabRenderer")
            val sections = tabRenderer?.optJSONObject("content")
                ?.optJSONObject("sectionListRenderer")
                ?.optJSONArray("contents") ?: return@withContext null

            for (i in 0 until sections.length()) {
                val sec = sections.getJSONObject(i)
                val card = sec.optJSONObject("musicCardShelfRenderer") ?: continue

                val titleRun = card.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0)
                val name = titleRun?.optString("text")?.trim() ?: continue
                val nav = titleRun.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
                val browseId = nav?.optString("browseId")

                val subRuns = card.optJSONObject("subtitle")?.optJSONArray("runs")
                val subText = if (subRuns != null) {
                    val sb = StringBuilder()
                    for (k in 0 until subRuns.length()) {
                        sb.append(subRuns.getJSONObject(k).optString("text"))
                    }
                    sb.toString().trim()
                } else null

                val thumbs = card.optJSONObject("thumbnail")
                    ?.optJSONObject("musicThumbnailRenderer")
                    ?.optJSONObject("thumbnail")
                    ?.optJSONArray("thumbnails")
                val rawThumb = if (thumbs != null && thumbs.length() > 0) {
                    thumbs.getJSONObject(thumbs.length() - 1).optString("url")
                } else null
                val imgUrl = rawThumb?.let { optimizeThumbnailUrl(it) }

                return@withContext ArtistCardData(
                    name = name,
                    imageUrl = imgUrl,
                    subtitle = subText,
                    browseId = browseId
                )
            }

            for (i in 0 until sections.length()) {
                val sec = sections.getJSONObject(i)
                val shelf = sec.optJSONObject("musicShelfRenderer") ?: continue
                val items = shelf.optJSONArray("contents") ?: continue
                if (items.length() > 0) {
                    val firstItem = items.getJSONObject(0).optJSONObject("musicResponsiveListItemRenderer") ?: continue
                    val flex = firstItem.optJSONArray("flexColumns") ?: continue
                    if (flex.length() >= 2) {
                        val runs = flex.getJSONObject(1)
                            .optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                            ?.optJSONObject("text")
                            ?.optJSONArray("runs")
                        if (runs != null && runs.length() > 0) {
                            val r = runs.getJSONObject(0)
                            val artName = r.optString("text")
                            val bId = r.optJSONObject("navigationEndpoint")
                                ?.optJSONObject("browseEndpoint")?.optString("browseId")
                            val thumb = extractThumbnailUrl(firstItem)
                            if (bId != null && bId.startsWith("UC")) {
                                return@withContext ArtistCardData(
                                    name = artName,
                                    imageUrl = thumb,
                                    subtitle = "Artista",
                                    browseId = bId
                                )
                            }
                        }
                    }
                }
            }

            null
        } catch (_: Exception) {
            null
        }
    }

    /* Obtiene las canciones más escuchadas del artista (Top 10) usando
       la emisora/playlist oficial del artista en YouTube Music.
       Si no tiene suficientes, complementa con el Top de iTunes. */
    suspend fun getArtistTopSongs(artistName: String, browseId: String? = null): List<YoutubeSearchResult> = withContext(Dispatchers.IO) {
        val trimmed = artistName.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()

        val finalBrowseId = browseId ?: getArtistInfo(trimmed)?.browseId
        val results = mutableListOf<YoutubeSearchResult>()

        if (!finalBrowseId.isNullOrBlank()) {
            try {
                val visitor = cachedVisitorData ?: fetchVisitorData()
                val body = JSONObject().apply {
                    put("context", JSONObject().apply {
                        put("client", JSONObject().apply {
                            put("clientName", "WEB_REMIX")
                            put("clientVersion", "1.20241104.01.00")
                            put("hl", "es")
                            put("gl", "US")
                            if (!visitor.isNullOrBlank()) {
                                put("visitorData", visitor)
                            }
                        })
                    })
                    put("browseId", finalBrowseId)
                }

                val jsonResponse = postJson(
                    urlStr = "https://music.youtube.com/youtubei/v1/browse",
                    jsonBody = body.toString(),
                    userAgent = USER_AGENT_WEB,
                    headers = mapOf(
                        "Origin" to "https://music.youtube.com",
                        "Referer" to "https://music.youtube.com/"
                    )
                )

                val root = JSONObject(jsonResponse)
                val sections = root.optJSONObject("contents")
                    ?.optJSONObject("singleColumnBrowseResultsRenderer")
                    ?.optJSONArray("tabs")?.optJSONObject(0)
                    ?.optJSONObject("tabRenderer")
                    ?.optJSONObject("content")
                    ?.optJSONObject("sectionListRenderer")
                    ?.optJSONArray("contents")

                if (sections != null) {
                    var topShelf: JSONObject? = null
                    for (i in 0 until sections.length()) {
                        val s = sections.getJSONObject(i).optJSONObject("musicShelfRenderer")
                        if (s != null) {
                            topShelf = s
                            break
                        }
                    }

                    if (topShelf != null) {
                        val bottomBrowse = topShelf.optJSONObject("bottomEndpoint")
                            ?.optJSONObject("browseEndpoint")
                        val playlistBrowseId = bottomBrowse?.optString("browseId")
                        val playlistParams = bottomBrowse?.optString("params")

                        if (!playlistBrowseId.isNullOrBlank()) {
                            try {
                                val pBody = JSONObject().apply {
                                    put("context", JSONObject().apply {
                                        put("client", JSONObject().apply {
                                            put("clientName", "WEB_REMIX")
                                            put("clientVersion", "1.20241104.01.00")
                                            put("hl", "es")
                                            put("gl", "US")
                                            if (!visitor.isNullOrBlank()) put("visitorData", visitor)
                                        })
                                    })
                                    put("browseId", playlistBrowseId)
                                    if (!playlistParams.isNullOrBlank()) put("params", playlistParams)
                                }

                                val pJson = postJson(
                                    urlStr = "https://music.youtube.com/youtubei/v1/browse",
                                    jsonBody = pBody.toString(),
                                    userAgent = USER_AGENT_WEB,
                                    headers = mapOf(
                                        "Origin" to "https://music.youtube.com",
                                        "Referer" to "https://music.youtube.com/"
                                    )
                                )

                                val pRoot = JSONObject(pJson)
                                val pItems = pRoot.optJSONObject("contents")
                                    ?.optJSONObject("singleColumnBrowseResultsRenderer")
                                    ?.optJSONArray("tabs")?.optJSONObject(0)
                                    ?.optJSONObject("tabRenderer")
                                    ?.optJSONObject("content")
                                    ?.optJSONObject("sectionListRenderer")
                                    ?.optJSONArray("contents")?.optJSONObject(0)
                                    ?.optJSONObject("musicPlaylistShelfRenderer")
                                    ?.optJSONArray("contents")

                                if (pItems != null) {
                                    for (j in 0 until pItems.length()) {
                                        if (results.size >= 10) break
                                        val item = pItems.getJSONObject(j).optJSONObject("musicResponsiveListItemRenderer") ?: continue
                                        val parsed = parseMusicListItem(item, defaultArtist = trimmed)
                                        if (parsed != null) results.add(parsed)
                                    }
                                }
                            } catch (_: Exception) { }
                        }

                        if (results.isEmpty()) {
                            val items = topShelf.optJSONArray("contents")
                            if (items != null) {
                                for (j in 0 until items.length()) {
                                    if (results.size >= 10) break
                                    val item = items.getJSONObject(j).optJSONObject("musicResponsiveListItemRenderer") ?: continue
                                    val parsed = parseMusicListItem(item, defaultArtist = trimmed)
                                    if (parsed != null) results.add(parsed)
                                }
                            }
                        }
                    }
                }
            } catch (_: Exception) { }
        }

        if (results.size >= 10) {
            return@withContext results.take(10)
        }

        try {
            val itunesTop = ArtistRepository.getTopSongsFromItunes(trimmed)
            for (song in itunesTop) {
                if (results.size >= 10) break
                val already = results.any { normalizeForMatch(it.title) == normalizeForMatch(song.title) }
                if (!already) {
                    results.add(song)
                }
            }
        } catch (_: Exception) { }

        if (results.isNotEmpty()) {
            return@withContext results.take(10)
        }

        searchSongs(trimmed).take(10)
    }

    /* Obtiene TODOS los álbumes del artista desde YouTube Music:
       recorre los carruseles de Álbumes y Singles/EPs de la página del artista
       y sigue los botones "Ver todo" (MPAD... / gridRenderer + continuations)
       para no truncar la discografía a 10 resultados. */
    suspend fun getArtistAlbums(artistName: String, browseId: String? = null): List<ArtistAlbum> = withContext(Dispatchers.IO) {
        val trimmed = artistName.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()

        val finalBrowseId = browseId ?: getArtistInfo(trimmed)?.browseId ?: return@withContext emptyList()
        try {
            val root = browseMusic(finalBrowseId) ?: return@withContext emptyList()
            val sections = root.optJSONObject("contents")
                ?.optJSONObject("singleColumnBrowseResultsRenderer")
                ?.optJSONArray("tabs")?.optJSONObject(0)
                ?.optJSONObject("tabRenderer")
                ?.optJSONObject("content")
                ?.optJSONObject("sectionListRenderer")
                ?.optJSONArray("contents") ?: return@withContext emptyList()

            val studioAlbums = mutableListOf<ArtistAlbum>()
            val singlesAndEps = mutableListOf<ArtistAlbum>()

            for (i in 0 until sections.length()) {
                val cs = sections.getJSONObject(i).optJSONObject("musicCarouselShelfRenderer") ?: continue
                val hdr = cs.optJSONObject("header")?.optJSONObject("musicCarouselShelfBasicHeaderRenderer")
                val headerTitle = runsText(hdr?.optJSONObject("title")).lowercase()

                val isAlbumsShelf = headerTitle.contains("álbum") || headerTitle.contains("album")
                val isSinglesShelf = headerTitle.contains("single") || headerTitle.contains("sencillo") || headerTitle.contains("ep")
                if (!isAlbumsShelf && !isSinglesShelf) continue

                val targetList = if (isAlbumsShelf) studioAlbums else singlesAndEps
                val moreEndpoint = hdr?.optJSONObject("moreContentButton")
                    ?.optJSONObject("buttonRenderer")
                    ?.optJSONObject("navigationEndpoint")
                    ?.optJSONObject("browseEndpoint")
                val moreBrowseId = moreEndpoint?.optString("browseId")?.takeIf { it.isNotBlank() }
                val moreParams = moreEndpoint?.optString("params")?.takeIf { it.isNotBlank() }

                val expanded = if (moreBrowseId != null) {
                    fetchFullAlbumGrid(moreBrowseId, moreParams, trimmed)
                } else {
                    emptyList()
                }

                if (expanded.isNotEmpty()) {
                    targetList.addAll(expanded)
                } else {
                    val items = cs.optJSONArray("contents")
                    if (items != null) {
                        for (j in 0 until items.length()) {
                            val item = items.getJSONObject(j).optJSONObject("musicTwoRowItemRenderer") ?: continue
                            parseTwoRowAlbum(item, trimmed)?.let { targetList.add(it) }
                        }
                    }
                }
            }

            (studioAlbums + singlesAndEps).distinctBy { normalizeForMatch(it.name) }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun fetchFullAlbumGrid(
        browseId: String,
        params: String?,
        artistName: String
    ): List<ArtistAlbum> {
        val collected = mutableListOf<ArtistAlbum>()
        try {
            val firstRoot = browseMusic(browseId, params) ?: return emptyList()
            val sections = firstRoot.optJSONObject("contents")
                ?.optJSONObject("singleColumnBrowseResultsRenderer")
                ?.optJSONArray("tabs")?.optJSONObject(0)
                ?.optJSONObject("tabRenderer")
                ?.optJSONObject("content")
                ?.optJSONObject("sectionListRenderer")
                ?.optJSONArray("contents") ?: return emptyList()

            var nextContinuation: String? = null
            for (i in 0 until sections.length()) {
                val sec = sections.getJSONObject(i)
                val grid = sec.optJSONObject("gridRenderer")
                if (grid != null) {
                    val items = grid.optJSONArray("items")
                    if (items != null) {
                        for (j in 0 until items.length()) {
                            val item = items.getJSONObject(j).optJSONObject("musicTwoRowItemRenderer") ?: continue
                            parseTwoRowAlbum(item, artistName)?.let { collected.add(it) }
                        }
                    }
                    nextContinuation = extractContinuationToken(grid.optJSONArray("continuations"))
                }
                val shelf = sec.optJSONObject("musicShelfRenderer")
                if (shelf != null) {
                    val items = shelf.optJSONArray("contents")
                    if (items != null) {
                        for (j in 0 until items.length()) {
                            val item = items.getJSONObject(j).optJSONObject("musicResponsiveListItemRenderer") ?: continue
                            val name = extractTextFromFlexColumn(item, 0) ?: continue
                            val bId = item.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")?.optString("browseId")
                                ?.takeIf { it.isNotBlank() } ?: continue
                            val thumb = extractThumbnailUrl(item)
                            collected.add(
                                ArtistAlbum(
                                    collectionId = 0L,
                                    name = name,
                                    artistName = artistName,
                                    artworkUrl = thumb,
                                    year = 0,
                                    trackCount = 0,
                                    browseId = bId
                                )
                            )
                        }
                    }
                }
            }

            var pages = 0
            while (!nextContinuation.isNullOrBlank() && pages < 5) {
                pages++
                val contRoot = browseContinuation(nextContinuation) ?: break
                val gridCont = contRoot.optJSONObject("continuationContents")?.optJSONObject("gridContinuation") ?: break
                val items = gridCont.optJSONArray("items") ?: break
                for (j in 0 until items.length()) {
                    val item = items.getJSONObject(j).optJSONObject("musicTwoRowItemRenderer") ?: continue
                    parseTwoRowAlbum(item, artistName)?.let { collected.add(it) }
                }
                nextContinuation = extractContinuationToken(gridCont.optJSONArray("continuations"))
            }
        } catch (_: Exception) {
        }
        return collected
    }

    private fun extractContinuationToken(continuations: JSONArray?): String? {
        if (continuations == null || continuations.length() == 0) return null
        return continuations.optJSONObject(0)
            ?.optJSONObject("nextContinuationData")
            ?.optString("continuation")
            ?.takeIf { it.isNotBlank() }
    }

    private fun parseTwoRowAlbum(item: JSONObject, artistName: String): ArtistAlbum? {
        val navBrowse = item.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint") ?: return null
        val bId = navBrowse.optString("browseId").takeIf { it.isNotBlank() } ?: return null
        val title = runsText(item.optJSONObject("title")).trim()
        if (title.isBlank()) return null

        val subText = runsText(item.optJSONObject("subtitle"))
        val yearMatch = Regex("(19|20)\\d{2}").find(subText)
        val year = yearMatch?.value?.toIntOrNull() ?: 0

        val thumbs = item.optJSONObject("thumbnailRenderer")
            ?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")
            ?.optJSONArray("thumbnails")
        val rawThumb = if (thumbs != null && thumbs.length() > 0) {
            thumbs.getJSONObject(thumbs.length() - 1).optString("url")
        } else null
        val artwork = rawThumb?.let { optimizeThumbnailUrl(it) }

        return ArtistAlbum(
            collectionId = 0L,
            name = title,
            artistName = artistName,
            artworkUrl = artwork,
            year = year,
            trackCount = 0,
            browseId = bId
        )
    }

    /* Obtiene directamente las canciones de un álbum de YouTube Music (MPREb_...). */
    suspend fun getAlbumTracksFromYoutube(
        albumBrowseId: String,
        albumName: String,
        artistName: String,
        artworkUrl: String?
    ): List<YoutubeSearchResult> = withContext(Dispatchers.IO) {
        if (albumBrowseId.isBlank()) return@withContext emptyList()
        try {
            val root = browseMusic(albumBrowseId) ?: return@withContext emptyList()
            val sections = root.optJSONObject("contents")
                ?.optJSONObject("twoColumnBrowseResultsRenderer")
                ?.optJSONObject("secondaryContents")
                ?.optJSONObject("sectionListRenderer")
                ?.optJSONArray("contents")
                ?: root.optJSONObject("contents")
                    ?.optJSONObject("singleColumnBrowseResultsRenderer")
                    ?.optJSONArray("tabs")?.optJSONObject(0)
                    ?.optJSONObject("tabRenderer")
                    ?.optJSONObject("content")
                    ?.optJSONObject("sectionListRenderer")
                    ?.optJSONArray("contents")
                ?: return@withContext emptyList()

            val headerThumb = extractAlbumHeaderThumb(root) ?: artworkUrl
            val tracks = mutableListOf<YoutubeSearchResult>()
            for (i in 0 until sections.length()) {
                val shelf = sections.getJSONObject(i).optJSONObject("musicShelfRenderer") ?: continue
                val items = shelf.optJSONArray("contents") ?: continue
                for (j in 0 until items.length()) {
                    val item = items.getJSONObject(j).optJSONObject("musicResponsiveListItemRenderer") ?: continue
                    val parsed = parseMusicListItem(item, defaultArtist = artistName) ?: continue
                    tracks.add(
                        parsed.copy(
                            album = parsed.album.ifBlank { albumName },
                            thumbnailUrl = parsed.thumbnailUrl ?: headerThumb
                        )
                    )
                }
            }
            tracks
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun extractAlbumHeaderThumb(root: JSONObject): String? {
        val primarySections = root.optJSONObject("contents")
            ?.optJSONObject("twoColumnBrowseResultsRenderer")
            ?.optJSONArray("tabs")?.optJSONObject(0)
            ?.optJSONObject("tabRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("sectionListRenderer")
            ?.optJSONArray("contents")
        val headerObj = primarySections?.optJSONObject(0)
            ?.optJSONObject("musicResponsiveHeaderRenderer")
            ?: root.optJSONObject("header")?.optJSONObject("musicDetailHeaderRenderer")
        val thumbs = headerObj?.optJSONObject("thumbnail")
            ?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")
            ?.optJSONArray("thumbnails") ?: return null
        if (thumbs.length() == 0) return null
        return optimizeThumbnailUrl(thumbs.getJSONObject(thumbs.length() - 1).optString("url"))
    }

    /* Resuelve metadatos faltantes (álbum y carátula HD) de una canción de YouTube
       para descarga o navegación al álbum desde el reproductor. */
    suspend fun resolveTrackMetadata(
        videoId: String,
        title: String,
        artist: String
    ): YoutubeSearchResult? = withContext(Dispatchers.IO) {
        try {
            val q = "$artist $title".trim()
            if (q.isNotBlank()) {
                val songs = searchSongs(q)
                val byId = songs.firstOrNull { it.videoId == videoId && it.album.isNotBlank() }
                if (byId != null) return@withContext byId

                val normTitle = normalizeForMatch(title)
                val normArtist = normalizeForMatch(artist)
                val byMatch = songs.firstOrNull { s ->
                    val st = normalizeForMatch(s.title)
                    val sa = normalizeForMatch(s.artist)
                    s.album.isNotBlank() &&
                        (st == normTitle || st.contains(normTitle) || normTitle.contains(st)) &&
                        (normArtist.isBlank() || sa == normArtist || sa.contains(normArtist) || normArtist.contains(sa))
                }
                if (byMatch != null) return@withContext byMatch
            }

            // Fallback con iTunes Song Search (muy confiable para álbum + portada 600x600)
            val term = URLEncoder.encode("$artist $title".trim(), "UTF-8")
            val url = URL("https://itunes.apple.com/search?term=$term&entity=song&limit=10&country=MX&lang=es")
            val conn = url.openConnection() as HttpURLConnection
            val body = try {
                conn.connectTimeout = 8_000
                conn.readTimeout = 8_000
                conn.setRequestProperty("User-Agent", "GurruMusic/1.0 (Android)")
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
                stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } finally {
                conn.disconnect()
            }
            val arr = JSONObject(body).optJSONArray("results") ?: return@withContext null
            val normTitle = normalizeForMatch(title)
            val normArtist = normalizeForMatch(artist)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val tName = o.optString("trackName", "")
                val aName = o.optString("artistName", "")
                val cName = o.optString("collectionName", "").trim()
                if (cName.isBlank()) continue
                val nt = normalizeForMatch(tName)
                val na = normalizeForMatch(aName)
                val titleMatch = nt == normTitle || nt.contains(normTitle) || normTitle.contains(nt)
                val artistMatch = normArtist.isBlank() || na == normArtist || na.contains(normArtist) || normArtist.contains(na)
                if (titleMatch && artistMatch) {
                    val art100 = o.optString("artworkUrl100", "")
                    val art600 = if (art100.isBlank()) null else art100.replace("100x100bb", "600x600bb")
                    return@withContext YoutubeSearchResult(
                        videoId = videoId,
                        title = title,
                        artist = artist,
                        durationSec = o.optLong("trackTimeMillis", 0L) / 1000.0,
                        thumbnailUrl = art600,
                        album = cName
                    )
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun browseMusic(browseId: String, params: String? = null): JSONObject? {
        return try {
            val visitor = cachedVisitorData ?: fetchVisitorData()
            val body = JSONObject().apply {
                put("context", JSONObject().apply {
                    put("client", JSONObject().apply {
                        put("clientName", "WEB_REMIX")
                        put("clientVersion", "1.20241104.01.00")
                        put("hl", "es")
                        put("gl", "US")
                        if (!visitor.isNullOrBlank()) put("visitorData", visitor)
                    })
                })
                put("browseId", browseId)
                if (!params.isNullOrBlank()) put("params", params)
            }
            val jsonResponse = postJson(
                urlStr = "https://music.youtube.com/youtubei/v1/browse",
                jsonBody = body.toString(),
                userAgent = USER_AGENT_WEB,
                headers = mapOf(
                    "Origin" to "https://music.youtube.com",
                    "Referer" to "https://music.youtube.com/"
                )
            )
            JSONObject(jsonResponse)
        } catch (_: Exception) {
            null
        }
    }

    private fun browseContinuation(continuation: String): JSONObject? {
        return try {
            val visitor = cachedVisitorData ?: fetchVisitorData()
            val body = JSONObject().apply {
                put("context", JSONObject().apply {
                    put("client", JSONObject().apply {
                        put("clientName", "WEB_REMIX")
                        put("clientVersion", "1.20241104.01.00")
                        put("hl", "es")
                        put("gl", "US")
                        if (!visitor.isNullOrBlank()) put("visitorData", visitor)
                    })
                })
                put("continuation", continuation)
            }
            val jsonResponse = postJson(
                urlStr = "https://music.youtube.com/youtubei/v1/browse?ctoken=$continuation&continuation=$continuation",
                jsonBody = body.toString(),
                userAgent = USER_AGENT_WEB,
                headers = mapOf(
                    "Origin" to "https://music.youtube.com",
                    "Referer" to "https://music.youtube.com/"
                )
            )
            JSONObject(jsonResponse)
        } catch (_: Exception) {
            null
        }
    }

    private fun runsText(obj: JSONObject?): String {
        val runs = obj?.optJSONArray("runs") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until runs.length()) {
            sb.append(runs.getJSONObject(i).optString("text"))
        }
        return sb.toString()
    }

    private fun parseMusicListItem(item: JSONObject, defaultArtist: String): YoutubeSearchResult? {
        val videoId = extractVideoIdFromMusicItem(item) ?: return null
        val title = extractTextFromFlexColumn(item, 0) ?: return null
        val (artist, durationSec) = extractArtistAndDuration(item)
        val thumbUrl = extractThumbnailUrl(item)
        val album = extractAlbumName(item)
        return YoutubeSearchResult(
            videoId = videoId,
            title = title,
            artist = if (artist.isBlank() || artist == "Desconocido") defaultArtist else artist,
            durationSec = durationSec,
            thumbnailUrl = thumbUrl,
            album = album
        )
    }

    private fun extractAlbumName(item: JSONObject): String {
        val cols = item.optJSONArray("flexColumns") ?: return ""
        for (i in 1 until cols.length()) {
            val runs = cols.getJSONObject(i)
                .optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                ?.optJSONObject("text")
                ?.optJSONArray("runs") ?: continue
            for (j in 0 until runs.length()) {
                val r = runs.getJSONObject(j)
                val pageType = r.optJSONObject("navigationEndpoint")
                    ?.optJSONObject("browseEndpoint")
                    ?.optJSONObject("browseEndpointContextSupportedConfigs")
                    ?.optJSONObject("browseEndpointContextMusicConfig")
                    ?.optString("pageType")
                if (pageType == "MUSIC_PAGE_TYPE_ALBUM") {
                    val name = r.optString("text").trim()
                    if (name.isNotBlank()) return name
                }
            }
        }
        return ""
    }

    private fun executeMusicSearch(query: String, withSongsFilter: Boolean): List<YoutubeSearchResult> {
        return try {
            val endpoint = "https://music.youtube.com/youtubei/v1/search"
            val visitor = cachedVisitorData ?: fetchVisitorData()

            val body = JSONObject().apply {
                put("context", JSONObject().apply {
                    put("client", JSONObject().apply {
                        put("clientName", "WEB_REMIX")
                        put("clientVersion", "1.20241104.01.00")
                        put("hl", "es")
                        put("gl", "US")
                        if (!visitor.isNullOrBlank()) {
                            put("visitorData", visitor)
                        }
                    })
                })
                put("query", query)
                if (withSongsFilter) {
                    // Filtro oficial de YouTube Music para "Canciones"
                    put("params", "Eg-KAQwIARAAGAAgACgAMABqChAEEAMQCRAFEAo%3D")
                }
            }

            val jsonResponse = postJson(
                urlStr = endpoint,
                jsonBody = body.toString(),
                userAgent = USER_AGENT_WEB,
                headers = mapOf(
                    "Origin" to "https://music.youtube.com",
                    "Referer" to "https://music.youtube.com/"
                )
            )

            parseMusicSearchResults(JSONObject(jsonResponse))
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseMusicSearchResults(root: JSONObject): List<YoutubeSearchResult> {
        val results = mutableListOf<YoutubeSearchResult>()
        try {
            val tabs = root.optJSONObject("contents")
                ?.optJSONObject("tabbedSearchResultsRenderer")
                ?.optJSONArray("tabs") ?: return emptyList()

            val tabRenderer = tabs.optJSONObject(0)?.optJSONObject("tabRenderer")
            val sections = tabRenderer?.optJSONObject("content")
                ?.optJSONObject("sectionListRenderer")
                ?.optJSONArray("contents") ?: return emptyList()

            val seenIds = HashSet<String>()
            for (i in 0 until sections.length()) {
                val section = sections.getJSONObject(i)
                val shelf = section.optJSONObject("musicShelfRenderer") ?: continue
                val items = shelf.optJSONArray("contents") ?: continue

                for (j in 0 until items.length()) {
                    val item = items.getJSONObject(j).optJSONObject("musicResponsiveListItemRenderer") ?: continue

                    // 1. VideoId (evitar duplicados en la misma búsqueda)
                    val videoId = extractVideoIdFromMusicItem(item) ?: continue
                    if (!seenIds.add(videoId)) continue

                    // 2. Título (flexColumns[0])
                    val title = extractTextFromFlexColumn(item, 0) ?: continue

                    // 3. Artista real y Duración (flexColumns[1])
                    val (artist, durationSec) = extractArtistAndDuration(item)

                    // 4. Portada en alta resolución y álbum si viene en metadatos
                    val thumbUrl = extractThumbnailUrl(item)
                    val albumName = extractAlbumName(item)

                    results.add(
                        YoutubeSearchResult(
                            videoId = videoId,
                            title = title,
                            artist = artist,
                            durationSec = durationSec,
                            thumbnailUrl = thumbUrl,
                            album = albumName
                        )
                    )
                }
            }
        } catch (_: Exception) { }
        return results
    }

    // ── URL del Stream de Audio (InnerTube Player con VISIONOS) ────────────────

    /* Extrae la URL de stream de audio directa usando VISIONOS con respaldos
       ANDROID_VR e IOS, y refresco automático de visitorData si falla. */
    suspend fun getStreamUrl(videoId: String): String = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        streamCache[videoId]?.let { cached ->
            if (cached.expiresAtMs > now) {
                return@withContext cached.url
            }
            streamCache.remove(videoId)
        }

        val url = resolveStreamWithFallbacks(videoId, preferMp4Only = false)
        if (url != null) {
            streamCache[videoId] = CachedStream(url, computeStreamExpiryMs(url, now))
            return@withContext url
        }

        throw Exception("No se pudo obtener el audio de esta canción. YouTube restringió la reproducción.")
    }

    fun invalidateStreamUrl(videoId: String) {
        streamCache.remove(videoId)
    }

    suspend fun getFreshStreamUrl(videoId: String): String = withContext(Dispatchers.IO) {
        streamCache.remove(videoId)
        val url = resolveStreamWithFallbacks(videoId, preferMp4Only = false, forceRefreshVisitor = true)
        if (url != null) {
            streamCache[videoId] = CachedStream(url, computeStreamExpiryMs(url, System.currentTimeMillis()))
            return@withContext url
        }
        throw Exception("No se pudo obtener el audio de esta canción. YouTube restringió la reproducción.")
    }

    private fun resolveStreamWithFallbacks(
        videoId: String,
        preferMp4Only: Boolean,
        forceRefreshVisitor: Boolean = false
    ): String? {
        if (forceRefreshVisitor) {
            val fresh = fetchVisitorData()
            if (fresh.isNotBlank()) cachedVisitorData = fresh
        }

        var url = extractStreamWithVisionOS(videoId, preferMp4Only = preferMp4Only)
        if (url == null) {
            url = extractStreamWithAndroidVR(videoId, preferMp4Only = preferMp4Only)
        }
        if (url == null && !forceRefreshVisitor) {
            val fresh = fetchVisitorData()
            if (fresh.isNotBlank()) {
                cachedVisitorData = fresh
                url = extractStreamWithVisionOS(videoId, preferMp4Only = preferMp4Only)
            }
        }
        if (url == null) {
            url = extractStreamWithIOS(videoId, preferMp4Only = preferMp4Only)
        }
        return url
    }

    private fun computeStreamExpiryMs(url: String, nowMs: Long): Long {
        val fallbackMs = nowMs + 2 * 60 * 60 * 1000L // 2 horas máximo
        val match = Regex("[?&]expire=(\\d+)").find(url) ?: return fallbackMs
        val expireSec = match.groupValues.getOrNull(1)?.toLongOrNull() ?: return fallbackMs
        // Margen de 10 minutos antes de la expiración real del enlace firmado
        val targetMs = (expireSec * 1000L) - (10 * 60 * 1000L)
        return targetMs.coerceAtLeast(nowMs + 60_000L).coerceAtMost(fallbackMs)
    }

    /* Para descargas: exige preferentemente audio/mp4 (.m4a) para poder incrustar
       metadatos (título, artista, álbum y portada) dentro del propio archivo. */
    suspend fun getDownloadStreamUrl(videoId: String): String = withContext(Dispatchers.IO) {
        val mp4Url = extractStreamWithVisionOS(videoId, preferMp4Only = true)
            ?: extractStreamWithAndroidVR(videoId, preferMp4Only = true)
            ?: extractStreamWithIOS(videoId, preferMp4Only = true)
        if (mp4Url != null) return@withContext mp4Url
        getStreamUrl(videoId)
    }

    private fun extractStreamWithVisionOS(videoId: String, preferMp4Only: Boolean = false): String? {
        return try {
            val visitor = ensureVisitorData()
            val endpoint = "https://www.youtube.com/youtubei/v1/player"

            val body = JSONObject().apply {
                put("context", JSONObject().apply {
                    put("client", JSONObject().apply {
                        put("clientName", "VISIONOS")
                        put("clientVersion", "1.02")
                        put("deviceMake", "Apple")
                        put("deviceModel", "RealityDevice17,1")
                        put("userAgent", USER_AGENT_VISIONOS)
                        put("osName", "visionOS")
                        put("osVersion", "26.5.23O471")
                        put("hl", "es")
                        put("gl", "US")
                        if (visitor.isNotBlank()) {
                            put("visitorData", visitor)
                        }
                    })
                })
                put("videoId", videoId)
                put("contentCheckOk", true)
                put("racyCheckOk", true)
            }

            val headers = mapOf(
                "X-YouTube-Client-Name" to "101",
                "X-YouTube-Client-Version" to "1.02",
                "Origin" to "https://www.youtube.com",
                "Referer" to "https://www.youtube.com/"
            )

            val jsonResponse = postJson(endpoint, body.toString(), USER_AGENT_VISIONOS, headers)
            pickBestAudioUrl(JSONObject(jsonResponse), preferMp4Only = preferMp4Only)
        } catch (_: Exception) {
            null
        }
    }

    private fun extractStreamWithAndroidVR(videoId: String, preferMp4Only: Boolean = false): String? {
        return try {
            val visitor = cachedVisitorData ?: ""
            val endpoint = "https://www.youtube.com/youtubei/v1/player"

            val body = JSONObject().apply {
                put("context", JSONObject().apply {
                    put("client", JSONObject().apply {
                        put("clientName", "ANDROID_VR")
                        put("clientVersion", "1.61.48")
                        put("deviceMake", "Oculus")
                        put("deviceModel", "Quest 3")
                        put("osName", "Android")
                        put("osVersion", "12")
                        put("hl", "es")
                        put("gl", "US")
                        if (visitor.isNotBlank()) {
                            put("visitorData", visitor)
                        }
                    })
                })
                put("videoId", videoId)
                put("contentCheckOk", true)
                put("racyCheckOk", true)
            }

            val headers = mapOf(
                "X-YouTube-Client-Name" to "28",
                "X-YouTube-Client-Version" to "1.61.48"
            )

            val jsonResponse = postJson(endpoint, body.toString(), USER_AGENT_WEB, headers)
            pickBestAudioUrl(JSONObject(jsonResponse), preferMp4Only = preferMp4Only)
        } catch (_: Exception) {
            null
        }
    }

    private fun extractStreamWithIOS(videoId: String, preferMp4Only: Boolean = false): String? {
        return try {
            val visitor = cachedVisitorData ?: ""
            val endpoint = "https://www.youtube.com/youtubei/v1/player"

            val body = JSONObject().apply {
                put("context", JSONObject().apply {
                    put("client", JSONObject().apply {
                        put("clientName", "IOS")
                        put("clientVersion", "19.29.1")
                        put("deviceMake", "Apple")
                        put("deviceModel", "iPhone16,2")
                        put("osName", "iOS")
                        put("osVersion", "17.5.1.21F90")
                        put("hl", "es")
                        put("gl", "US")
                        if (visitor.isNotBlank()) {
                            put("visitorData", visitor)
                        }
                    })
                })
                put("videoId", videoId)
                put("contentCheckOk", true)
                put("racyCheckOk", true)
            }

            val headers = mapOf(
                "X-YouTube-Client-Name" to "5",
                "X-YouTube-Client-Version" to "19.29.1"
            )

            val jsonResponse = postJson(endpoint, body.toString(), USER_AGENT_IOS, headers)
            pickBestAudioUrl(JSONObject(jsonResponse), preferMp4Only = preferMp4Only)
        } catch (_: Exception) {
            null
        }
    }

    private fun pickBestAudioUrl(root: JSONObject, preferMp4Only: Boolean = false): String? {
        val streamingData = root.optJSONObject("streamingData") ?: return null

        // 1. Revisar formatos adaptativos (solo audio)
        val adaptive = streamingData.optJSONArray("adaptiveFormats")
        if (adaptive != null) {
            val audioCandidates = mutableListOf<AudioCandidate>()
            for (i in 0 until adaptive.length()) {
                val f = adaptive.getJSONObject(i)
                val mime = f.optString("mimeType")
                if (!mime.startsWith("audio/")) continue

                val directUrl = f.optString("url")
                if (directUrl.isNullOrBlank()) continue

                val bitrate = f.optInt("bitrate", 0)
                val itag = f.optInt("itag", 0)
                audioCandidates.add(AudioCandidate(directUrl, bitrate, itag, mime))
            }

            val mp4Candidates = audioCandidates.filter { it.mime.contains("mp4", ignoreCase = true) }
            val bestMp4 = mp4Candidates.firstOrNull { it.itag == 141 }
                ?: mp4Candidates.firstOrNull { it.itag == 140 }
                ?: mp4Candidates.maxByOrNull { it.bitrate }

            if (bestMp4 != null) return bestMp4.url
            if (preferMp4Only) return null

            val bestAny = audioCandidates.maxByOrNull { it.bitrate }
            if (bestAny != null) return bestAny.url
        }

        if (preferMp4Only) return null

        // 2. Si no hay adaptativos, buscar en formatos combinados (progressive)
        val progressive = streamingData.optJSONArray("formats")
        if (progressive != null) {
            for (i in 0 until progressive.length()) {
                val f = progressive.getJSONObject(i)
                val directUrl = f.optString("url")
                if (!directUrl.isNullOrBlank()) return directUrl
            }
        }

        // 3. Revisar HLS manifest si está presente (ExoPlayer lo reproduce con media3-exoplayer-hls)
        val hlsUrl = streamingData.optString("hlsManifestUrl")
        if (!hlsUrl.isNullOrBlank()) return hlsUrl

        return null
    }

    private data class AudioCandidate(val url: String, val bitrate: Int, val itag: Int, val mime: String)

    /* Precarga la URL del stream de la siguiente canción en segundo plano */
    fun prefetch(videoId: String) {
        val now = System.currentTimeMillis()
        val cached = streamCache[videoId]
        if (cached != null && cached.expiresAtMs > now) return
        scope.launch {
            try { getStreamUrl(videoId) } catch (_: Exception) { }
        }
    }

    // ── Radio (Sugerencias Automáticas / RDAMVM) ───────────────────────────────

    /* Obtiene canciones sugeridas (radio) para el video actual usando la emisora
       automática de YouTube Music (RDAMVM / RD) y búsqueda de respaldo si fuera necesario. */
    suspend fun getRelated(
        videoId: String,
        fallbackArtist: String = "",
        fallbackTitle: String = ""
    ): List<YoutubeSearchResult> = withContext(Dispatchers.IO) {
        if (videoId.isBlank()) return@withContext emptyList()
        val primary = fetchRadioPlaylist(videoId, "RDAMVM$videoId", refreshVisitor = false)
        if (primary.isNotEmpty()) return@withContext primary

        val secondary = fetchRadioPlaylist(videoId, "RD$videoId", refreshVisitor = true)
        if (secondary.isNotEmpty()) return@withContext secondary

        val fallbackQuery = fallbackArtist.trim().ifBlank { fallbackTitle.trim() }
        if (fallbackQuery.isNotBlank()) {
            return@withContext searchSongs(fallbackQuery).filter { it.videoId != videoId }
        }
        emptyList()
    }

    private fun fetchRadioPlaylist(
        videoId: String,
        playlistId: String,
        refreshVisitor: Boolean
    ): List<YoutubeSearchResult> {
        return try {
            val endpoint = "https://music.youtube.com/youtubei/v1/next"
            val visitor = if (refreshVisitor) fetchVisitorData().ifBlank { cachedVisitorData } else (cachedVisitorData ?: fetchVisitorData())

            val body = JSONObject().apply {
                put("context", JSONObject().apply {
                    put("client", JSONObject().apply {
                        put("clientName", "WEB_REMIX")
                        put("clientVersion", "1.20241104.01.00")
                        put("hl", "es")
                        put("gl", "US")
                        if (!visitor.isNullOrBlank()) {
                            put("visitorData", visitor)
                        }
                    })
                })
                put("videoId", videoId)
                put("playlistId", playlistId)
                put("isAudioOnly", true)
            }

            val jsonResponse = postJson(
                urlStr = endpoint,
                jsonBody = body.toString(),
                userAgent = USER_AGENT_WEB,
                headers = mapOf(
                    "Origin" to "https://music.youtube.com",
                    "Referer" to "https://music.youtube.com/"
                )
            )

            parseRadioResults(JSONObject(jsonResponse), excludeVideoId = videoId)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseRadioResults(root: JSONObject, excludeVideoId: String): List<YoutubeSearchResult> {
        val results = mutableListOf<YoutubeSearchResult>()
        try {
            val tabs = root.optJSONObject("contents")
                ?.optJSONObject("singleColumnMusicWatchNextResultsRenderer")
                ?.optJSONObject("tabbedRenderer")
                ?.optJSONObject("watchNextTabbedResultsRenderer")
                ?.optJSONArray("tabs") ?: return emptyList()

            val tab = tabs.optJSONObject(0)?.optJSONObject("tabRenderer")
            val queue = tab?.optJSONObject("content")
                ?.optJSONObject("musicQueueRenderer")
                ?.optJSONObject("content")
                ?.optJSONObject("playlistPanelRenderer")
                ?.optJSONArray("contents") ?: return emptyList()

            val seenIds = HashSet<String>()
            for (i in 0 until queue.length()) {
                val entry = queue.getJSONObject(i)
                val item = entry.optJSONObject("playlistPanelVideoRenderer")
                    ?: entry.optJSONObject("playlistPanelVideoWrapperRenderer")
                        ?.optJSONObject("primaryRenderer")
                        ?.optJSONObject("playlistPanelVideoRenderer")
                    ?: continue

                val id = item.optString("videoId")
                if (id.isBlank() || id == excludeVideoId || !seenIds.add(id)) continue

                val title = item.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text") ?: ""
                val bylineRuns = item.optJSONObject("longBylineText")?.optJSONArray("runs")
                    ?: item.optJSONObject("shortBylineText")?.optJSONArray("runs")
                val artist = bylineRuns?.optJSONObject(0)?.optString("text") ?: ""
                var albumName = ""
                if (bylineRuns != null) {
                    for (k in 0 until bylineRuns.length()) {
                        val run = bylineRuns.getJSONObject(k)
                        val pageType = run.optJSONObject("navigationEndpoint")
                            ?.optJSONObject("browseEndpoint")
                            ?.optJSONObject("browseEndpointContextSupportedConfigs")
                            ?.optJSONObject("browseEndpointContextMusicConfig")
                            ?.optString("pageType")
                        if (pageType == "MUSIC_PAGE_TYPE_ALBUM") {
                            val alb = run.optString("text").trim()
                            if (alb.isNotBlank()) {
                                albumName = alb
                                break
                            }
                        }
                    }
                }
                val durStr = item.optJSONObject("lengthText")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text") ?: ""
                val durationSec = parseDurationToSeconds(durStr)

                // Thumbnail
                val thumbs = item.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                val thumbUrl = if (thumbs != null && thumbs.length() > 0) {
                    val rawUrl = thumbs.getJSONObject(thumbs.length() - 1).optString("url")
                    optimizeThumbnailUrl(rawUrl).takeIf { it.isNotBlank() }
                } else {
                    "https://i.ytimg.com/vi/$id/hqdefault.jpg"
                }

                results.add(
                    YoutubeSearchResult(
                        videoId = id,
                        title = title,
                        artist = artist,
                        durationSec = durationSec,
                        thumbnailUrl = thumbUrl ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg",
                        album = albumName
                    )
                )
            }
        } catch (_: Exception) { }
        return results
    }

    // ── Recientes ──────────────────────────────────────────────────────────────

    /* Guarda en Recientes solo las canciones reproducidas desde la lista de búsqueda */
    suspend fun addRecent(result: YoutubeSearchResult) {
        val current = getRecents().toMutableList()
        current.removeAll { it.videoId == result.videoId }
        current.add(0, result)
        try {
            appCtx.youtubeDs.edit { prefs ->
                prefs[KEY_RECENTS] = resultsToJson(current.take(30))
            }
        } catch (_: Exception) { }
    }

    suspend fun getRecents(): List<YoutubeSearchResult> {
        val json = try {
            appCtx.youtubeDs.data.first()[KEY_RECENTS]
        } catch (_: Exception) { null } ?: return emptyList()
        return resultsFromJson(json)
    }

    suspend fun getHideRecents(): Boolean {
        return try {
            appCtx.youtubeDs.data.first()[KEY_HIDE_RECENTS] ?: false
        } catch (_: Exception) {
            false
        }
    }

    suspend fun setHideRecents(hide: Boolean) {
        try {
            appCtx.youtubeDs.edit { prefs ->
                prefs[KEY_HIDE_RECENTS] = hide
            }
        } catch (_: Exception) {
        }
    }

    // ── Persistencia de última búsqueda ────────────────────────────────────────

    suspend fun getLastSearch(): Pair<String, List<YoutubeSearchResult>> {
        val prefs = try {
            appCtx.youtubeDs.data.first()
        } catch (_: Exception) { null } ?: return "" to emptyList()

        val query = prefs[KEY_LAST_QUERY] ?: ""
        val resultsJson = prefs[KEY_LAST_RESULTS] ?: "[]"
        return query to resultsFromJson(resultsJson)
    }

    /* Borra la última búsqueda guardada (para que no vuelva al reabrir). */
    suspend fun clearLastSearch() {
        try {
            appCtx.youtubeDs.edit { prefs ->
                prefs.remove(KEY_LAST_QUERY)
                prefs.remove(KEY_LAST_RESULTS)
            }
        } catch (_: Exception) { }
    }

    suspend fun restoreUserData(
        lastQuery: String,
        lastResults: List<YoutubeSearchResult>,
        recents: List<YoutubeSearchResult>,
        hideRecents: Boolean
    ) {
        try {
            appCtx.youtubeDs.edit { prefs ->
                val cleanQuery = lastQuery.trim()
                if (cleanQuery.isBlank() && lastResults.isEmpty()) {
                    prefs.remove(KEY_LAST_QUERY)
                    prefs.remove(KEY_LAST_RESULTS)
                } else {
                    prefs[KEY_LAST_QUERY] = cleanQuery
                    prefs[KEY_LAST_RESULTS] = resultsToJson(lastResults)
                }
                prefs[KEY_RECENTS] = resultsToJson(recents.take(30))
                prefs[KEY_HIDE_RECENTS] = hideRecents
            }
        } catch (_: Exception) { }
    }

    // ── Visitor Data (YouTube Token) ───────────────────────────────────────────

    private fun ensureVisitorData(): String {
        cachedVisitorData?.let { if (it.isNotBlank()) return it }
        val fresh = fetchVisitorData()
        if (fresh.isNotBlank()) {
            cachedVisitorData = fresh
            return fresh
        }
        return ""
    }

    private fun fetchVisitorData(): String {
        return try {
            val url = URL("https://www.youtube.com/sw.js_data")
            val conn = url.openConnection() as HttpURLConnection
            conn.connectTimeout = 8_000
            conn.readTimeout = 8_000
            conn.setRequestProperty("User-Agent", USER_AGENT_WEB)

            val text = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()

            val rawJson = if (text.startsWith(")]}'")) text.substring(5) else text
            val arr = JSONArray(rawJson)
            val visitor = arr.getJSONArray(0).getJSONArray(2).getJSONArray(0).getJSONArray(0).getString(13)
            cachedVisitorData = visitor
            visitor
        } catch (_: Exception) {
            ""
        }
    }

    // ── Helpers de Extracción y Parsing ────────────────────────────────────────

    private fun extractVideoIdFromMusicItem(item: JSONObject): String? {
        item.optJSONObject("playlistItemData")?.optString("videoId")?.takeIf { it.isNotBlank() }?.let { return it }

        item.optJSONObject("overlay")
            ?.optJSONObject("musicItemThumbnailOverlayRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("musicPlayButtonRenderer")
            ?.optJSONObject("playNavigationEndpoint")
            ?.optJSONObject("watchEndpoint")
            ?.optString("videoId")?.takeIf { it.isNotBlank() }?.let { return it }

        val cols = item.optJSONArray("flexColumns") ?: return null
        for (i in 0 until cols.length()) {
            val textObj = cols.getJSONObject(i).optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text")
            val runs = textObj?.optJSONArray("runs") ?: continue
            for (r in 0 until runs.length()) {
                val vid = runs.getJSONObject(r).optJSONObject("navigationEndpoint")
                    ?.optJSONObject("watchEndpoint")?.optString("videoId")
                if (!vid.isNullOrBlank()) return vid
            }
        }
        return null
    }

    private fun extractTextFromFlexColumn(item: JSONObject, colIndex: Int): String? {
        val cols = item.optJSONArray("flexColumns") ?: return null
        if (colIndex >= cols.length()) return null
        val runs = cols.getJSONObject(colIndex)
            .optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")
            ?.optJSONArray("runs") ?: return null
        if (runs.length() == 0) return null
        return runs.getJSONObject(0).optString("text").takeIf { it.isNotBlank() }
    }

    private fun extractArtistAndDuration(item: JSONObject): Pair<String, Double> {
        val cols = item.optJSONArray("flexColumns") ?: return "Desconocido" to 0.0
        if (cols.length() < 2) return "Desconocido" to 0.0

        val runs = cols.getJSONObject(1)
            .optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")
            ?.optJSONArray("runs") ?: return "Desconocido" to 0.0

        var artist = ""
        var durationSec = 0.0

        for (i in 0 until runs.length()) {
            val run = runs.getJSONObject(i)
            val text = run.optString("text").trim()
            if (text == "•" || text.isEmpty()) continue

            // Si es un formato de tiempo (ej. 3:45 o 1:02:15)
            if (text.contains(":") && text.all { it.isDigit() || it == ':' }) {
                durationSec = parseDurationToSeconds(text)
            } else if (artist.isEmpty()) {
                // El primer texto que no es separador es el artista
                artist = text
            }
        }

        // Si la duración no vino en flexColumns, revisar fixedColumns (listas y álbumes)
        if (durationSec == 0.0) {
            val fixedCols = item.optJSONArray("fixedColumns")
            if (fixedCols != null && fixedCols.length() > 0) {
                val fRuns = fixedCols.getJSONObject(0)
                    .optJSONObject("musicResponsiveListItemFixedColumnRenderer")
                    ?.optJSONObject("text")
                    ?.optJSONArray("runs")
                if (fRuns != null && fRuns.length() > 0) {
                    val timeStr = fRuns.getJSONObject(0).optString("text").trim()
                    if (timeStr.contains(":") && timeStr.all { it.isDigit() || it == ':' }) {
                        durationSec = parseDurationToSeconds(timeStr)
                    }
                }
            }
        }

        return (if (artist.isBlank()) "Desconocido" else artist) to durationSec
    }

    private fun extractThumbnailUrl(item: JSONObject): String? {
        val thumbs = item.optJSONObject("thumbnail")
            ?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")
            ?.optJSONArray("thumbnails") ?: return null
        if (thumbs.length() == 0) return null
        val raw = thumbs.getJSONObject(thumbs.length() - 1).optString("url")
        return optimizeThumbnailUrl(raw)
    }

    private fun optimizeThumbnailUrl(url: String): String {
        if (url.isBlank()) return url
        // Mejorar resolución de la imagen de YouTube Music
        return if (url.contains("=w") && url.contains("-h")) {
            url.replaceFirst(Regex("=w\\d+-h\\d+.*"), "=w544-h544-l90-rj")
        } else {
            url
        }
    }

    private fun parseDurationToSeconds(timeStr: String): Double {
        if (timeStr.isBlank()) return 0.0
        val parts = timeStr.trim().split(":")
        var seconds = 0.0
        try {
            when (parts.size) {
                1 -> seconds = parts[0].toDouble()
                2 -> seconds = (parts[0].toInt() * 60 + parts[1].toInt()).toDouble()
                3 -> seconds = (parts[0].toInt() * 3600 + parts[1].toInt() * 60 + parts[2].toInt()).toDouble()
            }
        } catch (_: Exception) { }
        return seconds
    }

    // ── Cliente HTTP Nativo (POST JSON) ───────────────────────────────────────

    private fun postJson(
        urlStr: String,
        jsonBody: String,
        userAgent: String,
        headers: Map<String, String> = emptyMap()
    ): String {
        val url = URL(urlStr)
        val conn = url.openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 12_000
            conn.readTimeout = 12_000
            conn.doOutput = true
            conn.doInput = true

            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            conn.setRequestProperty("User-Agent", userAgent)
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }

            OutputStreamWriter(conn.outputStream, "UTF-8").use { writer ->
                writer.write(jsonBody)
                writer.flush()
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    // ── Serialización JSON para DataStore ──────────────────────────────────────

    private fun resultsToJson(results: List<YoutubeSearchResult>): String {
        val array = JSONArray()
        results.forEach { r ->
            array.put(JSONObject().apply {
                put("videoId",     r.videoId)
                put("title",       r.title)
                put("artist",      r.artist)
                put("durationSec", r.durationSec)
                put("thumbUrl",    r.thumbnailUrl ?: "")
                put("album",       r.album)
            })
        }
        return array.toString()
    }

    private fun resultsFromJson(json: String): List<YoutubeSearchResult> = try {
        val array = JSONArray(json)
        (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            YoutubeSearchResult(
                videoId      = o.getString("videoId"),
                title        = o.getString("title"),
                artist       = o.getString("artist"),
                durationSec  = o.getDouble("durationSec"),
                thumbnailUrl = o.getString("thumbUrl").takeIf { it.isNotEmpty() },
                album        = o.optString("album", "")
            )
        }
    } catch (_: Exception) { emptyList() }
}
