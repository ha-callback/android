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

    @Test
    fun timerShowsMinutesAndSeconds() = assertEquals("0:07", CallFormat.elapsed(7_900))

    @Test
    fun timerKeepsCountingMinutesPastAnHour() = assertEquals("75:02", CallFormat.elapsed(4_502_000))

    @Test
    fun timerIsNeverNegative() = assertEquals("0:00", CallFormat.elapsed(-500))

    @Test
    fun smallSizesAreInBytes() = assertEquals("800 bytes", CallFormat.size(800))

    @Test
    fun sizesUnderAMegabyteAreInKilobytes() = assertEquals("42 KB", CallFormat.size(41_900))

    @Test
    fun largeSizesAreInMegabytes() = assertEquals("4.2 MB", CallFormat.size(4_200_000))

    @Test
    fun savedAudioSaysHowManyLines() = assertEquals("Audio saved for 3 lines · 42 KB", CallFormat.savedAudio(3, 42_000))

    @Test
    fun savedAudioForOneLine() = assertEquals("Audio saved for 1 line · 800 bytes", CallFormat.savedAudio(1, 800))
}
