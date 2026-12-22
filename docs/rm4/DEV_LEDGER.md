# RM4 开发台账（RikkaM 4.0）

基线：`master` @ `5c32709a1`（3.6.1）；开发分支：`feat/rm4-multimodal-workspace`；PR：#868（Draft）。
审计后按真实工作项扩展为 RM4-001 至 RM4-114（114 项，含通用科学计算升级 10 项），不凑数；`完成` 表示生产代码与自动化测试已落盘，`部分` 表示仍有明确缺口，`外部阻塞` 表示只缺真实 API Key/外部服务，`待实现` 表示尚未完成。CI 与真机证据以 GitHub Actions run 和 `RM_RESUME.md` 为准，未通过不写成已验收。

当前状态摘要（2026-12-22，通用科学计算架构升级轮次）：
- 新增 RM Science Engine：`Rm4Science.kt`（实数/高精度 BigDecimal/复数/矩阵/多项式符号求解与微积分/数值微分积分与 RK4 ODE/统计回归插值/单位量纲/奇异点提示/函数、隐式、参数、极坐标、向量场、等高线与三维曲面采样）、`Rm4RichProtocol` 的 `science_calc`/`science_plot` 动态协议与校验、`Rm4RichRenderer` 的滑块/选择器/输入框/开关控件与动态本地重算/绘图；新增 `Rm4ScienceEngineTest` 独立参考值测试。
- 同步修复既有计算缺陷：`Rm4Expression` 变量键大小写不一致、并联 RLC 等效电阻/电抗与阻抗不一致、抛体 90° 边界被错误截断到 89°；补充 `Rm4InteractiveTest` 独立解析值断言。
- 104 项原有台账状态不变；新增 105-114 后统计：完成 95、部分 14、外部阻塞 4、待实现 1。高级公式排版/符号后端/完整学科扩展/全领域随机性质审查等仍如实标为部分。
- 验证记录：科学引擎初版及修复（含多项式积分幂次、复数负零分支、协议测试包裹）在提交 `b367bd811` 的 GitHub Actions 全绿：CI build `51008734712`（Build/test/lint 与 4 组仪器化作业全部 success）、Android 8 `51008734618`、RM-011 `51008734629`、Dead code `51008734650`、Regression `51008734606`、Chat scroll `51008734743`、RM-007 `51008734709`、PR path labels `51008734594`。后续自适应积分、偏导、矩阵线性求解、math 复制/编号提交 `4b3abfe68` 亦全绿：CI build `51011962194`（Build/test/lint 与 4 组仪器化全部 success）、Android 8 `51011962229`、RM-011 `51011962295`、Dead code `51011962241`、Regression `51011962320`、Chat scroll `51011962236`、RM-007 `51011962265`、PR path labels `51011962199`。
- `b1a7ba2d1` 修复原始编译/静态门禁错误；`fd15c0df0` 修复视觉断言并加入高分辨率局部裁剪与多图上下文标签。
- `7853b4e7d` 交付离线 OCR 资源包、跨服务商隐私审批与真实媒体 Usage 记账，并修复 Kotlin 字符串/统计来源分支错误。
- `f5f3027c0` 交付电力电子 Buck/Boost/Buck-Boost 组件、三套排版间距缩放、公告优化与 RM3-020 基准脚本。
- 最新提交 `b95a7e7f8` 的 GitHub Actions 全绿：CI build `50978809845`（Build/test/lint + 4 组仪器化）、RM Android 8 `50978809905`、RM-011 `50978809996` 等 success；此前 `479f1156e` 修复 AndroidTest `FilesRepository` 导入/`AppScope` 与布局契约断言，`b95a7e7f8` 修复 OCR 弹窗 `LocalContext` 资源 Lint。
- `5c00cdb33` 全绿（CI build `50989438575`、Android 8 `50989438570` 等）：OCR 开启 blocks 解析逐行 bbox/置信度、低置信度（<60%）经授权路由联合辅助视觉分析并 90s 超时回退、`Rm4RichMessagePersistenceTest` 补齐富媒体持久化/复制/编辑/分支/分享回归；`RM4-066` 升为完成，RM4-031/032/040 仍保留部分缺口。
- 真实 DeepSeek 视觉/生图/OCR API 因无可用 Key 保持「待验收」；4.0 未发布。

| 编号 | 模块 | 任务 | 实现状态 | 生产实现/自动化证据 | 缺口或下一步 |
|---|---|---|---|---|---|
| RM4-001 | 01 基线与调度 | 完整审计源码/模块/数据库/消息协议/服务商/渲染架构 | **完成** | docs/rm4/AUDIT.md | 随提交滚动补充 |
| RM4-002 | 01 基线与调度 | 统一模型能力注册表与 fingerprint 缓存失效 | **完成** | Rm4Intelligence.kt / Rm4IntelligenceTest | 真实探测依赖配置与模型声明 |
| RM4-003 | 01 基线与调度 | 任务识别（文本/推理/视觉/OCR/生图/改图/文档/检索/图片/绘图/结构化 UI） | **完成** | Rm4TaskDetector / 单测 | 规则式识别可扩真实语料 |
| RM4-004 | 01 基线与调度 | 五种调度模式（自动/经济/质量/仅主模型/手动） | **完成** | Rm4RoutingMode / Rm4IntelligenceTest | — |
| RM4-005 | 01 基线与调度 | 能力硬门禁、上下文与单请求预算币种校验 | **完成** | Rm4IntelligenceRouter / 单测 | 未配价模型不通过预算门禁 |
| RM4-006 | 01 基线与调度 | 失败回退链与候选数上限 | **完成** | Rm4IntelligenceRouter / 单测 | 真实服务失败回退待 Key 演练 |
| RM4-007 | 01 基线与调度 | 并发请求合并、TTL/LRU 缓存、失败不缓存 | **完成** | Rm4RequestCoalescer / 单测 | 仅内存缓存 |
| RM4-008 | 01 基线与调度 | 费用估算台账与统计页来源展示 | **完成** | Rm4CostLedger + UsageRecorder.IMAGE_GENERATION + StatsPage | 真实账单对账待 Key |
| RM4-009 | 01 基线与调度 | 超时取消与不重复调用多个模型 | **完成** | Rm4IntelligenceRouter + ChatRequestFactory | 真实长耗时取消待验收 |
| RM4-010 | 01 基线与调度 | 能力缓存目录/手动刷新入口 | **完成** | fingerprint 缓存自动失效 | 无独立 UI 刷新按钮 |
| RM4-011 | 01 基线与调度 | 智能展示策略提示（简单问答优先自然语言） | **完成** | Rm4RichUiPrompt / Rm4RichUiPromptTest | 真实模型遵循度抽样待 Key |
| RM4-012 | 01 基线与调度 | 重复/无意义多模型调用抑制 | **完成** | 路由硬门禁 + coalescer + ChatRequestFactory | 跨助手缓存策略可再评估 |
| RM4-013 | 01 基线与调度 | 跨服务商视觉/OCR 隐私授权开关 | **完成** | ModelRouting.allowCrossProviderVision + OcrTransformer + AssistantBasicPage | 默认仅主模型服务商或显式 OCR 模型 |
| RM4-014 | 01 基线与调度 | 生图/改图默认逐次审批，显式关闭方可免确认 | **完成** | ImageGenerationTool.needsApproval / LocalTools / ChatToolFactory | 复用既有工具审批 |
| RM4-015 | 01 基线与调度 | 真实媒体 Usage 记账（仅服务商真实回报 token 才写入） | **完成** | UsageRecorder.recordMediaUsage + MediaCreationService + 单测 | 无 usage 不伪造费用 |
| RM4-016 | 02 RM Vision | OpenAI 兼容视觉消息格式与多模态主模型直传 | **完成** | 既有 providers + ChatRequestFactory 输入链 | DeepSeek Flash 需真实 Key 验收 |
| RM4-017 | 02 RM Vision | DeepSeek Flash 官方视觉接口真实调用验证 | **外部阻塞** | OpenAI 兼容路径可配置 | 无 API Key，明确待验收 |
| RM4-018 | 02 RM Vision | 多图输入与上下文编号标签（第 N 张图） | **完成** | Rm4VisionPlanner.imageContextLabel + Rm4ImagePrepareTransformer + 单测 | 只改请求副本 |
| RM4-019 | 02 RM Vision | 本地图片预处理与 cacheDir JPEG 缓存 | **完成** | Rm4ImagePrepareTransformer | EXIF 旋转图沿用既有编码链 |
| RM4-020 | 02 RM Vision | 自适应分辨率与像素预算规划 | **完成** | Rm4VisionPlanner.adaptiveTarget + 单测 | — |
| RM4-021 | 02 RM Vision | 长截图重叠分段（1:2，最多 8 段） | **完成** | Rm4VisionPlanner.segmentLongScreenshot + transformer | 模型效果待真实图片验收 |
| RM4-022 | 02 RM Vision | 高分辨率局部裁剪工具 inspect_image_region | **完成** | Rm4ImageRegionTool + 单测 | 准确率待真实视觉 Key 验收 |
| RM4-023 | 02 RM Vision | 局部裁剪生产挂载、每轮 4 次上限、缓存与错误码 | **完成** | ChatRequestFactory dynamicTools + Rm4ImageRegionTool | 仅本地 file:// 且主模型 IMAGE+TOOL |
| RM4-024 | 02 RM Vision | 多图/长截图上下文关联与图片引用上限 | **完成** | Rm4VisionPlanner.boundedImageRefs + 单测 | — |
| RM4-025 | 02 RM Vision | 本地 OCR 可选资源包，基础 APK 不内置模型 | **完成** | Rm4OcrPackManager / Rm4OcrPackSpecTest | 约 5.6MB 按需下载 |
| RM4-026 | 02 RM Vision | 本地 OCR 下载进度/取消/重试/镜像/存储管理/删除 | **完成** | Rm4OcrPackManager + Rm4OcrPackDialog + 设置入口 | WebView 端到端待仪器化 |
| RM4-027 | 02 RM Vision | 本地 OCR SHA-256 完整性校验与冗余下载源 | **完成** | 固定哈希/大小 + staging 原子替换 | 镜像仅 http/https |
| RM4-028 | 02 RM Vision | 本地 OCR 离线 WebView 引擎（tesseract.js chi_sim fast） | **完成** | Rm4LocalOcrEngine + HTML 安全单测 | WASM 执行待真机/模拟器验收 |
| RM4-029 | 02 RM Vision | 本地 OCR 优先、失败回退远程 OCR 模型 | **完成** | OcrTransformer.tryLocalOcr / resolveOcrModel | 无模型时回退 [Image] |
| RM4-030 | 02 RM Vision | OCR 手写/公式/表格/电路/波形提示词增强 | **完成** | DEFAULT_OCR_PROMPT + OcrTransformer | 准确率待真实 Key 验收 |
| RM4-031 | 02 RM Vision | OCR 与辅助视觉模型联合调度 | **部分** | 本地 OCR 置信度 <60 时经授权路由调用辅助视觉/OCR 模型并附本地结果校正，失败回退本地；`Rm4OcrFusionPolicy` 单测 | 高置信度主动复核与真实视觉 Key 联合效果待验收 |
| RM4-032 | 02 RM Vision | 识别结果定位与置信度提示 | **部分** | JS 开启 blocks 并解析逐行 bbox/置信度并钳制到图像尺寸；`parseLocalOcrPayload` 单测；OCR 文本输出逐行像素坐标与置信度 | 聊天图片上的图形化坐标 overlay 未实现 |
| RM4-033 | 02 RM Vision | 不确定结果主动说明提示策略 | **完成** | OCR/视觉提示词要求注明不确定内容 | 模型遵循度待抽样 |
| RM4-034 | 02 RM Vision | 视觉任务结果缓存与跨请求去重 | **部分** | OCR 3 天缓存；图片预处理 cacheDir 复用 | 视觉模型级缓存未独立计量 |
| RM4-035 | 02 RM Vision | 视觉/OCR 辅助模型隐私默认拒绝跨服务商 | **完成** | OcrTransformer + 单测/审查 | 显式配置 OCR 模型视为授权 |
| RM4-036 | 02 RM Vision | DeepSeek/OpenAI 视觉与 OCR 真实图片接口回归 | **外部阻塞** | 请求装配与编码测试已有 | 无可用 Key |
| RM4-037 | 02 RM Vision | 长截图/多图回归测试覆盖 | **完成** | Rm4VisionPlannerTest 等 | 缺真实大图对比基线 |
| RM4-038 | 02 RM Vision | 主模型原生视觉优先，非必要不调用辅助 OCR | **完成** | OcrTransformer.transform 短路 | — |
| RM4-039 | 02 RM Vision | 图片历史兼容（file:// 与 content://） | **完成** | 仅预处理 file://，其它 URL 原样保留 | 沿用既有编码链 |
| RM4-040 | 02 RM Vision | 视觉超时取消与预算限制 | **部分** | 远程 OCR/视觉联合分析 90s `withTimeoutOrNull` 超时回退，本地离线 OCR 90s 超时并可取消；路由预算门禁保留 | 视觉专属可配置超时与显式模型预算拦截仍待补 |
| RM4-041 | 03 RM Image | 复用 mediagen 独立图像能力服务层 | **完成** | mediagen + MediaGenerationManager | 真实厂商待 Key |
| RM4-042 | 03 RM Image | generate_image 聊天工具与参考图生成 | **完成** | ImageGenerationTool + Rm4ImageToolLogicTest | 真实生图待 Key |
| RM4-043 | 03 RM Image | edit_image 聊天工具与多参考图输入 | **完成** | ImageGenerationTool + 单测 | 模型不支持参考图时明确报错 |
| RM4-044 | 03 RM Image | 尺寸/宽高比/数量按厂商能力校验 | **完成** | Rm4ImageToolLogic / capabilities | — |
| RM4-045 | 03 RM Image | 生成结果下载并嵌入聊天消息 | **完成** | MediaCreationService + UIMessagePart.Image | — |
| RM4-046 | 03 RM Image | 生成进度与阶段快照 | **完成** | MediaTaskProgressTracker + 单测 | 聊天内进度样式可继续打磨 |
| RM4-047 | 03 RM Image | 取消任务与清理半成品 | **完成** | MediaCreationService.cancel + call cancelOnCancellation + 单测 | 远端已派发任务保留重试续查 |
| RM4-048 | 03 RM Image | 失败重试与不可重试门禁 | **完成** | MediaCreationService.retry + MediaRetryGateTest | 真实错误码映射待 Key 抽样 |
| RM4-049 | 03 RM Image | 历史记录/会话/版本回退 | **完成** | MediaCreationRepository + 仪器化测试 | — |
| RM4-050 | 03 RM Image | 应用重启后的任务恢复 | **完成** | resumePending + mediaResumeDisposition + 单测 | 真实进程强杀待仪器化 |
| RM4-051 | 03 RM Image | 生图费用预算约束 | **完成** | ChatToolFactory 传 Rm4Budget | 币种随路由配置 |
| RM4-052 | 03 RM Image | 生图跨服务商隐私默认逐次审批 | **完成** | needsApproval + ModelRouting + AssistantBasicPage | 免确认仍受预算约束 |
| RM4-053 | 03 RM Image | 生图真实 token usage 记账 | **完成** | UsageRecorder.IMAGE_GENERATION + OpenAI provider + 单测 | 非 token 计费不伪造 |
| RM4-054 | 03 RM Image | 继续编辑/基于生成结果再改图 | **完成** | 产物保存为聊天文件可作 edit 输入 | 自然语言工具调用 |
| RM4-055 | 03 RM Image | 多图生成批次与部分失败处理 | **完成** | downloadOutputs/discardOutputs + 测试 | 定价差异待 Key 核对 |
| RM4-056 | 03 RM Image | OpenAI Images 兼容接口接入 | **完成** | OpenAIMediaGenerationProvider | 真实接口待 Key |
| RM4-057 | 03 RM Image | 通义万相/Qwen-Image/其他厂商兼容 | **完成** | mediagen 多厂商适配器已有 | 真实接口/模型列表待 Key |
| RM4-058 | 03 RM Image | 自定义兼容接口配置 | **完成** | 自定义 baseUrl/模型配置 | — |
| RM4-059 | 03 RM Image | 图片生成/编辑真实接口验收 | **外部阻塞** | 单测与工具逻辑已覆盖 | 无付费 Key |
| RM4-060 | 03 RM Image | 生图提示词与智能展示策略配合 | **完成** | Rm4RichUiPrompt 区分生图与确定性图表 | 模型意图识别待抽样 |
| RM4-061 | 04 Rich UI | 版本化 rm4-ui 协议 v1 与宽容 JSON 解析 | **完成** | Rm4RichProtocol + 单测 | 未知类型降级文本 |
| RM4-062 | 04 Rich UI | Markdown 与组件按正确顺序混合输出 | **完成** | segments + Rm4MessageContent | — |
| RM4-063 | 04 Rich UI | 流式未闭合围栏容错与回退 | **完成** | dropUnclosedRichBlock + 渲染 | 组件非逐字段渐进流式 |
| RM4-064 | 04 Rich UI | 协议限额校验与错误恢复 | **完成** | 128KB/100 组件/4 层/16KB/2000 点/512 字符 | 超限原文降级 |
| RM4-065 | 04 Rich UI | 历史 Markdown 消息与备份兼容 | **完成** | 历史仍为文本，不改数据库 | 既有备份测试覆盖 |
| RM4-066 | 04 Rich UI | 复制/分支/编辑/分享复用既有消息能力 | **完成** | 协议块随正文存储；新增 `Rm4RichMessagePersistenceTest` 覆盖数据库/备份 JSON 往返、复制、编辑、分支、分享保留 rm4-ui 块 | 既有 UI 操作仍复用原消息管线 |
| RM4-067 | 04 Rich UI | 正文/标题/数学公式/代码块 | **完成** | heading/text/markdown/math + MarkdownBlock | — |
| RM4-068 | 04 Rich UI | 表格与移动端横向滚动适配 | **完成** | RichTable + horizontalScroll | 截图基线待补 |
| RM4-069 | 04 Rich UI | 图片及轮播/全屏预览 | **完成** | RichImages + ZoomableAsyncImage | 远程加载占位待补 |
| RM4-070 | 04 Rich UI | 搜索来源与引用 | **完成** | RichSources + 既有 citations | — |
| RM4-071 | 04 Rich UI | 折线/柱状/饼图/散点图 | **完成** | RichChart + 协议校验 | 长序列压测待补 |
| RM4-072 | 04 Rich UI | 流程图与思维导图 | **完成** | RichFlow / RichMindMap | — |
| RM4-073 | 04 Rich UI | 时间轴与对比组件 | **完成** | RichTimeline / RichComparison | — |
| RM4-074 | 04 Rich UI | 可折叠详情/callout/文件下载 | **完成** | RichDetails / callout / RichFile | 外部存储兼容沿用工具链 |
| RM4-075 | 04 Rich UI | 工具执行状态组件 | **完成** | RichToolStatus + 既有工具状态 | — |
| RM4-076 | 04 Rich UI | SVG 白名单清洗与安全渲染 | **完成** | Rm4SvgSanitizer + 测试 | 拒绝脚本/事件/外链/DOCTYPE |
| RM4-077 | 04 Rich UI | 写作编辑块 | **完成** | RichWriting 本地输入不自动发送 | — |
| RM4-078 | 04 Rich UI | 交互式答题组件 | **完成** | RichQuiz + 答案索引校验 | — |
| RM4-079 | 04 Rich UI | 富媒体提示词、展示策略与开关 | **完成** | Rm4RichUiPrompt + enableRichUi | 真实模型稳定性待 Key |
| RM4-080 | 04 Rich UI | 禁止执行模型生成的任意高权限代码 | **完成** | 无 WebView/JS 执行 SVG；表达式白名单解释器 | — |
| RM4-081 | 05 Interactive | 可调参数函数图像 | **完成** | InteractiveFunctionPlot + Rm4Expression | — |
| RM4-082 | 05 Interactive | 实时数学计算器（四则/幂/三角/对数/常量） | **完成** | Rm4Expression + ohm/quadratic simulator | 无独立键盘 UI |
| RM4-083 | 05 Interactive | 串联/并联 RLC 电路计算与波形 | **完成** | Rm4CircuitEngine + RichCircuit + 单测 | — |
| RM4-084 | 05 Interactive | Buck/Boost/Buck-Boost 与正激/反激/半桥/全桥拓扑计算、阶段电流路径、原理图与波形 | **完成** | Rm4PowerConverterEngine（含匝比 n、半桥/全桥 0.45 占空比硬限制、分阶段电流路径）+ RichPowerConverter + 单测 | 隔离拓扑原理图为简化示意 |
| RM4-085 | 05 Interactive | 正弦/方波/三角/PWM 波形组件 | **完成** | Rm4WaveformEngine + RichWaveform + 单测 | — |
| RM4-086 | 05 Interactive | 学习模拟器：抛体/欧姆/二次函数 | **完成** | Rm4SimulatorEngine + RichSimulator + 单测 | 可继续扩物理模拟 |
| RM4-087 | 05 Interactive | 滑动条/选择器/输入框参数交互 | **完成** | ParameterSliders + 本地重算 | 选择器/文本框参数待补 |
| RM4-088 | 05 Interactive | 数据对比工具 | **完成** | RichComparison + 表格/图表 | — |
| RM4-089 | 05 Interactive | 普通图表禁止调用付费生图模型 | **完成** | 全部本地 Compose Canvas + 确定性计算 | — |
| RM4-090 | 05 Interactive | 复杂组件隔离与资源占用限制 | **完成** | 原生 Compose，无网络/文件/JS；协议限额 | 无远程 HTML 渲染 |
| RM4-091 | 05 Interactive | 交互式学习组件回归与安全测试 | **完成** | Rm4InteractiveTest / Rm4RichProtocolTest | 截图基线待补 |
| RM4-092 | 06 体验与质量 | 经典/简洁/舒适三套排版模式（字号/行高/块间距） | **完成** | ChatLayoutMode + scaleSpace + 单测 | CI 以最新 run 为准 |
| RM4-093 | 06 体验与质量 | AI 消息默认无气泡与中英混排基础 | **完成** | ChatMessage + COMPACT/COMFORTABLE 强制无气泡 | 字体混排截图待补 |
| RM4-094 | 06 体验与质量 | 排版设置与富媒体开关多语言化 | **完成** | SettingPreferencesUIPage + 9 套 strings | 非中英语暂用英文 |
| RM4-095 | 06 体验与质量 | 公告页面层级、长文折叠与多语言文案 | **完成** | FeedbackCenterPage AnnouncementCard + strings | — |
| RM4-096 | 06 体验与质量 | ChatGPT OAuth 历史兼容与请求前结构校验 | **完成** | 提交 9f3325d09 + 回归 | 历史 CI 全绿 |
| RM4-097 | 06 体验与质量 | 消息内部块间距与思考/工具/正文顺序 | **完成** | ChatMessageVisualHierarchy + 契约单测 | — |
| RM4-098 | 06 体验与质量 | 公式/图片/引用/表格样式统一 | **部分** | 复用既有 MathBlock/ZoomableAsyncImage/RichTable | 截图基线待补 |
| RM4-099 | 06 体验与质量 | 长对话性能与滚动稳定性压测 | **部分** | 既有长消息分页/滚动回归 workflow | 大量 rm4-ui 场景压测未补 |
| RM4-100 | 06 体验与质量 | 无障碍与字体缩放回归 | **部分** | 既有 AccessibilityPolicy/a11y guards | RM4 新组件未逐一仪器化 |
| RM4-101 | 06 体验与质量 | Android 8.0 兼容 CI 与 API26 模拟器证据 | **完成** | RM Android 8 compatibility evidence workflow | 真机矩阵待补 |
| RM4-102 | 06 体验与质量 | 真实 API 验收（视觉/生图/OCR/联网） | **外部阻塞** | 无 Key 依赖开发与测试已推进 | 严格标记待验收 |
| RM4-103 | 06 体验与质量 | 统一 RM4 台账、路线图、架构文档与用户指南 | **完成** | docs/rm4/* + RM_RESUME.md | 随提交更新 |
| RM4-104 | 06 体验与质量 | 独立测试/审查与 4.0 发布门禁 | **待实现** | CI build/Lint/单测/Android8/截图/回归工作流存在 | 未独立终审与用户批准前不发布 4.0，PR #868 Draft |
| RM4-105 | 07 RM Science Engine | 通用交互式公式协议（AI 动态定义变量/单位/范围/依赖/控件/输出/绘图表达式/适用条件/说明） | **完成** | Rm4RichProtocol 新增 science_calc/science_plot 与 Rm4ScienceVariable/Rm4ScienceOutput；渲染器支持滑块/选择器/输入框/开关、依赖变量刷新、本地即时重算与结果状态 | 未做真实模型遵循度抽样（无 Key） |
| RM4-106 | 07 RM Science Engine | 通用公式系统（LaTeX/行内块级/分段/多行推导/方程组/矩阵行列式/极限导数积分级数/向量张量复数/化学式/编号引用/复制导出/流式恢复/长公式滚动） | **部分** | 既有 MarkdownBlock + LatexInline + MathBlock 支持行内/块级/复杂 LaTeX；协议 math/science_calc 可声明公式；rich math 块展示 id 编号并提供“复制 LaTeX”到系统剪贴板 | 引用语法、导出文件、分段与多行模板、流式错误专项、长公式横向滚动与移动端验收仍缺 |
| RM4-107 | 07 RM Science Engine | 通用计算引擎扩展（高精度/复数/矩阵/多项式符号/方程/导数偏导/符号与数值积分/ODE/概率统计/插值拟合/单位量纲/误差控制/奇异点） | **部分** | Rm4Science.kt：BigDecimal DECIMAL128、复数运算、矩阵乘/转置/行列式/逆/线性方程组求解、一次二次方程、多项式符号求导/不定积分、中心差分与偏导、Simpson 与自适应 Simpson（估计误差/8192 求值预算）、RK4 ODE、统计/正态 CDF/线性回归/Lagrange 插值/单位换算与量纲、奇异点采样；Rm4ScienceEngineTest 独立参考值 | 任意符号化简、非多项式符号积分、严格误差认证、后端能力包未完成，不支持时如实返回 UNSUPPORTED |
| RM4-108 | 07 RM Science Engine | 可选计算后端、取消与复杂度/内存/采样限制 | **部分** | 表达式上限 512、绘图采样上限 2000、协议数量/深度/字节限额；无脚本引擎/反射执行 | 可选后端与大计算取消未实现；复杂计算能力包方案待补 |
| RM4-109 | 07 RM Science Engine | 通用可视化扩展（2D多函数/隐函数/参数/极坐标/三维曲面/等高线/向量场/相量/统计分布/动态波形/几何/矩阵变换/时间序列/动画/表图联动） | **部分** | science_plot 支持 function/implicit/parametric/polar/vector_field/contour/surface3d 本地采样；既有 chart/waveform/circuit/power 组件 | 相量图、几何画板、矩阵变换、交互式动画、时间序列与表图联动未实现 |
| RM4-110 | 07 RM Science Engine | 学科扩展架构与专业模块统一接入 | **部分** | 通用 ScienceEngine 与既有电路/RLC/电力电子/波形/抛体统一在 RM4 交互组件层；提示词支持通用公式与跨学科组合 | 尚无正式学科模块注册表与按学科可选包；禁止只服务电力电子 |
| RM4-111 | 07 RM Science Engine | 全领域公式准确性审查（独立参考值/解析解/数值基准/性质与随机测试，区分已验证/近似/不支持） | **部分** | Rm4ScienceEngineTest 使用独立解析/手算值；修复并联 RLC 与 90° 抛体并补测试；结果状态区分 VERIFIED/APPROXIMATE/UNSUPPORTED/ERROR | 尚未覆盖全部既有图表/物理模拟器，缺随机/性质测试与独立他人审查证据，不能宣称证明所有 AI 公式 |
| RM4-112 | 07 RM Science Engine | 修复已发现既有计算缺陷（Rm4Expression 变量大小写、并联 RLC 等效阻抗、抛体 90°） | **完成** | 变量键统一小写归一；并联 RLC 存等效 R_eq/X_eq 使 hypot(R,X)=Z；抛体允许 0-90°；新增独立参考值断言 | — |
| RM4-113 | 07 RM Science Engine | 安全与轻量化（原生 Compose、安全声明式协议、无高权限代码、基础 APK<=25MB） | **部分** | 无 WebView/JS/反射求值；表达式/采样/协议限额；未引入大资源；APK 体积由 CI 检查 | 本轮未新增 APK 体积实测证据；大计算取消/可选资源包未实现 |
| RM4-114 | 07 RM Science Engine | Science Engine 文档、提示词与 RM_RESUME 同步 | **完成** | Rm4RichUiPrompt 增加 science_calc/science_plot 说明；更新 DEV_LEDGER/ROADMAP/ARCHITECTURE/USER_GUIDE/RM_RESUME | 随 CI 结果更新验证记录 |
