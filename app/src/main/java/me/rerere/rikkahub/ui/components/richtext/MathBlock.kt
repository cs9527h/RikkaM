package me.rerere.rikkahub.ui.components.richtext

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.takeOrElse
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import me.rerere.bettertext.latex.LatexBlock
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ZoomIn
import me.rerere.hugeicons.stroke.ZoomOut
import me.rerere.rikkahub.ui.components.rm4.rm4UiText
import me.rerere.rikkahub.ui.theme.Rm42Design
import me.rerere.rikkahub.ui.theme.RmInset
import me.rerere.rikkahub.ui.theme.RmSpace
import kotlin.math.roundToInt

/** 全屏查看器的字号缩放档（相对正文字号的倍率），保证长公式/矩阵在窄屏也能看清。 */
private val FormulaZoomSteps = listOf(1f, 1.25f, 1.5f, 1.75f, 2f)

/**
 * 块级公式。
 *
 * - 普通公式透明融入正文：不再使用厚重卡片背景，也不常驻复制/全屏按钮；
 *   上下保留适度内边距，宽公式的横向滚动仍由 [LatexBlock] 唯一持有。
 * - 普通公式长按即可打开 [FormulaReaderDialog]（复制 LaTeX / 源码 / 缩放 / 关闭）；
 *   复杂/长公式额外保留轻量“全屏”入口，完整缩放、滚动与全屏能力不变。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MathBlock(
    latex: String,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = TextUnit.Unspecified,
) {
    val style = LocalTextStyle.current
    val context = LocalContext.current
    var expanded by rememberSaveable(latex) { mutableStateOf(false) }
    var showSource by rememberSaveable(latex) { mutableStateOf(false) }
    val textSize = fontSize.takeOrElse { style.fontSize }
    val textColor = style.color.takeOrElse { LocalContentColor.current }
    val isLongFormula = latex.length > 32 || latex.contains("\\\\") || latex.contains("\\begin") || latex.contains('\n')
    val openReader = { showSource = false; expanded = true }
    val readerLabel = rm4UiText("长按查看公式", "Long-press to view formula")

    Column(modifier = modifier) {
        // 公式保持整段可用宽度；横向滚动由 LatexBlock 唯一持有，外层不再叠加横向滚动，
        // 避免内层收到无限最大宽度导致测量异常。点击区域只承担长按查看入口，不拦截原有滚动行为。
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    role = Role.Button,
                    onClickLabel = null,
                    onLongClickLabel = readerLabel,
                    onLongClick = openReader,
                    onClick = {},
                )
                .semantics { contentDescription = readerLabel },
            contentAlignment = Alignment.CenterStart,
        ) {
            LatexBlock(
                latex = latex,
                modifier = Modifier.padding(vertical = RmSpace.Sm.value, horizontal = RmSpace.Tight.value),
                fontSize = textSize,
                color = textColor,
            )
        }
        if (isLongFormula) {
            TextButton(
                onClick = openReader,
                modifier = Modifier.align(Alignment.End).heightIn(min = Rm42Design.controlMinTouchTarget),
                contentPadding = PaddingValues(horizontal = RmSpace.Sm.value, vertical = RmSpace.Hairline.value),
            ) {
                Text(rm4UiText("全屏", "Full screen"), style = MaterialTheme.typography.labelSmall)
            }
        }
    }

    if (expanded) {
        FormulaReaderDialog(
            latex = latex,
            textSize = textSize,
            textColor = MaterialTheme.colorScheme.onSurface,
            showSource = showSource,
            onToggleSource = { showSource = !showSource },
            onClose = { expanded = false },
            onCopy = {
                val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                manager?.setPrimaryClip(ClipData.newPlainText("LaTeX", latex))
            },
        )
    }
}

/**
 * 全屏公式查看器：以公式为主，源码默认折叠，头部操作可换行；
 * 纵向滚动容器与公式自身的横向滚动正交嵌套，不引入第二个无界纵向滚动。
 */
@Composable
private fun FormulaReaderDialog(
    latex: String,
    textSize: TextUnit,
    textColor: Color,
    showSource: Boolean,
    onToggleSource: () -> Unit,
    onClose: () -> Unit,
    onCopy: () -> Unit,
) {
    var zoom by rememberSaveable(latex) { mutableFloatStateOf(FormulaZoomSteps.first()) }
    val zoomIndex = FormulaZoomSteps.indexOf(zoom).coerceAtLeast(0)
    val canZoomOut = zoomIndex > 0
    val canZoomIn = zoomIndex < FormulaZoomSteps.lastIndex

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(RmSpace.Md.value),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = RmInset.Tight.dp,
            shape = Rm42Design.panelShape,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(RmSpace.Md.value),
                verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
            ) {
                // 头部：标题占满整行，操作按钮换到下一行，避免长标题把按钮挤出屏幕。
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
                    verticalArrangement = Arrangement.spacedBy(RmSpace.Hairline.value),
                ) {
                    Text(
                        rm4UiText("公式查看", "Formula"),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(
                        onClick = onCopy,
                        modifier = Modifier.heightIn(min = Rm42Design.controlMinTouchTarget),
                    ) {
                        Text(rm4UiText("复制 LaTeX", "Copy LaTeX"))
                    }
                    TextButton(
                        onClick = onClose,
                        modifier = Modifier.heightIn(min = Rm42Design.controlMinTouchTarget),
                    ) {
                        Text(rm4UiText("关闭", "Close"))
                    }
                }

                // 纵向滚动：最后一行/最后一项必须能滚到；宽公式仍由 LatexBlock 内部横向滚动。
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
                ) {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        LatexBlock(
                            latex = latex,
                            modifier = Modifier.padding(RmSpace.Sm.value),
                            fontSize = textSize * zoom,
                            color = textColor,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = { zoom = FormulaZoomSteps[zoomIndex - 1] },
                            enabled = canZoomOut,
                            modifier = Modifier.size(Rm42Design.controlMinTouchTarget),
                        ) {
                            Icon(
                                imageVector = HugeIcons.ZoomOut,
                                contentDescription = rm4UiText("缩小", "Zoom out"),
                            )
                        }
                        Text(
                            "${(zoom * 100).roundToInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = RmSpace.Sm.value),
                        )
                        IconButton(
                            onClick = { zoom = FormulaZoomSteps[zoomIndex + 1] },
                            enabled = canZoomIn,
                            modifier = Modifier.size(Rm42Design.controlMinTouchTarget),
                        ) {
                            Icon(
                                imageVector = HugeIcons.ZoomIn,
                                contentDescription = rm4UiText("放大", "Zoom in"),
                            )
                        }
                    }

                    TextButton(onClick = onToggleSource) {
                        Text(
                            if (showSource) rm4UiText("隐藏 LaTeX 源码", "Hide LaTeX source")
                            else rm4UiText("显示 LaTeX 源码", "Show LaTeX source"),
                        )
                    }
                    if (showSource) {
                        Text(
                            latex,
                            modifier = Modifier.testTag("rm42-formula-source"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
