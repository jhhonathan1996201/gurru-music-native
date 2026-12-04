package com.gurru.music.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gurru.music.data.ArtistCardData
import com.gurru.music.data.FavoritesRepository
import com.gurru.music.data.PlaylistRepository
import com.gurru.music.data.Track
import com.gurru.music.data.TrackOrigin
import com.gurru.music.data.YoutubeCardItem
import com.gurru.music.data.YoutubeHomeFeed
import com.gurru.music.data.YoutubeMoodChip
import com.gurru.music.data.YoutubePlayHistoryRepository
import com.gurru.music.data.YoutubePlayedTrack
import com.gurru.music.data.YoutubePlaylist
import com.gurru.music.data.YoutubeRepository
import com.gurru.music.data.normalizeForMatch
import com.gurru.music.data.YoutubeSearchResult
import com.gurru.music.player.PlayerManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/* Estado de preparación de una canción de YouTube. */
sealed class PrepareState {
    object Idle      : PrepareState()
    object Preparing : PrepareState()
    data class Error(val message: String, val result: YoutubeSearchResult) : PrepareState()
}

/* Estado de importación de una playlist desde URL/ID de YouTube. */
sealed class PlaylistImportState {
    object Idle      : PlaylistImportState()
    object Importing : PlaylistImportState()
    data class Success(val playlist: YoutubePlaylist) : PlaylistImportState()
    data class Error(val message: String) : PlaylistImportState()
}

/* Estado para abrir un álbum o playlist pública/comunitaria desde Inicio. */
data class BrowseCollectionState(
    val title: String,
    val subtitle: String,
    val thumbnailUrl: String?,
    val browseId: String,
    val loading: Boolean = false,
    val tracks: List<YoutubeSearchResult> = emptyList(),
    val error: String? = null
)

/* ViewModel de la pestaña YouTube. Gestiona búsqueda, reproducción,
   radio automática y persistencia de la última búsqueda. */
class YoutubeViewModel(application: Application) : AndroidViewModel(application) {

    private val _query   = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _results = MutableStateFlow<List<YoutubeSearchResult>>(emptyList())
    val results: StateFlow<List<YoutubeSearchResult>> = _results.asStateFlow()

    private val _searching = MutableStateFlow(false)
    val searching: StateFlow<Boolean> = _searching.asStateFlow()

    private val _prepareState = MutableStateFlow<PrepareState>(PrepareState.Idle)
    val prepareState: StateFlow<PrepareState> = _prepareState.asStateFlow()

    private val _recents = MutableStateFlow<List<YoutubeSearchResult>>(emptyList())
    val recents: StateFlow<List<YoutubeSearchResult>> = _recents.asStateFlow()

    private val _hideRecents = MutableStateFlow(false)
    val hideRecents: StateFlow<Boolean> = _hideRecents.asStateFlow()

    val youtubeFavorites: StateFlow<List<YoutubeSearchResult>> = FavoritesRepository.youtubeFavorites
    val youtubePlaylists: StateFlow<List<YoutubePlaylist>> = PlaylistRepository.youtubePlaylists
    val topPlayed: StateFlow<List<YoutubePlayedTrack>> = YoutubePlayHistoryRepository.topPlayed

    private val _recommendations = MutableStateFlow<List<YoutubeSearchResult>>(emptyList())
    val recommendations: StateFlow<List<YoutubeSearchResult>> = _recommendations.asStateFlow()

    private val _loadingRecommendations = MutableStateFlow(false)
    val loadingRecommendations: StateFlow<Boolean> = _loadingRecommendations.asStateFlow()

    /* Pantalla de Inicio estilo YouTube Music + importación de playlists */
    private val _homeFeed = MutableStateFlow(YoutubeHomeFeed())
    val homeFeed: StateFlow<YoutubeHomeFeed> = _homeFeed.asStateFlow()

    private val _loadingHome = MutableStateFlow(false)
    val loadingHome: StateFlow<Boolean> = _loadingHome.asStateFlow()

    private val _selectedMoodChip = MutableStateFlow<YoutubeMoodChip?>(null)
    val selectedMoodChip: StateFlow<YoutubeMoodChip?> = _selectedMoodChip.asStateFlow()

    private val _importState = MutableStateFlow<PlaylistImportState>(PlaylistImportState.Idle)
    val importState: StateFlow<PlaylistImportState> = _importState.asStateFlow()

    private val _openCollection = MutableStateFlow<BrowseCollectionState?>(null)
    val openCollection: StateFlow<BrowseCollectionState?> = _openCollection.asStateFlow()

    /* Tarjeta del artista oficial para la búsqueda */
    private val _artistCard = MutableStateFlow<ArtistCardData?>(null)
    val artistCard: StateFlow<ArtistCardData?> = _artistCard.asStateFlow()

    /* Compatibilidad para nombre del artista sugerido */
    private val _suggestedArtist = MutableStateFlow<String?>(null)
    val suggestedArtist: StateFlow<String?> = _suggestedArtist.asStateFlow()

    init {
        YoutubeRepository.init(application)
        FavoritesRepository.init(application)
        PlaylistRepository.init(application)
        YoutubePlayHistoryRepository.init(application)

        reloadFromRepository()
    }

    fun reloadFromRepository() {
        viewModelScope.launch {
            val (q, r) = YoutubeRepository.getLastSearch()
            _query.value   = q
            _results.value = r
            _recents.value = YoutubeRepository.getRecents()
            _hideRecents.value = YoutubeRepository.getHideRecents()
            val card = if (q.isNotBlank()) withContext(Dispatchers.IO) {
                YoutubeRepository.getArtistInfo(q)
            } ?: computeSuggestedArtistCard(r, q) else null
            _artistCard.value = card
            _suggestedArtist.value = card?.name
            refreshRecommendations(force = true)
            loadHomeFeed(force = false)
        }
    }

    // ── Pantalla de Inicio e Importación de Playlists ─────────────────────────

    fun loadHomeFeed(force: Boolean = false) {
        if (_loadingHome.value) return
        val current = _homeFeed.value
        val hasBaseFeed = current.quickPicks.isNotEmpty() ||
            current.trending.isNotEmpty() ||
            current.communityPlaylists.isNotEmpty()
        if (!force && hasBaseFeed) return

        viewModelScope.launch {
            _loadingHome.value = true
            try {
                val fresh = withContext(Dispatchers.IO) { YoutubeRepository.fetchHomeFeed(null) }
                _homeFeed.value = _homeFeed.value.copy(
                    chips = if (fresh.chips.isNotEmpty()) fresh.chips else _homeFeed.value.chips,
                    quickPicks = fresh.quickPicks,
                    trending = fresh.trending,
                    communityPlaylists = fresh.communityPlaylists,
                    newReleases = fresh.newReleases,
                    newVideos = fresh.newVideos
                )
            } catch (_: Exception) {
            } finally {
                _loadingHome.value = false
            }
        }
    }

    fun selectMoodChip(chip: YoutubeMoodChip?) {
        if (chip == null || _selectedMoodChip.value?.title == chip.title) {
            _selectedMoodChip.value = null
            _homeFeed.value = _homeFeed.value.copy(moodSections = emptyList())
            loadHomeFeed(force = false)
            return
        }
        _selectedMoodChip.value = chip
        viewModelScope.launch {
            _loadingHome.value = true
            try {
                val moodFeed = withContext(Dispatchers.IO) { YoutubeRepository.fetchHomeFeed(chip.params) }
                _homeFeed.value = _homeFeed.value.copy(
                    chips = if (moodFeed.chips.isNotEmpty()) moodFeed.chips else _homeFeed.value.chips,
                    moodSections = moodFeed.moodSections
                )
            } catch (_: Exception) {
            } finally {
                _loadingHome.value = false
            }
        }
    }

    fun importYoutubePlaylist(
        urlOrId: String,
        customName: String? = null,
        onImported: (YoutubePlaylist) -> Unit = {}
    ) {
        if (_importState.value is PlaylistImportState.Importing) return
        viewModelScope.launch {
            _importState.value = PlaylistImportState.Importing
            try {
                val imported = withContext(Dispatchers.IO) {
                    YoutubeRepository.fetchYoutubePlaylist(urlOrId)
                }
                val finalName = customName?.trim()?.takeIf { it.isNotEmpty() } ?: imported.title
                val created = PlaylistRepository.importYoutubePlaylist(finalName, imported.tracks)
                    ?: throw IllegalStateException("No se pudo guardar la playlist importada.")
                _importState.value = PlaylistImportState.Success(created)
                onImported(created)
            } catch (e: Exception) {
                _importState.value = PlaylistImportState.Error(
                    e.message ?: "No se pudo importar la playlist de YouTube."
                )
            }
        }
    }

    fun clearImportState() {
        _importState.value = PlaylistImportState.Idle
    }

    fun openBrowseCard(card: YoutubeCardItem, onOpenPlayer: () -> Unit) {
        val vid = card.videoId
        val bid = card.browseId
        if (bid == null && vid != null) {
            val track = YoutubeSearchResult(
                videoId = vid,
                title = card.title,
                artist = card.subtitle.ifBlank { "YouTube Music" },
                durationSec = 0.0,
                thumbnailUrl = card.thumbnailUrl
            )
            play(track, fromSearch = true, onOpenPlayer = onOpenPlayer)
            return
        }
        if (bid.isNullOrBlank()) return

        _openCollection.value = BrowseCollectionState(
            title = card.title,
            subtitle = card.subtitle,
            thumbnailUrl = card.thumbnailUrl,
            browseId = bid,
            loading = true
        )
        viewModelScope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) {
                    YoutubeRepository.fetchBrowseCollection(
                        browseId = bid,
                        fallbackTitle = card.title,
                        fallbackThumb = card.thumbnailUrl
                    )
                }
                _openCollection.value = _openCollection.value?.let { cur ->
                    if (cur.browseId == bid) {
                        cur.copy(
                            title = loaded.title.ifBlank { cur.title },
                            thumbnailUrl = loaded.thumbnailUrl ?: cur.thumbnailUrl,
                            loading = false,
                            tracks = loaded.tracks,
                            error = null
                        )
                    } else cur
                }
            } catch (e: Exception) {
                _openCollection.value = _openCollection.value?.let { cur ->
                    if (cur.browseId == bid) {
                        cur.copy(
                            loading = false,
                            error = e.message ?: "No se pudieron cargar las canciones."
                        )
                    } else cur
                }
            }
        }
    }

    fun closeBrowseCollection() {
        _openCollection.value = null
    }

    fun saveOpenCollectionAsPlaylist(): YoutubePlaylist? {
        val col = _openCollection.value ?: return null
        if (col.tracks.isEmpty()) return null
        return PlaylistRepository.importYoutubePlaylist(col.title, col.tracks)
    }

    fun playTrackList(
        items: List<YoutubeSearchResult>,
        startIndex: Int = 0,
        onOpenPlayer: () -> Unit
    ) = playYoutubeList(items, startIndex, onOpenPlayer)

    // ── Búsqueda ───────────────────────────────────────────────────────────────

    fun setQuery(q: String) {
        _query.value = q
        // Si se borra el texto, también se borran los resultados para que
        // no queden resultados viejos con el buscador vacío
        if (q.isBlank()) {
            _results.value = emptyList()
            _artistCard.value = null
            _suggestedArtist.value = null
        }
    }

    fun search() {
        val q = _query.value.trim()
        if (q.isBlank() || _searching.value) return
        viewModelScope.launch(Dispatchers.IO) {
            _searching.value = true
            try {
                val results = YoutubeRepository.search(q)
                val card = YoutubeRepository.getArtistInfo(q) ?: computeSuggestedArtistCard(results, q)
                _results.value = results
                _artistCard.value = card
                _suggestedArtist.value = card?.name
            }
            catch (_: Exception) { /* mantener resultados anteriores si falla la red */ }
            finally { _searching.value = false }
        }
    }

    // ── Reproducción ───────────────────────────────────────────────────────────

    /* Pone a sonar una canción desde la lista de búsqueda.
       Muestra "Preparando…" mientras obtiene la URL del stream y la
       guarda en Recientes solo si llega de la lista de resultados.
       IMPORTANTE: la URL se extrae en IO pero PlayerManager se llama en Main
       porque ExoPlayer solo acepta operaciones desde el hilo principal. */
    fun play(result: YoutubeSearchResult, fromSearch: Boolean = true, onOpenPlayer: () -> Unit) {
        viewModelScope.launch {                            // Main por defecto
            _prepareState.value = PrepareState.Preparing
            try {
                // Extracción de URL → IO (red + parsing)
                val url = withContext(Dispatchers.IO) {
                    YoutubeRepository.getStreamUrl(result.videoId)
                }
                val track = result.toTrack(url)

                // PlayerManager y onOpenPlayer → Main (ExoPlayer lo exige)
                PlayerManager.playQueue(listOf(track), 0)

                if (fromSearch) {
                    withContext(Dispatchers.IO) {
                        YoutubeRepository.addRecent(result)
                    }
                    _recents.value = YoutubeRepository.getRecents()
                }
                _prepareState.value = PrepareState.Idle
                onOpenPlayer()
            } catch (e: Exception) {
                _prepareState.value = PrepareState.Error(
                    message = e.message ?: "Error desconocido",
                    result  = result
                )
            }
        }
    }

    fun retry(result: YoutubeSearchResult, onOpenPlayer: () -> Unit) {
        _prepareState.value = PrepareState.Idle
        play(result, fromSearch = true, onOpenPlayer = onOpenPlayer)
    }

    fun dismissError() { _prepareState.value = PrepareState.Idle }

    fun toggleFavorite(result: YoutubeSearchResult): Boolean =
        FavoritesRepository.toggleYoutubeFavorite(result)

    fun setHideRecents(hide: Boolean) {
        _hideRecents.value = hide
        viewModelScope.launch(Dispatchers.IO) {
            YoutubeRepository.setHideRecents(hide)
        }
    }

    fun toggleHideRecents() = setHideRecents(!_hideRecents.value)

    fun createPlaylist(name: String): YoutubePlaylist? =
        PlaylistRepository.createYoutubePlaylist(name)

    fun deletePlaylist(playlistId: String) =
        PlaylistRepository.deleteYoutubePlaylist(playlistId)

    fun renamePlaylist(playlistId: String, newName: String) =
        PlaylistRepository.renameYoutubePlaylist(playlistId, newName)

    fun addTrackToPlaylist(playlistId: String, result: YoutubeSearchResult): Boolean =
        PlaylistRepository.addTrackToYoutubePlaylist(playlistId, result)

    fun removeTrackFromPlaylist(playlistId: String, videoId: String) =
        PlaylistRepository.removeTrackFromYoutubePlaylist(playlistId, videoId)

    fun playFavorites(startIndex: Int = 0, onOpenPlayer: () -> Unit) =
        playYoutubeList(youtubeFavorites.value, startIndex, onOpenPlayer)

    fun playPlaylist(playlist: YoutubePlaylist, startIndex: Int = 0, onOpenPlayer: () -> Unit) =
        playYoutubeList(playlist.tracks, startIndex, onOpenPlayer)

    fun playTopPlayed(startIndex: Int = 0, onOpenPlayer: () -> Unit) =
        playYoutubeList(topPlayed.value.map { it.track }, startIndex, onOpenPlayer)

    fun playRecommendations(startIndex: Int = 0, onOpenPlayer: () -> Unit) =
        playYoutubeList(_recommendations.value, startIndex, onOpenPlayer)

    fun refreshRecommendations(force: Boolean = false) {
        if (_loadingRecommendations.value) return
        if (!force && _recommendations.value.isNotEmpty()) return

        val seedIds = LinkedHashSet<String>().apply {
            topPlayed.value.take(3).forEach { add(it.track.videoId) }
            _recents.value.take(3).forEach { if (size < 3) add(it.videoId) }
            youtubeFavorites.value.take(3).forEach { if (size < 3) add(it.videoId) }
        }.toList()

        if (seedIds.isEmpty()) {
            _recommendations.value = emptyList()
            return
        }

        viewModelScope.launch(Dispatchers.IO) {
            _loadingRecommendations.value = true
            try {
                val lists = coroutineScope {
                    seedIds.map { id ->
                        async {
                            try { YoutubeRepository.getRelated(id) } catch (_: Exception) { emptyList() }
                        }
                    }.awaitAll()
                }
                val excludedIds = seedIds.toHashSet()
                val seenIds = HashSet<String>()
                val seenKeys = HashSet<String>()
                val merged = mutableListOf<YoutubeSearchResult>()
                val maxLen = lists.maxOfOrNull { it.size } ?: 0
                for (i in 0 until maxLen) {
                    for (list in lists) {
                        val candidate = list.getOrNull(i) ?: continue
                        if (candidate.videoId in excludedIds) continue
                        val titleKey = "${normalizeForMatch(candidate.artist)}|${normalizeForMatch(candidate.title)}"
                        if (seenIds.add(candidate.videoId) && seenKeys.add(titleKey)) {
                            merged.add(candidate)
                            if (merged.size >= 20) break
                        }
                    }
                    if (merged.size >= 20) break
                }
                _recommendations.value = merged
            } catch (_: Exception) {
            } finally {
                _loadingRecommendations.value = false
            }
        }
    }

    /* Reproduce una lista de YouTube desde la posición indicada.
       Resuelve al instante la canción elegida y encola toda la lista. */
    private fun playYoutubeList(
        items: List<YoutubeSearchResult>,
        startIndex: Int,
        onOpenPlayer: () -> Unit
    ) {
        if (items.isEmpty() || startIndex !in items.indices) return
        viewModelScope.launch {
            _prepareState.value = PrepareState.Preparing
            try {
                val fullQueue = items.map { res ->
                    Track(
                        id = "youtube-${res.videoId}",
                        title = res.title,
                        artist = res.artist,
                        album = res.album,
                        durationSec = res.durationSec,
                        artUri = res.thumbnailUrl,
                        audioUri = "",
                        folder = "",
                        origin = TrackOrigin.YOUTUBE,
                        youtubeId = res.videoId
                    )
                }
                val target = items[startIndex]
                val url = withContext(Dispatchers.IO) {
                    YoutubeRepository.getStreamUrl(target.videoId)
                }
                val readyQueue = fullQueue.toMutableList().also {
                    it[startIndex] = it[startIndex].copy(audioUri = url)
                }
                PlayerManager.playQueue(readyQueue, startIndex)
                _prepareState.value = PrepareState.Idle
                onOpenPlayer()

                withContext(Dispatchers.IO) {
                    val nextEnd = minOf(startIndex + 3, items.size)
                    for (i in (startIndex + 1) until nextEnd) {
                        try {
                            YoutubeRepository.prefetch(items[i].videoId)
                        } catch (_: Exception) { }
                    }
                }
            } catch (e: Exception) {
                _prepareState.value = PrepareState.Error(
                    message = e.message ?: "Error desconocido",
                    result = items[startIndex]
                )
            }
        }
    }

    /* Borra la búsqueda actual (texto y resultados) y la última búsqueda
       guardada, para que no vuelva al reabrir la app. */
    fun clearSearch() {
        _query.value = ""
        _results.value = emptyList()
        _artistCard.value = null
        _suggestedArtist.value = null
        viewModelScope.launch(Dispatchers.IO) {
            YoutubeRepository.clearLastSearch()
        }
    }

    private fun computeSuggestedArtistCard(results: List<YoutubeSearchResult>, query: String): ArtistCardData? {
        val name = computeSuggestedArtist(results, query) ?: return null
        val thumb = results.firstOrNull { it.artist == name }?.thumbnailUrl
        return ArtistCardData(
            name = name,
            imageUrl = thumb,
            subtitle = "Artista · Ver canciones y álbumes"
        )
    }

    /* Artista sugerido para la tarjeta "Ver artista": el artista de los
       resultados de búsqueda. Se resuelve por el campo artista (no por
       el nombre de una canción): si la búsqueda coincide con un artista,
       es ese; si no, el artista más frecuente entre los resultados. */
    private fun computeSuggestedArtist(results: List<YoutubeSearchResult>, query: String): String? {
        if (results.isEmpty()) return null
        val q = normalizeForMatch(query)
        val byArtist = results.groupBy { it.artist.trim() }.filterKeys { it.isNotBlank() }
        if (byArtist.isEmpty()) return null
        // 1. Un artista cuyo nombre coincide con la búsqueda
        val exact = byArtist.keys.firstOrNull { a ->
            val an = normalizeForMatch(a)
            an.isNotBlank() && (an == q || q.contains(an) || an.contains(q))
        }
        if (exact != null) return exact
        // 2. El artista más frecuente, solo si se repite o es el único
        val (top, list) = byArtist.maxByOrNull { it.value.size } ?: return null
        return if (list.size >= 2 || byArtist.size == 1) top else null
    }
}
