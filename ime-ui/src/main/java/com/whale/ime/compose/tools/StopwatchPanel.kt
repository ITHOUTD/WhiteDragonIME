package com.whale.ime.compose.tools

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.whale.ime.compose.keyboard.ImeCardShape
import com.whale.ime.compose.keyboard.LocalImePalette
import kotlinx.coroutines.delay

@Composable
internal fun StopwatchPanel(state: MutableState<Stopwatch>) {
    var stopwatch by state
    val running = stopwatch.isRunning
    val button = Modifier.height(42.dp)

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        StopwatchReadout(stopwatch)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ToolButton(if (running) "暂停" else "开始", button.weight(1f), highlighted = true) {
                val now = SystemClock.elapsedRealtime()
                stopwatch = if (stopwatch.isRunning) stopwatch.pause(now) else stopwatch.start(now)
            }
            ToolButton("计次", button.weight(1f), enabled = running) {
                stopwatch = stopwatch.recordLap(SystemClock.elapsedRealtime())
            }
            ToolButton("归零", button.weight(1f), enabled = stopwatch.canReset) {
                stopwatch = Stopwatch()
            }
        }
        val laps = stopwatch.laps
        if (laps.isNotEmpty()) {
            LapRow("计次", "本段", "累计", heading = true)
            val listState = rememberLazyListState()
            LaunchedEffect(laps.size) { listState.scrollToItem(0) }
            LazyColumn(state = listState, modifier = Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)) {
                items(laps.size, key = { laps.size - it }) { index ->
                    val number = laps.size - index
                    val lap = laps[number - 1]
                    LapRow(number.toString(), formatStopwatchTime(lap.splitMs), formatStopwatchTime(lap.totalMs))
                }
            }
        }
    }
}

@Composable
private fun StopwatchReadout(stopwatch: Stopwatch) {
    val palette = LocalImePalette.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var elapsedMs by remember(stopwatch) { mutableLongStateOf(stopwatch.elapsedAt(SystemClock.elapsedRealtime())) }
    LaunchedEffect(stopwatch, lifecycle) {
        if (stopwatch.isRunning) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    elapsedMs = stopwatch.elapsedAt(SystemClock.elapsedRealtime())
                    delay(16)
                }
            }
        }
    }
    BoxWithConstraints(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).background(palette.card, ImeCardShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            formatStopwatchTime(elapsedMs),
            color = palette.onSurface,
            fontFamily = FontFamily.Monospace,
            fontSize = (maxWidth.value / 7).coerceIn(20f, 40f).sp,
            maxLines = 1,
        )
    }
}

@Composable
private fun LapRow(number: String, split: String, total: String, heading: Boolean = false) {
    val palette = LocalImePalette.current
    val color = if (heading) palette.muted else palette.onSurface
    val weight = if (heading) FontWeight.Medium else FontWeight.Normal
    val cell = Modifier.padding(horizontal = 3.dp)
    Row(
        Modifier.fillMaxWidth().height(if (heading) 24.dp else 32.dp)
            .then(if (heading) Modifier else Modifier.background(palette.card, ImeCardShape)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(number, cell.weight(.6f), color = color, fontSize = 12.sp, fontWeight = weight,
            textAlign = TextAlign.Center, maxLines = 1)
        Text(split, cell.weight(1f), color = color, fontSize = 12.sp, fontWeight = weight,
            fontFamily = if (heading) null else FontFamily.Monospace, textAlign = TextAlign.Center, maxLines = 1)
        Text(total, cell.weight(1f), color = color, fontSize = 12.sp, fontWeight = weight,
            fontFamily = if (heading) null else FontFamily.Monospace, textAlign = TextAlign.Center, maxLines = 1)
    }
}
