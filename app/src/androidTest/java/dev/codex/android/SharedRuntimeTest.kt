package dev.codex.android

import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

/** Uses only the app's own external files; no broad storage grant or model request is needed. */
class SharedRuntimeTest {
    @Test fun nativeToolsReadAndWriteTheSameExternalDirectory() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.getExternalFilesDir(null)!!, "shared-runtime-${System.nanoTime()}")
        check(root.mkdirs())
        File(root, "input.txt").writeText("android-original")
        try {
            val process = EmbeddedRuntime(context).process(listOf("/usr/bin/python3", "-c",
                "import pathlib,sys; p=pathlib.Path(sys.argv[1]); assert (p/'input.txt').read_text()=='android-original'; (p/'cli-output.txt').write_text('native-shared-ok'); print('shared-bind-ok')", root.path))
            try {
                assertTrue("Runtime timed out", process.waitFor(30, TimeUnit.SECONDS))
                val output = process.inputStream.bufferedReader().readText() + process.errorStream.bufferedReader().readText()
                assertEquals(output, 0, process.exitValue())
                assertTrue(output, output.contains("shared-bind-ok"))
                assertEquals("native-shared-ok", File(root, "cli-output.txt").readText())
            } finally { process.destroy() }
        } finally { root.deleteRecursively() }
    }
}
