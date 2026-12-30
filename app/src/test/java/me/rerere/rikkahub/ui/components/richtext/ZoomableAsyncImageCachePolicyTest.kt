package me.rerere.rikkahub.ui.components.richtext

import coil3.request.CachePolicy
import org.junit.Assert.assertEquals
import org.junit.Test

class ZoomableAsyncImageCachePolicyTest {

    @Test
    fun `data uri images bypass coil caches so streaming fragments cannot pollute them`() {
        assertEquals(CachePolicy.DISABLED, coilCachePolicyFor("data:image/png;base64,iVBORw0KGgo="))
        assertEquals(CachePolicy.DISABLED, coilCachePolicyFor("DATA:image/jpeg;base64,/9j/4AAQ"))
    }

    @Test
    fun `ordinary urls and files keep default coil caching`() {
        assertEquals(CachePolicy.ENABLED, coilCachePolicyFor("https://example.com/a.png"))
        assertEquals(CachePolicy.ENABLED, coilCachePolicyFor("file:///data/user/0/app/files/a.png"))
        assertEquals(CachePolicy.ENABLED, coilCachePolicyFor(null))
        assertEquals(CachePolicy.ENABLED, coilCachePolicyFor(""))
    }
}
