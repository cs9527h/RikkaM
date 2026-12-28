# RikkaM 4.2.2 未完成项与阻塞项（不得计为完成）

> 当前状态：**已正式发布稳定版 v4.2.2**（2026-12-28T06:30:46Z，PR #878 合并提交 `d752298d8`，发布 run `52234576489` 四 job 全 success）；未启动 4.2.3。以下外部验收项仍未完成，不得虚报通过。

## 阻塞项（缺少真实环境条件）

1. **真实模型 API 多轮自然提问验收（关闭所有工具、普通 CHAT 模型、新建会话、仅输入 12 个自然问题）**
   - 阻塞原因：当前环境未配置任何真实外部模型 API Key。
   - 已做：`scripts/rm422_natural_questions.json` 语料 + `Rm422NaturalQuestionAcceptanceTest` 固定输出渲染验收（生产解析+渲染管线）。
   - 判定：固定输出测试只验证“如果模型这样回答，客户端呈现是否正确”，**不是**模型自主选型/自然度/冗余度验收；真实模型生成验收保持未完成。
2. **4.2.1 vs 4.2.2 真实模型响应耗时与 Token 账单对照（TTFT、首正文 Token、生成速度、单轮输入/输出 Token 与成本）**
   - 阻塞原因：无真实 API 凭据与可复现的模型供应商配置。
   - 已做：提示词块级真实 BPE Token 对照；`Rm422LatencyTrace` 本地阶段打点模型与源码级审计（`LATENCY_ANALYSIS.md` 全部标注未测量段）。
3. **真机性能/耗电/长期运行复测**
   - 仅能在 API35 x86_64 模拟器上做候选回归；真机数据保持未测量（`docs/perf/baseline.json` 已标注 `unmeasured_for_4.2.2`）。

## 已取得证据（2026-12-28，候选阶段）

4. **主 CI 全绿**：run `52228464329`（head `7b56fd508`）7/7 job success：Kotlin 编译、JVM 单测（含 `Rm4RichProtocol422Test` 6、`Rm422DisplayFormatTest` 4、`Rm422LatencyTraceTest` 8、`Rm4IncrementalParseCacheTest` 4、`Rm4DisplayFormatTest` 5，均 0 fail/0 error）、仪器化（含 `Rm422NaturalQuestionAcceptanceTest`）、guards、misc、pr-only gates。
5. **截图与对照**：misc artifact `18024316482` 产出全部 12 张 `rm422-natural-*.png` 与 4.2.2 重跑的 16 张 `rm421-*.png`；归档 12 张自然提问 + 6 张回归截图至 `docs/acceptance/rm422/screenshots/`，5 组 4.2.1 vs 4.2.2 并排对照在 `docs/acceptance/rm422/compare/`；已逐张目视审查，记录 q04 曲线在视口下方、q11 底部 `W=720 µJ` 部分裁切、q05 第 4 列 320px 视口右缘裁切（有全屏查看）、`compare-stages` 沿用 4.2.1 截图锚点问题。
6. **Python 契约**：本地完整 `unittest discover` → 549 tests OK。
7. **正式发布与覆盖升级（已完成）**：发布 run `52234576489` 四 job 全 success；正式 `RikkaM-4.2.2.apk` / `Rikkahub-M-4.2.2.apk` **19,676,649 B** / SHA-256 **`0fc7ed1153b755800a095f7c53618fce7000a310b91eb6522f7975f1ae6761f6`**，`mapping-4.2.2.zip` 15,946,486 B / SHA-256 `fd5bf2fa9c47ee3001b60d317d08c754c7b7c95d0a9d597bb3bcff4015cef1c9`，V2 证书 `e4b90a5f…`，`com.rikkahub.mate` 4.2.2/124、minSdk 26、targetSdk 37、`arm64-v8a x86_64`，内嵌 VCS `d752298d8`；覆盖升级 artifact `18027318128` `status=passed`，0.2.4(v10)→4.2.2(v124)，旧 DB `b159a950…`、sidecar/legacy 备份 `409a09a1…` 保留（仅 API35 x86_64 模拟器）。正式包同机 0.2.4 基线模拟器数据：冷启动中位 2085→2022 ms、PSS 76,108→78,327 KB、p99 150→200 ms；非真机、非 4.2.1 A/B。
8. **RM-072 合并后缺口（已完成修复）**：合并提交 run `52234576468` 失败于 `4227cf0f5`；提交 `7ccc08b98` 已用 `Rm4IncrementalParseCacheTest.kt` 与 `scripts/test_rm422_intelligent_reading_contracts.py` 真实证据补证，run `52234833927` success，本地 `--strict` PASS（142 修复提交全部覆盖）。
9. **官网/README/镜像/应用内更新同步（已完成）**：Sync README run `52240137443` success（commit `f860b4b9f`）、Pages run `52240185391` success；中英文官网、README、国内镜像（87 条）均显示 4.2.2 / 19,676,649 B / `0fc7ed11…`，本地下载 GitHub 与镜像双文件名 APK 逐字节一致。GitHub Release 正文候选期文案已仅修正文案（资产哈希不变）；APK 内嵌 `updates.json` 与镜像 manifest 保留发布时文案，不重建已发布 APK。

## 仍未完成项

10. **`Rm422LatencyTrace` 尚未接入生产请求/渲染链路**：本版本仅交付默认关闭的纯模型与单测；接线点已在 `LATENCY_ANALYSIS.md` 标注，需在真实设备/API 联调时接入并验证零敏感信息与可关闭性。
11. **未做 4.2.1 vs 4.2.2 同机模拟器滑动帧率/冷启动/PSS 严格 A/B**：仅完成提示词 Token 真实 BPE 对照与截图回归对照；不编造性能数字。
12. **小屏/截图构图限制**：见第 5 条，属排版/截图限制，后续可优化表格极窄屏横向适配与验收截图滚动锚点。

## 已知限制

- 提示词 Token 降幅（cl100k 31.23% / o200k 30.85%）位于目标区间（30%–50%）下沿：优先保留必要协议/安全/兼容规则，不为凑比例删减；以 tiktoken 两种编码实际计数，不同厂商数据可能不同。
- `displayMode` 与字号放大、极窄屏下，新公式查看器与自然提问 12 题截图的构图需以 CI 仪器化实跑结果为准。
- 历史助手消息中的 `rm4-ui` 围栏 JSON 仍原样保留在上下文中（4.2.1 兼容与消息还原要求）；是否以及如何折叠需先有真实请求 Token 对照再决策，本版本未改动。
