# 消息与执行记录渲染

用户在这里阅读 Codex 的回复，同时跟踪它在本机项目中做了什么。所有组件均为原生 Compose，使用 Lucide 图标与中性灰的系统深浅色主题。依照用户提供的 Codex 桌面截图，思考、工具、命令与文件使用单行灰色小字加小图标；不设外层卡片、不分组、不显示头像行。只有展开的终端输出、代码与 diff 有底色。没有额外 WebView，也不执行 Markdown 中的 HTML 或脚本。

## 组件

| 内容 | 呈现与操作 |
| --- | --- |
| 用户消息 | 右侧气泡，保留原文，可选中 |
| AI 回复 | 标题、段落、强调、列表、任务列表、引用、链接、表格、行内代码（灰底 chip）；无头像与名称行，回复结束后右下角出现复制按钮 |
| 代码 | 语言标签、语法高亮、横向滚动、复制；超过 60 行可展开；保留原始缩进和未闭合围栏末字符 |
| 思考 | 单行「思考了」，点开显示 CLI 提供的摘要/公开 reasoning 事件，按索引拼接段落；不生成替代内容 |
| 计划 | 单行「更新了计划」，点开显示待完成、进行中、已完成步骤，按 turn 更新原有条目 |
| 工具 | 单行「调用了工具 + 名称」，点开显示参数、进度、文本结果、结构化结果、错误与耗时；搜索与子代理各有动词 |
| 终端 | 单行命令点开 Shell 区，合并工作目录、完整命令、实时输出、stdin 记录、退出码和耗时；去除 ANSI 控制序列；输出区限高并滚动 |
| 文件 | 单行「已创建/编辑了/删除了/重命名了 + 文件名 + 增删行数」，点开显示完整路径与 diff；红删绿增、蓝色 hunk；复制 diff，超过 80 行可展开 |
| 用时 | 每个 turn 结束后追加一行「用时 mm 分 ss 秒」，来自本地计时 |

执行项按 CLI 顺序逐条出现，不再合并成卡片或「N 项操作」分组。运行中的终端默认展开，完成后收起；用户手动选择优先，失败保留详情。长内容折叠只影响展示，复制包含完整内容。回复不再使用原先的 200,000 字符尾部截断。正文 15sp/22sp，活动行 13sp/18sp，代码 13sp/19sp；时间线项间距 6dp，活动行间距 1dp，上下内边距 8dp。

全应用留白同步收紧：页面外边距 12dp，顶栏 52dp，可点击行最小 44dp，输入控件圆角 14dp。数值集中在 `AppLayout`，改一处即可全局生效。

## 性能指标

性能指标统一在发送按钮左侧的上下文占用圆环内查看，点击打开「上下文使用情况」底部 sheet；输入框外侧不再显示指标文本。数据来自本地计时与 `thread/tokenUsage/updated`：

- 上方显示上下文已用/总量及窗口占用率。下方使用一条彩色分段条展示已用上下文构成：蓝色为系统、橙色为工具、绿色为消息；条下的三列图例显示对应色点、名称、占已用内容的百分比与 token 数。比例保留一位小数，非零且低于 0.1% 显示 `<0.1%`；没有内容时保留空轨道和 0%。CLI 只返回总量，工具取自 `/tools` 返回的原生工具规格字节数，消息按当前会话条目字符数估算，系统为剩余量。该拆分为估算，界面仅显示数据。
- 本对话累计输入、累计输出、缓存命中率，以及当前轮的输出速度与首字延迟。

详情可滚动，任务运行时输出速度每 500ms 刷新；关闭详情后停止界面计时刷新，指标采集继续随任务事件更新。

输出 token 在 CLI 返回用量前按流式字符数（每 4 字符 1 token）估算，返回后以用量为准；首字延迟取 turn 开始到第一个 item 事件的时间差。

## 接入协议

`Protocol.event` 处理 item started/completed、agent/plan/command delta、reasoning summaryTextDelta/summaryPartAdded/textDelta、MCP progress、fileChange patchUpdated/outputDelta、terminalInteraction 和 turn plan updated。完成快照替换增量，避免重复；补丁应用日志与 diff 分开保存。历史通过相同 `Protocol.item` 解码已有字段。

参考项目内从 Codex CLI 0.173.0 导出的协议类型，以及 [Codex app-server 文档](https://developers.openai.com/codex/app-server)。思考信息取决于模型和服务端实际返回；实时进度日志、stdin 记录、turn plan 的历史可恢复范围受 CLI 持久化字段限制。

## 选型与边界

- [multiplatform-markdown-renderer](https://github.com/mikepenz/multiplatform-markdown-renderer)：原生 Compose，可替换 AST 节点组件，适合自定义代码/表格与应用主题。当前固定 0.41.0，与项目 Kotlin 2.3.21 配套。
- [Highlights](https://github.com/SnipMeDev/Highlights)：Kotlin 语法高亮，后台线程处理。未知语言或超过 80,000 字符的代码以纯文本显示，内容保留。
- 参考过 [compose-markdown](https://github.com/jeziellago/compose-markdown) 与 [Markwon](https://noties.io/Markwon/docs/v4/ext-tables/) 的 TextView/Spannable 路线；本项目保留 Compose 原生布局。
- 流式处理：50ms 合并快照、后台解析、retainState 保持上次渲染，手动翻阅时停止跟随。当前仍解析完整快照；新版库的增量尾部解析 API 尚未接入，超长文本性能仍需真实任务验证。
- 网页链接打开浏览器；文件引用弹出路径并可复制，文件查看器尚未接通。数学公式、Mermaid、图片/音视频渲染、交互终端及 MCP App UI 暂未接入；工具媒体结果显示类型占位。

## 可重复验证

`src/uiPreview` 与 `src/uiPreviewTest` 仅在 `-PuiPreview=true` 编译。预览包名 `dev.codex.android.preview`，不含运行环境，不发起模型任务。正常构建不包含预览 Activity。

```powershell
./gradlew.bat -PuiPreview=true :app:assembleDebug :app:assembleDebugAndroidTest
adb -s SERIAL install -r app/build/outputs/apk/debug/app-debug.apk
adb -s SERIAL install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s SERIAL shell am instrument -w -e class dev.codex.android.MessageRenderingTest dev.codex.android.preview.test/androidx.test.runner.AndroidJUnitRunner
adb -s SERIAL shell am start -n dev.codex.android.preview/dev.codex.android.RenderPreviewActivity --es scene activity
```

场景还包括 `markdown`、`code`、`diff`、`tools`、`incomplete`、`long`、`stream`、`compact`。`dev.codex.android.ContextUsageTest` 覆盖底部指标行移除、圆环入口与包含全部指标的上下文 sheet。交付前需不带 `uiPreview` 重新构建完整 APK，并核验包名和内置 bundle。
