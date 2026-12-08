package com.whale.ime.ui.deepseek

import java.net.HttpURLConnection
import java.net.URL
import java.io.File
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.json.JSONObject
import com.whale.ime.agent.AgentToolCall
import com.whale.ime.agent.ToolCallAccumulator

@Serializable
internal data class ChatMessage(
    val content: String,
    val assistant: Boolean = false,
    val reasoning: String = "",
    val imageId: String? = null,
    val document: DeepSeekDocument? = null,
    /** Agent 模式：这条消息是「工具结果」，需与 [toolCallId] 配对回填 */
    val toolCallId: String? = null,
    /** Agent 模式：assistant 消息里携带的工具调用 */
    val toolCalls: List<AgentToolCall> = emptyList(),
    /** Completed web exchanges kept with the visible answer and replayed only in the API history. */
    val webHistory: List<ChatMessage> = emptyList(),
) {
    /** 工具调用在气泡里的标题（如 insert_text） */
    val toolLabel: String? get() = if (toolCalls.isNotEmpty()) toolCalls.joinToString("、") { it.name } else null
}

internal sealed interface ChatEvent {
    data class Answer(val text: String) : ChatEvent
    data class Thinking(val text: String) : ChatEvent
    /** Agent 模式：模型要求调用工具（流结束时一次性给出，保证参数已拼完整） */
    data class ToolCalls(val calls: List<AgentToolCall>) : ChatEvent
    data class Finished(val reason: String?) : ChatEvent
}

/** Chat Completions request and SSE delta handling follow DeepSeek's MIT-licensed chat-demo. */
internal object DeepSeekClient {
    fun uploadDocument(key: String, document: DeepSeekDocument, file: File): Flow<DeepSeekDocument> = callbackFlow {
        check(file.isFile) { "文件草稿已无法读取，请重新选择" }
        val connection = URL("https://api.deepseek.com/files").openConnection() as HttpURLConnection
        val worker = launch(Dispatchers.IO) {
            try {
                val boundary = "ime-upload-${UUID.randomUUID()}"
                val prefix = documentUploadHeader(boundary, document)
                val suffix = "\r\n--$boundary--\r\n".encodeToByteArray()
                connection.requestMethod = "POST"
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 15_000
                connection.readTimeout = 255_000
                connection.doOutput = true
                connection.setRequestProperty("Authorization", "Bearer $key")
                connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                connection.setFixedLengthStreamingMode(prefix.size.toLong() + file.length() + suffix.size)
                connection.outputStream.use { output ->
                    output.write(prefix)
                    file.inputStream().use { it.copyTo(output, 64 * 1024) }
                    output.write(suffix)
                }
                val status = connection.responseCode
                check(status in 200..299) {
                    when (status) {
                        400 -> "DeepSeek 无法解析此文件，请检查格式或文件密码"
                        408, 504 -> "文件上传或解析超时，请重试"
                        413 -> "文件超过 DeepSeek 上传上限"
                        500 -> "DeepSeek 未能完成文件解析，请重试"
                        else -> httpMessage(status)
                    }
                }
                val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { JSONObject(it.readText()) }
                val remoteId = body.optString("id")
                check(remoteId.startsWith("file-api-")) { "DeepSeek 未返回有效的文件编号" }
                send(document.copy(
                    remoteId = remoteId,
                    expiresAt = body.optLong("expires_at").takeIf { it > 0 },
                ))
                close()
            } catch (error: Exception) {
                close(error)
            } finally {
                connection.disconnect()
            }
        }
        awaitClose {
            worker.cancel()
            connection.disconnect()
        }
    }

    internal fun documentUploadHeader(boundary: String, document: DeepSeekDocument): ByteArray {
        val filename = document.name.takeLast(120).map { char ->
            if (char.isISOControl() || char == '"' || char == '\\' || char == '/') '_' else char
        }.joinToString("")
        return buildString {
            append("--$boundary\r\nContent-Disposition: form-data; name=\"purpose\"\r\n\r\n${document.purpose}\r\n")
            append("--$boundary\r\nContent-Disposition: form-data; name=\"expires_after[anchor]\"\r\n\r\ncreated_at\r\n")
            append("--$boundary\r\nContent-Disposition: form-data; name=\"expires_after[seconds]\"\r\n\r\n2592000\r\n")
            append("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"$filename\"\r\n")
            append("Content-Type: application/octet-stream\r\n\r\n")
        }.encodeToByteArray()
    }

    fun stream(
        key: String,
        model: DeepSeekModel,
        effort: DeepSeekEffort,
        history: List<ChatMessage>,
        imageFile: (String) -> File,
        tokenLimit: Int? = null,
        tools: JsonArray? = null,
        systemPrompt: String? = null,
        allowToolCalls: Boolean = true,
    ): Flow<ChatEvent> = callbackFlow {
        val connection = URL("https://api.deepseek.com/chat/completions")
            .openConnection() as HttpURLConnection
        val reader = launch(Dispatchers.IO) {
            try {
                connection.requestMethod = "POST"
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 15_000
                connection.readTimeout = 90_000
                connection.doOutput = true
                connection.setRequestProperty("Authorization", "Bearer $key")
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.setRequestProperty("Accept", "text/event-stream")
                val payload = requestBody(model, effort, history, imageFile, tokenLimit, tools, systemPrompt, allowToolCalls)
                connection.setFixedLengthStreamingMode(payload.size)
                connection.outputStream.use { it.write(payload) }
                val status = connection.responseCode
                if (status !in 200..299) throw IllegalStateException(httpMessage(status))
                var reason: String? = null
                var done = false
                val pending = ToolCallAccumulator()
                connection.inputStream.bufferedReader(Charsets.UTF_8).use { input ->
                    while (isActive) {
                        val line = input.readLine() ?: break
                        if (!line.startsWith("data:")) continue
                        val data = line.substringAfter(':').trim()
                        if (data == "[DONE]") {
                            done = true
                            break
                        }
                        if (data.isEmpty()) continue
                        val frame = JSONObject(data)
                        if (frame.has("error")) throw IllegalStateException("DeepSeek 返回了对话错误")
                        val choice = frame.optJSONArray("choices")?.optJSONObject(0) ?: continue
                        if (!choice.isNull("finish_reason")) reason = choice.optString("finish_reason")
                        val delta = choice.optJSONObject("delta") ?: continue
                        val reasoning = if (delta.isNull("reasoning_content")) ""
                            else delta.optString("reasoning_content")
                        if (reasoning.isNotEmpty()) send(ChatEvent.Thinking(reasoning))
                        val content = if (delta.isNull("content")) "" else delta.optString("content")
                        if (content.isNotEmpty()) send(ChatEvent.Answer(content))
                        if (tools != null) delta.optJSONArray("tool_calls")?.let { calls ->
                            for (i in 0 until calls.length()) {
                                val item = calls.optJSONObject(i) ?: continue
                                val fn = item.optJSONObject("function")
                                pending.accept(
                                    item.optInt("index", i),
                                    item.textOrNull("id"),
                                    fn?.textOrNull("name"),
                                    fn?.textOrNull("arguments"),
                                )
                            }
                        }
                    }
                }
                if (!done && reason == null) throw IllegalStateException("流式连接提前断开")
                if (!pending.isEmpty()) send(ChatEvent.ToolCalls(pending.finish()))
                send(ChatEvent.Finished(reason))
                close()
            } catch (error: Exception) {
                close(error)
            } finally {
                connection.disconnect()
            }
        }
        awaitClose {
            reader.cancel()
            connection.disconnect()
        }
    }

    fun streamWithWeb(
        key: String,
        model: DeepSeekModel,
        effort: DeepSeekEffort,
        history: List<ChatMessage>,
        imageFile: (String) -> File,
        onLookup: () -> Unit,
        onExchanges: (List<ChatMessage>) -> Unit,
    ): Flow<ChatEvent> = flow {
        val network = DeepSeekWeb.Turn(key)
        val exchanges = mutableListOf<ChatMessage>()
        val previous = history.flatMap { it.webHistory + it }
        repeat(6) { step ->
            val answer = StringBuilder()
            val reasoning = StringBuilder()
            var calls = emptyList<AgentToolCall>()
            var reason: String? = null
            stream(key, model, effort, previous + exchanges, imageFile,
                tools = DeepSeekWeb.tools, systemPrompt = DeepSeekWeb.prompt, allowToolCalls = step < 5).collect { event ->
                when (event) {
                    is ChatEvent.Answer -> { answer.append(event.text); emit(event) }
                    is ChatEvent.Thinking -> { reasoning.append(event.text); emit(event) }
                    is ChatEvent.ToolCalls -> calls = event.calls
                    is ChatEvent.Finished -> reason = event.reason
                }
            }
            if (calls.isEmpty()) {
                onExchanges(exchanges.toList())
                emit(ChatEvent.Finished(reason))
                return@flow
            }
            check(step < 5 && reason == "tool_calls" && calls.size <= 8) { "DeepSeek 返回的联网调用不完整" }
            onLookup()
            exchanges += ChatMessage(answer.toString(), assistant = true, reasoning = reasoning.toString(), toolCalls = calls)
            for (call in calls) {
                exchanges += ChatMessage(network.execute(call.name, call.args()), toolCallId = call.id)
            }
        }
    }

    internal fun requestBody(
        model: DeepSeekModel,
        effort: DeepSeekEffort,
        history: List<ChatMessage>,
        imageFile: (String) -> File,
        tokenLimit: Int? = null,
        tools: JsonArray? = null,
        systemPrompt: String? = null,
        allowToolCalls: Boolean = true,
    ): ByteArray {
        val images = history.mapNotNull { it.imageId }.distinct().associateWith(imageFile)
        val documents = history.mapNotNull { it.document }
        check((images.isEmpty() && documents.isEmpty()) || model.supportsImages) { "请用 Flash 发送附件" }
        val now = System.currentTimeMillis() / 1000
        check(documents.all { it.remoteId != null && (it.expiresAt == null || it.expiresAt > now) }) {
            "对话中的文件已失效，请在新对话中重新添加"
        }
        check(images.values.all { it.isFile }) { "有图片已无法读取，请在新对话中重新添加" }
        // Base64 expands each file by 4/3. Check before encoding and again for the full JSON.
        check(images.values.sumOf { it.length() } <= MAX_REQUEST_BYTES * 3L / 4) {
            "本轮携带的图片过大，请在新对话中继续"
        }
        val body = buildJsonObject {
            put("model", model.id)
            if (tokenLimit != null) {
                put("max_tokens", tokenLimit)
                // Agent 模式带 tools 时不能再要求 json_object（两者互斥）
                if (tools == null) put("response_format", buildJsonObject { put("type", "json_object") })
            }
            put("stream", true)
            put("thinking", buildJsonObject {
                put("type", if (effort == DeepSeekEffort.OFF) "disabled" else "enabled")
            })
            if (effort != DeepSeekEffort.OFF) put("reasoning_effort", effort.id)
            if (tools != null) {
                put("tools", tools)
                if (!allowToolCalls) put("tool_choice", "none")
            }
            put("messages", buildJsonArray {
                if (systemPrompt != null) add(buildJsonObject {
                    put("role", "system")
                    put("content", systemPrompt)
                })
                history.forEach { message ->
                    // 工具结果 / 带工具调用的 assistant 消息：按 OpenAI 兼容格式序列化
                    if (message.toolCallId != null) {
                        add(buildJsonObject {
                            put("role", "tool")
                            put("tool_call_id", message.toolCallId)
                            put("content", message.content)
                        })
                        return@forEach
                    }
                    if (message.toolCalls.isNotEmpty()) {
                        add(buildJsonObject {
                            put("role", "assistant")
                            put("content", message.content.ifBlank { "" })
                            if (tools != null && effort != DeepSeekEffort.OFF) put("reasoning_content", message.reasoning)
                            put("tool_calls", buildJsonArray {
                                message.toolCalls.forEach { call ->
                                    add(buildJsonObject {
                                        put("id", call.id)
                                        put("type", "function")
                                        put("function", buildJsonObject {
                                            put("name", call.name)
                                            put("arguments", call.arguments)
                                        })
                                    })
                                }
                            })
                        })
                        return@forEach
                    }
                    val image = message.imageId?.let(images::get)
                    add(buildJsonObject {
                        put("role", if (message.assistant) "assistant" else "user")
                        if (message.assistant && tools != null && effort != DeepSeekEffort.OFF) {
                            put("reasoning_content", message.reasoning)
                        }
                        val documentId = message.document?.remoteId
                        if (image == null && documentId == null) {
                            put("content", message.content)
                        } else {
                            check(!message.assistant)
                            put("content", buildJsonArray {
                                if (message.content.isNotBlank()) add(buildJsonObject {
                                    put("type", "text")
                                    put("text", message.content)
                                })
                                if (image != null) add(buildJsonObject {
                                    put("type", "image_url")
                                    put("image_url", buildJsonObject {
                                        val bytes = Base64.getEncoder().encodeToString(image.readBytes())
                                        put("url", "data:image/jpeg;base64,$bytes")
                                    })
                                })
                                if (documentId != null) add(buildJsonObject {
                                    put("type", "file")
                                    put("file_id", documentId)
                                })
                            })
                        }
                    })
                }
            })
        }.toString().encodeToByteArray()
        check(body.size <= MAX_REQUEST_BYTES) { "本轮对话超过 DeepSeek 请求大小限制" }
        return body
    }

    private const val MAX_REQUEST_BYTES = 48 * 1024 * 1024

    private fun httpMessage(code: Int): String = when (code) {
        401 -> "API Key 无效，请检查 DeepSeek 设置"
        402 -> "DeepSeek API 账户余额不足"
        429 -> "请求过于频繁，请稍后重试"
        in 500..599 -> "DeepSeek 服务暂时不可用（$code）"
        else -> "DeepSeek 请求失败（$code）"
    }
}

/** org.json 的 optString 对显式 null 返回字符串 "null"，必须先用 isNull 判掉 */
private fun JSONObject.textOrNull(name: String): String? =
    if (!has(name) || isNull(name)) null else optString(name).takeIf { it.isNotEmpty() && it != "null" }
