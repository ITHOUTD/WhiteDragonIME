package com.whale.ime.compose.settings.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.whale.ime.compose.settings.SettingsDest
import com.whale.ime.compose.settings.string
import com.whale.ime.compose.settings.ui.SettingNavRow
import com.whale.ime.compose.settings.ui.SettingSwitchRow
import com.whale.ime.compose.settings.ui.SettingsGroup
import com.whale.ime.compose.settings.ui.SettingsScaffold
import com.whale.ime.ui.guard.GuardEvent
import com.whale.ime.ui.guard.GuardExit
import com.whale.ime.ui.guard.GuardMonitorState
import com.whale.ime.ui.guard.ImeGuard
import com.whale.ime.ui.guard.ImeGuardLifecycle
import com.whale.ime.ui.guard.ImeGuardService
import com.whale.ime.ui.guard.ImeGuardShizuku
import com.whale.ime.ui.guard.ImeGuardRecovery
import com.whale.ime.ui.guard.adb.WirelessAdbAccess
import com.whale.ime.ui.guard.guardTime
import com.whale.ime.ui.guard.makeGuardReport
import com.whale.ime.ui.guard.readGuardExits
import com.whale.ime.ui.util.InputMethodUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

@Composable
internal fun ImeGuardScreen(onBack: () -> Unit, onAdbAccess: () -> Unit) {
    val context = LocalContext.current
    val guard = remember(context) { ImeGuard(context.applicationContext) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val monitor by ImeGuardService.state.collectAsStateWithLifecycle()
    val session by ImeGuardLifecycle.status.collectAsStateWithLifecycle()
    var revision by remember { mutableIntStateOf(0) }
    var showEnabledList by remember { mutableStateOf(false) }
    var exits by remember { mutableStateOf<List<GuardExit>?>(null) }
    var inspectedExits by remember { mutableStateOf(false) }
    var readingExits by remember { mutableStateOf(false) }
    val status = remember(guard, revision, monitor) { guard.status() }
    val standardEnabled = remember(guard, revision) { guard.standardEnabled }
    val enabled = remember(guard, revision) { guard.enabled }
    val alerts = remember(guard, revision) { guard.alerts }
    val resumeOnBoot = remember(guard, revision) { guard.resumeOnBoot }
    val locked = remember(guard, revision) { guard.lockDefault }
    val reenableOwnIme = remember(guard, revision) { guard.reenableOwnIme }
    val adbStatus by WirelessAdbAccess.state.collectAsStateWithLifecycle()
    val canRestore = remember(revision, adbStatus) { ImeGuardRecovery.canRestore(context) }
    val adbDiagnostics = remember(guard, revision) { guard.adbDiagnostics }
    val events = remember(guard, revision) { guard.events() }

    val requestNotifications = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { revision++ }
    DisposableEffect(guard, lifecycle) {
        val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> revision++ }
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) revision++
        }
        val shizukuConnected = Shizuku.OnBinderReceivedListener { revision++ }
        val shizukuDisconnected = Shizuku.OnBinderDeadListener { revision++ }
        val shizukuPermission = Shizuku.OnRequestPermissionResultListener { _, _ -> revision++ }
        guard.prefs.registerOnSharedPreferenceChangeListener(prefsListener)
        lifecycle.addObserver(lifecycleObserver)
        Shizuku.addBinderReceivedListener(shizukuConnected)
        Shizuku.addBinderDeadListener(shizukuDisconnected)
        Shizuku.addRequestPermissionResultListener(shizukuPermission)
        val selectionObserver = runCatching { guard.observeSelection { revision++ } }.getOrNull()
        onDispose {
            selectionObserver?.let(guard::stopObserving)
            guard.prefs.unregisterOnSharedPreferenceChangeListener(prefsListener)
            lifecycle.removeObserver(lifecycleObserver)
            Shizuku.removeBinderReceivedListener(shizukuConnected)
            Shizuku.removeBinderDeadListener(shizukuDisconnected)
            Shizuku.removeRequestPermissionResultListener(shizukuPermission)
        }
    }

    val startGuard: () -> Unit = {
        guard.enabled = true
        runCatching { ImeGuardService.start(context) }.onFailure { guard.record(GuardEvent.MONITOR_UNAVAILABLE) }
        revision++
    }
    val monitorStatus = if (enabled) monitor.label else "关闭"

    SettingsScaffold(title = string(SettingsDest.ImeGuard.title), onBack = onBack) {
        item {
            SettingsGroup(title = "标准模式") {
                SettingSwitchRow(
                    title = "记录输入法生命周期",
                    summary = "记录服务状态和会话可用性，不读取输入内容",
                    checked = standardEnabled,
                    onCheckedChange = { guard.standardEnabled = it },
                )
                GuardDetail(if (status.ownSelected) "当前默认输入法为本应用"
                    else "当前默认输入法：${status.selectedLabel}")
                GuardDetail(when (status.ownEnabled) {
                    true -> "本应用已在系统中启用"
                    false -> "本应用尚未在系统中启用"
                    null -> "系统未提供启用状态"
                })
                SettingNavRow("已启用输入法",
                    value = status.enabledNames?.size?.toString() ?: "未知",
                    onClick = { showEnabledList = !showEnabledList })
                if (showEnabledList) {
                    val methods = status.enabledNames
                    if (methods.isNullOrEmpty()) GuardDetail(if (methods == null) "读取不可用" else "列表为空")
                    methods?.forEach { GuardDetail(it) }
                }
                if (standardEnabled) {
                    session.description.forEach { GuardDetail(it) }
                }
                SettingNavRow(
                    title = "选择或恢复输入法",
                    summary = if (locked) "暂停锁定并打开系统选择器" else "打开系统选择器，由你确认",
                    onClick = {
                        if (guard.lockDefault) {
                            guard.lockDefault = false
                            guard.record(GuardEvent.LOCK_PAUSED)
                        }
                        guard.showPicker()
                    },
                )
                SettingNavRow(
                    title = "管理系统输入法",
                    summary = if (locked) "暂停锁定并打开系统设置" else null,
                    onClick = {
                        if (guard.lockDefault) {
                            guard.lockDefault = false
                            guard.record(GuardEvent.LOCK_PAUSED)
                        }
                        InputMethodUtil.startSettingsActivity(context)
                    },
                )
            }
        }
        item {
            SettingsGroup(title = "授权模式") {
                SettingSwitchRow(
                    title = "后台监测",
                    summary = monitorStatus,
                    checked = enabled,
                    onCheckedChange = { checked ->
                        if (checked) startGuard() else {
                            guard.enabled = false
                            ImeGuardService.stop(context)
                        }
                    },
                )
                if (enabled && (monitor == GuardMonitorState.STOPPED || monitor == GuardMonitorState.UNAVAILABLE)) {
                    SettingNavRow("重新启动守护", onClick = startGuard)
                }
                SettingSwitchRow(
                    title = "默认输入法变化提醒",
                    summary = if (status.notificationsAllowed) "从本应用切换到其他键盘时提醒"
                        else "通知权限或提醒频道已关闭",
                    checked = alerts && enabled,
                    enabled = enabled,
                    onCheckedChange = { guard.alerts = it },
                )
                SettingSwitchRow(
                    title = "开机恢复后台监测",
                    summary = "设备重启并解锁后恢复监测",
                    checked = resumeOnBoot && enabled,
                    enabled = enabled,
                    onCheckedChange = { guard.resumeOnBoot = it },
                )
                if (!status.notificationsAllowed) {
                    SettingNavRow("申请通知权限",
                        onClick = { requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS) })
                }
                SettingNavRow("管理或撤销通知权限", onClick = {
                    context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                })
            }
        }
        item {
            SettingsGroup(title = "防抢占锁定") {
                SettingSwitchRow(
                    title = "切换后自动切回本输入法",
                    summary = when {
                        !canRestore -> "请在高级权限中完成应用内无线调试配对"
                        locked && monitor != GuardMonitorState.RUNNING -> monitor.label
                        else -> "手动换键盘也会被切回。想换键盘时先暂停锁定。"
                    },
                    checked = locked,
                    onCheckedChange = guard::setAutoRestore,
                )
                SettingSwitchRow(
                    title = "被停用时重新启用本输入法",
                    summary = "锁定生效时，也会尝试恢复本输入法的系统启用状态",
                    enabled = locked,
                    checked = reenableOwnIme && locked,
                    onCheckedChange = { guard.reenableOwnIme = it },
                )
            }
        }
        item {
            SettingsGroup(title = "无线 ADB") {
                SettingNavRow(string(SettingsDest.AdbAccess.title), onClick = onAdbAccess)
                SettingSwitchRow(
                    title = "显示 ADB 诊断",
                    summary = "提供连接、授权和系统能力检查",
                    checked = adbDiagnostics,
                    onCheckedChange = { guard.adbDiagnostics = it },
                )
                if (adbDiagnostics) {
                    val selectionSource = if (Build.VERSION.SDK_INT >= 34) "原生接口，受限时读取系统设置" else "系统设置"
                    GuardDetail("Android API ${Build.VERSION.SDK_INT} · 当前输入法查询使用$selectionSource")
                    GuardDetail("应用内无线调试：${adbStatus.label}")
                    GuardDetail("旧版安全设置写入授权：${if (guard.legacyWriteGrant) "系统仍报告已授权" else "未授权"}")
                    SelectionContainer { GuardDetail("电脑端诊断脚本：scripts/ime-guard-diagnostics.ps1") }
                    if (remember(revision) { ImeGuardShizuku.canRestore() }) {
                        GuardDetail("已有 Shizuku 授权：${ImeGuardShizuku.status().label}")
                    }
                }
            }
        }
        item {
            SettingsGroup(title = "故障分析") {
                SettingNavRow("检查近期进程退出", enabled = !readingExits,
                    summary = if (readingExits) "读取中" else "只读取本应用进程的退出类别和时间",
                    onClick = {
                        readingExits = true
                        scope.launch {
                            exits = withContext(Dispatchers.IO) { readGuardExits(context) }
                            inspectedExits = true
                            readingExits = false
                        }
                    })
                if (inspectedExits) {
                    if (exits.isNullOrEmpty()) GuardDetail(if (exits == null) "系统未提供记录" else "近期无退出记录")
                    exits?.forEach { GuardDetail("${guardTime(it.timeMs)} · ${it.label}") }
                }
                events.takeLast(6).asReversed().forEach { GuardDetail("${guardTime(it.timeMs)} · ${it.kind.label}") }
                SettingNavRow("复制本机诊断报告", enabled = !readingExits, onClick = {
                    readingExits = true
                    scope.launch {
                        val currentExits = withContext(Dispatchers.IO) { readGuardExits(context) }
                        val report = makeGuardReport(guard.status(), session, monitorStatus, currentExits, guard.events())
                        context.getSystemService(ClipboardManager::class.java)
                            .setPrimaryClip(ClipData.newPlainText("IME Guard", report))
                        readingExits = false
                    }
                })
                if (events.isNotEmpty()) SettingNavRow("清除守护事件", onClick = { guard.clearEvents() })
            }
        }
    }
}

@Composable
private fun GuardDetail(message: String) {
    Text(message, Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
