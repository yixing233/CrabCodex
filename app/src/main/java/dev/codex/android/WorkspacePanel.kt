package dev.codex.android

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color

internal enum class WorkspaceSurface(val depth: Int, val title: String, val icon: Int) {
    MAIN(0, "", 0), TOOLS(1, "工具", R.drawable.lucide_panel_right),
    CHANGES(2, "变更", R.drawable.lucide_file_diff), TERMINAL(2, "终端", R.drawable.lucide_terminal),
    BROWSER(2, "浏览器", R.drawable.lucide_globe)
}

internal data class WorkspaceTab(
    val key: String,
    val title: String,
    val detail: String? = null,
    val icon: Int,
    val number: Int? = null,
    val tag: String,
)

/** Full-width side panel shell; its content owns the space below the toolbar. */
@Composable
internal fun WorkspaceSidePanel(page: WorkspaceSurface, title: String, tabs: List<WorkspaceTab>, activeKey: String?,
    onSelectTab: (WorkspaceTab) -> Unit, onNewTerminal: () -> Unit, onNewBrowser: () -> Unit,
    canCreateTerminal: Boolean, canCreateBrowser: Boolean, onClosePage: (() -> Unit)?,
    onClose: () -> Unit, onBack: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    val toggleExpanded = { creating = false; expanded = !expanded }
    val selectTab = { tab: WorkspaceTab -> creating = false; expanded = false; onSelectTab(tab) }
    val createTerminal = { creating = false; expanded = false; onNewTerminal() }
    val createBrowser = { creating = false; expanded = false; onNewBrowser() }
    Surface(Modifier.fillMaxSize().testTag("workspace-side-panel").semantics { paneTitle = page.title },
        color = MaterialTheme.colorScheme.background) {
        Column {
            Surface(color = MaterialTheme.colorScheme.surface) {
                Row(Modifier.fillMaxWidth().heightIn(min = AppLayout.toolbar)
                    .padding(start = if (onBack == null) AppLayout.gutter else 4.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (onBack != null) IconButton(onClick = onBack) {
                        LucideIcon(R.drawable.lucide_chevron_left, "返回工具", size = 22.dp)
                    }
                    Text(title, Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    onClosePage?.let { closePage ->
                        IconButton(onClick = closePage) {
                            LucideIcon(R.drawable.lucide_x, "关闭${page.title}标签", size = 20.dp)
                        }
                    }
                    IconButton(onClick = onClose) {
                        LucideIcon(R.drawable.lucide_panel_right, "关闭侧栏", size = 22.dp)
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                Row(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxHeight(), content = content)
                    VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    WorkspaceToolTabs(tabs, activeKey, selectTab, createTerminal, createBrowser,
                        canCreateTerminal, canCreateBrowser, false, creating && !expanded, { creating = it }, toggleExpanded,
                        Modifier.width(48.dp).fillMaxHeight().semantics { if (expanded) hideFromAccessibility() })
                }
                if (expanded) {
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.28f))
                        .clickable { creating = false; expanded = false })
                    Surface(Modifier.align(Alignment.CenterEnd).width(184.dp).fillMaxHeight().testTag("workspace-tabs-drawer"),
                        shape = RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow, tonalElevation = 6.dp, shadowElevation = 12.dp) {
                        WorkspaceToolTabs(tabs, activeKey, selectTab, createTerminal, createBrowser,
                            canCreateTerminal, canCreateBrowser, true, creating && expanded, { creating = it }, toggleExpanded,
                            Modifier.fillMaxSize())
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkspaceToolTabs(tabs: List<WorkspaceTab>, activeKey: String?, onSelect: (WorkspaceTab) -> Unit,
    onNewTerminal: () -> Unit, onNewBrowser: () -> Unit, canCreateTerminal: Boolean, canCreateBrowser: Boolean,
    expanded: Boolean, creating: Boolean, onCreating: (Boolean) -> Unit, onToggle: () -> Unit, modifier: Modifier) {
    val suffix = if (expanded) "-drawer" else ""
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = modifier) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(vertical = 2.dp).testTag(if (expanded) "workspace-tabs-drawer-content" else "workspace-tool-tabs"),
            verticalArrangement = Arrangement.spacedBy(2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            IconButton(onClick = onToggle, modifier = Modifier.size(48.dp).testTag("workspace-tabs-toggle$suffix")) {
                LucideIcon(if (expanded) R.drawable.lucide_chevron_right else R.drawable.lucide_chevron_left,
                    if (expanded) "收起标签栏" else "展开标签栏", size = 20.dp)
            }
            HorizontalDivider(Modifier.width(if (expanded) 168.dp else 32.dp), color = MaterialTheme.colorScheme.outlineVariant)
            tabs.forEach { tab ->
                WorkspaceTabIcon(tab, expanded, tab.key == activeKey, suffix) { onSelect(tab) }
            }
            AppMenuAnchor { captureAnchor ->
                Surface(onClick = { captureAnchor(); onCreating(true) }, shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().height(42.dp).testTag("workspace-new-tab$suffix")) {
                    Row(Modifier.fillMaxSize().padding(horizontal = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                        LucideIcon(R.drawable.lucide_plus, "新建标签", size = 22.dp)
                        if (expanded) {
                            Spacer(Modifier.width(12.dp))
                            Text("新建", fontSize = 14.sp, maxLines = 1)
                        }
                    }
                }
                AppDropdownMenu(expanded = creating, onDismissRequest = { onCreating(false) },
                    modifier = Modifier.testTag("workspace-create-menu$suffix")) {
                    AppMenuItem("新建终端", icon = R.drawable.lucide_terminal, enabled = canCreateTerminal,
                        onClick = { onCreating(false); onNewTerminal() }, modifier = Modifier.testTag("workspace-new-terminal$suffix"))
                    AppMenuItem("新建浏览器网页", icon = R.drawable.lucide_globe, enabled = canCreateBrowser,
                        onClick = { onCreating(false); onNewBrowser() }, modifier = Modifier.testTag("workspace-new-browser-tab$suffix"))
                }
            }
        }
    }
}

@Composable
private fun WorkspaceTabIcon(tab: WorkspaceTab, expanded: Boolean, active: Boolean, suffix: String, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(12.dp),
        color = if (active) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = if (active) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().height(42.dp).testTag(tab.tag + suffix).semantics {
            selected = active
            contentDescription = "切换${tab.title}"
            role = Role.Tab
        }) {
        Row(Modifier.fillMaxSize().padding(horizontal = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                LucideIcon(tab.icon, size = 22.dp)
                if (!expanded) tab.number?.let {
                    Text(it.toString(), Modifier.align(Alignment.BottomEnd).offset(x = 7.dp, y = 7.dp), fontSize = 10.sp)
                }
            }
            if (expanded) {
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(tab.title, Modifier.testTag("workspace-tab-title-${tab.key}"), fontSize = 14.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    tab.detail?.takeIf { it.isNotBlank() }?.let { detail ->
                        Text(detail, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
internal fun WorkspaceTools(onOpenChanges: () -> Unit, onOpenTerminal: () -> Unit, onOpenBrowser: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(AppLayout.gutter),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        WorkspaceToolCard("变更", "查看当前会话的文件改动", R.drawable.lucide_file_diff, "tools-changes-card", onOpenChanges)
        WorkspaceToolCard("终端", "运行命令并查看输出", R.drawable.lucide_terminal, "tools-terminal-card", onOpenTerminal)
        WorkspaceToolCard("浏览器", "浏览网页，与 AI 共用页面", R.drawable.lucide_globe, "tools-browser-card", onOpenBrowser)
    }
}

@Composable
private fun WorkspaceToolCard(title: String, description: String, icon: Int, tag: String, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth().testTag(tag),
        shape = AppLayout.cardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface)) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            LucideIcon(icon, size = 20.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(description, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(6.dp))
            LucideIcon(R.drawable.lucide_chevron_right, size = 18.dp)
        }
    }
}

@Composable
internal fun ChangesPanel(s: CodexState) {
    val changes = s.items.filter { it.kind == "fileChange" }
    Box(Modifier.fillMaxSize().testTag("changes-page")) {
        if (changes.isEmpty()) Box(Modifier.fillMaxSize().padding(AppLayout.gutter), contentAlignment = Alignment.Center) {
            Text("当前会话暂无变更", style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else key(s.threadId) {
            ChatTimeline(changes, Modifier.fillMaxSize(), showLatestButton = false, followInitially = false)
        }
    }
}
