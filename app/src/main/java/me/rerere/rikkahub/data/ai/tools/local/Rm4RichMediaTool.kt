package me.rerere.rikkahub.data.ai.tools.local

import kotlinx.serialization.json.JsonObject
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
                put("title", buildJsonObject {
                    put("type", "string")
                    put("description", "Optional document title shown above the components.")
                })
                put("blocks", buildJsonObject {
                    put("type", "array")
                    put("description", "One or more rich-media blocks; each block has a `type` plus the type-specific fields listed in the tool description.")
                    put("items", buildJsonObject {
                        put("type", "object")
                        put("properties", buildJsonObject {
                            put("type", buildJsonObject {
                                put("type", "string")
                                put("description", "Block type, e.g. math, chart, function_plot, science_calc, science_plot, circuit, waveform, stages, flow, mindmap, data_card, table, quiz, comparison, timeline, details, svg.")
                            })
                        })
                    })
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

private const val MAX_SUMMARY_CHARS = 160

private fun buildRichMediaEnvelope(payload: String): JsonObject {
    if (payload.length > Rm4RichProtocol.MAX_BYTES) {
        return errorEnvelope("Rich media payload exceeds ${Rm4RichProtocol.MAX_BYTES / 1024}KB")
    }
    val document = Rm4NativeRichMedia.decodeToolPayload(payload)
        ?: return errorEnvelope("Invalid or unsupported rich media document; check block types and fields.")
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
