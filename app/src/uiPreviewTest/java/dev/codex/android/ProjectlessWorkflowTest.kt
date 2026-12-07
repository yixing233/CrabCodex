package dev.codex.android

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicLong
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Drives the production ViewModel/HTTP client against a loopback fixture, with real private files. */
class ProjectlessWorkflowTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private fun main(block: () -> Unit) = instrumentation.runOnMainSync(block)
    private fun awaitState(vm: CodexViewModel, predicate: (CodexState) -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 8_000
        while (!predicate(vm.state.value) && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(20)
        assertTrue("State: ${vm.state.value}", predicate(vm.state.value))
    }

    @Test fun createsResumesAndRetriesWithTheCorrectWorkingDirectory() {
        val context = instrumentation.targetContext
        check(context.packageName == "dev.codex.android.preview")
        resetProviderFixtures(context)
        val runtime = EmbeddedRuntime(context)
        runtime.save("consent", "yes")
        val owner = object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
        lateinit var vm: CodexViewModel
        val rootName = "workflow-${System.nanoTime()}"
        val firstRoot = File(runtime.home, rootName)
        val nextRoot = File(runtime.home, "$rootName-next")
        val project = LocalProject("fixture-project", "/root/projects/fixture-project")
        val projectFile = File(runtime.home, "projects/fixture-project")
        check(projectFile.mkdirs() || projectFile.isDirectory)
        try {
            WorkspaceServer(ProviderStore(context).revision()).use { server ->
                main { vm = ViewModelProvider(owner, ViewModelProvider.AndroidViewModelFactory(context.applicationContext as Application))[CodexViewModel::class.java] }
                main { vm.connect(start = false) }
                awaitState(vm) { it.connected && !it.connecting }
                main { vm.draft("first chat"); vm.send() }
                assertTrue(vm.state.value.directoryDialogOpen)
                assertFalse(firstRoot.exists())
                assertTrue(server.starts.isEmpty())

                main { vm.saveProjectlessDirectory("~/$rootName") }
                awaitState(vm) { !it.busy && !it.directoryDialogOpen }
                assertTrue(firstRoot.isDirectory)
                main { vm.send() }
                awaitState(vm) { !it.busy && it.error != null }
                val firstCwd = vm.state.value.cwd
                assertTrue(firstCwd.startsWith("/root/$rootName/chat-"))
                assertNull(vm.state.value.threadId)
                assertEquals(1, firstRoot.listFiles()!!.size)
                main { vm.send() }
                awaitState(vm) { !it.busy && it.threadId != null && it.activeTurn == null && it.draft.isEmpty() }
                val firstId = vm.state.value.threadId!!
                assertEquals(listOf(firstCwd, firstCwd), server.starts.toList())
                assertEquals(firstCwd, server.turns.last())
                assertEquals(1, firstRoot.listFiles()!!.size)

                main { vm.draft("follow up"); vm.send() }
                awaitState(vm) { !it.busy && it.activeTurn == null && it.draft.isEmpty() }
                assertEquals(firstCwd, server.turns.last())
                assertEquals(2, server.starts.size)
                main { vm.newThread(); vm.draft("second chat"); vm.send() }
                awaitState(vm) { !it.busy && it.threadId != null && it.activeTurn == null && it.draft.isEmpty() }
                assertNotEquals(firstCwd, vm.state.value.cwd)
                assertEquals(2, firstRoot.listFiles()!!.size)

                main { vm.saveProjectlessDirectory("~/$rootName-next") }
                awaitState(vm) { !it.busy && it.projectless.directory.endsWith("-next") }
                main { vm.newThread(); vm.draft("third chat"); vm.send() }
                awaitState(vm) { !it.busy && it.threadId != null && it.activeTurn == null && it.draft.isEmpty() }
                assertTrue(vm.state.value.cwd.startsWith("/root/$rootName-next/"))
                assertEquals(1, nextRoot.listFiles()!!.size)
                main { vm.select(firstId) }
                awaitState(vm) { !it.busy && it.threadId == firstId }
                assertEquals(firstCwd, vm.state.value.cwd)
                assertEquals(firstCwd, runtime.get("cwd"))
                assertTrue(vm.state.value.isProjectless)
                assertEquals(vm.state.value.projectless, ProjectlessSettings.decode(runtime.get("projectlessSettings")))
                main { vm.draft("resume old folder"); vm.send() }
                awaitState(vm) { !it.busy && it.activeTurn == null && it.draft.isEmpty() }
                assertEquals(firstCwd, server.turns.last())

                main { vm.openProject(project); vm.draft("project task"); vm.send() }
                awaitState(vm) { !it.busy && it.threadId != null && it.activeTurn == null && it.draft.isEmpty() }
                assertFalse(vm.state.value.isProjectless)
                assertEquals(project.cwd, server.turns.last())
                assertEquals(2, firstRoot.listFiles()!!.size)
                assertEquals(1, nextRoot.listFiles()!!.size)
                val groups = SidebarThreads.group(vm.state.value.projects, vm.state.value.threads,
                    vm.state.value.cwd, vm.state.value.projectless)
                assertEquals(3, groups.recent.size)
                assertEquals(1, groups.byProject[project.cwd]!!.size)
                main { vm.newThread() }
                assertEquals("", vm.state.value.cwd)
                assertEquals("无项目会话", vm.state.value.workspaceName)
                main { owner.viewModelStore.clear() }
                main { vm = ViewModelProvider(owner, ViewModelProvider.AndroidViewModelFactory(context.applicationContext as Application))[CodexViewModel::class.java] }
                assertNull(vm.state.value.threadId)
                assertEquals("", vm.state.value.cwd)
                assertTrue(vm.state.value.projectless.contains(firstCwd))
            }
        } finally {
            main { owner.viewModelStore.clear() }
            // These are dedicated test roots, never user-selected directories.
            firstRoot.deleteRecursively()
            nextRoot.deleteRecursively()
            projectFile.delete()
            resetProviderFixtures(context)
        }
    }
}

internal class WorkspaceServer(private val revision: String, private val failFirstStart: Boolean = true) : AutoCloseable {
    val starts = ConcurrentLinkedQueue<String>()
    val turns = ConcurrentLinkedQueue<String>()
    private val workers = Executors.newCachedThreadPool()
    private val socket = ServerSocket(43127, 10, InetAddress.getByName("127.0.0.1"))
    private val events = ConcurrentLinkedQueue<JSONObject>()
    private val cursor = AtomicLong()
    private val threads = linkedMapOf<String, JSONObject>()

    init {
        workers.execute {
            while (!socket.isClosed) {
                val connection = try { socket.accept() } catch (_: Exception) { break }
                val handleConnection = Runnable {
                    try {
                    connection.use {
                        it.soTimeout = 5_000
                        val reader = it.getInputStream().bufferedReader()
                        val path = (reader.readLine() ?: return@use).split(' ')[1]
                        var length = 0
                        while (true) {
                            val line = reader.readLine() ?: return@use
                            if (line.isEmpty()) break
                            if (line.startsWith("Content-Length:", true)) length = line.substringAfter(':').trim().toInt()
                        }
                        val buffer = CharArray(length)
                        var offset = 0
                        while (offset < length) {
                            val count = reader.read(buffer, offset, length - offset)
                            if (count < 0) return@use
                            offset += count
                        }
                        val request = if (length > 0) JSONObject(String(buffer)) else JSONObject()
                        val response = try { route(path, request) } catch (_: IllegalStateException) { null }
                        val bytes = (response ?: json("error" to json("message" to "fixture start failed"))).toString().toByteArray()
                        val status = if (response == null) "500 Error" else "200 OK"
                        it.getOutputStream().apply {
                            write("HTTP/1.1 $status\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                            write(bytes); flush()
                        }
                    }
                    } catch (_: java.io.IOException) {
                        // Restoring a thread cancels the outstanding event poll and closes its socket.
                    }
                }
                try {
                    workers.execute(handleConnection)
                } catch (e: RejectedExecutionException) {
                    // close() may shut down workers just after accept() returns a connection.
                    connection.close()
                    if (!workers.isShutdown) throw e
                    break
                }
            }
        }
    }

    private fun route(path: String, request: JSONObject): JSONObject {
        if (path == "/health") return json("ready" to true, "session" to "workspace-fixture", "providerRevision" to revision, "cursor" to cursor.get())
        if (path == "/pending") return json("requests" to JSONArray())
        if (path.startsWith("/events")) {
            SystemClock.sleep(80)
            // Like the production bridge, retain events for cancelled polls and replay by cursor.
            val after = path.substringAfter("after=", "0").toLong()
            val batch = JSONArray(events.filter { it.getLong("seq") > after })
            return json("session" to "workspace-fixture", "events" to batch, "cursor" to cursor.get())
        }
        val params = request.optJSONObject("params") ?: JSONObject()
        val result = synchronized(threads) {
            when (request.string("method")) {
                "account/read" -> json("account" to json("type" to "apiKey"))
                "model/list" -> json("data" to JSONArray().put(json("id" to "fixture-model", "isDefault" to true)))
                "thread/list" -> json("data" to JSONArray(threads.values.toList()))
                "thread/start" -> {
                    starts.add(params.string("cwd"))
                    check(!failFirstStart || starts.size > 1)
                    val id = "thread-${threads.size + 1}"
                    val thread = json("id" to id, "cwd" to params.string("cwd"), "name" to id, "turns" to JSONArray())
                    threads[id] = thread
                    json("thread" to thread)
                }
                "thread/resume" -> json("thread" to threads.getValue(params.string("threadId")))
                "turn/start" -> {
                    turns.add(params.string("cwd"))
                    val turn = json("id" to "turn-${turns.size}", "status" to "completed")
                    events.add(json("seq" to cursor.incrementAndGet(), "message" to json("method" to "turn/completed",
                        "params" to json("threadId" to params.string("threadId"), "turn" to turn))))
                    json("turn" to turn)
                }
                else -> JSONObject()
            }
        }
        return json("result" to result, "cursor" to cursor.get())
    }

    override fun close() { socket.close(); workers.shutdownNow() }
}
