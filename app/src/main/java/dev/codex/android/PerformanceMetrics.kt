package dev.codex.android

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.util.Locale

/** Telemetry shown in the context usage sheet: throughput, time to first token, cache reuse and context fill. */
data class TurnMetrics(
    val turnId: String = "",
    val startedAt: Long = 0L,
    val firstTokenAt: Long = 0L,
    val finishedAt: Long = 0L,
    /** Thread-cumulative output tokens when this turn began, so turn output is a delta. */
    val baselineOutputTokens: Long = 0L,
    val outputTokens: Long = 0L,
    /** Streamed agent characters; used as a live token estimate before usage arrives. */
    val streamedChars: Long = 0L,
    val inputTokens: Long = 0L,
    val cachedInputTokens: Long = 0L,
    val contextTokens: Long = 0L,
    val contextWindow: Long = 0L,
    /** Conversation totals reported by the CLI, used by the details sheet. */
    val totalInputTokens: Long = 0L,
    val totalOutputTokens: Long = 0L,
    val totalCachedInputTokens: Long = 0L,
    /** Bytes of the native tool specs the model receives; the app turns this into a token estimate. */
    val toolSpecBytes: Long = 0L,
) {
    val hasData: Boolean get() = startedAt > 0L || contextTokens > 0L || outputTokens > 0L
    val firstTokenMs: Long get() = if (startedAt > 0L && firstTokenAt >= startedAt) firstTokenAt - startedAt else -1L
    /** Conversation-wide cache reuse; falls back to the latest request before any total is known. */
    val cacheHit: Double get() = when {
        totalInputTokens > 0L -> totalCachedInputTokens.toDouble() / totalInputTokens
        inputTokens > 0L -> cachedInputTokens.toDouble() / inputTokens
        else -> -1.0
    }
    val contextRatio: Float get() = if (contextWindow > 0L) (contextTokens.toDouble() / contextWindow).toFloat().coerceIn(0f, 1f) else 0f
    val toolTokens: Long get() = toolSpecBytes / 4
    /** The CLI reports one total; system instructions are what is left after tools and messages. */
    fun systemTokens(messageTokens: Long): Long = (contextTokens - toolTokens - messageTokens).coerceAtLeast(0L)
}

/** Tokens streamed so far: authoritative usage once the CLI reports it, character estimate before that. */
private fun TurnMetrics.tokens(): Long = maxOf(outputTokens, streamedChars / 4)

/** Rough message size in tokens; the CLI only reports the total, so the split is an estimate. */
internal fun messageTokenEstimate(items: List<ChatItem>): Long = items.sumOf { item ->
    item.title.length + item.text.length + item.progress.length +
        item.details.sumOf { it.label.length + it.content.length } +
        item.changes.sumOf { it.path.length + it.diff.length }
}.toLong() / 4

internal fun formatTokens(value: Long): String = when {
    value >= 1_000_000 -> String.format(Locale.US, "%.1fM", value / 1_000_000.0)
    value >= 10_000 -> String.format(Locale.US, "%.0fk", value / 1000.0)
    value >= 1_000 -> String.format(Locale.US, "%.1fk", value / 1000.0)
    else -> value.toString()
}

internal fun formatDuration(ms: Long): String {
    val seconds = ms / 1000
    return when {
        seconds >= 60 -> "${seconds / 60} 分 ${seconds % 60} 秒"
        seconds >= 10 -> "$seconds 秒"
        else -> String.format(Locale.US, "%.1f 秒", ms / 1000.0)
    }
}

/** Output tokens per second measured from the first streamed token to the end (or now, while running). */
internal fun outputSpeed(metrics: TurnMetrics, now: Long): Double {
    val start = if (metrics.firstTokenAt > 0L) metrics.firstTokenAt else metrics.startedAt
    val end = if (metrics.finishedAt > 0L) metrics.finishedAt else now
    if (start <= 0L || end <= start) return -1.0
    return metrics.tokens() * 1000.0 / (end - start)
}

/** Context fill as a ring; it sits left of the send button and opens the details sheet. */
@Composable
internal fun ContextRing(metrics: TurnMetrics, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val arc = if (metrics.contextRatio > 0.85f) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    Box(modifier.size(40.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).testTag("context-ring")
        .semantics { contentDescription = "上下文使用情况，已使用 ${(metrics.contextRatio * 100).toInt()}%" },
        contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(18.dp)) {
            val stroke = 3.dp.toPx()
            drawArc(track, 0f, 360f, false, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
            if (metrics.contextRatio > 0f) drawArc(arc, -90f, 360f * metrics.contextRatio, false,
                style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, cap = StrokeCap.Round))
        }
    }
}

/** One stacked bar and matching legend; shares describe the estimated used context, not the window. */
@Composable
private fun ContextBreakdown(breakdown: List<Pair<String, Long>>) {
    val dark = isSystemInDarkTheme()
    val colors = if (dark) listOf(Color(0xFF82B1FF), Color(0xFFF5BD62), Color(0xFF68D6AD))
        else listOf(Color(0xFF3976D2), Color(0xFFBC791C), Color(0xFF218263))
    val total = breakdown.sumOf { it.second }
    val percentages = breakdown.map { (_, tokens) ->
        val percent = if (total > 0L) tokens.toDouble() * 100 / total else 0.0
        when {
            percent == 0.0 -> "0%"
            percent < 0.1 -> "<0.1%"
            else -> String.format(Locale.US, "%.1f%%", percent)
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.fillMaxWidth().height(10.dp).clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .testTag("context-breakdown-bar").semantics {
                contentDescription = "已用上下文构成：" + breakdown.mapIndexed { index, (label, _) ->
                    "$label ${percentages[index]}"
                }.joinToString("，")
            }) {
            Row(Modifier.fillMaxSize()) {
                breakdown.forEachIndexed { index, (_, tokens) ->
                    if (tokens > 0L) Box(Modifier.weight((tokens.toDouble() / total).toFloat()).fillMaxHeight().background(colors[index]))
                }
            }
        }
        Row(Modifier.fillMaxWidth().testTag("context-breakdown-legend"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            breakdown.forEachIndexed { index, (label, tokens) ->
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(colors[index]))
                        Text(label, fontSize = ChatText.activity, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(percentages[index], fontSize = ChatText.body, color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.testTag("context-share-$index"))
                    Text("${formatTokens(tokens)} tokens", fontSize = ChatText.metric, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Context breakdown, conversation totals and live performance; opened from the ring. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ContextSheet(metrics: TurnMetrics, items: List<ChatItem>, running: Boolean, onDismiss: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val messages = messageTokenEstimate(items)
    val system = metrics.systemTokens(messages)
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(running, metrics.turnId, metrics.outputTokens, metrics.streamedChars) {
        now = SystemClock.elapsedRealtime()
        while (running) {
            delay(500)
            now = SystemClock.elapsedRealtime()
        }
    }
    val speed = outputSpeed(metrics, now)
    val breakdown = listOf("系统" to system, "工具" to metrics.toolTokens, "消息" to messages)
    AppBottomSheet(onDismiss = onDismiss, title = "上下文使用情况") {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = AppLayout.gutter).padding(bottom = 20.dp).testTag("context-sheet"),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (metrics.contextWindow > 0L) "${formatTokens(metrics.contextTokens)} / ${formatTokens(metrics.contextWindow)}"
                    else formatTokens(metrics.contextTokens), style = MaterialTheme.typography.titleMedium, color = muted)
                Spacer(Modifier.weight(1f))
                if (metrics.contextWindow > 0L) Text("${(metrics.contextRatio * 100).toInt()}%",
                    style = MaterialTheme.typography.titleMedium, color = muted)
            }
            ContextBreakdown(breakdown)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text("本对话", style = MaterialTheme.typography.titleMedium)
            listOf(
                "累计输入" to formatTokens(metrics.totalInputTokens),
                "累计输出" to formatTokens(metrics.totalOutputTokens),
                "缓存命中率" to if (metrics.cacheHit >= 0) String.format(Locale.US, "%.0f%%", metrics.cacheHit * 100) else "—",
                "输出速度" to if (speed > 0) String.format(Locale.US, "%.0f tok/s", speed) else "—",
                "首字延迟" to if (metrics.firstTokenMs >= 0) String.format(Locale.US, "%.1f 秒", metrics.firstTokenMs / 1000.0) else "—",
            ).forEach { (label, value) ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, Modifier.weight(1f), fontSize = ChatText.body, color = MaterialTheme.colorScheme.onSurface)
                    Text(value, fontSize = ChatText.body, color = muted)
                }
            }
        }
    }
}

