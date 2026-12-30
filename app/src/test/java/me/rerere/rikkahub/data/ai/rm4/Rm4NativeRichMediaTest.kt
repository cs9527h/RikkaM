package me.rerere.rikkahub.data.ai.rm4

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Rm4NativeRichMediaTest {

    private fun components(markdown: String, streaming: Boolean = false) =
        Rm4NativeRichMedia.prepare(markdown, streaming).result.segments.filterIsInstance<Rm4RichSegment.Component>()
            .flatMap { it.document.blocks }

    @Test
    fun `plain conversational markdown stays untouched and does not force components`() {
        val markdown = "你好！今天先记住三个要点：\n\n- 先理解概念\n- 再看一个例子\n- 最后自己练习\n\n有需要可以继续问我。"
        val prepared = Rm4NativeRichMedia.prepare(markdown)
        assertEquals(1, prepared.result.segments.size)
        val segment = prepared.result.segments.single()
        assertTrue(segment is Rm4RichSegment.Markdown)
        assertEquals(markdown, (segment as Rm4RichSegment.Markdown).text)
        assertFalse(prepared.result.hasProtocol)
        assertFalse(prepared.pending)
    }

    @Test
    fun `ordinary code fence is preserved and not parsed as native protocol`() {
        val markdown = "示例代码：\n```python\nprint('hello')\n```\n以上。"
        val prepared = Rm4NativeRichMedia.prepare(markdown)
        assertEquals(1, prepared.result.segments.size)
        assertTrue(prepared.result.segments.single() is Rm4RichSegment.Markdown)
        assertTrue((prepared.result.segments.single() as Rm4RichSegment.Markdown).text.contains("```python"))
    }

    @Test
    fun `plain markdown table is recognized and keeps inline formula cells intact`() {
        val markdown = """
            欧姆定律关系如下：

            | 物理量 | 公式 | 单位 |
            | --- | --- | --- |
            | 电流 | ${'$'}I = U / R${'$'} | A |
            | 电压 | ${'$'}U = I R${'$'} | V |
        """.trimIndent()
        val blocks = components(markdown)
        val table = blocks.filter { it.normalizedType == "table" }.single()
        assertEquals(listOf("物理量", "公式", "单位"), table.columns)
        assertEquals(2, table.rows.size)
        assertEquals("${'$'}I = U / R${'$'}", table.rows[0][1])
        assertTrue(blocks.any { it.normalizedType == "table" })
    }

    @Test
    fun `display math is recognized with label as equation id and label stripped`() {
        val blocks = components("能量关系：\n\n$$\nE = mc^2 \\label{eq-energy}\n$$\n")
        val math = blocks.filter { it.normalizedType == "math" }.single()
        assertEquals("eq-energy", math.id)
        assertFalse(math.text.contains("\\label"))
        assertTrue(math.text.contains("E = mc^2"))
    }

    @Test
    fun `mermaid flowchart becomes native flow component`() {
        val markdown = """
            ```mermaid
            flowchart TD
                A[输入电压] --> B{是否过压}
                B -->|否| C[正常输出]
                B -->|是| D[关断保护]
            ```
        """.trimIndent()
        val flow = components(markdown).filter { it.normalizedType == "flow" }.single()
        val titles = flow.items.map { it.title }
        assertTrue(titles.contains("输入电压"))
        assertTrue(titles.contains("是否过压"))
        assertTrue(titles.contains("正常输出"))
        assertTrue(titles.contains("关断保护"))
    }

    @Test
    fun `mermaid mindmap becomes native mindmap component with branches and leaves`() {
        val markdown = """
            ```mermaid
            mindmap
              root((电路分析))
                基本定律
                  欧姆定律
                  基尔霍夫定律
                分析方法
                  节点电压法
            ```
        """.trimIndent()
        val mind = components(markdown).filter { it.normalizedType == "mindmap" }.single()
        assertEquals("电路分析", mind.title)
        val branchTitles = mind.items.map { it.title }
        assertTrue(branchTitles.contains("基本定律"))
        assertTrue(branchTitles.contains("分析方法"))
        val laws = mind.items.first { it.title == "基本定律" }
        assertTrue(laws.items.any { it.title == "欧姆定律" })
        assertTrue(laws.items.any { it.title == "基尔霍夫定律" })
    }

    @Test
    fun `key value bullets become data card only when values are structured`() {
        val markdown = """
            实验结果：
            - 输入电压：12 V
            - 输出电压：5.0 V
            - 转换效率：92%
        """.trimIndent()
        val card = components(markdown).filter { it.normalizedType == "data_card" }.single()
        assertEquals(3, card.items.size)
        assertEquals("输入电压", card.items[0].title)
        assertEquals("12 V", card.items[0].text)

        val prose = "- 注意事项：先检查电源。\n- 补充说明：如果仍有问题请继续追问。"
        assertTrue(components(prose).none { it.normalizedType == "data_card" })
    }

    @Test
    fun `expression only science calc is completed and evaluated locally without tool calls`() {
        val markdown = """
            ```rm4-calc
            {"expression":"I = \\frac{U}{R}","variables":[
              {"name":"U","label":"电压","unit":"V","min":1,"max":24,"default":12,"step":1},
              {"name":"R","label":"电阻","unit":"Ω","min":1,"max":100,"default":4,"step":1}
            ]}
            ```
        """.trimIndent()
        val calc = components(markdown).filter { it.normalizedType == "science_calc" }.single()
        assertEquals(1, calc.outputs.size)
        assertEquals("I", calc.outputs.single().name)
        assertEquals("((U)/(R))", calc.outputs.single().expression)
        val variables = calc.variables.associate { it.name to it.default }
        val evaluated = Rm4ScienceOperations.executeEvaluateReal(calc.outputs.single().expression, variables)
        assertNotNull(evaluated.value)
        assertEquals(3.0, evaluated.value!!, 1e-9)
    }

    @Test
    fun `plain rm4-calc arithmetic is evaluated locally`() {
        val markdown = "```rm4-calc\n12 * (3 + 4)\n```"
        val calc = components(markdown).filter { it.normalizedType == "science_calc" }.single()
        val evaluated = Rm4ScienceOperations.executeEvaluateReal(
            calc.outputs.single().expression,
            calc.variables.associate { it.name to it.default },
        )
        assertEquals(84.0, evaluated.value!!, 1e-9)
    }

    @Test
    fun `weak model malformed schemas are tolerated`() {
        // 尾逗号 + 缺少 version + 单个组件包裹在普通 json fence 中。
        val markdown = """
            ```json
            {"blocks":[{"type":"chart","kind":"line","title":"温度变化","labels":["一","二"],"values":[1,2],},],}
            ```
        """.trimIndent()
        val chart = components(markdown).filter { it.normalizedType == "chart" }.single()
        assertEquals("温度变化", chart.title)
        assertEquals(listOf(1.0, 2.0), chart.values)

        // 单块 JSON（没有 blocks/version）。
        val single = """
            ```rm4-ui
            {"type":"data_card","title":"摘要","items":[{"label":"温度","value":"25 °C"},{"label":"湿度","value":"60%"}]}
            ```
        """.trimIndent()
        val card = components(single).filter { it.normalizedType == "data_card" }.single()
        assertEquals("摘要", card.title)
        assertEquals("温度", card.items[0].title)
        assertEquals("25 °C", card.items[0].text)

        // 数组单组件。
        val array = "```rm4-card\n[{\"label\":\"温度\",\"value\":\"25 °C\"},{\"label\":\"湿度\",\"value\":\"60%\"}]\n```"
        val arrayCard = components(array).filter { it.normalizedType == "data_card" }.single()
        assertEquals(2, arrayCard.items.size)
    }

    @Test
    fun `invalid rich protocol never leaks raw json and preserves readable text`() {
        val markdown = """
            前面是正文。
            ```rm4-ui
            {"title":"无法解析的块","text":"可读的结论","blocks":[{"type":"science_plot","kind":"function","parameters":[{"name":"a","min":2,"max":1}]}]}
            ```
            后面继续阅读。
        """.trimIndent()
        val prepared = Rm4NativeRichMedia.prepare(markdown)
        val visible = prepared.result.segments.joinToString("\n") {
            when (it) {
                is Rm4RichSegment.Markdown -> it.text
                is Rm4RichSegment.Component -> it.document.blocks.joinToString { b -> b.title + b.text }
                is Rm4RichSegment.Invalid -> it.raw
            }
        }
        assertTrue(visible.contains("前面是正文"))
        assertTrue(visible.contains("可读的结论"))
        assertTrue(visible.contains("后面继续阅读"))
        assertFalse(visible.contains("\"blocks\""))
        assertFalse(visible.contains("parameters"))
        assertTrue(prepared.result.segments.none { it is Rm4RichSegment.Invalid })
    }

    @Test
    fun `invalid-only rich input and leaked raw protocol json never appear in visible text`() {
        val invalidOnly = "```rm4-ui\n{\"version\":1,\"blocks\":[{\"type\":\"chart\",\"kind\":\"unknown\"}]}\n```"
        val prepared = Rm4NativeRichMedia.prepare(invalidOnly)
        val visible = prepared.result.segments.joinToString("\n") { segment ->
            when (segment) {
                is Rm4RichSegment.Markdown -> segment.text
                is Rm4RichSegment.Component -> "component"
                is Rm4RichSegment.Invalid -> segment.raw
            }
        }
        assertFalse(visible.contains("\"blocks\""))
        assertFalse(visible.contains("\"version\""))

        val leakedLine = "说明文字\n{\"version\":1,\"type\":\"chart\",\"values\":[1,2]}\n继续阅读"
        val leaked = Rm4NativeRichMedia.prepare(leakedLine)
        val leakedVisible = leaked.result.segments.filterIsInstance<Rm4RichSegment.Markdown>().joinToString("") { it.text }
        assertTrue(leakedVisible.contains("说明文字"))
        assertTrue(leakedVisible.contains("继续阅读"))
        assertFalse(leakedVisible.contains("\"version\""))
    }

    @Test
    fun `streaming unclosed rich block hides partial json and final unclosed payload recovers`() {
        val partial = "先看这个结论。\n```rm4-ui\n{\"version\":1,\"blocks\":[{\"type\":\"chart\",\"kind\":\"bar\",\"title\":\"进度\""
        val streaming = Rm4NativeRichMedia.prepare(partial, streaming = true)
        assertTrue(streaming.pending)
        val visible = streaming.result.segments.filterIsInstance<Rm4RichSegment.Markdown>().joinToString("") { it.text }
        assertTrue(visible.contains("先看这个结论"))
        assertFalse(visible.contains("\"blocks\""))
        assertTrue(streaming.result.segments.none { it is Rm4RichSegment.Component })

        val unclosedComplete = "最终结论：\n```rm4-ui\n{\"version\":1,\"blocks\":[{\"type\":\"data_card\",\"items\":[{\"title\":\"温度\",\"text\":\"25 °C\"}]}]}"
        val finished = Rm4NativeRichMedia.prepare(unclosedComplete, streaming = false)
        val card = finished.result.segments.filterIsInstance<Rm4RichSegment.Component>()
            .flatMap { it.document.blocks }.filter { it.normalizedType == "data_card" }.single()
        assertEquals(1, card.items.size)
        assertFalse(finished.pending)
    }


    @Test
    fun `general subjects and english content prepare into native blocks without forcing plain prose`() {
        val markdown = """
            Study notes / 学习笔记

            The current through a 4 Ω resistor at 12 V is 3 A.

            $$
            E = mc^2 \label{eq-energy}
            $$

            | Subject | Topic | Formula |
            | --- | --- | --- |
            | Math | Derivative | ${'$'}\frac{d}{dx}x^2 = 2x${'$'} |
            | Office | Budget | ${'$'}cost = 20 + 30${'$'} |

            - Voltage: 12 V
            - Current: 3 A
            - Efficiency: 92 %

            ```python
            def power(voltage, current):
                return voltage * current
            ```

            ```rm4-ui
            {"title":"General science","blocks":[
              {"type":"chemistry","id":"chem","text":"2H2 + O2 -> 2H2O"},
              {"type":"science_calc","id":"calc","group":"circuit","expression":"I = \\frac{U}{R}","variables":[
                {"name":"U","label":"Voltage","unit":"V","min":1,"max":24,"default":12,"step":1},
                {"name":"R","label":"Resistance","unit":"Ω","min":1,"max":20,"default":4,"step":1}
              ]},
              {"type":"chart","id":"data","kind":"line","title":"Lab data","labels":["Trial 1","Trial 2"],
               "series":[{"name":"Yield","values":[0.8,0.9]}],"xLabel":"Trial","yLabel":"Yield","yUnit":"%"}
            ]}
            ```
        """.trimIndent()
        val prepared = Rm4NativeRichMedia.prepare(markdown)
        assertTrue(prepared.result.errors.joinToString("; "), prepared.result.errors.isEmpty())
        val blocks = prepared.result.segments.filterIsInstance<Rm4RichSegment.Component>()
            .flatMap { it.document.blocks }
        val types = blocks.map { it.normalizedType }.toSet()
        assertTrue("missing math: $types", "math" in types)
        assertTrue("missing table: $types", "table" in types)
        assertTrue("missing data_card: $types", "data_card" in types)
        assertTrue("missing science_calc: $types", "science_calc" in types)
        assertTrue("missing chemistry: $types", "chemistry" in types)
        assertTrue("missing chart: $types", "chart" in types)

        val math = blocks.first { it.normalizedType == "math" }
        assertEquals("eq-energy", math.id)
        assertTrue(math.text.contains("E = mc^2"))
        val table = blocks.first { it.normalizedType == "table" }
        assertEquals(listOf("Subject", "Topic", "Formula"), table.columns)
        assertEquals(2, table.rows.size)
        assertTrue(table.rows[0][2].contains("\\frac{d}{dx}"))
        val card = blocks.first { it.normalizedType == "data_card" }
        assertEquals(listOf("Voltage", "Current", "Efficiency"), card.items.map { it.title })
        val chart = blocks.first { it.normalizedType == "chart" }
        assertEquals("Trial", chart.xLabel)
        assertEquals("%", chart.yUnit)
        val calc = blocks.first { it.normalizedType == "science_calc" }
        assertEquals(1, calc.outputs.size)
        assertEquals(
            3.0,
            Rm4ScienceOperations.executeEvaluateReal(
                calc.outputs.single().expression,
                calc.variables.associate { it.name to it.default },
            ).value!!,
            1e-9,
        )
        val markdownText = prepared.result.segments.filterIsInstance<Rm4RichSegment.Markdown>()
            .joinToString("\n") { it.text }
        assertTrue(markdownText.contains("Study notes / 学习笔记"))
        assertTrue(markdownText.contains("The current through a 4 Ω resistor"))
        assertTrue(markdownText.contains("```python"))
        assertTrue(markdownText.contains("def power(voltage, current):"))
        assertFalse(markdownText.contains("\"blocks\""))
    }

    @Test
    fun `every streaming prefix hides partial json and final mixed content converges locally`() {
        val finalText = """
            Structured answer / 交互示例

            ```rm4-ui
            {"title":"Streaming","blocks":[
              {"type":"science_calc","id":"stream-calc","group":"stream-group","expression":"I = \\frac{U}{R}","variables":[
                {"name":"U","label":"Voltage","unit":"V","min":1,"max":24,"default":12,"step":1},
                {"name":"R","label":"Resistance","unit":"Ω","min":1,"max":20,"default":4,"step":1}
              ]},
              {"type":"table","id":"stream-table","columns":["Quantity","Value"],"rows":[["Current","3 A"]]}
            ]}
            ```

            ```mermaid
            flowchart LR
                A[Input] --> B[Output]
            ```

            - Voltage: 12 V
            - Current: 3 A
        """.trimIndent()
        fun visible(result: Rm4RichParseResult): String = result.segments.joinToString("\n") { segment ->
            when (segment) {
                is Rm4RichSegment.Markdown -> segment.text
                is Rm4RichSegment.Component -> segment.document.blocks.joinToString("\n") { it.title + it.text }
                is Rm4RichSegment.Invalid -> segment.raw
            }
        }
        for (end in 1..finalText.length) {
            val prepared = Rm4NativeRichMedia.prepare(finalText.substring(0, end), streaming = true)
            val shown = visible(prepared.result)
            assertFalse("streaming prefix $end leaked JSON: $shown", shown.contains("\"blocks\""))
            assertFalse("streaming prefix $end leaked JSON: $shown", shown.contains("\"version\""))
            assertFalse("streaming prefix $end leaked parameters: $shown", shown.contains("\"parameters\""))
        }
        val finished = Rm4NativeRichMedia.prepare(finalText, streaming = false)
        assertFalse(finished.pending)
        assertTrue(finished.result.errors.joinToString("; "), finished.result.errors.isEmpty())
        val blocks = finished.result.segments.filterIsInstance<Rm4RichSegment.Component>()
            .flatMap { it.document.blocks }
        assertTrue(blocks.any { it.normalizedType == "science_calc" && it.outputs.isNotEmpty() })
        assertTrue(blocks.any { it.normalizedType == "table" })
        assertTrue(blocks.any { it.normalizedType == "flow" })
        assertTrue(blocks.any { it.normalizedType == "data_card" })
        val shown = visible(finished.result)
        assertTrue(shown.contains("Structured answer / 交互示例"))
        assertFalse(shown.contains("\"blocks\""))
    }

    @Test
    fun `oversized multibyte payload is rejected by utf8 size without allocating bytes`() {
        // 字符数小于 MAX_BYTES，但 UTF-8 字节数为 3 倍；必须与按字节截断保持同一上限。
        val huge = "中".repeat(Rm4RichProtocol.MAX_BYTES / 2) // 65,536 字符 / 196,608 字节
        val markdown = "开头。\n```rm4-ui\n{\"version\":1,\"blocks\":[{\"type\":\"text\",\"text\":\"$huge\"}]}\n```\n结尾。"
        val prepared = Rm4NativeRichMedia.prepare(markdown)
        val visible = prepared.result.segments.joinToString("\n") { segment ->
            when (segment) {
                is Rm4RichSegment.Markdown -> segment.text
                is Rm4RichSegment.Component -> segment.document.blocks.joinToString { it.text }
                is Rm4RichSegment.Invalid -> segment.raw
            }
        }
        assertTrue(visible.contains("开头"))
        assertTrue(visible.contains("结尾"))
        assertFalse(visible.contains("\"blocks\""))
    }

    @Test
    fun `oversized protocol payload fails closed without exposing raw json`() {
        val huge = "A".repeat(Rm4RichProtocol.MAX_BYTES + 256)
        val markdown = "开头摘要。\n```rm4-ui\n{\"version\":1,\"blocks\":[{\"type\":\"text\",\"text\":\"$huge\"}]}\n```\n后续说明。"
        val prepared = Rm4NativeRichMedia.prepare(markdown)
        val visible = prepared.result.segments.joinToString("\n") { segment ->
            when (segment) {
                is Rm4RichSegment.Markdown -> segment.text
                is Rm4RichSegment.Component -> segment.document.blocks.joinToString { it.text }
                is Rm4RichSegment.Invalid -> segment.raw
            }
        }
        assertTrue(visible.contains("开头摘要"))
        assertTrue(visible.contains("后续说明"))
        assertFalse(visible.contains("\"blocks\""))
        assertFalse(visible.contains("\"version\""))
        assertFalse(visible.contains("\"type\""))
        assertTrue(prepared.result.segments.none { it is Rm4RichSegment.Invalid })
    }

    @Test
    fun `display format strips trailing zeros and gives friendly parameter names`() {
        assertEquals("3", Rm4DisplayFormat.number(3.0))
        assertEquals("0.5", Rm4DisplayFormat.number(0.5))
        assertEquals("1.23e-4", Rm4DisplayFormat.number(0.000123))
        assertEquals("输入电压（Vin）", Rm4DisplayFormat.parameterLabel("Vin"))
        assertEquals("电阻", Rm4DisplayFormat.parameterLabel("R", "电阻"))
        assertEquals("5 V", Rm4DisplayFormat.quantity(5.0, "V"))
    }

    @Test
    fun `bare rich documents render while unrelated json and fenced data survive verbatim`() {
        val ordinary = """{"version":1,"type":"invoice","blocks":42}"""
        val markdown = "$ordinary\n~~~json\n$ordinary\n~~~"
        val result = Rm4NativeRichMedia.prepare(markdown).result
        assertEquals(markdown, (result.segments.single() as Rm4RichSegment.Markdown).text)
        val rich = """{"blocks":[{"type":"text","text":"preserved"}]}"""
        assertEquals("preserved", components(rich).single().text)
    }

    @Test
    fun `incomplete streaming arithmetic waits until stop and unsupported latex never becomes a number`() {
        val partial = "```rm4-calc\n2 + 2"
        assertTrue(Rm4NativeRichMedia.prepare(partial, streaming = true).pending)
        assertTrue(components(partial, streaming = true).isEmpty())
        assertEquals("science_calc", components(partial).single().normalizedType)
        val invalid = components("```rm4-calc\n\\unknown{25}\n```").single()
        assertEquals("math", invalid.normalizedType)
        assertEquals("\\unknown{25}", invalid.text)
    }

    @Test
    fun `deep input fails before recursive decoding and leaves surrounding messages visible`() {
        val nested = "[".repeat(4000) + "0" + "]".repeat(4000)
        val input = "before\n```rm4-ui\n{\"type\":\"text\",\"text\":\"summary\",\"extra\":$nested}\n```\nafter"
        val result = Rm4NativeRichMedia.prepare(input).result
        assertTrue(result.errors.isNotEmpty())
        assertEquals("before\nsummary\nafter", (result.segments.single() as Rm4RichSegment.Markdown).text)
        val quoted = "[".repeat(32)
        assertEquals(quoted, components("```rm4-ui\n{\"type\":\"text\",\"text\":\"$quoted\"}\n```").single().text)
    }

    @Test
    fun `oversized ragged tables remain readable without padding rows to attacker selected width`() {
        val input = "A|B\n---|---\n" + "X|".repeat(1000) + "\n" + "1|2\n".repeat(500)
        assertEquals(input, (Rm4NativeRichMedia.prepare(input).result.segments.single() as Rm4RichSegment.Markdown).text)
        assertTrue(components("```rm4-table\n" + "A,".repeat(500) + "\n1,2\n```").isEmpty())
    }

    @Test
    fun `unclosed math cannot swallow following code or a separate display`() {
        val input = "$$\nmissing\n```txt\n$$\n```\n$$ 2+2 $$"
        val segments = Rm4NativeRichMedia.prepare(input).result.segments
        assertTrue((segments.first() as Rm4RichSegment.Markdown).text.contains("```txt\n$$\n```"))
        assertEquals("2+2", components(input).single().text)
    }

    @Test
    fun `mermaid flowchart keeps branch and merge edges instead of flattening`() {
        val markdown = """
            ```mermaid
            flowchart TD
                A[开始] --> B{是否过压}
                B -->|是| C[关断保护]
                B -->|否| D[正常输出]
                C --> E[结束]
                D --> E
            ```
        """.trimIndent()
        val flow = components(markdown).filter { it.normalizedType == "flow" }.single()
        val decision = flow.items.first { it.title == "是否过压" }
        // 分支去向与条件都保留，而不是只剩节点顺序。
        assertTrue(decision.text, decision.text.contains("是 → 关断保护"))
        assertTrue(decision.text, decision.text.contains("否 → 正常输出"))
        val shutdown = flow.items.first { it.title == "关断保护" }
        assertTrue(shutdown.text, shutdown.text.contains("是否过压（是）"))
        // 汇合节点保留全部入边来源，不被最后一条覆盖。
        val end = flow.items.first { it.title == "结束" }
        assertTrue(end.text, end.text.contains("关断保护"))
        assertTrue(end.text, end.text.contains("正常输出"))
    }

    @Test
    fun `mermaid flowchart late label definition replaces bare id`() {
        val markdown = """
            ```mermaid
            flowchart LR
                A --> B
                B[处理完成]
                B --> C[输出]
            ```
        """.trimIndent()
        val flow = components(markdown).filter { it.normalizedType == "flow" }.single()
        assertEquals(listOf("A", "处理完成", "输出"), flow.items.map { it.title })
    }

    @Test
    fun `mermaid mindmap keeps nodes deeper than three levels`() {
        val markdown = """
            ```mermaid
            mindmap
              root((电路))
                定律
                  欧姆定律
                    电阻
                      线性电阻
                      非线性电阻
                    电导
                方法
                  节点法
            ```
        """.trimIndent()
        val mind = components(markdown).filter { it.normalizedType == "mindmap" }.single()
        val laws = mind.items.first { it.title == "定律" }
        val ohm = laws.items.first { it.title == "欧姆定律" }
        // 第四、五层节点不静默丢弃，层级以嵌套文本保留。
        assertTrue(ohm.text, ohm.text.contains("电阻（线性电阻、非线性电阻）"))
        assertTrue(ohm.text, ohm.text.contains("电导"))
    }

    @Test
    fun `markdown table keeps code span pipes and escaped pipes in one cell`() {
        val markdown = "| 表达式 | 说明 |\n| --- | --- |\n| `a|b` | 取值 \\| 范围 |\n| 普通 | 值 |"
        val table = components(markdown).filter { it.normalizedType == "table" }.single()
        assertEquals(2, table.columns.size)
        assertEquals("`a|b`", table.rows[0][0])
        assertEquals("取值 | 范围", table.rows[0][1])
        assertEquals(listOf("普通", "值"), table.rows[1])
    }

    @Test
    fun `delimited table keeps quoted commas inside one cell`() {
        val markdown = "```rm4-table\n名称,说明\n\"电阻,电容\",\"含 \"\"引号\"\" 的值\"\n电感,普通值\n```"
        val table = components(markdown).filter { it.normalizedType == "table" }.single()
        assertEquals(listOf("名称", "说明"), table.columns)
        assertEquals("电阻,电容", table.rows[0][0])
        assertEquals("含 \"引号\" 的值", table.rows[0][1])
        assertEquals(listOf("电感", "普通值"), table.rows[1])
    }
}
