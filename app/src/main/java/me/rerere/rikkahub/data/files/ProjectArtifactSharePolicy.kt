package me.rerere.rikkahub.data.files

/**
 * 项目成果分享的纯策略：不属于 Android 层，便于 JVM 单测直接验证文件名和大小边界。
 * 分享只允许用户显式选择的文本成果，不扫描、不打包工作区其他文件。
 */
object ProjectArtifactSharePolicy {
    const val MAX_SHARE_BYTES: Int = 10 * 1024 * 1024
    private const val MAX_BASE_CHARS = 48
    private val allowedExtensions = setOf(
        "md", "markdown", "txt", "text", "kt", "kts", "java", "py", "js", "ts", "tsx", "jsx",
        "json", "jsonl", "csv", "tsv", "xml", "html", "htm", "css", "scss", "yaml", "yml",
        "toml", "ini", "properties", "gradle", "sql", "sh", "bash", "rst", "tex", "log",
    )

    /** 只保留可读字符，截断长度；扩展名不在白名单时降级为 .txt，避免伪造可执行文件。 */
    fun fileName(title: String, sourcePath: String): String {
        val rawExtension = sourcePath.substringAfterLast('.', "").lowercase()
        val extension = rawExtension.takeIf { it in allowedExtensions } ?: "txt"
        val base = title
            .filter { it.isLetterOrDigit() || it == '-' || it == '_' || it == ' ' }
            .trim()
            .replace(Regex("\\s+"), "-")
            .trim('-', '_')
            .take(MAX_BASE_CHARS)
            .ifBlank { "artifact" }
        return "$base.$extension"
    }

    /** 返回 null 表示可分享；否则是给用户看的中文原因。 */
    fun rejectionReason(text: String): String? {
        val bytes = text.toByteArray(Charsets.UTF_8).size
        return if (bytes > MAX_SHARE_BYTES) {
            "成果超过 ${MAX_SHARE_BYTES / 1024 / 1024}MB，分享前请先拆分"
        } else {
            null
        }
    }

    fun isTextExtension(path: String): Boolean =
        path.substringAfterLast('.', "").lowercase() in allowedExtensions
}
