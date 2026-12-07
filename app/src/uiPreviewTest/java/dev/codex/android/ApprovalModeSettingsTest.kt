package dev.codex.android

import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class ApprovalModeSettingsTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Before @After fun reset() {
        check(context.packageName in setOf("dev.codex.android.preview", "dev.codex.android.settings.preview"))
        check(context.getSharedPreferences("runtime", Context.MODE_PRIVATE).edit().remove("approvalMode").commit())
    }

    @Test fun selectsEachPresetAndKeepsTheChoiceAcrossRecreation() {
        ActivityScenario.launch<RenderPreviewActivity>(
            Intent(context, RenderPreviewActivity::class.java).putExtra("scene", "approval-mode")).use { activity ->
            compose.onNodeWithTag("settings-root-page").assertIsDisplayed()
            compose.onNodeWithTag("approval-mode-setting").performScrollTo().performClick()
            compose.onNodeWithTag("approval-mode-menu").assertIsDisplayed()
            for (mode in ApprovalMode.entries) compose.onNodeWithTag("approval-mode-${mode.id}").assertTextContains(mode.label)
            compose.onNodeWithTag("approval-mode-ask").assertIsSelected()
            assertEquals(1, compose.onAllNodesWithContentDescription("当前").fetchSemanticsNodes().size)
            capturePreviewScreenshot("approval-mode.png")
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            compose.onNodeWithTag("approval-mode-menu").assertDoesNotExist()
            compose.onNodeWithTag("settings-root-page").assertIsDisplayed()
            compose.onNodeWithTag("approval-mode-setting").assertTextContains("每次询问").performClick()
            compose.onNodeWithTag("approval-mode-full").performClick()
            compose.waitUntil(5000) { EmbeddedRuntime(context).get("approvalMode") == "full" }
            compose.onNodeWithTag("approval-mode-menu").assertDoesNotExist()
            compose.onNodeWithTag("approval-mode-setting").assertTextContains("完全访问")
            activity.recreate()
            compose.onNodeWithTag("approval-mode-setting").performScrollTo().assertTextContains("完全访问").performClick()
            compose.onNodeWithTag("approval-mode-full").assertIsSelected().assertContentDescriptionContains("当前")
            assertEquals(1, compose.onAllNodesWithContentDescription("当前").fetchSemanticsNodes().size)
            compose.onNodeWithTag("approval-mode-auto").performClick()
            compose.waitUntil(5000) { EmbeddedRuntime(context).get("approvalMode") == "auto" }
            compose.onNodeWithTag("approval-mode-setting").assertTextContains("自动审查").performClick()
            compose.onNodeWithTag("approval-mode-auto").assertIsSelected().assertContentDescriptionContains("当前")
            compose.onNodeWithTag("approval-mode-ask").performClick()
            compose.waitUntil(5000) { EmbeddedRuntime(context).get("approvalMode") == "ask" }
            compose.onNodeWithTag("approval-mode-setting").assertTextContains("每次询问")
            compose.onNodeWithTag("approval-mode-menu").assertDoesNotExist()
        }
    }
}
