package me.rerere.rikkahub.ui.components.message.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastForEach
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.contentOrNull
import me.rerere.ai.ui.UIMessagePart
import me.rerere.common.http.jsonObjectOrNull
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Tools
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.execution.ExecutionDisplayError
import me.rerere.rikkahub.data.ai.execution.ExecutionDisplayStatus
import me.rerere.rikkahub.data.ai.execution.ExecutionPresentation
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.ui.components.richtext.HighlightCodeBlock
import me.rerere.rikkahub.ui.components.richtext.ZoomableAsyncImage
import me.rerere.rikkahub.utils.JsonInstant
import me.rerere.rikkahub.utils.JsonInstantPretty
import me.rerere.rikkahub.utils.jsonPrimitiveOrNull
import me.rerere.ui.components.FormItem
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.ui.theme.RmTextScale

/**
 * 工具调用的渲染上下文, 预解析好工具入参与输出, 避免各渲染器重复解析
 */
data class ToolUIContext(
    val tool: UIMessagePart.Tool,
    /** 工具入参 ([UIMessagePart.Tool.input] 的 JSON 解析结果) */
    val arguments: JsonElement,
    /** 输出文本部件解析出的 JSON, 工具未执行时为 null */
    val content: JsonElement?,
    /** 该工具调用是否在生成中 */
    val loading: Boolean,
    /** 发起该工具调用的助手, 拿不到时为 null */
    val assistant: Assistant? = null,
)

/**
 * 单个工具的 UI 渲染器
 *
 * 在 [ToolUIRegistry] 注册后, 聊天消息中对应的工具调用将使用该渲染器展示;
 * 未注册的工具 fallback 到接口的默认实现 (通用标题/图标 + JSON 详情)
 */
interface ToolUIRenderer {
    /** 渲染器对应的工具名 */
    val toolName: String

    /** 折叠步骤的图标 */
    fun icon(context: ToolUIContext): ImageVector = HugeIcons.Tools

    /** 折叠步骤的标题 */
    @Composable
    fun title(context: ToolUIContext): String =
        stringResource(R.string.chat_message_tool_call_generic, context.tool.toolName)

    /** 步骤展开时是否显示内联摘要 */
    fun hasSummary(context: ToolUIContext): Boolean = false

    /** 步骤展开时的内联摘要 */
    @Composable
    fun Summary(context: ToolUIContext) {
    }

    /** 点击步骤后的详情, 渲染在 BottomSheet 内 */
    @Composable
    fun Preview(context: ToolUIContext, onDismissRequest: () -> Unit) {
        DefaultToolPreview(context = context)
    }
}

/** 未注册工具使用的默认渲染器, 全部行为来自 [ToolUIRenderer] 的默认实现 */
private object DefaultToolUIRenderer : ToolUIRenderer {
    override val toolName: String get() = ""
}

/**
 * 工具 UI 渲染器注册表, 为新工具定制渲染时在 [renderers] 中注册即可
 */
object ToolUIRegistry {
    private val renderers: Map<String, ToolUIRenderer> = listOf(
        SearchWebToolUI,
        ScrapeWebToolUI,
        GetTimeInfoToolUI,
        ClipboardToolUI,
        TextToSpeechToolUI,
        GetScreenTimeToolUI,
        CalendarQueryToolUI,
        CalendarCreateToolUI,
        ChartDisplayToolUI,
        RichMediaToolUI,
        DocumentExportToolUI,
        UseSkillToolUI,
        RecentChatsToolUI,
        ConversationSearchToolUI,
        EditFileToolUI,
        ReadFileToolUI,
        WriteFileToolUI,
        ShellToolUI,
        PhoneUseToolUI,
    ).plus(MemoryFileToolUI.all).associateBy { it.toolName }

    /** 查找工具对应的渲染器, 未注册时返回默认渲染器 */
    fun resolve(toolName: String): ToolUIRenderer = renderers[toolName] ?: DefaultToolUIRenderer
}

internal fun JsonElement?.getStringContent(key: String): String? =
    this?.jsonObjectOrNull?.get(key)?.jsonPrimitiveOrNull?.contentOrNull

/**
 * 默认工具详情: 入参与输出的 JSON 高亮展示
 *
 * @param headerActions 标题栏右侧的附加操作区
 */
@Composable
fun DefaultToolPreview(
    context: ToolUIContext,
    headerActions: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxHeight(0.8f)
            .padding(RmSpace.Lg.value)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.chat_message_tool_call_title),
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center
            )
            headerActions?.invoke()
        }
        val rawArguments = remember(context.arguments) { JsonInstant.encodeToString(context.arguments) }
        val rawOutput = remember(context.tool.output) {
            context.tool.output.filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }
        }
        val presentation = remember(context.tool, rawArguments, rawOutput, context.loading) {
            val status = when {
                context.loading -> ExecutionDisplayStatus.RUNNING
                context.tool.isPending -> ExecutionDisplayStatus.PENDING
                !context.tool.isExecuted && context.tool.startedAt != null -> ExecutionDisplayStatus.RUNNING
                !context.tool.isExecuted -> ExecutionDisplayStatus.PENDING
                rawOutput.trimStart().startsWith("{\"error") -> ExecutionDisplayStatus.FAILED
                else -> ExecutionDisplayStatus.SUCCEEDED
            }
            ExecutionPresentation.summarize(
                toolName = context.tool.toolName,
                argumentsJson = rawArguments,
                output = rawOutput,
                status = status,
                durationMs = context.tool.startedAt?.let { start ->
                    context.tool.finishedAt?.let { end -> (end - start).inWholeMilliseconds }
                },
                maxChars = 240,
            )
        }
        FormItem(
            label = { Text("执行摘要") }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
                Text(
                    text = presentationStatusLabel(presentation.status, presentation.errorCategory) +
                        (presentation.durationMs?.let { " · ${it} ms" } ?: ""),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (presentation.status == ExecutionDisplayStatus.FAILED) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                Text(
                    text = if (presentation.inputSummary.isBlank()) "（空参数）" else presentation.inputSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (presentation.outputSummary.isNotBlank()) {
                    Text(
                        text = presentation.outputSummary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
        FormItem(
            label = {
                Text(stringResource(R.string.chat_message_tool_call_label, context.tool.toolName))
            }
        ) {
            RedactedCodeBlock(rawArguments)
        }
        if (context.tool.output.isNotEmpty()) {
            FormItem(
                label = {
                    Text(stringResource(R.string.chat_message_tool_call_result))
                }
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                    context.tool.output.fastForEach { part ->
                        when (part) {
                            is UIMessagePart.Text -> RedactedCodeBlock(part.text)

                            is UIMessagePart.Image -> ZoomableAsyncImage(
                                model = part.url,
                                contentDescription = null,
                                modifier = Modifier.fillMaxWidth(),
                            )

                            else -> {}
                        }
                    }
                }
            }
        }
    }
}


private fun presentationStatusLabel(status: ExecutionDisplayStatus, error: ExecutionDisplayError): String = when (status) {
    ExecutionDisplayStatus.PENDING -> "等待执行"
    ExecutionDisplayStatus.RUNNING -> "执行中"
    ExecutionDisplayStatus.CANCELLED -> "已取消"
    ExecutionDisplayStatus.TIMED_OUT -> "执行超时"
    ExecutionDisplayStatus.DENIED -> "需要授权，已拒绝"
    ExecutionDisplayStatus.FAILED -> when (error) {
        ExecutionDisplayError.TIMEOUT -> "失败 · 超时"
        ExecutionDisplayError.PERMISSION_DENIED -> "失败 · 权限不足"
        ExecutionDisplayError.NOT_FOUND -> "失败 · 未找到"
        ExecutionDisplayError.INVALID_INPUT -> "失败 · 参数错误"
        ExecutionDisplayError.NETWORK -> "失败 · 网络错误"
        ExecutionDisplayError.RATE_LIMITED -> "失败 · 限流"
        ExecutionDisplayError.CANCELLED -> "失败 · 已取消"
        else -> "失败"
    }
    ExecutionDisplayStatus.SUCCEEDED -> "已完成"
}


@Composable
private fun RedactedCodeBlock(text: String) {
    val safe = remember(text) { ExecutionPresentation.redactSensitive(text) }
    HighlightCodeBlock(
        code = runCatching {
            JsonInstantPretty.encodeToString(JsonInstant.parseToJsonElement(safe))
        }.getOrElse { safe },
        language = "json",
        style = TextStyle(fontSize = RmTextScale.Caption.sp, lineHeight = 12.sp),
    )
}
