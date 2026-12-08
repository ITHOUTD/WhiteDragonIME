package com.whale.ime.agent

import org.json.JSONArray
import org.json.JSONObject

/**
 * 输入法侧能做什么：技能只描述「怎么要求」，真正执行交给宿主实现。
 *
 * 这样技能层不依赖 Android/Compose，可以用纯 JVM 单测覆盖参数解析与分发。
 */
internal interface AgentHost {
    /** 当前编辑框是不是密码/私密输入框（是则拒绝注入与读取） */
    val isPasswordField: Boolean
    fun insertText(text: String, replace: Boolean): Boolean
    fun triggerSend(): Boolean
    fun pressKey(key: String): Boolean
    suspend fun readContext(): String?
    fun writeClipboard(text: String): Boolean
    fun readClipboard(): String?
}

/** 技能的静态描述（导出给模型的就是这些） */
internal data class AgentSkill(
    val name: String,
    val description: String,
    val parameters: JSONObject,
    val required: List<String>,
) {
    fun toToolJson(): JSONObject = JSONObject().apply {
        put("type", "function")
        put("function", JSONObject().apply {
            put("name", name)
            put("description", description)
            put("parameters", JSONObject().apply {
                put("type", "object")
                put("properties", parameters)
                put("required", JSONArray(required))
                put("additionalProperties", false)
            })
        })
    }
}

/**
 * 技能注册表：新增技能 = 在 [SKILLS] 里加一条 + 在 [execute] 里加一个分支。
 *
 * 手机操作获得授权后，额外提供手机任务入口。
 */
internal object AgentSkills {

    private fun p(type: String, description: String, enum: List<String>? = null): JSONObject =
        JSONObject().apply {
            put("type", type)
            put("description", description)
            if (enum != null) put("enum", JSONArray(enum))
        }

    private val SKILLS: List<AgentSkill> = listOf(
        AgentSkill(
            name = "insert_text",
            description = "把文字写入当前应用的输入框（输入法的正常上屏）。用户让你「打字/写/回复」时用它。",
            parameters = JSONObject().apply {
                put("text", p("string", "要写入的文字，最多 $AGENT_MAX_INSERT_CHARS 字"))
                put("replace", p("boolean", "true 表示替换输入框现有内容，默认 false 表示追加"))
            },
            required = listOf("text"),
        ),
        AgentSkill(
            name = "send",
            description = "触发当前应用的发送动作（聊天框的发送按钮/IME_ACTION_SEND）。只在用户明确要求发送时调用。",
            parameters = JSONObject(),
            required = emptyList(),
        ),
        AgentSkill(
            name = "press_key",
            description = "在当前输入框按一个特殊键，例如删除、回车、方向键。",
            parameters = JSONObject().apply {
                put("key", p("string", "要按的键", listOf(
                    "enter", "backspace", "delete", "left", "right", "up", "down", "home", "end",
                )))
            },
            required = listOf("key"),
        ),
        AgentSkill(
            name = "read_context",
            description = "读取用户当前应用输入框中的文字（含选区，最多 4000 字符）。用户要求读取、改写、检查或续写输入框内容时，先调用此工具。",
            parameters = JSONObject(),
            required = emptyList(),
        ),
        AgentSkill(
            name = "clipboard_write",
            description = "把文字写入系统剪贴板。",
            parameters = JSONObject().apply {
                put("text", p("string", "要写入剪贴板的文字"))
            },
            required = listOf("text"),
        ),
        AgentSkill(
            name = "clipboard_read",
            description = "读取系统剪贴板当前内容。",
            parameters = JSONObject(),
            required = emptyList(),
        ),
    )

    val all: List<AgentSkill> get() = SKILLS

    const val PHONE_TOOL = "operate_phone"
    private val phoneSkill = AgentSkill(
        name = PHONE_TOOL,
        description = "使用已经连接的 Android 无障碍操作手机：读取当前屏幕的控件或截图、打开应用、导航、查找联系人、打字和点击发送。读屏或给联系人发消息必须先调用此工具。直接在当前输入框写字优先用 insert_text。此工具使用用户本轮原始指令，调用参数为 {}。",
        parameters = JSONObject(),
        required = emptyList(),
    )

    fun toolsJson(includePhone: Boolean = false, noteAccess: NoteAccess = NoteAccess.NONE): JSONArray = JSONArray().apply {
        SKILLS.forEach { put(it.toToolJson()) }
        if (includePhone) put(phoneSkill.toToolJson())
        if (noteAccess != NoteAccess.NONE) put(AgentNotes.skill(noteAccess).toToolJson())
    }

    fun descriptionOf(name: String): String =
        if (name == PHONE_TOOL) phoneSkill.description
        else SKILLS.firstOrNull { it.name == name }?.description ?: name

    /**
     * 执行一个技能。返回给模型的 tool 内容（成功/失败都要有可读文字）。
     */
    suspend fun execute(host: AgentHost, name: String, args: JSONObject): String {
        if (host.isPasswordField) return "失败：当前是密码/私密输入框，输入法禁止在此执行任何读写。"
        return when (name) {
            "insert_text" -> {
                val raw = args.opt("text") as? String ?: ""
                if (raw.isEmpty()) return "失败：text 为空"
                val text = if (raw.length > AGENT_MAX_INSERT_CHARS) raw.take(AGENT_MAX_INSERT_CHARS) else raw
                val replace = args.optBoolean("replace", false)
                if (host.insertText(text, replace)) "已写入 ${text.length} 个字符" else "失败：当前应用拒绝了写入"
            }
            "send" -> if (host.triggerSend()) "已触发发送" else "失败：当前应用没有发送动作"
            "press_key" -> {
                val key = args.optString("key")
                if (host.pressKey(key)) "已按键 $key" else "失败：按键 $key 未被接受"
            }
            "read_context" -> when (val text = host.readContext()) {
                null -> "失败：无法读取当前输入框内容"
                "" -> "当前输入框为空"
                else -> "输入框内容：$text"
            }
            "clipboard_write" -> {
                val text = (args.opt("text") as? String).orEmpty().take(AGENT_MAX_INSERT_CHARS)
                if (text.isEmpty()) "失败：text 为空"
                else if (host.writeClipboard(text)) "已写入剪贴板" else "失败：剪贴板不可用"
            }
            "clipboard_read" -> host.readClipboard()?.let { "剪贴板：$it" } ?: "失败：剪贴板为空或不可读"
            else -> "失败：未知技能 $name"
        }
    }
}
