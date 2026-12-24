package me.rerere.rikkahub.data.ai.rm4

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.hypot

/** 通用平面几何纯函数：供几何画板交互与独立单元测试使用，不依赖 Compose。 */
object Rm4GeometryMath {
    fun signedArea(points: List<Pair<Double, Double>>): Double {
        if (points.size < 3) return 0.0
        var sum = 0.0
        for (i in points.indices) {
            val a = points[i]
            val b = points[(i + 1) % points.size]
            sum += a.first * b.second - b.first * a.second
        }
        return sum / 2.0
    }

    fun area(points: List<Pair<Double, Double>>): Double = abs(signedArea(points))

    fun perimeter(points: List<Pair<Double, Double>>, closed: Boolean = true): Double {
        if (points.size < 2) return 0.0
        var total = 0.0
        for (i in 0 until points.size - 1) {
            total += hypot(points[i + 1].first - points[i].first, points[i + 1].second - points[i].second)
        }
        if (closed && points.size >= 3) {
            val first = points.first(); val last = points.last()
            total += hypot(first.first - last.first, first.second - last.second)
        }
        return total
    }

    /** 顶点 i 处两边夹角（0..180 度）；点数不足或边退化时为 null。 */
    fun angleAtDegrees(points: List<Pair<Double, Double>>, index: Int): Double? {
        if (points.size < 3 || index !in points.indices) return null
        val center = points[index]
        val prev = points[(index - 1 + points.size) % points.size]
        val next = points[(index + 1) % points.size]
        val ax = prev.first - center.first; val ay = prev.second - center.second
        val bx = next.first - center.first; val by = next.second - center.second
        val la = hypot(ax, ay); val lb = hypot(bx, by)
        if (la <= 1e-12 || lb <= 1e-12) return null
        val cos = ((ax * bx + ay * by) / (la * lb)).coerceIn(-1.0, 1.0)
        return Math.toDegrees(acos(cos))
    }

    fun edgeLengths(points: List<Pair<Double, Double>>, closed: Boolean = true): List<Double> {
        if (points.size < 2) return emptyList()
        val out = ArrayList<Double>()
        for (i in 0 until points.size - 1) {
            out += hypot(points[i + 1].first - points[i].first, points[i + 1].second - points[i].second)
        }
        if (closed && points.size >= 3) {
            out += hypot(points.first().first - points.last().first, points.first().second - points.last().second)
        }
        return out
    }

    /** 屏幕坐标到数据坐标，供几何画板拖动顶点时使用。 */
    fun screenToData(
        sx: Float, sy: Float,
        canvasWidth: Float, canvasHeight: Float,
        xRange: Pair<Double, Double>, yRange: Pair<Double, Double>,
    ): Pair<Double, Double>? {
        if (canvasWidth <= 0f || canvasHeight <= 0f) return null
        val xSpan = (xRange.second - xRange.first).takeIf { it > 1e-12 } ?: return null
        val ySpan = (yRange.second - yRange.first).takeIf { it > 1e-12 } ?: return null
        val unit = minOf(canvasWidth / xSpan, canvasHeight / ySpan)
        val drawW = (xSpan * unit).toFloat()
        val drawH = (ySpan * unit).toFloat()
        val ox = (canvasWidth - drawW) / 2f
        val oy = (canvasHeight - drawH) / 2f
        if (sx < ox || sx > ox + drawW || sy < oy || sy > oy + drawH) return null
        val x = xRange.first + (sx - ox) / drawW * xSpan
        val y = yRange.second - (sy - oy) / drawH * ySpan
        return if (x.isFinite() && y.isFinite()) x to y else null
    }
}
