package me.rerere.rikkahub.data.document

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

/**
 * RM3-097：DOCX/XLSX/PPTX 必须是结构合法、能被 Office/LibreOffice 打开的 OOXML 包。
 *
 * 这里不只看字节非空：解开 ZIP、解析每个 XML、检查关键部件与文本。真实打开验证另由
 * `scripts/verify_office_documents.py` 调 LibreOffice 转 PDF 完成。
 */
class OfficeDocumentWriterTest {

    private fun entries(bytes: ByteArray): Map<String, ByteArray> {
        val result = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                result[entry.name] = zip.readBytes()
            }
        }
        return result
    }

    private fun parseXml(bytes: ByteArray) {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        factory.newDocumentBuilder().parse(ByteArrayInputStream(bytes))
    }

    @Test
    fun `docx contains valid document and heading styles`() {
        val bytes = OfficeDocumentWriter.write(
            OfficeDocumentWriter.Format.DOCX,
            "周报",
            "# 项目进展\n- 完成登录\n正文 <&> 特殊字符",
        )
        val files = entries(bytes)
        assertTrue(files.containsKey("[Content_Types].xml"))
        assertTrue(files.containsKey("_rels/.rels"))
        assertTrue(files.containsKey("word/document.xml"))
        assertTrue(files.containsKey("word/styles.xml"))
        files.values.forEach(::parseXml)

        val document = files.getValue("word/document.xml").toString(Charsets.UTF_8)
        assertTrue(document.contains("Heading1"))
        assertTrue(document.contains("项目进展"))
        assertTrue(document.contains("完成登录"))
        assertTrue(document.contains("正文 &lt;&amp;&gt; 特殊字符"))
        assertFalse(document.contains("\u0000"))
    }

    @Test
    fun `xlsx uses inline strings and column references`() {
        val bytes = OfficeDocumentWriter.write(
            OfficeDocumentWriter.Format.XLSX,
            "数据",
            "",
            rows = listOf(listOf("名称", "数量"), listOf("构建", "12"), listOf("失败", "0")),
        )
        val files = entries(bytes)
        assertTrue(files.containsKey("xl/workbook.xml"))
        assertTrue(files.containsKey("xl/worksheets/sheet1.xml"))
        files.values.forEach(::parseXml)

        val sheet = files.getValue("xl/worksheets/sheet1.xml").toString(Charsets.UTF_8)
        assertTrue(sheet.contains("r=\"A1\""))
        assertTrue(sheet.contains("r=\"B3\""))
        assertTrue(sheet.contains("t=\"inlineStr\""))
        assertTrue(sheet.contains("构建"))
        assertTrue(sheet.contains("12"))
    }

    @Test
    fun `pptx splits level one headings into slides`() {
        val bytes = OfficeDocumentWriter.write(
            OfficeDocumentWriter.Format.PPTX,
            "封面",
            "# 第一页\n- 要点一\n## 小节\n# 第二页\n- 要点二",
        )
        val files = entries(bytes)
        assertTrue(files.containsKey("ppt/presentation.xml"))
        assertTrue(files.containsKey("ppt/slides/slide3.xml"))
        assertTrue(files.containsKey("ppt/slideMasters/slideMaster1.xml"))
        assertTrue(files.containsKey("ppt/slideLayouts/slideLayout1.xml"))
        assertTrue(files.containsKey("ppt/theme/theme1.xml"))
        files.values.forEach(::parseXml)

        val cover = files.getValue("ppt/slides/slide1.xml").toString(Charsets.UTF_8)
        val first = files.getValue("ppt/slides/slide2.xml").toString(Charsets.UTF_8)
        val second = files.getValue("ppt/slides/slide3.xml").toString(Charsets.UTF_8)
        assertTrue(cover.contains("封面"))
        assertTrue(first.contains("第一页"))
        assertTrue(first.contains("要点一"))
        assertTrue(first.contains("小节"))
        assertTrue(second.contains("第二页"))
        assertTrue(second.contains("要点二"))
    }

    @Test
    fun `markdown table becomes spreadsheet rows`() {
        val bytes = OfficeDocumentWriter.write(
            OfficeDocumentWriter.Format.XLSX,
            "表",
            "| 名称 | 数量 |\n| --- | --- |\n| 构建 | 12 |",
        )
        val sheet = entries(bytes).getValue("xl/worksheets/sheet1.xml").toString(Charsets.UTF_8)
        assertTrue(sheet.contains("名称"))
        assertTrue(sheet.contains("构建"))
        assertTrue(sheet.contains("12"))
        assertFalse(sheet.contains("---"))
    }

    @Test
    fun `xml escaping and illegal controls are stripped`() {
        val escaped = OfficeDocumentWriter.xml("a<b>&\"'\u0000\u0008\u000B\u000C")
        assertEquals("a&lt;b&gt;&amp;&quot;&apos;", escaped)
    }

    @Test
    fun `file names cannot escape the document directory`() {
        assertEquals("report.docx", OfficeDocumentWriter.safeFileName("report.docx", "标题", "docx"))
        assertEquals("a b c.docx", OfficeDocumentWriter.safeFileName("../../a/b:c", "标题", "docx"))
        assertEquals("标题.pdf", OfficeDocumentWriter.safeFileName("", "标题", "pdf"))
        assertEquals("document.xlsx", OfficeDocumentWriter.safeFileName("...", "", "xlsx"))
        val long = OfficeDocumentWriter.safeFileName("x".repeat(200), "标题", "pptx")
        assertTrue(long.length <= 85)
        assertTrue(long.endsWith(".pptx"))
    }
}