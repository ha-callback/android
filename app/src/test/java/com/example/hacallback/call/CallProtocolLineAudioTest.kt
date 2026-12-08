package com.example.hacallback.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pairing each transcript line with its audio, as on iOS. */
class CallProtocolLineAudioTest {
    private class Harness {
        val lines = mutableMapOf<Int, RecordedAudio>()
        val call = FakeCall(onLineAudio = { index, audio -> lines[index] = audio })

        fun clip(id: Int, bytes: Int, rate: Int = 22050) {
            call.receive("""{"type":"audio_start","id":$id,"rate":$rate,"channels":1}""")
            call.protocol.handle(ByteArray(bytes))
            call.receive("""{"type":"audio_end","id":$id}""")
        }

        fun listen(bytes: Int) {
            call.receive("""{"type":"listen","tone":false}""")
            call.protocol.heard(ByteArray(bytes))
            call.receive("""{"type":"stop_listening"}""")
        }

        fun transcript(role: String) = call.receive("""{"type":"transcript","role":"$role","text":"x"}""")
    }

    @Test
    fun clipThenTranscriptPairs() {
        val h = Harness()
        h.clip(1, 100)
        h.transcript("assistant")
        assertEquals(100, h.lines.getValue(0).size)
    }

    @Test
    fun transcriptThenClipPairs() {
        val h = Harness()
        h.transcript("assistant")
        h.clip(1, 100)
        assertEquals(100, h.lines.getValue(0).size)
    }

    @Test
    fun clipKeepsItsRate() {
        val h = Harness()
        h.clip(1, 100, rate = 24000)
        h.transcript("assistant")
        assertEquals(24000, h.lines.getValue(0).rate)
    }

    @Test
    fun listeningWindowIsTheUserLine() {
        val h = Harness()
        h.listen(640)
        h.transcript("user")
        assertEquals(640, h.lines.getValue(0).size)
        assertEquals(16000, h.lines.getValue(0).rate)
    }

    @Test
    fun linesAreCountedAcrossRoles() {
        val h = Harness()
        h.clip(1, 100)
        h.transcript("assistant")
        h.listen(640)
        h.transcript("user")
        assertEquals(setOf(0, 1), h.lines.keys)
        assertEquals(640, h.lines.getValue(1).size)
    }

    @Test
    fun windowWithNoTranscriptIsDroppedAtTheNextListen() {
        val h = Harness()
        h.listen(640)
        h.listen(320)
        h.transcript("user")
        assertEquals(320, h.lines.getValue(0).size)
    }

    @Test
    fun microphoneIsntRecordedWhenNotListening() {
        val h = Harness()
        h.call.protocol.heard(ByteArray(640))
        h.transcript("user")
        assertTrue(h.lines.isEmpty())
    }

    @Test
    fun interruptedClipKeepsWhatArrived() {
        val h = Harness()
        h.call.receive("""{"type":"audio_start","id":1,"rate":22050,"channels":1}""")
        h.call.protocol.handle(ByteArray(50))
        h.call.receive("""{"type":"stop_playback"}""")
        h.transcript("assistant")
        assertEquals(50, h.lines.getValue(0).size)
    }

    @Test
    fun emptyClipIsNotALineAudio() {
        val h = Harness()
        h.clip(1, 0)
        h.transcript("assistant")
        assertTrue(h.lines.isEmpty())
    }
}
