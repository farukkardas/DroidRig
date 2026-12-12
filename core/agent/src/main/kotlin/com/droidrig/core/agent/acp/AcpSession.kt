package com.droidrig.core.agent.acp

import com.droidrig.core.model.AgentEvent
import com.droidrig.core.model.LlmMessage
import com.droidrig.core.model.LlmRole
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.IOException

interface AcpTransport {
    suspend fun write(line: String)
    suspend fun read(): String
}

enum class AcpIssue { STARTUP, BROWSER, SIGN_IN, UNAVAILABLE, NO_MODELS, MODEL_CHANGED, INCOMPLETE }
class AcpFailure(val issue: AcpIssue) : IOException(issue.name)

/** A single serial ACP agent, independent from the app's local tool loop. */
class AcpSession(private val wire: AcpTransport) {
    private var sequence = 0
    private lateinit var session: String
    private lateinit var catalog: AcpCatalog

    suspend fun open(workspace: String): AcpCatalog {
        val hello = call("initialize", buildJsonObject {
            put("protocolVersion", 1)
            putJsonObject("clientInfo") { put("name", "droidrig"); put("title", "DroidRig"); put("version", "0.1.0") }
            putJsonObject("clientCapabilities") {}
        })
        if (hello.objects("authMethods").none { it.string("id") == "oauth-personal" }) {
            throw AcpFailure(AcpIssue.SIGN_IN)
        }
        call("authenticate", buildJsonObject { put("methodId", "oauth-personal") })
        val result = call("session/new", buildJsonObject {
            put("cwd", workspace)
            putJsonArray("mcpServers") {}
        })
        session = result.string("sessionId") ?: throw AcpFailure(AcpIssue.UNAVAILABLE)
        catalog = AcpCatalog.parse(result)
        if (catalog.models.isEmpty()) throw AcpFailure(AcpIssue.NO_MODELS)
        return catalog
    }

    suspend fun select(model: String, level: String?): AcpCatalog {
        if (catalog.models.none { it.id == model }) throw AcpFailure(AcpIssue.MODEL_CHANGED)
        if (model != catalog.selectedId) {
            val key = catalog.modelConfigId
            if (key != null) {
                configure(key, model)
                if (catalog.selectedId != model) throw AcpFailure(AcpIssue.MODEL_CHANGED)
            } else {
                call("session/set_model", params { put("modelId", model) })
                catalog = catalog.copy(selectedId = model, reasoning = emptyList(), reasoningId = null)
            }
        }
        val key = catalog.reasoningConfigId
        if (level != null && key != null && level != catalog.reasoningId &&
            catalog.reasoning.any { it.value == level }
        ) configure(key, level)
        return catalog
    }

    private suspend fun configure(key: String, value: String) {
        val configured = call("session/set_config_option", params {
            put("configId", key)
            put("value", value)
        })
        catalog = AcpCatalog.parse(configured)
        if (catalog.models.isEmpty()) throw AcpFailure(AcpIssue.NO_MODELS)
    }

    suspend fun prompt(history: List<LlmMessage>, send: suspend (AgentEvent) -> Unit) {
        val message = history.last()
        val answer = StringBuilder()
        val thought = StringBuilder()
        val response = call("session/prompt", params {
            putJsonArray("prompt") {
                // Each new process has a clean workspace. Restore only visible chat, never tool output.
                val prior = history.dropLast(1).filter { it.toolName == null && it.content.isNotBlank() }
                    .takeLast(24).joinToString("\n") { "${it.role.name}: ${it.content.take(8192)}" }
                if (prior.isNotBlank()) addJsonObject {
                    put("type", "text")
                    put("text", "Earlier conversation for context:\n${prior.takeLast(48000)}\n\nCurrent user message:\n")
                }
                addJsonObject { put("type", "text"); put("text", message.content) }
                message.attachments.forEach { file ->
                    when {
                        file.isImage && file.base64Data != null -> addJsonObject {
                            put("type", "image")
                            put("mimeType", file.mimeType)
                            put("data", file.base64Data)
                        }
                        file.textContent != null -> addJsonObject {
                            put("type", "text")
                            put("text", "\nFile: ${file.name}\n${file.textContent}")
                        }
                        else -> throw AcpFailure(AcpIssue.INCOMPLETE)
                    }
                }
            }
        }) { update ->
            val content = update["content"] as? JsonObject
            val text = content?.string("text") ?: (content?.get("text") as? JsonPrimitive)?.content ?: return@call
            when (update.string("sessionUpdate")) {
                "agent_message_chunk" -> { answer.append(text); send(AgentEvent.TextDelta(text)) }
                "agent_thought_chunk" -> { thought.append(text); send(AgentEvent.ThinkingDelta(text)) }
            }
        }
        if (response.string("stopReason") == "cancelled") {
            send(AgentEvent.Cancelled)
            return
        }
        if (answer.isBlank()) throw AcpFailure(AcpIssue.INCOMPLETE)
        val text = answer.toString()
        send(AgentEvent.AssistantMessageFinished(text, thought.toString().ifBlank { null }))
        send(AgentEvent.Completed(listOf(LlmMessage(LlmRole.ASSISTANT, text))))
    }

    private fun params(body: JsonObjectBuilder.() -> Unit) = buildJsonObject {
        put("sessionId", session)
        body()
    }

    private suspend fun call(
        method: String,
        params: JsonObject,
        onUpdate: suspend (JsonObject) -> Unit = {},
    ): JsonObject {
        val id = ++sequence
        wire.write(buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", id)
            put("method", method)
            put("params", params)
        }.toString())
        while (true) {
            currentCoroutineContext().ensureActive()
            val frame = Json.parseToJsonElement(wire.read()).jsonObject
            val action = frame.string("method")
            if (action != null) {
                val arguments = frame["params"] as? JsonObject
                if (action == "session/update" && ::session.isInitialized && arguments?.string("sessionId") == session) {
                    (arguments["update"] as? JsonObject)?.let { onUpdate(it) }
                }
                // Chat capabilities exclude device tools, shell, filesystem and MCP.
                frame["id"]?.let { request ->
                    wire.write(buildJsonObject {
                        put("jsonrpc", "2.0")
                        put("id", request)
                        if (action == "session/request_permission") putJsonObject("result") {
                            putJsonObject("outcome") { put("outcome", "cancelled") }
                        } else putJsonObject("error") {
                            put("code", -32601)
                            put("message", "Unsupported client method")
                        }
                    }.toString())
                }
                continue
            }
            if (frame.string("id") != id.toString()) continue
            val error = frame["error"] as? JsonObject
            if (error != null) {
                throw AcpFailure(when {
                    error.string("code") == "-32000" || method == "authenticate" -> AcpIssue.SIGN_IN
                    method.startsWith("session/set_") -> AcpIssue.MODEL_CHANGED
                    else -> AcpIssue.UNAVAILABLE
                })
            }
            return frame["result"] as? JsonObject ?: buildJsonObject {}
        }
    }
}
