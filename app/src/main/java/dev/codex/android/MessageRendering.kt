package dev.codex.android

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mikepenz.markdown.compose.components.markdownComponents
import com.mikepenz.markdown.compose.elements.MarkdownCodeBlock
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.markdownColor
import com.mikepenz.markdown.m3.markdownTypography
import com.mikepenz.markdown.model.markdownAnimations
import com.mikepenz.markdown.model.markdownDimens
import com.mikepenz.markdown.model.markdownPadding
import com.mikepenz.markdown.model.rememberMarkdownState
import dev.snipme.highlights.Highlights
import dev.snipme.highlights.model.BoldHighlight
import dev.snipme.highlights.model.ColorHighlight
import dev.snipme.highlights.model.SyntaxLanguage
import dev.snipme.highlights.model.SyntaxThemes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext

@Composable
fun ChatMessage(item: ChatItem) {
    when (item.kind) {
        "userMessage" -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                shape = AppLayout.bubbleShape, modifier = Modifier.widthIn(max = 340.dp)) {
                SelectionContainer {
                    Text(item.text, Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        fontSize = ChatText.body, lineHeight = ChatText.bodyLine, color = MaterialTheme.colorScheme.onSecondaryContainer)
                }
            }
        }
        // The reply is the content: no avatar and no name row, just the text plus a quiet copy affordance.
        "agentMessage" -> Column(Modifier.fillMaxWidth()) {
            RichReply(item.text)
            if (item.status != "inProgress") Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                CopyAction(item.text, "复制回复")
            }
        }
        else -> ActivityRecord(item)
    }
}

@Composable
fun RichReply(content: String, color: Color = MaterialTheme.colorScheme.onSurface) {
    // Rate-limit snapshots without cancelling an in-flight parse or clearing rendered text.
    val latest by rememberUpdatedState(content)
    var display by remember { mutableStateOf(content) }
    LaunchedEffect(Unit) {
        snapshotFlow { latest }.conflate().collect {
            display = it
            delay(50)
        }
    }
    val state = rememberMarkdownState(display, retainState = true)
    val body = MaterialTheme.typography.bodyLarge.copy(fontSize = ChatText.body, lineHeight = ChatText.bodyLine)
    val code = body.copy(fontSize = ChatText.code, lineHeight = ChatText.codeLine, fontFamily = FontFamily.Monospace)
    val heading = body.copy(fontWeight = FontWeight.SemiBold)
    val context = LocalContext.current
    var selectedLink by remember { mutableStateOf<String?>(null) }
    val uriHandler = remember(context) { object : UriHandler {
        override fun openUri(uri: String) {
            if (MessageFormatting.webLink(uri)) {
                try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri))) }
                catch (_: Exception) { selectedLink = uri }
            } else selectedLink = uri
        }
    } }
    CompositionLocalProvider(LocalUriHandler provides uriHandler) {
        SelectionContainer {
            Markdown(
                markdownState = state,
                modifier = Modifier.fillMaxWidth(),
                typography = markdownTypography(
                    text = body, paragraph = body, ordered = body, bullet = body, list = body, table = body,
                    h1 = heading.copy(fontSize = 19.sp, lineHeight = 26.sp),
                    h2 = heading.copy(fontSize = 17.sp, lineHeight = 24.sp),
                    h3 = heading.copy(fontSize = 16.sp, lineHeight = 23.sp), h4 = heading, h5 = heading, h6 = heading,
                    code = code, inlineCode = body.copy(fontFamily = FontFamily.Monospace), quote = body,
                    textLink = TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline)),
                ),
                colors = markdownColor(text = color, codeBackground = MaterialTheme.colorScheme.surfaceContainer,
                    inlineCodeBackground = MaterialTheme.colorScheme.surfaceContainerHigh),
                padding = markdownPadding(block = 6.dp, listIndent = 14.dp, listItemTop = 0.dp, listItemBottom = 0.dp),
                dimens = markdownDimens(tableCellWidth = 150.dp, tableCellPadding = 6.dp),
                animations = markdownAnimations(animateTextSize = { this }),
                components = markdownComponents(
                    checkbox = { model ->
                        val checked = model.content.substring(model.node.startOffset, model.node.endOffset).contains('x', ignoreCase = true)
                        DisableSelection {
                            Box(Modifier.padding(end = 6.dp).size(18.dp, 22.dp), contentAlignment = Alignment.Center) {
                                Icon(painterResource(if (checked) R.drawable.lucide_check else R.drawable.lucide_square),
                                    if (checked) "已完成" else "待完成", Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    },
                    codeFence = { model ->
                        val source = remember(model.content, model.node) { MessageFormatting.fencedSource(model.content, model.node) }
                        CodeSnippet(source.code, source.language)
                    },
                    codeBlock = { model -> MarkdownCodeBlock(model.content, model.node) { value, language, _ -> CodeSnippet(value, language.orEmpty()) } },
                ),
                loading = { Text(display, fontSize = ChatText.body, lineHeight = ChatText.bodyLine, color = color) },
                error = { Text(content, fontSize = ChatText.body, lineHeight = ChatText.bodyLine, color = color) },
            )
        }
    }
    selectedLink?.let { link ->
        AlertDialog(onDismissRequest = { selectedLink = null }, title = { Text(if (MessageFormatting.webLink(link)) "链接" else "文件或链接引用") },
            text = { SelectionContainer { Text(link, fontSize = ChatText.body) } },
            confirmButton = { TextButton(onClick = { copyMessage(context, link); selectedLink = null }) { Text("复制") } },
            dismissButton = { TextButton(onClick = { selectedLink = null }) { Text("关闭") } })
    }
}

@Composable
fun CodeSnippet(code: String, language: String, highlight: Boolean = true) {
    val dark = isSystemInDarkTheme()
    val background = MaterialTheme.colorScheme.surfaceContainer
    val foreground = MaterialTheme.colorScheme.onSurface
    var expanded by rememberSaveable { mutableStateOf(false) }
    var fullScreen by rememberSaveable { mutableStateOf(false) }
    val lines = remember(code) { code.lines() }
    val limited = lines.size > 60 && !expanded
    val visibleCode = if (limited) lines.take(60).joinToString("\n") else code
    val styled by produceState(AnnotatedString(visibleCode), visibleCode, language, dark, highlight, background, foreground) {
        value = withContext(Dispatchers.Default) {
            if (!highlight || language.isBlank() || visibleCode.length > 80_000) AnnotatedString(visibleCode)
            else runCatching {
                val name = when (language.lowercase()) { "kt" -> "kotlin"; "py" -> "python"; "js" -> "javascript"; "ts" -> "typescript"; "sh", "shell" -> "bash"; else -> language }
                val syntax = SyntaxLanguage.getByName(name)
                if (syntax == null) AnnotatedString(visibleCode) else buildAnnotatedString {
                    append(visibleCode)
                    Highlights.Builder().theme(SyntaxThemes.default(darkMode = dark)).code(visibleCode).language(syntax).build().getHighlights().forEach {
                        val style = when (it) {
                            is ColorHighlight -> SpanStyle(color = readableCodeColor(Color(it.rgb).copy(alpha = 1f), background, foreground))
                            is BoldHighlight -> SpanStyle(fontWeight = FontWeight.Bold)
                        }
                        addStyle(style, it.location.start, it.location.end)
                    }
                }
            }.getOrElse { AnnotatedString(visibleCode) }
        }
    }
    val renderedCode = if (styled.text == visibleCode) styled else AnnotatedString(visibleCode)
    Surface(shape = AppLayout.modelListShape, color = background, modifier = Modifier.fillMaxWidth()) {
        Column {
            DisableSelection {
                Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(language.ifBlank { "文本" }, Modifier.weight(1f), fontSize = 14.sp, fontFamily = FontFamily.Monospace)
                    IconButton(onClick = { fullScreen = true }) { LucideIcon(R.drawable.lucide_maximize_2, "全屏查看", size = 18.dp) }
                    CopyAction(code, "复制代码")
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SelectionContainer {
                Text(renderedCode,
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(14.dp),
                    fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 19.sp, softWrap = false)
            }
            if (lines.size > 60) DisableSelection {
                TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "收起" else "展开全部 ${lines.size} 行") }
            }
        }
    }
    if (fullScreen) CodeFullScreenDialog(language.ifBlank { "文本" }, code) { fullScreen = false }
}

@Composable
private fun CodeFullScreenDialog(title: String, code: String, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLowest) {
            Column {
                Row(Modifier.statusBarsPadding().fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) { LucideIcon(R.drawable.lucide_chevron_left, "关闭", size = 22.dp) }
                    Text(title, Modifier.weight(1f).padding(start = 4.dp), fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
                    CopyAction(code, "复制代码")
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SelectionContainer {
                    Text(code, Modifier.fillMaxSize().navigationBarsPadding()
                        .verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()).padding(16.dp),
                        fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 19.sp, softWrap = false)
                }
            }
        }
    }
}

private fun readableCodeColor(color: Color, background: Color, foreground: Color): Color {
    val back = background.luminance()
    for (step in 0..10) {
        val candidate = lerp(color, foreground, step / 10f)
        val luminance = candidate.luminance()
        if ((maxOf(back, luminance) + .05f) / (minOf(back, luminance) + .05f) >= 4.5f) return candidate
    }
    return foreground
}

@Composable
internal fun DiffContent(diff: String) {
    val fullMeta = remember(diff) { MessageFormatting.diffLines(diff) }
    val dark = isSystemInDarkTheme()
    var expanded by rememberSaveable { mutableStateOf(false) }
    val visible = if (expanded) fullMeta else fullMeta.take(80)
    // Right-aligned old|new line numbers, blank on the side a line doesn't exist on, so the eye can track
    // a hunk's position in the real file the way GitHub/most mobile diff viewers do.
    val gutter = remember(visible) { visible.joinToString("\n") { line ->
        (line.oldLine?.toString().orEmpty().padStart(4)) + " " + (line.newLine?.toString().orEmpty().padStart(4))
    } }
    val annotated = remember(visible, dark) { buildAnnotatedString {
        visible.forEachIndexed { index, meta ->
            val start = length
            append(meta.text)
            if (index < visible.lastIndex) append('\n')
            val color = when (meta.kind) {
                1 -> if (dark) Color(0xFF99DBB1) else Color(0xFF18633A)
                -1 -> if (dark) Color(0xFFFFADB3) else Color(0xFFAB2334)
                2 -> if (dark) Color(0xFFA4C8F4) else Color(0xFF315D91)
                else -> Color.Unspecified
            }
            addStyle(SpanStyle(color = color), start, length)
        }
    } }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
        Column {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("diff", Modifier.weight(1f), fontFamily = FontFamily.Monospace, fontSize = 14.sp)
                CopyAction(diff, "复制 diff")
            }
            Row(Modifier.padding(vertical = 4.dp)) {
                DisableSelection {
                    Text(gutter, Modifier.padding(start = 12.dp, end = 8.dp), fontFamily = FontFamily.Monospace, fontSize = 13.sp,
                        lineHeight = 19.sp, softWrap = false, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SelectionContainer { Text(annotated, Modifier.horizontalScroll(rememberScrollState()).padding(start = 8.dp, end = 12.dp),
                    fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 19.sp, softWrap = false) }
            }
            if (fullMeta.size > 80) TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "收起" else "展开全部 ${fullMeta.size} 行") }
        }
    }
}

@Composable
internal fun CopyAction(text: String, label: String) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(1500); copied = false } }
    // A 28dp tap target keeps the copy affordance out of the way of the transcript's line spacing.
    Box(Modifier.size(28.dp).clip(CircleShape)
        .clickable(enabled = text.isNotEmpty(), role = Role.Button) { copyMessage(context, text); copied = true },
        contentAlignment = Alignment.Center) {
        Icon(painterResource(if (copied) R.drawable.lucide_check else R.drawable.lucide_copy),
            if (copied) "已复制" else label, Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun copyMessage(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Codex", text))
}
