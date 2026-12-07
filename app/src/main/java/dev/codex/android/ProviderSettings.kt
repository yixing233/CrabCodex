package dev.codex.android

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp

@Composable
internal fun ProviderEditorPage(config: ProviderConfig, busy: Boolean, error: String?,
    onBack: () -> Unit, onSave: (String, String, List<ModelOption>, String) -> Unit,
    onFetchModels: suspend (String, String) -> List<ModelOption>) {
    var name by rememberSaveable(config.profileId) { mutableStateOf(config.name) }
    var url by rememberSaveable(config.profileId) { mutableStateOf(config.baseUrl) }
    var modelsJson by rememberSaveable(config.profileId) { mutableStateOf(ModelOption.encode(config.availableModels)) }
    val models = remember(modelsJson) { ModelOption.decode(modelsJson) }
    // Credentials must not enter saved-instance state, even when the editor survives rotation.
    var secret by remember(config.profileId) { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    var validation by remember { mutableStateOf<String?>(null) }
    BackHandler(enabled = LocalNavigationActive.current) { if (!busy) onBack() }
    Column(Modifier.fillMaxSize().testTag("provider-editor")) {
        PageHeader(if (config.profileId.isEmpty()) "添加供应商" else "编辑供应商", onBack = onBack, backEnabled = !busy)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(AppLayout.gutter),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Responses API", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(name, { name = it; validation = null }, label = { Text("供应商名称") },
                placeholder = { Text("可选，默认使用域名") }, singleLine = true,
                enabled = !busy, modifier = Modifier.fillMaxWidth(), shape = AppLayout.inputShape)
            OutlinedTextField(url, {
                if (url.trim().trimEnd('/') != it.trim().trimEnd('/')) modelsJson = "[]"
                url = it; validation = null
            }, label = { Text("API 地址") },
                placeholder = { Text("https://api.example.com/v1") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                enabled = !busy, modifier = Modifier.fillMaxWidth(), shape = AppLayout.inputShape)
            OutlinedTextField(secret, { secret = it; validation = null }, label = { Text("API key") },
                placeholder = { Text(if (config.hasKey && url.trim().trimEnd('/') == config.baseUrl) "留空保留已保存密钥" else "输入密钥") },
                singleLine = true, visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = { TextButton(onClick = { visible = !visible }, enabled = !busy) { Text(if (visible) "隐藏" else "显示") } },
                enabled = !busy, modifier = Modifier.fillMaxWidth(), shape = AppLayout.inputShape)
            // A different address/key gets a fresh request scope; old results never enter the new form.
            // Request/search state stays in memory; only the public model list is saved above.
            key(config.profileId, url, secret) {
                ProviderModelPicker(models, !busy, onFetch = { onFetchModels(url, secret) },
                    onModelsChange = { modelsJson = ModelOption.encode(it); validation = null })
            }
            (validation ?: error)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Button(enabled = !busy, modifier = Modifier.fillMaxWidth().padding(AppLayout.gutter), onClick = {
            try {
                val address = ProviderConfig.validateBaseUrl(url)
                val catalog = ProviderConfig.validateModels(models)
                val next = ProviderConfig.validate(address, catalog.first().id)
                val label = ProviderConfig.validateName(name)
                ProviderConfig.resolveKey(config, next, secret) { "saved" }
                validation = null
                onSave(label, next.baseUrl, catalog, secret)
            } catch (e: IllegalArgumentException) { validation = e.message }
        }) { Text("保存并使用") }
    }
}

@Composable
internal fun ProviderManagerPage(providers: List<ProviderConfig>, active: ProviderConfig, enabled: Boolean,
    busy: Boolean, error: String?, onBack: () -> Unit, onClearError: () -> Unit,
    onSelect: (String?) -> Unit, onSave: (String?, String, String, List<ModelOption>, String, () -> Unit) -> Unit,
    onDelete: (String, () -> Unit) -> Unit,
    onFetchModels: suspend (String?, String, String) -> List<ModelOption>,
    headerActions: @Composable RowScope.() -> Unit,
    officialContent: @Composable () -> Unit) {
    // Only navigation/public form fields are saved. An empty id denotes a new provider.
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<ProviderConfig?>(null) }
    val listState = rememberLazyListState()
    BackHandler(enabled = busy && LocalNavigationActive.current) { }
    NavigationTransition(editingId ?: "provider-list", depth = { if (it == "provider-list") 0 else 1 }) { page ->
        val editing = if (page == "provider-list") null else if (page.isEmpty()) ProviderConfig() else providers.find { it.profileId == page }
        if (editing != null) {
            key(editing.profileId) {
                ProviderEditorPage(editing, busy || !enabled, error,
                    onBack = { onClearError(); editingId = null },
                    onSave = { name, url, models, secret ->
                        onSave(editing.profileId.ifBlank { null }, name, url, models, secret) { editingId = null }
                    }, onFetchModels = { url, secret -> onFetchModels(editing.profileId.ifBlank { null }, url, secret) })
            }
        } else {
            Column(Modifier.fillMaxSize().testTag("provider-manager")) {
                PageHeader("账户与模型", onBack = onBack, backEnabled = !busy, actions = headerActions)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (error != null && deleting == null) Text(error, Modifier.padding(horizontal = AppLayout.gutter), color = MaterialTheme.colorScheme.error)
                LazyColumn(Modifier.weight(1f).testTag("provider-list"), state = listState, contentPadding = PaddingValues(bottom = 8.dp)) {
                    item(key = "official") {
                        Column(Modifier.fillMaxWidth().testTag("provider-official")) {
                            SettingsSectionTitle("官方账户") {
                                TextButton(onClick = { onClearError(); onSelect(null) }, enabled = enabled && active.enabled,
                                    colors = ButtonDefaults.textButtonColors(disabledContentColor =
                                        if (!active.enabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)),
                                    contentPadding = PaddingValues(horizontal = 4.dp)) {
                                    if (!active.enabled) {
                                        LucideIcon(R.drawable.lucide_check, size = 16.dp)
                                        Spacer(Modifier.width(4.dp))
                                    }
                                    Text(if (active.enabled) "使用官方账户" else "当前使用")
                                }
                            }
                            SettingsGroup { officialContent() }
                        }
                    }
                    item(key = "third-party-header") {
                        SettingsSectionTitle("第三方API") {
                            TextButton(onClick = { onClearError(); editingId = "" }, enabled = enabled,
                                contentPadding = PaddingValues(horizontal = 4.dp)) {
                                LucideIcon(R.drawable.lucide_plus, size = 18.dp)
                                Spacer(Modifier.width(6.dp))
                                Text("添加供应商")
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                    }
                    if (providers.isEmpty()) item(key = "providers-empty") {
                        SettingsCard(Modifier.padding(horizontal = AppLayout.gutter)) {
                            Text("尚未添加供应商", Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    itemsIndexed(providers, key = { _, provider -> provider.profileId }) { index, provider ->
                        SettingsCard(Modifier.padding(horizontal = AppLayout.gutter).testTag("provider-${provider.profileId}"),
                            first = index == 0, last = index == providers.lastIndex) {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(provider.label, Modifier.weight(1f), fontWeight = FontWeight.SemiBold,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    TextButton(onClick = { onClearError(); onSelect(provider.profileId) }, enabled = enabled && provider.profileId != active.profileId,
                                        colors = ButtonDefaults.textButtonColors(disabledContentColor =
                                            if (provider.profileId == active.profileId) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)),
                                        contentPadding = PaddingValues(horizontal = 4.dp)) {
                                        if (provider.profileId == active.profileId) {
                                            LucideIcon(R.drawable.lucide_check, size = 16.dp)
                                            Spacer(Modifier.width(4.dp))
                                        }
                                        Text(if (provider.profileId == active.profileId) "当前使用" else "使用")
                                    }
                                }
                                Text(provider.baseUrl, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, overflow = TextOverflow.Ellipsis)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("${provider.availableModels.size} 个可用模型", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    TextButton(onClick = { onClearError(); editingId = provider.profileId }, enabled = enabled,
                                        contentPadding = PaddingValues(horizontal = 6.dp)) { Text("编辑") }
                                    TextButton(onClick = { onClearError(); deleting = provider }, enabled = enabled,
                                        contentPadding = PaddingValues(horizontal = 6.dp)) { Text("删除", color = MaterialTheme.colorScheme.error) }
                                }
                            }
                            if (index != providers.lastIndex) HorizontalDivider(Modifier.padding(horizontal = 12.dp),
                                color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }
    }
    deleting?.let { config ->
        AlertDialog(onDismissRequest = { if (!busy) deleting = null }, title = { Text("删除供应商？") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("删除「${config.label}」及其保存的密钥。" +
                    if (config.profileId == active.profileId) "当前将切回官方账户，历史会话和项目文件保留。" else "历史会话和项目文件保留。")
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            } },
            confirmButton = { TextButton(enabled = enabled, onClick = { onDelete(config.profileId) { deleting = null } }) { Text("确认删除") } },
            dismissButton = { TextButton(enabled = !busy, onClick = { deleting = null }) { Text("取消") } })
    }
}
