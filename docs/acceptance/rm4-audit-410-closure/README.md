# RikkaM 4.1.0 审计收尾验收证据（2026-12-25）

来源：提交 `9948788d8` 的 `CI build` run `51793441862`（`CI-instrumented-misc` 17851903797）、`RM4 release candidate` run `51793435189`（APK 17852158956 / 升级 17852755834）。全部为 Android API 35 x86_64 模拟器/Compose 宿主，不是真机、平板、折叠屏或真实外部模型 API 验收。

## 15 张原生富媒体截图（逐张目视审查）

- `plain-model-top.png` / `parameter-linked.png` / `table-formula.png`：无工具纯文本模型结果 `I = 3`；电阻 4→8 Ω 联动 `I = 1.5`；公式表格 `物理量/公式` 两列三行（电流、电压）实际进入视口且完整显示，末尾结果与本地计算卡片无重复标题。
- `streaming-pending.png`：流式阶段仅显示英文 `Generating interactive content...`，无半截 JSON 或中文占位。
- `english-subjects-top.png` / `english-chart.png`：英文操作标签 `Copy LaTeX`、`Copy result`、`Reset defaults`、`Calculation details`、`Zoom in`、`Chart details` 生效，无中文操作标签泄漏；图表轴标题/单位/图例与化学式渲染正常。
- `foldable-dark.png`：折叠屏深色宽度下函数图已完成采样并显示最终曲线，不再停留“采样计算中”占位。
- `tablet-light.png` / `landscape-light.png`：640dp/横屏宽约束下无横向重叠或遮盖；沿用测试 `Density(0.5f)` 构造，字号像素较小，不等同真实设备。
- `200font-dark.png`：200% 字号按钮换行（复制结果/恢复默认/计算详情）无重叠，底部仍有测试宿主系统导航栏 scrim。
- `chart-pie-colors.png` / `chart-donut-multiseries.png`：饼图/环形图三色区分、环形中心合计 100；多系列环与 75% 环形进度、已完成/剩余/总量标签正常。
- `chart-progress.png`：环形 75% + 线性进度 75%（#B45309 实绘）+ 分类柱状图 `一月/二月/三月` 与 `销量(件)`。
- `chart-categorical.png`：柱状图与折线图使用 `Q1/Q2/Q3` 分类轴，无无意义数字横坐标。
- `flow-table.png`：流程图三步与输入/结果卡片可见；原表格未在该帧视口内，已由单独的 `table-formula.png` 覆盖完整公式表格。

## 其他证据

- `APK-SHA256SUMS.txt`、`APK_SIZE.md`、`signed-upgrade-data.json`、`perf-summary.json`：与最终候选一致；APK 19,622,073 B，SHA-256 `453cf6bd741d58ddbcbbdfac6855d01a60cd2ed1735f84d9c34c1e667b674a23`；0.2.4(v10)→4.1.0(v120) 原位覆盖升级 passed；API35 模拟器 p99 150→150 ms、冷启动中位 2010→2185 ms、PSS 78,176→81,036 KB、janky 107/117→85/92（仅模拟器单轮，非真机耗电结论）。
- 本目录 15 张 PNG 与 4c208 候选截图逐字节相同（SHA-256 相同），因此逐张目视结论直接覆盖最终提交；最终截图由上下文修复前的同一 UI 代码生成，最终提交仅移除 ViewModel 构造参数中未再使用的 Context 字段，不影响界面。
- `parser-jvm-closure.txt`：同 harness 在 Gradle JVM 进程内结果（提示词 4550 字符；plain p50 2.17 ms、charts 6.22 ms、stream 1.72 ms）；与早先独立脚本进程不构成严格 A/B，仅作方向参考。

## 限制

截图来自 Compose 宿主/模拟器；真实外部模型 API、真机/平板/折叠屏人工走查、TalkBack、厂商 ROM、真实 PDF 语料、长期使用、聊天语义迁移与独立第三方审查均未验收。
