package me.rerere.rikkahub.ui.pages.browser

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 会写进轨迹的动作种类；[label] 只用于界面展示。 */
enum class BrowserActionKind(val code: String, val label: String) {
    NAVIGATE("NAVIGATE", "导航"),
    EXTRACT("EXTRACT", "提取正文"),
    SCAN("SCAN", "扫描元素"),
    CLICK("CLICK", "点击"),
    TYPE("TYPE", "输入"),
    SCROLL("SCROLL", "滚动"),
    UPLOAD("UPLOAD", "上传"),
    DOWNLOAD("DOWNLOAD", "下载"),
    RUN_START("RUN_START", "开始执行"),
    RUN_FINISH("RUN_FINISH", "结束执行"),
    STOP("STOP", "停止"),
    TAKE_OVER("TAKE_OVER", "接管"),
    RELEASE("RELEASE", "交还"),
}

enum class BrowserActionOutcome(val code: String, val label: String) {
    OK("OK", "成功"),
    FAILED("FAILED", "失败"),
    BLOCKED("BLOCKED", "拦截"),
    CANCELLED("CANCELLED", "已丢弃"),
}

/** 一条操作轨迹。文本字段一律单行截断，网页内容与错误原因都可能很长或带控制字符。 */
@Serializable
data class BrowserTraceEntry(
    val seq: Int,
    val atMillis: Long,
    val kind: String,
    val outcome: String,
    val target: String = "",
    val detail: String = "",
    val pageId: String = "",
    val host: String = "",
)

/**
 * RM3-077 的实时轨迹：固定容量的环形缓冲，序号单调递增，超出容量丢最旧的一条。
 * 只做内存记录与 JSONL 导出；写文件由界面层负责，避免在策略层碰 IO。
 */
class BrowserExecutionTrace(private val capacity: Int = 200) {
    private val entries = ArrayList<BrowserTraceEntry>()
    private var nextSeq = 1
    private val json = Json { encodeDefaults = true }

    var droppedCount: Int = 0
        private set

    @Synchronized
    fun record(
        kind: BrowserActionKind,
        target: String = "",
        outcome: BrowserActionOutcome = BrowserActionOutcome.OK,
        detail: String = "",
        pageId: String = "",
        host: String = "",
        atMillis: Long = System.currentTimeMillis(),
    ): BrowserTraceEntry {
        val entry = BrowserTraceEntry(
            seq = nextSeq++,
            atMillis = atMillis,
            kind = kind.code,
            outcome = outcome.code,
            target = oneLine(target, 80),
            detail = oneLine(detail, 160),
            pageId = oneLine(pageId, 64),
            host = oneLine(host, 80),
        )
        entries += entry
        while (entries.size > capacity) {
            entries.removeAt(0)
            droppedCount++
        }
        return entry
    }

    @Synchronized
    fun snapshot(): List<BrowserTraceEntry> = entries.toList()

    @Synchronized
    fun clear() {
        entries.clear()
        droppedCount = 0
    }

    /** 按结果计数的摘要，界面顶部用「成功 8 · 拦截 1」这种形式展示。 */
    @Synchronized
    fun outcomeCounts(): Map<String, Int> = entries.groupingBy { it.outcome }.eachCount()

    @Synchronized
    fun latest(): BrowserTraceEntry? = entries.lastOrNull()

    @Synchronized
    fun toJsonLines(): String = entries.joinToString("\n") { json.encodeToString(it) }

    private fun oneLine(value: String, maxChars: Int): String =
        BrowserExtraction.clean(value, maxChars).orEmpty()
}

/** 浏览器控制权状态；[AUTOMATION] 之外的三种都表示自动化不能再动页面。 */
enum class BrowserControlMode(val code: String, val label: String) {
    IDLE("IDLE", "空闲"),
    AUTOMATION("AUTOMATION", "自动执行"),
    USER("USER", "手动接管"),
    STOPPED("STOPPED", "已停止"),
}

/**
 * 自动化步骤的门禁结论。[epoch] 是拿到放行时的控制权纪元：异步结果回来时必须用
 * [BrowserTakeoverController.isCurrent] 复核，接管/停止之后的旧结果要丢掉。
 */
data class BrowserActionGuard(
    val allowed: Boolean,
    val reason: String = "",
    val epoch: Long = 0,
) {
    companion object {
        const val TAKEOVER_ACTIVE = "TAKEOVER_ACTIVE"
        const val AUTOMATION_STOPPED = "AUTOMATION_STOPPED"
        const val NO_RUN = "NO_RUN"
    }
}

/**
 * 自动化与用户之间的控制权仲裁：
 *
 * - 用户接管（[takeOver]）之后自动化步骤全部拒绝，直到用户主动 [release] 交还；
 * - 停止（[stop]）结束当前任务，自动化不能自己恢复，必须重新 [startRun]；
 * - 用户握着控制权时 [startRun] 失败，避免后台任务把页面抢回去；
 * - 每次状态变化都会推进 [epoch]，让在途动作的旧结果失效。
 */
class BrowserTakeoverController {
    var mode: BrowserControlMode = BrowserControlMode.IDLE
        private set

    var runId: String = ""
        private set

    var epoch: Long = 0
        private set

    var takeoverCount: Int = 0
        private set

    /** 同一毫秒内连续 startRun（停止后立刻重开）也必须拿到不同的 runId。 */
    private var runSeq: Long = 0

    @Synchronized
    fun startRun(id: String = ""): Boolean {
        if (mode == BrowserControlMode.USER) return false
        runId = id.ifBlank { "browser-run-${System.currentTimeMillis()}-${++runSeq}" }
        mode = BrowserControlMode.AUTOMATION
        epoch++
        return true
    }

    /** 只有自动化正在跑的时候才有「接管」可言；重复点击不重复计数。 */
    @Synchronized
    fun takeOver(): Boolean {
        if (mode != BrowserControlMode.AUTOMATION) return false
        mode = BrowserControlMode.USER
        takeoverCount++
        epoch++
        return true
    }

    @Synchronized
    fun release(): Boolean {
        if (mode != BrowserControlMode.USER) return false
        mode = if (runId.isNotEmpty()) BrowserControlMode.AUTOMATION else BrowserControlMode.IDLE
        epoch++
        return true
    }

    /** 幂等：已经停止或本来就空闲时返回 false，且不改状态。 */
    @Synchronized
    fun stop(): Boolean {
        if (mode == BrowserControlMode.STOPPED || mode == BrowserControlMode.IDLE) return false
        mode = BrowserControlMode.STOPPED
        epoch++
        return true
    }

    @Synchronized
    fun guardAutomationStep(): BrowserActionGuard = when (mode) {
        BrowserControlMode.AUTOMATION -> BrowserActionGuard(allowed = true, epoch = epoch)
        BrowserControlMode.USER -> BrowserActionGuard(false, BrowserActionGuard.TAKEOVER_ACTIVE, epoch)
        BrowserControlMode.STOPPED -> BrowserActionGuard(false, BrowserActionGuard.AUTOMATION_STOPPED, epoch)
        BrowserControlMode.IDLE -> BrowserActionGuard(false, BrowserActionGuard.NO_RUN, epoch)
    }

    /** 拿结果前复核控制权是否还是发起时的那一版。 */
    @Synchronized
    fun isCurrent(epoch: Long): Boolean = this.epoch == epoch

    /** 界面文案：给被拦下的步骤一句能照做的提示。 */
    fun blockMessage(reason: String): String = when (reason) {
        BrowserActionGuard.TAKEOVER_ACTIVE -> "已被手动接管，点「交还」后才会继续自动执行"
        BrowserActionGuard.AUTOMATION_STOPPED -> "自动执行已停止，重新开始时再点页面操作"
        BrowserActionGuard.NO_RUN -> "当前没有自动执行任务"
        else -> "自动执行已被拦截"
    }

    /** 状态徽标文案。 */
    fun statusLine(): String = when (mode) {
        BrowserControlMode.IDLE -> "空闲 · 用户直接操作页面"
        BrowserControlMode.AUTOMATION -> "自动执行中 · 可随时停止或接管"
        BrowserControlMode.USER -> "已接管 · 自动化已暂停"
        BrowserControlMode.STOPPED -> "已停止 · 自动化不会自行恢复"
    }
}