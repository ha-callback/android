package com.example.hacallback.ui

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.hacallback.auth.HaClient
import com.example.hacallback.auth.HaSession
import com.example.hacallback.auth.LoginApi
import com.example.hacallback.auth.OAuthRequest
import com.example.hacallback.auth.RegistrationStatus
import com.example.hacallback.auth.SignedOutException
import com.example.hacallback.auth.TokenStore
import com.example.hacallback.call.CallManager
import com.example.hacallback.debug.DebugLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Signing in (Home Assistant's login page or QR pairing) and registration status. */
class AppViewModel(app: Application) : AndroidViewModel(app) {
    val session: StateFlow<HaSession?> = TokenStore.session

    val registration = MutableStateFlow(RegistrationStatus.NOT_REGISTERED)
    val registering = MutableStateFlow(false)
    val deviceName = MutableStateFlow(HaClient.deviceName(app))

    /** Home Assistant's login page to open in a Custom Tab; the screen clears it once opened. */
    val loginPage = MutableStateFlow<String?>(null)

    val login = LoginModel(
        check = LoginApi::checkServer,
        openLoginPage = { request ->
            TokenStore.prefs.edit().putString(PREF_PENDING_LOGIN, request.toJson()).apply()
            loginPage.value = request.authorizeUrl
        },
        log = { DebugLog.log("login", it) },
    )

    /** Exchanging the sign-in code or pairing code for tokens. */
    val finishingSignIn = MutableStateFlow(false)

    private val connectivity = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        // A failed registration (relay or Home Assistant unreachable) is retried
        // when a network comes back.
        override fun onAvailable(network: Network) {
            if (registration.value.failed && session.value != null) register()
        }
    }

    init {
        connectivity.registerDefaultNetworkCallback(networkCallback)
    }

    override fun onCleared() {
        connectivity.unregisterNetworkCallback(networkCallback)
    }

    fun logInWithHomeAssistant() = login.logInWithHomeAssistant()

    fun signIn() = viewModelScope.launch { login.signIn() }

    /** hacallback://auth-callback?code=...&state=... from Home Assistant's login page. */
    fun completeLogin(link: String) = finishSignIn {
        val request = TokenStore.prefs.getString(PREF_PENDING_LOGIN, null)?.let(OAuthRequest::fromJson)
            ?: throw IllegalStateException("This sign-in has expired. Please log in again.")
        val code = request.code(link)
        TokenStore.prefs.edit().remove(PREF_PENDING_LOGIN).apply()
        LoginApi.exchange(code, request)
    }

    /** hacallback://pair?url=...&code=... from the QR code. */
    fun pair(link: String) = finishSignIn {
        val (url, code) = LoginApi.parsePairingLink(link)
            ?: throw IllegalArgumentException("That isn't a Callback pairing code.")
        LoginApi.pair(url, code)
    }

    private fun finishSignIn(block: suspend () -> HaSession) = viewModelScope.launch {
        finishingSignIn.value = true
        try {
            TokenStore.set(block())
            doRegister()
        } catch (e: Exception) {
            login.error.value = e.message ?: e.toString()
        } finally {
            finishingSignIn.value = false
        }
    }

    fun register() {
        viewModelScope.launch { doRegister() }
    }

    private suspend fun doRegister() {
        if (session.value == null || registering.value) return
        registering.value = true
        registration.value = try {
            RegistrationStatus.of(HaClient.register(getApplication()))
        } catch (_: SignedOutException) {
            RegistrationStatus.NOT_REGISTERED
        } catch (e: Exception) {
            RegistrationStatus.of(e)
        } finally {
            registering.value = false
        }
    }

    fun setDeviceName(name: String) {
        deviceName.value = name
        HaClient.setDeviceName(name)
    }

    fun signOut() = viewModelScope.launch {
        HaClient.unregister()
        TokenStore.session.value?.let { LoginApi.revoke(it) }
        TokenStore.set(null)
        HaClient.clearRelayCache()
        CallManager.history.clear()
        registration.value = RegistrationStatus.NOT_REGISTERED
    }

    private companion object {
        const val PREF_PENDING_LOGIN = "pending_login"
    }
}
