package dev.codex.android

import android.app.Application
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/** Operates the actual system picker on the disposable preview package. */
class SharedFolderPickerTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private fun main(block: () -> Unit) = instrumentation.runOnMainSync(block)
    private fun waitFor(predicate: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 10_000
        while (!predicate() && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(40)
        assertTrue("Condition timed out", predicate())
    }
    private fun find(node: AccessibilityNodeInfo?, predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (node == null) return null
        if (predicate(node)) return node
        for (i in 0 until node.childCount) find(node.getChild(i), predicate)?.let { return it }
        return null
    }
    private fun systemClick(predicate: (AccessibilityNodeInfo) -> Boolean) {
        val automation = instrumentation.uiAutomation
        automation.serviceInfo = automation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
        }
        // Dialog and picker can be separate accessibility windows on narrow displays.
        fun locate() = (automation.windows.map { it.root } + automation.rootInActiveWindow)
            .firstNotNullOfOrNull { find(it) { candidate -> candidate.isEnabled && candidate.isVisibleToUser && predicate(candidate) } }
        try { waitFor { locate() != null } }
        catch (failure: AssertionError) {
            capturePreviewScreenshot("system-picker-failure.png")
            throw failure
        }
        var clicked = false
        waitFor {
            if (clicked) return@waitFor true
            var node = locate() ?: return@waitFor false
            while (!node.isClickable && node.parent != null) node = node.parent
            clicked = node.isEnabled && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            clicked
        }
    }
    private fun clean() {
        for (grant in context.contentResolver.persistedUriPermissions) {
            context.contentResolver.releasePersistableUriPermission(grant.uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        context.getSharedPreferences("shared_directories", Context.MODE_PRIVATE).edit().clear().commit()
        resetProviderFixtures(context)
    }

    private fun awaitCompose() {
        compose.waitUntil(10_000) {
            compose.onAllNodesWithTag("selected-folder").fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
        }
    }

    private fun cancelSystemPicker() {
        // DocumentsUI Back traverses parent folders before dismissing the picker.
        repeat(8) {
            if (instrumentation.uiAutomation.rootInActiveWindow?.packageName?.toString() == context.packageName) return
            instrumentation.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
            val deadline = SystemClock.uptimeMillis() + 2_000
            while (SystemClock.uptimeMillis() < deadline &&
                instrumentation.uiAutomation.rootInActiveWindow?.packageName?.toString() != context.packageName) SystemClock.sleep(50)
        }
        waitFor { instrumentation.uiAutomation.rootInActiveWindow?.packageName?.toString() == context.packageName }
    }

    private fun chooseFolder(root: File, checkCancel: Boolean = false) {
        val intent = Intent(context, RenderPreviewActivity::class.java).putExtra("scene", "shared-folders").putExtra("folderPath", root.path)
        ActivityScenario.launch<RenderPreviewActivity>(intent).use { scenario ->
            compose.onNodeWithTag("shared-folder-picker").performClick()
            waitFor { instrumentation.uiAutomation.rootInActiveWindow?.packageName?.toString()?.contains("documentsui") == true }
            if (checkCancel) {
                capturePreviewScreenshot("system-folder-picker.png")
                cancelSystemPicker()
                awaitCompose()
                compose.onNodeWithTag("selected-folder").assertTextEquals(root.path)
                compose.onNodeWithTag("shared-folder-picker").assertIsEnabled().performClick()
            }
            systemClick { it.viewIdResourceName?.endsWith(":id/action_menu_select") == true ||
                it.text?.toString()?.uppercase() in setOf("USE THIS FOLDER", "使用此文件夹") }
            systemClick { it.viewIdResourceName == "android:id/button1" || it.text?.toString()?.uppercase() in setOf("ALLOW", "允许") }
            waitFor { instrumentation.uiAutomation.rootInActiveWindow?.packageName?.toString() == context.packageName }
            awaitCompose()
            compose.waitUntil(8_000) { runCatching { SharedDirectoryStore(context).resolve(root.path) }.isSuccess }
            compose.onNodeWithTag("selected-folder").assertTextEquals(root.path)
            assertEquals(root, SharedDirectoryStore(context).resolve(root.path))
            scenario.recreate()
            awaitCompose()
            compose.onNodeWithTag("selected-folder").assertTextEquals(root.path)
            assertEquals(root, SharedDirectoryStore(context).resolve(root.path))
        }
    }

    @Test fun systemPickerPersistsSharedProjectsAndCreatesIndependentChatFolders() {
        check(context.packageName == "dev.codex.android.preview")
        // Set appops from the host before instrumentation: changing this permission kills the UID.
        assumeTrue("Run with MANAGE_EXTERNAL_STORAGE allowed", SharedDirectoryStore.hasFileAccess(context))
        clean()
        val root = File("/storage/emulated/0/Documents/codex-picker-${System.nanoTime()}")
        check(root.mkdirs())
        val original = File(root, "keep.txt").apply { writeText("keep") }
        val owner = object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
        try {
            chooseFolder(root, checkCancel = true)
            lateinit var vm: CodexViewModel
            main { vm = ViewModelProvider(owner, ViewModelProvider.AndroidViewModelFactory(context.applicationContext as Application))[CodexViewModel::class.java] }
            main { vm.saveProjectlessDirectory(root.path) }
            waitFor { !vm.state.value.busy && vm.state.value.projectless.directory == root.path }
            val chats = ProjectlessWorkspaceStore(EmbeddedRuntime(context).home, SharedDirectoryStore(context)::resolve)
            val first = chats.create(root.path)
            val second = chats.create(root.path)
            assertNotEquals(first, second)
            assertTrue(File(first).isDirectory && File(second).isDirectory)
            assertTrue(vm.state.value.projectless.contains(first))
            main { vm.useSharedProject(root.path) }
            waitFor { !vm.state.value.busy && vm.state.value.error != null }
            assertTrue(vm.state.value.error.orEmpty().contains("分开"))
            main { owner.viewModelStore.clear() }
            context.getSharedPreferences("runtime", Context.MODE_PRIVATE).edit().remove("projectlessSettings").commit()
            val projectA = File(root, "work/demo").apply { check(mkdirs()) }
            val projectB = File(root, "personal/demo").apply { check(mkdirs()) }
            chooseFolder(projectA)
            chooseFolder(projectB)
            main { vm = ViewModelProvider(owner, ViewModelProvider.AndroidViewModelFactory(context.applicationContext as Application))[CodexViewModel::class.java] }
            for (project in listOf(projectA, projectB, projectA)) {
                main { vm.useSharedProject(project.path) }
                waitFor { !vm.state.value.busy && vm.state.value.cwd == project.path }
            }
            val paths = setOf(projectA.path, projectB.path)
            assertEquals(paths, SharedDirectoryStore(context).projects().map { it.cwd }.toSet())
            main { owner.viewModelStore.clear() }
            main { vm = ViewModelProvider(owner, ViewModelProvider.AndroidViewModelFactory(context.applicationContext as Application))[CodexViewModel::class.java] }
            waitFor { vm.state.value.projects.map { it.cwd }.containsAll(paths) }
            assertEquals(projectA.path, vm.state.value.cwd)
            EmbeddedRuntime(context).save("consent", "yes")
            main { owner.viewModelStore.clear() }
            main { vm = ViewModelProvider(owner, ViewModelProvider.AndroidViewModelFactory(context.applicationContext as Application))[CodexViewModel::class.java] }
            WorkspaceServer(ProviderStore(context).revision(), failFirstStart = false).use { server ->
                main { vm.connect(start = false) }
                waitFor { vm.state.value.connected && !vm.state.value.connecting }
                main { vm.draft("project a"); vm.send() }
                waitFor { !vm.state.value.busy && vm.state.value.threadId != null && vm.state.value.activeTurn == null }
                val firstThread = vm.state.value.threadId!!
                main { vm.openProject(LocalProject(projectB.name, projectB.path)); vm.draft("project b"); vm.send() }
                waitFor { !vm.state.value.busy && vm.state.value.threadId != null && vm.state.value.activeTurn == null }
                val secondThread = vm.state.value.threadId!!
                assertNotEquals(firstThread, secondThread)
                main { vm.select(firstThread) }
                waitFor { !vm.state.value.busy && vm.state.value.threadId == firstThread }
                assertEquals(projectA.path, vm.state.value.cwd)
                main { vm.draft("continue a"); vm.send() }
                waitFor { !vm.state.value.busy && vm.state.value.activeTurn == null && vm.state.value.draft.isEmpty() }
                assertEquals(listOf(projectA.path, projectB.path, projectA.path), server.turns.toList())
                val state = vm.state.value
                val groups = SidebarThreads.group(state.projects, state.threads, state.cwd, state.projectless)
                assertEquals(listOf(firstThread), groups.byProject[projectA.path]!!.map { it.id })
                assertEquals(listOf(secondThread), groups.byProject[projectB.path]!!.map { it.id })
                main { owner.viewModelStore.clear() }
            }
            ActivityScenario.launch<RenderPreviewActivity>(Intent(context, RenderPreviewActivity::class.java)
                .putExtra("scene", "project-manager")).use { scenario ->
                compose.onNodeWithContentDescription("添加项目").assertIsDisplayed()
                compose.onNodeWithTag("settings-project-${projectA.path}").assertIsSelected()
                compose.onNodeWithTag("settings-project-${projectB.path}").performClick().assertIsSelected()
                compose.onAllNodesWithText("demo").assertCountEquals(2)
                scenario.recreate()
                compose.onNodeWithTag("settings-project-${projectB.path}").assertIsSelected()
                compose.onNodeWithText(projectA.path).assertIsDisplayed()
                compose.onNodeWithText(projectB.path).assertIsDisplayed()
                capturePreviewScreenshot("multiple-project-folders.png")
            }
            assertEquals("keep", original.readText())
            val grant = context.contentResolver.persistedUriPermissions.first { it.uri.toString().endsWith("%2Fpersonal%2Fdemo") }
            context.contentResolver.releasePersistableUriPermission(grant.uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            assertThrows(IllegalStateException::class.java) { SharedDirectoryStore(context).resolve(projectB.path) }
            assertEquals(projectA, SharedDirectoryStore(context).resolve(projectA.path))
        } finally {
            main { owner.viewModelStore.clear() }
            check(root.parentFile?.path == "/storage/emulated/0/Documents" && root.name.startsWith("codex-picker-"))
            root.deleteRecursively()
            clean()
        }
    }

    @Test fun missingPermissionShowsExplanationWithoutChangingTheFolder() {
        check(context.packageName == "dev.codex.android.preview")
        assumeFalse("Run with MANAGE_EXTERNAL_STORAGE disabled", SharedDirectoryStore.hasFileAccess(context))
        clean()
        ActivityScenario.launch<RenderPreviewActivity>(Intent(context, RenderPreviewActivity::class.java)
            .putExtra("scene", "shared-folders").putExtra("folderPath", "~/chats")).use { scenario ->
            compose.onNodeWithTag("shared-folder-picker").performClick()
            compose.onNodeWithText("前往授权").assertIsDisplayed()
            compose.onNodeWithTag("selected-folder").assertTextEquals("~/chats")
            scenario.recreate()
            compose.onNodeWithText("前往授权").assertIsDisplayed()
            capturePreviewScreenshot("folder-permission-help.png")
            compose.onNodeWithText("前往授权").performClick()
            waitFor { instrumentation.uiAutomation.rootInActiveWindow?.packageName?.toString() == "com.android.settings" }
            instrumentation.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
            waitFor { instrumentation.uiAutomation.rootInActiveWindow?.packageName?.toString() == context.packageName }
            compose.onNodeWithTag("selected-folder").assertTextEquals("~/chats")
            compose.onNodeWithText("前往授权").assertIsEnabled()
            compose.onNodeWithText("尚未开启文件访问权限，可重试授权或取消选择").assertIsDisplayed()
        }
    }

    @Test fun directorySettingsExposeSystemFolderSelection() {
        check(context.packageName in setOf("dev.codex.android.preview", "dev.codex.android.settings.preview"))
        ActivityScenario.launch<RenderPreviewActivity>(Intent(context, RenderPreviewActivity::class.java)
            .putExtra("scene", "layout-settings")).use { scenario ->
            compose.onNodeWithText("项目管理").performClick()
            // The closed drawer retains an offscreen button with the same label.
            val addButtons = compose.onAllNodesWithContentDescription("添加项目")
            val visibleAdd = addButtons.fetchSemanticsNodes().indices.first { addButtons[it].isDisplayed() }
            compose.onNodeWithText("添加项目文件夹").assertDoesNotExist()
            capturePreviewScreenshot("shared-project-settings.png")
            addButtons[visibleAdd].performClick()
            compose.onNodeWithText("新建项目").assertIsDisplayed()
            compose.onNodeWithText("选择已有文件夹").assertIsDisplayed()
            instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            compose.onNodeWithTag("project-add-menu").assertDoesNotExist()
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithText("无项目会话目录").performClick()
            compose.onAllNodesWithText("选择手机文件夹").onLast().assertIsDisplayed()
            capturePreviewScreenshot("shared-projectless-settings.png")
        }
    }

    @Test fun projectMenuKeepsSystemPickerCallbackAfterDismissal() {
        check(context.packageName in setOf("dev.codex.android.preview", "dev.codex.android.settings.preview"))
        assumeTrue("Run with MANAGE_EXTERNAL_STORAGE allowed", SharedDirectoryStore.hasFileAccess(context))
        clean()
        val root = File("/storage/emulated/0/Documents/codex-menu-${System.nanoTime()}")
        check(root.mkdirs())
        try {
            EmbeddedRuntime(context).save("cwd", root.path)
            ActivityScenario.launch<RenderPreviewActivity>(Intent(context, RenderPreviewActivity::class.java)
                .putExtra("scene", "project-manager")).use { scenario ->
                fun openMenu() {
                    val buttons = compose.onAllNodesWithContentDescription("添加项目")
                    val visible = buttons.fetchSemanticsNodes().indices.first { buttons[it].isDisplayed() }
                    buttons[visible].performClick()
                    compose.onNodeWithTag("project-add-menu").assertIsDisplayed()
                }
                openMenu()
                compose.onNodeWithText("选择已有文件夹").performClick()
                waitFor { instrumentation.uiAutomation.rootInActiveWindow?.packageName?.toString()?.contains("documentsui") == true }
                cancelSystemPicker()
                compose.waitUntil(10_000) {
                    compose.onAllNodesWithContentDescription("添加项目").fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
                }
                compose.onNodeWithTag("project-add-menu").assertDoesNotExist()
                openMenu()
                compose.onNodeWithText("选择已有文件夹").performClick()
                waitFor { instrumentation.uiAutomation.rootInActiveWindow?.packageName?.toString()?.contains("documentsui") == true }
                systemClick { it.viewIdResourceName?.endsWith(":id/action_menu_select") == true ||
                    it.text?.toString()?.uppercase() in setOf("USE THIS FOLDER", "使用此文件夹") }
                systemClick { it.viewIdResourceName == "android:id/button1" || it.text?.toString()?.uppercase() in setOf("ALLOW", "允许") }
                waitFor { SharedDirectoryStore(context).projects().any { it.cwd == root.path } }
                compose.waitUntil(10_000) {
                    compose.onAllNodesWithTag("settings-project-${root.path}").fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
                }
                compose.onNodeWithTag("settings-project-${root.path}").assertIsSelected()
                scenario.recreate()
                compose.onNodeWithTag("settings-project-${root.path}").assertIsSelected()
            }
        } finally {
            check(root.parentFile?.path == "/storage/emulated/0/Documents" && root.name.startsWith("codex-menu-"))
            root.deleteRecursively()
            clean()
        }
    }
}
