package me.rerere.rikkahub.debug

import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import android.os.Process
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import me.rerere.mediagen.model.MediaKind
import me.rerere.rikkahub.data.db.AppDatabaseFactory
import me.rerere.rikkahub.data.model.MediaCreationDraft
import me.rerere.rikkahub.data.model.MediaCreationRecord
import me.rerere.rikkahub.data.model.MediaCreationStatus
import me.rerere.rikkahub.data.repository.MediaCreationRepository
import java.io.File
import java.time.Instant
import kotlin.uuid.Uuid

/**
 * Debug-only probe: writes media creation records in a dedicated process and then kills that
 * process abruptly without closing Room, so instrumentation can verify WAL persistence and
 * recovery decisions after real process death.
 */
class Rm4MediaProbeService : Service() {
    override fun onBind(intent: Intent?): IBinder {
        val dbName = intent?.getStringExtra(EXTRA_DB_NAME)
        val readyName = intent?.getStringExtra(EXTRA_READY_FILE)
        if (!dbName.isNullOrBlank() && !readyName.isNullOrBlank()) {
            val readyFile = File(applicationContext.filesDir, readyName)
            if (!readyFile.exists()) {
                Thread({
                    runBlocking { writeRecords(dbName) }
                    readyFile.writeText(Process.myPid().toString())
                    Thread.sleep(150)
                    Process.killProcess(Process.myPid())
                }, "rm4-media-probe").start()
            }
        }
        return Binder()
    }

    private suspend fun writeRecords(dbName: String) {
        val context = applicationContext
        val db = AppDatabaseFactory.create(context, dbName)
        val repository = MediaCreationRepository(context, db, db.mediaCreationDao(), Json { ignoreUnknownKeys = true })
        val session = repository.getOrCreateEmptySession(MediaCreationDraft())
        val now = Instant.now()
        repository.insertRecord(
            MediaCreationRecord(
                sessionId = session.id,
                providerId = Uuid.random(),
                providerName = "probe",
                modelId = "probe-image",
                kind = MediaKind.IMAGE,
                prompt = "proc-active",
                status = MediaCreationStatus.RUNNING,
                taskId = "remote-task-1",
                createAt = now,
                updateAt = now,
            )
        )
        repository.insertRecord(
            MediaCreationRecord(
                sessionId = session.id,
                providerId = Uuid.random(),
                providerName = "probe",
                modelId = "probe-image",
                kind = MediaKind.IMAGE,
                prompt = "proc-preparing",
                status = MediaCreationStatus.PREPARING,
                createAt = now.plusMillis(1),
                updateAt = now.plusMillis(1),
            )
        )
        repository.insertRecord(
            MediaCreationRecord(
                sessionId = session.id,
                providerId = Uuid.random(),
                providerName = "probe",
                modelId = "probe-image",
                kind = MediaKind.IMAGE,
                prompt = "proc-cancelled",
                status = MediaCreationStatus.CANCELLED,
                taskId = "remote-task-cancelled",
                createAt = now.plusMillis(2),
                updateAt = now.plusMillis(2),
            )
        )
        // Deliberately do not close the database: process death must be abrupt.
    }

    companion object {
        const val EXTRA_DB_NAME = "rm4_probe_db_name"
        const val EXTRA_READY_FILE = "rm4_probe_ready_file"
    }
}
