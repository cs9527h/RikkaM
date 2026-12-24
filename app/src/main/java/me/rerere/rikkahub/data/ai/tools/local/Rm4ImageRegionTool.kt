package me.rerere.rikkahub.data.ai.tools.local

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.common.util.formatExceptionForLog
import me.rerere.rikkahub.data.ai.rm4.Rm4ImageRegion
import me.rerere.rikkahub.data.ai.rm4.Rm4ImageSize
import me.rerere.rikkahub.data.ai.rm4.Rm4VisionPlanner
import me.rerere.rikkahub.data.files.FilesManager
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

private const val TAG = "Rm4ImageRegion"
private const val MAX_CROPS_PER_RUN = 4
private const val JPEG_QUALITY = 92
private const val MIN_REGION_EDGE = 16

internal data class Rm4InspectRegionRequest(
    val imageIndex: Int,
    val x: Double,
    val y: Double,
    val width: Double,
    val height: Double,
)

private data class Rm4CropOutput(val url: String, val cropSize: Rm4ImageSize)

/** 解析并严格校验局部检查参数；纯函数便于单测，不依赖 Android 图片解码。 */
internal fun parseInspectRegionRequest(args: JsonElement): Result<Rm4InspectRegionRequest> {
    val obj = args as? JsonObject
        ?: return Result.failure(IllegalArgumentException("INVALID_ARGS"))
    val imageIndex = (obj["image_index"] as? JsonPrimitive)?.intOrNull
        ?: return Result.failure(IllegalArgumentException("INVALID_IMAGE_INDEX"))
    val values = listOf("x", "y", "width", "height").map { key ->
        (obj[key] as? JsonPrimitive)?.doubleOrNull
            ?: return Result.failure(IllegalArgumentException("INVALID_COORDINATES"))
    }
    val x = values[0]
    val y = values[1]
    val width = values[2]
    val height = values[3]
    if (imageIndex < 1) return Result.failure(IllegalArgumentException("INVALID_IMAGE_INDEX"))
    if (!listOf(x, y, width, height).all { it.isFinite() }) {
        return Result.failure(IllegalArgumentException("INVALID_COORDINATES"))
    }
    if (x < 0.0 || y < 0.0 || x >= 1.0 || y >= 1.0) {
        return Result.failure(IllegalArgumentException("INVALID_COORDINATES"))
    }
    if (width <= 0.0 || height <= 0.0 || width > 1.0 || height > 1.0) {
        return Result.failure(IllegalArgumentException("INVALID_REGION_SIZE"))
    }
    return Result.success(Rm4InspectRegionRequest(imageIndex, x, y, width, height))
}

/** 选取当前请求里可裁剪的本地图片，按出现顺序去重并限制为最近的有界数量。 */
internal fun collectLocalImageUrlsForInspection(
    messages: List<UIMessage>,
    max: Int = 8,
): List<String> = Rm4VisionPlanner.boundedImageRefs(
    urls = messages.flatMap { it.parts }
        .filterIsInstance<UIMessagePart.Image>()
        .map { it.url }
        .filter { it.startsWith("file://") },
    max = max,
)

private fun errorPart(code: String, message: String): List<UIMessagePart> = listOf(
    UIMessagePart.Text(
        buildJsonObject {
            put("ok", false)
            put("error", code)
            put("message", message)
        }.toString()
    )
)

/**
 * RM4 高分辨率局部分析的完整生产入口：
 * 模型先看经过自适应缩放的整图，再通过归一化坐标裁剪原图局部（不压缩原图），
 * 裁剪结果以聊天图片部件回注，下一轮工具步骤即可看到清晰细节。
 */
internal fun buildInspectImageRegionTool(
    filesManager: FilesManager,
    imageUrls: List<String>,
): Tool {
    val crops = AtomicInteger(0)
    val cache = ConcurrentHashMap<String, Rm4CropOutput>()
    return Tool(
        name = "inspect_image_region",
        description = """
            Crop a region from the ORIGINAL local image at full resolution for close inspection.
            Use it when the globally scaled image is too small to reliably read text, formulas, tables,
            circuit labels, waveforms, handwriting or fine visual details. Coordinates are normalized
            [0,1] relative to the full image: x,y is the top-left corner and width,height is the region size.
            The image_index refers to the numbered local images listed in the tool instructions.
            Prefer one precise crop over many broad overlapping crops; do not guess unclear details.
        """.trimIndent().replace("\n", " "),
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("image_index", buildJsonObject {
                        put("type", "integer")
                        put("description", "1-based index among the numbered local images visible in this request.")
                    })
                    put("x", buildJsonObject {
                        put("type", "number")
                        put("description", "Left edge, normalized 0..1.")
                    })
                    put("y", buildJsonObject {
                        put("type", "number")
                        put("description", "Top edge, normalized 0..1.")
                    })
                    put("width", buildJsonObject {
                        put("type", "number")
                        put("description", "Region width, normalized 0..1.")
                    })
                    put("height", buildJsonObject {
                        put("type", "number")
                        put("description", "Region height, normalized 0..1.")
                    })
                },
                required = listOf("image_index", "x", "y", "width", "height")
            )
        },
        systemPrompt = { _, _ ->
            if (imageUrls.isEmpty()) "" else buildString {
                appendLine()
                appendLine("## 图片局部检查")
                appendLine("本轮可用本地图片共 ${imageUrls.size} 张（按对话出现顺序从 1 编号）。")
                appendLine("整图会被缩到适合模型的分辨率；需要确认原图细节时调用 `inspect_image_region`，用 image_index 与归一化 x/y/width/height 裁剪原图局部。")
                append("先判断大致位置再裁剪；看不清的文字、公式、表格、电路连接或手写内容不要猜，必要时说明不确定。")
            }
        },
        execute = execute@{ args ->
            val parsed = parseInspectRegionRequest(args).getOrNull()
                ?: return@execute errorPart(
                    "INVALID_REGION_ARGS",
                    "image_index,w,h 坐标非法，需 image_index>=1 且 0<=x,y<1, 0<width,height<=1",
                )
            if (parsed.imageIndex !in 1..imageUrls.size) {
                return@execute errorPart("IMAGE_INDEX_OUT_OF_RANGE", "可选图片编号范围 1..${imageUrls.size}")
            }
            if (crops.get() >= MAX_CROPS_PER_RUN) {
                return@execute errorPart("CROP_LIMIT_REACHED", "单轮最多局部裁剪 $MAX_CROPS_PER_RUN 次，请基于已有结果作答")
            }
            val url = imageUrls[parsed.imageIndex - 1]
            val source = Uri.parse(url).path?.let(::File)
            if (source == null || !source.isFile) {
                return@execute errorPart("IMAGE_NOT_LOCAL", "只能检查本机上仍存在的本地图片")
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(source.absolutePath, bounds)
            val sourceWidth = bounds.outWidth
            val sourceHeight = bounds.outHeight
            if (sourceWidth <= 0 || sourceHeight <= 0) {
                return@execute errorPart("IMAGE_DECODE_FAILED", "图片尺寸读取失败")
            }
            val region = Rm4VisionPlanner.normalizedRegion(
                width = sourceWidth,
                height = sourceHeight,
                left = parsed.x.toFloat(),
                top = parsed.y.toFloat(),
                right = (parsed.x + parsed.width).toFloat(),
                bottom = (parsed.y + parsed.height).toFloat(),
                minEdgePx = MIN_REGION_EDGE,
            ) ?: return@execute errorPart("REGION_TOO_SMALL", "裁剪区域过小，请扩大 width 或 height")
            val key = "$url|${region.x}|${region.y}|${region.width}|${region.height}"
            val cached = cache[key]
            if (cached != null) {
                return@execute successParts(parsed.imageIndex, sourceWidth, sourceHeight, region, cached)
            }
            if (crops.incrementAndGet() > MAX_CROPS_PER_RUN) {
                return@execute errorPart("CROP_LIMIT_REACHED", "单轮最多局部裁剪 $MAX_CROPS_PER_RUN 次")
            }
            val output = withContext(Dispatchers.IO) {
                cropOriginalToChatFile(filesManager, source, parsed.imageIndex, region)
            }.getOrElse { error ->
                Log.w(TAG, formatExceptionForLog("Rm4ImageRegion.crop", error))
                return@execute errorPart("CROP_FAILED", "原图局部裁剪失败，请退回原图或说明无法确认细节")
            }
            cache[key] = output
            successParts(parsed.imageIndex, sourceWidth, sourceHeight, region, output)
        }
    )
}

private fun cropOriginalToChatFile(
    filesManager: FilesManager,
    source: File,
    imageIndex: Int,
    region: Rm4ImageRegion,
): Result<Rm4CropOutput> = runCatching {
    val decoder = BitmapRegionDecoder.newInstance(source.absolutePath, false)
        ?: error("BitmapRegionDecoder unavailable")
    val original = try {
        decoder.decodeRegion(Rect(region.x, region.y, region.right, region.bottom), BitmapFactory.Options())
    } finally {
        decoder.recycle()
    }
    val target = Rm4VisionPlanner.adaptiveTarget(region.width, region.height)
        ?: error("Invalid target size")
    val scaled = if (original.width == target.width && original.height == target.height) {
        original
    } else {
        Bitmap.createScaledBitmap(original, target.width, target.height, true).also {
            if (it !== original) original.recycle()
        }
    }
    val bytes = try {
        ByteArrayOutputStream().use { stream ->
            check(scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, stream)) { "JPEG compress failed" }
            stream.toByteArray()
        }
    } finally {
        scaled.recycle()
    }
    val uri = filesManager.createChatFilesByByteArrays(
        byteArrays = listOf(bytes),
        displayName = "region_${imageIndex}_${region.x}_${region.y}.jpg",
        mimeType = "image/jpeg",
    ).firstOrNull() ?: error("Failed to save cropped image")
    Rm4CropOutput(uri.toString(), target)
}

private fun successParts(
    imageIndex: Int,
    sourceWidth: Int,
    sourceHeight: Int,
    region: Rm4ImageRegion,
    output: Rm4CropOutput,
): List<UIMessagePart> = listOf(
    UIMessagePart.Text(
        buildJsonObject {
            put("ok", true)
            put("image_index", imageIndex)
            put("source_size", buildJsonObject {
                put("width", sourceWidth)
                put("height", sourceHeight)
            })
            put("region_pixels", buildJsonObject {
                put("x", region.x)
                put("y", region.y)
                put("width", region.width)
                put("height", region.height)
            })
            put("crop_size", buildJsonObject {
                put("width", output.cropSize.width)
                put("height", output.cropSize.height)
            })
            put("note", "以下图片由原图局部裁剪得到，可据此读取细节；仍不确定的内容请明确说明。")
        }.toString()
    ),
    UIMessagePart.Image(url = output.url),
)
