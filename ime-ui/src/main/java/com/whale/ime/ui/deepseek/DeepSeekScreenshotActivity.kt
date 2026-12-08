package com.whale.ime.ui.deepseek

import android.Manifest
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import java.util.UUID

internal sealed interface ScreenshotResult {
    data class Captured(val imageId: String) : ScreenshotResult
    data class Unavailable(val message: String) : ScreenshotResult
}

internal object DeepSeekCameraConsent {
    private var pending: Pair<String, (Boolean) -> Unit>? = null

    fun begin(callback: (Boolean) -> Unit): String? {
        if (pending != null) return null
        return UUID.randomUUID().toString().also { pending = it to callback }
    }

    fun isPending(id: String?): Boolean = pending?.first?.let { it == id } ?: false

    fun complete(id: String?, granted: Boolean) {
        val request = pending?.takeIf { it.first == id } ?: return
        pending = null
        request.second(granted)
    }

    fun cancel(id: String?) {
        if (isPending(id)) pending = null
    }
}

/** Main-thread handoff; the capture thread may check whether a request is still pending. */
internal object DeepSeekScreenshot {
    @Volatile private var pending: Pair<String, (ScreenshotResult) -> Unit>? = null

    fun begin(callback: (ScreenshotResult) -> Unit): String? {
        if (pending != null) return null
        val id = UUID.randomUUID().toString()
        pending = id to callback
        return id
    }

    fun isPending(id: String?): Boolean = pending?.first?.let { it == id } ?: false

    fun complete(id: String?, result: ScreenshotResult): Boolean {
        val request = pending?.takeIf { it.first == id } ?: return false
        pending = null
        request.second(result)
        return true
    }

    fun cancel(id: String?) {
        if (isPending(id)) pending = null
    }
}

class DeepSeekScreenshotActivity : ComponentActivity() {
    private val requestId get() = intent.getStringExtra(EXTRA_CAPTURE_ID)
    private val cameraId get() = intent.getStringExtra(EXTRA_CAMERA_PERMISSION_ID)
    private val cameraConsent = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        DeepSeekCameraConsent.complete(cameraId, granted)
        finish()
    }
    private var handedOff = false
    private val consent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val id = requestId
        val grant = result.data
        if (DeepSeekScreenshot.isPending(id)) {
            if (result.resultCode == RESULT_OK && grant != null) {
                handedOff = runCatching {
                    val bounds = windowManager.maximumWindowMetrics.bounds
                    startForegroundService(Intent(this, DeepSeekCaptureService::class.java)
                        .putExtra(EXTRA_CAPTURE_ID, id)
                        .putExtra(DeepSeekCaptureService.EXTRA_WIDTH, bounds.width())
                        .putExtra(DeepSeekCaptureService.EXTRA_HEIGHT, bounds.height())
                        .putExtra(DeepSeekCaptureService.EXTRA_GRANT, grant))
                    true
                }.getOrDefault(false)
                if (!handedOff) finishWith("系统未能启动截图")
            } else finishWith("已取消截图")
        }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (cameraId != null) {
            if (!DeepSeekCameraConsent.isPending(cameraId)) finish()
            else if (savedInstanceState == null) {
                runCatching { cameraConsent.launch(Manifest.permission.CAMERA) }.onFailure { finish() }
            }
            return
        }
        if (!DeepSeekScreenshot.isPending(requestId)) {
            finish()
        } else if (savedInstanceState == null) {
            runCatching {
                consent.launch(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent())
            }.onFailure {
                finishWith("系统无法打开截图授权")
                finish()
            }
        }
    }

    private fun finishWith(message: String) {
        DeepSeekScreenshot.complete(requestId, ScreenshotResult.Unavailable(message))
    }

    override fun onDestroy() {
        if (isFinishing) {
            if (cameraId != null) DeepSeekCameraConsent.complete(cameraId, false)
            else if (!handedOff) finishWith("已取消截图")
        }
        super.onDestroy()
    }

    internal companion object {
        const val EXTRA_CAPTURE_ID = "deepseek_capture_id"
        const val EXTRA_CAMERA_PERMISSION_ID = "deepseek_camera_permission_id"
    }
}
