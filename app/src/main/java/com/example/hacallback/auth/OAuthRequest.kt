package com.example.hacallback.auth

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import org.json.JSONObject

/**
 * Sign-in on Home Assistant's own login page: OAuth 2.0 authorization code
 * with PKCE (S256), same as the iOS app. The page opens in a Custom Tab; the
 * Callback integration's redirect endpoint forwards the result to
 * hacallback://auth-callback, which MainActivity receives.
 */
data class OAuthRequest(val baseUrl: String, val state: String, val codeVerifier: String) {
    val authorizeUrl: String
        get() {
            val challenge = base64Url(MessageDigest.getInstance("SHA-256").digest(codeVerifier.toByteArray()))
            val query = listOf(
                "response_type" to "code",
                "client_id" to ServerAddress.clientId(baseUrl),
                "redirect_uri" to ServerAddress.redirectUri(baseUrl),
                "state" to state,
                "code_challenge" to challenge,
                "code_challenge_method" to "S256",
            ).joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }
            return "$baseUrl/auth/authorize?$query"
        }

    /** The authorization code from the redirect, after checking it's for this request. */
    fun code(callback: String): String {
        val params = query(callback)
        params["error"]?.let { throw LoginException(params["error_description"] ?: "Sign-in failed: $it") }
        if (params["state"] != state) throw LoginException("Sign-in response didn't match this request. Please try again.")
        return params["code"] ?: throw LoginException("Home Assistant didn't return a sign-in code.")
    }

    /** Kept while the login page is open, in case Android stops the app meanwhile. */
    fun toJson(): String = JSONObject()
        .put("baseUrl", baseUrl).put("state", state).put("codeVerifier", codeVerifier).toString()

    companion object {
        const val CALLBACK = "hacallback://auth-callback"

        fun create(baseUrl: String, random: SecureRandom = SecureRandom()): OAuthRequest {
            fun randomString() = base64Url(ByteArray(32).also(random::nextBytes))
            return OAuthRequest(baseUrl, randomString(), randomString())
        }

        fun fromJson(text: String): OAuthRequest? = runCatching {
            JSONObject(text).run { OAuthRequest(getString("baseUrl"), getString("state"), getString("codeVerifier")) }
        }.getOrNull()

        private fun base64Url(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

        private fun query(url: String): Map<String, String> {
            val raw = runCatching { URI(url).rawQuery }.getOrNull() ?: return emptyMap()
            return raw.split("&").filter { it.isNotEmpty() }.associate { part ->
                val (k, v) = part.split("=", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
                URLDecoder.decode(k, "UTF-8") to URLDecoder.decode(v, "UTF-8")
            }
        }
    }
}

/** A sign-in problem to show as it is. */
class LoginException(message: String) : Exception(message)
