package com.example.hacallback.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** The countdown on "Ring me in 30 seconds". */
class TestCallCountdownTest {
    @Test
    fun nothingWaitingShowsNoCountdown() {
        assertEquals(0, testCallSecondsLeft(null, now = 1_000))
    }

    @Test
    fun wholeSecondsLeft() {
        assertEquals(30, testCallSecondsLeft(31_000, now = 1_000))
    }

    @Test
    fun partSecondsRoundUp() {
        assertEquals(1, testCallSecondsLeft(1_100, now = 1_000))
    }

    @Test
    fun noCountdownOnceDue() {
        assertEquals(0, testCallSecondsLeft(1_000, now = 1_000))
    }

    @Test
    fun noCountdownAfterItRang() {
        assertEquals(0, testCallSecondsLeft(1_000, now = 5_000))
    }
}
