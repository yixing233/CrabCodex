package dev.codex.android

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag

/** Runtime permission presets; a new choice applies from the next turn. */
@Composable
internal fun ApprovalModeSetting(selected: ApprovalMode, enabled: Boolean, onSelect: (ApprovalMode) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val interactive = enabled && LocalNavigationActive.current
    LaunchedEffect(interactive) { if (!interactive) expanded = false }
    Box(Modifier.fillMaxWidth()) {
        SettingsEntryRow(R.drawable.lucide_settings_2, "运行权限", selected.label, enabled = interactive,
            modifier = Modifier.testTag("approval-mode-setting"), trailingIcon = R.drawable.lucide_chevron_down,
            onClick = { expanded = true })
        AppDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false },
            modifier = Modifier.testTag("approval-mode-menu")) {
            ApprovalMode.entries.forEach { mode ->
                AppMenuItem(mode.label, selected = mode == selected, selectedDescription = "当前",
                    enabled = interactive, modifier = Modifier.testTag("approval-mode-${mode.id}"),
                    onClick = {
                        expanded = false
                        if (mode != selected) onSelect(mode)
                    })
            }
        }
    }
}
