package com.droidrig.core.tools

import com.droidrig.core.model.AgentTool
import com.droidrig.core.model.FileOperator
import com.droidrig.core.model.RiskAssessment
import com.droidrig.core.model.RiskTier
import com.droidrig.core.model.ToolDefinition
import com.droidrig.core.model.ToolExecutionOutput
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

class FileOpsTool(
    private val fileOperator: FileOperator,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : AgentTool {

    override val definition: ToolDefinition = ToolDefinition(
        name = "file_ops",
        description = "Read, write, check existence, or list files using root privileges directly without shell quoting issues.",
        parametersSchema = buildJsonObject {
            put("type", "object")
            put(
                "properties",
                buildJsonObject {
                    put(
                        "operation",
                        buildJsonObject {
                            put("type", "string")
                            put("enum", buildJsonArray {
                                add(JsonPrimitive("read"))
                                add(JsonPrimitive("write"))
                                add(JsonPrimitive("list"))
                                add(JsonPrimitive("exists"))
                            })
                            put("description", "Operation to perform.")
                        }
                    )
                    put(
                        "path",
                        buildJsonObject {
                            put("type", "string")
                            put("description", "Absolute file or directory path.")
                        }
                    )
                    put(
                        "content",
                        buildJsonObject {
                            put("type", "string")
                            put("description", "Text content for write operation.")
                        }
                    )
                    put(
                        "backup",
                        buildJsonObject {
                            put("type", "boolean")
                            put("description", "Create a backup before overwriting (default true).")
                        }
                    )
                }
            )
            put("required", buildJsonArray {
                add(JsonPrimitive("operation"))
                add(JsonPrimitive("path"))
            })
        },
    )

    override fun inspectCommandSummary(argumentsJson: String): String {
        val obj = parseObj(argumentsJson) ?: return argumentsJson
        val op = obj["operation"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val path = obj["path"]?.jsonPrimitive?.contentOrNull.orEmpty()
        return "file_ops:$op $path".trim()
    }

    override fun assessBaseRisk(argumentsJson: String): RiskAssessment? {
        val obj = parseObj(argumentsJson) ?: return null
        val op = obj["operation"]?.jsonPrimitive?.contentOrNull?.lowercase().orEmpty()
        val path = obj["path"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        return when (op) {
            "read", "list", "exists" -> RiskAssessment(
                tier = RiskTier.TIER_0_READ_ONLY,
                reasons = listOf("Read-only file operation ($op)"),
                normalizedSummary = "$op $path",
            )
            "write" -> {
                val criticalPrefixes = listOf(
                    "/dev/block", "/system", "/vendor", "/product", "/odm", "/apex",
                    "/boot", "/efs", "/persist", "/data/system", "/data/adb/magisk",
                )
                val tier = if (criticalPrefixes.any { path.startsWith(it) }) {
                    RiskTier.TIER_2_DESTRUCTIVE
                } else {
                    RiskTier.TIER_1_MUTATING
                }
                RiskAssessment(
                    tier = tier,
                    reasons = listOf(
                        if (tier == RiskTier.TIER_2_DESTRUCTIVE) {
                            "Writing to critical system path: $path"
                        } else {
                            "Writing file: $path"
                        }
                    ),
                    normalizedSummary = "write $path",
                )
            }
            else -> RiskAssessment(
                tier = RiskTier.TIER_1_MUTATING,
                reasons = listOf("Unknown file operation ($op)"),
                normalizedSummary = "$op $path",
            )
        }
    }

    override suspend fun execute(argumentsJson: String): ToolExecutionOutput {
        val obj = parseObj(argumentsJson)
            ?: return ToolExecutionOutput("Invalid JSON arguments.", isError = true)
        val op = obj["operation"]?.jsonPrimitive?.contentOrNull?.lowercase().orEmpty()
        val path = obj["path"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (path.isEmpty()) {
            return ToolExecutionOutput("Missing required parameter: path", isError = true)
        }

        return when (op) {
            "read" -> fileOperator.readText(path).fold(
                onSuccess = { ToolExecutionOutput(it, exitCode = 0) },
                onFailure = { ToolExecutionOutput("Read failed: ${it.message}", isError = true, exitCode = 1) },
            )
            "write" -> {
                val content = obj["content"]?.jsonPrimitive?.contentOrNull
                    ?: return ToolExecutionOutput("Missing required parameter: content", isError = true)
                val backup = obj["backup"]?.jsonPrimitive?.booleanOrNull ?: true
                fileOperator.writeText(path, content, backup).fold(
                    onSuccess = { backupPath ->
                        val note = if (backupPath != null) " (backup: $backupPath)" else ""
                        ToolExecutionOutput("Wrote ${content.length} chars to $path$note", exitCode = 0)
                    },
                    onFailure = { ToolExecutionOutput("Write failed: ${it.message}", isError = true, exitCode = 1) },
                )
            }
            "list" -> fileOperator.listDirectory(path).fold(
                onSuccess = { entries ->
                    val text = if (entries.isEmpty()) {
                        "(empty directory)"
                    } else {
                        entries.joinToString("\n") { e ->
                            val type = if (e.isDirectory) "DIR " else "FILE"
                            "$type ${e.sizeBytes.toString().padStart(10)} ${e.name}"
                        }
                    }
                    ToolExecutionOutput(text, exitCode = 0)
                },
                onFailure = { ToolExecutionOutput("List failed: ${it.message}", isError = true, exitCode = 1) },
            )
            "exists" -> {
                val exists = fileOperator.exists(path)
                ToolExecutionOutput("exists: $exists ($path)", exitCode = 0)
            }
            else -> ToolExecutionOutput("Unsupported file operation: $op", isError = true, exitCode = 1)
        }
    }

    private fun parseObj(raw: String): JsonObject? = try {
        json.parseToJsonElement(raw).jsonObject
    } catch (_: Exception) {
        null
    }
}
