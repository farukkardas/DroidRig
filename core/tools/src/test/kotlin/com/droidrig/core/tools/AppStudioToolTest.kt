package com.droidrig.core.tools

import com.droidrig.core.model.AppStudio
import com.droidrig.core.model.RiskTier
import com.droidrig.core.model.StudioAction
import com.droidrig.core.model.StudioRequest
import com.droidrig.core.model.ToolExecutionOutput
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppStudioToolTest {
    private val requests = mutableListOf<StudioRequest>()
    private val tool = AppStudioTool(object : AppStudio {
        override suspend fun run(request: StudioRequest): ToolExecutionOutput {
            requests.add(request)
            return ToolExecutionOutput("ok")
        }
    }, Json)

    @Test
    fun acceptsCombiningMarksInNamesWithoutAllowingPathSeparators() = runBlocking {
        for (name in listOf("नमस्ते", "Café", "Cafe\u0301", "العَرَبِيَّة", "東京")) {
            assertTrue(!tool.execute("""{"action":"create","project":"$name"}""").isError)
            assertEquals(name, requests.last().project)
        }
        assertTrue(tool.execute("""{"action":"create","project":"東京/../x"}""").isError)
    }

    @Test
    fun rejectsTraversalReservedFilesAndMissingHashes() = runBlocking {
        for (json in listOf(
            """{"action":"create","project":"../p"}""",
            """{"action":"write","project":"Demo","file":"../Secret.java"}""",
            """{"action":"write","project":"Demo","file":"ProbeActivity.java"}""",
            """{"action":"install","project":"Demo"}""",
            """{"action":"verify","project":"Demo","buildId":"a"}""",
        )) assertTrue(tool.execute(json).isError)
        assertTrue(requests.isEmpty())
    }

    @Test
    fun checksSensitiveActionsAndKeepsSourceOutOfSummary() = runBlocking {
        val id = "f".repeat(64)
        for (action in listOf("install", "verify")) {
            val json = """{"action":"$action","project":"Demo","buildId":"$id"}"""
            assertTrue(tool.assessBaseRisk(json).alwaysAsk)
            assertEquals(RiskTier.TIER_1_MUTATING, tool.assessBaseRisk(json).tier)
        }
        val write = """{"action":"write","project":"Demo","source":"class Hidden {}"}"""
        assertTrue(!tool.inspectCommandSummary(write).contains("Hidden"))
        tool.execute(write)
        assertEquals(StudioAction.WRITE, requests.single().action)
        assertEquals("MainActivity.java", requests.single().file)
    }
}
