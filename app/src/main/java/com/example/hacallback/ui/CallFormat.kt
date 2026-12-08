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
}
