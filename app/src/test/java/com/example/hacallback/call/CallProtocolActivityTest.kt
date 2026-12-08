package com.example.hacallback.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Listening, speaking or neither, for the call screen (as on iOS). */
class CallProtocolActivityTest {
    @Test
    fun idleAtFirst() {
        val call = FakeCall()
        assertTrue(call.activities.isEmpty())
    }

    @Test
    fun listenMeansListening() {
        val call = FakeCall()
        call.receive("""{"type":"listen"}""")
        assertEquals(AssistantActivity.LISTENING, call.activity)
    }

    @Test
    fun stopListeningMeansIdle() {
        val call = FakeCall()
        call.receive("""{"type":"listen"}""")
        call.receive("""{"type":"stop_listening"}""")
        assertEquals(AssistantActivity.IDLE, call.activity)
    }

    @Test
    fun clipMeansSpeaking() {
        val call = FakeCall()
        call.receive("""{"type":"audio_start","id":1}""")
        assertEquals(AssistantActivity.SPEAKING, call.activity)
    }

    @Test
    fun speakingUntilTheClipHasBeenHeard() {
        val call = FakeCall()
        call.receive("""{"type":"audio_start","id":1}""")
        call.receive("""{"type":"audio_end","id":1}""")
        assertEquals(AssistantActivity.SPEAKING, call.activity)
    }

    @Test
    fun idleOnceTheClipHasBeenHeard() {
        val call = FakeCall()
        call.receive("""{"type":"audio_start","id":1}""")
        call.receive("""{"type":"audio_end","id":1}""")
        call.playback.streams.single().finish()
        assertEquals(AssistantActivity.IDLE, call.activity)
    }

    @Test
    fun speakingWinsOverListening() {
        val call = FakeCall()
        call.receive("""{"type":"listen"}""")
        call.receive("""{"type":"audio_start","id":1}""")
        assertEquals(AssistantActivity.SPEAKING, call.activity)
    }

    @Test
    fun listeningAgainOnceTheClipHasBeenHeard() {
        val call = FakeCall()
        call.receive("""{"type":"listen"}""")
        call.receive("""{"type":"audio_start","id":1}""")
        call.receive("""{"type":"audio_end","id":1}""")
        call.playback.streams.single().finish()
        assertEquals(AssistantActivity.LISTENING, call.activity)
    }

    @Test
    fun stopPlaybackEndsSpeaking() {
        val call = FakeCall()
        call.receive("""{"type":"audio_start","id":1}""")
        call.receive("""{"type":"audio_start","id":2}""")
        call.receive("""{"type":"stop_playback"}""")
        assertEquals(AssistantActivity.IDLE, call.activity)
    }

    @Test
    fun mediaMeansSpeaking() {
        val call = FakeCall()
        call.receive("""{"type":"play_url","id":4,"url":"/api/tts_proxy/x.mp3"}""")
        assertEquals(AssistantActivity.SPEAKING, call.activity)
    }

    @Test
    fun idleOnceTheMediaHasPlayed() {
        val call = FakeCall()
        call.receive("""{"type":"play_url","id":4,"url":"/api/tts_proxy/x.mp3"}""")
        call.protocol.urlPlayed(4)
        assertEquals(AssistantActivity.IDLE, call.activity)
    }

    @Test
    fun mediaPlayedIsReported() {
        val call = FakeCall()
        call.receive("""{"type":"play_url","id":4,"url":"/api/tts_proxy/x.mp3"}""")
        call.protocol.urlPlayed(4)
        assertEquals(listOf(4), call.played)
    }

    @Test
    fun toneIsNotSpeaking() {
        val call = FakeCall()
        call.receive("""{"type":"tone","id":2,"name":"preannounce"}""")
        assertTrue(call.activities.isEmpty())
    }

    @Test
    fun unchangedActivityIsNotReportedAgain() {
        val call = FakeCall()
        call.receive("""{"type":"listen"}""")
        call.receive("""{"type":"listen"}""")
        assertEquals(listOf(AssistantActivity.LISTENING), call.activities)
    }
}
