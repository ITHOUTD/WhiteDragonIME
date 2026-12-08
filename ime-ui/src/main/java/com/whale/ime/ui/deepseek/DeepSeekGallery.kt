package com.whale.ime.ui.deepseek

import android.Manifest.permission.READ_MEDIA_IMAGES
import android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class DeepSeekPhotoAccess { NONE, SELECTED, ALL }

internal fun deepSeekPhotoAccess(context: Context): DeepSeekPhotoAccess = when {
    context.checkSelfPermission(READ_MEDIA_IMAGES) == PERMISSION_GRANTED -> DeepSeekPhotoAccess.ALL
    Build.VERSION.SDK_INT >= 34 &&
        context.checkSelfPermission(READ_MEDIA_VISUAL_USER_SELECTED) == PERMISSION_GRANTED ->
        DeepSeekPhotoAccess.SELECTED
    else -> DeepSeekPhotoAccess.NONE
}

internal fun deepSeekPhotoPermissions(): Array<String> = if (Build.VERSION.SDK_INT >= 34) {
    arrayOf(READ_MEDIA_IMAGES, READ_MEDIA_VISUAL_USER_SELECTED)
} else {
    arrayOf(READ_MEDIA_IMAGES)
}

private data class GalleryPhoto(val uri: Uri, val name: String)
private data class GalleryContent(val photos: List<GalleryPhoto>, val emptyMessage: String)
private val thumbnailDispatcher = Dispatchers.IO.limitedParallelism(2)

@Composable
internal fun DeepSeekGallery(modifier: Modifier, onSelect: (Uri) -> Unit) {
    val context = LocalContext.current
    val resolver = context.contentResolver
    val content by produceState(GalleryContent(emptyList(), "正在读取照片…"), context) {
        value = withContext(Dispatchers.IO) {
            val access = deepSeekPhotoAccess(context)
            if (access == DeepSeekPhotoAccess.NONE) {
                GalleryContent(emptyList(), "请先到 DS「更多 → 设置」授权照片访问。")
            } else {
                runCatching { resolver.galleryPhotos() }
                    .map { photos ->
                        val emptyMessage = if (access == DeepSeekPhotoAccess.SELECTED) {
                            "没有已授权的照片。可到 DS「更多 → 设置」调整。"
                        } else "没有可选的本机照片。"
                        GalleryContent(photos, emptyMessage)
                    }
                    .getOrElse { GalleryContent(emptyList(), "无法读取本机照片，请检查照片访问权限。") }
            }
        }
    }
    if (content.photos.isEmpty()) {
        Box(modifier.fillMaxWidth().padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
            Text(content.emptyMessage, color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        }
    } else {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(72.dp),
            modifier = modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            items(content.photos, key = { it.uri.toString() }) { photo ->
                GalleryTile(resolver, photo) { onSelect(photo.uri) }
            }
        }
    }
}

private fun ContentResolver.galleryPhotos(): List<GalleryPhoto> {
    val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
    val id = MediaStore.Images.Media._ID
    val name = MediaStore.Images.Media.DISPLAY_NAME
    val order = "${MediaStore.Images.Media.DATE_ADDED} DESC, $id DESC"
    return query(collection, arrayOf(id, name), null, null, order)?.use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                add(GalleryPhoto(
                    ContentUris.withAppendedId(collection, cursor.getLong(0)),
                    cursor.getString(1) ?: "照片",
                ))
            }
        }
    } ?: throw IOException("MediaStore image query did not return a cursor")
}

@Composable
private fun GalleryTile(resolver: ContentResolver, photo: GalleryPhoto, onSelect: () -> Unit) {
    val thumbnail by produceState<ImageBitmap?>(null, photo.uri) {
        value = withContext(thumbnailDispatcher) {
            runCatching { resolver.loadThumbnail(photo.uri, Size(192, 192), null).asImageBitmap() }
                .getOrNull()
        }
    }
    Box(
        Modifier.aspectRatio(1f).clip(RoundedCornerShape(7.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(role = Role.Button, onClickLabel = "选择${photo.name}", onClick = onSelect),
        contentAlignment = Alignment.Center,
    ) {
        val bitmap = thumbnail
        if (bitmap != null) {
            Image(bitmap, photo.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Text("照片", color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall)
        }
    }
}
