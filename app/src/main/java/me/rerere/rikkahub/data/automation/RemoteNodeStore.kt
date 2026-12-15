package me.rerere.rikkahub.data.automation

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

@Serializable
private data class RemoteStoreSnapshot(
    val version: Int = 1,
    val nodes: List<RemoteNodeConfig> = emptyList(),
    val bindings: List<RemoteJobBinding> = emptyList(),
)

/**
 * 远程节点与任务绑定的持久化。仍然沿用自动化模块“私有目录 JSON + 原子改名”的做法，
 * 不触碰已发布的 v47 数据库 schema；token 由 [RemoteCredentialVault] 单独加密保存。
 */
class RemoteNodeStore(
    private val root: File,
    private val vault: RemoteTokenStore,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val lock = Any()
    private val file = File(root, "remote_nodes.json")

    fun nodes(): List<RemoteNodeConfig> = snapshot().nodes

    fun node(id: String): RemoteNodeConfig? = snapshot().nodes.firstOrNull { it.id == id }

    fun addNode(name: String, baseUrl: String, token: String): RemoteNodeConfig {
        val cleanName = name.trim().take(60).ifBlank { "远程节点" }
        val cleanUrl = RemoteTaskProtocol.validateBaseUrl(baseUrl)
        require(token.trim().length >= 16) { "节点令牌至少 16 个字符" }
        val config = RemoteNodeConfig(
            id = UUID.randomUUID().toString(),
            name = cleanName,
            baseUrl = cleanUrl,
            tokenId = "tok-" + UUID.randomUUID().toString().take(8),
            createdAt = clock(),
        )
        synchronized(lock) {
            val current = snapshot()
            write(current.copy(nodes = current.nodes + config))
        }
        vault.put(config.id, token.trim())
        return config
    }

    /** 撤销凭据：立刻删除本地 token，并把该节点下所有未完成任务标成 REVOKED。 */
    fun revokeNode(nodeId: String): List<RemoteJobBinding> {
        val affected = synchronized(lock) {
            val current = snapshot()
            val now = clock()
            val updatedNodes = current.nodes.map {
                if (it.id == nodeId) it.copy(revoked = true) else it
            }
            val updatedBindings = current.bindings.map {
                if (it.nodeId == nodeId && !it.terminal) {
                    it.copy(
                        terminal = true,
                        lastState = RemoteJobState.REVOKED.name,
                        lastError = "节点凭据已撤销",
                        nextPollAt = 0,
                    )
                } else it
            }
            write(current.copy(nodes = updatedNodes, bindings = updatedBindings))
            updatedBindings.filter { it.nodeId == nodeId && it.lastState == RemoteJobState.REVOKED.name }
        }
        vault.delete(nodeId)
        return affected
    }

    fun removeNode(nodeId: String) {
        synchronized(lock) {
            val current = snapshot()
            write(
                current.copy(
                    nodes = current.nodes.filterNot { it.id == nodeId },
                    bindings = current.bindings.filterNot { it.nodeId == nodeId },
                )
            )
        }
        vault.delete(nodeId)
    }

    fun token(nodeId: String): String? {
        val config = node(nodeId) ?: return null
        if (config.revoked) return null
        return vault.get(nodeId)
    }

    fun bindings(): List<RemoteJobBinding> = snapshot().bindings

    fun binding(taskId: String): RemoteJobBinding? = snapshot().bindings.firstOrNull { it.taskId == taskId }

    fun bind(taskId: String, nodeId: String, deadlineAt: Long): RemoteJobBinding {
        require(node(nodeId)?.revoked != true) { "节点已撤销，不能提交新任务" }
        val mine = binding(taskId)
        if (mine != null && !mine.terminal) return mine
        val jobId = UUID.randomUUID().toString()
        val binding = RemoteJobBinding(
            taskId = taskId,
            nodeId = nodeId,
            jobId = jobId,
            idempotencyKey = jobId,
            deadlineAt = deadlineAt,
            nextPollAt = clock(),
        )
        synchronized(lock) {
            val current = snapshot()
            write(current.copy(bindings = current.bindings.filterNot { it.taskId == taskId } + binding))
        }
        return binding
    }

    fun update(binding: RemoteJobBinding) {
        synchronized(lock) {
            val current = snapshot()
            val exists = current.bindings.any { it.taskId == binding.taskId }
            if (!exists) return
            write(
                current.copy(
                    bindings = current.bindings.map { if (it.taskId == binding.taskId) binding else it }
                )
            )
        }
    }

    fun clearBinding(taskId: String) {
        synchronized(lock) {
            val current = snapshot()
            write(current.copy(bindings = current.bindings.filterNot { it.taskId == taskId }))
        }
    }

    private fun snapshot(): RemoteStoreSnapshot {
        synchronized(lock) {
            if (!file.isFile) return RemoteStoreSnapshot()
            return runCatching {
                json.decodeFromString(RemoteStoreSnapshot.serializer(), file.readText())
            }.getOrDefault(RemoteStoreSnapshot())
        }
    }

    private fun write(snapshot: RemoteStoreSnapshot) {
        root.mkdirs()
        val temp = File(root, "remote_nodes.json.tmp")
        temp.writeText(json.encodeToString(RemoteStoreSnapshot.serializer(), snapshot))
        java.io.FileOutputStream(temp, true).use { it.fd.sync() }
        if (!temp.renameTo(file)) {
            file.delete()
            check(temp.renameTo(file)) { "无法保存远程节点配置" }
        }
    }
}