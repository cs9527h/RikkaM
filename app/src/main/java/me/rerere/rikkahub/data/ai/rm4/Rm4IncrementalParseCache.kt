package me.rerere.rikkahub.data.ai.rm4

/**
 * 4.2.2 流式增量解析缓存。
 *
 * 对同一条持续增长的消息，在最后一个尚未闭合的 rm4-ui/特殊围栏之前，前缀内容已经稳定，
 * 复用其上一帧解析完成的结果，只对尾部（围栏开口起）重新解析，避免每帧整条消息重解析。
 * 当无法安全切分（围栏归属变化、前缀边界不稳定等）时，回退到整条 [Rm4NativeRichMedia.prepare]，
 * 返回结果与直接调用 prepare 完全等价（segment 内容/顺序、pending 标志一致）。
 *
 * 线程安全：内部所有状态访问都在同一把锁上。
 * 缓存仅保留最近 [MAX_ENTRIES] 条消息的进程内对象引用，不落盘、不写日志、不对外暴露内容；
 * [clear] 供测试与会话切换/重新生成时清空。
 */
object Rm4IncrementalParseCache {
    private const val MAX_ENTRIES = 4

    private data class Entry(
        val fullContent: String,
        val stablePrefix: String,
        val prepared: Rm4NativePrepared,
    )

    private data class Split(val stablePrefix: String, val tail: String)

    private val lock = Any()
    private val entries = ArrayDeque<Entry>()

    // 与 Rm4NativeRichMedia.specialLanguages 保持一致：这类围栏未闭合时属于流式 pending 区域。
    private val specialLanguages = setOf(
        "rm4-ui", "rm4-json", "rm4-rich", "rm4-chart", "rm4-table", "rm4-flow", "rm4-mindmap",
        "rm4-plot", "rm4-calc", "rm4-card", "rm4-simulator", "rm4-sim", "rm4-math", "mermaid",
    )

    /**
     * 解析入口。非流式直接整条解析；流式优先复用已稳定前缀的缓存结果，不安全时回退整条解析。
     */
    fun prepare(content: String, streaming: Boolean = false): Rm4NativePrepared {
        if (!streaming) {
            return Rm4NativeRichMedia.prepare(content, streaming = false)
        }
        synchronized(lock) {
            val split = stableSplit(content)
            val hit = entries.lastOrNull { content.startsWith(it.fullContent) }
            if (hit != null && hit.stablePrefix == split.stablePrefix) {
                if (split.tail.isEmpty()) {
                    // 整段已稳定且与缓存内容一致，直接复用上一帧结果。
                    return hit.prepared
                }
                val tailPrepared = Rm4NativeRichMedia.prepare(split.tail, streaming = true)
                val combined = combine(hit.prepared, tailPrepared)
                entries.remove(hit)
                entries.addLast(Entry(content, split.stablePrefix, hit.prepared))
                evictIfNeeded()
                return combined
            }
            // 前缀边界不稳定或不属于同一条增长消息：回退整条解析，保证结果等价。
            val prepared = Rm4NativeRichMedia.prepare(content, streaming = true)
            entries.remove(hit)
            entries.addLast(Entry(content, split.stablePrefix, prepared))
            evictIfNeeded()
            return prepared
        }
    }

    /** 清空全部进程内缓存（测试、会话切换、重新生成时调用）。 */
    fun clear() {
        synchronized(lock) { entries.clear() }
    }

    private fun evictIfNeeded() {
        while (entries.size > MAX_ENTRIES) entries.removeFirst()
    }

    /** 拼接前缀与尾部解析结果，相邻 Markdown 段按主管线规则合并；pending 取逻辑或。 */
    private fun combine(prefix: Rm4NativePrepared, tail: Rm4NativePrepared): Rm4NativePrepared {
        val merged = mutableListOf<Rm4RichSegment>()
        for (segment in prefix.result.segments + tail.result.segments) {
            val last = merged.lastOrNull()
            if (segment is Rm4RichSegment.Markdown && last is Rm4RichSegment.Markdown) {
                merged[merged.lastIndex] = Rm4RichSegment.Markdown(last.text + segment.text)
            } else {
                merged += segment
            }
        }
        val errors = prefix.result.errors + tail.result.errors
        val pending = prefix.pending || tail.pending
        return Rm4NativePrepared(Rm4RichParseResult(merged, errors), pending)
    }

    /**
     * 扫描围栏状态：最后一个未闭合特殊围栏开口行之前的前缀视为稳定；其后内容作为尾部重解析。
     * 未遇到未闭合特殊围栏时，整段视为稳定，尾部为空。普通代码围栏按非特殊围栏跟踪开合。
     */
    private fun stableSplit(content: String): Split {
        val lines = content.split("\n")
        var inSpecial = false
        var specialFenceChar = '\u0000'
        var specialFenceLen = 0
        var inOther = false
        var otherFenceChar = '\u0000'
        var otherFenceLen = 0
        var offset = 0
        var specialOpenOffset = 0
        for ((index, line) in lines.withIndex()) {
            val trimmed = line.trim()
            val lineLen = line.length + if (index == lines.lastIndex) 0 else 1
            when {
                inSpecial -> {
                    val closing = trimmed.length >= specialFenceLen &&
                        trimmed.startsWith(specialFenceChar.toString().repeat(specialFenceLen)) &&
                        trimmed.all { it == specialFenceChar }
                    if (closing) inSpecial = false
                    offset += lineLen
                }
                inOther -> {
                    val closing = trimmed.length >= otherFenceLen &&
                        trimmed.startsWith(otherFenceChar.toString().repeat(otherFenceLen)) &&
                        trimmed.all { it == otherFenceChar }
                    if (closing) inOther = false
                    offset += lineLen
                }
                else -> {
                    val fence = fenceOpen(line)
                    if (fence != null) {
                        val (marker, lang) = fence
                        if (lang in specialLanguages) {
                            inSpecial = true
                            specialOpenOffset = offset
                            specialFenceChar = marker.first()
                            specialFenceLen = marker.length
                        } else {
                            inOther = true
                            otherFenceChar = marker.first()
                            otherFenceLen = marker.length
                        }
                    }
                    offset += lineLen
                }
            }
        }
        return if (inSpecial) {
            Split(content.substring(0, specialOpenOffset), content.substring(specialOpenOffset))
        } else {
            Split(content, "")
        }
    }

    private fun fenceOpen(line: String): Pair<String, String>? {
        val trimmed = line.trimStart()
        if (!trimmed.startsWith('`') && !trimmed.startsWith('~')) return null
        val match = fenceOpenRegex.find(trimmed) ?: return null
        return match.groupValues[1] to match.groupValues[2].trim().lowercase()
    }

    private val fenceOpenRegex = Regex("^(```+|~~~+)([^`\\s]*).*$")
}
