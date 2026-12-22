package me.rerere.rikkahub.ui.components.rm4

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import androidx.compose.ui.layout.ContentScale
import me.rerere.rikkahub.data.ai.rm4.Rm4CircuitEngine
import me.rerere.rikkahub.data.ai.rm4.Rm4CircuitParams
import me.rerere.rikkahub.data.ai.rm4.Rm4CircuitTopology
import me.rerere.rikkahub.data.ai.rm4.Rm4Parameter
import me.rerere.rikkahub.data.ai.rm4.Rm4PowerConverterEngine
import me.rerere.rikkahub.data.ai.rm4.Rm4PowerParams
import me.rerere.rikkahub.data.ai.rm4.Rm4PowerTopology
import me.rerere.rikkahub.data.ai.rm4.Rm4SignalKind
import me.rerere.rikkahub.data.ai.rm4.Rm4SimulatorEngine
import me.rerere.rikkahub.data.ai.rm4.Rm4SvgSanitizer
import me.rerere.rikkahub.data.ai.rm4.Rm4WaveParams
import me.rerere.rikkahub.data.ai.rm4.Rm4WaveformEngine
import me.rerere.rikkahub.data.ai.rm4.Rm4Expression
import me.rerere.rikkahub.data.ai.rm4.Rm4RichBlock
import me.rerere.rikkahub.data.ai.rm4.Rm4RichDocument
import me.rerere.rikkahub.data.ai.rm4.Rm4RichParseResult
import me.rerere.rikkahub.data.ai.rm4.Rm4RichProtocol
import me.rerere.rikkahub.data.ai.rm4.Rm4RichSegment
import me.rerere.rikkahub.data.ai.rm4.Rm4ScienceEngine
import me.rerere.rikkahub.data.ai.rm4.Rm4ScienceExport
import me.rerere.rikkahub.data.ai.rm4.Rm4ScienceStatus
import me.rerere.rikkahub.data.ai.rm4.Rm4ScienceVariable
import me.rerere.rikkahub.ui.components.richtext.MarkdownBlock
import me.rerere.rikkahub.ui.components.richtext.ZoomableAsyncImage
import me.rerere.rikkahub.ui.components.richtext.MathBlock
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.ui.theme.RmTheme
import kotlin.math.hypot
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
    val pendingRichBlock = streaming && parsed.errors.any { it.startsWith("未闭合的 rm4-ui") }
    val visibleParsed = if (pendingRichBlock) {
        remember(content, pendingRichBlock) {
            Rm4RichProtocol.parse(Rm4RichProtocol.dropUnclosedRichBlock(content))
        }
    } else {
        parsed
    }
    if (!visibleParsed.hasProtocol) {
        Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
            val visibleText = if (pendingRichBlock) Rm4RichProtocol.dropUnclosedRichBlock(content) else content
            if (visibleText.isNotBlank()) {
                MarkdownBlock(content = visibleText, streaming = streaming, onClickCitation = onClickCitation)
            }
            if (pendingRichBlock) {
                Text(
                    text = "正在生成交互内容…",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
        Rm4ParsedContent(
            parsed = visibleParsed,
            streaming = streaming,
            onClickCitation = onClickCitation,
        )
        if (pendingRichBlock) {
            Text(
                text = "正在生成交互内容…",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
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
        "math" -> RichMathBlock(block)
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
        "svg" -> RichSvg(block)
        "circuit" -> if (Rm4PowerTopology.from(block.kind) != null) RichPowerConverter(block) else RichCircuit(block)
        "waveform" -> RichWaveform(block)
        "simulator" -> RichSimulator(block)
        "science_calc" -> RichScienceCalc(block)
        "science_plot" -> RichSciencePlot(block)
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
private fun RichMathBlock(block: Rm4RichBlock) {
    val context = LocalContext.current
    val latex = block.text.ifBlank { block.expression }
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
        if (block.title.isNotBlank()) Text(block.title, fontWeight = FontWeight.SemiBold)
        MathBlock(latex = latex, modifier = Modifier.fillMaxWidth())
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
            if (block.id.isNotBlank()) {
                Text("编号：${block.id}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = {
                val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                manager?.setPrimaryClip(ClipData.newPlainText("LaTeX", latex))
            }) { Text("复制 LaTeX") }
        }
    }
}

@Composable
private fun RichScienceCalc(block: Rm4RichBlock) {
    val context = LocalContext.current
    val defaultValues = remember(block) { block.variables.associate { it.name to it.default } }
    var values by rememberSaveable(block, stateSaver = listSaver<Map<String, Double>, String>(
        save = { map -> map.entries.flatMap { listOf(it.key, it.value.toString()) } },
        restore = { flat -> flat.chunked(2).filter { it.size == 2 }.associate { it[0] to (it[1].toDoubleOrNull() ?: 0.0) } },
    )) { mutableStateOf(defaultValues) }
    val dependencyResult = remember(values, block.dependencies) {
        Rm4ScienceEngine.resolveVariablesDetailed(values, block.dependencies)
    }
    val env = dependencyResult.value ?: values
    val outputResults = remember(env, block.outputs) {
        block.outputs.map { output -> output to Rm4ScienceEngine.evaluateReal(output.expression, env) }
    }
    val primary = MaterialTheme.colorScheme.primary
    val variant = MaterialTheme.colorScheme.onSurfaceVariant
    val errorColor = MaterialTheme.colorScheme.error
    var pendingExportPayload by remember { mutableStateOf<String?>(null) }
    var exportStatus by remember { mutableStateOf<String?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val payload = pendingExportPayload
        pendingExportPayload = null
        if (uri == null || payload == null) {
            exportStatus = null
        } else {
            exportStatus = runCatching {
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(payload.toByteArray(Charsets.UTF_8))
                } ?: error("无法打开输出文件")
                "已导出 JSON 文件"
            }.getOrElse { "导出失败：${it.javaClass.simpleName}" }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
        if (block.title.isNotBlank()) Text(block.title, fontWeight = FontWeight.SemiBold)
        if (block.expression.isNotBlank()) {
            MathBlock(latex = block.expression, modifier = Modifier.fillMaxWidth())
        }
        if (block.text.isNotBlank()) MarkdownBlock(content = block.text)
        block.variables.forEach { variable ->
            val value = values[variable.name] ?: variable.default
            RichScienceControl(
                variable = variable,
                value = value,
                onChange = { values = values + (variable.name to it) },
            )
        }
        if (!dependencyResult.ok && dependencyResult.message.isNotBlank()) {
            Text("依赖关系错误：${dependencyResult.message}", style = MaterialTheme.typography.labelSmall, color = errorColor)
        }
        outputResults.forEach { (output, result) ->
            val statusText = when (result.status) {
                Rm4ScienceStatus.VERIFIED -> "已验证"
                Rm4ScienceStatus.EXACT -> "精确"
                Rm4ScienceStatus.COMPUTED -> "已计算（未独立验证）"
                Rm4ScienceStatus.APPROXIMATE -> "近似"
                Rm4ScienceStatus.UNSUPPORTED -> "不支持"
                Rm4ScienceStatus.ERROR -> "错误"
            }
            val number = result.value?.let { raw ->
                val digits = output.digits.coerceIn(2, 12)
                String.format(java.util.Locale.US, "%.${digits}g", raw)
            } ?: "—"
            Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
                Text(
                    "${output.name} = $number ${output.unit}".trim() + "  · $statusText",
                    style = MaterialTheme.typography.titleSmall,
                    color = if (result.ok) primary else errorColor,
                )
                if (output.description.isNotBlank()) Text(output.description, style = MaterialTheme.typography.labelSmall, color = variant)
                if (result.message.isNotBlank()) Text(result.message, style = MaterialTheme.typography.labelSmall, color = variant)
            }
        }
        if (block.assumptions.isNotEmpty()) {
            Text("适用条件：" + block.assumptions.joinToString("；"), style = MaterialTheme.typography.labelSmall, color = variant)
        }
        if (block.outputs.isNotEmpty() || block.variables.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
            ) {
                if (block.outputs.isNotEmpty()) {
                    TextButton(onClick = {
                        val summary = buildString {
                            append(block.title.ifBlank { "科学计算" }).append('\n')
                            outputResults.forEach { (output, r) ->
                                val digits = output.digits.coerceIn(2, 12)
                                val value = r.value?.let { String.format(java.util.Locale.US, "%.${digits}g", it) } ?: "—"
                                append(output.name).append(" = ").append(value)
                                if (output.unit.isNotBlank()) append(' ').append(output.unit)
                                append(" [").append(r.status.name).append("]\n")
                            }
                            if (!dependencyResult.ok) append("依赖错误：").append(dependencyResult.message).append('\n')
                        }
                        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        manager?.setPrimaryClip(ClipData.newPlainText("science_result", summary))
                        exportStatus = "已复制结果"
                    }) { Text("复制结果") }
                    TextButton(onClick = {
                        val json = Rm4ScienceExport.buildCalcJson(block, env).toString()
                        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        manager?.setPrimaryClip(ClipData.newPlainText("science_result_json", json))
                        exportStatus = "已复制 JSON"
                    }) { Text("复制 JSON") }
                    TextButton(onClick = {
                        pendingExportPayload = Rm4ScienceExport.buildCalcJson(block, env).toString()
                        exportLauncher.launch("science-result.json")
                    }) { Text("导出文件") }
                }
                if (block.variables.isNotEmpty()) {
                    TextButton(onClick = {
                        values = defaultValues
                        exportStatus = "已恢复默认参数"
                    }) { Text("恢复默认") }
                }
            }
            if (exportStatus != null) {
                Text(exportStatus!!, style = MaterialTheme.typography.labelSmall, color = variant)
            }
        }
        if (block.plotExpressions.isNotEmpty()) {
            RichSciencePlot(block.copy(plotExpressions = block.plotExpressions), env = env)
        }
    }
}

@Composable
private fun RichScienceControl(
    variable: Rm4ScienceVariable,
    value: Double,
    onChange: (Double) -> Unit,
) {
    val label = variable.label.ifBlank { variable.name }
    val unit = if (variable.unit.isBlank()) "" else " ${variable.unit}"
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
        when (variable.control.lowercase()) {
            "select" -> {
                val selectedIndex = if (variable.options.isEmpty()) -1 else value.toInt().coerceIn(0, variable.options.lastIndex)
                Text("$label = ${variable.options.getOrNull(selectedIndex) ?: "—"}", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
                ) {
                    variable.options.forEachIndexed { index, option ->
                        if (value.toInt() == index) {
                            OutlinedButton(onClick = { onChange(index.toDouble()) }) { Text(option) }
                        } else {
                            TextButton(onClick = { onChange(index.toDouble()) }) { Text(option) }
                        }
                    }
                }
            }
            "switch" -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                Switch(checked = value >= 0.5, onCheckedChange = { onChange(if (it) 1.0 else 0.0) })
                Text(label, style = MaterialTheme.typography.labelMedium)
            }
            "input" -> {
                var text by remember(variable.name) { mutableStateOf(formatRm4Number(value)) }
                OutlinedTextField(
                    value = text,
                    onValueChange = { raw ->
                        text = raw
                        raw.toDoubleOrNull()?.takeIf { it.isFinite() && it >= variable.min && it <= variable.max }?.let(onChange)
                    },
                    label = { Text(label + unit) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            else -> {
                Text("$label = ${formatRm4Number(value)}$unit", style = MaterialTheme.typography.labelMedium)
                Slider(
                    value = value.toFloat().coerceIn(variable.min.toFloat(), variable.max.toFloat()),
                    onValueChange = { raw ->
                        val stepped = if (variable.step > 0) {
                            (Math.round(raw / variable.step) * variable.step).coerceIn(variable.min, variable.max)
                        } else raw.toDouble().coerceIn(variable.min, variable.max)
                        onChange(stepped)
                    },
                    valueRange = variable.min.toFloat()..variable.max.toFloat(),
                )
            }
        }
        if (variable.description.isNotBlank()) Text(variable.description, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private data class Rm4PlotData(
    val kind: String,
    val functionSegments: List<Pair<String, List<List<Pair<Double, Double>>>>> = emptyList(),
    val coordinateSegments: List<Pair<String, List<Pair<Pair<Double, Double>, Pair<Double, Double>>>>> = emptyList(),
    val polylines: List<Pair<String, List<Pair<Double, Double>>>> = emptyList(),
    val vectors: List<Rm4ScienceEngine.Rm4VectorSample> = emptyList(),
    val surface: List<List<Double?>> = emptyList(),
    val xRange: Pair<Double, Double> = -10.0 to 10.0,
    val yRange: Pair<Double, Double> = -10.0 to 10.0,
)

private fun paddedRange(values: List<Double>, fallbackMin: Double, fallbackMax: Double, symmetric: Boolean = false): Pair<Double, Double> {
    if (values.isEmpty()) return fallbackMin to fallbackMax
    if (symmetric) {
        val limit = maxOf(1e-6, values.maxOf { kotlin.math.abs(it) } * 1.1)
        return -limit to limit
    }
    val lo = values.min()
    val hi = values.max()
    val span = (hi - lo).takeIf { it > 1e-9 } ?: maxOf(1.0, kotlin.math.abs(lo) * 0.2)
    return (lo - span * 0.08) to (hi + span * 0.08)
}

/** 纯采样函数，在 Dispatchers.Default 后台线程执行；不在 Compose 主线程或绘制阶段做长计算。 */
private fun computePlotData(
    block: Rm4RichBlock,
    mode: String,
    expressions: List<String>,
    xMin: Double,
    xMax: Double,
    yMin: Double,
    yMax: Double,
    env: Map<String, Double>,
): Rm4PlotData {
    return when (mode) {
        "implicit", "contour" -> {
            val expr = expressions.firstOrNull().orEmpty()
            val segs = Rm4ScienceEngine.sampleImplicitSegments(expr, xMin, xMax, yMin, yMax, 36, env)
            Rm4PlotData(kind = mode, coordinateSegments = listOf(expr to segs), xRange = xMin to xMax, yRange = yMin to yMax)
        }
        "parametric" -> {
            val parts = if (expressions.size >= 2) expressions.take(2) else expressions.firstOrNull().orEmpty().split(';')
            if (parts.size < 2) return Rm4PlotData(kind = mode, xRange = xMin to xMax, yRange = yMin to yMax)
            val pts = Rm4ScienceEngine.sampleParametric(parts[0].trim(), parts[1].trim(), 0.0, 2 * Math.PI, 220, env)
            val label = "(${parts[0].trim()}, ${parts[1].trim()})"
            val xr = if (block.xMin != null || block.xMax != null) xMin to xMax else paddedRange(pts.map { it.first }, -1.0, 1.0)
            val yr = if (block.yMin != null || block.yMax != null) yMin to yMax else paddedRange(pts.map { it.second }, -1.0, 1.0)
            Rm4PlotData(kind = mode, polylines = listOf(label to pts), xRange = xr, yRange = yr)
        }
        "polar" -> {
            val expr = expressions.firstOrNull().orEmpty()
            val pts = Rm4ScienceEngine.samplePolar(expr, 0.0, 2 * Math.PI, 220, env)
            val auto = paddedRange(pts.flatMap { listOf(it.first, it.second) }, -1.0, 1.0, symmetric = true)
            val xr = if (block.xMin != null || block.xMax != null) xMin to xMax else auto
            val yr = if (block.yMin != null || block.yMax != null) yMin to yMax else auto
            Rm4PlotData(kind = mode, polylines = listOf(expr to pts), xRange = xr, yRange = yr)
        }
        "vector_field" -> {
            val parts = if (expressions.size >= 2) expressions.take(2) else expressions.firstOrNull().orEmpty().split(';')
            val u = parts.getOrNull(0)?.trim().orEmpty()
            val v = parts.getOrNull(1)?.trim().orEmpty()
            val vectors = if (u.isNotBlank() && v.isNotBlank()) Rm4ScienceEngine.sampleVectorField(u, v, xMin, xMax, yMin, yMax, 9, env) else emptyList()
            Rm4PlotData(kind = mode, vectors = vectors, xRange = xMin to xMax, yRange = yMin to yMax)
        }
        "surface3d" -> {
            val expr = expressions.firstOrNull().orEmpty()
            val grid = Rm4ScienceEngine.sampleSurface(expr, xMin, xMax, yMin, yMax, 16, env)
            Rm4PlotData(kind = mode, surface = grid, xRange = xMin to xMax, yRange = yMin to yMax)
        }
        else -> {
            val functions = expressions.take(6).map { expr ->
                expr to Rm4ScienceEngine.sampleFunctionSegments(expr, xMin, xMax, 220, env)
            }
            val ys = functions.flatMap { (_, segs) -> segs.flatten().map { it.second } }
            val auto = if (ys.isEmpty()) (-10.0 to 10.0) else {
                val lo = minOf(0.0, ys.min())
                val hi = maxOf(0.0, ys.max())
                val span = (hi - lo).takeIf { it > 1e-9 } ?: 1.0
                (lo - span * 0.06) to (hi + span * 0.06)
            }
            val lo = block.yMin ?: auto.first
            val hi = block.yMax ?: auto.second
            val fixedY = if (hi > lo) lo to hi else lo to (lo + 1.0)
            Rm4PlotData(kind = "function", functionSegments = functions, xRange = xMin to xMax, yRange = fixedY)
        }
    }
}

@Composable
private fun RichSciencePlot(block: Rm4RichBlock, env: Map<String, Double> = emptyMap()) {
    val mode = block.kind.ifBlank { "function" }.lowercase().replace('-', '_')
    val expressions = block.plotExpressions.ifEmpty { listOfNotNull(block.expression.takeIf { it.isNotBlank() }) }
    val xMin = (block.xMin ?: -10.0).takeIf { it.isFinite() } ?: -10.0
    val xMax = (block.xMax ?: 10.0).takeIf { it.isFinite() && it > xMin } ?: (xMin + 20.0)
    val yMin = (block.yMin ?: -10.0).takeIf { it.isFinite() } ?: -10.0
    val yMax = (block.yMax ?: 10.0).takeIf { it.isFinite() && it > yMin } ?: (yMin + 20.0)
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.tertiary
    val grid = MaterialTheme.colorScheme.outlineVariant
    val surfaceColor = MaterialTheme.colorScheme.surfaceContainerLow
    val variant = MaterialTheme.colorScheme.onSurfaceVariant
    var plotData by remember { mutableStateOf<Rm4PlotData?>(null) }
    var plotError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(expressions, mode, xMin, xMax, yMin, yMax, env, block.xMin, block.xMax, block.yMin, block.yMax) {
        plotData = null
        plotError = null
        // 节流/去抖：滑杆快速变化时取消上一轮并合并短时间内的重复采样。
        kotlinx.coroutines.delay(40)
        val result = runCatching {
            withTimeoutOrNull(1800) {
                withContext(Dispatchers.Default) {
                    computePlotData(block, mode, expressions, xMin, xMax, yMin, yMax, env)
                }
            }
        }.getOrNull()
        if (result == null) plotError = "采样超时、已取消或失败，请缩小范围或减少表达式" else plotData = result
    }
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
        if (block.title.isNotBlank()) Text(block.title, fontWeight = FontWeight.SemiBold)
        Surface(color = surfaceColor, shape = RoundedCornerShape(RmTheme.shapes.tiny.dp)) {
            val data = plotData
            if (data == null) {
                Box(modifier = Modifier.fillMaxWidth().height(190.dp).padding(RmSpace.Sm.value), contentAlignment = Alignment.Center) {
                    Text(plotError ?: "采样计算中…", style = MaterialTheme.typography.labelSmall, color = variant)
                }
            } else {
                Canvas(modifier = Modifier.fillMaxWidth().height(190.dp).padding(RmSpace.Sm.value)) {
                    val w = size.width; val h = size.height
                    val xSpan = (data.xRange.second - data.xRange.first).takeIf { it > 1e-12 } ?: 1.0
                    val ySpan = (data.yRange.second - data.yRange.first).takeIf { it > 1e-12 } ?: 1.0
                    // 等比例坐标系：x/y 每单位像素长度一致并居中，避免圆/相量/几何被拉伸。
                    val unitScale = min(w.toDouble() / xSpan, h.toDouble() / ySpan).toFloat()
                    val drawW = (xSpan * unitScale).toFloat()
                    val drawH = (ySpan * unitScale).toFloat()
                    val ox = (w - drawW) / 2f
                    val oy = (h - drawH) / 2f
                    fun sx(x: Double): Float = ox + ((x - data.xRange.first) / xSpan * drawW).toFloat()
                    fun sy(y: Double): Float = oy + ((data.yRange.second - y) / ySpan * drawH).toFloat()
                    val clipLeft = ox; val clipTop = oy; val clipRight = ox + drawW; val clipBottom = oy + drawH
                    // 网格与零轴
                    for (i in 0..4) {
                        val gx = clipLeft + drawW * i / 4f
                        val gy = clipTop + drawH * i / 4f
                        drawLine(grid.copy(alpha = 0.35f), Offset(gx, clipTop), Offset(gx, clipBottom), strokeWidth = 1f)
                        drawLine(grid.copy(alpha = 0.35f), Offset(clipLeft, gy), Offset(clipRight, gy), strokeWidth = 1f)
                    }
                    val axisX = sx(0.0); val axisY = sy(0.0)
                    if (axisX in clipLeft..clipRight) drawLine(grid, Offset(axisX, clipTop), Offset(axisX, clipBottom), strokeWidth = 1.5f)
                    if (axisY in clipTop..clipBottom) drawLine(grid, Offset(clipLeft, axisY), Offset(clipRight, axisY), strokeWidth = 1.5f)
                    // 刻度标签（最小/最大与 0 轴）
                    val tickTextSize = 9.dp.toPx()
                    val tickPaint = android.graphics.Paint().apply {
                        color = variant.toArgb()
                        textSize = tickTextSize
                        isAntiAlias = true
                    }
                    fun tick(value: Double): String = String.format(java.util.Locale.US, "%.3g", value)
                    drawContext.canvas.nativeCanvas.drawText(tick(data.xRange.first), clipLeft, (h - 1f).coerceAtLeast(clipBottom + 10.dp.toPx()), tickPaint)
                    drawContext.canvas.nativeCanvas.drawText(tick(data.xRange.second), (clipRight - 32.dp.toPx()).coerceAtLeast(clipLeft), (h - 1f).coerceAtLeast(clipBottom + 10.dp.toPx()), tickPaint)
                    drawContext.canvas.nativeCanvas.drawText(tick(data.yRange.second), 1f, (clipTop + 9.dp.toPx()).coerceAtMost(h), tickPaint)
                    drawContext.canvas.nativeCanvas.drawText(tick(data.yRange.first), 1f, (clipBottom - 1f).coerceAtMost(h), tickPaint)
                    clipRect(left = clipLeft, top = clipTop, right = clipRight, bottom = clipBottom) {
                        when (data.kind) {
                            "implicit", "contour" -> data.coordinateSegments.forEach { (_, segments) ->
                                segments.forEach { (a, b) ->
                                    drawLine(
                                        secondary,
                                        Offset(sx(a.first), sy(a.second)),
                                        Offset(sx(b.first), sy(b.second)),
                                        strokeWidth = 1.8f,
                                    )
                                }
                            }
                            "parametric", "polar" -> data.polylines.forEachIndexed { index, (_, pts) ->
                                val color = if (index % 2 == 0) primary else secondary
                                val path = Path()
                                var started = false
                                pts.forEach { (x, y) ->
                                    if (x.isFinite() && y.isFinite()) {
                                        val px = sx(x); val py = sy(y)
                                        if (!started) { path.moveTo(px, py); started = true } else path.lineTo(px, py)
                                    } else started = false
                                }
                                drawPath(path, color, style = Stroke(width = 2.2f))
                            }
                            "vector_field" -> {
                                val maxMag = data.vectors.maxOfOrNull { hypot(it.u, it.v) }?.takeIf { it > 0 } ?: 1.0
                                data.vectors.forEach { s ->
                                    val mag = hypot(s.u, s.v)
                                    if (mag > 0 && mag.isFinite()) {
                                        val x0 = sx(s.x); val y0 = sy(s.y)
                                        val len = 16.dp.toPx() * (mag / maxMag).toFloat()
                                        val dx = (s.u / mag * len).toFloat(); val dy = (-s.v / mag * len).toFloat()
                                        drawLine(secondary, Offset(x0, y0), Offset(x0 + dx, y0 + dy), strokeWidth = 1.8f)
                                        drawCircle(primary, radius = 1.6f, center = Offset(x0 + dx, y0 + dy))
                                    }
                                }
                            }
                            "surface3d" -> {
                                val gridData = data.surface
                                val flat = gridData.flatten().filterNotNull().filter { it.isFinite() }
                                val zMin = flat.minOrNull() ?: 0.0; val zMax = flat.maxOrNull() ?: 1.0
                                val zr = (zMax - zMin).takeIf { it > 1e-12 } ?: 1.0
                                val cols = gridData.firstOrNull()?.size?.coerceAtLeast(2) ?: 2
                                val rows = gridData.size.coerceAtLeast(2)
                                for (j in gridData.indices) for (i in gridData[j].indices) {
                                    val z = gridData[j][i] ?: continue
                                    if (!z.isFinite()) continue
                                    val px = clipLeft + drawW * (0.10f + 0.72f * i / (cols - 1) + 0.16f * j / (rows - 1))
                                    val py = clipTop + drawH * (0.86f - 0.68f * ((z - zMin) / zr).toFloat() / 2f + 0.16f * j / (rows - 1))
                                    val alpha = (0.30f + 0.70f * ((z - zMin) / zr).toFloat()).coerceIn(0.25f, 1f)
                                    drawCircle(primary.copy(alpha = alpha), radius = 2.2f, center = Offset(px, py))
                                }
                            }
                            else -> data.functionSegments.forEachIndexed { index, (_, segments) ->
                                val color = if (index % 2 == 0) primary else secondary
                                segments.forEach { seg ->
                                    val path = Path()
                                    var started = false
                                    seg.forEach { (x, y) ->
                                        val px = sx(x); val py = sy(y)
                                        if (!started) { path.moveTo(px, py); started = true } else path.lineTo(px, py)
                                    }
                                    if (started) drawPath(path, color, style = Stroke(width = 2.2f))
                                }
                            }
                        }
                    }
                }
            }
        }
        val labels = when (mode) {
            "function" -> expressions
            "parametric" -> listOf("参数曲线")
            "polar" -> listOf("极坐标 r=${expressions.firstOrNull().orEmpty()}")
            "implicit" -> listOf("隐函数 ${expressions.firstOrNull().orEmpty()}=0")
            "contour" -> listOf("等高线 ${expressions.firstOrNull().orEmpty()}=0")
            "vector_field" -> listOf("向量场")
            "surface3d" -> listOf("三维曲面 z=${expressions.firstOrNull().orEmpty()}")
            else -> emptyList()
        }
        if (labels.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
            ) {
                labels.forEachIndexed { index, label ->
                    val color = if (index % 2 == 0) primary else secondary
                    Text("— $label", style = MaterialTheme.typography.labelSmall, color = color)
                }
            }
        }
        val rangeText = plotData?.let { d ->
            "x ∈ [${String.format(java.util.Locale.US, "%.3g", d.xRange.first)}, ${String.format(java.util.Locale.US, "%.3g", d.xRange.second)}] · " +
                "y ∈ [${String.format(java.util.Locale.US, "%.3g", d.yRange.first)}, ${String.format(java.util.Locale.US, "%.3g", d.yRange.second)}]"
        }.orEmpty()
        Text(
            "后台本地确定性采样 · ${mode.uppercase()}" + if (rangeText.isNotBlank()) " · $rangeText" else "",
            style = MaterialTheme.typography.labelSmall,
            color = variant,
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


@Composable
private fun RichSvg(block: Rm4RichBlock) {
    val raw = block.svg.ifBlank { block.text }
    val sanitized = remember(raw) { Rm4SvgSanitizer.sanitize(raw) }
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
        if (block.title.isNotBlank()) Text(block.title, fontWeight = FontWeight.SemiBold)
        if (sanitized == null) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                shape = RoundedCornerShape(RmTheme.shapes.tiny.dp),
            ) {
                Text(
                    "SVG 未通过安全校验或无法解析，已降级为文本。",
                    modifier = Modifier.padding(RmSpace.Md.value),
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        } else {
            val context = LocalContext.current
            val model = remember(sanitized) {
                ImageRequest.Builder(context)
                    .data(sanitized.toByteArray(Charsets.UTF_8))
                    .build()
            }
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(RmTheme.shapes.tiny.dp),
            ) {
                AsyncImage(
                    model = model,
                    contentDescription = block.caption.ifBlank { block.title.ifBlank { "SVG 示意图" } },
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 360.dp)
                        .padding(RmSpace.Sm.value),
                )
            }
            if (block.caption.isNotBlank()) {
                Text(block.caption, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun ParameterSliders(
    specs: List<Rm4Parameter>,
    values: Map<String, Double>,
    onChange: (String, Double) -> Unit,
    unitOf: (String) -> String = { "" },
) {
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
        specs.forEach { spec ->
            val value = values[spec.name] ?: spec.default
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${spec.name} = ${formatRm4Number(value)}${unitOf(spec.name)}", style = MaterialTheme.typography.labelMedium)
            }
            Slider(
                value = value.toFloat().coerceIn(spec.min.toFloat(), spec.max.toFloat()),
                onValueChange = { raw ->
                    val stepped = if (spec.step > 0) {
                        (Math.round(raw / spec.step) * spec.step).coerceIn(spec.min, spec.max)
                    } else raw.toDouble().coerceIn(spec.min, spec.max)
                    onChange(spec.name, stepped)
                },
                valueRange = spec.min.toFloat()..spec.max.toFloat(),
            )
        }
    }
}

private fun formatRm4Number(value: Double): String = when {
    !value.isFinite() -> "—"
    abs(value) >= 1000 || (abs(value) in 0.0001..0.001) -> "%.3g".format(value)
    abs(value) >= 100 -> "%.1f".format(value)
    abs(value) >= 1 -> "%.2f".format(value)
    else -> "%.4f".format(value)
}

private fun abs(value: Double): Double = kotlin.math.abs(value)

@Composable
private fun RichPowerConverter(block: Rm4RichBlock) {
    val topology = remember(block.kind) {
        Rm4PowerTopology.from(block.kind) ?: Rm4PowerTopology.BUCK
    }
    val fallbackSpecs = remember(topology) {
        buildList {
            add(Rm4Parameter("Vin", 1.0, 100.0, 12.0, 1.0))
            add(Rm4Parameter("D", 0.05, if (topology == Rm4PowerTopology.HALF_BRIDGE || topology == Rm4PowerTopology.FULL_BRIDGE) 0.45 else 0.95, 0.4, 0.05))
            add(Rm4Parameter("R", 1.0, 1000.0, 10.0, 1.0))
            add(Rm4Parameter("L", 0.01, 100.0, 0.1, 0.01))
            add(Rm4Parameter("C", 1.0, 10_000.0, 100.0, 1.0))
            add(Rm4Parameter("f", 1.0, 1_000.0, 50.0, 1.0))
            if (topology == Rm4PowerTopology.FORWARD || topology == Rm4PowerTopology.FLYBACK ||
                topology == Rm4PowerTopology.HALF_BRIDGE || topology == Rm4PowerTopology.FULL_BRIDGE
            ) {
                add(Rm4Parameter("n", 0.1, 10.0, 1.0, 0.1))
            }
        }
    }
    val specs = block.parameters.ifEmpty { fallbackSpecs }
    var values by remember(block) { mutableStateOf(specs.associate { it.name to it.default }) }
    val params = Rm4PowerParams.fromMap(values)
    val result = remember(topology, params) { Rm4PowerConverterEngine.evaluate(topology, params) }
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.tertiary
    val grid = MaterialTheme.colorScheme.outlineVariant

    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
        if (block.title.isNotBlank()) Text(block.title, fontWeight = FontWeight.SemiBold)
        ParameterSliders(
            specs = specs,
            values = values,
            onChange = { name, value -> values = values + (name to value) },
            unitOf = { name ->
                when (name) {
                    "Vin", "V" -> " V"
                    "R" -> " Ω"
                    "L" -> " mH"
                    "C" -> " µF"
                    "f" -> " kHz"
                    "n" -> " (Ns/Np)"
                    else -> ""
                }
            },
        )
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(RmTheme.shapes.tiny.dp),
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(132.dp)
                    .padding(RmSpace.Sm.value),
            ) {
                drawPowerSchematic(topology, primary, secondary, grid)
            }
        }
        val symbol = if (result.outputVoltage < 0) "−" else ""
        Text(
            "${topology.wireName.uppercase()} · Vout = ${symbol}${formatRm4Number(abs(result.outputVoltage))} V · Iout = ${formatRm4Number(result.outputCurrent)} A · IL(avg) = ${formatRm4Number(result.inductorCurrentAvg)} A",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            "ΔIL = ${formatRm4Number(result.inductorRipplePp)} A · ΔVout = ${formatRm4Number(result.outputVoltageRipplePp)} V · D = ${formatRm4Number(result.duty)}" +
                if (result.ccm) " · 理想 CCM" else " · 接近/进入 DCM，CCM 公式仅供估算",
            style = MaterialTheme.typography.labelSmall,
            color = if (result.ccm) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
        )
        if (result.stages.isNotEmpty()) {
            Text(
                result.stages.joinToString("  |  ") { "${it.phase}（${formatRm4Number(it.durationFraction)}T）：${it.currentPath}" },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text("电感电流（上）与开关节点电压（下），开关周期内实时计算", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Rm4WaveCanvas(samples = result.samplesInductorCurrent, primary = primary, grid = grid)
        Rm4WaveCanvas(samples = result.samplesSwitchNode, primary = secondary, grid = grid)
    }
}

private fun DrawScope.drawPowerSchematic(
    topology: Rm4PowerTopology,
    primary: Color,
    secondary: Color,
    grid: Color,
) {
    val w = size.width
    val h = size.height
    val left = w * 0.12f
    val right = w * 0.88f
    val top = h * 0.30f
    val bottom = h * 0.80f
    val stroke = max(2f, h * 0.022f)
    val paint = android.graphics.Paint().apply {
        color = secondary.toArgb()
        textSize = h * 0.14f
        isAntiAlias = true
    }
    fun label(text: String, x: Float, y: Float) {
        drawContext.canvas.nativeCanvas.drawText(text, x, y, paint)
    }
    fun wire(x1: Float, x2: Float, y: Float = top, color: Color = grid) {
        drawLine(color, Offset(x1, y), Offset(x2, y), strokeWidth = stroke)
    }
    fun source() {
        val mid = (top + bottom) / 2f
        val radius = h * 0.12f
        drawLine(grid, Offset(left, top), Offset(left, mid - radius), strokeWidth = stroke)
        drawLine(grid, Offset(left, mid + radius), Offset(left, bottom), strokeWidth = stroke)
        drawCircle(primary, radius = radius, center = Offset(left, mid), style = Stroke(width = stroke))
        label("Vin", left - w * 0.10f, top - h * 0.08f)
    }
    fun switchNode(x: Float) {
        drawLine(primary, Offset(x, top), Offset(x, bottom), strokeWidth = stroke)
        drawLine(primary, Offset(x - w * 0.025f, top), Offset(x + w * 0.025f, top - h * 0.10f), strokeWidth = stroke * 1.4f)
        label("S", x + w * 0.025f, top + h * 0.14f)
    }
    fun inductor(x1: Float, x2: Float) {
        val radius = (x2 - x1) / 8f
        for (coil in 0 until 4) {
            drawArc(
                color = secondary,
                startAngle = 180f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = Offset(x1 + coil * 2 * radius, top - radius),
                size = Size(2 * radius, 2 * radius),
                style = Stroke(width = stroke),
            )
        }
        label("L", (x1 + x2) / 2f - w * 0.015f, top - h * 0.16f)
    }
    fun diodeVertical(x: Float) {
        drawLine(grid, Offset(x, top), Offset(x, bottom), strokeWidth = stroke)
        val half = w * 0.025f
        val cy = (top + bottom) / 2f
        val path = Path().apply {
            moveTo(x - half, cy - half)
            lineTo(x + half, cy - half)
            lineTo(x, cy + half)
            close()
        }
        drawPath(path, secondary)
        drawLine(secondary, Offset(x - half, cy - half), Offset(x + half, cy - half), strokeWidth = stroke)
        label("D", x + w * 0.03f, cy + h * 0.06f)
    }
    fun diodeHorizontal(x1: Float, x2: Float) {
        val cy = top
        val mid = (x1 + x2) / 2f
        val half = w * 0.024f
        val path = Path().apply {
            moveTo(mid - half, cy - half)
            lineTo(mid - half, cy + half)
            lineTo(mid + half, cy)
            close()
        }
        drawPath(path, secondary)
        drawLine(secondary, Offset(mid + half, cy - half), Offset(mid + half, cy + half), strokeWidth = stroke)
        label("D", mid - w * 0.012f, top - h * 0.15f)
    }
    fun capacitorLoad(x: Float) {
        val plate = w * 0.035f
        val mid = (top + bottom) / 2f
        drawLine(grid, Offset(x, top), Offset(x, mid - h * 0.035f), strokeWidth = stroke)
        drawLine(grid, Offset(x, mid + h * 0.035f), Offset(x, bottom), strokeWidth = stroke)
        drawLine(secondary, Offset(x - plate, mid - h * 0.035f), Offset(x + plate, mid - h * 0.035f), strokeWidth = stroke * 1.5f)
        drawLine(secondary, Offset(x - plate, mid + h * 0.035f), Offset(x + plate, mid + h * 0.035f), strokeWidth = stroke * 1.5f)
        label("C", x + w * 0.045f, mid)
    }
    fun loadResistor(x: Float) {
        val cy = (top + bottom) / 2f
        val amp = w * 0.022f
        val height = h * 0.24f
        val path = Path().apply {
            moveTo(x, cy - height / 2f)
            val steps = 6
            for (step in 0..steps) {
                val y = cy - height / 2f + height * step / steps
                lineTo(x + if (step % 2 == 0) -amp else amp, y)
            }
            lineTo(x, cy + height / 2f)
        }
        drawLine(grid, Offset(x, top), Offset(x, cy - height / 2f), strokeWidth = stroke)
        drawLine(grid, Offset(x, cy + height / 2f), Offset(x, bottom), strokeWidth = stroke)
        drawPath(path, primary, style = Stroke(width = stroke))
        label("R", x + w * 0.035f, cy)
    }

    // 公共：输入源与底部回路导线
    source()
    drawLine(grid, Offset(left, bottom), Offset(right, bottom), strokeWidth = stroke)
    when (topology) {
        Rm4PowerTopology.BUCK -> {
            val swX = left + (right - left) * 0.30f
            val l1 = left + (right - left) * 0.42f
            val l2 = left + (right - left) * 0.62f
            wire(left, swX - w * 0.025f)
            drawLine(primary, Offset(swX - w * 0.025f, top), Offset(swX + w * 0.025f, top - h * 0.10f), strokeWidth = stroke * 1.4f)
            wire(swX + w * 0.025f, l1)
            label("S", swX, top + h * 0.18f)
            inductor(l1, l2)
            wire(l2, right)
            diodeVertical(swX)
            capacitorLoad(right - w * 0.10f)
            loadResistor(right)
        }
        Rm4PowerTopology.BOOST -> {
            val l1 = left + (right - left) * 0.20f
            val l2 = left + (right - left) * 0.42f
            val switchX = l2
            val d1 = left + (right - left) * 0.58f
            val d2 = left + (right - left) * 0.78f
            wire(left, l1)
            inductor(l1, l2)
            wire(l2, d1)
            diodeHorizontal(d1, d2)
            wire(d2, right)
            switchNode(switchX)
            capacitorLoad(right - w * 0.10f)
            loadResistor(right)
        }
        Rm4PowerTopology.BUCK_BOOST -> {
            val l1 = left + (right - left) * 0.20f
            val l2 = left + (right - left) * 0.42f
            val switchX = l2
            wire(left, l1)
            inductor(l1, l2)
            switchNode(switchX)
            // 反相输出：二极管从开关节点指向输出负端，负载回到参考地。
            diodeVertical(switchX + (right - switchX) * 0.35f)
            capacitorLoad(right - w * 0.10f)
            loadResistor(right)
            label("−", right + w * 0.06f, top + h * 0.08f)
        }
        Rm4PowerTopology.FORWARD, Rm4PowerTopology.FLYBACK,
        Rm4PowerTopology.HALF_BRIDGE, Rm4PowerTopology.FULL_BRIDGE -> {
            // 隔离拓扑简化示意：原边开关/绕组 → 变压器隔离 → 副边整流/滤波/负载。
            val swX = left + (right - left) * 0.26f
            val t1 = left + (right - left) * 0.40f
            val t2 = left + (right - left) * 0.56f
            val l1 = left + (right - left) * 0.64f
            val l2 = left + (right - left) * 0.78f
            wire(left, swX - w * 0.025f)
            switchNode(swX)
            wire(swX + w * 0.025f, t1)
            drawLine(primary, Offset(t1, top), Offset(t1, bottom), strokeWidth = stroke)
            drawLine(secondary, Offset(t2, top), Offset(t2, bottom), strokeWidth = stroke)
            label("T", (t1 + t2) / 2f - w * 0.015f, top - h * 0.10f)
            wire(t2, l1)
            inductor(l1, l2)
            wire(l2, right)
            diodeVertical(swX + (right - swX) * 0.22f)
            capacitorLoad(right - w * 0.10f)
            loadResistor(right)
            label(topology.wireName.uppercase(), left, bottom + h * 0.16f)
        }
    }
}

@Composable
private fun RichCircuit(block: Rm4RichBlock) {
    val topology = remember(block.kind) { Rm4CircuitTopology.from(block.kind.ifBlank { "series_rlc" }) ?: Rm4CircuitTopology.SERIES_RLC }
    val fallbackSpecs = remember(topology) {
        buildList {
            add(Rm4Parameter("R", 1.0, 10_000.0, 100.0, 1.0))
            if (topology != Rm4CircuitTopology.SERIES_R) add(Rm4Parameter("L", 0.0, 10_000.0, 100.0, 1.0))
            if (topology in setOf(Rm4CircuitTopology.SERIES_RC, Rm4CircuitTopology.SERIES_RLC, Rm4CircuitTopology.PARALLEL_RLC)) {
                add(Rm4Parameter("C", 0.01, 10_000.0, 10.0, 0.1))
            }
            add(Rm4Parameter("V", 0.1, 1_000.0, 10.0, 0.1))
            add(Rm4Parameter("f", 1.0, 10_000.0, 50.0, 1.0))
        }
    }
    val specs = block.parameters.ifEmpty { fallbackSpecs }
    var values by remember(block) { mutableStateOf(specs.associate { it.name to it.default }) }
    val params = Rm4CircuitParams.fromMap(values)
    val result = remember(topology, params) { Rm4CircuitEngine.evaluate(topology, params) }
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.tertiary
    val grid = MaterialTheme.colorScheme.outlineVariant

    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
        if (block.title.isNotBlank()) Text(block.title, fontWeight = FontWeight.SemiBold)
        ParameterSliders(
            specs = specs,
            values = values,
            onChange = { name, value -> values = values + (name to value) },
            unitOf = { name -> circuitUnit(name) },
        )
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(RmTheme.shapes.tiny.dp),
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(120.dp)
                    .padding(RmSpace.Sm.value),
            ) {
                val left = 12.dp.toPx()
                val right = size.width - 12.dp.toPx()
                val top = 18.dp.toPx()
                val bottom = size.height - 18.dp.toPx()
                val mid = (top + bottom) / 2f
                val stroke = Stroke(width = 2.dp.toPx())
                if (topology == Rm4CircuitTopology.PARALLEL_RLC) {
                    val rows = 3
                    for (row in 0 until rows) {
                        val y = top + (bottom - top) * row / (rows - 1)
                        drawLine(grid, Offset(left, y), Offset(right, y), strokeWidth = stroke.width)
                    }
                    drawLine(grid, Offset(left, top), Offset(left, bottom), strokeWidth = stroke.width)
                    drawLine(grid, Offset(right, top), Offset(right, bottom), strokeWidth = stroke.width)
                    drawLine(primary, Offset(left, top), Offset(left, bottom), strokeWidth = stroke.width)
                } else {
                    drawRect(color = grid, topLeft = Offset(left, top), size = Size(right - left, bottom - top), style = stroke)
                    val elements = buildList {
                        add("R")
                        when (topology) {
                            Rm4CircuitTopology.SERIES_RL, Rm4CircuitTopology.SERIES_RLC, Rm4CircuitTopology.PARALLEL_RLC -> add("L")
                            else -> Unit
                        }
                        when (topology) {
                            Rm4CircuitTopology.SERIES_RC, Rm4CircuitTopology.SERIES_RLC, Rm4CircuitTopology.PARALLEL_RLC -> add("C")
                            else -> Unit
                        }
                    }
                    val slot = (right - left) / (elements.size + 1)
                    elements.forEachIndexed { index, element ->
                        val cx = left + slot * (index + 1)
                        when (element) {
                            "R" -> {
                                val path = Path()
                                val width = 26.dp.toPx()
                                val amp = 8.dp.toPx()
                                path.moveTo(cx - width / 2, top)
                                val steps = 6
                                for (step in 0..steps) {
                                    path.lineTo(cx - width / 2 + width * step / steps, top + if (step % 2 == 0) -amp else amp)
                                }
                                path.lineTo(cx + width / 2, top)
                                drawPath(path, primary, style = stroke)
                            }
                            "L" -> {
                                val radius = 5.dp.toPx()
                                for (coil in 0 until 4) {
                                    drawArc(
                                        color = secondary,
                                        startAngle = 180f,
                                        sweepAngle = 180f,
                                        useCenter = false,
                                        topLeft = Offset(cx - 2 * radius + coil * 2 * radius, top - radius),
                                        size = Size(2 * radius, 2 * radius),
                                        style = stroke,
                                    )
                                }
                            }
                            "C" -> {
                                drawLine(secondary, Offset(cx, top), Offset(cx, top - 12.dp.toPx()), strokeWidth = stroke.width)
                                drawLine(secondary, Offset(cx, top + 12.dp.toPx()), Offset(cx, top), strokeWidth = stroke.width)
                                drawLine(secondary, Offset(cx - 10.dp.toPx(), top - 4.dp.toPx()), Offset(cx + 10.dp.toPx(), top - 4.dp.toPx()), strokeWidth = stroke.width)
                                drawLine(secondary, Offset(cx - 10.dp.toPx(), top + 4.dp.toPx()), Offset(cx + 10.dp.toPx(), top + 4.dp.toPx()), strokeWidth = stroke.width)
                            }
                        }
                    }
                    drawCircle(primary, radius = 9.dp.toPx(), center = Offset(left, mid), style = stroke)
                    drawLine(primary, Offset(left - 4.dp.toPx(), mid), Offset(left + 4.dp.toPx(), mid), strokeWidth = stroke.width)
                }
            }
        }
        Rm4WaveCanvas(samples = result.samplesV, secondarySamples = result.samplesI, primary = primary, secondary = secondary, grid = grid)
        Text(
            "Z = ${formatRm4Number(result.impedance)} Ω · I = ${formatRm4Number(result.currentRms)} A · φ = ${formatRm4Number(result.phaseDeg)}°" +
                (result.resonantHz?.let { " · f₀ = ${formatRm4Number(it)} Hz" } ?: ""),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text("蓝：电压波形  绿：电流波形（本地确定性计算，不调用模型）", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun circuitUnit(name: String): String = when (name) {
    "R" -> " Ω"
    "L" -> " mH"
    "C" -> " µF"
    "V" -> " V"
    "f" -> " Hz"
    else -> ""
}

@Composable
private fun Rm4WaveCanvas(
    samples: List<Double>,
    modifier: Modifier = Modifier,
    secondarySamples: List<Double>? = null,
    primary: Color = MaterialTheme.colorScheme.primary,
    secondary: Color = MaterialTheme.colorScheme.tertiary,
    grid: Color = MaterialTheme.colorScheme.outlineVariant,
) {
    val resolvedPrimary = if (primary == Color.Unspecified) MaterialTheme.colorScheme.primary else primary
    val resolvedSecondary = if (secondary == Color.Unspecified) MaterialTheme.colorScheme.tertiary else secondary
    val resolvedGrid = if (grid == Color.Unspecified) MaterialTheme.colorScheme.outlineVariant else grid
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(110.dp)
            .padding(vertical = RmSpace.Xs.value),
    ) {
        val top = 6.dp.toPx()
        val bottom = size.height - 6.dp.toPx()
        val pad = 8.dp.toPx()
        val left = pad
        val right = size.width - pad
        drawLine(resolvedGrid, Offset(left, (top + bottom) / 2f), Offset(right, (top + bottom) / 2f), strokeWidth = 1.dp.toPx())
        val maxAbs = max(0.0001, max(samples.maxOfOrNull { abs(it) } ?: 1.0, secondarySamples?.maxOfOrNull { abs(it) } ?: 1.0))
        fun drawSamples(data: List<Double>, color: Color) {
            if (data.size < 2) return
            val path = Path()
            data.forEachIndexed { index, value ->
                val x = left + (right - left) * index / (data.size - 1)
                val y = (top + bottom) / 2f - (value / maxAbs * (bottom - top) / 2f).toFloat()
                if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, color, style = Stroke(width = 2.dp.toPx()))
        }
        drawSamples(samples, resolvedPrimary)
        secondarySamples?.let { drawSamples(it, resolvedSecondary) }
    }
}

@Composable
private fun RichWaveform(block: Rm4RichBlock) {
    val kind = remember(block.kind) { Rm4SignalKind.from(block.kind.ifBlank { "sine" }) ?: Rm4SignalKind.SINE }
    val fallback = remember(kind) {
        buildList {
            add(Rm4Parameter("amplitude", 0.0, 10.0, 1.0, 0.1))
            add(Rm4Parameter("frequency", 0.1, 100.0, 1.0, 0.1))
            if (kind == Rm4SignalKind.PWM) add(Rm4Parameter("duty", 0.05, 0.95, 0.5, 0.05))
            add(Rm4Parameter("phase", -180.0, 180.0, 0.0, 5.0))
        }
    }
    val specs = block.parameters.ifEmpty { fallback }
    var values by remember(block) { mutableStateOf(specs.associate { it.name to it.default }) }
    val params = Rm4WaveParams(
        amplitude = values["amplitude"] ?: values["A"] ?: 1.0,
        frequencyHz = values["frequency"] ?: values["f"] ?: 1.0,
        duty = values["duty"] ?: 0.5,
        phaseDeg = values["phase"] ?: 0.0,
    )
    val result = remember(kind, params) { Rm4WaveformEngine.generate(kind, params) }

    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
        if (block.title.isNotBlank()) Text(block.title, fontWeight = FontWeight.SemiBold)
        ParameterSliders(
            specs = specs,
            values = values,
            onChange = { name, value -> values = values + (name to value) },
            unitOf = { name ->
                when (name) {
                    "frequency", "f" -> " Hz"
                    "phase" -> "°"
                    "duty" -> ""
                    else -> ""
                }
            },
        )
        Rm4WaveCanvas(samples = result.samples)
        Text(
            "${kind.wireName} · peak = ${formatRm4Number(result.peak)} · RMS = ${formatRm4Number(result.rms)} · T = ${formatRm4Number(result.periodSeconds * 1000.0)} ms",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun RichSimulator(block: Rm4RichBlock) {
    val kind = remember(block.kind) { block.kind.ifBlank { "projectile" }.lowercase().replace('-', '_') }
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
        if (block.title.isNotBlank()) Text(block.title, fontWeight = FontWeight.SemiBold)
        when (kind) {
            "ohm" -> {
                val fallback = remember {
                    listOf(
                        Rm4Parameter("voltage", 1.0, 240.0, 12.0, 1.0),
                        Rm4Parameter("resistance", 1.0, 10_000.0, 100.0, 1.0),
                    )
                }
                val specs = block.parameters.ifEmpty { fallback }
                var values by remember(block) { mutableStateOf(specs.associate { it.name to it.default }) }
                val result = remember(values) {
                    Rm4SimulatorEngine.ohm(values["voltage"] ?: values["V"] ?: 12.0, values["resistance"] ?: values["R"] ?: 100.0)
                }
                ParameterSliders(specs, values, { name, value -> values = values + (name to value) })
                Text(
                    "I = ${formatRm4Number(result.current)} A · P = ${formatRm4Number(result.power)} W（欧姆定律 P=UI=I²R）",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            "quadratic" -> {
                val fallback = remember {
                    listOf(
                        Rm4Parameter("a", -5.0, 5.0, 1.0, 0.1),
                        Rm4Parameter("b", -10.0, 10.0, 0.0, 0.5),
                        Rm4Parameter("c", -10.0, 10.0, 0.0, 0.5),
                    )
                }
                val specs = block.parameters.ifEmpty { fallback }
                var values by remember(block) { mutableStateOf(specs.associate { it.name to it.default }) }
                val points = remember(values) {
                    Rm4SimulatorEngine.quadratic(values["a"] ?: 1.0, values["b"] ?: 0.0, values["c"] ?: 0.0)
                }
                ParameterSliders(specs, values, { name, value -> values = values + (name to value) })
                Rm4WaveCanvas(samples = points.map { it.second })
                Text("y = ax² + bx + c，拖动滑块实时更新图像。", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> {
                val fallback = remember {
                    listOf(
                        Rm4Parameter("v0", 1.0, 80.0, 20.0, 0.5),
                        Rm4Parameter("angle", 5.0, 85.0, 45.0, 1.0),
                        Rm4Parameter("gravity", 1.0, 20.0, 9.8, 0.1),
                    )
                }
                val specs = block.parameters.ifEmpty { fallback }
                var values by remember(block) { mutableStateOf(specs.associate { it.name to it.default }) }
                val result = remember(values) {
                    Rm4SimulatorEngine.projectile(
                        v0 = values["v0"] ?: values["speed"] ?: 20.0,
                        angleDeg = values["angle"] ?: 45.0,
                        gravity = values["gravity"] ?: values["g"] ?: 9.8,
                    )
                }
                ParameterSliders(
                    specs = specs,
                    values = values,
                    onChange = { name, value -> values = values + (name to value) },
                    unitOf = { name -> when (name) { "v0", "speed" -> " m/s"; "angle" -> "°"; "gravity", "g" -> " m/s²"; else -> "" } },
                )
                Rm4WaveCanvas(samples = result.trajectory.map { it.second })
                Text(
                    "射程 = ${formatRm4Number(result.range)} m · 最大高度 = ${formatRm4Number(result.maxHeight)} m · 飞行时间 = ${formatRm4Number(result.flightTime)} s",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
