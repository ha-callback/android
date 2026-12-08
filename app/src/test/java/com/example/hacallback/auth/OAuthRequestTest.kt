package com.example.hacallback.auth

import java.net.URI
import java.net.URLDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class OAuthRequestTest {
    // Code verifier and challenge from RFC 7636, appendix B.
    private val request = OAuthRequest(
        baseUrl = "http://192.168.2.6:8123",
        state = "state-1",
        codeVerifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk",
    )

    private fun authorizeParams(): Map<String, String> =
        URI(request.authorizeUrl).rawQuery.split("&").associate {
            val (k, v) = it.split("=", limit = 2)
            k to URLDecoder.decode(v, "UTF-8")
        }

    private fun callback(query: String) = "${OAuthRequest.CALLBACK}?$query"

    @Test
    fun authorizeUrlIsOnTheServersAuthorizePage() {
        assertEquals("/auth/authorize", URI(request.authorizeUrl).path)
    }

    @Test
    fun authorizeUrlSendsTheS256Challenge() {
        val params = authorizeParams()
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", params["code_challenge"])
        assertEquals("S256", params["code_challenge_method"])
    }

    @Test
    fun authorizeUrlNamesTheClientAndRedirect() {
        val params = authorizeParams()
        assertEquals("http://192.168.2.6:8123/", params["client_id"])
        assertEquals("http://192.168.2.6:8123/api/callback/oauth/redirect", params["redirect_uri"])
        assertEquals("state-1", params["state"])
    }

    @Test
    fun codeIsReadFromTheCallback() {
        assertEquals("abc", request.code(callback("code=abc&state=state-1")))
    }

    @Test
    fun mismatchedStateIsRejected() {
        val e = assertThrows(LoginException::class.java) { request.code(callback("code=abc&state=other")) }
        assertEquals("Sign-in response didn't match this request. Please try again.", e.message)
    }

    @Test
    fun missingCodeIsRejected() {
        val e = assertThrows(LoginException::class.java) { request.code(callback("state=state-1")) }
        assertEquals("Home Assistant didn't return a sign-in code.", e.message)
    }

    @Test
    fun errorDescriptionIsShown() {
        val e = assertThrows(LoginException::class.java) {
            request.code(callback("error=access_denied&error_description=Login+cancelled"))
        }
        assertEquals("Login cancelled", e.message)
    }

    @Test
    fun survivesARoundTripThroughJson() {
        assertEquals(request, OAuthRequest.fromJson(request.toJson()))
    }

    @Test
    fun badJsonGivesNull() {
        assertNull(OAuthRequest.fromJson("{}"))
    }

    @Test
    fun createdRequestsAreUnique() {
        val a = OAuthRequest.create("https://ha.local")
        val b = OAuthRequest.create("https://ha.local")
        assertNotEquals(a.state, b.state)
        assertNotEquals(a.codeVerifier, b.codeVerifier)
    }
}
