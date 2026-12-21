# RikkaM 4.0 架构说明（实现现状）

> 本文只描述已经落盘的真实代码；未实现或被标记为“待验收”的能力不会写成已完成。

## 1. 总体分层

```
聊天消息 (Markdown + ```rm4-ui 富媒体块)
        │
        ├── Rm4RichProtocol ──► Rm4RichParseResult ──► Rm4RichRenderer (Compose 原生)
        │        （版本化 JSON、限额校验、流式回退、纯文本降级）
        │
ChatRequestFactory.createContext
        ├── Assistant.modelRouting.rm4Mode == null ──► ModelRouter（3.6.x 成本/速度/质量加权）
        └── Assistant.modelRouting.rm4Mode != null ──► Rm4IntelligenceRouter
                 ├── Rm4TaskDetector（文本/图片/文档 → 任务类型）
                 ├── Rm4CapabilityRegistry（确定性能力探测 + fingerprint 缓存）
                 ├── 五模式选择 + 预算/币种/上下文硬门禁 + 最多 3 个回退候选
                 └── 只筛选 CHAT 模型，避免把 IMAGE 模型当聊天模型发送
        │
ChatToolFactory ──► LocalTools
        ├── generate_image / edit_image ──► MediaGenerationManager ──► mediagen 各厂商适配器
        └── 既有记忆/搜索/工作区/MCP/子代理工具保持不变
```

## 2. RM Intelligence（`data/ai/rm4/Rm4Intelligence.kt`）

- **能力注册表**：`Rm4CapabilityRegistry` 依据 `Model` 的模态、能力、内置工具、类型与已知型号命名推导 11 类任务能力；缓存 fingerprint 包含型号、显示名、类型、模态、能力、工具、上下文长度，模型修改后自动重算。
- **任务识别**：`Rm4TaskDetector` 纯本地关键词与附件判断，不额外调用模型。
- **路由模式**：`AUTO`（主模型能力满足则保留主模型）、`ECONOMY`、`QUALITY`、`PRIMARY_ONLY`、`MANUAL`。
- **硬门禁**：能力不支持、上下文不足、预算未配价/币种不一致/超预算均直接淘汰；不会为了“调度”重复调用多个模型。
- **费用与合并**：`Rm4CostLedger` 内存按币种汇总估算；`Rm4RequestCoalescer` 合并相同 key 的并发请求并在成功时按 TTL/LRU 缓存，失败与取消不缓存。
- **旧行为兼容**：`ModelRoutingConfig.rm4Mode` 默认 `null`，旧助手继续走原有 `ModelRouter`；用户可在助手基础设置里选择调度引擎。

## 3. RM Rich UI 协议（`data/ai/rm4/Rm4RichProtocol.kt`）

- 传输载体是普通 Markdown 中的 ` ```rm4-ui ` 围栏块；块外文本仍是 Markdown，历史消息无需迁移。
- 已支持组件类型：`heading`、`text`、`markdown`、`math`、`table`、`chart`（line/bar/pie/scatter）、`timeline`、`comparison`、`details`、`quiz`、`tool_status`、`sources`、`file`、`function_plot`、`callout`、`image`、`images`、`image_carousel`、`flow`、`mindmap`、`writing`。
- 安全与容错：文档 128KB、100 个组件、嵌套 4 层、字符串 16KB、图表点数 2000、表达式 512 字符；`id` 重复、表格行列不一致、测验越界、函数参数非法等直接拒绝并回退原始文本；流式未闭合围栏按普通 Markdown 展示，闭合后下一帧再解析。
- `Rm4Expression` 是白名单递归下降求值器：数字、变量、`+ - * / ^`、括号、`sin/cos/tan/asin/acos/atan/sqrt/abs/ln/log/log10/exp/floor/ceil/pow/min/max/pi/e`；拒绝未知标识符、除零与非有限结果，不使用脚本引擎或反射。

## 4. 渲染与交互（`ui/components/rm4/Rm4RichRenderer.kt`）

- 全部为原生 Jetpack Compose / Canvas 渲染，普通 Markdown 仍走既有 `MarkdownBlock`。
- 图表使用 Canvas 确定性绘制；`function_plot` 提供参数滑块，在本地即时重算并重绘，不再次请求模型、不调用付费生图。
- 图片轮播复用 `ZoomableAsyncImage` 全屏预览；写作块为本地 `OutlinedTextField`，不自动发送。
- 新增文件遵守现有主题 token（`RmSpace` / `RmTheme.shapes`），通过 RM-011 收敛度门禁。
- 助手气泡拆分逻辑遇到 `rm4-ui` 时不再按空行拆散 JSON。

## 5. 图像生成与编辑工具（`data/ai/tools/local/ImageGenerationTool.kt`）

- `generate_image` / `edit_image` 作为本地工具选项按助手开启，仅在用户明确要求时由模型调用。
- 复用 `settings.mediaGenerationProviders` 与 `MediaGenerationManager`：选择已配置 Key 的 IMAGE 模型，改图过滤支持参考图的模型；不硬编码 Key，不绕过已配置提供商。
- 支持公网 URL、应用文件 URI 与 `content://` 输入；`requiresRemoteInputs` 的厂商拒绝本地路径并明确提示。
- 根据 `capabilities(kind)` 校验 `resolution` / `aspect_ratio` / `count` 是否受支持；轮询至终态后下载结果并保存到应用聊天文件目录，作为 `UIMessagePart.Image` 嵌入消息。
- 当前限制：尚未接入统一的费用预算/审批前置校验、后台任务进度通知与跨进程历史管理；这些不勾选完成。

## 6. 聊天体验

- 新增 `ChatLayoutMode`：`CLASSIC`（经典，保留原气泡开关）、`COMPACT`（简洁，无气泡、更紧凑）、`COMFORTABLE`（舒适，无气泡、字号略大、行高更宽松）。
- 设置页「偏好设置 → 界面」可选三档，旧设置反序列化默认经典，不影响旧备份。

## 7. 明确未实现 / 待验收

- DeepSeek Flash 官方视觉接口真实调用验证、多图预处理、长截图分段、本地 OCR 与视觉联合分析。
- 独立 `search_images` 工具（当前依赖既有 `search_web` 返回的 `images[]` 并让模型用 Markdown 嵌入）。
- SVG 内联安全渲染、交互式电路/电力电子拓扑与波形、学习模拟器、数据对比工具。
- 记忆系统/API Prompt Cache 专项的 20K/40K/50K 真实 API 对照（无可用 Key，未执行）。
- 真实接口、截图基线、Android 8.0 真机兼容与长对话压测的完整证据。
