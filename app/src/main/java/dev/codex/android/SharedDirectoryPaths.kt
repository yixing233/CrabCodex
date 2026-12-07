package dev.codex.android

import java.io.File

/** Document IDs from Android's local storage provider, resolved against mounted volumes only. */
internal object SharedDirectoryPaths {
    fun fromDocumentId(documentId: String, volumes: Map<String, File>): File {
        val split = documentId.indexOf(':')
        require(split > 0) { "请选择手机存储或 SD 卡中的文件夹" }
        val root = volumes[documentId.substring(0, split)]?.canonicalFile
            ?: error("存储设备未挂载，请重新选择文件夹")
        val relative = documentId.substring(split + 1)
        val parts = relative.split('/')
        require(parts.isNotEmpty() && parts.all { it.isNotEmpty() && it != "." && it != ".." } &&
            relative.none { it == '\\' || it.isISOControl() }) { "请选择存储空间中的子文件夹" }
        require(parts.first() != "Android") { "请选择 Android 目录之外的项目文件夹" }
        val target = File(root, relative)
        require(target.canonicalFile == target.absoluteFile && target.toPath().startsWith(root.toPath())) {
            "请选择存储空间中的普通文件夹"
        }
        return target
    }

    fun descendant(path: String, root: File): File {
        val target = File(path)
        require(target.isAbsolute && path.none { it.isISOControl() || (it == '\\' && File.separatorChar != '\\') } &&
            path.split('/', File.separatorChar).none { it == "." || it == ".." }) { "文件夹路径无效，请重新选择" }
        require(target.canonicalFile == target.absoluteFile && target.toPath().startsWith(root.canonicalFile.toPath())) {
            "请选择已授权文件夹中的普通目录"
        }
        return target
    }
}
