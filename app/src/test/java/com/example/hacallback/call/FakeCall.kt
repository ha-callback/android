package com.example.hacallback.call

import org.json.JSONObject

/** Records what the protocol asks the audio to do; finishing is up to the test. */
class FakePlayback : CallPlayback {
    class FakeStream(val rate: Int, val channels: Int) : PlaybackStream {
        val audio = mutableListOf<ByteArray>()
        var done: (() -> Unit)? = null

        override fun append(pcm: ByteArray) {
            audio += pcm
        }

        override fun end(done: () -> Unit) {
            this.done = done
        }

        /** The last of the clip has been heard. */
        fun finish() = done!!.invoke()
    }

    val streams = mutableListOf<FakeStream>()
    val tones = mutableListOf<Tone>()
    var stops = 0
    var buzzes = 0

    override fun beginStream(rate: Int, channels: Int) = FakeStream(rate, channels).also { streams += it }

    override fun playTone(tone: Tone, done: () -> Unit) {
        tones += tone
        done()
    }

    override fun buzz() {
        buzzes++
    }

    override fun stopPlayback() {
        stops++
    }
}

/** A protocol wired to fakes, plus what it sent and reported. */
class FakeCall(private val onLineAudio: (Int, RecordedAudio) -> Unit = { _, _ -> }) {
    val playback = FakePlayback()
    val sent = mutableListOf<JSONObject>()
    val transcript = mutableListOf<Pair<String, String>>()
    val ends = mutableListOf<Pair<Boolean, Boolean>>()
    val urls = mutableListOf<Pair<String, Int>>()
    val logs = mutableListOf<String>()
    val activities = mutableListOf<AssistantActivity>()
    val speeches = mutableListOf<SpeechProgress?>()
    val infos = mutableListOf<CallInfo>()
    /** The protocol's clock, in milliseconds; tests move it on. */
    var now = 0L

    val protocol = CallProtocol(
        playback = playback,
        send = { sent += it },
        events = object : CallProtocol.Events {
            override fun onTranscript(role: String, text: String) {
                transcript += role to text
            }

            override fun onRemoteEnd(hangup: Boolean, answeredElsewhere: Boolean) {
                ends += hangup to answeredElsewhere
            }

            override fun onPlayUrl(url: String, id: Int) {
                urls += url to id
            }

            override fun onLineAudio(index: Int, audio: RecordedAudio) = onLineAudio.invoke(index, audio)

            override fun onActivity(activity: AssistantActivity) {
                activities += activity
            }

            override fun onSpeech(progress: SpeechProgress?) {
                speeches += progress
            }

            override fun onCallInfo(info: CallInfo) {
                infos += info
            }
        },
        log = { logs += it },
        clock = { now },
    )

    /** What Home Assistant is doing now, as last reported. */
    val activity get() = activities.lastOrNull() ?: AssistantActivity.IDLE

    /** The read-out progress now, as last reported. */
    val speech get() = speeches.lastOrNull()

    fun receive(json: String) = protocol.handle(json)

    /** The ids of the `played` messages sent so far. */
    val played get() = sent.filter { it.getString("type") == "played" }.map { it.getInt("id") }
}

/** [count] samples of 16-bit little-endian PCM, all at [level]. */
fun pcm(count: Int, level: Short): ByteArray = ByteArray(count * 2).also {
    for (i in 0 until count) {
        it[2 * i] = (level.toInt() and 0xff).toByte()
        it[2 * i + 1] = (level.toInt() shr 8 and 0xff).toByte()
    }
}
