package dev.codex.android

import android.content.Intent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.*
import java.util.concurrent.CountDownLatch

class ProviderCatalogTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    @Before @After fun reset() = resetProviderFixtures(context)
    private fun launch() = ActivityScenario.launch<RenderPreviewActivity>(Intent(context, RenderPreviewActivity::class.java)
        .putExtra("scene", "providers"))
    private fun fetch(label: String = "获取模型列表") = compose.onNodeWithText(label).performScrollTo().performClick()
    private fun showCatalog() {
        androidx.test.espresso.Espresso.closeSoftKeyboard()
        compose.onNodeWithTag("provider-model-list").performScrollTo()
    }
    private fun waitCatalog(id: String) = compose.waitUntil(8_000) {
        compose.onAllNodesWithTag("catalog-model-$id").fetchSemanticsNodes().isNotEmpty()
    }
    private fun addSelected(vararg ids: String) {
        ids.forEach { compose.onNodeWithTag("catalog-list").performScrollToNode(hasTestTag("catalog-model-$it"))
            compose.onNodeWithTag("catalog-model-$it").performClick() }
        compose.onNodeWithTag("catalog-add").performClick()
    }
    private fun fill(baseUrl: String) {
        compose.onNodeWithText("添加供应商").performClick()
        compose.onNodeWithText("API 地址").performTextInput(baseUrl)
        compose.onNodeWithText("API key").performTextInput("draft-fixture-key")
    }

    @Test fun fetchesSearchesAndSavesMultipleModelsBeforeActivatingProvider() {
        CatalogServer().use { server ->
            server.replies.add(CatalogReply("""{"data":[{"id":"vendor/fast"},{"id":"vendor/reason"},{"id":"vendor/fast"},{"id":"vendor/unselected"}]}"""))
            launch().use { scenario ->
                fill(server.baseUrl)
                fetch()
                waitCatalog("vendor/fast")
                assertEquals(CatalogRequest("/v1/models", "Bearer draft-fixture-key"), server.requests.single())
                assertTrue(ProviderStore(context).list().isEmpty())
                compose.onNodeWithTag("catalog-add").assertIsNotEnabled()
                compose.onNodeWithTag("provider-model-vendor/fast").assertDoesNotExist()
                compose.onNodeWithTag("catalog-search").performTextInput("reason")
                compose.onNodeWithTag("catalog-model-vendor/fast").assertDoesNotExist()
                compose.onNodeWithText("全选").performClick()
                compose.onNodeWithTag("catalog-model-vendor/reason").assertIsOn()
                compose.onNodeWithText("清空选择").performClick()
                compose.onNodeWithTag("catalog-model-vendor/reason").assertIsOff()
                compose.onNodeWithTag("catalog-search").performTextClearance()
                androidx.test.espresso.Espresso.closeSoftKeyboard()
                capturePreviewScreenshot("provider-model-catalog.png")
                addSelected("vendor/fast", "vendor/reason")
                compose.onNodeWithText("保存并使用").performClick()
                compose.waitUntil(10_000) { ProviderStore(context).read().models.size == 2 }
                assertEquals(listOf("vendor/fast", "vendor/reason"), ProviderStore(context).read().models.map { it.id })
                assertEquals("draft-fixture-key", ProviderStore(context).bootstrap().getString("apiKey"))
                compose.waitUntil(10_000) { compose.onAllNodes(hasText("添加供应商") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithContentDescription("返回").performClick()
                compose.onNodeWithContentDescription("切换模型").performClick()
                val id = ProviderStore(context).read().profileId
                compose.onNodeWithTag("composer-model-list").performScrollToNode(hasTestTag("composer-model-$id/vendor/reason"))
                compose.onNodeWithText("vendor/unselected").assertDoesNotExist()
                compose.onNodeWithTag("composer-model-$id/vendor/reason").performClick()
                compose.onNodeWithText("当前模型：vendor/reason").assertIsDisplayed()
                assertEquals(2, ProviderStore(context).read().models.size)
                scenario.recreate()
                compose.onNodeWithText("2 个可用模型").assertIsDisplayed()
                compose.onNode(hasText("编辑") and hasAnyAncestor(hasTestTag("provider-$id"))).performClick()
                showCatalog()
                compose.onNodeWithTag("provider-model-vendor/fast").performScrollTo().assertIsDisplayed()
                compose.onNodeWithTag("provider-model-vendor/reason").performScrollTo().assertIsDisplayed()
            }
        }
    }

    @Test fun readsInactiveProfilesOwnKeyWithoutChangingActiveProvider() {
        CatalogServer().use { server ->
            server.replies.add(CatalogReply("""{"data":[{"id":"saved/model"}]}"""))
            val store = ProviderStore(context)
            val edited = store.save(null, "编辑目标", server.baseUrl, "original-model", "edited-key")
            val active = store.save(null, "当前配置", server.baseUrl, "active-model", "active-key")
            val revision = store.revision()
            launch().use {
                compose.onNode(hasText("编辑") and hasAnyAncestor(hasTestTag("provider-${edited.profileId}"))).performClick()
                fetch()
                waitCatalog("saved/model")
                assertEquals("Bearer edited-key", server.requests.single().authorization)
                assertEquals(active, store.read())
                assertEquals(revision, store.revision())
                compose.onNodeWithText("取消").performClick()
                compose.onNodeWithText("API 地址").performScrollTo().performTextReplacement(server.baseUrl + "/changed")
                compose.onNodeWithTag("provider-model-saved/model").assertDoesNotExist()
                fetch()
                compose.waitUntil(5_000) { compose.onAllNodesWithText("API 地址已更改，请重新输入 API key").fetchSemanticsNodes().isNotEmpty() }
                assertEquals(1, server.requests.size)
                assertEquals(active, store.read())
                assertEquals(revision, store.revision())
            }
        }
    }

    @Test fun changedAddressCancelsOldResultsAndFailuresCanBeRetried() {
        CatalogServer().use { first -> CatalogServer().use { second ->
            val gate = CountDownLatch(1)
            first.replies.add(CatalogReply("""{"data":[{"id":"stale/model"}]}""", gate = gate))
            second.replies.add(CatalogReply("private draft-fixture-key", status = 401))
            second.replies.add(CatalogReply("""{"data":[]}"""))
            second.replies.add(CatalogReply("""{"data":[{"id":"fresh/model"}]}"""))
            launch().use {
                fill(first.baseUrl)
                fetch()
                compose.waitUntil(5_000) { first.requests.isNotEmpty() }
                compose.onNodeWithText("API 地址").performScrollTo().performTextReplacement(second.baseUrl)
                fetch()
                compose.waitUntil(5_000) { compose.onAllNodesWithText("认证失败（HTTP 401），请检查 API key 和访问权限").fetchSemanticsNodes().isNotEmpty() }
                gate.countDown()
                compose.onNodeWithTag("provider-model-stale/model").assertDoesNotExist()
                compose.onNodeWithText("private draft-fixture-key").assertDoesNotExist()
                fetch()
                compose.waitUntil(5_000) { compose.onAllNodesWithText("供应商未返回可用模型，可手动添加模型 ID。").fetchSemanticsNodes().isNotEmpty() }
                fetch()
                waitCatalog("fresh/model")
                compose.onNodeWithTag("provider-model-stale/model").assertDoesNotExist()
                assertEquals(3, second.requests.size)
                assertTrue(ProviderStore(context).list().isEmpty())
            }
        } }
    }

    @Test fun clientRejectsRedirectsAndOversizedResponsesWithoutReflectingSecrets() = runBlocking {
        CatalogServer().use { origin -> CatalogServer().use { destination ->
            origin.replies.add(CatalogReply("private fixture-key", 302, destination.baseUrl + "/models"))
            val redirect = runCatching { ProviderModelCatalog.fetch(origin.baseUrl, "fixture-key") }.exceptionOrNull()
            assertTrue(redirect?.message.orEmpty().contains("重定向"))
            assertFalse(redirect?.message.orEmpty().contains("fixture-key"))
            assertTrue(destination.requests.isEmpty())
            assertEquals(1, origin.requests.size)
            origin.replies.add(CatalogReply("x".repeat(2 * 1024 * 1024 + 1)))
            val oversized = runCatching { ProviderModelCatalog.fetch(origin.baseUrl, "fixture-key") }.exceptionOrNull()
            assertTrue(oversized?.message.orEmpty().contains("过大"))
            assertEquals(2, origin.requests.size)
            origin.replies.add(CatalogReply("<html>fixture-key private body</html>"))
            origin.replies.add(CatalogReply("<html>fixture-key private body</html>"))
            val malformed = runCatching { ProviderModelCatalog.fetch(origin.baseUrl, "fixture-key") }.exceptionOrNull()
            assertTrue(malformed?.message.orEmpty().contains("有效模型列表"))
            assertFalse(malformed?.message.orEmpty().contains("fixture-key"))
            assertEquals(4, origin.requests.size)
        } }
    }

    @Test fun manuallyEditsAListAndPreservesOtherProvidersCatalogs() {
        val store = ProviderStore(context)
        val first = store.save(null, "工作", "https://work.example/v1",
            listOf(ModelOption("work/a"), ModelOption("work/b"), ModelOption("work/c")), "work-key")
        val second = store.save(null, "备用", "https://backup.example/v1",
            listOf(ModelOption("backup/a"), ModelOption("backup/b")), "backup-key")
        launch().use { scenario ->
            compose.onNode(hasText("编辑") and hasAnyAncestor(hasTestTag("provider-${first.profileId}"))).performClick()
            showCatalog()
            compose.onNodeWithContentDescription("移除模型 work/b").performScrollTo().performClick()
            compose.onNodeWithText("添加模型 ID").performScrollTo().performTextInput("work/custom")
            compose.onNodeWithText("添加", useUnmergedTree = true).performClick()
            scenario.recreate()
            compose.onNodeWithTag("provider-model-work/b").assertDoesNotExist()
            showCatalog()
            compose.onNodeWithTag("provider-model-work/custom").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("保存并使用").performClick()
            compose.waitUntil(10_000) { store.read().profileId == first.profileId }
            assertEquals(listOf("work/a", "work/c", "work/custom"), store.read().models.map { it.id })
            assertEquals(listOf("backup/a", "backup/b"), store.list().single { it.profileId == second.profileId }.models.map { it.id })
        }
    }

    @Test fun composerRefreshPreservesTheAvailableListWithoutFetchingTheRemoteCatalog() {
        CatalogServer().use { server ->
            val store = ProviderStore(context)
            val config = store.save(null, "工作", server.baseUrl, listOf(ModelOption("old/model")), "saved-key")
            val revision = store.revision()
            server.replies.add(CatalogReply("""{"data":[{"id":"new/a"},{"id":"new/b"}]}"""))
            launch().use {
                compose.onNodeWithContentDescription("返回").performClick()
                compose.onNodeWithContentDescription("切换模型").performClick()
                compose.onNodeWithContentDescription("刷新模型列表").performClick()
                compose.waitUntil(8_000) { compose.onAllNodes(hasContentDescription("刷新模型列表") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithTag("composer-model-${config.profileId}/old/model").performClick()
                compose.onNodeWithText("当前模型：old/model").assertIsDisplayed()
                assertEquals(config.profileId, store.read().profileId)
                assertEquals(revision, store.revision())
                assertEquals(listOf("old/model"), store.read().availableModels.map { it.id })
                assertTrue(server.requests.isEmpty())
            }
        }
    }

    @Test fun fetchesMissingV1FromTheEditorAndAppendsOnlySelectedModels() {
        CatalogServer().use { server ->
            val address = server.baseUrl.removeSuffix("/v1")
            server.replies.add(CatalogReply("missing route", status = 404))
            server.replies.add(CatalogReply("""{"data":[{"id":"auto/first"}]}"""))
            launch().use {
                fill(address)
                fetch()
                waitCatalog("auto/first")
                addSelected("auto/first")
                compose.onNodeWithText("API 地址").assertTextContains(address)
                compose.onNodeWithText("保存并使用").performClick()
                val store = ProviderStore(context)
                compose.waitUntil(10_000) { store.read().models.map { it.id } == listOf("auto/first") }
                assertEquals(address, store.read().baseUrl)
                compose.waitUntil(10_000) { compose.onAllNodes(hasText("添加供应商") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
                compose.onNode(hasText("编辑") and hasAnyAncestor(hasTestTag("provider-${store.read().profileId}"))).performClick()
                server.replies.add(CatalogReply("missing route", status = 404))
                server.replies.add(CatalogReply("""{"data":[{"id":"auto/first"},{"id":"auto/refreshed"}]}"""))
                fetch()
                waitCatalog("auto/first")
                compose.onNodeWithTag("catalog-model-auto/first").assertIsOn().assertIsNotEnabled()
                addSelected("auto/refreshed")
                compose.onNodeWithText("保存并使用").performClick()
                compose.waitUntil(8_000) { store.read().models.map { it.id } == listOf("auto/first", "auto/refreshed") }
                assertEquals(listOf("/models", "/v1/models", "/models", "/v1/models"), server.requests.map { it.path })
                assertTrue(server.requests.all { it.authorization == "Bearer draft-fixture-key" })
                assertEquals(address, store.read().baseUrl)
            }
        }
    }

    @Test fun cancellingAndAddingFromACatalogPreservesManualModels() {
        CatalogServer().use { server ->
            val store = ProviderStore(context)
            val config = store.save(null, "工作 API", server.baseUrl, "manual/model", "saved-key")
            repeat(2) { server.replies.add(CatalogReply("""{"data":[{"id":"catalog/a"},{"id":"catalog/b"}]}""")) }
            launch().use {
                compose.onNode(hasText("编辑") and hasAnyAncestor(hasTestTag("provider-${config.profileId}"))).performClick()
                fetch()
                waitCatalog("catalog/a")
                compose.onNodeWithTag("catalog-model-catalog/a").performClick()
                compose.onNodeWithText("取消").performClick()
                showCatalog()
                compose.onNodeWithTag("provider-model-manual/model").assertExists()
                compose.onNodeWithTag("provider-model-catalog/a").assertDoesNotExist()
                fetch()
                waitCatalog("catalog/a")
                compose.onNodeWithTag("catalog-model-catalog/a").assertIsOff()
                addSelected("catalog/b")
                compose.onNodeWithText("保存并使用").performClick()
                compose.waitUntil(8_000) { store.read().availableModels.size == 2 }
                assertEquals(listOf("manual/model", "catalog/b"), store.read().availableModels.map { it.id })
            }
        }
    }
}
