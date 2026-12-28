# RikkaM 4.2.2 自然提问验收（固定输出渲染验收）

> 工作包：`rm422-natural-questions`　分支：`feat/rm-4.2.2-intelligent-reading`　版本：4.2.2
> 任务书对应章节：九、P0 自然提问验收。

## 0. 结论与边界（务必先读）

**本工作包已完成的范围：固定输出（预置模型回复）在生产解析/渲染管线下的渲染验收。**
即把 12 个自然问题对应的预置回复，经生产管线 `Rm4NativeRichMedia.prepare` → `Rm4RichProtocol.parse` → `Rm4MessageContent` 渲染，断言不崩溃、组件按预期出现、本地计算结果与数值一致、协议源码不暴露，并为每题留存截图。

**未完成且阻塞：真实模型 API 多轮生成验收。**
当前环境**没有真实外部模型 API Key / 服务商凭据**，无法向真实 CHAT 模型发起请求，因此：

- 未验证模型在仅收到自然问题时是否能自主选择公式、图表、示意图、交互组件；
- 未验证真实模型输出的协议合法性、排版自然度、冗余度与提示词依赖；
- **不得把本固定输出渲染验收计为真实模型生成验收，不得在台账/发布说明中声称已完成真实 API 验收。**

| 关联资产 | 路径 | 作用 |
| --- | --- | --- |
| 验收语料 | `scripts/rm422_natural_questions.json` | 12 题问题、分类、预期呈现、是否交互、固定模型输出、预期断言 |
| 仪器化测试 | `app/src/androidTest/java/me/rerere/rikkahub/ui/components/rm4/Rm422NaturalQuestionAcceptanceTest.kt` | 在 CI `connectedAndroidTest` 跑生产管线渲染与语义/计算断言，写入 MediaStore 截图 |
| 本说明 | `docs/rm422/NATURAL_QUESTIONS.md` | 验收边界、逐题判定、真实验收待记录项与环境限制 |

## 1. 验收场景口径

按任务书“自然提问”口径构造：

- 工具全部关闭：普通 CHAT 模型，`abilities` 为空，无 Function Calling、无插件/检索工具；
- 新建会话，无历史上下文；
- 用户消息**只包含自然问题**，不含富媒体协议、图表要求、交互要求、排版要求或本地计算要求；
- 渲染走生产组件，不使用测试专用替身；
- 语料与测试内的固定输出一一对应；生产代码未为本工作包新增任何学科专用分支（节点电压法等仅作为测试输入数据，不构成生产硬编码）。

## 2. 逐题验收表

呈现标签：`plain_text` 普通正文、`equations` 公式、`stages` 阶段教学、`calc` 本地交互计算、`science_plot` 科学绘图、`table` 表格、`chart` 通用图表、`comparison` 对比块、`timeline` 时间线、`callout` 提示块。

| 编号 | 自然问题 | 分类 | 预期呈现 | 固定输出采用的组件 | 验收判定（测试断言） | 交互 |
| --- | --- | --- | --- | --- | --- | --- |
| rm422-q01 | 教我节点电压法 | electrical_engineering | plain_text / equations / stages / calc | heading、stages、math、science_calc | 解析出协议组件；阶段标题“选定参考节点”出现；本地计算 `Vn = 8 V`（Us=12 V、R1=4 Ω、R2=8 Ω）显示 | 是（计算滑块） |
| rm422-q02 | 从零开始教我一阶微分方程 | mathematics | plain_text / equations / stages | math、stages | “分离变量”“两侧积分”“代入初值”三个阶段均出现；公式块渲染不崩溃 | 是（阶段切换） |
| rm422-q03 | 解释正态分布 | statistics | plain_text / equations / science_plot | math、science_plot（distribution） | 分布曲线语义“科学绘图 distribution：PDF；CDF”出现；采样占位“采样计算中…”消失 | 是（μ/σ 参数） |
| rm422-q04 | 帮我理解供给与需求 | economics | plain_text / table / chart | table、chart（line） | 表头“价格（元）”、系列“需求量”出现；语义“通用图表 line”出现；无滑块 | 否 |
| rm422-q05 | 比较几种常见排序算法 | computer_science | table / comparison | table、comparison | “快速排序”“归并排序”等算法行出现；对比块“选型要点”出现 | 否 |
| rm422-q06 | 解释光合作用 | biology | plain_text / stages / callout | stages、callout | “光反应”“暗反应”阶段出现；提示块标题“总反应”出现 | 是（阶段切换） |
| rm422-q07 | 帮我制定一个月的学习计划 | planning | timeline / table | timeline、table | 时间线“第 1 周：基础”出现；表格“复盘测验”行出现 | 否 |
| rm422-q08 | 什么是复利？ | finance | plain_text / equations / calc | math、science_calc | 本地计算 `F = 1331 元`、`I = 331 元`（本金 1000 元、年利率 10%、3 年）显示 | 是（计算滑块） |
| rm422-q09 | 帮我分析这组数据 | data_analysis | plain_text / table / chart | table、chart（bar） | 表头“月份”、分类“1 月”出现；语义“通用图表 bar”出现；样例数据仅为验收数据 | 否 |
| rm422-q10 | 帮我写一封请假邮件 | writing | plain_text | 纯 Markdown 正文（写作草稿） | 不含 `rm4-ui` 协议与任何 JSON 键；“尊敬的老师”“请假”出现；正文 ≤120 字，保持简洁 | 否 |
| rm422-q11 | 解释电容的作用 | physics | plain_text / equations / calc | math、science_calc | 本地计算 `Q = 120 µC`、`W = 720 µJ`（C=10 µF、U=12 V）显示 | 是（计算滑块） |
| rm422-q12 | 你好 | greeting | plain_text | 纯文本 | 不含协议/JSON；“你好”出现；正文简短 | 否 |

### 2.1 本地计算结果核对

| 题 | 表达式（本地求值） | 默认参数 | 预期结果 |
| --- | --- | --- | --- |
| q01 | `Vn = Us*R2/(R1+R2)` | Us=12，R1=4，R2=8 | `Vn = 8 V` |
| q08 | `F = P0*(1+r)^n`；`I = P0*((1+r)^n - 1)` | P0=1000，r=0.1，n=3 | `F = 1331 元`，`I = 331 元` |
| q11 | `Q = C*U`；`W = 0.5*C*U*U` | C=10，U=12 | `Q = 120 µC`，`W = 720 µJ` |

以上数值由客户端安全求值器按变量默认参数确定性计算，不调用外部模型；结果展示精度沿用 `Rm4DisplayFormat` 规则（整数不补尾零）。

## 3. 固定输出渲染验收（已完成范围）

仪器化测试 `Rm422NaturalQuestionAcceptanceTest.naturalQuestionsRenderThroughProductionPipelineWithoutPromptHints` 对 12 题依次执行：

1. **生产解析**：`Rm4NativeRichMedia.prepare(fixedModelOutput, streaming=false)` 与 `Rm4RichProtocol.parse(fixedModelOutput)`；
   - 协议题：必须解析出富媒体协议组件，`parse.errors` 为空，且语料声明的预期组件类型全部存在；
   - 纯文本题（q10、q12）：不得出现协议组件，固定输出不得包含 `rm4-ui` 标记，正文保持简洁（≤120 字）。
2. **生产渲染**：`Rm4MessageContent(content=固定输出, streaming=false, displayMode=COMFORTABLE)`，经与现有 4.2.1 验收测试一致的测试宿主（`MaterialExpressiveTheme` / `LocalSettings` / `LocalNavController` / `LocalToaster` / `LocalDarkMode` / `LocalRm4UiLanguage`）包裹；
   - 根节点尺寸非空；含科学绘图的题目等待“采样计算中…”占位消失后再断言。
3. **语义断言**：按上表关键中文文案 / 无障碍描述断言存在；协议源码（`"blocks"`、`"version"` 等内部 JSON 键）不得出现在用户可见语义中。
4. **截图归档**：每题写入私有目录 `filesDir/rm4-screens/`，并在 API ≥ Q 时插入 MediaStore `Pictures/RikkaM-RM4`，文件名前缀 `rm422-natural-01-…png` … `rm422-natural-12-…png`，供 CI misc artifact 拉取归档；MediaStore 写法沿用现有测试宿主已验证的兼容处理。

## 4. 真实模型 API 多轮验收（阻塞，未完成，不计入完成）

### 4.1 阻塞原因

本环境无真实外部模型 API Key、服务商凭据与可用网络出口，无法发起真实 CHAT 请求；因此模型侧“是否自然选择呈现方式、是否滥用组件、是否冗余、是否需要额外提示词”均**未验证**。

### 4.2 真实验收时必须记录的信息

待具备真实环境后，12 题须在“关闭所有工具、普通 CHAT 模型、新建会话、仅输入自然问题”条件下逐题记录：

- **模型与上下文**：模型 ID / 显示名、服务商、模型类型（CHAT / abilities 清单）、上下文长度、会话轮次、是否携带历史消息；
- **推理与生成参数**：temperature、top_p、max_tokens、思考/推理开关、随机种子、系统提示词内容与版本；
- **工具状态**：Function Calling、插件、检索、代码解释器等是否关闭；
- **耗时与成本**：系统提示词 Token、实际输入 Token、推理 Token（服务商提供时）、输出 Token、首 Token 耗时、首个可见正文耗时、完整回答耗时、本地解析/渲染耗时、模型请求次数；
- **资源**：峰值内存 / PSS、帧耗时 P95/P99；
- **呈现判定**：实际呈现类型（正文/公式/表格/图表/示意图/阶段/交互计算/写作）、组件是否与问题匹配、是否重复解释或冗余结构、是否需要用户额外编写提示词、简单题是否保持简洁；
- **多轮与重复**：同题追问、否定表达、时间冲突、近义实体、无答案查询下的表现（对照既有独立盲测口径）。

### 4.3 真实验收通过标准（任务书口径）

- 简单问题保持简洁，不强制生成图表/卡片/滑块；
- 概念解释自然搭配必要公式；数据对比自然用表格或图表；流程讲解用流程图/阶段；结构说明用示意图；数学与科学问题带公式、推导与必要交互；参数敏感性问题才出现交互计算器；写作任务交付正文或写作组件；
- 不适合交互的内容不滥用交互组件；整体阅读自然、无组件拼接感；不需要用户额外提示协议要求。

## 5. 当前测试环境限制

- **编译/运行环境**：本机仅约 3 GB 内存，按约束未运行 Gradle；测试只编写完成，未在本机编译或执行。仪器化测试需在 CI `connectedAndroidTest`（API 35 x86_64 模拟器；minSdk 26 / targetSdk 37，双 ABI）上运行后才算通过。
- **模拟器证据 ≠ 真机审批**：现有 4.2.1 验收口径下，模拟器截图不替代真机人工视觉审查；可能存在滚动锚点停在目标区块上方、构图错位等宿主定位问题（非生产 UI 缺陷）。
- **固定输出 ≠ 模型质量**：本包只验证生产管线能否正确渲染预置回复；不证明真实模型能生成同样结构或质量。
- **文案以渲染器为准**：断言使用的中文标题/无障碍描述取自当前 `Rm4RichRenderer` 实际文案；若后续渲染器改文案，测试断言需同步更新。
- **未覆盖项**：真机、深色/窄屏/平板/横屏/200% 字号人工走查、TalkBack 无障碍朗读、九语言界面、操作录屏 MP4 均不在本工作包范围内。

## 6. 与任务书及约束对照

- 任务书第九节列出的 12 个问题全部覆盖（q01–q12 与题目 1–12 一一对应）。
- 未修改任何现有生产/测试文件；未在生产代码中针对节点电压法、电气工程或固定测试样例硬编码分支。
- 保留 `applicationId`、签名、最低系统版本、ABI、历史消息与旧协议兼容等既有约束不变（本工作包不涉及这些改动）。

## 7. 风险点与未验证项（如实记录）

1. **编译未验证**：本机未执行 Gradle/Kotlin 编译；测试引用的 Compose 测试 API、语义断言与 Locals 均对照现有绿色测试（`Rm4NativeRichMediaAcceptanceTest`、`Rm4SurfaceAcceptanceTest`、`Rm4Ux402AcceptanceTest`）与当前生产源码编写，但 CI 上若出现编译错误需按报错修正。
2. **运行期断言未跑**：科学绘图采样、图表/阶段/对比块的语义节点是否在目标视口内命中，需 CI 模拟器实跑确认；固定输出中的样例数据（如 q09 月度数值）不代表真实业务数据。
3. **真实 API 验收阻塞**：无 Key 状态下，第 4 节全部条目均为待办，不得在交付台账中标为完成。
