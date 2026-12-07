package dev.codex.android

import android.os.Bundle
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject

/** Included only with -PuiPreview=true, never in the bundled-runtime APK. */
class RenderPreviewActivity : ComponentActivity() {
    var messages by mutableStateOf(emptyList<ChatItem>())
    var following by mutableStateOf(false)
    private var sceneKey by mutableStateOf("markdown")
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        sceneKey = intent.getStringExtra("scene") ?: "markdown"
        following = sceneKey == "stream"
        messages = RenderFixtures.messages(sceneKey)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val scene = intent.getStringExtra("scene") ?: "markdown"
        sceneKey = scene
        following = scene == "stream"
        messages = RenderFixtures.messages(scene)
        setContent {
            CodexTheme {
                // The real app renders pages inside a themed Scaffold; this surface gives fixtures the same
                // background and content color so dark-mode previews show true text contrast.
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                if (sceneKey.startsWith("mcp-")) {
                    var result by remember { mutableStateOf<JSONObject?>(null) }
                    var opened by remember { mutableStateOf("") }
                    val params = if (sceneKey == "mcp-url") json("mode" to "url", "serverName" to "fixture", "message" to "完成网页确认",
                        "url" to "https://example.test/verify") else JSONObject("""{"mode":"form","serverName":"fixture","message":"确认工具输入","requestedSchema":{"type":"object","properties":{"name":{"type":"string","title":"名称","minLength":2},"count":{"type":"integer","title":"数量","default":2,"minimum":1}},"required":["name","count"]}}""")
                    Column(Modifier.fillMaxSize().systemBarsPadding()) {
                        Text(result?.toString().orEmpty(), Modifier.testTag("mcp-result"))
                        Text(opened, Modifier.testTag("mcp-opened-url"))
                    }
                    if (result == null) McpElicitationDialog(ServerRequest("fixture", "mcpServer/elicitation/request", params), true, false,
                        onReconnect = {}, onOpenUrl = { opened = it }, onRespond = { result = it })
                } else if (sceneKey == "search-settings") {
                    val vm: CodexViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
                    val state by vm.state.collectAsState()
                    Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                        SearchSettingsPage(state.searches, !state.busy, state.busy, state.error,
                            onBack = {}, onClearError = vm::clearError, onSave = vm::saveSearch, onDelete = vm::deleteSearch,
                            onMove = vm::moveSearch)
                    }
                } else if (sceneKey == "approval-mode") {
                    val vm: CodexViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
                    val state by vm.state.collectAsState()
                    Column(Modifier.fillMaxSize().systemBarsPadding()) {
                        Settings(state, vm, onMenu = {})
                    }
                } else if (sceneKey == "shared-folders") {
                    var path by rememberSaveable { mutableStateOf(intent.getStringExtra("folderPath").orEmpty()) }
                    Column(Modifier.fillMaxSize().systemBarsPadding().padding(16.dp)) {
                        Text("文件夹选择验证")
                        SharedFolderPicker(path, true, onSelected = { path = it })
                        Text(path, Modifier.fillMaxWidth().testTag("selected-folder"))
                    }
                } else if (sceneKey == "project-manager") {
                    val vm: CodexViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
                    val state by vm.state.collectAsState()
                    Column(Modifier.fillMaxSize().systemBarsPadding()) {
                        ProjectSettingsPage(state, vm, onBack = {})
                    }
                } else if (sceneKey == "provider-composer") {
                    val vm: CodexViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
                    val live by vm.state.collectAsState()
                    // Enable the real composer without launching the bundled runtime in UI fixtures.
                    val state = live.copy(connected = true, onboarded = true)
                    CodexLayout(state, vm, onOpenSettings = {}, onOpenConversation = {}, onClearError = vm::clearError) { openDrawer, openPanel ->
                        Workspace(state, vm, onSetup = {}, onProjects = openDrawer, onBegin = {}, onMenu = openDrawer, onOpenPanel = openPanel)
                    }
                } else if (sceneKey.startsWith("layout-")) {
                    val vm: CodexViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
                    val live by vm.state.collectAsState()
                    val s = RenderFixtures.layoutState().copy(directoryDialogOpen = live.directoryDialogOpen,
                        projectless = live.projectless, error = live.error, busy = live.busy, draft = live.draft,
                        items = RenderFixtures.messages(when (sceneKey) {
                            "layout-reading" -> "stream"
                            "layout-design" -> "markdown"
                            else -> "activity"
                        }))
                    // "layout-projects"/"layout-sessions" no longer have their own page: the project and
                    // session tree now lives inside the drawer itself, opened via the home screen's menu button.
                    var settingsOpen by rememberSaveable(sceneKey) { mutableStateOf(sceneKey == "layout-settings") }
                    BackHandler(enabled = settingsOpen) { settingsOpen = false }
                    CodexLayout(s, vm, onOpenSettings = { settingsOpen = true }, onOpenConversation = { settingsOpen = false },
                        onClearError = {}) { openDrawer, openPanel ->
                        NavigationTransition(settingsOpen, depth = { if (it) 1 else 0 }, retainState = true) { showSettings ->
                            if (showSettings) Settings(s, vm, onMenu = openDrawer)
                            else Workspace(s, vm, onSetup = { settingsOpen = true }, onProjects = openDrawer, onBegin = {},
                                onMenu = openDrawer, onOpenPanel = openPanel)
                        }
                    }
                } else {
                Scaffold(topBar = {
                    if (sceneKey !in setOf("provider", "providers")) Surface {
                        Text("回复渲染预览", Modifier.statusBarsPadding().fillMaxWidth().padding(18.dp), fontSize = 18.sp)
                    }
                }) { padding ->
                    key(sceneKey) {
                        if (sceneKey == "provider") {
                            val vm: CodexViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
                            var open by remember { mutableStateOf(true) }
                            var saved by remember { mutableStateOf("") }
                            Column(Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize().imePadding()) {
                                if (open) ProviderEditorPage(ProviderConfig(), false, null,
                                    onBack = { open = false }, onSave = { _, url, models, _ -> saved = "$url · ${models.joinToString { it.id }}"; open = false },
                                    onFetchModels = { url, key -> vm.fetchProviderModels(null, url, key) })
                                else Text(saved)
                            }
                        } else if (sceneKey == "providers") {
                            val vm: CodexViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
                            val state by vm.state.collectAsState()
                            var open by remember { mutableStateOf(true) }
                            BackHandler(enabled = open) { open = false }
                            Column(Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize().imePadding()) {
                                if (open) AccountSettingsPage(state, vm, onBack = { open = false })
                                else {
                                    Text("当前供应商：${state.provider.label}")
                                    Text("当前模型：${state.model}")
                                    SelectionControls(state, vm)
                                    TextButton(onClick = { open = true }) { Text("管理供应商") }
                                }
                            }
                        } else if (sceneKey == "models") {
                            var model by remember { mutableStateOf("gpt-6.1-sol") }
                            var effort by remember { mutableStateOf("high") }
                            var running by remember { mutableStateOf(false) }
                            val options = listOf(ModelOption("gpt-6.1-sol", "GPT-6.1 Sol", listOf("low", "medium", "high", "xhigh", "max", "ultra"), "high"),
                                ModelOption("vendor/fast", "Fast", listOf("low", "high"), "low"))
                            Column(Modifier.padding(padding).fillMaxSize().padding(16.dp)) {
                                ChatTimeline(RenderFixtures.messages("activity"), Modifier.weight(1f))
                                OutlinedTextField("继续检查项目", {}, modifier = Modifier.fillMaxWidth())
                                ModelControls(model, effort, ModelSelection.options(options, emptyList(), model), !running,
                                    onRefresh = {}, onModel = { model = it; effort = ModelSelection.effort(options.find { m -> m.id == it }, "") },
                                    onEffort = { effort = it })
                                TextButton(onClick = { running = !running }) { Text(if (running) "结束测试任务" else "开始测试任务") }
                            }
                        } else
                        ChatTimeline(messages, Modifier.padding(padding).fillMaxSize(),
                            showLatestButton = following, followInitially = following)
                    }
                }
                }
                }
            }
        }
    }
}

object RenderFixtures {
    fun layoutState(): CodexState {
        val provider = ProviderConfig.validate("https://gateway.example/v1", "gpt-6.1-sol")
            .copy(profileId = "preview-work", historyScope = "preview-work", name = "工作 API")
        return CodexState(connected = true, onboarded = true, consent = true, loggedIn = true,
            provider = provider, providers = listOf(provider, provider.copy(profileId = "preview-backup", name = "备用 API")),
            account = "工作 API", model = "gpt-6.1-sol", effort = "high",
            metrics = TurnMetrics(turnId = "preview-turn", startedAt = 1L, firstTokenAt = 841L, finishedAt = 12_401L,
                outputTokens = 512, inputTokens = 18_400, cachedInputTokens = 15_900, contextTokens = 18_912, contextWindow = 272_000,
                totalInputTokens = 46_800, totalOutputTokens = 3_400, totalCachedInputTokens = 39_100, toolSpecBytes = 4_000),
            models = listOf(ModelOption("gpt-6.1-sol", "GPT-6.1 Sol", listOf("low", "medium", "high", "xhigh", "max", "ultra"), "high")),
            cwd = "/root/projects/codex-android", threadId = "preview-thread", items = messages("activity"),
            projects = listOf(LocalProject("codex-android", "/root/projects/codex-android"), LocalProject("api-gateway", "/root/projects/api-gateway"),
                LocalProject("notes", "/root/projects/notes"), LocalProject("personal-site", "/root/projects/personal-site")),
            threads = listOf(ChatThread("preview-thread", "收紧布局并完善供应商管理", "/root/projects/codex-android"),
                ChatThread("preview-models", "实现模型和思考程度切换", "/root/projects/codex-android"),
                ChatThread("preview-tests", "运行测试并检查失败原因", "/root/projects/api-gateway"),
                ChatThread("preview-render", "完善 Markdown 与代码高亮", "/root/projects/codex-android"),
                ChatThread("preview-loose", "整理本周的想法", "")), nextCursor = "preview-next")
    }

    val code = """
        fun greet(name: String): String {
            // 保留缩进与中文
            return "你好, ${'$'}name 👋"
        }

        val result = greet("codex-android 的长行示例：向右滑动可查看末尾 END")
    """.trimIndent()
    val diff = """
        diff --git a/Main.kt b/Main.kt
        --- a/Main.kt
        +++ b/Main.kt
        @@ -1,3 +1,3 @@
        -val bodySize = 12.sp
        +val bodySize = 16.sp
         val lineHeight = 26.sp
        -Text(reply)
        +RichReply(reply)
    """.trimIndent()
    fun reply(text: String, id: String = "reply") = ChatItem(id, "agentMessage", "Codex", text, "completed")
    fun messages(scene: String): List<ChatItem> = when (scene) {
        "compact" -> listOf(
            reply("这三件事我先核实 Codex CLI 的实际能力，再动手：搜索优先级与回退、工具前缀能否去掉、审批模式有哪些。", "compact-1"),
            Protocol.item(JSONObject("""{"id":"c1","type":"commandExecution","command":"codex --version","status":"completed","aggregatedOutput":"codex 0.173.0","exitCode":0,"durationMs":120}""")),
            reply("关键发现：0.173.0 支持 `dynamicTools`（不带 MCP 前缀的原生工具）、`approvalsReviewer: auto_review`（自动审查）和 `approvalPolicy: never`（完全访问）。我继续核实调用链和实际行为。", "compact-2"),
            Protocol.item(JSONObject("""{"id":"c2","type":"commandExecution","command":"node --test tests/tools-cli.integration.mjs","status":"completed","aggregatedOutput":"pass 3\nfail 0","exitCode":0,"durationMs":2400}""")),
            ChatItem("f1", "fileChange", "文件变更", "", "completed", listOf(FileChange("runtime/codex-exp.mjs", diff, "add"))),
            Protocol.item(JSONObject("""{"id":"r1","type":"reasoning","summary":["上下文已自动压缩"],"status":"completed"}""")),
            Protocol.item(JSONObject("""{"id":"t1","type":"mcpToolCall","server":"files","tool":"read_file","arguments":{"path":"runtime/bridge.mjs"},"status":"completed","result":{"content":[{"type":"text","text":"ok"}]},"durationMs":238}""")),
            ChatItem("turn-summary-preview", "turnSummary", "用时 43 分 27 秒", "", "completed"),
            reply("Now the search settings UI with priority ordering:", "compact-3"))
        "activity" -> listOf(
            Protocol.item(JSONObject("""{"id":"reason","type":"reasoning","summary":["先定位消息流，再验证工具调用与文件变更。"],"status":"completed"}""")),
            Protocol.item(JSONObject("""{"id":"tool","type":"mcpToolCall","server":"files","tool":"read_file","arguments":{"path":"src/Main.kt"},"status":"completed","result":{"content":[{"type":"text","text":"fun main() { println(\"Hello\") }"}]},"durationMs":238}""")),
            Protocol.item(JSONObject("""{"id":"cmd","type":"commandExecution","command":"./gradlew test","cwd":"/root/projects/demo","status":"completed","aggregatedOutput":"BUILD SUCCESSFUL\n12 tests passed","exitCode":0,"durationMs":1240}""")),
            ChatItem("diff", "fileChange", "文件变更", "", "completed", listOf(FileChange("app/src/Main.kt", diff))),
            reply("检查完成。正文、工具和变更会按执行顺序展示。"))
        "code" -> listOf(reply("### 代码示例\n\n```kotlin\n$code\n```\n\n支持完整复制与横向滚动。"))
        "incomplete" -> listOf(reply("```python\n    print('你好👋')"))
        "long" -> listOf(reply("```text\n" + (1..100).joinToString("\n") { "line $it" } + "\n```"))
        "diff" -> listOf(ChatItem("diff", "fileChange", "1 个文件已修改", "", "completed", listOf(FileChange("app/src/Main.kt", diff))),
            reply("已调整正文的字号与行距，代码保留原始缩进。"))
        "tools" -> listOf(ChatItem("plan", "plan", "计划", "1. 检查消息结构\n2. 渲染 Markdown\n3. 验证流式回复", "completed"),
            ChatItem("command", "commandExecution", "./gradlew test", "BUILD SUCCESSFUL\n12 tests passed", "completed"),
            ChatItem("failed", "commandExecution", "npm test", "Error: test fixture failed", "failed"))
        "stream" -> (1..18).map { reply("历史消息 $it\n\n每条消息都保留在原来的位置。", "history-$it") } + reply("流式回复开头", "stream")
        else -> listOf(ChatItem("user", "userMessage", "你", "帮我检查这个项目，给出修改建议。"), reply("""
            ## 已完成检查

            回复支持 **重点**、*强调*、~~删除线~~ 和 `inline code`，正文保持清晰可读。

            > 修改代码后，先运行项目已有的测试。

            - [x] 查看项目结构
            - [x] 检查渲染逻辑
            - [ ] 验证真实模型任务

            | 类型 | 展示方式 | 操作 |
            | --- | --- | --- |
            | 正文 | Markdown | 选择与复制 |
            | 代码 | 语法高亮 | 横向滚动 |

            文件引用：[Main.kt](/root/projects/demo/Main.kt:12)
        """.trimIndent()))
    }
}
