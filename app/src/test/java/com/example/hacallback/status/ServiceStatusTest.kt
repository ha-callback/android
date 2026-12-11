package com.example.hacallback.status

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The relay outage flag from Remote Config. */
class ServiceStatusTest {
    @Test
    fun outageStartingShowsTheAlert() {
        val status = ServiceStatus()
        status.setRelayOutage(true)
        assertTrue(status.relayOutage.value)
        assertTrue(status.showOutageAlert.value)
    }

    @Test
    fun dismissedAlertStaysDismissedWhileTheOutageLasts() {
        val status = ServiceStatus()
        status.setRelayOutage(true)
        status.showOutageAlert.value = false
        status.setRelayOutage(true) // fetched again, unchanged
        assertFalse(status.showOutageAlert.value)
    }

    @Test
    fun outageEndingClearsEverything() {
        val status = ServiceStatus()
        status.setRelayOutage(true)
        status.setRelayOutage(false)
        assertFalse(status.relayOutage.value)
        assertFalse(status.showOutageAlert.value)
    }

    @Test
    fun noOutageNoAlert() {
        val status = ServiceStatus()
        status.setRelayOutage(false)
        assertFalse(status.showOutageAlert.value)
    }
}
