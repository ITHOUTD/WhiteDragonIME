package com.whale.ime.agent
import android.content.Context
import android.net.Uri
import com.whale.ime.ui.deepseek.ChatEvent
import com.whale.ime.ui.deepseek.DeepSeekClient
import com.whale.ime.ui.deepseek.DeepSeekWeb
import com.whale.ime.ui.deepseek.DeepSeekSettings
import com.whale.ime.ui.deepseek.DeepSeekEffort
import com.whale.ime.ui.deepseek.DeepSeekModel
import com.whale.ime.ui.deepseek.DeepSeekDocument
import com.whale.ime.ui.deepseek.DeepSeekDocumentEntry
import com.whale.ime.ui.deepseek.DeepSeekDocuments
import com.whale.ime.ui.deepseek.DeepSeekImages
import com.whale.ime.ui.deepseek.ScreenshotResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.whale.ime.notes.NotesStore
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray

/**
 * Agent 会话：把「用户一句话」变成「模型 → 工具 → 结果 → 模型 …」的循环，
 * 并把对话按会话（会话列表可在面板里新建/切换/删除）持久化。
 *
 * 设计要点（对齐成熟 Agent 客户端的做法）：
 * - 工具调用按 **index** 累积分片，`arguments` 是字符串拼接而非对象合并；
 * - 循环有硬上限，且每步都可取消；
 * - 工具仅在发起任务的输入会话中有效；
 * - 状态变更都在主线程，网络与解析由 DeepSeekClient 负责；
 * - 每个会话独立保存，损坏的单条只丢它自己。
 */
internal class AgentSession(
    context: Context,
    private val host: AgentHost,
    private val store: AgentStore,
    private val keyProvider: () -> String?,
    private val phoneCapability: () -> PhoneCapability,
    private val launchPhoneTask: (String, (String) -> Unit) -> Boolean,
    private val phoneTaskError: () -> String,
    private val scope: CoroutineScope,
) {
    private val notesContext = context.applicationContext
    private val settings by lazy { DeepSeekSettings(notesContext) }
    private val observable = AgentObservable()
    val ui: AgentUiState get() = observable.state

    private val conversations = mutableListOf<AgentConversation>()
    private var activeId: String? = null

    /** 送给 API 的消息历史（与展示用的 turns 分开维护） */
    private val history = mutableListOf<AgentMessage>()
    private var job: Job? = null
    private var runId = 0
    private var editorTask = false
    private val images = DeepSeekImages(context)
    private val documents = DeepSeekDocuments(context)
    private var importingId: String? = null
    private var pendingPhoneResult: Pair<String, Any>? = null

    val running: Boolean get() = job?.isActive == true

    fun reportEditorReadError(message: String?) {
        observable.update { it.copy(error = message) }
    }

    init {
        restore()
    }

    // ---------------------------------------------------------------- 会话管理

    private fun restore() {
        conversations.clear()
        conversations.addAll(store.load())
        if (conversations.isEmpty()) {
            conversations.add(AgentConversation(updatedAt = now()))
        }
        activeId = store.activeId?.takeIf { id -> conversations.any { it.id == id } }
            ?: conversations.first().id
        loadActive()
        publish()
    }

    private fun active(): AgentConversation? = conversations.firstOrNull { it.id == activeId }

    val canPickAttachment: Boolean get() = activeId != null && !running && importingId == null

    fun attachPhoto(uri: Uri) = importImage { images.importFrom(uri) }

    fun attachCapturedPhoto(bytes: ByteArray) = importImage { images.importCaptured(bytes) }

    private fun importImage(read: () -> String) = importAttachment(read, images::delete) { conversation, imageId ->
        updateConversation(conversation.copy(draftImageId = imageId))
        images.delete(conversation.draftImageId)
    }

    fun attachDocument(entry: DeepSeekDocumentEntry) = importAttachment(
        { documents.import(entry) }, documents::deleteLocal,
    ) { conversation, document ->
        updateConversation(conversation.copy(draftDocument = document))
        documents.deleteLocal(conversation.draftDocument)
    }

    private fun <T : Any> importAttachment(
        read: () -> T, discard: (T?) -> Unit, accept: (AgentConversation, T) -> Unit,
    ) {
        val id = activeId ?: return
        if (!canPickAttachment) return
        importingId = id
        publish()
        scope.launch {
            var item: T? = null
            try {
                val value = withContext(Dispatchers.IO) { read().also { item = it } }
                val conversation = conversations.firstOrNull { it.id == id } ?: return@launch
                accept(conversation, value)
                item = null
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (id == activeId) observable.update { it.copy(error = error.message ?: "无法读取附件") }
            } finally {
                discard(item)
                importingId = null
                publish()
            }
        }
    }

    fun removeDraftImage() {
        val conversation = active()?.takeIf { canPickAttachment } ?: return
        updateConversation(conversation.copy(draftImageId = null))
        images.delete(conversation.draftImageId)
        publish()
    }

    fun removeDraftDocument() {
        val conversation = active()?.takeIf { canPickAttachment } ?: return
        updateConversation(conversation.copy(draftDocument = null))
        documents.deleteLocal(conversation.draftDocument)
        publish()
    }

    private fun loadActive() {
        val conversation = active() ?: return
        history.clear()
        conversation.messages.forEach { history.add(it.toRuntime()) }
        observable.update {
            it.copy(
                turns = conversation.turns.map { turn -> turn.toRuntime() },
                error = null,
            )
        }
    }

    fun newConversation() {
        if (running) stop()
        persistActive()
        val created = AgentConversation(updatedAt = now())
        conversations.add(0, created)
        activeId = created.id
        store.setActive(created.id)
        history.clear()
        observable.update { it.copy(turns = emptyList(), error = null) }
        persistActive()
        publish()
    }

    fun selectConversation(id: String) {
        if (id == activeId) return
        if (running) stop()
        persistActive()
        val target = conversations.firstOrNull { it.id == id } ?: return
        activeId = target.id
        store.setActive(target.id)
        loadActive()
        publish()
    }

    fun deleteConversation(id: String) {
        if (running && id == activeId) stop()
        val deleted = conversations.firstOrNull { it.id == id } ?: return
        if (pendingPhoneResult?.first == id) pendingPhoneResult = null
        discardConversationFiles(deleted)
        conversations.removeAll { it.id == id }
        val order = conversations.map { it.id }
        if (conversations.isEmpty()) {
            val created = AgentConversation(updatedAt = now())
            conversations.add(created)
            activeId = created.id
            store.delete(id, conversations.map { it.id }, created.id)
            store.setActive(created.id)
            history.clear()
            observable.update { it.copy(turns = emptyList()) }
        } else {
            if (activeId == id) {
                activeId = conversations.first().id
                store.delete(id, order, activeId)
                store.setActive(conversations.first().id)
                loadActive()
            } else {
                store.delete(id, order, activeId)
            }
        }
        persistActive()
        publish()
    }

    private fun discardConversationFiles(conversation: AgentConversation) {
        images.delete(conversation.draftImageId)
        documents.deleteLocal(conversation.draftDocument)
        conversation.messages.forEach { images.delete(it.imageId) }
    }

    private fun updateConversation(conversation: AgentConversation) {
        val index = conversations.indexOfFirst { it.id == conversation.id }
        if (index < 0) return
        conversations[index] = conversation
        store.save(conversation, conversations.map { it.id })
    }

    private fun persistActive() {
        val index = conversations.indexOfFirst { it.id == activeId }
        if (index < 0) return
        val updated = conversations[index].copy(
            turns = observable.state.turns.map { it.toStored() },
            messages = history.map { it.toStored() },
            updatedAt = now(),
        )
        conversations[index] = updated
        store.save(updated, conversations.map { it.id })
    }

    private fun publish() {
        val summaries = conversations
            .sortedByDescending { it.updatedAt }
            .map { AgentConversationSummary(it.id, it.title, it.turns.size) }
        val active = active()
        observable.update {
            it.copy(conversations = summaries, activeId = activeId,
                draftImageId = active?.draftImageId, draftDocument = active?.draftDocument,
                importingAttachment = importingId != null)
        }
    }

    // ---------------------------------------------------------------- 提交与循环

    fun submit(text: String, noteAccess: NoteAccess = NoteAccess.NONE, editorValid: () -> Boolean): Boolean {
        val conversation = active()?.takeIf { canPickAttachment } ?: return false
        if (text.isBlank() && conversation.draftImageId == null && conversation.draftDocument == null) return false
        if (!editorValid()) {
            observable.update { it.copy(error = "当前输入框不可用于 Agent 操作") }
            return false
        }
        val access = if (settings.agentNotesEnabled) AgentNotes.requestedAccess(text, noteAccess) else NoteAccess.NONE
        return submitTurn(conversation, text, conversation.draftImageId, conversation.draftDocument,
            consumeDraft = true, editorValid = editorValid, noteAccess = access)
    }

    fun submitVoice(conversationId: String, text: String, editorValid: () -> Boolean): Boolean {
        val conversation = active()?.takeIf { it.id == conversationId && canPickAttachment } ?: return false
        if (text.isBlank() || !editorValid()) return false
        val access = if (settings.agentNotesEnabled) {
            AgentNotes.requestedAccess(text, NoteAccess.NONE)
        } else NoteAccess.NONE
        return submitTurn(conversation, text, null, null,
            consumeDraft = false, editorValid = editorValid, noteAccess = access, allowEditorTools = true)
    }

    fun useScreenshot(conversationId: String, result: ScreenshotResult) {
        val conversation = active()?.takeIf { it.id == conversationId && canPickAttachment }
        when (result) {
            is ScreenshotResult.Captured -> {
                if (conversation == null || !submitTurn(conversation, "请分析这张截图", result.imageId, null,
                        consumeDraft = false, editorValid = { activeId == conversationId })) {
                    images.delete(result.imageId)
                }
            }
            is ScreenshotResult.Unavailable -> if (activeId == conversationId) {
                observable.update { it.copy(error = result.message) }
            }
        }
    }

    private fun submitTurn(
        conversation: AgentConversation, text: String, imageId: String?, document: DeepSeekDocument?,
        consumeDraft: Boolean, editorValid: () -> Boolean,
        noteAccess: NoteAccess = NoteAccess.NONE,
        allowEditorTools: Boolean = consumeDraft,
    ): Boolean {
        if (running) return false
        val effort = settings.agentEffort
        editorTask = allowEditorTools
        observable.update { it.copy(error = null, running = true, phase = AgentPhase.THINKING) }
        val id = ++runId
        val task = scope.launch(start = CoroutineStart.LAZY) {
            var recorded = false
            try {
                val key = withContext(Dispatchers.IO) { keyProvider() }
                if (key.isNullOrBlank()) {
                    observable.update { it.copy(error = "请先在 DS 里配置 DeepSeek API Key") }
                    return@launch
                }
                if (!editorValid()) return@launch
                val uploaded = document?.let { documents.ensureUploaded(key, it) }
                if (!editorValid()) return@launch
                appendTurn(AgentTurn.User(text, imageId, uploaded?.name))
                history.add(AgentMessage.user(text, imageId, uploaded?.copy(keyFingerprint = null)))
                recorded = true
                if (consumeDraft) {
                    updateConversation(conversation.copy(draftImageId = null, draftDocument = null))
                    documents.deleteLocal(document)
                    publish()
                }
                if (allowEditorTools && imageId == null && document == null &&
                    PhoneTaskRouting.isExplicitPhoneTask(text) && phoneCapability() == PhoneCapability.READY) {
                    val message = if (delegatePhone(text)) "手机任务已启动，可在 Agent 中查看进度。"
                        else "手机任务未启动：" + phoneTaskError()
                    appendTurn(AgentTurn.Notice(message))
                    return@launch
                }
                runLoop(key, editorValid, allowTools = allowEditorTools && text.isNotBlank(), task = text,
                    noteAccess = noteAccess, effort = effort)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                observable.update { it.copy(error = error.message ?: "执行失败") }
            } finally {
                if (!consumeDraft && !recorded) images.delete(imageId)
                if (runId == id) {
                    job = null
                    observable.update { it.copy(running = false, phase = AgentPhase.IDLE, activeTool = null) }
                    persistActive()
                    publish()
                }
            }
        }
        job = task
        task.start()
        return true
    }

    fun stop() {
        val task = job ?: return
        runId++
        job = null
        task.cancel()
        observable.update { it.copy(running = false, phase = AgentPhase.IDLE, activeTool = null) }
        persistActive()
        publish()
    }

    fun stopEditorTask() {
        if (editorTask) stop()
    }

    private fun delegatePhone(task: String): Boolean {
        val conversationId = activeId ?: return false
        val token = Any()
        pendingPhoneResult = conversationId to token
        val started = launchPhoneTask(task) { result ->
            if (pendingPhoneResult?.second !== token) return@launchPhoneTask
            pendingPhoneResult = null
            val conversation = conversations.firstOrNull { it.id == conversationId } ?: return@launchPhoneTask
            val message = "手机任务结果：$result"
            val turn = AgentTurn.Notice(message)
            val response = AgentMessage.assistant(message)
            if (activeId == conversationId) {
                appendTurn(turn)
                history.add(response)
                persistActive()
            } else {
                updateConversation(conversation.copy(
                    turns = conversation.turns + turn.toStored(),
                    messages = conversation.messages + response.toStored(),
                    updatedAt = now(),
                ))
            }
            publish()
        }
        if (!started) pendingPhoneResult = null
        return started
    }

    private suspend fun runLoop(key: String, editorValid: () -> Boolean, allowTools: Boolean, task: String,
        noteAccess: NoteAccess, effort: DeepSeekEffort) {
        val priorNotes = history.flatMap { it.toolCalls }.filter { it.name == AgentNotes.TOOL }.map { it.id }.toSet()
        var phoneAttempted = false
        var editorModified = false
        val web = DeepSeekWeb.Turn(key)
        repeat(6) {
            if (!editorValid()) return
            val capability = phoneCapability()
            val includePhone = allowTools && !phoneAttempted && !editorModified && capability == PhoneCapability.READY
            val tools = when {
                !allowTools -> null
                phoneAttempted -> DeepSeekWeb.tools
                else -> DeepSeekWeb.withTools(Json.parseToJsonElement(
                    AgentSkills.toolsJson(includePhone, noteAccess.takeIf { settings.agentNotesEnabled }
                        ?: NoteAccess.NONE).toString(),
                ) as JsonArray)
            }
            val answer = StringBuilder()
            val reasoning = StringBuilder()
            var priorNoteTurn = false
            var previewLength = 0
            var toolCalls = emptyList<AgentToolCall>()
            var finishReason: String? = null
            DeepSeekClient.stream(
                key = key,
                model = DeepSeekModel.FLASH,
                effort = effort,
                history = history.filter { allowTools || (it.toolCallId == null && it.toolCalls.isEmpty()) }
                    .map { message ->
                        if (message.role == "user") priorNoteTurn = false
                        when {
                            message.toolCallId in priorNotes -> AgentMessage.tool(
                                checkNotNull(message.toolCallId), "历史笔记操作，内容仅供原授权轮次使用",
                            ).toChatMessage()
                            message.toolCalls.any { it.id in priorNotes } -> {
                                priorNoteTurn = true
                                AgentMessage.assistantWithCalls(message.content.orEmpty(), message.toolCalls.map {
                                    if (it.id in priorNotes) it.copy(arguments = "{}") else it
                                }).toChatMessage()
                            }
                            else -> message.toChatMessage(reasoning = if (priorNoteTurn) "" else message.reasoning)
                        }
                    },
                imageFile = images::file,
                tools = tools,
                systemPrompt = agentSystemPrompt(capability, includePhone) +
                    if (allowTools) "\n" + DeepSeekWeb.prompt else "",
            ).collect { event ->
                when (event) {
                    is ChatEvent.Answer -> {
                        answer.append(event.text)
                        if (answer.length - previewLength >= 32) {
                            showAnswer(answer.toString(), previewLength == 0)
                            previewLength = answer.length
                        }
                    }
                    is ChatEvent.ToolCalls -> toolCalls = event.calls
                    is ChatEvent.Finished -> finishReason = event.reason
                    is ChatEvent.Thinking -> reasoning.append(event.text)
                }
            }
            if (answer.length > previewLength) showAnswer(answer.toString(), previewLength == 0)
            if (!editorValid()) return
            if (!allowTools || toolCalls.isEmpty()) {
                if (answer.isNotBlank()) history.add(AgentMessage.assistant(answer.toString(), reasoning.toString()))
                else appendTurn(AgentTurn.Notice("DeepSeek 未返回正文或可执行工具"))
                return
            }
            check(finishReason == "tool_calls" && toolCalls.size <= 8) { "DeepSeek 返回的工具调用不完整" }
            val toolMessage = AgentMessage.assistantWithCalls(answer.toString(), toolCalls, reasoning.toString())
            val phoneCall = toolCalls.firstOrNull { it.name == AgentSkills.PHONE_TOOL && it.args()?.length() == 0 }
            if (phoneCall != null && includePhone) {
                phoneAttempted = true
                val now = phoneCapability()
                val started = now == PhoneCapability.READY && delegatePhone(task)
                val status = when {
                    started -> "手机任务已启动，可在 Agent 中查看进度。"
                    now != PhoneCapability.READY -> "手机任务未启动：" + now.description
                    else -> "手机任务未启动：" + phoneTaskError()
                }
                history.add(toolMessage)
                history.addAll(toolCalls.map { call ->
                    AgentMessage.tool(call.id, if (call.id == phoneCall.id) status else "本批操作由手机任务负责")
                })
                appendTurn(AgentTurn.Notice(status))
                if (started) return
                return@repeat
            }
            val toolResults = mutableListOf<AgentMessage>()
            for (call in toolCalls) {
                if (!editorValid()) return
                val args = call.args()
                observable.update { it.copy(phase = AgentPhase.TOOL, activeTool = call.name) }
                val started = now()
                val output = when {
                    args == null -> "失败：工具参数不是有效的 JSON 对象"
                    call.name == AgentSkills.PHONE_TOOL -> "失败：" + if (includePhone) "工具参数必须为空对象" else capability.description
                    !editorValid() -> return
                    else -> try {
                        if (DeepSeekWeb.isWebTool(call.name)) {
                            web.execute(call.name, args)
                        } else if (call.name == AgentNotes.TOOL) {
                            if (!allowTools || phoneAttempted || host.isPasswordField || !settings.agentNotesEnabled)
                                "失败：本轮未授权笔记"
                            else AgentNotes.execute(noteAccess, args) { NotesStore.dao(notesContext) }
                        } else if (phoneAttempted) "失败：本步骤只提供联网工具"
                        else AgentSkills.execute(host, call.name, args)
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        "失败：执行异常"
                    }
                }
                if (!editorValid()) return
                if (!output.startsWith("失败") && call.name in editorActions) editorModified = true
                toolResults.add(AgentMessage.tool(call.id, output))
                val display = if (DeepSeekWeb.isWebTool(call.name) && !output.startsWith("失败")) "已获取网页资料" else output
                appendTurn(AgentTurn.Tool(AgentToolTrace(call.name, call.arguments, display,
                    !output.startsWith("失败"), now() - started)))
            }
            // 只在收齐每个调用的结果后，保存完整的工具往返记录。
            history.add(toolMessage)
            history.addAll(toolResults)
            observable.update { it.copy(phase = AgentPhase.THINKING, activeTool = null) }
        }
        appendTurn(AgentTurn.Notice("已达到本轮工具调用轮次上限"))
    }

    private fun showAnswer(text: String, first: Boolean) {
        if (first) appendTurn(AgentTurn.Assistant(text))
        else replaceLastAssistant(text)
    }

    // ---------------------------------------------------------------- 展示

    private fun appendTurn(turn: AgentTurn) {
        observable.update { it.copy(turns = it.turns + turn) }
    }

    /** 把流式增量写回最后一条助手气泡（主线程调用） */
    private fun replaceLastAssistant(snapshot: String) {
        observable.update { current ->
            val index = current.turns.indexOfLast { it is AgentTurn.Assistant }
            if (index < 0) current.copy(turns = current.turns + AgentTurn.Assistant(snapshot))
            else current.copy(
                turns = current.turns.toMutableList().also { it[index] = AgentTurn.Assistant(snapshot) }
            )
        }
    }

    private fun now(): Long = System.currentTimeMillis()

    private companion object {
        val editorActions = setOf("insert_text", "send", "press_key", "clipboard_write")
    }
}
