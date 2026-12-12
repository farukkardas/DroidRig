package com.droidrig.core.llm

import com.droidrig.core.model.LlmMessage
import com.droidrig.core.model.LlmRequest
import com.droidrig.core.model.LlmRole
import com.droidrig.core.model.LlmStreamEvent
import com.droidrig.core.model.ModelProfile
import com.droidrig.core.model.ProviderType
import com.droidrig.core.model.ThinkingLevel
import com.droidrig.core.model.ToolDefinition
import com.sun.net.httpserver.HttpServer
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import java.net.InetSocketAddress
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderCompatibilityTest {
    private fun request(type: ProviderType, base: String = type.defaultBaseUrl) = LlmRequest(
        profile = ModelProfile("test", type.displayName, type, type.defaultModelId, base),
        apiKey = "fixture",
        systemPrompt = "",
        messages = listOf(LlmMessage(LlmRole.USER, "Hello")),
        tools = listOf(ToolDefinition("example", "Example", JsonObject(emptyMap()))),
    )

    private fun dictation(type: ProviderType, model: String): LlmRequest {
        val base = request(type)
        return base.copy(
            profile = base.profile.copy(modelId = model),
            thinkingLevel = ThinkingLevel.LOW,
            tools = emptyList(),
            isDictation = true,
        )
    }

    @Test
    fun `Luna and Haiku use low effort without priority processing`() {
        HttpClient(OkHttp).use { client ->
            val openAi = OpenAiCompatibleProvider(client)
            val luna = openAi.buildResponsesRequestBody(dictation(ProviderType.OPENAI, "gpt-6-luna"))
            val reasoning = luna.getValue("reasoning").jsonObject
            assertEquals("low", reasoning.getValue("effort").jsonPrimitive.content)
            assertFalse("summary" in reasoning)
            assertFalse("service_tier" in luna)
            val claude = AnthropicProvider(client)
            val haiku = claude.buildRequestBody(dictation(ProviderType.CLAUDE, "claude-haiku-5-5"))
            assertEquals("low", haiku.getValue("output_config").jsonObject.getValue("effort").jsonPrimitive.content)
            assertFalse("speed" in haiku)
            assertFalse("service_tier" in haiku)
            val legacy = claude.buildRequestBody(dictation(ProviderType.CLAUDE, "claude-haiku-4-5"))
            assertEquals("disabled", legacy.getValue("thinking").jsonObject.getValue("type").jsonPrimitive.content)
            val chat = openAi.buildResponsesRequestBody(request(ProviderType.OPENAI))
            assertEquals("medium", chat.getValue("reasoning").jsonObject.getValue("effort").jsonPrimitive.content)
        }
    }

    @Test
    fun `Gemini dictation only requests minimal on models supporting it`() {
        HttpClient(OkHttp).use { client ->
            val provider = GeminiProvider(client)
            fun config(model: String): JsonObject = provider.buildRequestBody(dictation(ProviderType.GEMINI, model))
                .getValue("generationConfig").jsonObject.getValue("thinkingConfig").jsonObject
            assertEquals("LOW", config("gemini-4-hydrogen-low").getValue("thinkingLevel").jsonPrimitive.content)
            assertEquals("LOW", config("gemini-3.8-flash").getValue("thinkingLevel").jsonPrimitive.content)
            assertEquals("MINIMAL", config("gemini-3.5-flash-lite").getValue("thinkingLevel").jsonPrimitive.content)
            assertEquals("0", config("gemini-2.5-flash-lite").getValue("thinkingBudget").jsonPrimitive.content)
            assertFalse("includeThoughts" in config("gemini-4-hydrogen-low"))
        }
    }

    @Test
    fun `API providers have one adapter and managed agents never expose a fallback API catalog`() {
        HttpClient(OkHttp).use { client ->
            val adapters = listOf(OpenAiCompatibleProvider(client), AnthropicProvider(client), GeminiProvider(client))
            for (type in ProviderType.entries) {
                if (type.capabilities.managedAgent) {
                    assertEquals(type.name, 0, adapters.count { type in it.supportedTypes })
                    assertTrue(type.defaultModelId.isEmpty() && type.defaultBaseUrl.isEmpty())
                    assertTrue(bundledModels(type).isEmpty())
                    assertFalse(type.capabilities.supportsTools)
                    continue
                }
                assertEquals(type.name, 1, adapters.count { type in it.supportedTypes })
                val models = bundledModels(type)
                assertTrue(type.name, models.any { it.id == type.defaultModelId })
                assertTrue(models.all { it.providerType == type })
                assertEquals(models.size, models.distinctBy { it.id }.size)
            }
        }
    }

    @Test
    fun `catalog keeps older tool models and excludes incompatible endpoints`() {
        val entries = (1..50).joinToString(",") { """"model-$it":{"tool_call":true}""" }
        val root = Json.parseToJsonElement(
            """{"opencode":{"models":{
                $entries,
                "messages":{"tool_call":true,"provider":{"npm":"@ai-sdk/anthropic"}},
                "audio":{"tool_call":true,"modalities":{"output":["audio"]}},
                "broken":null,
                "missing":{}
            }}}"""
        ).jsonObject
        HttpClient(OkHttp).use { client ->
            val models = ModelsDevCatalogService(client).parseProviderModels(root, ProviderType.OPENCODE)
            assertEquals(50, models.size)
            assertTrue(models.any { it.id == "model-1" })
        }
    }

    @Test
    fun `DeepSeek replays reasoning on a tool turn without persisting it`() {
        HttpClient(OkHttp).use { client ->
            val provider = OpenAiCompatibleProvider(client)
            val assistant = LlmMessage(LlmRole.ASSISTANT, reasoningContent = "turn data")
            val request = request(ProviderType.DEEPSEEK).copy(messages = listOf(assistant))
            val body = provider.buildRequestBody(request)
            assertEquals("turn data", body["messages"]!!.jsonArray.single().jsonObject["reasoning_content"]!!.jsonPrimitive.content)
            assertFalse(Json.encodeToString(LlmMessage.serializer(), assistant).contains("turn data"))
            val off = provider.buildRequestBody(request.copy(thinkingLevel = ThinkingLevel.OFF))
            assertEquals("disabled", off["thinking"]!!.jsonObject["type"]!!.jsonPrimitive.content)
            assertFalse("reasoning_effort" in off)
            val other = provider.buildRequestBody(request(ProviderType.GROQ).copy(messages = listOf(assistant)))
            assertFalse(other.toString().contains("turn data"))
        }
    }

    @Test
    fun `streaming adapters use the correct API paths and return text`() = runTest {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            exchange.use {
                it.requestBody.readBytes()
                val data = when (it.requestURI.path) {
                    "/chat/completions" -> """{"choices":[{"delta":{"content":"chat"}}]}"""
                    "/v1/responses" -> """{"type":"response.output_text.delta","delta":"responses"}"""
                    "/anthropic/v1/messages" -> """{"type":"content_block_delta","delta":{"type":"text_delta","text":"messages"}}"""
                    else -> "{}"
                }
                val end = if (it.requestURI.path == "/v1/responses") {
                    "data: {\"type\":\"response.completed\"}\n\n"
                } else ""
                val bytes = "data: $data\n\n$end".toByteArray()
                it.responseHeaders.add("Content-Type", "text/event-stream")
                it.sendResponseHeaders(200, bytes.size.toLong())
                it.responseBody.write(bytes)
            }
        }
        server.start()
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            HttpClient(OkHttp).use { client ->
                val registry = ProviderRegistry(listOf(OpenAiCompatibleProvider(client), AnthropicProvider(client)))
                for ((type, path, expected) in listOf(
                    Triple(ProviderType.DEEPSEEK, "", "chat"),
                    Triple(ProviderType.OPENAI, "/v1", "responses"),
                    Triple(ProviderType.MINIMAX, "/anthropic/v1", "messages"),
                )) {
                    val events = registry.resolve(type).stream(request(type, base + path)).toList()
                    assertEquals(type.name, LlmStreamEvent.TextDelta(expected), events.first())
                    assertTrue(events.last() is LlmStreamEvent.Completed)
                }
            }
        } finally {
            server.stop(0)
        }
    }
}
