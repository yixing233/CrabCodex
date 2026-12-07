package dev.codex.android

import org.json.JSONArray
import org.json.JSONObject

fun json(vararg pairs: Pair<String, Any?>) = JSONObject().apply {
    pairs.forEach { (key, value) -> if (value != null) put(key, value) }
}
fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }
fun JSONObject.string(key: String, default: String = ""): String =
    if (isNull(key)) default else optString(key, default)

data class FileChange(val path: String, val diff: String, val kind: String = "update", val movedTo: String = "")
data class ToolDetail(val label: String, val content: String, val language: String = "")
data class PlanStep(val text: String, val status: String)
data class ChatItem(val id: String, val kind: String, val title: String, val text: String, val status: String = "",
    val changes: List<FileChange> = emptyList(), val cwd: String = "", val exitCode: Int? = null,
    val durationMs: Long? = null, val details: List<ToolDetail> = emptyList(), val progress: String = "",
    val summaryParts: List<String> = emptyList(), val reasoningParts: List<String> = emptyList(),
    val steps: List<PlanStep> = emptyList(), val terminalInputs: List<String> = emptyList())
data class ChatThread(val id: String, val title: String, val cwd: String)
data class ServerRequest(val id: Any, val method: String, val params: JSONObject)
data class DeviceLogin(val id: String, val url: String, val code: String)

object Protocol {
    private fun strings(array: JSONArray?): List<String> = array?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
    private fun pretty(value: Any?): String = when (value) {
        null, JSONObject.NULL -> ""
        is JSONObject -> value.toString(2)
        is JSONArray -> value.toString(2)
        else -> value.toString()
    }
    private fun contentBlocks(array: JSONArray?): String = array?.objects()?.joinToString("\n\n") {
        when (it.string("type")) {
            "text", "inputText" -> it.string("text")
            "image", "inputImage" -> "[图片]"
            "audio", "inputAudio" -> "[音频]"
            "resource" -> it.optJSONObject("resource")?.let { r -> listOf(r.string("uri"), r.string("text")).filter(String::isNotBlank).joinToString("\n") }.orEmpty()
            "resource_link" -> listOf(it.string("name"), it.string("uri")).filter(String::isNotBlank).joinToString("\n")
            else -> "[${it.string("type", "内容")}]"
        }
    }.orEmpty()
    private fun fileChanges(array: JSONArray?): List<FileChange> = array?.objects()?.map {
        val kind = it.optJSONObject("kind")
        FileChange(it.string("path"), it.string("diff"), kind?.string("type", "update") ?: "update", kind?.string("move_path").orEmpty())
    }.orEmpty()
    private fun changesText(changes: List<FileChange>) = changes.joinToString("\n\n") { it.path + "\n" + it.diff }

    fun item(value: JSONObject): ChatItem {
        val kind = value.string("type")
        val title = when (kind) {
            "userMessage" -> "你"
            "agentMessage" -> "Codex"
            "commandExecution" -> value.string("command", "终端")
            "fileChange" -> "文件变更"
            "plan" -> "计划"
            "reasoning" -> "思考摘要"
            "mcpToolCall" -> listOf(value.string("server"), value.string("tool")).filter(String::isNotBlank).joinToString(" · ")
            "dynamicToolCall" -> listOf(value.string("namespace"), value.string("tool")).filter(String::isNotBlank).joinToString(" · ")
            "functionCallOutput" -> value.string("name", "工具结果")
            "webSearch" -> "搜索 · ${value.string("query")}".trimEnd()
            "collabAgentToolCall" -> "子代理 · ${value.string("tool")}".trimEnd()
            else -> kind
        }
        val text = when (kind) {
            "userMessage" -> value.optJSONArray("content")?.objects()?.mapNotNull {
                it.string("text").takeIf(String::isNotBlank)
            }?.joinToString("\n").orEmpty()
            "commandExecution" -> value.string("aggregatedOutput")
            "fileChange" -> value.optJSONArray("changes")?.objects()?.joinToString("\n\n") {
                it.string("path") + "\n" + it.string("diff")
            }.orEmpty()
            "reasoning" -> strings(value.optJSONArray("summary")).joinToString("\n\n").ifBlank { strings(value.optJSONArray("content")).joinToString("\n\n") }
            "agentMessage", "plan" -> value.string("text")
            "mcpToolCall", "dynamicToolCall", "functionCallOutput" -> ""
            else -> value.string("tool", value.string("query", value.string("text")))
        }
        val details = buildList {
            fun addDetail(label: String, content: String, language: String = "") { if (content.isNotBlank()) add(ToolDetail(label, content, language)) }
            if (kind in setOf("mcpToolCall", "dynamicToolCall")) {
                addDetail("参数", pretty(value.opt("arguments")), "json")
                val result = value.optJSONObject("result")
                addDetail("结果", contentBlocks(result?.optJSONArray("content") ?: value.optJSONArray("contentItems")))
                addDetail("结构化结果", pretty(result?.opt("structuredContent")), "json")
                addDetail("错误", value.optJSONObject("error")?.string("message").orEmpty())
            }
            if (kind == "functionCallOutput") addDetail("结果", if (value.opt("output") is JSONArray) contentBlocks(value.optJSONArray("output")) else value.string("output"))
            if (kind == "webSearch") addDetail("搜索结果", pretty(value.opt("results")), "json")
            if (kind == "collabAgentToolCall") {
                addDetail("任务", value.string("prompt"))
                addDetail("代理状态", pretty(value.opt("agentsStates")), "json")
            }
        }
        val status = if (kind == "dynamicToolCall" && value.has("success") && !value.isNull("success") && !value.optBoolean("success")) "failed" else value.string("status")
        return ChatItem(value.string("id"), kind, title, text, status, fileChanges(value.optJSONArray("changes")),
            cwd = value.string("cwd"), exitCode = if (value.isNull("exitCode")) null else value.optInt("exitCode"),
            durationMs = if (value.isNull("durationMs")) null else value.optLong("durationMs"), details = details,
            summaryParts = if (kind == "reasoning") strings(value.optJSONArray("summary")) else emptyList(),
            reasoningParts = if (kind == "reasoning") strings(value.optJSONArray("content")) else emptyList())
    }

    fun upsert(items: List<ChatItem>, item: ChatItem): List<ChatItem> {
        val index = items.indexOfFirst { it.id == item.id }
        return if (index < 0) items + item else items.toMutableList().apply { set(index, item) }
    }

    fun delta(items: List<ChatItem>, id: String, kind: String, text: String): List<ChatItem> {
        val existing = items.find { it.id == id } ?: ChatItem(id, kind, when (kind) {
            "agentMessage" -> "Codex"; "reasoning" -> "思考摘要"; "plan" -> "计划"; else -> "终端"
        }, "")
        return upsert(items, existing.copy(text = existing.text + text, status = "inProgress"))
    }

    /** Shared reducer for live CLI events. Completed items replace deltas rather than duplicating them. */
    fun event(items: List<ChatItem>, method: String, p: JSONObject): List<ChatItem>? {
        val id = p.string("itemId")
        fun existing(kind: String, title: String) = items.find { it.id == id } ?: ChatItem(id, kind, title, "", "inProgress")
        return when (method) {
            "item/started", "item/completed" -> {
                val raw = p.optJSONObject("item") ?: return items
                var parsed = item(raw)
                if (parsed.status.isBlank()) parsed = parsed.copy(status = if (method == "item/started") "inProgress" else "completed")
                val previous = items.find { it.id == parsed.id }
                upsert(items, parsed.copy(progress = previous?.progress.orEmpty(), terminalInputs = previous?.terminalInputs.orEmpty()))
            }
            "item/agentMessage/delta", "item/plan/delta", "item/commandExecution/outputDelta" -> delta(items, id,
                when (method) { "item/agentMessage/delta" -> "agentMessage"; "item/plan/delta" -> "plan"; else -> "commandExecution" }, p.string("delta"))
            "item/reasoning/summaryTextDelta", "item/reasoning/summaryPartAdded", "item/reasoning/textDelta" -> {
                val old = existing("reasoning", "思考摘要")
                val summary = method != "item/reasoning/textDelta"
                val index = p.optInt(if (summary) "summaryIndex" else "contentIndex", 0)
                if (index !in 0..1024) return items
                val parts = (if (summary) old.summaryParts else old.reasoningParts).toMutableList()
                while (parts.size <= index) parts.add("")
                parts[index] += p.string("delta")
                val summaries = if (summary) parts.toList() else old.summaryParts
                val content = if (summary) old.reasoningParts else parts.toList()
                upsert(items, old.copy(summaryParts = summaries, reasoningParts = content,
                    text = summaries.joinToString("\n\n").ifBlank { content.joinToString("\n\n") }, status = "inProgress"))
            }
            "item/mcpToolCall/progress", "item/fileChange/outputDelta" -> {
                val file = method.contains("fileChange")
                val old = existing(if (file) "fileChange" else "mcpToolCall", if (file) "文件变更" else "工具调用")
                upsert(items, old.copy(progress = old.progress + (if (file) p.string("delta") else p.string("message") + "\n")))
            }
            "item/fileChange/patchUpdated" -> {
                val old = existing("fileChange", "文件变更")
                val changes = fileChanges(p.optJSONArray("changes"))
                upsert(items, old.copy(changes = changes, text = changesText(changes)))
            }
            "item/commandExecution/terminalInteraction" -> {
                val old = existing("commandExecution", "终端")
                upsert(items, old.copy(terminalInputs = old.terminalInputs + p.string("stdin")))
            }
            "turn/plan/updated" -> {
                val steps = p.optJSONArray("plan")?.objects()?.map { PlanStep(it.string("step"), it.string("status")) }.orEmpty()
                upsert(items, ChatItem("turn-plan-${p.string("turnId")}", "taskPlan", "任务计划", p.string("explanation"),
                    if (steps.isNotEmpty() && steps.all { it.status == "completed" }) "completed" else "inProgress", steps = steps))
            }
            else -> null
        }
    }

    fun history(thread: JSONObject): List<ChatItem> = thread.optJSONArray("turns")?.objects()?.flatMap { turn ->
        turn.optJSONArray("items")?.objects()?.map { raw ->
            val parsed = item(raw)
            if (parsed.status.isBlank()) parsed.copy(status = turn.string("status")) else parsed
        }.orEmpty()
    }.orEmpty()

    fun activeTurn(thread: JSONObject): String? = thread.optJSONArray("turns")?.objects()
        ?.lastOrNull { it.string("status") == "inProgress" }?.string("id")
}
