package com.droidrig.core.llm

import com.droidrig.core.model.ProviderType
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ModelsDevCatalogParserTest {

    @Test
    fun `filters deprecated and non-tool models and sorts newest first`() {
        val sampleJson = """
            {
              "anthropic": {
                "models": {
                  "claude-old": { "name": "Claude Old", "release_date": "2025-01-01", "status": "deprecated", "tool_call": true },
                  "claude-sonnet-5-5": { "name": "Claude Sonnet 5.5", "release_date": "2026-09-28", "tool_call": true, "modalities": { "output": ["text"] } },
                  "claude-fable-5-2": { "name": "Claude Fable 5.2", "release_date": "2026-11-09", "tool_call": true, "modalities": { "output": ["text"] } },
                  "claude-no-tools": { "name": "No Tools", "release_date": "2026-12-01", "tool_call": false }
                }
              }
            }
        """.trimIndent()

        val client = HttpClient(OkHttp)
        try {
            val service = ModelsDevCatalogService(client)
            val root = Json.parseToJsonElement(sampleJson).jsonObject
            val parsed = service.parseProviderModels(root, ProviderType.CLAUDE)

            assertEquals(2, parsed.size)
            assertEquals("claude-fable-5-2", parsed[0].id)
            assertEquals("claude-sonnet-5-5", parsed[1].id)
            assertFalse(parsed.any { it.id == "claude-old" || it.id == "claude-no-tools" })
        } finally {
            client.close()
        }
    }
}
