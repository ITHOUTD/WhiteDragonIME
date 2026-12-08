package com.whale.ime.agent

import android.content.Context
import android.content.SharedPreferences
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID
import com.whale.ime.ui.deepseek.DeepSeekDocument

/**
 * Agent 会话的持久化模型。
 *
 * 与 DS 的 `DeepSeekConversation` 同一套思路（prefs 里一个 index + 每条一份 payload），
 * 但**独立命名空间**（`agent_history`），两边互不影响。
 */
@Serializable
internal data class AgentConversation(
    val id: String = UUID.randomUUID().toString(),
    val turns: List<StoredTurn> = emptyList(),
    val messages: List<StoredMessage> = emptyList(),
    val updatedAt: Long = 0L,
    val draftImageId: String? = null,
    val draftDocument: DeepSeekDocument? = null,
) {
    val title: String
        get() = turns.firstOrNull { it.kind == KIND_USER }?.text
            ?.lineSequence()?.firstOrNull { it.isNotBlank() }?.trim()
            ?.take(48)?.trimEnd() ?: "新对话"
}

@Serializable
internal data class StoredMessage(
    val role: String,
    val content: String? = null,
    val toolCallId: String? = null,
    val toolCalls: List<StoredCall> = emptyList(),
    val imageId: String? = null,
    val document: DeepSeekDocument? = null,
    val reasoning: String = "",
)

@Serializable
internal data class StoredCall(val id: String, val name: String, val arguments: String)

@Serializable
internal data class StoredTurn(
    val kind: String,
    val text: String = "",
    val name: String = "",
    val args: String = "",
    val result: String = "",
    val ok: Boolean = true,
    val imageId: String? = null,
    val fileName: String? = null,
)

internal const val KIND_USER = "user"
internal const val KIND_ASSISTANT = "assistant"
internal const val KIND_REASONING = "reasoning"
internal const val KIND_TOOL = "tool"
internal const val KIND_NOTICE = "notice"

/** 运行期消息 → 存储模型 */
internal fun AgentMessage.toStored(): StoredMessage = StoredMessage(
    role = role,
    content = content,
    toolCallId = toolCallId,
    toolCalls = toolCalls.map { StoredCall(it.id, it.name, it.arguments) },
    imageId = imageId,
    document = document,
    reasoning = reasoning,
)

/** 存储模型 → 运行期消息 */
internal fun StoredMessage.toRuntime(): AgentMessage = AgentMessage(
    role = role,
    content = content,
    toolCalls = toolCalls.map { AgentToolCall(it.id, it.name, it.arguments) },
    toolCallId = toolCallId,
    imageId = imageId,
    document = document,
    reasoning = reasoning,
)

/** 运行期展示项 → 存储模型 */
internal fun AgentTurn.toStored(): StoredTurn = when (this) {
    is AgentTurn.User -> StoredTurn(KIND_USER, text = text, imageId = imageId, fileName = fileName)
    is AgentTurn.Reasoning -> StoredTurn(KIND_REASONING, text = text)
    is AgentTurn.Assistant -> StoredTurn(KIND_ASSISTANT, text = text)
    is AgentTurn.Notice -> StoredTurn(KIND_NOTICE, text = text)
    is AgentTurn.Tool -> StoredTurn(
        KIND_TOOL, name = trace.name, args = trace.arguments, result = trace.result, ok = trace.ok,
    )
}

/** 存储模型 → 运行期展示项 */
internal fun StoredTurn.toRuntime(): AgentTurn = when (kind) {
    KIND_USER -> AgentTurn.User(text, imageId, fileName)
    KIND_REASONING -> AgentTurn.Reasoning(text)
    KIND_ASSISTANT -> AgentTurn.Assistant(text)
    KIND_TOOL -> AgentTurn.Tool(AgentToolTrace(name, args, result, ok))
    else -> AgentTurn.Notice(text)
}

/**
 * Agent 会话存储：`index` 保存顺序 id，`chat.<id>` 保存单条 payload，`active` 保存当前会话。
 *
 * 损坏的单条 payload 只丢这一条（`mapNotNull`），不会连累其它会话。
 */
internal class AgentStore(private val prefs: SharedPreferences) {

    constructor(context: Context) : this(
        context.getSharedPreferences("agent_history", Context.MODE_PRIVATE),
    )

    val activeId: String? get() = prefs.getString("active", null)

    fun load(): List<AgentConversation> {
        val ids = runCatching {
            Json.decodeFromString<List<String>>(prefs.getString("index", "[]") ?: "[]")
        }.getOrDefault(emptyList())
        return ids.distinct().mapNotNull { id ->
            prefs.getString("chat.$id", null)?.let { stored ->
                runCatching { Json.decodeFromString<AgentConversation>(stored) }
                    .getOrNull()?.takeIf { it.id == id }
            }
        }.sortedByDescending { it.updatedAt }
    }

    fun setActive(id: String?) {
        prefs.edit().putString("active", id).apply()
    }

    fun save(conversation: AgentConversation, order: List<String>) {
        prefs.edit()
            .putString("chat.${conversation.id}", Json.encodeToString(conversation))
            .putString("index", Json.encodeToString(order))
            .apply()
    }

    fun delete(id: String, order: List<String>, activeId: String?) {
        prefs.edit()
            .remove("chat.$id")
            .putString("index", Json.encodeToString(order))
            .putString("active", activeId)
            .apply()
    }
}

/** 面板列表用的轻量条目 */
internal data class AgentConversationSummary(
    val id: String,
    val title: String,
    val messageCount: Int,
)
