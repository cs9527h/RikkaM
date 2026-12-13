package me.rerere.rikkahub.ui.pages.stats

import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale

/**
 * 用量台账的 CSV 导出。
 *
 * 导出的是一张统一的宽表：`section` 区分汇总、按天/月、模型、项目、来源，方便直接丢进
 * Excel/Sheets 透视。未知价格写空单元格，不写 0——0 会被求和当成「真的免费」。
 */
internal object UsageCsv {
    private const val LINE_END = "\r\n"

    private val columns = listOf(
        "section",
        "name",
        "date",
        "prompt_tokens",
        "completion_tokens",
        "cached_tokens",
        "cache_write_tokens",
        "reasoning_tokens",
        "total_tokens",
        "cost",
        "currency",
    )

    /**
     * @param unassignedLabel 没有固定项目（或项目已删除）的会话显示的名字，由界面按语言传入。
     */
    fun build(
        stats: UsageStats,
        unassignedLabel: String,
        generatedAt: LocalDateTime = LocalDateTime.now(),
    ): String {
        val rows = mutableListOf<List<String?>>()
        rows += columns

        rows += listOf(
            "total",
            "",
            generatedAt.toLocalDate().toString(),
            stats.totals.promptTokens.toString(),
            stats.totals.completionTokens.toString(),
            stats.totals.cachedTokens.toString(),
            stats.totals.cacheWriteTokens.toString(),
            stats.totals.reasoningTokens.toString(),
            (stats.totals.promptTokens + stats.totals.completionTokens).toString(),
            "",
            "",
        )

        stats.points.forEach { point ->
            rows += listOf(
                if (stats.byMonth) "month" else "day",
                "",
                if (stats.byMonth) monthKey(point.date) else point.date.toString(),
                point.promptTokens.toString(),
                point.completionTokens.toString(),
                point.cachedTokens.toString(),
                point.cacheWriteTokens.toString(),
                point.reasoningTokens.toString(),
                point.totalTokens.toString(),
                "",
                "",
            )
        }

        stats.models.forEach { model ->
            rows += listOf(
                "model",
                model.name.orEmpty(),
                "",
                model.promptTokens.toString(),
                model.completionTokens.toString(),
                model.cachedTokens.toString(),
                model.cacheWriteTokens.toString(),
                model.reasoningTokens.toString(),
                model.totalTokens.toString(),
                model.cost?.let { String.format(Locale.US, "%.6f", it) },
                model.currency?.code,
            )
        }

        stats.projects.forEach { project ->
            rows += listOf(
                "project",
                project.name ?: unassignedLabel,
                "",
                project.promptTokens.toString(),
                project.completionTokens.toString(),
                "",
                "",
                "",
                project.totalTokens.toString(),
                "",
                "",
            )
        }

        stats.sources.forEach { source ->
            rows += listOf(
                "source",
                source.source,
                "",
                source.promptTokens.toString(),
                source.completionTokens.toString(),
                source.cachedTokens.toString(),
                source.cacheWriteTokens.toString(),
                source.reasoningTokens.toString(),
                (source.promptTokens + source.completionTokens).toString(),
                "",
                "",
            )
        }

        return rows.joinToString(LINE_END) { row ->
            row.joinToString(",") { escape(it) }
        }
    }

    fun fileName(date: LocalDate = LocalDate.now()): String = "rikkahub-usage-$date.csv"

    /**
     * RFC 4180：含逗号、引号、换行的值整体加引号，内部引号翻倍。
     * 另外防 CSV 公式注入：以 = + - @ 开头的文本前加单引号，避免在表格软件里被当成公式执行。
     */
    internal fun escape(value: String?): String {
        val raw = value.orEmpty()
        val guarded = if (raw.startsWithAnyOf("=", "+", "-", "@")) "'$raw" else raw
        return if (guarded.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"" + guarded.replace("\"", "\"\"") + "\""
        } else {
            guarded
        }
    }

    private fun String.startsWithAnyOf(vararg prefixes: String): Boolean =
        prefixes.any { startsWith(it) }

    private fun monthKey(date: LocalDate): String =
        "%04d-%02d".format(Locale.US, date.year, date.monthValue)
}
