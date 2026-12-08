package com.whale.ime.compose.settings.screens

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import com.whale.ime.diagnostics.InputPerformance

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.whale.ime.compose.settings.SettingsDest
import com.whale.ime.compose.settings.rememberPreferenceValue
import com.whale.ime.compose.settings.string
import com.whale.ime.compose.settings.ui.SettingInfoRow
import com.whale.ime.compose.settings.ui.SettingNavRow
import com.whale.ime.compose.settings.ui.SettingSwitchRow
import com.whale.ime.compose.settings.ui.SettingsGroup
import com.whale.ime.compose.settings.ui.SettingsScaffold
import com.whale.ime.preference.AppPrefs
import com.whale.ime.ui.deepseek.AiCandidates

@Composable
internal fun InputPerformanceScreen(onBack: () -> Unit) {
    val prefs = AppPrefs.getInstance().input
    val context = LocalContext.current
    val rank = rememberPreferenceValue(prefs.expandedFirstCandidates)
    val association = rememberPreferenceValue(prefs.readContextForAssociation)
    val expressions = rememberPreferenceValue(prefs.detectHostExpressions)
    val ai = rememberPreferenceValue(prefs.aiCandidates)
    val diagnostics = rememberPreferenceValue(prefs.performanceDiagnostics)
    var timingReport by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var apps by remember { mutableStateOf(AiCandidates.apps(context).sorted()) }

    SettingsScaffold(title = string(SettingsDest.Performance.title), onBack = onBack) {
        item {
            SettingsGroup(title = "本机诊断") {
                SettingSwitchRow("输入性能诊断", diagnostics, prefs.performanceDiagnostics::setValue,
                    summary = "仅在内存中保留耗时和计数，不记录输入内容。关闭时清空。")
                SettingNavRow("查看性能报告", enabled = diagnostics, onClick = {
                    timingReport = InputPerformance.report()
                })
                SettingNavRow("清空性能样本", enabled = diagnostics, onClick = InputPerformance::reset)
            }
        }
        item {
            SettingsGroup(title = "本地输入") {
                SettingSwitchRow("扩展首批候选和重排", rank, prefs.expandedFirstCandidates::setValue,
                    summary = "开启后首批取 18 项并重排，关闭时先取 8 项，滑动仍可加载更多")
                SettingSwitchRow("上屏后读取上下文联想", association, prefs.readContextForAssociation::setValue,
                    summary = "开启后结合「输入设置」里的中文联想选项生效")
                SettingSwitchRow("自动识别输入框内的算式", expressions, prefs.detectHostExpressions::setValue,
                    summary = "开启后读取光标前文本来提供计算候选")
            }
        }
        item {
            SettingsGroup(title = "AI 增强候选") {
                SettingSwitchRow("AI 增强候选", ai, { if (it) confirm = true else prefs.aiCandidates.setValue(false) },
                    summary = "使用 DS 的 API Key。只在单独允许的应用内补充候选。")
                if (apps.isEmpty()) SettingInfoRow("已允许的应用", summary = "在目标应用中打开输入法菜单，再点「允许本应用」。")
                for (pkg in apps) SettingNavRow(title = pkg, summary = "点按移出允许名单", onClick = {
                    AiCandidates.change(context, pkg, false)
                    apps = AiCandidates.apps(context).sorted()
                })
            }
        }
    }
    timingReport?.let { report ->
        AlertDialog(
            onDismissRequest = { timingReport = null },
            title = { Text("输入性能报告") },
            text = {
                SelectionContainer(Modifier.verticalScroll(rememberScrollState())) {
                    Text(report, fontFamily = FontFamily.Monospace)
                }
            },
            confirmButton = { TextButton(onClick = { timingReport = null }) { Text("关闭") } },
        )
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("启用 AI 增强候选") },
        text = { Text(AiCandidates.disclosure) },
        confirmButton = { TextButton(onClick = { prefs.aiCandidates.setValue(true); confirm = false }) { Text("启用") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("取消") } },
    )
}
