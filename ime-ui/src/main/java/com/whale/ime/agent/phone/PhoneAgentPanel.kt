package com.whale.ime.agent.phone

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.whale.ime.compose.settings.rememberPreferenceValue
import com.whale.ime.ui.deepseek.PanelAction

@Composable
internal fun PhoneAgentSwitch() {
    val context = LocalContext.current
    val enabled = rememberPreferenceValue(PhoneAgent.enabledPref)
    Switch(
        checked = enabled,
        onCheckedChange = { PhoneAgent.setEnabled(context, it) },
        modifier = Modifier.size(width = 38.dp, height = 34.dp).scale(0.66f)
            .semantics { contentDescription = "手机 Agent 无障碍开关" },
    )
}

@Composable
internal fun PhoneTaskSummary(task: PhoneTaskState, onDetails: () -> Unit) {
    val context = LocalContext.current
    val connected by PhoneAccessibilityService.connected.collectAsStateWithLifecycle()
    if (task.status.isBlank()) return
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (task.paused) "手机任务已暂停" else task.status,
            Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodySmall,
        )
        if (connected == null && !task.running) PanelAction("无障碍设置") { PhoneAgent.openSystemSettings(context) }
        PanelAction("任务详情", onDetails)
    }
}

@Composable
internal fun PhoneTaskPanel(task: PhoneTaskState, modifier: Modifier = Modifier, onBack: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (task.task.isNotEmpty()) item { Text(task.task, color = colors.onSurface) }
            items(task.steps) { step -> Text(step, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
            item {
                Text(
                    if (task.paused) "已暂停" else task.status.ifBlank {
                        "发送任务后，Agent 会把当前应用的界面信息发给 DeepSeek，并在同一应用中执行。"
                    },
                    color = colors.onSurface,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PanelAction("返回对话", onBack)
            if (task.running) {
                PanelAction(if (task.paused) "继续" else "暂停") { PhoneAgent.togglePause() }
                PanelAction("终止") { PhoneAgent.stop() }
            }
        }
    }
}
