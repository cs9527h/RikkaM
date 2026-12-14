package me.rerere.rikkahub.data.automation

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** 界面展示用的触发配置快照；最近一次检查结果也在这里，保证“触发条件可查”。 */
data class AutomationTriggerInfo(
    val spec: AutomationTriggerSpec,
    val description: String,
    val lastCheckAt: Long? = null,
    val lastGatePassed: Boolean? = null,
    val lastGateReason: String? = null,
    val pendingEvent: String? = null,
    val report: AutomationReportConfig = AutomationReportConfig(),
)

/**
 * 触发配置的持久化。
 *
 * 为什么用文件而不是数据库列：v47 schema 已发布，加列需要新版本 + 迁移矩阵；触发配置是
 * 可重建的少量 JSON，放应用私有目录即可，读取失败时退回“按时间触发”，不会让任务丢失。
 * 写入走临时文件 + rename，进程被杀时不会留下半个 JSON。
 */
class AutomationTriggerStore(
    root: File,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val file = File(root, "triggers.json")
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Serializable
    private data class Entry(
        val spec: AutomationTriggerSpec = AutomationTriggerSpec(),
        val lastCheckAt: Long? = null,
        val lastGatePassed: Boolean? = null,
        val lastGateReason: String? = null,
        val firstDeferredAt: Long? = null,
        val pendingEvent: String? = null,
        val pendingEventAt: Long? = null,
        val lastRunAt: Long? = null,
        val report: AutomationReportConfig = AutomationReportConfig(),
    )

    @Serializable
    private data class Snapshot(val entries: Map<String, Entry> = emptyMap())

    suspend fun spec(taskId: String): AutomationTriggerSpec = read()[taskId]?.spec ?: AutomationTriggerSpec()

    suspend fun specs(): Map<String, AutomationTriggerSpec> = read().mapValues { it.value.spec }

    suspend fun report(taskId: String): AutomationReportConfig = read()[taskId]?.report ?: AutomationReportConfig()

    suspend fun putReport(taskId: String, config: AutomationReportConfig) = mutate { entries ->
        val entry = entries[taskId] ?: Entry()
        entries + (taskId to entry.copy(report = config))
    }

    suspend fun info(taskId: String): AutomationTriggerInfo {
        val entry = read()[taskId] ?: return AutomationTriggerInfo(
            spec = AutomationTriggerSpec(),
            description = AutomationTriggerEvaluator.describe(AutomationTriggerSpec()),
        )
        return AutomationTriggerInfo(
            spec = entry.spec,
            description = AutomationTriggerEvaluator.describe(entry.spec),
            lastCheckAt = entry.lastCheckAt,
            lastGatePassed = entry.lastGatePassed,
            lastGateReason = entry.lastGateReason,
            pendingEvent = entry.pendingEvent,
        )
    }

    suspend fun put(taskId: String, spec: AutomationTriggerSpec) = mutate { entries ->
        entries + (taskId to Entry(spec = AutomationTriggerEvaluator.normalize(spec)))
    }

    suspend fun remove(taskId: String) = mutate { entries -> entries - taskId }

    suspend fun recordGate(taskId: String, result: AutomationGateResult, at: Long = clock()) = mutate { entries ->
        val entry = entries[taskId] ?: Entry()
        entries + (taskId to entry.copy(
            lastCheckAt = at,
            lastGatePassed = result.passed,
            lastGateReason = result.reason.take(160),
            firstDeferredAt = if (result.passed) null else entry.firstDeferredAt ?: at,
        ))
    }

    /** 返回第一次被条件推迟的时刻，用于 24 小时上限判断。 */
    suspend fun deferStart(taskId: String, at: Long = clock()): Long = mutex.withLock {
        val entries = load()
        val entry = entries[taskId] ?: Entry()
        val first = entry.firstDeferredAt ?: at
        save(entries + (taskId to entry.copy(firstDeferredAt = first)))
        first
    }

    suspend fun clearDeferred(taskId: String) = mutate { entries ->
        val entry = entries[taskId] ?: return@mutate entries
        entries + (taskId to entry.copy(firstDeferredAt = null))
    }

    suspend fun markEvent(taskId: String, event: AutomationEventType, at: Long = clock()) = mutate { entries ->
        val entry = entries[taskId] ?: Entry()
        entries + (taskId to entry.copy(pendingEvent = event.name, pendingEventAt = at))
    }

    /** Worker 取走事件；超过租约视为过期事件，避免系统延迟执行时补跑很久以前的触发。 */
    suspend fun consumeEvent(taskId: String, now: Long = clock()): AutomationEventType? = mutex.withLock {
        val entries = load()
        val entry = entries[taskId] ?: return@withLock null
        val event = entry.pendingEvent
        val at = entry.pendingEventAt
        if (event == null || at == null) return@withLock null
        save(entries + (taskId to entry.copy(pendingEvent = null, pendingEventAt = null)))
        val fresh = now - at <= AutomationTriggerEvaluator.EVENT_LEASE_MS
        if (!fresh) return@withLock null
        runCatching { AutomationEventType.valueOf(event) }.getOrNull()
    }

    suspend fun touchRun(taskId: String, at: Long = clock()) = mutate { entries ->
        val entry = entries[taskId] ?: Entry()
        entries + (taskId to entry.copy(lastRunAt = at))
    }

    private suspend fun mutate(block: (Map<String, Entry>) -> Map<String, Entry>) = mutex.withLock {
        save(block(load()))
    }

    private suspend fun read(): Map<String, Entry> = mutex.withLock { load() }

    private suspend fun load(): Map<String, Entry> = withContext(Dispatchers.IO) {
        val text = runCatching { file.takeIf { it.isFile }?.readText() }.getOrNull()
        if (text.isNullOrBlank()) return@withContext emptyMap()
        runCatching { json.decodeFromString<Snapshot>(text).entries }.getOrDefault(emptyMap())
    }

    private suspend fun save(entries: Map<String, Entry>) = withContext(Dispatchers.IO) {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, "${file.name}.tmp")
        temp.writeText(json.encodeToString(Snapshot.serializer(), Snapshot(entries)))
        if (!temp.renameTo(file)) {
            file.writeText(temp.readText())
            temp.delete()
        }
    }
}
