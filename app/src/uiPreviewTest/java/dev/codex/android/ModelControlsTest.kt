package dev.codex.android

import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ModelControlsTest {
    @get:Rule val compose = createEmptyComposeRule()
    private fun launch() = ActivityScenario.launch<RenderPreviewActivity>(Intent(
        InstrumentationRegistry.getInstrumentation().targetContext, RenderPreviewActivity::class.java).putExtra("scene", "models"))

    @Test fun switchesModelAndReasoningThenLocksDuringExecution() {
        launch().use {
            compose.onNodeWithContentDescription("切换思考程度").performClick()
            compose.onNode(hasText("高") and hasAnyAncestor(hasTestTag("reasoning-menu"))).assertIsSelected()
            capturePreviewScreenshot("reasoning-menu.png")
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            compose.onNodeWithTag("reasoning-menu").assertDoesNotExist()
            compose.onNodeWithContentDescription("切换思考程度").performClick()
            compose.onNodeWithText("Ultra").performClick()
            compose.onNodeWithContentDescription("切换思考程度").assertTextContains("Ultra", substring = true)
            compose.onNodeWithContentDescription("切换模型").performClick()
            compose.onNodeWithText("Fast").performClick()
            compose.onNodeWithContentDescription("切换思考程度").assertTextContains("低", substring = true)
            compose.onNodeWithContentDescription("切换思考程度").performClick()
            compose.onNodeWithText("Ultra").assertDoesNotExist()
            compose.onNodeWithText("高", useUnmergedTree = true).performClick()
            compose.onNodeWithText("开始测试任务").performClick()
            compose.onNodeWithContentDescription("切换模型").assertIsNotEnabled()
            compose.onNodeWithContentDescription("切换思考程度").assertIsNotEnabled()
        }
    }
    @Test fun addsCustomModelAndUsesAvailableFallbackEfforts() {
        launch().use {
            compose.onNodeWithContentDescription("切换模型").performClick()
            compose.onNodeWithText("搜索或输入模型 ID").performTextInput("vendor/custom")
            compose.onNodeWithText("使用 vendor/custom").performClick()
            compose.onNodeWithContentDescription("切换模型").assertTextContains("vendor/custom", substring = true)
            compose.onNodeWithContentDescription("切换思考程度").performClick()
            compose.onNodeWithText("Ultra").assertDoesNotExist()
            compose.onNodeWithText("关闭").performClick()
            compose.onNodeWithContentDescription("切换思考程度").assertTextContains("关闭", substring = true)
        }
    }
    @Test fun dismissesMenuOutsideAndReopensWithTheSameSelection() {
        launch().use {
            compose.onNodeWithContentDescription("切换思考程度").performClick()
            val outside = compose.onNodeWithText("回复渲染预览").fetchSemanticsNode().boundsInRoot.center
            val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
            val eventTime = android.os.SystemClock.uptimeMillis()
            listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP).forEach { action ->
                val event = android.view.MotionEvent.obtain(eventTime, eventTime + action * 50, action, outside.x, outside.y, 0)
                try { automation.injectInputEvent(event, true) } finally { event.recycle() }
            }
            compose.waitUntil(3_000) { compose.onAllNodesWithTag("reasoning-menu").fetchSemanticsNodes().isEmpty() }
            compose.onNodeWithTag("reasoning-menu").assertDoesNotExist()
            compose.onNodeWithContentDescription("切换思考程度").performClick()
            compose.onNode(hasText("高") and hasAnyAncestor(hasTestTag("reasoning-menu"))).assertIsSelected()
            compose.onNodeWithText("Ultra").performClick()
            compose.onNodeWithContentDescription("切换思考程度").performClick()
            compose.onNode(hasText("Ultra") and hasAnyAncestor(hasTestTag("reasoning-menu"))).assertIsSelected()
        }
    }
    @Test fun capturesComposerAndModelSheet() {
        launch().use {
            compose.waitForIdle()
            fun screenshot(name: String) {
                capturePreviewScreenshot(name)
            }
            screenshot("model-controls.png")
            compose.onNodeWithContentDescription("切换模型").performClick()
            compose.onNodeWithText("搜索或输入模型 ID").assertIsDisplayed()
            val title = compose.onNodeWithText("选择模型").getUnclippedBoundsInRoot()
            val handle = compose.onNodeWithContentDescription("收起面板").getUnclippedBoundsInRoot()
            val refresh = compose.onNodeWithContentDescription("刷新模型列表").getUnclippedBoundsInRoot()
            assertEquals((title.top.value + title.bottom.value) / 2f, (handle.top.value + handle.bottom.value) / 2f, 1f)
            assertEquals((handle.top.value + handle.bottom.value) / 2f, (refresh.top.value + refresh.bottom.value) / 2f, 1f)
            assertTrue(title.right <= handle.left && handle.right <= refresh.left)
            compose.waitForIdle()
            screenshot("model-picker.png")
            compose.onNodeWithContentDescription("收起面板").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.Dismiss)
            compose.onNodeWithText("搜索或输入模型 ID").assertDoesNotExist()
        }
    }
    @Test fun selectionsPersistPerProviderAndPerModel() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName == "dev.codex.android.preview")
        val prefs = context.getSharedPreferences("model_selection", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        try {
            ModelSelectionStore(context).apply {
                save("first", "model-a", "high")
                save("first", "model-b", "low")
                save("second", "model-a", "medium")
            }
            ModelSelectionStore(context).apply {
                assertEquals("model-b", model("first"))
                assertEquals("high", effort("first", "model-a"))
                assertEquals("low", effort("first", "model-b"))
                assertEquals("medium", effort("second", "model-a"))
                assertEquals(listOf("model-b", "model-a"), recent("first"))
            }
        } finally { prefs.edit().clear().commit() }
    }
}
