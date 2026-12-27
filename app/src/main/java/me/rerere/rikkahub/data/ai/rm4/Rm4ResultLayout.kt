package me.rerere.rikkahub.data.ai.rm4

import kotlin.math.abs
import kotlin.math.floor

/** 结果区中单个输出经过本地求值后的展示模型。 */
data class Rm4ResultRow(
    val output: Rm4ScienceOutput,
    val result: Rm4ScienceResult<Double>,
    val formattedNumber: String,
    val unit: String,
    val displayText: String,
    val isPrimary: Boolean,
    val isError: Boolean,
)

/** 结果区布局计划：协议语义决定主/次结果，缺少语义字段时退化为确定性的同等结果网格。 */
data class Rm4ResultPlan(
    val primary: Rm4ResultRow?,
    val secondary: List<Rm4ResultRow>,
    val equalGrid: Boolean,
    val columns: Int,
    val removedDuplicates: Int,
) {
    val rows: List<Rm4ResultRow> get() = listOfNotNull(primary) + secondary
}

/**
 * 4.2.1 通用计算结果布局（纯逻辑，供 Compose 与 JVM 单测共用）。
 *
 * - 显式 `primary=true` 的输出成为唯一主结果；重复标记时只取第一个，避免协议异常导致多个主结果；
 * - 没有显式主结果且只有一个输出时，该输出自动成为主结果；
 * - 没有显式主结果且有多个输出时，不猜测变量名或学科，所有输出按同等结果进入自适应网格；
 * - 相同表达式（忽略空白）+ 相同单位的输出只展示一次，避免重复数字；
 * - 展示数值至少保留 6 位有效数字，内部求值仍保持 Double 原始精度。
 */
object Rm4ResultLayout {
    fun plan(
        outputs: List<Rm4ScienceOutput>,
        results: List<Rm4ScienceResult<Double>>,
        availableWidthDp: Float = 360f,
        fontScale: Float = 1f,
        maxColumns: Int = 2,
    ): Rm4ResultPlan {
        val deduped = mutableListOf<Pair<Rm4ScienceOutput, Rm4ScienceResult<Double>>>()
        val seen = mutableSetOf<String>()
        var removed = 0
        outputs.forEachIndexed { index, output ->
            val key = normalizeKey(output)
            if (!seen.add(key)) {
                removed++
                return@forEachIndexed
            }
            val result = results.getOrNull(index) ?: Rm4ScienceResult(
                value = null,
                status = Rm4ScienceStatus.ERROR,
                message = "缺少本地求值结果",
            )
            deduped += output to result
        }

        val explicitPrimaryIndex = deduped.indexOfFirst { it.first.primary }
        val singleIsPrimary = explicitPrimaryIndex < 0 && deduped.size == 1
        val rows = deduped.mapIndexed { index, (output, result) ->
            val number = result.value?.let { Rm4DisplayFormat.outputNumber(it, output.digits) } ?: "—"
            val unit = output.unit.trim()
            val text = buildString {
                append(output.name)
                append(" = ")
                append(number)
                if (unit.isNotBlank()) append(' ').append(unit)
            }
            Rm4ResultRow(
                output = output,
                result = result,
                formattedNumber = number,
                unit = unit,
                displayText = text,
                isPrimary = index == explicitPrimaryIndex || (singleIsPrimary && index == 0),
                isError = !result.ok,
            )
        }
        val primary = rows.firstOrNull { it.isPrimary }
        val secondary = rows.filterNot { it.isPrimary }
        val equalGrid = explicitPrimaryIndex < 0 && rows.size > 1
        val columns = if (primary != null && secondary.isEmpty()) 1 else columnsFor(
            availableWidthDp = availableWidthDp,
            fontScale = fontScale,
            count = secondary.size.coerceAtLeast(1),
            maxColumns = maxColumns,
        )
        return Rm4ResultPlan(
            primary = primary,
            secondary = secondary,
            equalGrid = equalGrid,
            columns = columns,
            removedDuplicates = removed,
        )
    }

    /** 自适应列数：窄屏或大字号强制单列；常规手机两列；平板/横屏最多三列（受显示模式限制）。 */
    fun columnsFor(availableWidthDp: Float, fontScale: Float, count: Int, maxColumns: Int): Int {
        if (count <= 1) return 1
        val safeMax = maxColumns.coerceIn(1, 3)
        if (safeMax <= 1) return 1
        if (!availableWidthDp.isFinite() || availableWidthDp < 340f) return 1
        if (fontScale >= 1.5f) return 1
        if (fontScale >= 1.25f) return 2.coerceAtMost(safeMax)
        if (availableWidthDp < 600f) return 2.coerceAtMost(safeMax)
        return if (count >= 5) 3.coerceAtMost(safeMax) else 2.coerceAtMost(safeMax)
    }

    private fun normalizeKey(output: Rm4ScienceOutput): String {
        val expression = output.expression.trim().replace(Regex("\\s+"), "").lowercase()
        val unit = output.unit.trim().lowercase()
        return "$expression|$unit"
    }
}
