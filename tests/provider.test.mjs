import test from 'node:test';
import assert from 'node:assert/strict';
import { providerOptions } from '../runtime/provider.mjs';
import { toolOptions } from '../runtime/tool-options.mjs';

const config = { id: 'android_' + 'a'.repeat(24), baseUrl: 'https://gateway.example/v1',
  model: 'vendor/model', apiKey: 'fixture-secret' };

test('routes third-party credentials through env without changing the parent or command line', () => {
  const parent = { PATH: '/bin', OPENAI_API_KEY: 'official-fixture' };
  const result = providerOptions(config, parent);
  assert.equal(result.env.CODEX_ANDROID_API_KEY, config.apiKey);
  assert.equal(parent.CODEX_ANDROID_API_KEY, undefined);
  assert.ok(!JSON.stringify(result.args).includes(config.apiKey));
  assert.ok(result.args.includes('model="vendor/model"'));
  assert.ok(result.args.includes(`model_provider="${config.id}"`));
  assert.ok(result.args.some(a => a.includes('requires_openai_auth = false')));
  assert.ok(result.args.some(a => a.includes('wire_api = "responses"')));
});

test('official mode drops stale third-party env and overrides the provider selection', () => {
  const result = providerOptions({}, { CODEX_ANDROID_API_KEY: 'stale', OPENAI_API_KEY: 'official-fixture' });
  assert.equal(result.env.CODEX_ANDROID_API_KEY, undefined);
  assert.equal(result.env.OPENAI_API_KEY, 'official-fixture');
  assert.deepEqual(result.args, [...toolOptions(), '-c', 'model_provider="openai"', 'app-server']);
});

test('official and third-party providers register the same portable model tools', () => {
  const options = toolOptions();
  for (const provider of [{}, config]) {
    const result = providerOptions(provider);
    assert.deepEqual(result.args.slice(0, options.length), options);
    assert.ok(result.args.includes('features.default_mode_request_user_input=true'));
    // Local tools are native dynamic tools now, so no MCP server may shadow them with a prefixed copy.
    assert.ok(!result.args.some(arg => arg.includes('mcp_servers')));
    assert.ok(result.args.includes('web_search="disabled"'));
  }
});

test('rejects invalid bootstrap without echoing credentials', () => {
  for (const override of [{ baseUrl: 'file:///key' }, { baseUrl: 'https://user:secret@gateway.example' },
    { apiKey: 'key\nInjected' }, { model: 'bad\nmodel' }, { id: 'bad.inject' }]) {
    assert.throws(() => providerOptions({ ...config, ...override }), { message: 'Invalid provider settings' });
  }
});
