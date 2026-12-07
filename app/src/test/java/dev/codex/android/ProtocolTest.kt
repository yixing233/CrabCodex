package dev.codex.android

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ProtocolTest {
    @Test fun streamingAndCompletedItemsDoNotDuplicate() {
        var items = Protocol.delta(emptyList(), "message-1", "agentMessage", "你好")
        items = Protocol.delta(items, "message-1", "agentMessage", "，手机")
        items = Protocol.upsert(items, Protocol.item(JSONObject("""{"id":"message-1","type":"agentMessage","text":"你好，手机"}""")))
        assertEquals(1, items.size)
        assertEquals("你好，手机", items[0].text)
    }
    @Test fun fileChangesRetainPathsAndDiffs() {
        val item = Protocol.item(JSONObject("""{"id":"f1","type":"fileChange","status":"completed","changes":[{"path":"src/main.kt","diff":"+hello"},{"path":"README.md","diff":"-old"}]}"""))
        assertTrue(item.text.contains("src/main.kt\n+hello"))
        assertTrue(item.text.contains("README.md\n-old"))
    }
    @Test fun restoresRunningTurnAndUserText() {
        val thread = JSONObject("""{"turns":[{"id":"t1","status":"inProgress","items":[{"id":"u1","type":"userMessage","content":[{"type":"text","text":"修复测试"}]}]}]}""")
        assertEquals("t1", Protocol.activeTurn(thread))
        assertEquals("修复测试", Protocol.history(thread).single().text)
        thread.getJSONArray("turns").getJSONObject(0).put("status", "failed")
        assertNull(Protocol.activeTurn(thread))
    }
    @Test fun nullAndUnknownFieldsAreHandled() {
        val item = Protocol.item(JSONObject("""{"id":"c1","type":"commandExecution","command":"pwd","aggregatedOutput":null,"extra":true}"""))
        assertEquals("", item.text)
        assertEquals("pwd", item.title)
    }
}
