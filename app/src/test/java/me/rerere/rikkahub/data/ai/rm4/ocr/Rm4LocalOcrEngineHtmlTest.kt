package me.rerere.rikkahub.data.ai.rm4.ocr

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Rm4LocalOcrEngineHtmlTest {
    @Test
    fun `offline ocr page only references intercepted pack files and whitelisted worker options`() {
        val html = Rm4LocalOcrEngine.buildLocalOcrHtml("data:image/jpeg;base64,AAAA")
        assertTrue(html.contains("workerPath: 'https://appassets.androidplatform.net/pack/worker.min.js'"))
        assertTrue(html.contains("corePath: 'https://appassets.androidplatform.net/pack/tesseract-core-simd-lstm.wasm.js'"))
        assertTrue(html.contains("langPath: 'https://appassets.androidplatform.net/pack/tessdata'"))
        assertTrue(html.contains("workerBlobURL: false"))
        assertTrue(html.contains("cacheMethod: 'none'"))
        assertTrue(html.contains("RikkaMOcr.onResult"))
        // 除本地拦截源与 data URL 外不得出现任何远程地址。
        val withoutLocal = html
            .replace("https://appassets.androidplatform.net", "")
            .replace("data:image/jpeg;base64,AAAA", "")
        assertFalse(withoutLocal.contains("http://"))
        assertFalse(withoutLocal.contains("https://"))
        assertFalse(html.contains("eval("))
        assertFalse(html.contains("fetch("))
    }
}
