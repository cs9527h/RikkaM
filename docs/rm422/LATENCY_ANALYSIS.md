# RikkaM 4.2.2 响应链路耗时审计与优化定位报告（RM422 诊断工作包）

> 基线分支：`feat/rm-4.2.2-intelligent-reading`（仓库 `cs9527h/RikkaM`，本地路径 `/home/user/rm421`）。
> 审计方式：静态阅读源码（Grep/Read），未运行 APK、未调用真实模型 API。
> **测量口径声明**：当前环境未配置可用的真实外部模型 API，本报告**不提供任何实测毫秒数**；所有耗时数值均标注为「未测量」，不以本地模拟数据或静态推断冒充实测。表中「现状结论」区分：
>
> - **【已证实】**：源码路径与行为可直接读证；
> - **【推断】**：由源码结构合理推断，需真机/真实 API 测量确认；
> - **【未测量】**：耗时大小、发生频次或影响尚未取得运行时数据。

## 一、请求与渲染链路总览（源码路径）

正常一轮对话的调用链（均为源码证实）：

1. `ChatVM.handleMessageSend` — `app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ChatVM.kt:281-286`
2. `ChatService.sendMessage` — `app/src/main/java/me/rerere/rikkahub/service/ChatService.kt:631-640`（收件箱入队，`dispatchInbox` 671-684）
3. `sendQueuedMessage` — `ChatService.kt:686-738` → `runTurn` — `ChatService.kt:912`
4. `ChatRequestFactory.createContext` — `ChatService.kt:960`（模型/路由/工具解析）
5. `ChatRequestFactory.createAgent` → `buildStep` — `ChatService.kt:1002-1023`；`buildStep` 位于 `app/src/main/java/me/rerere/rikkahub/data/ai/ChatRequestFactory.kt:525-631`
6. `runAgent(request, hooks).flowOn(Dispatchers.IO).collect { … }` — `ChatService.kt:1025`
7. 流式事件回写会话状态（`MessageUpdated` 等）→ UI 重组 → `ChatMessage` → `Rm4MessageContent` 渲染。

后台额外请求（与正文回答路径并行，不阻塞首条正文展示）：

- 标题生成：`ChatService.kt:1143` → `generateTitle` `1398-1432`；默认 `enableAutoTitle = true`（`Settings.kt:54`），快速模型缺失时回退当前会话模型（`ConversationMetaGenerator.kt:40`）。
- 追问建议：`ChatService.kt:1144` → `generateSuggestion` `1436-1458`；默认 `enableSuggestion = true`（`Settings.kt:61`），仅快速模型可用时发起（`ConversationMetaGenerator.kt:57`）。
- 记忆整理：`ChatService.kt:1145` → `MemoryConsolidationScheduler.onTurnFinished`；空闲 2 分钟防抖、攒满 6 轮提前触发（`MemoryConsolidationScheduler.kt:120-121, 139-159`），使用独立整理模型（`MemoryConsolidator.kt:276`），跑在 `Dispatchers.IO`（`MemoryConsolidator.kt:210`）。
- 上下文压缩摘要：仅在达到阈值时中途触发（`ChatService.kt:1011`；`ChatRequestFactory.kt:469-522`），属于条件性额外请求。
- 图片 OCR/视觉识别：仅当消息携带图片且本地 OCR 不满足时发起远程模型请求（`OcrTransformer.kt:203, 206-259`），`UsageSource.OCR` 标记。
- 多模型对比回答（`ParallelAnswerService`）：仅由用户在对比面板显式选择多模型后启动（`ParallelAnswerService.kt:40-62`），**不是**默认隐藏的第二次生成。

## 二、任务书第三节：完整耗时分解表

| # | 耗时项 | 源码位置 | 现状结论（置信度） | 4.2.2 可定位的优化方向 |
| --- | --- | --- | --- | --- |
| 1 | 用户点击发送至实际发起请求 | `ChatVM.kt:281-286`；`ChatService.kt:631-640, 671-684, 686-738, 912, 960` | 【已证实】点击后仅入队/状态更新，随后在 IO 协程内做上下文初始化与历史补齐；主线程不做模型调用。【未测量】点击到首包的实际毫秒数。 | 复核 `ensureFullHistory` / 历史落库是否在请求前串行等待；必要时把不阻塞首包的落库动作后移。 |
| 2 | 上下文组装与系统提示词构建 | `ChatRequestFactory.kt:525-631`（`buildStep`）；`buildSystemPrompt` `640-676`；输入转换链 `547-555`；记忆召回 `561-565`；连续性注入 `599` | 【已证实】系统提示词每轮按请求拼装一次（人设 648-656、工具说明 659-662、RM4 富媒体协议 665-668、记忆规则 672-675）；同轮多步工具循环复用召回结果（`206-213`）。【推断】长会话历史逐条过转换链存在本地字符串处理成本。【未测量】组装耗时。 | 保持系统前缀逐字稳定以命中服务商提示词缓存；对转换链结果做按消息 ID 复用；测量转换链在长会话下的占比。 |
| 3 | 网络连接与服务端响应（首包前等待） | `runAgent` 收集 `ChatService.kt:1025`；请求参数 `ChatRequestFactory.kt:612-629` | 【已证实】连接建立、鉴权、排队与首 Token 前的服务端排队均在服务端/网络侧；客户端只能观测起点，不能消除。【未测量】各段占比。 | 客户端侧可做：复用连接、保留预热会话；首包前保持界面状态可取消。无法在客户端压缩服务端排队与模型推理。 |
| 4 | 首个推理（思考）Token 耗时 | 流式事件回写 `ChatService.kt:1027-1031` | 【已证实】推理 Token 由服务端生成；客户端不做思考文本的本地解析阻塞。【未测量】TTFT（推理）。 | 无客户端优化空间；可在诊断中单独打点区分推理首 Token 与正文首 Token。 |
| 5 | 首个正文 Token 耗时 | 同上；正文渲染入口 `ChatMessage.kt:616-639` | 【已证实】正文 Token 流式追加；显示节奏经 ~20fps 节流（见 #9）。【未测量】正文 TTFT。 | 同 #4；确保思考阶段不阻塞正文区域的占位与滚动。 |
| 6 | 首个可见正文渲染耗时 | `MaterialMarkdown.kt:83-100`（已有 `MarkdownRenderTiming` 首次布局计时）；`ChatMessage.kt:623` | 【已证实】已有「组合开始 → `onGloballyPositioned` 首次回调」的单次渲染计时（`MarkdownRenderTiming.kt:35-66`），流式期间不测半文档。【未测量】可见首段布局的 p95/p99。 | 把富媒体解析/布局耗时并入同一口径；避免首段正文等待后续组件完成（见 #10）。 |
| 7 | 模型推理阶段耗时（思考段） | 服务端；客户端仅接收与展示 | 【已证实】推理长度由服务端 `reasoningLevel` 与模型决定（参数 `ChatRequestFactory.kt:618`）。【未测量】推理时长占比。 | 客户端不能缩短推理；不得通过强制关闭思考或删减知识制造速度提升（任务书第十节约束）。 |
| 8 | 正文生成速度（Token/s） | 流式收集 `ChatService.kt:1025`；状态回写 `1027-1031` | 【已证实】生成速度主要由服务端输出速率决定；客户端按节流节奏刷新界面。【未测量】实测 Token/s 与波动。 | 客户端侧保证每帧刷新成本低于到达节奏，避免本地解析反压流式接收。 |
| 9 | 富媒体协议解析耗时 | `Rm4MessageContent` `Rm4RichRenderer.kt:293-354`；`prepare` 入口 `Rm4RichRenderer.kt:300`（实现 `Rm4NativeRichMedia.kt:95`）；一致性检查 `Rm4RichRenderer.kt:324-332`；段拆分/布局 `Rm4RichRenderer.kt:424-446`；`Rm4SemanticLayout.kt:154, 358` | 【已证实】`prepare` 每帧（约 20fps）由 `remember(content, streaming)` 触发，内含逐块本地表达式求值（`Rm4NativeRichMedia.kt:971, 992-1003`）；一致性检查在流式期间跳过、结束后做一次校验（`324-332`）；技术 Markdown 拆分与 `organize` 已按 segment 粒度记忆复用（`427-443`）。这些 `remember {}` 块在主线程组合期同步执行。【未测量】单帧解析耗时。 | 把整条 `prepare` 接入已落地的前缀增量解析缓存（见 3.7）；已闭合段落/协议块不再随新帧重解析；重计算移出组合期（见 #11、第三节）。 |
| 10 | 本地计算、图表采样与渲染 | 图表采样已后台化：`Rm4RichRenderer.kt:1540-1547`（`Dispatchers.Default`，40ms 防抖，1800ms 超时）、`3772-3776`；语义布局/拆分在主线程组合期（见 #9） | 【已证实】图表函数/曲线采样已脱离主线程；普通 Markdown 重排在组合期完成。【推断】复杂文档下语义布局分组与重复求值是主线程主要本地成本。【未测量】采样与布局耗时。 | 把 `organize`、技术 Markdown 拆分移入后台协程/派生状态，结果回到主线程提交；保留现有采样后台化与超时保护。 |
| 11 | 回答完成后的布局与滚动耗时 | `LazyColumn` `ChatList.kt:470`；滚动锚定 `ChatList.kt:389-400, 443`；`animateContentSize` `ChatMessage.kt:352, 567, 656, 696, 716, 887`；分组 `ChatMessage.kt:553` | 【已证实】列表窗口化与锚点已实现；完成后 `animateContentSize` 在非流式时启用。【未测量】完成帧布局/滚动稳定耗时。 | 观察长回答结束帧是否触发整列重排；锚定切换时避免全量 key 表重建（`ChatList.kt:400` 附近已有注释说明）。 |

## 三、任务书第四节：逐项核实问题清单

判定口径：**【已证实】** = 源码可直接读证；**【推断】** = 结构推断，待运行时确认；**【未测量】** = 影响大小无数据。

### 3.1 重复注入系统提示词 —— 未发现重复注入

- 【已证实】系统提示词只在 `buildBaseMessages` 中合成一条 `isSynthetic` 系统消息（`ChatRequestFactory.kt:679-689`）；`buildSystemPrompt` 按本次请求拼装一次（`640-676`）。
- 【已证实】RM4 富媒体协议说明仅在 `enableRichUi` 且模型为 CHAT 类型时追加一次（`665-668`；开关默认开 `Settings.kt:222`）；提示词文本为稳定常量（`Rm4RichUiPrompt.kt:10-39`），不随轮次拼接。
- 【已证实】记忆写入规则放入系统消息保持逐字稳定；随问题变化的召回结果作为问题之后的一条合成消息发出，不进系统消息（`672-675, 599`）。
- 风险点【推断】：提示词拼装字符串本身在每轮 `buildString` 重建，成本很小；前缀缓存友好性取决于服务商侧，需真实 API 观测前缀命中率。

### 3.2 富媒体提示词随会话轮次重复累积 —— 未发现提示词累积；历史协议文本回传存在上下文膨胀风险

- 【已证实】系统提示词不进入历史消息（见 3.1）；轮次间累积的是**历史助手回复正文**，其中包含模型上一轮输出的 `rm4-ui` 围栏 JSON。
- 【已证实】输入转换链中**未发现**把历史助手消息里的 `rm4-ui` 协议块剥离或脱敏的转换器（已逐一审阅 `data/ai/transformers/` 下各转换器；`RegexOutputTransformer` 仅做用户正则替换，`ThinkTagTransformer` 仅处理思考标签）。
- 【推断】多轮富媒体对话中，历史围栏 JSON 会随上下文反复回传，增加输入 Token 与首包前处理成本；具体膨胀比例【未测量】，需真实请求统计输入 Token 对照。
- 【已证实】历史富媒体内容必须保留用于旧消息还原与备份兼容（任务书第五节约束），不能简单删除；后续可评估「历史助手消息中的协议块折叠为精简引用」一类兼容方案，需先做 Token 对照再实施。

### 3.3 不必要的上下文膨胀 —— 部分证实，需量化

- 【已证实】历史按 `contextMessageLimit` 裁剪并支持置顶消息（`ChatRequestFactory.kt:542-546, 688`）；压缩检查点带续接提示（`706-724`）。
- 【已证实】召回内容作为单条合成消息注入，位置固定在本轮问题之后（`597-599`），多步工具循环间不漂移。
- 【推断】除 3.2 的协议文本回传外，OCR/图片说明、工作区提示等注入项随转换链逐条追加；长会话本地字符串处理存在成本。【未测量】各注入项实际 Token 占比。

### 3.4 重复模型请求或隐藏的二次生成 —— 正文路径无隐藏二次请求；后台请求默认开启但并行不阻塞

- 【已证实】正常文本聊天一轮只发起一次 `runAgent` 请求（`ChatService.kt:1025`）；未发现正文之外的默认隐藏生成。
- 【已证实】标题（`enableAutoTitle` 默认开）与建议（`enableSuggestion` 默认开）在生成结束后并行发起，走 IO 调度器（`ChatService.kt:1398, 1436`）；标题在快速模型缺失时回退当前会话模型（`ConversationMetaGenerator.kt:40`），建议仅快速模型可用时发起（`57`）。
- 【已证实】记忆整理空闲 2 分钟防抖、6 轮上限（`MemoryConsolidationScheduler.kt:120-121, 139-159`）；压缩摘要为阈值条件触发；图片 OCR 为附件条件触发；多模型对比为用户显式操作。
- 优化建议【推断】：若后台请求与首包竞争同一提供商配额，可能间接抬高 TTFT；可在设置中明确后台请求开关，并在真实环境记录每次后台请求的来源与用量（现有 `UsageSource` 标记已具备区分能力）。

### 3.5 不必要的工具定义注入 —— 工具按会话配置挂载，未见冗余追加

- 【已证实】有效工具 = 会话工具 + 按本地图片动态挂载的检查工具（`ChatRequestFactory.kt:358-370`）；工具说明随工具列表逐条进系统前缀（`659-662`）。
- 【已证实】动态图片检查工具仅在模型支持图片输入且有本地图片时挂载（`358-369`）。
- 【推断】关闭工具的助手不应携带工具定义；未发现额外注入的固定工具描述。需在真实请求中核对工具数量与前缀长度。

### 3.6 意外提高模型推理预算 —— 客户端未主动放大推理

- 【已证实】推理级别取助手配置 `reasoningLevel`（`ChatRequestFactory.kt:618`）；客户端未在请求中追加「详细/逐步」类强制指令。
- 【已证实】RM4 任务类型检测为本地关键词/模态判断，不发模型请求（`Rm4Intelligence.kt:150-216`，调用点 `ChatRequestFactory.kt:270-303`）。
- 【未测量】服务端实际思考长度与预算，需带真实 API 记录。

### 3.7 每收到一个 Token 就重新解析整条消息 —— 部分证实：已节流并做段级复用，整条 `prepare` 仍按帧重跑

- 【已证实】文本显示节奏节流：`rememberThrottledStreamingText` 默认 50ms（`StreamingText.kt:21-40`），调用点 `ChatMessage.kt:623`；正则替换结果按 `(显示文本, 助手)` 记忆复用（`ChatMessage.kt:626-639`）；正则编译结果有缓存（`Assistant.kt:117-131, 133-157`）。
- 【已证实】一致性检查在流式期间跳过、结束后做一次确定性校验（`Rm4RichRenderer.kt:324-332`）；技术 Markdown 拆分与 `organize` 已按 segment 粒度 `remember` 复用（`Rm4RichRenderer.kt:427-443`）。
- 【已证实】`prepare` 仍由整条消息内容触发（`Rm4RichRenderer.kt:300`）；逐块本地表达式求值在归一化阶段执行（`Rm4NativeRichMedia.kt:971, 992-1003`）。
- 【已证实】独立的前缀增量解析缓存对象 `Rm4IncrementalParseCache` 已落地（稳定前缀复用、尾部重解析、不安全时回退整条解析，`data/ai/rm4/Rm4IncrementalParseCache.kt`），**截至本审计尚未在渲染链路接线**（未被 `Rm4MessageContent` 调用）。
- 【推断】长回答 + 多组件时，整条 `prepare` 的按帧重跑是流式期间主线程本地成本的主要剩余来源；【未测量】单帧耗时与掉帧频次。
- 优化方向：把 `Rm4MessageContent` 接入 `Rm4IncrementalParseCache`；已闭合段落/协议块解析结果按段复用；流结束后再做一次完整校验；未闭合协议块保持占位，不阻塞前面正文。

### 3.8 主线程执行复杂 JSON 解析、数学计算或图表采样 —— 部分证实：采样已后台化；解析/求值/布局仍在主线程

| 操作 | 线程位置（源码证据） | 判定 |
| --- | --- | --- |
| 图表函数/曲线采样 | `Dispatchers.Default`，40ms 防抖 + 1800ms 超时：`Rm4RichRenderer.kt:1540-1547, 3772-3776` | 【已证实】已后台化 |
| `Rm4NativeRichMedia.prepare`（围栏识别、JSON 解码、逐块本地表达式求值） | `remember(content, streaming)` 组合期同步执行：`Rm4RichRenderer.kt:300`；实现 `Rm4NativeRichMedia.kt:95`；求值 `Rm4NativeRichMedia.kt:1003` | 【已证实】主线程同步 |
| 一致性检查（本地解析变量、逐输出求值） | 流式期间跳过，结束后一次校验：`Rm4RichRenderer.kt:324-332`；求值 `Rm4ExplanationConsistency.kt:103-106` | 【已证实】非流式组合期同步；流式不参与 |
| 语义布局分组 / 技术 Markdown 拆分 | 段级 `remember` 组合期同步：`Rm4RichRenderer.kt:427-443`；`Rm4SemanticLayout.kt:154, 358` | 【已证实】主线程同步 |
| 普通 Markdown 解析/排版 | 组合期 `MaterialMarkdown` / `BetterMarkdown`：`MaterialMarkdown.kt:106-115` | 【已证实】主线程；已有渲染计时口径 |
| 长截图分段、图片准备 | 输入转换链，协程上下文：`Rm4ImagePrepareTransformer.kt`；OCR 后台判定 `OcrTransformer.kt:296-302` | 【已证实】不在主线程阻塞 |

### 3.9 等待完整富媒体结构后才显示已生成正文 —— 未发现阻塞正文

- 【已证实】流式未闭合的 `rm4-` 围栏置 `pending`，先渲染已解析出的 Markdown 段，并给出低干扰占位文案（`Rm4NativeRichMedia.kt:121-123, 133-137`；`Rm4RichRenderer.kt:301-319, 347-353`）。
- 【已证实】协议未命中时正文走普通 Markdown 分支，不等组件（`Rm4RichRenderer.kt:303-319`）。
- 【推断】首段可见前的同一组合帧内仍要完成段级拆分/`organize` 等本地计算；一致性检查已推迟到流结束后。【未测量】首段可见时间是否受本地计算影响、是否可感知。

### 3.10 重复 Compose 重组及布局测量 —— 已有节流与记忆复用，仍有按帧整条重算空间

- 【已证实】分组按 `parts` 记忆（`ChatMessage.kt:553`）；正则结果按文本/助手记忆复用（`626-639`）；富媒体解析按内容记忆、段级拆分/布局按 segment 记忆（`Rm4RichRenderer.kt:300, 427-443`）。
- 【已证实】`animateContentSize` 仅在非流式时挂到修饰链（`ChatMessage.kt:656, 696, 716`），流式期间不做尺寸动画插值。
- 【推断】节流帧之间内容变化仍会触发整条富媒体管线重组；组件级状态（共享参数、控件）未在每帧重建（`Rm4RichRenderer.kt:335`）。【未测量】重组次数与帧耗时分布。

### 3.11 缓存失效、重复计算与无意义状态更新 —— 局部存在按帧重算

- 【已证实】正则编译缓存 10 分钟/128 条（`Assistant.kt:117-120`）；图表采样防抖并在参数快速变化时取消旧任务（`Rm4RichRenderer.kt:1540-1547, 3772-3776`）。
- 【已证实】同一轮多步工具循环复用记忆召回（`ChatRequestFactory.kt:206-213`）。
- 【推断】段级复用已落地，但整条 `prepare` 尚未接入前缀增量缓存（见 3.7）；富媒体解析在流式帧间仍存在按帧重算，属于 4.2.2 优先定位的本地重复计算点。

## 四、客户端可改善与不可改善的边界

### 4.1 客户端可以改善（有源码依据）

1. **流式本地管线成本**：接入已落地的前缀增量解析缓存；语义布局、技术 Markdown 拆分等剩余主线程组合期计算可后台化后回主线程提交（一致性检查已推迟到流结束后；对应 3.7、3.8、3.11）。
2. **每帧整条重解析**：按段增量解析，流结束后做一次完整校验；未闭合块保持占位（3.7、3.9）。
3. **后台请求可见性与配额竞争**：记录标题/建议/记忆整理/OCR 的来源、用量与耗时；必要时提供开关，避免与首包竞争同一提供商配额（3.4）。
4. **前缀缓存友好性**：保持系统前缀逐字稳定；测量输入 Token 与前缀命中率，减少随轮次变化的注入内容进入前缀（3.1、3.2）。
5. **历史协议文本回传**：在兼容旧消息/备份的前提下，评估历史围栏 JSON 的精简回传方案，先做 Token 对照再实施（3.2）。
6. **本地测量口径**：接入本工作包新增的 `Rm422LatencyTrace`，把发送→组装→首 Token→首可见→解析→渲染→完成各段打点落到同一口径（见第六节）。

### 4.2 客户端不能改善（服务端/网络侧）

1. 服务端排队、鉴权与模型推理耗时（思考段与正文段生成速度）；客户端无法压缩。
2. 网络往返、跨网链路与服务商限流；客户端只能观测，不能消除。
3. 模型输出长度、思考深度与知识覆盖；不得通过强制关闭思考、降低回答质量、删减必要功能换取速度（任务书第十节）。
4. 服务商侧提示词缓存命中率；客户端只能保持前缀稳定，命中率由服务商策略决定。

## 五、测量方法（待真实 API 环境执行）

### 5.1 环境与对照组合（任务书第十节）

同条件对照，模型、API 服务商、推理预算、上下文、网络问题保持一致，多轮测试取中位数与波动范围：

- A. 4.2.1 开启富媒体；
- B. 4.2.2 开启富媒体；
- C. 4.2.2 关闭富媒体。

### 5.2 必须记录的指标

- 系统提示词 Token 数（分词器分别记录，`cl100k_base` / `o200k_base` 或厂商对应分词器）；
- 实际请求输入 Token、推理 Token（服务端提供时）、输出 Token；
- 首 Token 耗时（区分推理首 Token / 正文首 Token）、首个可见正文耗时、完整回答耗时；
- 本地解析与渲染耗时（单帧 p95/p99、富媒体管线各段）；
- 实际模型请求次数（正文 / 标题 / 建议 / 记忆整理 / OCR / 压缩）；
- 峰值内存与 PSS、帧耗时 p95/p99。

### 5.3 当前口径限制（如实标注）

- 当前环境**未配置真实模型 API**，本报告所有「耗时」「占比」「Token 膨胀」均为静态审计结论，**未做线上实测**；不得把静态推断写成实测数据。
- 现有渲染计时：`MarkdownRenderTiming` 仅在非流式、文档 256B–64KiB 区间记录一次（`MarkdownRenderTiming.kt:24-30, 40-44`），流式期间不落样本。
- 后台请求用量已有 `UsageSource` 与 `DiagnosticsMetrics` 记录路径；标题/建议/整理的实际触发频次需在真实会话中核对。

### 5.4 建议接线打点位置（供主代理后续接入 `Rm422LatencyTrace`）

| 阶段 | 建议接线点 |
| --- | --- |
| `SEND_TAP` | `ChatVM.handleMessageSend` 入口（`ChatVM.kt:281`） |
| `CONTEXT_ASSEMBLY` / `SYSTEM_PROMPT` | `runTurn` 内 `createContext` / `buildStep` 前后（`ChatService.kt:960`；`ChatRequestFactory.kt:534, 547`） |
| `REQUEST_SENT` | 进入 `runAgent` 收集前（`ChatService.kt:1025`） |
| `FIRST_REASONING_TOKEN` / `FIRST_CONTENT_TOKEN` | 流式事件首次区分思考/正文回写（`ChatService.kt:1027-1031`） |
| `FIRST_VISIBLE_RENDER` | 首段正文 `onGloballyPositioned` 首次回调（`MaterialMarkdown.kt:95-100` 口径） |
| `REASONING_DONE` / `CONTENT_DONE` | 思考段结束事件、流结束事件 |
| `RICH_PARSE` / `RENDER_FRAME` | `prepare` / 一致性检查 / 布局前后（`Rm4RichRenderer.kt:300, 324-332, 427-443`） |
| `COMPLETED` | 回答结束、布局锚定稳定后（`ChatService.kt:1120-1136` 附近） |

## 六、本工作包新增的诊断组件

- 生产文件：`app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm422LatencyTrace.kt`
  - 纯 Kotlin/JVM，无 Android 依赖，可直接跑单测；默认关闭，关闭时不读时钟、快照为空。
  - `begin(turnId)` / `mark(turnId, Stage)` / `finish(turnId)` / `snapshot(limit)` / `setEnabled(Boolean)` / `clear()`；内存环形缓冲上限 32 轮。
  - 仅存 turnId 的截断 SHA-256 哈希与阶段时间戳；不存正文、提示词、URL、Key 等敏感字段；并发集合 + 对象锁保护。
- 测试文件：`app/src/test/java/me/rerere/rikkahub/data/ai/rm4/Rm422LatencyTraceTest.kt`
  - 覆盖：阶段差值计算、未 begin 打点安全、重复阶段只记首次、乱序安全、容量淘汰、`clear`、禁用不记录、不保留原始 turnId/文本。
- 说明：仓库中同批出现的 `Rm4IncrementalParseCache` 及其测试属于另一工作项，不在本工作包新增/修改范围内；本包仅在 3.7、3.11 中对其接线状态做现状记录。

## 七、风险点与待办

1. **未实测**：所有耗时数值、帧 p95/p99、内存/PSS 均需真机 + 真实 API 环境补齐；本报告结论不得作为性能提升依据对外宣称。
2. **历史协议回传膨胀**：需真实请求统计多轮富媒体对话的输入 Token，确认是否需要做兼容精简（3.2）。
3. **主线程重算**：整条 `prepare`、`organize`、`splitTechnicalMarkdown` 的后台化/增量化改造需先补帧耗时测量，再按数据定位优先级；改造时保留现有取消/重生成/切换会话的安全语义。
4. **后台请求竞争**：标题/建议默认开启，需在真实环境观察其与首包请求的配额竞争；如影响 TTFT，再评估默认开关或错峰策略。
5. 本工作包未修改任何现有生产/测试/文档文件；接线、对照实测与自然提问验收由后续工作项承接。
