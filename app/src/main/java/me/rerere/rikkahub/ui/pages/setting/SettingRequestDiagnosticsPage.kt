package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.diagnostics.RequestDiagnosticEntry
import me.rerere.rikkahub.data.ai.diagnostics.RequestDiagnosticsStore
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.utils.plus
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 请求诊断：只展示真实请求的脱敏结构、模型真实能力和固定失败码。
 *
 * 数据只在本进程内存里，最多 30 条；清除即消失，不写盘、不上传。
 */
@Composable
fun SettingRequestDiagnosticsPage() {
    val entries by RequestDiagnosticsStore.entries.collectAsStateWithLifecycle()
    val routingExplanation by RequestDiagnosticsStore.lastRoutingExplanation.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.developer_request_diagnostics_title)) },
                navigationIcon = { BackButton() },
                colors = CustomColors.topBarColors,
            )
        },
        containerColor = CustomColors.topBarColors.containerColor,
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = padding + PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
        ) {
            item {
                CardGroup {
                    item(
                        headlineContent = { Text(stringResource(R.string.developer_request_diagnostics_title)) },
                        supportingContent = {
                            Text(stringResource(R.string.developer_request_diagnostics_desc))
                        },
                    )
                    item(
                        onClick = { RequestDiagnosticsStore.clear() },
                        headlineContent = { Text(stringResource(R.string.developer_request_diagnostics_clear)) },
                        supportingContent = {
                            Text(stringResource(R.string.developer_request_diagnostics_count, entries.size))
                        },
                    )
                }
            }

            if (routingExplanation != null) {
                item {
                    CardGroup {
                        item(
                            headlineContent = { Text(stringResource(R.string.developer_request_diagnostics_routing)) },
                            supportingContent = { Text(routingExplanation!!) },
                        )
                    }
                }
            }

            if (entries.isEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.developer_request_diagnostics_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(RmSpace.Md.value),
                    )
                }
            } else {
                items(entries.asReversed(), key = { it.id }) { entry ->
                    RequestDiagnosticCard(entry)
                }
            }
        }
    }
}

@Composable
private fun RequestDiagnosticCard(entry: RequestDiagnosticEntry) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(RmSpace.Md.value),
        color = CustomColors.cardColorsOnSurfaceContainer.containerColor,
    ) {
        Column(
            modifier = Modifier.padding(RmSpace.Lg.value),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
        ) {
            Text(
                text = "${entry.source} · ${timeLabel(entry.at)} · ${entry.providerType}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = entry.modelName ?: entry.modelId,
                style = MaterialTheme.typography.titleSmall,
            )
            if (entry.failure != null) {
                Text(
                    text = "FAILURE ${entry.failure}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Text(
                text = buildString {
                    append("ctx=${entry.contextLength} ")
                    append("abilities=${entry.abilities.ifEmpty { listOf("NONE") }.joinToString(",")}")
                    append(" in=${entry.inputModalities.joinToString(",")}")
                    append(" out=${entry.outputModalities.joinToString(",")}")
                },
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
            )
            val shape = entry.shape
            Text(
                text = buildString {
                    append("messages=${shape.messageCount}")
                    if (shape.roles.isNotEmpty()) {
                        append(" roles=")
                        append(shape.roles.entries.joinToString(",") { "${it.key}:${it.value}" })
                    }
                    append("\nparts text=${shape.textParts} image=${shape.imageParts} doc=${shape.documentParts}")
                    append(" audio=${shape.audioParts} video=${shape.videoParts}")
                    append(" reasoning=${shape.reasoningParts} tool=${shape.toolCallParts}")
                    append("\nchars=${shape.textCharacters} ~tokens=${shape.approxTextTokens}")
                    append(" toolDefs=${shape.toolDefinitionCount} maxOut=${shape.maxOutputTokens ?: "-"}")
                    append("\nprefixFirstDivergence=${entry.firstDivergence ?: "-"}")
                    if (entry.serverPromptTokens != null) {
                        append(" serverPrompt=${entry.serverPromptTokens}")
                        append(" serverCompletion=${entry.serverCompletionTokens ?: 0}")
                        entry.serverPromptTokens?.let { actual ->
                            append(" delta=${actual - shape.approxTextTokens}")
                        }
                    } else {
                        append(" serverPrompt=-")
                    }
                    entry.budget?.let { b ->
                        append("\nbudget total=${b.totalTokens}/${b.contextLength}")
                        append(" text=${b.textTokens} image=${b.imageTokens} attachment=${b.attachmentTokens}")
                        append(" toolResult=${b.toolResultTokens} toolCall=${b.toolCallTokens}")
                        append(" toolDef=${b.toolDefinitionTokens} memory=${b.memoryTokens}")
                        if (b.warnings.isNotEmpty()) append(" WARN=${b.warnings.joinToString(",")}")
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
            )
        }
    }
}

private fun timeLabel(at: Long): String =
    Instant.ofEpochMilli(at)
        .atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("MM-dd HH:mm:ss"))
