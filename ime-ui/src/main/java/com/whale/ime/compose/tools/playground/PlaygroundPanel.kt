package com.whale.ime.compose.tools.playground

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.whale.ime.compose.keyboard.LocalImePalette
import org.json.JSONArray
import org.json.JSONObject

private const val SAVE_KEY = "progress_v1"

@Composable
internal fun PlaygroundPanel(onKeyboard: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember(context) {
        context.getSharedPreferences("ime_math_playground", Context.MODE_PRIVATE)
    }
    val exit = rememberUpdatedState(onKeyboard)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val palette = LocalImePalette.current
    val view = remember(context, prefs) {
        PlaygroundView(
            context,
            embeddedNavigation = true,
            onProgressChanged = { prefs.saveProgress(it.exportProgress()) },
            onExit = { exit.value() },
        ).apply { importProgress(prefs.readProgress()) }
    }
    DisposableEffect(view, lifecycle) {
        val observer = LifecycleEventObserver { _, _ ->
            view.setHostVisible(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        }
        view.setHostVisible(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            view.setHostVisible(false)
        }
    }
    AndroidView(
        factory = { view },
        modifier = Modifier.fillMaxSize(),
        onRelease = { it.setHostVisible(false) },
        update = {
            it.setPalette(
                palette.surface.toArgb(),
                palette.onSurface.toArgb(),
                palette.card.toArgb(),
                palette.muted.compositeOver(palette.surface).toArgb(),
            )
        },
    )
}

private fun SharedPreferences.readProgress(): Map<String, IntArray> = runCatching {
    val saved = JSONObject(getString(SAVE_KEY, null) ?: return emptyMap())
    buildMap {
        for (kind in GameKind.entries) for (size in kind.sizes) {
            val key = "${kind.name}:$size"
            val values = saved.optJSONArray(key) ?: continue
            val cells = when (kind) {
                GameKind.RINGS -> 2 * size - 2
                GameKind.UNTANGLE -> 2 * size
                GameKind.ART -> 2
                else -> size * size
            }
            if (values.length() == cells + 1) {
                put(key, IntArray(cells + 1) { values.getInt(it) })
            }
        }
    }
}.getOrDefault(emptyMap())

private fun SharedPreferences.saveProgress(progress: Map<String, IntArray>) {
    val data = JSONObject()
    for ((key, values) in progress) {
        val encoded = JSONArray()
        values.forEach { encoded.put(it) }
        data.put(key, encoded)
    }
    edit().putString(SAVE_KEY, data.toString()).apply()
}
