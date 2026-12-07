package dev.codex.android

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.os.Build
import android.os.StatFs
import android.system.Os
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.json.JSONObject
import java.io.File
import java.security.DigestInputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.zip.GZIPInputStream

/** Owns only this application's private runtime. No external terminal application is involved. */
class EmbeddedRuntime(private val context: Context) {
    companion object { const val HOME = "/root" }
    private val preferences = context.getSharedPreferences("runtime", Context.MODE_PRIVATE)
    private val base = File(context.filesDir, "embedded")
    val rootfs = File(base, "rootfs")
    val home = File(context.filesDir, "home")
    private val temporary = File(context.cacheDir, "proot")
    private val native = File(context.applicationInfo.nativeLibraryDir)
    val log = File(context.filesDir, "runtime.log")
    val token: String = preferences.getString("token", null) ?: ByteArray(32).also {
        SecureRandom().nextBytes(it)
    }.joinToString("") { "%02x".format(it) }.also { preferences.edit().putString("token", it).apply() }
    val abi: String = Build.SUPPORTED_ABIS.firstOrNull { it == "arm64-v8a" || it == "x86_64" }.orEmpty()
    fun get(key: String, default: String = "") = preferences.getString(key, default) ?: default
    fun save(key: String, value: String) { preferences.edit().putString(key, value).apply() }
    private fun bundle(): JSONObject = JSONObject(context.assets.open("embedded/manifest.json").bufferedReader().use { it.readText() })
        .getJSONObject("architectures").getJSONObject(abi)
    fun available(): Boolean = try { bundle(); File(native, "libproot.so").isFile } catch (_: Exception) { false }
    fun installed(): Boolean = try {
        File(rootfs, ".bundle-sha256").readText() == bundle().getString("sha256") && File(rootfs, "usr/local/bin/node").exists()
    } catch (_: Exception) { false }

    /** Called on an IO dispatcher, never the UI thread. Payload is already inside the APK. */
    fun install(progress: (String) -> Unit) {
        check(available()) { "安装包未包含当前设备的环境（$abi），请安装完整的 64 位版本" }
        if (installed()) { progress("内置环境已就绪"); return }
        val spec = bundle()
        val required = spec.getLong("unpackedBytes") + 128L * 1024 * 1024
        check(StatFs(context.filesDir.path).availableBytes > required) { "初始化需要约 ${required / 1024 / 1024} MB 可用空间，请清理后重试" }
        base.mkdirs()
        val staging = File(base, "staging")
        removeRuntimeDirectory(staging)
        staging.mkdirs()
        val root = staging.canonicalFile.toPath()
        val symlinks = mutableListOf<Pair<File, String>>()
        val hardlinks = mutableListOf<Pair<File, String>>()
        val digest = MessageDigest.getInstance("SHA-256")
        var extracted = 0L
        var lastPercent = -1
        try {
            context.assets.open("embedded/${spec.getString("asset")}").use { asset ->
                DigestInputStream(asset, digest).use { verified ->
                    GZIPInputStream(verified, 65536).use { gzip ->
                        TarArchiveInputStream(gzip).use { tar ->
                            while (true) {
                                val entry = tar.nextEntry ?: break
                                val relative = entry.name.removePrefix("./")
                                if (relative.isBlank() || relative == ".") continue
                                check(!relative.startsWith('/')) { "环境压缩包包含绝对路径" }
                                val path = root.resolve(relative).normalize()
                                check(path.startsWith(root) && path != root) { "环境压缩包路径越界" }
                                val output = path.toFile()
                                output.parentFile?.mkdirs()
                                when {
                                    entry.isDirectory -> output.mkdirs()
                                    entry.isSymbolicLink -> {
                                        val target = if (entry.linkName.startsWith('/')) root.resolve(entry.linkName.drop(1)) else path.parent.resolve(entry.linkName)
                                        check(target.normalize().startsWith(root)) { "环境符号链接越界" }
                                        symlinks.add(output to entry.linkName)
                                    }
                                    entry.isLink -> hardlinks.add(output to entry.linkName)
                                    entry.isFile -> {
                                        output.outputStream().buffered(65536).use { tar.copyTo(it, 65536) }
                                        Os.chmod(output.path, entry.mode and 0x1ff)
                                        extracted += entry.size
                                    }
                                    else -> error("环境压缩包包含不支持的文件类型")
                                }
                                val percent = (extracted * 100 / spec.getLong("unpackedBytes")).toInt().coerceIn(0, 99)
                                if (percent != lastPercent) { progress("正在解包内置环境 $percent%"); lastPercent = percent }
                            }
                            // Drain gzip and its underlying digest through the complete archive.
                            while (gzip.read() != -1) { }
                        }
                    }
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            check(actual == spec.getString("sha256")) { "内置环境校验失败，请重新安装 APK" }
            for ((path, target) in hardlinks) {
                val source = root.resolve(target.removePrefix("./")).normalize()
                check(source.startsWith(root) && source.toFile().isFile) { "环境硬链接目标无效" }
                Os.link(source.toString(), path.path)
            }
            for ((path, target) in symlinks) Os.symlink(target, path.path)
            File(staging, ".bundle-sha256").writeText(spec.getString("sha256"))
            val previous = File(base, "previous")
            removeRuntimeDirectory(previous)
            if (rootfs.exists()) check(rootfs.renameTo(previous)) { "旧环境移动失败" }
            if (!staging.renameTo(rootfs)) {
                previous.renameTo(rootfs)
                error("新环境启用失败，请重试")
            }
            removeRuntimeDirectory(previous)
            File(home, "projects").mkdirs()
            progress("内置环境已就绪")
        } catch (e: Exception) {
            removeRuntimeDirectory(staging)
            throw e
        }
    }
    private fun removeRuntimeDirectory(directory: File) {
        check(directory.absoluteFile.parentFile == base.absoluteFile && directory.name in setOf("staging", "previous"))
        // Walk without following symlinks (Linux rootfs symlinks may use guest-absolute targets).
        if (!directory.exists()) return
        java.nio.file.Files.walk(directory.toPath()).use { paths ->
            paths.sorted(Comparator.reverseOrder()).forEach { java.nio.file.Files.delete(it) }
        }
    }
    fun start() {
        check(installed()) { "请先初始化内置环境" }
        context.startForegroundService(Intent(context, RuntimeService::class.java))
    }
    fun stop() { context.stopService(Intent(context, RuntimeService::class.java)) }

    private fun prepareFiles() {
        home.mkdirs(); temporary.mkdirs()
        File(home, "projects").mkdirs()
        File(home, ".codex-android-token").apply { writeText(token); Os.chmod(path, 0x180) }
        File(rootfs, "opt/codex-android").mkdirs()
        for (name in listOf("bridge.mjs", "provider.mjs", "provider-proxy.mjs", "models.mjs", "tool-options.mjs", "local-tools.mjs", "search.mjs", "search-tool.mjs", "browser.mjs", "terminal.py")) {
            val destination = File(rootfs, "opt/codex-android/$name")
            val bytes = context.assets.open(name).use { it.readBytes() }
            if (destination.isFile && destination.readBytes().contentEquals(bytes)) continue
            val staged = File.createTempFile("runtime-", ".tmp", destination.parentFile)
            try {
                staged.writeBytes(bytes)
                Os.rename(staged.path, destination.path)
            } finally { staged.delete() }
        }
        listOf("dev", "proc", "sys", "tmp", "etc", "storage").forEach { File(rootfs, it).mkdirs() }
        File(rootfs, "etc/hosts").writeText("127.0.0.1 localhost\n::1 localhost\n")
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val servers = manager.getLinkProperties(manager.activeNetwork)?.dnsServers.orEmpty().mapNotNull { it.hostAddress }
        File(rootfs, "etc/resolv.conf").writeText((servers.ifEmpty { listOf("1.1.1.1", "8.8.8.8") }).joinToString("\n", postfix = "\n") { "nameserver $it" })
    }
    fun process(arguments: List<String>): Process {
        prepareFiles()
        val command = listOf(File(native, "libproot.so").path, "--kill-on-exit", "--link2symlink", "-0", "-r", rootfs.path,
            "-b", "/dev", "-b", "/proc", "-b", "/sys", "-b", "/storage", "-b", native.path,
            "-b", "${home.path}:/root", "-b", "${temporary.path}:/tmp", "-w", "/root",
            "/usr/bin/env", "-i", "HOME=/root", "TMPDIR=/tmp", "PATH=/usr/local/bin:/usr/bin:/bin", "LANG=C.UTF-8",
            "SHELL=/bin/bash", "TERM=xterm-256color", "COLORTERM=truecolor", "SSL_CERT_FILE=/etc/ssl/certs/ca-certificates.crt") + arguments
        return ProcessBuilder(command).directory(context.filesDir).apply {
            environment().apply {
                put("LD_LIBRARY_PATH", native.path)
                put("PROOT_LOADER", File(native, "libproot-loader.so").path)
                put("PROOT_TMP_DIR", temporary.path)
                put("TMPDIR", temporary.path)
                put("PROOT_NO_SECCOMP", "1")
            }
        }.start()
    }
    fun bridge(): Process {
        val bootstrap = ProviderStore(context).bootstrap().put("search", SearchStore(context).bootstrap())
            .put("approvalMode", ApprovalMode.fromId(get("approvalMode")).id).toString()
        val process = process(listOf("/usr/local/bin/node", "/opt/codex-android/bridge.mjs",
            "/root/.codex-android-token", "43127", "--bootstrap-stdin"))
        try { process.outputStream.bufferedWriter().use { it.write(bootstrap); it.newLine() } }
        catch (e: Exception) { process.destroy(); throw e }
        return process
    }
}
