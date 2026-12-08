
package com.whale.ime.theme

import android.content.SharedPreferences
import androidx.core.content.edit
import com.whale.ime.preference.ManagedPreference

class ManagedThemePreference(
    sharedPreferences: SharedPreferences,
    key: String,
    defaultValue: Theme,
) : ManagedPreference<Theme>(
    sharedPreferences, key, defaultValue
) {

    override fun setValue(value: Theme) {
        sharedPreferences.edit { putString(key, storageName(value)) }
    }

    override fun getValue(): Theme =
        sharedPreferences.getString(key, null)?.let { name ->
            when (name) {
                USER_BLACK_ID -> ThemePreset.UserBlack
                USER_WHITE_ID -> ThemePreset.UserWhite
                else -> ThemeManager.getTheme(name)
            }
        } ?: defaultValue

    override fun putValueTo(editor: SharedPreferences.Editor) {
        editor.putString(key, storageName(getValue()))
    }

    private fun storageName(theme: Theme): String = when (theme) {
        ThemePreset.UserBlack -> USER_BLACK_ID
        ThemePreset.UserWhite -> USER_WHITE_ID
        else -> theme.name
    }

    private companion object {
        // 保留用户之前创建的同名自定义主题。
        const val USER_BLACK_ID = "builtin:user_black"
        const val USER_WHITE_ID = "builtin:user_white"
    }
}
