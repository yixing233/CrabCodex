package dev.codex.android

import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.core.app.ActivityScenario
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class BrowserModelIntegrationTest {
    @Test fun modelChosenToolsReachTheActualWebViewThroughPinnedCliAndMcp(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val runtime = EmbeddedRuntime(context)
        ActivityScenario.launch(MainActivity::class.java).use { activity ->
        if (!runtime.installed()) withContext(Dispatchers.IO) { runtime.install { } }
        assertTrue(runtime.installed())
        runtime.start()
        try {
            withTimeout(5000) { while (!RuntimeService.isRunning) delay(25) }
            var session: BrowserSession? = null
            activity.onActivity { session = BrowserRuntime.get(it) }
            val browser = session!!
            val tabId = browser.execute(json("action" to "tabs", "operation" to "new")).getString("active_id")
            BrowserFixture().use { fixture ->
                val failure = AtomicReference<Throwable?>()
                var phase = 0
                fun content(output: Any?, depth: Int = 0): JSONObject? {
                    if (depth > 8 || output == null) return null
                    if (output is JSONObject) {
                        if (output.has("snapshot_id") && output.has("elements")) return output
                        output.keys().forEach { key -> content(output.opt(key), depth + 1)?.let { return it } }
                    } else if (output is JSONArray) {
                        for (index in 0 until output.length()) content(output.opt(index), depth + 1)?.let { return it }
                    } else if (output is String) {
                        val raw = output.substringAfter("\nOutput:\n", output).trim()
                        if (raw.startsWith("{") || raw.startsWith("[")) {
                            try { content(JSONTokener(raw).nextValue(), depth + 1)?.let { return it } } catch (_: Exception) { }
                        }
                    }
                    return null
                }
                fun eventResponse(items: List<JSONObject>): String {
                    val response = json("id" to "resp_browser_$phase", "object" to "response", "status" to "completed", "output" to JSONArray(items),
                        "usage" to json("input_tokens" to 10, "output_tokens" to 5, "total_tokens" to 15))
                    val events = mutableListOf(json("type" to "response.created", "response" to JSONObject(response.toString()).put("status", "in_progress").put("output", JSONArray())))
                    items.forEachIndexed { index, item ->
                        events.add(json("type" to "response.output_item.added", "output_index" to index, "item" to item))
                        events.add(json("type" to "response.output_item.done", "output_index" to index, "item" to item))
                    }
                    events.add(json("type" to "response.completed", "response" to response))
                    return events.joinToString("") { "event: ${it.getString("type")}\ndata: $it\n\n" }
                }
                fixture.respondModel = { data ->
                    try {
                        val definitions = mutableListOf<Pair<JSONObject, String?>>()
                        val tools = data.optJSONArray("tools") ?: JSONArray()
                        for (index in 0 until tools.length()) {
                            val tool = tools.getJSONObject(index)
                            if (tool.optString("type") == "namespace") {
                                val children = tool.getJSONArray("tools")
                                for (child in 0 until children.length()) definitions.add(children.getJSONObject(child) to tool.getString("name"))
                            } else definitions.add(tool to null)
                        }
                        val input = data.getJSONArray("input")
                        val previous = (0 until input.length()).map { input.getJSONObject(it) }.lastOrNull { it.optString("type") == "function_call_output" }
                        val snapshot = content(previous?.opt("output"))
                        if (phase > 0) assertNotNull("No browser snapshot returned to the model: ${previous?.toString()?.take(1000)}", snapshot)
                        if (phase == 1) assertTrue(snapshot!!.getString("text").contains("Browser fixture"))
                        if (phase == 2) assertTrue(snapshot.toString().contains("AI 中文"))
                        if (phase == 3) {
                            assertTrue("Browser click result: $snapshot", snapshot!!.getString("text").contains("Hello AI 中文"))
                            phase++
                            eventResponse(listOf(json("id" to "browser_done", "type" to "message", "role" to "assistant", "status" to "completed",
                                "content" to JSONArray(listOf(json("type" to "output_text", "text" to "Browser AI verified", "annotations" to JSONArray()))))))
                        } else {
                            val name = listOf("browser_navigate", "browser_type", "browser_click")[phase]
                            val definition = definitions.firstOrNull { it.first.optString("name") == name }
                            assertNotNull("Model is missing $name", definition)
                            val args = json("tab_id" to tabId)
                            if (phase == 0) args.put("url", fixture.url)
                            else {
                                val label = if (phase == 1) "Name" else "Greet"
                                val elements = snapshot!!.getJSONArray("elements")
                                val element = (0 until elements.length()).map { elements.getJSONObject(it) }.first { it.getString("name") == label }
                                args.put("snapshot_id", snapshot.getString("snapshot_id")).put("ref", element.getString("ref"))
                                if (phase == 1) args.put("text", "AI 中文")
                            }
                            val call = json("type" to "function_call", "id" to "browser_call_$phase", "call_id" to "browser_call_$phase",
                                "name" to name, "arguments" to args.toString())
                            definition!!.second?.let { call.put("namespace", it) }
                            phase++
                            eventResponse(listOf(call))
                        }
                    } catch (error: Throwable) {
                        failure.set(error)
                        eventResponse(listOf(json("id" to "failed", "type" to "message", "role" to "assistant", "status" to "completed",
                            "content" to JSONArray(listOf(json("type" to "output_text", "text" to "Fixture failed", "annotations" to JSONArray()))))))
                    }
                }
                val process = withContext(Dispatchers.IO) {
                    runtime.process(listOf("/usr/local/bin/node", "/opt/codex-android/bridge.mjs", "/root/.codex-android-token", "0", "--bootstrap-stdin"))
                }
                val output = java.util.concurrent.LinkedBlockingQueue<String>()
                val diagnostic = StringBuffer()
                val readers = java.util.concurrent.Executors.newFixedThreadPool(2)
                readers.execute { try { process.inputStream.bufferedReader().useLines { lines -> lines.forEach(output::offer) } } catch (_: java.io.IOException) { } }
                readers.execute { try { process.errorStream.bufferedReader().useLines { lines -> lines.forEach { line ->
                    synchronized(diagnostic) { if (diagnostic.length < 16000) diagnostic.appendLine(line) }
                } } } catch (_: java.io.IOException) { } }
                try {
                    withContext(Dispatchers.IO) {
                        process.outputStream.bufferedWriter().use { writer ->
                            writer.write(json("id" to ("android_" + "d".repeat(24)), "baseUrl" to "${fixture.url}/v1", "model" to "browser-fixture-model", "apiKey" to "browser-fixture-key").toString())
                            writer.newLine()
                        }
                    }
                    val listening = withContext(Dispatchers.IO) { output.poll(20, TimeUnit.SECONDS) }
                    assertNotNull("Bridge did not start: $diagnostic", listening)
                    val port = Regex("127\\.0\\.0\\.1:(\\d+)").find(listening)!!.groupValues[1]
                    val client = OkHttpClient.Builder().readTimeout(25, TimeUnit.SECONDS).build()
                    suspend fun request(path: String, body: JSONObject? = null): JSONObject = withContext(Dispatchers.IO) {
                        val call = Request.Builder().url("http://127.0.0.1:$port$path").header("Authorization", "Bearer ${runtime.token}")
                        if (body != null) call.post(body.toString().toRequestBody("application/json".toMediaType()))
                        client.newCall(call.build()).execute().use { response ->
                            val value = JSONObject(response.body.string()); assertEquals(value.toString(), 200, response.code); value
                        }
                    }
                    val thread = request("/rpc", json("method" to "thread/start", "params" to json("cwd" to "/root", "model" to "browser-fixture-model",
                        "modelProvider" to ("android_" + "d".repeat(24)), "ephemeral" to true, "sandbox" to "danger-full-access", "approvalPolicy" to "untrusted"))).getJSONObject("result").getJSONObject("thread")
                    val turn = request("/rpc", json("method" to "turn/start", "params" to json("threadId" to thread.getString("id"),
                        "input" to JSONArray(listOf(json("type" to "text", "text" to "Use the built-in browser to open the fixture and greet AI 中文.")))))).getJSONObject("result").getJSONObject("turn")
                    var cursor = 0L
                    withTimeout(60000) {
                        var completed = false
                        while (!completed) {
                            failure.get()?.let { throw it }
                            val pending = request("/pending").getJSONArray("requests")
                            for (index in 0 until pending.length()) {
                                val entry = pending.getJSONObject(index)
                                val result = if (entry.getString("method") == "mcpServer/elicitation/request") json("action" to "accept", "content" to JSONObject(), "_meta" to JSONObject.NULL)
                                    else json("decision" to "accept")
                                request("/respond", json("id" to entry.get("id"), "result" to result))
                            }
                            val page = request("/events?after=$cursor"); cursor = page.getLong("cursor")
                            val events = page.getJSONArray("events")
                            for (index in 0 until events.length()) {
                                val message = events.getJSONObject(index).getJSONObject("message")
                                if (message.optString("method") == "turn/completed" && message.getJSONObject("params").getJSONObject("turn").getString("id") == turn.getString("id")) {
                                    assertEquals("completed", message.getJSONObject("params").getJSONObject("turn").getString("status")); completed = true
                                }
                            }
                            delay(25)
                        }
                    }
                    failure.get()?.let { throw it }
                    assertEquals(4, phase)
                    val final = browser.execute(json("action" to "snapshot", "tab_id" to tabId))
                    assertTrue(final.getString("text").contains("Hello AI 中文"))
                    request("/shutdown", JSONObject())
                } finally {
                    process.destroy()
                    withContext(Dispatchers.IO) { if (!process.waitFor(5, TimeUnit.SECONDS)) process.destroyForcibly() }
                    readers.shutdownNow()
                    browser.execute(json("action" to "tabs", "operation" to "close", "tab_id" to tabId))
                }
            }
        } finally { runtime.stop() }
        }
    }
}
