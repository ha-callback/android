package com.example.hacallback.debug

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FullLoggingTest {
    private class Harness {
        var stored = 0L
        var now = 1_000_000L
        val logging = FullLogging(load = { stored }, save = { stored = it }, now = { now })
    }

    @Test
    fun offAtFirst() = assertFalse(Harness().logging.isOn)

    @Test
    fun turningOnLastsThirtyMinutes() {
        val h = Harness()
        h.logging.turnOn()
        assertEquals(1_000_000L + 30 * 60 * 1000L, h.logging.until)
    }

    @Test
    fun onUntilTheThirtyMinutesAreUp() {
        val h = Harness()
        h.logging.turnOn()
        h.now += 30 * 60 * 1000L - 1
        assertTrue(h.logging.isOn)
    }

    @Test
    fun turnsItselfOffAfterThirtyMinutes() {
        val h = Harness()
        h.logging.turnOn()
        h.now += 30 * 60 * 1000L
        assertNull(h.logging.until)
    }

    @Test
    fun canBeTurnedOffEarly() {
        val h = Harness()
        h.logging.turnOn()
        h.logging.turnOff()
        assertFalse(h.logging.isOn)
    }

    @Test
    fun keepsWhatWasSaidOutWhileOff() = assertEquals("12 characters", Harness().logging.said("How are you?"))

    @Test
    fun logsWhatWasSaidWhileOn() {
        val h = Harness()
        h.logging.turnOn()
        assertEquals("How are you?", h.logging.said("How are you?"))
    }
}
