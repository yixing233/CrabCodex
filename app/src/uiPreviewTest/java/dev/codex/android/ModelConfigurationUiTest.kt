package dev.codex.android

import android.content.Intent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Before
import org.junit.After
import org.junit.Rule
import org.junit.Test

class ModelConfigurationUiTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    @Before @After fun reset() = resetProviderFixtures(context)

    private fun launch() = ActivityScenario.launch<RenderPreviewActivity>(Intent(context, RenderPreviewActivity::class.java)
        .putExtra("scene", "providers"))

    private fun edit(profileId: String) {
        compose.onNodeWithTag("provider-list").performScrollToNode(hasTestTag("provider-$profileId"))
        val edit = hasText("编辑") and hasAnyAncestor(hasTestTag("provider-$profileId"))
        compose.waitUntil(10_000) { compose.onAllNodes(edit and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(edit).performClick()
        openConfiguration()
    }

    private fun openConfiguration() {
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("provider-model-list").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("provider-model-list").performScrollTo()
        compose.onNodeWithTag("configure-model-vendor/model").performScrollTo().performClick()
        compose.onNodeWithTag("model-configuration").assertIsDisplayed()
    }

    @Test fun savesPerModelSettingsAcrossRecreationWithoutChangingOtherProviders() {
        val store = ProviderStore(context)
        val first = store.save(null, "工作 API", "https://gateway.example/v1", "vendor/model", "first-key")
        val second = store.save(null, "备用 API", first.baseUrl, "vendor/model", "second-key")
        launch().use { scenario ->
            edit(first.profileId)
            compose.onNodeWithTag("model-context-window").performTextReplacement("256K")
            compose.onNodeWithTag("model-max-output").performTextReplacement("64K")
            androidx.test.espresso.Espresso.closeSoftKeyboard()
            for (level in listOf("none", "minimal", "medium", "xhigh", "max")) {
                compose.onNodeWithTag("model-effort-$level").performScrollTo().performClick()
            }
            compose.onNodeWithTag("model-effort-ultra").performScrollTo().performClick()
            compose.onNodeWithTag("model-modality-image").performScrollTo().performClick()
            scenario.recreate()
            compose.onNodeWithTag("model-context-window").performScrollTo().assertTextContains("256K")
            compose.onNodeWithTag("model-effort-ultra").performScrollTo().assertIsSelected()
            compose.onNodeWithTag("model-config-save").performScrollTo().performClick()
            compose.onNodeWithText("保存并使用").performClick()
            compose.waitUntil(10_000) { store.read().profileId == first.profileId }
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("provider-manager").fetchSemanticsNodes().isNotEmpty() }
            val model = ProviderStore(context).read().availableModels.single()
            assertEquals(256000L, model.contextWindow)
            assertEquals(64000L, model.maxOutputTokens)
            assertEquals(listOf("low", "high", "ultra"), model.efforts)
            assertEquals(listOf("text", "image"), model.inputModalities)
            assertTrue(model.configured)
            assertFalse(store.list().first { it.profileId == second.profileId }.availableModels.single().configured)
            val bootstrap = store.bootstrap().getJSONArray("models").getJSONObject(0)
            assertEquals(64000L, bootstrap.getLong("maxOutputTokens"))
            assertEquals("first-key", store.bootstrap().getString("apiKey"))
            edit(first.profileId)
            compose.onNodeWithTag("model-max-output").assertTextContains("64K")
            compose.onNodeWithTag("model-effort-medium").assertIsNotSelected()
            compose.onNodeWithTag("model-modality-image").assertIsSelected()
        }
    }

    @Test fun rejectsInvalidLimitsAndCancelDiscardsDraft() {
        val store = ProviderStore(context)
        val provider = store.save(null, "工作 API", "https://gateway.example/v1", "vendor/model", "fixture-key")
        launch().use {
            edit(provider.profileId)
            compose.onNodeWithTag("model-context-window").performTextReplacement("32K")
            compose.onNodeWithTag("model-max-output").performTextReplacement("64K")
            androidx.test.espresso.Espresso.closeSoftKeyboard()
            compose.onNodeWithTag("model-config-save").performScrollTo().performClick()
            compose.onNodeWithText("最大输出应小于或等于上下文窗口").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("取消").performScrollTo().performClick()
            openConfiguration()
            assertEquals("", compose.onNodeWithTag("model-context-window").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
            assertNull(store.read().availableModels.single().contextWindow)
            compose.onNodeWithTag("model-config-save").performScrollTo().performClick()
            openConfiguration()
            for (level in ModelSelection.customEfforts) compose.onNodeWithTag("model-effort-$level").performScrollTo().performClick()
            compose.onNodeWithTag("model-config-save").performScrollTo().performClick()
            compose.onNodeWithText("请至少选择一个思考等级").performScrollTo().assertIsDisplayed()
        }
    }

    @Test fun configuredEffortsAndContextWindowReachTheComposer() {
        val model = ModelOption("vendor/model", efforts = listOf("low", "ultra"), defaultEffort = "ultra",
            contextWindow = 256000, inputModalities = listOf("text", "image"), configured = true)
        ProviderStore(context).save(null, "工作 API", "https://gateway.example/v1", listOf(model), "fixture-key")
        ActivityScenario.launch<RenderPreviewActivity>(Intent(context, RenderPreviewActivity::class.java)
            .putExtra("scene", "provider-composer")).use {
            compose.onNodeWithContentDescription("切换思考程度").assertTextContains("Ultra", substring = true).performClick()
            compose.onNodeWithText("低").assertIsDisplayed()
            compose.onNodeWithText("中").assertDoesNotExist()
            compose.onNodeWithText("高").assertDoesNotExist()
            compose.onNodeWithText("低").performClick()
            compose.onNodeWithTag("context-ring").assertIsDisplayed().performClick()
            compose.onNodeWithTag("context-sheet").assertIsDisplayed()
            compose.onNodeWithText("0 / 256k").assertIsDisplayed()
        }
    }

    @Test fun capturesCompactModelConfiguration() {
        val model = ModelOption("vendor/model", "推理模型", efforts = listOf("low", "medium", "high", "xhigh", "max", "ultra"),
            defaultEffort = "high", contextWindow = 256000, maxOutputTokens = 64000,
            inputModalities = listOf("text", "image"), configured = true)
        val provider = ProviderStore(context).save(null, "工作 API", "https://gateway.example/v1", listOf(model), "fixture-key")
        launch().use {
            edit(provider.profileId)
            compose.onNodeWithTag("model-context-window").assertTextContains("256K")
            compose.onNodeWithTag("model-config-save").assertIsDisplayed()
            capturePreviewScreenshot("model-configuration.png")
        }
    }
}
