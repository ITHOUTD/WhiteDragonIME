package com.whale.ime.ui.deepseek

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun DeepSeekPhotoPreview(imageFile: File, modifier: Modifier = Modifier, onOpen: (File) -> Unit) {
    val bitmap by produceState<ImageBitmap?>(null, imageFile) {
        value = withContext(Dispatchers.IO) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(imageFile.path, bounds)
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 720) sample *= 2
            BitmapFactory.decodeFile(imageFile.path, BitmapFactory.Options().apply { inSampleSize = sample })
                ?.asImageBitmap()
        }
    }
    Box(
        modifier.clip(RoundedCornerShape(percent = 10))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(enabled = bitmap != null, onClickLabel = "查看大图", role = Role.Button) {
                onOpen(imageFile)
            },
        contentAlignment = Alignment.Center,
    ) {
        val preview = bitmap
        if (preview != null) {
            Image(preview, contentDescription = "附加图片", modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit)
        } else {
            Text("图片", color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall)
        }
    }
}
