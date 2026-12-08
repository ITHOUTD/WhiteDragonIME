package com.whale.ime.ui.browser

import android.widget.FrameLayout
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.whale.ime.compose.keyboard.LocalImePalette
import com.whale.ime.compose.settings.rememberPreferenceValue
import com.whale.ime.preference.AppPrefs
import com.whale.ime.preference.Other
import kotlin.math.roundToInt

private const val NEAR_FULL_PERCENT = 99

@Composable
internal fun BrowserDot(color: Color, accent: Color, open: () -> Unit) {
    Box(
        Modifier.size(37.dp).clip(CircleShape)
            .clickable(role = Role.Button, onClick = open)
            .semantics { contentDescription = "打开内置浏览器" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(16.dp)) {
            drawCircle(color.copy(alpha = 0.85f), size.minDimension * 0.44f)
            drawLine(accent.copy(alpha = 0.8f), Offset(size.width * 0.22f, size.height * 0.59f),
                Offset(size.width * 0.64f, size.height * 0.17f), strokeWidth = 1.1.dp.toPx())
            drawLine(accent.copy(alpha = 0.6f), Offset(size.width * 0.35f, size.height * 0.78f),
                Offset(size.width * 0.78f, size.height * 0.35f), strokeWidth = 0.8.dp.toPx())
            drawCircle(accent, size.minDimension * 0.056f, Offset(size.width * 0.66f, size.height * 0.69f))
        }
    }
}

@Composable
internal fun BrowserPanel(
    browser: ImeBrowser,
    typing: Boolean,
    pageTyping: Boolean,
    onEdit: () -> Unit,
    onPaste: () -> Unit,
    onSubmit: () -> Unit,
    onCancelEdit: () -> Unit,
    onClose: () -> Unit,
    onHeightApplied: () -> Unit,
    keyboard: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val emptyPageColor = LocalImePalette.current.surface.toArgb()
    val prefs = remember { AppPrefs.getInstance().other }
    val savedPercent = rememberPreferenceValue(prefs.browserHeightPercent)
    val savedNearFull = rememberPreferenceValue(prefs.browserNearFull)
    val appliedPercent = if (savedNearFull) NEAR_FULL_PERCENT else savedPercent
    var percent by remember { mutableIntStateOf(appliedPercent) }
    var showHeight by remember { mutableStateOf(false) }
    var showMore by remember { mutableStateOf(false) }
    fun editBookmark(field: BookmarkField, entry: Bookmark? = null) {
        onCancelEdit()
        onEdit()
        browser.beginBookmarkEdit(field, entry)
    }
    fun commitHeight(value: Int) {
        percent = value
        val nearFull = value == NEAR_FULL_PERCENT
        val storedNearFull = prefs.browserNearFull.getValue()
        val storedPercent = prefs.browserHeightPercent.getValue()
        if (nearFull == storedNearFull && (nearFull || value == storedPercent)) return
        if (!nearFull && value != storedPercent) prefs.browserHeightPercent.setValue(value)
        if (nearFull != storedNearFull) prefs.browserNearFull.setValue(nearFull)
        onHeightApplied()
    }

    LaunchedEffect(appliedPercent) { percent = appliedPercent }

    Column(Modifier.fillMaxSize().background(colors.surface)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            BrowserAction("返回", "关闭浏览器", action = onClose)
            BrowserAction("‹", "网页后退", enabled = browser.canGoBack) {
                onCancelEdit()
                browser.back()
            }
            BrowserAction("›", "网页前进", enabled = browser.canGoForward) {
                onCancelEdit()
                browser.forward()
            }
            Box(Modifier.weight(1f))
            BrowserAction("收藏夹", "查看收藏夹") {
                onCancelEdit()
                showHeight = false
                browser.showBookmarks = !browser.showBookmarks
            }
            BrowserAction("更多", "浏览器选项") { showMore = !showMore }
        }
        if (showMore) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            BrowserAction("刷新", "刷新网页") {
                onCancelEdit()
                browser.reload()
            }
            if (browser.url != null) BrowserAction(
                if (browser.bookmarks.entries.any { it.url == browser.url }) "取消收藏" else "收藏网页",
                "切换当前网页收藏状态", action = browser::toggleCurrentBookmark,
            )
            BrowserAction(if (browser.desktop) "桌面" else "手机",
                if (browser.desktop) "当前桌面模式，切换为手机模式" else "当前手机模式，切换为桌面模式") {
                onCancelEdit()
                browser.toggleDesktop()
            }
            if (browser.url != null) BrowserAction("复制网址", "复制当前网页地址", action = browser::copyUrl)
            BrowserAction(
                if (showHeight) "高度✓" else "高度",
                "调整浏览器面板高度",
            ) { showHeight = !showHeight }
        }
        if (!browser.showBookmarks || typing) Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val shape = RoundedCornerShape(10.dp)
            val style = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface)
            Box(
                Modifier.weight(1f).heightIn(min = 38.dp)
                    .background(colors.surfaceContainer, shape)
                    .border(1.dp, if (typing) colors.primary else colors.outlineVariant, shape)
                    .clickable(enabled = !typing, onClick = onEdit)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (typing) {
                    if (browser.address.text.isEmpty()) Text(browser.bookmarkField?.hint ?: "输入网址或搜索",
                        color = colors.onSurfaceVariant, style = style)
                    BasicTextField(
                        value = browser.address,
                        onValueChange = {
                            if (it.text == browser.address.text) browser.connection.setSelection(
                                it.selection.start, it.selection.end,
                            )
                        },
                        readOnly = true,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = style,
                    )
                } else {
                    Text(browser.address.text.ifEmpty { "输入网址或搜索" }, style = style, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
            }
            if (typing) {
                BrowserAction("粘贴", "把剪贴板文字粘贴到地址栏", action = onPaste)
                BrowserAction(if (browser.bookmarkField != null) "完成" else "打开", "提交当前输入", action = onSubmit)
            }
        }
        // 高度卡片作为普通布局节点放在地址栏下方：不能叠在 WebView 上，
        // 因为 AndroidView 是真实子 View，会盖住并吞掉 Compose 叠加层的点击。
        if (showHeight) {
            BrowserHeightCard(
                percent = percent,
                onPreview = { percent = it },
                onCommit = { commitHeight(percent) },
                onCommitPercent = ::commitHeight,
                onDone = {
                    commitHeight(percent)
                    showHeight = false
                },
                modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 5.dp),
            )
        }
        if (browser.progress < 100) {
            LinearProgressIndicator(progress = { browser.progress / 100f }, modifier = Modifier.fillMaxWidth())
        }
        browser.error?.let {
            Text(it, Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                color = colors.error, style = MaterialTheme.typography.labelMedium)
        }
        AndroidView(
            factory = browser::attach,
            modifier = (if (browser.showBookmarks) Modifier.height(0.dp) else Modifier.weight(1f)).fillMaxWidth(),
            onRelease = { view: FrameLayout -> browser.release(view) },
            update = { view -> view.setBackgroundColor(emptyPageColor) },
        )
        if (browser.showBookmarks) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                BrowserAction("搜索收藏", "输入筛选条件") { editBookmark(BookmarkField.SEARCH) }
                BrowserAction("返回网页", "关闭收藏夹") { onCancelEdit(); browser.showBookmarks = false }
            }
            val query = if (browser.bookmarkField == BookmarkField.SEARCH) browser.address.text.trim() else browser.bookmarkQuery
            val matches = browser.bookmarks.entries.filter { it.title.contains(query, true) || it.url.contains(query, true) }
            LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp)) {
                if (matches.isEmpty()) item { Text("暂无匹配的收藏", color = colors.onSurfaceVariant) }
                items(matches, key = { it.url }) { entry ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Text(entry.title, Modifier.fillMaxWidth().clickable {
                            onCancelEdit()
                            browser.navigateHttps(entry.url)
                        }, color = colors.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(entry.url, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            BrowserAction("改名称", "修改收藏名称") { editBookmark(BookmarkField.TITLE, entry) }
                            BrowserAction("改网址", "修改收藏网址") { editBookmark(BookmarkField.URL, entry) }
                            BrowserAction("删除", "删除收藏") { browser.bookmarks.delete(entry) }
                        }
                    }
                }
            }
        }
        if (typing || pageTyping) keyboard()
    }
}

/**
 * 浏览器内的高度调节卡片。
 *
 * 只改「面板容器高度」，不碰 WebView：`AndroidView` 始终在同一个组合位置，
 * 尺寸变化只触发重排，网页、历史、Cookie、表单与滚动位置都留在原实例里。
 * 拖动过程只更新预览读数，松手才写偏好并重设窗口高度。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BrowserHeightCard(
    percent: Int,
    onPreview: (Int) -> Unit,
    onCommit: () -> Unit,
    onCommitPercent: (Int) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier.clip(shape).background(colors.surfaceContainerHigh)
            .border(1.dp, colors.outlineVariant, shape)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "浏览器高度",
                color = colors.onSurface,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Text(
                browserHeightLabel(percent),
                color = colors.primary,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(end = 4.dp),
            )
            BrowserAction("完成", "收起高度设置", action = onDone)
        }
        Slider(
            value = percent.coerceAtMost(Other.BROWSER_HEIGHT_MAX_PERCENT).toFloat(),
            onValueChange = { onPreview(snapPercent(it)) },
            onValueChangeFinished = onCommit,
            valueRange = Other.BROWSER_HEIGHT_MIN_PERCENT.toFloat()..Other.BROWSER_HEIGHT_MAX_PERCENT.toFloat(),
            steps = (Other.BROWSER_HEIGHT_MAX_PERCENT - Other.BROWSER_HEIGHT_MIN_PERCENT) /
                Other.BROWSER_HEIGHT_STEP_PERCENT - 1,
        )
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            listOf(50, 60, 75, 90, NEAR_FULL_PERCENT).forEach { preset ->
                HeightPreset(browserHeightLabel(preset), selected = percent == preset) { onCommitPercent(preset) }
            }
            HeightPreset("默认", selected = percent == Other.DEFAULT_BROWSER_HEIGHT_PERCENT) {
                onCommitPercent(Other.DEFAULT_BROWSER_HEIGHT_PERCENT)
            }
        }
    }
}

private fun browserHeightLabel(percent: Int): String = if (percent == NEAR_FULL_PERCENT) "0.99 倍" else "$percent%"

@Composable
private fun HeightPreset(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Text(
        label,
        Modifier.clip(RoundedCornerShape(8.dp))
            .background(if (selected) colors.primary else colors.surface)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        color = if (selected) colors.onPrimary else colors.onSurfaceVariant,
        style = MaterialTheme.typography.labelMedium,
        maxLines = 1,
    )
}

private fun snapPercent(value: Float): Int {
    val step = Other.BROWSER_HEIGHT_STEP_PERCENT
    val snapped = (value / step).roundToInt() * step
    return snapped.coerceIn(Other.BROWSER_HEIGHT_MIN_PERCENT, Other.BROWSER_HEIGHT_MAX_PERCENT)
}

@Composable
private fun BrowserAction(label: String, description: String, enabled: Boolean = true, action: () -> Unit) {
    val color = MaterialTheme.colorScheme
    Text(
        label,
        Modifier
            .clickable(enabled = enabled, role = Role.Button, onClick = action)
            .semantics { contentDescription = description }
            .padding(horizontal = 6.dp, vertical = 8.dp),
        color = if (enabled) color.primary else color.onSurfaceVariant.copy(alpha = 0.45f),
        style = MaterialTheme.typography.labelLarge,
        maxLines = 1,
    )
}
