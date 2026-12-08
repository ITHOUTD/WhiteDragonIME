package com.whale.ime.ui.deepseek

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal enum class DeepSeekModel(val id: String, val label: String, val supportsImages: Boolean = false) {
    FLASH("deepseek-flash", "Flash", supportsImages = true),
    PRO("deepseek-v4-pro", "V4 Pro"),
}

internal enum class DeepSeekEffort(val id: String, val label: String) {
    OFF("none", "关闭"),
    LOW("low", "低"),
    HIGH("high", "高"),
    MAX("max", "最高"),
}

internal enum class DeepSeekPanelHeight(val label: String, val numerator: Int, val denominator: Int) {
    HALF("1/2", 1, 2),
    TWO_THIRDS("2/3", 2, 3),
    THREE_QUARTERS("3/4", 3, 4),
    FOUR_FIFTHS("4/5", 4, 5),
    SEVEN_EIGHTHS("7/8", 7, 8),
    NEAR_FULL("0.99 倍", 99, 100),
}

internal class DeepSeekSettings(context: Context) {
    private val prefs = context.getSharedPreferences("deepseek_private", Context.MODE_PRIVATE)

    var agentNotesEnabled: Boolean
        get() = prefs.getBoolean("agent_notes_enabled", true)
        set(value) { prefs.edit().putBoolean("agent_notes_enabled", value).apply() }

    var model: DeepSeekModel
        get() = DeepSeekModel.entries.firstOrNull { it.id == prefs.getString("model", null) }
            ?: DeepSeekModel.FLASH
        set(value) { prefs.edit().putString("model", value.id).apply() }

    var effort: DeepSeekEffort
        get() = DeepSeekEffort.entries.firstOrNull { it.id == prefs.getString("effort", null) }
            ?: DeepSeekEffort.HIGH
        set(value) { prefs.edit().putString("effort", value.id).apply() }

    var agentEffort: DeepSeekEffort
        get() = DeepSeekEffort.entries.firstOrNull { it.id == prefs.getString("agent_effort", null) }
            ?: DeepSeekEffort.OFF
        set(value) { prefs.edit().putString("agent_effort", value.id).apply() }

    var phoneEffort: DeepSeekEffort
        get() = DeepSeekEffort.entries.firstOrNull { it.id == prefs.getString("phone_effort", null) }
            ?: DeepSeekEffort.OFF
        set(value) { prefs.edit().putString("phone_effort", value.id).apply() }

    var expandedHeight: DeepSeekPanelHeight
        get() = DeepSeekPanelHeight.entries.firstOrNull { it.label == prefs.getString("expanded_height", null) }
            ?: DeepSeekPanelHeight.THREE_QUARTERS
        set(value) { prefs.edit().putString("expanded_height", value.label).apply() }

    var pickerHeight: DeepSeekPanelHeight?
        get() = DeepSeekPanelHeight.entries.firstOrNull {
            it.label == prefs.getString("picker_height", DeepSeekPanelHeight.HALF.label)
        }
        set(value) { prefs.edit().putString("picker_height", value?.label ?: "same").apply() }

    fun readKey(): String? {
        val encrypted = prefs.getString("key", null) ?: return null
        val parts = encrypted.split(':', limit = 2)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, keyStore().getKey(KEY_ALIAS, null),
            GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)))
        return cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)).decodeToString()
    }

    fun saveKey(value: String) {
        val store = keyStore()
        val secret = store.getKey(KEY_ALIAS, null) as? SecretKey ?: KeyGenerator
            .getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
                init(KeyGenParameterSpec.Builder(KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build())
                generateKey()
            }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secret)
        val ciphertext = cipher.doFinal(value.encodeToByteArray())
        val encoded = Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        check(prefs.edit().putString("key", encoded).commit())
    }

    fun removeKey() {
        check(prefs.edit().remove("key").commit())
    }

    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    var lastAgentMode: Boolean
        get() = prefs.getBoolean("last_agent_mode", false)
        set(value) { prefs.edit().putBoolean("last_agent_mode", value).apply() }

    var lastDsHistory: Boolean
        get() = prefs.getBoolean("last_ds_history", false)
        set(value) { prefs.edit().putBoolean("last_ds_history", value).apply() }

    var lastAgentHistory: Boolean
        get() = prefs.getBoolean("last_agent_history", false)
        set(value) { prefs.edit().putBoolean("last_agent_history", value).apply() }

    var phoneModel: DeepSeekModel
        get() = DeepSeekModel.entries.firstOrNull { it.id == prefs.getString("phone_model", null) } ?: DeepSeekModel.FLASH
        set(value) { prefs.edit().putString("phone_model", value.id).apply() }

    // The previous preference used an 8/16/24 scale. Existing installs start at the new default.
    var phoneMaxSteps: Int
        get() = prefs.getInt("phone_task_steps", PHONE_STEP_LIMIT).takeIf { it in PHONE_STEP_OPTIONS } ?: PHONE_STEP_LIMIT
        set(value) { prefs.edit().putInt("phone_task_steps", value.takeIf { it in PHONE_STEP_OPTIONS } ?: PHONE_STEP_LIMIT).apply() }

    internal companion object {
        private const val KEY_ALIAS = "deepseek-api-key"
        const val PHONE_STEP_LIMIT = 64
        val PHONE_STEP_OPTIONS = listOf(16, 32, PHONE_STEP_LIMIT)
    }
}
