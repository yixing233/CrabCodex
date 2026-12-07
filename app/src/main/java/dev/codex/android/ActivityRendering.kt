package dev.codex.android

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal fun isActivity(item: ChatItem) = item.kind !in setOf("userMessage", "agentMessage")

/** Shared diff palette so the file-change badge and the diff viewer agree on color. */
private fun addedColor(dark: Boolean) = if (dark) Color(0xFF99DBB1) else Color(0xFF18633A)
private fun removedColor(dark: Boolean) = if (dark) Color(0xFFFFADB3) else Color(0xFFAB2334)
private fun movedColor(dark: Boolean) = if (dark) Color(0xFFA4C8F4) else Color(0xFF315D91)

@Composable
internal fun ActivityGroup(items: List<ChatItem>) {
    // Consecutive activity items stay as individual muted lines; there is no card and no group header.
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(AppLayout.activityGap)) {
        items.forEach { item -> key(item.id) { ActivityRecord(item) } }
    }
}

/** Renders one activity item as a single muted line; tapping it reveals the details below. */
@Composable
internal fun ActivityRecord(item: ChatItem) {
    if (item.kind == "turnSummary") {
        ActivityLine(item.title, R.drawable.lucide_history, expandable = false, onClick = {})
        return
    }
    if (item.kind == "fileChange" && item.changes.isNotEmpty()) {
        item.changes.forEach { change -> key(change.path) { FileChangeRow(item, change) } }
        return
    }
    var manual by rememberSaveable(item.id) { mutableStateOf<Boolean?>(null) }
    val expanded = manual ?: (item.status == "failed" || (item.status == "inProgress" && item.kind == "commandExecution"))
    val icon = when (item.kind) {
        "reasoning" -> R.drawable.lucide_brain
        "plan", "taskPlan" -> R.drawable.lucide_list_checks
        "commandExecution" -> R.drawable.lucide_terminal
        "webSearch" -> R.drawable.lucide_search
        "fileChange" -> R.drawable.lucide_file_diff
        else -> R.drawable.lucide_wrench
    }
    val (label, detail) = activityLabel(item)
    Column(Modifier.fillMaxWidth()) {
        ActivityLine(label, icon, expandable = true, expanded = expanded, status = item.status,
            detail = detail, monospaceDetail = item.kind == "commandExecution", onClick = { manual = !expanded })
        if (expanded) Column(Modifier.padding(start = 20.dp, end = 4.dp, top = 2.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            when (item.kind) {
                "commandExecution" -> TerminalOutput(item)
                "reasoning", "plan" -> {
                    if (item.text.isNotBlank()) RichReply(item.text, MaterialTheme.colorScheme.onSurfaceVariant)
                    else Text(if (item.status == "inProgress") "思考中…" else "本次未返回思考摘要", fontSize = ChatText.activity)
                }
                "taskPlan" -> {
                    if (item.text.isNotBlank()) RichReply(item.text)
                    item.steps.forEach { step -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (step.status == "inProgress") CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp)
                        else Icon(painterResource(if (step.status == "completed") R.drawable.lucide_check else R.drawable.lucide_square), null, Modifier.size(14.dp))
                        Text(step.text, fontSize = ChatText.activity, lineHeight = ChatText.activityLine)
                    } }
                }
                "fileChange" -> if (item.text.isNotBlank()) DiffContent(item.text)
                else -> {
                    if (item.progress.isNotBlank()) PlainDetail("进度", item.progress)
                    if (item.text.isNotBlank()) PlainDetail("", item.text)
                    item.details.forEach { PlainDetail(it.label, it.content) }
                    if (item.details.isEmpty() && item.text.isBlank() && item.progress.isBlank()) Text(
                        if (item.status == "inProgress") "正在调用…" else "无文本结果", fontSize = ChatText.activity)
                    item.durationMs?.let { Text("耗时 ${it / 1000.0} 秒", fontSize = ChatText.activity, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
    }
}

/** Short verb plus the raw target, so a transcript line reads like "运行了命令 npm test". */
private fun activityLabel(item: ChatItem): Pair<String, String> = when (item.kind) {
    "commandExecution" -> "运行了命令" to item.title
    "mcpToolCall", "dynamicToolCall", "functionCallOutput" -> "调用了工具" to item.title
    "webSearch" -> "搜索了" to item.title.removePrefix("搜索 · ")
    "reasoning" -> "思考了" to ""
    "plan", "taskPlan" -> "更新了计划" to ""
    "collabAgentToolCall" -> "启动了子代理" to item.title.removePrefix("子代理 · ")
    else -> item.title to ""
}

@Composable
private fun ActivityLine(label: String, icon: Int, expandable: Boolean, onClick: () -> Unit, expanded: Boolean = false,
    status: String = "", detail: String = "", monospaceDetail: Boolean = false, trailing: @Composable RowScope.() -> Unit = {}) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().heightIn(min = 22.dp)
        .semantics { if (expandable) stateDescription = if (expanded) "已展开" else "已收起" }
        .then(if (expandable) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
        .padding(vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (status == "inProgress") CircularProgressIndicator(Modifier.size(13.dp), strokeWidth = 1.5.dp, color = muted)
        else Icon(painterResource(icon), null, Modifier.size(14.dp), tint = muted)
        Text(label, fontSize = ChatText.activity, lineHeight = ChatText.activityLine, maxLines = 1, color = muted)
        if (detail.isNotBlank()) Text(detail, Modifier.weight(1f, fill = false), fontSize = ChatText.activity, lineHeight = ChatText.activityLine,
            maxLines = 1, overflow = TextOverflow.Ellipsis, color = muted,
            fontFamily = if (monospaceDetail) FontFamily.Monospace else FontFamily.SansSerif)
        else Spacer(Modifier.weight(1f))
        trailing()
        if (status in setOf("failed", "declined", "interrupted")) {
            val label = when (status) { "failed" -> "失败"; "interrupted" -> "已停止"; else -> "已取消" }
            Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.errorContainer) {
                Text(label, Modifier.padding(horizontal = 5.dp, vertical = 1.dp), fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
            }
        }
        if (expandable) Icon(painterResource(R.drawable.lucide_chevron_down), if (expanded) "收起" else "展开",
            Modifier.size(12.dp).rotate(if (expanded) 180f else 0f), tint = muted)
    }
}

@Composable
private fun FileChangeRow(item: ChatItem, change: FileChange) {
    var expanded by rememberSaveable(item.id, change.path) { mutableStateOf(false) }
    val dark = isSystemInDarkTheme()
    val added = remember(change.diff) { change.diff.lineSequence().count { MessageFormatting.diffKind(it) == 1 } }
    val removed = remember(change.diff) { change.diff.lineSequence().count { MessageFormatting.diffKind(it) == -1 } }
    val action = when { change.movedTo.isNotBlank() -> "重命名了"; change.kind == "add" -> "已创建"; change.kind == "delete" -> "删除了"; else -> "编辑了" }
    Column(Modifier.fillMaxWidth()) {
        ActivityLine(action, R.drawable.lucide_square_pen, expandable = true, expanded = expanded, status = item.status,
            detail = change.path.substringAfterLast('/'), monospaceDetail = true, onClick = { expanded = !expanded }) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (added > 0) Text("+$added", fontSize = ChatText.activity, fontFamily = FontFamily.Monospace, color = addedColor(dark))
                if (removed > 0) Text("−$removed", fontSize = ChatText.activity, fontFamily = FontFamily.Monospace, color = removedColor(dark))
            }
        }
        if (expanded) Column(Modifier.padding(start = 20.dp, end = 4.dp, top = 2.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SelectionContainer { Text(change.path, fontSize = ChatText.activity, textDecoration = TextDecoration.Underline) }
            if (change.movedTo.isNotBlank()) Text("→ ${change.movedTo}", fontSize = ChatText.activity, color = movedColor(dark))
            DiffContent(change.diff)
            if (item.progress.isNotBlank()) PlainDetail("", item.progress)
        }
    }
}

@Composable
private fun PlainDetail(label: String, content: String) {
    Column {
        if (label.isNotBlank()) Text(label, fontSize = ChatText.activity, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            SelectionContainer(Modifier.weight(1f)) {
                Text(content, Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()),
                    fontFamily = FontFamily.Monospace, fontSize = ChatText.code, lineHeight = ChatText.codeLine, softWrap = false,
                    color = MaterialTheme.colorScheme.onSurface)
            }
            CopyAction(content, if (label.isBlank()) "复制内容" else "复制$label")
        }
    }
}

@Composable
private fun TerminalOutput(item: ChatItem) {
    val output = remember(item.text) { MessageFormatting.terminalText(item.text) }
    val transcript = buildString {
        append("$ ").append(item.title).append('\n')
        append(output.ifBlank { if (item.status == "inProgress") "等待输出…" else "无输出" })
        if (item.terminalInputs.isNotEmpty()) append("\n\nstdin\n").append(item.terminalInputs.joinToString("\n"))
    }
    val scroll = rememberScrollState()
    LaunchedEffect(output) { if (!scroll.isScrollInProgress) scroll.scrollTo(scroll.maxValue) }
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.padding(horizontal = 8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                LucideIcon(R.drawable.lucide_terminal, size = 13.dp)
                Spacer(Modifier.width(4.dp))
                Text("Shell", Modifier.weight(1f), fontSize = ChatText.activity, color = MaterialTheme.colorScheme.onSurfaceVariant)
                CopyAction(output, "复制输出")
            }
            if (item.cwd.isNotBlank()) Text(item.cwd, Modifier.padding(bottom = 4.dp), fontSize = ChatText.activity, color = MaterialTheme.colorScheme.onSurfaceVariant)
            SelectionContainer {
                Text(transcript, Modifier.fillMaxWidth().heightIn(max = 240.dp).verticalScroll(scroll)
                    .horizontalScroll(rememberScrollState()), fontSize = ChatText.code, lineHeight = ChatText.codeLine,
                    fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurface, softWrap = false)
            }
            val metadata = listOfNotNull(item.exitCode?.let { "退出码 $it" }, item.durationMs?.let { "耗时 ${it / 1000.0} 秒" })
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                if (item.status == "completed") Icon(painterResource(R.drawable.lucide_check), "成功", Modifier.size(13.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(4.dp))
                Text(metadata.joinToString(" · ").ifBlank { if (item.status == "inProgress") "运行中" else item.status },
                    fontSize = ChatText.activity, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
