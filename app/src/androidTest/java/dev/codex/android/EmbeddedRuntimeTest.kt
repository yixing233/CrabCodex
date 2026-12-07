package dev.codex.android

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.Before
import org.junit.After
import org.junit.runner.RunWith
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Device integration: uses only this APK's runtime; never submits a model turn. */
@RunWith(AndroidJUnit4::class)
class EmbeddedRuntimeTest {
    private lateinit var activity: ActivityScenario<MainActivity>
    private lateinit var runtime: EmbeddedRuntime
    private var onboarding = ""
    @Before fun keepTestVisible() {
        runtime = EmbeddedRuntime(InstrumentationRegistry.getInstrumentation().targetContext)
        onboarding = runtime.get("onboarded")
        runtime.stop()
        runtime.save("onboarded", "no")
        activity = ActivityScenario.launch(MainActivity::class.java)
    }
    @After fun closeTestActivity() {
        runtime.stop()
        activity.close()
        runtime.save("onboarded", onboarding)
    }
    @Test fun bundledRuntimeExecutesToolsAndCodexProtocol() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val runtime = EmbeddedRuntime(context)
        assertTrue("Payload for ${runtime.abi} must be packaged", runtime.available())
        runtime.install { android.util.Log.i("EmbeddedRuntimeTest", it) }
        assertTrue(runtime.installed())
        val tools = runtime.process(listOf("/bin/bash", "-lc",
            "set -e; codex --version; node --version; git --version; python3 --version; printf embedded-ok > /root/projects/runtime-smoke.txt; cat /root/projects/runtime-smoke.txt"))
        try {
            assertTrue("Tool process timed out", tools.waitFor(60, TimeUnit.SECONDS))
            val output = tools.inputStream.bufferedReader().readText() + tools.errorStream.bufferedReader().readText()
            assertEquals(output, 0, tools.exitValue())
            assertTrue(output, output.contains("codex-cli 0.173.0"))
            assertTrue(output, output.contains("embedded-ok"))
            android.util.Log.i("EmbeddedRuntimeTest", output)
        } finally { tools.destroy() }
        val bridge = runtime.bridge()
        val errors = StringBuilder()
        val stderr = Thread {
            try {
                bridge.errorStream.bufferedReader().useLines { it.forEach { line -> synchronized(errors) { errors.appendLine(line) } } }
            } catch (_: IOException) { /* Process destruction closes this pipe. */ }
        }
        stderr.start()
        try {
            val client = RuntimeClient(runtime.token)
            var ready = false
            var lastHealth = "No health response"
            for (attempt in 1..45) {
                delay(1000)
                val health = try { client.request("/health") } catch (e: Exception) { lastHealth = e.toString(); null }
                if (health != null) lastHealth = health.toString()
                ready = health?.optBoolean("ready") == true
                if (ready) break
                if (health?.optBoolean("dead") == true) {
                    lastHealth += " Events: ${client.request("/events?after=0")}"
                    break
                }
                if (!bridge.isAlive) { lastHealth += " Bridge exit: ${bridge.exitValue()}"; break }
            }
            val stderrText = synchronized(errors) { errors.toString() }
            assertTrue("Bridge startup failed: $lastHealth\n$stderrText", ready)
            assertTrue(client.rpc("config/read").has("config"))
            val created = client.rpc("thread/start", json("cwd" to "/root/projects", "ephemeral" to true,
                "sandbox" to "danger-full-access", "approvalPolicy" to "untrusted"))
            assertTrue(created.getJSONObject("thread").getString("id").isNotBlank())
            assertTrue(client.rpc("thread/list", json("limit" to 1)).has("data"))
            client.request("/shutdown", json())
            assertTrue("Bridge did not exit after shutdown", bridge.waitFor(10, TimeUnit.SECONDS))
        } finally {
            bridge.destroy()
            stderr.join(3000)
        }
        Unit
    }

    @Test fun foregroundServiceCanStopAndRestart() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val runtime = EmbeddedRuntime(context)
        runtime.install { }
        val client = RuntimeClient(runtime.token)
            try {
                var previousSession = ""
                repeat(2) {
                    activity.onActivity { runtime.start() }
                    val health = withTimeout(30000) {
                        var result = json()
                        while (!result.optBoolean("ready")) {
                            delay(250)
                            result = try { client.request("/health") } catch (_: IOException) { json() }
                            check(!result.optBoolean("dead")) { "Service exited: ${client.request("/events?after=0")}" }
                        }
                        result
                    }
                    assertNotEquals(previousSession, health.getString("session"))
                    previousSession = health.getString("session")
                    assertTrue(client.rpc("config/read").has("config"))
                    client.request("/shutdown", json())
                    activity.onActivity { runtime.stop() }
                    withTimeout(10000) {
                        while (true) {
                            delay(250)
                            try { client.request("/health") } catch (_: IOException) { break }
                        }
                    }
                }
            } finally { activity.onActivity { runtime.stop() } }
        Unit
    }
}
