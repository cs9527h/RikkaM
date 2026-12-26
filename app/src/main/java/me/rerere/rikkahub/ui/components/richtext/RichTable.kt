package me.rerere.rikkahub.ui.components.richtext

import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.rerere.bettertext.markdown.MarkdownBlock
import me.rerere.bettertext.markdown.MarkdownInlineContent
import me.rerere.bettertext.markdown.TableCell
import me.rerere.bettertext.markdown.plainText
import me.rerere.ui.table.DataTable
import kotlin.math.max

/**
 * 表格列宽策略：短标签列收紧到可读下限，长文本列给足换行宽度；
 * 配合 DataTable 的横向滚动，避免单字竖排、内容被压成窄条或长文本被截断。
 */
internal object RichTableWidths {
    /** 任何一列的最小宽度，保证一个常用汉字/短词不会被挤成竖排。 */
    val minWidth = 72.dp

    /** 按列内最长纯文本长度估算最大换行宽度。 */
    fun maxFor(length: Int, fallback: Dp? = null): Dp = fallback ?: when {
        length <= 4 -> 110.dp
        length <= 8 -> 170.dp
        length <= 16 -> 230.dp
        else -> 280.dp
    }
}

/**
 * 聊天与弹窗共用的 Markdown 表格渲染：列宽按内容估算，对齐方式沿用列/单元格声明，
 * 宽表由 [DataTable] 自带横向滚动，长文本在列内完整换行。
 */
@Composable
internal fun RichTable(
    table: MarkdownBlock.Table,
    modifier: Modifier = Modifier,
    outerBorder: BorderStroke? = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    shape: Shape = MaterialTheme.shapes.small,
    /** 覆盖长文本列的最大宽度（全屏查看时放宽）；null 时按内容估算。 */
    longColumnMaxWidth: Dp? = null,
) {
    val columnCount = max(table.header.size, table.rows.maxOfOrNull { it.size } ?: 0)

    fun cellPlainLength(cell: TableCell): Int = cell.content.plainText().length

    val columnMaxWidths = (0 until columnCount).map { c ->
        val headerLen = table.header.getOrNull(c)?.let(::cellPlainLength) ?: 0
        val bodyLen = table.rows.maxOfOrNull { it.getOrNull(c)?.let(::cellPlainLength) ?: 0 } ?: 0
        RichTableWidths.maxFor(maxOf(headerLen, bodyLen), longColumnMaxWidth)
    }

    val headers: List<@Composable () -> Unit> = table.header.mapIndexed { index, cell ->
        @Composable {
            RichTableCellContent(cell, table.alignments.getOrNull(index), FontWeight.SemiBold)
        }
    }
    val rows: List<List<@Composable () -> Unit>> = table.rows.map { row ->
        row.mapIndexed { index, cell ->
            @Composable {
                RichTableCellContent(cell, table.alignments.getOrNull(index), null)
            }
        }
    }

    DataTable(
        headers = headers,
        rows = rows,
        modifier = modifier,
        columnMinWidths = List(columnCount) { RichTableWidths.minWidth },
        columnMaxWidths = columnMaxWidths,
        columnAlignments = List(columnCount) { index ->
            table.alignments.getOrNull(index)?.toCellAlignment() ?: Alignment.CenterStart
        },
        bodyCellAlignment = { row, column ->
            table.rows.getOrNull(row)?.getOrNull(column)?.style?.textAlign?.toCellAlignment()
        },
        outerBorder = outerBorder,
        shape = shape,
    )
}

@Composable
private fun RichTableCellContent(cell: TableCell, columnAlign: TextAlign?, fontWeight: FontWeight?) {
    val columnStyle = TextStyle(fontWeight = fontWeight, textAlign = columnAlign ?: TextAlign.Unspecified)
    // 单元格自己的样式优先于列的对齐方式和表头的字重；列宽由内容决定，单元格在列内的对齐交给表格。
    MarkdownInlineContent(cell.content, style = columnStyle.merge(cell.style))
}

internal fun TextAlign.toCellAlignment(): Alignment? = when (this) {
    TextAlign.Unspecified -> null
    TextAlign.Center -> Alignment.Center
    TextAlign.End, TextAlign.Right -> Alignment.CenterEnd
    else -> Alignment.CenterStart
}
