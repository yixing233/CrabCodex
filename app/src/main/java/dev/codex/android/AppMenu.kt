package dev.codex.android

import android.os.Build
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.rememberTransition
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlin.math.roundToInt

private val LocalMenuInteractive = staticCompositionLocalOf { true }
private val LocalMenuAnchor = staticCompositionLocalOf<AppMenuAnchorState?> { null }

private class AppMenuAnchorState {
    var pendingTouchFraction: Float? = null
    var touchFraction by mutableStateOf<Float?>(null)

    fun capture() { touchFraction = pendingTouchFraction }
}

/** Call captureAnchor in the trigger's onClick before opening its menu. */
@Composable
internal fun AppMenuAnchor(modifier: Modifier = Modifier,
    content: @Composable BoxScope.(captureAnchor: () -> Unit) -> Unit) {
    val anchor = remember { AppMenuAnchorState() }
    CompositionLocalProvider(LocalMenuAnchor provides anchor) {
        Box(modifier.onPreviewKeyEvent { anchor.pendingTouchFraction = null; false }.pointerInput(anchor) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                anchor.pendingTouchFraction = (down.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                try {
                    do {
                        // Observe after the child's clickable has handled this event; never consume it.
                        val event = awaitPointerEvent(PointerEventPass.Final)
                        if (event.changes.size > 1 || event.changes.any {
                            it.id == down.id && (it.position - down.position).getDistance() > viewConfiguration.touchSlop
                        }) anchor.pendingTouchFraction = null
                    } while (event.changes.any { it.pressed })
                } finally {
                    // Cancelled taps and scroll gestures must not affect a later accessibility click.
                    anchor.pendingTouchFraction = null
                }
            }
        }) { content(anchor::capture) }
    }
}

private class AppMenuPosition(private val margin: Int, private val gap: Int,
    private val topInset: Int, private val bottomInset: Int, private val anchorFraction: Float) : PopupPositionProvider {
    var origin by mutableStateOf(TransformOrigin.Center)
    var startScale by mutableStateOf(Offset(0.6f, 0.25f))

    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize,
        layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val anchorX = anchorBounds.left + anchorBounds.width * anchorFraction
        val preferredX = (anchorX - popupContentSize.width / 2f).roundToInt()
        val left = preferredX.coerceIn(margin, (windowSize.width - popupContentSize.width - margin).coerceAtLeast(margin))
        val fitsBelow = anchorBounds.bottom + gap + popupContentSize.height <= windowSize.height - margin - bottomInset
        val above = !fitsBelow && anchorBounds.top > windowSize.height - anchorBounds.bottom
        val preferredY = if (above) anchorBounds.top - popupContentSize.height - gap else anchorBounds.bottom + gap
        val top = preferredY.coerceIn(margin + topInset,
            (windowSize.height - popupContentSize.height - margin - bottomInset).coerceAtLeast(margin + topInset))
        origin = TransformOrigin(
            ((anchorX - left) / popupContentSize.width.coerceAtLeast(1)).coerceIn(0f, 1f),
            if (above) 1f else 0f)
        startScale = Offset((anchorBounds.width.toFloat() / popupContentSize.width.coerceAtLeast(1)).coerceIn(0.25f, 0.85f),
            (anchorBounds.height.toFloat() / popupContentSize.height.coerceAtLeast(1)).coerceIn(0.12f, 0.6f))
        return IntOffset(left, top)
    }
}

@Composable
internal fun AppDropdownMenu(expanded: Boolean, onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    val visibility = remember { MutableTransitionState(false) }
    visibility.targetState = expanded
    val transition = rememberTransition(visibility, label = "menu")
    val progress = transition.animateFloat(transitionSpec = {
        if (targetState) spring(dampingRatio = 0.82f, stiffness = 420f) else tween(180)
    }, label = "menu-expansion") { if (it) 1f else 0f }
    val opacity = transition.animateFloat(transitionSpec = { tween(if (targetState) 100 else 130) },
        label = "menu-opacity") { if (it) 1f else 0f }
    val density = LocalDensity.current
    val topInset = WindowInsets.systemBars.getTop(density)
    val bottomInset = WindowInsets.systemBars.getBottom(density)
    val anchor = LocalMenuAnchor.current
    val anchorFraction = anchor?.touchFraction ?: 0.5f
    val position = remember(density, topInset, bottomInset, anchorFraction) {
        with(density) { AppMenuPosition(12.dp.roundToPx(), 6.dp.roundToPx(), topInset, bottomInset, anchorFraction) }
    }
    val backdrop = LocalAppBackdrop.current
    val dark = colors.surface.luminance() < 0.5f
    val menuShape = remember { ContinuousRoundedShape(28.dp) }
    val windowSize = LocalWindowInfo.current.containerSize
    val viewportHeight = with(density) { (windowSize.height - topInset - bottomInset).toDp() }
    val maxWidth = with(density) { (windowSize.width.toDp() - 24.dp).coerceIn(1.dp, 320.dp) }
    val maxHeight = minOf(420.dp, (viewportHeight - 24.dp).coerceAtLeast(96.dp))
    if (visibility.currentState || visibility.targetState) {
        DisposableEffect(backdrop, anchor) {
            backdrop?.let { it.requestedCapture++; it.readers++ }
            onDispose {
                backdrop?.let { it.readers-- }
                anchor?.touchFraction = null
            }
        }
        Popup(popupPositionProvider = position, onDismissRequest = onDismissRequest,
            properties = PopupProperties(focusable = expanded, clippingEnabled = false)) {
            var menuPosition by remember { mutableStateOf(Offset.Zero) }
            Box(Modifier.widthIn(max = maxWidth).then(modifier)
                .widthIn(min = minOf(216.dp, maxWidth), max = maxWidth).width(IntrinsicSize.Max).heightIn(max = maxHeight)
                .onGloballyPositioned { menuPosition = it.positionOnScreen() }
                .graphicsLayer {
                    val fraction = progress.value
                    scaleX = position.startScale.x + (1f - position.startScale.x) * fraction
                    scaleY = position.startScale.y + (1f - position.startScale.y) * fraction
                    transformOrigin = position.origin
                    alpha = opacity.value
                    shadowElevation = 18.dp.toPx()
                    ambientShadowColor = Color.Black.copy(alpha = 0.12f)
                    spotShadowColor = Color.Black.copy(alpha = 0.18f)
                    shape = menuShape
                    clip = true
                }) {
                if (Build.VERSION.SDK_INT >= 31 && backdrop != null) {
                    Box(Modifier.matchParentSize().drawBehind {
                        drawRect(colors.surfaceContainerLow)
                        val offset = backdrop.position - menuPosition
                        translate(offset.x, offset.y) {
                            scale(1f / BackdropScale, pivot = Offset.Zero) { drawLayer(backdrop.layer) }
                        }
                    })
                }
                Surface(shape = menuShape,
                    color = colors.surfaceContainerLow.copy(alpha = if (Build.VERSION.SDK_INT < 31 || backdrop == null) 1f else if (dark) 0.86f else 0.88f),
                    contentColor = colors.onSurface,
                    border = BorderStroke(0.5.dp, Brush.verticalGradient(listOf(
                        Color.White.copy(alpha = if (dark) 0.14f else 0.85f), colors.outlineVariant.copy(alpha = 0.25f))))) {
                    CompositionLocalProvider(LocalMenuInteractive provides expanded) {
                        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                            .graphicsLayer {
                                alpha = ((progress.value - 0.18f) / 0.82f).coerceIn(0f, 1f)
                                translationY = (1f - progress.value) * 8.dp.toPx() * if (position.origin.pivotFractionY == 0f) -1 else 1
                            }
                            .then(if (expanded) Modifier else Modifier.clearAndSetSemantics {})
                            .padding(horizontal = 6.dp, vertical = 6.dp), content = content)
                    }
                }
            }
        }
    }
}

@Composable
internal fun AppMenuItem(label: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true, icon: Int? = null, selected: Boolean? = null,
    selectedDescription: String = "已选", detail: String? = null, shortcut: String? = null) {
    val colors = MaterialTheme.colorScheme
    val interactive = LocalMenuInteractive.current && enabled
    val haptic = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale = animateFloatAsState(if (pressed) 0.97f else 1f,
        spring(dampingRatio = 0.8f, stiffness = 700f), label = "menu-item-press")
    val contentColor = if (selected == true) colors.onSecondaryContainer else colors.onSurface
    val secondaryColor = if (selected == true) colors.onSecondaryContainer else colors.onSurfaceVariant
    val shape = remember { ContinuousRoundedShape(22.dp) }
    DropdownMenuItem(onClick = { haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick); onClick() }, enabled = interactive,
        interactionSource = interaction,
        modifier = modifier.padding(vertical = 1.dp).graphicsLayer {
            scaleX = pressScale.value; scaleY = pressScale.value
        }.clip(shape)
            .background(if (selected == true) colors.secondaryContainer else Color.Transparent)
            .semantics { if (selected != null) this.selected = selected },
        contentPadding = PaddingValues(start = if (icon != null) 6.dp else 14.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
        colors = MenuDefaults.itemColors(textColor = contentColor, leadingIconColor = secondaryColor,
            trailingIconColor = contentColor, disabledTextColor = colors.onSurface.copy(alpha = 0.38f),
            disabledLeadingIconColor = colors.onSurface.copy(alpha = 0.38f),
            disabledTrailingIconColor = colors.onSurface.copy(alpha = 0.38f)),
        text = {
            Column {
                Text(label, style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected == true) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                detail?.takeIf { it.isNotBlank() }?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (enabled) secondaryColor else colors.onSurface.copy(alpha = 0.38f))
                }
            }
        },
        leadingIcon = icon?.let { resource -> {
            Surface(shape = CircleShape,
                color = if (selected == true) colors.primary else colors.surfaceContainerHighest.copy(alpha = if (interactive) 0.75f else 0.3f),
                contentColor = (if (selected == true) colors.onPrimary else colors.onSurfaceVariant).copy(alpha = if (interactive) 1f else 0.38f)) {
                Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) { LucideIcon(resource, size = 18.dp) }
            }
        } },
        trailingIcon = if (selected != null || shortcut != null) {
            {
                if (selected != null) Box(Modifier.size(18.dp)) {
                    if (selected) LucideIcon(R.drawable.lucide_check, selectedDescription, size = 18.dp)
                } else Text(shortcut.orEmpty(), style = MaterialTheme.typography.labelMedium)
            }
        } else null)
}

@Composable
internal fun AppMenuDivider() {
    HorizontalDivider(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant)
}
