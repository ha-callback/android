package com.example.hacallback.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The boost for faint microphone audio. */
class MicrophoneGainTest {
    /** 20 ms of 16 kHz mono at a steady [level]. */
    private fun frame(level: Int) = pcm(320, level.toShort())

    private fun level(pcm: ByteArray, i: Int = 0): Int =
        ((pcm[2 * i].toInt() and 0xff) or (pcm[2 * i + 1].toInt() shl 8)).toShort().toInt()

    private fun MicrophoneGain.feed(level: Int, frames: Int) = repeat(frames) { process(frame(level)) }

    @Test
    fun faintSpeechGetsLouder() {
        val gain = MicrophoneGain()
        gain.feed(1000, 200)
        val out = frame(1000).also(gain::process)
        assertTrue(level(out) > 2000)
    }

    @Test
    fun speechAtTheTargetIsLeftAlone() {
        val gain = MicrophoneGain(targetRms = 3300.0)
        gain.feed(3300, 200)
        assertEquals(1.0, gain.gain, 0.001)
    }

    @Test
    fun loudSpeechIsNotTurnedDown() {
        val gain = MicrophoneGain(targetRms = 3300.0)
        gain.feed(10000, 200)
        assertEquals(1.0, gain.gain, 0.001)
    }

    @Test
    fun boostStopsAtTheMaximum() {
        val gain = MicrophoneGain(maxGain = 4.0)
        gain.feed(400, 1000)
        assertEquals(4.0, gain.gain, 0.01)
    }

    @Test
    fun silenceBetweenWordsIsNotBoosted() {
        val gain = MicrophoneGain(speechRms = 300.0)
        gain.feed(100, 500)
        assertEquals(1.0, gain.gain, 0.001)
    }

    @Test
    fun boostHoldsThroughSilence() {
        val gain = MicrophoneGain()
        gain.feed(1000, 200)
        val before = gain.gain
        gain.feed(100, 100)
        assertEquals(before, gain.gain, 0.001)
    }

    @Test
    fun boostRisesGradually() {
        val gain = MicrophoneGain()
        gain.feed(1000, 1)
        assertTrue(gain.gain < 1.5)
    }

    @Test
    fun loudFrameAfterBoostDoesNotClip() {
        val gain = MicrophoneGain(maxPeak = 29000.0)
        gain.feed(1000, 200)
        val out = frame(20000).also(gain::process)
        assertTrue(level(out, 319) <= 29000)
    }

    @Test
    fun loudFrameCutsTheBoostAtOnce() {
        val gain = MicrophoneGain(maxPeak = 29000.0)
        gain.feed(1000, 200)
        val out = frame(20000).also(gain::process)
        assertTrue(level(out, 0) <= 29000)
    }
}
