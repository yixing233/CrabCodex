package dev.codex.android

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Inline catalog in the provider form. Its caller resets this composition when credentials change. */
@Composable
internal fun ProviderModelPicker(models: List<ModelOption>, enabled: Boolean,
    onFetch: suspend () -> List<ModelOption>, onModelsChange: (List<ModelOption>) -> Unit) {
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var manual by remember { mutableStateOf("") }
    var request by remember { mutableStateOf<Job?>(null) }
    var fetchedModels by remember { mutableStateOf<List<ModelOption>?>(null) }
    var editingId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val active = LocalNavigationActive.current
    LaunchedEffect(active) { if (!active) request?.cancel() }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("可用模型 · ${models.size}", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            TextButton(enabled = enabled && active && !loading, onClick = {
                focus.clearFocus()
                loading = true
                error = null
                request = scope.launch {
                    try {
                        val fetched = onFetch()
                        if (fetched.isEmpty()) error = "供应商未返回可用模型，可手动添加模型 ID。"
                        else fetchedModels = fetched.distinctBy { it.id }
                    }
                    catch (e: CancellationException) { throw e }
                    catch (e: Exception) { error = e.message ?: "获取模型列表失败，请重试" }
                    finally { loading = false }
                }
            }) {
                LucideIcon(R.drawable.lucide_refresh_cw, size = 16.dp)
                Spacer(Modifier.width(6.dp))
                Text(if (loading) "正在获取…" else "获取模型列表")
            }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        OutlinedTextField(manual, { manual = it; error = null }, singleLine = true, enabled = enabled,
            label = { Text("添加模型 ID") }, modifier = Modifier.fillMaxWidth(), shape = AppLayout.inputShape,
            trailingIcon = { TextButton(enabled = enabled && active && !loading && manual.isNotBlank(), onClick = {
                try {
                    val id = ModelSelection.validId(manual)
                    onModelsChange((models + ModelOption(id)).distinctBy { it.id })
                    manual = ""
                    query = ""
                    error = null
                    focus.clearFocus()
                } catch (e: IllegalArgumentException) { error = e.message }
            }) { Text("添加") } })
        if (models.isEmpty() && error == null && !loading) {
            Text("获取模型目录后勾选添加，或手动添加模型 ID。", color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium)
        }
        if (models.isNotEmpty()) {
                OutlinedTextField(query, { query = it }, singleLine = true, enabled = enabled,
                    label = { Text("搜索供应商模型") }, modifier = Modifier.fillMaxWidth().testTag("provider-model-search"), shape = AppLayout.inputShape)
                val matches = models.filter { it.id.contains(query.trim(), true) || it.title.contains(query.trim(), true) }
                if (matches.isEmpty()) Text("没有匹配的模型", style = MaterialTheme.typography.bodyMedium)
                Surface(shape = AppLayout.modelListShape, color = MaterialTheme.colorScheme.surfaceContainer) {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 240.dp).testTag("provider-model-list")) {
                        items(matches, key = { it.id }) { option ->
                            Row(Modifier.fillMaxWidth().testTag("provider-model-${option.id}")
                                .heightIn(min = AppLayout.row).padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Column(Modifier.weight(1f)) {
                                    Text(option.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    if (option.title != option.id) Text(option.id, style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                TextButton(enabled = enabled && active && !loading, onClick = { focus.clearFocus(); editingId = option.id },
                                    contentPadding = PaddingValues(horizontal = 4.dp), modifier = Modifier.testTag("configure-model-${option.id}")) {
                                    Text("配置")
                                }
                                IconButton(enabled = enabled && active && !loading,
                                    onClick = { onModelsChange(models.filterNot { it.id == option.id }) }) {
                                    Icon(painterResource(R.drawable.lucide_plus), "移除模型 ${option.id}", Modifier.size(18.dp).rotate(45f))
                                }
                            }
                        }
                    }
                }
        }
    }
    models.find { it.id == editingId }?.let { editing ->
        ModelConfigurationSheet(editing, onDismiss = { editingId = null }, onSave = { updated ->
            onModelsChange(models.map { if (it.id == updated.id) updated else it })
            editingId = null
        })
    }
    fetchedModels?.let { catalog ->
        ModelCatalogSelectionSheet(catalog, models.map { it.id }.toSet(),
            onDismiss = { fetchedModels = null }, onAdd = { selected ->
                onModelsChange(ProviderConfig.validateModels((models + selected).distinctBy { it.id }))
                query = ""
                fetchedModels = null
            })
    }
}
