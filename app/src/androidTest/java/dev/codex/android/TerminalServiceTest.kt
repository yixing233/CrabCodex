package dev.codex.android

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import android.view.KeyEvent
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import com.termux.view.TerminalView

class TerminalServiceTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun opensRealTerminalAndKeepsItRunningOutsideThePanel() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val session = TerminalRuntime.session
        suspend fun awaitOutput(value: String) {
            try {
                withTimeout(10000) { while (!session.state.value.output.contains(value)) delay(50) }
            } catch (error: Exception) {
                throw AssertionError("Awaiting $value; running=${session.state.value.running}; error=${session.state.value.error}; output=${session.state.value.output.takeLast(3000)}", error)
            }
        }
        session.stop()
        ActivityScenario.launch(MainActivity::class.java).use { activity ->
            try {
                compose.onNodeWithContentDescription("打开右侧栏").performClick()
                compose.onNodeWithTag("tools-terminal-card").performClick()
                withTimeout(20000) {
                    while (!session.state.value.running) {
                        check(session.state.value.error == null) { session.state.value.toString() }
                        delay(50)
                    }
                }
                assertTrue(RuntimeService.isRunning)
                compose.onNodeWithTag("terminal-screen").assertIsDisplayed()
                fun input(text: String, enter: Boolean = true) = activity.onActivity { current ->
                    val view = current.window.decorView.findViewWithTag<TerminalView>("terminal-native-view")
                    checkNotNull(view)
                    view.requestFocus()
                    view.onCreateInputConnection(EditorInfo()).commitText(text, 1)
                    if (enter) view.onKeyDown(KeyEvent.KEYCODE_ENTER, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                }
                input("printf 'service-%s\\n' 'ok'")
                awaitOutput("service-ok")
                // IME composition should remain local until the Chinese text is committed.
                input("printf '%s\\n' '", enter = false)
                activity.onActivity { current ->
                    val view = current.window.decorView.findViewWithTag<TerminalView>("terminal-native-view")
                    val connection = view.onCreateInputConnection(EditorInfo())
                    connection.setComposingText("zhongwen", 1)
                    connection.commitText("中文输入", 1)
                }
                input("'")
                awaitOutput("\n中文输入")
                input("ech", enter = false)
                compose.onNodeWithText("Tab").performClick()
                input(" toolbar-ok")
                awaitOutput("\ntoolbar-ok")
                compose.waitForIdle()
                val screenshot = instrumentation.uiAutomation.takeScreenshot()
                File(context.filesDir, "terminal-device.png").outputStream().use {
                    screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
                }
                screenshot.recycle()
                compose.onNodeWithText("键盘").performClick()
                withTimeout(10000) {
                    var visible = false
                    while (!visible) {
                        activity.onActivity { current ->
                            visible = current.window.decorView.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true
                        }
                        if (!visible) delay(50)
                    }
                }
                val revision = session.state.value.generation
                input("echo retained-", enter = false)
                activity.recreate()
                compose.onNodeWithTag("terminal-page").assertIsDisplayed()
                assertEquals(revision, session.state.value.generation)
                input("input")
                awaitOutput("\nretained-input")
                input("sleep 1; printf 'background-%s\\n' 'ok'")
                compose.onNodeWithContentDescription("关闭侧栏").performClick()
                compose.onNodeWithTag("composer-input").assertIsDisplayed()
                awaitOutput("background-ok")
                assertTrue(session.state.value.running)
                compose.onNodeWithContentDescription("打开右侧栏").performClick()
                compose.onNodeWithTag("tools-terminal-card").performClick()
                compose.onNodeWithTag("terminal-page").assertIsDisplayed()
                assertEquals(revision, session.state.value.generation)
            } finally { session.stop() }
        }
    }
}
