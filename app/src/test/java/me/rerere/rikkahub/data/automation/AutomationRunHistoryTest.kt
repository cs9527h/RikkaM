package me.rerere.rikkahub.data.automation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AutomationRunHistoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun task(id: String = "task-1") = AutomationTask(
        id = id,
        title = "t",
        prompt = "p",
        assistantId = "00000000-0000-0000-0000-000000000001",
        scheduleType = AutomationScheduleType.INTERVAL,
        nextRunAt = 0,
        intervalMinutes = 30,
        zoneId = "Asia/Shanghai",
        status = AutomationTaskStatus.SCHEDULED,
        enabled = true,
        source = SOURCE_USER,
        conversationId = null,
        lastRunAt = null,
        lastResult = null,
        lastError = null,
        createdAt = 0,
        updatedAt = 0,
    )

    @Test
    fun keepsNewestRecordsAndCapsFile() {
        var now = 1_000L
        val history = AutomationRunHistory(folder.root, maxRecords = 3, clock = { now })
        repeat(5) { index ->
            now += 1_000
            history.append(history.record(task(), success = true, summary = "run $index", error = null))
        }

        val records = history.read("task-1")
        assertEquals(3, records.size)
        assertEquals(listOf("run 4", "run 3", "run 2"), records.map { it.summary })
    }


    @Test
    fun equalTimestampsKeepAppendOrderNewestFirst() {
        val history = AutomationRunHistory(folder.root)
        history.append(
            AutomationRunRecord(taskId = "same-ms", finishedAt = 1_000L, success = true, summary = "start"),
        )
        history.append(
            AutomationRunRecord(
                taskId = "same-ms",
                finishedAt = 1_000L,
                success = false,
                error = "已取消：用户停止",
                category = AutomationFailureCategory.CANCELLED.name,
            ),
        )

        val records = history.read("same-ms")
        assertEquals(2, records.size)
        assertEquals(AutomationFailureCategory.CANCELLED.name, records.first().category)
        assertEquals("start", records.last().summary)
    }

    @Test
    fun failureCategoryAndTruncation() {
        var now = 1L
        val history = AutomationRunHistory(folder.root, clock = { now++ })
        history.append(history.record(task(), success = false, summary = null, error = "HTTP 429 rate limit"))
        history.append(history.record(task(), success = false, summary = null, error = "x".repeat(2_000)))

        val records = history.read("task-1")
        assertEquals(AutomationFailureCategory.QUOTA.name, records.first { it.error?.startsWith("HTTP") == true }.category)
        assertTrue(records.any { (it.error?.length ?: Int.MAX_VALUE) <= 500 })
    }

    @Test
    fun classifierCoversCoreCategories() {
        assertEquals(AutomationFailureCategory.TIMEOUT, classifyAutomationFailure("等待超时: 15 分钟"))
        assertEquals(AutomationFailureCategory.AUTH, classifyAutomationFailure("HTTP 401 api key invalid"))
        assertEquals(AutomationFailureCategory.NETWORK, classifyAutomationFailure("network unreachable"))
        assertEquals(AutomationFailureCategory.CANCELLED, classifyAutomationFailure("执行被取消"))
        assertEquals(AutomationFailureCategory.UNKNOWN, classifyAutomationFailure(""))
    }

    @Test
    fun forgettingTaskRemovesFile() {
        val history = AutomationRunHistory(folder.root)
        history.append(history.record(task("abc"), success = true, summary = "ok", error = null))
        assertFalse(history.read("abc").isEmpty())
        history.forget("abc")
        assertTrue(history.read("abc").isEmpty())
    }

    @Test
    fun deferredAndNotificationNotesSurviveRoundTrip() {
        val history = AutomationRunHistory(folder.root, clock = { 500L })
        history.append(
            history.record(
                task(),
                success = false,
                summary = null,
                error = "条件未满足：电量 85% > 80%",
                note = "通知未授权或不可用，已跳过通知",
                deferred = true,
            )
        )
        val record = history.read("task-1").single()
        assertTrue(record.deferred)
        assertEquals("通知未授权或不可用，已跳过通知", record.note)
        assertEquals("条件未满足：电量 85% > 80%", record.error)
    }

    @Test
    fun `stress two hundred tasks write independently without history bleed`() {
        var now = 1_000L
        val history = AutomationRunHistory(folder.root, maxRecords = 20, clock = { now++ })
        val taskCount = 200
        val recordsPerTask = 25
        repeat(taskCount) { taskIndex ->
            val id = "task-$taskIndex"
            repeat(recordsPerTask) { runIndex ->
                history.append(
                    history.record(
                        task(id),
                        success = runIndex % 2 == 0,
                        summary = if (runIndex % 2 == 0) "ok-$runIndex" else null,
                        error = if (runIndex % 2 == 0) null else "network unreachable $runIndex",
                    )
                )
            }
        }
        repeat(taskCount) { taskIndex ->
            val records = history.read("task-$taskIndex")
            assertEquals(20, records.size)
            assertTrue(records.all { it.error == null || it.error!!.startsWith("network unreachable") })
            assertTrue(records.none { it.summary?.startsWith("ok-") == true && it.error != null })
        }
    }
}
