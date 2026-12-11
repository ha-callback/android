package com.example.hacallback.auth

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/** What we keep after signing in (password or QR): a normal HA refresh token. */
data class HaSession(
    val baseUrl: String,
    val clientId: String,
    val accessToken: String,
    val refreshToken: String,
    val expiresAt: Long, // epoch millis
) {
    fun toJson(): JSONObject = JSONObject()
        .put("baseUrl", baseUrl).put("clientId", clientId)
        .put("accessToken", accessToken).put("refreshToken", refreshToken)
        .put("expiresAt", expiresAt)

    companion object {
        fun fromJson(json: JSONObject): HaSession = json.run {
            HaSession(
                getString("baseUrl"), getString("clientId"), getString("accessToken"),
                getString("refreshToken"), getLong("expiresAt"),
            )
        }
    }
}

/** A Home Assistant this phone is signed in to, and how the phone appears there. */
data class Home(
    /** Local id (not Home Assistant's). */
    val id: String,
    val session: HaSession,
    /** Home Assistant's instance id, which pushes carry as `home_id`; null until registered. */
    val homeId: String? = null,
    /** The home's name, as Home Assistant reports it. */
    val name: String? = null,
    /** This phone's name in that Home Assistant. */
    val deviceName: String,
    /** This phone's assist satellite entity there, once added. */
    val entityId: String? = null,
    /** The Home Assistant user this phone is signed in as. */
    val userName: String? = null,
) {
    /** What to call this home in the app. */
    val title: String get() = name ?: ServerAddress.host(session.baseUrl).ifEmpty { "Home Assistant" }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("session", session.toJson()).put("deviceName", deviceName)
        .putOpt("homeId", homeId).putOpt("name", name).putOpt("entityId", entityId).putOpt("userName", userName)

    companion object {
        fun fromJson(json: JSONObject): Home {
            fun text(key: String) = json.optString(key).takeIf { json.has(key) && !json.isNull(key) && it.isNotEmpty() }
            return Home(
                id = json.getString("id"),
                session = HaSession.fromJson(json.getJSONObject("session")),
                homeId = text("homeId"),
                name = text("name"),
                deviceName = json.getString("deviceName"),
                entityId = text("entityId"),
                userName = text("userName"),
            )
        }
    }
}

class SignedOutException : Exception("Not signed in to this Home Assistant")

/** The homes this phone is signed in to, encrypted with an Android Keystore key; refreshes tokens. */
object HomeStore {
    private const val KEY_ALIAS = "callback_session"
    private const val PREF_HOMES = "homes"
    /** Before several homes: one session under this key. */
    private const val PREF_LEGACY_SESSION = "session"

    lateinit var prefs: SharedPreferences
        private set
    private val mutex = Mutex()
    private val _homes = MutableStateFlow<List<Home>>(emptyList())
    val homes: StateFlow<List<Home>> = _homes

    fun init(context: Context, legacyDeviceName: () -> String) {
        prefs = context.getSharedPreferences("callback", Context.MODE_PRIVATE)
        val stored = prefs.getString(PREF_HOMES, null)?.let { text ->
            runCatching {
                val array = JSONArray(decrypt(text))
                List(array.length()) { Home.fromJson(array.getJSONObject(it)) }
            }.getOrNull()
        }
        _homes.value = stored ?: prefs.getString(PREF_LEGACY_SESSION, null)?.let { text ->
            // Signed in before homes existed: that's the first home.
            runCatching { HaSession.fromJson(JSONObject(decrypt(text))) }.getOrNull()?.let { session ->
                listOf(Home(UUID.randomUUID().toString(), session, deviceName = legacyDeviceName()))
            }
        }.orEmpty()
        if (stored == null) {
            save()
            prefs.edit().remove(PREF_LEGACY_SESSION).apply()
        }
    }

    fun home(id: String): Home? = _homes.value.firstOrNull { it.id == id }

    /** Add a signed-in home, or give a new session to the home at the same address. */
    fun add(session: HaSession, deviceName: String): Home {
        val existing = _homes.value.firstOrNull { it.session.baseUrl == session.baseUrl }
        val home = existing?.copy(session = session)
            ?: Home(UUID.randomUUID().toString(), session, deviceName = deviceName)
        _homes.value = if (existing != null) {
            _homes.value.map { if (it.id == home.id) home else it }
        } else {
            _homes.value + home
        }
        save()
        return home
    }

    /** Save a home's details (name, entity id...). */
    fun update(home: Home) {
        if (_homes.value.none { it.id == home.id }) return
        _homes.value = _homes.value.map { if (it.id == home.id) home else it }
        save()
    }

    fun remove(id: String) {
        _homes.value = _homes.value.filterNot { it.id == id }
        save()
    }

    /** The home's session, with an access token valid for at least another minute. */
    suspend fun valid(id: String): HaSession = mutex.withLock {
        val current = home(id)?.session ?: throw SignedOutException()
        if (current.expiresAt - System.currentTimeMillis() > 60_000) return current
        try {
            LoginApi.refresh(current).also { refreshed -> home(id)?.let { update(it.copy(session = refreshed)) } }
        } catch (e: HttpException) {
            if (e.status == 400 || e.status == 403) {
                // Refresh token revoked (e.g. the phone was deleted in HA).
                remove(id)
                throw SignedOutException()
            }
            throw e
        }
    }

    private fun save() {
        val array = JSONArray().apply { _homes.value.forEach { put(it.toJson()) } }
        prefs.edit().putString(PREF_HOMES, encrypt(array.toString())).apply()
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
        }.generateKey()
    }

    private fun encrypt(text: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val sealed = cipher.iv + cipher.doFinal(text.toByteArray())
        return Base64.encodeToString(sealed, Base64.NO_WRAP)
    }

    private fun decrypt(stored: String): String {
        val raw = Base64.decode(stored, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw, 0, 12))
        }
        return String(cipher.doFinal(raw, 12, raw.size - 12))
    }
}
