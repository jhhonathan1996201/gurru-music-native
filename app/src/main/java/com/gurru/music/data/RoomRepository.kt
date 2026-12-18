package com.gurru.music.data

import com.gurru.music.BuildConfig
import com.gurru.music.player.PlayerManager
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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.math.abs

object RoomRepository {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    private val _state = MutableStateFlow(RoomUiState())
    val state: StateFlow<RoomUiState> = _state.asStateFlow()

    @Volatile
    private var activeSocket: WebSocket? = null

    @Volatile
    private var activeConnectionId: Long = 0L

    private var clockSyncJob: Job? = null
    private var driftLoopJob: Job? = null
    private var reconnectJob: Job? = null

    private var desiredRoomCode: String? = null
    private var desiredNickname: String = "Invitado"
    private var desiredPin: String? = null
    private var desiredMemberId: String = "usr_${UUID.randomUUID().toString().replace("-", "").take(12)}"
    private var desiredAdminToken: String? = null
    private var intentionalClose: Boolean = false
    private var reconnectAttempts: Int = 0

    @Volatile
    private var serverClockOffsetMs: Long = 0L
    private val rttSamples = mutableListOf<Pair<Long, Long>>() // (rttMs, offsetMs)

    @Volatile
    private var lastAppliedVideoId: String? = null
    @Volatile
    private var lastAppliedVersion: Long = -1L

    private fun httpBaseUrl(): String = BuildConfig.ROOMS_BASE_URL.trimEnd('/')

    private fun wsBaseUrl(): String {
        val base = httpBaseUrl()
        return when {
            base.startsWith("https://") -> "wss://" + base.removePrefix("https://")
            base.startsWith("http://") -> "ws://" + base.removePrefix("http://")
            else -> "wss://$base"
        }
    }

    suspend fun inspectRoom(rawCode: String): Result<RoomInfoPreview> = withContext(Dispatchers.IO) {
        val code = RoomSyncMath.normalizeRoomCode(rawCode)
        if (code.length < 4) {
            return@withContext Result.failure(IllegalArgumentException("Ingresa un código válido (ej. ABC123)."))
        }
        try {
            val req = Request.Builder()
                .url("${httpBaseUrl()}/api/rooms/$code/info")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val json = JSONObject(raw.ifBlank { "{}" })
                val exists = json.optBoolean("exists", false)
                val preview = RoomInfoPreview(
                    exists = exists,
                    code = json.optString("code", code),
                    name = json.optString("name", ""),
                    hasPin = json.optBoolean("hasPin", false),
                    controlMode = RoomControlMode.fromWire(json.optString("controlMode")),
                    memberCount = json.optInt("memberCount", 0)
                )
                _state.value = _state.value.copy(
                    preview = preview,
                    errorMessage = if (exists) null else "No se encontró ninguna sala activa con ese código."
                )
                Result.success(preview)
            }
        } catch (e: Exception) {
            val msg = "No se pudo verificar la sala: ${e.message ?: "sin conexión"}"
            _state.value = _state.value.copy(errorMessage = msg)
            Result.failure(Exception(msg))
        }
    }

    suspend fun createRoom(
        name: String,
        nickname: String,
        controlMode: RoomControlMode,
        pin: String?,
        initialTrack: RoomTrack?
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanNick = nickname.trim().ifBlank { "Anfitrión" }
        val cleanName = name.trim().ifBlank { "Sala de $cleanNick" }
        val memberId = "usr_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        _state.value = _state.value.copy(
            busyAction = true,
            errorMessage = null,
            infoMessage = null
        )

        try {
            val bodyJson = JSONObject().apply {
                put("name", cleanName)
                put("nickname", cleanNick)
                put("controlMode", controlMode.wire)
                if (!pin.isNullOrBlank()) {
                    put("pin", pin.trim())
                }
                put("memberId", memberId)
                if (initialTrack != null) {
                    put("initialTrack", initialTrack.toJson())
                }
            }
            val req = Request.Builder()
                .url("${httpBaseUrl()}/api/rooms")
                .post(bodyJson.toString().toRequestBody(jsonMediaType))
                .build()

            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val json = JSONObject(raw.ifBlank { "{}" })
                if (!resp.isSuccessful) {
                    val err = json.optString("error", "No se pudo crear la sala (HTTP ${resp.code}).")
                    _state.value = _state.value.copy(busyAction = false, errorMessage = err)
                    return@withContext Result.failure(Exception(err))
                }

                val code = json.getString("code")
                val adminToken = json.optString("adminToken", "")
                _state.value = _state.value.copy(busyAction = false)
                connectSocket(
                    code = code,
                    nickname = cleanNick,
                    pin = pin?.trim()?.takeIf { it.isNotEmpty() },
                    memberId = memberId,
                    adminToken = adminToken.takeIf { it.isNotBlank() }
                )
                Result.success(code)
            }
        } catch (e: Exception) {
            val msg = "Error creando sala: ${e.message ?: "revisa tu internet"}"
            _state.value = _state.value.copy(busyAction = false, errorMessage = msg)
            Result.failure(Exception(msg))
        }
    }

    fun joinRoom(rawCode: String, nickname: String, pin: String?) {
        val code = RoomSyncMath.normalizeRoomCode(rawCode)
        if (code.length < 4) {
            _state.value = _state.value.copy(errorMessage = "Ingresa un código de sala válido.")
            return
        }
        val cleanNick = nickname.trim().ifBlank { "Invitado" }
        val memberId = "usr_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        connectSocket(
            code = code,
            nickname = cleanNick,
            pin = pin?.trim()?.takeIf { it.isNotEmpty() },
            memberId = memberId,
            adminToken = null
        )
    }

    private fun connectSocket(
        code: String,
        nickname: String,
        pin: String?,
        memberId: String,
        adminToken: String?
    ) {
        reconnectJob?.cancel()
        clockSyncJob?.cancel()
        driftLoopJob?.cancel()
        activeSocket?.close(1000, "New room connection")
        activeSocket = null

        desiredRoomCode = code
        desiredNickname = nickname
        desiredPin = pin
        desiredMemberId = memberId
        desiredAdminToken = adminToken
        intentionalClose = false
        reconnectAttempts = 0
        lastAppliedVideoId = null
        lastAppliedVersion = -1L

        openWebSocketInternal(isReconnect = false)
    }

    private fun openWebSocketInternal(isReconnect: Boolean) {
        val code = desiredRoomCode ?: return
        val connId = ++activeConnectionId

        _state.value = _state.value.copy(
            connectionState = if (isReconnect) RoomConnectionState.RECONNECTING else RoomConnectionState.CONNECTING,
            selfMemberId = desiredMemberId,
            errorMessage = null
        )

        val qs = buildString {
            append("memberId=").append(URLEncoder.encode(desiredMemberId, "UTF-8"))
            append("&nickname=").append(URLEncoder.encode(desiredNickname, "UTF-8"))
            desiredPin?.let {
                append("&pin=").append(URLEncoder.encode(it, "UTF-8"))
            }
            desiredAdminToken?.let {
                append("&token=").append(URLEncoder.encode(it, "UTF-8"))
            }
        }

        val req = Request.Builder()
            .url("${wsBaseUrl()}/ws/rooms/$code?$qs")
            .build()

        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (connId != activeConnectionId) {
                    webSocket.close(1000, "Stale")
                    return
                }
                reconnectAttempts = 0
                PlayerManager.roomModeActive = true
                PlayerManager.roomTrackEndedListener = { endedVid ->
                    sendPlaybackEnded(endedVid)
                }
                _state.value = _state.value.copy(
                    connectionState = RoomConnectionState.CONNECTED,
                    selfMemberId = desiredMemberId,
                    errorMessage = null
                )
                startClockSync(connId, webSocket)
                startDriftLoop(connId)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (connId != activeConnectionId) return
                handleServerMessage(text)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (connId != activeConnectionId) return
                handleSocketDisconnected(closeCode = code, reason = reason)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (connId != activeConnectionId) return
                val respCode = response?.code ?: 0
                val bodyErr = runCatching {
                    val str = response?.body?.string().orEmpty()
                    JSONObject(str).optString("error")
                }.getOrNull()?.takeIf { it.isNotBlank() }

                val unrecoverable = respCode in listOf(401, 403, 404, 429)
                if (unrecoverable) {
                    intentionalClose = true
                    teardownSession(errorMsg = bodyErr ?: "No se pudo entrar a la sala (HTTP $respCode).")
                } else {
                    handleSocketDisconnected(
                        closeCode = 1006,
                        reason = bodyErr ?: (t.message ?: "Conexión perdida")
                    )
                }
            }
        }

        activeSocket = client.newWebSocket(req, listener)
    }

    private fun handleSocketDisconnected(closeCode: Int, reason: String) {
        clockSyncJob?.cancel()
        driftLoopJob?.cancel()

        if (intentionalClose || closeCode in listOf(4001, 4003, 4004, 4008)) {
            teardownSession(
                errorMsg = reason.takeIf { it.isNotBlank() && closeCode != 1000 }
            )
            return
        }

        if (reconnectAttempts >= 5 || desiredRoomCode == null) {
            teardownSession(errorMsg = "Se perdió la conexión con la sala.")
            return
        }

        reconnectAttempts++
        val delayMs = (1200L * reconnectAttempts).coerceAtMost(5000L)
        _state.value = _state.value.copy(
            connectionState = RoomConnectionState.RECONNECTING,
            infoMessage = "Reconectando a la sala ($reconnectAttempts/5)..."
        )
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(delayMs)
            if (!intentionalClose && desiredRoomCode != null) {
                openWebSocketInternal(isReconnect = true)
            }
        }
    }

    private fun startClockSync(connId: Long, ws: WebSocket) {
        clockSyncJob?.cancel()
        synchronized(rttSamples) { rttSamples.clear() }
        clockSyncJob = scope.launch {
            repeat(3) {
                if (!isActive || connId != activeConnectionId) return@launch
                ws.send(
                    JSONObject().apply {
                        put("type", "ping")
                        put("clientSentMs", System.currentTimeMillis())
                    }.toString()
                )
                delay(220L)
            }
            while (isActive && connId == activeConnectionId) {
                delay(30_000L)
                activeSocket?.send(
                    JSONObject().apply {
                        put("type", "ping")
                        put("clientSentMs", System.currentTimeMillis())
                    }.toString()
                )
            }
        }
    }

    private fun startDriftLoop(connId: Long) {
        driftLoopJob?.cancel()
        driftLoopJob = scope.launch(Dispatchers.Main) {
            while (isActive && connId == activeConnectionId) {
                delay(1_250L)
                try {
                    val snap = _state.value.snapshot ?: continue
                    val pb = snap.playback
                    if (pb.currentTrack == null || PlayerManager.isResolvingTrack.value) continue

                    val target = RoomSyncMath.computeTargetPositionMs(
                        playback = pb,
                        nowLocalMs = System.currentTimeMillis(),
                        serverClockOffsetMs = serverClockOffsetMs,
                        manualOffsetMs = _state.value.manualOffsetMs
                    )
                    val localPos = PlayerManager.getLivePositionMs()
                    val drift = target - localPos
                    _state.value = _state.value.copy(lastDriftMs = drift)

                    when (val action = RoomSyncMath.computeSyncAction(localPos, target, pb.isPlaying)) {
                        RoomSyncMath.SyncAction.None -> {
                            PlayerManager.setPlaybackSpeed(1.0f)
                        }
                        is RoomSyncMath.SyncAction.AdjustSpeed -> {
                            PlayerManager.setPlaybackSpeed(action.speed)
                        }
                        is RoomSyncMath.SyncAction.HardSeek -> {
                            PlayerManager.setPlaybackSpeed(1.0f)
                            if (abs(drift) > 350L) {
                                PlayerManager.seekTo(action.targetPosMs)
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    CrashReporter.recordNonFatal(e, "room_drift_loop")
                }
            }
        }
    }

    private fun handleServerMessage(raw: String) {
        val obj = try {
            JSONObject(raw)
        } catch (_: Exception) {
            return
        }

        when (obj.optString("type")) {
            "pong" -> {
                val now = System.currentTimeMillis()
                val sent = obj.optLong("clientSentMs", 0L)
                val serverMs = obj.optLong("serverTimeMs", 0L)
                if (sent > 0L && serverMs > 0L) {
                    val rtt = (now - sent).coerceAtLeast(0L)
                    val offset = serverMs - (sent + rtt / 2L)
                    synchronized(rttSamples) {
                        rttSamples.add(rtt to offset)
                        if (rttSamples.size > 12) rttSamples.removeAt(0)
                        val best = rttSamples.sortedBy { it.first }.take(3)
                        serverClockOffsetMs = best.map { it.second }.sorted()[best.size / 2]
                    }
                }
            }

            "room_state" -> {
                val roomObj = obj.optJSONObject("room") ?: return
                val snap = RoomSyncMath.parseRoomSnapshot(roomObj)
                if (serverClockOffsetMs == 0L && snap.serverTimeMs > 0L) {
                    serverClockOffsetMs = snap.serverTimeMs - System.currentTimeMillis()
                }
                _state.value = _state.value.copy(
                    connectionState = RoomConnectionState.CONNECTED,
                    snapshot = snap,
                    preview = RoomInfoPreview(
                        exists = true,
                        code = snap.code,
                        name = snap.name,
                        hasPin = snap.hasPin,
                        controlMode = snap.controlMode,
                        memberCount = snap.members.size
                    )
                )
                applyPlaybackFromServer(snap.playback)
            }

            "playback_sync" -> {
                val pbObj = obj.optJSONObject("playback") ?: return
                val pb = RoomSyncMath.parsePlayback(pbObj)
                val cur = _state.value.snapshot
                if (cur != null) {
                    _state.value = _state.value.copy(snapshot = cur.copy(playback = pb))
                }
                applyPlaybackFromServer(pb)
            }

            "chat_message" -> {
                val msgObj = obj.optJSONObject("message") ?: return
                val msg = RoomSyncMath.parseChatMessage(msgObj)
                val cur = _state.value.snapshot ?: return
                if (cur.chat.none { it.id == msg.id }) {
                    val nextChat = (cur.chat + msg).takeLast(80)
                    _state.value = _state.value.copy(snapshot = cur.copy(chat = nextChat))
                }
            }

            "reaction" -> {
                val rxObj = obj.optJSONObject("reaction") ?: return
                val rx = RoomSyncMath.parseReaction(rxObj)
                val list = (_state.value.reactions + rx).takeLast(16)
                _state.value = _state.value.copy(reactions = list)
                scope.launch {
                    delay(3_400L)
                    _state.value = _state.value.copy(
                        reactions = _state.value.reactions.filterNot { it.id == rx.id }
                    )
                }
            }

            "error" -> {
                val msg = obj.optString("message", "Acción no permitida.")
                _state.value = _state.value.copy(errorMessage = msg)
            }

            "kicked" -> {
                intentionalClose = true
                val reason = obj.optString("reason", "Fuiste expulsado de la sala.")
                teardownSession(errorMsg = reason)
            }

            "room_closed" -> {
                intentionalClose = true
                val reason = obj.optString("reason", "La sala fue cerrada por el admin.")
                teardownSession(infoMsg = reason)
            }
        }
    }

    private fun applyPlaybackFromServer(pb: RoomPlaybackState) {
        scope.launch(Dispatchers.Main) {
            val roomTrack = pb.currentTrack
            if (roomTrack == null) {
                lastAppliedVideoId = null
                lastAppliedVersion = pb.version
                PlayerManager.setPlaybackSpeed(1.0f)
                PlayerManager.pause()
                return@launch
            }

            val trackChanged = roomTrack.videoId != lastAppliedVideoId
            val versionChanged = pb.version != lastAppliedVersion
            lastAppliedVideoId = roomTrack.videoId
            lastAppliedVersion = pb.version

            if (trackChanged) {
                PlayerManager.playSyncedYoutubeTrack(
                    track = roomTrack.toTrack(),
                    shouldPlay = pb.isPlaying
                ) {
                    val latestPb = _state.value.snapshot?.playback ?: pb
                    RoomSyncMath.computeTargetPositionMs(
                        playback = latestPb,
                        nowLocalMs = System.currentTimeMillis(),
                        serverClockOffsetMs = serverClockOffsetMs,
                        manualOffsetMs = _state.value.manualOffsetMs
                    )
                }
                return@launch
            }

            if (!versionChanged) return@launch

            val target = RoomSyncMath.computeTargetPositionMs(
                playback = pb,
                nowLocalMs = System.currentTimeMillis(),
                serverClockOffsetMs = serverClockOffsetMs,
                manualOffsetMs = _state.value.manualOffsetMs
            )
            PlayerManager.setPlaybackSpeed(1.0f)
            if (abs(PlayerManager.getLivePositionMs() - target) > 350L) {
                PlayerManager.seekTo(target)
            }
            if (pb.isPlaying) {
                PlayerManager.play()
            } else {
                PlayerManager.pause()
            }
        }
    }

    private fun sendCommand(type: String, fill: JSONObject.() -> Unit = {}) {
        val sock = activeSocket ?: return
        val payload = JSONObject().apply {
            put("type", type)
            fill()
        }
        sock.send(payload.toString())
    }

    fun sendPlay() = sendCommand("playback_play")
    fun sendPause() = sendCommand("playback_pause")
    fun sendSeek(positionMs: Long) = sendCommand("playback_seek") { put("positionMs", positionMs) }
    fun sendNext() = sendCommand("playback_next")
    private fun sendPlaybackEnded(videoId: String) =
        sendCommand("playback_ended") { put("videoId", videoId) }

    fun addOrSuggestTrack(result: YoutubeSearchResult) {
        val roomTrack = result.toRoomTrack()
        val snap = _state.value.snapshot
        val canCtrl = snap?.canControl(_state.value.selfMemberId) == true
        val type = if (canCtrl) "queue_add" else "suggest_track"
        sendCommand(type) { put("track", roomTrack.toJson()) }
        if (!canCtrl) {
            _state.value = _state.value.copy(
                infoMessage = "Sugerencia enviada al admin: ${result.title}"
            )
        }
    }

    fun removeQueueItem(index: Int) =
        sendCommand("queue_remove") { put("index", index) }

    fun decideSuggestion(suggestionId: String, approve: Boolean) =
        sendCommand("suggestion_decide") {
            put("suggestionId", suggestionId)
            put("approve", approve)
        }

    fun sendChat(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        sendCommand("chat_send") { put("text", clean) }
    }

    fun sendReaction(emoji: String) =
        sendCommand("reaction") { put("emoji", emoji) }

    fun setControlMode(mode: RoomControlMode) =
        sendCommand("admin_set_mode") { put("controlMode", mode.wire) }

    fun setPin(pin: String?) =
        sendCommand("admin_set_pin") { put("pin", pin?.trim().orEmpty()) }

    fun transferAdmin(targetMemberId: String) =
        sendCommand("admin_transfer") { put("targetMemberId", targetMemberId) }

    fun kickMember(targetMemberId: String) =
        sendCommand("admin_kick") { put("targetMemberId", targetMemberId) }

    fun muteMember(targetMemberId: String, muted: Boolean) =
        sendCommand("admin_mute") {
            put("targetMemberId", targetMemberId)
            put("muted", muted)
        }

    fun closeRoomForAll() = sendCommand("admin_close_room")

    fun adjustManualOffset(deltaMs: Long) {
        val next = if (deltaMs == 0L) 0L else (_state.value.manualOffsetMs + deltaMs).coerceIn(-1000L, 1000L)
        _state.value = _state.value.copy(manualOffsetMs = next)
    }

    fun clearMessages() {
        _state.value = _state.value.copy(errorMessage = null, infoMessage = null)
    }

    fun leaveRoom() {
        intentionalClose = true
        teardownSession()
    }

    private fun teardownSession(errorMsg: String? = null, infoMsg: String? = null) {
        ++activeConnectionId
        reconnectJob?.cancel()
        clockSyncJob?.cancel()
        driftLoopJob?.cancel()
        activeSocket?.close(1000, "Leave room")
        activeSocket = null
        desiredRoomCode = null
        desiredPin = null
        desiredAdminToken = null
        lastAppliedVideoId = null
        lastAppliedVersion = -1L
        PlayerManager.clearRoomPlaybackHooks()
        _state.value = _state.value.copy(
            connectionState = RoomConnectionState.IDLE,
            snapshot = null,
            selfMemberId = null,
            reactions = emptyList(),
            busyAction = false,
            errorMessage = errorMsg,
            infoMessage = infoMsg
        )
    }
}
