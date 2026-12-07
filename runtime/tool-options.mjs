export function toolOptions() {
  // Local tools are registered per thread as native dynamic tools, so the model calls web_search and
  // browser_* directly instead of an mcp__codex_android__ prefixed copy. The hosted Responses web_search
  // tool is disabled because codex-android provides its own provider-backed tool with the same name.
  return ['-c', 'features.default_mode_request_user_input=true',
    '-c', 'tools.update_plan.enabled=true',
    '-c', 'web_search="disabled"'];
}
