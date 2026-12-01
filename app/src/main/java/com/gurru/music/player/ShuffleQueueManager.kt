package com.gurru.music.player

import com.gurru.music.data.Track
import com.gurru.music.data.normalizeForMatch
import java.util.IdentityHashMap
import kotlin.random.Random

/* Gestor puro (sin dependencias de Android ni Media3) de la cola de reproducción:
   mantiene el orden original (`originalQueue`), la lista de reproducción activa
   (`activeQueue`, ordenada aleatoriamente cuando `shuffle == true`), el índice
   actual y el modo de repetición. */
class ShuffleQueueManager(
    private val random: Random = Random.Default
) {
    var originalQueue: List<Track> = emptyList()
        private set

    var activeQueue: List<Track> = emptyList()
        private set

    var currentIndex: Int = -1
        private set

    var shuffle: Boolean = false
        private set

    var repeatMode: RepeatMode = RepeatMode.OFF
        private set

    fun currentTrack(): Track? = activeQueue.getOrNull(currentIndex)

    fun setQueue(tracks: List<Track>, startIndex: Int) {
        if (tracks.isEmpty()) {
            originalQueue = emptyList()
            activeQueue = emptyList()
            currentIndex = -1
            return
        }
        val copy = tracks.toList()
        val safeStart = startIndex.coerceIn(copy.indices)
        originalQueue = copy
        if (shuffle) {
            val head = copy[safeStart]
            val rest = copy.filterIndexed { i, _ -> i != safeStart }.shuffled(random)
            activeQueue = listOf(head) + rest
            currentIndex = 0
        } else {
            activeQueue = copy
            currentIndex = safeStart
        }
    }

    fun playAt(index: Int): Track? {
        if (index !in activeQueue.indices) return null
        currentIndex = index
        return activeQueue[index]
    }

    fun appendUnique(tracks: List<Track>): Boolean {
        if (tracks.isEmpty()) return false
        val existingIds = originalQueue.mapTo(HashSet()) { it.id }
        val existingYtIds = originalQueue.mapNotNullTo(HashSet()) { it.youtubeId }
        val existingTitles = originalQueue.mapTo(HashSet()) {
            "${normalizeForMatch(it.artist)}|${normalizeForMatch(it.title)}"
        }

        val unique = ArrayList<Track>()
        for (t in tracks) {
            val titleKey = "${normalizeForMatch(t.artist)}|${normalizeForMatch(t.title)}"
            val ytOk = t.youtubeId == null || t.youtubeId !in existingYtIds
            if (t.id !in existingIds && ytOk && titleKey !in existingTitles) {
                unique.add(t)
                existingIds.add(t.id)
                t.youtubeId?.let { existingYtIds.add(it) }
                existingTitles.add(titleKey)
            }
        }
        if (unique.isEmpty()) return false

        originalQueue = originalQueue + unique
        val toAppend = if (shuffle && unique.size > 1) unique.shuffled(random) else unique
        activeQueue = activeQueue + toAppend
        return true
    }

    fun toggleShuffle(): Boolean {
        val enabling = !shuffle
        shuffle = enabling
        if (originalQueue.isEmpty()) {
            activeQueue = emptyList()
            currentIndex = -1
            return shuffle
        }

        val curTrack = activeQueue.getOrNull(currentIndex)
        if (enabling) {
            if (curTrack == null) {
                activeQueue = originalQueue.shuffled(random)
                currentIndex = if (activeQueue.isNotEmpty()) 0 else -1
            } else {
                val origIdxByRef = originalQueue.indexOfFirst { it === curTrack }
                val origIdx = if (origIdxByRef >= 0) origIdxByRef
                else originalQueue.indexOfFirst { it.id == curTrack.id }

                val rest = if (origIdx >= 0) {
                    originalQueue.filterIndexed { i, _ -> i != origIdx }.shuffled(random)
                } else {
                    originalQueue.shuffled(random)
                }
                activeQueue = listOf(curTrack) + rest
                currentIndex = 0
            }
        } else {
            activeQueue = originalQueue
            if (curTrack == null) {
                currentIndex = -1
            } else {
                val idxByRef = originalQueue.indexOfFirst { it === curTrack }
                val idx = if (idxByRef >= 0) idxByRef
                else originalQueue.indexOfFirst { it.id == curTrack.id }
                currentIndex = if (idx >= 0) idx else 0
            }
        }
        return shuffle
    }

    fun cycleRepeat(): RepeatMode {
        repeatMode = when (repeatMode) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        return repeatMode
    }

    fun nextIndex(autoAdvance: Boolean = false): Int? {
        if (activeQueue.isEmpty()) return null
        if (currentIndex !in activeQueue.indices) return 0
        if (autoAdvance && repeatMode == RepeatMode.ONE) return currentIndex
        val next = currentIndex + 1
        return when {
            next < activeQueue.size -> next
            repeatMode == RepeatMode.ALL -> 0
            else -> null
        }
    }

    fun prevIndex(): Int? {
        if (activeQueue.isEmpty()) return null
        if (currentIndex !in activeQueue.indices) return 0
        return when {
            currentIndex > 0 -> currentIndex - 1
            repeatMode == RepeatMode.ALL -> activeQueue.lastIndex
            else -> null
        }
    }

    fun updateTrackAudioUri(trackId: String, audioUri: String) {
        val updatedInstances = IdentityHashMap<Track, Track>()
        originalQueue = originalQueue.map {
            if (it.id == trackId) updatedInstances.getOrPut(it) { it.copy(audioUri = audioUri) } else it
        }
        activeQueue = activeQueue.map {
            if (it.id == trackId) updatedInstances[it] ?: it.copy(audioUri = audioUri) else it
        }
    }

    fun clear() {
        originalQueue = emptyList()
        activeQueue = emptyList()
        currentIndex = -1
    }

    fun restoreState(
        tracks: List<Track>,
        index: Int,
        shuffleEnabled: Boolean,
        repeat: RepeatMode
    ) {
        if (tracks.isEmpty()) {
            clear()
            return
        }
        val copy = tracks.toList()
        originalQueue = copy
        activeQueue = copy
        currentIndex = index.coerceIn(copy.indices)
        shuffle = shuffleEnabled
        repeatMode = repeat
    }
}
