package dev.codex.android

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection

/** Only the destination may handle Back while AnimatedContent retains the outgoing page. */
internal val LocalNavigationActive = staticCompositionLocalOf { true }

/** Shared page motion. Compose's animation clock respects the system animator duration scale. */
@Composable
internal fun <T : Any> NavigationTransition(target: T, depth: (T) -> Int, modifier: Modifier = Modifier,
    retainState: Boolean = false, slide: Boolean = true, content: @Composable (T) -> Unit) {
    val parentActive = LocalNavigationActive.current
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    val transition = updateTransition(target, label = "Navigation")
    val savedState = rememberSaveableStateHolder()
    val focus = LocalFocusManager.current
    LaunchedEffect(target) { focus.clearFocus() }
    Box(modifier.fillMaxSize().clipToBounds().background(MaterialTheme.colorScheme.background)) {
        transition.AnimatedContent(modifier = Modifier.fillMaxSize(), transitionSpec = {
            if (!slide) {
                (fadeIn(tween(160)) togetherWith fadeOut(tween(120))).using(null)
            } else {
                val forward = depth(targetState) > depth(initialState)
                val duration = if (forward) 280 else 240
                val enter = slideInHorizontally(tween(duration, easing = FastOutSlowInEasing)) {
                    direction * if (forward) it else -it / 4
                }
                val exit = slideOutHorizontally(tween(duration, easing = FastOutSlowInEasing)) {
                    direction * if (forward) -it / 4 else it
                }
                (enter togetherWith exit).apply { targetContentZIndex = if (forward) 1f else -1f }.using(null)
            }
        }, contentKey = { it }) { page ->
            val active = parentActive && page == target
            CompositionLocalProvider(LocalNavigationActive provides active) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
                    .then(if (active) Modifier else Modifier.semantics { hideFromAccessibility() })) {
                    if (retainState) savedState.SaveableStateProvider(page) { content(page) }
                    else content(page)
                }
            }
        }
        // Consume taps while pages overlap; Back may still reverse the transition immediately.
        if (transition.currentState != transition.targetState || transition.isRunning) {
            Box(Modifier.matchParentSize().pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                }
            })
        }
    }
}
