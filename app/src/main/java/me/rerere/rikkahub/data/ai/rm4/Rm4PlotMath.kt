package me.rerere.rikkahub.data.ai.rm4

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt
import java.util.Locale

/**
 * RM4 4.0.1 科学绘图共享数学层：
 * - 函数表达式变量归一化（function 图横轴固定为 x，兼容模型误把横轴写成 U/t 等单一未声明变量）
 * - 坐标轴 nice ticks、鲁棒自动缩放与等比例 / 独立轴缩放布局
 * - 触摸最近采样点查询
 * - 三维曲面的透视旋转投影
 *
 * 只包含纯计算，不依赖 Compose/Android，便于在本地 JVM 单测中验证。
 */
data class Rm4FunctionNormalization(
    val expression: String,
    val replacedVariable: String? = null,
    val missingVariables: List<String> = emptyList(),
    val unsupportedFunctions: List<String> = emptyList(),
) {
    val ok: Boolean get() = missingVariables.isEmpty() && unsupportedFunctions.isEmpty()

    fun errorMessage(): String? = when {
        unsupportedFunctions.isNotEmpty() ->
            "不支持的函数：${unsupportedFunctions.joinToString("、") { "$it()" }}；可用 sin/cos/tan/asin/acos/atan/sqrt/abs/ln/log/log10/exp/floor/ceil/pow/min/max"
        missingVariables.isNotEmpty() ->
            "函数图表达式包含未声明变量：${missingVariables.joinToString("、")}；function 图以 x 为横轴，请把横轴写成 x 或声明参数"
        else -> null
    }
}

data class Rm4PlotViewport(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val xMin: Double,
    val xMax: Double,
    val yMin: Double,
    val yMax: Double,
    val equalAspect: Boolean,
) {
    val width: Float get() = (right - left).coerceAtLeast(1f)
    val height: Float get() = (bottom - top).coerceAtLeast(1f)

    fun sx(x: Double): Float {
        val span = (xMax - xMin).takeIf { it > 1e-12 } ?: 1.0
        return left + ((x - xMin) / span * width).toFloat()
    }

    fun sy(y: Double): Float {
        val span = (yMax - yMin).takeIf { it > 1e-12 } ?: 1.0
        return top + ((yMax - y) / span * height).toFloat()
    }

    fun dataX(px: Float): Double = xMin + ((px - left) / width).toDouble() * (xMax - xMin)
    fun dataY(py: Float): Double = yMax - ((py - top) / height).toDouble() * (yMax - yMin)
}

data class Rm4PlotSamplePoint(
    val label: String,
    val x: Double,
    val y: Double,
    /** 显示给用户的值（如分布图双轴 CDF 原始概率 0..1，而 y 为屏幕映射值）。 */
    val displayY: Double = y,
)

data class Rm4SurfaceCamera(
    val yawDeg: Double = 35.0,
    val pitchDeg: Double = 26.0,
    val zoom: Double = 1.0,
)

data class Rm4SurfaceProjection(val x: Float, val y: Float, val depth: Double, val scale: Double)

object Rm4PlotMath {
    private val identifierRegex = Regex("(?<![A-Za-z0-9_])[A-Za-z_][A-Za-z0-9_]*")

    private val supportedFunctions = setOf(
        "sin", "cos", "tan", "asin", "acos", "atan", "sqrt", "abs",
        "ln", "log", "log10", "exp", "floor", "ceil", "pow", "min", "max",
    )

    private const val CAMERA_DISTANCE = 4.2

    /** 这些图形需要保持 x/y 单位等长，其余函数/分布/统计/时间序列图使用独立轴缩放填满绘图区。 */
    fun usesEqualAspect(kind: String): Boolean = when (kind.trim().lowercase().replace('-', '_')) {
        "geometry", "phasor", "matrix_transform", "polar", "parametric" -> true
        else -> false
    }

    /**
     * 归一化 function 图表达式。
     * 若使用了 x，则只允许 x + 已声明参数；若未使用 x 且只有一个未声明变量（例如模型把横轴写成 U/t），
     * 将其映射为 x 并在结果中记录 replacedVariable，避免生成只有坐标轴、没有曲线的空白图。
     */
    fun normalizeFunctionExpression(
        expression: String,
        variables: Map<String, Double>,
    ): Rm4FunctionNormalization {
        val raw = expression.trim()
        if (raw.isEmpty()) return Rm4FunctionNormalization(raw, missingVariables = emptyList())
        val declared = variables.keys.map { it.lowercase() }.toSet()
        val refs = linkedSetOf<String>()
        val unsupported = linkedSetOf<String>()
        identifierRegex.findAll(raw).forEach { match ->
            val original = match.value
            val name = original.lowercase()
            if (name == "pi" || name == "e") return@forEach
            val after = raw.substring(match.range.last + 1).trimStart()
            val isCall = after.startsWith("(")
            if (isCall) {
                if (name !in supportedFunctions) unsupported += original
            } else {
                refs += name
            }
        }
        if (unsupported.isNotEmpty()) {
            return Rm4FunctionNormalization(raw, unsupportedFunctions = unsupported.toList())
        }
        val unknown = refs.filter { it != "x" && it !in declared }
        if ("x" in refs) {
            return if (unknown.isEmpty()) Rm4FunctionNormalization(raw)
            else Rm4FunctionNormalization(raw, missingVariables = unknown)
        }
        if (unknown.isEmpty()) {
            // 常量函数或仅依赖已声明参数：不强制引入 x，采样时仍会随 x 网格求值。
            return Rm4FunctionNormalization(raw)
        }
        if (unknown.size == 1) {
            val replaced = unknown.first()
            val pattern = Regex("(?i)(?<![A-Za-z0-9_])${Regex.escape(replaced)}(?![A-Za-z0-9_])")
            val normalized = pattern.replace(raw, "x")
            return Rm4FunctionNormalization(normalized, replacedVariable = replaced)
        }
        return Rm4FunctionNormalization(raw, missingVariables = unknown)
    }

    /** 生成包含 0（必要时）且 6% 留白的范围；极小/空范围回落到 fallback。 */
    fun paddedRange(
        values: List<Double>,
        fallbackMin: Double,
        fallbackMax: Double,
        symmetric: Boolean = false,
        includeZero: Boolean = false,
    ): Pair<Double, Double> {
        val finite = values.filter { it.isFinite() }
        if (finite.isEmpty()) return fallbackMin to fallbackMax
        if (symmetric) {
            val limit = max(1e-6, finite.maxOf { abs(it) } * 1.1)
            return -limit to limit
        }
        var lo = finite.min()
        var hi = finite.max()
        if (includeZero) {
            lo = min(lo, 0.0)
            hi = max(hi, 0.0)
        }
        val span = (hi - lo).takeIf { it > 1e-9 } ?: max(1.0, abs(lo) * 0.2)
        return (lo - span * 0.06) to (hi + span * 0.06)
    }

    /**
     * 自动缩放：使用分位数抑制 1/x、tan(x) 等渐近线的极端离群点，但不裁掉正常端点极值。
     * 例如 x^2 在 [0,10] 的最大值属于正常端点范围，会完整保留；1/x 靠近 0 的孤立尖峰则会被压缩。
     */
    fun autoAxisRange(
        values: List<Double>,
        fallbackMin: Double = -1.0,
        fallbackMax: Double = 1.0,
        includeZero: Boolean = false,
        symmetric: Boolean = false,
    ): Pair<Double, Double> {
        val finite = values.filter { it.isFinite() }
        if (finite.isEmpty()) return fallbackMin to fallbackMax
        if (symmetric) {
            val limit = max(1e-6, finite.maxOf { abs(it) } * 1.1)
            return -limit to limit
        }
        val sorted = finite.sorted()
        var lo = sorted.first()
        var hi = sorted.last()
        if (sorted.size >= 24) {
            fun quantile(q: Double): Double {
                val pos = (sorted.size - 1) * q
                val lower = floor(pos).toInt().coerceIn(0, sorted.lastIndex)
                val upper = ceil(pos).toInt().coerceIn(0, sorted.lastIndex)
                val fraction = pos - floor(pos)
                return sorted[lower] + (sorted[upper] - sorted[lower]) * fraction
            }
            val p02 = quantile(0.02)
            val p98 = quantile(0.98)
            val p25 = quantile(0.25)
            val p75 = quantile(0.75)
            val iqr = max(p75 - p25, max(1e-6, max(abs(p98), abs(p02)) * 0.02))
            val lowFence = p25 - 6.0 * iqr
            val highFence = p75 + 6.0 * iqr
            if (lo < p02 - 4.0 * iqr) lo = min(p02, lowFence)
            if (hi > p98 + 4.0 * iqr) hi = min(p98, highFence)
        }
        if (includeZero) {
            lo = min(lo, 0.0)
            hi = max(hi, 0.0)
        }
        var span = hi - lo
        if (!span.isFinite() || span <= 1e-9) {
            val center = if (lo.isFinite()) lo else 0.0
            val half = max(0.5, abs(center) * 0.1)
            lo = center - half
            hi = center + half
            span = hi - lo
        }
        val pad = span * 0.06
        return (lo - pad) to (hi + pad)
    }

    /** 生成 nice step 刻度（1/2/2.5/5/10 × 10^n），避免浮点误差产生重复或越界刻度。 */
    fun niceTicks(min: Double, max: Double, targetCount: Int = 5): List<Double> {
        if (!min.isFinite() || !max.isFinite() || max <= min) {
            return if (min.isFinite() && max.isFinite()) listOf(min, max).distinct() else emptyList()
        }
        val target = targetCount.coerceIn(2, 10)
        val span = max - min
        val rawStep = span / target
        val exponent = floor(log10(rawStep))
        val magnitude = 10.0.pow(exponent)
        val fraction = rawStep / magnitude
        val niceFraction = when {
            fraction <= 1.0 -> 1.0
            fraction <= 2.0 -> 2.0
            fraction <= 2.5 -> 2.5
            fraction <= 5.0 -> 5.0
            else -> 10.0
        }
        val step = niceFraction * magnitude
        if (!step.isFinite() || step <= 0.0) return listOf(min, max)
        val epsilon = span * 1e-9
        val start = ceil((min - epsilon) / step) * step
        val ticks = mutableListOf<Double>()
        var value = start
        var guard = 0
        while (value <= max + epsilon && guard < 24) {
            val cleaned = if (abs(value) < step * 1e-9) 0.0 else value
            if (ticks.isEmpty() || abs(cleaned - ticks.last()) > step * 1e-6) ticks += cleaned
            value += step
            guard++
        }
        return if (ticks.isEmpty()) listOf(min, max) else ticks
    }

    fun formatAxisLabel(value: Double): String {
        if (!value.isFinite()) return "—"
        if (abs(value) < 1e-12) return "0"
        val magnitude = abs(value)
        return when {
            magnitude >= 100_000 || magnitude < 0.001 -> {
                val raw = String.format(Locale.US, "%.2e", value)
                raw.replace("e+0", "e").replace("e-0", "e-").replace("e+", "e")
            }
            magnitude >= 1000 -> String.format(Locale.US, "%.0f", value)
            magnitude >= 100 -> String.format(Locale.US, "%.1f", value)
            else -> {
                val raw = String.format(Locale.US, "%.3f", value)
                raw.trimEnd('0').trimEnd('.')
            }
        }
    }

    /** 计算绘图区。等比例模式保持 x/y 单位长度一致并居中；贴合模式独立缩放并填满可用绘图区。 */
    fun computeViewport(
        width: Float,
        height: Float,
        xRange: Pair<Double, Double>,
        yRange: Pair<Double, Double>,
        equalAspect: Boolean,
        leftMargin: Float,
        rightMargin: Float,
        topMargin: Float,
        bottomMargin: Float,
    ): Rm4PlotViewport? {
        if (width <= 2f || height <= 2f) return null
        val xMin = xRange.first; val xMax = xRange.second
        val yMin = yRange.first; val yMax = yRange.second
        val xSpan = (xMax - xMin).takeIf { it.isFinite() && it > 1e-12 } ?: return null
        val ySpan = (yMax - yMin).takeIf { it.isFinite() && it > 1e-12 } ?: return null
        val baseLeft = leftMargin.coerceAtLeast(0f)
        val baseTop = topMargin.coerceAtLeast(0f)
        val baseRight = (width - rightMargin.coerceAtLeast(0f)).coerceAtLeast(baseLeft + 1f)
        val baseBottom = (height - bottomMargin.coerceAtLeast(0f)).coerceAtLeast(baseTop + 1f)
        val baseW = baseRight - baseLeft
        val baseH = baseBottom - baseTop
        if (baseW <= 1f || baseH <= 1f) return null
        return if (equalAspect) {
            val unit = min(baseW / xSpan, baseH / ySpan)
            val drawW = (xSpan * unit).toFloat()
            val drawH = (ySpan * unit).toFloat()
            val left = baseLeft + (baseW - drawW) / 2f
            val top = baseTop + (baseH - drawH) / 2f
            Rm4PlotViewport(left, top, left + drawW, top + drawH, xMin, xMax, yMin, yMax, true)
        } else {
            Rm4PlotViewport(baseLeft, baseTop, baseRight, baseBottom, xMin, xMax, yMin, yMax, false)
        }
    }

    /** 返回距离触摸点最近的采样点；超过阈值时返回 null（避免在空白处显示误导数据）。 */
    fun nearestPoint(
        samples: List<Rm4PlotSamplePoint>,
        touchX: Float,
        touchY: Float,
        viewport: Rm4PlotViewport,
        maxPixelDistance: Float,
    ): Rm4PlotSamplePoint? {
        var best: Rm4PlotSamplePoint? = null
        var bestDistance = Float.MAX_VALUE
        samples.forEach { point ->
            if (!point.x.isFinite() || !point.y.isFinite()) return@forEach
            val px = viewport.sx(point.x)
            val py = viewport.sy(point.y)
            if (px < viewport.left - 24f || px > viewport.right + 24f || py < viewport.top - 24f || py > viewport.bottom + 24f) {
                return@forEach
            }
            val distance = hypot((px - touchX).toDouble(), (py - touchY).toDouble()).toFloat()
            if (distance < bestDistance) {
                bestDistance = distance
                best = point
            }
        }
        return best?.takeIf { bestDistance <= maxPixelDistance }
    }

    /**
     * 三维曲面投影：先绕竖直 z 轴旋转 yaw，再按俯仰角 pitch 倾斜，最后做透视除法。
     * 输入坐标应已归一化到约 [-1,1]；返回 depth 越大越靠近相机。
     */
    fun projectSurfacePoint(
        nx: Double,
        ny: Double,
        nz: Double,
        camera: Rm4SurfaceCamera,
        centerX: Float,
        centerY: Float,
        radiusPx: Float,
    ): Rm4SurfaceProjection {
        val yaw = Math.toRadians(camera.yawDeg)
        val pitch = Math.toRadians(camera.pitchDeg)
        val cosYaw = cos(yaw); val sinYaw = sin(yaw)
        val cosPitch = cos(pitch); val sinPitch = sin(pitch)
        val xr = nx * cosYaw - ny * sinYaw
        val yr = nx * sinYaw + ny * cosYaw
        // 世界坐标：y 向远处，z 向上；相机在 -y/+z 方向俯视。
        // 远处地面点（yr 大）在屏幕上方，高 z 也在屏幕上方；depth 越大越远，透视缩放越小。
        val up = nz * cosPitch + yr * sinPitch
        val depth = yr * cosPitch - nz * sinPitch
        val clampedDepth = depth.coerceIn(-2.5, 2.5)
        val perspective = CAMERA_DISTANCE / (CAMERA_DISTANCE + clampedDepth)
        val zoom = camera.zoom.coerceIn(0.4, 3.0)
        val scale = perspective * zoom
        return Rm4SurfaceProjection(
            x = centerX + (xr * radiusPx * scale).toFloat(),
            y = centerY - (up * radiusPx * scale).toFloat(),
            depth = depth,
            scale = scale,
        )
    }

    fun encodeCamera(camera: Rm4SurfaceCamera): String =
        "%.1f,%.1f,%.2f".format(Locale.US, camera.yawDeg, camera.pitchDeg, camera.zoom)

    fun decodeCamera(raw: String?): Rm4SurfaceCamera? {
        val parts = raw?.split(',') ?: return null
        if (parts.size != 3) return null
        val yaw = parts[0].toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
        val pitch = parts[1].toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
        val zoom = parts[2].toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 } ?: return null
        return Rm4SurfaceCamera(yaw, pitch, zoom)
    }
}

/** 2D 距离平方辅助，避免手势层重复写 Math.hypot。 */
internal fun squaredDistance(x1: Float, y1: Float, x2: Float, y2: Float): Float {
    val dx = x1 - x2; val dy = y1 - y2
    return sqrt(dx * dx + dy * dy)
}