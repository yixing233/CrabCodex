package dev.codex.android

import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TerminalTabsTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun independentTerminalTabsKeepTheirOwnProcessesAndBuffers() = runBlocking {
        TerminalRuntime.tabs.value.forEach { TerminalRuntime.close(it.id) }
        ActivityScenario.launch(MainActivity::class.java).use {
            try {
                suspend fun awaitRunning(session: TerminalSession) = withTimeout(30000) {
                    while (!session.state.value.running) {
                        check(session.state.value.error == null) { session.state.value.toString() }
                        delay(50)
                    }
                }
                suspend fun awaitOutput(session: TerminalSession, value: String) = withTimeout(15000) {
                    while (!session.state.value.output.contains(value)) delay(50)
                }

                compose.onNodeWithContentDescription("打开右侧栏").performClick()
                compose.onNodeWithTag("tools-terminal-card").performClick()
                val first = TerminalRuntime.tabs.value.single()
                awaitRunning(first.session)
                first.session.writeInput("printf 'first-tab-%s\\n' 'ok'\r")
                awaitOutput(first.session, "first-tab-ok")

                compose.onNodeWithTag("workspace-new-tab").performClick()
                compose.onNodeWithTag("workspace-new-terminal").performClick()
                val second = TerminalRuntime.tabs.value.last()
                assertNotEquals(first.id, second.id)
                awaitRunning(second.session)
                second.session.writeInput("printf 'second-tab-%s\\n' 'ok'\r")
                awaitOutput(second.session, "second-tab-ok")
                assertFalse(first.session.state.value.output.contains("second-tab-ok"))
                assertFalse(second.session.state.value.output.contains("first-tab-ok"))

                compose.onNodeWithTag("workspace-terminal-tab-${first.id}").performClick().assertIsSelected()
                compose.onNodeWithTag("terminal-page").assertIsSelected()
                compose.onNodeWithTag("workspace-terminal-tab-${second.id}").performClick().assertIsSelected()
                compose.onNodeWithTag("workspace-tabs-toggle").performClick()
                compose.onNodeWithTag("workspace-terminal-tab-${first.id}-drawer").assertIsSelected()
                compose.onNodeWithTag("workspace-terminal-tab-${second.id}-drawer").assertIsSelected()
                compose.onNodeWithTag("workspace-tab-title-terminal:${first.id}", useUnmergedTree = true).assertExists()
                compose.onNodeWithTag("workspace-tab-title-terminal:${second.id}", useUnmergedTree = true).assertExists()

                compose.onNodeWithContentDescription("关闭终端标签").performClick()
                assertTrue(TerminalRuntime.tabs.value.none { it.id == second.id })
                assertTrue(first.session.state.value.running)
                assertTrue(first.session.state.value.output.contains("first-tab-ok"))
            } finally {
                TerminalRuntime.tabs.value.forEach { TerminalRuntime.close(it.id) }
            }
        }
    }
}
