package dev.codex.android

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler

private const val SEARCH_LIST = "search-provider-list"

@Composable
internal fun SearchSettingsPage(configs: List<SearchConfig>, enabled: Boolean, busy: Boolean, error: String?,
    onBack: () -> Unit, onClearError: () -> Unit, onSave: (SearchConfig, String, () -> Unit) -> Unit,
    onDelete: (SearchProvider, () -> Unit) -> Unit, onMove: (SearchProvider, Int) -> Unit) {
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    // The detail page owns Back while it is the active destination; a running save is never interrupted.
    BackHandler(enabled = editingId != null && LocalNavigationActive.current) { if (!busy) editingId = null }
    NavigationTransition(editingId ?: SEARCH_LIST, depth = { if (it == SEARCH_LIST) 0 else 1 }) { page ->
        if (page == SEARCH_LIST) SearchProviderList(configs, enabled && !busy, onBack, onMove) { provider ->
            onClearError(); editingId = provider.id
        } else SearchProviderEditor(SearchProvider.fromId(page), configs.find { it.provider.id == page } ?: SearchConfig(SearchProvider.fromId(page)),
            enabled && !busy, busy, error, onBack = { onClearError(); editingId = null },
            onSave = { next, secret -> onSave(next, secret) { editingId = null } },
            onDelete = { provider -> onDelete(provider) { editingId = null } })
    }
}

/** First-level page: every supported provider is one row, and its configuration lives one level deeper. */
@Composable
private fun SearchProviderList(configs: List<SearchConfig>, enabled: Boolean, onBack: () -> Unit,
    onMove: (SearchProvider, Int) -> Unit, onOpen: (SearchProvider) -> Unit) {
    val enabledCount = configs.count { it.enabled }
    val firstEnabled = configs.firstOrNull { it.enabled }?.provider
    Column(Modifier.fillMaxSize().testTag(SEARCH_LIST)) {
        PageHeader("联网搜索", onBack = onBack)
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            item(key = "status") {
                SettingsSectionTitle(if (enabledCount > 0) "按顺序尝试 $enabledCount 个供应商" else "尚未启用")
                Spacer(Modifier.height(4.dp))
            }
            itemsIndexed(configs, key = { _, config -> config.provider.id }) { index, config ->
                val provider = config.provider
                val status = when {
                    provider == firstEnabled -> "优先"
                    config.enabled -> "已启用"
                    config.hasKey -> "已配置"
                    else -> "未配置"
                }
                SettingsCard(Modifier.padding(horizontal = AppLayout.gutter), first = index == 0, last = index == configs.lastIndex) {
                Surface(onClick = { onOpen(provider) }, enabled = enabled, color = androidx.compose.ui.graphics.Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth().testTag("search-provider-${provider.id}")) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 14.dp, end = 8.dp, top = 2.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(provider.label, Modifier.weight(1f), fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(status, style = MaterialTheme.typography.bodyMedium,
                            color = if (config.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        IconButton(onClick = { onMove(provider, -1) }, enabled = enabled && index > 0,
                            modifier = Modifier.testTag("search-up-${provider.id}")) {
                            LucideIcon(R.drawable.lucide_arrow_up, "上移", size = 18.dp)
                        }
                        IconButton(onClick = { onMove(provider, 1) }, enabled = enabled && index < configs.lastIndex,
                            modifier = Modifier.testTag("search-down-${provider.id}")) {
                            Box(Modifier.rotate(180f)) { LucideIcon(R.drawable.lucide_arrow_up, "下移", size = 18.dp) }
                        }
                        LucideIcon(R.drawable.lucide_chevron_right, size = 18.dp)
                    }
                }
                if (index != configs.lastIndex) HorizontalDivider(Modifier.padding(horizontal = 14.dp), thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
}

/** Second-level page: one provider's switch, credential, endpoint and result count. */
@Composable
private fun SearchProviderEditor(provider: SearchProvider, saved: SearchConfig, enabled: Boolean, busy: Boolean, error: String?,
    onBack: () -> Unit, onSave: (SearchConfig, String) -> Unit, onDelete: (SearchProvider) -> Unit) {
    var address by rememberSaveable(provider.id, saved.endpoint) { mutableStateOf(saved.endpoint) }
    var count by rememberSaveable(provider.id, saved.maxResults) { mutableIntStateOf(saved.maxResults) }
    var searchEnabled by rememberSaveable(provider.id, saved.enabled) { mutableStateOf(saved.enabled) }
    // Credentials must not enter saved-instance state, even when the editor survives rotation.
    var secret by remember(provider.id) { mutableStateOf("") }
    var validation by remember(provider.id) { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().testTag("search-provider-editor")) {
        PageHeader(provider.label, onBack = onBack, backEnabled = !busy)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(AppLayout.gutter),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("启用联网搜索", Modifier.weight(1f), fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                Switch(searchEnabled, { searchEnabled = it; validation = null }, enabled = enabled,
                    modifier = Modifier.testTag("search-enabled"))
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            OutlinedTextField(address, { address = it; validation = null }, label = { Text("搜索 API 端点") },
                placeholder = { Text(provider.endpoint) }, singleLine = true, enabled = enabled,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth().testTag("search-endpoint"), shape = AppLayout.inputShape)
            TextButton(onClick = { address = provider.endpoint; validation = null }, enabled = enabled,
                contentPadding = PaddingValues(horizontal = 4.dp)) { Text("恢复默认端点") }
            OutlinedTextField(secret, { secret = it; validation = null }, label = { Text("API key") },
                placeholder = { Text(if (saved.hasKey && address.trim() == saved.endpoint) "留空保留已保存密钥" else "输入搜索供应商密钥") },
                singleLine = true, enabled = enabled, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth().testTag("search-key"), shape = AppLayout.inputShape)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("默认结果数量：$count", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface)
                TextButton(onClick = { count--; validation = null }, enabled = enabled && count > 1,
                    modifier = Modifier.testTag("search-count-less")) { Text("−") }
                TextButton(onClick = { count++; validation = null }, enabled = enabled && count < 10,
                    modifier = Modifier.testTag("search-count-more")) { Text("+") }
            }
            (validation ?: error)?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("search-error")) }
            if (saved.hasKey) TextButton(onClick = { deleting = true }, enabled = enabled,
                modifier = Modifier.testTag("search-delete")) { Text("删除此供应商配置", color = MaterialTheme.colorScheme.error) }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Button(enabled = enabled, modifier = Modifier.fillMaxWidth().padding(AppLayout.gutter).testTag("search-save"), onClick = {
            try {
                val next = SearchConfig.validate(SearchConfig(provider, searchEnabled, address, count))
                SearchConfig.resolveKey(saved, next, secret) { "saved" }
                validation = null
                onSave(next, secret)
            } catch (e: IllegalArgumentException) { validation = e.message }
        }) { Text(if (searchEnabled) "保存并启用" else "保存配置") }
    }
    if (deleting) AlertDialog(onDismissRequest = { deleting = false }, title = { Text("删除 ${provider.label} 配置？") },
        text = { Text("端点和密钥将被删除，该供应商不再参与搜索。") },
        confirmButton = { TextButton(enabled = enabled, onClick = { deleting = false; secret = ""; onDelete(provider) }) { Text("删除") } },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text("取消") } })
}
