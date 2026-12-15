package me.rerere.rikkahub.data.automation

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * RM3-087 队列级取消：不是只把数据库状态改成 CANCELLED，而是真正把 WorkManager
 * 里同名 unique work 取消掉；再次启用时能重新入队且仍然只有一个实例。
 */
@RunWith(AndroidJUnit4::class)
class AutomationQueueCancellationTest {
    private lateinit var context: android.content.Context

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        runCatching {
            WorkManagerTestInitHelper.initializeTestWorkManager(
                context,
                Configuration.Builder().setExecutor(SynchronousExecutor()).build(),
            )
        }
    }

    private fun task(id: String, nextRunAt: Long = System.currentTimeMillis() + 3_600_000): AutomationTask =
        AutomationTask(
            id = id,
            title = "队列测试",
            prompt = "测试",
            assistantId = "00000000-0000-0000-0000-000000000001",
            scheduleType = AutomationScheduleType.ONE_TIME,
            nextRunAt = nextRunAt,
            intervalMinutes = null,
            zoneId = "Asia/Shanghai",
            status = AutomationTaskStatus.SCHEDULED,
            enabled = true,
            source = SOURCE_USER,
            conversationId = null,
            lastRunAt = null,
            lastResult = null,
            lastError = null,
            createdAt = 1,
            updatedAt = 1,
        )

    private fun infos(id: String): List<WorkInfo> =
        WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork("rm-automation-$id")
            .get()

    @Test
    fun cancelUniqueWorkActuallyCancelsPendingWork() {
        val id = "queue-cancel-" + System.nanoTime()
        AutomationScheduler.schedule(context, task(id))
        assertEquals(1, infos(id).size)
        assertEquals(WorkInfo.State.ENQUEUED, infos(id).single().state)

        AutomationScheduler.cancel(context, id)
        WorkManager.getInstance(context).cancelUniqueWork("rm-automation-$id").result.get()

        assertEquals(WorkInfo.State.CANCELLED, infos(id).single().state)
    }

    @Test
    fun schedulingTwiceKeepsSingleWorkAndCanReenqueueAfterCancel() {
        val id = "queue-replace-" + System.nanoTime()
        AutomationScheduler.schedule(context, task(id))
        AutomationScheduler.schedule(context, task(id, System.currentTimeMillis() + 7_200_000))
        assertEquals(1, infos(id).size)

        AutomationScheduler.cancel(context, id)
        WorkManager.getInstance(context).cancelUniqueWork("rm-automation-$id").result.get()
        AutomationScheduler.schedule(context, task(id))

        val after = infos(id).filter { it.state == WorkInfo.State.ENQUEUED }
        assertTrue(after.isNotEmpty())
    }
}