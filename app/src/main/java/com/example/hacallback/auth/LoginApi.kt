package com.example.hacallback.auth

import android.net.Uri
import org.json.JSONObject

/**
 * Home Assistant's sign-in endpoints: the login page (see OAuthRequest), QR
 * pairing with the Callback integration, token refresh and revoke.
 */
object LoginApi {
    fun clientId(baseUrl: String) = ServerAddress.clientId(baseUrl)

    fun normalize(text: String) = ServerAddress.normalize(text)

    /**
     * Whether [baseUrl] is a Home Assistant with the Callback integration:
     * its OAuth redirect endpoint answers 400 without a code. Network errors
     * are thrown as they are (so the next address can be tried).
     */
    suspend fun checkServer(baseUrl: String) {
        try {
            Http.send("$baseUrl/api/callback/oauth/redirect", method = "GET")
        } catch (e: HttpException) {
            when (e.status) {
                400 -> return // installed: it answers 400 without a code
                404 -> throw HttpException(
                    404,
                    "${ServerAddress.host(baseUrl)} doesn't have the Callback integration, or it's older " +
                        "than 0.3.0. Install or update it from Marketplace.",
                )
                else -> throw e
            }
        }
    }

    /** Exchange the login page's code for tokens. */
    suspend fun exchange(code: String, request: OAuthRequest): HaSession {
        val client = clientId(request.baseUrl)
        val result = Http.send(
            "${request.baseUrl}/auth/token",
            form = mapOf(
                "grant_type" to "authorization_code", "code" to code,
                "client_id" to client, "code_verifier" to request.codeVerifier,
            ),
        )
        return session(result, request.baseUrl, client, null)
    }

    suspend fun refresh(s: HaSession): HaSession {
        val result = Http.send(
            "${s.baseUrl}/auth/token",
            form = mapOf("grant_type" to "refresh_token", "refresh_token" to s.refreshToken, "client_id" to s.clientId),
        )
        return session(result, s.baseUrl, s.clientId, s.refreshToken)
    }

    /** Redeem a one-time code from the "Pairing QR code" image in Home Assistant. */
    suspend fun pair(baseUrl: String, code: String): HaSession {
        val client = clientId(baseUrl)
        val result = Http.send(
            "$baseUrl/api/callback/pair",
            json = JSONObject().put("code", code).put("client_id", client),
        )
        return session(result, baseUrl, client, null)
    }

    /** Parse hacallback://pair?url=...&code=... into (baseUrl, code). */
    fun parsePairingLink(link: String): Pair<String, String>? {
        val uri = Uri.parse(link)
        if (uri.scheme != "hacallback" || uri.host != "pair") return null
        val url = uri.getQueryParameter("url")?.let(::normalize) ?: return null
        val code = uri.getQueryParameter("code") ?: return null
        return url to code
    }

    suspend fun revoke(s: HaSession) {
        runCatching { Http.send("${s.baseUrl}/auth/revoke", form = mapOf("token" to s.refreshToken)) }
    }

    private fun session(result: Any?, baseUrl: String, clientId: String, refreshToken: String?): HaSession {
        val obj = result as? JSONObject ?: throw HttpException(0, "Unexpected token response")
        val refresh = obj.optString("refresh_token").ifEmpty { null } ?: refreshToken
            ?: throw HttpException(0, "No refresh token")
        val expiresIn = obj.optLong("expires_in", 1800)
        return HaSession(
            baseUrl, clientId, obj.getString("access_token"), refresh,
            System.currentTimeMillis() + expiresIn * 1000,
        )
    }
}
