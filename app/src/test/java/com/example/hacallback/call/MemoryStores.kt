package com.example.hacallback.call

/** The history's store, in memory. [saves] counts writes. */
class MemoryHistoryStore(var saved: List<CallRecord> = emptyList()) : CallHistoryStore {
    var saves = 0

    override fun load() = saved

    override fun save(records: List<CallRecord>) {
        saved = records
        saves++
    }
}

/** Line audio in memory, "encoded" as the PCM itself. */
class MemoryAudioStore : CallAudioStore {
    val files = mutableMapOf<String, ByteArray>()

    override fun save(audio: RecordedAudio, lineId: String): Int? =
        audio.pcm.also { files[lineId] = it }.size

    override fun load(lineId: String) = files[lineId]

    override fun delete(lineIds: Collection<String>) {
        lineIds.forEach { files.remove(it) }
    }

    override fun deleteAll() = files.clear()
}

class MemorySettings(
    override var savesCallAudio: Boolean = true,
    override var showsCallsInCallLog: Boolean = true,
) : CallSettings

/** [bytes] of 16 kHz mono audio. */
fun clip(bytes: Int, rate: Int = 16000) = RecordedAudio(rate, 1).apply { append(ByteArray(bytes) { 1 }) }
