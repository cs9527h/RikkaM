package me.rerere.rikkahub.data.ai.tools.local

import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.document.AndroidPdfDocumentWriter
import me.rerere.rikkahub.data.document.OfficeDocumentWriter
import me.rerere.rikkahub.data.files.FilesManager

private const val MAX_DOCUMENT_BYTES = 20 * 1024 * 1024
private const val MAX_DOCUMENT_ROWS = 10_000
private const val MAX_MARKDOWN_CHARS = 8_000_000
private const val MAX_DOCUMENT_CELLS = 200_000

/**
 * RM3-097：把聊天里的结构化内容落成真实文件（DOCX/XLSX/PPTX/PDF），作为文档卡片返回。
 *
 * 文件写到应用私有 managed 目录，返回值是 content:// URI；聊天页的文档组件可以直接打开，
 * 用户也可以从文件页分享/导出。生成器只接受白名单格式，文件名为清洗后的固定扩展名。
 */
internal fun buildDocumentExportTool(filesManager: FilesManager): Tool = Tool(
    name = "create_document",
    description = """
        Create a real document file from Markdown or table data and attach it to the chat.
        Supported formats: docx, xlsx, pptx, pdf.
        - docx: headings (#, ##), bullets (-), paragraphs;
        - xlsx: rows (preferred) or a Markdown table in markdown;
        - pptx: each level-1 heading (#) becomes a slide; title is the cover;
        - pdf: text-only, A4, generated with the Android PDF engine.
        The tool returns a document part that the user can open or share. Use short titles.
    """.trimIndent().replace("\n", " "),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("format", buildJsonObject {
                    put("type", "string")
                    put("enum", buildJsonArray {
                        listOf("docx", "xlsx", "pptx", "pdf").forEach { add(it) }
                    })
                    put("description", "Output format.")
                })
                put("title", buildJsonObject {
                    put("type", "string")
                    put("description", "Document title, also used as the default file name.")
                })
                put("markdown", buildJsonObject {
                    put("type", "string")
                    put("description", "Body content in Markdown. Required unless rows is provided for xlsx.")
                })
                put("rows", buildJsonObject {
                    put("type", "array")
                    put("description", "Table rows for xlsx; each row is an array of cell strings.")
                    put("items", buildJsonObject {
                        put("type", "array")
                        put("items", buildJsonObject { put("type", "string") })
                    })
                })
                put("file_name", buildJsonObject {
                    put("type", "string")
                    put("description", "Optional file name without extension; unsafe characters are removed.")
                })
            },
            required = listOf("format", "title"),
        )
    },
    execute = {
        val params = it.jsonObject
        val format = params["format"]?.jsonPrimitive?.contentOrNull
            ?.trim()?.lowercase()
            ?: error("format is required")
        val title = params["title"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        require(title.isNotEmpty()) { "title is required" }
        val markdown = params["markdown"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val rows = params["rows"]?.jsonArray?.map { row ->
            row.jsonArray.map { cell -> cell.jsonPrimitive.contentOrNull.orEmpty() }
        }.orEmpty()
        require(markdown.length <= MAX_MARKDOWN_CHARS) { "markdown 超过 $MAX_MARKDOWN_CHARS 字符" }
        require(rows.size <= MAX_DOCUMENT_ROWS) { "表格行数超过上限 $MAX_DOCUMENT_ROWS" }
        require(rows.sumOf { it.size } <= MAX_DOCUMENT_CELLS) { "表格单元格超过上限 $MAX_DOCUMENT_CELLS" }
        require(markdown.isNotBlank() || rows.isNotEmpty()) { "markdown 或 rows 至少提供一个" }

        val (bytes, extension, mime) = when (format) {
            "docx" -> Triple(
                OfficeDocumentWriter.write(OfficeDocumentWriter.Format.DOCX, title, markdown),
                "docx",
                OfficeDocumentWriter.Format.DOCX.mimeType,
            )
            "xlsx" -> Triple(
                OfficeDocumentWriter.write(OfficeDocumentWriter.Format.XLSX, title, markdown, rows),
                "xlsx",
                OfficeDocumentWriter.Format.XLSX.mimeType,
            )
            "pptx" -> Triple(
                OfficeDocumentWriter.write(OfficeDocumentWriter.Format.PPTX, title, markdown),
                "pptx",
                OfficeDocumentWriter.Format.PPTX.mimeType,
            )
            "pdf" -> Triple(AndroidPdfDocumentWriter.write(title, markdown), "pdf", "application/pdf")
            else -> error("Unsupported format: $format")
        }
        require(bytes.size <= MAX_DOCUMENT_BYTES) { "生成文件超过 ${MAX_DOCUMENT_BYTES / 1024 / 1024} MB" }

        val displayName = safeDocumentName(params["file_name"]?.jsonPrimitive?.contentOrNull, title, extension)
        val uri = filesManager.createChatFilesByByteArrays(
            byteArrays = listOf(bytes),
            displayName = displayName,
            mimeType = mime,
        ).first()
        listOf(UIMessagePart.Document(url = uri.toString(), fileName = displayName, mime = mime))
    },
)

private fun safeDocumentName(requested: String?, title: String, extension: String): String =
    OfficeDocumentWriter.safeFileName(requested, title, extension)
