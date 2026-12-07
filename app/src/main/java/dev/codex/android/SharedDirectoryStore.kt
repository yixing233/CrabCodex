package dev.codex.android

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import org.json.JSONArray
import java.io.File

/** The picker records local folders; native tools use the same files via the /storage bind. */
internal class SharedDirectoryStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("shared_directories", Context.MODE_PRIVATE)
    companion object {
        const val AUTHORITY = "com.android.externalstorage.documents"
        fun hasFileAccess(context: Context): Boolean = if (Build.VERSION.SDK_INT >= 30)
            Environment.isExternalStorageManager()
        else context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    }

    private fun entries() = JSONArray(prefs.getString("folders", "[]")).objects()
    private fun volumes(): Map<String, File> {
        val manager = context.getSystemService(StorageManager::class.java)
        return manager.storageVolumes.mapNotNull { volume ->
            val id = if (volume.isPrimary) "primary" else volume.uuid ?: return@mapNotNull null
            val directory = if (Build.VERSION.SDK_INT >= 30) volume.directory
                else if (volume.isPrimary) Environment.getExternalStorageDirectory() else File("/storage/$id")
            directory?.let { id to it }
        }.toMap()
    }

    fun register(uri: Uri): String {
        check(hasFileAccess(context)) { "请先开启所有文件访问权限，再选择文件夹" }
        require(uri.scheme == "content" && uri.authority == AUTHORITY && DocumentsContract.isTreeUri(uri)) {
            "请选择“内部存储空间”或 SD 卡中的本地文件夹"
        }
        val directory = SharedDirectoryPaths.fromDocumentId(DocumentsContract.getTreeDocumentId(uri), volumes())
        check(directory.isDirectory && directory.canRead() && directory.canWrite()) { "文件夹已移动或不可读写，请重新选择" }
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        try { context.contentResolver.takePersistableUriPermission(uri, flags) }
        catch (_: SecurityException) { error("文件夹授权未完成，请重新选择并允许访问") }
        val entries = entries().filterNot { it.string("path") == directory.path } + json("path" to directory.path, "uri" to uri.toString())
        check(prefs.edit().putString("folders", JSONArray(entries).toString()).commit()) { "文件夹保存失败，请重试" }
        return directory.path
    }

    fun initialUri(path: String): Uri? {
        val volume = volumes().entries.firstOrNull { isWithinDirectory(path, it.value.path) }
            ?: return entries().filter { isWithinDirectory(path, it.string("path")) }
                .maxByOrNull { it.string("path").length }?.string("uri")?.let(Uri::parse)
        val relative = path.removePrefix(volume.value.path).trim('/')
        if (relative.split('/').any { it == "." || it == ".." }) return null
        return DocumentsContract.buildDocumentUri(AUTHORITY, "${volume.key}:$relative")
    }

    fun resolve(path: String): File {
        check(hasFileAccess(context)) { "手机文件访问权限已关闭，请选择文件夹并重新授权" }
        val entry = entries().filter { isWithinDirectory(path, it.string("path")) }
            .maxByOrNull { it.string("path").length } ?: error("请通过“选择手机文件夹”授权这个目录")
        val uri = Uri.parse(entry.string("uri"))
        check(context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission && it.isWritePermission }) {
            "文件夹授权已失效，请重新选择文件夹"
        }
        val selected = SharedDirectoryPaths.fromDocumentId(DocumentsContract.getTreeDocumentId(uri), volumes())
        check(selected.path == entry.string("path") && selected.isDirectory && selected.canRead() && selected.canWrite()) {
            "文件夹已移动、存储设备已拔出或不可读写，请重新选择"
        }
        return SharedDirectoryPaths.descendant(path, selected)
    }

    fun rememberProject(path: String) {
        check(resolve(path).isDirectory) { "项目文件夹已不存在，请重新选择" }
        val paths = (projects().map { it.cwd } + path).distinct()
        check(prefs.edit().putString("projects", JSONArray(paths).toString()).commit()) { "项目保存失败，请重试" }
    }

    fun projects(): List<LocalProject> {
        val paths = JSONArray(prefs.getString("projects", "[]"))
        return (0 until paths.length()).map { paths.getString(it) }.distinct().map { LocalProject(File(it).name, it) }
    }
}
