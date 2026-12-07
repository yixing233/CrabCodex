package dev.codex.android

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal class ContinuousRoundedShape(
    topStart: CornerSize,
    topEnd: CornerSize,
    bottomEnd: CornerSize,
    bottomStart: CornerSize,
) : CornerBasedShape(topStart, topEnd, bottomEnd, bottomStart) {
    constructor(radius: Dp, top: Boolean = true, bottom: Boolean = true) : this(
        CornerSize(if (top) radius else 0.dp), CornerSize(if (top) radius else 0.dp),
        CornerSize(if (bottom) radius else 0.dp), CornerSize(if (bottom) radius else 0.dp),
    )

    override fun createOutline(size: Size, topStart: Float, topEnd: Float, bottomEnd: Float,
        bottomStart: Float, layoutDirection: LayoutDirection): Outline = Outline.Generic(Path().apply {
        val topLeft = if (layoutDirection == LayoutDirection.Ltr) topStart else topEnd
        val topRight = if (layoutDirection == LayoutDirection.Ltr) topEnd else topStart
        val bottomRight = if (layoutDirection == LayoutDirection.Ltr) bottomEnd else bottomStart
        val bottomLeft = if (layoutDirection == LayoutDirection.Ltr) bottomStart else bottomEnd
        val width = size.width
        val height = size.height
        moveTo(topLeft, 0f)
        lineTo(width - topRight, 0f)
        cubicTo(width - topRight * 0.2f, 0f, width, topRight * 0.2f, width, topRight)
        lineTo(width, height - bottomRight)
        cubicTo(width, height - bottomRight * 0.2f, width - bottomRight * 0.2f, height, width - bottomRight, height)
        lineTo(bottomLeft, height)
        cubicTo(bottomLeft * 0.2f, height, 0f, height - bottomLeft * 0.2f, 0f, height - bottomLeft)
        lineTo(0f, topLeft)
        cubicTo(0f, topLeft * 0.2f, topLeft * 0.2f, 0f, topLeft, 0f)
        close()
    })

    override fun copy(topStart: CornerSize, topEnd: CornerSize, bottomEnd: CornerSize,
        bottomStart: CornerSize): CornerBasedShape = ContinuousRoundedShape(topStart, topEnd, bottomEnd, bottomStart)
}

internal val AppTypography = Typography(
    headlineLarge = TextStyle(fontSize = 26.sp, lineHeight = 33.sp, fontWeight = FontWeight.SemiBold),
    headlineMedium = TextStyle(fontSize = 22.sp, lineHeight = 29.sp, fontWeight = FontWeight.SemiBold),
    headlineSmall = TextStyle(fontSize = 20.sp, lineHeight = 27.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 18.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 12.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium),
)

internal val AppShapes = Shapes(
    extraSmall = ContinuousRoundedShape(8.dp), small = ContinuousRoundedShape(12.dp),
    medium = ContinuousRoundedShape(18.dp), large = ContinuousRoundedShape(24.dp),
    extraLarge = ContinuousRoundedShape(28.dp),
)

@Composable
internal fun FloatingSurface(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(modifier, shape = AppLayout.composerShape,
        color = colors.surfaceContainerLow, contentColor = colors.onSurface,
        shadowElevation = 3.dp,
        border = BorderStroke(0.5.dp, Brush.verticalGradient(listOf(
            Color.White.copy(alpha = if (colors.surface.luminance() < 0.5f) 0.13f else 0.95f),
            colors.outlineVariant.copy(alpha = 0.3f)))), content = content)
}

@Composable
internal fun CompactPill(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, expanded: Boolean = false,
    content: @Composable RowScope.() -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = animateFloatAsState(if (pressed) 0.95f else 1f,
        spring(dampingRatio = 0.72f, stiffness = 650f), label = "pill-press")
    val colors = MaterialTheme.colorScheme
    val color by animateColorAsState(if (expanded || pressed) colors.secondaryContainer else colors.surfaceContainerHigh,
        label = "pill-surface")
    val haptic = LocalHapticFeedback.current
    Box(modifier.animateContentSize(spring(dampingRatio = 0.9f, stiffness = 600f)).heightIn(min = 48.dp).clip(CircleShape)
        .clickable(enabled = enabled, role = Role.Button, interactionSource = interaction, indication = null,
            onClick = { haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick); onClick() }),
        contentAlignment = Alignment.Center) {
        Surface(
            shape = CircleShape, color = color,
            border = BorderStroke(0.5.dp, colors.outlineVariant.copy(alpha = 0.35f)),
            contentColor = colors.onSurface.copy(alpha = if (enabled) 1f else 0.38f),
            modifier = Modifier.heightIn(min = 34.dp).graphicsLayer { scaleX = scale.value; scaleY = scale.value }) {
            Row(Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp), content = content)
        }
    }
}

@Composable
internal fun AppIconButton(onClick: () -> Unit, icon: Int, description: String,
    enabled: Boolean = true, filled: Boolean = false) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = animateFloatAsState(if (pressed) 0.9f else 1f,
        spring(dampingRatio = 0.7f, stiffness = 650f), label = "icon-press")
    val colors = MaterialTheme.colorScheme
    val background by animateColorAsState(when {
        filled && enabled -> colors.primary
        filled || pressed -> colors.surfaceContainerHighest
        else -> Color.Transparent
    }, label = "icon-surface")
    Box(Modifier.size(48.dp).clip(CircleShape)
        .clickable(enabled = enabled, role = Role.Button, interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center) {
        Surface(shape = CircleShape, color = background,
            contentColor = (if (filled && enabled) colors.onPrimary else colors.onSurface).copy(alpha = if (enabled) 1f else 0.38f),
            modifier = Modifier.size(36.dp).graphicsLayer { scaleX = scale.value; scaleY = scale.value }) {
            Box(contentAlignment = Alignment.Center) { LucideIcon(icon, description, size = 20.dp) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppBottomSheet(onDismiss: () -> Unit, title: String,
    actions: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    ModalBottomSheet(onDismissRequest = onDismiss, shape = AppLayout.sheetShape,
        containerColor = colors.surfaceContainerLow, contentColor = colors.onSurface,
        tonalElevation = 0.dp, scrimColor = Color.Black.copy(alpha = 0.32f),
        properties = ModalBottomSheetProperties(
            isAppearanceLightStatusBars = colors.background.luminance() > 0.5f,
            isAppearanceLightNavigationBars = colors.surfaceContainerLow.luminance() > 0.5f),
        dragHandle = null,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        AppBackdropHost(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = AppLayout.gutter),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).semantics { heading() })
                    Box(Modifier.size(48.dp).semantics {
                        contentDescription = "收起面板"
                        dismiss { onDismiss(); true }
                    }, contentAlignment = Alignment.Center) {
                        Surface(Modifier.size(width = 28.dp, height = 3.dp),
                            shape = CircleShape, color = colors.onSurfaceVariant.copy(alpha = 0.35f)) {}
                    }
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically, content = actions)
                }
                content()
            }
        }
    }
}
