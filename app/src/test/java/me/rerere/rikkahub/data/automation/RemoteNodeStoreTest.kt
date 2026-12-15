package me.rerere.rikkahub.data.automation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class RemoteNodeStoreTest {
    private class FakeVault : RemoteTokenStore {
        val values = mutableMapOf<String, String>()
        override fun put(nodeId: String, token: String) { values[nodeId] = token }
        override fun get(nodeId: String): String? = values[nodeId]
        override fun delete(nodeId: String) { values.remove(nodeId) }
        override fun has(nodeId: String): Boolean = values.containsKey(nodeId)
    }

    private fun newStore(): Pair<RemoteNodeStore, File> {
        val root = Files.createTempDirectory("remote-node-store").toFile()
        return RemoteNodeStore(root, FakeVault(), clock = { 1_000L }) to root
    }

    @Test
    fun persistsNodeButNeverWritesTokenToJson() {
        val (store, root) = newStore()
        val node = store.addNode("家里的服务器", "https://node.example.com", "0123456789abcdef")
        assertEquals("https://node.example.com", node.baseUrl)
        assertTrue(store.token(node.id)!!.startsWith("012345"))

        val reloaded = RemoteNodeStore(root, FakeVault(), clock = { 2_000L })
        // FakeVault 不共享，重新加载只能校验配置，token 由真实 Keystore 保管。
        assertEquals(1, reloaded.nodes().size)
        val raw = File(root, "remote_nodes.json").readText()
        assertFalse(raw.contains("0123456789abcdef"))
    }

    @Test
    fun revokeDeletesTokenAndTerminatesBindings() {
        val (store, _) = newStore()
        val node = store.addNode("node", "https://node.example.com", "0123456789abcdef")
        val binding = store.bind("task-1", node.id, deadlineAt = 9_999)
        assertEquals(RemoteJobState.PENDING.name, binding.lastState)

        val revoked = store.revokeNode(node.id)

        assertEquals(1, revoked.size)
        assertNull(store.token(node.id))
        assertTrue(store.node(node.id)!!.revoked)
        assertTrue(store.binding("task-1")!!.terminal)
        assertEquals(RemoteJobState.REVOKED.name, store.binding("task-1")!!.lastState)
    }

    @Test
    fun bindIsIdempotentUntilTerminalAndCanBeCleared() {
        val (store, _) = newStore()
        val node = store.addNode("node", "https://node.example.com", "0123456789abcdef")
        val first = store.bind("task", node.id, 10_000)
        val second = store.bind("task", node.id, 20_000)
        assertEquals(first.jobId, second.jobId)

        store.update(first.copy(lastState = "SUCCEEDED", terminal = true))
        assertTrue(store.binding("task")!!.terminal)
        val next = store.bind("task", node.id, 30_000)
        assertFalse(next.jobId == first.jobId)

        store.clearBinding("task")
        assertNull(store.binding("task"))
    }

    @Test
    fun rejectsRevokedNodeForNewBindings() {
        val (store, _) = newStore()
        val node = store.addNode("node", "https://node.example.com", "0123456789abcdef")
        store.revokeNode(node.id)
        try {
            store.bind("task", node.id, 10_000)
            org.junit.Assert.fail("revoked node must be rejected")
        } catch (_: IllegalArgumentException) {
        }
    }
}