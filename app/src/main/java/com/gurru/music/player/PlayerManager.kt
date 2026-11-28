package com.gurru.music.player

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.annotation.OptIn
import androidx.annotation.VisibleForTesting
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.gurru.music.data.Track
import com.gurru.music.data.TrackOrigin
import com.gurru.music.data.YoutubeRepository
import com.gurru.music.dj.AnalizadorDj
import com.gurru.music.dj.PlanMezcla
import com.gurru.music.dj.PlanificadorMezcla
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
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/* Modo de repetición (ciclo: apagado -> todo -> una -> apagado). */
enum class RepeatMode { OFF, ALL, ONE }

/* Dueño único de los ExoPlayer. Lo comparten la interfaz (PlayerViewModel)
   y el servicio en segundo plano (MusicService), así la música sigue
   sonando al salir de la app o apagar la pantalla. La cola de
   reproducción se gestiona en ShuffleQueueManager y ExoPlayer carga
   UNA sola canción a la vez para respetar el orden activo (incluyendo
   lista aleatoria consistente) y los modos de repetición.
   Auto-DJ Fase 1 (mezclas de usuario, solo locales): hay DOS
   reproductores. En una mezcla, cuando falta el crossfade para que
   termine la canción, el segundo reproductor ya arranca la siguiente
   en silencio y los volúmenes se cruzan (el que sale baja con coseno
   y el que entra sube con seno), así no hay silencio entre canciones.
   Los dos se turnan (ping-pong) y `activePlayer` apunta siempre al
   que lleva la canción actual; la sesión (notificación) lo sigue con
   onActivePlayerChanged. El tempo se ajusta con PlaybackParameters
   (velocidad con pitch en 1.0: Sonic estira el tiempo sin cambiar
   el tono) y se aplica a los dos para que el que entra ya venga al
   tempo.
   Auto-DJ Fase 2 (beatmatch, solo mezclas con la opción prendida):
   mientras suena la mezcla, AnalizadorDj analiza en segundo plano el
   ritmo de las canciones (BPM + primer golpe, guardado en disco).
   Al llegar el cambio, PlanMezcla decide el nivel: si el ritmo es
   claro y el tempo se iguala estirando 6 % o menos, la entrante
   arranca en su primer golpe, al tempo igualado, y el cruce cae en
   un límite de frase de la saliente; si no, crossfade normal. Cuando
   la entrante venía acelerada, su velocidad vuelve poco a poco al
   tempo del usuario después del cruce. */
@OptIn(UnstableApi::class)
object PlayerManager {

    private lateinit var appContext: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var pollingJob: Job? = null
    private var ownsPlayer = false

    private val queueLock = Any()
    private val queueManager = ShuffleQueueManager()
    private var loadGeneration = 0L

    internal var metadataHintListener: ((MediaMetadata) -> Unit)? = null

    lateinit var player: ExoPlayer
        private set

    /* Segundo reproductor, solo para el crossfade de las mezclas. */
    private lateinit var crossfadePlayer: ExoPlayer

    /* El reproductor que lleva la canción actual. En modo normal es
       `player`; en una mezcla se turna con `crossfadePlayer`. */
    private lateinit var activePlayer: ExoPlayer

    private val standbyPlayer: ExoPlayer
        get() = if (activePlayer === player) crossfadePlayer else player

    /* Escuchas por reproductor (se quitan en tearDownInternal). */
    private var playerListener: Player.Listener? = null
    private var crossfadeListener: Player.Listener? = null

    private val _queue = MutableStateFlow<List<Track>>(emptyList())
    val queue: StateFlow<List<Track>> = _queue.asStateFlow()

    private val _currentIndex = MutableStateFlow(-1)
    val currentIndex: StateFlow<Int> = _currentIndex.asStateFlow()

    private val _currentTrack = MutableStateFlow<Track?>(null)
    val currentTrack: StateFlow<Track?> = _currentTrack.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    private val _shuffle = MutableStateFlow(false)
    val shuffle: StateFlow<Boolean> = _shuffle.asStateFlow()

    private val _repeatMode = MutableStateFlow(RepeatMode.OFF)
    val repeatMode: StateFlow<RepeatMode> = _repeatMode.asStateFlow()

    /* ── Auto-DJ Fase 1 ───────────────────────────────────────────── */
    private val _mixMode = MutableStateFlow(false)
    val mixMode: StateFlow<Boolean> = _mixMode.asStateFlow()

    /* Tempo del DJ (0.80–1.20, 1.0 = normal). */
    private val _tempo = MutableStateFlow(1.0f)
    val tempo: StateFlow<Float> = _tempo.asStateFlow()

    private val _crossfadeSec = MutableStateFlow(8)
    val crossfadeSec: StateFlow<Int> = _crossfadeSec.asStateFlow()

    private var crossfadeJob: Job? = null
    private var crossfadeInProgress = false
    private var fadingOutPlayer: ExoPlayer? = null

    /* ── Auto-DJ Fase 2 (beatmatch) ─────────────────────────────────── */
    private val _beatmatch = MutableStateFlow(true)
    val beatmatch: StateFlow<Boolean> = _beatmatch.asStateFlow()

    /* Analiza el ritmo de las canciones de la mezcla en segundo plano
       (BPM + primer golpe, con caché en disco). Se crea perezoso para
       no tocar nada fuera de las mezclas. */
    private val djAnalyzer: AnalizadorDj by lazy { AnalizadorDj(appContext) }
    private var djJob: Job? = null

    /* Rampa que devuelve la velocidad al tempo del usuario después de
       un cruce con beatmatch. El usuario la cancela al mover el tempo. */
    private var rampJob: Job? = null

    /* MusicService lo pone para que la sesión (notificación) siga al
       reproductor que suena cuando el crossfade cambia el principal. */
    var onActivePlayerChanged: ((ExoPlayer) -> Unit)? = null

    /* Cada reproductor tiene su propio escucha, pero solo valen los
       eventos del que suena como principal: el que está saliendo en
       el crossfade también llega a ENDED y no debe avanzar la cola. */
    private fun makeListener(forPlayer: ExoPlayer) = object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            when (state) {
                Player.STATE_READY -> {
                    if (forPlayer !== activePlayer) return
                    val currentId = _currentTrack.value?.id
                    if (currentId != null && forPlayer.currentMediaItem?.mediaId == currentId) {
                        val d = forPlayer.duration
                        if (d != C.TIME_UNSET && d > 0L) {
                            _durationMs.value = d
                            syncCurrentMediaItemDuration(forPlayer, d)
                        }
                    }
                }
                Player.STATE_ENDED -> {
                    if (forPlayer === activePlayer) onTrackEnded()
                }
            }
        }

        override fun onIsPlayingChanged(playing: Boolean) {
            if (forPlayer !== activePlayer) return
            _isPlaying.value = playing
            val currentId = _currentTrack.value?.id
            if (currentId != null && forPlayer.currentMediaItem?.mediaId == currentId) {
                _positionMs.value = forPlayer.currentPosition.coerceAtLeast(0L)
                val d = forPlayer.duration
                if (d != C.TIME_UNSET && d > 0L) {
                    _durationMs.value = d
                }
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            if (forPlayer !== activePlayer) return
            _positionMs.value = forPlayer.currentPosition.coerceAtLeast(0L)
        }
    }

    fun init(context: Context) {
        if (::appContext.isInitialized && ::player.isInitialized) return
        appContext = context.applicationContext
        val attrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.CONTENT_TYPE_MUSIC)
            .build()
        player = ExoPlayer.Builder(appContext)
            .setAudioAttributes(attrs, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        crossfadePlayer = ExoPlayer.Builder(appContext)
            .setAudioAttributes(attrs, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        activePlayer = player
        ownsPlayer = true
        playerListener = makeListener(player)
        crossfadeListener = makeListener(crossfadePlayer)
        player.addListener(playerListener!!)
        crossfadePlayer.addListener(crossfadeListener!!)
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
        activePlayer = testPlayer
        ownsPlayer = false
        playerListener = makeListener(player)
        player.addListener(playerListener!!)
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
        ++loadGeneration
        crossfadeJob?.cancel()
        crossfadeJob = null
        crossfadeInProgress = false
        fadingOutPlayer = null
        djJob?.cancel()
        djJob = null
        rampJob?.cancel()
        rampJob = null
        _mixMode.value = false
        _beatmatch.value = false
        _tempo.value = 1.0f
        if (::player.isInitialized) {
            try {
                playerListener?.let { player.removeListener(it) }
                if (ownsPlayer) {
                    player.release()
                }
            } catch (_: Exception) {
            }
        }
        if (::crossfadePlayer.isInitialized) {
            try {
                crossfadeListener?.let { crossfadePlayer.removeListener(it) }
                if (ownsPlayer) {
                    crossfadePlayer.release()
                }
            } catch (_: Exception) {
            }
        }
        playerListener = null
        crossfadeListener = null
        ownsPlayer = false
        synchronized(queueLock) {
            queueManager.clear()
            syncQueueStateLocked()
        }
        _currentTrack.value = null
        _isPlaying.value = false
        _positionMs.value = 0L
        _durationMs.value = 0L
        serviceStarted = false
        metadataHintListener = null
    }

    private fun startPolling() {
        pollingJob?.cancel()
        /* La posición no llega sola: se lee cada medio segundo mientras
           suena, para mover la barra de progreso. En una mezcla, aquí
           también se revisa si ya toca el crossfade. */
        pollingJob = scope.launch {
            while (isActive) {
                try {
                    if (::activePlayer.isInitialized && activePlayer.isPlaying) {
                        val currentId = _currentTrack.value?.id
                        if (currentId != null && activePlayer.currentMediaItem?.mediaId == currentId) {
                            _positionMs.value = activePlayer.currentPosition.coerceAtLeast(0L)
                            val d = activePlayer.duration
                            if (d != C.TIME_UNSET && d > 0L) {
                                _durationMs.value = d
                            }
                        }
                        maybeStartCrossfade()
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
        exitMixMode()
        val startIdx = synchronized(queueLock) {
            queueManager.setQueue(tracks, index)
            syncQueueStateLocked()
            queueManager.currentIndex
        }
        runOnMain { loadAt(startIdx) }
    }

    /* Reproduce una mezcla creada por el usuario con crossfade y tempo
       (auto-DJ Fase 1, solo canciones locales). Con beatmatch prendido
       (Fase 2), además se empieza a analizar en segundo plano el ritmo
       de las canciones de la mezcla para alinear los golpes al cambiar. */
    fun playUserMix(tracks: List<Track>, crossfadeSec: Int, beatmatch: Boolean = true) {
        if (tracks.isEmpty()) return
        exitMixMode()
        synchronized(queueLock) {
            if (queueManager.shuffle) queueManager.toggleShuffle()
        }
        _mixMode.value = true
        _beatmatch.value = beatmatch
        _crossfadeSec.value = crossfadeSec.coerceIn(3, 15)
        val startIdx = synchronized(queueLock) {
            queueManager.setQueue(tracks, 0)
            syncQueueStateLocked()
            queueManager.currentIndex
        }
        runOnMain { loadAt(startIdx) }
        djJob?.cancel()
        djJob = if (beatmatch) {
            try {
                djAnalyzer.analizarMezcla(tracks)
            } catch (_: Exception) {
                null
            }
        } else {
            null
        }
    }

    /* Tempo del DJ (0.80–1.20): acelera o frena sin cambiar el tono
       (ExoPlayer/Sonic estira el tiempo con el pitch en 1.0). Se aplica
       a los dos reproductores para que el que entra ya venga al tempo. */
    fun setTempo(speed: Float) {
        /* El usuario toma el tempo: se cancela la rampa que volvía a
           la velocidad anterior después de un cruce con beatmatch. */
        rampJob?.cancel()
        rampJob = null
        val s = speed.coerceIn(0.8f, 1.2f)
        _tempo.value = s
        val params = PlaybackParameters(s, 1.0f)
        try {
            if (::player.isInitialized) player.setPlaybackParameters(params)
        } catch (_: Exception) {
        }
        try {
            if (::crossfadePlayer.isInitialized) crossfadePlayer.setPlaybackParameters(params)
        } catch (_: Exception) {
        }
    }

    /* El índice que sigue en la cola, respetando repetir todo.
       null = no hay siguiente (fin de la cola sin repetir todo). En una
       mezcla el orden es el de la mezcla (el aleatorio se apaga al entrar). */
    private fun computeNextIndex(): Int? {
        return synchronized(queueLock) {
            queueManager.nextIndex(autoAdvance = false)
        }
    }

    /* Si en una mezcla ya falta el crossfade para que termine la
       canción y hay una siguiente, se arranca el crossfade. No aplica
       con repetir una (la canción se repite sola) ni si la canción es
       más corta que el crossfade. Con beatmatch, el momento del cruce
       lo marca el plan (límite de frase) en vez del final menos el
       crossfade. */
    private fun maybeStartCrossfade() {
        if (!_mixMode.value || crossfadeInProgress) return
        if (!::crossfadePlayer.isInitialized || !::activePlayer.isInitialized) return
        if (_repeatMode.value == RepeatMode.ONE) return
        val dur = _durationMs.value
        val crossMs = _crossfadeSec.value * 1000L
        if (dur <= crossMs + 2000L) return
        if (computeNextIndex() == null) return
        val plan = planParaCruce(dur, crossMs)
        val inicioMs = plan?.inicioFadeMs ?: (dur - crossMs)
        if (_positionMs.value < inicioMs) return
        startCrossfade(plan)
    }

    /* El plan del cruce con la siguiente canción: si el beatmatch está
       prendido y ya se analizaron las dos canciones, se alinean los
       golpes; si no, el plan es el crossfade normal (el planificador
       mismo cae a SIMPLE cuando falta el análisis). */
    private fun planParaCruce(duracionSalienteMs: Long, crossfadeMs: Long): PlanMezcla? {
        if (!_beatmatch.value) return null
        val saliente = _currentTrack.value ?: return null
        val entrante = computeNextIndex()?.let { _queue.value.getOrNull(it) }
            ?: return null
        return try {
            PlanificadorMezcla.planear(
                saliente = djAnalyzer.gridEnCache(saliente),
                entrante = djAnalyzer.gridEnCache(entrante),
                duracionSalienteMs = duracionSalienteMs,
                crossfadeMs = crossfadeMs,
                tempoUsuario = _tempo.value
            )
        } catch (_: Exception) {
            null
        }
    }

    /* Arranca la siguiente canción en el reproductor que está libre,
       en silencio, y cruza los volúmenes. Desde aquí la canción nueva
       es la actual: la interfaz, la barra y la sesión la siguen a ella.
       Con plan de beatmatch, la entrante arranca en su primer golpe y
       al tempo igualado. */
    private fun startCrossfade(plan: PlanMezcla? = null) {
        val nextIndex = computeNextIndex() ?: return
        val nextTrack = _queue.value.getOrNull(nextIndex) ?: return
        if (nextTrack.audioUri.isBlank()) return
        val incoming = standbyPlayer
        val outgoing = activePlayer
        crossfadeInProgress = true
        fadingOutPlayer = outgoing
        val velocidadEntrante = plan?.velocidadEntrante ?: _tempo.value
        try {
            incoming.volume = 0f
            incoming.setPlaybackParameters(PlaybackParameters(velocidadEntrante, 1.0f))
            incoming.setMediaItem(nextTrack.toMediaItem())
            incoming.prepare()
            val cue = plan?.cueEntranteMs ?: 0L
            if (cue > 0L) {
                try {
                    incoming.seekTo(cue)
                } catch (_: Exception) {
                }
            }
            startServiceIfNeeded()
            incoming.play()
        } catch (_: Exception) {
            crossfadeInProgress = false
            fadingOutPlayer = null
            return
        }
        _currentIndex.value = nextIndex
        _currentTrack.value = nextTrack
        _durationMs.value = (nextTrack.durationSec * 1000).toLong()
        _positionMs.value = 0L
        activePlayer = incoming
        onActivePlayerChanged?.invoke(incoming)
        /* Fundido de potencia igual: el que sale baja con coseno y el
           que entra sube con seno, para que el volumen total no caiga
           a la mitad del cruce. */
        val crossMs = _crossfadeSec.value * 1000L
        crossfadeJob = scope.launch {
            val steps = 40
            val stepMs = (crossMs / steps).coerceAtLeast(10L)
            for (i in 0..steps) {
                val t = i.toFloat() / steps
                try {
                    outgoing.volume = cos(t * PI.toFloat() / 2f)
                    incoming.volume = sin(t * PI.toFloat() / 2f)
                } catch (_: Exception) {
                }
                if (i < steps) delay(stepMs)
            }
            try {
                outgoing.stop()
                outgoing.clearMediaItems()
                outgoing.volume = 1f
            } catch (_: Exception) {
            }
            crossfadeInProgress = false
            fadingOutPlayer = null
            /* Fase 2: si la entrante venía acelerada para igualar el
               tempo, su velocidad vuelve poco a poco al tempo del
               usuario (4 s en 8 pasos). */
            if (velocidadEntrante != _tempo.value) {
                rampJob?.cancel()
                rampJob = scope.launch {
                    val pasosRampa = 8
                    for (i in 1..pasosRampa) {
                        delay(500)
                        val t = i.toFloat() / pasosRampa
                        val v = velocidadEntrante + (_tempo.value - velocidadEntrante) * t
                        try {
                            if (::activePlayer.isInitialized) {
                                activePlayer.setPlaybackParameters(
                                    PlaybackParameters(v, 1.0f)
                                )
                            }
                        } catch (_: Exception) {
                        }
                    }
                }
            }
        }
    }

    /* Cancela un crossfade en curso (al saltar de canción a mano):
       se apaga el reproductor que estaba entrando/saliendo y el
       principal vuelve a volumen completo. */
    private fun cancelCrossfade() {
        crossfadeJob?.cancel()
        crossfadeJob = null
        rampJob?.cancel()
        rampJob = null
        if (crossfadeInProgress) {
            try {
                standbyPlayer.stop()
                standbyPlayer.clearMediaItems()
                standbyPlayer.volume = 1f
            } catch (_: Exception) {
            }
            try {
                activePlayer.volume = 1f
            } catch (_: Exception) {
            }
            crossfadeInProgress = false
            fadingOutPlayer = null
        }
    }

    /* Sale del modo mezcla y deja todo como en la reproducción normal:
       el principal vuelve a ser `player`, el tempo vuelve a 1.0 y la
       sesión vuelve a seguir a `player`. */
    private fun exitMixMode() {
        cancelCrossfade()
        djJob?.cancel()
        djJob = null
        val wasMix = _mixMode.value
        _mixMode.value = false
        _beatmatch.value = false
        try {
            if (::crossfadePlayer.isInitialized) {
                crossfadePlayer.stop()
                crossfadePlayer.clearMediaItems()
                crossfadePlayer.volume = 1f
            }
        } catch (_: Exception) {
        }
        try {
            if (::player.isInitialized) player.volume = 1f
        } catch (_: Exception) {
        }
        if (::player.isInitialized && ::activePlayer.isInitialized && activePlayer !== player) {
            activePlayer = player
            onActivePlayerChanged?.invoke(player)
        }
        if (wasMix) {
            _tempo.value = 1.0f
            val normal = PlaybackParameters(1.0f, 1.0f)
            try {
                if (::player.isInitialized) player.setPlaybackParameters(normal)
            } catch (_: Exception) {
            }
            try {
                if (::crossfadePlayer.isInitialized) crossfadePlayer.setPlaybackParameters(normal)
            } catch (_: Exception) {
            }
        }
    }

    /* Salta a una canción de la cola actual (desde la cola "A
       continuación" o desde los botones anterior/siguiente). */
    fun playAt(index: Int) {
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
            runOnMain { loadAt(target) }
        }
    }

    /* Agrega canciones al final de la cola actual sin interrumpir la
       reproducción y evitando duplicados por ID, youtubeId o título+artista. */
    fun appendToQueue(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        synchronized(queueLock) {
            if (queueManager.appendUnique(tracks)) {
                syncQueueStateLocked()
            }
        }
    }

    /* Carga UNA sola canción en el reproductor y la pone a sonar.
       Si es una canción de YouTube que todavía no tiene resuelta su URL de audio (proviene de un álbum o cola),
       obtiene la URL de stream de forma asíncrona antes de preparar ExoPlayer. */
    private fun loadAt(index: Int) {
        val track = synchronized(queueLock) {
            queueManager.activeQueue.getOrNull(index)
        } ?: return
        cancelCrossfade()

        val gen = ++loadGeneration
        val initialDurationMs = (track.durationSec * 1000.0).toLong().coerceAtLeast(0L)
        _currentIndex.value = index
        _currentTrack.value = track
        _durationMs.value = initialDurationMs
        _positionMs.value = 0L

        if (track.origin == TrackOrigin.YOUTUBE && track.audioUri.isBlank() && track.youtubeId != null) {
            if (::activePlayer.isInitialized) {
                activePlayer.pause()
            }
            metadataHintListener?.invoke(track.toMediaMetadata(initialDurationMs))
            scope.launch {
                try {
                    val streamUrl = withContext(Dispatchers.IO) {
                        YoutubeRepository.getStreamUrl(track.youtubeId)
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
                        if (::activePlayer.isInitialized) {
                            activePlayer.setMediaItem(updated.toMediaItem())
                            activePlayer.prepare()
                            startServiceIfNeeded()
                            activePlayer.play()
                        }
                    }
                    val nextTrack = synchronized(queueLock) {
                        queueManager.nextIndex(autoAdvance = false)
                            ?.let { queueManager.activeQueue.getOrNull(it) }
                    }
                    if (nextTrack?.origin == TrackOrigin.YOUTUBE && nextTrack.youtubeId != null) {
                        launch(Dispatchers.IO) {
                            try { YoutubeRepository.prefetch(nextTrack.youtubeId) } catch (_: Exception) {}
                        }
                    }
                } catch (_: Exception) {
                    if (loadGeneration != gen) return@launch
                    val nextIdx = synchronized(queueLock) {
                        queueManager.nextIndex(autoAdvance = false)
                    }
                    if (nextIdx != null && nextIdx != index) {
                        playAt(nextIdx)
                    } else if (::activePlayer.isInitialized) {
                        activePlayer.pause()
                    }
                }
            }
            return
        }

        if (::activePlayer.isInitialized) {
            activePlayer.setMediaItem(track.toMediaItem())
            activePlayer.prepare()
            startServiceIfNeeded()
            activePlayer.play()
        }

        val nextTrack = synchronized(queueLock) {
            queueManager.nextIndex(autoAdvance = false)
                ?.let { queueManager.activeQueue.getOrNull(it) }
        }
        if (nextTrack?.origin == TrackOrigin.YOUTUBE && nextTrack.youtubeId != null) {
            scope.launch(Dispatchers.IO) {
                try { YoutubeRepository.prefetch(nextTrack.youtubeId) } catch (_: Exception) {}
            }
        }
    }

    private fun syncCurrentMediaItemDuration(forPlayer: ExoPlayer, durationMs: Long) {
        if (durationMs <= 0L) return
        val currentItem = forPlayer.currentMediaItem ?: return
        val idx = forPlayer.currentMediaItemIndex
        if (idx == C.INDEX_UNSET) return
        val existingDuration = currentItem.mediaMetadata.durationMs
        if (existingDuration == null || abs(existingDuration - durationMs) > 500L) {
            val updatedMeta = currentItem.mediaMetadata.buildUpon()
                .setDurationMs(durationMs)
                .build()
            val updatedItem = currentItem.buildUpon()
                .setMediaMetadata(updatedMeta)
                .build()
            forPlayer.replaceMediaItem(idx, updatedItem)
        }
    }

    fun play() {
        runOnMain {
            if (!::activePlayer.isInitialized || _queue.value.isEmpty()) return@runOnMain
            if (activePlayer.playbackState == Player.STATE_ENDED) {
                activePlayer.seekTo(0)
                _positionMs.value = 0L
            }
            startServiceIfNeeded()
            activePlayer.play()
            fadingOutPlayer?.let { try { it.play() } catch (_: Exception) { } }
        }
    }

    fun pause() {
        runOnMain {
            if (::activePlayer.isInitialized) {
                activePlayer.pause()
            }
            fadingOutPlayer?.let { try { it.pause() } catch (_: Exception) { } }
        }
    }

    fun togglePlay() {
        runOnMain {
            if (!::activePlayer.isInitialized || _queue.value.isEmpty()) return@runOnMain
            if (activePlayer.isPlaying) {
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
            } else if (::activePlayer.isInitialized) {
                /* Fin de la cola: se queda en la última, en pausa. */
                activePlayer.pause()
            }
        }
    }

    fun prev() {
        runOnMain {
            val isEmpty = synchronized(queueLock) { queueManager.activeQueue.isEmpty() }
            if (isEmpty || !::activePlayer.isInitialized) return@runOnMain
            /* Si lleva más de 3 s, anterior reinicia la canción en vez de
               ir a la anterior. */
            if (activePlayer.currentPosition > 3000) {
                activePlayer.seekTo(0)
                _positionMs.value = 0L
                return@runOnMain
            }
            val prevIdx = synchronized(queueLock) { queueManager.prevIndex() }
            if (prevIdx != null) {
                playAt(prevIdx)
            } else {
                activePlayer.seekTo(0)
                _positionMs.value = 0L
            }
        }
    }

    fun seekTo(positionMs: Long) {
        runOnMain {
            if (!::activePlayer.isInitialized) return@runOnMain
            val playerDur = activePlayer.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
            val maxDur = maxOf(_durationMs.value, playerDur)
            val pos = if (maxDur > 0L) {
                positionMs.coerceIn(0L, maxDur)
            } else {
                positionMs.coerceAtLeast(0L)
            }
            activePlayer.seekTo(pos)
            _positionMs.value = pos
        }
    }

    fun toggleShuffle() {
        synchronized(queueLock) {
            queueManager.toggleShuffle()
            syncQueueStateLocked()
        }
    }

    fun cycleRepeat() {
        synchronized(queueLock) {
            queueManager.cycleRepeat()
            syncQueueStateLocked()
        }
    }

    /* Detiene todo y apaga el servicio (botón "Detener" de la
       notificación). */
    fun stop() {
        runOnMain {
            ++loadGeneration
            cancelCrossfade()
            djJob?.cancel()
            djJob = null
            _mixMode.value = false
            _beatmatch.value = false
            _tempo.value = 1.0f
            if (::player.isInitialized) {
                try {
                    player.setPlaybackParameters(PlaybackParameters(1.0f, 1.0f))
                    player.volume = 1f
                } catch (_: Exception) {
                }
            }
            try {
                if (::crossfadePlayer.isInitialized) {
                    crossfadePlayer.stop()
                    crossfadePlayer.clearMediaItems()
                    crossfadePlayer.volume = 1f
                    crossfadePlayer.setPlaybackParameters(PlaybackParameters(1.0f, 1.0f))
                }
            } catch (_: Exception) {
            }
            if (::player.isInitialized && ::activePlayer.isInitialized && activePlayer !== player) {
                activePlayer = player
            }
            if (::player.isInitialized) {
                player.stop()
                player.clearMediaItems()
            }
            synchronized(queueLock) {
                queueManager.clear()
                syncQueueStateLocked()
            }
            _currentTrack.value = null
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

    private fun onTrackEnded() {
        val (nextIdx, isRepeatOne, curIdx) = synchronized(queueLock) {
            Triple(
                queueManager.nextIndex(autoAdvance = true),
                queueManager.repeatMode == RepeatMode.ONE,
                queueManager.currentIndex
            )
        }
        when {
            nextIdx == null -> if (::player.isInitialized) player.pause()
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
