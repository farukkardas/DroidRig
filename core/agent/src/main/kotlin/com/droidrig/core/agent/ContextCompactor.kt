package com.droidrig.core.agent

import com.droidrig.core.model.takeSafe
import com.droidrig.core.model.LlmMessage
import com.droidrig.core.model.LlmRole

data class CompactionReport(
    val messages: List<LlmMessage>,
    val estimatedTokens: Int,
    val wasCompacted: Boolean,
)

class ContextCompactor(
    private val softTokenBudget: Int = 60_000,
    private val keepRecentMessages: Int = 10,
) {
    fun estimateTokens(messages: List<LlmMessage>): Int {
        var chars = 0
        for (msg in messages) {
            chars += msg.content.length + 16
            for (tc in msg.toolCalls) {
                chars += tc.name.length + tc.argumentsJson.length
            }
            for (att in msg.attachments) {
                chars += (att.textContent?.length ?: 0) + (if (att.isImage) 1200 else 0)
            }
        }
        return (chars / 4).coerceAtLeast(0)
    }

    fun compactIfNeeded(messages: List<LlmMessage>): CompactionReport {
        val initialTokens = estimateTokens(messages)
        if (initialTokens <= softTokenBudget || messages.size <= keepRecentMessages) {
            return CompactionReport(messages, initialTokens, wasCompacted = false)
        }

        val splitIdx = (messages.size - keepRecentMessages).coerceAtLeast(1)
        val older = messages.subList(0, splitIdx)
        val recent = messages.subList(splitIdx, messages.size)

        // First pass: shrink verbose older tool outputs and attachments while keeping full user/assistant thread
        val compactedOlder = older.map { msg ->
            when {
                msg.role == LlmRole.TOOL && msg.content.length > 400 -> msg.copy(
                    content = msg.content.takeSafe(320) + "\n... [earlier tool output compacted]"
                )
                msg.role == LlmRole.USER && msg.toolName != null && msg.content.length > 400 -> msg.copy(
                    content = msg.content.takeSafe(320) + "\n... [earlier tool summary compacted]"
                )
                msg.attachments.any { !it.base64Data.isNullOrBlank() || (it.textContent?.length ?: 0) > 500 } -> msg.copy(
                    attachments = msg.attachments.map { att ->
                        att.copy(
                            base64Data = null,
                            textContent = att.textContent?.takeSafe(300),
                        )
                    }
                )
                else -> msg
            }
        }

        val combined = compactedOlder + recent
        val newTokens = estimateTokens(combined)
        if (newTokens <= softTokenBudget) {
            return CompactionReport(combined, newTokens, wasCompacted = true)
        }

        // Second pass: summarize very old turns into a single compact memory note
        val summaryLines = compactedOlder
            .filter { it.role == LlmRole.USER || it.role == LlmRole.ASSISTANT }
            .takeLast(12)
            .map { "${it.role.name}: ${it.content.replace('\n', ' ').takeSafe(160)}" }
        val recapMessage = LlmMessage(
            role = LlmRole.USER,
            content = "[Compacted earlier conversation summary]\n" + summaryLines.joinToString("\n"),
        )
        val trimmed = listOf(recapMessage) + recent
        return CompactionReport(trimmed, estimateTokens(trimmed), wasCompacted = true)
    }
}
