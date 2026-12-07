package dev.codex.android

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class McpElicitationTest {
    private fun form(schema: String) = McpElicitationForm(JSONObject(schema))

    @Test fun requiredAndOptionalValuesPreserveTheirTypes() {
        val form = form("""{"type":"object","properties":{"name":{"type":"string"},"count":{"type":"integer","minimum":1,"maximum":5},"score":{"type":"number"},"approved":{"type":"boolean","default":false},"optional":{"type":"string"}},"required":["name","count","approved"]}""")
        assertEquals("false", form.initialValues()["approved"])
        assertTrue(form.isRequired("name"))
        val content = form.content(mapOf("name" to "测试", "count" to "2", "score" to "1.5", "approved" to "false"))
        assertEquals("测试", content.getString("name"))
        assertEquals(2L, content.getLong("count"))
        assertEquals(1.5, content.getDouble("score"), 0.0)
        assertFalse(content.getBoolean("approved"))
        assertFalse(content.has("optional"))
        assertTrue(runCatching { form.content(mapOf("name" to "x", "count" to "6", "approved" to "true")) }.isFailure)
        assertTrue(runCatching { form.content(mapOf("name" to "x", "count" to "1.5", "approved" to "true")) }.isFailure)
        assertTrue(runCatching { form.content(emptyMap()) }.isFailure)
    }

    @Test fun enumValuesStayDistinctFromTheirLabelsAndLengthsCountUnicodeCharacters() {
        val form = form("""{"type":"object","properties":{"choice":{"type":"string","oneOf":[{"const":"a","title":"选项 A"},{"const":"b","title":"选项 B"}]},"emoji":{"type":"string","minLength":1,"maxLength":1}},"required":["choice","emoji"]}""")
        assertEquals(listOf("a" to "选项 A", "b" to "选项 B"), form.options(form.fields.single { it.first == "choice" }.second))
        assertEquals("👋", form.content(mapOf("choice" to "a", "emoji" to "👋")).getString("emoji"))
        assertTrue(runCatching { form.content(mapOf("choice" to "选项 A", "emoji" to "👋")) }.isFailure)
    }

    @Test fun invalidFormatsAndUnsupportedSchemasDoNotProduceAcceptedContent() {
        for ((format, invalid) in listOf("email" to "bad", "uri" to "relative", "date" to "2026-02-31", "date-time" to "not-a-date")) {
            val form = form("""{"type":"object","properties":{"value":{"type":"string","format":"$format"}},"required":["value"]}""")
            assertTrue(runCatching { form.content(mapOf("value" to invalid)) }.isFailure)
        }
        assertTrue(runCatching { form("""{"type":"object","properties":{"nested":{"type":"object"}}}""") }.isFailure)
        assertTrue(runCatching { form("""{"type":"object","properties":{},"required":["missing"]}""") }.isFailure)
        assertEquals(0, form("""{"type":"object","properties":{}}""").content(emptyMap()).length())
    }
}
