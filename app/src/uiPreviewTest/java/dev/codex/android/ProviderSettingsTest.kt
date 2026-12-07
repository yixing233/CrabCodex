package dev.codex.android

import android.content.Intent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test

class ProviderSettingsTest {
    @get:Rule val compose = createEmptyComposeRule()
    @Test fun validatesAndSavesCustomEndpointWithoutDisplayingSecret() {
        val intent = Intent(InstrumentationRegistry.getInstrumentation().targetContext, RenderPreviewActivity::class.java)
            .putExtra("scene", "provider")
        ActivityScenario.launch<RenderPreviewActivity>(intent).use {
            compose.onNodeWithText("保存并使用").performClick()
            compose.onNodeWithText("API 地址须为 HTTP(S) 地址，不含密钥、查询参数或片段").assertExists()
            compose.onNodeWithText("API 地址").performTextInput("https://gateway.example/v1")
            compose.onNodeWithText("API key").performTextInput("fixture-secret")
            compose.onNodeWithText("添加模型 ID").performScrollTo().performTextInput("vendor/model")
            compose.onNodeWithText("添加", useUnmergedTree = true).performClick()
            compose.onNodeWithText("显示").performScrollTo().performClick()
            compose.onNodeWithText("fixture-secret").assertExists()
            compose.onNodeWithText("隐藏").performClick()
            compose.onNodeWithText("保存并使用").assertIsDisplayed().performClick()
            compose.onNodeWithText("https://gateway.example/v1 · vendor/model").assertExists()
            compose.onNodeWithText("fixture-secret").assertDoesNotExist()
        }
    }
}
