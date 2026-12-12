package com.droidrig.core.tools

import com.droidrig.core.model.AgentTool
import com.droidrig.core.model.ShellCommandRequest
import com.droidrig.core.model.ShellEnvironment
import com.droidrig.core.model.ShellExecutor
import com.droidrig.core.model.ToolDefinition
import com.droidrig.core.model.ToolExecutionOutput
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

class AndroidSystemTool(
    private val shellExecutor: ShellExecutor,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : AgentTool {

    override val definition: ToolDefinition = ToolDefinition(
        name = "android_system",
        description = "Structured Android root system helper for packages, logcat, properties, settings, dumpsys, Magisk/KernelSU modules, processes, and network info.",
        parametersSchema = buildJsonObject {
            put("type", "object")
            put(
                "properties",
                buildJsonObject {
                    put(
                        "action",
                        buildJsonObject {
                            put("type", "string")
                            put("enum", buildJsonArray {
                                listOf(
                                    "device_info",
                                    "pm_list",
                                    "pm_disable",
                                    "pm_enable",
                                    "logcat",
                                    "getprop",
                                    "setprop",
                                    "dumpsys",
                                    "settings_get",
                                    "settings_put",
                                    "magisk_modules",
                                    "processes",
                                    "network",
                                ).forEach { add(JsonPrimitive(it)) }
                            })
                        }
                    )
                    put(
                        "target",
                        buildJsonObject {
                            put("type", "string")
                            put("description", "Package name, prop key, dumpsys service, logcat filter tag, or settings namespace/key (e.g. global/adb_enabled).")
                        }
                    )
                    put(
                        "value",
                        buildJsonObject {
                            put("type", "string")
                            put("description", "Value for setprop or settings_put.")
                        }
                    )
                    put(
                        "lines",
                        buildJsonObject {
                            put("type", "integer")
                            put("description", "Max lines for logcat (default 80, max 400).")
                        }
                    )
                }
            )
            put("required", buildJsonArray { add(JsonPrimitive("action")) })
        },
    )

    override fun inspectCommandSummary(argumentsJson: String): String {
        val obj = parseObj(argumentsJson) ?: return argumentsJson
        return buildShellCommand(obj) ?: "android_system (invalid arguments)"
    }

    override suspend fun execute(argumentsJson: String): ToolExecutionOutput {
        val obj = parseObj(argumentsJson)
            ?: return ToolExecutionOutput("Invalid JSON arguments.", isError = true)
        val cmd = buildShellCommand(obj)
            ?: return ToolExecutionOutput("Invalid or incomplete android_system parameters.", isError = true)

        val result = shellExecutor.execute(
            ShellCommandRequest(
                command = cmd,
                environment = ShellEnvironment.ANDROID_ROOT,
                timeoutMillis = 30_000L,
            )
        )

        val text = buildString {
            appendLine("command: $cmd")
            appendLine("exit_code: ${result.exitCode}")
            if (result.stdout.isNotBlank()) appendLine(result.stdout.trimEnd())
            if (result.stderr.isNotBlank()) {
                appendLine("stderr:")
                appendLine(result.stderr.trimEnd())
            }
        }.trimEnd()

        return ToolExecutionOutput(
            content = text,
            isError = !result.isSuccess,
            exitCode = result.exitCode,
            durationMillis = result.durationMillis,
        )
    }

    internal fun buildShellCommand(obj: JsonObject): String? {
        val action = obj["action"]?.jsonPrimitive?.contentOrNull?.lowercase()?.trim() ?: return null
        val target = obj["target"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val value = obj["value"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val lines = (obj["lines"]?.jsonPrimitive?.intOrNull ?: 80).coerceIn(10, 400)

        return when (action) {
            "device_info" -> "getprop ro.product.manufacturer && getprop ro.product.model && getprop ro.build.version.release && uname -a && uptime && free -m"
            "pm_list" -> if (target.isBlank()) "pm list packages -3" else "pm list packages | grep -i ${shellQuote(target)}"
            "pm_disable" -> {
                if (!isValidIdentifier(target)) return null
                "pm disable-user --user 0 ${shellQuote(target)}"
            }
            "pm_enable" -> {
                if (!isValidIdentifier(target)) return null
                "pm enable ${shellQuote(target)}"
            }
            "logcat" -> if (target.isBlank()) {
                "logcat -d -t $lines"
            } else {
                "logcat -d -t $lines | grep -i ${shellQuote(target)}"
            }
            "getprop" -> if (target.isBlank()) "getprop" else "getprop ${shellQuote(target)}"
            "setprop" -> {
                if (!isValidIdentifier(target)) return null
                "setprop ${shellQuote(target)} ${shellQuote(value)}"
            }
            "dumpsys" -> {
                if (target.isBlank()) "dumpsys -l" else "dumpsys ${shellQuote(target)}"
            }
            "settings_get" -> {
                val parts = target.split("/", limit = 2)
                if (parts.size != 2 || parts[0] !in setOf("system", "secure", "global") || !isValidIdentifier(parts[1])) {
                    return null
                }
                "settings get ${parts[0]} ${shellQuote(parts[1])}"
            }
            "settings_put" -> {
                val parts = target.split("/", limit = 2)
                if (parts.size != 2 || parts[0] !in setOf("system", "secure", "global") || !isValidIdentifier(parts[1])) {
                    return null
                }
                "settings put ${parts[0]} ${shellQuote(parts[1])} ${shellQuote(value)}"
            }
            "magisk_modules" -> "ls -la /data/adb/modules 2>/dev/null && for d in /data/adb/modules/*; do [ -f \"\$d/module.prop\" ] && echo \"=== \$d ===\" && cat \"\$d/module.prop\" && [ -f \"\$d/disable\" ] && echo \"state=DISABLED\"; done"
            "processes" -> if (target.isBlank()) "ps -A -o PID,USER,RSS,NAME" else "ps -A -o PID,USER,RSS,NAME | grep -i ${shellQuote(target)}"
            "network" -> "ip addr && ip route"
            else -> null
        }
    }

    private fun isValidIdentifier(value: String): Boolean =
        value.isNotBlank() && Regex("^[A-Za-z0-9._-]+$").matches(value)

    private fun parseObj(raw: String): JsonObject? = try {
        json.parseToJsonElement(raw).jsonObject
    } catch (_: Exception) {
        null
    }

    companion object {
        fun shellQuote(input: String): String = "'" + input.replace("'", "'\"'\"'") + "'"
    }
}
