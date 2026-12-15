package me.rerere.rikkahub.data.document

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import java.io.ByteArrayOutputStream

/**
 * RM3-097：用 Android 原生 [PdfDocument] 生成可打开的 PDF，不引入第三方 PDF 引擎。
 *
 * 只做文本排版：标题、段落、项目符号，按行测量后自动换页；中文字形由系统字体提供。
 * 这是设备能力，JVM 单测只覆盖输入块解析；真实页数与可打开性由仪器化用例用
 * [android.graphics.pdf.PdfRenderer] 验证。
 */
object AndroidPdfDocumentWriter {
    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 44f
    private const val TITLE_SIZE = 22f
    private const val HEADING_SIZE = 16f
    private const val BODY_SIZE = 11f
    private const val LINE_GAP = 4f

    fun write(title: String, markdown: String): ByteArray {
        val document = PdfDocument()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = BODY_SIZE
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val bold = Paint(paint).apply {
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        var pageNumber = 1
        var page = document.startPage(
            PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create(),
        )
        var canvas = page.canvas
        var y = MARGIN

        fun newPage() {
            document.finishPage(page)
            pageNumber++
            page = document.startPage(
                PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create(),
            )
            canvas = page.canvas
            y = MARGIN
        }

        fun ensure(height: Float) {
            if (y + height > PAGE_HEIGHT - MARGIN) newPage()
        }

        fun drawWrapped(text: String, size: Float, boldText: Boolean, indent: Float = 0f) {
            if (text.isBlank()) return
            val brush = (if (boldText) bold else paint).apply { textSize = size }
            val maxWidth = PAGE_WIDTH - MARGIN * 2 - indent
            val lineHeight = size + LINE_GAP
            var remaining = text.trim()
            while (remaining.isNotEmpty()) {
                ensure(lineHeight)
                val count = brush.breakText(remaining, true, maxWidth, null).coerceAtLeast(1)
                canvas.drawText(remaining.substring(0, count), MARGIN + indent, y + size, brush)
                y += lineHeight
                remaining = remaining.substring(count).trimStart()
            }
            y += 2f
        }

        if (title.isNotBlank()) drawWrapped(title, TITLE_SIZE, boldText = true)
        OfficeDocumentWriter.parseBlocks(markdown).forEach { block ->
            when (block.style) {
                OfficeDocumentWriter.Style.TITLE,
                OfficeDocumentWriter.Style.HEADING1,
                -> drawWrapped(block.text, HEADING_SIZE, boldText = true)
                OfficeDocumentWriter.Style.HEADING2 ->
                    drawWrapped(block.text, HEADING_SIZE - 2f, boldText = true)
                OfficeDocumentWriter.Style.BULLET ->
                    drawWrapped("• ${block.text}", BODY_SIZE, boldText = false, indent = 14f)
                OfficeDocumentWriter.Style.PARAGRAPH ->
                    drawWrapped(block.text, BODY_SIZE, boldText = false)
            }
        }

        document.finishPage(page)
        return ByteArrayOutputStream().use { output ->
            document.writeTo(output)
            document.close()
            output.toByteArray()
        }
    }
}