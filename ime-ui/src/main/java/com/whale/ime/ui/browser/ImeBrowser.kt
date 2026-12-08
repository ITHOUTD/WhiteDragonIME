package com.whale.ime.ui.browser

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.view.MotionEvent
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewConfiguration
import android.view.inputmethod.EditorInfo
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.TextFieldValue
import com.whale.ime.ui.editor.LocalDraftConnection
import kotlin.math.abs
import org.json.JSONTokener

private const val SAVE_SELECTION = 0x510001

internal class ImeBrowser(
    target: View,
    onSubmit: () -> Unit,
    private val onPageTouch: () -> Unit,
    private val onPageEditor: (PageEditor?) -> Unit,
    private val onSaveSelection: (String) -> Unit,
) {
    private val context = target.context
    private var viewport: FrameLayout? = null
    private var web: WebView? = null
    private var navigationState: Bundle? = null
    private var editingAddress = false
    private var focusGeneration = 0
    private var pageEditor: PageInputConnection? = null
    private var phoneAgent: String? = null
    var address by mutableStateOf(TextFieldValue(""))
        private set
    var url by mutableStateOf<String?>(null)
        private set
    var progress by mutableIntStateOf(100)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var canGoBack by mutableStateOf(false)
        private set
    var canGoForward by mutableStateOf(false)
        private set
    var desktop by mutableStateOf(false)
        private set
    val connection = LocalDraftConnection(target, "浏览器地址", onSubmit) { address = it }
    val bookmarks by lazy { BrowserBookmarks(context) }
    var showBookmarks by mutableStateOf(false)
    var bookmarkQuery by mutableStateOf("")
        private set
    var bookmarkField by mutableStateOf<BookmarkField?>(null)
        private set
    private var editedBookmark: Bookmark? = null
    val pageConnection get() = pageEditor

    fun attach(viewContext: Context): FrameLayout = FrameLayout(viewContext).also {
        viewport?.let(::release)
        viewport = it
        if (url != null) ensureWebView(it)
    }

    fun release(container: FrameLayout) {
        if (viewport !== container) return
        web?.let {
            it.stopLoading()
            navigationState = runCatching { Bundle().takeIf { state -> it.saveState(state) != null } }.getOrNull()
            destroyView(it)
        }
        viewport = null
        progress = 100
    }

    fun startAddressEdit() {
        stopPageEdit()
        editingAddress = true
        connection.setSelection(0, address.text.length)
    }

    fun stopAddressEdit() {
        editingAddress = false
        bookmarkField = null
        editedBookmark = null
        connection.replaceDraft(url.orEmpty())
    }

    fun stopPageEdit(drain: Boolean = false) {
        focusGeneration++
        clearPageEditor(drain)
    }

    fun openAddress(): Boolean {
        bookmarkField?.let { field ->
            if (field == BookmarkField.SEARCH) {
                bookmarkQuery = address.text.trim()
                return true
            }
            val previous = editedBookmark ?: return false
            val saved = if (field == BookmarkField.TITLE) bookmarks.save(previous.url, address.text, previous)
            else bookmarks.save(address.text, previous.title, previous)
            error = if (saved) null else "收藏网址需使用 HTTPS"
            return saved
        }
        if (address.text.isBlank()) return false
        val destination = browserDestination(address.text)
        if (destination == null) {
            error = "请输入可用的网址或搜索词"
            return false
        }
        val view = viewport?.let(::ensureWebView) ?: return false
        error = null
        url = destination
        view.loadUrl(destination)
        return true
    }

    fun navigateHttps(destination: String) {
        val safeUrl = explicitBrowserLink(destination) ?: return
        stopPageEdit()
        url = safeUrl
        stopAddressEdit()
        error = null
        showBookmarks = false
        navigationState = null
        val view = web
        if (view != null) view.loadUrl(safeUrl) else viewport?.let(::ensureWebView)
    }

    fun beginBookmarkEdit(field: BookmarkField, entry: Bookmark? = null) {
        bookmarkField = field
        editedBookmark = entry
        connection.replaceDraft(when (field) {
            BookmarkField.SEARCH -> bookmarkQuery
            BookmarkField.TITLE -> entry?.title.orEmpty()
            BookmarkField.URL -> entry?.url.orEmpty()
        })
        connection.setSelection(0, address.text.length)
    }

    fun toggleCurrentBookmark() {
        val current = url ?: return
        val saved = bookmarks.entries.firstOrNull { it.url == current }
        if (saved == null) bookmarks.save(current, web?.title.orEmpty()) else bookmarks.delete(saved)
    }

    fun back() { web?.takeIf { it.canGoBack() }?.goBack() }

    fun forward() { web?.takeIf { it.canGoForward() }?.goForward() }

    fun reload() {
        val current = web
        if (current == null) viewport?.let(::ensureWebView) else if (url != null) current.reload()
    }

    fun toggleDesktop() {
        desktop = !desktop
        web?.let {
            applyMode(it)
            if (url != null) it.reload()
        }
    }

    fun copyUrl() {
        val address = url ?: return
        context.getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("网页地址", address))
    }

    private fun ensureWebView(container: FrameLayout): WebView? {
        web?.let { return it }
        return runCatching {
            val view = object : WebView(container.context) {
                override fun startActionMode(callback: ActionMode.Callback, type: Int): ActionMode? {
                    if (type != ActionMode.TYPE_FLOATING) return super.startActionMode(callback, type)
                    val pageView = this
                    return super.startActionMode(object : ActionMode.Callback2() {
                        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
                            if (!callback.onCreateActionMode(mode, menu)) return false
                            menu.add(Menu.NONE, SAVE_SELECTION, Menu.NONE, "存为笔记")
                            return true
                        }

                        override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
                            val changed = callback.onPrepareActionMode(mode, menu)
                            if (menu.findItem(SAVE_SELECTION) != null) return changed
                            menu.add(Menu.NONE, SAVE_SELECTION, Menu.NONE, "存为笔记")
                            return true
                        }

                        override fun onGetContentRect(mode: ActionMode, view: View, outRect: android.graphics.Rect) {
                            if (callback is ActionMode.Callback2) callback.onGetContentRect(mode, view, outRect)
                            else super.onGetContentRect(mode, view, outRect)
                        }

                        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
                            if (item.itemId != SAVE_SELECTION) return callback.onActionItemClicked(mode, item)
                            saveWebSelection(pageView, mode)
                            return true
                        }

                        override fun onDestroyActionMode(mode: ActionMode) = callback.onDestroyActionMode(mode)
                    }, type)
                }
            }
            web = view
            configure(view)
            container.addView(view, FrameLayout.LayoutParams(-1, -1))
            error = null
            val saved = navigationState
            navigationState = null
            if (saved == null || view.restoreState(saved) == null) url?.let(view::loadUrl)
            updateHistory(view)
            view
        }.getOrElse {
            web?.let(::destroyView)
            error = "无法启动 Android WebView"
            null
        }
    }

    private fun saveWebSelection(view: WebView, mode: ActionMode) {
        val page = view.url
        view.evaluateJavascript(
            """(() => {
                const e = document.activeElement;
                if (e && e.type === 'password') return '';
                if (e && typeof e.selectionStart === 'number' && e.selectionStart < e.selectionEnd) {
                    return e.value.slice(e.selectionStart, Math.min(e.selectionEnd, e.selectionStart + 200000));
                }
                return (window.getSelection()?.toString() || '').slice(0, 200000);
            })()""".trimIndent(),
        ) { value ->
            if (web !== view || view.url != page) return@evaluateJavascript
            val text = runCatching { JSONTokener(value).nextValue() as? String }.getOrNull()
            if (!text.isNullOrBlank()) {
                onSaveSelection(text)
                mode.finish()
            } else {
                android.widget.Toast.makeText(context, "当前没有可保存的选中文字", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun configure(view: WebView) {
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            setGeolocationEnabled(false)
            safeBrowsingEnabled = true
            builtInZoomControls = true
            displayZoomControls = false
            useWideViewPort = true
        }
        phoneAgent = view.settings.userAgentString
        applyMode(view)
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, false)
        trackEditorTaps(view)
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val blocked = request.url.scheme != "https"
                if (blocked && request.isForMainFrame) error = "浏览器仅在此面板中打开 HTTPS 网页"
                return blocked
            }

            override fun onPageStarted(view: WebView, address: String?, favicon: Bitmap?) {
                closePageInput()
                error = null
                updateLocation(address)
            }

            override fun doUpdateVisitedHistory(view: WebView, address: String?, isReload: Boolean) {
                updateLocation(address)
                updateHistory(view)
            }

            override fun onPageFinished(view: WebView, address: String?) {
                updateLocation(address)
                updateHistory(view)
                progress = 100
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, failure: WebResourceError) {
                if (request.isForMainFrame) error = "网页无法打开，可刷新重试"
            }

            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                if (request.isForMainFrame) error = "网站返回错误 ${response.statusCode}"
            }

            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, failure: SslError) {
                handler.cancel()
                error = "网站证书验证失败"
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                destroyView(view)
                navigationState = null
                canGoBack = false
                canGoForward = false
                progress = 100
                error = "网页进程已退出，可刷新重试"
                return true
            }
        }
        view.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, value: Int) { progress = value }
            override fun onPermissionRequest(request: PermissionRequest) = request.deny()
            override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) =
                callback.invoke(origin, false, false)
            override fun onShowFileChooser(
                webView: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams,
            ): Boolean {
                filePathCallback.onReceiveValue(null)
                return true
            }
        }
    }

    private fun trackEditorTaps(view: WebView) {
        val slop = ViewConfiguration.get(view.context).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        view.setOnTouchListener { _, motion ->
            when (motion.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    focusGeneration++
                    downX = motion.x
                    downY = motion.y
                    if (!view.hasFocus()) view.requestFocus()
                }
                MotionEvent.ACTION_UP -> {
                    if (abs(downX - motion.x) <= slop && abs(downY - motion.y) <= slop) {
                        onPageTouch()
                        val generation = ++focusGeneration
                        view.postDelayed({ probeEditor(view, generation, 0) }, 85)
                    }
                }
            }
            false
        }
    }

    private fun probeEditor(view: WebView, generation: Int, retry: Int) {
        if (web !== view || generation != focusGeneration) return
        val info = EditorInfo()
        val cursor = runCatching {
            if (view.onCheckIsTextEditor()) view.onCreateInputConnection(info) else null
        }.getOrNull()
        if (cursor != null) {
            val editor = PageEditor(info.inputType, info.imeOptions)
            if (pageEditor?.matches(cursor, editor) == true) return
            clearPageEditor()
            pageEditor = PageInputConnection(view, cursor, editor)
            onPageEditor(editor)
            return
        }
        if (retry < 3) {
            view.postDelayed({ probeEditor(view, generation, retry + 1) }, longArrayOf(60, 120, 180)[retry])
        } else closePageInput()
    }

    private fun clearPageEditor(drain: Boolean = false) {
        pageEditor?.invalidate(drain)
        pageEditor = null
    }

    private fun closePageInput() {
        val hadEditor = pageEditor != null
        stopPageEdit()
        if (hadEditor) onPageEditor(null)
    }

    private fun applyMode(view: WebView) {
        view.settings.userAgentString = if (desktop) desktopUserAgent(phoneAgent.orEmpty()) else phoneAgent
        view.settings.loadWithOverviewMode = desktop
    }

    private fun updateLocation(address: String?) {
        if (address?.startsWith("https://") != true) return
        url = address
        if (!editingAddress) connection.replaceDraft(address)
    }

    private fun updateHistory(view: WebView) {
        canGoBack = view.canGoBack()
        canGoForward = view.canGoForward()
    }

    private fun destroyView(view: WebView) {
        if (web === view) closePageInput()
        (view.parent as? FrameLayout)?.removeView(view)
        if (web === view) web = null
        view.destroy()
    }
}

internal fun desktopUserAgent(phoneAgent: String): String {
    val chrome = Regex("Chrome/([0-9.]+)").find(phoneAgent)?.groupValues?.get(1)
        ?: return phoneAgent.replace(" Mobile", "")
    return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chrome Safari/537.36"
}
