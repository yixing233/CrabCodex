package dev.codex.android

import android.content.Context
import android.content.Intent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.positionOnScreen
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

    @Test fun followsTouchPositionAndKeepsTheMenuInsideTheScreen() {
        ActivityScenario.launch<RenderPreviewActivity>(
            Intent(context, RenderPreviewActivity::class.java).putExtra("scene", "approval-mode")).use {
            val setting = compose.onNodeWithTag("approval-mode-setting").performScrollTo()
            fun menuBounds(): Rect {
                val node = compose.onNodeWithTag("approval-mode-menu").assertIsDisplayed().fetchSemanticsNode()
                return compose.runOnIdle {
                    val coordinates = node.layoutInfo.coordinates
                    val position = coordinates.positionOnScreen()
                    Rect(position.x, position.y, position.x + coordinates.size.width, position.y + coordinates.size.height)
                }
            }
            fun dismiss() {
                InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
                compose.onNodeWithTag("approval-mode-menu").assertDoesNotExist()
                setting.assertTextContains("每次询问")
            }
            val density = context.resources.displayMetrics.density
            val screenWidth = context.resources.displayMetrics.widthPixels
            setting.performTouchInput { click(Offset(width * 0.1f, height / 2f)) }
            val left = menuBounds()
            capturePreviewScreenshot("approval-mode-left.png")
            dismiss()
            setting.performTouchInput { click(Offset(width * 0.9f, height / 2f)) }
            val right = menuBounds()
            capturePreviewScreenshot("approval-mode-right.png")
            assertTrue("Menu follows the touch horizontally: $left -> $right", right.left > left.left + 24f * density)
            assertTrue("Left edge stays inset", left.left >= 12f * density - 1f)
            assertTrue("Right edge stays inset", right.right <= screenWidth - 12f * density + 1f)
            dismiss()
            setting.performClick()
            val centered = menuBounds()
            assertEquals(screenWidth / 2f, centered.center.x, 2f)
            assertTrue(centered.left > left.left && centered.left < right.left)
            dismiss()
            setting.performTouchInput {
                down(Offset(width * 0.9f, height / 2f))
                cancel()
            }
            compose.onNodeWithTag("approval-mode-menu").assertDoesNotExist()
            setting.performClick()
            assertEquals("Cancelled gestures do not leave a stale accessibility anchor",
                screenWidth / 2f, menuBounds().center.x, 2f)
            dismiss()
        }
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
