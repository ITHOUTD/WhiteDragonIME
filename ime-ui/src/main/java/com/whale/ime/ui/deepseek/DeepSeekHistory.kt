package com.whale.ime.ui.deepseek

import android.content.Context
import android.content.SharedPreferences
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
internal data class DeepSeekConversation(
    val id: String = UUID.randomUUID().toString(),
    val messages: List<ChatMessage> = emptyList(),
    val draft: String = "",
    val draftImageId: String? = null,
    val draftDocument: DeepSeekDocument? = null,
) {
    val title: String
        get() = (messages.firstOrNull()?.content ?: draft)
            .lineSequence().firstOrNull { it.isNotBlank() }?.trim()
            ?.take(48)?.trimEnd() ?: (messages.firstOrNull()?.document ?: draftDocument)?.name
            ?: if (draftImageId != null || messages.any { it.imageId != null }) {
            "图片对话"
        } else "新对话"
}

internal class DeepSeekHistory(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(
        context.getSharedPreferences("deepseek_history", Context.MODE_PRIVATE),
    )

    val activeId: String? get() = prefs.getString("active", null)

    fun load(): List<DeepSeekConversation> {
        val ids = runCatching {
            Json.decodeFromString<List<String>>(prefs.getString("index", "[]") ?: "[]")
        }.getOrDefault(emptyList())
        return ids.distinct().mapNotNull { id ->
            prefs.getString("chat.$id", null)?.let { stored ->
                runCatching { Json.decodeFromString<DeepSeekConversation>(stored) }
                    .getOrNull()?.takeIf { it.id == id }
            }
        }
    }

    fun setActive(id: String) {
        prefs.edit().putString("active", id).apply()
    }

    fun save(conversation: DeepSeekConversation, ids: List<String>) {
        prefs.edit()
            .putString("chat.${conversation.id}", Json.encodeToString(conversation))
            .putString("index", Json.encodeToString(ids))
            .apply()
    }

    fun delete(id: String, ids: List<String>, activeId: String?) {
        prefs.edit()
            .remove("chat.$id")
            .putString("index", Json.encodeToString(ids))
            .putString("active", activeId)
            .apply()
    }
}
