package dev.codex.android

import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

internal fun capturePreviewScreenshot(name: String) {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    // Compose idle does not include Android's activity/dialog window transitions.
    SystemClock.sleep(500)
    val bitmap = instrumentation.uiAutomation.takeScreenshot()
    File(instrumentation.targetContext.filesDir, name).outputStream().use {
        bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
    }
    bitmap.recycle()
}
