package me.rerere.ai.provider.providers.chatgpt

import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatGPTSessionHeaderTest {

    @Test
    fun `session id populates all three session headers`() {
        val request = Request.Builder()
            .url("https://example.com/responses")
            .configureSession("session-123")
            .build()

        assertEquals("session-123", request.header("session-id"))
        assertEquals("session-123", request.header("thread-id"))
        assertEquals("session-123", request.header("x-client-request-id"))
    }

    @Test
    fun `null session id adds no session headers`() {
        val request = Request.Builder()
            .url("https://example.com/responses")
            .configureSession(null)
            .build()

        assertNull(request.header("session-id"))
        assertNull(request.header("thread-id"))
        assertNull(request.header("x-client-request-id"))
    }
}
