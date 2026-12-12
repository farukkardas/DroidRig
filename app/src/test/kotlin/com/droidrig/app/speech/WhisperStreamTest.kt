package com.droidrig.app.speech

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WhisperStreamTest {
    @Test
    fun `ongoing speech produces previews without taking samples from the final pass`() {
        val chunks = VoiceChunks()
        val frame = ShortArray(VoiceChunks.FRAME) { 500 }
        val previews = mutableListOf<Int>()
        repeat(125) {
            assertNull(chunks.push(frame, frame.size))
            chunks.preview()?.let { previews.add(it.size) }
        }
        assertEquals(listOf(16000, 32000), previews)
        val final = requireNotNull(chunks.flush())
        assertEquals(40000, final.size)
        assertTrue(final.all { it == 500.toShort() })
        repeat(100) {
            chunks.push(ShortArray(frame.size), frame.size)
            assertNull(chunks.preview())
        }
    }

    @Test
    fun `slow inference skips stale drafts while preserving finished utterances in order`() = runBlocking {
        val stream = WhisperStream()
        fun push(n: Int, draft: Boolean) = stream.offer(WhisperClip(shortArrayOf(n.toShort()), draft))
        push(1, true)
        push(2, false)
        push(3, false)
        repeat(100) { push(4 + it, true) }
        stream.close()
        val clips = mutableListOf<WhisperClip>()
        stream.consume { clips.add(it) }
        assertEquals(listOf(2, 3, 103), clips.map { it.samples.single().toInt() })
        assertFalse(clips.first().draft)
        assertTrue(clips.last().draft)
    }

    @Test
    fun `final pass replaces the provisional tail and keeps earlier sentences`() {
        val text = WhisperTranscript()
        assertEquals("Hello.", text.update("Hello.", false))
        assertEquals("Hello. Run", text.update("Run", true))
        assertEquals("Hello. Run the adjacent", text.update("Run the adjacent", true))
        assertEquals("Hello. Run the agent.", text.update("Run the agent.", false))
        assertEquals("Hello. Run the agent. Now.", text.update("Now.", false))
    }
}
