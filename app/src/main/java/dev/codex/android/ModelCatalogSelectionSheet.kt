package dev.codex.android

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Fetch results are candidates; only explicit additions enter the provider's available list. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ModelCatalogSelectionSheet(catalog: List<ModelOption>, existing: Set<String>,
    onDismiss: () -> Unit, onAdd: (List<ModelOption>) -> Unit) {
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    val matches = catalog.filter { it.id.contains(query.trim(), true) || it.title.contains(query.trim(), true) }
    val additions = selected - existing
    val tooMany = existing.size + additions.size > 2000
    AppBottomSheet(onDismiss = onDismiss, title = "添加可用模型") {
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = AppLayout.gutter).padding(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)) {
            OutlinedTextField(query, { query = it }, singleLine = true, label = { Text("搜索模型目录") },
                modifier = Modifier.fillMaxWidth().testTag("catalog-search"), shape = AppLayout.inputShape)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("已选 ${additions.size} 个", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { selected = selected + matches.map { it.id }.filterNot { it in existing } }) { Text("全选") }
                TextButton(onClick = { selected = emptySet() }, enabled = additions.isNotEmpty()) { Text("清空选择") }
            }
            Surface(modifier = Modifier.weight(1f, fill = false), shape = AppLayout.modelListShape, color = MaterialTheme.colorScheme.surface) {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp).testTag("catalog-list")) {
                    if (matches.isEmpty()) item { Text("没有匹配的模型", Modifier.padding(10.dp)) }
                    items(matches, key = { it.id }) { model ->
                        val added = model.id in existing
                        val checked = added || model.id in selected
                        Row(Modifier.fillMaxWidth().heightIn(min = AppLayout.row).testTag("catalog-model-${model.id}")
                            .toggleable(value = checked, enabled = !added, role = Role.Checkbox,
                                onValueChange = { selected = if (it) selected + model.id else selected - model.id })
                            .padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = checked, onCheckedChange = null, enabled = !added)
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(model.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (model.title != model.id) Text(model.id, style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (added) Text("已添加", style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            if (tooMany) Text("可用模型最多保存 2000 个", color = MaterialTheme.colorScheme.error)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onDismiss) { Text("取消") }
                Button(onClick = { onAdd(catalog.filter { it.id in additions }) }, enabled = additions.isNotEmpty() && !tooMany,
                    modifier = Modifier.weight(1f).testTag("catalog-add")) { Text("添加所选（${additions.size}）") }
            }
        }
    }
}
