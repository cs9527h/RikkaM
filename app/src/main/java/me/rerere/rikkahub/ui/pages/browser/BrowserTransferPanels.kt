package me.rerere.rikkahub.ui.pages.browser

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.ui.theme.RmTheme
import me.rerere.rikkahub.ui.theme.rounded
import me.rerere.rikkahub.utils.formatByteSize
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** RM3-076：网页请求上传文件时的显式授权。默认拒绝，一次授权只对这次选择有效。 */
@Composable
fun BrowserUploadConsentDialog(
    host: String,
    accept: String,
    multiple: Boolean = false,
    onGrant: () -> Unit,
    onDeny: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDeny,
        title = { Text("网页请求上传文件") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
                Text(
                    if (host.isBlank()) "当前页面" else host,
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    if (multiple) {
                        "只会把你选中的文件交给该页面（最多 ${BrowserFilePolicy.MAX_UPLOAD_FILES} 个），每个文件单独检查，越界的会被单独拒绝。"
                    } else {
                        "只会把你选中的这一个文件交给该页面，选择器之外的文件不会被读取。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    if (accept.isBlank()) "页面接受：任意类型" else "页面接受：$accept",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = onGrant) { Text("选择文件") } },
        dismissButton = { TextButton(onClick = onDeny) { Text("拒绝") } },
    )
}

/** 下载前的确认：文件名、来源站点、体积都要先摆给用户看。 */
@Composable
fun BrowserDownloadConsentDialog(
    fileName: String,
    host: String,
    sizeText: String,
    note: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("保存下载文件") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
                Text(fileName, style = MaterialTheme.typography.titleSmall)
                Text("来源：${host.ifBlank { "未知站点" }}", style = MaterialTheme.typography.bodySmall)
                Text("大小：$sizeText", style = MaterialTheme.typography.bodySmall)
                if (note.isNotBlank()) {
                    Text(
                        note,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Text(
                    "文件保存在应用内的浏览器下载目录，可随时打开、导出或删除。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/** RM3-077：实时执行轨迹与停止/接管/交还。 */
@Composable
fun BrowserTracePanel(
    mode: BrowserControlMode,
    statusLine: String,
    entries: List<BrowserTraceEntry>,
    counts: Map<String, Int>,
    restoredRun: String = "",
    isRestored: Boolean = false,
    onStop: () -> Unit,
    onTakeOver: () -> Unit,
    onRelease: () -> Unit,
    onRestart: () -> Unit,
    onShare: () -> Unit,
    onClear: () -> Unit,
    onClose: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RmTheme.shapes.rounded(RmTheme.shapes.container),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = RmSpace.Sm.value)
            .heightIn(max = RmSpace.Huge.value * 6),
    ) {
        Column(
            modifier = Modifier
                .padding(RmSpace.Sm.value)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Hairline.value),
        ) {
            Text("执行轨迹 · ${mode.label}", style = MaterialTheme.typography.titleSmall)
            Text(statusLine, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            Text(
                "共 ${entries.size} 条 · 成功 ${counts[BrowserActionOutcome.OK.code] ?: 0} · " +
                    "失败 ${counts[BrowserActionOutcome.FAILED.code] ?: 0} · " +
                    "拦截 ${counts[BrowserActionOutcome.BLOCKED.code] ?: 0} · " +
                    "丢弃 ${counts[BrowserActionOutcome.CANCELLED.code] ?: 0}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (isRestored && restoredRun.isNotBlank()) {
                Text(
                    "以下是上次运行（$restoredRun）的脱敏轨迹，最多保留 5 次、单文件 2 MB。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
                TextButton(onClick = onStop) { Text("停止") }
                TextButton(onClick = onTakeOver) { Text("接管") }
                TextButton(onClick = onRelease) { Text("交还") }
                // 停止之后只能由用户显式重新开始，自动化不会自己恢复。
                TextButton(onClick = onRestart) { Text("重新开始") }
                TextButton(onClick = onShare) { Text("分享轨迹") }
                TextButton(onClick = onClear) { Text("清空") }
                TextButton(onClick = onClose) { Text("关闭") }
            }
            if (entries.isEmpty()) {
                Text(
                    "还没有操作记录。点击/输入/滚动/上传/下载都会逐步记在这里。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            entries.takeLast(30).forEach { entry ->
                BrowserTraceRow(entry)
            }
        }
    }
}

@Composable
private fun BrowserTraceRow(entry: BrowserTraceEntry) {
    val time = traceTime(entry.atMillis)
    val kind = BrowserActionKind.entries.firstOrNull { it.code == entry.kind }?.label ?: entry.kind
    val outcome = BrowserActionOutcome.entries.firstOrNull { it.code == entry.outcome }
    val color = when (outcome) {
        BrowserActionOutcome.OK -> MaterialTheme.colorScheme.primary
        BrowserActionOutcome.FAILED, BrowserActionOutcome.BLOCKED -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
    ) {
        Text(
            "$time ${entry.seq}.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            "$kind ${entry.target}".trim(),
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            modifier = Modifier.weight(1f),
        )
        Text(
            outcome?.label ?: entry.outcome,
            style = MaterialTheme.typography.labelSmall,
            color = color,
        )
    }
    if (entry.detail.isNotBlank()) {
        Text(
            entry.detail,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** RM3-076：下载成果列表（打开/导出/删除），运行中的任务显示进度。 */
@Composable
fun BrowserDownloadPanel(
    records: List<BrowserDownloadRecord>,
    runningName: String,
    runningBytes: Long,
    onOpen: (BrowserDownloadRecord) -> Unit,
    onExport: (BrowserDownloadRecord) -> Unit,
    onDelete: (BrowserDownloadRecord) -> Unit,
    onCancel: () -> Unit = {},
    onClose: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RmTheme.shapes.rounded(RmTheme.shapes.container),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = RmSpace.Sm.value)
            .heightIn(max = RmSpace.Huge.value * 6),
    ) {
        Column(
            modifier = Modifier
                .padding(RmSpace.Sm.value)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Hairline.value),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "浏览器下载（${records.size}）",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onClose) { Text("关闭") }
            }
            if (runningName.isNotBlank()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "正在下载 $runningName · ${formatByteSize(runningBytes)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                    // 取消后 repository 会删掉 .part，不会留下半份文件。
                    TextButton(onClick = onCancel) { Text("取消") }
                }
            }
            if (records.isEmpty()) {
                Text(
                    "还没有下载成果。网页触发的下载确认后会落到这里。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            records.takeLast(20).reversed().forEach { record ->
                BrowserDownloadRow(record, onOpen, onExport, onDelete)
            }
        }
    }
}

@Composable
private fun BrowserDownloadRow(
    record: BrowserDownloadRecord,
    onOpen: (BrowserDownloadRecord) -> Unit,
    onExport: (BrowserDownloadRecord) -> Unit,
    onDelete: (BrowserDownloadRecord) -> Unit,
) {
    val status = when (record.status) {
        BrowserDownloadStatus.SAVED -> "已保存"
        BrowserDownloadStatus.RUNNING -> "下载中"
        BrowserDownloadStatus.FAILED -> "失败"
        else -> "已取消"
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(record.fileName, style = MaterialTheme.typography.bodySmall, maxLines = 2)
            Text(
                listOf(status, formatByteSize(record.sizeBytes), record.host)
                    .filter { it.isNotBlank() }
                    .joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = if (record.status == BrowserDownloadStatus.FAILED) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            if (record.note.isNotBlank()) {
                Text(
                    record.note,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (record.status == BrowserDownloadStatus.SAVED) {
            TextButton(onClick = { onOpen(record) }) { Text("打开") }
            TextButton(onClick = { onExport(record) }) { Text("导出") }
        }
        TextButton(onClick = { onDelete(record) }) { Text("删除") }
    }
}

private fun traceTime(atMillis: Long): String =
    SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(atMillis))