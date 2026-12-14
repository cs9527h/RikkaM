package me.rerere.rikkahub.data.automation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.concurrent.TimeUnit

class AutomationScheduleTest {
    private fun task(
        schedule: AutomationScheduleType,
        next: Long,
        interval: Int? = 30,
    ) = AutomationTask(
        id = "t", title = "t", prompt = "p", assistantId = "a",
        scheduleType = schedule,
        nextRunAt = next,
        intervalMinutes = interval,
        zoneId = "Asia/Shanghai",
        status = AutomationTaskStatus.SCHEDULED,
        enabled = true,
        source = "USER",
        conversationId = null,
        lastRunAt = null,
        lastResult = null,
        lastError = null,
        createdAt = 0,
        updatedAt = 0,
    )

    @Test
    fun `one-time task never schedules another run`() {
        assertNull(task(AutomationScheduleType.ONE_TIME, 1_000).nextRunAtAfterCompletion(2_000))
    }

    @Test
    fun `interval keeps the original cadence when still in the future`() {
        val now = 1_000L
        val next = now + TimeUnit.MINUTES.toMillis(10)
        assertEquals(
            next + TimeUnit.MINUTES.toMillis(30),
            task(AutomationScheduleType.INTERVAL, next, 30).nextRunAtAfterCompletion(now),
        )
    }

    @Test
    fun `missed interval skips forward instead of replaying missed runs`() {
        val now = 10_000_000L
        val stale = 1L
        assertEquals(
            now + TimeUnit.MINUTES.toMillis(30),
            task(AutomationScheduleType.INTERVAL, stale, 30).nextRunAtAfterCompletion(now),
        )
    }

    @Test
    fun `interval below the WorkManager floor is clamped to fifteen minutes`() {
        val now = 1_000L
        assertEquals(
            now + TimeUnit.MINUTES.toMillis(15),
            task(AutomationScheduleType.INTERVAL, now, 1).nextRunAtAfterCompletion(now),
        )
    }

    @Test
    fun `one-time run in the past starts immediately`() {
        val now = 5_000L
        assertEquals(now, initialNextRunAt(now, 1L, AutomationScheduleType.ONE_TIME))
    }

    @Test
    fun `display uses the task zone`() {
        val format = formatRunAt(task(AutomationScheduleType.ONE_TIME, 0), 0L)
        // 1970-01-01 08:00 in Asia/Shanghai
        assertEquals("1970-01-01 08:00", format)
    }
}
