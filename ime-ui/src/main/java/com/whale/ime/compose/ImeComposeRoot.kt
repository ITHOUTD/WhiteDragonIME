package com.whale.ime.compose

import android.content.Context
import android.graphics.Insets
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.AbstractComposeView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.savedstate.SavedStateRegistryOwner
// 这三个 owner 在 lifecycle 2.8+ / savedstate 1.3+ 起只以 View 扩展函数的形式提供
// （ViewTreeXxxOwner 类已不再是可在 Kotlin 中 import 的声明），必须按扩展函数调用。
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.whale.ime.preference.AppPrefs
import com.whale.ime.preference.Other
import com.whale.ime.compose.tools.toolPanelHeight
import com.whale.ime.compose.tools.KeyboardTool
import com.whale.ime.ui.service.ImeService
import com.whale.ime.keyboard.metrics.Environment
import com.whale.ime.diagnostics.InputPerformance
import com.whale.ime.diagnostics.InputPerformance.Stage
import com.whale.ime.ui.deepseek.DeepSeekPanelHeight
import kotlin.math.max

/**
 * IME 的 Compose 根视图。
 *
 * `InputMethodService` 只要求 `onCreateInputView()` 返回一个 `View`，
 * 所以这里用 [AbstractComposeView] 作为接缝。三个 ViewTree owner 缺一不可：
 * - `ViewTreeLifecycleOwner`：Recomposer 靠它自动解析并启停；缺失即无内容/崩溃
 * - `ViewTreeViewModelStoreOwner`：缺失时 `viewModel()` 抛异常
 * - `ViewTreeSavedStateRegistryOwner`：缺失时 `rememberSaveable` 抛异常
 *
 * Recomposer 不需要手工创建：视图 attach 到 IME 自有窗口后，
 * `WindowRecomposerFactory.LifecycleAware` 会依据上面的 owner 自行创建。
 */
class ImeComposeRoot @JvmOverloads constructor(
    context: Context,
    private val service: ImeService,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : AbstractComposeView(context, attrs, defStyleAttr) {

    val imeLifecycleOwner = ImeLifecycleOwner()

    /**
     * 与 [HardwareCandidateView] 共用：同一 IME 窗口只应有一个 ViewModelStore。
     *
     * 对外可见是刻意的——候选栏复用同一套 owner，避免为同一个窗口建两份
     * `SavedStateRegistry`（那会让 ON_STOP/ON_DESTROY 被重复派发）。
     */
    val viewModelStoreOwner = object : ViewModelStoreOwner {
        override val viewModelStore = ViewModelStore()
    }

    val savedStateRegistryOwner = SavedStateRegistryOwnerImpl(imeLifecycleOwner)

    /** 输入派发 + UI 状态；整个服务生命周期内只有一个 */
    val controller = ImeController(service)
    private var endingVoiceTap = false
    private var dispatchedInsets: WindowInsets? = null
    private val decorPosition = IntArray(2)

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (InputPerformance.enabled && !controller.state.value.let {
                it.tool != null || it.deepSeekOpen || it.browserOpen
            }) {
            val stage = when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> Stage.TOUCH_DOWN_AGE
                MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> Stage.TOUCH_UP_AGE
                else -> null
            }
            if (stage != null) {
                InputPerformance.record(stage, (SystemClock.uptimeMillis() - event.eventTime) * 1_000_000L)
                return InputPerformance.measure(Stage.TOUCH_DISPATCH) { dispatchImeTouch(event) }
            }
        }
        return dispatchImeTouch(event)
    }

    private fun dispatchImeTouch(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> endingVoiceTap = controller.finishTappedVoice()
            MotionEvent.ACTION_CANCEL -> controller.endHeldVoice(cancelled = true)
        }
        if (endingVoiceTap) {
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                endingVoiceTap = false
            }
            return true
        }
        return super.dispatchTouchEvent(event)
    }

    init {
        setViewTreeLifecycleOwner(imeLifecycleOwner)
        setViewTreeViewModelStoreOwner(viewModelStoreOwner)
        setViewTreeSavedStateRegistryOwner(savedStateRegistryOwner)
        // 记录 IME 窗口实测高度：悬浮拖拽的边界钳位以真实窗口为准，不能假设全屏
        addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
            updateContentInsets()
            updateContentSize(right - left, bottom - top)
        }
    }

    /**
     * 把三个 ViewTree owner 挂到 IME 窗口的根视图上。
     *
     * Compose 的 `windowRecomposer` 先用 `contentChild` 定位内容子视图，再用
     * `findViewTreeLifecycleOwner()` 从它**向上**遍历。IME 窗口布局
     * （input_method.xml）里 `android.R.id.content` 的直接子级是
     * `com.android.internal.R.id.parentPanel` 那个 LinearLayout，向上直到 DecorView
     * 都没有 owner —— 只在 [init] 里挂在自己身上（子孙节点）是无效的。
     *
     * 必须在 `super.onAttachedToWindow()` 之前：后者会触发
     * `ensureCompositionCreated()` → `windowRecomposer`。
     */
    override fun onAttachedToWindow() {
        service.window?.window?.let { window ->
            WindowCompat.setDecorFitsSystemWindows(window, false)
            // Let WindowManager anchor the IME frame above the physical navigation bar.
            // The root only pads the remaining sources, including an IME-owned caption bar.
            val attributes = window.attributes
            val sides = attributes.fitInsetsSides or WindowInsets.Side.BOTTOM
            if (attributes.fitInsetsSides != sides) {
                attributes.setFitInsetsSides(sides)
                window.attributes = attributes
            }
        }
        installImeViewTreeOwners(
            view = this,
            lifecycleOwner = imeLifecycleOwner,
            viewModelStoreOwner = viewModelStoreOwner,
            savedStateRegistryOwner = savedStateRegistryOwner,
        )
        super.onAttachedToWindow()
        ViewCompat.requestApplyInsets(this)
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        dispatchedInsets = insets
        updateContentInsets()
        // Descendants must not apply any of the sources handled by the window and the root.
        val consumed = insets.imeContentInsets()
        return super.onApplyWindowInsets(insets.inset(consumed.left, 0, consumed.right, consumed.bottom))
    }

    private fun updateContentInsets() {
        val source = dispatchedInsets ?: return
        val safe = source.imeContentInsets(fittedWindowInsets())
        if (paddingLeft != safe.left || paddingRight != safe.right || paddingBottom != safe.bottom) {
            setPadding(safe.left, 0, safe.right, safe.bottom)
            updateContentSize(width, height)
            applyPreferredHeight()
        }
    }

    private fun fittedWindowInsets(): Insets {
        val window = service.window?.window ?: return Insets.NONE
        val decor = window.decorView
        if (!decor.isLaidOut || decor.width <= 0 || decor.height <= 0) return Insets.NONE
        val display = window.windowManager.currentWindowMetrics.bounds
        decor.getLocationOnScreen(decorPosition)
        return Insets.of(
            (decorPosition[0] - display.left).coerceAtLeast(0),
            0,
            (display.right - decorPosition[0] - decor.width).coerceAtLeast(0),
            (display.bottom - decorPosition[1] - decor.height).coerceAtLeast(0),
        )
    }

    private fun updateContentSize(width: Int, height: Int) {
        controller.floatWindowWidth = (width - paddingLeft - paddingRight).coerceAtLeast(0)
        controller.floatWindowHeight = (height - paddingBottom).coerceAtLeast(0)
    }

    internal fun insetsReport(): String {
        val origin = IntArray(2).also(::getLocationOnScreen)
        val system = rootWindowInsets
        return buildString {
            appendLine("rootScreen=${origin[0]},${origin[1]},$width,$height")
            appendLine("contentPadding=$paddingLeft,$paddingTop,$paddingRight,$paddingBottom")
            appendLine("windowFitting=${fittedWindowInsets()}")
            appendLine("contentScreen=${origin[0] + paddingLeft},${origin[1] + paddingTop}," +
                "${origin[0] + width - paddingRight},${origin[1] + height - paddingBottom}")
            appendLine("touchWindow=${getKeyboardRect().joinToString(",")}")
            if (system != null) {
                appendLine("navigation=${system.getInsets(WindowInsets.Type.navigationBars())}")
                appendLine("stableNavigation=${system.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars())}")
                appendLine("caption=${system.getInsets(WindowInsets.Type.captionBar())}")
                appendLine("mandatoryGestures=${system.getInsets(WindowInsets.Type.mandatorySystemGestures())}")
            }
            val state = controller.state.value
            appendLine("panel=${state.tool?.name ?: when {
                state.browserOpen -> "BROWSER"
                state.deepSeekOpen && state.agentMode -> "AGENT"
                state.deepSeekOpen -> "AI"
                else -> "KEYBOARD"
            }}, expanded=${state.toolExpanded}, keyboard=${controller.keyboardType.value}")
        }
    }

    /**
     * 按当前 [Environment] 尺寸重设视图高度。insets / 旋屏 / 比例调整后
     * `skbAreaHeight` 变化时都要走一次，否则窗口还挂着原高度。
     */
    fun applyPreferredHeight() {
        service.reserveHardwareCandidateSpace(!isNearFullPanel())
        layoutParams?.let { lp ->
            val target = preferredKeyboardHeight()
            if (target > 0 && lp.height != target) {
                lp.height = target
                layoutParams = lp
            }
        }
    }

    /**
     * 保证 attach 即建组合。
     *
     * 该属性在 `AbstractComposeView` 里是 **只读的 protected val**，只能覆写不能赋值；
     * 其默认值随 Compose 版本变化（`ComposeView` 为 true，`AbstractComposeView` 为 false），
     * 显式覆写可避免不同版本行为差异导致的「attach 后一直不出内容」。
     */
    override val shouldCreateCompositionOnAttachedToWindow: Boolean
        get() = true

    @Composable
    override fun Content() {
        CompositionLocalProvider(
            LocalLifecycleOwner provides imeLifecycleOwner,
            LocalImeController provides controller,
        ) {
            ImeApp()
        }
    }

    /**
     * 供 `ImeService.setInputView` 使用的期望高度（像素）。
     *
     * Compose 根没有子 View 参与测量，若不显式指定高度就会被设成 `MATCH_PARENT`
     * 从而把整个 IME 窗口撑满，进而让 `onComputeInsets` 报出错误的键盘区域。
     *
     * 悬浮模式必须占满整个可用区域（键盘由内部 padding 定位、也要能拖到屏幕上半部），
     * 系统安全区只在 IME 根布局加入一次，各面板只计算自己的内容高度。
     */
    fun preferredKeyboardHeight(): Int = preferredContentHeight() + paddingBottom

    internal fun preferredContentHeight(): Int {
        val env = Environment.instance
        val available = (env.mScreenHeight - paddingBottom).coerceAtLeast(1)
        val state = controller.state.value
        state.tool?.let {
            val density = resources.displayMetrics.density
            val panel = if (state.toolExpanded && it == KeyboardTool.TOPOLOGY_CUBE) available * 4 / 5
                else if (state.toolExpanded) available * 3 / 4
                else toolPanelHeight(available, density, env.isLandscape, it)
            if (it != KeyboardTool.NOTES || controller.notesEditor.field == null) return panel
            val keyboard = env.inputAreaHeight + env.keyboardBottomGapPx
            val noteControls = ((if (env.isLandscape) 170 else 214) * density).toInt()
            return maxOf(panel, keyboard + noteControls).coerceAtMost(available)
        }
        if (state.browserOpen) {
            val prefs = AppPrefs.getInstance().other
            if (prefs.browserNearFull.getValue()) return nearFullPanelHeight(available)
            val keyboard = if (state.browserEditor != BrowserEditor.NONE) env.inputAreaHeight else 0
            val minimum = (156 * resources.displayMetrics.density).toInt()
            // 高度取用户设置的百分比（默认 75%，与改造前的 3/4 屏一致）；
            // 键盘弹出时仍以「键盘 + 最小网页区」为下限，避免键盘把网页完全顶掉。
            val percent = prefs.browserHeightPercent.getValue().coerceIn(
                Other.BROWSER_HEIGHT_MIN_PERCENT, Other.BROWSER_HEIGHT_MAX_PERCENT,
            )
            val nominal = (available * percent / 100f).toInt()
            return maxOf(nominal, keyboard + minimum).coerceAtMost(available)
        }
        if (state.deepSeekOpen) {
            if (state.cameraOpen) return available * 3 / 4
            val density = resources.displayMetrics.density
            val pickerHeight = if (state.deepSeekBrowsing) controller.deepSeek.pickerHeight else null
            val typing = (if (state.agentMode) state.agentTyping else state.deepSeekTyping) && !state.deepSeekBrowsing
            val keyboard = if (typing) env.inputAreaHeight else 0
            val attachment = if (typing) controller.activeDraftAttachmentCount * 46 else 0
            val height = requestedChatHeight(state, pickerHeight)
            if (height == DeepSeekPanelHeight.NEAR_FULL) return nearFullPanelHeight(available)
            val nominal = if (height == null) available / 2
                else available * height.numerator / height.denominator
            val minimum = if (pickerHeight != null) 110 else 166 + attachment
            return maxOf(nominal, keyboard + (minimum * density).toInt())
                .coerceAtMost(available)
        }
        // 悬浮模式窗口必须铺满整屏：卡片位置由内部 padding 决定，可以在全屏范围内任意拖。
        // 不能返回 MATCH_PARENT——applyPreferredHeight 只认 >0 的目标高度，
        // 而且非悬浮模式下残留的高度会一直留着，窗口只有屏幕的一部分大，往上拖就顶出窗口被压缩。
        if (env.keyboardModeFloat) return available
        // 常用语编辑：窗口在上方多留一条弹层的高度（候选带/键区位置都不变，
        // 宿主布局由 ImeService.onComputeInsets 的 contentTopInsets 补偿掉）
        val editorPopup = if (controller.state.value.addPhrases) env.phraseEditorPopupHeight else 0
        return (env.skbAreaHeight + editorPopup).coerceAtMost(available)
    }

    internal fun isNearFullPanel(): Boolean {
        val state = controller.state.value
        if (state.tool != null) return false
        if (state.browserOpen) return AppPrefs.getInstance().other.browserNearFull.getValue()
        if (!state.deepSeekOpen || state.cameraOpen) return false
        val pickerHeight = if (state.deepSeekBrowsing) controller.deepSeek.pickerHeight else null
        return requestedChatHeight(state, pickerHeight) == DeepSeekPanelHeight.NEAR_FULL
    }

    private fun nearFullPanelHeight(available: Int): Int {
        val height = DeepSeekPanelHeight.NEAR_FULL
        return (safePanelHeight(available) * height.numerator / height.denominator).coerceAtLeast(1)
    }

    private fun requestedChatHeight(state: ImeUiState, pickerHeight: DeepSeekPanelHeight?): DeepSeekPanelHeight? {
        val expanded = if (state.agentMode) state.agentExpanded else state.deepSeekExpanded
        return pickerHeight ?: if (expanded) controller.deepSeek.expandedHeight else null
    }

    private fun safePanelHeight(available: Int): Int {
        val metrics = service.window?.window?.windowManager?.currentWindowMetrics ?: return available
        val bars = metrics.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars() or WindowInsets.Type.displayCutout(),
        )
        val bottom = maxOf(bars.bottom, fittedWindowInsets().bottom + paddingBottom)
        return minOf(available, (metrics.bounds.height() - bars.top - bottom).coerceAtLeast(1))
    }

    /** 等价于 `IKeyboardView.getKeyboardRect()`，供 `onComputeInsets` 使用 */
    fun getKeyboardRect(): IntArray {
        val env = Environment.instance
        val location = IntArray(2).also { getLocationInWindow(it) }
        val content = android.graphics.Rect(
            location[0] + paddingLeft, location[1],
            location[0] + width - paddingRight, location[1] + height - paddingBottom,
        )
        if (!env.keyboardModeFloat || controller.state.value.let { it.deepSeekOpen || it.browserOpen || it.tool != null }) {
            return intArrayOf(content.left, content.top, content.width(), content.height())
        }
        // 悬浮模式：窗口仍是整块，键盘只是其中一个子区域，必须回报子区域的坐标，
        // 否则 touchableRegion 会覆盖全屏，宿主应用上方区域将无法点击。
        // 优先用卡片实测位置（onGloballyPositioned 上报）：按偏好值反推一旦和实际渲染
        // 有偏差，键盘底行/拖动条就会落在区域外，表现为「点不到、拖不动」。
        controller.floatCardBounds?.let { card ->
            if (content.intersect(card)) {
                return intArrayOf(content.left, content.top, content.width(), content.height())
            }
        }
        val internal = AppPrefs.getInstance().internal
        val rightPadding = if (env.isLandscape) internal.keyboardRightPaddingLandscapeFloat.getValue()
        else internal.keyboardRightPaddingFloat.getValue()
        val bottomPadding = if (env.isLandscape) internal.keyboardBottomPaddingLandscapeFloat.getValue()
        else internal.keyboardBottomPaddingFloat.getValue()
        val w = minOf(env.skbWidth, content.width().coerceAtLeast(0))
        val h = minOf(env.inputAreaHeight + env.heightForKeyboardMove, content.height().coerceAtLeast(0))
        val left = max(content.left, content.right - rightPadding - w)
        val top = max(content.top, content.bottom - bottomPadding - h)
        return intArrayOf(left, top, w, h)
    }

    /** 仅由服务 `onDestroy` 调用，之后该实例不可再用 */
    fun destroyComposition() {
        disposeComposition()
        viewModelStoreOwner.viewModelStore.clear()
        imeLifecycleOwner.destroy()
    }
}

/**
 * 把 IME 的三个 ViewTree owner 挂到 [view] 所在窗口的根视图上。
 *
 * 三个 `findViewTreeXxxOwner()` 都是向上遍历的扩展函数，而 IME 窗口不是 Activity，
 * 没有人往它的 DecorView 挂 owner，必须由我们挂。重复调用幂等（覆盖同一 tag）。
 */
internal fun installImeViewTreeOwners(
    view: View,
    lifecycleOwner: LifecycleOwner,
    viewModelStoreOwner: ViewModelStoreOwner,
    savedStateRegistryOwner: SavedStateRegistryOwner,
) {
    val root = view.rootView
    root.setViewTreeLifecycleOwner(lifecycleOwner)
    root.setViewTreeViewModelStoreOwner(viewModelStoreOwner)
    root.setViewTreeSavedStateRegistryOwner(savedStateRegistryOwner)
}
