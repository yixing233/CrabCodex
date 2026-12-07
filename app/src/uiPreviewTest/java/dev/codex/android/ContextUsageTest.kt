package dev.codex.android

import android.content.Intent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Context and performance details share the ring; the composer has no external telemetry row. */
class ContextUsageTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun keepsTheRingAndHidesPerformanceTextOutsideTheComposer() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        ActivityScenario.launch<RenderPreviewActivity>(
            Intent(context, RenderPreviewActivity::class.java).putExtra("scene", "layout-workspace")).use {
            compose.waitForIdle()
            compose.onNodeWithTag("performance-bar").assertDoesNotExist()
            compose.onNodeWithText("速度 44 tok/s").assertDoesNotExist()
            compose.onNodeWithText("首字 0.8s").assertDoesNotExist()
            compose.onNodeWithText("缓存 84%").assertDoesNotExist()
            compose.onNodeWithText("上下文 19k/272k").assertDoesNotExist()
            compose.onNodeWithTag("context-ring").assertIsDisplayed()
            val composer = compose.onNodeWithTag("composer-input").getUnclippedBoundsInRoot()
            val ring = compose.onNodeWithTag("context-ring").getUnclippedBoundsInRoot()
            val send = compose.onNodeWithContentDescription("发送").getUnclippedBoundsInRoot()
            assertTrue("the ring sits inside the composer row", ring.top >= composer.bottom)
            assertTrue("the ring sits left of the send button", ring.right <= send.left)
            capturePreviewScreenshot("context-ring-workspace.png")
        }
    }

    @Test fun ringOpensContextBreakdownAndAllPerformanceDetails() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        ActivityScenario.launch<RenderPreviewActivity>(
            Intent(context, RenderPreviewActivity::class.java).putExtra("scene", "layout-workspace")).use {
            compose.waitForIdle()
            compose.onNodeWithTag("context-ring").performClick()
            compose.onNodeWithTag("context-sheet").assertIsDisplayed()
            compose.onNodeWithText("上下文使用情况").assertIsDisplayed()
            compose.onNodeWithText("19k / 272k").assertIsDisplayed()
            compose.onNodeWithText("系统").assertIsDisplayed()
            compose.onNodeWithText("工具").assertIsDisplayed()
            compose.onNodeWithText("消息").assertIsDisplayed()
            compose.onNodeWithTag("context-breakdown-bar").assertIsDisplayed()
            val bar = compose.onNodeWithTag("context-breakdown-bar").getUnclippedBoundsInRoot()
            val legend = compose.onNodeWithTag("context-breakdown-legend").getUnclippedBoundsInRoot()
            assertTrue("the percentages sit below the segmented bar", legend.top >= bar.bottom)
            compose.onNodeWithTag("context-share-0").assertTextEquals("94.2%")
            compose.onNodeWithTag("context-share-1").assertTextEquals("5.3%")
            compose.onNodeWithTag("context-share-2").assertTextEquals("0.5%")
            compose.onNodeWithText("占已用上下文 · 拆分为估算值").assertDoesNotExist()
            compose.onNodeWithText("累计输入").assertIsDisplayed()
            compose.onNodeWithText("47k").assertIsDisplayed()
            compose.onNodeWithText("累计输出").assertIsDisplayed()
            compose.onNodeWithText("3.4k").assertIsDisplayed()
            compose.onNodeWithText("缓存命中率").assertIsDisplayed()
            compose.onNodeWithText("输出速度").assertIsDisplayed()
            compose.onNodeWithText("44 tok/s").assertIsDisplayed()
            compose.onNodeWithText("84%").assertIsDisplayed()
            compose.onNodeWithText("首字延迟").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("0.8 秒").assertIsDisplayed()
            capturePreviewScreenshot("context-segmented-sheet.png")
        }
    }
}
