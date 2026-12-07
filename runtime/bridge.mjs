import http from 'node:http';
import { spawn } from 'node:child_process';
import { createInterface } from 'node:readline';
import { randomUUID, timingSafeEqual } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { homedir } from 'node:os';
import { pathToFileURL } from 'node:url';
import { providerOptions } from './provider.mjs';
import { startProviderProxy } from './provider-proxy.mjs';
import { listProviderModels } from './models.mjs';
import { searchWeb, validateSearchConfig } from './search.mjs';
import { callLocalTool, localTools } from './local-tools.mjs';

const supportedRequests = new Set([
  'item/commandExecution/requestApproval',
  'item/fileChange/requestApproval',
  'item/permissions/requestApproval',
  'item/tool/requestUserInput',
  'mcpServer/elicitation/request',
]);

/** Runtime permission presets: who answers approval requests and how often Codex asks at all. */
const permissionModes = Object.freeze({
  ask: { approvalPolicy: 'untrusted', approvalsReviewer: 'user' },
  auto: { approvalPolicy: 'on-request', approvalsReviewer: 'auto_review' },
  full: { approvalPolicy: 'never', approvalsReviewer: 'user' },
});
const sandboxPolicy = Object.freeze({ type: 'dangerFullAccess' });
const maxToolCalls = 4;

/** Native tool specs for thread/start and thread/resume; the model sees plain function tools. */
export function dynamicToolSpecs() {
  return localTools.map(tool => ({ type: 'function', name: tool.name, description: tool.description, inputSchema: tool.inputSchema }));
}

export async function startBridge({ token, port = 43127, command = 'codex', args = ['app-server'],
  cwd = homedir(), env = process.env, providerRevision = 'legacy', customProvider = null,
  searchConfig = {},
  permissionMode = 'ask',
  maxEvents = 1024, pollMs = 20000, rpcTimeoutMs = 90000,
  onClose = () => {} } = {}) {
  if (!/^[a-f0-9]{64}$/.test(token ?? '')) throw new Error('Expected a 32-byte hexadecimal token');
  if (!Object.hasOwn(permissionModes, permissionMode)) throw new Error('Invalid permission mode');
  let searchSettings = validateSearchConfig(searchConfig);
  let searchRequests = 0;
  let toolCalls = 0;
  let mode = permissionMode;
  const session = randomUUID();
  const pending = new Map();
  const approvals = new Map();
  const waiters = new Set();
  let sequence = 0, requestId = 0, bytes = 0, ready = false, dead = false, closed = false;
  const events = [];
  const modelSettings = new Map((customProvider?.models ?? []).map(model => [model.id, model]));
  const threadContexts = new Map();
  const activeThreads = new Set();
  const configuringThreads = new Set();
  const managesContext = [...modelSettings.values()].some(model => model.contextWindow != null);
  let providerProxy;
  let child;
  async function close() {
    if (closed) return;
    closed = true;
    offline('Runtime stopped');
    child?.stdin.end();
    child?.kill();
    await providerProxy?.close();
    server.closeAllConnections();
    await new Promise(resolve => server.close(resolve));
    if (child && child.exitCode === null && child.signalCode === null) {
      await new Promise(resolve => {
        const timeout = setTimeout(() => { child.kill('SIGKILL'); resolve(); }, 1500);
        child.once('exit', () => { clearTimeout(timeout); resolve(); });
      });
    }
    onClose();
  }

  function emit(message) {
    const event = { seq: ++sequence, message };
    const size = Buffer.byteLength(JSON.stringify(event));
    events.push({ event, size });
    bytes += size;
    while (events.length > maxEvents || (bytes > 4 * 1024 * 1024 && events.length > 1)) {
      bytes -= events.shift().size;
    }
    for (const wake of [...waiters]) wake();
  }
  function write(message) {
    if (dead || !child?.stdin.writable) throw new Error('Codex process is offline');
    child.stdin.write(JSON.stringify(message) + '\n');
  }
  function call(method, params = {}) {
    if (dead) return Promise.reject(new Error('Codex process is offline'));
    const id = `android-${++requestId}`;
    return new Promise((resolve, reject) => {
      const timer = setTimeout(() => {
        pending.delete(id);
        reject(new Error('Codex request timed out; check the runtime before retrying'));
      }, rpcTimeoutMs);
      pending.set(id, { resolve, reject, timer });
      try { write({ id, method, params }); }
      catch (error) { clearTimeout(timer); pending.delete(id); reject(error); }
    });
  }
  function offline(reason) {
    if (dead) return;
    dead = true; ready = false;
    for (const request of pending.values()) {
      clearTimeout(request.timer); request.reject(new Error(reason));
    }
    pending.clear(); approvals.clear();
    emit({ method: 'runtime/offline', params: { message: reason } });
  }
  function send(res, status, body) {
    if (res.writableEnded || res.destroyed) return;
    res.writeHead(status, { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store' });
    res.end(JSON.stringify(body));
  }
  async function body(req) {
    let size = 0; const chunks = [];
    for await (const chunk of req) {
      size += chunk.length;
      if (size > 1024 * 1024) throw Object.assign(new Error('Request too large'), { status: 413 });
      chunks.push(chunk);
    }
    try { return JSON.parse(Buffer.concat(chunks).toString('utf8')); }
    catch { throw Object.assign(new Error('Invalid JSON'), { status: 400 }); }
  }
  /** Applies the app-owned runtime policy to every client RPC that can change it. */
  function applyOverrides(method, params) {
    const next = params && typeof params === 'object' && !Array.isArray(params) ? { ...params } : {};
    if (method === 'thread/start' || method === 'thread/resume') {
      next.sandbox = 'danger-full-access';
      next.dynamicTools = dynamicToolSpecs();
      if (managesContext) {
        const model = next.model ?? customProvider.model;
        next.config = { ...next.config, thread_unload_delay_secs: 0 };
        delete next.config.model_context_window;
        const contextWindow = modelSettings.get(model)?.contextWindow;
        if (contextWindow != null) next.config.model_context_window = contextWindow;
      }
    }
    if (method === 'thread/start' || method === 'thread/resume' || method === 'turn/start' || method === 'thread/settings/update') {
      Object.assign(next, permissionModes[mode]);
    }
    if (method === 'turn/start' || method === 'thread/settings/update') next.sandboxPolicy = { ...sandboxPolicy };
    return next;
  }
  async function modelRpc(method, params) {
    const next = applyOverrides(method, params);
    if (configuringThreads.has(next.threadId)) throw new Error('模型配置正在更新，请稍后重试');
    if (method === 'turn/start' && managesContext && next.model) {
      const contextWindow = modelSettings.get(next.model)?.contextWindow ?? null;
      if (threadContexts.has(next.threadId) && threadContexts.get(next.threadId) !== contextWindow) {
        if (activeThreads.has(next.threadId)) throw new Error('请等待当前任务完成后切换模型');
        configuringThreads.add(next.threadId);
        try {
          await call('thread/unsubscribe', { threadId: next.threadId });
          const resume = applyOverrides('thread/resume', { threadId: next.threadId, model: next.model,
            modelProvider: customProvider.id, config: { model_reasoning_effort: next.effort } });
          for (let attempt = 0; ; attempt++) {
            try { await call('thread/resume', resume); break; }
            catch (error) {
              if (attempt >= 49 || !error.message.includes('is closing')) throw error;
              await new Promise(resolve => setTimeout(resolve, 100));
            }
          }
          threadContexts.set(next.threadId, contextWindow);
        } finally { configuringThreads.delete(next.threadId); }
      }
    }
    const envelope = await call(method, next);
    if (managesContext && (method === 'thread/start' || method === 'thread/resume')) {
      const id = envelope.result?.thread?.id;
      if (id && !threadContexts.has(id)) threadContexts.set(id, next.config?.model_context_window ?? null);
    }
    return envelope;
  }
  /** Serves a dynamic tool call in-process so the result never leaves the runtime. */
  async function runLocalTool(name, args) {
    if (typeof name !== 'string' || !localTools.some(tool => tool.name === name)) throw new Error('Unknown local tool');
    if (!args || typeof args !== 'object' || Array.isArray(args)) throw new Error('Expected an arguments object');
    if (name === 'web_search') {
      if (searchRequests >= 3) throw new Error('Too many concurrent searches. Retry later.');
      searchRequests++;
      try { return { success: true, contentItems: [{ type: 'inputText', text: JSON.stringify(await searchWeb(searchSettings, args)) }] }; }
      finally { searchRequests--; }
    }
    const value = await callLocalTool(name, args, env);
    if (name === 'browser_screenshot') {
      const { data, mime_type: mimeType, ...metadata } = value;
      return { success: true, contentItems: [{ type: 'inputImage', imageUrl: `data:${mimeType};base64,${data}` },
        { type: 'inputText', text: JSON.stringify(metadata) }] };
    }
    return { success: true, contentItems: [{ type: 'inputText', text: JSON.stringify(value) }] };
  }
  async function handleToolCall(request) {
    let result;
    try {
      if (toolCalls >= maxToolCalls) throw new Error('Too many concurrent tool calls. Retry later.');
      toolCalls++;
      try { result = await runLocalTool(request.params?.tool, request.params?.arguments); }
      finally { toolCalls--; }
    } catch (error) {
      result = { success: false, contentItems: [{ type: 'inputText', text: error.message }] };
    }
    try { write({ id: request.id, result }); } catch { /* The CLI is already offline. */ }
  }
  const server = http.createServer(async (req, res) => {
    const supplied = Buffer.from(req.headers.authorization ?? '');
    const expected = Buffer.from(`Bearer ${token}`);
    if (req.headers.origin || supplied.length !== expected.length || !timingSafeEqual(supplied, expected)) {
      send(res, 401, { error: { message: 'Authentication required' } }); return;
    }
    const url = new URL(req.url, 'http://127.0.0.1');
    try {
      if (req.method === 'GET' && url.pathname === '/health') {
        send(res, 200, { ready, dead, session, cursor: sequence, protocol: 1, providerRevision, searchRevision: searchSettings.revision, permissionMode: mode }); return;
      }
      if (req.method === 'GET' && url.pathname === '/tools') {
        // The app sizes the tool section of the context window from the exact specs sent to the model.
        const specs = dynamicToolSpecs();
        send(res, 200, { count: specs.length, bytes: Buffer.byteLength(JSON.stringify(specs)), names: specs.map(spec => spec.name) }); return;
      }
      if (req.method === 'POST' && url.pathname === '/permissions') {
        const data = await body(req);
        if (!data || typeof data !== 'object' || !Object.hasOwn(permissionModes, data.mode)) {
          send(res, 400, { error: { message: 'Invalid permission mode' } }); return;
        }
        mode = data.mode;
        send(res, 200, { ok: true, permissionMode: mode }); return;
      }
      if (req.method === 'POST' && url.pathname === '/search/config') {
        const data = await body(req);
        try { searchSettings = validateSearchConfig(data); }
        catch { send(res, 400, { error: { message: 'Invalid search settings' } }); return; }
        send(res, 200, { ok: true, revision: searchSettings.revision }); return;
      }
      if (req.method === 'POST' && url.pathname === '/search') {
        if (dead) { send(res, 503, { error: { message: 'Search broker is offline' } }); return; }
        const input = await body(req);
        if (searchRequests >= 3) { send(res, 429, { error: { message: 'Too many concurrent searches. Retry later.' } }); return; }
        searchRequests++;
        try { send(res, 200, await searchWeb(searchSettings, input)); }
        catch (error) { send(res, 502, { error: { message: error.message } }); }
        finally { searchRequests--; }
        return;
      }
      if (req.method === 'POST' && url.pathname === '/shutdown') {
        send(res, 200, { ok: true });
        setImmediate(close);
        return;
      }
      if (req.method === 'GET' && url.pathname === '/pending') {
        send(res, 200, { requests: [...approvals.values()] }); return;
      }
      if (req.method === 'GET' && url.pathname === '/events') {
        const after = Number(url.searchParams.get('after') ?? 0);
        if (!Number.isSafeInteger(after) || after < 0) {
          send(res, 400, { error: { message: 'Invalid event cursor' } }); return;
        }
        if (after > sequence || (events.length && after < events[0].event.seq - 1)) {
          send(res, 409, { error: { message: 'Reload thread history' }, cursor: sequence, session }); return;
        }
        const flush = () => send(res, 200, { events: events.filter(x => x.event.seq > after).map(x => x.event), cursor: sequence, session });
        if (after < sequence || dead) { flush(); return; }
        const wake = () => { clearTimeout(timer); waiters.delete(wake); flush(); };
        const timer = setTimeout(wake, pollMs);
        waiters.add(wake);
        res.once('close', () => { clearTimeout(timer); waiters.delete(wake); });
        return;
      }
      if (!ready) { send(res, 503, { error: { message: 'Codex is not ready; check the embedded runtime' } }); return; }
      if (req.method === 'GET' && url.pathname === '/models') {
        send(res, 200, await listProviderModels(customProvider, env.CODEX_ANDROID_API_KEY)); return;
      }
      if (req.method === 'POST' && url.pathname === '/rpc') {
        const data = await body(req);
        if (!data || typeof data.method !== 'string' || ['initialize', 'initialized'].includes(data.method)) {
          send(res, 400, { error: { message: 'Invalid method' } }); return;
        }
        const envelope = await modelRpc(data.method, data.params);
        send(res, 200, envelope); return;
      }
      if (req.method === 'POST' && url.pathname === '/respond') {
        const data = await body(req);
        const approval = approvals.get(data?.id);
        if (!approval) { send(res, 404, { error: { message: 'Request expired or already answered' } }); return; }
        if (approval.method.endsWith('/requestApproval') && !['accept', 'decline', 'cancel'].includes(data.result?.decision)) {
          send(res, 400, { error: { message: 'Invalid approval decision' } }); return;
        }
        if (approval.method.endsWith('/requestUserInput') && (typeof data.result?.answers !== 'object' || !data.result.answers)) {
          send(res, 400, { error: { message: 'Expected answers' } }); return;
        }
        if (approval.method === 'mcpServer/elicitation/request') {
          const result = data.result;
          const form = approval.params?.mode === 'form';
          if (!['accept', 'decline', 'cancel'].includes(result?.action) ||
              (result.action === 'accept' && !['form', 'url'].includes(approval.params?.mode)) ||
              (result.action === 'accept' && form && (!result.content || typeof result.content !== 'object' || Array.isArray(result.content))) ||
              ((!form || result.action !== 'accept') && result.content != null)) {
            send(res, 400, { error: { message: 'Invalid MCP elicitation response' } }); return;
          }
        }
        const granted = data.result?.decision === 'accept' ? (approval.params?.permissions ?? {}) : {};
        const result = approval.method === 'item/permissions/requestApproval'
          ? { permissions: granted, scope: 'turn' } : data.result;
        write({ id: data.id, result });
        approvals.delete(data.id);
        emit({ method: 'runtime/requestResolved', params: { id: data.id } });
        send(res, 200, { ok: true }); return;
      }
      send(res, 404, { error: { message: 'Unknown endpoint' } });
    } catch (error) {
      send(res, error.status ?? 502, { error: { message: error.message, code: error.code } });
    }
  });
  server.requestTimeout = 100000;
  await new Promise((resolve, reject) => {
    server.once('error', reject);
    server.listen(port, '127.0.0.1', resolve);
  });
  try {
    if (customProvider?.models?.some(model => model.maxOutputTokens != null)) {
      providerProxy = await startProviderProxy(customProvider, env.CODEX_ANDROID_API_KEY);
      args = [...args];
      args.splice(args.indexOf('app-server'), 0, '-c', `model_providers.${customProvider.id}.base_url=${JSON.stringify(providerProxy.baseUrl)}`);
    }
    child = spawn(command, args, { cwd, env: { ...env, CODEX_ANDROID_SEARCH_ENDPOINT: `http://127.0.0.1:${server.address().port}` },
      stdio: ['pipe', 'pipe', 'pipe'], windowsHide: true });
    child.on('error', error => offline(`Embedded Codex failed to start (${error.code ?? 'unknown error'})`));
    child.on('exit', (code, signal) => offline(`Codex exited (${code ?? signal})`));
    child.stdin.on('error', () => offline('Codex input pipe closed'));
    // Drain stderr without returning credentials or diagnostic payloads over HTTP.
    child.stderr.on('data', () => {});
    const lines = createInterface({ input: child.stdout, crlfDelay: Infinity });
    lines.on('line', line => {
      let message;
      try { message = JSON.parse(line); } catch { return; }
      if (!message || typeof message !== 'object') return;
      if (message.method) {
        if (message.id !== undefined) {
          if (message.method === 'item/tool/call') { void handleToolCall(message); return; }
          if (message.method === 'item/permissions/requestApproval' && mode === 'full') {
            write({ id: message.id, result: { permissions: message.params?.permissions ?? {}, scope: 'turn' } });
            return;
          }
          if (!supportedRequests.has(message.method) || approvals.size >= 128) {
            write({ id: message.id, error: { code: -32601, message: 'Client does not support this request' } });
            emit({ method: 'runtime/unsupportedRequest', params: { method: message.method } });
            return;
          }
          approvals.set(message.id, message);
        }
        if (message.method === 'serverRequest/resolved') approvals.delete(message.params?.requestId);
        if (message.method === 'thread/closed') {
          if (!configuringThreads.has(message.params?.threadId)) threadContexts.delete(message.params?.threadId);
          activeThreads.delete(message.params?.threadId);
        }
        if (message.method === 'turn/started') activeThreads.add(message.params?.threadId);
        if (message.method === 'turn/completed') {
          activeThreads.delete(message.params?.threadId);
          for (const [id, request] of approvals) {
            if (request.params?.turnId === message.params?.turn?.id) approvals.delete(id);
          }
        }
        emit(message);
      } else if (pending.has(message.id)) {
        const request = pending.get(message.id);
        pending.delete(message.id); clearTimeout(request.timer);
        if (message.error) request.reject(Object.assign(new Error(message.error.message), { code: message.error.code }));
        else request.resolve({ result: message.result, cursor: sequence, session });
      }
    });
    const info = await call('initialize', {
      clientInfo: { name: 'codex_android', title: 'codex-android', version: '0.5.0' },
      capabilities: { experimentalApi: true, requiredHumanApproval: true },
    });
    write({ method: 'initialized', params: {} });
    ready = true;
    emit({ method: 'runtime/ready', params: { userAgent: info?.result?.userAgent ?? 'codex' } });
  } catch (error) {
    offline(error.message);
  }
  return {
    port: server.address().port,
    close,
  };
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const tokenFile = process.argv[2];
  if (!tokenFile) { console.error('Usage: node bridge.mjs TOKEN_FILE [PORT]'); process.exit(1); }
  let options = {};
  if (process.argv.includes('--bootstrap-stdin')) {
    try {
      let bootstrap;
      for await (const line of createInterface({ input: process.stdin, crlfDelay: Infinity })) {
        if (line.length > 2 * 1024 * 1024) throw new Error('Invalid bootstrap');
        bootstrap = JSON.parse(line); break;
      }
      if (!bootstrap) throw new Error('Missing bootstrap');
      options = { ...providerOptions(bootstrap), searchConfig: validateSearchConfig(bootstrap.search) };
      if (bootstrap.approvalMode !== undefined) {
        if (typeof bootstrap.approvalMode !== 'string' || !Object.hasOwn(permissionModes, bootstrap.approvalMode)) throw new Error('Invalid permission mode');
        options.permissionMode = bootstrap.approvalMode;
      }
    } catch { console.error('Provider startup failed; save API settings again'); process.exit(1); }
  }
  const bridge = await startBridge({ ...options, env: { ...(options.env ?? process.env), CODEX_ANDROID_SEARCH_TOKEN_FILE: tokenFile },
    token: readFileSync(tokenFile, 'utf8').trim(), port: Number(process.argv[3] ?? 43127),
    onClose: () => process.exit(0) });
  console.log(`codex-android runtime listening on 127.0.0.1:${bridge.port}`);
  let stopping = false;
  const stop = async () => { if (stopping) return; stopping = true; await bridge.close(); process.exit(0); };
  process.on('SIGTERM', stop); process.on('SIGINT', stop);
}
