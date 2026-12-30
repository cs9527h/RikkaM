package me.rerere.rikkahub.data.ai.rm4

import java.io.File
import java.security.MessageDigest

/** 文档内公式编号与交叉引用：按出现顺序为带 id 的 math 块编号，text/markdown 中的 \ref{id}、\eqref{id}、[[eq:id]] 解析为 (n)。 */
object Rm4EquationReferences {
    private val refPattern = Regex("""\\(?:eq)?ref\{([^{}]+)\}|\[\[eq:([^\[\]]+)\]\]""")

    fun collect(document: Rm4RichDocument): Map<String, Int> {
        val result = linkedMapOf<String, Int>()
        fun visit(blocks: List<Rm4RichBlock>) {
            for (block in blocks) {
                if (block.normalizedType == "math" && block.id.isNotBlank()) {
                    val id = block.id.trim()
                    if (id !in result) result[id] = result.size + 1
                }
                if (block.items.isNotEmpty()) visit(block.items)
            }
        }
        visit(document.blocks)
        return result
    }

    /** 跨多个文档段统一编号：同一条消息里公式编号连续，引用不因分段而失效。 */
    fun collect(documents: List<Rm4RichDocument>): Map<String, Int> {
        val result = linkedMapOf<String, Int>()
        for (document in documents) {
            for (id in collect(document).keys) {
                if (id !in result) result[id] = result.size + 1
            }
        }
        return result
    }

    fun resolveText(text: String, refs: Map<String, Int>): String {
        if (text.isEmpty() || refs.isEmpty()) return text
        return refPattern.replace(text) { match ->
            val id = (match.groupValues[1].ifBlank { match.groupValues[2] }).trim()
            refs[id]?.let { "($it)" } ?: match.value
        }
    }
}

enum class Rm4ChemScript { NONE, SUB, SUPER }
data class Rm4ChemToken(val text: String, val script: Rm4ChemScript = Rm4ChemScript.NONE)

/** 轻量通用化学式格式化：元素个数下标、离子电荷上标与常见反应箭头；不依赖外部服务或脚本引擎。 */
object Rm4ChemistryFormatter {
    private val arrows = listOf("<=>" to "⇌", "<->" to "↔", "-->" to "→", "->" to "→", "=>" to "⇒")

    fun tokenize(formula: String): List<Rm4ChemToken> {
        val src = formula.trim()
        if (src.isEmpty()) return emptyList()
        val out = mutableListOf<Rm4ChemToken>()
        val plain = StringBuilder()
        fun flushPlain() {
            if (plain.isNotEmpty()) {
                out += Rm4ChemToken(plain.toString())
                plain.clear()
            }
        }
        var i = 0
        while (i < src.length) {
            val arrow = arrows.firstOrNull { src.startsWith(it.first, i) }
            if (arrow != null) {
                flushPlain(); out += Rm4ChemToken(arrow.second); i += arrow.first.length; continue
            }
            val c = src[i]
            if (c == '^') {
                flushPlain()
                var j = i + 1
                val sb = StringBuilder()
                while (j < src.length && (src[j].isDigit() || src[j] == '+' || src[j] == '-')) sb.append(src[j++])
                if (sb.isNotEmpty()) {
                    out += Rm4ChemToken(sb.toString(), Rm4ChemScript.SUPER)
                    i = j; continue
                }
            }
            if (c.isDigit()) {
                val prev = plain.lastOrNull() ?: out.lastOrNull()?.text?.lastOrNull()
                val isSubscript = prev != null && (prev.isLetter() || prev == ')' || prev == ']')
                var j = i
                val sb = StringBuilder()
                while (j < src.length && src[j].isDigit()) sb.append(src[j++])
                if (isSubscript) {
                    flushPlain(); out += Rm4ChemToken(sb.toString(), Rm4ChemScript.SUB)
                    i = j; continue
                }
                plain.append(sb); i = j; continue
            }
            plain.append(c); i++
        }
        flushPlain()
        return out
    }
}

/** OCR 缓存命名空间与内容指纹：图片路径相同但内容/资源包/提示词/模型变化时不得命中旧缓存。 */
object Rm4OcrCachePolicy {
    const val CACHE_SCHEMA = "rm4-ocr-v2"

    fun contentDigest(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes)
        .joinToString("") { "%02x".format(it) }

    fun contentDigest(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun cacheKey(
        imageUrl: String,
        contentSha256: String,
        packVersion: String,
        modelId: String,
        prompt: String,
    ): String {
        val promptDigest = contentDigest(prompt.toByteArray(Charsets.UTF_8)).take(16)
        return listOf(CACHE_SCHEMA, imageUrl, contentSha256.ifBlank { "nohash" }, packVersion, modelId, promptDigest).joinToString("|")
    }
}
