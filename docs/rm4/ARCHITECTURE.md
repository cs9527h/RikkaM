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
- `Rm4OcrPackManager`：固定 SHA-256/大小清单（tesseract.min.js、worker.min.js、core simd-lstm、chi_sim fast 4.0.0）；支持默认源/镜像 URL、流式下载进度、取消、重试、staging 原子替换、校验与删除。
- `Rm4LocalOcrEngine`：Android WebView 拦截 `https://appassets.androidplatform.net/pack/` 白名单，其余请求 403；加载本地 tesseract.js 识别并返回文本/置信度。`OcrTransformer` 本地优先，失败回退远程 OCR 模型（受跨服务商开关约束）。

## 4. RM Image

- `MediaCreationService` 统一管理生图/改图任务：持久化任务与版本、进度快照、取消（OkHttp `cancelOnCancellation` + 半成品清理）、重试门禁、`resumePending` 重启恢复（`mediaResumeDisposition` 可测）、输出文件落盘并嵌入 `UIMessagePart.Image`、真实 usage 记账。
- `ImageGenerationTool`：校验尺寸/宽高比/数量/参考图能力；按预算拦截；默认需要工具审批；支持公网 URL、应用文件、`content://`。
- 重试/进度/历史/恢复已有单测和既有仪器化覆盖；真实厂商调用无 Key 待验收。

## 5. RM Rich UI 与 RM Interactive

- 协议 v1：`heading/text/markdown/math/table/chart/timeline/comparison/details/quiz/tool_status/sources/file/function_plot/callout/image/images/image_carousel/flow/mindmap/writing/circuit/waveform/simulator/answer` 等；限额 128KB/100 组件/4 层/16KB 字符串/2000 点/512 表达式。
- `Rm4Expression` 白名单递归下降求值器；`Rm4CircuitEngine`、`Rm4PowerConverterEngine`（BUCK/BOOST/BUCK_BOOST 理想 CCM 计算、纹波、CCM 判定、电感/开关波形）、`Rm4WaveformEngine`、`Rm4SimulatorEngine` 全部本地确定性计算。
- `Rm4SvgSanitizer` 拒绝脚本/事件/外链/DOCTYPE；无 WebView/JS/网络/文件权限的模型代码执行，不调用付费生图生成普通图表。

## 6. 聊天体验与通知

- `ChatLayoutMode`：CLASSIC/COMPACT/COMFORTABLE 携带字号/行高/块间距比例；`ChatMessageVisualHierarchy.specFor(..., layoutMode)` 将间距吸附到 `RmSpace` 令牌。
- 设置「字体大小」区三模式文案与富媒体开关 9 套 strings；公告卡长文 240 字折叠为 4 行可展开。

## 7. 明确未验收 / 缺口

- 真实 DeepSeek Flash/视觉/OCR/生图/联网 API 调用（无 Key）；离线 OCR WebView 真机端到端；OCR 坐标 overlay 与 OCR+辅助视觉融合；RM4 新组件截图基线、无障碍与长会话压力；独立终审；4.0 发布。

## 8. RM Science Engine（通用科学计算与生产调用链）
- `data/ai/rm4/Rm4Science.kt`：不依赖 Android/网络的纯 Kotlin 确定性引擎。`Rm4ScienceResult<T>` 区分 `VERIFIED`（仅运行时代入/残差/求导回验等）、`EXACT`（符号/高精度闭式）、`COMPUTED`（确定性浮点求值）、`APPROXIMATE`（带误差估计/收敛标记数值方法）、`UNSUPPORTED`、`ERROR`，并携带单位/精度/误差估计/收敛/适用条件。提供 `Rm4Complex`、`Rm4Matrix`（列主元、相对容差、非有限拒绝、范数）、`Rm4Polynomial`（符号导数/积分回验）、`Rm4ScienceEngine`（高精度 DECIMAL128 含负整数幂、复数、矩阵与线性求解、多项式方程回代残差校验、Richardson 数值导数/偏导、自适应 Simpson 积分收敛/误差、RK4 ODE 双步长误差、统计/回归边界、正态 CDF、Lagrange 插值、SI 七基本量纲/复合单位/温度/表达式量纲检查、依赖变量拓扑与循环检测、7 模式绘图采样与不连续切段）。超出能力时明确 UNSUPPORTED/ERROR，不编造结果。
- `Rm4RichProtocol.kt` 的 `Rm4Expression`：严格优先级（`-2^2=-4`、`(-2)^2=4`、`2^-2=0.25`、`2^3^2=512`），未定义变量/除零/定义域外/未知函数返回结构化错误，不再默认 `x=0`。
- `data/ai/rm4/Rm4ScienceOperations.kt`：版本化科学操作协议 v1.0（27 个操作），固定响应包含 `protocol_version/operation/ok/status/verification/message/display_latex/structured_expression/result/meta`；`display_latex` 仅回传展示，实际求值只读取机器表达式/结构化参数；统一处理矩阵/线性求解残差、高精度/复数、微积分/ODE、统计/回归/插值、单位/量纲/依赖、绘图采样、抛体模拟与能力探测。
- `data/ai/tools/local/Rm4ScienceTool.kt`：`science_compute` 工具与完整 JSON Schema，经 `LocalToolOption.ScienceEngine` 注册到 LocalTools、默认助手与预设安装器，模型可实际调用；不执行模型生成代码。
- `Rm4ScienceExport.kt`：结构化结果 JSON（schema v1），保留 display_latex、实际变量/依赖解析、每个输出的值/状态/精度/误差与适用条件；渲染器提供复制结果、复制 JSON、系统文件选择器导出 JSON 与参数 `rememberSaveable` 恢复/恢复默认。
- `Rm4RichProtocol`：`science_calc`（variables 含 name/label/unit/min/max/default/step/control/options/description；outputs；dependencies；assumptions；plotExpressions；expression；text）与 `science_plot`（function/implicit/parametric/polar/vector_field/contour/surface3d）；128KB/100 块/4 层/512 字符表达式限额。
- `Rm4RichRenderer`：Compose 原生控件与 Canvas 绘图；参数/依赖变化本地即时重算；绘图在 `Dispatchers.Default` 后台采样（40ms 抖动 + 1.8s 超时 + 取消），等比例坐标/裁剪/刻度/图例，不阻塞主线程或绘制阶段。
- 视觉/OCR 收尾：`ModelRoutingConfig.visionTimeoutSeconds` 可配置辅助视觉/OCR 超时（5..300 秒，默认 90），`OcrTransformer` 预算门禁 `ocrBudgetRejection` 覆盖显式指定 OCR 模型，不能绕过单请求预算。
- `Rm4ScienceCapabilityRegistry`：正式能力注册表 v1.0，声明内置/受限/未安装能力及操作列表，`capabilities` 操作直接输出并可校验未知操作/伪造未安装能力；可选能力包安装/更新/校验/卸载/降级仍为缺口。
- 公式组件：`MathBlock` 支持长公式横向滚动、全屏 Dialog、复制 LaTeX；动态科学块/函数绘图/模拟器通过 `Rm4ScienceOperations` 结构化协议执行（`executePlotSample` 覆盖 function/implicit/contour/parametric/polar/vector_field/surface3d）；绘图 Canvas 提供无障碍 contentDescription。
- 电力电子：`Rm4PowerSchematic` 声明开关数量/分压电容/复位绕组/整流管/输出电感，供绘制与测试共用；半桥/全桥按双整流脉冲建模（输出纹波频率 2f），正激 1:1 复位限占空比 0.45，反激磁化平均电流满足功率平衡。
- 边界：可选能力包安装/更新/校验/卸载/降级、大型计算跨进程取消/内存硬限额、任意符号化简/非多项式符号积分、严格误差认证、相量/几何/矩阵变换/统计分布/时间序列/动画/表图联动、完整公式排版与全领域独立审查仍是明确缺口。
