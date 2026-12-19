package me.rerere.rikkahub.ui.pages.history

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickCommandFilterTest {
    private val commands = listOf(
        QuickCommand(QuickCommandId.NEW_CHAT, "New conversation", "new chat create"),
        QuickCommand(QuickCommandId.SEARCH_MESSAGES, "Search messages", "search find history"),
        QuickCommand(QuickCommandId.SETTINGS, "Settings", "preferences config"),
    )

    @Test
    fun `blank query keeps every command in original order`() {
        assertEquals(commands, QuickCommandFilter.filter("   ", commands))
    }

    @Test
    fun `matches localized label case insensitively`() {
        val found = QuickCommandFilter.filter("SEARCH", commands)
        assertEquals(listOf(QuickCommandId.SEARCH_MESSAGES), found.map { it.id })
    }

    @Test
    fun `matches keywords with multiple terms in any order`() {
        val found = QuickCommandFilter.filter("config prefs", commands)
        assertTrue(found.isEmpty())
        assertEquals(listOf(QuickCommandId.SETTINGS), QuickCommandFilter.filter("config preferences", commands).map { it.id })
    }

    @Test
    fun `unknown query returns empty without throwing`() {
        assertTrue(QuickCommandFilter.filter("no-such-command", commands).isEmpty())
    }
}
