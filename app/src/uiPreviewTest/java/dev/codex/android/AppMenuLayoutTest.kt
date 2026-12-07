package dev.codex.android

import android.content.Intent
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class AppMenuLayoutTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun launch(longMenu: Boolean = false, rtl: Boolean = false): ActivityScenario<RenderPreviewActivity> {
        check(context.packageName.endsWith(".preview"))
        return ActivityScenario.launch<RenderPreviewActivity>(Intent(context, RenderPreviewActivity::class.java)
            .putExtra("scene", "models")).also { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    CodexTheme {
                        CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                            var expanded by remember { mutableStateOf(false) }
                            var selected by remember { mutableIntStateOf(-1) }
                            Box(Modifier.fillMaxSize().systemBarsPadding().testTag("menu-viewport")) {
                                Text("Selected: $selected", Modifier.align(Alignment.TopCenter))
                                AppMenuAnchor(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) { captureAnchor ->
                                    Button(onClick = { captureAnchor(); expanded = true },
                                        modifier = Modifier.fillMaxWidth().testTag("menu-trigger")) { Text("Open menu") }
                                    AppDropdownMenu(expanded, onDismissRequest = { expanded = false },
                                        modifier = Modifier.width(if (longMenu) 320.dp else 216.dp).testTag("test-menu")) {
                                        repeat(if (longMenu) 20 else 3) { index ->
                                            AppMenuItem(if (longMenu) "一个需要在窄屏中保持完整触控区域的长选项 $index" else "Option $index",
                                                modifier = Modifier.testTag("menu-option-$index"),
                                                onClick = { selected = index; expanded = false })
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun bounds(tag: String): Rect {
        val node = compose.onNodeWithTag(tag).fetchSemanticsNode()
        return compose.runOnIdle {
            val coordinates = node.layoutInfo.coordinates
            val position = coordinates.positionOnScreen()
            Rect(position.x, position.y, position.x + coordinates.size.width, position.y + coordinates.size.height)
        }
    }

    @Test fun longMenuFitsViewportOpensAboveAndScrollsToLastAction() {
        launch(longMenu = true).use {
            compose.onNodeWithTag("menu-trigger").performTouchInput { click(Offset(width * 0.9f, height / 2f)) }
            compose.onNodeWithTag("test-menu").assertIsDisplayed()
            val menu = bounds("test-menu")
            val viewport = bounds("menu-viewport")
            val margin = 12 * context.resources.displayMetrics.density
            assertTrue("Left margin: $menu in $viewport", menu.left >= viewport.left + margin - 1)
            assertTrue("Right margin: $menu in $viewport", menu.right <= viewport.right - margin + 1)
            assertTrue("Top stays in viewport", menu.top >= viewport.top)
            assertTrue("Bottom anchor opens upward", menu.bottom <= bounds("menu-trigger").top)
            compose.onNodeWithTag("menu-option-19").performScrollTo().assertIsDisplayed().performClick()
            compose.onNodeWithText("Selected: 19").assertIsDisplayed()
            compose.onNodeWithTag("test-menu").assertDoesNotExist()
        }
    }

    @Test fun rtlKeepsThePhysicalTouchAnchorAndSemanticClickReturnsToCenter() {
        launch(rtl = true).use {
            val trigger = compose.onNodeWithTag("menu-trigger")
            trigger.performTouchInput { click(Offset(width * 0.1f, height / 2f)) }
            val left = bounds("test-menu")
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            compose.onNodeWithTag("test-menu").assertDoesNotExist()
            trigger.performTouchInput { click(Offset(width * 0.9f, height / 2f)) }
            val right = bounds("test-menu")
            assertTrue("RTL follows physical touch: $left -> $right", right.left > left.left)
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            compose.onNodeWithTag("test-menu").assertDoesNotExist()
            trigger.performClick()
            assertEquals(bounds("menu-trigger").center.x, bounds("test-menu").center.x, 2f)
        }
    }
}
