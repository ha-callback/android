package com.example.hacallback.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallHistoryTest {
    /** A history whose clock reads [time], in milliseconds, with stores in memory. */
    private class Harness(saved: List<CallRecord> = emptyList()) {
        var time = 1_000L
        val store = MemoryHistoryStore(saved)
        val audio = MemoryAudioStore()
        val settings = MemorySettings()
        val history = CallHistory(store, audio, settings, now = { time }, background = { it() })

        /** A call [id] where the user said something, so it's kept when it ends. */
        fun talk(id: String) {
            history.start(id, "Home Assistant")
            history.addLine(id, "user", "Hello.")
        }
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
        assertEquals(listOf("assistant" to "Hi."), h.history.current.value?.lines?.map { it.role to it.text })
    }

    @Test
    fun howTheCallStartedGoesToTheCurrentCall() {
        val h = Harness()
        h.history.start("a", "Home Assistant")
        h.history.setInfo("a", CallInfo("test_call"))
        assertEquals(CallInfo("test_call"), h.history.current.value?.info)
    }

    @Test
    fun howTheCallStartedIsKeptWhenItEnds() {
        val h = Harness()
        h.talk("a")
        h.history.setInfo("a", CallInfo("test_call"))
        h.history.end("a")
        assertEquals(CallInfo("test_call"), h.history.records.value.single().info)
    }

    @Test
    fun howAnotherCallStartedIsIgnored() {
        val h = Harness()
        h.history.start("a", "Home Assistant")
        h.history.setInfo("b", CallInfo("test_call"))
        assertNull(h.history.current.value?.info)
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
        h.talk("a")
        h.time += 41_000
        h.history.end("a")
        assertNull(h.history.current.value)
        assertEquals(41_000L, h.history.records.value.single().durationMillis)
    }

    @Test
    fun newestCallIsFirst() {
        val h = Harness()
        listOf("a", "b").forEach {
            h.talk(it)
            h.history.end(it)
        }
        assertEquals(listOf("b", "a"), h.history.records.value.map { it.id })
    }

    @Test
    fun startingACallEndsTheOneBefore() {
        val h = Harness()
        h.talk("a")
        h.history.start("b", "Home Assistant")
        assertEquals(listOf("a"), h.history.records.value.map { it.id })
    }

    @Test
    fun recordFindsCurrentAndPastCalls() {
        val h = Harness()
        h.talk("a")
        h.history.end("a")
        h.history.start("b", "Home Assistant")
        assertEquals("a", h.history.record("a")?.id)
        assertEquals("b", h.history.record("b")?.id)
    }

    @Test
    fun deleteRemovesOneCall() {
        val h = Harness()
        listOf("a", "b").forEach {
            h.talk(it)
            h.history.end(it)
        }
        h.history.delete("a")
        assertEquals(listOf("b"), h.history.records.value.map { it.id })
    }

    @Test
    fun clearKeepsTheCallInProgress() {
        val h = Harness()
        h.talk("a")
        h.history.end("a")
        h.history.start("b", "Home Assistant")
        h.history.clear()
        assertTrue(h.history.records.value.isEmpty())
        assertEquals("b", h.history.current.value?.id)
    }

    @Test
    fun callWhereTheUserSaidNothingIsNotKept() {
        val h = Harness()
        h.history.start("a", "Home Assistant")
        h.history.addLine("a", "assistant", "Hi.")
        h.history.end("a")
        assertTrue(h.history.records.value.isEmpty())
    }

    @Test
    fun blankUserLinesDontCountAsSpeaking() {
        val h = Harness()
        h.history.start("a", "Home Assistant")
        h.history.addLine("a", "user", "  ")
        h.history.end("a")
        assertTrue(h.history.records.value.isEmpty())
    }

    @Test
    fun callWhereTheUserSaidNothingStillEnds() {
        val h = Harness()
        h.history.start("a", "Home Assistant")
        h.history.end("a")
        assertNull(h.history.current.value)
    }
}

class CallHistorySavingTest {
    private class Harness(saved: List<CallRecord> = emptyList(), savesAudio: Boolean = true) {
        val store = MemoryHistoryStore(saved)
        val audio = MemoryAudioStore()
        val history = CallHistory(store, audio, MemorySettings(savesCallAudio = savesAudio), background = { it() })

        /** A finished call [id]: an assistant line, with its audio if [withAudio], and the user's reply. */
        fun call(id: String, withAudio: Boolean = true) {
            history.start(id, "Home Assistant")
            history.addLine(id, "assistant", "Hi.")
            history.addLine(id, "user", "Hello.")
            if (withAudio) history.addAudio(id, 0, clip(320))
            history.end(id)
        }
    }

    @Test
    fun savedCallsAreLoaded() {
        val h = Harness(saved = listOf(CallRecord("old", "Home Assistant", startedAt = 1, endedAt = 2)))
        assertEquals(listOf("old"), h.history.records.value.map { it.id })
    }

    @Test
    fun endedCallIsSaved() {
        val h = Harness()
        h.call("a")
        assertEquals(listOf("a"), h.store.saved.map { it.id })
    }

    @Test
    fun lineAudioIsSavedWhenTheCallEnds() {
        val h = Harness()
        h.call("a")
        val line = h.history.records.value.single().lines.first()
        assertEquals(320, line.audioBytes)
        assertEquals(320, h.history.audio(line)?.size)
    }

    @Test
    fun savedRecordNotesWhichLinesHaveAudio() {
        val h = Harness()
        h.call("a")
        assertEquals(320, h.store.saved.single().lines.first().audioBytes)
    }

    @Test
    fun noAudioIsSavedWhenTheSettingIsOff() {
        val h = Harness(savesAudio = false)
        h.call("a")
        assertTrue(h.audio.files.isEmpty())
        assertNull(h.history.records.value.single().lines.first().audioBytes)
    }

    @Test
    fun audioForAnotherCallIsIgnored() {
        val h = Harness()
        h.history.start("a", "Home Assistant")
        h.history.addLine("a", "user", "Hello.")
        h.history.addAudio("b", 0, clip(320))
        h.history.end("a")
        assertTrue(h.audio.files.isEmpty())
    }

    @Test
    fun audioForAMissingLineIsIgnored() {
        val h = Harness()
        h.history.start("a", "Home Assistant")
        h.history.addLine("a", "user", "Hello.")
        h.history.addAudio("a", 3, clip(320))
        h.history.end("a")
        assertTrue(h.audio.files.isEmpty())
    }

    @Test
    fun deletingACallDeletesItsAudio() {
        val h = Harness()
        h.call("a")
        h.history.delete("a")
        assertTrue(h.audio.files.isEmpty())
        assertTrue(h.store.saved.isEmpty())
    }

    @Test
    fun clearDeletesAllAudio() {
        val h = Harness()
        h.call("a")
        h.call("b")
        h.history.clear()
        assertTrue(h.audio.files.isEmpty())
        assertTrue(h.store.saved.isEmpty())
    }

    @Test
    fun onlyTheNewestCallsAreKept() {
        val h = Harness()
        repeat(CallHistory.LIMIT + 1) { h.call("c$it", withAudio = false) }
        assertEquals(CallHistory.LIMIT, h.history.records.value.size)
        assertEquals("c${CallHistory.LIMIT}", h.history.records.value.first().id)
    }

    @Test
    fun audioOfCallsPastTheLimitIsDeleted() {
        val h = Harness()
        h.call("first")
        val firstLine = h.history.records.value.single().lines.first().id
        repeat(CallHistory.LIMIT) { h.call("c$it", withAudio = false) }
        assertNull(h.audio.files[firstLine])
    }

    @Test
    fun callWhereTheUserSaidNothingIsNotSaved() {
        val h = Harness()
        h.history.start("a", "Home Assistant")
        h.history.addLine("a", "assistant", "Hi.")
        h.history.addAudio("a", 0, clip(320))
        h.history.end("a")
        assertTrue(h.store.saved.isEmpty())
    }

    @Test
    fun audioOfACallWhereTheUserSaidNothingIsNotSaved() {
        val h = Harness()
        h.history.start("a", "Home Assistant")
        h.history.addLine("a", "assistant", "Hi.")
        h.history.addAudio("a", 0, clip(320))
        h.history.end("a")
        assertTrue(h.audio.files.isEmpty())
    }

    @Test
    fun totalAudioAddsUpAllCalls() {
        val h = Harness()
        h.call("a")
        h.call("b")
        assertEquals(640, h.history.totalAudioBytes)
    }
}
