package dev.codex.android

import android.content.Intent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Renders the actual page composables with fixtures; no CLI or account is contacted. */
class CompactLayoutTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun capturesPagesAndKeepsPrimarySettingsVisible() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        for (scene in listOf("workspace", "projects", "sessions", "settings", "design")) {
            val intent = Intent(context, RenderPreviewActivity::class.java).putExtra("scene", "layout-$scene")
            ActivityScenario.launch<RenderPreviewActivity>(intent).use {
                compose.onNodeWithContentDescription("新任务").assertDoesNotExist()
                if (scene == "settings") {
                    compose.onNodeWithText("账户与模型").assertIsDisplayed()
                    compose.onNodeWithText("项目管理").assertIsDisplayed()
                    compose.onNodeWithText("无项目会话目录").assertIsDisplayed()
                    compose.onNodeWithText("运行与诊断").assertIsDisplayed()
                    compose.onNodeWithText("关于").assertIsDisplayed()
                }
                compose.waitForIdle()
                capturePreviewScreenshot("compact-$scene.png")
            }
        }
    }

    @Test fun navigatesDrawerProjectTreeAndOpensProviderManagerFromSettings() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = Intent(context, RenderPreviewActivity::class.java).putExtra("scene", "layout-workspace")
        ActivityScenario.launch<RenderPreviewActivity>(intent).use { scenario ->
            compose.onNodeWithContentDescription("菜单").performClick()
            compose.onNodeWithTag("drawer-new-thread").assertIsDisplayed().assertIsEnabled()
            val newChat = compose.onNodeWithTag("drawer-new-thread").getUnclippedBoundsInRoot()
            val settings = compose.onNodeWithTag("drawer-settings").getUnclippedBoundsInRoot()
            assertTrue("Settings stay below the project list", settings.top >=
                compose.onNodeWithTag("drawer-project-list").getUnclippedBoundsInRoot().bottom)
            compose.onNodeWithTag("drawer-project-list").performTouchInput { swipeUp() }
            compose.onNodeWithTag("drawer-new-thread").assertIsDisplayed()
            compose.onNodeWithTag("drawer-settings").assertIsDisplayed()
            assertTrue("New chat stays fixed while scrolling", newChat ==
                compose.onNodeWithTag("drawer-new-thread").getUnclippedBoundsInRoot())
            assertTrue("Settings stay fixed while scrolling", settings ==
                compose.onNodeWithTag("drawer-settings").getUnclippedBoundsInRoot())
            compose.onNodeWithTag("drawer-project-list").performTouchInput { swipeDown() }
            // The active project is expanded by default and lists its own conversations inline.
            compose.onNodeWithTag("drawer-project-codex-android").assertIsDisplayed()
            compose.onNodeWithText("实现模型和思考程度切换").assertIsDisplayed()
            // Collapsed project chats stay inside the project; only loose chats appear in recents.
            compose.onNodeWithText("运行测试并检查失败原因").assertDoesNotExist()
            compose.onNodeWithText("整理本周的想法").assertIsDisplayed()

            compose.onNodeWithTag("drawer-project-api-gateway").performClick()
            compose.onAllNodesWithText("运行测试并检查失败原因").assertCountEquals(1)
            compose.onNodeWithTag("drawer-project-api-gateway").performClick()
            compose.onNodeWithText("运行测试并检查失败原因").assertDoesNotExist()
            compose.onNodeWithText("整理本周的想法").assertIsDisplayed()
            capturePreviewScreenshot("projectless-drawer.png")

            // Selecting a conversation closes the drawer back to the chat screen.
            compose.onNodeWithText("实现模型和思考程度切换").performClick()
            compose.onNodeWithContentDescription("菜单").assertIsDisplayed()

            compose.onNodeWithContentDescription("菜单").performClick()
            compose.onNodeWithContentDescription("设置").performClick()
            compose.onNodeWithText("账户与模型").performClick()
            compose.onNodeWithText("ChatGPT 登录").assertIsDisplayed()
            compose.onNodeWithText("使用 OpenAI key 登录").assertIsDisplayed()
            compose.onNodeWithText("第三方API").assertIsDisplayed()
            compose.onNodeWithText("供应商与模型").assertDoesNotExist()
            compose.onNodeWithText("添加供应商").assertIsDisplayed()
            compose.onAllNodes(isDialog()).assertCountEquals(0)
            compose.onNodeWithText("添加供应商").performClick()
            compose.onNodeWithTag("provider-editor").assertIsDisplayed()
            compose.onAllNodes(isDialog()).assertCountEquals(0)
            compose.onNodeWithContentDescription("返回").performClick()
            compose.onNodeWithTag("provider-manager").assertIsDisplayed()
            compose.onNodeWithText("添加供应商").performClick()
            compose.onNodeWithTag("provider-editor").assertIsDisplayed()
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithTag("provider-manager").assertIsDisplayed()
            scenario.recreate()
            compose.onNodeWithTag("provider-manager").assertIsDisplayed()
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithTag("settings-root-page").assertIsDisplayed()
            compose.onNodeWithContentDescription("菜单").performClick()
            compose.onNodeWithTag("drawer-new-thread").performClick()
            compose.onNodeWithTag("settings-root-page").assertDoesNotExist()
            compose.onNodeWithTag("conversation-title").assertIsDisplayed()
        }
    }

    @Test fun drawerSearchFiltersProjectsAndRecentConversations() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = Intent(context, RenderPreviewActivity::class.java).putExtra("scene", "layout-workspace")
        ActivityScenario.launch<RenderPreviewActivity>(intent).use {
            compose.onNodeWithContentDescription("菜单").performClick()
            compose.onNodeWithContentDescription("搜索项目或会话").performClick()
            compose.onNodeWithText("搜索项目或会话").performTextInput("api-gateway")
            compose.onNodeWithTag("drawer-project-api-gateway").assertIsDisplayed()
            compose.onNodeWithTag("drawer-project-notes").assertDoesNotExist()
            compose.onNodeWithText("运行测试并检查失败原因").assertIsDisplayed()
            compose.onNodeWithText("整理本周的想法").assertDoesNotExist()
            compose.onNodeWithTag("drawer-search").performTextReplacement("整理")
            compose.onNodeWithTag("drawer-project-api-gateway").assertDoesNotExist()
            compose.onNodeWithText("整理本周的想法").assertIsDisplayed()
        }
    }

    @Test fun drawerCanCreateANewProject() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = Intent(context, RenderPreviewActivity::class.java).putExtra("scene", "layout-workspace")
        ActivityScenario.launch<RenderPreviewActivity>(intent).use {
            compose.onNodeWithContentDescription("菜单").performClick()
            compose.onNodeWithText("添加项目文件夹").assertDoesNotExist()
            compose.onNodeWithContentDescription("添加项目").performClick()
            compose.onNodeWithText("选择已有文件夹").assertIsDisplayed()
            capturePreviewScreenshot("project-add-menu.png")
            compose.onNodeWithText("新建项目").performClick()
            compose.onNodeWithText("新建项目").assertIsDisplayed()
            compose.onNodeWithText("取消").performClick()
        }
    }

    @Test fun configuresProjectlessDirectoryFromSettings() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = Intent(context, RenderPreviewActivity::class.java).putExtra("scene", "layout-settings")
        ActivityScenario.launch<RenderPreviewActivity>(intent).use {
            compose.onNodeWithText("无项目会话目录").performClick()
            compose.onNodeWithTag("projectless-directory").assertIsDisplayed()
            capturePreviewScreenshot("projectless-directory.png")
            compose.onNodeWithTag("projectless-directory").assertIsDisplayed().performTextReplacement("~/projects/invalid")
            compose.onNodeWithText("保存").performClick()
            compose.onNodeWithText("请选择与项目目录分开的无项目会话目录，例如 ~/chats").assertIsDisplayed()
            compose.onNodeWithTag("projectless-directory").performTextReplacement("~/preview-chats")
            compose.onNodeWithText("保存").performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("projectless-directory").fetchSemanticsNodes().isEmpty() }
            compose.onNodeWithText("~/preview-chats").assertIsDisplayed()
        }
    }
}
