package me.rerere.rikkahub.ui.components.rm4

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.data.ai.rm4.Rm4Expression
import me.rerere.rikkahub.data.ai.rm4.Rm4RichBlock
import me.rerere.rikkahub.data.ai.rm4.Rm4RichDocument
import me.rerere.rikkahub.data.ai.rm4.Rm4RichParseResult
import me.rerere.rikkahub.data.ai.rm4.Rm4RichProtocol
import me.rerere.rikkahub.data.ai.rm4.Rm4RichSegment
import me.rerere.rikkahub.ui.components.richtext.MarkdownBlock
import me.rerere.rikkahub.ui.components.richtext.ZoomableAsyncImage
import me.rerere.rikkahub.ui.components.richtext.MathBlock
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.ui.theme.RmTheme
import kotlin.math.max
import kotlin.math.min

/** 聊天消息正文入口：普通 Markdown 仍走既有 MarkdownBlock；命中 rm4-ui 协议时按顺序混合渲染。 */
@Composable
fun Rm4MessageContent(
    content: String,
    modifier: Modifier = Modifier,
    streaming: Boolean = false,
    onClickCitation: (String) -> Unit = {},
) {
    val parsed = remember(content) { Rm4RichProtocol.parse(content) }
    if (!parsed.hasProtocol) {
        MarkdownBlock(content = content, modifier = modifier, streaming = streaming, onClickCitation = onClickCitation)
        return
    }
    Rm4ParsedContent(
        parsed = parsed,
        modifier = modifier,
        streaming = streaming,
        onClickCitation = onClickCitation,
    )
}

@Composable
fun Rm4ParsedContent(
    parsed: Rm4RichParseResult,
    modifier: Modifier = Modifier,
    streaming: Boolean = false,
    onClickCitation: (String) -> Unit = {},
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(RmSpace.Md.value)) {
        parsed.segments.forEach { segment ->
            when (segment) {
                is Rm4RichSegment.Markdown -> MarkdownBlock(
                    content = segment.text.trim(),
                    streaming = streaming,
                    onClickCitation = onClickCitation,
                )
                is Rm4RichSegment.Invalid -> MarkdownBlock(
                    content = segment.raw,
                    streaming = streaming,
                    onClickCitation = onClickCitation,
                )
                is Rm4RichSegment.Component -> Rm4DocumentView(segment.document)
            }
        }
    }
}

@Composable
fun Rm4DocumentView(document: Rm4RichDocument) {
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Md.value)) {
        if (document.title.isNotBlank()) {
            Text(document.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        document.blocks.forEach { block -> Rm4BlockView(block) }
    }
}

@Composable
private fun Rm4BlockView(block: Rm4RichBlock) {
    when (block.normalizedType) {
        "heading" -> Text(
            block.text.ifBlank { block.title },
            style = when (block.kind.lowercase()) {
                "h1" -> MaterialTheme.typography.headlineSmall
                "h2" -> MaterialTheme.typography.titleLarge
                else -> MaterialTheme.typography.titleMedium
            },
            fontWeight = FontWeight.SemiBold,
        )
        "text", "markdown" -> MarkdownBlock(content = block.text)
        "math" -> MathBlock(latex = block.text.ifBlank { block.expression })
        "table" -> RichTable(block)
        "chart" -> RichChart(block)
        "timeline" -> RichTimeline(block)
        "comparison" -> RichComparison(block)
        "details" -> RichDetails(block)
        "quiz" -> RichQuiz(block)
        "tool_status" -> RichToolStatus(block)
        "sources" -> RichSources(block)
        "file" -> RichFile(block)
        "function_plot" -> InteractiveFunctionPlot(block)
        "image", "images", "image_carousel" -> RichImages(block)
        "flow" -> RichFlow(block)
        "mindmap" -> RichMindMap(block)
        "writing" -> RichWriting(block)
        "callout" -> Surface(
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
            shape = RoundedCornerShape(RmTheme.shapes.tiny.dp),
        ) {
            Column(Modifier.padding(RmSpace.Md.value), verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                if (block.title.isNotBlank()) Text(block.title, fontWeight = FontWeight.SemiBold)
                if (block.text.isNotBlank()) MarkdownBlock(content = block.text)
            }
        }
        else -> MarkdownBlock(
            content = block.text.ifBlank { block.title }.ifBlank { "（暂不支持组件：${block.type}）" },
        )
    }
}

@Composable
private fun RichTable(block: Rm4RichBlock) {
    Column(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        if (block.columns.isNotEmpty()) {
            Row {
                block.columns.forEach { header ->
                    Text(
                        text = header,
                        modifier = Modifier.widthIn(min = 88.dp, max = 220.dp).padding(RmSpace.Tight.value),
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
            HorizontalDivider()
        }
        block.rows.forEach { row ->
            Row {
                row.forEach { cell ->
                    Text(
                        text = cell,
                        modifier = Modifier.widthIn(min = 88.dp, max = 220.dp).padding(RmSpace.Tight.value),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        }
    }
}

@Composable
private fun RichChart(block: Rm4RichBlock) {
    val colors = MaterialTheme.colorScheme
    val palette = listOf(colors.primary, colors.tertiary, colors.secondary, colors.error)
    val kind = block.kind.ifBlank { "bar" }.lowercase()
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
        if (block.title.isNotBlank()) Text(block.title, style = MaterialTheme.typography.titleSmall)
        Canvas(Modifier.fillMaxWidth().height(180.dp)) {
            val w = size.width
            val h = size.height
            val left = 12f
            val top = 8f
            val chartW = (w - left - 8f).coerceAtLeast(1f)
            val chartH = (h - top - 12f).coerceAtLeast(1f)
            if (kind == "pie") {
                val values = block.values.ifEmpty { block.series.firstOrNull()?.values.orEmpty() }
                val total = values.sum()
                if (total <= 0.0) return@Canvas
                var start = -90f
                values.forEachIndexed { index, value ->
                    val sweep = (value / total * 360.0).toFloat()
                    drawArc(
                        color = palette[index % palette.size],
                        startAngle = start,
                        sweepAngle = sweep,
                        useCenter = true,
                        topLeft = Offset(left + chartW * 0.15f, top),
                        size = Size(chartH, chartH),
                    )
                    start += sweep
                }
                return@Canvas
            }
            if (kind == "scatter") {
                val series = block.series.ifEmpty { listOf(me.rerere.rikkahub.data.ai.rm4.Rm4Series(values = block.values)) }
                val xs = series.flatMap { it.x.ifEmpty { it.values.indices.map { i -> i.toDouble() } } }
                val ys = series.flatMap { it.values }
                if (xs.isEmpty() || ys.isEmpty()) return@Canvas
                val xMin: Double = xs.minOrNull() ?: 0.0
                val xMax: Double = xs.maxOrNull() ?: 1.0
                val yMin: Double = min(0.0, ys.minOrNull() ?: 0.0)
                val yMax: Double = max(0.0, ys.maxOrNull() ?: 1.0)
                val xSpan = if (xMax - xMin == 0.0) 1.0 else xMax - xMin
                val ySpan = if (yMax - yMin == 0.0) 1.0 else yMax - yMin
                series.forEachIndexed { si, s ->
                    val sx = s.x.ifEmpty { s.values.indices.map { i -> i.toDouble() } }
                    s.values.forEachIndexed { i, y ->
                        val px = (left + ((sx[i] - xMin) / xSpan).toFloat() * chartW).toFloat()
                        val py = (top + chartH - ((y - yMin) / ySpan).toFloat() * chartH).toFloat()
                        drawCircle(palette[si % palette.size], 3.5f, Offset(px, py))
                    }
                }
                return@Canvas
            }
            val values = when {
                block.series.isNotEmpty() -> block.series.flatMap { it.values }
                else -> block.values
            }
            if (values.isEmpty()) return@Canvas
            val yMin: Double = min(0.0, values.minOrNull() ?: 0.0)
            val yMax: Double = max(0.0, values.maxOrNull() ?: 1.0)
            val span = (yMax - yMin).takeIf { it != 0.0 } ?: 1.0
            fun yPx(y: Double) = top + chartH - ((y - yMin) / span).toFloat() * chartH
            drawLine(colors.outlineVariant, Offset(left, top + chartH), Offset(left + chartW, top + chartH), strokeWidth = 1.5f)
            if (kind == "bar") {
                val groups = block.series.ifEmpty { listOf(me.rerere.rikkahub.data.ai.rm4.Rm4Series(values = block.values)) }
                val groupCount = groups.maxOf { it.values.size }.coerceAtLeast(1)
                val groupW = chartW / groupCount
                val barW = groupW / (groups.size + 0.5f)
                groups.forEachIndexed { si, s ->
                    s.values.forEachIndexed { i, value ->
                        val x = left + i * groupW + si * barW
                        val y = yPx(value)
                        drawRect(
                            color = palette[si % palette.size],
                            topLeft = Offset(x, min(y, top + chartH)),
                            size = Size(barW * 0.85f, kotlin.math.abs(top + chartH - y)),
                        )
                    }
                }
            } else {
                val series = block.series.ifEmpty { listOf(me.rerere.rikkahub.data.ai.rm4.Rm4Series(values = block.values)) }
                series.forEachIndexed { si, s ->
                    val path = Path()
                    s.values.forEachIndexed { i, value ->
                        val x = left + if (s.values.size <= 1) 0f else chartW * i / (s.values.size - 1)
                        val y = yPx(value)
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(path, palette[si % palette.size], style = Stroke(width = 3f))
                }
            }
        }
        if (block.labels.isNotEmpty()) {
            Text(block.labels.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun RichTimeline(block: Rm4RichBlock) {
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
        if (block.title.isNotBlank()) Text(block.title, style = MaterialTheme.typography.titleSmall)
        val items = block.items.ifEmpty { listOf(Rm4RichBlock(type = "item", text = block.text)) }
        items.forEach { item ->
            Row(horizontalArrangement = Arrangement.spacedBy(RmSpace.Md.value)) {
                Box(Modifier.padding(top = RmSpace.Tight.value).size(8.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
                Column(Modifier.weight(1f)) {
                    if (item.title.isNotBlank()) Text(item.title, fontWeight = FontWeight.SemiBold)
                    if (item.text.isNotBlank()) MarkdownBlock(content = item.text)
                }
            }
        }
    }
}

@Composable
private fun RichComparison(block: Rm4RichBlock) {
    val columns = block.columns.ifEmpty { block.items.map { it.title } }
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
        if (block.title.isNotBlank()) Text(block.title, style = MaterialTheme.typography.titleSmall)
        if (columns.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(RmSpace.Md.value)) {
                columns.forEach { col ->
                    Text(col, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        if (block.rows.isNotEmpty()) {
            block.rows.forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(RmSpace.Md.value)) {
                    row.forEach { cell ->
                        Text(cell, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(RmSpace.Md.value)) {
                block.items.forEach { item ->
                    Column(Modifier.weight(1f)) {
                        if (item.title.isNotBlank()) Text(item.title, fontWeight = FontWeight.SemiBold)
                        MarkdownBlock(content = item.text)
                    }
                }
            }
        }
    }
}

@Composable
private fun RichDetails(block: Rm4RichBlock) {
    var expanded by remember(block.id) { mutableStateOf(false) }
    Column {
        TextButton(onClick = { expanded = !expanded }) {
            Text((if (expanded) "▾ " else "▸ ") + (block.title.ifBlank { "详情" }))
        }
        if (expanded) {
            val body = block.text.ifBlank { block.details }
            if (body.isNotBlank()) MarkdownBlock(content = body, modifier = Modifier.padding(start = RmSpace.Md.value))
            block.items.forEach { Rm4BlockView(it) }
        }
    }
}

@Composable
private fun RichQuiz(block: Rm4RichBlock) {
    var selected by remember(block.id) { mutableStateOf<Int?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
        Text(block.title.ifBlank { block.text.ifBlank { "小测验" } }, fontWeight = FontWeight.SemiBold)
        if (block.title.isNotBlank() && block.text.isNotBlank()) MarkdownBlock(content = block.text)
        block.options.forEachIndexed { index, option ->
            val isSelected = selected == index
            val correct = block.answer == index
            OutlinedButton(
                onClick = { selected = index },
                shape = RoundedCornerShape(RmTheme.shapes.sm.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("${'A' + index}. $option")
            }
            if (isSelected) {
                Text(
                    if (correct) "回答正确" else "再想想：正确答案是 ${'A' + (block.answer ?: 0)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (correct) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(start = RmSpace.Md.value),
                )
            }
        }
    }
}

@Composable
private fun RichToolStatus(block: Rm4RichBlock) {
    val color = when (block.status.lowercase()) {
        "success", "done", "completed" -> MaterialTheme.colorScheme.primary
        "error", "failed" -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.tertiary
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
        Box(Modifier.size(8.dp).background(color, CircleShape))
        Column(Modifier.weight(1f)) {
            Text(block.title.ifBlank { block.text.ifBlank { "工具状态" } }, style = MaterialTheme.typography.labelLarge)
            if (block.title.isNotBlank() && block.text.isNotBlank()) {
                Text(block.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun RichSources(block: Rm4RichBlock) {
    val uriHandler = LocalUriHandler.current
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
        if (block.title.isNotBlank()) Text(block.title, style = MaterialTheme.typography.titleSmall)
        val sources = block.items.ifEmpty { listOf(Rm4RichBlock(type = "source", title = block.caption, url = block.url)) }
        sources.forEachIndexed { index, source ->
            val url = source.url
            TextButton(onClick = { if (url.isNotBlank()) runCatching { uriHandler.openUri(url) } }) {
                Text("[${index + 1}] ${source.title.ifBlank { url }}")
            }
        }
    }
}

@Composable
private fun RichFile(block: Rm4RichBlock) {
    val uriHandler = LocalUriHandler.current
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(RmTheme.shapes.tiny.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(RmSpace.Md.value), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(block.title.ifBlank { "文件" }, fontWeight = FontWeight.SemiBold)
                if (block.caption.isNotBlank()) {
                    Text(block.caption, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (block.url.isNotBlank()) {
                TextButton(onClick = { runCatching { uriHandler.openUri(block.url) } }) { Text("打开") }
            }
        }
    }
}

/** 交互式函数绘图：参数滑块直接本地重算 Canvas，不再次请求模型，也不调用付费生图。 */
@Composable
private fun InteractiveFunctionPlot(block: Rm4RichBlock) {
    var params by remember(block.id, block.parameters) {
        mutableStateOf(block.parameters.associate { it.name to it.default })
    }
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
        if (block.title.isNotBlank()) Text(block.title, style = MaterialTheme.typography.titleSmall)
        Canvas(Modifier.fillMaxWidth().height(220.dp)) {
            val w = size.width
            val h = size.height
            val pad = 10f
            val xMin = block.xMin ?: -10.0
            val xMax = (block.xMax ?: 10.0).takeIf { it > xMin } ?: (xMin + 1.0)
            val samples = 240
            val vars = params.toMutableMap()
            val raw = DoubleArray(samples) { i ->
                val x = xMin + (xMax - xMin) * i / (samples - 1)
                vars["x"] = x
                Rm4Expression.evaluate(block.expression, vars) ?: Double.NaN
            }
            val finite = raw.filter { it.isFinite() }
            if (finite.isEmpty()) {
                drawLine(colors.error, Offset(pad, h / 2f), Offset(w - pad, h / 2f), strokeWidth = 2f)
                return@Canvas
            }
            val yMin = min(0.0, finite.min())
            val yMax = max(0.0, finite.max())
            val ySpan = (yMax - yMin).takeIf { it > 0.0 } ?: 1.0
            fun px(i: Int) = pad + (w - 2 * pad) * i / (samples - 1)
            fun py(y: Double) = pad + ((yMax - y) / ySpan).toFloat() * (h - 2 * pad)
            drawLine(colors.outlineVariant, Offset(pad, py(0.0)), Offset(w - pad, py(0.0)), strokeWidth = 1.2f)
            val zeroX = pad + ((0.0 - xMin) / (xMax - xMin)).toFloat() * (w - 2 * pad)
            drawLine(colors.outlineVariant, Offset(zeroX, pad), Offset(zeroX, h - pad), strokeWidth = 1.2f)
            val path = Path()
            var started = false
            raw.forEachIndexed { i, y ->
                if (y.isFinite()) {
                    val yy = py(y)
                    if (!started) { path.moveTo(px(i), yy); started = true } else path.lineTo(px(i), yy)
                } else {
                    started = false
                }
            }
            drawPath(path, colors.primary, style = Stroke(width = 3f))
        }
        block.parameters.forEach { parameter ->
            val current = params[parameter.name] ?: parameter.default
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                Text("${parameter.name} = ${"%.2f".format(current)}", style = MaterialTheme.typography.labelMedium)
                Slider(
                    value = current.toFloat(),
                    onValueChange = { value ->
                        params = params + (parameter.name to value.toDouble().coerceIn(parameter.min, parameter.max))
                    },
                    valueRange = parameter.min.toFloat()..parameter.max.toFloat(),
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (block.caption.isNotBlank()) {
            Text(block.caption, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}


@Composable
private fun RichImages(block: Rm4RichBlock) {
    val images = block.items.ifEmpty {
        if (block.url.isNotBlank()) listOf(Rm4RichBlock(type = "image", url = block.url, caption = block.caption))
        else emptyList()
    }
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
        if (block.title.isNotBlank()) Text(block.title, style = MaterialTheme.typography.titleSmall)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
        ) {
            images.forEach { image ->
                Column(Modifier.width(200.dp), verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
                    ZoomableAsyncImage(
                        model = image.url,
                        contentDescription = image.caption.ifBlank { image.title },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                            .clip(RoundedCornerShape(RmTheme.shapes.sm.dp)),
                        decodeHeight = 140.dp,
                    )
                    val caption = image.caption.ifBlank { image.title }
                    if (caption.isNotBlank()) {
                        Text(caption, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun RichFlow(block: Rm4RichBlock) {
    val nodes = block.items.ifEmpty { listOf(Rm4RichBlock(type = "step", title = block.title, text = block.text)) }
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
        if (block.title.isNotBlank()) Text(block.title, style = MaterialTheme.typography.titleSmall)
        nodes.forEachIndexed { index, node ->
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(RmTheme.shapes.sm.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(RmSpace.Md.value), verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
                    Text(
                        text = if (node.title.isNotBlank()) "${index + 1}. ${node.title}" else "步骤 ${index + 1}",
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (node.text.isNotBlank()) MarkdownBlock(content = node.text)
                }
            }
            if (index < nodes.lastIndex) {
                Text(
                    text = "↓",
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
            }
        }
    }
}

@Composable
private fun RichMindMap(block: Rm4RichBlock) {
    val branches = block.items
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = RoundedCornerShape(RmTheme.shapes.sm.dp),
        ) {
            Text(
                text = block.title.ifBlank { block.text.ifBlank { "思维导图" } },
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = RmSpace.Lg.value, vertical = RmSpace.Sm.value),
            )
        }
        branches.forEach { branch ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
                verticalAlignment = Alignment.Top,
            ) {
                Box(
                    Modifier
                        .padding(top = RmSpace.Tight.value)
                        .size(8.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape),
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
                    if (branch.title.isNotBlank()) Text(branch.title, fontWeight = FontWeight.SemiBold)
                    if (branch.text.isNotBlank()) MarkdownBlock(content = branch.text)
                    branch.items.forEach { leaf ->
                        Row(horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                            Text("•", color = MaterialTheme.colorScheme.primary)
                            Text(leaf.text.ifBlank { leaf.title }, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RichWriting(block: Rm4RichBlock) {
    var text by remember(block.id) { mutableStateOf(block.text) }
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier.fillMaxWidth(),
            minLines = 3,
            label = { Text(block.title.ifBlank { "写作草稿（仅本地编辑，不会自动发送）" }) },
        )
        if (block.caption.isNotBlank()) {
            Text(block.caption, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
