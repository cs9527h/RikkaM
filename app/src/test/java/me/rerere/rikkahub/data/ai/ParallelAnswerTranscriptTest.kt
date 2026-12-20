package me.rerere.rikkahub.data.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ParallelAnswerTranscriptTest {
    private fun branch(
        label: String = "GPT",
        modelId: String? = "openai/gpt-5",
        status: String = "COMPLETED",
        text: String = "答案",
        usageTokens: Int = 0,
        durationMs: Long = 0,
    ) = ParallelAnswerTranscript.Branch(label, modelId, status, text, usageTokens, durationMs)

    @Test
    fun titleUsesFirstNonBlankLineAndTruncates() {
        assertEquals("解释一下 QUIC", ParallelAnswerTranscript.title("\n  解释一下 QUIC\n第二行"))
        val long = "a".repeat(80)
        val title = ParallelAnswerTranscript.title(long, maxChars = 10)
        assertEquals(10, title.length)
        assertTrue(title.endsWith("…"))
        assertEquals("(并行回答)", ParallelAnswerTranscript.title("   "))
    }

    @Test
    fun failedAndCancelledBranchesSayWhyTheyAreEmpty() {
        val failed = ParallelAnswerTranscript.branchText(branch(status = "FAILED", text = ""))
        assertTrue(failed.contains("FAILED"))
        assertTrue(failed.contains("该分支失败"))

        val cancelled = ParallelAnswerTranscript.branchText(branch(status = "CANCELLED", text = "部分输出"))
        assertTrue(cancelled.contains("CANCELLED"))
        assertTrue(cancelled.contains("部分输出"))
    }

    @Test
    fun branchHeaderCarriesModelStatusDurationAndUsage() {
        val text = ParallelAnswerTranscript.branchText(
            branch(text = "正文", durationMs = 1500, usageTokens = 42)
        )
        assertTrue(text.startsWith("**GPT**"))
        assertTrue(text.contains("openai/gpt-5"))
        assertTrue(text.contains("COMPLETED"))
        assertTrue(text.contains("1.5s"))
        assertTrue(text.contains("42 tokens"))
        assertTrue(text.endsWith("正文"))
    }

    @Test
    fun markdownKeepsPromptAndEveryBranchOnce() {
        val markdown = ParallelAnswerTranscript.markdown(
            "为什么天是蓝的",
            listOf(
                branch(label = "A", text = "瑞利散射"),
                branch(label = "B", status = "FAILED", text = ""),
            ),
        )
        assertEquals(1, Regex("为什么天是蓝的").findAll(markdown).count())
        assertTrue(markdown.contains("> 为什么天是蓝的"))
        assertEquals(1, Regex("## A").findAll(markdown).count())
        assertEquals(1, Regex("## B").findAll(markdown).count())
        assertTrue(markdown.contains("瑞利散射"))
        assertTrue(markdown.contains("该分支失败"))
    }

    @Test
    fun saveableRequiresAtLeastOneBranchWithContent() {
        assertTrue(ParallelAnswerTranscript.saveable(listOf(branch(status = "FAILED", text = ""))).isEmpty())
        assertEquals(1, ParallelAnswerTranscript.saveable(listOf(branch(), branch(status = "CANCELLED", text = ""))).size)
        assertEquals("1/2", ParallelAnswerTranscript.summarize(listOf(branch(), branch(status = "FAILED", text = ""))))
    }

    @Test
    fun durationFormatsSubSecondSecondsAndMinutes() {
        assertEquals("120ms", ParallelAnswerTranscript.formatDuration(120))
        assertEquals("2.4s", ParallelAnswerTranscript.formatDuration(2400))
        assertEquals("1m05s", ParallelAnswerTranscript.formatDuration(65_000))
        assertFalse(ParallelAnswerTranscript.formatDuration(1000).contains("ms,"))
    }
}
