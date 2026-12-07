import { createInterface } from 'node:readline';
const send = value => process.stdout.write(JSON.stringify(value) + '\n');
let initialized = false;
let capabilities;
for await (const line of createInterface({ input: process.stdin })) {
  const message = JSON.parse(line);
  if (message.method === 'initialize') {
    capabilities = message.params.capabilities;
    send({ id: message.id, result: { userAgent: 'fixture-codex' } });
  } else if (message.method === 'initialized') {
    initialized = true;
  } else if (!message.method && 'result' in message) {
    send({ method: 'fixture/answer', params: { id: message.id, result: message.result } });
  } else if (!message.method && message.error) {
    send({ method: 'fixture/unsupported', params: message.error });
  } else if (!initialized) {
    send({ id: message.id, error: { code: -32600, message: 'Handshake missing' } });
  } else if (message.method === 'fixture/stream') {
    send({ method: 'item/agentMessage/delta', params: { threadId: 'thread-1', itemId: 'item-1', delta: '你好，手机' } });
    send({ id: message.id, result: { streamed: true } });
  } else if (message.method === 'fixture/approval') {
    send({ id: 'approval-1', method: 'item/commandExecution/requestApproval', params: { threadId: 'thread-1', turnId: 'turn-1', command: 'git status' } });
    send({ id: message.id, result: {} });
  } else if (message.method === 'fixture/capabilities') {
    send({ id: message.id, result: capabilities });
  } else if (message.method === 'fixture/request') {
    send(message.params);
    send({ id: message.id, result: {} });
  } else if (message.method === 'fixture/tool') {
    send({ id: 'tool-1', method: 'item/tool/call', params: { threadId: 'thread-1', turnId: 'turn-1', callId: 'call-1',
      tool: message.params?.tool ?? 'get_current_time', arguments: message.params?.arguments ?? { timezone: 'UTC' } } });
    send({ id: message.id, result: {} });
  } else if (message.method === 'fixture/permissions') {
    send({ id: 'permissions-1', method: 'item/permissions/requestApproval', params: { threadId: 'thread-1', turnId: 'turn-1',
      itemId: 'item-1', cwd: '/root', startedAtMs: 1, reason: 'network access', permissions: { network: { enabled: true } } } });
    send({ id: message.id, result: {} });
  } else if (message.method === 'fixture/unsupported') {
    send({ id: 'unknown-1', method: 'future/request', params: {} });
    send({ id: message.id, result: {} });
  } else if (message.method === 'fixture/flood') {
    for (let i = 0; i < 8; i++) send({ method: 'fixture/tick', params: { i } });
    send({ id: message.id, result: {} });
  } else if (message.method === 'fixture/exit') {
    process.exit(7);
  } else if (message.method === 'fixture/hang') {
    // Deliberately leave the request pending to verify timeout cleanup.
  } else {
    send({ id: message.id, result: { method: message.method, params: message.params } });
  }
}
