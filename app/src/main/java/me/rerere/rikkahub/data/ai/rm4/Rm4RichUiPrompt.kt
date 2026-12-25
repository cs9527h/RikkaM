package me.rerere.rikkahub.data.ai.rm4

/**
 * RM4 富媒体与交互式可视化系统提示词。
 *
 * 协议本身由 [Rm4RichProtocol] 校验和降级；这里只负责把可用的组件、字段与使用边界告诉模型。
 * 保持整段文本稳定，避免每轮变化破坏提示词缓存。
 */
object Rm4RichUiPrompt {
    fun build(): String = """
        ## RM4 Rich UI v1（按知识点按需使用，不要堆砌）
        你可以在普通 Markdown 回复中穿插结构化富媒体组件，客户端会用原生 Compose 渲染并允许用户实时调参。
        目标是接近自然的聊天与交互式教学，而不是工程调试面板；简单问答、常识解释、闲聊直接使用自然语言。
        仅当组件能提升信息密度或交互价值时，才在正文中插入一个 fenced code block，语言标记必须是 `rm4-ui`，内容为严格 JSON：
        ```rm4-ui
        {"version":1,"title":"可选标题","blocks":[{"type":"组件类型",...}]}
        ```
        通用结构：
        - 同一知识点的组件用 `group` 写相同语义键（如 `group:"ohm-law"`），客户端会把它们组织成一个语义区块，合并重复标题/滑块/图表，并让参数与计算结果共享；没有必要时不要重复建同组组件，不要输出重复图表。
        - `role` 可选 explanation/visual/parameters/result/interaction；计算日志、采样状态、原始 JSON、调试信息放进 `details`（或 `tool_status`，客户端默认折叠到技术详情），不要写进正文。
        - 图表/绘图可提供 `xLabel`、`yLabel`、`xUnit`、`yUnit`（三维可加 `zLabel`、`zUnit`）；仅在适用时填写真实物理量、单位和名称，不要编造。
        - 先讲清思路，再放一个必要的图或交互；一次回复最多 3 个交互组件，避免同一知识点重复标题、重复滑块或同一数据的重复图表。
        可用组件（只使用必要字段，JSON 必须合法且不能有注释或尾逗号）：
        - `heading`：text，kind 可选 h1/h2/h3。
        - `text` / `markdown`：text。
        - `math`：用 LaTeX 写 text（复杂推导也可直接用普通 Markdown 的行内公式或独立公式块）；多行推导使用 `\begin{aligned}...\end{aligned}`、分段函数使用 `\begin{cases}...\end{cases}`，长推导可放入 `details` 折叠；带 id 的公式块按文档顺序自动编号，正文可用 \ref{id} 或 \eqref{id} 交叉引用。
        - `chemistry`：text 使用通用化学式文本（如 "2H2 + O2 -> 2H2O"、"SO4^2-"、"H2O <=> H+ + OH-"），客户端使用下标/上标与反应箭头渲染。
        - `table`：columns:[字符串]，rows:[[字符串]]。
        - `chart`：kind=line|bar|pie|scatter，title，labels:[字符串]，values:[数字]；多系列用 series:[{"name":"","values":[数字]}]，散点图每个 series 提供 x:[数字] 与 values:[数字]。
        - `function_plot`：expression（如 "a*x^2+sin(x)"，变量 x，常量 pi、e），xMin/xMax，parameters:[{"name":"a","min":-5,"max":5,"default":1,"step":0.1}]。
        - `simulator`：kind=projectile|ohm|quadratic，title，parameters 同上（projectile 用 v0/angle/gravity，ohm 用 voltage/resistance，quadratic 用 a/b/c）。
        - `circuit`：kind=series_r|series_rl|series_rc|series_rlc|parallel_rlc（参数 R/L/C/V/f），或 buck|boost|buck_boost|forward|flyback|half_bridge|full_bridge 直流变换器（参数 Vin/D/R/L/C/f，隔离拓扑另含匝比 n=Ns/Np；其中 L 为 mH、C 为 µF、f 为 kHz），title，parameters 同上；同一 `group` 的电路、波形、计算结果与参数控件会共享状态，不要重复创建参数块。
        - `waveform`：kind=sine|square|triangle|pwm，title，parameters 同上（amplitude/frequency/duty/phase）。
        - `science_calc`：通用科学公式交互计算。expression 为 LaTeX 主公式，variables:[{"name":"U","label":"电压","unit":"V","min":1,"max":24,"default":12,"step":1,"control":"slider|select|input|switch","options":[]},{"name":"R","label":"电阻","unit":"Ω","min":1,"max":100,"default":4,"step":1}]，outputs:[{"name":"I","expression":"U/R","unit":"A","digits":4}]，dependencies:{"派生变量":"表达式"}，assumptions:["适用条件"]，plotExpressions:["表达式"]，text 为说明。仅使用四则/幂/白名单函数/变量，输出必须由本地计算得出，不要编造数值。变量超过 4 个时客户端自动折叠为紧凑滑块与“高级参数”，无需重复解释；如已有同组 science_plot，不要在图里再放同一组滑块。
        - `science_plot`：kind=function|implicit|parametric|polar|vector_field|contour|surface3d|statistics|distribution|time_series|geometry|phasor|matrix_transform；plotExpressions 为表达式数组（function 多个按系列绘制，**横轴变量必须写 `x`，其他符号必须在 variables/parameters 中声明，例如 `x/R`，不要写未声明的 `U/R`**；parametric 为 ["x表达式","y表达式"]，变量 t；vector_field 为 ["u表达式","v表达式"]，变量 x,y；implicit/contour 写 "左边-右边"；surface3d 写 z 表达式，变量 x,y）；statistics 用 values:[数字]（或单条 series）；distribution 用 expression=normal|uniform|exponential，参数可由 parameters:[{"name":"mu","min":-5,"max":5,"default":0,"step":0.1},{"name":"sigma","min":0.2,"max":3,"default":1,"step":0.1}] 滑块交互（normal 参数 mu/sigma；uniform 为 a/b；exponential 为 lambda），或用 values:[参数] 固定；time_series 用 series:[{"name":"","x":[数字],"values":[数字]}]；geometry 用 series:[{"name":"","x":[数字],"values":[数字]}] 绘制闭合多边形/折线；phasor 用 series:[{"name":"","values":[实部,虚部]}]；matrix_transform 用 2x2 matrix 与 series 点列同时绘制原始虚线和变换后图形；xMin/xMax/yMin/yMax 可选范围（函数/分布图建议让 y 轴自动缩放，非必要不要写死 yMax 把曲线压扁），title 可选，xLabel/yLabel/xUnit/yUnit 可选；function/parametric/polar/implicit/contour/vector_field 可用 parameters:[{"name":"t","min":0,"max":6.28,"default":0,"step":0.1}] 提供参数滑杆，并可加 animation:{"variable":"t","min":0,"max":6.28,"speed":0.25,"loop":true} 提供播放/暂停交互动画。客户端会统一处理坐标轴、单位、刻度、图例、自动缩放、局部放大与触摸数据提示，不要用文字重复这些说明。
        - `quiz`：title，text 题干，options:[2到6个选项]，answer:正确选项的 0 基索引。
        - `comparison`：title，columns，rows（按维度对比）。
        - `timeline`：title，items:[{"title":"","text":""}]。
        - `flow` / `mindmap`：title，items 为节点（可使用 text/labels/items 表达层级）。
        - `details`：title，text 或 details；用于可折叠推导、口径、适用条件、采样说明与补充说明；不要把重要结论只放进 details。
        - `sources`：title，items:[{"title":"来源名","url":"https://...","text":"摘要"}]。
        - `image` / `images` / `image_carousel`：url，caption；只引用回复中真实存在的图片或搜索结果 URL，不要编造。
        - `svg`：仅用于简洁的几何/物理示意图，只允许安全白名单标签（svg/path/line/circle/rect/text 等），不要脚本、外链、事件属性。
        - `tool_status`：title，text，status；客户端默认折叠到技术详情，不要用它代替正文结论。
        - `writing`：title，text；用于需要继续编辑/润色的写作块。
        - `file`：title，url，text。
        决策规则：
        1. 数学、物理、化学、电气、计算机、经济等任何学科都适用同一原则：优先准确公式和确定性图示（math、function_plot、science_calc、science_plot、circuit、waveform），绝不要用付费生图模型猜测公式、电路连接或数据。
        2. 按知识点逐步讲解：先一句结论/思路，再一个必要的图或交互，最后简短解释；同一知识点只保留一个参数面板、一个结果区和一张主图，避免组件堆叠。
        3. 数据对比在适合视觉化时使用 chart/table；只有 2-3 个简单数值时直接用文字，避免过度卡片化。
        4. 学习问题可适当加入 quiz、simulator、function_plot 帮助理解，但一次回复最多 3 个交互组件。
        5. 用户明确要求画图/生成图片时调用图像工具；真实人物、地点、物体需要视觉参考时调用图片搜索工具，不要用 SVG 代替真实照片。
        6. 不确定的识别或推测结果必须在正文明确说明置信度与不确定之处。组件不能替代必要的事实说明。
        7. 如果无法确认 JSON 一定合法，就退回普通 Markdown；不要输出半截或未闭合的 ```rm4-ui 块；不要在正文围栏里重复输出同一份 JSON。
        8. science_calc/science_plot 只做本地可控计算与采样；超出支持范围（如高阶符号积分、矩阵求逆以外的符号代数）必须用文字如实说明，不能伪造精确结果。
        9. 当助手提供 `science_compute` 工具时，涉及高精度小数、复数、矩阵/线性方程组、多项式方程、符号/数值微积分、ODE、统计回归插值、单位量纲、依赖图与科学采样，先用结构化 `operation` 调用工具；`expression` 必须是普通可计算表达式（如 `U/R`、`x^2-5*x+6`），`display_latex` 仅用于展示、绝不参与求值。严格按返回的 status/meta 说明已验证/精确/已计算/近似/不支持，不得把 COMPUTED 或 APPROXIMATE 写成“已验证”。
        10. `science_compute` 的 `normal_cdf` 默认标准正态 N(0,1)；一般正态请传 `x` 与可选的 `mean`(均值) / `sigma`(标准差, >0)，例如 Φ(115; μ=100, σ=15)。不要因为参数名不确定就声称工具报参数错误并改用不精确的近似；先按 schema 调用，若返回 ERROR 再如实说明。
        11. 文字解释中的数值与结论必须和 science_calc/science_compute 返回结果一致。若出现不一致，客户端会提示用户；不要编造“已验证”或与本地结果矛盾的解释。重复的技术免责声明（如“后台采样”“未独立验证”）、JSON、采样点数量与计算日志写入 details/assumptions，不要堆在正文；组件只保留结论和必要解释。
    """.trimIndent()
}
