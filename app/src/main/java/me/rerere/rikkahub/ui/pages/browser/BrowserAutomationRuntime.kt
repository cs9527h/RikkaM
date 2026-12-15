package me.rerere.rikkahub.ui.pages.browser

/**
 * RM3-077 的自动化运行时：把「门禁 → 打运行令牌 → 交给渲染进程 → 结果回填」这条链路
 * 从 Compose 页面里抽出来，好让 JVM 单测真的走一遍调用链。
 *
 * 一条必须写明的边界：**WebView 没有办法强制终止已经进入渲染进程的 JS**。
 * `webView.stopLoading()` 只停网络加载，`evaluateJavascript` 一旦派发就一定会跑完。
 * 所以这里做的是「协作式中断」——每个脚本执行前先比对运行令牌，令牌对不上就直接返回
 * `RUN_CANCELLED`，不产生任何页面副作用；已经在跑的脚本只能等它自己结束，其返回值会因为
 * 控制权纪元（epoch）过期而被丢弃，不会写进轨迹、也不会被当成成功。
 */
enum class BrowserActionOrigin(val code: String, val label: String) {
    /** 用户自己点的（地址栏、标签、面板按钮）。 */
    USER("USER", "用户操作"),

    /** 自动化步骤，必须过接管门禁。 */
    AUTOMATION("AUTOMATION", "自动执行"),
}

enum class BrowserActionReversibility(val code: String) {
    REVERSIBLE("REVERSIBLE"),
    IRREVERSIBLE("IRREVERSIBLE"),
}

/** 动作目录：哪些要过门禁、哪些不可逆、停止后哪些允许重放。 */
object BrowserActionCatalog {
    /** 一旦送进渲染进程就无法撤回的动作：停止后不允许自动重放。 */
    private val irreversible = setOf(
        BrowserActionKind.CLICK,
        BrowserActionKind.NAVIGATE,
        BrowserActionKind.UPLOAD,
        BrowserActionKind.DOWNLOAD,
    )

    /** 停止后可以安全重跑的动作：只读或者结果可覆盖。 */
    private val replayableAfterStop = setOf(
        BrowserActionKind.SCAN,
        BrowserActionKind.EXTRACT,
        BrowserActionKind.SCROLL,
        BrowserActionKind.TYPE,
    )

    fun reversibility(kind: BrowserActionKind): BrowserActionReversibility =
        if (kind in irreversible) BrowserActionReversibility.IRREVERSIBLE else BrowserActionReversibility.REVERSIBLE

    /** 只有自动化来源的动作需要过接管门禁；用户自己点的不能被「接管」挡住。 */
    fun requiresGate(origin: BrowserActionOrigin): Boolean = origin == BrowserActionOrigin.AUTOMATION

    fun replayableAfterStop(kind: BrowserActionKind): Boolean = kind in replayableAfterStop

    fun planReplay(kinds: List<BrowserActionKind>): BrowserReplayPlan = BrowserReplayPlan(
        replay = kinds.filter { replayableAfterStop(it) },
        dropped = kinds.filterNot { replayableAfterStop(it) },
    )
}

data class BrowserReplayPlan(
    val replay: List<BrowserActionKind>,
    val dropped: List<BrowserActionKind>,
) {
    val irreversibleDropped: List<BrowserActionKind>
        get() = dropped.filter { BrowserActionCatalog.reversibility(it) == BrowserActionReversibility.IRREVERSIBLE }
}

/** 运行令牌：写在 `window.__rikkaRunToken` 上，脚本执行前比对。 */
object BrowserRunToken {
    const val VARIABLE = "__rikkaRunToken"
    const val CANCELLED_ERROR = "RUN_CANCELLED"

    private val pattern = Regex("[A-Za-z0-9_-]{1,64}")

    fun isValid(token: String): Boolean = pattern.matches(token)

    /** 把渲染进程里的令牌改成 [token]；传空串表示立即让所有在途脚本失效。 */
    fun assignScript(token: String): String {
        val literal = if (isValid(token)) "'$token'" else "''"
        return "window.$VARIABLE=$literal;"
    }

    /**
     * 给脚本套一层令牌检查。脚本体必须是表达式（现有脚本都是 IIFE 或单条调用），
     * 尾部 `;` 会被去掉，避免 `return (a);;` 这种语法错误。
     */
    fun guardedScript(script: String, token: String): String {
        if (!isValid(token)) return script
        val body = script.trim().trimEnd(';')
        if (body.isEmpty()) return script
        return """
            (function(){
              if (window.$VARIABLE !== '$token') return JSON.stringify({ok:false,error:'$CANCELLED_ERROR'});
              return $body;
            })()
        """.trimIndent()
    }
}

/** 把脚本真正交给页面；WebView 实现里就是 `evaluateJavascript`，单测里用假实现。 */
fun interface BrowserScriptRunner {
    fun run(script: String, onResult: (String?) -> Unit)
}

/**
 * 一次动作的结果。[outcome] 为 `OK` 且 [executed] 为 false 表示「已派发、尚未回填」。
 */
data class BrowserExecutionOutcome(
    val kind: BrowserActionKind,
    val outcome: BrowserActionOutcome,
    val detail: String = "",
    val epoch: Long = 0,
    val executed: Boolean = false,
    val result: BrowserActionResult? = null,
    /** 渲染进程返回的原始字符串；提取/扫描要自己解析，不能只拿到 ok/error。 */
    val raw: String = "",
)

/**
 * 浏览器自动化运行时。所有会碰页面的入口（提取、扫描、点击、输入、滚动、导航、上传、下载）
 * 都要从这里走，这样「有没有过门禁」是一个可以在 JVM 里断言的事实，而不是靠读代码。
 */
class BrowserAutomationRuntime(
    private val controller: BrowserTakeoverController,
    private val trace: BrowserExecutionTrace,
    private val clock: () -> Long = System::currentTimeMillis,
    private val tokenFactory: () -> String = { "rt-" + java.lang.Long.toString(clock(), 36) + "-" + (1..999).random() },
    private val onTraceChanged: () -> Unit = {},
) {
    var runId: String = ""
        private set
    var runToken: String = ""
        private set
    var runStartedAt: Long = 0
        private set
    var stepCount: Int = 0
        private set
    var failureCount: Int = 0
        private set

    val mode: BrowserControlMode get() = controller.mode
    val epoch: Long get() = controller.epoch

    fun startRun(source: String = "browser-page", id: String = ""): Boolean {
        if (!controller.startRun(id)) return false
        runId = controller.runId
        runToken = tokenFactory()
        runStartedAt = clock()
        stepCount = 0
        failureCount = 0
        trace.record(
            BrowserActionKind.RUN_START,
            "开始执行",
            BrowserActionOutcome.OK,
            "来源 $source · 令牌 ${runToken.take(16)}",
            atMillis = clock(),
        )
        onTraceChanged()
        return true
    }

    fun stop(): Boolean {
        if (!controller.stop()) return false
        runToken = ""
        trace.record(
            BrowserActionKind.STOP,
            "用户停止",
            BrowserActionOutcome.OK,
            "已执行 $stepCount 步 · 失败 $failureCount 步",
            atMillis = clock(),
        )
        onTraceChanged()
        return true
    }

    fun takeOver(): Boolean {
        if (!controller.takeOver()) return false
        runToken = ""
        trace.record(
            BrowserActionKind.TAKE_OVER,
            "用户接管",
            BrowserActionOutcome.OK,
            "旧 epoch ${controller.epoch - 1} 的在途结果将被丢弃",
            atMillis = clock(),
        )
        onTraceChanged()
        return true
    }

    fun release(): Boolean {
        if (!controller.release()) return false
        runToken = tokenFactory()
        trace.record(
            BrowserActionKind.RELEASE,
            "交还自动化",
            BrowserActionOutcome.OK,
            "新 epoch ${controller.epoch}",
            atMillis = clock(),
        )
        onTraceChanged()
        return true
    }

    /** 把当前令牌同步给渲染进程；停止/接管后调用它可以让在途脚本立刻失效。 */
    fun tokenSyncScript(): String = BrowserRunToken.assignScript(runToken)

    /**
     * 执行一个页面动作。
     *
     * - [origin] 为 [BrowserActionOrigin.AUTOMATION] 时先过 `guardAutomationStep`，
     *   被接管/停止后直接返回 BLOCKED，脚本根本不会进渲染进程；
     * - 返回值的 [BrowserExecutionOutcome.executed] 为 false 表示只是「已派发」，
     *   最终结果通过 [onFinished] 回来；
     * - 结果回来时用发起时的 [BrowserExecutionOutcome.epoch] 复核，接管/停止后一律按
     *   `CANCELLED` 丢弃，不会写成功轨迹。
     */
    fun execute(
        kind: BrowserActionKind,
        target: String,
        origin: BrowserActionOrigin,
        runner: BrowserScriptRunner,
        script: String? = null,
        detail: String = "",
        pageId: String = "",
        host: String = "",
        sensitiveText: String = "",
        onFinished: (BrowserExecutionOutcome) -> Unit = {},
    ): BrowserExecutionOutcome {
        val guard = if (BrowserActionCatalog.requiresGate(origin)) {
            ensureAutomationRun()
        } else {
            BrowserActionGuard(allowed = true, epoch = controller.epoch)
        }
        if (!guard.allowed) {
            val message = controller.blockMessage(guard.reason)
            trace.record(kind, target, BrowserActionOutcome.BLOCKED, guard.reason, pageId, host, clock())
            onTraceChanged()
            return BrowserExecutionOutcome(kind, BrowserActionOutcome.BLOCKED, message, guard.epoch).also(onFinished)
        }

        val payload = script.orEmpty()
        if (payload.isBlank()) {
            // 没有脚本的入口（上传/下载这类页面回调）只需要过门禁 + 记轨迹，不碰渲染进程。
            val outcome = BrowserExecutionOutcome(kind, BrowserActionOutcome.OK, detail, guard.epoch)
            trace.record(kind, target, outcome.outcome, BrowserTraceRedactor.redactText(detail), pageId, host, clock())
            onTraceChanged()
            onFinished(outcome)
            return outcome
        }
        val prepared = BrowserRunToken.guardedScript(payload, runToken)
        stepCount++

        var finished = false
        runner.run(prepared) { raw ->
            if (finished) return@run
            finished = true
            if (!controller.isCurrent(guard.epoch)) {
                // 接管/停止/交还都会推进 epoch：这一份结果已经不属于当前控制权，直接丢弃。
                trace.record(kind, target, BrowserActionOutcome.CANCELLED, "STALE_EPOCH", pageId, host, clock())
                onTraceChanged()
                onFinished(
                    BrowserExecutionOutcome(
                        kind,
                        BrowserActionOutcome.CANCELLED,
                        "控制权已变化，旧结果已丢弃",
                        guard.epoch,
                        executed = true,
                    ),
                )
                return@run
            }
            val result = BrowserAutomationResults.parse(raw.orEmpty())
            val outcome = when {
                result.ok -> BrowserExecutionOutcome(
                    kind,
                    BrowserActionOutcome.OK,
                    "已执行 ${sensitiveDetail(sensitiveText)}".trim(),
                    guard.epoch,
                    executed = true,
                    result = result,
                    raw = raw.orEmpty(),
                )

                result.error == BrowserRunToken.CANCELLED_ERROR -> BrowserExecutionOutcome(
                    kind,
                    BrowserActionOutcome.CANCELLED,
                    "运行令牌已失效，脚本未产生副作用",
                    guard.epoch,
                    executed = true,
                    result = result,
                    raw = raw.orEmpty(),
                )

                else -> {
                    failureCount++
                    BrowserExecutionOutcome(
                        kind,
                        BrowserActionOutcome.FAILED,
                        result.error,
                        guard.epoch,
                        executed = true,
                        result = result,
                        raw = raw.orEmpty(),
                    )
                }
            }
            trace.record(kind, target, outcome.outcome, outcome.detail, pageId, host, clock())
            onTraceChanged()
            onFinished(outcome)
        }
        return BrowserExecutionOutcome(kind, BrowserActionOutcome.OK, "已派发", guard.epoch, executed = false)
    }

    /**
     * 只在空闲时自动开一轮（等价于「第一次点页面元素就开始一轮」）。
     *
     * 已停止时**不**自动重启：用户点了停止就是明确的意思，恢复必须由用户显式
     * [startRun]（界面上的「重新开始」按钮），否则 stop 就成了一个可以自己消失的状态。
     */
    private fun ensureAutomationRun(): BrowserActionGuard {
        if (controller.mode == BrowserControlMode.IDLE) {
            startRun()
        }
        return controller.guardAutomationStep()
    }

    /** 没有脚本的入口（上传/下载回调、被拦下的动作）用这个记轨迹。 */
    fun record(
        kind: BrowserActionKind,
        target: String,
        outcome: BrowserActionOutcome = BrowserActionOutcome.OK,
        detail: String = "",
        pageId: String = "",
        host: String = "",
    ): BrowserTraceEntry {
        val entry = trace.record(kind, target, outcome, detail, pageId, host, clock())
        onTraceChanged()
        return entry
    }

    /**
     * 页面回调（fileChooser / download）的来源判定：自动化跑着的时候，这些回调多半是被
     * 自动点击触发的，必须一起走门禁；否则只算用户操作。
     */
    fun pageEventOrigin(): BrowserActionOrigin =
        if (controller.mode == BrowserControlMode.AUTOMATION) BrowserActionOrigin.AUTOMATION else BrowserActionOrigin.USER

    /** 输入内容不进轨迹：只留长度，避免把密码/验证码写进日志文件。 */
    private fun sensitiveDetail(sensitiveText: String): String =
        if (sensitiveText.isEmpty()) "" else "（已脱敏 ${sensitiveText.length} 字）"
}