# codex-android 架构

产品定位见 [product.md](product.md)：在 Android 手机上提供基于 Codex CLI 的图形化开发体验。

```text
Kotlin / Jetpack Compose / Material 3
                 ↓ ViewModel
authenticated HTTP on 127.0.0.1:43127
                 ↓
Node bridge → codex app-server (stdio JSON-RPC)
                 ↓
手机上的项目、Git、shell、CLI 会话与凭据

Android foreground service
  → APK nativeLibraryDir 内 PRoot + loader
  → APK 内置 Alpine ARM64 rootfs
```

## 内置执行环境

APK 仅打包 ARM64，当前验证设备为 Xiaomi 23127PN0CC（Android 17 / API 37，4 KiB 页）。`minSdk=26` 是编译兼容下限，其它设备与系统版本尚未验证。

内置 Codex 0.173.0、Node 24.23.0、Alpine 3.24.4、Git、Python、bash、ripgrep、curl 等工具。PRoot 来自 Termux 开源组件；App 自行管理整个进程树与文件目录，没有独立终端 App 安装步骤。

原生可执行文件以 `lib*.so` 打包到 JNI 目录，安装时解压到 `nativeLibraryDir`。PRoot 从该目录执行，加载应用私有目录中的 Linux 用户态。rootfs 的 gzip 包使用 `.bundle` 后缀并禁用 AAPT 压缩，保持原始 SHA-256 校验值。

首次解包到 staging，校验路径与 SHA-256 后替换 rootfs，home 独立保存以保留项目和 CLI 数据。构建前也验证 payload 和四个 native 文件的哈希，缺少环境时构建失败。

| Android 私有目录 | Linux 视角 | 用途 |
| --- | --- | --- |
| `files/embedded/rootfs` | `/` | 可重建运行环境 |
| `files/home` | `/root` | 用户项目及 Codex 配置 |
| `files/home/projects` | `/root/projects` | 项目目录 |
| `files/home/<配置目录>/chat-<UUID>` | `/root/<配置目录>/chat-<UUID>` | 每个无项目会话的工作目录 |
| `/storage/.../<已选文件夹>` | 同宿主路径 | 共享项目及无项目会话目录 |
| `cache/proot` | `/tmp` | 临时文件 |
| `files/runtime.log` | — | 有界服务日志 |

`/dev`、`/proc`、`/sys`、`/storage` 和 nativeLibraryDir 映射到 guest。网络与宿主 Android 共用。PRoot 的 guest root 不赋予 Android root 权限。CLI 使用 `danger-full-access` 执行策略和 `untrusted` 审批策略，访问范围仍受 Android 应用 UID 权限约束；项目目录不是额外的隔离边界。

`SharedFolderPicker` 使用 `ACTION_OPEN_DOCUMENT_TREE` 选择本地文件夹，Android 11+ 先引导用户开启 `MANAGE_EXTERNAL_STORAGE`，旧系统使用存储运行时权限。`SharedDirectoryStore` 持久化 URI 读写授权和项目路径，通过 `StorageManager` 的已挂载卷及本地提供者的 document ID 映射真实路径，拒绝卷根、路径穿越、符号链接和 `Android` 目录。共享目录每次保存、创建会话或发送消息前检查文件访问权限、持久化授权及目录可用性；授权失效时保留配置并提示重新选择。URI 授权用于记录选定目录，原生工具的文件访问由 Android UID 的路径权限控制。

共享项目以路径数组独立于当前 `cwd` 持久化，添加时按路径去重，刷新时与应用私有项目合并。设置页按完整路径标识条目，切换只更新当前工作目录并清空当前会话选择；其它项目、授权及 CLI 历史保持保存。系统选择器使用当前精确子目录作为初始位置，避免已授权父目录覆盖子项目路径。

## 协议与生命周期

Bridge 完成一次 `initialize` / `initialized` 握手。`/rpc` 代理 app-server 请求；`/events?after=N` 长轮询递增事件；`/pending` 恢复待审批请求；`/respond` 回传决策。事件缓冲有界，409 触发历史恢复，CLI 退出立即使待处理请求失败。未知服务端请求显式返回协议错误。

模型工具启动配置统一由 `runtime/tool-options.mjs` 注入，启用计划与普通模式提问，并关闭 CLI 托管搜索。App 自带工具通过 `thread/start` / `thread/resume` 的 `dynamicTools` 注册为原生函数工具，Bridge 处理 `item/tool/call` 在进程内执行；Bridge 同时按「运行权限」预设覆盖 `approvalPolicy`、`approvalsReviewer` 与沙箱，并接入 `item/permissions/requestApproval` 与标准 MCP 表单/URL 交互。工具仍由 CLI 调度，不维护第二套执行循环，详见 [model-tools.md](model-tools.md)。

Bridge 仅监听 loopback，所有端点验证 32 字节随机 bearer token，并拒绝浏览器 Origin。token 存于应用私有 preferences 和 home 内权限 0600 的文件；官方登录凭据由 CLI 管理。第三方 API key 由 Android Keystore 加密，通过启动 stdin 注入 bridge，再以子进程环境变量传入 CLI；公开配置通过 `-c` 覆盖，不修改用户的 config.toml 或 auth.json。Android 云备份和设备迁移排除应用数据。协议数据及 CLI stderr 不写入 HTTP 诊断响应。第三方接入、切换和验证边界见 [custom-api.md](custom-api.md)。

`SearchStore` 独立保存 Tavily / Brave / Serper / Exa 的加密搜索密钥、公开端点、各自开关与优先级顺序。有序配置通过同一启动管道注入 Bridge，`/search/config` 支持鉴权后的内存更新，`/health.searchRevision` 用于重连同步。`search.mjs` 在 Bridge 内按顺序尝试供应商、共享时间预算并归一化有界结果，原生 `web_search` 直接调用它；搜索密钥不传给 CLI 进程。搜索更新不改变模型供应商 revision 或聊天选择，详见 [web-search.md](web-search.md)。

前台服务管理 PRoot/Node/Codex 生命周期，提供常驻通知和限时 wake lock。停止时关闭 bridge、终止进程树；bridge 对 Codex 退出设置宽限期。系统终止进程后的任务续跑不作保证，重新进入后从 CLI 历史恢复。后台长时间运行仍受设备电源管理影响。

UI 从 `thread/list`、`thread/resume` 及必要的 `thread/turns/list` 恢复会话。`turn/interrupt` 停止当前任务。断线显示断线状态。项目切换仅在没有活动任务时执行，切换会清除当前会话选择。

供应商表单通过 `ProviderModelCatalog` 读取候选目录，`ModelCatalogSelectionSheet` 只将用户勾选项合并到表单列表，保存后进入 `ProviderStore`。输入区由 `SelectionControls` 传入各供应商的已添加模型与已选模型，`ModelControls` 主菜单默认显示当前供应商的列表，供应商选择使用二级菜单。正在浏览的供应商仅保存在弹层状态，选定模型时才调用 `selectProviderModel`，选项由 profileId 与模型 ID 共同标识。该方法校验目标可用列表，先保存明确的模型/思考偏好，再激活配置，避免切换时回退默认模型。同供应商沿用当前会话；跨供应商清除会话选择、保留输入草稿并切换 CLI。聊天刷新只读取保存的可用列表与当前 CLI 能力，不自动请求或导入远程目录。

`ProjectlessSettings` 将当前无项目会话目录及历次配置的根目录一起保存到 runtime preferences，确保修改目录后仍可按旧 `cwd` 识别历史无项目会话。`ProjectlessWorkspaceStore` 将 `/root` 路径映射到持久化 Android home，`/storage` 路径交给 `SharedDirectoryStore` 校验；检查目录与项目无重叠、路径未越界且未经过符号链接。首次发送时创建唯一 `chat-<UUID>` 子目录，并将其用于 `thread/start` 和 `turn/start`。失败重试保留已分配目录，恢复会话从 CLI 读取原 `cwd`。供应商切换和新建无项目会话会清空当前工作目录，下一次发送才分配新目录。

`SidebarThreads` 按上述根目录归类无项目会话，其余按最长项目路径边界归组；升级前的默认目录和手动选择的其它项目目录保留为项目节点。项目展开状态仅控制显示，搜索会展开匹配项目。「最近」不截断已加载记录，分页入口始终独立于分组结果。

## 页面导航

`NavigationTransition` 统一承载工作区与设置、设置内部层级、供应商列表与编辑页，以及全屏右侧面板的切换。页面深度决定前进和返回方向，RTL 布局反转方向。动画使用 Compose 的系统时长缩放，页面裁剪到可用区域且保持不透明。

`CodexLayout` 保存 `WorkspaceSurface` 路由、已打开的变更页和当前终端 ID，并承载右侧面板。`WorkspaceSidePanel` 提供全宽标题栏、返回及收起入口、内容区域和右边的标签栏。`TOOLS` 首页显示工具卡片，`CHANGES` 显示文件改动，`TERMINAL` 按 ID 显示独立终端，`BROWSER` 显示内置 WebView。标签栏只列已打开的变更、终端和网页；收起态始终保留 48dp 宽，只显示图标与序号，展开态是右对齐、宽 184dp 的悬浮抽屉，显示名称及网页标题，并覆盖内容而不是参与布局。抽屉带遮罩和阴影，选择标签、新建标签、点击遮罩或顶部按钮都会收起。底部「+」新建终端或网页，标题栏「×」关闭当前标签。标签提供 Tab 选中语义；外层面板滑入/滑出，内层内容淡入淡出，切换标签时标题栏和标签栏保持位置。工具页返回首页，收起按钮直接返回主工作区。面板覆盖整个聊天工作区，打开时收起键盘并停用左侧抽屉手势；关闭时恢复聊天阅读状态与 ViewModel 中的草稿，Activity 重建保留当前面板。

需要恢复状态的页面通过 `SaveableStateHolder` 保存滚动位置；消息列表同时保存自动跟随状态。过渡期间退出页退出无障碍导航，`LocalNavigationActive` 只允许目标页响应返回，防止仍在绘制的旧编辑页截获连续返回。抽屉返回优先于页面返回；过渡层拦截触摸点击，系统返回可中断动画。供应商编辑页的密钥仅保留在内存中，不进入保存状态。

## 终端执行

`RuntimeService.START_TERMINAL` 接收终端 ID，在前台服务中启动 `TerminalRuntime` 中对应的 `TerminalSession`，通过 `EmbeddedRuntime.process` 在相同 PRoot 环境运行 `/usr/bin/python3 -u /opt/codex-android/terminal.py <cwd>`。首次启动使用当前会话目录，空目录使用 `/root`；共享路径在启动前经 `SharedDirectoryStore` 验证。工具卡片复用已有终端，侧栏「+」创建独立终端；每个标签保留自己的 Shell、模拟器、输入队列和进程，显示其启动目录，后续 `cd` 由 Bash 提示符呈现。

Python 使用 `pty.fork` 建立控制终端并启动交互 Bash，stdin/stdout 使用逐行 JSON，传递输入、窗口大小、输出、错误和退出状态。首次提示符钩子发出随机就绪标记，Python 在识别并移除标记后才宣布 ready，避免 Bash 初始化终端模式时丢失提前输入。输入经顺序队列发送，PTY 大小随可见区域调整，Ctrl+C 与 Ctrl+D 通过终端控制字节传递。输出流增量解码 UTF-8，Shell 使用 `TERM=xterm-256color` 和 `COLORTERM=truecolor`。

`terminal` Android library 接入固定版本 Termux terminal-emulator / terminal-view，Compose 使用 `AndroidView` 承载原生终端视图。自有 `com.termux.terminal.TerminalSession` 适配器把字符、特殊键、粘贴和终端查询回复交给现有 JSON/PTY 传输，不引入额外 JNI 或第二个 Shell。模拟器在主线程解析输出与调整尺寸，支持 ANSI/真彩色、光标寻址、备用屏幕、滚动历史及全屏 TUI；最多保留 2000 行滚动记录，StateFlow 只保留有界的近期诊断文本和刷新计数。软键盘通过 InputConnection 提交字符和中文组合输入，Bash 自己维护未回车的命令与历史；辅助键提供 Esc、Tab、一次性 Ctrl/Alt、方向键以及更多菜单中的 Home/End、翻页、Delete 和 F1–F12。粘贴遵循程序的 bracketed-paste 模式。

`TerminalImeResize` 监听终端视图的 IME inset 动画：开始时暂停模拟器与 PTY 尺寸更新，动画期间保留当前字符网格；所有 IME 动画结束后，在下一次 pre-draw 同步布局完成后的最终尺寸。这样 `imePadding()` 的逐帧高度变化只裁剪视图，不会连续触发 Bash 的 SIGWINCH 重画。视图释放时移除动画回调与待执行的 pre-draw 监听。

`TerminalKeyBar` 根据可用宽度和系统字体下的快捷键文字测量值确定列数，普通手机最多六列、宽屏足够容纳时合成一行，较窄区域或大字体自动增行。按键默认高 40dp、间距 2dp，字体放大时同步增加高度；统一按钮组件通过底色和选中语义表示 Ctrl/Alt 状态，避免选中时切换组件导致布局变化。

`TerminalRuntime` 以稳定 ID 和递增序号管理最多 8 个 `TerminalSession`。每个会话独立于 Activity 保存终端模拟器，服务承载各自子进程，关闭面板、切换标签或重建 Activity 不结束 Shell；已输入但未回车的命令保留在 Bash 内。关闭终端标签会从注册表移除并结束对应进程；终端视图销毁时只释放键盘焦点、选择浮层和光标闪烁回调。结束终端发送 HUP，再按超时销毁 PRoot；其 `--kill-on-exit` 负责清理 guest 子进程。停止整个运行环境同时结束全部终端。Bridge 退出时，仍有终端会话则保留服务；最后一个执行进程结束后释放服务。系统终止 App 后终端状态不作恢复承诺。

运行时脚本使用临时文件和原子 rename 更新，内容一致时跳过写入，避免终端与 Bridge 并发启动读取未完成的脚本。终端不经过模型服务或 `/rpc`，共享 Android UID、工作目录和内置工具。

## 内置浏览器

`BrowserRuntime` 在主线程创建进程级 `BrowserSession`，Activity 与前台服务共用该实例。每个标签保存一个 WebView，使用 application context；当前网页挂载到可见内容区，其余网页挂载到 Activity 工作区后面的容器，保持真实窗口连接与视口尺寸。Activity 销毁释放容器并保留网页实例，新 Activity 重新挂载；关闭标签才销毁对应 WebView。标签 URL 与当前索引保存到独立 preferences，Cookie 和 DOM storage 由 WebView 管理。`WorkspaceToolTabs` 只将已打开的网页与变更、各终端展示在右边的标签栏，并支持图标收起态和名称展开态；浏览器内容区没有第二组标签。

`BrowserControlServer` 监听 `127.0.0.1:43128`，验证本机 token、Host 和 Origin，限制 HTTP 请求大小、队列和超时。`runtime/browser.mjs` 提供 8 项原生浏览器工具；调用链为模型 → Codex CLI → Bridge 进程内 → 本机 HTTP → 主线程 WebView。指令以 Mutex 串行执行，导航等待页面稳定，DOM 快照记录页面代次与元素引用。页面或元素变化后拒绝旧引用，重新读取快照不重复已发出的动作。

`browser-dom.js` 提取文本、可访问名称、表单值、元素位置、同源 iframe 与嵌套开放 Shadow DOM。输入使用原生属性 setter 并发出 input/change 事件，点击通过带 SOURCE_TOUCHSCREEN 的 Android MotionEvent，按键通过 KeyEvent，点击与截图等待 VisualStateCallback 并绘制最新内容。点击前等待视口尺寸稳定，再复核元素位置；准备阶段最多复核三次，实际触摸只发送一次，避免键盘动画期间坐标偏移。截图以工具 `inputImage` 内联 data URL 回传，base64 不重复放入文本，元数据提供 CSS 到图像像素的缩放比例。详细流程与范围见 [browser.md](browser.md)。

## 构建来源

`runtime/versions.lock.json` 固定 Codex 与 Termux 包下载地址、SHA-256 和 Node OCI digest。`scripts/prepare-runtime.py` 组装 payload；Alpine 额外软件包来自该发行版仓库，构建时解析版本，因此新构建 payload 未承诺逐字节复现。已生成 payload 的完整性由 manifest 校验。

参考：[Codex app-server](https://developers.openai.com/codex/app-server)、[Termux PRoot](https://github.com/termux/proot)、[Android Compose](https://developer.android.com/compose)。

