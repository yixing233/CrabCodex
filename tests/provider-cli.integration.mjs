// Run in the pinned runtime image, with --network none and a disposable HOME:
// docker run --rm --network none -v C:/code/codex-android:/work:ro -w /work codex-android-runtime:x86_64 node --test tests/provider-cli.integration.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import { mkdtemp, readFile, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { spawn } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { startBridge } from '../runtime/bridge.mjs';
import { providerOptions } from '../runtime/provider.mjs';

for (const viaProxy of [false, true]) {
test(`Codex 0.173 sends desktop headers ${viaProxy ? 'through the output proxy' : 'directly'} and keeps official auth untouched`, { timeout: 60000 }, async t => {
  const home = await mkdtemp(join(tmpdir(), 'codex-provider-'));
  const auth = JSON.stringify({ OPENAI_API_KEY: 'official-fixture-never-send' });
  await writeFile(join(home, 'auth.json'), auth);
  const calls = [];
  const server = http.createServer(async (req, res) => {
    let raw = '';
    for await (const chunk of req) raw += chunk;
    calls.push({ path: req.url, headers: req.headers, data: raw ? JSON.parse(raw) : null });
    if (req.url !== '/v1/responses') { res.writeHead(404); res.end('{}'); return; }
    res.writeHead(200, { 'Content-Type': 'text/event-stream', 'Cache-Control': 'no-cache' });
    const output = { id: `msg_fixture_${calls.length}`, type: 'message', status: 'completed', role: 'assistant',
      content: [{ type: 'output_text', text: 'custom gateway verified', annotations: [] }] };
    const response = { id: `resp_fixture_${calls.length}`, object: 'response', created_at: 1, status: 'completed',
      model: 'fixture-model', output: [output], usage: { input_tokens: 5, output_tokens: 4, total_tokens: 9 } };
    for (const event of [
      { type: 'response.created', response: { ...response, status: 'in_progress', output: [] } },
      { type: 'response.output_item.added', output_index: 0, item: { ...output, status: 'in_progress', content: [] } },
      { type: 'response.content_part.added', output_index: 0, item_id: output.id, content_index: 0, part: { type: 'output_text', text: '', annotations: [] } },
      { type: 'response.output_text.delta', output_index: 0, item_id: output.id, content_index: 0, delta: 'custom gateway verified' },
      { type: 'response.output_text.done', output_index: 0, item_id: output.id, content_index: 0, text: 'custom gateway verified' },
      { type: 'response.output_item.done', output_index: 0, item: output },
      { type: 'response.completed', response },
    ]) res.write(`event: ${event.type}\ndata: ${JSON.stringify(event)}\n\n`);
    res.end();
  });
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  t.after(() => new Promise(resolve => { server.closeAllConnections(); server.close(resolve); }));
  const token = 'ab'.repeat(32);
  const config = { id: 'android_' + 'a'.repeat(24), baseUrl: `http://127.0.0.1:${server.address().port}/v1`,
    apiKey: 'custom-fixture-key', model: 'fixture-model', models: [
      { id: 'fixture-model', contextWindow: 256000, ...(viaProxy ? { maxOutputTokens: 64000 } : {}) },
      { id: 'vendor/second-model', contextWindow: 128000, ...(viaProxy ? { maxOutputTokens: 32000 } : {}) },
    ] };
  const env = { ...process.env, CODEX_HOME: home };
  const bridge = await startBridge({ token, port: 0, cwd: home, ...providerOptions(config, env), pollMs: 200 });
  t.after(() => bridge.close());
  const request = async (path, body) => {
    const r = await fetch(`http://127.0.0.1:${bridge.port}${path}`, {
      method: body ? 'POST' : 'GET', headers: { Authorization: `Bearer ${token}` },
      body: body ? JSON.stringify(body) : undefined });
    const result = await r.json();
    assert.equal(r.status, 200, JSON.stringify(result));
    return result;
  };
  const rpc = async (method, params = {}) => (await request('/rpc', { method, params })).result;
  assert.equal((await request('/health')).ready, true);
  const loaded = (await rpc('config/read')).config;
  assert.equal(loaded.model_provider, config.id);
  assert.equal(loaded.model, config.model);
  if (viaProxy) {
    assert.match(loaded.model_providers[config.id].base_url, /^http:\/\/127\.0\.0\.1:\d+$/);
    assert.notEqual(loaded.model_providers[config.id].base_url, config.baseUrl);
  } else assert.equal(loaded.model_providers[config.id].base_url, config.baseUrl);
  assert.ok(!JSON.stringify(loaded).includes(config.apiKey));
  const catalog = (await rpc('model/list', { limit: 100 })).data;
  const ultraModel = catalog.find(m => m.supportedReasoningEfforts.some(e => e.reasoningEffort === 'ultra'));
  assert.ok(ultraModel, 'Bundled catalog should provide a model supporting ultra');
  const { thread } = await rpc('thread/start', { cwd: home, modelProvider: config.id, model: config.model,
    ephemeral: false, sandbox: 'danger-full-access', approvalPolicy: 'never' });
  let cursor = 0, messages = [];
  for (const [model, effort] of [['fixture-model', 'high'], ['vendor/second-model', 'low'], ['fixture-model', 'medium'],
    ['fixture-model', 'none'], ['fixture-model', 'minimal'], ['fixture-model', 'xhigh'], ['fixture-model', 'max'], [ultraModel.model, 'ultra']]) {
  await rpc('turn/start', { threadId: thread.id, model, effort, input: [{ type: 'text', text: 'Reply with the fixture message.' }] });
  let done = false;
  while (!done) {
    const page = await request(`/events?after=${cursor}`);
    cursor = page.cursor;
    for (const entry of page.events) {
      messages.push(entry.message);
      if (entry.message.method === 'turn/completed') {
        assert.equal(entry.message.params.turn.status, 'completed', JSON.stringify(entry.message));
        done = true;
      }
    }
  }
  assert.equal(calls.at(-1).data.model, model);
  const settings = config.models.find(entry => entry.id === model);
  assert.equal(calls.at(-1).data.max_output_tokens, settings?.maxOutputTokens);
  const usage = messages.findLast(message => message.method === 'thread/tokenUsage/updated')?.params.tokenUsage;
  if (settings) assert.equal(usage?.modelContextWindow, settings.contextWindow * 0.95);
  else assert.notEqual(usage?.modelContextWindow, 256000 * 0.95);
  if (effort === 'ultra') {
    // Ultra is a CLI preset, mapped by ModelInfo to a supported inference effort.
    const wireEffort = calls.at(-1).data.reasoning?.effort;
    assert.notEqual(wireEffort, 'ultra');
    assert.ok(ultraModel.supportedReasoningEfforts.some(e => e.reasoningEffort === wireEffort));
    const resumed = await rpc('thread/resume', { threadId: thread.id });
    assert.equal(resumed.reasoningEffort, 'ultra');
    assert.equal(resumed.model, model);
  } else assert.equal(calls.at(-1).data.reasoning?.effort, effort, JSON.stringify(calls.at(-1).data.reasoning));
  }
  const history = await rpc('thread/read', { threadId: thread.id, includeTurns: true });
  assert.equal(history.thread.turns.length, 8);
  assert.ok(messages.some(m => m.method === 'item/agentMessage/delta' && m.params.delta.includes('custom gateway verified')));
  assert.ok(calls.length > 0);
  const names = calls[0].data.tools.flatMap(tool => tool.type === 'namespace' ? tool.tools.map(entry => `${tool.name}.${entry.name}`) : [tool.name ?? tool.type]);
  for (const name of ['exec_command', 'write_stdin', 'update_plan', 'request_user_input']) {
    assert.ok(names.some(entry => entry === name || entry.endsWith(`.${name}`)), `Missing ${name}: ${JSON.stringify(names)}`);
  }
  assert.ok(names.some(name => name.includes('get_current_time')), JSON.stringify(names));
  assert.ok(names.some(name => name.includes('web_fetch')), JSON.stringify(names));
  for (const name of ['view_image', 'multi_agent_v1.spawn_agent', 'multi_agent_v1.wait_agent', 'multi_agent_v1.close_agent']) {
    assert.ok(names.includes(name), `Missing ${name}: ${JSON.stringify(names)}`);
  }
  for (const call of calls) {
    assert.equal(call.path, '/v1/responses');
    assert.equal(call.headers.authorization, 'Bearer custom-fixture-key');
    assert.equal(call.headers['user-agent'], 'Codex Desktop/0.174.0-alpha.17 (Windows 10.0.28000; x86_64) unknown (Codex Desktop; 26.1201.41126)');
    assert.equal(call.headers.originator, 'Codex Desktop');
  }
  assert.equal(await readFile(join(home, 'auth.json'), 'utf8'), auth);
  await bridge.close();
  const official = await startBridge({ token, port: 0, cwd: home, ...providerOptions({}, env) });
  t.after(() => official.close());
  const result = await fetch(`http://127.0.0.1:${official.port}/rpc`, { method: 'POST', headers: { Authorization: `Bearer ${token}` },
    body: JSON.stringify({ method: 'config/read', params: {} }) });
  assert.equal((await result.json()).result.config.model_provider, 'openai');
});
}

test('Android startup pipe reaches the real CLI without putting its key in launch arguments', { timeout: 20000 }, async t => {
  const home = await mkdtemp(join(tmpdir(), 'codex-pipe-'));
  const token = 'cd'.repeat(32);
  const tokenFile = join(home, 'token');
  await writeFile(tokenFile, token);
  const args = [fileURLToPath(new URL('../runtime/bridge.mjs', import.meta.url)), tokenFile, '0', '--bootstrap-stdin'];
  const child = spawn(process.execPath, args, { env: { ...process.env, CODEX_HOME: home }, cwd: home, stdio: ['pipe', 'pipe', 'pipe'] });
  t.after(() => child.kill());
  let errors = '';
  child.stderr.on('data', data => { errors += data; });
  const ready = new Promise((resolve, reject) => {
    let output = '';
    child.stdout.on('data', data => {
      output += data;
      const match = output.match(/listening on 127\.0\.0\.1:(\d+)/);
      if (match) resolve(Number(match[1]));
    });
    child.once('exit', code => reject(new Error(`Bridge exited ${code}: ${errors}`)));
  });
  const searchServer = http.createServer((req, res) => {
    assert.equal(req.headers.authorization, 'Bearer search-pipe-fixture-secret');
    res.writeHead(200, { 'Content-Type': 'application/json' });
    res.end(JSON.stringify({ results: [{ title: 'pipe-search-ok', url: 'https://example.test', content: 'startup-search-fixture' }] }));
  });
  await new Promise(resolve => searchServer.listen(0, '127.0.0.1', resolve));
  t.after(() => new Promise(resolve => { searchServer.closeAllConnections(); searchServer.close(resolve); }));
  child.stdin.end(JSON.stringify({ id: 'android_' + 'b'.repeat(24), baseUrl: 'http://127.0.0.1:1/v1',
    model: 'pipe-model', apiKey: 'pipe-fixture-secret', approvalMode: 'auto',
    search: { enabled: true, revision: 'pipe-fixture', providers: [{ provider: 'tavily',
      endpoint: `http://127.0.0.1:${searchServer.address().port}/search`, apiKey: 'search-pipe-fixture-secret', maxResults: 5 }] } }) + '\n');
  const port = await ready;
  const response = await fetch(`http://127.0.0.1:${port}/rpc`, { method: 'POST', headers: { Authorization: `Bearer ${token}` },
    body: JSON.stringify({ method: 'config/read', params: {} }) });
  const body = await response.json();
  assert.equal(response.status, 200);
  assert.equal(body.result.config.model, 'pipe-model');
  assert.equal(body.result.config.model_provider, 'android_' + 'b'.repeat(24));
  assert.ok(!JSON.stringify(body).includes('pipe-fixture-secret'));
  assert.ok(!errors.includes('pipe-fixture-secret'));
  assert.ok(!JSON.stringify(args).includes('search-pipe-fixture-secret'));
  assert.ok(!JSON.stringify(body).includes('search-pipe-fixture-secret'));
  assert.ok(!errors.includes('search-pipe-fixture-secret'));
  const search = await fetch(`http://127.0.0.1:${port}/search`, { method: 'POST', headers: { Authorization: `Bearer ${token}` },
    body: JSON.stringify({ query: 'startup search' }) });
  assert.equal(search.status, 200);
  assert.equal((await search.json()).results[0].snippet, 'startup-search-fixture');
  assert.equal((await (await fetch(`http://127.0.0.1:${port}/health`, { headers: { Authorization: `Bearer ${token}` } })).json()).permissionMode, 'auto');
  const exited = new Promise(resolve => child.once('exit', resolve));
  await fetch(`http://127.0.0.1:${port}/shutdown`, { method: 'POST', headers: { Authorization: `Bearer ${token}` }, body: '{}' });
  assert.equal(await exited, 0);
});
