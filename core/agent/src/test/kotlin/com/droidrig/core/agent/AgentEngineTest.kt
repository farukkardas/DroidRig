package com.droidrig.core.agent

import app.cash.turbine.test
import com.droidrig.core.model.AgentEvent
import com.droidrig.core.model.ImageGenerationTool
import com.droidrig.core.model.ImageService
import com.droidrig.core.model.AgentTool
import com.droidrig.core.model.UnprivilegedTool
import com.droidrig.core.model.AppClock
import com.droidrig.core.model.ApprovalDecision
import com.droidrig.core.model.ApprovalGate
import com.droidrig.core.model.ApprovalPolicy
import com.droidrig.core.model.ApprovalRequest
import com.droidrig.core.model.AuditEntry
import com.droidrig.core.model.AuditRepository
import com.droidrig.core.model.LlmMessage
import com.droidrig.core.model.LlmProvider
import com.droidrig.core.model.LlmRequest
import com.droidrig.core.model.LlmRole
import com.droidrig.core.model.LlmStreamEvent
import com.droidrig.core.model.ModelProfile
import com.droidrig.core.model.ProviderType
import com.droidrig.core.model.RiskTier
import com.droidrig.core.model.RiskAssessment
import com.droidrig.core.model.RootAccess
import com.droidrig.core.model.DeviceMode
import kotlinx.coroutines.flow.toList
import com.droidrig.core.model.RootProviderKind
import com.droidrig.core.model.RootStatus
import com.droidrig.core.model.SecretStore
import com.droidrig.core.model.ToolCallRequest
import com.droidrig.core.model.ToolDefinition
import com.droidrig.core.model.ToolExecutionOutput
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentEngineTest {

    @Test
    fun `image prompts require fresh consent even with auto approval and never enter the audit summary`() = runTest {
        val audit = FakeAuditRepo()
        val pipeline = ToolExecutionPipeline(
            RiskClassifier(), SecretRedactor(), OutputTruncator(), FakeSecretStore(listOf("test-secret")), audit,
            object : AppClock { override fun nowEpochMillis() = 0L },
        )
        var calls = 0
        val tool = object : ImageGenerationTool {
            val service = ImageService.GOOGLE
            override val definition = ToolDefinition("generate_image", "preview", JsonObject(emptyMap()))
            override fun prompt(argumentsJson: String) = "a private drawing test-secret"
            override fun inspectCommandSummary(argumentsJson: String) = service.label
            override fun assessBaseRisk(argumentsJson: String) =
                RiskAssessment(RiskTier.TIER_1_MUTATING, emptyList(), service.label, alwaysAsk = true)
            override suspend fun execute(argumentsJson: String): ToolExecutionOutput {
                calls++
                return ToolExecutionOutput("ok")
            }
        }
        for (decision in listOf(ApprovalDecision.DENIED, ApprovalDecision.APPROVED_SESSION_TIER1, ApprovalDecision.APPROVED_ONCE)) {
            val gate = object : ApprovalGate {
                override suspend fun requestApproval(request: ApprovalRequest): ApprovalDecision {
                    assertEquals(tool.service.label, request.displayCommand)
                    assertEquals("a private drawing [REDACTED]", request.imagePrompt)
                    return decision
                }
            }
            pipeline.execute(tool, ToolCallRequest(decision.name, "generate_image", "{}"),
                ApprovalPolicy(autoApproveTier1 = true), gate, onApprovalRequired = {})
        }
        assertEquals(1, calls)
        assertTrue(audit.entries.all { it.commandSummary == tool.service.label && !it.outputPreview.contains("private") })
    }

    @Test
    fun `Default never inherits a cached grant`() {
        val access = RootAccess()
        val su = RootStatus(true, RootProviderKind.MAGISK, uid = 0)
        access.update(null, su)
        assertTrue(!access.granted)
        access.update(DeviceMode.ROOTED, su)
        assertTrue(access.granted)
        access.update(DeviceMode.DEFAULT, su)
        assertTrue(!access.granted)
        access.update(DeviceMode.ROOTED, su.copy(uid = 2000))
        assertTrue(!access.granted)
    }

    @Test
    fun `Default rejects undeclared shell calls and requires fresh approval for studio installs`() = runTest {
        val shell = FakeShellTool("id", "uid=0")
        val calls = mutableListOf<String>()
        val studio = object : UnprivilegedTool {
            override val definition = ToolDefinition("app_studio", "Build APK", JsonObject(emptyMap()))
            override fun inspectCommandSummary(argumentsJson: String) = "app_studio $argumentsJson"
            override fun assessBaseRisk(argumentsJson: String) = RiskAssessment(
                RiskTier.TIER_1_MUTATING, emptyList(), inspectCommandSummary(argumentsJson),
                alwaysAsk = argumentsJson != "build",
            )
            override suspend fun execute(argumentsJson: String): ToolExecutionOutput {
                calls.add(argumentsJson)
                return ToolExecutionOutput("done")
            }
        }
        val steps = listOf("shell", "build", "install", "verify", "build", "install", "verify")
        var index = 0
        val provider = object : LlmProvider {
            override val supportedTypes = setOf(ProviderType.OPENAI)
            override fun stream(request: LlmRequest): Flow<LlmStreamEvent> = flow {
                assertEquals(listOf("app_studio"), request.tools.map { it.name })
                if (index < steps.size) {
                    val action = steps[index++]
                    val name = if (action == "shell") "shell_exec" else "app_studio"
                    emit(LlmStreamEvent.ToolCallCompleted(ToolCallRequest("id$index", name, action)))
                } else emit(LlmStreamEvent.TextDelta("Done"))
                emit(LlmStreamEvent.Completed())
            }
        }
        val audit = FakeAuditRepo()
        val engine = AgentEngine(
            providerResolver = object : ProviderResolver { override fun resolve(type: ProviderType) = provider },
            toolResolver = object : ToolResolver {
                override fun allTools() = listOf(studio, shell)
                override fun find(name: String) = allTools().firstOrNull { it.definition.name == name }
            },
            pipeline = ToolExecutionPipeline(
                RiskClassifier(), SecretRedactor(), OutputTruncator(), FakeSecretStore(), audit,
                object : AppClock { override fun nowEpochMillis() = 1L },
            ),
        )
        var approvals = 0
        val events = engine.runTurn(
            profile = ModelProfile("p1", "Test", ProviderType.OPENAI, "test", "https://example.org"),
            apiKey = "fixture",
            history = listOf(LlmMessage(LlmRole.USER, "Make an app")),
            rootStatus = RootStatus(false, RootProviderKind.NONE),
            policy = ApprovalPolicy(autoApproveTier1 = true),
            approvalGate = object : ApprovalGate {
                override suspend fun requestApproval(request: ApprovalRequest): ApprovalDecision {
                    approvals++
                    return if (approvals == 4) ApprovalDecision.DENIED else ApprovalDecision.APPROVED_ONCE
                }
            },
        ).toList()
        assertEquals(0, shell.executedCount)
        assertEquals(4, approvals)
        assertEquals(listOf("build", "install", "verify", "build", "install"), calls)
        assertEquals(6, audit.entries.size)
        assertTrue(!audit.entries.last().approved)
        assertTrue(events.last() is AgentEvent.Completed)
    }

    private class FakeAuditRepo : AuditRepository {
        val entries = mutableListOf<AuditEntry>()
        override suspend fun record(entry: AuditEntry) { entries.add(entry) }
        override fun observeRecent(limit: Int): Flow<List<AuditEntry>> = MutableStateFlow(entries.toList())
        override suspend fun clearAll() { entries.clear() }
    }

    private class FakeSecretStore(private val secrets: List<String> = emptyList()) : SecretStore {
        override suspend fun saveSecret(key: String, value: String) = Unit
        override suspend fun getSecret(key: String): String? = null
        override suspend fun deleteSecret(key: String) = Unit
        override suspend fun allSecretValues(): List<String> = secrets
    }

    private class FakeShellTool(
        private val cmd: String,
        private val output: String,
    ) : AgentTool {
        var executedCount = 0
        override val definition = ToolDefinition("shell_exec", "Run shell", JsonObject(emptyMap()))
        override fun inspectCommandSummary(argumentsJson: String): String = cmd
        override suspend fun execute(argumentsJson: String): ToolExecutionOutput {
            executedCount++
            return ToolExecutionOutput(content = output, exitCode = 0, durationMillis = 12L)
        }
    }

    @Test
    fun `tier 2 command always requests approval and blocks execution when denied`() = runTest {
        val auditRepo = FakeAuditRepo()
        val tool = FakeShellTool("rm -rf /system/app", "deleted")
        var turn = 0
        val fakeProvider = object : LlmProvider {
            override val supportedTypes = setOf(ProviderType.OPENAI)
            override fun stream(request: LlmRequest): Flow<LlmStreamEvent> = flow {
                turn++
                if (turn == 1) {
                    emit(LlmStreamEvent.ToolCallCompleted(ToolCallRequest("call_1", "shell_exec", "{}")))
                    emit(LlmStreamEvent.Completed())
                } else {
                    emit(LlmStreamEvent.TextDelta("Understood, skipped deletion."))
                    emit(LlmStreamEvent.Completed())
                }
            }
        }

        val pipeline = ToolExecutionPipeline(
            riskClassifier = RiskClassifier(),
            secretRedactor = SecretRedactor(),
            outputTruncator = OutputTruncator(),
            secretStore = FakeSecretStore(),
            auditRepository = auditRepo,
            clock = object : AppClock { override fun nowEpochMillis(): Long = 1000L },
        )

        val engine = AgentEngine(
            providerResolver = object : ProviderResolver { override fun resolve(type: ProviderType) = fakeProvider },
            toolResolver = object : ToolResolver {
                override fun allTools() = listOf(tool)
                override fun find(name: String) = if (name == "shell_exec") tool else null
            },
            pipeline = pipeline,
        )

        val profile = ModelProfile("p1", "OpenAI", ProviderType.OPENAI, "gpt-4.1", ProviderType.OPENAI.defaultBaseUrl)
        val root = RootStatus(isGranted = true, provider = RootProviderKind.MAGISK, uid = 0)
        val denyGate = object : ApprovalGate {
            override suspend fun requestApproval(request: ApprovalRequest): ApprovalDecision = ApprovalDecision.DENIED
        }

        // Even with autoApproveTier0 = true and autoApproveTier1 = true, TIER_2 MUST prompt!
        engine.runTurn(
            profile = profile,
            apiKey = "test-key",
            history = listOf(LlmMessage(LlmRole.USER, "wipe system")),
            rootStatus = root,
            policy = ApprovalPolicy(autoApproveTier0 = true, autoApproveTier1 = true),
            approvalGate = denyGate,
        ).test {
            val proposed = awaitItem() as AgentEvent.ToolProposed
            assertEquals(RiskTier.TIER_2_DESTRUCTIVE, proposed.risk.tier)

            val approvalReq = awaitItem() as AgentEvent.ApprovalRequired
            assertEquals("call_1", approvalReq.request.id)

            val finished = awaitItem() as AgentEvent.ToolFinished
            assertTrue(finished.denied)
            assertEquals(0, tool.executedCount)

            val delta = awaitItem() as AgentEvent.TextDelta
            assertEquals("Understood, skipped deletion.", delta.delta)
            awaitItem() // AssistantMessageFinished
            awaitItem() // Completed
            awaitComplete()
        }

        assertEquals(1, auditRepo.entries.size)
        assertEquals(false, auditRepo.entries.first().approved)
    }

    @Test
    fun `plan mode hard blocks tier 1 mutating commands even when auto approve is enabled`() = runTest {
        val auditRepo = FakeAuditRepo()
        val tool = FakeShellTool("settings put global adb_enabled 0", "ok")
        val pipeline = ToolExecutionPipeline(
            riskClassifier = RiskClassifier(),
            secretRedactor = SecretRedactor(),
            outputTruncator = OutputTruncator(),
            secretStore = FakeSecretStore(),
            auditRepository = auditRepo,
            clock = object : AppClock { override fun nowEpochMillis(): Long = 1000L },
        )
        val allowGate = object : ApprovalGate {
            override suspend fun requestApproval(request: ApprovalRequest): ApprovalDecision =
                ApprovalDecision.APPROVED_ONCE
        }

        val res = pipeline.execute(
            tool = tool,
            call = ToolCallRequest("c2", "shell_exec", "{}"),
            policy = ApprovalPolicy(autoApproveTier0 = true, autoApproveTier1 = true),
            approvalGate = allowGate,
            agentMode = com.droidrig.core.model.AgentMode.PLAN,
            onApprovalRequired = {},
        )
        assertTrue(res.denied)
        assertEquals(0, tool.executedCount)
        assertTrue(res.output.content.contains("Plan Mode"))
    }
}
