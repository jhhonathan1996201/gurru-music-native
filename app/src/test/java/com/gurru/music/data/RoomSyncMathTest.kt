package com.gurru.music.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomSyncMathTest {

    @Test
    fun computeTargetPositionMs_handlesPlayingOffsetPausedAndClamping() {
        val pbPlaying = RoomPlaybackState(
            currentTrack = RoomTrack(
                videoId = "v1",
                title = "Song",
                artist = "Artist",
                durationSec = 100.0
            ),
            isPlaying = true,
            positionMs = 20_000L,
            updatedAtServerMs = 50_000L
        )

        // Clock offset +500ms => local 55_000 corresponds to server 55_500 => elapsed 5_500
        val target = RoomSyncMath.computeTargetPositionMs(
            playback = pbPlaying,
            nowLocalMs = 55_000L,
            serverClockOffsetMs = 500L,
            manualOffsetMs = 100L
        )
        assertEquals(25_600L, target)

        // Clamps at duration
        val clamped = RoomSyncMath.computeTargetPositionMs(
            playback = pbPlaying,
            nowLocalMs = 200_000L,
            serverClockOffsetMs = 0L
        )
        assertEquals(100_000L, clamped)

        // Paused does not advance elapsed
        val pbPaused = pbPlaying.copy(isPlaying = false)
        val pausedPos = RoomSyncMath.computeTargetPositionMs(
            playback = pbPaused,
            nowLocalMs = 90_000L,
            serverClockOffsetMs = 0L
        )
        assertEquals(20_000L, pausedPos)
    }

    @Test
    fun computeSyncAction_selectsDeadbandSpeedAdjustOrHardSeek() {
        assertEquals(RoomSyncMath.SyncAction.None, RoomSyncMath.computeSyncAction(10_000L, 10_040L, true))

        val speedUp = RoomSyncMath.computeSyncAction(10_000L, 10_180L, true)
        assertTrue(speedUp is RoomSyncMath.SyncAction.AdjustSpeed && speedUp.speed > 1.0f)

        val slowDown = RoomSyncMath.computeSyncAction(10_200L, 10_000L, true)
        assertTrue(slowDown is RoomSyncMath.SyncAction.AdjustSpeed && slowDown.speed < 1.0f)

        val seek = RoomSyncMath.computeSyncAction(10_000L, 11_000L, true)
        assertEquals(RoomSyncMath.SyncAction.HardSeek(11_000L), seek)

        val pausedSeek = RoomSyncMath.computeSyncAction(10_000L, 10_200L, false)
        assertEquals(RoomSyncMath.SyncAction.HardSeek(10_200L), pausedSeek)
    }

    @Test
    fun parseRoomSnapshot_parsesAllFieldsCleanly() {
        val json = JSONObject().apply {
            put("code", "XYZ789")
            put("name", "Fiesta Privada")
            put("controlMode", "ADMIN_ONLY")
            put("hasPin", true)
            put("adminMemberId", "u1")
            put("serverTimeMs", 123456L)
            put("members", JSONArray().apply {
                put(JSONObject().apply {
                    put("id", "u1")
                    put("nickname", "Ana")
                    put("isAdmin", true)
                    put("muted", false)
                    put("joinedAtMs", 100L)
                })
            })
            put("playback", JSONObject().apply {
                put("isPlaying", true)
                put("positionMs", 4500L)
                put("updatedAtServerMs", 123000L)
                put("version", 3L)
                put("currentTrack", JSONObject().apply {
                    put("videoId", "abc")
                    put("title", "Tema 1")
                    put("artist", "Artista")
                    put("durationSec", 180.0)
                    put("addedBy", "Ana")
                })
            })
            put("queue", JSONArray())
            put("suggestions", JSONArray().apply {
                put(JSONObject().apply {
                    put("id", "sug_1")
                    put("suggestedBy", "Luis")
                    put("suggestedById", "u2")
                    put("createdAtMs", 120000L)
                    put("track", JSONObject().apply {
                        put("videoId", "def")
                        put("title", "Sugerida")
                        put("artist", "Banda")
                        put("durationSec", 210.0)
                    })
                })
            })
            put("chat", JSONArray())
        }

        val snap = RoomSyncMath.parseRoomSnapshot(json)
        assertEquals("XYZ789", snap.code)
        assertEquals(RoomControlMode.ADMIN_ONLY, snap.controlMode)
        assertTrue(snap.hasPin)
        assertEquals(1, snap.members.size)
        assertEquals("Tema 1", snap.playback.currentTrack?.title)
        assertEquals(1, snap.suggestions.size)
        assertEquals("Sugerida", snap.suggestions[0].track.title)
        assertTrue(snap.canControl("u1"))
        assertTrue(!snap.canControl("u2"))
    }
}
