package me.rerere.rikkahub.ui.components.file

import android.content.ActivityNotFoundException
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import com.jvziyaoyao.scale.image.pager.ImagePager
import com.jvziyaoyao.scale.zoomable.pager.rememberZoomablePagerState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.bettertext.markdown.Markdown
import me.rerere.bettertext.markdown.MarkdownDocument
import me.rerere.bettertext.markdown.MarkdownComponents
import me.rerere.bettertext.markdown.parseMarkdown
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.Download01
import me.rerere.hugeicons.stroke.LinkSquare02
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.ui.theme.RmTheme
import me.rerere.rikkahub.data.db.entity.ManagedFileEntity
import me.rerere.rikkahub.data.files.MANAGED_FILE_MARKDOWN_PREVIEW_BYTES
import me.rerere.rikkahub.data.files.MANAGED_FILE_TEXT_PREVIEW_BYTES
import me.rerere.rikkahub.data.files.ManagedFilePreviewKind
import me.rerere.rikkahub.data.files.ManagedFileTextPreview
import me.rerere.rikkahub.data.files.createManagedFileOpenIntent
import me.rerere.rikkahub.data.files.managedFilePreviewKind
import me.rerere.rikkahub.data.files.readManagedFileDocumentPreview
import me.rerere.rikkahub.data.files.readManagedFileTextPreview
import me.rerere.rikkahub.data.files.requireReadableManagedFile
import me.rerere.rikkahub.ui.components.richtext.MaterialMarkdownDefaults
import java.io.File

private data class ManagedPreviewContent(
    val kind: ManagedFilePreviewKind,
    val text: ManagedFileTextPreview? = null,
    val chunks: List<String> = emptyList(),
    val markdown: MarkdownDocument? = null,
    val previewError: String? = null,
)

private sealed interface ManagedPreviewState {
    data object Loading : ManagedPreviewState
    data class Ready(val content: ManagedPreviewContent) : ManagedPreviewState
    data class Failure(val message: String) : ManagedPreviewState
}

private const val PREVIEW_TIMEOUT_MILLIS = 30_000L

/**
 * 超时结果：超时只停止等待，不等不可中断的阻塞解析返回。
 *
 * 用 [timedOut] / [valueOrNull] 两个属性表达结果，避免对泛型做 `is` 判定（擦除类型不允许）。
 */
internal sealed interface ManagedPreviewLoad<out T> {
    val timedOut: Boolean
    val valueOrNull: T?

    data class Loaded<T>(val value: T) : ManagedPreviewLoad<T> {
        override val timedOut: Boolean = false
        override val valueOrNull: T? get() = value
    }

    data object TimedOut : ManagedPreviewLoad<Nothing> {
        override val timedOut: Boolean = true
        override val valueOrNull: Nothing? = null
    }
}

private class PreviewLoadBox<T>(val value: T)

/**
 * 预览解析的统一超时封装。
 *
 * 解析跑在调用方给的独立 scope 上（[scope]），等待方只用 [withTimeoutOrNull] 等结果：
 * 超时后立即返回 [ManagedPreviewLoad.TimedOut] 并取消解析任务，不会等不可中断的阻塞解析返回。
 * 解析内部通过 checkCancellation / ensureActive 观察取消，因此取消后能真正停下来。
 */
internal suspend fun <T> loadWithPreviewTimeout(
    scope: CoroutineScope,
    timeoutMillis: Long,
    load: suspend () -> T,
): ManagedPreviewLoad<T> {
    val deferred = scope.async { PreviewLoadBox(load()) }
    return try {
        val awaited = withTimeoutOrNull(timeoutMillis) { deferred.await() }
        if (awaited == null) {
            deferred.cancel()
            ManagedPreviewLoad.TimedOut
        } else {
            ManagedPreviewLoad.Loaded(awaited.value)
        }
    } catch (cancelled: CancellationException) {
        deferred.cancel()
        // 只有调用方自己被取消（界面已销毁）才继续向上传播；解析任务自身被取消时不能把界面留在 Loading。
        currentCoroutineContext().ensureActive()
        throw IllegalStateException("预览解析被取消，可导出原文件。")
    }
}

/** 解析预览内容；失败不阻止导出原文件，因此解码错误降级为可导出的错误文案。 */
private suspend fun loadManagedPreviewContent(
    file: ManagedFileEntity,
    fileOnDisk: File,
): ManagedPreviewContent {
    requireReadableManagedFile(fileOnDisk)
    val kind = managedFilePreviewKind(file.displayName, file.mimeType)
    return try {
        val text = when (kind) {
            ManagedFilePreviewKind.TEXT, ManagedFilePreviewKind.CODE -> readManagedFileTextPreview(fileOnDisk)
            ManagedFilePreviewKind.MARKDOWN -> readManagedFileTextPreview(
                fileOnDisk, MANAGED_FILE_MARKDOWN_PREVIEW_BYTES
            )
            ManagedFilePreviewKind.DOCUMENT -> readManagedFileDocumentPreview(
                fileOnDisk, file.displayName, file.mimeType
            )
            else -> null
        }
        currentCoroutineContext().ensureActive()
        val markdown = if (kind == ManagedFilePreviewKind.MARKDOWN && text != null) {
            parseMarkdown(text.text, softBreakAsLineBreak = true, streaming = false)
        } else {
            null
        }
        currentCoroutineContext().ensureActive()
        ManagedPreviewContent(kind, text, text?.text?.chunked(2048).orEmpty(), markdown)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        // A preview decoder failure must not prevent exporting the intact source.
        // 兜底文案在渲染侧按资源补齐，非 Composable 层不持界面文案。
        ManagedPreviewContent(kind, previewError = error.localizedMessage)
    }
}

/** Full-screen native preview. [onExport] only delegates to the caller's SAF CreateDocument flow. */
@Composable
fun ManagedFilePreviewDialog(
    file: ManagedFileEntity,
    fileOnDisk: File,
    onDismiss: () -> Unit,
    onExport: () -> Unit,
) {
    key(file.id, file.updatedAt, fileOnDisk.path) {
        ManagedFilePreviewDialogContent(file, fileOnDisk, onDismiss, onExport)
    }
}

@Composable
private fun ManagedFilePreviewDialogContent(
    file: ManagedFileEntity,
    fileOnDisk: File,
    onDismiss: () -> Unit,
    onExport: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var openError by remember { mutableStateOf<String?>(null) }
    var opening by remember { mutableStateOf(false) }
    var state by remember(file, fileOnDisk) {
        mutableStateOf<ManagedPreviewState>(ManagedPreviewState.Loading)
    }

    // 解析放在与合成协程无关的独立 scope：produceState 的生产者协程继承合成协程上下文，一旦该
    // 上下文不恢复（重组被取消、调度器被接管等），界面就永远停在 Loading，内置超时也不会触发。
    // 这里由 DisposableEffect 同步启动独立 IO scope，超时按真实时间计算，并在主线程写回状态。
    DisposableEffect(file, fileOnDisk) {
        val loaderScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        loaderScope.launch {
            val next = try {
                val loaded = loadWithPreviewTimeout(loaderScope, PREVIEW_TIMEOUT_MILLIS) {
                    loadManagedPreviewContent(file, fileOnDisk)
                }
                val content = loaded.valueOrNull
                if (loaded.timedOut || content == null) {
                    ManagedPreviewState.Failure(resources.getString(R.string.file_preview_timeout))
                } else {
                    ManagedPreviewState.Ready(content)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                ManagedPreviewState.Failure(
                    error.localizedMessage ?: resources.getString(R.string.file_preview_failed_retry)
                )
            }
            withContext(Dispatchers.Main.immediate) { state = next }
        }
        onDispose { loaderScope.cancel() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            HugeIcons.Cancel01,
                            contentDescription = stringResource(R.string.file_preview_close)
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            file.displayName,
                            style = MaterialTheme.typography.titleMediumEmphasized,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = stringResource(R.string.file_preview_title),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    FilledTonalIconButton(onClick = onExport, enabled = state is ManagedPreviewState.Ready) {
                        Icon(
                            HugeIcons.Download01,
                            contentDescription = stringResource(R.string.file_preview_export)
                        )
                    }
                }
                Surface(
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp),
                    shape = RoundedCornerShape(RmTheme.shapes.xl.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        when (val current = state) {
                            ManagedPreviewState.Loading -> CircularProgressIndicator()
                            is ManagedPreviewState.Failure -> Text(
                                current.message,
                                modifier = Modifier.padding(RmSpace.Xxl.value),
                                color = MaterialTheme.colorScheme.error,
                            )
                            is ManagedPreviewState.Ready -> ManagedFilePreviewBody(
                                current.content, fileOnDisk, file.displayName
                            )
                        }
                    }
                }
                val ready = (state as? ManagedPreviewState.Ready)?.content
                Column(
                    modifier = Modifier.fillMaxWidth().padding(RmSpace.Lg.value),
                    verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (ready?.text?.truncated == true) {
                        val limit = if (ready.kind == ManagedFilePreviewKind.MARKDOWN) {
                            MANAGED_FILE_MARKDOWN_PREVIEW_BYTES
                        } else {
                            MANAGED_FILE_TEXT_PREVIEW_BYTES
                        }
                        Text(
                            if (ready.kind == ManagedFilePreviewKind.DOCUMENT) {
                                stringResource(R.string.file_preview_truncated_document, limit / 1024)
                            } else {
                                stringResource(R.string.file_preview_truncated_text, limit / 1024)
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (openError != null) {
                        Text(openError.orEmpty(), color = MaterialTheme.colorScheme.error)
                    }
                    if (ready != null && (ready.kind !in textPreviewKinds || ready.previewError != null)) {
                        FilledTonalButton(
                            enabled = !opening,
                            onClick = {
                                opening = true
                                openError = null
                                scope.launch {
                                    try {
                                        val intent = createManagedFileOpenIntent(context, fileOnDisk, file.mimeType)
                                        context.startActivity(intent)
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (_: ActivityNotFoundException) {
                                        openError = resources.getString(R.string.file_preview_no_app)
                                    } catch (error: Exception) {
                                        openError = resources.getString(
                                            R.string.file_preview_open_failed,
                                            error.localizedMessage
                                                ?: resources.getString(R.string.file_preview_unavailable)
                                        )
                                    } finally {
                                        opening = false
                                    }
                                }
                            },
                        ) {
                            Icon(HugeIcons.LinkSquare02, contentDescription = null)
                            Text(
                                stringResource(
                                    if (opening) R.string.file_preview_opening
                                    else R.string.file_preview_open_other
                                ),
                                Modifier.padding(start = 8.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

// The shared default image component opens its URL on click; previews deliberately use inert alt text.
private val managedPreviewMarkdownComponents = MarkdownComponents(
    codeBlock = MaterialMarkdownDefaults.components.codeBlock,
    table = MaterialMarkdownDefaults.components.table,
    details = MaterialMarkdownDefaults.components.details,
    image = { image, _ ->
        Text("[图片] ${image.alt.orEmpty()}", style = MaterialTheme.typography.labelMedium)
    },
)

private val textPreviewKinds = setOf(
    ManagedFilePreviewKind.TEXT, ManagedFilePreviewKind.CODE, ManagedFilePreviewKind.MARKDOWN
)

@Composable
private fun ManagedFilePreviewBody(content: ManagedPreviewContent, source: File, displayName: String) {
    if (content.previewError != null) {
        val fallback = stringResource(R.string.file_preview_preview_failed)
        val message = content.previewError!!.ifBlank { fallback }
        Text(message, Modifier.padding(RmSpace.Xxl.value), color = MaterialTheme.colorScheme.error)
        return
    }
    when (content.kind) {
        ManagedFilePreviewKind.IMAGE -> ManagedFilePreviewImage(source, displayName)
        ManagedFilePreviewKind.PDF -> ManagedFilePreviewPdf(source, Modifier.fillMaxSize())
        ManagedFilePreviewKind.TEXT, ManagedFilePreviewKind.CODE, ManagedFilePreviewKind.MARKDOWN,
        ManagedFilePreviewKind.DOCUMENT -> {
            if (content.text?.text.isNullOrEmpty()) {
                Text(
                    if (content.kind == ManagedFilePreviewKind.DOCUMENT) {
                        stringResource(R.string.file_preview_doc_no_text)
                    } else {
                        stringResource(R.string.file_preview_empty_file)
                    },
                    modifier = Modifier.padding(RmSpace.Xxl.value),
                )
            } else if (content.markdown != null) {
                // Parsed on IO. Native text components do not run scripts or load remote images.
                SelectionContainer {
                    Markdown(
                        document = content.markdown,
                        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(RmSpace.Lg.value),
                        style = MaterialTheme.typography.bodyLarge,
                        theme = MaterialMarkdownDefaults.theme(MaterialTheme.typography.bodyLarge),
                        components = managedPreviewMarkdownComponents,
                        onLinkClick = {}, // Preview links are inert, including javascript:/file:/intent: links.
                    )
                }
            } else {
                SelectionContainer {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().padding(RmSpace.Lg.value),
                    ) {
                        itemsIndexed(content.chunks, key = { index, _ -> index }, contentType = { _, _ -> "text" }) { _, chunk ->
                            Text(
                                text = chunk,
                                modifier = Modifier.fillMaxWidth(),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontFamily = if (content.kind == ManagedFilePreviewKind.CODE) FontFamily.Monospace else null,
                                ),
                            )
                        }
                    }
                }
            }
        }
        ManagedFilePreviewKind.AUDIO -> Text(
            stringResource(R.string.file_preview_audio), Modifier.padding(RmSpace.Xxl.value)
        )
        ManagedFilePreviewKind.VIDEO -> Text(
            stringResource(R.string.file_preview_video), Modifier.padding(RmSpace.Xxl.value)
        )
        ManagedFilePreviewKind.OTHER -> Text(
            stringResource(R.string.file_preview_other_format), Modifier.padding(RmSpace.Xxl.value)
        )
    }
}

@Composable
private fun ManagedFilePreviewImage(source: File, displayName: String) {
    val context = LocalContext.current
    var failed by remember(source) { mutableStateOf(false) }
    var loading by remember(source) { mutableStateOf(true) }
    val request = remember(context, source) {
        // Bound decoder memory even when the source has enormous pixel dimensions.
        ImageRequest.Builder(context).data(source).size(2048).build()
    }
    val state = rememberZoomablePagerState(initialPage = 0) { 1 }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        ImagePager(
            modifier = Modifier.fillMaxSize().semantics { contentDescription = displayName },
            pagerState = state,
            imageLoader = {
                val painter = rememberAsyncImagePainter(
                    model = request,
                    onSuccess = { loading = false; failed = false },
                    onError = { loading = false; failed = true },
                )
                painter to painter.intrinsicSize
            },
        )
        if (loading) CircularProgressIndicator()
        if (failed) Text(
            stringResource(R.string.file_preview_image_decode_failed),
            Modifier.padding(RmSpace.Xxl.value)
        )
    }
}
