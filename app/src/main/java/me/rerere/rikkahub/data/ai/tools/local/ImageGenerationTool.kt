package me.rerere.rikkahub.data.ai.tools.local

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.flow.last
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import me.rerere.mediagen.model.ImageRole
import me.rerere.mediagen.model.MediaGenerationInput
import me.rerere.mediagen.model.MediaGenerationModel
import me.rerere.mediagen.model.MediaGenerationOutput
import me.rerere.mediagen.model.MediaGenerationRequest
import me.rerere.mediagen.model.MediaGenerationStatus
import me.rerere.mediagen.model.MediaGenerationTask
import me.rerere.mediagen.model.MediaKind
import me.rerere.mediagen.provider.MediaGenerationManager
import me.rerere.mediagen.provider.MediaGenerationParameter
import me.rerere.mediagen.provider.MediaGenerationProviderSetting
import me.rerere.mediagen.provider.capabilities
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.files.FilesManager
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import kotlin.time.Duration.Companion.seconds

private const val MAX_PROMPT_CHARS = 4_000
private const val MAX_INPUT_IMAGES = 4
private const val MAX_OUTPUT_COUNT = 4

internal fun buildGenerateImageTool(
    context: Context,
    settingsStore: SettingsStore,
    filesManager: FilesManager,
    client: OkHttpClient,
): Tool = buildImageTool(
    context = context,
    settingsStore = settingsStore,
    filesManager = filesManager,
    client = client,
    edit = false,
)

internal fun buildEditImageTool(
    context: Context,
    settingsStore: SettingsStore,
    filesManager: FilesManager,
    client: OkHttpClient,
): Tool = buildImageTool(
    context = context,
    settingsStore = settingsStore,
    filesManager = filesManager,
    client = client,
    edit = true,
)

private fun buildImageTool(
    context: Context,
    settingsStore: SettingsStore,
    filesManager: FilesManager,
    client: OkHttpClient,
    edit: Boolean,
): Tool {
    val name = if (edit) "edit_image" else "generate_image"
    val description = if (edit) {
        "Edit or transform existing image(s) according to a natural-language instruction using the user's configured " +
            "image generation provider. Returns generated image(s) directly embedded into the chat. " +
            "Paid calls respect configured providers; do not call unless the user asks to modify an image."
    } else {
        "Generate image(s) from a text prompt using the user's configured image generation provider. " +
            "Returns generated image(s) directly embedded into the chat. Only call when the user explicitly asks " +
            "to create/draw an image; never use this for ordinary charts, circuit diagrams or math plots."
    }
    val parameters: () -> JsonObject = {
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
        execute = { args ->
            val params = args.jsonObject
            val result = runImageTool(
                context = context,
                settingsStore = settingsStore,
                filesManager = filesManager,
                client = client,
                edit = edit,
                params = params,
            )
            result
        },
    )
}

private suspend fun runImageTool(
    context: Context,
    settingsStore: SettingsStore,
    filesManager: FilesManager,
    client: OkHttpClient,
    edit: Boolean,
    params: JsonObject,
): List<UIMessagePart> {
    fun fail(code: String, message: String): List<UIMessagePart> = listOf(
        UIMessagePart.Text(buildJsonObject {
            put("success", false)
            put("error", code)
            put("message", message)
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
    val selection = selectImageModel(configured, requestedModel, edit)
        ?: return fail("NO_IMAGE_MODEL", "没有找到符合当前操作（${if (edit) "改图" else "生图"}）的可用图像模型。")
    val (provider, model) = selection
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
    val normalizedInputs = rawUrls.map { url ->
        when {
            url.startsWith("http://") || url.startsWith("https://") -> url
            url.startsWith("file://") -> Uri.parse(url).path ?: url
            url.startsWith("content://") -> {
                val name = "rm4_input_${System.nanoTime()}.png"
                val target = File(context.cacheDir, name)
                runCatching {
                    context.contentResolver.openInputStream(Uri.parse(url))?.use { input ->
                        target.outputStream().use { output -> input.copyTo(output) }
                    }
                }.getOrNull() ?: return fail("INVALID_IMAGE_INPUT", "无法读取输入图片")
                target.absolutePath
            }
            else -> url
        }
    }
    if (capabilities.requiresRemoteInputs) {
        val local = normalizedInputs.firstOrNull { !it.startsWith("https://") && !it.startsWith("http://") }
        if (local != null) {
            return fail("REMOTE_INPUT_REQUIRED", "${provider.name} 要求输入图片为公网 URL，当前图片是本地路径：$local")
        }
    }
    val inputs = normalizedInputs.map { MediaGenerationInput.Image(url = it, role = ImageRole.REFERENCE) }
    val request = MediaGenerationRequest(
        prompt = prompt,
        inputs = inputs,
        count = count,
        resolution = resolution,
        aspectRatio = aspectRatio,
    )
    val manager = MediaGenerationManager(client)
    val task = try {
        manager.generate(provider, model, request, interval = 2.seconds).last()
    } catch (e: Exception) {
        return fail("GENERATION_FAILED", e.message?.take(300) ?: "图像生成请求失败")
    }
    if (task.status != MediaGenerationStatus.SUCCEEDED) {
        return fail("GENERATION_${task.status.name}", task.error?.message ?: "图像生成未成功（${task.status.name}）")
    }
    val saved = mutableListOf<UIMessagePart>()
    val warnings = mutableListOf<String>()
    task.outputs.forEachIndexed { index, output ->
        val bytes = downloadOutput(client, provider, output)
        if (bytes == null || bytes.isEmpty()) {
            warnings += "第 ${index + 1} 张图片下载失败"
            return@forEachIndexed
        }
        val mime = output.mimeType.ifBlank { "image/png" }
        val ext = when {
            mime.contains("jpeg") || mime.contains("jpg") -> "jpg"
            mime.contains("webp") -> "webp"
            else -> "png"
        }
        val uris = filesManager.createChatFilesByByteArrays(
            byteArrays = listOf(bytes),
            displayName = "rm4_generated_${System.currentTimeMillis()}_${index + 1}.$ext",
            mimeType = mime,
        )
        uris.firstOrNull()?.let { saved += UIMessagePart.Image(url = it.toString()) }
    }
    if (saved.isEmpty()) {
        return fail("EMPTY_RESULT", warnings.joinToString("；").ifBlank { "提供商没有返回可保存的图片" })
    }
    val summary = buildJsonObject {
        put("success", true)
        put("provider", provider.name)
        put("model", model.modelId)
        put("count", saved.size)
        put("warnings", buildJsonArray { warnings.forEach { add(it) } })
        put("message", "已生成 ${saved.size} 张图片并嵌入聊天。")
    }
    return saved + UIMessagePart.Text(summary.toString())
}

private fun selectImageModel(
    providers: List<MediaGenerationProviderSetting>,
    requestedModel: String?,
    edit: Boolean,
): Pair<MediaGenerationProviderSetting, MediaGenerationModel>? {
    val editHints = listOf("edit", "inpaint", "kontext", "qwen-image-edit", "seededit", "gpt-image-1", "flux-kontext")
    val candidates = providers.flatMap { provider ->
        provider.models.filter { it.kind == MediaKind.IMAGE }.map { provider to it }
    }.filter { (provider, model) ->
        if (requestedModel != null) {
            model.modelId == requestedModel
        } else {
            provider.capabilities(MediaKind.IMAGE)?.let { caps ->
                if (edit) caps.imageRoles.isNotEmpty() && editHints.any { model.modelId.lowercase().contains(it) }
                else true
            } ?: false
        }
    }
    return candidates.firstOrNull { (_, model) ->
        !edit || editHints.any { model.modelId.lowercase().contains(it) }
    } ?: candidates.firstOrNull()
}

private fun downloadOutput(
    client: OkHttpClient,
    provider: MediaGenerationProviderSetting,
    output: MediaGenerationOutput,
): ByteArray? {
    output.data?.let { return it }
    val url = output.url?.takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: return null
    return runCatching {
        val builder = Request.Builder().url(url)
        provider.downloadHeaders(url).forEach { (name, value) -> builder.header(name, value) }
        client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) return null
            response.body?.bytes()
        }
    }.getOrNull()
}
