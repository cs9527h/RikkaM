# RikkaM 4.0 架构说明（实现现状）

> 只描述已落盘的真实代码；外部验收状态见 `DEV_LEDGER.md` 与 `RM_RESUME.md`。

## 1. 总分层

```
ChatRequestFactory.createContext
 ├─ 历史/附件转换与请求校验
 ├─ Assistant.modelRouting.rm4Mode == null → ModelRouter（3.6.x）
 └─ rm4Mode != null → Rm4IntelligenceRouter
      ├─ Rm4TaskDetector（文本/推理/视觉/OCR/生图/改图/文档/检索/图片/本地绘图/结构化 UI）
      ├─ Rm4CapabilityRegistry（能力推导 + fingerprint 缓存）
      ├─ 五模式 + 预算/币种/上下文硬门禁 + 回退链
      └─ 只筛 CHAT 模型进入对话请求
 ├─ Rm4ImagePrepareTransformer / Rm4VisionPlanner（本地图预处理、分段、编号标签、预算）
 ├─ dynamic tools：inspect_image_region（高分辨率局部裁剪，每轮上限 4）
 └─ ChatToolFactory → LocalTools
      ├─ generate_image / edit_image → MediaCreationService → mediagen 厂商适配器
      └─ 记忆/搜索/工作区/MCP/子代理工具（保留）

消息内容（历史仍为文本 Markdown，不迁移数据库）
 └─ ```rm4-ui v1 JSON 围栏 → Rm4RichProtocol → Rm4RichRenderer（Compose 原生）
      ├─ 图表/函数图/RLC/电力电子/模拟器/测验/波形：确定性本地计算
      ├─ SVG：Rm4SvgSanitizer 白名单清洗
      └─ 图片：既有 ZoomableAsyncImage 全屏预览
```

## 2. RM Intelligence

- `Rm4CapabilityRegistry` 依据模型类型/模态/能力/工具/命名推导能力，fingerprint 变化自动失效。
- `Rm4IntelligenceRouter` 五模式：AUTO / ECONOMY / QUALITY / PRIMARY_ONLY / MANUAL；未配价或币种不一致直接淘汰，候选数有上限。
- `Rm4RequestCoalescer` 合并同 key 并发请求，成功结果 TTL/LRU 缓存，失败/取消不缓存；`Rm4CostLedger` 记录估算费用。
- `ModelRouting.allowCrossProviderVision=false` / `allowCrossProviderImageGeneration=false` 控制跨服务商授权；`OcrTransformer.resolveOcrModel` 与 `ImageGenerationTool.needsApproval` 消费该开关。
- `UsageRecorder.recordMediaUsage` 仅当厂商回报真实 token usage 时写入 `UsageSource.IMAGE_GENERATION`。

## 3. RM Vision / 离线 OCR

- `Rm4VisionPlanner`：自适应目标像素、长截图 1:2 重叠最多 8 段、图片编号引用上限；`Rm4ImagePrepareTransformer` 只修改请求副本（cacheDir JPEG），不改历史消息。
- `Rm4ImageRegionTool` 基于 `ImageRegionCropper` 对 `file://` 原图裁剪并缓存，错误码映射到模型可读消息。
- `Rm4OcrPackManager`：固定 SHA-256/大小清单（tesseract.min.js、worker.min.js、core simd-lstm、chi_sim fast 4.0.0）；支持默认源/镜像 URL、流式下载进度、取消、重试、staging 原子替换、更新失败回滚旧包、`.installed` 标记校验与删除（清理 files 包根、cache staging/previous 与空父目录）；仅接受 https 或回环 http、同源 `.json`、无 userInfo/fragment/CRLF/路径穿越，单文件 ≤4MB、总量 ≤8MB、最多 32 文件。
- `Rm4LocalOcrEngine`：真实 Tesseract Worker 的脚本/语言模型请求不会被 `shouldInterceptRequest` 稳定拦截（曾因 appassets 域名 DNS 失败导致 `离线识别失败`），因此页面与白名单资源改由仅绑定 `127.0.0.1` 的临时 `Rm4OcrLoopbackServer`（128 位随机路径前缀、正确 MIME、no-store、仅 GET/HEAD、识别结束立即关闭）同源提供；WebView 的 `shouldInterceptRequest` 仅放行该回环源与 data/about/blob 本地 scheme，其它地址一律 403。页面在创建 Worker 前校验 WebAssembly 与 SIMD 可用性；`OcrBridge` 暴露阶段/结果回调，失败载荷包含脱敏后的阶段码（`WORKER_LOAD_FAILED`/`WASM_LOAD_FAILED`/`LANGUAGE_LOAD_FAILED`/`RECOGNIZE_FAILED`/`CALLBACK_FAILED` 等）、阶段名与原因，并在 Kotlin 侧做 data URL、query secret、长串与回环路径脱敏；页面开启 blocks 解析逐行 bbox/置信度并钳制到图像尺寸。`OcrTransformer` 本地优先，置信度 <60 且存在已授权远程 OCR 模型时联合复核、失败回退本地；OCR 结果缓存键 `rm4-ocr-v2` 包含图片 URL、文件 SHA-256、资源包版本、模型与提示词摘要，并做同键单飞去重。聊天图片在全屏预览中可打开 OCR 坐标 overlay（仅本地 `file:` 图片且资源包已安装）。
- 可选能力包：`Rm4OptionalPack` 在设置页「模型设置 → 可选科学能力包」安装声明式 JSON 名单；仅承载符号重写规则（≤4 能力、≤64 条、≤512KB），经 Ast 限额（≤48 步、≤800 节点）重写；规则应用后只做有限抽样数值一致性检查，状态为 `COMPUTED`，不宣称严格符号等价或全定义域证明。

## 4. RM Image

- `MediaCreationService` 统一管理生图/改图任务：持久化任务与版本、进度快照、取消（OkHttp `cancelOnCancellation` + 半成品清理）、重试门禁、`resumePending` 重启恢复（`mediaResumeDisposition` 可测）、输出文件落盘并嵌入 `UIMessagePart.Image`、真实 usage 记账。
- `ImageGenerationTool`：校验尺寸/宽高比/数量/参考图能力；按预算拦截；默认需要工具审批；支持公网 URL、应用文件、`content://`。
- 重试/进度/历史/恢复已有单测和既有仪器化覆盖；真实厂商调用无 Key 待验收。

## 5. RM Rich UI 与 RM Interactive

- 协议 v1：`heading/text/markdown/math/table/chart/timeline/comparison/details/quiz/tool_status/sources/file/function_plot/callout/image/images/image_carousel/flow/mindmap/writing/circuit/waveform/simulator/answer` 等；限额 128KB/100 组件/4 层/16KB 字符串/2000 点/512 表达式。
- `Rm4Expression` 白名单递归下降求值器；`Rm4CircuitEngine`、`Rm4PowerConverterEngine`（BUCK/BOOST/BUCK_BOOST 理想 CCM 计算、纹波、CCM 判定、电感/开关波形）、`Rm4WaveformEngine`、`Rm4SimulatorEngine` 全部本地确定性计算。
- `Rm4SvgSanitizer` 拒绝脚本/事件/外链/DOCTYPE；无 WebView/JS/网络/文件权限的模型代码执行，不调用付费生图生成普通图表。
- `Rm4ScienceOperations` v1.0 现含 28 个操作（新增 `symbolic_simplify`）；`Rm4SubjectModuleRegistry` 注册数学/物理/化学/统计/工程五学科；`Rm4ScienceCapabilityRegistry` 汇总内置能力与已安装可选包能力。
- 交互绘图：`science_plot` 支持 function/implicit/parametric/polar/vector_field/contour/surface3d/statistics/distribution/time_series/geometry/phasor/matrix_transform；几何画板支持顶点拖动、实时面积/周长/角度与重置；连续分布（正态/均匀/指数）支持参数滑杆或固定参数；`animation` 支持参数动画播放/暂停；表格支持数字列选择并联动柱状图；相量图按实部/虚部绘制矢量，矩阵变换对比原图虚线与变换后图形。
- 公式：`Rm4EquationReferences` 为带 id 的 `math` 块顺序编号并解析 `\ref`/`\eqref`/`[[eq:id]]`；`Rm4ChemistryFormatter` 渲染元素下标/电荷上标/反应箭头；流式期间未闭合 `rm4-ui` 块从可见文本摘除，闭合后再解析，错误回退原始文本；`MathBlock` 保留 BetterText 内置横向滚动、全屏 Dialog 与复制 LaTeX，不在外层重复叠加滚动容器。

## 6. 聊天体验与通知

- `ChatLayoutMode`：CLASSIC/COMPACT/COMFORTABLE 携带字号/行高/块间距比例；`ChatMessageVisualHierarchy.specFor(..., layoutMode)` 将间距吸附到 `RmSpace` 令牌。
- 设置「字体大小」区三模式文案与富媒体开关 9 套 strings；公告卡长文 240 字折叠为 4 行可展开。

## 7. 明确未验收 / 缺口

- 真实 DeepSeek Flash/视觉/OCR/生图/联网 API 调用（无 Key，外部阻塞）；真机（非模拟器）截图、TalkBack 真人朗读、耗电与平板形态验收；独立第三方审查；4.0 发布批准。模拟器 API35 已具备 RM4 渲染截图、深浅色×100%/200%、长会话压测与离线 OCR WASM 验收脚本，最终结果以 GitHub Actions 为准。

## 8. RM Science Engine（通用科学计算与生产调用链）
- `data/ai/rm4/Rm4Science.kt`：不依赖 Android/网络的纯 Kotlin 确定性引擎。`Rm4ScienceResult<T>` 区分 `VERIFIED`（仅运行时代入/残差/求导回验等）、`EXACT`（符号/高精度闭式）、`COMPUTED`（确定性浮点求值）、`APPROXIMATE`（带误差估计/收敛标记数值方法）、`UNSUPPORTED`、`ERROR`，并携带单位/精度/误差估计/收敛/适用条件。提供 `Rm4Complex`、`Rm4Matrix`（列主元、相对容差、非有限拒绝、范数）、`Rm4Polynomial`（符号导数/积分回验）、`Rm4ScienceEngine`（高精度 DECIMAL128 含负整数幂、复数、矩阵与线性求解、多项式方程回代残差校验、Richardson 数值导数/偏导、自适应 Simpson 积分收敛/误差、RK4 ODE 双步长误差、统计/回归边界、正态 CDF、Lagrange 插值、SI 七基本量纲/复合单位/温度/表达式量纲检查、依赖变量拓扑与循环检测、7 模式绘图采样与不连续切段）。超出能力时明确 UNSUPPORTED/ERROR，不编造结果。
- `Rm4RichProtocol.kt` 的 `Rm4Expression`：严格优先级（`-2^2=-4`、`(-2)^2=4`、`2^-2=0.25`、`2^3^2=512`），未定义变量/除零/定义域外/未知函数返回结构化错误，不再默认 `x=0`。
- `data/ai/rm4/Rm4ScienceOperations.kt`：版本化科学操作协议 v1.0（28 个操作，含 `symbolic_simplify`），固定响应包含 `protocol_version/operation/ok/status/verification/message/display_latex/structured_expression/result/meta`；`display_latex` 仅回传展示，实际求值只读取机器表达式/结构化参数；统一处理矩阵/线性求解残差、高精度/复数、微积分/ODE、统计/回归/插值、单位/量纲/依赖、绘图采样、抛体模拟与能力探测。
- `data/ai/tools/local/Rm4ScienceTool.kt`：`science_compute` 工具与完整 JSON Schema，经 `LocalToolOption.ScienceEngine` 注册到 LocalTools、默认助手与预设安装器，模型可实际调用；不执行模型生成代码。
- `Rm4ScienceExport.kt`：结构化结果 JSON（schema v1），保留 display_latex、实际变量/依赖解析、每个输出的值/状态/精度/误差与适用条件；渲染器提供复制结果、复制 JSON、系统文件选择器导出 JSON 与参数 `rememberSaveable` 恢复/恢复默认。
- `Rm4RichProtocol`：`science_calc`（variables 含 name/label/unit/min/max/default/step/control/options/description；outputs；dependencies；assumptions；plotExpressions；expression；text）与 `science_plot`（function/implicit/parametric/polar/vector_field/contour/surface3d/statistics/distribution/time_series/geometry/phasor/matrix_transform，可选 animation 参数动画）；128KB/100 块/4 层/512 字符表达式限额。
- `Rm4RichRenderer`：Compose 原生控件与 Canvas 绘图；参数/依赖变化本地即时重算；绘图在 `Dispatchers.Default` 后台采样（40ms 抖动 + 1.8s 超时 + 取消），等比例坐标/裁剪/刻度/图例，不阻塞主线程或绘制阶段。
- 视觉/OCR 收尾：`ModelRoutingConfig.visionTimeoutSeconds` 可配置辅助视觉/OCR 超时（5..300 秒，默认 90），`OcrTransformer` 预算门禁 `ocrBudgetRejection` 覆盖显式指定 OCR 模型，不能绕过单请求预算。
- `Rm4ScienceCapabilityRegistry`：正式能力注册表 v1.0，声明内置/受限/未安装能力及操作列表，`capabilities` 操作直接输出并可校验未知操作/伪造未安装能力；可选能力包（`Rm4OptionalPack`）提供声明式 JSON 规则包的安装/更新/校验/卸载/降级与运行时重载，仅接受纯数据规则且有限抽样一致性只标 `COMPUTED`。
- 公式组件：`MathBlock` 支持长公式横向滚动、全屏 Dialog、复制 LaTeX；动态科学块/函数绘图/模拟器通过 `Rm4ScienceOperations` 结构化协议执行（`executePlotSample` 覆盖 function/implicit/contour/parametric/polar/vector_field/surface3d）；绘图 Canvas 提供无障碍 contentDescription。
- 电力电子：`Rm4PowerSchematic` 声明开关数量/分压电容/复位绕组/整流管/输出电感，供绘制与测试共用；半桥/全桥按双整流脉冲建模（输出纹波频率 2f），正激 1:1 复位限占空比 0.45，反激磁化平均电流满足功率平衡。
- 边界：大型计算跨进程取消/内存硬限额、任意符号化简/非多项式符号积分、严格误差认证、通用学科能力包（当前可选包仅承载声明式符号重写规则）、交互组件触摸轨迹仪器化与全领域独立审查仍是明确缺口；不得把规则重写抽样一致宣称为严格符号等价。
