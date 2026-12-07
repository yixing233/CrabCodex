# 联网搜索

「设置 → 联网搜索」是供应商列表页：顶部显示已启用数量，四家供应商按**优先级顺序**排列，每行标记「优先 / 已启用 / 已配置 / 未配置」，并带上下移动按钮。点击一行进入该供应商的配置页，填写 API key、打开启用开关并保存；保存后返回列表，状态随之更新。列表顺序即回退顺序：排在最前的已启用供应商先回答，失败后依次尝试后面的。搜索配置独立于 ChatGPT / 第三方模型账户；各家分别保存端点与密钥，调整顺序或开关保留模型、思考档位、当前聊天和历史。

| 供应商 | 默认完整 API 端点 | 请求与鉴权 | 结果来源 |
| --- | --- | --- | --- |
| Tavily | `https://api.tavily.com/search` | POST，`Authorization: Bearer`；固定 basic 搜索，不请求生成答案或全文 | `results[].title/url/content` |
| Brave Search | `https://api.search.brave.com/res/v1/web/search` | GET，`X-Subscription-Token`；`q/count`，只请求 web，关闭文本装饰 | `web.results[].title/url/description` |
| Serper · Google | `https://google.serper.dev/search` | POST，`X-API-KEY`；`q/num`，取标准 10 条并按工具请求截取 | `organic[].title/link/snippet` |
| Exa | `https://api.exa.ai/search` | POST，`x-api-key`；auto 搜索，开启 highlights | `results[].title/url/highlights` |

使用对应供应商的搜索 API 密钥，而非模型 API key。账户套餐、额度和网络连通性由供应商决定，保存配置本身不发送计费请求。当前每家保存一套配置，通过自定义端点连接兼容代理；填写完整 `/search` 路径，Brave 使用完整 `/res/v1/web/search` 路径，而非模型 Base URL。

默认返回 5 条，可在供应商配置页调整为 1–10 条。模型通过原生工具 `web_search` 调用（不带 MCP 前缀）：

```json
{"query":"Android Compose 最新版本","max_results":5}
```

仅 `query` 必填；省略 `max_results` 使用保存值。查询最多 600 字符，Brave 还限制最多 75 个空白分隔的单词。结果统一为：

```json
{
  "provider":"tavily",
  "query":"Android Compose 最新版本",
  "results":[{"title":"文档标题","url":"https://example.com/docs","snippet":"搜索摘要"}],
  "truncated":false,
  "attempts":[{"provider":"brave","error":"Search provider returned HTTP 500"}]
}
```

`provider` 是实际回答的供应商，`attempts` 记录此前失败的供应商与简短原因（成功且无回退时为空数组）。部分结果另含 `publishedDate` 或 `score`。过滤非 HTTP(S) 链接、内嵌凭据与重复 URL；标题最多 500 字符、摘要最多 2000 字符，整体最多 10 条。超出数量或文本限制时标记 `truncated`。搜索结果作为外部数据处理，模型应引用链接并用 `web_fetch` 或内置浏览器继续读取页面。

## 优先级与回退

- 列表顺序持久化在 `web_search` preferences 的 `order` 中；上下移动立即保存并同步到 Bridge，不需要重新填写密钥。
- 只有「已启用且有密钥」的供应商参与回退；未配置或已关闭的供应商被跳过，不会消耗时间预算。
- 参数校验先于任何请求：查询为空、超长或 `max_results` 越界直接报错，不会触发回退。Brave 的 75 词限制属于供应商约束，只跳过 Brave。
- 单家超时 8 秒，整条回退链共享 18 秒预算；预算耗尽后剩余供应商不再尝试，并在 `attempts` 中标记。
- 全部失败时返回 `Web search failed for every configured provider: <供应商>: <原因>; …`，原因已脱敏，不含密钥。

## 保存与生命周期

- 搜索密钥使用独立 Android Keystore AES-GCM 密钥加密，配置进入独立 `web_search` preferences。公开 ViewModel/Compose 状态仅含 `hasKey`；未保存密钥只驻留内存，Activity 重建清空输入。
- 编辑时 API key 留空保留此供应商的已保存密钥；修改端点后需重新填写。每个供应商有自己的启用开关，保存一家不会影响其它家；关闭只把该供应商移出回退链，配置仍然保留。「删除此供应商配置」需确认。
- 启动通过私有 stdin 将按顺序排列的已启用供应商注入 Bridge；在线保存、删除和排序通过已有随机 bearer token 保护的 `/search/config` 更新 Bridge 内存，不重启 CLI，也不清空聊天。重连通过 `/health.searchRevision` 同步，保存后发生同步故障会提示重新连接。
- 旧版本的「单一活动供应商」配置在首次读取时迁移为有序列表：原活动供应商保持启用，其余保持未启用。
- 搜索 API key 只存在于 App 与 Bridge 进程内，不进入 CLI 环境变量、命令行、工具参数、`config.toml`、`auth.json`、事件或诊断日志。所有搜索端点继承 Bridge 的鉴权与 Origin 拒绝规则。执行环境仍共享 Android UID，这些规则不构成独立进程隔离。
- 工具始终以原生 `web_search` 提供；未启用任何供应商时返回设置提示，不自动使用模型账户密钥。CLI 托管的 Responses `web_search` 已通过 `web_search="disabled"` 关闭，避免与本地工具重名。

## 请求边界

公网端点要求 HTTPS，明确配置的本机 loopback 代理允许 HTTP。端点禁止 URL 内嵌凭据、查询参数与片段；不跟随重定向，避免把密钥转发给另一地址。解压后的响应上限 1 MiB，同时最多 3 次搜索；不自动重试同一家供应商，失败即回退到下一家。

认证失败、套餐权限、限流/额度、HTTP 故障、格式异常、网络故障和超时返回简短提示，不回显供应商错误正文。服务商结果中恰好出现的已保存密钥也会脱敏。搜索与网页读取不附带内置浏览器 cookies。

## 验证

`tests/search.test.mjs` 使用本机模拟 API 覆盖四家契约、参数、统一结果、超限、重定向、错误脱敏、鉴权、动态配置、并发上限、顺序回退、尝试记录与共享时间预算。真实 CLI 测试验证私有启动管道、模型实际调用原生 `web_search`，以及 code-mode 模型通过 `exec` 调用搜索。JVM 与独立预览测试覆盖配置校验、Keystore 加密、排序/回退链、删除、迁移、聊天偏好独立性、Activity 重建与表单操作。

官方 API 参考（核对日期：2026-12-07）：[Tavily Search](https://docs.tavily.com/documentation/api-reference/endpoint/search)、[Brave Web Search](https://api-dashboard.search.brave.com/api-reference/web/search/get)、[Serper / API Playground](https://serper.dev/)、[Exa Search](https://exa.ai/docs/reference/search)。测试使用模拟凭据与服务，未向真实搜索供应商发送计费请求；真实套餐权限和网络环境仍需使用用户自己的密钥验证。
