package com.droidrig.app.speech

import java.io.IOException
import kotlinx.coroutines.channels.Channel

internal data class WhisperClip(val samples: ShortArray, val draft: Boolean)

/** Capture never waits on inference. Keep every finished utterance and at most one live preview. */
internal class WhisperStream {
    private val clips = ArrayDeque<WhisperClip>()
    private val updates = Channel<Unit>(Channel.CONFLATED)

    @Synchronized
    fun offer(clip: WhisperClip, optional: Boolean = false) {
        if (clips.lastOrNull()?.draft == true) clips.removeLast()
        if (clips.size >= 12) {
            if (clip.draft || optional) return
            throw IOException("Decoder overloaded.")
        }
        clips.addLast(clip)
        updates.trySend(Unit)
    }

    fun close() { updates.close() }

    suspend fun consume(decode: suspend (WhisperClip) -> Unit) {
        for (signal in updates) {
            while (true) {
                val next = synchronized(this) { clips.removeFirstOrNull() } ?: break
                decode(next)
            }
        }
    }
}

internal class WhisperTranscript {
    private var confirmed = ""

    fun update(segment: String, draft: Boolean): String {
        val text = (confirmed + " " + segment.trim()).trim()
        if (!draft) confirmed = text
        return text
    }
}
