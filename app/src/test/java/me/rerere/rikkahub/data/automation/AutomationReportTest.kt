package me.rerere.rikkahub.data.automation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomationReportTest {
    @Test
    fun `hosts are normalized from urls domains and noise`() {
        assertEquals(
            listOf("example.com", "news.ycombinator.com"),
            AutomationReportPolicy.normalizeHosts("https://www.Example.com/a?b=1, news.ycombinator.com，not-a-host"),
        )
    }

    @Test
    fun `citations are extracted without trailing punctuation`() {
        assertEquals(
            listOf("example.com", "other.org"),
            AutomationReportPolicy.hostsIn("见 https://www.example.com/a。以及（https://other.org/x）"),
        )
    }

    @Test
    fun `default config leaves the prompt untouched`() {
        assertEquals("查一下今天的新闻", AutomationReportPolicy.composePrompt("查一下今天的新闻", AutomationReportConfig()))
    }

    @Test
    fun `template and whitelist are appended as explicit rules`() {
        val prompt = AutomationReportPolicy.composePrompt(
            "汇总 AI 新闻",
            AutomationReportConfig(
                summaryTemplate = "## 摘要\n- 结论\n- 来源",
                allowedHosts = listOf("example.com"),
                requireCitations = true,
            ),
        )
        assertTrue(prompt.startsWith("汇总 AI 新闻"))
        assertTrue(prompt.contains("来源白名单：example.com"))
        assertTrue(prompt.contains("## 摘要"))
        assertTrue(prompt.contains("必须给出至少一个 http/https 来源链接"))
    }

    @Test
    fun `citation check rejects missing and off-whitelist sources`() {
        val required = AutomationReportConfig(allowedHosts = listOf("example.com"), requireCitations = true)
        assertNull(AutomationReportPolicy.verify("https://example.com/a", required))
        assertNull(AutomationReportPolicy.verify("https://news.example.com/a", required))
        assertEquals("回答未给出可核验的来源链接", AutomationReportPolicy.verify("没有链接", required))
        assertEquals("没有返回内容，无法核验来源", AutomationReportPolicy.verify(" ", required))
        assertEquals("来源不在白名单：evil.com", AutomationReportPolicy.verify("https://evil.com/x", required))
        assertNull(
            AutomationReportPolicy.verify(
                "anything",
                AutomationReportConfig(requireCitations = false, allowedHosts = listOf("example.com")),
            ),
        )
    }
}
