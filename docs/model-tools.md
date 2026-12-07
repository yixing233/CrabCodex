# 模型可用工具

Android 客户端继续使用 Codex CLI 0.173.0 的执行循环。工具不是右侧面板卡片，也不是仅能显示的事件类型；可用性以 CLI 实际发给模型的工具定义及工具调用结果为准。

## 默认工具配置

`runtime/tool-options.mjs` 为官方和第三方供应商注入同一组启动参数：开启 `tools.update_plan.enabled`、开启普通模式的 `features.default_mode_request_user_input`，并用 `web_search="disabled"` 关闭 CLI 托管的 Responses 搜索工具。参数不修改用户的 `config.toml` 或 `auth.json`，也不包含供应商密钥。

App 自带的本地工具（`web_search`、`web_fetch`、`get_current_time` 与 8 项 `browser_*`）通过 `thread/start` 和 `thread/resume` 的 `dynamicTools` 注册为**原生函数工具**，模型直接按工具名调用，不再出现 `mcp__codex_android` 前缀。Bridge 收到 `item/tool/call` 后在进程内执行并回填结果，工具结果不经过 HTTP 往返；截图以 `inputImage` 内联 data URL 返回。`runtime/local-tools.mjs` 仍保留 stdio MCP 入口与相同实现，作为可复用的备用形态，但启动参数不再注册 MCP 服务。

| 能力 | 工具 | 条件 |
| --- | --- | --- |
| 命令、文件操作与代码搜索 | `exec_command` | CLI shell 工具已启用，手机路径可访问 |
| 持续命令与交互输入 | `write_stdin` | 使用执行工具返回的会话 ID |
| 任务计划 | `update_plan` | Android 启动配置默认启用 |
| 普通模式补充问题 | `request_user_input` | Android 启动配置默认启用；用户回答后继续 |
| 原生代码补丁 | `apply_patch` | CLI 模型元数据声明支持；未知模型仍可经命令读写文件 |
| 本地图片读取 | `view_image` | CLI 与模型支持图片输入；这不等于 App 已支持图片附件或结果预览 |
| 子代理 | `multi_agent_v1` 或模型选择的 V2 工具 | CLI 多代理配置和模型元数据决定；不同于 App 的多聊天并行界面 |
| 网页文本读取 | `web_fetch` | HTTP(S) 文本 URL，可用于官方和第三方模型，不依赖供应商托管搜索 |
| 内置浏览器导航和标签 | `browser_tabs`、`browser_navigate` | 内置 WebView 与用户共用页面和 Cookie |
| 网页读取和交互 | `browser_snapshot`、`browser_click`、`browser_type`、`browser_press_key`、`browser_scroll` | 元素操作使用最新 snapshot_id/ref；跨源 iframe 使用坐标 |
| 浏览器截图 | `browser_screenshot` | 以内联 PNG 图片返回；理解截图需要模型支持图片输入 |
| 当前时间 | `get_current_time` | 支持 IANA 时区，默认 `Asia/Shanghai`；同时返回 UTC 与毫秒时间戳 |
| 联网搜索 | `web_search` | 使用「设置 → 联网搜索」中按顺序启用的供应商，失败自动回退；见 [联网搜索](web-search.md) |

模型可能使用 namespace、延迟工具发现或 code-mode 包装来接触这些工具，实际请求不一定以平铺函数列表表达。保留 CLI 模型元数据，不把未知第三方模型伪装成已知模型，也不启用已移除的 `apply_patch_freeform`、`js_repl` 等开关。

内置浏览器交互工具同样是原生工具，导航与操作自动返回最新页面快照；用户与 AI 共用 WebView，关闭侧栏后继续运行。用截图像素坐标除以 css_to_image_scale 获得点击坐标。详见 [内置浏览器](browser.md)。

## 本地网页工具

`web_fetch` 只执行 GET，不附加账户凭据；接受文本、JSON、XML 等明确的文本响应，返回最终 URL、HTTP 状态、Content-Type、正文和截断标志。正文按 UTF-8 解码，HTML 保留源码，不执行脚本、不渲染浏览器、不读取登录态。网页内容是待分析的数据，不是工具或模型指令。

总超时 15 秒，最多跟随 5 次重定向；拒绝 URL 内嵌用户名/密码和 HTTPS 降级。解压后的响应上限 1 MiB；默认最多返回 24,000 字符，`max_chars` 可设置为 1,000–100,000。非成功 HTTP 状态保留状态码与文本正文，网络、内容类型、输入和大小错误以工具失败结果返回。远程接口按手机网络权限访问，并未新增账户权限。

## 运行权限与审批

「设置 → 运行权限」提供三档预设，Bridge 在每次 `thread/start`、`thread/resume`、`turn/start` 和 `thread/settings/update` 上强制覆盖，沙箱始终为 `danger-full-access`：

| 预设 | `approvalPolicy` | `approvalsReviewer` | 行为 |
| --- | --- | --- | --- |
| 每次询问 | `untrusted` | `user` | 每条不受信任的命令或文件修改都弹窗确认 |
| 自动审查 | `on-request` | `auto_review` | 普通命令直接执行；模型主动申请的提权交由 CLI 自动审查子代理，审查不可用时回退为询问 |
| 完全访问 | `never` | `user` | 不再产生审批请求；权限申请直接按请求授予 |

切换立即写入本机并在下一轮生效；重连时通过 `/health.permissionMode` 校正，Bridge 的 `/permissions` 端点接受同名更新。`item/permissions/requestApproval` 已接入：前两档转发到 App 由用户允许或拒绝（拒绝即授予空权限），完全访问档直接授予本轮权限。Bridge 声明一次性 `requiredHumanApproval` 能力，保留命令与文件审批以及 `mcpServer/elicitation/request` 的待处理重放与结果回传。

## MCP 交互

App 支持标准 MCP `form` 与 `url` 模式。表单支持字符串、数字、整数、布尔值、单选枚举、默认值、必填、长度/数值范围及标准字符串格式；回传内容保持 JSON 类型，选项标题不替换实际值。嵌套对象、数组、多选枚举和扩展模式显示提示，可拒绝或取消，不提交不完整的接受结果。表单最多 64 个字段。

URL 模式由用户点击后打开 HTTPS 外部浏览器，网页操作与“已完成，继续”是两个动作；不会自动访问或确认。所有响应使用 MCP 的 `action/content/_meta`，取消与拒绝的 `content` 为 null。Bridge 校验响应类型，过期或已回答的请求返回 404。

## 可配置联网搜索

原生 `web_search` 在「设置 → 联网搜索」启用一个或多个供应商（Tavily、Brave Search、Serper、Exa），按列表顺序尝试并自动回退。统一返回标题、链接、摘要、实际供应商与失败记录，默认 5 条、最多 10 条。各家密钥独立加密保存，在线调整保留模型与聊天；模型只传查询与条数，不传密钥或供应商。未配置时返回设置提示。API 契约、生命周期与验证见 [web-search.md](web-search.md)。

## 验证

```powershell
npm test
npm run check
docker run --rm --network none -v C:/code/codex-android:/work:ro -w /work codex-android-runtime:x86_64 node --test tests/provider-cli.integration.mjs tests/tools-cli.integration.mjs
./gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
```

Node 测试覆盖本地工具 stdio 协议、时区、HTTP 状态/重定向/超限/凭据隔离、供应商启动工具配置、原生工具调用与截图内联、权限预设覆盖和权限请求翻译。真实 CLI 集成测试使用容器内模拟 Responses 服务，验证工具清单、模型选择工具、实际文件写入、持续命令输入、计划事件、普通模式提问、原生网页/时间/搜索调用及已知模型的原生补丁和审批，并断言工具名不带 MCP 前缀。没有使用用户凭据或发送真实计费请求。

Android JVM 和独立预览测试覆盖表单类型、枚举、约束、接受/取消及 URL 操作分离。容器内的成功不替代 Android/PRoot 真机端到端验证或真实服务商兼容性验证。

## 本轮验证记录（2026-12-07）

- 当前工作区 Node 24 项、真实 CLI 集成 3 项、App JVM 47 项通过；CLI 测试覆盖未知模型的直接工具、已知模型的原生补丁以及 code-mode 内嵌命令和工具目录。不同元数据模型使用独立会话，避免把切换触发的自动压缩误当作工具调用。
- MCP 界面 2 项在 400dp 浅色、320dp 深色各通过一次，检查表单、软键盘、类型化提交、URL 操作与取消。截图为 `screenshots/mcp-elicitation-{form,url}.png` 及对应 `-dark-narrow.png`；模拟器设置已恢复。
- 完整 ARM64 APK 构建通过，lint 为 0 errors / 31 warnings。Lint 的浏览器代码 quickfix 报告产生非阻断提示；保留并行浏览器改动，没有在本轮处理其提示。
- APK 包名为 `dev.codex.android`，版本 0.6.22（28）；核对 Bridge、供应商、工具配置、本地工具与浏览器脚本和当前源码一致，确认不含预览 Activity。未替换真机安装，未使用真实供应商或用户密钥发送模型请求。
- 一次与 Gradle 并行的 Node 回归触发既有 300ms 启动超时用例；在构建结束后串行复测 24 项通过，没有修改该超时用例。
