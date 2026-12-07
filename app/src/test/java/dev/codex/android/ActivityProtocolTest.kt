package dev.codex.android

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ActivityProtocolTest {
    private fun event(items: List<ChatItem>, method: String, json: String) = Protocol.event(items, method, JSONObject(json))!!

    @Test fun reasoningPartsStayOrderedAndCompletedItemReplacesDeltas() {
        var items = event(emptyList(), "item/reasoning/summaryTextDelta", """{"itemId":"r","summaryIndex":1,"delta":"然后测试"}""")
        items = event(items, "item/reasoning/summaryPartAdded", """{"itemId":"r","summaryIndex":1}""")
        items = event(items, "item/reasoning/summaryTextDelta", """{"itemId":"r","summaryIndex":0,"delta":"先读代码"}""")
        items = event(items, "item/reasoning/textDelta", """{"itemId":"r","contentIndex":0,"delta":"provider content"}""")
        assertEquals("先读代码\n\n然后测试", items.single().text)
        items = event(items, "item/completed", """{"item":{"id":"r","type":"reasoning","summary":["先读代码","然后测试"],"content":[]}}""")
        assertEquals("completed", items.single().status)
        assertEquals("先读代码\n\n然后测试", items.single().text)
    }

    @Test fun toolArgumentsProgressStructuredResultAndErrorsSurviveLifecycle() {
        var items = event(emptyList(), "item/started", """{"item":{"id":"m","type":"mcpToolCall","server":"files","tool":"read_file","arguments":{"path":"a.kt"},"status":"inProgress"}}""")
        items = event(items, "item/mcpToolCall/progress", """{"itemId":"m","message":"Reading a.kt"}""")
        items = event(items, "item/completed", """{"item":{"id":"m","type":"mcpToolCall","server":"files","tool":"read_file","arguments":{"path":"a.kt"},"status":"failed","error":{"message":"Not found"},"durationMs":123}}""")
        val item = items.single()
        assertEquals("files · read_file", item.title)
        assertTrue(item.progress.contains("Reading a.kt"))
        assertTrue(item.details.any { it.label == "参数" && it.content.contains("a.kt") })
        assertEquals("Not found", item.details.last().content)
        assertEquals(123L, item.durationMs)
        val result = Protocol.item(JSONObject("""{"id":"r","type":"mcpToolCall","result":{"content":[{"type":"text","text":"ok"},{"type":"image","data":"HUGE_BASE64"}],"structuredContent":{"count":2}}}"""))
        assertTrue(result.details.any { it.content.contains("ok") })
        assertTrue(result.details.any { it.content.contains("count") })
        assertFalse(result.details.any { it.content.contains("HUGE_BASE64") })
    }

    @Test fun commandKeepsDirectoryExitCodeDurationAndTerminalInput() {
        var items = event(emptyList(), "item/started", """{"item":{"id":"c","type":"commandExecution","command":"git status","cwd":"/root/projects/a","status":"inProgress"}}""")
        items = event(items, "item/commandExecution/outputDelta", """{"itemId":"c","delta":"clean"}""")
        items = event(items, "item/commandExecution/terminalInteraction", """{"itemId":"c","stdin":"y\n"}""")
        items = event(items, "item/completed", """{"item":{"id":"c","type":"commandExecution","command":"git status","cwd":"/root/projects/a","aggregatedOutput":"clean","exitCode":0,"durationMs":12,"status":"completed"}}""")
        val item = items.single()
        assertEquals("clean", item.text)
        assertEquals(0, item.exitCode)
        assertEquals(12L, item.durationMs)
        assertEquals("/root/projects/a", item.cwd)
        assertEquals(listOf("y\n"), item.terminalInputs)
        assertEquals("OK\nnext", MessageFormatting.terminalText("\u001b[32mOK\u001b[0m\r\nnext"))
    }

    @Test fun patchUpdatesKeepOperationAndPathsWithoutMixingApplyLogIntoDiff() {
        var items = event(emptyList(), "item/fileChange/patchUpdated", """{"itemId":"f","changes":[{"path":"a.kt","kind":{"type":"update","move_path":"b.kt"},"diff":"-old\n+new"}]}""")
        items = event(items, "item/fileChange/outputDelta", """{"itemId":"f","delta":"Applied successfully"}""")
        assertEquals("b.kt", items.single().changes.single().movedTo)
        assertEquals("-old\n+new", items.single().changes.single().diff)
        assertEquals("Applied successfully", items.single().progress)
    }

    @Test fun plansUpdateInPlaceAndDynamicToolFailureIsVisible() {
        var items = event(emptyList(), "turn/plan/updated", """{"turnId":"t","plan":[{"step":"检查","status":"inProgress"}]}""")
        items = event(items, "turn/plan/updated", """{"turnId":"t","plan":[{"step":"检查","status":"completed"}]}""")
        assertEquals("completed", items.single().status)
        assertEquals("检查", items.single().steps.single().text)
        val tool = Protocol.item(JSONObject("""{"id":"d","type":"dynamicToolCall","tool":"lookup","status":"completed","success":false,"contentItems":[{"type":"inputText","text":"Lookup failed"}]}"""))
        assertEquals("failed", tool.status)
        assertEquals("Lookup failed", tool.details.single().content)
    }
}
