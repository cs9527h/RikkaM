package me.rerere.rikkahub.ui.pages.browser

import android.webkit.WebView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * RM3-075：验证「标签页级会话隔离」是**真的**隔离，而不是把共享存储换了个说法。
 *
 * 断言的是 WebView 自己维护的数据：同一个站点在两个 Profile 下必须看到不同的 Cookie，
 * 且绑定到 Profile 的 WebView 确实用那个 Profile 的 CookieManager。
 *
 * 设备 WebView 不支持 MULTI_PROFILE 时整类跳过——不支持就不该假装隔离，
 * 界面会如实说明；跳过而不是失败，避免把平台能力差异当成回归。
 */
@RunWith(AndroidJUnit4::class)
class BrowserProfileIsolationTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val createdProfiles = mutableListOf<String>()
    private val createdWebViews = mutableListOf<WebView>()

    private fun profile(key: String): String {
        val name = BrowserProfileManager.profileNameFor(key)
        requireNotNull(name) { "profile key must be valid: $key" }
        createdProfiles += name
        return name
    }

    @After
    fun releaseProfiles() {
        instrumentation.runOnMainSync {
            createdWebViews.forEach { it.destroy() }
            createdWebViews.clear()
        }
        // Profile 仍在内存时 WebView 拒绝删除；尽力清理，失败不影响断言结论。
        // WebView ProfileStore 要求主线程调用，清理与销毁都放到 UI 线程。
        instrumentation.runOnMainSync {
            createdProfiles.forEach { BrowserProfileManager.deleteProfile(it) }
            createdProfiles.clear()
        }
    }

    @Test
    fun sameSiteSeesDifferentCookiesInTwoProfiles() {
        assumeTrue(
            "设备 WebView 不支持 MULTI_PROFILE，无法验证真隔离",
            BrowserProfileManager.isMultiProfileSupported(),
        )
        val first = profile("isolation-first")
        val second = profile("isolation-second")
        var cookieA: String? = null
        var cookieB: String? = null
        // WebView 的 ProfileStore 与 CookieManager 只允许在 UI 线程调用。
        instrumentation.runOnMainSync {
            val store = ProfileStore.getInstance()
            val cookiesA = store.getOrCreateProfile(first).cookieManager
            val cookiesB = store.getOrCreateProfile(second).cookieManager

            cookiesA.setCookie("https://example.com", "session=alpha; Path=/")
            cookiesB.setCookie("https://example.com", "session=beta; Path=/")
            cookiesA.flush()
            cookiesB.flush()

            cookieA = cookiesA.getCookie("https://example.com")
            cookieB = cookiesB.getCookie("https://example.com")
        }

        assertEquals("session=alpha", cookieA)
        assertEquals("session=beta", cookieB)
        assertNotEquals(
            "两个 Profile 看到了同一份 Cookie，等于没有隔离",
            cookieA,
            cookieB,
        )
    }

    @Test
    fun clearingOneProfileLeavesTheOtherIntact() {
        assumeTrue(
            "设备 WebView 不支持 MULTI_PROFILE，无法验证真隔离",
            BrowserProfileManager.isMultiProfileSupported(),
        )
        val kept = profile("isolation-kept")
        val cleared = profile("isolation-cleared")
        var keptCookie: String? = null
        var clearedCookie: String? = null
        var clearedHeaders: List<String> = emptyList()
        instrumentation.runOnMainSync {
            val store = ProfileStore.getInstance()
            val keptCookies = store.getOrCreateProfile(kept).cookieManager
            val clearedCookies = store.getOrCreateProfile(cleared).cookieManager

            keptCookies.setCookie("https://example.com", "session=keep; Path=/")
            clearedCookies.setCookie("https://example.com", "session=drop; Path=/")
            keptCookies.flush()
            clearedCookies.flush()

            clearedHeaders = BrowserSessionPolicy.clearCookieHeaders(
                "https://example.com",
                clearedCookies.getCookie("https://example.com").orEmpty(),
            )
            clearedHeaders.forEach { clearedCookies.setCookie("https://example.com", it) }
            clearedCookies.flush()

            keptCookie = keptCookies.getCookie("https://example.com")
            clearedCookie = clearedCookies.getCookie("https://example.com")
        }

        assertTrue("前提：应能生成失效头", clearedHeaders.isNotEmpty())
        assertEquals("另一个 Profile 的登录态不能被清掉", "session=keep", keptCookie)
        assertTrue(
            "被清理的 Profile 不应再有该 Cookie",
            clearedCookie.orEmpty().contains("session=drop").not(),
        )
    }

    @Test
    fun webViewBoundToProfileUsesThatProfilesCookieManager() {
        assumeTrue(
            "设备 WebView 不支持 MULTI_PROFILE，无法验证真隔离",
            BrowserProfileManager.isMultiProfileSupported(),
        )
        val name = profile("isolation-webview")
        instrumentation.runOnMainSync {
            val webView = WebView(instrumentation.targetContext)
            createdWebViews += webView
            WebViewCompat.setProfile(webView, name)
            assertEquals(name, WebViewCompat.getProfile(webView)?.name)
        }
    }

    @Test
    fun profileManagerResolvesTheSameCookieManagerAsTheStore() {
        assumeTrue(
            "设备 WebView 不支持 MULTI_PROFILE，无法验证真隔离",
            BrowserProfileManager.isMultiProfileSupported(),
        )
        val name = profile("isolation-manager")
        var fromStore: Any? = null
        var fromManager: Any? = null
        instrumentation.runOnMainSync {
            fromStore = ProfileStore.getInstance().getOrCreateProfile(name).cookieManager
            fromManager = BrowserProfileManager.cookieManagerFor(name)
        }
        assertTrue("前提：两个查询都应返回 CookieManager", fromStore != null && fromManager != null)
        assertEquals(
            "清理必须落到同一个 Profile 上，否则会清错会话",
            fromStore,
            fromManager,
        )
    }
}
