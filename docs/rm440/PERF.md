# RikkaM 4.4.0 请求 / 解析 / 渲染性能审计与对照

> 环境约束：当前仓库无真实外部模型 API Key、无真机实测条件。本文只做源码级性能审计与可复现的本地
> tiktoken Token 分词统计；**不包含、也不虚构任何线上 TTFT、首正文延迟、生成速度或账单毫秒数据**。
> 真实耗时测量步骤见文末「拿到真实凭据 / 真机后的测量方案」。

## 1. 链路变化点（4.2.2 → 4.4.0）

### 1.1 默认普通聊天：系统前缀不再携带富媒体协议段

- 4.2.2：CHAT 模型默认在系统提示词注入完整 `Rm4RichUiPrompt.build()` 协议段（组件、字段、规则、
  别名、选型清单）。
- 4.4.0：默认不再注入该协议段；`richMediaDeclarativeCompat` 默认关闭，只有用户主动开启声明式兼容
  模式（opt-in）且总开关开启、模型为 CHAT 类型时，才注入同一历史常量。
- 收益：每轮固定系统前缀减少一段协议文本；前缀仍保持逐字稳定，不影响提示词缓存友好性。
- 成本：无新增模型请求；普通聊天不承担任何工具定义 Token。

Token 数值（本地 tiktoken 计数，口径与局限见 `docs/rm440/TOKEN_COMPARISON.md`、
`docs/rm440/prompt_tokens.json`）：

| 场景 | cl100k_base | o200k_base |
| --- | ---: | ---: |
| 4.2.2 默认 CHAT 协议段 | 1914 | 1576 |
| 4.4.0 默认普通聊天（不注入） | 0 | 0 |
| 4.4.0 声明式兼容开启（opt-in） | 1914 | 1576 |

### 1.2 富媒体：从「全量协议说明」改为「按需工具调用」

- 4.4.0 富媒体改为本地工具 `rich_media`：工具 description + parameters JSON Schema 只在模型
  具备 TOOL 能力、且工具被装配时随工具列表下发；无 TOOL 能力模型、工具被用户关闭时，请求不含
  工具定义。
- 工具调用结果回传的上下文字节仅在模型实际发起工具调用时发生，属于按需增量，不是每轮固定前缀。
- 旧的 ```rm4-ui``` 渲染链路保留，历史消息中的组件内容仍可原样还原（协议兼容所需）。

工具定义拆分（仅 TOOL 能力模型装配时计入）：

| 组成 | cl100k_base | o200k_base |
| --- | ---: | ---: |
| description | 283 | 283 |
| parameters JSON Schema | 148 | 149 |
| 完整 function 包装 | 455 | 456 |

相对 4.2.2 旧协议段，TOOL 能力模型的固定前缀净变化约 -1459（cl100k_base，-76.23%）/
-1120（o200k_base，-71.07%）Token。注意：工具包装按 OpenAI function 风格序列化，
Anthropic / Gemini 等厂商包装结构不同，包装层 Token 会有差异。

### 1.3 解析与渲染

- 解析器保持既有增量 / 限流行为：流式期间复用已稳定前缀的解析结果，只重解析未闭合围栏尾部；
  本次未改动解析算法、未新增后台线程，也未在每帧做重活。
- 渲染采样沿用既有后台线程路径；诊断轨迹的 `RENDER_FRAME` 只记录首帧本地布局/计算，不在每帧
  重复打点。
- 未为制造速度提升而关闭思考、关闭缓存、删减知识/系统能力或降低安全/渲染能力。

### 1.4 耗时诊断轨迹接线（默认关闭、零敏感内容、低开销）

`Rm422LatencyTrace` 已接入生产请求与渲染链路，阶段枚举：

| 阶段 | 接线位置 |
| --- | --- |
| `SEND_TAP` | 聊天发送入口（`ChatVM.handleMessageSend`） |
| `CONTEXT_ASSEMBLY` | `ChatService.runTurn` 进入上下文组装 |
| `SYSTEM_PROMPT` | `ChatRequestFactory.buildStep` 系统提示词装配完成 |
| `REQUEST_SENT` | 请求交给 agent / provider 流（`runAgent` collect 起点） |
| `FIRST_REASONING_TOKEN` | 流式事件首个推理片段 |
| `FIRST_CONTENT_TOKEN` | 流式事件首个正文片段 |
| `REASONING_DONE` / `CONTENT_DONE` | 推理 / 正文生成结束（Finished 事件） |
| `FIRST_VISIBLE_RENDER` | 消息内容进入组合的首帧可见路径 |
| `RICH_PARSE` | 富媒体 / 围栏解析入口 |
| `RENDER_FRAME` | 首帧本地语义布局 / 计算 |
| `COMPLETED` | 回合结束 / 取消 / 失败统一收口（`finish`） |

开关与隐私口径：

- 设置项 `DisplaySetting.enableLatencyTrace`，**默认 false**；在开发者设置页切换，应用启动时从
  设置恢复状态，切换即时生效。
- 关闭状态下 `begin / ensureBegin / mark / finish` 先判开关早退，不读时钟、不写缓冲。
- 轨迹只存阶段毫秒数与 turnId 的 SHA-256 截断哈希；不存正文、提示词、URL、Key、工具参数；
  不联网上报。缓冲为内存环形缓冲（上限 32 轮），进程退出即清空。
- 多轮 / 工具多步循环共用同一 turnId；解析 / 渲染层无会话上下文的打点使用聚合记录，不按轮次
  强关联。

## 2. 预期收益与成本

| 维度 | 预期收益 | 成本 / 风险 |
| --- | --- | --- |
| 普通聊天前缀 | 每轮系统前缀减少旧协议段 Token（见 1.1） | 无 |
| TOOL 能力模型 | 工具定义显著短于旧全量协议段；按需装配 | 工具描述/Schema 随工具列表下发，占用少量固定前缀 |
| 工具调用上下文 | 结果回传仅在实际调用时发生 | 多步工具循环会累积工具结果上下文（既有行为，未改动） |
| 解析 / 渲染 | 沿用增量解析与后台采样，未新增每帧重活 | 无实测帧耗时数据（见下） |
| 诊断开销 | 默认关闭零开销；开启后仅内存打点 | 开启态下每次打点有一次哈希 / 纳秒读取代价，量级为微秒级 |

## 3. 未测量项与原因

- 无真实外部模型 API Key：未采集真实 TTFT、首正文 Token 延迟、生成速度（token/s）、
  单轮输入/输出 Token 与服务商账单。
- 无真机：未测量端侧解析/渲染帧耗时、滑动流畅度、PSS 与耗电。
- 本文所有 Token 数值为本地 tiktoken 分词计数，不是服务商真实计费；不同厂商分词器与计费口径
  可能不同。
- 未改动 `docs/perf/baseline.json` 与既有性能门禁脚本；本版暂无实测性能基线可挂接。

## 4. 拿到真实凭据 / 真机后的测量方案

### 4.1 前置条件

- 配置可用的外部模型 Provider 与模型（覆盖 CHAT 纯文本、带 TOOL 能力两类）。
- 准备真机或模拟器采样环境；固定网络条件，记录模型版本、Provider、上下文长度。

### 4.2 开启轨迹并采集

1. 开发者设置页打开「请求耗时诊断轨迹」。
2. 覆盖以下用例：普通问答（无工具）、需要富媒体的图表/公式问答、多步工具调用、长对话续跑。
3. 通过 `Rm422LatencyTrace.snapshot()` 读取各轮阶段毫秒快照（仅本地，不落盘、不上报）。

### 4.3 关注指标

- **TTFT（首 Token 延迟）**：`REQUEST_SENT → FIRST_REASONING_TOKEN` /
  `FIRST_CONTENT_TOKEN`。
- **首正文可见延迟**：`REQUEST_SENT → FIRST_VISIBLE_RENDER`。
- **推理 / 正文分段耗时**：`FIRST_REASONING_TOKEN → REASONING_DONE`、
  `FIRST_CONTENT_TOKEN → CONTENT_DONE`。
- **生成速度**：结合服务商 usage（输出 Token / 生成耗时）计算 token/s；轨迹本身不记录 usage。
- **组装 / 解析 / 渲染耗时**：`SEND_TAP → CONTEXT_ASSEMBLY → SYSTEM_PROMPT`、
  `RICH_PARSE`、`RENDER_FRAME` 各段本地耗时。
- **Token 对照**：在同一供应商/模型/提示词样本下采集双版本真实 usage，对照
  `docs/rm440/TOKEN_COMPARISON.md` 的本地估算。

### 4.4 对比与收口

- 同一供应商、模型、提示词样本下采集 4.2.2 与 4.4.0 双版本，避免混淆模型版本差异。
- 异常耗时先查根因（网络重试、上下文压缩、工具循环），不得靠重跑、延长超时或跳过用例掩盖。
- 实测结论回填 `docs/perf/baseline.json` 与对应性能报告；未实测项继续标注「待真实环境验收」。
