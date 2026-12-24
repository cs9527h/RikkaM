package me.rerere.rikkahub.data.ai.tools.local

import kotlinx.serialization.json.Json
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Rm4ImageRegionToolTest {
    private fun json(text: String) = Json.parseToJsonElement(text)

    @Test
    fun `parses valid normalized region request`() {
        val parsed = parseInspectRegionRequest(
            json("""{"image_index":2,"x":0.1,"y":0.2,"width":0.5,"height":0.25}""")
        ).getOrThrow()
        assertEquals(2, parsed.imageIndex)
        assertEquals(0.1, parsed.x, 0.0001)
        assertEquals(0.5, parsed.width, 0.0001)
    }

    @Test
    fun `rejects invalid image index coordinates and region sizes`() {
        assertTrue(parseInspectRegionRequest(json("""{"image_index":0,"x":0,"y":0,"width":0.5,"height":0.5}""")).isFailure)
        assertTrue(parseInspectRegionRequest(json("""{"image_index":1,"x":-0.1,"y":0,"width":0.5,"height":0.5}""")).isFailure)
        assertTrue(parseInspectRegionRequest(json("""{"image_index":1,"x":0,"y":0,"width":0,"height":0.5}""")).isFailure)
        assertTrue(parseInspectRegionRequest(json("""{"image_index":1,"x":0,"y":0,"width":1.5,"height":0.5}""")).isFailure)
        assertTrue(parseInspectRegionRequest(json("""[]""")).isFailure)
    }

    @Test
    fun `collects only local images in stable bounded order`() {
        fun user(vararg urls: String) = UIMessage(
            role = MessageRole.USER,
            parts = urls.map { UIMessagePart.Image(it) },
        )
        val messages = listOf(
            user("file:///a.jpg", "https://example.com/remote.jpg"),
            user("file:///b.jpg", "file:///a.jpg", "file:///c.jpg"),
        )
        assertEquals(listOf("file:///a.jpg", "file:///b.jpg", "file:///c.jpg"), collectLocalImageUrlsForInspection(messages))
        assertEquals(listOf("file:///b.jpg", "file:///c.jpg"), collectLocalImageUrlsForInspection(messages, max = 2))
    }
}
