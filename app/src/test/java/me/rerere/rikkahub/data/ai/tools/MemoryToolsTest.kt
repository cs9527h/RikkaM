package me.rerere.rikkahub.data.ai.tools

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.estimateTokenCount
import me.rerere.rikkahub.data.repository.FakeMemoryDAO
import me.rerere.rikkahub.data.repository.MemoryRepository
import me.rerere.rikkahub.data.repository.MemoryWriteResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryToolsTest {
    private val repository = MemoryRepository(FakeMemoryDAO())
    private val tools = buildMemoryTools(repository, "assistant").associateBy { it.name }

    private suspend fun call(name: String, args: JsonObjectBuilder.() -> Unit): JsonObject {
        val output = tools.getValue(name).execute(buildJsonObject(args))
        return Json.parseToJsonElement((output.single() as UIMessagePart.Text).text).jsonObject
    }

    private fun JsonObject.string(key: String) = this[key]?.jsonPrimitive?.content

    @Test
    fun `a written file can be read back and edited with the returned version`() = runBlocking {
        val written = call(MemoryToolNames.WRITE) {
            put("path", "/topics/food.md")
            put("content", "- [stated] Likes noodles\n")
            put("if_version", "new")
        }
        val read = call(MemoryToolNames.READ) {
            put("path", buildJsonArray { add("/topics/food.md"); add("/topics/none.md") })
        }
        val file = read.getValue("files").jsonArray.single().jsonObject

        assertEquals(written.string("version"), file.string("version"))
        assertEquals("- [stated] Likes noodles\n", file.string("content"))
        assertEquals(listOf("/topics/none.md"), read.getValue("not_found").jsonArray.map { it.jsonPrimitive.content })

        val appended = call(MemoryToolNames.APPEND) {
            put("path", "/topics/food.md")
            put("content", "- [stated] Allergic to peanuts")
            put("if_version", file.string("version"))
        }
        assertNull(appended["error"])
        assertEquals(
            "- [stated] Likes noodles\n- [stated] Allergic to peanuts\n",
            repository.getFile("assistant", "/topics/food.md")?.content,
        )
    }

    @Test
    fun `memory_read accepts a single path string`() = runBlocking {
        repository.writeFile("assistant", "/profile.md", "- [stated] Name is Lin\n")

        val read = call(MemoryToolNames.READ) { put("path", "/profile.md") }

        assertEquals("/profile.md", read.getValue("files").jsonArray.single().jsonObject.string("path"))
    }

    @Test
    fun `chat memory_read budgets the final escaped json and continues without splitting surrogates`() = runBlocking {
        val path = "/topics/budget.md"
        val content = "中文引号\"\\emoji😀\n".repeat(120)
        repository.writeFile("assistant", path, content)
        val budget = 140
        val limited = buildMemoryTools(repository, "assistant", maxReadTokens = budget).associateBy { it.name }
        fun parse(output: List<UIMessagePart>): Pair<String, JsonObject> {
            val text = (output.single() as UIMessagePart.Text).text
            assertTrue("serialized response must fit budget", estimateTokenCount(text) <= budget)
            return text to Json.parseToJsonElement(text).jsonObject
        }

        val collected = StringBuilder()
        var offset = 0
        var rounds = 0
        var lastParsed: JsonObject? = null
        while (rounds++ < 100) {
            val args = buildJsonObject {
                put("path", buildJsonArray { add(path) })
                put("offset", offset)
            }
            val (_, parsed) = parse(limited.getValue(MemoryToolNames.READ).execute(args))
            lastParsed = parsed
            val entry = parsed.getValue("files").jsonArray.single().jsonObject
            val chunk = entry.string("content").orEmpty()
            assertFalse("must not return half of a surrogate pair at start", chunk.firstOrNull()?.isLowSurrogate() == true)
            assertFalse("must not end with a high surrogate", chunk.lastOrNull()?.isHighSurrogate() == true)
            collected.append(chunk)
            val next = entry.string("next_offset")?.toIntOrNull()
            if (next == null) break
            assertTrue("next_offset must advance beyond current offset", next > offset)
            offset = next
        }
        assertEquals(content, collected.toString())
        assertNull(lastParsed?.get("not_found"))
        assertEquals(null, lastParsed?.getValue("files")?.jsonArray?.single()?.jsonObject?.get("next_offset"))
    }

    @Test
    fun `chat memory_read counts long missing paths and metadata in the token budget`() = runBlocking {
        repository.writeFile("assistant", "/topics/a.md", "a".repeat(2000))
        repository.writeFile("assistant", "/topics/b.md", "中文".repeat(600))
        val longMissing = "/" + "missing-路径-\"quote\"".repeat(200) + ".md"
        val budget = 160
        val limited = buildMemoryTools(repository, "assistant", maxReadTokens = budget).associateBy { it.name }
        val output = limited.getValue(MemoryToolNames.READ).execute(buildJsonObject {
            put("path", buildJsonArray { add("/topics/a.md"); add(longMissing); add("/topics/b.md") })
        })
        val text = (output.single() as UIMessagePart.Text).text
        assertTrue("response tokens ${estimateTokenCount(text)} exceed $budget", estimateTokenCount(text) <= budget)
        val parsed = Json.parseToJsonElement(text).jsonObject
        assertEquals(listOf("/topics/a.md", "/topics/b.md"), parsed.getValue("files").jsonArray.map { it.jsonObject.string("path") })
        val notFound = parsed["not_found"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
        assertTrue(notFound.isEmpty() || notFound == listOf(longMissing))
        if (notFound.isEmpty()) {
            assertTrue(parsed["not_found_truncated"]?.jsonPrimitive?.content?.toIntOrNull() == 1)
        }
    }

    @Test
    fun `background memory_read keeps unbounded char behavior and offset inside surrogate pair is repaired`() = runBlocking {
        val path = "/topics/full.md"
        val content = "😀😀tail"
        repository.writeFile("assistant", path, content)
        val read = call(MemoryToolNames.READ) { put("path", path) }
        val entry = read.getValue("files").jsonArray.single().jsonObject
        assertEquals(content, entry.string("content"))
        assertNull(entry["next_offset"])

        assertEquals(0, safeMemoryReadOffset(content, 1))
        assertEquals(2, safeMemoryReadOffset(content, 3))
        val repaired = buildMemoryReadResponse(
            mapOf(path to repository.getFile("assistant", path)),
            requestedOffset = 1,
            maxReadChars = 4,
            maxReadTokens = 1_000,
        )
        val fixed = repaired.getValue("files").jsonArray.single().jsonObject
        assertEquals("😀😀", fixed.string("content"))
        assertEquals(4, fixed.string("next_offset")?.toIntOrNull())
    }

    @Test
    fun `a version conflict returns the latest content so the edit can be retried`() = runBlocking {
        repository.writeFile("assistant", "/topics/food.md", "- [stated] Likes noodles\n")
        val current = repository.getFile("assistant", "/topics/food.md")!!

        val conflict = call(MemoryToolNames.STR_REPLACE) {
            put("path", "/topics/food.md")
            put("old_str", "noodles")
            put("new_str", "rice")
            put("if_version", "stale")
        }

        assertNotNull(conflict["error"])
        assertEquals(current.version, conflict.string("current_version"))
        assertEquals(current.content, conflict.string("current_content"))

        val retried = call(MemoryToolNames.STR_REPLACE) {
            put("path", "/topics/food.md")
            put("old_str", "noodles")
            put("new_str", "rice")
            put("if_version", conflict.string("current_version"))
        }
        assertNull(retried["error"])
        assertEquals("- [stated] Likes rice\n", repository.getFile("assistant", "/topics/food.md")?.content)
    }

    @Test
    fun `archived content does not escape in conflicts or accept model mutations`() = runBlocking {
        val path = "/topics/archived.md"
        val original = "---\noutdated: true\n---\n\n- [stated] synthetic archived evidence\n"
        repository.writeFile("assistant", path, original)
        val archived = checkNotNull(repository.getFile("assistant", path))
        assertTrue(archived.isOutdated)

        val read = call(MemoryToolNames.READ) { put("path", path) }
        assertTrue(read.getValue("files").jsonArray.isEmpty())
        assertTrue(call(MemoryToolNames.LIST) {}.getValue("files").jsonArray.isEmpty())

        for (version in listOf(MemoryRepository.NEW_FILE_VERSION, "stale", archived.version)) {
            for (tool in MemoryToolNames.WRITES) {
                val result = call(tool) {
                    put("path", path)
                    put("if_version", version)
                    put("content", "synthetic replacement")
                    put("old_str", "outdated: true")
                    put("new_str", "outdated: false")
                }
                assertNotNull("$tool $version has to refuse an archived note", result["error"])
                assertNull(result["current_content"])
                assertNull(result["current_version"])
                assertFalse(result.toString().contains("synthetic archived evidence"))
                assertEquals(archived, repository.getFile("assistant", path))
            }
        }
    }

    @Test
    fun `explicit user re-confirmation makes the note available again`() = runBlocking {
        val path = "/topics/archived.md"
        repository.writeFile("assistant", path, "---\noutdated: true\n---\n\n- [stated] synthetic subject\n")
        val archived = checkNotNull(repository.getFile("assistant", path))

        assertTrue(
            repository.writeFile("assistant", path, archived.contentWithOutdated(false), archived.version)
                is MemoryWriteResult.Success
        )
        val read = call(MemoryToolNames.READ) { put("path", path) }
        val restored = read.getValue("files").jsonArray.single().jsonObject
        assertTrue(restored.string("content")!!.contains("synthetic subject"))
        val append = call(MemoryToolNames.APPEND) {
            put("path", path)
            put("if_version", restored.string("version")!!)
            put("content", "- [stated] synthetic second line")
        }
        assertNull(append["error"])
        assertFalse(checkNotNull(repository.getFile("assistant", path)).isOutdated)
    }

    @Test
    fun `editing a missing file points to creating it`() = runBlocking {
        val result = call(MemoryToolNames.APPEND) {
            put("path", "/topics/none.md")
            put("content", "- line")
            put("if_version", "abc")
        }

        assertTrue(result.string("error")!!.contains("does not exist"))
        assertNull(result["current_content"])
    }

    @Test
    fun `card and ID numbers are refused and nothing is written`() = runBlocking {
        val card = call(MemoryToolNames.WRITE) {
            put("path", "/topics/finance.md")
            put("content", "- [stated] Card number is 4111 1111 1111 1111\n")
            put("if_version", "new")
        }
        val id = call(MemoryToolNames.WRITE) {
            put("path", "/profile.md")
            put("content", "- [stated] 身份证号11010519491231002X\n")
            put("if_version", "new")
        }

        assertTrue(card.string("error")!!.contains("bank card number"))
        assertTrue(id.string("error")!!.contains("ID number"))
        assertTrue(repository.getFiles("assistant").isEmpty())
    }

    @Test
    fun `ordinary numbers are not mistaken for card or ID numbers`() {
        assertNull(findForbiddenMemoryContent("Phone is +86 138 0013 8000, order 2026100812345678"))
        assertNull(findForbiddenMemoryContent("Born 1990-05-17, moved in 2021"))
        assertNotNull(findForbiddenMemoryContent("SSN 123-45-6789"))
    }

    @Test
    fun `memory_delete removes the file and memory_list reflects it`() = runBlocking {
        repository.writeFile("assistant", "/people/mom.md", "content")
        repository.writeFile("assistant", "/topics/food.md", "content")
        val version = repository.getFile("assistant", "/people/mom.md")!!.version

        val people = call(MemoryToolNames.LIST) { put("path_prefix", "/people/") }
        assertEquals(listOf("/people/mom.md"), people.getValue("files").jsonArray.map { it.jsonObject.string("path") })

        val deleted = call(MemoryToolNames.DELETE) {
            put("path", "/people/mom.md")
            put("if_version", version)
        }
        assertEquals("true", deleted.string("deleted"))
        assertFalse(call(MemoryToolNames.LIST) {}.toString().contains("/people/mom.md"))
    }
    @Test
    fun `appending an existing entry reports duplicate and leaves the file unchanged`() = runBlocking {
        repository.writeFile("assistant", "/topics/food.md", "- [stated] Likes noodles\n")
        val before = checkNotNull(repository.getFile("assistant", "/topics/food.md"))

        val duplicate = call(MemoryToolNames.APPEND) {
            put("path", "/topics/food.md")
            put("content", "- [stated] likes noodles！")
            put("if_version", before.version)
        }

        assertEquals("duplicate", duplicate.string("status"))
        assertNull(duplicate["error"])
        assertEquals(before.version, duplicate.string("current_version"))
        assertEquals(1, duplicate.getValue("duplicates").jsonArray.size)
        val after = checkNotNull(repository.getFile("assistant", "/topics/food.md"))
        assertEquals(before.version, after.version)
        assertEquals("- [stated] Likes noodles\n", after.content)
    }

    @Test
    fun `appending a new entry still writes when nothing matches`() = runBlocking {
        repository.writeFile("assistant", "/topics/food.md", "- [stated] Likes noodles\n")
        val before = checkNotNull(repository.getFile("assistant", "/topics/food.md"))

        val appended = call(MemoryToolNames.APPEND) {
            put("path", "/topics/food.md")
            put("content", "- [stated] Allergic to peanuts")
            put("if_version", before.version)
        }

        assertNull(appended["status"])
        assertNull(appended["error"])
        assertEquals(
            "- [stated] Likes noodles\n- [stated] Allergic to peanuts\n",
            checkNotNull(repository.getFile("assistant", "/topics/food.md")).content,
        )
    }

}
