package com.example.hacallback.call

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.Build
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.example.hacallback.debug.DebugLog
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.min

/**
 * Microphone capture and speaker playback for one call.
 *
 * Capture uses the VOICE_COMMUNICATION source at what Home Assistant's
 * speech-to-text expects: 16 kHz, 16-bit, mono PCM. That source already gets
 * the phone's call processing (echo cancellation, and on most phones noise
 * suppression and gain). We make sure echo cancellation is on, for barge-in,
 * but don't add Android's NoiseSuppressor on top: suppressing twice gates
 * the audio to silence between words and clips their starts and ends, which
 * speech-to-text handles worse than background noise. The mic thread runs
 * at audio priority with a 1 s buffer, so a busy phone doesn't drop audio.
 * Android call audio is often faint, so [MicrophoneGain] boosts speech (up
 * to +12 dB, never clipping) before it's sent. Playback is a queue of items played in order:
 * clips stream as their audio arrives (16-bit PCM at any rate), tones and
 * downloaded files; each reports completion on the main thread.
 * [stopPlayback] (barge-in) cuts the current item off and drops the rest.
 */
class CallAudio(private val context: Context) : CallPlayback {
    private val main = Handler(Looper.getMainLooper())
    private val playback = Executors.newSingleThreadExecutor()
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private var record: AudioRecord? = null
    private var micThread: Thread? = null
    private val effects = mutableListOf<android.media.audiofx.AudioEffect>()
    @Volatile var running = false
        private set
    @Volatile private var stopped = false

    @SuppressLint("MissingPermission") // checked by the caller before answering
    fun start(onCapture: (ByteArray) -> Unit) {
        if (running) return
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        val minBuffer = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION, RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, max(minBuffer, CAPTURE_BUFFER_BYTES),
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            throw IllegalStateException("Microphone unavailable")
        }
        if (AcousticEchoCanceler.isAvailable()) {
            AcousticEchoCanceler.create(rec.audioSessionId)?.let { it.enabled = true; effects += it }
        }
        DebugLog.log(
            "audio",
            "microphone: voice communication, $RATE Hz, buffer ${rec.bufferSizeInFrames * 1000 / RATE} ms; " +
                "echo canceller ${if (effects.isEmpty()) "unavailable" else "on"}; " +
                "phone has noise suppressor ${NoiseSuppressor.isAvailable()}, gain control ${AutomaticGainControl.isAvailable()}",
        )
        record = rec
        rec.startRecording()
        running = true
        stopped = false
        micThread = thread(name = "ha-callback-mic") {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            val gaps = MicrophoneGaps(RATE * 2, SystemClock::elapsedRealtime)
            val gain = MicrophoneGain()
            var loggedDb = 0
            val buffer = ByteArray(FRAME_BYTES)
            while (running) {
                val n = rec.read(buffer, 0, buffer.size)
                if (n > 0) {
                    gaps.read(n)?.let { DebugLog.log("audio", "microphone dropped about $it ms of audio so far") }
                    val pcm = buffer.copyOf(n)
                    gain.process(pcm)
                    val db = (20 * kotlin.math.log10(gain.gain)).roundToInt()
                    if (abs(db - loggedDb) >= 2) {
                        loggedDb = db
                        DebugLog.log("audio", "microphone boost now +$db dB")
                    }
                    onCapture(pcm)
                } else if (n < 0) {
                    DebugLog.log("audio", "microphone read failed: $n")
                    break
                }
            }
        }
    }

    fun stop() {
        stopped = true
        if (!running) return
        running = false
        micThread?.join(500)
        record?.run { runCatching { stop() }; release() }
        record = null
        effects.forEach { it.release() }
        effects.clear()
        audioManager.mode = AudioManager.MODE_NORMAL
    }

    fun shutdown() {
        stop()
        playback.shutdownNow()
    }

    // region Playback (CallPlayback)

    /**
     * Bumped by [stopPlayback]: items from an older generation stop at once
     * (or are skipped if still queued) and don't report `done`.
     */
    @Volatile private var generation = 0

    private fun current(gen: Int) = gen == generation && !stopped

    override fun beginStream(rate: Int, channels: Int): PlaybackStream {
        val stream = Stream(rate, channels, generation)
        playback.execute { playStream(stream) }
        return stream
    }

    override fun playTone(tone: Tone, done: () -> Unit) {
        val gen = generation
        playback.execute {
            if (!current(gen)) return@execute
            val stream = Stream(RATE, 1, gen)
            stream.append(tone.pcm(RATE))
            stream.end(done)
            playStream(stream)
        }
    }

    override fun stopPlayback() {
        generation++
    }

    override fun buzz() {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION") context.getSystemService(Vibrator::class.java)
        }
        if (vibrator == null || !vibrator.hasVibrator()) return
        val effect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK)
        } else {
            VibrationEffect.createOneShot(40, VibrationEffect.DEFAULT_AMPLITUDE)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                // Communication usage, so "touch feedback" being off doesn't silence it.
                vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_COMMUNICATION_REQUEST))
            } else {
                @Suppress("DEPRECATION") vibrator.vibrate(effect, voiceAttributes())
            }
        }.onFailure { DebugLog.log("audio", "could not vibrate", it) }
    }

    /** Clip audio as it arrives from Home Assistant; played in order with everything else. */
    private class Stream(val rate: Int, val channels: Int, val gen: Int) : PlaybackStream {
        val chunks = LinkedBlockingQueue<ByteArray>()
        @Volatile var done: (() -> Unit)? = null
        @Volatile var ended = false

        override fun append(pcm: ByteArray) {
            chunks.add(pcm)
        }

        override fun end(done: () -> Unit) {
            this.done = done
            ended = true
            chunks.add(ByteArray(0)) // wake the player
        }
    }

    /** On the playback thread: write the stream to an AudioTrack until it ends. */
    private fun playStream(stream: Stream) {
        if (!current(stream.gen)) return
        val mask = if (stream.channels == 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
        val minBuffer = AudioTrack.getMinBufferSize(stream.rate, mask, AudioFormat.ENCODING_PCM_16BIT)
        val track = AudioTrack.Builder()
            .setAudioAttributes(voiceAttributes())
            .setAudioFormat(
                AudioFormat.Builder().setSampleRate(stream.rate).setChannelMask(mask)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build(),
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(max(minBuffer, 8192))
            .build()
        val frameBytes = 2 * stream.channels
        var frames = 0L
        var interrupted = false
        try {
            track.play()
            var waitingSince = SystemClock.uptimeMillis()
            while (true) {
                if (!current(stream.gen)) { interrupted = true; break }
                val chunk = stream.chunks.poll(200, TimeUnit.MILLISECONDS)
                if (chunk == null) {
                    if (stream.ended && stream.chunks.isEmpty()) break
                    if (SystemClock.uptimeMillis() - waitingSince > STALL_MS) {
                        DebugLog.log("audio", "no audio for ${STALL_MS / 1000} s; giving up on this clip")
                        break
                    }
                    continue
                }
                waitingSince = SystemClock.uptimeMillis()
                var offset = 0
                while (offset < chunk.size) {
                    if (!current(stream.gen)) { interrupted = true; break }
                    val n = track.write(chunk, offset, min(4096, chunk.size - offset))
                    if (n <= 0) break
                    offset += n
                }
                frames += offset / frameBytes
                if (interrupted) break
                if (stream.ended && stream.chunks.isEmpty()) break
            }
            if (!interrupted) {
                // A streaming track only starts once its buffer is full, so a
                // sound shorter than the buffer (the listening beep) would
                // never be heard. Pad it with silence.
                val missing = track.bufferSizeInFrames - frames
                if (missing > 0) track.write(ByteArray((missing * frameBytes).toInt()), 0, (missing * frameBytes).toInt())
            }
            if (!interrupted) {
                // Wait until the last sample has actually been heard.
                val deadline = SystemClock.uptimeMillis() + 2000 + frames * 1000L / stream.rate
                while (current(stream.gen) && (track.playbackHeadPosition.toLong() and 0xffffffffL) < frames &&
                    SystemClock.uptimeMillis() < deadline
                ) {
                    Thread.sleep(20)
                }
                interrupted = !current(stream.gen)
            }
        } catch (e: Exception) {
            DebugLog.log("audio", "playback failed", e)
        } finally {
            runCatching { if (interrupted) { track.pause(); track.flush() } else track.stop() }
            track.release()
        }
        if (!interrupted) stream.done?.let { main.post(it) }
    }

    /** Play a downloaded audio file (mp3, wav, ...). */
    fun playFile(file: File, done: () -> Unit) {
        val gen = generation
        playback.execute {
            if (!current(gen)) { file.delete(); return@execute }
            val finished = CountDownLatch(1)
            val player = MediaPlayer()
            var interrupted = false
            try {
                player.setAudioAttributes(voiceAttributes())
                player.setDataSource(file.path)
                player.setOnCompletionListener { finished.countDown() }
                player.setOnErrorListener { _, _, _ -> finished.countDown(); true }
                player.prepare()
                player.start()
                val deadline = SystemClock.uptimeMillis() + max(player.duration, 0) + 5000L
                while (!finished.await(100, TimeUnit.MILLISECONDS) && SystemClock.uptimeMillis() < deadline) {
                    if (!current(gen)) { interrupted = true; break }
                }
            } catch (e: Exception) {
                DebugLog.log("audio", "could not play $file", e)
            } finally {
                player.release()
                file.delete()
            }
            if (!interrupted) main.post(done)
        }
    }

    // endregion

    private fun voiceAttributes() = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    companion object {
        const val RATE = 16000
        /** 20 ms of 16 kHz 16-bit mono: what each read hands on. */
        private const val FRAME_BYTES = RATE * 2 / 50
        /** 1 s, so a mic thread held up by a busy phone catches up instead of losing audio. */
        private const val CAPTURE_BUFFER_BYTES = RATE * 2
        /** A clip that gets no audio for this long is given up on. */
        private const val STALL_MS = 30_000L
    }
}
