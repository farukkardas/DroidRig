package com.droidrig.core.model

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
enum class ProviderType(
    val displayName: String,
    val defaultBaseUrl: String,
    val defaultModelId: String,
    val modelsDevKey: String? = null,
    val capabilities: ProviderCapabilities = ProviderCapabilities(),
) {
    ANTIGRAVITY(
        displayName = "Google Antigravity",
        defaultBaseUrl = "",
        defaultModelId = "",
        capabilities = ProviderCapabilities(managedAgent = true, supportsTools = false),
    ),
    GEMINI(
        displayName = "Google Gemini",
        defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta",
        defaultModelId = "gemini-4-neon",
        modelsDevKey = "google",
        capabilities = ProviderCapabilities(supportsOAuth = true, usesTieredModelIds = true, supportsModelSignIn = false),
    ),
    CLAUDE(
        displayName = "Anthropic Claude",
        defaultBaseUrl = "https://api.anthropic.com",
        defaultModelId = "claude-sonnet-5-5",
        modelsDevKey = "anthropic",
        capabilities = ProviderCapabilities(supportsOAuth = true),
    ),
    OPENAI(
        displayName = "OpenAI / ChatGPT",
        defaultBaseUrl = "https://api.openai.com/v1",
        defaultModelId = "gpt-6.3-astra",
        modelsDevKey = "openai",
        capabilities = ProviderCapabilities(supportsOAuth = true),
    ),
    DEEPSEEK(
        displayName = "DeepSeek",
        defaultBaseUrl = "https://api.deepseek.com",
        defaultModelId = "deepseek-v4-pro",
        modelsDevKey = "deepseek",
    ),
    XAI(
        displayName = "xAI Grok",
        defaultBaseUrl = "https://api.x.ai/v1",
        defaultModelId = "grok-4.7",
        modelsDevKey = "xai",
    ),
    OPENROUTER(
        displayName = "OpenRouter",
        defaultBaseUrl = "https://openrouter.ai/api/v1",
        defaultModelId = "anthropic/claude-sonnet-5.5",
        modelsDevKey = "openrouter",
    ),
    OPENCODE(
        displayName = "OpenCode Zen",
        defaultBaseUrl = "https://opencode.ai/inference/openai/v1",
        defaultModelId = "deepseek-v4.1-flash-ultra-fast",
        modelsDevKey = "opencode",
    ),
    GROQ(
        displayName = "Groq",
        defaultBaseUrl = "https://api.groq.com/openai/v1",
        defaultModelId = "qwen/qwen3.8-27b",
        modelsDevKey = "groq",
    ),
    MISTRAL(
        displayName = "Mistral AI",
        defaultBaseUrl = "https://api.mistral.ai/v1",
        defaultModelId = "mistral-large-latest",
        modelsDevKey = "mistral",
    ),
    QWEN(
        displayName = "Alibaba Qwen",
        defaultBaseUrl = "https://dashscope-intl.aliyuncs.com/compatible-mode/v1",
        defaultModelId = "qwen4-max",
        modelsDevKey = "alibaba",
    ),
    MOONSHOT(
        displayName = "Moonshot Kimi",
        defaultBaseUrl = "https://api.moonshot.ai/v1",
        defaultModelId = "kimi-k3.1-pro",
        modelsDevKey = "moonshotai",
    ),
    ZAI(
        displayName = "Z.AI (GLM)",
        defaultBaseUrl = "https://api.z.ai/api/paas/v4",
        defaultModelId = "glm-5.4",
        modelsDevKey = "zai",
    ),
    MINIMAX(
        displayName = "MiniMax",
        defaultBaseUrl = "https://api.minimax.io/anthropic/v1",
        defaultModelId = "MiniMax-M4",
        modelsDevKey = "minimax",
    ),
    OLLAMA(
        displayName = "Ollama / Local",
        defaultBaseUrl = "http://127.0.0.1:11434/v1",
        defaultModelId = "qwen4:latest",
        modelsDevKey = null,
        capabilities = ProviderCapabilities(
            requiresBaseUrl = true,
            apiKeyOptional = true,
        ),
    ),
    CUSTOM_OPENAI(
        displayName = "Custom (OpenAI)",
        defaultBaseUrl = "https://api.openai.com/v1",
        defaultModelId = "gpt-6.3-astra",
        modelsDevKey = null,
        capabilities = ProviderCapabilities(
            requiresBaseUrl = true,
            apiKeyOptional = true,
            customEndpoint = true,
        ),
    ),
    CUSTOM_ANTHROPIC(
        displayName = "Custom (Anthropic)",
        defaultBaseUrl = "https://api.anthropic.com",
        defaultModelId = "claude-sonnet-5-5",
        modelsDevKey = null,
        capabilities = ProviderCapabilities(
            requiresBaseUrl = true,
            apiKeyOptional = true,
            customEndpoint = true,
        ),
    ),
}

@Serializable
data class ProviderCapabilities(
    val supportsStreaming: Boolean = true,
    val supportsTools: Boolean = true,
    val supportsOAuth: Boolean = false,
    val requiresBaseUrl: Boolean = false,
    val apiKeyOptional: Boolean = false,
    val usesTieredModelIds: Boolean = false,
    val customEndpoint: Boolean = false,
    val supportsModelSignIn: Boolean = supportsOAuth,
    val managedAgent: Boolean = false,
)

@Serializable
enum class AuthMode {
    API_KEY,
    OAUTH_SUBSCRIPTION,
}

@Serializable
data class ModelProfile(
    val id: String,
    val name: String,
    val providerType: ProviderType,
    val modelId: String,
    val baseUrl: String,
    val authMode: AuthMode = AuthMode.API_KEY,
    val customHeaders: Map<String, String> = emptyMap(),
)

@Serializable
enum class LlmRole {
    SYSTEM,
    USER,
    ASSISTANT,
    TOOL,
}

@Serializable
data class ToolCallRequest(
    val id: String,
    val name: String,
    val argumentsJson: String,
)

@Serializable
enum class ThinkingLevel(val label: String) {
    OFF("Off"),
    LOW("Low"),
    MEDIUM("Medium"),
    HIGH("High"),
}

@Serializable
data class ChatAttachment(
    val id: String,
    val name: String,
    val mimeType: String,
    val sizeBytes: Long,
    val isImage: Boolean,
    val base64Data: String? = null,
    val textContent: String? = null,
    val partial: Boolean = false,
)

@Serializable
data class LlmMessage(
    val role: LlmRole,
    val content: String = "",
    val attachments: List<ChatAttachment> = emptyList(),
    val toolCalls: List<ToolCallRequest> = emptyList(),
    val toolCallId: String? = null,
    val toolName: String? = null,
    // Only replay within the current tool loop. Never persist provider reasoning in history.
    @kotlinx.serialization.Transient val reasoningContent: String? = null,
)

data class ToolDefinition(
    val name: String,
    val description: String,
    val parametersSchema: JsonObject,
)

@Serializable
data class OAuthTokenBundle(
    val providerType: ProviderType,
    val accessToken: String,
    val refreshToken: String? = null,
    val expiresAtMillis: Long = 0L,
    val accountEmail: String? = null,
    val projectId: String? = null,
    val clientId: String? = null,
    val identityOnly: Boolean = false,
)

data class ManualOAuthChallenge(
    val providerType: ProviderType,
    val authorizeUrl: String,
    val codeVerifier: String,
    val state: String,
)

data class LlmRequest(
    val profile: ModelProfile,
    val apiKey: String,
    val oauthToken: OAuthTokenBundle? = null,
    val systemPrompt: String,
    val messages: List<LlmMessage>,
    val tools: List<ToolDefinition>,
    val thinkingLevel: ThinkingLevel = ThinkingLevel.MEDIUM,
    val maxTokens: Int = 4096,
    val isDictation: Boolean = false,
)

sealed interface LlmError {
    val message: String

    data class Unauthorized(override val message: String) : LlmError
    data class RateLimited(override val message: String) : LlmError
    data class Network(override val message: String) : LlmError
    data class HttpError(val code: Int, override val message: String) : LlmError
    data class ProtocolError(override val message: String) : LlmError
    data class MissingCredentials(override val message: String) : LlmError
}

sealed interface LlmStreamEvent {
    data class ThinkingDelta(val text: String) : LlmStreamEvent
    data class TextDelta(val text: String) : LlmStreamEvent
    data class ToolCallCompleted(val call: ToolCallRequest) : LlmStreamEvent
    data class Completed(val stopReason: String? = null) : LlmStreamEvent
    data class Failed(val error: LlmError) : LlmStreamEvent
}

interface LlmProvider {
    val supportedTypes: Set<ProviderType>
    fun stream(request: LlmRequest): Flow<LlmStreamEvent>
}

@Serializable
data class CatalogModel(
    val id: String,
    val name: String,
    val providerType: ProviderType,
    val releaseDate: String = "",
)

interface ModelCatalogService {
    fun fallbackModels(providerType: ProviderType): List<CatalogModel>
    suspend fun fetchCatalog(): Result<Map<ProviderType, List<CatalogModel>>>
}
