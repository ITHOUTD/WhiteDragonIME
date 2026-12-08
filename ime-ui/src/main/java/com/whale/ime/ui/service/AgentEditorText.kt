package com.whale.ime.ui.service

import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection

private const val MAX_EDITOR_CHARS = 4_000

/** A null result means the host did not provide text. An empty result is a readable empty editor. */
internal fun InputConnection.readAgentEditorText(): String? {
    val request = ExtractedTextRequest().apply {
        hintMaxChars = MAX_EDITOR_CHARS
    }
    runCatching { getExtractedText(request, 0)?.text }.getOrNull()?.let {
        return it.take(MAX_EDITOR_CHARS).toString()
    }
    runCatching { getSurroundingText(MAX_EDITOR_CHARS, MAX_EDITOR_CHARS, 0)?.text }.getOrNull()?.let {
        return it.take(MAX_EDITOR_CHARS).toString()
    }
    val before = runCatching { getTextBeforeCursor(MAX_EDITOR_CHARS, 0) }.getOrNull()
    val selected = runCatching { getSelectedText(0) }.getOrNull()
    val after = runCatching { getTextAfterCursor(MAX_EDITOR_CHARS, 0) }.getOrNull()
    if (before == null && selected == null && after == null) return null
    return buildString {
        for (part in listOfNotNull(before, selected, after)) {
            append(part, 0, minOf(part.length, MAX_EDITOR_CHARS - length))
        }
    }
}
