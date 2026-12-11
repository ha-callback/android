package com.example.hacallback.call

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.example.hacallback.auth.HaClient
import com.example.hacallback.auth.Http
import com.example.hacallback.debug.DebugLog
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject

/**
 * One call: the WebSocket to Home Assistant plus the audio engine.
 * Same protocol as the iOS app (see the integration's spec).
 *
 * The socket opens as soon as the phone rings, so Home Assistant can stop the
 * ringing when another phone answers first. If that early connection drops,
 * answering connects again. Everything except the mic callback runs on main.
 */
class CallSession(
    context: Context,
    val callId: String,
    /** The local id of the home this call is with; may wait while an incoming call finds its home. */
    private val homeId: suspend () -> String,
    private val listener: Listener,
) {
    interface Listener {
        /** Home Assistant ended the call. [reason]: answered_elsewhere, missed, remote, failed. */
        fun onRemoteEnd(reason: String)
        fun onTranscript(role: String, text: String)
        fun onConnected()
        /** The audio of transcript line [index] of this call. */
        fun onLineAudio(index: Int, audio: RecordedAudio)
        fun onActivity(activity: AssistantActivity)
        fun onSpeech(progress: SpeechProgress?)
        fun onCallInfo(info: CallInfo)
    }

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val cacheDir = context.cacheDir
    private val audio = CallAudio(context)

    private var socket: WebSocket? = null
    private var socketOpen = false
    private var connecting = false
    private var answered = false
    private var readySent = false
    private var finished = false
    @Volatile var muted = false

    /** Log lines from before the socket opened, sent once it does. */
    private val pendingLogs = ArrayDeque<String>()

    private val protocol = CallProtocol(
        playback = audio,
        send = ::send,
        events = object : CallProtocol.Events {
            override fun onTranscript(role: String, text: String) = listener.onTranscript(role, text)
            override fun onRemoteEnd(hangup: Boolean, answeredElsewhere: Boolean) = when {
                hangup -> end(if (answered) "remote" else "missed")
                answeredElsewhere -> end("answered_elsewhere")
                else -> end("missed")
            }
            override fun onPlayUrl(url: String, id: Int) = playUrl(url, id)
            override fun onLineAudio(index: Int, audio: RecordedAudio) = listener.onLineAudio(index, audio)
            override fun onActivity(activity: AssistantActivity) = listener.onActivity(activity)
            override fun onSpeech(progress: SpeechProgress?) = listener.onSpeech(progress)
            override fun onCallInfo(info: CallInfo) = listener.onCallInfo(info)
        },
        log = ::log,
        said = DebugLog.fullLogging::said,
    )

    // region Lifecycle

    fun connect() {
        if (finished || socket != null || connecting) return
        connecting = true
        scope.launch {
            try {
                val request = HaClient.callSocketRequest(homeId(), callId)
                if (!finished) socket = Http.client.newWebSocket(request, SocketListener())
            } catch (e: Exception) {
                DebugLog.log("call", "could not connect", e)
                if (answered) end("failed")
            } finally {
                connecting = false
            }
        }
    }

    /** The user answered. Throws if the microphone can't be opened. */
    fun answer() {
        if (answered) return
        answered = true
        audio.start { pcm ->
            protocol.heard(pcm)
            if (protocol.shouldSendMicrophone(muted)) socket?.send(pcm.toByteString())
        }
        if (socket == null) connect() else sendReadyIfPossible()
    }

    /** Declined, or stopped ringing unanswered ("missed"). */
    fun decline(reason: String = "declined") {
        if (finished) return
        send(JSONObject().put("type", "decline").put("reason", reason))
        teardown()
    }

    /** The user hung up. */
    fun hangUp() {
        if (finished) return
        send(JSONObject().put("type", "hangup"))
        teardown()
    }

    private fun end(reason: String) {
        if (finished) return
        teardown()
        listener.onRemoteEnd(reason)
    }

    private fun teardown() {
        finished = true
        audio.shutdown()
        socket?.close(1000, null)
        socket = null
        socketOpen = false
        scope.cancel()
    }

    private fun socketLost(ws: WebSocket) {
        if (finished || ws !== socket) return
        if (answered) {
            end(if (readySent) "remote" else "failed")
        } else {
            // Only the early connection dropped; answering reconnects.
            socket = null
            socketOpen = false
        }
    }

    private fun sendReadyIfPossible() {
        if (!answered || !socketOpen || !audio.running || readySent) return
        readySent = true
        send(JSONObject().put("type", "ready"))
        listener.onConnected()
    }

    private fun send(message: JSONObject) {
        socket?.send(message.toString())
    }

    /**
     * A line of the call's debug log: to logcat, and to Home Assistant as
     * `log{message}` so it shows in the integration's diagnostics. Any thread.
     */
    private fun log(message: String) {
        DebugLog.log("call", message)
        main.post {
            if (finished) return@post
            if (socketOpen) {
                send(JSONObject().put("type", "log").put("message", message.take(300)))
            } else {
                pendingLogs.addLast(message)
                if (pendingLogs.size > 60) pendingLogs.removeFirst()
            }
        }
    }

    // endregion

    // region Messages

    private inner class SocketListener : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            main.post {
                if (webSocket !== socket || finished) return@post
                socketOpen = true
                while (pendingLogs.isNotEmpty()) {
                    send(JSONObject().put("type", "log").put("message", pendingLogs.removeFirst().take(300)))
                }
                log("socket open")
                if (!answered) send(JSONObject().put("type", "ringing"))
                sendReadyIfPossible()
            }
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            main.post {
                if (webSocket === socket && !finished) protocol.handle(text)
            }
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            main.post {
                if (webSocket === socket && !finished) protocol.handle(bytes.toByteArray())
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            main.post {
                socketLost(webSocket)
            }
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            main.post {
                DebugLog.log("call", "socket failed", t)
                socketLost(webSocket)
            }
        }
    }

    private fun playUrl(path: String, id: Int) {
        scope.launch {
            try {
                val (url, token) = HaClient.resolve(homeId(), path)
                val file = withContext(Dispatchers.IO) {
                    val request = Request.Builder().url(url).header("Authorization", "Bearer $token").build()
                    Http.client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) error("HTTP ${response.code}")
                        File.createTempFile("announce", ".media", cacheDir).also { f ->
                            f.outputStream().use { response.body.byteStream().copyTo(it) }
                        }
                    }
                }
                audio.playFile(file) { protocol.urlPlayed(id) }
            } catch (e: Exception) {
                log("could not play $path: ${e.message}")
                protocol.urlPlayed(id)
            }
        }
    }

    // endregion
}
