package com.whale.ime.ui.deepseek

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun ConversationHistory(
    conversations: List<DeepSeekConversation>,
    activeId: String?,
    runningId: String?,
    modifier: Modifier,
    onNew: () -> Unit,
    onSelect: (String) -> Unit,
    onDelete: (String) -> Unit,
) {
    var confirmingId by remember { mutableStateOf<String?>(null) }
    val colors = MaterialTheme.colorScheme
    val confirming = conversations.firstOrNull { it.id == confirmingId }
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("本地对话", Modifier.weight(1f), color = colors.onSurface,
                style = MaterialTheme.typography.titleSmall)
            PanelAction("＋ 新对话", onNew)
        }
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(conversations, key = { it.id }) { item ->
                val selected = item.id == activeId
                Row(
                    Modifier.fillMaxWidth().background(
                        if (selected) colors.secondaryContainer else colors.surfaceContainer,
                        RoundedCornerShape(10.dp),
                    ).padding(end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        Modifier.weight(1f)
                            .selectable(selected = selected, role = Role.RadioButton,
                                onClick = { onSelect(item.id) })
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = colors.onSurface, style = MaterialTheme.typography.bodyLarge)
                        val note = when {
                            item.id == runningId -> "正在生成"
                            selected -> "当前对话"
                            else -> null
                        }
                        note?.let {
                            Text(it, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    PanelAction("删除") { confirmingId = item.id }
                }
            }
        }
        if (confirming != null) {
            Row(
                Modifier.fillMaxWidth().background(colors.surfaceContainerHigh).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("删除「${confirming.title}」？", Modifier.weight(1f),
                    color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                PanelAction("取消") { confirmingId = null }
                PanelAction("确认删除") {
                    onDelete(confirming.id)
                    confirmingId = null
                }
            }
        }
    }
}
