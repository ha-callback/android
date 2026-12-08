package com.example.hacallback.auth

import java.io.IOException
import java.net.URI

/** Turning what someone typed into Home Assistant addresses to try. */
object ServerAddress {
    /**
     * Where to look for Home Assistant. Without a scheme, https first, then
     * http; with one, only that address.
     */
    fun candidates(text: String): List<String> {
        val t = text.trim()
        if (t.contains("://")) return listOfNotNull(normalize(t))
        return listOf("https://", "http://").mapNotNull { normalize(it + t) }
    }

    /** An http(s) base URL without a trailing slash, or null. Defaults to http (pairing links). */
    fun normalize(text: String): String? {
        var t = text.trim()
        if (!t.contains("://")) t = "http://$t"
        t = t.trimEnd('/')
        val uri = runCatching { URI(t) }.getOrNull() ?: return null
        if (uri.host.isNullOrEmpty() || uri.scheme !in listOf("http", "https")) return null
        return t
    }

    fun host(baseUrl: String): String = runCatching { URI(baseUrl).host }.getOrNull() ?: baseUrl

    fun isInsecure(baseUrl: String) = baseUrl.startsWith("http://")

    /** IndieAuth client id: the server's own origin plus "/". */
    fun clientId(baseUrl: String): String {
        val uri = URI(baseUrl)
        return "${uri.scheme}://${uri.rawAuthority}/"
    }

    /** Served by the Callback integration; forwards to hacallback://auth-callback. */
    fun redirectUri(baseUrl: String) = clientId(baseUrl) + "api/callback/oauth/redirect"

    /**
     * The first of [candidates] where [check] succeeds. Moves on only when a
     * server can't be reached (a network error); an answer such as 404 stops
     * the search, because that server is the right one with a problem.
     */
    suspend fun find(candidates: List<String>, check: suspend (String) -> Unit, log: (String) -> Unit = {}): String {
        var last: IOException = IOException("No address to try")
        for (url in candidates) {
            try {
                check(url)
                log("found Home Assistant at $url")
                return url
            } catch (e: HttpException) {
                throw e
            } catch (e: IOException) {
                log("no answer from $url: ${e.message}")
                last = e
            }
        }
        throw last
    }
}
