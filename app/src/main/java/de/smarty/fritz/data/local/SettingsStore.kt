package de.smarty.fritz.data.local

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import de.smarty.fritz.BuildConfig
import de.smarty.fritz.data.fritz.Credentials
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Host/user in plain prefs; password AES-GCM encrypted with a non-exportable Android Keystore key. */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _credentials = MutableStateFlow(load())
    val credentials: StateFlow<Credentials> = _credentials

    val isConfigured get() = _credentials.value.user.isNotBlank() && _credentials.value.password.isNotEmpty()

    private fun load(): Credentials {
        val pass = prefs.getString(KEY_PASS, null)?.let(::decrypt) ?: BuildConfig.DEV_PASS
        return Credentials(
            host = prefs.getString(KEY_HOST, null) ?: BuildConfig.DEV_HOST,
            user = prefs.getString(KEY_USER, null) ?: BuildConfig.DEV_USER,
            password = pass,
        )
    }

    fun save(c: Credentials) {
        prefs.edit()
            .putString(KEY_HOST, c.host.trim().ifBlank { "fritz.box" })
            .putString(KEY_USER, c.user.trim())
            .putString(KEY_PASS, encrypt(c.password))
            .apply()
        _credentials.value = load()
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

    private companion object {
        const val ALIAS = "smarty_creds"
        const val KEY_HOST = "host"
        const val KEY_USER = "user"
        const val KEY_PASS = "pass_enc"
    }
}
