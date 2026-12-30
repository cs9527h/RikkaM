package me.rerere.rikkahub.utils

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import me.rerere.rikkahub.startup.FirstContentDrawTiming

private const val TAG = "CrashHandler"
private const val PREFS_NAME = "crash_handler"
private const val KEY_CRASHED = "crashed"
private const val KEY_STACKTRACE = "stacktrace"
private const val KEY_STAGE = "stage"
private const val KEY_OCCURRED_AT = "occurred_at"
private const val MAX_STACKTRACE_LENGTH = 8000

enum class CrashStage(val wire: String, val label: String) {
    STARTUP("startup", "启动阶段（首帧前）"),
    RUNTIME("runtime", "运行期间"),
    UNKNOWN("unknown", "未知阶段"),
}

/**
 * 本机崩溃记录：哪一次、什么阶段、原始堆栈（只在设备上，供安全模式展示/复制）。
 */
data class CrashRecord(
    val stackTrace: String,
    val stage: CrashStage,
    val occurredAt: Long,
)

object CrashHandler {
    private val firstContentDrawTiming = FirstContentDrawTiming()

    fun markApplicationStart(uptimeMillis: Long) = firstContentDrawTiming.markApplicationStart(uptimeMillis)

    fun markFirstContentDraw(drawnAtUptimeMillis: Long) {
        firstContentDrawTiming.takeSample(drawnAtUptimeMillis)
    }

    fun isAwaitingFirstContentDraw(): Boolean = firstContentDrawTiming.isAwaitingDraw()

    fun install(context: Context) {
        val appContext = context.applicationContext
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            Log.e(TAG, "Uncaught exception on thread ${thread.name}", throwable)
            markCrashed(appContext, thread, throwable)
            defaultHandler?.uncaughtException(thread, throwable)
        }
    }

    fun hasCrashed(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_CRASHED, false)
    }

    fun getStackTrace(context: Context): String? = getRecord(context)?.stackTrace

    /**
     * 启动阶段 = 还没画出第一帧；其余都算正常使用期间。
     * 安全模式据此给不同提示，不再一律说「上次启动时崩溃」。
     */
    fun getRecord(context: Context): CrashRecord? {
        val store = prefs(context)
        val stackTrace = store.getString(KEY_STACKTRACE, null) ?: return null
        val stage = CrashStage.entries.firstOrNull { it.wire == store.getString(KEY_STAGE, null) }
            ?: CrashStage.UNKNOWN
        return CrashRecord(
            stackTrace = stackTrace,
            stage = stage,
            occurredAt = store.getLong(KEY_OCCURRED_AT, 0L),
        )
    }

    fun clearCrashed(context: Context) {
        prefs(context).edit {
            remove(KEY_CRASHED)
            remove(KEY_STACKTRACE)
            remove(KEY_STAGE)
            remove(KEY_OCCURRED_AT)
        }
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun markCrashed(context: Context, thread: Thread, throwable: Throwable) {
        val stage = if (isAwaitingFirstContentDraw()) CrashStage.STARTUP else CrashStage.RUNTIME
        val stackTrace = buildString {
            appendLine("Thread: ${thread.name}")
            appendLine(throwable.stackTraceToString())
        }.take(MAX_STACKTRACE_LENGTH)
        prefs(context).edit(commit = true) {
            putBoolean(KEY_CRASHED, true)
            putString(KEY_STACKTRACE, stackTrace)
            putString(KEY_STAGE, stage.wire)
            putLong(KEY_OCCURRED_AT, System.currentTimeMillis())
        } // commit() 同步写入，确保崩溃前写完
    }
}
