import test from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import { startProviderProxy } from '../runtime/provider-proxy.mjs';
import { providerOptions } from '../runtime/provider.mjs';

async function fixture(t, handler) {
  const calls = [];
  const server = http.createServer(async (req, res) => {
    let body = '';
    for await (const chunk of req) body += chunk;
    calls.push({ path: req.url, headers: req.headers, body: JSON.parse(body) });
    if (handler) handler(req, res);
    else { res.writeHead(200, { 'Content-Type': 'text/event-stream' }); res.end('data: streamed\n\n'); }
  });
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  t.after(() => { server.closeAllConnections(); server.close(); });
  const proxy = await startProviderProxy({ baseUrl: `http://127.0.0.1:${server.address().port}/gateway/v1`, models: [
    { id: 'first', maxOutputTokens: 64000 }, { id: 'second', maxOutputTokens: 32000 },
  ] }, 'fixture-secret');
  t.after(() => proxy.close());
  const request = (data, path = '/responses', headers = {}) => fetch(proxy.baseUrl + path, { method: 'POST',
    headers: { Authorization: 'Bearer fixture-secret', ...headers }, body: JSON.stringify(data) });
  return { calls, request };
}

test('applies each model output limit, preserves stream, prefix, stricter limits and unconfigured defaults', async t => {
  const { calls, request } = await fixture(t);
  const headers = {
    'User-Agent': 'Codex Desktop/0.174.0-alpha.17 (Windows 10.0.28000; x86_64) unknown (Codex Desktop; 26.1201.41126)',
    originator: 'Codex Desktop',
  };
  for (const [model, requested, expected] of [['first', undefined, 64000], ['second', undefined, 32000],
    ['first', 120, 120], ['first', 90000, 64000], ['unknown', undefined, undefined]]) {
    const response = await request({ model, max_output_tokens: requested, input: [{ role: 'user', content: '你好' }] }, '/responses', headers);
    assert.equal(response.status, 200);
    assert.equal(await response.text(), 'data: streamed\n\n');
    assert.equal(calls.at(-1).path, '/gateway/v1/responses');
    assert.equal(calls.at(-1).body.max_output_tokens, expected);
    assert.equal(calls.at(-1).body.input[0].content, '你好');
    assert.equal(calls.at(-1).headers.authorization, 'Bearer fixture-secret');
  }
  const compact = { model: 'first', input: [] };
  await (await request(compact, '/responses/compact', headers)).text();
  assert.deepEqual(calls.at(-1).body, compact);
  for (const call of calls) {
    assert.equal(call.headers['user-agent'], headers['User-Agent']);
    assert.equal(call.headers.originator, headers.originator);
  }
});

test('rejects unauthenticated, browser, unsupported path and malformed calls before upstream access', async t => {
  const { calls, request } = await fixture(t);
  assert.equal((await request({}, '/responses', { Authorization: 'Bearer wrong' })).status, 401);
  assert.equal((await request({}, '/responses', { Origin: 'https://example.test' })).status, 401);
  assert.equal((await request({}, '/other')).status, 404);
  assert.equal((await request(null)).status, 400);
  assert.equal((await request({}, '/responses', { 'Content-Encoding': 'gzip' })).status, 415);
  assert.equal(calls.length, 0);
});

test('passes provider error responses and rejects redirects without following them', async t => {
  const { request } = await fixture(t, (req, res) => {
    if (req.headers['x-redirect']) { res.writeHead(302, { Location: 'https://example.test/secret' }); res.end(); }
    else { res.writeHead(429, { 'Content-Type': 'application/json' }); res.end('{"error":{"message":"fixture rate limit"}}'); }
  });
  const response = await request({ model: 'first' });
  assert.equal(response.status, 429);
  assert.equal((await response.json()).error.message, 'fixture rate limit');
  const redirect = await request({ model: 'first' }, '/responses', { 'X-Redirect': 'true' });
  assert.equal(redirect.status, 502);
  assert.ok(!(await redirect.text()).includes('fixture-secret'));
});

test('validates bootstrap token limits without echoing model or credential values', () => {
  const config = { id: 'android_' + 'a'.repeat(24), baseUrl: 'https://example.test/v1', model: 'first', apiKey: 'fixture-secret' };
  for (const model of [{ id: 'bad model' }, { id: 'first', contextWindow: -1 }, { id: 'first', maxOutputTokens: 0.1 },
    { id: 'first', contextWindow: 100, maxOutputTokens: 101 }, { id: 'first', contextWindow: 1e20 }]) {
    assert.throws(() => providerOptions({ ...config, models: [model] }), { message: 'Invalid model settings' });
  }
});
