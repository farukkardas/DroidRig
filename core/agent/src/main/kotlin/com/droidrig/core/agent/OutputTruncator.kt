package com.droidrig.core.agent

import com.droidrig.core.model.takeSafe

data class TruncationResult(
    val text: String,
    val wasTruncated: Boolean,
)

class OutputTruncator(
    private val maxChars: Int = 12_000,
    private val maxLines: Int = 250,
) {
    fun truncate(input: String): TruncationResult {
        if (input.length <= maxChars && input.count { it == '\n' } <= maxLines) {
            return TruncationResult(input, false)
        }

        val lines = input.lines()
        val lineBounded = if (lines.size > maxLines) {
            val headCount = (maxLines * 0.7).toInt().coerceAtLeast(1)
            val tailCount = (maxLines - headCount).coerceAtLeast(1)
            val omitted = lines.size - headCount - tailCount
            (lines.take(headCount) + "... [$omitted lines truncated] ..." + lines.takeLast(tailCount)).joinToString("\n")
        } else {
            input
        }

        val charBounded = if (lineBounded.length > maxChars) {
            val headChars = (maxChars * 0.75).toInt()
            val tailChars = maxChars - headChars
            val head = lineBounded.takeSafe(headChars)
            val tail = lineBounded.takeLast(tailChars).dropWhile { it.isLowSurrogate() }
            val omitted = lineBounded.length - head.length - tail.length
            head + "\n... [$omitted chars truncated] ...\n" + tail
        } else {
            lineBounded
        }

        return TruncationResult(charBounded, true)
    }
}
