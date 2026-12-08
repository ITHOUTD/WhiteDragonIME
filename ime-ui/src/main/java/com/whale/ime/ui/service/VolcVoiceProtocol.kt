package com.whale.ime.ui.service

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import org.json.JSONObject

/** Volcengine ASR binary framing. The PCM is little-endian; frame lengths and sequences are big-endian. */
internal object VolcVoiceProtocol {
    const val sampleRate = 16_000
    const val packetSize = sampleRate * 2 / 5 // 200 ms of mono PCM S16LE
    private const val responseLimit = 2 * 1024 * 1024

    data class Result(val text: String?, val final: Boolean, val error: Int? = null)

    fun config(): ByteArray {
        val payload = JSONObject()
            .put("audio", JSONObject().put("format", "pcm").put("codec", "raw")
                .put("rate", sampleRate).put("bits", 16).put("channel", 1))
            .put("request", JSONObject().put("model_name", "bigmodel").put("result_type", "full")
                .put("enable_nonstream", true).put("enable_punc", true).put("enable_itn", true))
            .toString().encodeToByteArray()
        return frame(0x10, 0x11, payload)
    }

    fun audio(pcm: ByteArray, final: Boolean): ByteArray = frame(if (final) 0x22 else 0x20, 0x01, pcm)

    private fun frame(type: Int, format: Int, payload: ByteArray): ByteArray {
        val compressed = ByteArrayOutputStream().apply { GZIPOutputStream(this).use { it.write(payload) } }.toByteArray()
        return ByteBuffer.allocate(8 + compressed.size).put(0x11).put(type.toByte()).put(format.toByte())
            .put(0).putInt(compressed.size).put(compressed).array()
    }

    fun parse(frame: ByteArray): Result {
        require(frame.size in 8..responseLimit)
        val header = frame[0].toInt() and 0xff
        val length = (header and 0xf) * 4
        require(header shr 4 == 1 && length in 4..frame.size - 4)
        val data = ByteBuffer.wrap(frame).apply { position(length) }
        val type = (frame[1].toInt() and 0xff) shr 4
        val flags = frame[1].toInt() and 0xf
        if (type == 0xf) {
            require(data.remaining() >= 8)
            val code = data.int
            require(data.int == data.remaining())
            return Result(null, true, code)
        }
        require(type == 9)
        if (flags and 1 != 0) {
            require(data.remaining() >= 8)
            data.int
        }
        val size = data.int
        require(size == data.remaining())
        if (size == 0) return Result(null, flags and 2 != 0)
        val compressed = ByteArray(size).also(data::get)
        val payload = when (frame[2].toInt() and 0xf) {
            0 -> compressed
            1 -> GZIPInputStream(compressed.inputStream()).use { it.readNBytes(responseLimit + 1) }
            else -> error("Unknown response compression")
        }
        require(payload.size <= responseLimit)
        val root = JSONObject(payload.decodeToString())
        val code = root.optInt("code")
        if (code != 0) return Result(null, true, code)
        val body = root.optJSONObject("payload_msg") ?: root
        val result = body.optJSONObject("result") ?: body.optJSONArray("result")?.optJSONObject(0)
        return Result(result?.opt("text") as? String, flags and 2 != 0 || root.optBoolean("is_last_package"))
    }
}
