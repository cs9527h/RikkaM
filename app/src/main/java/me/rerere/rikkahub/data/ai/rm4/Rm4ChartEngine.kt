package me.rerere.rikkahub.data.ai.rm4

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlin.math.abs
import kotlin.math.pow

/**
 * 通用图表配色与数据引擎（与 Material 动态主题解耦）。
 *
 * - 固定浅色/深色调色板，避免 dynamicColor 变化导致系列颜色对比度不足或彼此接近；
 * - 模型指定颜色统一经过格式、对比度、重复度校验，失败项回退到安全调色板；
 * - 饼图/环形图多系列扁平化，修复多系列只绘制第一组导致整圆单色；
 * - 进度图由本地求值/比例计算完成，不依赖 AI 工具调用。
 */
data class Rm4ChartColorIssue(val index: Int, val raw: String, val reason: String)
data class Rm4ChartColors(val colors: List<Color>, val issues: List<Rm4ChartColorIssue> = emptyList(), val usedFallback: Boolean = false)

data class Rm4ChartSlice(val label: String, val value: Double, val requestedColor: String = "")

data class Rm4ProgressData(
    val completed: Double = 0.0,
    val total: Double = 100.0,
    val remaining: Double = 100.0,
    val fraction: Double = 0.0,
    val percent: Double = 0.0,
    val statusLabel: String = "",
    val unit: String = "",
    val error: String = "",
)

object Rm4ChartPalette {
    const val MIN_CONTRAST = 3.0
    const val MIN_DELTA_E = 12.0

    // 8 色经过对比度与 CIE Lab 色差筛选：浅色背景最低对比度 4.76、最小色差 27.1；
    // 深色背景最低对比度 6.72、最小色差 31.2。
    private val lightBase = listOf(
        "#1D4ED8", "#B91C1C", "#047857", "#B45309",
        "#6D28D9", "#0E7490", "#BE185D", "#4D7C0F",
    )
    private val darkBase = listOf(
        "#60A5FA", "#F87171", "#34D399", "#FBBF24",
        "#A78BFA", "#22D3EE", "#F472B6", "#A3E635",
    )
    private val namedColors = mapOf(
        "blue" to "#1D4ED8", "red" to "#B91C1C", "green" to "#047857", "orange" to "#B45309",
        "purple" to "#6D28D9", "cyan" to "#0E7490", "pink" to "#BE185D", "olive" to "#4D7C0F",
        "yellow" to "#B45309", "teal" to "#047857", "gray" to "#475569", "grey" to "#475569",
        "indigo" to "#6D28D9", "brown" to "#B45309", "magenta" to "#BE185D", "lime" to "#4D7C0F",
    )

    fun lightPalette(): List<Color> = lightBase.map { parse(it) ?: Color.Gray }

    fun darkPalette(): List<Color> = darkBase.map { parse(it) ?: Color.Gray }

    fun palette(dark: Boolean): List<Color> = if (dark) darkPalette() else lightPalette()

    /** 解析 #RGB、#RRGGBB、rgb(r,g,b) 与常用颜色名；不接受透明色或非法字符串。 */
    fun parse(raw: String): Color? {
        val input = raw.trim().lowercase()
        if (input.isEmpty()) return null
        val hex = (namedColors[input] ?: input).lowercase()
        if (hex.startsWith("#")) {
            val digits = hex.substring(1)
            return when (digits.length) {
                3 -> {
                    if (!digits.all { it in '0'..'9' || it in 'a'..'f' }) return null
                    val expanded = digits.map { "$it$it" }.joinToString("")
                    parseHex6(expanded)
                }
                6 -> parseHex6(digits)
                else -> null
            }
        }
        val rgb = Regex("^rgb\\s*\\(\\s*(\\d{1,3})\\s*,\\s*(\\d{1,3})\\s*,\\s*(\\d{1,3})\\s*\\)$").find(input)
        if (rgb != null) {
            val values = rgb.groupValues.drop(1).map { it.toIntOrNull() ?: return null }
            if (values.any { it !in 0..255 }) return null
            return Color(values[0] / 255f, values[1] / 255f, values[2] / 255f, 1f)
        }
        return null
    }

    private fun parseHex6(digits: String): Color? {
        if (digits.length != 6 || !digits.all { it in '0'..'9' || it in 'a'..'f' }) return null
        val value = digits.toLongOrNull(16) ?: return null
        return Color(0xFF000000L or value)
    }

    fun contrastRatio(a: Color, b: Color): Double {
        val l1 = a.luminance().toDouble()
        val l2 = b.luminance().toDouble()
        val hi = maxOf(l1, l2)
        val lo = minOf(l1, l2)
        return (hi + 0.05) / (lo + 0.05)
    }

    fun deltaE(a: Color, b: Color): Double {
        val (l1, a1, b1) = lab(a)
        val (l2, a2, b2) = lab(b)
        return kotlin.math.sqrt((l1 - l2) * (l1 - l2) + (a1 - a2) * (a1 - a2) + (b1 - b2) * (b1 - b2))
    }

    private fun lab(color: Color): Triple<Double, Double, Double> {
        fun linear(c: Float): Double = if (c <= 0.04045f) c / 12.92 else ((c + 0.055f) / 1.055f).toDouble().pow(2.4)
        val r = linear(color.red)
        val g = linear(color.green)
        val b = linear(color.blue)
        val x = (r * 0.4124 + g * 0.3576 + b * 0.1805) / 0.95047
        val y = (r * 0.2126 + g * 0.7152 + b * 0.0722)
        val z = (r * 0.0193 + g * 0.1192 + b * 0.9505) / 1.08883
        fun f(t: Double): Double = if (t > 0.008856) t.pow(1.0 / 3.0) else 7.787 * t + 16.0 / 116.0
        val fx = f(x); val fy = f(y); val fz = f(z)
        return Triple(116.0 * fy - 16.0, 500.0 * (fx - fy), 200.0 * (fy - fz))
    }

    private fun blend(a: Color, b: Color, t: Float): Color = Color(
        red = a.red + (b.red - a.red) * t,
        green = a.green + (b.green - a.green) * t,
        blue = a.blue + (b.blue - a.blue) * t,
        alpha = 1f,
    )

    /**
     * 按顺序解析模型颜色：非法/低对比度/重复颜色会被记录并回退到固定调色板，
     * 保证输出颜色数量与数据项数量一致且相互可区分。
     */
    fun resolve(
        requested: List<String>,
        count: Int,
        dark: Boolean,
        background: Color,
    ): Rm4ChartColors {
        if (count <= 0) return Rm4ChartColors(emptyList())
        val base = palette(dark)
        val selected = arrayOfNulls<Color>(count)
        val issues = mutableListOf<Rm4ChartColorIssue>()
        val effectiveBackground = background
        requested.take(count).forEachIndexed { index, raw ->
            if (raw.isBlank()) return@forEachIndexed
            val parsed = parse(raw)
            if (parsed == null) {
                issues += Rm4ChartColorIssue(index, raw, "颜色格式无效")
                return@forEachIndexed
            }
            val contrast = contrastRatio(parsed, effectiveBackground)
            if (contrast < MIN_CONTRAST) {
                issues += Rm4ChartColorIssue(index, raw, "与背景对比度不足 ${"%.2f".format(contrast)}")
                return@forEachIndexed
            }
            val duplicate = selected.asSequence().take(index).filterNotNull().firstOrNull { deltaE(it, parsed) < MIN_DELTA_E }
            if (duplicate != null) {
                issues += Rm4ChartColorIssue(index, raw, "与其他系列颜色过于接近")
                return@forEachIndexed
            }
            selected[index] = parsed
        }
        var usedFallback = false
        for (index in 0 until count) {
            if (selected[index] != null) continue
            usedFallback = true
            val existing = selected.asSequence().filterNotNull()
            var candidate = base[index % base.size]
            var attempts = 0
            while (existing.any { deltaE(it, candidate) < MIN_DELTA_E } || contrastRatio(candidate, effectiveBackground) < MIN_CONTRAST) {
                attempts++
                val seed = base[(index + attempts) % base.size]
                candidate = when {
                    attempts % 3 == 1 -> blend(seed, if (dark) Color.White else Color.Black, 0.20f)
                    attempts % 3 == 2 -> blend(seed, if (dark) Color.Black else Color.White, 0.16f)
                    else -> seed
                }
                if (attempts > 24) {
                    // A custom surface can invalidate the whole theme palette.
                    if (contrastRatio(candidate, background) < MIN_CONTRAST) {
                        candidate = listOf(Color.Black, Color.White).maxBy { contrastRatio(it, background) }
                    }
                    break
                }
            }
            selected[index] = candidate
        }
        return Rm4ChartColors(selected.map { it ?: base.first() }, issues, usedFallback)
    }

    fun distinctCount(colors: List<Color>): Int {
        val out = mutableListOf<Color>()
        colors.forEach { color -> if (out.none { it == color }) out += color }
        return out.size
    }
}


data class Rm4ChartAxisAssignment(
    val leftIndices: List<Int>,
    val rightIndices: List<Int>,
    val rightAxisLabel: String = "",
    val rightAxisUnit: String = "",
) {
    val hasRightAxis: Boolean get() = rightIndices.isNotEmpty() && leftIndices.isNotEmpty()
}

data class Rm4ChartLegendItem(
    val label: String,
    val unit: String,
    val axis: String,
    val colorIndex: Int,
)

object Rm4ChartSemantics {
    /**
     * 决定每个系列落在左轴还是右轴：
     * - 显式 axis=right 或 axis=auto 且单位与主轴不同 -> 右轴；
     * - 其他 -> 左轴；只有一个系列时始终左轴，避免无意义的双轴外观。
     * 只变换显示刻度，不修改任何原始数值。
     */
    fun axisAssignment(block: Rm4RichBlock): Rm4ChartAxisAssignment {
        if (block.series.size <= 1) {
            return Rm4ChartAxisAssignment(leftIndices = block.series.indices.toList(), rightIndices = emptyList())
        }
        val leftUnit = block.yUnit.trim()
        val right = mutableListOf<Int>()
        val left = mutableListOf<Int>()
        block.series.forEachIndexed { index, series ->
            val axis = series.axis.trim().lowercase()
            val differentUnit = series.unit.trim().isNotBlank() && leftUnit.isNotBlank() &&
                !series.unit.trim().equals(leftUnit, ignoreCase = true)
            val goesRight = axis == "right" || (axis == "auto" && differentUnit)
            if (goesRight) right += index else left += index
        }
        // 若全部被分到右轴，保持首个系列在左轴，形成真实双轴比较。
        if (left.isEmpty()) {
            left += right.removeAt(0)
        }
        val rightUnit = right.firstOrNull()?.let { block.series.getOrNull(it)?.unit?.trim() }.orEmpty()
            .ifBlank { block.y2Unit.trim() }
        val rightLabel = block.y2Label.trim().ifBlank { block.yLabel.trim().ifBlank { "右轴" } }
        return Rm4ChartAxisAssignment(left, right, rightLabel, rightUnit)
    }

    /** 通用图表图例：不使用空名称或孤立表达式，优先读得懂的语义名称与单位。 */
    fun legendItems(block: Rm4RichBlock, series: List<Rm4Series>): List<Rm4ChartLegendItem> {
        val assignment = axisAssignment(block)
        return series.mapIndexed { index, item ->
            val right = index in assignment.rightIndices && assignment.hasRightAxis
            val unit = item.unit.trim().ifBlank {
                if (right) block.y2Unit.trim().ifBlank { block.yUnit.trim() } else block.yUnit.trim()
            }
            val fallback = when {
                right -> block.y2Label.trim().ifBlank { block.yLabel.trim() }
                series.size == 1 -> block.yLabel.trim()
                else -> ""
            }
            val label = Rm4DisplayFormat.seriesLabel(
                name = item.name,
                unit = unit,
                index = index,
                fallbackLabel = fallback,
            )
            Rm4ChartLegendItem(
                label = label,
                unit = unit,
                axis = if (right) "right" else "left",
                colorIndex = index,
            )
        }
    }

    fun lineStyleFor(series: Rm4Series, index: Int): String =
        series.style.trim().lowercase().ifBlank {
            when (index % 3) {
                0 -> "solid"
                1 -> "dashed"
                else -> "dotted"
            }
        }
}

object Rm4ChartData {
    /**
     * 饼图/环形图统一取数：
     * - values + labels 直接对应切片；
     * - 多系列每系列一个数值时，每个系列是一个切片（不再只看第一个系列）；
     * - 单系列多值按 labels 展开；
     * - 颜色可按 block.colors 或 series[i].color 对齐切片。
     */
    fun pieSlices(block: Rm4RichBlock): List<Rm4ChartSlice> {
        val out = mutableListOf<Rm4ChartSlice>()
        val labels = block.labels
        if (block.values.isNotEmpty()) {
            block.values.forEachIndexed { index, value ->
                if (!value.isFinite()) return@forEachIndexed
                val label = labels.getOrNull(index)?.takeIf { it.isNotBlank() } ?: "项目 ${index + 1}"
                val color = block.colors.getOrNull(index)?.takeIf { it.isNotBlank() }
                    ?: block.series.getOrNull(index)?.color?.takeIf { it.isNotBlank() }
                    ?: ""
                out += Rm4ChartSlice(label, value, color)
            }
        } else if (block.series.isNotEmpty()) {
            val multipleSeries = block.series.size > 1
            var flatIndex = 0
            block.series.forEachIndexed { seriesIndex, series ->
                val values = series.values.filter { it.isFinite() }
                if (values.isEmpty()) return@forEachIndexed
                values.forEachIndexed { valueIndex, value ->
                    val label = when {
                        multipleSeries && series.values.size == 1 ->
                            series.name.ifBlank { labels.getOrNull(seriesIndex)?.takeIf { it.isNotBlank() } ?: "项目 ${seriesIndex + 1}" }
                        series.values.size == 1 && block.series.size == 1 ->
                            series.name.ifBlank { labels.getOrNull(seriesIndex)?.takeIf { it.isNotBlank() } ?: "项目 ${seriesIndex + 1}" }
                        else -> labels.getOrNull(flatIndex)?.takeIf { it.isNotBlank() }
                            ?: if (series.name.isNotBlank()) "${series.name} ${valueIndex + 1}" else "项目 ${flatIndex + 1}"
                    }
                    val color = if (series.values.size == 1) {
                        series.color.takeIf { it.isNotBlank() } ?: block.colors.getOrNull(flatIndex).orEmpty()
                    } else {
                        block.colors.getOrNull(flatIndex).orEmpty()
                    }
                    out += Rm4ChartSlice(label, value, color)
                    flatIndex++
                }
            }
        }
        return out.filter { it.value > 0.0 }
    }

    /**
     * 进度数据本地求值：支持 completed/total、values[completed,total]、progress（0–100 或 0–1）、
     * remaining 以及 expression 中的四则/百分比表达式（如 `3/4*100`），无需工具调用。
     */
    fun resolveProgress(block: Rm4RichBlock): Rm4ProgressData {
        val unit = block.unit.trim().ifBlank { block.yUnit.trim() }
        fun invalid() = Rm4ProgressData(unit = unit, error = "进度数据缺失、无效或相互矛盾")
        if (block.series.size > 1 || (block.series.isNotEmpty() && block.values.isNotEmpty())) return invalid()
        val values = block.series.singleOrNull()?.values ?: block.values
        if (values.size > 2) return invalid()
        val total = block.total ?: values.getOrNull(1) ?: 100.0
        if (!total.isFinite() || total <= 0.0) return invalid()
        fun agrees(a: Double, b: Double): Boolean =
            a.isFinite() && b.isFinite() && abs(a - b) <= 1e-10 * total
        if (values.size == 2 && !agrees(total, values[1])) return invalid()
        val amount = block.completed ?: values.firstOrNull()
        val ratio = block.progress ?: block.expression.trim().takeIf { it.isNotEmpty() }?.let {
            Rm4Expression.evaluate(it) ?: return invalid()
        }
        val fromRatio = ratio?.let {
            if (!it.isFinite() || it !in 0.0..100.0) return invalid()
            (if (it <= 1.0) it else it / 100.0) * total
        }
        val completed = amount ?: fromRatio ?: block.remaining?.let { total - it } ?: return invalid()
        if (!completed.isFinite() || completed !in 0.0..total) return invalid()
        if (values.isNotEmpty() && !agrees(completed, values.first())) return invalid()
        if (fromRatio != null && !agrees(completed, fromRatio)) return invalid()
        val remaining = total - completed
        if (block.remaining != null && (block.remaining !in 0.0..total || !agrees(remaining, block.remaining))) return invalid()
        val rawFraction = completed / total
        val status = block.statusLabel.ifBlank { block.status }.ifBlank {
            when {
                rawFraction >= 1.0 -> "已完成"
                rawFraction <= 0.0 -> "未开始"
                else -> "进行中"
            }
        }
        return Rm4ProgressData(
            completed = completed,
            total = total,
            remaining = remaining,
            fraction = rawFraction,
            percent = rawFraction * 100.0,
            statusLabel = status,
            unit = unit,
        )
    }
}