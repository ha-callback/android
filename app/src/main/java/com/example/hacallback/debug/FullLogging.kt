package com.example.hacallback.debug

/**
 * "Full logging": normally the debug log says how long each line said on a
 * call is, not what was said, because people share the log. Turned on, it
 * logs the words too, for [DURATION_MILLIS], then turns itself off.
 * [load] and [save] keep the end time (0 when off). Plain Kotlin so it can be
 * unit tested.
 */
class FullLogging(
    private val load: () -> Long,
    private val save: (Long) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** When full logging turns off; null when it's off. */
    val until: Long? get() = load().takeIf { it > now() }

    val isOn: Boolean get() = until != null

    fun turnOn() = save(now() + DURATION_MILLIS)

    fun turnOff() = save(0)

    /** What was said, or only its length while full logging is off. */
    fun said(text: String): String = if (isOn) text else "${text.length} characters"

    companion object {
        const val DURATION_MILLIS = 30 * 60 * 1000L
    }
}
