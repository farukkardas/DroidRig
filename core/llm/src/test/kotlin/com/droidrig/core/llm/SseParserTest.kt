package com.droidrig.core.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SseParserTest {

    @Test
    fun `parses event and multi-line data frames cleanly`() {
        val acc = SseLineAccumulator()
        assertNull(acc.feedLine(": keep-alive"))
        assertNull(acc.feedLine("event: content_block_delta"))
        assertNull(acc.feedLine("data: {\"text\":\"hello\"}"))

        val frame = acc.feedLine("")
        assertEquals("content_block_delta", frame?.event)
        assertEquals("{\"text\":\"hello\"}", frame?.data)
    }

    @Test
    fun `joins multiline data payloads and flushes remaining buffer`() {
        val acc = SseLineAccumulator()
        assertNull(acc.feedLine("data: line1"))
        assertNull(acc.feedLine("data: line2"))
        val flushed = acc.flush()
        assertNull(flushed?.event)
        assertEquals("line1\nline2", flushed?.data)
    }
}
