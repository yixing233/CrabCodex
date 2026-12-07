package dev.codex.android

import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.ast.findChildOfType
import org.intellij.markdown.ast.getTextInNode

data class FencedSource(val code: String, val language: String)
/** One rendered diff line plus its old/new file line numbers (null when the line doesn't exist on that side). */
data class DiffLine(val text: String, val kind: Int, val oldLine: Int?, val newLine: Int?)

object MessageFormatting {
    private val ansi = Regex("\u001B(?:\\[[0-?]*[ -/]*[@-~]|\\][^\u0007\u001B]*(?:\u0007|\u001B\\\\))")
    fun terminalText(value: String): String = ansi.replace(value, "").replace("\r\n", "\n").replace('\r', '\n')

    /** Preserve indentation and the last streamed character, including an unfinished fence. */
    fun fencedSource(content: String, node: ASTNode): FencedSource {
        val language = node.findChildOfType(MarkdownTokenTypes.FENCE_LANG)?.getTextInNode(content)
            ?.toString()?.trim()?.substringBefore(' ').orEmpty()
        val firstBreak = node.children.firstOrNull { it.type == MarkdownTokenTypes.EOL }
            ?: return FencedSource("", language)
        val endFence = node.findChildOfType(MarkdownTokenTypes.CODE_FENCE_END)
        val start = firstBreak.endOffset
        val end = endFence?.startOffset ?: node.endOffset
        return FencedSource(content.substring(start, end.coerceAtLeast(start)), language)
    }

    fun diffKind(line: String): Int = when {
        line.startsWith("+++") || line.startsWith("---") || line.startsWith("diff ") || line.startsWith("index ") -> 0
        line.startsWith("@@") -> 2
        line.startsWith('+') -> 1
        line.startsWith('-') -> -1
        else -> 0
    }

    private val hunkHeader = Regex("""@@ -(\d+)(?:,\d+)? \+(\d+)(?:,\d+)? @@""")

    /** Walks a unified diff and attaches old/new file line numbers to every content line, for a gutter. */
    fun diffLines(diff: String): List<DiffLine> {
        var oldLine = 0
        var newLine = 0
        var inHunk = false
        return diff.lineSequence().map { line ->
            val kind = diffKind(line)
            when {
                kind == 2 -> {
                    hunkHeader.find(line)?.let { oldLine = it.groupValues[1].toInt(); newLine = it.groupValues[2].toInt() }
                    inHunk = true
                    DiffLine(line, kind, null, null)
                }
                !inHunk -> DiffLine(line, kind, null, null) // file headers (---/+++/diff/index) before any hunk starts
                kind == 1 -> DiffLine(line, kind, null, newLine).also { newLine++ }
                kind == -1 -> DiffLine(line, kind, oldLine, null).also { oldLine++ }
                else -> DiffLine(line, kind, oldLine, newLine).also { oldLine++; newLine++ } // unchanged context line inside a hunk
            }
        }.toList()
    }

    fun webLink(value: String): Boolean = try {
        val uri = java.net.URI(value)
        uri.scheme?.lowercase() in setOf("https", "http") && !uri.host.isNullOrBlank()
    } catch (_: Exception) { false }
}
