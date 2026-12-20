package com.gurru.music.ui.tv

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import com.gurru.music.data.LyricLine
import com.gurru.music.data.RoomSyncMath

fun Context.isGoogleTv(): Boolean {
    val uiModeManager = getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    val isTvMode = uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
    val hasLeanback = packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    val noTouchscreen = !packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
    return isTvMode || hasLeanback || noTouchscreen
}

object TvHelpers {
    fun formatRoomQrPayload(code: String): String {
        val normalized = RoomSyncMath.normalizeRoomCode(code)
        return if (normalized.isNotBlank()) "GM-$normalized" else ""
    }

    fun activeLyricLineIndex(
        lines: List<LyricLine>,
        positionMs: Long,
        offsetMs: Long = 0L
    ): Int {
        if (lines.isEmpty()) return -1
        val adjustedMs = positionMs + offsetMs
        var active = -1
        for (i in lines.indices) {
            val t = lines[i].timeMs
            if (t < 0L) continue
            if (t <= adjustedMs + 80L) {
                active = i
            } else {
                break
            }
        }
        return active
    }
}
