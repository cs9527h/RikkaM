package me.rerere.rikkahub.data.ai.rm4.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Rm4LocalOcrEngineHtmlTest {
    private val localOrigin = "http://127.0.0.1:45678/0123456789abcdef0123456789abcdef/"

    @Test
    fun `offline ocr page only references local loopback pack files and whitelisted worker options`() {
        val html = Rm4LocalOcrEngine.buildLocalOcrHtml(
            "data:image/jpeg;base64,AAAA",
            localOrigin = localOrigin,
        )
        assertTrue(html.contains("workerPath: '${localOrigin}pack/worker.min.js'"))
        assertTrue(html.contains("corePath: '${localOrigin}pack/tesseract-core-simd-lstm.wasm.js'"))
        assertTrue(html.contains("langPath: '${localOrigin}pack/tessdata'"))
        assertTrue(html.contains("src=\"${localOrigin}pack/tesseract.min.js\""))
        assertTrue(html.contains("workerBlobURL: false"))
        assertTrue(html.contains("cacheMethod: 'none'"))
        assertTrue(html.contains("RikkaMOcr.onResult"))
        assertTrue(html.contains("window.__rm4OcrRun = async function()"))
        assertTrue(html.contains("RikkaMOcr.onStage('head-bridge')"))
        assertTrue(html.contains("WebAssembly.validate"))
        assertTrue(html.contains("WASM_SIMD_UNSUPPORTED"))
        assertTrue(html.contains("LANGUAGE_LOAD_FAILED"))
        assertTrue(html.contains("WASM_LOAD_FAILED"))
        assertTrue(html.contains("WORKER_LOAD_FAILED"))
        assertTrue(html.contains("RECOGNIZE_FAILED"))
        assertTrue(html.contains("CALLBACK_FAILED"))
        // 除唯一本地回环源与 data URL 外不得出现任何远程地址。
        val withoutLocal = html
            .replace(localOrigin.trimEnd('/'), "")
            .replace("data:image/jpeg;base64,AAAA", "")
        assertFalse(withoutLocal.contains("http://"))
        assertFalse(withoutLocal.contains("https://"))
        assertFalse(html.contains("eval("))
        assertFalse(html.contains("fetch("))
        assertTrue(html.contains("blocks: true"))
        assertTrue(html.contains("compactLines"))
        assertTrue(html.contains("width: 0"))
    }

    @Test
    fun `webview request policy allows only local scheme and active loopback origin`() {
        assertTrue(isWebViewLocalScheme("data:text/html;charset=utf-8;base64,PGh0bWw+"))
        assertTrue(isWebViewLocalScheme("about:blank"))
        assertTrue(isWebViewLocalScheme("blob:https://appassets.androidplatform.net/worker"))
        assertFalse(isWebViewLocalScheme("https://example.com/evil.js"))
        assertFalse(isWebViewLocalScheme("http://127.0.0.1:8080/pack/tesseract.min.js"))
        assertFalse(isWebViewLocalScheme("file:///etc/hosts"))

        assertTrue(isAllowedOcrWebUrl("${localOrigin}index.html", localOrigin))
        assertTrue(isAllowedOcrWebUrl("${localOrigin}pack/worker.min.js", localOrigin))
        assertTrue(isAllowedOcrWebUrl("data:text/html,ok", localOrigin))
        assertTrue(isAllowedOcrWebUrl("blob:http://127.0.0.1:45678/worker", localOrigin))
        assertFalse(isAllowedOcrWebUrl("http://127.0.0.1:45678/pack/worker.min.js", localOrigin))
        assertFalse(isAllowedOcrWebUrl("http://127.0.0.1:45678/other/index.html", localOrigin))
        assertFalse(isAllowedOcrWebUrl("https://example.com/evil.js", localOrigin))
        assertFalse(isAllowedOcrWebUrl("file:///etc/hosts", localOrigin))
    }

    @Test
    fun `local ocr payload keeps line boxes confidence and clamps to image bounds`() {
        val payload = """{"ok":true,"text":"第一行\n第二行","confidence":82,"lines":[{"text":"第一行","confidence":91,"bbox":[10,20,300,400]},{"text":"第二行","confidence":75,"bbox":[-5,30,999,120]},{"text":"  ","confidence":10,"bbox":[0,0,1,1]}]}"""
        val result = Rm4LocalOcrEngine.parseLocalOcrPayload(payload, imageWidth = 320, imageHeight = 480).getOrThrow()
        assertEquals("第一行\n第二行", result.text)
        assertEquals(82, result.confidence)
        assertEquals(2, result.lines.size)
        assertEquals(91, result.lines[0].confidence)
        assertEquals(listOf(10, 20, 300, 400), result.lines[0].let { listOf(it.left, it.top, it.right, it.bottom) })
        assertEquals(listOf(0, 30, 320, 120), result.lines[1].let { listOf(it.left, it.top, it.right, it.bottom) })
        assertEquals(320, result.imageWidth)
        assertEquals(480, result.imageHeight)
    }

    @Test
    fun `invalid or blank local ocr payload fails and keeps redacted stage code`() {
        assertTrue(Rm4LocalOcrEngine.parseLocalOcrPayload("""{"ok":false}""").isFailure)
        assertTrue(Rm4LocalOcrEngine.parseLocalOcrPayload("""{"ok":true,"text":"   ","confidence":90}""").isFailure)
        assertFalse(Rm4OcrFusionPolicy.needsRemoteVision(60))
        assertFalse(Rm4OcrFusionPolicy.needsRemoteVision(95))
        assertTrue(Rm4OcrFusionPolicy.needsRemoteVision(59))
        assertTrue(Rm4OcrFusionPolicy.needsRemoteVision(0))

        val failed = Rm4LocalOcrEngine.parseLocalOcrPayload(
            """{"ok":false,"code":"LANGUAGE_LOAD_FAILED","stage":"create-worker","message":"Network error while fetching http://127.0.0.1:45678/0123456789abcdef0123456789abcdef/pack/tessdata/chi_sim.traineddata.gz?token=secret data:image/jpeg;base64,QUJDREVGR0hJSktMTU5PUFFSU1RVVldYWVo="}"""
        ).exceptionOrNull()
        val message = failed?.message.orEmpty()
        assertTrue(message, message.contains("LANGUAGE_LOAD_FAILED"))
        assertTrue(message, message.contains("create-worker"))
        assertTrue(message, message.contains("Network error"))
        assertFalse(message, message.contains("secret"))
        assertFalse(message, message.contains("QUJDREVGR0hJSktMTU5PUFFSU1RVVldYWVo"))
        assertTrue(message, message.contains("local-pack/"))

        val invalid = Rm4LocalOcrEngine.parseLocalOcrPayload(
            "data:image/jpeg;base64,QUJDREVGR0hJSktMTU5PUFFSU1RVVldYWVo="
        ).exceptionOrNull()?.message.orEmpty()
        assertTrue(invalid, invalid.contains("PAYLOAD_INVALID"))
        assertFalse(invalid, invalid.contains("QUJDREVGR0hJSktMTU5PUFFSU1RVVldYWVo"))
    }
}