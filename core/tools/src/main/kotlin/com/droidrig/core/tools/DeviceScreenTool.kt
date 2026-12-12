package com.droidrig.core.tools

import com.droidrig.core.model.AgentTool
import com.droidrig.core.model.RiskAssessment
import com.droidrig.core.model.RiskTier
import com.droidrig.core.model.ScreenCapturer
import com.droidrig.core.model.ToolDefinition
import com.droidrig.core.model.ToolExecutionOutput
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

class DeviceScreenTool(
    private val screenCapturer: ScreenCapturer,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : AgentTool {

    override val definition: ToolDefinition = ToolDefinition(
        name = "device_screen",
        description = "Capture a live root screenshot (screencap) and optional UI text tree of what is currently displayed on the Android device.",
        parametersSchema = buildJsonObject {
            put("type", "object")
            put(
                "properties",
                buildJsonObject {
                    put(
                        "include_ui_tree",
                        buildJsonObject {
                            put("type", "boolean")
                            put("description", "Also extract visible UI text nodes via uiautomator dump (default true).")
                        }
                    )
                }
            )
        },
    )

    override fun inspectCommandSummary(argumentsJson: String): String = "screencap + ui_dump"

    override fun assessBaseRisk(argumentsJson: String): RiskAssessment = RiskAssessment(
        tier = RiskTier.TIER_0_READ_ONLY,
        reasons = listOf("Read-only root screen capture"),
        normalizedSummary = "screencap + ui_dump",
    )

    override suspend fun execute(argumentsJson: String): ToolExecutionOutput {
        val includeTree = parseObj(argumentsJson)?.get("include_ui_tree")?.jsonPrimitive?.booleanOrNull ?: true
        return screenCapturer.captureScreen(includeTree).fold(
            onSuccess = { cap ->
                val text = buildString {
                    appendLine("Captured screen (${cap.width}x${cap.height}, ${cap.mimeType}).")
                    if (cap.uiSummary.isNotBlank()) {
                        appendLine("Visible UI text:")
                        append(cap.uiSummary)
                    }
                }.trimEnd()
                ToolExecutionOutput(
                    content = text,
                    exitCode = 0,
                    imageBase64 = cap.imageBase64,
                    imageMimeType = cap.mimeType,
                )
            },
            onFailure = { err ->
                ToolExecutionOutput("Screen capture failed: ${err.message}", isError = true, exitCode = 1)
            },
        )
    }

    private fun parseObj(raw: String): JsonObject? = try {
        json.parseToJsonElement(raw).jsonObject
    } catch (_: Exception) {
        null
    }
}
