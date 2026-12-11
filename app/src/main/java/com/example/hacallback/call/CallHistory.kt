package com.example.hacallback.call

import java.util.UUID
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** One call with Home Assistant: who, when, and what was said. */
data class CallRecord(
    val id: String,
    val caller: String,
    val startedAt: Long,
    val endedAt: Long? = null,
    val lines: List<Line> = emptyList(),
    /** How the call started and which assistant answered, if Home Assistant said. */
    val info: CallInfo? = null,
    /** This phone called Home Assistant; null for calls saved before this was kept. */
    val outgoing: Boolean? = null,
) {
    /** A line of the call. [audioBytes]: saved audio (sealed AAC), or null if none. */
    data class Line(
        val role: String,
        val text: String,
        val id: String = UUID.randomUUID().toString(),
        val audioBytes: Int? = null,
    )

    val durationMillis: Long? get() = endedAt?.let { it - startedAt }

    /** This phone placed the call. Older calls go by what Home Assistant said started it. */
    val isOutgoing: Boolean get() = outgoing ?: (info?.trigger == "app")

    /** Saved audio for the whole call, in bytes. */
    val audioBytes: Int get() = lines.sumOf { it.audioBytes ?: 0 }
    val linesWithAudio: Int get() = lines.count { it.audioBytes != null }

    /** Whether the user said anything; calls where they didn't aren't kept. */
    val userSpoke: Boolean get() = lines.any { it.role == "user" && it.text.isNotBlank() }

    companion object
}

/** Sent by Home Assistant when a call connects (`call_info`), as on iOS. */
/** How a call is named while it rings: "Sunny Villa · Question". */
object CallDisplay {
    fun name(caller: String, subject: String?): String = if (subject.isNullOrEmpty()) caller else "$caller · $subject"
}

data class CallInfo(
    /** The action that placed the call, e.g. "callback.ask_question", "test_call" or "app" (this phone called). */
    val trigger: String,
    val assistant: Assistant? = null,
    /** The home's name (integration 0.17+). */
    val home: String? = null,
    /** What the call is about, e.g. "Question" (integration 0.17+; not for calls from this phone). */
    val subject: String? = null,
) {
    data class Assistant(
        val name: String,
        val language: String? = null,
        val conversationAgent: String? = null,
        val speechToText: String? = null,
        val textToSpeech: String? = null,
    )

    /** The trigger in plain words. */
    val triggerDescription: String
        get() = when (trigger) {
            "app" -> "You called"
            "test_call" -> "Test call"
            "callback.announce", "assist_satellite.announce" -> "Announcement"
            "callback.ask_question", "assist_satellite.ask_question" -> "Question"
            "callback.start_conversation", "assist_satellite.start_conversation" -> "Conversation"
            else -> "Other"
        }

    companion object
}

/**
 * The Calls tab: the call in progress and past calls, newest first, kept
 * encrypted on this phone ([store]). With "Save call audio" on, each line's
 * audio is kept too ([audio]), sealed with the same key, once the call ends.
 * [background] runs file work in order, off the main thread.
 */
class CallHistory(
    private val store: CallHistoryStore,
    private val audio: CallAudioStore,
    private val settings: CallSettings,
    private val now: () -> Long = System::currentTimeMillis,
    private val background: (() -> Unit) -> Unit = Executors.newSingleThreadExecutor().let { e -> { task -> e.execute(task) } },
) {
    private val _current = MutableStateFlow<CallRecord?>(null)
    val current: StateFlow<CallRecord?> = _current
    private val _records = MutableStateFlow<List<CallRecord>>(emptyList())
    val records: StateFlow<List<CallRecord>> = _records

    /** Audio paired with lines of the call in progress, by line index. */
    private val currentAudio = mutableMapOf<Int, RecordedAudio>()

    init {
        background {
            val saved = store.load()
            // Calls that ended while loading go first.
            _records.update { (it + saved).take(LIMIT) }
        }
    }

    fun start(id: String, caller: String, outgoing: Boolean = false) {
        _current.value?.let { end(it.id) }
        synchronized(currentAudio) { currentAudio.clear() }
        _current.value = CallRecord(id, caller, startedAt = now(), outgoing = outgoing)
    }

    fun addLine(id: String, role: String, text: String) {
        _current.update { if (it?.id == id) it.copy(lines = it.lines + CallRecord.Line(role, text)) else it }
    }

    /** How call [id] started and which assistant answered. */
    fun setInfo(id: String, info: CallInfo) {
        _current.update { if (it?.id == id) it.copy(info = info) else it }
    }

    /** Audio for line [index] of call [id], from the call session. */
    fun addAudio(id: String, index: Int, clip: RecordedAudio) {
        if (_current.value?.id != id) return
        synchronized(currentAudio) { currentAudio[index] = clip }
    }

    /**
     * The call is over; it moves to the top of the list and is saved. A call
     * where the user said nothing is forgotten instead (nothing to look back on).
     */
    fun end(id: String) {
        val call = _current.value?.takeIf { it.id == id } ?: return
        _current.value = null
        val heard = synchronized(currentAudio) { currentAudio.toMap().also { currentAudio.clear() } }
        if (!call.userSpoke) return
        val finished = call.copy(endedAt = now())
        var dropped: List<CallRecord> = emptyList()
        _records.update { list ->
            val all = listOf(finished) + list
            dropped = all.drop(LIMIT)
            all.take(LIMIT)
        }
        deleteAudio(dropped)
        save()
        if (settings.savesCallAudio) saveAudio(heard, finished)
    }

    fun record(id: String): CallRecord? = _current.value?.takeIf { it.id == id } ?: _records.value.firstOrNull { it.id == id }

    /** A line's saved audio, as .m4a bytes. Reads a file: not on the main thread. */
    fun audio(line: CallRecord.Line): ByteArray? = if (line.audioBytes == null) null else audio.load(line.id)

    /** Saved audio for all calls, in bytes. */
    val totalAudioBytes: Int get() = _records.value.sumOf { it.audioBytes }

    fun delete(id: String) {
        val removed = _records.value.filter { it.id == id }
        _records.update { list -> list.filterNot { it.id == id } }
        deleteAudio(removed)
        save()
    }

    fun clear() {
        _records.value = emptyList()
        background {
            store.save(emptyList())
            audio.deleteAll()
        }
    }

    private fun save() {
        background { store.save(_records.value) }
    }

    private fun deleteAudio(removed: List<CallRecord>) {
        val ids = removed.flatMap { call -> call.lines.filter { it.audioBytes != null }.map { it.id } }
        if (ids.isNotEmpty()) background { audio.delete(ids) }
    }

    /** Encode and seal the call's audio, then note which lines have it. */
    private fun saveAudio(heard: Map<Int, RecordedAudio>, call: CallRecord) {
        val clips = heard.mapNotNull { (index, clip) -> call.lines.getOrNull(index)?.let { it.id to clip } }
        if (clips.isEmpty()) return
        background {
            val saved = clips.mapNotNull { (lineId, clip) -> audio.save(clip, lineId)?.let { lineId to it } }.toMap()
            var kept = false
            _records.update { list ->
                list.map { record ->
                    if (record.id != call.id) return@map record
                    kept = true
                    record.copy(lines = record.lines.map { line -> saved[line.id]?.let { line.copy(audioBytes = it) } ?: line })
                }
            }
            if (kept) store.save(_records.value) else audio.delete(saved.keys) // deleted meanwhile
        }
    }

    companion object {
        const val LIMIT = 100
    }
}

/** The user's choices about calls, kept in the app's preferences. */
interface CallSettings {
    /** Keep each call's audio. On by default; switching it off stops saving. */
    var savesCallAudio: Boolean
    /** Ask for calls with Home Assistant to show in the Phone app's call log. */
    var showsCallsInCallLog: Boolean
}
