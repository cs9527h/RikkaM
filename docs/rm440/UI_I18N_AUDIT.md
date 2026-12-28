# RM 4.4.0 P0 — UI、国际化及移动端体验审计与修复报告

- 分支：`work/rm-4.4.0-ui`（基于 `feat/rm-4.4.0-final` @ `35e626a1b`）
- 范围：`app/src/main/java/me/rerere/rikkahub/ui/**` 及相关资源；九语言 `values / values-zh / values-zh-rTW / values-ar / values-de / values-ja / values-ko-rKR / values-ru / values-th`
- 方法：源码级静态审查（Grep/Read 逐页核对真实生产代码）+ 既有源码契约守卫 + 本轮新增守卫；**未执行 `./gradlew` 全量构建**（3GB 内存会 OOM，编译以 CI 为准），未做真机走查。
- 约束：不改动消息渲染、工具 UI、设置偏好、助手本地工具、RM4 数据层等并行工作包文件；不改版本号、`updates.json`、`docs/releases`、`RM_RESUME`；保留已有用户自定义选项；不改动设计风格。

## 1. 本轮已完成的修复

| 编号 | 位置 | 证据 | 问题 | 修复 | 提交 |
|---|---|---|---|---|---|
| F-01 | `ui/components/file/ManagedFilePreviewDialog.kt` | 对话框标题/关闭/导出/截断说明/打开失败/空文件/音频/视频/其他格式/图片解码失败等槽位原本内嵌中文文案 | 非中文系统下预览空态、错误态、导航按钮读到硬编码中文；未走九语言资源 | 全部改 `stringResource` / `context.getString`，补 26 个 `file_preview_*` 资源键，9 语言补齐真实翻译 | `34f9bc5ae` |
| F-02 | `ui/components/file/ManagedFilePreviewPdf.kt` | 页签 `contentDescription`、上一页/下一页、读取中、页数不可用、PDF 失败兜底均为硬编码中文 | 同上；读屏标签与错误提示未本地化 | 同上，迁入 `file_preview_*` 资源 | `34f9bc5ae` |
| F-03 | `scripts/test_rm440_ui_contracts.py` | 新增 U001/U002/U003 源码契约守卫 | 防止预览组件再次出现未入资源的中文、缺语言、占位符不一致 | 新增 unittest 守卫 | `adabfd1ab` |

### 1.1 修复说明与边界

- 新增资源键前缀 `file_preview_*`，落在各语言 `file_manager_strings.xml`；**未修改任何既有资源键**。
- 占位符：`file_preview_truncated_document / truncated_text / pdf_page` 使用 `%1$d`；`file_preview_open_failed / pdf_failed` 使用 `%1$s`；各语言类型与基准 `values` 一致（U003 守卫断言）。
- 保留为非界面槽位、未迁移的内容：
  - `ManagedFilePreviewDialog.kt` 取消异常消息 `预览解析被取消，可导出原文件。`；
  - `ManagedFilePreviewPdf.kt` 内部 `IOException`/`require` 消息 `PDF 没有可预览的页面`、`PDF 页面尺寸无效`。
  这些属于内部异常/校验消息，不直接渲染为界面文本，按既有守卫惯例（异常消息不计入 i18n 槽位）保留。
- 遗留：Markdown 图片占位标签 `"[图片] ${image.alt}"` 位于顶层 `private val managedPreviewMarkdownComponents`（非 Composable 容器），无法直接调用 `stringResource`；要本地化需把组件容器改为 Composable 工厂，属结构性调整，登记为 P2（见 D-12）。

## 2. 页面 × 维度审查矩阵

状态口径：✅ 静态核对未见明显缺陷；🔧 本轮已修；⚠️ 存在存量问题，登记待对应工作包处理；⛔ 禁区/只读，未改动。
维度缩写：截断/溢出=文本溢出；标题卡片=重复标题/无意义卡片/入口过多；键盘=键盘遮挡；滚动=跳动/键丢失；系统栏=状态栏/导航栏适配；深色=深色对比；自适应=窄屏/平板/横屏；200%=大字截断；a11y=语义/触控；i18n=九语言/RTL/硬编码中文。

| 页面/区域 | 截断溢出 | 标题卡片 | 键盘 | 滚动 | 系统栏 | 深色 | 自适应 | 200% | a11y | i18n | 结论 |
|---|---|---|---|---|---|---|---|---|---|---|---|
| 首页/会话列表 `pages/chat/ChatList.kt`、`ConversationList.kt` | ✅ | ✅ | — | ✅ 有 key | ✅ | ✅ | ✅ | ✅ | ✅ 行标签入语义 | ✅ 既有 I18n 守卫覆盖 | 已核 |
| 聊天抽屉 `pages/chat/ChatDrawer.kt` | ✅ | ✅ | — | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ 菜单图标 `null` 描述由行标签承担 | ✅ | 已核 |
| 聊天主界面 `pages/chat/ChatPage.kt` | ✅ | ✅ | ✅ 输入区 `imePadding`/`safeDrawing` | ✅ | ✅ | ✅ | ✅ `ChatAdaptivePolicy/Scaffold` | ✅ | ✅ | ⚠️ 发送前未选模型 toast 仍硬编码（D-01） | 主体已核，1 处 toast 待迁移 |
| 输入框/附件 `components/ai/ChatInput.kt`、`AttachmentChips.kt`、`FilesPicker.kt` | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ | ⚠️ 粘贴失败 toast 2 处硬编码（D-02） | 边缘错误态待迁移 |
| 助手管理 `pages/assistant/AssistantPage.kt` | ✅ | ✅ | — | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ | 已核 |
| 助手详情 `pages/assistant/detail/**` | ⚠️ | ⚠️ | ⚠️ | ✅ | ✅ | ✅ | ⚠️ | ⚠️ | ⚠️ | ⛔ 含禁区 `AssistantLocalToolPage.kt`；其余 202 处中文集中在详情/记忆标签（D-03） | 未改，登记 |
| 设置首页 `pages/setting/SettingPage.kt` | ✅ | ✅ | — | ✅ key 齐全 | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ | 已核 |
| 设置子页 `pages/setting/**`（偏好/Provider/TTS/ASR/媒体生成等） | ⚠️ | ⚠️ | ⚠️ | ✅ | ✅ | ✅ | ⚠️ | ⚠️ | ⚠️ | ⛔ 含禁区 `SettingPreferencesUIPage.kt`；Provider 配置类 105+121 处中文（D-04） | 未改，登记 |
| 插件/技能 `pages/extensions/**`、`skills/**` | ✅ | ✅ | ⚠️ | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ 主列表已资源化；技能详情少量中文（D-05） | 已核，少量待迁移 |
| 工作区 `pages/extensions/workspace/**` | ⚠️ | ⚠️ | ⚠️ | ⚠️ | ✅ | ✅ | ⚠️ | ⚠️ | ⚠️ | ⚠️ 200 处中文集中在 SSH/终端/文件历史（D-06） | 未改，登记 |
| 记忆管理 `pages/memory/**` | ⚠️ | ⚠️ | ⚠️ | ✅ | ✅ | ✅ | ⚠️ | ⚠️ | ⚠️ | ⚠️ 140 处中文（D-07） | 未改，登记 |
| 文件管理 `pages/setting/SettingFilesPage.kt`、`SettingFilesContent.kt` | ✅ | ✅ | ⚠️ | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ 既有 `file_manager_*` 资源 | 已核 |
| 备份同步 `pages/backup/**` | ✅ | ✅ | — | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ 既有 I18n 守卫覆盖 | 已核 |
| 图片/文档预览 `components/file/**` | 🔧 | ✅ | — | ✅ 文本块 index key | ✅ `safeDrawing` | ✅ | ✅ 权重自适应 | ✅ 无固定高度截断 | 🔧 图标/页签已补描述 | 🔧 本轮迁入资源 | 已修（F-01/F-02） |
| 富媒体组件 `components/richtext/**`、`components/genui/**` | ⛔ | ⛔ | — | ⛔ | — | ⛔ | ⛔ | ⛔ | ⛔ | ⛔ 只读审查，避免改并行工作包（D-08） | 未改 |
| 消息渲染 `components/message/**`、`message/tools/**` | ⛔ | ⛔ | — | ⛔ | — | ⛔ | ⛔ | ⛔ | ⛔ | ⛔ 禁区（含 `ChatMessage.kt`、`ToolUI.kt` 等） | 未改 |
| RM4 渲染/工具 `components/rm4/**`、`Rm4RichRenderer.kt` | ⛔ | ⛔ | — | ⛔ | — | ⛔ | ⛔ | ⛔ | ⛔ | ⛔ 禁区 | 未改 |
| 更新界面 `pages/setting/SettingAboutPage.kt` | ⚠️ | ⚠️ | — | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ | ⚠️ 下载进度/安装授权/更新弹窗约 40 处中文（D-09） | 未改，登记 |
| 安装器 `activity/UpdateInstallActivity.kt` | — | — | — | — | ✅ | ✅ | — | — | — | ⚠️ 3 处 toast 中文（D-10） | 未改，登记 |
| 对话导出 `pages/chat/ConversationExport.kt` | ✅ | ✅ | — | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ | 已核 |
| 搜索 `pages/search/SearchPage.kt` | ✅ | ✅ | ⚠️ | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ | ⚠️ 少量中文（D-11） | 已核，少量待迁移 |
| 浏览器/自动化 `pages/browser/**`、`automation/**` | ⚠️ | ⚠️ | ⚠️ | ⚠️ | ✅ | ⚠️ | ⚠️ | ⚠️ | ⚠️ | ⚠️ 268+83 处中文（D-13） | 未改，登记 |
| 反馈 `pages/feedback/**` | ⚠️ | ⚠️ | ⚠️ | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ | ⚠️ 6 处中文（D-14） | 未改，登记 |
| 媒体创作/文生图 `pages/mediacreation/**`、`imggen/**` | ⚠️ | ⚠️ | ⚠️ | ✅ | ✅ | ✅ | ⚠️ | ⚠️ | ✅ | ⚠️ 23+4 处中文（D-15） | 未改，登记 |
| 崩溃恢复 `activity/SafeModeActivity.kt` | — | ⚠️ | — | — | ✅ | ✅ | — | — | — | ⚠️ 约 17 处中文/英文混排（D-16） | 未改，登记 |

## 3. 存量问题登记（未在本轮修复）

下列条目有明确静态证据，但因属并行工作包范围、安装/更新流程敏感、或需结构性重构，本轮未改动；建议主控按归属分派。严重级别：P1 高频可见 / P2 边缘或低频 / P3 内部消息。

### D-01 聊天发送前未选模型 toast（P2，聊天包）
- 位置：`pages/chat/ChatPage.kt:461`，`toaster.show("请先选择模型", type = ToastType.Error)`。
- 证据：发送按钮点击且 `currentChatModel == null` 时弹出；非中文系统显示中文。
- 建议：新增/复用 `chat_page_select_model_first` 资源键（`VoiceMode.kt` 已有 `chat_page_voice_select_model` 可参照），九语言补齐。

### D-02 粘贴附件失败 toast（P2，聊天包）
- 位置：`components/ai/ChatInput.kt:583, 606`，`toaster.show("粘贴失败：${e.message.orEmpty()}", …)`；`:570` 为内部 `check` 消息（P3，保留）。
- 建议：失败前缀入资源，异常信息沿用 `e.message`。

### D-03 助手详情 / 记忆标签页（P1，助手+记忆包；含禁区）
- 位置：`pages/assistant/detail/**`（约 202 处中文，9 文件），其中 `AssistantLocalToolPage.kt` 属禁区未动。
- 证据：助手参数、记忆摘要、历史记忆标签等槽位硬编码中文。
- 建议：助手包按详情子页分批迁入资源；禁区文件由主控协调。

### D-04 设置 Provider / 语音配置类（P1，设置/Provider 包；含禁区）
- 位置：`pages/setting/components/**`（ProviderConfigure、ASR/TTS/MediaGenerationProviderConfigure、ModelPricingSettings 等），`pages/setting/**` 其余子页；`SettingPreferencesUIPage.kt` 属禁区未动。
- 证据：105+121 处中文，集中在 Provider 表单、配额选项、状态文案。
- 建议：Provider 包随表单改造批量资源化；注意 `Settings.kt/SettingsFields.kt/SettingsNormalization.kt` 不在本轮触碰范围。

### D-05 技能详情少量文案（P2，扩展包）
- 位置：`pages/extensions/skills/SkillDetailPage.kt` 等。
- 建议：详情空态/说明文案随技能包迁移。

### D-06 工作区 SSH/终端/文件历史（P1，工作区包）
- 位置：`pages/extensions/workspace/**`（200 处中文，21 文件），含 `WorkspaceDetailPage/ProjectTaskBoardPage/ProjectArtifactsPage/WorkspaceTerminalPage/WorkspaceFileHistoryDialog.kt` 等。
- 证据：SSH 编辑器、终端输出、任务看板、工件列表、文件历史对话框槽位硬编码中文；部分编辑器页面缺键盘 insets 复核。
- 建议：工作区包按子页迁移；终端类只读输出不强制本地化，命令/标签/对话框需入资源。

### D-07 记忆管理（P1，记忆包）
- 位置：`pages/memory/**`（140 处中文，6 文件，含 `MemoryCenterPage/MemoryReviewScreen`）。
- 证据：记忆摘要、复核状态、条目标签等槽位硬编码中文。
- 建议：记忆包批量资源化；与记忆后端改造解耦，仅迁界面文案。

### D-08 富媒体 / 生成式 UI（只读，富媒体包）
- 位置：`components/richtext/**`（35 处）、`components/genui/**`（13 处）。
- 证据：只读审查，按约束未改动；存在中文占位/标签。
- 建议：富媒体包按其渲染契约本地化。

### D-09 更新界面下载/安装弹窗（P1，发布/更新包）
- 位置：`pages/setting/SettingAboutPage.kt`，下载准备/进行/校验/就绪/失败状态、安装授权说明、更新日志/联系作者卡片、浏览器下载/重试/安装按钮等约 40 处中文（:291–299, :316–334, :364, :370, :380–411, :419, :424, :442–547）。
- 证据：更新流程界面在非中文系统显示中文；部分状态含版本号/字节数占位符。
- 建议：更新包随安装流程资源化；与版本号、`updates.json`、`docs/releases` 解耦。

### D-10 安装器 toast（P2，更新包）
- 位置：`activity/UpdateInstallActivity.kt:46, 67, 76`。
- 建议：toast 前缀入资源，异常信息沿用 `error.message`。

### D-11 搜索页少量文案（P3，搜索包）
- 位置：`pages/search/SearchPage.kt`。
- 建议：随搜索包迁移空态/说明。

### D-12 Markdown 图片占位标签（P2，组件包）
- 位置：`ManagedFilePreviewDialog.kt:377`，`Text("[图片] ${image.alt.orEmpty()}")`。
- 证据：顶层 `private val` 组件容器，非 Composable，不能直接取资源。
- 建议：把 `managedPreviewMarkdownComponents` 改为 Composable 工厂（在预览 Composable 内构建），标签入资源；本轮未做以避免结构重构。

### D-13 浏览器自动化（P1，浏览器/自动化包）
- 位置：`pages/browser/**`（268 处，13 文件）、`pages/automation/**`（83 处，2 文件）。
- 证据：自动化中心、浏览器面板、任务记录槽位硬编码中文；部分面板需复核键盘 insets 与触控区域。
- 建议：浏览器/自动化包按 RM3-076/077 生命周期与执行轨迹约束一并本地化。

### D-14 反馈中心（P3，反馈包）
- 位置：`pages/feedback/**`（6 处）。
- 建议：随反馈包迁移。

### D-15 媒体创作（P2，媒体创作包）
- 位置：`pages/mediacreation/**`（23 处）、`pages/imggen/**`（4 处）。
- 建议：随媒体创作包迁移空态/提示文案。

### D-16 崩溃恢复页（P3，框架包）
- 位置：`activity/SafeModeActivity.kt`（约 17 处，中英混排）。
- 证据：崩溃后引导、权限/重试对话框文案硬编码；仅在崩溃链路到达，低频。
- 建议：框架包迁移；不影响主链路。

### D-17 遥测状态硬编码绿色（P3，设置包）
- 位置：`pages/setting/SettingTelemetryStatsPage.kt:258`，运行状态色 `Color(0xFF2E7D32)`。
- 证据：非暂停态前景色硬编码绿色，未取 scheme 状态色；深色/浅色下对比未复核。
- 建议：设置包替换为语义化状态色（或 `materialScheme` 绿），与暂停态 `error` 对齐。

## 4. 其他维度复核结论（静态）

- **文本截断/溢出**：核心列表/设置/备份页标题使用 `maxLines` + `TextOverflow.Ellipsis`；预览正文在 `LazyColumn`/`verticalScroll` 内。存量标题多行规则由既有 `TitleWrapSourceGuardTest`、`AccessibilityPolicyTest` 约束。未见固定单行高度导致 200% 字号截断的核心页面。
- **重复标题 / 无意义卡片 / 入口过多**：`SettingPage`、`ExtensionsPage`、`BackupPage` 等卡片分组清晰；本轮未新增卡片或入口。助手详情/工作区/浏览器的卡片密度建议随对应包复核。
- **键盘遮挡（imePadding/insets）**：聊天输入框 `ChatInput.kt` 已带 `imePadding`/`safeDrawing`；预览对话框已 `safeDrawing`。表单/编辑器类二级页（Provider 配置、工作区编辑器、技能详情、反馈撰写、记忆编辑）是否需要 `imePadding` 需在真机/布局预览复核，静态 grep 存在误报（弹窗/可滚动容器自带 insets），本轮未批量补加以免与 Scaffold `innerPadding` 重复叠加。
- **滚动跳动（Lazy key）**：核心 `LazyColumn` 已带稳定 key；预览文本块为静态切片使用 index key，不随展示期变化。动态增删列表（工作区任务、浏览器任务、记忆条目）的 key 归属对应包复核。
- **状态栏/导航栏适配**：根 `RouteActivity` 使用 `enableEdgeToEdge`；页面经 Scaffold `innerPadding` 或 `safeDrawing` 处理。
- **深色模式对比**：核心页面颜色取自 `MaterialTheme.colorScheme`/`RmTheme`；未见在核心页面硬编码前景/背景。`SettingTelemetryStatsPage.kt` 状态绿 `Color(0xFF2E7D32)` 为状态色，建议后续替换为 scheme 状态色（P3，D-17，见下）。
- **窄屏/平板/横屏**：聊天有 `ChatAdaptivePolicy/ChatAdaptiveScaffold`；`PanelAdaptivePolicy` 约束面板宽度。工作区/浏览器/媒体创作的大屏双栏适配归属对应包。
- **200% 系统字号**：核心文案容器为流式/可滚动，无固定高度截断；二级表单的最小触控与换行需真机复核。
- **无障碍**：图标按钮在带文字标签的行内使用 `null` 描述（语义由标签承担），符合 `AccessibilityPolicy`；独立图标按钮均有 `contentDescription`（本轮预览关闭/导出/翻页已补资源化描述）。
- **RTL**：布局使用 `start/end` 与权重方向；未发现强制 `LTR` 排列。阿语长文本换行需真机复核。

## 5. 测试与守卫结果

环境：未运行 `./gradlew`（内存限制，编译以 CI 为准）；Kotlin 改动已做导入/括号配平/资源引用静态核对。

- `python3 -m unittest scripts/test_rm440_ui_contracts.py`：3 tests OK（U001/U002/U003）。
- `python3 -m unittest scripts/test_check_strings_parity.py`：12 tests OK（九语言 key 集合 + 占位符一致）。
- `python3 scripts/check_brand_consistency.py`：**1 处既有失败**，`docs/rm440/DEBT_CLEANUP.md:100` 出现旧品牌别名（与现行 `RikkaM` 不符）；该文件由基线提交 `16b045d9c` 引入，属债务台账工作包，本轮未触碰。需债务包将旧名移入白名单或改写文案。
- `python3 -m unittest discover -s scripts -p 'test_*.py'`：
  - 基线（改动前）：557 tests，1 failure（即上述品牌台账问题）。
  - 本轮提交后：560 tests（新增 3）。债务包守卫 `test_no_production_kotlin_modified` 基于 `git status` 工作区脏文件判定，提交前会标记本轮改动的两个 `.kt`；提交后工作区干净，该守卫 8 tests OK。
  - 最终待处理：仅基线既有的品牌台账 1 处失败。

## 6. 未验证项（不得据此视为真机通过）

- 未在真机/模拟器走查：键盘弹起遮挡、200% 字号换行、平板/横屏双栏、深色模式实际对比、阿语 RTL 换行、读屏朗读顺序与触控区域。
- 未做 Compose 渲染/仪器化测试；本轮 Kotlin 编译正确性以 CI 构建为准。
- 各语言翻译为静态人工翻译，未做母语审校；占位符与 key 齐备性由守卫保证。
- 禁区/只读目录（消息渲染、工具 UI、RM4 渲染、设置偏好、助手本地工具、富媒体、genui、记忆/工作区/浏览器后端）未在本轮核验与修改。

## 7. 提交清单（未 push）

| SHA | 类型 | 说明 |
|---|---|---|
| `34f9bc5ae` | fix(i18n) | 预览对话框/PDF 文案迁入九语言资源（2 Kotlin + 9 语言 `file_manager_strings.xml`） |
| `adabfd1ab` | test(ui) | 新增 RM440 预览组件 UI/i18n 源码契约守卫 |
| `473a7db99` | fix(i18n) | 预览错误兜底资源改为分支内无条件取值，符合 Composition 调用顺序约定 |

改动文件：
- `app/src/main/java/me/rerere/rikkahub/ui/components/file/ManagedFilePreviewDialog.kt`
- `app/src/main/java/me/rerere/rikkahub/ui/components/file/ManagedFilePreviewPdf.kt`
- `app/src/main/res/{values,values-zh,values-zh-rTW,values-ar,values-de,values-ja,values-ko-rKR,values-ru,values-th}/file_manager_strings.xml`
- `scripts/test_rm440_ui_contracts.py`
- `docs/rm440/UI_I18N_AUDIT.md`（本报告）
