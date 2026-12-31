package dev.codex.android

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

internal data class TerminalState(
    val starting: Boolean = false,
    val running: Boolean = false,
    val cwd: String = "",
    val error: String? = null,
    val exitCode: Int? = null,
    val generation: Long = 0,
)

internal data class TerminalTab(val id: String, val number: Int, val session: TerminalSession)

internal object TerminalRuntime {
    private const val MAX_TABS = 8
    private val mutableTabs = MutableStateFlow<List<TerminalTab>>(emptyList())
    val tabs = mutableTabs.asStateFlow()
    private var nextNumber = 1

    /** Kept for callers that only need the first shell; the UI always addresses tabs by id. */
    val session: TerminalSession get() = open().session

    @Synchronized
    fun open(): TerminalTab {
        mutableTabs.value.firstOrNull()?.let { return it }
        return create()
    }

    @Synchronized
    fun create(): TerminalTab {
        check(mutableTabs.value.size < MAX_TABS) { "最多同时打开 8 个终端，请先关闭一个终端" }
        val tab = TerminalTab("terminal-${nextNumber}", nextNumber, TerminalSession())
        nextNumber += 1
        mutableTabs.value = mutableTabs.value + tab
        return tab
    }

    fun get(id: String): TerminalSession? = mutableTabs.value.firstOrNull { it.id == id }?.session

    fun canCreate(): Boolean = mutableTabs.value.size < MAX_TABS

    @Synchronized
    fun close(id: String) {
        val tab = mutableTabs.value.firstOrNull { it.id == id } ?: return
        mutableTabs.value = mutableTabs.value - tab
        tab.session.stop()
    }

    fun active(): Boolean = mutableTabs.value.any { it.session.state.value.running || it.session.state.value.starting }

    fun stopAll() = mutableTabs.value.forEach { it.session.stop() }
}

internal class TerminalSession(
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
) {
    private val lock = Any()
    private val mutable = MutableStateFlow(TerminalState())
    val state = mutable.asStateFlow()
    private val screenListeners = LinkedHashSet<() -> Unit>()
    @Volatile private var frames = 0L
    val frameCount: Long get() = frames
    val emulation = com.termux.terminal.TerminalSession(object : com.termux.terminal.TerminalSession.Transport {
        override fun input(text: String) = writeInput(text)
        override fun resize(columns: Int, rows: Int) = this@TerminalSession.resize(columns, rows)
    }, lock)
    private var generation = 0L
    private var process: Process? = null
    private var input: Channel<JSONObject>? = null
    private var columns = 80
    private var rows = 24

    fun start(cwd: String, onClosed: (() -> Unit)? = null, launcher: (String) -> Process) {
        val revision = synchronized(lock) {
            if (mutable.value.running || mutable.value.starting) return
            generation += 1
            mutable.value = TerminalState(starting = true, cwd = cwd, generation = generation)
            generation
        }
        scope.launch {
            var running: Process? = null
            val outgoing = Channel<JSONObject>(Channel.UNLIMITED)
            try {
                withContext(mainDispatcher) {
                    val listeners = synchronized(lock) {
                        if (generation == revision) {
                            emulation.reset()
                            screenListeners.toList()
                        } else emptyList()
                    }
                    listeners.forEach { it() }
                }
                running = launcher(cwd)
                synchronized(lock) {
                    if (generation != revision) { running.destroy(); return@launch }
                    process = running
                    input = outgoing
                }
                val active = running
                launch {
                    try {
                        for (event in outgoing) synchronized(active.outputStream) {
                            active.outputStream.write((event.toString() + "\n").toByteArray(Charsets.UTF_8))
                            active.outputStream.flush()
                        }
                    } catch (error: IOException) {
                        synchronized(lock) {
                            if (generation == revision) mutable.update { it.copy(error = error.message ?: "终端输入失败") }
                        }
                    }
                }
                launch {
                    try {
                        active.errorStream.bufferedReader().use { reader ->
                            val chunk = CharArray(2048)
                            while (true) {
                                val count = reader.read(chunk)
                                if (count < 0) break
                                withContext(mainDispatcher) { append(revision, String(chunk, 0, count)) }
                            }
                        }
                    } catch (_: IOException) { }
                }
                active.inputStream.bufferedReader().use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        val event = JSONObject(line)
                        withContext(mainDispatcher) {
                            val listeners = synchronized(lock) {
                                if (generation == revision) when (event.optString("type")) {
                                    "ready" -> {
                                        mutable.update { it.copy(starting = false, running = true, cwd = event.optString("cwd", cwd)) }
                                        resize(columns, rows)
                                        emptyList()
                                    }
                                    "output" -> appendLocked(revision, event.optString("data"))
                                    "exit" -> {
                                        mutable.update { it.copy(starting = false, running = false, exitCode = event.optInt("code")) }
                                        emptyList()
                                    }
                                    "error" -> {
                                        mutable.update { it.copy(starting = false, running = false, error = event.optString("message")) }
                                        emptyList()
                                    }
                                    else -> emptyList()
                                } else emptyList()
                            }
                            listeners.forEach { it() }
                        }
                    }
                }
                val code = active.waitFor()
                synchronized(lock) {
                    if (generation == revision) {
                        process = null
                        input = null
                        mutable.update { it.copy(starting = false, running = false, exitCode = it.exitCode ?: code) }
                    }
                }
            } catch (error: Exception) {
                synchronized(lock) {
                    if (generation == revision) {
                        process = null
                        input = null
                        mutable.update { it.copy(starting = false, running = false, error = error.message ?: "终端启动失败") }
                    }
                }
            } finally { outgoing.cancel(); running?.destroy(); onClosed?.invoke() }
        }
    }

    fun addScreenListener(listener: () -> Unit): () -> Unit {
        synchronized(lock) { screenListeners.add(listener) }
        return { synchronized(lock) { screenListeners.remove(listener) } }
    }

    fun captureOutput(): String = synchronized(lock) {
        val emulator = emulation.emulator
        val screen = emulator.screen
        screen.getSelectedText(0, -minOf(256, screen.activeTranscriptRows), emulator.mColumns, emulator.mRows)
            .trimEnd()
            .takeLast(128 * 1024)
    }

    private fun append(revision: Long, text: String) {
        val listeners = synchronized(lock) { appendLocked(revision, text) }
        listeners.forEach { it() }
    }

    private fun appendLocked(revision: Long, text: String): List<() -> Unit> {
        if (generation != revision) return emptyList()
        emulation.append(text)
        frames += 1
        return screenListeners.toList()
    }

    fun interrupt() = writeInput("\u0003")
    fun endInput() = writeInput("\u0004")
    fun writeInput(text: String) = send(JSONObject().put("type", "input").put("data", text))
    fun resize(columns: Int, rows: Int) = synchronized(lock) {
        this.columns = columns.coerceIn(4, 500)
        this.rows = rows.coerceIn(4, 500)
        send(JSONObject().put("type", "resize").put("columns", this.columns).put("rows", this.rows))
    }
    private fun send(event: JSONObject) {
        synchronized(lock) {
            if (mutable.value.running) input?.trySend(event)
        }
    }
    fun fail(message: String) { mutable.update { it.copy(starting = false, error = message) } }
    fun stop() {
        val active = synchronized(lock) {
            generation += 1
            val previous = process
            process = null
            input?.cancel()
            input = null
            mutable.update { it.copy(starting = false, running = false, generation = generation) }
            previous
        } ?: return
        scope.launch {
            try {
                synchronized(active.outputStream) {
                    active.outputStream.write("{\"type\":\"close\"}\n".toByteArray())
                    active.outputStream.flush()
                }
                if (!active.waitFor(3, TimeUnit.SECONDS)) active.destroy()
                if (!active.waitFor(1, TimeUnit.SECONDS)) active.destroyForcibly()
            } catch (_: Exception) { active.destroy() }
        }
    }
}
