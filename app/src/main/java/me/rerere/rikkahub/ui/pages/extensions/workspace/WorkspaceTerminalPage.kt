package me.rerere.rikkahub.ui.pages.extensions.workspace

import android.graphics.Typeface
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.termux.terminal.TerminalSession
import com.termux.view.TerminalView
import kotlinx.coroutines.flow.flowOf
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.theme.ColorMode
import me.rerere.rikkahub.ui.theme.RikkahubTheme
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.ui.theme.RmTheme
import me.rerere.rikkahub.ui.theme.RmGlyphSize

import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import org.koin.core.parameter.parametersOf

@Composable
fun WorkspaceTerminalPage(id: String) {
    val vm: WorkspaceDetailVM = koinViewModel(parameters = { parametersOf(id) })
    val state by vm.state.collectAsStateWithLifecycle()
    val sessionManager: WorkspaceTerminalSessionManager = koinInject()
    val workspace = state.workspace
    val root = workspace?.root
    val terminalStateFlow = remember(root, sessionManager) {
        root?.let(sessionManager::observeWorkspace) ?: flowOf(WorkspaceTerminalTabsState())
    }
    val terminalState by terminalStateFlow.collectAsStateWithLifecycle(
        initialValue = WorkspaceTerminalTabsState(),
    )
    var pendingCloseTabId by remember(root) { mutableStateOf<Long?>(null) }
    var showGitDialog by remember(root) { mutableStateOf(false) }
    var gitMessage by remember(root) { mutableStateOf("") }
    var showGitPushConfirm by remember(root) { mutableStateOf(false) }
    // RM3-046：结构化状态面板。state 为 null 表示没查过；查询中把命令写进终端后等一拍再读缓冲区。
    var gitStatus by remember(root) { mutableStateOf<GitStatusParser.Status?>(null) }
    var gitStatusPending by remember(root) { mutableStateOf(false) }
    var showGitStatusPanel by remember(root) { mutableStateOf(false) }
    var stagingPath by remember(root) { mutableStateOf<String?>(null) }
    var gitDiffPath by remember(root) { mutableStateOf<String?>(null) }
    var gitDiffLines by remember(root) { mutableStateOf<List<GitDiffParser.Line>?>(null) }
    var gitDiffPending by remember(root) { mutableStateOf(false) }
    val gitStatusScope = rememberCoroutineScope()
    val gitRoot = workspace?.let { w -> if (w.isSsh()) w.sshSettings()?.remoteDir else w.root }
    val gitSession = terminalState.tabs.firstOrNull { it.id == terminalState.selectedTabId }?.session
    fun sendGit(action: RemoteGitAction, message: String = "", allowPush: Boolean = false): Boolean {
        val authorized = gitRoot ?: return false
        val command = RemoteGitWorkflow.build(authorized, authorized, action, message, allowPush) ?: return false
        val session = gitSession ?: return false
        session.writeText("\n" + command.script + "\n")
        return true
    }

    /**
     * 读终端真实输出而不是另外起一个进程：SSH 会话只有这条 shell，
     * 本地 rootfs 也只有终端里的 proot 环境能跑 git。
     *
     * 用一次性的哨兵行把本次输出和用户之前的历史切开；终端渲染是异步的，
     * 等 [GIT_STATUS_SETTLE_MS] 再读缓冲区，读不到就保持 pending=false 并给出空状态（面板显示「读取失败」）。
     */
    fun loadStructuredGitStatus() {
        val authorized = gitRoot ?: return
        val session = gitSession ?: return
        if (gitStatusPending) return
        val sentinel = "RM_GIT_STATUS_" + System.nanoTime()
        gitStatusPending = true
        gitStatus = null
        session.writeText("\n" + GIT_STATUS_ECHO + sentinel + "\n" + GitStatusParser.statusScript(authorized) + "\n")
        gitStatusScope.launch {
            delay(GIT_STATUS_SETTLE_MS)
            val transcript = session.emulator?.screen?.transcriptText.orEmpty()
            gitStatus = GitStatusParser.parse(GitStatusParser.extractAfter(transcript, sentinel))
            gitStatusPending = false
        }
    }

    fun stageAndRefresh(path: String) {
        if (stagingPath != null) return
        val authorized = gitRoot ?: return
        val command = RemoteGitWorkflow.stageFile(authorized, authorized, path) ?: return
        val session = gitSession ?: return
        stagingPath = path
        session.writeText("\n" + command.script + "\n")
        gitStatusScope.launch {
            delay(GIT_STATUS_SETTLE_MS)
            stagingPath = null
            loadStructuredGitStatus()
        }
    }

    fun loadFileDiff(path: String) {
        if (gitDiffPending) return
        val authorized = gitRoot ?: return
        val command = RemoteGitWorkflow.diffFile(authorized, authorized, path) ?: return
        val session = gitSession ?: return
        val sentinel = "RM_GIT_DIFF_" + System.nanoTime()
        gitDiffPending = true
        gitDiffPath = path
        gitDiffLines = null
        session.writeText("\n" + GIT_STATUS_ECHO + sentinel + "\n" + command.script + "\n")
        gitStatusScope.launch {
            delay(GIT_STATUS_SETTLE_MS)
            val transcript = session.emulator?.screen?.transcriptText.orEmpty()
            gitDiffLines = GitDiffParser.parse(GitStatusParser.extractAfter(transcript, sentinel))
            gitDiffPending = false
        }
    }

    val shellCompatibilityMode = workspace?.shellCompatibilityMode ?: false
    LaunchedEffect(root, shellCompatibilityMode) {
        workspace?.let(sessionManager::ensureSession)
    }

    RikkahubTheme(colorMode = ColorMode.DARK) {
        Scaffold { innerPadding ->
            WorkspaceTerminalContent(
                root = root,
                state = terminalState,
                contentPadding = innerPadding,
                onCreateTab = { workspace?.let(sessionManager::createTab) },
                onSelectTab = { tabId ->
                    root?.let { sessionManager.selectTab(it, tabId) }
                },
                onCloseTab = { tabId ->
                    pendingCloseTabId = tabId
                },
                onOpenGit = { showGitDialog = true },
                gitEnabled = gitRoot != null && terminalState.selectedTabId != null,
            )
        }

        if (showGitDialog) {
            AlertDialog(
                onDismissRequest = { showGitDialog = false },
                title = { Text(stringResource(R.string.workspace_git_title)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                        TextButton(onClick = {
                            if (sendGit(RemoteGitAction.STATUS)) showGitDialog = false
                        }) { Text(stringResource(R.string.workspace_git_status)) }
                        TextButton(onClick = {
                            if (sendGit(RemoteGitAction.DIFF)) showGitDialog = false
                        }) { Text(stringResource(R.string.workspace_git_diff)) }
                        TextButton(onClick = {
                            if (sendGit(RemoteGitAction.RECOVER)) showGitDialog = false
                        }) { Text(stringResource(R.string.workspace_git_recover)) }
                        TextButton(
                            onClick = {
                                loadStructuredGitStatus()
                                showGitStatusPanel = true
                                showGitDialog = false
                            },
                            enabled = !gitStatusPending,
                        ) { Text(stringResource(R.string.workspace_git_status_panel)) }
                        OutlinedTextField(
                            value = gitMessage,
                            onValueChange = { gitMessage = it },
                            label = { Text(stringResource(R.string.workspace_git_commit_message)) },
                            singleLine = true,
                        )
                        TextButton(onClick = {
                            if (sendGit(RemoteGitAction.COMMIT, gitMessage)) {
                                gitMessage = ""
                                showGitDialog = false
                            }
                        }) { Text(stringResource(R.string.workspace_git_commit)) }
                        TextButton(onClick = { showGitPushConfirm = true }) {
                            Text(stringResource(R.string.workspace_git_push))
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = { showGitDialog = false }) {
                        Text(stringResource(R.string.common_cancel))
                    }
                },
            )
        }

        if (showGitStatusPanel) {
            AlertDialog(
                onDismissRequest = { showGitStatusPanel = false },
                title = { Text(stringResource(R.string.workspace_git_status_panel)) },
                text = {
                    val status = gitStatus
                    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
                        when {
                            gitStatusPending -> Text(stringResource(R.string.workspace_git_status_loading))
                            status == null -> Text(stringResource(R.string.workspace_git_status_failed))
                            else -> {
                                Text(
                                    text = buildString {
                                        append(status.branch ?: "detached")
                                        status.upstream?.let { append(" → ").append(it) }
                                        if (status.ahead > 0) append(" ↑").append(status.ahead)
                                        if (status.behind > 0) append(" ↓").append(status.behind)
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                if (status.clean) {
                                    Text(
                                        text = stringResource(R.string.workspace_git_status_clean),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                } else {
                                    LazyColumn(
                                        modifier = Modifier.heightIn(max = 320.dp),
                                        verticalArrangement = Arrangement.spacedBy(RmSpace.Hairline.value),
                                    ) {
                                        items(status.entries, key = { it.path + it.x + it.y }) { entry ->
                                            Column {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Text(
                                                        text = entry.label(),
                                                        modifier = Modifier.weight(1f),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = if (entry.conflicted) {
                                                            MaterialTheme.colorScheme.error
                                                        } else {
                                                            MaterialTheme.colorScheme.primary
                                                        },
                                                    )
                                                    TextButton(
                                                        onClick = { loadFileDiff(entry.path) },
                                                        enabled = !gitDiffPending,
                                                    ) { Text("差异") }
                                                    TextButton(
                                                        onClick = { stageAndRefresh(entry.path) },
                                                        enabled = !entry.staged && stagingPath == null && !gitStatusPending,
                                                    ) {
                                                        Text(
                                                            when {
                                                                entry.staged -> "已暂存"
                                                                stagingPath == entry.path -> "暂存中"
                                                                else -> "暂存"
                                                            },
                                                        )
                                                    }
                                                }
                                                Text(
                                                    text = entry.path,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                entry.originalPath?.let { original ->
                                                    Text(
                                                        text = "← $original",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.outline,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = { showGitStatusPanel = false }) {
                        Text(stringResource(R.string.common_cancel))
                    }
                },
            )
        }

        val diffPath = gitDiffPath
        if (diffPath != null) {
            val lines = gitDiffLines
            AlertDialog(
                onDismissRequest = { gitDiffPath = null; gitDiffLines = null },
                title = { Text(diffPath, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                text = {
                    when {
                        gitDiffPending -> Text("正在读取差异…")
                        lines.isNullOrEmpty() -> Text("该文件没有可显示的差异（未跟踪文件需先暂存）")
                        else -> LazyColumn(
                            modifier = Modifier.heightIn(max = 400.dp),
                            verticalArrangement = Arrangement.spacedBy(RmSpace.Hairline.value),
                        ) {
                            items(lines) { line ->
                                val color = when (line.kind) {
                                    GitDiffParser.LineKind.ADDED -> MaterialTheme.colorScheme.primary
                                    GitDiffParser.LineKind.REMOVED -> MaterialTheme.colorScheme.error
                                    GitDiffParser.LineKind.HUNK -> MaterialTheme.colorScheme.tertiary
                                    GitDiffParser.LineKind.META, GitDiffParser.LineKind.NO_NEWLINE ->
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    GitDiffParser.LineKind.CONTEXT -> MaterialTheme.colorScheme.onSurface
                                }
                                Text(line.text, style = MaterialTheme.typography.bodySmall, color = color)
                            }
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = { gitDiffPath = null; gitDiffLines = null }) {
                        Text(stringResource(R.string.common_cancel))
                    }
                },
            )
        }

        if (showGitPushConfirm) {
            AlertDialog(
                onDismissRequest = { showGitPushConfirm = false },
                title = { Text(stringResource(R.string.workspace_git_push)) },
                text = { Text(stringResource(R.string.workspace_git_push_confirm)) },
                confirmButton = {
                    TextButton(onClick = {
                        showGitPushConfirm = false
                        if (sendGit(RemoteGitAction.PUSH, allowPush = true)) showGitDialog = false
                    }) { Text(stringResource(R.string.workspace_git_push)) }
                },
                dismissButton = {
                    TextButton(onClick = { showGitPushConfirm = false }) {
                        Text(stringResource(R.string.common_cancel))
                    }
                },
            )
        }

        val pendingCloseTab = terminalState.tabs.firstOrNull { it.id == pendingCloseTabId }
        if (pendingCloseTab != null) {
            AlertDialog(
                onDismissRequest = { pendingCloseTabId = null },
                title = {
                    Text(
                        stringResource(
                            R.string.workspace_terminal_close_confirm_title,
                            pendingCloseTab.number,
                        ),
                    )
                },
                text = {
                    Text(stringResource(R.string.workspace_terminal_close_confirm_message))
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            root?.let { sessionManager.closeTab(it, pendingCloseTab.id) }
                            pendingCloseTabId = null
                        },
                    ) {
                        Text(stringResource(R.string.workspace_terminal_close))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pendingCloseTabId = null }) {
                        Text(stringResource(R.string.common_cancel))
                    }
                },
            )
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun WorkspaceTerminalContent(
    root: String?,
    state: WorkspaceTerminalTabsState,
    contentPadding: PaddingValues,
    onCreateTab: () -> Unit,
    onSelectTab: (Long) -> Unit,
    onCloseTab: (Long) -> Unit,
    onOpenGit: () -> Unit,
    gitEnabled: Boolean,
) {
    val selectedIndex = state.tabs.indexOfFirst { it.id == state.selectedTabId }
        .takeIf { it >= 0 }
        ?: 0
    val selectedTab = state.tabs.getOrNull(selectedIndex)

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding)
            .consumeWindowInsets(contentPadding)
            // Resize to the final IME height at animation start so the toolbar moves immediately
            // and terminal rows stay stable instead of sending a SIGWINCH for every frame.
            .windowInsetsPadding(WindowInsets.imeAnimationTarget),
        color = Color.Black,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .background(MaterialTheme.colorScheme.surface),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BackButton()
                Box(modifier = Modifier.weight(1f)) {
                    if (selectedTab != null) {
                        SecondaryScrollableTabRow(
                            selectedTabIndex = selectedIndex,
                            modifier = Modifier.fillMaxWidth(),
                            edgePadding = 0.dp,
                            minTabWidth = 160.dp,
                            containerColor = MaterialTheme.colorScheme.surface,
                        ) {
                            state.tabs.forEach { tab ->
                                val tabDescription = stringResource(
                                    R.string.workspace_terminal_tab,
                                    tab.number,
                                )
                                val tabTitle = tab.title ?: tabDescription
                                val isSelected = selectedTab.id == tab.id
                                Tab(
                                    selected = isSelected,
                                    onClick = { onSelectTab(tab.id) },
                                    modifier = Modifier
                                        .height(48.dp)
                                        .widthIn(min = 160.dp, max = 240.dp)
                                        .semantics {
                                            contentDescription = tabTitle
                                        },
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 16.dp, end = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
                                    ) {
                                        Text(
                                            text = tabTitle,
                                            modifier = Modifier
                                                .weight(1f)
                                                .then(
                                                    if (isSelected) Modifier.basicMarquee(iterations = Int.MAX_VALUE)
                                                    else Modifier,
                                                ),
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = if (isSelected) TextOverflow.Clip else TextOverflow.Ellipsis,
                                            style = MaterialTheme.typography.labelMedium,
                                        )
                                        val closeDescription = stringResource(
                                            R.string.workspace_terminal_close_tab,
                                            tab.number,
                                        )
                                        IconButton(
                                            onClick = { onCloseTab(tab.id) },
                                            modifier = Modifier
                                                .size(48.dp)
                                                .semantics {
                                                    contentDescription = closeDescription
                                                },
                                        ) {
                                            // 18sp 不在排版标度上（TitleLarge 22、HeadlineSmall 24），无等值层级，保留既有视觉。
                                            Text(text = "×", fontSize = RmGlyphSize.Small.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                TextButton(
                    onClick = onOpenGit,
                    enabled = gitEnabled,
                ) { Text(stringResource(R.string.workspace_git_title)) }
                val newTabDescription = stringResource(R.string.workspace_terminal_new_tab)
                IconButton(
                    onClick = onCreateTab,
                    enabled = root != null && !state.isCreating,
                    modifier = Modifier
                        .size(48.dp)
                        .semantics { contentDescription = newTabDescription },
                ) {
                    Text(text = "+", fontSize = RmGlyphSize.Large.sp)
                }
            }
            if (selectedTab != null) {
                WorkspaceTerminalTabContent(
                    tab = selectedTab,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
            } else {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(RmSpace.Lg.value),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = when {
                            root == null || state.isCreating || state.readiness == WorkspaceTerminalReadiness.Loading -> {
                                stringResource(R.string.workspace_terminal_loading)
                            }
                            state.readiness == WorkspaceTerminalReadiness.NotInstalled -> {
                                stringResource(R.string.workspace_terminal_not_installed)
                            }
                            state.errorMessage != null -> state.errorMessage
                            else -> stringResource(R.string.workspace_terminal_no_tabs)
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                    )
                }
            }
        }
    }
}

@Composable
private fun WorkspaceTerminalTabContent(
    tab: WorkspaceTerminalTab,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val terminalTextSizePx = with(LocalDensity.current) { 12.sp.roundToPx() }
    val terminalTypeface = remember(context) {
        ResourcesCompat.getFont(context, R.font.jetbrains_mono) ?: Typeface.MONOSPACE
    }
    var controlDown by remember(tab.id) { mutableStateOf(false) }
    var altDown by remember(tab.id) { mutableStateOf(false) }
    val viewClient = remember(tab.id) {
        WorkspaceTerminalViewClient(context)
    }
    viewClient.controlDown = controlDown
    viewClient.altDown = altDown

    DisposableEffect(tab.id, viewClient) {
        onDispose {
            if (tab.client.terminalView === viewClient.terminalView) {
                tab.client.terminalView = null
            }
            viewClient.terminalView = null
        }
    }

    Column(modifier = modifier) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { viewContext ->
                    TerminalView(viewContext, null).apply {
                        isFocusable = true
                        isFocusableInTouchMode = true
                        setTextSize(terminalTextSizePx)
                        setTypeface(terminalTypeface)
                        setTerminalViewClient(viewClient)
                        attachSession(tab.session)
                        tab.client.terminalView = this
                        viewClient.terminalView = this
                        post {
                            viewClient.focusAndShowKeyboard()
                        }
                    }
                },
                update = { terminalView ->
                    terminalView.isFocusable = true
                    terminalView.isFocusableInTouchMode = true
                    terminalView.setTextSize(terminalTextSizePx)
                    terminalView.setTypeface(terminalTypeface)
                    terminalView.setTerminalViewClient(viewClient)
                    tab.client.terminalView = terminalView
                    viewClient.terminalView = terminalView
                    terminalView.attachSession(tab.session)
                    terminalView.onScreenUpdated()
                },
            )
            if (tab.finished) {
                Text(
                    text = stringResource(R.string.workspace_terminal_exited),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(RmSpace.Md.value),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                )
            }
        }
        TerminalExtraKeysBar(
            controlDown = controlDown,
            altDown = altDown,
            onControlToggle = { controlDown = !controlDown },
            onAltToggle = { altDown = !altDown },
            onSendText = { tab.session.writeText(it) },
        )
    }
}

@Composable
private fun TerminalExtraKeysBar(
    controlDown: Boolean,
    altDown: Boolean,
    onControlToggle: () -> Unit,
    onAltToggle: () -> Unit,
    onSendText: (String) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(RmSpace.Tight.value),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TerminalExtraKey("ESC") { onSendText("\u001B") }
        TerminalExtraKey("TAB") { onSendText("\t") }
        TerminalExtraKey("CTRL", selected = controlDown, onClick = onControlToggle)
        TerminalExtraKey("ALT", selected = altDown, onClick = onAltToggle)
        TerminalExtraKey("-") { onSendText("-") }
        TerminalExtraKey("/") { onSendText("/") }
        TerminalExtraKey("|") { onSendText("|") }
        TerminalExtraKey("←") { onSendText("\u001B[D") }
        TerminalExtraKey("↓") { onSendText("\u001B[B") }
        TerminalExtraKey("↑") { onSendText("\u001B[A") }
        TerminalExtraKey("→") { onSendText("\u001B[C") }
        TerminalExtraKey("HOME") { onSendText("\u001B[H") }
        TerminalExtraKey("END") { onSendText("\u001B[F") }
    }
}

@Composable
private fun TerminalExtraKey(
    label: String,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    Text(
        text = label,
        modifier = Modifier
            .background(
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                },
                shape = RoundedCornerShape(RmTheme.shapes.xs.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        style = MaterialTheme.typography.labelMedium,
        color = if (selected) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f)
        },
    )
}

private fun TerminalSession.writeText(text: String) {
    val bytes = text.toByteArray()
    write(bytes, 0, bytes.size)
}

/** Git 状态哨兵前缀与等待时长：终端渲染是异步的，读太早只会拿到上一次的输出。 */
private const val GIT_STATUS_ECHO = "echo "
private const val GIT_STATUS_SETTLE_MS = 1_200L
