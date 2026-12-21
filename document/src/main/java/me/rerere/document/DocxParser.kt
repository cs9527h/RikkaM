package me.rerere.document

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.InputStream
import java.util.concurrent.CancellationException
import java.util.zip.ZipInputStream

private data class ListInfo(
    val level: Int,
    val isNumbered: Boolean,
    val number: Int
)

private data class ParagraphProperties(
    val listInfo: ListInfo?,
    val headingLevel: Int
)

object DocxParser {
    fun parse(file: File, checkCancellation: () -> Unit = {}): String {
        return try {
            file.inputStream().use { fileInputStream ->
                ZipInputStream(fileInputStream).use { zipStream ->
                    var entry = zipStream.nextEntry
                    while (entry != null) {
                        checkCancellation()
                        if (entry.name == "word/document.xml") {
                            if (entry.size > DocumentLimits.MAX_XML_BYTES) {
                                return "Document content too large"
                            }
                            return parseDocumentXml(
                                LimitedInputStream(zipStream, DocumentLimits.MAX_XML_BYTES, checkCancellation),
                                checkCancellation,
                            )
                        }
                        entry = zipStream.nextEntry
                    }
                    "Unable to find document content in DOCX file"
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            "Error parsing DOCX file: ${e.message}"
        }
    }

    private fun parseDocumentXml(inputStream: InputStream, checkCancellation: () -> Unit): String {
        return try {
            val factory = XmlPullParserFactory.newInstance()
            factory.isNamespaceAware = true
            val parser = factory.newPullParser()
            parser.setInput(inputStream, "UTF-8")

            val result = StringBuilder()
            var inBody = false

            while (parser.eventType != XmlPullParser.END_DOCUMENT) {
                checkCancellation()
                if (result.length > DocumentLimits.MAX_OUTPUT_CHARS) {
                    return result.append("\n[truncated]").toString()
                }
                when (parser.eventType) {
                    XmlPullParser.START_TAG -> {
                        when (parser.name) {
                            "body" -> inBody = true
                            "p" -> if (inBody) processParagraph(parser, result, checkCancellation)
                            "tbl" -> if (inBody) processTable(parser, result, checkCancellation)
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        if (parser.name == "body") inBody = false
                    }
                }
                parser.nextChecked(checkCancellation)
            }

            result.toString().trim()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            "Error parsing document XML: ${e.message}"
        }
    }

    private fun processParagraph(parser: XmlPullParser, result: StringBuilder, checkCancellation: () -> Unit) {
        val paragraphStartDepth = parser.depth
        val paragraphContent = StringBuilder()
        var listInfo: ListInfo? = null
        var headingLevel = 0

        while (parser.nextChecked(checkCancellation) != XmlPullParser.END_DOCUMENT) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "r" -> extractRunText(parser, paragraphContent, checkCancellation)
                        "pPr" -> {
                            val props = extractParagraphProperties(parser, checkCancellation)
                            listInfo = props.listInfo
                            headingLevel = props.headingLevel
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "p" && parser.depth == paragraphStartDepth) {
                        break
                    }
                }
            }
        }

        val paragraphText = paragraphContent.toString().trim()
        if (paragraphText.isNotBlank()) {
            when {
                listInfo != null -> {
                    val indent = "  ".repeat(listInfo.level)
                    val marker = if (listInfo.isNumbered) "${listInfo.number}. " else "- "
                    result.append("$indent$marker$paragraphText\n")
                }
                headingLevel > 0 -> {
                    val headingPrefix = "#".repeat(headingLevel)
                    result.append("$headingPrefix $paragraphText\n\n")
                }
                else -> {
                    result.append("$paragraphText\n\n")
                }
            }
        }
    }

    private fun extractRunText(parser: XmlPullParser, result: StringBuilder, checkCancellation: () -> Unit) {
        val runStartDepth = parser.depth
        var isBold = false
        var isItalic = false

        while (parser.nextChecked(checkCancellation) != XmlPullParser.END_DOCUMENT) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "rPr" -> {
                            val formatting = extractFormatting(parser, checkCancellation)
                            isBold = formatting.first
                            isItalic = formatting.second
                        }
                        "t" -> {
                            checkCancellation()
                            parser.next()
                            if (parser.eventType == XmlPullParser.TEXT) {
                                var text = parser.text ?: ""

                                // Apply markdown formatting
                                text = when {
                                    isBold && isItalic -> "***$text***"
                                    isBold -> "**$text**"
                                    isItalic -> "*$text*"
                                    else -> text
                                }

                                result.append(text)
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "r" && parser.depth == runStartDepth) {
                        break
                    }
                }
            }
        }
    }

    private fun extractFormatting(parser: XmlPullParser, checkCancellation: () -> Unit): Pair<Boolean, Boolean> {
        val rPrStartDepth = parser.depth
        var isBold = false
        var isItalic = false

        while (parser.nextChecked(checkCancellation) != XmlPullParser.END_DOCUMENT) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "b" -> isBold = true
                        "i" -> isItalic = true
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "rPr" && parser.depth == rPrStartDepth) {
                        break
                    }
                }
            }
        }

        return Pair(isBold, isItalic)
    }

    private fun processTable(parser: XmlPullParser, result: StringBuilder, checkCancellation: () -> Unit) {
        val tableStartDepth = parser.depth
        val rows = mutableListOf<List<String>>()

        while (parser.nextChecked(checkCancellation) != XmlPullParser.END_DOCUMENT) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> {
                    if (parser.name == "tr") {
                        val cells = extractTableRow(parser, checkCancellation)
                        if (cells.isNotEmpty()) {
                            rows.add(cells)
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "tbl" && parser.depth == tableStartDepth) {
                        break
                    }
                }
            }
        }

        // Convert to markdown table
        if (rows.isNotEmpty()) {
            val maxCols = rows.maxOfOrNull { it.size } ?: 0

            // Add table rows
            for ((index, row) in rows.withIndex()) {
                result.append("| ")
                for (colIndex in 0 until maxCols) {
                    val cellContent = if (colIndex < row.size) row[colIndex] else ""
                    result.append("$cellContent | ")
                }
                result.append("\n")

                // Add separator after first row (header)
                if (index == 0) {
                    result.append("| ")
                    repeat(maxCols) {
                        result.append("--- | ")
                    }
                    result.append("\n")
                }
            }
        }
        result.append("\n")
    }

    private fun extractTableRow(parser: XmlPullParser, checkCancellation: () -> Unit): List<String> {
        val rowStartDepth = parser.depth
        val cells = mutableListOf<String>()

        while (parser.nextChecked(checkCancellation) != XmlPullParser.END_DOCUMENT) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> {
                    if (parser.name == "tc") {
                        val cellText = extractCellText(parser, checkCancellation)
                        cells.add(cellText)
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "tr" && parser.depth == rowStartDepth) {
                        break
                    }
                }
            }
        }

        return cells
    }

    private fun extractCellText(parser: XmlPullParser, checkCancellation: () -> Unit): String {
        val cellStartDepth = parser.depth
        val result = StringBuilder()

        while (parser.nextChecked(checkCancellation) != XmlPullParser.END_DOCUMENT) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> {
                    if (parser.name == "p") {
                        val paragraphText = extractCellParagraphText(parser, checkCancellation)
                        if (paragraphText.isNotBlank()) {
                            if (result.isNotEmpty()) {
                                result.append(" ")
                            }
                            result.append(paragraphText)
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "tc" && parser.depth == cellStartDepth) {
                        break
                    }
                }
            }
        }

        return result.toString().trim()
    }

    private fun extractCellParagraphText(parser: XmlPullParser, checkCancellation: () -> Unit): String {
        val paragraphStartDepth = parser.depth
        val result = StringBuilder()

        while (parser.nextChecked(checkCancellation) != XmlPullParser.END_DOCUMENT) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> {
                    if (parser.name == "r") {
                        extractRunText(parser, result, checkCancellation)
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "p" && parser.depth == paragraphStartDepth) {
                        break
                    }
                }
            }
        }

        return result.toString().trim()
    }

    private fun extractParagraphProperties(parser: XmlPullParser, checkCancellation: () -> Unit): ParagraphProperties {
        val pPrStartDepth = parser.depth
        var listLevel = 0
        var isNumbered = false
        var headingLevel = 0

        while (parser.nextChecked(checkCancellation) != XmlPullParser.END_DOCUMENT) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "pStyle" -> {
                            val styleVal = parser.getAttributeValue(null, "val")
                            if (styleVal?.startsWith("Heading") == true || styleVal?.startsWith("heading") == true) {
                                headingLevel = (styleVal.lastOrNull()?.digitToIntOrNull() ?: 1).coerceIn(1, 6)
                            }
                        }
                        "numPr" -> {
                            val numPrStartDepth = parser.depth
                            while (parser.nextChecked(checkCancellation) != XmlPullParser.END_DOCUMENT) {
                                when (parser.eventType) {
                                    XmlPullParser.START_TAG -> when (parser.name) {
                                        // ilvl 直接来自文档，必须限幅：畸形文档写 100000 会让 "  ".repeat() 撑爆内存。
                                        "ilvl" -> listLevel =
                                            (parser.getAttributeValue(null, "val")?.toIntOrNull() ?: 0).coerceIn(0, 8)
                                        "numId" -> isNumbered = parser.getAttributeValue(null, "val") != null
                                    }
                                    XmlPullParser.END_TAG -> {
                                        if (parser.name == "numPr" && parser.depth == numPrStartDepth) break
                                    }
                                }
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "pPr" && parser.depth == pPrStartDepth) {
                        break
                    }
                }
            }
        }

        val listInfo = if (listLevel > 0 || isNumbered) {
            ListInfo(level = listLevel, isNumbered = isNumbered, number = 1)
        } else {
            null
        }

        return ParagraphProperties(listInfo = listInfo, headingLevel = headingLevel)
    }
}

private fun XmlPullParser.nextChecked(checkCancellation: () -> Unit): Int {
    checkCancellation()
    return next()
}
