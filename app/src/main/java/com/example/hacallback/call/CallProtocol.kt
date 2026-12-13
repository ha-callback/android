package com.example.hacallback.call

import org.json.JSONObject

/** Plays what Home Assistant sends. Callbacks run on the protocol's thread. */
interface CallPlayback {
    /** Start an item that plays as its audio arrives. */
    fun beginStream(rate: Int, channels: Int): PlaybackStream
    fun playTone(tone: Tone, done: () -> Unit)
    /** A short vibration with the listening beep, for when the phone is at your ear. */
    fun buzz()
    /** Stop at once and drop everything queued, without calling their `done`. */
    fun stopPlayback()
}

/** What Home Assistant is doing, for the call screen. */
enum class AssistantActivity { IDLE, LISTENING, SPEAKING }

/**
 * How far through reading out an assistant line the phone is (as on iOS).
 * Times are [android.os.SystemClock.uptimeMillis].
 */
data class SpeechProgress(
    /** The transcript line being read out, once it's known. */
    val lineIndex: Int?,
    /** When the clip started playing; null until its first audio arrives. */
    val startedAt: Long?,
    /** Seconds of audio received so far: the clip's full length once [complete]. */
    val seconds: Double,
    val complete: Boolean,
) {
    /** 0..1 at [now]. While the clip is still arriving it stops short of the end. */
    fun fraction(now: Long): Float {
        if (startedAt == null || seconds <= 0) return 0f
        val value = (now - startedAt) / 1000.0 / seconds
        return value.coerceIn(0.0, if (complete) 1.0 else 0.95).toFloat()
    }
}

interface PlaybackStream {
    fun append(pcm: ByteArray)
    /** No more audio; [done] runs once the last of it has been heard. */
    fun end(done: () -> Unit)
}

/**
 * The call protocol (the integration's spec/asyncapi.yaml), without the socket
 * or the audio hardware, so it can be tested on its own. Same behaviour as the
 * iOS app's CallSession. Not thread-safe: call everything from one thread,
 * except [shouldSendMicrophone] and [heard], which the microphone thread uses.
 */
class CallProtocol(
    private val playback: CallPlayback,
    private val send: (JSONObject) -> Unit,
    private val events: Events,
    private val log: (String) -> Unit,
    private val clock: () -> Long = { android.os.SystemClock.uptimeMillis() },
    /** What was said, for the log: only its length unless full logging is on. */
    private val said: (String) -> String = { "${it.length} characters" },
) {
    interface Events {
        fun onTranscript(role: String, text: String)
        /** Home Assistant ended the call: hangup or cancel. [answeredElsewhere] for cancel by another phone. */
        fun onRemoteEnd(hangup: Boolean, answeredElsewhere: Boolean)
        /** Fetch and play media, then call [played] with [id]. */
        fun onPlayUrl(url: String, id: Int)
        /** The audio of transcript line [index] (counting from 0, both roles). */
        fun onLineAudio(index: Int, audio: RecordedAudio) {}
        /** Listening, speaking or neither. Speaking wins: with barge-in the microphone is open while Home Assistant talks. */
        fun onActivity(activity: AssistantActivity) {}
        /** The line being read out and how far through it; null when nothing is. */
        fun onSpeech(progress: SpeechProgress?) {}
        /** How the call started and which assistant answers. */
        fun onCallInfo(info: CallInfo) {}
    }

    /** A clip being received or played, for read-out progress. */
    private class Spoken(val id: Int, val bytesPerSecond: Double) {
        var lineIndex: Int? = null
        var startedAt: Long? = null
        var seconds = 0.0
        var complete = false
    }

    private var playingCount = 0
    private var activity = AssistantActivity.IDLE
    private val spoken = mutableListOf<Spoken>()
    private var speech: SpeechProgress? = null
    /** The clip whose audio is waiting for its assistant line. */
    private var waitingClipId: Int? = null

    private var incoming: Pair<Int, PlaybackStream>? = null

    // Pairing audio with transcript lines, by role, as on iOS. Each clip Home
    // Assistant sends is one assistant line; each listening window is one user
    // line. Whichever comes first waits for the other. A listening window with
    // no transcript (nothing said) is dropped when the next one starts.
    private var incomingAudio: RecordedAudio? = null
    private var lineCount = 0
    private val lineWaitingForAudio = mutableMapOf<String, Int>()
    private val audioWaitingForLine = mutableMapOf<String, RecordedAudio>()
    /** Microphone audio this listening window (guarded by `this`). */
    private var heardAudio: RecordedAudio? = null

    @Volatile var listening = false
        private set
    /** Barge-in: the microphone streams for the whole call, not only while listening. */
    @Volatile var streamMic = false
        private set

    // Microphone level, logged every 2 s while listening (a dead mic shows as "silent").
    private var levelPeak = 0
    private var levelBytes = 0
    private var levelZeros = 0

    /** Whether microphone audio should go to Home Assistant now. */
    fun shouldSendMicrophone(muted: Boolean) = !muted && (listening || streamMic)

    fun handle(text: String) {
        val msg = runCatching { JSONObject(text) }.getOrNull() ?: return
        val id = msg.optInt("id")
        when (val type = msg.optString("type")) {
            "audio_start" -> {
                val rate = msg.optInt("rate", 16000)
                val channels = msg.optInt("channels", 1)
                incoming = id to playback.beginStream(rate, channels)
                incomingAudio = RecordedAudio(rate, channels)
                startedPlaying()
                spoken += Spoken(id, rate * 2.0 * maxOf(channels, 1))
                log("receiving clip $id: rate=$rate channels=$channels")
            }
            "audio_end" -> {
                val item = incoming
                if (item == null || item.first != id) {
                    log("clip $id ended without audio_start; skipping")
                    return played(id)
                }
                incoming = null
                clipFinished(id)
                spoken.firstOrNull { it.id == id }?.complete = true
                updateSpeech()
                item.second.end {
                    log("clip $id played")
                    stoppedPlaying()
                    clipPlayed(id)
                    played(id)
                }
            }
            "tone" -> {
                val tone = Tone.named(msg.optString("name"))
                log("tone ${tone.name.lowercase()}")
                playback.playTone(tone) { played(id) }
            }
            "play_url" -> {
                val url = msg.optString("url")
                log("media to play: $url")
                startedPlaying()
                events.onPlayUrl(url, id)
            }
            "listen" -> {
                val tone = msg.optBoolean("tone", true)
                log("listening (tone=$tone)")
                if (tone) {
                    playback.playTone(Tone.LISTEN) {}
                    playback.buzz()
                }
                synchronized(this) { levelPeak = 0; levelBytes = 0; levelZeros = 0; heardAudio = RecordedAudio(16000, 1) }
                audioWaitingForLine.remove("user")
                listening = true
                updateActivity()
            }
            "stream_mic" -> {
                streamMic = msg.optBoolean("enabled", false)
                log("stream microphone for the whole call: $streamMic")
            }
            "stop_playback" -> {
                log("Home Assistant heard you: stopping playback")
                // Home Assistant counts interrupted items as finished: no `played`.
                val interrupted = incoming?.first
                incoming = null
                clipFinished(interrupted) // what arrived before the interruption
                playback.stopPlayback()
                playingCount = 0
                updateActivity()
                spoken.clear()
                updateSpeech()
            }
            "stop_listening" -> {
                log("stop listening")
                listening = false
                updateActivity()
                val heard = synchronized(this) { heardAudio.also { heardAudio = null } }
                if (heard != null && heard.size > 0) audioReady(heard, "user")
            }
            "transcript" -> {
                val role = msg.optString("role")
                val line = msg.optString("text")
                log("transcript $role: ${said(line)}")
                events.onTranscript(role, line)
                lineArrived(role)
            }
            "hangup" -> {
                log("Home Assistant hung up: ${msg.optString("reason")}")
                listening = false
                events.onRemoteEnd(hangup = true, answeredElsewhere = false)
            }
            "cancel" -> {
                val reason = msg.optString("reason")
                log("Home Assistant cancelled the call: $reason")
                events.onRemoteEnd(hangup = false, answeredElsewhere = reason == "answered_elsewhere")
            }
            "call_info" -> {
                val info = CallInfo.fromJson(msg) ?: return log("call info without a trigger")
                log("call info: ${info.trigger}, assistant ${info.assistant?.name ?: "unknown"}")
                events.onCallInfo(info)
            }
            else -> log("unknown message: $type")
        }
    }

    /** Binary frame: audio for the clip being received. */
    fun handle(bytes: ByteArray) {
        val item = incoming ?: return
        item.second.append(bytes)
        incomingAudio?.append(bytes)
        received(bytes.size, item.first)
    }

    private fun clipFinished(id: Int?) {
        val clip = incomingAudio ?: return
        incomingAudio = null
        if (clip.size > 0) audioReady(clip, "assistant", id)
    }

    private fun audioReady(clip: RecordedAudio, role: String, clipId: Int? = null) {
        val index = lineWaitingForAudio.remove(role)
        if (index != null) {
            events.onLineAudio(index, clip)
            setLine(index, clipId)
        } else {
            audioWaitingForLine[role] = clip
            if (role == "assistant") waitingClipId = clipId
        }
    }

    private fun lineArrived(role: String) {
        val index = lineCount++
        val clip = audioWaitingForLine.remove(role)
        if (clip != null) {
            events.onLineAudio(index, clip)
            if (role == "assistant") {
                setLine(index, waitingClipId)
                waitingClipId = null
            }
        } else {
            lineWaitingForAudio[role] = index
        }
        updateSpeech()
    }

    private fun played(id: Int) = send(JSONObject().put("type", "played").put("id", id))

    /** Media from [Events.onPlayUrl] has finished (or failed). */
    fun urlPlayed(id: Int) {
        stoppedPlaying()
        played(id)
    }

    // region Activity and read-out progress (as on iOS)

    private fun startedPlaying() {
        playingCount++
        updateActivity()
    }

    private fun stoppedPlaying() {
        playingCount = maxOf(0, playingCount - 1)
        updateActivity()
    }

    private fun updateActivity() {
        val now = when {
            playingCount > 0 -> AssistantActivity.SPEAKING
            listening -> AssistantActivity.LISTENING
            else -> AssistantActivity.IDLE
        }
        if (now == activity) return
        activity = now
        events.onActivity(now)
    }

    private fun received(bytes: Int, clipId: Int) {
        val i = spoken.indexOfFirst { it.id == clipId }
        if (i < 0) return
        spoken[i].seconds += bytes / spoken[i].bytesPerSecond
        if (i == 0 && spoken[i].startedAt == null) spoken[i].startedAt = clock()
        updateSpeech()
    }

    private fun clipPlayed(id: Int) {
        spoken.removeAll { it.id == id }
        spoken.firstOrNull()?.let { if (it.startedAt == null && it.seconds > 0) it.startedAt = clock() }
        updateSpeech()
    }

    private fun setLine(index: Int, clipId: Int?) {
        val clip = spoken.firstOrNull { it.id == clipId } ?: return
        clip.lineIndex = index
        updateSpeech()
    }

    private fun updateSpeech() {
        val now = spoken.firstOrNull()?.let { head ->
            // A line that arrived while its clip is still coming is that clip's.
            val line = head.lineIndex ?: if (head.id == incoming?.first) lineWaitingForAudio["assistant"] else null
            SpeechProgress(line, head.startedAt, head.seconds, head.complete)
        }
        if (now == speech) return
        speech = now
        events.onSpeech(now)
    }

    // endregion

    /**
     * Microphone audio (16 kHz 16-bit mono) captured while listening. Logs the
     * peak level every 2 seconds. On the microphone thread.
     */
    fun heard(pcm: ByteArray, length: Int = pcm.size) {
        if (!listening) return
        var peak = 0
        var zeros = 0
        var i = 0
        while (i + 1 < length) {
            val sample = (pcm[i].toInt() and 0xff) or (pcm[i + 1].toInt() shl 8)
            val level = kotlin.math.abs(sample.toShort().toInt())
            if (level > peak) peak = level
            if (level == 0) zeros++
            i += 2
        }
        val report = synchronized(this) {
            heardAudio?.append(pcm, length)
            levelPeak = maxOf(levelPeak, peak)
            levelBytes += length
            levelZeros += zeros
            if (levelBytes < LEVEL_EVERY_BYTES) return
            val report = levelReport(levelPeak, levelZeros, levelBytes / 2)
            levelPeak = 0
            levelBytes = 0
            levelZeros = 0
            report
        }
        log(report)
    }

    /**
     * The peak, and how much was exact digital silence: a real microphone
     * never gives a run of zero samples, so a large share means the phone's
     * call processing (noise suppression) is gating the audio between words.
     */
    private fun levelReport(peak: Int, zeros: Int, samples: Int): String {
        val percent = peak * 100 / Short.MAX_VALUE
        if (percent == 0) return "microphone level 0% (silent)"
        val silence = if (samples > 0) zeros * 100 / samples else 0
        return if (silence < MIN_SILENCE_PERCENT) "microphone level $percent%"
        else "microphone level $percent%, $silence% exact silence"
    }

    companion object {
        /** 2 seconds of 16 kHz 16-bit mono. */
        const val LEVEL_EVERY_BYTES = 16000 * 2 * 2
        /** Below this share of zero samples the level log doesn't mention silence (zero crossings land on 0 now and then). */
        const val MIN_SILENCE_PERCENT = 5
    }
}
