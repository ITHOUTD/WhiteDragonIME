package com.whale.ime.ui.deepseek

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.Switch
import com.whale.ime.agent.NoteAccess
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlin.math.ceil
import kotlin.math.floor
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.whale.ime.ui.R
import com.whale.ime.compose.keyboard.LocalImePalette
import com.whale.ime.compose.settings.rememberPreferenceValue
import com.whale.ime.preference.AppPrefs
import com.whale.ime.agent.phone.PhoneAgent
import com.whale.ime.agent.phone.PhoneAgentSwitch
import com.whale.ime.agent.phone.PhoneTaskPanel
import com.whale.ime.agent.phone.PhoneTaskSummary
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File

private enum class ChatMenu { MODEL, EFFORT, HISTORY, MORE }
private enum class AttachmentPicker { PHOTO, DOCUMENT }

@Composable
internal fun DeepSeekPanel(
    chat: DeepSeekChat,
    typing: Boolean,
    expanded: Boolean,
    showThemeBackground: Boolean,
    onToggleHeight: () -> Unit,
    onBrowsing: (Boolean) -> Unit,
    onTyping: () -> Unit,
    onBack: () -> Unit,
    onSettings: () -> Unit,
    onSend: () -> Unit,
    onPaste: () -> Unit,
    onDraftEdit: (TextFieldValue) -> Unit,
    onLink: (String) -> Unit,
    onScreenshot: () -> Unit,
    onCamera: () -> Unit,
    onPhotoPicked: (android.net.Uri) -> Unit,
    onDocumentPicked: (DeepSeekDocumentEntry) -> Unit,
    onRemoveImage: () -> Unit,
    onRemoveDocument: () -> Unit,
    screenshotSharing: Boolean,
    onStopScreenshotSharing: () -> Unit,
    onCopy: (String) -> Unit,
    onSaveNote: (String, Boolean) -> Unit,
    onInsert: (String) -> Unit,
    /** DS | Agent 开关：两种模式共用一个外壳，状态各自独立 */
    agentMode: Boolean = false,
    agentTyping: Boolean = false,
    agentState: com.whale.ime.agent.AgentUiState = com.whale.ime.agent.AgentUiState(),
    agentDraft: TextFieldValue = TextFieldValue(""),
    onSwitchMode: (Boolean) -> Unit = {},
    onAgentDraftEdit: (TextFieldValue) -> Unit = {},
    onAgentSend: (NoteAccess) -> Boolean = { false },
    onAgentQuoteEditor: () -> Unit = {},
    onAgentStop: () -> Unit = {},
    onAgentToggleTyping: () -> Unit = {},
    onAgentNew: () -> Unit = {},
    onAgentSelect: (String) -> Unit = {},
    onAgentDelete: (String) -> Unit = {},
    keyboard: @Composable () -> Unit,
) {
    val palette = LocalImePalette.current
    val phoneMode = agentMode && rememberPreferenceValue(PhoneAgent.enabledPref)
    var noteAccess by remember(agentMode, agentState.activeId) { mutableStateOf(NoteAccess.NONE) }
    val phoneTask = if (agentMode) PhoneAgent.state.collectAsStateWithLifecycle().value else null
    var phoneDetails by remember(agentMode) { mutableStateOf(false) }
    val inherited = MaterialTheme.colorScheme
    val colors = remember(palette, inherited) {
        val backdrop = palette.surface.copy(alpha = 1f)
        val card = palette.card.compositeOver(backdrop)
        val raised = lerp(card, backdrop, 0.32f)
        val userBubble = lerp(card, palette.accent.compositeOver(backdrop), 0.18f)
        val fallbackText = if (backdrop.luminance() > 0.20f) Color.Black else Color.White
        fun contrast(foreground: Color, background: Color): Float {
            val a = foreground.compositeOver(background).luminance() + 0.05f
            val b = background.luminance() + 0.05f
            return maxOf(a, b) / minOf(a, b)
        }
        val text = if (listOf(backdrop, card, userBubble).all { contrast(palette.onSurface, it) >= 4.5f }) {
            palette.onSurface
        } else fallbackText
        val accent = if (listOf(backdrop, card).all { contrast(palette.accent, it) >= 4.5f }) palette.accent else text
        inherited.copy(surface = backdrop, surfaceContainer = card, onSurface = text,
            onSurfaceVariant = text.copy(alpha = 0.90f), surfaceContainerLow = raised,
            surfaceContainerHigh = lerp(card, text, 0.07f), secondaryContainer = userBubble,
            primary = accent, outline = text.copy(alpha = 0.52f))
    }
    val panelBackground = colors.surface.copy(alpha = if (showThemeBackground) 0.80f else 1f)
    val appContext = LocalContext.current.applicationContext
    val panelSettings = remember(appContext) { DeepSeekSettings(appContext) }
    var showAgentEffort by remember(agentMode) { mutableStateOf(false) }
    var agentEffort by remember(panelSettings) { mutableStateOf(panelSettings.agentEffort) }
    var phoneEffort by remember(panelSettings) { mutableStateOf(panelSettings.phoneEffort) }
    var notesEnabled by remember(panelSettings) { mutableStateOf(panelSettings.agentNotesEnabled) }
    var menu by remember(panelSettings) { mutableStateOf(if (panelSettings.lastDsHistory) ChatMenu.HISTORY else null) }
    var agentHistory by remember(panelSettings) { mutableStateOf(panelSettings.lastAgentHistory) }
    LaunchedEffect(menu) { panelSettings.lastDsHistory = menu == ChatMenu.HISTORY }
    LaunchedEffect(agentHistory) { panelSettings.lastAgentHistory = agentHistory }
    var picker by remember { mutableStateOf<AttachmentPicker?>(null) }
    var openedPhoto by remember(agentMode, if (agentMode) agentState.activeId else chat.activeId) {
        mutableStateOf<File?>(null)
    }
    val listState = key(chat.activeId) { rememberLazyListState() }
    val messages = chat.messages
    val count = messages.size
    val nearBottom = listState.firstVisibleItemIndex == 0 &&
        listState.firstVisibleItemScrollOffset < 32

    LaunchedEffect(chat.activeId, count, chat.running) {
        if (count > 0 && chat.running && nearBottom) listState.scrollToItem(0)
    }

    val activePicker = picker
    if (activePicker != null) {
        val closePicker = {
            picker = null
            onBrowsing(false)
        }
        MaterialTheme(colorScheme = colors) {
            Column(Modifier.fillMaxSize().background(panelBackground)) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PanelAction("返回", closePicker)
                    val title = if (activePicker == AttachmentPicker.PHOTO) "选择图片" else "选择文件"
                    Text(title, Modifier.padding(start = 4.dp), color = colors.onSurface,
                        fontWeight = FontWeight.SemiBold)
                }
                when (activePicker) {
                    AttachmentPicker.PHOTO -> DeepSeekGallery(Modifier.weight(1f)) { uri ->
                        onPhotoPicked(uri)
                        closePicker()
                    }
                    AttachmentPicker.DOCUMENT -> DeepSeekDocumentPicker(Modifier.weight(1f)) { entry ->
                        onDocumentPicked(entry)
                        closePicker()
                    }
                }
            }
        }
        return
    }

    DeepSeekPhotoOverlay(openedPhoto, colors, Modifier.fillMaxSize().background(panelBackground),
        onClose = { openedPhoto = null }) {
        MaterialTheme(colorScheme = colors) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PanelAction("返回", onBack)
                // DS | Agent 开关：贴在「返回」右侧、展开箭头左侧，不单独占一行
                AgentModeSwitch(agentMode, onSwitchMode)
                if (agentMode) {
                    Text("%",
                        modifier = Modifier
                            .clickable(role = Role.Button) { showAgentEffort = !showAgentEffort }
                            .semantics { contentDescription = if (showAgentEffort) "收起 Agent 思考设置" else "Agent 思考设置" }
                            .padding(horizontal = 7.dp, vertical = 8.dp),
                        color = colors.primary, style = MaterialTheme.typography.labelLarge)
                    PhoneAgentSwitch()
                }
                Box(Modifier.weight(1f))
                Icon(
                    painterResource(if (expanded) R.drawable.ic_menu_arrow_down else R.drawable.ic_menu_arrow_up),
                    contentDescription = if (expanded) "收起对话面板" else "展开对话面板",
                    modifier = Modifier.size(34.dp).clickable(role = Role.Button, onClick = onToggleHeight)
                        .padding(8.dp),
                    tint = colors.primary,
                )
                if (agentMode) {
                    if (!phoneMode && !agentHistory && !agentState.running) PanelAction("引用输入框", onAgentQuoteEditor)
                    PanelAction("对话") { agentHistory = !agentHistory }
                } else {
                    PanelAction(if (chat.usesAttachments) "Flash" else chat.model.label) {
                        menu = if (menu == ChatMenu.MODEL) null else ChatMenu.MODEL
                    }
                    PanelAction("思考 ${chat.effort.label}") {
                        menu = if (menu == ChatMenu.EFFORT) null else ChatMenu.EFFORT
                    }
                    PanelAction("对话") {
                        val show = menu != ChatMenu.HISTORY
                        if (show && typing) onTyping()
                        menu = if (show) ChatMenu.HISTORY else null
                    }
                    PanelAction("更多") { menu = if (menu == ChatMenu.MORE) null else ChatMenu.MORE }
                }
            }
            if (agentMode && showAgentEffort) {
                ChatOptions("Agent", DeepSeekEffort.entries, agentEffort, { it.label }) {
                    agentEffort = it
                    panelSettings.agentEffort = it
                }
                ChatOptions("手机操作 Agent", DeepSeekEffort.entries, phoneEffort, { it.label }) {
                    phoneEffort = it
                    panelSettings.phoneEffort = it
                }
            }
            when (if (agentMode) null else menu) {
                ChatMenu.MODEL -> {
                    if (chat.usesAttachments) {
                        Text("本对话包含附件，由 Flash 处理", Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                            color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                    } else {
                        ChatOptions("模型", DeepSeekModel.entries, chat.model, { it.label }) {
                            chat.selectModel(it)
                            menu = null
                        }
                    }
                }
                ChatMenu.EFFORT -> ChatOptions("思考强度", DeepSeekEffort.entries, chat.effort, { it.label }) {
                    chat.selectEffort(it)
                    menu = null
                }
                ChatMenu.MORE -> Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    PanelAction("新对话") {
                        if (typing) onTyping()
                        chat.newChat()
                        menu = null
                    }
                    PanelAction("设置") {
                        menu = null
                        onSettings()
                    }
                    if (screenshotSharing) {
                        PanelAction("结束截图共享") {
                            onStopScreenshotSharing()
                            menu = null
                        }
                    }
                }
                ChatMenu.HISTORY, null -> Unit
            }
            if (!agentMode && menu == ChatMenu.HISTORY) {
                ConversationHistory(
                    conversations = chat.conversations,
                    activeId = chat.activeId,
                    runningId = chat.runningChatId,
                    modifier = Modifier.weight(1f),
                    onNew = {
                        chat.newChat()
                        menu = null
                    },
                    onSelect = {
                        chat.selectChat(it)
                        menu = null
                    },
                    onDelete = chat::deleteChat,
                )
            } else {
                if (agentMode) {
                    if (agentHistory) {
                        AgentHistoryList(
                            conversations = agentState.conversations,
                            activeId = agentState.activeId,
                            onNew = {
                                agentHistory = false
                                onAgentNew()
                            },
                            onSelect = {
                                agentHistory = false
                                onAgentSelect(it)
                            },
                            onDelete = onAgentDelete,
                            modifier = Modifier.weight(1f),
                        )
                    } else if (!chat.hasKey) {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            PanelAction("配置 DeepSeek API Key", onSettings)
                        }
                    } else if (phoneMode && phoneDetails && phoneTask != null) {
                        PhoneTaskPanel(phoneTask, Modifier.weight(1f), onBack = { phoneDetails = false })
                    } else {
                        AgentTranscript(state = agentState, imageFile = chat::imageFile,
                            modifier = Modifier.weight(1f), onSaveNote = { onSaveNote(it, true) },
                            onCopy = onCopy, onLink = onLink, onOpenPhoto = { openedPhoto = it })
                        if (phoneMode && phoneTask != null) PhoneTaskSummary(phoneTask) { phoneDetails = true }
                        agentState.error?.let { message ->
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    message,
                                    Modifier.weight(1f),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.error,
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                PanelAction("复制", { onCopy(message) })
                            }
                        }
                    }
                } else when {
                    !chat.hasKey -> Box(
                        Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center,
                    ) {
                        PanelAction("配置 DeepSeek API Key", onSettings)
                    }
                    count == 0 && chat.status == null -> Box(
                        Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center,
                    ) {
                        Text("想问 DeepSeek 什么？", color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium)
                    }
                    else -> LazyColumn(
                        state = listState,
                        reverseLayout = true,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(count, key = { "${chat.activeId}:${count - 1 - it}" }) { offset ->
                            val message = messages[count - 1 - offset]
                            ChatBubble(
                                message = message,
                                generating = chat.running && offset == 0,
                                imageFile = message.imageId?.let(chat::imageFile),
                                onOpenPhoto = { openedPhoto = it },
                                onCopy = onCopy,
                                onSaveNote = { onSaveNote(it, false) },
                                onInsert = onInsert,
                                onLink = onLink,
                            )
                        }
                    }
                }
                val status = when {
                    agentMode && agentState.importingAttachment -> "正在读取附件…"
                    agentMode && agentState.running -> when (agentState.phase) {
                        com.whale.ime.agent.AgentPhase.THINKING -> "思考中…"
                        com.whale.ime.agent.AgentPhase.TOOL -> "正在执行 ${agentState.activeTool ?: "工具"}…"
                        com.whale.ime.agent.AgentPhase.IDLE -> "处理中…"
                    }
                    agentMode -> null
                    else -> chat.status ?: if (chat.anotherChatRunning) "另一条对话正在生成" else null
                }
                status?.let {
                    Text(it, Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                }
                if (agentMode || chat.hasKey) {
                    val phoneRunning = phoneMode && phoneTask?.running == true
                    val agentReady = chat.hasKey && !agentState.running && !phoneRunning && !agentState.importingAttachment
                    ChatComposer(
                        conversationId = if (agentMode) agentState.activeId else chat.activeId,
                        draft = if (agentMode) agentDraft else chat.draft,
                        typing = if (agentMode) agentTyping else typing,
                        running = if (agentMode) agentState.running || phoneRunning else chat.running,
                        canSend = if (agentMode) agentReady else !chat.anotherChatRunning && !chat.importingAttachment,
                        canPickAttachment = if (agentMode) agentReady else chat.canPickAttachment,
                        canScreenshot = if (agentMode) agentReady else chat.canScreenshot,
                        cameraEnabled = agentMode || rememberPreferenceValue(AppPrefs.getInstance().other.cameraEnabled),
                        draftImage = (if (agentMode) agentState.draftImageId else chat.draftImageId)?.let(chat::imageFile),
                        onOpenPhoto = { openedPhoto = it },
                        draftDocument = if (agentMode) agentState.draftDocument else chat.draftDocument,
                        onTyping = if (agentMode) onAgentToggleTyping else onTyping,
                        onSend = {
                            if (agentMode) {
                                if (onAgentSend(noteAccess)) noteAccess = NoteAccess.NONE
                            } else { menu = null; onSend() }
                        },
                        onStop = if (phoneRunning) ({ PhoneAgent.stop() }) else if (agentMode) onAgentStop else chat::stop,
                        onPaste = onPaste,
                        onCamera = onCamera,
                        onDraftEdit = if (agentMode) onAgentDraftEdit else onDraftEdit,
                        onScreenshot = onScreenshot,
                        onRemoveImage = onRemoveImage,
                        onRemoveDocument = onRemoveDocument,
                        extraPlusOptions = if (agentMode) {
                            {
                                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Text("笔记权限", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                                    Switch(checked = notesEnabled, onCheckedChange = {
                                        notesEnabled = it
                                        panelSettings.agentNotesEnabled = it
                                        if (!it) noteAccess = NoteAccess.NONE
                                    }, modifier = Modifier.semantics { contentDescription = "笔记权限" })
                                }
                                if (notesEnabled && !agentState.running) {
                                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp)) {
                                        PanelAction(if (noteAccess == NoteAccess.CREATE) "取消新建授权" else "本轮可新建") {
                                            noteAccess = if (noteAccess == NoteAccess.CREATE) NoteAccess.NONE else NoteAccess.CREATE
                                        }
                                        PanelAction(if (noteAccess == NoteAccess.ORGANIZE) "取消整理授权" else "本轮可整理") {
                                            noteAccess = if (noteAccess == NoteAccess.ORGANIZE) NoteAccess.NONE else NoteAccess.ORGANIZE
                                        }
                                    }
                                }
                            }
                        } else null,
                        onPick = {
                            if (!agentMode) menu = null
                            picker = it
                            onBrowsing(true)
                        },
                    )
                }
            }
        }
        if (agentMode) {
            if (agentTyping && !agentHistory) keyboard()
        } else if (chat.hasKey && typing && menu != ChatMenu.HISTORY) keyboard()
    }
}

@Composable
private fun ChatBubble(
    message: ChatMessage,
    generating: Boolean,
    imageFile: File?,
    onOpenPhoto: (File) -> Unit,
    onCopy: (String) -> Unit,
    onSaveNote: (String) -> Unit,
    onInsert: (String) -> Unit,
    onLink: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().background(
            if (message.assistant) colors.surfaceContainerLow else colors.secondaryContainer,
            RoundedCornerShape(12.dp),
        ).padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        if (imageFile != null) {
            DeepSeekPhotoPreview(imageFile, Modifier.fillMaxWidth().height(128.dp), onOpenPhoto)
        }
        message.document?.let {
            Text(it.name, style = MaterialTheme.typography.labelLarge, color = colors.primary,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (message.reasoning.isNotEmpty()) {
            val thinking = generating && message.content.isEmpty()
            var manualExpansion by remember { mutableStateOf<Boolean?>(null) }
            val expanded = manualExpansion ?: thinking
            Column(
                Modifier.fillMaxWidth()
                    .background(colors.surfaceContainerHigh, RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp),
            ) {
                val title = if (thinking) "正在思考…" else "思考过程"
                PanelAction(if (expanded) "$title ▾" else "$title ▸") {
                    manualExpansion = !expanded
                }
                if (expanded) {
                    SelectionContainer {
                        Text(
                            message.reasoning,
                            modifier = Modifier.padding(start = 5.dp, end = 5.dp, bottom = 8.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        if (message.content.isNotEmpty()) {
            SelectionContainer(Modifier.padding(top = if (message.reasoning.isNotEmpty() ||
                imageFile != null || message.document != null) 8.dp else 0.dp)) {
                if (message.assistant && !generating) MarkdownMessage(message.content, onCopy, onLink)
                else Text(message.content, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
            }
            if (message.assistant && !generating) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PanelAction("复制原文", { onCopy(message.content) })
                    PanelAction("复制纯文本", { onCopy(markdownPlainText(message.content)) })
                    PanelAction("插入", { onInsert(message.content) })
                    PanelAction("存为笔记") { onSaveNote(message.content) }
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalComposeUiApi::class)
private fun ChatComposer(
    conversationId: String?,
    draft: TextFieldValue,
    typing: Boolean,
    running: Boolean,
    canSend: Boolean,
    canPickAttachment: Boolean,
    canScreenshot: Boolean,
    cameraEnabled: Boolean,
    draftImage: File?,
    onOpenPhoto: (File) -> Unit,
    draftDocument: DeepSeekDocument?,
    onTyping: () -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onPaste: () -> Unit,
    onCamera: () -> Unit,
    onDraftEdit: (TextFieldValue) -> Unit,
    onScreenshot: () -> Unit,
    onRemoveImage: () -> Unit,
    onRemoveDocument: () -> Unit,
    onPick: (AttachmentPicker) -> Unit,
    extraPlusOptions: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(11.dp)
    var attachmentsExpanded by remember(conversationId, canPickAttachment) { mutableStateOf(false) }
    draftImage?.let {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            DeepSeekPhotoPreview(it, Modifier.size(40.dp), onOpenPhoto)
            Text("已附图 · Flash", Modifier.weight(1f), color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.labelMedium)
            PanelAction("移除", onRemoveImage)
        }
    }
    draftDocument?.let { document ->
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(document.name, Modifier.weight(1f), color = colors.onSurface,
                style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            PanelAction("移除", onRemoveDocument)
        }
    }
    val showPlus = canPickAttachment || extraPlusOptions != null
    AnimatedVisibility(
        visible = showPlus && attachmentsExpanded,
        enter = expandVertically(expandFrom = Alignment.Bottom),
        exit = shrinkVertically(shrinkTowards = Alignment.Bottom),
    ) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp), contentAlignment = Alignment.CenterEnd) {
            Column(
                modifier = Modifier.background(colors.surfaceContainer, shape).padding(horizontal = 4.dp),
            ) {
                if (canPickAttachment) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        attachmentsExpanded = false
                        onPick(AttachmentPicker.DOCUMENT)
                    }) { Text("文件") }
                    TextButton(enabled = cameraEnabled, onClick = {
                        attachmentsExpanded = false
                        onCamera()
                    }) { Text("拍照") }
                }
                extraPlusOptions?.invoke()
            }
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        val draftStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface)
        Box(
            Modifier.weight(1f).heightIn(min = 42.dp, max = 88.dp)
                .background(colors.surfaceContainer, shape)
                .border(1.dp, if (typing) colors.primary else colors.outline, shape)
                .clickable(enabled = !typing, onClick = onTyping)
                .padding(horizontal = 9.dp, vertical = 6.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (typing) {
                if (draft.text.isEmpty()) {
                    Text("输入问题", color = colors.onSurfaceVariant, style = draftStyle)
                }
                ChatDraftField(draft, onDraftEdit, draftStyle)
            } else {
                Text(
                    draft.text.ifEmpty { "输入问题" },
                    style = draftStyle,
                    color = if (draft.text.isEmpty()) colors.onSurfaceVariant else colors.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (running) PanelAction("停止", onStop)
        else if (canSend) PanelAction("发送", onSend)
        if (canPickAttachment) PanelAction("图片") { onPick(AttachmentPicker.PHOTO) }
        if (showPlus) {
            Icon(
                painterResource(com.whale.ime.core.R.drawable.ic_menu_plus),
                contentDescription = if (attachmentsExpanded) "收起更多选项" else "展开更多选项",
                modifier = Modifier.size(36.dp)
                    .clickable(role = Role.Button) { attachmentsExpanded = !attachmentsExpanded }
                    .padding(8.dp),
                tint = colors.primary,
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (canScreenshot) {
                Text(
                    "截",
                    modifier = Modifier.clickable(role = Role.Button, onClick = onScreenshot)
                        .semantics { contentDescription = "截图并发送到当前对话" }
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                    color = colors.primary,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            PanelAction("粘贴", onPaste)
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun ChatDraftField(
    value: TextFieldValue,
    onEdit: (TextFieldValue) -> Unit,
    style: TextStyle,
    singleLine: Boolean = false,
) {
    val focus = remember { FocusRequester() }
    val localOnly = remember { PlatformTextInputInterceptor { _, _ -> awaitCancellation() } }
    val scroll = rememberScrollState()
    var viewportHeight by remember { mutableStateOf(0) }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val caret = layout?.takeIf { it.layoutInput.text.text == value.text }
        ?.getCursorRect(value.selection.end.coerceIn(0, value.text.length))
    var caretVisible by remember(value.selection, value.text) { mutableStateOf(true) }

    LaunchedEffect(focus) { focus.requestFocus() }
    LaunchedEffect(value.selection, value.text) {
        if (value.selection.collapsed) {
            while (true) {
                delay(530)
                caretVisible = !caretVisible
            }
        }
    }
    LaunchedEffect(caret, viewportHeight, scroll.maxValue) {
        if (caret == null || viewportHeight == 0) return@LaunchedEffect
        val target = when {
            caret.top < scroll.value -> floor(caret.top).toInt()
            caret.bottom > scroll.value + viewportHeight -> ceil(caret.bottom).toInt() - viewportHeight
            else -> return@LaunchedEffect
        }
        scroll.scrollTo(target.coerceIn(0, scroll.maxValue))
    }

    InterceptPlatformTextInput(localOnly) {
        // The IME window can lack window focus even while its local draft is being edited.
        // Keep the caret in the same scrolling content coordinates as the text layout.
        Box(Modifier.fillMaxWidth().onSizeChanged { viewportHeight = it.height }.verticalScroll(scroll)) {
            BasicTextField(
                value = value,
                onValueChange = onEdit,
                textStyle = style,
                singleLine = singleLine,
                cursorBrush = SolidColor(Color.Transparent),
                keyboardOptions = KeyboardOptions(showKeyboardOnFocus = false),
                onTextLayout = { layout = it },
                modifier = Modifier.fillMaxWidth().focusRequester(focus).drawWithContent {
                    drawContent()
                    if (value.selection.collapsed && caretVisible && caret != null) {
                        val width = 2.dp.toPx()
                        val x = caret.left.coerceIn(width / 2, (size.width - width / 2).coerceAtLeast(width / 2))
                        drawLine(style.color, Offset(x, caret.top), Offset(x, caret.bottom), strokeWidth = width)
                    }
                },
            )
        }
    }
}

@Composable
internal fun PanelAction(label: String, action: () -> Unit) {
    Text(
        label,
        modifier = Modifier.clickable(onClick = action).padding(horizontal = 5.dp, vertical = 8.dp),
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.labelLarge,
        maxLines = 1,
    )
}

@Composable
private fun <T> ChatOptions(
    title: String,
    choices: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(8.dp)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 3.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.padding(end = 3.dp), style = MaterialTheme.typography.labelMedium,
            color = colors.onSurface)
        choices.forEach { choice ->
            val active = choice == selected
            Box(
                Modifier.weight(1f).heightIn(min = 44.dp)
                    .background(if (active) colors.primary else colors.surfaceContainer, shape)
                    .border(1.dp, if (active) colors.primary else colors.outline, shape)
                    .selectable(selected = active, role = Role.RadioButton, onClick = { onSelect(choice) }),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label(choice),
                    color = if (active) colors.onPrimary else colors.onSurface,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                )
            }
        }
    }
}
