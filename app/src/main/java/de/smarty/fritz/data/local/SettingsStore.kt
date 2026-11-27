package de.smarty.fritz.data.local

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import de.smarty.fritz.BuildConfig
import de.smarty.fritz.data.fritz.Credentials
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** One configured FRITZ!Box. [id] is stable and keys the box's local data (vacation backup, background job). */
data class Box(val id: String, val name: String, val credentials: Credentials) {
    val label get() = name.ifBlank { credentials.host }
    val isConfigured get() = credentials.user.isNotBlank() && credentials.password.isNotEmpty()
}

/**
 * The configured boxes and which one is active. Host/user in plain prefs; passwords AES-GCM encrypted with a
 * non-exportable Android Keystore key.
 */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _boxes = MutableStateFlow(loadBoxes())
    val boxes: StateFlow<List<Box>> = _boxes

    private val _activeId = MutableStateFlow(prefs.getString(KEY_ACTIVE, null)?.takeIf { id -> _boxes.value.any { it.id == id } }
        ?: _boxes.value.firstOrNull()?.id)
    val activeId: StateFlow<String?> = _activeId

    val active: Box? get() = box(_activeId.value)
    val isConfigured get() = active?.isConfigured == true

    fun box(id: String?): Box? = _boxes.value.firstOrNull { it.id == id }

    /** Adds or updates a box; returns its id. */
    @Synchronized
    fun save(id: String?, name: String, c: Credentials): String {
        val boxId = id ?: UUID.randomUUID().toString()
        val box = Box(boxId, name.trim(), c.copy(host = c.host.trim().ifBlank { "fritz.box" }, user = c.user.trim()))
        val list = _boxes.value.toMutableList()
        val i = list.indexOfFirst { it.id == boxId }
        if (i >= 0) list[i] = box else list += box
        persist(list)
        if (_activeId.value == null) select(boxId)
        return boxId
    }

    @Synchronized
    fun delete(id: String) {
        persist(_boxes.value.filterNot { it.id == id })
        if (_activeId.value == id) select(_boxes.value.firstOrNull()?.id)
    }

    fun select(id: String?) {
        prefs.edit().putString(KEY_ACTIVE, id).apply()
        _activeId.value = id
    }

    private fun persist(list: List<Box>) {
        val arr = JSONArray(list.map {
            JSONObject().put("id", it.id).put("name", it.name).put("host", it.credentials.host)
                .put("user", it.credentials.user).put("pass", encrypt(it.credentials.password))
        })
        prefs.edit().putString(KEY_BOXES, arr.toString()).apply()
        _boxes.value = list
    }

    private fun loadBoxes(): List<Box> {
        prefs.getString(KEY_BOXES, null)?.let { json ->
            return runCatching {
                val a = JSONArray(json)
                (0 until a.length()).map { i ->
                    val o = a.getJSONObject(i)
                    Box(o.getString("id"), o.optString("name"), Credentials(o.getString("host"), o.getString("user"),
                        decrypt(o.getString("pass")).orEmpty()))
                }
            }.getOrDefault(emptyList())
        }
        // Single box from the previous app version (or the dev build's local.properties).
        val legacy = Credentials(
            host = prefs.getString(KEY_HOST, null) ?: BuildConfig.DEV_HOST,
            user = prefs.getString(KEY_USER, null) ?: BuildConfig.DEV_USER,
            password = prefs.getString(KEY_PASS, null)?.let(::decrypt) ?: BuildConfig.DEV_PASS,
        )
        if (legacy.user.isBlank()) return emptyList()
        return listOf(Box(LEGACY_ID, "", legacy))
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build())
        }.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val out = cipher.iv + cipher.doFinal(plain.toByteArray())
        return Base64.encodeToString(out, Base64.NO_WRAP)
    }

    private fun decrypt(enc: String): String? = runCatching {
        val bytes = Base64.decode(enc, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        String(cipher.doFinal(bytes, 12, bytes.size - 12))
    }.getOrNull()

    companion object {
        /** Id of the box migrated from the single-box version; its vacation files keep their old names. */
        const val LEGACY_ID = "default"
        private const val ALIAS = "smarty_creds"
        private const val KEY_HOST = "host"
        private const val KEY_USER = "user"
        private const val KEY_PASS = "pass_enc"
        private const val KEY_BOXES = "boxes"
        private const val KEY_ACTIVE = "active_box"
    }
}
