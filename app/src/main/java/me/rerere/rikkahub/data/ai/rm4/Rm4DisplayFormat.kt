package me.rerere.rikkahub.data.ai.rm4

import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToLong

/**
 * 富媒体统一展示格式：把内部计算精度（Double）和用户界面显示精度分开。
 *
 * - 整数计数默认保持整数，不用科学计数法（例如 1195 不会显示为 1.195E3）；
 * - 常规数值按有效数字四舍五入并去掉无意义尾零（12.0000 -> 12，48.855274 -> 48.9）；
 * - 极小或极大数才使用科学计数法，另提供工程计数法与 SI 前缀；
 * - 仅用于 UI，不参与任何求值、共享参数或后续计算。
 */
object Rm4DisplayFormat {
    const val DEFAULT_SIGNIFICANT_DIGITS = 4
    const val INTEGER_EXACT_LIMIT = 1e12
    const val SMALL_NUMBER_LIMIT = 1e-3

    private val friendlyNames = mapOf(
        "r" to "电阻",
        "u" to "电压", "v" to "电压", "vin" to "输入电压", "vout" to "输出电压",
        "i" to "电流", "iin" to "电流", "iout" to "输出电流",
        "l" to "电感", "c" to "电容", "f" to "频率", "fs" to "开关频率",
        "d" to "占空比", "duty" to "占空比",
        "t" to "温度", "time" to "时间", "temp" to "温度", "temperature" to "温度",
        "p" to "功率", "power" to "功率", "eta" to "效率", "efficiency" to "效率",
        "a" to "幅值", "amplitude" to "幅值", "m" to "质量", "mass" to "质量",
        "g" to "重力加速度", "k" to "系数", "n" to "数量",
        "mu" to "均值 μ", "sigma" to "标准差 σ", "lambda" to "速率 λ", "ph" to "pH",
        "x" to "自变量 x", "y" to "因变量 y", "q" to "电荷量", "omega" to "角频率 ω",
        "alpha" to "α", "beta" to "β", "gamma" to "γ",
        "completed" to "已完成", "total" to "总量", "remaining" to "剩余",
        "percent" to "百分比",
    )

    /** 参数或图例的语义名称；只对完整符号做确定性映射，不猜测任意表达式。 */
    fun semanticName(name: String): String {
        val key = name.trim().lowercase()
        return friendlyNames[key] ?: name.trim()
    }

    fun parameterLabel(name: String, explicit: String = ""): String {
        if (explicit.isNotBlank()) return explicit
        val friendly = friendlyNames[name.trim().lowercase()].orEmpty()
        return if (friendly.isBlank()) name else "$friendly（$name）"
    }

    /**
     * 语义化系列图例：优先使用模型给出的可读名称，单字母/常用物理量补全中文名称，
     * 再附加单位；表达式或自定义名称原样保留作为辅助信息。
     */
    fun seriesLabel(
        name: String,
        unit: String = "",
        index: Int = 0,
        fallbackLabel: String = "",
    ): String {
        val raw = name.trim().ifBlank { fallbackLabel.trim() }.ifBlank { "系列 ${index + 1}" }
        val base = semanticName(raw)
        val cleanUnit = unit.trim()
        if (cleanUnit.isBlank()) return base
        val alreadyHasUnit = base.contains(cleanUnit) &&
            (base.contains("($cleanUnit)") || base.contains("（$cleanUnit）") || base.endsWith(cleanUnit))
        return if (alreadyHasUnit) base else "$base（$cleanUnit）"
    }

    /** 默认展示：整数保持整数，其余按有效数字舍入；只有极端量级才自动转科学计数法。 */
    fun number(value: Double, digits: Int = DEFAULT_SIGNIFICANT_DIGITS): String {
        if (value.isNaN()) return "NaN"
        if (value.isInfinite()) return if (value > 0) "∞" else "-∞"
        val precision = digits.coerceIn(1, 12)
        val magnitude = abs(value)
        if (magnitude == 0.0) return "0"
        if (magnitude >= INTEGER_EXACT_LIMIT || magnitude < SMALL_NUMBER_LIMIT) {
            return scientific(value, precision)
        }
        val nearest = value.roundToLong()
        if (magnitude < Long.MAX_VALUE.toDouble() && abs(value - nearest.toDouble()) <= magnitude * 1e-12) {
            return nearest.toString()
        }
        val exponent = floor(log10(magnitude)).toInt()
        val decimals = (precision - 1 - exponent).coerceIn(0, 10)
        val raw = String.format(Locale.US, "%.${decimals}f", value)
        return trimNumber(raw)
    }

    /** 固定小数位后再去除无意义尾零；用于用户明确要求“保留几位”的展示场景。 */
    fun decimal(value: Double, digits: Int = 2): String {
        if (!value.isFinite()) return number(value, digits)
        val precision = digits.coerceIn(0, 12)
        return trimNumber(String.format(Locale.US, "%.${precision}f", value))
    }

    /** 输入为百分数数值（48.855274 表示 48.855274%），默认一位小数 -> 48.9%。 */
    fun percent(percentValue: Double, digits: Int = 1): String {
        if (!percentValue.isFinite()) return number(percentValue, 3)
        val precision = digits.coerceIn(0, 6)
        return "${trimNumber(String.format(Locale.US, "%.${precision}f", percentValue))}%"
    }

    /** 输入为 0..1 的比例（0.48855274 -> 48.9%）。 */
    fun ratioPercent(fraction: Double, digits: Int = 1): String =
        percent(fraction * 100.0, digits)

    fun scientific(value: Double, digits: Int = 4): String {
        if (!value.isFinite()) return number(value)
        if (value == 0.0) return "0"
        val precision = digits.coerceIn(1, 12)
        val raw = String.format(Locale.US, "%.${(precision - 1).coerceAtLeast(0)}e", value)
        return trimNumber(raw)
    }

    /** 工程计数法：指数对齐到 3 的倍数（10^3、10^6、10^-3…）。 */
    fun engineering(value: Double, digits: Int = 4): String {
        if (!value.isFinite()) return number(value)
        if (value == 0.0) return "0"
        val precision = digits.coerceIn(1, 12)
        val exponent = floor(log10(abs(value))).toInt()
        val engExponent = Math.floorDiv(exponent, 3) * 3
        val mantissa = value / 10.0.pow(engExponent)
        val decimals = (precision - 1 - floor(log10(abs(mantissa))).toInt()).coerceIn(0, 8)
        val rawMantissa = trimNumber(String.format(Locale.US, "%.${decimals}f", mantissa))
        return if (engExponent == 0) rawMantissa else "${rawMantissa}e${if (engExponent > 0) "+" else ""}$engExponent"
    }

    private data class SiPrefix(val symbol: String, val scale: Double)

    private val siPrefixes = listOf(
        SiPrefix("T", 1e12), SiPrefix("G", 1e9), SiPrefix("M", 1e6), SiPrefix("k", 1e3),
        SiPrefix("", 1.0),
        SiPrefix("m", 1e-3), SiPrefix("µ", 1e-6), SiPrefix("n", 1e-9), SiPrefix("p", 1e-12),
    )

    /** SI 前缀展示：12000 V -> 12 kV；unit 为空时仅返回缩放后的数值。 */
    fun si(value: Double, unit: String = "", digits: Int = 3): String {
        if (!value.isFinite()) return quantity(value, unit, digits)
        if (value == 0.0) return quantity(0.0, unit, digits)
        val magnitude = abs(value)
        val prefix = siPrefixes.firstOrNull { magnitude >= it.scale * 0.999999 } ?: siPrefixes.last()
        val scaled = value / prefix.scale
        val num = number(scaled, digits)
        val unitText = when {
            unit.isBlank() -> ""
            unit == "µ" || unit == "u" -> prefix.symbol
            else -> "${prefix.symbol}$unit"
        }
        return if (unitText.isBlank()) num else "$num $unitText"
    }

    /** 按 Locale 分组格式输出（例如 1,195 / 1.195,5），仅用于明确需要本地化分组的场景。 */
    fun localized(value: Double, locale: Locale = Locale.getDefault(), maxFractionDigits: Int = 1): String {
        if (!value.isFinite()) return number(value)
        val format = NumberFormat.getNumberInstance(locale).apply {
            maximumFractionDigits = maxFractionDigits.coerceIn(0, 8)
            minimumFractionDigits = 0
            isGroupingUsed = true
        }
        return format.format(value)
    }

    fun trimNumber(raw: String): String {
        val text = raw.trim()
        if (text.isEmpty()) return "0"
        if (!text.contains('e') && !text.contains('E')) {
            val trimmed = if (text.contains('.')) text.trimEnd('0').trimEnd('.') else text
            return if (trimmed == "-0") "0" else trimmed
        }
        val split = text.split('e', 'E', limit = 2)
        val mantissa = split[0].let { if (it.contains('.')) it.trimEnd('0').trimEnd('.') else it }
        val exponent = split.getOrElse(1) { "0" }.toIntOrNull() ?: return text
        val sign = if (exponent >= 0) "+" else ""
        return "${mantissa}e$sign$exponent"
    }

    fun quantity(value: Double, unit: String, digits: Int = DEFAULT_SIGNIFICANT_DIGITS): String {
        val num = number(value, digits)
        return if (unit.isBlank()) num else "$num $unit"
    }
}