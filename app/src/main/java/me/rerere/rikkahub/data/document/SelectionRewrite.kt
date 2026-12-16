package me.rerere.rikkahub.data.document

/**
 * RM3-008 选区局部改写。
 *
 * 用户明确选中的 UTF-16 范围才允许改写；改写前后除该范围外的文本必须逐字符不变。
 * 授权时记录文档标识、修订号、选中原文与文档长度，应用到已经变化的文档会被拒绝，
 * 避免旧选区误改到别的文字上。撤销只还原该选区，不覆盖选区之外的新编辑。
 */
data class SelectionRange(val start: Int, val end: Int) {
    val length: Int get() = if (end > start) end - start else 0
}

/** 一次改写的授权凭据；只有它能让 [SelectionRewrite.apply] 修改对应选区。 */
data class SelectionAuthorization(
    val documentId: String,
    val revision: Long,
    val range: SelectionRange,
    val selectedText: String,
    val documentLength: Int,
)

data class SelectionRewriteRecord(
    val documentId: String,
    val range: SelectionRange,
    val before: String,
    val after: String,
    val revisionBefore: Long,
    val revisionAfter: Long,
) {
    /** 应用后选区的新范围，供界面重新高亮改写结果。 */
    val rewrittenRange: SelectionRange get() = SelectionRange(range.start, range.start + after.length)
}

enum class SelectionRewriteRejection {
    INVALID_DOCUMENT,
    OUT_OF_BOUNDS,
    EMPTY_SELECTION,
    SURROGATE_SPLIT,
    BLANK_SELECTION,
    STALE_DOCUMENT,
    BLANK_REPLACEMENT,
    STALE_REWRITE,
}

sealed interface SelectionAuthorizationResult {
    data class Authorized(val authorization: SelectionAuthorization) : SelectionAuthorizationResult
    data class Rejected(val reason: SelectionRewriteRejection) : SelectionAuthorizationResult
}

sealed interface SelectionRewriteResult {
    data class Applied(val text: String, val record: SelectionRewriteRecord) : SelectionRewriteResult
    data class Rejected(val reason: SelectionRewriteRejection) : SelectionRewriteResult
}

sealed interface SelectionUndoResult {
    data class Restored(val text: String, val revision: Long) : SelectionUndoResult
    data class Rejected(val reason: SelectionRewriteRejection) : SelectionUndoResult
}

object SelectionRewrite {
    /** 校验用户显式给出的选区并生成凭据；反向选区按 [min, max) 归一，与系统选择一致。 */
    fun authorize(
        documentId: String,
        revision: Long,
        text: String,
        start: Int,
        end: Int,
    ): SelectionAuthorizationResult {
        if (documentId.isBlank() || revision < 0) {
            return SelectionAuthorizationResult.Rejected(SelectionRewriteRejection.INVALID_DOCUMENT)
        }
        val from = minOf(start, end)
        val until = maxOf(start, end)
        if (from < 0 || until > text.length) {
            return SelectionAuthorizationResult.Rejected(SelectionRewriteRejection.OUT_OF_BOUNDS)
        }
        if (from == until) {
            return SelectionAuthorizationResult.Rejected(SelectionRewriteRejection.EMPTY_SELECTION)
        }
        if (splitsSurrogate(text, from) || splitsSurrogate(text, until)) {
            return SelectionAuthorizationResult.Rejected(SelectionRewriteRejection.SURROGATE_SPLIT)
        }
        val selected = text.substring(from, until)
        if (selected.isBlank()) {
            return SelectionAuthorizationResult.Rejected(SelectionRewriteRejection.BLANK_SELECTION)
        }
        return SelectionAuthorizationResult.Authorized(
            SelectionAuthorization(
                documentId = documentId,
                revision = revision,
                range = SelectionRange(from, until),
                selectedText = selected,
                documentLength = text.length,
            )
        )
    }

    /**
     * 把 [replacement] 写入授权选区。只构造 `原文前缀 + replacement + 原文后缀`，
     * 因此选区之外的文本在结构上不可能被改动；原文与授权快照不一致时拒绝。
     */
    fun apply(
        text: String,
        authorization: SelectionAuthorization,
        replacement: String,
    ): SelectionRewriteResult {
        val range = authorization.range
        if (range.start < 0 || range.end > text.length || range.end <= range.start) {
            return SelectionRewriteResult.Rejected(SelectionRewriteRejection.STALE_DOCUMENT)
        }
        if (text.length != authorization.documentLength ||
            text.substring(range.start, range.end) != authorization.selectedText
        ) {
            return SelectionRewriteResult.Rejected(SelectionRewriteRejection.STALE_DOCUMENT)
        }
        if (replacement.isBlank()) {
            return SelectionRewriteResult.Rejected(SelectionRewriteRejection.BLANK_REPLACEMENT)
        }
        val prefix = text.substring(0, range.start)
        val suffix = text.substring(range.end)
        val rewritten = prefix + replacement + suffix
        return SelectionRewriteResult.Applied(
            text = rewritten,
            record = SelectionRewriteRecord(
                documentId = authorization.documentId,
                range = range,
                before = authorization.selectedText,
                after = replacement,
                revisionBefore = authorization.revision,
                revisionAfter = authorization.revision + 1,
            ),
        )
    }

    /** 当前文本仍保留这次改写的选区内容时，只把该选区还原为原文。 */
    fun undo(currentText: String, record: SelectionRewriteRecord): SelectionUndoResult {
        val start = record.range.start
        val end = start + record.after.length
        if (start < 0 || end > currentText.length) {
            return SelectionUndoResult.Rejected(SelectionRewriteRejection.STALE_REWRITE)
        }
        if (currentText.substring(start, end) != record.after) {
            return SelectionUndoResult.Rejected(SelectionRewriteRejection.STALE_REWRITE)
        }
        val restored = currentText.substring(0, start) + record.before + currentText.substring(end)
        return SelectionUndoResult.Restored(restored, record.revisionAfter + 1)
    }


    /**
     * 清理模型输出：去掉整体包裹的 Markdown 代码围栏和首尾空白，便于直接作为替换文本。
     * 只在一个完整围栏包裹整段输出时剥离；正文中的代码块保持原样。
     */
    fun normalizeModelOutput(raw: String): String {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("```") || !trimmed.endsWith("```") || trimmed.length < 6) return trimmed
        val firstBreak = trimmed.indexOf('\n')
        if (firstBreak == -1) return trimmed
        val body = trimmed.substring(firstBreak + 1, trimmed.length - 3)
        // 正文里还有未配对围栏时说明不是“整段被包起来”，保持原样更安全
        if (body.contains("```")) return trimmed
        return body.trim()
    }

/**
 * RM3-008 选区局部改写的指令。只把用户授权的选区和改写要求交给模型，
 * 模型只返回替换选中片段的文本，不返回整篇或解释，避免越界改动其他内容。
 */
internal fun buildSelectionRewritePrompt(
    selectedText: String,
    instruction: String,
    locale: String,
): String = buildString {
    appendLine(
        """
        Rewrite ONLY the selected fragment below according to the user's instruction.
        Return only the rewritten fragment, with no explanation, no markdown code fence around the whole answer, and no extra commentary.

        Rules:
        - Change only the text between the <selection> tags. Do not add or remove unrelated content.
        - Keep the original language unless the instruction explicitly asks to change it.
        - Preserve Markdown structure, line breaks, code, links, numbers and names unless the instruction asks to change them.
        - If the instruction is unclear, keep the text almost unchanged instead of inventing facts.
        - The reply will be used verbatim as the replacement for the selection; examples and explanations will be rejected.
        """.trimIndent()
    )
    appendLine()
    appendLine("<selection>")
    appendLine(selectedText)
    appendLine("</selection>")
    appendLine()
    appendLine("User instruction:")
    appendLine(instruction.trim().ifBlank { "Improve clarity and fluency without changing the meaning." })
    appendLine()
    append("Write the replacement fragment in: $locale")
}.trimEnd()
    private fun splitsSurrogate(text: String, index: Int): Boolean =
        index > 0 && index < text.length &&
            text[index - 1].isHighSurrogate() && text[index].isLowSurrogate()
}