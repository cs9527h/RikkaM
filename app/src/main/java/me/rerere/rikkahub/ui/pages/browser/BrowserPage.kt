package me.rerere.rikkahub.ui.pages.browser

import android.net.Uri
import android.webkit.MimeTypeMap
import android.webkit.ValueCallback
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
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.ArrowLeft01
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.Earth
import me.rerere.hugeicons.stroke.Refresh01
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.uuid.Uuid

private data class BrowserTab(
    val id: String = Uuid.random().toString(),
    val url: String = "about:blank",
    val title: String = "新标签页",
)

/** 网页正在等待用户授权的一次上传；授权只对这一次选择有效。 */
private data class PendingUpload(
    val pageUrl: String,
    val host: String,
    val accept: String,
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
 * RM3-077：每个动作都写进 [BrowserExecutionTrace]，用户可随时停止或接管，接管后旧结果作废。
 */
@Composable
fun BrowserPage() {
    val context = LocalContext.current
    val initial = remember { BrowserTab() }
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
    var exportTarget by remember { mutableStateOf<BrowserDownloadRecord?>(null) }
    var uploadDialog by remember { mutableStateOf<PendingUpload?>(null) }
    var uploadPending by remember { mutableStateOf<PendingUpload?>(null) }
    var uploadCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    var downloadPrompt by remember { mutableStateOf<PendingDownload?>(null) }

    // RM3-077 轨迹与接管
    val trace = remember { BrowserExecutionTrace() }
    val control = remember { BrowserTakeoverController() }
    var traceEntries by remember { mutableStateOf<List<BrowserTraceEntry>>(emptyList()) }
    var traceCounts by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var controlMode by remember { mutableStateOf(BrowserControlMode.IDLE) }
    var showTrace by remember { mutableStateOf(false) }
    var showDownloads by remember { mutableStateOf(false) }

    val active = tabs.firstOrNull { it.id == activeId } ?: tabs.first()
    val state = states.getOrPut(active.id) {
        WebViewState(
            initialContent = WebContent.Url(active.url),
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

    fun logAction(
        kind: BrowserActionKind,
        target: String,
        outcome: BrowserActionOutcome = BrowserActionOutcome.OK,
        detail: String = "",
    ) {
        trace.record(
            kind = kind,
            target = target,
            outcome = outcome,
            detail = detail,
            pageId = elementTree?.pageId.orEmpty(),
            host = BrowserUrlPolicy.hostOf(state.currentUrl.orEmpty()),
        )
        traceEntries = trace.snapshot()
        traceCounts = trace.outcomeCounts()
    }

    /**
     * 自动化步骤的统一入口：空闲/已停止时开一轮新的执行，接管中则直接拒绝，
     * 并把控制权纪元一起返回，供异步结果回来时复核。
     */
    fun automationGuard(): BrowserActionGuard {
        if (control.mode == BrowserControlMode.IDLE || control.mode == BrowserControlMode.STOPPED) {
            control.startRun()
        }
        controlMode = control.mode
        return control.guardAutomationStep()
    }

    // 网页上传：先要授权再开选择器；授权与否都要恰好回调一次 onReceiveValue
    state.fileChooserHandler = { params, callback ->
        if (uploadCallback != null) {
            // 同一时刻只处理一个上传请求：并发请求直接失败，避免前一个回调永久悬着
            callback.onReceiveValue(null)
            logAction(BrowserActionKind.UPLOAD, "并发上传请求", BrowserActionOutcome.BLOCKED, "UPLOAD_BUSY")
            true
        } else {
            val pageUrl = state.currentUrl.orEmpty()
            val accept = params.acceptTypes?.joinToString(",").orEmpty()
            uploadCallback = callback
            uploadDialog = PendingUpload(pageUrl = pageUrl, host = BrowserUrlPolicy.hostOf(pageUrl), accept = accept)
            logAction(
                BrowserActionKind.UPLOAD,
                "请求选择文件",
                BrowserActionOutcome.OK,
                if (accept.isBlank()) "accept=任意" else accept,
            )
            true
        }
    }

    // 网页下载：先做协议/类型/体积校验，通过后再让用户确认落盘
    state.downloadHandler = { request ->
        val host = BrowserUrlPolicy.hostOf(request.url)
        val hint = BrowserFilePolicy.fileNameFromDisposition(request.contentDisposition)
        when (val decision = BrowserFilePolicy.decideDownload(request.url, hint, request.mimeType, request.contentLength)) {
            is BrowserFileDecision.Deny -> {
                logAction(BrowserActionKind.DOWNLOAD, hint ?: request.url, BrowserActionOutcome.BLOCKED, decision.reason.code)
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
                logAction(BrowserActionKind.DOWNLOAD, decision.fileName, BrowserActionOutcome.OK, "等待用户确认")
            }
        }
    }

    LaunchedEffect(Unit) {
        downloads = withContext(Dispatchers.IO) { repository.loadLedger().entries() }
    }

    val uploadPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val callback = uploadCallback
        uploadCallback = null
        val pending = uploadPending
        uploadPending = null
        if (callback == null) return@rememberLauncherForActivityResult
        if (uri == null || pending == null) {
            callback.onReceiveValue(null)
            logAction(BrowserActionKind.UPLOAD, "用户取消选择", BrowserActionOutcome.CANCELLED)
            return@rememberLauncherForActivityResult
        }
        val picked = queryPickedFile(context, uri)
        when (
            val decision = BrowserFilePolicy.decideUpload(
                pageUrl = pending.pageUrl,
                fileName = picked.name,
                mimeType = picked.mimeType,
                sizeBytes = picked.sizeBytes,
                accept = pending.accept,
            )
        ) {
            is BrowserFileDecision.Deny -> {
                callback.onReceiveValue(null)
                logAction(BrowserActionKind.UPLOAD, picked.name, BrowserActionOutcome.BLOCKED, decision.reason.code)
                scope.launch { snackbar.showSnackbar("未上传：${decision.reason.message}") }
            }

            is BrowserFileDecision.Allow -> {
                callback.onReceiveValue(arrayOf(uri))
                logAction(
                    BrowserActionKind.UPLOAD,
                    decision.fileName,
                    BrowserActionOutcome.OK,
                    "${formatByteSize(picked.sizeBytes)} → ${pending.host}",
                )
                scope.launch { snackbar.showSnackbar("已把 ${decision.fileName} 交给 ${pending.host}") }
            }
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
        scope.launch {
            repository.ledger.record(record)
            withContext(Dispatchers.IO) { repository.persistLedger() }
            downloads = repository.ledger.entries()
            val outcome = repository.download(pending.url, pending.decision.fileName) { copied ->
                runningBytes = copied
            }
            when (outcome) {
                is BrowserDownloadOutcome.Saved -> {
                    repository.ledger.update(record.id, BrowserDownloadStatus.SAVED, outcome.bytes, record.note)
                    logAction(
                        BrowserActionKind.DOWNLOAD,
                        record.fileName,
                        BrowserActionOutcome.OK,
                        "${formatByteSize(outcome.bytes)} → ${record.host}",
                    )
                    snackbar.showSnackbar("已保存 ${record.fileName}（${formatByteSize(outcome.bytes)}）")
                }

                is BrowserDownloadOutcome.Failed -> {
                    repository.ledger.update(record.id, BrowserDownloadStatus.FAILED, null, outcome.message)
                    logAction(BrowserActionKind.DOWNLOAD, record.fileName, BrowserActionOutcome.FAILED, outcome.message)
                    snackbar.showSnackbar("下载失败：${outcome.message}")
                }

                BrowserDownloadOutcome.Cancelled -> {
                    repository.ledger.update(record.id, BrowserDownloadStatus.CANCELLED, null, "已取消")
                    logAction(BrowserActionKind.DOWNLOAD, record.fileName, BrowserActionOutcome.CANCELLED, "已取消")
                }
            }
            withContext(Dispatchers.IO) { repository.persistLedger() }
            downloads = repository.ledger.entries()
            runningName = ""
            runningBytes = 0L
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
        val tab = BrowserTab(url = url)
        tabs += tab
        activeId = tab.id
        urlText = url
        editing = false
    }

    fun closeTab(tab: BrowserTab) {
        val index = tabs.indexOfFirst { it.id == tab.id }
        if (index < 0) return
        states.remove(tab.id)?.webView?.destroy()
        tabs.removeAt(index)
        if (tabs.isEmpty()) {
            openTab()
        } else if (activeId == tab.id) {
            activeId = tabs[(index - 1).coerceAtLeast(0)].id
            urlText = tabs.first { it.id == activeId }.url
        }
    }

    fun go() {
        val normalized = BrowserUrlPolicy.normalize(urlText)
        if (normalized == null) {
            // 地址栏输入不是 http/https 时明确拒绝，不静默跳到本机文件或脚本。
            scope.launch { snackbar.showSnackbar("只支持 http/https 网页地址") }
            logAction(BrowserActionKind.NAVIGATE, urlText, BrowserActionOutcome.BLOCKED, "NOT_WEB_PAGE")
            return
        }
        urlText = normalized
        editing = false
        state.loadUrl(normalized)
        logAction(BrowserActionKind.NAVIGATE, normalized)
    }

    fun evaluate(script: String, onResult: (String?) -> Unit) {
        val webView = state.webView
        if (webView == null) {
            scope.launch { snackbar.showSnackbar("网页还在加载") }
            return
        }
        webView.evaluateJavascript(script) { raw -> onResult(raw) }
    }

    /**
     * 页面导航后元素 id 会失效：先用 pageId 挡一层，再让脚本自己返回 STALE_ELEMENT。
     * 这里同时是自动执行的门禁点：被接管/停止后不再往页面里发动作，
     * 已经发出的动作在结果回来时按纪元丢弃。
     */
    fun runElementAction(element: BrowserElement, kind: BrowserActionKind, script: String) {
        val tree = elementTree
        val blocked = tree?.let { BrowserAutomationPolicy.actionBlockReason(element.id, it.pageId) }
        if (blocked != null) {
            actionStatus = if (blocked == "STALE_ELEMENT") "页面已变化，元素已过期，请重新扫描" else "元素 id 不合法，已拒绝执行"
            logAction(kind, element.label, BrowserActionOutcome.BLOCKED, blocked)
            return
        }
        val guard = automationGuard()
        if (!guard.allowed) {
            val message = control.blockMessage(guard.reason)
            actionStatus = message
            logAction(kind, element.label, BrowserActionOutcome.BLOCKED, guard.reason)
            scope.launch { snackbar.showSnackbar(message) }
            return
        }
        evaluate(script) { raw ->
            if (!control.isCurrent(guard.epoch)) {
                actionStatus = "已被接管，这次执行结果已丢弃"
                logAction(kind, element.label, BrowserActionOutcome.CANCELLED, "STALE_EPOCH")
                return@evaluate
            }
            val result = BrowserAutomationResults.parse(raw.orEmpty())
            actionStatus = when {
                result.ok -> "已执行：${element.role} ${element.label}".trim()
                result.error == "STALE_ELEMENT" -> "元素已过期，请重新扫描元素"
                result.error == "NOT_EDITABLE" -> "该元素不可输入"
                result.error == "EMPTY_TEXT" -> "输入内容为空"
                result.error == "TEXT_TOO_LONG" -> "输入内容超过 4096 字"
                else -> "执行失败：${result.error}"
            }
            logAction(
                kind,
                element.label.ifBlank { element.role },
                if (result.ok) BrowserActionOutcome.OK else BrowserActionOutcome.FAILED,
                result.error,
            )
        }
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
        androidx.compose.foundation.layout.Column(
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
                    evaluate(BrowserAutomationScripts.EXTRACT_DOCUMENT) { raw ->
                        extracted = BrowserExtraction.parseDocument(raw ?: "")
                        elementTree = null
                        logAction(BrowserActionKind.EXTRACT, "提取正文")
                    }
                }) { Text("提取正文") }
                TextButton(onClick = {
                    evaluate(BrowserAutomationScripts.SCAN_ELEMENTS) { raw ->
                        elementTree = BrowserExtraction.parseElements(raw ?: "")
                        extracted = null
                        actionStatus = null
                        logAction(BrowserActionKind.SCAN, "扫描元素", detail = "${elementTree?.elements?.size ?: 0} 个")
                    }
                }) { Text("元素") }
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
                    val cookies = android.webkit.CookieManager.getInstance()
                    val names = BrowserSessionPolicy.cookieNames(cookies.getCookie(current).orEmpty())
                    names.forEach { name ->
                        cookies.setCookie(current, "$name=; Max-Age=0; Path=/")
                    }
                    cookies.flush()
                    scope.launch {
                        snackbar.showSnackbar(
                            if (names.isEmpty()) "本站没有可清理的 Cookie" else "已清理本站 ${names.size} 个 Cookie",
                        )
                    }
                }) { Text("清本站数据") }
                TextButton(onClick = {
                    showTrace = !showTrace
                    showDownloads = false
                }) { Text("轨迹 ${traceEntries.size}") }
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

            if (showTrace) {
                BrowserTracePanel(
                    mode = controlMode,
                    statusLine = control.statusLine(),
                    entries = traceEntries,
                    counts = traceCounts,
                    onStop = {
                        if (control.stop()) {
                            logAction(BrowserActionKind.STOP, "用户停止", detail = control.mode.code)
                        }
                        controlMode = control.mode
                        scope.launch { snackbar.showSnackbar(control.statusLine()) }
                    },
                    onTakeOver = {
                        if (control.takeOver()) {
                            logAction(BrowserActionKind.TAKE_OVER, "用户接管", detail = control.mode.code)
                        }
                        controlMode = control.mode
                        scope.launch { snackbar.showSnackbar(control.statusLine()) }
                    },
                    onRelease = {
                        if (control.release()) {
                            logAction(BrowserActionKind.RELEASE, "交还自动化", detail = control.mode.code)
                        }
                        controlMode = control.mode
                        scope.launch { snackbar.showSnackbar(control.statusLine()) }
                    },
                    onClear = {
                        trace.clear()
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
                    typingElement = null
                    runElementAction(
                        target,
                        BrowserActionKind.TYPE,
                        BrowserAutomationScripts.typeIntoElementScript(target.id, typingText),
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
                logAction(BrowserActionKind.UPLOAD, "用户拒绝授权", BrowserActionOutcome.CANCELLED, pending.host)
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
                logAction(BrowserActionKind.DOWNLOAD, pending.decision.fileName, BrowserActionOutcome.CANCELLED, "用户取消")
            },
        )
    }
}