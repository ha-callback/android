package com.example.hacallback.debug

import java.util.Date
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DebugLogBufferTest {
    private val epoch = Date(0)

    private fun buffer(maxLines: Int = 3000) = DebugLogBuffer(maxLines, now = { epoch })

    @Test
    fun lineHasTimeAndCategory() {
        val line = buffer().add("call", "socket open")
        assertEquals("${DebugLogBuffer.timestamp(epoch)} [call] socket open", line)
    }

    @Test
    fun oldestLinesAreDroppedPastTheLimit() {
        val log = buffer(maxLines = 2)
        listOf("1", "2", "3").forEach { log.add("t", it) }
        assertEquals(listOf("2", "3"), log.entries().map { it.substringAfter("] ") })
    }

    @Test
    fun loadKeepsTheNewestLines() {
        val log = buffer(maxLines = 2)
        log.load(listOf("a", "b", "c"))
        assertEquals(listOf("b", "c"), log.entries())
    }

    @Test
    fun clearEmptiesTheLog() {
        val log = buffer()
        log.add("t", "x")
        log.clear()
        assertTrue(log.entries().isEmpty())
    }

    @Test
    fun exportStartsWithTheSortedHeader() {
        val log = buffer()
        log.add("t", "x")
        val lines = log.export(mapOf("Server" to "ha.local", "App" to "0.1.0")).lines()
        assertEquals("Callback debug log", lines[0])
        assertEquals(listOf("App: 0.1.0", "Server: ha.local"), lines.subList(2, 4))
        assertTrue(lines[5].endsWith("[t] x"))
    }
}
