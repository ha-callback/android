package com.example.hacallback.status

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Problems on our side that users should know about, set remotely (see
 * RemoteFlags). Shown as a dialog, a badge on the Home tab and a banner at
 * the top of Home.
 */
class ServiceStatus {
    private val _relayOutage = MutableStateFlow(false)

    /** Callback's push relay is having an outage: calls may not ring. */
    val relayOutage: StateFlow<Boolean> = _relayOutage.asStateFlow()

    /** The dialog, shown on launch (and when an outage starts while the app is open) until dismissed. */
    val showOutageAlert = MutableStateFlow(false)

    fun setRelayOutage(outage: Boolean) {
        if (outage && !_relayOutage.value) showOutageAlert.value = true
        _relayOutage.value = outage
        if (!outage) showOutageAlert.value = false
    }

    companion object {
        /** The app's status. */
        val shared = ServiceStatus()

        const val OUTAGE_TITLE = "Calls may not ring"
        const val OUTAGE_MESSAGE = "Callback is affected by an outage, so calls from Home Assistant may not " +
            "ring right now. We're working on it."
    }
}
