package me.rerere.rikkahub.data.ai.rm4

/**
 * RM4 4.2.0 图表点列 / 刻度纯函数层。
 *
 * 集中存放可在 JVM 单测中直接验证的绘图数据规整逻辑，不依赖 Compose / Android：
 * - 非有限点（NaN / ±Inf）切分折线：不跨越缺失点、不连续点连线；
 * - 时间轴按数值稳定排序，并列时间戳保留原始先后顺序；
 * - x/y 序列对齐并按数值排序；
 * - 轴刻度清洗：去重、升序、夹取到范围内，避免重复标签与异常顺序。
 *
 * 阶跃 / 不连续函数：源采样在定义域断点处已经分段，本层只保证段内不跨缺失点，
 * 不在段内人为制造跳变，也不把真实跳变连成斜线。
 */
/** 对齐后的点：横轴 x、纵轴 y、在原始序列中的下标（用于回查标签）。 */
data class Rm4AlignedPoint(val x: Double, val y: Double, val sourceIndex: Int)

object Rm4PlotSeries {

    /** 一个点是否两个坐标都有限（NaN / ±Inf 视为缺失点）。 */
    fun finitePair(p: Pair<Double, Double>): Boolean = p.first.isFinite() && p.second.isFinite()

    /**
     * 将点列按非有限点切分为连续分段，丢弃长度不足 2 的分段。
     * 切分处两侧的点各自成段，不会在缺失点之间连线。
     */
    fun splitFiniteSegments(points: List<Pair<Double, Double>>): List<List<Pair<Double, Double>>> {
        val segments = mutableListOf<MutableList<Pair<Double, Double>>>()
        var current: MutableList<Pair<Double, Double>>? = null
        points.forEach { p ->
            if (!finitePair(p)) {
                current = null
                return@forEach
            }
            val segment = current ?: mutableListOf<Pair<Double, Double>>().also { segments += it; current = it }
            segment += p
        }
        return segments.filter { it.size >= 2 }
    }

    /**
     * 按 x 数值稳定排序：x 相等时保留原始相对顺序。
     * 用于时间序列：合法的重复时间戳在排序后仍相邻，先后顺序与输入一致。
     * 非有限点先被剔除。
     */
    fun sortByXStable(points: List<Pair<Double, Double>>): List<Pair<Double, Double>> {
        val finite = points.filter { finitePair(it) }
        return finite.mapIndexed { index, point -> index to point }
            .sortedWith(compareBy({ it.second.first }, { it.first }))
            .map { it.second }
    }

    /**
     * 对齐 x/y 序列：长度不一致时截断到较短一侧；丢弃非有限点；按 x 数值排序。
     * x 缺失时由调用方提供下标作为横轴数值。
     */
    fun alignXValues(xs: List<Double>, ys: List<Double>): List<Pair<Double, Double>> {
        val count = minOf(xs.size, ys.size)
        return sortByXStable((0 until count).map { xs[it] to ys[it] })
    }

    /**
     * 对齐 x/y 序列并保留原始下标；长度不一致截断到较短一侧；丢弃非有限点；
     * 按 x 数值稳定排序，并列 x 保留原始先后。供渲染与触摸命中共用同一套点序。
     */
    fun alignIndexed(xs: List<Double>, ys: List<Double>): List<Rm4AlignedPoint> {
        val count = minOf(xs.size, ys.size)
        return (0 until count)
            .map { Rm4AlignedPoint(xs[it], ys[it], it) }
            .filter { it.x.isFinite() && it.y.isFinite() }
            .sortedWith(compareBy({ it.x }, { it.sourceIndex }))
    }

    /**
     * 清洗轴刻度：保留有限值并夹取到 [min, max]，升序去重。
     * 间距小于 [min, max] 1e-9 的重复刻度只保留靠前的一个，
     * 避免浮点误差造成重复标签或异常顺序。边界非有限时返回空刻度；
     * 范围非法（max <= min）时回退到升序的两端，仍保证升序契约。
     */
    fun cleanAxisTicks(ticks: List<Double>, min: Double, max: Double): List<Double> {
        if (!min.isFinite() || !max.isFinite()) return emptyList()
        if (max <= min) return listOf(max, min).distinct()
        val sorted = ticks.filter { it.isFinite() && it >= min && it <= max }.sorted()
        val minGap = (max - min) * 1e-9
        val out = mutableListOf<Double>()
        sorted.forEach { value ->
            val last = out.lastOrNull()
            if (last == null || value - last > minGap) out += value
        }
        return out
    }
}
