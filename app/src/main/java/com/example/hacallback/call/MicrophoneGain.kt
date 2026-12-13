package com.example.hacallback.call

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Makes faint microphone audio louder before it goes to Home Assistant.
 * Android's call audio is often much quieter than iOS's (whose voice
 * processing includes gain control), and speech-to-text does worse on faint
 * speech.
 *
 * Works on 16-bit mono PCM, a frame (20 ms) at a time. Speech frames move
 * the gain slowly towards what brings speech to [targetRms], up to
 * [maxGain]. Quiet frames (below [speechRms]) keep the gain as it is, so
 * background noise between words isn't brought up. The gain drops at once if
 * a frame's peak would go over [maxPeak], so it never clips. Changes are
 * spread across the frame so they don't click. Not thread-safe: use it from
 * the mic thread only.
 */
class MicrophoneGain(
    private val targetRms: Double = 3300.0, // about -20 dBFS
    private val speechRms: Double = 300.0, // about -40 dBFS
    private val maxGain: Double = 4.0, // +12 dB
    private val maxPeak: Double = 29000.0, // about -1 dBFS
    /** How far each speech frame moves the gain towards its target (0..1). */
    private val rise: Double = 0.05,
) {
    var gain = 1.0
        private set

    /** Applies the gain to [pcm] in place (little-endian 16-bit samples). */
    fun process(pcm: ByteArray, length: Int = pcm.size) {
        val samples = length / 2
        if (samples == 0) return
        var sumSquares = 0.0
        var peak = 0
        for (i in 0 until samples) {
            val s = sample(pcm, i)
            sumSquares += s.toDouble() * s
            peak = max(peak, abs(s))
        }
        val rms = sqrt(sumSquares / samples)
        var next = gain
        if (rms >= speechRms) {
            val target = (targetRms / rms).coerceIn(1.0, maxGain)
            next += (target - next) * rise
        }
        if (peak > 0) next = min(next, max(1.0, maxPeak / peak))
        val from = if (next < gain) next else gain // Cut at once; rise across the frame.
        for (i in 0 until samples) {
            val g = from + (next - from) * (i + 1) / samples
            val out = (sample(pcm, i) * g).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            pcm[2 * i] = (out and 0xff).toByte()
            pcm[2 * i + 1] = (out shr 8 and 0xff).toByte()
        }
        gain = next
    }

    private fun sample(pcm: ByteArray, i: Int): Int =
        ((pcm[2 * i].toInt() and 0xff) or (pcm[2 * i + 1].toInt() shl 8)).toShort().toInt()
}
