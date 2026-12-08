package com.whale.ime.ui.notes

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.whale.ime.notes.Note
import com.whale.ime.notes.NotesStore
import com.whale.ime.ui.deepseek.markdownPlainText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer

/** Hosts only the system document picker. All note UI lives in the keyboard. */
class NoteFileActivity : ComponentActivity() {
    private val markdown get() = intent.getBooleanExtra("markdown", true)
    private val noteId get() = intent.getStringExtra("noteId")
    private val picker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data
        if (result.resultCode != RESULT_OK || uri == null) finish()
        else lifecycleScope.launch {
            try {
                val importing = noteId == null
                withContext(Dispatchers.IO) { if (importing) importNote(uri) else exportNote(uri) }
                Toast.makeText(this@NoteFileActivity, if (importing) "笔记已导入" else "笔记已导出", Toast.LENGTH_SHORT).show()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Toast.makeText(this@NoteFileActivity, "文件操作失败，请检查文件格式和访问权限", Toast.LENGTH_LONG).show()
            } finally {
                finish()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        lifecycleScope.launch {
            try {
                val id = noteId
                val request = if (id == null) {
                    Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
                        .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("text/*", "application/markdown", "application/octet-stream"))
                } else {
                    val note = requireNotNull(NotesStore.dao(this@NoteFileActivity).find(id))
                    val suffix = if (markdown) ".md" else ".txt"
                    Intent(Intent.ACTION_CREATE_DOCUMENT).setType(if (markdown) "text/markdown" else "text/plain")
                        .putExtra(Intent.EXTRA_TITLE, note.label.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").take(80) + suffix)
                }
                picker.launch(request.addCategory(Intent.CATEGORY_OPENABLE))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Toast.makeText(this@NoteFileActivity, "无法打开系统文件选择器", Toast.LENGTH_SHORT).show()
                finish()
            }
        }
    }

    private suspend fun importNote(uri: Uri) {
        val name = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }.orEmpty()
        val extension = name.substringAfterLast('.', "").lowercase()
        val mime = contentResolver.getType(uri)
        val isMarkdown = extension in setOf("md", "markdown") || mime in setOf("text/markdown", "application/markdown")
        require(isMarkdown || extension == "txt" || mime == "text/plain")
        val bytes = requireNotNull(contentResolver.openInputStream(uri)).use { it.readNBytes(MAX_BYTES + 1) }
        require(bytes.size <= MAX_BYTES)
        val body = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
        NotesStore.dao(this).save(Note(title = name.substringBeforeLast('.'), body = body, markdown = isMarkdown))
    }

    private suspend fun exportNote(uri: Uri) {
        val note = requireNotNull(NotesStore.dao(this).find(requireNotNull(noteId)))
        val text = if (!markdown && note.markdown) markdownPlainText(note.body) else note.body
        requireNotNull(contentResolver.openOutputStream(uri, "wt")).bufferedWriter(Charsets.UTF_8).use { it.write(text) }
    }

    companion object {
        private const val MAX_BYTES = 1024 * 1024

        internal fun open(context: Context, noteId: String? = null, markdown: Boolean = true) {
            context.startActivity(Intent(context, NoteFileActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("noteId", noteId)
                .putExtra("markdown", markdown))
        }
    }
}
