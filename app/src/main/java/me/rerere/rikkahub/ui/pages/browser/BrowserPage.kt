package me.rerere.rikkahub.ui.pages.browser

import android.net.Uri
import android.webkit.MimeTypeMap
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.ArrowLeft01
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.Earth
import me.rerere.hugeicons.stroke.Refresh01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.automation.AutomationRunHistory
import me.rerere.rikkahub.data.files.createManagedFileOpenIntent
import me.rerere.rikkahub.data.files.exportManagedFile
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.ui.theme.RmTheme
import me.rerere.rikkahub.ui.theme.rounded
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.utils.formatByteSize
import me.rerere.ui.webview.WebContent
import me.rerere.ui.webview.WebView
import me.rerere.ui.webview.WebViewState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.uuid.Uuid

private data class BrowserTab(
    val id: String,
    val url: String = "about:blank",
    val title: String = "新标签页",
    /** RM3-075：标签页独占的 WebView Profile；null 表示名字不合法或设备不支持，退回共享存储。 */
    val profileName: String?,
) {
    companion object {
        /** Profile 名与标签页 id 一一对应，关闭标签页时才能准确删掉它的数据。 */
        fun create(url: String = "about:blank"): BrowserTab {
            val id = Uuid.random().toString()
            return BrowserTab(id = id, url = url, profileName = BrowserProfileManager.profileNameFor(id))
        }
    }
}

/** 网页正在等待用户授权的一次上传；授权只对这一次选择有效。 */
private data class PendingUpload(
    val pageUrl: String,
    val host: String,
    val accept: String,
    val multiple: Boolean = false,
)

/** 已通过类型校验、等待用户确认落盘的一次下载。 */
private data class PendingDownload(
    val url: String,
    val host: String,
    val displayName: String,
    val contentLength: Long,
    val decision: BrowserFileDecision.Allow,
)

/**
 * 独立浏览器工作区：标签、地址栏、前进后退和停止都由本页自己持有。
 * 页面只接受 http/https，file/content/javascript 等本机桥在 [BrowserUrlPolicy] 已被拒绝。
 *
 * RM3-076：上传要逐次显式授权（[BrowserUploadConsentDialog]），下载要确认文件名/来源/体积，
 * 成果落进应用内下载目录并记账（[BrowserFileRepository]）。
 * RM3-077：**所有**自动化入口都走 [BrowserAutomationRuntime]（门禁 → 运行令牌 → 派发 → 结果回填），
 * 轨迹同时落盘到 `filesDir/browser_traces/`，run 生命周期写进自动化中心的历史结构。
 */
@Composable
fun BrowserPage() {
    val context = LocalContext.current
    val initial = remember { BrowserTab.create() }
    val tabs = remember { mutableStateListOf(initial) }
    val states = remember { mutableStateMapOf<String, WebViewState>() }
    var activeId by rememberSaveable { mutableStateOf(initial.id) }
    var urlText by rememberSaveable { mutableStateOf(initial.url) }
    var editing by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var extracted by remember { mutableStateOf<BrowserExtractedPage?>(null) }
    var elementTree by remember { mutableStateOf<BrowserElementTree?>(null) }
    var actionStatus by remember { mutableStateOf<String?>(null) }
    var typingElement by remember { mutableStateOf<BrowserElement?>(null) }
    var typingText by remember { mutableStateOf("") }

    // RM3-076 文件链
    val repository = remember { BrowserFileRepository(context) }
    var downloads by remember { mutableStateOf<List<BrowserDownloadRecord>>(emptyList()) }
    var runningName by remember { mutableStateOf("") }
    var runningBytes by remember { mutableStateOf(0L) }
    var downloadJob by remember { mutableStateOf<Job?>(null) }
    var exportTarget by remember { mutableStateOf<BrowserDownloadRecord?>(null) }
    var uploadDialog by remember { mutableStateOf<PendingUpload?>(null) }
    var uploadPending by remember { mutableStateOf<PendingUpload?>(null) }
    var uploadCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    var downloadPrompt by remember { mutableStateOf<PendingDownload?>(null) }

    // RM3-077 轨迹、持久化与接管
    val traceStore = remember { BrowserTraceStore(File(context.filesDir, BROWSER_TRACE_DIR)) }
    val runReporter = remember { BrowserRunReporter(AutomationRunHistory(File(context.filesDir, AUTOMATION_HISTORY_DIR))) }
    val trace = remember { BrowserExecutionTrace() }
    val control = remember { BrowserTakeoverController() }
    var traceEntries by remember { mutableStateOf<List<BrowserTraceEntry>>(emptyList()) }
    var traceCounts by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var controlMode by remember { mutableStateOf(BrowserControlMode.IDLE) }
    var restoredEntries by remember { mutableStateOf<List<BrowserTraceEntry>>(emptyList()) }
    var restoredRun by remember { mutableStateOf("") }
    var lastPersistedSeq by remember { mutableStateOf(0) }
    var reportedRun by remember { mutableStateOf("") }
    var showTrace by remember { mutableStateOf(false) }
    var showDownloads by remember { mutableStateOf(false) }

    // RM3-075 站点授权：非空时自动化只允许在授权站点执行
    val grantPrefs = remember { context.getSharedPreferences("browser_site_grants", android.content.Context.MODE_PRIVATE) }
    var siteGrants by remember { mutableStateOf(BrowserSiteGrants.parse(grantPrefs.getString("hosts", "").orEmpty())) }
    var showGrantDialog by remember { mutableStateOf(false) }
    var grantDraft by remember { mutableStateOf("") }
    // RM3-075：清理站点数据前的 Cookie 快照，可跨进程恢复最近一次清理
    var lastSessionSnapshot by remember {
        mutableStateOf(
            grantPrefs.getString("last_clear_url", null)?.let { savedUrl ->
                BrowserSessionPolicy.snapshot(
                    url = savedUrl,
                    cookieHeader = grantPrefs.getString("last_clear_cookies", "").orEmpty(),
                    nowMillis = grantPrefs.getLong("last_clear_at", 0L),
                )
            },
        )
    }

    val runtime = remember {
        BrowserAutomationRuntime(
            controller = control,
            trace = trace,
            onTraceChanged = {
                controlMode = control.mode
                traceEntries = trace.snapshot()
                traceCounts = trace.outcomeCounts()
                val runId = control.runId
                if (runId.isNotBlank()) {
                    traceEntries.filter { it.seq > lastPersistedSeq }.forEach { entry ->
                        traceStore.append(runId, entry)
                        lastPersistedSeq = entry.seq
                    }
                    if (runId != reportedRun && control.mode == BrowserControlMode.AUTOMATION) {
                        reportedRun = runId
                        runReporter.start(runId, "浏览器页面")
                    }
                }
            },
        )
    }

    val active = tabs.firstOrNull { it.id == activeId } ?: tabs.first()
    val state = states.getOrPut(active.id) {
        WebViewState(
            initialContent = WebContent.Url(active.url),
            profileName = active.profileName,
            settings = {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                setSupportMultipleWindows(false)
                setJavaScriptCanOpenWindowsAutomatically(false)
                builtInZoomControls = true
                displayZoomControls = false
                useWideViewPort = true
                loadWithOverviewMode = true
            },
        )
    }

    /** 没有脚本的入口（上传/下载回调）也要把结果记进轨迹。 */
    fun logEvent(
        kind: BrowserActionKind,
        target: String,
        outcome: BrowserActionOutcome = BrowserActionOutcome.OK,
        detail: String = "",
    ) {
        runtime.record(
            kind = kind,
            target = target,
            outcome = outcome,
            detail = detail,
            pageId = elementTree?.pageId.orEmpty(),
            host = BrowserUrlPolicy.hostOf(state.currentUrl.orEmpty()),
        )
    }

    fun describe(outcome: BrowserExecutionOutcome, label: String): String = when (outcome.outcome) {
        BrowserActionOutcome.OK -> if (outcome.executed) "已执行：$label" else "已派发：$label"
        BrowserActionOutcome.BLOCKED -> outcome.detail
        BrowserActionOutcome.CANCELLED -> outcome.detail.ifBlank { "结果已丢弃" }
        BrowserActionOutcome.FAILED -> when (outcome.detail) {
            "STALE_ELEMENT" -> "元素已过期，请重新扫描元素"
            "NOT_EDITABLE" -> "该元素不可输入"
            "EMPTY_TEXT" -> "输入内容为空"
            "TEXT_TOO_LONG" -> "输入内容超过 4096 字"
            else -> "执行失败：${outcome.detail}"
        }
    }

    // `evaluateJavascript` 只在这里出现一次：所有自动化脚本都必须先过 runtime 的门禁与令牌。
    val scriptRunner = BrowserScriptRunner { prepared, callback ->
        val webView = state.webView
        if (webView == null) callback(null) else webView.evaluateJavascript(prepared) { raw -> callback(raw) }
    }
    val noopRunner = BrowserScriptRunner { _, callback -> callback(null) }

    /**
     * 自动化动作的唯一出口：门禁、运行令牌、轨迹、纪元复核都在 [BrowserAutomationRuntime] 里，
     * 页面只负责把脚本交出去和把结果翻译成文案。
     */
    fun runAction(
        kind: BrowserActionKind,
        target: String,
        script: String? = null,
        sensitiveText: String = "",
        detail: String = "",
        onResult: (BrowserExecutionOutcome) -> Unit = {},
    ) {
        val host = BrowserUrlPolicy.hostOf(state.currentUrl.orEmpty())
        if (!BrowserSiteGrants.isAuthorized(host, siteGrants)) {
            val message = BrowserSiteGrants.describe(host, siteGrants)
            runtime.record(kind, target, BrowserActionOutcome.BLOCKED, "SITE_NOT_AUTHORIZED", elementTree?.pageId.orEmpty(), host)
            actionStatus = message
            scope.launch { snackbar.showSnackbar(message) }
            onResult(BrowserExecutionOutcome(kind, BrowserActionOutcome.BLOCKED, message, runtime.epoch))
            return
        }
        runtime.execute(
            kind = kind,
            target = target,
            origin = BrowserActionOrigin.AUTOMATION,
            runner = scriptRunner,
            script = script,
            detail = detail,
            pageId = elementTree?.pageId.orEmpty(),
            host = BrowserUrlPolicy.hostOf(state.currentUrl.orEmpty()),
            sensitiveText = sensitiveText,
            onFinished = { result ->
                actionStatus = describe(result, target)
                if (result.outcome == BrowserActionOutcome.BLOCKED || result.outcome == BrowserActionOutcome.CANCELLED) {
                    scope.launch { snackbar.showSnackbar(result.detail.ifBlank { "自动执行已被拦截" }) }
                }
                onResult(result)
            },
        )
    }

    // 网页上传：先要授权再开多选选择器；授权与否都要恰好回调一次 onReceiveValue
    state.fileChooserHandler = { params, callback ->
        when {
            uploadCallback != null -> {
                // 同一时刻只处理一个上传请求：并发请求直接失败，避免前一个回调永久悬着
                callback.onReceiveValue(null)
                logEvent(BrowserActionKind.UPLOAD, "并发上传请求", BrowserActionOutcome.BLOCKED, "UPLOAD_BUSY")
                true
            }

            else -> {
                val pageUrl = state.currentUrl.orEmpty()
                val accept = params.acceptTypes?.joinToString(",").orEmpty()
                val multiple = params.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE
                val gate = runtime.execute(
                    kind = BrowserActionKind.UPLOAD,
                    target = "请求选择文件",
                    origin = runtime.pageEventOrigin(),
                    runner = noopRunner,
                    detail = if (multiple) "多选 · accept=${accept.ifBlank { "任意" }}" else "单选 · accept=${accept.ifBlank { "任意" }}",
                    pageId = elementTree?.pageId.orEmpty(),
                    host = BrowserUrlPolicy.hostOf(pageUrl),
                )
                if (gate.outcome == BrowserActionOutcome.BLOCKED) {
                    callback.onReceiveValue(null)
                    scope.launch { snackbar.showSnackbar(gate.detail) }
                } else {
                    uploadCallback = callback
                    uploadDialog = PendingUpload(
                        pageUrl = pageUrl,
                        host = BrowserUrlPolicy.hostOf(pageUrl),
                        accept = accept,
                        multiple = multiple,
                    )
                }
                true
            }
        }
    }

    // 网页下载：先过门禁与协议/类型/体积校验，通过后再让用户确认落盘
    state.downloadHandler = { request ->
        val host = BrowserUrlPolicy.hostOf(request.url)
        val hint = BrowserFilePolicy.fileNameFromDisposition(request.contentDisposition)
        val gate = runtime.execute(
            kind = BrowserActionKind.DOWNLOAD,
            target = hint ?: request.url,
            origin = runtime.pageEventOrigin(),
            runner = noopRunner,
            detail = "网页请求下载",
            host = host,
            pageId = elementTree?.pageId.orEmpty(),
        )
        when {
            gate.outcome == BrowserActionOutcome.BLOCKED -> {
                scope.launch { snackbar.showSnackbar("已拦截下载：${gate.detail}") }
            }

            else -> when (val decision = BrowserFilePolicy.decideDownload(request.url, hint, request.mimeType, request.contentLength)) {
                is BrowserFileDecision.Deny -> {
                    logEvent(BrowserActionKind.DOWNLOAD, hint ?: request.url, BrowserActionOutcome.BLOCKED, decision.reason.code)
                    scope.launch { snackbar.showSnackbar("已拦截下载：${decision.reason.message}") }
                }

                is BrowserFileDecision.Allow -> {
                    downloadPrompt = PendingDownload(
                        url = request.url,
                        host = host,
                        displayName = hint ?: decision.fileName,
                        contentLength = request.contentLength,
                        decision = decision,
                    )
                    logEvent(BrowserActionKind.DOWNLOAD, decision.fileName, BrowserActionOutcome.OK, "等待用户确认")
                }
            }
        }
    }

    // 启动恢复：读最近一次 trace、清孤儿 .part、恢复下载台账
    LaunchedEffect(Unit) {
        val (savedEntries, savedRun, orphans) = withContext(Dispatchers.IO) {
            Triple(traceStore.loadLatest(), traceStore.latestRunId().orEmpty(), repository.cleanupOrphanPartials())
        }
        restoredEntries = savedEntries
        restoredRun = savedRun
        if (orphans > 0) {
            snackbar.showSnackbar("清理了 $orphans 个未完成的临时下载文件")
        }
        downloads = withContext(Dispatchers.IO) { repository.loadLedger().entries() }
    }

    // 页面销毁即视为本轮 run 结束：写一条 FINISH 并把控制权收成 STOPPED，避免回来时旧 run 还在「跑」
    DisposableEffect(Unit) {
        onDispose {
            val runId = control.runId
            if (runId.isNotBlank() && control.mode == BrowserControlMode.AUTOMATION) {
                runReporter.finish(runId, runtime.stepCount, runtime.failureCount)
            }
            downloadJob?.cancel()
            control.stop()
        }
    }

    val uploadPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val callback = uploadCallback
        uploadCallback = null
        val pending = uploadPending
        uploadPending = null
        if (callback == null) return@rememberLauncherForActivityResult
        if (uris.isEmpty() || pending == null) {
            callback.onReceiveValue(null)
            logEvent(BrowserActionKind.UPLOAD, "用户取消选择", BrowserActionOutcome.CANCELLED)
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            // 拿不到大小（ContentResolver 返回 -1）时先按「读前 N MB 计数」量一遍：超限立刻中止读取，
            // 量出来的真实大小再进策略，避免「未知大小」被当成免费通行证。
            val measured = withContext(Dispatchers.IO) {
                uris.map { uri ->
                    val info = queryPickedFile(context, uri)
                    if (info.sizeBytes >= 0) {
                        Triple(uri, info, false)
                    } else {
                        val probed = BrowserUploadSizeGuard.probe({ context.contentResolver.openInputStream(uri) })
                        Triple(uri, if (probed != null) info.copy(sizeBytes = probed) else info, probed == null)
                    }
                }
            }
            val candidates = measured.mapIndexed { index, (_, info, _) ->
                BrowserUploadCandidate(
                    name = info.name,
                    mimeType = info.mimeType,
                    // 量不出大小（超限中止）时按「上限 + 1」送进策略，让它走同一条体积拒绝路径。
                    sizeBytes = if (info.sizeBytes >= 0) info.sizeBytes else BrowserFilePolicy.MAX_UPLOAD_BYTES + 1,
                    index = index,
                )
            }
            val batch = BrowserFilePolicy.decideUploadBatch(pending.pageUrl, candidates, pending.accept)
            val denied = batch.denied.map { denial ->
                val info = measured[denial.candidate.index].second
                val unverified = measured[denial.candidate.index].third
                if (unverified) {
                    "${info.name}：无法确认大小，读取前 ${BrowserFilePolicy.MAX_UPLOAD_BYTES / (1024 * 1024)} MB 已超限"
                } else {
                    "${info.name}：${denial.reason.message}"
                }
            }.toMutableList()
            val accepted = batch.allowed.map { candidate -> measured[candidate.index].first }.toMutableList()
            if (accepted.isEmpty()) {
                callback.onReceiveValue(null)
                logEvent(BrowserActionKind.UPLOAD, measured.first().second.name, BrowserActionOutcome.BLOCKED, denied.firstOrNull().orEmpty())
                snackbar.showSnackbar("未上传：${denied.firstOrNull() ?: "文件不符合要求"}")
                return@launch
            }
            // 逐文件授权：ACTION_OPEN_DOCUMENT 给的授权可以持久化，拿不到就降级成本次有效。
            val persisted = withContext(Dispatchers.IO) { persistUploadPermission(context, accepted) }
            callback.onReceiveValue(accepted.toTypedArray())
            logEvent(
                BrowserActionKind.UPLOAD,
                "${accepted.size} 个文件",
                BrowserActionOutcome.OK,
                "→ ${pending.host.ifBlank { "当前页面" }} · 持久授权 $persisted/${accepted.size}" +
                    if (denied.isEmpty()) "" else " · 拒绝 ${denied.size} 个",
            )
            snackbar.showSnackbar(
                buildString {
                    append("已把 ${accepted.size} 个文件交给 ${pending.host.ifBlank { "当前页面" }}")
                    if (denied.isNotEmpty()) append("，${denied.size} 个被拒：${denied.first()}")
                },
            )
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val record = exportTarget
        exportTarget = null
        if (uri == null || record == null) return@rememberLauncherForActivityResult
        scope.launch {
            val file = repository.savedFile(record.fileName)
            if (file == null) {
                snackbar.showSnackbar("文件已不存在")
                return@launch
            }
            runCatching { exportManagedFile(context, file, uri) }
                .onSuccess { bytes -> snackbar.showSnackbar("已导出 ${record.fileName}（${formatByteSize(bytes)}）") }
                .onFailure { error -> snackbar.showSnackbar("导出失败：${error.message ?: "未知错误"}") }
        }
    }

    fun startDownload(pending: PendingDownload) {
        val record = BrowserDownloadRecord(
            id = "dl-${System.currentTimeMillis()}",
            fileName = pending.decision.fileName,
            displayName = pending.displayName,
            url = pending.url,
            host = pending.host,
            mimeType = pending.decision.mimeType,
            sizeBytes = pending.contentLength.coerceAtLeast(0),
            savedAtMillis = System.currentTimeMillis(),
            status = BrowserDownloadStatus.RUNNING,
            quarantined = pending.decision.quarantined,
            note = pending.decision.note,
        )
        runningName = record.fileName
        runningBytes = 0L
        downloadJob = scope.launch {
            repository.ledger.record(record)
            withContext(Dispatchers.IO) { repository.persistLedger() }
            downloads = repository.ledger.entries()
            try {
                val outcome = repository.download(
                    url = pending.url,
                    desiredName = pending.decision.fileName,
                    declaredMime = pending.decision.mimeType,
                    onProgress = { copied -> runningBytes = copied },
                )
                when (outcome) {
                    is BrowserDownloadOutcome.Saved -> {
                        val note = listOf(record.note, outcome.note).filter { it.isNotBlank() }.joinToString(" · ")
                        repository.ledger.update(record.id, BrowserDownloadStatus.SAVED, outcome.bytes, note)
                        logEvent(
                            BrowserActionKind.DOWNLOAD,
                            record.fileName,
                            BrowserActionOutcome.OK,
                            "${formatByteSize(outcome.bytes)} → ${record.host}" +
                                if (outcome.quarantined) " · 已隔离为 ${outcome.mimeType}" else "",
                        )
                        snackbar.showSnackbar("已保存 ${record.fileName}（${formatByteSize(outcome.bytes)}）")
                    }

                    is BrowserDownloadOutcome.Failed -> {
                        repository.ledger.update(record.id, BrowserDownloadStatus.FAILED, null, outcome.message)
                        logEvent(BrowserActionKind.DOWNLOAD, record.fileName, BrowserActionOutcome.FAILED, outcome.message)
                        snackbar.showSnackbar("下载失败：${outcome.message}")
                    }

                    BrowserDownloadOutcome.Cancelled -> {
                        repository.ledger.update(record.id, BrowserDownloadStatus.CANCELLED, null, "已取消")
                        logEvent(BrowserActionKind.DOWNLOAD, record.fileName, BrowserActionOutcome.CANCELLED, "已取消")
                    }
                }
                withContext(Dispatchers.IO) { repository.persistLedger() }
            } catch (cancelled: CancellationException) {
                // 用户取消：`.part` 已在 repository 里删掉，这里只补台账，然后让协程正常结束。
                repository.ledger.update(record.id, BrowserDownloadStatus.CANCELLED, null, "已取消")
                logEvent(BrowserActionKind.DOWNLOAD, record.fileName, BrowserActionOutcome.CANCELLED, "用户取消")
                withContext(NonCancellable + Dispatchers.IO) { repository.persistLedger() }
            } finally {
                withContext(NonCancellable) {
                    runningName = ""
                    runningBytes = 0L
                    downloadJob = null
                    downloads = repository.ledger.entries()
                }
            }
        }
    }

    fun openSaved(record: BrowserDownloadRecord) {
        scope.launch {
            val file = repository.savedFile(record.fileName)
            if (file == null) {
                snackbar.showSnackbar("文件已不存在")
                return@launch
            }
            val intent = runCatching { createManagedFileOpenIntent(context, file, record.mimeType) }.getOrNull()
            if (intent == null) {
                snackbar.showSnackbar("无法准备打开方式")
                return@launch
            }
            runCatching { context.startActivity(intent) }
                .onFailure { snackbar.showSnackbar("没有能打开 ${record.fileName} 的应用") }
        }
    }

    fun deleteSaved(record: BrowserDownloadRecord) {
        scope.launch {
            val deleted = withContext(Dispatchers.IO) { repository.deleteSaved(record) }
            repository.ledger.remove(record.id)
            withContext(Dispatchers.IO) { repository.persistLedger() }
            downloads = repository.ledger.entries()
            snackbar.showSnackbar(if (deleted) "已删除 ${record.fileName}" else "文件已不存在")
        }
    }

    /** 导出当前（或上次）run 的轨迹：已经是脱敏后的 JSONL，直接走分享面板。 */
    fun shareTrace() {
        val runId = control.runId.ifBlank { restoredRun }
        if (runId.isBlank()) {
            scope.launch { snackbar.showSnackbar("还没有可导出的执行轨迹") }
            return
        }
        scope.launch {
            val target = withContext(Dispatchers.IO) {
                val file = File(context.cacheDir, "browser-trace-$runId.jsonl")
                if (traceStore.export(runId, file) > 0) file else null
            }
            if (target == null) {
                snackbar.showSnackbar("轨迹文件不存在或为空")
                return@launch
            }
            runCatching { context.startActivity(createTraceShareIntent(context, target, runId)) }
                .onFailure { snackbar.showSnackbar("没有可用的分享方式") }
        }
    }

    LaunchedEffect(active.id, state.currentUrl, state.pageTitle) {
        val currentUrl = state.currentUrl ?: return@LaunchedEffect
        val index = tabs.indexOfFirst { it.id == active.id }
        if (index >= 0) {
            tabs[index] = tabs[index].copy(
                url = currentUrl,
                title = state.pageTitle?.takeIf { it.isNotBlank() } ?: BrowserUrlPolicy.hostOf(currentUrl)
                    .ifBlank { "新标签页" },
            )
        }
        if (!editing) urlText = currentUrl
    }

    fun openTab(url: String = "about:blank") {
        if (tabs.size >= 8) {
            scope.launch { snackbar.showSnackbar("最多同时打开 8 个标签页") }
            return
        }
        val tab = BrowserTab.create(url)
        tabs += tab
        activeId = tab.id
        urlText = url
        editing = false
    }

    fun closeTab(tab: BrowserTab) {
        val index = tabs.indexOfFirst { it.id == tab.id }
        if (index < 0) return
        states.remove(tab.id)?.webView?.destroy()
        // RM3-075：标签页关闭后连同它的 Cookie、站点存储与缓存一起删掉，避免数据残留。
        // WebView 仍存活或 Profile 仍在内存时删除会失败，此时保留数据并在下次启动时清理。
        BrowserProfileManager.deleteProfile(tab.profileName)
        tabs.removeAt(index)
        if (tabs.isEmpty()) {
            openTab()
        } else if (activeId == tab.id) {
            activeId = tabs[(index - 1).coerceAtLeast(0)].id
            urlText = tabs.first { it.id == activeId }.url
        }
    }

    /**
     * 地址栏导航算用户操作（origin=USER），但依然走 runtime：轨迹、令牌、纪元复核一条路。
     * 自动化触发的导航（origin=AUTOMATION）会被门禁挡住，不会再出现「绕过 runtime 直接 loadUrl」的路径。
     */
    fun go() {
        val normalized = BrowserUrlPolicy.normalize(urlText)
        if (normalized == null) {
            // 地址栏输入不是 http/https 时明确拒绝，不静默跳到本机文件或脚本。
            scope.launch { snackbar.showSnackbar("只支持 http/https 网页地址") }
            runtime.record(
                BrowserActionKind.NAVIGATE,
                urlText,
                BrowserActionOutcome.BLOCKED,
                "NOT_WEB_PAGE",
                host = BrowserUrlPolicy.hostOf(state.currentUrl.orEmpty()),
            )
            return
        }
        urlText = normalized
        editing = false
        runtime.execute(
            kind = BrowserActionKind.NAVIGATE,
            target = normalized,
            origin = BrowserActionOrigin.USER,
            runner = BrowserScriptRunner { _, callback ->
                state.loadUrl(normalized)
                callback(null)
            },
            host = BrowserUrlPolicy.hostOf(normalized),
        )
    }

    /**
     * 元素动作：先用 pageId 挡一层过期元素，再交给 runtime。
     * 这里不再是「裸 evaluateJavascript」——被接管/停止后脚本根本不会进渲染进程。
     */
    fun runElementAction(element: BrowserElement, kind: BrowserActionKind, script: String) {
        val tree = elementTree
        val blocked = tree?.let { BrowserAutomationPolicy.actionBlockReason(element.id, it.pageId) }
        if (blocked != null) {
            actionStatus = if (blocked == "STALE_ELEMENT") "页面已变化，元素已过期，请重新扫描" else "元素 id 不合法，已拒绝执行"
            logEvent(kind, element.label, BrowserActionOutcome.BLOCKED, blocked)
            return
        }
        runAction(kind = kind, target = element.label.ifBlank { element.role }, script = script)
    }

    BackHandler(state.canGoBack) { state.goBack() }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                navigationIcon = { BackButton() },
                title = {
                    OutlinedTextField(
                        value = urlText,
                        onValueChange = { urlText = it },
                        singleLine = true,
                        placeholder = { Text("https://") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { editing = it.isFocused },
                    )
                },
                actions = {
                    IconButton(onClick = { go() }) {
                        Icon(HugeIcons.Earth, contentDescription = "打开网址")
                    }
                    IconButton(onClick = { state.reload() }) {
                        Icon(HugeIcons.Refresh01, contentDescription = "刷新")
                    }
                    IconButton(onClick = { state.stopLoading() }) {
                        Icon(HugeIcons.Cancel01, contentDescription = "停止加载")
                    }
                },
                colors = CustomColors.topBarColors,
            )
        },
        containerColor = CustomColors.topBarColors.containerColor,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = RmSpace.Sm.value),
                horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { state.goBack() }, enabled = state.canGoBack) {
                    Icon(HugeIcons.ArrowLeft01, contentDescription = "后退")
                }
                IconButton(onClick = { state.goForward() }, enabled = state.canGoForward) {
                    Icon(HugeIcons.ArrowRight01, contentDescription = "前进")
                }
                Text(
                    BrowserUrlPolicy.hostOf(state.currentUrl.orEmpty()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { openTab() }) {
                    Icon(HugeIcons.Add01, contentDescription = "新标签页")
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = RmSpace.Sm.value),
                horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
            ) {
                TextButton(onClick = {
                    runAction(BrowserActionKind.EXTRACT, "提取正文", BrowserAutomationScripts.EXTRACT_DOCUMENT) { outcome ->
                        if (outcome.outcome == BrowserActionOutcome.OK) {
                            val page = BrowserExtraction.parseDocument(outcome.raw)
                            if (page == null) {
                                actionStatus = "未能解析页面正文"
                            } else {
                                extracted = page
                                elementTree = null
                            }
                        }
                    }
                }) { Text("提取正文") }
                TextButton(onClick = {
                    runAction(BrowserActionKind.SCAN, "扫描元素", BrowserAutomationScripts.SCAN_ELEMENTS) { outcome ->
                        if (outcome.outcome == BrowserActionOutcome.OK) {
                            val tree = BrowserExtraction.parseElements(outcome.raw)
                            elementTree = tree
                            extracted = null
                            actionStatus = if (tree == null) "未能解析页面元素" else "扫描到 ${tree.elements.size} 个元素"
                        }
                    }
                }) { Text("元素") }
                TextButton(onClick = {
                    runAction(BrowserActionKind.SCROLL, "向下滚动", BrowserAutomationScripts.scrollScript("down"))
                }) { Text("滚动") }
                TextButton(onClick = {
                    extracted = null
                    elementTree = null
                    showTrace = false
                    showDownloads = false
                }) { Text("关闭") }
                TextButton(onClick = {
                    val current = state.currentUrl
                    if (current == null || BrowserUrlPolicy.normalize(current) == null) {
                        scope.launch { snackbar.showSnackbar("当前不是可清理的网页") }
                        return@TextButton
                    }
                    val cookies = BrowserProfileManager.cookieManagerFor(active.profileName)
                    val rawCookies = cookies.getCookie(current).orEmpty()
                    val names = BrowserSessionPolicy.cookieNames(rawCookies)
                    val snapshot = BrowserSessionPolicy.snapshot(current, rawCookies, System.currentTimeMillis())
                    if (snapshot != null) {
                        lastSessionSnapshot = snapshot
                        grantPrefs.edit()
                            .putString("last_clear_url", snapshot.url)
                            .putString("last_clear_cookies", snapshot.cookieHeader)
                            .putLong("last_clear_at", snapshot.clearedAt)
                            .apply()
                    }
                    BrowserSessionPolicy.clearCookieHeaders(current, rawCookies).forEach { header ->
                        cookies.setCookie(current, header)
                    }
                    BrowserUrlPolicy.originOf(current)?.let { origin ->
                        runCatching { BrowserProfileManager.webStorageFor(active.profileName).deleteOrigin(origin) }
                    }
                    cookies.flush()
                    scope.launch {
                        snackbar.showSnackbar(
                            if (names.isEmpty()) "本站没有可清理的 Cookie"
                            else "已清理本站 ${names.size} 个 Cookie，可在「恢复上次清理」中找回",
                        )
                    }
                }) { Text("清本站数据") }
                lastSessionSnapshot?.let { snapshot ->
                    TextButton(onClick = {
                        val cookies = BrowserProfileManager.cookieManagerFor(active.profileName)
                        BrowserSessionPolicy.restoreCookieHeaders(snapshot).forEach { header ->
                            cookies.setCookie(snapshot.url, header)
                        }
                        cookies.flush()
                        lastSessionSnapshot = null
                        grantPrefs.edit().remove("last_clear_url").remove("last_clear_cookies").remove("last_clear_at").apply()
                        scope.launch {
                            snackbar.showSnackbar("已恢复 ${snapshot.cookieCount} 个 Cookie，页面脚本数据需重新生成")
                        }
                    }) { Text("恢复上次清理") }
                }
                TextButton(onClick = {
                    grantDraft = BrowserSiteGrants.serialize(siteGrants)
                    showGrantDialog = true
                }) { Text(stringResource(R.string.browser_site_grant_button)) }
                TextButton(onClick = {
                    showTrace = !showTrace
                    showDownloads = false
                }) { Text("轨迹 ${if (traceEntries.isEmpty()) restoredEntries.size else traceEntries.size}") }
                TextButton(onClick = {
                    showDownloads = !showDownloads
                    showTrace = false
                }) {
                    Text("下载 ${downloads.count { it.status == BrowserDownloadStatus.SAVED }}")
                }
            }

            WebView(
                state = state,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )

            if (showGrantDialog) {
                AlertDialog(
                    onDismissRequest = { showGrantDialog = false },
                    title = { Text(stringResource(R.string.browser_site_grant_title)) },
                    text = {
                        Column {
                            Text(
                                stringResource(R.string.browser_site_grant_hint),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Text(
                                BrowserProfileManager.isolationDescription(active.profileName),
                                modifier = Modifier.padding(top = RmSpace.Xs.value),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedTextField(
                                value = grantDraft,
                                onValueChange = { grantDraft = it },
                                modifier = Modifier.fillMaxWidth(),
                                minLines = 3,
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            siteGrants = BrowserSiteGrants.parse(grantDraft)
                            grantPrefs.edit().putString("hosts", BrowserSiteGrants.serialize(siteGrants)).apply()
                            showGrantDialog = false
                        }) { Text(stringResource(R.string.confirm)) }
                    },
                    dismissButton = {
                        TextButton(onClick = { showGrantDialog = false }) {
                            Text(stringResource(R.string.cancel))
                        }
                    },
                )
            }

            if (showTrace) {
                BrowserTracePanel(
                    mode = controlMode,
                    statusLine = control.statusLine(),
                    entries = if (traceEntries.isEmpty()) restoredEntries else traceEntries,
                    counts = traceCounts,
                    restoredRun = restoredRun,
                    isRestored = traceEntries.isEmpty(),
                    onStop = {
                        if (runtime.stop()) {
                            if (control.runId.isNotBlank()) {
                                runReporter.stop(control.runId, runtime.stepCount)
                            }
                        }
                        controlMode = control.mode
                        scope.launch { snackbar.showSnackbar(control.statusLine()) }
                    },
                    onTakeOver = {
                        runtime.takeOver()
                        controlMode = control.mode
                        scope.launch { snackbar.showSnackbar(control.statusLine()) }
                    },
                    onRelease = {
                        runtime.release()
                        controlMode = control.mode
                        scope.launch { snackbar.showSnackbar(control.statusLine()) }
                    },
                    onRestart = {
                        // 停止之后只能由用户显式重新开始，自动化自己不会恢复。
                        runtime.startRun(source = "用户重新开始")
                        controlMode = control.mode
                        scope.launch { snackbar.showSnackbar(control.statusLine()) }
                    },
                    onShare = { shareTrace() },
                    onClear = {
                        trace.clear()
                        restoredEntries = emptyList()
                        traceEntries = trace.snapshot()
                        traceCounts = trace.outcomeCounts()
                    },
                    onClose = { showTrace = false },
                )
            }

            if (showDownloads) {
                BrowserDownloadPanel(
                    records = downloads,
                    runningName = runningName,
                    runningBytes = runningBytes,
                    onOpen = { record -> openSaved(record) },
                    onExport = { record ->
                        exportTarget = record
                        exportLauncher.launch(record.fileName)
                    },
                    onDelete = { record -> deleteSaved(record) },
                    onCancel = { downloadJob?.cancel() },
                    onClose = { showDownloads = false },
                )
            }

            extracted?.let { page ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RmTheme.shapes.rounded(RmTheme.shapes.container),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = RmSpace.Sm.value)
                        .heightIn(max = RmSpace.Huge.value * 5),
                ) {
                    Column(
                        modifier = Modifier
                            .padding(RmSpace.Sm.value)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        Text(page.title, style = MaterialTheme.typography.titleSmall)
                        Text(page.url, style = MaterialTheme.typography.labelSmall)
                        if (page.instructionLikeText) {
                            Text(
                                "检测到疑似网页指令，已作为不可信正文标记，不会执行。",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                        Text(page.text, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            elementTree?.let { tree ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RmTheme.shapes.rounded(RmTheme.shapes.container),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = RmSpace.Sm.value)
                        .heightIn(max = RmSpace.Huge.value * 5),
                ) {
                    Column(
                        modifier = Modifier
                            .padding(RmSpace.Sm.value)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        Text("页面元素（${tree.elements.size}）", style = MaterialTheme.typography.titleSmall)
                        actionStatus?.let { status ->
                            Text(
                                status,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        tree.elements.take(20).forEach { element ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "${element.role} · ${element.label}",
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(vertical = RmSpace.Hairline.value),
                                )
                                TextButton(onClick = {
                                    runElementAction(
                                        element,
                                        BrowserActionKind.CLICK,
                                        BrowserAutomationScripts.clickElementScript(element.id),
                                    )
                                }) { Text("点击") }
                                if (element.editable) {
                                    TextButton(onClick = {
                                        typingElement = element
                                        typingText = ""
                                    }) { Text("输入") }
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(RmSpace.Sm.value),
                horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
            ) {
                tabs.forEach { tab ->
                    val selected = tab.id == activeId
                    Surface(
                        onClick = {
                            activeId = tab.id
                            urlText = tab.url
                            editing = false
                        },
                        shape = RmTheme.shapes.rounded(RmTheme.shapes.container),
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(start = RmSpace.Md.value, end = RmSpace.Xs.value, top = RmSpace.Xs.value, bottom = RmSpace.Xs.value),
                        ) {
                            Text(
                                tab.title.take(18),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                            )
                            if (tabs.size > 1) {
                                IconButton(onClick = { closeTab(tab) }, modifier = Modifier.padding(start = RmSpace.Hairline.value)) {
                                    Icon(HugeIcons.Cancel01, contentDescription = "关闭标签")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    typingElement?.let { element ->
        AlertDialog(
            onDismissRequest = { typingElement = null },
            title = { Text("输入到 ${element.label.ifBlank { element.role }}") },
            text = {
                OutlinedTextField(
                    value = typingText,
                    onValueChange = { typingText = it.take(4096) },
                    label = { Text("内容") },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val target = element
                    val text = typingText
                    typingElement = null
                    // 输入内容不进轨迹：runtime 只记长度。
                    runAction(
                        kind = BrowserActionKind.TYPE,
                        target = target.label.ifBlank { target.role },
                        script = BrowserAutomationScripts.typeIntoElementScript(target.id, text),
                        sensitiveText = text,
                    )
                }) { Text("写入") }
            },
            dismissButton = {
                TextButton(onClick = { typingElement = null }) { Text("取消") }
            },
        )
    }

    uploadDialog?.let { pending ->
        BrowserUploadConsentDialog(
            host = pending.host,
            accept = pending.accept,
            multiple = pending.multiple,
            onGrant = {
                uploadDialog = null
                uploadPending = pending
                val mimes = BrowserFilePolicy.pickerMimeTypes(pending.accept) { extension ->
                    MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
                }
                uploadPicker.launch(mimes)
            },
            onDeny = {
                uploadDialog = null
                uploadPending = null
                uploadCallback?.onReceiveValue(null)
                uploadCallback = null
                logEvent(BrowserActionKind.UPLOAD, "用户拒绝授权", BrowserActionOutcome.CANCELLED, pending.host)
            },
        )
    }

    downloadPrompt?.let { pending ->
        BrowserDownloadConsentDialog(
            fileName = pending.decision.fileName,
            host = pending.host,
            sizeText = if (pending.contentLength > 0) formatByteSize(pending.contentLength) else "未知",
            note = pending.decision.note,
            onConfirm = {
                downloadPrompt = null
                startDownload(pending)
            },
            onDismiss = {
                downloadPrompt = null
                logEvent(BrowserActionKind.DOWNLOAD, pending.decision.fileName, BrowserActionOutcome.CANCELLED, "用户取消")
            },
        )
    }
}

/** 与主 Agent 约定的目录：轨迹与自动化中心历史都放 filesDir 下，不进数据库、不动 v47 schema。 */
private const val BROWSER_TRACE_DIR = "browser_traces"
private const val AUTOMATION_HISTORY_DIR = "automation-runs"