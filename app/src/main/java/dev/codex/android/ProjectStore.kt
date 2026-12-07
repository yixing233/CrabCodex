package dev.codex.android

import java.io.File

data class LocalProject(val name: String, val cwd: String)

class ProjectStore(private val directory: File) {
    fun list(): List<LocalProject> = directory.listFiles().orEmpty()
        .filter { it.isDirectory && it.canonicalFile.parentFile == directory.canonicalFile }
        .sortedBy { it.name.lowercase() }
        .map { LocalProject(it.name, "${EmbeddedRuntime.HOME}/projects/${it.name}") }

    fun create(name: String): LocalProject {
        val clean = name.trim()
        require(clean.isNotEmpty() && clean.length <= 80 && clean !in setOf(".", "..") &&
            clean.none { it == '/' || it == '\\' || it.isISOControl() }) { "请输入 1–80 个字符的项目名，勿包含路径分隔符" }
        check(directory.isDirectory || directory.mkdirs()) { "项目目录创建失败" }
        val target = File(directory, clean)
        require(target.canonicalFile.parentFile == directory.canonicalFile) { "项目路径超出工作目录" }
        check(!target.exists()) { "同名项目已存在，请从列表中选择" }
        check(target.mkdir()) { "项目创建失败" }
        return LocalProject(clean, "${EmbeddedRuntime.HOME}/projects/$clean")
    }
}
