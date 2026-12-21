# RikkaM 4.0 基线审计（2026-12-21）

基线：`master` @ `5c32709a1`（3.6.1 正式版，versionCode 116）。本审计只记录实际读到的代码，不假设上游能力。

## 已有可复用能力

| 领域 | 现有实现 | 结论 |
| --- | --- | --- |
| 模型定义 | `ai/.../provider/Model.kt`：`ModelType`（CHAT/IMAGE/EMBEDDING）、`Modality`（TEXT/IMAGE/AUDIO/VIDEO）、`ModelAbility`（TOOL/REASONING）、`BuiltInTools`（Search/UrlContext/ImageGeneration）、`ModelPricing` | 可扩展能力注册表，无需改数据库 |
| 路由 | `data/ai/routing/ModelRouter.kt`：RM3-106 按模态/工具/推理/上下文硬门禁 + 成本/速度/质量加权 + 单请求预算；`ChatRequestFactory.createContext` 在 `assistant.modelRouting.enabled` 时调用 | 已有单模型路由，但无任务类型、辅助模型、回退链、去重缓存与费用台账 |
| 多服务商 | `ai` 模块覆盖 OpenAI/Google/Claude 等协议；`mediagen` 模块已有 OpenAI Images、阿里通义万相（aliyun）、apimart、minimax、openrouter、volcengine 适配器及 `MediaGenerationManager` | 图像能力已有独立服务层与设置，但没有接入聊天工具闭环 |
| OCR | `data/ai/transformers/OcrTransformer.kt`：仅在主模型不支持 IMAGE 输入时，把本地图片交给 `settings.ocrModelId` 模型输出文本，带 3 天缓存 | 是“纯文本降级”链路；无本地 OCR、无图像分段/定位/置信度、无视觉+OCR 融合 |
| 工具 | `ChatToolFactory` 汇总 `LocalTools`、MCP、工作区、记忆、子 Agent；`ChartDisplayTool` 已能输出 line/bar/scatter 图表并渲染 | 没有图像生成/编辑、图片搜索、交互式函数绘图等工具 |
| 富 UI | `data/model/GenUiDocument.kt` + `GenUiRenderer.kt`：版本 1 JSON 文档，仅用于工作区 `.rikkahub/ui.json` 页面；支持 column/row/card/text/input/textarea/select/toggle/button/chart(line/bar/scatter)/flow/board/divider | 与聊天消息完全未连接，无流式解析、无饼图/散点/时间轴/对比/测验/SVG/下载/引用等组件 |
| 消息渲染 | `ChatMessage.kt` → `MarkdownBlock`（BetterText，支持 LaTeX、代码、表格、Mermaid、图片、引用）与 `ChartBlock` | 无混合结构化消息协议；仅 `showAssistantBubble` / `splitAssistantBubbleByParagraph` 两种显示开关，没有经典/简洁/舒适三套排版模式 |
| 设置 | `DisplaySetting`（气泡、字体比例、思考折叠等）与 `Assistant.modelRouting` | 新增字段可带默认值做无损迁移 |

## 主要缺口（对应 RM4 台账）

1. 无统一任务类型/能力注册表；无法按文本、推理、视觉、OCR、生图、改图、文档、检索、本地绘图、结构化 UI 自动调度辅助模型。
2. 无请求合并、结果缓存、超时取消、费用台账；重复请求与失败回退依赖各处零散逻辑。
3. 视觉链只有“主模型不支持图片 → OCR 文本”一条路径，缺少 DeepSeek Flash 等原生视觉优先、长截图分段、局部裁剪、自适应分辨率与不确定性提示。
4. `mediagen` 未进入聊天工具层，用户无法用自然语言生成/编辑图片并把结果嵌入消息。
5. 无独立于模型的版本化富媒体消息协议；GenUI 与聊天割裂。
6. 无交互式参数驱动可视化（函数图像、电路/波形、学习模拟器）；不允许用付费生图替代确定性计算。
7. 聊天体验仍以 Markdown 单块为主，缺统一的无气泡信息密度、公式/表格/图片混合与三套排版模式。

## 本次实际交付边界

本次从审计开始落地第一批可运行基础设施（见 `docs/rm4/DEV_LEDGER.md`），其余任务明确保持未完成，不虚报。
