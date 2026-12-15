package me.rerere.rikkahub.data.automation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class AutomationResourceRecorderTest {
    private fun recorder(max: Int = 100): AutomationResourceRecorder {
        val root = Files.createTempDirectory("automation-resources").toFile()
        return AutomationResourceRecorder(root, max)
    }

    private fun metrics(
        taskId: String = "t1",
        startedAt: Long = 1_000,
        duration: Long = 10_000,
        wake: Long = 2_000,
        batteryStart: Int? = 90,
        batteryEnd: Int? = 88,
        prompt: Long = 100,
        completion: Long = 50,
        success: Boolean = true,
    ) = AutomationRunMetrics(
        taskId = taskId,
        startedAt = startedAt,
        finishedAt = startedAt + duration,
        scheduledAt = startedAt - wake,
        durationMs = duration,
        wakeDelayMs = wake,
        batteryStart = batteryStart,
        batteryEnd = batteryEnd,
        promptTokens = prompt,
        completionTokens = completion,
        success = success,
    )

    @Test
    fun summarizesDurationWakeBatteryAndTokens() {
        val recorder = recorder()
        recorder.append(metrics(duration = 10_000, wake = 2_000, prompt = 100, completion = 50))
        recorder.append(metrics(startedAt = 20_000, duration = 20_000, wake = 4_000, prompt = 300, completion = 150))
        recorder.append(metrics(startedAt = 50_000, duration = 30_000, wake = 0, batteryStart = null, batteryEnd = null))

        val summary = recorder.summary("t1")
        assertEquals(3, summary.runs)
        assertEquals(20_000, summary.averageDurationMs)
        assertEquals(2_000, summary.averageWakeDelayMs)
        assertEquals(4_000, summary.maxWakeDelayMs)
        assertEquals(4, summary.batteryDrop) // 第三行没有电量数据，不参与
        assertEquals(500, summary.promptTokens)
        assertEquals(250, summary.completionTokens)
    }

    @Test
    fun keepsRecordsSeparatedByTaskAndForgetsOne() {
        val recorder = recorder()
        recorder.append(metrics(taskId = "a"))
        recorder.append(metrics(taskId = "b"))
        assertEquals(1, recorder.read("a").size)
        assertEquals(1, recorder.read("b").size)

        recorder.forget("a")
        assertTrue(recorder.read("a").isEmpty())
        assertEquals(1, recorder.read("b").size)
    }

    @Test
    fun capsFileToMostRecentRuns() {
        val recorder = recorder(max = 2)
        recorder.append(metrics(startedAt = 1))
        recorder.append(metrics(startedAt = 2))
        recorder.append(metrics(startedAt = 3))
        val rows = recorder.read("t1")
        assertEquals(2, rows.size)
        assertEquals(3, rows.first().startedAt)
    }
}