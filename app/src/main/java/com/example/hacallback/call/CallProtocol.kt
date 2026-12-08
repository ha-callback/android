package com.example.hacallback.call

import org.json.JSONObject

/** Plays what Home Assistant sends. Callbacks run on the protocol's thread. */
interface CallPlayback {
    /** Start an item that plays as its audio arrives. */
    fun beginStream(rate: Int, channels: Int): PlaybackStream
    fun playTone(tone: Tone, done: () -> Unit)
    /** Stop at once and drop everything queued, without calling their `done`. */
    fun stopPlayback()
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
) {
    interface Events {
        fun onTranscript(role: String, text: String)
        /** Home Assistant ended the call: hangup or cancel. [answeredElsewhere] for cancel by another phone. */
        fun onRemoteEnd(hangup: Boolean, answeredElsewhere: Boolean)
        /** Fetch and play media, then call [played] with [id]. */
        fun onPlayUrl(url: String, id: Int)
        /** The audio of transcript line [index] (counting from 0, both roles). */
        fun onLineAudio(index: Int, audio: RecordedAudio) {}
    }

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
                log("receiving clip $id: rate=$rate channels=$channels")
            }
            "audio_end" -> {
                val item = incoming
                if (item == null || item.first != id) {
                    log("clip $id ended without audio_start; skipping")
                    return played(id)
                }
                incoming = null
                clipFinished()
                item.second.end {
                    log("clip $id played")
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
                events.onPlayUrl(url, id)
            }
            "listen" -> {
                val tone = msg.optBoolean("tone", true)
                log("listening (tone=$tone)")
                if (tone) playback.playTone(Tone.LISTEN) {}
                synchronized(this) { levelPeak = 0; levelBytes = 0; heardAudio = RecordedAudio(16000, 1) }
                audioWaitingForLine.remove("user")
                listening = true
            }
            "stream_mic" -> {
                streamMic = msg.optBoolean("enabled", false)
                log("stream microphone for the whole call: $streamMic")
            }
            "stop_playback" -> {
                log("Home Assistant heard you: stopping playback")
                // Home Assistant counts interrupted items as finished: no `played`.
                incoming = null
                clipFinished() // what arrived before the interruption
                playback.stopPlayback()
            }
            "stop_listening" -> {
                log("stop listening")
                listening = false
                val heard = synchronized(this) { heardAudio.also { heardAudio = null } }
                if (heard != null && heard.size > 0) audioReady(heard, "user")
            }
            "transcript" -> {
                val role = msg.optString("role")
                val line = msg.optString("text")
                log("transcript $role: $line")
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
            else -> log("unknown message: $type")
        }
    }

    /** Binary frame: audio for the clip being received. */
    fun handle(bytes: ByteArray) {
        val item = incoming ?: return
        item.second.append(bytes)
        incomingAudio?.append(bytes)
    }

    private fun clipFinished() {
        val clip = incomingAudio ?: return
        incomingAudio = null
        if (clip.size > 0) audioReady(clip, "assistant")
    }

    private fun audioReady(clip: RecordedAudio, role: String) {
        val index = lineWaitingForAudio.remove(role)
        if (index != null) events.onLineAudio(index, clip) else audioWaitingForLine[role] = clip
    }

    private fun lineArrived(role: String) {
        val index = lineCount++
        val clip = audioWaitingForLine.remove(role)
        if (clip != null) events.onLineAudio(index, clip) else lineWaitingForAudio[role] = index
    }

    fun played(id: Int) = send(JSONObject().put("type", "played").put("id", id))

    /**
     * Microphone audio (16 kHz 16-bit mono) captured while listening. Logs the
     * peak level every 2 seconds. On the microphone thread.
     */
    fun heard(pcm: ByteArray, length: Int = pcm.size) {
        if (!listening) return
        var peak = 0
        var i = 0
        while (i + 1 < length) {
            val sample = (pcm[i].toInt() and 0xff) or (pcm[i + 1].toInt() shl 8)
            val level = kotlin.math.abs(sample.toShort().toInt())
            if (level > peak) peak = level
            i += 2
        }
        val report = synchronized(this) {
            heardAudio?.append(pcm, length)
            levelPeak = maxOf(levelPeak, peak)
            levelBytes += length
            if (levelBytes < LEVEL_EVERY_BYTES) return
            val percent = levelPeak * 100 / Short.MAX_VALUE
            levelPeak = 0
            levelBytes = 0
            percent
        }
        log(if (report == 0) "microphone level 0% (silent)" else "microphone level $report%")
    }

    companion object {
        /** 2 seconds of 16 kHz 16-bit mono. */
        const val LEVEL_EVERY_BYTES = 16000 * 2 * 2
    }
}
