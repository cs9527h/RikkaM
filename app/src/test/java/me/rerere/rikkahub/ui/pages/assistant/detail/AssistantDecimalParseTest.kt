package me.rerere.rikkahub.ui.pages.assistant.detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AssistantDecimalParseTest {

    @Test
    fun `dot decimal parses as before`() {
        assertEquals(0.35f, "0.35".parseDecimalOrNull()!!, 1e-6f)
    }

    @Test
    fun `comma decimal accepted in locale keyboards`() {
        assertEquals(0.35f, "0,35".parseDecimalOrNull()!!, 1e-6f)
    }

    @Test
    fun `whole number parses`() {
        assertEquals(1f, "1".parseDecimalOrNull()!!, 1e-6f)
    }

    @Test
    fun `blank and garbage are null`() {
        assertNull("".parseDecimalOrNull())
        assertNull("abc".parseDecimalOrNull())
        assertNull("1,2,3".parseDecimalOrNull())
    }
}
