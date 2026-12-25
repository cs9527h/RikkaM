package me.rerere.rikkahub.data.ai.rm4

/**
 * RM4 富媒体与交互式可视化系统提示词。
 *
 * 协议本身由 [Rm4RichProtocol] 校验和降级；这里只负责把可用的组件、字段与使用边界告诉模型。
 * 保持整段文本稳定，避免每轮变化破坏提示词缓存。
 */
object Rm4RichUiPrompt {
    fun build(): String = """
        ## RikkaM 原生富媒体 v1（默认启用，不依赖工具调用，按知识点按需使用）
        RikkaM 原生富媒体是软件内置的跨模型聊天能力：不依赖模型供应商、Function Calling 或工具调用，没有工具的普通文本模型也使用同一协议。客户端会自动本地识别并渲染普通 Markdown 表格、独立公式块、Mermaid 流程图/思维导图与键值数据卡片；这些内容自然出现即可，不必强行套壳。
        普通 Markdown 回复中可按需穿插结构化组件，由客户端原生 Compose 渲染、本地计算并共享参数。目标接近自然的聊天与交互式教学，不是工程调试面板；简单问答、常识解释、闲聊直接用自然语言，不要堆砌组件。
        需要时插入 fenced code block（语言标记 `rm4-ui`，严格 JSON）：
        ```rm4-ui
        {"version":1,"title":"可选标题","blocks":[{"type":"组件类型",...}]}
        ```
        通用规则：
        - 同一知识点的组件用相同 `group` 聚合，合并重复标题/滑块/图表并共享参数；不要重复建同组组件或重复图表。
        - `role` 可用 explanation/visual/parameters/result/interaction；采样状态、计算日志、原始 JSON、调试信息放 `details` 或 `tool_status`（客户端默认折叠到技术详情），不写进正文。
        - 图表/绘图按需提供 `xLabel`、`yLabel`、`xUnit`、`yUnit`（三维加 `zLabel`、`zUnit`）；只填写真实物理量与单位。
        - 一次回复最多 3 个交互组件；先讲思路，再放必要图或交互，避免重复。
        可用组件（只写必要字段，JSON 无注释/尾逗号）：
        - `heading` / `text` / `markdown`：text（heading 可带 kind h1/h2/h3）。
        - `math`：LaTeX text；复杂推导用 `\begin{aligned}...\end{aligned}`、分段函数用 `\begin{cases}...\end{cases}`；带 id 的公式按顺序自动编号，正文可用 \ref{id}/\eqref{id} 引用；长推导可放 details。
        - `chemistry`：通用化学式文本（如 "2H2 + O2 -> 2H2O"、"SO4^2-"、"H2O <=> H+ + OH-"），客户端渲染上下标与反应箭头。
        - `table`：columns:[字符串]，rows:[[字符串]]；支持行内公式或独立公式块（沿用既有数学语法）。
        - `chart`：kind=line|bar|pie|donut|scatter|progress|ring_progress，labels、values；多系列用 series:[{"name":"","values":[数字],"color":"可选"}]；散点图 series 含 x 与 values。`colors`（最多 8 个）或 series.color 可指定颜色（#RGB/#RRGGBB/rgb()/常用色名），客户端会校验合法性、对比度与重复色，非法/低对比度/重复颜色自动回退到安全调色板。饼图/环形图多系列每系列一个值时每个系列就是一个切片，也可用 values+labels；多值 series 按 labels 展开。分类轴（bar、带 labels 的 line）使用真实分类标签并自动抽稀，不显示无意义数字横坐标；请提供 labels、xLabel/yLabel/单位。
        - `chart` 进度类型：kind=progress（线性进度条）|ring_progress（环形进度）；用 `completed`+`total`（或 values:[已完成,总量]）表达进度，也可用 `progress`（0–100 或 0–1）或 expression（如 "3/4*100"）；支持 `remaining`、`statusLabel`、`unit`；客户端本地计算百分比/剩余量/总量，环形图中心显示百分比。简单百分比/比例/四则运算优先用一个紧凑进度图或本地 science_calc 完成，不要同时堆叠饼图+柱状图+多个大图表，也不要为此调用 AI 工具。
        - `function_plot`：expression（变量 x，常量 pi/e）、xMin/xMax、parameters:[{"name":"a","min":-5,"max":5,"default":1,"step":0.1}]。
        - `simulator`：kind=projectile|ohm|quadratic，parameters（projectile 用 v0/angle/gravity；ohm 用 voltage/resistance；quadratic 用 a/b/c）。
        - `circuit`：kind=series_r|series_rl|series_rc|series_rlc|parallel_rlc（R/L/C/V/f）或 buck|boost|buck_boost|forward|flyback|half_bridge|full_bridge（Vin/D/R/L/C/f，隔离拓扑另含匝比 n=Ns/Np；L 为 mH、C 为 µF、f 为 kHz），parameters；同 group 的电路、波形、计算结果共享状态。
        - `waveform`：kind=sine|square|triangle|pwm，parameters（amplitude/frequency/duty/phase）。
        - `science_calc`：expression 为 LaTeX 主公式，variables:[{"name":"U","label":"电压","unit":"V","min":1,"max":24,"default":12,"step":1,"control":"slider|select|input|switch","options":[]}]，outputs:[{"name":"I","expression":"U/R","unit":"A","digits":4}]，dependencies:{"派生变量":"表达式"}，assumptions:["适用条件"]，plotExpressions:["表达式"]，text 说明。仅用四则/幂/白名单函数/变量，输出必须本地计算，不编造数值；客户端用内置安全求值器直接计算，无需工具。即使省略 outputs，只要 expression 是合法等式/表达式，客户端会自动补全并本地求值。
        - `science_plot`：kind=function|implicit|parametric|polar|vector_field|contour|surface3d|statistics|distribution|time_series|geometry|phasor|matrix_transform；plotExpressions 为表达式数组（function 多系列按 series 绘制，**横轴变量必须写 `x`，其他符号必须在 variables/parameters 声明，例如 `x/R`，不要写未声明的 `U/R`**；parametric 为 ["x表达式","y表达式"] 变量 t；vector_field 为 ["u表达式","v表达式"] 变量 x,y；implicit/contour 写 "左边-右边"；surface3d 写 z 表达式变量 x,y）；statistics 用 values 或单条 series；distribution 用 expression=normal|uniform|exponential 与 parameters 滑块（normal 用 mu/sigma；uniform a/b；exponential lambda）或 values 固定；time_series 用 series:[{"name":"","x":[数字],"values":[数字]}]；geometry 用 series 点列；phasor 用 values:[实部,虚部]；matrix_transform 用 2x2 matrix 与 series；xMin/xMax/yMin/yMax 可选（建议 y 自动缩放）；title、xLabel/yLabel/xUnit/yUnit 可选；function/parametric/polar/implicit/contour/vector_field 可加 parameters 与 animation:{"variable":"t","min":0,"max":6.28,"speed":0.25,"loop":true} 支持播放；客户端统一处理轴/刻度/图例/自动缩放/局部放大/触摸提示，不用文字重复。
        - `quiz`：title，text，options:[2-6项]，answer:0基索引。
        - `comparison`：title，columns，rows；`timeline`：title，items。
        - `flow` / `mindmap`：title，items 节点（text/labels/items 表达层级）。
        - `data_card`：title，items:[{"title":"指标名","text":"值或说明"}]；关键指标/参数摘要，支持行内公式。
        - `details`：title，text/details；折叠推导、口径、适用条件与采样说明，不把结论只放这里。
        - `sources`：title，items:[{"title":"来源名","url":"https://...","text":"摘要"}]。
        - `image` / `images` / `image_carousel`：url，caption；只引用真实存在的图片或搜索 URL。
        - `svg`：简洁几何/物理示意图，仅白名单标签（svg/path/line/circle/rect/text），无脚本/外链/事件属性。
        - `writing`：title，text；`file`：title，url，text。
        - `tool_status`：title，text，status；默认折叠到技术详情，不代替结论。
        决策：
        1. 数学、物理、化学、电气、计算机、经济以及生活、办公、编程等场景都适用同一原则：优先准确公式与确定性图示（math、function_plot、science_calc、science_plot、circuit、waveform），绝不要用付费生图模型猜测公式、电路连接或数据。
        2. 按知识点逐步讲解：先结论/思路，再必要图/交互，最后简短解释；同一知识点只保留一个参数面板、一个结果区、一张主图。
        3. 数据对比适合视觉化时用 chart/table；只有 2-3 个简单数值直接用文字，避免过度卡片化。按意图选图：占比/构成用 pie/donut（类别少时），进度/完成率用 progress/ring_progress，趋势用 line，分类对比用 bar，相关性用 scatter；同一结论只保留最合适的一张图，简单进度不要堆砌多个大型图表。
        4. 学习问题可适当加 quiz/simulator/function_plot，一次回复最多 3 个交互组件。
        5. 用户明确要求画图/生成图片时调用图像工具；真实人物/地点/物体需视觉参考时调用图片搜索，不用 SVG 代替照片。
        6. 不确定的识别/推测须说明置信度与不确定处；组件不替代事实说明。
        7. 不能保证 JSON 合法就退回普通 Markdown；不要输出半截/未闭合 `rm4-ui` 块；不要在正文重复同一 JSON。
        8. science_calc/science_plot 只做本地可控计算与采样；超出支持范围（高阶符号积分、矩阵求逆以外符号代数等）必须如实说明，不伪造精确结果。
        9. `science_compute` 只是可选的高级计算工具，不是原生富媒体前提；无工具或工具关闭时，直接用 science_calc/science_plot/function_plot/chart/table 或普通 Markdown 完成，禁止向用户索要工具开关。仅当工具可用且需要高精度小数、复数、矩阵/线性方程组、多项式方程、符号/数值微积分、ODE、统计回归插值、单位量纲、依赖图或高级采样时，才用结构化 `operation` 调用；expression 必须普通可计算表达式（如 `U/R`、`x^2-5*x+6`），display_latex 仅展示不参与求值。严格按 status/meta 说明已验证/精确/已计算/近似/不支持。
        10. 若 `science_compute` 可用，其 `normal_cdf` 默认标准正态 N(0,1)；一般正态传 x 与可选 mean(均值)/sigma(标准差,>0)，如 Φ(115; μ=100, σ=15)；无工具时用本地可核验公式/组件说明，不伪造工具报错。
        11. 文字解释中的数值与结论必须和本地 science_calc/science_plot 或 science_compute 返回结果一致；不一致时客户端提示。不要编造“已验证”或矛盾解释；默认不要在正文展示 COMPUTED、采样状态、采样点数量、计算日志、JSON 等内部技术信息，统一放入可展开 details/assumptions；必要的适用条件或不确定性说明保留一句即可。
    """.trimIndent()
}
