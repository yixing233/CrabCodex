package dev.codex.android

import java.io.File
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

internal fun isWithinDirectory(path: String, directory: String): Boolean {
    val root = directory.trimEnd('/')
    return root.isNotBlank() && (path.trimEnd('/') == root || path.startsWith("$root/"))
}

data class ProjectlessSettings(val directory: String = "", val roots: Set<String> = emptySet()) {
    fun contains(cwd: String) = cwd.isBlank() || roots.any { isWithinDirectory(cwd, it) }
    fun withDirectory(path: String) = copy(directory = path, roots = roots + path)
    fun encode(): String = json("directory" to directory, "roots" to JSONArray(roots.toList())).toString()

    companion object {
        fun decode(value: String): ProjectlessSettings {
            if (value.isBlank()) return ProjectlessSettings()
            val data = JSONObject(value)
            val directory = data.string("directory")
            val roots = data.optJSONArray("roots") ?: JSONArray()
            return ProjectlessSettings(directory,
                ((0 until roots.length()).map { roots.getString(it) } + directory).filter { it.isNotBlank() }.toSet())
        }
    }
}

/** Guest paths map to the persistent Android home, independently of the installed rootfs. */
class ProjectlessWorkspaceStore(private val home: File,
    private val sharedDirectory: (String) -> File = { error("请通过“选择手机文件夹”授权这个目录") }) {
    fun prepareDirectory(value: String, projectPaths: List<String> = emptyList()): String {
        val path = normalize(value)
        require((projectPaths + "${EmbeddedRuntime.HOME}/projects").none {
            isWithinDirectory(path, it) || isWithinDirectory(it, path)
        }) { "请选择与项目目录分开的无项目会话目录，例如 ~/chats" }
        val target = resolve(path)
        check(target.isDirectory || target.mkdirs()) { "无项目会话目录创建失败，请检查路径" }
        check(target.canWrite()) { "无项目会话目录不可写，请选择其它目录" }
        return path
    }

    fun create(directory: String): String {
        check(directory.isNotBlank()) { "请先配置无项目会话目录" }
        val root = prepareDirectory(directory)
        val name = "chat-${UUID.randomUUID()}"
        val target = File(resolve(root), name)
        check(target.mkdir()) { "会话子目录创建失败，请重试" }
        return "$root/$name"
    }

    private fun resolve(path: String): File {
        if (path.startsWith("/storage/")) return sharedDirectory(path)
        val target = File(home.canonicalFile, path.removePrefix("${EmbeddedRuntime.HOME}/"))
        // Reject aliases as well as escapes, so a link into a project never becomes a chat root.
        require(target.canonicalFile == target.absoluteFile) { "请选择应用内部的普通目录" }
        return target
    }

    private fun normalize(value: String): String {
        val expanded = value.trim().replace(Regex("^~/"), "${EmbeddedRuntime.HOME}/")
        if (expanded.startsWith("/storage/")) {
            require(expanded.none { it == '\\' || it.isISOControl() } && expanded.split('/').none { it == "." || it == ".." }) {
                "文件夹路径无效，请重新选择"
            }
            return expanded.trimEnd('/')
        }
        require(expanded.startsWith("${EmbeddedRuntime.HOME}/") && expanded.none { it == '\\' || it.isISOControl() }) {
            "请输入应用内部目录，例如 ~/chats"
        }
        val parts = expanded.removePrefix("${EmbeddedRuntime.HOME}/").split('/').filter { it.isNotEmpty() }
        require(parts.isNotEmpty() && parts.none { it == "." || it == ".." } && !parts.first().startsWith('.')) {
            "请选择 /root 下的独立目录，例如 ~/chats"
        }
        return "${EmbeddedRuntime.HOME}/${parts.joinToString("/")}"
    }
}

data class SidebarThreads(val projects: List<LocalProject>, val byProject: Map<String, List<ChatThread>>,
    val recent: List<ChatThread>) {
    companion object {
        fun group(projects: List<LocalProject>, threads: List<ChatThread>, cwd: String,
            projectless: ProjectlessSettings): SidebarThreads {
            val entries = projects.toMutableList()
            val defaultCwd = "${EmbeddedRuntime.HOME}/projects"
            fun owner(path: String) = entries.filter { isWithinDirectory(path, it.cwd) }.maxByOrNull { it.cwd.length }
            // Keep legacy and externally selected project directories reachable after upgrading.
            (threads.map { it.cwd } + cwd).filterNot(projectless::contains).distinct().sortedBy { it.length }.forEach { path ->
                if (owner(path) == null) entries.add(LocalProject(
                    if (path.trimEnd('/') == defaultCwd) "默认项目" else path.trimEnd('/').substringAfterLast('/'), path.trimEnd('/')))
            }
            val recent = threads.filter { projectless.contains(it.cwd) }
            val byProject = threads.filterNot { projectless.contains(it.cwd) }.groupBy { owner(it.cwd)!!.cwd }
            return SidebarThreads(entries.distinctBy { it.cwd }.sortedBy { it.name.lowercase() }, byProject, recent)
        }
    }
}
