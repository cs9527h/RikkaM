package me.rerere.rikkahub.ui.pages.extensions.workspace

/**
 * RM3-046：把 `git status --porcelain=v1 -b` 的真实输出解析成结构化状态。
 *
 * 之前只能把整段终端文本丢给用户看；这里把分支信息、领先/落后计数与每个文件的状态码拆出来，
 * 面板才能显示「已修改 / 新增 / 已删除 / 重命名」而不是一列两字母代号。
 *
 * 解析是纯函数，输入就是终端里那几行；不认识的行走「未知」而不是吞掉，避免面板安静地少显示文件。
 */
object GitStatusParser {
    /** 一个工作区条目的状态。两个字母保持 git 原义：X = 暂存区，Y = 工作区。 */
    data class Entry(
        val x: Char,
        val y: Char,
        val path: String,
        val originalPath: String? = null,
    ) {
        val staged: Boolean get() = x != ' ' && x != '?'
        val untracked: Boolean get() = x == '?' && y == '?'
        val conflicted: Boolean get() = x == 'U' || y == 'U' || (x == 'A' && y == 'A') || (x == 'D' && y == 'D')

        /** 面向 UI 的短标签，按「冲突 > 未跟踪 > 暂存 > 工作区」的优先级取一个。 */
        fun label(): String = when {
            conflicted -> "CONFLICT"
            untracked -> "UNTRACKED"
            x == 'A' -> "ADDED"
            x == 'D' || y == 'D' -> "DELETED"
            x == 'R' -> "RENAMED"
            x == 'M' || y == 'M' -> "MODIFIED"
            x == 'C' -> "COPIED"
            else -> "CHANGED"
        }
    }

    data class Status(
        val branch: String? = null,
        val upstream: String? = null,
        val ahead: Int = 0,
        val behind: Int = 0,
        val entries: List<Entry> = emptyList(),
    ) {
        val clean: Boolean get() = entries.isEmpty()
        val conflicts: Int get() = entries.count { it.conflicted }
    }

    private val HEADER = Regex("""^## (?<head>[^.\s]+)(?:\.\.\.(?<upstream>\S+))?(?: \[(?<track>[^\]]+)\])?$""")
    private val AHEAD = Regex("""ahead (\d+)""")
    private val BEHIND = Regex("""behind (\d+)""")

    /**
     * 解析整段输出。只接受以两个状态字符开头的行，其余（提示符、`git` 自己的说明、
     * 用户之前的历史输出）一律忽略——终端缓冲区里本来就混着别的东西。
     */
    fun parse(output: String): Status {
        var branch: String? = null
        var upstream: String? = null
        var ahead = 0
        var behind = 0
        val entries = mutableListOf<Entry>()
        output.lineSequence().forEach { raw ->
            val line = raw.trimEnd()
            if (line.startsWith("## ")) {
                HEADER.find(line)?.let { match ->
                    branch = match.groups["head"]?.value ?: branch
                    upstream = match.groups["upstream"]?.value
                    val track = match.groups["track"]?.value.orEmpty()
                    ahead = AHEAD.find(track)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                    behind = BEHIND.find(track)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                }
                return@forEach
            }
            val entry = parseEntry(line) ?: return@forEach
            entries += entry
        }
        return Status(branch, upstream, ahead, behind, entries)
    }

    private fun parseEntry(line: String): Entry? {
        if (line.length < 4) return null
        val x = line[0]
        val y = line[1]
        if (line[2] != ' ') return null
        if (!x.isStatusChar() || !y.isStatusChar()) return null
        val rest = line.substring(3)
        if (rest.isBlank()) return null
        // 重命名/复制：`R  old -> new`；路径里也可能出现 " -> "，按最后一次切分
        val arrow = rest.lastIndexOf(" -> ")
        if ((x == 'R' || x == 'C' || y == 'R' || y == 'C') && arrow > 0) {
            return Entry(x, y, unquote(rest.substring(arrow + 4)), unquote(rest.substring(0, arrow)))
        }
        return Entry(x, y, unquote(rest))
    }

    private fun Char.isStatusChar(): Boolean = this in " MADRCU?!"

    /** git 对含特殊字符的路径加双引号并转义；面板显示原样路径即可，去掉外层引号。 */
    private fun unquote(value: String): String {
        val trimmed = value.trim()
        if (trimmed.length >= 2 && trimmed.first() == '"' && trimmed.last() == '"') {
            return trimmed.substring(1, trimmed.length - 1)
                .replace("\\\"", "\"")
                .replace("\\\\", "\\")
        }
        return trimmed
    }

    /**
     * 从终端缓冲区里截出这次命令的输出：只取 `GIT_STATUS_SENTINEL` 之后的行，
     * 前面的历史输出（上一次命令、提示符）不参与解析。
     */
    fun extractAfter(transcript: String, sentinel: String): String {
        val index = transcript.lastIndexOf(sentinel)
        if (index < 0) return ""
        return transcript.substring(index + sentinel.length)
    }

    /** shell 里跑状态查询用的命令：`-b` 带分支，`--untracked-files=normal` 保留未跟踪目录。 */
    fun statusScript(dir: String): String =
        "cd ${RemoteGitWorkflow.quote(dir)} && git status --porcelain=v1 -b --untracked-files=normal"
}
