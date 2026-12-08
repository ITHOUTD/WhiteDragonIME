package com.whale.ime.compose

import android.content.ClipData
import android.content.ClipboardManager
import com.whale.ime.agent.AgentHost
import com.whale.ime.agent.AgentSession
import com.whale.ime.agent.AgentStore
import com.whale.ime.agent.phone.PhoneAgent
import com.whale.ime.ui.deepseek.DeepSeekSettings
import com.whale.ime.ui.editor.LocalDraftConnection
import com.whale.ime.notes.Note
import com.whale.ime.notes.NotesStore
import com.whale.ime.ui.notes.NoteField
import com.whale.ime.ui.notes.NoteFileActivity
import com.whale.ime.ui.notes.NotesEditor
import com.whale.ime.agent.NoteAccess
import com.whale.ime.engine.RimeEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import com.whale.ime.ui.R
import com.whale.ime.boot.Launcher
import com.whale.ime.textstyle.TextStyleMode
import com.whale.ime.textstyle.textStyle
import com.whale.ime.theme.ThemeManager
import com.whale.ime.theme.ThemePreset
import com.whale.ime.storage.ImeDatabase
import com.whale.ime.storage.entity.Phrase
import com.whale.ime.keyboard.model.SoftKey
import com.whale.ime.keyboard.state.KeyboardManager
import com.whale.ime.vendor.pinyin4j.PinyinHelper
import com.whale.ime.keyboard.layout.InputModeSwitcher
import com.whale.ime.phrase.PhraseQuickCodeManager
import com.whale.ime.preference.AppPrefs
import com.whale.ime.preference.model.KeyboardMenuMode
import com.whale.ime.preference.model.SymbolMode
import com.whale.ime.ui.service.ImeService
import com.whale.ime.ui.service.VoiceInput
import com.whale.ime.dispatch.InputDispatcher
import com.whale.ime.keyboard.metrics.Environment
import com.whale.ime.ui.util.AppUtil
import com.whale.ime.keyboard.builder.KeyboardBuilder
import com.whale.ime.engine.schema.T9PinYinUtils
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.whale.ime.config.SchemaIds
import com.whale.ime.clipboard.ClipboardExpiry
import com.whale.ime.ui.deepseek.DeepSeekChat
import com.whale.ime.ui.deepseek.DeepSeekCameraConsent
import com.whale.ime.ui.deepseek.DeepSeekCaptureService
import com.whale.ime.ui.deepseek.DeepSeekKeyActivity
import com.whale.ime.ui.deepseek.DeepSeekScreenshot
import com.whale.ime.ui.deepseek.DeepSeekScreenshotActivity
import com.whale.ime.ui.deepseek.ScreenshotResult
import com.whale.ime.ui.browser.explicitBrowserLink
import com.whale.ime.ui.browser.ImeBrowser
import com.whale.ime.ui.browser.PageEditor
import com.whale.ime.compose.tools.KeyboardTool
import com.whale.ime.compose.tools.Stopwatch
import com.whale.ime.compose.tools.Calculator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange

/** SETTINGS 容器内的三种页面 */
enum class SettingsPage {
    /** 默认：功能菜单宫格 */
    Menu,

    /** 输入方式选择（T9 / 26 键 / 手写 / 双拼 / 17 键 / 笔画） */
    SelectInputMode,

    /** 菜单项自定义（拖拽排序 + 是否常驻候选栏） */
    Customize,
}

enum class BrowserEditor { NONE, ADDRESS, PAGE }

/**
 * Compose 键盘的全部 UI 状态。
 *
 * 这里只放「渲染需要、但不属于引擎」的东西：候选列表本身在
 * `DictDecoder.candidateState`，当前键盘类型在 `KeyboardManager.keyboardType`。
 */
data class ImeUiState(
    val settingsPage: SettingsPage = SettingsPage.Menu,
    val tool: KeyboardTool? = null,
    val toolExpanded: Boolean = false,
    val voiceOpen: Boolean = false,
    val symbolMode: SymbolMode = SymbolMode.Symbol,
    val symbolPage: Int = 0,
    val clipboardMode: KeyboardMenuMode = KeyboardMenuMode.ClipBoard,
    /** 0 = 无激活项；n>0 表示激活第 n 个候选（1-based） */
    val activeCandidate: Int = 0,
    val addPhrases: Boolean = false,
    val deepSeekOpen: Boolean = false,
    val browserOpen: Boolean = false,
    /**
     * 面板当前处于 Agent 模式（顶部有 DS | Agent 明确开关）。
     * 与 DS 共用外壳，但草稿、记录、运行状态完全独立。
     */
    val agentMode: Boolean = false,
    val agentTyping: Boolean = false,
    val agentExpanded: Boolean = false,
    val browserEditor: BrowserEditor = BrowserEditor.NONE,
    val deepSeekTyping: Boolean = false,
    val deepSeekExpanded: Boolean = false,
    val deepSeekBrowsing: Boolean = false,
    val cameraOpen: Boolean = false,
    val phraseContent: String = "",
    val phraseQuickCode: String = "",
    /** 编辑点（caret）在正文中的位置；点按正文或换行后按它重绘光标 */
    val phraseContentCursor: Int = 0,
    /** 编辑点在快捷码中的位置 */
    val phraseQuickCodeCursor: Int = 0,
    val phraseEditingQuickCode: Boolean = false,
    val phraseExtra: Phrase? = null,
    /** 编辑键盘浮层（调键盘高度 / 与屏幕底部的距离）是否展开 */
    val keyboardEditorVisible: Boolean = false,
    /** 编辑键盘拖动中的目标尺寸，null = 没有在拖动（详见 [KeyboardEditorDraft]） */
    val keyboardEditorDraft: KeyboardEditorDraft? = null,
    /** 单手模式左侧还是右侧（跟随偏好，但切换需要立即生效） */
    val oneHandedLeft: Boolean = false,
    /** 上一轮的编辑内容是否已提交（防止 e.g. 空内容） */
    val phraseErrorMessage: Int? = null,
    /** 剪贴板内容变化计数：面板据此重新分页加载 */
    val clipboardRevision: Int = 0,
    /** 剪贴板/常用语面板已锁定：选词上屏后不切回输入键盘（工具栏锁头按钮） */
    val clipboardLocked: Boolean = false,
    /** 「清空剪贴板历史」的二次确认层是否展开 */
    val clearClipboardConfirm: Boolean = false,
)

/**
 * 编辑键盘的拖动预览：非空表示正在拖动，字段是「松手后」的目标值。
 *
 * 拖动期间只更新这个预览（画一条目标轮廓），松手才真正重建键盘并重设 IME 窗口高度：
 * 每帧改窗口高度会让宿主应用跟着重排，肉眼可见地抖。
 */
data class KeyboardEditorDraft(
    /** 目标键盘高度比例，null = 不改 */
    val heightRatio: Float? = null,
    /** 目标底部留白（dp），null = 不改 */
    val bottomGapDp: Int? = null,
)

/**
 * Compose 键盘的「控制器」：状态 + 菜单动作 + 短语编辑器。
 *
 * 生命周期跟随 [ImeComposeRoot]，一个输入法进程内只有一个实例。
 * 之所以不放进 ViewModel：它强依赖 [ImeService]（提交文本/取光标上下文），
 * 而服务本身的生命周期已经长于组合，再套一层 ViewModel 只会让依赖关系更绕。
 */
class ImeController(val service: ImeService) {

    private val appPrefs = AppPrefs.getInstance()

    private val _state = MutableStateFlow(
        ImeUiState(oneHandedLeft = appPrefs.keyboardSetting.oneHandedMod.getValue() ==
                com.whale.ime.preference.model.KeyboardOneHandedMod.LEFT)
    )
    val state: StateFlow<ImeUiState> = _state.asStateFlow()

    /**
     * 键帽「可切换状态」的版本号：shift 大小写、enter 动作图标、选区高亮变化时 +1。
     * `KeyGrid` 以此作为绘制的 key，保证 `SoftKeyToggle.stateId` 变更后缓存失效。
     */
    private val _keyboardRevision = MutableStateFlow(0)
    val keyboardRevision: StateFlow<Int> = _keyboardRevision.asStateFlow()

    /**
     * 悬浮模式键盘卡片的实测窗口坐标（onGloballyPositioned 上报）。
     * 悬浮态的 touchableRegion 直接用它的真实位置，而不是按偏好值反推——
     * 偏好值和实际渲染一旦有出入，键盘边缘（底行、拖动条）就会点不到。
     */
    var floatCardBounds: android.graphics.Rect? = null

    /**
     * 悬浮键盘拖动中的实时偏移（px，右/下为正方向的反向值）。
     * 拖动条拖动时即时改写，让卡片跟手；松手才写回偏好并清零。
     */
    var floatDragX: Int by mutableIntStateOf(0)
    var floatDragY: Int by mutableIntStateOf(0)

    /** 悬浮卡片可用的实测窗口尺寸（px），已扣除系统安全区。 */
    var floatWindowWidth: Int by mutableIntStateOf(0)
    var floatWindowHeight: Int by mutableIntStateOf(0)

    val dispatcher = KeyDispatcher(this)
    private val deepSeekDelegate = lazy { DeepSeekChat(View(service)) }
    internal val deepSeek by deepSeekDelegate
    internal val browser by lazy {
        ImeBrowser(View(service), ::submitBrowserAddress, ::finishBrowserPageComposition, ::updateBrowserPageEditor) {
            saveNote(it, "网页摘录")
        }
    }
    internal val calculatorState by lazy { mutableStateOf(Calculator()) }
    internal val stopwatchState by lazy { mutableStateOf(Stopwatch()) }
    internal val voice by lazy { VoiceInput(service.applicationContext) }
    private var voiceHeld = false
    private var voiceTargetJob: Job? = null
    private var voiceTargetStillValid: (() -> Boolean)? = null
    private var voiceChatCommit: ((String) -> Unit)? = null

    /**
     * Agent 会话：切换到 Agent 后按需创建。
     *
     * 它只依赖 [AgentHost]（本类实现）与 API Key，用主线程作用域跑循环，
     * 与 DS 聊天（[DeepSeekChat]）完全独立，互不影响。
     */
    private val agentScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    internal val notesEditor by lazy { NotesEditor(View(service)) { editNoteField(null) } }
    private var notesOrigin: (() -> InputConnection?)? = null
    private var noteEnterAction: Int? = null
    private var noteOriginUsesNumbers = false
    private val agentHost = object : AgentHost {
        override val isPasswordField: Boolean
            get() = service.agentIsPasswordField()

        override fun insertText(text: String, replace: Boolean): Boolean =
            service.agentInsertText(text, replace)

        override fun triggerSend(): Boolean = service.agentTriggerSend()

        override fun pressKey(key: String): Boolean = service.agentPressKey(key)

        override suspend fun readContext(): String? =
            service.agentReadContext()

        override fun writeClipboard(text: String): Boolean =
            service.getSystemService(ClipboardManager::class.java)
                ?.setPrimaryClip(ClipData.newPlainText("Agent", text)) != null

        override fun readClipboard(): String? =
            service.getSystemService(ClipboardManager::class.java)
                ?.primaryClip?.takeIf { it.itemCount > 0 }
                ?.getItemAt(0)?.text?.take(3_000)?.toString()
    }

    private val agentDelegate = lazy {
        AgentSession(
            context = service.applicationContext,
            host = agentHost,
            store = AgentStore(service),
            keyProvider = { runCatching { DeepSeekSettings(service).readKey() }.getOrNull() },
            phoneCapability = { PhoneAgent.capability(service) },
            launchPhoneTask = { task, onComplete ->
                PhoneAgent.start(service, task, onComplete) { service.requestHideSelf(0) }
            },
            phoneTaskError = { PhoneAgent.state.value.status.ifBlank { "手机任务无法启动" } },
            scope = agentScope,
        )
    }
    private val agent by agentDelegate
    private var agentQuoteJob: Job? = null
    private var screenshotRequest: String? = null
    private var screenshotReturnHost: String? = null
    private var screenshotReturnUntil: Long = 0
    private var screenshotReturnAgent = false
    private var cameraReturn = false
    private var cameraPermissionRequest: String? = null

    val keyboardType: StateFlow<KeyboardManager.KeyboardType?> = KeyboardManager.instance.keyboardType

    fun update(block: (ImeUiState) -> ImeUiState) {
        _state.value = block(_state.value)
        if (_state.value.voiceOpen && voiceTargetStillValid?.invoke() == false) closeVoice()
    }

    internal fun openDeepSeek() {
        if (!service.canOpenDeepSeek) return
        if (_state.value.tool == KeyboardTool.NOTES) closeTool()
        closeBrowser()
        if (_state.value.deepSeekOpen) {
            deepSeek.open()
            return
        }
        if (_state.value.addPhrases) cancelAddPhrases()
        dispatcher.resetToIdleState()
        service.finishComposingText()
        deepSeek.open()
        val lastAgent = DeepSeekSettings(service).lastAgentMode
        update { it.copy(deepSeekOpen = true, agentMode = lastAgent) }
        switchToInputKeyboard()
        applyRootPreferredHeight()
    }

    internal fun closeDeepSeek() {
        if (!_state.value.deepSeekOpen) return
        closeVoice()
        stopAgentEditorTask()
        dispatcher.finishDraftComposition()
        deepSeek.saveDraft()
        update { it.copy(deepSeekOpen = false, deepSeekTyping = false,
            deepSeekExpanded = false, deepSeekBrowsing = false, cameraOpen = false,
            agentMode = false, agentTyping = false, agentExpanded = false) }
        service.resetAfterLocalPanel()
        switchToInputKeyboard()
        applyRootPreferredHeight()
    }

    // ------------------------------------------------------------------
    // Agent 的会话与编辑连接
    // ------------------------------------------------------------------

    /** Agent 自己的草稿：与 DS 的对话草稿互不影响 */
    internal var agentDraft by mutableStateOf(TextFieldValue(""))
        private set

    /** Agent 草稿的输入连接：把键盘按键写进 agentDraft，而不是 DS 草稿 */
    internal val agentConnection by lazy { LocalDraftConnection(View(service)) { agentDraft = it } }

    internal fun updateAgentDraft(value: TextFieldValue) {
        agentConnection.applyEditorChange(value)
        agentDraft = value
    }

    /** 顶部的 DS | Agent 开关：false 切回 DS，true 切到 Agent */
    internal fun setAgentMode(enabled: Boolean) {
        if (!_state.value.deepSeekOpen || _state.value.agentMode == enabled) return
        DeepSeekSettings(service).lastAgentMode = enabled
        if (enabled) {
            dispatcher.finishDraftComposition()
            update { it.copy(agentMode = true, deepSeekTyping = false) }
        } else {
            agentStop()
            update { it.copy(agentMode = false, agentTyping = false) }
            service.restoreHostInputMode()
        }
        applyRootPreferredHeight()
    }

    internal fun toggleAgentTyping() {
        if (_state.value.agentTyping) dispatcher.finishDraftComposition()
        update { it.copy(agentTyping = !it.agentTyping) }
        switchToInputKeyboard()
        applyRootPreferredHeight()
    }


    internal fun agentStop() {
        agentQuoteJob?.cancel()
        if (agentDelegate.isInitialized()) agent.stop()
    }

    internal fun stopAgentEditorTask() {
        agentQuoteJob?.cancel()
        if (agentDelegate.isInitialized()) agent.stopEditorTask()
    }

    // Agent 会话列表：新建 / 切换 / 删除（与 DS 的对话列表互不影响）
    internal fun agentNewConversation() {
        agent.newConversation()
        updateAgentDraft(TextFieldValue(""))
    }

    internal fun agentSelectConversation(id: String) {
        agent.selectConversation(id)
        updateAgentDraft(TextFieldValue(""))
    }

    internal fun agentDeleteConversation(id: String) = agent.deleteConversation(id)

    internal val agentUi get() = agent.ui
    internal val activeDraftAttachmentCount get() = if (_state.value.agentMode) {
        listOfNotNull(agentUi.draftImageId, agentUi.draftDocument).size
    } else deepSeek.draftAttachmentCount

    internal fun attachChatPhoto(uri: android.net.Uri) {
        if (_state.value.agentMode) agent.attachPhoto(uri) else deepSeek.attachPhoto(uri)
    }

    internal fun attachChatDocument(entry: com.whale.ime.ui.deepseek.DeepSeekDocumentEntry) {
        if (_state.value.agentMode) agent.attachDocument(entry) else deepSeek.attachDocument(entry)
    }

    internal fun removeChatImage() {
        if (_state.value.agentMode) agent.removeDraftImage() else deepSeek.removeDraftImage()
    }

    internal fun removeChatDocument() {
        if (_state.value.agentMode) agent.removeDraftDocument() else deepSeek.removeDraftDocument()
    }

    internal fun sendAgentMessage(noteAccess: NoteAccess): Boolean {
        if (!_state.value.agentMode) return false
        val conversation = agentUi.activeId ?: return false
        val text = agentDraft.text
        if (PhoneAgent.state.value.running) return false
        dispatcher.finishDraftComposition()
        val epoch = service.editorEpoch
        if (!agent.submit(text.trim(), noteAccess) { canRunAgentInEditor(conversation, epoch) }) return false
        updateAgentDraft(TextFieldValue(""))
        if (_state.value.agentTyping) toggleAgentTyping()
        return true
    }

    private fun canRunAgentInEditor(conversation: String, epoch: Int): Boolean =
        _state.value.let { it.deepSeekOpen && it.agentMode } &&
            agentUi.activeId == conversation && service.agentEditorValid(epoch)

    internal fun quoteAgentEditor() {
        if (!_state.value.agentMode || agent.running || agentQuoteJob?.isActive == true) return
        val conversation = agentUi.activeId
        val epoch = service.editorEpoch
        agentQuoteJob = agentScope.launch {
            val text = service.agentReadContext()
            if (!_state.value.agentMode || agentUi.activeId != conversation ||
                service.editorEpoch != epoch || agent.running) return@launch
            if (text.isNullOrEmpty()) {
                val message = if (text == null) "无法读取当前输入框内容" else "当前输入框为空"
                agent.reportEditorReadError(message)
                return@launch
            }
            agent.reportEditorReadError(null)
            dispatcher.finishDraftComposition()
            val quoted = buildString {
                if (agentDraft.text.isNotEmpty()) append(agentDraft.text).append("\n\n")
                append("当前输入框内容：\n")
                append(text.lineSequence().joinToString("\n") { "> $it" })
            }
            updateAgentDraft(TextFieldValue(quoted, TextRange(quoted.length)))
            if (!_state.value.agentTyping) toggleAgentTyping()
        }
    }

    internal fun localPanelConnection(): InputConnection? {
        val state = _state.value
        return when {
            state.tool == KeyboardTool.NOTES -> notesEditor.connection
            state.browserOpen -> when (state.browserEditor) {
                BrowserEditor.ADDRESS -> browser.connection
                BrowserEditor.PAGE -> browser.pageConnection
                BrowserEditor.NONE -> null
            }
            state.deepSeekOpen -> if (state.agentMode) agentConnection else deepSeek.connection
            else -> null
        }
    }

    internal fun isLocalPanelTyping(): Boolean {
        val state = _state.value
        return when {
            state.tool == KeyboardTool.NOTES -> notesEditor.field != null
            state.tool != null || state.cameraOpen || state.deepSeekBrowsing -> false
            state.browserOpen -> state.browserEditor != BrowserEditor.NONE
            state.deepSeekOpen -> if (state.agentMode) state.agentTyping else state.deepSeekTyping
            else -> false
        }
    }

    internal fun dismissLocalPanelKeyboard(): Boolean {
        if (!isLocalPanelTyping()) return false
        val state = _state.value
        when {
            state.tool == KeyboardTool.NOTES -> {
                editNoteField(null)
                switchToInputKeyboard()
            }
            state.browserOpen -> {
                closeBrowserEditor()
                switchToInputKeyboard()
            }
            state.agentMode -> toggleAgentTyping()
            else -> toggleDeepSeekTyping()
        }
        return true
    }

    internal fun openBrowser() {
        if (!service.canOpenDeepSeek || _state.value.browserOpen) return
        if (_state.value.tool == KeyboardTool.NOTES) closeTool()
        closeDeepSeek()
        if (_state.value.addPhrases) cancelAddPhrases()
        dispatcher.resetToIdleState()
        service.finishComposingText()
        update { it.copy(browserOpen = true) }
        switchToInputKeyboard()
        applyRootPreferredHeight()
    }

    internal fun openChatLink(text: String) {
        val url = explicitBrowserLink(text) ?: return
        openBrowser()
        if (_state.value.browserOpen) browser.navigateHttps(url)
    }

    internal fun closeBrowser() {
        if (!_state.value.browserOpen) return
        closeBrowserEditor()
        update { it.copy(browserOpen = false) }
        service.resetAfterLocalPanel()
        switchToInputKeyboard()
        applyRootPreferredHeight()
    }

    internal fun editBrowserAddress() {
        if (!_state.value.browserOpen || _state.value.browserEditor == BrowserEditor.ADDRESS) return
        closeBrowserEditor()
        browser.startAddressEdit()
        update { it.copy(browserEditor = BrowserEditor.ADDRESS) }
        switchToInputKeyboard()
        applyRootPreferredHeight()
    }

    internal fun closeBrowserEditor() {
        val editor = _state.value.browserEditor
        if (editor == BrowserEditor.NONE) return
        closeVoice()
        dispatcher.finishDraftComposition()
        if (editor == BrowserEditor.ADDRESS) browser.stopAddressEdit()
        else {
            browser.stopPageEdit(drain = true)
            service.restoreHostInputMode()
        }
        update { it.copy(browserEditor = BrowserEditor.NONE) }
        applyRootPreferredHeight()
    }

    internal fun submitBrowserAddress() {
        if (_state.value.browserEditor != BrowserEditor.ADDRESS) return
        dispatcher.finishDraftComposition()
        if (browser.openAddress()) closeBrowserEditor()
    }

    internal fun pasteBrowserAddress() {
        if (_state.value.browserEditor != BrowserEditor.ADDRESS) return
        dispatcher.finishDraftComposition()
        browser.connection.performContextMenuAction(android.R.id.paste)
    }

    internal fun submitBrowserInput() {
        when (_state.value.browserEditor) {
            BrowserEditor.ADDRESS -> submitBrowserAddress()
            BrowserEditor.PAGE -> browser.pageConnection?.sendEnter()
            BrowserEditor.NONE -> Unit
        }
    }

    private fun finishBrowserPageComposition() {
        if (_state.value.browserEditor == BrowserEditor.PAGE) dispatcher.finishDraftComposition()
    }

    private fun updateBrowserPageEditor(editor: PageEditor?) {
        closeVoice()
        val state = _state.value
        if (!state.browserOpen) return
        if (editor == null) {
            if (state.browserEditor != BrowserEditor.PAGE) return
            dispatcher.resetToIdleState()
            service.resetAfterLocalPanel()
            update { it.copy(browserEditor = BrowserEditor.NONE) }
            service.restoreHostInputMode()
        } else {
            if (state.browserEditor == BrowserEditor.ADDRESS) {
                dispatcher.finishDraftComposition()
                browser.stopAddressEdit()
            }
            update { it.copy(browserEditor = BrowserEditor.PAGE) }
            InputModeSwitcher.requestInputWithSkb(EditorInfo().apply {
                inputType = editor.inputType
                imeOptions = editor.imeOptions
            })
            switchToInputKeyboard()
        }
        applyRootPreferredHeight()
    }

    internal fun toggleDeepSeekTyping() {
        closeVoice()
        val typing = !_state.value.deepSeekTyping
        if (!typing) dispatcher.finishDraftComposition()
        update { it.copy(deepSeekTyping = typing) }
        switchToInputKeyboard()
        applyRootPreferredHeight()
    }

    internal fun toggleDeepSeekHeight() {
        update {
            if (it.agentMode) it.copy(agentExpanded = !it.agentExpanded)
            else it.copy(deepSeekExpanded = !it.deepSeekExpanded)
        }
        applyRootPreferredHeight()
    }

    internal fun setDeepSeekBrowsing(browsing: Boolean) {
        if (browsing) closeVoice()
        if (browsing && (_state.value.deepSeekTyping || _state.value.agentTyping)) dispatcher.finishDraftComposition()
        update { it.copy(deepSeekBrowsing = browsing) }
        applyRootPreferredHeight()
    }

    internal fun openCamera() {
        val state = _state.value
        if (!state.deepSeekOpen) return
        if (state.agentMode) {
            if (!agent.canPickAttachment) return
        } else if (!deepSeek.canPickAttachment || !appPrefs.other.cameraEnabled.getValue()) return
        closeVoice()
        dispatcher.finishDraftComposition()
        update { it.copy(cameraOpen = true, deepSeekTyping = false, agentTyping = false) }
        applyRootPreferredHeight()
    }

    internal fun closeCamera() {
        if (!_state.value.cameraOpen) return
        update { it.copy(cameraOpen = false) }
        applyRootPreferredHeight()
    }

    internal fun requestCameraPermission() {
        val state = _state.value
        if (!state.cameraOpen) return
        val editorPackage = service.activeEditorPackage ?: return
        val id = DeepSeekCameraConsent.begin { granted ->
            cameraPermissionRequest = null
            screenshotReturnHost = editorPackage
            screenshotReturnAgent = state.agentMode
            screenshotReturnUntil = SystemClock.elapsedRealtime() + 10_000
            cameraReturn = granted
            service.requestShowSelf(InputMethodManager.SHOW_IMPLICIT)
        } ?: return
        cameraPermissionRequest = id
        runCatching {
            service.startActivity(Intent(service, DeepSeekScreenshotActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(DeepSeekScreenshotActivity.EXTRA_CAMERA_PERMISSION_ID, id))
        }.onFailure { DeepSeekCameraConsent.complete(id, false) }
    }

    internal fun useCapturedPhoto(bytes: ByteArray) {
        val state = _state.value
        if (state.cameraOpen && state.deepSeekOpen && (state.agentMode || appPrefs.other.cameraEnabled.getValue())) {
            if (state.agentMode) agent.attachCapturedPhoto(bytes) else deepSeek.attachCapturedPhoto(bytes)
            closeCamera()
        }
    }

    internal fun sendDeepSeek() {
        if (deepSeek.running || deepSeek.anotherChatRunning) return
        dispatcher.finishDraftComposition()
        deepSeek.send()
        if (deepSeek.running && _state.value.deepSeekTyping) toggleDeepSeekTyping()
    }

    internal fun pasteDeepSeek() {
        dispatcher.finishDraftComposition()
        val connection = if (_state.value.agentMode) agentConnection else deepSeek.connection
        connection.performContextMenuAction(android.R.id.paste)
    }

    internal fun screenshotDeepSeek() {
        val state = _state.value
        if (!state.deepSeekOpen || !service.canOpenDeepSeek || screenshotRequest != null) return
        if (state.agentMode) {
            if (!deepSeek.hasKey || !agent.canPickAttachment) return
        } else if (!deepSeek.canScreenshot) return
        val conversationId = (if (state.agentMode) agentUi.activeId else deepSeek.activeId) ?: return
        val editorPackage = service.activeEditorPackage ?: return
        dispatcher.finishDraftComposition()
        if (!state.agentMode) deepSeek.saveDraft()
        val id = DeepSeekScreenshot.begin { result ->
            screenshotRequest = null
            if (state.agentMode) agent.useScreenshot(conversationId, result)
            else deepSeek.useScreenshot(conversationId, result)
            screenshotReturnHost = editorPackage
            screenshotReturnAgent = state.agentMode
            cameraReturn = false
            screenshotReturnUntil = SystemClock.elapsedRealtime() + 10_000
            if (restoreDeepSeekAfterScreenshot()) service.requestShowSelf(InputMethodManager.SHOW_IMPLICIT)
        } ?: return
        screenshotRequest = id
        runCatching {
            if (!DeepSeekCaptureService.captureNext(id)) {
                service.startActivity(Intent(service, DeepSeekScreenshotActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(DeepSeekScreenshotActivity.EXTRA_CAPTURE_ID, id))
            }
            service.requestHideSelf(0)
        }.onFailure {
            DeepSeekScreenshot.complete(id, ScreenshotResult.Unavailable("无法打开系统截图授权"))
        }
    }

    internal fun restoreDeepSeekAfterScreenshot(): Boolean {
        val editorPackage = screenshotReturnHost ?: return false
        if (SystemClock.elapsedRealtime() > screenshotReturnUntil || service.activeEditorPackage != editorPackage) {
            screenshotReturnHost = null
            return false
        }
        if (!service.canOpenDeepSeek) return false
        screenshotReturnHost = null
        openDeepSeek()
        setAgentMode(screenshotReturnAgent)
        if (cameraReturn) openCamera()
        cameraReturn = false
        return true
    }

    internal fun closeDeepSeekCapture() {
        cameraPermissionRequest?.let { DeepSeekCameraConsent.cancel(it) }
        cameraPermissionRequest = null
        screenshotRequest?.let {
            DeepSeekScreenshot.cancel(it)
            DeepSeekCaptureService.cancelShot(it)
        }
        screenshotReturnHost = null
        screenshotRequest = null
    }

    internal fun disposeDeepSeek() {
        agentStop()
        agentScope.cancel()
        if (deepSeekDelegate.isInitialized()) deepSeek.close()
    }

    internal fun editDeepSeekDraft(value: TextFieldValue) {
        val state = _state.value
        if (!state.deepSeekOpen || !state.deepSeekTyping || state.deepSeekBrowsing) return
        val old = deepSeek.draft
        if (value.text == old.text && value.selection == old.selection) return
        if (old.composition != null) {
            service.finishComposingText()
            dispatcher.resetToIdleState()
        }
        deepSeek.connection.applyEditorChange(value)
    }

    internal fun copyDeepSeek(text: String) {
        copyPanelText("DeepSeek 回复", text)
    }

    private fun copyPanelText(label: String, text: String) {
        service.getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText(label, text))
    }

    internal fun copyCalculation(text: String) = copyPanelText("计算结果", text)

    internal fun insertCalculation(text: String): Boolean {
        if (_state.value.tool != KeyboardTool.CALCULATOR || !service.hasToolEditor()) return false
        dispatcher.finishDraftComposition()
        val inserted = service.commitToolResult(text)
        if (inserted) switchToInputKeyboard()
        return inserted
    }

    internal fun openDeepSeekSettings() {
        service.startActivity(Intent(service, DeepSeekKeyActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    internal fun insertDeepSeek(text: String) {
        if (service.insertDeepSeekAnswer(text)) closeDeepSeek()
    }

    fun bumpKeyboardRevision() {
        _keyboardRevision.value = _keyboardRevision.value + 1
    }

    /** 剪贴板/短语库内容变化：让面板重新分页加载 */
    fun bumpClipboardRevision() = update { it.copy(clipboardRevision = it.clipboardRevision + 1) }

    // ------------------------------------------------------------------
    // 候选
    // ------------------------------------------------------------------

    fun resetActiveCandidate() = update { it.copy(activeCandidate = 0) }

    fun setActiveCandidate(index: Int) = update { it.copy(activeCandidate = index.coerceAtLeast(0)) }

    fun activeCandidateId(): Int = _state.value.activeCandidate.let { if (it > 0) it - 1 else 0 }

    // ------------------------------------------------------------------
    // 键盘类型
    // ------------------------------------------------------------------

    val currentKeyboardType: KeyboardManager.KeyboardType?
        get() = KeyboardManager.instance.keyboardType.value

    /** 当前是否处于输入键盘，不依赖 View 容器 */
    val isInputKeyboard: Boolean
        get() = when (currentKeyboardType) {
            KeyboardManager.KeyboardType.T9,
            KeyboardManager.KeyboardType.T14,
            KeyboardManager.KeyboardType.QWERTY,
            KeyboardManager.KeyboardType.QWERTYABC,
            KeyboardManager.KeyboardType.NUMBER,
            KeyboardManager.KeyboardType.TEXTEDIT,
            KeyboardManager.KeyboardType.HANDWRITING,
            KeyboardManager.KeyboardType.STROKE -> true
            else -> false
        }

    private fun switchKeyboard(type: KeyboardManager.KeyboardType) {
        KeyboardManager.instance.switchKeyboard(type)
    }

    /**
     * 回到「输入键盘」（按当前输入模式重新计算类型）。
     *
     * 编辑（光标）键盘必须单独还原输入模式：它不像符号/剪贴板那样只是换 UI，
     * 而是把 mInputMode 改成了 TEXTEDIT，只调 switchKeyboard() 会原地打转。
     */
    fun switchToInputKeyboard() {
        if (_state.value.tool != KeyboardTool.NOTES) closeTool()
        if (!InputModeSwitcher.leaveTextEditMode()) {
            KeyboardManager.instance.switchKeyboard()
        }
        bumpKeyboardRevision()
    }

    internal fun openTool(tool: KeyboardTool) {
        if (_state.value.tool == tool) return
        closeTool()
        if (tool == KeyboardTool.NOTES) {
            closeVoice()
            stopAgentEditorTask()
            noteEnterAction = InputModeSwitcher.mToggleStates.imeAction
            noteOriginUsesNumbers = InputModeSwitcher.isNumberSkb
            val epoch = service.editorEpoch
            val previous = _state.value
            val connection = service.currentInputConnection
            val conversation = voiceConversation(previous)
            dispatcher.finishDraftComposition()
            notesOrigin = {
                val current = _state.value
                connection?.takeIf {
                    service.editorEpoch == epoch && service.isInputViewShown &&
                        service.currentInputConnection === it &&
                        current.browserEditor == previous.browserEditor &&
                        current.agentMode == previous.agentMode && voiceConversation(current) == conversation
                }
            }
            notesEditor.resume()
        }
        update { it.copy(tool = tool, toolExpanded = false) }
        applyRootPreferredHeight()
    }

    internal fun toggleToolHeight() {
        if (_state.value.tool == null) return
        update { it.copy(toolExpanded = !it.toolExpanded) }
        applyRootPreferredHeight()
    }

    internal fun closeTool() {
        val tool = _state.value.tool ?: return
        if (tool == KeyboardTool.NOTES) {
            editNoteField(null)
            notesEditor.flush()
            notesOrigin = null
            noteEnterAction?.let { InputModeSwitcher.mToggleStates.imeAction = it }
            noteEnterAction = null
            service.restoreHostEnterPolicy()
            if (noteOriginUsesNumbers && !InputModeSwitcher.isNumberSkb) {
                InputModeSwitcher.switchModeForUserKey(InputModeSwitcher.USER_KEYCODE_NUMBER)
            }
            noteOriginUsesNumbers = false
            service.resetAfterLocalPanel()
        }
        update { it.copy(tool = null, toolExpanded = false) }
        applyRootPreferredHeight()
    }

    internal fun exitNotes() {
        closeTool()
        switchToInputKeyboard()
    }

    internal fun editNoteField(field: NoteField?) {
        if (_state.value.tool != KeyboardTool.NOTES || notesEditor.field == field) return
        closeVoice()
        val previous = notesEditor.field
        if (previous != null) dispatcher.finishDraftComposition()
        notesEditor.edit(field)
        if (field != null) {
            service.useLocalEnterPolicy()
            InputModeSwitcher.mToggleStates.imeAction = if (field == NoteField.BODY) 0 else EditorInfo.IME_ACTION_DONE
            if (previous == null && noteOriginUsesNumbers && InputModeSwitcher.isNumberSkb) {
                InputModeSwitcher.switchModeForUserKey(InputModeSwitcher.USER_KEYCODE_RETURN)
            }
            switchToInputKeyboard()
        }
        applyRootPreferredHeight()
    }

    internal fun updateNoteField(connection: LocalDraftConnection, value: TextFieldValue) {
        if (notesEditor.connection !== connection) return
        val old = notesEditor.value
        if (value.text == old.text && value.selection == old.selection) return
        if (old.composition != null || RimeEngine.compositionText.isNotEmpty()) {
            connection.finishComposingText()
            dispatcher.resetToIdleState()
        }
        notesEditor.updateValue(connection, value)
    }

    internal fun saveCurrentNote() {
        editNoteField(null)
        if (notesEditor.flush() == null) showNoteMessage("笔记已保存")
    }

    internal fun insertNote() {
        editNoteField(null)
        val text = notesEditor.draft?.body?.takeIf(String::isNotBlank) ?: return
        val origin = notesOrigin
        exitNotes()
        if (origin?.invoke()?.commitText(text, 1) != true) showNoteMessage("原输入框已不可用")
    }

    internal fun openNoteFile(id: String? = null, markdown: Boolean = true) {
        runCatching { NoteFileActivity.open(service, id, markdown) }
            .onFailure { showNoteMessage("无法打开文件选择器") }
    }

    internal fun exportNote(markdown: Boolean) {
        editNoteField(null)
        notesEditor.export(markdown) { id, format ->
            if (_state.value.tool == KeyboardTool.NOTES) openNoteFile(id, format)
        }
    }

    internal fun saveNoteFromClipboard() {
        val text = service.getSystemService(ClipboardManager::class.java)
            ?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
        if (text.isNullOrBlank()) showNoteMessage("剪贴板没有文字")
        else saveNote(text, "剪贴板")
    }

    internal fun saveNote(text: String, category: String, markdown: Boolean = false) {
        if (text.isBlank()) return
        agentScope.launch {
            try {
                NotesStore.dao(service).save(Note(body = text, category = category, markdown = markdown))
                showNoteMessage("已保存为笔记")
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                showNoteMessage("无法保存笔记")
            }
        }
    }

    private fun showNoteMessage(text: String) =
        android.widget.Toast.makeText(service, text, android.widget.Toast.LENGTH_SHORT).show()

    internal fun openVoice() {
        if (finishTappedVoice()) return
        if (_state.value.voiceOpen && voice.busy) return
        if (keyboardType.value == KeyboardManager.KeyboardType.SETTINGS) switchToInputKeyboard()
        beginVoice(held = false)
    }

    internal fun closeVoice() {
        if (!_state.value.voiceOpen) return
        voiceTargetJob?.cancel()
        voiceTargetJob = null
        voiceTargetStillValid = null
        voiceChatCommit = null
        voiceHeld = false
        voice.cancel()
        update { it.copy(voiceOpen = false) }
    }

    internal fun finishTappedVoice(): Boolean {
        if (!_state.value.voiceOpen || voiceHeld || !voice.listening) return false
        voice.stop()
        return true
    }

    internal fun beginHeldVoice(): Boolean =
        appPrefs.voice.enabled.getValue() && beginVoice(held = true)

    internal fun endHeldVoice(cancelled: Boolean) {
        if (!voiceHeld) return
        voiceHeld = false
        if (cancelled) closeVoice() else voice.stop()
    }

    internal fun sendHeldVoiceToChat(toAgent: Boolean) {
        if (!voiceHeld) return
        voiceHeld = false
        val epoch = service.editorEpoch
        val name = if (toAgent) "Agent" else "DS"
        fun notify(text: String) = Toast.makeText(service, text, Toast.LENGTH_SHORT).show()
        if (!voice.listening || voiceTargetStillValid?.invoke() != true || !service.agentEditorValid(epoch)) {
            closeVoice()
            notify("当前输入框无法发送语音给 $name")
            return
        }
        val conversation = if (toAgent) agentUi.activeId else {
            deepSeek.open()
            deepSeek.activeId
        }
        if (conversation == null) {
            closeVoice()
            notify("当前没有可用的 $name 对话")
            return
        }
        voiceChatCommit = { words ->
            val sent = service.agentEditorValid(epoch) && if (toAgent) {
                sendVoiceToAgent(conversation, words.trim(), epoch)
            } else deepSeek.sendVoice(conversation, words.trim())
            notify(if (sent) "正在发送到 $name" else "语音未发送，当前 $name 对话暂不可用")
        }
        voice.stop()
    }

    private fun sendVoiceToAgent(conversation: String, text: String, epoch: Int): Boolean {
        if (text.isBlank() || !service.canOpenDeepSeek || agentUi.activeId != conversation ||
            !agent.canPickAttachment || PhoneAgent.state.value.running) return false
        // Detach the completed recording from its original keyboard before opening the chat panel.
        closeVoice()
        openDeepSeek()
        setAgentMode(true)
        dispatcher.finishDraftComposition()
        if (!agent.submitVoice(conversation, text) { canRunAgentInEditor(conversation, epoch) }) return false
        if (_state.value.agentTyping) toggleAgentTyping()
        return true
    }

    private fun voiceConversation(state: ImeUiState): String? =
        if (!state.deepSeekOpen) null else if (state.agentMode) agentUi.activeId else deepSeek.activeId

    private fun beginVoice(held: Boolean): Boolean {
        val prefs = appPrefs.voice
        val session = _state.value
        if (session.voiceOpen && voice.busy) return false
        val connection = service.currentInputConnection
        val epoch = service.editorEpoch
        val chatId = voiceConversation(session)
        val problem = when {
            !prefs.enabled.getValue() -> "请先在权限管理开启豆包语音输入"
            !service.isInputViewShown || connection == null || (session.deepSeekOpen && chatId == null) ->
                "当前没有可用的输入框"
            else -> voice.startProblem()
        }
        if (problem != null) {
            update { it.copy(voiceOpen = true) }
            voice.showProblem(problem)
            return false
        }

        fun validTarget(): Boolean {
            val current = _state.value
            return current.voiceOpen && prefs.enabled.getValue() && service.isInputViewShown &&
                epoch == service.editorEpoch &&
                service.currentInputConnection === connection && current.deepSeekOpen == session.deepSeekOpen &&
                current.agentMode == session.agentMode && current.browserOpen == session.browserOpen &&
                current.browserEditor == session.browserEditor && current.addPhrases == session.addPhrases &&
                current.phraseEditingQuickCode == session.phraseEditingQuickCode &&
                current.phraseExtra === session.phraseExtra && current.tool == session.tool &&
                voiceConversation(current) == chatId
        }
        voiceHeld = held
        update { it.copy(voiceOpen = true) }
        voiceTargetStillValid = ::validTarget
        voice.begin(commit = { words ->
            val sendToChat = voiceChatCommit
            if (!validTarget()) false
            else if (sendToChat != null) {
                sendToChat(words)
                true
            }
            else {
                dispatcher.finishDraftComposition()
                if (!validTarget()) false
                else if (session.addPhrases) { dispatcher.commitText(words); true }
                else connection?.commitText(words, 1) == true
            }
        }, onFinished = ::closeVoice)
        voiceTargetJob?.cancel()
        voiceTargetJob = agentScope.launch {
            snapshotFlow { voiceConversation(_state.value) }.collect {
                if (!validTarget()) closeVoice()
            }
        }
        return true
    }

    internal fun returnFromToolToMenu() {
        closeTool()
        update { it.copy(settingsPage = SettingsPage.Menu) }
        switchKeyboard(KeyboardManager.KeyboardType.SETTINGS)
    }

    /** 关闭当前面板（符号/剪贴板/功能宫格/编辑键盘）回到输入键盘：候选栏右侧「×」 */
    fun closePanel() {
        // 关面板等于放弃这次清空：确认层不能留到下次打开面板时又冒出来
        if (_state.value.clearClipboardConfirm) {
            update { it.copy(clearClipboardConfirm = false) }
        }
        switchToInputKeyboard()
    }

    /**
     * 打开 SETTINGS 容器的某一页；已经停在同一页时再次触发 = 收回输入键盘。
     *
     * 工具栏上的功能键是「开关」而不是「单向入口」：用户点开后再点同一个键应当回到
     * 输入界面，否则只能靠左上的返回箭头退出。符号面板 / 剪贴板面板的
     * [openSymbolPanel] / [openClipboardPanel] 用的是同一套规则。
     */
    fun openSettingsPage(page: SettingsPage) {
        val samePage = currentKeyboardType == KeyboardManager.KeyboardType.SETTINGS &&
                _state.value.settingsPage == page
        if (samePage) {
            switchToInputKeyboard()
        } else {
            update { it.copy(settingsPage = page) }
            KeyboardManager.instance.switchKeyboard(KeyboardManager.KeyboardType.SETTINGS)
        }
    }

    // ------------------------------------------------------------------
    // 符号面板
    // ------------------------------------------------------------------

    fun openSymbolPanel(mode: SymbolMode) {
        val samePanel = currentKeyboardType == KeyboardManager.KeyboardType.SYMBOL && _state.value.symbolMode == mode
        if (samePanel) {
            switchToInputKeyboard()
        } else {
            update { it.copy(symbolMode = mode, symbolPage = 0) }
            switchKeyboard(KeyboardManager.KeyboardType.SYMBOL)
        }
    }

    fun setSymbolPage(page: Int) = update { it.copy(symbolPage = page) }

    // ------------------------------------------------------------------
    // 剪贴板 / 短语
    // ------------------------------------------------------------------

    fun openClipboardPanel(mode: KeyboardMenuMode) {
        val samePanel = currentKeyboardType == KeyboardManager.KeyboardType.ClipBoard && _state.value.clipboardMode == mode
        if (samePanel) {
            switchToInputKeyboard()
        } else {
            // 换面板时两个临时状态都作废：锁定只对「这一次打开的面板」有效，
            // 未确认的清空请求也不该跟着带到下一次
            update { it.copy(clipboardMode = mode, clipboardLocked = false, clearClipboardConfirm = false) }
            switchKeyboard(KeyboardManager.KeyboardType.ClipBoard)
        }
    }

    /** 工具栏锁头：锁定后选词上屏不切回输入键盘，方便连续上屏多条 */
    fun toggleClipboardLock() = update { it.copy(clipboardLocked = !it.clipboardLocked) }

    /**
     * 点击当时的锁定状态。
     *
     * 上屏的点击回调可能持有旧一帧的 [ImeUiState]，所以这里现读；界面上的高亮请读 `uiState.clipboardLocked`。
     */
    val isClipboardLocked: Boolean get() = _state.value.clipboardLocked

    /** 工具栏垃圾桶：先弹二次确认，确认后才真正清空 */
    fun requestClearClipboard() = update { it.copy(clearClipboardConfirm = true) }

    fun dismissClearClipboardConfirm() = update { it.copy(clearClipboardConfirm = false) }

    /** 确认清空：删掉全部剪贴板历史（含置顶），并让面板重新分页加载 */
    fun clearClipboardHistory() {
        runCatching { ImeDatabase.instance.clipboardDao().deleteAll() }
        // 历史已经空表：到期边界一个都不剩，让定时器按当前设置重排（内部会取消旧 Job）
        runCatching { ClipboardExpiry.refresh() }
        update {
            it.copy(
                clearClipboardConfirm = false,
                clipboardRevision = it.clipboardRevision + 1,
            )
        }
    }

    // ------------------------------------------------------------------
    // 菜单动作
    // ------------------------------------------------------------------

    fun onMenuAction(mode: KeyboardMenuMode) {
        when (mode) {
            KeyboardMenuMode.Emojicon, KeyboardMenuMode.Emoticon -> {
                openSymbolPanel(if (mode == KeyboardMenuMode.Emoticon) SymbolMode.Emoticon else SymbolMode.Emojicon)
            }

            KeyboardMenuMode.SwitchKeyboard -> openSettingsPage(SettingsPage.SelectInputMode)

            // 编辑键盘同样是开关：已展开时再点收回
            KeyboardMenuMode.KeyboardHeight -> toggleKeyboardEditor()

            KeyboardMenuMode.DarkTheme -> {
                val theme = if (ThemeManager.activeTheme.isDark) ThemePreset.PixelLight else ThemePreset.PixelDark
                ThemeManager.setNormalModeTheme(theme)
                KeyboardManager.instance.clearKeyboard()
                switchToInputKeyboard()
            }

            KeyboardMenuMode.JianFan -> {
                val chineseFanTi = appPrefs.input.chineseFanTi.getValue()
                appPrefs.input.chineseFanTi.setValue(!chineseFanTi)
                InputDispatcher.nativeUpdateImeOption()
                switchToInputKeyboard()
            }

            KeyboardMenuMode.LockEnglish -> {
                val locked = appPrefs.keyboardSetting.keyboardLockEnglish.getValue()
                appPrefs.keyboardSetting.keyboardLockEnglish.setValue(!locked)
                switchToInputKeyboard()
            }

            KeyboardMenuMode.SymbolShow -> {
                val symbol = appPrefs.keyboardSetting.keyboardSymbol.getValue()
                appPrefs.keyboardSetting.keyboardSymbol.setValue(!symbol)
                KeyboardManager.instance.clearKeyboard()
                switchToInputKeyboard()
            }

            KeyboardMenuMode.EmojiInput -> {
                val emojiInput = appPrefs.input.emojiInput.getValue()
                appPrefs.input.emojiInput.setValue(!emojiInput)
                InputDispatcher.nativeUpdateImeOption()
                switchToInputKeyboard()
            }

            KeyboardMenuMode.Handwriting -> AppUtil.launchSettingsToHandwriting(Launcher.instance.context)

            KeyboardMenuMode.Settings -> AppUtil.launchSettings(Launcher.instance.context)

            KeyboardMenuMode.OneHanded -> {
                val switch = appPrefs.keyboardSetting.oneHandedModSwitch
                switch.setValue(!switch.getValue())
                refreshEnvironment()
                update {
                    it.copy(
                        oneHandedLeft = appPrefs.keyboardSetting.oneHandedMod.getValue() ==
                                com.whale.ime.preference.model.KeyboardOneHandedMod.LEFT
                    )
                }
            }

            KeyboardMenuMode.FlowerTypeface -> {
                textStyle =
                    if (textStyle == TextStyleMode.Disabled) TextStyleMode.Mars
                    else TextStyleMode.Disabled
                switchToInputKeyboard()
            }

            KeyboardMenuMode.FloatKeyboard -> {
                Environment.instance.keyboardModeFloat = !Environment.instance.keyboardModeFloat
                refreshEnvironment()
                // 窗口高度随悬浮/非悬浮完全不同（全屏 vs skbAreaHeight），必须重设
                applyRootPreferredHeight()
            }

            KeyboardMenuMode.ClipBoard, KeyboardMenuMode.Phrases -> openClipboardPanel(mode)

            // 只在剪贴板列表态出现：清空的是剪贴板历史，不是常用语
            KeyboardMenuMode.ClearClipBoard -> requestClearClipboard()

            KeyboardMenuMode.Custom -> openSettingsPage(SettingsPage.Customize)

            KeyboardMenuMode.Voice -> openVoice()

            KeyboardMenuMode.Notes -> openTool(KeyboardTool.NOTES)

            KeyboardMenuMode.CloseSKB -> if (!dismissLocalPanelKeyboard()) service.requestHideSelf(0)

            KeyboardMenuMode.SettingsMenu -> {
                if (isInputKeyboard) {
                    update { it.copy(settingsPage = SettingsPage.Menu) }
                    switchKeyboard(KeyboardManager.KeyboardType.SETTINGS)
                } else {
                    switchToInputKeyboard()
                }
            }

            // 展开全屏候选同样是开关：已经展开时再点收回输入键盘。
            // （候选栏右侧箭头在候选态有自己的分支，不会走到这里）
            KeyboardMenuMode.CandidatesMore -> if (currentKeyboardType == KeyboardManager.KeyboardType.CANDIDATES) {
                switchToInputKeyboard()
            } else {
                switchKeyboard(KeyboardManager.KeyboardType.CANDIDATES)
            }

            KeyboardMenuMode.LockClipBoard -> toggleClipboardLock()

            KeyboardMenuMode.TextEdit -> InputModeSwitcher.switchModeForUserKey(
                if (InputModeSwitcher.isTextEditSkb) InputModeSwitcher.USER_KEYCODE_RETURN
                else InputModeSwitcher.USER_KEYCODE_TEXTEDIT
            )

            KeyboardMenuMode.AddPhrases -> startAddPhrases(extra = null)

            else -> {}
        }
    }

    /** 进入添加短语流程 */
    fun startAddPhrases(extra: Phrase?) {
        update {
            val content = extra?.content ?: ""
            val code = extra?.qwerty ?: ""
            it.copy(
                addPhrases = true,
                phraseContent = content,
                phraseQuickCode = code,
                // 打开编辑栏时光标默认在末尾（继续追加），点按正文/快捷码可以再挪
                phraseContentCursor = content.length,
                phraseQuickCodeCursor = code.length,
                phraseEditingQuickCode = false,
                phraseExtra = extra,
                phraseErrorMessage = null,
            )
        }
        if (extra != null) {
            ImeDatabase.instance.phraseDao().deleteByContent(extra.content)
            // 编辑中的旧行已经删掉，候选索引不能还留着它
            PhraseQuickCodeManager.reload()
        }
        KeyboardManager.instance.switchKeyboard(InputModeSwitcher.skbImeLayout)
    }

    fun clearPhraseContent() = update {
        it.copy(
            phraseContent = "",
            phraseQuickCode = "",
            phraseContentCursor = 0,
            phraseQuickCodeCursor = 0,
        )
    }

    /**
     * 切换正在编辑的字段；光标挪到该字段末尾。
     *
     * 点按具体的字由 [setPhraseCursor] 处理（会把编辑点落在点到的位置）。
     */
    fun setPhraseEditingQuickCode(editing: Boolean) = update {
        if (editing) it.copy(
            phraseEditingQuickCode = true,
            phraseQuickCodeCursor = it.phraseQuickCode.length,
        ) else it.copy(
            phraseEditingQuickCode = false,
            phraseContentCursor = it.phraseContent.length,
        )
    }

    /** 点按常用语正文 / 快捷码：切换编辑字段并把编辑点移到 [index] */
    fun setPhraseCursor(index: Int, quickCode: Boolean) = update {
        if (quickCode) {
            it.copy(
                phraseEditingQuickCode = true,
                phraseQuickCodeCursor = index.coerceIn(0, it.phraseQuickCode.length),
            )
        } else {
            it.copy(
                phraseEditingQuickCode = false,
                phraseContentCursor = index.coerceIn(0, it.phraseContent.length),
            )
        }
    }

    /** 短语编辑框收到一个字符/按键 */
    fun editPhrase(keyCode: Int) {
        when (keyCode) {
            android.view.KeyEvent.KEYCODE_DEL -> {
                update {
                    if (it.phraseEditingQuickCode) {
                        val pos = it.phraseQuickCodeCursor.coerceIn(0, it.phraseQuickCode.length)
                        if (pos == 0) it
                        else it.copy(
                            phraseQuickCode = it.phraseQuickCode.removeRange(pos - 1, pos),
                            phraseQuickCodeCursor = pos - 1,
                        )
                    } else {
                        val pos = it.phraseContentCursor.coerceIn(0, it.phraseContent.length)
                        if (pos == 0) it
                        else it.copy(
                            phraseContent = it.phraseContent.removeRange(pos - 1, pos),
                            phraseContentCursor = pos - 1,
                        )
                    }
                }
            }
            android.view.KeyEvent.KEYCODE_ENTER -> finishAddPhrases()
            else -> {
                val ch = android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, keyCode).unicodeChar.toChar()
                if (ch != Char.MIN_VALUE) appendPhraseText(ch.toString())
            }
        }
    }

    /** 在编辑点处插入文本（不是简单追加：点了正文中间就插在中间） */
    fun appendPhraseText(text: String) {
        update {
            if (it.phraseEditingQuickCode) {
                if (it.phraseQuickCode.length >= MAX_PHRASE_QUICK_CODE_LENGTH) it
                else {
                    val pos = it.phraseQuickCodeCursor.coerceIn(0, it.phraseQuickCode.length)
                    it.copy(
                        phraseQuickCode = it.phraseQuickCode.substring(0, pos) + text +
                                it.phraseQuickCode.substring(pos),
                        phraseQuickCodeCursor = pos + text.length,
                    )
                }
            } else {
                val pos = it.phraseContentCursor.coerceIn(0, it.phraseContent.length)
                it.copy(
                    phraseContent = it.phraseContent.substring(0, pos) + text +
                            it.phraseContent.substring(pos),
                    phraseContentCursor = pos + text.length,
                )
            }
        }
        updateQuickCodeFromContent()
    }

    /** 内容变化时按前 4 个字重算拼音首字母 */
    private fun updateQuickCodeFromContent() {
        val state = _state.value
        if (state.phraseEditingQuickCode) return
        val head = runCatching {
            PinyinHelper.getPinYinHeadChar(state.phraseContent.take(4))
        }.getOrDefault("")
        if (head.isNotBlank()) {
            // 自动改写后光标跟到末尾，否则下一次手动编辑快捷码会落在旧位置
            update { it.copy(phraseQuickCode = head, phraseQuickCodeCursor = head.length) }
        }
    }

    /** 提交短语 */
    fun finishAddPhrases() {
        val s = _state.value
        val content = s.phraseContent
        if (content.isNotBlank()) {
            val head = s.phraseQuickCode
            val t9 = head.map { T9PinYinUtils.pinyin2T9Key(it) }.joinToString("")
            ImeDatabase.instance.phraseDao().insert(Phrase(content = content, t9 = t9, qwerty = head))
        }
        // 新增/改写的快捷码立即对候选生效
        PhraseQuickCodeManager.reload()
        update {
            it.copy(
                addPhrases = false,
                phraseExtra = null,
                phraseContent = "",
                phraseQuickCode = "",
                phraseContentCursor = 0,
                phraseQuickCodeCursor = 0,
            )
        }
        KeyboardManager.instance.switchKeyboard(InputModeSwitcher.skbImeLayout)
    }

    fun cancelAddPhrases() {
        update { it.copy(addPhrases = false, phraseExtra = null) }
        KeyboardManager.instance.switchKeyboard(InputModeSwitcher.skbImeLayout)
    }

    // ------------------------------------------------------------------
    // 输入方式选择
    // ------------------------------------------------------------------

    fun selectInputMode(mode: KeyboardMenuMode) {
        val value = when (mode) {
            KeyboardMenuMode.Pinyin26Jian -> InputModeSwitcher.MASK_SKB_LAYOUT_QWERTY_PINYIN to
                    SchemaIds.SCHEMA_ZH_QWERTY

            KeyboardMenuMode.PinyinHandWriting -> {
                // 16KB 页设备上手写库不可用，入口已过滤，这里再兜一层
                if (!com.whale.ime.engine.HWEngine.isAvailable) return
                InputModeSwitcher.MASK_SKB_LAYOUT_HANDWRITING to SchemaIds.SCHEMA_ZH_HANDWRITING
            }

            KeyboardMenuMode.PinyinStroke -> InputModeSwitcher.MASK_SKB_LAYOUT_STROKE to
                    SchemaIds.SCHEMA_ZH_STROKE

            KeyboardMenuMode.Pinyin14Jian -> InputModeSwitcher.MASK_SKB_LAYOUT_T14_PINYIN to
                    SchemaIds.SCHEMA_ZH_T14

            KeyboardMenuMode.Pinyin26Double -> InputModeSwitcher.MASK_SKB_LAYOUT_QWERTY_PINYIN to
                    (SchemaIds.SCHEMA_ZH_DOUBLE_FLYPY + appPrefs.input.doublePYSchemaMode.getValue())

            else -> InputModeSwitcher.MASK_SKB_LAYOUT_T9_PINYIN to SchemaIds.SCHEMA_ZH_T9
        }
        InputModeSwitcher.switchModeForSetting(value)
        dispatcher.resetToIdleState()
        bumpKeyboardRevision()
    }

    // ------------------------------------------------------------------
    // 环境尺寸
    // ------------------------------------------------------------------

    /** 键盘尺寸相关设置变化后统一刷新 */
    fun refreshEnvironment() {
        Environment.instance.initData()
        KeyboardBuilder.instance.clearKeyboardMap()
        KeyboardManager.instance.clearKeyboard()
        switchToInputKeyboard()
        bumpKeyboardRevision()
    }

    // ------------------------------------------------------------------
    // 编辑键盘
    // ------------------------------------------------------------------

    fun toggleKeyboardEditor() {
        if (_state.value.keyboardEditorVisible) {
            closeKeyboardEditor()
        } else {
            switchToInputKeyboard()
            update { it.copy(keyboardEditorVisible = true, keyboardEditorDraft = null) }
        }
    }

    fun closeKeyboardEditor() =
        update { it.copy(keyboardEditorVisible = false, keyboardEditorDraft = null) }

    /** 拖动中更新预览轮廓（不重建键盘） */
    fun setKeyboardEditorDraft(draft: KeyboardEditorDraft?) =
        update { it.copy(keyboardEditorDraft = draft) }

    /** 松手：把预览值落成偏好并重建键盘 */
    fun commitKeyboardEditorDraft() {
        val draft = _state.value.keyboardEditorDraft ?: return
        setKeyboardEditorDraft(null)
        applyKeyboardSize(heightRatio = draft.heightRatio, bottomGapDp = draft.bottomGapDp)
    }

    /**
     * 应用键盘尺寸改动并重建。
     *
     * 除重建键盘缓存外，还必须重设 IME 窗口高度：窗口高度不变时只有键帽字号跟着
     * [Environment.skbHeight] 变，看起来像「调字体」而不是「调键盘大小」。
     */
    fun applyKeyboardSize(heightRatio: Float? = null, bottomGapDp: Int? = null) {
        val env = Environment.instance
        heightRatio?.let { env.keyBoardHeightRatio = it }
        bottomGapDp?.let { appPrefs.keyboardSetting.keyboardBottomGap.setValue(it) }
        env.initData()
        KeyboardBuilder.instance.clearKeyboardMap()
        KeyboardManager.instance.clearKeyboard()
        applyRootPreferredHeight()
        bumpKeyboardRevision()
    }

    /** 恢复键盘高度与底部留白的默认值 */
    fun resetKeyboardSize() {
        val env = Environment.instance
        val ratioDefault = if (env.isLandscape) {
            appPrefs.internal.keyboardHeightRatioLandscape.defaultValue
        } else {
            appPrefs.keyboardSetting.keyboardHeightRatio.defaultValue
        }
        applyKeyboardSize(
            heightRatio = ratioDefault,
            bottomGapDp = appPrefs.keyboardSetting.keyboardBottomGap.defaultValue,
        )
    }

    /** 键盘高度比例变化后同步窗口高度 */
    fun applyRootPreferredHeight() = service.applyRootPreferredHeight()

    /** 悬浮键盘位置变化后强制重算 insets */
    fun refreshInsets() = service.refreshInsets()

    fun keyLabelOf(key: SoftKey): String = key.keyLabel

    val string: (Int) -> String = { service.getString(it) }

    companion object {
        const val EMPTY_TEXT_HINT = R.string.add_phrases_input_hint

        /** 快捷码输入上限：编辑栏只有一行，再长就显示不下了（正常只有 4 个首字母） */
        const val MAX_PHRASE_QUICK_CODE_LENGTH = 16
    }
}
