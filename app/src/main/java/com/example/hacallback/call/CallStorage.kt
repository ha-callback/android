package com.example.hacallback.call

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONArray
import org.json.JSONObject

/** Seals and opens bytes. [open] gives null for anything it didn't seal. */
interface Sealer {
    fun seal(plain: ByteArray): ByteArray
    fun open(sealed: ByteArray): ByteArray?
}

/** AES-GCM: a 12-byte IV, then the ciphertext and its 16-byte tag. */
class AesGcmSealer(private val key: () -> SecretKey) : Sealer {
    override fun seal(plain: ByteArray): ByteArray {
        // The cipher picks the IV (Android Keystore keys insist on that).
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key()) }
        return cipher.iv + cipher.doFinal(plain)
    }

    override fun open(sealed: ByteArray): ByteArray? = runCatching {
        if (sealed.size < IV_BYTES + 16) return null
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 0, IV_BYTES))
        }
        cipher.doFinal(sealed, IV_BYTES, sealed.size - IV_BYTES)
    }.getOrNull()

    companion object {
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_BYTES = 12

        /**
         * The call history's key: AES-256 in the Android Keystore, made on
         * first use. It never leaves the Keystore (hardware-backed where the
         * phone has it) and goes with the app.
         */
        fun keystoreKey(alias: String = "call_history"): SecretKey {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (store.getKey(alias, null) as? SecretKey)?.let { return it }
            return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
                init(
                    KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .build(),
                )
            }.generateKey()
        }
    }
}

/** Where the call history is kept between launches. */
interface CallHistoryStore {
    fun load(): List<CallRecord>
    fun save(records: List<CallRecord>)
}

/**
 * The history as one sealed JSON file in the app's private storage, like
 * iOS. A file that can't be opened (no key, or a different one) reads as no
 * history and is replaced on the next save.
 */
class FileCallHistoryStore(private val file: File, private val sealer: Sealer) : CallHistoryStore {
    override fun load(): List<CallRecord> {
        if (!file.exists()) return emptyList()
        val json = runCatching { sealer.open(file.readBytes()) }.getOrNull() ?: return emptyList()
        return runCatching { CallRecord.listFromJson(String(json)) }.getOrDefault(emptyList())
    }

    override fun save(records: List<CallRecord>) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeBytes(sealer.seal(CallRecord.listToJson(records).toByteArray()))
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }
}

/** Audio heard or spoken for one line of a call: little-endian 16-bit PCM. */
class RecordedAudio(val rate: Int, val channels: Int) {
    private val buffer = ByteArrayOutputStream()

    val pcm: ByteArray get() = buffer.toByteArray()
    val size: Int get() = buffer.size()
    val seconds: Double get() = size.toDouble() / (2 * maxOf(channels, 1)) / rate

    fun append(bytes: ByteArray, length: Int = bytes.size) = buffer.write(bytes, 0, length)
}

/** Where each line's audio is kept, by the line's id. */
interface CallAudioStore {
    /** Encode and keep a line's audio. Returns the bytes stored, or null. */
    fun save(audio: RecordedAudio, lineId: String): Int?
    /** The line's audio as .m4a bytes. */
    fun load(lineId: String): ByteArray?
    fun delete(lineIds: Collection<String>)
    fun deleteAll()
}

/**
 * Each line's audio in its own sealed file (AES-GCM, the history's key) in
 * the app's private storage. [encode] turns PCM into what's stored (AAC in
 * the app).
 */
class FileCallAudioStore(
    private val directory: File,
    private val sealer: Sealer,
    private val encode: (RecordedAudio) -> ByteArray?,
) : CallAudioStore {
    private fun file(lineId: String) = File(directory, "$lineId.sealed")

    override fun save(audio: RecordedAudio, lineId: String): Int? {
        val encoded = encode(audio) ?: return null
        val sealed = sealer.seal(encoded)
        directory.mkdirs()
        return runCatching { file(lineId).writeBytes(sealed); sealed.size }.getOrNull()
    }

    override fun load(lineId: String): ByteArray? {
        val file = file(lineId)
        if (!file.exists()) return null
        return runCatching { sealer.open(file.readBytes()) }.getOrNull()
    }

    override fun delete(lineIds: Collection<String>) {
        lineIds.forEach { file(it).delete() }
    }

    override fun deleteAll() {
        directory.deleteRecursively()
    }
}

internal fun CallRecord.toJson(): JSONObject = JSONObject()
    .put("id", id).put("caller", caller).put("startedAt", startedAt)
    .apply { endedAt?.let { put("endedAt", it) } }
    .apply { info?.let { put("info", it.toJson()) } }
    .apply { outgoing?.let { put("outgoing", it) } }
    .put(
        "lines",
        JSONArray().apply {
            lines.forEach { line ->
                put(
                    JSONObject().put("id", line.id).put("role", line.role).put("text", line.text)
                        .apply { line.audioBytes?.let { put("audioBytes", it) } },
                )
            }
        },
    )

internal fun CallRecord.Companion.fromJson(json: JSONObject): CallRecord {
    val lines = json.getJSONArray("lines")
    return CallRecord(
        id = json.getString("id"),
        caller = json.getString("caller"),
        startedAt = json.getLong("startedAt"),
        endedAt = if (json.has("endedAt")) json.getLong("endedAt") else null,
        info = json.optJSONObject("info")?.let(CallInfo::fromJson),
        outgoing = if (json.has("outgoing")) json.getBoolean("outgoing") else null,
        lines = (0 until lines.length()).map { i ->
            val line = lines.getJSONObject(i)
            CallRecord.Line(
                role = line.getString("role"),
                text = line.getString("text"),
                id = line.getString("id"),
                audioBytes = if (line.has("audioBytes")) line.getInt("audioBytes") else null,
            )
        },
    )
}

/** The same keys as Home Assistant's `call_info` message, so one parser reads both. */
internal fun CallInfo.toJson(): JSONObject = JSONObject().put("trigger", trigger)
    .putOpt("home", home).putOpt("subject", subject).apply {
    assistant?.let { a ->
        put(
            "assistant",
            JSONObject().put("name", a.name)
                .putOpt("language", a.language)
                .putOpt("conversation_agent", a.conversationAgent)
                .putOpt("speech_to_text", a.speechToText)
                .putOpt("text_to_speech", a.textToSpeech),
        )
    }
}

/** From a `call_info` message or saved history; null without a trigger. */
fun CallInfo.Companion.fromJson(json: JSONObject): CallInfo? {
    val trigger = json.optString("trigger").takeIf { it.isNotEmpty() } ?: return null
    fun JSONObject.text(key: String) = optString(key).takeIf { has(key) && !isNull(key) && it.isNotEmpty() }
    val assistant = json.optJSONObject("assistant")?.let { a ->
        a.text("name")?.let { name ->
            CallInfo.Assistant(
                name = name,
                language = a.text("language"),
                conversationAgent = a.text("conversation_agent"),
                speechToText = a.text("speech_to_text"),
                textToSpeech = a.text("text_to_speech"),
            )
        }
    }
    return CallInfo(trigger, assistant, home = json.text("home"), subject = json.text("subject"))
}

internal fun CallRecord.Companion.listToJson(records: List<CallRecord>): String =
    JSONArray().apply { records.forEach { put(it.toJson()) } }.toString()

internal fun CallRecord.Companion.listFromJson(text: String): List<CallRecord> {
    val array = JSONArray(text)
    return (0 until array.length()).map { CallRecord.fromJson(array.getJSONObject(it)) }
}
