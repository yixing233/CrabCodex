package dev.codex.android

import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.AnnotatedString
import androidx.test.espresso.Espresso.closeSoftKeyboard
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class SearchSettingsTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Before @After fun reset() {
        check(context.packageName in setOf("dev.codex.android.preview", "dev.codex.android.settings.preview"))
        check(context.getSharedPreferences("web_search", Context.MODE_PRIVATE).edit().clear().commit())
    }

    private fun launch() = ActivityScenario.launch<RenderPreviewActivity>(
        Intent(context, RenderPreviewActivity::class.java).putExtra("scene", "search-settings"))
    // Rows stay disabled while a save runs, so navigation waits for the action to finish.
    private fun open(provider: SearchProvider) {
        compose.waitUntil(5000) {
            compose.onAllNodes(hasTestTag("search-provider-${provider.id}") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("search-provider-${provider.id}").performClick()
    }
    private fun save() = compose.onNodeWithTag("search-save").performClick()
    private fun keyIsEmpty() = compose.onNodeWithTag("search-key")
        .assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
    private fun waitForList() = compose.waitUntil(5000) {
        compose.onAllNodesWithTag("search-provider-list").fetchSemanticsNodes().isNotEmpty()
    }
    private fun moveUp(provider: SearchProvider) {
        compose.waitUntil(5000) {
            compose.onAllNodes(hasTestTag("search-up-${provider.id}") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("search-up-${provider.id}").performClick()
    }

    @Test fun listDrillsIntoEachProviderAndKeepsKeysAcrossRecreation() {
        launch().use { activity ->
            compose.onNodeWithTag("search-provider-list").assertIsDisplayed()
            compose.onNodeWithText("尚未启用").assertIsDisplayed()
            for (provider in SearchProvider.entries) {
                compose.onNodeWithTag("search-provider-${provider.id}").assertTextContains(provider.label, substring = true)
                compose.onNodeWithTag("search-provider-${provider.id}").assertTextContains("未配置", substring = true)
            }
            compose.onNodeWithTag("search-up-tavily").assertIsNotEnabled()
            compose.onNodeWithTag("search-down-exa").assertIsNotEnabled()
            compose.onNodeWithTag("search-provider-editor").assertDoesNotExist()
            capturePreviewScreenshot("search-provider-list.png")
            open(SearchProvider.TAVILY)
            compose.onNodeWithTag("search-provider-list").assertDoesNotExist()
            compose.onNodeWithTag("search-provider-editor").assertIsDisplayed()
            compose.onNodeWithTag("search-enabled").performClick()
            save()
            compose.onNodeWithTag("search-error").assertTextContains("API key", substring = true)
            compose.onNodeWithTag("search-key").performScrollTo().performTextInput("tavily-ui-fixture")
            compose.onNodeWithTag("search-count-more").performScrollTo().performClick()
            closeSoftKeyboard()
            capturePreviewScreenshot("search-provider-editor.png")
            save()
            compose.waitUntil(5000) { SearchStore(context).read().hasKey }
            waitForList()
            compose.onNodeWithTag("search-provider-tavily").assertTextContains("优先", substring = true)
            compose.onNodeWithTag("search-provider-exa").assertTextContains("未配置", substring = true)
            compose.onNodeWithText("按顺序尝试 1 个供应商").assertIsDisplayed()
            open(SearchProvider.EXA)
            compose.onNodeWithTag("search-enabled").assertIsOff()
            compose.onNodeWithTag("search-key").performScrollTo().performTextInput("exa-ui-fixture")
            save()
            waitForList()
            // Credentials for a disabled provider are stored without disturbing the chain.
            assertEquals(SearchProvider.TAVILY, SearchStore(context).read().provider)
            assertEquals("tavily-ui-fixture", SearchStore(context).bootstrap().getJSONArray("providers").getJSONObject(0).getString("apiKey"))
            compose.onNodeWithTag("search-provider-exa").assertTextContains("已配置", substring = true)
            open(SearchProvider.EXA)
            compose.onNodeWithTag("search-enabled").performClick()
            save()
            compose.waitUntil(5000) { SearchStore(context).list().count { it.enabled } == 2 }
            waitForList()
            compose.onNodeWithTag("search-provider-tavily").assertTextContains("优先", substring = true)
            compose.onNodeWithTag("search-provider-exa").assertTextContains("已启用", substring = true)
            compose.onNodeWithText("按顺序尝试 2 个供应商").assertIsDisplayed()
            // Priority is reordered from the list and survives without touching credentials.
            repeat(3) { moveUp(SearchProvider.EXA) }
            compose.waitUntil(5000) { SearchStore(context).read().provider == SearchProvider.EXA }
            waitForList()
            compose.onNodeWithTag("search-provider-exa").assertTextContains("优先", substring = true)
            compose.onNodeWithTag("search-provider-tavily").assertTextContains("已启用", substring = true)
            assertEquals(listOf(SearchProvider.EXA, SearchProvider.TAVILY), SearchStore(context).list().take(2).map { it.provider })
            capturePreviewScreenshot("search-provider-order.png")
            activity.recreate()
            waitForList()
            open(SearchProvider.TAVILY)
            compose.onNodeWithTag("search-enabled").assertIsOn()
            keyIsEmpty()
            compose.onNodeWithTag("search-endpoint").performScrollTo().performTextReplacement("https://proxy.test/search")
            save()
            compose.onNodeWithTag("search-error").assertTextContains("重新输入", substring = true)
            compose.onNodeWithTag("search-provider-editor").assertIsDisplayed()
            compose.onNodeWithTag("search-endpoint").performScrollTo().performTextReplacement(SearchProvider.TAVILY.endpoint)
            closeSoftKeyboard()
            compose.onNodeWithContentDescription("返回").performClick()
            waitForList()
            compose.onNodeWithTag("search-provider-exa").assertTextContains("优先", substring = true)
        }
    }

    @Test fun backFromEditorReturnsToListWithoutSavingDrafts() {
        launch().use {
            open(SearchProvider.BRAVE)
            compose.onNodeWithTag("search-enabled").performClick()
            compose.onNodeWithTag("search-key").performScrollTo().performTextInput("draft-ui-fixture")
            compose.onNodeWithContentDescription("返回").performClick()
            waitForList()
            compose.onNodeWithTag("search-provider-brave").assertTextContains("未配置", substring = true)
            assertFalse(SearchStore(context).list().any { config -> config.hasKey })
            open(SearchProvider.BRAVE)
            compose.onNodeWithTag("search-enabled").assertIsOff()
            keyIsEmpty()
        }
    }

    @Test fun unsavedKeysStayOutOfSavedStateAndDeleteRequiresConfirmation() {
        SearchStore(context).save(SearchConfig(enabled = true), "saved-ui-fixture")
        launch().use { activity ->
            compose.onNodeWithTag("search-provider-tavily").assertTextContains("优先", substring = true)
            open(SearchProvider.TAVILY)
            compose.onNodeWithTag("search-key").performScrollTo().performTextInput("unsaved-ui-fixture")
            activity.recreate()
            compose.onNodeWithTag("search-provider-editor").assertIsDisplayed()
            compose.onNodeWithTag("search-key").performScrollTo()
            keyIsEmpty()
            compose.onNodeWithTag("search-delete").performScrollTo().performClick()
            compose.onNodeWithText("取消").performClick()
            assertTrue(SearchStore(context).read().hasKey)
            compose.onNodeWithTag("search-delete").performClick()
            compose.onNodeWithText("删除", useUnmergedTree = true).performClick()
            compose.waitUntil(5000) { !SearchStore(context).read().hasKey }
            waitForList()
            compose.onNodeWithTag("search-provider-tavily").assertTextContains("未配置", substring = true)
            compose.onNodeWithText("尚未启用").assertIsDisplayed()
        }
    }
}
