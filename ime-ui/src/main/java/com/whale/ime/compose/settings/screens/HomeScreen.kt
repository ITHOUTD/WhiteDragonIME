package com.whale.ime.compose.settings.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.whale.ime.ui.R
import com.whale.ime.compose.settings.SettingsDest
import com.whale.ime.compose.settings.SettingsEffects
import com.whale.ime.compose.settings.SettingsHomeMap
import com.whale.ime.compose.settings.rememberImeSetupDone
import com.whale.ime.compose.settings.rememberPreferenceValue
import com.whale.ime.compose.settings.string
import com.whale.ime.compose.settings.ui.SettingNavRow
import com.whale.ime.compose.settings.ui.SettingsDims
import com.whale.ime.compose.settings.ui.SettingsGroup
import com.whale.ime.compose.settings.ui.SettingsScaffold
import com.whale.ime.compose.settings.ui.SettingsSearchEntry
import com.whale.ime.compose.settings.ui.SettingsShapes
import com.whale.ime.storage.ImeDatabase
import com.whale.ime.theme.ThemeManager
import com.whale.ime.preference.AppPrefs
import com.whale.ime.ui.setup.SetupActivity
import com.whale.ime.ui.deepseek.DeepSeekKeyActivity
import com.whale.ime.userword.UserWordManager
import com.whale.ime.util.android.appVersionName
import com.whale.ime.util.android.startActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 设置首页。
 *
 * 结构：搜索入口 → DeepSeek → 当前状态和快捷操作 →（未启用时）开始使用 → 设置分组 → 版本页脚。
 *
 * 入口清单只有一份（[SettingsHomeMap]）：标题取 `SettingsDest.title`（与页面顶栏同源），
 * 摘要只描述「这页里有什么」。
 *
 * 「当前状态」只放需要「一眼看数量/名字」的三项：主题、用户词库条数、剪贴板条数。
 * 数量在每次回到前台时重新求值（键盘端可能刚剪贴过内容、刚学到新词）。
 */
@Composable
fun HomeScreen(
    onNavigate: (SettingsDest) -> Unit,
    onTestInput: () -> Unit,
) {
    val context = LocalContext.current
    val versionName = remember(context) { context.appVersionName() }
    val appPrefs = remember { AppPrefs.getInstance() }
    val input = appPrefs.input
    val feedback = appPrefs.feedback

    val traditionalEnabled = rememberPreferenceValue(input.chineseFanTi)
    val soundEnabled = rememberPreferenceValue(feedback.soundEnabled)
    val vibrationEnabled = rememberPreferenceValue(feedback.vibrationEnabled)
    // 从系统设置回来时重估，不能直接调 SetupActivity.shouldShowUp()（不是 Compose state）
    val imeSetupDone = rememberImeSetupDone()

    // ---- 当前状态：主题名 + 两个条数 ----
    var activeThemeName by remember { mutableStateOf(ThemeManager.activeTheme.name) }
    DisposableEffect(Unit) {
        val listener = ThemeManager.OnThemeChangeListener { theme ->
            activeThemeName = theme.name
        }
        ThemeManager.addOnChangedListener(listener)
        onDispose { ThemeManager.removeOnChangedListener(listener) }
    }

    var userWordCount by remember { mutableIntStateOf(UserWordManager.count()) }
    var clipboardCount by remember { mutableIntStateOf(0) }
    // 页面在别的导航页之上时不会重组，回前台用 resume 事件把数量重新取一遍
    var statusTick by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) statusTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(statusTick) {
        userWordCount = runCatching { UserWordManager.count() }.getOrDefault(0)
        // 剪贴板数量要查库，放到 IO 线程
        clipboardCount = withContext(Dispatchers.IO) {
            runCatching { ImeDatabase.instance.clipboardDao().getCount() }.getOrDefault(0)
        }
    }

    SettingsScaffold(title = string(SettingsDest.Home.title)) {
        item {
            SettingsSearchEntry(
                placeholder = string(R.string.settings_search_hint),
                onClick = { onNavigate(SettingsDest.Search) },
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        item {
            SettingsGroup(title = "DeepSeek") {
                SettingNavRow(
                    title = "DeepSeek 设置",
                    iconRes = R.drawable.ic_settings_chat,
                    summary = "面板高度、照片和文件访问、API Key",
                    onClick = { context.startActivity<DeepSeekKeyActivity>() },
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OverviewTile(
                    label = string(R.string.settings_overview_current_theme),
                    value = activeThemeName,
                    modifier = Modifier.weight(1.6f).fillMaxHeight(),
                    iconRes = R.drawable.ic_settings_palette,
                    onClick = { onNavigate(SettingsDest.Theme) },
                )
                Column(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OverviewTile(
                        label = string(R.string.settings_overview_user_dict),
                        value = userWordCount.toString(),
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        onClick = { onNavigate(SettingsDest.UserDict) },
                    )
                    OverviewTile(
                        label = string(R.string.settings_overview_clipboard),
                        value = clipboardCount.toString(),
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        onClick = { onNavigate(SettingsDest.Clipboard) },
                    )
                }
            }
        }

        item {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                HomeQuickAction(
                    label = string(R.string.settings_quick_traditional),
                    iconRes = R.drawable.ic_ui_fanti,
                    modifier = Modifier.weight(1f).toggleable(traditionalEnabled, role = Role.Switch) { enabled ->
                        input.chineseFanTi.setValue(enabled)
                        SettingsEffects.applyImeOption()
                    },
                    selected = traditionalEnabled,
                )
                HomeQuickAction(
                    label = string(R.string.settings_quick_audio),
                    iconRes = R.drawable.ic_settings_speaker,
                    modifier = Modifier.weight(1f).toggleable(soundEnabled, role = Role.Switch) {
                        feedback.soundEnabled.setValue(it)
                    },
                    selected = soundEnabled,
                )
                HomeQuickAction(
                    label = string(R.string.settings_quick_vibrate),
                    iconRes = R.drawable.ic_settings_vibrate,
                    modifier = Modifier.weight(1f).toggleable(vibrationEnabled, role = Role.Switch) {
                        feedback.vibrationEnabled.setValue(it)
                    },
                    selected = vibrationEnabled,
                )
                HomeQuickAction(
                    label = string(R.string.test_input_title),
                    iconRes = R.drawable.ic_settings_keyboard,
                    modifier = Modifier.weight(1f).clickable(role = Role.Button, onClick = onTestInput),
                )
            }
        }

        // ---- 未完成引导时单独成组，不混进「输入」 ----
        if (!imeSetupDone) {
            item {
                SettingsGroup(title = string(R.string.settings_section_setup)) {
                    SettingNavRow(
                        title = string(R.string.enable_ime),
                        summary = string(R.string.test_input_enable_ime_summary),
                        iconRes = R.drawable.ic_settings_language,
                        onClick = { context.startActivity<SetupActivity>() },
                    )
                }
            }
        }

        SettingsHomeMap.sections.forEach { section ->
            item {
                SettingsGroup(title = string(section.titleRes)) {
                    section.entries.forEach { entry ->
                        SettingNavRow(
                            title = string(entry.dest.title),
                            summary = string(entry.summaryRes),
                            iconRes = entry.iconRes,
                            onClick = { onNavigate(entry.dest) },
                        )
                    }
                }
            }
        }

        item {
            Spacer(Modifier.height(24.dp))
            Text(
                text = "${string(R.string.app_name)} · ${versionName}",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun OverviewTile(
    label: String,
    value: String,
    modifier: Modifier,
    iconRes: Int? = null,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = SettingsShapes.Card,
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(Modifier.heightIn(min = SettingsDims.RowMinHeight).padding(horizontal = 12.dp, vertical = 8.dp)) {
            if (iconRes != null) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    modifier = Modifier.size(SettingsDims.IconSize),
                )
                Spacer(Modifier.height(8.dp))
                Spacer(Modifier.weight(1f))
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = if (iconRes == null) 1 else 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(text = label, fontSize = SettingsDims.SummarySize, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun HomeQuickAction(
    label: String,
    iconRes: Int,
    modifier: Modifier,
    selected: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier.padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            shape = SettingsShapes.Control,
            color = if (selected) colors.primaryContainer else colors.background,
            contentColor = if (selected) colors.onPrimaryContainer else colors.onSurface,
            border = BorderStroke(1.dp, if (selected) colors.primary else colors.outlineVariant),
        ) {
            Box(Modifier.size(SettingsDims.IconBox), contentAlignment = Alignment.Center) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    modifier = Modifier.size(SettingsDims.IconSize),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            fontSize = SettingsDims.SummarySize,
            color = if (selected) colors.primary else colors.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
