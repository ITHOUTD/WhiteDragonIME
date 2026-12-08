package com.whale.ime.ui.deepseek

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.whale.ime.compose.settings.SettingsTheme
import com.whale.ime.compose.settings.ui.SettingsShapes

class DeepSeekKeyActivity : ComponentActivity() {
    private var photoAccess by mutableStateOf(DeepSeekPhotoAccess.NONE)
    private val documents by lazy { DeepSeekDocuments(applicationContext) }
    private var documentFolder by mutableStateOf<Uri?>(null)
    private var documentError by mutableStateOf<String?>(null)
    private var allFilesGranted by mutableStateOf(false)
    private val documentTree = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching { documents.setTree(uri) }
                .onSuccess { documentError = null; documentFolder = documents.tree }
                .onFailure { documentError = "无法授权这个文件夹，请重新选择" }
        }
    }
    private val photoPermission = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        photoAccess = deepSeekPhotoAccess(this)
    }

    override fun onResume() {
        super.onResume()
        photoAccess = deepSeekPhotoAccess(this)
        documentFolder = documents.tree
        allFilesGranted = documents.allFilesGranted
    }

    private fun openAllFilesSettings() {
        val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.fromParts("package", packageName, null))
        documentError = null
        runCatching { startActivity(intent) }
            .recoverCatching { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
            .onFailure { documentError = "系统未提供授权页面，请在系统设置里查找「所有文件访问权限」" }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val settings = DeepSeekSettings(this)
        setContent {
            SettingsTheme(window) {
                Surface(Modifier.fillMaxSize()) {
                    var key by remember { mutableStateOf("") }
                    var error by remember { mutableStateOf<String?>(null) }
                    var expandedHeight by remember { mutableStateOf(settings.expandedHeight) }
                    var pickerHeight by remember { mutableStateOf(settings.pickerHeight) }
                    Column(
                        Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Text("DeepSeek 设置", style = MaterialTheme.typography.headlineSmall)
                        Text("面板高度", style = MaterialTheme.typography.titleMedium)
                        HeightChoices("聊天展开后", expandedHeight) { chosen ->
                            if (chosen != null) {
                                settings.expandedHeight = chosen
                                expandedHeight = chosen
                            }
                        }
                        HeightChoices("选图和选文件", pickerHeight, allowCurrent = true) { chosen ->
                            settings.pickerHeight = chosen
                            pickerHeight = chosen
                        }
                        HorizontalDivider()
                        Text("文件访问", style = MaterialTheme.typography.titleMedium)
                        Text(if (allFilesGranted) "所有文件访问已开启，可在 DS 面板浏览共享存储。"
                            else "开启所有文件访问后，可直接在 DS 面板浏览本机文件。")
                        Button(onClick = ::openAllFilesSettings, shape = SettingsShapes.Control) {
                            Text(if (allFilesGranted) "管理所有文件访问" else "申请所有文件访问")
                        }
                        documentError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        if (!allFilesGranted) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = { documentTree.launch(documentFolder) }) {
                                    Text(if (documentFolder == null) "仅授权指定文件夹" else "更换已授权文件夹")
                                }
                                if (documentFolder != null) {
                                    TextButton(onClick = {
                                        documents.clearTree()
                                        documentFolder = null
                                        documentError = null
                                    }) { Text("撤销文件夹授权") }
                                }
                            }
                        }
                        Text("点击发送后文件才会上传到 DeepSeek，30 天后过期。PDF、Word 和 PPT 的解析按页计费。")
                        HorizontalDivider()
                        Text("照片访问", style = MaterialTheme.typography.titleMedium)
                        val accessLabel = when (photoAccess) {
                            DeepSeekPhotoAccess.NONE -> "尚未授权"
                            DeepSeekPhotoAccess.SELECTED -> "可访问你授权的照片"
                            DeepSeekPhotoAccess.ALL -> "可访问本机照片"
                        }
                        Text("$accessLabel。授权后，可以在 DS 面板内选图。")
                        if (photoAccess != DeepSeekPhotoAccess.ALL) {
                            val label = if (photoAccess == DeepSeekPhotoAccess.SELECTED) {
                                "调整已选照片"
                            } else "授权照片访问"
                            Button(onClick = { photoPermission.launch(deepSeekPhotoPermissions()) }, shape = SettingsShapes.Control) {
                                Text(label)
                            }
                        }
                        TextButton(onClick = {
                            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", packageName, null)))
                        }) { Text("系统权限设置") }
                        HorizontalDivider()
                        Text("DeepSeek API", style = MaterialTheme.typography.titleMedium)
                        Text("填入 DeepSeek 开放平台的 API Key。对话直接发往 api.deepseek.com。")
                        OutlinedTextField(
                            value = key,
                            onValueChange = { key = it; error = null },
                            label = { Text("API Key") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        )
                        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(enabled = key.isNotBlank(), shape = SettingsShapes.Control, onClick = {
                                runCatching { settings.saveKey(key.trim()) }
                                    .onSuccess { finish() }
                                    .onFailure { error = "无法加密保存 API Key" }
                            }) { Text("保存") }
                            TextButton(onClick = {
                                runCatching { settings.removeKey() }
                                    .onSuccess { finish() }
                                    .onFailure { error = "无法清除 API Key" }
                            }) { Text("清除已保存的 Key") }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeightChoices(
    label: String,
    selected: DeepSeekPanelHeight?,
    allowCurrent: Boolean = false,
    onSelect: (DeepSeekPanelHeight?) -> Unit,
) {
    Text(label, style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DeepSeekPanelHeight.entries.filter { allowCurrent || it != DeepSeekPanelHeight.HALF }.forEach { height ->
            FilterChip(selected == height, onClick = { onSelect(height) }, label = { Text(height.label) })
        }
        if (allowCurrent) {
            FilterChip(selected == null, onClick = { onSelect(null) }, label = { Text("保持当前高度") })
        }
    }
}
