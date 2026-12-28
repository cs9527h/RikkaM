# RikkaM 4.2.2 验收记录（候选阶段归档（已于 2026-12-28 正式发布））

- 分支：`feat/rm-4.2.2-intelligent-reading`；版本 `4.2.2 / versionCode 124`；PR [#878]（已合并）(https://github.com/cs9527h/RikkaM/pull/878)。
- 代码与测试证据提交：`7b56fd5087139fd2af03d5da9531e40ab1bd1996`；主 CI run [`52228464329`](https://github.com/cs9527h/RikkaM/actions/runs/52228464329) **7/7 job 全部 success**（Build, test and lint / Instrumented tests / guards / misc / pr-only gates / Commit is still the tip / Scope changed paths）。
- 候选构建提交：`31de8c73a…`，相对 `7b56fd508` 仅修改 `scripts/ci/rm4_release_candidate_trigger.txt` 用于触发 `RM4 release candidate`，生产代码、资源、Gradle 与签名配置完全一致。
- 状态：PR #878 已合并（合并提交 `d752298d8`），**RikkaM 4.2.2 已于 2026-12-28T06:30:46Z（北京时间 14:30:46）正式发布**；发布流水线 run `52234576489` 四 job 全 success；未启动 4.2.3，4.2.1 已发布资产/官网/镜像未被候选阶段改动。
- 正式包：`RikkaM-4.2.2.apk` / `Rikkahub-M-4.2.2.apk` **19,676,649 B**，SHA-256 **`0fc7ed1153b755800a095f7c53618fce7000a310b91eb6522f7975f1ae6761f6`**，内嵌 VCS revision `d752298d8`；`mapping-4.2.2.zip` 15,946,486 B / SHA-256 `fd5bf2fa9c47ee3001b60d317d08c754c7b7c95d0a9d597bb3bcff4015cef1c9`；0.2.4→4.2.2 覆盖升级 artifact `18027318128` **passed**（仅 API35 x86_64 模拟器）。正式包与候选包哈希不同（候选仅作历史证据，见第 5 节）。
- 同步：Sync README run `52240137443` success（commit `f860b4b9f`）、Pages run `52240185391` success；中英文官网、README、国内镜像（87 条）均显示 4.2.2 / 19,676,649 B / `0fc7ed11…`，本地下载 GitHub 与镜像双版本名 APK 逐字节一致。
- RM-072：合并后暴露 `4227cf0f5` 缺口，提交 `7ccc08b98` 以 `Rm4IncrementalParseCacheTest.kt`、`scripts/test_rm422_intelligent_reading_contracts.py` 补真实证据映射；Regression evidence run `52234833927` success，本地 `--strict` PASS（142 个修复型提交均带测试或豁免）。

## 1. 提示词 Token 对照（真实 BPE 分词）

数据源：`docs/rm422/prompt_tokens.json`（脚本 `scripts/rm422_prompt_token_report.py`，tiktoken 0.14.0）。

| 项 | 4.2.1（before） | 4.2.2（after） | 变化 |
|---|---|---|---|
| 字符数 | 4900 | 3465 | −29.3% |
| cl100k_base tokens | 2783 | 1914 | **−31.23%** |
| o200k_base tokens | 2279 | 1576 | **−30.85%** |

口径：两种编码均落入 30%–50% 目标区间下沿；保留了“无工具纯文本模型同样使用协议”“即使省略 outputs”“行内公式或独立公式块”等旧测试与兼容所需规则；既有 `Rm4RichUiPromptTest` 等断言全部通过。不同厂商分词器结果可能不同。

## 2. 12 题自然提问固定输出渲染截图（逐张目视审查）

来源：主 CI run `52228464329` 的 `CI-instrumented-misc` artifact（ID `18024316482`），`Rm422NaturalQuestionAcceptanceTest.naturalQuestionsRenderThroughProductionPipelineWithoutPromptHints` 在 API35 x86_64 模拟器上经生产管线 `Rm4NativeRichMedia.prepare` + `Rm4RichProtocol.parse` → `Rm4MessageContent` 渲染并截图。12 张全部生成且测试通过（0 failure / 0 error）；归档于 `docs/acceptance/rm422/screenshots/`。

这组证据验证的是**固定模型输出在客户端生产渲染管线下的呈现**；真实模型在“工具关闭 / 普通 CHAT / 新会话 / 无提示词”条件下的 12 题生成质量验收因无 API 凭据**未完成**（见第 6 节）。

| 文件（`rm422-natural-*`） | 问题 | 画面实际内容（目视） | 结论 |
|---|---|---|---|
| `01-rm422-q01.png` | 教我节点电压法 | 正文 + 阶段组件（步骤芯片 1 选定参考节点 / 2 列写 KCL 方程 / 3 代入电导并求解、阶段 1/3 说明、上一阶段置灰 / 下一阶段）+ 公式 `(U_s−V_n)/R_1=V_n/R_2`（全屏、编号 `node-eq`、复制）+ 下接“分压电路节点电压”本地计算模块（底部） | 通过 |
| `02-rm422-q02.png` | 从零开始教我一阶微分方程 | 正文 + 公式 `dy/dx=f(x)g(y)` + 阶段组件（1 分离变量 / 2 两侧积分 / 3 代入初值、阶段 1/3 推导公式）+ 指数增长型示例 `dy/dx=ky ⇒ y=y_0e^{kx}`（全屏入口） | 通过 |
| `03-rm422-q03.png` | 解释正态分布 | 正文 + 概率密度公式 + “正态分布 PDF 与 CDF”科学绘图：μ=0、σ=1 双滑块与 PDF 钟形曲线 / CDF 曲线 | 通过 |
| `04-rm422-q04.png` | 帮我理解供给与需求 | 正文 + “价格与供需量对照”表（价格/需求量/供给量，10/80/20 … 40/20/80，含全屏查看）+ 表图联动（需求量/供给量切换）柱状图 + 底部“需求与供给曲线”标题（曲线本体在视口下方） | 通过（曲线本体未入镜，由测试断言覆盖） |
| `05-rm422-q05.png` | 比较几种常见排序算法 | “常见排序算法比较”表（冒泡/快速/归并/堆排序 × 平均时间/最坏时间/空间）+ 全屏查看 + “选型要点”三列（小规模 / 大规模 / 需要稳定） | 通过；第 4 列（稳定性）在 320px 视口右缘未完整显示，需“全屏查看”（见第 6 节） |
| `06-rm422-q06.png` | 解释光合作用 | 正文 + 阶段组件（1 光反应 / 2 暗反应、阶段 1/2 说明）+ “总反应”提示块（二氧化碳 + 水 → 有机物 + 氧气） | 通过 |
| `07-rm422-q07.png` | 帮我制定一个月的学习计划 | “四周学习计划”时间线（第 1–4 周：基础 / 练习 / 应用 / 复盘）+ “每周安排”表（周次 / 重点任务 / 产出） | 通过 |
| `08-rm422-q08.png` | 什么是复利？ | 正文 + 复利终值公式 + “复利终值与利息”本地计算：本金 1000 元 / 年利率 0.1 / 年数 3 三个滑块 + 结果 `F = 1331 元`、`I = 331 元` | 通过 |
| `09-rm422-q09.png` | 帮我分析这组数据 | 样例月度数据表（1–6 月：18/22/25/31/28/35，含全屏查看）+ 表图联动“数值”柱状图 | 通过（样例数据仅作渲染验收） |
| `10-rm422-q10.png` | 帮我写一封请假邮件 | 纯文本邮件（“尊敬的老师：…学生：李明”），无协议组件、无 JSON 泄漏 | 通过 |
| `11-rm422-q11.png` | 解释电容的作用 | 正文 + 公式 `Q=CV, W=½CV²` + “电容电荷与储能”本地计算：C=10 µF、U=12 V 滑块 + 结果 `Q = 120 µC`，下方 `W = 720 µJ` 部分被 320×640 视口底部裁切 | 通过（`W = 720 µJ` 由测试文本断言确认） |
| `12-rm422-q12.png` | 你好 | 纯文本“你好！有什么我可以帮你的吗？”，无协议组件 | 通过 |

测试断言补充：协议题 `parse.errors` 为空、内部 JSON 键（`"blocks"`/`"version"`）不暴露；科学绘图等待“采样计算中…”占位消失；q01/q08/q11 的本地计算数值与单位（`V_n = 8 V`、`F = 1331 元`、`I = 331 元`、`Q = 120 µC`、`W = 720 µJ`）存在。

## 3. 4.2.1 vs 4.2.2 截图对照（回归确认）

- 4.2.1（before）：`docs/acceptance/rm421/screenshots/`（4.2.1 最终验收归档）。
- 4.2.2（after）：同一测试场景在 4.2.2 生产代码上重跑，归档于 `docs/acceptance/rm422/screenshots/rm421-*.png`（来自 artifact `18024316482`）。
- 并排图：`docs/acceptance/rm422/compare/`，由上述 PNG 拼接，左 4.2.1 / 右 4.2.2。

| 对照图 | 场景 | 目视结论 |
|---|---|---|
| `compare-formula.png` | 长公式与全屏入口 | 分式/根式/积分/求和完整显示，“全屏”入口保留；4.2.2 去除厚重卡片容器后公式与正文更连贯，无裁切或溢出 |
| `compare-result-controls.png` | 结果与参数控件（完整阅读表面顶部） | 4.2.1 归档的 `rm421-01` 与 `rm421-10` 两张文件字节相同（同一顶部视口）；4.2.2 该视口截图与 4.2.1 字节一致，说明 4.2.2 未破坏 4.2.1 的结果/控件布局（P=14.4 W 等原本 ≤4 位有效数字，新格式阈值下显示不变） |
| `compare-stages.png` | 阶段组件（横屏 320×200 容器） | 4.2.1 已知构图限制：只截到长公式尾部；4.2.2 仍为同一区域（截图锚点未变），阶段功能由 q01/q02/q06 截图与测试断言覆盖 |
| `compare-long-answer.png` | 长回答 / 代码 / 写作 | 正文、代码块（复制）、写作草稿与本地草稿提示与 4.2.1 一致，无回归 |
| `compare-normal-dist.png` | 正态分布/统计学示例场景 | 4.2.1 与 4.2.2 渲染一致，无回归 |

说明：4.2.2 的视觉变化集中在普通公式去卡片化、正文↔组件语义间距、数值格式（≥5 位有效数字/工程前缀）与公式长按查看器；这些在静态截图里差异细微，主要由单测与 12 题固定输出截图证明。未做 4.2.1 vs 4.2.2 的模拟器滑动帧率 / 冷启动 / PSS 严格 A/B（见第 6 节）。

## 4. 自动化测试证据

- **主 CI** run `52228464329`（head `7b56fd508`）：7 个 job 全部 success，含 `Build, test and lint`、`Instrumented tests`、`Instrumented tests (guards)`、`Instrumented tests (misc)`、`Instrumented tests (pr-only gates)`。
- **JVM 单测**（artifact `CI-unit-results` ID `18021734881`，`testGithubDebugUnitTest` XML）：
  - `Rm4RichProtocol422Test` 6 / 0 fail / 0 error（别名归一化与旧全名兼容）
  - `Rm422DisplayFormatTest` 4 / 0 / 0（4 位默认、SI 前缀阈值、全精度）
  - `Rm422LatencyTraceTest` 8 / 0 / 0（有界轮次、SHA-256 截断、无敏感内容、默认关闭）
  - `Rm4IncrementalParseCacheTest` 4 / 0 / 0（稳定前缀复用、未闭合重解析、等价性）
  - `Rm4DisplayFormatTest` 5 / 0 / 0（更新后的有效数字/工程格式期望）
- **仪器化（misc）**：artifact `CI-instrumented-misc` ID `18024316482`，`rm4-surface/screenshots/` 共 67 张 PNG，含 `rm422-natural-01..12` 全部 12 张自然提问截图与 4.2.2 上重跑的 `rm421-01..16` 回归截图；`Rm422NaturalQuestionAcceptanceTest` 通过。
- **Python 契约套件（本地，最终复查）**：`python3 -m unittest discover -s scripts -p 'test_*.py'` → **549 tests OK**（0 failure / 0 error，74.2 s），包含 `test_rm422_intelligent_reading_contracts.py`（8 组：提示词 Token 降幅与必要规则、别名归一化、增量缓存、公式自然融入、数字格式、延迟诊断默认关闭无敏感信息、版本 4.2.2/124、12 题语料与验收边界）。

## 5. 候选阶段签名 APK（历史证据，不冒充正式包）

| 字段 | 值 |
|---|---|
| 候选运行 | `RM4 release candidate` run [`52231436370`](https://github.com/cs9527h/RikkaM/actions/runs/52231436370)，`Build signed RM4 candidate` **success**；候选阶段该 run 的 `Verify signed in-place upgrade from 0.2.4` 尚未确认（仅候选历史证据）；正式发布的 0.2.4→4.2.2 覆盖升级已由 run `52234576489` 的 artifact `18027318128` 确认 `status=passed`，见顶部。 |
| Artifact | `RM4-release-candidate-apk` ID `18024034131` |
| 文件 | `RikkaM-4.2.2.apk`（本地归档 `/tmp/cand18024034131/RikkaM-4.2.2.apk`） |
| 大小 | **19,676,649 B**（上限 25,000,000 B；4.2.1 正式版 19,672,757 B，+3,892 B） |
| SHA-256 | `721bab5f3ce01ca2f56531bd9c410e6694ff0548f09a1786061664545f6f0c42`（独立 `sha256sum` 与 `SHA256SUMS.txt` 一致） |
| 包名 / 版本 | `com.rikkahub.mate` / `4.2.2` / versionCode `124` |
| SDK / ABI | minSdk `26`，`arm64-v8a` + `x86_64` |
| 签名 | V2 通过，证书 SHA-256 `e4b90a5f274074e2d8dbfa4d68226c0941635b6792716b89fd805a2318f2c94a`（与正式版一致） |
| 内嵌 VCS | `31de8c73aeb4d2cbde8196904bf3a87813a7da39`（相对 `7b56fd508` 仅候选触发文件） |
| 归档校验 | `docs/acceptance/rm422/APK-SHA256SUMS.txt`、`APK-SIGNING.txt`、`APK-SIZE.md` |

说明：本表为候选阶段签名包（run `52231436370`，内嵌 VCS `31de8c73a`）历史证据，不冒充正式发布资产；正式包与覆盖升级见顶部及 `docs/releases/4.2.2.md`。

## 6. 未完成 / 阻塞项（不得计为完成）

1. **真实模型 API 12 题自然提问验收**：无真实 API Key，未验证模型自主选型、组件自然度、冗余度、提示词依赖；固定输出渲染验收不能替代。
2. **真实模型 API 响应耗时与 Token 账单对照**：TTFT、首正文 token、生成速度、单轮输入/输出 token 与成本均未测量；`docs/rm422/LATENCY_ANALYSIS.md` 中相关段落已标【未测量】。
3. **`Rm422LatencyTrace` 尚未接入生产请求/流式链路**：仅交付默认关闭的纯模型与单测（`docs/rm422/remaining-issues.md` 已记录），未做真实请求打点验证。
4. **真机性能 / 耗电 / 长期运行**：未测；`docs/perf/baseline.json` 标注 `measured=false`、`physicalDeviceStatus=unmeasured_for_4.2.2`。
5. **4.2.1 vs 4.2.2 模拟器 A/B（冷启动 / 滑动帧率 / PSS）**：未做严格同机对照，不编造数字。
6. **截图构图与小屏适配限制**：q04 的供需曲线本体在视口下方；q11 底部 `W = 720 µJ` 部分被 320×640 视口裁切（断言通过）；q05 第 4 列在 320px 视口右缘被裁切（有全屏查看入口）；`compare-stages` 沿用 4.2.1 横屏截图锚点问题。均为截图/窄屏适配限制，非本轮新增生产缺陷，但记入后续排版优化。
7. **独立第三方审查、TalkBack 人工走查、九语言人工走查、MP4 录屏**：未做；全部截图与审查由本 Agent 自审。