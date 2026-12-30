package dev.codex.android

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.termux.terminal.KeyHandler
import com.termux.terminal.TextStyle
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient

@Composable
internal fun TerminalPanel(session: TerminalSession, onStart: () -> Unit) {
    val state by session.state.collectAsState()
    var view by remember { mutableStateOf<TerminalView?>(null) }
    val resizeBinding = remember { arrayOfNulls<TerminalImeResize>(1) }
    val keys = remember { TerminalModifiers() }
    var textSize by rememberSaveable { mutableIntStateOf(14) }
    val pixels = with(LocalDensity.current) { textSize.sp.toPx().toInt() }
    val active = LocalNavigationActive.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var menu by remember { mutableStateOf(false) }
    val rendered = remember { longArrayOf(-1, -1) }

    fun key(code: Int) {
        view?.let { terminal ->
            terminal.stopTextSelectionMode()
            terminal.handleKeyCode(code, keys.consume())
        }
    }
    DisposableEffect(view, active, lifecycle) {
        val terminal = view
        fun blink() { terminal?.setTerminalCursorBlinkerState(active && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED), true) }
        val observer = LifecycleEventObserver { _, _ -> blink() }
        lifecycle.addObserver(observer)
        blink()
        if (active) terminal?.requestFocus()
        onDispose {
            lifecycle.removeObserver(observer)
            terminal?.setTerminalCursorBlinkerState(false, true)
            terminal?.stopTextSelectionMode()
            terminal?.clearFocus()
        }
    }
    DisposableEffect(session, view) {
        val terminal = view ?: return@DisposableEffect onDispose { }
        val coalescer = TerminalScreenRedrawCoalescer(
            schedule = terminal::postOnAnimation,
            cancel = terminal::removeCallbacks,
            onRedraw = {
                terminal.setBackgroundColor(session.emulation.emulator.mColors.mCurrentColors[TextStyle.COLOR_INDEX_BACKGROUND])
                terminal.onScreenUpdated()
            },
        )
        val removeListener = session.addScreenListener(coalescer::requestRedraw)
        onDispose {
            removeListener()
            coalescer.cancelPending()
        }
    }
    DisposableEffect(view) {
        val terminal = view
        if (terminal != null) {
            val clipboard = terminal.context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            session.emulation.setClipboardCallbacks({ text -> clipboard.setPrimaryClip(ClipData.newPlainText("终端", text)) }, {
                clipboard.primaryClip?.getItemAt(0)?.coerceToText(terminal.context)?.let { session.emulation.emulator.paste(it.toString()) }
            })
        }
        onDispose { session.emulation.setClipboardCallbacks(null, null) }
    }

    Column(Modifier.fillMaxSize().testTag("terminal-page")) {
        Row(Modifier.fillMaxWidth().padding(start = AppLayout.gutter, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(state.cwd.replaceFirst(EmbeddedRuntime.HOME, "~").ifBlank { "终端" }, Modifier.weight(1f),
                fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (state.starting) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else if (state.running) TextButton(onClick = session::stop) { Text("结束终端") }
            else TextButton(onClick = onStart) { Text(if (state.generation == 0L) "启动终端" else "重新启动") }
            AppMenuAnchor { captureAnchor ->
                TextButton(onClick = { captureAnchor(); menu = true }) { Text("更多") }
                AppDropdownMenu(expanded = menu, onDismissRequest = { menu = false },
                    modifier = Modifier.testTag("terminal-more-menu")) {
                    AppMenuItem("粘贴", enabled = state.running, onClick = { menu = false; session.emulation.onPasteTextFromClipboard() })
                    AppMenuItem("清屏", shortcut = "Ctrl+L", enabled = state.running, onClick = { menu = false; session.writeInput("\u000c") })
                    AppMenuDivider()
                    AppMenuItem("字号 +", enabled = textSize < 24, onClick = { textSize = (textSize + 1).coerceAtMost(24); menu = false })
                    AppMenuItem("字号 −", enabled = textSize > 10, onClick = { textSize = (textSize - 1).coerceAtLeast(10); menu = false })
                    AppMenuDivider()
                    listOf("Home" to KeyEvent.KEYCODE_MOVE_HOME, "End" to KeyEvent.KEYCODE_MOVE_END,
                        "PgUp" to KeyEvent.KEYCODE_PAGE_UP, "PgDn" to KeyEvent.KEYCODE_PAGE_DOWN,
                        "Delete" to KeyEvent.KEYCODE_FORWARD_DEL).forEach { (label, code) ->
                        AppMenuItem(label, enabled = state.running, onClick = { menu = false; key(code) })
                    }
                    AppMenuDivider()
                    (1..12).forEach { number ->
                        AppMenuItem("F$number", enabled = state.running, onClick = { menu = false; key(KeyEvent.KEYCODE_F1 + number - 1) })
                    }
                }
            }
        }
        state.error?.let { message ->
            Text(message, Modifier.fillMaxWidth().padding(horizontal = AppLayout.gutter, vertical = 4.dp),
                fontSize = 14.sp, color = MaterialTheme.colorScheme.error)
        }
        AndroidView(
            factory = { context ->
                TerminalView(context, null).apply {
                    tag = "terminal-native-view"
                    contentDescription = "交互终端"
                    setBackgroundColor(session.emulation.emulator.mColors.mCurrentColors[TextStyle.COLOR_INDEX_BACKGROUND])
                    isFocusable = true
                    isFocusableInTouchMode = true
                    setTerminalViewClient(object : TerminalViewClient {
                        override fun onScale(scale: Float): Float {
                            if (scale > 1.1f || scale < 0.9f) {
                                textSize = (textSize + if (scale > 1f) 1 else -1).coerceIn(10, 24)
                                return 1f
                            }
                            return scale
                        }
                        override fun onSingleTapUp(event: MotionEvent) {
                            if (session.state.value.running) showKeyboard(this@apply)
                        }
                        override fun shouldBackButtonBeMappedToEscape() = false
                        override fun shouldEnforceCharBasedInput() = true
                        override fun shouldUseCtrlSpaceWorkaround() = false
                        override fun isTerminalViewSelected() = hasFocus()
                        override fun copyModeChanged(copyMode: Boolean) { }
                        override fun onKeyDown(keyCode: Int, event: KeyEvent, terminal: com.termux.terminal.TerminalSession) = !session.state.value.running
                        override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean { keys.consume(); return false }
                        override fun onLongPress(event: MotionEvent) = false
                        override fun readControlKey() = keys.control
                        override fun readAltKey() = keys.alt
                        override fun readShiftKey() = false
                        override fun readFnKey() = false
                        override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, terminal: com.termux.terminal.TerminalSession): Boolean {
                            keys.consume()
                            return !session.state.value.running
                        }
                        override fun onEmulatorSet() { setTerminalCursorBlinkerState(true, true) }
                        override fun logError(tag: String, message: String) = session.emulation.logError(tag, message)
                        override fun logWarn(tag: String, message: String) = session.emulation.logWarn(tag, message)
                        override fun logInfo(tag: String, message: String) { }
                        override fun logDebug(tag: String, message: String) { }
                        override fun logVerbose(tag: String, message: String) { }
                        override fun logStackTraceWithMessage(tag: String, message: String, error: Exception) = session.emulation.logStackTraceWithMessage(tag, message, error)
                        override fun logStackTrace(tag: String, error: Exception) = session.emulation.logStackTrace(tag, error)
                    })
                    setTextSize(pixels)
                    setTypeface(Typeface.MONOSPACE)
                    setTerminalCursorBlinkerRate(500)
                    attachSession(session.emulation)
                    resizeBinding[0] = TerminalImeResize(this)
                    rendered.fill(-1)
                    view = this
                }
            },
            modifier = Modifier.weight(1f).fillMaxWidth().testTag("terminal-screen"),
            update = { terminal ->
                terminal.setBackgroundColor(session.emulation.emulator.mColors.mCurrentColors[TextStyle.COLOR_INDEX_BACKGROUND])
                if (rendered[1] != pixels.toLong()) {
                    terminal.setTextSize(pixels)
                    rendered[1] = pixels.toLong()
                }
                if (rendered[0] != state.generation) {
                    terminal.onScreenUpdated()
                    rendered[0] = state.generation
                }
            },
            onRelease = { terminal ->
                resizeBinding[0]?.dispose()
                resizeBinding[0] = null
                terminal.setTerminalCursorBlinkerState(false, true)
                terminal.stopTextSelectionMode()
            },
        )
        if (state.exitCode != null && !state.running) Text("终端已退出 · ${state.exitCode}",
            Modifier.padding(horizontal = AppLayout.gutter, vertical = 4.dp), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        TerminalKeyBar(listOf(
            TerminalKey("Esc", { key(KeyEvent.KEYCODE_ESCAPE) }),
            TerminalKey("Tab", { key(KeyEvent.KEYCODE_TAB) }),
            TerminalKey("Ctrl", { keys.control = !keys.control }, keys.control),
            TerminalKey("Alt", { keys.alt = !keys.alt }, keys.alt),
            TerminalKey("Ctrl+C", session::interrupt),
            TerminalKey("Ctrl+D", session::endInput),
            TerminalKey("↑", { key(KeyEvent.KEYCODE_DPAD_UP) }),
            TerminalKey("↓", { key(KeyEvent.KEYCODE_DPAD_DOWN) }),
            TerminalKey("←", { key(KeyEvent.KEYCODE_DPAD_LEFT) }),
            TerminalKey("→", { key(KeyEvent.KEYCODE_DPAD_RIGHT) }),
            TerminalKey("键盘", { view?.let(::showKeyboard) }),
        ), state.running)
    }
}

private data class TerminalKey(val label: String, val onClick: () -> Unit, val selected: Boolean = false)

@Composable
private fun TerminalKeyBar(keys: List<TerminalKey>, enabled: Boolean) {
    val density = LocalDensity.current
    val style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, lineHeight = 18.sp)
    val textMeasurer = rememberTextMeasurer()
    val measured = remember(style, density) { textMeasurer.measure("Ctrl+C", style = style) }
    val minimumWidth = maxOf(48.dp, with(density) { measured.size.width.toDp() } + 4.dp)
    val height = maxOf(40.dp, with(density) { style.lineHeight.toDp() } + 8.dp)
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides height) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp).testTag("terminal-key-bar")) {
            val capacity = ((maxWidth + 2.dp) / (minimumWidth + 2.dp)).toInt().coerceAtLeast(1)
            val columns = if (capacity >= keys.size) keys.size else capacity.coerceAtMost(6)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                keys.chunked(columns).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        row.forEachIndexed { index, key ->
                            TextButton(
                                onClick = key.onClick,
                                enabled = enabled,
                                modifier = Modifier.weight(if (index == row.lastIndex) (columns - row.size + 1).toFloat() else 1f)
                                    .height(height).testTag("terminal-key-${key.label}").semantics { selected = key.selected },
                                contentPadding = PaddingValues(horizontal = 2.dp),
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.textButtonColors(
                                    containerColor = if (key.selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                                    contentColor = if (key.selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.primary,
                                ),
                            ) { Text(key.label, style = style, maxLines = 1) }
                        }
                    }
                }
            }
        }
    }
}

private fun showKeyboard(view: TerminalView) {
    view.requestFocus()
    (view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(view, 0)
}

internal class TerminalScreenRedrawCoalescer(
    private val schedule: (Runnable) -> Unit,
    private val cancel: (Runnable) -> Unit,
    private val onRedraw: () -> Unit,
) {
    private var scheduled = false
    private val redraw = Runnable {
        scheduled = false
        onRedraw()
    }

    fun requestRedraw() {
        if (scheduled) return
        scheduled = true
        schedule(redraw)
    }

    fun cancelPending() {
        if (!scheduled) return
        scheduled = false
        cancel(redraw)
    }
}

private class TerminalModifiers {
    var control by mutableStateOf(false)
    var alt by mutableStateOf(false)
    fun consume(): Int {
        val value = (if (control) KeyHandler.KEYMOD_CTRL else 0) or (if (alt) KeyHandler.KEYMOD_ALT else 0)
        control = false
        alt = false
        return value
    }
}
