package vip.vanguardarts.neutrino.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListeningTest {
    @Test fun listsNewFilesFirstWithAlbumsInOrder() {
        val old = track("/m/old.mp3").copy(addedAt = 60)
        val two = track("/m/a.mp3", artist = "A", album = "B", no = 2).copy(addedAt = 6000)
        val one = track("/m/z.mp3", artist = "A", album = "B", no = 1).copy(addedAt = 6005)
        assertEquals(listOf(one, two, old), recentlyAdded(listOf(old, two, one)))
    }

    @Test fun listsWhatWasPlayedMost() {
        val (a, b, c) = listOf("a", "b", "c").map { track("/m/$it.mp3") }
        val plays = mapOf(a.path to Plays(2, 10), b.path to Plays(2, 20), "/m/gone.mp3" to Plays(9, 30))
        assertEquals(listOf(b, a), mostPlayed(listOf(a, b, c), plays))
    }

    @Test fun countsAfterHalfTheTrackOnce() {
        val counter = ListenCounter()
        counter.start(100_000, 0)
        counter.playing(true, 1_000)
        assertFalse(counter.due(50_000))
        assertTrue(counter.due(51_000))
        assertFalse(counter.due(90_000))
        // The next one, without a pause in between.
        counter.start(100_000, 100_000)
        assertFalse(counter.due(149_000))
        assertTrue(counter.due(150_000))
    }

    @Test fun leavesOutPauses() {
        val counter = ListenCounter()
        counter.start(100_000, 0)
        counter.playing(true, 0)
        counter.playing(false, 30_000)
        assertFalse(counter.due(500_000))
        counter.playing(true, 500_000)
        assertFalse(counter.due(519_000))
        assertTrue(counter.due(520_000))
    }

    @Test fun needsAtMostFourMinutes() {
        val counter = ListenCounter()
        counter.start(3_600_000, 0)
        counter.playing(true, 0)
        assertTrue(counter.due(240_000))
        counter.start(0, 240_000) // of unknown length
        assertFalse(counter.due(9_000_000))
    }
}
