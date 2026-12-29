# RikkaM 4.4.0 最终维护交接文档

> 交付版本：**4.4.0 / versionCode 125**（正式发布，稳定版 `v4.4.0`）。
> 交接范围：项目架构、上游同步、构建与发布流程、签名与升级机制、插件/富媒体协议、测试与验收、安全问题处理、已知限制与后续维护指南。
> 本文只记录有源码/测试/发布证据的事实；无真实 API 凭据、无真机、无独立第三方审查的缺口均如实列明，不冒充已验证。
>
> 正式发布证据：**2026-12-29T04:16:48Z（北京时间 12:16:48）**，PR #879 合并提交 `3833eb1a63933b110c8c8b73c88ddaa613f8cd01`，发布 run `52439108855` 四 job 全 success；[v4.4.0 Release](https://github.com/cs9527h/RikkaM/releases/tag/v4.4.0)，`RikkaM-4.4.0.apk` / `Rikkahub-M-4.4.0.apk` **19,757,985 B**、SHA-256 **`cef7d8ba08c8c7c1aa83b3470a325ca7007c324c29249d1e0bbed46e980c88c1`**（证书 `e4b90a5f…`，内嵌 VCS `3833eb1a6`），`mapping-4.4.0.zip` 15,964,611 B；覆盖升级 artifact `18113417534` `status=passed`（0.2.4 v10→v125，仅 API35 x86_64 模拟器）；官网/README/镜像（88 条）与 `updates.json`（109 条）已同步。

## 1. 项目架构说明

RikkaM 是 Android（Kotlin / Jetpack Compose）AI 聊天客户端，包名 `com.rikkahub.mate`，minSdk 26（Android 8.0），targetSdk 37，支持 `arm64-v8a` 与 `x86_64` 双 ABI 通用包，九种语言（`values`、`values-zh`、`values-zh-rTW`、`values-ar`、`values-de`、`values-ja`、`values-ko-rKR`、`values-ru`、`values-th`）。

| 模块 | 路径 | 职责 |
| --- | --- | --- |
| `:app` | `app/src/main/java/me/rerere/rikkahub/` | UI（Compose）、聊天服务 `service/ChatService.kt`、聊天页 `ui/pages/chat/**`、设置 `ui/pages/setting/**`、数据层 `data/**`、数据库与备份、记忆、工作区、MCP/插件、Web API |
| `:ai` | `ai/src/main/java/me/rerere/ai/` | 供应商无关的请求/流式/工具/消息模型（`provider/**`、`core/**`、`ui/**`） |
| `:common` | `common/**` | 通用工具（QuickJS、文件、日志等） |
| `:workspace` | `workspace/src/**` | 工作区文件系统、SSH/终端等能力 |
| `web-ui` | `web-ui/**` | 内嵌 Web 控制台（已与上游分叉） |
| `scripts/` | 仓库根 | Python 契约测试（`test_*.py`，600+ 项）、发布/同步/审计脚本 |
| `docs/` | 仓库根 | 版本台账、审计、上游同步、设计、验收与交接文档 |

核心请求链路：`ChatVM.handleMessageSend` → `ChatService.sendMessage`（收件箱 `ConversationInbox`）→ `sendQueuedMessage` → `runTurn` → `ChatRequestFactory.createContext/createAgent/buildStep` → `runAgent(request)` 流式收集 → 会话状态回写 → `ChatMessage` → `Rm4MessageContent` 原生富媒体/Markdown 渲染。后台附加请求（标题、建议、记忆整理、压缩摘要、OCR）并行且与正文路径解耦，不新增默认模型请求。

数据安全基线：数据库损坏不再删库（仅 FTS 索引损坏时重建索引）；备份恢复带路径穿越/大小/去重校验；日志与诊断脱敏；无 `GlobalScope`/进程命令执行/动态库加载。

## 2. 插件与富媒体架构（4.4.0 P0 变更）

- 默认普通聊天：自然简洁 Markdown（公式/表格/代码照常），**不再**向系统提示词注入完整 `Rm4RichUiPrompt`。
- 富媒体聊天：统一本地工具 **`rich_media`**（`LocalToolOption.RichMedia`，`@SerialName("rich_media")`），模型按问题自主调用；工具返回的结构化文档经既有 `Rm4RichProtocol.validate` / `Rm4NativeRichMedia` 归一化与本地补全后，由 `Rm4RichDocumentsContent` 复用既有原生 Compose 组件本地渲染（共享参数、本地实时计算、全屏缩放、深色、200% 字号、语义布局）。
- 门控：仅当 `assistant.localTools` 含 `RichMedia` **且** 全局 `displaySetting.enableRichUi=true` **且** 模型具备 `ModelAbility.TOOL`（Provider 只对有 TOOL 能力模型下发工具定义）时进入模型上下文；`rich_media` 的 `systemPrompt` 为空串。
- 兼容：新增 opt-in「轻量声明式富媒体兼容模式」`displaySetting.richMediaDeclarativeCompat`（默认关闭，仅 `CHAT` 模型，注入稳定常量 `Rm4RichUiPrompt`）；历史消息里的 ` ```rm4-ui``` ` 围栏解析与渲染链路原样保留。
- 迁移：既有助手（`localTools` 非空且不含 `RichMedia`）一次性追加 `RichMedia`，主动清空工具列表的助手不追加；`Settings.richMediaToolMigrated` 保证幂等。
- 详细协议、字段、Token 对照：`docs/rm440/RICH_MEDIA_PLUGIN.md`、`docs/rm440/TOKEN_COMPARISON.md`、`docs/rm440/prompt_tokens.json`。

## 3. 上游同步说明

- 上游仓库：`https://github.com/rikkahub/rikkahub`；状态文件 `docs/upstream-sync-state.json`（last_review baseline `7a8a5516`，upstream head `a8857476`，本地 base `9cfdf2554`）。
- 4.4.0 区间 31 个提交：**port 6 / equivalent 1 / deferred 18 / not-applicable 6**。逐项分类、本地落点与未同步原因见 `docs/upstream/2026-12-28-rb31-classification.md`。
- 已移植：数据库损坏不删库 + FTS 仅重建索引（`a09e4dc5`）；S3 备份自定义路径（`8248807a`）；逗号小数点数值设置（`b9d50293`）；切换界面键盘残留（`ec23f9c3`）；diff 超长行崩溃（`ded60289`）；ChatGPT 会话头（`ee807994`）。
- 拒绝/延后原则：与 RM 自有功能/架构冲突（云沙箱、多工作区、MCP SDK 迁移、ChatGPT SIWC/注册链、web-ui、记忆导入导出、AnySearch、依赖升版等）记录原因不盲贴；上游 README 赞助商/导流按 `docs/NO_ADS_POLICY.md` 拒绝；版本号不随上游。
- 同步流程：审阅上游 tag/master 新提交 → 逐项分类（port/equivalent/deferred/not-applicable）→ 按本仓真实代码适配并补回归测试 → 输出 `docs/upstream/<date>-<tag>-classification.md` 并更新 `docs/upstream-sync-state.json` → 跑全量 Python 契约 → PR/CI 合并。月度审阅工作流见 `.github/workflows/upstream-review.yml`。

## 4. 构建与发布流程

- 本地环境约束：交付机内存约 3GB，**本地 `./gradlew` 全量构建会 OOM**；以 GitHub Actions CI 为编译与测试权威。本地可运行 Python 契约套件与静态检查。
- 版本一致性（`scripts/check_version_consistency.py`）：`app/build.gradle.kts` 的 `versionName`/`versionCode`、`.github/workflows/release.yml` 的 `VERSION`、`app/src/main/assets/updates.json` 顶部条目（`version`/`tag`/`prerelease=false`）、`docs/releases/<version>.md` 必须一致。
- 发布触发：PR 合入 `master` 且 `app/build.gradle.kts` 变化 → `RikkaM release` 工作流（preflight → 签名构建 → 0.2.4 覆盖升级验证 → 发布）自动执行；`publish` 前校验 `docs/perf/baseline.json` 的 `version` 必须为当前版本且用户版 Release 正文只能包含 `新增/优化/修复/其他` 四类（来源：`updates.json` 顶部条目，`scripts/user_release_notes.py`）。
- 发布后联动：`Sync README release block` 自动更新 README 与 `website/`（英文摘要取 `website/assets/release-translations.json` 的版本条目，缺失时回退通用英文）+ 部署 Pages；国内镜像由 release 工作流 SSH 同步并校验下载。
- 4.4.0 发布前检查清单（本轮已执行）：版本号/versionCode、`release.yml VERSION`、`updates.json` 条目（含四类正文）、`docs/releases/4.4.0.md`、`docs/perf/baseline.json`、`website/assets/release-translations.json` 英文条目、全量 Python 契约、PR CI 全绿。

## 5. 签名及升级机制

- 正式签名证书 SHA-256：`e4b90a5f274074e2d8dbfa4d68226c0941635b6792716b89fd805a2318f2c94a`（与历史正式版一致，release 工作流 `EXPECTED_CERT_SHA256` 校验，不得更换）。
- 包名 `com.rikkahub.mate` 永不变更；旧版可直接覆盖安装，历史数据库/设置/备份保持兼容。兼容旧更新器使用第二资产名（历史品牌前缀加 `-<version>.apk`，由发布脚本生成，与 `RikkaM-<version>.apk` 同字节同哈希）。
- 升级验证：release 工作流自动在 API35 x86_64 模拟器上执行 0.2.4(v10) → 当前版本原位覆盖升级，校验旧数据库 `databases/mate_liyu_v1.db` 与 sidecar/legacy 备份保留，输出 `signed-upgrade-data.json`；仅模拟器数据，不等同真机验收。
- 应用内更新：`updates.json`（内置）与 GitHub Release / 国内镜像 manifest（`https://8.133.167.195/updates/manifest.json`）双通道；更新器兼容新旧文件名与 SHA-256 校验。
- 签名密钥只存在于 GitHub Actions Secrets，不在仓库/日志出现；发布 job 使用 `persist-credentials: false`（RM-074）并校验 `SHA256SUMS.txt`/`APK_SIGNING.txt`。

## 6. 测试与验收说明

- Python 契约套件：`python3 -m unittest discover -s scripts -p 'test_*.py'`（4.4.0 交付时 **603 tests OK**；覆盖字符串九语言 parity、品牌、版本一致性、上游同步、审计修复覆盖 RM-072、富媒体插件/性能/UI/债务契约等）。
- Kotlin/JVM 单测与仪器化测试：由 CI（`.github/workflows/daily-build.yml` 等）在 PR/合并时运行；4.4.0 新增/更新了 `Rm4RichMediaToolTest`、`RichMediaToolMigrationTest`、`ChatMessageCotRichMediaTest`、`Rm4NativeRichMediaEnvelopeTest`、`ChatToolFactoryTruncationTest`、`Rm422LatencyTraceTest`、`MessageIndexCorruptionClassifyTest`、`AssistantDecimalParseTest`、`NavigatorPopTest`、`DiffViewTest`、`ChatGPTSessionHeaderTest`、`S3ConfigPrefixTest` 等。
- 验收证据归档：`docs/rm440/`（`AUDIT.md`、`DEBT_CLEANUP.md`、`PERF.md`、`TOKEN_COMPARISON.md`、`UI_I18N_AUDIT.md`、`RICH_MEDIA_PLUGIN.md`、`HANDOVER.md`）与 `docs/releases/4.4.0.md`。
- 不得伪造：当前环境无真实外部模型 API Key、无真机，未采集真实 TTFT/Token 账单/耗电/温升/无障碍朗读；本地只做 tiktoken 真实 BPE 分词对照与静态/契约验证。
- 验收口径：不得把模拟器结果、Agent 自审、静态审查冒充真机/人工/第三方审查；不得为过门禁删测试、降阈值或硬编码样例。

## 7. 安全问题处理流程

1. **漏洞报告**：按 `SECURITY.md` 走私下报告渠道，不在公开 Issue 贴可利用细节/密钥。
2. **分级**：P0（凭据泄漏/任意代码执行/任意文件读写/删库）/P1（鉴权绕过/隐私外泄/备份破坏）/P2（观察项）——参照 `docs/rm440/AUDIT.md` 台账格式登记（编号、位置、复现、根因、修复提交、验证证据、状态）。
3. **修复与回归**：每个修复必须带测试或 RM-072 合法豁免证据（`scripts/ci/rm072_exceptions.tsv`），修复提交须通过 `scripts/ci/audit_fix_coverage.py --strict`；不削弱门禁。
4. **发布前**：依赖审计（`dependency_audit`）、诊断脱敏（`check_diagnostic_redaction`）、品牌/无广告（`check_brand_consistency` / `NO_ADS_POLICY`）、模块边界（`check_module_boundaries`）等门禁必须通过。
5. **日志与遥测**：请求头/URL/正文默认脱敏或关闭；耗时诊断默认关闭，只存阶段毫秒与截断哈希；遥测匿名且不采集消息正文。
6. **已知 P2 观察项**（未改，见 `AUDIT.md`）：部分提供商 `baseUrl` 尾斜杠拼接双斜杠；`PreferencesStore` 设置 JSON 解码失败 `halt(1)` 快停；`QuickJSFetch` 未显式限制 URL scheme（OkHttp 拒绝 `file://`，回环/内网可达属预置扩展能力）。

## 8. 已知限制与未完成项（不得计为完成）

完整逐项见 `docs/rm440/AUDIT.md`、`docs/rm440/DEBT_CLEANUP.md`（D-020~D-062）、`docs/rm440/UI_I18N_AUDIT.md`、`docs/rm440/PERF.md`。摘要：

- **外部环境阻塞**：真实模型 API 多轮自然提问验收、真实 TTFT/生成速度/Token 账单、真机性能/耗电/温升/长期运行、多形态设备（折叠屏/平板/横屏）人工走查、TalkBack 真人朗读、九语言母语审校、独立第三方审查、真实视觉/OCR/生图/联网 Key、厂商 ROM/WebView 真机矩阵、跨应用无障碍真机取消、长上下文真实基准、GitHub 仓库改名（无 admin 权限）。
- **结构性/功能缺口**：记忆无答案盲测误召回 5/20（只命中实体类；本地词面/确定性向量上限，加严会误伤正常召回，按约束保留，见 `docs/memory/audit-410-fp-analysis.md`）；RM4 部分项 6 项、RM3 历史缺口（99 项代码完成待专项自动化证据、1 项开发中、4 项待真实环境）；4.2.x 留存 11 项（详见 `DEBT_CLEANUP.md` §5.3/§5.4）。
- **UI/i18n 剩余**：`UI_I18N_AUDIT.md` 的 D-03（助手详情）、D-04（Provider/语音配置）、D-06（工作区 SSH/终端）、D-07（记忆管理）、D-13（浏览器/自动化）等大批页面仍有硬编码中文未迁入九语言（本轮已收口文件预览、关于/更新/安装、聊天选模型提示、WebView、统计费用、文件列表触控/稳定 key；其余登记待专项）。
- **富媒体工具端到端**：`rich_media` 工具描述是否覆盖所有组件必需字段、真实 TOOL 模型能否稳定产出合法 blocks，尚未接真实模型验证；描述约 283 token（仅为旧协议段约 1/5.5），以真实验收为准。
- **耗时诊断**：`Rm422LatencyTrace` 已接入生产请求/解析/渲染链路且默认关闭，但无真实 API/真机数据，`PERF.md` 仅给出测量步骤与指标，不提供虚构毫秒数；解析/渲染层为无会话上下文的本地聚合轨迹。
- **观察项**：`AUDIT-440-001/002/003` 如上；`StartupBenchmarks.kt:103` 模板遗留 TODO（低优先）。
- **历史文档**：`DEBT_CLEANUP.md` D-063~D-071 列出 9 项过期/自相矛盾的历史文档（如 CHANGELOG 顶部 0.3.3-preview 段顺序、`3.0_IMPLEMENTATION_STATUS.md` 快照、`STANDALONE_BACKUP_ONLY.md`、`upstream-sync-state.json` deferred 口径、跟踪的旧二进制 `dist221/`、`tools/update-mirror/out/0.4.3.apk` 是否移出等），均保留历史原貌、待后续维护决策。

## 9. 后续维护指南

- **分支/PR**：开发分支 `feat/rm-<version>-*` / `work/rm-<version>-*` → Draft PR → CI 全绿 → 转 Ready → 合并 `master` → 版本变更自动触发 release 工作流。合并后如 CI 暴露 RM-072 历史证据缺口，按既有流程为修复型提交补真实测试映射（`scripts/ci/rm072_exceptions.tsv`），不得跳过审计。
- **发版前逐项检查**：见 §4 检查清单；`docs/perf/baseline.json` 必须更新版本；`updates.json` 正文只能有 `新增/优化/修复/其他` 四类；九语言键值必须齐备（`scripts/test_check_strings_parity.py`、`scripts/ci/check_rm4_i18n.py`）；版本一致性脚本通过。
- **代码规范**：Conventional Commits（中文正文，如 `feat(rm4):`/`fix(upstream):`/`fix(audit):`/`fix(i18n):`/`docs(rm440):`）；所有用户可见文案进 `strings.xml` 并补齐 9 个 locale；不得硬编码验收样例/学科；不得删历史记录/关闭记忆/降门禁。
- **数据库**：损坏处理按 `SQLiteConfiguration`/`MessageFtsManager`/`ConversationRepository` 的 `resetIfOnlyIndexCorrupt`/`withIndexRecovery` 路径；升级前备份仍由用户侧负责。
- **富媒体**：新增组件需同步 `Rm4RichProtocol`、`Rm4NativeRichMedia` 归一化、`Rm4RichRenderer` 渲染与 `rich_media` 描述/工具 schema，并更新协议测试与 `docs/rm440/RICH_MEDIA_PLUGIN.md`。
- **耗时诊断**：开发者选项开启 `enableLatencyTrace` 后可读取 `Rm422LatencyTrace.snapshot()`；拿到真实 API/真机后按 `docs/rm440/PERF.md` 采集 TTFT/首正文/生成速度/usage/阶段耗时。
- **上游同步**：定期 `git log` 对照 `docs/upstream-sync-state.json` 的 last_review，按 §3 流程分类、移植、补测、更新状态。
- **本地开发**：内存 <6GB 不要跑全量 Gradle；用 Python 契约 + 静态核对，推送分支借助 PR CI 验证编译与测试。

## 10. 本轮（4.4.0）交付文档索引

| 文档 | 内容 |
| --- | --- |
| `docs/releases/4.4.0.md` | 4.4.0 发布说明、构建/签名/升级/发布证据与限制 |
| `docs/rm440/RICH_MEDIA_PLUGIN.md` | 插件/工具调用式富媒体架构、schema、门控、迁移、Token 估算 |
| `docs/rm440/AUDIT.md` | 全仓审计清单、数据流、两轮问题台账与修复证据 |
| `docs/rm440/DEBT_CLEANUP.md` | 历史技术债务 D-001~D-071 逐项核实与分类 |
| `docs/rm440/PERF.md` | 4.4.0 链路性能审计、耗时诊断接线与测量方案 |
| `docs/rm440/TOKEN_COMPARISON.md` / `docs/rm440/prompt_tokens.json` | tiktoken 真实 BPE Token 对照 |
| `docs/rm440/UI_I18N_AUDIT.md` | UI/国际化/移动端体验审计矩阵、两轮修复与未修复清单 |
| `docs/upstream/2026-12-28-rb31-classification.md` | 上游 31 提交逐项分类报告 |
| `docs/upstream-sync-state.json` | 上游同步状态（last_review / items） |
| `docs/perf/baseline.json` | 4.4.0 性能基线状态（真机未复测） |
| `RM_RESUME.md` / `CHANGELOG_MATE.md` | 恢复摘要与用户更新日志（4.4.0 段） |