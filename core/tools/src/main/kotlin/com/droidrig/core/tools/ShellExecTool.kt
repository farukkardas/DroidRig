package com.droidrig.core.tools

import com.droidrig.core.model.AgentTool
import com.droidrig.core.model.ShellCommandRequest
import com.droidrig.core.model.ShellEnvironment
import com.droidrig.core.model.ShellExecutor
import com.droidrig.core.model.ToolDefinition
import com.droidrig.core.model.ToolExecutionOutput
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

class ShellExecTool(
    private val shellExecutor: ShellExecutor,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : AgentTool {

    override val definition: ToolDefinition = ToolDefinition(
        name = "shell_exec",
        description = "Execute a shell command on the Android device. Supports ANDROID_ROOT (uid 0), ANDROID_USER, and TERMUX_ROOT (if Termux is installed).",
        parametersSchema = buildJsonObject {
            put("type", "object")
            put(
                "properties",
                buildJsonObject {
                    put(
                        "command",
                        buildJsonObject {
                            put("type", "string")
                            put("description", "The shell command to execute.")
                        }
                    )
                    put(
                        "environment",
                        buildJsonObject {
                            put("type", "string")
                            put("enum", buildJsonArray {
                                add(kotlinx.serialization.json.JsonPrimitive("ANDROID_ROOT"))
                                add(kotlinx.serialization.json.JsonPrimitive("ANDROID_USER"))
                                add(kotlinx.serialization.json.JsonPrimitive("TERMUX_ROOT"))
                            })
                            put("description", "Execution environment. Defaults to ANDROID_ROOT.")
                        }
                    )
                    put(
                        "working_dir",
                        buildJsonObject {
                            put("type", "string")
                            put("description", "Optional working directory path.")
                        }
                    )
                    put(
                        "timeout_seconds",
                        buildJsonObject {
                            put("type", "integer")
                            put("description", "Timeout in seconds (default 30, max 120).")
                        }
                    )
                }
            )
            put("required", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive("command")) })
        },
    )

    override fun inspectCommandSummary(argumentsJson: String): String {
        val obj = parseObj(argumentsJson) ?: return argumentsJson
        return obj["command"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
    }

    override suspend fun execute(argumentsJson: String): ToolExecutionOutput {
        val obj = parseObj(argumentsJson)
            ?: return ToolExecutionOutput("Invalid JSON arguments.", isError = true)
        val command = obj["command"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (command.isEmpty()) {
            return ToolExecutionOutput("Missing required parameter: command", isError = true)
        }

        val envName = obj["environment"]?.jsonPrimitive?.contentOrNull?.uppercase()
        val env = ShellEnvironment.entries.firstOrNull { it.name == envName } ?: ShellEnvironment.ANDROID_ROOT
        val workingDir = obj["working_dir"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val timeoutSec = (obj["timeout_seconds"]?.jsonPrimitive?.intOrNull ?: 30).coerceIn(1, 120)

        val result = shellExecutor.execute(
            ShellCommandRequest(
                command = command,
                environment = env,
                workingDir = workingDir,
                timeoutMillis = timeoutSec * 1000L,
            )
        )

        val formatted = buildString {
            appendLine("exit_code: ${result.exitCode}${if (result.timedOut) " (TIMEOUT)" else ""}")
            if (result.stdout.isNotBlank()) {
                appendLine("stdout:")
                appendLine(result.stdout.trimEnd())
            }
            if (result.stderr.isNotBlank()) {
                appendLine("stderr:")
                appendLine(result.stderr.trimEnd())
            }
            if (result.stdout.isBlank() && result.stderr.isBlank()) {
                appendLine("(no output)")
            }
        }.trimEnd()

        return ToolExecutionOutput(
            content = formatted,
            isError = !result.isSuccess,
            exitCode = result.exitCode,
            durationMillis = result.durationMillis,
        )
    }

    private fun parseObj(raw: String): JsonObject? = try {
        json.parseToJsonElement(raw).jsonObject
    } catch (_: Exception) {
        null
    }
}
