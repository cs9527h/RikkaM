package me.rerere.rikkahub.ui.pages.history

/** 全局快捷命令（RM3-010）：纯数据 + 可测试过滤，UI 只负责跳转和本地化文案。 */
enum class QuickCommandId {
    NEW_CHAT,
    SEARCH_MESSAGES,
    FAVORITES,
    ASSISTANTS,
    BACKUP,
    BROWSER,
    SETTINGS,
}

data class QuickCommand(
    val id: QuickCommandId,
    val label: String,
    val keywords: String = "",
)

object QuickCommandFilter {
    /** 空白查询保留全部命令；多关键词按 AND 匹配标签或关键词，大小写不敏感。 */
    fun filter(query: String, commands: List<QuickCommand>): List<QuickCommand> {
        val tokens = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return commands
        return commands.filter { command ->
            val haystack = (command.label + " " + command.keywords).lowercase()
            tokens.all { it in haystack }
        }
    }
}
