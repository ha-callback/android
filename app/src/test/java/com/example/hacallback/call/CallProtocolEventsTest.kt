package com.example.hacallback.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Transcript, the end of the call, and messages the app doesn't know. */
class CallProtocolEventsTest {
    @Test
    fun transcriptIsPassedOn() {
        val call = FakeCall()
        call.receive("""{"type":"transcript","role":"assistant","text":"Lights are off."}""")
        assertEquals(listOf("assistant" to "Lights are off."), call.transcript)
    }

    @Test
    fun hangupEndsTheCall() {
        val call = FakeCall()
        call.receive("""{"type":"hangup","reason":"done"}""")
        assertEquals(listOf(true to false), call.ends)
    }

    @Test
    fun cancelByAnotherPhoneSaysSo() {
        val call = FakeCall()
        call.receive("""{"type":"cancel","reason":"answered_elsewhere"}""")
        assertEquals(listOf(false to true), call.ends)
    }

    @Test
    fun cancelForAnotherReasonIsMissed() {
        val call = FakeCall()
        call.receive("""{"type":"cancel","reason":"timeout"}""")
        assertEquals(listOf(false to false), call.ends)
    }

    @Test
    fun unknownMessageIsLogged() {
        val call = FakeCall()
        call.receive("""{"type":"something_new"}""")
        assertTrue(call.logs.contains("unknown message: something_new"))
    }

    @Test
    fun malformedMessageIsIgnored() {
        val call = FakeCall()
        call.receive("not json")
        assertTrue(call.sent.isEmpty() && call.logs.isEmpty())
    }
}
