package dev.codex.android

import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.parser.MarkdownParser
import org.junit.Assert.*
import org.junit.Test

class MessageFormattingTest {
    private fun fence(text: String): ASTNode = MarkdownParser(GFMFlavourDescriptor()).buildMarkdownTreeFromString(text)
        .children.first { it.type == MarkdownElementTypes.CODE_FENCE }

    @Test fun incompleteFenceRetainsLastTokenAndIndentation() {
        val text = "```python\n    print('你好')"
        assertEquals(FencedSource("    print('你好')", "python"), MessageFormatting.fencedSource(text, fence(text)))
        val complete = text + "\n```"
        assertEquals("    print('你好')\n", MessageFormatting.fencedSource(complete, fence(complete)).code)
    }
    @Test fun streamingAtEveryCharacterNeverDropsCode() {
        val text = "```kotlin\nval greeting = \"你好👋\"\nprintln(greeting)"
        for (length in 10..text.length) {
            val partial = text.take(length)
            assertEquals(partial.substringAfter('\n'), MessageFormatting.fencedSource(partial, fence(partial)).code)
        }
    }
    @Test fun tildeFenceAndBlankLinesArePreserved() {
        val text = "~~~text\n\n  example\n\n~~~"
        assertEquals("\n  example\n\n", MessageFormatting.fencedSource(text, fence(text)).code)
    }
    @Test fun onlyWebLinksOpenExternalActivities() {
        assertTrue(MessageFormatting.webLink("https://example.com/docs"))
        listOf("javascript:alert(1)", "intent://anything", "file:///root/key", "/root/projects/app.kt:12", "https:missing-host")
            .forEach { assertFalse(it, MessageFormatting.webLink(it)) }
    }
    @Test fun diffMetadataIsNotCountedAsAddedOrRemovedContent() {
        assertEquals(0, MessageFormatting.diffKind("+++ b/main.kt"))
        assertEquals(0, MessageFormatting.diffKind("--- a/main.kt"))
        assertEquals(1, MessageFormatting.diffKind("+new"))
        assertEquals(-1, MessageFormatting.diffKind("-old"))
        assertEquals(2, MessageFormatting.diffKind("@@ -1 +1 @@"))
    }
    @Test fun diffLinesComputeOldAndNewLineNumbersFromHunkHeader() {
        val diff = listOf("--- a/main.kt", "+++ b/main.kt", "@@ -10,3 +10,4 @@", " unchanged", "-removed", "+added one", "+added two", " trailing")
            .joinToString("\n")
        val lines = MessageFormatting.diffLines(diff)
        assertEquals(null to null, lines[0].oldLine to lines[0].newLine)
        assertEquals(null to null, lines[1].oldLine to lines[1].newLine)
        assertEquals(null to null, lines[2].oldLine to lines[2].newLine)
        assertEquals(10 to 10, lines[3].oldLine to lines[3].newLine)
        assertEquals(11 to null, lines[4].oldLine to lines[4].newLine)
        assertEquals(null to 11, lines[5].oldLine to lines[5].newLine)
        assertEquals(null to 12, lines[6].oldLine to lines[6].newLine)
        assertEquals(12 to 13, lines[7].oldLine to lines[7].newLine)
    }
    @Test fun longReplyIsNotTruncatedDuringStreaming() {
        val text = "# Important beginning\n" + "abc".repeat(80_000)
        val items = Protocol.delta(emptyList(), "long", "agentMessage", text)
        assertEquals(text, items.single().text)
        assertEquals("inProgress", items.single().status)
    }
}
