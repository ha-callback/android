package com.example.hacallback.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Spotting microphone audio Android dropped. */
class MicrophoneGapsTest {
    private var now = 0L
    private val gaps = MicrophoneGaps(bytesPerSecond = 32000, clock = { now })

    /** A 20 ms read that arrives [afterMs] after the last one. */
    private fun read(afterMs: Long = 20): Long? {
        now += afterMs
        return gaps.read(640)
    }

    @Test
    fun readsInStepWithTheClockReportNothing() {
        read()
        val reports = (1..100).mapNotNull { read() }
        assertEquals(emptyList<Long>(), reports)
    }

    @Test
    fun fallingBehindIsReported() {
        read()
        read()
        assertEquals(100L, read(afterMs = 120))
    }

    @Test
    fun startUpDelayIsNotAGap() {
        now = 5000
        assertNull(gaps.read(640))
    }

    @Test
    fun aSmallDelayIsNotReported() {
        read()
        assertNull(read(afterMs = 80))
    }

    @Test
    fun aGapIsReportedOnce() {
        read()
        read(afterMs = 120)
        assertNull(read())
    }

    @Test
    fun theTotalIsReportedAfterAnotherGap() {
        read()
        read(afterMs = 120)
        assertEquals(200L, read(afterMs = 120))
    }
}
