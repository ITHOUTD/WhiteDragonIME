package com.whale.ime.compose.tools

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.whale.ime.compose.keyboard.LocalImePalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
internal fun SudokuPanel() {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("ime_sudoku", Context.MODE_PRIVATE) }
    var game by remember(prefs) { mutableStateOf(prefs.loadSudoku()) }
    var desired by remember { mutableStateOf<SudokuLevel?>(if (game == null) SudokuLevel.EASY else null) }
    var selected by remember { mutableIntStateOf(-1) }
    var seconds by remember(prefs) { mutableLongStateOf(prefs.getLong("seconds", 0).coerceAtLeast(0)) }
    var pencil by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf(false) }
    val undo = remember { mutableStateListOf<Sudoku>() }
    val save = rememberUpdatedState { game?.let { prefs.saveSudoku(it, seconds) } }
    DisposableEffect(prefs) { onDispose { save.value() } }
    LaunchedEffect(desired) {
        val next = desired ?: return@LaunchedEffect
        val puzzle = withContext(Dispatchers.Default) { Sudoku.generate(next) }
        game = puzzle
        desired = null
        undo.clear()
        selected = -1
        seconds = 0
        save.value()
    }
    LaunchedEffect(game?.clues, game?.finished, desired) {
        if (game != null && game?.finished == false && desired == null) {
            while (true) {
                delay(1_000)
                seconds++
            }
        }
    }
    val palette = LocalImePalette.current
    val current = game
    if (current == null || desired != null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("正在生成有唯一解的题目…", color = palette.onSurface)
        }
        return
    }
    fun setGame(next: Sudoku) {
        if (next == current) return
        undo.add(current)
        if (undo.size > 48) undo.removeAt(0)
        game = next
        save.value()
    }
    val controls: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (current.finished) "已完成" else "用时 " + seconds / 60 + ":" + (seconds % 60).toString().padStart(2, '0'),
                    Modifier.weight(1f), color = palette.onSurface, fontSize = 12.sp)
                ToolButton("撤销", enabled = undo.isNotEmpty()) {
                    if (undo.isNotEmpty()) game = undo.removeAt(undo.lastIndex)
                    save.value()
                }
                ToolButton(if (confirming) "取消" else "新一局", onClick = { confirming = !confirming })
            }
            if (confirming) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    SudokuLevel.entries.forEach { level ->
                        ToolButton(level.label, Modifier.weight(1f), onClick = {
                            confirming = false
                            desired = level
                        })
                    }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ToolButton(if (pencil) "笔记✓" else "笔记", highlighted = pencil, onClick = { pencil = !pencil })
                    ToolButton("删除", enabled = selected >= 0 && current.clues[selected] == '0') {
                        setGame(current.change(selected, 0, pencil))
                    }
                    Text(current.level.label, Modifier.padding(5.dp), color = palette.muted, fontSize = 12.sp)
                }
            }
        }
    }
    val keys: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            for (digit in 1..9) ToolButton(
                digit.toString(), Modifier.weight(1f),
                enabled = selected >= 0 && current.clues[selected] == '0' && !current.finished,
            ) { setGame(current.change(selected, digit, pencil)) }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth > maxHeight * 1.5f && maxHeight < 280.dp) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    controls(Modifier.fillMaxWidth())
                    keys()
                }
                SudokuBoard(current, selected, { selected = it }, Modifier.weight(1.5f).fillMaxHeight())
            }
        } else {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                controls(Modifier.fillMaxWidth())
                SudokuBoard(current, selected, { selected = it }, Modifier.weight(1f).fillMaxWidth())
                keys()
            }
        }
    }
}

@Composable
private fun SudokuBoard(game: Sudoku, selected: Int, select: (Int) -> Unit, modifier: Modifier) {
    val palette = LocalImePalette.current
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val size = minOf(maxWidth, maxHeight, 392.dp)
        val cell = (size / 9).value
        Column(Modifier.size(size).background(palette.outline), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            repeat(3) { band ->
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    repeat(3) { group ->
                        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            repeat(3) { row ->
                                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                                    repeat(3) { column ->
                                        val index = (band * 3 + row) * 9 + group * 3 + column
                                        val digit = game.entries[index]
                                        val linked = selected >= 0 && (game.related(selected, index) ||
                                            (digit != '0' && game.entries[selected] == digit))
                                        val fill = when {
                                            index == selected -> palette.accent
                                            linked -> lerp(palette.card, palette.accent, 0.22f)
                                            else -> palette.card
                                        }
                                        Box(Modifier.weight(1f).fillMaxHeight().background(fill)
                                            .clickable { select(index) }, contentAlignment = Alignment.Center) {
                                            if (digit != '0') {
                                                Text(digit.toString(), color = when {
                                                    index == selected -> palette.onAccent
                                                    game.conflict(index) -> androidx.compose.material3.MaterialTheme.colorScheme.error
                                                    else -> palette.onSurface
                                                }, fontSize = (cell * 0.62f).coerceAtLeast(7f).sp,
                                                    fontWeight = if (game.clues[index] != '0') FontWeight.Bold else FontWeight.Normal,
                                                    maxLines = 1)
                                            } else {
                                                val mask = game.notes[index]
                                                if (mask != 0) Column {
                                                    repeat(3) { y ->
                                                        val marks = (1..3).joinToString("") { x ->
                                                            val n = y * 3 + x
                                                            if (mask and (1 shl n) != 0) n.toString() else " "
                                                        }
                                                        Text(marks, color = if (index == selected) palette.onAccent else palette.onSurface,
                                                            fontSize = (cell * 0.25f).coerceAtLeast(4f).sp,
                                                            lineHeight = (cell * 0.27f).coerceAtLeast(5f).sp,
                                                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, maxLines = 1)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun SharedPreferences.saveSudoku(game: Sudoku, seconds: Long) {
    edit().putString("level", game.level.name).putString("clues", game.clues)
        .putString("entries", game.entries).putString("notes", game.notes.joinToString(","))
        .putLong("seconds", seconds).apply()
}

private fun SharedPreferences.loadSudoku(): Sudoku? = runCatching {
    val level = SudokuLevel.valueOf(getString("level", null) ?: return null)
    val clues = getString("clues", null) ?: return null
    val entries = getString("entries", null) ?: return null
    if (clues.length != 81 || entries.length != 81 || clues.any { it !in '0'..'9' } ||
        entries.any { it !in '0'..'9' } || clues.indices.any { clues[it] != '0' && clues[it] != entries[it] }) return null
    val notes = getString("notes", "").orEmpty().split(',').map { it.toIntOrNull()?.and(0x3fe) ?: 0 }
    Sudoku(level, clues, entries, notes.takeIf { it.size == 81 } ?: List(81) { 0 })
}.getOrNull()
