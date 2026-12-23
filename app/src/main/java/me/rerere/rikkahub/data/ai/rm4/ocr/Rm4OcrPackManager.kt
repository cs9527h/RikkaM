package me.rerere.rikkahub.data.ai.rm4.ocr

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import me.rerere.common.util.formatExceptionForLog
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

private const val TAG = "Rm4OcrPack"
private const val PREFS_NAME = "rm4_ocr_pack"
private const val KEY_MIRROR = "mirror_base"
private const val PACK_ROOT = "rm4_ocr_pack"
private const val PACK_VERSION = "tess-5.1.1-chi-sim-fast-4.0.0"
private const val MARKER_NAME = "pack.lock"

/** 可选离线 OCR 资源包里的单个文件。基础 APK 不包含这些文件，按需下载到应用私有目录。 */
data class Rm4OcrPackFile(
    val path: String,
    val urls: List<String>,
    val sha256: String,
    val size: Long,
    val mime: String,
)

/** 固定版本、固定校验和的 OCR 离线资源包清单，避免下载到被替换的脚本或模型。 */
object Rm4OcrPackSpec {
    const val VERSION = PACK_VERSION
    const val LANGUAGE = "chi_sim"
    private const val TESSERACT_JS = "5.1.1"

    val files: List<Rm4OcrPackFile> = listOf(
        Rm4OcrPackFile(
            path = "tesseract.min.js",
            urls = listOf(
                "https://cdn.jsdelivr.net/npm/tesseract.js@$TESSERACT_JS/dist/tesseract.min.js",
                "https://fastly.jsdelivr.net/npm/tesseract.js@$TESSERACT_JS/dist/tesseract.min.js",
            ),
            sha256 = "a8e29918d098b2b06e1012bdaeffb4aec0445c5d5654709023e0bd1f442a80e8",
            size = 66_695,
            mime = "application/javascript",
        ),
        Rm4OcrPackFile(
            path = "worker.min.js",
            urls = listOf(
                "https://cdn.jsdelivr.net/npm/tesseract.js@$TESSERACT_JS/dist/worker.min.js",
                "https://fastly.jsdelivr.net/npm/tesseract.js@$TESSERACT_JS/dist/worker.min.js",
            ),
            sha256 = "aca1229639fc9907d86f96e825955a2b7c5716d17f3bc3acd71f9c7ab66181fc",
            size = 123_724,
            mime = "application/javascript",
        ),
        Rm4OcrPackFile(
            path = "tesseract-core-simd-lstm.wasm.js",
            urls = listOf(
                "https://cdn.jsdelivr.net/npm/tesseract.js-core@$TESSERACT_JS/tesseract-core-simd-lstm.wasm.js",
                "https://fastly.jsdelivr.net/npm/tesseract.js-core@$TESSERACT_JS/tesseract-core-simd-lstm.wasm.js",
            ),
            sha256 = "ce20eda9533cbed1e6c2b4276fbae1e0adc61b6754b5513084be601787b457cf",
            size = 3_938_657,
            mime = "application/javascript",
        ),
        Rm4OcrPackFile(
            path = "tessdata/chi_sim.traineddata.gz",
            urls = listOf(
                "https://tessdata.projectnaptha.com/4.0.0_fast/chi_sim.traineddata.gz",
                "https://cdn.jsdelivr.net/gh/naptha/tessdata@gh-pages/4.0.0_fast/chi_sim.traineddata.gz",
                "https://fastly.jsdelivr.net/gh/naptha/tessdata@gh-pages/4.0.0_fast/chi_sim.traineddata.gz",
            ),
            sha256 = "3aa140069a09796b8cb8d3ccd0c052e8ed67f20cddb24b70ffa3344b3b94346b",
            size = 1_730_011,
            mime = "application/octet-stream",
        ),
    )

    val totalBytes: Long = files.sumOf { it.size }
    const val DOWNLOAD_MARGIN_BYTES: Long = 3L * 1024 * 1024

    /**
     * 镜像目录约定：`<mirrorBase>/<VERSION>/<path>`，例如
     * `https://your-host/rikkam/ocr/tess-5.1.1-chi-sim-fast-4.0.0/worker.min.js`。
     * 镜像只接受 http/https；不可信协议直接忽略并回退到内置地址。
     */
    fun downloadCandidates(file: Rm4OcrPackFile, mirrorBase: String?): List<String> {
        val mirror = mirrorBase?.trim()?.trimEnd('/')
        val fromMirror = if (mirror != null && (mirror.startsWith("https://") || mirror.startsWith("http://"))) {
            listOf("$mirror/$VERSION/${file.path}")
        } else {
            emptyList()
        }
        return (fromMirror + file.urls).distinct()
    }

    fun isAllowedPackPath(path: String): Boolean = files.any { it.path == path }
}

data class Rm4OcrPackStatus(
    val installed: Boolean,
    val verified: Boolean,
    val totalBytes: Long,
    val installedBytes: Long,
    val installedAt: Long?,
    val mirrorBase: String?,
) {
    val complete: Boolean get() = installed && verified
}

data class Rm4OcrDownloadProgress(
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val currentPath: String,
) {
    val fraction: Float
        get() = if (totalBytes <= 0L) 0f else (bytesDownloaded.toFloat() / totalBytes).coerceIn(0f, 1f)
}

/** 本地 OCR 资源包的存储、下载校验、完整性与删除管理。 */
object Rm4OcrPackManager {
    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private fun packRoot(context: Context): File = File(context.filesDir, PACK_ROOT)
    private fun packDir(context: Context): File = File(packRoot(context), Rm4OcrPackSpec.VERSION)
    private fun stagingDir(context: Context): File = File(context.cacheDir, "$PACK_ROOT/staging")
    private fun markerFile(context: Context): File = File(packDir(context), MARKER_NAME)

    fun mirrorBase(context: Context): String? =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_MIRROR, null)
            ?.trim()
            ?.takeIf { it.startsWith("https://") || it.startsWith("http://") }

    fun setMirrorBase(context: Context, value: String?) {
        val cleaned = value?.trim()?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_MIRROR, cleaned).apply()
    }

    fun packFile(context: Context, relativePath: String): File? {
        if (!Rm4OcrPackSpec.isAllowedPackPath(relativePath)) return null
        return File(packDir(context), relativePath)
    }

    /** 快速检查资源包是否已安装且文件大小齐全；哈希完整性在 [verifyInstalled] 中做深度校验。 */
    fun isInstalled(context: Context): Boolean {
        val dir = packDir(context)
        if (!markerFile(context).isFile) return false
        return Rm4OcrPackSpec.files.all { spec ->
            val file = File(dir, spec.path)
            file.isFile && file.length() == spec.size
        }
    }

    suspend fun verifyInstalled(context: Context): Boolean = verifyManifest(context, Rm4OcrPackSpec.files)

    /** 校验指定清单的已安装文件大小与 SHA-256；供正式清单与端到端测试共用同一逻辑。 */
    internal suspend fun verifyManifest(context: Context, files: List<Rm4OcrPackFile>): Boolean = withContext(Dispatchers.IO) {
        val dir = packDir(context)
        if (!markerFile(context).isFile) return@withContext false
        files.all { spec ->
            val file = File(dir, spec.path)
            file.isFile && file.length() == spec.size && sha256(file) == spec.sha256
        }
    }

    suspend fun status(context: Context, deepVerify: Boolean = true): Rm4OcrPackStatus = withContext(Dispatchers.IO) {
        val dir = packDir(context)
        val installed = isInstalled(context)
        val verified = when {
            !installed -> false
            deepVerify -> Rm4OcrPackSpec.files.all { spec ->
                val file = File(dir, spec.path)
                file.isFile && sha256(file) == spec.sha256
            }
            else -> true
        }
        val installedBytes = Rm4OcrPackSpec.files.sumOf { spec ->
            File(dir, spec.path).takeIf { it.isFile }?.length() ?: 0L
        }
        Rm4OcrPackStatus(
            installed = installed,
            verified = verified,
            totalBytes = Rm4OcrPackSpec.totalBytes,
            installedBytes = installedBytes,
            installedAt = markerFile(context).takeIf { it.isFile }?.lastModified(),
            mirrorBase = mirrorBase(context),
        )
    }

    /**
     * 下载并校验完整资源包。所有文件先写入临时目录，逐个校验 SHA-256 和大小，
     * 全部成功后才原子替换正式目录；失败不会破坏已安装的旧包。
     */
    suspend fun install(
        context: Context,
        onProgress: (Rm4OcrDownloadProgress) -> Unit = {},
    ): Result<Unit> = installManifest(context, Rm4OcrPackSpec.files, onProgress)

    /** 按给定清单执行下载、校验、原子切换；测试通过本地 HTTP 镜像验证完整生命周期，生产固定使用 [Rm4OcrPackSpec.files]。 */
    internal suspend fun installManifest(
        context: Context,
        files: List<Rm4OcrPackFile>,
        onProgress: (Rm4OcrDownloadProgress) -> Unit = {},
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val staging = stagingDir(appContext)
        staging.deleteRecursively()
        if (!staging.mkdirs() && !staging.isDirectory) {
            return@withContext Result.failure(IllegalStateException("无法创建 OCR 资源包临时目录"))
        }
        val mirror = mirrorBase(appContext)
        val totalBytes = files.sumOf { it.size }.coerceAtLeast(0L)
        var completed = 0L
        try {
            files.forEach { spec ->
                var lastError: Throwable? = null
                var saved = false
                for (url in Rm4OcrPackSpec.downloadCandidates(spec, mirror)) {
                    currentCoroutineContext().ensureActive()
                    val target = File(staging, spec.path).also { it.parentFile?.mkdirs() }
                    val tmp = File(target.parentFile, "${target.name}.part")
                    try {
                        downloadToFile(url, tmp, spec, completed, totalBytes, onProgress)
                        if (tmp.length() != spec.size) {
                            throw IllegalStateException("文件大小与清单不一致")
                        }
                        val digest = sha256(tmp)
                        if (!digest.equals(spec.sha256, ignoreCase = true)) {
                            throw IllegalStateException("文件 SHA-256 校验失败")
                        }
                        if (target.exists()) target.delete()
                        if (!tmp.renameTo(target)) {
                            tmp.copyTo(target, overwrite = true)
                            tmp.delete()
                        }
                        saved = true
                        break
                    } catch (e: Throwable) {
                        lastError = e
                        tmp.delete()
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        Log.w(TAG, formatExceptionForLog("ocrPack.download", e))
                    }
                }
                if (!saved) {
                    throw lastError ?: IllegalStateException("所有下载源均不可用: ${spec.path}")
                }
                completed += spec.size
                onProgress(Rm4OcrDownloadProgress(completed, totalBytes, spec.path))
            }

            val dir = packDir(appContext)
            val backup = File(appContext.cacheDir, "$PACK_ROOT/previous")
            backup.deleteRecursively()
            val hadPrevious = dir.exists()
            if (hadPrevious && !dir.renameTo(backup)) {
                throw IllegalStateException("无法备份旧 OCR 资源包，已中止更新以保留原版本")
            }
            try {
                dir.parentFile?.mkdirs()
                if (!staging.renameTo(dir)) {
                    staging.copyRecursively(dir, overwrite = true)
                    staging.deleteRecursively()
                }
                File(dir, MARKER_NAME).writeText(
                    """{"version":"${Rm4OcrPackSpec.VERSION}","installedAt":${System.currentTimeMillis()}}"""
                )
                backup.deleteRecursively()
            } catch (switchError: Throwable) {
                // 新目录写入或标记失败时回滚到旧版本，避免更新失败导致原本可用的资源包丢失。
                dir.deleteRecursively()
                if (hadPrevious && backup.exists()) backup.renameTo(dir)
                throw switchError
            }
            Result.success(Unit)
        } catch (e: Throwable) {
            staging.deleteRecursively()
            if (e is kotlinx.coroutines.CancellationException) throw e
            Log.w(TAG, formatExceptionForLog("ocrPack.install", e))
            Result.failure(e)
        }
    }

    fun delete(context: Context): Boolean {
        val appContext = context.applicationContext
        // 清理整个包根目录，避免旧版本/降级残留占用存储。
        val removedPack = packRoot(appContext).deleteRecursively()
        // 清理整个 cache 根（staging/previous 及空父目录），避免删除后仍留下包目录残留。
        File(appContext.cacheDir, PACK_ROOT).deleteRecursively()
        stagingDir(appContext).deleteRecursively()
        return removedPack
    }

    private suspend fun downloadToFile(
        url: String,
        target: File,
        spec: Rm4OcrPackFile,
        completedBefore: Long,
        totalBytes: Long,
        onProgress: (Rm4OcrDownloadProgress) -> Unit,
    ) {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "*/*")
            .header("User-Agent", "RikkaM-OCR-Pack/${Rm4OcrPackSpec.VERSION}")
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("HTTP ${response.code}")
            }
            val body = response.body
            var written = 0L
            FileOutputStream(target).use { output ->
                body.byteStream().use { input ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        written += read
                        if (written > spec.size + 64L * 1024) {
                            throw IllegalStateException("下载内容超出清单大小")
                        }
                        output.write(buffer, 0, read)
                        onProgress(
                            Rm4OcrDownloadProgress(
                                bytesDownloaded = completedBefore + written,
                                totalBytes = totalBytes,
                                currentPath = spec.path,
                            )
                        )
                    }
                    output.flush()
                }
            }
        }
    }

    internal fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}