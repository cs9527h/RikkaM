package me.rerere.rikkahub.data.presets

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import me.rerere.rikkahub.data.ai.mcp.McpServerConfig
import java.io.File
import java.util.UUID

@Serializable
enum class PresetSnapshotReason {
    INSTALL,
    UPDATE,
    REMOVE,
    RESTORE,
    ROLLBACK,
}

/** 单个预制项在某一时刻的本地快照，可回滚扩展状态、MCP 配置和 Skill 文件。 */
@Serializable
data class PresetSnapshot(
    val schema: Int = 1,
    val snapshotId: String,
    val presetId: String,
    val createdAtMs: Long,
    val reason: PresetSnapshotReason,
    val version: Int,
    val state: PresetExtensionState,
    val server: McpServerConfig? = null,
    val skillName: String? = null,
    val skillFilesPresent: Boolean = false,
    /** 快照时刻启用了该 Skill 的助手 id（字符串形式，兼容 Uuid 序列化差异）。 */
    val enabledAssistantIds: List<String> = emptyList(),
)

/**
 * 预设版本历史存储：每项保留最近 [MAX_SNAPSHOTS_PER_PRESET] 份快照。
 *
 * 快照只落在应用私有目录：JSON 原子写入，Skill 文件拷贝到独立目录，回滚前先写当前态，
 * 因此一次错误回滚也能回到操作前的状态。损坏或越界的快照会被忽略，不阻止设置页打开。
 */
class PresetSnapshotStore(
    private val rootDir: File,
    private val skillsRoot: File,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private fun presetDir(presetId: String): File? {
        if (!presetId.matches(Regex("[A-Za-z0-9._-]{1,120}"))) return null
        val base = rootDir.canonicalFile
        val dir = File(base, presetId).canonicalFile
        return dir.takeIf { it.path.startsWith(base.path + File.separator) }
    }

    private fun snapshotFile(presetId: String, snapshotId: String): File? {
        if (!snapshotId.matches(Regex("[A-Za-z0-9._-]{1,120}"))) return null
        val dir = presetDir(presetId) ?: return null
        return File(dir, "$snapshotId.json")
    }

    private fun filesDir(presetId: String, snapshotId: String): File? {
        val dir = presetDir(presetId) ?: return null
        if (!snapshotId.matches(Regex("[A-Za-z0-9._-]{1,120}"))) return null
        return File(dir, "$snapshotId.files")
    }

    fun record(
        presetId: String,
        item: PresetDefinition?,
        state: PresetExtensionState,
        server: McpServerConfig?,
        reason: PresetSnapshotReason,
        enabledAssistantIds: Set<String> = emptySet(),
    ): PresetSnapshot? {
        val dir = presetDir(presetId) ?: return null
        runCatching { dir.mkdirs() }.getOrElse { return null }
        val now = clockMs()
        val snapshotId = "$now-${UUID.randomUUID().toString().take(8)}"
        val destFiles = filesDir(presetId, snapshotId) ?: return null
        val skillName = item?.takeIf { it.kind == PresetKind.SKILL }?.skillName
        var filesPresent = false
        if (skillName != null) {
            val source = File(skillsRoot, skillName)
            if (source.isDirectory) {
                filesPresent = copyTreeSafely(source, destFiles)
                if (!filesPresent) runCatching { destFiles.deleteRecursively() }
            }
        }
        val snapshot = PresetSnapshot(
            snapshotId = snapshotId,
            presetId = presetId,
            createdAtMs = now,
            reason = reason,
            version = state.installedVersion,
            state = state,
            server = server,
            skillName = skillName,
            skillFilesPresent = filesPresent,
            enabledAssistantIds = enabledAssistantIds.sorted(),
        )
        val file = snapshotFile(presetId, snapshotId) ?: return null
        val ok = writeAtomically(file, json.encodeToString(snapshot))
        if (!ok) {
            runCatching { destFiles.deleteRecursively() }
            return null
        }
        prune(dir)
        return snapshot
    }

    fun list(presetId: String): List<PresetSnapshot> {
        val dir = presetDir(presetId) ?: return emptyList()
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: return emptyList()
        return files.mapNotNull { file ->
            runCatching { json.decodeFromString<PresetSnapshot>(file.readText()) }.getOrNull()
        }.sortedWith(compareByDescending<PresetSnapshot> { it.createdAtMs }.thenByDescending { it.snapshotId })
    }

    fun load(presetId: String, snapshotId: String): PresetSnapshot? {
        val file = snapshotFile(presetId, snapshotId) ?: return null
        if (!file.isFile) return null
        return runCatching { json.decodeFromString<PresetSnapshot>(file.readText()) }
            .getOrNull()
            ?.takeIf { it.presetId == presetId && it.snapshotId == snapshotId }
    }

    /** 把快照里的 Skill 文件恢复到 skillsRoot；返回 false 表示没有可恢复的文件或复制失败。 */
    fun restoreSkillFiles(snapshot: PresetSnapshot, targetName: String? = snapshot.skillName): Boolean {
        val name = targetName?.takeIf { it.matches(Regex("[A-Za-z0-9._-]{1,120}")) } ?: return false
        val source = filesDir(snapshot.presetId, snapshot.snapshotId) ?: return false
        if (!snapshot.skillFilesPresent || !source.isDirectory) return false
        val target = File(skillsRoot, name)
        val staging = File(skillsRoot, ".${name}.rollback-staging")
        val backup = File(skillsRoot, ".${name}.rollback-backup")
        staging.deleteRecursively()
        backup.deleteRecursively()
        if (!copyTreeSafely(source, staging)) {
            staging.deleteRecursively()
            return false
        }
        val hadTarget = target.exists()
        if (hadTarget && !target.renameTo(backup)) {
            staging.deleteRecursively()
            return false
        }
        val moved = staging.renameTo(target)
        if (!moved) {
            if (hadTarget) backup.renameTo(target)
            staging.deleteRecursively()
            return false
        }
        backup.deleteRecursively()
        return true
    }

    /** 回滚到“安装前”快照时删除安装过程生成的 Skill 目录。 */
    fun deleteInstalledSkillFiles(skillName: String?) {
        val name = skillName?.takeIf { it.matches(Regex("[A-Za-z0-9._-]{1,120}")) } ?: return
        val target = File(skillsRoot, name)
        if (target.parentFile?.canonicalFile == skillsRoot.canonicalFile) target.deleteRecursively()
    }

    private fun copyTreeSafely(source: File, target: File): Boolean {
        if (!source.isDirectory) return false
        var files = 0
        var bytes = 0L
        fun copy(from: File, to: File): Boolean {
            if (files > MAX_FILES || bytes > MAX_BYTES) return false
            val children = from.listFiles() ?: return false
            if (children.isEmpty()) {
                to.mkdirs()
                return true
            }
            if (!to.exists() && !to.mkdirs()) return false
            for (child in children) {
                // 只允许 source 子树内的普通文件/目录，避免跟随符号链接拷出目录外文件。
                if (!child.canonicalFile.path.startsWith(source.canonicalFile.path + File.separator)) return false
                if (child.isDirectory) {
                    if (!copy(child, File(to, child.name))) return false
                } else if (child.isFile) {
                    files += 1
                    val size = child.length()
                    bytes += size
                    if (files > MAX_FILES || bytes > MAX_BYTES) return false
                    child.inputStream().use { input ->
                        File(to, child.name).outputStream().use { output -> input.copyTo(output) }
                    }
                }
            }
            return true
        }
        return runCatching { copy(source, target) }.getOrDefault(false)
    }

    private fun writeAtomically(file: File, content: String): Boolean {
        val tmp = File(file.parentFile, ".${file.name}.tmp")
        return runCatching {
            file.parentFile?.mkdirs()
            tmp.writeText(content)
            if (!tmp.renameTo(file)) {
                file.delete()
                if (!tmp.renameTo(file)) {
                    tmp.delete()
                    return false
                }
            }
            true
        }.getOrElse {
            runCatching { tmp.delete() }
            false
        }
    }

    private fun prune(dir: File) {
        val all = dir.listFiles()?.filter { it.isFile && it.name.endsWith(".json") }?.mapNotNull { file ->
            runCatching { json.decodeFromString<PresetSnapshot>(file.readText()) }.getOrNull()
        }?.sortedWith(compareByDescending<PresetSnapshot> { it.createdAtMs }.thenByDescending { it.snapshotId })
            ?: return
        all.drop(MAX_SNAPSHOTS_PER_PRESET).forEach { old ->
            runCatching { snapshotFile(old.presetId, old.snapshotId)?.delete() }
            runCatching { filesDir(old.presetId, old.snapshotId)?.deleteRecursively() }
        }
    }

    companion object {
        const val MAX_SNAPSHOTS_PER_PRESET = 10
        private const val MAX_FILES = 256
        private const val MAX_BYTES = 4L * 1024 * 1024
    }
}
