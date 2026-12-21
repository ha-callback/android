package com.example.hacallback.auth

import android.content.Context
import android.os.Build
import android.provider.Settings
import com.example.hacallback.BuildConfig
import com.example.hacallback.debug.DebugLog
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject

/** Calls to the Callback integration and to the push relay. */
object HaClient {
    private val prefs get() = HomeStore.prefs

    /** Stable id for this install, used as the Home Assistant device id. */
    val deviceId: String
        get() = prefs.getString("device_id", null)
            ?: UUID.randomUUID().toString().also { prefs.edit().putString("device_id", it).apply() }

    /** This phone's name for homes added from now on (each home keeps its own). */
    fun defaultDeviceName(context: Context): String = prefs.getString("device_name", null)
        ?: Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
        ?: Build.MODEL

    /** FCM token, or null when Firebase isn't configured in this build. */
    suspend fun fcmToken(context: Context): String? {
        if (FirebaseApp.getApps(context).isEmpty()) {
            DebugLog.log("push", "Firebase isn't set up in this build; no push token")
            return null
        }
        return runCatching { FirebaseMessaging.getInstance().token.await() }
            .onFailure { DebugLog.log("push", "couldn't get a push token", it) }
            .getOrNull()
    }

    /**
     * Register (or refresh) this phone in Home Assistant. A relay that doesn't
     * answer doesn't stop it: the phone is added without push (see
     * [Registration.relayError]) and a later registration fixes it.
     */
    suspend fun register(context: Context, homeId: String, fcmToken: String? = null): Registration {
        val session = HomeStore.valid(homeId)
        val token = fcmToken ?: fcmToken(context)
        val body = JSONObject()
            .put("device_id", deviceId)
            .put("name", HomeStore.home(homeId)?.deviceName ?: defaultDeviceName(context))
            .put("platform", "android")
            .put("manufacturer", Build.MANUFACTURER.replaceFirstChar { it.uppercase() })
            .put("model", Build.MODEL)
            .put("model_id", Build.DEVICE)
            .put("os_version", "Android ${Build.VERSION.RELEASE}")
            .put("app_version", BuildConfig.VERSION_NAME)
        val info = homeInfo(session)
        var result = Registration(
            hasPushToken = token != null,
            homeId = info?.text("home_id"),
            homeName = info?.text("home_name"),
            userName = info?.text("user_name"),
        )
        if (token != null) {
            val relayUrl = relayUrl(info)
            if (relayUrl == null) {
                // Home Assistant has its own Firebase service account (own
                // build): it sends the push itself, like APNs for iOS.
                body.put("fcm_token", token)
            } else {
                result = result.copy(relayHost = ServerAddress.host(relayUrl))
                try {
                    val (pushUrl, relayToken) = Relay.registration(relayUrl, token)
                    body.put("push_url", pushUrl).put("relay_token", relayToken)
                } catch (e: Exception) {
                    result = result.copy(relayError = e.message ?: e.toString())
                }
            }
        }
        DebugLog.log(
            "register",
            "push token: ${if (token != null) "yes" else "none"}, relay: ${result.relayHost ?: "none"}" +
                (result.relayError?.let { " (failed: $it)" } ?: ""),
        )
        val reply = Http.send("${session.baseUrl}/api/callback/devices", json = body, bearer = session.accessToken)
        return result.copy(entityId = (reply as? JSONObject)?.optString("entity_id")?.ifEmpty { null })
    }

    /**
     * The push relay to register with: the one Home Assistant asks for, or
     * this build's default. Android always needs one (Home Assistant can't
     * send to FCM itself). Only https.
     */
    private fun relayUrl(info: JSONObject?): String? {
        val fromHomeAssistant = info?.text("relay_url")
        val url = (fromHomeAssistant ?: BuildConfig.RELAY_URL.ifEmpty { null })?.trimEnd('/') ?: return null
        if (!url.startsWith("https://") || url.contains("example.com")) return null
        return url
    }

    /** What `GET /api/callback/devices` says about the home; null if it couldn't be asked. */
    private suspend fun homeInfo(session: HaSession): JSONObject? = runCatching {
        Http.send("${session.baseUrl}/api/callback/devices", method = "GET", bearer = session.accessToken)
    }.getOrNull() as? JSONObject

    private fun JSONObject.text(key: String) = optString(key).takeIf { has(key) && !isNull(key) && it.isNotEmpty() }

    /** Rename this phone, or change its assist satellite's entity id, in a home. */
    suspend fun update(homeId: String, name: String? = null, entityId: String? = null): Pair<String?, String?> {
        val s = HomeStore.valid(homeId)
        val body = JSONObject().putOpt("name", name).putOpt("entity_id", entityId)
        val reply = try {
            Http.send("${s.baseUrl}/api/callback/devices/$deviceId", method = "PATCH", json = body, bearer = s.accessToken)
        } catch (e: HttpException) {
            throw if (e.status == 405) {
                HttpException(405, "update the Callback integration in Home Assistant (0.17.0 or newer) to change this here")
            } else {
                e
            }
        } as? JSONObject
        return reply?.text("name") to reply?.text("entity_id")
    }

    /** This home is placing [callId] (for a push that doesn't say which home). */
    suspend fun hasCall(homeId: String, callId: String): Boolean {
        val s = runCatching { HomeStore.valid(homeId) }.getOrNull() ?: return false
        // A plain GET of the call's socket: Home Assistant answers 404 for a
        // call it doesn't have, and refuses the non-WebSocket request otherwise.
        val request = Request.Builder().url("${s.baseUrl}/api/callback/calls/$callId/ws")
            .header("Authorization", "Bearer ${s.accessToken}").build()
        val status = runCatching {
            withContext(Dispatchers.IO) { Http.client.newCall(request).execute().use { it.code } }
        }.getOrNull() ?: return false
        return status != 404 && status != 401 && status != 403
    }

    /**
     * The home an incoming call is from: the one whose Home Assistant id the
     * push names, the only home, or (for a push from an older relay without
     * `home_id`) the home that has the call. Null if none has it.
     */
    suspend fun findHome(pushHomeId: String?, callId: String): String? {
        val homes = HomeStore.homes.value
        homes.firstOrNull { pushHomeId != null && it.homeId == pushHomeId }?.let { return it.id }
        if (homes.size == 1) return homes.first().id
        DebugLog.log("push", "call for ${if (pushHomeId == null) "an unnamed home" else "an unknown home"}; asking ${homes.size} homes")
        return coroutineScope {
            homes.map { home -> async { home.id.takeIf { hasCall(home.id, callId) } } }.awaitAll().firstOrNull { it != null }
        }
    }

    suspend fun unregister(homeId: String) {
        val s = runCatching { HomeStore.valid(homeId) }.getOrNull() ?: return
        runCatching {
            Http.send("${s.baseUrl}/api/callback/devices/$deviceId", method = "DELETE", bearer = s.accessToken)
        }
    }

    /** Ask Home Assistant to start a call with this phone ("Call home"); returns the call id. */
    suspend fun startCall(homeId: String): String {
        val s = HomeStore.valid(homeId)
        val reply = try {
            Http.send("${s.baseUrl}/api/callback/calls", json = JSONObject().put("device_id", deviceId), bearer = s.accessToken)
        } catch (e: HttpException) {
            throw when {
                e.status == 404 && e.message == "Unknown device" -> HttpException(
                    404,
                    "this phone isn't registered with Home Assistant. Reopen the app to register it, then try again",
                )
                e.status == 404 || e.status == 405 -> HttpException(
                    e.status,
                    "update the Callback integration in Home Assistant (0.5.0 or newer), then open this app again",
                )
                else -> e
            }
        }
        return (reply as? JSONObject)?.optString("call_id")?.ifEmpty { null }
            ?: throw HttpException(0, "Unexpected response")
    }

    /**
     * Ask Home Assistant to ring this phone with a test call after [delay]
     * seconds (integration 1.1+). A new request replaces a waiting one.
     */
    suspend fun scheduleTestCall(homeId: String, delay: Int) {
        val s = HomeStore.valid(homeId)
        try {
            Http.send(
                "${s.baseUrl}/api/callback/devices/$deviceId/test_call",
                json = JSONObject().put("delay", delay),
                bearer = s.accessToken,
            )
        } catch (e: HttpException) {
            throw testCallError(e)
        }
    }

    /** What to tell the user when Home Assistant refuses a test call. */
    internal fun testCallError(e: HttpException): HttpException = when {
        e.status == 404 && e.message == "Unknown device" -> HttpException(
            404,
            "this phone isn't registered with Home Assistant. Reopen the app to register it, then try again",
        )
        e.status == 404 || e.status == 405 -> HttpException(
            e.status,
            "update the Callback integration in Home Assistant (1.1.0 or newer), then try again",
        )
        else -> e
    }

    suspend fun decline(homeId: String, callId: String, reason: String) {
        val s = runCatching { HomeStore.valid(homeId) }.getOrNull() ?: return
        runCatching {
            Http.send("${s.baseUrl}/api/callback/calls/$callId/decline?reason=$reason", bearer = s.accessToken)
        }
    }

    suspend fun callSocketRequest(homeId: String, callId: String): Request {
        val s = HomeStore.valid(homeId)
        val url = "${s.baseUrl}/api/callback/calls/$callId/ws"
            .replaceFirst("https://", "wss://").replaceFirst("http://", "ws://")
        return Request.Builder().url(url).header("Authorization", "Bearer ${s.accessToken}").build()
    }

    /** Absolute URL and bearer token for a path Home Assistant sent us. */
    suspend fun resolve(homeId: String, path: String): Pair<String, String> {
        val s = HomeStore.valid(homeId)
        return (if (path.contains("://")) path else s.baseUrl + path) to s.accessToken
    }

    /** The push relay that holds the FCM credentials (relay repo). */
    private object Relay {
        /** (push_url, relay_token), cached per FCM token. */
        suspend fun registration(relayUrl: String, fcmToken: String): Pair<String, String> {
            val cacheKey = "relay:$relayUrl|$fcmToken"
            prefs.getString(cacheKey, null)?.let {
                val obj = JSONObject(it)
                return obj.getString("push_url") to obj.getString("relay_token")
            }
            val result = Http.send(
                "$relayUrl/v1/register",
                json = JSONObject().put("platform", "android").put("fcm_token", fcmToken),
            ) as? JSONObject ?: throw HttpException(0, "Unexpected relay response")
            prefs.edit().apply {
                prefs.all.keys.filter { it.startsWith("relay:") }.forEach(::remove)
                putString(cacheKey, result.toString())
            }.apply()
            return result.getString("push_url") to result.getString("relay_token")
        }
    }

    fun clearRelayCache() = prefs.edit().apply {
        prefs.all.keys.filter { it.startsWith("relay:") }.forEach(::remove)
    }.apply()
}
