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

    /** The call screen's timer, as on iOS: "0:07", "12:34", "75:02". */
    fun elapsed(millis: Long): String {
        val seconds = maxOf(0, millis / 1000)
        return "%d:%02d".format(seconds / 60, seconds % 60)
    }

    /** The audio card on a call, as on iOS: this call's saved audio and all calls'. */
    fun savedAudio(lines: Int, bytes: Int, totalBytes: Int, live: Boolean): String = when {
        live -> "Audio is saved when the call ends, if \"Save call audio\" is on."
        lines == 0 -> "No audio saved for this call."
        else -> "Audio saved for ${if (lines == 1) "1 line" else "$lines lines"}: ${size(bytes)}. " +
            "All calls: ${size(totalBytes)}. Tap a line to play it."
    }

    /** e.g. "800 bytes", "120 KB", "4.2 MB". */
    fun size(bytes: Int): String = when {
        bytes < 1000 -> "$bytes bytes"
        bytes < 1_000_000 -> "${(bytes + 500) / 1000} KB"
        else -> String.format(java.util.Locale.ROOT, "%.1f MB", bytes / 1_000_000.0)
    }
}
