# RikkaM 4.2.2 — 轻量化原生富媒体与智能阅读体验升级（已正式发布）

> 基线：4.2.1 正式 master `e5cab84c3`（发布提交 `ede1deed1`，正式 APK 19,672,757 B / SHA-256 `4ce8b8e4…`）。
> 分支：`feat/rm-4.2.2-intelligent-reading`；版本 `4.2.2 / versionCode 124`；PR #878 合并提交 `d752298d8`。
> **状态：已正式发布稳定版 v4.2.2（2026-12-28T06:30:46Z / 北京时间 14:30:46）；发布流水线 run `52234576489` 四 job 全 success；正式 APK 19,676,649 B / SHA-256 `0fc7ed1153b755800a095f7c53618fce7000a310b91eb6522f7975f1ae6761f6`。未启动 4.2.3，未改动 4.2.1 已发布资产/官网/镜像。**


## 1. 交付范围与状态

| 工作项 | 交付物 | 状态 |
| --- | --- | --- |
| 提示词治理（目标 30–50% Token 降幅） | `Rm4RichUiPrompt.kt`、`scripts/rm422_prompt_token_report.py`、`docs/rm422/prompt_tokens.json`、`TOKEN_COMPARISON.md` | 已完成：cl100k_base 2783→1914（−31.23%），o200k_base 2279→1576（−30.85%），真实 BPE 分词计数 |
| 轻量协议别名与默认省略 | `Rm4NativeRichMedia.kt` 别名归一化、`Rm4RichProtocol422Test.kt` | 已完成（旧全名完全兼容） |
| 流式增量解析缓存 | `Rm4IncrementalParseCache.kt`、`Rm4IncrementalParseCacheTest.kt`，接入 `Rm4MessageContent` | 已完成（逐帧结果与原生 prepare 等价测试） |
| 流式渲染复用与语义间距 | `Rm4RichRenderer.kt`：段级 `remember`、流式跳过一致性检查、正文↔组件 8dp 档语义间距 | 已完成 |
| 公式自然融入正文 | `MathBlock.kt`：去厚重卡片、短公式无按钮、长公式轻量全屏、全部公式长按查看器（复制/源码/缩放） | 已完成 |
| 智能数字格式 | `Rm4DisplayFormat.kt`：默认 4 位有效数字、SI 单位前缀、完整精度查看/复制 | 已完成（例：7.059 V、2 A、2 µA、14.4 W） |
| 响应链路耗时诊断 | `Rm422LatencyTrace.kt` 本地追踪纯模型、`docs/rm422/LATENCY_ANALYSIS.md` 源码级审计 | 模型与审计已完成；真实模型 API 毫秒实测**未完成（无 API 凭据）** |
| 自然提问 12 题验收 | `scripts/rm422_natural_questions.json`、`Rm422NaturalQuestionAcceptanceTest.kt`、`NATURAL_QUESTIONS.md` | 固定输出渲染验收已完成：主 CI misc 通过，12 张截图归档 `docs/acceptance/rm422/screenshots/` 并逐张目视审查；**真实模型生成验收未完成（无 API 凭据，阻塞）** |
| 4.2.1 vs 4.2.2 性能对照 | `docs/acceptance/rm422/README.md`、`TOKEN_COMPARISON.md` | 提示词 Token 真实 BPE 对照完成（−31.23% / −30.85%）；5 组截图对照完成；**未做同机模拟器滑动帧率/冷启动/PSS 严格 A/B 与真实 API 耗时测量** |
| 正式发布 / 覆盖升级 / 截图对照 | `docs/acceptance/rm422/README.md`、`docs/releases/4.2.2.md` | 正式发布 run `52234576489` 四 job 全 success；正式 `RikkaM-4.2.2.apk` 19,676,649 B / SHA-256 `0fc7ed11…`（内嵌 VCS `d752298d8`）；0.2.4→4.2.2 覆盖升级 artifact `18027318128` passed；官网/README/镜像已同步；候选阶段主 CI `52228464329` 7/7，12 题 + 16 张 4.2.2 回归截图已归档 |

## 2. 约束保持

- 包名 `com.rikkahub.mate`、正式签名、minSdk 26、targetSdk 37、`arm64-v8a x86_64`、九语言与历史数据兼容不变。
- 不新增默认模型请求次数；不关闭/强制降低模型思考；不硬编码学科/样例分支；不降低任何门禁；无广告/匿名遥测不变。
- 提示词保持稳定常量，不随轮次累积；历史富媒体消息原样兼容保留。
- 候选阶段未改动 4.2.1 的已发布 Release 资产、官网页面、国内镜像；正式发布后仅将官网/README/镜像/应用内更新指向 4.2.2，4.2.1 历史资产保持不变。
- 正式发布前修复 RM-072 合并后缺口：`scripts/ci/rm072_exceptions.tsv` 为 `4227cf0f5` 补充真实测试证据（`Rm4IncrementalParseCacheTest.kt`、`scripts/test_rm422_intelligent_reading_contracts.py`），提交 `7ccc08b98`；Regression evidence run `52234833927` success，`--base v2.5.0 --strict` 142 个修复型提交全部通过。

## 3. 验收口径

- 本机静态门禁 + Python 契约测试 + 新增 JVM 单测在本地运行；Kotlin 编译/单测/仪器化测试/签名候选 APK 以 GitHub Actions 结果为准（本机 3GB 内存无法稳定跑 Gradle）。
- `docs/rm422/NATURAL_QUESTIONS.md` 明确区分「固定输出在生产管线下的渲染验收」与「真实模型 API 关闭工具的 12 题自然提问验收」；后者没有真实 API 凭据，状态为阻塞/未完成，不计为完成。
- 图片/性能证据：4.2.1 归档截图位于 `docs/acceptance/rm421/screenshots/`；4.2.2 自然提问 12 张与 4.2.2 回归 6 张由主 CI `CI-instrumented-misc`（artifact `18024316482`）生成并归档到 `docs/acceptance/rm422/screenshots/`，并排对照在 `docs/acceptance/rm422/compare/`。
- 本地完整 Python 契约套件最终复查：`python3 -m unittest discover -s scripts -p 'test_*.py'` → **549 tests OK**。

## 4. 文件索引

- `docs/rm422/TOKEN_COMPARISON.md` / `prompt_tokens.json`：4.2.1 vs 4.2.2 提示词 Token 对照。
- `docs/rm422/LATENCY_ANALYSIS.md`：请求→解析→渲染链路耗时分解、逐项问题核实与优化定位。
- `docs/rm422/NATURAL_QUESTIONS.md`：12 题自然提问固定输出语料与验收边界。
- `docs/rm422/remaining-issues.md`：未完成项、阻塞项与待真实验收项（不得视为完成）。
- `docs/acceptance/rm422/README.md`：12 题截图、5 组前后对照、单测/契约证据与候选 APK 归档。
- `scripts/test_rm422_intelligent_reading_contracts.py`：4.2.2 源码级契约守卫。
