package me.rerere.rikkahub.data.automation

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import me.rerere.rikkahub.data.db.dao.AutomationTaskDAO
import me.rerere.rikkahub.data.db.entity.AutomationTaskEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 项目作用域与任务来源：删除项目后只能停用该项目来源的任务，
 * 用户手工任务必须保持原样，否则删一个项目会连带停掉别的自动化。
 */
class AutomationWorkspaceScopeTest {
    private class FakeDao(seed: List<AutomationTaskEntity>) : AutomationTaskDAO {
        val rows = MutableStateFlow(seed)
        override fun observeAll(): Flow<List<AutomationTaskEntity>> = rows
        override suspend fun getById(id: String): AutomationTaskEntity? = rows.value.firstOrNull { it.id == id }
        override suspend fun insert(task: AutomationTaskEntity) {
            rows.value = rows.value.filterNot { it.id == task.id } + task
        }
        override suspend fun update(task: AutomationTaskEntity) {
            rows.value = rows.value.map { if (it.id == task.id) task else it }
        }
        override suspend fun listBySource(source: String): List<AutomationTaskEntity> =
            rows.value.filter { it.source == source }
        override suspend fun delete(id: String) {
            rows.value = rows.value.filterNot { it.id == id }
        }
    }

    private fun entity(
        id: String,
        source: String,
        enabled: Boolean = true,
        status: AutomationTaskStatus = AutomationTaskStatus.SCHEDULED,
    ) = AutomationTask(
        id = id,
        title = "t-$id",
        prompt = "p",
        assistantId = "00000000-0000-0000-0000-000000000001",
        scheduleType = AutomationScheduleType.INTERVAL,
        nextRunAt = 1_000,
        intervalMinutes = 30,
        zoneId = "Asia/Shanghai",
        status = status,
        enabled = enabled,
        source = source,
        conversationId = null,
        lastRunAt = null,
        lastResult = null,
        lastError = null,
        createdAt = 1,
        updatedAt = 1,
    ).toEntity()

    @Test
    fun deletingProjectPausesOnlyItsTasksAndKeepsEvidence() = runBlocking {
        val dao = FakeDao(
            listOf(
                entity("project-a", projectSource("ws-a")),
                entity("project-b", projectSource("ws-b")),
                entity("manual", SOURCE_USER),
                entity("cancelled-a", projectSource("ws-a"), enabled = false, status = AutomationTaskStatus.CANCELLED),
            )
        )
        val repository = AutomationTaskRepository(dao)

        val paused = repository.pauseTasksForWorkspace("ws-a")

        assertEquals(listOf("project-a", "cancelled-a"), paused)
        val rows = dao.rows.value.associateBy { it.id }
        assertEquals(AutomationTaskStatus.PAUSED.name, rows.getValue("project-a").status)
        assertFalse(rows.getValue("project-a").enabled)
        assertTrue(rows.getValue("project-a").lastError!!.isNotBlank())
        // 其他项目与手工任务不受影响
        assertTrue(rows.getValue("project-b").enabled)
        assertEquals(AutomationTaskStatus.SCHEDULED.name, rows.getValue("project-b").status)
        assertTrue(rows.getValue("manual").enabled)
        // 已经停用过的项目任务不重复计入，避免重复取消队列
        assertEquals(emptyList<String>(), repository.pauseTasksForWorkspace("ws-a"))
    }

    @Test
    fun sourceParsingOnlyAcceptsProjectPrefix() {
        assertEquals("ws-1", entity("x", projectSource("ws-1")).toDomain().sourceWorkspaceId)
        assertNull(entity("y", SOURCE_USER).toDomain().sourceWorkspaceId)
        assertNull(entity("z", "PROJECT:").toDomain().sourceWorkspaceId)
        assertNull(entity("w", "PROJECTX:ws").toDomain().sourceWorkspaceId)
    }

    @Test
    fun repositoryRecordsRunLifecycleWithoutRevivingCancelledTasks() = runBlocking {
        val dao = FakeDao(listOf(entity("manual", SOURCE_USER), entity("done", SOURCE_USER).copy(id = "done")))
        val repository = AutomationTaskRepository(dao)

        repository.markRunning("manual", now = 100)
        repository.attachConversation("manual", "conv-1")
        repository.markSuccess("manual", result = "ok", nextRunAt = 200, now = 150)
        val running = dao.rows.value.first { it.id == "manual" }
        assertEquals(AutomationTaskStatus.SCHEDULED.name, running.status)
        assertEquals(100L, running.lastRunAt)
        assertEquals(200L, running.nextRunAt)
        assertEquals("ok", running.lastResult)
        assertEquals("conv-1", running.conversationId)

        repository.markFailure("done", "boom", now = 300)
        val failed = dao.rows.value.first { it.id == "done" }
        assertEquals(AutomationTaskStatus.FAILED.name, failed.status)
        assertEquals("boom", failed.lastError)

        repository.markInterrupted("done")
        val interrupted = dao.rows.value.first { it.id == "done" }
        assertEquals(AutomationTaskStatus.SCHEDULED.name, interrupted.status)
        assertEquals("执行被系统中断", interrupted.lastError)

        val cancelledDao = FakeDao(
            listOf(entity("cancelled", SOURCE_USER, enabled = false, status = AutomationTaskStatus.CANCELLED))
        )
        AutomationTaskRepository(cancelledDao).markInterrupted("cancelled")
        assertEquals(AutomationTaskStatus.CANCELLED.name, cancelledDao.rows.value.single().status)
    }

    @Test
    fun missingProjectPauseKeepsTaskRow() = runBlocking {
        val dao = FakeDao(listOf(entity("project-a", projectSource("ws-a"))))
        val repository = AutomationTaskRepository(dao)

        repository.pauseForMissingProject("project-a")

        val row = dao.rows.value.single()
        assertFalse(row.enabled)
        assertEquals(AutomationTaskStatus.PAUSED.name, row.status)
        assertTrue(row.lastError!!.contains("项目"))
    }
}
