package me.rerere.rikkahub.data.ai.tools

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.utils.JsonInstantPretty
import me.rerere.search.SearchService
import me.rerere.search.SearchServiceOptions
import kotlin.time.Clock
import kotlin.uuid.Uuid

fun createSearchTools(settings: Settings): Set<Tool> {
    return buildSet {
        add(
            Tool(
                name = "search_web",
                description = """
                    Search the web for up-to-date or specific information.
                    Use this when the user asks for the latest news, current facts, or needs verification.
                    Do not treat result order as proof of freshness. Prefer primary sources and inspect
                    each result's title, URL, publication date, and content before making a current claim.
                    Use the optional publication-date and domain filters only when they match the question.
                    If a date or primary source is missing, or sources conflict, run another focused search
                    or use scrape_web to verify the most relevant source before answering.
                    Generate focused keywords and run multiple searches if needed.

                    Response format:
                    - retrievedAt is the local retrieval time, never a publication date
                    - items[].id (short id), index, title, url, publishedDate (if supplied), highlights (if supplied), text
                    - images[]: image urls related to the query (may be empty)

                    Citations:
                    - After using results, add `[citation,domain](id)` after the sentence.
                    - Multiple citations are allowed.
                    - If no results are cited, omit citations.

                    Images:
                    - When images help the user understand the answer, embed relevant ones using Markdown: `![](url)`.
                    - Embed 2 to 4 images, and only use urls from `images[]` (never fabricate or alter urls).
                    - Usually place the images at the very beginning of your reply; skip them entirely if none are relevant.

                    Example:
                    The capital of France is Paris. [citation,example.com](abc123)
                    The population is about 2.1 million. [citation,example.com](abc123) [citation,example2.com](def456)
                """.trimIndent(),
                parameters = {
                    val options = settings.searchServices.getOrElse(
                        index = settings.searchServiceSelected,
                        defaultValue = { SearchServiceOptions.DEFAULT }
                    )
                    val service = SearchService.getService(options)
                    service.parameters(options)
                },
                execute = {
                    val options = settings.searchServices.getOrElse(
                        index = settings.searchServiceSelected,
                        defaultValue = { SearchServiceOptions.DEFAULT }
                    )
                    val service = SearchService.getService(options)
                    val result = service.search(
                        params = it.jsonObject,
                        commonOptions = settings.searchCommonOptions,
                        serviceOptions = options,
                    ).getOrThrow().copy(retrievedAt = Clock.System.now().toString())
                    val results =
                        JsonInstantPretty.encodeToJsonElement(result).jsonObject.let { json ->
                            val map = json.toMutableMap()
                            // This is our typed SearchResult serializer, not a raw provider response.
                            // Keep schema/programming errors visible instead of reporting empty success.
                            map["items"] = JsonArray(json.getValue("items").jsonArray.mapIndexed { index, item ->
                                JsonObject(item.jsonObject.toMutableMap().apply {
                                    put("id", JsonPrimitive(Uuid.random().toString().take(6)))
                                    put("index", JsonPrimitive(index + 1))
                                })
                            })
                            JsonObject(map)
                        }
                    listOf(UIMessagePart.Text(results.toString()))
                }
            )
        )

        add(
            Tool(
                name = "search_images",
                description = """
                    Search the web specifically for images that can serve as visual references.
                    Use when the user asks for pictures/examples or when a real object, place, product or diagram
                    needs an authentic visual reference. Do not use this for charts, circuit schematics or math plots —
                    draw those deterministically with rm4-ui components instead.
                    Returns images[] with {id, index, url}; embed relevant results in the reply with ![caption](url),
                    and never fabricate or rewrite image URLs.
                """.trimIndent(),
                parameters = {
                    val options = settings.searchServices.getOrElse(
                        index = settings.searchServiceSelected,
                        defaultValue = { SearchServiceOptions.DEFAULT }
                    )
                    val service = SearchService.getService(options)
                    service.parameters(options)
                },
                execute = { args ->
                    val options = settings.searchServices.getOrElse(
                        index = settings.searchServiceSelected,
                        defaultValue = { SearchServiceOptions.DEFAULT }
                    )
                    val service = SearchService.getService(options)
                    val result = service.search(
                        params = args.jsonObject,
                        commonOptions = settings.searchCommonOptions,
                        serviceOptions = options,
                    ).getOrThrow().copy(retrievedAt = Clock.System.now().toString())
                    val images = buildJsonArray {
                        result.images.forEachIndexed { index, url ->
                            add(buildJsonObject {
                                put("id", "img${index + 1}")
                                put("index", index + 1)
                                put("url", url)
                            })
                        }
                    }
                    val payload = buildJsonObject {
                        put("query", args.jsonObject["query"]?.jsonPrimitive?.contentOrNull ?: "")
                        put("retrievedAt", result.retrievedAt ?: "")
                        put("images", images)
                        if (result.images.isEmpty()) put("note", "No images returned; answer without fabricating visuals.")
                    }
                    listOf(UIMessagePart.Text(payload.toString()))
                }
            )
        )

        val options = settings.searchServices.getOrElse(
            index = settings.searchServiceSelected,
            defaultValue = { SearchServiceOptions.DEFAULT }
        )
        val service = SearchService.getService(options)
        if (service.scrapingParameters(options) != null) {
            add(Tool(
                name = "scrape_web",
                description = """
                        Scrape a URL for detailed page content.
                        Use this when the user requests content from a specific page, when search snippets are insufficient,
                        or when a current claim needs verification against a specific source.
                        Avoid using it for common questions unless the user asks.
                """.trimIndent(),
                parameters = {
                    val options = settings.searchServices.getOrElse(
                        index = settings.searchServiceSelected,
                        defaultValue = { SearchServiceOptions.DEFAULT }
                    )
                    val service = SearchService.getService(options)
                    service.scrapingParameters(options)
                },
                execute = {
                    val options = settings.searchServices.getOrElse(
                        index = settings.searchServiceSelected,
                        defaultValue = { SearchServiceOptions.DEFAULT }
                    )
                    val service = SearchService.getService(options)
                    val result = service.scrape(
                        params = it.jsonObject,
                        commonOptions = settings.searchCommonOptions,
                        serviceOptions = options,
                    ).getOrThrow().copy(retrievedAt = Clock.System.now().toString())
                    val payload = JsonInstantPretty.encodeToJsonElement(result).jsonObject
                    listOf(UIMessagePart.Text(payload.toString()))
                }
            ))
        }
    }
}
