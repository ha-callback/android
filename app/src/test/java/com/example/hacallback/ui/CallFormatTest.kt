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
    fun savedAudioSaysHowManyLinesAndTheTotal() = assertEquals(
        "Audio saved for 3 lines: 42 KB. All calls: 4.2 MB. Tap a line to play it.",
        CallFormat.savedAudio(3, 42_000, 4_200_000, live = false),
    )

    @Test
    fun savedAudioForOneLine() = assertEquals(
        "Audio saved for 1 line: 800 bytes. All calls: 800 bytes. Tap a line to play it.",
        CallFormat.savedAudio(1, 800, 800, live = false),
    )

    @Test
    fun noAudioSaved() = assertEquals("No audio saved for this call.", CallFormat.savedAudio(0, 0, 5_000, live = false))

    @Test
    fun callInProgressSaysWhenAudioIsSaved() = assertEquals(
        "Audio is saved when the call ends, if \"Save call audio\" is on.",
        CallFormat.savedAudio(0, 0, 5_000, live = true),
    )
}
