package com.example.hacallback.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which line is being read out and how far through it (as on iOS). */
class CallProtocolSpeechTest {
    /** A second of 16 kHz 16-bit mono. */
    private val oneSecond = ByteArray(32_000)

    private fun FakeCall.startClip(id: Int) = receive("""{"type":"audio_start","id":$id,"rate":16000,"channels":1}""")

    @Test
    fun noProgressUntilTheClipsAudioArrives() {
        val call = FakeCall()
        call.startClip(1)
        assertNull(call.speech)
    }

    @Test
    fun firstAudioStartsTheClock() {
        val call = FakeCall()
        call.startClip(1)
        call.now = 500
        call.protocol.handle(oneSecond)
        assertEquals(500L, call.speech?.startedAt)
    }

    @Test
    fun secondsCountTheAudioReceived() {
        val call = FakeCall()
        call.startClip(1)
        call.protocol.handle(oneSecond)
        call.protocol.handle(oneSecond)
        assertEquals(2.0, call.speech!!.seconds, 0.001)
    }

    @Test
    fun audioEndMarksTheClipComplete() {
        val call = FakeCall()
        call.startClip(1)
        call.receive("""{"type":"audio_end","id":1}""")
        assertTrue(call.speech!!.complete)
    }

    @Test
    fun lineArrivingDuringTheClipIsTheOneReadOut() {
        val call = FakeCall()
        call.receive("""{"type":"transcript","role":"user","text":"Hello"}""")
        call.startClip(1)
        call.receive("""{"type":"transcript","role":"assistant","text":"Hi."}""")
        assertEquals(1, call.speech?.lineIndex)
    }

    @Test
    fun lineArrivingAfterTheClipEndedIsTheOneReadOut() {
        val call = FakeCall()
        call.startClip(1)
        call.protocol.handle(oneSecond)
        call.receive("""{"type":"audio_end","id":1}""")
        call.receive("""{"type":"transcript","role":"assistant","text":"Hi."}""")
        assertEquals(0, call.speech?.lineIndex)
    }

    @Test
    fun nothingIsReadOutOnceTheClipHasBeenHeard() {
        val call = FakeCall()
        call.startClip(1)
        call.receive("""{"type":"audio_end","id":1}""")
        call.playback.streams.single().finish()
        assertNull(call.speech)
    }

    @Test
    fun nextClipStartsItsClockWhenTheFirstHasBeenHeard() {
        val call = FakeCall()
        call.startClip(1)
        call.protocol.handle(oneSecond)
        call.receive("""{"type":"audio_end","id":1}""")
        call.startClip(2)
        call.protocol.handle(oneSecond)
        call.receive("""{"type":"audio_end","id":2}""")
        call.now = 1200
        call.playback.streams.first().finish()
        assertEquals(1200L, call.speech?.startedAt)
    }

    @Test
    fun stopPlaybackClearsProgress() {
        val call = FakeCall()
        call.startClip(1)
        call.receive("""{"type":"stop_playback"}""")
        assertNull(call.speech)
    }

    @Test
    fun progressIsTheShareOfTheClipPlayed() {
        assertEquals(0.5f, SpeechProgress(0, 1000, 2.0, complete = true).fraction(now = 2000), 0.001f)
    }

    @Test
    fun progressStopsShortWhileTheClipIsStillArriving() {
        assertEquals(0.95f, SpeechProgress(0, 0, 1.0, complete = false).fraction(now = 5000), 0.001f)
    }

    @Test
    fun progressEndsAtOneOnceComplete() {
        assertEquals(1f, SpeechProgress(0, 0, 1.0, complete = true).fraction(now = 5000), 0.001f)
    }

    @Test
    fun progressIsZeroBeforeAudioArrives() {
        assertEquals(0f, SpeechProgress(0, null, 0.0, complete = false).fraction(now = 5000), 0.001f)
    }

    @Test
    fun toneHasNoProgress() {
        val call = FakeCall()
        call.receive("""{"type":"tone","id":2,"name":"preannounce"}""")
        assertFalse(call.speeches.any { it != null })
    }
}
