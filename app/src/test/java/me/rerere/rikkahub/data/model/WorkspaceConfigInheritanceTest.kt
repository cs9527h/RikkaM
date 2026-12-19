package me.rerere.rikkahub.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceConfigInheritanceTest {
    private val workspace = WorkspaceInheritanceSummary("项目A", isSsh = false, shellReady = true, toolApprovalOverrides = 2)

    @Test
    fun `explains prompt order workspace agents and tool overrides`() {
        val items = WorkspaceConfigInheritance.build(
            workspace,
            listOf(AssistantInheritanceSummary("助手A", true, true, true, true, false, 3, 2, 1)),
        )
        assertEquals(listOf("system_prompt", "workspace_prompt", "memory_scope", "tool_permissions"), items.map { it.id })
        assertTrue(items[0].effectiveValue.contains("会话系统提示词"))
        assertTrue(items[1].effectiveValue.contains("~/.agents → /workspace → 会话当前目录"))
        assertTrue(items[2].effectiveValue.contains("写入项目库"))
        assertTrue(items[3].effectiveValue.contains("项目工具审批覆盖 2 项"))
        assertTrue(items.all { it.changeImpact.isNotBlank() })
    }

    @Test
    fun `ssh workspace does not claim local agents files`() {
        val items = WorkspaceConfigInheritance.build(workspace.copy(isSsh = true, shellReady = true), emptyList())
        assertTrue(items[1].effectiveValue.contains("SSH 工作区提示"))
        assertTrue(!items[1].effectiveValue.contains("AGENTS.md"))
        assertEquals("尚未绑定助手", items[0].effectiveValue)
    }

    @Test
    fun `unready shell and private or global memory scopes are explicit`() {
        val items = WorkspaceConfigInheritance.build(
            workspace.copy(shellReady = false),
            listOf(
                AssistantInheritanceSummary("私有", false, false, true, false, false, 0, 1, 0),
                AssistantInheritanceSummary("全局", false, false, true, true, true, 0, 1, 0),
                AssistantInheritanceSummary("关闭", false, false, false, true, false, 0, 1, 0),
            ),
        )
        assertTrue(items[1].effectiveValue.contains("不注入"))
        assertTrue(items[2].effectiveValue.contains("私有：使用助手私有库"))
        assertTrue(items[2].effectiveValue.contains("全局：使用全局共享库"))
        assertTrue(items[2].effectiveValue.contains("关闭：记忆关闭"))
    }
}
