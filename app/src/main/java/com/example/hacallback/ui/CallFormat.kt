package com.example.hacallback.ui

/** How calls read in the Calls tab. */
object CallFormat {
    /** e.g. "41 s", "2 min 5 s", "1 h 3 min". */
    fun duration(millis: Long): String {
        val total = (millis + 500) / 1000
        val h = total / 3600
        val m = total % 3600 / 60
        val s = total % 60
        return when {
            h > 0 -> listOfNotNull("$h h", "$m min".takeIf { m > 0 }).joinToString(" ")
            m > 0 -> listOfNotNull("$m min", "$s s".takeIf { s > 0 }).joinToString(" ")
            else -> "$s s"
        }
    }

    /** e.g. "Audio saved for 3 lines · 120 KB". */
    fun savedAudio(lines: Int, bytes: Int): String =
        "Audio saved for $lines ${if (lines == 1) "line" else "lines"} · ${size(bytes)}"

    /** e.g. "800 bytes", "120 KB", "4.2 MB". */
    fun size(bytes: Int): String = when {
        bytes < 1000 -> "$bytes bytes"
        bytes < 1_000_000 -> "${(bytes + 500) / 1000} KB"
        else -> String.format(java.util.Locale.ROOT, "%.1f MB", bytes / 1_000_000.0)
    }
}
