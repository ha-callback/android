package com.example.hacallback.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerAddressTest {
    @Test
    fun withoutSchemeTriesHttpsThenHttp() {
        assertEquals(
            listOf("https://192.168.2.6:8123", "http://192.168.2.6:8123"),
            ServerAddress.candidates("192.168.2.6:8123"),
        )
    }

    @Test
    fun typedSchemeIsTheOnlyCandidate() {
        assertEquals(listOf("http://ha.local:8123"), ServerAddress.candidates("http://ha.local:8123/"))
    }

    @Test
    fun blankTextHasNoCandidates() {
        assertEquals(emptyList<String>(), ServerAddress.candidates("   "))
    }

    @Test
    fun otherSchemesAreRejected() {
        assertNull(ServerAddress.normalize("ftp://ha.local"))
    }

    @Test
    fun normalizeDefaultsToHttp() {
        assertEquals("http://ha.local:8123", ServerAddress.normalize(" ha.local:8123/ "))
    }

    @Test
    fun clientIdIsTheOriginWithASlash() {
        assertEquals("https://ha.example.com:8443/", ServerAddress.clientId("https://ha.example.com:8443"))
    }

    @Test
    fun redirectUriIsTheIntegrationsEndpoint() {
        assertEquals(
            "https://ha.example.com/api/callback/oauth/redirect",
            ServerAddress.redirectUri("https://ha.example.com"),
        )
    }

    @Test
    fun onlyHttpIsInsecure() {
        assertTrue(ServerAddress.isInsecure("http://ha.local"))
        assertFalse(ServerAddress.isInsecure("https://ha.local"))
    }
}
