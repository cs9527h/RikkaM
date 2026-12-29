package me.rerere.rikkahub.data.db.fts

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** FTS 索引损坏判定：quick_check 只报 FTS5 索引问题时才允许删表重建（#2479）。 */
class MessageIndexCorruptionClassifyTest {

    @Test
    fun `ok report is treated as healthy`() {
        assertTrue(isOnlyIndexBroken(listOf("ok")))
    }

    @Test
    fun `only FTS inverted index problems are allowed to reset`() {
        assertTrue(
            isOnlyIndexBroken(
                listOf("malformed inverted index for FTS5 table main.message_fts")
            )
        )
    }

    @Test
    fun `mixed ok and index problems are allowed to reset`() {
        assertTrue(
            isOnlyIndexBroken(
                listOf("ok", "malformed inverted index for FTS5 table main.message_fts")
            )
        )
    }

    @Test
    fun `main database corruption must not reset the index`() {
        assertFalse(
            isOnlyIndexBroken(
                listOf("malformed database page for main.conversationentity")
            )
        )
    }

    @Test
    fun `mixed main and index problems are rejected`() {
        assertFalse(
            isOnlyIndexBroken(
                listOf(
                    "ok",
                    "malformed database page for main.conversationentity",
                    "malformed inverted index for FTS5 table main.message_fts",
                )
            )
        )
    }

    @Test
    fun `empty report is rejected`() {
        assertFalse(isOnlyIndexBroken(emptyList()))
    }
}
