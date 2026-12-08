package com.whale.ime.compose.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.whale.ime.compose.ImeController
import com.whale.ime.compose.keyboard.ImeCardShape
import com.whale.ime.compose.keyboard.LocalImePalette
import com.whale.ime.compose.keyboard.imeClickable
import com.whale.ime.notes.Note
import com.whale.ime.ui.deepseek.MarkdownMessage
import com.whale.ime.ui.deepseek.ChatDraftField
import com.whale.ime.ui.notes.NoteField

@Composable
internal fun NotesPanel(controller: ImeController) {
    val editor = controller.notesEditor
    val palette = LocalImePalette.current
    val note = editor.draft
    val notes by editor.notes.collectAsState(emptyList())
    var filter by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var preview by remember(note?.id) { mutableStateOf(false) }
    var delete by remember(note?.id) { mutableStateOf(false) }
    var export by remember(note?.id) { mutableStateOf(false) }
    val select: (Note?) -> Unit = {
        controller.editNoteField(null)
        editor.open(it)
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (note == null) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ToolButton("新建", highlighted = true) {
                    controller.editNoteField(null)
                    editor.create()
                    controller.editNoteField(NoteField.TITLE)
                }
                ToolButton("导入文件") { controller.openNoteFile() }
                ToolButton("从剪贴板保存") { controller.saveNoteFromClipboard() }
            }
            NoteFieldRow(controller, NoteField.SEARCH, "搜索标题、正文、分类或标签", Modifier.fillMaxWidth())
            val categories = remember(notes) { notes.map(Note::category).filter(String::isNotBlank).distinct().sorted() }
            val tags = remember(notes) { notes.flatMap(Note::tagList).distinct().sorted() }
            if (categories.isNotEmpty() || tags.isNotEmpty()) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ToolButton("全部", highlighted = filter == null) { filter = null }
                    categories.forEach { name ->
                        ToolButton(name, highlighted = filter == (false to name)) { filter = false to name }
                    }
                    tags.forEach { name ->
                        ToolButton("#$name", highlighted = filter == (true to name)) { filter = true to name }
                    }
                }
            }
            val query = editor.query.trim()
            val filtered = remember(notes, query, filter) {
                notes.filter { entry ->
                    entry.contains(query) && (filter?.let { (isTag, name) ->
                        if (isTag) name in entry.tagList() else entry.category == name
                    } ?: true)
                }
            }
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.fillMaxWidth().weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 4.dp),
            ) {
                if (filtered.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(if (query.isEmpty() && filter == null) "暂无笔记" else "没有匹配的笔记",
                        color = palette.muted, modifier = Modifier.padding(8.dp))
                }
                items(filtered, key = Note::id) { entry ->
                    Column(Modifier.fillMaxWidth().heightIn(min = 76.dp).background(palette.card, ImeCardShape)
                        .imeClickable { select(entry) }.padding(horizontal = 10.dp, vertical = 8.dp)) {
                        Text((if (entry.pinned) "★ " else "") + entry.label, color = palette.onSurface,
                            fontSize = 15.sp, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val detail = (listOf(entry.category).filter(String::isNotBlank) +
                            entry.tagList().map { "#$it" }).joinToString(" · ").ifBlank { entry.body.trim() }
                        if (detail.isNotBlank()) Text(detail, color = palette.muted, fontSize = 11.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ToolButton("列表") {
                    controller.editNoteField(null)
                    editor.returnToList()
                }
                ToolButton("保存", highlighted = true) { controller.saveCurrentNote() }
                editor.status?.let {
                    Text(it, color = palette.accent, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                }
            }
            if (editor.field == null) Row(Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ToolButton(if (note.markdown) "Markdown" else "纯文本") { editor.change { it.copy(markdown = !it.markdown) } }
                ToolButton(if (preview) "编辑" else "预览") {
                    controller.editNoteField(null)
                    preview = !preview
                }
                ToolButton(if (note.pinned) "取消置顶" else "置顶") { editor.change { it.copy(pinned = !it.pinned) } }
                ToolButton("插入", enabled = note.body.isNotBlank() ||
                    (editor.field == NoteField.BODY && editor.value.text.isNotBlank())) { controller.insertNote() }
                ToolButton("导出") { export = !export }
                ToolButton("删除") { delete = !delete }
            }
            if (delete) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("删除这条笔记？", color = palette.onSurface, modifier = Modifier.weight(1f))
                ToolButton("取消") { delete = false }
                ToolButton("确认删除") {
                    controller.editNoteField(null)
                    editor.delete()
                }
            }
            if (export) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ToolButton("导出 Markdown") { controller.exportNote(true) }
                ToolButton("导出 TXT") { controller.exportNote(false) }
            }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (preview) {
                    Text(note.label, color = palette.onSurface)
                    SelectionContainer {
                        if (note.markdown) MarkdownMessage(note.body, controller::copyDeepSeek, controller::copyDeepSeek)
                        else Text(note.body, color = palette.onSurface)
                    }
                } else {
                    NoteFieldRow(controller, NoteField.TITLE, "标题", Modifier.fillMaxWidth())
                    NoteFieldRow(controller, NoteField.BODY, "输入正文", Modifier.fillMaxWidth().heightIn(min = 45.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        NoteFieldRow(controller, NoteField.CATEGORY, "分类", Modifier.weight(1f))
                        NoteFieldRow(controller, NoteField.TAGS, "标签（逗号分隔）", Modifier.weight(1f))
                    }
                }
            }
        }
        if (note == null) editor.status?.let { Text(it, color = palette.accent, fontSize = 11.sp) }
    }
}

@Composable
private fun NoteFieldRow(controller: ImeController, field: NoteField, hint: String, modifier: Modifier) {
    val editor = controller.notesEditor
    val palette = LocalImePalette.current
    val shape = modifier.background(palette.card, ImeCardShape)
    val connection = editor.connection?.takeIf { editor.field == field }
    if (connection != null) {
        val bringIntoView = remember { BringIntoViewRequester() }
        LaunchedEffect(connection) { bringIntoView.bringIntoView() }
        Box(shape.bringIntoViewRequester(bringIntoView).padding(7.dp)
            .heightIn(max = if (field == NoteField.BODY) 156.dp else 42.dp)) {
            if (editor.value.text.isEmpty()) Text(hint, color = palette.muted, fontSize = 12.sp)
            key(connection) {
                ChatDraftField(editor.value, { controller.updateNoteField(connection, it) },
                    TextStyle(color = palette.onSurface, fontSize = 13.sp), singleLine = field != NoteField.BODY)
            }
        }
    } else {
        val text = editor.text(field)
        Text(text.ifBlank { hint }, shape.imeClickable { controller.editNoteField(field) }.padding(7.dp),
            color = if (text.isBlank()) palette.muted else palette.onSurface,
            fontSize = 13.sp, maxLines = if (field == NoteField.BODY) Int.MAX_VALUE else 1,
            overflow = TextOverflow.Ellipsis)
    }
}
