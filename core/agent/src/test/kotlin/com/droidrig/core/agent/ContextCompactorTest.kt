package com.droidrig.core.agent

import com.droidrig.core.model.LlmMessage
import com.droidrig.core.model.LlmRole
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextCompactorTest {
    @Test
    fun `tool metadata distinguishes summaries from ordinary user text in any language`() {
        val text = "[Tool notes] " + "x".repeat(450)
        val messages = listOf(
            LlmMessage(LlmRole.USER, text),
            LlmMessage(LlmRole.USER, "工具输出 " + "y".repeat(2000), toolName = "device_status"),
            LlmMessage(LlmRole.ASSISTANT, "ok"),
        )
        val result = ContextCompactor(softTokenBudget = 300, keepRecentMessages = 1).compactIfNeeded(messages)
        assertTrue(result.wasCompacted)
        assertTrue(result.messages.first().content == text)
        assertTrue(result.messages[1].content.length < 400)
    }

    @Test
    fun `keeps short history untouched`() {
        val compactor = ContextCompactor(softTokenBudget = 10_000)
        val msgs = listOf(
            LlmMessage(LlmRole.USER, "hello"),
            LlmMessage(LlmRole.ASSISTANT, "hi"),
        )
        val report = compactor.compactIfNeeded(msgs)
        assertFalse(report.wasCompacted)
        assertTrue(report.messages.size == 2)
    }

    @Test
    fun `compacts verbose older tool outputs when exceeding budget`() {
        val compactor = ContextCompactor(softTokenBudget = 2_000, keepRecentMessages = 4)
        val msgs = mutableListOf<LlmMessage>()
        repeat(10) { idx ->
            msgs.add(LlmMessage(LlmRole.USER, "Question $idx"))
            msgs.add(LlmMessage(LlmRole.TOOL, "x".repeat(4000), toolCallId = "c$idx", toolName = "shell_exec"))
            msgs.add(LlmMessage(LlmRole.ASSISTANT, "Answer $idx"))
        }
        val report = compactor.compactIfNeeded(msgs)
        assertTrue(report.wasCompacted)
        assertTrue(report.estimatedTokens < compactor.estimateTokens(msgs))
    }
}
