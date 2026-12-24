package me.rerere.rikkahub.data.ai.rm4

import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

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
        else -> String.format(Locale.US, "%.6g", value)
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
                        "\\s*(?:=|≈|约等于|约|等于|为|是)\\s*([-+]?\\d+(?:\\.\\d+)?(?:[eE][-+]?\\d+)?)"
                )
                numericPattern.findAll(text).forEach { match ->
                    val claimed = match.groupValues.getOrNull(1)?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return@forEach
                    val tolerance = max(ABSOLUTE_TOLERANCE, RELATIVE_TOLERANCE * max(abs(computedValue), 1.0))
                    if (abs(claimed - computedValue) > tolerance) {
                        val key = "${output.name}:${claimed}"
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