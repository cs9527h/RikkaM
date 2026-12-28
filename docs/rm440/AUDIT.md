# RikkaM 4.4.0 全仓代码审计（P0 工作包）台账

- 工作树：`/home/user/rm440-wt-audit`
- 分支：`work/rm-4.4.0-audit`（基线 `9cfdf2554`，4.2.2 master）
- 审计日期：2026-12-28
- 审计方式：逐模块人工源码走查 + 既有 CI 门禁复跑 + 新增 Python 源码契约守卫；**未执行 `./gradlew` 全量构建**（3GB 内存约束，编译权威为 CI）。
- 口径：只修能明确定位、给出复现/证据的真实 P0/P1；宁缺毋滥。本轮在可静态定位的生产表面**未确认到新的 P0/P1 缺陷**，下列条目为已核验结论、观察项（P2）与保留限制。

## 1. 约束遵守情况

- 未改动 `applicationId` / minSdk / targetSdk / ABI / 签名 / 九语言 / 历史数据兼容；无广告、未新增付费 API、未新增默认模型请求、未降低门禁。
- 未修改版本号、`updates.json`、`docs/releases`、`RM_RESUME.md`。
- 受并行工作包保护的文件只登记、未改（见第 6 节）。
- 未对验收样例硬编码；未伪造真实 API / 真机结果。

## 2. 源码模块 / 功能入口 / 数据流清单

### 2.1 模块与文件规模（生产 Kotlin，按本次基线统计）

| 模块 / 包 | 目录 | 生产文件 | 职责 |
|---|---|---:|---|
| ai 核心 | `ai/src/main/java/me/rerere/ai` | 66 | 代理循环、提供商适配器、SSE 解码、重试/错误/用量/编码工具、模型注册表、UI 消息模型 |
| app · data/ai | `app/.../data/ai` | 147 | 账号凭据、代理编排、执行生命周期、MCP、记忆、提示词、rm4、路由、工具、变换、用量成本 |
| app · data（其余） | `app/.../data` | 370（含 data/ai） | DB/DAO/迁移、仓库、文件、备份同步（本地/WebDAV/S3）、文档、反馈、扩展、预置、搜索、技能、设置持久化、自动化 |
| app · service | `app/.../service` | 27 | 聊天会话/队列/通知/前台服务、媒体创建、附件引用、工作区 DocumentsProvider |
| app · web | `app/.../web` | 20 | 本机/局域网 Web API：鉴权、路由、文件策略、路径安全、JWT、限流 |
| app · utils | `app/.../utils` | 49 | 诊断、更新、安全存储、文件、压缩等 |
| app · ui | `app/.../ui` | 391（pages 217） | 页面、组件、主题、无障碍、浮层、修饰符 |
| common | `common/src/main` | 16 | 缓存、HTTP/SSE、日志、JS fetch 绑定、工具异常 |

### 2.2 核心数据流（聊天链路）

```
UI 页面（ui/pages）
  → ChatService（service/ChatService.kt：发送/取消/重新生成/编辑/分支/错误聚合）
  → ConversationSession / ConversationSessionManager（会话状态、写入库互斥、任务与附件引用）
  → ai AgentLoop（agent/AgentLoop.kt：工具审批/执行、空回复重试、失败切换、步骤预算、中断工具落盘）
  → Provider 适配器（openai / claude / google / grok / chatgpt）
  → OkHttp（含代理、超时、拦截器、账号 Authenticator）→ 流式 SSE
  → StreamChunkHandler 合并 → UIMessage/UIMessagePart → Repository → Room DB / FTS
```

### 2.3 提供商与适配器（`ai/.../provider/providers`）

| 适配器 | 流式 | 推理内容 | 工具调用 | 多模态 | 图片生成/编辑 | 备注 |
|---|---|---|---|---|---|---|
| OpenAI 兼容（ChatCompletions / Responses API） | ✅ | ✅ | ✅ | ✅ | ✅ | Key 轮询、自定义地址、自定义头/体 |
| DeepSeek | 复用 OpenAI 兼容通道 | ✅ | ✅ | ✅ | — | 预置 `https://api.deepseek.com/v1` |
| Claude | ✅ | ✅ | ✅ | ✅ | — | 缓存读写 Token 分段统计 |
| Google（Gemini / Interactions） | ✅ | ✅ | ✅ | ✅ | — | 本地媒体装配、Vertex 服务账号 |
| ChatGPT（账号 OAuth） | ✅ | ✅ | ✅ | ✅ | — | 设备码/授权码 + 刷新 |
| Grok（账号 OAuth） | ✅ | ✅ | ✅ | ✅ | ✅ | 设备码 + userinfo 邮箱补全 |

未删除任何既有提供商（见契约守卫 `test_providers_present` / `test_no_provider_removed`）。

### 2.4 数据与记忆

- DB：`data/db/AppDatabase.kt`（version 47），AutoMigration + 手写迁移，FTS 表在 `onOpen` 重建；迁移连续性由 `scripts/ci/check_db_schemas.py` 门禁。
- 备份：`data/sync/BackupManager.kt`（本地/WebDAV/S3 共用归档与恢复生命周期）、`PendingRestore.kt`（暂存/journal/原子安装/回滚）、`MemoryBackupCodec.kt`、`PartialMemoryRestore.kt`、`CrossDeviceRestore.kt`。
- 记忆：`data/ai/memory/` 提取/值门/冲突/词法/向量召回/注入/连续性；写入侧 `MemoryValueGate`，召回侧 `MemoryRecallEngine`。

## 3. 测试覆盖清单

| 层级 | 位置 | 规模 | 说明 |
|---|---|---:|---|
| JVM 单测 | `ai/src/test`、`app/src/test` | 573 个 Kotlin 文件 | 代理循环/重试/失败切换/解码/工具/消息模型/缓存/会话/Web/工具等 |
| 仪器化用例 | `app/src/androidTest` | 122 个 Kotlin 文件 | 迁移矩阵、UI 契约、附件/草稿、预览加载等（设备/CI 执行） |
| Python 门禁/契约 | `scripts/test_*.py` | 63 个脚本 | 源码清单、模块边界、DB schema、字符串九语言一致、诊断脱敏、依赖漏洞、证据门禁、发布门禁等 |
| 本轮新增 | `scripts/test_audit_440_contracts.py` | 16 用例 | 审计确认边界的源码契约守卫（见 3.1） |

### 3.1 本轮新增契约守卫（`scripts/test_audit_440_contracts.py`）

- 协程/执行边界：生产代码无 `GlobalScope`；无 `ProcessBuilder` / `Runtime.exec` / `System.load(...)` / `loadLibrary`。
- Web API：`/auth/token` 存在并接 `AuthAttemptLimiter` 限流；业务路由包在 `authenticate(WEB_AUTH_PROVIDER)` 之后；请求路径穿越闸先于路由安装；未预期异常不回显内部 message。
- 备份恢复：`resolveInside` 拒绝 `..`、`.`、反斜杠、绝对路径并做规范化包含校验；WAL/SHM 侧写不随恢复覆盖。
- 提供商：OpenAI/Google/Claude/ChatGPT/Grok 类型保留，DeepSeek 预置保留。
- 日志脱敏：非公开请求头走白名单掩码；响应体日志默认关闭。
- OAuth：刷新串行加锁、替换凭据做期望值比对、过期前刷新余量。
- 语言：默认 en + 8 个翻译目录，合计九种语言。

## 4. 问题台账

严重级别：**P0** 数据丢失/安全失控/不可用；**P1** 主要链路错误或明显错误体验；**P2** 观察项/健壮性改进；**LIM** 已知保留限制。

| 编号 | 级别 | 位置 | 复现 / 现象 | 根因 | 处置 | 修复提交 | 验证证据 | 状态 |
|---|---|---|---|---|---|---|---|---|
| AUDIT-440-001 | P2 | `ai/.../openai/OpenAIProvider.kt`、`ChatCompletionsAPI.kt`、`ResponseAPI.kt`（google/claude/grok 同类拼接） | 自定义 `baseUrl` 末尾带 `/` 时，URL 拼成 `https://host/v1//models`（双斜杠） | 地址用字符串拼接，未走 `HttpUrl` 规范化 | 未修改：无真实失败证据；多数网关容忍 `//`，严格网关才 404；集中归一化需跨适配器联调验证，登记后续 | — | 源码走查；未复现 | 已登记，待后续版本 |
| AUDIT-440-002 | P2 | `app/.../data/datastore/PreferencesStore.kt`（init，`halt(1)`） | 设置 JSON 解码失败时进程直接退出，极端损坏样本可能表现为启动即崩 | 设计取舍：不带占位设置继续运行，避免改无可落盘 | 未修改：属有意的失败快停；若出现真实损坏样本，再评估清空/备份恢复兜底 | — | 源码走查 | 观察项 |
| AUDIT-440-003 | P2 | `common/.../js/QuickJSFetch.kt` | 预置扩展 JS 的 `fetch` 绑定未显式限制 URL scheme；OkHttp 拒绝 `file://`，但设备回环/内网地址可达 | 绑定面向用户自建预置扩展，内网可达属该能力边界 | 未修改：属预置扩展自有能力；如需收紧可在绑定层加 scheme 白名单 | — | 源码走查 | 观察项 |
| AUDIT-440-LIM-01 | LIM | `data/ai/memory/` 召回链路 | 第四套 holdout noAnswer 误召回 5/20（只命中实体类 5/8） | 本地词面/确定性向量组合的结构性上限：无法识别“问题核心实体根本不在记忆里” | **保留生产逻辑不变**。既有实验显示加严“浅命中+主干词缺席”“属性—取值强门”都会误伤正常召回（见 `docs/memory/audit-410-fp-analysis.md`）；无真实语义嵌入/外部推理 API，且约束禁止新增付费 API 与额外默认模型请求 | — | `docs/memory/audit-410-fp-analysis.md`；既有记忆单测/盲测集 | 结构性限制，按约束保留 |
| AUDIT-440-LIM-02 | LIM | `data/ai/rm4/Rm422LatencyTrace.kt` | 4.2.2 耗时诊断为纯模型（纯 JVM、默认关闭、无敏感内容），未接入真实请求/渲染链路 | 接线归属另一工作包（本包不动 rm4 受保护目录） | 未改；仅登记其“未接线”现状 | — | 源码走查；`Rm422LatencyTraceTest.kt` | 待接线工作包 |
| AUDIT-440-LIM-03 | LIM | 全局 | 真实模型 API 多轮/弱模型、真机性能与耗电、平板/折叠屏/横屏、TalkBack 真人朗读、九语言人工走查、多设备冲突、4.2.2↔4.4.0 同环境 A/B、独立第三方审查 | 外部条件阻塞（无凭据/无真机/无第三方环境） | 不伪造结果；沿用历史台账（`RM_RESUME.md`、`docs/rm422/remaining-issues.md`） | — | 历史验收台账 | 外部阻塞 |

### 4.1 本轮核验为“未发现缺陷”的安全/稳定性表面

- **TLS 校验**：生产源码无 TrustAll / 自定义 `X509TrustManager` / 宽松 `HostnameVerifier`（仅 baseline profile 中出现库类名引用）。
- **本机 Web 服务**：HS256 JWT 校验签名/iss/aud/sub/exp/iat/nbf（`WebJwt.kt`）；口令接口按来源地址 5 次/60s 限流（`AuthAttemptLimiter`）；除 `/auth/token` 与白名单解析的捆绑图标路由 `/ai-icon`（`AIIconMatcher.kt` 只返回固定文件名，回退 SVG 对输入做转义）外，会话/文件夹/事件/设置/文件/资产路由均在 `authenticate` 之后；路径穿越形态闸在 Plugins 阶段前置（`WebRequestPathGuard`）；未预期异常只回 500 通用文案，不回显内部路径/SQL；HTML/SVG/XML/JS 等脚本类型文件降级 `attachment` + `octet-stream`（`UserFileResponse.kt`）。
- **备份/恢复**：条目去重防重复安装；`resolveInside` 挡 `..`/反斜杠/绝对路径并做 canonical 包含校验；设置 64MiB、记忆 `MAX_BYTES`、输入包 32GiB 与空间预检；`-wal/-shm` 不随恢复覆盖旧库；manifest 校验归档类型。
- **请求日志**：请求体/响应内容日志默认关闭（`ResponseContentLogGate`）；请求头白名单外掩码；URL 用户名/密码/query 掩码；失败诊断不保留提示词/正文。
- **附件/文档**：图片像素 ≤4,000,000、维度 ≤8,000；文档 ≤20MiB、正文 ≤20 万字符；DOCX 解压单条目 8MiB 有界读取。
- **执行边界**：无 `GlobalScope`、无进程命令执行/动态库加载（契约守卫断言）。
- **重试/取消**：取消异常优先于网络重试；401/403/额度 0 不重试；`Retry-After` 解析含负数/过期/非有限值回落退避；账号 Authenticator `priorResponse` 防 401 死循环。

## 5. 未覆盖与限制

- **未做编译期验证**：受 3GB 内存约束未跑 `./gradlew`，Kotlin 引用/import 正确性以 CI 编译为准；本轮静态走查未发现断链引用，但不能替代编译门禁。
- **未深入走查的受保护目录**（并行工作包所有，本轮仅确认存在与规模，未审计内部逻辑）：`data/ai/rm4/**`、`data/ai/tools/local/**`、`ChatRequestFactory.kt`、`data/ai/tools/ChatToolFactory.kt`、`SettingsNormalization.kt`/`SettingsFields.kt`/`Settings.kt`、`ui/components/message/**`、`Rm4RichRenderer.kt`、`ToolUI.kt`、上游同步移植模块。
- **未运行仪器化用例**：迁移矩阵、UI 契约、附件/草稿等需设备或 CI；本轮仅复跑 Python 门禁。
- **记忆召回**：未引入语义嵌入或外部推理服务；noAnswer 误召回上限维持现状（LIM-01）。
- **自动化浏览器接管**（RM3-076/077 相关）：按既有约束统一走接管门禁，本轮未重复其专项验证。

## 6. 本轮改动与提交

| 提交类型 | 文件 | 说明 |
|---|---|---|
| `test(audit)` `6b4721422` | `scripts/test_audit_440_contracts.py` | 16 条源码契约守卫（见 3.1） |
| `docs(audit)` | `docs/rm440/AUDIT.md` | 本清单与台账 |

生产代码本轮**无修复提交**：未在可静态定位、可复现范围内确认到需要本轮改动的 P0/P1；P2 观察项与保留限制如实登记，未以降低门槛或硬编码方式清零。

## 7. 测试结果

- 基线：`python3 -m unittest discover -s scripts -p 'test_*.py'` 全量 **549 通过**（审计前基线）。
- 本轮新增：`python3 -m unittest scripts.test_audit_440_contracts` **16 通过**。
- 专项门禁复跑：`check_strings_parity.py` PASS；`check_diagnostic_redaction.py` ok；`dependency_audit.py` 105 个声明依赖命中 0 条漏洞。
