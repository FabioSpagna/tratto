package it.tratto.notes.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HybridClockTest {

    @Test
    fun now_isStrictlyIncreasing_evenWithFrozenOrBackwardWallClock() {
        var wall = 1_000L
        val clock = HybridClock { wall }
        val a = clock.now()
        val b = clock.now()
        wall = 500L
        val c = clock.now()
        assertTrue(a < b && b < c)
        assertEquals(1_000L, HybridClock.millisOf(a))
    }

    @Test
    fun receive_keepsLocalTimestampsAheadOfRemote() {
        val clock = HybridClock { 1_000L }
        val remote = HybridClock { 9_000L }.now()
        clock.receive(remote)
        assertTrue(clock.now() > remote)
    }
}
