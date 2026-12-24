package me.rerere.rikkahub.data.ai.tools.local

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import me.rerere.mediagen.model.ImageRole
import me.rerere.mediagen.model.MediaKind
import me.rerere.mediagen.provider.MediaGenerationParameter
import me.rerere.mediagen.provider.capabilities
import me.rerere.rikkahub.data.ai.UsageTag
import me.rerere.rikkahub.data.ai.rm4.Rm4Budget
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.files.FilesManager
import me.rerere.rikkahub.data.model.MediaCreationAsset
import me.rerere.rikkahub.data.model.MediaCreationAssetType
import me.rerere.rikkahub.data.model.MediaCreationParams
import me.rerere.rikkahub.data.model.MediaCreationRecord
import me.rerere.rikkahub.data.model.MediaCreationStatus
import me.rerere.rikkahub.data.model.canRetry
import me.rerere.rikkahub.data.repository.MediaCreationRepository
import me.rerere.rikkahub.service.MediaCreationService
import me.rerere.rikkahub.service.MediaCreationSubmission
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.UUID
import kotlin.uuid.Uuid

private const val MAX_PROMPT_CHARS = 4_000
private const val MAX_INPUT_IMAGES = 4
private const val MAX_OUTPUT_COUNT = 4
private const val MAX_INPUT_BYTES = 20L * 1024 * 1024
private const val POLL_INTERVAL_MS = 600L
private const val MAX_WAIT_MS = 5 * 60 * 1000L

internal fun buildGenerateImageTool(
    context: Context,
    settingsStore: SettingsStore,
    filesManager: FilesManager,
    client: OkHttpClient,
    mediaService: MediaCreationService,
    mediaRepository: MediaCreationRepository,
    budget: Rm4Budget? = null,
    requireApproval: Boolean = true,
    usageTag: UsageTag? = null,
): Tool = buildImageTool(
    context = context,
    settingsStore = settingsStore,
    filesManager = filesManager,
    client = client,
    mediaService = mediaService,
    mediaRepository = mediaRepository,
    budget = budget,
    requireApproval = requireApproval,
    usageTag = usageTag,
    edit = false,
)

internal fun buildEditImageTool(
    context: Context,
    settingsStore: SettingsStore,
    filesManager: FilesManager,
    client: OkHttpClient,
    mediaService: MediaCreationService,
    mediaRepository: MediaCreationRepository,
    budget: Rm4Budget? = null,
    requireApproval: Boolean = true,
    usageTag: UsageTag? = null,
): Tool = buildImageTool(
    context = context,
    settingsStore = settingsStore,
    filesManager = filesManager,
    client = client,
    mediaService = mediaService,
    mediaRepository = mediaRepository,
    budget = budget,
    requireApproval = requireApproval,
    usageTag = usageTag,
    edit = true,
)

private fun buildImageTool(
    context: Context,
    settingsStore: SettingsStore,
    filesManager: FilesManager,
    client: OkHttpClient,
    mediaService: MediaCreationService,
    mediaRepository: MediaCreationRepository,
    budget: Rm4Budget?,
    requireApproval: Boolean,
    usageTag: UsageTag?,
    edit: Boolean,
): Tool {
    val name = if (edit) "edit_image" else "generate_image"
    val description = if (edit) {
        "Edit or transform existing image(s) according to a natural-language instruction using the user's configured " +
            "image generation provider. The task is saved in Media Creation history, with progress, cancellation, " +
            "retry and re-editing. Returns generated image(s) directly embedded into the chat. " +
            "Paid calls respect the configured per-request budget; do not call unless the user asks to modify an image."
    } else {
        "Generate image(s) from a text prompt using the user's configured image generation provider. " +
            "The task is saved in Media Creation history, with progress, cancellation, retry and follow-up editing. " +
            "Returns generated image(s) directly embedded into the chat. Only call when the user explicitly asks " +
            "to create/draw an image; never use this for ordinary charts, circuit diagrams or math plots."
    }
    val parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("prompt", buildJsonObject {
                    put("type", "string")
                    put("description", "Detailed description of the desired image or edit instruction.")
                })
                put("image_urls", buildJsonObject {
                    put("type", "array")
                    put("description", "Reference/edit input images as public https URLs or local app image URLs (up to 4). " +
                        "Required for edit_image; optional reference images for generate_image only when the provider supports it.")
                    put("items", buildJsonObject { put("type", "string") })
                })
                put("resolution", buildJsonObject {
                    put("type", "string")
                    put("description", "Optional size such as 1024x1024 or 1536x1024, depending on provider support.")
                })
                put("aspect_ratio", buildJsonObject {
                    put("type", "string")
                    put("description", "Optional aspect ratio such as 1:1, 16:9 or 9:16 when supported.")
                })
                put("count", buildJsonObject {
                    put("type", "integer")
                    put("description", "Number of images, 1-$MAX_OUTPUT_COUNT. Default 1.")
                })
                put("model", buildJsonObject {
                    put("type", "string")
                    put("description", "Optional configured image model id. Omit to auto-select an enabled model.")
                })
            },
            required = listOf("prompt")
        )
    }
    return Tool(
        name = name,
        description = description,
        parameters = parameters,
        needsApproval = { requireApproval },
        sideEffects = true,
        execute = { args ->
            runImageTool(
                context = context,
                settingsStore = settingsStore,
                filesManager = filesManager,
                client = client,
                mediaService = mediaService,
                mediaRepository = mediaRepository,
                budget = budget,
                edit = edit,
                usageTag = usageTag,
                params = args.jsonObject,
            )
        },
    )
}

private suspend fun runImageTool(
    context: Context,
    settingsStore: SettingsStore,
    filesManager: FilesManager,
    client: OkHttpClient,
    mediaService: MediaCreationService,
    mediaRepository: MediaCreationRepository,
    budget: Rm4Budget?,
    edit: Boolean,
    usageTag: UsageTag?,
    params: JsonObject,
): List<UIMessagePart> {
    fun fail(code: String, message: String, extra: JsonObject? = null): List<UIMessagePart> = listOf(
        UIMessagePart.Text(buildJsonObject {
            put("success", false)
            put("error", code)
            put("message", message)
            extra?.forEach { (key, value) -> put(key, value) }
        }.toString())
    )
    val prompt = params["prompt"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
    if (prompt.isEmpty()) return fail("INVALID_PROMPT", "prompt 不能为空")
    if (prompt.length > MAX_PROMPT_CHARS) return fail("INVALID_PROMPT", "prompt 超过 $MAX_PROMPT_CHARS 字符")
    val rawUrls = (params["image_urls"] as? JsonArray)?.mapNotNull {
        (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.contentOrNull?.trim()?.takeIf(String::isNotEmpty)
    }.orEmpty()
    if (rawUrls.size > MAX_INPUT_IMAGES) return fail("TOO_MANY_IMAGES", "最多支持 $MAX_INPUT_IMAGES 张输入图片")
    if (edit && rawUrls.isEmpty()) return fail("IMAGE_REQUIRED", "edit_image 需要至少一张输入图片")
    val count = (params["count"] as? JsonPrimitive)?.intOrNull?.coerceIn(1, MAX_OUTPUT_COUNT) ?: 1
    val resolution = (params["resolution"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
    val aspectRatio = (params["aspect_ratio"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
    val requestedModel = (params["model"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    val settings = settingsStore.settingsFlow.value
    val configured = settings.mediaGenerationProviders.filter { provider ->
        provider.apiKey.isNotBlank() && provider.models.any { it.kind == MediaKind.IMAGE }
    }
    if (configured.isEmpty()) {
        return fail("NO_IMAGE_PROVIDER", "未配置可用的图像生成提供商，请先在「设置 → 媒体生成」中填写 API Key。")
    }
    val candidates = imageCandidates(configured, requestedModel, edit)
    if (candidates.isEmpty()) {
        return fail("NO_IMAGE_MODEL", "没有找到符合当前操作（${if (edit) "改图" else "生图"}）的可用图像模型。")
    }
    val budgetRejected = candidates.mapNotNull { candidate -> imageBudgetRejection(candidate, count, budget) }
    val selection = candidates.firstOrNull { imageBudgetRejection(it, count, budget) == null }
    if (selection == null) {
        val reason = budgetRejected.firstOrNull() ?: "没有可用模型"
        val code = if (reason.startsWith("BUDGET_EXCEEDED")) "BUDGET_EXCEEDED" else "BUDGET_COST_UNKNOWN"
        return fail(code, reason.substringAfter("：", reason))
    }
    val provider = selection.provider
    val model = selection.model
    val capabilities = provider.capabilities(MediaKind.IMAGE)
        ?: return fail("UNSUPPORTED_PROVIDER", "${provider.name} 不支持图像生成")
    if (edit && capabilities.imageRoles.isEmpty()) {
        return fail("NO_IMAGE_EDIT", "${provider.name} 当前图片接口不接受参考图片输入，无法改图。")
    }
    if (resolution != null && MediaGenerationParameter.RESOLUTION !in capabilities.parameters) {
        return fail("UNSUPPORTED_PARAMETER", "${provider.name} 当前图像接口不支持 resolution 参数，请移除后重试。")
    }
    if (aspectRatio != null && MediaGenerationParameter.ASPECT_RATIO !in capabilities.parameters) {
        return fail("UNSUPPORTED_PARAMETER", "${provider.name} 当前图像接口不支持 aspect_ratio 参数，请移除后重试。")
    }
    if (count > 1 && MediaGenerationParameter.COUNT !in capabilities.parameters) {
        return fail("UNSUPPORTED_PARAMETER", "${provider.name} 当前图像接口不支持一次生成多张图片。")
    }

    // 1) 把输入 URL 复制/下载到 filesDir 下的受控临时目录；MediaCreationService 再复制进记录目录。
    val tempDir = File(context.filesDir, "tool_inputs").apply { mkdirs() }
    val tempFiles = mutableListOf<File>()
    val assets: List<MediaCreationAsset>
    try {
        assets = withContext(Dispatchers.IO) {
            rawUrls.map { url ->
                val temp = importInputFile(context, client, tempDir, url)
                tempFiles += temp
                MediaCreationAsset(
                    path = temp.relativeTo(context.filesDir).path.replace(File.separatorChar, '/'),
                    type = MediaCreationAssetType.IMAGE,
                    role = ImageRole.REFERENCE,
                )
            }
        }
    } catch (e: CancellationException) {
        tempFiles.forEach { it.delete() }
        throw e
    } catch (e: Exception) {
        tempFiles.forEach { it.delete() }
        return fail("INVALID_IMAGE_INPUT", e.message ?: "无法读取输入图片")
    }

    val session = mediaRepository.newSession()
    val paramsModel = MediaCreationParams(
        count = count.takeIf { it > 1 },
        resolution = resolution,
        aspectRatio = aspectRatio,
    )
    val record: MediaCreationRecord = try {
        mediaService.submit(
            MediaCreationSubmission(
                sessionId = session.id,
                provider = provider,
                model = model,
                prompt = prompt,
                params = paramsModel,
                assets = assets,
                usageTag = usageTag,
            )
        )
    } catch (e: CancellationException) {
        tempFiles.forEach { it.delete() }
        throw e
    } catch (e: Exception) {
        tempFiles.forEach { it.delete() }
        return fail("SUBMIT_FAILED", e.message?.take(300) ?: "提交图像生成任务失败")
    } finally {
        // submit 已经同步复制素材到记录目录，临时文件可以立即清理。
        tempFiles.forEach { it.delete() }
    }

    val recordMeta = buildJsonObject {
        put("record_id", record.id.toString())
        put("session_id", record.sessionId.toString())
    }
    var terminal: MediaCreationRecord? = try {
        awaitTerminal(mediaRepository, record.id)
    } catch (e: CancellationException) {
        withContext(NonCancellable) { runCatching { mediaService.cancel(record.id) } }
        throw e
    }
    if (terminal == null) {
        withContext(NonCancellable) { runCatching { mediaService.cancel(record.id) } }
        return fail("GENERATION_TIMEOUT", "图像生成超时，任务已取消；可在媒体生成历史中查看。", recordMeta)
    }
    if (terminal.status == MediaCreationStatus.FAILED && terminal.canRetry) {
        // 临时性失败自动重试一次；仍失败则保留记录与可重试状态。
        runCatching { mediaService.retry(record.id) }
        terminal = try {
            awaitTerminal(mediaRepository, record.id)
        } catch (e: CancellationException) {
            withContext(NonCancellable) { runCatching { mediaService.cancel(record.id) } }
            throw e
        }
    }
    val finalRecord = terminal ?: record
    if (finalRecord.status != MediaCreationStatus.SUCCEEDED) {
        val code = when (finalRecord.status) {
            MediaCreationStatus.CANCELLED -> "GENERATION_CANCELLED"
            else -> "GENERATION_FAILED"
        }
        return fail(
            code,
            finalRecord.error?.take(300) ?: "图像生成未成功（${finalRecord.status.name}）",
            buildJsonObject {
                put("record_id", finalRecord.id.toString())
                put("session_id", finalRecord.sessionId.toString())
                put("retryable", finalRecord.canRetry)
            },
        )
    }

    val saved = mutableListOf<UIMessagePart>()
    val imageUrls = mutableListOf<String>()
    val warnings = mutableListOf<String>()
    finalRecord.outputs.forEachIndexed { index, output ->
        if (!output.mimeType.startsWith("image/")) return@forEachIndexed
        val file = mediaRepository.resolve(output.path)
        val bytes = runCatching { withContext(Dispatchers.IO) { file.readBytes() } }.getOrNull()
        if (bytes == null || bytes.isEmpty()) {
            warnings += "第 ${index + 1} 张图片读取失败"
            return@forEachIndexed
        }
        val uris = filesManager.createChatFilesByByteArrays(
            byteArrays = listOf(bytes),
            displayName = "rm4_image_${finalRecord.id}_${index + 1}.${extensionFor(output.mimeType)}",
            mimeType = output.mimeType,
        )
        uris.firstOrNull()?.let { uri ->
            val imagePart = UIMessagePart.Image(url = uri.toString())
            saved += imagePart
            imageUrls += uri.toString()
        }
    }
    if (saved.isEmpty()) {
        return fail(
            "EMPTY_RESULT",
            warnings.joinToString("；").ifBlank { "提供商没有返回可保存的图片" },
            recordMeta,
        )
    }
    val summary = buildJsonObject {
        put("success", true)
        put("provider", provider.name)
        put("model", model.modelId)
        put("count", saved.size)
        put("record_id", finalRecord.id.toString())
        put("session_id", finalRecord.sessionId.toString())
        put("images", buildJsonArray {
            imageUrls.forEach { url ->
                add(buildJsonObject { put("url", url) })
            }
        })
        put("warnings", buildJsonArray { warnings.forEach { add(it) } })
        put("message", "已生成 ${saved.size} 张图片并嵌入聊天，任务已保存到媒体生成历史，可继续编辑。")
    }
    return saved + UIMessagePart.Text(summary.toString())
}

/** 等待记录进入终态；超时返回 null（由调用方取消任务）。 */
private suspend fun awaitTerminal(
    repository: MediaCreationRepository,
    recordId: Uuid,
): MediaCreationRecord? = withTimeoutOrNull(MAX_WAIT_MS) {
    var record = repository.getRecord(recordId)
    while (record != null && record.status.isActive) {
        delay(POLL_INTERVAL_MS)
        record = repository.getRecord(recordId)
    }
    record
}

private suspend fun importInputFile(
    context: Context,
    client: OkHttpClient,
    tempDir: File,
    raw: String,
): File {
    val targetName = "rm4_in_${UUID.randomUUID()}.${guessExtension(raw)}"
    val target = File(tempDir, targetName)
    when {
        raw.startsWith("http://") || raw.startsWith("https://") -> {
            val request = Request.Builder().url(raw).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) error("下载参考图失败：HTTP ${response.code}")
                val body = response.body ?: error("参考图响应为空")
                val length = body.contentLength()
                if (length > MAX_INPUT_BYTES) error("参考图超过 20MB 限制")
                val out = target.outputStream().buffered()
                try {
                    val source = body.source()
                    var total = 0L
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = source.read(buffer)
                        if (read == -1) break
                        total += read
                        if (total > MAX_INPUT_BYTES) error("参考图超过 20MB 限制")
                        out.write(buffer, 0, read)
                    }
                } finally {
                    out.close()
                }
            }
        }

        raw.startsWith("file://") || raw.startsWith("content://") || raw.startsWith("/") -> {
            val uri = Uri.parse(raw)
            val input = when {
                raw.startsWith("content://") -> context.contentResolver.openInputStream(uri)
                    ?: error("无法读取输入图片")
                else -> {
                    val path = if (raw.startsWith("file://")) uri.path else raw
                    val sourceFile = path?.let(::File) ?: error("无效的图片路径")
                    if (!sourceFile.isFile) error("输入图片不存在：$raw")
                    if (sourceFile.length() > MAX_INPUT_BYTES) error("输入图片超过 20MB 限制")
                    sourceFile.inputStream()
                }
            }
            input.use { source ->
                val out = target.outputStream().buffered()
                try {
                    val buffer = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val read = source.read(buffer)
                        if (read == -1) break
                        total += read
                        if (total > MAX_INPUT_BYTES) error("输入图片超过 20MB 限制")
                        out.write(buffer, 0, read)
                    }
                } finally {
                    out.close()
                }
            }
        }

        else -> error("不支持的图片地址：$raw")
    }
    return target
}

private fun guessExtension(raw: String): String {
    val path = runCatching { Uri.parse(raw).path }.getOrNull().orEmpty()
    val ext = path.substringAfterLast('.', "").lowercase()
    return if (Regex("[a-z0-9]{1,5}").matches(ext)) ext else "png"
}

private fun extensionFor(mimeType: String): String = when {
    mimeType.contains("jpeg") || mimeType.contains("jpg") -> "jpg"
    mimeType.contains("webp") -> "webp"
    else -> "png"
}
