package me.rerere.rikkahub.ui.pages.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserSessionPolicyTest {
    @Test
    fun `cookie names skip malformed tokens and dedupe`() {
        assertEquals(
            listOf("sid", "theme"),
            BrowserSessionPolicy.cookieNames("sid=1; bad name=2; =x; theme=dark; sid=3"),
        )
    }

    @Test
    fun `clear headers cover root and every directory path`() {
        val headers = BrowserSessionPolicy.clearCookieHeaders(
            "https://example.com/a/b/page?q=1",
            "sid=1; theme=dark",
        )
        assertEquals(8, headers.size)
        assertTrue(headers.contains("sid=; Max-Age=0; Path=/"))
        assertTrue(headers.contains("theme=; Max-Age=0; Path=/a/b"))
        assertTrue(headers.all { it.endsWith("; Max-Age=0; Path=/") || it.contains("Path=/") })
    }

    @Test
    fun `snapshot keeps cookie pairs and restore writes root path headers`() {
        val raw = "sid=abc123; theme=dark"
        val snapshot = BrowserSessionPolicy.snapshot("https://example.com/docs", raw, 42L)
        assertEquals(2, snapshot!!.cookieCount)
        val restored = BrowserSessionPolicy.restoreCookieHeaders(snapshot)
        assertEquals(listOf("sid=abc123; Path=/", "theme=dark; Path=/"), restored)
    }

    @Test
    fun `snapshot rejects non web urls empty cookies and unsafe values`() {
        assertNull(BrowserSessionPolicy.snapshot("file:///etc/passwd", "sid=1", 1L))
        assertNull(BrowserSessionPolicy.snapshot("https://example.com", "   ", 1L))
        assertNull(BrowserSessionPolicy.snapshot("https://example.com", "sid=line\nbreak", 1L))
        val snapshot = BrowserSessionPolicy.snapshot("https://example.com", "sid=ok; bad=line\r\nX-Evil:1", 1L)
        assertEquals(1, snapshot!!.cookieCount)
        assertEquals(listOf("sid=ok; Path=/"), BrowserSessionPolicy.restoreCookieHeaders(snapshot))
    }
}
