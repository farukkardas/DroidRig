package com.droidrig.app.speech

/** Mono PCM16 at 16 kHz. A pause flushes a chunk, never the microphone session. */
internal class VoiceChunks {
    private val samples = ShortArray(25 * RATE)
    private var size = 0
    private var silent = 0
    private var voiced = 0
    private var lastPreview = 0

    fun push(frame: ShortArray, count: Int): ShortArray? {
        require(count in 1..FRAME && count <= frame.size)
        frame.copyInto(samples, size, 0, count)
        size += count
        var energy = 0L
        for (i in 0 until count) energy += frame[i].toLong() * frame[i]
        if (energy >= count * 90L * 90) {
            silent = 0
            voiced += count
        } else {
            silent += count
        }
        if (voiced == 0 && size >= RATE / 2) {
            samples.copyInto(samples, 0, size - RATE / 4, size)
            size = RATE / 4
            silent = size
        }
        return if (size + FRAME > samples.size || voiced > 0 && silent >= RATE * 3 / 4) flush() else null
    }

    // Snapshot the unfinished utterance without consuming any samples from the final pass.
    fun preview(): ShortArray? {
        if (voiced < RATE / 8 || size - lastPreview < RATE || silent > RATE / 3) return null
        lastPreview = size
        return samples.copyOf(size)
    }

    fun flush(): ShortArray? {
        lastPreview = 0
        val chunk = if (voiced >= RATE / 20) samples.copyOf(maxOf(size, RATE)) else null
        if (chunk != null && size < chunk.size) chunk.fill(0, size)
        size = 0
        voiced = 0
        silent = 0
        return chunk
    }

    companion object {
        const val RATE = 16_000
        const val FRAME = 320
    }
}
