package com.example.hacallback.call

/**
 * Spots microphone audio the phone dropped. If the mic thread doesn't read
 * in time, AudioRecord's buffer overflows and Android throws samples away
 * without saying so: what Home Assistant hears then has words cut out. The
 * audio read falls behind the clock, so compare the two.
 *
 * Counts from the first read (start-up latency isn't a gap) and reports each
 * time another [reportEveryMs] has gone missing. Not thread-safe: use it from
 * the mic thread only.
 */
class MicrophoneGaps(
    private val bytesPerSecond: Int,
    private val clock: () -> Long,
    private val reportEveryMs: Long = 100,
) {
    private var startedAt = -1L
    private var bytes = 0L
    private var reportedMs = 0L

    /**
     * [count] bytes were just read. Returns how much audio (ms) has gone
     * missing in all, when that has grown by [reportEveryMs] since the last
     * report; otherwise null.
     */
    fun read(count: Int): Long? {
        val now = clock()
        if (startedAt < 0) {
            startedAt = now
            return null // The first read: what it holds was captured before now.
        }
        bytes += count
        val heardMs = bytes * 1000 / bytesPerSecond
        val missingMs = (now - startedAt) - heardMs
        if (missingMs - reportedMs < reportEveryMs) return null
        reportedMs = missingMs
        return missingMs
    }
}
