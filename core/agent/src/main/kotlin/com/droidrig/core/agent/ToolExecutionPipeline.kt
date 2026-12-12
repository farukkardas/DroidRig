package com.droidrig.core.agent

import com.droidrig.core.model.takeSafe
import com.droidrig.core.model.ImageGenerationTool
import com.droidrig.core.model.AgentMode
import com.droidrig.core.model.AgentTool
import com.droidrig.core.model.UnprivilegedTool
import com.droidrig.core.model.AppClock
import com.droidrig.core.model.ApprovalDecision
import com.droidrig.core.model.ApprovalGate
import com.droidrig.core.model.ApprovalPolicy
import com.droidrig.core.model.ApprovalRequest
import com.droidrig.core.model.AuditEntry
import com.droidrig.core.model.AuditRepository
import com.droidrig.core.model.RiskAssessment
import com.droidrig.core.model.RiskTier
import com.droidrig.core.model.SecretStore
import com.droidrig.core.model.ToolCallRequest
import com.droidrig.core.model.ToolExecutionOutput
import kotlinx.coroutines.CancellationException

data class PipelineExecutionResult(
    val summary: String,
    val risk: RiskAssessment,
    val output: ToolExecutionOutput,
    val denied: Boolean,
)

class ToolExecutionPipeline(
    private val riskClassifier: RiskClassifier,
    private val secretRedactor: SecretRedactor,
    private val outputTruncator: OutputTruncator,
    private val secretStore: SecretStore,
    private val auditRepository: AuditRepository,
    private val clock: AppClock,
) {
    private var sessionTier1Approved = false

    fun resetSessionApprovals() {
        sessionTier1Approved = false
    }

    fun assessRisk(tool: AgentTool, call: ToolCallRequest): RiskAssessment {
        val baseRisk = tool.assessBaseRisk(call.argumentsJson)
        if (baseRisk != null && tool is UnprivilegedTool) return baseRisk
        val summary = tool.inspectCommandSummary(call.argumentsJson)
        val commandRisk = riskClassifier.classifyCommand(summary)
        return when {
            baseRisk == null -> commandRisk
            commandRisk.tier.level > baseRisk.tier.level -> RiskAssessment(
                tier = commandRisk.tier,
                reasons = (baseRisk.reasons + commandRisk.reasons).distinct(),
                normalizedSummary = baseRisk.normalizedSummary.ifBlank { commandRisk.normalizedSummary },
            )
            else -> baseRisk
        }
    }

    suspend fun execute(
        tool: AgentTool,
        call: ToolCallRequest,
        policy: ApprovalPolicy,
        approvalGate: ApprovalGate,
        agentMode: AgentMode = AgentMode.ROOT,
        onApprovalRequired: suspend (ApprovalRequest) -> Unit,
    ): PipelineExecutionResult {
        val summary = tool.inspectCommandSummary(call.argumentsJson)
        val risk = assessRisk(tool, call)

        // Hard-enforce Plan Mode (defense-in-depth): only TIER_0_READ_ONLY tools may run in PLAN mode
        if (agentMode == AgentMode.PLAN && risk.tier != RiskTier.TIER_0_READ_ONLY) {
            val blocked = ToolExecutionOutput(
                content = "Blocked by Plan Mode (read-only): '${risk.tier.label}' action is not allowed while in Plan Mode ($summary). Present your plan and ask the user to leave Plan mode.",
                isError = true,
            )
            recordAudit(
                toolName = call.name,
                summary = summary,
                tier = risk.tier,
                approved = false,
                output = blocked,
            )
            return PipelineExecutionResult(
                summary = summary,
                risk = risk,
                output = blocked,
                denied = true,
            )
        }

        val needsPrompt = risk.alwaysAsk || when (risk.tier) {
            RiskTier.TIER_2_DESTRUCTIVE -> true
            RiskTier.TIER_1_MUTATING -> policy.requiresPrompt(risk.tier) && !sessionTier1Approved
            RiskTier.TIER_0_READ_ONLY -> policy.requiresPrompt(risk.tier)
        }

        if (needsPrompt) {
            val request = ApprovalRequest(
                id = call.id,
                toolName = call.name,
                displayCommand = summary,
                imagePrompt = (tool as? ImageGenerationTool)?.prompt(call.argumentsJson)?.let {
                    secretRedactor.redact(it, secretStore.allSecretValues())
                },
                risk = risk,
            )
            onApprovalRequired(request)
            val decision = approvalGate.requestApproval(request)
            val explicitRequired = risk.alwaysAsk || risk.tier == RiskTier.TIER_2_DESTRUCTIVE
            when (if (explicitRequired && decision == ApprovalDecision.APPROVED_SESSION_TIER1) ApprovalDecision.DENIED else decision) {
                ApprovalDecision.APPROVED_ONCE -> Unit
                ApprovalDecision.APPROVED_SESSION_TIER1 -> {
                    if (risk.tier == RiskTier.TIER_1_MUTATING && !risk.alwaysAsk) {
                        sessionTier1Approved = true
                    }
                }
                ApprovalDecision.DENIED -> {
                    val deniedOutput = ToolExecutionOutput(
                        content = "User denied this action (${risk.tier.label}): $summary",
                        isError = true,
                    )
                    recordAudit(
                        toolName = call.name,
                        summary = summary,
                        tier = risk.tier,
                        approved = false,
                        output = deniedOutput,
                    )
                    return PipelineExecutionResult(
                        summary = summary,
                        risk = risk,
                        output = deniedOutput,
                        denied = true,
                    )
                }
            }
        }

        val startMs = clock.nowEpochMillis()
        val rawOutput = try {
            tool.execute(call.argumentsJson)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            ToolExecutionOutput(
                content = "Tool execution error: ${e.message ?: e::class.simpleName}",
                isError = true,
                durationMillis = (clock.nowEpochMillis() - startMs).coerceAtLeast(0L),
            )
        }

        val knownSecrets = secretStore.allSecretValues()
        val redacted = secretRedactor.redact(rawOutput.content, knownSecrets)
        val truncated = outputTruncator.truncate(redacted)
        val finalOutput = rawOutput.copy(
            content = truncated.text,
            truncated = rawOutput.truncated || truncated.wasTruncated,
            durationMillis = if (rawOutput.durationMillis > 0L) rawOutput.durationMillis
            else (clock.nowEpochMillis() - startMs).coerceAtLeast(0L),
        )

        recordAudit(
            toolName = call.name,
            summary = secretRedactor.redact(summary, knownSecrets),
            tier = risk.tier,
            approved = true,
            output = finalOutput,
        )

        return PipelineExecutionResult(
            summary = summary,
            risk = risk,
            output = finalOutput,
            denied = false,
        )
    }

    private suspend fun recordAudit(
        toolName: String,
        summary: String,
        tier: RiskTier,
        approved: Boolean,
        output: ToolExecutionOutput,
    ) {
        auditRepository.record(
            AuditEntry(
                timestampMillis = clock.nowEpochMillis(),
                toolName = toolName,
                commandSummary = summary.takeSafe(500),
                riskTier = tier,
                approved = approved,
                exitCode = output.exitCode,
                outputPreview = output.content.takeSafe(1000),
                durationMillis = output.durationMillis,
            )
        )
    }
}
