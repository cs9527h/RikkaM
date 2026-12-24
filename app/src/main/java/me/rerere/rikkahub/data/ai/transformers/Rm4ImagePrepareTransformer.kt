package me.rerere.rikkahub.data.ai.transformers

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.net.Uri
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.rerere.ai.core.MessageRole
import me.rerere.ai.provider.Modality
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.rm4.Rm4ImageRegion
import me.rerere.rikkahub.data.ai.rm4.Rm4ImageSize
import me.rerere.rikkahub.data.ai.rm4.Rm4VisionPlanner
import me.rerere.common.util.formatExceptionForLog
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest

/**
 * RM4 视觉输入预处理：
 * - 对支持原生视觉的主模型，把本地图片自适应缩放到 2048 长边以内，减少请求体和无效 token；
 * - 对当前用户消息中的超长截图按 [Rm4VisionPlanner] 切成带重叠的 1:2 分段，每段嵌入位置说明；
 * - 原始消息与数据库记录不改动，只替换本次请求携带的图片副本；
 * - 结果写入 cacheDir 并以文件指纹缓存，历史图片每轮复用缓存而不重复解码压缩。
 *
 * 文档/OCR 转换在本转换器之前执行：不支持图片输入的主模型已经走 OCR 文本路径，不会进入这里。
 */
object Rm4ImagePrepareTransformer : InputMessageTransformer {
    private const val TAG = "Rm4ImagePrepare"
    private const val JPEG_QUALITY = 88
    private const val CROP_JPEG_QUALITY = 90

    override suspend fun transform(ctx: TransformerContext, messages: List<UIMessage>): List<UIMessage> {
        if (Modality.IMAGE !in ctx.model.inputModalities) return messages
        val hasLocalImage = messages.any { message ->
            message.parts.any { it is UIMessagePart.Image && it.url.startsWith("file://") }
        }
        if (!hasLocalImage) return messages
        val latestUserIndex = messages.indexOfLast { it.role == MessageRole.USER }
        return withContext(Dispatchers.IO) {
            ctx.processingStatus.value = "正在优化图片..."
            try {
            val result = messages.mapIndexed { messageIndex, message ->
                val newParts = mutableListOf<UIMessagePart>()
                val totalImages = message.parts.count { it is UIMessagePart.Image && it.url.startsWith("file://") }
                var imageOrdinal = 0
                message.parts.forEach { part ->
                    if (part !is UIMessagePart.Image || !part.url.startsWith("file://")) {
                        newParts += part
                        return@forEach
                    }
                    imageOrdinal += 1
                    val prepared = runCatching {
                        prepareImage(
                            context = ctx,
                            part = part,
                            allowLongScreenshotSplit = messageIndex == latestUserIndex,
                        )
                    }.getOrElse { error ->
                        Log.w(TAG, formatExceptionForLog("Rm4ImagePrepare.prepareImage", error))
                        null
                    }
                    if (totalImages > 1) {
                        val size = runCatching {
                            Uri.parse(part.url).path?.let(::File)?.let(::readImageBounds)
                        }.getOrNull()
                        val longScreenshot = size != null &&
                            Rm4VisionPlanner.shouldSegment(size.width, size.height)
                        newParts += UIMessagePart.Text(
                            Rm4VisionPlanner.imageContextLabel(
                                index = imageOrdinal,
                                total = totalImages,
                                width = size?.width,
                                height = size?.height,
                                longScreenshot = longScreenshot,
                            )
                        )
                    }
                    if (prepared == null) {
                        newParts += part
                    } else {
                        newParts += prepared
                    }
                }
                if (newParts == message.parts) message else message.copy(parts = newParts)
            }
            result
            } finally {
                ctx.processingStatus.value = null
            }
        }
    }

    private fun prepareImage(
        context: TransformerContext,
        part: UIMessagePart.Image,
        allowLongScreenshotSplit: Boolean,
    ): List<UIMessagePart>? {
        val source = Uri.parse(part.url).path?.let(::File) ?: return null
        if (!source.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.absolutePath, bounds)
        val width = bounds.outWidth
        val height = bounds.outHeight
        if (width <= 0 || height <= 0) return null
        // 带旋转 EXIF 的图片由既有 FileEncoder 统一处理，这里避免按错误坐标系切图。
        if (hasNonIdentityRotation(source)) return null

        if (allowLongScreenshotSplit && Rm4VisionPlanner.shouldSegment(width, height)) {
            val regions = Rm4VisionPlanner.segmentLongScreenshot(width, height)
            if (regions.size > 1) {
                val output = mutableListOf<UIMessagePart>()
                output += UIMessagePart.Text(
                    "[长截图分段：原图 ${width}x${height}，按阅读顺序拆为 ${regions.size} 段，相邻分段有重叠；" +
                        "请把重复内容只计算一次，并结合上下文理解完整页面。]"
                )
                regions.forEach { region ->
                    val file = cropToCache(context.context.cacheDir, source, region) ?: return null
                    output += UIMessagePart.Text(
                        "[长截图分段 ${region.index + 1}/${regions.size}：y=${region.y}..${region.bottom}，" +
                            "重叠 ${region.overlapWithPrevious}px]"
                    )
                    output += part.copy(url = Uri.fromFile(file).toString())
                }
                return output
            }
        }

        val target = Rm4VisionPlanner.adaptiveTarget(width, height)
            ?: return null
        if (target.width == width && target.height == height) return null
        val file = resizeToCache(context.context.cacheDir, source, width, height, target) ?: return null
        return listOf(part.copy(url = Uri.fromFile(file).toString()))
    }


    private fun readImageBounds(file: File): Rm4ImageSize? {
        if (!file.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        return if (bounds.outWidth > 0 && bounds.outHeight > 0) {
            Rm4ImageSize(bounds.outWidth, bounds.outHeight)
        } else {
            null
        }
    }

    private fun hasNonIdentityRotation(file: File): Boolean = runCatching {
        val orientation = ExifInterface(file.absolutePath)
            .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        orientation != ExifInterface.ORIENTATION_NORMAL && orientation != ExifInterface.ORIENTATION_UNDEFINED
    }.getOrDefault(false)

    private fun resizeToCache(
        cacheDir: File,
        source: File,
        sourceWidth: Int,
        sourceHeight: Int,
        target: Rm4ImageSize,
    ): File? {
        val cache = cacheFile(cacheDir, source, "fit_${target.width}x${target.height}", CROP_JPEG_QUALITY)
        if (cache.isFile && cache.length() > 0) return cache
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(sourceWidth, sourceHeight, target)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(source.absolutePath, options) ?: return null
        val scaled = if (decoded.width == target.width && decoded.height == target.height) {
            decoded
        } else {
            Bitmap.createScaledBitmap(decoded, target.width, target.height, true).also {
                if (it !== decoded) decoded.recycle()
            }
        }
        return try {
            writeJpegAtomically(scaled, cache, CROP_JPEG_QUALITY)
            cache
        } finally {
            scaled.recycle()
        }
    }

    private fun cropToCache(
        cacheDir: File,
        source: File,
        region: Rm4ImageRegion,
    ): File? {
        val target = Rm4VisionPlanner.adaptiveTarget(region.width, region.height) ?: return null
        val cache = cacheFile(
            cacheDir,
            source,
            "tile_${region.x}_${region.y}_${region.width}x${region.height}_${target.width}x${target.height}",
            CROP_JPEG_QUALITY,
        )
        if (cache.isFile && cache.length() > 0) return cache
        val decoder = try {
            BitmapRegionDecoder.newInstance(source.absolutePath, false)
        } catch (_: Exception) {
            null
        } ?: return null
        val bitmap = try {
            decoder.decodeRegion(Rect(region.x, region.y, region.right, region.bottom), BitmapFactory.Options())
        } catch (error: Exception) {
            Log.w(TAG, formatExceptionForLog("Rm4ImagePrepare.decodeRegion", error))
            null
        } finally {
            decoder.recycle()
        } ?: return null
        val scaled = if (bitmap.width == target.width && bitmap.height == target.height) {
            bitmap
        } else {
            Bitmap.createScaledBitmap(bitmap, target.width, target.height, true).also {
                if (it !== bitmap) bitmap.recycle()
            }
        }
        return try {
            writeJpegAtomically(scaled, cache, JPEG_QUALITY)
            cache
        } finally {
            scaled.recycle()
        }
    }

    private fun sampleSize(sourceWidth: Int, sourceHeight: Int, target: Rm4ImageSize): Int {
        var sample = 1
        while (sample < 8 &&
            sourceWidth / (sample * 2) >= target.width &&
            sourceHeight / (sample * 2) >= target.height
        ) {
            sample *= 2
        }
        return sample
    }

    private fun writeJpegAtomically(bitmap: Bitmap, target: File, quality: Int) {
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, "${target.name}.${System.nanoTime()}.tmp")
        try {
            val bytes = ByteArrayOutputStream().use { stream ->
                check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, stream)) { "JPEG compress failed" }
                stream.toByteArray()
            }
            temp.writeBytes(bytes)
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    private fun cacheFile(cacheDir: File, source: File, variant: String, quality: Int): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(
            "${source.absolutePath}|${source.length()}|${source.lastModified()}|$variant|$quality"
                .toByteArray(Charsets.UTF_8)
        )
        val key = digest.joinToString("") { "%02x".format(it) }.take(32)
        return File(File(cacheDir, "rm4_vision"), "$key.jpg")
    }
}