package com.whale.ime.compose.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.whale.ime.compose.keyboard.ImeChipShape
import com.whale.ime.compose.keyboard.ImeIconButton
import com.whale.ime.compose.keyboard.LocalImePalette
import com.whale.ime.compose.keyboard.imeClickable
import com.whale.ime.compose.tools.playground.PlaygroundPanel
import com.whale.ime.ui.R
import com.whale.ime.core.R as CoreR

enum class KeyboardTool(internal val titleRes: Int, internal val iconRes: Int) {
    CALCULATOR(R.string.keyboard_tool_calculator, R.drawable.ic_ui_calculator),
    MERGE(R.string.keyboard_tool_merge, R.drawable.ic_ui_merge),
    MINESWEEPER(R.string.keyboard_tool_minesweeper, R.drawable.ic_ui_minesweeper),
    SUDOKU(R.string.keyboard_tool_sudoku, R.drawable.ic_ui_sudoku),
    NOTES(CoreR.string.menu_notes, CoreR.drawable.ic_ui_notes),
    TOPOLOGY_CUBE(R.string.keyboard_tool_topology_cube, R.drawable.ic_ui_topology_cube),
    PLAYGROUND(R.string.keyboard_tool_playground, R.drawable.ic_ui_math_playground),
    STOPWATCH(R.string.keyboard_tool_stopwatch, R.drawable.ic_ui_stopwatch),
}

internal fun toolPanelHeight(screenHeight: Int, density: Float, landscape: Boolean, tool: KeyboardTool): Int {
    val comfortableHeight = when (tool) {
        KeyboardTool.CALCULATOR -> if (landscape) 215 else 338
        KeyboardTool.MERGE -> if (landscape) 232 else 374
        // 扫雷要放下 8~12 行棋盘 + 难度/状态/模式三行控件
        KeyboardTool.MINESWEEPER -> if (landscape) 300 else 430
        KeyboardTool.SUDOKU -> if (landscape) 258 else 445
        KeyboardTool.NOTES -> if (landscape) 300 else 490
        KeyboardTool.TOPOLOGY_CUBE -> if (landscape) 270 else 460
        KeyboardTool.PLAYGROUND -> if (landscape) 280 else 475
        KeyboardTool.STOPWATCH -> if (landscape) 220 else 340
    }
    val preferred = (comfortableHeight * density).toInt()
    return preferred.coerceIn(screenHeight / 2, screenHeight * 3 / 4)
}

@Composable
internal fun KeyboardTools(
    tool: KeyboardTool,
    calculator: () -> MutableState<Calculator>,
    stopwatch: () -> MutableState<Stopwatch>,
    expanded: Boolean,
    onToggleHeight: () -> Unit,
    onMenu: () -> Unit,
    onKeyboard: () -> Unit,
    onCopy: (String) -> Unit,
    onInsert: (String) -> Boolean,
    modifier: Modifier = Modifier,
    notes: @Composable () -> Unit = {},
) {
    if (tool == KeyboardTool.TOPOLOGY_CUBE) {
        TopologyCubePanel(expanded, onMenu, onToggleHeight, onKeyboard, modifier)
        return
    }
    val palette = LocalImePalette.current
    Column(modifier.fillMaxSize().padding(horizontal = 10.dp)) {
        Row(
            Modifier.fillMaxWidth().height(42.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ImeIconButton(R.drawable.ic_menu_menu, "返回菜单", palette.onSurface, size = 38.dp, onClick = onMenu)
            Text(stringResource(tool.titleRes), Modifier.weight(1f),
                color = palette.onSurface, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            ImeIconButton(if (expanded) R.drawable.ic_menu_arrow_down else R.drawable.ic_menu_arrow_up,
                if (expanded) "收起面板" else "展开面板", palette.onSurface, size = 36.dp, onClick = onToggleHeight)
            ToolButton("返回键盘", onClick = onKeyboard)
        }
        Box(Modifier.fillMaxWidth().weight(1f).padding(top = 4.dp, bottom = 6.dp)) {
            when (tool) {
                KeyboardTool.CALCULATOR -> CalculatorPanel(calculator(), onCopy, onInsert)
                KeyboardTool.MERGE -> MergeGamePanel()
                KeyboardTool.MINESWEEPER -> MinesweeperPanel()
                KeyboardTool.SUDOKU -> SudokuPanel()
                KeyboardTool.NOTES -> notes()
                KeyboardTool.TOPOLOGY_CUBE -> Unit
                KeyboardTool.PLAYGROUND -> PlaygroundPanel(onKeyboard)
                KeyboardTool.STOPWATCH -> StopwatchPanel(stopwatch())
            }
        }
    }
}

@Composable
internal fun ToolButton(
    title: String,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    functional: Boolean = false,
    enabled: Boolean = true,
    fontSize: Int = 13,
    onClick: () -> Unit,
) {
    val palette = LocalImePalette.current
    val background = when {
        highlighted && enabled -> palette.accent
        functional -> palette.functionKey
        else -> palette.card
    }
    val color = if (highlighted && enabled) palette.onAccent else palette.onSurface
    Box(
        modifier.clip(ImeChipShape).background(background.copy(alpha = if (enabled) 0.98f else 0.45f))
            .imeClickable(enabled, onClick)
            .heightIn(min = 28.dp)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(title, color = color.copy(alpha = if (enabled) 1f else 0.52f), fontSize = fontSize.sp,
            fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
    }
}
