package dev.codex.android

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal data class ProviderModelGroup(val profileId: String, val label: String, val models: List<ModelOption>, val selectedModel: String = "")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ModelControls(model: String, effort: String, options: List<ModelOption>, enabled: Boolean,
    modifier: Modifier = Modifier, loading: Boolean = false, listError: String? = null, onRefresh: () -> Unit,
    onModel: (String) -> Unit, onEffort: (String) -> Unit,
    groups: List<ProviderModelGroup> = emptyList(), profileId: String = "",
    onProviderModel: (String, String) -> Unit = { _, id -> onModel(id) }, onOfficial: (() -> Unit)? = null) {
    var picker by remember { mutableStateOf(false) }
    var effortPicker by remember { mutableStateOf(false) }
    val current = options.find { it.id == model }
    val providerLabel = groups.find { it.profileId == profileId }?.label
    val modelTitle = current?.title ?: model.ifBlank { "选择模型" }
    val modelChevron = animateFloatAsState(if (picker) 180f else 0f, spring(stiffness = 500f), label = "model-chevron")
    val effortChevron = animateFloatAsState(if (effortPicker) 180f else 0f, spring(stiffness = 500f), label = "effort-chevron")
    LaunchedEffect(enabled) { if (!enabled) { picker = false; effortPicker = false } }
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        CompactPill(onClick = { picker = true }, enabled = enabled && !loading, expanded = picker, modifier = Modifier.weight(1f, fill = false)
            .semantics { contentDescription = "切换模型" }) {
            Text(if (providerLabel == null) modelTitle else "$providerLabel · $modelTitle", maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f, fill = false))
            Box(Modifier.graphicsLayer { rotationZ = modelChevron.value }) { LucideIcon(R.drawable.lucide_chevron_down, size = 14.dp) }
        }
        AppMenuAnchor { captureAnchor ->
            CompactPill(onClick = { captureAnchor(); effortPicker = true }, enabled = enabled && !loading, expanded = effortPicker,
                modifier = Modifier.semantics { contentDescription = "切换思考程度" }) {
                LucideIcon(R.drawable.lucide_brain, size = 16.dp)
                Text(ModelSelection.label(effort), style = MaterialTheme.typography.labelLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(Modifier.graphicsLayer { rotationZ = effortChevron.value }) { LucideIcon(R.drawable.lucide_chevron_down, size = 14.dp) }
            }
            AppDropdownMenu(expanded = effortPicker, onDismissRequest = { effortPicker = false },
                modifier = Modifier.testTag("reasoning-menu")) {
                ModelSelection.efforts(current).forEach { level ->
                    AppMenuItem(ModelSelection.label(level), onClick = { onEffort(level); effortPicker = false },
                        selected = level == effort, icon = R.drawable.lucide_brain)
                }
            }
        }
    }
    if (picker) {
        var query by remember { mutableStateOf("") }
        var validation by remember { mutableStateOf<String?>(null) }
        var browsingProvider by remember { mutableStateOf(profileId) }
        var providerMenu by remember { mutableStateOf(false) }
        val focus = LocalFocusManager.current
        val group = groups.find { it.profileId == browsingProvider } ?: ProviderModelGroup(profileId, "", options, model)
        val browsingCurrent = group.profileId == profileId
        AppBottomSheet(onDismiss = { picker = false }, title = "选择模型", actions = {
            if (browsingCurrent) AppIconButton(onClick = onRefresh, enabled = enabled && !loading,
                icon = R.drawable.lucide_refresh_cw, description = "刷新模型列表")
        }) {
            Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = AppLayout.gutter).padding(bottom = 8.dp)) {
                if (groups.isNotEmpty()) AppMenuAnchor(Modifier.fillMaxWidth()) { captureAnchor ->
                    TextButton(onClick = { captureAnchor(); focus.clearFocus(); providerMenu = true }, enabled = enabled && !loading,
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "切换供应商" },
                        contentPadding = PaddingValues(horizontal = 4.dp)) {
                        Text("供应商", modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(group.label, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(2f), textAlign = TextAlign.End)
                        Spacer(Modifier.width(8.dp))
                        LucideIcon(R.drawable.lucide_chevron_right, size = 16.dp)
                    }
                    AppDropdownMenu(expanded = providerMenu, onDismissRequest = { providerMenu = false },
                        modifier = Modifier.widthIn(min = 240.dp, max = 320.dp).heightIn(max = 360.dp).testTag("composer-provider-menu")) {
                        groups.forEach { provider ->
                            val active = provider.profileId == profileId
                            val selectedId = if (active) model else provider.selectedModel
                            val title = provider.models.find { it.id == selectedId }?.title ?: selectedId
                            AppMenuItem(provider.label, enabled = enabled && !loading,
                                icon = if (provider.profileId.isEmpty()) R.drawable.lucide_user else R.drawable.lucide_globe,
                                detail = if (title.isBlank()) "ChatGPT / OpenAI key" else title,
                                selected = active, selectedDescription = "当前供应商",
                                modifier = Modifier.testTag("composer-provider-${provider.profileId.ifEmpty { "official" }}"),
                                onClick = { browsingProvider = provider.profileId; query = ""; validation = null; providerMenu = false })
                        }
                    }
                }
                OutlinedTextField(query, { query = it; validation = null }, singleLine = true,
                    label = { Text(if (browsingCurrent) "搜索或输入模型 ID" else "搜索模型") },
                    modifier = Modifier.fillMaxWidth(), shape = AppLayout.inputShape)
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
                (validation ?: listError?.takeIf { browsingCurrent })?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp, modifier = Modifier.padding(vertical = 4.dp))
                }
                val matches = group.models.filter { it.id.contains(query.trim(), true) || it.title.contains(query.trim(), true) }
                Surface(modifier = Modifier.weight(1f, fill = false).padding(top = 4.dp), shape = AppLayout.modelListShape,
                    color = MaterialTheme.colorScheme.surface) {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp).testTag("composer-model-list"),
                        contentPadding = PaddingValues(3.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (group.models.isEmpty() && group.profileId.isEmpty() && onOfficial != null) item(key = "official-account") {
                            TextButton(onClick = { onOfficial(); picker = false }, enabled = enabled && !loading,
                                modifier = Modifier.fillMaxWidth()) { Text("使用官方账户") }
                        }
                        else if (matches.isEmpty()) item(key = "empty") {
                            Text("没有匹配的模型", Modifier.padding(8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        items(matches, key = { "model/${group.profileId}/${it.id}" }) { option ->
                            val selected = group.profileId == profileId && option.id == model
                            TextButton(onClick = { onProviderModel(group.profileId, option.id); picker = false }, enabled = enabled && !loading,
                                modifier = Modifier.fillMaxWidth().heightIn(min = AppLayout.row).testTag("composer-model-${group.profileId}/${option.id}"),
                                shape = AppLayout.modelItemShape,
                                colors = ButtonDefaults.textButtonColors(
                                    containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                                    contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface),
                                contentPadding = PaddingValues(vertical = 4.dp, horizontal = 10.dp)) {
                                Column(Modifier.weight(1f), horizontalAlignment = Alignment.Start,
                                    verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                    Text(option.title, fontSize = 15.sp)
                                    if (option.title != option.id) Text(option.id, fontSize = 13.sp,
                                        color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (selected) LucideIcon(R.drawable.lucide_check, "当前模型")
                            }
                        }
                    }
                }
                if (browsingCurrent && query.isNotBlank() && options.none { it.id == query.trim() }) {
                    TextButton(onClick = {
                        try { onModel(ModelSelection.validId(query)); picker = false }
                        catch (e: IllegalArgumentException) { validation = e.message }
                    }, enabled = enabled && !loading, modifier = Modifier.fillMaxWidth()) {
                        Text(if (providerLabel == null) "使用 ${query.trim()}" else "添加到 $providerLabel：${query.trim()}", fontSize = 14.sp)
                    }
                }
            }
        }
    }
}
