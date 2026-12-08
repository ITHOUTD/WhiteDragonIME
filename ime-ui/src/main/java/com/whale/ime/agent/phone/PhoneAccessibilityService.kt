package com.whale.ime.agent.phone

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.text.InputType
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.whale.ime.ui.deepseek.DeepSeekImages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.resume

class PhoneAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() { connection.value = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() { PhoneAgent.stop("系统中断了手机操作") }
    override fun onUnbind(intent: Intent?): Boolean {
        disconnect()
        return super.onUnbind(intent)
    }
    override fun onDestroy() {
        disconnect()
        super.onDestroy()
    }

    private fun disconnect() {
        if (connection.value !== this) return
        connection.value = null
        PhoneAgent.stop("无障碍服务已断开")
    }

    internal data class Element(
        val node: AccessibilityNodeInfo, val bounds: Rect, val label: String, val role: String,
        val tapTarget: AccessibilityNodeInfo?, val holdTarget: AccessibilityNodeInfo?,
    ) {
        private val value = if (node.isEditable) {
            if (node.isShowingHintText) "" else node.text?.toString()
        } else null
        private val selectionStart = node.textSelectionStart
        private val selectionEnd = node.textSelectionEnd
        val identity = listOf(
            node.viewIdResourceName, role, label, bounds, node.isFocused,
            tapTarget?.viewIdResourceName, tapTarget?.let { Rect().also(it::getBoundsInScreen) },
            holdTarget?.viewIdResourceName, holdTarget?.let { Rect().also(it::getBoundsInScreen) },
            node.isEditable, node.isScrollable,
            value?.hashCode(), value?.length, selectionStart, selectionEnd,
        )

        fun toJson(index: Int) = JSONObject().put("node", index).put("label", label)
            .put("role", role).put("bounds", JSONArray(listOf(bounds.left, bounds.top, bounds.right, bounds.bottom)))
            .put("clickable", tapTarget != null).put("long_clickable", holdTarget != null)
            .put("editable", node.isEditable).put("scrollable", node.isScrollable).put("focused", node.isFocused)

        fun insert(text: String): Boolean {
            if (!node.isEditable || !node.isEnabled) return false
            val existing = if (node.isShowingHintText) "" else node.text?.toString()
            if (existing != value || node.textSelectionStart != selectionStart || node.textSelectionEnd != selectionEnd) return false
            val oldText = existing.orEmpty()
            if (oldText.length > 10_000) return false
            val edit = editPhoneText(oldText, text, selectionStart, selectionEnd)
            if (!node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, edit.text)
                })) return false
            if (edit.cursor < edit.text.length) node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, Bundle().apply {
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, edit.cursor)
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, edit.cursor)
            })
            return true
        }
    }

    private data class PendingNode(
        val node: AccessibilityNodeInfo, val tapTarget: AccessibilityNodeInfo? = null,
        val holdTarget: AccessibilityNodeInfo? = null,
    )

    internal class Screen(
        val pkg: String, val windowId: Int, val bounds: Rect, val elements: List<Element>,
        val visualAllowed: Boolean, val keyboardVisible: Boolean,
    ) {
        private val nodes = JSONArray().apply { elements.forEachIndexed { index, element -> put(element.toJson(index)) } }
        val signature: String = "$pkg/$windowId/$bounds/$keyboardVisible/$visualAllowed/$nodes"
        fun sameWindow(other: Screen): Boolean = pkg == other.pkg && windowId == other.windowId && bounds == other.bounds
        fun resolve(target: Element): Element? = elements.singleOrNull { it.identity == target.identity }

        fun description() = JSONObject().put("package", pkg)
            .put("bounds", JSONArray(listOf(bounds.left, bounds.top, bounds.right, bounds.bottom)))
            .put("keyboard_visible", keyboardVisible).put("nodes", nodes).toString()
    }

    // Like OpenPhoneUse, exclude IME/overlay windows and bound traversal. Retain only the active application.
    internal fun screen(): Screen? {
        if (getSystemService(KeyguardManager::class.java).isDeviceLocked) return null
        val windowsNow = windows
        val foreground = windowsNow.firstOrNull { it.isActive && it.displayId == Display.DEFAULT_DISPLAY }
        val active = when (foreground?.type) {
            AccessibilityWindowInfo.TYPE_APPLICATION -> foreground
            AccessibilityWindowInfo.TYPE_INPUT_METHOD, null -> windowsNow.firstOrNull {
                it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.displayId == Display.DEFAULT_DISPLAY &&
                    it.isFocused
            }
            else -> null
        } ?: return null
        if (active.type != AccessibilityWindowInfo.TYPE_APPLICATION || active.displayId != Display.DEFAULT_DISPLAY) return null
        val root = active.root ?: return null
        val pkg = root.packageName?.toString() ?: return null
        if (isProtectedPackage(pkg)) return null
        val bounds = Rect().also(active::getBoundsInScreen)
        if (bounds.isEmpty) return null
        val elements = mutableListOf<Element>()
        val queue = ArrayDeque<PendingNode>().apply { add(PendingNode(root)) }
        val deadline = SystemClock.uptimeMillis() + 200
        var scanned = 0
        var containsPrivate = false
        var secureEditorFocused = false
        while (queue.isNotEmpty() && elements.size < 120 && scanned++ < 400 && SystemClock.uptimeMillis() <= deadline) {
            val (node, inheritedTap, inheritedHold) = queue.removeFirst()
            if (node.windowId != active.id || node.packageName?.toString() != pkg) continue
            val sensitive = node.isPrivate()
            if (sensitive || node.isEditable) containsPrivate = true
            if (sensitive && node.isFocused) secureEditorFocused = true
            if (sensitive && !node.isEditable) continue
            val box = Rect().also(node::getBoundsInScreen)
            val visible = !sensitive && node.isVisibleToUser && node.isEnabled &&
                !box.isEmpty && Rect.intersects(box, bounds)
            val tap = if (visible && node.isClickable) node else inheritedTap
            val hold = if (visible && node.isLongClickable) node else inheritedHold
            val label = if (sensitive) "" else listOfNotNull(
                node.text?.takeIf { !node.isEditable }, node.contentDescription, node.hintText,
            ).map { it.toString().trim().take(96) }.filter(String::isNotBlank).distinct().joinToString(" · ")
            if (visible && (label.isNotEmpty() || node.isClickable || node.isLongClickable ||
                    node.isEditable || node.isScrollable)) {
                elements.add(Element(node, box, label, node.className?.toString()?.substringAfterLast('.') ?: "View",
                    tapTarget = tap, holdTarget = hold))
            }
            for (index in 0 until minOf(node.childCount, 80)) {
                node.getChild(index)?.let { child ->
                    queue.addLast(PendingNode(child, tap.takeUnless { sensitive }, hold.takeUnless { sensitive }))
                }
            }
        }
        if (secureEditorFocused) return null
        val keyboard = windowsNow.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        val otherWindowAbove = windowsNow.any { it.id != active.id && it.layer > active.layer &&
            it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
        if (otherWindowAbove) return null
        val overlay = windowsNow.any { it.layer > active.layer && it.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY }
        return Screen(pkg, active.id, bounds, elements, !containsPrivate && !overlay && queue.isEmpty() && scanned < 400, keyboard)
    }

    private fun AccessibilityNodeInfo.isPrivate(): Boolean {
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        val klass = inputType and InputType.TYPE_MASK_CLASS
        if (isPassword || (Build.VERSION.SDK_INT >= 34 && isAccessibilityDataSensitive)) return true
        if (klass == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD) return true
        if (klass == InputType.TYPE_CLASS_TEXT && variation in setOf(InputType.TYPE_TEXT_VARIATION_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)) return true
        return privateText.containsMatchIn(listOf(text, contentDescription, hintText, viewIdResourceName).joinToString(" "))
    }

    internal fun isProtectedPackage(pkg: String): Boolean = pkg == packageName ||
        pkg == "android" || protectedPackage.containsMatchIn(pkg)

    internal fun appIntent(query: String): Intent? {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val matches = packageManager.queryIntentActivities(launcher, 0).filter {
            val pkg = it.activityInfo.packageName
            !isProtectedPackage(pkg) && (pkg.equals(query, true) || it.loadLabel(packageManager).toString().equals(query, true))
        }.distinctBy { it.activityInfo.packageName }
        val app = matches.singleOrNull()?.activityInfo ?: return null
        return launcher.setClassName(app.packageName, app.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    internal suspend fun execute(action: PhoneAction, screen: Screen, element: Element?): Boolean {
        val node = element?.node
        return when (action.operation) {
            PhoneOperation.TAP -> element?.tapTarget?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
            PhoneOperation.HOLD -> element?.holdTarget?.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK) == true
            PhoneOperation.TYPE -> node != null && node.refresh() && !node.isPrivate() && element.insert(action.text("text"))
            PhoneOperation.SCROLL -> node?.isScrollable == true && node.performAction(
                if (action.text("direction") == "forward") AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
            PhoneOperation.OPEN -> appIntent(action.text("app"))?.let { startActivity(it); true } ?: false
            PhoneOperation.BACK -> performGlobalAction(GLOBAL_ACTION_BACK)
            PhoneOperation.HOME -> performGlobalAction(GLOBAL_ACTION_HOME)
            PhoneOperation.RECENTS -> performGlobalAction(GLOBAL_ACTION_RECENTS)
            PhoneOperation.TAP_AT, PhoneOperation.HOLD_AT, PhoneOperation.SWIPE, PhoneOperation.DRAG ->
                screen.visualAllowed && !screen.keyboardVisible &&
                    withTimeoutOrNull(3_000) { gesture(action, screen.bounds) } == true
            else -> false
        }
    }

    private suspend fun gesture(action: PhoneAction, frame: Rect): Boolean = suspendCancellableCoroutine { continuation ->
        fun x(key: String) = frame.left + (frame.width() - 1) * action.number(key) / 1000f
        fun y(key: String) = frame.top + (frame.height() - 1) * action.number(key) / 1000f
        val path = Path().apply { moveTo(x("x"), y("y")) }
        val duration = when (action.operation) {
            PhoneOperation.HOLD_AT -> 650L
            PhoneOperation.SWIPE -> { path.lineTo(x("to_x"), y("to_y")); 420L }
            PhoneOperation.DRAG -> { path.lineTo(x("to_x"), y("to_y")); 1100L }
            else -> 65L
        }
        val event = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, duration)).build()
        val callback = object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                if (continuation.isActive) continuation.resume(true)
            }
            override fun onCancelled(gestureDescription: GestureDescription?) {
                if (continuation.isActive) continuation.resume(false)
            }
        }
        if (!dispatchGesture(event, callback, null) && continuation.isActive) continuation.resume(false)
    }

    internal suspend fun screenshot(screen: Screen): String? {
        if (!screen.visualAllowed || screen.keyboardVisible) return null
        val bitmap = suspendCancellableCoroutine<Bitmap?> { continuation ->
            val cb = object : TakeScreenshotCallback {
                override fun onSuccess(result: ScreenshotResult) {
                    val pixels = result.hardwareBuffer.use { buffer ->
                        Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)?.let { hardware ->
                            try { hardware.copy(Bitmap.Config.ARGB_8888, false) } finally { hardware.recycle() }
                        }
                    }
                    continuation.resume(pixels) { _, discarded, _ -> discarded?.recycle() }
                }
                override fun onFailure(errorCode: Int) {
                    if (continuation.isActive) continuation.resume(null)
                }
            }
            if (Build.VERSION.SDK_INT >= 34) takeScreenshotOfWindow(screen.windowId, mainExecutor, cb)
            else takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, cb)
        } ?: return null
        val images = DeepSeekImages(applicationContext)
        var saved: String? = null
        try {
            val latest = withContext(Dispatchers.Default) { this@PhoneAccessibilityService.screen() }
            if (screen.signature != latest?.signature) return null
            return withContext(Dispatchers.IO) {
                val image = if (Build.VERSION.SDK_INT < 34 && screen.bounds != Rect(0, 0, bitmap.width, bitmap.height)) {
                    val crop = Rect(screen.bounds)
                    if (!crop.intersect(0, 0, bitmap.width, bitmap.height)) return@withContext null
                    Bitmap.createBitmap(bitmap, crop.left, crop.top, crop.width(), crop.height())
                } else bitmap
                images.saveBitmap(image).also { saved = it }
            }.also { saved = null }
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
            images.delete(saved)
        }
    }

    internal companion object {
        private val connection = MutableStateFlow<PhoneAccessibilityService?>(null)
        val connected = connection.asStateFlow()
        private val protectedPackage = Regex("permissioncontroller|packageinstaller|systemui|(^|\\.)settings|bank|wallet|authenticator|password|支付宝|alipay", RegexOption.IGNORE_CASE)
        private val privateText = Regex("password|passcode|one.time.code|verification code|验证码|密码|支付口令|银行卡", RegexOption.IGNORE_CASE)
    }
}
