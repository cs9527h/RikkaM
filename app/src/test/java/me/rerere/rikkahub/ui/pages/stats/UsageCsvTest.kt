package me.rerere.rikkahub.ui.pages.stats

import java.time.LocalDate
import java.time.LocalDateTime
import me.rerere.ai.provider.Currency
import me.rerere.rikkahub.data.db.dao.SourceUsage
import me.rerere.rikkahub.data.db.dao.UsageTotals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageCsvTest {
    private val stats = UsageStats(
        range = UsageRange.WEEK,
        totals = UsageTotals(
            promptTokens = 1_000,
            completionTokens = 500,
            cachedTokens = 200,
            cacheWriteTokens = 50,
            reasoningTokens = 100,
        ),
        points = listOf(
            UsagePoint(
                date = LocalDate.of(2026, 12, 12),
                promptTokens = 1_000,
                completionTokens = 500,
                cachedTokens = 200,
                cacheWriteTokens = 50,
                reasoningTokens = 100,
            ),
        ),
        byMonth = false,
        models = listOf(
            ModelUsageItem(
                name = "gpt-test",
                totalTokens = 1_500,
                cost = 0.012345,
                currency = Currency.USD,
                reasoningTokens = 100,
                promptTokens = 1_000,
                completionTokens = 500,
                cachedTokens = 200,
                cacheWriteTokens = 50,
            ),
            ModelUsageItem(
                name = "priced-unknown",
                totalTokens = 10,
                cost = null,
                currency = null,
                promptTokens = 10,
            ),
        ),
        sources = listOf(
            SourceUsage("CHAT", 1_000, 500, 200, 50, 100),
        ),
        projects = listOf(
            ProjectUsageItem(
                workspaceId = "w1",
                name = "Alpha, Inc",
                totalTokens = 1_200,
                promptTokens = 800,
                completionTokens = 400,
            ),
            ProjectUsageItem(
                workspaceId = null,
                name = null,
                totalTokens = 300,
                promptTokens = 200,
                completionTokens = 100,
            ),
        ),
    )

    @Test
    fun `csv contains one rectangular table with all sections`() {
        val csv = UsageCsv.build(stats, unassignedLabel = "Unassigned", generatedAt = LocalDateTime.of(2026, 12, 13, 9, 0))
        val lines = csv.lines()

        assertEquals(
            "section,name,date,prompt_tokens,completion_tokens,cached_tokens,cache_write_tokens,reasoning_tokens,total_tokens,cost,currency",
            lines.first(),
        )
        assertTrue(lines.any { it.startsWith("total,") })
        assertTrue(lines.any { it.startsWith("day,,") })
        assertTrue(lines.any { it.startsWith("model,gpt-test,") })
        assertTrue(lines.any { it.startsWith("source,CHAT,") })
        assertTrue(csv.contains("\"Alpha, Inc\""))
    }

    @Test
    fun `unknown price stays empty instead of becoming zero`() {
        val csv = UsageCsv.build(stats, unassignedLabel = "Unassigned")
        val modelLine = csv.lines().single { it.startsWith("model,priced-unknown,") }
        val cells = modelLine.split(',')
        assertEquals("", cells[9])
        assertEquals("", cells[10])
    }

    @Test
    fun `configured price and currency are exported`() {
        val csv = UsageCsv.build(stats, unassignedLabel = "Unassigned")
        val modelLine = csv.lines().single { it.startsWith("model,gpt-test,") }
        val cells = modelLine.split(',')
        assertEquals("0.012345", cells[9])
        assertEquals("USD", cells[10])
    }

    @Test
    fun `commas and quotes are escaped per rfc 4180`() {
        assertEquals("\"Alpha, Inc\"", UsageCsv.escape("Alpha, Inc"))
        assertEquals("\"say \"\"hi\"\"\"", UsageCsv.escape("say \"hi\""))
        assertEquals("\"line1\nline2\"", UsageCsv.escape("line1\nline2"))
    }

    @Test
    fun `formula-like cell prefixes are neutralized`() {
        assertEquals("\"'=HYPERLINK(\"\"http://x\"\")\"", UsageCsv.escape("=HYPERLINK(\"http://x\")"))
        assertEquals("'+1", UsageCsv.escape("+1"))
        assertEquals("'-1", UsageCsv.escape("-1"))
        assertEquals("'@cmd", UsageCsv.escape("@cmd"))
    }

    @Test
    fun `monthly range uses month buckets`() {
        val monthly = stats.copy(byMonth = true)
        val csv = UsageCsv.build(monthly, unassignedLabel = "Unassigned")
        assertTrue(csv.lines().any { it.startsWith("month,,2026-12,") })
        assertFalse(csv.lines().any { it.startsWith("day,") })
    }

    @Test
    fun `unassigned project uses caller supplied label`() {
        val csv = UsageCsv.build(stats, unassignedLabel = "未归属项目")
        assertTrue(csv.lines().any { it.startsWith("project,未归属项目,") })
    }

    @Test
    fun `file name carries the export date`() {
        assertEquals("rikkahub-usage-2026-12-13.csv", UsageCsv.fileName(LocalDate.of(2026, 12, 13)))
    }
}
