package dev.codex.android

import android.content.Intent
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class BrowserPanelTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun renderedBrowserSharesTabsAndKeepsWorkingOutsidePanel() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val preview = context.packageName.endsWith(".preview")
        val target = if (preview) Class.forName("dev.codex.android.RenderPreviewActivity") else MainActivity::class.java
        val intent = Intent(context, target).putExtra("scene", "layout-workspace")
        val client = OkHttpClient.Builder().readTimeout(25, TimeUnit.SECONDS).build()
        BrowserFixture().use { fixture ->
            ActivityScenario.launch<ComponentActivity>(intent).use { activity ->
                var browser: BrowserSession? = null
                activity.onActivity { browser = BrowserRuntime.get(it) }
                val control = BrowserControlServer(browser!!, "bc".repeat(32), 0)
                val worker = Executors.newSingleThreadExecutor()
                worker.execute(control::start)
                val ids = mutableListOf<String>()
                fun request(args: JSONObject, origin: Boolean = false, authenticated: Boolean = true): Pair<Int, JSONObject> {
                    val request = Request.Builder().url("http://127.0.0.1:${control.port}/command")
                        .post(args.toString().toRequestBody("application/json".toMediaType()))
                    if (authenticated) request.header("Authorization", "Bearer ${"bc".repeat(32)}")
                    if (origin) request.header("Origin", fixture.url)
                    return client.newCall(request.build()).execute().use { it.code to JSONObject(it.body.string()) }
                }
                fun command(args: JSONObject): JSONObject {
                    val (status, result) = request(args)
                    assertEquals(result.toString(), 200, status)
                    return result
                }
                fun target(snapshot: JSONObject, name: String): String = (0 until snapshot.getJSONArray("elements").length())
                    .map { snapshot.getJSONArray("elements").getJSONObject(it) }.first { it.optString("name") == name }.getString("ref")
                fun action(snapshot: JSONObject, action: String, name: String, text: String? = null): JSONObject =
                    command(json("action" to action, "tab_id" to snapshot.getString("tab_id"), "snapshot_id" to snapshot.getString("snapshot_id"),
                        "ref" to target(snapshot, name)).apply { if (text != null) put("text", text) })
                try {
                    assertEquals(401, request(json("action" to "tabs"), authenticated = false).first)
                    assertEquals(401, request(json("action" to "tabs"), origin = true).first)
                    TerminalRuntime.tabs.value.forEach { TerminalRuntime.close(it.id) }
                    val existing = command(json("action" to "tabs")).getJSONArray("tabs")
                    (0 until existing.length()).map { existing.getJSONObject(it).getString("tab_id") }
                        .forEach { command(json("action" to "tabs", "operation" to "close", "tab_id" to it)) }
                    compose.onNodeWithContentDescription("打开右侧栏").performClick()
                    compose.onNodeWithTag("tools-browser-card").assertIsDisplayed().performClick()
                    compose.onNodeWithTag("browser-viewport").assertIsDisplayed()
                    compose.onNodeWithTag("workspace-browser-tab-${browser!!.state.value.activeId}").assertIsSelected()
                    val rail = compose.onNodeWithTag("workspace-tool-tabs").fetchSemanticsNode().boundsInRoot
                    val viewport = compose.onNodeWithTag("browser-viewport").fetchSemanticsNode().boundsInRoot
                    assertTrue("The tab rail must sit beside the browser content", rail.left >= viewport.right)
                    compose.onNodeWithTag("workspace-tab-changes").assertDoesNotExist()
                    compose.onAllNodes(hasContentDescription("切换终端", substring = true)).assertCountEquals(0)
                    compose.onNodeWithTag("workspace-tab-title-browser:${browser!!.state.value.activeId}", useUnmergedTree = true).assertDoesNotExist()
                    val opened = command(json("action" to "tabs", "operation" to "new", "url" to fixture.url))
                    val id = opened.getString("active_id"); ids.add(id)
                    compose.onNodeWithTag("workspace-browser-tab-$id").assertIsSelected()
                    compose.onNodeWithTag("browser-tab-$id").assertDoesNotExist()
                    var snapshot = command(json("action" to "snapshot", "tab_id" to id))
                    assertTrue(snapshot.getString("text").contains("Browser fixture"))
                    assertFalse(snapshot.toString().contains("password-fixture-secret"))
                    assertTrue((0 until snapshot.getJSONArray("frames").length()).map { snapshot.getJSONArray("frames").getJSONObject(it) }.any { !it.getBoolean("accessible") })
                    snapshot = action(snapshot, "type", "Name", "中文 browser")
                    snapshot = action(snapshot, "click", "Greet")
                    assertTrue(snapshot.getString("text").contains("Hello 中文 browser"))
                    val old = snapshot
                    snapshot = action(snapshot, "click", "Replace action")
                    assertEquals(400, request(json("action" to "click", "tab_id" to id, "snapshot_id" to old.getString("snapshot_id"), "ref" to target(old, "Old action"))).first)
                    snapshot = action(snapshot, "click", "Frame action")
                    assertTrue("Frame click result: $snapshot", snapshot.getString("text").contains("Frame clicked"))
                    snapshot = action(snapshot, "type", "Shadow name", "组件中文")
                    snapshot = action(snapshot, "click", "Shadow greet")
                    assertTrue("Shadow click result: $snapshot", snapshot.getString("text").contains("Shadow hello 组件中文"))
                    snapshot = action(snapshot, "type", "Language", "zh")
                    assertTrue(snapshot.toString().contains("\"value\":\"zh\""))
                    snapshot = action(snapshot, "type", "Submit value", "submit-test")
                    snapshot = command(json("action" to "press_key", "tab_id" to id, "snapshot_id" to snapshot.getString("snapshot_id"),
                        "ref" to target(snapshot, "Submit value"), "key" to "Enter"))
                    assertTrue(snapshot.getString("text").contains("Form submitted"))
                    compose.onNodeWithContentDescription("返回工具").performClick()
                    compose.onNodeWithTag("tools-changes-card").performClick()
                    compose.onNodeWithTag("workspace-tab-changes").assertIsSelected()
                    compose.onNodeWithTag("changes-page").assertIsDisplayed()
                    compose.onNodeWithContentDescription("返回工具").performClick()
                    compose.onNodeWithTag("tools-terminal-card").performClick()
                    val terminal = TerminalRuntime.tabs.value.last()
                    val terminalId = terminal.id
                    compose.onNodeWithTag("workspace-terminal-tab-$terminalId").assertIsSelected()
                    compose.onNodeWithTag("terminal-page").assertIsDisplayed()
                    compose.onNodeWithTag("workspace-new-tab").performClick()
                    compose.onNodeWithTag("workspace-new-terminal").performClick()
                    val secondTerminal = TerminalRuntime.tabs.value.last()
                    assertTrue("A second terminal must be a separate tab", secondTerminal.id != terminalId)
                    compose.onNodeWithTag("workspace-terminal-tab-$terminalId").assertIsNotSelected()
                    compose.onNodeWithTag("workspace-terminal-tab-${secondTerminal.id}").assertIsSelected()
                    val collapsed = compose.onNodeWithTag("workspace-tool-tabs").fetchSemanticsNode().boundsInRoot
                    val content = compose.onNodeWithTag("terminal-screen").fetchSemanticsNode().boundsInRoot
                    compose.onNodeWithTag("workspace-tab-title-changes", useUnmergedTree = true).assertDoesNotExist()
                    compose.onNodeWithTag("workspace-tab-title-terminal:$terminalId", useUnmergedTree = true).assertDoesNotExist()
                    compose.onNodeWithTag("workspace-tab-title-terminal:${secondTerminal.id}", useUnmergedTree = true).assertDoesNotExist()
                    compose.onNodeWithTag("workspace-tab-title-browser:$id", useUnmergedTree = true).assertDoesNotExist()
                    compose.onNodeWithTag("workspace-tabs-toggle").performClick()
                    val expanded = compose.onNodeWithTag("workspace-tabs-drawer").fetchSemanticsNode().boundsInRoot
                    assertTrue("The expanded drawer must show names", expanded.width > collapsed.width + 100)
                    assertEquals("The floating drawer must not resize tool content", content,
                        compose.onNodeWithTag("terminal-screen").fetchSemanticsNode().boundsInRoot)
                    listOf("changes", "terminal:$terminalId", "terminal:${secondTerminal.id}", "browser:$id").forEach { key ->
                        val bounds = compose.onNodeWithTag("workspace-tab-title-$key", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                        assertTrue("$key must be visible inside the expanded rail: $bounds in $expanded",
                            bounds.width > 0 && bounds.height > 0 && bounds.left >= expanded.left && bounds.right <= expanded.right &&
                                bounds.top >= expanded.top && bounds.bottom <= expanded.bottom)
                    }
                    compose.onNodeWithTag("workspace-tab-title-terminal:$terminalId", useUnmergedTree = true)
                        .assert(hasText("终端 ${terminal.number}"))
                    compose.onNodeWithTag("workspace-tab-title-terminal:${secondTerminal.id}", useUnmergedTree = true)
                        .assert(hasText("终端 ${secondTerminal.number}"))
                    compose.onNodeWithTag("workspace-tab-title-browser:$id", useUnmergedTree = true)
                        .assert(hasText("浏览器 2"))
                    compose.onNodeWithTag("workspace-browser-tab-$id-drawer").performClick()
                    compose.onNodeWithTag("workspace-tabs-drawer").assertDoesNotExist()
                    compose.onNodeWithTag("workspace-browser-tab-$id").assertIsSelected()
                    compose.onNodeWithTag("workspace-tab-title-terminal:$terminalId", useUnmergedTree = true).assertDoesNotExist()
                    compose.onNodeWithTag("workspace-browser-tab-$id").performClick().assertIsSelected()
                    snapshot = command(json("action" to "snapshot", "tab_id" to id))
                    assertTrue(snapshot.getString("text").contains("Form submitted"))
                    command(json("action" to "scroll", "tab_id" to id, "y" to -10000))
                    compose.waitForIdle()
                    val bitmap = instrumentation.uiAutomation.takeScreenshot()
                    File(context.filesDir, "browser-panel.png").outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                    bitmap.recycle()
                    activity.recreate()
                    compose.onNodeWithTag("browser-viewport").assertIsDisplayed()
                    snapshot = command(json("action" to "snapshot", "tab_id" to id))
                    assertTrue(snapshot.getString("text").contains("Form submitted"))
                    compose.onNodeWithContentDescription("关闭侧栏").performClick()
                    compose.onNodeWithTag("composer-input").assertIsDisplayed()
                    snapshot = command(json("action" to "navigate", "tab_id" to id, "url" to "${fixture.url}/second"))
                    assertTrue(snapshot.getString("text").contains("Cookie retained"))
                    snapshot = command(json("action" to "navigate", "operation" to "back", "tab_id" to id))
                    assertTrue(snapshot.getString("text").contains("Browser fixture"))
                    snapshot = action(snapshot, "type", "Name", "hidden 中文")
                    snapshot = action(snapshot, "click", "Greet")
                    assertTrue("Hidden browser must handle a trusted click: $snapshot", snapshot.getString("text").contains("Hello hidden 中文"))
                    val screenshot = command(json("action" to "screenshot", "tab_id" to id))
                    val bytes = Base64.decode(screenshot.getString("data"), Base64.DEFAULT)
                    val image = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    assertTrue(image.width > 100 && image.height > 100)
                    val pixels = (1..12).map { image.getPixel(image.width * it / 14, image.height / 20) }
                    assertTrue("Offscreen screenshot must include rendered content", pixels.any { it and 0x00ffffff != 0x00ffffff && it and 0x00ffffff != 0 })
                    image.recycle()
                    val second = command(json("action" to "tabs", "operation" to "new", "url" to "${fixture.url}/second"))
                    ids.add(second.getString("active_id"))
                    compose.onNodeWithContentDescription("打开右侧栏").performClick()
                    compose.onNodeWithTag("workspace-browser-tab-$id").performClick().assertIsSelected()
                    assertEquals(id, command(json("action" to "tabs")).getString("active_id"))
                    compose.onNodeWithTag("workspace-new-tab").performClick()
                    compose.onNodeWithTag("workspace-new-browser-tab").performClick()
                    val newId = command(json("action" to "tabs")).getString("active_id"); ids.add(newId)
                    compose.onNodeWithTag("workspace-browser-tab-$newId").assertIsSelected()
                    compose.onNodeWithContentDescription("关闭浏览器标签").performClick()
                    compose.onNodeWithTag("workspace-browser-tab-$newId").assertDoesNotExist()
                    assertEquals(400, request(json("action" to "navigate", "url" to "file:///data/data/secret")).first)
                } finally {
                    ids.forEach { id -> try { request(json("action" to "tabs", "operation" to "close", "tab_id" to id)) } catch (_: Exception) { } }
                    TerminalRuntime.tabs.value.forEach { TerminalRuntime.close(it.id) }
                    control.close(); worker.shutdownNow()
                }
            }
        }
    }
}
