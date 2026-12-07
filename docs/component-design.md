# 组件设计

界面参考 [Luma](https://github.com/modao7067/luma) 的原生 Compose 组件设计：连续圆角轮廓、低饱和表面层次、胶囊控件和清晰的文字层级。保留 CrabCodex 的紧凑密度与导航、供应商、模型、搜索和执行流程。

## 接入方式与范围

参考基线固定为 Luma [`a33f02d44cddef38269159375f981522cf0eceb3`](https://github.com/modao7067/luma/tree/a33f02d44cddef38269159375f981522cf0eceb3)，2026-12-07 核对下列六个组件文件与本地参考一致。Luma 的 UI 在应用模块内，由 Compose / Material 3、局部提取的 Miuix 形状与动效、参考 prism_ui 的玻璃效果共同组成；当前接入采用本项目的共享 Compose 封装，不增加 Luma 或整套 Miuix 的 Gradle 依赖。

```text
CodexTheme → AppTypography / AppShapes / AppLayout
           → FloatingSurface / CompactPill / AppIconButton
           → AppBottomSheet / AppMenuAnchor + AppDropdownMenu + AppMenuItem
           → 设置、账户、输入区、项目菜单、终端、工具标签栏
业务页面 → 原有 ViewModel 回调 → CLI / ProviderStore / 运行时
```

展示组件只接收状态和回调；供应商激活、权限保存、项目授权、终端进程仍由原有业务层负责。背景采样由最近一层 `AppBackdropHost` 提供，主窗口与底部弹层各自提供采样源。

| Luma 参考 | 本项目接口 | 已接入入口与适配 |
| --- | --- | --- |
| `LumaCardShape` | `ContinuousRoundedShape`、`AppLayout` | 设置分组、消息气泡、模型列表、输入框；用本地三次贝塞尔近似连续圆角，支持分组首尾和 RTL |
| `SessionTypography` | `AppTypography`、`ChatText`、`CodexTheme` | 设置与聊天统一层级；正文保持本项目的 15sp，系统无衬线正文、代码等宽字体、保留字体缩放 |
| `CompactComposer` | `FloatingSurface`、`CompactPill`、`AppIconButton` | 会话顶栏、输入区、模型/思考切换、发送；聚合相关操作，保留 48dp 主要触控区 |
| `PreferenceRows` | `SettingsGroup`、`SettingsCard`、`SettingsEntryRow`、`ApprovalModeSetting` | 分组标题在卡片外；账户与模型、项目、搜索；运行权限在原行弹出选择 |
| `MorphMenu` | `AppMenuAnchor`、`AppDropdownMenu`、`AppBackdropHost` | 六类入口：运行权限、思考等级、供应商、添加项目、终端更多、新建标签；统一定位和展开/关闭动效 |
| `ActionMenuItem` | `AppMenuItem`、`AppMenuDivider` | 图标底座、选中勾、详情、快捷键、分组与禁用状态；选中语义与显示状态一致 |
| Luma 弹层的表面层次 | `AppBottomSheet` | 模型选择、模型配置、模型目录、上下文详情共用标题/拖动柄/操作栏 |

这轮交付覆盖上述封装和入口。液态玻璃折射、按钮液滴融合、拖拽滑选留在后续迭代；当前菜单采用模糊背景与柔和表面。运行时、CLI 协议和终端内核继续沿用现有实现。

## 视觉 token

| 角色 | 浅色 | 深色 |
| --- | --- | --- |
| 页面 `background` | `#F5F5F7` | `#141416` |
| 分组 `surfaceContainer` | `#FFFFFF` | `#252528` |
| 悬浮/菜单 `surfaceContainerLow` | `#FCFCFD` | `#202023` |
| 正文 `onSurface` | `#262628` | `#E8E8EB` |
| 辅助文字 `onSurfaceVariant` | `#707078` | `#A8A8B0` |
| 选中底色 `secondaryContainer` | `#E7E7EC` | `#36363C` |

颜色取自 `CodexTheme` 的语义角色，菜单和控件不自行设置另一套业务配色。主要层级通过表面明度、字重和留白表达；高光只用于悬浮表面边缘。

## 共享组件

`DesignSystem.kt` 集中定义排版、主题形状、悬浮表面、胶囊控件和底部弹层。`AppMenu.kt` 定义共享弹出菜单，`AppBackdrop.kt` 提供菜单打开期间的背景采样。`Layout.kt` 定义间距和各组件使用的形状。

- 页面边距 12dp，组内间距 3–6dp；正文 15sp / 22sp，辅助正文 14sp / 20sp，按钮 13sp / 18sp，代码 13sp / 19sp。保留系统字体缩放。
- 卡片使用 22dp 连续圆角近似曲线；供应商和搜索列表按首尾裁剪为完整分组，标题位于卡片外。浅色使用淡灰页面和白色卡片，深色使用深灰页面和逐层提亮的表面。
- 聊天顶部栏和输入区使用 26dp 连续圆角、0.5dp 渐变边缘和 3dp 阴影。模型与思考入口为胶囊，外层至少 48dp 高并整体可点击；按压缩至 95%，标签宽度、表面颜色和箭头转向均有过渡。顶部和发送图标使用 48dp 触控区、36dp 内部圆形表面和弹性按压反馈。动画遵循系统时长设置。
- 消息气泡使用 20dp 连续圆角和成对的容器／文字颜色，回复和工具记录保持行内排版。
- 模型选择、模型配置、模型目录和上下文详情共用 `AppBottomSheet`，统一顶部 30dp 圆角、遮罩和系统栏明暗。顶部使用单行 48dp 栏：标题靠左、拖动条居中、刷新或重置靠右；两侧等宽，保留拖动关闭和读屏关闭操作，内容区省去重复标题。模型选择不展示常驻说明小字。思考等级和模态为胶囊选项。
- 思考等级、供应商、项目添加、终端更多和新建标签共用 `AppDropdownMenu` / `AppMenuItem`：28dp 连续圆角、0.5dp 渐变边缘、柔和投影、6dp 内边距、至少 48dp 行高和 14sp 正文。图标使用 32dp 圆形底座，选中行带 22dp 圆角底色和勾选。终端操作以细线分组，长菜单限高滚动。菜单根据触发器位置向上或向下展开，宽高从触发器比例弹性过渡，文字延后显现，关闭时收拢淡出。点击外部和返回均关闭，退出期间停用菜单项并释放弹窗焦点。项目菜单关闭后，文件夹选择器和权限回调仍保留在父级组件中。
- 设置行至少 48dp 高。运行权限直接在设置首页弹出菜单，提供每次询问、自动审查、完全访问，当前模式带选中底色和勾选；选择后保存并收起，不进入二级页。上下文圆环提供读屏描述，位于发送按钮左侧。
- 所有弹出菜单通过 `AppMenuAnchor` 记录实际触点，横向以触点为中心展开；接近左右边缘时保留 12dp 安全边距，纵向根据触发器上下可用空间避让。展开动画同步以触点为原点。键盘或读屏打开时使用触发器中心，菜单退出后清除触点；取消或滚动手势不遗留待用触点。

Android 12 及以上的菜单打开时使用 Compose GraphicsLayer 单次采样，按 1/4 宽高生成模糊层，再放大到原尺寸，视觉模糊半径为 14dp；底部弹层为二级菜单提供独立采样源。菜单动效期间复用采样，日常输入没有持续背景捕获；旧版本 Android 使用实色表面。当前实现参考 Luma 的视觉与交互，不包含其液态玻璃折射着色器、按钮液滴融合或拖拽滑选系统。

## 菜单接入契约

每个触发器和对应菜单放在同一个 `AppMenuAnchor` 中，容器尺寸与触发器一致。触发器的 `onClick` 先调用 `captureAnchor()`，再更新 `expanded`：触摸点击冻结本次触点，语义或键盘点击使用中心。菜单与触发器共用状态，业务回调负责执行选中的动作。

```kotlin
var expanded by remember { mutableStateOf(false) }
AppMenuAnchor(Modifier.fillMaxWidth()) { captureAnchor ->
    SettingsEntryRow(icon, title, value, enabled = enabled,
        onClick = { captureAnchor(); expanded = true })
    AppDropdownMenu(expanded, onDismissRequest = { expanded = false }) {
        AppMenuItem("选项", selected = selected, enabled = enabled,
            onClick = { expanded = false; onSelect() })
    }
}
```

- **横向定位**：`触发器左边 + 触发器宽度 × 触点比例 − 菜单宽度 / 2`，再限制到窗口左右各 12dp 的范围。RTL 使用实际触点坐标；无触点时比例为 0.5。
- **纵向定位**：优先放在触发器下方、间隔 6dp；下方不足且上方空间更大时向上展开，最终限制在系统栏内的可用区域。
- **尺寸**：常规宽度为 216–320dp，最大宽度同时受 `窗口宽度 − 24dp` 约束，业务传入的常规宽度约束仍受外层上限限制。高度至多 420dp，并按窗口高度扣除系统栏与边距；更多项目通过内部滚动访问。
- **手势**：锚点只观察事件；点击、滚动与无障碍动作仍由原生 Compose 控件处理。活动手势结束时清除待用坐标，已打开菜单的动画使用冻结坐标。
- **生命周期**：点击外部、返回、选择后关闭。关闭动画期间内容退出无障碍树、停用菜单项，动画结束后移除 Popup 和背景采样读者。系统文件夹选择器放在父级，菜单销毁后仍可接收选择结果。
- **状态**：业务层传入 `enabled` / `selected`，当前权限和供应商只有一项选中。页面导航失活、执行中和连接中的禁用条件继续由对应入口管理。

新增菜单沿用这个契约；新增表单沿用 `AppLayout.inputShape`，新增底部弹层沿用 `AppBottomSheet`，主题适配使用 `MaterialTheme.colorScheme`。

## 验收与复测

| 检查项 | 验证位置 |
| --- | --- |
| 左右点击、12dp 边距、语义居中、取消手势、权限保存及重建 | `ApprovalModeSettingsTest` |
| 长菜单窄屏限宽、底部触发向上展开、滚动到最后一项、RTL 实际触点 | `AppMenuLayoutTest` |
| 思考切换、禁用、外部点击关闭、模型弹层 | `ModelControlsTest` |
| 供应商二级菜单、只浏览不激活、选模型后切换 | `ProviderComposerTest` |
| 终端更多、新建标签、返回及输入状态 | `TerminalPanelTest` |
| 添加项目关闭菜单后保留系统选择器回调 | `SharedFolderPickerTest.projectMenuKeepsSystemPickerCallbackAfterDismissal` |

设备复测使用独立 `-PuiPreview=true` 包，在浅色常规宽度和 320dp 深色窗口运行；预览仅使用示例数据。完整包执行 `:app:assembleDebug :app:testDebugUnitTest :app:lintDebug`。本轮实际结果记录在下方，旧截图仅表示对应历史验证时的界面。

### 2026-12-07 接续验证

- 浅色 411dp：13 项界面用例通过；系统文件夹选择器用例首次因测试权限前置条件跳过，临时授予预览包文件访问权限后单独通过，共验证 14 项。
- 深色 320dp：同一组 14 项界面用例全部通过，包含系统文件夹选择器。验证后恢复模拟器原始密度、浅色模式与预览包原始权限模式。
- ARM64 debug 构建、内置运行环境校验、60 项 JVM 测试通过；lint 0 errors / 38 warnings。APK 签名验证通过，23 项运行时资源与源码一致，未打包预览 Activity。
- x86_64 模拟器包独立构建并覆盖安装成功，主 Activity 冷启动成功。本轮没有安装到 ARM64 真机；Android 12 以下的实色回退和真实读屏操作未做设备验证，语义点击通过 Compose 测试验证。
- 本轮构建和设备日志生成于 `.local/luma-integration-{build,light-tests,picker-tests,dark-narrow-tests,emulator-build}.log`，属于可清理的本地构建产物；验证结论和设计截图保存在本仓库。

| 点击设置行左侧 · 浅色 | 点击设置行右侧 · 浅色 | 点击设置行右侧 · 深色 320dp |
| --- | --- | --- |
| ![左侧触点](screenshots/luma-anchor-left-light.png) | ![右侧触点](screenshots/luma-anchor-right-light.png) | ![深色窄屏](screenshots/luma-anchor-right-dark-narrow.png) |

供应商二级菜单：[浅色](screenshots/luma-anchor-provider-light.png)、[深色窄屏](screenshots/luma-anchor-provider-dark-narrow.png)。

## 参考实现

- [LumaCardShape.kt](https://github.com/modao7067/luma/blob/a33f02d44cddef38269159375f981522cf0eceb3/apps/gui/app/src/main/java/io/github/modao7067/luma/gui/ui/LumaCardShape.kt)：圆角轮廓。
- [CompactComposer.kt](https://github.com/modao7067/luma/blob/a33f02d44cddef38269159375f981522cf0eceb3/apps/gui/app/src/main/java/io/github/modao7067/luma/gui/ui/CompactComposer.kt)：紧凑输入区与胶囊控件。
- [SessionTypography.kt](https://github.com/modao7067/luma/blob/a33f02d44cddef38269159375f981522cf0eceb3/apps/gui/app/src/main/java/io/github/modao7067/luma/gui/ui/SessionTypography.kt)：文字层级。
- [PreferenceRows.kt](https://github.com/modao7067/luma/blob/a33f02d44cddef38269159375f981522cf0eceb3/apps/gui/app/src/main/java/io/github/modao7067/luma/gui/ui/PreferenceRows.kt)：选项表面和选择状态。
- [MorphMenu.kt](https://github.com/modao7067/luma/blob/a33f02d44cddef38269159375f981522cf0eceb3/apps/gui/app/src/main/java/io/github/modao7067/luma/gui/ui/MorphMenu.kt)：触发器与浮层之间的展开关系。
- [ActionMenuItem.kt](https://github.com/modao7067/luma/blob/a33f02d44cddef38269159375f981522cf0eceb3/apps/gui/app/src/main/java/io/github/modao7067/luma/gui/ui/ActionMenuItem.kt)：图标底座、文字和选中态层级。

截图位于 `docs/screenshots/luma-components-*.png`，使用独立预览包和示例数据生成。
