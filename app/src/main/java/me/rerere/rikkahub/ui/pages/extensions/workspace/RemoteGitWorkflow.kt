package me.rerere.rikkahub.ui.pages.extensions.workspace

enum class RemoteGitAction { STATUS, DIFF, COMMIT, PUSH, RECOVER }

data class RemoteGitCommand(val script: String)

/**
 * RM3-046：远程/本地终端 Git 工作流命令构造器。
 * 只允许在已授权工作区目录（含子目录）执行；推送必须由调用方显式确认，提交信息做 shell 转义。
 */
object RemoteGitWorkflow {
    fun normalizeDir(raw: String): String? {
        val input = raw.trim().replace('\\', '/')
        if (input.isEmpty() || !input.startsWith("/")) return null
        if (input.any { it.code < 0x20 || it == '\u007f' }) return null
        val segments = ArrayDeque<String>()
        input.split('/').filter { it.isNotEmpty() && it != "." }.forEach { part ->
            if (part == "..") {
                if (segments.isEmpty()) return null
                segments.removeLast()
            } else {
                segments.addLast(part)
            }
        }
        return "/" + segments.joinToString("/")
    }

    fun isAuthorized(root: String, targetDir: String): Boolean {
        val normalizedRoot = normalizeDir(root) ?: return false
        val normalizedTarget = normalizeDir(targetDir) ?: return false
        return normalizedTarget == normalizedRoot || normalizedTarget.startsWith("$normalizedRoot/")
    }

    fun quote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    /** 仓库内相对路径：禁止绝对路径、`..` 与控制字符，避免暂存/差异命令越出授权目录。 */
    fun normalizeRepoPath(raw: String): String? {
        val input = raw.trim().replace('\\', '/')
        if (input.isEmpty() || input.startsWith("/")) return null
        if (input.any { it.code < 0x20 || it == '\u007f' }) return null
        val segments = input.split('/').filter { it.isNotEmpty() && it != "." }
        if (segments.isEmpty() || segments.any { it == ".." }) return null
        return segments.joinToString("/")
    }

    /** RM3-046：逐文件暂存，`--` 阻断以 `-` 开头的路径被当作 git 选项。 */
    fun stageFile(root: String, targetDir: String, path: String): RemoteGitCommand? {
        if (!isAuthorized(root, targetDir)) return null
        val dir = normalizeDir(targetDir) ?: return null
        val repoPath = normalizeRepoPath(path) ?: return null
        return RemoteGitCommand("cd ${quote(dir)} && git add -- ${quote(repoPath)}")
    }

    /** RM3-046：查看单个文件的差异，路径同样只允许仓库内相对路径。 */
    fun diffFile(root: String, targetDir: String, path: String): RemoteGitCommand? {
        if (!isAuthorized(root, targetDir)) return null
        val dir = normalizeDir(targetDir) ?: return null
        val repoPath = normalizeRepoPath(path) ?: return null
        return RemoteGitCommand("cd ${quote(dir)} && git diff -- ${quote(repoPath)}")
    }

    fun build(
        root: String,
        targetDir: String,
        action: RemoteGitAction,
        message: String = "",
        allowPush: Boolean = false,
    ): RemoteGitCommand? {
        if (!isAuthorized(root, targetDir)) return null
        val dir = normalizeDir(targetDir) ?: return null
        val prefix = "cd ${quote(dir)} && "
        val script = when (action) {
            RemoteGitAction.STATUS -> "git status --short --branch"
            RemoteGitAction.DIFF -> "git diff --stat && git diff"
            RemoteGitAction.COMMIT -> {
                val clean = message.replace(Regex("[\\r\\n\\u0000-\\u001f]"), " ").trim()
                if (clean.isEmpty()) return null
                "git add -A && git commit -m ${quote(clean)}"
            }
            RemoteGitAction.PUSH -> {
                if (!allowPush) return null
                "git push"
            }
            RemoteGitAction.RECOVER -> "git status --porcelain=v1 && git diff --stat"
        }
        return RemoteGitCommand(prefix + script)
    }
}
