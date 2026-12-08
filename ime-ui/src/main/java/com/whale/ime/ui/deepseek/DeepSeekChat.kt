package com.whale.ime.ui.deepseek

import android.net.Uri
import android.view.View
import com.whale.ime.ui.editor.LocalDraftConnection
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.TextFieldValue
import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class DeepSeekChat(view: View) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val settings = DeepSeekSettings(view.context)
    private val history = DeepSeekHistory(view.context)
    private val images = DeepSeekImages(view.context.applicationContext)
    private val documents = DeepSeekDocuments(view.context.applicationContext)
    private var request: Job? = null
    private var opened = false

    var draft by mutableStateOf(TextFieldValue(""))
        private set

    /** 清空草稿：draft 的 setter 是本类私有的，Agent 模式提交后需要这个入口 */
    fun clearDraft() { draft = TextFieldValue("") }
    val connection = LocalDraftConnection(view) { draft = it }

    var conversations by mutableStateOf(emptyList<DeepSeekConversation>())
        private set
    var activeId by mutableStateOf<String?>(null)
        private set
    private var reply by mutableStateOf<PendingReply?>(null)
    private var notices by mutableStateOf(emptyMap<String, String>())
    private var importingChatId by mutableStateOf<String?>(null)

    val messages: List<ChatMessage>
        get() {
            val conversation = activeConversation ?: return emptyList()
            val currentReply = reply?.takeIf { it.chatId == conversation.id } ?: return conversation.messages
            val pending = conversation.messages + currentReply.question
            return if (currentReply.answer.content.isEmpty() && currentReply.answer.reasoning.isEmpty()) {
                pending
            } else pending + currentReply.answer
        }
    val running: Boolean get() = reply?.chatId?.let { it == activeId } ?: false
    val anotherChatRunning: Boolean get() = reply != null && !running
    val runningChatId: String? get() = reply?.chatId
    val status: String? get() = if (importingAttachment) "正在读取附件…" else activeId?.let(notices::get)
    val importingAttachment: Boolean get() = importingChatId != null && importingChatId == activeId
    val canPickAttachment: Boolean get() = importingChatId == null && !running
    val draftImageId: String? get() = if (running) null else activeConversation?.draftImageId
    val draftDocument: DeepSeekDocument? get() = if (running) null else activeConversation?.draftDocument
    val hasDraftAttachment: Boolean get() = draftImageId != null || draftDocument != null
    val draftAttachmentCount: Int get() = listOfNotNull(draftImageId, draftDocument).size
    val usesAttachments: Boolean get() = hasDraftAttachment ||
        messages.any { it.imageId != null || it.document != null }
    val expandedHeight: DeepSeekPanelHeight get() = settings.expandedHeight
    val pickerHeight: DeepSeekPanelHeight? get() = settings.pickerHeight

    fun imageFile(id: String) = images.file(id)

    var model by mutableStateOf(settings.model)
        private set
    var effort by mutableStateOf(settings.effort)
        private set
    var hasKey by mutableStateOf(false)
        private set

    private val activeConversation get() = conversations.firstOrNull { it.id == activeId }

    fun open() {
        if (!opened) {
            opened = true
            conversations = history.load()
            val selected = conversations.firstOrNull { it.id == history.activeId }
                ?: conversations.firstOrNull()
            if (selected == null) newChat() else activate(selected)
        }
        refreshKey()
    }

    fun attachPhoto(uri: Uri) = attachPhotoFrom { images.importFrom(uri) }

    fun attachCapturedPhoto(bytes: ByteArray) = attachPhotoFrom { images.importCaptured(bytes) }

    private fun attachPhotoFrom(read: () -> String) = importAttachment(
        read = read,
        discard = images::delete,
        onImported = { conversation, imageId ->
            store(conversation.copy(draftImageId = imageId))
            images.delete(conversation.draftImageId)
        },
    )

    fun attachDocument(entry: DeepSeekDocumentEntry) = importAttachment(
        read = { documents.import(entry) },
        discard = documents::deleteLocal,
        onImported = { conversation, document ->
            store(conversation.copy(draftDocument = document))
            documents.deleteLocal(conversation.draftDocument)
        },
    )

    private fun <T : Any> importAttachment(
        read: () -> T,
        discard: (T?) -> Unit,
        onImported: (DeepSeekConversation, T) -> Unit,
    ) {
        val id = activeId ?: return
        if (!canPickAttachment) return
        importingChatId = id
        scope.launch {
            var imported: T? = null
            try {
                val item = withContext(Dispatchers.IO) { read().also { imported = it } }
                val conversation = conversations.firstOrNull { it.id == id } ?: return@launch
                onImported(conversation, item)
                imported = null
                notices = notices - id
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (conversations.any { it.id == id }) {
                    val message = (error as? IllegalStateException)?.message ?: "无法读取附件，请重新选择"
                    notices = notices + (id to message)
                }
            } finally {
                discard(imported)
                importingChatId = null
            }
        }
    }

    fun removeDraftImage() {
        val conversation = activeConversation ?: return
        val id = draftImageId ?: return
        store(conversation.copy(draftImageId = null))
        images.delete(id)
    }

    fun removeDraftDocument() {
        val conversation = activeConversation ?: return
        val document = draftDocument ?: return
        store(conversation.copy(draftDocument = null))
        documents.deleteLocal(document)
    }

    private fun refreshKey() {
        hasKey = runCatching { !settings.readKey().isNullOrBlank() }.getOrDefault(false)
    }

    fun selectModel(value: DeepSeekModel) {
        settings.model = value
        model = value
    }

    fun selectEffort(value: DeepSeekEffort) {
        settings.effort = value
        effort = value
    }

    fun saveDraft() {
        val conversation = activeConversation ?: return
        if (conversation.draft != draft.text) store(conversation.copy(draft = draft.text))
    }

    fun newChat() {
        val current = activeConversation
        if (current != null && !running && messages.isEmpty() && draft.text.isBlank() && !hasDraftAttachment) return
        saveDraft()
        val conversation = DeepSeekConversation()
        store(conversation, first = true)
        activate(conversation)
    }

    fun selectChat(id: String) {
        if (activeId == id) return
        val next = conversations.firstOrNull { it.id == id } ?: return
        saveDraft()
        activate(next)
    }

    fun deleteChat(id: String) {
        val deleted = conversations.firstOrNull { it.id == id } ?: return
        conversations = conversations.filterNot { it.id == id }
        if (activeId == id) {
            activeId = null
            connection.replaceDraft("")
            conversations.firstOrNull()?.let(::activate) ?: newChat()
        }
        history.delete(id, conversations.map { it.id }, activeId)
        notices = notices - id
        val inFlightImage = reply?.takeIf { it.chatId == id }?.question?.imageId
        if (reply?.chatId == id) request?.cancel()
        images.delete(inFlightImage)
        images.delete(deleted.draftImageId)
        documents.deleteLocal(deleted.draftDocument)
        deleted.messages.forEach { images.delete(it.imageId) }
    }

    private fun activate(conversation: DeepSeekConversation) {
        activeId = conversation.id
        connection.replaceDraft(conversation.draft)
        history.setActive(conversation.id)
    }

    private fun store(conversation: DeepSeekConversation, first: Boolean = false) {
        conversations = if (first) {
            listOf(conversation) + conversations.filterNot { it.id == conversation.id }
        } else {
            conversations.map { if (it.id == conversation.id) conversation else it }
        }
        history.save(conversation, conversations.map { it.id })
    }

    fun send() {
        val conversation = activeConversation ?: return
        sendTurn(conversation, draft.text.trim(), conversation.draftImageId, conversation.draftDocument)
    }

    fun sendVoice(conversationId: String, text: String): Boolean {
        val conversation = activeConversation?.takeIf { it.id == conversationId } ?: return false
        if (text.isBlank() || reply != null || importingChatId == conversationId) return false
        return sendTurn(conversation, text, null, null, consumeDraft = false)
    }

    val canScreenshot: Boolean get() = hasKey && reply == null && !importingAttachment && activeId != null

    fun useScreenshot(conversationId: String, result: ScreenshotResult) {
        val conversation = conversations.firstOrNull { it.id == conversationId }
        when (result) {
            is ScreenshotResult.Unavailable -> if (conversation != null) {
                notices = notices + (conversationId to result.message)
            } else Unit
            is ScreenshotResult.Captured -> {
                if (conversation == null || !sendTurn(conversation, "", result.imageId, null, consumeDraft = false)) {
                    images.delete(result.imageId)
                }
            }
        }
    }

    private fun sendTurn(
        conversation: DeepSeekConversation,
        prompt: String,
        imageId: String?,
        draftDocument: DeepSeekDocument?,
        consumeDraft: Boolean = true,
    ): Boolean {
        if (reply != null || importingChatId == conversation.id) {
            if (!consumeDraft) notices = notices + (conversation.id to "对话正在处理其他请求，请重新截图")
            return false
        }
        if (prompt.isEmpty() && imageId == null && draftDocument == null) return false
        val key = runCatching { settings.readKey() }.getOrNull()
        if (key.isNullOrBlank()) {
            refreshKey()
            notices = notices + (conversation.id to "请先填写 DeepSeek API Key")
            return false
        }
        val id = conversation.id
        var question = ChatMessage(prompt, imageId = imageId, document = draftDocument?.copy(keyFingerprint = null))
        val withAttachments = imageId != null || draftDocument != null ||
            conversation.messages.any { it.imageId != null || it.document != null }
        val selectedModel = if (withAttachments) DeepSeekModel.FLASH else model
        val selectedEffort = effort
        val answer = StringBuilder()
        val reasoning = StringBuilder()
        var exchanges = emptyList<ChatMessage>()
        var result: String? = null
        reply = PendingReply(id, question)
        notices = notices + (id to "正在连接…")
        if (consumeDraft) {
            connection.replaceDraft("")
            store(conversation.copy(draft = ""), first = true)
        }
        request = scope.launch {
            try {
                val now = System.currentTimeMillis() / 1000
                check(conversation.messages.none { (it.document?.expiresAt ?: Long.MAX_VALUE) <= now }) {
                    "对话中的文件已失效，请在新对话中重新添加"
                }
                if (draftDocument != null) {
                    notices = notices + (id to "正在准备文件…")
                    val uploaded = documents.ensureUploaded(key, draftDocument)
                    if (uploaded != draftDocument) {
                        val target = conversations.firstOrNull { it.id == id } ?: return@launch
                        store(target.copy(draftDocument = uploaded))
                        question = question.copy(document = uploaded.copy(keyFingerprint = null))
                        reply = PendingReply(id, question)
                    }
                    notices = notices + (id to "正在连接…")
                }
                val turn = conversation.messages + question
                val events = if (prompt.isBlank()) {
                    DeepSeekClient.stream(key, selectedModel, selectedEffort, turn, images::file)
                } else {
                    DeepSeekClient.streamWithWeb(key, selectedModel, selectedEffort, turn, images::file,
                        onLookup = {
                            answer.clear()
                            reasoning.clear()
                            reply = PendingReply(id, question)
                            notices = notices + (id to "正在联网查找资料…")
                        },
                        onExchanges = { exchanges = it },
                    )
                }
                events.collect { event ->
                    when (event) {
                        is ChatEvent.Thinking -> reasoning.append(event.text)
                        is ChatEvent.Answer -> answer.append(event.text)
                        is ChatEvent.ToolCalls -> Unit
                        is ChatEvent.Finished -> {
                            result = when {
                                event.reason == "length" -> "已达到本次输出长度上限"
                                event.reason == "content_filter" -> "DeepSeek 已停止生成此内容"
                                answer.isEmpty() -> "DeepSeek 没有返回回答"
                                else -> null
                            }
                            return@collect
                        }
                    }
                    reply = PendingReply(id, question,
                        ChatMessage(answer.toString(), assistant = true, reasoning = reasoning.toString()))
                    if (id in notices) notices = notices - id
                }
            } catch (cancelled: CancellationException) {
                result = "已停止生成"
                throw cancelled
            } catch (error: Exception) {
                result = when (error) {
                    is SocketTimeoutException -> "连接超时，请重试"
                    is IOException -> "网络连接中断，请重试"
                    is IllegalStateException -> error.message ?: "发送失败，请重试"
                    else -> "无法读取 DeepSeek 的回复"
                }
            } finally {
                conversations.firstOrNull { it.id == id }?.let { target ->
                    val currentDraft = if (activeId == id) draft.text else target.draft
                    val restoredDraft = if (consumeDraft && answer.isEmpty() && currentDraft.isEmpty()) prompt else currentDraft
                    if (activeId == id && restoredDraft != currentDraft) connection.replaceDraft(restoredDraft)
                    val savedMessages = if (answer.isEmpty()) target.messages
                        else target.messages + question + ChatMessage(
                            answer.toString(), assistant = true, reasoning = reasoning.toString(),
                            webHistory = exchanges,
                        )
                    store(target.copy(
                        messages = savedMessages,
                        draft = restoredDraft,
                        draftImageId = target.draftImageId.takeUnless { answer.isNotEmpty() && it == imageId },
                        draftDocument = target.draftDocument.takeUnless {
                            answer.isNotEmpty() && it?.id == draftDocument?.id
                        },
                    ), first = true)
                    if (answer.isNotEmpty()) documents.deleteLocal(draftDocument)
                    if (answer.isEmpty() && target.draftImageId != imageId) images.delete(imageId)
                    notices = result?.let { notices + (id to it) } ?: (notices - id)
                }
                reply = null
            }
        }
        return true
    }

    fun stop() { if (running) request?.cancel() }

    fun close() {
        saveDraft()
        scope.cancel()
    }

    private data class PendingReply(
        val chatId: String,
        val question: ChatMessage,
        val answer: ChatMessage = ChatMessage("", assistant = true),
    )
}
