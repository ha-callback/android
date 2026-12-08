package com.example.hacallback.call

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The debug log gets the length of what was said, not the words. */
class CallProtocolLoggingTest {
    @Test
    fun transcriptIsLoggedAsItsLength() {
        val call = FakeCall()
        call.receive("""{"type":"transcript","role":"user","text":"How are you?"}""")
        assertTrue(call.logs.contains("transcript user: 12 characters"))
    }

    @Test
    fun transcriptWordsAreNotLogged() {
        val call = FakeCall()
        call.receive("""{"type":"transcript","role":"user","text":"How are you?"}""")
        assertFalse(call.logs.any { "How are you?" in it })
    }
}
