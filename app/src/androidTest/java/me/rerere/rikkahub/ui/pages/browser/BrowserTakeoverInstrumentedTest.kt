package me.rerere.rikkahub.ui.pages.browser

import android.webkit.WebView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * RM3-077 真机/模拟器部分：用**真实 WebView** 验证协作式中断与接管门禁。
 *
 * 必须写明的边界：WebView 没有办法强制终止已经进入渲染进程的 JS。
 * `evaluateJavascript` 一旦派发就一定会跑完，`stopLoading()` 只停网络加载。
 * 所以这里验证的是「令牌失效后新脚本不再产生副作用」和「接管后脚本根本不会被派发」，
 * 而不是「杀掉正在跑的脚本」——后者在 Android 上做不到，代码注释里也是这么写的。
 */
@RunWith(AndroidJUnit4::class)
class BrowserTakeoverInstrumentedTest {
    private lateinit var webView: WebView
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Before
    fun setUp() {
        instrumentation.runOnMainSync {
            webView = WebView(instrumentation.targetContext).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                loadDataWithBaseURL(
                    "https://example.com/",
                    "<html><body><button id='go'>go</button><script>window.__hits=0;</script></body></html>",
                    "text/html",
                    "utf-8",
                    null,
                )
            }
        }
        awaitLoad()
    }

    @After
    fun tearDown() {
        instrumentation.runOnMainSync { webView.destroy() }
    }

    private fun awaitLoad() {
        val latch = CountDownLatch(1)
        instrumentation.runOnMainSync {
            webView.evaluateJavascript("document.readyState") { latch.countDown() }
        }
        assertTrue("WebView 没有在 10 秒内就绪", latch.await(10, TimeUnit.SECONDS))
    }

    /** 在 WebView 里同步跑一段脚本，拿回 evaluateJavascript 的原始返回值。 */
    private fun eval(script: String): String {
        val latch = CountDownLatch(1)
        var result = ""
        instrumentation.runOnMainSync {
            webView.evaluateJavascript(script) { raw ->
                result = raw.orEmpty()
                latch.countDown()
            }
        }
        assertTrue("脚本 10 秒内没有返回：$script", latch.await(10, TimeUnit.SECONDS))
        return result
    }

    private fun hits(): Int = eval("window.__hits").trim().trim('"').toIntOrNull() ?: -1

    @Test
    fun guardedScriptWithValidTokenActuallyRuns() {
        val token = "itoken-1"
        eval(BrowserRunToken.assignScript(token))
        val raw = eval(BrowserRunToken.guardedScript("JSON.stringify((window.__hits = (window.__hits || 0) + 1, {ok:true}))", token))
        assertTrue("合法令牌下脚本应当执行：$raw", raw.contains("ok"))
        assertEquals(1, hits())
    }

    @Test
    fun clearingTheRunTokenCancelsNewScriptsInTheRealRenderer() {
        val token = "itoken-2"
        eval(BrowserRunToken.assignScript(token))
        eval(BrowserRunToken.guardedScript("JSON.stringify((window.__hits = (window.__hits || 0) + 1, {ok:true}))", token))
        assertEquals(1, hits())

        // 停止/接管时页面会把令牌清空：之后派发的脚本必须自己提前返回，不产生副作用。
        eval(BrowserRunToken.assignScript(""))
        val raw = eval(BrowserRunToken.guardedScript("JSON.stringify((window.__hits = (window.__hits || 0) + 2, {ok:true}))", token))
        assertTrue("应当返回 RUN_CANCELLED：$raw", raw.contains(BrowserRunToken.CANCELLED_ERROR))
        assertEquals(1, hits())
    }

    @Test
    fun takeoverStopsIrreversibleClickFromBeingDispatched() {
        val control = BrowserTakeoverController()
        val runtime = BrowserAutomationRuntime(controller = control, trace = BrowserExecutionTrace())
        val runner = BrowserScriptRunner { script, callback ->
            instrumentation.runOnMainSync { webView.evaluateJavascript(script) { raw -> callback(raw) } }
        }
        assertTrue(runtime.startRun(source = "instrumented"))
        // runtime 只生成令牌，真正把令牌写进渲染进程是 BrowserPage 的职责；这里模拟同一接线。
        eval(BrowserRunToken.assignScript(runtime.runToken))
        val clickScript = "JSON.stringify((window.__hits = (window.__hits || 0) + 1, {ok:true}))"
        val first = runtime.execute(
            kind = BrowserActionKind.CLICK,
            target = "go",
            origin = BrowserActionOrigin.AUTOMATION,
            runner = runner,
            script = clickScript,
        )
        assertEquals(BrowserActionOutcome.OK, first.outcome)
        assertEquals(1, hits())

        // 用户接管：不可逆的 click 不允许再被派发。
        assertTrue(runtime.takeOver())
        val second = runtime.execute(
            kind = BrowserActionKind.CLICK,
            target = "go",
            origin = BrowserActionOrigin.AUTOMATION,
            runner = runner,
            script = clickScript,
        )
        assertEquals(BrowserActionOutcome.BLOCKED, second.outcome)
        assertEquals("被接管后页面不能再被点击一次", 1, hits())
    }

    @Test
    fun stopAfterTakeOverStillRejectsAndRestartNeedsExplicitCall() {
        val control = BrowserTakeoverController()
        val runtime = BrowserAutomationRuntime(controller = control, trace = BrowserExecutionTrace())
        assertTrue(runtime.startRun())
        assertTrue(runtime.stop())
        assertFalse(runtime.release())
        val blocked = runtime.execute(
            kind = BrowserActionKind.SCROLL,
            target = "down",
            origin = BrowserActionOrigin.AUTOMATION,
            runner = BrowserScriptRunner { _, callback -> callback(null) },
            script = "(function(){ return JSON.stringify({ok:true}); })()",
        )
        assertEquals(BrowserActionOutcome.BLOCKED, blocked.outcome)
        // 显式重新开始之后才恢复。
        assertTrue(runtime.startRun(source = "user"))
        assertEquals(BrowserControlMode.AUTOMATION, control.mode)
    }
}