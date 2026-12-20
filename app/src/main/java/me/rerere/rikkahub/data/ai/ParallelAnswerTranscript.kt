package me.rerere.rikkahub.data.ai

/**
 * RM3-004：把一次多模型并行对比落成一条真实会话。
 *
 * 页面上的分支卡片是临时状态，进程一退就没了。用户要能回看「同一提示词下几个模型各自答了什么」，
 * 所以这里把已完成的分支写成会话节点：一条用户消息（原始提示词）+ 每个分支一条助手消息。
 *
 * 只做纯数据构造，不碰数据库和协程：状态机（谁算完成、失败怎么标）在 [ParallelResponseCoordinator]，
 * 落库在 `ParallelAnswerVM`，两者都能各自单独测。
 */
object ParallelAnswerTranscript {
    /** 一条分支在会话里的样子。text 为空只可能是失败或取消，仍保留标记，便于回看谁没答。 */
    data class Branch(
        val label: String,
        val modelId: String?,
        val status: String,
        val text: String,
        val usageTokens: Int = 0,
        val durationMs: Long = 0,
    ) {
        val hasContent: Boolean get() = text.isNotBlank()
    }

    /** 会话语义上的标题：提示词第一行，超长截断，空提示词给固定标题。 */
    fun title(prompt: String, maxChars: Int = 40): String {
        val firstLine = prompt.trim().lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        if (firstLine.isEmpty()) return "(并行回答)"
        return if (firstLine.length <= maxChars) firstLine else firstLine.take(maxChars - 1) + "…"
    }

    /** 分支在会话里的正文：模型名 + 状态与耗时 + 原文；没有正文时写清原因，而不是留一条空气泡。 */
    fun branchText(branch: Branch): String {
        val header = buildString {
            append("**").append(branch.label).append("**")
            branch.modelId?.takeIf { it.isNotBlank() }?.let { append(" · `").append(it).append('`') }
            append(" · ").append(branch.status)
            if (branch.hasContent) {
                if (branch.durationMs > 0) append(" · ").append(formatDuration(branch.durationMs))
                if (branch.usageTokens > 0) append(" · ").append(branch.usageTokens).append(" tokens")
            }
        }
        val body = if (branch.hasContent) {
            branch.text.trim()
        } else {
            when (branch.status) {
                "FAILED" -> "（未产生回答：该分支失败）"
                "CANCELLED" -> "（未产生回答：已取消）"
                "RUNNING" -> "（未产生回答：仍在生成）"
                else -> "（未产生回答）"
            }
        }
        return "$header\n\n$body"
    }

    /** 汇总用的 Markdown：复制、分享、落库共用同一份文本，避免三处格式各不相同。 */
    fun markdown(prompt: String, branches: List<Branch>): String = buildString {
        // 提示词只保留在引用块里，标题用固定文案，避免同一句提示词在导出文本里出现两次。
        append("# 并行回答\n\n")
        if (prompt.isNotBlank()) append("> ").append(prompt.trim().replace("\n", "\n> ")).append("\n\n")
        branches.forEach { branch ->
            append("## ").append(branch.label)
            branch.modelId?.takeIf { it.isNotBlank() }?.let { append(" (").append(it).append(')') }
            append(' ').append(branch.status)
            if (branch.hasContent && branch.durationMs > 0) append(' ').append(formatDuration(branch.durationMs))
            append("\n\n").append(branchText(branch).substringAfter("\n\n")).append("\n\n")
        }
    }

    /**
     * 可以写回会话的分支：只要有一条真的产出了文字。全是失败/取消时不让用户点，
     * 因为落库只会得到一条没有内容的会话。
     */
    fun saveable(branches: List<Branch>): List<Branch> = branches.filter { it.hasContent }

    /** 写回/复制按钮旁的摘要：有内容分支数 / 全部分支数，例如 "1/2"。 */
    fun summarize(branches: List<Branch>): String = "${branches.count { it.hasContent }}/${branches.size}"

    fun formatDuration(millis: Long): String {
        if (millis < 1000) return "${millis}ms"
        val seconds = millis / 1000.0
        return if (seconds < 60) String.format(java.util.Locale.US, "%.1fs", seconds) else {
            val minutes = (seconds / 60).toInt()
            String.format(java.util.Locale.US, "%dm%02ds", minutes, (seconds - minutes * 60).toInt())
        }
    }
}
