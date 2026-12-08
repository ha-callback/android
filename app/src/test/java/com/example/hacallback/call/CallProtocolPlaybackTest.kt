package com.example.hacallback.call

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Streamed clips, tones and barge-in. */
class CallProtocolPlaybackTest {
    @Test
    fun clipStartsPlayingAtAudioStart() {
        val call = FakeCall()
        call.receive("""{"type":"audio_start","id":1,"rate":22050,"channels":1}""")
        assertEquals(22050, call.playback.streams.single().rate)
    }

    @Test
    fun audioGoesToTheClipAsItArrives() {
        val call = FakeCall()
        call.receive("""{"type":"audio_start","id":1}""")
        call.protocol.handle(byteArrayOf(1, 2))
        call.protocol.handle(byteArrayOf(3, 4))
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), call.playback.streams.single().audio.reduce { a, b -> a + b })
    }

    @Test
    fun playedIsSentOnceTheClipHasBeenHeard() {
        val call = FakeCall()
        call.receive("""{"type":"audio_start","id":7}""")
        call.receive("""{"type":"audio_end","id":7}""")
        assertTrue(call.played.isEmpty())
        call.playback.streams.single().finish()
        assertEquals(listOf(7), call.played)
    }

    @Test
    fun audioEndWithoutStartIsPlayedAtOnce() {
        val call = FakeCall()
        call.receive("""{"type":"audio_end","id":3}""")
        assertEquals(listOf(3), call.played)
    }

    @Test
    fun toneIsPlayedThenReported() {
        val call = FakeCall()
        call.receive("""{"type":"tone","id":2,"name":"preannounce"}""")
        assertEquals(listOf(Tone.PREANNOUNCE), call.playback.tones)
        assertEquals(listOf(2), call.played)
    }

    @Test
    fun stopPlaybackStopsTheAudio() {
        val call = FakeCall()
        call.receive("""{"type":"audio_start","id":1}""")
        call.receive("""{"type":"stop_playback"}""")
        assertEquals(1, call.playback.stops)
    }

    @Test
    fun audioAfterStopPlaybackIsDropped() {
        val call = FakeCall()
        call.receive("""{"type":"audio_start","id":1}""")
        call.receive("""{"type":"stop_playback"}""")
        call.protocol.handle(byteArrayOf(1, 2))
        assertTrue(call.playback.streams.single().audio.isEmpty())
    }

    @Test
    fun lateAudioEndAfterStopIsAcknowledgedOnce() {
        val call = FakeCall()
        call.receive("""{"type":"audio_start","id":1}""")
        call.receive("""{"type":"stop_playback"}""")
        call.receive("""{"type":"audio_end","id":1}""")
        // Home Assistant already counts it as finished; the late audio_end is acknowledged once.
        assertEquals(listOf(1), call.played)
    }

    @Test
    fun playUrlIsHandedToTheSession() {
        val call = FakeCall()
        call.receive("""{"type":"play_url","id":4,"url":"/api/tts_proxy/x.mp3"}""")
        assertEquals(listOf("/api/tts_proxy/x.mp3" to 4), call.urls)
    }
}
