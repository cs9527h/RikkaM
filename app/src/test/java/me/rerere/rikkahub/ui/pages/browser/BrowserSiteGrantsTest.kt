package me.rerere.rikkahub.ui.pages.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserSiteGrantsTest {
    @Test
    fun `normalizes hosts and rejects invalid entries`() {
        assertEquals("example.com", BrowserSiteGrants.normalizeHost(" Example.COM. "))
        assertEquals("*.example.com", BrowserSiteGrants.normalizeHost("*.Example.com"))
        assertNull(BrowserSiteGrants.normalizeHost(""))
        assertNull(BrowserSiteGrants.normalizeHost("bad host"))
        assertNull(BrowserSiteGrants.normalizeHost("-lead.example.com"))
        assertNull(BrowserSiteGrants.normalizeHost("a..b"))
        assertNull(BrowserSiteGrants.normalizeHost("*."))
    }

    @Test
    fun `parses and serializes grants without duplicates`() {
        val grants = BrowserSiteGrants.parse("example.com\n*.Example.com, example.com; bad host")
        assertEquals(setOf("example.com", "*.example.com"), grants)
        assertEquals("*.example.com\nexample.com", BrowserSiteGrants.serialize(grants))
    }

    @Test
    fun `empty grants keep automation unrestricted`() {
        assertTrue(BrowserSiteGrants.isAuthorized("anything.test", emptySet()))
        assertEquals("未启用站点授权限制", BrowserSiteGrants.describe("anything.test", emptySet()))
    }

    @Test
    fun `exact and wildcard grants authorize only matching hosts`() {
        val grants = setOf("example.com", "*.docs.example.org")
        assertTrue(BrowserSiteGrants.isAuthorized("example.com", grants))
        assertFalse(BrowserSiteGrants.isAuthorized("www.example.com", grants))
        assertTrue(BrowserSiteGrants.isAuthorized("api.docs.example.org", grants))
        assertFalse(BrowserSiteGrants.isAuthorized("docs.example.org", grants))
        assertFalse(BrowserSiteGrants.isAuthorized("evil.test", grants))
        assertFalse(BrowserSiteGrants.isAuthorized("not a host", grants))
        assertTrue(BrowserSiteGrants.describe("evil.test", grants).contains("未授权"))
    }
}
