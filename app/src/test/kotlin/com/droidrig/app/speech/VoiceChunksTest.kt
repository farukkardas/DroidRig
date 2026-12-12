package com.droidrig.app.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceChunksTest {
    private val silence = ShortArray(VoiceChunks.FRAME)
    private val speech = ShortArray(VoiceChunks.FRAME) { 1200 }

    @Test
    fun `long silence never produces text input and a pause permits more speech`() {
        val chunks = VoiceChunks()
        repeat(3000) { assertNull(chunks.push(silence, silence.size)) }
        repeat(2) {
            repeat(20) { assertNull(chunks.push(speech, speech.size)) }
            repeat(37) { assertNull(chunks.push(silence, silence.size)) }
            val clip = requireNotNull(chunks.push(silence, silence.size))
            assertEquals(20 * speech.size, clip.count { it > 0 })
        }
        assertNull(chunks.flush())
    }

    @Test
    fun `short tail is zero padded without leaking the prior recording`() {
        val chunks = VoiceChunks()
        repeat(90) { chunks.push(speech, speech.size) }
        chunks.flush()
        repeat(10) { chunks.push(speech, speech.size) }
        val clip = requireNotNull(chunks.flush())
        assertEquals(VoiceChunks.RATE, clip.size)
        assertTrue(clip.drop(10 * speech.size).all { it == 0.toShort() })
        assertNull(chunks.flush())
    }

    @Test
    fun `continuous speech is split into bounded chunks without dropping samples`() {
        val chunks = VoiceChunks()
        var total = 0
        repeat(3000) {
            chunks.push(speech, speech.size)?.let {
                assertTrue(it.size <= VoiceChunks.RATE * 25)
                total += it.size
            }
        }
        total += requireNotNull(chunks.flush()).size
        assertEquals(3000 * speech.size, total)
    }
}
