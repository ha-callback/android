package com.example.hacallback.call

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Whether this phone placed a call (the Calls tab's incoming / outgoing icon). */
class CallDirectionTest {
    private fun history() = CallHistory(
        MemoryHistoryStore(emptyList()), MemoryAudioStore(), MemorySettings(), now = { 1_000L }, background = { it() },
    )

    private fun record(outgoing: Boolean?, trigger: String? = null) =
        CallRecord("a", "Home Assistant", startedAt = 0, info = trigger?.let { CallInfo(it) }, outgoing = outgoing)

    @Test
    fun callsAreIncomingUnlessSaid() {
        val history = history()
        history.start("a", "Home Assistant")
        assertFalse(history.current.value!!.isOutgoing)
    }

    @Test
    fun callsThisPhonePlacedAreOutgoing() {
        val history = history()
        history.start("a", "Home Assistant", outgoing = true)
        assertTrue(history.current.value!!.isOutgoing)
    }

    @Test
    fun outgoingIsKeptWhenTheCallEnds() {
        val history = history()
        history.start("a", "Home Assistant", outgoing = true)
        history.addLine("a", "user", "Hello.")
        history.end("a")
        assertTrue(history.records.value.single().isOutgoing)
    }

    @Test
    fun olderCallsThePhonePlacedAreOutgoing() {
        assertTrue(record(outgoing = null, trigger = "app").isOutgoing)
    }

    @Test
    fun olderCallsHomeAssistantPlacedAreIncoming() {
        assertFalse(record(outgoing = null, trigger = "callback.ask_question").isOutgoing)
    }

    @Test
    fun olderCallsWithoutInfoAreIncoming() {
        assertFalse(record(outgoing = null).isOutgoing)
    }

    @Test
    fun savedDirectionWinsOverTheTrigger() {
        assertFalse(record(outgoing = false, trigger = "app").isOutgoing)
    }
}
