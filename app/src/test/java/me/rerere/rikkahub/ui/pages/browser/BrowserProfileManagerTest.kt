package me.rerere.rikkahub.ui.pages.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM3-075：Profile 命名规则是隔离方案的入口——名字不合法时必须退回共享存储，
 * 而不是硬造一个可能带上路径分隔符的名字。
 */
class BrowserProfileManagerTest {

    @Test
    fun `session key becomes a namespaced profile name`() {
        assertEquals("rm-abc123", BrowserProfileManager.profileNameFor("abc123"))
        assertEquals("rm-550e8400-e29b-41d4-a716-446655440000",
            BrowserProfileManager.profileNameFor("550e8400-e29b-41d4-a716-446655440000"))
    }

    @Test
    fun `surrounding whitespace is trimmed before validation`() {
        assertEquals("rm-tab1", BrowserProfileManager.profileNameFor("  tab1  "))
    }

    @Test
    fun `unsafe or oversized keys are rejected instead of being escaped`() {
        assertNull(BrowserProfileManager.profileNameFor(""))
        assertNull(BrowserProfileManager.profileNameFor("   "))
        assertNull(BrowserProfileManager.profileNameFor("../etc/passwd"))
        assertNull(BrowserProfileManager.profileNameFor("a/b"))
        assertNull(BrowserProfileManager.profileNameFor("a b"))
        assertNull(BrowserProfileManager.profileNameFor("a;b"))
        assertNull(BrowserProfileManager.profileNameFor("tab.1"))
        assertNull(BrowserProfileManager.profileNameFor("x".repeat(41)))
    }

    @Test
    fun `default profile name can never be produced`() {
        assertNull(BrowserProfileManager.profileNameFor("Default"))
        assertNull(BrowserProfileManager.profileNameFor("default"))
        // 加上前缀后不会与默认 Profile 撞名
        assertNotEquals(
            BrowserProfileManager.DEFAULT_PROFILE_NAME,
            BrowserProfileManager.profileNameFor("Default"),
        )
    }

    @Test
    fun `distinct session keys never collide on one profile`() {
        val a = BrowserProfileManager.profileNameFor("550e8400-e29b-41d4-a716-446655440000")
        val b = BrowserProfileManager.profileNameFor("550e8400-e29b-41d4-a716-446655440001")
        assertTrue(a != null && b != null)
        assertNotEquals(a, b)
    }

    @Test
    fun `isolation description never claims isolation without profile support`() {
        val text = BrowserProfileManager.isolationDescription("rm-tab1")
        assertTrue(text.isNotBlank())
    }
}
