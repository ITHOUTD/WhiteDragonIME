package com.whale.ime.ui.service

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

internal class VoiceInput(private val context: Context) {
    var status by mutableStateOf("豆包实时语音")
        private set
    var partial by mutableStateOf("")
        private set
    var listening by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    private var session: VolcVoiceSession? = null
    private var noTextDismissal: Runnable? = null
    private val handler = Handler(Looper.getMainLooper())
    private val connectDeadline = Runnable { showProblem("连接豆包语音超时") }
    private val finalDeadline = Runnable {
        showProblem("豆包识别超时")
    }

    fun startProblem(): String? {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return "请在权限管理中授权麦克风"
        }
        if (!VolcVoiceSettings(context).configured) {
            return "请先在权限管理配置火山引擎 API Key"
        }
        return null
    }

    fun showProblem(message: String) {
        cancel()
        status = message
    }

    fun begin(commit: (String) -> Boolean, onFinished: () -> Unit) {
        cancel()
        lateinit var current: VolcVoiceSession
        current = VolcVoiceSession(
            context = context,
            onReady = { handler.post {
                if (session === current) {
                    handler.removeCallbacks(connectDeadline)
                    if (listening) status = "正在聆听…"
                }
            } },
            onPartial = { text -> handler.post { if (session === current) partial = text } },
            onFinal = { text -> handler.post {
                if (session === current) {
                    release()
                    partial = ""
                    when {
                        text.isBlank() -> {
                            status = "未识别到文字"
                            busy = true
                            val dismissal = Runnable { onFinished() }
                            noTextDismissal = dismissal
                            handler.postDelayed(dismissal, 900)
                        }
                        runCatching { commit(text) }.getOrDefault(false) -> onFinished()
                        else -> status = "当前输入框未能接收识别结果"
                    }
                }
            } },
            onError = { error -> handler.post {
                if (session === current) {
                    showProblem(error)
                }
            } },
        )
        session = current
        status = "正在连接豆包语音…"
        listening = true
        busy = true
        handler.postDelayed(connectDeadline, 10_000)
        current.start()
    }

    fun stop() {
        val current = session ?: return
        if (!listening) return
        listening = false
        status = "正在确认最终结果…"
        handler.removeCallbacks(connectDeadline)
        handler.postDelayed(finalDeadline, 12_000)
        current.stop()
    }

    fun cancel() {
        release()
        partial = ""
        status = "豆包实时语音"
    }

    private fun release() {
        noTextDismissal?.let(handler::removeCallbacks)
        noTextDismissal = null
        handler.removeCallbacks(connectDeadline)
        handler.removeCallbacks(finalDeadline)
        session?.cancel()
        session = null
        listening = false
        busy = false
    }
}
