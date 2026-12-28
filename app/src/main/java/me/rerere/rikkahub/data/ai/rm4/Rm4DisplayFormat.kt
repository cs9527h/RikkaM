package me.rerere.rikkahub.data.ai.rm4

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/**
 * 富媒体共享展示格式：统一数字精度、单位与参数显示名，避免不同组件各自格式化造成
 * `1.00` 与 `1` 混用、整数被写成 `1.195E3`、参数列只显示生硬英文符号。
 * 仅用于 UI，不参与数学求值；内部计算保持原始 Double 精度。
 */
object Rm4DisplayFormat {
    private val siPrefixes = listOf(
        -24 to "y", -21 to "z", -18 to "a", -15 to "f", -12 to "p", -9 to "n", -6 to "µ",
        -3 to "m", 0 to "", 3 to "k", 6 to "M", 9 to "G", 12 to "T", 15 to "P", 18 to "E",
        21 to "Z", 24 to "Y",
    )

    fun parameterLabel(name: String, explicit: String = ""): String {
        if (explicit.isNotBlank()) return explicit
        val key = name.trim().lowercase()
        val friendly = when (key) {
            "r" -> "电阻"
            "u", "v", "vin", "vout" -> when (key) { "vout" -> "输出电压"; "vin" -> "输入电压"; else -> "电压" }
            "i", "iin", "iout" -> if (key == "iout") "输出电流" else "电流"
            "l" -> "电感"
            "c" -> "电容"
            "f" -> "频率"
            "fs" -> "开关频率"
            "d", "duty" -> "占空比"
            "t", "time" -> if (key == "time") "时间" else "温度"
            "temp", "temperature" -> "温度"
            "p", "power" -> "功率"
            "eta", "efficiency" -> "效率"
            "a", "amplitude" -> "幅值"
            "m", "mass" -> "质量"
            "g" -> "重力加速度"
            "k" -> "系数"
            "n" -> "数量"
            "mu" -> "均值 μ"
            "sigma" -> "标准差 σ"
            "lambda" -> "速率 λ"
            "ph" -> "pH"
            "x" -> "自变量 x"
            "y" -> "因变量 y"
            "q" -> "电荷量"
            "omega" -> "角频率 ω"
            "alpha", "beta", "gamma" -> key
            else -> ""
        }
        return if (friendly.isBlank()) name else "$friendly（$name）"
    }

    /**
     * 默认数值展示：`digits` 表示有效数字位数，而不是固定小数位。
     *
     * - 整数（如章节数 1195）保持整数，不使用科学计数法；
     * - 48.855274（digits=3）显示 48.9；12.0000 显示 12；0.0000 显示 0；
     * - 极小量（|x| < 1e-3）或极大量（|x| >= 1e7）使用科学计数法并保留同样有效数字；
     * - 不补无意义尾零，不依赖系统默认 Locale（输出稳定，适合跨语言与测试）。
     */
    fun number(value: Double, digits: Int = 4): String {
        if (value.isNaN()) return "NaN"
        if (value.isInfinite()) return if (value > 0) "∞" else "-∞"
        if (value == 0.0) return "0"
        val precision = digits.coerceIn(1, 12)
        val magnitude = abs(value)
        if (magnitude < 9.0e15 && value == value.toLong().toDouble()) return value.toLong().toString()
        val exponent = floor(log10(magnitude)).toInt()
        if (magnitude >= 1.0e7 || magnitude < 1.0e-3 || (magnitude >= 1.0e6 && exponent >= precision - 1)) {
            return scientific(value, precision)
        }
        val rounded = BigDecimal.valueOf(value)
            .round(MathContext(precision, RoundingMode.HALF_UP))
            .stripTrailingZeros()
        return rounded.toPlainString()
    }

    /** 固定小数位；默认保留尾零，`trim = true` 时去掉无意义尾零（仍保证整数可读）。 */
    fun fixed(value: Double, decimals: Int = 2, trim: Boolean = false): String {
        if (value.isNaN()) return "NaN"
        if (value.isInfinite()) return if (value > 0) "∞" else "-∞"
        val scale = decimals.coerceIn(0, 12)
        val text = BigDecimal.valueOf(value).setScale(scale, RoundingMode.HALF_UP).toPlainString()
        return if (trim && text.contains('.')) text.trimEnd('0').trimEnd('.') else text
    }

    /** 百分比：输入为比例（0.48855274 -> 48.9%）。默认 1 位小数，可指定精度或去除尾零。 */
    fun percent(fraction: Double, decimals: Int = 1, trim: Boolean = false): String {
        if (!fraction.isFinite()) return fixed(fraction, decimals)
        val text = BigDecimal.valueOf(fraction).movePointRight(2)
            .setScale(decimals.coerceIn(0, 12), RoundingMode.HALF_UP)
            .let { if (trim) it.stripTrailingZeros() else it }
            .toPlainString()
        return if (trim && text.contains('.')) text.trimEnd('0').trimEnd('.') + "%" else "$text%"
    }

    /** 百分比数值：输入已经是百分数（48.855274 -> 48.9%），用于进度图等直接给出 percent 的场景。 */
    fun percentValue(percent: Double, decimals: Int = 1, trim: Boolean = false): String =
        percent(percent / 100.0, decimals, trim)

    /** 科学计数法：有效数字 `digits`，例如 scientific(0.000123, 4) = "1.23e-4"。 */
    fun scientific(value: Double, digits: Int = 4): String {
        if (value.isNaN()) return "NaN"
        if (value.isInfinite()) return if (value > 0) "∞" else "-∞"
        if (value == 0.0) return "0"
        val (mantissa, exponent) = sciParts(value, digits)
        return "$mantissa${exponentText(exponent)}"
    }

    /** 工程计数法：指数对齐到 3 的倍数，便于配合 SI 前缀阅读。 */
    fun engineering(value: Double, digits: Int = 4): String {
        if (value.isNaN()) return "NaN"
        if (value.isInfinite()) return if (value > 0) "∞" else "-∞"
        if (value == 0.0) return "0"
        val precision = digits.coerceIn(1, 12)
        val rawExp = floor(log10(abs(value))).toInt()
        val engExp = Math.floorDiv(rawExp, 3) * 3
        val mantissa = BigDecimal.valueOf(value).movePointLeft(engExp)
            .round(MathContext(precision, RoundingMode.HALF_UP))
            .stripTrailingZeros()
            .toPlainString()
        return "$mantissa${exponentText(engExp)}"
    }

    /** 带 SI 前缀的物理量，如 0.0047 A -> "4.7 mA"，12000 V -> "12 kV"。 */
    fun siPrefix(value: Double, unit: String = "", digits: Int = 3, space: Boolean = true): String {
        if (value.isNaN()) return "NaN"
        if (value.isInfinite()) return if (value > 0) "∞" else "-∞"
        val suffix = unit.trim()
        val gap = if (space && suffix.isNotEmpty()) " " else ""
        if (value == 0.0) return "0$gap$suffix"
        val rawExp = floor(log10(abs(value))).toInt()
        val exp = (Math.floorDiv(rawExp, 3) * 3).coerceIn(-24, 24)
        val prefix = siPrefixes.firstOrNull { it.first == exp }?.second.orEmpty()
        val scaled = value / 10.0.pow(exp)
        return "${number(scaled, digits)}$gap$prefix$suffix"
    }

    /** 本地化分组/小数点格式；科学计数法保持稳定格式。 */
    fun localized(value: Double, locale: Locale = Locale.US, digits: Int = 4): String {
        val base = number(value, digits)
        if (base.contains('e') || !base.contains('.')) {
            if (!base.contains('e')) return groupInteger(base, locale)
            return base.replace('.', DecimalFormatSymbols.getInstance(locale).decimalSeparator)
        }
        val symbols = DecimalFormatSymbols.getInstance(locale)
        val negative = base.startsWith("-")
        val unsigned = base.removePrefix("-")
        val parts = unsigned.split('.', limit = 2)
        val grouped = groupInteger(parts[0], locale)
        return (if (negative) "-" else "") + grouped + symbols.decimalSeparator + parts.getOrElse(1) { "" }
    }

    fun approximate(text: String): String = "≈ $text"

    fun quantity(value: Double, unit: String, digits: Int = 4): String {
        val num = number(value, digits)
        return if (unit.isBlank()) num else "$num $unit"
    }

    /** 4.2.2 输出展示默认有效数字下限：digits 低于此档时自动提升到 4 位有效数字，
     * 既不再统一压到 6 位，也不会把 14.4 这类有意义尾数削减成 14。 */
    const val DEFAULT_OUTPUT_SIGNIFICANT_DIGITS = 4

    /**
     * 历史兼容常量（4.2.1 契约脚本字面量 `MIN_OUTPUT_SIGNIFICANT_DIGITS = 6`）。
     * 4.2.2 起展示精度下限已下调为 [DEFAULT_OUTPUT_SIGNIFICANT_DIGITS]，本常量仅保留旧名与旧值，
     * 不再参与新格式化逻辑；待 4.2.2 契约守卫同步后可移除。
     */
    const val MIN_OUTPUT_SIGNIFICANT_DIGITS = 6

    /** 查看/复制完整结果时保留的有效数字上限：最多 12 位，不做 4 位展示截断。 */
    const val FULL_OUTPUT_SIGNIFICANT_DIGITS = 12

    /** 计算结果专用数值：digits 只作为下限，不得低于 [DEFAULT_OUTPUT_SIGNIFICANT_DIGITS]。 */
    fun outputNumber(value: Double, digits: Int = DEFAULT_OUTPUT_SIGNIFICANT_DIGITS): String =
        number(value, maxOf(digits.coerceIn(1, 12), DEFAULT_OUTPUT_SIGNIFICANT_DIGITS))

    /**
     * 计算结果专用带单位格式：14.4 + "W" -> "14.4 W"，空单位不留尾随空格。
     * 对常见 SI 可加前缀单位，在极小量（|x| < 0.1，如 4.7 mA / 2 µA）或极大量（|x| >= 1e3）
     * 时使用工程前缀；[0.1, 1e3) 区间保持原单位（如 0.5 A、14.4 W）。
     * 温度（°C/℃/°）、百分比（%）、角度与非 SI 单位不会被错误加前缀。
     */
    fun outputQuantity(value: Double, unit: String, digits: Int = DEFAULT_OUTPUT_SIGNIFICANT_DIGITS): String {
        val trimmedUnit = unit.trim()
        if (trimmedUnit.isBlank()) return outputNumber(value, digits)
        if (!isSiPrefixableUnit(trimmedUnit)) return "${outputNumber(value, digits)} $trimmedUnit"
        if (value.isNaN() || value.isInfinite()) return outputNumber(value, digits)
        val magnitude = abs(value)
        val effectiveDigits = maxOf(digits.coerceIn(1, 12), DEFAULT_OUTPUT_SIGNIFICANT_DIGITS)
        return if (magnitude < 0.1 || magnitude >= 1.0e3) {
            siPrefix(value, trimmedUnit, effectiveDigits)
        } else {
            "${outputNumber(value, digits)} $trimmedUnit"
        }
    }

    /** 完整精度数值：最多 [FULL_OUTPUT_SIGNIFICANT_DIGITS] 位有效数字，不丢尾数，供查看/复制完整结果。 */
    fun fullOutputNumber(value: Double): String {
        if (value.isNaN()) return "NaN"
        if (value.isInfinite()) return if (value > 0) "∞" else "-∞"
        if (value == 0.0) return "0"
        if (abs(value) < 9.0e15 && value == value.toLong().toDouble()) return value.toLong().toString()
        return BigDecimal.valueOf(value)
            .round(MathContext(FULL_OUTPUT_SIGNIFICANT_DIGITS, RoundingMode.HALF_UP))
            .stripTrailingZeros()
            .toPlainString()
    }

    /** 完整精度带单位格式：单位原样保留，不做 SI 前缀换算。 */
    fun fullOutputQuantity(value: Double, unit: String): String {
        val num = fullOutputNumber(value)
        val trimmedUnit = unit.trim()
        return if (trimmedUnit.isBlank()) num else "$num $trimmedUnit"
    }

    /**
     * 支持 SI 词头（µ/m/k/M…）的单位集合。
     * 注意：裸 `C` 既可能是库仑也容易与摄氏度混淆，暂不纳入；°C/℃/°、%、dB、h、min 及自定义单位均不加前缀。
     */
    private val siPrefixableUnits = setOf("A", "V", "W", "Ω", "F", "H", "Hz", "S", "J", "N", "Pa")

    private fun isSiPrefixableUnit(unit: String): Boolean = unit in siPrefixableUnits

    private fun groupInteger(text: String, locale: Locale): String {
        val negative = text.startsWith("-")
        val digits = text.removePrefix("-")
        if (digits.length <= 3 || !digits.all { it.isDigit() }) return text
        val separator = DecimalFormatSymbols.getInstance(locale).groupingSeparator
        val grouped = digits.reversed().chunked(3).joinToString(separator.toString()).reversed()
        return if (negative) "-$grouped" else grouped
    }

    private fun sciParts(value: Double, digits: Int): Pair<String, Int> {
        val precision = digits.coerceIn(1, 12)
        val rounded = BigDecimal.valueOf(value).round(MathContext(precision, RoundingMode.HALF_UP))
            .stripTrailingZeros()
        val exponent = rounded.precision() - rounded.scale() - 1
        val mantissa = rounded.movePointLeft(exponent).stripTrailingZeros().toPlainString()
        return mantissa to exponent
    }

    private fun exponentText(exponent: Int): String {
        val sign = if (exponent >= 0) "+" else ""
        return "e$sign$exponent"
    }

    fun trimNumber(raw: String): String {
        val text = raw.trim()
        if (text.isEmpty()) return "0"
        if (!text.contains('e') && !text.contains('E')) {
            return if (text.contains('.')) text.trimEnd('0').trimEnd('.') else text
        }
        val split = text.split('e', 'E', limit = 2)
        val mantissa = split[0].let { if (it.contains('.')) it.trimEnd('0').trimEnd('.') else it }
        val exponent = split.getOrElse(1) { "0" }.toIntOrNull() ?: return text
        val sign = if (exponent >= 0) "+" else ""
        return "${mantissa}e$sign$exponent"
    }

    /** 参数精确输入解析：支持小数与前后空白，拒绝 NaN/Infinity 和越界值。 */
    fun parseParameterInput(raw: String, min: Double, max: Double): Double? =
        raw.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it >= min && it <= max }
}
