package com.whale.ime.ui.deepseek

import android.content.Context
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.math.roundToInt

internal class DeepSeekImages(private val context: Context) {
    private val folder = File(context.noBackupFilesDir, "deepseek_images")

    fun file(id: String): File {
        require(id.length == 36 && UUID.fromString(id).toString() == id)
        return File(folder, "$id.jpg")
    }

    fun delete(id: String?) {
        if (id != null) runCatching { file(id).delete() }
    }

    fun saveToGallery(image: File) {
        require(image == file(image.nameWithoutExtension))
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "小白龙-" + image.name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/小白龙输入法")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        image.inputStream().use { input ->
            val target = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Unable to create gallery image")
            try {
                val output = resolver.openOutputStream(target) ?: throw IOException("Unable to write gallery image")
                output.use { check(input.copyTo(it) > 0) }
                val published = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                check(resolver.update(target, published, null, null) == 1)
            } catch (error: Exception) {
                runCatching { resolver.delete(target, null, null) }
                throw error
            }
        }
    }

    fun importFrom(uri: Uri): String {
        return importFrom(ImageDecoder.createSource(context.contentResolver, uri))
    }

    fun importCaptured(bytes: ByteArray): String = importFrom(ImageDecoder.createSource(java.nio.ByteBuffer.wrap(bytes)))

    private fun importFrom(source: ImageDecoder.Source): String {
        val image = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = maxOf(info.size.width, info.size.height)
            if (longest > 2560) {
                val scale = 2560.0 / longest
                decoder.setTargetSize(
                    (info.size.width * scale).roundToInt().coerceAtLeast(1),
                    (info.size.height * scale).roundToInt().coerceAtLeast(1),
                )
            }
        }
        return saveBitmap(image)
    }

    /** Takes ownership of the bitmap and recycles it after encoding. */
    fun saveBitmap(image: Bitmap): String {
        val id = UUID.randomUUID().toString()
        val target = file(id)
        var flattened = image
        try {
            if (!folder.isDirectory && !folder.mkdirs()) throw IOException("Cannot create image directory")
            if (image.hasAlpha()) {
                flattened = Bitmap.createBitmap(image.width, image.height, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(flattened)
                canvas.drawColor(Color.WHITE)
                canvas.drawBitmap(image, 0f, 0f, null)
            }
            target.outputStream().use { output ->
                if (!flattened.compress(Bitmap.CompressFormat.JPEG, 91, output)) {
                    throw IOException("Cannot encode image")
                }
            }
        } catch (error: Exception) {
            target.delete()
            throw error
        } finally {
            if (flattened !== image) flattened.recycle()
            image.recycle()
        }
        return id
    }
}
