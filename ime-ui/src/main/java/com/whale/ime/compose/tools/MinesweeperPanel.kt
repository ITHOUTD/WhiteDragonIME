package com.whale.ime.compose.tools

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.whale.ime.compose.keyboard.ImeCardShape
import com.whale.ime.compose.keyboard.ImeChipShape
import com.whale.ime.compose.keyboard.LocalImePalette
import kotlinx.coroutines.delay

/**
 * 扫雷面板。
 *
 * 生命周期与输入法窗口绑定：
 * - 只有面板在组合里时才有计时循环，收起面板即停；
 * - IME 窗口收起（生命周期降到 CREATED）时同样暂停，重新展开继续累计；
 * - 每次操作、每 5 秒、以及面板销毁时写一次存档。
 */
@Composable
internal fun MinesweeperPanel() {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("ime_minesweeper", Context.MODE_PRIVATE) }
    var game by remember(prefs) { mutableStateOf(prefs.loadMinesweeper()) }
    var elapsed by remember(prefs) { mutableLongStateOf(game.elapsedMs) }
    var flagMode by remember { mutableStateOf(false) }

    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val running = game.status == MineStatus.PLAYING && lifecycleState.isAtLeast(Lifecycle.State.RESUMED)

    fun persist(current: Minesweeper) = prefs.saveMinesweeper(current.withElapsed(elapsed))

    // 计时：仅在「面板可见 + 进行中」时走；暂停时落一次盘
    LaunchedEffect(running) {
        if (!running) {
            persist(game)
            return@LaunchedEffect
        }
        var ticks = 0
        while (true) {
            delay(1000)
            elapsed += 1000
            ticks++
            if (ticks % 5 == 0) persist(game)
        }
    }

    // 胜负结算后立刻存档
    LaunchedEffect(game.status) {
        if (game.status != MineStatus.PLAYING) persist(game)
    }

    DisposableEffect(prefs) {
        onDispose { persist(game) }
    }

    fun commit(next: Minesweeper) {
        game = next.withElapsed(elapsed)
        persist(game)
    }

    val palette = LocalImePalette.current
    val dark = palette.surface.luminance() < 0.5f

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            MineDifficulty.entries.forEach { difficulty ->
                MineChip(
                    label = difficulty.label,
                    selected = game.difficulty == difficulty,
                    modifier = Modifier.weight(1f),
                ) {
                    if (game.difficulty != difficulty) {
                        elapsed = 0
                        game = game.withDifficulty(difficulty)
                        persist(game)
                    }
                }
            }
            MineChip(label = "重新开始", modifier = Modifier.weight(1f)) {
                elapsed = 0
                game = game.restart()
                persist(game)
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("剩余 ${game.remainingMines}", color = palette.onSurface, fontSize = 12.sp)
            Text(formatMineTime(elapsed), color = palette.muted, fontSize = 12.sp)
            Text(
                when (game.status) {
                    MineStatus.PLAYING -> "进行中"
                    MineStatus.WON -> "胜利"
                    MineStatus.LOST -> "失败"
                },
                color = if (game.status == MineStatus.LOST) Color(0xFFE53935) else palette.accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val side = minOf(maxWidth, maxHeight)
            val count = game.side
            Column(
                Modifier.size(side).clip(ImeCardShape)
                    .background(if (dark) Color(0xFF3A4048) else Color(0xFFBDBDBD))
                    .padding(3.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                repeat(count) { row ->
                    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        repeat(count) { column ->
                            val index = row * count + column
                            MineCell(
                                game = game,
                                index = index,
                                dark = dark,
                                flagMode = flagMode,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                                onOpen = { if (game.status == MineStatus.PLAYING) commit(game.reveal(index)) },
                                onFlag = { if (game.status == MineStatus.PLAYING) commit(game.toggleFlag(index)) },
                            )
                        }
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            MineChip(label = "翻开", selected = !flagMode, modifier = Modifier.weight(1f)) { flagMode = false }
            MineChip(label = "插旗", selected = flagMode, modifier = Modifier.weight(1f)) { flagMode = true }
            Text(
                if (flagMode) "点格子插旗/取消" else "长按可插旗",
                color = palette.muted,
                fontSize = 11.sp,
                modifier = Modifier.weight(1.4f),
            )
        }
    }
}

@Composable
private fun MineChip(
    label: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    val palette = LocalImePalette.current
    Box(
        modifier.height(30.dp).clip(ImeChipShape)
            .background(if (selected) palette.accent else palette.card)
            .pointerInput(label, selected) { detectTapGestures { onClick() } },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (selected) palette.onAccent else palette.onSurface,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

@Composable
private fun MineCell(
    game: Minesweeper,
    index: Int,
    dark: Boolean,
    flagMode: Boolean,
    modifier: Modifier,
    onOpen: () -> Unit,
    onFlag: () -> Unit,
) {
    val palette = LocalImePalette.current
    val revealed = index in game.revealed
    val flagged = index in game.flags
    val mine = game.isMine(index)
    val lost = game.status == MineStatus.LOST
    val number = if (revealed && !mine) game.adjacentMines(index) else 0

    val hiddenFill = if (dark) Color(0xFF525C66) else Color(0xFFD6D6D6)
    val revealedFill = if (dark) Color(0xFF2B3138) else Color(0xFFECECEC)
    val fill = when {
        revealed && mine -> Color(0xFFE53935)
        revealed -> revealedFill
        lost && mine -> Color(0xFF7F1D1D)
        else -> hiddenFill
    }
    val description = when {
        flagged -> "已插旗"
        lost && mine -> "地雷"
        revealed && number > 0 -> "已翻开 $number"
        revealed -> "已翻开 空白"
        else -> "未翻开"
    }

    Box(
        modifier.clip(MINE_CELL_SHAPE)
            .background(fill)
            .then(
                if (!revealed) Modifier.border(1.dp, palette.outline.copy(alpha = 0.35f), MINE_CELL_SHAPE)
                else Modifier
            )
            .pointerInput(index, game.status, flagMode) {
                detectTapGestures(
                    onTap = { if (flagMode) onFlag() else onOpen() },
                    onLongPress = { if (flagMode) onOpen() else onFlag() },
                )
            }
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        when {
            // 失败后把「插错的旗」标成红叉
            lost && flagged && !mine -> Text("✗", color = Color(0xFFE53935), fontSize = 14.sp)
            flagged -> Text("⚑", color = if (dark) Color(0xFFFFB74D) else Color(0xFFD84315), fontSize = 14.sp)
            revealed && mine -> Text("✹", color = Color.White, fontSize = 14.sp)
            lost && mine -> Text("✹", color = Color(0xFFFFCC80), fontSize = 14.sp)
            revealed && number > 0 -> Text(
                number.toString(),
                color = mineNumberColor(number, dark),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

/** 经典扫雷数字配色；深色主题下换用提亮版本，保证对比度 */
private fun mineNumberColor(number: Int, dark: Boolean): Color = if (dark) {
    when (number) {
        1 -> Color(0xFF64B5F6)
        2 -> Color(0xFF81C784)
        3 -> Color(0xFFE57373)
        4 -> Color(0xFF9FA8DA)
        5 -> Color(0xFFF48FB1)
        6 -> Color(0xFF4DD0E1)
        7 -> Color(0xFFE0E0E0)
        else -> Color(0xFFB0BEC5)
    }
} else {
    when (number) {
        1 -> Color(0xFF1976D2)
        2 -> Color(0xFF2E7D32)
        3 -> Color(0xFFC62828)
        4 -> Color(0xFF283593)
        5 -> Color(0xFF8E1F1F)
        6 -> Color(0xFF00838F)
        7 -> Color(0xFF212121)
        else -> Color(0xFF616161)
    }
}

private fun formatMineTime(ms: Long): String {
    val seconds = (ms / 1000).coerceAtLeast(0)
    return "%02d:%02d".format(seconds / 60, seconds % 60)
}

/** 格子固定小圆角：12×12 时格子只有 20dp 出头，沿用键盘胶囊形状会变成圆形 */
private val MINE_CELL_SHAPE = RoundedCornerShape(4.dp)

private fun SharedPreferences.saveMinesweeper(game: Minesweeper) {
    edit()
        .putInt("version", MINE_SAVE_VERSION)
        .putString("difficulty", game.difficulty.name)
        .putString("mines", encodeIndices(game.mines ?: emptySet()))
        .putString("revealed", encodeIndices(game.revealed))
        .putString("flags", encodeIndices(game.flags))
        .putString("status", game.status.name)
        .putLong("elapsed", game.elapsedMs)
        .apply()
}

private fun SharedPreferences.loadMinesweeper(): Minesweeper = restoreMinesweeper(
    version = getInt("version", 0),
    difficulty = getString("difficulty", null),
    minesCsv = getString("mines", null),
    revealedCsv = getString("revealed", null),
    flagsCsv = getString("flags", null),
    status = getString("status", null),
    elapsedMs = getLong("elapsed", 0),
)
