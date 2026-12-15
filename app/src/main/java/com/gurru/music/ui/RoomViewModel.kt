package com.gurru.music.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gurru.music.data.RoomControlMode
import com.gurru.music.data.RoomRepository
import com.gurru.music.data.RoomTrack
import com.gurru.music.data.RoomUiState
import com.gurru.music.data.YoutubeRepository
import com.gurru.music.data.YoutubeSearchResult
import com.gurru.music.data.toRoomTrackOrNull
import com.gurru.music.player.PlayerManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class RoomViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = application.getSharedPreferences("gurru_rooms", Context.MODE_PRIVATE)

    val state: StateFlow<RoomUiState> = RoomRepository.state
    val positionMs: StateFlow<Long> = PlayerManager.positionMs
    val durationMs: StateFlow<Long> = PlayerManager.durationMs

    private val _nickname = MutableStateFlow(prefs.getString("nickname", "").orEmpty())
    val nickname: StateFlow<String> = _nickname.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchResults = MutableStateFlow<List<YoutubeSearchResult>>(emptyList())
    val searchResults: StateFlow<List<YoutubeSearchResult>> = _searchResults.asStateFlow()

    private val _searching = MutableStateFlow(false)
    val searching: StateFlow<Boolean> = _searching.asStateFlow()

    fun setNickname(value: String) {
        _nickname.value = value
        prefs.edit().putString("nickname", value.trim()).apply()
    }

    fun ensureDefaultNickname(fallback: String) {
        if (_nickname.value.isBlank() && fallback.isNotBlank()) {
            setNickname(fallback)
        }
    }

    fun inspectRoom(code: String) {
        viewModelScope.launch {
            RoomRepository.inspectRoom(code)
        }
    }

    fun createRoom(
        name: String,
        nickname: String,
        controlMode: RoomControlMode,
        pin: String?,
        includeCurrentTrack: Boolean
    ) {
        setNickname(nickname)
        val initialTrack: RoomTrack? = if (includeCurrentTrack) {
            PlayerManager.currentTrack.value?.toRoomTrackOrNull()
        } else {
            null
        }
        viewModelScope.launch {
            RoomRepository.createRoom(
                name = name,
                nickname = nickname,
                controlMode = controlMode,
                pin = pin,
                initialTrack = initialTrack
            )
        }
    }

    fun joinRoom(code: String, nickname: String, pin: String?) {
        setNickname(nickname)
        RoomRepository.joinRoom(rawCode = code, nickname = nickname, pin = pin)
    }

    fun currentYoutubeTrackOrNull(): RoomTrack? {
        return PlayerManager.currentTrack.value?.toRoomTrackOrNull()
    }

    fun setSearchQuery(q: String) {
        _searchQuery.value = q
    }

    fun searchYoutubeSongs() {
        val q = _searchQuery.value.trim()
        if (q.isEmpty() || _searching.value) return
        viewModelScope.launch {
            _searching.value = true
            try {
                val res = withContext(Dispatchers.IO) {
                    YoutubeRepository.searchSongs(q)
                }
                _searchResults.value = res
            } catch (_: Exception) {
                _searchResults.value = emptyList()
            } finally {
                _searching.value = false
            }
        }
    }

    fun togglePlayPause() {
        val isPlaying = state.value.snapshot?.playback?.isPlaying == true
        if (isPlaying) RoomRepository.sendPause() else RoomRepository.sendPlay()
    }

    fun seekTo(posMs: Long) = RoomRepository.sendSeek(posMs)
    fun skipNext() = RoomRepository.sendNext()
    fun addOrSuggestTrack(item: YoutubeSearchResult) = RoomRepository.addOrSuggestTrack(item)
    fun removeQueueItem(index: Int) = RoomRepository.removeQueueItem(index)
    fun decideSuggestion(suggestionId: String, approve: Boolean) =
        RoomRepository.decideSuggestion(suggestionId, approve)

    fun sendChat(text: String) = RoomRepository.sendChat(text)
    fun sendReaction(emoji: String) = RoomRepository.sendReaction(emoji)
    fun setControlMode(mode: RoomControlMode) = RoomRepository.setControlMode(mode)
    fun setPin(pin: String?) = RoomRepository.setPin(pin)
    fun transferAdmin(targetMemberId: String) = RoomRepository.transferAdmin(targetMemberId)
    fun kickMember(targetMemberId: String) = RoomRepository.kickMember(targetMemberId)
    fun muteMember(targetMemberId: String, muted: Boolean) =
        RoomRepository.muteMember(targetMemberId, muted)

    fun closeRoomForAll() = RoomRepository.closeRoomForAll()
    fun leaveRoom() = RoomRepository.leaveRoom()
    fun adjustManualOffset(deltaMs: Long) = RoomRepository.adjustManualOffset(deltaMs)
    fun clearMessages() = RoomRepository.clearMessages()
}
