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

class NavigationMotionTest {
    @get:Rule val compose = createEmptyComposeRule()
    private fun launch(scene: String = "layout-settings") = ActivityScenario.launch<RenderPreviewActivity>(
        Intent(InstrumentationRegistry.getInstrumentation().targetContext, RenderPreviewActivity::class.java)
            .putExtra("scene", scene))

    @Test fun panelAndSettingsNavigationPreserveReadingPosition() {
        launch("layout-reading").use { scenario ->
            compose.onNodeWithTag("messages").performTouchInput { swipeDown() }
            compose.onNodeWithText("最新回复").assertIsDisplayed()
            fun position() = compose.onNodeWithTag("messages").fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange].value()
            val before = position()
            compose.onNodeWithContentDescription("打开右侧栏").performClick()
            compose.onNodeWithTag("tools-changes-card").assertIsDisplayed()
            compose.onNodeWithText("当前会话暂无变更").assertDoesNotExist()
            capturePreviewScreenshot("workspace-tools-empty.png")
            compose.onNodeWithTag("tools-changes-card").performClick()
            compose.onNodeWithText("当前会话暂无变更").assertIsDisplayed()
            compose.onNodeWithTag("composer-input").assertDoesNotExist()
            capturePreviewScreenshot("workspace-panel-empty.png")
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithTag("tools-changes-card").assertIsDisplayed().performClick()
            compose.onNodeWithText("当前会话暂无变更").assertIsDisplayed()
            compose.onNodeWithContentDescription("关闭侧栏").performClick()
            compose.onNodeWithText("最新回复").assertIsDisplayed()
            assertEquals(before, position(), 1f)
            compose.onNodeWithContentDescription("菜单").performClick()
            compose.onNodeWithContentDescription("设置").performClick()
            compose.onNodeWithTag("settings-root-page").assertIsDisplayed()
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithText("最新回复").assertIsDisplayed()
            assertEquals(before, position(), 1f)
        }
    }

    @Test fun sidePanelFillsWorkspaceSlidesRightAndRestoresAfterRecreation() {
        launch("layout-workspace").use { scenario ->
            val workspace = compose.onNodeWithTag("workspace-primary").getUnclippedBoundsInRoot()
            compose.mainClock.autoAdvance = false
            compose.onNodeWithContentDescription("打开右侧栏").performClick()
            compose.mainClock.advanceTimeBy(96)
            val entering = compose.onNodeWithTag("workspace-side-panel").getUnclippedBoundsInRoot()
            assertTrue("Panel enters from the right: $entering", entering.left > workspace.left)
            capturePreviewScreenshot("workspace-panel-entering.png")
            compose.mainClock.advanceTimeBy(400)
            compose.mainClock.autoAdvance = true
            val panel = compose.onNodeWithTag("workspace-side-panel").getUnclippedBoundsInRoot()
            assertEquals(workspace.left.value, panel.left.value, 1f)
            assertEquals(workspace.top.value, panel.top.value, 1f)
            assertEquals(workspace.right.value, panel.right.value, 1f)
            assertEquals(workspace.bottom.value, panel.bottom.value, 1f)
            compose.onNodeWithTag("composer-input").assertDoesNotExist()
            compose.onNodeWithTag("workspace-primary").assertDoesNotExist()
            compose.onNodeWithTag("workspace-side-panel").performTouchInput { swipeRight() }
            compose.onNodeWithTag("drawer-new-thread").assertIsNotDisplayed()
            compose.onNodeWithContentDescription("关闭侧栏").assertIsDisplayed()
            scenario.recreate()
            compose.onNodeWithTag("workspace-side-panel").assertIsDisplayed()
            compose.onNodeWithTag("tools-changes-card").assertIsDisplayed()
            capturePreviewScreenshot("workspace-panel.png")
            compose.onNodeWithTag("tools-changes-card").performClick()
            compose.onNodeWithTag("tools-changes-card").assertDoesNotExist()
            compose.onNodeWithContentDescription("返回工具").assertIsDisplayed()
            scenario.recreate()
            compose.onNodeWithContentDescription("返回工具").assertIsDisplayed()
            capturePreviewScreenshot("workspace-changes.png")
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithTag("tools-changes-card").assertIsDisplayed().performClick()
            compose.onNodeWithContentDescription("返回工具").performClick()
            compose.onNodeWithTag("tools-changes-card").assertIsDisplayed()
            compose.mainClock.autoAdvance = false
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.mainClock.advanceTimeBy(96)
            val exiting = compose.onNodeWithTag("workspace-side-panel").getUnclippedBoundsInRoot()
            assertTrue("Panel exits to the right: $exiting", exiting.left > workspace.left)
            compose.mainClock.advanceTimeBy(400)
            compose.mainClock.autoAdvance = true
            compose.onNodeWithTag("workspace-side-panel").assertDoesNotExist()
            compose.onNodeWithTag("composer-input").assertIsDisplayed().performTextInput("保留这条草稿")
            compose.onNodeWithContentDescription("打开右侧栏").performClick()
            compose.onNodeWithTag("tools-changes-card").performClick()
            compose.onNodeWithContentDescription("关闭侧栏").performClick()
            compose.onNodeWithTag("composer-input").assertTextEquals("保留这条草稿")
            compose.mainClock.autoAdvance = false
            compose.onNodeWithContentDescription("打开右侧栏").performClick()
            compose.mainClock.advanceTimeBy(64)
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.mainClock.advanceTimeBy(400)
            compose.mainClock.autoAdvance = true
            compose.onNodeWithTag("workspace-side-panel").assertDoesNotExist()
            compose.onNodeWithTag("composer-input").assertIsDisplayed()
            compose.mainClock.autoAdvance = false
            compose.onNodeWithContentDescription("打开右侧栏").performClick()
            compose.mainClock.advanceTimeBy(400)
            compose.onNodeWithTag("tools-changes-card").performClick()
            compose.mainClock.advanceTimeBy(64)
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.mainClock.advanceTimeBy(48)
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.mainClock.advanceTimeBy(400)
            compose.mainClock.autoAdvance = true
            compose.onNodeWithTag("workspace-side-panel").assertDoesNotExist()
            compose.onNodeWithTag("composer-input").assertTextEquals("保留这条草稿")
        }
    }

    @Test fun forwardAndBackMoveInOppositeDirections() {
        launch().use { scenario ->
            compose.onNodeWithTag("settings-root-page").assertIsDisplayed()
            compose.mainClock.autoAdvance = false
            compose.onNodeWithText("账户与模型").performClick()
            compose.mainClock.advanceTimeBy(96)
            val entering = compose.onNodeWithTag("account-settings-page").getUnclippedBoundsInRoot()
            val leaving = compose.onNodeWithTag("settings-root-page").getUnclippedBoundsInRoot()
            assertTrue("Forward destination enters from right: $entering", entering.left.value > 0)
            assertTrue("Forward origin moves left: $leaving", leaving.left.value < 0)
            capturePreviewScreenshot("navigation-forward.png")
            compose.mainClock.advanceTimeBy(400)
            compose.onNodeWithTag("settings-root-page").assertDoesNotExist()
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.mainClock.advanceTimeBy(96)
            val returning = compose.onNodeWithTag("settings-root-page").getUnclippedBoundsInRoot()
            val exiting = compose.onNodeWithTag("account-settings-page").getUnclippedBoundsInRoot()
            assertTrue("Back destination enters from left: $returning", returning.left.value < 0)
            assertTrue("Back origin exits right: $exiting", exiting.left.value > 0)
            capturePreviewScreenshot("navigation-back.png")
            compose.mainClock.advanceTimeBy(400)
            compose.onNodeWithTag("account-settings-page").assertDoesNotExist()
            compose.onNodeWithTag("settings-root-page").assertIsDisplayed()
            compose.mainClock.autoAdvance = true
        }
    }

    @Test fun rapidBackDuringEditorExitReachesSettingsAndDrawerBackKeepsThePage() {
        launch().use { scenario ->
            compose.onNodeWithText("账户与模型").performClick()
            compose.onNodeWithText("添加供应商").performClick()
            compose.onNodeWithTag("provider-editor").assertIsDisplayed()
            compose.mainClock.autoAdvance = false
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.mainClock.advanceTimeBy(48)
            // The editor is still being drawn, but must no longer intercept Back.
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.mainClock.advanceTimeBy(500)
            compose.mainClock.autoAdvance = true
            compose.onNodeWithTag("settings-root-page").assertIsDisplayed()
            compose.onNodeWithTag("account-settings-page").assertDoesNotExist()
            compose.onNodeWithTag("provider-editor").assertDoesNotExist()
            compose.onNodeWithTag("provider-manager").assertDoesNotExist()
            compose.onNodeWithContentDescription("菜单").performClick()
            compose.onNodeWithTag("drawer-new-thread").assertIsDisplayed()
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithTag("settings-root-page").assertIsDisplayed()
            compose.onNodeWithTag("drawer-new-thread").assertIsNotDisplayed()
        }
    }

    @Test fun reversingAnUnfinishedPushLeavesOnlyTheRoot() {
        launch().use { scenario ->
            compose.onNodeWithText("账户与模型").assertIsDisplayed()
            compose.mainClock.autoAdvance = false
            compose.onNodeWithText("账户与模型").performClick()
            compose.mainClock.advanceTimeBy(64)
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.mainClock.advanceTimeBy(500)
            compose.mainClock.autoAdvance = true
            compose.onNodeWithTag("settings-root-page").assertIsDisplayed()
            compose.onNodeWithTag("account-settings-page").assertDoesNotExist()
            compose.onNodeWithText("账户与模型").performClick()
            compose.onNodeWithTag("account-settings-page").assertIsDisplayed()
        }
    }
}
