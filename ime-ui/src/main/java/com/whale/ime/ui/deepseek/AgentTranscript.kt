package com.whale.ime.ui.deepseek

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.whale.ime.agent.AgentConversationSummary
import com.whale.ime.agent.AgentTurn
import com.whale.ime.agent.AgentUiState
import java.io.File

/**
 * Agent 模式的对话记录：用户/助手/工具调用/提示四类气泡。
 *
 * 工具调用单独一行小字，让用户能看清「模型到底动了什么」，而不是只有一个回复。
 */
@Composable
internal fun AgentTranscript(state: AgentUiState, imageFile: (String) -> File, modifier: Modifier = Modifier,
    onSaveNote: (String) -> Unit, onCopy: (String) -> Unit, onLink: (String) -> Unit, onOpenPhoto: (File) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val listState = rememberLazyListState()
    LaunchedEffect(state.turns.size, state.running) {
        if (state.turns.isNotEmpty()) listState.animateScrollToItem(state.turns.lastIndex)
    }
    if (state.turns.isEmpty()) {
        Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Agent 模式", color = colors.primary,
                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    "可以直接操作当前输入法：写入文字、触发发送、打开面板。",
                    color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 6.dp, start = 24.dp, end = 24.dp),
                )
            }
        }
        return
    }
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        itemsIndexed(state.turns) { _, turn ->
            when (turn) {
                is AgentTurn.User -> Row(
                    Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End,
                ) {
                    Column(
                        Modifier.clip(RoundedCornerShape(12.dp)).background(colors.secondaryContainer)
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                    ) {
                        turn.imageId?.let {
                            DeepSeekPhotoPreview(imageFile(it), Modifier.fillMaxWidth().height(128.dp), onOpenPhoto)
                        }
                        turn.fileName?.let { Text(it, color = colors.primary, style = MaterialTheme.typography.labelLarge) }
                        if (turn.text.isNotEmpty()) {
                            SelectionContainer {
                                Text(turn.text, color = colors.onSurface,
                                    style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
                is AgentTurn.Assistant -> Column(Modifier.fillMaxWidth().padding(top = 2.dp)) {
                    SelectionContainer {
                        if (state.running) Text(turn.text, color = colors.onSurface, style = MaterialTheme.typography.bodyMedium)
                        else MarkdownMessage(turn.text, onCopy, onLink)
                    }
                    if (!state.running && turn.text.isNotBlank()) PanelAction("存为笔记") { onSaveNote(turn.text) }
                }
                is AgentTurn.Reasoning -> Text(
                    turn.text,
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.surfaceContainer)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 10,
                    overflow = TextOverflow.Ellipsis,
                )
                is AgentTurn.Tool -> ToolLine(
                    name = turn.trace.name,
                    args = turn.trace.arguments,
                    detail = turn.trace.result,
                    ok = turn.trace.ok,
                    durationMs = turn.trace.durationMs,
                )
                is AgentTurn.Notice -> Column(Modifier.fillMaxWidth()) {
                    SelectionContainer {
                        Text(turn.text, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                    }
                    if (turn.text.startsWith("手机任务结果：")) PanelAction("存为笔记") { onSaveNote(turn.text) }
                }
            }
        }
        if (state.running) {
            item {
                Text("思考中…", color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun ToolLine(name: String, args: String, detail: String, ok: Boolean, durationMs: Long) {
    val colors = MaterialTheme.colorScheme
    val tint = if (ok) colors.primary else colors.error
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(colors.surfaceContainerLow)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (ok) "✓" else "✕", color = tint, style = MaterialTheme.typography.labelMedium)
            Text(
                name,
                color = tint,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
            )
            if (durationMs > 0) {
                Text(
                    "${durationMs}ms",
                    color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
        if (args.isNotBlank() && args != "{}") {
            Text(
                args.replace('\n', ' ').take(160),
                color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            detail.replace('\n', ' ').take(200),
            color = colors.onSurface,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}


/**
 * 顶部的 DS | Agent 模式开关。
 *
 * 明确可见：当前处于哪种模式、点一下切到另一种；两种模式共用一个面板外壳，
 * 但草稿、对话记录、运行状态各自独立。
 */
@Composable
internal fun AgentModeSwitch(agentMode: Boolean, onChange: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.clip(RoundedCornerShape(8.dp))
            .background(colors.surfaceContainerLow)
            .padding(1.dp),
        horizontalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        ModeChip("DS", selected = !agentMode) { if (agentMode) onChange(false) }
        ModeChip("Agent", selected = agentMode) { if (!agentMode) onChange(true) }
    }
}

@Composable
private fun ModeChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Text(
        label,
        Modifier.clip(RoundedCornerShape(6.dp))
            .background(if (selected) colors.primary else Color.Transparent)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 3.dp),
        color = if (selected) colors.onPrimary else colors.onSurfaceVariant,
        fontSize = 11.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        maxLines = 1,
    )
}

/**
 * Agent 会话列表：新建 / 切换 / 删除（删除需要二次确认）。
 *
 * 与 DS 的「对话」列表同款交互，但数据来自 Agent 自己的存储，互不影响。
 */
@Composable
internal fun AgentHistoryList(
    conversations: List<AgentConversationSummary>,
    activeId: String?,
    onNew: () -> Unit,
    onSelect: (String) -> Unit,
    onDelete: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    var confirming by remember { mutableStateOf<String?>(null) }
    Column(modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            PanelAction("＋ 新对话", onNew)
            Box(Modifier.weight(1f))
            Text(
                "${conversations.size} 个会话",
                color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall,
            )
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(conversations, key = { it.id }) { item ->
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(9.dp))
                        .background(
                            if (item.id == activeId) colors.secondaryContainer else colors.surfaceContainerLow
                        )
                        .clickable { onSelect(item.id) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        item.title,
                        Modifier.weight(1f),
                        color = colors.onSurface,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${item.messageCount} 条",
                        color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.labelSmall,
                    )
                    if (confirming == item.id) {
                        PanelAction("确认删除") {
                            confirming = null
                            onDelete(item.id)
                        }
                        PanelAction("取消") { confirming = null }
                    } else {
                        PanelAction("删除") { confirming = item.id }
                    }
                }
            }
        }
    }
}
