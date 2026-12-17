package me.rerere.rikkahub.data.extension

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * RM3-050 可选扩展管理器：从本地扩展目录按需发现，安装/卸载只持久化元数据与清单，
 * 不启动任何外部运行时；版本/ABI 不满足或空间不足时明确拒绝并给出原因。
 */
class OptionalExtensionManager(
    private val rootDir: File,
    private val appVersion: String,
    private val deviceAbis: List<String>,
    private val runtimeApproved: Boolean = false,
    private val nowEpochMs: () -> Long = { System.currentTimeMillis() },
) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }
    private val mutex = Mutex()
    private val stateFile = File(rootDir, "state.json")
    private val catalogDir = File(rootDir, "catalog")
    private val installedDir = File(rootDir, "installed")

    private val _state = MutableStateFlow(loadState())
    val state: StateFlow<OptionalExtensionHostState> = _state.asStateFlow()

    /** 扩展目录按需发现：只读取 catalog/<id>/manifest.json，坏文件跳过，不联网。 */
    suspend fun discover(): List<DiscoveredExtension> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            catalogDir.listFiles()
                ?.filter { it.isDirectory }
                ?.mapNotNull { dir -> readManifest(File(dir, MANIFEST_FILE)) }
                ?.map { manifest ->
                    DiscoveredExtension(
                        manifest = manifest,
                        compatibility = OptionalExtensionPolicy.evaluate(
                            manifest = manifest,
                            appVersion = appVersion,
                            deviceAbis = deviceAbis,
                            runtimeApproved = runtimeApproved,
                        ),
                        installedVersion = current.installedVersion(manifest.id),
                    )
                }
                ?.sortedBy { it.manifest.name.lowercase() }
                .orEmpty()
        }
    }

    suspend fun install(manifest: OptionalExtensionManifest): ExtensionInstallOutcome = withContext(Dispatchers.IO) {
        mutex.withLock {
            val outcome = OptionalExtensionPolicy.planInstall(
                manifest = manifest,
                state = _state.value,
                appVersion = appVersion,
                deviceAbis = deviceAbis,
                availableBytes = rootDir.usableSpaceOrZero(),
                runtimeApproved = runtimeApproved,
                nowEpochMs = nowEpochMs(),
            )
            if (outcome !is ExtensionInstallOutcome.Installed) return@withLock outcome
            val targetDir = File(installedDir, manifest.id)
            val targetFile = File(targetDir, MANIFEST_FILE)
            try {
                targetDir.mkdirs()
                targetFile.writeText(json.encodeToString(manifest))
                persistState(outcome.state)
                _state.value = outcome.state
                outcome
            } catch (e: Exception) {
                targetFile.delete()
                targetDir.delete()
                ExtensionInstallOutcome.Rejected(ExtensionInstallOutcome.Reason.IO_ERROR)
            }
        }
    }

    /** RM3-112：可选组件占用独立统计，按扩展 id 汇总 installed 目录字节。 */
    suspend fun storageUsage(): OptionalExtensionStorageUsage = withContext(Dispatchers.IO) {
        mutex.withLock {
            val installed = installedDir.listFiles()
                ?.filter { it.isDirectory }
                ?.associate { it.name to it.recursiveBytes() }
                .orEmpty()
            val catalogBytes = catalogDir.recursiveBytes()
            val stateBytes = if (stateFile.isFile) stateFile.length() else 0L
            OptionalExtensionStorageUsage(
                totalBytes = installed.values.sum() + catalogBytes + stateBytes,
                installedBytes = installed,
                catalogBytes = catalogBytes,
                stateBytes = stateBytes,
            )
        }
    }

    private fun File.recursiveBytes(): Long {
        if (!exists()) return 0L
        if (isFile) return length()
        return listFiles()?.sumOf { it.recursiveBytes() } ?: 0L
    }

    suspend fun uninstall(id: String): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            if (current.installed.none { it.id == id }) return@withLock false
            val updated = OptionalExtensionPolicy.uninstall(current, id)
            try {
                persistState(updated)
                _state.value = updated
                File(installedDir, id).deleteRecursively()
                true
            } catch (e: Exception) {
                false
            }
        }
    }

    private fun loadState(): OptionalExtensionHostState {
        return try {
            if (stateFile.isFile) json.decodeFromString<OptionalExtensionHostState>(stateFile.readText())
            else OptionalExtensionHostState()
        } catch (e: Exception) {
            OptionalExtensionHostState()
        }
    }

    private fun persistState(state: OptionalExtensionHostState) {
        rootDir.mkdirs()
        val temp = File(rootDir, "state.json.tmp")
        temp.writeText(json.encodeToString(state))
        if (!temp.renameTo(stateFile)) {
            stateFile.writeText(json.encodeToString(state))
            temp.delete()
        }
    }

    private fun readManifest(file: File): OptionalExtensionManifest? {
        if (!file.isFile) return null
        return try {
            json.decodeFromString<OptionalExtensionManifest>(file.readText())
        } catch (e: Exception) {
            null
        }
    }

    private fun File.usableSpaceOrZero(): Long = runCatching { usableSpace }.getOrDefault(0L)

    companion object {
        const val MANIFEST_FILE = "manifest.json"
    }
}
