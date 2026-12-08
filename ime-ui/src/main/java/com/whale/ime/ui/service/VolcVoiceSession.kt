package com.whale.ime.ui.service

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString

internal class VolcVoiceSession(
    private val context: Context,
    private val onReady: () -> Unit,
    private val onPartial: (String) -> Unit,
    private val onFinal: (String) -> Unit,
    private val onError: (String) -> Unit,
) : WebSocketListener() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val done = AtomicBoolean(false)
    private val finishing = AtomicBoolean(false)
    private val finalAudioSent = AtomicBoolean(false)
    // Retain the beginning of speech while the WebSocket handshake is in progress.
    private val audio = Channel<AudioPacket>(capacity = 56)
    private data class AudioPacket(val pcm: ByteArray, val final: Boolean)
    @Volatile private var socket: WebSocket? = null
    private var transcript = ""

    fun start() {
        scope.launch {
            val settings = VolcVoiceSettings(context)
            val key = runCatching { settings.readKey() }.getOrElse {
                fail("无法读取火山引擎 API Key，请在权限管理重新保存")
                return@launch
            }
            if (key.isNullOrBlank()) {
                fail("请在权限管理配置火山引擎 API Key")
                return@launch
            }
            try {
                if (done.get()) return@launch
                val requestId = UUID.randomUUID().toString()
                val request = Request.Builder().url("wss://openspeech.bytedance.com/api/v3/sauc/bigmodel_async")
                    .header("X-Api-Key", key)
                    .header("X-Api-Resource-Id", settings.resource)
                    .header("X-Api-Request-Id", requestId)
                    .build()
                val connection = client.newWebSocket(request, this@VolcVoiceSession)
                socket = connection
                if (done.get()) {
                    connection.cancel()
                    return@launch
                }
                capture()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                fail("无法连接豆包语音，请检查网络和 API Key")
            }
        }
    }

    override fun onOpen(webSocket: WebSocket, response: Response) {
        if (done.get()) { webSocket.cancel(); return }
        if (!webSocket.send(VolcVoiceProtocol.config().toByteString())) {
            fail("语音连接已断开")
            return
        }
        onReady()
        scope.launch {
            try {
                for (packet in audio) {
                    val frame = VolcVoiceProtocol.audio(packet.pcm, packet.final).toByteString()
                    if (packet.final) finalAudioSent.set(true)
                    check(!done.get() && webSocket.queueSize() < 256 * 1024 && webSocket.send(frame))
                    if (packet.final) break
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                fail("语音流传输失败")
            }
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun capture() {
        val rate = VolcVoiceProtocol.sampleRate
        val channel = AudioFormat.CHANNEL_IN_MONO
        val format = AudioFormat.ENCODING_PCM_16BIT
        var recorder: AudioRecord? = null
        try {
            if (!finishing.get()) {
                val minimum = AudioRecord.getMinBufferSize(rate, channel, format)
                check(minimum > 0)
                recorder = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, channel, format,
                    maxOf(minimum, 2 * VolcVoiceProtocol.packetSize))
                check(recorder.state == AudioRecord.STATE_INITIALIZED)
                if (!done.get() && !finishing.get()) {
                    recorder.startRecording()
                    check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                }
            }
            val buffer = ShortArray(VolcVoiceProtocol.packetSize / 2)
            var count = 0
            while (!done.get() && !finishing.get() && scope.isActive) {
                val size = recorder?.read(buffer, count, buffer.size - count, AudioRecord.READ_NON_BLOCKING) ?: break
                if (size < 0) throw IOException("Audio record failed")
                count += size
                if (count == buffer.size) {
                    enqueueAudio(buffer, count, false)
                    count = 0
                } else {
                    delay(10)
                }
            }
            if (!done.get() && finishing.get()) {
                // If the final buffer is exactly aligned, append a brief silent PCM tail.
                if (count == 0) {
                    buffer.fill(0, 0, rate / 50)
                    count = rate / 50
                }
                enqueueAudio(buffer, count, true)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            fail("录音或语音流传输失败")
        } finally {
            recorder?.let {
                runCatching { it.stop() }
                it.release()
            }
        }
    }

    private fun enqueueAudio(samples: ShortArray, count: Int, final: Boolean) {
        val bytes = ByteBuffer.allocate(count * 2).order(ByteOrder.LITTLE_ENDIAN)
        bytes.asShortBuffer().put(samples, 0, count)
        check(!done.get() && audio.trySend(AudioPacket(bytes.array(), final)).isSuccess)
    }

    override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
        if (done.get()) return
        val result = runCatching { VolcVoiceProtocol.parse(bytes.toByteArray()) }.getOrElse {
            fail("无法解析豆包语音响应")
            return
        }
        result.error?.let {
            if (it == 45000002) complete(webSocket, "")
            else fail("豆包识别失败（$it）")
            return
        }
        result.text?.let { transcript = it }
        if (result.final) {
            if (!finalAudioSent.get()) {
                fail("豆包语音已提前结束，请重试")
                return
            }
            complete(webSocket, transcript.trim())
        } else if (result.text != null) {
            onPartial(transcript)
        }
    }

    private fun complete(webSocket: WebSocket, text: String) {
        if (!done.compareAndSet(false, true)) return
        audio.cancel()
        scope.cancel()
        webSocket.close(1000, null)
        onFinal(text)
    }

    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
        if (!done.get()) fail("语音连接已关闭，未收到最终结果")
    }

    override fun onMessage(webSocket: WebSocket, text: String) {
        fail("收到无法识别的豆包语音响应")
    }

    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
        fail(when (response?.code) {
            401, 403 -> "豆包鉴权失败，请检查 Key、产品开通和计费类型"
            429 -> "豆包语音超出调用额度或并发限制"
            null -> "豆包语音连接失败，请检查网络"
            else -> "豆包语音连接失败（HTTP ${response.code}）"
        })
    }

    fun stop() { finishing.set(true) }

    fun cancel() {
        if (!done.compareAndSet(false, true)) return
        audio.cancel()
        scope.cancel()
        socket?.cancel()
    }

    private fun fail(message: String) {
        if (!done.compareAndSet(false, true)) return
        audio.cancel()
        scope.cancel()
        socket?.cancel()
        onError(message)
    }

    private companion object {
        val client: OkHttpClient by lazy {
            OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS)
                .pingInterval(15, TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()
        }
    }
}
