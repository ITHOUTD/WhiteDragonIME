package com.whale.ime.ui.editor

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.text.Editable
import android.text.Selection
import android.text.SpannableStringBuilder
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/** An input target owned by the keyboard instead of the host app. */
internal class LocalDraftConnection(
    private val target: View,
    private val clipboardLabel: String = "DeepSeek",
    private val onSubmit: (() -> Unit)? = null,
    private val onChange: (TextFieldValue) -> Unit,
) : BaseInputConnection(target, true) {
    private val buffer = SpannableStringBuilder().also { Selection.setSelection(it, 0) }

    override fun getEditable(): Editable = buffer

    fun replaceDraft(text: String) {
        removeComposingSpans(buffer)
        buffer.replace(0, buffer.length, text)
        Selection.setSelection(buffer, buffer.length)
        publish()
    }

    fun applyEditorChange(value: TextFieldValue) {
        if (value.text != buffer.toString()) {
            removeComposingSpans(buffer)
            buffer.replace(0, buffer.length, value.text)
        }
        setSelection(value.selection.start, value.selection.end)
    }

    private fun publish() {
        val start = Selection.getSelectionStart(buffer).coerceAtLeast(0)
        val end = Selection.getSelectionEnd(buffer).coerceAtLeast(0)
        val composingStart = getComposingSpanStart(buffer)
        val composingEnd = getComposingSpanEnd(buffer)
        val composition = if (composingStart >= 0 && composingEnd >= composingStart) {
            TextRange(composingStart, composingEnd)
        } else null
        onChange(TextFieldValue(buffer.toString(), TextRange(start, end), composition))
    }

    override fun commitText(text: CharSequence, newCursorPosition: Int) =
        super.commitText(text, newCursorPosition).also { publish() }

    override fun setComposingText(text: CharSequence, newCursorPosition: Int) =
        super.setComposingText(text, newCursorPosition).also { publish() }

    override fun finishComposingText() = super.finishComposingText().also { publish() }

    override fun setSelection(start: Int, end: Int) =
        super.setSelection(start, end).also { publish() }

    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int) =
        super.deleteSurroundingText(beforeLength, afterLength).also { publish() }

    override fun performContextMenuAction(id: Int): Boolean {
        val clipboard = target.context.getSystemService(ClipboardManager::class.java)
        val start = Selection.getSelectionStart(buffer).coerceAtLeast(0)
        val end = Selection.getSelectionEnd(buffer).coerceAtLeast(0)
        return when (id) {
            android.R.id.selectAll -> setSelection(0, buffer.length)
            android.R.id.paste, android.R.id.pasteAsPlainText -> {
                clipboard.primaryClip?.getItemAt(0)?.coerceToText(target.context)
                    ?.let { commitText(it.toString(), 1) } ?: false
            }
            android.R.id.copy, android.R.id.cut -> {
                if (start == end) return false
                clipboard.setPrimaryClip(ClipData.newPlainText(clipboardLabel, buffer.subSequence(
                    minOf(start, end), maxOf(start, end))))
                if (id == android.R.id.cut) commitText("", 1)
                true
            }
            else -> false
        }
    }

    override fun sendKeyEvent(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return true
        val start = Selection.getSelectionStart(buffer).coerceAtLeast(0)
        val end = Selection.getSelectionEnd(buffer).coerceAtLeast(0)
        return when (event.keyCode) {
            KeyEvent.KEYCODE_ENTER -> {
                if (onSubmit == null) commitText("\n", 1)
                else {
                    onSubmit()
                    true
                }
            }
            KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_FORWARD_DEL -> {
                if (start != end) return commitText("", 1)
                val backward = event.keyCode == KeyEvent.KEYCODE_DEL
                val offset = if (backward && start > 0) {
                    Character.charCount(Character.codePointBefore(buffer, start))
                } else if (!backward && end < buffer.length) {
                    Character.charCount(Character.codePointAt(buffer, end))
                } else 0
                if (backward) deleteSurroundingText(offset, 0)
                else deleteSurroundingText(0, offset)
            }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                val direction = if (event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
                val next = if (end == 0 && direction < 0 || end == buffer.length && direction > 0) {
                    end
                } else Character.offsetByCodePoints(buffer, end, direction)
                setSelection(if (event.isShiftPressed) start else next, next)
            }
            else -> {
                val codepoint = event.unicodeChar
                if (codepoint > 0 && Character.isValidCodePoint(codepoint)) {
                    commitText(String(Character.toChars(codepoint)), 1)
                } else false
            }
        }
    }
}
