package com.example.hacallback.call

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.telecom.DisconnectCause
import android.telecom.PhoneAccount
import android.telecom.TelecomManager
import androidx.core.content.ContextCompat
import androidx.core.telecom.CallAttributesCompat
import androidx.core.telecom.CallControlScope
import androidx.core.telecom.CallEndpointCompat
import androidx.core.telecom.CallsManager
import com.example.hacallback.CallActivity
import com.example.hacallback.auth.Home
import com.example.hacallback.auth.HomeStore
import com.example.hacallback.auth.SignedOutException
import com.example.hacallback.auth.HaClient
import com.example.hacallback.debug.DebugLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the call screen shows. */
data class CallUiState(
    /** The home's name. */
    val caller: String,
    val phase: Phase,
    /** What the call is about, e.g. "Question". */
    val subject: String? = null,
    val transcript: List<Line> = emptyList(),
    val muted: Boolean = false,
    val speaker: Boolean = false,
    /** When the call connected ([android.os.SystemClock.uptimeMillis]), for the timer. */
    val connectedAt: Long? = null,
    val activity: AssistantActivity = AssistantActivity.IDLE,
    /** The line being read out, for its progress bar. */
    val speech: SpeechProgress? = null,
) {
    enum class Phase { RINGING, CONNECTING, ACTIVE }
    data class Line(val role: String, val text: String)
}

/**
 * Bridges FCM pushes, Android Telecom (via androidx core-telecom, so
 * Bluetooth headsets, cars and watches see a real call), the notification
 * and the call session. One call at a time.
 */
object CallManager {

    private lateinit var app: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var callsManager: CallsManager? = null

    private val _state = MutableStateFlow<CallUiState?>(null)
    val state: StateFlow<CallUiState?> = _state
    lateinit var settings: PrefsCallSettings
        private set
    lateinit var history: CallHistory
        private set
    /** Replays saved audio in the Calls tab. */
    lateinit var clips: ClipPlayer
        private set
    /** Why "Call home" failed, for an alert. */
    val callError = MutableStateFlow<String?>(null)

    private var current: Call? = null

    /** [home]: the local id of the home the call is with, once known (null: none has it). */
    private class Call(
        val callId: String,
        val caller: String,
        var subject: String?,
        val home: Deferred<String?>,
    ) {
        lateinit var session: CallSession
        var telecom: CallControlScope? = null
        var telecomJob: Job? = null
        var ringJob: Job? = null
        var answered = false
        var ended = false
        var endpoints: List<CallEndpointCompat> = emptyList()
    }

    fun init(context: Context) {
        app = context.applicationContext
        settings = PrefsCallSettings(HomeStore.prefs)
        val sealer = AesGcmSealer { AesGcmSealer.keystoreKey() }
        history = CallHistory(
            store = FileCallHistoryStore(java.io.File(app.filesDir, "call-history.sealed"), sealer),
            audio = FileCallAudioStore(java.io.File(app.filesDir, "call-audio"), sealer) { AacEncoder.m4a(it, app.cacheDir) },
            settings = settings,
        )
        clips = ClipPlayer()
        callsManager = runCatching {
            CallsManager(app).apply { registerAppWithTelecom(CallsManager.CAPABILITY_BASELINE) }
        }.onFailure { DebugLog.log("telecom", "unavailable; using notifications only", it) }.getOrNull()
        applyCallLogSetting()
    }

    /** Whether this phone's Phone app lists our calls (see [CallLogSupport]). */
    val callLogSupported: Boolean get() = CallLogSupport.supported() && callsManager != null

    fun setShowsCallsInCallLog(shows: Boolean) {
        settings.showsCallsInCallLog = shows
        applyCallLogSetting()
    }

    /**
     * core-telecom registers our phone account without asking Telecom to log
     * its calls, so register it again with [PhoneAccount.EXTRA_LOG_SELF_MANAGED_CALLS]
     * set to the setting. Calls already in the call log stay there.
     */
    private fun applyCallLogSetting() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || callsManager == null) return
        val shows = settings.showsCallsInCallLog
        runCatching {
            val account = TelecomAccount.registered(callsManager!!) ?: error("no phone account")
            val extras = android.os.Bundle(account.extras ?: android.os.Bundle())
            extras.putBoolean(PhoneAccount.EXTRA_LOG_SELF_MANAGED_CALLS, shows)
            app.getSystemService(TelecomManager::class.java)
                .registerPhoneAccount(PhoneAccount.Builder(account).setExtras(extras).build())
            DebugLog.log("telecom", "calls in the call log: $shows")
        }.onFailure { DebugLog.log("telecom", "could not change the call log setting", it) }
    }

    // region Incoming

    fun incoming(
        callId: String,
        caller: String,
        subject: String?,
        pushHomeId: String?,
        ringTimeoutSeconds: Int,
    ) = scope.launch {
        // Which home is calling is worked out while it rings.
        val home = scope.async { HaClient.findHome(pushHomeId, callId) }
        if (current != null) {
            home.await()?.let { HaClient.decline(it, callId, "busy") }
            return@launch
        }
        val call = Call(callId, caller, subject, home)
        current = call
        call.session = CallSession(app, callId, homeIdOf(call), sessionListener(call))
        history.start(callId, caller)
        clips.stop()
        _state.value = CallUiState(caller, CallUiState.Phase.RINGING, subject = subject)

        // Connect while ringing so Home Assistant can stop the ringing if
        // another phone answers first.
        call.session.connect()
        val ringMs = ringTimeoutSeconds * 1000L
        Notifications.showIncoming(app, caller, subject, ringMs)
        call.ringJob = scope.launch {
            delay(ringMs)
            if (!call.answered) finish(call, "missed", notifyServer = true)
        }
        call.telecomJob = scope.launch { addToTelecom(call) }
    }

    private suspend fun addToTelecom(call: Call, outgoing: Boolean = false) {
        val manager = callsManager ?: return
        val attributes = CallAttributesCompat(
            CallDisplay.name(call.caller, call.subject),
            Uri.fromParts("hacallback", call.caller, null), // shown in the call log
            if (outgoing) CallAttributesCompat.DIRECTION_OUTGOING else CallAttributesCompat.DIRECTION_INCOMING,
            CallAttributesCompat.CALL_TYPE_AUDIO_CALL,
        )
        try {
            manager.addCall(
                attributes,
                onAnswer = { answer(fromTelecom = true) },
                onDisconnect = { finishFromTelecom(call) },
                onSetActive = {},
                onSetInactive = {},
            ) {
                call.telecom = this
                launch { isMuted.collect { muted -> setMuted(muted, fromTelecom = true) } }
                launch { availableEndpoints.collect { call.endpoints = it } }
                launch {
                    currentCallEndpoint.collect { endpoint ->
                        _state.update { it?.copy(speaker = endpoint.type == CallEndpointCompat.TYPE_SPEAKER) }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e // The call ended.
        } catch (e: Exception) {
            DebugLog.log("telecom", "could not add the call", e)
        }
    }

    // endregion

    // region Outgoing

    /** "Call home": Home Assistant's assistant, until either side hangs up. */
    fun callHome(home: Home) = scope.launch {
        if (current != null) return@launch
        DebugLog.log("telecom", "Call home: starting outgoing call to ${home.title}")
        val callId = try {
            HaClient.startCall(home.id)
        } catch (e: Exception) {
            DebugLog.log("telecom", "outgoing call failed", e)
            callError.value = "Couldn't call ${home.title}: ${e.message ?: e}"
            return@launch
        }
        if (current != null) return@launch
        val call = Call(callId, home.title, subject = null, home = CompletableDeferred(home.id))
        current = call
        call.session = CallSession(app, callId, homeIdOf(call), sessionListener(call))
        history.start(callId, call.caller, outgoing = true)
        clips.stop()
        _state.value = CallUiState(call.caller, CallUiState.Phase.CONNECTING)
        call.answered = true
        CallService.start(app, call.caller)
        try {
            call.session.answer()
        } catch (e: Exception) {
            DebugLog.log("call", "could not start audio", e)
            finish(call, "failed", notifyServer = true)
            return@launch
        }
        call.telecomJob = scope.launch { addToTelecom(call, outgoing = true) }
        app.startActivity(Intent(app, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    // endregion

    // region User actions

    val microphoneAllowed: Boolean
        get() = ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    fun answer(fromTelecom: Boolean = false) {
        val call = current ?: return
        if (call.answered || call.ended) return
        call.answered = true
        call.ringJob?.cancel()
        Notifications.cancelIncoming(app)
        _state.update { it?.copy(phase = CallUiState.Phase.CONNECTING) }
        CallService.start(app, call.caller)
        if (!fromTelecom) {
            call.telecom?.let { scope.launch { it.answer(CallAttributesCompat.CALL_TYPE_AUDIO_CALL) } }
        }
        try {
            call.session.answer()
        } catch (e: Exception) {
            DebugLog.log("call", "could not start audio", e)
            finish(call, "failed", notifyServer = true)
            return
        }
        if (fromTelecom) {
            // Answered from a headset or watch: bring up the call screen.
            app.startActivity(
                Intent(app, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    fun decline() {
        val call = current ?: return
        if (!call.answered) finish(call, "declined", notifyServer = true) else hangUp()
    }

    fun hangUp() {
        val call = current ?: return
        finish(call, "local", notifyServer = true)
    }

    fun setMuted(muted: Boolean, fromTelecom: Boolean = false) {
        val call = current ?: return
        call.session.muted = muted
        _state.update { it?.copy(muted = muted) }
        if (!fromTelecom) {
            // Keep Telecom's view (and headsets) in step when possible.
            @Suppress("DEPRECATION")
            app.getSystemService(AudioManager::class.java).isMicrophoneMute = muted
        }
    }

    fun toggleSpeaker() {
        val call = current ?: return
        val wantSpeaker = !(state.value?.speaker ?: false)
        val telecom = call.telecom
        val target = call.endpoints.firstOrNull {
            it.type == if (wantSpeaker) CallEndpointCompat.TYPE_SPEAKER else CallEndpointCompat.TYPE_EARPIECE
        }
        if (telecom != null && target != null) {
            scope.launch { telecom.requestEndpointChange(target) }
        } else {
            val audio = app.getSystemService(AudioManager::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (wantSpeaker) {
                    audio.availableCommunicationDevices
                        .firstOrNull { it.type == android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                        ?.let(audio::setCommunicationDevice)
                } else {
                    audio.clearCommunicationDevice()
                }
            } else {
                @Suppress("DEPRECATION")
                audio.isSpeakerphoneOn = wantSpeaker
            }
            _state.update { it?.copy(speaker = wantSpeaker) }
        }
    }

    // endregion

    // region Ending

    private fun homeIdOf(call: Call): suspend () -> String = {
        call.home.await() ?: throw SignedOutException()
    }

    private fun sessionListener(call: Call) = object : CallSession.Listener {
        override fun onRemoteEnd(reason: String) = finish(call, reason, notifyServer = false)

        override fun onTranscript(role: String, text: String) {
            _state.update { it?.copy(transcript = it.transcript + CallUiState.Line(role, text)) }
            history.addLine(call.callId, role, text)
        }

        override fun onLineAudio(index: Int, audio: RecordedAudio) = history.addAudio(call.callId, index, audio)

        override fun onActivity(activity: AssistantActivity) {
            _state.update { it?.copy(activity = activity) }
        }

        override fun onCallInfo(info: CallInfo) {
            history.setInfo(call.callId, info)
            // An older relay drops the subject from the push; show it now.
            if (call.subject == null && info.subject != null) {
                call.subject = info.subject
                if (current === call) _state.update { it?.copy(subject = info.subject) }
            }
        }

        override fun onSpeech(progress: SpeechProgress?) {
            _state.update { it?.copy(speech = progress) }
        }

        override fun onConnected() {
            _state.update {
                it?.copy(phase = CallUiState.Phase.ACTIVE, connectedAt = it.connectedAt ?: android.os.SystemClock.uptimeMillis())
            }
            call.telecom?.let { scope.launch { it.setActive() } }
        }
    }

    /** Telecom ended the call (e.g. declined from a watch or car). */
    private fun finishFromTelecom(call: Call) {
        if (call.ended) return
        call.telecom = null // already disconnected
        finish(call, if (call.answered) "local" else "declined", notifyServer = true)
    }

    /**
     * End the call everywhere. [reason]: declined, missed, local, remote,
     * answered_elsewhere, failed. [notifyServer]: tell Home Assistant (false
     * when Home Assistant ended it).
     */
    private fun finish(call: Call, reason: String, notifyServer: Boolean) {
        if (call.ended) return
        call.ended = true
        DebugLog.log("call", "ended: $reason")
        call.ringJob?.cancel()

        if (notifyServer) {
            when {
                !call.answered -> {
                    val serverReason = if (reason == "missed") "missed" else "declined"
                    call.session.decline(serverReason)
                    // Also over HTTP, in case the socket isn't connected.
                    scope.launch { call.home.await()?.let { HaClient.decline(it, call.callId, serverReason) } }
                }
                else -> call.session.hangUp()
            }
        }

        call.telecom?.let { telecom ->
            val cause = when (reason) {
                "declined" -> DisconnectCause.REJECTED
                "missed" -> DisconnectCause.MISSED
                "local" -> DisconnectCause.LOCAL
                "answered_elsewhere" -> DisconnectCause.ANSWERED_ELSEWHERE
                "failed" -> DisconnectCause.ERROR
                else -> DisconnectCause.REMOTE
            }
            scope.launch {
                runCatching { telecom.disconnect(DisconnectCause(cause)) }
                call.telecomJob?.cancel()
            }
        }

        Notifications.cancelIncoming(app)
        CallService.stop(app)
        history.end(call.callId)
        _state.value = null
        if (current === call) current = null
    }

    // endregion
}
