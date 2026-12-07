import test from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import { listProviderModels } from '../runtime/models.mjs';
import { startBridge } from '../runtime/bridge.mjs';
import { fileURLToPath } from 'node:url';

async function endpoint(t, handler) {
  const server = http.createServer(handler);
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  t.after(() => new Promise(resolve => { server.closeAllConnections(); server.close(resolve); }));
  return `http://127.0.0.1:${server.address().port}`;
}

test('authenticated bridge lists models from only the configured gateway with its own credential', async t => {
  const url = await endpoint(t, (req, res) => {
    assert.equal(req.url, '/v1/models');
    assert.equal(req.headers.authorization, 'Bearer fixture-key');
    res.setHeader('Content-Type', 'application/json');
    res.end(JSON.stringify({ data: [null, { id: 'vendor/model' }, { id: 'vendor/model' }, { id: 'bad id' },
      { id: 'second', supportedReasoningEfforts: [{ reasoningEffort: 'low' }], defaultReasoningEffort: 'low' }] }));
  });
  const bridge = await startBridge({ token: 'aa'.repeat(32), port: 0, command: process.execPath,
    args: [fileURLToPath(new URL('./fake-codex.mjs', import.meta.url))],
    customProvider: { baseUrl: url + '/v1/' }, env: { ...process.env, CODEX_ANDROID_API_KEY: 'fixture-key' } });
  t.after(() => bridge.close());
  const localUrl = `http://127.0.0.1:${bridge.port}/models`;
  assert.equal((await fetch(localUrl)).status, 401);
  const response = await fetch(localUrl, { headers: { Authorization: 'Bearer ' + 'aa'.repeat(32) } });
  const data = (await response.json()).data;
  assert.deepEqual(data.map(m => m.model), ['vendor/model', 'second']);
  assert.equal(data[0].supportedReasoningEfforts, undefined);
  assert.equal(data[1].supportedReasoningEfforts[0].reasoningEffort, 'low');
  assert.ok(!JSON.stringify(data).includes('fixture-key'));
});

test('redirects never forward provider credentials', async t => {
  let calls = 0;
  const destination = await endpoint(t, (req, res) => { calls++; res.end('{}'); });
  const redirect = await endpoint(t, (req, res) => { res.writeHead(302, { Location: destination }); res.end(); });
  await assert.rejects(listProviderModels({ baseUrl: redirect }, 'fixture-key'), /模型列表连接失败/);
  assert.equal(calls, 0);
});

test('catalog failures are actionable and do not reflect provider response secrets', async t => {
  const url = await endpoint(t, (req, res) => { res.writeHead(401); res.end('fixture-key sensitive-body'); });
  await assert.rejects(listProviderModels({ baseUrl: url }, 'fixture-key'), error =>
    error.message.includes('HTTP 401') && !error.message.includes('fixture-key') && !error.message.includes('sensitive-body'));
});
