package com.whale.ime.agent.phone

import org.json.JSONObject
import org.json.JSONTokener

internal enum class PhoneOperation(val wire: String, val fields: Set<String>, val label: String) {
    TAP("tap", setOf("node"), "点击"),
    HOLD("long_press", setOf("node"), "长按"),
    SCROLL("scroll", setOf("node", "direction"), "滚动"),
    TYPE("type", setOf("node", "text"), "输入文字"),
    TAP_AT("tap_at", setOf("x", "y"), "点击坐标"),
    HOLD_AT("long_press_at", setOf("x", "y"), "长按坐标"),
    SWIPE("swipe", setOf("x", "y", "to_x", "to_y"), "滑动"),
    DRAG("drag", setOf("x", "y", "to_x", "to_y"), "拖拽"),
    OPEN("open_app", setOf("app"), "打开应用"),
    BACK("back", emptySet(), "返回"),
    HOME("home", emptySet(), "回桌面"),
    RECENTS("recents", emptySet(), "最近任务"),
    SCREENSHOT("screenshot", emptySet(), "查看截图"),
    DONE("finish", setOf("message"), "结束"),
}

internal class PhoneAction(val operation: PhoneOperation, private val arguments: JSONObject) {
    val node: Int get() = arguments.optInt("node", -1)
    fun number(key: String): Int = arguments.getInt(key)
    fun text(key: String): String = arguments.getString(key)

    companion object {
        fun parse(source: String): PhoneAction? = runCatching {
            val tokens = JSONTokener(source)
            val args = tokens.nextValue() as? JSONObject ?: return null
            if (tokens.nextClean() != '\u0000') return null
            val op = PhoneOperation.entries.firstOrNull { it.wire == args.opt("action") } ?: return null
            if (args.keys().asSequence().toSet() != op.fields + "action") return null
            for (field in op.fields) {
                val value = args.opt(field)
                val valid = when (field) {
                    "node" -> value is Int && value in 0 until 120
                    "x", "y", "to_x", "to_y" -> value is Int && value in 0..1000
                    "direction" -> value == "forward" || value == "backward"
                    "text" -> value is String && value.length in 1..1000
                    "app" -> value is String && value.isNotBlank() && value.length <= 180
                    "message" -> value is String && value.isNotBlank() && value.length <= 2000
                    else -> false
                }
                if (!valid) return null
            }
            PhoneAction(op, args)
        }.getOrNull()
    }
}

internal data class PhoneTextEdit(val text: String, val cursor: Int)

internal fun editPhoneText(existing: String, text: String, start: Int, end: Int): PhoneTextEdit {
    if (start !in 0..existing.length || end !in 0..existing.length) {
        return PhoneTextEdit(existing + text, existing.length + text.length)
    }
    val from = minOf(start, end)
    val to = maxOf(start, end)
    return PhoneTextEdit(existing.replaceRange(from, to, text), from + text.length)
}
