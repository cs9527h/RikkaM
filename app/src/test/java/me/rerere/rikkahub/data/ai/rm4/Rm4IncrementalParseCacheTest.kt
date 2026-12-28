package me.rerere.rikkahub.data.ai.rm4

import org.junit.Assert.assertEquals
import org.junit.Test

class Rm4IncrementalParseCacheTest {

    private val finalText = """
        下面是一个交互示例：

        ```rm4-ui
        {"title":"Cache","blocks":[
          {"type":"science_calc","id":"c","expression":"I = U/R","variables":[{"name":"U","label":"电压","min":1.0,"max":24.0,"default":12.0,"step":1.0},{"name":"R","label":"电阻","min":1.0,"max":20.0,"default":4.0,"step":1.0}]},
          {"type":"table","id":"t","columns":["量","值"],"rows":[["电流","3 A"]]}
        ]}
        ```

        后续补充说明：
        - 第一项：12 V
        - 第二项：3 A
    """.trimIndent()

    private fun segmentKey(segment: Rm4RichSegment): String = when (segment) {
        is Rm4RichSegment.Markdown -> "md|${segment.text}"
        is Rm4RichSegment.Component -> "comp|" + segment.document.blocks.joinToString(",") { it.normalizedType }
        is Rm4RichSegment.Invalid -> "inv|${segment.raw}"
    }

    private fun assertEqualsPrepared(expected: Rm4NativePrepared, actual: Rm4NativePrepared, label: String) {
        assertEquals("$label pending", expected.pending, actual.pending)
        assertEquals("$label segment count", expected.result.segments.size, actual.result.segments.size)
        expected.result.segments.zip(actual.result.segments).forEachIndexed { index, (e, a) ->
            assertEquals("$label segment[$index]", segmentKey(e), segmentKey(a))
        }
        assertEquals("$label errors", expected.result.errors, actual.result.errors)
    }

    @Test
    fun `streaming growing prefixes match native prepare at every step`() {
        Rm4IncrementalParseCache.clear()
        var end = 1
        while (end <= finalText.length) {
            val prefix = finalText.substring(0, end)
            val expected = Rm4NativeRichMedia.prepare(prefix, streaming = true)
            val actual = Rm4IncrementalParseCache.prepare(prefix, streaming = true)
            assertEqualsPrepared(expected, actual, "prefix $end")
            end += 12
        }
        val expectedFull = Rm4NativeRichMedia.prepare(finalText, streaming = true)
        val actualFull = Rm4IncrementalParseCache.prepare(finalText, streaming = true)
        assertEqualsPrepared(expectedFull, actualFull, "full streaming")
    }

    @Test
    fun `non-streaming prepare matches native prepare`() {
        Rm4IncrementalParseCache.clear()
        val expected = Rm4NativeRichMedia.prepare(finalText, streaming = false)
        val actual = Rm4IncrementalParseCache.prepare(finalText, streaming = false)
        assertEqualsPrepared(expected, actual, "non-streaming")
    }

    @Test
    fun `clear resets cache and it can be reused afterwards`() {
        Rm4IncrementalParseCache.clear()
        val firstPrefix = finalText.substring(0, 40)
        Rm4IncrementalParseCache.prepare(firstPrefix, streaming = true)
        Rm4IncrementalParseCache.clear()
        // 清空后再次逐步解析，结果仍与原生管线一致。
        var end = 1
        while (end <= finalText.length) {
            val prefix = finalText.substring(0, end)
            val expected = Rm4NativeRichMedia.prepare(prefix, streaming = true)
            val actual = Rm4IncrementalParseCache.prepare(prefix, streaming = true)
            assertEqualsPrepared(expected, actual, "after clear prefix $end")
            end += 15
        }
    }

    @Test
    fun `separate growing messages do not cross-contaminate`() {
        Rm4IncrementalParseCache.clear()
        val first = "第一条消息，纯文本说明。\n"
        val second = "第二条消息：\n```rm4-ui\n{\"type\":\"data_card\",\"items\":[{\"title\":\"温度\",\"text\":\"25 °C\"}]}\n```\n结束。"
        Rm4IncrementalParseCache.prepare(first, streaming = true)
        var end = 1
        while (end <= second.length) {
            val prefix = second.substring(0, end)
            val expected = Rm4NativeRichMedia.prepare(prefix, streaming = true)
            val actual = Rm4IncrementalParseCache.prepare(prefix, streaming = true)
            assertEqualsPrepared(expected, actual, "second message prefix $end")
            end += 12
        }
    }
}
