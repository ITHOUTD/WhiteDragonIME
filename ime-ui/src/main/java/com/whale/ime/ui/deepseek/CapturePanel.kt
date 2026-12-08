package com.whale.ime.ui.deepseek

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.*
import android.media.ImageReader
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun CapturePanel(onCancel: () -> Unit, onUse: (ByteArray) -> Unit, onRequestCamera: () -> Unit) {
    val context = LocalContext.current
    val manager = context.getSystemService(CameraManager::class.java)
    val devices = remember(manager) {
        runCatching {
            manager.cameraIdList.map { id -> id to manager.getCameraCharacteristics(id) }
                .sortedBy { if (it.second.get(CameraCharacteristics.LENS_FACING) ==
                    CameraCharacteristics.LENS_FACING_BACK) 0 else 1 }
        }.getOrDefault(emptyList())
    }
    var index by remember { mutableIntStateOf(0) }
    var image by remember { mutableStateOf<ByteArray?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var ready by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    val granted = context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    val device = devices.getOrNull(index)
    val camera = remember(device, revision) {
        device?.let { CameraPreview(manager, it.first, it.second, { ready = it }, { error = it }, { image = it }) }
    }
    DisposableEffect(camera) { onDispose { camera?.close() } }

    val preview by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, image) {
        value = withContext(Dispatchers.Default) {
            image?.let { bytes ->
                val frame = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@withContext null
                val rotation = runCatching {
                    val exif = androidx.exifinterface.media.ExifInterface(bytes.inputStream())
                    exif.rotationDegrees
                }.getOrDefault(0)
                if (rotation == 0) frame.asImageBitmap() else android.graphics.Bitmap.createBitmap(
                    frame, 0, 0, frame.width, frame.height, android.graphics.Matrix().apply {
                        postRotate(rotation.toFloat())
                    }, true,
                ).also { if (it !== frame) frame.recycle() }.asImageBitmap()
            }
        }
    }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().background(colors.surface).padding(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            PanelAction("返回对话", onCancel)
            if (image == null && devices.size > 1 && granted) PanelAction("切换摄像头") {
                ready = false
                error = null
                index = (index + 1) % devices.size
            }
        }
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            when {
                image != null -> preview?.let {
                    Image(it, "拍摄照片预览", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                } ?: Text("正在加载照片")
                !granted -> Text("请授予 Android 相机权限")
                camera == null -> Text("没有可用的相机")
                error != null -> Text(error.orEmpty(), color = colors.error)
                else -> key(camera) {
                    AndroidView(factory = { TextureView(it).apply {
                        camera.screenRotation = { display?.rotation ?: Surface.ROTATION_0 }
                        surfaceTextureListener = camera
                    } },
                        modifier = Modifier.fillMaxSize(), onRelease = { camera.close() })
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            when {
                image != null -> {
                    PanelAction("重拍") { ready = false; error = null; image = null; revision++ }
                    if (preview != null) PanelAction("使用照片") { image?.let(onUse) }
                }
                !granted -> PanelAction("授予相机权限", onRequestCamera)
                error != null -> PanelAction("重试") { ready = false; error = null; revision++ }
                ready -> PanelAction("拍照") { camera?.capture() }
                camera != null -> Text("正在打开相机…", modifier = Modifier.padding(6.dp))
            }
        }
    }
}

@Suppress("DEPRECATION")
private class CameraPreview(
    private val manager: CameraManager,
    private val id: String,
    private val device: CameraCharacteristics,
    private val onReady: (Boolean) -> Unit,
    private val onError: (String) -> Unit,
    private val onImage: (ByteArray) -> Unit,
) : TextureView.SurfaceTextureListener {
    private val main = Handler(Looper.getMainLooper())
    private var camera: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    private var surface: Surface? = null
    private var closed = false
    private var capturing = false
    var screenRotation: () -> Int = { Surface.ROTATION_0 }

    @SuppressLint("MissingPermission")
    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        if (closed) return
        try {
            val map = checkNotNull(device.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP))
            val sizes = map.getOutputSizes(ImageFormat.JPEG).orEmpty()
            val size = sizes.filter { maxOf(it.width, it.height) <= 1600 }
                .maxByOrNull { it.width * it.height } ?: sizes.minBy { it.width * it.height }
            val previewSizes = map.getOutputSizes(SurfaceTexture::class.java).orEmpty()
            val display = previewSizes.filter { maxOf(it.width, it.height) <= 1280 }
                .maxByOrNull { it.width * it.height } ?: previewSizes.minBy { it.width * it.height }
            texture.setDefaultBufferSize(display.width, display.height)
            val preview = Surface(texture).also { surface = it }
            val output = ImageReader.newInstance(size.width, size.height, ImageFormat.JPEG, 2).also { reader = it }
            output.setOnImageAvailableListener({ source ->
                if (!closed) {
                    val bytes = source.acquireNextImage()?.use { image ->
                        image.planes[0].buffer.let { buffer -> ByteArray(buffer.remaining()).also(buffer::get) }
                    }
                    if (bytes != null) onImage(bytes)
                }
            }, main)
            manager.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(opened: CameraDevice) {
                    if (closed) { opened.close(); return }
                    camera = opened
                    try {
                        opened.createCaptureSession(listOf(preview, output.surface), object : CameraCaptureSession.StateCallback() {
                            override fun onConfigured(active: CameraCaptureSession) {
                                if (closed) { active.close(); return }
                                session = active
                                try {
                                    val request = opened.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                                        addTarget(preview)
                                    }.build()
                                    active.setRepeatingRequest(request, null, main)
                                    onReady(true)
                                } catch (_: Exception) { fail() }
                            }
                            override fun onConfigureFailed(active: CameraCaptureSession) { active.close(); fail() }
                        }, main)
                    } catch (_: Exception) { fail() }
                }
                override fun onDisconnected(opened: CameraDevice) { opened.close(); fail() }
                override fun onError(opened: CameraDevice, error: Int) { opened.close(); fail() }
            }, main)
        } catch (_: Exception) { fail() }
    }

    fun capture() {
        val opened = camera ?: return
        val output = reader ?: return
        if (closed || capturing) return
        capturing = true
        onReady(false)
        try {
            val request = opened.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                addTarget(output.surface)
                val sensor = device.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
                val front = device.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT
                val rotation = screenRotation() * 90
                set(CaptureRequest.JPEG_ORIENTATION, (sensor + (if (front) rotation else -rotation) + 360) % 360)
            }.build()
            session?.capture(request, object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureFailed(session: CameraCaptureSession, request: CaptureRequest, failure: CaptureFailure) {
                    fail()
                }
            }, main) ?: fail()
            main.postDelayed({ if (!closed && capturing) fail() }, 4_000)
        } catch (_: Exception) { fail() }
    }

    private fun fail() {
        if (closed) return
        close()
        onReady(false)
        onError("相机不可用。设备可能禁止输入法窗口访问相机，或相机正在被占用。")
    }

    fun close() {
        if (closed) return
        closed = true
        capturing = false
        screenRotation = { Surface.ROTATION_0 }
        runCatching { session?.close() }
        runCatching { camera?.close() }
        reader?.close()
        surface?.release()
        session = null
        camera = null
        reader = null
        surface = null
    }

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean { close(); return true }
    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {}
    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {}
}
