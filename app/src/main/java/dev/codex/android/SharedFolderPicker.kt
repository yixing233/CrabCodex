package dev.codex.android

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun SharedFolderPicker(currentPath: String, enabled: Boolean, onSelected: (String) -> Unit,
    modifier: Modifier = Modifier, label: String = "选择手机文件夹", compact: Boolean = false,
    trigger: (@Composable (Boolean, () -> Unit) -> Unit)? = null) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val store = remember(context) { SharedDirectoryStore(context) }
    val scope = rememberCoroutineScope()
    val selected by rememberUpdatedState(onSelected)
    val active by rememberUpdatedState(enabled && LocalNavigationActive.current)
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var permissionHelp by rememberSaveable { mutableStateOf(false) }
    var pending by rememberSaveable { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        pending = false
        if (uri != null && active) {
            loading = true
            scope.launch {
                try {
                    val path = withContext(Dispatchers.IO) { store.register(uri) }
                    if (active) { error = null; selected(path) }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { error = e.message ?: "文件夹选择失败，请重试" }
                finally { loading = false }
            }
        }
    }
    fun openPicker() {
        if (!active) { pending = false; return }
        try {
            pending = true
            picker.launch(store.initialUri(currentPath))
        } catch (_: ActivityNotFoundException) { pending = false; error = "系统文件夹选择器未就绪，请检查系统文件应用" }
    }
    fun afterPermission() {
        pending = false
        if (SharedDirectoryStore.hasFileAccess(context)) { permissionHelp = false; openPicker() }
        else error = "尚未开启文件访问权限，可重试授权或取消选择"
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { afterPermission() }
    val legacyPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { afterPermission() }
    fun authorize() {
        error = null
        pending = true
        if (Build.VERSION.SDK_INT >= 30) {
            try { permission.launch(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}"))) }
            catch (_: ActivityNotFoundException) {
                try { permission.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                catch (_: ActivityNotFoundException) { pending = false; error = "请在系统设置中为本应用开启所有文件访问权限" }
            }
        } else legacyPermission.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE))
    }
    val choose = {
        focus.clearFocus()
        error = null
        if (SharedDirectoryStore.hasFileAccess(context)) openPicker() else permissionHelp = true
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (trigger != null) trigger(active && !pending && !loading, choose)
        else if (compact) TextButton(onClick = choose, enabled = active && !pending && !loading,
            modifier = Modifier.testTag("shared-folder-picker")) {
            LucideIcon(R.drawable.lucide_folder, size = 18.dp)
            Spacer(Modifier.width(8.dp)); Text(if (loading) "正在读取文件夹…" else label)
        } else OutlinedButton(onClick = choose, enabled = active && !pending && !loading,
            modifier = Modifier.fillMaxWidth().testTag("shared-folder-picker")) {
            LucideIcon(R.drawable.lucide_folder, size = 18.dp)
            Spacer(Modifier.width(8.dp)); Text(if (loading) "正在读取文件夹…" else label)
        }
        if (trigger == null && permissionHelp) {
            Text("为让命令和开发工具直接读写手机文件夹，请在系统设置中开启“所有文件访问权限”。", style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = ::authorize, enabled = active && !pending) { Text("前往授权") }
        }
        if (trigger == null) error?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
    }
    if (trigger != null && (permissionHelp || error != null)) AlertDialog(
        onDismissRequest = { permissionHelp = false; error = null },
        title = { Text(if (permissionHelp) "文件访问权限" else "选择文件夹") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (permissionHelp) Text("为让命令和开发工具直接读写手机文件夹，请在系统设置中开启“所有文件访问权限”。")
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            if (permissionHelp) TextButton(onClick = ::authorize, enabled = active && !pending) { Text("前往授权") }
            else TextButton(onClick = { error = null }) { Text("关闭") }
        },
        dismissButton = {
            if (permissionHelp) TextButton(onClick = { permissionHelp = false; error = null }) { Text("取消") }
        })
}
