package me.rerere.rikkahub.data.repository

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import me.rerere.rikkahub.data.db.AppDatabase
import me.rerere.rikkahub.data.db.AppDatabaseFactory
import me.rerere.rikkahub.data.model.MediaCreationStatus
import me.rerere.rikkahub.debug.Rm4MediaProbeService
import me.rerere.rikkahub.service.MediaResumeDisposition
import me.rerere.rikkahub.service.mediaResumeDisposition
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Real process-death persistence test for media creation tasks.
 * A separate debug process writes Room records without closing the DB and then kills itself;
 * the instrumentation process reopens the same on-disk DB and verifies surviving task ids,
 * cancellation state, recovery dispositions and absence of duplicate active entries.
 */
@RunWith(AndroidJUnit4::class)
class MediaCreationProcessRecoveryTest {
    private lateinit var context: Context
    private val dbName = "rm4-process-recovery-test.db"
    private val readyName = "rm4-process-recovery-ready.txt"
    private var bound = false
    private var connection: ServiceConnection? = null
    private var database: AppDatabase? = null

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        cleanupFiles()
    }

    @After
    fun tearDown() {
        runCatching { connection?.let { context.unbindService(it) } }
        runCatching { database?.close() }
        cleanupFiles()
    }

    @Test
    fun abruptProcessDeathPreservesTasksAndRecoveryDoesNotResubmitChargedTask() = runBlocking {
        val intent = Intent(context, Rm4MediaProbeService::class.java)
            .putExtra(Rm4MediaProbeService.EXTRA_DB_NAME, dbName)
            .putExtra(Rm4MediaProbeService.EXTRA_READY_FILE, readyName)
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) = Unit
            override fun onServiceDisconnected(name: ComponentName?) = Unit
        }
        connection = conn
        bound = context.bindService(intent, conn, Context.BIND_AUTO_CREATE)
        assertTrue("probe service should bind", bound)

        val ready = File(context.filesDir, readyName)
        val deadline = System.currentTimeMillis() + 15_000
        while (!ready.exists() && System.currentTimeMillis() < deadline) {
            Thread.sleep(50)
        }
        assertTrue("probe process should finish writes", ready.exists())
        val pid = ready.readText().trim().toInt()
        val deathDeadline = System.currentTimeMillis() + 10_000
        while (File("/proc/$pid").exists() && System.currentTimeMillis() < deathDeadline) {
            Thread.sleep(50)
        }
        assertFalse("probe process $pid must be terminated", File("/proc/$pid").exists())

        // The writer process is gone; reopen the same database file in this process.
        val firstDb = AppDatabaseFactory.create(context, dbName)
        database = firstDb
        val repository = MediaCreationRepository(context, firstDb, firstDb.mediaCreationDao(), Json { ignoreUnknownKeys = true })
        val session = repository.getLatestSession()
        assertNotNull("session must survive process death", session)
        val records = repository.getRecordsOfSession(session!!.id).associateBy { it.prompt }
        val active = records.getValue("proc-active")
        val preparing = records.getValue("proc-preparing")
        val cancelled = records.getValue("proc-cancelled")
        assertEquals(MediaCreationStatus.RUNNING, active.status)
        assertEquals("remote-task-1", active.taskId)
        assertEquals(MediaCreationStatus.PREPARING, preparing.status)
        assertEquals(MediaCreationStatus.CANCELLED, cancelled.status)
        assertEquals("remote-task-cancelled", cancelled.taskId)

        // Recovery decision must query the already-charged remote task, not create a new one.
        assertEquals(MediaResumeDisposition.RESUME_TASK, mediaResumeDisposition(active.status, active.taskId))
        assertEquals(MediaResumeDisposition.MARK_INTERRUPTED, mediaResumeDisposition(preparing.status, preparing.taskId))
        assertEquals(MediaResumeDisposition.SKIP, mediaResumeDisposition(cancelled.status, cancelled.taskId))

        // Simulate resumePending: interrupted pre-submit task becomes FAILED; active is cancelled by user;
        // then close and reopen to confirm restart does not resurrect it into active queries.
        repository.updateRecord(preparing.id) {
            it.copy(status = MediaCreationStatus.FAILED, failureKind = me.rerere.rikkahub.data.model.MediaFailureKind.INTERRUPTED)
        }
        repository.updateRecord(active.id) {
            it.copy(status = MediaCreationStatus.CANCELLED)
        }
        firstDb.close()
        database = null

        val secondDb = AppDatabaseFactory.create(context, dbName)
        database = secondDb
        val restarted = MediaCreationRepository(context, secondDb, secondDb.mediaCreationDao(), Json { ignoreUnknownKeys = true })
        val afterRestart = restarted.getRecordsOfSession(session.id).associateBy { it.prompt }
        assertEquals(MediaCreationStatus.CANCELLED, afterRestart.getValue("proc-active").status)
        assertEquals("remote-task-1", afterRestart.getValue("proc-active").taskId)
        assertEquals(MediaCreationStatus.FAILED, afterRestart.getValue("proc-preparing").status)
        assertTrue(restarted.getActiveRecords().isEmpty())
    }

    private fun cleanupFiles() {
        runCatching { context.deleteDatabase(dbName) }
        val dbFile = context.getDatabasePath(dbName)
        listOf(dbFile, File(dbFile.path + "-wal"), File(dbFile.path + "-shm"), File(dbFile.path + "-journal"),
            File(context.filesDir, readyName)).forEach { runCatching { it.delete() } }
    }
}
