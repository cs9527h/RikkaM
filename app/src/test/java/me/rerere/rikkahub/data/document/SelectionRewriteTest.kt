package me.rerere.rikkahub.data.document

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectionRewriteTest {
    private fun auth(
        text: String,
        start: Int,
        end: Int,
        revision: Long = 3,
    ): SelectionAuthorization {
        val result = SelectionRewrite.authorize("doc", revision, text, start, end)
        assertTrue("expected authorization to succeed, got $result", result is SelectionAuthorizationResult.Authorized)
        return (result as SelectionAuthorizationResult.Authorized).authorization
    }

    @Test
    fun `apply only replaces the authorized range and keeps the rest byte for byte`() {
        val original = "第一段保持不变。\n第二段需要改写。\n第三段保持不变。"
        val start = original.indexOf("第二段")
        val end = start + "第二段需要改写。".length
        val authorization = auth(original, start, end)

        val result = SelectionRewrite.apply(original, authorization, "第二段已经更清楚了。")
        assertTrue(result is SelectionRewriteResult.Applied)
        result as SelectionRewriteResult.Applied
        assertEquals("第一段保持不变。\n第二段已经更清楚了。\n第三段保持不变。", result.text)
        assertEquals("第二段需要改写。", result.record.before)
        assertEquals("第二段已经更清楚了。", result.record.after)
        assertEquals(4, result.record.revisionAfter)
        assertEquals(SelectionRange(start, start + "第二段已经更清楚了。".length), result.record.rewrittenRange)
        assertEquals(original.substring(0, start), result.text.substring(0, start))
        assertEquals(original.substring(end), result.text.substring(result.record.rewrittenRange.end))
    }

    @Test
    fun `reversed selection is normalized like native text selection`() {
        val text = "abcdef"
        val authorization = auth(text, 4, 1)
        assertEquals(SelectionRange(1, 4), authorization.range)
        assertEquals("bcd", authorization.selectedText)
        val result = SelectionRewrite.apply(text, authorization, "X") as SelectionRewriteResult.Applied
        assertEquals("aXef", result.text)
    }

    @Test
    fun `rejects stale document after text changed or moved`() {
        val original = "hello world"
        val authorization = auth(original, 6, 11)

        val appended = SelectionRewrite.apply("$original!", authorization, "there")
        assertEquals(SelectionRewriteResult.Rejected(SelectionRewriteRejection.STALE_DOCUMENT), appended)

        val moved = SelectionRewrite.apply("xhello world", authorization, "there")
        assertEquals(SelectionRewriteResult.Rejected(SelectionRewriteRejection.STALE_DOCUMENT), moved)

        val editedSelection = SelectionRewrite.apply("hello there", authorization, "there")
        assertEquals(SelectionRewriteResult.Rejected(SelectionRewriteRejection.STALE_DOCUMENT), editedSelection)
    }

    @Test
    fun `rejects invalid ranges surrogate splits and blank content`() {
        val emoji = "a😀b"
        // 高代理项与低代理项之间切开
        val high = 1
        val low = 2
        assertEquals(
            SelectionAuthorizationResult.Rejected(SelectionRewriteRejection.SURROGATE_SPLIT),
            SelectionRewrite.authorize("doc", 0, emoji, 0, high + 1),
        )
        assertEquals(
            SelectionAuthorizationResult.Rejected(SelectionRewriteRejection.SURROGATE_SPLIT),
            SelectionRewrite.authorize("doc", 0, emoji, low, 4),
        )
        assertEquals(
            SelectionAuthorizationResult.Rejected(SelectionRewriteRejection.OUT_OF_BOUNDS),
            SelectionRewrite.authorize("doc", 0, emoji, 0, 5),
        )
        assertEquals(
            SelectionAuthorizationResult.Rejected(SelectionRewriteRejection.EMPTY_SELECTION),
            SelectionRewrite.authorize("doc", 0, emoji, 2, 2),
        )
        assertEquals(
            SelectionAuthorizationResult.Rejected(SelectionRewriteRejection.BLANK_SELECTION),
            SelectionRewrite.authorize("doc", 0, "a \n b", 1, 3),
        )
        assertEquals(
            SelectionAuthorizationResult.Rejected(SelectionRewriteRejection.INVALID_DOCUMENT),
            SelectionRewrite.authorize(" ", 0, emoji, 0, 1),
        )
        assertEquals(
            SelectionAuthorizationResult.Rejected(SelectionRewriteRejection.INVALID_DOCUMENT),
            SelectionRewrite.authorize("doc", -1, emoji, 0, 1),
        )
    }

    @Test
    fun `blank replacement is rejected instead of deleting the selection`() {
        val original = "keep me"
        val authorization = auth(original, 0, 4)
        val result = SelectionRewrite.apply(original, authorization, "   \n")
        assertEquals(SelectionRewriteResult.Rejected(SelectionRewriteRejection.BLANK_REPLACEMENT), result)
    }

    @Test
    fun `undo restores only the rewritten range even after edits elsewhere`() {
        val original = "A [old] B"
        val authorization = auth(original, 2, 7)
        val applied = SelectionRewrite.apply(original, authorization, "new long text") as SelectionRewriteResult.Applied

        val laterEdited = applied.text + " suffix"
        val undo = SelectionRewrite.undo(laterEdited, applied.record)
        assertTrue(undo is SelectionUndoResult.Restored)
        undo as SelectionUndoResult.Restored
        assertEquals("A [old] B suffix", undo.text)
        assertEquals(5, undo.revision)
    }

    @Test
    fun `undo refuses after the rewritten span was edited again`() {
        val original = "A [old] B"
        val authorization = auth(original, 2, 7)
        val applied = SelectionRewrite.apply(original, authorization, "new") as SelectionRewriteResult.Applied
        val changed = applied.text.replace("new", "edited")
        assertEquals(
            SelectionUndoResult.Rejected(SelectionRewriteRejection.STALE_REWRITE),
            SelectionRewrite.undo(changed, applied.record),
        )
    }

    @Test
    fun `prompt contains only selected fragment and instruction`() {
        val prompt = SelectionRewrite.buildSelectionRewritePrompt(
            selectedText = "被选中的一句话",
            instruction = "改得更简洁",
            locale = "Chinese",
        )
        assertTrue(prompt.contains("<selection>\n被选中的一句话\n</selection>"))
        assertTrue(prompt.contains("改得更简洁"))
        assertTrue(prompt.contains("Rewritten" .replace("Rewritten", "Rewrite")))
        assertTrue(prompt.endsWith("Chinese"))
    }

    @Test
    fun `normalizes model output fences but keeps inner code blocks`() {
        assertEquals("改写结果", SelectionRewrite.normalizeModelOutput("```text\n改写结果\n```"))
        assertEquals("改写结果", SelectionRewrite.normalizeModelOutput("  ```\n改写结果\n```  "))
        assertEquals("a\n```kotlin\nval x = 1\n```\nb", SelectionRewrite.normalizeModelOutput("a\n```kotlin\nval x = 1\n```\nb"))
        assertEquals("plain", SelectionRewrite.normalizeModelOutput("plain"))
    }
}