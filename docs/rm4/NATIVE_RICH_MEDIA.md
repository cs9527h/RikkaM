# RikkaM 原生智能富媒体架构

本专项把富媒体从“只有模型调用 `science_compute` / Function Calling 才出现的附加展示”改为
RikkaM 内置、默认启用、跨模型供应商的聊天基础能力。实现以复用现有 RM4 渲染与科学引擎为前提，
不推倒重来，不增加额外模型请求，不依赖付费 API。

## 1. 分层与复用

```
模型文本回复（任意 CHAT 模型，可无 tools/abilities）
        │
        ▼
ChatRequestFactory.buildSystemPrompt
        │  默认 enableRichUi=true → Rm4RichUiPrompt（稳定前缀，不依赖工具）
        ▼
Rm4MessageContent（ChatMessage 气泡不再按空行拆散原生文档）
        │
        ▼
Rm4NativeRichMedia.prepare(content, streaming)
        ├─ 协议围栏：rm4-ui / rm4-json / rm4-rich / 类型别名 / 普通 json 富对象
        ├─ 普通 Markdown 增强：GFM 表格、$$ 独立公式、Mermaid、键值数据卡片
        ├─ 容错/修复：尾逗号、缺 version、单块/数组、rm4-calc 缺 outputs
        ├─ Rm4RichProtocol.validate 复用同一安全/数量/深度/范围校验
        └─ 失败回退：提取可读标题/正文，绝不泄露内部 JSON
        │
        ▼
Rm4ParsedContent / Rm4SemanticLayout（4.0.2 语义分组、共享参数、技术详情折叠）
        │
        ▼
Rm4RichRenderer 既有组件 + 新增 RichDataCard / RichTableCell 数学渲染
        │
        └─ RichScienceCalc → Rm4ScienceOperations.executeEvaluateReal（本地确定性求值）
```

### 关键代码

- `app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm4NativeRichMedia.kt`
  独立于模型供应商的本地语义识别、容错解码、流式修复、公式与数据卡片识别、本地计算补全。
- `Rm4RichProtocol.kt`
  公开 `validate(document)` 供原生管线复用；新增 `data_card`；允许 `science_calc` 省略
  `outputs`（仅当 `expression` 合法时由本地求值器自动补全，否则仍拒绝）。
- `Rm4RichUiPrompt.kt`
  明示“默认启用、不依赖 Function Calling / 工具调用”，`science_compute` 降为可选高级能力。
- `Rm4DisplayFormat.kt`
  全组件共享的数字与参数名展示格式：去掉无意义尾零、小量科学计数法、常见参数中文名。
- `Rm4ChartEngine.kt`
  独立于系统动态主题的浅/深固定调色板；解析模型指定颜色（#RGB/#RRGGBB/rgb()/常用色名），
  校验合法性、与背景对比度、色差与重复颜色并安全回退；饼图/环形图多系列切片与进度百分比解析。
- `Rm4RichRenderer.kt`
  入口切换到原生管线；表格单元格支持 `$...$`/LaTeX 公式；新增 `RichDataCard`；
  `RichChart` 统一支持饼图/环形图/柱状图/折线图/散点图与模型指定颜色，分类图使用真实分类轴并抽稀标签；
  `RichProgressChart` 新增原生环形进度图与线性进度条（中心百分比、已完成/剩余/总量/状态标签）；
  独立 `Rm4DocumentView` 也复用本地补全；输出数字统一使用共享格式。
- `ChatRequestFactory.kt`
  `buildSystemPrompt` 默认注入原生富媒体说明；`ModelType.CHAT` 即可，无 `ModelAbility.TOOL` 要求。
- `ChatMessage.kt`
  通过 `shouldRenderAsSingleDocument` 识别表格/Mermaid/展示公式/协议围栏，避免空行拆段破坏结构。

## 2. 支持的本地识别形式

| 输入形态 | 原生渲染 | 回退策略 |
|---|---|---|
| ```` ```rm4-ui` / `rm4-json` / `rm4-rich` | 完整组件文档 | 失败时提取 title/text 可读文本，隐藏 JSON |
| ```` ```json ` 且内容含 `blocks` 或已知 `type` | 完整/单块组件 | 非富媒体 JSON 原样保留为代码块 |
| ```` ```rm4-chart` / `rm4-table` / `rm4-flow` / `rm4-mindmap` / `rm4-plot` / `rm4-calc` / `rm4-card` / `rm4-simulator` / `rm4-math` | 类型包办 JSON 或纯文本 | 校验失败回退可读文本/普通公式 |
| ```` ```mermaid ` flowchart/graph | `flow` 组件 | 解析失败保留原代码块 |
| ```` ```mermaid ` mindmap | `mindmap` 组件 | 解析失败保留原代码块 |
| GFM 表格 | `table` 组件（单元格走 Markdown 公式） | 超限/非法回退普通 Markdown |
| `$$ ... $$` / `$$...$$` | `math` 组件（`\label{id}` → 公式编号） | 未闭合保留原文等待流式补齐 |
| 连续键值列表（如 `- 电压：12 V`） | `data_card` 组件 | 普通叙述列表不转换 |
| ```` ```rm4-calc ` 纯表达式 | 本地计算；含未知变量时降级公式 | 普通文本 |

弱模型容错：尾逗号、缺失 `version`、单组件裸对象、数组单组件、`content/body` → `text`、
`label/value` → `title/text`、`line/bar/pie/scatter` → `chart`、`formula` → `math`、
`flowchart` → `flow`、`metric_card` → `data_card` 等。

流式：未闭合的富媒体围栏不向用户显示半截 JSON；最终消息中内容完整但缺少闭合围栏时允许修复渲染；
仍不完整则只显示可读文本。

## 3. 本地计算与参数联动

- `science_calc.expression` 可为 `I = \frac{U}{R}` 或 `12 * (3 + 4)`；缺省 `outputs` 时，
  原生管线将 LaTeX 安全化简为白名单表达式（四则/幂/白名单函数），用 `Rm4Expression.evaluateDetailed`
  验证变量依赖与默认值可求值，再生成 `Rm4ScienceOutput`。
- 渲染层继续走 `Rm4ScienceOperations.executeEvaluateReal` 本地确定性求值，**不调用模型工具**。
- 与 `science_plot` / `circuit` / `waveform` 同 `group` 的参数继续由 `Rm4SharedParameterState`
  共享滑块、状态和结果，沿用 4.0.2 的语义布局。
- 若表达式不合法或含未声明变量，不会伪造结果：合法时作为公式展示，不合法时回退普通文本。

## 4. 提示词与工具边界

- `Settings.displaySetting.enableRichUi` 默认 `true`；普通 `ModelType.CHAT`（即使 `abilities` 为空、
  没有任何工具）也自动注入稳定提示词。用户显式关闭时仍遵循旧行为。
- `science_compute` 保留为可选高级计算工具，用于高精度/符号/矩阵等高级能力；不再是富媒体展示前提。
- 不新增第二次模型请求、不引入付费 API。

## 5. 验收与已知限制

- JVM：`Rm4NativeRichMediaTest`（14 项：普通文本不变、代码围栏保留、表格公式、展示公式编号、Mermaid、
  数据卡片、本地计算、弱模型容错、非法回退、流式隐藏/最终修复、数字格式）；
  `Rm4NativePromptInjectionTest`（3 项：无工具 CHAT 模型默认注入、显式关闭、非 CHAT 不注入）；
  `Rm4ChartEngineTest`（6 项：颜色解析/对比度校验/重复色回退/饼图多系列切片/进度解析，本机受限内存 Gradle 6/6 通过）；
  同批回归 `Rm4RichProtocolTest`（13 项）与 `Rm4RichUiPromptTest`（2 项）。
- 仪器化：`Rm4NativeRichMediaAcceptanceTest`（4 项）覆盖无工具纯文本模型经真实 Compose 渲染出本地计算
  `I = 3`、共享参数单滑块与修改联动、表格/流程图/数据卡片、英文多学科+流式未闭合回退+弱模型缺 version/尾逗号、
  折叠屏/平板/横屏/200% 字号布局约束，以及饼图/环形图模型三色像素、环形/线性进度、分类轴与页面不泄漏
  `COMPUTED`/`blocks`。最终提交 `6911f23c7` 的 `CI build` run `51752212787` 全部 success，misc 21 批次
  **70 用例通过/0 失败/0 错误/0 assumption skip**；Android 8 run `51752212757`、APK size run `51752212741`、
  RM-011 run `51752212737` 等共 10 个工作流全部 success。
- 静态契约：`scripts/test_native_rich_media_regressions.py`（9 项）与 `scripts/test_rm4_release_regressions.py`（13 项）；
  `scripts/check_version_consistency.py` 通过（4.1.0/120，`updates.json` 104 条）。
- 候选 APK（不公开发布，artifact ID `17836068156`）：`RikkaM-4.1.0.apk` **19,621,477 B**
  （<25,000,000 B 门禁），SHA-256 `409b05b2c39aad836e46fc97d0cb292905bbc4c55962df473406ce8af95b8940`；
  独立 `apksigner` V2 通过，证书 SHA-256 `e4b90a5f274074e2d8dbfa4d68226c0941635b6792716b89fd805a2318f2c94a`；
  `aapt2` 确认 `com.rikkahub.mate`、4.1.0/120、minSdk 26、targetSdk 37、`arm64-v8a x86_64`；
  0.2.4(v10)→4.1.0(v120) 覆盖升级 `passed`，旧 DB/sidecar/legacy 备份保留（仅对应文件口径）。
- 截图：`docs/acceptance/rm4-native-410/` 归档最终 14 张与逐张审查；详细证据与限制见 `docs/releases/4.1.0.md`。
  4.1.0 仍为 Draft PR #873 候选，未发布、未合并，正式版仍为 v4.0.2。
- 限制：本地自动计算只处理白名单表达式与单等式，不替代符号代数/数值积分等高级能力；
  Mermaid 仅支持常见 flowchart/graph 与 mindmap 子集；复杂布局/嵌套子图回退原代码块；
  弱模型格式修复只做有限安全归一化，验证仍走 `Rm4RichProtocol.validate`；
  真实外部模型 API Key、真机/平板/折叠屏人工走查、TalkBack、真机性能/耗电与独立第三方审查仍未验收。


## 6. 审计收尾候选 9948788d8（2026-12-25）

- 渲染器采样超时移至 `Dispatchers.Default`，取消异常重抛，避免主线程阻塞误判超时与旧结果覆盖；操作/状态可见标签通过 `Rm4UiLanguage` 支持英文（未知语言回退英文），三维/电路操作行改 `FlowRow`。
- 解析器热路径正则常量化，非法 JSON 修复分支惰性执行，超限载荷不再先分配 ByteArray；提示词精简为 4550 字符（仍保留组件、字段、选图与工具边界规则）。
- 最终签名候选 `RikkaM-4.1.0.apk` 19,622,073 B，SHA-256 `453cf6bd741d58ddbcbbdfac6855d01a60cd2ed1735f84d9c34c1e667b674a23`；全部 10 个工作流 success；15 张截图为 `docs/acceptance/rm4-audit-410-closure/`（含公式表格与英文界面）。真实外部模型 Key、真机与独立审查仍未验收；Draft #873 未合并、未发布。
