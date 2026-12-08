package com.whale.ime.ui.service

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

internal class VolcVoiceSettings(context: Context) {
    private val prefs = context.getSharedPreferences("volc_voice_private", Context.MODE_PRIVATE)
    val configured: Boolean get() = prefs.contains("key")

    var concurrent: Boolean
        get() = prefs.getBoolean("concurrent", false)
        set(value) { prefs.edit().putBoolean("concurrent", value).apply() }

    val resource: String get() = if (concurrent) "volc.seedasr.sauc.concurrent" else "volc.seedasr.sauc.duration"

    fun readKey(): String? {
        val encoded = prefs.getString("key", null) ?: return null
        val (iv, encrypted) = encoded.split(':', limit = 2)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val secret = checkNotNull(keyStore().getKey(ALIAS, null))
        cipher.init(Cipher.DECRYPT_MODE, secret, GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
        return cipher.doFinal(Base64.decode(encrypted, Base64.NO_WRAP)).decodeToString()
    }

    fun saveKey(key: String) {
        require(key.isNotBlank() && key.all { it in '!'..'~' })
        val secret = keyStore().getKey(ALIAS, null) ?: KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore",
        ).run {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secret)
        val encrypted = cipher.doFinal(key.encodeToByteArray())
        check(prefs.edit().putString("key",
            Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(encrypted, Base64.NO_WRAP),
        ).commit())
    }

    fun clearKey() { check(prefs.edit().remove("key").commit()) }

    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private companion object {
        const val ALIAS = "volc-voice-api-key"
    }
}
