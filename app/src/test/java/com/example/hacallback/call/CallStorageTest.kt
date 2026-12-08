package com.example.hacallback.call

import java.io.File
import java.nio.file.Files
import javax.crypto.KeyGenerator
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun newSealer() = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().let { key -> AesGcmSealer { key } }

private fun tempDir(): File = Files.createTempDirectory("callback-test").toFile().apply { deleteOnExit() }

private fun ByteArray.contains(text: String): Boolean = String(this, Charsets.ISO_8859_1).contains(text)

class AesGcmSealerTest {
    @Test
    fun opensWhatItSealed() {
        val sealer = newSealer()
        assertArrayEquals("hello".toByteArray(), sealer.open(sealer.seal("hello".toByteArray())))
    }

    @Test
    fun sealedBytesDontContainThePlainText() {
        assertFalse(newSealer().seal("the living room AC".toByteArray()).contains("living room"))
    }

    @Test
    fun sealingTwiceGivesDifferentBytes() {
        val sealer = newSealer()
        assertFalse(sealer.seal(ByteArray(16)).contentEquals(sealer.seal(ByteArray(16))))
    }

    @Test
    fun anotherKeyCantOpenIt() {
        assertNull(newSealer().open(newSealer().seal("hello".toByteArray())))
    }

    @Test
    fun tamperedBytesDontOpen() {
        val sealer = newSealer()
        val sealed = sealer.seal("hello".toByteArray())
        sealed[sealed.size - 1] = (sealed.last() + 1).toByte()
        assertNull(sealer.open(sealed))
    }

    @Test
    fun tooShortDoesntOpen() {
        assertNull(newSealer().open(ByteArray(10)))
    }
}

class FileCallHistoryStoreTest {
    private val record = CallRecord(
        "a", "Home Assistant", startedAt = 1_000, endedAt = 42_000,
        lines = listOf(
            CallRecord.Line("assistant", "Should I turn off the living room AC?", id = "l1", audioBytes = 1234),
            CallRecord.Line("user", "Yes.", id = "l2"),
        ),
    )

    @Test
    fun loadsWhatWasSaved() {
        val file = File(tempDir(), "history.sealed")
        val sealer = newSealer()
        FileCallHistoryStore(file, sealer).save(listOf(record))
        assertEquals(listOf(record), FileCallHistoryStore(file, sealer).load())
    }

    @Test
    fun keepsHowTheCallStarted() {
        val file = File(tempDir(), "history.sealed")
        val sealer = newSealer()
        val info = CallInfo(
            "callback.ask_question",
            CallInfo.Assistant("Home", language = "en", conversationAgent = "Claude", speechToText = "Whisper", textToSpeech = "Piper"),
        )
        FileCallHistoryStore(file, sealer).save(listOf(record.copy(info = info)))
        assertEquals(info, FileCallHistoryStore(file, sealer).load().single().info)
    }

    @Test
    fun keepsThatThePhoneCalled() {
        val file = File(tempDir(), "history.sealed")
        val sealer = newSealer()
        FileCallHistoryStore(file, sealer).save(listOf(record.copy(outgoing = true)))
        assertEquals(true, FileCallHistoryStore(file, sealer).load().single().outgoing)
    }

    @Test
    fun olderCallsLoadWithoutADirection() {
        val json = CallRecord.listToJson(listOf(record))
        assertEquals(null, CallRecord.listFromJson(json).single().outgoing)
    }

    @Test
    fun howTheCallStartedIsEncrypted() {
        val file = File(tempDir(), "history.sealed")
        FileCallHistoryStore(file, newSealer()).save(listOf(record.copy(info = CallInfo("callback.ask_question"))))
        assertFalse(file.readBytes().contains("ask_question"))
    }

    @Test
    fun fileIsEncrypted() {
        val file = File(tempDir(), "history.sealed")
        FileCallHistoryStore(file, newSealer()).save(listOf(record))
        assertFalse(file.readBytes().contains("living room"))
        assertFalse(file.readBytes().contains("Home Assistant"))
    }

    @Test
    fun noFileIsNoHistory() {
        assertTrue(FileCallHistoryStore(File(tempDir(), "none"), newSealer()).load().isEmpty())
    }

    @Test
    fun fileFromAnotherKeyIsNoHistory() {
        val file = File(tempDir(), "history.sealed")
        FileCallHistoryStore(file, newSealer()).save(listOf(record))
        assertTrue(FileCallHistoryStore(file, newSealer()).load().isEmpty())
    }

    @Test
    fun savingReplacesTheFile() {
        val file = File(tempDir(), "history.sealed")
        val store = FileCallHistoryStore(file, newSealer())
        store.save(listOf(record))
        store.save(emptyList())
        assertTrue(store.load().isEmpty())
    }
}

class FileCallAudioStoreTest {
    private fun store(dir: File = File(tempDir(), "audio"), sealer: Sealer = newSealer()) =
        FileCallAudioStore(dir, sealer) { it.pcm }

    private fun speech() = RecordedAudio(16000, 1).apply { append("the living room AC".toByteArray()) }

    @Test
    fun loadsWhatWasSaved() {
        val store = store()
        store.save(speech(), "l1")
        assertArrayEquals("the living room AC".toByteArray(), store.load("l1"))
    }

    @Test
    fun savedFileIsEncrypted() {
        val dir = File(tempDir(), "audio")
        store(dir).save(speech(), "l1")
        val file = dir.listFiles()!!.single()
        assertFalse(file.readBytes().contains("living room"))
    }

    @Test
    fun saveReturnsTheBytesStored() {
        val dir = File(tempDir(), "audio")
        val bytes = store(dir).save(speech(), "l1")
        assertEquals(dir.listFiles()!!.single().length().toInt(), bytes)
    }

    @Test
    fun nothingToEncodeSavesNothing() {
        val dir = File(tempDir(), "audio")
        assertNull(FileCallAudioStore(dir, newSealer()) { null }.save(speech(), "l1"))
        assertFalse(dir.exists())
    }

    @Test
    fun deleteRemovesOnlyThoseLines() {
        val store = store()
        store.save(speech(), "l1")
        store.save(speech(), "l2")
        store.delete(listOf("l1"))
        assertNull(store.load("l1"))
        assertTrue(store.load("l2") != null)
    }

    @Test
    fun deleteAllRemovesEverything() {
        val dir = File(tempDir(), "audio")
        val store = store(dir)
        store.save(speech(), "l1")
        store.deleteAll()
        assertFalse(dir.exists())
    }
}
