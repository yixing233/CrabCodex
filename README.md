# CrabCodex

基于 Codex CLI 的手机版 Codex。Kotlin + Jetpack Compose 界面，通过 `codex app-server` 管理手机上的项目、任务、会话和审批。产品定位与范围见 [docs/product.md](docs/product.md)，运行方式见 [docs/architecture.md](docs/architecture.md)。

项目原名 `codex-android`，现统一为 CrabCodex。代码标识符、运行时路径（`/opt/crabcodex`）、令牌文件（`.crabcodex-token`）与环境变量前缀（`CODEX_ANDROID_*` → `CRABCODEX_*`）已一并更名；`dist/` 下既有 APK 的文件名保持原样，历史验证记录因此仍引用旧名。Android 包名 `dev.codex.android`、共享偏好名称与 Keystore 别名保持不变，以保证升级覆盖安装和已保存的密钥继续可用。

首版面向 Xiaomi 23127PN0CC（houji）、ARM64、Android 17。APK 内置 Linux 用户态、Codex CLI 0.173.0、Node 24.23.0、Git 和 Python，首次准备无需下载其它 App 或运行环境。模型请求与账户登录需要网络。

## 使用

1. 安装 `dist/codex-android-0.6.26-arm64-debug.apk`，打开后点击「开始使用」。首次解包需要约 850 MiB 额外可用空间，安装包约 282 MiB。
2. 在「设置 → 账户与模型」使用 ChatGPT 设备码、OpenAI key；下方「第三方API」直接显示供应商列表，点击「添加供应商」填写 Base URL、API key，获取模型目录并勾选添加到可用列表，再保存。每个模型行的「配置」可设置上下文窗口、最大输出、思考等级与输入模态。第三方服务需兼容 Responses API。
3. 打开左侧菜单，点击「项目」标题旁的「+」，选择「新建项目」或「选择已有文件夹」添加项目。在具体项目旁点击「+」开始该项目的聊天；侧栏右上角的新建图标开始无项目会话，设置入口固定在侧栏底部。首次使用无项目会话需配置存放目录，可选择手机文件夹或填写 `~/chats`。
4. 对话中查看命令执行；点击顶栏右侧栏图标，通过「变更」查看文件 diff、「终端」运行命令、「浏览器」打开网页；右边标签栏只列出已打开的页面，可收起为图标或展开显示名称，左侧栏继续历史任务。

应用内新建项目位于私有 `files/home/projects`，CLI 视角为 `/root/projects`。也可在「设置 → 项目管理」或侧栏选择手机已有文件夹；「设置 → 无项目会话目录」支持相同的系统选择器。首次选择时按提示开启「所有文件访问权限」，再从系统文件应用中选择内部存储或 SD 卡的子文件夹。工具直接读写选中的 `/storage/...` 目录，原有文件保持原位置。云盘提供者、存储卷根目录及 `Android` 目录不作为项目路径。授权失效或存储设备拔出时会提示重新选择。

卸载或清除应用数据会删除应用私有项目与会话记录；共享目录文件保留，重新安装后需再次选择并授权。升级请覆盖安装。

「项目管理」显示完整项目文件夹列表，标题旁的「+」与侧栏使用相同的添加入口，可新建项目或选择已有文件夹，并连续添加多个项目；按路径去重，新增不会替换已有项目。每一行显示名称和完整路径，点击切换当前项目并开始新聊天，当前项显示勾选。项目列表重启后保留，各项目的历史会话仍归在自己的文件夹下；侧栏同名项目显示路径以作区分。模型列表在「账户与模型」的「第三方API」分组中按供应商管理，项目页不设置模型。

侧栏「最近」仅显示无项目会话，项目会话始终归在对应项目下，展开或收起项目不会改变归属。会话行采用 40dp 高度和 14sp 字号，标题垂直居中并连续排列。搜索项目时在项目下展示匹配会话；「加载更多会话」用于整棵侧栏列表。无项目会话目录可在「设置 → 无项目会话目录」修改，首条消息发送前自动创建 `chat-<UUID>` 子目录，随后通过该目录启动 CLI 会话。连续追问、恢复会话和创建失败后的重试沿用同一目录；更改配置只影响后续新会话，旧目录中的会话继续显示在「最近」。支持应用内部 `/root` 下的目录或通过系统选择器授权的手机文件夹，并与项目目录分开；仅打开新聊天草稿不创建子目录。

任务顶栏以 16sp 显示当前会话名称，保留菜单与右侧栏图标；未开始的会话显示「新聊天」，长标题单行省略。点击右侧栏图标，从右侧滑入占满工作区的工具面板；首页显示「变更」、「终端」和「浏览器」卡片。右边标签栏只显示已经打开的页面：变更、每个独立终端和每个浏览器网页，未打开的工具不占标签。收起态为固定 48dp 图标栏，终端和网页保留序号；展开态为从右侧覆盖内容的悬浮抽屉，显示「变更」「终端 1」「终端 2」「浏览器 2」等名称，网页下方同时显示页面标题，并带遮罩和阴影，不改变终端或浏览器内容宽度。选择标签、新建标签或点击遮罩后抽屉自动收起。标签栏顶部按钮切换收起/展开，底部「+」可新建终端或浏览器网页，面板标题旁「×」关闭当前标签。工具切换时标签栏保持位置，内容短暂淡入淡出。工具页左上角返回按钮或系统返回键回到工具首页；首页返回键或右上角收起按钮返回聊天，恢复阅读位置和草稿。面板覆盖聊天顶栏和输入框，页面重建保留当前面板页面。项目切换从侧栏或设置进入。图标使用 Lucide。诊断信息在设置中折叠显示。后台执行由 Android 前台服务承载，系统终止进程后通过历史恢复；长时间锁屏运行尚未验证。

变更、每个终端和每个浏览器网页统一在右侧标签栏切换，浏览器内容区只保留地址栏与网页。右栏只列已打开标签，可在图标收起态与悬浮名称抽屉之间切换；抽屉覆盖内容，不挤压页面。「+」新建终端或浏览器网页，面板标题旁「×」关闭当前标签。终端和网页各最多同时打开 8 个。用户与 AI 共用实际 WebView。AI 可读取页面、点击、填表、按键、滚动和截图，关闭面板后继续操作；页面变化后拒绝过期元素引用。登录状态在网页标签之间共享，密码值不进入文本快照。跨源 iframe 使用截图与坐标操作，截图需要模型具备图片识别能力。详细流程与当前范围见 [内置浏览器](docs/browser.md)。

终端使用内置 Python 伪终端运行持续 Bash，每个终端标签拥有独立 Shell、模拟器和进程，会话首次打开时从当前工作目录启动，无项目草稿从 `/root` 启动；面板上方显示启动目录，Shell 提示符反映后续目录切换。点击终端或「键盘」直接输入，回车执行；支持 Tab 补全、↑↓ 历史、←→ 光标移动、Ctrl/Alt 组合键、中文组合输入、256 色与真彩色、全屏 TUI 和最多 2000 行滚动历史。底部提供辅助键，点击 Ctrl 或 Alt 后与下一键组合；「更多」提供粘贴、Ctrl+L 清屏、字号调整、Home/End、翻页、Delete 与 F1–F12，长按输出可复制。Bash 保留未回车的命令，聊天草稿独立保存；关闭面板、切换标签与 Activity 重建保留各终端进程及屏幕，关闭终端标签才结束对应 Shell。停止本机运行环境会结束全部终端，系统终止 App 后需重新启动。终端需要已初始化并启用本机执行，独立于模型请求。

回复支持原生 Markdown、代码高亮、列表/表格、复制与横向滚动。思考、工具、终端、文件改动按 Codex 桌面风格显示为单行灰色小字加小图标，不使用卡片；点击展开终端输出与 diff。正文 15sp、操作行 13sp、代码 13sp，向上翻阅时停止自动跟随。发送按钮左侧的圆环显示上下文占用，点击「上下文使用情况」统一查看系统/工具/消息拆分、本对话累计用量、缓存命中率、输出速度与首字延迟，输入框外侧不显示这些指标文本。选型、协议接入与限制见 [消息渲染](docs/message-rendering.md)。

模型工具默认启用任务计划与普通模式补充问题，并随 APK 注册原生网页文本读取、时区时间、联网搜索与浏览器工具；模型直接按 `web_search`、`web_fetch`、`get_current_time`、`browser_*` 调用，不再带 MCP 前缀。官方和第三方供应商使用同一配置。命令、持续输入、补丁、图片读取和子代理沿用 CLI 能力。MCP 表单/网页确认接入审批回传；实际可用条件、约束与验证见 [模型可用工具](docs/model-tools.md)。

「设置 → 联网搜索」以列表显示 Tavily、Brave Search、Serper（Google）和 Exa 及各自状态，点击进入该供应商的配置页填写密钥、端点和默认结果数量。列表顺序即优先级：排在前面的已启用供应商先回答，失败后依次回退，也可用上下按钮调整顺序。模型通过原生 `web_search` 返回统一标题、链接、摘要、实际供应商和失败记录。密钥使用 Android Keystore 加密，搜索配置独立于模型账户，在线更新不重启 CLI、不清空当前聊天；关闭保留配置，删除需要确认。用法、请求边界与验证见 [联网搜索](docs/web-search.md)。

「设置 → 运行权限」在「每次询问 / 自动审查 / 完全访问」之间切换：每次询问对不受信任的命令和文件修改弹窗确认；自动审查让普通命令直接执行、模型主动申请的提权交给 CLI 自动审查；完全访问不再产生审批请求。选择立即保存并从下一轮生效，沙箱始终是完全访问。

终端在键盘弹出和收起动画期间保留字符布局，动画结束后只调整一次尺寸，避免聚焦时反复重画；历史内容及未回车的命令保持。

终端功能键默认高 40dp、键间距 2dp，手机宽度下排成两行，宽屏合并为一行。按可用宽度与系统字体大小自动增加行数，全部功能键直接可见；Ctrl、Alt 的选中状态只改变底色，保持按键尺寸与位置。

供应商管理支持新增、命名、编辑、删除和切换多套 API 配置。地址填写服务商的 Base URL（例如 `https://api.example.com/v1`），不附加 `/responses`。保存并使用后自动重启本机 CLI，第三方模式无需 ChatGPT 登录。每套密钥通过 Android Keystore 加密保存；编辑时留空保留该配置的密钥，更改地址后需重新填写。切回官方账户保留已添加的配置。供应商分别记住模型、最近使用和各模型思考档位；相同地址的多套配置也独立保存。切换时开始新会话，历史按配置与服务地址区分；旧版单配置升级后保留历史与模型偏好。详见 [第三方 API](docs/custom-api.md)。

界面参考 Luma 的组件设计，使用统一的 12dp 页面边距、3–6dp 组内间距、连续圆角分组卡片与胶囊控件。设置标题位于卡片外，模型与思考入口相邻，和发送操作放在同一输入区；聊天顶部栏与输入区采用轻阴影悬浮表面。正文 15sp / 22sp，辅助文字 14sp / 20sp，主要按钮保留至少 48dp 高的触控区域。设计说明见 [组件设计](docs/component-design.md)，深浅色截图见 `docs/screenshots/luma-components-*.png`。

表单、搜索和目录输入框统一使用 18dp 连续圆角，聊天输入区使用 26dp 连续圆角，由共享布局样式管理。供应商模型列表及聊天模型选择列表使用 20dp 外圆角，列表内容在圆角边界内裁剪；聊天列表的选中行使用 16dp 圆角高亮。模型、模型配置、目录和上下文详情弹层共用顶部圆角、拖动柄、遮罩与深浅色适配。

输入框下方可直接切换供应商、模型和思考程度。按钮显示「供应商 · 模型」，主菜单默认展示当前供应商已添加的模型，并标记当前项。「供应商」二级菜单显示各家名称和已选模型；选择另一家后查看它的可用列表，点选模型才正式切换。支持搜索模型、刷新、手填 ID 和最近使用。官方档位来自 CLI 模型目录；第三方目录在编辑页获取并勾选，聊天刷新不自动导入远程目录。每个服务、模型分别记住档位。同供应商切换在下一轮生效，保留当前对话；跨供应商开始新会话并保留输入草稿。执行中、连接中、模型读取中和登录中锁定切换。Ultra 仅向 CLI 目录支持的模型展示。详见 [模型选择](docs/model-selection.md)。

「设置 → 账户与模型」统一管理官方登录和第三方供应商。「第三方API」分组直接平铺供应商列表，新增和编辑进入表单，返回后回到同一列表；编辑表单的保存按钮固定在底部，列表滚动位置在编辑返回后保留。删除仍使用确认提示。

每个供应商保存独立的可用模型列表，管理页显示模型数量。新增或编辑时，填写 API 地址和密钥后点击「获取模型列表」，从候选目录勾选需要的模型并点击「添加所选」。新模型默认不选，可搜索、全选当前筛选结果或清空选择；添加时保留已有条目并去重，取消时列表不变。也可手动添加、搜索和移除模型。聊天中的模型选择器使用保存后的列表，并单独记住当前模型。已有单模型配置自动保留为一项。获取无需先保存或启动 CLI；编辑已有配置时可使用其保存的密钥。修改地址会清空旧目录，修改密钥会取消旧请求；认证失败和空列表保留已有条目。

模型列表获取自动适配末尾 `/v1`：先请求所填地址下的 `/models`；遇到 404、405 或不符合目录格式的响应时，再尝试补上或移除末尾 `/v1`，最多两次。保留域名、端口及路径前缀，成功的空列表、认证错误、限流、网络故障与重定向均不触发路径重试。此适配仅用于模型目录，保存的 Base URL 和聊天请求地址仍按用户配置。

设置、供应商页面与右侧面板统一使用分层滑动：进入为 280ms，返回为 240ms，底层页面轻微位移；页面保持不透明，避免文字叠影。侧栏项目展开与箭头旋转同步过渡。返回页面时保留滚动位置及手动阅读状态；动画期间仍可连续返回或反向导航，并遵循系统动画时长设置。

## 构建

需要 JDK 21、Android SDK platform 37、Python 3.12+、Docker Desktop Linux containers。Node 22+ 用于桥接测试。Gradle wrapper 随源码提供。

```powershell
# 首次构建运行环境；此开发步骤需要联网，耗时较长。
python scripts/prepare-runtime.py --arch aarch64

# local.properties 中设置 sdk.dir，JAVA_HOME 指向 JDK。
./gradlew.bat :app:assembleDebug :app:testDebugUnitTest :terminal:testDebugUnitTest :app:lintDebug
npm test
```

运行环境生成于 `app/src/main/assets/embedded` 与 `app/src/main/jniLibs/arm64-v8a`。大文件不纳入 Git；manifest、版本锁和构建脚本保留。`preBuild` 校验 payload 和 native 文件 SHA-256，缺失时直接报错。可用 `--registry-mirror HOST` 指定 OCI 镜像站，digest 保持不变。

APK 输出：`app/build/outputs/apk/debug/app-debug.apk`。当前使用开发签名，尚未配置发布密钥。

## 0.6.26 验证记录（2026-12-07）

- 移除「上下文使用情况」中的「占已用上下文 · 拆分为估算值」说明行，保留彩色分段条、三项百分比和用量数据；同步调整现有 UI 测试断言。
- 完整 ARM64 debug 构建、内置环境校验与 App JVM 60 项通过；lint 0 errors / 34 warnings。APK 签名及内容校验通过，确认说明文字已移除、23 项运行时资源与源码一致，且未打包预览 Activity。本轮未运行设备 UI 测试或更新截图。
- 安装包为 `dist/codex-android-0.6.26-arm64-debug.apk`（versionCode 32），SHA-256 为 `ec27ffbb8defee409532503b4a0d9014f347e309edb119f2d640c9e9a314296b`，已写入 `dist/SHA256SUMS.txt`。

## 0.6.25 验证记录（2026-12-07）

- 「上下文使用情况」使用一条彩色分段条展示已用内容构成：系统蓝色、工具橙色、消息绿色；下方三个图例分别显示百分比和 token 数。总用量与窗口占用率保留在上方；构成比例保留一位小数，非零且小于 0.1% 显示 `<0.1%`，拆分继续标明为估算值。
- 模拟器浅色和 320dp 深色下 `ContextUsageTest` 各 2 项通过，核对分段条、图例位置、94.2% / 5.3% / 0.5% 的样例比例及其余指标。截图见 `docs/screenshots/context-segmented-sheet.png` 与 `context-segmented-sheet-dark-narrow.png`；模拟器密度与夜间模式已恢复。
- 完整 ARM64 debug 构建、内置环境校验与 App JVM 60 项通过；lint 0 errors / 34 warnings。签名及 APK 内容校验通过，安装包为 `dist/codex-android-0.6.25-arm64-debug.apk`（versionCode 31），SHA-256 为 `f68a6bfb012f346f6c9b0a9d6b25d934759dee1a2b5705ab68b8f47d64f1b08f`。本轮未安装到真机或发送真实模型请求。

## 0.6.24 验证记录（2026-12-07）

- 移除输入框外侧底部的输出速度、首字延迟与缓存命中率文本。指标统一在圆环打开的「上下文使用情况」中展示，补齐此前详情缺少的首字延迟；任务运行时详情每 500ms 刷新输出速度，内容支持滚动。
- `ContextUsageTest` 在模拟器浅色和 320dp 深色下各 2 项通过，验证底部指标行消失、圆环位置与详情完整数值。截图见 `docs/screenshots/context-ring-workspace.png`、`context-usage-sheet.png` 及同名 `-dark-narrow.png`。模拟器密度与夜间模式已恢复。
- 完整 ARM64 debug 构建、内置环境校验与 App JVM 60 项通过；lint 0 errors / 34 warnings。APK 签名通过，运行时资源与源码一致，未打包预览 Activity 或旧指标行。安装包为 `dist/codex-android-0.6.24-arm64-debug.apk`（versionCode 30），SHA-256 为 `bfc4dc07baf07598a073e79362d7646e12254e687792ba8350b5107f481f9932`。本轮未安装到真机或发送真实模型请求。

## 0.6.23 验证记录（2026-12-07）

- 第三方供应商内置固定 `User-Agent: Codex Desktop/0.174.0-alpha.17 (Windows 10.0.28000; x86_64) unknown (Codex Desktop; 26.1201.41126)` 与 `originator: Codex Desktop`，无需设置开关。聊天通过 CLI 的供应商 `http_headers` 注入；模型目录的首选与备用路径也使用相同值。详细行为见 [第三方 API](docs/custom-api.md)。
- Node 47 项、固定 Codex 0.173.0 集成测试 3 项、App JVM 60 项、终端 JVM 6 项通过。真实 CLI 验证直接及代理路径共 16 轮对话的请求头、认证、模型切换与输出限制；Android HTTP client 在本地 HTTP fixture 上核对目录两条路径的完整 UA、originator 与凭据；代理测试覆盖压缩请求的标识透传。
- 完整 ARM64 debug 构建与内置环境校验通过，lint 0 errors / 34 warnings；核对 APK 内 12 项运行时资源与源码一致、Android DEX 与 Node 均含完整固定 UA，且未打包预览 Activity。APK 签名校验通过，安装包为 `dist/codex-android-0.6.23-arm64-debug.apk`（versionCode 29），SHA-256 为 `cbde68e4cda4bf259a7286e2d268cf608720bb74bbc9ba68207f692ad65a09e7`，已写入 `dist/SHA256SUMS.txt`。本轮未运行设备测试或连接真实供应商。

## 0.6.22 验证记录（2026-12-07）

### 单个模型配置（同日第六轮）

- 供应商编辑页的每个模型加入「配置」入口；底部 sheet 并排显示上下文窗口、最大输出输入框，思考等级与输入模态使用多选 chip。保留紧凑间距与主题色，支持取消、重置及公开草稿的 Activity 重建恢复。配置先回填表单，再随「保存并使用」持久化。
- Token 输入支持整数、K / M 与小数单位（如 `1.5M`），精确保存，不四舍五入；校验正整数、范围与最大输出不超过上下文窗口。旧数据保持自动能力匹配，手动配置优先于目录能力。模态声明支持文本、图片、音频；本轮没有新增附件上传流程。
- 聊天思考菜单只列所选等级；上下文圆环在首次 usage 前使用配置窗口，之后采用 CLI 回报的有效窗口。Bridge 按模型注入 `model_context_window`，切换窗口时重载空闲会话并保留历史。设置最大输出的供应商通过本机鉴权流式代理注入 `max_output_tokens`，未配置模型保持默认值，压缩请求保持原字段。
- Node 47 项及固定 CLI 的 2 项集成测试通过：核对 256K / 128K 上下文窗口、64K / 32K 输出限制、默认模型回退、8 轮历史和凭据隔离。仅访问本地模拟 Responses 服务。
- 模拟器新增 4 项配置测试在浅色和 320dp 深色均通过，另有 17 项供应商管理、模型菜单、跨供应商选择及存储回归通过。截图见 `docs/screenshots/model-configuration.png` 与 `model-configuration-dark-narrow.png`。使用独立预览包，未安装到真机或发送真实模型请求。
- 完整 ARM64 debug 构建、内置运行环境校验、App JVM 59 项通过；lint 0 errors / 34 warnings。APK 中 Bridge 与输出代理匹配源码，包含 ARM64 运行环境，预览 Activity 未打包。安装包为 `dist/codex-android-0.6.22-arm64-debug.apk`，SHA-256 为 `d930decc6adc85a44e898a759b85e3bc8a336795316cf96fd4aafbf73fac893f`。

### 全局界面收紧（同日第五轮）

- 全应用统一收紧留白：页面外边距 16dp → 12dp、分组间距 6dp → 4dp、顶栏 64dp → 52dp、输入框圆角 24dp → 18dp、输入控件圆角 20dp → 14dp；可点击行最小高度 44dp、行内上下留白 10dp。
- 侧栏：项目行 44dp → 40dp、会话行 40dp → 36dp（字号 13sp），分隔线与标题缩进 20/24dp → 16dp，底部设置行 48dp → 44dp。
- 设置页：分组圆角 14dp → 12dp，行内图标 20dp → 18dp、标题 14sp、数值 13sp；项目管理、运行与诊断、账户等页面内边距 16dp → 12dp，对话框内容间距 12dp → 8dp。
- 聊天页：顶栏标题 16sp → 15sp，状态条与输入框上下留白减小，输入框最小高度 36dp → 30dp；空状态标题 24sp → 22sp，建议项行高与图标同步收紧。
- 联网搜索、供应商、运行权限、模型选择与目录选择等二级页与底部 sheet 同步收紧（列表行 56dp → 44dp，列表项间距 4dp → 2dp）。终端键栏与浏览器地址栏未改，保留触控高度。
- 验证：App JVM 54 项、lint 0 errors / 34 warnings 通过；预览包在模拟器上 MessageRendering 9、PerformanceBar 2、CompactLayout 5、NavigationMotion 5、SearchSettings 3、ProviderManager 4、ProviderComposer 3、ModelControls 4、ApprovalMode 1、TerminalPanel 1、ProjectlessWorkflow 1、ProviderCatalog 8、SharedFolderPicker 3、McpElicitation 2、ProviderStore 6、SearchStore 4、ProviderSettings 1、ProviderCatalogPath 6 项通过，截图保存为 `docs/screenshots/tight-workspace.png`、`tight-settings.png`、`tight-drawer.png`。
- 完整 ARM64 debug 构建通过，dex 中不含预览 Activity。最终包覆盖 `dist/codex-android-0.6.22-arm64-debug.apk`，SHA-256 为 `c3ced5752179ed41da543ca0e6bfe2cdbeecf4c7eb1c97d723fb3bcbc8dcdef4`，已更新 `dist/SHA256SUMS.txt`。未连接真机，未发送真实模型任务。

### 悬浮标签抽屉与多终端（同日第四轮）

- 右侧标签栏只列已打开的页面（变更、每个独立终端、每个浏览器网页），未打开的工具不再占位。收起态保持固定 48dp 图标栏；展开态改为右对齐、184dp 宽的悬浮抽屉，覆盖内容并带遮罩、圆角与阴影，显示「变更」「终端 1」「终端 2」「浏览器 2」等名称，网页另显示页面标题，展开前后工具内容宽度不变。选择标签、新建标签、点击遮罩或顶部按钮后自动收起。
- 终端运行时改为多终端注册表：每个终端拥有独立会话、模拟器与进程，稳定 ID 与递增名称，最多 8 个；右侧栏「+」新建终端或浏览器网页，面板标题旁「×」关闭当前标签。服务销毁与 Bridge 退出按全部终端状态处理。
- 浏览器点击在脚本内 `scrollIntoView` 之后追加一次渲染提交等待，再发送原生触摸事件，避免滚动尚未提交到合成器时点击落在上一帧（320dp 深色下同源 iframe 点击失败即由此导致）。仍使用真实 `MotionEvent` 并保留 `isTrusted` 校验。
- 验证：完整 ARM64 debug 构建、App 与终端 JVM 单元测试、App 与终端 lint 均通过；预览包在模拟器上 400dp 浅色 `BrowserPanelTest`、320dp 深色 `BrowserPanelTest` 与 `TerminalPanelTest` 各 1 项通过，展开态截图保存为 `docs/screenshots/workspace-tabs-expanded.png`，模拟器密度与夜间设置已恢复。`TerminalTabsTest` 需要真实终端运行环境，未在本轮执行；未连接真机。
- 最终包覆盖 `dist/codex-android-0.6.22-arm64-debug.apk`（约 282 MiB，含内嵌运行时），SHA-256 为 `8e7c5034b698e3836c9dc35cde2c3d7c338904bccd4dd81fd5e1d152e6d88ce2`，已更新 `dist/SHA256SUMS.txt`。

### 紧凑转录、上下文圆环与性能指标（同日第三轮）

- 回复渲染按桌面端截图收紧：正文 15sp/22sp、代码 13sp/19sp，段落块间距 6dp，时间线项间距 8dp；去掉 AI 回复的「C」头像与名称行，复制按钮缩为 28dp 并靠右；行内代码带灰底 chip。
- 思考、工具、命令、文件与计划全部改为单行灰色小字加 14dp 图标，不再使用卡片、分组标题与竖线；行首为动词（「运行了命令」「调用了工具」「搜索了」「思考了」「更新了计划」「已创建/编辑了/删除了/重命名了」），命令与工具名以等宽字体跟在后面并单行省略，点击仍可展开详情。每个 turn 结束后追加一行「用时 mm 分 ss 秒」。
- 输入框外侧底部新增性能指标行：输出速度、首字延迟、缓存命中率，数据来自 `thread/tokenUsage/updated` 与本地计时；CLI 返回用量前按流式字符数估算输出 token。发送按钮左侧新增上下文占用圆环，点击打开底部 sheet，显示已用/总量、百分比、系统/工具/消息拆分（工具取自 Bridge 新增的 `GET /tools` 规格字节数，消息按会话条目估算，系统为剩余量，标注为估算值），以及本对话累计输入、累计输出、缓存命中率与输出速度。
- 验证：Node 43 项、`npm run check`、App JVM 54 项、lint 0 errors / 34 warnings 通过；预览包在模拟器上 MessageRendering 9 项、PerformanceBar 2 项、CompactLayout 5 项、SearchSettings 3 项、TerminalPanel 1 项、NavigationMotion 5 项通过，截图保存为 `docs/screenshots/compact-transcript.png`、`compact-transcript-light.png`、`performance-bar.png`、`context-sheet.png`。整包串行运行时 `BrowserPanelTest` 进程崩溃，单独运行各测试类均通过，未修改浏览器代码；未连接真机，未发送真实模型任务。
- 完整 ARM64 debug 构建通过，dex 中不含预览 Activity。最终包覆盖 `dist/codex-android-0.6.22-arm64-debug.apk`，SHA-256 为 `078a82648ddc5e2933b354c7db67573bbffc4f52ebaa52ad429117acde37777f`，已更新 `dist/SHA256SUMS.txt`。

### 联网搜索优先级、原生工具与运行权限（同日第二轮）

- 联网搜索改为有序回退链：列表顺序即优先级，可上下移动；每家独立开关，保存一家不影响其它家；单家 8 秒、整链 18 秒预算，全部失败才报错并附带每次失败原因。旧版「单一活动供应商」配置首次读取时自动迁移。Node 12 项搜索测试覆盖顺序回退、尝试记录、共享预算与脱敏。
- 本地工具改用 `thread/start` / `thread/resume` 的 `dynamicTools` 注册为原生函数工具，模型直接调用 `web_search`、`web_fetch`、`get_current_time`、`browser_*`，不再出现 `mcp__crabcodex` 前缀；Bridge 在进程内响应 `item/tool/call`，截图以内联 data URL 图片返回。CLI 托管搜索通过 `web_search="disabled"` 关闭以避免重名。真实 CLI 集成断言工具名与事件中均无 MCP 前缀。
- 新增「设置 → 运行权限」三档预设（每次询问 / 自动审查 / 完全访问），Bridge 在 `thread/start`、`thread/resume`、`turn/start`、`thread/settings/update` 上覆盖 `approvalPolicy`、`approvalsReviewer` 与沙箱，并接入 `item/permissions/requestApproval`。自动审查在第三方 Responses 供应商下由 CLI 决定是否可用，不可用时回退为询问；完全访问不再产生审批请求。
- 验证：Node 42 项、`npm run check`、容器内真实 CLI 集成 3 项、App JVM 49 项通过；预览包在模拟器上 8 项通过（搜索列表/排序/迁移、运行权限页），浅色与深色截图已保存为 `docs/screenshots/search-provider-order.png`、`search-provider-order-dark.png`、`approval-mode.png`、`approval-mode-dark.png`，模拟器夜间设置已恢复。
- 完整 ARM64 debug 构建通过，lint 0 errors / 35 warnings；核对 9 个运行时脚本与源码一致、dex 中不含预览 Activity。最终包覆盖 `dist/codex-android-0.6.22-arm64-debug.apk`，SHA-256 为 `dae06a17bea266a41ca12374c5bb009cb07aa8718109d945cb8880d786e81b0f`，已更新 `dist/SHA256SUMS.txt`。未连接真机，未使用真实供应商或用户密钥。

### 浏览器与工具面板（同日首轮）

- 加入内置 WebView 与 8 项浏览器 MCP 工具，用户和 AI 共用网页、Cookie 与登录状态。变更、终端和每个网页统一在右侧竖向标签栏切换；移除浏览器顶部横向标签栏，右栏「+」新建网页，面板标题旁「×」关闭当前网页。工具切换、关闭面板与 Activity 重建保留当前进程的网页实例。
- 400dp 浅色和 320dp 深色浏览器回归最终各 1 项通过，覆盖中文填表、可信触摸点击、同源 iframe、嵌套 Shadow DOM、旧引用拒绝、Cookie、后台操作与截图、新建/关闭网页、工具切换及重建。窄屏首轮 Shadow DOM 点击失败，加入视口稳定等待和点击前位置复核后通过；动作仅发送一次。已检查并更新 `browser-panel.png` 与 `browser-panel-dark-narrow.png`。
- 统一标签栏的终端回归在 400dp 浅色、320dp 深色和 1.8 倍字体下通过，覆盖草稿、按键布局、工具切换与重建。早期合并回归在清理已关闭网页时误报，修正测试清理后单独浏览器复测通过。模拟器密度、字体和夜间设置已恢复。
- 隔离 x86_64 完整运行环境在 Android 模拟器上的模型工具集成最终 1 项通过，验证实际 PRoot → Codex CLI 0.173.0 → MCP → WebView，完成导航、中文输入和可信点击。使用本地模拟 Responses 服务，未使用用户供应商密钥或发送计费模型请求。此前固定 CLI 容器集成 3 项、Node 34 项与脚本语法检查通过；最后的 Kotlin 点击修复后重跑 Android 集成。
- 最终完整 ARM64 debug 构建、App JVM 49 项和终端 JVM 6 项通过。App lint 0 errors / 33 warnings，终端 lint 0 errors / 18 warnings。校验 payload、4 项 native 文件、全部运行时脚本、许可及浏览器/终端类通过，确认仅含 ARM64，未包含预览 Activity 或隔离模拟器运行环境。
- 该轮包为 `dist/codex-android-0.6.22-arm64-debug.apk`（versionCode 28），SHA-256 为 `d4d71d0469ba0b0a17b52e128022ad9570d8f563a7d45ab3f09fcb6f1547bd68`；同名文件已被同日第二轮构建覆盖，当前哈希见上一节。此前真机测试被小米系统冻结/终止，随后 USB 断开；真机现有安装为较早的中间包，最终包尚待连接后覆盖安装及复测。测试时的保持唤醒原值 0 已保存在 `.local/browser-device-stay-awake-original.txt`，重连后需恢复该值。

## 0.6.21 验证记录（2026-12-06）

- 终端功能键替换为紧凑自适应布局，统一 14sp 字号、40dp 默认高度、2dp 键间距和较小内边距。根据屏幕宽度及实际文字测量值选择列数，手机两行、宽屏一行，大字体自动增加行数；最后一行末键占用剩余空间。Ctrl、Alt 选中时保留尺寸、位置并提供选中语义。
- 400dp 浅色、320dp 深色、320dp / 1.8 倍字体、600dp 宽屏共 4 项 UI 回归通过，覆盖全部按键可见、文字适配、修饰键布局稳定、导航/重建与草稿保持。文字溢出检查最初因 Compose 像素取整误报，按实际可用宽度修正后通过；窄屏首轮超出 30 秒测试时限，延长时限后复测通过。已检查 `terminal-panel.png`、`terminal-panel-dark-narrow.png`、`terminal-panel-large-font.png`、`terminal-panel-wide.png` 和修饰键选中截图；模拟器密度、字体与夜间设置已恢复。
- 真机界面/前台服务与键盘聚焦共 2 项回归通过，覆盖中文 IME、Tab 补全、Activity 重建、关闭面板后持续输出，以及键盘打开/关闭各只调整一次终端尺寸，历史和未回车命令保持。真机截图已更新为 `docs/screenshots/terminal-device.png`。
- 完整 ARM64 debug 构建、App JVM 44 项和终端 JVM 6 项通过；App lint 0 errors / 27 warnings，终端 lint 0 errors / 18 warnings。APK payload、4 项 ARM64 native 文件、脚本、许可与类校验通过，确认不含预览 Activity。本轮未重跑 Node、Shell 核心或真实模型请求。
- 已覆盖安装并确认 0.6.21（versionCode 27），冷启动 `Status: ok`。安装包为 `dist/codex-android-0.6.21-arm64-debug.apk`，SHA-256 为 `0d92d73ed9300e191b591a96699bc95adafb946e986a4401205c79ff3fe06f82`，已写入 `dist/SHA256SUMS.txt`。

## 0.6.20 验证记录（2026-12-06）

- 修复键盘弹出与收起时终端内容闪动：IME 动画期间暂停模拟器与 PTY resize，布局完成后同步一次最终尺寸，并在原生视图释放时清理监听。
- Xiaomi 23127PN0CC 的逐帧回归在旧版明确复现连续调整行数 `[36, 34, 31, 28, 25, 23, 21, 20, 19, 18, 17]`；修复后重复两轮均为打开 `[36, 17]`、关闭 `[17, 36]`。历史、未回车命令与无键盘的焦点切换保持，最终回车执行通过。
- 真机聚焦、界面/前台服务和 Shell 核心共 3 项测试分别通过，覆盖中文 IME、Tab 补全、Activity 重建、关闭面板后持续输出，以及目录/变量、历史、光标编辑、vi、Ctrl+C、退出与重启。App JVM 44 项和终端 JVM 6 项通过。
- 完整 ARM64 debug 构建通过；App lint 0 errors / 27 warnings，终端组件 lint 0 errors / 18 warnings。APK payload、4 项 ARM64 native 文件、终端脚本、许可与类校验通过，确认不含预览 Activity；上游文件仅记录过的 TerminalView 本地补丁有差异。本轮未重跑预览截图、Node 或真实模型请求。
- 已覆盖安装并确认 0.6.20（versionCode 26），冷启动 `Status: ok`。安装包为 `dist/codex-android-0.6.20-arm64-debug.apk`，SHA-256 为 `86ee736d59dd265150b78379db721473548e552382d0a8500178cfb7b7ff4c8e`，已写入 `dist/SHA256SUMS.txt`。

## 0.6.19 验证记录（2026-12-06）

- 独立终端替换为原生终端模拟器，直接接收软键盘、中文组合输入与硬件按键；接入固定版本 Termux emulator/view 与自有 JSON/PTY 适配器，保留原前台服务、右侧面板和持续 Bash。支持补全、历史、光标、Ctrl/Alt、颜色、备用屏幕、全屏 TUI、滚动记录、长按复制及 bracketed paste。辅助键分两行，更多菜单提供功能键、清屏和字号调整；浅色页面也使用终端调色板底色，保证普通文字可见。
- Bash 使用 `xterm-256color` / `truecolor`，首次提示符钩子发出随机标记，Python 识别后才开放输入。终端查询回复和 resize 使用原顺序队列，模拟器操作集中到主线程。终端未回车命令由 Bash 保持，Activity 重建与关闭工具面板保留同一会话。
- JVM 50 项通过：App 44 项、终端模块新增 6 项，覆盖光标与宽字符、256 色/真彩色、备用屏幕恢复与重置、光标查询回复、Unicode 与 bracketed paste，以及 resize/滚动记录上限。旧的简化文本缓冲与 3 项对应测试已移除。
- Xiaomi 23127PN0CC 上，核心 Shell 测试通过，验证真实 Tab 文件补全、↑ 命令历史、左右光标编辑、中文 `read`、目录与变量、BusyBox `vi` 编辑保存、Ctrl+C、Ctrl+D、退出/重启和进程清理。测试最初在 Ctrl+C 后立即续写命令及连续批量发送编辑器模式键时超时；增加分步输出诊断，等待新提示符并分别发送编辑器模式键后通过。`vi` 保存验证使用 ASCII 文本，中文输入另由 Shell 与 IME 用例验证。
- 真机界面/服务测试最终通过，覆盖 InputConnection 中文组合提交、辅助 Tab、实际软键盘显示、Activity 重建后继续未回车命令，以及关闭侧栏后继续输出。真机截图为 `docs/screenshots/terminal-device.png`。
- 400dp 浅色与 320dp 深色预览测试各 1 项通过，覆盖逐字符输入、工具切换、重建、聊天草稿与终端输入保持、结束和返回。首轮测试返回终端后过早读取尚未挂载的原生 View，补充屏幕显示等待后复测通过。已检查 `terminal-panel.png` 和 `terminal-panel-dark-narrow.png`；模拟器密度和深色设置已恢复。
- 最终 ARM64 debug 构建和两个模块的 lint 通过：App 0 errors / 27 warnings，终端组件 0 errors / 18 warnings。已校验 APK 的 payload、4 项 native 文件、`terminal.py`、许可文本和终端类，确认未包含预览 Activity；上游来源文件哈希与本地 IME 补丁也已核对。本轮未重跑 Node 或真实模型任务。
- 已覆盖安装并确认 0.6.19（versionCode 25），冷启动 `Status: ok`。安装包为 `dist/codex-android-0.6.19-arm64-debug.apk`，SHA-256 为 `5687e33982752586dfb4199ad30b38f5ce9b3d7a35d40a8d1c4b22783d77c990`，已写入 `dist/SHA256SUMS.txt`。

## 0.6.18 验证记录（2026-12-06）

- 顶栏变更入口替换为右侧栏图标，打开全屏工具首页，通过「变更」和「终端」卡片进入各工具；工具页返回首页，收起按钮直接返回聊天，保留阅读位置与各自草稿。
- 终端接入内置 Bash 和 Python PTY，支持真实命令、中文及交互输入、持续目录与变量、实时输出、Ctrl+C、Ctrl+D、清屏、结束与重启。输出有界，输入按顺序发送；前台服务承载进程，关闭面板或重建 Activity 保留会话。运行时脚本使用原子更新，避免与 Bridge 并发启动读取未完成内容。
- JVM 47 项通过，包括新增的回车、退格、分段转义序列、中文、清屏与输出上限测试；3 项相关 UI 测试和 2 项 320dp 深色补测通过，最终终端用例深浅色复测均通过。覆盖工具路由、滑动方向、返回、重建、聊天及终端草稿、输入回传、清屏和结束。模拟器设置已恢复，截图见 `docs/screenshots/workspace-panel.png`、`workspace-changes.png`、`terminal-panel.png` 及对应深色文件。
- Xiaomi 23127PN0CC 上，Shell 核心与真实界面/前台服务两项分别复测通过，验证 `cd`、环境变量、中文 `read`、Ctrl+C 中断、退出/重启、进程清理及关闭面板后继续输出。合并测试曾因前台切换在启动阶段挂起，主动终止；真实界面测试首次等待输出超时，补充诊断信息后复测通过。真机截图为 `docs/screenshots/terminal-device.png`，本轮未发送真实模型任务。
- 最终完整 ARM64 debug 构建及 lint 通过，lint 0 errors / 27 warnings；APK 内运行环境、4 项 native 文件及 `terminal.py` 校验通过，确认不含 `RenderPreviewActivity`。本轮未重跑 Node 测试。
- 已在真机覆盖安装并确认 0.6.18（versionCode 24），最终冷启动返回 `Status: ok`。安装包为 `dist/codex-android-0.6.18-arm64-debug.apk`，SHA-256 已写入 `dist/SHA256SUMS.txt`。

## 0.6.17 验证记录（2026-12-06）

- 移除聊天顶栏的新建会话按钮，将新建图标放到侧栏右上角原设置位置；设置入口固定在侧栏底部，项目与历史列表独立滚动。新建仍进入无项目会话，项目旁的「+」保留原有行为。
- 项目内及「最近」的会话行统一收紧为 40dp，去掉上下行间留白，保持 14sp 字号与垂直居中。
- 入口调整后的 6 项 UI 回归和 2 项 320dp 深色补测通过；随后收紧会话间距，最终 3 项浅色回归与 1 项 320dp 深色复测全部通过，覆盖固定入口、滚动、搜索、会话选择、新建返回聊天及阅读位置恢复。已检查并保存 `docs/screenshots/projectless-drawer.png`、`projectless-drawer-dark-narrow.png` 及对应聊天页面截图；模拟器密度与深色设置已恢复。
- 最终完整 ARM64 debug 构建及 lint 通过，lint 0 errors / 27 warnings；APK 内运行环境及 4 项 native 文件 SHA-256 校验通过，确认不含 `RenderPreviewActivity`。本轮为界面调整，未重跑 JVM、Node 或真实模型请求。
- 已在 Xiaomi 23127PN0CC 覆盖安装并确认 0.6.17（versionCode 23），冷启动返回 `Status: ok`。安装包为 `dist/codex-android-0.6.17-arm64-debug.apk`，SHA-256 已写入 `dist/SHA256SUMS.txt`。

## 0.6.16 验证记录（2026-12-06）

- 设置入口及项目页统一命名为「项目管理」，移除项目页的模型与思考程度控件；「账户 → 供应商与模型」集中管理供应商及其可用模型。聊天输入框继续显示当前供应商与模型，并支持切换。
- 受影响的 4 项模拟器 UI 测试全部通过，覆盖设置入口、侧栏项目导航、系统文件夹选择入口及供应商编辑连续返回。已检查并更新 `docs/screenshots/compact-settings.png` 与 `shared-project-settings.png`。
- 完整 ARM64 debug 构建及 lint 通过，lint 0 errors / 27 warnings；APK 内运行环境及 4 项 native 文件 SHA-256 校验通过，确认不含 `RenderPreviewActivity`。本轮未重跑 JVM、Node 或真实模型请求。
- 已在 Xiaomi 23127PN0CC 覆盖安装并确认 0.6.16（versionCode 22），冷启动返回 `Status: ok`。安装包为 `dist/codex-android-0.6.16-arm64-debug.apk`，SHA-256 已写入 `dist/SHA256SUMS.txt`。

## 0.6.15 验证记录（2026-12-06）

- 模型主菜单默认只显示当前供应商的可用模型，当前模型打勾；「供应商」二级菜单显示各家名称与已选模型，并标记当前供应商。浏览另一家不立即激活，选定模型后才切换，输入框持续显示当前「供应商 · 模型」。
- 模型与目录相关 15 项用例中 14 项首轮通过；子菜单返回用例遇到 Espresso 窗口焦点定位错误，改用系统按键事件后复测通过。覆盖同名模型、密钥/思考偏好、草稿、重建恢复、浏览不激活、返回保留主菜单和官方账户往返。320dp 深色补测通过，已检查主菜单与子菜单截图，模拟器密度和深色设置已恢复。
- 最终完整 ARM64 debug 构建及运行环境校验通过，lint 0 errors / 27 warnings。此次菜单调整未重跑 JVM 和 Node 测试；前续 0.6.14 的 JVM 44 项、供应商相关 31 项模拟器回归及 2 项深色补测通过。本轮未发送真实模型请求。
- 已在 Xiaomi 23127PN0CC 覆盖安装并确认 0.6.15（versionCode 21），冷启动返回 `Status: ok`。安装包为 `dist/codex-android-0.6.15-arm64-debug.apk`，SHA-256 已写入 `dist/SHA256SUMS.txt`。

## 0.6.14 验证记录（2026-12-06）

- 获取远程目录后由用户勾选添加到可用列表，支持筛选全选、清空选择、取消和追加去重，保留手动模型；聊天刷新不再自动导入远程目录。
- 输入框接入跨供应商模型选择，按供应商记忆模型与思考程度。同供应商保留会话，跨供应商开始新会话并保留草稿；非默认模型在激活前保存，避免被默认值覆盖。
- 完整 ARM64 构建、JVM 44 项及供应商相关模拟器 31 项通过，最终 320dp 深色补测 2 项通过，lint 0 errors / 27 warnings。模型弹层补齐深色状态栏图标颜色。安装包和 SHA-256 已保存在 `dist/`。

## 0.6.13 验证记录（2026-12-06）

- 变更视图改为从右侧滑入的全屏面板，覆盖聊天顶栏和输入框；右上角收起按钮或系统返回键关闭面板。聊天阅读位置、草稿和面板重建状态均保留，面板打开时停用左侧菜单滑动手势。
- 新增共用面板容器和内容路由，当前接入文件变更，后续终端与浏览器可复用。标题保持 16sp，并补齐夜间窗口样式，修正 Activity 重建后系统栏露出浅色底色的问题。
- 完整 ARM64 debug 构建及内置运行环境校验通过，lint 0 errors / 27 warnings。本轮仅调整界面导航及样式，未重跑 JVM、Node 或真实模型测试。
- 模拟器导航与页面截图 6 项通过，320dp 深色模式 2 项通过；夜间资源修正后，全屏尺寸、滑动方向、界面重建、草稿保留和中途返回用例复测通过。已检查 `docs/screenshots/workspace-panel.png`、`workspace-panel-entering.png` 及对应 `-dark-narrow.png`，模拟器设置已恢复。
- 已在 Xiaomi 23127PN0CC 覆盖安装最终 0.6.13（versionCode 19），启动正常。安装包为 `dist/codex-android-0.6.13-arm64-debug.apk`，SHA-256 已更新。

## 0.6.12 验证记录（2026-12-06）

- 会话标题从 18sp 调小为 16sp；完整 ARM64 构建及 lint 通过，本轮为字号调整，未重跑测试。
- 已在 Xiaomi 23127PN0CC 覆盖安装并确认 0.6.12（versionCode 18），应用启动正常，安装包 SHA-256 已记录。

## 0.6.11 验证记录（2026-12-06）

- 顶栏以当前会话名称替换项目切换按钮，未开始时显示「新聊天」，长标题单行省略。名称随创建、恢复和列表刷新更新，当前会话不在已加载列表中时保留恢复得到的名称。
- 「对话 / 变更」切换栏合并为顶栏文件变更图标，点击往返切换并以底色表示选中状态，保留阅读位置。
- 完整 ARM64 debug 构建及内置运行环境校验通过，lint 0 errors / 27 warnings。会话名称改动后的 JVM 单元测试 44 项及无项目会话创建/恢复工作流通过；随后仅调整变更入口，最终页面截图与阅读位置导航 2 项测试通过，320dp 深色阅读位置导航补测 1 项通过。
- 已检查 `docs/screenshots/conversation-toolbar.png`、`conversation-toolbar-dark-narrow.png` 和 `conversation-changes-dark-narrow.png`；窄屏标题省略且图标完整可用，模拟器密度及深色设置已恢复。
- 已在 Xiaomi 23127PN0CC 覆盖安装并确认 0.6.11（versionCode 17），应用启动正常。本轮未执行真实模型请求；安装包为 `dist/codex-android-0.6.11-arm64-debug.apk`，SHA-256 已记录。

## 0.6.10 验证记录（2026-12-06）

- 侧栏和项目设置页统一使用「+」添加图标，点击后选择「新建项目」或「选择已有文件夹」。多个项目按完整路径保存，切换时保留其它项目及各自会话；同名项目显示路径以作区分。
- 完整 ARM64 debug 构建与内置运行环境哈希校验通过；JVM 单元测试 44 项通过，lint 0 errors / 27 warnings。
- 最新模拟器 3 项相关 UI 测试通过，覆盖侧栏新建、设置页系统目录入口，以及系统选择/取消、授权保存、同名不同路径项目、去重、ViewModel/Activity 重建、分别发送及恢复聊天、无项目独立子目录和撤销授权。
- 前续 0.6.8–0.6.9 验证包含 Node 测试 13 项及 `npm run check`、侧栏/搜索/无项目会话 9 项相关用例，以及 320dp 深色多项目综合测试，均已通过。系统选择器测试曾因多窗口节点定位和返回等待失败，修正测试后复测通过；最新入口合并后复测的是上述 3 项，未重跑深色窄屏用例。
- 已检查最新截图 `docs/screenshots/project-add-menu.png`、`shared-project-settings.png` 和 `multiple-project-folders.png`，均使用统一添加入口。
- 已在 Xiaomi 23127PN0CC 覆盖安装并确认 0.6.10（versionCode 16），启动正常。前续 0.6.9 真机测试已验证内置 Python 经 `/storage` 读写应用 external files 目录；系统选择器流程在模拟器验证，本轮未新增真实模型、SD 卡或完整运行时回归。
- 安装包为 `dist/codex-android-0.6.10-arm64-debug.apk`，SHA-256 已写入 `dist/SHA256SUMS.txt`。

## 0.6.7 验证记录（2026-12-06）

- 模型目录获取和刷新自动适配末尾 `/v1`，优先原路径，路径不存在、方法不匹配或返回非目录内容时尝试另一路径；保留域名、端口及路径前缀，最多两次，取消请求会终止适配。
- 完整 ARM64 debug 构建及内置运行环境校验通过；JVM 单元测试 40 项通过，lint 0 errors / 22 warnings。已确认完整包不含预览 Activity。
- 模拟器目录相关 13 项测试中，新增页面测试因同名按钮与列表项定位歧义失败；修正测试选择器后该项复测通过，其余 12 项通过。覆盖双向路径适配、路径前缀、网页响应、空目录、认证与限流、重试次数、取消、编辑获取、保存后刷新及凭据隔离。
- 已在 Xiaomi 23127PN0CC 覆盖安装并确认 0.6.7（versionCode 13），主界面启动正常。测试使用本地 HTTP fixture，未验证真实供应商端点。

## 0.6.6 验证记录（2026-12-06）

- 供应商模型列表和聊天模型选择列表补齐 20dp 外圆角及裁剪；供应商列表使用分层底色，聊天选中行使用 16dp 圆角高亮。
- 完整 ARM64 debug 构建及内置运行环境校验通过；lint 0 errors / 22 warnings。本轮为样式调整，未重跑 JVM 全套。
- 模拟器浅色模式 5 项交互与截图测试通过，覆盖列表搜索、增删、保存、切换和手填模型；320dp 深色模式 2 项通过，测试后已恢复密度与浅色设置。
- 已检查 `docs/screenshots/rounded-provider-model-list.png`、`rounded-chat-model-list.png` 及对应 `-dark-narrow.png` 截图。
- 已在 Xiaomi 23127PN0CC 覆盖安装并确认 0.6.6（versionCode 12），应用启动正常。

## 0.6.5 验证记录（2026-12-06）

- 表单、搜索和目录输入框统一为 20dp 圆角，聊天输入区为 24dp 圆角，尺寸与交互保持原有行为。
- 完整 ARM64 debug 构建与内置运行环境校验通过；lint 0 errors / 22 warnings。本轮为样式调整，未重跑 JVM 全套。
- 模拟器浅色模式 4 项交互与截图测试通过，320dp 深色模式模型列表测试 1 项通过；已检查截图，测试后恢复模拟器密度与浅色设置。
- 截图见 `docs/screenshots/rounded-provider-inputs.png`、`rounded-composer.png` 和 `rounded-provider-inputs-dark-narrow.png`。
- 已在 Xiaomi 23127PN0CC 覆盖安装并确认 0.6.5（versionCode 11），应用启动状态正常。

## 0.6.4 验证记录（2026-12-06）

- 每个供应商持久化独立的可用模型列表，支持批量获取、搜索、手动增删及恢复编辑。聊天选择器使用该目录，当前模型单独记忆；刷新目录无需启动 CLI，旧版单模型配置保留为一项。
- 完整 ARM64 debug 构建、运行环境及 APK 内 payload / native 校验通过；JVM 单元测试 39 项通过。lint 0 errors / 22 warnings，新增提示涉及为用户 HTTP 地址开放明文网络，以及 SharedPreferences KTX 用法。
- 完整模拟器回归运行 38 项；两项新增测试修正外层表单滚动定位后，供应商目录与管理 10 项复测全部通过。覆盖多模型保存、重建恢复、不同供应商隔离、聊天选择与刷新、已存密钥复用、取消旧请求、错误重试、重定向和响应大小限制。
- 320dp 深色模式下，目录管理和导航 6 项通过；已检查 400dp 浅色及 320dp 深色截图，见 `docs/screenshots/provider-model-catalog.png` 和 `provider-model-catalog-dark-narrow.png`。
- 系统动画时长设为 0 时，阅读位置恢复与连续返回 2 项通过，验证后已恢复模拟器设置。
- 已在 Xiaomi 23127PN0CC 覆盖安装并确认 0.6.4（versionCode 10），应用启动正常。模型目录测试使用本地 HTTP 服务与独立预览包，未向用户的真实供应商发起请求。

## 0.6.3 验证记录（2026-12-06）

- 设置及供应商页面加入分层滑动，对话 / 变更加入淡入淡出，侧栏项目展开同步高度及箭头动画；支持中途反向及连续返回。
- 完整 ARM64 debug APK 构建与 JVM 单元测试 34 项通过；lint 0 errors / 20 warnings。已校验 APK 内运行环境与 native 文件 SHA-256，完整包不含预览 Activity。
- 模拟器 32 项 UI / 存储用例均完成验证。修复测试模拟服务关闭时的线程竞争，以及新增阅读位置测试的标签选择器后，导航 4 项复测通过，覆盖双向位移、中途反向、连续返回、抽屉返回优先级及跨页阅读位置。
- 已检查前进与返回过程截图，页面保持不透明且没有文字叠影，见 `docs/screenshots/navigation-forward.png` 和 `navigation-back.png`。
- 已在 Xiaomi 23127PN0CC 覆盖安装并确认 0.6.3（versionCode 9），应用启动状态正常；本轮手机未执行真实模型请求。

## 0.6.2 验证记录（2026-12-06）

- 供应商列表及新增/编辑表单改为完整页面；返回按钮、系统返回键和界面重建验证通过。删除保留确认提示。
- 完整 ARM64 debug APK 构建、内置运行环境校验及 JVM 单元测试 34 项通过；lint 0 errors / 20 warnings。
- 模拟器供应商与导航测试 6 项通过，覆盖新增、编辑、切换、确认删除、表单校验、逐级返回和重建恢复。320dp 深色模式补测表单交互与截图 2 项通过。
- 已检查 400dp 浅色与 320dp 深色页面截图，见 `docs/screenshots/provider-manager.png`、`provider-editor.png` 及对应 `-dark-narrow.png`。
- 已在 Xiaomi 23127PN0CC 覆盖安装并确认版本 0.6.2（versionCode 8），应用启动成功；本轮手机未执行真实供应商切换或模型请求。

## 0.6.1 验证记录（2026-12-06）

- 完整 ARM64 debug APK 构建通过，内置运行环境 SHA-256 校验通过；完整包不含预览 Activity。lint 0 errors / 20 warnings。
- JVM 单元测试 34 项、Node 桥接测试 13 项通过。新增目录唯一性、路径校验、旧目录识别及侧栏分组测试。
- x86 模拟器完整 UI / 存储回归 28 项通过。无项目会话工作流使用实际 ViewModel、HTTP client 与 Android 私有文件目录，loopback 模拟服务验证未配置时引导设置、创建失败后重试复用目录、新会话分配独立目录、修改配置后恢复旧会话、项目会话及重建 ViewModel。
- 已检查 400dp 浅色布局，并在 320dp 深色模式复测 2 项设置/目录交互。侧栏、设置入口与目录弹窗截图见 `docs/screenshots/projectless-drawer.png`、`projectless-directory.png` 和 `projectless-*-dark-narrow.png`。本轮未在手机上覆盖安装，真实 CLI / 模型服务的新增目录流程尚未实测。

## 0.6.0 验证记录（2026-12-06）

- 完整 ARM64 debug APK 构建通过，lint 0 errors / 18 warnings。包内运行环境 SHA-256、四项运行时 native 文件及 ARM64 ELF 校验通过；预览 Activity 未进入完整包。
- JVM 单元测试 27 项、Node 桥接测试 13 项通过。
- x86 模拟器 24 项 UI / 存储测试通过：消息渲染、模型选择、供应商新增/编辑/切换/确认删除、同地址不同配置密钥与偏好隔离、旧版配置迁移、会话选择与配置 revision 绑定，以及收紧后的页面导航与设置入口。
- 布局按 400dp 和 320dp 宽度检查，深浅色均保留可读字号。设置页主要入口在窄屏仍可见；最后调整后的导航与 7 项消息交互测试复测通过。截图使用固定示例数据，见 `docs/screenshots/compact-workspace.png`、`compact-settings.png`、`provider-manager.png` 和对应 `-dark` / `-narrow` 文件。
- 固定 Codex 0.173.0 的 x86_64 容器内，2 项 CLI 集成测试通过，涵盖 8 轮模型/档位切换、真实 Responses 请求字段和启动 stdin 配置注入。只访问容器内模拟服务。
- 本轮用户手机未连接 ADB，0.6.0 真机及真实第三方服务未实测；既有完整运行时回归问题见下方记录。当前包保留原有运行时，供覆盖升级。

## 既有验证记录（2026-12-05）

- Android debug APK 构建通过；lint 0 errors / 15 warnings。提示包括依赖更新、ARM64-only 和 KTX 用法。
- JVM 单元测试 25 项通过：消息与执行事件、历史/diff、Markdown 围栏与完整内容保留、项目目录边界、第三方地址及密钥保留校验、模型能力解析、档位回退、逐轮请求参数。
- Android 模拟器 7 项渲染交互测试通过：代码完整复制/展开/高亮/横滚、工具详情、退出状态、文件引用、流式阅读位置。模拟器按真机 1200×2670 / 480dpi 检查深浅色；用户手机已检查最新行内执行列表及终端展开的截图。
- Node 测试 13 项通过：鉴权、握手、流式消息、审批、事件缺口、退出、超时、第三方 CLI 参数与凭据隔离、模型目录读取、拒绝携带密钥重定向与错误响应脱敏。
- 新增模拟器测试 2 项通过：API 表单输入/校验/显隐/保存；Android Keystore 加密、重新读取、留空保留、地址变更校验、官方切换及清除。
- 0.5.0 新增模型选择交互与存储测试 4 项通过：切换模型/档位、手填 ID、执行中禁用、按服务和模型记忆选择，以及界面截图；截图见 `docs/screenshots/model-controls.png` 和 `model-picker.png`。
- 同版本 Codex 0.173.0 的 x86_64 运行时镜像中，2 项 CLI 集成测试通过：同一会话连续 8 轮切换模型及思考档位、实际 Responses 请求核对和 Ultra 预设保留；启动管道注入配置、读取与退出。容器使用 `--network none`，仅 loopback 模拟接口，没有使用真实密钥或外部模型。
- 在用户手机上已分别验证内置 Codex/Node/Git/Python 命令、文件写入、Codex 握手、配置读取、会话创建，以及前台服务的启动/停止/再次启动。
- 后续完整真机回归出现 `Process crashed`，尚未定位；此前新增的独立 bridge 退出检查曾超时，已增加退出宽限期与强制结束处理，但完整回归还未确认通过。
- 真机渲染检查通过独立预览包执行，使用固定示例消息，和完整内置环境回归分开。图片记录在 `docs/screenshots/`。
- 0.5.0 验证时真机未连接 ADB，第三方 API 和模型切换尚未在用户手机实测。真实账户登录、外部模型任务与长时间锁屏执行仍待验证；完整运行时的既有真机回归问题仍保留在上文。

指定设备执行 instrumentation（会打开本 App 并启停其服务）：

```powershell
./gradlew.bat :app:assembleDebugAndroidTest
adb -s SERIAL install -r app/build/outputs/apk/debug/app-debug.apk
adb -s SERIAL install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s SERIAL shell am start -n dev.codex.android/.MainActivity
adb -s SERIAL shell am instrument -w dev.codex.android.test/androidx.test.runner.AndroidJUnitRunner
```

## 开源组件

来源、版本、native 包装修改与许可文本见 [runtime/THIRD_PARTY.md](runtime/THIRD_PARTY.md) 和 `runtime/licenses/`。Lucide 使用固定版本 SVG 转换成 Android vector drawable，不额外加载字体或在线图标。
