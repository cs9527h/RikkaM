package me.rerere.rikkahub.ui.pages.extensions.workspace

/**
 * RM3-046：把真实 `git diff` 输出拆成带类型的一行行，供面板逐行着色。
 * 只做展示分类，不改写内容；解析从第一个 `diff --git` 开始，避免把终端里的命令回显当差异。
 */
object GitDiffParser {
    enum class LineKind { META, HUNK, ADDED, REMOVED, CONTEXT, NO_NEWLINE }

    data class Line(val kind: LineKind, val text: String)

    fun parse(output: String): List<Line> {
        val lines = output.lines()
        val start = lines.indexOfFirst { it.startsWith("diff --git ") }
        if (start < 0) return emptyList()
        return lines.drop(start).mapNotNull { raw ->
            val line = raw.trimEnd('\r')
            when {
                line.startsWith("@@") -> Line(LineKind.HUNK, line)
                line.startsWith("+++ ") || line.startsWith("--- ") ||
                    line.startsWith("diff --git ") || line.startsWith("index ") ||
                    line.startsWith("new file") || line.startsWith("deleted file") ||
                    line.startsWith("old mode") || line.startsWith("new mode") ||
                    line.startsWith("similarity index") || line.startsWith("rename from") ||
                    line.startsWith("rename to") || line.startsWith("Binary files") ->
                    Line(LineKind.META, line)
                line.startsWith("\\ No newline") -> Line(LineKind.NO_NEWLINE, line)
                line.startsWith("+") -> Line(LineKind.ADDED, line)
                line.startsWith("-") -> Line(LineKind.REMOVED, line)
                else -> Line(LineKind.CONTEXT, line)
            }
        }
    }
}
