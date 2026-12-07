package dev.codex.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.os.PowerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException

class RuntimeService : Service() {
    companion object {
        const val START_TERMINAL = "dev.codex.android.START_TERMINAL"
        @Volatile var isRunning = false; private set
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var process: Process? = null
    @Volatile private var started = false
    @Volatile private var stopping = false
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        BrowserRuntime.get(this)
        isRunning = true
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("runtime", "本机开发环境", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        startForeground(1, Notification.Builder(this, "runtime").setSmallIcon(R.drawable.ic_stat_runtime)
            .setContentTitle("codex-android 正在运行")
            .setContentText("内置 Codex CLI 与终端 · 点击返回工作台")
            .setContentIntent(open).setOngoing(true).build())
        wakeLock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "codex-android:runtime")
            .apply { acquire(6 * 60 * 60 * 1000L) }
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == START_TERMINAL) {
            val id = intent.getStringExtra("terminal_id").orEmpty()
            val session = TerminalRuntime.get(id)
            val cwd = intent.getStringExtra("cwd").orEmpty().ifBlank { EmbeddedRuntime.HOME }
            session?.start(cwd, onClosed = {
                if (!stopping && !started && !TerminalRuntime.active()) stopSelf()
            }) { directory ->
                val runtime = EmbeddedRuntime(this@RuntimeService)
                check(runtime.installed()) { "请先初始化内置环境" }
                runtime.process(listOf("/usr/bin/python3", "-u", "/opt/codex-android/terminal.py", directory))
            }
        }
        if (started) return START_NOT_STICKY
        started = true
        scope.launch {
            val runtime = EmbeddedRuntime(this@RuntimeService)
            runtime.log.writeText("")
            try {
                val running = runtime.bridge()
                synchronized(this@RuntimeService) {
                    if (stopping) { running.destroy(); return@launch }
                    process = running
                }
                launch {
                    try { running.errorStream.bufferedReader().useLines { lines -> lines.forEach { appendLog(runtime.log, it) } } }
                    catch (_: IOException) { /* Stopping the runtime closes its pipes. */ }
                }
                running.inputStream.bufferedReader().useLines { lines -> lines.forEach { appendLog(runtime.log, it) } }
                val code = running.waitFor()
                appendLog(runtime.log, "Runtime exited: $code")
            } catch (e: Exception) { appendLog(runtime.log, e.message ?: "Runtime startup failed") }
            finally {
                synchronized(this@RuntimeService) { process = null; started = false }
                if (!TerminalRuntime.active()) stopSelf()
            }
        }
        return START_NOT_STICKY
    }
    private fun appendLog(file: File, text: String) = synchronized(this) {
        if (file.length() > 128 * 1024) file.writeText(file.readText().takeLast(32 * 1024))
        file.appendText(text + "\n")
    }
    override fun onDestroy() {
        synchronized(this) { stopping = true; process?.destroy() }
        TerminalRuntime.stopAll()
        scope.cancel()
        wakeLock?.takeIf { it.isHeld }?.release()
        isRunning = false
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null
}
