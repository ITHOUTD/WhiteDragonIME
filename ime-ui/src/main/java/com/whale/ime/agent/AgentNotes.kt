package com.whale.ime.agent

import com.whale.ime.notes.Note
import com.whale.ime.notes.NotesDao
import com.whale.ime.ui.notes.validNoteId
import org.json.JSONArray
import org.json.JSONObject

internal enum class NoteAccess(val operations: List<String>) {
    NONE(emptyList()),
    READ(listOf("search", "read")),
    CREATE(listOf("create")),
    ORGANIZE(listOf("create", "search", "read", "organize")),
}

internal object AgentNotes {
    const val TOOL = "local_notes"
    private val noteReference = Regex("""笔记|筆記|便签|便籤|备忘录|備忘錄|那(?:条|條|篇|则|則)笔记|\bnotes?\b""", RegexOption.IGNORE_CASE)
    private val readRequest = Regex(
        """查找|查询|搜尋|搜索|查看|打开|打開|读取|讀取|读(?:一下|一遍|读|我|这|笔记)|讀(?:一下|一遍|讀|我|這|筆記)|看看|找(?:到|出|一[找下])|帮我找|幫我找|列出|总结|總結|归纳|歸納|概括|润色|潤色|修复|修復|改写|改寫|改(?:错|錯)|校对|校對|翻译|翻譯|提取|回顾|回顧|检查|檢查|整理|优化|優化|写了(?:什么|啥)|寫了什麼|内容是什么|內容是什麼|记了(?:什么|啥)|記了什麼|接着.{0,5}(?:写|寫)|续写|續寫|\b(read|find|search|open|show|list|summari[sz]e|polish|proofread|rewrite|review|edit|translate|fix)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val denied = Regex(
        """(?:别|別|不要|无需|無需|不用|禁止|不许|不許|别去|別去)(?:再|去|帮我|幫我)?(?:打开|打開|读取|讀取|读|讀|查看|访问|訪問|查[找询詢]|搜索|搜尋|看)[^，。！？\n]{0,12}(?:笔记|筆記|便签|便籤|备忘录|備忘錄)|\b(?:do not|don't|never)\s+(?:read|open|search|access|view)\b[^.,!?\n]{0,30}\bnotes?\b""",
        RegexOption.IGNORE_CASE,
    )
    private val generalQuestion = Regex(
        """^(?:请问|請問|想知道)?\s*(?:如何|怎么|怎麼|怎样|怎樣|什么是|什麼是|how (?:to|do|can)\b|what is\b)""",
        RegexOption.IGNORE_CASE,
    )

    fun requestedAccess(text: String, selected: NoteAccess): NoteAccess =
        if (selected == NoteAccess.NONE && !denied.containsMatchIn(text) &&
            text.split('。', '！', '？', '\n').any { statement ->
                !generalQuestion.containsMatchIn(statement.trim()) &&
                    noteReference.containsMatchIn(statement) && readRequest.containsMatchIn(statement)
            }) NoteAccess.READ else selected

    fun skill(access: NoteAccess): AgentSkill {
        return AgentSkill(TOOL,
            "只处理用户明确要求的本地笔记。search 可省略 query 查看近期标题，read 可用 offset 分段读正文。",
            JSONObject().apply {
                put("operation", JSONObject().put("type", "string").put("enum", JSONArray(access.operations)))
                val fields = when (access) {
                    NoteAccess.NONE -> emptyList()
                    NoteAccess.READ -> listOf("id", "query")
                    NoteAccess.CREATE -> listOf("title", "body", "category", "tags")
                    NoteAccess.ORGANIZE -> listOf("title", "body", "category", "tags", "id", "query")
                }
                fields.forEach { put(it, JSONObject().put("type", "string")) }
                if ("read" in access.operations) put("offset", JSONObject().put("type", "integer").put("minimum", 0))
                if ("create" in access.operations) {
                    put("markdown", JSONObject().put("type", "boolean"))
                    put("pinned", JSONObject().put("type", "boolean"))
                }
            }, listOf("operation"))
    }

    suspend fun execute(access: NoteAccess, args: JSONObject, dao: () -> NotesDao): String {
        val operation = args.opt("operation") as? String
        if (operation !in access.operations) {
            return "失败：本轮没有授权此笔记操作"
        }
        val fields = when (operation) {
            "create" -> mapOf("title" to 120, "body" to 20_000, "category" to 80, "tags" to 240,
                "markdown" to 0, "pinned" to 0)
            "search" -> mapOf("query" to 120)
            "read" -> mapOf("id" to 36, "offset" to -1)
            "organize" -> mapOf("id" to 36, "category" to 80, "tags" to 240, "pinned" to 0)
            else -> return "失败：未知笔记操作"
        }
        for (key in args.keys()) {
            if (key == "operation") continue
            val limit = fields[key] ?: return "失败：笔记操作参数无效"
            val value = args.opt(key)
            if (limit == -1 && (value !is Int || value < 0) ||
                limit == 0 && value !is Boolean || limit > 0 && (value !is String || value.length > limit)) {
                return "失败：笔记操作参数格式或长度无效"
            }
        }
        val id = args.optString("id")
        if ((operation == "read" || operation == "organize") && !validNoteId(id)) return "失败：笔记 ID 无效"
        return when (operation) {
            "create" -> {
                val body = args.optString("body")
                if (body.isBlank()) return "失败：请提供非空正文"
                val note = Note(title = args.optString("title"), body = body,
                    category = args.optString("category").trim(), tags = args.optString("tags"),
                    markdown = args.optBoolean("markdown", true), pinned = args.optBoolean("pinned"))
                dao().save(note)
                "已创建笔记，ID " + note.id
            }
            "search" -> {
                val query = args.optString("query").trim()
                JSONArray(dao().search(query, 12).map(::summary)).toString()
            }
            "read" -> {
                val note = dao().find(id) ?: return "失败：找不到该笔记"
                val start = characterBoundary(note.body, args.optInt("offset", 0).coerceAtMost(note.body.length))
                val end = characterBoundary(note.body, start + minOf(6000, note.body.length - start))
                summary(note).put("body", note.body.substring(start, end))
                    .put("next_offset", if (end < note.body.length) end else JSONObject.NULL).toString()
            }
            else -> {
                val category = (args.opt("category") as? String)?.trim()
                val tags = args.opt("tags") as? String
                val pinned = args.opt("pinned") as? Boolean
                if (category == null && tags == null && pinned == null) return "失败：没有要整理的字段"
                if (dao().organize(id, category, tags, pinned, System.currentTimeMillis()) == 1) "已整理笔记"
                else "失败：找不到该笔记"
            }
        }
    }

    private fun summary(note: Note) = JSONObject().put("id", note.id).put("title", note.label.take(120))
        .put("category", note.category.take(80)).put("tags", note.tags.take(240)).put("pinned", note.pinned)
        .put("modified_at", java.time.Instant.ofEpochMilli(note.modified).toString())

    private fun characterBoundary(text: String, index: Int): Int =
        if (index > 0 && index < text.length && text[index].isLowSurrogate() && text[index - 1].isHighSurrogate())
            index - 1 else index
}
