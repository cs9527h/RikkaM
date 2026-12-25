# 4.1.0 独立复核

以 Draft [#873](https://github.com/cs9527h/RikkaM/pull/873) 的 fcbb89091 为起点，上一版代码为 6911f23c7。未修改正式版、镜像、版本码、签名、数据库结构和遥测策略。按独立故障场景计数，同一原因的多个测试输入计一次。P1 表示可能丢失数据、耗尽资源、泄露隐私或误报计算结论。P2 表示展示或交互受损。该清单限于本次检查范围。

## 修复与复现

|级别|提交与生产文件|输入与影响|回归入口|
|---|---|---|---|
|P1|e8f31a4 PendingRestore.kt|已有 skills 子目录与恢复文件同名，会移走整个目录。现在检查目标与中断暂存目录，冲突回滚|PendingRestoreTest|
|P1|2e07fbc RequestLog.kt|Debug 构建默认构造并记录请求正文和流式内容，现默认关闭两条路径|RequestLogTest|
|P1|0008e03 Rm4NativeRichMedia.kt|原生 JSON 解码前缺少深度约束，深嵌套影响历史消息打开|Rm4NativeRichMediaTest|
|P1|0008e03 同上|不齐整表格按最宽行补齐导致内存放大，超限保留正文|同上|
|P1|0008e03 同上|未知 LaTeX 命令被剥离后参与计算，现保留公式|同上|
|P2|0008e03 同上|普通 JSON 包含 blocks 时可能被丢弃，未闭合公式会吞掉后续围栏|同上|
|P2|0008e03 同上|未闭合计算块流式阶段过早计算，现等闭合或停止|同上|
|P1|d275d5f Rm4ChartEngine.kt|无解进度表达式、无效分母、相互矛盾的已完成量会显示虚假进度，现返回错误|Rm4ChartEngineTest|
|P1|d275d5f Rm4RichProtocol.kt|负切片被悄悄过滤、总量溢出，现拒绝无效分布|同上|
|P2|d275d5f Rm4RichRenderer.kt|极小扇区被强制扩大，可能覆盖相邻扇区。限制间隙并移除最小角。缓存配色并按完整块更新测验与写作状态|需触控与小扇区目检|
|P1|da550e7 Rm4Science.kt、Rm4ScienceOperations.kt|十进制指数导致展开与对齐成本无界，逐步限制精度和标度|Rm4ScienceLimitsTest|
|P1|da550e7 Rm4RichProtocol.kt、Rm4Science.kt|中间溢出后倒数误报为零，复数零的负次幂误报成功|同上|
|P1|da550e7、f8b2aef Rm4Science.kt|极端复数除法、正态分布、微量回归的精度错误|同上|
|P1|f8b2aef Rm4Science.kt|嵌套多项式幂导致高阶展开，卷积前限制次数|同上|
|P1|b0dc0eb Rm4Interactive.kt|递归 SVG 在构造 DOM 之前无深度门禁，现限制 32 层与 1024 个元素|Rm4InteractiveTest|
|P2|b0dc0eb、9ed2426 Rm4Interactive.kt|渐变和裁剪标签大小写丢失，部分 Android 解析器不支持 Xerces 选项。保留规范名称，解析前拒绝 DTD，解析器拒绝外部实体|Rm4InteractiveTest、Rm4NativeRichMediaAcceptanceTest|

## 调用链与边界

- ChatRequestFactory 在 enableRichUi 且模型为 CHAT 时追加 Rm4RichUiPrompt，不依赖工具开关。ChatMessage 判断分段，Rm4MessageContent 按正文和流式状态准备原生内容，进度表达式直接使用本地求值器。该检查不证明各供应商都接受或遵循提示词。
- 检查 Rm4LocalOcrEngine 的 WebView 文件访问、内容访问、混合内容、请求过滤、取消及本地服务清理。未完成所有设备和外部网络的端到端验证。
- 复查 docs/acceptance/rm4-native-410 中 14 张旧截图，折叠屏仍为等待帧，英文示例混入中文，低密度横屏不能代表真实设备。旧截图仅作基线。
- 历史 6911f23c7 的 19,621,477 B、签名与升级记录仅适用于旧候选。首轮 99a2855 的 [CI](https://github.com/cs9527h/RikkaM/actions/runs/51774465917) 和 [候选](https://github.com/cs9527h/RikkaM/actions/runs/51774459448) 不覆盖后续多项式与 SVG 修复。
- 仍需独立验收真实模型、多轮导入导出和分支状态、各类科学图的误差与交互、长会话帧耗和耗电、九语与辅助功能、厂商设备、OAuth 刷新、知识库、上传下载及供应链。RM3-001 与 075 保留既有自动化结论及限制，020、079、114、115、120 继续跟踪。未修改历史 120/114 项状态。

## 首轮回归

- 16 个问题场景（P1 共 12 项，P2 共 4 项），另有一项 P3 测试数据过期。此处记录的是修复范围，不代表通过验收。
- 备份独立 JVM 修复前 11 项中 1 失败，修复后 11/11 通过。科学计算独立 JVM 修复前 5/5 失败，最终含多项式边界 6/6 通过。Kotlin 2.4.21、JUnit 4.13.2、JRE 21。独立运行仅编译目标源码与必要依赖。
- 99a2855 的 app 单测 2954 项中 1 失败、1 跳过。Rm4NativeRichMediaTest.kt 的普通 invoice JSON 因 blocks 字段被错误分段。e5066de 收紧 JSON 识别并保留断言。
- 全量 Python 脚本 514 项有 3 项失败，均涉及官网历史时间线与当前正式版固件。8e63fb8 更新临时测试数据并核验双语各 8 条，官网与原生富媒体专项重跑 38/38 通过。没有改动正式页面。

## 签名候选 a80962bd3dc5bcf61a6a2c3d2c9d27d44b5eab13

证据限定在这个提交。PR 继续保持 Draft，暂不建议正式发布。

- [签名与升级](https://github.com/cs9527h/RikkaM/actions/runs/51775479931)通过。从 [APK 归档](https://github.com/cs9527h/RikkaM/actions/runs/51775479931/artifacts/17845750399) 和原候选归档 17836068156 独立解压，分别用 sha256sum、apksigner 和 aapt2 核对。新 APK 19,619,573 B，比 6911f23c7 小 1,904 B。SHA-256 为 `8d1fd9dd626e0199f8c8085e93152fff9a4373d17782db7fd53cd8fba4c2ee2f`。V2 证书 SHA-256 为 `e4b90a5f274074e2d8dbfa4d68226c0941635b6792716b89fd805a2318f2c94a`，与原候选相同。com.rikkahub.mate，4.1.0 / 120，minSdk 26、targetSdk 37，arm64-v8a 与 x86_64。
- [覆盖升级数据](https://github.com/cs9527h/RikkaM/actions/runs/51775479931/artifacts/17845845149) signed-upgrade-data.json 显示 0.2.4 (10) → 4.1.0 (120) passed。旧数据库、备份目录样本、私有文件样本三项哈希保持。未覆盖全部历史聊天语义和设备组合。[Android 8](https://github.com/cs9527h/RikkaM/actions/runs/51775485822) 日志确认全历史版本迁移、用量行保留及项目隔离测试通过。
- [CI](https://github.com/cs9527h/RikkaM/actions/runs/51775486012) 上传的 13 模块 XML 合计 3,875 项，3,873 通过、0 失败、0 错误。真实 API 缓存测试与 PDF 语料测试各跳过一项。Lint 报告 0 错误、191 警告、13 提示。第四套记忆盲测 Recall@5 为 119/120，20 个无答案问题中仍有 5 个误召回。
- 本地 Python 全量 514 项复跑通过。独立 Kotlin/JVM 跑 64 项解析图表与计算、70 项布局及科学测试、6 项视觉预处理和 11 项备份恢复，全部通过。与 CI 有重叠，不重复累计。独立运行使用 JRE 21、Kotlin 编译器 2.4.21，图形类使用 AndroidX UI 1.10.5，完整 Android 构建以 CI 为准。本地 Gradle 缺 Java 编译器。
- 同机 API 35 x86_64 模拟器 perf-summary.json 比较 0.2.4 与本候选。五次冷启动中位数 2,143 → 1,898 ms，PSS 78,043 → 78,037 KB，卡顿帧 101/105 → 84/84，p99 150 → 550 ms。尾延迟异常，不能从单次模拟器采样归因，需真机可重复滚动基准。
- 桌面 JVM 仅替换 Rm4NativeRichMedia，复用当前协议依赖。按旧、新、新、旧顺序每次 5 次预热、25 次采样，66,000 字符普通 Markdown 解析中位数分别为 20.18、14.98、9.63、22.05 ms，70 个连续小图表为 4.72、6.89、6.89、4.28 ms。密集图表存在回退风险，不能作为手机帧率。提示词为 5,759 字符，尚无真实 API 计费、上下文占用和缓存对照。

## 门禁与画面复核

a80962b 的 10 个工作流最终全部成功。[首次仪器化](https://github.com/cs9527h/RikkaM/actions/runs/51775486012/job/160062773465) 在 Rm4SurfaceAcceptanceTest.kt 第 109 行等待 6 种绘图语义 15 秒超时。[同提交重试](https://github.com/cs9527h/RikkaM/actions/runs/51775486012/job/160071313568) 保留原断言与时限，misc XML 共 71 项通过，含 21 项 rm4-surface、5 项 Rm4NativeRichMediaAcceptanceTest。未定位偶发超时根因，需记录各图实际采样耗时和超时状态。

[新截图、校验清单与原始数值](../acceptance/rm4-audit-410/)来自 API 35 模拟器 [17846762324](https://github.com/cs9527h/RikkaM/actions/runs/51775486012/artifacts/17846762324) 和候选升级归档。14 张原生截图中 8 张与旧记录逐字节相同。plain-model-top 与 parameter-linked 可见 12 V 下电阻从 4 Ω 到 8 Ω、电流从 3 A 到 1.5 A。饼图和环形图有三种不同颜色，两个进度条显示 75%，季度横轴为 Q1 到 Q3。英文示例仍有中文操作标签，foldable-dark 仍停在采样中，flow-table 没有完整表格，大字体和横屏底部有系统遮罩。截图来自组件宿主和模拟回复，不构成外部模型或整机验收。

其他成功运行包括 [APK 体积](https://github.com/cs9527h/RikkaM/actions/runs/51775485827)、[依赖](https://github.com/cs9527h/RikkaM/actions/runs/51775485798)、[聊天滚动](https://github.com/cs9527h/RikkaM/actions/runs/51775486022)、[界面规范](https://github.com/cs9527h/RikkaM/actions/runs/51775485837)、[回归证据](https://github.com/cs9527h/RikkaM/actions/runs/51775485886)、[死代码](https://github.com/cs9527h/RikkaM/actions/runs/51775485841)和[路径标签](https://github.com/cs9527h/RikkaM/actions/runs/51775485821)。工作流成功仅表示其实际运行的检查通过。

## 交付建议

保持 Draft，优先复测异常尾延迟、绘图等待和密集图表，补实机与真实供应商证据，继续追踪 Lint、无答案召回、跨会话与英文混排。用户批准前不合并、不发布、不更新镜像。


## 审计收尾候选 9948788d8（2026-12-25）

- 修复范围：采样 `withTimeoutOrNull` 改到 `Dispatchers.Default` 并在快速参数变化时重抛取消；富媒体操作/状态标签按 `Rm4UiLanguage` 本地化（45 处）；热路径正则常量化、非法 JSON 修复分支惰性化、UTF-8 超限检查不再分配 ByteArray；提示词 5759→4550 字符；`AutomationCenterVM` 不再保存 Context 字段（Lint StaticFieldLeak 191→190 警告、该规则 0）；`84b329d` 修复 Android ICU 拒绝裸 `]`/`}` 导致的 `ExceptionInInitializerError`。
- 验收与回归：针对 JVM 5 个测试类（Rm4NativeRichMediaTest/Rm4RichUiPromptTest/Rm4NativePromptInjectionTest/Rm4UxRegressionTest/Rm4ChartEngineTest）在 4GB 受限 Gradle 下通过（含新增多字节 65536 字符超限用例、英文标签断言、公式表格截图）。CI 3876 项：3874 通过、0 失败、0 错误、2 跳过（真实 API 缓存、PDF 语料，未伪装通过）；Lint 0 错误、190 警告、13 提示。misc 仪器化 71 用例通过，包括 `Rm4NativeRichMediaAcceptanceTest` 4/4 与 `Rm4SurfaceAcceptanceTest` 1/1。
- 10 个工作流 success：CI build `51793441862`、Android 8 `51793441940`、候选 `51793435189`（build 160119871699、upgrade 160125700313）、APK size `51793441759`、RM-011 `51793441784`、Regression `51793441918`、Dead code `51793441809`、Chat scroll `51793441767`、Dependency `51793441772`、PR labels `51793441812`。
- 最终候选：`RikkaM-4.1.0.apk` **19,622,073 B**，SHA-256 `453cf6bd741d58ddbcbbdfac6855d01a60cd2ed1735f84d9c34c1e667b674a23`（独立 sha256sum 与 SHA256SUMS 一致）；V2 证书 SHA-256 `e4b90a5f274074e2d8dbfa4d68226c0941635b6792716b89fd805a2318f2c94a`；`com.rikkahub.mate` 4.1.0/120、minSdk 26、targetSdk 37、arm64-v8a+x86_64；0.2.4→4.1.0 覆盖升级 passed，旧 DB/sidecar/legacy 备份哈希保留。
- 性能：本轮同机 API35 模拟器 perf-summary 冷启动中位 2010→2185 ms、PSS 78,176→81,036 KB、janky 107/117→85/92、p99 150→150 ms（未复现 550 ms，但单轮模拟器波动不足以关闭真机性能项；4.0.2 与原 4.1.0 候选未在本轮多版本重测）。桌面 Gradle JVM harness 提示词 4550 字符；plain p50 2.17 ms / p95 5.45 ms、charts p50 6.22 / p95 12.20 ms、stream p50 1.72 / p95 4.45 ms（运行容器与早期独立脚本不同，非严格 A/B）。
- 截图：`docs/acceptance/rm4-audit-410-closure/` 15 张逐张审查。新 `table-formula.png` 证明公式表格完整；英文界面已无中文操作标签；折叠屏显示最终曲线；饼图/环形图多色、进度条/环形与分类轴通过。仍存限制：`flow-table.png` 未包含表格（由 table-formula 覆盖）、tablet/landscape 为低密度合成、200% 与多图底部有测试宿主导航栏 scrim。
- 记忆：第四套 Recall@5 99.2%、noAnswerFP 5/20（属性缺失 0/12、仅命中实体 5/8）；RM-033 弃权集 89% / 4/20。分析见 `docs/memory/audit-410-fp-analysis.md`，未放宽/新增词面规则，未改生产算法，标记未关闭。
- 其余未关闭：OAuth/知识库/上传下载/PDF/历史导入导出/DB 迁移/后台任务/OCR 生图生命周期与 RM3-020/079/114/115/120 未逐项新增实测；Lint 190 警告未机械清零；真实模型 API、真机/平板/折叠屏、TalkBack、真实 PDF 语料、厂商 ROM、长期使用、独立第三方审查均缺条件。维持 Draft #873，不合并/不发布、不更新镜像或官网。


## 4.1.0 正式发布记录（2026-12-25）

- 发布准备：将 `docs/perf/baseline.json` 更新为 4.1.0（真机未测口径不变），清理 `updates.json` 4.1.0 正文里的候选未发布表述，提交 `5ed4a6123`；该提交全部 9 个工作流（CI、Android 8、APK size、Regression、RM-011、Chat scroll、Dead code、Dependency、PR labels）success。
- 合并：PR #873 从 Draft 转 Ready（无冲突、head `5ed4a61230bcfd88ad1a20367484bf21557614fb`），合并至 master 得 `ca6b997015db4a38035fe2701d359aa1f47d3d70`。
- 正式流水线：[RikkaM release 51800770949](https://github.com/cs9527h/RikkaM/actions/runs/51800770949) 全 success：Build signed APKs（160143365219）、Verify signed upgrade from 0.2.4（160158334407）、Publish GitHub Release（160159281654）；于 `2026-12-25T15:18:31Z` 发布稳定版 v4.1.0（非预发布），5 个资产：RikkaM-4.1.0.apk、Rikkahub-M-4.1.0.apk（同字节）、mapping-4.1.0.zip、SHA256SUMS.txt、APK_SIGNING.txt。
- 正式资产独立核验：HTTP 200，大小 **19,622,401 B**，SHA-256 **`b8acf89df3ec10174f78c1ccd2ae0c5aa0ad6c1079a2fad9e85a07fdb1d4c77b`**（与候选 453cf6bd 不同，按正式产物重算并核对 SHA256SUMS），V2 通过、证书 `e4b90a5f274074e2d8dbfa4d68226c0941635b6792716b89fd805a2318f2c94a`，`com.rikkahub.mate` 4.1.0/120、minSdk 26、targetSdk 37、arm64-v8a+x86_64，mapping zip SHA `dc796606e75143d9b3fa2501f02190423dbc8b07289b89105962115f589da646` 与 SHA256SUMS 一致。
- 线上同步：Sync README release block [51806041395](https://github.com/cs9527h/RikkaM/actions/runs/51806041395) success（提交 `823e19721` 同步 4 个 README 与中英文官网）；首次 Pages [51806110925](https://github.com/cs9527h/RikkaM/actions/runs/51806110925) 因公开摘要含内部简称 `RM4` 被一致性门禁拦截失败；提交 `3a3ea10bf` 修改 `updates.json`/README/中文官网摘要后 Pages [51806311916](https://github.com/cs9527h/RikkaM/actions/runs/51806311916) success。英文与中文官网均 HTTP 200 并展示 4.1.0/120、19,622,401 B、`b8acf89d…4c77b`。
- 国内镜像独立下载：manifest.json HTTP 200（83 条历史 release，最新稳定 4.1.0，tag v4.1.0、size 19622401、SHA `b8acf89d…4c77b`、apkUrl `https://8.133.167.195/updates/RikkaM-4.1.0.apk`）；正式名/兼容名 APK 均 HTTP 200 且与 GitHub 正式包 `cmp` 完全相同；`verify_update_mirror.py` 通过。镜像 IP 证书为 volcengine `alb-outbound-gateway CA` 签发（本沙箱不信任该私有 CA，独立下载用 `-k` 后按哈希核验；GitHub 发布 job 正常校验证书并成功）。
- 发布后门禁修复（不改已发布资产）：合并提交的 `Regression evidence` [51800770898](https://github.com/cs9527h/RikkaM/actions/runs/51800770898) 因 `9948788d8`、`84b329d9e`、`e5066de75` 三个修复提交无同提交测试或 RM-072 证据登记失败；提交 `46eb105d2` 新增 `AutomationCenterVM`/ICU 正则静态回归并登记带真实测试文件证据的豁免，`Regression evidence` [51806565733](https://github.com/cs9527h/RikkaM/actions/runs/51806565733) success。未放宽审计规则。
- 应用内更新：`updates.json` 顶部 4.1.0 / tag v4.1.0，正式正文已移除“候选未发布”描述；GitHub Latest、镜像 manifest、README、中英文官网与源内更新说明一致。正式 APK 内嵌摘要仍有一处 `RM4` 简称（仅显示文案，已修正源文件与官网，不覆盖已发布 APK）。
- 保留未关闭项：记忆无答案误召回 5/20；真机性能/耗电/长期运行；真实外部模型 API；真实 PDF 语料；厂商 ROM、折叠屏、平板、无障碍人工验收；完整历史聊天语义迁移；Lint 剩余 190 警告与 13 提示；RM3 历史欠账。均有明确阻塞条件，不因发布关闭。
