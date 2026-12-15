package me.rerere.rikkahub.ui.pages.browser

import me.rerere.rikkahub.data.automation.AutomationFailureCategory
import me.rerere.rikkahub.data.automation.AutomationRunHistory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BrowserRunReporterTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun sameMillisecondStopIsNewestAndAlwaysHasSummary() {
        var now = 1_000L
        val history = AutomationRunHistory(folder.root)
        val reporter = BrowserRunReporter(history, clock = { now })
        val runId = "run-1"

        reporter.start(runId, "instrumented")
        reporter.stop(runId, steps = 3)

        val records = reporter.records(runId)
        assertEquals(2, records.size)
        val stopped = records.first()
        assertEquals(AutomationFailureCategory.CANCELLED.name, stopped.category)
        assertNotNull(stopped.summary)
        assertTrue(stopped.summary!!.contains("3"))
        assertTrue(stopped.error!!.contains("已取消"))
    }

    @Test
    fun finishMapsFailureAndSuccess() {
        var now = 1_000L
        val history = AutomationRunHistory(folder.root)
        val reporter = BrowserRunReporter(history, clock = { now++ })

        reporter.finish("ok", steps = 2, failures = 0)
        reporter.finish("bad", steps = 1, failures = 1, error = "HTTP 429 rate limit")

        assertEquals(
            AutomationFailureCategory.UNKNOWN.name,
            reporter.records("ok").first().category,
        )
        assertEquals(
            AutomationFailureCategory.QUOTA.name,
            reporter.records("bad").first().category,
        )
    }

    @Test
    fun taskIdCannotEscapeHistoryDirectory() {
        val id = BrowserRunReporter.taskIdFor("../../a/b:c d")
        assertTrue(id.startsWith("browser-"))
        assertTrue(!id.contains(".."))
        assertTrue(!id.contains("/"))
        assertTrue(id.length <= "browser-".length + 48)
    }
}
