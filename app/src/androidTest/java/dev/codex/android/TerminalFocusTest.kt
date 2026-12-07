package dev.codex.android

import android.content.Context
import android.util.Log
import android.view.Choreographer
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import com.termux.view.TerminalView
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class TerminalFocusTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun keyboardAnimationsResizeOnceAndKeepHistoryAndPendingInput() = runBlocking {
        val session = TerminalRuntime.session
        session.stop()
        ActivityScenario.launch(MainActivity::class.java).use { activity ->
            var sampling: Choreographer.FrameCallback? = null
            try {
                compose.onNodeWithContentDescription("打开右侧栏").performClick()
                compose.onNodeWithTag("tools-terminal-card").performClick()
                compose.onNodeWithTag("terminal-screen").assertIsDisplayed()
                suspend fun awaitOutput(value: String) = withTimeout(10000) {
                    while (!session.state.value.output.contains(value)) delay(25)
                }
                withTimeout(20000) { while (!session.state.value.running) delay(25) }
                session.writeInput("printf 'focus-%s\\n' 'one' 'two' 'three'\r")
                awaitOutput("\nfocus-three")
                session.writeInput("printf 'draft-%s\\n' 'kept'")
                awaitOutput("draft-%s")
                delay(150)

                var terminal: TerminalView? = null
                var originalRows = 0
                var originalText = ""
                val grids = mutableListOf<Int>()
                fun beginSample() = activity.onActivity { current ->
                    terminal = current.window.decorView.findViewWithTag("terminal-native-view")
                    val emulator = checkNotNull(terminal).mEmulator
                    grids.clear()
                    grids.add(emulator.mRows)
                    sampling = object : Choreographer.FrameCallback {
                        override fun doFrame(time: Long) {
                            val rows = terminal!!.mEmulator.mRows
                            if (grids.last() != rows) grids.add(rows)
                            Choreographer.getInstance().postFrameCallback(this)
                        }
                    }
                    Choreographer.getInstance().postFrameCallback(sampling!!)
                }
                fun endSample(): List<Int> {
                    var result = emptyList<Int>()
                    activity.onActivity {
                        Choreographer.getInstance().removeFrameCallback(sampling!!)
                        sampling = null
                        result = grids.toList()
                    }
                    return result
                }
                activity.onActivity { current ->
                    terminal = current.window.decorView.findViewWithTag("terminal-native-view")
                    originalRows = terminal!!.mEmulator.mRows
                    originalText = terminal!!.mEmulator.screen.transcriptText
                    terminal!!.clearFocus()
                    terminal!!.requestFocus()
                    assertEquals(originalText, terminal!!.mEmulator.screen.transcriptText)
                }
                repeat(2) {
                    beginSample()
                    activity.onActivity { current ->
                        terminal!!.requestFocus()
                        (current.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                            .showSoftInput(terminal!!, 0)
                    }
                    withTimeout(10000) {
                        var visible = false
                        while (!visible) {
                            activity.onActivity { current -> visible = current.window.decorView.rootWindowInsets.isVisible(WindowInsets.Type.ime()) }
                            if (!visible) delay(25)
                        }
                    }
                    delay(700)
                    val opening = endSample()
                    assertTrue("Keyboard opening resized the terminal repeatedly: $opening", opening.size <= 2)
                    assertTrue("Keyboard must reduce the terminal height: $opening", opening.last() < originalRows)
                    activity.onActivity { assertEquals(originalText, terminal!!.mEmulator.screen.transcriptText) }

                    beginSample()
                    activity.onActivity { current ->
                        (current.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                            .hideSoftInputFromWindow(terminal!!.windowToken, 0)
                        terminal!!.clearFocus()
                    }
                    delay(700)
                    val closing = endSample()
                    Log.i("TerminalFocusTest", "Opening rows: $opening; closing rows: $closing")
                    assertTrue("Keyboard closing resized the terminal repeatedly: $closing", closing.size <= 2)
                    assertEquals(originalRows, closing.last())
                    activity.onActivity { assertEquals(originalText, terminal!!.mEmulator.screen.transcriptText) }
                }
                session.writeInput("\r")
                awaitOutput("\ndraft-kept")
            } finally {
                activity.onActivity { sampling?.let { Choreographer.getInstance().removeFrameCallback(it) } }
                session.stop()
            }
        }
    }
}
