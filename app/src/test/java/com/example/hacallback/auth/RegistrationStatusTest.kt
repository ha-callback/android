package com.example.hacallback.auth

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RegistrationStatusTest {
    private fun registered(relayHost: String? = "relay.example.net", relayError: String? = null) =
        Registration(entityId = "assist_satellite.phone", relayHost = relayHost, relayError = relayError, hasPushToken = true)

    @Test
    fun readyWhenTheRelayAnswered() {
        val status = RegistrationStatus.of(registered())
        assertEquals("Ready to receive calls", status.text)
        assertFalse(status.failed)
    }

    @Test
    fun keepsTheEntityId() {
        assertEquals("assist_satellite.phone", RegistrationStatus.of(registered()).entityId)
    }

    @Test
    fun relayErrorFailsAndNamesTheRelay() {
        val status = RegistrationStatus.of(registered(relayError = "timeout"))
        assertTrue(status.failed)
        assertTrue(status.text, status.text.contains("relay.example.net"))
    }

    @Test
    fun noPushTokenIsNotAFailure() {
        val status = RegistrationStatus.of(Registration(hasPushToken = false))
        assertEquals("Registered, but push isn't set up (no Firebase config)", status.text)
        assertFalse(status.failed)
    }

    @Test
    fun withoutARelayHomeAssistantPushesItself() {
        assertEquals("Ready to receive calls", RegistrationStatus.of(registered(relayHost = null)).text)
    }

    @Test
    fun missingIntegrationAsksToInstallIt() {
        val status = RegistrationStatus.of(HttpException(404, "Not found"))
        assertEquals("Install the Callback integration in Home Assistant", status.text)
        assertTrue(status.failed)
    }

    @Test
    fun otherErrorsFailWithTheirMessage() {
        val status = RegistrationStatus.of(IOException("network down"))
        assertEquals("Registration failed: network down", status.text)
        assertTrue(status.failed)
    }
}
