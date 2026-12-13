package com.example.hacallback.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the microphone goes to Home Assistant, and the listen tone. */
class CallProtocolMicrophoneTest {
    @Test
    fun microphoneIsQuietBeforeListen() {
        assertFalse(FakeCall().protocol.shouldSendMicrophone(muted = false))
    }

    @Test
    fun microphoneStreamsWhileListening() {
        val call = FakeCall()
        call.receive("""{"type":"listen"}""")
        assertTrue(call.protocol.shouldSendMicrophone(muted = false))
    }

    @Test
    fun microphoneStopsAtStopListening() {
        val call = FakeCall()
        call.receive("""{"type":"listen"}""")
        call.receive("""{"type":"stop_listening"}""")
        assertFalse(call.protocol.shouldSendMicrophone(muted = false))
    }

    @Test
    fun mutedMicrophoneSendsNothing() {
        val call = FakeCall()
        call.receive("""{"type":"listen"}""")
        assertFalse(call.protocol.shouldSendMicrophone(muted = true))
    }

    @Test
    fun streamMicSendsOutsideListening() {
        val call = FakeCall()
        call.receive("""{"type":"stream_mic","enabled":true}""")
        assertTrue(call.protocol.shouldSendMicrophone(muted = false))
    }

    @Test
    fun streamMicCanBeTurnedOff() {
        val call = FakeCall()
        call.receive("""{"type":"stream_mic","enabled":true}""")
        call.receive("""{"type":"stream_mic","enabled":false}""")
        assertFalse(call.protocol.shouldSendMicrophone(muted = false))
    }

    @Test
    fun listenBeepsByDefault() {
        val call = FakeCall()
        call.receive("""{"type":"listen"}""")
        assertEquals(listOf(Tone.LISTEN), call.playback.tones)
    }

    @Test
    fun listenWithoutToneDoesNotBeep() {
        val call = FakeCall()
        call.receive("""{"type":"listen","tone":false}""")
        assertTrue(call.playback.tones.isEmpty())
    }

    @Test
    fun listenVibrates() {
        val call = FakeCall()
        call.receive("""{"type":"listen"}""")
        assertEquals(1, call.playback.buzzes)
    }

    @Test
    fun listenWithoutToneDoesNotVibrate() {
        val call = FakeCall()
        call.receive("""{"type":"listen","tone":false}""")
        assertEquals(0, call.playback.buzzes)
    }

    @Test
    fun listenBeepIsNotReportedPlayed() {
        val call = FakeCall()
        call.receive("""{"type":"listen"}""")
        assertTrue(call.played.isEmpty())
    }

    @Test
    fun microphoneLevelIsLoggedEveryTwoSeconds() {
        val call = FakeCall()
        call.receive("""{"type":"listen"}""")
        call.protocol.heard(pcm(CallProtocol.LEVEL_EVERY_BYTES / 2, 16384))
        assertTrue(call.logs.contains("microphone level 50%"))
    }

    @Test
    fun silentMicrophoneIsCalledOut() {
        val call = FakeCall()
        call.receive("""{"type":"listen"}""")
        call.protocol.heard(pcm(CallProtocol.LEVEL_EVERY_BYTES / 2, 0))
        assertTrue(call.logs.contains("microphone level 0% (silent)"))
    }

    @Test
    fun levelIsNotLoggedWhenNotListening() {
        val call = FakeCall()
        call.protocol.heard(pcm(CallProtocol.LEVEL_EVERY_BYTES / 2, 16384))
        assertFalse(call.logs.any { it.startsWith("microphone level") })
    }

    @Test
    fun exactSilenceIsCalledOut() {
        val call = FakeCall()
        call.receive("""{"type":"listen"}""")
        call.protocol.heard(pcm(CallProtocol.LEVEL_EVERY_BYTES / 4, 16384))
        call.protocol.heard(pcm(CallProtocol.LEVEL_EVERY_BYTES / 4, 0))
        assertTrue(call.logs.contains("microphone level 50%, 50% exact silence"))
    }

    @Test
    fun aFewZeroSamplesAreNotCalledOut() {
        val call = FakeCall()
        call.receive("""{"type":"listen"}""")
        call.protocol.heard(pcm(CallProtocol.LEVEL_EVERY_BYTES / 2 - 100, 16384))
        call.protocol.heard(pcm(100, 0))
        assertTrue(call.logs.contains("microphone level 50%"))
    }
}
