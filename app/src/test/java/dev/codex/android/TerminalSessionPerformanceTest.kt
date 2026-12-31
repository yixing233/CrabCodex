package dev.codex.android

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.CoroutineContext

class TerminalSessionPerformanceTest {
    @Test fun terminalStateExposesLifecycleFieldsOnly() {
        val fields = TerminalState::class.java.declaredFields.map { it.name }.toSet()
        assertFalse("TerminalState must not contain eager output snapshots", "output" in fields)
        assertFalse("TerminalState must not contain per-chunk frame counters", "frame" in fields)
        assertTrue(setOf("starting", "running", "cwd", "error", "exitCode", "generation").all { it in fields })
    }

    @Test fun redrawCoalescerBatchesMultipleAppendsIntoSingleFrameAndCancelsOnDispose() {
        val pending = ArrayDeque<java.lang.Runnable>()
        var scheduledCount = 0
        var cancelledCount = 0
        var redrawCount = 0
        val coalescer = TerminalScreenRedrawCoalescer(
            schedule = { runnable ->
                scheduledCount += 1
                pending.addLast(runnable)
            },
            cancel = { runnable ->
                if (pending.remove(runnable)) cancelledCount += 1
            },
            onRedraw = { redrawCount += 1 },
        )

        repeat(50) { coalescer.requestRedraw() }
        assertEquals("50 appends in one vsync must schedule only one callback", 1, scheduledCount)
        assertEquals(1, pending.size)
        assertEquals(0, redrawCount)

        pending.removeFirst().run()
        assertEquals(1, redrawCount)

        repeat(10) { coalescer.requestRedraw() }
        assertEquals(2, scheduledCount)
        coalescer.cancelPending()
        assertEquals(1, cancelledCount)
        assertTrue("Cancelling pending redraw must leave no queued callbacks", pending.isEmpty())
        assertEquals(1, redrawCount)
    }

    @Test fun streamingOutputEmitsZeroStateUpdatesAndCapturesTranscriptOnDemand() = runBlocking {
        val executor = Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "test-main") }
        val countingMain = CountingDispatcher(executor.asCoroutineDispatcher())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val session = TerminalSession(scope = scope, mainDispatcher = countingMain)
        val stateEmissionsDuringBurst = AtomicInteger(0)
        val listenerCalls = AtomicInteger(0)
        val listenerThread = AtomicReference<String?>(null)
        val removeListener = session.addScreenListener {
            listenerCalls.incrementAndGet()
            listenerThread.set(Thread.currentThread().name)
        }
        val stateCollector = launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
            var seenRunning = false
            session.state.collect { state ->
                if (state.running) {
                    if (seenRunning) stateEmissionsDuringBurst.incrementAndGet()
                    seenRunning = true
                }
            }
        }
        try {
            val frames = buildString {
                append(JSONObject().put("type", "ready").put("cwd", "/tmp").toString()).append('\n')
                for (i in 1..100) {
                    append(JSONObject().put("type", "output").put("data", "line-$i\r\n").toString()).append('\n')
                }
                append(JSONObject().put("type", "exit").put("code", 0).toString()).append('\n')
            }
            session.start("/tmp") { FakeProcess(frames) }
            withTimeout(10_000) {
                while (session.state.value.exitCode == null) delay(10)
            }
            assertEquals("Streaming output must not emit TerminalState updates", 0, stateEmissionsDuringBurst.get())
            assertEquals(100L, session.frameCount)
            assertTrue("Screen listener must be notified for output chunks", listenerCalls.get() >= 100)
            assertTrue("Screen listener must run on main dispatcher thread, got ${listenerThread.get()}", listenerThread.get()?.startsWith("test-main") == true)
            val transcript = session.captureOutput()
            assertTrue("captureOutput() must return streamed text on demand", transcript.contains("line-100"))
            assertTrue("captureOutput() must stay within 128 KB", transcript.length <= 128 * 1024)
        } finally {
            removeListener()
            stateCollector.cancel()
            session.stop()
            scope.cancel()
            executor.shutdownNow()
        }
    }

    @Test fun captureOutputIsSerializedWithConcurrentUiResize() {
        val session = TerminalSession()
        val seed = buildString {
            for (i in 1..300) append("seed-line-$i 0123456789abcdefghijklmnopqrstuvwxyz\r\n")
        }
        session.emulation.append(seed)

        val startLatch = CountDownLatch(1)
        val failure = AtomicReference<Throwable?>(null)
        val sizes = listOf(20 to 6, 80 to 24, 120 to 40, 32 to 10, 64 to 18)

        val resizer = Thread({
            try {
                startLatch.await(5, TimeUnit.SECONDS)
                repeat(400) { i ->
                    val (cols, rows) = sizes[i % sizes.size]
                    session.emulation.updateSize(cols, rows, 8, 16)
                    if (i % 10 == 0) {
                        session.emulation.append("burst-$i\r\n")
                    }
                }
            } catch (error: Throwable) {
                failure.compareAndSet(null, error)
            }
        }, "test-ui-resizer")

        val reader = Thread({
            try {
                startLatch.await(5, TimeUnit.SECONDS)
                repeat(400) {
                    val output = session.captureOutput()
                    assertTrue("captureOutput() must remain bounded", output.length <= 128 * 1024)
                }
            } catch (error: Throwable) {
                failure.compareAndSet(null, error)
            }
        }, "test-capture-reader")

        resizer.start()
        reader.start()
        startLatch.countDown()
        resizer.join(10_000)
        reader.join(10_000)

        assertFalse("Resizer thread did not finish in time", resizer.isAlive)
        assertFalse("Reader thread did not finish in time", reader.isAlive)
        failure.get()?.let { throw AssertionError("Concurrent captureOutput() and updateSize() raced", it) }
        val finalSnapshot = session.captureOutput()
        assertTrue("Expected latest burst line in snapshot", finalSnapshot.contains("burst-390"))
    }

    @Test fun burstOutputBenchmarkReducesDispatchesAndCoalescesRedraws() = runBlocking {
        // Fixed 1 MB payload (16,384 lines x 64 bytes = 1,048,576 bytes).
        val lineCount = 16_384
        val payload = buildString(lineCount * 64) {
            for (i in 1..lineCount) {
                append(String.format("%06d ", i))
                append("0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ\r\n")
            }
        }
        val payloadBytes = payload.toByteArray(Charsets.UTF_8)
        assertTrue(payloadBytes.size >= 1_000_000)

        // 1. Baseline: 4 KB chunks + main-thread dispatch per chunk + eager 256-row getSelectedText + uncoalesced redraw.
        val baselineExecutor = Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "baseline-main") }
        val baselineMain = CountingDispatcher(baselineExecutor.asCoroutineDispatcher())
        val baselineEmulation = com.termux.terminal.TerminalSession(object : com.termux.terminal.TerminalSession.Transport {
            override fun input(text: String) {}
            override fun resize(columns: Int, rows: Int) {}
        })
        var baselineRedraws = 0
        val baselineStartNs = System.nanoTime()
        try {
            var offset = 0
            while (offset < payload.length) {
                val end = minOf(offset + 4096, payload.length)
                val chunk = payload.substring(offset, end)
                offset = end
                withContext(baselineMain) {
                    baselineEmulation.append(chunk)
                    val emulator = baselineEmulation.emulator
                    val screen = emulator.screen
                    screen.getSelectedText(0, -minOf(256, screen.activeTranscriptRows), emulator.mColumns, emulator.mRows)
                        .trimEnd()
                        .takeLast(128 * 1024)
                    baselineRedraws += 1
                }
            }
        } finally {
            baselineExecutor.shutdownNow()
        }
        val baselineElapsedNs = System.nanoTime() - baselineStartNs
        val baselineDispatches = baselineMain.dispatches.get()

        // 2. Post-fix: 64 KB batched frames + no eager snapshot + deterministic vsync-coalesced redraws.
        val postFixExecutor = Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "postfix-main") }
        val postFixMain = CountingDispatcher(postFixExecutor.asCoroutineDispatcher())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val session = TerminalSession(scope = scope, mainDispatcher = postFixMain)
        val stateEmissionsDuringBurst = AtomicInteger(0)
        val pendingFrameCallbacks = ArrayDeque<java.lang.Runnable>()
        var postFixRedraws = 0
        val coalescer = TerminalScreenRedrawCoalescer(
            schedule = { pendingFrameCallbacks.addLast(it) },
            cancel = { pendingFrameCallbacks.remove(it) },
            onRedraw = { postFixRedraws += 1 },
        )
        // Deterministically flush a simulated vsync every 4 screen notifications on the main thread
        // (no wall-clock delay loop inflating dispatches or redraws under scheduler jitter).
        var screenEvents = 0
        val removeListener = session.addScreenListener {
            coalescer.requestRedraw()
            screenEvents += 1
            if (screenEvents % 4 == 0) {
                while (pendingFrameCallbacks.isNotEmpty()) {
                    pendingFrameCallbacks.removeFirst().run()
                }
            }
        }
        val stateCollector = launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
            var seenRunning = false
            session.state.collect { state ->
                if (state.running) {
                    if (seenRunning) stateEmissionsDuringBurst.incrementAndGet()
                    seenRunning = true
                }
            }
        }

        val expectedBatchedFrames = (payload.length + 65_535) / 65_536
        val batchedStream = buildString(payload.length + 4096) {
            append(JSONObject().put("type", "ready").put("cwd", "/tmp").toString()).append('\n')
            var offset = 0
            while (offset < payload.length) {
                val end = minOf(offset + 65_536, payload.length)
                append(JSONObject().put("type", "output").put("data", payload.substring(offset, end)).toString()).append('\n')
                offset = end
            }
            append(JSONObject().put("type", "exit").put("code", 0).toString()).append('\n')
        }

        val postFixStartNs = System.nanoTime()
        val captured: String
        try {
            session.start("/tmp") { FakeProcess(batchedStream) }
            withTimeout(10_000) {
                while (session.state.value.exitCode == null) {
                    delay(5)
                }
            }
            withContext(postFixMain) {
                while (pendingFrameCallbacks.isNotEmpty()) {
                    pendingFrameCallbacks.removeFirst().run()
                }
            }
            captured = session.captureOutput()
        } finally {
            removeListener()
            coalescer.cancelPending()
            stateCollector.cancel()
            session.stop()
            scope.cancel()
            postFixExecutor.shutdownNow()
        }
        val postFixElapsedNs = System.nanoTime() - postFixStartNs
        val postFixDispatches = postFixMain.dispatches.get()

        println(
            "Terminal burst benchmark (1 MB): " +
                "baseline[dispatches=$baselineDispatches, redraws=$baselineRedraws, ms=${baselineElapsedNs / 1_000_000.0}] " +
                "postFix[dispatches=$postFixDispatches, redraws=$postFixRedraws, ms=${postFixElapsedNs / 1_000_000.0}]",
        )

        assertEquals("Zero TerminalState emissions allowed during streaming output", 0, stateEmissionsDuringBurst.get())
        assertEquals("Expected exact batched output frame count", expectedBatchedFrames.toLong(), session.frameCount)
        assertTrue(
            "Expected post-fix dispatches ($postFixDispatches) << baseline ($baselineDispatches)",
            postFixDispatches < baselineDispatches / 4,
        )
        assertTrue(
            "Expected post-fix redraws ($postFixRedraws) << baseline ($baselineRedraws)",
            postFixRedraws in 1 until (baselineRedraws / 4),
        )
        assertTrue("Expected tail line in on-demand captureOutput()", captured.contains(String.format("%06d ", lineCount)))
        assertTrue("Expected captureOutput() capped at 128 KB", captured.length <= 128 * 1024)
    }

    private class CountingDispatcher(private val delegate: CoroutineDispatcher) : CoroutineDispatcher() {
        val dispatches = AtomicInteger(0)
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            dispatches.incrementAndGet()
            delegate.dispatch(context, block)
        }
    }

    private class FakeProcess(stdoutContent: String) : Process() {
        private val out = ByteArrayOutputStream()
        private val inp = ByteArrayInputStream(stdoutContent.toByteArray(Charsets.UTF_8))
        private val err = ByteArrayInputStream(ByteArray(0))
        @Volatile private var alive = true

        override fun getOutputStream(): OutputStream = out
        override fun getInputStream(): InputStream = inp
        override fun getErrorStream(): InputStream = err
        override fun waitFor(): Int {
            alive = false
            return 0
        }
        override fun exitValue(): Int = 0
        override fun destroy() { alive = false }
        override fun isAlive(): Boolean = alive
    }
}
