package dev.codex.android

import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class TerminalRuntimeTest {
    @Test fun interactiveShellKeepsDirectoryReadsInputInterruptsAndRestarts() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val runtime = EmbeddedRuntime(context)
        assertTrue("The installed runtime must be ready", runtime.installed())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val session = TerminalSession(scope)
        val directory = File(runtime.home, "terminal-test-${System.nanoTime()}")
        check(directory.mkdirs())
        val cwd = "/root/${directory.name}"
        var process: Process? = null
        fun start() = session.start(EmbeddedRuntime.HOME) { initial ->
            runtime.process(listOf("/usr/bin/python3", "-u", "/opt/crabcodex/terminal.py", initial)).also { process = it }
        }
        suspend fun await(label: String = "shell output", predicate: (TerminalState, String) -> Boolean) {
            try {
                withTimeout(20000) {
                    while (!predicate(session.state.value, session.captureOutput())) {
                        check(session.state.value.error == null) { session.state.value.toString() }
                        delay(50)
                    }
                }
            } catch (error: Exception) {
                throw AssertionError("Awaiting $label: ${session.state.value}; output=${session.captureOutput().takeLast(3000)}", error)
            }
        }
        fun submit(command: String) { session.writeInput("$command\r") }
        ActivityScenario.launch(MainActivity::class.java).use {
            try {
                start()
                await("first prompt") { state, output -> state.running && output.contains("$") }
                InstrumentationRegistry.getInstrumentation().runOnMainSync { session.emulation.updateSize(64, 20, 8, 16) }
                submit("cd '$cwd'; export TERMINAL_TEST_VAR=retained")
                submit("pwd; printf '%s\\n' \"\$TERMINAL_TEST_VAR\"; printf 'terminal-%s\\n' 'stream-ok'")
                await("directory and variable") { _, output -> output.contains("\n$cwd\n") && output.contains("\nretained\n") && output.contains("terminal-stream-ok") }
                submit("read -r answer; printf 'input:%s\\n' \"\$answer\"")
                delay(500)
                submit("中文回复")
                await("read response") { _, output -> output.contains("input:中文回复") }
                // Readline sees individual keystrokes: Tab completes a real path.
                submit("touch '$cwd/completion-file'; printf 'setup-%s\\n' 'ok'")
                await("completion setup") { _, output -> output.contains("setup-ok") }
                session.writeInput("cat complet")
                session.writeInput("\t")
                await("Tab completion") { _, output -> output.contains("cat completion-file") }
                val beforeCancel = session.frameCount
                session.writeInput("\u0003")
                await("prompt after Ctrl+C") { _, output -> session.frameCount > beforeCancel && output.endsWith("$") }
                submit("printf 'history-%s\\n' 'ok'")
                await("history setup") { _, output -> output.contains("\nhistory-ok") && output.endsWith("$") }
                session.writeInput("\u001b[A")
                delay(150)
                session.writeInput("\r")
                await("Up history") { _, output -> output.split("\nhistory-ok").size >= 3 && output.endsWith("$") }
                // Move the cursor inside a command before executing it.
                session.writeInput("echo cursor-X")
                session.writeInput("\u001b[D\u007fY\r")
                await("cursor edit") { _, output -> output.contains("\ncursorYX") }
                submit("printf 'term:%s\\n' \"\$TERM\"")
                await { _, output -> output.contains("term:xterm-256color") }
                // Send editor mode changes as separate key presses; Esc has a
                // timeout to distinguish it from the start of a function key.
                submit("/bin/busybox vi '$cwd/editor.txt'")
                await("vi opens") { _, output -> output.contains("editor.txt") && !output.endsWith("$") }
                delay(500)
                session.writeInput("i")
                delay(150)
                session.writeInput("terminal-editor")
                await("vi inserts text") { _, output -> output.contains("terminal-editor") }
                session.writeInput("\u001b")
                delay(250)
                session.writeInput(":wq\r")
                await("vi saves file") { _, _ -> File(directory, "editor.txt").exists() }
                assertEquals("terminal-editor\n", File(directory, "editor.txt").readText())
                await("prompt after vi") { _, output -> output.endsWith("$") }
                submit("sleep 30")
                delay(500)
                session.interrupt()
                delay(500)
                submit("printf 'interrupt-%s\\n' 'ok'")
                await { _, output -> output.contains("interrupt-ok") }
                session.endInput()
                await { state, _ -> !state.running && state.exitCode != null }
                val first = session.state.value.generation
                withTimeout(10000) { while (process?.isAlive == true) delay(50) }
                start()
                await { state, _ -> state.running && state.generation > first }
                submit("printf 'restart-%s\\n' 'ok'")
                await { _, output -> output.contains("restart-ok") }
                session.stop()
                withTimeout(10000) { while (process?.isAlive == true) delay(50) }
                assertFalse(session.state.value.running)
            } finally {
                session.stop()
                withTimeout(10000) { while (process?.isAlive == true) delay(50) }
                scope.cancel()
                check(directory.canonicalPath.startsWith(runtime.home.canonicalPath + File.separator))
                directory.deleteRecursively()
            }
        }
    }
}
