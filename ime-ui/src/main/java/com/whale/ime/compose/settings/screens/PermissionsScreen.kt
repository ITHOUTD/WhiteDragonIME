package com.whale.ime.compose.settings.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.whale.ime.compose.settings.SettingsDest
import com.whale.ime.compose.settings.rememberPreferenceValue
import com.whale.ime.compose.settings.string
import com.whale.ime.compose.settings.ui.*
import com.whale.ime.preference.AppPrefs
import com.whale.ime.agent.phone.PhoneAgent
import com.whale.ime.agent.phone.PhoneAccessibilityService
import com.whale.ime.ui.deepseek.DeepSeekModel
import com.whale.ime.ui.deepseek.DeepSeekSettings
import com.whale.ime.ui.deepseek.DeepSeekCaptureService
import com.whale.ime.ui.guard.adb.WirelessAdbAccess
import com.whale.ime.ui.service.VolcVoiceSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun PermissionsScreen(onBack: () -> Unit, onAdb: () -> Unit, onGuard: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val prefs = AppPrefs.getInstance()
    val camera = rememberPreferenceValue(prefs.other.cameraEnabled)
    val voice = rememberPreferenceValue(prefs.voice.enabled)
    val voiceSettings = remember(context) { VolcVoiceSettings(context) }
    val scope = rememberCoroutineScope()
    var keyConfigured by remember(voiceSettings) { mutableStateOf(voiceSettings.configured) }
    var concurrent by remember(voiceSettings) { mutableStateOf(voiceSettings.concurrent) }
    var keyDialog by remember { mutableStateOf(false) }
    var keyDraft by remember { mutableStateOf("") }
    var keyBusy by remember { mutableStateOf(false) }
    var keyError by remember { mutableStateOf<String?>(null) }

    fun saveVoiceKey(clear: Boolean) {
        val draft = keyDraft.trim()
        keyBusy = true
        keyError = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { if (clear) voiceSettings.clearKey() else voiceSettings.saveKey(draft) }
            }
            keyBusy = false
            if (result.isSuccess) {
                keyConfigured = !clear
                keyDraft = ""
                keyDialog = false
            } else {
                keyError = if (clear) "无法清除 API Key，请重试" else "无法保存 API Key，请检查后重试"
            }
        }
    }
    val sharing by DeepSeekCaptureService.sessionActive.collectAsStateWithLifecycle()
    val adb by WirelessAdbAccess.state.collectAsStateWithLifecycle()
    val phoneEnabled = rememberPreferenceValue(PhoneAgent.enabledPref)
    val phoneService by PhoneAccessibilityService.connected.collectAsStateWithLifecycle()
    val deepSeekSettings = remember(context) { DeepSeekSettings(context) }
    var phoneModel by remember { mutableStateOf(deepSeekSettings.phoneModel) }
    var stepLimit by remember { mutableIntStateOf(deepSeekSettings.phoneMaxSteps) }
    var revision by remember { mutableIntStateOf(0) }
    val grants = remember(revision) {
        listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.POST_NOTIFICATIONS).associateWith {
            context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
        }
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { revision++ }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) revision++ }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val partialPhotos = remember(revision) {
        Build.VERSION.SDK_INT >= 34 && context.checkSelfPermission(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) ==
            PackageManager.PERMISSION_GRANTED
    }

    SettingsScaffold(title = string(SettingsDest.Permissions.title), onBack = onBack) {
        item {
            SettingsGroup(title = "相机和麦克风") {
                SettingSwitchRow("DS 内嵌相机", camera, prefs.other.cameraEnabled::setValue,
                    summary = "用于拍照后添加到当前对话")
                SettingNavRow("相机系统权限", summary = permissionState(grants[Manifest.permission.CAMERA]),
                    onClick = { if (camera && grants[Manifest.permission.CAMERA] != true) request.launch(Manifest.permission.CAMERA)
                    else openAppPermissions(context) })
                SettingSwitchRow("豆包语音输入", voice, prefs.voice.enabled::setValue,
                    summary = "启动识别后，录音会实时发送到火山引擎。")
                SettingNavRow("麦克风系统权限", summary = permissionState(grants[Manifest.permission.RECORD_AUDIO]),
                    onClick = { if (voice && grants[Manifest.permission.RECORD_AUDIO] != true) request.launch(Manifest.permission.RECORD_AUDIO)
                    else openAppPermissions(context) })
                SettingNavRow("火山引擎 API Key", summary = if (keyConfigured) "已保存，可更换或清除"
                    else "未配置，请使用新版控制台的 API Key", onClick = {
                    keyError = null
                    keyDraft = ""
                    keyDialog = true
                })
                SettingSegmentedRow("豆包流式语音 2.0 规格", listOf("小时版", "并发版"),
                    if (concurrent) 1 else 0, { index ->
                        concurrent = index == 1
                        voiceSettings.concurrent = concurrent
                    }, summary = "选择已在火山引擎开通的规格")
            }
        }
        item {
            SettingsGroup(title = "附件、截屏和通知") {
                SettingNavRow("照片访问", summary = when {
                    grants[Manifest.permission.READ_MEDIA_IMAGES] == true -> "可访问照片"
                    partialPhotos -> "仅访问选定照片"
                    else -> "未授权。可在 DS 的图片设置中管理。"
                }, onClick = { openAppPermissions(context) })
                SettingNavRow("所有文件访问", summary = if (remember(revision) { Environment.isExternalStorageManager() })
                    "已授权共享存储" else "未授权，仍可在 DS 中选择单独文件夹",
                    onClick = { openAppPermissions(context, Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION) })
                SettingNavRow("截图共享", summary = if (sharing) "共享中，点按结束" else "未共享。由 DS 截图入口申请本次会话。",
                    onClick = { if (sharing) DeepSeekCaptureService.stopSharing() })
                SettingNavRow("通知", summary = permissionState(grants[Manifest.permission.POST_NOTIFICATIONS]),
                    onClick = {
                        context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                    })
            }
        }
        item {
            SettingsGroup(title = "手机 Agent") {
                SettingSwitchRow("允许 Agent 操作手机", phoneEnabled, { PhoneAgent.setEnabled(context, it) },
                    summary = "你的任务可能将当前应用的节点、文字和截图发送到 DeepSeek。关闭时停止任务，保留 Android 系统授权。")
                SettingNavRow("Android 无障碍授权", summary = when {
                    phoneService != null -> "系统已授权，服务已连接"
                    PhoneAgent.systemEnabled(context) -> "系统已授权，等候连接"
                    else -> "系统未授权"
                }, onClick = { PhoneAgent.openSystemSettings(context) })
                SettingNavRow("任务通知", summary = permissionState(grants[Manifest.permission.POST_NOTIFICATIONS]),
                    onClick = {
                        if (grants[Manifest.permission.POST_NOTIFICATIONS] != true) {
                            request.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                        }
                    })
                SettingSegmentedRow("节点决策模型", DeepSeekModel.entries.map { it.label }, phoneModel.ordinal,
                    { index -> phoneModel = DeepSeekModel.entries[index]; deepSeekSettings.phoneModel = phoneModel },
                    summary = "使用现有 DS API Key。需要看图时自动使用 Flash。")
                val limits = DeepSeekSettings.PHONE_STEP_OPTIONS
                SettingSegmentedRow("单次任务步数上限", limits.map(Int::toString),
                    limits.indexOf(stepLimit).coerceAtLeast(0),
                    { index -> stepLimit = limits[index]; deepSeekSettings.phoneMaxSteps = stepLimit })
            }
        }
        item {
            SettingsGroup(title = "输入法守护") {
                SettingNavRow("应用内无线 ADB", summary = if (WirelessAdbAccess.isPaired(context)) adb.label else "应用内 ADB 未配对",
                    onClick = onAdb)
                SettingNavRow("后台监测和开机启动", onClick = onGuard)
                SettingInfoRow("浏览器站点权限", summary = "内置网页的相机、麦克风及定位请求目前均由浏览器拒绝。")
            }
        }
    }
    if (keyDialog) {
        val dismiss = { if (!keyBusy) { keyDraft = ""; keyDialog = false } }
        val validKey = keyDraft.trim().let { it.isNotEmpty() && it.all { char -> char in '!'..'~' } }
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text("火山引擎 API Key") },
            text = {
                OutlinedTextField(
                    value = keyDraft,
                    onValueChange = { keyDraft = it; keyError = null },
                    label = { Text("新版控制台 API Key") },
                    singleLine = true,
                    enabled = !keyBusy,
                    isError = keyError != null,
                    supportingText = { keyError?.let { Text(it) } },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
            },
            confirmButton = {
                TextButton(enabled = validKey && !keyBusy, onClick = { saveVoiceKey(clear = false) }) { Text("保存") }
            },
            dismissButton = {
                if (keyConfigured) {
                    TextButton(enabled = !keyBusy, onClick = { saveVoiceKey(clear = true) }) { Text("清除") }
                }
                TextButton(enabled = !keyBusy, onClick = dismiss) { Text("取消") }
            },
        )
    }
}

private fun permissionState(granted: Boolean?) = if (granted == true) "系统已授权" else "系统未授权"

private fun openAppPermissions(context: Context, action: String = Settings.ACTION_APPLICATION_DETAILS_SETTINGS) {
    val data = Uri.parse("package:" + context.packageName)
    runCatching { context.startActivity(Intent(action, data)) }.onFailure {
        runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, data)) }
    }
}
