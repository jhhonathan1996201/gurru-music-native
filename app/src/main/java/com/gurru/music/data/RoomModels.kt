package com.gurru.music.data

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

enum class RoomControlMode(val wire: String) {
    ALL("ALL"),
    ADMIN_ONLY("ADMIN_ONLY");

    companion object {
        fun fromWire(raw: String?): RoomControlMode {
            return if (raw.equals("ADMIN_ONLY", ignoreCase = true)) ADMIN_ONLY else ALL
        }
    }
}

enum class RoomConnectionState {
    IDLE,
    CONNECTING,
    CONNECTED,
    RECONNECTING
}

data class RoomTrack(
    val videoId: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationSec: Double = 0.0,
    val thumbnailUrl: String? = null,
    val addedBy: String = "",
    val addedById: String = ""
) {
    fun toTrack(): Track {
        return Track(
            id = "youtube-$videoId",
            title = title,
            artist = artist,
            album = album,
            durationSec = durationSec,
            artUri = thumbnailUrl,
            audioUri = "",
            folder = "",
            origin = TrackOrigin.YOUTUBE,
            youtubeId = videoId
        )
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("videoId", videoId)
        put("title", title)
        put("artist", artist)
        put("album", album)
        put("durationSec", durationSec)
        if (!thumbnailUrl.isNullOrBlank()) {
            put("thumbnailUrl", thumbnailUrl)
        }
    }
}

fun YoutubeSearchResult.toRoomTrack(addedBy: String = "", addedById: String = ""): RoomTrack {
    return RoomTrack(
        videoId = videoId,
        title = title,
        artist = artist,
        album = album,
        durationSec = durationSec,
        thumbnailUrl = thumbnailUrl,
        addedBy = addedBy,
        addedById = addedById
    )
}

fun Track.toRoomTrackOrNull(): RoomTrack? {
    if (origin != TrackOrigin.YOUTUBE) return null
    val vid = youtubeId?.takeIf { it.isNotBlank() } ?: return null
    return RoomTrack(
        videoId = vid,
        title = title,
        artist = artist,
        album = album,
        durationSec = durationSec,
        thumbnailUrl = artUri
    )
}

data class RoomMember(
    val id: String,
    val nickname: String,
    val isAdmin: Boolean,
    val muted: Boolean,
    val joinedAtMs: Long
)

data class RoomSuggestion(
    val id: String,
    val track: RoomTrack,
    val suggestedBy: String,
    val suggestedById: String,
    val createdAtMs: Long
)

data class RoomChatMessage(
    val id: String,
    val senderId: String,
    val senderName: String,
    val text: String,
    val system: Boolean,
    val createdAtMs: Long
)

data class RoomReactionEvent(
    val id: String,
    val emoji: String,
    val senderId: String,
    val senderName: String,
    val createdAtMs: Long
)

data class RoomPlaybackState(
    val currentTrack: RoomTrack? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val updatedAtServerMs: Long = 0L,
    val version: Long = 0L
)

data class RoomSnapshot(
    val code: String,
    val name: String,
    val controlMode: RoomControlMode,
    val hasPin: Boolean,
    val adminMemberId: String,
    val members: List<RoomMember>,
    val playback: RoomPlaybackState,
    val queue: List<RoomTrack>,
    val suggestions: List<RoomSuggestion>,
    val chat: List<RoomChatMessage>,
    val serverTimeMs: Long
) {
    fun canControl(memberId: String?): Boolean {
        if (memberId.isNullOrBlank()) return false
        return controlMode == RoomControlMode.ALL || adminMemberId == memberId
    }

    fun isAdmin(memberId: String?): Boolean {
        return !memberId.isNullOrBlank() && adminMemberId == memberId
    }

    fun isSelfMuted(memberId: String?): Boolean {
        if (memberId.isNullOrBlank()) return false
        return members.firstOrNull { it.id == memberId }?.muted == true
    }
}

data class RoomInfoPreview(
    val exists: Boolean,
    val code: String = "",
    val name: String = "",
    val hasPin: Boolean = false,
    val controlMode: RoomControlMode = RoomControlMode.ALL,
    val memberCount: Int = 0
)

data class RoomUiState(
    val connectionState: RoomConnectionState = RoomConnectionState.IDLE,
    val snapshot: RoomSnapshot? = null,
    val selfMemberId: String? = null,
    val reactions: List<RoomReactionEvent> = emptyList(),
    val errorMessage: String? = null,
    val infoMessage: String? = null,
    val manualOffsetMs: Long = 0L,
    val lastDriftMs: Long = 0L,
    val preview: RoomInfoPreview? = null,
    val busyAction: Boolean = false
)

object RoomSyncMath {
    val ALLOWED_REACTIONS = listOf("🔥", "❤️", "😂", "😭", "🎵", "👏")

    sealed class SyncAction {
        object None : SyncAction()
        data class AdjustSpeed(val speed: Float) : SyncAction()
        data class HardSeek(val targetPosMs: Long) : SyncAction()
    }

    fun computeTargetPositionMs(
        playback: RoomPlaybackState,
        nowLocalMs: Long,
        serverClockOffsetMs: Long,
        manualOffsetMs: Long = 0L
    ): Long {
        val track = playback.currentTrack ?: return 0L
        val estimatedServerNow = nowLocalMs + serverClockOffsetMs
        val elapsed = if (playback.isPlaying) {
            (estimatedServerNow - playback.updatedAtServerMs).coerceAtLeast(0L)
        } else {
            0L
        }
        val raw = playback.positionMs + elapsed + manualOffsetMs
        val maxMs = if (track.durationSec > 0.0) {
            (track.durationSec * 1000.0).toLong()
        } else {
            Long.MAX_VALUE
        }
        return raw.coerceIn(0L, maxMs)
    }

    fun computeSyncAction(
        localPosMs: Long,
        targetPosMs: Long,
        isPlaying: Boolean
    ): SyncAction {
        val drift = targetPosMs - localPosMs
        val absDrift = abs(drift)
        if (absDrift < 50L) {
            return SyncAction.None
        }
        if (isPlaying && absDrift in 50L..350L) {
            return SyncAction.AdjustSpeed(if (drift > 0L) 1.03f else 0.97f)
        }
        return SyncAction.HardSeek(targetPosMs.coerceAtLeast(0L))
    }

    fun normalizeRoomCode(raw: String): String {
        val upper = raw.trim().uppercase()
        val withoutPrefix = if (upper.startsWith("GM-")) upper.removePrefix("GM-") else upper
        return withoutPrefix.replace(Regex("[^A-Z0-9]"), "")
    }

    fun parseTrack(obj: JSONObject): RoomTrack {
        return RoomTrack(
            videoId = obj.optString("videoId", ""),
            title = obj.optString("title", ""),
            artist = obj.optString("artist", ""),
            album = obj.optString("album", ""),
            durationSec = obj.optDouble("durationSec", 0.0),
            thumbnailUrl = obj.optString("thumbnailUrl", "").takeIf { it.isNotBlank() },
            addedBy = obj.optString("addedBy", ""),
            addedById = obj.optString("addedById", "")
        )
    }

    fun parsePlayback(obj: JSONObject): RoomPlaybackState {
        val trackObj = obj.optJSONObject("currentTrack")
        return RoomPlaybackState(
            currentTrack = trackObj?.let { parseTrack(it) }?.takeIf { it.videoId.isNotBlank() },
            isPlaying = obj.optBoolean("isPlaying", false),
            positionMs = obj.optLong("positionMs", 0L),
            updatedAtServerMs = obj.optLong("updatedAtServerMs", 0L),
            version = obj.optLong("version", 0L)
        )
    }

    fun parseChatMessage(obj: JSONObject): RoomChatMessage {
        return RoomChatMessage(
            id = obj.optString("id", ""),
            senderId = obj.optString("senderId", ""),
            senderName = obj.optString("senderName", ""),
            text = obj.optString("text", ""),
            system = obj.optBoolean("system", false),
            createdAtMs = obj.optLong("createdAtMs", 0L)
        )
    }

    fun parseReaction(obj: JSONObject): RoomReactionEvent {
        return RoomReactionEvent(
            id = obj.optString("id", ""),
            emoji = obj.optString("emoji", "🎵"),
            senderId = obj.optString("senderId", ""),
            senderName = obj.optString("senderName", ""),
            createdAtMs = obj.optLong("createdAtMs", 0L)
        )
    }

    fun parseRoomSnapshot(obj: JSONObject): RoomSnapshot {
        val membersArr = obj.optJSONArray("members") ?: JSONArray()
        val members = ArrayList<RoomMember>(membersArr.length())
        for (i in 0 until membersArr.length()) {
            val m = membersArr.optJSONObject(i) ?: continue
            members.add(
                RoomMember(
                    id = m.optString("id", ""),
                    nickname = m.optString("nickname", "Invitado"),
                    isAdmin = m.optBoolean("isAdmin", false),
                    muted = m.optBoolean("muted", false),
                    joinedAtMs = m.optLong("joinedAtMs", 0L)
                )
            )
        }

        val queueArr = obj.optJSONArray("queue") ?: JSONArray()
        val queue = ArrayList<RoomTrack>(queueArr.length())
        for (i in 0 until queueArr.length()) {
            val q = queueArr.optJSONObject(i) ?: continue
            val t = parseTrack(q)
            if (t.videoId.isNotBlank()) queue.add(t)
        }

        val sugArr = obj.optJSONArray("suggestions") ?: JSONArray()
        val suggestions = ArrayList<RoomSuggestion>(sugArr.length())
        for (i in 0 until sugArr.length()) {
            val s = sugArr.optJSONObject(i) ?: continue
            val trackObj = s.optJSONObject("track") ?: continue
            suggestions.add(
                RoomSuggestion(
                    id = s.optString("id", ""),
                    track = parseTrack(trackObj),
                    suggestedBy = s.optString("suggestedBy", ""),
                    suggestedById = s.optString("suggestedById", ""),
                    createdAtMs = s.optLong("createdAtMs", 0L)
                )
            )
        }

        val chatArr = obj.optJSONArray("chat") ?: JSONArray()
        val chat = ArrayList<RoomChatMessage>(chatArr.length())
        for (i in 0 until chatArr.length()) {
            val c = chatArr.optJSONObject(i) ?: continue
            chat.add(parseChatMessage(c))
        }

        val playbackObj = obj.optJSONObject("playback") ?: JSONObject()
        return RoomSnapshot(
            code = obj.optString("code", ""),
            name = obj.optString("name", ""),
            controlMode = RoomControlMode.fromWire(obj.optString("controlMode")),
            hasPin = obj.optBoolean("hasPin", false),
            adminMemberId = obj.optString("adminMemberId", ""),
            members = members,
            playback = parsePlayback(playbackObj),
            queue = queue,
            suggestions = suggestions,
            chat = chat,
            serverTimeMs = obj.optLong("serverTimeMs", 0L)
        )
    }
}
