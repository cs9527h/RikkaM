package me.rerere.rikkahub.ui.pages.automation

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.ai.provider.ModelType
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.automation.AutomationCondition
import me.rerere.rikkahub.data.automation.AutomationEventType
import me.rerere.rikkahub.data.automation.AutomationNetworkRequirement
import me.rerere.rikkahub.data.automation.AutomationReportConfig
import me.rerere.rikkahub.data.automation.AutomationReportPolicy
import me.rerere.rikkahub.data.automation.AutomationScheduleType
import me.rerere.rikkahub.data.automation.AutomationTask
import me.rerere.rikkahub.data.automation.AutomationTaskStatus
import me.rerere.rikkahub.data.automation.AutomationTriggerInfo
import me.rerere.rikkahub.data.automation.AutomationTriggerKind
import me.rerere.rikkahub.data.automation.AutomationTriggerSpec
import me.rerere.rikkahub.data.automation.RemoteJobBinding
import me.rerere.rikkahub.data.automation.RemoteNodeConfig
import me.rerere.rikkahub.data.automation.RemoteTaskProtocol
import me.rerere.rikkahub.data.automation.formatRunAt
import me.rerere.rikkahub.data.datastore.getCurrentAssistant
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.utils.plus
import org.koin.androidx.compose.koinViewModel
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val RUN_AT_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

@Composable
fun AutomationCenterPage() {
    val vm: AutomationCenterVM = koinViewModel()
    val tasks by vm.tasks.collectAsStateWithLifecycle()
    val triggers by vm.triggers.collectAsStateWithLifecycle()
    val remoteNodes by vm.remoteNodes.collectAsStateWithLifecycle()
    val remoteBindings by vm.remoteBindings.collectAsStateWithLifecycle()
    val settings = LocalSettings.current
    var showCreate by remember { mutableStateOf(false) }
    var showNodes by remember { mutableStateOf(false) }

    var historyTask by remember { mutableStateOf<AutomationTask?>(null) }
    historyTask?.let { target ->
        val records = remember(target.id, target.updatedAt) { vm.history(target) }
        val resource = remember(target.id, target.updatedAt) { vm.resourceSummary(target) }
        AlertDialog(
            onDismissRequest = { historyTask = null },
            title = { Text("运行历史") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                    if (resource.runs > 0) {
                        Text(
                            "近 ${resource.runs} 次：平均耗时 ${resource.averageDurationMs / 1000}s · " +
                                "平均唤醒延迟 ${resource.averageWakeDelayMs / 1000}s（最大 ${resource.maxWakeDelayMs / 1000}s）· " +
                                "耗电 ${resource.batteryDrop}% · tokens ${resource.promptTokens}+${resource.completionTokens}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (records.isEmpty()) {
                        Text("还没有运行记录。")
                    } else {
                        Column(
                            modifier = Modifier.verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
                        ) {
                            records.forEach { record ->
                                Text(
                                    buildString {
                                        append(
                                            when {
                                                record.deferred -> "延期"
                                                record.success -> "成功"
                                                else -> "失败(${record.category})"
                                            }
                                        )
                                        append(" · ")
                                        append(java.time.Instant.ofEpochMilli(record.finishedAt).atZone(target.zone()).format(HISTORY_FORMAT))
                                        append("\n")
                                        append(record.summary ?: record.error ?: "")
                                        record.note?.takeIf { it.isNotBlank() }?.let {
                                            append("\n").append(it)
                                        }
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { historyTask = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.automation_center_title)) },
                navigationIcon = { BackButton() },
                actions = {
                    TextButton(onClick = { showNodes = true }) { Text("远程节点") }
                },
                colors = CustomColors.topBarColors,
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showCreate = true },
                content = { Text(stringResource(R.string.automation_center_new)) },
            )
        },
        containerColor = CustomColors.topBarColors.containerColor,
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = padding + PaddingValues(horizontal = RmSpace.Lg.value, vertical = RmSpace.Sm.value),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
        ) {
            if (tasks.isEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.automation_center_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(RmSpace.Lg.value),
                    )
                }
            } else {
                items(tasks, key = { it.id }) { task ->
                    AutomationTaskCard(
                        task = task,
                        trigger = triggers[task.id],
                        remoteNode = remoteBindings.firstOrNull { it.taskId == task.id }?.let { binding ->
                            remoteNodes.firstOrNull { it.id == binding.nodeId }
                        },
                        remoteBinding = remoteBindings.firstOrNull { it.taskId == task.id },
                        onPause = { vm.setEnabled(task, false) },
                        onResume = { vm.setEnabled(task, true) },
                        onRunNow = { vm.runNow(task) },
                        onCancel = { vm.cancel(task) },
                        onDelete = { vm.delete(task) },
                        onShowHistory = { historyTask = task },
                    )
                }
            }
        }
    }

    if (showCreate) {
        CreateAutomationDialog(
            assistants = settings.assistants,
            remoteNodes = remoteNodes,
            initialAssistantId = settings.getCurrentAssistant().id.toString(),
            onDismiss = { showCreate = false },
            onCreate = { title, prompt, assistantId, type, runAt, interval, trigger, report, remoteNodeId, deadlineMinutes ->
                // 选中项目助手时把工作区写进来源；项目被真删后据此停用，不会拿旧上下文继续跑。
                val workspaceId = settings.assistants
                    .firstOrNull { it.id.toString() == assistantId }
                    ?.workspaceId?.toString()
                vm.create(
                    title, prompt, assistantId, type, runAt, interval,
                    source = workspaceId?.let { me.rerere.rikkahub.data.automation.projectSource(it) }
                        ?: me.rerere.rikkahub.data.automation.SOURCE_USER,
                    trigger = trigger,
                    report = report,
                    remoteNodeId = remoteNodeId,
                    remoteDeadlineMinutes = deadlineMinutes,
                )
                showCreate = false
            },
        )
    }

    if (showNodes) {
        RemoteNodesDialog(
            nodes = remoteNodes,
            onAdd = { name, url, token, onError -> vm.addRemoteNode(name, url, token, onError) },
            onRevoke = vm::revokeRemoteNode,
            onRemove = vm::removeRemoteNode,
            onDismiss = { showNodes = false },
        )
    }
}

@Composable
private fun AutomationTaskCard(
    task: AutomationTask,
    trigger: AutomationTriggerInfo?,
    remoteNode: RemoteNodeConfig?,
    remoteBinding: RemoteJobBinding?,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRunNow: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onShowHistory: () -> Unit,
) {
    CardGroup {
        item(
            headlineContent = { Text(task.title) },
            supportingContent = {
                Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Hairline.value)) {
                    Text("${statusLabel(task.status)} · ${task.scheduleType.name}")
                    remoteBinding?.let { binding ->
                        Text(
                            "远程节点：${remoteNode?.name ?: "已删除"} · ${binding.lastState}" +
                                if (binding.terminal) " · 已结束" else " · 轮询中",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (remoteNode?.revoked == true) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    trigger?.let {
                        Text("触发：${it.description}", style = MaterialTheme.typography.bodySmall)
                        it.lastGateReason?.let { reason ->
                            Text(
                                "上次检查：${reason}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (it.lastGatePassed == false) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Text("下次: ${formatRunAt(task, task.nextRunAt)}（${task.zoneId}）")
                    task.lastResult?.takeIf { it.isNotBlank() }?.let {
                        Text("结果: ${it.take(160)}", style = MaterialTheme.typography.bodySmall)
                    }
                    task.lastError?.takeIf { it.isNotBlank() }?.let {
                        Text("错误: ${it.take(160)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
        )
        item(
            headlineContent = {
                Row(horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
                    if (task.enabled) TextButton(onClick = onPause) { Text("暂停") }
                    else TextButton(onClick = onResume) { Text("启用") }
                    TextButton(onClick = onRunNow) { Text("立即运行") }
                    TextButton(onClick = onShowHistory) { Text("历史") }
                    if (task.status != AutomationTaskStatus.CANCELLED) {
                        TextButton(onClick = onCancel) { Text("取消") }
                    }
                    TextButton(onClick = onDelete) { Text("删除") }
                }
            },
        )
    }
}

@Composable
private fun CreateAutomationDialog(
    assistants: List<me.rerere.rikkahub.data.model.Assistant>,
    remoteNodes: List<RemoteNodeConfig>,
    initialAssistantId: String,
    onDismiss: () -> Unit,
    onCreate: (
        String,
        String,
        String,
        AutomationScheduleType,
        Long,
        Int?,
        AutomationTriggerSpec,
        AutomationReportConfig,
        String?,
        Int,
    ) -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var prompt by remember { mutableStateOf("") }
    var scheduleType by remember { mutableStateOf(AutomationScheduleType.ONE_TIME) }
    var runAtText by remember {
        mutableStateOf(LocalDateTime.now().plusMinutes(10).format(RUN_AT_FORMAT))
    }
    var intervalText by remember { mutableStateOf("60") }
    var triggerKind by remember { mutableStateOf(AutomationTriggerKind.TIME) }
    var batteryMinText by remember { mutableStateOf("") }
    var batteryMaxText by remember { mutableStateOf("") }
    var requireCharging by remember { mutableStateOf(false) }
    var networkRequirement by remember { mutableStateOf(AutomationNetworkRequirement.ANY) }
    var eventType by remember { mutableStateOf(AutomationEventType.CHARGING_STARTED) }
    var templateText by remember { mutableStateOf("") }
    var hostsText by remember { mutableStateOf("") }
    var requireCitations by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var assistantId by remember { mutableStateOf(initialAssistantId) }
    var remoteMode by remember { mutableStateOf(false) }
    var remoteNodeId by remember { mutableStateOf(remoteNodes.firstOrNull { !it.revoked }?.id.orEmpty()) }
    var remoteDeadlineText by remember { mutableStateOf("360") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.automation_center_new)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("标题") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    label = { Text("发给助手的提示词") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("助手: ${assistants.firstOrNull { it.id.toString() == assistantId }?.name ?: assistantId}")
                Row(horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                    assistants.take(6).forEach { assistant ->
                        FilterChip(
                            selected = assistant.id.toString() == assistantId,
                            onClick = { assistantId = assistant.id.toString() },
                            label = { Text(assistant.name.ifBlank { "默认助手" }) },
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                    FilterChip(
                        selected = triggerKind == AutomationTriggerKind.TIME,
                        onClick = { triggerKind = AutomationTriggerKind.TIME },
                        label = { Text("按时间") },
                    )
                    FilterChip(
                        selected = triggerKind == AutomationTriggerKind.CONDITION,
                        onClick = { triggerKind = AutomationTriggerKind.CONDITION },
                        label = { Text("条件") },
                    )
                    FilterChip(
                        selected = triggerKind == AutomationTriggerKind.EVENT,
                        onClick = { triggerKind = AutomationTriggerKind.EVENT },
                        label = { Text("事件") },
                    )
                }
                if (triggerKind == AutomationTriggerKind.CONDITION) {
                    Row(horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                        OutlinedTextField(
                            value = batteryMinText,
                            onValueChange = { batteryMinText = it.filter(Char::isDigit) },
                            label = { Text("电量 ≥ %") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = batteryMaxText,
                            onValueChange = { batteryMaxText = it.filter(Char::isDigit) },
                            label = { Text("电量 ≤ %") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                        FilterChip(
                            selected = requireCharging,
                            onClick = { requireCharging = !requireCharging },
                            label = { Text("充电中") },
                        )
                        FilterChip(
                            selected = networkRequirement == AutomationNetworkRequirement.CONNECTED,
                            onClick = {
                                networkRequirement = if (networkRequirement == AutomationNetworkRequirement.CONNECTED) {
                                    AutomationNetworkRequirement.ANY
                                } else AutomationNetworkRequirement.CONNECTED
                            },
                            label = { Text("已联网") },
                        )
                        FilterChip(
                            selected = networkRequirement == AutomationNetworkRequirement.UNMETERED,
                            onClick = {
                                networkRequirement = if (networkRequirement == AutomationNetworkRequirement.UNMETERED) {
                                    AutomationNetworkRequirement.ANY
                                } else AutomationNetworkRequirement.UNMETERED
                            },
                            label = { Text("不计流量") },
                        )
                    }
                }
                if (triggerKind == AutomationTriggerKind.EVENT) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
                    ) {
                        AutomationEventType.entries.forEach { event ->
                            FilterChip(
                                selected = eventType == event,
                                onClick = { eventType = event },
                                label = {
                                    Text(
                                        when (event) {
                                            AutomationEventType.CHARGING_STARTED -> "开始充电"
                                            AutomationEventType.BATTERY_LOW -> "电量低"
                                            AutomationEventType.NETWORK_AVAILABLE -> "网络恢复"
                                        }
                                    )
                                },
                            )
                        }
                    }
                    Text("事件只在应用进程存活时监听，错过的事件不会补跑。", style = MaterialTheme.typography.labelSmall)
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                        FilterChip(
                            selected = scheduleType == AutomationScheduleType.ONE_TIME,
                            onClick = { scheduleType = AutomationScheduleType.ONE_TIME },
                            label = { Text("一次") },
                        )
                        FilterChip(
                            selected = scheduleType == AutomationScheduleType.INTERVAL,
                            onClick = { scheduleType = AutomationScheduleType.INTERVAL },
                            label = { Text("周期") },
                        )
                    }
                    OutlinedTextField(
                        value = runAtText,
                        onValueChange = { runAtText = it },
                        label = {
                            Text(
                                text = if (triggerKind == AutomationTriggerKind.CONDITION) {
                                    "首次检查（yyyy-MM-dd HH:mm，本地时区）"
                                } else {
                                    "首次执行（yyyy-MM-dd HH:mm，本地时区）"
                                }
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (scheduleType == AutomationScheduleType.INTERVAL) {
                        OutlinedTextField(
                            value = intervalText,
                            onValueChange = { intervalText = it.filter(Char::isDigit) },
                            label = { Text("间隔分钟（至少 15）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                if (triggerKind == AutomationTriggerKind.TIME) {
                    Row(horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                        FilterChip(
                            selected = !remoteMode,
                            onClick = { remoteMode = false },
                            label = { Text("本机执行") },
                        )
                        FilterChip(
                            selected = remoteMode,
                            onClick = { remoteMode = true },
                            label = { Text("远程节点") },
                        )
                    }
                    if (remoteMode) {
                        if (remoteNodes.isEmpty()) {
                            Text(
                                "还没有节点。先点右上角「远程节点」添加一台常在线服务器。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        } else {
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
                            ) {
                                remoteNodes.forEach { node ->
                                    FilterChip(
                                        selected = node.id == remoteNodeId,
                                        onClick = { if (!node.revoked) remoteNodeId = node.id },
                                        label = { Text(node.name + if (node.revoked) "（已撤销）" else "") },
                                    )
                                }
                            }
                        }
                        OutlinedTextField(
                            value = remoteDeadlineText,
                            onValueChange = { remoteDeadlineText = it.filter(Char::isDigit) },
                            label = { Text("最长运行分钟（15 - 10080）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            "手机只提交和轮询；节点负责持续执行。断网、杀进程后仍按 jobId 续查，取消会通知节点终止。",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
                Text("报告（可选）", style = MaterialTheme.typography.labelMedium)
                OutlinedTextField(
                    value = templateText,
                    onValueChange = { templateText = it.take(2000) },
                    label = { Text("摘要模板") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = hostsText,
                    onValueChange = { hostsText = it.take(500) },
                    label = { Text("来源白名单（逗号分隔，留空沿用助手搜索源）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                FilterChip(
                    selected = requireCitations,
                    onClick = { requireCitations = !requireCitations },
                    label = { Text("必须给出来源链接") },
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (title.isBlank() || prompt.isBlank() || assistantId.isBlank()) {
                        error = "标题、提示词和助手不能为空"
                        return@TextButton
                    }
                    val runAt = runCatching {
                        LocalDateTime.parse(runAtText.trim(), RUN_AT_FORMAT)
                            .atZone(ZoneId.systemDefault())
                            .toInstant()
                            .toEpochMilli()
                    }.getOrNull()
                    if (runAt == null) {
                        error = "时间格式应为 yyyy-MM-dd HH:mm"
                        return@TextButton
                    }
                    val interval = intervalText.toIntOrNull()
                    if (scheduleType == AutomationScheduleType.INTERVAL && (interval == null || interval < 15)) {
                        error = "周期任务间隔至少 15 分钟"
                        return@TextButton
                    }
                    val batteryMin = batteryMinText.toIntOrNull()
                    val batteryMax = batteryMaxText.toIntOrNull()
                    if (triggerKind == AutomationTriggerKind.CONDITION && batteryMin == null &&
                        batteryMax == null && !requireCharging && networkRequirement == AutomationNetworkRequirement.ANY
                    ) {
                        error = "条件任务至少要设置一个条件"
                        return@TextButton
                    }
                    val spec = when (triggerKind) {
                        AutomationTriggerKind.TIME -> AutomationTriggerSpec(kind = AutomationTriggerKind.TIME)
                        AutomationTriggerKind.CONDITION -> AutomationTriggerSpec(
                            kind = AutomationTriggerKind.CONDITION,
                            condition = AutomationCondition(
                                batteryMin = batteryMin,
                                batteryMax = batteryMax,
                                requireCharging = requireCharging,
                                network = networkRequirement,
                            ),
                        )
                        AutomationTriggerKind.EVENT -> AutomationTriggerSpec(
                            kind = AutomationTriggerKind.EVENT,
                            event = eventType,
                        )
                    }
                    val report = AutomationReportConfig(
                        summaryTemplate = templateText.trim(),
                        allowedHosts = AutomationReportPolicy.normalizeHosts(hostsText),
                        requireCitations = requireCitations,
                    )
                    val deadline = remoteDeadlineText.toIntOrNull()
                    if (remoteMode) {
                        val node = remoteNodes.firstOrNull { it.id == remoteNodeId && !it.revoked }
                        if (node == null) {
                            error = "请选择一台未撤销的远程节点"
                            return@TextButton
                        }
                        if (deadline == null || deadline !in 15..10_080) {
                            error = "最长运行时间应为 15 - 10080 分钟"
                            return@TextButton
                        }
                    }
                    onCreate(
                        title, prompt, assistantId, scheduleType, runAt, interval, spec, report,
                        remoteNodeId.takeIf { remoteMode },
                        deadline ?: AutomationCenterVM.REMOTE_DEFAULT_DEADLINE_MINUTES,
                    )
                },
            ) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun RemoteNodesDialog(
    nodes: List<RemoteNodeConfig>,
    onAdd: (String, String, String, (String) -> Unit) -> Unit,
    onRevoke: (RemoteNodeConfig) -> Unit,
    onRemove: (RemoteNodeConfig) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("https://") }
    var token by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("远程节点") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
            ) {
                Text(
                    "节点是你自己部署的常在线服务，任务和结果都走你的服务器。令牌保存在 Android Keystore，撤销后立即删除。",
                    style = MaterialTheme.typography.bodySmall,
                )
                nodes.forEach { node ->
                    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Hairline.value)) {
                        Text("${node.name}${if (node.revoked) "（已撤销）" else ""}")
                        Text(node.baseUrl, style = MaterialTheme.typography.labelSmall)
                        Text("凭据：${node.tokenId}", style = MaterialTheme.typography.labelSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
                            if (!node.revoked) {
                                TextButton(onClick = { onRevoke(node) }) { Text("撤销凭据") }
                            }
                            TextButton(onClick = { onRemove(node) }) { Text("移除") }
                        }
                    }
                }
                Text("添加节点", style = MaterialTheme.typography.labelMedium)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(60) },
                    label = { Text("名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it.take(300) },
                    label = { Text("地址（生产必须 HTTPS）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it.take(200) },
                    label = { Text("节点令牌（至少 16 位）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    error = null
                    onAdd(name, url, token) { message -> error = RemoteTaskProtocol.redact(message) }
                },
            ) { Text("添加") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )
}

private fun statusLabel(status: AutomationTaskStatus): String = when (status) {
    AutomationTaskStatus.SCHEDULED -> "已排程"
    AutomationTaskStatus.RUNNING -> "运行中"
    AutomationTaskStatus.SUCCEEDED -> "已完成"
    AutomationTaskStatus.FAILED -> "失败"
    AutomationTaskStatus.PAUSED -> "已暂停"
    AutomationTaskStatus.CANCELLED -> "已取消"
}

private val HISTORY_FORMAT = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
