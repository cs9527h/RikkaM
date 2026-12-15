package me.rerere.rikkahub.data.document

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory

/**
 * RM3-097 真机部分：PDF 必须能被系统 [PdfRenderer] 打开并渲染出非空页面；
 * DOCX/XLSX/PPTX 写到真实文件系统后 ZIP 完整、每个 XML 部件可解析。
 */
@RunWith(AndroidJUnit4::class)
class DocumentExportInstrumentedTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var dir: File

    @Before
    fun setUp() {
        dir = File(context.cacheDir, "document-export-it-${System.nanoTime()}").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    @Test
    fun pdfIsReadableBySystemRenderer() {
        val body = buildString {
            appendLine("# 项目周报")
            repeat(80) { appendLine("第 ${it + 1} 行：登录、同步与导出链路的验证记录。") }
        }
        val file = File(dir, "report.pdf")
        FileOutputStream(file).use { it.write(AndroidPdfDocumentWriter.write("Rikkahub-M 周报", body)) }
        assertTrue("PDF 不能为空", file.length() > 1_000)

        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                assertTrue("长文必须自动分页", renderer.pageCount >= 2)
                renderer.openPage(0).use { page ->
                    val bitmap = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    val pixels = IntArray(bitmap.width * bitmap.height)
                    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                    assertTrue("PDF 第一页没有渲染出任何墨迹", pixels.any { it != Color.WHITE })
                    bitmap.recycle()
                }
            }
        }
    }

    @Test
    fun officePackagesAreCompleteOnDisk() {
        val samples = mapOf(
            OfficeDocumentWriter.Format.DOCX to OfficeDocumentWriter.write(
                OfficeDocumentWriter.Format.DOCX,
                "周报",
                "# 进展\n- 完成登录",
            ),
            OfficeDocumentWriter.Format.XLSX to OfficeDocumentWriter.write(
                OfficeDocumentWriter.Format.XLSX,
                "数据",
                "",
                rows = listOf(listOf("名称", "数量"), listOf("构建", "12")),
            ),
            OfficeDocumentWriter.Format.PPTX to OfficeDocumentWriter.write(
                OfficeDocumentWriter.Format.PPTX,
                "封面",
                "# 第一页\n- 要点",
            ),
        )
        samples.forEach { (format, bytes) ->
            val file = File(dir, "sample.${format.extension}")
            file.writeBytes(bytes)
            assertTrue("${format.extension} 文件过小", file.length() > 500)
            ZipFile(file).use { zip ->
                val names = zip.entries().asSequence().map { it.name }.toSet()
                assertTrue("${format.extension} 缺少 [Content_Types].xml", "[Content_Types].xml" in names)
                assertTrue("${format.extension} 缺少根关系", "_rels/.rels" in names)
                val xmlEntries = names.filter { it.endsWith(".xml") || it.endsWith(".rels") }
                assertTrue(xmlEntries.isNotEmpty())
                val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
                xmlEntries.forEach { name ->
                    zip.getInputStream(zip.getEntry(name)!!).use { input ->
                        factory.newDocumentBuilder().parse(input)
                    }
                }
            }
        }
    }
}