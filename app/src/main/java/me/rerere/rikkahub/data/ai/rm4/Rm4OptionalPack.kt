package me.rerere.rikkahub.data.ai.rm4

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

@Serializable
data class Rm4OptionalPackFile(
    val path: String,
    val size: Long,
    val sha256: String,
    val url: String,
)

@Serializable
data class Rm4OptionalPackCapability(
    val id: String,
    val title: String,
    val operations: List<String>,
    val description: String = "",
)

@Serializable
data class Rm4OptionalPackManifest(
    val schemaVersion: Int = 1,
    val id: String,
    val version: Int,
    val title: String,
    val description: String = "",
    val entry: String,
    val files: List<Rm4OptionalPackFile>,
    val capabilities: List<Rm4OptionalPackCapability>,
)

data class Rm4OptionalPackState(
    val packId: String,
    val version: Int,
    val title: String,
    val installedAt: Long,
    val rulesCount: Int,
    val filesBytes: Long,
    val verified: Boolean,
    val capabilities: List<String>,
)

/** 已安装并校验通过的声明式能力包运行时；仅暴露规则与能力声明，不执行包内代码。 */
object Rm4OptionalPackRuntime {
    data class ActivePack(
        val packId: String,
        val version: Int,
        val title: String,
        val capabilities: Set<String>,
        val rules: List<Rm4Symbolic.Rm4SymbolicRule>,
    )

    @Volatile
    private var active: List<ActivePack> = emptyList()

    internal fun update(packs: List<ActivePack>) {
        active = packs
    }

    fun activePacks(): List<ActivePack> = active

    fun activeCapabilityIds(): Set<String> = active.flatMapTo(linkedSetOf()) { it.capabilities }

    fun rules(): List<Rm4Symbolic.Rm4SymbolicRule> = active.flatMap { it.rules }

    fun toJsonArray(): JsonArray = JsonArray(active.map { pack ->
        JsonObject(linkedMapOf(
            "pack_id" to JsonPrimitive(pack.packId),
            "version" to JsonPrimitive(pack.version),
            "title" to JsonPrimitive(pack.title),
            "capabilities" to JsonArray(pack.capabilities.map { JsonPrimitive(it) }),
            "rules_count" to JsonPrimitive(pack.rules.size),
            "executable_code" to JsonPrimitive(false),
        ))
    })

    fun resetForTest() {
        active = emptyList()
    }
}

/**
 * RM4 可选能力包生命周期管理：下载清单 → 逐文件大小/SHA-256 校验 → 严格声明式规则解析 →
 * 原子替换（失败回滚旧版本）→ 卸载 → 重新安装。只接受同源 https（测试允许 loopback http），
 * 只允许 JSON 数据文件，不执行任何包内脚本/字节码。
 */
object Rm4OptionalPackManager {
    private const val ROOT_DIR = "rm4-optional-packs"
    private const val STAGING_DIR = "rm4-optional-packs-staging"
    private const val BACKUP_DIR = "rm4-optional-packs-backup"
    private const val MANIFEST_FILE = "pack-manifest.json"
    private const val FILES_DIR = "files"
    private const val MARKER_FILE = ".installed"
    private const val MAX_MANIFEST_BYTES = 64 * 1024L
    private const val MAX_FILE_BYTES = 4 * 1024 * 1024L
    private const val MAX_TOTAL_BYTES = 8 * 1024 * 1024L
    private const val MAX_RULES_FILE_BYTES = 512 * 1024L
    private const val MAX_RULES = 64

    private val JSON = Json { encodeDefaults = true; ignoreUnknownKeys = false }
    private val PACK_ID = Regex("^[a-z0-9][a-z0-9._-]{1,47}$")
    private val SHA256 = Regex("^[0-9a-f]{64}$")
    private val SAFE_PATH = Regex("^[a-z0-9][a-z0-9._-]*(/[a-z0-9][a-z0-9._-]*)*$")

    private fun root(context: Context): File = File(context.filesDir, ROOT_DIR)
    private fun packDir(context: Context, id: String): File = File(root(context), id)
    private fun stagingRoot(context: Context): File = File(context.cacheDir, STAGING_DIR)
    private fun backupRoot(context: Context): File = File(context.cacheDir, BACKUP_DIR)

    private fun isLoopback(host: String): Boolean =
        host.equals("localhost", ignoreCase = true) || host == "127.0.0.1" || host == "::1" || host == "[::1]"

    private fun validateUrl(url: URL) {
        val protocol = url.protocol.lowercase()
        if (protocol != "https" && !(protocol == "http" && isLoopback(url.host))) {
            throw IllegalArgumentException("可选能力包仅允许 https（本地测试允许 loopback http）")
        }
        if (url.host.isNullOrBlank() || !url.userInfo.isNullOrBlank()) throw IllegalArgumentException("可选能力包 URL 不合法")
        if (url.ref != null) throw IllegalArgumentException("可选能力包 URL 不允许片段")
    }

    private fun resolveSameOrigin(base: URL, reference: String): URL {
        if (reference.isBlank() || reference.length > 512 || reference.any { it == '\r' || it == '\n' }) {
            throw IllegalArgumentException("资源 URL 不合法")
        }
        val resolved = URL(base, reference)
        validateUrl(resolved)
        val basePort = if (base.port != -1) base.port else if (base.protocol.equals("https", true)) 443 else 80
        val resolvedPort = if (resolved.port != -1) resolved.port else if (resolved.protocol.equals("https", true)) 443 else 80
        if (!base.protocol.equals(resolved.protocol, true) ||
            !base.host.equals(resolved.host, true) || basePort != resolvedPort
        ) {
            throw IllegalArgumentException("资源必须与清单同源：$reference")
        }
        return resolved
    }

    private fun validatePath(path: String): String {
        val cleaned = path.trim()
        if (cleaned.isEmpty() || cleaned.length > 128 || cleaned.contains("..") || cleaned.contains('\\') ||
            cleaned.startsWith("/") || !SAFE_PATH.matches(cleaned)
        ) {
            throw IllegalArgumentException("资源路径不合法：$path")
        }
        if (!cleaned.endsWith(".json")) throw IllegalArgumentException("可选能力包只允许 JSON 数据文件：$path")
        return cleaned
    }

    private fun validateManifest(manifest: Rm4OptionalPackManifest, manifestUrl: URL? = null) {
        if (manifest.schemaVersion != 1) throw IllegalArgumentException("不支持的能力包 schemaVersion=${manifest.schemaVersion}")
        if (!PACK_ID.matches(manifest.id)) throw IllegalArgumentException("能力包 ID 不合法：${manifest.id}")
        if (manifest.version !in 1..1_000_000) throw IllegalArgumentException("能力包版本必须为 1..1000000 的正整数")
        if (manifest.title.isBlank() || manifest.title.length > 80) throw IllegalArgumentException("能力包标题为空或过长")
        if (manifest.description.length > 400) throw IllegalArgumentException("能力包说明过长")
        if (manifest.files.isEmpty() || manifest.files.size > 32) throw IllegalArgumentException("能力包文件数量必须在 1..32")
        if (manifest.capabilities.isEmpty() || manifest.capabilities.size > 4) throw IllegalArgumentException("能力包能力声明数量必须在 1..4")
        val paths = mutableSetOf<String>()
        var total = 0L
        for (file in manifest.files) {
            val path = validatePath(file.path)
            if (!paths.add(path)) throw IllegalArgumentException("能力包文件路径重复：$path")
            if (file.size !in 1..MAX_FILE_BYTES) throw IllegalArgumentException("文件大小超出限制：$path")
            if (!SHA256.matches(file.sha256.lowercase())) throw IllegalArgumentException("文件 SHA-256 格式错误：$path")
            if (manifestUrl != null) {
                resolveSameOrigin(manifestUrl, file.url)
            } else if (file.url.isBlank() || file.url.length > 512 || file.url.any { it == '\r' || it == '\n' }) {
                throw IllegalArgumentException("文件 URL 不合法：$path")
            }
            total += file.size
            if (total > MAX_TOTAL_BYTES) throw IllegalArgumentException("能力包总大小超过限制")
        }
        val entry = validatePath(manifest.entry)
        if (entry !in paths) throw IllegalArgumentException("能力包 entry 不在文件清单中")
        val capIds = mutableSetOf<String>()
        for (cap in manifest.capabilities) {
            if (!capIds.add(cap.id)) throw IllegalArgumentException("能力声明重复：${cap.id}")
            if (!Rm4ScienceCapabilityRegistry.optionalPackCapabilityOperations.containsKey(cap.id)) {
                throw IllegalArgumentException("能力包不允许声明能力：${cap.id}")
            }
            if (cap.title.isBlank() || cap.title.length > 80 || cap.description.length > 300) {
                throw IllegalArgumentException("能力声明标题/说明不合法：${cap.id}")
            }
            val allowedOps = Rm4ScienceCapabilityRegistry.optionalPackCapabilityOperations.getValue(cap.id).toSet()
            if (cap.operations.isEmpty() || cap.operations.any { it !in allowedOps }) {
                throw IllegalArgumentException("能力 ${cap.id} 声明了不支持的操作：${cap.operations.joinToString()}")
            }
        }
    }

    private fun parseManifest(raw: String): Rm4OptionalPackManifest =
        JSON.decodeFromString(Rm4OptionalPackManifest.serializer(), raw)

    private fun validateRulesFile(bytes: ByteArray): List<Rm4Symbolic.Rm4SymbolicRule> {
        if (bytes.isEmpty() || bytes.size > MAX_RULES_FILE_BYTES) throw IllegalArgumentException("规则文件为空或超过大小限制")
        val root = runCatching { JSON.parseToJsonElement(bytes.toString(Charsets.UTF_8)) }
            .getOrElse { throw IllegalArgumentException("规则文件不是合法 JSON") } as? JsonObject
            ?: throw IllegalArgumentException("规则文件顶层必须是对象")
        val unknownRoot = root.keys.filterNot { it == "rules" }
        if (unknownRoot.isNotEmpty()) throw IllegalArgumentException("规则文件存在未知字段：${unknownRoot.joinToString()}")
        val array = root["rules"] as? JsonArray ?: throw IllegalArgumentException("规则文件缺少 rules 数组")
        if (array.isEmpty() || array.size > MAX_RULES) throw IllegalArgumentException("规则数量必须在 1..$MAX_RULES")
        val rules = array.mapIndexed { index, element ->
            val obj = element as? JsonObject ?: throw IllegalArgumentException("规则 ${index + 1} 必须是对象")
            val unknown = obj.keys.filterNot { it == "pattern" || it == "replacement" || it == "description" }
            if (unknown.isNotEmpty()) throw IllegalArgumentException("规则 ${index + 1} 存在未知字段：${unknown.joinToString()}")
            val pattern = (obj["pattern"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                ?: throw IllegalArgumentException("规则 ${index + 1} 缺少字符串 pattern")
            val replacement = (obj["replacement"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                ?: throw IllegalArgumentException("规则 ${index + 1} 缺少字符串 replacement")
            val description = (obj["description"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.take(160) ?: ""
            Rm4Symbolic.Rm4SymbolicRule(pattern, replacement, description)
        }
        Rm4Symbolic.validateRules(rules).getOrElse { throw IllegalArgumentException("规则校验失败：${it.message}") }
        return rules
    }

    private fun readLimited(url: URL, maxBytes: Long): ByteArray {
        val connection = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            instanceFollowRedirects = false
            useCaches = false
            setRequestProperty("Accept", "application/json, */*")
            setRequestProperty("Cache-Control", "no-cache")
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IllegalStateException("资源下载失败 HTTP $code")
            val declared = connection.contentLengthLong
            if (declared > maxBytes) throw IllegalStateException("资源超过大小限制")
            val buffer = ByteArray(16 * 1024)
            val output = java.io.ByteArrayOutputStream()
            connection.inputStream.use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (output.size().toLong() + read > maxBytes) throw IllegalStateException("资源超过大小限制")
                    output.write(buffer, 0, read)
                }
            }
            return output.toByteArray()
        } finally {
            connection.disconnect()
        }
    }

    private fun downloadVerified(
        url: URL,
        target: File,
        expectedSize: Long,
        expectedSha256: String,
        onProgress: (Long, Long, String) -> Unit,
        completedBefore: Long,
        totalBytes: Long,
        path: String,
    ) {
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, "${target.name}.part")
        val digest = MessageDigest.getInstance("SHA-256")
        var totalRead = 0L
        var lastReported = 0L
        val connection = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 25_000
            instanceFollowRedirects = false
            useCaches = false
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IllegalStateException("资源下载失败 HTTP $code：$path")
            val declared = connection.contentLengthLong
            if (declared > expectedSize) throw IllegalStateException("文件大小与清单不一致：$path")
            connection.inputStream.use { input ->
                FileOutputStream(temp).use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        totalRead += read
                        if (totalRead > expectedSize) throw IllegalStateException("文件大小与清单不一致：$path")
                        digest.update(buffer, 0, read)
                        output.write(buffer, 0, read)
                        if (totalRead - lastReported >= 128 * 1024) {
                            lastReported = totalRead
                            onProgress(completedBefore + totalRead, totalBytes, path)
                        }
                    }
                    output.flush()
                }
            }
            if (totalRead != expectedSize) throw IllegalStateException("文件大小与清单不一致：$path")
            val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
            if (!actualSha.equals(expectedSha256, ignoreCase = true)) throw IllegalStateException("文件 SHA-256 校验失败：$path")
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            onProgress(completedBefore + expectedSize, totalBytes, path)
        } catch (e: Throwable) {
            temp.delete()
            throw e
        } finally {
            connection.disconnect()
        }
    }

    private fun verifyDir(dir: File, manifest: Rm4OptionalPackManifest, deep: Boolean = true): Pair<Boolean, List<Rm4Symbolic.Rm4SymbolicRule>> {
        if (!File(dir, MARKER_FILE).isFile) return false to emptyList()
        if (deep) {
            for (file in manifest.files) {
                val target = File(File(dir, FILES_DIR), file.path)
                if (!target.isFile || target.length() != file.size) return false to emptyList()
                val digest = MessageDigest.getInstance("SHA-256")
                target.inputStream().use { input ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        digest.update(buffer, 0, read)
                    }
                }
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actual.equals(file.sha256, ignoreCase = true)) return false to emptyList()
            }
        }
        val entryFile = File(File(dir, FILES_DIR), manifest.entry)
        if (!entryFile.isFile || entryFile.length() > MAX_RULES_FILE_BYTES) return false to emptyList()
        return runCatching { true to validateRulesFile(entryFile.readBytes()) }.getOrElse { false to emptyList() }
    }

    private fun readInstalledManifest(dir: File): Rm4OptionalPackManifest? {
        val file = File(dir, MANIFEST_FILE)
        if (!file.isFile || file.length() > MAX_MANIFEST_BYTES) return null
        return runCatching {
            val manifest = parseManifest(file.readText())
            validateManifest(manifest)
            manifest
        }.getOrNull()
    }

    suspend fun install(
        context: Context,
        manifestUrl: String,
        onProgress: (downloaded: Long, total: Long, path: String) -> Unit = { _, _, _ -> },
    ): Result<Rm4OptionalPackState> = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        runCatching {
            val base = URL(manifestUrl.trim())
            validateUrl(base)
            val manifestRaw = readLimited(base, MAX_MANIFEST_BYTES).toString(Charsets.UTF_8)
            val manifest = parseManifest(manifestRaw)
            validateManifest(manifest, base)

            val staging = stagingRoot(appContext)
            staging.deleteRecursively()
            if (!staging.mkdirs() && !staging.isDirectory) throw IllegalStateException("无法创建能力包临时目录")
            try {
                val filesDir = File(staging, FILES_DIR)
                val totalBytes = manifest.files.sumOf { it.size }
                var completed = 0L
                for (file in manifest.files) {
                    val resolved = resolveSameOrigin(base, file.url)
                    downloadVerified(
                        url = resolved,
                        target = File(filesDir, file.path),
                        expectedSize = file.size,
                        expectedSha256 = file.sha256,
                        onProgress = onProgress,
                        completedBefore = completed,
                        totalBytes = totalBytes,
                        path = file.path,
                    )
                    completed += file.size
                }
                validateRulesFile(File(filesDir, manifest.entry).readBytes())
                File(staging, MANIFEST_FILE).writeText(JSON.encodeToString(manifest))
                File(staging, MARKER_FILE).writeText(System.currentTimeMillis().toString())

                val destination = packDir(appContext, manifest.id)
                val backup = File(backupRoot(appContext), manifest.id)
                backup.deleteRecursively()
                backup.parentFile?.mkdirs()
                val hadPrevious = destination.exists()
                if (hadPrevious && !destination.renameTo(backup)) {
                    throw IllegalStateException("无法备份旧能力包，已中止更新")
                }
                try {
                    destination.parentFile?.mkdirs()
                    if (!staging.renameTo(destination)) {
                        staging.copyRecursively(destination, overwrite = true)
                        staging.deleteRecursively()
                    }
                    backup.deleteRecursively()
                } catch (switchError: Throwable) {
                    destination.deleteRecursively()
                    if (hadPrevious && backup.exists()) backup.renameTo(destination)
                    throw switchError
                }
            } catch (e: Throwable) {
                staging.deleteRecursively()
                throw e
            }
            reloadRuntime(appContext)
            val state = status(appContext).firstOrNull { it.packId == manifest.id }
                ?: throw IllegalStateException("安装后能力包状态不可读")
            if (!state.verified) throw IllegalStateException("安装后能力包完整性校验失败")
            state
        }
    }

    suspend fun verify(context: Context, packId: String): Boolean = withContext(Dispatchers.IO) {
        if (!PACK_ID.matches(packId)) return@withContext false
        val dir = packDir(context.applicationContext, packId)
        val manifest = readInstalledManifest(dir) ?: return@withContext false
        if (manifest.id != packId) return@withContext false
        verifyDir(dir, manifest, deep = true).first
    }

    suspend fun status(context: Context, deepVerify: Boolean = true): List<Rm4OptionalPackState> = withContext(Dispatchers.IO) {
        val root = root(context.applicationContext)
        val dirs = root.listFiles()?.filter { it.isDirectory }?.sortedBy { it.name }.orEmpty()
        dirs.mapNotNull { dir ->
            val manifest = readInstalledManifest(dir) ?: return@mapNotNull Rm4OptionalPackState(
                packId = dir.name, version = 0, title = dir.name, installedAt = 0L,
                rulesCount = 0, filesBytes = 0L, verified = false, capabilities = emptyList(),
            )
            val (verified, rules) = verifyDir(dir, manifest, deep = deepVerify)
            Rm4OptionalPackState(
                packId = manifest.id,
                version = manifest.version,
                title = manifest.title,
                installedAt = File(dir, MARKER_FILE).takeIf { it.isFile }?.lastModified() ?: 0L,
                rulesCount = rules.size,
                filesBytes = manifest.files.sumOf { it.size },
                verified = verified,
                capabilities = manifest.capabilities.map { it.id },
            )
        }
    }

    suspend fun delete(context: Context, packId: String): Boolean = withContext(Dispatchers.IO) {
        if (!PACK_ID.matches(packId)) return@withContext false
        val appContext = context.applicationContext
        val dir = packDir(appContext, packId)
        val deleted = if (dir.exists()) dir.deleteRecursively() else true
        reloadRuntime(appContext)
        deleted && !dir.exists()
    }

    suspend fun deleteAll(context: Context) = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        root(appContext).deleteRecursively()
        stagingRoot(appContext).deleteRecursively()
        backupRoot(appContext).deleteRecursively()
        Rm4OptionalPackRuntime.resetForTest()
    }

    /** 从磁盘重新加载所有通过完整性校验的能力包，更新能力注册表与规则运行时。 */
    suspend fun reloadRuntime(context: Context): List<Rm4OptionalPackState> = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val states = status(appContext, deepVerify = true)
        val active = mutableListOf<Rm4OptionalPackRuntime.ActivePack>()
        for (state in states) {
            if (!state.verified) continue
            val dir = packDir(appContext, state.packId)
            val manifest = readInstalledManifest(dir) ?: continue
            val (ok, rules) = verifyDir(dir, manifest, deep = true)
            if (!ok) continue
            active += Rm4OptionalPackRuntime.ActivePack(
                packId = manifest.id,
                version = manifest.version,
                title = manifest.title,
                capabilities = manifest.capabilities.map { it.id }.toSet(),
                rules = rules,
            )
        }
        Rm4OptionalPackRuntime.update(active)
        states
    }
}
