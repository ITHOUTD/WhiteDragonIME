package com.whale.ime.preference

import android.content.SharedPreferences
import com.whale.ime.core.R

/**
 * 语音输入：目前没有可配置项，只保留分组占位（设置页分组标题由
 * `ManagedPreferenceUi.Category` 决定，空分组不会显示）。
 *
 * **类名 `Voice` 即备份分组 id**，不要改名。
 */
class Voice(sharedPreferences: SharedPreferences) :
    ManagedPreferenceCategory(R.string.ime_settings_voice, sharedPreferences) {
    val enabled = switch(R.string.performance_voice, "system_voice_input", false)
}

/**
 * 其它杂项。
 *
 * **类名 `Other` 即备份分组 id**，不要改名。
 */
class Other(sharedPreferences: SharedPreferences) :
    ManagedPreferenceCategory(R.string.setting_ime_other, sharedPreferences) {
    val imeHideIcon = switch(R.string.ime_hide_icon, "ime_hide_icon_enable", false, R.string.ime_hide_icon_tips)
    val cameraEnabled = switch(R.string.performance_camera, "deepseek_camera_enabled", false)
    val phoneAgentEnabled = switch(R.string.phone_agent_enabled, "phone_agent_enabled", false)

    /** 内嵌浏览器：面板整体目标高度，用屏幕高度的百分比表示（40%~90%，步长 5%） */
    val titleBrowser = category(R.string.setting_browser)

    /**
     * 浏览器面板高度百分比。默认 75% 与改造前的固定「3/4 屏」一致，升级后观感不变。
     *
     * 只作用于内嵌浏览器；普通键盘、DS 面板、选图/选文件的高度各有自己的设置。
     */
    val browserHeightPercent = int(
        R.string.setting_browser_height,
        "browser_height_percent",
        DEFAULT_BROWSER_HEIGHT_PERCENT,
        BROWSER_HEIGHT_MIN_PERCENT,
        BROWSER_HEIGHT_MAX_PERCENT,
        "%",
        BROWSER_HEIGHT_STEP_PERCENT
    )
    val browserNearFull = switch(R.string.setting_browser_near_full, "browser_height_near_full", false)

    companion object {
        /** 浏览器面板高度百分比的范围与步长；窗口高度计算与此处共用同一组常量 */
        const val BROWSER_HEIGHT_MIN_PERCENT = 40
        const val BROWSER_HEIGHT_MAX_PERCENT = 90
        const val BROWSER_HEIGHT_STEP_PERCENT = 5
        const val DEFAULT_BROWSER_HEIGHT_PERCENT = 75
    }
}
