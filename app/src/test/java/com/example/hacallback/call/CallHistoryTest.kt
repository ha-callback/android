package com.example.hacallback.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallHistoryTest {
    /** A history whose clock reads [time], in milliseconds. */
    private class Harness {
        var time = 1_000L
        val history = CallHistory(now = { time })
    }

    @Test
    fun startedCallIsCurrent() {
        val h = Harness()
        h.history.start("a", "Home Assistant")
        assertEquals("a", h.history.current.value?.id)
        assertTrue(h.history.records.value.isEmpty())
    }

    @Test
    fun linesGoToTheCurrentCall() {
        val h = Harness()
        h.history.start("a", "Home Assistant")
        h.history.addLine("a", "assistant", "Hi.")
        assertEquals(listOf(CallUiState.Line("assistant", "Hi.")), h.history.current.value?.lines)
    }

    @Test
    fun linesForAnotherCallAreIgnored() {
        val h = Harness()
        h.history.start("a", "Home Assistant")
        h.history.addLine("b", "assistant", "Hi.")
        assertTrue(h.history.current.value!!.lines.isEmpty())
    }

    @Test
    fun endedCallMovesToTheListWithItsLength() {
        val h = Harness()
        h.history.start("a", "Home Assistant")
        h.time += 41_000
        h.history.end("a")
        assertNull(h.history.current.value)
        assertEquals(41_000L, h.history.records.value.single().durationMillis)
    }

    @Test
    fun newestCallIsFirst() {
        val h = Harness()
        listOf("a", "b").forEach {
            h.history.start(it, "Home Assistant")
            h.history.end(it)
        }
        assertEquals(listOf("b", "a"), h.history.records.value.map { it.id })
    }

    @Test
    fun startingACallEndsTheOneBefore() {
        val h = Harness()
        h.history.start("a", "Home Assistant")
        h.history.start("b", "Home Assistant")
        assertEquals(listOf("a"), h.history.records.value.map { it.id })
    }

    @Test
    fun recordFindsCurrentAndPastCalls() {
        val h = Harness()
        h.history.start("a", "Home Assistant")
        h.history.end("a")
        h.history.start("b", "Home Assistant")
        assertEquals("a", h.history.record("a")?.id)
        assertEquals("b", h.history.record("b")?.id)
    }

    @Test
    fun deleteRemovesOneCall() {
        val h = Harness()
        listOf("a", "b").forEach {
            h.history.start(it, "Home Assistant")
            h.history.end(it)
        }
        h.history.delete("a")
        assertEquals(listOf("b"), h.history.records.value.map { it.id })
    }

    @Test
    fun clearKeepsTheCallInProgress() {
        val h = Harness()
        h.history.start("a", "Home Assistant")
        h.history.end("a")
        h.history.start("b", "Home Assistant")
        h.history.clear()
        assertTrue(h.history.records.value.isEmpty())
        assertEquals("b", h.history.current.value?.id)
    }
}
