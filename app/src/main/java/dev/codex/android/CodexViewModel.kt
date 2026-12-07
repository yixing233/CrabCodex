package dev.codex.android

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject

data class CodexState(
    val connected: Boolean = false,
    val connecting: Boolean = false,
    val busy: Boolean = false,
    val status: String = "等待连接本机环境",
    val error: String? = null,
    val account: String = "尚未登录",
    val loggedIn: Boolean = false,
    val provider: ProviderConfig = ProviderConfig(),
    val providers: List<ProviderConfig> = emptyList(),
    val search: SearchConfig = SearchConfig(),
    val searches: List<SearchConfig> = emptyList(),
    val approvalMode: ApprovalMode = ApprovalMode.ASK,
    val models: List<ModelOption> = emptyList(),
    val modelCapabilities: List<ModelOption> = emptyList(),
    val model: String = "",
    val effort: String = "medium",
    val recentModels: List<String> = emptyList(),
    val modelsLoading: Boolean = false,
    val modelsError: String? = null,
    val cwd: String = "",
    val projectless: ProjectlessSettings = ProjectlessSettings(),
    val directoryDialogOpen: Boolean = false,
    val runtimeReady: Boolean = false,
    val onboarded: Boolean = false,
    val projects: List<LocalProject> = emptyList(),
    val diagnostics: String = "",
    val consent: Boolean = false,
    val threadId: String? = null,
    val threadTitle: String = "",
    val activeTurn: String? = null,
    val threads: List<ChatThread> = emptyList(),
    val nextCursor: String? = null,
    val items: List<ChatItem> = emptyList(),
    val requests: List<ServerRequest> = emptyList(),
    val login: DeviceLogin? = null,
    val draft: String = "",
    val metrics: TurnMetrics = TurnMetrics(),
) {
    val conversationTitle: String get() = if (threadId == null) "新聊天" else threadTitle.ifBlank {
        threads.firstOrNull { it.id == threadId }?.title.orEmpty().ifBlank { "新会话" }
    }
    val isProjectless: Boolean get() = projectless.contains(cwd)
    val workspaceName: String get() = when {
        isProjectless -> "无项目会话"
        cwd == "${EmbeddedRuntime.HOME}/projects" -> "默认项目"
        else -> cwd.trimEnd('/').substringAfterLast('/')
    }
    val canChangeWorkspace: Boolean get() = !busy && !connecting && activeTurn == null
    val displayMetrics: TurnMetrics get() = if (metrics.contextWindow > 0L) metrics else
        metrics.copy(contextWindow = models.find { it.id == model }?.contextWindow ?: 0L)
}

class CodexViewModel(application: Application) : AndroidViewModel(application) {
    val runtime = EmbeddedRuntime(application)
    private val providerStore = ProviderStore(application)
    private val searchStore = SearchStore(application)
    private val selections = ModelSelectionStore(application)
    private val sessions = SessionSelectionStore(application)
    private val initialProvider = providerStore.read()
    private val initialProjectless = ProjectlessSettings.decode(runtime.get("projectlessSettings"))
    private val initialThread = sessions.read(providerStore.revision())
    private val initialCwd = runtime.get("cwd").let {
        if (initialThread == null && initialProjectless.contains(it)) "" else it
    }
    private val sharedDirectories = SharedDirectoryStore(application)
    private val projectlessWorkspaces = ProjectlessWorkspaceStore(runtime.home, sharedDirectories::resolve)
    private fun selectedModel(provider: ProviderConfig): String {
        val selected = selections.model(provider.id, if (provider.enabled) provider.model else runtime.get("model"))
        return if (provider.enabled && provider.models.isNotEmpty() && provider.models.none { it.id == selected })
            provider.models.first().id else selected
    }
    private val initialModel = selectedModel(initialProvider)
    private val client = RuntimeClient(runtime.token)
    private val mutable = MutableStateFlow(CodexState(
        cwd = initialCwd, projectless = initialProjectless,
        runtimeReady = runtime.installed(),
        onboarded = runtime.get("onboarded") == "yes",
        provider = initialProvider, providers = savedProviders(), model = initialModel,
        search = searchStore.read(), searches = searchStore.list(),
        approvalMode = ApprovalMode.fromId(runtime.get("approvalMode")),
        models = initialProvider.availableModels.map { ModelSelection.customModel(it, null) },
        effort = ModelSelection.effort(initialProvider.availableModels.find { it.id == initialModel }, selections.effort(initialProvider.id, initialModel)),
        recentModels = selections.recent(initialProvider.id),
        consent = runtime.get("consent") == "yes",
        threadId = initialThread,
    ))
    val state = mutable.asStateFlow()
    private var pollJob: Job? = null
    private var connectionJob: Job? = null
    private var cursor = 0L
    private var session = ""
    private val completedTurns = mutableSetOf<String>()

    private val projects = ProjectStore(java.io.File(runtime.home, "projects"))

    private fun savedProviders() = providerStore.list().map {
        val selected = selectedModel(it)
        val catalog = if (it.models.isEmpty() && selected.isNotBlank())
            (it.availableModels + ModelOption(selected)).distinctBy { model -> model.id } else it.availableModels
        it.copy(model = selected, models = catalog)
    }

    init { viewModelScope.launch { refreshProjects() } }

    fun startTerminal(id: String) {
        val session = TerminalRuntime.get(id) ?: return
        if (session.state.value.running || session.state.value.starting) return
        if (!state.value.consent || !runtime.installed()) {
            session.fail("请先在设置中启用并准备本机执行环境")
            return
        }
        val cwd = state.value.cwd.ifBlank { EmbeddedRuntime.HOME }
        try {
            if (cwd.startsWith("/storage/")) sharedDirectories.resolve(cwd)
            getApplication<Application>().startForegroundService(android.content.Intent(getApplication(), RuntimeService::class.java)
                .setAction(RuntimeService.START_TERMINAL).putExtra("terminal_id", id).putExtra("cwd", cwd))
        } catch (error: Exception) { session.fail(error.message ?: "终端启动失败") }
    }

    private suspend fun refreshProjects() {
        val entries = withContext(Dispatchers.IO) { (projects.list() + sharedDirectories.projects()).distinctBy { it.cwd } }
        mutable.update { it.copy(projects = entries) }
    }
    fun createProject(name: String, onCreated: () -> Unit = {}) = action {
        check(!state.value.connecting) { "请等待连接完成" }
        check(state.value.activeTurn == null) { "请先停止当前任务再切换项目" }
        val project = withContext(Dispatchers.IO) { projects.create(name) }
        refreshProjects()
        resetWorkspace(project.cwd)
        onCreated()
    }
    fun openProject(project: LocalProject) {
        if (!state.value.canChangeWorkspace) return
        resetWorkspace(project.cwd)
    }
    fun useSharedProject(path: String, onSelected: () -> Unit = {}) = action {
        check(!state.value.connecting && state.value.activeTurn == null) { "请等待当前任务完成" }
        check(state.value.projectless.roots.none { isWithinDirectory(path, it) || isWithinDirectory(it, path) }) {
            "请选择与无项目会话目录分开的项目路径"
        }
        withContext(Dispatchers.IO) { sharedDirectories.rememberProject(path) }
        refreshProjects()
        resetWorkspace(path)
        onSelected()
    }
    private fun resetWorkspace(cwd: String) {
        sessions.clear()
        runtime.save("cwd", cwd)
        mutable.update { it.copy(cwd = cwd, threadId = null, threadTitle = "", activeTurn = null, items = emptyList(),
            metrics = TurnMetrics(toolSpecBytes = it.metrics.toolSpecBytes), status = "准备开始新任务") }
    }
    fun showProjectlessDirectory() {
        if (state.value.canChangeWorkspace) mutable.update { it.copy(directoryDialogOpen = true, error = null) }
    }
    fun dismissProjectlessDirectory() {
        if (!state.value.busy) mutable.update { it.copy(directoryDialogOpen = false) }
    }
    fun saveProjectlessDirectory(path: String) = action {
        check(!state.value.connecting && state.value.activeTurn == null) { "请等待当前任务完成" }
        val snapshot = state.value
        val projectPaths = SidebarThreads.group(snapshot.projects, snapshot.threads, snapshot.cwd, snapshot.projectless).projects.map { it.cwd }
        val directory = withContext(Dispatchers.IO) { projectlessWorkspaces.prepareDirectory(path, projectPaths) }
        val settings = snapshot.projectless.withDirectory(directory)
        runtime.save("projectlessSettings", settings.encode())
        mutable.update { it.copy(projectless = settings, directoryDialogOpen = false) }
    }
    fun begin() {
        runtime.save("consent", "yes")
        mutable.update { it.copy(consent = true) }
        connect()
    }

    fun error(message: String) { mutable.update { it.copy(error = message) } }
    fun clearError() { mutable.update { it.copy(error = null) } }
    fun draft(text: String) { mutable.update { it.copy(draft = text) } }
    fun settings(cwd: String, consent: Boolean) {
        if (state.value.busy || state.value.connecting || state.value.activeTurn != null) return
        action {
        val path = cwd.trim().replace(Regex("^~/"), "${EmbeddedRuntime.HOME}/").trimEnd('/')
        if (!state.value.isProjectless) {
            require(path.startsWith('/') && '\u0000' !in path) { "请输入手机上的绝对项目路径，例如 ~/projects" }
            if (state.value.projectless.roots.any { isWithinDirectory(path, it) || isWithinDirectory(it, path) }) {
                error("请选择与无项目会话目录分开的项目路径"); return@action
            }
            if (path.startsWith("/storage/")) {
                withContext(Dispatchers.IO) { sharedDirectories.rememberProject(path) }
                refreshProjects()
            }
            if (path != state.value.cwd) resetWorkspace(path)
        }
        runtime.save("consent", if (consent) "yes" else "no")
        mutable.update { it.copy(consent = consent) }
        }
    }
    private fun canChangeModel() = !state.value.busy && !state.value.connecting && !state.value.modelsLoading &&
        state.value.activeTurn == null && state.value.login == null
    fun selectModel(value: String) {
        if (!canChangeModel()) return
        val model = try { ModelSelection.validId(value) } catch (e: IllegalArgumentException) { error(e.message.orEmpty()); return }
        val s = state.value
        if (s.provider.enabled && s.models.none { it.id == model }) {
            val catalog = (s.provider.availableModels + ModelOption(model)).distinctBy { it.id }
            try { providerStore.cacheModels(s.provider.profileId, catalog, providerStore.revision()) }
            catch (e: Exception) { error(e.message ?: "模型列表保存失败，请重试"); return }
            mutable.update { it.copy(provider = it.provider.copy(models = catalog), models = it.models + ModelOption(model)) }
        }
        val effort = ModelSelection.effort((s.models + s.modelCapabilities).find { it.id == model }, selections.effort(s.provider.id, model))
        selections.save(s.provider.id, model, effort)
        mutable.update { it.copy(model = model, effort = effort, recentModels = selections.recent(s.provider.id), providers = savedProviders(),
            metrics = if (it.model == model) it.metrics else it.metrics.copy(contextWindow = 0L)) }
    }
    fun selectEffort(value: String) {
        if (!canChangeModel()) return
        val s = state.value
        if (value !in ModelSelection.efforts((s.models + s.modelCapabilities).find { it.id == s.model })) return
        selections.save(s.provider.id, s.model, value)
        mutable.update { it.copy(effort = value) }
    }
    fun refreshModels() {
        if (!canChangeModel() || state.value.modelsLoading) return
        viewModelScope.launch { loadModels() }
    }
    private suspend fun loadModels() {
        val provider = state.value.provider
        val revision = providerStore.revision()
        if ((!state.value.connected && !provider.enabled) || state.value.modelsLoading) return
        mutable.update { it.copy(modelsLoading = true, modelsError = null) }
        try {
            val catalog = mutableListOf<ModelOption>()
            var next: String? = null
            try {
                if (state.value.connected) do {
                    val result = client.rpc("model/list", json("modelProvider" to provider.id, "limit" to 100, "cursor" to next))
                    result.optJSONArray("data")?.objects()?.filterNot { it.optBoolean("hidden") }?.mapTo(catalog, ModelOption::fromJson)
                    next = result.string("nextCursor").ifBlank { null }
                } while (next != null)
                else catalog.addAll(state.value.modelCapabilities)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (!provider.enabled) throw e }
            val models = if (provider.enabled) {
                provider.availableModels.map { ModelSelection.customModel(it, catalog.find { known -> known.id == it.id }) }
            } else catalog
            if (state.value.provider.id != provider.id || providerStore.revision() != revision) return
            val unique = models.filter { it.id.isNotBlank() }.distinctBy { it.id }
            val selected = state.value.model.takeIf { selected -> selected.isNotBlank() &&
                (!provider.enabled || state.value.activeTurn != null || unique.any { it.id == selected }) }
                ?: unique.find { it.isDefault }?.id ?: unique.firstOrNull()?.id.orEmpty()
            val effort = if (state.value.activeTurn != null) state.value.effort else
                ModelSelection.effort((unique + catalog).find { it.id == selected }, selections.effort(provider.id, selected))
            selections.save(provider.id, selected, effort)
            mutable.update { it.copy(models = unique, modelCapabilities = catalog, modelsError = null,
                provider = if (provider.enabled) providerStore.read() else provider, providers = savedProviders(),
                model = selected, effort = effort, recentModels = selections.recent(provider.id)) }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            if (providerStore.revision() == revision) mutable.update { it.copy(modelsError = if (provider.enabled) e.message else "模型列表读取失败，可手动输入模型 ID") }
        }
        finally { mutable.update { it.copy(modelsLoading = false) } }
    }
    private fun action(block: suspend () -> Unit) {
        if (state.value.busy) return
        viewModelScope.launch {
            mutable.update { it.copy(busy = true, error = null) }
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { error(e.message ?: "操作失败，请查看内置环境日志") }
            finally { mutable.update { it.copy(busy = false) } }
        }
    }
    fun install() = action {
        withContext(Dispatchers.IO) { runtime.install { message -> mutable.update { it.copy(status = message) } } }
        mutable.update { it.copy(runtimeReady = runtime.installed()) }
    }
    fun diagnostics() = action {
        val result = withContext(Dispatchers.IO) {
            if (!runtime.installed()) "请先初始化内置环境" else {
                val process = runtime.process(listOf("/bin/sh", "-c", "codex --version && node --version && git --version && python3 --version && printf 'Runtime OK\\n'"))
                try {
                    check(process.waitFor(45, java.util.concurrent.TimeUnit.SECONDS)) { "环境自检超时" }
                    val output = process.inputStream.bufferedReader().readText() + process.errorStream.bufferedReader().readText()
                    "ABI: ${runtime.abi}\n$output\n退出码: ${process.exitValue()}"
                } finally { process.destroy() }
            }
        }
        mutable.update { it.copy(diagnostics = result) }
    }
    fun readLog() = action {
        val text = withContext(Dispatchers.IO) { if (runtime.log.exists()) runtime.log.readText().takeLast(8000) else "尚无运行日志" }
        mutable.update { it.copy(diagnostics = text) }
    }
    fun connect(start: Boolean = true) {
        if (connectionJob?.isActive == true) return
        connectionJob = viewModelScope.launch {
            pollJob?.cancel()
            mutable.update { it.copy(connecting = true, error = null, connected = false, status = "正在连接本机环境") }
            try {
                var health = try { client.request("/health") } catch (_: java.io.IOException) { null }
                if (health != null && start && (health.optBoolean("dead") || health.string("providerRevision") != providerStore.revision())) {
                    stopRuntime()
                    health = null
                }
                check(health == null || health.string("providerRevision") == providerStore.revision()) { "API 设置已更新，请重新连接本机环境" }
                if (health == null && start) {
                    withContext(Dispatchers.IO) { runtime.install { message -> mutable.update { it.copy(status = message) } } }
                    mutable.update { it.copy(runtimeReady = true, status = "正在启动内置 Codex CLI") }
                    runtime.start()
                }
                var attempts = 0
                while (health?.optBoolean("ready") != true && attempts++ < if (start) 30 else 1) {
                    check(health?.optBoolean("dead") != true) { "Codex 已退出，请查看环境日志后重新启动" }
                    delay(1000)
                    health = try { client.request("/health") } catch (_: java.io.IOException) { null }
                }
                check(health?.optBoolean("ready") == true) { "内置环境尚未就绪，请在设置中查看环境日志并重试。" }
                if (health.string("searchRevision") != searchStore.revision()) {
                    client.request("/search/config", withContext(Dispatchers.IO) { searchStore.bootstrap() })
                }
                if (health.string("permissionMode") != state.value.approvalMode.id) {
                    client.request("/permissions", json("mode" to state.value.approvalMode.id))
                }
                session = health.string("session"); cursor = health.optLong("cursor")
                runtime.save("onboarded", "yes")
                mutable.update { it.copy(connected = true, onboarded = true, status = "Codex 已就绪") }
                loadToolSpecs()
                refreshData()
                val selected = state.value.threadId
                if (selected != null) {
                    try { restore(selected) }
                    catch (e: Exception) { error("恢复会话失败：${e.message}。可在会话页新建任务。"); mutable.update { it.copy(activeTurn = null) } }
                }
                pending()
                startPolling()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                mutable.update { it.copy(connected = false, status = "本机环境未连接", error = if (start) e.message else null) }
            } finally { mutable.update { it.copy(connecting = false) } }
        }
    }

    private suspend fun refreshData() {
        if (state.value.provider.enabled) {
            val config = state.value.provider
            mutable.update { it.copy(loggedIn = config.hasKey, account = "自定义 API · ${config.label}") }
            loadModels()
            refreshThreads(false)
            return
        }
        try {
            val account = client.rpc("account/read").optJSONObject("account")
            mutable.update { it.copy(loggedIn = account != null,
                account = account?.string("email", account.string("type", "已登录")) ?: "尚未登录") }
        } catch (e: Exception) { error("账户读取失败：${e.message}") }
        loadModels()
        refreshThreads(false)
    }
    private suspend fun refreshThreads(more: Boolean) {
        val result = client.rpc("thread/list", json("limit" to 30, "sortKey" to "updated_at",
            "modelProviders" to JSONArray().put(state.value.provider.id), "cursor" to if (more) state.value.nextCursor else null))
        val threads = result.optJSONArray("data")?.objects().orEmpty().map {
            ChatThread(it.string("id"), it.string("name").ifBlank { it.string("preview").ifBlank { "新会话" } }, it.string("cwd"))
        }
        mutable.update { it.copy(threads = if (more) (it.threads + threads).distinctBy(ChatThread::id) else threads,
            threadTitle = threads.firstOrNull { thread -> thread.id == it.threadId }?.title ?: it.threadTitle,
            nextCursor = result.string("nextCursor").ifBlank { null }) }
    }
    fun refresh(more: Boolean = false) = action { if (more) refreshThreads(true) else refreshData() }
    fun shutdown() = action {
        check(state.value.activeTurn == null) { "请先停止当前任务" }
        pollJob?.cancel()
        client.request("/shutdown", json())
        runtime.stop()
        mutable.update { it.copy(connected = false, status = "本机环境已停止", requests = emptyList()) }
    }

    private suspend fun pending() {
        val requests = client.request("/pending").optJSONArray("requests")?.objects().orEmpty()
            .map { ServerRequest(it.get("id"), it.string("method"), it.optJSONObject("params") ?: JSONObject()) }
        mutable.update { it.copy(requests = requests) }
    }
    private fun startPolling() {
        pollJob?.cancel()
        pollJob = viewModelScope.launch {
            while (isActive) {
                try {
                    val batch = client.request("/events?after=$cursor")
                    check(batch.string("session") == session) { "运行环境已重启，请重新连接" }
                    for (entry in batch.optJSONArray("events")?.objects().orEmpty()) {
                        event(entry.getJSONObject("message"))
                        cursor = entry.getLong("seq")
                    }
                    cursor = batch.optLong("cursor", cursor)
                } catch (e: CancellationException) { throw e }
                catch (e: RuntimeExceptionWithStatus) {
                    if (e.status == 409) {
                        try {
                            check(e.payload.string("session") == session) { "运行环境已重启，请重新连接" }
                            cursor = e.payload.optLong("cursor")
                            state.value.threadId?.let { restore(it) }
                            pending()
                        } catch (restoreError: Exception) { disconnected(restoreError.message); break }
                    } else { disconnected(e.message); break }
                } catch (e: Exception) { disconnected(e.message); break }
            }
        }
    }
    private fun disconnected(reason: String?) {
        mutable.update { it.copy(connected = false, status = "连接已断开", error = "${reason ?: "连接中断"}。重新连接后可恢复会话与审批。") }
    }
    private suspend fun restore(id: String) {
        val envelope = client.request("/rpc", json("method" to "thread/resume", "params" to json("threadId" to id,
            "modelProvider" to state.value.provider.id, "model" to state.value.model.ifBlank { null },
            "config" to json("model_reasoning_effort" to state.value.effort))))
        val result = envelope.getJSONObject("result")
        val thread = result.getJSONObject("thread")
        cursor = envelope.optLong("cursor", cursor)
        if (thread.string("historyMode") == "paginated") {
            val turns = JSONArray()
            var next: String? = null
            do {
                val page = client.request("/rpc", json("method" to "thread/turns/list", "params" to json(
                    "threadId" to id, "cursor" to next, "limit" to 50, "sortDirection" to "asc", "itemsView" to "full")))
                val result = page.getJSONObject("result")
                result.optJSONArray("data")?.objects()?.forEach { turns.put(it) }
                next = result.string("nextCursor").ifBlank { null }
                cursor = page.optLong("cursor", cursor)
            } while (next != null)
            thread.put("turns", turns)
        }
        val history = Protocol.history(thread)
        mutable.update { it.copy(threadId = id,
            threadTitle = thread.string("name").ifBlank { thread.string("preview") }
                .ifBlank { it.threads.firstOrNull { saved -> saved.id == id }?.title.orEmpty() }
                .ifBlank { history.firstOrNull { item -> item.kind == "userMessage" }?.text.orEmpty().take(80) },
            items = history, activeTurn = Protocol.activeTurn(thread),
            metrics = TurnMetrics(toolSpecBytes = it.metrics.toolSpecBytes),
            model = result.string("model", it.model), effort = result.string("reasoningEffort", it.effort),
            cwd = thread.string("cwd", it.cwd), status = if (Protocol.activeTurn(thread) != null) "正在执行" else "会话已恢复") }
        runtime.save("cwd", state.value.cwd)
        selections.save(state.value.provider.id, state.value.model, state.value.effort)
        mutable.update { it.copy(providers = savedProviders(), recentModels = selections.recent(it.provider.id)) }
        sessions.save(id, providerStore.revision())
    }
    fun select(id: String) = action {
        check(!state.value.connecting) { "请等待连接完成" }
        check(state.value.activeTurn == null) { "请先停止当前任务再切换会话" }
        pollJob?.cancel()
        try { restore(id); pending() } finally { startPolling() }
    }
    fun newThread() {
        if (!state.value.canChangeWorkspace) return
        resetWorkspace("")
        if (state.value.projectless.directory.isBlank()) showProjectlessDirectory()
    }
    fun send() {
        if (!state.value.canChangeWorkspace) return
        if (state.value.isProjectless && state.value.cwd.isBlank() && state.value.projectless.directory.isBlank()) {
            showProjectlessDirectory()
            return
        }
        action {
        val snapshot = state.value
        check(snapshot.connected) { "请先连接本机环境" }
        check(!snapshot.connecting && !snapshot.modelsLoading) { "请等待模型与会话准备完成" }
        check(snapshot.consent) { "请先在设置中启用本机执行" }
        check(snapshot.activeTurn == null) { "请等待当前任务完成" }
        val prompt = snapshot.draft.trim()
        check(prompt.isNotEmpty()) { "请输入任务" }
        var id = snapshot.threadId
        var cwd = snapshot.cwd
        if (cwd.startsWith("/storage/")) withContext(Dispatchers.IO) {
            check(sharedDirectories.resolve(cwd).isDirectory) { "会话文件夹已不存在，请重新选择" }
        }
        if (id == null) {
            if (snapshot.isProjectless && cwd.isBlank()) {
                cwd = withContext(Dispatchers.IO) { projectlessWorkspaces.create(snapshot.projectless.directory) }
                runtime.save("cwd", cwd)
                // Keep this directory on a failed start so retrying the draft does not create another.
                mutable.update { it.copy(cwd = cwd) }
            }
            val thread = client.rpc("thread/start", json("cwd" to cwd, "model" to snapshot.model.ifBlank { null },
                "modelProvider" to snapshot.provider.id,
                "config" to json("model_reasoning_effort" to snapshot.effort),
                "ephemeral" to false)).getJSONObject("thread")
            id = thread.getString("id")
            sessions.save(id, providerStore.revision())
            mutable.update { it.copy(threadId = id, threadTitle = prompt.take(80),
                threads = listOf(ChatThread(id, prompt.take(80), cwd)) + it.threads.filterNot { t -> t.id == id }) }
        }
        val params = ModelSelection.turnSettings(snapshot.model, snapshot.effort).apply {
            put("threadId", id); put("cwd", cwd)
            put("input", JSONArray().put(json("type" to "text", "text" to prompt)))
        }
        val turn = client.rpc("turn/start", params).getJSONObject("turn")
        val turnId = turn.string("id")
        mutable.update { it.copy(draft = "", activeTurn = turnId.takeUnless(completedTurns::contains),
            metrics = TurnMetrics(turnId = turnId, startedAt = android.os.SystemClock.elapsedRealtime(),
                baselineOutputTokens = it.metrics.outputTokens + it.metrics.baselineOutputTokens,
                toolSpecBytes = it.metrics.toolSpecBytes),
            status = if (turn.string("id") in completedTurns) it.status else "正在执行") }
        }
    }
    fun stop() = action {
        val s = state.value
        client.rpc("turn/interrupt", json("threadId" to s.threadId, "turnId" to s.activeTurn))
        mutable.update { it.copy(status = "已请求停止，等待 Codex 确认") }
    }
    fun login() = action {
        check(!state.value.provider.enabled && state.value.activeTurn == null) { "请先切换至官方账户并结束当前任务" }
        state.value.login?.let { client.rpc("account/login/cancel", json("loginId" to it.id)) }
        val result = client.rpc("account/login/start", json("type" to "chatgptDeviceCode"))
        mutable.update { it.copy(login = DeviceLogin(result.string("loginId"), result.string("verificationUrl"), result.string("userCode"))) }
    }
    fun cancelLogin() = action {
        state.value.login?.let { client.rpc("account/login/cancel", json("loginId" to it.id)) }
        mutable.update { it.copy(login = null) }
    }
    fun loginApiKey(key: String) = action {
        check(!state.value.provider.enabled && state.value.activeTurn == null) { "请先切换至官方账户并结束当前任务" }
        check(key.isNotBlank()) { "请输入 API key" }
        client.rpc("account/login/start", json("type" to "apiKey", "apiKey" to key.trim()))
        refreshData()
    }
    suspend fun fetchProviderModels(profileId: String?, baseUrl: String, enteredKey: String): List<ModelOption> {
        val address = ProviderConfig.validateBaseUrl(baseUrl)
        val key = withContext(Dispatchers.IO) { providerStore.catalogKey(profileId, address, enteredKey) }
        return ProviderModelCatalog.fetch(address, key)
    }
    fun saveSearch(config: SearchConfig, key: String, onSaved: () -> Unit) = action {
        check(!state.value.connecting && state.value.activeTurn == null) { "请等待连接完成或停止当前任务，再修改搜索配置" }
        withContext(Dispatchers.IO) { searchStore.save(config, key) }
        mutable.update { it.copy(search = searchStore.read(), searches = searchStore.list()) }
        onSaved()
        syncSearch()
    }
    fun deleteSearch(provider: SearchProvider, onDeleted: () -> Unit) = action {
        check(!state.value.connecting && state.value.activeTurn == null) { "请等待连接完成或停止当前任务，再修改搜索配置" }
        withContext(Dispatchers.IO) { searchStore.delete(provider) }
        mutable.update { it.copy(search = searchStore.read(), searches = searchStore.list()) }
        onDeleted()
        syncSearch()
    }
    fun moveSearch(provider: SearchProvider, delta: Int) = action {
        check(!state.value.connecting && state.value.activeTurn == null) { "请等待连接完成或停止当前任务，再调整搜索顺序" }
        withContext(Dispatchers.IO) { searchStore.move(provider, delta) }
        mutable.update { it.copy(search = searchStore.read(), searches = searchStore.list()) }
        syncSearch()
    }
    fun setApprovalMode(mode: ApprovalMode) = action {
        check(!state.value.connecting) { "请等待连接完成" }
        runtime.save("approvalMode", mode.id)
        mutable.update { it.copy(approvalMode = mode) }
        if (!state.value.connected) return@action
        try { client.request("/permissions", json("mode" to mode.id)) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { error("运行权限已保存，运行时同步失败，请重新连接本机环境") }
    }
    private suspend fun syncSearch() {
        if (!state.value.connected) return
        try { client.request("/search/config", withContext(Dispatchers.IO) { searchStore.bootstrap() }) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { error("搜索配置已保存，运行时同步失败，请重新连接本机环境") }
    }
    fun saveProvider(profileId: String?, name: String, baseUrl: String, models: List<ModelOption>, key: String, onSaved: () -> Unit) = action {
        checkProviderChange()
        val next = withContext(Dispatchers.IO) {
            val previous = providerStore.list().find { it.profileId == profileId }
            val preferred = previous?.let { selections.model(it.id, it.model) }.orEmpty()
            providerStore.save(profileId, name, baseUrl, models, key, preferred)
        }
        // The currently loaded catalog may belong to another provider. Validate after reconnecting.
        selections.save(next.id, next.model, selections.effort(next.id, next.model).ifBlank { "medium" })
        onSaved()
        activateProvider(next)
    }
    fun selectProvider(profileId: String?) = action {
        checkProviderChange()
        if (state.value.provider.profileId == profileId.orEmpty()) return@action
        val next = withContext(Dispatchers.IO) { providerStore.select(profileId) }
        activateProvider(next)
    }
    fun selectProviderModel(profileId: String?, value: String) {
        if (!canChangeModel()) return
        if (state.value.provider.profileId == profileId.orEmpty()) { selectModel(value); return }
        action {
            checkProviderChange()
            val model = ModelSelection.validId(value)
            val target = if (profileId == null) ProviderConfig() else
                requireNotNull(providerStore.list().firstOrNull { it.profileId == profileId }) { "供应商已被删除" }
            val option = if (target.enabled) {
                val available = requireNotNull(target.availableModels.firstOrNull { it.id == model }) { "请先将该模型添加到供应商的可用列表" }
                ModelSelection.customModel(available, null)
            } else null
            val savedEffort = selections.effort(target.id, model)
            val effort = if (option?.efforts == null && savedEffort.isNotBlank()) savedEffort
                else ModelSelection.effort(option, savedEffort)
            // Persist the explicit choice before activation/reconnect reads this provider's defaults.
            selections.save(target.id, model, effort)
            val next = withContext(Dispatchers.IO) { providerStore.select(profileId) }
            activateProvider(next)
        }
    }
    fun deleteProvider(profileId: String, onDeleted: () -> Unit) = action {
        checkProviderChange()
        val current = state.value.provider.profileId
        val next = withContext(Dispatchers.IO) { providerStore.delete(profileId) }
        mutable.update { it.copy(providers = savedProviders()) }
        onDeleted()
        if (current == profileId) activateProvider(next)
    }
    private fun checkProviderChange() {
        check(!state.value.connecting) { "请等待本机环境连接完成" }
        check(!state.value.modelsLoading) { "请等待模型列表读取完成" }
        check(state.value.activeTurn == null) { "请先停止当前任务再切换 API" }
        check(state.value.login == null) { "请先完成或取消账户登录" }
    }
    private suspend fun activateProvider(config: ProviderConfig) {
        val reconnect = state.value.connected || state.value.onboarded
        pollJob?.cancelAndJoin()
        sessions.clear()
        if (state.value.isProjectless) {
            runtime.save("cwd", "")
            mutable.update { it.copy(cwd = "") }
        }
        completedTurns.clear()
        val selectedModel = selectedModel(config)
        mutable.update { it.copy(provider = config, providers = savedProviders(), model = selectedModel,
            effort = ModelSelection.effort(config.availableModels.find { it.id == selectedModel }, selections.effort(config.id, selectedModel)), recentModels = selections.recent(config.id),
            modelsError = null,
            loggedIn = config.enabled && config.hasKey, account = if (config.enabled) "自定义 API · ${config.label}" else "尚未登录",
            connected = false, threadId = null, threadTitle = "", activeTurn = null, items = emptyList(), threads = emptyList(),
            requests = emptyList(), models = config.availableModels.map { ModelSelection.customModel(it, null) },
            modelCapabilities = emptyList(), metrics = TurnMetrics(), nextCursor = null, status = "API 设置已保存，正在切换") }
        stopRuntime()
        if (reconnect) { connect(); connectionJob?.join() }
        else mutable.update { it.copy(status = "API 设置已保存") }
    }
    private suspend fun stopRuntime() {
        // Wait for the old service lifecycle and listener before starting a replacement.
        try { client.request("/shutdown", json()) } catch (_: java.io.IOException) { }
        runtime.stop()
        var stopped = false
        repeat(60) {
            if (!stopped) {
                delay(100)
                val listening = try { client.request("/health"); true } catch (_: java.io.IOException) { false }
                stopped = !RuntimeService.isRunning && !listening
            }
        }
        check(stopped) { "API 设置已保存，旧环境仍在退出，请稍后重新连接" }
    }
    fun respond(request: ServerRequest, result: JSONObject) = action {
        client.request("/respond", json("id" to request.id, "result" to result))
        mutable.update { it.copy(requests = it.requests.filterNot { r -> r.id == request.id }) }
    }
    private suspend fun event(message: JSONObject) {
        val method = message.string("method")
        val p = message.optJSONObject("params") ?: JSONObject()
        if (message.has("id")) {
            val request = ServerRequest(message.get("id"), method, p)
            mutable.update { it.copy(requests = (it.requests.filterNot { r -> r.id == request.id } + request)) }
            return
        }
        when (method) {
            "runtime/offline" -> { disconnected(p.string("message")); throw java.io.IOException(p.string("message")) }
            "runtime/unsupportedRequest" -> error("此版本尚未支持 ${p.string("method")}，请求已结束")
            "runtime/requestResolved", "serverRequest/resolved" -> mutable.update {
                val id = p.opt("id") ?: p.opt("requestId")
                it.copy(requests = it.requests.filterNot { r -> r.id == id })
            }
            "account/login/completed" -> {
                mutable.update { it.copy(login = null) }
                if (!p.optBoolean("success")) error(p.string("error", "登录未完成，请重试"))
                refreshData()
            }
            "account/updated" -> viewModelScope.launch {
                try { refreshData() } catch (e: Exception) { error(e.message ?: "账户刷新失败") }
            }
        }
        if (p.string("threadId") != state.value.threadId) return
        if (method == "thread/tokenUsage/updated") { updateUsage(p); return }
        if (method == "item/agentMessage/delta" || method == "item/started") markFirstToken()
        if (method == "item/agentMessage/delta") mutable.update { it.copy(metrics = it.metrics.copy(streamedChars = it.metrics.streamedChars + p.string("delta").length)) }
        val itemUpdate = Protocol.event(state.value.items, method, p)
        if (itemUpdate != null) { mutable.update { it.copy(items = itemUpdate) }; return }
        when (method) {
            "turn/started" -> {
                val id = p.getJSONObject("turn").string("id")
                mutable.update { it.copy(activeTurn = id, status = "正在执行",
                    metrics = if (it.metrics.turnId == id) it.metrics else TurnMetrics(turnId = id,
                        startedAt = android.os.SystemClock.elapsedRealtime(),
                        baselineOutputTokens = it.metrics.outputTokens + it.metrics.baselineOutputTokens,
                        toolSpecBytes = it.metrics.toolSpecBytes)) }
            }
            "turn/completed" -> {
                val turn = p.getJSONObject("turn")
                completedTurns.add(turn.string("id"))
                val finished = android.os.SystemClock.elapsedRealtime()
                mutable.update {
                    val metrics = it.metrics.copy(finishedAt = finished)
                    val items = it.items.map { item -> if (item.status == "inProgress") item.copy(status = turn.string("status")) else item }
                    // A quiet duration line closes the turn, like the desktop transcript's "用时 …" row.
                    val summary = if (metrics.startedAt > 0L && finished > metrics.startedAt) listOf(ChatItem(
                        "turn-summary-${turn.string("id")}", "turnSummary", "用时 ${formatDuration(finished - metrics.startedAt)}", "", "completed")) else emptyList()
                    it.copy(activeTurn = null, items = items + summary.filterNot { s -> items.any { old -> old.id == s.id } },
                        metrics = metrics,
                        status = when (turn.string("status")) {
                            "completed" -> "任务完成"; "interrupted" -> "任务已停止"; else -> "任务执行失败"
                        }, error = turn.optJSONObject("error")?.string("message") ?: it.error,
                        requests = it.requests.filterNot { r -> r.params.string("turnId") == turn.string("id") })
                }
                refreshThreads(false)
            }
            "error" -> error(p.optJSONObject("error")?.string("message") ?: p.string("message", "Codex 执行错误"))
        }
    }

    /** Time to first token: the gap between turn start and the first streamed item. */
    private fun markFirstToken() {
        val now = android.os.SystemClock.elapsedRealtime()
        mutable.update { if (it.metrics.firstTokenAt == 0L && it.metrics.startedAt > 0L) it.copy(metrics = it.metrics.copy(firstTokenAt = now)) else it }
    }

    /** Token usage arrives once per model response; keep the latest request for context and cache reuse. */
    private fun updateUsage(p: JSONObject) {
        val usage = p.optJSONObject("tokenUsage") ?: return
        val last = usage.optJSONObject("last") ?: return
        val total = usage.optJSONObject("total")
        mutable.update {
            val m = it.metrics
            it.copy(metrics = m.copy(
                outputTokens = ((total?.optLong("outputTokens") ?: (m.outputTokens + m.baselineOutputTokens)) - m.baselineOutputTokens)
                    .coerceAtLeast(0L),
                inputTokens = last.optLong("inputTokens", m.inputTokens),
                cachedInputTokens = last.optLong("cachedInputTokens", m.cachedInputTokens),
                contextTokens = last.optLong("totalTokens", m.contextTokens),
                totalInputTokens = total?.optLong("inputTokens", m.totalInputTokens) ?: m.totalInputTokens,
                totalOutputTokens = total?.optLong("outputTokens", m.totalOutputTokens) ?: m.totalOutputTokens,
                totalCachedInputTokens = total?.optLong("cachedInputTokens", m.totalCachedInputTokens) ?: m.totalCachedInputTokens,
                contextWindow = if (usage.isNull("modelContextWindow")) m.contextWindow else usage.optLong("modelContextWindow", m.contextWindow)))
        }
    }

    /** Size of the native tool specs the model receives, used for the context breakdown. */
    private suspend fun loadToolSpecs() = runCatching {
        mutable.update { it.copy(metrics = it.metrics.copy(toolSpecBytes = client.request("/tools").optLong("bytes", 0L))) }
    }.let { }
}
