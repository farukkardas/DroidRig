package com.droidrig.core.tools

import com.droidrig.core.model.UnprivilegedTool
import com.droidrig.core.model.AppStudio
import com.droidrig.core.model.RiskAssessment
import com.droidrig.core.model.RiskTier
import com.droidrig.core.model.StudioAction
import com.droidrig.core.model.StudioRequest
import com.droidrig.core.model.ToolDefinition
import com.droidrig.core.model.ToolExecutionOutput
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

class AppStudioTool(private val studio: AppStudio, private val json: Json) : UnprivilegedTool {
    override val definition = ToolDefinition(
        name = "app_studio",
        description = """Create, edit, compile, check, install and test native Android APKs on this phone.
            |Use list or create(project) first. read/write use file (default MainActivity.java), write needs the full source.
            |Use Java 7 syntax, Android platform APIs, no lambdas, external dependencies or permissions.
            |Use package studio.app and public class MainActivity extends ProbeActivity with protected void build(Bundle state).
            |Construct views in Java. build signs and checks the APK. Pass returned buildId to install and verify.
            |verify launches the installed app, optionally taps an exact text label (click), checks visible text (expect),
            |and returns a screenshot, layout and crash diagnostics. Installation and preview require user approval.""".trimMargin(),
        parametersSchema = buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject {
                put("action", buildJsonObject {
                    put("type", "string")
                    put("enum", buildJsonArray { StudioAction.entries.forEach { add(kotlinx.serialization.json.JsonPrimitive(it.name.lowercase())) } })
                })
                for (key in listOf("project", "file", "source", "buildId", "click", "expect")) {
                    put(key, buildJsonObject { put("type", "string") })
                }
            })
            put("required", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive("action")) })
        },
    )

    private fun parse(raw: String): StudioRequest {
        val obj = json.parseToJsonElement(raw).jsonObject
        fun field(key: String) = obj[key]?.jsonPrimitive?.content.orEmpty()
        return StudioRequest(
            StudioAction.valueOf(field("action").uppercase()), field("project"),
            field("file").ifEmpty { "MainActivity.java" }, field("source"),
            field("buildId"), field("click"), field("expect"),
        )
    }

    override fun inspectCommandSummary(argumentsJson: String): String = assessBaseRisk(argumentsJson).normalizedSummary

    override fun assessBaseRisk(argumentsJson: String): RiskAssessment {
        val request = try {
            parse(argumentsJson)
        } catch (_: IllegalArgumentException) {
            return RiskAssessment(RiskTier.TIER_0_READ_ONLY, listOf("Invalid request"), "app_studio invalid")
        }
        val summary = "app_studio ${request.action.name.lowercase()} ${request.project}"
        val read = request.action == StudioAction.LIST || request.action == StudioAction.READ
        val detail = when (request.action) {
            StudioAction.INSTALL -> "Open Android installer for this signed APK. Installation can replace the prior build."
            StudioAction.VERIFY -> "Launch this build and return its screen and diagnostics to the chat model." +
                if (request.click.isEmpty()) "" else " Tap: ${request.click.take(100)}"
            StudioAction.WRITE -> "Update ${request.file} in the app workspace."
            else -> "Local Android app project."
        }
        return RiskAssessment(
            if (read) RiskTier.TIER_0_READ_ONLY else RiskTier.TIER_1_MUTATING,
            listOf(detail),
            if (request.buildId.isBlank()) summary else "$summary · SHA-256 ${request.buildId.take(16)}",
            alwaysAsk = request.action == StudioAction.INSTALL || request.action == StudioAction.VERIFY,
        )
    }

    override suspend fun execute(argumentsJson: String): ToolExecutionOutput {
        val request = try {
            parse(argumentsJson)
        } catch (error: IllegalArgumentException) {
            return ToolExecutionOutput(error.message ?: "Invalid project request", isError = true)
        }
        return studio.run(request)
    }
}
