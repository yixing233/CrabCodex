package dev.codex.android

import android.content.Intent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import com.termux.view.TerminalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult

class TerminalPanelTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun streamsInputAndKeepsTerminalAndChatDraftsAcrossNavigation() {
        val session = TerminalRuntime.session
        session.stop()
        session.start("/root") {
            ProcessBuilder("/system/bin/sh", "-c", """
                printf '%s\n' '{"type":"ready","cwd":"/root"}' '{"type":"output","data":"\u001b[32m~/projects/app\u001b[0m $ ls\r\n\u001b[34msrc  docs\u001b[0m  README.md\r\n~/projects/app $ "}'
                while IFS= read -r message; do
                    case "${'$'}message" in
                        *'"type":"input"'*) printf '%s\n' "${'$'}message" | /system/bin/toybox sed 's/"type":"input"/"type":"output"/' ;;
                        *'"type":"close"'*) exit 0 ;;
                    esac
                done
            """.trimIndent()).start()
        }
        compose.waitUntil(5000) { session.state.value.running }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = Intent(context, RenderPreviewActivity::class.java).putExtra("scene", "layout-workspace")
        try {
            ActivityScenario.launch<RenderPreviewActivity>(intent).use { scenario ->
                compose.onNodeWithTag("composer-input").performTextInput("保留聊天草稿")
                compose.onNodeWithContentDescription("打开右侧栏").performClick()
                compose.onNodeWithTag("tools-terminal-card").assertIsDisplayed().performClick()
                compose.onNodeWithTag("terminal-page").assertIsDisplayed()
                compose.onNodeWithTag("terminal-screen").assertIsDisplayed()
                compose.onNodeWithText("更多").performClick()
                compose.onNodeWithText("粘贴").assertIsEnabled()
                capturePreviewScreenshot("terminal-more-menu.png")
                compose.onNodeWithText("F12").performScrollTo().assertIsDisplayed().performClick()
                compose.onNodeWithTag("terminal-more-menu").assertDoesNotExist()
                compose.onNodeWithText("更多").performClick()
                compose.onNodeWithText("字号 +").performScrollTo().performClick()
                compose.onNodeWithTag("terminal-more-menu").assertDoesNotExist()
                scenario.onActivity { current ->
                    val terminal = current.window.decorView.findViewWithTag<TerminalView>("terminal-native-view")
                    terminal.requestFocus()
                    terminal.onCreateInputConnection(EditorInfo()).commitText("echo 保留终端输入", 1)
                }
                compose.waitUntil(5000) { session.state.value.output.contains("echo 保留终端输入") }
                compose.waitForIdle()
                capturePreviewScreenshot("terminal-panel.png")
                val bar = compose.onNodeWithTag("terminal-key-bar").fetchSemanticsNode().boundsInRoot
                listOf("Esc", "Tab", "Ctrl", "Alt", "Ctrl+C", "Ctrl+D", "↑", "↓", "←", "→", "键盘").forEach { label ->
                    val node = compose.onNodeWithTag("terminal-key-$label").assertIsDisplayed()
                    val bounds = node.fetchSemanticsNode().boundsInRoot
                    assertTrue("$label must fit inside the key bar", bounds.left >= bar.left && bounds.right <= bar.right && bounds.top >= bar.top && bounds.bottom <= bar.bottom)
                    val layouts = mutableListOf<TextLayoutResult>()
                    compose.onNodeWithText(label, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                    assertTrue("$label must remain readable: ${layouts.map { "size=${it.size}, paragraph=${it.multiParagraph.width}, input=${it.layoutInput.constraints}" }}", layouts.isNotEmpty() && layouts.all {
                        it.multiParagraph.width <= it.layoutInput.constraints.maxWidth + 1 && !it.didOverflowHeight && !it.isLineEllipsized(0)
                    })
                }
                val ctrl = compose.onNodeWithTag("terminal-key-Ctrl")
                val alt = compose.onNodeWithTag("terminal-key-Alt")
                val originalCtrl = ctrl.fetchSemanticsNode().boundsInRoot
                val originalAlt = alt.fetchSemanticsNode().boundsInRoot
                ctrl.performClick().assertIsSelected()
                alt.performClick().assertIsSelected()
                assertEquals(originalCtrl, ctrl.fetchSemanticsNode().boundsInRoot)
                assertEquals(originalAlt, alt.fetchSemanticsNode().boundsInRoot)
                capturePreviewScreenshot("terminal-keys-selected.png")
                ctrl.performClick().assertIsNotSelected()
                alt.performClick().assertIsNotSelected()
                capturePreviewScreenshot("terminal-panel.png")
                val revision = session.state.value.generation
                val terminalId = TerminalRuntime.tabs.value.first { it.session === session }.id
                compose.onNodeWithTag("workspace-terminal-tab-$terminalId").assertIsSelected()
                compose.onNodeWithTag("workspace-tab-changes").assertDoesNotExist()
                compose.onNodeWithContentDescription("返回工具").performClick()
                compose.onNodeWithTag("tools-changes-card").performClick()
                compose.onNodeWithTag("workspace-tab-changes").performClick().assertIsSelected()
                compose.onNodeWithTag("workspace-new-tab").performClick()
                capturePreviewScreenshot("workspace-create-menu.png")
                compose.onNodeWithTag("workspace-new-browser-tab").performClick()
                compose.onAllNodes(hasContentDescription("切换浏览器", substring = true)).onFirst().assertIsSelected()
                compose.onNodeWithTag("browser-page").assertIsDisplayed()
                compose.onNodeWithTag("workspace-terminal-tab-$terminalId").performClick().assertIsSelected()
                assertEquals(true, session.state.value.output.contains("echo 保留终端输入"))
                scenario.recreate()
                compose.onNodeWithTag("terminal-page").assertIsDisplayed()
                assertEquals(true, session.state.value.output.contains("echo 保留终端输入"))
                assertEquals(revision, session.state.value.generation)
                compose.onNodeWithContentDescription("关闭侧栏").performClick()
                compose.onNodeWithTag("composer-input").assertTextEquals("保留聊天草稿")
                compose.onNodeWithContentDescription("打开右侧栏").performClick()
                compose.onNodeWithTag("tools-terminal-card").performClick()
                compose.onNodeWithTag("terminal-screen").assertIsDisplayed()
                compose.waitForIdle()
                assertEquals(true, session.state.value.output.contains("echo 保留终端输入"))
                scenario.onActivity { current ->
                    val terminal = current.window.decorView.findViewWithTag<TerminalView>("terminal-native-view")
                    terminal.onKeyDown(KeyEvent.KEYCODE_ENTER, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                }
                compose.onNodeWithText("结束终端").performClick()
                compose.onNodeWithText("Tab").assertIsNotEnabled()
                compose.onNodeWithText("重新启动").assertIsDisplayed()
                compose.onNodeWithText("更多").performClick()
                compose.onNodeWithText("粘贴").assertIsNotEnabled()
                compose.onNodeWithText("F12").performScrollTo().assertIsNotEnabled()
                InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                compose.onNodeWithTag("terminal-more-menu").assertDoesNotExist()
                scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
                compose.onNodeWithTag("tools-terminal-card").assertIsDisplayed()
            }
        } finally { session.stop() }
    }
}
