package com.gurru.music.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/* Preferencias del motor de audio Hi-Res (activado por defecto para preservar
   24-bit/32-bit en FLAC/WAV y DACs USB). */
object HiResAudioPreferences {

    private const val PREFS_NAME = "gurru_hires_audio_prefs"
    private const val KEY_FLOAT_PCM = "float_pcm_enabled"

    private val _floatPcmEnabled = MutableStateFlow(true)
    val floatPcmEnabled: StateFlow<Boolean> = _floatPcmEnabled.asStateFlow()

    @Volatile
    private var initialized = false

    fun init(context: Context) {
        if (initialized) return
        val enabled = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_FLOAT_PCM, true)
        _floatPcmEnabled.value = enabled
        initialized = true
    }

    fun isFloatPcmEnabled(context: Context): Boolean {
        init(context)
        return _floatPcmEnabled.value
    }

    fun setFloatPcmEnabled(context: Context, enabled: Boolean) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_FLOAT_PCM, enabled)
            .apply()
        _floatPcmEnabled.value = enabled
        initialized = true
    }
}
