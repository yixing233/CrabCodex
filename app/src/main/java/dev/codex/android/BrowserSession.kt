package dev.codex.android

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import android.view.KeyEvent
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal data class BrowserTabState(val id: String, val url: String, val title: String, val loading: Boolean,
    val progress: Int, val canGoBack: Boolean, val canGoForward: Boolean, val error: String?)
internal data class BrowserState(val tabs: List<BrowserTabState> = emptyList(), val activeId: String? = null,
    val error: String? = null) {
    val active get() = tabs.firstOrNull { it.id == activeId }
}

internal object BrowserRuntime {
    private var session: BrowserSession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    fun get(context: Context): BrowserSession {
        check(Looper.myLooper() == Looper.getMainLooper())
        val browser = session ?: BrowserSession(context.applicationContext).also { browser ->
            session = browser
            scope.launch {
                try { BrowserControlServer(browser, EmbeddedRuntime(context.applicationContext).token).start() }
                catch (_: Exception) { withContext(Dispatchers.Main) { browser.reportError("浏览器控制服务启动失败，请重新打开应用") } }
            }
        }
        if (context is Activity) browser.bind(context)
        return browser
    }
    fun release(activity: Activity) { session?.unbind(activity) }
}

internal class BrowserSession(private val context: Context) {
    private class Tab(val id: String, val view: WebView) {
        var url = "about:blank"
        var title = "新标签"
        var loading = false
        var progress = 0
        var error: String? = null
        var generation = 0L
        var snapshot: String? = null
    }
    private val tabs = mutableListOf<Tab>()
    private val commands = Mutex()
    private val mutableState = MutableStateFlow(BrowserState())
    val state = mutableState.asStateFlow()
    private var activeId: String? = null
    private var restored = false
    private var host: FrameLayout? = null
    private var background: FrameLayout? = null
    private val script = context.assets.open("browser-dom.js").bufferedReader().use { it.readText() }
    private val preferences = context.getSharedPreferences("browser", Context.MODE_PRIVATE)
    private var width = context.resources.displayMetrics.widthPixels
    private var height = (context.resources.displayMetrics.heightPixels - 160 * context.resources.displayMetrics.density).toInt().coerceAtLeast(240)
    private var viewportChanged = 0L

    private fun publish() {
        mutableState.value = BrowserState(tabs.map { tab -> BrowserTabState(tab.id, tab.url, tab.title, tab.loading,
            tab.progress, tab.view.canGoBack(), tab.view.canGoForward(), tab.error) }, activeId, mutableState.value.error)
        preferences.edit().putString("tabs", JSONArray(tabs.map { it.url }).toString()).putInt("active", tabs.indexOfFirst { it.id == activeId }).apply()
    }
    fun reportError(message: String?) { mutableState.value = mutableState.value.copy(error = message) }

    fun restore() {
        if (restored) return
        restored = true
        if (tabs.isNotEmpty()) return
        val saved = try { JSONArray(preferences.getString("tabs", "[]")) } catch (_: Exception) { JSONArray() }
        val active = preferences.getInt("active", 0)
        for (index in 0 until saved.length().coerceAtMost(8)) {
            val url = saved.optString(index)
            if (url == "about:blank" || isUrl(url)) newTab(url)
        }
        if (tabs.isEmpty()) newTab()
        select(tabs[active.coerceIn(0, tabs.lastIndex)].id)
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun newTab(url: String = "about:blank"): String {
        require(tabs.size < 8) { "最多同时打开 8 个标签，请先关闭一个标签" }
        require(url == "about:blank" || isUrl(url)) { "请输入 HTTP 或 HTTPS 网址" }
        val view = WebView(context)
        val tab = Tab(UUID.randomUUID().toString(), view)
        view.tag = "browser-webview"
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            javaScriptCanOpenWindowsAutomatically = false
            mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            useWideViewPort = true
            loadWithOverviewMode = true
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, false)
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = !isUrl(request.url.toString())
            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                tab.url = url ?: "about:blank"; tab.loading = true; tab.error = null; tab.generation++; tab.snapshot = null; publish()
            }
            override fun onPageFinished(view: WebView, url: String?) {
                tab.url = view.url ?: url ?: tab.url; tab.title = view.title?.takeIf { it.isNotBlank() } ?: "新标签"
                tab.loading = false; tab.progress = 100; CookieManager.getInstance().flush(); publish()
            }
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) { tab.loading = false; tab.error = error.description.toString(); publish() }
            }
        }
        view.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, progress: Int) { tab.progress = progress; publish() }
            override fun onReceivedTitle(view: WebView, title: String?) { tab.title = title?.takeIf { it.isNotBlank() } ?: "新标签"; publish() }
        }
        tabs.add(tab)
        activeId = tab.id
        layout(view)
        mount()
        tab.loading = true
        view.loadUrl(url)
        publish()
        return tab.id
    }

    fun select(id: String) { require(tabs.any { it.id == id }) { "标签已关闭" }; activeId = id; mount(); publish() }
    fun closeTab(id: String) {
        val tab = tab(id)
        val index = tabs.indexOf(tab)
        (tab.view.parent as? ViewGroup)?.removeView(tab.view)
        tab.view.stopLoading(); tab.view.destroy(); tabs.remove(tab)
        if (activeId == id) activeId = tabs.getOrNull(index.coerceAtMost(tabs.lastIndex))?.id
        mount(); publish()
    }
    fun attach(container: FrameLayout) { host = container; mount() }
    fun detach(container: FrameLayout) {
        container.removeAllViews()
        if (host === container) host = null
        mount()
    }
    fun bind(activity: Activity) {
        if (background?.context === activity) return
        background?.let { old -> old.removeAllViews(); (old.parent as? ViewGroup)?.removeView(old) }
        val container = FrameLayout(activity).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS }
        background = container
        (activity.window.decorView as ViewGroup).addView(container, 0, FrameLayout.LayoutParams(width, height))
        mount()
    }
    fun unbind(activity: Activity) {
        background?.takeIf { it.context === activity }?.let { container ->
            container.removeAllViews()
            (container.parent as? ViewGroup)?.removeView(container)
            background = null
        }
    }
    fun viewport(w: Int, h: Int) {
        if (w < 1 || h < 1) return
        if (w == width && h == height) return
        width = w; height = h
        viewportChanged = SystemClock.uptimeMillis()
        background?.layoutParams = FrameLayout.LayoutParams(w, h)
        tabs.filter { it.view.parent == null }.forEach { layout(it.view) }
    }
    private fun mount() {
        background?.let { container ->
            tabs.filter { host == null || it.id != activeId }.forEach { tab ->
                if (tab.view.parent !== container) {
                    (tab.view.parent as? ViewGroup)?.removeView(tab.view)
                    container.addView(tab.view, FrameLayout.LayoutParams(-1, -1))
                    tab.view.onResume()
                }
            }
        }
        host?.let { container ->
            val selected = tabs.firstOrNull { it.id == activeId }?.view
            if (container.childCount == 1 && container.getChildAt(0) === selected) return
            container.removeAllViews()
            selected?.let { view ->
                (view.parent as? ViewGroup)?.removeView(view)
                container.addView(view, FrameLayout.LayoutParams(-1, -1))
                view.onResume()
            }
        }
    }
    private fun layout(view: WebView) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, width, height)
    }
    private fun tab(id: String? = null): Tab = tabs.firstOrNull { it.id == (id ?: activeId) } ?: throw IllegalArgumentException("标签不存在，请先打开网页")
    private fun invalidate(tab: Tab) { tab.snapshot = null; tab.error = null; tab.generation++ }
    fun navigate(url: String, id: String? = null) {
        require(isUrl(url)) { "请输入 HTTP 或 HTTPS 网址" }
        if (tabs.isEmpty()) { newTab(url); return }
        val tab = tab(id); invalidate(tab); tab.loading = true; tab.view.loadUrl(url); publish()
    }
    fun back() { state.value.active?.let { if (it.canGoBack) { val tab = tab(); invalidate(tab); tab.view.goBack() } } }
    fun forward() { state.value.active?.let { if (it.canGoForward) { val tab = tab(); invalidate(tab); tab.view.goForward() } } }
    fun reload() { val tab = tab(); invalidate(tab); tab.view.reload() }
    fun stop() { val tab = tab(); tab.view.stopLoading(); tab.loading = false; publish() }

    private suspend fun evaluate(tab: Tab, request: JSONObject): JSONObject = withTimeout(6000) {
        suspendCancellableCoroutine { continuation ->
            tab.view.evaluateJavascript("$script(${request});") { value ->
                if (!continuation.isActive) return@evaluateJavascript
                try {
                    val result = JSONObject(JSONTokener(value).nextValue() as String)
                    if (result.has("error")) throw IllegalArgumentException(result.getString("error"))
                    continuation.resume(result)
                } catch (error: Exception) { continuation.resumeWithException(error) }
            }
        }
    }
    private suspend fun settled(tab: Tab) {
        delay(100)
        withTimeout(12000) { while (tab.loading) delay(40) }
        delay(150)
    }
    private suspend fun rendered(tab: Tab) = withTimeout(6000) {
        require(tab.view.isAttachedToWindow) { "请打开应用，让浏览器恢复渲染后重试" }
        while (SystemClock.uptimeMillis() - viewportChanged < 120) delay(30)
        suspendCancellableCoroutine<Unit> { continuation ->
            tab.view.postVisualStateCallback(0, object : WebView.VisualStateCallback() {
                override fun onComplete(requestId: Long) { if (continuation.isActive) continuation.resume(Unit) }
            })
            tab.view.invalidate()
        }
        // Scrolling changes the compositor frame after the DOM callback. Give WebView one more frame
        // before hit-testing or drawing so native touch coordinates target the committed page.
        tab.view.postInvalidateOnAnimation()
        delay(80)
    }
    private fun bitmap(tab: Tab): Bitmap {
        require(tab.view.width in 1..4096 && tab.view.height in 1..8192) { "浏览器视口尚未准备好" }
        return Bitmap.createBitmap(tab.view.width, tab.view.height, Bitmap.Config.ARGB_8888).also { tab.view.draw(Canvas(it)) }
    }
    private suspend fun snapshot(tab: Tab, args: JSONObject): JSONObject {
        val chars = args.optInt("max_chars", 24000)
        val elements = args.optInt("max_elements", 150)
        require(chars in 1000..100000 && elements in 1..300) { "快照大小参数超出范围" }
        return withTimeout(12000) {
            var result: JSONObject
            while (true) {
                settled(tab)
                val id = UUID.randomUUID().toString()
                val generation = tab.generation
                result = evaluate(tab, json("action" to "snapshot", "snapshot_id" to id, "max_chars" to chars, "max_elements" to elements))
                if (generation != tab.generation || tab.loading) continue
                tab.snapshot = id
                break
            }
            result.put("tab_id", tab.id).put("loading", tab.loading).put("error", tab.error ?: JSONObject.NULL)
        }
    }

    suspend fun execute(args: JSONObject): JSONObject = commands.withLock { withContext(Dispatchers.Main) {
        restore()
        val action = args.getString("action")
        if (action == "tabs") {
            when (args.optString("operation", "list")) {
                "new" -> newTab(args.optString("url", "about:blank"))
                "select" -> select(args.getString("tab_id"))
                "close" -> closeTab(args.getString("tab_id"))
                "list" -> { }
                else -> error("未知标签操作")
            }
            return@withContext json("active_id" to activeId, "tabs" to JSONArray(tabs.map { json("tab_id" to it.id, "url" to it.url, "title" to it.title, "loading" to it.loading) }))
        }
        if (tabs.isEmpty() && action == "navigate") newTab()
        val tab = tab(args.optString("tab_id").takeIf { it.isNotBlank() })
        if (action == "navigate") {
            when (args.optString("operation", "open")) {
                "open" -> navigate(args.getString("url"), tab.id)
                "back" -> { require(tab.view.canGoBack()) { "没有上一页" }; invalidate(tab); tab.view.goBack() }
                "forward" -> { require(tab.view.canGoForward()) { "没有下一页" }; invalidate(tab); tab.view.goForward() }
                "reload" -> { invalidate(tab); tab.view.reload() }
                else -> error("未知导航操作")
            }
            return@withContext snapshot(tab, args)
        }
        if (action == "snapshot") return@withContext snapshot(tab, args)
        if (action == "screenshot") {
            settled(tab)
            rendered(tab)
            val bitmap = bitmap(tab)
            val bytes = try {
                ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            } finally { bitmap.recycle() }
            require(bytes.size <= 3 * 1024 * 1024) { "截图过大，请缩小浏览器视口" }
            return@withContext json("tab_id" to tab.id, "url" to tab.url, "title" to tab.title, "width" to tab.view.width,
                "height" to tab.view.height, "css_to_image_scale" to tab.view.scale,
                "mime_type" to "image/png", "data" to Base64.encodeToString(bytes, Base64.NO_WRAP))
        }
        val ref = args.optString("ref")
        if (ref.isNotBlank()) require(tab.snapshot != null && args.optString("snapshot_id") == tab.snapshot) { "快照已过期，请重新读取页面" }
        when (action) {
            "click" -> {
                var point = if (ref.isNotBlank()) evaluate(tab, args) else args
                require(point.has("x") && point.has("y")) { "点击需要元素编号或坐标" }
                if (ref.isNotBlank()) {
                    var stable = false
                    for (attempt in 0 until 3) {
                        val size = tab.view.width to tab.view.height
                        rendered(tab)
                        bitmap(tab).recycle()
                        val latest = evaluate(tab, args)
                        stable = size == (tab.view.width to tab.view.height) &&
                            kotlin.math.abs(latest.getDouble("x") - point.getDouble("x")) < 0.5 &&
                            kotlin.math.abs(latest.getDouble("y") - point.getDouble("y")) < 0.5
                        point = latest
                        if (stable) break
                    }
                    require(stable) { "网页布局正在变化，请重新读取页面后重试" }
                    // scrollIntoView inside the script moves the page. Wait for that scroll to reach the
                    // compositor before tapping, otherwise the native touch lands on the previous frame.
                    rendered(tab)
                }
                val x = point.getDouble("x").toFloat() * tab.view.scale
                val y = point.getDouble("y").toFloat() * tab.view.scale
                require(x >= 0 && y >= 0 && x < tab.view.width && y < tab.view.height) { "点击坐标超出视口" }
                val time = SystemClock.uptimeMillis()
                for (type in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                    val event = MotionEvent.obtain(time, SystemClock.uptimeMillis(), type, x, y, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
                    val accepted = try { tab.view.dispatchTouchEvent(event) } finally { event.recycle() }
                    require(accepted) { "网页尚未接收触摸，请重新读取页面后重试" }
                    if (type == MotionEvent.ACTION_DOWN) delay(60)
                }
            }
            "type" -> { require(ref.isNotBlank() && args.getString("text").length <= 100000) { "输入需要元素编号且文本不超过 100000 字符" }; evaluate(tab, args) }
            "press_key" -> {
                if (ref.isNotBlank()) evaluate(tab, JSONObject(args.toString()).put("action", "focus"))
                val code = when (args.getString("key")) {
                    "Enter" -> KeyEvent.KEYCODE_ENTER; "Tab" -> KeyEvent.KEYCODE_TAB; "Escape" -> KeyEvent.KEYCODE_ESCAPE
                    "Backspace" -> KeyEvent.KEYCODE_DEL; "ArrowUp" -> KeyEvent.KEYCODE_DPAD_UP; "ArrowDown" -> KeyEvent.KEYCODE_DPAD_DOWN
                    "ArrowLeft" -> KeyEvent.KEYCODE_DPAD_LEFT; "ArrowRight" -> KeyEvent.KEYCODE_DPAD_RIGHT
                    else -> error("按键不在支持列表中")
                }
                tab.view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code)); tab.view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
            }
            "scroll" -> {
                val x = args.optDouble("x", 0.0); val y = args.optDouble("y", 600.0)
                require(x.isFinite() && y.isFinite() && x in -10000.0..10000.0 && y in -10000.0..10000.0) { "滚动距离超出范围" }
                evaluate(tab, JSONObject(args.toString()).put("x", x).put("y", y))
            }
            else -> error("未知浏览器操作")
        }
        snapshot(tab, args)
    } }

    fun destroy() {
        host?.removeAllViews(); host = null
        background?.let { it.removeAllViews(); (it.parent as? ViewGroup)?.removeView(it) }; background = null
        tabs.forEach { it.view.stopLoading(); it.view.destroy() }; tabs.clear(); activeId = null
    }
    companion object {
        fun isUrl(value: String): Boolean = try {
            val uri = Uri.parse(value)
            uri.scheme?.lowercase() in setOf("http", "https") && !uri.host.isNullOrBlank() && uri.userInfo == null && value.none { it <= ' ' }
        } catch (_: Exception) { false }
        fun address(value: String): String {
            val trimmed = value.trim()
            val url = if (trimmed.contains("://")) trimmed else "https://$trimmed"
            require(isUrl(url)) { "请输入完整网址" }
            return url
        }
    }
}
