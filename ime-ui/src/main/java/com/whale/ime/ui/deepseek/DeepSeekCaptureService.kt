package com.whale.ime.ui.deepseek

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.drawable.Icon
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import com.whale.ime.ui.R
import java.nio.ByteBuffer
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One projection per consent, with a surface attached only while taking a requested screenshot. */
class DeepSeekCaptureService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var worker: HandlerThread
    private lateinit var capture: Handler

    private var started = false
    private var destroyed = false
    private var stopRequested = false
    private var requestId: String? = null
    private var ended = false
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var captureVisible = true
    private var width = 1
    private var height = 1
    private val attachFrame = Runnable { attachForShot() }
    private val timeout = Runnable {
        finishShot(ScreenshotResult.Unavailable("没有可用的截图，请确认共享的应用仍可见且允许截屏"))
    }

    private val callback = object : MediaProjection.Callback() {
        override fun onStop() = endSession("系统已结束截图共享，请重新授权")

        override fun onCapturedContentResize(width: Int, height: Int) {
            if (ended || width <= 0 || height <= 0) return
            val (w, h) = imageSize(width, height)
            if (this@DeepSeekCaptureService.width == w && this@DeepSeekCaptureService.height == h) return
            this@DeepSeekCaptureService.width = w
            this@DeepSeekCaptureService.height = h
            if (reader != null) attachForShot()
        }

        override fun onCapturedContentVisibilityChanged(isVisible: Boolean) {
            captureVisible = isVisible
            if (isVisible) reader?.let(::onImage)
        }
    }

    override fun onCreate() {
        super.onCreate()
        worker = HandlerThread("DeepSeekScreenshot").also { it.start() }
        capture = Handler(worker.looper)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            requestStop()
            return START_NOT_STICKY
        }
        if (started) return START_NOT_STICKY
        started = true
        val id = intent?.getStringExtra(DeepSeekScreenshotActivity.EXTRA_CAPTURE_ID)
        val grant = intent?.getParcelableExtra(EXTRA_GRANT, Intent::class.java)
        try {
            val notificationManager = getSystemService(NotificationManager::class.java)
            notificationManager.createNotificationChannel(
                NotificationChannel(CHANNEL, "DS 截图共享", NotificationManager.IMPORTANCE_LOW),
            )
            val stop = PendingIntent.getService(this, NOTIFICATION,
                Intent(this, DeepSeekCaptureService::class.java).setAction(STOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val notification = Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_app_notification)
                .setLargeIcon(Icon.createWithResource(this, R.drawable.app_icon_art))
                .setContentTitle("DS 截图共享已开启")
                .setContentText("仅在点「截」时取一张画面")
                .setOngoing(true)
                .addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_ui_keyboard),
                    "结束共享", stop).build())
                .build()
            startForeground(NOTIFICATION, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } catch (_: RuntimeException) {
            DeepSeekScreenshot.complete(id, ScreenshotResult.Unavailable("系统未能启动截图"))
            stopSelf()
            return START_NOT_STICKY
        }
        if (grant == null || !DeepSeekScreenshot.isPending(id)) {
            DeepSeekScreenshot.complete(id, ScreenshotResult.Unavailable("截图授权已失效"))
            stopSelf()
            return START_NOT_STICKY
        }
        val metrics = resources.displayMetrics
        val (width, height) = imageSize(
            intent?.getIntExtra(EXTRA_WIDTH, metrics.widthPixels) ?: metrics.widthPixels,
            intent?.getIntExtra(EXTRA_HEIGHT, metrics.heightPixels) ?: metrics.heightPixels,
        )
        capture.post { begin(grant, id ?: return@post, width, height) }
        return START_NOT_STICKY
    }

    private fun begin(grant: Intent, id: String, width: Int, height: Int) {
        requestId = id
        this.width = width
        this.height = height
        try {
            val current = getSystemService(MediaProjectionManager::class.java)
                .getMediaProjection(Activity.RESULT_OK, grant) ?: error("No projection")
            projection = current
            current.registerCallback(callback, capture)
            display = current.createVirtualDisplay("DS screenshot", width, height,
                resources.displayMetrics.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                null, null, capture) ?: error("No virtual display")
            capture.postDelayed(attachFrame, 650)
            main.post {
                if (!destroyed) {
                    activeSession = this
                    sessionState.value = true
                }
            }
        } catch (_: Exception) {
            endSession("截图权限不可用，请重新授权")
        }
    }

    private fun scheduleShot(id: String) {
        if (ended || display == null || requestId != null) {
            deliver(id, ScreenshotResult.Unavailable("当前截图会话不可用，请重试"))
            return
        }
        if (Build.VERSION.SDK_INT < 34) {
            val metrics = resources.displayMetrics
            val size = imageSize(metrics.widthPixels, metrics.heightPixels)
            if ((width > height) != (size.first > size.second)) {
                val previousWidth = width
                width = height
                height = previousWidth
            }
        }
        requestId = id
        capture.postDelayed(attachFrame, 500)
    }

    private fun attachForShot() {
        if (ended || requestId == null) return
        if (!DeepSeekScreenshot.isPending(requestId)) {
            detachShot()
            return
        }
        val current = display ?: return
        try {
            current.resize(width, height, resources.displayMetrics.densityDpi)
            val replacement = newReader(width, height)
            val old = reader
            reader = replacement
            try {
                current.surface = replacement.surface
            } finally {
                old?.close()
            }
            if (!capture.hasCallbacks(timeout)) capture.postDelayed(timeout, 4_500)
        } catch (_: Exception) {
            finishShot(ScreenshotResult.Unavailable("无法读取截图，请重试"))
        }
    }

    private fun newReader(width: Int, height: Int): ImageReader =
        ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2).apply {
            setOnImageAvailableListener(::onImage, capture)
        }

    private fun onImage(source: ImageReader) {
        if (ended || requestId == null || source !== reader || !captureVisible) return
        if (!DeepSeekScreenshot.isPending(requestId)) {
            detachShot()
            return
        }
        try {
            val image = source.acquireLatestImage() ?: return
            val bitmap = image.use(::readBitmap)
            if (!hasVisiblePixels(bitmap)) {
                bitmap.recycle()
                return
            }
            val imageId = DeepSeekImages(applicationContext).saveBitmap(bitmap)
            finishShot(ScreenshotResult.Captured(imageId))
        } catch (_: Exception) {
            finishShot(ScreenshotResult.Unavailable("无法读取截图，请重试"))
        }
    }

    private fun detachShot(): String? {
        val id = requestId
        requestId = null
        capture.removeCallbacks(attachFrame)
        capture.removeCallbacks(timeout)
        if (reader != null) runCatching { display?.surface = null }
        runCatching { reader?.close() }
        reader = null
        return id
    }

    private fun finishShot(result: ScreenshotResult) {
        deliver(detachShot(), result)
    }

    private fun deliver(id: String?, result: ScreenshotResult) {
        main.post {
            if (result is ScreenshotResult.Captured) {
                val delivery = if (stopRequested || destroyed) {
                    ScreenshotResult.Unavailable("截图共享已结束")
                } else result
                if (!DeepSeekScreenshot.complete(id, delivery) || delivery !== result) {
                    DeepSeekImages(applicationContext).delete(result.imageId)
                }
            } else {
                DeepSeekScreenshot.complete(id, result)
            }
        }
    }

    private fun endSession(message: String) {
        if (ended) return
        ended = true
        val id = detachShot()
        runCatching { display?.release() }
        display = null
        projection?.let {
            runCatching { it.unregisterCallback(callback) }
            runCatching { it.stop() }
        }
        projection = null
        main.post {
            removeActiveSession()
            DeepSeekScreenshot.complete(id, ScreenshotResult.Unavailable(message))
            stopSelf()
        }
    }

    private fun removeActiveSession() {
        if (activeSession !== this) return
        activeSession = null
        sessionState.value = false
    }

    private fun requestStop() {
        stopRequested = true
        removeActiveSession()
        stopSelf()
    }

    override fun onDestroy() {
        destroyed = true
        removeActiveSession()
        capture.post {
            endSession("截图共享已结束")
            worker.quitSafely()
        }
        super.onDestroy()
    }

    private fun readBitmap(image: Image): Bitmap {
        val plane = image.planes.single()
        check(plane.pixelStride == 4)
        val rowBytes = image.width * plane.pixelStride
        val source = plane.buffer.duplicate()
        val pixels = ByteBuffer.allocateDirect(rowBytes * image.height)
        for (row in 0 until image.height) {
            val offset = row * plane.rowStride
            source.limit(offset + rowBytes)
            source.position(offset)
            pixels.put(source)
        }
        pixels.rewind()
        return Bitmap.createBitmap(image.width, image.height, Bitmap.Config.ARGB_8888).also {
            it.copyPixelsFromBuffer(pixels)
            it.setHasAlpha(false)
        }
    }

    private fun hasVisiblePixels(bitmap: Bitmap): Boolean {
        for (y in 1..8) {
            for (x in 1..8) {
                val pixel = bitmap.getPixel(bitmap.width * x / 9, bitmap.height * y / 9)
                if (pixel and 0x00FFFFFF != 0) return true
            }
        }
        return false
    }

    private fun imageSize(width: Int, height: Int): Pair<Int, Int> {
        val scale = minOf(1.0, 2560.0 / maxOf(width, height, 1))
        return (width * scale).roundToInt().coerceAtLeast(1) to (height * scale).roundToInt().coerceAtLeast(1)
    }

    internal companion object {
        const val EXTRA_GRANT = "deepseek_screenshot_grant"
        const val EXTRA_WIDTH = "deepseek_capture_width"
        const val EXTRA_HEIGHT = "deepseek_capture_height"
        private const val CHANNEL = "deepseek_screenshot"
        private const val NOTIFICATION = 4210
        private const val STOP = "com.whale.ime.action.STOP_DS_SCREENSHOT"
        private var activeSession: DeepSeekCaptureService? = null
        private val sessionState = MutableStateFlow(false)
        val sessionActive = sessionState.asStateFlow()

        fun captureNext(id: String): Boolean {
            val service = activeSession ?: return false
            return service.capture.post { service.scheduleShot(id) }
        }

        fun cancelShot(id: String) {
            val service = activeSession ?: return
            service.capture.post {
                if (service.requestId == id) service.detachShot()
            }
        }

        fun stopSharing() {
            activeSession?.requestStop()
        }
    }
}
