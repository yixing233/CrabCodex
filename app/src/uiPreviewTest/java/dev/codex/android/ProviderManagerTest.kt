package dev.codex.android

import android.content.Intent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Before
import org.junit.After
import org.junit.Rule
import org.junit.Test

class ProviderManagerTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    @Before @After fun reset() = resetProviderFixtures(context)
    private fun launch() = ActivityScenario.launch<RenderPreviewActivity>(Intent(context, RenderPreviewActivity::class.java)
        .putExtra("scene", "providers"))
    private fun action(profileId: String, label: String): SemanticsNodeInteraction {
        val tag = "provider-$profileId"
        compose.onNodeWithTag("provider-list").performScrollToNode(hasTestTag(tag))
        return compose.onNode(hasText(label) and hasAnyAncestor(hasTestTag(tag)))
    }
    private fun waitReady() {
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText("添加供应商") and isEnabled() and hasAnyAncestor(hasTestTag("provider-manager")))
                .fetchSemanticsNodes().isNotEmpty()
        }
    }
    private fun add(name: String, model: String, key: String) {
        compose.onNodeWithText("添加供应商").performClick()
        compose.onNodeWithText("供应商名称").performTextInput(name)
        compose.onNodeWithText("API 地址").performTextInput("https://gateway.example/v1")
        compose.onNodeWithText("API key").performScrollTo().performTextInput(key)
        compose.onNodeWithText("添加模型 ID").performScrollTo().performTextInput(model)
        compose.onNodeWithText("添加", useUnmergedTree = true).performClick()
        compose.onNodeWithText("保存并使用").performClick()
        waitReady()
    }

    @Test fun addsSwitchesEditsAndReloadsProfilesThroughTheRealViewModel() {
        launch().use { scenario ->
            add("工作", "model-a", "work-fixture-key")
            val first = ProviderStore(context).read()
            add("备用", "model-b", "backup-fixture-key")
            val second = ProviderStore(context).read()
            assertNotEquals(first.profileId, second.profileId)
            action(first.profileId, "使用").performClick()
            waitReady()
            action(first.profileId, "当前使用").assertIsNotEnabled()
            assertEquals("work-fixture-key", ProviderStore(context).bootstrap().getString("apiKey"))
            action(first.profileId, "编辑").performClick()
            compose.onNodeWithText("供应商名称").performTextReplacement("工作更新")
            androidx.test.espresso.Espresso.closeSoftKeyboard()
            compose.onNodeWithTag("provider-model-list").performScrollTo()
            compose.onNodeWithContentDescription("移除模型 model-a").performScrollTo().performClick()
            compose.onNodeWithText("添加模型 ID").performScrollTo().performTextInput("model-updated")
            compose.onNodeWithText("添加", useUnmergedTree = true).performClick()
            scenario.recreate()
            compose.onNodeWithTag("provider-editor").assertIsDisplayed()
            compose.onNodeWithText("供应商名称").performScrollTo().assertTextContains("工作更新")
            compose.onNodeWithTag("provider-model-list").performScrollTo()
            compose.onNodeWithTag("provider-model-model-updated").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("保存并使用").performClick()
            waitReady()
            assertEquals("work-fixture-key", ProviderStore(context).bootstrap().getString("apiKey"))
            compose.onNodeWithContentDescription("返回").performClick()
            compose.onNodeWithText("当前供应商：工作更新").assertExists()
            compose.onNodeWithText("当前模型：model-updated").assertExists()
            scenario.recreate()
            waitReady()
            action(first.profileId, "当前使用").assertIsNotEnabled()
            action(second.profileId, "使用").performClick()
            waitReady()
            assertEquals("backup-fixture-key", ProviderStore(context).bootstrap().getString("apiKey"))
        }
    }

    @Test fun requiresDeleteConfirmationAndFallsBackToOfficialOnlyForActiveProfile() {
        val store = ProviderStore(context)
        val first = store.save(null, "工作", "https://gateway.example/v1", "model-a", "first-key")
        val second = store.save(null, "备用", first.baseUrl, "model-b", "second-key")
        launch().use {
            action(first.profileId, "删除").performClick()
            compose.onNodeWithText("取消").performClick()
            assertEquals(2, store.list().size)
            action(first.profileId, "删除").performClick()
            compose.onNodeWithText("确认删除").performClick()
            waitReady()
            assertEquals(second.profileId, store.read().profileId)
            action(second.profileId, "删除").performClick()
            compose.onNodeWithText("确认删除").performClick()
            waitReady()
            action("official", "当前使用").assertIsNotEnabled()
            assertTrue(store.list().isEmpty())
            assertFalse(store.read().enabled)
        }
    }

    @Test fun editingAnInactiveProviderPreservesItsModelAndUltraPreference() {
        val store = ProviderStore(context)
        val first = store.save(null, "工作", "https://gateway.example/v1", "initial-model", "first-key")
        ModelSelectionStore(context).save(first.id, "last-used-model", "ultra")
        store.cacheModels(first.profileId, listOf(ModelOption("initial-model"), ModelOption("last-used-model")), store.revision())
        store.save(null, "备用", first.baseUrl, "other-model", "second-key")
        launch().use {
            action(first.profileId, "编辑").performClick()
            compose.onNodeWithTag("provider-model-list").performScrollTo()
            compose.onNodeWithTag("provider-model-last-used-model").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("供应商名称").performScrollTo().performTextReplacement("工作更新")
            compose.onNodeWithText("保存并使用").performClick()
            waitReady()
            assertEquals(first.profileId, store.read().profileId)
            assertEquals("last-used-model", ModelSelectionStore(context).model(first.id))
            assertEquals("ultra", ModelSelectionStore(context).effort(first.id, "last-used-model"))
        }
    }

    @Test fun capturesManagerAndEditor() {
        val store = ProviderStore(context)
        val first = store.save(null, "工作 API", "https://gateway.example/v1", "vendor/model", "first-key")
        store.save(null, "备用 API", "https://backup.example/v1", "vendor/fast", "second-key")
        store.select(first.profileId)
        launch().use {
            compose.onNodeWithTag("provider-manager").assertIsDisplayed()
            compose.onAllNodes(isDialog()).assertCountEquals(0)
            compose.waitForIdle()
            screenshot("provider-manager.png")
            action(first.profileId, "编辑").performClick()
            compose.onNodeWithTag("provider-editor").assertIsDisplayed()
            compose.onAllNodes(isDialog()).assertCountEquals(0)
            compose.waitForIdle()
            screenshot("provider-editor.png")
        }
    }

    private fun screenshot(name: String) {
        capturePreviewScreenshot(name)
    }
}
