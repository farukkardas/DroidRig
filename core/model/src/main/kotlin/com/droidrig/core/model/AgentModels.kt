package com.droidrig.core.model

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

@Serializable
enum class RiskTier(val level: Int, val label: String) {
    TIER_0_READ_ONLY(0, "Read-only"),
    TIER_1_MUTATING(1, "Mutating"),
    TIER_2_DESTRUCTIVE(2, "Destructive"),
}

data class RiskAssessment(
    val tier: RiskTier,
    val reasons: List<String>,
    val normalizedSummary: String,
    val alwaysAsk: Boolean = false,
)

@Serializable
data class ApprovalPolicy(
    val autoApproveTier0: Boolean = true,
    val autoApproveTier1: Boolean = false,
) {
    fun requiresPrompt(tier: RiskTier): Boolean = when (tier) {
        RiskTier.TIER_0_READ_ONLY -> !autoApproveTier0
        RiskTier.TIER_1_MUTATING -> !autoApproveTier1
        RiskTier.TIER_2_DESTRUCTIVE -> true
    }
}

enum class ApprovalDecision {
    APPROVED_ONCE,
    APPROVED_SESSION_TIER1,
    DENIED,
}

data class ApprovalRequest(
    val id: String,
    val toolName: String,
    val displayCommand: String,
    val risk: RiskAssessment,
    val imagePrompt: String? = null,
)

interface ApprovalGate {
    suspend fun requestApproval(request: ApprovalRequest): ApprovalDecision
}

data class ToolExecutionOutput(
    val content: String,
    val isError: Boolean = false,
    val exitCode: Int? = null,
    val durationMillis: Long = 0L,
    val truncated: Boolean = false,
    val imageBase64: String? = null,
    val imageMimeType: String? = null,
    val artifact: ChatArtifact? = null,
)

interface AgentTool {
    val definition: ToolDefinition
    fun inspectCommandSummary(argumentsJson: String): String
    fun assessBaseRisk(argumentsJson: String): RiskAssessment? = null
    suspend fun execute(argumentsJson: String): ToolExecutionOutput
}

/** Uses ordinary app permissions and never interprets its arguments as shell commands. */
interface UnprivilegedTool : AgentTool {
    override fun assessBaseRisk(argumentsJson: String): RiskAssessment
}

/** External image calls require a separate prompt preview and per-call consent. */
interface ImageGenerationTool : UnprivilegedTool {
    fun prompt(argumentsJson: String): String?
}

sealed interface AgentState {
    data object Idle : AgentState
    data object Streaming : AgentState
    data class AwaitingApproval(val request: ApprovalRequest) : AgentState
    data class ExecutingTool(val toolName: String, val summary: String, val riskTier: RiskTier) : AgentState
    data class Failed(val message: String) : AgentState
}

sealed interface AgentEvent {
    data class ThinkingDelta(val delta: String) : AgentEvent
    data class TextDelta(val delta: String) : AgentEvent
    data class AssistantMessageFinished(
        val fullText: String,
        val thinkingText: String? = null,
    ) : AgentEvent
    data class ToolProposed(
        val callId: String,
        val toolName: String,
        val summary: String,
        val risk: RiskAssessment,
    ) : AgentEvent
    data class ApprovalRequired(val request: ApprovalRequest) : AgentEvent
    data class ToolFinished(
        val callId: String,
        val toolName: String,
        val summary: String,
        val riskTier: RiskTier,
        val output: ToolExecutionOutput,
        val denied: Boolean = false,
    ) : AgentEvent
    data class Completed(val messages: List<LlmMessage>) : AgentEvent
    data class Error(val message: String) : AgentEvent
    data object Cancelled : AgentEvent
}

@Serializable
data class AuditEntry(
    val id: Long = 0L,
    val timestampMillis: Long,
    val toolName: String,
    val commandSummary: String,
    val riskTier: RiskTier,
    val approved: Boolean,
    val exitCode: Int?,
    val outputPreview: String,
    val durationMillis: Long,
)

interface AuditRepository {
    suspend fun record(entry: AuditEntry)
    fun observeRecent(limit: Int = 100): Flow<List<AuditEntry>>
    suspend fun clearAll()
}

interface SecretStore {
    suspend fun saveSecret(key: String, value: String)
    suspend fun getSecret(key: String): String?
    suspend fun deleteSecret(key: String)
    suspend fun allSecretValues(): List<String>
}

@Serializable
enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    DARK("Dark"),
    LIGHT("Light"),
}

@Serializable
data class AppSettings(
    val deviceMode: DeviceMode? = null,
    val onboardingComplete: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val appLanguage: AppLanguage = AppLanguage.SYSTEM,
    val approvalPolicy: ApprovalPolicy = ApprovalPolicy(),
    val activeProfileId: String? = null,
    val lastConversationId: String? = null,
    val speechLocaleTag: String = "system",
    val useWhisper: Boolean = false,
    val transcriptionKeyRef: String? = null,
    val imageService: ImageService? = null,
    val replyLocaleTag: String = "auto",
    val ttsEnabled: Boolean = false,
    val autoCorrectDictation: Boolean = false,
    val thinkingLevel: ThinkingLevel = ThinkingLevel.MEDIUM,
    val agentMode: AgentMode = AgentMode.ROOT,
    val customInstructions: String = "",
)

@Serializable
data class ConversationSummary(
    val id: String,
    val title: String,
    val updatedAtMillis: Long,
    val isPinned: Boolean = false,
)

@Serializable
data class ChatToolRecord(
    val callId: String,
    val toolName: String,
    val summary: String,
    val riskTier: RiskTier,
    val output: String,
    val exitCode: Int?,
    val isError: Boolean,
    val denied: Boolean,
    val durationMillis: Long,
    val artifact: ChatArtifact? = null,
)

@Serializable
data class ChatMessageItem(
    val id: String,
    val conversationId: String,
    val role: LlmRole,
    val content: String,
    val thinkingText: String? = null,
    val thinkingDurationMillis: Long = 0L,
    val attachments: List<ChatAttachment> = emptyList(),
    val toolRecord: ChatToolRecord? = null,
    val createdAtMillis: Long,
)
