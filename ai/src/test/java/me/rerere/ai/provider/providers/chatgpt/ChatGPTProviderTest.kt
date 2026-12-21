package me.rerere.ai.provider.providers.chatgpt

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.provider.Modality
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelAbility
import me.rerere.ai.provider.OAuthCredential
import me.rerere.ai.provider.ProviderQuota
import me.rerere.ai.provider.assertQuotaValueEquals
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.provider.UsageWindow
import me.rerere.ai.provider.providers.openai.ResponseAPI
import me.rerere.ai.provider.providers.openai.ResponsesRequestValidator
import me.rerere.ai.provider.supportsBuiltInSearch
import me.rerere.ai.ui.OpenAIReasoningMetadata
import me.rerere.ai.ui.ReasoningType
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.toMetadata
import me.rerere.ai.util.json
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Instant

class ChatGPTProviderTest {
    private val api = ResponseAPI(OkHttpClient())

    private fun codexBody(
        messages: List<UIMessage>,
        params: TextGenerationParams,
        sessionId: String? = "session-1",
    ) = api.buildRequestBody(CODEX_CAPABILITIES, messages, params.copy(sessionId = sessionId), stream = true)

    @Test
    fun `system prompt becomes leading developer message instead of instructions`() {
        val body = codexBody(
            messages = listOf(UIMessage.system("Be brief."), UIMessage.user("hello")),
            params = TextGenerationParams(model = Model(modelId = "gpt-5.5")),
        )

        assertFalse("instructions" in body)
        val input = body["input"]!!.jsonArray
        val developer = input[0].jsonObject
        assertEquals("developer", developer["role"]!!.jsonPrimitive.content)
        assertEquals("Be brief.", developer["content"]!!.jsonPrimitive.content)
        assertEquals("user", input[1].jsonObject["role"]!!.jsonPrimitive.content)
    }

    @Test
    fun `no developer message without system prompt`() {
        val body = codexBody(
            messages = listOf(UIMessage.user("hello")),
            params = TextGenerationParams(model = Model(modelId = "gpt-5.5")),
        )

        val input = body["input"]!!.jsonArray
        assertEquals(1, input.size)
        assertEquals("user", input[0].jsonObject["role"]!!.jsonPrimitive.content)
    }

    @Test
    fun `streams without storage and drops unsupported parameters`() {
        val body = codexBody(
            messages = listOf(UIMessage.user("hello")),
            // 非推理模型名，ResponseAPI 会带上 temperature/top_p
            params = TextGenerationParams(
                model = Model(modelId = "custom-model"),
                temperature = 0.7f,
                topP = 0.9f,
                maxTokens = 1024,
            ),
        )

        assertEquals(true, body["stream"]!!.jsonPrimitive.content.toBoolean())
        assertEquals(false, body["store"]!!.jsonPrimitive.content.toBoolean())
        assertFalse("max_output_tokens" in body)
        assertFalse("temperature" in body)
        assertFalse("top_p" in body)
        // 路由字段保持在最前面
        assertEquals(listOf("model", "stream", "store"), body.keys.take(3))
    }

    @Test
    fun `always includes encrypted reasoning and prompt cache key`() {
        val body = codexBody(
            messages = listOf(UIMessage.user("hello")),
            params = TextGenerationParams(model = Model(modelId = "gpt-5.5")),
            sessionId = "conversation-42",
        )

        assertEquals(
            listOf("reasoning.encrypted_content"),
            body["include"]!!.jsonArray.map { it.jsonPrimitive.content },
        )
        assertEquals("conversation-42", body["prompt_cache_key"]!!.jsonPrimitive.content)
    }

    @Test
    fun `keeps include from reasoning models and omits missing cache key`() {
        val body = codexBody(
            messages = listOf(UIMessage.user("hello")),
            params = TextGenerationParams(
                model = Model(modelId = "gpt-5.5", abilities = listOf(ModelAbility.REASONING)),
            ),
            sessionId = null,
        )

        assertEquals(1, body["include"]!!.jsonArray.size)
        assertTrue("reasoning" in body)
        assertNull(body["prompt_cache_key"])
    }

    @Test
    fun `captured chatgpt oauth request rewrites legacy reasoning without content array`() = runBlocking {
        var capturedBody: String? = null
        val sse = """
            event: response.output_text.delta
            data: {"type":"response.output_text.delta","item_id":"msg_1","content_index":0,"delta":"OK"}

            event: response.completed
            data: {"type":"response.completed","response":{"id":"resp_1","status":"completed","model":"gpt-6.2","output":[{"type":"message","id":"msg_1","role":"assistant","content":[{"type":"output_text","text":"OK"}]}],"usage":{"input_tokens":10,"output_tokens":8,"total_tokens":18}}}

        """.trimIndent()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            assertEquals("chatgpt.com", request.url.host)
            assertEquals("/backend-api/codex/responses", request.url.encodedPath)
            val buffer = Buffer()
            request.body?.writeTo(buffer)
            capturedBody = buffer.readUtf8()
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK")
                .header("Content-Type", "text/event-stream")
                .body(sse.toResponseBody("text/event-stream".toMediaType()))
                .build()
        }.build()
        val provider = ChatGPTProvider(client) { _, _ -> OAuthCredential(accessToken = "synthetic-test-token") }
        val history = listOf(
            UIMessage.system("Be helpful"),
            UIMessage.user("第一轮"),
            UIMessage(
                role = me.rerere.ai.core.MessageRole.ASSISTANT,
                parts = listOf(
                    UIMessagePart.Reasoning(
                        reasoning = "来自其他模型的旧推理",
                        metadata = OpenAIReasoningMetadata(
                            reasoningId = "foreign_rs_1",
                            encryptedContent = "foreign-encrypted",
                            trustedForReplay = false,
                        ).toMetadata(),
                        reasoningType = ReasoningType.REASONING_TEXT,
                    ),
                    UIMessagePart.Text("第一轮回答"),
                ),
            ),
            UIMessage(
                role = me.rerere.ai.core.MessageRole.USER,
                parts = listOf(
                    UIMessagePart.Text("第二轮带图"),
                    UIMessagePart.Image(url = "data:image/png;base64,AAAA"),
                ),
            ),
        )

        val chunks = provider.streamText(
            providerSetting = ProviderSetting.ChatGPT(),
            messages = history,
            params = TextGenerationParams(
                model = Model(modelId = "gpt-6.2", abilities = listOf(ModelAbility.TOOL, ModelAbility.REASONING)),
                privateRequest = true,
            ),
        ).toList()

        val bodyText = capturedBody
        assertNotNull("request body should be captured", bodyText)
        val requestJson = json.parseToJsonElement(bodyText!!).jsonObject
        assertTrue(ResponsesRequestValidator.validate(requestJson).toString(), ResponsesRequestValidator.validate(requestJson).isEmpty())
        val input = requestJson["input"]!!.jsonArray
        val reasoningItems = input.map { it.jsonObject }.filter { it["type"]?.jsonPrimitive?.content == "reasoning" }
        assertEquals(1, reasoningItems.size)
        val reasoning = reasoningItems.single()
        assertFalse("legacy reasoning must not send content array", reasoning.containsKey("content"))
        assertFalse("foreign encrypted content must not be sent to official codex", reasoning.containsKey("encrypted_content"))
        assertFalse("foreign reasoning id must not be sent to official codex", reasoning.containsKey("id"))
        assertEquals(
            "来自其他模型的旧推理",
            reasoning["summary"]!!.jsonArray.single().jsonObject["text"]!!.jsonPrimitive.content,
        )
        assertTrue(chunks.any { it is me.rerere.ai.ui.StreamChunk.TextDelta && it.text.contains("OK") })
    }

    @Test
    fun `parses visible codex models`() {
        val models = parseCodexModels(
            """
            {
              "models": [
                {
                  "slug": "gpt-5.5",
                  "display_name": "GPT-5.5",
                  "visibility": "list",
                  "supported_reasoning_levels": [{"effort": "low", "description": "fast"}],
                  "input_modalities": ["text", "image"],
                  "context_window": 272000
                },
                {
                  "slug": "gpt-5.5-mini",
                  "display_name": "GPT-5.5 mini",
                  "visibility": "list",
                  "supported_reasoning_levels": [],
                  "input_modalities": ["text"]
                },
                {
                  "slug": "internal-model",
                  "display_name": "Internal",
                  "visibility": "hide",
                  "supported_reasoning_levels": []
                }
              ]
            }
            """.trimIndent()
        )

        assertEquals(listOf("gpt-5.5", "gpt-5.5-mini"), models.map { it.modelId })
        val full = models[0]
        assertEquals("GPT-5.5", full.displayName)
        assertEquals(listOf(Modality.TEXT, Modality.IMAGE), full.inputModalities)
        assertEquals(listOf(ModelAbility.TOOL, ModelAbility.REASONING), full.abilities)
        assertEquals(272000, full.contextLength)
        val mini = models[1]
        assertEquals(listOf(Modality.TEXT), mini.inputModalities)
        assertEquals(listOf(ModelAbility.TOOL), mini.abilities)
    }

    @Test
    fun `falls back to all models when none are listed`() {
        val models = parseCodexModels(
            """{"models": [{"slug": "a", "display_name": "A", "visibility": "hide"}]}"""
        )

        assertEquals(listOf("a"), models.map { it.modelId })
        // 没给 input_modalities 时按 Codex 的默认值：文本 + 图片
        assertEquals(listOf(Modality.TEXT, Modality.IMAGE), models.single().inputModalities)
    }

    @Test
    fun `chatgpt provider round trips through provider list serialization`() {
        val provider = ProviderSetting.ChatGPT(
            credential = OAuthCredential(accessToken = "access", refreshToken = "refresh", accountId = "acc"),
        )

        val encoded = json.encodeToString<List<ProviderSetting>>(listOf(provider))
        assertTrue(encoded.contains("\"type\":\"chatgpt\""))
        val decoded = json.decodeFromString<List<ProviderSetting>>(encoded).single()

        assertTrue(decoded is ProviderSetting.ChatGPT)
        assertEquals(provider.credential, (decoded as ProviderSetting.ChatGPT).credential)
    }

    @Test
    fun `credential is masked in toString`() {
        val credential = OAuthCredential(accessToken = "access-token-secret", refreshToken = "refresh-token-secret")

        assertFalse(credential.toString().contains("access-token-secret"))
        assertFalse(credential.toString().contains("refresh-token-secret"))
    }

    @Test
    fun `built in search support by provider type`() {
        assertTrue(ProviderSetting.ChatGPT().supportsBuiltInSearch)
        assertTrue(ProviderSetting.Google().supportsBuiltInSearch)
        assertTrue(ProviderSetting.Claude().supportsBuiltInSearch)
        assertTrue(ProviderSetting.OpenAI(useResponseApi = true).supportsBuiltInSearch)
        assertFalse(ProviderSetting.OpenAI(useResponseApi = false).supportsBuiltInSearch)
    }

    @Test
    fun `usage response maps both rate limit windows`() {
        val usage = parseCodexUsage(
            """{"plan_type":"plus","rate_limit":{"allowed":true,"limit_reached":false,
                "primary_window":{"used_percent":42,"limit_window_seconds":18000,"reset_after_seconds":600,"reset_at":1760000000},
                "secondary_window":{"used_percent":7,"limit_window_seconds":604800,"reset_after_seconds":9000,"reset_at":1760500000}},
                "credits":{"has_credits":false,"unlimited":false,"balance":null}}"""
        )

        assertQuotaValueEquals(
            ProviderQuota.UsageLimits(
                windows = listOf(
                    UsageWindow(
                        usedPercent = 42.0,
                        windowMinutes = 300,
                        resetsAt = Instant.fromEpochSeconds(1760000000)
                    ),
                    UsageWindow(
                        usedPercent = 7.0,
                        windowMinutes = 10080,
                        resetsAt = Instant.fromEpochSeconds(1760500000)
                    ),
                ),
                limitReached = false,
            ),
            usage,
        )
    }

    @Test
    fun `usage response without rate limit has no windows`() {
        val usage = parseCodexUsage("""{"plan_type":"free","rate_limit":null}""")

        assertTrue(usage.windows.isEmpty())
        assertFalse(usage.limitReached)
    }

    @Test
    fun `usage response reports reached limit and skips unknown window fields`() {
        val usage = parseCodexUsage(
            """{"rate_limit":{"allowed":false,"limit_reached":true,
                "primary_window":{"used_percent":100,"limit_window_seconds":0,"reset_at":0},"secondary_window":null}}"""
        )

        assertTrue(usage.limitReached)
        assertEquals(listOf(UsageWindow(usedPercent = 100.0, windowMinutes = null, resetsAt = null)), usage.windows)
    }

    @Test
    fun `quota request keeps a real zero window and skips invalid percentages`() = runTest {
        val usage = quotaProvider(
            """{"rate_limit":{"primary_window":{"used_percent":0},"secondary_window":{"used_percent":"NaN"}}}""",
        ).getQuota(ProviderSetting.ChatGPT()) as ProviderQuota.UsageLimits

        assertEquals(listOf(UsageWindow(usedPercent = 0.0, windowMinutes = null, resetsAt = null)), usage.windows)
        assertFalse(usage.limitReached)
    }

    @Test
    fun `quota request rejects failed HTTP and invalid successful responses`() = runTest {
        val replies = listOf(
            403 to """{"error":"unavailable"}""",
            200 to """{"error":"unavailable"}""",
            200 to """{"rate_limit":{"primary_window":{"used_percent":-1}}}""",
            200 to """{"rate_limit":{"primary_window":{"used_percent":"Infinity"}}}""",
        )
        for ((code, body) in replies) {
            val result = runCatching { quotaProvider(body, code).getQuota(ProviderSetting.ChatGPT()) }
            assertTrue("Unexpected quota for HTTP $code: $body", result.isFailure)
        }
    }

    @Test
    fun `model list sends current client version so new models stay visible`() = runTest {
        var requestedVersion: String? = null
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            assertEquals("chatgpt.com", request.url.host)
            assertEquals("/backend-api/codex/models", request.url.encodedPath)
            requestedVersion = request.url.queryParameter("client_version")
            val body = """{"models":[{"slug":"gpt-5.5","display_name":"GPT-5.5","visibility":"list"}]}"""
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(200).message("").body(body.toResponseBody()).build()
        }.build()
        val provider = ChatGPTProvider(client) { _, _ -> OAuthCredential(accessToken = "synthetic-test-token") }

        val models = provider.listModels(ProviderSetting.ChatGPT())

        assertEquals("0.177.4", requestedVersion)
        assertEquals(listOf("gpt-5.5"), models.map { it.modelId })
    }

    private fun quotaProvider(body: String, code: Int = 200): ChatGPTProvider {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            assertEquals("chatgpt.com", request.url.host)
            assertEquals("/backend-api/wham/usage", request.url.encodedPath)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(code).message("").body(body.toResponseBody()).build()
        }.build()
        return ChatGPTProvider(client) { _, _ -> OAuthCredential(accessToken = "synthetic-test-token") }
    }
}
