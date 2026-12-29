package me.rerere.rikkahub.data.ai.rm4

import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * RikkaM 4.2.2「请求 / 解析 / 渲染响应耗时诊断」纯模型（纯 JVM，无 Android 依赖，可直接跑单测）。
 *
 * 设计约束（对应任务书第三节耗时分解与隐私要求）：
 *
 * - **默认关闭**：[enabled] 默认为 false；关闭时 `begin/mark/finish` 连时钟都不读，快照为空，保持零开销。
 * - **不存敏感内容**：只接收阶段枚举常量与本轮 `turnId`；`turnId` 落库前做 SHA-256 截断哈希，
 *   不保存消息正文、提示词、URL、Key、文件路径或任何请求参数。
 * - **进程内内存环形缓冲**：有界（最多 [MAX_TURNS] 轮），不联网、不写盘、不写日志正文。
 * - **线程安全**：记录与阶段时间戳走并发集合；同一轮的阶段表用对象锁保护，可在 UI 线程、
 *   协程调度器线程上并发打点。
 *
 * 接线由主代理后续完成；本对象只负责记录与快照，不主动采样、不持有任何业务引用。
 */
object Rm422LatencyTrace {

    /**
     * 诊断阶段，覆盖任务书第三节要求区分的耗时：
     * 用户点击发送 → 上下文/提示词组装 → 请求发出 → 首个推理 Token → 首个正文 Token →
     * 首个可见正文渲染 → 推理结束 → 正文生成结束 → 富媒体解析 → 渲染帧 → 完成。
     */
    enum class Stage {
        /** 用户点击发送（输入框提交）。 */
        SEND_TAP,

        /** 上下文组装：历史裁剪、输入转换链、记忆召回与连续性注入。 */
        CONTEXT_ASSEMBLY,

        /** 系统提示词构建：人设、工具说明、富媒体协议、记忆规则拼接。 */
        SYSTEM_PROMPT,

        /** 请求已发出（网络连接与服务端推理阶段起点）。 */
        REQUEST_SENT,

        /** 收到首个推理（思考）Token。 */
        FIRST_REASONING_TOKEN,

        /** 收到首个正文 Token。 */
        FIRST_CONTENT_TOKEN,

        /** 首段正文已在界面可见（首次布局完成）。 */
        FIRST_VISIBLE_RENDER,

        /** 推理（思考）阶段结束。 */
        REASONING_DONE,

        /** 正文生成结束（流式流结束）。 */
        CONTENT_DONE,

        /** 富媒体协议解析（rm4-ui 围栏识别 / JSON 解码 / 本地求值）。 */
        RICH_PARSE,

        /** 一帧本地计算 / 渲染（图表采样、语义布局、Markdown 重排等）。 */
        RENDER_FRAME,

        /** 回答完成：后续布局稳定、滚动锚定结束。 */
        COMPLETED,
    }

    /** 快照中每一轮的一条阶段记录：距本轮起点的毫秒数，以及相对上一条阶段的毫秒差。 */
    data class StageMark(
        val stage: Stage,
        /** 距本轮 begin 的毫秒数。 */
        val elapsedMs: Long,
        /** 距上一条阶段记录的毫秒差；第一条为距 begin 的毫秒数。 */
        val deltaMs: Long,
    )

    /** 一轮对话的不可变快照。 */
    data class TurnSnapshot(
        /** 仅为 turnId 的截断哈希，原始 turnId 不保留。 */
        val turnIdHash: String,
        /** begin 时刻的墙钟时间（epoch 毫秒），仅用于排序，不含任何内容信息。 */
        val startedAtEpochMillis: Long,
        val stages: List<StageMark>,
        /** 本轮总耗时（finish 为终点；未 finish 时为最后一条阶段记录时刻）。 */
        val totalElapsedMs: Long,
        /** 是否收到过 [finish]。 */
        val completed: Boolean,
    )

    /** 内存缓冲上限：超出后最旧的一轮被淘汰。 */
    const val MAX_TURNS: Int = 32

    /**
     * 无会话上下文的本地解析/渲染层使用的聚合轨迹标识：只记录阶段耗时，不按轮次关联。
     * 解析入口（[LOCAL_PARSE_TURN]）与首帧布局（[LOCAL_FRAME_TURN]）各一条。
     */
    const val LOCAL_PARSE_TURN: String = "local:rich-parse"
    const val LOCAL_FRAME_TURN: String = "local:render-frame"
    const val LOCAL_VISIBLE_TURN: String = "local:visible-render"

    private const val HASH_PREFIX_LENGTH = 12

    private val enabled = AtomicBoolean(false)

    private val records = ConcurrentHashMap<String, TurnRecord>()
    private val order = ConcurrentLinkedQueue<String>()
    private val evictionLock = Any()

    /** 计数仅供单测/诊断自检，不对外暴露原始记录。 */
    private val activeTurns = AtomicInteger(0)

    private class TurnRecord(
        val idHash: String,
        val startNanos: Long,
        val startEpochMillis: Long,
    ) {
        val lock = Any()
        val marks = LinkedHashMap<Stage, Long>()
        @Volatile var completed: Boolean = false
    }

    /** 开启/关闭采集。关闭不主动清缓冲，但此后不再写入；快照仍按关闭口径返回空。 */
    fun setEnabled(enabled: Boolean) {
        this.enabled.set(enabled)
    }

    fun isEnabled(): Boolean = enabled.get()

    /** 清空全部内存记录。 */
    fun clear() {
        synchronized(evictionLock) {
            records.clear()
            order.clear()
            activeTurns.set(0)
        }
    }

    /**
     * 构造一轮诊断的稳定标识：会话 id + 本轮区分符（队首消息 id / 回复节点 id）。
     * 原始组合只作为哈希输入，不落快照、不进日志。
     */
    fun turnId(conversationId: String, discriminator: String?): String =
        "rm422:$conversationId:${discriminator ?: "-"}"

    /** 开始一轮诊断。重复调用同一 turnId 会覆盖旧记录（幂等，不会叠加）。 */
    fun begin(turnId: String) {
        if (!enabled.get()) return
        val hash = hashId(turnId)
        val record = TurnRecord(
            idHash = hash,
            startNanos = System.nanoTime(),
            startEpochMillis = System.currentTimeMillis(),
        )
        synchronized(evictionLock) {
            if (records.put(hash, record) == null) {
                order.add(hash)
                activeTurns.incrementAndGet()
            }
            evictIfNeededLocked()
        }
    }

    /**
     * 仅在该轮尚无记录时开始一轮；已存在则保留首轮起点与早期打点。
     * 供「UI 发送入口先 [begin]、服务链路随后补打点」的接线使用：服务侧重复进入
     * （重试、续跑、通知轮）不会把点击入口已记录的阶段覆盖掉。
     */
    fun ensureBegin(turnId: String) {
        if (!enabled.get()) return
        val hash = hashId(turnId)
        synchronized(evictionLock) {
            if (records.containsKey(hash)) return
            val record = TurnRecord(
                idHash = hash,
                startNanos = System.nanoTime(),
                startEpochMillis = System.currentTimeMillis(),
            )
            records[hash] = record
            order.add(hash)
            activeTurns.incrementAndGet()
            evictIfNeededLocked()
        }
    }

    /** 记录一个阶段打点。未 begin、重复同一阶段、关闭采集时均安全忽略。 */
    fun mark(turnId: String, stage: Stage) {
        if (!enabled.get()) return
        val record = records[hashId(turnId)] ?: return
        synchronized(record.lock) {
            // 同一阶段只保留首次出现；乱序到达仍按插入顺序保留，差值按顺序计算。
            if (!record.marks.containsKey(stage)) {
                record.marks[stage] = System.nanoTime()
            }
        }
    }

    /** 标记本轮完成。未 begin 或关闭采集时安全忽略。 */
    fun finish(turnId: String) {
        if (!enabled.get()) return
        val record = records[hashId(turnId)] ?: return
        record.completed = true
        mark(turnId, Stage.COMPLETED)
    }

    /**
     * 返回最近最多 [limit] 轮的快照，新的在前。
     * 采集关闭时返回空列表；不返回原始记录对象。
     */
    fun snapshot(limit: Int = MAX_TURNS): List<TurnSnapshot> {
        if (!enabled.get()) return emptyList()
        val cap = limit.coerceAtLeast(0)
        if (cap == 0) return emptyList()
        return order.reversed()
            .take(cap)
            .mapNotNull { records[it]?.toSnapshot() }
    }

    private fun TurnRecord.toSnapshot(): TurnSnapshot {
        val stageMarks: List<StageMark>
        val totalNanos: Long
        synchronized(lock) {
            var previousNanos = startNanos
            stageMarks = marks.map { (stage, nanos) ->
                val elapsed = nanos - startNanos
                val delta = nanos - previousNanos
                previousNanos = nanos
                StageMark(
                    stage = stage,
                    elapsedMs = elapsed.coerceAtLeast(0L) / 1_000_000L,
                    deltaMs = delta.coerceAtLeast(0L) / 1_000_000L,
                )
            }
            val lastNanos = marks.values.lastOrNull() ?: startNanos
            totalNanos = lastNanos - startNanos
        }
        return TurnSnapshot(
            turnIdHash = idHash,
            startedAtEpochMillis = startEpochMillis,
            stages = stageMarks,
            totalElapsedMs = totalNanos.coerceAtLeast(0L) / 1_000_000L,
            completed = completed,
        )
    }

    private fun evictIfNeededLocked() {
        while (activeTurns.get() > MAX_TURNS) {
            val oldest = order.poll() ?: break
            if (records.remove(oldest) != null) {
                activeTurns.decrementAndGet()
            }
        }
    }

    private fun hashId(turnId: String): String {
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-256").digest(turnId.toByteArray(Charsets.UTF_8))
            digest.joinToString("") { "%02x".format(it) }.take(HASH_PREFIX_LENGTH)
        }.getOrElse {
            // 摘要算法不可用时退回稳定的身份哈希，仍不落原始 turnId。
            turnId.hashCode().toUInt().toString(16).padStart(HASH_PREFIX_LENGTH, '0')
                .take(HASH_PREFIX_LENGTH)
        }
    }
}
