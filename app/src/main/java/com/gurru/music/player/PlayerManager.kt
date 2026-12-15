package com.gurru.music.player

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Looper
import android.os.PowerManager
import androidx.annotation.OptIn
import androidx.annotation.VisibleForTesting
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.gurru.music.data.AudioQualityDetector
import com.gurru.music.data.AudioStreamInfo
import com.gurru.music.data.HiResAudioPreferences
import com.gurru.music.data.PlaybackStateStore
import com.gurru.music.data.SavedPlaybackState
import com.gurru.music.data.Track
import com.gurru.music.data.TrackOrigin
import com.gurru.music.data.YoutubePlayHistoryRepository
import com.gurru.music.data.YoutubeRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/* Modo de repetición (ciclo: apagado -> todo -> una -> apagado). */
enum class RepeatMode { OFF, ALL, ONE }

/* Dueño único del ExoPlayer. Lo comparten la interfaz (PlayerViewModel)
   y el servicio en segundo plano (MusicService), así la música sigue
   sonando al salir de la app o apagar la pantalla. La cola de
   reproducción se gestiona en ShuffleQueueManager y ExoPlayer carga
   UNA sola canción a la vez para respetar el orden activo (incluyendo
   lista aleatoria consistente) y los modos de repetición. */
@OptIn(UnstableApi::class)
object PlayerManager {

    private lateinit var appContext: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var pollingJob: Job? = null
    private var radioJob: Job? = null
    private var ownsPlayer = false

    private val queueLock = Any()
    private val queueManager = ShuffleQueueManager()
    private var loadGeneration = 0L
    private var queueEpoch = 0L
    private var retryCountForCurrentTrack = 0
    private var consecutiveSkipCount = 0
    private var pendingRestorePositionMs = 0L
    private var lastPersistMs = 0L
    private var radioSeedTrackId: String? = null
    private var awaitingRadioAutoAdvance = false
    private var lastRecordedYoutubeId: String? = null
    private var nearEndPrefetchedTrackId: String? = null
    private var transitionWakeLock: PowerManager.WakeLock? = null
    private var transitionWifiLock: WifiManager.WifiLock? = null

    @Volatile
    var roomModeActive: Boolean = false
    var roomTrackEndedListener: ((videoId: String) -> Unit)? = null
    private var pendingStartPaused: Boolean = false
    private var pendingStartPositionProvider: (() -> Long)? = null

    internal var metadataHintListener: ((MediaMetadata) -> Unit)? = null
    internal var transitionStateListener: (() -> Unit)? = null

    @VisibleForTesting
    internal var relatedTracksFetcher: (suspend (Track) -> List<Track>)? = null

    @VisibleForTesting
    internal var streamUrlResolver: (suspend (videoId: String, forceRefresh: Boolean) -> String)? = null

    lateinit var player: ExoPlayer
        private set

    private val _queue = MutableStateFlow<List<Track>>(emptyList())
    val queue: StateFlow<List<Track>> = _queue.asStateFlow()

    private val _currentIndex = MutableStateFlow(-1)
    val currentIndex: StateFlow<Int> = _currentIndex.asStateFlow()

    private val _currentTrack = MutableStateFlow<Track?>(null)
    val currentTrack: StateFlow<Track?> = _currentTrack.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _isResolvingTrack = MutableStateFlow(false)
    val isResolvingTrack: StateFlow<Boolean> = _isResolvingTrack.asStateFlow()

    private val _isTransitioningYoutube = MutableStateFlow(false)
    val isTransitioningYoutube: StateFlow<Boolean> = _isTransitioningYoutube.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    private val _shuffle = MutableStateFlow(false)
    val shuffle: StateFlow<Boolean> = _shuffle.asStateFlow()

    private val _repeatMode = MutableStateFlow(RepeatMode.OFF)
    val repeatMode: StateFlow<RepeatMode> = _repeatMode.asStateFlow()

    private val _currentAudioInfo = MutableStateFlow<AudioStreamInfo?>(null)
    val currentAudioInfo: StateFlow<AudioStreamInfo?> = _currentAudioInfo.asStateFlow()

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            when (state) {
                Player.STATE_READY -> {
                    retryCountForCurrentTrack = 0
                    consecutiveSkipCount = 0
                    val dynamicPos = pendingStartPositionProvider?.invoke()
                    pendingStartPositionProvider = null
                    val restorePos = dynamicPos ?: pendingRestorePositionMs
                    pendingRestorePositionMs = 0L
                    if (restorePos > 0L) {
                        val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: Long.MAX_VALUE
                        player.seekTo(restorePos.coerceIn(0L, dur))
                    }
                    if (pendingStartPaused) {
                        pendingStartPaused = false
                        player.pause()
                    }
                    val currentId = _currentTrack.value?.id
                    if (currentId != null && player.currentMediaItem?.mediaId == currentId) {
                        val d = player.duration
                        if (d != C.TIME_UNSET && d > 0L) {
                            _durationMs.value = d
                            syncCurrentMediaItemDuration(d)
                        }
                    }
                }
                Player.STATE_ENDED -> onTrackEnded()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val idx = _currentIndex.value
            val track = _currentTrack.value ?: return
            if (track.origin == TrackOrigin.YOUTUBE && track.youtubeId != null && retryCountForCurrentTrack < 2) {
                retryCountForCurrentTrack++
                YoutubeRepository.invalidateStreamUrl(track.youtubeId)
                loadAt(idx, forceRefreshUrl = true)
                return
            }
            val queueSize = _queue.value.size
            if (queueSize > 1 && consecutiveSkipCount < minOf(queueSize - 1, 5)) {
                consecutiveSkipCount++
                val nextIdx = synchronized(queueLock) {
                    queueManager.nextIndex(autoAdvance = false)
                }
                if (nextIdx != null && nextIdx != idx) {
                    playAt(nextIdx)
                    return
                }
            }
            _isResolvingTrack.value = false
            updateTransitionState()
            _isPlaying.value = false
        }

        override fun onIsPlayingChanged(playing: Boolean) {
            _isPlaying.value = playing
            if (!playing) {
                persistPlaybackState()
            }
            if (::player.isInitialized) {
                val currentId = _currentTrack.value?.id
                if (currentId != null && player.currentMediaItem?.mediaId == currentId) {
                    _positionMs.value = player.currentPosition.coerceAtLeast(0L)
                    val d = player.duration
                    if (d != C.TIME_UNSET && d > 0L) {
                        _durationMs.value = d
                    }
                }
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            if (::player.isInitialized) {
                _positionMs.value = player.currentPosition.coerceAtLeast(0L)
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            val activeTrack = _currentTrack.value
            var foundFormat: Format? = null
            for (group in tracks.groups) {
                if (group.type == C.TRACK_TYPE_AUDIO && group.isSelected) {
                    for (i in 0 until group.length) {
                        if (group.isTrackSelected(i)) {
                            foundFormat = group.getTrackFormat(i)
                            break
                        }
                    }
                    if (foundFormat != null) break
                }
            }
            if (foundFormat != null) {
                val runtimeCodec = AudioQualityDetector.codecFromMimeOrExtension(
                    mimeType = foundFormat.sampleMimeType ?: foundFormat.codecs,
                    fileNameOrPath = activeTrack?.audioUri
                )
                val runtimeSampleRate = foundFormat.sampleRate
                    .takeIf { it != Format.NO_VALUE && it > 0 } ?: 0
                val runtimeBitDepth = AudioQualityDetector.bitDepthFromPcmEncoding(foundFormat.pcmEncoding)
                val rawBitrate = when {
                    foundFormat.bitrate != Format.NO_VALUE && foundFormat.bitrate > 0 ->
                        foundFormat.bitrate
                    foundFormat.averageBitrate != Format.NO_VALUE && foundFormat.averageBitrate > 0 ->
                        foundFormat.averageBitrate
                    else -> 0
                }
                val runtimeBitrateKbps = if (rawBitrate > 0) rawBitrate / 1000 else 0
                val runtimeChannels = foundFormat.channelCount
                    .takeIf { it != Format.NO_VALUE && it > 0 } ?: 0
                _currentAudioInfo.value = AudioQualityDetector.mergeTrackAndRuntimeFormat(
                    track = activeTrack,
                    runtimeCodec = runtimeCodec,
                    runtimeSampleRateHz = runtimeSampleRate,
                    runtimeBitDepth = runtimeBitDepth,
                    runtimeBitrateKbps = runtimeBitrateKbps,
                    runtimeChannels = runtimeChannels
                )
            }
        }
    }

    fun init(context: Context) {
        if (::appContext.isInitialized && ::player.isInitialized) return
        appContext = context.applicationContext
        PlaybackStateStore.init(appContext)
        HiResAudioPreferences.init(appContext)
        val floatPcm = HiResAudioPreferences.isFloatPcmEnabled(appContext)
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(YoutubeRepository.STREAM_USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)
        val dataSourceFactory = DefaultDataSource.Factory(appContext, httpFactory)
        val attrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.CONTENT_TYPE_MUSIC)
            .build()
        val renderersFactory = object : DefaultRenderersFactory(appContext) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(floatPcm)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .build()
            }
        }.setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
        player = ExoPlayer.Builder(appContext, renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setAudioAttributes(attrs, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        ownsPlayer = true
        player.addListener(listener)
        restoreSavedPlaybackState()
        startPolling()
    }

    @VisibleForTesting
    internal fun initForTesting(
        context: Context,
        testPlayer: ExoPlayer,
        startPolling: Boolean = true
    ) {
        tearDownInternal()
        appContext = context.applicationContext
        player = testPlayer
        ownsPlayer = false
        player.addListener(listener)
        if (startPolling) {
            startPolling()
        }
    }

    @VisibleForTesting
    internal fun resetForTesting() {
        tearDownInternal()
    }

    private fun tearDownInternal() {
        pollingJob?.cancel()
        pollingJob = null
        radioJob?.cancel()
        radioJob = null
        ++loadGeneration
        ++queueEpoch
        _currentAudioInfo.value = null
        if (::player.isInitialized) {
            try {
                player.removeListener(listener)
                if (ownsPlayer) {
                    player.release()
                }
            } catch (_: Exception) {
            }
        }
        ownsPlayer = false
        synchronized(queueLock) {
            queueManager.clear()
            syncQueueStateLocked()
        }
        _currentTrack.value = null
        _isPlaying.value = false
        _isResolvingTrack.value = false
        _positionMs.value = 0L
        _durationMs.value = 0L
        retryCountForCurrentTrack = 0
        consecutiveSkipCount = 0
        pendingRestorePositionMs = 0L
        radioSeedTrackId = null
        awaitingRadioAutoAdvance = false
        lastRecordedYoutubeId = null
        nearEndPrefetchedTrackId = null
        _isTransitioningYoutube.value = false
        releaseTransitionLocks()
        serviceStarted = false
        roomModeActive = false
        roomTrackEndedListener = null
        pendingStartPaused = false
        pendingStartPositionProvider = null
        metadataHintListener = null
        transitionStateListener = null
        relatedTracksFetcher = null
        streamUrlResolver = null
    }

    private fun updateTransitionState() {
        val active = _isResolvingTrack.value || awaitingRadioAutoAdvance
        val changed = _isTransitioningYoutube.value != active
        _isTransitioningYoutube.value = active
        if (active) {
            acquireTransitionLocks()
        } else {
            releaseTransitionLocks()
        }
        if (changed) {
            runOnMain { transitionStateListener?.invoke() }
        }
    }

    private fun acquireTransitionLocks() {
        if (!ownsPlayer || !::appContext.isInitialized) return
        runCatching {
            val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            if (pm != null) {
                val lock = transitionWakeLock ?: pm.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "GurruMusic:YoutubeTransition"
                ).also {
                    it.setReferenceCounted(false)
                    transitionWakeLock = it
                }
                if (!lock.isHeld) {
                    lock.acquire(30_000L)
                }
            }
        }
        runCatching {
            val wm = appContext.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            if (wm != null) {
                val lock = transitionWifiLock ?: run {
                    @Suppress("DEPRECATION")
                    val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                    } else {
                        WifiManager.WIFI_MODE_FULL_HIGH_PERF
                    }
                    wm.createWifiLock(mode, "GurruMusic:YoutubeTransitionWifi").also {
                        it.setReferenceCounted(false)
                        transitionWifiLock = it
                    }
                }
                if (!lock.isHeld) {
                    lock.acquire()
                }
            }
        }
    }

    private fun releaseTransitionLocks() {
        runCatching {
            transitionWakeLock?.let { if (it.isHeld) it.release() }
        }
        runCatching {
            transitionWifiLock?.let { if (it.isHeld) it.release() }
        }
    }

    internal fun isYoutubeStreamUrlExpired(url: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (url.isBlank()) return true
        val match = Regex("[?&]expire=(\\d+)").find(url) ?: return false
        val expireSec = match.groupValues.getOrNull(1)?.toLongOrNull() ?: return false
        // Renovar si faltan 2 minutos o menos para expirar
        return (expireSec * 1000L) - nowMs <= 120_000L
    }

    private fun startPolling() {
        pollingJob?.cancel()
        /* La posición no llega sola: se lee cada 250 ms mientras
           suena, para mover la barra de progreso y guardar el progreso periódicamente. */
        pollingJob = scope.launch {
            while (isActive) {
                try {
                    if (::player.isInitialized && player.isPlaying) {
                        val currentId = _currentTrack.value?.id
                        if (currentId != null && player.currentMediaItem?.mediaId == currentId) {
                            _positionMs.value = player.currentPosition.coerceAtLeast(0L)
                            val d = player.duration
                            if (d != C.TIME_UNSET && d > 0L) {
                                _durationMs.value = d
                            }
                            val now = System.currentTimeMillis()
                            if (ownsPlayer && now - lastPersistMs >= 5_000L) {
                                lastPersistMs = now
                                persistPlaybackState()
                            }
                            val curTrack = _currentTrack.value
                            val pos = _positionMs.value
                            if (curTrack != null && curTrack.origin == TrackOrigin.YOUTUBE &&
                                d > 30_000L && (d - pos) <= 25_000L &&
                                nearEndPrefetchedTrackId != currentId
                            ) {
                                nearEndPrefetchedTrackId = currentId
                                prefetchNextYoutubeTracks(_currentIndex.value, refreshIfExpired = true)
                                ensureYoutubeRadioIfNeeded(curTrack, autoAdvanceWhenReady = false)
                            }
                        }
                    }
                } catch (_: Exception) {
                }
                delay(250)
            }
        }
    }

    private inline fun runOnMain(crossinline block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            scope.launch(Dispatchers.Main.immediate) {
                block()
            }
        }
    }

    private fun syncQueueStateLocked() {
        _queue.value = queueManager.activeQueue
        _currentIndex.value = queueManager.currentIndex
        _shuffle.value = queueManager.shuffle
        _repeatMode.value = queueManager.repeatMode
    }

    /* Reproduce la lista desde la posición indicada. */
    fun playQueue(tracks: List<Track>, index: Int) {
        if (tracks.isEmpty() || index !in tracks.indices) return
        ++queueEpoch
        radioJob?.cancel()
        radioJob = null
        radioSeedTrackId = null
        awaitingRadioAutoAdvance = false
        lastRecordedYoutubeId = null
        nearEndPrefetchedTrackId = null
        pendingRestorePositionMs = 0L
        consecutiveSkipCount = 0
        _isResolvingTrack.value = false
        updateTransitionState()
        val startIdx = synchronized(queueLock) {
            queueManager.setQueue(tracks, index)
            syncQueueStateLocked()
            queueManager.currentIndex
        }
        persistPlaybackState()
        runOnMain { loadAt(startIdx) }
    }

    /* Salta a una canción de la cola actual (desde la cola "A
       continuación" o desde los botones anterior/siguiente). */
    fun playAt(index: Int) {
        awaitingRadioAutoAdvance = false
        nearEndPrefetchedTrackId = null
        pendingRestorePositionMs = 0L
        val target = synchronized(queueLock) {
            val played = queueManager.playAt(index)
            if (played != null) {
                syncQueueStateLocked()
                queueManager.currentIndex
            } else {
                -1
            }
        }
        if (target >= 0) {
            persistPlaybackState()
            runOnMain { loadAt(target) }
        } else {
            updateTransitionState()
        }
    }

    /* Agrega canciones al final de la cola actual sin interrumpir la
       reproducción y evitando duplicados por ID, youtubeId o título+artista. */
    fun appendToQueue(tracks: List<Track>) {
        appendToQueueInternal(tracks)
    }

    private fun appendToQueueInternal(tracks: List<Track>): Boolean {
        if (tracks.isEmpty()) return false
        val changed = synchronized(queueLock) {
            if (queueManager.appendUnique(tracks)) {
                syncQueueStateLocked()
                true
            } else false
        }
        if (changed) {
            persistPlaybackState()
            val curIdx = _currentIndex.value
            if (curIdx >= 0) {
                prefetchNextYoutubeTracks(curIdx)
            }
            if (awaitingRadioAutoAdvance) {
                awaitingRadioAutoAdvance = false
                val nextIdx = synchronized(queueLock) { queueManager.nextIndex(autoAdvance = false) }
                if (nextIdx != null) {
                    runOnMain { playAt(nextIdx) }
                } else {
                    updateTransitionState()
                }
            }
        }
        return changed
    }

    private suspend fun resolveYoutubeStreamUrl(videoId: String, forceRefresh: Boolean): String {
        streamUrlResolver?.let { resolver ->
            return resolver.invoke(videoId, forceRefresh)
        }
        return try {
            if (forceRefresh) {
                YoutubeRepository.getFreshStreamUrl(videoId)
            } else {
                val url = YoutubeRepository.getStreamUrl(videoId)
                if (isYoutubeStreamUrlExpired(url)) {
                    YoutubeRepository.getFreshStreamUrl(videoId)
                } else {
                    url
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (forceRefresh) {
                YoutubeRepository.getFreshStreamUrl(videoId)
            } else {
                delay(700L)
                YoutubeRepository.getFreshStreamUrl(videoId)
            }
        }
    }

    /* Carga UNA sola canción en el reproductor y la pone a sonar.
       Si es una canción de YouTube que todavía no tiene resuelta su URL de audio (o expiró),
       obtiene la URL de stream de forma asíncrona sin pausar en STATE_ENDED ni tumbar el servicio. */
    private fun loadAt(index: Int, forceRefreshUrl: Boolean = false) {
        val track = synchronized(queueLock) {
            queueManager.activeQueue.getOrNull(index)
        } ?: return

        val gen = ++loadGeneration
        if (!forceRefreshUrl) {
            retryCountForCurrentTrack = 0
        }
        val initialDurationMs = (track.durationSec * 1000.0).toLong().coerceAtLeast(0L)
        _currentIndex.value = index
        _currentTrack.value = track
        _currentAudioInfo.value = AudioQualityDetector.fromTrack(track)
        _durationMs.value = initialDurationMs
        _positionMs.value = if (pendingRestorePositionMs > 0L) pendingRestorePositionMs else 0L

        val needsStreamResolve = track.origin == TrackOrigin.YOUTUBE &&
            track.youtubeId != null &&
            (forceRefreshUrl || track.audioUri.isBlank() || isYoutubeStreamUrlExpired(track.audioUri))

        if (needsStreamResolve) {
            _isResolvingTrack.value = true
            updateTransitionState()
            // Si estábamos reproduciendo OTRA canción (salto manual), pausarla;
            // si la anterior acaba de terminar (STATE_ENDED), NO pausar para no soltar el servicio foreground.
            if (::player.isInitialized &&
                player.playbackState == Player.STATE_READY &&
                player.currentMediaItem?.mediaId != track.id
            ) {
                player.pause()
            }
            if (ownsPlayer) startServiceIfNeeded()
            metadataHintListener?.invoke(track.toMediaMetadata(initialDurationMs))
            val ytId = track.youtubeId!!
            scope.launch {
                try {
                    val streamUrl = withContext(Dispatchers.IO) {
                        resolveYoutubeStreamUrl(ytId, forceRefreshUrl)
                    }
                    if (loadGeneration != gen) return@launch
                    val updated = synchronized(queueLock) {
                        queueManager.updateTrackAudioUri(track.id, streamUrl)
                        syncQueueStateLocked()
                        queueManager.activeQueue.getOrNull(index)
                            ?.takeIf { it.id == track.id }
                            ?: track.copy(audioUri = streamUrl)
                    }
                    if (_currentIndex.value == index && _currentTrack.value?.id == track.id) {
                        _currentTrack.value = updated
                        recordYoutubePlayIfNeeded(updated)
                        if (::player.isInitialized) {
                            player.setMediaItem(updated.toMediaItem())
                            player.prepare()
                            startServiceIfNeeded()
                            player.play()
                        }
                        _isResolvingTrack.value = false
                        updateTransitionState()
                        prefetchNextYoutubeTracks(index)
                        ensureYoutubeRadioIfNeeded(updated, autoAdvanceWhenReady = false)
                    } else {
                        _isResolvingTrack.value = false
                        updateTransitionState()
                        prefetchNextYoutubeTracks(index)
                    }
                } catch (_: Exception) {
                    if (loadGeneration != gen) return@launch
                    _isResolvingTrack.value = false
                    updateTransitionState()
                    val queueSize = _queue.value.size
                    val nextIdx = synchronized(queueLock) {
                        queueManager.nextIndex(autoAdvance = false)
                    }
                    if (nextIdx != null && nextIdx != index && consecutiveSkipCount < minOf(queueSize - 1, 5)) {
                        consecutiveSkipCount++
                        playAt(nextIdx)
                    } else if (::player.isInitialized) {
                        player.pause()
                    }
                }
            }
            return
        }

        _isResolvingTrack.value = false
        recordYoutubePlayIfNeeded(track)
        if (::player.isInitialized) {
            player.setMediaItem(track.toMediaItem())
            player.prepare()
            startServiceIfNeeded()
            player.play()
        }
        updateTransitionState()

        prefetchNextYoutubeTracks(index)
        ensureYoutubeRadioIfNeeded(track, autoAdvanceWhenReady = false)
    }

    private fun recordYoutubePlayIfNeeded(track: Track) {
        if (!ownsPlayer || track.origin != TrackOrigin.YOUTUBE) return
        val vid = track.youtubeId?.takeIf { it.isNotBlank() } ?: return
        if (lastRecordedYoutubeId == vid) return
        lastRecordedYoutubeId = vid
        YoutubePlayHistoryRepository.recordTrack(track)
    }

    private fun ensureYoutubeRadioIfNeeded(track: Track, autoAdvanceWhenReady: Boolean) {
        if (roomModeActive) return
        val videoId = track.youtubeId?.takeIf { it.isNotBlank() } ?: return
        if (track.origin != TrackOrigin.YOUTUBE) return
        if (!ownsPlayer && relatedTracksFetcher == null) return

        val remaining = synchronized(queueLock) {
            val q = queueManager.activeQueue
            val idx = queueManager.currentIndex
            if (q.isEmpty() || idx !in q.indices) 0 else (q.size - 1 - idx).coerceAtLeast(0)
        }
        if (!autoAdvanceWhenReady && remaining >= 2) return

        if (autoAdvanceWhenReady) {
            awaitingRadioAutoAdvance = true
            updateTransitionState()
        }
        if (radioJob?.isActive == true && radioSeedTrackId == track.id) {
            return
        }

        radioJob?.cancel()
        radioSeedTrackId = track.id
        val epoch = queueEpoch
        radioJob = scope.launch {
            try {
                val fetcher = relatedTracksFetcher
                val suggestedTracks = withContext(Dispatchers.IO) {
                    if (fetcher != null) {
                        fetcher.invoke(track)
                    } else {
                        YoutubeRepository.getRelated(videoId, track.artist, track.title).map { r ->
                            Track(
                                id = "youtube-${r.videoId}",
                                title = r.title,
                                artist = r.artist,
                                album = r.album,
                                durationSec = r.durationSec,
                                artUri = r.thumbnailUrl,
                                audioUri = "",
                                folder = "",
                                origin = TrackOrigin.YOUTUBE,
                                youtubeId = r.videoId
                            )
                        }
                    }
                }.take(8)

                if (queueEpoch != epoch) return@launch
                val added = appendToQueueInternal(suggestedTracks)
                if (!added) {
                    radioSeedTrackId = null
                    if (awaitingRadioAutoAdvance) {
                        awaitingRadioAutoAdvance = false
                        updateTransitionState()
                        if (::player.isInitialized && _currentTrack.value?.id == track.id) {
                            player.pause()
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (queueEpoch == epoch) {
                    radioSeedTrackId = null
                    if (awaitingRadioAutoAdvance) {
                        awaitingRadioAutoAdvance = false
                        updateTransitionState()
                        if (::player.isInitialized && _currentTrack.value?.id == track.id) {
                            player.pause()
                        }
                    }
                }
            }
        }
    }

    private fun prefetchNextYoutubeTracks(currentIdx: Int, refreshIfExpired: Boolean = false) {
        if (!ownsPlayer) return
        val candidates = synchronized(queueLock) {
            val active = queueManager.activeQueue
            val list = mutableListOf<Track>()
            for (step in 1..2) {
                val next = currentIdx + step
                if (next in active.indices) {
                    list.add(active[next])
                } else if (queueManager.repeatMode == RepeatMode.ALL && active.isNotEmpty()) {
                    list.add(active[next % active.size])
                }
            }
            list
        }
        if (candidates.isEmpty()) return
        scope.launch(Dispatchers.IO) {
            for (nextTrack in candidates) {
                val vid = nextTrack.youtubeId
                if (nextTrack.origin == TrackOrigin.YOUTUBE && vid != null &&
                    (nextTrack.audioUri.isBlank() || (refreshIfExpired && isYoutubeStreamUrlExpired(nextTrack.audioUri)))
                ) {
                    try {
                        val url = if (nextTrack.audioUri.isNotBlank() && isYoutubeStreamUrlExpired(nextTrack.audioUri)) {
                            YoutubeRepository.getFreshStreamUrl(vid)
                        } else {
                            YoutubeRepository.getStreamUrl(vid)
                        }
                        synchronized(queueLock) {
                            queueManager.updateTrackAudioUri(nextTrack.id, url)
                            syncQueueStateLocked()
                        }
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    private fun syncCurrentMediaItemDuration(durationMs: Long) {
        if (!::player.isInitialized || durationMs <= 0L) return
        val currentItem = player.currentMediaItem ?: return
        val idx = player.currentMediaItemIndex
        if (idx == C.INDEX_UNSET) return
        val existingDuration = currentItem.mediaMetadata.durationMs
        if (existingDuration == null || abs(existingDuration - durationMs) > 500L) {
            val updatedMeta = currentItem.mediaMetadata.buildUpon()
                .setDurationMs(durationMs)
                .build()
            val updatedItem = currentItem.buildUpon()
                .setMediaMetadata(updatedMeta)
                .build()
            player.replaceMediaItem(idx, updatedItem)
        }
    }

    fun play() {
        runOnMain {
            if (!::player.isInitialized || _queue.value.isEmpty()) return@runOnMain
            val curIdx = _currentIndex.value
            val curTrack = _currentTrack.value
            val needsReload = player.playbackState == Player.STATE_IDLE ||
                player.playerError != null ||
                player.currentMediaItem == null ||
                curTrack?.audioUri.isNullOrBlank()
            if (needsReload && curIdx in _queue.value.indices) {
                val forceRefresh = curTrack?.origin == TrackOrigin.YOUTUBE && player.playerError != null
                loadAt(curIdx, forceRefreshUrl = forceRefresh)
                return@runOnMain
            }
            if (player.playbackState == Player.STATE_ENDED) {
                player.seekTo(0)
                _positionMs.value = 0L
            }
            startServiceIfNeeded()
            player.play()
        }
    }

    fun pause() {
        runOnMain {
            if (::player.isInitialized) {
                player.pause()
            }
        }
    }

    fun togglePlay() {
        runOnMain {
            if (!::player.isInitialized || _queue.value.isEmpty()) return@runOnMain
            if (player.isPlaying) {
                pause()
            } else {
                play()
            }
        }
    }

    fun next() {
        runOnMain {
            val nextIdx = synchronized(queueLock) {
                if (queueManager.activeQueue.isEmpty()) return@runOnMain
                queueManager.nextIndex(autoAdvance = false)
            }
            if (nextIdx != null) {
                playAt(nextIdx)
            } else {
                val cur = _currentTrack.value
                if (cur != null && cur.origin == TrackOrigin.YOUTUBE && !cur.youtubeId.isNullOrBlank() &&
                    _repeatMode.value == RepeatMode.OFF && (ownsPlayer || relatedTracksFetcher != null)
                ) {
                    ensureYoutubeRadioIfNeeded(cur, autoAdvanceWhenReady = true)
                } else if (::player.isInitialized) {
                    /* Fin de la cola: se queda en la última, en pausa. */
                    player.pause()
                }
            }
        }
    }

    fun prev() {
        runOnMain {
            val isEmpty = synchronized(queueLock) { queueManager.activeQueue.isEmpty() }
            if (isEmpty || !::player.isInitialized) return@runOnMain
            /* Si lleva más de 3 s, anterior reinicia la canción en vez de
               ir a la anterior. */
            if (player.currentPosition > 3000) {
                player.seekTo(0)
                _positionMs.value = 0L
                return@runOnMain
            }
            val prevIdx = synchronized(queueLock) { queueManager.prevIndex() }
            if (prevIdx != null) {
                playAt(prevIdx)
            } else {
                player.seekTo(0)
                _positionMs.value = 0L
            }
        }
    }

    fun seekTo(positionMs: Long) {
        runOnMain {
            if (!::player.isInitialized) return@runOnMain
            val playerDur = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
            val maxDur = maxOf(_durationMs.value, playerDur)
            val pos = if (maxDur > 0L) {
                positionMs.coerceIn(0L, maxDur)
            } else {
                positionMs.coerceAtLeast(0L)
            }
            player.seekTo(pos)
            _positionMs.value = pos
        }
    }

    fun toggleShuffle() {
        synchronized(queueLock) {
            queueManager.toggleShuffle()
            syncQueueStateLocked()
        }
        persistPlaybackState()
    }

    fun cycleRepeat() {
        synchronized(queueLock) {
            queueManager.cycleRepeat()
            syncQueueStateLocked()
        }
        persistPlaybackState()
    }

    /* Detiene todo y apaga el servicio (botón "Detener" de la
       notificación). */
    fun stop() {
        runOnMain {
            ++loadGeneration
            ++queueEpoch
            radioJob?.cancel()
            radioJob = null
            radioSeedTrackId = null
            awaitingRadioAutoAdvance = false
            lastRecordedYoutubeId = null
            nearEndPrefetchedTrackId = null
            _isResolvingTrack.value = false
            updateTransitionState()
            pendingRestorePositionMs = 0L
            if (::player.isInitialized) {
                player.stop()
                player.clearMediaItems()
            }
            synchronized(queueLock) {
                queueManager.clear()
                syncQueueStateLocked()
            }
            if (ownsPlayer) PlaybackStateStore.clear()
            _currentTrack.value = null
            _currentAudioInfo.value = null
            _isPlaying.value = false
            _positionMs.value = 0L
            _durationMs.value = 0L
            if (::appContext.isInitialized) {
                try {
                    appContext.stopService(Intent(appContext, MusicService::class.java))
                } catch (_: Exception) {
                }
            }
            serviceStarted = false
        }
    }

    private fun persistPlaybackState() {
        if (!ownsPlayer) return
        val snapshot = synchronized(queueLock) {
            val q = queueManager.activeQueue
            val idx = queueManager.currentIndex
            if (q.isEmpty() || idx !in q.indices) null
            else SavedPlaybackState(
                queue = q,
                currentIndex = idx,
                positionMs = _positionMs.value,
                shuffle = queueManager.shuffle,
                repeatMode = queueManager.repeatMode
            )
        }
        if (snapshot != null) {
            PlaybackStateStore.save(snapshot)
        }
    }

    fun reloadSavedStateIfIdle() {
        if (!ownsPlayer) return
        runOnMain {
            if (!_isPlaying.value && _currentTrack.value == null) {
                restoreSavedPlaybackState()
            }
        }
    }

    private fun restoreSavedPlaybackState() {
        if (!ownsPlayer) return
        val saved = PlaybackStateStore.load() ?: return
        val track = synchronized(queueLock) {
            queueManager.restoreState(saved.queue, saved.currentIndex, saved.shuffle, saved.repeatMode)
            syncQueueStateLocked()
            queueManager.currentTrack()
        } ?: return
        _currentTrack.value = track
        _currentAudioInfo.value = AudioQualityDetector.fromTrack(track)
        val dur = (track.durationSec * 1000.0).toLong().coerceAtLeast(0L)
        _durationMs.value = dur
        val safePos = if (dur > 0L) saved.positionMs.coerceIn(0L, dur) else saved.positionMs
        _positionMs.value = safePos
        pendingRestorePositionMs = safePos
    }

    private fun onTrackEnded() {
        if (roomModeActive) {
            val vid = _currentTrack.value?.youtubeId
            if (::player.isInitialized) {
                player.pause()
            }
            if (!vid.isNullOrBlank()) {
                roomTrackEndedListener?.invoke(vid)
            }
            return
        }
        val (nextIdx, isRepeatOne, curIdx) = synchronized(queueLock) {
            Triple(
                queueManager.nextIndex(autoAdvance = true),
                queueManager.repeatMode == RepeatMode.ONE,
                queueManager.currentIndex
            )
        }
        when {
            nextIdx == null -> {
                val cur = _currentTrack.value
                if (cur != null && cur.origin == TrackOrigin.YOUTUBE && !cur.youtubeId.isNullOrBlank() &&
                    _repeatMode.value == RepeatMode.OFF && (ownsPlayer || relatedTracksFetcher != null)
                ) {
                    ensureYoutubeRadioIfNeeded(cur, autoAdvanceWhenReady = true)
                } else if (::player.isInitialized) {
                    player.pause()
                }
            }
            isRepeatOne && nextIdx == curIdx -> {
                if (::player.isInitialized) {
                    player.seekTo(0)
                    _positionMs.value = 0L
                    player.play()
                }
            }
            else -> playAt(nextIdx)
        }
    }

    /* El servicio en primer plano es lo que mantiene la música sonando
       fuera de la app; se arranca una sola vez al empezar a sonar, no
       en cada cambio de canción. */
    private var serviceStarted = false

    internal fun onServiceDestroyed() {
        serviceStarted = false
    }

    private fun startServiceIfNeeded() {
        if (serviceStarted || !::appContext.isInitialized) return
        try {
            ContextCompat.startForegroundService(
                appContext,
                Intent(appContext, MusicService::class.java)
            )
            serviceStarted = true
        } catch (_: Exception) {
        }
    }

    fun playSyncedYoutubeTrack(
        track: Track,
        shouldPlay: Boolean,
        positionProvider: () -> Long
    ) {
        runOnMain {
            pendingStartPaused = !shouldPlay
            pendingStartPositionProvider = positionProvider
            pendingRestorePositionMs = 0L
            if (::player.isInitialized) {
                runCatching { player.setPlaybackSpeed(1.0f) }
            }
            synchronized(queueLock) {
                queueManager.setQueue(listOf(track), 0)
                syncQueueStateLocked()
            }
            loadAt(0)
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        runOnMain {
            if (::player.isInitialized) {
                runCatching { player.setPlaybackSpeed(speed.coerceIn(0.95f, 1.05f)) }
            }
        }
    }

    fun getLivePositionMs(): Long {
        return if (::player.isInitialized && Looper.myLooper() == Looper.getMainLooper()) {
            runCatching { player.currentPosition.coerceAtLeast(0L) }.getOrDefault(_positionMs.value)
        } else {
            _positionMs.value
        }
    }

    fun clearRoomPlaybackHooks() {
        roomModeActive = false
        roomTrackEndedListener = null
        pendingStartPaused = false
        pendingStartPositionProvider = null
        setPlaybackSpeed(1.0f)
    }

    private fun Track.toMediaItem(): MediaItem {
        return MediaItem.Builder()
            .setUri(audioUri)
            .setMediaId(id)
            .setMediaMetadata(toMediaMetadata())
            .build()
    }
}

@OptIn(UnstableApi::class)
internal fun Track.toMediaMetadata(overrideDurationMs: Long = 0L): MediaMetadata {
    val builder = MediaMetadata.Builder()
        .setTitle(title)
        .setArtist(artist)
        .setAlbumTitle(album)
        .setArtworkUri(artUri?.takeIf { it.isNotBlank() }?.let { Uri.parse(it) })

    val resolvedDurationMs = if (overrideDurationMs > 0L) {
        overrideDurationMs
    } else {
        (durationSec * 1000.0).toLong()
    }
    if (resolvedDurationMs > 0L) {
        builder.setDurationMs(resolvedDurationMs)
    }
    return builder.build()
}
