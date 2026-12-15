package me.rerere.rikkahub.ui.pages.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * RM3-077 轨迹持久化：JSONL 落盘、冷启动恢复、200 条内存上限、2 MB 单文件上限、
 * 最近 5 个 run、导出、以及「URL 里的令牌不能原样写进文件」这条脱敏要求。
 */
class BrowserTraceStoreTest {
    private fun store(maxFileBytes: Long = BrowserTraceStore.DEFAULT_MAX_FILE_BYTES, maxRuns: Int = 5): BrowserTraceStore =
        BrowserTraceStore(Files.createTempDirectory("browser-trace").toFile(), maxFileBytes, maxRuns)

    private fun entry(
        seq: Int,
        target: String = "https://example.com/page",
        detail: String = "",
        kind: BrowserActionKind = BrowserActionKind.NAVIGATE,
    ): BrowserTraceEntry = BrowserTraceEntry(
        seq = seq,
        atMillis = 1_000L + seq,
        kind = kind.code,
        outcome = BrowserActionOutcome.OK.code,
        target = target,
        detail = detail,
        pageId = "page-1",
        host = "example.com",
    )

    @Test
    fun appendWritesRedactedJsonLinesAndLoadRestoresThem() {
        val dir = Files.createTempDirectory("browser-trace-restore").toFile()
        val first = BrowserTraceStore(dir)
        first.append("run-1", entry(1, target = "https://api.example.com/cb?token=SECRET&q=1#access_token=abc"))
        first.append("run-1", entry(2, target = "https://example.com/page", detail = "重定向到 ?cookie=abc123 被拒绝"))

        // 冷启动：新实例读同一个目录，轨迹要能恢复，且敏感值已经脱敏。
        val second = BrowserTraceStore(dir)
        val restored = second.loadLatest()
        assertEquals(2, restored.size)
        assertEquals("run-1", second.latestRunId())
        val raw = second.runFile("run-1").readText()
        assertFalse(raw.contains("SECRET"))
        assertFalse(raw.contains("access_token=abc"))
        assertFalse(raw.contains("abc123"))
        assertTrue(raw.contains("token=***"))
        assertFalse(raw.contains("#access_token"))
    }

    @Test
    fun prunesToTheMostRecentRuns() {
        val store = store(maxRuns = 5)
        (1..7).forEach { index ->
            val file = store.runFile("$index")
            file.writeText("{\"seq\":$index}\n")
            // 文件修改时间决定「新旧」，这里显式拉开，避免同毫秒写入导致顺序不稳。
            file.setLastModified(1_000L * index)
        }
        store.prune()
        val runs = store.runs()
        assertEquals(5, runs.size)
        assertFalse(runs.any { it.name == "run-1.jsonl" || it.name == "run-2.jsonl" })
        assertTrue(runs.any { it.name == "run-7.jsonl" })
    }

    @Test
    fun appendingToANewRunNeverPrunesThatRunItself() {
        val store = store(maxRuns = 2)
        (1..4).forEach { index ->
            val file = store.runFile("old-$index")
            file.writeText("{\"seq\":0}\n")
            file.setLastModified(1_000L * index)
        }
        store.append("fresh", entry(1))
        assertTrue(store.runFile("fresh").isFile)
        assertTrue(store.runs().size <= 2)
    }

    @Test
    fun trimsSingleFileWhenItExceedsTheByteBudget() {
        val store = store(maxFileBytes = 1_024L)
        repeat(200) { index ->
            store.append("run-big", entry(index + 1, detail = "第 $index 步：填充内容填充内容填充内容"))
        }
        val file = store.runFile("run-big")
        assertTrue("轨迹文件必须被裁剪到上限以内，实际 ${file.length()}", file.length() <= 1_024L)
        // 裁剪保留最新的记录：最后一条一定还在。
        val kept = store.load("run-big")
        assertTrue(kept.isNotEmpty())
        assertEquals(200, kept.last().seq)
    }

    @Test
    fun exportCopiesTheRedactedFileForSharing() {
        val store = store()
        store.append("run-share", entry(1, target = "https://example.com/a?api_key=KEY123"))
        val target = File(Files.createTempDirectory("browser-trace-export").toFile(), "share.jsonl")
        val bytes = store.export("run-share", target)
        assertTrue(bytes > 0)
        assertTrue(target.exists())
        assertFalse(target.readText().contains("KEY123"))
        assertEquals(store.runFile("run-share").readText(), target.readText())
    }

    @Test
    fun clearRemovesAllRunsAndUnsafeRunIdsStayInsideTheDirectory() {
        val store = store()
        store.append("../../etc/passwd", entry(1))
        val unsafe = store.runFile("../../etc/passwd")
        assertEquals(store.directory(), unsafe.parentFile)
        assertFalse(unsafe.name.contains(".."))
        assertFalse(unsafe.name.contains("/"))
        assertNotNull(store.latestRunId())

        store.clear()
        assertTrue(store.runs().isEmpty())
        assertNull(store.latestRunId())
        assertTrue(store.loadLatest().isEmpty())
    }

    @Test
    fun memoryTraceKeepsOnlyTheNewestTwoHundredEntries() {
        val trace = BrowserExecutionTrace()
        repeat(250) { index -> trace.record(BrowserActionKind.SCROLL, target = "step-${index + 1}") }
        val snapshot = trace.snapshot()
        assertEquals(200, snapshot.size)
        assertEquals(50, trace.droppedCount)
        assertEquals(51, snapshot.first().seq)
        assertEquals(250, snapshot.last().seq)
    }

    @Test
    fun redactorMasksSensitiveQueryKeysAndDropsFragments() {
        assertEquals(
            "https://example.com/cb?token=***&state=***&q=1",
            BrowserTraceRedactor.redactUrl("https://example.com/cb?token=abc&state=s1&q=1#frag"),
        )
        assertEquals(
            "https://example.com/cb?code=***",
            BrowserTraceRedactor.redactUrl("https://example.com/cb?code=abc"),
        )
        assertEquals(
            "跳转到 ?access_token=*** 失败",
            BrowserTraceRedactor.redactText("跳转到 ?access_token=abc 失败"),
        )
        assertEquals("普通文本不变", BrowserTraceRedactor.redactText("普通文本不变"))
        assertTrue(BrowserTraceRedactor.isSensitiveKey("X-Api-Key"))
        assertTrue(BrowserTraceRedactor.isSensitiveKey("password"))
        assertFalse(BrowserTraceRedactor.isSensitiveKey("page"))
    }
}