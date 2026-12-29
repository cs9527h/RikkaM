# RM4.4.0 富媒体插件（工具调用式富媒体架构）

## 1. 背景与目标

4.2.2 及之前，`ChatRequestFactory.buildSystemPrompt()` 在 `enableRichUi && ModelType.CHAT == model.type`
时**无条件**把完整 `Rm4RichUiPrompt.build()`（约 1.5k–1.6k token 协议文本）追加到系统提示词，
即使模型不支持 Function Calling、用户只是普通问答也会带上这套生成协议。

4.4.0 将富媒体恢复为**插件/工具调用式架构**：

- 普通聊天默认走自然简洁 Markdown（公式/表格/代码/标准 Markdown 扩展照常），不再注入完整富媒体生成协议。
- 富媒体能力通过新增本地工具 `rich_media` 由模型自主判断是否调用；工具返回的结构化文档用现有原生 Compose 组件本地渲染。
- 协议说明不再默认进入系统提示词；工具描述（约 280 token）只在模型具备 TOOL 能力、工具被装配时随工具定义下发。

## 2. 架构与数据流

```
┌─────────────── 系统提示词装配（ChatRequestFactory.buildSystemPrompt） ───────────────┐
│ assistant.systemPrompt ── 工具 systemPrompt（各工具基本为空串） ── 声明式兼容协议(可选) │
│                          ↑ 仅组装，不主动注入 rm4-ui 协议                              │
└──────────────────────────────────────────────────────────────────────────────────────┘
        │ 工具定义（JSON Schema）仅当 ModelAbility.TOOL ∈ model.abilities 时由 Provider 下发
        ▼
┌─────────────── 本地工具装配（ChatToolFactory / LocalTools） ──────────────────────────┐
│ 装配条件（全部满足）：                                                                 │
│  1. assistant.localTools 含 LocalToolOption.RichMedia                                  │
│  2. settings.displaySetting.enableRichUi（富媒体插件总开关）                           │
│  3. 模型具备 TOOL 能力（Provider 侧门控，工具定义才会随请求发出）                       │
└──────────────────────────────────────────────────────────────────────────────────────┘
        │ rich_media.execute(JsonElement)
        ▼
┌─────────────── 工具执行（Rm4RichMediaTool） ─────────────────────────────────────────┐
│ 宽松解析入参 → Rm4NativeRichMedia.decodeToolPayload（别名归一化/本地补全/协议校验）     │
│  ├─ 合法：信封 { ok:true, document:{version,title,blocks}, summary }                  │
│  └─ 非法/超限：信封 { ok:false, error }，不抛异常                                      │
│  不执行任意 JS/HTML；大小/块数/深度沿用 Rm4RichProtocol 既有限额                       │
└──────────────────────────────────────────────────────────────────────────────────────┘
        │ 输出文本进入 UIMessagePart.Tool.output
        ▼
┌─────────────── 消息分组与内联渲染 ───────────────────────────────────────────────────┐
│ groupMessageParts()：成功且可解析为有效文档的 rich_media 调用 → RichMediaBlock         │
│ （失败/进行中保持普通 ToolStep）                                                       │
│ ChatMessage / ConversationExport：RichMediaBlock → Rm4RichDocumentsContent           │
│ 复用 Rm4ParsedContent / Rm4NativeRichMedia.normalize / LocalRm4DisplayMode /           │
│ LocalRm4SharedParameterState（共享参数、本地实时计算、全屏/缩放、深色、字号缩放）      │
└──────────────────────────────────────────────────────────────────────────────────────┘
```

## 3. 工具定义（`rich_media`）

- 名称：`rich_media`
- 入参 Schema（宽松 object，避免过度嵌套）：
  - `title`: string（可选），文档标题。
  - `blocks`: array of object（必填），每个块含 `type` 与类型相关字段；合法类型沿用既有协议：
    `heading / text / markdown / math / chemistry / table / chart / function_plot /
    science_calc / science_plot / simulator / circuit / waveform / stages / quiz /
    comparison / timeline / flow / mindmap / data_card / details / sources / svg`。
- 描述：厂商无关英文，说明何时调用（复杂公式/交互计算/函数曲线/统计图表/电路/流程/阶段教学等
  真正需要可视化或交互时；简单问答用正文 Markdown）、组件类型与字段边界、克制使用（一次 1–3 个组件）、
  不编造数据。描述约 1.3k 字符 / 约 283 token（o200k_base）。
- `systemPrompt` 返回空串：协议边界放在 description，不向系统提示词追加散文。

## 4. 两种模式与门控

| 模式 | 触发条件 | 进入模型上下文的内容 |
| --- | --- | --- |
| 普通聊天（默认） | 未开声明式兼容；或模型无 TOOL 能力 | 仅普通 Markdown；不注入 `rm4-ui` 协议，不附带 `rich_media` 工具 |
| 工具式富媒体 | 助手勾选 RichMedia 工具 + `enableRichUi=true` + 模型有 TOOL 能力 | 工具定义（含约 283 token 描述）；调用结果本地渲染 |
| 声明式兼容（轻量，默认关闭） | `enableRichUi=true` + `richMediaDeclarativeCompat=true` + `ModelType.CHAT` | 注入既有精简版 `Rm4RichUiPrompt`（稳定常量，不随轮次变化）；面向无 Function Calling / 离线模型，通过 ` ```rm4-ui``` ` 围栏声明式输出 |

门控要点：

- `enableRichUi` 是富媒体插件总开关：关闭时即使助手勾选了 RichMedia 工具，也不装配工具、不注入声明式提示词；历史消息渲染不受影响。
- 无 TOOL 能力的模型：Provider 不发送工具定义；`rich_media` 工具 `systemPrompt` 为空串，不会额外污染系统提示词。其它既有工具行为保持不变。
- `richMediaDeclarativeCompat` 为嵌套在 `DisplaySetting` 内的布尔配置，默认 `false`。

## 5. 历史兼容

- 渲染管线未重写：`Rm4RichRenderer` / `Rm4NativeRichMedia` / `Rm4RichProtocol` / 增量解析缓存保持原样；
  旧聊天记录里的 ` ```rm4-ui``` ` 围栏继续按既有路径解析显示。
- 4.0–4.2.2 历史成果（原生富媒体渲染、科学计算引擎、图表引擎、增量解析、轻量协议、公式去卡片化、
  智能数字格式、主次结果布局、图文融合、全屏缩放、本地实时计算、设计系统、安全限制）全部保留。
- 本次只**移除默认提示词注入**与重复装配，未改动历史协议解析器。

## 6. 设置迁移

- 新增 `Settings.richMediaToolMigrated: Boolean = false`（DataStore key `rich_media_tool_migrated`，已加入 `SETTINGS_FIELDS`）。
- 首次 `withBuiltInDefaults()` 规整时：
  - `localTools` 非空且不含 `RichMedia` 的既有助手 → 追加 `RichMedia`；
  - `localTools` 为空（用户主动关掉工具）的助手 → 保持空列表，不追加；
  - 迁移后置位标记，之后不再重复迁移。
- 全新安装的默认助手构造函数默认列表已含 `RichMedia`。

## 7. 新增/改动文件

### 新增
- `app/src/main/java/me/rerere/rikkahub/data/ai/tools/local/Rm4RichMediaTool.kt`
- `app/src/test/java/me/rerere/rikkahub/data/ai/tools/local/Rm4RichMediaToolTest.kt`
- `app/src/test/java/me/rerere/rikkahub/data/datastore/RichMediaToolMigrationTest.kt`
- `app/src/test/java/me/rerere/rikkahub/ui/components/message/ChatMessageCotRichMediaTest.kt`
- `scripts/test_rm440_rich_media_plugin_contracts.py`
- `docs/rm440/RICH_MEDIA_PLUGIN.md`

### 改动
- `data/ai/tools/local/LocalToolOption.kt`：新增 `RichMedia`（`@SerialName("rich_media")`）。
- `data/ai/tools/local/LocalTools.kt`：装配 `richMediaEnabled` 门控。
- `data/ai/tools/ChatToolFactory.kt`：按 `enableRichUi` 传入门控开关。
- `data/model/Assistant.kt`：默认本地工具列表加入 `RichMedia`。
- `data/datastore/Settings.kt`：`DisplaySetting.richMediaDeclarativeCompat`、`Settings.richMediaToolMigrated`。
- `data/datastore/PreferencesStore.kt`：迁移标记 key。
- `data/datastore/SettingsFields.kt`：迁移标记字段。
- `data/datastore/SettingsNormalization.kt`：一次性迁移逻辑。
- `data/ai/ChatRequestFactory.kt`：删除无条件协议注入，改为声明式兼容条件注入。
- `data/presets/PresetInstaller.kt`：`rich_media` 原生映射。
- `data/ai/rm4/Rm4NativeRichMedia.kt`：暴露工具入参/信封解码复用入口。
- `ui/components/message/ChatMessageCot.kt`：`RichMediaBlock` 与分组判定。
- `ui/components/message/ChatMessage.kt`、`ui/pages/chat/ConversationExport.kt`：内联渲染分支。
- `ui/components/rm4/Rm4RichRenderer.kt`：`Rm4RichDocumentsContent`。
- `ui/components/message/tools/BuiltinToolUIs.kt`、`ToolUI.kt`：工具回退 UI 注册。
- `ui/pages/assistant/detail/AssistantLocalToolPage.kt`：工具开关项。
- `ui/pages/setting/SettingPreferencesUIPage.kt`：兼容模式开关；总开关语义更新。
- 9 个 locale `strings.xml`：新文案与「富媒体插件」语义更新。

## 8. Token 变化估算

| 项目 | 字符数 | o200k_base 估算 token | 说明 |
| --- | ---: | ---: | --- |
| 旧默认注入的 `Rm4RichUiPrompt` | 3465 | 约 1576 | 4.2.2 每轮默认附加；4.4.0 默认不再附加 |
| `rich_media` 工具描述 | 1321 | 约 283 | 仅 TOOL 能力模型且工具装配时随工具定义下发，不进系统提示词 |
| 声明式兼容模式 | 3465 | 约 1576 | 用户主动开启后才注入，文本为稳定常量，保持前缀缓存友好 |

> 未接真实外部模型，以上为 tiktoken 本地分词估算；不同厂商分词器与实际账单会有差异。普通聊天默认相对 4.2.2
> 每轮系统提示词减少约 1.5k token；工具式富媒体仅在调用链路增加工具定义描述。

## 9. 测试

- JVM 单测（CI 编译/运行）：
  - `Rm4NativePromptInjectionTest`：默认不注入、兼容模式注入、非 CHAT 不注入、总开关关闭不注入。
  - `Rm4RichMediaToolTest`：工具元数据、合法信封可回解析、本地科学计算补全、非法块错误信封、超限错误信封、空 systemPrompt。
  - `RichMediaToolMigrationTest`：非空工具列表追加、空列表不追加、已迁移不重复处理。
  - `ChatMessageCotRichMediaTest`：成功调用分组为 `RichMediaBlock`，失败保持工具步骤。
- Python 契约：`scripts/test_rm440_rich_media_plugin_contracts.py`（无默认注入、门控、迁移标记、渲染链路、9 语言文案齐备）。
- 本地已跑：`python3 -m unittest discover -s scripts -p 'test_*.py'`（561 通过）、
  `scripts/test_check_strings_parity.py`、`scripts/ci/check_rm4_i18n.py`、`scripts/check_version_consistency.py`。

## 10. 限制与未验证项

- 本机 3GB 内存未跑 `./gradlew` 全量构建；Kotlin 编译/单测以 CI 为权威，本地仅做静态审查与 Python 契约验证。
- 工具调用在真实 TOOL 能力模型上的端到端效果、真实服务商分词与成本未接真机实测。
- 声明式兼容模式沿用既有 `Rm4RichUiPrompt` 文本，未随工具式架构重写；后续可按模型能力再精简。
