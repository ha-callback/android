package com.example.hacallback.ui

import com.example.hacallback.auth.HttpException
import com.example.hacallback.auth.OAuthRequest
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LoginModelTest {
    /** A model whose server check fails for the given addresses; records the login pages it opens. */
    private class Harness(vararg errors: Pair<String, Exception>) {
        val opened = mutableListOf<OAuthRequest>()
        private val failures = errors.toMap()
        val model = LoginModel(check = { url -> failures[url]?.let { throw it } }, openLoginPage = { opened += it })

        fun signIn(text: String) = runBlocking {
            model.serverText.value = text
            model.signIn()
        }
    }

    @Test
    fun httpsOpensTheLoginPage() {
        val h = Harness()
        h.signIn("ha.example.com")
        assertEquals(listOf("https://ha.example.com"), h.opened.map { it.baseUrl })
    }

    @Test
    fun httpAsksFirst() {
        val h = Harness("https://192.168.2.6:8123" to IOException("refused"))
        h.signIn("192.168.2.6:8123")
        assertEquals("http://192.168.2.6:8123", h.model.insecureServer.value)
        assertTrue(h.opened.isEmpty())
    }

    @Test
    fun continuingWithHttpOpensTheLoginPage() {
        val h = Harness()
        h.model.continueInsecure("http://192.168.2.6:8123")
        assertEquals(listOf("http://192.168.2.6:8123"), h.opened.map { it.baseUrl })
        assertNull(h.model.insecureServer.value)
    }

    @Test
    fun cancellingHttpOpensNothing() {
        val h = Harness()
        h.model.insecureServer.value = "http://192.168.2.6:8123"
        h.model.cancelInsecure()
        assertNull(h.model.insecureServer.value)
        assertTrue(h.opened.isEmpty())
    }

    @Test
    fun emptyAddressAsksForOne() {
        val h = Harness()
        h.signIn("  ")
        assertEquals("Enter your Home Assistant's address, for example homeassistant.local:8123.", h.model.error.value)
    }

    @Test
    fun unreachableServerSaysSo() {
        val h = Harness(
            "https://ha.local" to IOException("refused"),
            "http://ha.local" to IOException("refused"),
        )
        h.signIn("ha.local")
        assertTrue(h.model.error.value!!.startsWith("Couldn't reach Home Assistant at ha.local."))
    }

    @Test
    fun missingIntegrationShowsTheServersAnswer() {
        val h = Harness("https://ha.local" to HttpException(404, "No Callback integration"))
        h.signIn("ha.local")
        assertEquals("No Callback integration", h.model.error.value)
    }

    @Test
    fun signingInHidesThePromptAndFinishes() {
        val h = Harness()
        h.model.logInWithHomeAssistant()
        assertTrue(h.model.askingForServer.value)
        h.signIn("ha.example.com")
        assertFalse(h.model.askingForServer.value)
        assertFalse(h.model.signingIn.value)
    }
}
