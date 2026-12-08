package com.example.hacallback.call

import android.content.SharedPreferences
import android.media.AudioAttributes
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaDataSource
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaPlayer
import com.example.hacallback.debug.DebugLog
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The call settings, in the app's preferences. */
class PrefsCallSettings(private val prefs: SharedPreferences) : CallSettings {
    override var savesCallAudio: Boolean
        get() = prefs.getBoolean("saves_call_audio", true)
        set(value) = prefs.edit().putBoolean("saves_call_audio", value).apply()

    override var showsCallsInCallLog: Boolean
        get() = prefs.getBoolean("shows_calls_in_call_log", true)
        set(value) = prefs.edit().putBoolean("shows_calls_in_call_log", value).apply()
}

/**
 * Turns recorded PCM into AAC in an .m4a file's bytes: about a tenth of the
 * size, and MediaPlayer plays it from memory. The file is written in the
 * app's private cache and deleted at once; only the sealed bytes are kept.
 */
object AacEncoder {
    private const val TIMEOUT_US = 10_000L

    fun m4a(audio: RecordedAudio, cacheDir: File): ByteArray? {
        val pcm = audio.pcm
        if (pcm.isEmpty()) return null
        val file = File.createTempFile("line", ".m4a", cacheDir)
        return try {
            encode(pcm, audio.rate, audio.channels, file)
            file.readBytes()
        } catch (e: Exception) {
            DebugLog.log("audio", "could not encode a line's audio", e)
            null
        } finally {
            file.delete()
        }
    }

    private fun encode(pcm: ByteArray, rate: Int, channels: Int, file: File) {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, channels).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 32_000 * channels)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var track = -1
        var muxing = false
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val frameBytes = 2 * channels
            var offset = 0
            var inputDone = false
            val info = MediaCodec.BufferInfo()
            while (true) {
                if (!inputDone) {
                    val index = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (index >= 0) {
                        val buffer = codec.getInputBuffer(index)!!
                        val n = minOf(buffer.capacity() / frameBytes * frameBytes, pcm.size - offset)
                        val timeUs = offset.toLong() / frameBytes * 1_000_000L / rate
                        if (n <= 0) {
                            codec.queueInputBuffer(index, 0, 0, timeUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            buffer.clear()
                            buffer.put(pcm, offset, n)
                            codec.queueInputBuffer(index, 0, n, timeUs, 0)
                            offset += n
                        }
                    }
                }
                val out = codec.dequeueOutputBuffer(info, TIMEOUT_US)
                when {
                    out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        track = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        muxing = true
                    }
                    out >= 0 -> {
                        val data = codec.getOutputBuffer(out)!!
                        val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                        if (muxing && !config && info.size > 0) {
                            data.position(info.offset)
                            data.limit(info.offset + info.size)
                            muxer.writeSampleData(track, data, info)
                        }
                        codec.releaseOutputBuffer(out, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
            }
        } finally {
            runCatching { codec.stop() }
            codec.release()
            if (muxing) runCatching { muxer.stop() }
            muxer.release()
        }
    }
}

/**
 * Replays one line's saved audio (Calls tab). [playing] says which line and
 * how far through it is, for the bar under its bubble.
 */
class ClipPlayer {
    data class Playing(val lineId: String, val progress: Float)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _playing = MutableStateFlow<Playing?>(null)
    val playing: StateFlow<Playing?> = _playing
    private var player: MediaPlayer? = null
    private var job: Job? = null

    /** Play [line] from the start; tapping the line that's playing stops it. */
    fun toggle(line: CallRecord.Line, load: (CallRecord.Line) -> ByteArray?) {
        val wasPlaying = _playing.value?.lineId == line.id
        stop()
        if (wasPlaying) return
        _playing.value = Playing(line.id, 0f)
        job = scope.launch {
            val bytes = withContext(Dispatchers.IO) { load(line) }
            if (bytes == null) {
                DebugLog.log("audio", "no saved audio for this line")
                _playing.value = null
                return@launch
            }
            val p = MediaPlayer()
            player = p
            try {
                p.setAudioAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
                )
                p.setDataSource(BytesDataSource(bytes))
                p.setOnCompletionListener { stop() }
                p.prepare()
                p.start()
            } catch (e: Exception) {
                DebugLog.log("audio", "could not play saved audio", e)
                stop()
                return@launch
            }
            while (isActive && player === p) {
                val duration = p.duration.coerceAtLeast(1)
                _playing.value = Playing(line.id, (p.currentPosition.toFloat() / duration).coerceIn(0f, 1f))
                delay(50)
            }
        }
    }

    /** Stop playing (also when a call starts). */
    fun stop() {
        job?.cancel()
        job = null
        player?.let { runCatching { it.stop() }; it.release() }
        player = null
        _playing.value = null
    }

    private class BytesDataSource(private val bytes: ByteArray) : MediaDataSource() {
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position >= bytes.size) return -1
            val n = minOf(size.toLong(), bytes.size - position).toInt()
            System.arraycopy(bytes, position.toInt(), buffer, offset, n)
            return n
        }

        override fun getSize(): Long = bytes.size.toLong()
        override fun close() {}
    }
}
