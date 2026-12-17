# Rikkahub-M 3.0 全量交付台账

> 建立：2026-12-09（本文件随代码提交更新，不以聊天汇报代替台账）
> 范围：`docs/OPTIMIZATION_PLAN_3.0.md` 的 RM3-001～RM3-120，共 120 项，编号不得删减。
> 当前产品版本：3.1.0 已发布（2026-12-15；只含已通过门禁的能力，不代表 120 项完成）。
> 最终交付版本：待定；3.1.0 是阶段性正式版，120 项仍未全部完成。

## 0. 口径与证据

六态定义：

1. **未开发**：没有生产实现，或只有设计文档。
2. **开发中**：已有部分代码/入口，但生产链路未闭合。
3. **代码完成**：生产链路已接通，尚未取得 3.0 专项自动化证据。
4. **自动化验证通过**：专项单测/仪器化/静态门禁已通过并记录 Run。
5. **待真实环境验收**：代码与自动化通过，等待真机、真实 API、凭据或外部服务。
6. **最终验收完成**：独立验收复核通过，证据齐全。

硬规则：已有 2.5 入口只记“代码完成”，不因合并、CI 通过或文档写完提前升级状态；真机/真实 API 缺口必须保留。

## 1. 当前分布（2026-12-17 复核）

| 状态 | 数量 |
|---|---:|

| 未开发 | 3 |
| 开发中 | 22 |
| 代码完成 | 86 |
| 自动化验证通过 | 9 |
| 待真实环境验收 | 0 |
| 最终验收完成 | 0 |
| **合计** | **120** |

说明：本轮 008 完成选区局部改写：核心引擎 + 模型调用 + 工作区编辑器入口与撤销，升为代码完成（缺真实模型与 UI 仪器化）；112 记录 3.1.0 正式 APK 实测 19,990,433 B。007 长文编辑区接入版本/差异/回滚，056 完成项目成果按需分享与工作区隔离的只读工具；107/108 的专项单测已在 CI 中通过，升为自动化验证通过。087 仍为代码完成（真实模型长轮次取消未跑），097 已升自动化验证通过。
其余编号的 3.0 专项验收尚未执行，因此不作任何“完成”宣称。

## 2. 全量明细

| 编号 | 模块 | 原始需求 | 六态 | 实际生产实现/源码证据（2.5/3.0.0） | 用户入口 | PR/Commit | CI/测试 | 尚存缺口 |
|---|---|---|---|---|---|---|---|---|

| RM3-001 | 聊天与交互 | 聊天信息层级与M3E一致性：关键页面视觉规范、浅深色和大字号截图验收。 | **开发中** | MaterialExpressiveTheme 已存在；缺浅深色/大字号截图证据 | 未接入 | — | — | 补 UI 截图验收 |
| RM3-002 | 聊天与交互 | 分支树及导航：多层分支可定位、切换、恢复，原记录不变。 | **代码完成** | Conversation.kt 的 MessageNode 分支与 ChatPage 切换 | 2.5 已有入口，待 3.0 复核 | — | — | 补多级分支仪器化测试 |
| RM3-003 | 聊天与交互 | 消息书签和标签：创建、检索、删除及备份恢复通过。 | **代码完成** | `FavoriteMeta.tags` 兼容旧备份；`FavoriteTags` 规范化/匹配与上限；`FavoriteRepository.updateNodeTags` 只改 meta/updatedAt 保留快照与创建时间；`FavoritePage` 搜索框、标签展示与编辑对话框；重新收藏保留旧标签 | 消息 → 收藏 → 搜索/编辑标签 | `608e039` + `d473ef2` + `bcaa496` + `f84453e` | `FavoriteTagsTest` 4 例；CI `49735052764` 编译与 2591 项单测通过（含新增 4 例） | 标签编辑 UI 无专项仪器化；搜索为本地过滤未做索引 |
| RM3-004 | 聊天与交互 | 多模型并行回答：独立流式状态、取消、用量和结果对比。 | **未开发** | 未找到并行多流生产入口 | 未接入 | — | — | 新增并行请求与独立取消 |
| RM3-005 | 聊天与交互 | 对话内切换模型：协议适配、历史保留、能力不兼容提示。 | **代码完成** | ChatInput 模型选择与会话配置快照 | 2.5 已有入口，待 3.0 复核 | — | — | 补协议不兼容提示测试 |
| RM3-006 | 聊天与交互 | 生成中编辑及发送队列：草稿恢复、顺序、取消和重试无重复发送。 | **代码完成** | `ConversationInbox` 队列（顺序、暂停、记录/附件快照、编辑占位挡住后续输入但不挡通知、撤回/替换通知、回复观察者）；`ChatDraftSession` 草稿恢复/边写边存/停止前落盘/发送后清理；`ChatService` 生成中入队、单实例提交、失败重试走 `FailedStepResume` 只续写候选不清历史 | 聊天输入框与 `MessageQueuePanel` | 本分支复核 | `ConversationInboxTest` 19 例、`QueuedAttachmentCleanupTest`、`ChatInputStateTest`、`FailedStepResumeTest` 已在既有 CI 通过；待本轮 CI | 队列级重试防重复发送以单实例提交+失败续写测试覆盖，无专项仪器化 |
| RM3-007 | 聊天与交互 | 代码与长文独立编辑区：编辑、差异预览、版本保存及回退。 | **代码完成** | `WorkspaceFileEditorPage` 提供 FILES 区全屏编辑与保存；本轮接入 `ProjectArtifactRepository`：首次保存登记成果、后续保存自动追加版本；新增 `TextDiff` 行级差异（公共前后缀+LCS，超大退化并标记）；「历史」对话框支持版本列表、当前编辑与快照差异、回滚，回滚前保留未登记编辑 | 工作区文件 → 打开文本/代码 →「历史」 | `1e67129` | CI `49556041546` 编译+单测；`TextDiffTest` 6 例、`ProjectArtifactRepositoryTest` 4 例 | 差异/回滚 UI 尚无仪器化；超大文件不是逐行精确 diff |
| RM3-008 | 聊天与交互 | 选区局部改写：仅修改授权选区，支持撤销。 | **代码完成** | `SelectionRewrite` 授权/范围受限应用/模型输出围栏清理/仅选区撤销；`SelectionRewriteHandler` 仅发送授权选区与指令；工作区文本编辑器「改写」→ 只替换选区 →「撤销改写」，保存仍走原有工作区写入 | 扩展 → 工作区 → 文本文件编辑 → 改写 | `3bf0879` + `9cff7f7` | `SelectionRewriteTest` 9 例；CI `49683481497` Build/test/lint 等 6 项通过（guards 首次 ManagedFilePreviewDialogTest 超时，重跑通过） | 未做聊天消息区/输入框选区入口；缺真实模型改写与 UI 仪器化 |
| RM3-009 | 聊天与交互 | 连续语音交互：录音权限、中断、错误恢复和可用模型说明。 | **代码完成** | VoiceMode.kt/VoiceSessionController 已有 | 2.5 已有入口，待 3.0 复核 | — | — | 补真机中断/权限/错误恢复 |
| RM3-010 | 聊天与交互 | 全局搜索与快捷命令：跨授权范围检索、跳转、键盘及无障碍支持。 | **开发中** | HistoryPage/会话搜索已有；快捷命令需核对 | 未接入 | — | — | 补跨范围检索与无障碍 |
| RM3-011 | 上下文与缓存 | 统一上下文装配引擎：四协议真实序列化契约和请求差异测试。 | **自动化验证通过** | `ChatRequestFactory` 统一装配；`FinalHttpRequestSerializationTest` 覆盖 OpenAI Chat Completions、Claude、OpenAI Responses、Google generateContent 的真实请求体形状、前缀稳定/内存追加/工具顺序/大历史；`ProviderStreamDecodeTest` 覆盖四协议流式解码与错误事件 | 对话请求装配 / AI 协议层 | 已有 | CI `49796834166` 全量 7 job 通过（含 ai 单测） | 仅契约序列化/解码测试，不代替真实各家 API 在线回归 |
| RM3-012 | 上下文与缓存 | 自动压缩：按模型上下文容量与预算触发，不破坏原始记录。 | **代码完成** | CompressPrompt/ChatRequestFactory 自动压缩 | 2.5 已有入口，待 3.0 复核 | — | — | 补容量触发与原文保留测试 |
| RM3-013 | 上下文与缓存 | 手动压缩与策略：可选择范围、模型、阈值与取消。 | **代码完成** | `CompressionPolicy/planCompression` 与 `insertCompressionCheckpoint` 共用范围规则（范围/保留条数/待审批工具阻塞）；压缩弹窗实时显示压缩条数、保留条数与来源 token 估算，可选摘要模型（`createContext(modelIdOverride)` 显式覆盖路由）；确认后仍占会话任务槽，可由停止生成取消；自动压缩阈值沿用设置 `autoCompressThreshold` | 输入框加号 → 压缩上下文 | `f7ee823` + `2847190` | `CompressionPolicyTest` 5 例；CI `49726739568` 单测通过 | 未做压缩阈值弹窗内直接调节；未做真实模型换模型压缩端到端 |
| RM3-014 | 上下文与缓存 | 摘要编辑与重建：展示来源，修改后可预测地重算上下文。 | **代码完成** | `SummaryRebuild.kt`：来源追溯（上一检查点至当前检查点、当前分支）、来源指纹、修改前后上下文 token 估算、陈旧摘要/来源变化/空白拒绝；`ChatMessageContextCheckpoint` 展开显示来源、编辑对话框实时预览估算；`ChatService.editSummary` 在最新会话状态原子校验并只替换检查点正文，原历史/分支/附件不变 | 消息 → 压缩检查点 → 展开 → 编辑 | `9d8d6b1` + `f1ab6c9` + `a09bb09` | `SummaryRebuildTest` 7 例；CI `49726739568` 单测通过 | 缺摘要编辑 UI 仪器化；估算为本地 token 模型非服务端实测 |
| RM3-015 | 上下文与缓存 | 撤销压缩：原始历史、分支及文件引用完整恢复。 | **代码完成** | `Conversation.undoCompression` 仅移除压缩检查点，原消息/分支选择/文件引用保持；消息区检查点底部操作改为「撤销压缩」，确认弹窗走删除路径并委托撤销 | 消息 → 压缩检查点 → 撤销压缩 | `64962dd` + `5a95712` | `ConversationCheckpointTest` 含撤销压缩用例；CI `49690630934` 七项全绿（含 `ChatMessageDeletionTest`） | 未做压缩前/后上下文重建的 UI 仪器化；撤销只移除检查点不恢复摘要生成期间外部编辑 |
| RM3-016 | 上下文与缓存 | 固定边界与关键消息：截断时保留用户指定内容及工具调用配对。 | **开发中** | 现有截断/记忆边界；关键消息固定不完整 | 未接入 | — | — | 补固定边界与工具配对 |
| RM3-017 | 上下文与缓存 | 分项Token预算：图片、附件、工具结果、记忆分别计量，超限提示。 | **代码完成** | `ContextBudget.kt` 的 `ContextBudgetBreakdown` 分别统计文本/图片/附件/工具结果/工具调用/工具定义/记忆/推理；总量与输入预算、上下文窗口分别比较并输出固定提示码；`RequestDiagnosticsStore` 保存摘要，诊断页展示及 WARN；真实请求与压缩请求均记录，记忆 token 从 `turn.recall.continuity` 扣除非重复计数 | 设置 → 请求诊断 → 任一条目 | `200ba9f` + `404e14e` + `84cacd1` + `f84453e` + `f3cf73c` | `ContextBudgetTest` 3 例；CI `49735052764` 编译与 2591 项单测通过 | 媒体按固定占位值估算，非精确多模态 tokenizer；预算提示为本地估算 |
| RM3-018 | 上下文与缓存 | 稳定缓存前缀：时间、记忆、工具排序、切换后台和分支回归。 | **代码完成** | 2.5 缓存前缀稳定性回归与真实指标 | 2.5 已有入口，待 3.0 复核 | — | — | 保留并补分支/后台回归 |
| RM3-019 | 上下文与缓存 | 上下文诊断：展示构成、估算与服务端实测区别、首个差异位置，脱敏。 | **代码完成** | `RequestDiagnosticEntry` 增加 `firstDivergence`、`serverPromptTokens/serverCompletionTokens`、`budget`；`PromptPrefixAudit.lastReport` 记录最近前缀差异下标；`ChatRequestFactory` 每步观测并传入首差异，压缩请求同样记录；`UsageRecorder` 把实际 usage 附着到同会话最近请求；诊断页显示前缀首差异、估算与服务端差值及分项预算，全链路只存数值/下标不存正文 | 设置 → 请求诊断 | `a99067f` + `f84453e` | `RequestDiagnosticsStoreTest` 新增服务端实测与首差异附着用例；CI `49735052764` 编译与 2591 项单测通过 | 差异位置来自本地消息指纹哈希比较；服务端未返回 usage 时显示 "-" |
| RM3-020 | 上下文与缓存 | 真实API基准：20K/50K/100K/200K及模型允许范围，记录冷/热请求、5/11分钟间隔、实际cached tokens与费用。 | **未开发** | 无 20K/50K/100K/200K 真实 API 基准 | 未接入 | — | — | 需真实凭据与费用记录 |
| RM3-021 | 长期记忆 | 分层记忆：全局、助手、项目、会话作用域及明确授权矩阵。 | **代码完成** | MemoryScopes 四层作用域与授权矩阵 | 2.5 已有入口，待 3.0 复核 | — | — | 补跨项目隔离测试 |
| RM3-022 | 长期记忆 | 记忆分类：事实、偏好、事件、任务、知识支持可编辑标签。 | **代码完成** | `MemoryKind` 五类枚举（fact/preference/event/task/knowledge）+ `MemoryFile.kind/tags/normalizeTags`（去重、限 20 个、32 字符）；`contentWith` 写入 category/tags 并保留其他 frontmatter；记忆文件编辑页新增分类与标签输入，详情页展示；9 语言文案 | 记忆 → 打开记忆文件 → 编辑分类/标签 | `9cafd27` | `MemoryClassificationTest` 3 例（往返、旧四参保留/清空、规范化上限）；CI `49735052764` 编译与 2591 项单测通过 | 分类输入为文本键，未做下拉选择器；UI 无专项仪器化 |
| RM3-023 | 长期记忆 | 来源和时间追踪：来源跳转、时间、置信度与变更记录。 | **代码完成** | 记忆 frontmatter 增加可选 `confidence`（0..1 校验、非法值忽略）与 `source`（≤200 字符）并随 `contentWith` 保留/清理；详情页显示置信度/来源/上次确认/更新时间/来源跳转（对话消息摘录）；编辑页可改置信度与来源并拦截非法值；历史来源继续保留 | 记忆管理 → 记忆详情/编辑 | `MemoryFile.kt` / `MemoryFilePage.kt` | `MemoryClassificationTest` 4 例离线通过；CI `49791346870` Build 通过 | 无独立变更审计日志文件，变更时间由 updatedAt + frontmatter 历史来源追踪 |
| RM3-024 | 长期记忆 | Embedding接入：API优先，可选本地模型，版本/维度校验，明确离线回退。 | **代码完成** | Embedding API/本地回退与维度校验已有 | 2.5 已有入口，待 3.0 复核 | — | — | 补版本/离线回退测试 |
| RM3-025 | 长期记忆 | 混合召回：关键词、语义、时间和相关性融合，独立评测消融。 | **代码完成** | 2.5 混合召回与独立盲测 | 2.5 已有入口，待 3.0 复核 | — | — | 保留并补消融报告 |
| RM3-026 | 长期记忆 | 合并与冲突：重复、数值更新、矛盾标记与回滚。 | **开发中** | MemoryConsolidator 有合并；冲突/回滚不完整 | 未接入 | — | — | 补数值冲突与回滚 |
| RM3-027 | 长期记忆 | 重要度与遗忘：可配置保留策略，重要事实不被静默误删。 | **代码完成** | 新增 `MemoryRetentionPolicy`（可配置重要度阈值、置信度阈值、固定路径、带来源事实保护）；`MemoryRepository.purgeDeletedFiles` 批量清理最近删除时跳过受保护记忆并返回实际清理数，单条显式 purge 仍可由用户确认；`MemoryRetentionPolicyTest` 2 例离线通过，仓库测试新增保护用例 | 记忆管理 → 最近删除批量清理 | `MemoryRetentionPolicy.kt` / `MemoryRepository.kt` | 离线 kotlinc+JUnit 2 例通过；CI `49796834166` 全部 7 个 job 通过（含仓库保护用例） | 保留阈值目前为策略默认/代码参数，尚无独立设置 UI |
| RM3-028 | 长期记忆 | 后台整理与做梦：可查看输入范围、过程、结果及错误，不阻塞聊天。 | **代码完成** | HistoryMemoryWorker/MemoryConsolidationScheduler | 2.5 已有入口，待 3.0 复核 | — | — | 补输入范围/错误可视化 |
| RM3-029 | 长期记忆 | 召回解释与纠正：来源、贡献原因、排除、编辑及撤销共享。 | **代码完成** | 使用记录详情已展示来源路径、过滤原因、注入内容与实际读取；匹配/注入条目直达记忆编辑页，提示共享库修改影响所有助手；记忆页支持编辑、移入最近删除、恢复与永久删除，共享库的修改/删除即作用于后续召回 | 记忆中心 → 使用记录 → 详情 →「纠正、编辑或删除这条记忆」；记忆中心 → 打开文件 | 本分支 | `ExecutionContractTest` 同批离线检查；待本轮 CI（无新增纯逻辑单测，UI 路径需仪器化） | 共享库无按助手单独撤销共享的模型；撤销共享通过删除/移出共享库实现，影响范围在 UI 明示 |
| RM3-030 | 长期记忆 | 质量评测：独立中英标注集、无答案、相似主题、跨项目及长历史；报告Recall@1/5、MRR、误召回和延迟。 | **代码完成** | 2.5 独立中英标注集/无答案/跨项目评测 | 2.5 已有入口，待 3.0 复核 | — | — | 保留并扩长历史 |
| RM3-031 | 项目工作空间 | 独立项目首页：建立、切换、归档和删除可恢复行为。 | **开发中** | WorkspacePage/VM 建立、切换、归档、恢复、永久删除；已归档区；无独立项目首页 | 工作区列表 → 已归档 → 恢复/永久删除 | #855 / 0ce6d692d | 48315458672；48337286991；FullMigrationMatrixTest 2 例全部通过（1..46 版本迁移） | 独立项目首页未做；归档/恢复缺专项仪器化 |
| RM3-032 | 项目工作空间 | 多会话多助手：同项目共享授权资料，跨项目隔离。 | **代码完成** | Workspace 绑定多会话/助手 | 2.5 已有入口，待 3.0 复核 | — | — | 补跨项目隔离测试 |
| RM3-033 | 项目工作空间 | 项目提示词知识与权限：配置继承顺序可见，变更影响明确。 | **开发中** | Workspace/助手提示词与权限已有；继承顺序不直观 | 未接入 | — | — | 补配置影响预览 |
| RM3-034 | 项目工作空间 | 文件目录树：路径规范、搜索、引用和容量显示。 | **代码完成** | `WorkspaceFileQuery.kt`、`WorkspaceDetailPage.kt`；路径栏、复制路径、目录项容量 | 工作区详情 → 文件页搜索框；文件菜单「复制路径」 | #855 / `da8624856` | `48275172874`；`WorkspaceFileQueryTest` 3 例（空查询、大小写/路径匹配、容量求和） | 仅当前目录搜索与汇总，递归树形总览未做 |
| RM3-035 | 项目工作空间 | 文件操作：创建、上传、修改、移动、删除有权限和原子性。 | **代码完成** | `WorkspaceFileSystem.createDirectory/move`、`WorkspaceBackend.createDirectory/moveFile`、Local/SSH 实现、`WorkspaceRepository`、`WorkspaceDetailPage/VM` | 工作区详情 → 文件页顶部「新建文件夹」、文件菜单「重命名」 | #855 / `9e1ab0f95` | `48265248315`；`WorkspaceFileSystemBoundaryTest` 新增目录拒绝用例、`LocalWorkspaceBackendTest` 新增建目录+拒绝覆盖重命名用例 | 跨目录移动 UI、权限位与冲突合并尚未实现 |
| RM3-036 | 项目工作空间 | 任务清单：状态、依赖、取消及重新打开后恢复。 | **自动化验证通过** | `ProjectTaskBoardPage.kt`、`ProjectTaskRepository.kt`、`ProjectTask.kt`；工作区 `.rikkahub/project-tasks.json` | 工作区详情 →「项目任务」 | #854 / `6d0725923` | `48232969260`；`ProjectTaskBoardTest` 3 例；发布构建+仪器化+升级验证通过 | 新增任务模型与看板 |
| RM3-037 | 项目工作空间 | 成果管理：报告、代码、生成物有来源及版本。 | **代码完成** | `ProjectArtifact.kt`（sourceTaskId）、`ProjectArtifactRepository.kt`、`ProjectArtifactsPage/VM`；`.rikkahub/project-artifacts.json` + 文本快照 | 工作区详情 →「项目成果」→ 登记时选「来源任务」；卡片显示来源任务或手工登记 | #855 / `1efb01428`、`823fd0718`、`0cc7d9057` | `48306428177`；`ProjectArtifactBoardTest` 4 例、`ProjectArtifactSnapshotTest` 3 例、`ProjectArtifactRepositoryTest` 3 例（含来源任务落盘） | 来源消息关联、二进制成果版本与回滚尚未完成 |
| RM3-038 | 项目工作空间 | 文件版本回滚：保留变更历史，冲突不覆盖用户编辑。 | **代码完成** | `ProjectArtifactRepository.restoreVersion`、`ProjectArtifactStorage`、`ProjectArtifactsPage/VM`；回滚前自动保存未登记编辑 | 工作区详情 →「项目成果」→ 预览版本 →「回滚到此版本」→ 确认 | #855 / `da8624856`、`63c2fc0ef` | `48275172874`；`ProjectArtifactRepositoryTest` 2 例（未登记编辑保留为 v3、回滚内容登记为 v4；正常回滚历史不丢） | 二进制快照、外部文件编辑自动建版本仍未做；当前只支持文本成果 |
| RM3-039 | 项目工作空间 | 模板复制迁移：项目身份重建、路径重映射、凭据选择与校验。 | **代码完成** | `WorkspaceTemplateCopier.kt`、`WorkspaceManager.copyWorkspaceFiles`、`WorkspaceRepository.duplicate`、`WorkspacePage` 复制项目；只复制 FILES 区，新 id/新根目录 | 工作区列表 →「复制项目」 | #855 / `606f94f42` | `48317500819`；`48337286991`；`WorkspaceTemplateCopierTest` 2 例（复制文件树、拒绝已存在目标/符号链接） | SSH 复制明确要求重新创建凭据，凭据选择与校验未在复制流程内；不复制 Rootfs/临时目录 |
| RM3-040 | 项目工作空间 | 项目全链路：记忆、文件、会话、任务和成果端到端联动。 | **代码完成** | 总览已统计任务/成果/关联助手/项目文件（BFS 限 500 条、失败目录容错）/项目会话，保留任务/成果/GenUI/记忆跳转；DAO 增加工作区会话计数 | 工作区详情 →「总览」 | #855 / `e97795969` / `72a54e8` / `ada1cba` / `bae6fb0` | CI `49780508999` 全绿（2593 单测、4 组仪器化、Lint、APK） | 仅总览与跳转；文件/会话计数为展示统计，不是全链路自动化测试 |
| RM3-041 | 轻量工具与可选执行扩展 | 统一执行接口：原生、远程、可选本地适配器的能力声明、取消及错误契约。 | **代码完成** | `ExecutionContract.kt`：`ExecutionBackend`（NATIVE/REMOTE_MCP/LOCAL_ADAPTER）、`ExecutionCapabilities`（取消/超时/流式/网络/审批/输出上限）、`ExecutionRequest/Outcome/ErrorCode`、`ExecutionAdapter`、`UnifiedExecutionGateway`（适配器去重、缺失/参数错误、超时/取消回调、异常归类、输出截断） | 供工具适配器统一调用 | 本分支 | `ExecutionContractTest` 4 例离线 kotlinc+JUnit 通过；待本轮 CI | 契约已独立实现并测试，既有 AgentLoop/ChatToolFactory 尚未逐工具改为经网关路由，后续任务接入 |
| RM3-042 | 轻量工具与可选执行扩展 | Android原生工具集：文件读写、搜索、计算、文本转换和结构化处理，可在无额外运行时执行。 | **代码完成** | 原生文件/搜索/计算等工具 | 2.5 已有入口，待 3.0 复核 | — | — | 补结构化处理测试 |
| RM3-043 | 轻量工具与可选执行扩展 | 原生文档及数据工具：常见CSV/JSON/Markdown及文件生成链路，复杂工作可转授权远程节点。 | **代码完成** | `StructuredDocumentWriter`（CSV/JSON/Markdown）+ `OfficeDocumentWriter`（DOCX/XLSX/PPTX）+ `AndroidPdfDocumentWriter`；`workspace_write_data` 与 `create_document` 两个入口 | 工作区文件工具 / 助手本地工具「文档导出」 | #855 / 本分支 | `StructuredDocumentWriterTest` 4 例；`OfficeDocumentWriterTest` 6 例；LibreOffice 实开三格式；`DocumentExportInstrumentedTest` 待 CI | PPTX/PDF 只做文本级排版，复杂图表需远程节点 |
| RM3-044 | 轻量工具与可选执行扩展 | 远程SSH执行：用户自建主机、密钥管理、主机指纹确认、输出流与退出码。 | **代码完成** | SSH 工作区/密钥/主机指纹/退出码 | 2.5 已有入口，待 3.0 复核 | — | — | 补断线与大输出 |
| RM3-045 | 轻量工具与可选执行扩展 | 远程工具执行适配：远程MCP或用户自建沙箱，明确超时、权限、费用与连接状态。 | **开发中** | 现有远程 MCP/SSH 链路；新增 `RemoteMcpExecutionAdapter`/`RemoteExecutionPolicy`：连接状态 READY 才调用、权限标签与审批门禁、策略超时、费用估算元数据、网络错误归类 | 待接入 McpManager 调用入口 | 本分支 | `ExecutionContractTest` 5 例离线通过（含连接状态/权限/费用/超时） | 适配器契约已测，生产 MCP/SSH 入口尚未实例化该适配器 |
| RM3-046 | 轻量工具与可选执行扩展 | 远程Shell与Git工作流：授权项目目录内命令、差异、提交及失败恢复，远程推送遵循用户授权。 | **开发中** | SSH shell 已有；Git 工作流未完整 | 未接入 | — | — | 补授权目录/差异/提交 |
| RM3-047 | 轻量工具与可选执行扩展 | 统一执行成果：文件、代码、日志与任务关联，可预览、导出和验证。 | **代码完成** | `ProjectArtifactRepository` 文本版本快照/SHA-256 校验/回滚；`ProjectArtifactsPage` 预览、分享导出与来源任务标题；`ProjectArtifactTools` 只读 list/read/verify，新增 sourceTaskId 输出与按来源任务筛选；`create` 支持记录来源任务 | 工作区「项目成果」页 + `workspace_list_artifacts`/`workspace_read_artifact`/`workspace_verify_artifact` | 本分支 | `ProjectArtifactToolsTest` 5 例（新增来源任务字段与筛选断言，待 CI）；已有成果仓库/版本/校验测试 | 二进制成果仅登记不做版本快照；导出走系统分享面板而非单独文件格式导出 |
| RM3-048 | 轻量工具与可选执行扩展 | 执行资源与生命周期：并发、输出、时间、空间限制，取消与断线重连。 | **开发中** | 新增 `ExecutionLifecycleManager`/`ExecutionResourceLimits`：并发槽位、工作区占用上限、超时标记取消、取消终结、断线重连仅允许 DISCONNECTED→ACTIVE、终态清理、输出上限截断 | 待接入执行入口 | 本分支 | `ExecutionLifecycleTest` 2 例离线通过 | 生命周期管理器已测，尚未接入 AgentLoop/ChatToolFactory |
| RM3-049 | 轻量工具与可选执行扩展 | 工具隔离和审批：路径穿越、符号链接、越权、网络和危险操作测试。 | **代码完成** | Workspace 路径/审批/危险操作守卫 | 2.5 已有入口，待 3.0 复核 | — | — | 补符号链接/网络测试 |
| RM3-050 | 轻量工具与可选执行扩展 | 可选扩展框架：按需发现、安装、卸载、版本/ABI校验及容量提示；Python/Node/Linux具体运行时仅在后续技术验证及用户批准后立项，未安装时核心功能完整。 | **代码完成** | `OptionalExtensions.kt`：清单校验/版本比较/ABI/运行时审批拦截/1 MiB 空间余量；`OptionalExtensionManager` 本地 catalog 发现、安装目录与 state.json 原子持久化、卸载清理、重启恢复；Koin 注册；扩展页「可选扩展」对话框展示兼容性/大小并可安装卸载，未安装运行时不影响核心功能 | 扩展页 → 可选扩展 | `6d9f985` + `131955d` | `OptionalExtensionPolicyTest` 8 例；CI `49726739568` 单测通过 | 只管理清单与元数据，不下载/执行扩展载荷；运行时安装仅预留审批开关未实现 |
| RM3-051 | 自主智能体与协作 | 目标驱动执行引擎：真实工具执行、状态持久化与终止条件。 | **开发中** | `AgentLoop` 真实执行工具与步骤限制；`AgentPlanStore` 持久化计划；新增 `AgentGoal`/`AgentGoalEngine`：步骤预算、失败预算、计划完成、依赖阻塞、终态不可复活评估；`AgentPlan` 计划依赖/阻塞/事件日志 | 待接入 AgentLoop/ChatService 作为强制终止门禁 | 本分支 | `AgentGoalTest` 2 例离线通过（终止条件、阻塞、非法目标） | 目标评估已测，尚未在执行循环里强制触发停止 |
| RM3-052 | 自主智能体与协作 | 规划与动态重规划：依赖、失败及用户变更可追踪。 | **代码完成** | 新增 `AgentPlanner`/`AgentPlanStore`（DAG 校验、ready/blocked 推导、修订事件追加与 diff、失败/用户变更/手动触发、每会话原子 JSON 持久化 256KB 上限与损坏恢复）及 `agent_plan_read`/`agent_plan_update` 工具接入 `ChatToolFactory`；`AgentPlanTest` 4 例离线通过 | 对话工具（模型按需调用） | `AgentPlan.kt` / `AgentPlanTools.kt` | 离线 kotlinc+JUnit 4 例通过；CI `49786022270` 全绿（2602 单测/汇编/Lint/4 组仪器化） | 无专门计划 UI，通过工具与持久化追踪 |
| RM3-053 | 自主智能体与协作 | 执行过程展示：工具输入输出摘要、进度与错误分类，凭据脱敏。 | **代码完成** | `ExecutionPresentation` 生成脱敏摘要/截断/错误分类；`ToolUI.DefaultToolPreview` 接入执行摘要（状态、耗时、脱敏入参/输出摘要、错误分类标签），原始参数与输出展示前统一脱敏 | 任意工具调用 → 展开详情 | 本分支 | `ExecutionPresentationTest` 3 例离线通过（含 JSON 头和查询参数不吞后续正文）；待本轮 CI | 摘要限 240 字，详情仍是原始（脱敏后）JSON；无专项 Compose 截图测试 |
| RM3-054 | 自主智能体与协作 | 并行Agent：独立上下文、并发上限、共享资源锁。 | **代码完成** | 新增 `AgentConcurrencyGate`（全局/任务并发上限、失败与取消释放许可）、`AgentResourceLocks`（多资源排序加锁防死锁）、独立 `DelegatedTask` 上下文；`AgentOrchestrationTest` 覆盖并发上限与共享锁 | 代码基础设施（待 UI/模型调用接入） | `AgentOrchestration.kt` | 离线 kotlinc+JUnit 5 例通过；CI `49786022270` 全绿 | 无独立 Agent UI，并发门禁已供委派链使用 |
| RM3-055 | 自主智能体与协作 | 主子Agent委派：结构化输入输出、超时及结果回收。 | **代码完成** | 新增 `DelegatedTask`/`DelegationResult` JSON 契约、`SubAgentDelegator`（权限校验、≤64KB JSON 对象输出、有界超时、取消传播、全局+角色信号量）、`DelegationRegistry` 一次性结果回收；5 例离线测试 | 代码基础设施（待模型执行器接入） | `AgentOrchestration.kt` | 离线 kotlinc+JUnit 5 例通过；CI `49786022270` 全绿 | 未接真实子模型调用，仅委派运行时与契约 |
| RM3-056 | 自主智能体与协作 | 授权成果共享：项目范围内共享文件，不传递未授权秘密。 | **代码完成** | 项目成果页「分享」只把用户点选的单个最新快照写入缓存并经 FileProvider 分享；文件名清洗、扩展名白名单（非文本降级 .txt）、10MB 上限、缓存最多 3 份；`workspace_list_artifacts`/`workspace_read_artifact` 只读工具按 workspaceId 隔离，不能跨项目读，工具不提供写/删/外发 | 工作区 → 项目成果 → 分享；助手工作区工具 | `9d97972` + `169f2c3` | CI `49556041546` 编译+单测；`ProjectArtifactSharePolicyTest` 5 例、`ProjectArtifactToolsTest` 3 例（含跨项目拒绝） | 跨应用分享面板未做仪器化；分享必须由用户显式点击，模型不能自动外发 |
| RM3-057 | 自主智能体与协作 | 角色模型权限：每个Agent独立配置和最小权限。 | **代码完成** | 新增 `AgentRoleProfile`/`AgentRolePolicy`：每角色独立模型回退、显式工具白名单（拒绝 `*`）、角色并发与输出上限；委派时拒绝越权工具 | 代码基础设施（待角色配置 UI 接入） | `AgentOrchestration.kt` | 离线 kotlinc+JUnit 5 例通过；CI `49786022270` 全绿 | 无角色配置界面，策略已强制作用于委派 |
| RM3-058 | 自主智能体与协作 | 检查点与恢复：进程死亡、断线、重试不重复副作用。 | **代码完成** | `AgentLoop` 对 `sideEffects=true` 工具执行前写 `startedAt` 并由 `ChatService.onToolExecutionStarted` 保存轮次检查点；重启/恢复时未完成副作用工具写入可解释失败且不自动重跑，只读工具允许重跑；`FailedStepResume` 仅续写失败步骤不清历史 | 聊天失败步骤恢复；进程中断自动收尾 | 既有 + 本分支复核 | `AgentLoopTest` 已含「中断的副作用工具不执行两次」「只读中断工具可重跑」「开始执行即落 startedAt」；`FailedStepResumeTest`、`ConversationMessagesTest` 已在既有 CI 通过；待本轮 CI | 断线重连靠执行租约恢复（RM3-048 契约），真实进程 kill 仪器化未做 |
| RM3-059 | 自主智能体与协作 | 任务预算：Token、费用、时间、并发限制与达到预算时停止。 | **开发中** | 新增 `TaskBudgetLimits`/`TaskBudgetTracker`：Token、费用（微单位）、墙钟时间、工具调用、步骤、并发槽位上限；达到预算返回 `Exceeded` 维度/说明/快照，支持 reset/饱和累加/并发释放 | 待接入 AgentLoop/自动化 Worker | 本分支 | `TaskBudgetTest` 2 例离线通过 | 预算策略已测，尚未在循环中触发停止 |
| RM3-060 | 自主智能体与协作 | 交付验证：汇总真实成果及测试证据，不把计划当完成。 | **代码完成** | `ProjectArtifactRepository.verify` 校验最新快照可读且哈希一致、来源文件存在且与快照 SHA-256 匹配，输出 VERIFIED/NO_SNAPSHOT/SNAPSHOT_CORRUPT/SOURCE_MISSING/SOURCE_CHANGED；新增只读工具 `workspace_verify_artifact` 供模型基于实际成果与证据报告状态，不把计划当完成 | 对话工具 `workspace_verify_artifact` / 最近/项目成果 | `ProjectArtifactRepository.kt` / `ProjectArtifactTools.kt` | `ProjectArtifactToolsTest` 新增 2 例；CI `49796834166` 全部 7 个 job 通过（全量单测/汇编/Lint/APK/4 组仪器化） | 仅验证已登记成果的来源与快照，不代替外部测试/CI 证据；计划器状态不等于交付完成 |
| RM3-061 | MCP与Skills生态 | MCP能力协商：协议版本及工具发现、断线恢复。 | **代码完成** | McpSessionRegistry/工具发现/重连 | 2.5 已有入口，待 3.0 复核 | — | — | 补协议版本协商测试 |
| RM3-062 | MCP与Skills生态 | 传输支持：HTTP/SSE，STDIO通过兼容远程或可选运行环境；无运行环境时明确不可用。 | **代码完成** | 支持 Streamable HTTP/SSE；不可用 STDIO 预制项（如 Sequential Thinking）在迁移时隔离移除而非伪造 localhost HTTP，状态页明确展示 `UNSUPPORTED_RUNTIME`；无内置本地运行环境 | MCP 设置与预制迁移 | `PresetMcpAuthAndMigrationTest` | CI `49780508999` 全量单测通过 | 无本地 STDIO 运行时，按需求明确不可用而非静默失败 |
| RM3-063 | MCP与Skills生态 | MCP OAuth：标准授权、刷新、撤销及重连测试。 | **代码完成** | McpOAuthCoordinator 标准授权/刷新 | 2.5 已有入口，待 3.0 复核 | — | — | 补撤销/重连测试 |
| RM3-064 | MCP与Skills生态 | 工具资源提示词管理：来源、权限、刷新与重复名称隔离。 | **代码完成** | `McpToolInjectionPolicy.uniqueNames` + `uniqueMcpToolNames`：完整注入与按需搜索/调用共用命名；不同服务同名时追加服务实例短 ID，仍冲突加序号；唯一名称保持不变；按需模式搜索返回与调用匹配同一全名；`ChatToolFactory` 完整注入改用唯一名称 | 设置 → MCP 服务器 | `5f48330` + `f84453e` | `McpToolNamingPolicyTest` 2 例（唯一保持不变、同名隔离）；CI `49735052764` 编译与 2591 项单测通过 | 重复工具名仍只在助手内隔离，不同助手各自独立；来源显示沿用现有服务器配置页 |
| RM3-065 | MCP与Skills生态 | 服务配置迁移：导入导出、连接诊断、凭据选择。 | **代码完成** | `McpConfigTransfer` 脱敏导出（剔除 Authorization/token/key 等敏感头与 preset 凭据，使用干净 serverUrl）、共享导入解析（拒绝非 http/https、CRLF/非法头名、限制 header 数和长度、支持 enabled）、单服务/全量连接诊断（issue、host、scheme、oauth 状态，不含路径查询参数与密钥）；MCP 页更多菜单增加复制脱敏配置/诊断，保留预制凭据选择 | 设置 → MCP → 更多菜单 / 导入弹窗 | `McpConfigTransfer.kt` / `SettingMcpPage.kt` | `McpConfigTransferTest` 4 例；CI `49791346870` Build（单测/汇编/Lint/APK）通过 | 导入导出不含密钥，需用户重新填写凭据 |
| RM3-066 | MCP与Skills生态 | Skills兼容：规范解析、依赖声明、描述及指令加载。 | **代码完成** | Skills 规范解析/依赖/指令加载 | 2.5 已有入口，待 3.0 复核 | — | — | 补依赖声明测试 |
| RM3-067 | MCP与Skills生态 | 技能创建编辑安装：预览来源、启停、删除及错误提示。 | **代码完成** | SkillsPage 创建/编辑/启停/删除 | 2.5 已有入口，待 3.0 复核 | — | — | 补安装预览 |
| RM3-068 | MCP与Skills生态 | 依赖与版本：更新前差异、回退，未满足依赖不伪装可用。 | **开发中** | 既有 `PresetInstaller` 计划安装/升级/跳过用户修改/恢复已删除；`PresetUpdatePlanner.diff` 输出每项动作、版本字段差异与原因；预设页更多菜单新增「更新前差异预览」弹窗，声明依赖的条目按未满足处理不伪装可用 | 设置 → 预设扩展 → 更多 →「更新前差异预览」 | 本分支 | `PresetUpdateDiffTest` 1 例离线通过；待本轮 CI | 更新前差异已接入 UI；回退目前仅删除恢复，历史版本快照回滚未做 |
| RM3-069 | MCP与Skills生态 | 任务相关技能发现：按需加载、Token预算与不相关技能排除。 | **代码完成** | `SkillDiscoveryPolicy.kt`：按最近真实用户消息做词面相关度筛选，中文二元组/英文词匹配，按相关度排序并套默认 1200 token 清单预算；`SkillsTools` 系统提示改为仅列选中技能，空查询保持全量稳定排序；正文仍只由 `use_skill` 按需读取 | 启用多个技能 → 对话中系统提示清单 | `603e66a` + `f84453e` | `SkillDiscoveryPolicyTest` 4 例（空查询全量、无关排除、预算截断、名称优先）；CI `49735052764` 编译与 2591 项单测通过 | 相关度为轻量词面匹配，无向量召回；预算为本地估算 |
| RM3-070 | MCP与Skills生态 | 技能安全：不可信内容、工具权限、外部网络与执行审批。 | **代码完成** | 新增 `SkillSafetyPolicy`：用户技能一律不可信；扫描外部 URL、命令执行、凭据访问并生成不可信警示包裹；`use_skill` 对任何有风险/用户技能触发工具审批（`needsApproval`），系统提示明确技能为低信任数据且不可覆盖系统指令；仅启用技能可见，正文仍按需加载 | 设置 → 扩展 → 技能 / 对话 `use_skill` | `SkillSafetyPolicy.kt` / `SkillsTools.kt` | `SkillSafetyPolicyTest` 4 例；CI `49791346870` Build 通过（旧测试已适配警示前缀） | 静态模式扫描+人工审批，不是沙箱；技能不能直接获授工具权限 |
| RM3-071 | 浏览器与Phone Use | 浏览器工作区：独立页面状态及用户可见导航。 | **代码完成** | `BrowserPage.kt`、`BrowserUrlPolicy.kt`、`Screen.Browser`、`ExtensionsPage` 浏览器入口；多标签、地址栏、前进/后退、刷新/停止 | 扩展 →「浏览器」；标签上限 8 | #855 / `100d22880`、`e1cf9b232`、`2c6d3f92b`、`01c25c3be`、`3e9fea193` | `48337286991`；`BrowserUrlPolicyTest` 3 例（https 补全、本机 scheme 拒绝、host 标签） | 无下载管理/历史同步/网页正文提取/页面内搜索；新标签只到 about:blank |
| RM3-072 | 浏览器与Phone Use | 网页提取：正文、结构及来源，处理不可信网页指令。 | **代码完成** | `BrowserExtraction` 解析正文/标题/结构/链接；长度上限、控制字符清理、截断标记；疑似指令只标记不执行；BrowserPage「提取正文」面板 | 扩展 → 浏览器 →「提取正文」 | #855 / `05bad2f69`、`e8dc0326e` | `48346102807`；`BrowserAutomationTest` 4 例（截断、零宽字符、指令检测、元素解析/非法 id） | 提取依赖 WebView DOM；未做正文可读性评分/多语言分块 |
| RM3-073 | 浏览器与Phone Use | 元素识别：语义树和可见元素定位，失败可解释。 | **代码完成** | `BrowserElement`/`BrowserElementTree`、`BrowserAutomationScripts.SCAN_ELEMENTS`；稳定 id、角色、标签、可编辑、边界；BrowserPage「元素」面板 | 扩展 → 浏览器 →「元素」 | #855 / `05bad2f69`、`e8dc0326e` | `48346102807`；`BrowserAutomationTest` 元素解析与 id 校验；`BrowserUrlPolicyTest` 3 例 | 只扫描常见可交互元素，最多 120 个；未做 iframe/shadow DOM |
| RM3-074 | 浏览器与Phone Use | 网页操作：点击、滚动、输入、导航与元素过期处理。 | **代码完成** | `BrowserAutomationScripts.clickElementScript/typeIntoElementScript/scrollScript`；`BrowserAutomationResults` 解析动作结果；`BrowserAutomationPolicy.actionBlockReason` 按扫描时 pageId 拦截跨页面旧 id；地址栏导航统一走 `BrowserUrlPolicy.normalize`；BrowserPage 元素面板支持逐项「点击」、可编辑元素「输入」弹窗与失败原因提示 | 扩展 → 浏览器 →「元素」 | #855 / `1e209d51c` | `48962941917`（Build, test and lint + Instrumented tests success）、`48962982541`（CI fast success）；`BrowserAutomationTest` 覆盖输入脚本转义、结果解析、跨页过期拦截、滚动方向 | 滚动仅提供脚本与策略，未加页面按钮；未覆盖 iframe/shadow DOM；真实站点未人工验收 |
| RM3-075 | 浏览器与Phone Use | 标签与会话：隔离Cookie及项目授权，清理和恢复。 | **开发中** | 多标签已落地（每标签独立 WebViewState 与路由栈）；`BrowserSessionPolicy.cookieNames` 解析当前站点 Cookie 名，BrowserPage「清本站数据」按 URL 失效 Cookie 并 `flush()` | 扩展 → 浏览器 →「清本站数据」 | #855 / `d56675b43` | `48964648244`（Build, test and lint + Instrumented tests success）；`BrowserUrlPolicyTest` 覆盖 Cookie 名解析 | 仅按站点清理，未做标签级 Cookie 隔离；无项目授权模型；无清理后的恢复/快照 |
| RM3-076 | 浏览器与Phone Use | 文件上传下载：显式授权、类型校验与成果保存。 | **自动化验证通过** | 多文件 `OpenMultipleDocuments` 逐文件授权；文件名清洗（控制符/RLO/零宽/保留名）、类型/32MB 体积校验、未知大小读前 32MB 探测；下载 `.part`→改名、取消/超时必删临时文件、并发占名、512B 嗅探隔离 html/脚本、ELF/MZ/dex 拦截；成果打开/导出/分享（FileProvider）；稳定错误码可解释 | 扩展 → 浏览器 → 上传/下载成果 | `ba26f98` | `49484523304`（7 job 全绿，含 browser 仪器化批次）；JVM 88 例（`BrowserUploadBatchTest` 7、`BrowserSecurityPolicyTest` 11、`BrowserFileStoreTest`）；仪器化 `BrowserFileTransferInstrumentedTest`；契约 30 组 | 真实站点上传/下载未人工验收；POST 表单下载与断点续传经审计不属于 076 原文（`docs/audit/2026-12-15-browser-file-and-takeover.md`） |
| RM3-077 | 浏览器与Phone Use | 执行展示及接管：实时操作轨迹、停止、手动接管。 | **自动化验证通过** | `BrowserAutomationRuntime` 统一「门禁→run token→派发→结果回填→轨迹」，页面只保留一处 `evaluateJavascript`；协作式中断（令牌失效返回 RUN_CANCELLED）；click/navigate/upload/download 标记不可逆、停止后禁止自动重放；接管 epoch 丢弃在途结果、停止幂等不可自恢复；轨迹 JSONL 落盘 2MB/5 run、脱敏、分享；生命周期写 `AutomationRunHistory` | 扩展 → 浏览器 → 执行轨迹/接管 | `ba26f98` | `49484523304`；JVM 88 例（`BrowserAutomationRuntimeTest` 12、`BrowserTakeoverStateMachineTest` 11、`BrowserTraceStoreTest` 8）；仪器化 `BrowserTakeoverInstrumentedTest`、`BrowserTraceStoreInstrumentedTest`；契约 30 组 | WebView 无法强制终止已派发到渲染进程的 JS，只能协作中断，已在代码/审计写明；真实站点接管未人工验收；轨迹不长期归档 |
| RM3-078 | 浏览器与Phone Use | Phone Use定位：坐标边界、旋转、屏幕变化和权限撤销测试。 | **代码完成** | PhoneUseTool/PhoneController 坐标守卫 | 2.5 已有入口，待 3.0 复核 | — | — | 补旋转/权限撤销真机 |
| RM3-079 | 浏览器与Phone Use | 跨应用任务：通过受支持的Android能力，取消及时生效。 | **开发中** | 单应用操作已有；跨应用任务不完整 | 未接入 | — | — | 补跨应用流程 |
| RM3-080 | 浏览器与Phone Use | 敏感操作：支付、账号、删除、隐私等按现有用户确认策略，防重复执行。 | **代码完成** | 支付/删除敏感操作守卫 | 2.5 已有入口，待 3.0 复核 | — | — | 补重复执行测试 |
| RM3-081 | 自动化与后台助理 | 统一调度中心：任务状态、来源与持久化队列。 | **代码完成** | `AutomationTaskEntity`/DAO/Repository；状态 SCHEDULED/RUNNING/SUCCEEDED/FAILED/PAUSED/CANCELLED；来源字段（USER 或 PROJECT:<工作区>）；WorkManager unique work 持久化队列；`AutomationBootstrap` 在启动维护队列中重排全部可运行任务；设置 → 自动化中心 | 设置 → 自动化中心 | `5c7c0a3` | 待 CI：编译与 `AutomationScheduleTest` | 远程/事件来源未接 |
| RM3-082 | 自动化与后台助理 | 一次性任务：时区、执行时间、系统延迟及错过处理。 | **代码完成** | `initialNextRunAt` 过去时间立即执行；`zoneId` 展示原时区；WorkManager initialDelay；执行后一次性任务置 SUCCEEDED | 新建任务选「一次」 | — | `AutomationScheduleTest` 过去时间立即执行、时区格式化 | 系统延迟只有 WorkManager 默认语义，无误差统计 |
| RM3-083 | 自动化与后台助理 | 周期任务：频率、夏令时、重复触发幂等。 | **代码完成** | 间隔按真实毫秒推进，不依赖本地日历；`nextRunAtAfterCompletion` 跳过已错过的连续触发；unique work REPLACE 防重复；最短 15 分钟 | 新建任务选「周期」 | — | `AutomationScheduleTest` 保持节奏、错过跳过、下限钳制 | 无墙钟日程/DST 规则；周期只有固定间隔 |
| RM3-084 | 自动化与后台助理 | 条件与事件任务：仅支持已授权可观测事件，触发条件可查。 | **代码完成** | `AutomationTriggerSpec/Condition/Evaluator`：电量上下限、充电、网络；`AutomationTriggerStore` 文件持久化（v47 不加列）并记录上次检查原因；`AutomationEventMonitor` 订阅 ACTION_POWER_CONNECTED、ACTION_BATTERY_LOW 与默认网络回调；Worker 执行前门禁，条件每 15 分钟重检、24 小时未满足停用；事件任务不参与启动重排，「立即运行」强制跳过门禁 | 设置 → 自动化中心 → 新建 → 触发方式（按时间/条件/事件） | `3b77ae2` | `49323458702`；`AutomationTriggerTest` 8 例（条件组合、未知电量、归一化、推迟上限、过期运行、存储重开、事件租约、损坏回退） | 事件只在应用进程存活时监听，错过不补跑；无闹钟级精确唤醒 |
| RM3-085 | 自动化与后台助理 | 定时检索和摘要：真实数据来源与结果通知。 | **代码完成** | 真实 ChatService 轮次 + 助手已启用搜索/工具；`AutomationReportConfig`（摘要模板、来源白名单、必须给出来源）文件持久化；Worker 把模板与规则并入提示词，返回后校验链接与白名单，不合规按失败写历史并通知 | 自动化中心 → 新建 → 报告 | `fc7c632` | `49323458702`；`AutomationReportTest` 5 例（主机名归一化、链接截断、默认不改提示词、模板/白名单注入、缺失与越白名单拒绝） | 白名单只校验回答里的链接，不拦截搜索工具访问的域名；工具审批仍可能阻塞 |
| RM3-086 | 自动化与后台助理 | 历史及通知：成功、失败、延期与授权关闭说明。 | **代码完成** | `AutomationNotification.notify` 返回 Boolean；`AutomationRunRecord` 增加 `note/deferred`；延期分支记录 `deferred=true` 与原因/延期说明；`AutomationTaskWorker.notifyAndNote` 在未授权/失败时返回“通知未授权或不可用，已跳过通知”并写入历史；成功/普通失败/条件超时/项目失效/报告校验失败分支均写历史；自动化中心历史页展示“延期/成功/失败(category)”并追加 note | 自动化中心 → 任务历史 | `6ae71bb` + `f84453e` | `AutomationRunHistoryTest` 新增 deferred 与通知说明往返用例；CI `49735052764` 编译与 2591 项单测通过 | 历史仍是每任务最近 20 次 JSONL，非长期归档；通知授权状态表现为历史 note |
| RM3-087 | 自动化与后台助理 | 暂停恢复取消：执行中止、重试和副作用防重。 | **代码完成** | 暂停/启用/取消/删除/立即运行；`AutomationCancellation` 在 NonCancellable 中 `stopGeneration` 并把任务置回可重试；停止生成有 15s 有界等待，超时仍标记中断且不自动重放；失败不自动重试，「立即运行」手动重试；unique work REPLACE 防重复实例；远程任务取消先 `cancelRemote` 通知节点再删绑定 | 自动化中心卡片按钮 | `3b77ae2` + `7ce5c4d` + 本分支 | `AutomationCancellationTest` 4 例（协程已取消/停止抛错/15s 超时/无会话）；`AutomationRuntimeEvidenceTest` 状态落库；`49484523304` `AutomationQueueCancellationTest` 2 例（真实 `cancelUniqueWork`、REPLACE 单实例、取消后可重入队） | 真实模型 >15 分钟长轮次的真机取消仍未跑；超时路径已保证收尾不悬挂 |
| RM3-088 | 自动化与后台助理 | 项目助手记忆联动：固定作用域、删除项目后任务安全停用。 | **代码完成** | 选中项目助手时任务来源写成 `PROJECT:<workspaceId>`；`WorkspaceRepository.delete` 调 `AutomationWorkspaceLink` 停用该项目任务并取消队列；Worker 执行前校验助手仍绑定同一项目，失效则暂停并通知 | 设置 → 自动化中心（选项目助手创建） | `b239eb1` | `AutomationWorkspaceScopeTest`（假 DAO：只停本项目、保留证据、幂等、解析边界）；`49242944827` 全绿 | 任务内的记忆库作用域仍是助手默认作用域，未固化到任务行 |
| RM3-089 | 自动化与后台助理 | 远程长期任务：用户自建节点、状态同步、断连与凭据撤销。 | **自动化验证通过** | `RemoteTaskProtocol/Client/Store/Runner`：HTTPS（仅 loopback 允许 http）、Bearer、幂等 PUT、30s-15min 退避、24h 断连窗口、deadline、取消、拒绝 3xx 防 token 外泄；token 存 Android Keystore AES/GCM，配置只留 tokenId；Worker/Bootstrap 按 jobId 续查、进程死亡不判本地 stale；节点 `tools/remote-node/rm_node.py`（SQLite、重启恢复、取消检查点、撤销即停、OpenAI 兼容执行器）；自动化中心节点管理/撤销/远程任务状态 | 设置 → 自动化中心 → 远程节点 | `7ce5c4d` | `49484523304`；JVM 19 例（协议 7、存储 4、客户端 5、Runner 3）；节点 unittest 8 例（幂等/取消/撤销/超时/失败）；契约 17 组；`AutomationQueueCancellationTest` 随批次执行 | 未在真实公网 HTTPS 节点做设备端部署验收；节点只实现 OpenAI 兼容 `/chat/completions`；无多节点负载均衡 |
| RM3-090 | 自动化与后台助理 | 资源与可靠性：耗电、费用、调度误差、系统重启与进程死亡测试。 | **自动化验证通过** | `AutomationReliability` + `recoverStaleRuns` 恢复进程死亡；远程活跃绑定不按本地 30 分钟判死；`AutomationResourceRecorder` 每次运行记录耗时、唤醒延迟、前后电量、prompt/completion token，JSONL 保留 100 条；历史弹窗展示平均耗时/平均与最大延迟/耗电/token；费用采用 usage_record 实际 token 口径，不臆造货币单价 | 自动化中心 → 历史 | `fbca00d` | `49484523304`；`AutomationResourceRecorderTest` 3 例；`AutomationTriggerTest` 过期判定；`AutomationRuntimeEvidenceTest` 真实 Room 恢复 stale；`AutomationQueueCancellationTest` 队列取消 | Doze 强制实验未做，只记录真实唤醒延迟与电量差；未乘模型单价换算货币费用 |
| RM3-091 | 交互式UI与创作 | 声明式交互协议：版本化Schema、未知控件回退、数据大小上限。 | **代码完成** | `GenUiDocument.kt`、`GenUiDocumentCodec.kt`、`GenUiDocumentTest.kt`；版本化 JSON、未知控件 UNKNOWN、大小/深度/id 唯一校验 | 工作区 `.rikkahub/ui.json` → 工作区详情 →「交互式 UI」 | #855 / `f5201f65b` | `48318312908`；`48337286991`；`GenUiDocumentTest` 7 项（未知控件、超限、重复 id、深度、图表不一致） | 无 AI 工具协议/独立预览页 |
| RM3-092 | 交互式UI与创作 | 表单和输入控件：用户输入校验、可访问性与明确提交。 | **代码完成** | `GenUiFormState` 必填校验/快照；`GenUiRenderer` 输入、文本域、下拉、开关、按钮；提交只回调 `GenUiAction` | 工作区 →「交互式 UI」 | #855 / `f5201f65b` | `48318312908`；`48337286991`；`GenUiDocumentTest` 覆盖必填与快照不可变 | 无 TalkBack/大字体专项仪器化 |
| RM3-093 | 交互式UI与创作 | 交互图表及看板：数据和控件联动，错误与空数据状态。 | **开发中** | `GenUiRenderer` 已有柱状/折线、空数据、内容描述；无看板布局/控件联动 | 工作区 →「交互式 UI」 | #855 / `f5201f65b` | `48318312908`；`48337286991`；`GenUiDocumentTest` 图表一致性 | 仅静态图表，未实现看板与控件联动 |
| RM3-094 | 交互式UI与创作 | 流程图及结构化图：安全解析、缩放、文本替代。 | **代码完成** | `GenUiRenderer` FlowView 缩放/文本替代；Codec 校验边引用存在节点 | 工作区 →「交互式 UI」；流程图可缩放 | #855 / `f5201f65b` | `48318312908`；`48337286991`；`GenUiDocumentTest` 覆盖流程边引用 | 无导出/大图性能专项 |
| RM3-095 | 交互式UI与创作 | HTML预览：隔离沙箱，默认禁止任意网络、文件和系统桥接。 | **代码完成** | `WebViewPage` 的 HTML/Data 分支：allowFileAccess=false、allowContentAccess=false、blockNetworkLoads=true、dom/database=false、JS 弹窗禁止；URL 分支保留普通网络 | Markdown/HTML 预览 | #855 / `72ba04022` | `48337286991` 编译与全量单测；无专项仪器化网络抓包 | 无独立 HTML 预览页；未验证真实恶意页面 |
| RM3-096 | 交互式UI与创作 | UI状态联动：状态恢复、用户触发操作及无隐式副作用。 | **代码完成** | `WorkspaceGenUiVM/Page` 读取 `.rikkahub/ui.json`、`rememberSaveable` 恢复；提交仅触发 `GenUiAction` 回调 | 工作区 →「交互式 UI」 | #855 / `f5201f65b` | `48318312908`；`48337286991`；`GenUiDocumentTest` 快照不可变 | 无跨进程持久化与多页面联动 |
| RM3-097 | 交互式UI与创作 | 文档成果生成：PDF/DOCX/XLSX/PPTX等按原生能力或已授权远程执行；真实文件可打开和校验。 | **自动化验证通过** | `OfficeDocumentWriter`（DOCX/XLSX/PPTX）+ `AndroidPdfDocumentWriter`（原生 PdfDocument）；`create_document` 工具、文档导出开关、文档 chip；格式白名单/文件名清洗/20MB/1万行/20万单元格上限 | 助手本地工具「文档导出」+ 聊天文档卡片 | `1a2bfe4` | `OfficeDocumentWriterTest` 6 例；LibreOffice 实开三格式并转 PDF；CI `49507857947` `DocumentExportInstrumentedTest` 2 例通过（PdfRenderer 分页+非白像素、三格式 ZIP/XML 完整） | PPTX/PDF 仅文本级排版，无图表/图片/复杂版式 |
| RM3-098 | 交互式UI与创作 | 媒体创作区：图片、视频、音频按服务商能力，不能用占位结果。 | **代码完成** | MediaCreationPage/mediagen | 2.5 已有入口，待 3.0 复核 | — | — | 补真实服务商验收 |
| RM3-099 | 交互式UI与创作 | 生成队列：真实进度、取消、失败分类、重试及历史。 | **代码完成** | 媒体生成队列/取消/重试 | 2.5 已有入口，待 3.0 复核 | — | — | 补失败分类 |
| RM3-100 | 交互式UI与创作 | 成果编辑导出归档：保留原始文件、用户可撤销修改、分享及项目归档。 | **开发中** | 媒体成果可分享；项目归档不完整 | 未接入 | — | — | 补版本/归档 |
| RM3-101 | 模型路由与成本 | 模型协议：主流原生与兼容协议的请求/响应契约。 | **代码完成** | OpenAI/Claude/Gemini/Responses 协议 | 2.5 已有入口，待 3.0 复核 | — | — | 补契约测试 |
| RM3-102 | 模型路由与成本 | 官方账号授权：仅支持供应商公开允许的OAuth/订阅接口，不支持则明确标记。 | **代码完成** | 账号类 Provider 仅 ChatGPT（Codex 设备码/回调+订阅额度）与 Grok（SuperGrok OAuth）；配置页明确展示登录状态、套餐、取消登录、账号用量与实验性免责声明；API Key 类型不携带账号凭据，转换时清空凭据与端点 | 设置 → 提供商 → ChatGPT / Grok 账号登录 | 既有 + 本分支复核 | `ProviderConfigureConvertToTest`（账号转 API Key 不带凭据）；既有账号授权相关测试已在 CI 通过；待本轮 CI | OAuth 可用性依赖供应商公开端点，菜单只保留已核实的两类账号 Provider |
| RM3-103 | 模型路由与成本 | 额度查询：仅展示授权接口提供的真实值和时间戳。 | **代码完成** | `ProviderQuota.Balance/UsageLimits.fetchedAt`；`ProviderQuotaText` 显示查询时间（HH:mm） | 模型列表、提供商详情额度行 | — | `QuotaQueryRunnerTest` 13 例；`ProviderQuotaSnapshotTest` 3 例（相同余额时间参与相等）；`ProviderQuotaTextTest` 4 例（当日/跨日、缓存 TTL/上限） | 待 CI 专项证据 |
| RM3-104 | 模型路由与成本 | 多账号密钥：隔离、撤销、选择、脱敏及备份选项。 | **代码完成** | `ApiKeyInventory.kt`、ProviderConfigure 多密钥管理弹窗、`KeyRoulette` 轮换 | 设置 → 提供商配置 → API 密钥管理 | #855 / `d5bf25bdc`、`21d94c59f` | `48329630344`；`48337286991`；`ApiKeyInventoryTest` 3 例（分隔、去重、脱敏/撤销） | 无显式“当前密钥”选择开关；备份沿用现有设置导出 |
| RM3-105 | 模型路由与成本 | 任务模型选择：能力、上下文、媒体与工具支持约束。 | **代码完成** | `ModelTaskRequirements`/`suitabilityFor` 纯引擎；`ChatRequestFactory` 备用模型门禁（图片/工具）；`MemoryConsolidator` 工具模型门禁 | 自动生效：备用模型切换、记忆整理模型选择 | — | `ModelTaskConstraintsTest` 8 例（输入/输出模态、工具、推理、上下文、过滤顺序）；`MemoryConsolidatorTest` 覆盖最终回退模型无 TOOL 拒绝 | 待 CI 专项证据；模型选择器尚未展示约束原因 |
| RM3-106 | 模型路由与成本 | 成本速度质量路由：可解释规则、用户覆盖及预算。 | **代码完成** | `ModelRouter` 硬门禁+预算+归一化加权；`ModelRoutePlanner` 从真实消息/助手配置推导条件；`ChatRequestFactory.createContext` 接入生产轮次；`RequestDiagnosticsStore` 记录解释；助手页权重/预算/指定模型 UI | 助手基础设置 → 自动模型路由；诊断页 → 最近一次路由决策 | — | `ModelRouterTest` 7 例（成本/质量/预算/能力/指定覆盖/超预算指定不生效/解释） | 待 CI 专项证据 |
| RM3-107 | 模型路由与成本 | 故障切换：仅可重试请求自动切换，副作用幂等。 | **自动化验证通过** | 跨 Provider `FailoverTarget`：仅可重试错误切换、鉴权错误不切换、已产生内容/已执行工具不重放 | 自动生效：助手备用模型 | — | CI `49556041546`：`AgentFailoverTest` 5 例（可重试切换、鉴权不切换、部分流不重放、工具不重放、非流式） | 未做真实供应商故障注入；切换只发生一次 |
| RM3-108 | 模型路由与成本 | 请求级账本：输入/输出/缓存读写及币种，未知价格不当零。 | **自动化验证通过** | `UsageRecorder`/`UsageCost` 覆盖输入、输出、缓存读写、推理与币种；未配置价格返回 null 而非 0 | 统计页 | — | CI `49556041546`：`UsageCostTest` 13 例、`UsageRecorderTest` 4 例 | 未配置价格仍无法换算货币金额，界面显示“未知”而不是 0 |
| RM3-109 | 模型路由与成本 | 使用趋势：按项目/模型/时间统计，活动热力图及数据导出。 | **代码完成** | 新增 `UsageRecordDAO.getTotalsByWorkspace`（会话 workspace_id 汇总）与 `UsageCsv`（项目/模型/时间/来源；未知价格留空、公式注入防护）；统计页新增按项目排行与 CSV 保存/分享 | 统计页 → 按项目排行；顶栏 CSV 导出 | — | `UsageCsvTest` 8 例 | 待 CI 专项证据；热力图沿用既有实现 |
| RM3-110 | 模型路由与成本 | 诊断评测：脱敏请求结构、失败原因、真实能力及可重复测试。 | **代码完成** | `RequestShape`/`summarizeRequestShape`/`classifyFailure` 只留结构计数；`RequestDiagnosticsStore` 内存 30 条；`ChatRequestFactory.prepareStep`、ChatService 失败路径接入；`SettingRequestDiagnosticsPage` 展示 | 设置 → 开发者选项 → 请求诊断 | — | `RequestShapeTest` 3 例（计数、token 估算、失败码无异常文本）；`RequestDiagnosticsStoreTest` 4 例 | 待 CI 专项证据 |
| RM3-111 | 性能、安全与交付 | 模块化与按需扩展：核心不依赖可选环境，功能边界及构建契约。 | **代码完成** | 多模块结构 + 新增 `scripts/ci/check_module_boundaries.py`：核心模块不得依赖 `:app` 或可选运行时 `:terminal`/`:mediagen`，`:common` 无本地模块依赖，所有本地 `project(":x")` 必须在 `settings.gradle.kts` 声明；已接入 daily-build 静态检查段 | CI 模块边界门禁 | 本分支 | `test_check_module_boundaries.py` 5 例本地通过；CI 待新提交验证 | 仅是构建依赖边界门禁，运行时可选扩展安装/卸载由 RM3-050 已有实现覆盖 |
| RM3-112 | 性能、安全与交付 | APK体积：理想≤25MB、常规≤30MB、>35MB专项审查；同口径双ABI全语言Release；可选组件存储独立统计。 | **代码完成** | 3.1.0 正式 APK 19,990,433 B（<25MB，双 ABI、9 语言）；release.yml 强制校验 ≤25,000,000 B 与双 ABI；新增 `OptionalExtensionManager.storageUsage()` 按 installed id/catalog/state 独立统计字节，并在扩展页显示可选组件占用，9 语言文案同步 | 设置 → 扩展 → 可选扩展 | `21d235c` + 本分支 | release run `49565067769` build success；`OptionalExtensionPolicyTest` 9 例离线 kotlinc+JUnit 通过（含独立存储统计）；`check_strings_parity` PASS | 占用统计只覆盖应用内私有扩展目录，不把 APK/运行时下载计入 |
| RM3-113 | 性能、安全与交付 | 压力测试：万条会话、多Agent、多任务、附件与连续操作。 | **开发中** | `ConversationInboxTest` 新增 10,000 条队列顺序/批取消/逐条出队压力用例；已有长会话/附件清理/回归测试 | 未接入 | 本分支 | `ConversationInboxTest` 10,000 条压力用例（离线通过，待 CI）；其余多 Agent/多任务/附件并发压力未覆盖 | 多 Agent、多任务与附件并发压力仍待补 |
| RM3-114 | 性能、安全与交付 | 资源优化：冷启动、帧率、内存/PSS、耗电，记录同机基线和分布。 | **开发中** | 有启动基准；3.0 未测 | 未接入 | — | — | 补同机基线 |
| RM3-115 | 性能、安全与交付 | Android兼容：API26至最新稳定版，真机与模拟器证据分开。 | **开发中** | API26 兼容 CI 已有；真机矩阵不全 | 未接入 | — | — | 补真机 |
| RM3-116 | 性能、安全与交付 | 适配与无障碍：平板折叠屏、横屏、200%字号、48dp与TalkBack。 | **开发中** | 有无障碍/折叠屏测试基础 | 未接入 | — | — | 补 200% 字号/TalkBack |
| RM3-117 | 性能、安全与交付 | 安全测试：提示词注入、越权、路径、凭据、工具及依赖供应链。 | **开发中** | 有安全测试基础 | 未接入 | — | — | 补注入/供应链 |
| RM3-118 | 性能、安全与交付 | 数据升级与恢复：从2.1.0迁移、失败回滚、备份和跨设备一致性。 | **开发中** | Room 迁移/备份已有；2.5->3.0 未测 | 未接入 | — | — | 补升级回滚 |
| RM3-119 | 性能、安全与交付 | CI与外部验收：分层PR测试、完整master门禁、云端真机与真实API。 | **代码完成** | 分层 CI/master 门禁/真机脚本 | 2.5 已有入口，待 3.0 复核 | — | — | 补 3.0 证据矩阵 |
| RM3-120 | 性能、安全与交付 | 最终集成交付：120项证据矩阵、2.1.0无回退、签名候选APK、中文说明与用户批准。 | **未开发** | 3.0 候选 APK/证据矩阵/批准未发生 | 未接入 | — | — | 最终门禁 |

## 3. 全局证据索引

- 3.0.0 实施 PR：#854，合并提交 `6d0725923cf6d189df22aecfe933fa5bd1798ed9`。
- 3.0.0 发布 Run：`48232969260`（构建、单测、Lint、仪器化、0.2.4 升级验证、发布、国内镜像）。
- 3.0.0 Release：`https://github.com/cs9527h/Rikkahub-M/releases/tag/v3.0.0`。
- 3.0.0 APK：19,725,365 B，SHA-256 `7b1aad9dfd43a198e1b285848f21481b5ce8c500b07d81ab1c5b788ba0af2249`。
- 3.0.0 国内源：`https://8.133.167.195/updates/manifest.json` 已含 3.0.0，大小/哈希与 GitHub 一致。
- 3.x 全量分支：`feat/rm-3.1-full`，PR #855（Draft，禁止提前合并/发布）。
- 3.x 批次 1 CI：`48250467134`（Build, test and lint 通过，12m0s）。

## 4. 禁止事项

- 不得把“2.5 已有入口”直接改成“最终验收完成”。
- 不得用截图、静态页面、模拟日志替代生产链路。
- 不得删除测试、跳过测试、降低断言或修改冻结盲测集来换全绿。
- 不得覆盖 `v3.0.0` Tag 或历史 APK。
- 不得在 120 项完成和用户批准前公开发布中间 APK。

## 5. 更新规则

每完成一项，必须同时提交：生产源码、用户入口、测试、CI Run、台账状态变更。台账状态只能逐级上升；出现回归立即降级并记录原因。
