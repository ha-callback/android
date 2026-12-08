package com.example.hacallback.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class CallFormatTest {
    @Test
    fun secondsOnly() = assertEquals("41 s", CallFormat.duration(41_000))

    @Test
    fun roundsToTheNearestSecond() = assertEquals("2 s", CallFormat.duration(1_600))

    @Test
    fun minutesAndSeconds() = assertEquals("2 min 5 s", CallFormat.duration(125_000))

    @Test
    fun wholeMinutesLeaveOutSeconds() = assertEquals("3 min", CallFormat.duration(180_000))

    @Test
    fun hoursAndMinutes() = assertEquals("1 h 3 min", CallFormat.duration(3_780_000))
}
