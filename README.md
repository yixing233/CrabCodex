# CrabCodex

基于 [Codex CLI](https://developers.openai.com/codex/app-server) 的 Android 图形客户端：用 Kotlin + Jetpack Compose 在手机上选项目、发起任务、跟踪执行、审阅变更、审批并继续历史会话。

APK 内置完整运行环境（Alpine Linux 用户态、Codex CLI 0.173.0、Node 24.23.0、Git、Python），首次准备不需要再下载其它 App 或运行环境。模型请求与账户登录需要网络。

- 当前版本：0.6.26（versionCode 32）
- 验证设备：Xiaomi 23127PN0CC（houji）、ARM64、Android 17 / API 37。`minSdk=26` 只是编译下限，其它设备与系统版本尚未验证。

## 快速开始

1. **安装**：把 `dist/codex-android-0.6.26-arm64-debug.apk`（约 282 MiB）装到手机，覆盖安装即可——包名仍是 `dev.codex.android`。首次解包另需约 850 MiB 可用空间。
2. **准备环境**：打开 App 点击「开始使用」，解包内置环境，完成后自动连接手机上的 Codex。
3. **登录**：在「设置 → 账户与模型」用 ChatGPT 设备码或 OpenAI key 登录官方账户；也可以在「第三方API」添加兼容 Responses API 的供应商（Base URL + API key），保存并使用后无需官方登录。
4. **添加项目**：左侧菜单「项目」标题旁的「+」→「新建项目」或「选择已有文件夹」。应用内新建的项目位于 `/root/projects`；选择手机文件夹需先开启「所有文件访问权限」，工具直接在原位置读写，原有文件不移动。
5. **开始任务**：项目旁的「+」开始该项目的会话；侧栏右上角的新建图标开始无项目会话，首次需在「设置 → 无项目会话目录」指定目录（默认 `~/chats`）。
6. **执行与审批**：对话中查看命令、工具与文件改动；在「设置 → 运行权限」的「每次询问 / 自动审查 / 完全访问」之间切换审批方式（沙箱始终是完全访问）。
7. **右侧工具面板**：点击顶栏右侧栏图标打开「变更 / 终端 / 浏览器」，面板覆盖聊天区，右边标签栏在已打开的页面之间切换。

卸载或清除应用数据会删除应用私有项目与会话记录；共享目录中的文件保留，重新安装后需要再次选择并授权。

## 功能概览

| 能力 | 说明 | 文档 |
| --- | --- | --- |
| 项目与会话 | 应用私有项目与系统选择器授权的共享项目，按完整路径去重、独立保存；侧栏按项目归组会话，「最近」只放无项目会话 | [product.md](docs/product.md) |
| 对话与执行记录 | 原生 Markdown、代码高亮与复制、表格横滚；思考、工具、命令与文件改动按桌面风格显示为单行灰色小字，可展开查看终端输出与 diff；向上翻阅即停止自动跟随 | [message-rendering.md](docs/message-rendering.md) |
| 上下文与用量 | 发送按钮左侧圆环显示上下文占用，点开查看系统/工具/消息拆分、累计用量、缓存命中率、输出速度与首字延迟 | [message-rendering.md](docs/message-rendering.md) |
| 右侧工具面板 | 变更、终端与浏览器统一在右侧标签栏切换；收起态为 48dp 图标栏，展开态为覆盖内容的悬浮抽屉，切换不挤压工具内容 | [architecture.md](docs/architecture.md) |
| 终端 | 内置 Python 伪终端 + 原生终端模拟器运行持续 Bash，每个标签独立 Shell，最多 8 个；Tab 补全、历史、Ctrl/Alt 组合键、中文输入、256 色与真彩色、全屏 TUI、2000 行历史、辅助键与功能键 | [architecture.md](docs/architecture.md) |
| 内置浏览器 | 用户与 AI 共用真实 WebView，共享 Cookie 与登录状态；AI 可读取页面、点击、填表、按键、滚动与截图，最多 8 个网页标签 | [browser.md](docs/browser.md) |
| 模型与供应商 | 官方账户与多套第三方 API，密钥由 Android Keystore 加密；每套配置保存自己的可用模型列表与思考档位；输入框下方直接切换「供应商 · 模型」 | [custom-api.md](docs/custom-api.md) · [model-selection.md](docs/model-selection.md) |
| 模型工具 | 任务计划、补充提问、联网搜索、网页读取、时区时间与浏览器工具以原生函数工具注册（`web_search`、`web_fetch`、`get_current_time`、`browser_*`），不带 MCP 前缀 | [model-tools.md](docs/model-tools.md) |
| 联网搜索 | Tavily / Brave Search / Serper / Exa 按列表顺序回退，单家 8 秒、整链 18 秒预算；配置独立于模型账户，在线更新不重启 CLI、不清空聊天 | [web-search.md](docs/web-search.md) |
| 界面 | 参考 Luma 的组件设计：12dp 页面边距、连续圆角分组卡片、胶囊控件、深浅色适配；分层滑动导航，遵循系统动画时长 | [component-design.md](docs/component-design.md) |

## 已知限制

- 只打包并验证 ARM64；其它 ABI、设备与系统版本未验证。
- 后台执行由 Android 前台服务承载，系统终止进程后从 CLI 历史恢复；长时间锁屏运行尚未验证。
- 图形编辑器、图片附件、Git 分支 / worktree 面板与多任务并行属于后续迭代。
- 第三方服务需兼容 Responses API，不包含 Chat Completions 或其它供应商原生协议转换。
- 使用开发签名，未配置发布密钥。

## 构建

需要 JDK 21、Android SDK platform 37、Python 3.12+、Docker Desktop（Linux containers）；Node 22+ 用于桥接测试。Gradle wrapper 随源码提供。

```powershell
# 首次构建运行环境；需要联网，耗时较长。
python scripts/prepare-runtime.py --arch aarch64

# local.properties 中设置 sdk.dir，JAVA_HOME 指向 JDK。
./gradlew.bat :app:assembleDebug :app:testDebugUnitTest :terminal:testDebugUnitTest :app:lintDebug
npm test
```

- 运行环境生成于 `app/src/main/assets/embedded` 与 `app/src/main/jniLibs/arm64-v8a`。大文件不纳入 Git，manifest、版本锁与构建脚本保留；`preBuild` 校验 payload 与 native 文件的 SHA-256，缺失即报错。
- `--registry-mirror HOST` 可指定 OCI 镜像站，digest 保持不变。
- APK 输出：`app/build/outputs/apk/debug/app-debug.apk`。
- 加 `-PuiPreview=true` 构建独立预览包（`applicationId` 追加 `.preview`），用于 UI 截图与交互测试，不进入正式包。

### 设备 instrumentation

在指定设备上执行 instrumentation 会打开本 App 并启停其服务：

```powershell
./gradlew.bat :app:assembleDebugAndroidTest
adb -s SERIAL install -r app/build/outputs/apk/debug/app-debug.apk
adb -s SERIAL install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s SERIAL shell am start -n dev.codex.android/.MainActivity
adb -s SERIAL shell am instrument -w dev.codex.android.test/androidx.test.runner.AndroidJUnitRunner
```

## 文档索引

| 文档 | 内容 |
| --- | --- |
| [docs/product.md](docs/product.md) | 产品定位、使用体验与当前范围 |
| [docs/architecture.md](docs/architecture.md) | 内置执行环境、协议与生命周期、页面导航、终端与浏览器实现 |
| [docs/component-design.md](docs/component-design.md) | 界面组件、间距与排版规范 |
| [docs/message-rendering.md](docs/message-rendering.md) | 消息、Markdown 与执行记录渲染 |
| [docs/custom-api.md](docs/custom-api.md) | 第三方 API 接入与模型目录获取 |
| [docs/model-selection.md](docs/model-selection.md) | 模型与思考程度选择 |
| [docs/model-tools.md](docs/model-tools.md) | 模型可用工具与注册方式 |
| [docs/browser.md](docs/browser.md) | 内置浏览器与 AI 操作流程 |
| [docs/web-search.md](docs/web-search.md) | 联网搜索供应商与回退链 |
| [docs/verification-log.md](docs/verification-log.md) | 逐版本验证记录与产物哈希 |
| [runtime/THIRD_PARTY.md](runtime/THIRD_PARTY.md) | 开源组件来源、版本、修改与许可 |

## 验证记录

逐版本的改动、测试结论、APK 文件名与 SHA-256 见 [docs/verification-log.md](docs/verification-log.md)。历史产物文件名保留 `codex-android-*` 前缀，与 `dist/SHA256SUMS.txt` 一一对应。

## 开源组件

来源、版本、native 包装修改与许可文本见 [runtime/THIRD_PARTY.md](runtime/THIRD_PARTY.md) 和 `runtime/licenses/`。Lucide 使用固定版本 SVG 转换成 Android vector drawable，不额外加载字体或在线图标。

## 许可

仓库自有代码（Android 客户端、`runtime/` 桥接、`terminal/` 模块与 `scripts/` 构建脚本）以 Apache License 2.0 授权，全文见 [LICENSE](LICENSE)，第三方声明见 [NOTICE](NOTICE)。

随 APK 分发的第三方组件保留各自许可。PRoot（GPL-2.0）与 libtalloc（GPL-3.0）以独立可执行文件形式打包，不与本仓库代码链接；其源码地址固定在 `runtime/versions.lock.json`，打包时的修改见 `scripts/prepare-runtime.py` 与 [runtime/THIRD_PARTY.md](runtime/THIRD_PARTY.md)。

CrabCodex 是独立开发的客户端，与 OpenAI 无关联。
