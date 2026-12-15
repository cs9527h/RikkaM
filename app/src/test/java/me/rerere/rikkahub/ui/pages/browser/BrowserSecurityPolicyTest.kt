package me.rerere.rikkahub.ui.pages.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM3-076 安全审计（纯逻辑部分）：重定向跨域剥凭据、HTTPS→HTTP 拒绝、MIME 伪装嗅探、
 * 可执行内容拦截、压缩包只存不展开。
 */
class BrowserSecurityPolicyTest {
    @Test
    fun sameOriginRedirectKeepsCredentials() {
        val decision = BrowserRedirectPolicy.next(
            currentUrl = "https://example.com/download",
            location = "/files/report.pdf",
        )
        assertTrue(decision is BrowserRedirectDecision.Follow)
        val follow = decision as BrowserRedirectDecision.Follow
        assertEquals("https://example.com/files/report.pdf", follow.url)
        assertFalse(follow.dropCredentials)
        assertEquals("SAME_ORIGIN", follow.reason)
    }

    @Test
    fun crossOriginRedirectDropsCookieAndAuthorization() {
        val decision = BrowserRedirectPolicy.next(
            currentUrl = "https://example.com/download",
            location = "https://cdn.other.net/report.pdf",
        )
        val follow = decision as BrowserRedirectDecision.Follow
        assertTrue(follow.dropCredentials)
        assertEquals("CROSS_ORIGIN", follow.reason)
    }

    @Test
    fun httpsToHttpDowngradeIsRejected() {
        val decision = BrowserRedirectPolicy.next(
            currentUrl = "https://example.com/download",
            location = "http://example.com/report.pdf",
        )
        assertEquals("INSECURE_DOWNGRADE", (decision as BrowserRedirectDecision.Reject).reason)
    }

    @Test
    fun nonHttpSchemesAndBadLocationsAreRejected() {
        assertEquals(
            "SCHEME_NOT_ALLOWED",
            (BrowserRedirectPolicy.next("https://example.com/a", "file:///etc/passwd") as BrowserRedirectDecision.Reject).reason,
        )
        assertEquals(
            "SCHEME_NOT_ALLOWED",
            (BrowserRedirectPolicy.next("https://example.com/a", "content://com.android.providers/x") as BrowserRedirectDecision.Reject).reason,
        )
        assertEquals(
            "SCHEME_NOT_ALLOWED",
            (BrowserRedirectPolicy.next("https://example.com/a", "intent://scan/#Intent;end") as BrowserRedirectDecision.Reject).reason,
        )
        assertEquals(
            "EMPTY_LOCATION",
            (BrowserRedirectPolicy.next("https://example.com/a", "   ") as BrowserRedirectDecision.Reject).reason,
        )
        assertEquals(4, BrowserRedirectPolicy.MAX_HOPS)
    }

    @Test
    fun executablesAreBlockedWhateverTheDeclaredType() {
        val elf = byteArrayOf(0x7F, 0x45, 0x4C, 0x46, 0x02, 0x01)
        val review = BrowserContentSniffer.review("image/png", "avatar.png", elf)
        assertTrue(review.blocked)
        assertEquals("EXECUTABLE_CONTENT", review.reason)
        assertEquals(BrowserContentKind.EXECUTABLE, review.kind)

        val mz = "MZ\u0090\u0000".toByteArray(Charsets.ISO_8859_1)
        assertTrue(BrowserContentSniffer.review("application/pdf", "invoice.pdf", mz).blocked)

        val dex = "dex\n035\u0000".toByteArray(Charsets.ISO_8859_1)
        assertTrue(BrowserContentSniffer.review("application/octet-stream", "classes.bin", dex).blocked)
    }

    @Test
    fun htmlPretendingToBeAnImageIsQuarantinedAsPlainText() {
        val head = "<!DOCTYPE html><html><script>steal()</script>".toByteArray()
        val review = BrowserContentSniffer.review("image/png", "cat.png", head)
        assertFalse(review.blocked)
        assertTrue(review.quarantined)
        assertEquals("text/plain", review.mimeType)
        assertEquals(BrowserContentKind.HTML, review.kind)
        assertTrue(review.reason.startsWith("DECLARED_IMAGE_PNG_ACTUAL_HTML"))
    }

    @Test
    fun declaredHtmlIsAllowedToStayHtml() {
        val head = "<html><body>hello</body></html>".toByteArray()
        val review = BrowserContentSniffer.review("text/html", "page.html", head)
        assertFalse(review.blocked)
        assertFalse(review.quarantined)
        assertEquals("text/html", review.mimeType)
    }

    @Test
    fun archivePretendingToBeAnImageIsStoredAsOctetStream() {
        val zip = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x14, 0x00)
        val review = BrowserContentSniffer.review("image/gif", "bomb.gif", zip)
        assertTrue(review.quarantined)
        assertEquals("application/octet-stream", review.mimeType)
        assertEquals("DECLARED_IMAGE_ACTUAL_ARCHIVE", review.reason)
        // 压缩炸弹的边界：应用里没有解压路径，压缩包只占磁盘，不会再膨胀。
        assertTrue(BrowserContentSniffer.ARCHIVE_NOTE.contains("只保存不展开"))
    }

    @Test
    fun realImageAndPdfPassThroughUnchanged() {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val image = BrowserContentSniffer.review("image/png", "logo.png", png)
        assertFalse(image.blocked)
        assertFalse(image.quarantined)
        assertEquals("image/png", image.mimeType)
        assertEquals(BrowserContentKind.IMAGE, image.kind)

        val pdf = "%PDF-1.7\n...".toByteArray()
        val document = BrowserContentSniffer.review("application/pdf", "invoice.pdf", pdf)
        assertFalse(document.blocked)
        assertEquals("application/pdf", document.mimeType)
        assertEquals(BrowserContentKind.PDF, document.kind)
    }

    @Test
    fun emptyBodyIsUnknownNotBlocked() {
        val review = BrowserContentSniffer.review("application/octet-stream", "empty.bin", ByteArray(0))
        assertFalse(review.blocked)
        assertEquals(BrowserContentKind.UNKNOWN, review.kind)
        assertEquals(512, BrowserContentSniffer.HEAD_BYTES)
    }

    @Test
    fun fileNamesWithCrLfQuotesAndBidiOverridesAreNeutralized() {
        val hostile = "..\\..\\evil\r\nSet-Cookie: sid=1\"';drop.pdf"
        val safe = BrowserFilePolicy.sanitizeFileName(hostile)
        assertFalse(safe.contains("\r"))
        assertFalse(safe.contains("\n"))
        assertFalse(safe.contains("/"))
        assertFalse(safe.contains("\\"))
        assertFalse(safe.contains("\""))
        assertFalse(safe.contains(".."))
        assertTrue(safe.endsWith(".pdf"))

        // RLO 能把 report.exe 显示成 report.png，必须被剥掉。
        val rlo = "report\u202Egnp.exe"
        val cleaned = BrowserFilePolicy.sanitizeFileName(rlo)
        assertFalse(cleaned.contains("\u202E"))
        assertTrue(cleaned.endsWith(".exe"))

        assertEquals("download", BrowserFilePolicy.sanitizeFileName("   "))
        assertEquals("download", BrowserFilePolicy.sanitizeFileName(null))
    }
}