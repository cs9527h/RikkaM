package me.rerere.ai.util

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RequestLogTest {

    @Test
    fun debugBuildDoesNotSerializePrivatePayloadsByDefault() {
        logRequestBody("ai-test", "generateText") { error("unexpected request serialization") }
        logResponseContent("ai-test") { error("unexpected response serialization") }
    }

    @After
    fun resetGate() {
        ResponseContentLogGate.isEnabled = { false }
    }

    @Test
    fun `response content is not built when the gate is off`() {
        ResponseContentLogGate.isEnabled = { false }
        var built = false

        logResponseContent("ai-test") {
            built = true
            "assistant: 这是不该被记录的对话正文"
        }

        assertFalse("门关掉时连日志文本都不能构造", built)
    }

    @Test
    fun `response content is built when the gate is on`() {
        ResponseContentLogGate.isEnabled = { true }
        var built = false

        logResponseContent("ai-test") {
            built = true
            "assistant: ok"
        }

        assertTrue("门打开时才构造日志文本", built)
    }
}
