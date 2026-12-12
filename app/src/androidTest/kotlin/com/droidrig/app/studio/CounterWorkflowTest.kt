package com.droidrig.app.studio

import android.content.Intent
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import com.droidrig.app.MainActivity
import com.droidrig.app.apk.ApkReader
import com.droidrig.app.di.AppModule
import com.droidrig.core.agent.AgentEngine
import com.droidrig.core.agent.OutputTruncator
import com.droidrig.core.agent.ProviderResolver
import com.droidrig.core.agent.RiskClassifier
import com.droidrig.core.agent.SecretRedactor
import com.droidrig.core.agent.ToolExecutionPipeline
import com.droidrig.core.agent.ToolResolver
import com.droidrig.core.model.AgentEvent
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
import com.droidrig.core.model.RootProviderKind
import com.droidrig.core.model.RootStatus
import com.droidrig.core.model.SecretStore
import com.droidrig.core.model.StudioAction
import com.droidrig.core.model.StudioRequest
import com.droidrig.core.model.ToolCallRequest
import com.droidrig.core.tools.AppStudioTool
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Opt-in physical-device fixture. The installer is intentionally outside the test.
 * Each version must be approved and installed between stages. No provider credentials are used.
 */
class CounterWorkflowTest {
    @Test
    fun repairAndVerify() {
        val args = InstrumentationRegistry.getArguments()
        val stage = args.getString("studioStage")
        assumeTrue(stage in listOf("create", "inject", "repair", "verify"))
        val project = requireNotNull(args.getString("testProject"))
        require(project.startsWith("Counter") && args.getString("disposable") == "yes")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val activity = instrumentation.startActivitySync(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ) as MainActivity
        val dispatchers = AppModule.provideDispatchers()
        val workspace = AndroidStudioWorkspace(
            context, dispatchers, NativeBuilder(context), ApkReader(context, dispatchers), activity.studioLauncher,
        )
        val tool = AppStudioTool(workspace, AppModule.provideJson())
        runBlocking {
            val id = workspace.latest(project)?.id
            val template = context.assets.open("studio/MainActivity.java").bufferedReader().use { it.readText() }
            val calls = mutableListOf<String>()
            val provider = object : LlmProvider {
                override val supportedTypes = setOf(ProviderType.OPENAI)
                override fun stream(request: LlmRequest) = flow {
                    check(request.tools.single().name == "app_studio")
                    val last = request.messages.lastOrNull { it.role == LlmRole.TOOL }?.content.orEmpty()
                    val action = when (calls.lastOrNull()) {
                        null -> if (stage == "create") "create" else "verify"
                        "verify" -> when (stage) {
                            "inject" -> { check("Missing text: 2" in last); "write" }
                            "repair" -> { check("Counter state missing" in last); "read" }
                            else -> { check("PASS" in last && "0 issues" in last); "done" }
                        }
                        "read" -> { check("Counter state missing" in last); "write" }
                        "write", "create" -> "build"
                        else -> { check("APK signed and verified" in last); "done" }
                    }
                    calls.add(action)
                    if (action == "done") {
                        emit(LlmStreamEvent.TextDelta("Checked"))
                    } else {
                        val input = buildJsonObject {
                            put("action", action)
                            put("project", project)
                            if (action == "verify") {
                                put("buildId", requireNotNull(id))
                                put("click", "+")
                                put("expect", "2")
                            }
                            if (action == "write") {
                                val source = if (stage == "inject") {
                                    template.replace("setContentView(layout);", "throw new IllegalStateException(\"Counter state missing\");")
                                } else template.replace("++count", "count += 2")
                                put("source", source)
                            }
                        }
                        emit(LlmStreamEvent.ToolCallCompleted(ToolCallRequest(calls.size.toString(), "app_studio", input.toString())))
                    }
                    emit(LlmStreamEvent.Completed())
                }
            }
            val audit = object : AuditRepository {
                override suspend fun record(entry: AuditEntry) = Unit
                override fun observeRecent(limit: Int) = flowOf(emptyList<AuditEntry>())
                override suspend fun clearAll() = Unit
            }
            val secrets = object : SecretStore {
                override suspend fun saveSecret(key: String, value: String) = Unit
                override suspend fun getSecret(key: String): String? = null
                override suspend fun deleteSecret(key: String) = Unit
                override suspend fun allSecretValues() = emptyList<String>()
            }
            val engine = AgentEngine(
                object : ProviderResolver { override fun resolve(type: ProviderType) = provider },
                object : ToolResolver {
                    override fun allTools() = listOf(tool)
                    override fun find(name: String) = tool.takeIf { name == it.definition.name }
                },
                ToolExecutionPipeline(RiskClassifier(), SecretRedactor(), OutputTruncator(), secrets, audit, AppModule.provideClock()),
            )
            val events = engine.runTurn(
                profile = ModelProfile("fixture", "test", ProviderType.OPENAI, "test", "https://example.org"),
                apiKey = "", history = listOf(LlmMessage(LlmRole.USER, "Test the counter")),
                rootStatus = RootStatus(false, RootProviderKind.NONE),
                policy = ApprovalPolicy(autoApproveTier1 = true),
                approvalGate = object : ApprovalGate {
                    override suspend fun requestApproval(request: ApprovalRequest): ApprovalDecision {
                        check(request.displayCommand.startsWith("app_studio verify $project "))
                        return ApprovalDecision.APPROVED_ONCE
                    }
                },
            ).toList()
            val reports = events.filterIsInstance<AgentEvent.ToolFinished>()
            val evidence = reports.joinToString("\n") { "${it.summary} error=${it.output.isError}" }
            check(events.last() is AgentEvent.Completed && calls.last() == "done") {
                "$calls ${events.last()::class.simpleName} $evidence"
            }
            if (stage == "verify") {
                check(!reports.first().output.imageBase64.isNullOrBlank())
                val stale = try {
                    workspace.saveEditor(StudioRequest(StudioAction.WRITE, project, source = template), template)
                    false
                } catch (failure: IllegalStateException) {
                    failure.message?.contains("changed in chat") == true
                }
                check(stale && workspace.latest(project)?.id == id)
            }
            Log.i("StudioFixture", "$stage $calls $evidence")
        }
    }
}
