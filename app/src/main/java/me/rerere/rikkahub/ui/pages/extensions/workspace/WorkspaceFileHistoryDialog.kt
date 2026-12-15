package me.rerere.rikkahub.ui.pages.extensions.workspace

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.launch
import me.rerere.rikkahub.data.document.DiffLine
import me.rerere.rikkahub.data.document.TextDiff
import me.rerere.rikkahub.data.model.ProjectArtifact
import me.rerere.rikkahub.data.repository.ProjectArtifactRepository
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import me.rerere.rikkahub.ui.theme.RmSpace
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 工作区文本文件的版本历史与差异预览。
 *
 * 版本由 ProjectArtifactRepository 的真实快照支撑：每次保存写入工作区 `.rikkahub/artifacts/`
 * 并校验 SHA-256，不是把“当前文件复制一份”的假历史。
 */
@Composable
fun WorkspaceFileHistoryDialog(
    workspaceId: String,
    path: String,
    title: String,
    currentText: String,
    artifactRepository: ProjectArtifactRepository,
    workspaceRepository: WorkspaceRepository,
    onRestored: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var loading by remember { mutableStateOf(true) }
    var artifact by remember { mutableStateOf<ProjectArtifact?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var preview by remember { mutableStateOf<VersionPreview?>(null) }
    var restoring by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(workspaceId, path, reload) {
        loading = true
        error = null
        runCatching { artifactRepository.load(workspaceId).findBySourcePath(path) }
            .onSuccess { artifact = it; loading = false }
            .onFailure { error = it.message ?: "读取版本历史失败"; loading = false }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("版本历史") },
        text = {
            when {
                loading -> Row(
                    modifier = Modifier.fillMaxWidth().padding(RmSpace.Lg.value),
                    horizontalArrangement = Arrangement.Center,
                ) { CircularProgressIndicator() }

                error != null -> Text(error!!, color = MaterialTheme.colorScheme.error)

                else -> {
                    val versions = artifact?.versions.orEmpty().sortedByDescending { it.version }
                    if (versions.isEmpty()) {
                        Text(
                            "第一次保存后会在这里生成版本。每次保存都会留下可校验的快照，回滚不会丢失当前编辑。",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.heightIn(max = 420.dp),
                            verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
                        ) {
                            items(versions, key = { it.version }) { version ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("v${version.version} · ${formatTime(version.createdAt)}")
                                        Text(
                                            "${version.sizeBytes} 字节 · ${version.sha256.take(12)}…",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    TextButton(onClick = {
                                        preview = VersionPreview(version.version, "")
                                        error = null
                                    }) { Text("查看差异") }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
        dismissButton = {
            if (artifact != null && !loading) {
                TextButton(
                    onClick = {
                        reload++
                    },
                ) { Text("刷新") }
            }
        },
    )

    preview?.let { current ->
        if (current.text.isEmpty()) {
            LaunchedEffect(current.version, artifact?.updatedAt) {
                val found = artifact ?: return@LaunchedEffect
                runCatching { artifactRepository.readVersion(workspaceId, found.id, current.version) }
                    .onSuccess { preview = current.copy(text = it) }
                    .onFailure {
                        error = it.message ?: "读取版本失败"
                        preview = null
                    }
            }
        } else {
            VersionDiffDialog(
                version = current.version,
                currentText = currentText,
                oldText = current.text,
                restoring = restoring,
                onDismiss = { preview = null },
                onRestore = {
                    val found = artifact ?: return@VersionDiffDialog
                    restoring = true
                    scope.launch {
                        onRestoreToVersion(
                            artifact = found,
                            version = current.version,
                            expectedText = current.text,
                            workspaceId = workspaceId,
                            path = path,
                            artifactRepository = artifactRepository,
                            workspaceRepository = workspaceRepository,
                            onRestored = onRestored,
                            onDismiss = onDismiss,
                            onError = { message -> error = message },
                        )
                        restoring = false
                    }
                },
            )
        }
    }
}

private data class VersionPreview(val version: Int, val text: String)

@Composable
private fun VersionDiffDialog(
    version: Int,
    currentText: String,
    oldText: String,
    restoring: Boolean,
    onDismiss: () -> Unit,
    onRestore: () -> Unit,
) {
    val diff = remember(oldText, currentText) { TextDiff.diff(oldText, currentText) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
        ) {
            Column(modifier = Modifier.padding(RmSpace.Lg.value)) {
                Text("v$version 与当前编辑的差异", style = MaterialTheme.typography.titleMedium)
                if (diff.truncated) {
                    Text(
                        "内容较长，已退化为整段对比，未做逐行精确匹配。",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp).padding(vertical = RmSpace.Sm.value),
                ) {
                    items(diff.lines) { line ->
                        Text(
                            text = when (line.kind) {
                                DiffLine.Kind.ADDED -> "+ ${line.text}"
                                DiffLine.Kind.REMOVED -> "- ${line.text}"
                                DiffLine.Kind.SAME -> "  ${line.text}"
                            },
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                            color = when (line.kind) {
                                DiffLine.Kind.ADDED -> MaterialTheme.colorScheme.primary
                                DiffLine.Kind.REMOVED -> MaterialTheme.colorScheme.error
                                DiffLine.Kind.SAME -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    when (line.kind) {
                                        DiffLine.Kind.ADDED -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
                                        DiffLine.Kind.REMOVED -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f)
                                        DiffLine.Kind.SAME -> androidx.compose.ui.graphics.Color.Transparent
                                    },
                                )
                                .padding(horizontal = RmSpace.Sm.value, vertical = 1.dp),
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onDismiss, enabled = !restoring) { Text("取消") }
                    TextButton(onClick = onRestore, enabled = !restoring) {
                        Text(if (restoring) "回滚中…" else "回滚到此版本")
                    }
                }
            }
        }
    }
}

private suspend fun onRestoreToVersion(
    artifact: ProjectArtifact,
    version: Int,
    expectedText: String,
    workspaceId: String,
    path: String,
    artifactRepository: ProjectArtifactRepository,
    workspaceRepository: WorkspaceRepository,
    onRestored: (String) -> Unit,
    onDismiss: () -> Unit,
    onError: (String) -> Unit,
) {
    runCatching {
        artifactRepository.restoreVersion(workspaceId, artifact.id, version)
        // restoreVersion 已把目标快照写回源文件；再读一次，确保编辑器显示的是磁盘真实内容。
        workspaceRepository.readText(workspaceId, path)
    }.onSuccess { restored ->
        check(restored == expectedText) { "回滚后的内容与快照不一致，已停止" }
        onRestored(restored)
        onDismiss()
    }.onFailure { onError(it.message ?: "回滚失败") }
}

private fun formatTime(millis: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(millis))
