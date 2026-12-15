package me.rerere.rikkahub.data.document

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * RM3-097：把模型产出的 Markdown/表格写成真正的 Office Open XML 文件。
 *
 * 只做「能打开、内容正确」的最小包，不引入第三方 Office 库：
 * - DOCX：标题/正文段落，标题使用 Heading1/Heading2 样式；
 * - XLSX：单表、内联字符串，避免 sharedStrings 的额外索引；
 * - PPTX：每个一级标题一页，正文按行拆成项目符号。
 *
 * 所有文本先做 XML 转义并剔除 XML 1.0 不允许的控制字符；ZIP 内路径固定，不接受外部文件名，
 * 因此不存在路径穿越。生成结果由调用方写入应用私有目录，再通过系统分享/打开。
 */
object OfficeDocumentWriter {
    enum class Format(val extension: String, val mimeType: String) {
        DOCX(
            "docx",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        ),
        XLSX(
            "xlsx",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        ),
        PPTX(
            "pptx",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        ),
    }

    data class Block(val style: Style, val text: String)

    enum class Style { TITLE, HEADING1, HEADING2, BULLET, PARAGRAPH }

    fun write(
        format: Format,
        title: String,
        markdown: String,
        rows: List<List<String>> = emptyList(),
    ): ByteArray = when (format) {
        Format.DOCX -> docx(title, parseBlocks(markdown))
        Format.XLSX -> xlsx(title, if (rows.isNotEmpty()) rows else tableRows(markdown))
        Format.PPTX -> pptx(title, slides(title, markdown))
    }

    /** 文件名只保留一层：去掉目录分隔符、控制字符与 Windows 保留字符，统一补扩展名。 */
    fun safeFileName(requested: String?, title: String, extension: String): String {
        val base = requested?.takeIf { it.isNotBlank() } ?: title
        val cleaned = base
            .replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .replace(Regex("^[. ]+"), "")
            .trimEnd('.')
            .take(80)
            .ifBlank { "document" }
        return if (cleaned.endsWith(".$extension", ignoreCase = true)) cleaned else "$cleaned.$extension"
    }

    /** 把 Markdown 的常见结构映射成三种文档都能用的块序列。 */
    fun parseBlocks(markdown: String): List<Block> = buildList {
        markdown.lineSequence().forEach { raw ->
            val line = raw.trimEnd()
            when {
                line.isBlank() -> Unit
                line.startsWith("### ") -> add(Block(Style.HEADING2, line.removePrefix("### ").trim()))
                line.startsWith("## ") -> add(Block(Style.HEADING2, line.removePrefix("## ").trim()))
                line.startsWith("# ") -> add(Block(Style.HEADING1, line.removePrefix("# ").trim()))
                line.startsWith("- ") || line.startsWith("* ") ->
                    add(Block(Style.BULLET, line.drop(2).trim()))
                else -> add(Block(Style.PARAGRAPH, line.trim()))
            }
        }
    }

    /** 解析 Markdown 表格；没有表格时按每行一列放到 XLSX，保证空内容也能生成文件。 */
    private fun tableRows(markdown: String): List<List<String>> {
        val table = markdown.lineSequence()
            .map { it.trim() }
            .filter { it.startsWith("|") && it.endsWith("|") }
            .map { line ->
                line.trim('|').split('|').map { it.trim() }
            }
            .filterNot { row -> row.all { it.matches(Regex(":?-{3,}:?")) } }
            .toList()
        if (table.isNotEmpty()) return table
        return markdown.lineSequence()
            .filter { it.isNotBlank() }
            .map { listOf(it.trim()) }
            .toList()
            .ifEmpty { listOf(listOf("")) }
    }

    private data class Slide(val title: String, val lines: List<String>)

    private fun slides(title: String, markdown: String): List<Slide> = buildList {
        val blocks = parseBlocks(markdown)
        var currentTitle = title.ifBlank { "演示文稿" }
        var current = mutableListOf<String>()
        fun flush() {
            if (current.isNotEmpty() || isEmpty()) add(Slide(currentTitle, current.toList()))
            current = mutableListOf()
        }
        blocks.forEach { block ->
            if (block.style == Style.HEADING1) {
                flush()
                currentTitle = block.text
            } else {
                current.add(block.text)
            }
        }
        flush()
    }.ifEmpty { listOf(Slide(title.ifBlank { "演示文稿" }, emptyList())) }

    // ---------------------------------------------------------------- DOCX

    private fun docx(title: String, blocks: List<Block>): ByteArray {
        val body = StringBuilder()
        if (title.isNotBlank()) body.append(paragraph("Title", title))
        blocks.forEach { block ->
            val style = when (block.style) {
                Style.TITLE -> "Title"
                Style.HEADING1 -> "Heading1"
                Style.HEADING2 -> "Heading2"
                Style.BULLET -> "ListParagraph"
                Style.PARAGRAPH -> "Normal"
            }
            val text = if (block.style == Style.BULLET) "• ${block.text}" else block.text
            body.append(paragraph(style, text))
        }
        val document = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>$body<w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440"/></w:sectPr></w:body></w:document>"""
        return zip(
            mapOf(
                "[Content_Types].xml" to contentTypesDocx(),
                "_rels/.rels" to rootRels("word/document.xml"),
                "word/document.xml" to document,
                "word/styles.xml" to stylesXml(),
            ),
        )
    }

    private fun paragraph(style: String, text: String): String =
        """<w:p><w:pPr><w:pStyle w:val="$style"/></w:pPr><w:r><w:t xml:space="preserve">${xml(text)}</w:t></w:r></w:p>"""

    private fun contentTypesDocx() = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/><Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/></Types>"""

    private fun stylesXml() = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
<w:style w:type="paragraph" w:default="1" w:styleId="Normal"><w:name w:val="Normal"/><w:rPr><w:sz w:val="22"/></w:rPr></w:style>
<w:style w:type="paragraph" w:styleId="Title"><w:name w:val="Title"/><w:basedOn w:val="Normal"/><w:pPr><w:spacing w:after="240"/></w:pPr><w:rPr><w:b/><w:sz w:val="40"/></w:rPr></w:style>
<w:style w:type="paragraph" w:styleId="Heading1"><w:name w:val="heading 1"/><w:basedOn w:val="Normal"/><w:pPr><w:spacing w:before="240" w:after="120"/><w:outlineLvl w:val="0"/></w:pPr><w:rPr><w:b/><w:sz w:val="32"/></w:rPr></w:style>
<w:style w:type="paragraph" w:styleId="Heading2"><w:name w:val="heading 2"/><w:basedOn w:val="Normal"/><w:pPr><w:spacing w:before="200" w:after="80"/><w:outlineLvl w:val="1"/></w:pPr><w:rPr><w:b/><w:sz w:val="26"/></w:rPr></w:style>
<w:style w:type="paragraph" w:styleId="ListParagraph"><w:name w:val="List Paragraph"/><w:basedOn w:val="Normal"/><w:pPr><w:ind w:left="420"/></w:pPr></w:style>
</w:styles>"""

    private fun rootRels(target: String) = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="$target"/></Relationships>"""

    // ---------------------------------------------------------------- XLSX

    private fun xlsx(title: String, rows: List<List<String>>): ByteArray {
        val width = rows.maxOfOrNull { it.size } ?: 1
        val sheet = StringBuilder()
        rows.forEachIndexed { rowIndex, row ->
            sheet.append("<row r=\"${rowIndex + 1}\">")
            (0 until width).forEach { column ->
                val ref = columnName(column) + (rowIndex + 1)
                sheet.append("<c r=\"$ref\" t=\"inlineStr\"><is><t xml:space=\"preserve\">")
                    .append(xml(row.getOrElse(column) { "" }))
                    .append("</t></is></c>")
            }
            sheet.append("</row>")
        }
        val worksheet = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>$sheet</sheetData></worksheet>"""
        val workbook = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="${xml(sheetName(title))}" sheetId="1" r:id="rId1"/></sheets></workbook>"""
        val workbookRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/></Relationships>"""
        val contentTypes = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/></Types>"""
        return zip(
            mapOf(
                "[Content_Types].xml" to contentTypes,
                "_rels/.rels" to rootRels("xl/workbook.xml"),
                "xl/workbook.xml" to workbook,
                "xl/_rels/workbook.xml.rels" to workbookRels,
                "xl/worksheets/sheet1.xml" to worksheet,
            ),
        )
    }

    private fun sheetName(title: String): String =
        title.ifBlank { "Sheet1" }.replace(Regex("[\\\\/?*\\[\\]:]"), " ").take(31).ifBlank { "Sheet1" }

    private fun columnName(index: Int): String {
        var value = index + 1
        val builder = StringBuilder()
        while (value > 0) {
            val remainder = (value - 1) % 26
            builder.append(('A'.code + remainder).toChar())
            value = (value - 1) / 26
        }
        return builder.reverse().toString()
    }

    // ---------------------------------------------------------------- PPTX

    private fun pptx(title: String, slides: List<Slide>): ByteArray {
        val entries = linkedMapOf<String, String>()
        entries["[Content_Types].xml"] = contentTypesPptx(slides.size)
        entries["_rels/.rels"] = rootRels("ppt/presentation.xml")
        entries["ppt/presentation.xml"] = presentationXml(slides.size)
        entries["ppt/_rels/presentation.xml.rels"] = presentationRels(slides.size)
        entries["ppt/slideMasters/slideMaster1.xml"] = slideMasterXml()
        entries["ppt/slideMasters/_rels/slideMaster1.xml.rels"] = slideMasterRels()
        entries["ppt/slideLayouts/slideLayout1.xml"] = slideLayoutXml()
        entries["ppt/slideLayouts/_rels/slideLayout1.xml.rels"] = slideLayoutRels()
        entries["ppt/theme/theme1.xml"] = themeXml()
        slides.forEachIndexed { index, slide ->
            entries["ppt/slides/slide${index + 1}.xml"] = slideXml(index + 1, slide)
            entries["ppt/slides/_rels/slide${index + 1}.xml.rels"] = slideRels()
        }
        val byteEntries = entries.mapValues { it.value.toByteArray(Charsets.UTF_8) }
        return zipBytes(byteEntries)
    }

    private fun contentTypesPptx(slideCount: Int): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""")
        append("""<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""")
        append("""<Default Extension="xml" ContentType="application/xml"/>""")
        append("""<Override PartName="/ppt/presentation.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml"/>""")
        append("""<Override PartName="/ppt/slideMasters/slideMaster1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slideMaster+xml"/>""")
        append("""<Override PartName="/ppt/slideLayouts/slideLayout1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slideLayout+xml"/>""")
        append("""<Override PartName="/ppt/theme/theme1.xml" ContentType="application/vnd.openxmlformats-officedocument.theme+xml"/>""")
        (1..slideCount).forEach {
            append("""<Override PartName="/ppt/slides/slide$it.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slide+xml"/>""")
        }
        append("</Types>")
    }

    private fun presentationXml(slideCount: Int): String {
        val ids = (1..slideCount).joinToString("") { """<p:sldId id="${255 + it}" r:id="rId${it + 1}"/>""" }
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:presentation xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><p:sldMasterIdLst><p:sldMasterId id="2147483648" r:id="rId1"/></p:sldMasterIdLst><p:sldIdLst>$ids</p:sldIdLst><p:sldSz cx="12192000" cy="6858000"/><p:notesSz cx="6858000" cy="9144000"/></p:presentation>"""
    }

    private fun presentationRels(slideCount: Int): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
        append("""<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideMaster" Target="slideMasters/slideMaster1.xml"/>""")
        (1..slideCount).forEach {
            append("""<Relationship Id="rId${it + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide" Target="slides/slide$it.xml"/>""")
        }
        append("""<Relationship Id="rId${slideCount + 2}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/theme" Target="theme/theme1.xml"/>""")
        append("</Relationships>")
    }

    private fun slideMasterXml() = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sldMaster xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><p:cSld><p:bg><p:bgPr><a:solidFill><a:srgbClr val="FFFFFF"/></a:solidFill><a:effectLst/></p:bgPr></p:bg><p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="0" cy="0"/><a:chOff x="0" y="0"/><a:chExt cx="0" cy="0"/></a:xfrm></p:grpSpPr></p:spTree></p:cSld><p:clrMap bg1="lt1" tx1="dk1" bg2="lt2" tx2="dk2" accent1="accent1" accent2="accent2" accent3="accent3" accent4="accent4" accent5="accent5" accent6="accent6" hlink="hlink" folHlink="folHlink"/><p:sldLayoutIdLst><p:sldLayoutId id="2147483649" r:id="rId1"/></p:sldLayoutIdLst></p:sldMaster>"""

    private fun slideMasterRels() = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideLayout" Target="../slideLayouts/slideLayout1.xml"/><Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/theme" Target="../theme/theme1.xml"/></Relationships>"""

    private fun slideLayoutXml() = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sldLayout xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" type="blank" preserve="1"><p:cSld name="Blank"><p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="0" cy="0"/><a:chOff x="0" y="0"/><a:chExt cx="0" cy="0"/></a:xfrm></p:grpSpPr></p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sldLayout>"""

    private fun slideLayoutRels() = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideMaster" Target="../slideMasters/slideMaster1.xml"/></Relationships>"""

    private fun slideRels() = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideLayout" Target="../slideLayouts/slideLayout1.xml"/></Relationships>"""

    private fun slideXml(index: Int, slide: Slide): String {
        val titleShape = textShape(
            id = 2,
            name = "Title $index",
            x = 838200,
            y = 365125,
            width = 10515600,
            height = 1325563,
            text = slide.title,
            size = 3200,
            bold = true,
        )
        val bodyShape = if (slide.lines.isEmpty()) {
            ""
        } else {
            textShape(
                id = 3,
                name = "Body $index",
                x = 838200,
                y = 1825625,
                width = 10515600,
                height = 4351338,
                text = slide.lines.joinToString("\n") { "• $it" },
                size = 1800,
                bold = false,
            )
        }
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><p:cSld><p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="0" cy="0"/><a:chOff x="0" y="0"/><a:chExt cx="0" cy="0"/></a:xfrm></p:grpSpPr>$titleShape$bodyShape</p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sld>"""
    }

    private fun textShape(
        id: Int,
        name: String,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        text: String,
        size: Int,
        bold: Boolean,
    ): String {
        val boldAttr = if (bold) " b=\"1\"" else ""
        val paragraphs = text.split('\n').joinToString("") { line ->
            """<a:p><a:r><a:rPr lang="zh-CN" sz="$size"$boldAttr/><a:t>${xml(line)}</a:t></a:r><a:endParaRPr lang="zh-CN" sz="$size"/></a:p>"""
        }
        return """<p:sp><p:nvSpPr><p:cNvPr id="$id" name="${xml(name)}"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr><p:spPr><a:xfrm><a:off x="$x" y="$y"/><a:ext cx="$width" cy="$height"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></p:spPr><p:txBody><a:bodyPr wrap="square"/><a:lstStyle/>$paragraphs</p:txBody></p:sp>"""
    }

    private fun themeXml() = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<a:theme xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" name="Office"><a:themeElements><a:clrScheme name="Office"><a:dk1><a:sysClr val="windowText" lastClr="000000"/></a:dk1><a:lt1><a:sysClr val="window" lastClr="FFFFFF"/></a:lt1><a:dk2><a:srgbClr val="1F497D"/></a:dk2><a:lt2><a:srgbClr val="EEECE1"/></a:lt2><a:accent1><a:srgbClr val="4F81BD"/></a:accent1><a:accent2><a:srgbClr val="C0504D"/></a:accent2><a:accent3><a:srgbClr val="9BBB59"/></a:accent3><a:accent4><a:srgbClr val="8064A2"/></a:accent4><a:accent5><a:srgbClr val="4BACC6"/></a:accent5><a:accent6><a:srgbClr val="F79646"/></a:accent6><a:hlink><a:srgbClr val="0000FF"/></a:hlink><a:folHlink><a:srgbClr val="800080"/></a:folHlink></a:clrScheme><a:fontScheme name="Office"><a:majorFont><a:latin typeface="Calibri"/><a:ea typeface=""/><a:cs typeface=""/></a:majorFont><a:minorFont><a:latin typeface="Calibri"/><a:ea typeface=""/><a:cs typeface=""/></a:minorFont></a:fontScheme><a:fmtScheme name="Office"><a:fillStyleLst><a:solidFill><a:schemeClr val="phClr"/></a:solidFill></a:fillStyleLst><a:lnStyleLst><a:ln w="9525" cap="flat" cmpd="sng" algn="ctr"><a:solidFill><a:schemeClr val="phClr"/></a:solidFill><a:prstDash val="solid"/></a:ln></a:lnStyleLst><a:effectStyleLst><a:effectStyle><a:effectLst/></a:effectStyle></a:effectStyleLst><a:bgFillStyleLst><a:solidFill><a:schemeClr val="phClr"/></a:solidFill></a:bgFillStyleLst></a:fmtScheme></a:themeElements></a:theme>"""

    // ---------------------------------------------------------------- helpers

    private fun zip(entries: Map<String, String>): ByteArray =
        zipBytes(entries.mapValues { it.value.toByteArray(Charsets.UTF_8) })

    private fun zipBytes(entries: Map<String, ByteArray>): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            entries.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return output.toByteArray()
    }

    /** XML 1.0 不允许 0x00-0x08、0x0B、0x0C、0x0E-0x1F；网页/模型输出里偶尔会带。 */
    internal fun xml(raw: String): String {
        val cleaned = buildString(raw.length) {
            raw.forEach { char ->
                when {
                    char == '\t' || char == '\n' || char == '\r' -> append(char)
                    char.code < 0x20 -> Unit
                    else -> append(char)
                }
            }
        }
        return cleaned
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
    }
}