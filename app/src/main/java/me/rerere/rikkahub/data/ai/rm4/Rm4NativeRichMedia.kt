package me.rerere.rikkahub.data.ai.rm4

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement

/**
 * RikkaM 原生富媒体本地管线（不依赖模型供应商或 Function Calling）。
 *
 * 职责：
 * 1. 识别标准 ```rm4-ui 以及弱模型常见的 ```json / 单组件 JSON / 裸对象 / Mermaid / 表格 / 数据卡片 / 展示公式；
 * 2. 对协议做安全容错（尾逗号、缺 version、单个组件、未知顶层包裹、流式未闭合）并复用 [Rm4RichProtocol.validate]；
 * 3. 将 science_calc 中合法的表达式交给本地安全求值器补全 outputs，支持无工具文本模型直接生成可交互结果；
 * 4. 任何解析失败都回退为可读 Markdown，绝不向用户暴露内部 JSON 或调试日志。
 */
data class Rm4NativePrepared(
    val result: Rm4RichParseResult,
    val pending: Boolean = false,
)

object Rm4NativeRichMedia {
    const val FENCE_INFO = Rm4RichProtocol.FENCE_INFO

    private val lenientJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private val specialLanguages = setOf(
        "rm4-ui", "rm4-json", "rm4-rich", "rm4-chart", "rm4-table", "rm4-flow", "rm4-mindmap",
        "rm4-plot", "rm4-calc", "rm4-card", "rm4-simulator", "rm4-sim", "rm4-math", "mermaid",
    )
    private val typedLanguages = mapOf(
        "rm4-chart" to "chart",
        "rm4-table" to "table",
        "rm4-flow" to "flow",
        "rm4-mindmap" to "mindmap",
        "rm4-plot" to "science_plot",
        "rm4-calc" to "science_calc",
        "rm4-card" to "data_card",
        "rm4-simulator" to "simulator",
        "rm4-sim" to "simulator",
    )

    // 4.2.2 轻量协议别名：短名归一化为旧全名协议；旧全名行为保持不变。
    // 类型别名在嵌套 blocks/items 中递归生效。
    private val typeAliases = mapOf(
        "calc" to "science_calc",
        "plot" to "science_plot",
        "func" to "function_plot",
        "sim" to "simulator",
        "wave" to "waveform",
    )
    // 字段别名：若全名字段已存在且非空，全名优先，别名不覆盖。
    private val fieldAliases = mapOf(
        "expr" to "expression",
        "params" to "parameters",
        "vars" to "variables",
        "outs" to "outputs",
        "lbl" to "label",
    )

    // 热路径静态正则：逐行/逐组件重复编译正则在密集富媒体消息上会产生大量短命对象。
    private val tableRowHint = Regex("(?m)^\\s*\\|?.+\\|\\s*$")
    private val tableDelimiter = Regex("(?m)^\\s*\\|?\\s*:?-{3,}:?\\s*(\\|\\s*:?-{3,}:?\\s*)+\\|?\\s*$")
    private val tableHeaderSeparator = Regex("^\\s*\\|?\\s*:?-{3,}:?\\s*(\\|\\s*:?-{3,}:?\\s*)+\\|?\\s*$")
    private val itemPair = Regex("\"(?:title|label|name)\"\\s*:\\s*\"([^\"]{1,80})\"[^}]{0,300}?\"(?:text|value)\"\\s*:\\s*\"([^\"]{1,160})\"")
    private val fenceOpen = Regex("^(```+|~~~+)([^`\\s]*).*$")
    private val blocksArray = Regex("\"blocks\"\\s*:\\s*\\[")
    private val typeField = Regex("\"type\"\\s*:\\s*\"([A-Za-z0-9_\\-]+)\"")
    private val labelFind = Regex("\\\\label\\{([A-Za-z0-9_\\-]{1,64})\\}")
    private val labelStrip = Regex("\\\\label\\{[^}]*\\}")
    private val trailingComma = Regex(",(?=\\s*[}\\]])")
    private val dataUnit = Regex("[%％¥￥$€£]|(?:km|cm|mm|kg|mg|ms|Hz|kHz|MHz|V|mV|A|mA|W|kW|Ω|kΩ|°C|℃|mol|Pa|kPa|MPa|L|mL)m?\\b")
    private val simpleIdentifier = Regex("[A-Za-z_][A-Za-z0-9_]{0,31}")
    private val fracCommand = Regex("\\\\[dt]?frac\\{([^{}]+)\\}\\{([^{}]+)\\}")
    private val sqrtCommand = Regex("\\\\sqrt\\{([^{}]+)\\}")
    private val whitespaceRun = Regex("\\s+")
    private val flowArrow = Regex("(?:-->|==>|-\\.->|---)")
    private val flowToken = Regex("^([A-Za-z0-9_\\-]+)\\s*(?:\\(\\(([^)]*)\\)\\)|\\(([^)]*)\\)|\\[([^\\]]*)\\]|\\{([^}]*)\\})?$")
    private val flowEdgeLabel = Regex("\\|([^|]{1,32})\\|")
    private val flowLeadingEdgeLabel = Regex("^\\|[^|]*\\|\\s*")
    private val flowRoundNode = Regex("^[A-Za-z0-9_\\-]*\\(\\((.+?)\\)\\)$")
    private val flowRoundParen = Regex("^[A-Za-z0-9_\\-]*\\((.+?)\\)$")
    private val flowSquare = Regex("^[A-Za-z0-9_\\-]*\\[(.+?)\\]$")
    private val flowBrace = Regex("^[A-Za-z0-9_\\-]*\\{(.+?)\\}$")
    private val keyValueBullet = Regex("^\\s*[-*]\\s+(?:\\*\\*)?([^：:\\n]{1,24}?)(?:\\*\\*)?\\s*[：:]\\s*(.+)$")

    fun prepare(markdown: String, streaming: Boolean = false): Rm4NativePrepared {
        if (markdown.isBlank()) {
            return Rm4NativePrepared(Rm4RichParseResult(listOf(Rm4RichSegment.Markdown(markdown))))
        }
        val segments = mutableListOf<Rm4RichSegment>()
        val errors = mutableListOf<String>()
        val text = StringBuilder()
        var pending = false

        fun flushText() {
            if (text.isEmpty()) return
            val raw = text.toString()
            text.clear()
            segments += enhanceMarkdown(raw)
        }

        val lines = markdown.split("\n")
        var otherFenceChar: Char? = null
        var otherFenceLen = 0
        var specialFenceChar = '\u0000'
        var specialFenceLen = 0
        var specialLang = ""
        val specialRaw = StringBuilder()
        val specialContent = StringBuilder()
        var inSpecial = false

        fun finishSpecial(closed: Boolean) {
            if (!closed && streaming && specialLang.startsWith("rm4-")) {
                pending = true
                return
            }
            val raw = specialRaw.toString()
            val payload = specialContent.toString().trim().trim('\n')
            when (specialLang) {
                "mermaid" -> {
                    val block = parseMermaid(payload)
                    if (block != null) {
                        flushText()
                        segments += Rm4RichSegment.Component(Rm4RichDocument(blocks = listOf(block)))
                    } else if (closed || !streaming) {
                        text.append(raw)
                    } else {
                        pending = true
                    }
                }
                "rm4-math" -> {
                    val doc = Rm4RichDocument(blocks = listOf(mathBlock(payload)))
                    if (Rm4RichProtocol.validate(doc) == null) {
                        flushText()
                        segments += Rm4RichSegment.Component(doc)
                    } else {
                        val fallback = readableFallback(payload).ifBlank { "交互内容暂不可用。" }
                        flushText()
                        segments += Rm4RichSegment.Markdown(fallback + if (raw.endsWith('\n')) "\n" else "")
                    }
                }
                else -> {
                    val doc = decodeFenceDocument(specialLang, payload)
                    if (doc != null) {
                        flushText()
                        segments += Rm4RichSegment.Component(doc)
                    } else if (specialLang == "json") {
                        // 普通 JSON 代码示例原样保留；不按富媒体错误处理。
                        text.append(raw)
                    } else {
                        val fallback = readableFallback(payload).ifBlank { "交互内容暂不可用。" }
                        flushText()
                        segments += Rm4RichSegment.Markdown(fallback + if (raw.endsWith('\n')) "\n" else "")
                        if (specialLang in setOf("rm4-ui", "rm4-json", "rm4-rich")) {
                            errors += "原生富媒体回退为文本"
                        }
                    }
                }
            }
        }

        for ((index, line) in lines.withIndex()) {
            val newlineSuffix = if (index == lines.lastIndex) "" else "\n"
            val trimmed = line.trim()
            if (inSpecial) {
                specialRaw.append(line).append(newlineSuffix)
                val closing = trimmed.length >= specialFenceLen &&
                    trimmed.startsWith(specialFenceChar.toString().repeat(specialFenceLen)) &&
                    trimmed.all { it == specialFenceChar }
                if (closing) {
                    inSpecial = false
                    finishSpecial(closed = true)
                } else {
                    specialContent.append(line).append('\n')
                }
                continue
            }
            if (otherFenceChar != null) {
                text.append(line).append(newlineSuffix)
                val closing = trimmed.length >= otherFenceLen &&
                    trimmed.startsWith(otherFenceChar.toString().repeat(otherFenceLen)) &&
                    trimmed.all { it == otherFenceChar }
                if (closing) {
                    otherFenceChar = null
                    otherFenceLen = 0
                }
                continue
            }
            val fence = parseFenceOpen(line)
            if (fence != null) {
                val (marker, lang) = fence
                val treatAsSpecial = lang in specialLanguages || (lang == "json" && looksLikeRichJson(collectJsonFence(lines, index, marker)))
                if (treatAsSpecial) {
                    flushText()
                    inSpecial = true
                    specialFenceChar = marker.first()
                    specialFenceLen = marker.length
                    specialLang = lang
                    specialRaw.clear()
                    specialContent.clear()
                    specialRaw.append(line).append(newlineSuffix)
                } else {
                    otherFenceChar = marker.first()
                    otherFenceLen = marker.length
                    text.append(line).append(newlineSuffix)
                }
            } else {
                text.append(line).append(newlineSuffix)
            }
        }
        if (inSpecial) {
            // 流式阶段不显示半截 JSON；最终消息若内容完整则允许修复后渲染。
            finishSpecial(closed = false)
        }
        flushText()
        val merged = mergeMarkdownSegments(segments)
        val finalSegments = merged.ifEmpty { listOf(Rm4RichSegment.Markdown("")) }
        return Rm4NativePrepared(Rm4RichParseResult(finalSegments, errors), pending)
    }

    /**
     * 兼容旧调用：只判断该消息是否应作为单个富媒体文档渲染（用于聊天气泡不再按空行拆段）。
     */
    fun shouldRenderAsSingleDocument(markdown: String): Boolean {
        if (markdown.contains("```$FENCE_INFO") || markdown.contains("~~~$FENCE_INFO")) return true
        if (markdown.contains("```mermaid") || markdown.contains("~~~mermaid")) return true
        if (markdown.contains("```rm4-") || markdown.contains("~~~rm4-")) return true
        if (markdown.contains("$$")) return true
        // GFM 表格不能被气泡分段拆散，否则表头与数据行会落入不同文本块。
        if (tableRowHint.containsMatchIn(markdown) && tableDelimiter.containsMatchIn(markdown)) return true
        return false
    }

    /** 对已解析文档应用与原生管线相同的本地补全（用于独立 Rm4DocumentView 直接渲染旧文档）。 */
    fun normalize(document: Rm4RichDocument): Rm4RichDocument = normalizeDocument(document)

    /**
     * 把工具调用入参里的 JSON 载荷解码为已归一化并通过校验的富媒体文档；
     * 失败（非法 JSON、未知结构、未通过协议校验）返回 null。供 rich_media 工具与 UI 判定复用。
     */
    fun decodeToolPayload(payload: String): Rm4RichDocument? {
        val cleaned = extractJsonPayload(payload) ?: return null
        if (cleaned.length > Rm4RichProtocol.MAX_BYTES || exceedsUtf8Bytes(cleaned, Rm4RichProtocol.MAX_BYTES)) return null
        if (!boundedJsonDepth(cleaned)) return null
        val element = runCatching { lenientJson.parseToJsonElement(cleaned) }.getOrNull() ?: return null
        return decodeToolElement(element)
    }

    /**
     * 解析工具执行结果信封：优先取 `document` 字段，否则按顶层文档解码。
     * 与 [decodeToolPayload] 共用同一套别名归一化、本地补全与协议校验。
     */
    fun parseToolEnvelopeDocument(text: String): Rm4RichDocument? {
        val cleaned = extractJsonPayload(text) ?: return decodeToolPayload(text)
        if (cleaned.length > Rm4RichProtocol.MAX_BYTES || exceedsUtf8Bytes(cleaned, Rm4RichProtocol.MAX_BYTES)) return null
        if (!boundedJsonDepth(cleaned)) return null
        val element = runCatching { lenientJson.parseToJsonElement(cleaned) }.getOrNull() ?: return null
        val envelope = element as? JsonObject
        // 显式声明失败的信封（ok:false）不能被顶层结构误判成可渲染文档；即使附带了 document 字段也拒绝。
        if (envelope?.get("ok")?.let { it as? JsonPrimitive }?.booleanOrNull == false) return null
        val documentElement = envelope?.get("document") ?: element
        return decodeToolElement(documentElement)
    }

    private fun decodeToolElement(element: JsonElement): Rm4RichDocument? {
        val aliased = normalizeAliasElement(element) ?: return null
        val normalizedElement = normalizeRichElement(aliased, "") ?: return null
        val document = try {
            lenientJson.decodeFromJsonElement<Rm4RichDocument>(normalizedElement)
        } catch (_: Exception) {
            return null
        }
        val normalized = normalizeDocument(document)
        if (Rm4RichProtocol.validate(normalized) == null) return normalized
        // 与围栏路径一致：单块非法时抢救其余合法组件，不整单拒绝。
        return Rm4RichProtocol.salvage(normalized)
    }

    /**
     * 工具路径专用：解码失败时给出具体原因（含未知组件类型），供模型一次修正，
     * 而不是只回一句泛化错误让它盲目重试。成功返回文档与空原因。
     */
    fun decodeToolPayloadDetailed(payload: String): Pair<Rm4RichDocument?, String> {
        val document = decodeToolPayload(payload)
        if (document != null) {
            val unknown = document.blocks
                .map { it.normalizedType }
                .filter { it.isNotBlank() && !Rm4RichProtocol.isKnownType(it) }
                .distinct()
            if (unknown.isNotEmpty()) {
                return null to "Unsupported rich media block type(s): ${unknown.joinToString()}. " +
                    "Use a supported type such as math, chart, table, science_calc, science_plot, flow or data_card."
            }
            return document to ""
        }
        // 尽量给出协议校验的具体原因；拿不到时回退泛化说明。
        val cleaned = extractJsonPayload(payload)
        val reason = cleaned?.let { text ->
            runCatching {
                val element = lenientJson.parseToJsonElement(text)
                val aliased = normalizeAliasElement(element)
                val normalizedElement = aliased?.let { normalizeRichElement(it, "") }
                val doc = normalizedElement?.let {
                    runCatching { lenientJson.decodeFromJsonElement<Rm4RichDocument>(it) }.getOrNull()
                }
                doc?.let { Rm4RichProtocol.validate(normalizeDocument(it)) }
            }.getOrNull()
        }
        return null to (reason?.let { "Invalid rich media document: $it" }
            ?: "Invalid or unsupported rich media document; check block types and fields.")
    }

    /** 把无法解析的富媒体载荷转成可读文本；JSON 内部字段和日志永不直接展示。 */
    fun readableFallback(payload: String, reason: String = ""): String {
        val texts = mutableListOf<String>()
        val title = extractJsonText(payload, "title")
        val body = extractJsonText(payload, "text")
        val caption = extractJsonText(payload, "caption")
        val summary = listOf(title, body, caption).filter { it.isNotBlank() }.distinct()
        texts += summary
        // 表格/卡片类载荷尽量提取为普通文字，不展示 key/value JSON。
        val itemMatches = itemPair
            .findAll(payload)
            .take(12)
            .map { "${it.groupValues[1]}：${it.groupValues[2]}" }
            .toList()
        if (texts.isEmpty() && itemMatches.isNotEmpty()) texts += itemMatches
        if (texts.isNotEmpty()) return texts.joinToString("\n")
        if (reason.isNotBlank()) return "（交互内容暂不可用：$reason）"
        return ""
    }

    fun safeFallbackMarkdown(raw: String): String {
        val payload = raw.substringAfter("```$FENCE_INFO", "").substringAfter('\n', raw).substringBeforeLast("```").trim()
        val readable = readableFallback(payload)
        return readable.ifBlank { "交互内容暂不可用。" }
    }

    // ---------------------------------------------------------------------
    // 围栏与文本增强
    // ---------------------------------------------------------------------

    private fun parseFenceOpen(line: String): Pair<String, String>? {
        val trimmed = line.trimStart()
        if (!trimmed.startsWith('`') && !trimmed.startsWith('~')) return null
        val match = fenceOpen.find(trimmed) ?: return null
        val marker = match.groupValues[1]
        val lang = match.groupValues[2].trim().lowercase()
        return marker to lang
    }

    private fun collectJsonFence(lines: List<String>, start: Int, marker: String): String = buildString {
        var i = start + 1
        while (i < lines.size) {
            val t = lines[i].trim()
            if (t.length >= marker.length && t.all { it == marker.first() }) break
            if (length + lines[i].length > Rm4RichProtocol.MAX_BYTES) return ""
            append(lines[i]).append('\n')
            i++
        }
    }

    private fun looksLikeRichJson(payload: String): Boolean {
        val trimmed = payload.trim()
        if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) return false
        if (trimmed.contains("\"blocks\"")) return blocksArray.containsMatchIn(trimmed)
        val type = typeField.find(trimmed)?.groupValues?.getOrNull(1)
        return type != null && isKnownOrAliasType(type)
    }

    private fun decodeFenceDocument(lang: String, payload: String): Rm4RichDocument? {
        return when {
            lang in setOf("rm4-ui", "rm4-json", "rm4-rich") -> decodeRichJson(payload, "")
            lang == "json" -> decodeRichJson(payload, "")?.takeIf { doc ->
                doc.blocks.isNotEmpty() && doc.blocks.all { isKnownOrAliasType(it.normalizedType) }
            }
            lang == "rm4-math" -> Rm4RichDocument(blocks = listOf(mathBlock(payload)))
            lang == "rm4-calc" && !payload.trimStart().startsWith("{") -> {
                val block = plainCalcBlock(payload) ?: return null
                Rm4RichDocument(blocks = listOf(block)).takeIf { Rm4RichProtocol.validate(it) == null }
            }
            lang == "rm4-table" && !payload.trimStart().startsWith("[") && !payload.trimStart().startsWith("{") -> {
                parseDelimitedTable(payload)
            }
            lang in typedLanguages -> {
                decodeRichJson(payload, typedLanguages.getValue(lang))
            }
            lang == "mermaid" -> parseMermaid(payload)?.let { Rm4RichDocument(blocks = listOf(it)) }
            else -> decodeRichJson(payload, "")
        }
    }

    private fun enhanceMarkdown(raw: String): List<Rm4RichSegment> {
        val out = mutableListOf<Rm4RichSegment>()
        val buffer = StringBuilder()
        val lines = raw.split("\n")

        fun flushBuffer() {
            if (buffer.isEmpty()) return
            val value = buffer.toString()
            buffer.clear()
            if (value.isBlank()) return
            out += Rm4RichSegment.Markdown(value)
        }
        var inCodeFence = false
        var codeFenceChar = '\u0000'
        var codeFenceLen = 0

        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val newline = if (i == lines.lastIndex) "" else "\n"
            val trimmed = line.trim()
            if (inCodeFence) {
                buffer.append(line).append(newline)
                if (trimmed.length >= codeFenceLen &&
                    trimmed.startsWith(codeFenceChar.toString().repeat(codeFenceLen)) &&
                    trimmed.all { it == codeFenceChar }
                ) {
                    inCodeFence = false
                }
                i++
                continue
            }
            if (trimmed.startsWith("{") && trimmed.endsWith("}") &&
                (trimmed.contains("\"blocks\"") || trimmed.contains("\"version\"") && trimmed.contains("\"type\""))
            ) {
                // Bare JSON is user-visible data unless its shape identifies an RM document.
                val doc = decodeRichJson(trimmed, "")
                if (doc != null && doc.blocks.isNotEmpty() && doc.blocks.all { isKnownOrAliasType(it.normalizedType) }) {
                    flushBuffer()
                    out += Rm4RichSegment.Component(doc)
                    i++
                    continue
                }
            }
            val fence = parseFenceOpen(line)
            if (fence != null) {
                inCodeFence = true
                codeFenceChar = fence.first.first()
                codeFenceLen = fence.first.length
                buffer.append(line).append(newline)
                i++
                continue
            }
            // 展示公式：$$ ... $$ / 多行块；未闭合时保留原文等待流式补齐。
            if (trimmed.startsWith("$$")) {
                val singleLine = if (trimmed.length > 4 && trimmed.endsWith("$$") && trimmed.indexOf("$$", 2) == trimmed.length - 2) {
                    trimmed.substring(2, trimmed.length - 2).trim()
                } else if (trimmed == "$$" || trimmed.startsWith("$$")) {
                    null
                } else null
                if (singleLine != null) {
                    val doc = Rm4RichDocument(blocks = listOf(mathBlock(singleLine)))
                    if (Rm4RichProtocol.validate(doc) == null) {
                        flushBuffer()
                        out += Rm4RichSegment.Component(doc)
                        i++
                        continue
                    }
                }
                val afterOpen = trimmed.removePrefix("$$").trim()
                val content = StringBuilder()
                var j = i + 1
                var closingFound = false
                while (j < lines.size && content.length <= Rm4RichProtocol.MAX_STRING) {
                    val candidate = lines[j].trim()
                    if (candidate.startsWith("```") || candidate.startsWith("~~~") ||
                        candidate.startsWith("$$") && candidate != "$$"
                    ) break
                    if (candidate.endsWith("$$") && !candidate.startsWith("```")) {
                        val before = candidate.removeSuffix("$$")
                        if (before.isNotBlank()) content.append(before).append('\n')
                        closingFound = true
                        break
                    }
                    content.append(lines[j]).append('\n')
                    j++
                }
                if (closingFound) {
                    if (afterOpen.isNotBlank()) content.insert(0, "$afterOpen\n")
                    val latex = content.toString().trim()
                    if (latex.isNotBlank()) {
                        val doc = Rm4RichDocument(blocks = listOf(mathBlock(latex)))
                        if (Rm4RichProtocol.validate(doc) == null) {
                            flushBuffer()
                            out += Rm4RichSegment.Component(doc)
                            i = j + 1
                            continue
                        }
                    }
                }
            }
            // GFM 表格（不进入代码围栏，数学单元格里的竖线不误切）。
            if (i + 1 < lines.size && isTableHeaderSeparator(lines[i + 1]) && line.contains('|')) {
                val header = splitTableRow(line)
                if (header.isNotEmpty()) {
                    val rows = mutableListOf<List<String>>()
                    var j = i + 2
                    while (j < lines.size && rows.size <= Rm4RichProtocol.MAX_BLOCKS) {
                        val rowLine = lines[j]
                        if (rowLine.isBlank() || !rowLine.contains('|')) break
                        val cells = splitTableRow(rowLine)
                        if (cells.isEmpty()) break
                        rows += cells
                        j++
                    }
                    val cols = maxOf(header.size, rows.maxOfOrNull { it.size } ?: 0)
                    // Reject ragged oversized input before allocating a rectangular copy.
                    if (rows.size > Rm4RichProtocol.MAX_BLOCKS || cols > Rm4RichProtocol.MAX_BLOCKS) {
                        buffer.append(line).append(newline)
                        i++
                        continue
                    }
                    val normalizedRows = rows.map { row ->
                        List(cols) { idx -> row.getOrNull(idx)?.trim().orEmpty() }
                    }
                    val table = Rm4RichBlock(
                        type = "table",
                        columns = List(cols) { idx -> header.getOrNull(idx)?.trim().orEmpty() },
                        rows = normalizedRows,
                    )
                    val doc = Rm4RichDocument(blocks = listOf(table))
                    if (Rm4RichProtocol.validate(doc) == null) {
                        flushBuffer()
                        out += Rm4RichSegment.Component(doc)
                        i = j
                        continue
                    }
                }
            }
            // 连续键值列表 -> 数据卡片，不打断普通段落。
            if (isKeyValueBullet(line)) {
                val items = mutableListOf<Rm4RichBlock>()
                var j = i
                while (j < lines.size && items.size <= 16 && isKeyValueBullet(lines[j])) {
                    val (label, value) = parseKeyValueBullet(lines[j]) ?: break
                    items += Rm4RichBlock(type = "item", title = label, text = value)
                    j++
                }
                if (items.size in 2..16 && shouldBecomeDataCard(items)) {
                    val card = Rm4RichBlock(type = "data_card", items = items)
                    val doc = Rm4RichDocument(blocks = listOf(card))
                    if (Rm4RichProtocol.validate(doc) == null) {
                        flushBuffer()
                        out += Rm4RichSegment.Component(doc)
                        i = j
                        continue
                    }
                }
            }
            buffer.append(line).append(newline)
            i++
        }
        flushBuffer()
        if (out.isEmpty() && raw.isNotBlank()) out += Rm4RichSegment.Markdown(raw)
        return out
    }

    private fun mergeMarkdownSegments(segments: List<Rm4RichSegment>): List<Rm4RichSegment> {
        val merged = mutableListOf<Rm4RichSegment>()
        for (segment in segments) {
            val last = merged.lastOrNull()
            if (segment is Rm4RichSegment.Markdown && last is Rm4RichSegment.Markdown) {
                merged[merged.lastIndex] = Rm4RichSegment.Markdown(last.text + segment.text)
            } else {
                merged += segment
            }
        }
        return merged
    }

    private fun mathBlock(payload: String): Rm4RichBlock {
        var text = payload.trim().removePrefix("$$").removeSuffix("$$").trim()
        val label = labelFind.find(text)?.groupValues?.getOrNull(1).orEmpty()
        text = text.replace(labelStrip, "").trim()
        return Rm4RichBlock(type = "math", id = label, text = text)
    }

    // ---------------------------------------------------------------------
    // 表格 / 数据卡片辅助
    // ---------------------------------------------------------------------

    private fun isTableHeaderSeparator(line: String): Boolean =
        tableHeaderSeparator.matches(line)

    private fun splitTableRow(line: String): List<String> {
        val raw = line.trim()
        val body = raw.removePrefix("|").removeSuffix("|")
        val cells = mutableListOf<String>()
        val current = StringBuilder()
        var inInlineMath = false
        var codeTicks = 0 // 0 = 不在代码段内；>0 = 开启代码段的反引号个数
        var i = 0
        while (i < body.length) {
            val ch = body[i]
            when {
                ch == '\\' && i + 1 < body.length -> {
                    val next = body[i + 1]
                    // 公式/代码段内的 \| 是 LaTeX 范数或字面内容，保留反斜杠；
                    // 普通文本里的 \| 是 GFM 转义分隔符，还原为 |，否则单元格会多出反斜杠。
                    if (next == '|' && !inInlineMath && codeTicks == 0) {
                        current.append('|')
                    } else {
                        current.append(ch).append(next)
                    }
                    i += 2
                }
                ch == '`' -> {
                    var run = 0
                    while (i + run < body.length && body[i + run] == '`') run++
                    repeat(run) { current.append('`') }
                    // 代码段内的 | 是字面内容（如 `a|b`），不能当列分隔符切开导致整行错列。
                    codeTicks = when {
                        codeTicks == 0 -> run
                        run == codeTicks -> 0
                        else -> codeTicks
                    }
                    i += run
                }
                ch == '$' && codeTicks == 0 -> {
                    inInlineMath = !inInlineMath
                    current.append(ch)
                    i++
                }
                ch == '|' && !inInlineMath && codeTicks == 0 -> {
                    cells += current.toString().trim()
                    current.clear()
                    i++
                }
                else -> {
                    current.append(ch)
                    i++
                }
            }
        }
        cells += current.toString().trim()
        return cells
    }

    private fun parseDelimitedTable(payload: String): Rm4RichDocument? {
        if (payload.length > Rm4RichProtocol.MAX_BYTES) return null
        val delimiter = if (payload.lines().any { it.contains('\t') }) '\t' else ','
        val rows = payload.lines().map { it.trim() }.filter { it.isNotEmpty() }.map { line ->
            splitDelimitedRow(line, delimiter)
        }
        if (rows.size !in 2..(Rm4RichProtocol.MAX_BLOCKS + 1)) return null
        val cols = rows.maxOf { it.size }
        if (cols !in 2..Rm4RichProtocol.MAX_BLOCKS) return null
        val header = List(cols) { rows.first().getOrNull(it).orEmpty() }
        val body = rows.drop(1).map { row -> List(cols) { row.getOrNull(it).orEmpty() } }
        val doc = Rm4RichDocument(blocks = listOf(Rm4RichBlock(type = "table", columns = header, rows = body)))
        return doc.takeIf { Rm4RichProtocol.validate(it) == null }
    }

    /**
     * CSV/TSV 行切分：引号包裹的字段内分隔符是字面内容（如 "a,b"），"" 是转义引号。
     * 此前按分隔符裸切会把带逗号的单元格拆成两列并错位整行。
     */
    private fun splitDelimitedRow(line: String, delimiter: Char): List<String> {
        val cells = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                inQuotes && ch == '"' && i + 1 < line.length && line[i + 1] == '"' -> {
                    current.append('"')
                    i += 2
                }
                ch == '"' && (inQuotes || current.isBlank()) -> {
                    // 字段首尾的包裹引号不进入内容；字段中间的引号按字面保留（见 else 分支）。
                    if (!inQuotes) current.clear()
                    inQuotes = !inQuotes
                    i++
                }
                ch == delimiter && !inQuotes -> {
                    cells += current.toString().trim()
                    current.clear()
                    i++
                }
                else -> {
                    current.append(ch)
                    i++
                }
            }
        }
        cells += current.toString().trim()
        return cells
    }

    private fun isKeyValueBullet(line: String): Boolean = keyValueBullet.matches(line)

    private fun parseKeyValueBullet(line: String): Pair<String, String>? {
        val match = keyValueBullet.find(line) ?: return null
        val label = match.groupValues[1].trim()
        val value = match.groupValues[2].trim()
        if (label.isBlank() || value.isBlank() || value.endsWith("：") || value.endsWith(":")) return null
        return label to value
    }

    private fun shouldBecomeDataCard(items: List<Rm4RichBlock>): Boolean {
        if (items.size !in 2..16) return false
        if (items.any { it.title.length > 24 || it.text.length > 160 }) return false
        val dataSignals = items.count { it.text.any { ch -> ch.isDigit() } || dataUnit.containsMatchIn(it.text) }
        if (dataSignals >= maxOf(1, (items.size + 1) / 2)) return true
        // 少量纯文字键值（如状态：正常 / 风险：低）也作为紧凑数据卡展示，但避免把完整句子拆散。
        return items.size >= 3 && items.all { it.text.length <= 18 && !it.text.contains('。') }
    }

    // ---------------------------------------------------------------------
    // Mermaid 流程图 / 思维导图
    // ---------------------------------------------------------------------

    private fun parseMermaid(payload: String): Rm4RichBlock? {
        val lines = payload.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return null
        val first = lines.first().lowercase()
        return when {
            first.startsWith("mindmap") -> parseMindmap(payload)
            first.startsWith("flowchart") || first.startsWith("graph") -> parseFlowchart(payload)
            else -> null
        }
    }

    private fun parseFlowchart(payload: String): Rm4RichBlock? {
        val lines = payload.lines().map { it.trim() }.filter { it.isNotEmpty() }.drop(1)
        val labels = linkedMapOf<String, String>()
        // 边必须完整保留：此前只按节点出现顺序压成线性步骤、且每个目标节点只留最后一条
        // 入边标签，分支（一个节点多条出边）与汇合（多条入边）在渲染时全部丢失。
        data class FlowEdge(val from: String, val to: String, val label: String)
        val edges = mutableListOf<FlowEdge>()
        val arrows = flowArrow
        fun cleanLabel(raw: String): Pair<String, String>? {
            val t = raw.trim().trimEnd(';').trim()
            if (t.isEmpty()) return null
            val m = flowToken.find(t)
            if (m != null) {
                val id = m.groupValues[1]
                val label = listOf(2, 3, 4, 5).map { m.groupValues[it] }.firstOrNull { it.isNotBlank() } ?: id
                return id to label.trim('"', '\'')
            }
            // 裸文本节点允许作为步骤标题，用文本本身作 id。
            return t.trim('"', '\'') to t.trim('"', '\'')
        }
        fun register(node: Pair<String, String>) {
            val existing = labels[node.first]
            // 先以裸 id 出现、后带标签定义时（A --> B 后写 B[标签]），后定义的标签生效；
            // 已有真实标签不被后续裸引用覆盖。
            if (existing == null || (existing == node.first && node.second != node.first)) {
                labels[node.first] = node.second
            }
        }
        for (line in lines) {
            if (line.startsWith("subgraph") || line == "end" || line.startsWith("classDef") || line.startsWith("style") || line.startsWith("click") || line.startsWith("direction")) continue
            val parts = arrows.split(line).map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.size < 2) {
                cleanLabel(line)?.let(::register)
                continue
            }
            for (index in 0 until parts.size - 1) {
                val leftRaw = parts[index]
                val rightRaw = parts[index + 1]
                val left = cleanLabel(leftRaw.substringBefore('|').trim()) ?: continue
                // 处理 `A -->|是| B` 这种标准边标签写法。
                val edgeText = flowEdgeLabel.find(rightRaw)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                val rightToken = rightRaw.replace(flowLeadingEdgeLabel, "").trim()
                val right = cleanLabel(rightToken) ?: continue
                register(left)
                register(right)
                val edge = FlowEdge(left.first, right.first, edgeText)
                if (edge !in edges) edges += edge
                // 边数失控时整块回退原始 Mermaid 文本，避免 O(n^2) 去重与超长说明文本。
                if (edges.size > 200) return null
            }
        }
        if (labels.size < 2) return null
        if (labels.size > 20) return null
        val items = labels.map { (id, label) ->
            val incoming = edges.filter { it.to == id }
            val outgoing = edges.filter { it.from == id }
            val notes = mutableListOf<String>()
            // 汇合/带标签入边：写明来源与条件，线性步骤列表也能还原图结构。
            if (incoming.size > 1 || incoming.any { it.label.isNotBlank() }) {
                notes += "来自：" + incoming.joinToString("；") { edge ->
                    val fromLabel = labels[edge.from] ?: edge.from
                    if (edge.label.isBlank()) fromLabel else "$fromLabel（${edge.label}）"
                }
            }
            // 分支：一个节点多条出边时写明各条件去向，避免被误读为顺序执行。
            if (outgoing.size > 1) {
                notes += "分支：" + outgoing.joinToString("；") { edge ->
                    val toLabel = labels[edge.to] ?: edge.to
                    if (edge.label.isBlank()) toLabel else "${edge.label} → $toLabel"
                }
            }
            Rm4RichBlock(type = "step", title = label, text = notes.joinToString("\n"))
        }
        return Rm4RichBlock(type = "flow", items = items).takeIf {
            Rm4RichProtocol.validate(Rm4RichDocument(blocks = listOf(it))) == null
        }
    }

    private data class MindNode(val text: String, val children: MutableList<MindNode> = mutableListOf())

    private fun parseMindmap(payload: String): Rm4RichBlock? {
        val lines = payload.lines().filter { it.isNotBlank() }.drop(1)
        if (lines.isEmpty()) return null
        fun indentOf(line: String): Int = line.takeWhile { it == ' ' || it == '\t' }.sumOf { if (it == '\t') 2 else 1 }
        fun cleanMindText(raw: String): String {
            var t = raw.trim()
            val node = flowRoundNode.find(t)
                ?: flowRoundParen.find(t)
                ?: flowSquare.find(t)
                ?: flowBrace.find(t)
            if (node != null) t = node.groupValues[1]
            return t.trim().trim('"', '\'')
        }
        val root = MindNode(cleanMindText(lines.first()))
        val stack = mutableListOf(0 to root)
        for (line in lines.drop(1)) {
            if (line.trim().startsWith("::icon") || line.trim().startsWith("::class")) continue
            val indent = indentOf(line)
            val node = MindNode(cleanMindText(line))
            while (stack.size > 1 && stack.last().first >= indent) stack.removeAt(stack.lastIndex)
            stack.last().second.children += node
            stack += indent to node
        }
        if (root.children.isEmpty()) return null
        // 节点总数护栏（迭代计数）：深层节点折进文本后不计入 validate 的组件数，
        // 无上限时 describe 递归与拼接都会失控；超限整块回退原始 Mermaid 文本。
        var nodeCount = 0
        val pending = mutableListOf(root)
        while (pending.isNotEmpty()) {
            val node = pending.removeAt(pending.lastIndex)
            if (++nodeCount > 200) return null
            pending += node.children
        }
        // 深层节点递归保留：此前只取到第三层（branch>leaf>text），第四层起静默丢弃。
        // 协议渲染只展开 branch/leaf 两级，故 leaf 以下用「父（子、子）」嵌套文本保全层级；
        // 超出组件数/文本上限时 validate 失败，整块回退为原始 Mermaid 文本，不静默截断。
        fun describe(node: MindNode): String =
            if (node.children.isEmpty()) node.text
            else node.text + "（" + node.children.joinToString("、") { describe(it) } + "）"
        val branches = root.children.map { branch ->
            Rm4RichBlock(
                type = "branch",
                title = branch.text,
                items = branch.children.map { leaf ->
                    Rm4RichBlock(
                        type = "leaf",
                        title = leaf.text,
                        text = leaf.children.joinToString(" · ") { describe(it) },
                    )
                },
            )
        }
        return Rm4RichBlock(type = "mindmap", title = root.text, items = branches).takeIf {
            Rm4RichProtocol.validate(Rm4RichDocument(blocks = listOf(it))) == null
        }
    }

    // ---------------------------------------------------------------------
    // 容错 JSON -> 文档 / 本地计算补全
    // ---------------------------------------------------------------------

    // Schema validation runs after recursive decoding. Bound nesting first, including
    // unknown keys and repaired JSON. A valid block level consumes an object and array.
    private fun boundedJsonDepth(source: String): Boolean {
        var depth = 0
        var quoted = false
        var escaped = false
        for (ch in source) {
            if (quoted) {
                when {
                    escaped -> escaped = false
                    ch == '\\' -> escaped = true
                    ch == '"' -> quoted = false
                }
            } else {
                when (ch) {
                    '"' -> quoted = true
                    '{', '[' -> if (++depth > 2 * Rm4RichProtocol.MAX_DEPTH + 8) return false
                    '}', ']' -> if (--depth < 0) return false
                }
            }
        }
        return depth == 0 && !quoted
    }

    private fun decodeRichJson(payload: String, impliedType: String): Rm4RichDocument? {
        if (payload.isBlank()) return null
        val cleaned = extractJsonPayload(payload) ?: return null
        if (cleaned.length > Rm4RichProtocol.MAX_BYTES || exceedsUtf8Bytes(cleaned, Rm4RichProtocol.MAX_BYTES)) return null
        // 大多数合法载荷第一次即可解码：修复分支延迟到确实失败后再构造，避免为每个
        // 图表/计算组件重复执行两次正则替换并产生大量临时字符串。
        val attempts = sequence {
            yield(cleaned)
            val repaired = trailingComma.replace(cleaned, "")
            if (repaired != cleaned) yield(repaired)
            val punctuation = cleaned.replace('“', '"').replace('”', '"').replace("，", ",")
            if (punctuation != cleaned && punctuation != repaired) yield(punctuation)
        }
        for (candidate in attempts) {
            if (!boundedJsonDepth(candidate)) continue
            val element = try {
                lenientJson.parseToJsonElement(candidate)
            } catch (_: Exception) {
                continue
            }
            val aliasedElement = normalizeAliasElement(element) ?: continue
            val normalizedElement = normalizeRichElement(aliasedElement, impliedType) ?: continue
            val document = try {
                lenientJson.decodeFromJsonElement<Rm4RichDocument>(normalizedElement)
            } catch (_: Exception) {
                continue
            }
            val normalized = normalizeDocument(document)
            if (Rm4RichProtocol.validate(normalized) == null) return normalized
        }
        return null
    }

    /** UTF-8 字节上限检查，避免为每个小载荷分配一份 ByteArray 再丢弃。 */
    private fun exceedsUtf8Bytes(text: String, limit: Int): Boolean {
        var bytes = 0
        var i = 0
        while (i < text.length) {
            val code = text[i].code
            val width = when {
                code < 0x80 -> 1
                code < 0x800 -> 2
                code in 0xD800..0xDBFF && i + 1 < text.length && text[i + 1].code in 0xDC00..0xDFFF -> 4
                else -> 3
            }
            bytes += width
            if (bytes > limit) return true
            i += if (width == 4) 2 else 1
        }
        return false
    }

    private fun extractJsonPayload(payload: String): String? {
        var text = payload.trim().removePrefix("\uFEFF")
        if (text.startsWith("```")) {
            text = text.lines().drop(1).dropLastWhile { it.trim().startsWith("```") }.joinToString("\n").trim()
        }
        if (text.startsWith("{") || text.startsWith("[")) return text
        val startCandidates = listOf(text.indexOf('{'), text.indexOf('[')).filter { it >= 0 }
        val start = startCandidates.minOrNull() ?: return null
        val closing = if (text[start] == '{') '}' else ']'
        val end = text.lastIndexOf(closing)
        if (end <= start) return null
        return text.substring(start, end + 1)
    }

    /**
     * 递归把 4.2.2 轻量短名归一化为协议全名：类型别名替换 `type` 值；字段别名重命名键。
     * 全名字段已存在且非空时保留全名，别名不覆盖；嵌套数组/对象（含 items）一并处理。
     */
    private fun normalizeAliasElement(element: JsonElement): JsonElement? = when (element) {
        is JsonArray -> JsonArray(element.mapNotNull { normalizeAliasElement(it) })
        is JsonObject -> {
            val map = linkedMapOf<String, JsonElement>()
            for ((key, value) in element) {
                if (value is JsonNull) continue
                val target = fieldAliases[key]
                if (target != null) {
                    if (!isNonEmptyValue(map[target])) {
                        normalizeAliasElement(value)?.let { map[target] = it }
                    }
                } else {
                    normalizeAliasElement(value)?.let { map[key] = it }
                }
            }
            val rawType = (map["type"] as? JsonPrimitive)?.takeIf { it.isString }
                ?.contentOrNull?.trim()?.lowercase().orEmpty()
            typeAliases[rawType]?.let { map["type"] = JsonPrimitive(it) }
            JsonObject(map)
        }
        else -> element
    }

    private fun isNonEmptyValue(element: JsonElement?): Boolean = when {
        element == null -> false
        element is JsonNull -> false
        element is JsonPrimitive -> !element.contentOrNull.isNullOrBlank()
        element is JsonArray -> element.isNotEmpty()
        element is JsonObject -> element.isNotEmpty()
        else -> true
    }

    private fun normalizeRichElement(element: JsonElement, impliedType: String): JsonElement? {
        return when (element) {
            is JsonArray -> {
                if (element.isEmpty()) return null
                if (impliedType.trim().lowercase() == "data_card") {
                    val items = element.mapNotNull { item ->
                        (item as? JsonObject)?.let { normalizeBlockObject(it, "item") }
                    }
                    if (items.isEmpty()) return null
                    val card = JsonObject(mapOf("type" to JsonPrimitive("data_card"), "items" to JsonArray(items)))
                    return JsonObject(mapOf("version" to JsonPrimitive(1), "blocks" to JsonArray(listOf(card))))
                }
                val blocks = element.mapNotNull { item -> (item as? JsonObject)?.let { normalizeBlockObject(it, impliedType) } }
                if (blocks.isEmpty()) return null
                JsonObject(mapOf("version" to JsonPrimitive(1), "blocks" to JsonArray(blocks)))
            }
            is JsonObject -> {
                val blocksValue = element["blocks"]
                when {
                    blocksValue is JsonArray -> {
                        val normalizedBlocks = blocksValue.mapNotNull { item -> (item as? JsonObject)?.let { normalizeBlockObject(it, impliedType) } }
                        if (normalizedBlocks.isEmpty()) return null
                        val map = element.toMutableMap()
                        map["version"] = element["version"] ?: JsonPrimitive(1)
                        map["blocks"] = JsonArray(normalizedBlocks)
                        JsonObject(map)
                    }
                    element.containsKey("type") || impliedType.isNotBlank() -> {
                        val block = normalizeBlockObject(element, impliedType) ?: return null
                        JsonObject(mapOf("version" to JsonPrimitive(1), "blocks" to JsonArray(listOf(block))))
                    }
                    element["blocks"] is JsonObject -> {
                        val block = normalizeBlockObject(element["blocks"] as JsonObject, impliedType) ?: return null
                        JsonObject(mapOf("version" to JsonPrimitive(1), "blocks" to JsonArray(listOf(block))))
                    }
                    else -> null
                }
            }
            else -> null
        }
    }

    private fun normalizeBlockObject(source: JsonObject, impliedType: String): JsonObject? {
        val map = linkedMapOf<String, JsonElement>()
        for ((key, value) in source) {
            if (value is JsonNull) continue
            map[key] = value
        }
        val rawType = (map["type"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.trim()?.lowercase().orEmpty()
        var type = rawType.ifBlank { impliedType.trim().lowercase() }
        type = when (type) {
            "line", "bar", "pie", "donut", "scatter", "progress", "ring_progress",
            "line_chart", "bar_chart", "pie_chart", "donut_chart", "doughnut_chart", "scatter_chart",
            "progress_chart", "progress_bar", "linear_progress", "ring", "progress_ring", "circular_progress" -> {
                val kind = when (type) {
                    "doughnut_chart" -> "donut"
                    "progress_chart", "progress_bar" -> "progress"
                    "linear_progress" -> "progress"
                    "ring", "progress_ring", "circular_progress" -> "ring_progress"
                    else -> type.removeSuffix("_chart")
                }
                map.putIfAbsent("kind", JsonPrimitive(kind))
                "chart"
            }
            "formula", "latex", "equation" -> "math"
            "flowchart", "flow_chart" -> "flow"
            "mind_map", "mind-map" -> "mindmap"
            "function", "function_graph" -> "function_plot"
            "calc", "calculation", "scientific_calc" -> "science_calc"
            "metric", "metric_card", "stat_card", "stat", "key_value" -> "data_card"
            "text_block", "paragraph" -> "markdown"
            else -> type
        }
        if (type.isNotBlank()) map["type"] = JsonPrimitive(type)

        fun primitiveText(key: String): String? = (map[key] as? JsonPrimitive)?.contentOrNull
        if (!map.containsKey("text")) {
            listOf("content", "body", "markdown", "description").firstNotNullOfOrNull { key ->
                primitiveText(key)?.takeIf { it.isNotBlank() }
            }?.let { map["text"] = JsonPrimitive(it) }
        }
        if (type == "math" && primitiveText("text").isNullOrBlank()) {
            primitiveText("expression")?.let { map["text"] = JsonPrimitive(it) }
        }
        if (type == "math") {
            val id = primitiveText("id").orEmpty()
            if (id.isBlank()) {
                labelFind.find(primitiveText("text").orEmpty())?.let {
                    map["id"] = JsonPrimitive(it.groupValues[1])
                }
            }
        }
        // 图表弱模型字段兼容：color/palette 统一为 colors；progress 图兼容 percent/value/max/goal/label。
        if (type == "chart") {
            if (!map.containsKey("colors")) {
                val singleColor = primitiveText("color") ?: primitiveText("palette")
                if (!singleColor.isNullOrBlank()) map["colors"] = JsonArray(listOf(JsonPrimitive(singleColor)))
            }
            val chartKind = primitiveText("kind")?.trim()?.lowercase().orEmpty()
            if (!map.containsKey("kind") && type in setOf("progress", "ring_progress")) {
                map["kind"] = JsonPrimitive(type)
            }
            if (chartKind in setOf("progress", "ring_progress") || type in setOf("progress", "ring_progress")) {
                if (!map.containsKey("progress")) (map["percent"] ?: map["ratio"])?.let { map["progress"] = it }
                if (!map.containsKey("completed")) (map["value"] ?: map["current"] ?: map["done"])?.let { map["completed"] = it }
                if (!map.containsKey("total")) (map["max"] ?: map["goal"] ?: map["target"])?.let { map["total"] = it }
                if (!map.containsKey("statusLabel")) (map["label"] ?: map["status_text"])?.let { map["statusLabel"] = it }
            }
        }
        // 数据卡片兼容 label/value 与 entries 字段。
        if (!map.containsKey("items")) {
            val altItems = (map["entries"] as? JsonArray) ?: (map["data"] as? JsonArray)
            if (altItems != null) map["items"] = altItems
        }
        (map["items"] as? JsonArray)?.let { items ->
            val normalizedItems = items.mapNotNull { item ->
                val obj = item as? JsonObject ?: return@mapNotNull null
                val mutable = obj.toMutableMap()
                fun stringOf(key: String): String? = (obj[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
                val labelText = stringOf("title") ?: stringOf("label") ?: stringOf("name")
                val valueText = stringOf("text") ?: stringOf("value") ?: stringOf("content")
                if (!mutable.containsKey("title") && !labelText.isNullOrBlank()) mutable["title"] = JsonPrimitive(labelText)
                if (!mutable.containsKey("text") && !valueText.isNullOrBlank()) mutable["text"] = JsonPrimitive(valueText)
                if (!mutable.containsKey("type")) mutable["type"] = JsonPrimitive("item")
                JsonObject(mutable)
            }
            map["items"] = JsonArray(normalizedItems)
        }
        for (key in listOf("parameters", "variables", "outputs", "plotExpressions", "series", "values", "labels", "columns", "rows", "options")) {
            if (map[key] == null) continue
            if (map[key] is JsonNull) map.remove(key)
        }
        return JsonObject(map)
    }

    private fun normalizeDocument(document: Rm4RichDocument): Rm4RichDocument {
        fun normalizeBlock(block: Rm4RichBlock): Rm4RichBlock {
            var b = block.copy(items = block.items.map(::normalizeBlock))
            val type = b.normalizedType
            if (type == "math") {
                var latex = b.text.ifBlank { b.expression }.trim()
                val label = labelFind.find(latex)?.groupValues?.getOrNull(1).orEmpty()
                latex = latex.replace(labelStrip, "").trim()
                b = b.copy(id = b.id.ifBlank { label }, text = latex, expression = b.expression)
            }
            if (type == "science_calc") {
                val variables = b.variables.ifEmpty {
                    b.parameters.map { p ->
                        Rm4ScienceVariable(
                            name = p.name,
                            label = Rm4DisplayFormat.parameterLabel(p.name),
                            min = p.min,
                            max = p.max,
                            default = p.default,
                            step = p.step,
                            id = p.id,
                        )
                    }
                }
                var outputs = b.outputs
                var updated = b.copy(variables = variables)
                if (outputs.isEmpty()) {
                    outputs = deriveScienceOutputs(updated)
                    updated = updated.copy(outputs = outputs)
                }
                if (updated.outputs.isEmpty() && updated.expression.isNotBlank()) {
                    // 无法本地补全时降级为可读公式，而不是渲染空白/报错。
                    return Rm4RichBlock(
                        type = "math",
                        id = block.id,
                        group = block.group,
                        role = block.role,
                        title = block.title,
                        text = block.expression,
                    )
                }
                b = updated
            }
            return b
        }
        return document.copy(blocks = document.blocks.map(::normalizeBlock))
    }

    private fun deriveScienceOutputs(block: Rm4RichBlock): List<Rm4ScienceOutput> {
        val raw = block.expression.trim().removePrefix("$$").removeSuffix("$$").trim()
        if (raw.isBlank() || raw.length > Rm4RichProtocol.MAX_EXPRESSION) return emptyList()
        val pieces = splitEquation(raw)
        val lhs = pieces.first.trim()
        val rhs = normalizeLatexExpression(pieces.second)
        if (rhs.isBlank() || rhs.length > Rm4RichProtocol.MAX_EXPRESSION) return emptyList()
        val defaults = block.variables.associate { it.name to it.default }
        val declaredNames = defaults.keys.map { it.lowercase() }.toSet()
        val referenced = Rm4Expression.referencedVariables(rhs)
        if (referenced.any { it !in declaredNames }) return emptyList()
        val evaluated = Rm4Expression.evaluateDetailed(rhs, defaults)
        if (!evaluated.ok) return emptyList()
        val normalizedLhs = lhs.trim().removePrefix("$").removeSuffix("$").trim().removeSurrounding("{", "}")
        val outputName = when {
            normalizedLhs.matches(simpleIdentifier) -> normalizedLhs
            normalizedLhs.isNotBlank() && normalizedLhs.length <= 24 -> normalizeLatexSymbols(normalizedLhs)
            else -> "结果"
        }.ifBlank { "结果" }
        if (outputName.length > 128) return emptyList()
        return listOf(Rm4ScienceOutput(name = outputName, expression = rhs, digits = 6))
    }

    private fun splitEquation(expression: String): Pair<String, String> {
        val index = expression.indexOf('=')
        if (index < 0) return "" to expression
        // 避免把 `<=` `>=` `==` 误当等式。
        if (index > 0 && expression[index - 1] in "<>!=") return "" to expression
        return expression.substring(0, index) to expression.substring(index + 1)
    }

    private fun normalizeLatexExpression(input: String): String {
        var s = input.trim().removePrefix("$").removeSuffix("$").trim()
        s = s.replace("\\left", "").replace("\\right", "")
        s = s.replace("\\,", " ").replace("\\;", " ").replace("\\!", " ").replace("\\quad", " ")
        s = s.replace("\\cdot", "*").replace("\\times", "*").replace("\\div", "/")
        repeat(6) {
            val next = s
                .replace(fracCommand, "(($1)/($2))")
                .replace(sqrtCommand, "sqrt($1)")
            if (next == s) return@repeat
            s = next
        }
        s = normalizeLatexSymbols(s)
        s = s.replace("{", "(").replace("}", ")")
        s = s.replace("−", "-").replace("×", "*").replace("÷", "/").replace("·", "*")
        return s.replace(whitespaceRun, " ").trim()
    }

    private fun normalizeLatexSymbols(input: String): String {
        val greek = mapOf(
            "alpha" to "alpha", "beta" to "beta", "gamma" to "gamma", "delta" to "delta",
            "eta" to "eta", "theta" to "theta", "lambda" to "lambda", "mu" to "mu",
            "rho" to "rho", "sigma" to "sigma", "tau" to "tau", "phi" to "phi",
            "omega" to "omega", "pi" to "pi",
        )
        var s = input
        for ((name, variable) in greek) s = s.replace("\\$name", variable)
        s = s.replace("\\ln", "ln").replace("\\log", "log").replace("\\exp", "exp")
        s = s.replace("\\sin", "sin").replace("\\cos", "cos").replace("\\tan", "tan")
        return s.trim()
    }

    private fun plainCalcBlock(payload: String): Rm4RichBlock? {
        val expression = payload.lines().map { it.trim() }.firstOrNull { it.isNotBlank() } ?: return null
        val block = Rm4RichBlock(type = "science_calc", expression = expression)
        val derived = deriveScienceOutputs(block)
        if (derived.isNotEmpty()) return block.copy(outputs = derived)
        // 含未知变量时至少保留为公式，而不是不渲染或显示内部错误。
        return Rm4RichBlock(type = "math", text = expression)
    }

    private fun extractJsonText(payload: String, key: String): String =
        Regex("\"$key\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\]){1,500})\"").find(payload)?.groupValues?.getOrNull(1)
            ?.replace("\\n", " ")
            ?.replace("\\\"", "\"")
            ?.trim()
            .orEmpty()

    private fun isKnownOrAliasType(type: String): Boolean {
        val normalized = type.trim().lowercase()
        return Rm4RichProtocol.isKnownType(normalized) || normalized in setOf(
            "line", "bar", "pie", "scatter", "line_chart", "bar_chart", "pie_chart", "scatter_chart",
            "formula", "latex", "equation", "flowchart", "flow_chart", "mind_map", "mind-map",
            "function", "function_graph", "plot", "func", "calc", "calculation", "scientific_calc",
            "sim", "wave", "metric", "metric_card", "stat_card", "stat", "key_value", "text_block", "paragraph",
        )
    }
}
