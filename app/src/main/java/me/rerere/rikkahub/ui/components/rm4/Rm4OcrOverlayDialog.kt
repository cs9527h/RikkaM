package me.rerere.rikkahub.ui.components.rm4

import android.graphics.Paint
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.Canvas
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.rm4.ocr.Rm4LocalOcrEngine
import me.rerere.rikkahub.data.ai.rm4.ocr.Rm4LocalOcrResult
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.ui.toast.ToastType
import java.io.File

internal data class Rm4OcrFitRect(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
)

/** 将像素坐标的 OCR 框映射到 ContentScale.Fit 居中显示的图片区域。 */
internal fun rm4OcrFitRect(
    containerWidth: Float,
    containerHeight: Float,
    imageWidth: Int,
    imageHeight: Int,
): Rm4OcrFitRect? {
    if (containerWidth <= 0f || containerHeight <= 0f || imageWidth <= 0 || imageHeight <= 0) return null
    val imageAspect = imageWidth.toFloat() / imageHeight.toFloat()
    val containerAspect = containerWidth / containerHeight
    val width: Float
    val height: Float
    if (containerAspect > imageAspect) {
        height = containerHeight
        width = height * imageAspect
    } else {
        width = containerWidth
        height = width / imageAspect
    }
    return Rm4OcrFitRect(
        left = (containerWidth - width) / 2f,
        top = (containerHeight - height) / 2f,
        width = width,
        height = height,
    )
}

internal fun Rm4OcrFitRect.mapX(x: Float, imageWidth: Int): Float =
    left + x * width / imageWidth.coerceAtLeast(1).toFloat()

internal fun Rm4OcrFitRect.mapY(y: Float, imageHeight: Int): Float =
    top + y * height / imageHeight.coerceAtLeast(1).toFloat()

private sealed interface Rm4OcrOverlayState {
    data object Loading : Rm4OcrOverlayState
    data class Success(val result: Rm4LocalOcrResult) : Rm4OcrOverlayState
    data class Failed(val message: String) : Rm4OcrOverlayState
}

/**
 * 离线 OCR 图形化定位：在原始图片上按像素坐标绘制逐行识别框、置信度与文本标签。
 * 仅消费本地离线识别结果，不上传图片；结果不可用时给出可重试的错误状态。
 */
@Composable
fun Rm4OcrOverlayDialog(
    imageUrl: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val clipboard = LocalClipboardManager.current
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()
    var state by remember(imageUrl) { mutableStateOf<Rm4OcrOverlayState>(Rm4OcrOverlayState.Loading) }
    var showBoxes by remember { mutableStateOf(true) }
    val title = stringResource(R.string.rm4_ocr_overlay_title)

    suspend fun recognize() {
        state = Rm4OcrOverlayState.Loading
        val path = Uri.parse(imageUrl).path
        if (path.isNullOrBlank()) {
            state = Rm4OcrOverlayState.Failed(resources.getString(R.string.rm4_ocr_overlay_failed))
            return
        }
        val result = withContext(Dispatchers.IO) {
            Rm4LocalOcrEngine.recognize(context, File(path))
        }
        state = result.fold(
            onSuccess = { Rm4OcrOverlayState.Success(it) },
            onFailure = { Rm4OcrOverlayState.Failed(it.message ?: resources.getString(R.string.rm4_ocr_overlay_failed)) },
        )
    }

    LaunchedEffect(imageUrl) { recognize() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val result = (state as? Rm4OcrOverlayState.Success)?.result
                    if (result != null) {
                        TextButton(onClick = { showBoxes = !showBoxes }) {
                            Text(stringResource(if (showBoxes) R.string.rm4_ocr_overlay_hide_boxes else R.string.rm4_ocr_overlay_show_boxes))
                        }
                        TextButton(onClick = {
                            clipboard.setText(AnnotatedString(result.text))
                            toaster.show(resources.getString(R.string.rm4_ocr_overlay_copied), type = ToastType.Success)
                        }) {
                            Text(stringResource(R.string.rm4_ocr_overlay_copy_text))
                        }
                    }
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.rm4_ocr_overlay_close))
                    }
                }
                Box(
                    modifier = Modifier.fillMaxSize().weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    when (val current = state) {
                        Rm4OcrOverlayState.Loading -> {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator()
                                Text(
                                    text = stringResource(R.string.rm4_ocr_overlay_loading),
                                    modifier = Modifier.padding(top = 12.dp),
                                )
                            }
                        }
                        is Rm4OcrOverlayState.Failed -> {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = stringResource(R.string.rm4_ocr_overlay_failed),
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                if (current.message.isNotBlank()) {
                                    Text(
                                        text = current.message,
                                        modifier = Modifier.padding(top = 6.dp, bottom = 8.dp),
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                TextButton(onClick = { scope.launch { recognize() } }) {
                                    Text(stringResource(R.string.rm4_ocr_overlay_retry))
                                }
                            }
                        }
                        is Rm4OcrOverlayState.Success -> {
                            val result = current.result
                            val semanticsText = stringResource(
                                R.string.rm4_ocr_overlay_semantics,
                                result.text.take(300),
                                result.lines.size,
                                result.confidence,
                            )
                            AsyncImage(
                                model = imageUrl,
                                contentDescription = stringResource(R.string.rm4_ocr_overlay_title),
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Fit,
                            )
                            if (showBoxes && result.lines.isNotEmpty() && result.imageWidth > 0 && result.imageHeight > 0) {
                                val boxColor = MaterialTheme.colorScheme.primary
                                val lowColor = MaterialTheme.colorScheme.error
                                val labelBg = MaterialTheme.colorScheme.surface.copy(alpha = 0.82f)
                                val labelFg = MaterialTheme.colorScheme.onSurface
                                Canvas(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .semantics { contentDescription = semanticsText },
                                ) {
                                    val fit = rm4OcrFitRect(size.width, size.height, result.imageWidth, result.imageHeight)
                                    val originX = fit?.left ?: 0f
                                    val originY = fit?.top ?: 0f
                                    val labelPaint = Paint().apply {
                                        isAntiAlias = true
                                        textSize = 12.sp.toPx()
                                        color = labelFg.copy(alpha = 0.95f).toArgb()
                                    }
                                    if (fit != null) result.lines.forEach { line ->
                                        val left = fit.mapX(line.left.toFloat(), result.imageWidth)
                                        val top = fit.mapY(line.top.toFloat(), result.imageHeight)
                                        val right = fit.mapX(line.right.toFloat(), result.imageWidth)
                                        val bottom = fit.mapY(line.bottom.toFloat(), result.imageHeight)
                                        val color = if (line.confidence < 60) lowColor else boxColor
                                        drawRect(
                                            color = color,
                                            topLeft = Offset(left, top),
                                            size = Size((right - left).coerceAtLeast(1f), (bottom - top).coerceAtLeast(1f)),
                                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx()),
                                        )
                                        val label = "${line.confidence}%  ${line.text.replace('\n', ' ').take(28)}"
                                        val textWidth = labelPaint.measureText(label)
                                        val labelTop = (top - labelPaint.textSize - 6.dp.toPx()).coerceAtLeast(originY)
                                        drawRect(
                                            color = labelBg,
                                            topLeft = Offset(left.coerceAtLeast(originX), labelTop),
                                            size = Size(textWidth + 8.dp.toPx(), labelPaint.textSize + 6.dp.toPx()),
                                        )
                                        drawIntoCanvas { canvas ->
                                            canvas.nativeCanvas.drawText(
                                                label,
                                                left.coerceAtLeast(originX) + 4.dp.toPx(),
                                                labelTop + labelPaint.textSize + 2.dp.toPx(),
                                                labelPaint,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
