package me.rerere.rikkahub.data.ai.rm4

import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.round

data class Rm4ConsistencyIssue(
    val outputName: String,
    val claimedValue: Double?,
    val computedValue: Double,
    val unit: String,
    val kind: Kind,
) {
    enum class Kind { NUMERIC_MISMATCH, CLAIMED_FAILURE }

    fun message(): String {
        val unitSuffix = if (unit.isBlank()) "" else " $unit"
        val computed = format(computedValue)
        return when (kind) {
            Kind.NUMERIC_MISMATCH -> {
                val claimed = claimedValue?.let(::format) ?: "—"
                "正文写 $outputName ≈ $claimed$unitSuffix，本地计算结果为 $outputName = $computed$unitSuffix。"
            }
            Kind.CLAIMED_FAILURE ->
                "正文称 $outputName 无法计算/报错，但本地计算结果为 $outputName = $computed$unitSuffix。"
        }
    }

    private fun format(value: Double): String = when {
        !value.isFinite() -> "—"
        abs(value) >= 1e5 || (abs(value) > 0 && abs(value) < 1e-3) -> String.format(Locale.US, "%.3e", value)
        else -> String.format(Locale.US, "%.6g", value).trimEnd('0').trimEnd('.')
    }
}

/**
 * 轻量、确定性的“模型文字解释 vs 本地科学计算结果”一致性检查。
 *
 * 覆盖范围：
 * 1. 文字中形如 `I = 4 A` / `P 约等于 40 W` 的数值结论与 science_calc 输出不一致；
 * 2. 本地计算成功，但正文声称该输出“报错/计算失败/无法计算”。
 *
 * 明确边界：这是关键词与数值抽检，不替代严格符号等价或独立数学审查，也不会自动改写模型正文；
 * 仅在界面提示用户以本地计算结果为准并核对推导。
 */
/**
 * 单位换算辅助：仅覆盖常见 SI 前缀与角度/百分比，未知或不兼容单位返回 null（跳过数值比较，避免误报）。
 */
internal object Rm4ConsistencyUnits {
    private val prefixes = listOf(
        "da" to 1e1, "G" to 1e9, "M" to 1e6, "k" to 1e3, "h" to 1e2,
        "d" to 1e-1, "c" to 1e-2, "m" to 1e-3,
        "µ" to 1e-6, "μ" to 1e-6, "u" to 1e-6, "n" to 1e-9, "p" to 1e-12,
    )
    private val baseUnits = setOf(
        "A", "V", "Ω", "ohm", "W", "J", "N", "Pa", "Hz", "F", "H", "C", "T", "Wb", "S", "s", "m", "g", "K", "mol", "cd", "eV",
    )

    private fun normalizeUnit(raw: String): String = raw.trim().replace(" ", "").replace("Ω", "Ω").replace("ohm", "Ω")

    /** 返回 (换算因子, 基准单位)；无法识别返回 null。 */
    private fun dimension(raw: String): Pair<Double, String>? {
        val unit = normalizeUnit(raw)
        if (unit.isEmpty()) return 1.0 to ""
        if (unit == "%") return 0.01 to ""
        if (unit == "‰") return 0.001 to ""
        if (unit == "°" || unit.equals("deg", ignoreCase = true)) return (Math.PI / 180.0) to "rad"
        if (unit.equals("rad", ignoreCase = true)) return 1.0 to "rad"
        if (unit == "°C" || unit.equals("℃", ignoreCase = true) || unit.equals("K", ignoreCase = true)) return null
        prefixes.forEach { (prefix, factor) ->
            if (unit.startsWith(prefix) && unit.length > prefix.length) {
                val base = unit.substring(prefix.length)
                if (base in baseUnits) return factor to base
            }
        }
        if (unit in baseUnits) return 1.0 to unit
        return null
    }

    /** 把正文数值换算为输出单位；无法换算返回 null（调用方应跳过，不判定为矛盾）。 */
    fun convertToOutput(claimed: Double, claimedUnit: String?, outputUnit: String): Double? {
        if (claimedUnit.isNullOrBlank()) return claimed
        val out = dimension(outputUnit) ?: return null
        val src = dimension(claimedUnit) ?: return null
        if (src.second != out.second) return null
        val baseValue = claimed * src.first
        return baseValue / out.first
    }
}

object Rm4ExplanationConsistency {
    private const val RELATIVE_TOLERANCE = 0.01
    private const val ABSOLUTE_TOLERANCE = 1e-3

    fun check(text: String, blocks: List<Rm4RichBlock>): List<Rm4ConsistencyIssue> {
        if (text.isBlank()) return emptyList()
        val issues = mutableListOf<Rm4ConsistencyIssue>()
        val seen = mutableSetOf<String>()
        blocks.filter { it.normalizedType == "science_calc" }.forEach { block ->
            val baseEnv = block.variables.associate { it.name to it.default }
            val env = Rm4ScienceEngine.resolveVariablesDetailed(baseEnv, block.dependencies).value ?: baseEnv
            block.outputs.forEach { output ->
                if (output.name.isBlank()) return@forEach
                val computed = Rm4ScienceOperations.executeEvaluateReal(output.expression, env)
                val computedValue = computed.value?.takeIf { it.isFinite() } ?: return@forEach
                val name = output.name.trim()
                val namePattern = Regex("(?i)(?<![A-Za-z0-9_])${Regex.escape(name)}(?![A-Za-z0-9_])")

                val numericPattern = Regex(
                    "(?i)(?<![A-Za-z0-9_])${Regex.escape(name)}(?![A-Za-z0-9_])" +
                        "\\s*(?:=|≈|约等于|约|等于|为|是)\\s*([-+]?\\d+(?:\\.\\d+)?(?:[eE][-+]?\\d+)?)" +
                        "(?![\\d./*×÷^]|\\s*[+\\-*/×÷^])" +
                        "(?:\\s*([A-Za-zµμΩ°%‰℃][A-Za-zµμΩ°%‰/·^0-9-]*))?"
                )
                numericPattern.findAll(text).forEach { match ->
                    val rawNumber = match.groupValues.getOrNull(1) ?: return@forEach
                    val claimed = rawNumber.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return@forEach
                    val claimedUnit = match.groupValues.getOrNull(2)?.trim()?.takeIf { it.isNotEmpty() }
                    // 无法完成同量纲换算时跳过，避免因单位未声明/不兼容而误报。
                    val normalized = Rm4ConsistencyUnits.convertToOutput(claimed, claimedUnit, output.unit) ?: return@forEach
                    val decimals = rawNumber.substringAfter('.', "").substringBefore('e').substringBefore('E').length
                    val halfUnit = if (rawNumber.contains('e', ignoreCase = true)) 0.0 else 0.5 * 10.0.pow(-decimals)
                    val roundingTolerance = Rm4ConsistencyUnits.convertToOutput(halfUnit, claimedUnit, output.unit) ?: 0.0
                    val tolerance = max(ABSOLUTE_TOLERANCE, max(RELATIVE_TOLERANCE * max(abs(computedValue), 1.0), kotlin.math.abs(roundingTolerance) * 1.05))
                    if (abs(normalized - computedValue) > tolerance) {
                        val key = "${output.name}:${claimed}${claimedUnit.orEmpty()}"
                        if (seen.add(key)) {
                            issues += Rm4ConsistencyIssue(
                                outputName = name,
                                claimedValue = claimed,
                                computedValue = computedValue,
                                unit = output.unit,
                                kind = Rm4ConsistencyIssue.Kind.NUMERIC_MISMATCH,
                            )
                        }
                    }
                }

                val failurePattern = Regex(
                    "(?i)${Regex.escape(name)}[^。；;\\n]{0,14}(?:报错|计算失败|无法计算|无法求出|参数错误|求解失败)"
                )
                if (failurePattern.containsMatchIn(text) && namePattern.containsMatchIn(text)) {
                    val key = "${output.name}:failure"
                    if (seen.add(key)) {
                        issues += Rm4ConsistencyIssue(
                            outputName = name,
                            claimedValue = null,
                            computedValue = computedValue,
                            unit = output.unit,
                            kind = Rm4ConsistencyIssue.Kind.CLAIMED_FAILURE,
                        )
                    }
                }
            }
        }
        return issues
    }
}