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
import java.util.UUID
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
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

class GeminiProvider(
    private val httpClient: HttpClient,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : LlmProvider {

    override val supportedTypes: Set<ProviderType> = setOf(ProviderType.GEMINI)

    override fun stream(request: LlmRequest): Flow<LlmStreamEvent> = flow {
        val oauth = request.oauthToken
        if (oauth?.identityOnly == true) {
            emit(LlmStreamEvent.Failed(LlmError.MissingCredentials("Configure Gemini model access in Settings.")))
            return@flow
        }
        val useAntigravityOAuth = request.profile.authMode == AuthMode.OAUTH_SUBSCRIPTION && oauth != null

        val innerBody = buildRequestBody(request, useAntigravityOAuth)
        val endpoint = if (useAntigravityOAuth) {
            "$ANTIGRAVITY_ENDPOINT/v1internal:streamGenerateContent?alt=sse"
        } else {
            val baseUrl = request.profile.baseUrl.trimEnd('/')
            "$baseUrl/models/${request.profile.modelId}:streamGenerateContent?alt=sse"
        }

        val payload = if (useAntigravityOAuth) {
            val effectiveProject = oauth!!.projectId?.takeIf { it.isNotBlank() } ?: run {
                emit(LlmStreamEvent.Failed(LlmError.MissingCredentials("Missing Google project. Sign in again or use an API key.")))
                return@flow
            }
            buildJsonObject {
                put("project", effectiveProject)
                put("model", request.profile.modelId)
                put("requestType", "agent")
                put("requestId", "agent-${UUID.randomUUID()}")
                put("request", innerBody)
            }
        } else {
            innerBody
        }

        try {
            httpClient.preparePost(endpoint) {
                contentType(ContentType.Application.Json)
                header(HttpHeaders.Accept, "text/event-stream")
                if (useAntigravityOAuth) {
                    header(HttpHeaders.Authorization, "Bearer ${oauth!!.accessToken}")
                } else if (request.apiKey.isNotBlank()) {
                    header("x-goog-api-key", request.apiKey)
                }
                request.profile.customHeaders.forEach { (k, v) -> header(k, v) }
                setBody(payload.toString())
            }.execute { response ->
                if (!response.status.isSuccess()) {
                    val errorBody = response.bodyAsText().take(600)
                    emit(LlmStreamEvent.Failed(mapHttpError(response.status.value, errorBody)))
                    return@execute
                }

                var callCounter = 0
                var finishReason: String? = null

                response.bodyAsChannel().readSseFrames().collect { frame ->
                    val rawRoot = parseJsonObjectOrNull(frame.data) ?: return@collect
                    // Cloud Code Assist wraps responses under `response`; standard Gemini API uses top-level `candidates`
                    val root = rawRoot["response"]?.jsonObject ?: rawRoot
                    val candidates = root["candidates"]?.jsonArray ?: return@collect
                    val candidate = candidates.firstOrNull()?.jsonObject ?: return@collect
                    candidate["finishReason"]?.jsonPrimitive?.contentOrNull?.let { finishReason = it }

                    val parts = candidate["content"]?.jsonObject?.get("parts")?.jsonArray ?: return@collect
                    for (partElem in parts) {
                        val part = partElem.jsonObject
                        val isThought = part["thought"]?.jsonPrimitive?.booleanOrNull == true
                        part["text"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() }?.let { text ->
                            if (isThought) {
                                emit(LlmStreamEvent.ThinkingDelta(text))
                            } else {
                                emit(LlmStreamEvent.TextDelta(text))
                            }
                        }
                        val fnCall = part["functionCall"]?.jsonObject
                        if (fnCall != null) {
                            val name = fnCall["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            val argsObj = fnCall["args"]?.jsonObject ?: JsonObject(emptyMap())
                            if (name.isNotBlank()) {
                                callCounter++
                                emit(
                                    LlmStreamEvent.ToolCallCompleted(
                                        ToolCallRequest(
                                            id = "gemini_call_$callCounter",
                                            name = name,
                                            argumentsJson = argsObj.toString(),
                                        )
                                    )
                                )
                            }
                        }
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

    internal fun buildRequestBody(
        request: LlmRequest,
        useAntigravityOAuth: Boolean = false,
    ): JsonObject = buildJsonObject {
        if (request.systemPrompt.isNotBlank()) {
            put(
                "systemInstruction",
                buildJsonObject {
                    put("role", "user")
                    put(
                        "parts",
                        buildJsonArray {
                            add(buildJsonObject { put("text", request.systemPrompt) })
                        }
                    )
                }
            )
        }

        put(
            "contents",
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
                                    put(
                                        "parts",
                                        buildJsonArray {
                                            for (att in msg.attachments) {
                                                if (att.isImage && !att.base64Data.isNullOrBlank()) {
                                                    add(
                                                        buildJsonObject {
                                                            put(
                                                                "inlineData",
                                                                buildJsonObject {
                                                                    put("mimeType", att.mimeType)
                                                                    put("data", att.base64Data)
                                                                }
                                                            )
                                                        }
                                                    )
                                                } else if (!att.textContent.isNullOrBlank()) {
                                                    add(
                                                        buildJsonObject {
                                                            put("text", "[Attached file: ${att.name} (${att.mimeType})]\n${att.textContent}")
                                                        }
                                                    )
                                                } else {
                                                    add(
                                                        buildJsonObject {
                                                            put("text", "[Attached file: ${att.name} (${att.mimeType}, ${att.sizeBytes} bytes)]")
                                                        }
                                                    )
                                                }
                                            }
                                            if (msg.content.isNotEmpty() || msg.attachments.isEmpty()) {
                                                add(buildJsonObject { put("text", msg.content) })
                                            }
                                        }
                                    )
                                }
                            )
                            i++
                        }
                        LlmRole.ASSISTANT -> {
                            add(
                                buildJsonObject {
                                    put("role", "model")
                                    put(
                                        "parts",
                                        buildJsonArray {
                                            if (msg.content.isNotEmpty()) {
                                                add(buildJsonObject { put("text", msg.content) })
                                            }
                                            for ((tcIdx, tc) in msg.toolCalls.withIndex()) {
                                                val argsObj = parseJsonObjectOrNull(tc.argumentsJson)
                                                    ?: JsonObject(emptyMap())
                                                add(
                                                    buildJsonObject {
                                                        put(
                                                            "functionCall",
                                                            buildJsonObject {
                                                                put("name", tc.name)
                                                                put("args", argsObj)
                                                            }
                                                        )
                                                        if (useAntigravityOAuth && tcIdx == 0) {
                                                            put("thoughtSignature", SKIP_THOUGHT_SIGNATURE)
                                                        }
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
                            val responseParts = mutableListOf<JsonObject>()
                            while (i < msgs.size && msgs[i].role == LlmRole.TOOL) {
                                val tMsg = msgs[i]
                                responseParts.add(
                                    buildJsonObject {
                                        put(
                                            "functionResponse",
                                            buildJsonObject {
                                                put("name", tMsg.toolName ?: "tool")
                                                put(
                                                    "response",
                                                    buildJsonObject {
                                                        put("output", tMsg.content)
                                                    }
                                                )
                                            }
                                        )
                                    }
                                )
                                i++
                            }
                            add(
                                buildJsonObject {
                                    put("role", "user")
                                    put("parts", buildJsonArray { responseParts.forEach { add(it) } })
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
                    add(
                        buildJsonObject {
                            put(
                                "functionDeclarations",
                                buildJsonArray {
                                    for (tool in request.tools) {
                                        add(
                                            buildJsonObject {
                                                put("name", tool.name)
                                                put("description", tool.description)
                                                put("parameters", tool.parametersSchema)
                                            }
                                        )
                                    }
                                }
                            )
                        }
                    )
                }
            )
        }

        put(
            "generationConfig",
            buildJsonObject {
                put("maxOutputTokens", request.maxTokens)
                if (request.isDictation) {
                    put("thinkingConfig", dictationThinking(request))
                } else if (request.thinkingLevel != ThinkingLevel.OFF) {
                    val lowerModel = request.profile.modelId.lowercase()
                    put(
                        "thinkingConfig",
                        buildJsonObject {
                            put("includeThoughts", true)
                            if (lowerModel.contains("claude") || lowerModel.contains("gemini-2.5")) {
                                val budget = when (request.thinkingLevel) {
                                    ThinkingLevel.LOW -> 4096
                                    ThinkingLevel.MEDIUM -> 12000
                                    ThinkingLevel.HIGH -> 24000
                                    ThinkingLevel.OFF -> 0
                                }
                                put("thinkingBudget", budget)
                            } else {
                                put("thinkingLevel", request.thinkingLevel.name)
                            }
                        }
                    )
                }
            }
        )
        if (useAntigravityOAuth) {
            put("sessionId", "droidrig-${request.profile.id}")
        }
    }

    private fun dictationThinking(request: LlmRequest) = buildJsonObject {
        val model = request.profile.modelId.lowercase()
        when {
            model.startsWith("gemini-2.5") || model.startsWith("claude") -> put("thinkingBudget", 0)
            model.startsWith("gemini-3.5-flash-lite") || model.startsWith("gemini-3.1-flash-lite") ||
                model.startsWith("gemini-flash-lite-latest") || model.startsWith("gemini-3.6-flash") ||
                model.startsWith("gemini-3-flash-preview") || model.endsWith("-minimal") ->
                put("thinkingLevel", "MINIMAL")
            else -> put("thinkingLevel", "LOW")
        }
    }

    private fun parseJsonObjectOrNull(raw: String): JsonObject? = try {
        json.parseToJsonElement(raw).jsonObject
    } catch (_: Exception) {
        null
    }

    companion object {
        private const val ANTIGRAVITY_ENDPOINT = "https://daily-cloudcode-pa.googleapis.com"
        private const val SKIP_THOUGHT_SIGNATURE = "skip_thought_signature_validator"
    }
}
