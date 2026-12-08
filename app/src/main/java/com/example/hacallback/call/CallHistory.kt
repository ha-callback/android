package com.example.hacallback.call

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** One call with Home Assistant: who, when, and what was said. */
data class CallRecord(
    val id: String,
    val caller: String,
    val startedAt: Long,
    val endedAt: Long? = null,
    val lines: List<CallUiState.Line> = emptyList(),
) {
    val durationMillis: Long? get() = endedAt?.let { it - startedAt }
}

/**
 * The Calls tab: the call in progress and past calls, newest first. Kept in
 * memory for now; saving it (encrypted) comes with call history in phase 5.
 */
class CallHistory(private val now: () -> Long = System::currentTimeMillis) {
    private val _current = MutableStateFlow<CallRecord?>(null)
    val current: StateFlow<CallRecord?> = _current
    private val _records = MutableStateFlow<List<CallRecord>>(emptyList())
    val records: StateFlow<List<CallRecord>> = _records

    fun start(id: String, caller: String) {
        _current.value?.let { end(it.id) }
        _current.value = CallRecord(id, caller, startedAt = now())
    }

    fun addLine(id: String, role: String, text: String) {
        _current.update { if (it?.id == id) it.copy(lines = it.lines + CallUiState.Line(role, text)) else it }
    }

    /** The call is over; it moves to the top of the list. */
    fun end(id: String) {
        val call = _current.value?.takeIf { it.id == id } ?: return
        _current.value = null
        _records.update { listOf(call.copy(endedAt = now())) + it }
    }

    fun record(id: String): CallRecord? = _current.value?.takeIf { it.id == id } ?: _records.value.firstOrNull { it.id == id }

    fun delete(id: String) = _records.update { list -> list.filterNot { it.id == id } }

    fun clear() {
        _records.value = emptyList()
    }
}
