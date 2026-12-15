package me.rerere.rikkahub.ui.pages.browser

import kotlinx.serialization.json.Json
import java.io.File

/**
 * 轨迹脱敏：轨迹文件会被导出/分享，URL 里的 token、cookie、签名和用户输入都不能原样落盘。
 * 用户输入只保留长度（见 [BrowserAutomationRuntime] 的 `sensitive` 处理）。
 */
object BrowserTraceRedactor {
    private val sensitiveKeys = setOf(
        "token", "access_token", "refresh_token", "id_token", "auth", "authorization",
        "api_key", "apikey", "key", "secret", "client_secret", "password", "passwd", "pwd",
        "cookie", "set-cookie", "session", "sessionid", "sid", "sig", "signature",
        "ticket", "nonce", "code", "state",
    )

    private val queryPair = Regex("([?&;])([A-Za-z0-9_.-]{1,40})=([^&\\s\"']{1,512})")

    fun isSensitiveKey(key: String): Boolean {
        val normalized = key.lowercase()
        return normalized in sensitiveKeys ||
            "token" in normalized ||
            "secret" in normalized ||
            "cookie" in normalized ||
            "password" in normalized ||
            normalized.endsWith("key")
    }

    /** 保留 origin/path，敏感查询参数的值替换成 `***`，fragment 直接丢掉。 */
    fun redactUrl(url: String): String {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return ""
        val withoutFragment = trimmed.substringBefore('#')
        val base = withoutFragment.substringBefore('?')
        val query = withoutFragment.substringAfter('?', "")
        if (query.isEmpty()) return base.take(512)
        val redacted = query.split('&').map { pair ->
            val key = pair.substringBefore('=')
            val value = pair.substringAfter('=', "")
            if (value.isEmpty()) pair else if (isSensitiveKey(key)) "$key=***" else pair
        }.joinToString("&")
        return "$base?$redacted".take(512)
    }

    /** 任意文本里的 `k=v` 敏感对也要掩掉（错误信息、重定向地址都可能带 token）。 */
    fun redactText(text: String): String {
        if (text.isEmpty()) return text
        return queryPair.replace(text) { match ->
            val separator = match.groupValues[1]
            val key = match.groupValues[2]
            if (isSensitiveKey(key)) "$separator$key=***" else match.value
        }.take(512)
    }

    /** URL 字段走 [redactUrl]（连 fragment 一起丢），普通文本走 [redactText]。 */
    fun redactField(value: String): String {
        val trimmed = value.trim()
        return if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
            redactUrl(trimmed)
        } else {
            redactText(value)
        }
    }

    fun redact(entry: BrowserTraceEntry): BrowserTraceEntry = entry.copy(
        target = redactField(entry.target),
        detail = redactField(entry.detail),
        pageId = entry.pageId.take(64),
        host = entry.host.take(80),
    )
}

/**
 * 轨迹落盘：`filesDir/browser_traces/run-<runId>.jsonl`。
 *
 * 约束（RM3-077 第二阶段）：
 * - 单个 run 文件超过 [maxFileBytes]（默认 2 MB）时按「保留最新」重写，文件永远不超限；
 * - 最多保留最近 [maxRuns]（默认 5）个 run 文件，更旧的直接删；
 * - 启动恢复读最近一个 run；
 * - 写进去的每一条都先过 [BrowserTraceRedactor]。
 */
class BrowserTraceStore(
    private val root: File,
    private val maxFileBytes: Long = DEFAULT_MAX_FILE_BYTES,
    private val maxRuns: Int = DEFAULT_MAX_RUNS,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun directory(): File = root.apply { if (!exists()) mkdirs() }

    fun runFile(runId: String): File = File(directory(), "run-${safeRunId(runId)}.jsonl")

    fun append(runId: String, entry: BrowserTraceEntry) {
        val file = runFile(runId)
        file.parentFile?.mkdirs()
        runCatching {
            file.appendText(json.encodeToString(BrowserTraceEntry.serializer(), BrowserTraceRedactor.redact(entry)) + "\n")
            trim(file)
            // 刚写进去的这个 run 不能被自己的轮转删掉。
            prune(except = runId)
        }
    }

    fun load(runId: String): List<BrowserTraceEntry> = readFile(runFile(runId))

    /** 最近一次 run 的轨迹，用于冷启动恢复。 */
    fun loadLatest(): List<BrowserTraceEntry> = runs().firstOrNull()?.let(::readFile).orEmpty()

    /** 最近一个 run 的标识（文件名里的那段），没有则返回 null。 */
    fun latestRunId(): String? = runs().firstOrNull()?.nameWithoutExtension?.removePrefix("run-")

    /** 按最后修改时间倒序的 run 文件。 */
    fun runs(): List<File> = directory()
        .listFiles()
        ?.filter { it.isFile && it.name.startsWith("run-") && it.name.endsWith(".jsonl") }
        ?.sortedByDescending { it.lastModified() }
        .orEmpty()

    /**
     * 只保留最近 [keep] 个 run。[except] 是刚写入的那个 run：它要占一个名额，
     * 不能出现「写进去就被自己轮转掉」的情况。
     */
    fun prune(keep: Int = maxRuns, except: String? = null) {
        val keepFile = except?.let { runFile(it).name }
        val all = runs()
        val protected = if (keepFile != null && all.any { it.name == keepFile }) 1 else 0
        val budget = (keep - protected).coerceAtLeast(1)
        all.filter { it.name != keepFile }.drop(budget).forEach { runCatching { it.delete() } }
    }

    /** 导出（分享）用：已经是脱敏后的 JSONL，直接复制。 */
    fun export(runId: String, target: File): Long {
        val source = runFile(runId)
        if (!source.isFile) return 0L
        target.parentFile?.mkdirs()
        target.writeText(source.readText())
        return target.length()
    }

    fun clear() {
        runs().forEach { runCatching { it.delete() } }
    }

    private fun readFile(file: File): List<BrowserTraceEntry> {
        if (!file.isFile) return emptyList()
        return runCatching {
            file.readLines()
                .filter { it.isNotBlank() }
                .mapNotNull { line -> runCatching { json.decodeFromString(BrowserTraceEntry.serializer(), line) }.getOrNull() }
        }.getOrDefault(emptyList())
    }

    /** 超限时从尾部往回留，保证最新记录一定在。 */
    private fun trim(file: File) {
        if (file.length() <= maxFileBytes) return
        val lines = runCatching { file.readLines() }.getOrDefault(emptyList())
        val budget = (maxFileBytes * 3 / 4).toInt().coerceAtLeast(1)
        val kept = ArrayDeque<String>()
        var used = 0
        for (line in lines.asReversed()) {
            val cost = line.length + 1
            if (used + cost > budget) break
            kept.addFirst(line)
            used += cost
        }
        file.writeText(kept.joinToString("\n", postfix = "\n"))
    }

    private fun safeRunId(runId: String): String {
        val filtered = runId.filter { it.isLetterOrDigit() || it == '-' || it == '_' }
        return filtered.ifEmpty { "anonymous" }.take(64)
    }

    companion object {
        const val DEFAULT_MAX_FILE_BYTES = 2L * 1024 * 1024
        const val DEFAULT_MAX_RUNS = 5
    }
}