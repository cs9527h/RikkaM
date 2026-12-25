package me.rerere.rikkahub.data.ai.rm4

import java.util.Locale
import kotlin.math.abs

/**
 * 富媒体共享展示格式：统一数字精度与参数显示名，避免不同组件各自格式化造成
 * `1.00` 与 `1` 混用、参数列只显示生硬英文符号。仅用于 UI，不参与数学求值。
 */
object Rm4DisplayFormat {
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

    /** 去除无意义尾零，兼顾小量/大量科学计数法与常规读数；输出稳定，不依赖系统 Locale。 */
    fun number(value: Double, digits: Int = 4): String {
        if (value.isNaN()) return "NaN"
        if (value.isInfinite()) return if (value > 0) "∞" else "-∞"
        val magnitude = abs(value)
        if (magnitude == 0.0) return "0"
        val precision = digits.coerceIn(1, 8)
        val raw = when {
            magnitude >= 1e6 || magnitude < 1e-3 -> String.format(Locale.US, "%.${(precision - 1).coerceAtLeast(0)}e", value)
            magnitude >= 1000 -> String.format(Locale.US, "%.${maxOf(0, precision - 3)}g", value)
            else -> String.format(Locale.US, "%.${precision}f", value)
        }
        return trimNumber(raw)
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

    fun quantity(value: Double, unit: String, digits: Int = 4): String {
        val num = number(value, digits)
        return if (unit.isBlank()) num else "$num $unit"
    }
}
