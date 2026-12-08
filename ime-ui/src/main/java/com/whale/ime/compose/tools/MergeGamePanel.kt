package com.whale.ime.compose.tools

import android.content.SharedPreferences
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.whale.ime.compose.keyboard.ImeCardShape
import com.whale.ime.compose.keyboard.ImeChipShape
import com.whale.ime.compose.keyboard.LocalImePalette
import kotlin.math.abs

@Composable
internal fun MergeGamePanel() {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("ime_number_merge", Context.MODE_PRIVATE) }
    var game by remember(prefs) {
        mutableStateOf(MergeGame.restore(prefs.getString("board", null), prefs.getLong("score", 0), prefs.getLong("best", 0)))
    }
    var confirmingRestart by remember { mutableStateOf(false) }
    LaunchedEffect(prefs) {
        if (prefs.getString("board", null) != game.cells.joinToString(",")) prefs.save(game)
    }

    val update: (MergeGame) -> Unit = { next ->
        if (next != game) {
            game = next
            prefs.save(next)
        }
    }

    val controls: @Composable (Modifier) -> Unit = { modifier ->
        GameControls(modifier, game, confirmingRestart, onRestart = {
            if (confirmingRestart || game.finished) {
                update(game.newRound())
                confirmingRestart = false
            } else confirmingRestart = true
        }, onCancel = { confirmingRestart = false })
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= maxHeight * 1.4f && maxHeight < 290.dp) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                controls(Modifier.weight(1f).fillMaxHeight())
                MergeBoard(game, { update(game.slide(it)) }, Modifier.weight(1.55f).fillMaxHeight())
            }
        } else {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                controls(Modifier.fillMaxWidth())
                MergeBoard(game, { update(game.slide(it)) }, Modifier.fillMaxWidth().weight(1f))
            }
        }
    }
}

@Composable
private fun GameControls(
    modifier: Modifier,
    game: MergeGame,
    confirmingRestart: Boolean,
    onRestart: () -> Unit,
    onCancel: () -> Unit,
) {
    val palette = LocalImePalette.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically) {
            ScoreCard("本局", game.score, Modifier.weight(1f))
            ScoreCard("最高", game.best, Modifier.weight(1f))
            ToolButton(if (confirmingRestart) "确认重开" else "重新开始", onClick = onRestart)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val message = when {
                confirmingRestart -> "当前进度将被清除"
                game.finished -> "没有可移动的方块"
                game.reachedGoal -> "已达成 2048，可继续合并"
                else -> "滑动合并相同数字"
            }
            Text(message, Modifier.weight(1f), color = palette.onSurface, fontSize = 12.sp)
            if (confirmingRestart) ToolButton("取消", onClick = onCancel)
        }
    }
}

@Composable
private fun ScoreCard(label: String, score: Long, modifier: Modifier = Modifier) {
    val palette = LocalImePalette.current
    Row(
        modifier.clip(ImeChipShape).background(palette.card.copy(alpha = 0.96f)).padding(7.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = palette.muted, fontSize = 11.sp, maxLines = 1)
        Text(score.toString(), color = palette.onSurface, fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun MergeBoard(game: MergeGame, onSlide: (Slide) -> Unit, modifier: Modifier) {
    val slide by rememberUpdatedState(onSlide)
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val side = minOf(maxWidth, maxHeight, 356.dp)
        Column(
            Modifier.size(side).clip(ImeCardShape).background(MERGE_BOARD_BACKDROP)
                .semantics {
                    customActions = if (game.finished) emptyList() else listOf("向左", "向上", "向右", "向下")
                        .zip(Slide.entries) { label, direction -> CustomAccessibilityAction(label) { slide(direction); true } }
                }
                .pointerInput(game.finished) {
                    if (!game.finished) {
                        val minimumDistance = 16.dp.toPx()
                        var delta = Offset.Zero
                        detectDragGestures(
                            onDragStart = { delta = Offset.Zero },
                            onDragEnd = {
                                val horizontal = abs(delta.x) >= abs(delta.y)
                                val distance = if (horizontal) delta.x else delta.y
                                if (abs(distance) >= minimumDistance) {
                                    slide(when {
                                        horizontal && distance > 0 -> Slide.RIGHT
                                        horizontal -> Slide.LEFT
                                        distance > 0 -> Slide.DOWN
                                        else -> Slide.UP
                                    })
                                }
                            },
                            onDrag = { change, amount ->
                                change.consume()
                                delta += amount
                            },
                        )
                    }
                }.padding(5.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            repeat(boardSize) { row ->
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    repeat(boardSize) { column ->
                        val value = game.cells[row * boardSize + column]
                        val fill = mergeTileFill(value)
                        val text = mergeTileText(value)
                        Box(Modifier.weight(1f).fillMaxHeight().clip(ImeChipShape)
                            .background(fill).semantics { contentDescription = if (value == 0) "空格" else "$value" },
                            contentAlignment = Alignment.Center) {
                            if (value != 0) {
                                val digits = value.toString().length
                                // 格子边长按实际棋盘尺寸推算：4 格 + 3 道间距 + 左右内边距 5dp×2
                                val tileSide = (side.value - 10f - 12f) / boardSize
                                Text(value.toString(), color = text,
                                    fontSize = (tileSide * 0.58f / (1f + (digits - 1) * 0.2f))
                                        .coerceIn(8f, 30f).sp,
                                    fontWeight = if (value >= 128) FontWeight.Bold else FontWeight.SemiBold,
                                    maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun SharedPreferences.save(game: MergeGame) {
    edit().putString("board", game.cells.joinToString(","))
        .putLong("score", game.score).putLong("best", game.best).apply()
}

/**
 * 经典 2048 的棋盘底色与方块配色。
 *
 * 方块自成一套暖色体系，**不跟随输入法主题**：主题把键盘压成黑白/单色时，
 * 2/4/8/16/… 仍靠色相区分。棋盘外框、标题栏、按钮继续沿用主题色。
 */
internal val MERGE_BOARD_BACKDROP = Color(0xFFBBADA0)

/** 方块背景色。0 表示空位，沿用经典灰米色。 */
internal fun mergeTileFill(value: Int): Color = when (value) {
    0 -> Color(0xFFCDC1B4)
    2 -> Color(0xFFEEE4DA)
    4 -> Color(0xFFEDE0C8)
    8 -> Color(0xFFF2B179)
    16 -> Color(0xFFF59563)
    32 -> Color(0xFFF67C5F)
    64 -> Color(0xFFF65E3B)
    128 -> Color(0xFFEDCF72)
    256 -> Color(0xFFEDCC61)
    512 -> Color(0xFFEDC850)
    1024 -> Color(0xFFEDC53F)
    2048 -> Color(0xFFEDC22E)
    4096 -> Color(0xFF7054AC)
    8192 -> Color(0xFF4268B3)
    16384 -> Color(0xFF258B80)
    32768 -> Color(0xFF2E6B4F)
    65536 -> Color(0xFF7B4B8A)
    // 更高数值：沿最后四档循环，保证任何能合出来的数字都有可区分的底色
    else -> when ((value.countTrailingZeroBits() - 12) % 4) {
        0 -> Color(0xFF7054AC)
        1 -> Color(0xFF4268B3)
        2 -> Color(0xFF258B80)
        else -> Color(0xFF2E6B4F)
    }
}

/** 方块文字色：浅底用深棕，暖橙中段用白字，金色段（128~2048）用深字保证对比度。 */
internal fun mergeTileText(value: Int): Color = when (value) {
    0 -> Color.Transparent
    2, 4 -> Color(0xFF776E65)
    8, 16, 32, 64 -> Color(0xFFF9F6F2)
    128, 256, 512, 1024, 2048 -> Color(0xFF3E2E12)
    else -> Color(0xFFFFFFFF)
}
