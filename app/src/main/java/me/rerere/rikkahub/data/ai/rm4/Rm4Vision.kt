package me.rerere.rikkahub.data.ai.rm4

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class Rm4ImageSize(val width: Int, val height: Int)

data class Rm4ImageRegion(
    val index: Int,
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
    /** 和上一分段重叠的像素高度，第一段为 0。 */
    val overlapWithPrevious: Int = 0,
) {
    val right: Int get() = x + width
    val bottom: Int get() = y + height
}

/**
 * RM4 视觉输入规划器：全部为确定性纯计算，方便单元测试，不在规划阶段解码大图。
 *
 * 优先保持主模型原生视觉能力：只有超长截图需要分段、超大图需要自适应缩小时才在发请求前做本地预处理。
 */
object Rm4VisionPlanner {
    const val DEFAULT_MAX_EDGE = 2048
    const val DEFAULT_MAX_PIXELS = 4_000_000L
    const val MIN_LONG_SCREENSHOT_HEIGHT = 2_400
    const val MIN_LONG_SCREENSHOT_RATIO = 2.4
    const val DEFAULT_SEGMENT_OVERLAP = 120
    const val MAX_SEGMENTS = 8

    /** 计算发送给视觉模型的目标尺寸；像素总量与单边同时受限，始终保持宽高比。 */
    fun adaptiveTarget(
        width: Int,
        height: Int,
        maxEdge: Int = DEFAULT_MAX_EDGE,
        maxPixels: Long = DEFAULT_MAX_PIXELS,
    ): Rm4ImageSize? {
        if (width <= 0 || height <= 0) return null
        val edge = maxEdge.coerceAtLeast(64)
        val pixels = maxPixels.coerceAtLeast(4096L)
        val byEdge = min(1.0, edge.toDouble() / max(width, height))
        val byPixels = min(1.0, kotlin.math.sqrt(pixels.toDouble() / (width.toDouble() * height.toDouble())))
        val scale = min(byEdge, byPixels)
        if (scale >= 0.999) return Rm4ImageSize(width, height)
        val targetWidth = (width * scale).roundToInt().coerceAtLeast(1)
        val targetHeight = (height * scale).roundToInt().coerceAtLeast(1)
        return Rm4ImageSize(targetWidth, targetHeight)
    }

    fun shouldSegment(width: Int, height: Int): Boolean {
        if (width <= 0 || height <= 0) return false
        return height >= MIN_LONG_SCREENSHOT_HEIGHT && height.toDouble() / width >= MIN_LONG_SCREENSHOT_RATIO
    }

    /**
     * 把长截图拆成有重叠的横向分段。每段宽度与原图一致，高度约为宽度的 2 倍，
     * 最多拆成 [maxSegments] 段；若原图极长则自动增大段高，避免请求里一次塞入几十张图。
     */
    fun segmentLongScreenshot(
        width: Int,
        height: Int,
        overlap: Int = DEFAULT_SEGMENT_OVERLAP,
        maxSegments: Int = MAX_SEGMENTS,
    ): List<Rm4ImageRegion> {
        if (width <= 0 || height <= 0) return emptyList()
        if (!shouldSegment(width, height)) {
            return listOf(Rm4ImageRegion(0, 0, 0, width, height))
        }
        val cap = maxSegments.coerceIn(1, 16)
        val safeOverlap = overlap.coerceIn(0, max(0, width / 2))
        var span = max(width * 2, 1_200).coerceAtMost(height)
        fun countFor(spanHeight: Int): Int {
            if (spanHeight >= height) return 1
            val step = max(1, spanHeight - safeOverlap)
            return ceil((height - safeOverlap).toDouble() / step).toInt().coerceAtLeast(1)
        }
        if (countFor(span) > cap) {
            // 反推不超过段数上限所需的段高：总高 + (段数-1)*重叠 = 段数*段高
            span = ceil((height + safeOverlap.toDouble() * (cap - 1)) / cap).toInt().coerceAtLeast(1)
        }
        val effectiveOverlap = min(safeOverlap, max(0, span / 4))
        val step = max(1, span - effectiveOverlap)
        val starts = mutableListOf<Int>()
        var y = 0
        while (y + span < height) {
            starts += y
            y += step
            if (starts.size >= cap) break
        }
        val lastStart = max(0, height - span)
        if (starts.isEmpty() || starts.last() != lastStart) {
            if (starts.size < cap) starts += lastStart else starts[starts.lastIndex] = lastStart
        }
        val orderedStarts = starts.distinct().sorted()
        // 极端超长图在达到上限时可能仍留空隙，把最后一段扩展到原图底部兜底。
        return orderedStarts.mapIndexed { index, top ->
            val segmentHeight = min(span, height - top)
            val overlapWithPrevious = if (index == 0) 0 else {
                val previousBottom = orderedStarts[index - 1] + span
                (previousBottom - top).coerceAtLeast(0)
            }
            Rm4ImageRegion(index, 0, top, width, segmentHeight, overlapWithPrevious)
        }
    }

    /**
     * 把用户给定的归一化坐标 [left, top, right, bottom]（0..1）裁剪到原图内，
     * 用于高分辨率图片局部细节分析；非法或过小的区域返回 null。
     */
    fun normalizedRegion(
        width: Int,
        height: Int,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        minEdgePx: Int = 16,
    ): Rm4ImageRegion? {
        if (width <= 0 || height <= 0) return null
        fun unit(v: Float): Float = if (v.isFinite()) v.coerceIn(0f, 1f) else 0f
        val l = unit(min(left, right))
        val r = unit(max(left, right))
        val t = unit(min(top, bottom))
        val b = unit(max(top, bottom))
        val x = floor(l * width).toInt().coerceIn(0, width)
        val y = floor(t * height).toInt().coerceIn(0, height)
        val x2 = ceil(r * width).toInt().coerceIn(0, width)
        val y2 = ceil(b * height).toInt().coerceIn(0, height)
        val w = x2 - x
        val h = y2 - y
        val minEdge = minEdgePx.coerceAtLeast(1)
        if (w < minEdge || h < minEdge) return null
        return Rm4ImageRegion(0, x, y, w, h)
    }


    /**
     * 多图 / 长截图的上下文标注：只在本次请求的图片副本前插入，不改数据库原始消息。
     * index 从 1 开始，与模型看到的图片出现顺序一致。
     */
    fun imageContextLabel(
        index: Int,
        total: Int,
        width: Int? = null,
        height: Int? = null,
        longScreenshot: Boolean = false,
    ): String {
        val position = if (total > 1) "图片 ${index.coerceAtLeast(1)}/$total" else "图片"
        val size = if (width != null && height != null && width > 0 && height > 0) " ${width}x$height" else ""
        val kind = if (longScreenshot) "长截图，已按阅读顺序分段并保留重叠" else "按对话顺序编号"
        return "[$position$size：$kind；可用“第 ${index.coerceAtLeast(1)} 张图”指代。]"
    }

    /** 只为最近的有界数量图片注入局部检查工具，避免长对话把工具提示词无限放大。 */
    fun boundedImageRefs(urls: List<String>, max: Int = 8): List<String> =
        urls.distinct().takeLast(max.coerceAtLeast(1))

    /** OCR 置信度文案：模型提示词要求对不确定文本标记低/中置信度，这里统一映射给 UI/诊断。 */
    fun confidenceLabel(confidence: String): String = when (confidence.trim().lowercase()) {
        "high", "高", "0.9", "0.95", "1.0" -> "高置信度"
        "low", "低", "不确定", "uncertain" -> "低置信度（请核对原图）"
        else -> "中置信度（建议核对）"
    }
}