package me.rerere.rikkahub.data.document

/** 一行差异。行号从 1 开始；新增行没有旧行号，删除行没有新行号。 */
data class DiffLine(
    val kind: Kind,
    val text: String,
    val oldLine: Int? = null,
    val newLine: Int? = null,
) {
    enum class Kind { SAME, ADDED, REMOVED }
}

data class TextDiffResult(
    val lines: List<DiffLine>,
    /** 输入过大时退化为整段删除/新增，界面必须明确提示不是逐行精确差异。 */
    val truncated: Boolean = false,
)

/**
 * 长文本/代码编辑器的行级差异。
 *
 * 只做展示用途：先剥离公共前后缀，再对中间部分做 LCS。LCS 的 DP 上限固定，
 * 超过上限时返回整段替换并标记 truncated，避免在手机上因超大文件卡死或 OOM。
 */
object TextDiff {
    private const val MAX_DP_CELLS = 600_000
    private const val MAX_OUTPUT_LINES = 4_000

    fun diff(oldText: String, newText: String): TextDiffResult {
        val oldLines = lines(oldText)
        val newLines = lines(newText)

        var prefix = 0
        while (prefix < oldLines.size && prefix < newLines.size && oldLines[prefix] == newLines[prefix]) {
            prefix++
        }
        var suffix = 0
        while (
            suffix < oldLines.size - prefix &&
            suffix < newLines.size - prefix &&
            oldLines[oldLines.lastIndex - suffix] == newLines[newLines.lastIndex - suffix]
        ) {
            suffix++
        }

        val oldMid = oldLines.subList(prefix, oldLines.size - suffix)
        val newMid = newLines.subList(prefix, newLines.size - suffix)
        val result = ArrayList<DiffLine>(minOf(MAX_OUTPUT_LINES, oldLines.size + newLines.size))
        var truncated = false

        fun add(line: DiffLine): Boolean {
            if (result.size >= MAX_OUTPUT_LINES) {
                truncated = true
                return false
            }
            result += line
            return true
        }

        for (index in 0 until prefix) {
            if (!add(DiffLine(DiffLine.Kind.SAME, oldLines[index], index + 1, index + 1))) break
        }

        if (result.size < MAX_OUTPUT_LINES) {
            if (oldMid.size.toLong() * newMid.size.toLong() > MAX_DP_CELLS) {
                truncated = true
                oldMid.forEachIndexed { index, text ->
                    if (!add(DiffLine(DiffLine.Kind.REMOVED, text, prefix + index + 1, null))) return@forEachIndexed
                }
                newMid.forEachIndexed { index, text ->
                    if (result.size < MAX_OUTPUT_LINES) {
                        add(DiffLine(DiffLine.Kind.ADDED, text, null, prefix + index + 1))
                    }
                }
            } else {
                appendLcs(result, oldMid, newMid, prefix, ::add)
            }
        } else {
            truncated = true
        }

        if (result.size < MAX_OUTPUT_LINES) {
            for (index in suffix downTo 1) {
                val oldIndex = oldLines.size - index
                val newIndex = newLines.size - index
                if (!add(DiffLine(DiffLine.Kind.SAME, oldLines[oldIndex], oldIndex + 1, newIndex + 1))) break
            }
        } else {
            truncated = true
        }
        return TextDiffResult(result, truncated)
    }

    private fun appendLcs(
        out: MutableList<DiffLine>,
        oldLines: List<String>,
        newLines: List<String>,
        prefix: Int,
        add: (DiffLine) -> Boolean,
    ) {
        val rows = oldLines.size + 1
        val cols = newLines.size + 1
        val dp = IntArray(rows * cols)
        for (i in oldLines.size - 1 downTo 0) {
            for (j in newLines.size - 1 downTo 0) {
                dp[i * cols + j] = if (oldLines[i] == newLines[j]) {
                    dp[(i + 1) * cols + j + 1] + 1
                } else {
                    maxOf(dp[(i + 1) * cols + j], dp[i * cols + j + 1])
                }
            }
        }

        var i = 0
        var j = 0
        while (i < oldLines.size || j < newLines.size) {
            when {
                i < oldLines.size && j < newLines.size && oldLines[i] == newLines[j] -> {
                    if (!add(DiffLine(DiffLine.Kind.SAME, oldLines[i], prefix + i + 1, prefix + j + 1))) return
                    i++
                    j++
                }

                j >= newLines.size || (i < oldLines.size && dp[(i + 1) * cols + j] >= dp[i * cols + j + 1]) -> {
                    if (!add(DiffLine(DiffLine.Kind.REMOVED, oldLines[i], prefix + i + 1, null))) return
                    i++
                }

                else -> {
                    if (!add(DiffLine(DiffLine.Kind.ADDED, newLines[j], null, prefix + j + 1))) return
                    j++
                }
            }
        }
    }

    private fun lines(text: String): List<String> {
        val normalized = text.replace("\r\n", "\n").replace('\r', '\n')
        return if (normalized.isEmpty()) emptyList() else normalized.split('\n')
    }
}
