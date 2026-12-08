package com.whale.ime.compose.settings

import android.view.Window
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import com.whale.ime.compose.rememberActiveImeTheme
import com.whale.ime.compose.settings.ui.SettingsShapes
import com.whale.ime.theme.ThemeManager
import com.whale.ime.preference.model.SettingsAppearanceMode

/** 设置界面默认与当前键盘主题同步，可在外观页切回独立配色。 */
@Composable
fun SettingsTheme(window: Window? = null, content: @Composable () -> Unit) {
    val prefs = ThemeManager.prefs
    val followKeyboard = rememberPreferenceValue(prefs.settingsFollowKeyboardTheme)
    val keyboardTheme = rememberActiveImeTheme()
    val mode = rememberPreferenceValue(prefs.appearanceMode)
    val dynamicColor = rememberPreferenceValue(prefs.dynamicColor)
    val systemDark = isSystemInDarkTheme()
    val dark = when (mode) {
        SettingsAppearanceMode.FollowSystem -> systemDark
        SettingsAppearanceMode.Light -> false
        SettingsAppearanceMode.Dark -> true
    }
    val context = LocalContext.current
    val colorScheme = remember(followKeyboard, keyboardTheme, dark, dynamicColor, context) {
        when {
            followKeyboard -> settingsColorSchemeOf(keyboardTheme)
            dynamicColor && dark -> dynamicDarkColorScheme(context)
            dynamicColor -> dynamicLightColorScheme(context)
            dark -> SettingsDarkColorScheme
            else -> SettingsLightColorScheme
        }
    }
    if (window != null) {
        SideEffect {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            val light = colorScheme.background.luminance() > 0.18f
            controller.isAppearanceLightStatusBars = light
            controller.isAppearanceLightNavigationBars = light
        }
    }
    MaterialTheme(colorScheme = colorScheme, shapes = SettingsShapes.Material, content = content)
}
