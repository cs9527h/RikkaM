package me.rerere.rikkahub.data.ai.tools

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.estimateTokenCount
import me.rerere.rikkahub.data.ai.memory.MemoryConflictDetector
import me.rerere.rikkahub.data.ai.memory.MemoryGateRejections
import me.rerere.rikkahub.data.ai.memory.MemoryScopes
import me.rerere.rikkahub.data.ai.memory.MemoryValueGate
import me.rerere.rikkahub.data.ai.memory.statedFactKeys
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.MemoryFile
import me.rerere.rikkahub.data.repository.MemoryRepository
import me.rerere.rikkahub.data.repository.MemoryWriteResult
import java.time.Instant
import kotlin.uuid.Uuid

object MemoryToolNames {
    const val READ = "memory_read"
    const val PROJECT_READ = "project_memory_read"
    const val WRITE = "memory_write"
    const val STR_REPLACE = "memory_str_replace"
    const val APPEND = "memory_append"
    const val DELETE = "memory_delete"
    const val LIST = "memory_list"

    /** 会改动记忆库的工具 */
    val WRITES = setOf(WRITE, STR_REPLACE, APPEND, DELETE)
}

private const val MAX_READ_PATHS = 20

private const val IF_VERSION_DESCRIPTION =
    "The version returned by the most recent read or write of this file"

/**
 * 记忆库的读写工具，[assistantId] 决定操作哪个记忆库（助手自己的或全局的）。
 *
 * 何时读、何时写由 system prompt 里的记忆片段约束，这里只描述每个工具本身。
 *
 * @param valueGate 传入 [MemoryValueGate] 时，写入前会先过一遍「值不值得记」的判定
 *   （RM-032）。后台自动整理用它挡住「帮我查一下」「谢谢」「这是什么？」这类噪声；
 *   用户明确要求写记忆的聊天路径不传，保持「用户让写就写」。
 */
fun buildMemoryTools(
    repository: MemoryRepository,
    assistantId: String,
    maxReadChars: Int = Int.MAX_VALUE,
    maxReadTokens: Int? = null,
    maxListedFiles: Int = Int.MAX_VALUE,
    valueGate: MemoryValueGate? = null,
): List<Tool> = listOf(
    buildMemoryReadTool(
        name = MemoryToolNames.READ,
        description = "Read one or more memory files. Returns content and version. " +
            "If a result has next_offset, request that offset for the same path to read more.",
        maxReadChars = maxReadChars,
        maxReadTokens = maxReadTokens,
    ) { paths -> readMemoryFiles(repository, assistantId, paths) },
    Tool(
        name = MemoryToolNames.WRITE,
        // 改的是用户记忆文件：中断后不能自动再写/再删一次
        sideEffects = true,
        description = """
            Create a memory file or overwrite it entirely. content is the complete file; lines not included are removed.
            if_version: pass "new" for a new file, or the version returned by the most recent read or write of an existing file.
        """.trimIndent(),
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("path", stringSchema("Path of the file, e.g. /topics/food.md"))
                    put("content", stringSchema("The complete file content"))
                    put("if_version", stringSchema("\"new\" for a new file, otherwise the file's current version"))
                },
                required = listOf("path", "content", "if_version")
            )
        },
        execute = { args -> run {
            val path = args.string("path")
            var content = args.string("content")
            val ifVersion = args.string("if_version")
            if (valueGate != null && ifVersion == MemoryRepository.NEW_FILE_VERSION) {
                // 新建文件是自动整理最常走的路径：整段都是噪声时直接拒绝，别把它变成一份
                // 以后每轮都会被召回的记忆。已经有正文的文件不动，避免误删用户内容。
                val stored = repository.getFile(assistantId, path)?.let { statedFactKeys(it.body) }.orEmpty()
                val judged = valueGate.judgeBody(content, stored)
                MemoryGateRejections.recordAll(judged.dropped)
                if (judged.kept.isEmpty()) {
                    return@run toolOutput {
                        put("status", "skipped")
                        put("path", path)
                        put(
                            "message",
                            "Nothing here is durable enough to remember, so the file was not created. " +
                                "Reason: ${judged.dropped.firstOrNull()?.reason?.label ?: "no facts"}. " +
                                "Do not retry with the same text; skip it instead.",
                        )
                        put("dropped", buildJsonArray {
                            judged.dropped.take(5).forEach { verdict ->
                                add(buildJsonObject {
                                    put("reason", verdict.reason?.name ?: "")
                                })
                            }
                        })
                    }
                }
                content = checkNotNull(judged.filteredBody)
            }
            guarded(content) {
                repository.writeFile(assistantId, path, content, ifVersion, requireActive = true)
            }.toToolOutput(path)
        } }
    ),
    Tool(
        name = MemoryToolNames.STR_REPLACE,
        // 改的是用户记忆文件：中断后不能自动再写/再删一次
        sideEffects = true,
        description = """
            Replace the single occurrence of old_str in a memory file with new_str. An empty new_str deletes it.
            Rejected when old_str matches zero or several places.
        """.trimIndent(),
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("path", stringSchema("Path of the file"))
                    put("old_str", stringSchema("Text to replace; must match exactly one place"))
                    put("new_str", stringSchema("Replacement text; empty to delete"))
                    put("if_version", stringSchema(IF_VERSION_DESCRIPTION))
                },
                required = listOf("path", "old_str", "new_str", "if_version")
            )
        },
        execute = { args ->
            val path = args.string("path")
            val newStr = args.string("new_str")
            guarded(newStr) {
                repository.replaceInFile(
                    assistantId, path, args.string("old_str"), newStr, args.string("if_version"), requireActive = true,
                )
            }.toToolOutput(path)
        }
    ),
    Tool(
        name = MemoryToolNames.APPEND,
        // 改的是用户记忆文件：中断后不能自动再写/再删一次
        sideEffects = true,
        description = "Append one line to the end of a memory file.",
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("path", stringSchema("Path of the file"))
                    put("content", stringSchema("The line to append"))
                    put("if_version", stringSchema(IF_VERSION_DESCRIPTION))
                },
                required = listOf("path", "content", "if_version")
            )
        },
        execute = { args -> run {
            val path = args.string("path")
            var content = args.string("content")
            if (content.isBlank()) error("content must not be blank")
            val existing = repository.getFile(assistantId, path)?.takeUnless { it.isOutdated }
            if (valueGate != null) {
                val stored = existing?.let { statedFactKeys(it.body) }.orEmpty()
                val judged = valueGate.judgeBody(content, stored)
                MemoryGateRejections.recordAll(judged.dropped)
                if (judged.kept.isEmpty()) {
                    return@run toolOutput {
                        put("status", "skipped")
                        put("path", path)
                        put(
                            "message",
                            "This line was not appended: ${judged.dropped.firstOrNull()?.reason?.label ?: "no facts"}. " +
                                "Only durable, user-stated facts belong in memory; skip it.",
                        )
                    }
                }
                content = checkNotNull(judged.filteredBody)
            }
            // 先看旧条目：同一个文件里已经有肯定/否定相反、数字不同或几乎同文的条目时，
            // 不直接追加，而是把旧条目和当前版本交回模型，让它读完后用 str_replace 合并。
            val duplicates = existing
                ?.let { MemoryConflictDetector.findDuplicates(content, it.body) }
                .orEmpty()
            val conflicts = existing
                ?.let { MemoryConflictDetector.findConflicts(content, it.body) }
                .orEmpty()
            if (duplicates.isNotEmpty()) {
                // 同一句话已经存在：不改动文件，把旧条目和版本交回模型，避免同一事实存两份、
                // 也避免模型为了「更新」而把原有来源行删掉。
                toolOutput {
                    put("status", "duplicate")
                    put("path", existing?.path ?: path)
                    put(
                        "message",
                        "$path already contains the same entry; nothing was appended. " +
                            "Ask the user before changing it, then use ${MemoryToolNames.STR_REPLACE} " +
                            "with current_version if it really needs updating."
                    )
                    put("duplicates", buildJsonArray {
                        duplicates.forEach { duplicate ->
                            add(buildJsonObject {
                                put("existing", duplicate.existing)
                                put("incoming", duplicate.incoming)
                            })
                        }
                    })
                    existing?.let { put("current_version", it.version) }
                }
            } else if (conflicts.isEmpty()) {
                guarded(content) {
                    repository.appendToFile(assistantId, path, content, args.string("if_version"), requireActive = true)
                }.toToolOutput(path)
            } else {
                toolOutput {
                    put(
                        "error",
                        "Possible conflict: $path already contains an entry about the same thing. " +
                            "Read the file, then merge with ${MemoryToolNames.STR_REPLACE} using the current_version. " +
                            "Do not append a contradictory line."
                    )
                    put("conflicts", buildJsonArray {
                        conflicts.forEach { conflict ->
                            add(buildJsonObject {
                                put("existing", conflict.existing)
                                put("incoming", conflict.incoming)
                                put("reason", conflict.reason)
                            })
                        }
                    })
                    existing?.let { put("current_version", it.version) }
                }
            }
        } }
    ),
    Tool(
        name = MemoryToolNames.DELETE,
        // 改的是用户记忆文件：中断后不能自动再写/再删一次
        sideEffects = true,
        description = "Remove an entire memory file from recall. It moves to Recently deleted, so the user " +
            "can restore it. Only use when the user explicitly asks to forget a whole topic.",
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("path", stringSchema("Path of the file"))
                    put("if_version", stringSchema(IF_VERSION_DESCRIPTION))
                },
                required = listOf("path", "if_version")
            )
        },
        execute = { args ->
            val path = args.string("path")
            repository.deleteFile(assistantId, path, args.string("if_version"), requireActive = true).toToolOutput(path)
        }
    ),
    Tool(
        name = MemoryToolNames.LIST,
        description = "List memory files (path, size, update time), optionally filtered by path prefix.",
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("path_prefix", stringSchema("Only list files whose path starts with this, e.g. /people/"))
                }
            )
        },
        execute = { args ->
            val prefix = (args.jsonObject["path_prefix"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val files = if (maxListedFiles == Int.MAX_VALUE) {
                repository.getFiles(assistantId).filter { it.path.startsWith(prefix) }
            } else {
                repository.listForChat(assistantId, prefix, maxListedFiles)
            }
            toolOutput {
                put("files", buildJsonArray {
                    files.filterNot { it.isOutdated }.forEach { file ->
                        add(buildJsonObject {
                            put("path", file.path)
                            put("size", file.content.toByteArray().size)
                            put("updated_at", Instant.ofEpochMilli(file.updatedAt).toString())
                        })
                    }
                })
            }
        }
    ),
)

/** The workspace ID comes from the effective assistant for this conversation, never tool arguments. */
internal suspend fun buildProjectMemoryReadToolIfAvailable(
    repository: MemoryRepository,
    assistant: Assistant,
    maxReadChars: Int = Int.MAX_VALUE,
    maxReadTokens: Int? = null,
    workspaceExists: suspend (Uuid) -> Boolean,
): Tool? {
    if (!assistant.enableMemory || assistant.useGlobalMemory) return null
    val workspaceId = assistant.workspaceId ?: return null
    if (!workspaceExists(workspaceId)) return null
    val scope = MemoryScopes.projectScope(workspaceId)
    return buildMemoryReadTool(
        name = MemoryToolNames.PROJECT_READ,
        description = "Read additional details for a memory path relevant to this conversation's assigned project. " +
            "Use a path from project recall or supplied by the user. This is read-only and separate from " +
            "memory_read, which reads private or global memory. Use next_offset to continue the same path.",
        maxReadChars = maxReadChars,
        maxReadTokens = maxReadTokens,
    ) { paths ->
        if (!workspaceExists(workspaceId)) return@buildMemoryReadTool null
        val files = readMemoryFiles(repository, scope, paths)
        // If deletion overlapped a suspended read, don't return the old project content.
        if (workspaceExists(workspaceId)) files else null
    }
}

private suspend fun readMemoryFiles(
    repository: MemoryRepository,
    scope: String,
    paths: List<String>,
): Map<String, MemoryFile?> =
    paths.associateWith { repository.getFile(scope, it)?.takeUnless { file -> file.isOutdated } }

private fun buildMemoryReadTool(
    name: String,
    description: String,
    maxReadChars: Int,
    maxReadTokens: Int?,
    readFiles: suspend (List<String>) -> Map<String, MemoryFile?>?,
): Tool = Tool(
    name = name,
    description = description,
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("offset", buildJsonObject {
                    put("type", "integer")
                    put("description", "Optional character offset for a single path.")
                })
                put("path", buildJsonObject {
                    put("type", "array")
                    put("items", buildJsonObject { put("type", "string") })
                    put("maxItems", MAX_READ_PATHS)
                    put("description", "Paths of the files to read, e.g. [\"/topics/food.md\"]")
                })
            },
            required = listOf("path")
        )
    },
    execute = execute@{ args ->
        // 有些模型只读一个文件时会直接传字符串
        val paths = when (val path = args.jsonObject["path"]) {
            is JsonArray -> path.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            is JsonPrimitive -> listOfNotNull(path.contentOrNull)
            else -> emptyList()
        }.take(MAX_READ_PATHS)
        if (paths.isEmpty()) error("path is required")

        val files = readFiles(paths) ?: return@execute toolOutput {
            put("error", "Project memory for this conversation is no longer available.")
        }
        val requestedOffset = (args.jsonObject["offset"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
            ?.takeIf { paths.size == 1 }?.coerceAtLeast(0) ?: 0
        val response = buildMemoryReadResponse(files, requestedOffset, maxReadChars, maxReadTokens)
        listOf(UIMessagePart.Text(response.toString()))
    }
)

/**
 * 组 memory_read 响应。旧的字符上限模式保持原行为；聊天路径传入 [maxReadTokens] 时，
 * 以最终 JSON 序列化后的应用内 Token 估算为准（中文、JSON 转义、路径与 not_found 元数据都计入），
 * 偏移量和续读点不会切开 UTF-16 代理对，且不会产生 next_offset 等于当前 offset 的空续读。
 */
internal fun buildMemoryReadResponse(
    files: Map<String, MemoryFile?>,
    requestedOffset: Int,
    maxReadChars: Int = Int.MAX_VALUE,
    maxReadTokens: Int? = null,
): JsonObject {
    val existing = files.values.filterNotNull()
    val allNotFound = files.filterValues { it == null }.keys.toList()
    if (maxReadTokens == null) {
        var remaining = maxReadChars
        return buildJsonObject {
            put("files", buildJsonArray {
                existing.forEach { file ->
                    val content = file.recallContent
                    val offset = requestedOffset.coerceAtMost(content.length)
                    val text = content.drop(offset).take(remaining).trimEnd { it.isHighSurrogate() }
                    remaining -= text.length
                    add(buildJsonObject {
                        put("path", file.path)
                        put("version", file.version)
                        put("content", text)
                        if (offset + text.length < content.length) put("next_offset", offset + text.length)
                    })
                }
            })
            if (allNotFound.isNotEmpty()) put("not_found", buildJsonArray { allNotFound.forEach { add(it) } })
        }
    }

    class Draft(val file: MemoryFile, val start: Int, var text: String = "", var nextOffset: Int? = null)

    val drafts = existing.map { file ->
        val content = file.recallContent
        Draft(file, safeMemoryReadOffset(content, if (existing.size == 1) requestedOffset else 0))
    }
    var includedNotFound = allNotFound.toList()
    var omittedNotFound = 0

    fun render(): JsonObject = buildJsonObject {
        put("files", buildJsonArray {
            drafts.forEach { draft ->
                add(buildJsonObject {
                    put("path", draft.file.path)
                    put("version", draft.file.version)
                    put("content", draft.text)
                    draft.nextOffset?.let { put("next_offset", it) }
                })
            }
        })
        if (includedNotFound.isNotEmpty()) put("not_found", buildJsonArray { includedNotFound.forEach { add(it) } })
        if (omittedNotFound > 0) put("not_found_truncated", omittedNotFound)
    }

    fun tokens(): Int = estimateTokenCount(render().toString())

    // 元数据本身超预算时优先丢弃尾部的 not_found 长路径，绝不静默返回空响应。
    while (includedNotFound.isNotEmpty() && tokens() > maxReadTokens) {
        includedNotFound = includedNotFound.dropLast(1)
        omittedNotFound = allNotFound.size - includedNotFound.size
    }
    if (tokens() > maxReadTokens) {
        val error = buildJsonObject { put("error", "memory_read response exceeds the token budget") }
        if (estimateTokenCount(error.toString()) <= maxReadTokens) return error
        return buildJsonObject {}
    }

    var remainingChars = maxReadChars
    for (draft in drafts) {
        if (remainingChars <= 0) break
        val content = draft.file.recallContent
        val available = (content.length - draft.start).coerceAtLeast(0)
        val cap = minOf(available, remainingChars)
        if (cap <= 0) continue

        fun apply(kRaw: Int): Int {
            var k = kRaw.coerceIn(0, cap)
            while (k > 0 && content[draft.start + k - 1].isHighSurrogate()) k--
            draft.text = if (k > 0) content.substring(draft.start, draft.start + k) else ""
            draft.nextOffset = if (k > 0 && draft.start + k < content.length) draft.start + k else null
            return k
        }

        var low = 0
        var high = cap
        while (low < high) {
            val mid = (low + high + 1) / 2
            apply(mid)
            if (tokens() <= maxReadTokens) low = mid else high = mid - 1
        }
        var k = apply(low)
        while (k > 0 && tokens() > maxReadTokens) {
            k = apply(k - 1)
        }
        remainingChars -= k
    }
    return render()
}

/** 偏移落在 UTF-16 代理对中间时退回高代理项起点，避免 drop 出半个字符。 */
internal fun safeMemoryReadOffset(content: String, requested: Int): Int {
    var offset = requested.coerceIn(0, content.length)
    if (offset in 1 until content.length &&
        content[offset - 1].isHighSurrogate() && content[offset].isLowSurrogate()
    ) {
        offset -= 1
    }
    return offset
}

/** 这次工具调用成功改动的记忆文件路径；不是写工具、还没执行或写入被拒绝时返回 null */
fun UIMessagePart.Tool.memoryWritePath(): String? {
    if (toolName !in MemoryToolNames.WRITES || !isExecuted) return null
    val result = runCatching {
        Json.parseToJsonElement(output.filterIsInstance<UIMessagePart.Text>().joinToString("") { it.text })
    }.getOrNull() as? JsonObject ?: return null
    if ("error" in result) return null
    return (result["path"] as? JsonPrimitive)?.contentOrNull
}

private fun stringSchema(description: String) = buildJsonObject {
    put("type", "string")
    put("description", description)
}

private fun JsonElement.string(key: String): String =
    (jsonObject[key] as? JsonPrimitive)?.contentOrNull ?: error("$key is required")

private fun toolOutput(builder: JsonObjectBuilder.() -> Unit): List<UIMessagePart> =
    listOf(UIMessagePart.Text(buildJsonObject(builder).toString()))

private inline fun guarded(content: String, write: () -> MemoryWriteResult): MemoryWriteResult {
    val forbidden = findForbiddenMemoryContent(content) ?: return write()
    return MemoryWriteResult.Rejected(
        "Refused: the content looks like it contains $forbidden, which is never stored in memory. " +
            "Leave it out, and tell the user in one sentence that it cannot be saved."
    )
}

// 冲突时带上最新内容和版本，模型可以在同一轮里合并后重试
private fun MemoryWriteResult.toToolOutput(path: String): List<UIMessagePart> = toolOutput {
    when (val result = this@toToolOutput) {
        is MemoryWriteResult.Success -> {
            val file = result.file
            put("path", file?.path ?: path)
            if (file != null) put("version", file.version) else put("deleted", true)
        }

        is MemoryWriteResult.Conflict -> putConflict(path, result.current)
        is MemoryWriteResult.Rejected -> put("error", result.reason)
    }
}

private fun JsonObjectBuilder.putConflict(path: String, current: MemoryFile?) {
    if (current == null) {
        put(
            "error",
            "$path does not exist. Create it with ${MemoryToolNames.WRITE} and " +
                "if_version=\"${MemoryRepository.NEW_FILE_VERSION}\"."
        )
        return
    }
    put(
        "error",
        "Version conflict: $path already exists or has changed since you read it. " +
            "Merge your change into current_content and retry with current_version."
    )
    put("current_version", current.version)
    put("current_content", current.content)
}
