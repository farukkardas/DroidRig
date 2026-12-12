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
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

class OpenAiCompatibleProvider(
    private val httpClient: HttpClient,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : LlmProvider {

    private val reasoningReplayProviders = setOf(
        ProviderType.DEEPSEEK, ProviderType.MOONSHOT, ProviderType.ZAI, ProviderType.QWEN,
    )

    override val supportedTypes: Set<ProviderType> = setOf(
        ProviderType.OPENAI,
        ProviderType.DEEPSEEK,
        ProviderType.XAI,
        ProviderType.OPENROUTER,
        ProviderType.OPENCODE,
        ProviderType.GROQ,
        ProviderType.MISTRAL,
        ProviderType.QWEN,
        ProviderType.MOONSHOT,
        ProviderType.ZAI,
        ProviderType.OLLAMA,
        ProviderType.CUSTOM_OPENAI,
    )

    override fun stream(request: LlmRequest): Flow<LlmStreamEvent> {
        val oauth = request.oauthToken
        if (request.profile.authMode == AuthMode.OAUTH_SUBSCRIPTION && oauth != null) {
            return streamResponsesApi(request, oauth.accessToken)
        }
        if (request.profile.providerType == ProviderType.OPENAI) {
            return streamResponsesApi(request, request.apiKey)
        }
        return streamChatCompletions(request)
    }

    private fun streamResponsesApi(
        request: LlmRequest,
        bearerToken: String,
    ): Flow<LlmStreamEvent> = flow {
        val baseUrl = request.profile.baseUrl.trimEnd('/')
        val endpoint = if (baseUrl.endsWith("/responses")) baseUrl else "$baseUrl/responses"
        val payload = buildResponsesRequestBody(request)

        try {
            httpClient.preparePost(endpoint) {
                contentType(ContentType.Application.Json)
                header(HttpHeaders.Accept, "text/event-stream")
                header(HttpHeaders.Authorization, "Bearer $bearerToken")
                request.profile.customHeaders.forEach { (k, v) -> header(k, v) }
                setBody(payload.toString())
            }.execute { response ->
                if (!response.status.isSuccess()) {
                    val errorBody = response.bodyAsText().take(600)
                    emit(LlmStreamEvent.Failed(mapHttpError(response.status.value, errorBody)))
                    return@execute
                }

                val pendingCalls = linkedMapOf<String, MutableToolCall>()
                var responseCompleted = false
                var responseFailed = false
                response.bodyAsChannel().readSseFrames().collect { frame ->
                    val data = frame.data.trim()
                    if (data == "[DONE]") return@collect
                    val root = parseJsonObjectOrNull(data) ?: return@collect
                    val eventType = frame.event ?: root["type"]?.jsonPrimitive?.contentOrNull

                    when (eventType) {
                        "response.reasoning_summary_text.delta" -> {
                            root["delta"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() }?.let {
                                emit(LlmStreamEvent.ThinkingDelta(it))
                            }
                        }
                        "response.output_text.delta" -> {
                            root["delta"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() }?.let {
                                emit(LlmStreamEvent.TextDelta(it))
                            }
                        }
                        "response.output_item.added" -> {
                            val item = root["item"]?.jsonObject ?: return@collect
                            if (item["type"]?.jsonPrimitive?.contentOrNull == "function_call") {
                                val itemId = item["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                                val callId = item["call_id"]?.jsonPrimitive?.contentOrNull ?: itemId
                                val name = item["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                                pendingCalls[itemId.ifBlank { callId }] = MutableToolCall(id = callId, name = name)
                            }
                        }
                        "response.function_call_arguments.delta" -> {
                            val itemId = root["item_id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            val delta = root["delta"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            pendingCalls[itemId]?.arguments?.append(delta)
                        }
                        "response.output_item.done" -> {
                            val item = root["item"]?.jsonObject ?: return@collect
                            if (item["type"]?.jsonPrimitive?.contentOrNull == "function_call") {
                                val itemId = item["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                                val callId = item["call_id"]?.jsonPrimitive?.contentOrNull ?: itemId
                                val name = item["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                                val args = item["arguments"]?.jsonPrimitive?.contentOrNull
                                    ?: pendingCalls[itemId]?.arguments?.toString()
                                    ?: "{}"
                                pendingCalls.remove(itemId)
                                if (name.isNotBlank()) {
                                    emit(
                                        LlmStreamEvent.ToolCallCompleted(
                                            ToolCallRequest(
                                                id = callId.ifBlank { "call_$itemId" },
                                                name = name,
                                                argumentsJson = args.ifBlank { "{}" },
                                            )
                                        )
                                    )
                                }
                            }
                        }
                        "response.completed" -> responseCompleted = true
                        "response.incomplete" -> {
                            responseFailed = true
                            emit(LlmStreamEvent.Failed(LlmError.ProtocolError("OpenAI response was incomplete.")))
                        }
                        "error", "response.failed" -> {
                            responseFailed = true
                            val msg = root["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                                ?: root["response"]?.jsonObject?.get("error")?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                                ?: data.take(300)
                            emit(LlmStreamEvent.Failed(LlmError.ProtocolError("OpenAI error: $msg")))
                            return@collect
                        }
                    }
                }
                if (!responseFailed) {
                    if (responseCompleted) emit(LlmStreamEvent.Completed("completed"))
                    else emit(LlmStreamEvent.Failed(LlmError.ProtocolError("OpenAI stream ended before completion.")))
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            emit(LlmStreamEvent.Failed(LlmError.Network(e.message ?: "Network request failed")))
        }
    }

    internal fun buildResponsesRequestBody(request: LlmRequest): JsonObject = buildJsonObject {
        put("model", request.profile.modelId)
        put("stream", true)
        put("store", false)
        if (request.thinkingLevel != ThinkingLevel.OFF && !request.profile.modelId.startsWith("gpt-4")) {
            put(
                "reasoning",
                buildJsonObject {
                    put("effort", request.thinkingLevel.name.lowercase())
                    if (!request.isDictation) put("summary", "auto")
                }
            )
        }
        if (request.systemPrompt.isNotBlank()) {
            put("instructions", request.systemPrompt)
        }
        put(
            "input",
            buildJsonArray {
                for (msg in request.messages) {
                    when (msg.role) {
                        LlmRole.SYSTEM -> Unit
                        LlmRole.USER -> add(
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
                                                            put("type", "input_image")
                                                            put("image_url", "data:${att.mimeType};base64,${att.base64Data}")
                                                        }
                                                    )
                                                } else if (!att.textContent.isNullOrBlank()) {
                                                    add(
                                                        buildJsonObject {
                                                            put("type", "input_text")
                                                            put("text", "[Attached file: ${att.name}]\n${att.textContent}")
                                                        }
                                                    )
                                                }
                                            }
                                            if (msg.content.isNotEmpty()) {
                                                add(
                                                    buildJsonObject {
                                                        put("type", "input_text")
                                                        put("text", msg.content)
                                                    }
                                                )
                                            }
                                        }
                                    )
                                }
                            }
                        )
                        LlmRole.ASSISTANT -> {
                            if (msg.content.isNotEmpty()) {
                                add(
                                    buildJsonObject {
                                        put("role", "assistant")
                                        put("content", msg.content)
                                    }
                                )
                            }
                            for (tc in msg.toolCalls) {
                                add(
                                    buildJsonObject {
                                        put("type", "function_call")
                                        put("call_id", tc.id)
                                        put("name", tc.name)
                                        put("arguments", tc.argumentsJson)
                                    }
                                )
                            }
                        }
                        LlmRole.TOOL -> add(
                            buildJsonObject {
                                put("type", "function_call_output")
                                put("call_id", msg.toolCallId ?: "")
                                put("output", msg.content)
                            }
                        )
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
                                put("type", "function")
                                put("name", tool.name)
                                put("description", tool.description)
                                put("parameters", tool.parametersSchema)
                            }
                        )
                    }
                }
            )
        }
    }

    private fun streamChatCompletions(request: LlmRequest): Flow<LlmStreamEvent> = flow {
        val baseUrl = request.profile.baseUrl.trimEnd('/')
        val endpoint = if (baseUrl.endsWith("/chat/completions")) {
            baseUrl
        } else {
            "$baseUrl/chat/completions"
        }

        val payload = buildRequestBody(request)

        try {
            httpClient.preparePost(endpoint) {
                contentType(ContentType.Application.Json)
                header(HttpHeaders.Accept, "text/event-stream")
                if (request.apiKey.isNotBlank()) {
                    header(HttpHeaders.Authorization, "Bearer ${request.apiKey}")
                }
                request.profile.customHeaders.forEach { (k, v) -> header(k, v) }
                setBody(payload.toString())
            }.execute { response ->
                if (!response.status.isSuccess()) {
                    val errorBody = response.bodyAsText().take(600)
                    emit(LlmStreamEvent.Failed(mapHttpError(response.status.value, errorBody)))
                    return@execute
                }

                val pendingToolCalls = linkedMapOf<Int, MutableToolCall>()
                var finishReason: String? = null
                var streamError: String? = null

                response.bodyAsChannel().readSseFrames().collect { frame ->
                    val data = frame.data.trim()
                    if (data == "[DONE]") {
                        return@collect
                    }
                    val root = parseJsonObjectOrNull(data) ?: return@collect
                    if ("error" in root) {
                        streamError = (root["error"] as? JsonObject)?.get("message")?.jsonPrimitive?.contentOrNull
                            ?: "The provider returned a stream error."
                        return@collect
                    }
                    val choices = root["choices"]?.jsonArray ?: return@collect
                    val first = choices.firstOrNull()?.jsonObject ?: return@collect
                    first["finish_reason"]?.jsonPrimitive?.contentOrNull?.let { finishReason = it }

                    val delta = first["delta"]?.jsonObject ?: return@collect
                    delta["reasoning_content"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() }?.let { thought ->
                        emit(LlmStreamEvent.ThinkingDelta(thought))
                    }
                    delta["content"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() }?.let { text ->
                        emit(LlmStreamEvent.TextDelta(text))
                    }

                    val toolCallDeltas = delta["tool_calls"]?.jsonArray
                    if (toolCallDeltas != null) {
                        for (tcElem in toolCallDeltas) {
                            val tcObj = tcElem.jsonObject
                            val index = tcObj["index"]?.jsonPrimitive?.intOrNull ?: 0
                            val acc = pendingToolCalls.getOrPut(index) { MutableToolCall() }
                            tcObj["id"]?.jsonPrimitive?.contentOrNull?.let { acc.id = it }
                            val fn = tcObj["function"]?.jsonObject
                            fn?.get("name")?.jsonPrimitive?.contentOrNull?.let { acc.name += it }
                            fn?.get("arguments")?.jsonPrimitive?.contentOrNull?.let { acc.arguments.append(it) }
                        }
                    }
                }

                streamError?.let {
                    emit(LlmStreamEvent.Failed(LlmError.ProtocolError(it)))
                    return@execute
                }
                for ((index, acc) in pendingToolCalls) {
                    if (acc.name.isNotBlank()) {
                        emit(
                            LlmStreamEvent.ToolCallCompleted(
                                ToolCallRequest(
                                    id = acc.id.ifBlank { "call_$index" },
                                    name = acc.name,
                                    argumentsJson = acc.arguments.toString().ifBlank { "{}" },
                                )
                            )
                        )
                    }
                }
                emit(LlmStreamEvent.Completed(finishReason))
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            emit(LlmStreamEvent.Failed(LlmError.Network(e.message ?: "Network request failed")))
        }
    }

    internal fun buildRequestBody(request: LlmRequest): JsonObject = buildJsonObject {
        put("model", request.profile.modelId)
        put("stream", true)
        put("max_tokens", request.maxTokens)
        if (request.profile.providerType == ProviderType.DEEPSEEK) {
            val enabled = !request.isDictation && request.thinkingLevel != ThinkingLevel.OFF
            put("thinking", buildJsonObject { put("type", if (enabled) "enabled" else "disabled") })
            if (enabled) put("reasoning_effort", if (request.thinkingLevel == ThinkingLevel.LOW) "low" else "high")
        }

        put(
            "messages",
            buildJsonArray {
                if (request.systemPrompt.isNotBlank()) {
                    add(
                        buildJsonObject {
                            put("role", "system")
                            put("content", request.systemPrompt)
                        }
                    )
                }
                for (msg in request.messages) {
                    when (msg.role) {
                        LlmRole.SYSTEM -> add(
                            buildJsonObject {
                                put("role", "system")
                                put("content", msg.content)
                            }
                        )
                        LlmRole.USER -> add(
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
                                                            put("type", "image_url")
                                                            put(
                                                                "image_url",
                                                                buildJsonObject {
                                                                    put("url", "data:${att.mimeType};base64,${att.base64Data}")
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
                        LlmRole.ASSISTANT -> add(
                            buildJsonObject {
                                put("role", "assistant")
                                if (request.tools.isNotEmpty() && request.profile.providerType in reasoningReplayProviders) {
                                    put("reasoning_content", msg.reasoningContent.orEmpty())
                                }
                                if (msg.content.isNotEmpty()) {
                                    put("content", msg.content)
                                } else {
                                    put("content", JsonPrimitive(null as String?))
                                }
                                if (msg.toolCalls.isNotEmpty()) {
                                    put(
                                        "tool_calls",
                                        JsonArray(
                                            msg.toolCalls.map { tc ->
                                                buildJsonObject {
                                                    put("id", tc.id)
                                                    put("type", "function")
                                                    put(
                                                        "function",
                                                        buildJsonObject {
                                                            put("name", tc.name)
                                                            put("arguments", tc.argumentsJson)
                                                        }
                                                    )
                                                }
                                            }
                                        )
                                    )
                                }
                            }
                        )
                        LlmRole.TOOL -> add(
                            buildJsonObject {
                                put("role", "tool")
                                put("tool_call_id", msg.toolCallId ?: "")
                                put("content", msg.content)
                            }
                        )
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
                                put("type", "function")
                                put(
                                    "function",
                                    buildJsonObject {
                                        put("name", tool.name)
                                        put("description", tool.description)
                                        put("parameters", tool.parametersSchema)
                                    }
                                )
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

    private class MutableToolCall(
        var id: String = "",
        var name: String = "",
        val arguments: StringBuilder = StringBuilder(),
    )
}

internal fun mapHttpError(statusCode: Int, body: String): LlmError = when (statusCode) {
    401, 403 -> LlmError.Unauthorized("Authentication failed (HTTP $statusCode): $body")
    429 -> LlmError.RateLimited("Rate limit exceeded (HTTP 429): $body")
    else -> LlmError.HttpError(statusCode, "Provider HTTP $statusCode: $body")
}
