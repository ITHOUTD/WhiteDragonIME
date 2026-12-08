package com.whale.ime.compose.settings.screens

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.whale.ime.compose.settings.SettingsDest
import com.whale.ime.compose.settings.rememberPreferenceValue
import com.whale.ime.compose.settings.string
import com.whale.ime.compose.settings.ui.SettingInfoRow
import com.whale.ime.compose.settings.ui.SettingNavRow
import com.whale.ime.compose.settings.ui.SettingSegmentedRow
import com.whale.ime.compose.settings.ui.SettingSwitchRow
import com.whale.ime.compose.settings.ui.SettingsGroup
import com.whale.ime.compose.settings.ui.SettingsScaffold
import com.whale.ime.preference.AppPrefs
import com.whale.ime.preference.model.KeyboardOneHandedMod
import com.whale.ime.ui.R
import com.whale.ime.ui.guard.GuardMonitorState
import com.whale.ime.ui.guard.ImeGuard
import com.whale.ime.ui.guard.ImeGuardRecovery
import com.whale.ime.ui.guard.ImeGuardService
import com.whale.ime.ui.guard.adb.AdbAccessStatus
import com.whale.ime.ui.guard.adb.AdbIdentity
import com.whale.ime.ui.guard.adb.AdbPairingService
import com.whale.ime.ui.guard.adb.ThirdPartyAdb
import com.whale.ime.ui.guard.adb.ThirdPartyAdbStart
import com.whale.ime.ui.guard.adb.WirelessAdbAccess
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun AdbAccessScreen(onBack: () -> Unit, onGuard: () -> Unit) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val guard = remember(appContext) { ImeGuard(appContext) }
    val monitor by ImeGuardService.state.collectAsStateWithLifecycle()
    val adbStatus by WirelessAdbAccess.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val snackbar = remember { SnackbarHostState() }
    var revision by remember { mutableIntStateOf(0) }
    var showPairing by remember { mutableStateOf(false) }
    var showPort by remember { mutableStateOf(false) }
    var confirmForget by remember { mutableStateOf(false) }
    var startingThirdParty by remember { mutableStateOf(false) }
    val paired = WirelessAdbAccess.isPaired(appContext)
    val busy = adbStatus in setOf(AdbAccessStatus.PAIRING, AdbAccessStatus.CONNECTING)
    val enabled = remember(guard, revision) { guard.enabled }
    val locked = remember(guard, revision) { guard.lockDefault }
    val reenable = remember(guard, revision) { guard.reenableOwnIme }

    fun changeThirdPartyService(enabled: Boolean) {
        if (!enabled) {
            scope.launch { withContext(Dispatchers.IO) { ThirdPartyAdb.stop() } }
            return
        }
        startingThirdParty = true
        scope.launch {
            val result = try {
                WirelessAdbAccess.startThirdPartyAuthorization(appContext)
            } finally {
                startingThirdParty = false
            }
            if (result != ThirdPartyAdbStart.RUNNING) snackbar.showSnackbar(result.message)
        }
    }

    fun openWireless() {
        if (!openSettings(context, "android.settings.WIRELESS_DEBUGGING_SETTINGS", Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) {
            scope.launch { snackbar.showSnackbar("请在系统设置中搜索「无线调试」") }
        }
    }

    fun startPairingNotice() {
        runCatching { AdbPairingService.start(context) }.onSuccess { openWireless() }.onFailure {
            scope.launch { snackbar.showSnackbar("无法发送配对通知，可改用手动输入") }
        }
    }

    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) startPairingNotice()
        else scope.launch { snackbar.showSnackbar("通知权限未打开，可改用手动输入") }
    }
    DisposableEffect(guard, lifecycle) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> revision++ }
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                revision++
                scope.launch { WirelessAdbAccess.refresh(appContext, silent = true) }
            }
        }
        guard.prefs.registerOnSharedPreferenceChangeListener(listener)
        lifecycle.addObserver(lifecycleObserver)
        val wirelessObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = WirelessAdbAccess.onWirelessSettingChanged(appContext)
        }
        val observingWireless = runCatching {
            appContext.contentResolver.registerContentObserver(
                Settings.Global.getUriFor(WirelessAdbAccess.WIFI_SETTING), false, wirelessObserver,
            )
        }.isSuccess
        onDispose {
            guard.prefs.unregisterOnSharedPreferenceChangeListener(listener)
            lifecycle.removeObserver(lifecycleObserver)
            if (observingWireless) appContext.contentResolver.unregisterContentObserver(wirelessObserver)
        }
    }

    SettingsScaffold(title = string(SettingsDest.AdbAccess.title), onBack = onBack, snackbarHostState = snackbar) {
        item {
            SettingsGroup(title = "系统设置") {
                SettingNavRow("开启开发者选项", summary = "在「关于手机」里连续点按版本号，按系统提示确认",
                    onClick = {
                        if (!openSettings(context, Settings.ACTION_DEVICE_INFO_SETTINGS)) {
                            scope.launch { snackbar.showSnackbar("请在系统设置中打开「关于手机」") }
                        }
                    })
                SettingNavRow("打开无线调试", summary = "在开发者选项中开启无线调试，并连接 Wi-Fi",
                    onClick = ::openWireless)
            }
        }
        item {
            SettingsGroup(title = "无线配对与授权") {
                SettingInfoRow("授权方式", summary = "通过本应用配对一次，可用于输入法守护和启动第三方应用授权服务")
                SettingInfoRow("连接状态", summary = when {
                    paired && adbStatus == AdbAccessStatus.NOT_PAIRED -> AdbAccessStatus.PAIRED.label
                    !paired && adbStatus == AdbAccessStatus.CONNECTED -> AdbAccessStatus.NOT_PAIRED.label
                    else -> adbStatus.label
                })
                if (paired) SettingInfoRow("配对身份", summary = "新配对在系统中显示为 ${AdbIdentity.PAIRED_DEVICE_NAME}")
                if (!busy) {
                    SettingNavRow(if (paired) "通过通知重新配对" else "通过通知输入配对码",
                        summary = "打开系统配对码窗口后，下拉通知栏并回复六位数字",
                        onClick = {
                            if (context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()) {
                                startPairingNotice()
                            } else notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                        })
                    SettingNavRow("在这里输入配对码", summary = "保持系统配对码窗口打开，可用分屏。自动发现失败时可填配对端口。",
                        onClick = { showPairing = true })
                    if (paired) {
                        SettingNavRow("重新连接无线调试", summary = "配对记录仍有效时可直接重连",
                            onClick = { scope.launch { WirelessAdbAccess.refresh(appContext) } })
                        SettingNavRow("手动填写连接端口",
                            summary = "使用无线调试主页面的端口",
                            onClick = { showPort = true })
                    }
                }
                if (paired || busy) {
                    SettingNavRow("撤销本应用的 ADB 授权",
                        summary = "清除应用内的配对密钥，并暂停自动切回",
                        onClick = { confirmForget = true })
                }
            }
        }
        item { ThirdPartyAuthorizationSettings(paired, busy, startingThirdParty, snackbar, ::changeThirdPartyService) }
        item {
            SettingsGroup(title = "输入法守护") {
                SettingSwitchRow("后台监测", summary = if (enabled) monitor.label else "关闭", checked = enabled,
                    onCheckedChange = { checked ->
                        guard.enabled = checked
                        if (checked) runCatching { ImeGuardService.start(context) }
                        else ImeGuardService.stop(context)
                    })
                SettingSwitchRow(
                    title = "切换后自动切回本输入法",
                    summary = when {
                        !ImeGuardRecovery.canRestore(appContext) -> "请先完成无线调试配对和授权"
                        locked && monitor != GuardMonitorState.RUNNING -> monitor.label
                        else -> "手动换键盘前可先关闭此开关"
                    },
                    checked = locked,
                    onCheckedChange = guard::setAutoRestore,
                )
                SettingSwitchRow("被停用时重新启用本输入法", checked = locked && reenable,
                    enabled = locked, onCheckedChange = { guard.reenableOwnIme = it })
                SettingNavRow("打开输入法守护", onClick = onGuard)
            }
        }
        item {
            SettingsGroup(title = "键盘模式") {
                FloatingKeyboardSettings()
                val prefs = AppPrefs.getInstance().keyboardSetting
                val oneHanded = rememberPreferenceValue(prefs.oneHandedModSwitch)
                val side = rememberPreferenceValue(prefs.oneHandedMod)
                SettingSwitchRow(string(R.string.keyboard_one_handed_mod), checked = oneHanded,
                    onCheckedChange = prefs.oneHandedModSwitch::setValue)
                if (oneHanded) {
                    SettingSegmentedRow(
                        title = "单手键盘位置",
                        options = listOf(string(R.string.keyboard_one_handed_mod_left), string(R.string.keyboard_one_handed_mod_right)),
                        selectedIndex = if (side == KeyboardOneHandedMod.LEFT) 0 else 1,
                        onSelect = { prefs.oneHandedMod.setValue(KeyboardOneHandedMod.entries[it]) },
                    )
                }
            }
        }
    }

    if (showPairing || showPort) {
        AdbNumberDialog(isPairing = showPairing, onDismiss = {
            showPairing = false
            showPort = false
        },
            onAccept = { code, port ->
                val pairing = showPairing
                showPairing = false
                showPort = false
                scope.launch {
                    if (pairing) WirelessAdbAccess.pair(appContext, code, port)
                    else WirelessAdbAccess.refresh(appContext, port)
                }
            })
    }
    if (confirmForget) {
        AlertDialog(
            onDismissRequest = { confirmForget = false },
            title = { Text("撤销 ADB 授权") },
            text = { Text("应用将停止第三方授权服务并清除配对密钥。也可前往系统无线调试的「已配对设备」，移除本输入法的配对条目。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmForget = false
                    guard.lockDefault = false
                    AdbPairingService.stop(context)
                    scope.launch { WirelessAdbAccess.forget(appContext) }
                }) { Text("撤销") }
            },
            dismissButton = { TextButton(onClick = { confirmForget = false }) { Text("取消") } },
        )
    }
}


@Composable
private fun ThirdPartyAuthorizationSettings(
    paired: Boolean,
    busy: Boolean,
    starting: Boolean,
    snackbar: SnackbarHostState,
    onServiceChanged: (Boolean) -> Unit,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val running by ThirdPartyAdb.state.collectAsStateWithLifecycle()
    var apps by remember { mutableStateOf(emptyList<ThirdPartyAdb.App>()) }
    var selected by remember { mutableStateOf<ThirdPartyAdb.App?>(null) }
    LaunchedEffect(lifecycle, running) {
        if (!running) {
            apps = emptyList()
            selected = null
            return@LaunchedEffect
        }
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                apps = withContext(Dispatchers.IO) { ThirdPartyAdb.apps() }
                delay(800)
            }
        }
    }

    fun decide(app: ThirdPartyAdb.App, decision: Int) {
        selected = null
        scope.launch {
            if (!withContext(Dispatchers.IO) { ThirdPartyAdb.decide(app, decision) }) {
                snackbar.showSnackbar("申请或授权已失效")
            }
            apps = withContext(Dispatchers.IO) { ThirdPartyAdb.apps() }
        }
    }

    SettingsGroup(title = "第三方应用授权") {
        SettingSwitchRow(
            title = "第三方授权服务",
            summary = when {
                starting -> "正在启动小白龙授权服务"
                running -> "点选兼容应用逐个授权或撤销。关闭即结束本次授权。"
                paired -> "使用已有的无线调试配对"
                else -> "请先完成上方的无线调试配对"
            },
            checked = running,
            enabled = !starting && (running || paired && !busy),
            onCheckedChange = onServiceChanged,
        )
        if (running) {
            SettingNavRow("刷新兼容应用", onClick = {
                scope.launch { withContext(Dispatchers.IO) { ThirdPartyAdb.discover() } }
            })
            if (apps.isEmpty()) SettingInfoRow("暂无兼容应用")
            for (app in apps) {
                when (app.decision) {
                    ThirdPartyAdb.PENDING -> SettingNavRow(app.label, summary = "待审批 · " + app.packageName,
                        onClick = { selected = app })
                    ThirdPartyAdb.ALLOWED -> SettingNavRow(app.label, summary = "已允许 · " + app.packageName,
                        onClick = { selected = app })
                    ThirdPartyAdb.DENIED -> SettingNavRow(app.label, summary = "已拒绝 · " + app.packageName,
                        onClick = { selected = app })
                    ThirdPartyAdb.AVAILABLE -> SettingNavRow(app.label, summary = "未授权 · " + app.packageName,
                        onClick = { selected = app })
                }
            }
        }
    }

    selected?.let { app ->
        val requesting = app.decision == ThirdPartyAdb.PENDING
        val revoking = app.decision == ThirdPartyAdb.ALLOWED
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text(if (revoking) "撤销应用授权" else "授予应用 ADB 权限") },
            text = {
                Text(app.label + "\n" + app.packageName + "\n\n" +
                    if (revoking) "撤销后，小白龙会尝试关闭此应用，清除它缓存的授权状态。"
                    else "允许后，此应用可使用 Android Shell 身份调用系统服务。")
            },
            confirmButton = {
                TextButton(onClick = { decide(app, if (revoking) ThirdPartyAdb.REVOKE else ThirdPartyAdb.ALLOWED) }) {
                    Text(if (revoking) "撤销" else "允许")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    if (requesting) decide(app, ThirdPartyAdb.DENIED) else selected = null
                }) { Text(if (requesting) "拒绝" else "取消") }
            },
        )
    }
}

@Composable
internal fun FloatingKeyboardSettings() {
    val prefs = AppPrefs.getInstance().internal
    val portrait = rememberPreferenceValue(prefs.keyboardModeFloat)
    val landscape = rememberPreferenceValue(prefs.keyboardModeFloatLandscape)
    SettingSwitchRow("竖屏悬浮键盘", checked = portrait, onCheckedChange = prefs.keyboardModeFloat::setValue)
    SettingSwitchRow("横屏悬浮键盘", checked = landscape, onCheckedChange = prefs.keyboardModeFloatLandscape::setValue)
}

@Composable
private fun AdbNumberDialog(isPairing: Boolean, onDismiss: () -> Unit, onAccept: (String, Int?) -> Unit) {
    var code by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("") }
    val portValue = port.toIntOrNull()?.takeIf { it in 1..65535 }
    val valid = if (isPairing) code.length == 6 && (port.isEmpty() || portValue != null) else portValue != null
    val numbers = KeyboardOptions(keyboardType = KeyboardType.Number)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isPairing) "输入系统配对码" else "输入无线调试连接端口") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (isPairing) {
                    OutlinedTextField(code, { code = it.filter { digit -> digit in '0'..'9' }.take(6) },
                        label = { Text("六位配对码") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                }
                OutlinedTextField(port, { port = it.filter { digit -> digit in '0'..'9' }.take(5) },
                    label = { Text(if (isPairing) "配对端口（可选）" else "无线调试端口") },
                    singleLine = true, keyboardOptions = numbers)
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = { onAccept(code, portValue) }) {
                Text(if (isPairing) "配对并连接" else "连接")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

private fun openSettings(context: Context, vararg actions: String): Boolean =
    actions.any { action -> runCatching { context.startActivity(Intent(action)) }.isSuccess }
