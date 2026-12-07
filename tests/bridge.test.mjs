import test from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import { mkdtemp, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { startBridge } from '../runtime/bridge.mjs';

const token = 'ab'.repeat(32);
const png = 'iVBORw0KGgoAAAANSUhEUgAAAAgAAAAICAIAAABLbSncAAAAaUlEQVR4nAXBgQAAAAgDwZGMJJJIIokkkgl9d0LCokSLEStORELGpkybMWvOxEKFiyq6mGKLK1JCjZtquplmm2vSQoOHGnqYYYcbMkKLl1p6mWWXW7JCh486+phjjztyQsGhQocJGy4kD0MvdEGxwD80AAAAAElFTkSuQmCC';
async function fixture(t, options = {}) {
  const bridge = await startBridge({ token, port: 0, command: process.execPath,
    args: [fileURLToPath(new URL('./fake-codex.mjs', import.meta.url))], pollMs: 50, ...options });
  t.after(() => bridge.close());
  const request = async (path, body, headers = {}) => {
    const response = await fetch(`http://127.0.0.1:${bridge.port}${path}`, {
      method: body ? 'POST' : 'GET', headers: { Authorization: `Bearer ${token}`, ...headers },
      body: body ? JSON.stringify(body) : undefined,
    });
    return { status: response.status, body: await response.json() };
  };
  const rpc = (method, params = {}) => request('/rpc', { method, params });
  return { request, rpc };
}
async function answerAfter(request, cursor, id) {
  for (let attempt = 0; attempt < 100; attempt++) {
    const events = (await request(`/events?after=${cursor}`)).body.events;
    const answer = events.find(entry => entry.message.method === 'fixture/answer' && entry.message.params.id === id);
    if (answer) return answer.message.params.result;
    await new Promise(resolve => setTimeout(resolve, 10));
  }
  throw new Error(`No answer for ${id}`);
}

test('requires token on every endpoint and rejects browser-origin calls', async t => {
  const { request } = await fixture(t);
  for (const path of ['/health', '/pending', '/events', '/rpc', '/respond']) {
    assert.equal((await request(path, undefined, { Authorization: 'Bearer wrong' })).status, 401);
    assert.equal((await request(path, undefined, { Origin: 'https://example.com' })).status, 401);
  }
  assert.equal((await request('/health')).body.ready, true);
});

test('reports the native tool specs sent to the model for context accounting', async t => {
  const { request } = await fixture(t);
  const tools = (await request('/tools')).body;
  assert.ok(tools.count > 0);
  assert.ok(tools.bytes > 0);
  assert.ok(tools.names.includes('web_search'));
  assert.equal((await request('/tools', undefined, { Authorization: 'Bearer wrong' })).status, 401);
});

test('performs handshake, correlates RPCs, and preserves Unicode streaming events', async t => {
  const { request, rpc } = await fixture(t);
  assert.equal((await rpc('fixture/capabilities')).body.result.requiredHumanApproval, true);
  const [a, b] = await Promise.all([rpc('one', { n: 1 }), rpc('two', { n: 2 })]);
  assert.equal(a.body.result.method, 'one');
  assert.equal(b.body.result.params.n, 2);
  const before = (await request('/health')).body.cursor;
  const stream = await rpc('fixture/stream');
  const events = (await request(`/events?after=${before}`)).body.events;
  assert.equal(events[0].message.params.delta, '你好，手机');
  assert.equal(stream.body.cursor, events[0].seq);
  assert.equal((await rpc('initialize')).status, 400);
});

test('replays MCP form and URL elicitations, validates replies and answers each request once', async t => {
  const { request, rpc } = await fixture(t);
  for (const mode of ['form', 'url']) {
    const id = `elicitation-${mode}`;
    await rpc('fixture/request', { id, method: 'mcpServer/elicitation/request', params: { threadId: 'thread-1', turnId: null,
      mode, serverName: 'fixture', message: 'Confirm fixture', requestedSchema: { type: 'object', properties: {} }, url: 'https://example.test' } });
    assert.ok((await request('/pending')).body.requests.some(entry => entry.id === id));
    assert.equal((await request('/respond', { id, result: { action: 'invalid' } })).status, 400);
    assert.equal((await request('/respond', { id, result: { action: 'accept', content: mode === 'form' ? [] : {} } })).status, 400);
    const result = { action: 'accept', content: mode === 'form' ? { count: 2, approved: true } : null, _meta: null };
    const before = (await request('/health')).body.cursor;
    assert.equal((await request('/respond', { id, result })).status, 200);
    assert.equal((await request('/respond', { id, result })).status, 404);
    let events = [];
    for (let attempt = 0; attempt < 10 && !events.some(entry => entry.message.method === 'fixture/answer'); attempt++) {
      events = (await request(`/events?after=${before}`)).body.events;
      if (!events.some(entry => entry.message.method === 'fixture/answer')) await new Promise(resolve => setTimeout(resolve, 10));
    }
    assert.deepEqual(events.find(entry => entry.message.method === 'fixture/answer').message.params.result, result);
  }
  for (const action of ['decline', 'cancel']) {
    const id = `elicitation-${action}`;
    await rpc('fixture/request', { id, method: 'mcpServer/elicitation/request', params: { mode: 'form' } });
    assert.equal((await request('/respond', { id, result: { action, content: { unexpected: true } } })).status, 400);
    assert.equal((await request('/respond', { id, result: { action, content: null } })).status, 200);
  }
});

test('replays pending approvals and forwards each decision once', async t => {
  const { request, rpc } = await fixture(t);
  await rpc('fixture/approval');
  const pending = (await request('/pending')).body.requests;
  assert.equal(pending[0].id, 'approval-1');
  assert.equal((await request('/respond', { id: 'approval-1', result: { decision: 'anything' } })).status, 400);
  const before = (await request('/health')).body.cursor;
  assert.equal((await request('/respond', { id: 'approval-1', result: { decision: 'accept' } })).status, 200);
  assert.equal((await request('/pending')).body.requests.length, 0);
  const events = (await request(`/events?after=${before}`)).body.events;
  assert.ok(events.some(e => e.message.method === 'runtime/requestResolved'));
  assert.equal((await request('/respond', { id: 'approval-1', result: { decision: 'accept' } })).status, 404);
});

test('detects replay gaps and future cursors', async t => {
  const { request, rpc } = await fixture(t, { maxEvents: 3 });
  await rpc('fixture/flood');
  assert.equal((await request('/events?after=0')).status, 409);
  assert.equal((await request('/events?after=9999')).status, 409);
  assert.equal((await request('/events?after=-1')).status, 400);
  const cursor = (await request('/health')).body.cursor;
  assert.equal((await request(`/events?after=${cursor}`)).body.events.length, 0);
});

test('answers unsupported server requests instead of hanging', async t => {
  const { request, rpc } = await fixture(t);
  await rpc('fixture/unsupported');
  await new Promise(resolve => setTimeout(resolve, 20));
  const events = (await request('/events?after=0')).body.events;
  assert.ok(events.some(e => e.message.method === 'fixture/unsupported' && e.message.params.code === -32601));
});

test('fails in-flight requests when the CLI exits and reports offline', async t => {
  const { request, rpc } = await fixture(t);
  assert.equal((await rpc('fixture/exit')).status, 502);
  assert.equal((await request('/health')).body.dead, true);
  assert.equal((await rpc('one')).status, 503);
});

test('times out stalled RPCs and remains responsive', async t => {
  const { rpc } = await fixture(t, { rpcTimeoutMs: 300 });
  assert.equal((await rpc('fixture/hang')).status, 502);
  assert.equal((await rpc('one')).status, 200);
});

test('applies the saved permission preset and native tools to thread and turn RPCs', async t => {
  const { rpc } = await fixture(t, { permissionMode: 'auto' });
  const start = (await rpc('thread/start', { cwd: '/root', approvalPolicy: 'untrusted', sandbox: 'read-only' })).body.result.params;
  assert.equal(start.approvalPolicy, 'on-request');
  assert.equal(start.approvalsReviewer, 'auto_review');
  assert.equal(start.sandbox, 'danger-full-access');
  assert.ok(start.dynamicTools.some(tool => tool.type === 'function' && tool.name === 'web_search' && tool.inputSchema.required.includes('query')));
  assert.ok(start.dynamicTools.every(tool => !tool.name.includes('codex_android') && tool.type === 'function'));
  const turn = (await rpc('turn/start', { threadId: 'thread-1' })).body.result.params;
  assert.equal(turn.approvalPolicy, 'on-request');
  assert.equal(turn.approvalsReviewer, 'auto_review');
  assert.deepEqual(turn.sandboxPolicy, { type: 'dangerFullAccess' });
  assert.equal(turn.dynamicTools, undefined);
  // Resumed threads need the tools again because the CLI does not persist client tool registrations.
  const resume = (await rpc('thread/resume', { threadId: 'thread-1' })).body.result.params;
  assert.ok(resume.dynamicTools.some(tool => tool.name === 'browser_snapshot'));
  assert.equal(resume.approvalPolicy, 'on-request');
  const settings = (await rpc('thread/settings/update', { threadId: 'thread-1' })).body.result.params;
  assert.equal(settings.approvalPolicy, 'on-request');
  assert.deepEqual(settings.sandboxPolicy, { type: 'dangerFullAccess' });
});

test('switches the permission preset at runtime and rejects unknown modes', async t => {
  const { request, rpc } = await fixture(t);
  assert.equal((await request('/health')).body.permissionMode, 'ask');
  assert.equal((await request('/permissions', { mode: 'full' })).status, 200);
  assert.equal((await request('/health')).body.permissionMode, 'full');
  assert.equal((await request('/permissions', { mode: 'root' })).status, 400);
  assert.equal((await rpc('turn/start', {})).body.result.params.approvalPolicy, 'never');
  await assert.rejects(startBridge({ token, port: 0, command: process.execPath,
    args: [fileURLToPath(new URL('./fake-codex.mjs', import.meta.url))], permissionMode: 'root' }), /Invalid permission mode/);
});

test('serves native dynamic tool calls in-process without queueing approvals', async t => {
  const { request, rpc } = await fixture(t);
  const before = (await request('/health')).body.cursor;
  await rpc('fixture/tool');
  const result = await answerAfter(request, before, 'tool-1');
  assert.equal(result.success, true);
  assert.equal(JSON.parse(result.contentItems[0].text).timezone, 'UTC');
  assert.equal((await request('/pending')).body.requests.length, 0);
  const unknown = (await request('/health')).body.cursor;
  await rpc('fixture/tool', { tool: 'codex_android__web_search', arguments: { query: 'x' } });
  const rejected = await answerAfter(request, unknown, 'tool-1');
  assert.equal(rejected.success, false);
  assert.match(rejected.contentItems[0].text, /Unknown local tool/);
});

test('returns browser screenshots to the model as inline images', async t => {
  const browser = http.createServer((req, res) => {
    res.writeHead(200, { 'Content-Type': 'application/json' });
    res.end(JSON.stringify({ mime_type: 'image/png', data: png, viewport: { width: 8, height: 8 } }));
  });
  await new Promise(resolve => browser.listen(0, '127.0.0.1', resolve));
  t.after(() => new Promise(resolve => { browser.closeAllConnections(); browser.close(resolve); }));
  const home = await mkdtemp(join(tmpdir(), 'codex-bridge-tool-'));
  const tokenFile = join(home, 'token');
  await writeFile(tokenFile, token);
  const { request, rpc } = await fixture(t, { env: { ...process.env,
    CODEX_ANDROID_BROWSER_ENDPOINT: `http://127.0.0.1:${browser.address().port}`,
    CODEX_ANDROID_BROWSER_TOKEN_FILE: tokenFile } });
  const before = (await request('/health')).body.cursor;
  await rpc('fixture/tool', { tool: 'browser_screenshot', arguments: {} });
  const result = await answerAfter(request, before, 'tool-1');
  assert.equal(result.success, true);
  assert.deepEqual(result.contentItems[0], { type: 'inputImage', imageUrl: `data:image/png;base64,${png}` });
  assert.equal(JSON.parse(result.contentItems[1].text).viewport.width, 8);
});

test('routes permission requests to the app and translates accept and decline', async t => {
  const { request, rpc } = await fixture(t);
  let before = (await request('/health')).body.cursor;
  await rpc('fixture/permissions');
  assert.equal((await request('/pending')).body.requests[0].id, 'permissions-1');
  assert.equal((await request('/respond', { id: 'permissions-1', result: { decision: 'maybe' } })).status, 400);
  assert.equal((await request('/respond', { id: 'permissions-1', result: { decision: 'accept' } })).status, 200);
  assert.deepEqual(await answerAfter(request, before, 'permissions-1'),
    { permissions: { network: { enabled: true } }, scope: 'turn' });
  before = (await request('/health')).body.cursor;
  await rpc('fixture/permissions');
  assert.equal((await request('/respond', { id: 'permissions-1', result: { decision: 'decline' } })).status, 200);
  assert.deepEqual(await answerAfter(request, before, 'permissions-1'), { permissions: {}, scope: 'turn' });
});

test('full access grants permission requests without interrupting the user', async t => {
  const { request, rpc } = await fixture(t, { permissionMode: 'full' });
  const before = (await request('/health')).body.cursor;
  await rpc('fixture/permissions');
  assert.deepEqual(await answerAfter(request, before, 'permissions-1'),
    { permissions: { network: { enabled: true } }, scope: 'turn' });
  assert.equal((await request('/pending')).body.requests.length, 0);
});
