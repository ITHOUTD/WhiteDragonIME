package com.whale.ime.ui.browser

import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection

internal data class PageEditor(val inputType: Int, val imeOptions: Int)

/** Dispatches edits on WebView's chosen IME thread without reading back a webpage's field data. */
internal class PageInputConnection(
    view: View,
    private val delegate: InputConnection,
    val editor: PageEditor,
) : BaseInputConnection(view, true) {
    private val handler = delegate.handler ?: Handler(Looper.getMainLooper())
    @Volatile private var active = true

    fun matches(connection: InputConnection, page: PageEditor): Boolean =
        active && delegate === connection && editor == page

    fun invalidate(drain: Boolean = false) {
        if (!drain || !handler.post { active = false }) active = false
    }

    private fun dispatch(operation: InputConnection.() -> Unit): Boolean {
        if (!active) return false
        return handler.post {
            if (active) runCatching { delegate.operation() }
        }
    }

    override fun commitText(text: CharSequence, newCursorPosition: Int): Boolean {
        val value = text.toString()
        return dispatch { commitText(value, newCursorPosition) }
    }

    override fun setComposingText(text: CharSequence, newCursorPosition: Int): Boolean {
        val value = text.toString()
        return dispatch { setComposingText(value, newCursorPosition) }
    }

    override fun finishComposingText(): Boolean = dispatch { finishComposingText() }

    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean =
        dispatch { deleteSurroundingText(beforeLength, afterLength) }

    override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean =
        dispatch { deleteSurroundingTextInCodePoints(beforeLength, afterLength) }

    override fun setSelection(start: Int, end: Int): Boolean = dispatch { setSelection(start, end) }

    override fun sendKeyEvent(event: KeyEvent): Boolean = dispatch { sendKeyEvent(event) }

    override fun performContextMenuAction(id: Int): Boolean = dispatch { performContextMenuAction(id) }

    override fun performEditorAction(actionCode: Int): Boolean = dispatch { performEditorAction(actionCode) }

    override fun getTextBeforeCursor(length: Int, flags: Int): CharSequence? = null

    override fun getTextAfterCursor(length: Int, flags: Int): CharSequence? = null

    override fun getSelectedText(flags: Int): CharSequence? = null

    fun sendEnter(): Boolean {
        val action = editor.imeOptions and EditorInfo.IME_MASK_ACTION
        return if (editor.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0 ||
            action == EditorInfo.IME_ACTION_UNSPECIFIED || action == EditorInfo.IME_ACTION_NONE) {
            commitText("\n", 1)
        } else performEditorAction(action)
    }
}
