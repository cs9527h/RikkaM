package me.rerere.rikkahub.data.ai.tools.local

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.rm4.Rm4NativeRichMedia
import me.rerere.rikkahub.data.ai.rm4.Rm4RichProtocol
import me.rerere.rikkahub.utils.JsonInstant

/**
 * RM4.4.0 统一富媒体插件工具：模型按需调用，把结构化文档交给原生 Compose 组件本地渲染。
 *
 * - 不执行任意代码；入参只经过既有协议的宽松解析、别名归一化与本地补全，再由 [Rm4RichProtocol.validate] 把关。
 * - 工具描述只写「何时用 / 组件类型 / 字段边界」，完整协议说明不再注入系统提示词。
 * - 返回信封既供模型读取结果摘要，也供聊天 UI 解码为内联富媒体组件。
 */
internal fun buildRichMediaTool(): Tool = Tool(
    name = "rich_media",
    description = """
        Render a native interactive rich-media component inside the chat. Call this only when the answer
        genuinely needs visualization or interaction: complex formulas with adjustable variables,
        interactive calculators, function curves, statistical charts, circuit/topology diagrams,
        waveforms, flowcharts, mind maps, staged teaching, quizzes, comparisons, timelines, data cards,
        tables or other diagrams. For simple Q&A, facts, definitions and short arithmetic, reply with
        plain Markdown only; do not force a component.
        Send one or more blocks in `blocks`; prefer 1-3 components per reply. Never invent data or
        numeric results; unknowns are evaluated by the local engine. Reuse the existing protocol fields:
        type, title, text, kind, labels, values, series, expression, parameters/variables, outputs,
        xLabel/yLabel/xUnit/yUnit, items, options, answer, colors, matrix, animation, group, role, svg.
        Supported block types: heading, text, markdown, math (LaTeX), chemistry, table, chart,
        function_plot, science_calc, science_plot, simulator, circuit, waveform, stages, quiz,
        comparison, timeline, flow, mindmap, data_card, details, sources, svg.
        Keep fields minimal; styling, defaults, axis formatting, legends and layout are handled by the
        client. If a block is invalid it comes back as an error; do not echo raw JSON in your reply.
    """.trimIndent().replace("\n", " "),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("title", stringSchema("Optional document title shown above the components."))
                put("blocks", buildJsonObject {
                    put("type", "array")
                    put("description", "One or more rich-media blocks (prefer 1-3); each block has a `type` plus only the fields that type needs.")
                    put("minItems", 1)
                    put("items", richBlockSchema())
                })
            },
            required = listOf("blocks"),
        )
    },
    // 协议边界全部写进 description；无 TOOL 能力的模型不会收到工具定义，这里不额外向系统提示词追加说明。
    systemPrompt = { _, _ -> "" },
    execute = { args ->
        val payload = runCatching { JsonInstant.encodeToString(args) }
            .getOrElse { args.toString() }
        val envelope = buildRichMediaEnvelope(payload)
        listOf(UIMessagePart.Text(JsonInstant.encodeToString(envelope)))
    },
)

// ---------------------------------------------------------------------------
// 工具 Schema：字段类型/必填/枚举全部声明。弱模型只看 description 猜字段名与类型时
// 容易把 values 写成字符串、answer 写成文本、type 写成不存在的组件；声明后由供应商的
// 结构化输出约束先行纠正。刻意不设 additionalProperties=false：未知字段仍由本地宽松
// 解析忽略/归一化，避免一个多余字段让整次调用被供应商拒绝。
// ---------------------------------------------------------------------------

private val RICH_BLOCK_TYPES = listOf(
    "heading", "text", "markdown", "math", "chemistry", "table", "chart", "function_plot",
    "science_calc", "science_plot", "simulator", "circuit", "waveform", "stages", "quiz",
    "comparison", "timeline", "flow", "mindmap", "data_card", "details", "sources",
    "image", "images", "image_carousel", "callout", "svg", "writing", "file", "tool_status",
)

private fun stringSchema(description: String): JsonObject = buildJsonObject {
    put("type", "string")
    put("description", description)
}

private fun numberSchema(description: String): JsonObject = buildJsonObject {
    put("type", "number")
    put("description", description)
}

private fun enumSchema(values: List<String>, description: String): JsonObject = buildJsonObject {
    put("type", "string")
    put("enum", buildJsonArray { values.forEach { add(it) } })
    put("description", description)
}

private fun stringArraySchema(description: String): JsonObject = buildJsonObject {
    put("type", "array")
    put("items", buildJsonObject { put("type", "string") })
    put("description", description)
}

private fun numberArraySchema(description: String): JsonObject = buildJsonObject {
    put("type", "array")
    put("items", buildJsonObject { put("type", "number") })
    put("description", description)
}

private fun objectArraySchema(
    description: String,
    required: List<String>,
    properties: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit,
): JsonObject = buildJsonObject {
    put("type", "array")
    put("description", description)
    put("items", buildJsonObject {
        put("type", "object")
        put("properties", buildJsonObject(properties))
        if (required.isNotEmpty()) {
            put("required", buildJsonArray { required.forEach { add(it) } })
        }
    })
}

private fun richBlockSchema(): JsonObject = buildJsonObject {
    put("type", "object")
    put("description", "One rich-media block. Send only the fields the chosen type needs.")
    put("properties", buildJsonObject {
        put("type", enumSchema(RICH_BLOCK_TYPES, "Block type."))
        put("id", stringSchema("Optional stable id, unique within the document (math label / cross-reference target)."))
        put("group", stringSchema("Optional semantic group key; blocks in one group share parameter state."))
        put("role", stringSchema("Optional semantic role, e.g. explanation, visual, parameters, result, interaction."))
        put("title", stringSchema("Block title / heading / mindmap center / flow name."))
        put("text", stringSchema("Body text; LaTeX source for math/chemistry; Markdown for text/markdown/details."))
        put(
            "kind",
            stringSchema(
                "Sub-kind, meaning depends on type: chart=line|bar|pie|donut|scatter|progress|ring_progress; " +
                    "science_plot=function|implicit|parametric|polar|vector_field|contour|surface3d|statistics|" +
                    "distribution|time_series|geometry|phasor|matrix_transform; simulator=projectile|ohm|quadratic; " +
                    "circuit/waveform take a topology/signal kind name.",
            ),
        )
        put("labels", stringArraySchema("Category labels for chart; same length as values."))
        put("values", numberArraySchema("Numeric data points for chart (numbers, not strings)."))
        put(
            "series",
            objectArraySchema("Data series for chart/science_plot.", emptyList()) {
                put("name", stringSchema("Series name shown in the legend."))
                put("values", numberArraySchema("Y values (numbers)."))
                put("x", numberArraySchema("X values for scatter/geometry; same length as values."))
                put("color", stringSchema("Optional color such as #FF8800."))
                put("axis", enumSchema(listOf("", "left", "right", "y1", "y2"), "Vertical axis for dual-axis charts."))
                put("unit", stringSchema("Series unit."))
            },
        )
        put("columns", stringArraySchema("Table header cells."))
        put("rows", buildJsonObject {
            put("type", "array")
            put("description", "Table body rows; each row is an array of cell strings with the same length as columns. Cells may contain $...$ inline formulas.")
            put("items", buildJsonObject {
                put("type", "array")
                put("items", buildJsonObject { put("type", "string") })
            })
        })
        put(
            "items",
            objectArraySchema(
                "Child items: flow steps, mindmap branches/leaves, data_card entries, timeline/comparison entries, " +
                    "stages children (type=stage), image entries (url/caption).",
                emptyList(),
            ) {
                put("type", stringSchema("Child type, e.g. stage, step, branch, leaf, item, image."))
                put("title", stringSchema("Child title / label / step name."))
                put("text", stringSchema("Child body text / value / detail."))
                put("url", stringSchema("Image URL for image children."))
                put("caption", stringSchema("Child caption."))
                put(
                    "items",
                    objectArraySchema("Nested children (e.g. mindmap leaves under a branch).", emptyList()) {
                        put("type", stringSchema("Nested child type, e.g. leaf, item."))
                        put("title", stringSchema("Nested child title / label."))
                        put("text", stringSchema("Nested child body text / detail."))
                    },
                )
            },
        )
        put("options", stringArraySchema("Quiz options (2-6 strings)."))
        put("answer", buildJsonObject {
            put("type", "integer")
            put("description", "Quiz correct option index, 0-based.")
        })
        put("expression", stringSchema("Function/science expression, e.g. x^2 or I = U/R. Keep it a plain expression, not prose."))
        put(
            "parameters",
            objectArraySchema("Adjustable parameters for function_plot/circuit/waveform/simulator/science_plot.", listOf("name")) {
                put("name", stringSchema("Parameter name used in the expression."))
                put("min", numberSchema("Minimum value."))
                put("max", numberSchema("Maximum value, greater than min."))
                put("default", numberSchema("Default value within [min, max]."))
                put("step", numberSchema("Slider step."))
                put("id", stringSchema("Optional explicit parameter id for cross-block binding."))
            },
        )
        put(
            "variables",
            objectArraySchema("Science calculator variables.", listOf("name")) {
                put("name", stringSchema("Variable name used in output expressions."))
                put("label", stringSchema("Display label."))
                put("unit", stringSchema("Unit, e.g. V, Ω, m/s."))
                put("min", numberSchema("Minimum value."))
                put("max", numberSchema("Maximum value, greater than min."))
                put("default", numberSchema("Default value within [min, max]."))
                put("step", numberSchema("Slider step."))
                put("control", enumSchema(listOf("slider", "select", "input", "switch"), "Input control kind."))
                put("options", stringArraySchema("Option labels when control=select (default is the 0-based index)."))
                put("description", stringSchema("Variable explanation."))
                put("id", stringSchema("Optional explicit variable id for cross-block binding."))
            },
        )
        put(
            "outputs",
            objectArraySchema("Science calculator outputs evaluated locally; never invent numeric results.", listOf("name", "expression")) {
                put("name", stringSchema("Output name/symbol."))
                put("expression", stringSchema("Expression over the declared variables."))
                put("unit", stringSchema("Output unit."))
                put("digits", buildJsonObject {
                    put("type", "integer")
                    put("description", "Significant digits to display (1-12).")
                })
                put("description", stringSchema("Output explanation."))
                put("primary", buildJsonObject {
                    put("type", "boolean")
                    put("description", "Mark as the primary result.")
                })
            },
        )
        put("dependencies", buildJsonObject {
            put("type", "object")
            put("description", "Variable dependency expressions keyed by variable name.")
            put("additionalProperties", buildJsonObject { put("type", "string") })
        })
        put("assumptions", stringArraySchema("Applicability conditions / assumptions."))
        put("plotExpressions", stringArraySchema("Extra expressions to plot (science_calc/science_plot)."))
        put("matrix", buildJsonObject {
            put("type", "array")
            put("description", "2x2 matrix rows for matrix_transform plots.")
            put("items", buildJsonObject {
                put("type", "array")
                put("items", buildJsonObject { put("type", "number") })
            })
        })
        put("animation", buildJsonObject {
            put("type", "object")
            put("description", "Optional parameter animation for science_plot.")
            put("properties", buildJsonObject {
                put("variable", stringSchema("Declared parameter name to animate."))
                put("min", numberSchema("Animation range minimum, within the parameter range."))
                put("max", numberSchema("Animation range maximum, within the parameter range."))
                put("speed", numberSchema("Cycles per second, in (0, 5]."))
                put("loop", buildJsonObject {
                    put("type", "boolean")
                    put("description", "Loop the animation.")
                })
            })
            put("required", buildJsonArray {
                add("variable")
                add("min")
                add("max")
            })
        })
        put("colors", stringArraySchema("Optional chart colors such as #FF8800."))
        put("xMin", numberSchema("X axis minimum."))
        put("xMax", numberSchema("X axis maximum."))
        put("yMin", numberSchema("Y axis minimum."))
        put("yMax", numberSchema("Y axis maximum."))
        put("xLabel", stringSchema("X axis title."))
        put("yLabel", stringSchema("Y axis title."))
        put("xUnit", stringSchema("X axis unit."))
        put("yUnit", stringSchema("Y axis unit."))
        put("y2Label", stringSchema("Right Y axis title for dual-axis charts."))
        put("y2Unit", stringSchema("Right Y axis unit."))
        put("zLabel", stringSchema("Z axis title."))
        put("zUnit", stringSchema("Z axis unit."))
        put("url", stringSchema("Image/file URL for image/file blocks."))
        put("caption", stringSchema("Caption shown under the block."))
        put("details", stringSchema("Expandable detail text for details blocks."))
        put("status", stringSchema("Status text for tool_status blocks."))
        put("statusLabel", stringSchema("Progress status label."))
        put("unit", stringSchema("Unit for progress/data values."))
        put("progress", numberSchema("Progress value (0-100 or 0-1) for progress charts."))
        put("completed", numberSchema("Completed amount for progress charts."))
        put("total", numberSchema("Total amount for progress charts."))
        put("remaining", numberSchema("Remaining amount for progress charts."))
        put("svg", stringSchema("Inline SVG markup for svg blocks (whitelisted tags only, no scripts or external links)."))
    })
    put("required", buildJsonArray { add("type") })
}

private const val MAX_SUMMARY_CHARS = 160

private fun buildRichMediaEnvelope(payload: String): JsonObject {
    if (payload.length > Rm4RichProtocol.MAX_BYTES) {
        return errorEnvelope("Rich media payload exceeds ${Rm4RichProtocol.MAX_BYTES / 1024}KB")
    }
    val (document, reason) = Rm4NativeRichMedia.decodeToolPayloadDetailed(payload)
    if (document == null) return errorEnvelope(reason)
    val summary = document.title.ifBlank {
        document.blocks.firstOrNull { it.title.isNotBlank() || it.text.isNotBlank() }
            ?.let { it.title.ifBlank { it.text } }
            .orEmpty()
    }.trim().take(MAX_SUMMARY_CHARS)
    return buildJsonObject {
        put("ok", true)
        put("document", JsonInstant.encodeToJsonElement(document))
        if (summary.isNotBlank()) put("summary", summary)
    }
}

private fun errorEnvelope(message: String): JsonObject = buildJsonObject {
    put("ok", false)
    put("error", message)
}

/** 供 UI 与测试复用：从工具输出文本判定是否为成功且可渲染的富媒体信封。 */
internal fun parseRichMediaOutputDocuments(outputText: String): List<me.rerere.rikkahub.data.ai.rm4.Rm4RichDocument> {
    val document = Rm4NativeRichMedia.parseToolEnvelopeDocument(outputText) ?: return emptyList()
    return listOf(document)
}

/** 供 UI 与测试复用：输出文本是否为成功且可渲染的富媒体信封。 */
internal fun isSuccessfulRichMediaOutput(outputText: String): Boolean =
    parseRichMediaOutputDocuments(outputText).isNotEmpty()
