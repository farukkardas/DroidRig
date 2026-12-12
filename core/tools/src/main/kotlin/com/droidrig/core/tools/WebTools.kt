package com.droidrig.core.tools

import com.droidrig.core.model.UnprivilegedTool
import com.droidrig.core.model.RiskAssessment
import com.droidrig.core.model.RiskTier
import com.droidrig.core.model.ToolDefinition
import com.droidrig.core.model.ToolExecutionOutput
import com.droidrig.core.model.WebFetcher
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

class WebSearchTool(
    private val webFetcher: WebFetcher,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : UnprivilegedTool {

    override val definition: ToolDefinition = ToolDefinition(
        name = "web_search",
        description = "Search the web (no API key required) to look up Android errors, Magisk/KernelSU modules, Linux commands, or documentation.",
        parametersSchema = buildJsonObject {
            put("type", "object")
            put(
                "properties",
                buildJsonObject {
                    put(
                        "query",
                        buildJsonObject {
                            put("type", "string")
                            put("description", "Search query string.")
                        }
                    )
                    put(
                        "max_results",
                        buildJsonObject {
                            put("type", "integer")
                            put("description", "Maximum number of results (1-10, default 5).")
                        }
                    )
                }
            )
            put("required", buildJsonArray { add(JsonPrimitive("query")) })
        },
    )

    override fun inspectCommandSummary(argumentsJson: String): String {
        val q = parseObj(argumentsJson)?.get("query")?.jsonPrimitive?.contentOrNull.orEmpty()
        return "search: $q".trim()
    }

    override fun assessBaseRisk(argumentsJson: String): RiskAssessment = RiskAssessment(
        tier = RiskTier.TIER_0_READ_ONLY,
        reasons = listOf("Read-only web search"),
        normalizedSummary = inspectCommandSummary(argumentsJson),
    )

    override suspend fun execute(argumentsJson: String): ToolExecutionOutput {
        val obj = parseObj(argumentsJson)
            ?: return ToolExecutionOutput("Invalid JSON arguments.", isError = true)
        val query = obj["query"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (query.isEmpty()) return ToolExecutionOutput("Missing parameter: query", isError = true)
        val maxResults = (obj["max_results"]?.jsonPrimitive?.intOrNull ?: 5).coerceIn(1, 10)

        return webFetcher.search(query, maxResults).fold(
            onSuccess = { ToolExecutionOutput(it, exitCode = 0) },
            onFailure = { ToolExecutionOutput("Web search failed: ${it.message}", isError = true, exitCode = 1) },
        )
    }

    private fun parseObj(raw: String): JsonObject? = try {
        json.parseToJsonElement(raw).jsonObject
    } catch (_: Exception) {
        null
    }
}

class WebFetchTool(
    private val webFetcher: WebFetcher,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : UnprivilegedTool {

    override val definition: ToolDefinition = ToolDefinition(
        name = "web_fetch",
        description = "Fetch and read the text content of an HTTP/HTTPS web page, GitHub README, or documentation URL.",
        parametersSchema = buildJsonObject {
            put("type", "object")
            put(
                "properties",
                buildJsonObject {
                    put(
                        "url",
                        buildJsonObject {
                            put("type", "string")
                            put("description", "Full http:// or https:// URL to fetch.")
                        }
                    )
                }
            )
            put("required", buildJsonArray { add(JsonPrimitive("url")) })
        },
    )

    override fun inspectCommandSummary(argumentsJson: String): String {
        val url = parseObj(argumentsJson)?.get("url")?.jsonPrimitive?.contentOrNull.orEmpty()
        return "fetch: $url".trim()
    }

    override fun assessBaseRisk(argumentsJson: String): RiskAssessment = RiskAssessment(
        tier = RiskTier.TIER_0_READ_ONLY,
        reasons = listOf("Read-only web fetch"),
        normalizedSummary = inspectCommandSummary(argumentsJson),
    )

    override suspend fun execute(argumentsJson: String): ToolExecutionOutput {
        val obj = parseObj(argumentsJson)
            ?: return ToolExecutionOutput("Invalid JSON arguments.", isError = true)
        val url = obj["url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (url.isEmpty()) return ToolExecutionOutput("Missing parameter: url", isError = true)

        return webFetcher.fetchUrl(url).fold(
            onSuccess = { ToolExecutionOutput(it, exitCode = 0) },
            onFailure = { ToolExecutionOutput("Web fetch failed: ${it.message}", isError = true, exitCode = 1) },
        )
    }

    private fun parseObj(raw: String): JsonObject? = try {
        json.parseToJsonElement(raw).jsonObject
    } catch (_: Exception) {
        null
    }
}
