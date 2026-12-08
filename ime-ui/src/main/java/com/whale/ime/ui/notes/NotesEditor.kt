package com.whale.ime.ui.notes

import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.TextFieldValue
import com.whale.ime.notes.Note
import com.whale.ime.notes.NotesStore
import com.whale.ime.ui.editor.LocalDraftConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import java.util.UUID

internal enum class NoteField { SEARCH, TITLE, BODY, CATEGORY, TAGS }

internal class NotesEditor(private val target: View, private val done: () -> Unit) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val dao by lazy { NotesStore.dao(target.context) }
    val notes by lazy { dao.observe().catch {
        status = "无法读取笔记"
        emit(emptyList())
    } }
    private var debounce: Job? = null
    private var lastWrite: Deferred<Boolean>? = null
    private var queued: Note? = null
    private var saved: Note? = null
    var draft by mutableStateOf<Note?>(null)
        private set
    var field by mutableStateOf<NoteField?>(null)
        private set
    var value by mutableStateOf(TextFieldValue(""))
        private set
    var query by mutableStateOf("")
        private set
    var status by mutableStateOf<String?>(null)
        private set

    var connection: LocalDraftConnection? = null
        private set

    fun open(note: Note?) {
        flush()
        edit(null)
        draft = note
        saved = note
        queued = null
        status = null
    }

    fun create() {
        open(Note())
        saved = null
        flush()
    }

    fun edit(field: NoteField?) {
        if (field == this.field) return
        connection = null
        this.field = field
        if (field == null) {
            value = TextFieldValue("")
            return
        }
        lateinit var targetConnection: LocalDraftConnection
        targetConnection = LocalDraftConnection(target, "笔记", onSubmit = done.takeUnless { field == NoteField.BODY }) { changed ->
            if (connection === targetConnection) {
                value = changed
                if (changed.composition == null) updateText(field, changed.text)
            }
        }
        connection = targetConnection
        targetConnection.replaceDraft(text(field))
    }

    private fun updateText(field: NoteField, text: String) {
        when (field) {
            NoteField.SEARCH -> query = text
            NoteField.TITLE -> change { it.copy(title = text) }
            NoteField.BODY -> change { it.copy(body = text) }
            NoteField.CATEGORY -> change { it.copy(category = text) }
            NoteField.TAGS -> change { it.copy(tags = text) }
        }
    }

    fun updateValue(source: LocalDraftConnection, changed: TextFieldValue) {
        if (connection === source) source.applyEditorChange(changed)
    }

    fun text(field: NoteField?): String = when (field) {
        NoteField.SEARCH -> query
        NoteField.TITLE -> draft?.title.orEmpty()
        NoteField.BODY -> draft?.body.orEmpty()
        NoteField.CATEGORY -> draft?.category.orEmpty()
        NoteField.TAGS -> draft?.tags.orEmpty()
        null -> ""
    }

    fun change(update: (Note) -> Note) {
        val old = draft ?: return
        val changed = update(old)
        if (changed == old) return
        draft = changed.copy(modified = System.currentTimeMillis())
        status = "未保存"
        debounce?.cancel()
        debounce = scope.launch {
            delay(350)
            flush(cancelTimer = false)
        }
    }

    fun flush(cancelTimer: Boolean = true): Deferred<Boolean>? {
        if (cancelTimer) debounce?.cancel()
        val note = draft ?: return null
        if (note == queued) return lastWrite
        if (note == saved) return null
        queued = note
        status = "正在保存…"
        return write { dao.save(note) }.also { pending ->
            scope.launch {
                val completed = pending.await()
                if (draft?.id == note.id && completed) saved = note
                if (queued == note) {
                    queued = null
                    if (draft == note) status = if (completed) "已保存" else "保存失败，点「保存」重试"
                }
            }
        }
    }

    fun returnToList() {
        val current = draft ?: return
        val pending = flush()
        scope.launch {
            if (pending?.await() != false && draft == current) open(null)
        }
    }

    fun resume() {
        if (draft != null && draft != saved) flush() else open(null)
    }

    fun delete() {
        val id = draft?.id ?: return
        debounce?.cancel()
        val pending = write { dao.delete(id) }
        scope.launch {
            if (pending.await() && draft?.id == id) {
                draft = null
                saved = null
                queued = null
                edit(null)
                status = null
            }
        }
    }

    fun export(markdown: Boolean, openPicker: (String, Boolean) -> Unit) {
        val note = draft ?: return
        val pending = flush()
        scope.launch {
            if (pending?.await() == false || draft != note) return@launch
            write {
                // An untouched new note can still be exported as an empty file.
                if (dao.find(note.id) == null) dao.save(note)
                openPicker(note.id, markdown)
            }.await()
        }
    }

    private fun write(block: suspend () -> Unit): Deferred<Boolean> {
        val prior = lastWrite
        return scope.async {
            prior?.join()
            try {
                block()
                true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                status = "未能保存笔记，请重试"
                false
            }
        }.also { lastWrite = it }
    }
}

internal fun validNoteId(id: String): Boolean =
    runCatching { UUID.fromString(id).toString() == id }.getOrDefault(false)
