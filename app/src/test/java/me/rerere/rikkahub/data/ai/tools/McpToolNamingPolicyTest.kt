package me.rerere.rikkahub.data.ai.tools

import me.rerere.rikkahub.data.ai.mcp.McpTool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import kotlin.uuid.Uuid

class McpToolNamingPolicyTest {
    @Test
    fun `unique tool names are left unchanged`() {
        val tools = listOf(
            Triple(Uuid.random(), "alpha", McpTool(name = "search")),
            Triple(Uuid.random(), "beta", McpTool(name = "search")),
        )
        val names = uniqueMcpToolNames(tools).map { it.first }
        assertEquals(listOf("mcp__alpha__search", "mcp__beta__search"), names)
    }

    @Test
    fun `duplicate server names are isolated with stable suffix`() {
        val idA = Uuid.parse("00000000-0000-0000-0000-00000000000a")
        val idB = Uuid.parse("00000000-0000-0000-0000-00000000000b")
        val tools = listOf(
            Triple(idA, "same", McpTool(name = "search")),
            Triple(idB, "same", McpTool(name = "search")),
        )
        val names = uniqueMcpToolNames(tools).map { it.first }
        assertEquals("mcp__same__search", names[0])
        assertNotEquals(names[0], names[1])
        assertEquals("mcp__same__search__00000000", names[1])
        // 同样输入的另一种顺序仍给出确定且可区分的名称
        val reversed = uniqueMcpToolNames(tools.reversed()).map { it.first }
        assertEquals(reversed.distinct().size, 2)
        assertEquals("mcp__same__search", reversed[0])
        assertEquals("mcp__same__search__00000000", reversed[1])
    }
}
