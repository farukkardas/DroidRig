package com.droidrig.core.agent.acp

import com.droidrig.core.model.AgentEvent
import com.droidrig.core.model.LlmMessage
import com.droidrig.core.model.LlmRole
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AcpSessionTest {
    private fun config(id: String, value: String) = """{
        "sessionId":"sample",
        "configOptions":[
          {"id":"model","currentValue":"$id","options":[
              {"value":"a","name":"First"},
              {"options":[{"value":"b","name":"Second"},{"value":"a"},{"value":""}]}
          ]},
          {"id":"intensity","category":"thought_level","currentValue":"$value","options":[
              {"value":"normal","name":"Normal"},{"value":"extra","name":"Extra"}
          ]}
        ]}"""

    @Test
    fun `grouped options override stale legacy choices and deduplicate`() {
        val catalog = AcpCatalog.parse(Json.parseToJsonElement(config("a", "normal")).jsonObject)
        assertEquals(listOf("First", "Second"), catalog.models.map { it.name })
        assertEquals(listOf("normal", "extra"), catalog.reasoning.map { it.value })
        val legacy = AcpCatalog.parse(Json.parseToJsonElement(
            """{"models":{"currentModelId":"l","availableModels":[{"modelId":"l","name":"Legacy"}]}}""",
        ).jsonObject)
        assertEquals("l", legacy.selectedId)
        assertEquals("Legacy", legacy.models.single().name)
        assertTrue(legacy.reasoning.isEmpty())
    }

    private class Wire : AcpTransport {
        val input = ArrayDeque<String>()
        val output = mutableListOf<JsonObject>()
        override suspend fun write(line: String) { output += Json.parseToJsonElement(line).jsonObject }
        override suspend fun read() = input.removeFirst()
        fun result(id: Int, value: String) {
            input.add("""{"jsonrpc":"2.0","id":$id,"result":$value}""")
        }
        init {
            result(1, """{"authMethods":[{"id":"oauth-personal"}]}""")
            result(2, "{}")
        }
    }

    @Test
    fun `selections use actual option IDs and chat cannot grant tools or replay tool output`() = runTest {
        val wire = Wire()
        wire.result(3, config("a", "normal"))
        wire.result(4, config("b", "normal"))
        wire.result(5, config("b", "extra"))
        wire.input.add("""{"id":42,"method":"session/request_permission","params":{"sessionId":"sample"}}""")
        fun chunk(id: String, text: String) {
            wire.input.add("""{"method":"session/update","params":{"sessionId":"$id","update":{
              "sessionUpdate":"agent_message_chunk","content":{"type":"text","text":"$text"}}}}""")
        }
        chunk("other", "discard")
        chunk("sample", "hello")
        chunk("sample", " ")
        chunk("sample", "there")
        wire.result(6, """{"stopReason":"end_turn"}""")
        val session = AcpSession(wire)
        session.open("/sample")
        assertEquals("extra", session.select("b", "extra").reasoningId)
        val events = mutableListOf<AgentEvent>()
        session.prompt(listOf(
            LlmMessage(LlmRole.USER, "private output", toolName = "shell"),
            LlmMessage(LlmRole.USER, "hi"),
        )) { events.add(it) }
        assertEquals("hello there", events.filterIsInstance<AgentEvent.AssistantMessageFinished>().single().fullText)
        assertTrue(events.last() is AgentEvent.Completed)
        assertFalse(wire.output.toString().contains("private output"))
        assertEquals("intensity", wire.output[4]["params"]!!.jsonObject.string("configId"))
        assertTrue(wire.output.last().toString().contains("cancelled"))
    }

    @Test
    fun `unknown or withdrawn model is never silently substituted`() = runTest {
        val wire = Wire()
        wire.result(3, config("a", "normal"))
        val session = AcpSession(wire)
        session.open("/sample")
        try {
            session.select("missing", null)
            throw AssertionError("Selection must fail")
        } catch (failure: AcpFailure) {
            assertEquals(AcpIssue.MODEL_CHANGED, failure.issue)
        }
        assertEquals(3, wire.output.size)
    }
}
