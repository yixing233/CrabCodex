package dev.codex.android

import android.widget.FrameLayout
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

@Composable
internal fun BrowserPanel(browser: BrowserSession = BrowserRuntime.get(LocalContext.current)) {
    val state by browser.state.collectAsState()
    val keyboard = LocalSoftwareKeyboardController.current
    var address by rememberSaveable { mutableStateOf("") }
    var editing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { browser.restore() }
    LaunchedEffect(state.activeId, state.active?.url) {
        if (!editing) address = state.active?.url?.takeUnless { it == "about:blank" }.orEmpty()
    }
    fun open() {
        try { browser.reportError(null); browser.navigate(BrowserSession.address(address)); editing = false; keyboard?.hide() }
        catch (error: Exception) { browser.reportError(error.message ?: "网址打开失败") }
    }
    Column(Modifier.fillMaxSize().testTag("browser-page")) {
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 40.dp) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = browser::back, enabled = state.active?.canGoBack == true, modifier = Modifier.size(36.dp)) {
                    LucideIcon(R.drawable.lucide_chevron_left, "浏览器后退", size = 20.dp)
                }
                IconButton(onClick = browser::forward, enabled = state.active?.canGoForward == true, modifier = Modifier.size(36.dp)) {
                    LucideIcon(R.drawable.lucide_chevron_right, "浏览器前进", size = 20.dp)
                }
                OutlinedTextField(address, onValueChange = { address = it }, modifier = Modifier.weight(1f).testTag("browser-address")
                    .onFocusChanged { editing = it.isFocused }, singleLine = true, shape = AppLayout.inputShape,
                    textStyle = LocalTextStyle.current.copy(fontSize = 14.sp), placeholder = { Text("输入网址", fontSize = 14.sp) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { open() }))
                IconButton(onClick = { if (state.active?.loading == true) browser.stop() else if (address != state.active?.url) open() else browser.reload() },
                    modifier = Modifier.size(40.dp)) {
                    LucideIcon(if (state.active?.loading == true) R.drawable.lucide_square else R.drawable.lucide_refresh_cw,
                        if (state.active?.loading == true) "停止加载" else "打开或刷新网页", size = 20.dp)
                }
            }
        }
        if (state.active?.loading == true) LinearProgressIndicator(progress = { (state.active?.progress ?: 0) / 100f }, modifier = Modifier.fillMaxWidth().height(2.dp))
        else HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        (state.error ?: state.active?.error)?.let { error ->
            Text(error, Modifier.padding(horizontal = AppLayout.gutter, vertical = 4.dp), fontSize = 14.sp, color = MaterialTheme.colorScheme.error)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(factory = { context ->
                object : FrameLayout(context) {
                    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { super.onSizeChanged(w, h, oldw, oldh); browser.viewport(w, h) }
                }.also(browser::attach)
            }, update = { browser.attach(it) }, onRelease = browser::detach,
                modifier = Modifier.fillMaxSize().testTag("browser-viewport"))
            if (state.active == null || state.active?.url == "about:blank") {
                Column(Modifier.align(Alignment.Center).padding(AppLayout.gutter), horizontalAlignment = Alignment.CenterHorizontally) {
                    LucideIcon(R.drawable.lucide_globe, size = 32.dp)
                    Spacer(Modifier.height(12.dp))
                    Text("输入网址，或让 AI 打开网页", fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
