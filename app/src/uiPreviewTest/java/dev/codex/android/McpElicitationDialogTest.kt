package dev.codex.android

import android.content.Intent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test

class McpElicitationDialogTest {
    @get:Rule val compose = createEmptyComposeRule()
    private fun launch(scene: String) = ActivityScenario.launch<RenderPreviewActivity>(
        Intent(InstrumentationRegistry.getInstrumentation().targetContext, RenderPreviewActivity::class.java).putExtra("scene", scene))

    @Test fun formValidatesInputAndReturnsTypedAnswers() {
        launch("mcp-form").use {
            compose.onNodeWithText("发送回答").assertIsNotEnabled()
            compose.onNodeWithTag("mcp-field-name").performTextInput("测试")
            compose.onNodeWithText("发送回答").assertIsEnabled()
            capturePreviewScreenshot("mcp-elicitation-form.png")
            compose.onNodeWithText("发送回答").performClick()
            compose.onNodeWithTag("mcp-result").assertTextContains("\"count\":2", substring = true)
            compose.onNodeWithTag("mcp-result").assertTextContains("\"action\":\"accept\"", substring = true)
        }
    }

    @Test fun urlOpeningIsSeparateFromConfirmationAndCancelUsesTheMcpResponseShape() {
        launch("mcp-url").use {
            capturePreviewScreenshot("mcp-elicitation-url.png")
            compose.onNodeWithText("打开验证页面").performClick()
            compose.onNodeWithText("已完成，继续").assertIsDisplayed()
            compose.onNodeWithText("取消").performClick()
            compose.onNodeWithTag("mcp-opened-url").assertTextEquals("https://example.test/verify")
            compose.onNodeWithTag("mcp-result").assertTextContains("\"action\":\"cancel\"", substring = true)
            compose.onNodeWithTag("mcp-result").assertTextContains("\"content\":null", substring = true)
        }
    }
}
