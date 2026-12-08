package com.whale.ime.ui.deepseek

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun DeepSeekPhotoOverlay(
    photo: File?,
    colors: ColorScheme,
    modifier: Modifier,
    onClose: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        Column(if (photo == null) modifier else modifier.clearAndSetSemantics {}, content = content)
        if (photo != null) {
            MaterialTheme(colorScheme = colors) {
                PhotoViewer(photo, onClose, Modifier.matchParentSize())
            }
        }
    }
}

@Composable
private fun PhotoViewer(file: File, onClose: () -> Unit, modifier: Modifier) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    var photo by remember(file) { mutableStateOf<ImageBitmap?>(null) }
    var loading by remember(file) { mutableStateOf(true) }
    var saving by remember(file) { mutableStateOf(false) }
    var status by remember(file) { mutableStateOf<String?>(null) }
    LaunchedEffect(file) {
        photo = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(file.path)?.asImageBitmap() }
        loading = false
    }

    Column(
        modifier.background(colors.surface).pointerInput(Unit) {
            // Keep touches on the viewer while chat and its scroll position remain composed.
            awaitPointerEventScope { while (true) awaitPointerEvent() }
        },
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onClose) { Text("返回聊天") }
            Text("图片", Modifier.weight(1f), color = colors.onSurface)
            TextButton(enabled = photo != null && !saving, onClick = {
                saving = true
                status = null
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { DeepSeekImages(context).saveToGallery(file) }
                        status = "已保存到相册"
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        status = "保存失败，请重试"
                    } finally {
                        saving = false
                    }
                }
            }) { Text(if (saving) "正在保存…" else "保存到相册") }
        }
        status?.let {
            Text(it, Modifier.padding(horizontal = 12.dp), color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.labelMedium)
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clipToBounds(), contentAlignment = Alignment.Center) {
            val image = photo
            if (image == null) {
                Text(if (loading) "正在打开图片…" else "图片已不可用", color = colors.onSurfaceVariant)
            } else {
                val fit = minOf(constraints.maxWidth.toFloat() / image.width, constraints.maxHeight.toFloat() / image.height)
                var scale by remember(file) { mutableFloatStateOf(1f) }
                var pan by remember(file) { mutableStateOf(Offset.Zero) }
                val transform = rememberTransformableState { zoom, drag, _ ->
                    val nextScale = (scale * zoom).coerceIn(1f, 4f)
                    val maxX = ((image.width * fit * nextScale - constraints.maxWidth) / 2).coerceAtLeast(0f)
                    val maxY = ((image.height * fit * nextScale - constraints.maxHeight) / 2).coerceAtLeast(0f)
                    pan = Offset((pan.x + drag.x).coerceIn(-maxX, maxX), (pan.y + drag.y).coerceIn(-maxY, maxY))
                    scale = nextScale
                }
                Image(
                    image, contentDescription = "聊天图片",
                    modifier = Modifier.fillMaxSize().transformable(transform).graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = pan.x
                        translationY = pan.y
                    },
                    contentScale = ContentScale.Fit,
                )
            }
        }
    }
}
