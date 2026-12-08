package com.example.hacallback.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `call_info`: how the call started and which assistant answers (as on iOS). */
class CallProtocolCallInfoTest {
    @Test
    fun readsTheTrigger() {
        val call = FakeCall()
        call.receive("""{"type":"call_info","trigger":"test_call"}""")
        assertEquals("test_call", call.infos.single().trigger)
    }

    @Test
    fun readsTheAssistant() {
        val call = FakeCall()
        call.receive(
            """{"type":"call_info","trigger":"app","assistant":{"name":"Home","language":"en",""" +
                """"conversation_agent":"Claude","speech_to_text":"Whisper","text_to_speech":"Piper"}}""",
        )
        assertEquals(CallInfo.Assistant("Home", "en", "Claude", "Whisper", "Piper"), call.infos.single().assistant)
    }

    @Test
    fun assistantWithoutANameIsLeftOut() {
        val call = FakeCall()
        call.receive("""{"type":"call_info","trigger":"app","assistant":{"language":"en"}}""")
        assertNull(call.infos.single().assistant)
    }

    @Test
    fun missingDetailsAreLeftOut() {
        val call = FakeCall()
        call.receive("""{"type":"call_info","trigger":"app","assistant":{"name":"Home","language":null}}""")
        assertEquals(CallInfo.Assistant("Home"), call.infos.single().assistant)
    }

    @Test
    fun withoutATriggerItIsIgnored() {
        val call = FakeCall()
        call.receive("""{"type":"call_info"}""")
        assertTrue(call.infos.isEmpty())
    }

    @Test
    fun triggerInPlainWords() = assertEquals("Question", CallInfo("callback.ask_question").triggerDescription)

    @Test
    fun thisPhoneCallingSaysYouCalled() = assertEquals("You called", CallInfo("app").triggerDescription)

    @Test
    fun unknownTriggerIsOther() = assertEquals("Other", CallInfo("something_new").triggerDescription)
}
