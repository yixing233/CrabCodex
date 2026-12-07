package dev.codex.android

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import org.json.JSONArray
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { CodexTheme { CodexApp() } }
        BrowserRuntime.get(this)
    }
    override fun onDestroy() { BrowserRuntime.release(this); super.onDestroy() }
}

@Composable
internal fun CodexTheme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme()) darkColorScheme(
        primary = Color(0xFFE4E4E7), onPrimary = Color(0xFF202023), secondary = Color(0xFFB7B7BD),
        background = Color(0xFF141416), surface = Color(0xFF141416), surfaceVariant = Color(0xFF28282B),
        onSurface = Color(0xFFE8E8EB), onBackground = Color(0xFFE8E8EB), onSurfaceVariant = Color(0xFFA8A8B0),
        outline = Color(0xFF85858E), outlineVariant = Color(0xFF343439), secondaryContainer = Color(0xFF36363C), onSecondaryContainer = Color(0xFFF1F1F4),
        // Tonal elevation: each surfaceContainer* step reads as a distinct flat layer, no shadows needed.
        surfaceContainerLowest = Color(0xFF101012), surfaceContainerLow = Color(0xFF202023),
        surfaceContainer = Color(0xFF252528), surfaceContainerHigh = Color(0xFF2B2B2F), surfaceContainerHighest = Color(0xFF35353A),
    ) else lightColorScheme(
        primary = Color(0xFF363638), onPrimary = Color.White, secondary = Color(0xFF66666F),
        background = Color(0xFFF5F5F7), surface = Color(0xFFF5F5F7), surfaceVariant = Color(0xFFEDEDF0),
        onSurface = Color(0xFF262628), onBackground = Color(0xFF262628), onSurfaceVariant = Color(0xFF707078),
        outline = Color(0xFF8C8C94), outlineVariant = Color(0xFFE1E1E5),
        secondaryContainer = Color(0xFFE7E7EC), onSecondaryContainer = Color(0xFF303036),
        // Tonal elevation: each surfaceContainer* step reads as a distinct flat layer, no shadows needed.
        surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFCFCFD),
        surfaceContainer = Color.White, surfaceContainerHigh = Color(0xFFF0F0F3), surfaceContainerHighest = Color(0xFFE9E9EE),
    )
    MaterialTheme(colorScheme = colors, typography = AppTypography, shapes = AppShapes) {
        AppBackdropHost(content = content)
    }
}

@Composable
private fun CodexApp(vm: CodexViewModel = viewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val preparePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.begin() }
    val begin = {
        if (Build.VERSION.SDK_INT >= 33) preparePermission.launch(Manifest.permission.POST_NOTIFICATIONS) else vm.begin()
    }
    LaunchedEffect(Unit) { vm.connect(start = s.onboarded) }
    BackHandler(enabled = settingsOpen) { settingsOpen = false }
    CodexLayout(s, vm, onOpenSettings = { settingsOpen = true }, onOpenConversation = { settingsOpen = false },
        onClearError = vm::clearError) { openDrawer, openPanel ->
        NavigationTransition(settingsOpen, depth = { if (it) 1 else 0 }, retainState = true) { showSettings ->
            if (showSettings) Settings(s, vm, onMenu = openDrawer)
            else Workspace(s, vm, onSetup = { settingsOpen = true }, onProjects = openDrawer, onBegin = begin,
                onMenu = openDrawer, onOpenPanel = openPanel)
        }
    }
    s.login?.let { login ->
        AlertDialog(onDismissRequest = {}, title = { Text("登录 ChatGPT") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("在浏览器中输入设备码，完成后返回这里。")
                SelectionContainer { Text(login.code, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 26.sp) }
                Text(login.url, style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { copy(context, login.code) }) { Text("复制设备码") }
            }
        }, confirmButton = { Button(onClick = { openUrl(context, login.url, vm) }) { Text("打开登录页面") } },
            dismissButton = { TextButton(onClick = vm::cancelLogin, enabled = !s.busy) { Text("取消登录") } })
    }
    s.requests.firstOrNull()?.let { ApprovalDialog(it, s, vm) }
}

@Composable
internal fun CodexLayout(s: CodexState, vm: CodexViewModel, onOpenSettings: () -> Unit, onOpenConversation: () -> Unit,
    onClearError: () -> Unit,
    content: @Composable (onOpenDrawer: () -> Unit, onOpenPanel: (WorkspaceSurface) -> Unit) -> Unit) {
    var surface by rememberSaveable { mutableStateOf(WorkspaceSurface.MAIN) }
    var changesOpen by rememberSaveable { mutableStateOf(false) }
    var terminalId by rememberSaveable { mutableStateOf("") }
    val browser = BrowserRuntime.get(LocalContext.current)
    val browserState by browser.state.collectAsState()
    val terminalTabs by TerminalRuntime.tabs.collectAsState()
    val keyboard = LocalSoftwareKeyboardController.current
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val closeDrawer: () -> Unit = { scope.launch { drawerState.close() } }
    val openDrawer: () -> Unit = { scope.launch { drawerState.open() } }
    val closePanel = { keyboard?.hide(); surface = WorkspaceSurface.MAIN }
    val backPanel = { keyboard?.hide(); surface = if (surface.depth == 2) WorkspaceSurface.TOOLS else WorkspaceSurface.MAIN }
    val openTerminal: (TerminalTab) -> Unit = { tab ->
        keyboard?.hide()
        terminalId = tab.id
        surface = WorkspaceSurface.TERMINAL
        vm.startTerminal(tab.id)
    }
    val newTerminal: () -> Unit = {
        try { openTerminal(TerminalRuntime.create()) }
        catch (error: Exception) { vm.error(error.message ?: "终端创建失败") }
    }
    val newBrowser: () -> Unit = {
        try { browser.newTab(); browser.reportError(null); surface = WorkspaceSurface.BROWSER }
        catch (error: Exception) { browser.reportError(error.message) }
    }
    val openPanel: (WorkspaceSurface) -> Unit = {
        keyboard?.hide()
        when (it) {
            WorkspaceSurface.CHANGES -> changesOpen = true
            WorkspaceSurface.TERMINAL -> {
                val tab = terminalTabs.firstOrNull { current -> current.id == terminalId }
                    ?: terminalTabs.lastOrNull() ?: TerminalRuntime.create()
                openTerminal(tab)
            }
            WorkspaceSurface.BROWSER -> {
                browser.restore()
                if (browser.state.value.tabs.isEmpty()) browser.newTab()
            }
            else -> Unit
        }
        surface = it
    }
    val tabs = buildList {
        if (changesOpen) add(WorkspaceTab("changes", "变更", icon = R.drawable.lucide_file_diff, tag = "workspace-tab-changes"))
        terminalTabs.forEach { tab ->
            add(WorkspaceTab("terminal:${tab.id}", "终端 ${tab.number}", icon = R.drawable.lucide_terminal,
                number = tab.number, tag = "workspace-terminal-tab-${tab.id}"))
        }
        browserState.tabs.forEachIndexed { index, tab ->
            add(WorkspaceTab("browser:${tab.id}", "浏览器 ${index + 1}",
                detail = tab.title.takeUnless { it == "about:blank" } ?: "新标签",
                icon = R.drawable.lucide_globe, number = index + 1, tag = "workspace-browser-tab-${tab.id}"))
        }
    }
    val activeKey = when (surface) {
        WorkspaceSurface.CHANGES -> "changes"
        WorkspaceSurface.TERMINAL -> "terminal:$terminalId"
        WorkspaceSurface.BROWSER -> browserState.activeId?.let { "browser:$it" }
        else -> null
    }
    val panelTitle = when (surface) {
        WorkspaceSurface.TERMINAL -> terminalTabs.firstOrNull { it.id == terminalId }?.let { "终端 ${it.number}" } ?: "终端"
        WorkspaceSurface.BROWSER -> browserState.active?.title?.takeUnless { it == "about:blank" } ?: "浏览器"
        else -> surface.title
    }
    val closePage: (() -> Unit)? = when (surface) {
        WorkspaceSurface.CHANGES -> ({ changesOpen = false; surface = WorkspaceSurface.TOOLS })
        WorkspaceSurface.TERMINAL -> ({
            TerminalRuntime.close(terminalId)
            terminalId = ""
            surface = WorkspaceSurface.TOOLS
        })
        WorkspaceSurface.BROWSER -> ({
            browserState.activeId?.let(browser::closeTab)
            if (browser.state.value.tabs.isEmpty()) surface = WorkspaceSurface.TOOLS
        })
        else -> null
    }
    val selectTab: (WorkspaceTab) -> Unit = { tab ->
        keyboard?.hide()
        when {
            tab.key == "changes" -> surface = WorkspaceSurface.CHANGES
            tab.key.startsWith("terminal:") -> {
                terminalId = tab.key.removePrefix("terminal:")
                surface = WorkspaceSurface.TERMINAL
            }
            tab.key.startsWith("browser:") -> {
                browser.select(tab.key.removePrefix("browser:"))
                surface = WorkspaceSurface.BROWSER
            }
        }
    }
    ModalNavigationDrawer(drawerState = drawerState, gesturesEnabled = surface == WorkspaceSurface.MAIN, drawerContent = {
        AppDrawer(s, vm, onOpenSettings = { onOpenSettings(); closeDrawer() }, onOpenConversation = { onOpenConversation(); closeDrawer() })
    }) {
        Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
            Column(Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize().imePadding()) {
                s.error?.takeUnless { s.directoryDialogOpen }?.let { message ->
                    Surface(color = MaterialTheme.colorScheme.errorContainer) {
                        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(message, Modifier.weight(1f), color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium)
                            TextButton(onClick = onClearError) { Text("关闭") }
                        }
                    }
                }
                CompositionLocalProvider(LocalNavigationActive provides !drawerState.isOpen) {
                    NavigationTransition(surface != WorkspaceSurface.MAIN, depth = { if (it) 1 else 0 }, retainState = true) { panelOpen ->
                        if (!panelOpen) Box(Modifier.fillMaxSize().testTag("workspace-primary")) {
                                content(openDrawer, openPanel)
                        } else {
                            val panelPage = surface.takeUnless { it == WorkspaceSurface.MAIN } ?: WorkspaceSurface.TOOLS
                            WorkspaceSidePanel(panelPage, panelTitle, tabs, activeKey, selectTab, newTerminal, newBrowser,
                                TerminalRuntime.canCreate(), browserState.tabs.size < 8, closePage, closePanel,
                                onBack = if (panelPage == WorkspaceSurface.TOOLS) null else backPanel) {
                                val pageKey = when (panelPage) {
                                    WorkspaceSurface.TERMINAL -> "terminal:$terminalId"
                                    WorkspaceSurface.BROWSER -> "browser:${browserState.activeId}"
                                    else -> panelPage.name.lowercase()
                                }
                                NavigationTransition(pageKey, depth = { if (it == "tools") 1 else 2 },
                                    retainState = true, slide = false) { current ->
                                    when {
                                        current == "tools" -> WorkspaceTools(onOpenChanges = { openPanel(WorkspaceSurface.CHANGES) },
                                            onOpenTerminal = { openPanel(WorkspaceSurface.TERMINAL) },
                                            onOpenBrowser = { openPanel(WorkspaceSurface.BROWSER) })
                                        current == "changes" -> ChangesPanel(s)
                                        current.startsWith("terminal:") -> current.removePrefix("terminal:").let { id ->
                                            TerminalRuntime.get(id)?.let { session -> TerminalPanel(session, onStart = { vm.startTerminal(id) }) }
                                        }
                                        current.startsWith("browser:") -> BrowserPanel(browser)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    BackHandler(enabled = surface != WorkspaceSurface.MAIN) { backPanel() }
    LaunchedEffect(surface, terminalTabs, browserState.tabs) {
        if (surface == WorkspaceSurface.TERMINAL && terminalTabs.none { it.id == terminalId }) surface = WorkspaceSurface.TOOLS
        if (surface == WorkspaceSurface.BROWSER && browserState.tabs.isEmpty()) surface = WorkspaceSurface.TOOLS
    }
    // Registered after page handlers: an open drawer always consumes Back first.
    BackHandler(enabled = drawerState.isOpen) { closeDrawer() }
    if (s.directoryDialogOpen) ProjectlessDirectoryDialog(s, vm::saveProjectlessDirectory, vm::dismissProjectlessDirectory)
}

@Composable
private fun AppDrawer(s: CodexState, vm: CodexViewModel, onOpenSettings: () -> Unit, onOpenConversation: () -> Unit) {
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    // Per-project expand/collapse state, keyed by cwd; a project not yet touched defaults to
    // expanded only when it is the active one, mirroring which conversation is on screen.
    val expanded = remember { mutableStateMapOf<String, Boolean>() }
    fun isExpanded(cwd: String) = expanded[cwd] ?: (cwd == s.cwd)

    val groups = remember(s.projects, s.threads, s.cwd, s.projectless) {
        SidebarThreads.group(s.projects, s.threads, s.cwd, s.projectless)
    }
    val allProjects = groups.projects
    val byCwd = groups.byProject
    val filterText = query.trim()
    val visibleProjects = if (filterText.isBlank()) allProjects else allProjects.filter { project ->
        project.name.contains(filterText, true) || byCwd[project.cwd].orEmpty().any { it.title.contains(filterText, true) }
    }
    val recentThreads = groups.recent.filter { filterText.isBlank() || it.title.contains(filterText, true) }

    ModalDrawerSheet(drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.widthIn(max = 320.dp)) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.statusBarsPadding().fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("CrabCodex", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { searching = !searching; if (!searching) query = "" }) {
                    LucideIcon(R.drawable.lucide_search, if (searching) "关闭搜索" else "搜索项目或会话", size = 20.dp)
                }
                IconButton(onClick = { vm.newThread(); onOpenConversation() }, enabled = s.canChangeWorkspace,
                    modifier = Modifier.testTag("drawer-new-thread")) {
                    LucideIcon(R.drawable.lucide_square_pen, "新聊天", size = 20.dp)
                }
            }
            if (searching) OutlinedTextField(query, { query = it },
                Modifier.fillMaxWidth().padding(horizontal = AppLayout.gutter, vertical = 2.dp).testTag("drawer-search"), singleLine = true,
                placeholder = { Text("搜索项目或会话") }, leadingIcon = { LucideIcon(R.drawable.lucide_search, size = 18.dp) }, shape = AppLayout.inputShape)
            Column(Modifier.weight(1f).testTag("drawer-project-list").verticalScroll(rememberScrollState())) {
                HorizontalDivider(Modifier.padding(vertical = 5.dp, horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("项目", Modifier.weight(1f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    ProjectAddButton(s, vm, onAdded = onOpenConversation)
                }
                visibleProjects.forEach { project ->
                    key(project.cwd) {
                        val threadsHere = byCwd[project.cwd].orEmpty().filter {
                            filterText.isBlank() || project.name.contains(filterText, true) || it.title.contains(filterText, true)
                        }
                        ProjectNode(project, threadsHere, selectedThreadId = s.threadId,
                            showPath = allProjects.count { it.name == project.name } > 1,
                            expanded = filterText.isNotBlank() || isExpanded(project.cwd), onToggle = { expanded[project.cwd] = !isExpanded(project.cwd) },
                            canCreate = s.canChangeWorkspace, canSelect = s.canChangeWorkspace && s.connected,
                            onNewThreadHere = { vm.openProject(project); onOpenConversation() },
                            onSelectThread = { vm.select(it); onOpenConversation() })
                    }
                }
                if (filterText.isBlank() || recentThreads.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    HorizontalDivider(Modifier.padding(vertical = 5.dp, horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("最近", Modifier.weight(1f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        IconButton(onClick = { vm.refresh() }, enabled = s.connected && !s.busy, modifier = Modifier.size(32.dp)) {
                            LucideIcon(R.drawable.lucide_refresh_cw, "刷新会话", size = 16.dp)
                        }
                    }
                    recentThreads.forEach { thread ->
                        key(thread.id) {
                            ThreadRow(thread.title, selected = thread.id == s.threadId, indent = 16.dp, enabled = s.canChangeWorkspace && s.connected,
                                onClick = { vm.select(thread.id); onOpenConversation() })
                        }
                    }
                    if (recentThreads.isEmpty()) Text(
                        if (!s.connected) "连接本机环境后查看会话" else "暂无无项目会话",
                        Modifier.padding(horizontal = 16.dp, vertical = 4.dp), fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (s.projectless.directory.isBlank()) TextButton(onClick = vm::showProjectlessDirectory,
                        enabled = s.canChangeWorkspace, modifier = Modifier.padding(start = 12.dp)) { Text("配置无项目会话目录") }
                }
                // Pagination belongs to the entire tree: a page may contain only project chats.
                if (s.nextCursor != null) TextButton(onClick = { vm.refresh(true) },
                    enabled = s.connected && !s.busy && !s.connecting, modifier = Modifier.padding(start = 12.dp)) { Text("加载更多会话") }
                if (filterText.isNotBlank() && visibleProjects.isEmpty() && recentThreads.isEmpty()) Text("没有匹配的项目或会话",
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
            TextButton(onClick = onOpenSettings,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp)
                    .heightIn(min = AppLayout.row).testTag("drawer-settings").semantics { contentDescription = "设置" }) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    LucideIcon(R.drawable.lucide_settings_2, size = 18.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("设置")
                }
            }
            Spacer(Modifier.navigationBarsPadding().height(4.dp))
        }
    }
}

@Composable
private fun ProjectAddButton(s: CodexState, vm: CodexViewModel, onAdded: () -> Unit = {}) {
    var adding by rememberSaveable { mutableStateOf(false) }
    var creating by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    val complete = { adding = false; creating = false; name = ""; onAdded() }
    SharedFolderPicker(s.cwd, s.canChangeWorkspace, onSelected = { vm.useSharedProject(it, complete) },
        trigger = { pickerEnabled, chooseFolder ->
            AppMenuAnchor { captureAnchor ->
                IconButton(onClick = { captureAnchor(); vm.clearError(); adding = true }, enabled = pickerEnabled,
                    modifier = Modifier.size(36.dp)) { LucideIcon(R.drawable.lucide_plus, "添加项目", size = 18.dp) }
                AppDropdownMenu(expanded = adding, onDismissRequest = { adding = false },
                    modifier = Modifier.testTag("project-add-menu")) {
                    AppMenuItem("新建项目", icon = R.drawable.lucide_plus, enabled = s.canChangeWorkspace,
                        onClick = { vm.clearError(); adding = false; creating = true })
                    AppMenuItem("选择已有文件夹", icon = R.drawable.lucide_folder, enabled = pickerEnabled,
                        modifier = Modifier.testTag("shared-folder-picker"), onClick = { adding = false; chooseFolder() })
                }
            }
        })
    if (creating) AlertDialog(onDismissRequest = { if (!s.busy) creating = false },
        title = { Text("新建项目") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("项目名称") }, singleLine = true,
                    enabled = !s.busy, shape = AppLayout.inputShape)
                s.error?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(onClick = { vm.createProject(name, complete) }, enabled = name.isNotBlank() && s.canChangeWorkspace) {
                Text(if (s.busy) "创建中…" else "创建")
            }
        },
        dismissButton = { TextButton(onClick = { creating = false }, enabled = !s.busy) { Text("取消") } })
}

/** One collapsible project row in the drawer tree, with its conversations nested beneath when expanded. */
@Composable
private fun ProjectNode(project: LocalProject, threads: List<ChatThread>, selectedThreadId: String?, showPath: Boolean,
    expanded: Boolean, onToggle: () -> Unit, canCreate: Boolean, canSelect: Boolean,
    onNewThreadHere: () -> Unit, onSelectThread: (String) -> Unit) {
    val arrow by animateFloatAsState(if (expanded) 180f else 0f, tween(180), label = "Project arrow")
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp)
        .testTag("drawer-project-${project.name}")
        .clickable(role = Role.Button, onClick = onToggle).padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        LucideIcon(R.drawable.lucide_folder, size = 18.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f).padding(vertical = 3.dp)) {
            Text(project.name, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (showPath) Text(project.cwd.replaceFirst(EmbeddedRuntime.HOME, "~"), fontSize = 12.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = onNewThreadHere, enabled = canCreate, modifier = Modifier.size(28.dp)) {
            LucideIcon(R.drawable.lucide_plus, "在该项目中新建聊天", size = 14.dp)
        }
        Icon(painterResource(R.drawable.lucide_chevron_down), if (expanded) "收起" else "展开",
            Modifier.size(14.dp).rotate(arrow))
    }
    AnimatedVisibility(expanded, enter = expandVertically(tween(180)) + fadeIn(tween(160)),
        exit = shrinkVertically(tween(180)) + fadeOut(tween(120))) {
        Column {
            threads.forEach { thread ->
                key(thread.id) {
                    ThreadRow(thread.title, selected = thread.id == selectedThreadId, indent = 40.dp, enabled = canSelect && expanded, onClick = { onSelectThread(thread.id) })
                }
            }
        }
    }
}

/** A single selectable conversation row, used both nested under a project and in the flat "最近" list. */
@Composable
private fun ThreadRow(title: String, selected: Boolean, indent: Dp, enabled: Boolean, onClick: () -> Unit) {
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 36.dp) {
        Surface(onClick = onClick, enabled = enabled, color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
            shape = AppLayout.modelItemShape, modifier = Modifier.fillMaxWidth().padding(start = indent, end = 8.dp).heightIn(min = 36.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun Workspace(s: CodexState, vm: CodexViewModel, onSetup: () -> Unit, onProjects: () -> Unit,
    onBegin: () -> Unit, onMenu: () -> Unit, onOpenPanel: (WorkspaceSurface) -> Unit) {
    var contextSheet by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        FloatingSurface(Modifier.fillMaxWidth().padding(horizontal = AppLayout.gutter, vertical = 4.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically) {
                AppIconButton(onClick = onMenu, icon = R.drawable.lucide_menu, description = "菜单")
                Text(s.conversationTitle,
                    Modifier.weight(1f).padding(horizontal = 6.dp).testTag("conversation-title"),
                    fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (s.onboarded) AppIconButton(onClick = { onOpenPanel(WorkspaceSurface.TOOLS) },
                    icon = R.drawable.lucide_panel_right, description = "打开右侧栏")
            }
        }
        if (s.onboarded && (s.connecting || s.busy || s.activeTurn != null || !s.connected)) {
            val offline = !s.connected && !s.connecting
            Surface(Modifier.fillMaxWidth().padding(horizontal = AppLayout.gutter, vertical = 4.dp),
                shape = AppLayout.modelItemShape,
                color = if (offline) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer) {
                Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (s.connecting || s.busy || s.activeTurn != null) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                    else LucideIcon(R.drawable.lucide_refresh_cw, size = 14.dp)
                    Text(s.status, Modifier.weight(1f), fontSize = 13.sp)
                    if (offline) TextButton(onClick = { vm.connect() }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("重连") }
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (s.items.isEmpty()) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(AppLayout.gutter), verticalArrangement = Arrangement.Center) {
                    Text(when { s.connecting -> "正在准备 Codex"; !s.onboarded -> "在手机上，\n继续用 CrabCodex。"; else -> "今天想做些什么？" }, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp)
                    if (s.connecting && !s.onboarded) {
                        Spacer(Modifier.height(8.dp))
                        Text(s.status, style = MaterialTheme.typography.bodyMedium)
                    }
                    Spacer(Modifier.height(10.dp))
                    when {
                        s.connecting -> {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                        !s.onboarded -> {
                            Button(onClick = onBegin) { Text("开始使用") }
                        }
                        !s.connected -> {
                            Button(onClick = { vm.connect() }) { Text("重新连接") }
                            TextButton(onClick = onSetup) { Text("查看设置与诊断") }
                        }
                        !s.loggedIn -> {
                            Button(onClick = onSetup) { Text("登录账户") }
                            TextButton(onClick = onProjects) { Text("先准备项目") }
                        }
                        s.isProjectless && s.projectless.directory.isBlank() -> {
                            Text("选择会话存放目录，每个新会话会自动创建独立子目录。", style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(8.dp))
                            Button(onClick = vm::showProjectlessDirectory) { Text("配置无项目会话目录") }
                        }
                        else -> {
                            Surface(shape = AppLayout.cardShape, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                                Column {
                                    listOf(R.drawable.lucide_folder to "介绍这个项目的目录结构",
                                        R.drawable.lucide_wrench to "检查代码，找出最值得修复的问题",
                                        R.drawable.lucide_terminal to "运行测试并解释失败原因").forEachIndexed { index, (icon, prompt) ->
                                        if (index > 0) HorizontalDivider(Modifier.padding(start = 40.dp), color = MaterialTheme.colorScheme.outlineVariant)
                                        Surface(onClick = { vm.draft(prompt) }, color = Color.Transparent, modifier = Modifier.fillMaxWidth()) {
                                            Row(Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                                LucideIcon(icon, size = 16.dp)
                                                Text(prompt, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                            }
                                        }
                                    }
                                }
                            }
                            if (!s.consent) TextButton(onClick = onSetup) { Text("在设置中启用本机执行") }
                        }
                    }
                }
            } else {
                key(s.threadId) {
                    ChatTimeline(s.items, Modifier.fillMaxSize())
                }
            }
        }
        FloatingSurface(Modifier.fillMaxWidth().padding(horizontal = AppLayout.gutter, vertical = 6.dp)) {
            Column(Modifier.padding(start = 10.dp, end = 6.dp, top = 10.dp, bottom = 3.dp)) {
                BasicTextField(s.draft, vm::draft, Modifier.fillMaxWidth().padding(horizontal = 6.dp).heightIn(min = 28.dp).testTag("composer-input"),
                    enabled = s.connected, maxLines = 5, textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary), decorationBox = { input ->
                        Box { if (s.draft.isEmpty()) Text("描述任务，或继续追问…", style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant); input() }
                    })
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (s.onboarded) SelectionControls(s, vm, Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
                    if (s.metrics.hasData || s.displayMetrics.contextWindow > 0L) ContextRing(s.displayMetrics, onClick = { contextSheet = true })
                    if (s.activeTurn != null) AppIconButton(onClick = vm::stop, enabled = s.connected && !s.busy,
                        icon = R.drawable.lucide_square, description = "停止任务", filled = true)
                    else AppIconButton(onClick = vm::send, enabled = s.connected && !s.connecting && !s.modelsLoading && !s.busy && s.consent && s.draft.isNotBlank(),
                        icon = R.drawable.lucide_arrow_up, description = "发送", filled = true)
                }
            }
        }
        if (contextSheet) ContextSheet(s.displayMetrics, s.items, running = s.activeTurn != null) { contextSheet = false }
    }
}

@Composable
internal fun SelectionControls(s: CodexState, vm: CodexViewModel, modifier: Modifier = Modifier) {
    val options = ModelSelection.options(s.models,
        if (s.provider.enabled) s.recentModels.filter { id -> s.models.any { it.id == id } } else s.recentModels,
        s.model, s.modelCapabilities)
    val groups = listOf(ProviderModelGroup("", "官方账户", if (s.provider.enabled) emptyList() else options,
        if (s.provider.enabled) "" else s.model)) +
        s.providers.map { provider -> ProviderModelGroup(provider.profileId, provider.label,
            if (provider.profileId == s.provider.profileId) options.filter { option -> provider.availableModels.any { it.id == option.id } }
            else provider.availableModels, provider.model) }
    ModelControls(s.model, s.effort, options,
        enabled = !s.busy && !s.connecting && s.activeTurn == null && s.login == null,
        loading = s.modelsLoading, listError = s.modelsError, onRefresh = vm::refreshModels,
        onModel = vm::selectModel, onEffort = vm::selectEffort, modifier = modifier,
        groups = groups, profileId = s.provider.profileId,
        onProviderModel = { provider, model -> vm.selectProviderModel(provider.ifEmpty { null }, model) },
        onOfficial = { vm.selectProvider(null) })
}

private enum class SettingsRoute(val depth: Int) { ROOT(0), ACCOUNT(1), SEARCH(1), PROJECT(1), RUNTIME(1), ABOUT(1) }

@Composable
internal fun Settings(s: CodexState, vm: CodexViewModel, onMenu: () -> Unit) {
    var route by rememberSaveable { mutableStateOf(SettingsRoute.ROOT) }
    BackHandler(enabled = LocalNavigationActive.current && route != SettingsRoute.ROOT) {
        route = SettingsRoute.ROOT
    }
    NavigationTransition(route, depth = { it.depth }, retainState = true) { page ->
        when (page) {
            SettingsRoute.ROOT -> SettingsRoot(s, onOpen = { route = it }, onMenu = onMenu,
                onDirectory = vm::showProjectlessDirectory, onApprovalMode = vm::setApprovalMode)
            SettingsRoute.ACCOUNT -> AccountSettingsPage(s, vm, onBack = { vm.clearError(); route = SettingsRoute.ROOT })
            SettingsRoute.PROJECT -> ProjectSettingsPage(s, vm, onBack = { route = SettingsRoute.ROOT })
            SettingsRoute.RUNTIME -> RuntimeSettingsPage(s, vm, onBack = { route = SettingsRoute.ROOT })
            SettingsRoute.SEARCH -> SearchSettingsPage(s.searches,
                enabled = !s.busy && !s.connecting && s.activeTurn == null, busy = s.busy, error = s.error,
                onBack = { vm.clearError(); route = SettingsRoute.ROOT }, onClearError = vm::clearError,
                onSave = vm::saveSearch, onDelete = vm::deleteSearch, onMove = vm::moveSearch)
            SettingsRoute.ABOUT -> AboutSettingsPage(onBack = { route = SettingsRoute.ROOT })
        }
    }
}

@Composable
private fun SettingsRoot(s: CodexState, onOpen: (SettingsRoute) -> Unit, onMenu: () -> Unit, onDirectory: () -> Unit,
    onApprovalMode: (ApprovalMode) -> Unit) {
    Column(Modifier.fillMaxSize().testTag("settings-root-page").verticalScroll(rememberScrollState())) {
        PageHeader("设置", onMenu = onMenu)
        SettingsGroup(title = "通用") {
            SettingsEntryRow(R.drawable.lucide_user, "账户与模型", if (s.provider.enabled) s.provider.label else s.account,
                onClick = { onOpen(SettingsRoute.ACCOUNT) })
            HorizontalDivider(Modifier.padding(start = 48.dp), color = MaterialTheme.colorScheme.outlineVariant)
            SettingsEntryRow(R.drawable.lucide_folder, "项目管理",
                s.workspaceName,
                onClick = { onOpen(SettingsRoute.PROJECT) })
            HorizontalDivider(Modifier.padding(start = 48.dp), color = MaterialTheme.colorScheme.outlineVariant)
            SettingsEntryRow(R.drawable.lucide_message_square, "无项目会话目录",
                s.projectless.directory.replaceFirst(EmbeddedRuntime.HOME, "~").ifBlank { "未设置" },
                onClick = onDirectory, enabled = s.canChangeWorkspace)
        }
        SettingsGroup(title = "工具与运行") {
            SettingsEntryRow(R.drawable.lucide_search, "联网搜索",
                s.searches.count { it.enabled }.let { if (it > 0) "$it 个供应商" else "未启用" },
                onClick = { onOpen(SettingsRoute.SEARCH) })
            HorizontalDivider(Modifier.padding(start = 48.dp), color = MaterialTheme.colorScheme.outlineVariant)
            ApprovalModeSetting(s.approvalMode, enabled = !s.busy && !s.connecting, onSelect = onApprovalMode)
            HorizontalDivider(Modifier.padding(start = 48.dp), color = MaterialTheme.colorScheme.outlineVariant)
            SettingsEntryRow(R.drawable.lucide_terminal, "运行与诊断", if (s.connected) "Codex 已就绪" else s.status,
                onClick = { onOpen(SettingsRoute.RUNTIME) })
        }
        SettingsGroup(title = "应用") {
            SettingsEntryRow(R.drawable.lucide_info, "关于", BuildConfig.VERSION_NAME, onClick = { onOpen(SettingsRoute.ABOUT) })
        }
    }
}

@Composable
internal fun AccountSettingsPage(s: CodexState, vm: CodexViewModel, onBack: () -> Unit) {
    var apiDialog by remember { mutableStateOf(false) }
    val canChangeAccount = !s.busy && !s.connecting && !s.modelsLoading && s.activeTurn == null && s.login == null
    Box(Modifier.fillMaxSize().testTag("account-settings-page")) {
        ProviderManagerPage(s.providers, s.provider, enabled = canChangeAccount,
            busy = s.busy, error = s.error, onBack = onBack,
            onClearError = vm::clearError, onSelect = vm::selectProvider, onSave = vm::saveProvider, onDelete = vm::deleteProvider,
            onFetchModels = vm::fetchProviderModels,
            headerActions = {
                IconButton(onClick = { vm.refresh() }, enabled = s.connected && !s.busy) {
                    LucideIcon(R.drawable.lucide_refresh_cw, "刷新登录状态", size = 20.dp)
                }
            }, officialContent = {
                val canLogin = s.connected && canChangeAccount && !s.provider.enabled
                SettingsActionRow("ChatGPT 登录", enabled = canLogin, onClick = vm::login)
                HorizontalDivider(Modifier.padding(start = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
                SettingsActionRow("使用 OpenAI key 登录", enabled = canLogin, onClick = { apiDialog = true })
                if (!s.provider.enabled) Text(s.account, Modifier.padding(horizontal = 12.dp, vertical = AppLayout.tight),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            })
    }
    if (apiDialog) {
        var key by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { key = ""; apiDialog = false }, title = { Text("使用 API key 登录") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(key, { key = it }, label = { Text("API key") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), shape = AppLayout.inputShape)
            } }, confirmButton = { Button(onClick = { vm.loginApiKey(key); key = ""; apiDialog = false }, enabled = key.isNotBlank()) { Text("登录") } },
            dismissButton = { TextButton(onClick = { key = ""; apiDialog = false }) { Text("取消") } })
    }
}

@Composable
internal fun ProjectSettingsPage(s: CodexState, vm: CodexViewModel, onBack: () -> Unit) {
    val projects = remember(s.projects, s.threads, s.cwd, s.projectless) {
        SidebarThreads.group(s.projects, s.threads, s.cwd, s.projectless).projects
    }
    val currentProject = projects.filter { isWithinDirectory(s.cwd, it.cwd) }.maxByOrNull { it.cwd.length }?.cwd
    var consent by rememberSaveable(s.consent) { mutableStateOf(s.consent) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        PageHeader("项目管理", onBack = onBack) {
            TextButton(onClick = { vm.settings(s.cwd, consent) }, enabled = s.canChangeWorkspace,
                contentPadding = PaddingValues(horizontal = 8.dp)) { Text("保存") }
        }
        SettingsGroup {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("项目文件夹", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    Text("${projects.size} 个", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    ProjectAddButton(s, vm)
                }
                if (projects.isEmpty()) Text("添加文件夹后，可在这里或侧栏切换项目。", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            projects.forEach { project ->
                key(project.cwd) {
                    HorizontalDivider(Modifier.padding(start = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    Row(Modifier.fillMaxWidth().testTag("settings-project-${project.cwd}")
                        .selectable(selected = currentProject == project.cwd, enabled = s.canChangeWorkspace && LocalNavigationActive.current,
                            role = Role.RadioButton, onClick = { if (currentProject != project.cwd) vm.openProject(project) })
                        .padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        LucideIcon(R.drawable.lucide_folder, size = 18.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(project.name, style = MaterialTheme.typography.bodyMedium)
                            Text(project.cwd.replaceFirst(EmbeddedRuntime.HOME, "~"), style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (currentProject == project.cwd) {
                            Spacer(Modifier.width(6.dp))
                            LucideIcon(R.drawable.lucide_check, "当前项目", size = 18.dp)
                        }
                    }
                }
            }
        }
        SettingsGroup {
            SettingsToggleRow("启用本机执行", consent, { consent = it }, enabled = s.activeTurn == null)
        }
    }
}

@Composable
internal fun ProjectlessDirectoryDialog(s: CodexState, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var path by rememberSaveable(s.projectless.directory) {
        mutableStateOf(s.projectless.directory.replaceFirst(EmbeddedRuntime.HOME, "~").ifBlank { "~/chats" })
    }
    AlertDialog(onDismissRequest = { if (!s.busy) onDismiss() }, title = { Text("无项目会话目录") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("每个新会话会在此目录中创建独立子目录。更改后，新会话使用新目录，已有会话保留原位置。")
            OutlinedTextField(path, { path = it }, modifier = Modifier.fillMaxWidth().testTag("projectless-directory"),
                label = { Text("存放目录") }, supportingText = { Text("可选择手机文件夹，或填写应用内部路径") },
                singleLine = true, enabled = !s.busy, shape = AppLayout.inputShape)
            SharedFolderPicker(path, s.canChangeWorkspace, onSelected = { path = it })
            s.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        } },
        confirmButton = { Button(onClick = { onSave(path) }, enabled = path.isNotBlank() && s.canChangeWorkspace) { Text(if (s.busy) "保存中…" else "保存") } },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !s.busy) { Text("取消") } })
}

@Composable
private fun RuntimeSettingsPage(s: CodexState, vm: CodexViewModel, onBack: () -> Unit) {
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.connect() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        PageHeader("运行与诊断", onBack = onBack)
        SettingsGroup { SettingsInfoRow("状态", if (s.connected) "Codex 已就绪" else s.status) }
        if (s.connecting) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = AppLayout.gutter, vertical = 2.dp))
        SettingsGroup {
            SettingsActionRow("重新连接 Codex", enabled = !s.busy && !s.connecting && !s.connected, onClick = {
                if (Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS) else vm.connect()
            })
            HorizontalDivider(Modifier.padding(start = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
            SettingsActionRow("环境自检", enabled = s.runtimeReady && !s.busy && !s.connecting, onClick = vm::diagnostics)
            HorizontalDivider(Modifier.padding(start = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
            SettingsActionRow("查看日志", enabled = !s.busy, onClick = vm::readLog)
            if (s.connected) {
                HorizontalDivider(Modifier.padding(start = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
                SettingsActionRow("停止本机环境", enabled = s.activeTurn == null && !s.busy, destructive = true, onClick = vm::shutdown)
            }
        }
        if (s.diagnostics.isNotBlank()) SettingsGroup {
            Column(Modifier.padding(12.dp)) {
                SelectionContainer { Text(s.diagnostics, fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 19.sp) }
            }
        }
    }
}

@Composable
private fun AboutSettingsPage(onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        PageHeader("关于", onBack = onBack)
        SettingsGroup { SettingsInfoRow("版本", "CrabCodex ${BuildConfig.VERSION_NAME}") }
    }
}

/** A rounded card grouping related settings rows, the standard container for a multi-level settings page. */
@Composable
internal fun SettingsGroup(modifier: Modifier = Modifier, title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth()) {
        if (title != null) SettingsSectionTitle(title)
        SettingsCard(Modifier.padding(horizontal = AppLayout.gutter, vertical = 4.dp), content = content)
    }
}

@Composable
internal fun SettingsSectionTitle(title: String, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = AppLayout.gutter + 12.dp, end = AppLayout.gutter + 8.dp)
        .padding(top = 8.dp).heightIn(min = 28.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), fontSize = 13.sp, fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        actions()
    }
}

@Composable
internal fun SettingsCard(modifier: Modifier = Modifier, first: Boolean = true, last: Boolean = true,
    content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(),
        shape = remember(first, last) { ContinuousRoundedShape(22.dp, top = first, bottom = last) },
        color = MaterialTheme.colorScheme.surfaceContainer, contentColor = MaterialTheme.colorScheme.onSurface) {
        Column(content = content)
    }
}

/** A navigable row that drills into a settings sub-page. */
@Composable
internal fun SettingsEntryRow(icon: Int, title: String, value: String, enabled: Boolean = true,
    modifier: Modifier = Modifier, trailingIcon: Int = R.drawable.lucide_chevron_right, onClick: () -> Unit) {
    Surface(onClick = onClick, enabled = enabled, color = Color.Transparent, modifier = modifier.fillMaxWidth()) {
        Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = AppLayout.rowPadding), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Surface(shape = androidx.compose.foundation.shape.CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant) {
                Box(Modifier.size(30.dp), contentAlignment = Alignment.Center) { LucideIcon(icon, size = 17.dp) }
            }
            Text(title, Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(value, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 120.dp))
            LucideIcon(trailingIcon, size = 16.dp)
        }
    }
}

/** A plain tappable action inside a settings group (replaces a bare TextButton). */
@Composable
private fun SettingsActionRow(title: String, enabled: Boolean = true, destructive: Boolean = false, onClick: () -> Unit) {
    Surface(onClick = onClick, enabled = enabled, color = Color.Transparent, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = AppLayout.rowPadding), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), fontSize = 14.sp, color = when {
                destructive -> MaterialTheme.colorScheme.error
                enabled -> MaterialTheme.colorScheme.onSurface
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            })
        }
    }
}

/** A static label/value row for read-only settings information. */
@Composable
private fun SettingsInfoRow(title: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = AppLayout.rowPadding), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Text(value, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 180.dp))
    }
}

/** A row with a trailing switch for a boolean setting. */
@Composable
private fun SettingsToggleRow(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit, enabled: Boolean = true) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@Composable
internal fun PageHeader(title: String, onBack: (() -> Unit)? = null, onMenu: (() -> Unit)? = null, backEnabled: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = AppLayout.toolbar).padding(start = if (onBack != null || onMenu != null) 4.dp else AppLayout.gutter, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            IconButton(onClick = onBack, enabled = backEnabled) { LucideIcon(R.drawable.lucide_chevron_left, "返回", size = 22.dp) }
            Spacer(Modifier.width(4.dp))
        } else if (onMenu != null) {
            IconButton(onClick = onMenu) { LucideIcon(R.drawable.lucide_menu, "菜单", size = 22.dp) }
            Spacer(Modifier.width(4.dp))
        }
        Text(title, Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
        actions()
    }
}

@Composable
private fun ApprovalDialog(request: ServerRequest, s: CodexState, vm: CodexViewModel) {
    if (request.method == "mcpServer/elicitation/request") {
        val context = LocalContext.current
        McpElicitationDialog(request, s.connected, s.busy || s.connecting, onReconnect = vm::connect,
            onOpenUrl = { openUrl(context, it, vm) }, onRespond = { vm.respond(request, it) })
        return
    }
    val input = request.method.endsWith("requestUserInput")
    val questions = request.params.optJSONArray("questions")?.objects().orEmpty()
    val answers = remember(request.id) { mutableStateMapOf<String, String>() }
    AlertDialog(onDismissRequest = {}, title = { Text(if (input) "Codex 需要你的回答" else "确认本机操作") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (input) questions.forEach { q ->
                    Text(q.string("question"))
                    q.optJSONArray("options")?.objects()?.forEach { option ->
                        OutlinedButton(onClick = { answers[q.string("id")] = option.string("label") }, modifier = Modifier.fillMaxWidth()) {
                            Column { Text(option.string("label")); if (option.string("description").isNotBlank()) Text(option.string("description"), fontSize = 14.sp) }
                        }
                    }
                    OutlinedTextField(answers[q.string("id")].orEmpty(), { answers[q.string("id")] = it }, label = { Text("你的回答") }, modifier = Modifier.fillMaxWidth(), shape = AppLayout.inputShape)
                } else {
                    Text(if (request.method.contains("fileChange")) "Codex 请求修改文件。" else "Codex 请求在手机上执行操作。")
                    val item = s.items.find { it.id == request.params.string("itemId") }
                    SelectionContainer {
                        Text(listOf(request.params.string("command"), request.params.string("cwd"), request.params.string("reason"),
                            if (request.method.contains("fileChange")) item?.text.orEmpty() else "").filter(String::isNotBlank).joinToString("\n\n"),
                            fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                    }
                }
            }
        }, confirmButton = {
            if (!s.connected) Button(onClick = { vm.connect() }, enabled = !s.connecting) { Text("重新连接") }
            else Button(enabled = !s.busy && (!input || questions.all { !answers[it.string("id")].isNullOrBlank() }), onClick = {
                val result = if (input) json("answers" to json().apply {
                    questions.forEach { q -> put(q.string("id"), json("answers" to JSONArray().put(answers[q.string("id")]))) }
                }) else json("decision" to "accept")
                vm.respond(request, result)
            }) { Text(if (input) "发送回答" else "允许本次") }
        }, dismissButton = {
            if (!input) OutlinedButton(onClick = { vm.respond(request, json("decision" to "decline")) }, enabled = s.connected && !s.busy,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error)) { Text("拒绝") }
            else TextButton(onClick = vm::stop, enabled = s.connected && !s.busy && s.activeTurn != null) { Text("停止任务") }
        })
}

@Composable
internal fun LucideIcon(resource: Int, description: String? = null, size: Dp = 24.dp) {
    Icon(painterResource(resource), contentDescription = description, modifier = Modifier.size(size))
}

private fun copy(context: Context, text: String) {
    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("CrabCodex", text))
}
private fun openUrl(context: Context, url: String, vm: CodexViewModel) {
    try {
        val uri = Uri.parse(url)
        check(uri.scheme == "https") { "登录页面需要 HTTPS 地址" }
        context.startActivity(Intent(Intent.ACTION_VIEW, uri))
    } catch (e: Exception) { vm.error(e.message ?: "请安装浏览器后再打开此页面") }
}
