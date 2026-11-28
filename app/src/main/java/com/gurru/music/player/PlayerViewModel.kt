package com.gurru.music.player

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gurru.music.data.FavoritesRepository
import com.gurru.music.data.LibrarySortOrder
import com.gurru.music.data.LocalPlaylist
import com.gurru.music.data.LyricsCache
import com.gurru.music.data.LyricsData
import com.gurru.music.data.LyricsRepository
import com.gurru.music.data.MediaStoreScanner
import com.gurru.music.data.PlayCountRepository
import com.gurru.music.data.PlaylistRepository
import com.gurru.music.data.ThemeRepository
import com.gurru.music.data.Track
import com.gurru.music.data.TrackOrigin
import com.gurru.music.data.YoutubePlaylist
import com.gurru.music.data.YoutubeRepository
import com.gurru.music.data.YoutubeSearchResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/* Estado que comparten la Biblioteca y el Reproductor: la lista de
   canciones locales escaneadas, la búsqueda, el permiso de audio y todo
   el estado del reproductor (que vive en PlayerManager). */
class PlayerViewModel(application: Application) : AndroidViewModel(application) {

    private val scanner = MediaStoreScanner(application.applicationContext)
    private val playCounts = PlayCountRepository(application.applicationContext)
    private val settingsRepo = ThemeRepository(application.applicationContext)


    val queue = PlayerManager.queue
    val currentTrack = PlayerManager.currentTrack
    val currentIndex = PlayerManager.currentIndex
    val isPlaying = PlayerManager.isPlaying
    val positionMs = PlayerManager.positionMs
    val durationMs = PlayerManager.durationMs
    val shuffle = PlayerManager.shuffle
    val repeatMode = PlayerManager.repeatMode
    val mixMode = PlayerManager.mixMode
    val tempo = PlayerManager.tempo

    val localFavoriteIds = FavoritesRepository.localFavoriteIds
    val youtubeFavorites = FavoritesRepository.youtubeFavorites
    val localPlaylists: StateFlow<List<LocalPlaylist>> = PlaylistRepository.localPlaylists
    val youtubePlaylists: StateFlow<List<YoutubePlaylist>> = PlaylistRepository.youtubePlaylists
    val sortOrder: StateFlow<LibrarySortOrder> = settingsRepo.librarySortOrder
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LibrarySortOrder.ALPHABETICAL)

    private val _resolvedAlbumForTrack = MutableStateFlow<Pair<String, String>?>(null)
    val resolvedAlbumForTrack: StateFlow<Pair<String, String>?> = _resolvedAlbumForTrack.asStateFlow()

    private val _tracks = MutableStateFlow<List<Track>>(emptyList())
    val tracks: StateFlow<List<Track>> = _tracks.asStateFlow()

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()

    private val _hasPermission = MutableStateFlow(scanner.hasPermission())
    val hasPermission: StateFlow<Boolean> = _hasPermission.asStateFlow()

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    // ── Letras de canciones (multi-fuente y sincronizadas) ─────────────────────
    private val _lyricsData = MutableStateFlow<LyricsData?>(null)
    val lyricsData: StateFlow<LyricsData?> = _lyricsData.asStateFlow()

    private val _loadingLyrics = MutableStateFlow(false)
    val loadingLyrics: StateFlow<Boolean> = _loadingLyrics.asStateFlow()

    private val _lyricsOffsetMs = MutableStateFlow(0L)
    val lyricsOffsetMs: StateFlow<Long> = _lyricsOffsetMs.asStateFlow()

    private val _pendingLibraryAlbum = MutableStateFlow<String?>(null)
    val pendingLibraryAlbum: StateFlow<String?> = _pendingLibraryAlbum.asStateFlow()

    private var currentLyricsTrackId: String? = null

    // ── Descargar letras de toda la Biblioteca ──────────────────────────
    private val _lyricsBatchRunning = MutableStateFlow(false)
    val lyricsBatchRunning: StateFlow<Boolean> = _lyricsBatchRunning.asStateFlow()
    private val _lyricsBatchDone = MutableStateFlow(0)
    val lyricsBatchDone: StateFlow<Int> = _lyricsBatchDone.asStateFlow()
    private val _lyricsBatchTotal = MutableStateFlow(0)
    val lyricsBatchTotal: StateFlow<Int> = _lyricsBatchTotal.asStateFlow()
    private val _lyricsBatchFound = MutableStateFlow(0)
    val lyricsBatchFound: StateFlow<Int> = _lyricsBatchFound.asStateFlow()
    private val _lyricsBatchFinished = MutableStateFlow(false)
    val lyricsBatchFinished: StateFlow<Boolean> = _lyricsBatchFinished.asStateFlow()

    /* Baja las letras de todas las canciones locales de la Biblioteca y
       las guarda en el caché de la app (para verlas sin internet). Las
       que ya tienen letra guardada se saltan. Corre en segundo plano y
       reporta el avance para mostrarlo en Ajustes. */
    fun downloadLibraryLyrics() {
        if (_lyricsBatchRunning.value) return
        val localTracks = _tracks.value.filter { it.origin == TrackOrigin.LOCAL }
        if (localTracks.isEmpty()) return
        viewModelScope.launch {
            _lyricsBatchRunning.value = true
            _lyricsBatchFinished.value = false
            _lyricsBatchTotal.value = localTracks.size
            _lyricsBatchDone.value = 0
            _lyricsBatchFound.value = 0
            var found = 0
            for ((index, track) in localTracks.withIndex()) {
                try {
                    if (LyricsCache.has(track.artist, track.title)) {
                        found++
                    } else {
                        val data = LyricsRepository.getLyrics(track)
                        if (data != null) found++
                    }
                } catch (_: Exception) {
                }
                _lyricsBatchDone.value = index + 1
                _lyricsBatchFound.value = found
            }
            _lyricsBatchRunning.value = false
            _lyricsBatchFinished.value = true
        }
    }

    init {
        FavoritesRepository.init(application)
        PlaylistRepository.init(application)
        if (_hasPermission.value) scanLibrary()
        // Cada vez que empieza una canción local distinta, suma 1 a su
        // contador (base de "Mezclas para ti"). El guardado evita contar
        // dos veces la misma canción si el estado se reemite.
        viewModelScope.launch {
            var lastCountedId: String? = null
            currentTrack.collect { track ->
                if (track != null && track.origin == TrackOrigin.LOCAL && track.id != lastCountedId) {
                    lastCountedId = track.id
                    playCounts.increment(track.id)
                }

                // Cargar letras, desfase guardado y completar álbum en background si falta
                if (track != null && track.id != currentLyricsTrackId) {
                    currentLyricsTrackId = track.id
                    _lyricsData.value = null
                    _lyricsOffsetMs.value = LyricsCache.getOffsetMs(track.artist, track.title)
                    _resolvedAlbumForTrack.value = null
                    loadLyricsForCurrentTrack()
                    if (track.origin == TrackOrigin.YOUTUBE && track.album.isBlank()) {
                        launch(Dispatchers.IO) {
                            val meta = YoutubeRepository.resolveTrackMetadata(
                                videoId = track.youtubeId.orEmpty(),
                                title = track.title,
                                artist = track.artist
                            )
                            if (meta != null && meta.album.isNotBlank() && currentTrack.value?.id == track.id) {
                                _resolvedAlbumForTrack.value = track.id to meta.album
                            }
                        }
                    }
                } else if (track == null) {
                    currentLyricsTrackId = null
                    _lyricsData.value = null
                    _lyricsOffsetMs.value = 0L
                    _resolvedAlbumForTrack.value = null
                }
            }
        }
    }

    fun loadLyricsForCurrentTrack() {
        val track = currentTrack.value ?: return
        viewModelScope.launch {
            _loadingLyrics.value = true
            try {
                _lyricsData.value = LyricsRepository.getLyrics(track)
                _lyricsOffsetMs.value = LyricsCache.getOffsetMs(track.artist, track.title)
            } catch (_: Exception) {
                _lyricsData.value = null
            } finally {
                _loadingLyrics.value = false
            }
        }
    }

    fun adjustLyricsOffset(deltaMs: Long) {
        val track = currentTrack.value ?: return
        val updated = (_lyricsOffsetMs.value + deltaMs).coerceIn(-30_000L, 30_000L)
        _lyricsOffsetMs.value = updated
        LyricsCache.saveOffsetMs(track.artist, track.title, updated)
    }

    fun resetLyricsOffset() {
        val track = currentTrack.value ?: return
        _lyricsOffsetMs.value = 0L
        LyricsCache.saveOffsetMs(track.artist, track.title, 0L)
    }

    fun requestLibraryAlbum(albumName: String) {
        _pendingLibraryAlbum.value = albumName
    }

    fun consumePendingLibraryAlbum() {
        _pendingLibraryAlbum.value = null
    }


    fun checkPermission() {
        _hasPermission.value = scanner.hasPermission()
        if (_hasPermission.value && _tracks.value.isEmpty()) scanLibrary()
    }

    fun onPermissionResult(granted: Boolean) {
        _hasPermission.value = granted
        if (granted) scanLibrary()
    }

    fun requiredPermission(): String = scanner.requiredPermission()

    fun setQuery(q: String) {
        _query.value = q
    }

    fun scanLibrary() {
        if (_scanning.value) return
        viewModelScope.launch {
            _scanning.value = true
            try {
                _tracks.value = scanner.scan()
            } catch (_: Exception) {
                _tracks.value = emptyList()
            } finally {
                _scanning.value = false
            }
        }
    }

    fun playQueue(tracks: List<Track>, index: Int) = PlayerManager.playQueue(tracks, index)
    fun playAt(index: Int) = PlayerManager.playAt(index)
    fun togglePlay() = PlayerManager.togglePlay()
    fun next() = PlayerManager.next()
    fun prev() = PlayerManager.prev()
    fun seekTo(positionMs: Long) = PlayerManager.seekTo(positionMs)
    fun toggleShuffle() = PlayerManager.toggleShuffle()
    fun cycleRepeat() = PlayerManager.cycleRepeat()
    fun playUserMix(tracks: List<Track>, crossfadeSec: Int, beatmatch: Boolean = true) =
        PlayerManager.playUserMix(tracks, crossfadeSec, beatmatch)
    fun setTempo(speed: Float) = PlayerManager.setTempo(speed)
    fun toggleFavorite(track: Track): Boolean = FavoritesRepository.toggleTrackFavorite(track)
    fun toggleLocalFavorite(trackId: String): Boolean = FavoritesRepository.toggleLocalFavorite(trackId)

    fun setSortOrder(order: LibrarySortOrder) {
        viewModelScope.launch { settingsRepo.setLibrarySortOrder(order) }
    }

    fun createLocalPlaylist(name: String): LocalPlaylist? =
        PlaylistRepository.createLocalPlaylist(name)

    fun deleteLocalPlaylist(playlistId: String) =
        PlaylistRepository.deleteLocalPlaylist(playlistId)

    fun renameLocalPlaylist(playlistId: String, newName: String) =
        PlaylistRepository.renameLocalPlaylist(playlistId, newName)

    fun addTrackToLocalPlaylist(playlistId: String, trackId: String): Boolean =
        PlaylistRepository.addTrackToLocalPlaylist(playlistId, trackId)

    fun removeTrackFromLocalPlaylist(playlistId: String, trackId: String) =
        PlaylistRepository.removeTrackFromLocalPlaylist(playlistId, trackId)

    fun createYoutubePlaylist(name: String): YoutubePlaylist? =
        PlaylistRepository.createYoutubePlaylist(name)

    fun addTrackToYoutubePlaylist(playlistId: String, track: Track): Boolean {
        val vid = track.youtubeId ?: return false
        return PlaylistRepository.addTrackToYoutubePlaylist(
            playlistId,
            YoutubeSearchResult(
                videoId = vid,
                title = track.title,
                artist = track.artist,
                durationSec = track.durationSec,
                thumbnailUrl = track.artUri,
                album = effectiveAlbum(track)
            )
        )
    }

    fun effectiveAlbum(track: Track): String {
        if (track.album.isNotBlank()) return track.album
        val resolved = _resolvedAlbumForTrack.value
        return if (resolved != null && resolved.first == track.id) resolved.second else ""
    }

    suspend fun resolveAlbumForNavigation(track: Track): String? {
        val known = effectiveAlbum(track)
        if (known.isNotBlank()) return known
        if (track.origin != TrackOrigin.YOUTUBE) return null
        val meta = withContext(Dispatchers.IO) {
            YoutubeRepository.resolveTrackMetadata(
                videoId = track.youtubeId.orEmpty(),
                title = track.title,
                artist = track.artist
            )
        }
        val alb = meta?.album?.takeIf { it.isNotBlank() } ?: return null
        _resolvedAlbumForTrack.value = track.id to alb
        return alb
    }
}
