package com.example.hacallback.auth

import android.content.Context
import android.os.Build
import android.provider.Settings
import com.example.hacallback.BuildConfig
import com.example.hacallback.debug.DebugLog
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import java.util.UUID
import kotlinx.coroutines.tasks.await
import okhttp3.Request
import org.json.JSONObject

/** Calls to the Callback integration and to the push relay. */
object HaClient {
    private val prefs get() = TokenStore.prefs

    /** Stable id for this install, used as the Home Assistant device id. */
    val deviceId: String
        get() = prefs.getString("device_id", null)
            ?: UUID.randomUUID().toString().also { prefs.edit().putString("device_id", it).apply() }

    fun deviceName(context: Context): String = prefs.getString("device_name", null)
        ?: Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
        ?: Build.MODEL

    fun setDeviceName(name: String) = prefs.edit().putString("device_name", name).apply()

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
    suspend fun register(context: Context, fcmToken: String? = null): Registration {
        val session = TokenStore.valid()
        val token = fcmToken ?: fcmToken(context)
        val body = JSONObject()
            .put("device_id", deviceId)
            .put("name", deviceName(context))
            .put("platform", "android")
            .put("manufacturer", Build.MANUFACTURER.replaceFirstChar { it.uppercase() })
            .put("model", Build.MODEL)
            .put("model_id", Build.DEVICE)
            .put("os_version", "Android ${Build.VERSION.RELEASE}")
            .put("app_version", BuildConfig.VERSION_NAME)
        var result = Registration(hasPushToken = token != null)
        if (token != null) {
            val relayUrl = relayUrl(session)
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
    private suspend fun relayUrl(session: HaSession): String? {
        val reply = runCatching {
            Http.send("${session.baseUrl}/api/callback/devices", method = "GET", bearer = session.accessToken)
        }.getOrNull() as? JSONObject
        val fromHomeAssistant = reply?.optString("relay_url")?.ifEmpty { null }
        val url = (fromHomeAssistant ?: BuildConfig.RELAY_URL.ifEmpty { null })?.trimEnd('/') ?: return null
        if (!url.startsWith("https://") || url.contains("example.com")) return null
        return url
    }

    suspend fun unregister() {
        val s = runCatching { TokenStore.valid() }.getOrNull() ?: return
        runCatching {
            Http.send("${s.baseUrl}/api/callback/devices/$deviceId", method = "DELETE", bearer = s.accessToken)
        }
    }

    /** Ask Home Assistant to start a call with this phone ("Call home"); returns the call id. */
    suspend fun startCall(): String {
        val s = TokenStore.valid()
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

    suspend fun decline(callId: String, reason: String) {
        val s = runCatching { TokenStore.valid() }.getOrNull() ?: return
        runCatching {
            Http.send("${s.baseUrl}/api/callback/calls/$callId/decline?reason=$reason", bearer = s.accessToken)
        }
    }

    suspend fun callSocketRequest(callId: String): Request {
        val s = TokenStore.valid()
        val url = "${s.baseUrl}/api/callback/calls/$callId/ws"
            .replaceFirst("https://", "wss://").replaceFirst("http://", "ws://")
        return Request.Builder().url(url).header("Authorization", "Bearer ${s.accessToken}").build()
    }

    /** Absolute URL and bearer token for a path Home Assistant sent us. */
    suspend fun resolve(path: String): Pair<String, String> {
        val s = TokenStore.valid()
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
