package com.droidrig.core.llm

import com.droidrig.core.model.AuthMode
import com.droidrig.core.model.LlmError
import com.droidrig.core.model.LlmProvider
import com.droidrig.core.model.LlmRequest
import com.droidrig.core.model.LlmRole
import com.droidrig.core.model.LlmStreamEvent
import com.droidrig.core.model.ProviderType
import com.droidrig.core.model.ThinkingLevel
import com.droidrig.core.model.ToolCallRequest
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

class AnthropicProvider(
    private val httpClient: HttpClient,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : LlmProvider {

    override val supportedTypes: Set<ProviderType> = setOf(
        ProviderType.CLAUDE,
        ProviderType.MINIMAX,
        ProviderType.CUSTOM_ANTHROPIC,
    )

    override fun stream(request: LlmRequest): Flow<LlmStreamEvent> = flow {
        val endpoint = messagesEndpoint(request.profile.baseUrl)
        val payload = buildRequestBody(request)

        val oauth = request.oauthToken
        val useOAuth = request.profile.authMode == AuthMode.OAUTH_SUBSCRIPTION && oauth != null

        try {
            httpClient.preparePost(endpoint) {
                contentType(ContentType.Application.Json)
                header(HttpHeaders.Accept, "text/event-stream")
                header("anthropic-version", "2023-06-01")
                if (useOAuth) {
                    header(HttpHeaders.Authorization, "Bearer ${oauth!!.accessToken}")
                    header("anthropic-beta", "oauth-2025-04-20")
                } else if (request.apiKey.isNotBlank()) {
                    header("x-api-key", request.apiKey)
                }
                request.profile.customHeaders.forEach { (k, v) -> header(k, v) }
                setBody(payload.toString())
            }.execute { response ->
                if (!response.status.isSuccess()) {
                    val errorBody = response.bodyAsText().take(600)
                    emit(LlmStreamEvent.Failed(mapHttpError(response.status.value, errorBody)))
                    return@execute
                }

                val activeToolBlocks = mutableMapOf<Int, MutableToolUse>()
                var stopReason: String? = null

                response.bodyAsChannel().readSseFrames().collect { frame ->
                    val root = parseJsonObjectOrNull(frame.data) ?: return@collect
                    val eventType = frame.event ?: root["type"]?.jsonPrimitive?.contentOrNull

                    when (eventType) {
                        "content_block_start" -> {
                            val index = root["index"]?.jsonPrimitive?.intOrNull ?: 0
                            val block = root["content_block"]?.jsonObject ?: return@collect
                            if (block["type"]?.jsonPrimitive?.contentOrNull == "tool_use") {
                                activeToolBlocks[index] = MutableToolUse(
                                    id = block["id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                                    name = block["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                                )
                            }
                        }
                        "content_block_delta" -> {
                            val index = root["index"]?.jsonPrimitive?.intOrNull ?: 0
                            val delta = root["delta"]?.jsonObject ?: return@collect
                            when (delta["type"]?.jsonPrimitive?.contentOrNull) {
                                "thinking_delta" -> {
                                    delta["thinking"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() }?.let {
                                        emit(LlmStreamEvent.ThinkingDelta(it))
                                    }
                                }
                                "text_delta" -> {
                                    delta["text"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() }?.let {
                                        emit(LlmStreamEvent.TextDelta(it))
                                    }
                                }
                                "input_json_delta" -> {
                                    val partial = delta["partial_json"]?.jsonPrimitive?.contentOrNull.orEmpty()
                                    activeToolBlocks[index]?.inputJson?.append(partial)
                                }
                            }
                        }
                        "content_block_stop" -> {
                            val index = root["index"]?.jsonPrimitive?.intOrNull ?: 0
                            val completed = activeToolBlocks.remove(index)
                            if (completed != null && completed.name.isNotBlank()) {
                                emit(
                                    LlmStreamEvent.ToolCallCompleted(
                                        ToolCallRequest(
                                            id = completed.id.ifBlank { "toolu_$index" },
                                            name = completed.name,
                                            argumentsJson = completed.inputJson.toString().ifBlank { "{}" },
                                        )
                                    )
                                )
                            }
                        }
                        "message_delta" -> {
                            stopReason = root["delta"]?.jsonObject?.get("stop_reason")?.jsonPrimitive?.contentOrNull
                        }
                        "error" -> {
                            val errMsg = root["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                                ?: frame.data
                            emit(LlmStreamEvent.Failed(LlmError.ProtocolError("Anthropic error: $errMsg")))
                            return@collect
                        }
                    }
                }
                emit(LlmStreamEvent.Completed(stopReason))
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            emit(LlmStreamEvent.Failed(LlmError.Network(e.message ?: "Network request failed")))
        }
    }

    internal fun messagesEndpoint(url: String): String {
        val base = url.trimEnd('/')
        return if (base.endsWith("/v1/messages")) base else "${base.removeSuffix("/v1")}/v1/messages"
    }

    internal fun buildRequestBody(request: LlmRequest): JsonObject = buildJsonObject {
        val thinkingBudget = when (request.thinkingLevel) {
            ThinkingLevel.OFF -> 0
            ThinkingLevel.LOW -> 2048
            ThinkingLevel.MEDIUM -> 8192
            ThinkingLevel.HIGH -> 16384
        }
        val effectiveMaxTokens = if (!request.isDictation && thinkingBudget > 0) {
            maxOf(request.maxTokens, thinkingBudget + 4096)
        } else {
            request.maxTokens
        }

        put("model", request.profile.modelId)
        put("max_tokens", effectiveMaxTokens)
        put("stream", true)
        if (request.isDictation && request.profile.modelId.contains("-4-5")) {
            // Budget-only Claude 4.5 models have no low effort level.
            put("thinking", buildJsonObject { put("type", "disabled") })
        } else if (thinkingBudget > 0 && request.profile.modelId.startsWith("claude-") &&
            !request.profile.modelId.contains("-4-5")) {
            put("thinking", buildJsonObject { put("type", "adaptive") })
            put("output_config", buildJsonObject { put("effort", request.thinkingLevel.name.lowercase()) })
        } else if (thinkingBudget > 0 && request.profile.modelId.contains("-4-5")) {
            put(
                "thinking",
                buildJsonObject {
                    put("type", "enabled")
                    put("budget_tokens", thinkingBudget)
                }
            )
        }
        if (request.systemPrompt.isNotBlank()) {
            put("system", request.systemPrompt)
        }

        put(
            "messages",
            buildJsonArray {
                var i = 0
                val msgs = request.messages
                while (i < msgs.size) {
                    val msg = msgs[i]
                    when (msg.role) {
                        LlmRole.SYSTEM -> i++
                        LlmRole.USER -> {
                            add(
                                buildJsonObject {
                                    put("role", "user")
                                    if (msg.attachments.isEmpty()) {
                                        put("content", msg.content)
                                    } else {
                                        put(
                                            "content",
                                            buildJsonArray {
                                                for (att in msg.attachments) {
                                                    if (att.isImage && !att.base64Data.isNullOrBlank()) {
                                                        add(
                                                            buildJsonObject {
                                                                put("type", "image")
                                                                put(
                                                                    "source",
                                                                    buildJsonObject {
                                                                        put("type", "base64")
                                                                        put("media_type", att.mimeType)
                                                                        put("data", att.base64Data)
                                                                    }
                                                                )
                                                            }
                                                        )
                                                    } else if (!att.textContent.isNullOrBlank()) {
                                                        add(
                                                            buildJsonObject {
                                                                put("type", "text")
                                                                put("text", "[Attached file: ${att.name}]\n${att.textContent}")
                                                            }
                                                        )
                                                    }
                                                }
                                                if (msg.content.isNotEmpty()) {
                                                    add(
                                                        buildJsonObject {
                                                            put("type", "text")
                                                            put("text", msg.content)
                                                        }
                                                    )
                                                }
                                            }
                                        )
                                    }
                                }
                            )
                            i++
                        }
                        LlmRole.ASSISTANT -> {
                            add(
                                buildJsonObject {
                                    put("role", "assistant")
                                    put(
                                        "content",
                                        buildJsonArray {
                                            if (msg.content.isNotEmpty()) {
                                                add(
                                                    buildJsonObject {
                                                        put("type", "text")
                                                        put("text", msg.content)
                                                    }
                                                )
                                            }
                                            for (tc in msg.toolCalls) {
                                                val inputObj = parseJsonObjectOrNull(tc.argumentsJson)
                                                    ?: JsonObject(emptyMap())
                                                add(
                                                    buildJsonObject {
                                                        put("type", "tool_use")
                                                        put("id", tc.id)
                                                        put("name", tc.name)
                                                        put("input", inputObj)
                                                    }
                                                )
                                            }
                                        }
                                    )
                                }
                            )
                            i++
                        }
                        LlmRole.TOOL -> {
                            // Anthropic requires consecutive tool_result blocks grouped in a single user turn
                            val toolResults = mutableListOf<JsonObject>()
                            while (i < msgs.size && msgs[i].role == LlmRole.TOOL) {
                                val tMsg = msgs[i]
                                toolResults.add(
                                    buildJsonObject {
                                        put("type", "tool_result")
                                        put("tool_use_id", tMsg.toolCallId ?: "")
                                        put("content", tMsg.content)
                                    }
                                )
                                i++
                            }
                            add(
                                buildJsonObject {
                                    put("role", "user")
                                    put("content", buildJsonArray { toolResults.forEach { add(it) } })
                                }
                            )
                        }
                    }
                }
            }
        )

        if (request.tools.isNotEmpty()) {
            put(
                "tools",
                buildJsonArray {
                    for (tool in request.tools) {
                        add(
                            buildJsonObject {
                                put("name", tool.name)
                                put("description", tool.description)
                                put("input_schema", tool.parametersSchema)
                            }
                        )
                    }
                }
            )
        }
    }

    private fun parseJsonObjectOrNull(raw: String): JsonObject? = try {
        json.parseToJsonElement(raw).jsonObject
    } catch (_: Exception) {
        null
    }

    private class MutableToolUse(
        val id: String,
        val name: String,
        val inputJson: StringBuilder = StringBuilder(),
    )
}
