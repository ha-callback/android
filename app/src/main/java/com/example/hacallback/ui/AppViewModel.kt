package com.example.hacallback.ui

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.hacallback.auth.HaClient
import com.example.hacallback.auth.HaSession
import com.example.hacallback.auth.Home
import com.example.hacallback.auth.HomeStore
import com.example.hacallback.auth.HttpException
import com.example.hacallback.auth.LoginApi
import com.example.hacallback.auth.OAuthRequest
import com.example.hacallback.auth.RegistrationStatus
import com.example.hacallback.auth.ServerAddress
import com.example.hacallback.auth.SignedOutException
import com.example.hacallback.call.CallManager
import com.example.hacallback.debug.DebugLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Signing in to homes (Home Assistant's login page), and each home's registration. */
/** How long Home Assistant waits before ringing with a test call, so there's time to lock the phone. */
const val TEST_CALL_DELAY_SECONDS = 30

class AppViewModel(app: Application) : AndroidViewModel(app) {
    /** The homes this phone is signed in to, in the order they were added. */
    val homes: StateFlow<List<Home>> = HomeStore.homes

    /** How each home's registration went, by local home id. */
    val statuses = MutableStateFlow<Map<String, RegistrationStatus>>(emptyMap())
    val registering = MutableStateFlow<Set<String>>(emptySet())

    /** The home the Call tab calls; remembered. */
    val selectedHomeId = MutableStateFlow(HomeStore.prefs.getString(PREF_SELECTED_HOME, null))

    /** Home Assistant's login page to open in a Custom Tab; the screen clears it once opened. */
    val loginPage = MutableStateFlow<String?>(null)

    val login = LoginModel(
        check = LoginApi::checkServer,
        openLoginPage = { request ->
            HomeStore.prefs.edit().putString(PREF_PENDING_LOGIN, request.toJson()).apply()
            loginPage.value = request.authorizeUrl
        },
        log = { DebugLog.log("login", it) },
    )

    /** Exchanging the sign-in code for tokens. */
    val finishingSignIn = MutableStateFlow(false)

    private val connectivity = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        // A failed registration (relay or Home Assistant unreachable) is retried
        // when a network comes back.
        override fun onAvailable(network: Network) {
            if (statuses.value.values.any { it.failed }) register()
        }
    }

    init {
        connectivity.registerDefaultNetworkCallback(networkCallback)
    }

    override fun onCleared() {
        connectivity.unregisterNetworkCallback(networkCallback)
    }

    /** The home the Call tab calls: the one picked, else the first. */
    fun selectedHome(homes: List<Home>, selected: String?): Home? =
        homes.firstOrNull { it.id == selected } ?: homes.firstOrNull()

    fun selectHome(id: String) {
        selectedHomeId.value = id
        HomeStore.prefs.edit().putString(PREF_SELECTED_HOME, id).apply()
    }

    fun status(home: Home): RegistrationStatus = statuses.value[home.id] ?: RegistrationStatus.NOT_REGISTERED

    fun logInWithHomeAssistant() = login.logInWithHomeAssistant()

    fun signIn() = viewModelScope.launch { login.signIn() }

    /** hacallback://auth-callback?code=...&state=... from Home Assistant's login page. */
    fun completeLogin(link: String) = finishSignIn {
        val request = HomeStore.prefs.getString(PREF_PENDING_LOGIN, null)?.let(OAuthRequest::fromJson)
            ?: throw IllegalStateException("This sign-in has expired. Please log in again.")
        val code = request.code(link)
        HomeStore.prefs.edit().remove(PREF_PENDING_LOGIN).apply()
        LoginApi.exchange(code, request)
    }

    private fun finishSignIn(block: suspend () -> HaSession) = viewModelScope.launch {
        finishingSignIn.value = true
        try {
            val home = HomeStore.add(block(), HaClient.defaultDeviceName(getApplication()))
            // The first home is the one to call; later ones keep the choice.
            if (homes.value.none { it.id == selectedHomeId.value }) selectHome(home.id)
            doRegister(home.id)
        } catch (e: Exception) {
            login.error.value = e.message ?: e.toString()
        } finally {
            finishingSignIn.value = false
        }
    }

    /** Register with every home. */
    fun register() {
        viewModelScope.launch { homes.value.forEach { doRegister(it.id) } }
    }

    fun register(homeId: String) {
        viewModelScope.launch { doRegister(homeId) }
    }

    private suspend fun doRegister(homeId: String) {
        if (homeId in registering.value) return
        registering.update { it + homeId }
        val status = try {
            val result = HaClient.register(getApplication(), homeId)
            HomeStore.home(homeId)?.let { home ->
                HomeStore.update(
                    home.copy(
                        entityId = result.entityId,
                        homeId = result.homeId ?: home.homeId,
                        name = result.homeName ?: home.name,
                        userName = result.userName ?: home.userName,
                    ),
                )
            }
            removeDuplicates(homeId)
            RegistrationStatus.of(result)
        } catch (_: SignedOutException) {
            RegistrationStatus("Signed out", failed = false)
        } catch (e: Exception) {
            RegistrationStatus.of(e)
        } finally {
            registering.update { it - homeId }
        }
        statuses.update { it + (homeId to status) }
    }

    /** The same Home Assistant added twice (e.g. its local and remote address): keep the newest sign-in. */
    private fun removeDuplicates(homeId: String) {
        val instance = HomeStore.home(homeId)?.homeId ?: return
        for (other in homes.value.filter { it.id != homeId && it.homeId == instance }) {
            DebugLog.log("app", "${ServerAddress.host(other.session.baseUrl)} is the same home; removing it")
            HomeStore.remove(other.id)
            if (selectedHomeId.value == other.id) selectHome(homeId)
        }
    }

    /** Rename this phone in a home: saved here, and sent to Home Assistant. */
    fun rename(homeId: String, name: String) {
        val trimmed = name.trim()
        val home = HomeStore.home(homeId) ?: return
        if (trimmed.isEmpty() || trimmed == home.deviceName) return
        HomeStore.update(home.copy(deviceName = trimmed))
        viewModelScope.launch {
            // If it fails, the next registration sends the name.
            runCatching { HaClient.update(homeId, name = trimmed) }
                .onFailure { DebugLog.log("app", "rename failed", it) }
        }
    }

    /** Change this phone's entity id in a home; [onError] gets a message if it can't. */
    fun setEntityId(homeId: String, entityId: String, onError: (String) -> Unit) {
        val wanted = entityId.trim().lowercase()
        val home = HomeStore.home(homeId) ?: return
        if (wanted == home.entityId) return
        if (!wanted.startsWith("assist_satellite.") || wanted.length <= "assist_satellite.".length) {
            return onError("The entity ID must start with assist_satellite., e.g. assist_satellite.kitchen_tablet")
        }
        viewModelScope.launch {
            try {
                val (_, newId) = HaClient.update(homeId, entityId = wanted)
                HomeStore.home(homeId)?.let { HomeStore.update(it.copy(entityId = newId)) }
            } catch (e: HttpException) {
                onError(e.message ?: e.toString())
            } catch (e: Exception) {
                onError(e.message ?: e.toString())
            }
        }
    }

    /**
     * Ask a home to ring this phone in [TEST_CALL_DELAY_SECONDS]; [onScheduled]
     * runs once it has, [onError] gets a message if it can't.
     */
    fun scheduleTestCall(homeId: String, onScheduled: () -> Unit, onError: (String) -> Unit) {
        viewModelScope.launch {
            try {
                HaClient.scheduleTestCall(homeId, TEST_CALL_DELAY_SECONDS)
                DebugLog.log("app", "test call scheduled in $TEST_CALL_DELAY_SECONDS s")
                onScheduled()
            } catch (e: Exception) {
                onError((e.message ?: e.toString()).replaceFirstChar { it.uppercase() })
            }
        }
    }

    /** Sign out of one home: it can no longer call this phone. */
    fun remove(homeId: String) = viewModelScope.launch {
        val home = HomeStore.home(homeId) ?: return@launch
        HaClient.unregister(homeId)
        LoginApi.revoke(home.session)
        HomeStore.remove(homeId)
        statuses.update { it - homeId }
        if (selectedHomeId.value == homeId) homes.value.firstOrNull()?.let { selectHome(it.id) }
        if (homes.value.isEmpty()) {
            HaClient.clearRelayCache()
            // The calls belong to the accounts that left.
            CallManager.history.clear()
        }
    }

    private companion object {
        const val PREF_PENDING_LOGIN = "pending_login"
        const val PREF_SELECTED_HOME = "selected_home_id"
    }
}
