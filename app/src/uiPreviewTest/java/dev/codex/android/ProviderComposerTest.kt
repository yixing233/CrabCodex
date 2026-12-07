package dev.codex.android

import android.content.Intent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.*

class ProviderComposerTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    @Before @After fun reset() = resetProviderFixtures(context)
    private fun launch() = ActivityScenario.launch<RenderPreviewActivity>(Intent(context, RenderPreviewActivity::class.java)
        .putExtra("scene", "provider-composer"))
    private fun choose(provider: ProviderConfig, model: String) {
        compose.onNodeWithContentDescription("切换模型").performClick()
        browse(provider.profileId)
        val tag = "composer-model-${provider.profileId}/$model"
        compose.onNodeWithTag("composer-model-list").performScrollToNode(hasTestTag(tag))
        compose.onNodeWithTag(tag).performClick()
        compose.waitUntil(10_000) {
            ProviderStore(context).read().profileId == provider.profileId &&
                compose.onAllNodes(hasContentDescription("切换模型") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("切换模型").assertTextContains("${provider.label} · $model", substring = true)
    }
    private fun browse(profileId: String) {
        compose.onNodeWithContentDescription("切换供应商").performClick()
        compose.onNodeWithTag("composer-provider-${profileId.ifEmpty { "official" }}").performScrollTo().performClick()
    }

    @Test fun switchesSameIdAcrossProvidersAndPreservesDraftAndPreferences() {
        val store = ProviderStore(context)
        val first = store.save(null, "工作 API", "https://gateway.example/v1",
            listOf(ModelOption("shared/model"), ModelOption("work/fast")), "work-key")
        val second = store.save(null, "备用 API", first.baseUrl,
            listOf(ModelOption("backup/default"), ModelOption("shared/model")), "backup-key")
        val preferences = ModelSelectionStore(context)
        preferences.save(first.id, "shared/model", "high")
        preferences.save(second.id, "shared/model", "low")
        store.select(first.profileId)
        val sessions = SessionSelectionStore(context)
        sessions.save("existing-thread", store.revision())
        launch().use { scenario ->
            compose.onNodeWithTag("composer-input").performTextInput("保留这段草稿")
            androidx.test.espresso.Espresso.closeSoftKeyboard()
            choose(first, "work/fast")
            assertEquals("existing-thread", sessions.read(store.revision()))
            choose(second, "shared/model")
            assertNull(sessions.read(store.revision()))
            assertEquals("shared/model", preferences.model(second.id))
            assertEquals("backup-key", store.bootstrap().getString("apiKey"))
            compose.onNodeWithContentDescription("切换思考程度").assertTextContains("低", substring = true)
            compose.onNodeWithTag("composer-input").assertTextContains("保留这段草稿")
            compose.onNodeWithTag("conversation-title").assertTextEquals("新聊天")
            choose(first, "shared/model")
            assertEquals("work-key", store.bootstrap().getString("apiKey"))
            compose.onNodeWithContentDescription("切换思考程度").assertTextContains("高", substring = true)
            scenario.recreate()
            compose.onNodeWithTag("composer-input").assertTextContains("保留这段草稿")
            choose(second, "shared/model")
        }
        launch().use {
            compose.onNodeWithContentDescription("切换模型").assertTextContains("备用 API · shared/model", substring = true)
            compose.onNodeWithContentDescription("切换思考程度").assertTextContains("低", substring = true)
            assertEquals("backup-key", store.bootstrap().getString("apiKey"))
        }
    }

    @Test fun opensProviderSubmenuAndShowsOnlyTheBrowsedProvidersModels() {
        val store = ProviderStore(context)
        val first = store.save(null, "工作 API", "https://gateway.example/v1", "shared/model", "work-key")
        val second = store.save(null, "备用 API", "https://backup.example/v1", "shared/model", "backup-key")
        store.select(first.profileId)
        launch().use {
            compose.onNodeWithContentDescription("切换模型").performClick()
            compose.onNodeWithTag("composer-model-list").assertIsDisplayed()
            compose.onNodeWithTag("composer-model-${first.profileId}/shared/model").assertIsDisplayed()
            compose.onNodeWithTag("composer-model-${second.profileId}/shared/model").assertDoesNotExist()
            compose.waitForIdle()
            capturePreviewScreenshot("provider-composer-picker.png")
            compose.onNodeWithContentDescription("切换供应商").performClick()
            compose.onNodeWithTag("composer-provider-${first.profileId}").assertIsSelected()
            compose.onNodeWithTag("composer-provider-${second.profileId}").assertIsNotSelected()
            compose.onNodeWithTag("composer-provider-${first.profileId}").assertTextContains("shared/model")
            compose.onNodeWithTag("composer-provider-${first.profileId}").assert(hasContentDescription("当前供应商"))
            compose.waitForIdle()
            capturePreviewScreenshot("provider-composer-submenu.png")
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            compose.onNodeWithTag("composer-provider-menu").assertDoesNotExist()
            compose.onNodeWithTag("composer-model-${first.profileId}/shared/model").assertIsDisplayed()
            browse(second.profileId)
            assertEquals(first.profileId, store.read().profileId)
            compose.onNodeWithTag("composer-model-${first.profileId}/shared/model").assertDoesNotExist()
            compose.onNodeWithText("搜索模型").performTextInput("shared")
            androidx.test.espresso.Espresso.closeSoftKeyboard()
            compose.onNodeWithTag("composer-model-${second.profileId}/shared/model").performClick()
            compose.waitUntil(10_000) { compose.onAllNodes(hasContentDescription("切换模型") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            assertEquals(second.profileId, store.read().profileId)
            compose.onNodeWithContentDescription("切换模型").performClick()
            browse("")
            compose.onNodeWithText("使用官方账户").performClick()
            compose.waitUntil(10_000) { !store.read().enabled &&
                compose.onAllNodes(hasContentDescription("切换模型") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            choose(first, "shared/model")
            compose.waitForIdle()
            capturePreviewScreenshot("provider-composer.png")
        }
    }

    @Test fun rejectsModelsOutsideTheTargetListAndLocksDuringProviderActivation() {
        val store = ProviderStore(context)
        val first = store.save(null, "工作", "https://gateway.example/v1", "first/model", "first-key")
        val second = store.save(null, "备用", first.baseUrl, "second/model", "second-key")
        store.select(first.profileId)
        launch().use { scenario ->
            lateinit var vm: CodexViewModel
            scenario.onActivity { activity ->
                vm = ViewModelProvider(activity)[CodexViewModel::class.java]
                vm.selectProviderModel(second.profileId, "not-added/model")
            }
            compose.waitUntil(5_000) { !vm.state.value.busy && vm.state.value.error != null }
            assertEquals(first.profileId, store.read().profileId)
            assertEquals("first-key", store.bootstrap().getString("apiKey"))
            scenario.onActivity {
                vm.selectProviderModel(second.profileId, "second/model")
                assertTrue(vm.state.value.busy)
                vm.selectProviderModel(first.profileId, "first/model")
                vm.selectModel("unexpected/model")
                vm.selectEffort("high")
            }
            compose.waitUntil(10_000) { !vm.state.value.busy }
            assertEquals(second.profileId, vm.state.value.provider.profileId)
            assertEquals("second/model", vm.state.value.model)
            assertEquals(listOf("second/model"), store.read().availableModels.map { it.id })
        }
    }
}
