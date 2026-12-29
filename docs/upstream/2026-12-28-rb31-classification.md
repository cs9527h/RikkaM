# RikkaM 4.4.0 上游同步分类报告（rb31，2026-12-28）

## 范围与基线

- 上游审阅区间：`7a8a551646fec43abac70185461a90ae42afd40a`（2026-12-20，rb30）.. `a8857476b431214f26e055ecfde9572fcd5d787a`（2026-12-28，master）。
- 区间提交数：31（其中 7a8a551..`52656fa1` 上游 3.4.1 tag 共 8；`52656fa1`..`a8857476` 共 23）。
- 上游 3.4.1 tag：`52656fa1ff48e21381214b8e43e760e5a53d446d`（2026-12-21）。
- 本地基线分支：`feat/rm-4.4.0-upstream`，本地 base head `9cfdf2554554899179e9805d5005be6510d1fd18`（基于 4.2.2 master）。
- 分类口径：port（移植并适配本仓）/ equivalent（已有等效实现）/ deferred（延后或架构冲突）/ not-applicable（版本线、文档、赞助商政策拒绝）。
- 约束遵守：未改版本号 / `updates.json` / `docs/releases` / `RM_RESUME`；未触碰 rm4 富媒体包、`ChatRequestFactory.kt`、`ChatMessageCot.kt`、`Rm4RichRenderer.kt`；未运行 `./gradlew` 全量构建（3GB 内存，编译以 CI 为权威）；无广告、未引入付费 API。

## 分类汇总

| 分类 | 数量 | 说明 |
| --- | --- | --- |
| port | 6 | 安全/缺陷修复 + 1 项低风险功能，均按本仓真实代码适配并补回归测试 |
| equivalent | 1 | 本仓已有等价（且更细化）的重试/错误处理实现 |
| deferred | 18 | 大架构功能、MCP 重构链、ChatGPT 注册/SIWC 链、web-ui、可选搜索服务等，记录原因后不引入 |
| not-applicable | 6 | 版本号 bump、上游设计文档、README 赞助商/域名（NO_ADS_POLICY 拒绝） |

## 逐项分类

| SHA | 标题 | 分类 | 处理 / 本地落点 | 原因 |
| --- | --- | --- | --- | --- |
| `a09e4dc5` | fix(db): 数据库报损坏时不再删除库文件，FTS 索引损坏只重建索引 | port | `data/db/SQLiteConfiguration.kt`（保留文件的 onCorruption 工厂/回调）；`data/db/fts/MessageFtsManager.kt`（`resetIfOnlyIndexCorrupt` + 纯判定 `isOnlyIndexBroken`）；`data/repository/ConversationRepository.kt`（`withIndexRecovery`、重建索引互斥锁 + 单会话事务、后台重建）；`di/RepositoryModule.kt`（注入 `AppScope`）。测试：`MessageIndexCorruptionClassifyTest.kt`（JVM 纯函数判定）、`MessageIndexCorruptionTest.kt`（仪器化恢复链路），两处既有 memory 仪器化测试构造器补 `appScope` | 重点安全修复。上游默认 onCorruption 会连同 `-wal/-shm` 删库；本仓此前沿用同一工厂，已移植为只记日志保留文件，FTS 倒排索引损坏时仅重置索引并在后台重建，主库损坏仍原样抛出 |
| `8248807a` | feat(backup): S3 备份支持自定义存放路径 | port | `data/sync/s3/S3Config.kt`（新增 `path`，默认 `rikkahub_backups`，`backupPrefix()`）；`data/sync/S3Sync.kt`（三处 key/前缀改用 `backupPrefix()`）；`ui/components/ui/S3ConfigItems.kt`（路径表单）；9 语言 `backup_page_path`。测试：`S3ConfigPrefixTest.kt` | 低风险兼容增强。新字段带默认值，旧 datastore 配置反序列化回退到历史前缀，备份/恢复兼容不变；空路径落到 bucket 根下 |
| `b9d50293` | fix(assistant): 修复逗号小数点语言下的数值设置 | port | `ui/pages/assistant/detail/AssistantBasicPage.kt`（temperature/topP 用 `parseDecimalOrNull`；背景透明度滑块去掉 `toFixed` 回退）。测试：`AssistantDecimalParseTest.kt` | 部分语言数字键盘用逗号作小数点，`toFloatOrNull` 只认句点；本仓助手详情页仍用 `toFloatOrNull`，已补逗号→句点归一化，纯函数化测试覆盖 |
| `ec23f9c3` | fix(ui): 修复切换界面时键盘残留 | port | `ui/context/NavContext.kt`（`Navigator` 增 `onBeforePop`，弹栈前回调）；`RouteActivity.kt`（弹栈前清焦点/收键盘）；`ui/pages/chat/ChatPage.kt`（抽屉焦点清理改用 `targetValue`）。测试：`NavigatorPopTest.kt` | 退场动画期间旧页面仍在组合，输入框不自失焦导致键盘/光标手柄留在上一页；`targetValue` 早于 `isOpen` 变化，与上游结论一致 |
| `ded60289` | fix(ui): 修复 diff 含超长行时崩溃 | port | `ui/richtext/DiffView.kt`（`truncateDiffLine` + 超长行截断，保留 surrogate 不切半字符）。测试：`DiffViewTest.kt` | 超长 base64/压缩 JS 整行渲染会在 Compose 约束测量时崩溃；本仓 `DiffLine` 此前无截断，已移植并补边界测试 |
| `ee807994` | fix(provider): 补回 ChatGPT 请求的会话头 | port | `ai/provider/providers/chatgpt/ChatGPTProvider.kt`（`configureSession` 同时写 `session-id`/`thread-id`/`x-client-request-id`）。测试：`ChatGPTSessionHeaderTest.kt` | 本仓 Codex 后端此前只发 `session-id`；缺 `thread-id`/`x-client-request-id` 时同一轮对话被当新会话、上下文随缓存断开。未依赖 SIWC 新接口，兼容本仓既有 Codex CLI 登录 |
| `3a6ee122` | fix(ai): OpenRouter 余额核实超时的 429 自动重试 | equivalent | 无改动 | 本仓 `ErrorParser`/`Retry`/`RetryAfter`/`StreamFailure` 已是更细化的自有实现：429 等可重试 HTTP 状态携带 `statusCode` 与 Retry-After 提示，流失败非 2xx 会带状态码抛错，429 通用重试 + Retry-After 已覆盖上游 admission-control 场景。未移植上游基于其旧基类的 `limit_source` 收窄逻辑：本仓有意跨提供商对限流 429 通用重试，改动会覆盖自有重试语义 |
| `52656fa1` | fix(web): 修复发送后置顶我的消息不生效 | deferred | — | 上游 `web-ui` 置顶消息功能在本仓 web-ui 中不存在；本仓 web-ui 已与上游基线分叉（自有 `draft-submission`/`upload-input`/conversation-stream 等），其 `conversation-pin.tsx`/`dto` 类型前置依赖未落地。整体移植会与 RM 自有 web-ui 冲突，留待 web-ui 专项评估 |
| `411cda2c` | feat(web): 文件夹栏支持滚轮横向滚动，发送后可置顶我的消息 | deferred | — | 同上，web-ui 置顶/横向滚动链路缺失，且改动文件与本仓分叉后的 web-ui 重叠，本轮不引入 |
| `1792d746` | feat(memory): 支持导出和导入记忆 | deferred | — | 本仓记忆子系统已重构：助手/全局作用域、删除文件、向量召回、保留期、写锁与 `MemoryRepository` 结构均与上游不同；上游导入/导出序列化与记忆页/VM 接线不能直接套用。需在本仓作用域模型上重做导入与 UI，留待记忆专项 |
| `d02925f2` | fix(provider): 避免 ChatGPT 重复注册客户端 | deferred | — | 依赖上游 `52073b7f` 引入的动态注册模型（`ChatGPTRegistration`、注册持久化、多账号）；本仓 `ProviderSetting.ChatGPT` 无注册字段，沿用 Codex CLI 共享 `client_id` 旧流程，无注册对象可复用，无法局部移植 |
| `52073b7f` | feat(provider): ChatGPT 登录迁移到官方 SIWC | deferred | — | 整套 OAuth 重写（JWT、ProviderAccountManager 注册/登录、会话头），与本仓 Codex CLI 登录体系冲突；新接口未在本仓落地，按架构冲突延后，不破坏现有登录 |
| `abf370ac` | feat(mcp): 支持 MCP 服务器提供的技能 | deferred | — | 本仓 MCP 层为 `McpToolCatalog`/`McpConfigTransfer`/`McpOAuthDiscoveryClient` 等重构形态，无上游 `McpSkill` 发现与接线链路；需在本仓 MCP 抽象上重新实现 |
| `f9d2df55` | feat(chat): MCP 工具调用显示服务器图标和工具标题 | deferred | — | 上游基于其 `McpIcon`/`McpServerInfo`/`McpSessionRegistry` 结构；本仓 MCP 层与消息组件已分叉，且该提交改动 `ChatMessageCot.kt`（属另一工作包，本仓禁止触碰）。本仓 `ChatMessageTools` 已有自有 `renderer.title` 路径，图标/标题展示留待 MCP 专项 |
| `20de8ce4` | feat(i18n): 统一其余 MCP 标题为「连接器 (MCP)」 | deferred | — | 上游品牌文案改名；本仓 UI 仍统一使用 “MCP” 术语，仅改这几处 key 会造成局部不一致，留待术语统一决策 |
| `dc85b8ee` | feat(i18n): MCP 标题改为「连接器 (MCP)」 | deferred | — | 同上，MCP 标签品牌改名，不单独移植 |
| `90c6ba1a` | style(mcp): 重做详情页工具列表 | deferred | — | 上游详情页 UI 重做，依赖其 MCP 信息/图标结构；本仓 `SettingMcpDetailPage` 与 MCP 配置模型不同，盲贴会破坏现有 MCP 页 |
| `0fd27306` | feat(mcp): 显示服务器头像和信息，详情页支持授权与登出 | deferred | — | 上游 `McpServerInfo`/头像/授权登出链路与本仓 `McpConfig`（含 presetAuth/presetId）和 OAuth 协调器不同；架构冲突，延后 |
| `62a77fa9` | refactor(mcp): MCP 客户端从 mcp-kotlin-sdk 迁移到 mcp4k | deferred | — | SDK 整体替换；本仓 MCP 层与 fork 版 mcp SDK（`mcp = 0.15.0-rikka.4`）及 preset 扩展绑定，迁移需全量编译验证与回归，本轮 3GB 环境无法编译核验，列为架构冲突延后 |
| `87a19190` | feat(search): DeepSeek 置顶，不再允许添加 RikkaHub 搜索 | deferred | — | 本仓搜索服务列表已是 RM 扩展超集（含 Bocha/Brave/Exa/Firecrawl/Jina/LinkUp/Metaso/Ollama/Perplexity/SearXNG/Serper/Tinyfish 等），仍保留 `RikkaHubSearchService`；上游移除自有 RikkaHub、调整默认顺序的产品决策不适用本仓配置 |
| `9c2afcaa` | feat(search): 新增 AnySearch 搜索服务 | deferred | — | 可选第三方搜索提供方；本仓搜索覆盖已较宽，新服务需接入 `SearchService` 类型/工厂、选项、图标匹配与测试，且本轮无编译环境核验。收益/风险评估后留待搜索专项再评估 |
| `244cbe0a` | chore(deps): 升级依赖版本 | deferred | — | 上游版本基线（AGP/Kotlin/ComposeBom/material3/mcp SDK）与本仓分叉（fork mcp SDK、AGP 9.4.0、Kotlin 2.4.21）不同；依赖升级需 CI 编译核验，本机 3GB 无法构建，不在本轮盲升 |
| `ad431bc5` | feat(workspace): 支持同时绑定多个工作区 | deferred | — | 本仓 `Assistant`/`ConversationConfig` 为单 `workspaceId` 模型；多工作区绑定涉及数据模型、工作区仓库与 UI 的结构性改造，与现有单工作区模型冲突，延后 |
| `439e2fd5` | feat(workspace): 支持云沙箱工作区 | deferred | — | 新增大类后端（E2B 云沙箱）与 DB 迁移；本仓无对应沙箱后端与迁移，属大功能引入，不在稳定兼容同步范围 |
| `a8857476` | feat(workspace): 云沙箱支持公网访问端口 | deferred | — | 依赖 `439e2fd5` 云沙箱体系，整体延后 |
| `3e70c011` | chore: bump version to 3.4.1 | not-applicable | — | RM 独立版本线，不同步上游版本号 |
| `00154fa0` | docs: 补充工作区与设备执行、授权及离线恢复方案 | not-applicable | — | 上游设计文档，无代码改动，本仓文档体系不沿用 |
| `1f867245` | docs: 记录 Rust Server 迁移方案、消息模型与提供商设计 | not-applicable | — | 上游设计文档，无代码改动 |
| `920ad00c` | docs: Rust 设计文档迁至 rikkahub-core | not-applicable | — | 上游文档目录搬迁，无代码改动 |
| `328d9b7f` | docs(readme): 更新 MIYU's AI 赞助商描述 | not-applicable | — | NO_ADS_POLICY：RM README 无赞助商区块，拒绝任何赞助商/导流内容 |
| `d1398671` | docs(readme): 更新云彩 AI 和 CheapAI 域名 | not-applicable | — | NO_ADS_POLICY：赞助商/中转域名导流，拒绝 |

## 未同步原因汇总

1. **架构冲突 / 大功能**：云沙箱与公网端口（`439e2fd5`/`a8857476`）、多工作区绑定（`ad431bc5`）、mcp4k SDK 迁移（`62a77fa9`）、ChatGPT SIWC 与注册链（`52073b7f`/`d02925f2`）、MCP 技能/头像/详情页重构（`abf370ac`/`0fd27306`/`90c6ba1a`/`f9d2df55`）。
2. **本仓分叉，需专项重做**：web-ui 置顶/滚动（`52656fa1`/`411cda2c`）、记忆导出导入（`1792d746`）、AnySearch 接入（`9c2afcaa`）。
3. **产品/术语决策**：MCP 标签改名（`20de8ce4`/`dc85b8ee`）、搜索服务取舍与默认顺序（`87a19190`）。
4. **基线与构建约束**：依赖升级（`244cbe0a`）需 CI 编译核验，本机无法全量构建。
5. **政策拒绝**：README 赞助商/域名（`328d9b7f`/`d1398671`）；版本 bump 与上游文档（`3e70c011`/`00154fa0`/`1f867245`/`920ad00c`）。

## 测试与门禁

- Python 契约测试：`python3 -m unittest discover -s scripts -p 'test_*.py'` 全量 549 例通过（含 `test_check_strings_parity.py` 12 例）。
- 九语言字符串：新增 `backup_page_path` 已同步 `values` / `values-zh` / `values-zh-rTW` / `values-ar` / `values-de` / `values-ja` / `values-ko-rKR` / `values-ru` / `values-th`，parity 门禁通过。
- 新增/更新测试：
  - `app/src/test/.../data/db/fts/MessageIndexCorruptionClassifyTest.kt`（JVM）
  - `app/src/test/.../data/sync/s3/S3ConfigPrefixTest.kt`（JVM）
  - `app/src/test/.../ui/pages/assistant/detail/AssistantDecimalParseTest.kt`（JVM）
  - `app/src/test/.../ui/context/NavigatorPopTest.kt`（JVM）
  - `ui/src/test/.../richtext/DiffViewTest.kt`（JVM）
  - `ai/src/test/.../chatgpt/ChatGPTSessionHeaderTest.kt`（JVM）
  - `app/src/androidTest/.../repository/MessageIndexCorruptionTest.kt`（仪器化恢复链路，已登记到 `daily-build.yml` 的 `media-guards` 批次入口）
- 静态检查：本轮仅做源码级 import/引用/括号平衡审查；未运行 Gradle 全量构建，编译与仪器化用例结果以 CI 为准。

## 风险与需主控注意

- `MessageIndexCorruptionTest` 为仪器化用例，本机无设备执行，需在 CI 模拟器上验证恢复链路真实通过；其 `quick_check`/索引重建依赖 FTS5 影子表行为。
- DB 损坏保护依赖 `RequerySQLiteOpenHelperFactory` 包装工厂；若后续替换 SQLite 工厂实现，需保留 onCorruption 保留文件语义。
- `3a6ee122` 未移植 `limit_source` 收窄：本仓对限流 429 走通用重试，如后续出现上游特定 admission 场景需要区分，再按自有重试模型补充。
- 未触碰 `ChatMessageCot.kt` 等另一工作包文件；MCP 图标/标题展示（`f9d2df55`）留待该工作包与 MCP 专项汇合后处理。
