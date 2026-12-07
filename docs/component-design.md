# 组件设计

界面参考 [Luma](https://github.com/modao7067/luma) 的原生 Compose 组件设计：连续圆角轮廓、低饱和表面层次、胶囊控件和清晰的文字层级。保留 codex-android 的紧凑密度与导航、供应商、模型、搜索和执行流程。

## 共享组件

`DesignSystem.kt` 集中定义排版、主题形状、悬浮表面、胶囊控件和底部弹层。`AppMenu.kt` 定义共享弹出菜单，`AppBackdrop.kt` 提供菜单打开期间的背景采样。`Layout.kt` 定义间距和各组件使用的形状。

- 页面边距 12dp，组内间距 3–6dp；正文 15sp / 22sp，辅助正文 14sp / 20sp，按钮 13sp / 18sp，代码 13sp / 19sp。保留系统字体缩放。
- 卡片使用 22dp 连续圆角近似曲线；供应商和搜索列表按首尾裁剪为完整分组，标题位于卡片外。浅色使用淡灰页面和白色卡片，深色使用深灰页面和逐层提亮的表面。
- 聊天顶部栏和输入区使用 26dp 连续圆角、0.5dp 渐变边缘和 3dp 阴影。模型与思考入口为胶囊，外层至少 48dp 高并整体可点击；按压缩至 95%，标签宽度、表面颜色和箭头转向均有过渡。顶部和发送图标使用 48dp 触控区、36dp 内部圆形表面和弹性按压反馈。动画遵循系统时长设置。
- 消息气泡使用 20dp 连续圆角和成对的容器／文字颜色，回复和工具记录保持行内排版。
- 模型选择、模型配置、模型目录和上下文详情共用 `AppBottomSheet`，统一顶部 30dp 圆角、遮罩和系统栏明暗。顶部使用单行 48dp 栏：标题靠左、拖动条居中、刷新或重置靠右；两侧等宽，保留拖动关闭和读屏关闭操作，内容区省去重复标题。模型选择不展示常驻说明小字。思考等级和模态为胶囊选项。
- 思考等级、供应商、项目添加、终端更多和新建标签共用 `AppDropdownMenu` / `AppMenuItem`：28dp 连续圆角、0.5dp 渐变边缘、柔和投影、6dp 内边距、至少 48dp 行高和 14sp 正文。图标使用 32dp 圆形底座，选中行带 22dp 圆角底色和勾选。终端操作以细线分组，长菜单限高滚动。菜单根据触发器位置向上或向下展开，宽高从触发器比例弹性过渡，文字延后显现，关闭时收拢淡出。点击外部和返回均关闭，退出期间停用菜单项并释放弹窗焦点。项目菜单关闭后，文件夹选择器和权限回调仍保留在父级组件中。
- 设置行至少 48dp 高。运行权限直接在设置首页弹出菜单，提供每次询问、自动审查、完全访问，当前模式带选中底色和勾选；选择后保存并收起，不进入二级页。上下文圆环提供读屏描述，位于发送按钮左侧。

Android 12 及以上的菜单打开时使用 Compose GraphicsLayer 单次采样，按 1/4 宽高生成模糊层，再放大到原尺寸，视觉模糊半径为 14dp；底部弹层为二级菜单提供独立采样源。菜单动效期间复用采样，日常输入没有持续背景捕获；旧版本 Android 使用实色表面。当前实现参考 Luma 的视觉与交互，不包含其液态玻璃折射着色器、按钮液滴融合或拖拽滑选系统。

## 参考实现

- [LumaCardShape.kt](https://github.com/modao7067/luma/blob/main/apps/gui/app/src/main/java/io/github/modao7067/luma/gui/ui/LumaCardShape.kt)：圆角轮廓。
- [CompactComposer.kt](https://github.com/modao7067/luma/blob/main/apps/gui/app/src/main/java/io/github/modao7067/luma/gui/ui/CompactComposer.kt)：紧凑输入区与胶囊控件。
- [SessionTypography.kt](https://github.com/modao7067/luma/blob/main/apps/gui/app/src/main/java/io/github/modao7067/luma/gui/ui/SessionTypography.kt)：文字层级。
- [PreferenceRows.kt](https://github.com/modao7067/luma/blob/main/apps/gui/app/src/main/java/io/github/modao7067/luma/gui/ui/PreferenceRows.kt)：选项表面和选择状态。
- [MorphMenu.kt](https://github.com/modao7067/luma/blob/main/apps/gui/app/src/main/java/io/github/modao7067/luma/gui/ui/MorphMenu.kt)：触发器与浮层之间的展开关系。
- [ActionMenuItem.kt](https://github.com/modao7067/luma/blob/main/apps/gui/app/src/main/java/io/github/modao7067/luma/gui/ui/ActionMenuItem.kt)：图标底座、文字和选中态层级。

截图位于 `docs/screenshots/luma-components-*.png`，使用独立预览包和示例数据生成。
