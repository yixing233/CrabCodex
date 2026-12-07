package dev.codex.android

import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

internal const val BackdropScale = 0.25f

@Stable
internal class AppBackdrop(val layer: GraphicsLayer) {
    var readers by mutableIntStateOf(0)
    var position by mutableStateOf(Offset.Zero)
    var requestedCapture = 0
    var recordedCapture = -1
}

internal val LocalAppBackdrop = staticCompositionLocalOf<AppBackdrop?> { null }

@Composable
internal fun AppBackdropHost(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val layer = rememberGraphicsLayer()
    val backdrop = remember(layer) { AppBackdrop(layer) }
    val background = MaterialTheme.colorScheme.surfaceContainerLow
    val blurRadius = with(LocalDensity.current) { 14.dp.toPx() * BackdropScale }
    CompositionLocalProvider(LocalAppBackdrop provides backdrop) {
        Box(modifier.onGloballyPositioned { backdrop.position = it.positionOnScreen() }.drawWithContent {
            drawContent()
            if (Build.VERSION.SDK_INT >= 31 && backdrop.readers > 0 && backdrop.requestedCapture != backdrop.recordedCapture) {
                layer.renderEffect = BlurEffect(blurRadius, blurRadius, TileMode.Clamp)
                layer.record(size = IntSize((size.width * BackdropScale).toInt().coerceAtLeast(1),
                    (size.height * BackdropScale).toInt().coerceAtLeast(1))) {
                    drawRect(background)
                    scale(BackdropScale, pivot = Offset.Zero) { this@drawWithContent.drawContent() }
                }
                backdrop.recordedCapture = backdrop.requestedCapture
            }
        }) { content() }
    }
}
