package com.gurru.music.player

import com.gurru.music.data.Track
import com.gurru.music.data.TrackOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ShuffleQueueManagerTest {

    private fun track(
        id: String,
        title: String = "Title $id",
        artist: String = "Artist $id",
        youtubeId: String? = null,
        audioUri: String = "content://audio/$id"
    ) = Track(
        id = id,
        title = title,
        artist = artist,
        album = "Album",
        durationSec = 180.0,
        artUri = "content://art/$id",
        audioUri = audioUri,
        folder = "/music",
        origin = if (youtubeId != null) TrackOrigin.YOUTUBE else TrackOrigin.LOCAL,
        youtubeId = youtubeId
    )

    @Test
    fun setQueue_shuffleOff_preservesOrderAndStartIndex() {
        val manager = ShuffleQueueManager(Random(42))
        val tracks = (1..5).map { track("t$it") }

        manager.setQueue(tracks, startIndex = 2)

        assertFalse(manager.shuffle)
        assertEquals(tracks, manager.originalQueue)
        assertEquals(tracks, manager.activeQueue)
        assertEquals(2, manager.currentIndex)
        assertEquals("t3", manager.currentTrack()?.id)
    }

    @Test
    fun setQueue_shuffleOn_placesStartTrackAtZeroAndShufflesRemainder() {
        val manager = ShuffleQueueManager(Random(123))
        val tracks = (1..8).map { track("t$it") }
        assertTrue(manager.toggleShuffle())

        manager.setQueue(tracks, startIndex = 4)

        assertEquals(tracks, manager.originalQueue)
        assertEquals(0, manager.currentIndex)
        assertEquals("t5", manager.activeQueue[0].id)
        assertEquals(tracks.toSet(), manager.activeQueue.toSet())
        assertNotEquals(tracks, manager.activeQueue)
    }

    @Test
    fun nextAndPrev_withShuffleOn_traverseExactSameSequenceBidirectionally() {
        val manager = ShuffleQueueManager(Random(99))
        val tracks = (1..7).map { track("t$it") }
        manager.toggleShuffle()
        manager.setQueue(tracks, startIndex = 3)

        val forwardVisited = mutableListOf(manager.currentTrack()!!.id)
        while (true) {
            val nextIdx = manager.nextIndex() ?: break
            forwardVisited.add(manager.playAt(nextIdx)!!.id)
        }
        assertEquals(tracks.size, forwardVisited.size)
        assertEquals(tracks.map { it.id }.toSet(), forwardVisited.toSet())

        val backwardVisited = mutableListOf(manager.currentTrack()!!.id)
        while (true) {
            val prevIdx = manager.prevIndex() ?: break
            backwardVisited.add(manager.playAt(prevIdx)!!.id)
        }
        assertEquals(forwardVisited.reversed(), backwardVisited)

        val secondForward = mutableListOf(manager.currentTrack()!!.id)
        while (true) {
            val nextIdx = manager.nextIndex() ?: break
            secondForward.add(manager.playAt(nextIdx)!!.id)
        }
        assertEquals(forwardVisited, secondForward)
    }

    @Test
    fun toggleShuffle_enablingKeepsCurrentTrackAtZeroWithoutRestarting() {
        val manager = ShuffleQueueManager(Random(7))
        val tracks = (1..6).map { track("t$it") }
        manager.setQueue(tracks, startIndex = 3)

        val shuffleEnabled = manager.toggleShuffle()

        assertTrue(shuffleEnabled)
        assertEquals(0, manager.currentIndex)
        assertEquals("t4", manager.activeQueue[0].id)
        assertEquals(tracks.size, manager.activeQueue.size)
        assertEquals(tracks.toSet(), manager.activeQueue.toSet())
    }

    @Test
    fun toggleShuffle_disablingRestoresOriginalQueueAndAlignsCurrentIndex() {
        val manager = ShuffleQueueManager(Random(21))
        val tracks = (1..6).map { track("t$it") }
        manager.setQueue(tracks, startIndex = 0)
        manager.toggleShuffle()
        val nextIdx = manager.nextIndex()!!
        val playing = manager.playAt(nextIdx)!!

        val shuffleEnabled = manager.toggleShuffle()

        assertFalse(shuffleEnabled)
        assertEquals(tracks, manager.activeQueue)
        assertEquals(playing, manager.activeQueue[manager.currentIndex])
        assertEquals(tracks.indexOf(playing), manager.currentIndex)
    }

    @Test
    fun toggleShuffle_preservesDistinctPositionsForDuplicateIds() {
        val manager = ShuffleQueueManager(Random(55))
        val first = track("dup", title = "Song", youtubeId = "yt1", audioUri = "")
        val middle = track("mid")
        val second = track("dup", title = "Song", youtubeId = "yt1", audioUri = "")
        val tracks = listOf(first, middle, second)

        manager.setQueue(tracks, startIndex = 2)
        manager.updateTrackAudioUri("dup", "https://stream.example/dup.m4a")
        assertTrue(manager.toggleShuffle())

        assertEquals(3, manager.activeQueue.size)
        assertEquals(0, manager.currentIndex)
        assertSame(manager.originalQueue[2], manager.activeQueue[0])

        assertFalse(manager.toggleShuffle())
        assertEquals(2, manager.currentIndex)
        assertSame(manager.originalQueue[2], manager.currentTrack())
        assertEquals("https://stream.example/dup.m4a", manager.currentTrack()?.audioUri)
    }

    @Test
    fun appendUnique_deduplicatesByIdYoutubeIdAndNormalizedArtistTitleAndWithinBatch() {
        val manager = ShuffleQueueManager(Random(11))
        val initial = listOf(
            track("id-1", title = "Canción Uno", artist = "Los Ángeles Azules", youtubeId = "yt-1")
        )
        manager.setQueue(initial, 0)

        val candidateBatch = listOf(
            track("id-1", title = "Otro", artist = "Otro"), // duplicate id
            track("id-2", title = "Otro 2", artist = "Otro 2", youtubeId = "yt-1"), // duplicate youtubeId
            track("id-3", title = "Cancion Uno!", artist = "Los Angeles Azules"), // normalized artist+title
            track("id-4", title = "Nueva Pista", artist = "Artista Nuevo", youtubeId = "yt-4"), // accepted
            track("id-4", title = "Nueva Pista", artist = "Artista Nuevo", youtubeId = "yt-4"), // intra-batch id dup
            track("id-5", title = "Nueva Pista?", artist = "artista nuevo") // intra-batch normalized dup
        )

        assertTrue(manager.appendUnique(candidateBatch))
        assertEquals(listOf("id-1", "id-4"), manager.originalQueue.map { it.id })
        assertFalse(manager.appendUnique(listOf(track("id-4", title = "X", artist = "Y"))))
    }

    @Test
    fun appendUnique_whileShuffleOn_keepsCurrentIndexAndExistingOrder() {
        val manager = ShuffleQueueManager(Random(33))
        val initial = (1..4).map { track("t$it") }
        manager.toggleShuffle()
        manager.setQueue(initial, startIndex = 1)
        manager.playAt(1)
        val beforeActive = manager.activeQueue.toList()

        val added = listOf(
            track("t5"),
            track("t6"),
            track("t7")
        )
        assertTrue(manager.appendUnique(added))

        assertEquals(1, manager.currentIndex)
        assertEquals(beforeActive, manager.activeQueue.subList(0, beforeActive.size))
        assertEquals(7, manager.activeQueue.size)
        assertEquals((1..7).map { "t$it" }, manager.originalQueue.map { it.id })
        assertEquals(manager.originalQueue.toSet(), manager.activeQueue.toSet())
    }

    @Test
    fun repeatMode_off_returnsNullAtBoundaries() {
        val manager = ShuffleQueueManager()
        manager.setQueue((1..3).map { track("t$it") }, startIndex = 0)

        assertEquals(RepeatMode.OFF, manager.repeatMode)
        assertNull(manager.prevIndex())

        manager.playAt(2)
        assertNull(manager.nextIndex(autoAdvance = false))
        assertNull(manager.nextIndex(autoAdvance = true))
    }

    @Test
    fun repeatMode_all_wrapsForwardAndBackward() {
        val manager = ShuffleQueueManager()
        manager.setQueue((1..3).map { track("t$it") }, startIndex = 0)
        assertEquals(RepeatMode.ALL, manager.cycleRepeat())

        assertEquals(2, manager.prevIndex())
        manager.playAt(2)
        assertEquals(0, manager.nextIndex(autoAdvance = false))
        assertEquals(0, manager.nextIndex(autoAdvance = true))
    }

    @Test
    fun repeatMode_one_autoAdvanceRepeatsCurrent_manualNextAdvances() {
        val manager = ShuffleQueueManager()
        manager.setQueue((1..3).map { track("t$it") }, startIndex = 1)
        manager.cycleRepeat() // ALL
        assertEquals(RepeatMode.ONE, manager.cycleRepeat())

        assertEquals(1, manager.nextIndex(autoAdvance = true))
        assertEquals(2, manager.nextIndex(autoAdvance = false))
        assertEquals(0, manager.prevIndex())

        manager.playAt(2)
        assertEquals(2, manager.nextIndex(autoAdvance = true))
        assertNull(manager.nextIndex(autoAdvance = false))
    }

    @Test
    fun edgeCases_emptySingleTwoTracksOutOfBoundsAndClear() {
        val manager = ShuffleQueueManager(Random(5))

        // Empty queue
        manager.setQueue(emptyList(), 0)
        assertEquals(-1, manager.currentIndex)
        assertNull(manager.currentTrack())
        assertNull(manager.nextIndex())
        assertNull(manager.prevIndex())
        assertNull(manager.playAt(0))
        assertTrue(manager.toggleShuffle())
        assertTrue(manager.activeQueue.isEmpty())

        // Out-of-bounds startIndex clamped safely
        val two = listOf(track("a"), track("b"))
        manager.setQueue(two, startIndex = 99)
        assertEquals(0, manager.currentIndex)
        assertEquals("b", manager.currentTrack()?.id)
        assertNull(manager.playAt(-1))
        assertNull(manager.playAt(5))
        assertEquals(0, manager.currentIndex)

        // Single-track queue with shuffle ON
        val one = listOf(track("solo"))
        manager.setQueue(one, startIndex = -3)
        assertEquals(0, manager.currentIndex)
        assertEquals("solo", manager.currentTrack()?.id)
        assertNull(manager.nextIndex(autoAdvance = false))
        assertNull(manager.prevIndex())

        // Clear preserves shuffle & repeatMode
        manager.cycleRepeat()
        manager.clear()
        assertTrue(manager.originalQueue.isEmpty())
        assertTrue(manager.activeQueue.isEmpty())
        assertEquals(-1, manager.currentIndex)
        assertTrue(manager.shuffle)
        assertEquals(RepeatMode.ALL, manager.repeatMode)
    }
}
