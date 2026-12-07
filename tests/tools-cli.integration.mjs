import test from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import { mkdtemp, readFile, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { startBridge } from '../runtime/bridge.mjs';
import { providerOptions } from '../runtime/provider.mjs';

function toolDefinitions(tools) {
  return tools.flatMap(tool => tool.type === 'namespace' ? tool.tools.map(entry => ({ ...entry, namespace: tool.name })) : [tool]);
}

function completeResponse(res, output, index) {
  const response = { id: `resp_tools_${index}`, object: 'response', status: 'completed', output,
    usage: { input_tokens: 10, output_tokens: 5, total_tokens: 15 } };
  res.writeHead(200, { 'Content-Type': 'text/event-stream' });
  const events = [{ type: 'response.created', response: { ...response, status: 'in_progress', output: [] } }];
  output.forEach((item, outputIndex) => {
    events.push({ type: 'response.output_item.added', output_index: outputIndex, item });
    events.push({ type: 'response.output_item.done', output_index: outputIndex, item });
  });
  events.push({ type: 'response.completed', response });
  for (const event of events) res.write(`event: ${event.type}\ndata: ${JSON.stringify(event)}\n\n`);
  res.end();
}

test('pinned CLI executes model-selected commands, plans, questions, MCP search/fetch/clock and native patches', { timeout: 90000 }, async t => {
  const home = await mkdtemp(join(tmpdir(), 'codex-model-tools-'));
  const phases = [
    { name: 'exec_command', arguments: { cmd: "printf 'tool-execution-ok' > tool-result.txt; cat tool-result.txt", workdir: home, max_output_tokens: 500 }, expected: 'tool-execution-ok' },
    { name: 'exec_command', arguments: { cmd: 'read -r reply; printf "stdin-fixture-%s\\n" "$reply"', workdir: home, tty: true, yield_time_ms: 1000, max_output_tokens: 500 }, expected: 'session ID', captureSession: true },
    { name: 'write_stdin', arguments: { chars: 'ok\n', yield_time_ms: 1000, max_output_tokens: 500 }, expected: 'stdin-fixture-ok' },
    { name: 'update_plan', arguments: { plan: [{ step: 'Verify model tools', status: 'completed' }] }, expected: 'Plan updated' },
    { name: 'request_user_input', arguments: { questions: [{ id: 'next_step', header: 'Continue', question: 'Continue the fixture?',
      options: [{ label: 'Continue', description: 'Run the next fixture.' }, { label: 'Stop', description: 'End the fixture.' }] }] }, expected: 'Continue' },
    { name: 'get_current_time', arguments: { timezone: 'UTC' }, expected: 'UTC' },
    { name: 'web_fetch', arguments: {}, expected: 'web-fetch-fixture-ok' },
    { name: 'web_search', arguments: { query: 'search fixture' }, expected: 'web-search-fixture-ok' },
    { name: 'browser_navigate', arguments: {}, expected: 'browser-page-fixture-ok' },
    { name: 'browser_click', arguments: { ref: 'r1', snapshot_id: 'browser-snapshot-fixture' }, expected: 'browser-click-fixture-ok' },
    { name: 'apply_patch', input: '*** Begin Patch\n*** Add File: patched.txt\n+native-patch-fixture-ok\n*** End Patch\n', expected: 'patched.txt', knownModel: true },
    { name: 'exec', input: `text(ALL_TOOLS.filter(tool => /update_plan|get_current_time|web_fetch|web_search/.test(tool.name)).map(tool => tool.name)); text(await tools.exec_command({ cmd: 'printf code-mode-tools-ok', workdir: ${JSON.stringify(home)} })); const search = ALL_TOOLS.find(tool => /web_search$/.test(tool.name)); text(await tools[search.name]({ query: 'code mode search' }));`,
      expected: 'code-mode-tools-ok', codeMode: true },
  ];
  let phaseIndex = 0, requests = 0, issued = false;
  const errors = [], observed = [];
  const server = http.createServer(async (req, res) => {
    if (req.url === '/search-provider') {
      assert.equal(req.headers.authorization, 'Bearer search-cli-fixture-key');
      let raw = ''; for await (const chunk of req) raw += chunk;
      assert.ok(['search fixture', 'code mode search'].includes(JSON.parse(raw).query));
      res.writeHead(200, { 'Content-Type': 'application/json' });
      res.end(JSON.stringify({ results: [{ title: 'web-search-fixture-ok', url: 'https://example.test/search', content: 'web-search-fixture-ok' }] })); return;
    }
    if (req.url === '/command') {
      assert.equal(req.headers.authorization, `Bearer ${'ef'.repeat(32)}`);
      let raw = ''; for await (const chunk of req) raw += chunk;
      const args = JSON.parse(raw);
      res.writeHead(200, { 'Content-Type': 'application/json' });
      res.end(JSON.stringify({ snapshot_id: 'browser-snapshot-fixture', elements: [{ ref: 'r1', name: 'Continue' }],
        text: args.action === 'click' ? 'browser-click-fixture-ok' : 'browser-page-fixture-ok' })); return;
    }
    if (req.url === '/fixture-text') {
      assert.equal(req.headers.authorization, undefined);
      res.writeHead(200, { 'Content-Type': 'text/plain' }); res.end('web-fetch-fixture-ok'); return;
    }
    try {
      assert.equal(req.url, '/v1/responses');
      let raw = '';
      for await (const chunk of req) raw += chunk;
      const data = JSON.parse(raw);
      if (!(data.tools ?? []).length && JSON.stringify(data.input.at(-1)).includes('CONTEXT CHECKPOINT COMPACTION')) {
        completeResponse(res, [{ id: 'msg_compaction', type: 'message', role: 'assistant', status: 'completed',
          content: [{ type: 'output_text', text: 'Fixture tools executed successfully. Continue with the next requested tool.', annotations: [] }] }], ++requests);
        return;
      }
      const phase = phases[phaseIndex];
      requests++;
      if (!issued) {
        const tools = [...(data.tools ?? []), ...data.input.filter(item => item.type === 'additional_tools').flatMap(item => item.tools)];
        const definitions = toolDefinitions(tools);
        const definition = definitions.find(tool => tool.name === phase.name);
        assert.ok(definition, `Missing ${phase.name} for ${data.model}: ${JSON.stringify(definitions.map(tool => tool.name))}`);
        const call = { id: `tool_${phaseIndex}`, call_id: `call_tools_${phaseIndex}`, name: definition.name,
          ...(definition.namespace ? { namespace: definition.namespace } : {}) };
        if (definition.type === 'custom') Object.assign(call, { type: 'custom_tool_call', input: phase.input });
        else Object.assign(call, { type: 'function_call', arguments: JSON.stringify(phase.arguments) });
        issued = true;
        observed.push({ name: phase.name, namespace: definition.namespace });
        completeResponse(res, [call], requests);
      } else {
        const output = data.input.findLast(item => item.call_id === `call_tools_${phaseIndex}` && item.type.endsWith('_output'));
        assert.ok(output, `Missing output for ${data.model}: ${JSON.stringify(data.input.map(item => item.type))}`);
        assert.ok(JSON.stringify(output.output).includes(phase.expected), JSON.stringify(output));
        if (phase.codeMode) {
          for (const name of ['update_plan', 'get_current_time', 'web_fetch', 'web_search', 'web-search-fixture-ok']) assert.ok(JSON.stringify(output.output).includes(name), JSON.stringify(output));
        }
        if (phase.captureSession) {
          const sessionId = JSON.stringify(output.output).match(/session ID (\d+)/)?.[1];
          assert.ok(sessionId, JSON.stringify(output));
          phases[phaseIndex + 1].arguments.session_id = Number(sessionId);
        }
        completeResponse(res, [{ id: `msg_tools_${requests}`, type: 'message', role: 'assistant', status: 'completed',
          content: [{ type: 'output_text', text: `${phase.name} verified`, annotations: [] }] }], requests);
      }
    } catch (error) { errors.push(error); res.writeHead(500); res.end('{}'); }
  });
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  t.after(() => new Promise(resolve => { server.closeAllConnections(); server.close(resolve); }));
  phases.find(phase => phase.name === 'web_fetch').arguments.url = `http://127.0.0.1:${server.address().port}/fixture-text`;
  phases.find(phase => phase.name === 'browser_navigate').arguments.url = `http://127.0.0.1:${server.address().port}/fixture-page`;
  const browserTokenFile = join(home, 'browser-token');
  await writeFile(browserTokenFile, 'ef'.repeat(32));
  const token = 'ef'.repeat(32);
  const config = { id: 'android_' + 'c'.repeat(24), baseUrl: `http://127.0.0.1:${server.address().port}/v1`, model: 'fixture-tools-model', apiKey: 'tools-fixture-key' };
  const bridge = await startBridge({ token, port: 0, cwd: home, pollMs: 100,
    searchConfig: { enabled: true, revision: 'cli-fixture', providers: [
      { provider: 'tavily', endpoint: `http://127.0.0.1:${server.address().port}/search-provider`, apiKey: 'search-cli-fixture-key', maxResults: 5 }] },
    ...providerOptions(config, { ...process.env, CODEX_HOME: home, CODEX_ANDROID_BROWSER_ENDPOINT: `http://127.0.0.1:${server.address().port}`,
      CODEX_ANDROID_BROWSER_TOKEN_FILE: browserTokenFile, CODEX_ANDROID_SEARCH_TOKEN_FILE: browserTokenFile }) });
  t.after(() => bridge.close());
  const request = async (path, body) => {
    const response = await fetch(`http://127.0.0.1:${bridge.port}${path}`, { method: body ? 'POST' : 'GET',
      headers: { Authorization: `Bearer ${token}` }, body: body ? JSON.stringify(body) : undefined });
    const result = await response.json();
    assert.equal(response.status, 200, JSON.stringify(result));
    return result;
  };
  const rpc = async (method, params = {}) => (await request('/rpc', { method, params })).result;
  assert.equal((await request('/health')).ready, true, JSON.stringify(await request('/events?after=0')));
  const catalog = (await rpc('model/list', { limit: 100 })).data;
  const knownModel = catalog.find(model => model.model === 'gpt-5.5');
  assert.ok(knownModel);
  const codeModel = catalog.find(model => model.supportedReasoningEfforts.some(effort => effort.reasoningEffort === 'ultra'));
  assert.ok(codeModel);
  const { thread } = await rpc('thread/start', { cwd: home, modelProvider: config.id, model: config.model,
    ephemeral: false, sandbox: 'danger-full-access', approvalPolicy: 'untrusted' });
  let cursor = 0;
  const messages = [];
  for (const phase of phases) {
    issued = false;
    const model = phase.codeMode ? codeModel.model : phase.knownModel ? knownModel.model : config.model;
    const target = phase.codeMode || phase.knownModel ? (await rpc('thread/start', { cwd: home, modelProvider: config.id, model,
      ephemeral: false, sandbox: 'danger-full-access', approvalPolicy: 'untrusted' })).thread : thread;
    const { turn } = await rpc('turn/start', { threadId: target.id, model,
      input: [{ type: 'text', text: `Run ${phase.name} for the fixture.` }] });
    let done = false;
    const deadline = Date.now() + 20000;
    while (!done && Date.now() < deadline) {
      if (errors.length) throw errors[0];
      const pending = (await request('/pending')).requests;
      for (const entry of pending) {
        const result = entry.method === 'mcpServer/elicitation/request'
          ? { action: 'accept', content: {}, _meta: null }
          : entry.method.endsWith('/requestUserInput') ? { answers: { next_step: { answers: ['Continue'] } } } : { decision: 'accept' };
        await request('/respond', { id: entry.id, result });
      }
      const page = await request(`/events?after=${cursor}`);
      cursor = page.cursor;
      for (const { message } of page.events) {
        messages.push(message);
        if (message.method === 'turn/completed' && message.params.turn.id === turn.id) {
          if (errors.length) throw errors[0];
          assert.equal(message.params.turn.status, 'completed', JSON.stringify(message));
          done = true;
        }
      }
    }
    assert.equal(done, true, `${phase.name} did not complete: ${JSON.stringify(messages.slice(-6))}`);
    phaseIndex++;
  }
  assert.equal(await readFile(join(home, 'tool-result.txt'), 'utf8'), 'tool-execution-ok');
  assert.equal(await readFile(join(home, 'patched.txt'), 'utf8'), 'native-patch-fixture-ok\n');
  assert.equal(observed.length, phases.length);
  assert.ok(messages.some(message => message.method === 'turn/plan/updated'));
  assert.ok(messages.some(message => message.method === 'item/tool/requestUserInput'));
  assert.ok(messages.some(message => message.method === 'item/completed' && message.params.item.type === 'dynamicToolCall'));
  assert.ok(messages.some(message => message.method === 'item/completed' && message.params.item.type === 'fileChange'));
  // Native tools must never arrive with an MCP server prefix.
  assert.ok(!observed.some(entry => String(entry.namespace ?? '').includes('codex_android')));
  assert.ok(!JSON.stringify(messages).includes('mcp__codex_android'));
});
