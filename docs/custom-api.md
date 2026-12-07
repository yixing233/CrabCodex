# 第三方 API

「设置 → 账户与模型」上方显示官方账户、ChatGPT 登录和 OpenAI key 登录，下方「第三方API」直接列出已保存的供应商，支持添加、切换、编辑和删除。新增与编辑进入表单页面，返回键依次回到「账户与模型」、设置。仅删除操作弹出确认。表单可滚动，底部固定「保存并使用」按钮；界面重建保留当前页面和公开字段，未保存的密钥不写入实例状态。

分组小标题位于卡片外，官方登录项和第三方供应商分别收进圆角卡片。供应商条目共用连续卡片背景，仅组首、组尾保留外侧圆角，组内用细分隔线；列表保持惰性加载。空列表也显示卡片，添加入口位于分组标题右侧。卡片使用主题表面色，浅色与深色布局一致。

设置 → 账户与模型 → 第三方API → 添加供应商，填写名称（可选）、Base URL 和 API key，点击「获取模型列表」，从候选目录勾选需要的模型并点击「添加所选」；也可手动添加多个模型 ID。「第三方API」是本页分组，不另开列表页面。每套供应商配置保存一份独立可用列表；列表页面显示模型数量，编辑页面支持搜索、添加和移除。获取列表无需预先保存或启动 CLI，也不会切换当前供应商。地址示例为 `https://api.example.com/v1`；模型 ID 使用服务商提供的原值，支持 `vendor/model` 别名。当前仅支持 Codex CLI 0.173.0 的 Responses API，不包含 Chat Completions 或其它供应商原生协议转换。服务商仍需兼容 Codex 的流式事件与工具调用格式。

表单直接请求 Base URL 下的 `/models`，支持 OpenAI 风格的 `data: [{id: "..."}]` 响应。获取成功后打开候选目录，新条目默认不选，已有项显示「已添加」；确认后仅合并勾选条目并去重，保留手动添加的模型，取消时列表不变。搜索后的「全选」只选当前筛选结果。认证失败、空列表、格式错误保留已有列表并显示提示。保存时需要 1–2000 个有效模型。编辑未启用的配置时也使用该配置自身的密钥；地址变化后清空目录并要求新密钥。地址或密钥变化、离开页面会取消未完成的请求，旧地址的结果不回填新表单。

获取模型目录会自动适配末尾 `/v1`。优先使用填写的路径，返回 404 / 405 或非模型目录格式（例如网页）时，再试补上或移除末尾 `/v1` 的路径：`https://host/proxy` 对应 `/proxy/models` → `/proxy/v1/models`，填写 `https://host/proxy/v1` 则按相反顺序尝试。保留原域名、协议、端口及路径前缀，最多请求两个地址，已有 `/v1` 不重复追加。有效空目录、认证失败、限流、服务错误、网络故障、过大响应和重定向不触发重试。取消操作也取消整个适配流程。此规则只用于目录读取，保存的 Base URL、凭据 revision 与聊天请求地址保持用户配置。

保存并使用后重启本机 CLI，等待连接完成即可发任务。配置保存成功不表示服务商已鉴权成功，实际请求错误显示在任务中。应用不自动发送探测模型任务或计费请求。输入框的模型主菜单默认显示当前供应商已保存的可用模型；「供应商」二级菜单显示各家名称和已选模型。选择供应商后查看它的列表，点选模型才正式切换；每套配置分别记住当前模型与思考程度。聊天中的刷新读取已保存列表和 CLI 能力，新增远程模型需在编辑页获取后勾选。CLI 自带目录仅用于对应模型的思考能力匹配，不作为第三方可用模型清单。详见 [model-selection.md](model-selection.md)。

编辑时密钥留空保留该配置已有值；更改 Base URL 必须重新输入密钥。保存并使用会激活所编辑的供应商。切回官方账户保留所有第三方配置；删除前弹出确认，删除非当前配置保持当前运行环境，删除当前配置切回官方账户。删除移除该配置与密文，保留项目和 CLI 历史。Keystore 密钥由配置共用，删除单项不影响其它密文。修改配置和切换账户只在没有活动任务、没有登录流程且连接和模型读取空闲时执行。

## 实现

第三方供应商请求内置固定的客户端兼容标识，无需额外设置：

```http
User-Agent: Codex Desktop/0.174.0-alpha.17 (Windows 10.0.28000; x86_64) unknown (Codex Desktop; 26.1201.41126)
originator: Codex Desktop
```

`runtime/provider.mjs` 通过 CLI 的供应商 `http_headers` 应用于模型请求，输出限制代理继续透传这些请求头；`ProviderModelCatalog` 在模型目录的首选及备用路径上设置同样的值。此标识固定为兼容配置，不代表实际 CLI 已升级或运行平台已改变。官方账户模式仍使用 CLI 默认标识，Bridge 的 `initialize.userAgent` 仍反映本机握手标识；判断供应商收到的值应以实际 HTTP 请求为准。供应商的账户权限及 Responses 协议兼容要求仍然适用。

单个模型通过模型行的「配置」设置上下文窗口、最大输出、思考等级及输入模态，详见 [模型配置](model-selection.md#单个模型配置)。配置先回填编辑表单，随「保存并使用」一并持久化；每家供应商独立保存。

- `ProviderConfig` 校验 URL、模型、名称和密钥保留规则。新配置有稳定的 profileId；CLI provider ID 由该配置的 historyScope 和 Base URL 的 SHA-256 前 96 位派生。相同地址的不同配置隔离历史与模型偏好，改名或改模型保持 ID，更换地址隔离会话列表。旧版配置迁移时保留空 historyScope，沿用原有地址 ID，保留已有历史与模型偏好。
- `ProviderStore` 用 Android Keystore AES-GCM 加密每项 API key；密文与公开设置写入应用私有 preferences 的配置列表，和 active / revision 一起原子提交。迁移直接复制旧密文，保留当前状态与 revision。备份与设备迁移排除应用数据。UI state 仅含公开配置和 hasKey，输入框不使用保存实例状态。
- Android 启动 PRoot/Node 后，将配置写入私有 stdin 管道，随即关闭写端。Bridge 将密钥传入 Codex 子进程的 `CODEX_ANDROID_API_KEY` 环境变量，公开设置通过 `-c` 覆盖；密钥不进入命令行、明文配置文件或应用诊断日志。CLI 和本机执行任务仍处于同一应用 UID 内，这不是凭据与执行代码之间的新安全边界。
- Provider 定义设置 `wire_api="responses"`、`requires_openai_auth=false`、`supports_websockets=false` 和 `env_key="CODEX_ANDROID_API_KEY"`。官方模式显式选 `openai`；第三方配置不覆盖 `auth.json` 或用户 `config.toml`。当任一模型配置最大输出时，Bridge 启动仅监听 loopback 的鉴权流式代理，并将本进程的 CLI Base URL 指向代理；保存的原始地址继续用于上游请求与模型目录。代理按模型 ID 注入 Responses `max_output_tokens`，不改动工具或消息，不跟随重定向，连接关闭时取消上游请求；桥接退出同时关闭代理。请求体上限 32 MiB，响应逐块转发。
- `ProviderModelCatalog` 通过 Android HTTP client 获取编辑表单的模型列表，每次请求 15 秒超时，路径适配最多两次请求；响应上限 2 MiB、最多 2000 个有效模型 ID，不跟随重定向，错误提示不包含响应正文或请求凭据。`ProviderStore.catalogKey` 按编辑的 profileId 读取密钥且不写入 active / revision。网络配置允许用户填写的 HTTP(S) Base URL，与既有 bridge 支持的协议一致。
- 保存或切换供应商生成独立 revision，bridge `/health` 返回启动时 revision。重连检测版本差异并重启，防止设置已保存但旧进程仍在使用先前密钥或地址。聊天中的刷新不改可用列表与凭据 revision，也不重启 CLI；同供应商手填 ID 会加入该配置的可用列表。
- `models` 数组保存模型 ID、名称、上下文窗口、最大输出、思考等级、输入模态及手动配置标记。旧记录没有数组时保留原 `model` 作为一项；内部 `model` 仅作为 CLI 启动默认值。保存列表优先保留当前模型，已移除时使用列表第一项。模型与供应商 ID、历史目录相互独立。启动 stdin 仅附带运行时需要的模型 ID / 窗口 / 输出限制，整体长度上限为 2 MiB；密钥处理规则不变。
- `SessionSelectionStore` 将最近打开的会话和配置 revision 一起保存。供应商切换后开始新会话；配置保存与 UI 切换之间进程退出，重新打开时也不会恢复上一配置的选中会话。

## 验证

单元测试覆盖 URL/模型校验、地址更改时拒绝沿用密钥、CLI 参数不含密钥及官方模式清理第三方环境。模拟器覆盖真实 Keystore 保存/读取/清除和 Compose 表单交互。完整流式路由与启动 stdin 在固定 Codex 0.173.0 x86_64 运行时镜像内通过：

```powershell
docker run --rm --network none -v C:/code/codex-android:/work:ro -w /work codex-android-runtime:x86_64 node --test tests/provider-cli.integration.mjs
```

此测试只访问容器内的模拟 Responses 服务，核对 URL、Bearer key、模型 ID、流式回复和官方 auth.json 保留。它不等同于 Android/PRoot 真机执行或真实服务商兼容性验证。0.6.0 模拟器已验证多配置管理、迁移、密钥隔离与偏好保存。0.6.14 使用独立预览包及本地 HTTP fixture 验证目录勾选添加、跨供应商模型选择、密钥与偏好隔离；本轮未发送真实模型请求。

参考：[Codex gateway 配置](https://developers.openai.com/codex/enterprise/connect-to-a-gateway)、[固定版本 provider 源码](https://github.com/openai/codex/blob/rust-v0.173.0/codex-rs/model-provider-info/src/lib.rs)。
