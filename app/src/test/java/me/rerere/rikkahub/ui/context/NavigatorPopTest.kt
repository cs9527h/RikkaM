package me.rerere.rikkahub.ui.context

import androidx.navigation3.runtime.NavKey
import me.rerere.rikkahub.Screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigatorPopTest {

    @Test
    fun `onBeforePop runs before the last entry is removed`() {
        val stack = mutableListOf<NavKey>(Screen.Setting, Screen.MemoryCenter())
        var beforePopCalled = false
        var sawTwoEntries = false
        Navigator(stack, onBeforePop = {
            beforePopCalled = true
            sawTwoEntries = stack.size == 2
        }).popBackStack()

        assertTrue("focus/keyboard cleanup must run before popping", beforePopCalled)
        assertTrue("cleanup runs while the old page is still in the stack", sawTwoEntries)
        assertEquals(listOf<NavKey>(Screen.Setting), stack)
    }

    @Test
    fun `single entry stack does not pop or call onBeforePop`() {
        val stack = mutableListOf<NavKey>(Screen.Setting)
        var called = false
        Navigator(stack, onBeforePop = { called = true }).popBackStack()

        assertFalse(called)
        assertEquals(listOf<NavKey>(Screen.Setting), stack)
    }
}
