package dev.codex.android

import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class MessageRenderingTest {
    @get:Rule val compose = createEmptyComposeRule()
    private fun launch(scene: String) = ActivityScenario.launch<RenderPreviewActivity>(
        Intent(InstrumentationRegistry.getInstrumentation().targetContext, RenderPreviewActivity::class.java)
            .putExtra("scene", scene))
    private fun awaitText(text: String) = compose.waitUntil(10_000) {
        compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    }

    @Test fun incompleteCodePreservesAndCopiesLastCharacter() {
        launch("incomplete").use { scenario ->
            awaitText("print('你好👋')")
            compose.onNodeWithContentDescription("复制代码").performClick()
            scenario.onActivity { activity ->
                assertEquals("    print('你好👋')", activity.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text.toString())
            }
        }
    }

    @Test fun collapsedCodeCopiesAllLinesAndExpands() {
        launch("long").use { scenario ->
            awaitText("line 1")
            compose.onNodeWithContentDescription("复制代码").performClick()
            scenario.onActivity { activity ->
                val copied = activity.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text.toString()
                assertTrue(copied.trimEnd().endsWith("line 100"))
                assertEquals(100, copied.trimEnd().lines().size)
            }
            compose.onNodeWithText("展开全部 101 行").performScrollTo().performClick()
            compose.onNodeWithText("line 100", substring = true).assertExists()
        }
    }

    @Test fun completedToolOutputExpandsOnDemand() {
        launch("tools").use {
            compose.onNodeWithText("BUILD SUCCESSFUL", substring = true).assertDoesNotExist()
            compose.onNodeWithText("./gradlew test").performClick()
            compose.onNodeWithText("BUILD SUCCESSFUL", substring = true).assertIsDisplayed()
        }
    }

    @Test fun structuredToolsAndCommandMetadataAreVisible() {
        launch("activity").use {
            compose.onNodeWithText("思考了").performClick()
            awaitText("先定位消息流")
            compose.onNodeWithText("files · read_file").performScrollTo().performClick()
            compose.onNodeWithText("参数").assertExists()
            compose.onNodeWithText("结果").assertExists()
            compose.onNodeWithText("./gradlew test").performScrollTo().performClick()
            compose.onNodeWithText("退出码 0 · 耗时 1.24 秒").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("编辑了").performScrollTo().performClick()
            compose.onNodeWithText("+RichReply(reply)", substring = true).assertExists()
        }
    }

    @Test fun activityLinesStaySingleMutedRowsWithoutCards() {
        launch("compact").use {
            compose.onAllNodesWithText("运行了命令").assertCountEquals(2)
            compose.onNodeWithText("codex --version").assertIsDisplayed()
            compose.onNodeWithText("已创建").assertIsDisplayed()
            compose.onNodeWithText("codex-exp.mjs").assertIsDisplayed()
            compose.onNodeWithText("用时 43 分 27 秒").assertIsDisplayed()
            // Collapsed lines keep their details out of the transcript.
            compose.onNodeWithText("codex 0.173.0", substring = true).assertDoesNotExist()
            capturePreviewScreenshot("compact-transcript.png")
        }
    }

    @Test fun repliesDropTheAvatarRowAndKeepBodyTextCompact() {
        launch("compact").use {
            compose.onNodeWithText("Codex").assertDoesNotExist()
            awaitText("这三件事我先核实")
            val reply = compose.onNodeWithText("这三件事我先核实", substring = true).fetchSemanticsNode()
            val size = reply.size
            // 15sp body at 480dpi: a wrapped paragraph stays well under the old 16sp/26sp line box.
            assertTrue("reply text renders compactly", size.height < 400f)
        }
    }

    @Test fun codeHasHighlightingAndScrollsHorizontally() {
        launch("code").use {
            awaitText("fun greet")
            compose.waitUntil(10_000) {
                compose.onNodeWithText("fun greet", substring = true).fetchSemanticsNode()
                    .config[androidx.compose.ui.semantics.SemanticsProperties.Text].any { it.spanStyles.isNotEmpty() }
            }
            val code = compose.onNodeWithText("fun greet", substring = true)
            code.performTouchInput { swipeLeft() }
            assertTrue(code.fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.HorizontalScrollAxisRange].value() > 0f)
        }
    }

    @Test fun fileReferenceShowsPath() {
        launch("markdown").use {
            awaitText("Main.kt")
            compose.waitUntil(10_000) {
                compose.onNodeWithText("文件引用：", substring = true).fetchSemanticsNode()
                    .config[androidx.compose.ui.semantics.SemanticsProperties.Text].any { it.getLinkAnnotations(0, it.length).isNotEmpty() }
            }
            val reference = compose.onNodeWithText("文件引用：", substring = true).performScrollTo()
            val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            reference.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            val point = layout.getBoundingBox(layout.layoutInput.text.text.indexOf("Main.kt") + 2).center
            reference.performTouchInput { click(point) }
            awaitText("/root/projects/demo/Main.kt:12")
            compose.onNodeWithText("/root/projects/demo/Main.kt:12").assertIsDisplayed()
        }
    }

    @Test fun streamingKeepsReadingPositionUntilLatestIsPressed() {
        launch("stream").use { scenario ->
            awaitText("流式回复开头")
            compose.onNodeWithTag("messages").performTouchInput { swipeDown() }
            compose.onNodeWithText("最新回复").assertIsDisplayed()
            val before = compose.onNodeWithTag("messages").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange].value()
            scenario.onActivity { activity ->
                activity.messages = activity.messages.dropLast(1) + RenderFixtures.reply("流式回复开头\n\n" + (1..40).joinToString("\n\n") { "新增段落 $it" } + "\n\n流式末尾 END", "stream")
            }
            compose.waitForIdle()
            val after = compose.onNodeWithTag("messages").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange].value()
            assertEquals(before, after, 1f)
            compose.onNodeWithText("最新回复").performClick()
            awaitText("流式末尾 END")
            compose.waitUntil(10_000) { runCatching { compose.onNodeWithText("流式末尾 END").assertIsDisplayed(); true }.getOrDefault(false) }
        }
    }
}
