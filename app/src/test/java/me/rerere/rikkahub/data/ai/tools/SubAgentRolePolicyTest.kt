package me.rerere.rikkahub.data.ai.tools

import me.rerere.rikkahub.data.ai.agents.AgentRolePolicy
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Assistant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

/**
 * RM3-054/055/057：子 Agent 委派的最小权限约束。
 *
 * 委派链此前只有测试引用、没有生产入口；现在它通过 [createSubAgentTools] 进入模型工具集，
 * 这里锁住最关键的一条安全边界：**任何角色都拿不到工具**。
 */
class SubAgentRolePolicyTest {

    private val parent = Assistant(name = "父助手", chatModelId = Uuid.random())
    private val other = Assistant(name = "另一个助手", chatModelId = Uuid.random())
    private val settings = Settings.dummy().copy(assistants = listOf(parent, other))

    private fun policy() = AgentRolePolicy(
        defaultModelId = null,
        roles = buildSubAgentRoleProfiles(settings, parent),
    )

    @Test
    fun `worker role and every assistant become a delegable role`() {
        val roles = buildSubAgentRoleProfiles(settings, parent).map { it.roleId }
        assertTrue("内置 worker 角色必须存在", SUB_AGENT_WORKER_ROLE in roles)
        assertTrue("每个助手都是一个角色", parent.id.toString() in roles)
        assertTrue(other.id.toString() in roles)
    }

    @Test
    fun `no role is ever granted a tool`() {
        val profiles = buildSubAgentRoleProfiles(settings, parent)
        assertTrue(profiles.isNotEmpty())
        profiles.forEach { profile ->
            assertTrue(
                "角色 ${profile.roleId} 不应持有任何工具白名单",
                profile.allowedTools.isEmpty(),
            )
        }
    }

    @Test
    fun `policy rejects every tool request including wildcards`() {
        val policy = policy()
        listOf("workspace_write_file", "search_web", "delegate_subagent", "*", " ", "").forEach { tool ->
            assertFalse(
                "子 Agent 不得被授权使用 $tool",
                policy.authorizeTool(SUB_AGENT_WORKER_ROLE, tool),
            )
            assertFalse(
                "子 Agent 不得被授权使用 $tool",
                policy.authorizeTool(parent.id.toString(), tool),
            )
        }
    }

    @Test
    fun `filtering requested tools always yields nothing`() {
        val policy = policy()
        assertTrue(
            policy.filterTools(SUB_AGENT_WORKER_ROLE, listOf("workspace_write_file", "search_web")).isEmpty()
        )
    }

    @Test
    fun `worker role falls back to the parent model`() {
        val policy = policy()
        val model = policy.modelFor(SUB_AGENT_WORKER_ROLE, parent.chatModelId?.toString())
        assertEquals(parent.chatModelId?.toString(), model)
        assertNotNull(policy.profile(SUB_AGENT_WORKER_ROLE))
    }

    @Test
    fun `role concurrency never exceeds the global gate`() {
        val policy = policy()
        val worker = policy.concurrencyLimit(SUB_AGENT_WORKER_ROLE, globalLimit = 4)
        val assistantRole = policy.concurrencyLimit(parent.id.toString(), globalLimit = 4)
        assertTrue("worker 并发应受全局上限约束", worker <= 4)
        assertTrue("助手角色并发应受全局上限约束", assistantRole <= 4)
        assertTrue(worker >= 1 && assistantRole >= 1)
    }

    @Test
    fun `unknown role has no profile and no permissions`() {
        val policy = policy()
        assertEquals(null, policy.profile("not-a-role"))
        assertFalse(policy.authorizeTool("not-a-role", "search_web"))
    }
}
