package me.rerere.rikkahub.data.automation

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.requery.android.database.sqlite.RequerySQLiteOpenHelperFactory
import kotlinx.coroutines.runBlocking
import me.rerere.rikkahub.data.db.AppDatabase
import me.rerere.rikkahub.data.db.entity.AutomationTaskEntity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * RM3-090 进程死亡恢复 + RM3-087 取消收尾落库的仪器化证据。
 * 用真实 Room（in-memory）+ 真实仓库，不启动 WorkManager，避免依赖模拟器网络。
 */
@RunWith(AndroidJUnit4::class)
class AutomationRuntimeEvidenceTest {
    private lateinit var database: AppDatabase
    private lateinit var repository: AutomationTaskRepository
    private lateinit var bootstrap: AutomationBootstrap

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .openHelperFactory(RequerySQLiteOpenHelperFactory())
            .build()
        repository = AutomationTaskRepository(database.automationTaskDao())
        bootstrap = AutomationBootstrap(
            repository = repository,
            context = context,
            triggerStore = AutomationTriggerStore(File(context.cacheDir, "automation-trigger-test")),
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun staleRunningTaskIsRecoveredAndFreshRunIsLeftAlone() = runBlocking {
        val now = System.currentTimeMillis()
        database.automationTaskDao().insert(
            entity("stale", status = "RUNNING", lastRunAt = now - AutomationReliability.STALE_RUNNING_MS - 1_000)
        )
        database.automationTaskDao().insert(
            entity("fresh", status = "RUNNING", lastRunAt = now - 1_000)
        )

        val recovered = bootstrap.recoverStaleRuns()

        assertEquals(listOf("stale"), recovered)
        val stale = database.automationTaskDao().getById("stale")!!
        assertEquals("SCHEDULED", stale.status)
        assertEquals("执行被系统中断", stale.lastError)
        assertEquals("RUNNING", database.automationTaskDao().getById("fresh")!!.status)
    }

    @Test
    fun cancellationSideEffectsArePersisted() = runBlocking {
        val now = System.currentTimeMillis()
        database.automationTaskDao().insert(entity("cancel", status = "RUNNING", lastRunAt = now))
        var stopped = false

        AutomationCancellation.handle(
            conversationId = null,
            stopGeneration = { stopped = true },
            markInterrupted = { repository.markInterrupted("cancel") },
        )

        assertFalse(stopped)
        val row = database.automationTaskDao().getById("cancel")!!
        assertEquals("SCHEDULED", row.status)
        assertEquals("执行被系统中断", row.lastError)
    }

    private fun entity(id: String, status: String, lastRunAt: Long?) = AutomationTaskEntity(
        id = id,
        title = "t-$id",
        prompt = "p",
        assistantId = "00000000-0000-0000-0000-000000000001",
        scheduleType = "ONE_TIME",
        nextRunAt = 0,
        intervalMinutes = null,
        zoneId = "Asia/Shanghai",
        status = status,
        enabled = true,
        source = SOURCE_USER,
        conversationId = null,
        lastRunAt = lastRunAt,
        lastResult = null,
        lastError = null,
        createdAt = 0,
        updatedAt = 0,
    )
}
