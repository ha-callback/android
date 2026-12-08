package com.example.hacallback.debug

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * The lines of the debug log, newest last, at most [maxLines]. Plain Kotlin
 * so it can be unit tested; [DebugLog] adds logcat and the file.
 */
class DebugLogBuffer(private val maxLines: Int = 3000, private val now: () -> Date = ::Date) {
    private val lines = ArrayDeque<String>()

    @Synchronized
    fun add(category: String, message: String): String {
        val line = "${timestamp(now())} [$category] $message"
        lines.addLast(line)
        while (lines.size > maxLines) lines.removeFirst()
        return line
    }

    @Synchronized
    fun load(saved: List<String>) {
        lines.clear()
        saved.takeLast(maxLines).forEach(lines::addLast)
    }

    @Synchronized
    fun entries(): List<String> = lines.toList()

    @Synchronized
    fun clear() = lines.clear()

    /** The text to share: a short header, then every line. */
    fun export(header: Map<String, String>): String {
        val head = listOf("Callback debug log", "Exported: ${timestamp(now())}") +
            header.toSortedMap().map { (k, v) -> "$k: $v" }
        return (head + "" + entries()).joinToString("\n") + "\n"
    }

    companion object {
        fun timestamp(date: Date): String =
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(date)
    }
}

/**
 * A rolling debug log for troubleshooting calls, push and sign-in, like the
 * iOS app's. Lines go to logcat (tag "Callback") and to a small file, so
 * lines written while a call woke the app are kept. Never log tokens or
 * passwords here: people share this file.
 */
object DebugLog {
    private const val TAG = "Callback"
    private val buffer = DebugLogBuffer()
    private val writer = Executors.newSingleThreadExecutor()
    private var file: File? = null

    /** Off until [init]. */
    var fullLogging = FullLogging(load = { 0 }, save = {})
        private set

    fun init(context: Context) {
        val prefs = context.getSharedPreferences("debug", Context.MODE_PRIVATE)
        fullLogging = FullLogging(
            load = { prefs.getLong("full_logging_until", 0) },
            save = { prefs.edit().putLong("full_logging_until", it).apply() },
        )
        val f = File(context.filesDir, "callback-debug.log")
        file = f
        writer.execute { if (f.exists()) buffer.load(f.readLines()) }
    }

    fun log(category: String, message: String, error: Throwable? = null) {
        val text = if (error != null) "$message: ${error.message ?: error}" else message
        if (error != null) Log.w(TAG, "[$category] $message", error) else Log.i(TAG, "[$category] $text")
        buffer.add(category, text)
        save()
    }

    val entries: List<String> get() = buffer.entries()

    fun clear() {
        buffer.clear()
        save()
    }

    fun export(header: Map<String, String>) = buffer.export(header)

    private fun save() {
        val f = file ?: return
        writer.execute { runCatching { f.writeText(buffer.entries().joinToString("\n") + "\n") } }
    }
}
