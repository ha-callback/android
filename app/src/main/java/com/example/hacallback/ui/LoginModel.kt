package com.example.hacallback.ui

import com.example.hacallback.auth.HttpException
import com.example.hacallback.auth.OAuthRequest
import com.example.hacallback.auth.ServerAddress
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * "Log in with Home Assistant": ask for the address, find the server (https
 * first, then http, when no scheme was typed), warn before using http, then
 * open Home Assistant's own login page. Same behaviour as the iOS app.
 */
class LoginModel(
    /** Throws [IOException] when the server can't be reached, [HttpException] when it answers wrongly. */
    private val check: suspend (String) -> Unit,
    /** Show Home Assistant's login page for this request. */
    private val openLoginPage: (OAuthRequest) -> Unit,
    private val log: (String) -> Unit = {},
) {
    /** The address typed into the prompt; kept after a failed attempt. */
    val serverText = MutableStateFlow("")
    /** The address prompt is showing. */
    val askingForServer = MutableStateFlow(false)
    /** Looking for the server. */
    val signingIn = MutableStateFlow(false)
    /** Why logging in failed, for an alert. */
    val error = MutableStateFlow<String?>(null)
    /** Home Assistant only answers over http (or http:// was typed): confirm first. */
    val insecureServer = MutableStateFlow<String?>(null)

    fun logInWithHomeAssistant() {
        askingForServer.value = true
    }

    /** Continue from the address prompt. */
    suspend fun signIn() {
        if (signingIn.value) return
        askingForServer.value = false
        val candidates = ServerAddress.candidates(serverText.value)
        if (candidates.isEmpty()) {
            error.value = "Enter your Home Assistant's address, for example $EXAMPLE."
            return
        }
        signingIn.value = true
        val url = try {
            ServerAddress.find(candidates, check, log)
        } catch (e: Exception) {
            error.value = message(e, candidates.first())
            return
        } finally {
            signingIn.value = false
        }
        if (ServerAddress.isInsecure(url)) insecureServer.value = url else open(url)
    }

    /** The person chose to log in over http anyway. */
    fun continueInsecure(url: String) {
        insecureServer.value = null
        open(url)
    }

    fun cancelInsecure() {
        insecureServer.value = null
    }

    private fun open(url: String) = openLoginPage(OAuthRequest.create(url))

    companion object {
        const val EXAMPLE = "homeassistant.local:8123"

        /** The warning before logging in over http. */
        fun insecureWarning(url: String) =
            "${ServerAddress.host(url)} only answers over http, which isn't encrypted. People on the same " +
                "network could see your login and what's said on calls. Use https if you can, for example " +
                "Home Assistant Cloud or a reverse proxy."

        fun message(error: Exception, url: String): String = when (error) {
            is HttpException -> error.message ?: "Home Assistant answered with HTTP ${error.status}"
            is IOException ->
                "Couldn't reach Home Assistant at ${ServerAddress.host(url)}. If that's a local address, " +
                    "connect this phone to the same network; away from home, use your remote URL."
            else -> error.message ?: error.toString()
        }
    }
}
