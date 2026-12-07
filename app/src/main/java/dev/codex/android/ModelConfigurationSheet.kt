package dev.codex.android

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ModelConfigurationSheet(model: ModelOption, onDismiss: () -> Unit, onSave: (ModelOption) -> Unit) {
    var context by rememberSaveable(model.id) { mutableStateOf(ModelConfiguration.tokenText(model.contextWindow)) }
    var output by rememberSaveable(model.id) { mutableStateOf(ModelConfiguration.tokenText(model.maxOutputTokens)) }
    var efforts by rememberSaveable(model.id) { mutableStateOf(ModelSelection.efforts(model).filter { it in ModelSelection.configurableEfforts }) }
    var modalities by rememberSaveable(model.id) { mutableStateOf(model.inputModalities ?: listOf("text")) }
    var error by remember { mutableStateOf<String?>(null) }
    AppBottomSheet(onDismiss = onDismiss, title = "模型配置", actions = {
        TextButton(onClick = {
            context = ""; output = ""; efforts = ModelSelection.customEfforts
            modalities = listOf("text"); error = null
        }) { Text("重置") }
    }) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
            .padding(horizontal = AppLayout.gutter).padding(bottom = 8.dp).testTag("model-configuration"),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(model.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2,
                overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(context, { context = it; error = null }, label = { Text("上下文窗口") },
                    placeholder = { Text("默认 · 如 256K") }, singleLine = true, shape = AppLayout.inputShape,
                    modifier = Modifier.weight(1f).testTag("model-context-window"))
                OutlinedTextField(output, { output = it; error = null }, label = { Text("最大输出") },
                    placeholder = { Text("默认 · 如 64K") }, singleLine = true, shape = AppLayout.inputShape,
                    modifier = Modifier.weight(1f).testTag("model-max-output"))
            }
            Text("思考等级", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
                ModelSelection.configurableEfforts.forEach { effort ->
                    ConfigurationChip(ModelSelection.label(effort), effort in efforts, "model-effort-$effort") {
                        efforts = if (effort in efforts) efforts - effort else efforts + effort; error = null
                    }
                }
            }
            Text("输入模态", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
                ConfigurationChip("文本", true, "model-modality-text", enabled = false) {}
                listOf("image" to "图片", "audio" to "音频").forEach { (modality, title) ->
                    ConfigurationChip(title, modality in modalities, "model-modality-$modality") {
                        modalities = if (modality in modalities) modalities - modality else modalities + modality
                    }
                }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onDismiss) { Text("取消") }
                Button(onClick = {
                    try {
                        val levels = ModelSelection.configurableEfforts.filter { it in efforts }
                        val next = ModelConfiguration.validate(model.copy(contextWindow = ModelConfiguration.parseTokens(context),
                            maxOutputTokens = ModelConfiguration.parseTokens(output), efforts = levels,
                            inputModalities = ModelConfiguration.modalities.filter { it == "text" || it in modalities }, configured = true))
                        onSave(next.copy(defaultEffort = ModelSelection.effort(next, model.defaultEffort)))
                    } catch (failure: IllegalArgumentException) { error = failure.message }
                }, modifier = Modifier.weight(1f).testTag("model-config-save")) { Text("保存模型配置") }
            }
        }
    }
}

@Composable
private fun ConfigurationChip(title: String, selected: Boolean, tag: String, enabled: Boolean = true, onClick: () -> Unit) {
    FilterChip(selected = selected, enabled = enabled, onClick = onClick, shape = androidx.compose.foundation.shape.CircleShape,
        label = { Text(title) }, modifier = Modifier.testTag(tag),
        colors = FilterChipDefaults.filterChipColors(disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
            disabledLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            disabledSelectedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
        leadingIcon = { LucideIcon(if (selected) R.drawable.lucide_check else R.drawable.lucide_plus, size = 14.dp) })
}
