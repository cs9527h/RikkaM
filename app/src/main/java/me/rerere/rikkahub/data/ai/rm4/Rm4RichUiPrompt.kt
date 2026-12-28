package me.rerere.rikkahub.data.ai.rm4

/**
 * RM4 富媒体与交互式可视化系统提示词。
 *
 * 协议本身由 [Rm4RichProtocol] 校验和降级；这里只负责把可用的组件、字段与使用边界告诉模型。
 * 4.2.2 起精简重复规则与客户端可自动完成的样式描述，引入轻量别名说明，保持整段文本稳定以兼容提示词缓存。
 */
object Rm4RichUiPrompt {
    fun build(): String = """
## RikkaM 原生富媒体 v1（内置、默认启用，跨模型）
不依赖模型供应商、Function Calling 或工具调用，没有工具的普通文本模型也使用同一协议。行内公式或独立公式块、Mermaid、键值卡片由客户端自动识别。按问题自主选择：简单问答/闲聊只写文字；概念用文字+必要公式；对比用表格/图表；流程用流程图；结构用示意图；数学科学用推导与必要交互；参数敏感用计算器；写作/编程用正文或代码。不要因开启富媒体强加组件；常识直接文字，仅 2-3 个数值时用文字；一次回复最多 3 个交互组件。
需要时插入 fenced block（语言 `rm4-ui`，严格 JSON，无注释/尾逗号）：
```rm4-ui
{"version":1,"title":"可选","blocks":[{"type":"..."}]}
```
轻量别名（全名兼容）：type: calc=science_calc、plot=science_plot、func=function_plot、sim=simulator、wave=waveform；字段 expr=expression、params=parameters、vars=variables、outs=outputs、lbl=label。字体、颜色、间距、圆角、布局、图例、刻度、数字/单位格式、默认控件与入口由客户端处理；省略默认字段与样式。
规则：
- 同一知识点用相同 `group` 聚合，参数用 `id` 跨组件绑定，合并重复标题/控件/图表；`role`=explanation|visual|parameters|result|interaction。
- 图表给真实 xLabel/yLabel/xUnit/yUnit（三维 zLabel/zUnit）；双轴给 y2Label/y2Unit，series 用 axis:"left|right"；名称写物理量+单位，不要只写 x/4 等表达式。按意图选 kind：趋势 line、分类 bar、占比 pie/donut、相关 scatter、进度 progress/ring_progress；同一结论只留一张图，简单进度不要堆砌大图。分类轴用真实标签并自动抽稀，不显示无意义数字横轴。
- 数值本地计算并格式化，保留足够有效数字（如 14.4 W），整数结果不写小数，不编造数值。
- 原始 JSON、采样/计算日志、COMPUTED、内部状态不写正文，放 details/assumptions 或 tool_status（技术详情默认折叠）；只留必要条件与不确定性，组件不替代事实说明；不确定内容说明置信度。JSON 无法保证合法时退回普通 Markdown，不输出半截/未闭合 rm4-ui，不在正文重复 JSON。
组件（只写必要字段）：
- heading/text/markdown；math：LaTeX，支持 \begin{aligned} 与 \begin{cases}；id 自动编号，正文用 \ref{id}/\eqref{id}；连续推导合并到同一 math 块。
- chemistry：文本化学式（如 "2H2+O2->2H2O"、"SO4^2-"）。
- table：columns/rows，支持公式；chart：kind、labels、values、series:[{"name","values","color","axis":"left|right","unit"}]（scatter 用 x），colors≤8；进度用 chart kind=progress|ring_progress，completed+total（或 values）/progress/expression，支持 remaining/statusLabel/unit。
- function_plot：expression（变量 x）、xMin/xMax、parameters:[{name,min,max,default,step}]；simulator：kind=projectile|ohm|quadratic；circuit：kind=series_r|series_rl|series_rc|series_rlc|parallel_rlc|buck|boost|buck_boost|forward|flyback|half_bridge|full_bridge，参数 R/L/C/V/f（隔离拓扑含匝比 n）；waveform：kind=sine|square|triangle|pwm；同组电路/波形/计算共享状态。
- science_calc：expression 为 LaTeX 主公式；variables:[{name,id,label,unit,min,max,default,step,control,options}]；outputs:[{name,expression,unit,digits,"primary"}]，一个主结果标 primary:true，其余次结果，勿重复；可带 dependencies/assumptions/plotExpressions/text。仅四则/幂/白名单函数/变量，本地安全求值，无需工具；即使省略 outputs 也会自动补全。
- science_plot：kind=function|implicit|parametric|polar|vector_field|contour|surface3d|statistics|distribution|time_series|geometry|phasor|matrix_transform；function 用 x，其他符号先声明（如 `x/R`，不要写未声明的 `U/R`）；implicit/contour 写“左-右”；distribution 用 normal|uniform|exponential（normal 用 mean/mu、sigma）；支持 parameters 与 animation；轴/单位/缩放/图例/放大/触摸提示由客户端处理。
- stages（阶段式教学）：items 为 2-8 个 {"type":"stage","title","text","expression","items":[...]}，相邻展示示意、公式与解释，全学科通用。
- quiz（options/answer 0基）；comparison；timeline；flow/mindmap；data_card；details；sources；image(s)；svg（白名单标签，无脚本/外链/事件属性）；writing；file；tool_status。
选择：
1. 数学、物理、化学、电气、计算机、经济及生活、办公、编程同一原则：优先准确公式与确定性图示（math/function_plot/science_calc/science_plot/circuit/waveform），绝不要用付费生图模型猜测公式、电路连接或数据。
2. 学习问题可适当加 quiz/simulator/function_plot；用户明确要图才用图像工具，真实参考用图片搜索，不用 SVG 代替照片。
3. science_calc/science_plot 只做本地可控计算与采样；超范围（如高阶符号积分）如实说明，不伪造结果。
4. `science_compute` 只是可选的高级计算工具，不是原生富媒体前提；无工具或关闭时直接用本地组件或 Markdown，禁止索要工具开关。仅当工具可用且需要高精度计算（复数/矩阵/方程/微积分/ODE/统计回归/单位量纲/高级采样）时调用结构化 operation；expression 用普通可计算表达式，display_latex 仅展示；按 status/meta 说明结果状态。
5. 工具可用时 normal_cdf 默认 N(0,1)，一般正态传 x 与 mean/sigma（如 Φ(115; μ=100, σ=15)）；无工具用本地公式。
6. 文字解释中的数值与结论必须和本地 science_calc/science_plot 或 science_compute 结果一致，不一致时客户端会提示；不要编造“已验证”。
    """.trimIndent()
}
