package me.rerere.rikkahub.ui.pages.extensions.workspace

import android.util.Log
import me.rerere.common.util.runCatchingCancellable
import me.rerere.common.util.formatExceptionForLog
import me.rerere.rikkahub.ui.components.runUiOperation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import me.rerere.ui.toast.ToastType
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.SelectionRewriteHandler
import me.rerere.rikkahub.data.document.SelectionAuthorization
import me.rerere.rikkahub.data.document.SelectionAuthorizationResult
import me.rerere.rikkahub.data.document.SelectionRewrite
import me.rerere.rikkahub.data.document.SelectionRewriteRecord
import me.rerere.rikkahub.data.document.SelectionRewriteResult
import me.rerere.rikkahub.data.document.SelectionUndoResult
import me.rerere.rikkahub.data.repository.ProjectArtifactRepository
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.ui.theme.JetbrainsMono
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.ui.webview.WebView
import me.rerere.ui.webview.rememberWebViewState
import me.rerere.workspace.WorkspaceStorageArea
import org.koin.compose.koinInject
import me.rerere.rikkahub.ui.theme.RmTextScale

/**
 * 工作区文本文件编辑/预览页.
 *
 * FILES 区文件可编辑并保存; LINUX (rootfs) 区文件仅只读预览 (readOnly), 避免误改系统文件.
 */
@Composable
fun WorkspaceFileEditorPage(
    id: String,
    area: WorkspaceStorageArea,
    path: String,
) {
    val repository = koinInject<WorkspaceRepository>()
    val artifactRepository = koinInject<ProjectArtifactRepository>()
    val rewriteHandler = koinInject<SelectionRewriteHandler>()
    val settings = LocalSettings.current
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()
    val editable = area == WorkspaceStorageArea.FILES
    val fileName = path.substringAfterLast('/').ifBlank { path }
    val extension = fileName.substringAfterLast('.', "").lowercase()
    val supportsPreview = extension in setOf("html", "htm", "svg")
    var showPreview by rememberSaveable(id, area, path) { mutableStateOf(supportsPreview) }

    // 不能用 rememberTextFieldState: 它会把全文存进 saved state Bundle, 大文件切后台时触发 TransactionTooLargeException (#1953).
    // 内容本就由下方 LaunchedEffect 从磁盘加载, 无需 saveable.
    val textState = remember(id, area, path) { TextFieldState() }
    var loadState by remember(id, area, path) { mutableStateOf(WorkspaceFileLoadState()) }
    val loading = loadState.loading
    val loadError = loadState.error
    var saving by remember { mutableStateOf(false) }
    var showHistory by rememberSaveable(id, area, path) { mutableStateOf(false) }
    // RM3-008 选区局部改写：只拿用户显式选中的文字请求模型，写回时由引擎校验范围并保留撤销凭据。
    var pendingRewrite by remember(id, area, path) { mutableStateOf<SelectionAuthorization?>(null) }
    var rewriteInstruction by remember(id, area, path) { mutableStateOf("") }
    var rewriting by remember(id, area, path) { mutableStateOf(false) }
    var rewriteError by remember(id, area, path) { mutableStateOf<String?>(null) }
    var rewriteRecord by remember(id, area, path) { mutableStateOf<SelectionRewriteRecord?>(null) }
    fun rejectedReason(reason: me.rerere.rikkahub.data.document.SelectionRewriteRejection): String = when (reason) {
        me.rerere.rikkahub.data.document.SelectionRewriteRejection.EMPTY_SELECTION -> "请先选中要改写的文字"
        me.rerere.rikkahub.data.document.SelectionRewriteRejection.BLANK_SELECTION -> "选中的文字全是空白，无法改写"
        me.rerere.rikkahub.data.document.SelectionRewriteRejection.SURROGATE_SPLIT -> "选区切断了表情字符，请重新选择"
        me.rerere.rikkahub.data.document.SelectionRewriteRejection.STALE_DOCUMENT -> "选中内容已经变化，请重新选择后再改写"
        me.rerere.rikkahub.data.document.SelectionRewriteRejection.BLANK_REPLACEMENT -> "模型没有返回可用的改写结果"
        me.rerere.rikkahub.data.document.SelectionRewriteRejection.STALE_REWRITE -> "选区内容已变化，无法撤销改写"
        else -> "选区无效，请重新选择"
    }

    val loadAttempt = loadState.attempt
    LaunchedEffect(id, area, path, loadAttempt) {
        runCatchingCancellable {
            repository.readTextForPreview(id, area, path)
        }.onSuccess { content ->
            ensureActive()
            if (loadState.loading && loadState.attempt == loadAttempt) {
                textState.setTextAndPlaceCursorAtEnd(content)
                loadState = loadState.finished(loadAttempt, null)
            }
        }.onFailure {
            ensureActive()
            Log.e("WorkspaceFileEditor", formatExceptionForLog("Workspace.readText", it))
            loadState = loadState.finished(loadAttempt, it.message ?: "读取文件失败")
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = fileName,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = { BackButton() },
                actions = {
                    if (supportsPreview && !loading && loadError == null) {
                        TextButton(onClick = { showPreview = !showPreview }) {
                            Text(if (showPreview) "源码" else "预览")
                        }
                    }
                    if (editable && !loading && loadError == null && !showPreview) {
                        TextButton(
                            onClick = {
                                val text = textState.text.toString()
                                val selection = textState.selection
                                val result = SelectionRewrite.authorize(
                                    documentId = path,
                                    revision = (text.hashCode().toLong() and 0xFFFF_FFFFL),
                                    text = text,
                                    start = selection.start,
                                    end = selection.end,
                                )
                                when (result) {
                                    is SelectionAuthorizationResult.Authorized -> {
                                        rewriteInstruction = ""
                                        rewriteError = null
                                        pendingRewrite = result.authorization
                                    }
                                    is SelectionAuthorizationResult.Rejected -> {
                                        toaster.show(rejectedReason(result.reason), type = ToastType.Error)
                                    }
                                }
                            },
                        ) { Text("改写") }
                        rewriteRecord?.let { record ->
                            TextButton(
                                onClick = {
                                    when (val undone = SelectionRewrite.undo(textState.text.toString(), record)) {
                                        is SelectionUndoResult.Restored -> {
                                            textState.setTextAndPlaceCursorAtEnd(undone.text)
                                            rewriteRecord = null
                                            toaster.show("已撤销改写", type = ToastType.Success)
                                        }
                                        is SelectionUndoResult.Rejected -> {
                                            rewriteRecord = null
                                            toaster.show(rejectedReason(undone.reason), type = ToastType.Error)
                                        }
                                    }
                                },
                            ) { Text("撤销改写") }
                        }
                    }
                    if (editable && !loading && loadError == null) {
                        TextButton(onClick = { showHistory = true }) { Text("历史") }
                        TextButton(
                            onClick = {
                                if (saving) return@TextButton
                                saving = true
                                scope.launch {
                                    runUiOperation("Workspace.saveText", { Log.e("WorkspaceFileEditor", it) }, { saving = false }) {
                                        repository.writeText(
                                            id = id,
                                            path = path,
                                            text = textState.text.toString(),
                                            overwrite = true,
                                        )
                                        // 版本登记失败不回滚已保存的文件，但要在日志里留下证据。
                                        runCatching { artifactRepository.recordSave(id, fileName, path) }
                                            .onFailure { Log.e("WorkspaceFileEditor", formatExceptionForLog("Workspace.recordSave", it)) }
                                    }.onSuccess {
                                        toaster.show("已保存", type = ToastType.Success)
                                    }.onFailure {
                                        toaster.show(it.message ?: "保存失败", type = ToastType.Error)
                                    }
                                    saving = false
                                }
                            },
                            enabled = !saving,
                        ) {
                            Text("Save")
                        }
                    }
                },
                colors = CustomColors.topBarColors,
            )
        },
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
        when {
            loading -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                // 与 WorkspaceDetailPage / ChatList 等页一致，页面级加载统一用 M3 的 LoadingIndicator
                LoadingIndicator()
            }

            loadError != null -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(RmSpace.Lg.value),
            ) {
                Text(text = loadError, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { loadState = loadState.retry() }) {
                    Text(stringResource(R.string.chat_page_notice_retry))
                }
            }

            showPreview -> WorkspaceWebPreview(
                content = textState.text.toString(),
                isSvg = extension == "svg",
                modifier = Modifier.fillMaxSize().padding(innerPadding),
            )

            else -> TextField(
                state = textState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .imePadding(),
                readOnly = !editable,
                lineLimits = TextFieldLineLimits.MultiLine(),
                textStyle = LocalTextStyle.current.copy(
                    fontFamily = JetbrainsMono,
                    // 13sp 不在排版标度上（BodySmall 12、BodyMedium 14），无等值层级，保留既有视觉。
                    fontSize = RmTextScale.Editor.sp,
                    lineHeight = 18.sp,
                ),
            )
        }
    }

    if (showHistory) {
        WorkspaceFileHistoryDialog(
            workspaceId = id,
            path = path,
            title = fileName,
            currentText = textState.text.toString(),
            artifactRepository = artifactRepository,
            workspaceRepository = repository,
            onRestored = { restored ->
                textState.setTextAndPlaceCursorAtEnd(restored)
                toaster.show("已回滚到所选版本", type = ToastType.Success)
            },
            onDismiss = { showHistory = false },
        )
    }

    pendingRewrite?.let { request ->
        AlertDialog(
            onDismissRequest = { if (!rewriting) pendingRewrite = null },
            title = { Text("改写选中文字") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                    Text(
                        text = "只修改选中的 ${request.selectedText.length} 个字符，选区之外的文字保持不变。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = rewriteInstruction,
                        onValueChange = { rewriteInstruction = it },
                        enabled = !rewriting,
                        label = { Text("改写要求（可选）") },
                    )
                    rewriteError?.let { error ->
                        Text(error, color = MaterialTheme.colorScheme.error)
                    }
                    if (rewriting) {
                        LoadingIndicator()
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !rewriting,
                    onClick = {
                        rewriting = true
                        rewriteError = null
                        scope.launch {
                            try {
                                val replacement = rewriteHandler.rewriteSelection(
                                    settings = settings,
                                    selectedText = request.selectedText,
                                    instruction = rewriteInstruction,
                                )
                                when (val applied = SelectionRewrite.apply(textState.text.toString(), request, replacement)) {
                                    is SelectionRewriteResult.Applied -> {
                                        textState.setTextAndPlaceCursorAtEnd(applied.text)
                                        rewriteRecord = applied.record
                                        pendingRewrite = null
                                        toaster.show("已改写选区，可撤销", type = ToastType.Success)
                                    }
                                    is SelectionRewriteResult.Rejected -> {
                                        rewriteError = rejectedReason(applied.reason)
                                    }
                                }
                            } catch (e: Exception) {
                                Log.e("WorkspaceFileEditor", formatExceptionForLog("Workspace.rewriteSelection", e))
                                rewriteError = e.message ?: "改写失败"
                            } finally {
                                rewriting = false
                            }
                        }
                    },
                ) { Text(if (rewriting) "改写中…" else "改写") }
            },
            dismissButton = {
                TextButton(enabled = !rewriting, onClick = { pendingRewrite = null }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun WorkspaceWebPreview(
    content: String,
    isSvg: Boolean,
    modifier: Modifier = Modifier,
) {
    val state = rememberWebViewState(
        data = content,
        baseUrl = "https://workspace-preview.invalid/",
        mimeType = if (isSvg) "image/svg+xml" else "text/html",
        settings = {
            allowFileAccess = false
            allowContentAccess = false
            builtInZoomControls = true
            displayZoomControls = false
            useWideViewPort = true
            loadWithOverviewMode = true
        },
    )
    WebView(state = state, modifier = modifier)
}
